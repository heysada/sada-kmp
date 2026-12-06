package com.heysada.rafiq.chat

import com.heysada.rafiq.model.Chat
import com.heysada.rafiq.model.MentionNotice
import com.heysada.rafiq.net.ChatListEvent
import com.heysada.rafiq.net.RafiqApi
import com.heysada.rafiq.net.RafiqException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A change the viewer made to a row that the server hasn't answered yet: shown at once. */
internal sealed interface ListChange {
    data class Rename(val title: String) : ListChange

    /** Deleted, or left: the row is gone from the list. */
    data object Remove : ListChange
}

/**
 * The viewer's chats as the list shows them: the server's last read, with the changes the viewer
 * made and the server hasn't answered yet laid over it, so a read in between never brings a deleted
 * row back or an old title.
 */
public class ChatListState internal constructor(
    internal val fetched: List<Chat>? = null,
    internal val changes: Map<String, ListChange> = emptyMap(),
    /** The first read failed: nothing to show. */
    public val failed: Boolean = false,
    /** Messages that mention the viewer and they haven't read past. */
    public val mentions: List<MentionNotice> = emptyList(),
) {
    /** The list has been read once. */
    public val loaded: Boolean get() = fetched != null

    /** Newest first, as the server orders them. */
    public val chats: List<Chat>
        get() = fetched.orEmpty().mapNotNull { chat ->
            when (val change = changes[chat.id]) {
                ListChange.Remove -> null
                is ListChange.Rename -> chat.copy(title = change.title)
                null -> chat
            }
        }

    /** The chats whose change is on its way: their row waits for it. */
    public val pending: Set<String> get() = changes.keys

    internal fun copy(
        fetched: List<Chat>? = this.fetched,
        changes: Map<String, ListChange> = this.changes,
        failed: Boolean = this.failed,
        mentions: List<MentionNotice> = this.mentions,
    ): ChatListState = ChatListState(fetched, changes, failed, mentions)
}

/**
 * The viewer's chat list, live: [start] reads it and follows its stream (`GET /v1/chats/events`),
 * reading the list again whenever the server says it changed (a chat started, renamed, deleted,
 * written in by someone else or by the AI) and on every reconnect, since what changed while the
 * stream was down was never said. A server without the stream (it refuses it) leaves the list as
 * read. [rename], [delete] and [leave] change the row at once and put it back if the server says no.
 */
public class ChatListSession internal constructor(
    private val api: RafiqApi,
    private val viewer: suspend () -> String?,
    private val scope: CoroutineScope,
) {
    private val flow = MutableStateFlow(ChatListState())
    public val state: StateFlow<ChatListState> = flow.asStateFlow()
    private val reading = Mutex()
    private var job: Job? = null

    /** Reads the list and follows it until [close]. Calling it again does nothing. */
    public fun start() {
        if (job?.isActive == true) return
        job = scope.launch { follow() }
    }

    public fun close() {
        job?.cancel()
        job = null
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun follow() {
        var failures = 0
        while (scope.isActive) {
            var heard = false
            try {
                api.chatListEvents().collect { event ->
                    heard = true
                    failures = 0
                    when (event) {
                        ChatListEvent.Opened, ChatListEvent.Changed -> reload()
                        ChatListEvent.Ping -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RafiqException) {
                // A refusal (a server without the stream, a session it won't take) is final.
                if (e.status in REFUSED) {
                    if (!flow.value.loaded) reload()
                    return
                }
                heard = false
            } catch (_: Exception) {
                heard = false
            }
            if (!heard && !flow.value.loaded) reload()
            if (heard) {
                delay(RECONNECT_MILLIS)
            } else {
                failures++
                delay(backoffMillis(failures))
            }
        }
    }

    /** Reads the list (and the viewer's mentions) again. */
    @Suppress("TooGenericExceptionCaught")
    public suspend fun reload() {
        reading.withLock {
            try {
                val chats = api.chats()
                val mentions = runCatching { api.mentions() }.getOrNull()
                flow.update { it.copy(fetched = chats, failed = false, mentions = mentions ?: it.mentions) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                flow.update { if (it.loaded) it else it.copy(failed = true) }
            }
        }
    }

    /** Renames the chat; anyone who reads it may. Throws the server's refusal, the old title back. */
    public suspend fun rename(chatId: String, title: String) {
        change(chatId, ListChange.Rename(title.trim())) {
            val renamed = api.updateChat(chatId, title = title.trim())
            flow.update { s -> s.copy(fetched = s.fetched?.map { if (it.id == chatId) renamed else it }) }
        }
    }

    /** The owner's: deletes the chat for everyone. Throws the server's refusal, the row back. */
    public suspend fun delete(chatId: String) {
        change(chatId, ListChange.Remove) {
            api.deleteChat(chatId)
            flow.update { s -> s.copy(fetched = s.fetched?.filterNot { it.id == chatId }) }
        }
    }

    /** A member leaves a private chat. Throws the server's refusal, the row back. */
    public suspend fun leave(chatId: String) {
        change(chatId, ListChange.Remove) {
            val me = viewer() ?: throw RafiqException(0, null, "The session isn't known yet")
            api.removeMember(chatId, me)
            flow.update { s -> s.copy(fetched = s.fetched?.filterNot { it.id == chatId }) }
        }
    }

    /** One change at a time per row: a second one while the first is on its way does nothing. */
    private suspend fun change(chatId: String, change: ListChange, call: suspend () -> Unit) {
        var mine = false
        flow.update { s ->
            mine = false
            if (chatId in s.changes) {
                s
            } else {
                mine = true
                s.copy(changes = s.changes + (chatId to change))
            }
        }
        if (!mine) return
        try {
            call()
        } finally {
            flow.update { it.copy(changes = it.changes - chatId) }
        }
    }

    private companion object {
        const val RECONNECT_MILLIS = 1_000L
        val REFUSED = 400..499
    }
}
