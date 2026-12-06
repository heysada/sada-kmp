package com.heysada.sanad

import com.heysada.core.CoreJson
import com.heysada.core.Outcome
import com.heysada.core.Transport
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.sse.SSEClientException
import io.ktor.client.plugins.sse.sse
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import ui.view.BundleAnswer

/** The version every call reports (`X-App-SDK`). */
public const val SDK_VERSION: String = "0.1.0"

/** One server-sent event of `/sdk/v1/events`. */
public data class LiveEvent(
    val event: String,
    val data: String,
    val id: String?,
)

/** How a live stream ended: it [Ended] (reconnect), or the service [Refused] it (don't). */
public sealed class StreamEnd {
    public data object Ended : StreamEnd()

    public data class Refused(val status: Int) : StreamEnd()
}

/**
 * sanad-support's `/sdk/v1` routes over the core's [Transport]. Never throws: every problem comes
 * back as a `Failure`. [userToken] is the signed-in user's token from the platform's identify (sent
 * as `X-User-Token`): with it the user's conversations follow them to every device.
 */
// One function per route of the contract: the class is the API, not a smell.
@Suppress("TooManyFunctions")
public class SanadApi(
    base: String,
    private val key: String,
    private val install: String,
    private val platform: String,
    private val userToken: () -> String? = { null },
    client: HttpClient = HttpClient(),
) {
    private val appHeaders: Map<String, String> =
        mapOf("X-App-Key" to key, "X-App-Install" to install, "X-App-SDK" to "$platform/$SDK_VERSION", "Accept" to "application/json")
    private val transport = Transport(base, appHeaders, client)

    // The live stream stays open for minutes: no request timeout, and a read waits past the
    // service's heartbeat (every 15 s) before it counts the connection as gone.
    private val stream =
        client.config {
            install(SSE)
            install(HttpTimeout) {
                requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                socketTimeoutMillis = STREAM_SILENCE_MS
            }
        }
    private val plain = client

    /** Where a path the service sent (an attachment's signed link) lives. */
    public fun resolve(path: String): String = if (path.startsWith("http://") || path.startsWith("https://")) path else transport.url(path)

    private fun who(): Map<String, String> = userToken()?.takeIf { it.isNotEmpty() }?.let { mapOf("X-User-Token" to it) } ?: emptyMap()

    private fun <T> read(serializer: KSerializer<T>): (JsonElement) -> T = { CoreJson.decodeFromJsonElement(serializer, it) }

    private suspend fun <T> get(
        path: String,
        serializer: KSerializer<T>,
    ): Outcome<T> = transport.call(HttpMethod.Get, path, null, who(), parse = read(serializer))

    private suspend fun <T> post(
        path: String,
        body: JsonElement?,
        serializer: KSerializer<T>,
    ): Outcome<T> = transport.call(HttpMethod.Post, path, body ?: JsonObject(emptyMap()), who(), parse = read(serializer))

    private fun q(name: String, value: String?): String = value?.let { "$name=${it.encodeURLParameter()}" } ?: ""

    private fun query(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString("&").let { if (it.isEmpty()) "" else "?$it" }

    private fun id(value: String): String = value.encodeURLPathPart()

    /** The app's config with the contact form in [lang], and the answer as it came (saved for offline). */
    public suspend fun config(lang: String? = null): Outcome<Pair<SupportConfig, String>> =
        transport.call(HttpMethod.Get, "/sdk/v1/config" + query(q("lang", lang)), null, emptyMap()) {
            CoreJson.decodeFromJsonElement(SupportConfig.serializer(), it) to it.toString()
        }

    /** The app's design bundle as sent, revalidated with the ETag held (a 304 keeps it). Throws offline: the keeper says the read failed. */
    public suspend fun designBundle(etag: String?): BundleAnswer {
        val response =
            plain.get(transport.url("/sdk/v1/design/bundle")) {
                appHeaders.forEach { (k, v) -> header(k, v) }
                if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
            }
        return BundleAnswer(response.status.value, response.bodyAsText(), response.headers[HttpHeaders.ETag] ?: etag)
    }

    public suspend fun answer(body: AnswerIn): Outcome<AnswerOut> = post("/sdk/v1/answers", CoreJson.encodeToJsonElement(body), AnswerOut.serializer())

    /** The ticket, and at most one screenshot, straight from memory: nothing is written to disk on the way. */
    public suspend fun send(
        ticket: TicketIn,
        screenshot: ByteArray?,
    ): Outcome<TicketCreated> =
        multipart("/sdk/v1/tickets", TicketCreated.serializer()) {
            append("payload", CoreJson.encodeToString(TicketIn.serializer(), ticket))
            if (screenshot != null) append("screenshot", screenshot, fileHeaders("screenshot.png", "image/png"))
        }

    public suspend fun conversations(userId: String? = null): Outcome<List<Conversation>> =
        get("/sdk/v1/conversations" + query(q("user_id", userId)), ListSerializer(Conversation.serializer()))

    public suspend fun conversation(id: String): Outcome<Conversation> = get("/sdk/v1/conversations/${id(id)}", Conversation.serializer())

    public suspend fun message(
        conversation: String,
        text: String,
    ): Outcome<Message> = post("/sdk/v1/conversations/${id(conversation)}/messages", CoreJson.encodeToJsonElement(MessageIn(text)), Message.serializer())

    /** An image (PNG or JPEG) with optional words. */
    public suspend fun image(
        conversation: String,
        bytes: ByteArray,
        name: String,
        contentType: String,
        text: String = "",
    ): Outcome<Message> =
        multipart("/sdk/v1/conversations/${id(conversation)}/attachments", Message.serializer()) {
            append("file", bytes, fileHeaders(name, contentType))
            if (text.isNotEmpty()) append("text", text)
        }

    /** The user is typing (the team sees it for a few seconds). Fire and forget. */
    public suspend fun typing(conversation: String): Boolean = fire("/sdk/v1/conversations/${id(conversation)}/typing", null)

    /** The user read the conversation up to [messageId] (its newest when null). */
    public suspend fun seen(
        conversation: String,
        messageId: String? = null,
    ): Boolean = fire("/sdk/v1/conversations/${id(conversation)}/seen", CoreJson.encodeToString(SeenIn.serializer(), SeenIn(messageId)))

    // A call answered with no body (204): whether it was taken.
    private suspend fun fire(
        path: String,
        json: String?,
    ): Boolean =
        try {
            plain
                .post(transport.url(path)) {
                    (appHeaders + who()).forEach { (k, v) -> header(k, v) }
                    if (json != null) setBody(TextContent(json, ContentType.Application.Json))
                }.status.value in OK
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            false
        }

    public suspend fun unread(): Outcome<Unread> = get("/sdk/v1/unread", Unread.serializer())

    public suspend fun home(lang: String? = null): Outcome<Home> = get("/sdk/v1/home" + query(q("lang", lang)), Home.serializer())

    public suspend fun articles(
        search: String? = null,
        collection: String? = null,
        lang: String? = null,
    ): Outcome<List<ArticleCard>> =
        get(
            "/sdk/v1/articles" + query(q("q", search?.trim()?.ifEmpty { null }), q("collection", collection), q("lang", lang)),
            ListSerializer(ArticleCard.serializer()),
        )

    public suspend fun article(id: String): Outcome<Article> = get("/sdk/v1/articles/${id(id)}", Article.serializer())

    /**
     * Reads `/sdk/v1/events` until it ends, handing each event to [onEvent]. [lastEventId] resumes
     * after what was seen. Never throws (a cancellation ends it): no network is [StreamEnd.Ended].
     */
    public suspend fun events(
        lastEventId: String?,
        onEvent: (LiveEvent) -> Unit,
    ): StreamEnd =
        try {
            stream.sse(transport.url("/sdk/v1/events"), request = {
                (appHeaders + who()).forEach { (k, v) -> header(k, v) }
                header(HttpHeaders.Accept, "text/event-stream")
                if (lastEventId != null) header("Last-Event-ID", lastEventId)
            }) {
                incoming.collect { e ->
                    val data = e.data ?: return@collect
                    onEvent(LiveEvent(e.event ?: "message", data, e.id))
                }
            }
            StreamEnd.Ended
        } catch (e: CancellationException) {
            throw e
        } catch (e: SSEClientException) {
            val status = e.response?.status?.value
            if (status != null && status in REFUSED && status != TOO_MANY) StreamEnd.Refused(status) else StreamEnd.Ended
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            log("events: ${e::class.simpleName}")
            StreamEnd.Ended
        }

    // A multipart form (an image, a ticket with its screenshot). The core's Transport.call drops a
    // `build` (inside Ktor's request block `build()` is HttpRequestBuilder's own), so until the core
    // applies it this goes through the client itself, with the core's reading of an answer.
    // A multipart body (the parts' bytes straight from memory) on the core's call: its headers, timeout,
    // offline and refusal reading, like every other route.
    private suspend fun <T> multipart(
        path: String,
        serializer: KSerializer<T>,
        parts: io.ktor.client.request.forms.FormBuilder.() -> Unit,
    ): Outcome<T> =
        transport.call(HttpMethod.Post, path, null, who(), build = { setBody(MultiPartFormDataContent(formData(parts))) }, parse = read(serializer))

    private fun fileHeaders(
        name: String,
        contentType: String,
    ): Headers =
        Headers.build {
            append(HttpHeaders.ContentType, ContentType.parse(contentType).toString())
            append(HttpHeaders.ContentDisposition, "filename=\"${name.replace("\"", "")}\"")
        }

    internal companion object {
        // A bad key, a revoked app, a token that isn't the user's: retrying won't help. A 429 and a 5xx will.
        val REFUSED = 400..499
        const val TOO_MANY = 429
        val OK = 200..299
        const val STREAM_SILENCE_MS = 45_000L
    }
}

internal expect fun log(message: String)
