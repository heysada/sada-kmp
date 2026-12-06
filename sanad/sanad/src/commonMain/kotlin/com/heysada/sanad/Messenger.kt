package com.heysada.sanad

import com.heysada.core.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// The messenger's state, apart from how it's drawn: the home, the user's conversations, the badge,
// and the open thread, kept current by the live feed. Messages are kept by id, so one heard twice
// (a resume overlaps what came just before) shows once.

/** What a list or a thread is: loading, there, or couldn't be read. */
public sealed class Loaded<out T> {
    public data object Loading : Loaded<Nothing>()

    public data class Ready<out T>(val value: T) : Loaded<T>()

    public data object Failed : Loaded<Nothing>()
}

/** The open thread: its conversation, messages oldest first, and what the team is doing in it. */
public data class Thread(
    val conversation: Conversation,
    val messages: List<Message>,
    /** The team is typing now. */
    val typing: Boolean = false,
    /** When the team last read it: the user's messages up to then show "Seen". */
    val seenAt: String? = null,
)

/** An ISO 8601 time as the service writes it (a space for the `T` read too), or null. */
public fun instantOf(s: String?): Instant? = s?.let { runCatching { Instant.parse(it.trim().replaceFirst(' ', 'T')) }.getOrNull() }

/** Messages by id, oldest first: one heard twice shows once, and a later copy (a fresh signed link) wins. */
public fun merged(
    have: List<Message>,
    more: List<Message>,
): List<Message> {
    val byId = LinkedHashMap<String, Message>()
    for (m in have + more) byId[m.id] = m
    return byId.values.sortedWith(compareBy({ instantOf(it.createdAt) }, { it.createdAt }))
}

