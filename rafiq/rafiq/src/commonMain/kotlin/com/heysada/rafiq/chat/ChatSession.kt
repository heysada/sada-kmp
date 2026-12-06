package com.heysada.rafiq.chat

import com.heysada.rafiq.model.Audience
import com.heysada.rafiq.model.KnowledgeEntry
import com.heysada.rafiq.model.Mention
import com.heysada.rafiq.model.NewMember
import com.heysada.rafiq.model.OutgoingMessage
import com.heysada.rafiq.model.PartAnswer
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.Thing
import com.heysada.rafiq.model.ThingRef
import com.heysada.rafiq.model.Visibility
import com.heysada.rafiq.net.ChatEvent
import com.heysada.rafiq.net.RafiqApi
import com.heysada.rafiq.net.RafiqException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlin.math.min

/** How long to wait before connecting again after the [attempt]th failure in a row. */
internal fun backoffMillis(attempt: Int): Long = min(MAX_BACKOFF_MILLIS, BASE_BACKOFF_MILLIS shl min(attempt - 1, MAX_SHIFT).coerceAtLeast(0))

private const val BASE_BACKOFF_MILLIS = 1_000L
private const val MAX_BACKOFF_MILLIS = 30_000L
private const val MAX_SHIFT = 5
private const val DELIVERY_TRIES = 3

/** How many messages a chat opens with, and each older page brings. */
internal const val PAGE_SIZE = 50

/** How often the viewer's typing is sent, at most. */
internal const val TYPING_EVERY_MILLIS = 3_000L

/** How long the others' typing shows without a new `typing` event. */
internal const val TYPING_SHOWN_MILLIS = 8_000L

/**
 * One open chat: its [state], kept current by the chat's stream, and what a person does in it.
 *
 * [start] reads the chat and follows its stream. The server ends the stream every few minutes and
 * a network drops it whenever it likes: the session connects again (a second after a clean end,
 * a growing wait after failures) and, once the new stream is open, reads what it missed with
 * `?after=<its last seq>`. While a run is working that read starts just before the run's first
 * message, because a message that only changed keeps its `seq`.
 */
