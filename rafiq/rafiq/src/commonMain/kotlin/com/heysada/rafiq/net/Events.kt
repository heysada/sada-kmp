package com.heysada.rafiq.net

import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.Person
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.TurnOut
import com.heysada.rafiq.model.Visibility
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a chat's stream says. */
public sealed interface ChatEvent {
    /** A message was written or changed: the whole envelope. */
    public data class MessageChanged(val envelope: MessageEnvelope) : ChatEvent

    /** An assistant turn's work box looks otherwise: one of its messages, or the run, changed. */
    public data class TurnChanged(val turn: TurnOut) : ChatEvent

    /** The AI's run changed. */
    public data class RunChanged(val run: Run) : ChatEvent

    /**
     * Who reads the chat changed (the owner made it the team's, or private again): read the whole
     * chat again, since messages the viewer may now read were never streamed.
     */
    public data class AccessChanged(val visibility: Visibility, val visibleFromSeq: Long?) : ChatEvent

    /** Who else is writing in the chat now (the viewer is never among them); empty: no one. */
    public data class Typing(val people: List<Person>) : ChatEvent

    /** The stream is open: from here on nothing is missed. */
    public data object Opened : ChatEvent

    /** The server's keep-alive. */
    public data object Ping : ChatEvent
}

/** What the stream of the viewer's chat list says. */
public sealed interface ChatListEvent {
    /** A chat came, went or changed (a message, a rename, a run's step): read the list again. */
    public data object Changed : ChatListEvent

    /** The stream is open: from here on nothing is missed. */
    public data object Opened : ChatListEvent

    /** The server's keep-alive. */
    public data object Ping : ChatListEvent
}

/** `GET /v1/chats/{id}/events` and `GET /v1/chats/events` as events. */
internal class EventStream(private val http: Http) {
    /**
     * One connection: [ChatEvent.Opened] once the server answers, then its events until it ends the
     * stream (it does, by design, every few minutes) or the connection drops (which throws). A 401
     * asks for the session again, once.
     */
    fun connect(chatId: String): Flow<ChatEvent> = stream("/v1/chats/$chatId/events", ChatEvent.Opened, ::chatEvent)

    /** One connection to the chat list's stream, as [connect] is to a chat's. */
    fun connectList(): Flow<ChatListEvent> = stream("/v1/chats/events", ChatListEvent.Opened, ::chatListEvent)

    private fun <T> stream(path: String, opened: T, read: (SseEvent) -> T?): Flow<T> = channelFlow {
        // A channel, not a plain flow: the engine may read the response on its own dispatcher (iOS does).
        val first = http.token()
        if (!open(path, first, opened, read, ::send)) {
            if (!open(path, http.renew(first), opened, read, ::send)) throw RafiqException(HttpStatusCode.Unauthorized.value, null, "HTTP 401")
        }
    }

    /** False when the server refused the token. */
    private suspend fun <T> open(path: String, token: String, opened: T, read: (SseEvent) -> T?, emit: suspend (T) -> Unit): Boolean {
        var authorized = true
        http.client.prepareGet("${http.baseUrl}$path") {
            with(http) { authorize(token) }
            header(HttpHeaders.Accept, "text/event-stream")
            header(HttpHeaders.CacheControl, "no-cache")
            // The stream stays open for minutes and is quiet between pings.
            timeout {
                requestTimeoutMillis = STREAM_MILLIS
                socketTimeoutMillis = QUIET_MILLIS
            }
        }.execute { response ->
            if (response.status == HttpStatusCode.Unauthorized) {
                authorized = false
                return@execute
            }
            if (!response.status.isSuccess()) throw refusal(response.status.value, response.bodyAsText())
            emit(opened)
            val channel = response.bodyAsChannel()
            val parser = SseParser()
            val buffer = ByteArray(BUFFER_BYTES)
            do {
                val count = channel.readAvailable(buffer)
                if (count > 0) parser.feed(buffer.copyOf(count)).mapNotNull(read).forEach { emit(it) }
            } while (count >= 0)
        }
        return authorized
    }

    private companion object {
        const val BUFFER_BYTES = 8 * 1024
        const val STREAM_MILLIS = 60 * 60 * 1000L
        const val QUIET_MILLIS = 90 * 1000L
    }
}

/** An event the SDK knows, or null: one it doesn't know, or can't read, is skipped. */
internal fun chatEvent(event: SseEvent): ChatEvent? = runCatching {
    when (event.event) {
        "message" -> ChatEvent.MessageChanged(RafiqJson.decodeFromString(MessageEnvelope.serializer(), event.data))

        "activity" -> ChatEvent.TurnChanged(RafiqJson.decodeFromString(TurnOut.serializer(), event.data))

        "run" -> ChatEvent.RunChanged(RafiqJson.decodeFromString(Run.serializer(), event.data))

        "chat" -> RafiqJson.decodeFromString(Access.serializer(), event.data).let {
            ChatEvent.AccessChanged(it.visibility, it.visibleFromSeq)
        }

        "typing" -> ChatEvent.Typing(RafiqJson.decodeFromString(TypingNow.serializer(), event.data).typing)

        "ping" -> ChatEvent.Ping

        else -> null
    }
}.getOrNull()

/** A list event the SDK knows, or null. */
internal fun chatListEvent(event: SseEvent): ChatListEvent? = when (event.event) {
    "chats" -> ChatListEvent.Changed
    "ping" -> ChatListEvent.Ping
    else -> null
}

/** The `typing` event's body. */
@Serializable
private data class TypingNow(val typing: List<Person> = emptyList())

/** The `chat` event's body. */
@Serializable
private data class Access(
    val visibility: Visibility = Visibility.Unknown,
    @SerialName("visible_from_seq") val visibleFromSeq: Long? = null,
)