// What a messenger does (open, reply, send an image, type, read) and what it hears, in one place.
@Suppress("TooManyFunctions")
public class MessengerSession(
    private val api: SanadApi,
    private val live: LiveFeed,
    private val scope: CoroutineScope,
    private val language: () -> SupportLanguage,
    private val userId: String? = null,
    private val unread0: MutableStateFlow<Int> = MutableStateFlow(0),
) {
    private val home0 = MutableStateFlow<Loaded<Home>>(Loaded.Loading)
    private val list0 = MutableStateFlow<Loaded<List<Conversation>>>(Loaded.Loading)
    private val thread0 = MutableStateFlow<Loaded<Thread>?>(null)
    private var listening: Job? = null
    private var users = 0
    private var typingOff: Job? = null
    private var lastTyped = 0L

    public val home: StateFlow<Loaded<Home>> = home0.asStateFlow()
    public val conversations: StateFlow<Loaded<List<Conversation>>> = list0.asStateFlow()

    /** The open thread; null when none is open. */
    public val thread: StateFlow<Loaded<Thread>?> = thread0.asStateFlow()

    /** Unread messages from the team, over every conversation: the launcher's badge. */
    public val unread: StateFlow<Int> = unread0.asStateFlow()

    /** Listens to the live feed while the messenger or a badge is shown (each [start] has its [stop]). */
    public fun start() {
        users += 1
        if (users > 1) return
        // Listening first (now, not when the scope gets to it): the feed's first events must find
        // a subscriber, and a stop right after finds what it stops. The stream opens with the badge
        // (its `unread` frame): no read of its own, which could land after a newer count and undo it.
        listening = scope.launch(start = CoroutineStart.UNDISPATCHED) { live.events.collect(::heard) }
        live.start()
    }

    public fun stop() {
        if (users == 0) return
        users -= 1
        if (users > 0) return
        listening?.cancel()
        listening = null
        live.stop()
    }

    public fun loadHome() {
        scope.launch {
            home0.value =
                when (val r = api.home(language().code)) {
                    is Outcome.Ok -> Loaded.Ready(r.value)
                    is Outcome.Err -> Loaded.Failed
                }
        }
    }

    public fun loadConversations() {
        scope.launch {
            list0.value =
                when (val r = api.conversations(userId)) {
                    is Outcome.Ok -> Loaded.Ready(r.value.sortedByDescending { it.lastMessage?.createdAt ?: it.createdAt })
                    is Outcome.Err -> Loaded.Failed
                }
        }
    }

    /** Opens a thread: read it, and tell the team it was seen. */
    public fun open(conversationId: String) {
        thread0.value = Loaded.Loading
        scope.launch {
            thread0.value =
                when (val r = api.conversation(conversationId)) {
                    is Outcome.Ok -> Loaded.Ready(Thread(r.value, merged(emptyList(), r.value.messages.orEmpty()), seenAt = r.value.agentSeenAt))
                    is Outcome.Err -> Loaded.Failed
                }
            markSeen()
        }
    }

    /** The help center's articles in the user's language: [search] them, or one [collection]'s. */
    public suspend fun articles(
        search: String? = null,
        collection: String? = null,
    ): Outcome<List<ArticleCard>> = api.articles(search, collection, language().code)

    public suspend fun article(id: String): Outcome<Article> = api.article(id)

    public fun close() {
        thread0.value = null
        loadConversations()
    }

    private fun openThread(): Thread? = (thread0.value as? Loaded.Ready)?.value

    /** A reply in the open thread. False when it couldn't be sent (the box keeps the words). */
    public suspend fun reply(text: String): Boolean {
        val t = openThread() ?: return false
        val words = text.trim()
        if (words.isEmpty()) return false
        val r = api.message(t.conversation.id, words)
        if (r is Outcome.Ok) add(t.conversation.id, listOf(r.value))
        return r is Outcome.Ok
    }

    /** An image (with the words in the box, if any) in the open thread. */
    public suspend fun sendImage(
        bytes: ByteArray,
        name: String,
        contentType: String,
        text: String = "",
    ): Boolean {
        val t = openThread() ?: return false
        val r = api.image(t.conversation.id, bytes, name, contentType, text.trim())
        if (r is Outcome.Ok) add(t.conversation.id, listOf(r.value))
        return r is Outcome.Ok
    }

    /** The user is typing in the open thread: said at most every [TYPING_EVERY]. */
    public fun typed(now: Long = Clock.System.now().toEpochMilliseconds()) {
        val t = openThread() ?: return
        if (now - lastTyped < TYPING_EVERY.inWholeMilliseconds) return
        lastTyped = now
        scope.launch { api.typing(t.conversation.id) }
    }

    private suspend fun markSeen() {
        val t = openThread() ?: return
        val newest = t.messages.lastOrNull { it.author != "user" } ?: return
        if (api.seen(t.conversation.id, newest.id)) {
            unread0.update { (it - t.conversation.unread).coerceAtLeast(0) }
        }
    }

    private fun add(
        conversationId: String,
        messages: List<Message>,
    ) {
        thread0.update { current ->
            val t = (current as? Loaded.Ready)?.value
            if (t == null || t.conversation.id != conversationId) current else Loaded.Ready(t.copy(messages = merged(t.messages, messages)))
        }
    }

    private fun heard(e: Live) {
        when (e) {
            is Live.NewMessage -> {
                val id = e.message.conversationId ?: return
                val open = openThread()?.conversation?.id == id
                add(id, listOf(e.message))
                if (open && e.message.author != "user") {
                    thread0.update { (it as? Loaded.Ready)?.let { r -> Loaded.Ready(r.value.copy(typing = false)) } ?: it }
                    scope.launch { markSeen() }
                }
                if (thread0.value == null) loadConversations()
            }

            is Live.Badge -> unread0.value = e.unread.count

            is Live.Typing -> if (e.mark.by == "agent" && openThread()?.conversation?.id == e.mark.conversationId) showTyping()

            is Live.Seen ->
                if (e.mark.by == "agent") {
                    thread0.update { cur ->
                        val t = (cur as? Loaded.Ready)?.value
                        if (t?.conversation?.id == e.mark.conversationId) Loaded.Ready(t.copy(seenAt = e.mark.at ?: Clock.System.now().toString())) else cur
                    }
                }

            is Live.Status ->
                thread0.update { cur ->
                    val t = (cur as? Loaded.Ready)?.value
                    if (t?.conversation?.id == e.status.conversationId) Loaded.Ready(t.copy(conversation = t.conversation.copy(status = e.status.status))) else cur
                }
        }
    }

    private fun showTyping() {
        thread0.update { (it as? Loaded.Ready)?.let { r -> Loaded.Ready(r.value.copy(typing = true)) } ?: it }
        typingOff?.cancel()
        typingOff =
            scope.launch {
                delay(TYPING_SHOWN)
                thread0.update { (it as? Loaded.Ready)?.let { r -> Loaded.Ready(r.value.copy(typing = false)) } ?: it }
            }
    }

    public companion object {
        /** The user's typing is said at most this often; the team's shows this long after the last word. */
        public val TYPING_EVERY: kotlin.time.Duration = 3.seconds
        public val TYPING_SHOWN: kotlin.time.Duration = 6.seconds
    }
}
