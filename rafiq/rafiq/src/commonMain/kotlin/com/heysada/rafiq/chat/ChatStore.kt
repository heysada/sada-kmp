package com.heysada.rafiq.chat

import com.heysada.rafiq.model.Chat
import com.heysada.rafiq.model.ChatMember
import com.heysada.rafiq.model.Conversation
import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.Person
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.TurnOut
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How the chat's live stream is doing. */
public enum class Connection { Connecting, Live, Offline }

/** One chat as the screen draws it. */
public data class ChatState(
    val chat: Chat? = null,
    val members: List<ChatMember> = emptyList(),
    /** By `seq`, oldest first; each message at its highest `version` seen. */
    val messages: List<MessageEnvelope> = emptyList(),
    /** The assistant's turns as Rafiq told them (a read's, then the stream's). */
    val turns: List<TurnOut> = emptyList(),
    /** The latest run: working, waiting, or ended. */
    val run: Run? = null,
    /** Runs waiting behind it. */
    val queued: Int = 0,
    val connection: Connection = Connection.Connecting,
    /** The first read has come. */
    val loaded: Boolean = false,
    /** Why the last read or stream failed, in the server's words. */
    val error: String? = null,
    /** The others writing in the chat now. */
    val typing: List<Person> = emptyList(),
    /** Older messages than the first one here are left to read ([ChatSession.loadOlder]). */
    val hasMore: Boolean = false,
    /** An older page is being read. */
    val loadingOlder: Boolean = false,
    /** The viewer's own ratings of the assistant's answers, by message id: `up` or `down`. */
    val rated: Map<String, String> = emptyMap(),
) {
    /** The run, while it works or waits. */
    val activeRun: Run? get() = run?.takeIf { it.status.active }

    val lastSeq: Long get() = messages.lastOrNull()?.seq ?: 0

    /** The highest version of the chat seen, in a read or on a message. */
    val lastVersion: Long get() = maxOf(chat?.version ?: 0, messages.maxOfOrNull { it.version } ?: 0)
}

/**
 * A chat's state, put together from reads and from the stream. Both say the same things in any
 * order and more than once, so a message is kept at its highest `version` and nothing else moves it.
 */
public class ChatStore {
    private val flow = MutableStateFlow(ChatState())
    public val state: StateFlow<ChatState> = flow.asStateFlow()

    /** The viewer rated an answer; null took their rating back. */
    public fun rate(messageId: String, value: String?) {
        flow.update { state ->
            state.copy(rated = if (value == null) state.rated - messageId else state.rated + (messageId to value))
        }
    }

    /**
     * A read: the chat, its people, its run, and the messages it brought. A [paged] read (one with
     * a `limit`) also says whether older messages are left; any other leaves that as it was.
     */
    public fun read(conversation: Conversation, paged: Boolean = false) {
        flow.update { state ->
            state.copy(
                chat = conversation.chat,
                members = conversation.members,
                messages = merged(state.messages, conversation.messages),
                turns = mergedTurns(state.turns, conversation.turns),
                run = conversation.run ?: state.run?.takeUnless { it.status.active },
                queued = conversation.queued,
                rated = state.rated + conversation.rated,
                loaded = true,
                error = null,
                hasMore = if (paged) conversation.hasMore else state.hasMore,
                loadingOlder = if (paged) false else state.loadingOlder,
            )
        }
    }

    public fun loadingOlder(loading: Boolean) {
        flow.update { it.copy(loadingOlder = loading) }
    }

    /** One message, written or changed. */
    public fun message(envelope: MessageEnvelope) {
        flow.update { it.copy(messages = merged(it.messages, listOf(envelope))) }
    }

    /** One turn told again (the stream's `activity`). */
    public fun turn(turn: TurnOut) {
        flow.update { it.copy(turns = mergedTurns(it.turns, listOf(turn))) }
    }

    public fun run(run: Run) {
        flow.update { it.copy(run = run) }
    }

    public fun members(members: List<ChatMember>) {
        flow.update { it.copy(members = members) }
    }

    public fun chat(chat: Chat) {
        flow.update { it.copy(chat = chat) }
    }

    public fun typing(people: List<Person>) {
        flow.update { it.copy(typing = people) }
    }

    public fun connection(connection: Connection, error: String? = null) {
        flow.update { it.copy(connection = connection, error = error ?: it.error.takeIf { connection != Connection.Live }) }
    }
}

/** [current] with [incoming] merged in: by message id, the higher `version` wins; ordered by `seq`. */
internal fun merged(current: List<MessageEnvelope>, incoming: List<MessageEnvelope>): List<MessageEnvelope> {
    if (incoming.isEmpty()) return current
    val byId = LinkedHashMap<String, MessageEnvelope>(current.size + incoming.size)
    current.forEach { byId[it.message.id] = it }
    for (envelope in incoming) {
        val held = byId[envelope.message.id]
        if (held == null || envelope.version > held.version) byId[envelope.message.id] = envelope
    }
    return byId.values.sortedBy { it.seq }
}

/** A turn told again replaces the one of its key, and any other that held one of its messages. */
internal fun mergedTurns(current: List<TurnOut>, incoming: List<TurnOut>): List<TurnOut> {
    if (incoming.isEmpty()) return current
    val taken = incoming.flatMap { it.members }.toSet()
    val keys = incoming.map { it.key }.toSet()
    return current.filter { it.key !in keys && it.members.none(taken::contains) } + incoming
}