@Suppress("TooManyFunctions")
public class ChatSession internal constructor(
    public val chatId: String,
    private val api: RafiqApi,
    private val calls: ClientCalls,
    private val viewer: suspend () -> String?,
    private val scope: CoroutineScope,
) {
    private val store = ChatStore()
    public val state: StateFlow<ChatState> = store.state
    private var job: Job? = null
    private var typingSent: Job? = null
    private var typingShown: Job? = null

    /** Reads the chat and follows it until [close]. Calling it again does nothing. */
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
                api.events(chatId).collect { event ->
                    heard = true
                    failures = 0
                    on(event)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                heard = false
                store.connection(Connection.Offline, e.message ?: e::class.simpleName)
            }
            // A stream that ended after it spoke ended on purpose; one that never did has failed.
            if (heard) {
                store.connection(Connection.Connecting)
                delay(BASE_BACKOFF_MILLIS)
            } else {
                failures++
                delay(backoffMillis(failures))
            }
        }
    }

    private suspend fun on(event: ChatEvent) {
        when (event) {
            ChatEvent.Opened -> {
                catchUp()
                store.connection(Connection.Live)
            }

            is ChatEvent.MessageChanged -> store.message(event.envelope)

            is ChatEvent.TurnChanged -> store.turn(event.turn)

            is ChatEvent.RunChanged -> {
                val before = store.state.value.run
                store.run(event.run)
                attend(event.run)
                // How many runs wait behind this one comes only with a read.
                if (!event.run.status.active && (before?.status?.active == true || store.state.value.queued > 0)) refresh()
            }

            is ChatEvent.AccessChanged -> reread()

            is ChatEvent.Typing -> {
                store.typing(event.people)
                // A stream that stops saying so (it dropped) doesn't leave someone typing for good.
                typingShown?.cancel()
                if (event.people.isNotEmpty()) {
                    typingShown = scope.launch {
                        delay(TYPING_SHOWN_MILLIS)
                        store.typing(emptyList())
                    }
                }
            }

            ChatEvent.Ping -> Unit
        }
    }

    /**
     * Reads the whole chat again: who reads it changed (made the team's, or private again), and
     * messages the viewer may now read were never streamed to them.
     */
    public suspend fun reread() {
        val read = api.chat(chatId, limit = PAGE_SIZE)
        store.read(read, paged = true)
        read.run?.let { attend(it) }
    }

    /**
     * Reads the page before the first message here. Nothing when none are left or a page is
     * already on its way; a failure leaves it to be asked again.
     */
    public suspend fun loadOlder() {
        val state = store.state.value
        val first = state.messages.firstOrNull() ?: return
        if (!state.hasMore || state.loadingOlder) return
        store.loadingOlder(true)
        try {
            store.read(api.chat(chatId, limit = PAGE_SIZE, before = first.seq), paged = true)
        } finally {
            store.loadingOlder(false)
        }
    }

    /** The owner's switch: [Visibility.Team] opens the chat to everyone of the client. */
    public suspend fun setVisibility(visibility: Visibility) {
        store.chat(api.updateChat(chatId, visibility = visibility))
        reread()
    }

    /**
     * Reads what the stream didn't say: the latest page the first time, then every message that changed
     * after the highest version seen (an edit or a message set aside while the stream was down
     * comes too). A server that doesn't know versions answers from the `seq` instead: the latest
     * run's first message, since a run changes its own messages as it goes.
     */
    private suspend fun catchUp() {
        val state = store.state.value
        val run = state.activeRun
        val runStart = run?.let { active -> state.messages.firstOrNull { it.runId == active.id }?.seq }
        val after = if (!state.loaded) 0 else min(state.lastSeq, (runStart ?: Long.MAX_VALUE) - 1).coerceAtLeast(0)
        val read =
            if (state.loaded) {
                api.chat(chatId, after, afterVersion = state.lastVersion)
            } else {
                api.chat(chatId, limit = PAGE_SIZE)
            }
        store.read(read, paged = !state.loaded)
        read.run?.let { attend(it) }
    }

    /** Reads the chat again: what changed after the highest version seen. */
    public suspend fun refresh() {
        val state = store.state.value
        val read = api.chat(chatId, state.lastSeq, afterVersion = state.lastVersion.takeIf { state.loaded })
        store.read(read)
        read.run?.let { attend(it) }
    }

    /** Makes the call [run] waits on, when it is this viewer's, off the stream's own path. */
    private suspend fun attend(run: Run) {
        val call = calls.pending(run, viewer()) ?: return
        scope.launch {
            calls.handle(call) { outcome ->
                var tries = 0
                while (true) {
                    try {
                        store.run(api.toolResult(chatId, run.id, call.id, outcome.content, outcome.isError))
                        break
                    } catch (e: RafiqException) {
                        // A refusal is final (the run moved on); a lost connection is tried again.
                        if (e.status != 0 || ++tries >= DELIVERY_TRIES) throw e
                        delay(backoffMillis(tries))
                    }
                }
            }
        }
    }

    // -- what a person does

    /** Writes to the team or to the AI. */
    public suspend fun send(
        text: String,
        to: Audience = Audience.Ai,
        mentions: List<Mention> = emptyList(),
        attachments: List<String> = emptyList(),
        replyTo: String? = null,
        requestId: String? = null,
        things: List<Thing> = emptyList(),
    ) {
        val named = things.map { ThingRef(it.uri, it.title) }
        // The app's client tools go with every message to the AI: its run may call them.
        val tools = if (to == Audience.Ai) calls.declared else null
        val sent = api.send(chatId, OutgoingMessage(text, to, mentions, attachments, replyTo, requestId, named, tools))
        store.message(sent.message)
        sent.run?.let { took(it) }
    }

    /**
     * The viewer is writing: the others see it. Call it on every change of the composer's words; it
     * goes at most once every three seconds, and a failure is dropped (it is only a hint).
     */
    public fun typing() {
        if (typingSent?.isActive == true) return
        typingSent = scope.launch {
            runCatching { api.typing(chatId) }.onFailure { if (it is CancellationException) throw it }
            delay(TYPING_EVERY_MILLIS)
        }
    }

    public suspend fun edit(messageId: String, text: String, rerun: Boolean = false) {
        val sent = api.editMessage(chatId, messageId, text, rerun)
        store.message(sent.message)
        sent.run?.let { took(it) }
        if (rerun) refresh()
    }

    /** Rates an answer `up` or `down` (null takes it back): shown at once, put back if refused. */
    public suspend fun rate(messageId: String, value: String?, comment: String = "") {
        val before = store.state.value.rated[messageId]
        store.rate(messageId, value)
        try {
            api.rate(chatId, messageId, value, comment)
        } catch (e: RafiqException) {
            store.rate(messageId, before)
            throw e
        }
    }

    public suspend fun regenerate(messageId: String) {
        took(api.regenerate(chatId, messageId))
        refresh()
    }

    /** Answers the part the run waits on. */
    public suspend fun answer(messageId: String, partId: String, value: JsonElement) {
        took(api.answer(chatId, PartAnswer(messageId, partId, value)))
    }

    /** Escape: the viewer's newest message goes, with the answer begun after it, and their runs stop. */
    public suspend fun unsend(messageId: String) {
        store.message(api.unsend(chatId, messageId))
        refresh()
    }

    public suspend fun stop() {
        val run = store.state.value.activeRun ?: return
        took(api.stopRun(chatId, run.id))
    }

    public suspend fun teach(messageId: String, title: String? = null): KnowledgeEntry = api.teach(chatId, messageId, title)

    public suspend fun upload(name: String, contentType: String, bytes: ByteArray, durationMillis: Long? = null): com.heysada.rafiq.model.ChatFile =
        api.upload(chatId, name, contentType, bytes, durationMillis)

    /** The viewer has read everything that is here. */
    public suspend fun markRead() {
        val seq = store.state.value.lastSeq
        if (seq > 0) api.markRead(chatId, seq)
    }

    public suspend fun rename(title: String) {
        store.chat(api.updateChat(chatId, title = title))
    }

    public suspend fun archive(archived: Boolean = true) {
        store.chat(api.updateChat(chatId, archived = archived))
    }

    public suspend fun addMember(subject: String, name: String = "") {
        api.addMember(chatId, NewMember(subject, name))
        store.members(api.members(chatId))
    }

    public suspend fun removeMember(subject: String) {
        api.removeMember(chatId, subject)
        if (subject != viewer()) store.members(api.members(chatId))
    }

    private suspend fun took(run: Run) {
        store.run(run)
        attend(run)
    }
}
