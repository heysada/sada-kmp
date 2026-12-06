package com.heysada.rafiq.net

import com.heysada.rafiq.chat.deviceTimeZone
import com.heysada.rafiq.model.RafiqJson
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.content.ByteArrayContent
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A request the server refused, or an answer the SDK couldn't read. [status] 0: no answer at all. */
public class RafiqException(
    public val status: Int,
    public val code: String?,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * The session JWT, from the host. The host's backend mints it with its own secret; the SDK only
 * asks for it, keeps it in memory and asks again when the server refuses it.
 */
internal class SessionTokens(private val provider: suspend () -> String) {
    private val mutex = Mutex()
    private var token: String? = null

    suspend fun current(): String = mutex.withLock { token ?: provider().also { token = it } }

    /** A token after [stale] was refused: the one another request already fetched, or a new one. */
    suspend fun renew(stale: String): String = mutex.withLock {
        val held = token
        if (held != null && held != stale) held else provider().also { token = it }
    }
}

/** What a request sends as its body. */
internal sealed interface Body {
    data class Json(val value: JsonElement) : Body

    class Raw(val bytes: ByteArray, val contentType: String) : Body
}

/** The header the person's time zone goes in (an IANA name): the assistant says times in it. */
internal const val TIME_ZONE_HEADER = "X-Time-Zone"

internal class Http(
    val client: HttpClient,
    baseUrl: String,
    private val tokens: SessionTokens,
    /** The device's time zone, sent with every call; null sends none. */
    private val zone: String? = deviceTimeZone(),
) {
    val baseUrl: String = baseUrl.trimEnd('/')

    /**
     * One call with the session's token. A 401 asks the host for the session again, once, and
     * sends the same request with it; a second 401 is the caller's to handle.
     */
    suspend fun call(
        method: HttpMethod,
        path: String,
        query: Map<String, Any?> = emptyMap(),
        body: Body? = null,
    ): String {
        val first = tokens.current()
        var answer = send(method, path, query, body, first)
        if (answer.first == HttpStatusCode.Unauthorized) {
            answer = send(method, path, query, body, tokens.renew(first))
        }
        val (status, text) = answer
        if (!status.isSuccess()) throw refusal(status.value, text)
        return text
    }

    /**
     * A read that may be answered "unchanged": [etag] goes as `If-None-Match`, and a 304 comes back
     * as its status with no text. The answer's own ETag comes with it.
     */
    suspend fun revalidate(path: String, etag: String?): Triple<Int, String, String?> {
        suspend fun once(token: String) = client.request(baseUrl + path) {
            this.method = HttpMethod.Get
            authorize(token)
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
        }
        val first = tokens.current()
        var response = once(first)
        if (response.status == HttpStatusCode.Unauthorized) response = once(tokens.renew(first))
        val status = response.status
        if (status == HttpStatusCode.NotModified) return Triple(status.value, "", etag)
        val text = response.bodyAsText()
        if (!status.isSuccess()) throw refusal(status.value, text)
        return Triple(status.value, text, response.headers[HttpHeaders.ETag])
    }

    /** The token for a request [call] can't make (the event stream), and its renewal. */
    suspend fun token(): String = tokens.current()

    suspend fun renew(stale: String): String = tokens.renew(stale)

    fun HttpRequestBuilder.authorize(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
        // The person's time zone: the assistant says times in it.
        zone?.let { header(TIME_ZONE_HEADER, it) }
    }

    private suspend fun send(
        method: HttpMethod,
        path: String,
        query: Map<String, Any?>,
        body: Body?,
        token: String,
    ): Pair<HttpStatusCode, String> {
        val response = client.request(baseUrl + path) {
            this.method = method
            authorize(token)
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            query.forEach { (key, value) -> if (value != null) parameter(key, value) }
            when (body) {
                is Body.Json -> setBody(TextContent(RafiqJson.encodeToString(JsonElement.serializer(), body.value), ContentType.Application.Json))
                is Body.Raw -> setBody(ByteArrayContent(body.bytes, ContentType.parse(body.contentType)))
                null -> Unit
            }
        }
        return response.status to response.bodyAsText()
    }
}

/** The server's refusal as an exception: its `detail` (or `message`, `title`) and `code` when it has them. */
internal fun refusal(status: Int, text: String): RafiqException {
    val body = runCatching { RafiqJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
    // The service's own shape nests it: `{"error": {"code", "message"}}`.
    val problem = (body?.get("error") as? JsonObject) ?: body
    fun word(key: String): String? = (problem?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    val detail = when (val found = problem?.get("detail")) {
        is JsonArray -> found.joinToString("; ") { ((it as? JsonObject)?.get("msg") as? JsonPrimitive)?.content ?: it.toString() }
        else -> word("detail")
    }
    return RafiqException(status, word("code"), detail ?: word("message") ?: word("title") ?: "HTTP $status")
}

/**
 * [url] as one the app can open: a file link the server gave relative to itself is put under
 * [baseUrl]; an absolute one is left alone.
 */
public fun resolveUrl(baseUrl: String, url: String): String = when {
    "://" in url.substringBefore('?') -> url
    url.startsWith("data:") -> url
    url.startsWith("/") -> origin(baseUrl) + url
    else -> baseUrl.trimEnd('/') + "/" + url
}

/** `https://host:port` of [url]. */
internal fun origin(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return url.trimEnd('/')
    val pathStart = url.indexOf('/', schemeEnd + "://".length)
    return if (pathStart < 0) url else url.substring(0, pathStart)
}
