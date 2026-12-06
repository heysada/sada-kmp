package com.heysada.core

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// The one way an SDK talks to its service. It never throws: every problem comes back as a Failure.

/** Why a call didn't succeed. [Offline] is worth retrying later; [Rejected] is not (except a 429). */
public sealed class Failure {
    public data object Offline : Failure()

    public data class Rejected(
        val status: Int,
        val code: String,
        val message: String,
        val retryAfter: Int? = null,
    ) : Failure()
}

/** A call's outcome: [Ok] with the parsed answer, or [Err] with why not. */
public sealed class Outcome<out T> {
    public data class Ok<out T>(val value: T) : Outcome<T>()

    public data class Err(val failure: Failure) : Outcome<Nothing>()
}

/** The JSON settings every SDK reads and writes with: unknown keys are a newer server's, not an error. */
public val CoreJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

public class Transport(
    base: String,
    /** Sent with every request: the app key, the SDK's name and version. */
    public val headers: Map<String, String>,
    client: HttpClient = HttpClient(),
    public val timeout: Duration = DEFAULT_TIMEOUT,
) {
    public val base: String = base.trimEnd('/')

    // Ktor's own timeout (on the engine's clock), not a coroutine one: it covers connect, the
    // request and the answer, and fails as an I/O error, which is Offline.
    private val client: HttpClient =
        client.config { install(HttpTimeout) { requestTimeoutMillis = timeout.inWholeMilliseconds } }

    public fun url(path: String): String = base + path

    public suspend fun <T> getJson(
        path: String,
        parse: (JsonObject) -> T,
    ): Outcome<T> = call(HttpMethod.Get, path, null, emptyMap()) { parse(it.jsonObject) }

    /** A GET whose answer is a JSON array of objects, each read with [parse]. */
    public suspend fun <T> getJsonList(
        path: String,
        parse: (JsonObject) -> T,
    ): Outcome<List<T>> =
        call(HttpMethod.Get, path, null, emptyMap()) { body ->
            (body as JsonArray).map { parse(it.jsonObject) }
        }

    /** [extra] headers go with this call only (say, the end user's `X-User-Hash`). */
    public suspend fun <T> postJson(
        path: String,
        body: JsonElement,
        extra: Map<String, String> = emptyMap(),
        parse: (JsonObject) -> T,
    ): Outcome<T> = call(HttpMethod.Post, path, body, extra) { parse(it.jsonObject) }

    public suspend fun <T> putJson(
        path: String,
        body: JsonElement,
        extra: Map<String, String> = emptyMap(),
        parse: (JsonObject) -> T,
    ): Outcome<T> = call(HttpMethod.Put, path, body, extra) { parse(it.jsonObject) }

    /** Any request: [build] adds what the helpers above don't (a multipart body, say). */
    public suspend fun <T> call(
        method: HttpMethod,
        path: String,
        body: JsonElement?,
        extra: Map<String, String>,
        build: HttpRequestBuilder.() -> Unit = {},
        parse: (JsonElement) -> T,
    ): Outcome<T> {
        // No network, DNS, TLS, a timeout: later.
        val (status, text) =
            orNull {
                val response: HttpResponse =
                    client.request(url(path)) {
                        this.method = method
                        (this@Transport.headers + extra).forEach { (k, v) -> header(k, v) }
                        if (body != null) {
                            setBody(TextContent(CoreJson.encodeToString(JsonElement.serializer(), body), ContentType.Application.Json))
                        }
                        // Not a bare `build()`: inside this block that is HttpRequestBuilder's own
                        // build(), which returns the request data and never runs the caller's lambda.
                        build(this)
                    }
                response.status.value to response.bodyAsText()
            } ?: return Outcome.Err(Failure.Offline)
        return when {
            status in OK_RANGE -> parsed(text, parse)

            // the service is down: later
            status >= SERVER_ERROR -> Outcome.Err(Failure.Offline)

            else -> Outcome.Err(rejected(status, text))
        }
    }

    private fun <T> parsed(
        text: String,
        parse: (JsonElement) -> T,
    ): Outcome<T> =
        // Not what we can read (a captive portal's page, say): later.
        orNull { Outcome.Ok(parse(CoreJson.parseToJsonElement(text))) } ?: Outcome.Err(Failure.Offline)

    public companion object {
        public val DEFAULT_TIMEOUT: Duration = 20.seconds
        private val OK_RANGE = 200..299
        private const val SERVER_ERROR = 500
    }
}

/** The service's error envelope `{"error": {code, message, context: {retry_after}}}`, or the status alone. */
internal fun rejected(
    status: Int,
    text: String,
): Failure.Rejected {
    val error =
        runCatching { CoreJson.parseToJsonElement(text).jsonObject["error"]?.jsonObject }.getOrNull()
    val code = runCatching { error?.get("code")?.jsonPrimitive?.content }.getOrNull() ?: "http_error"
    val message = runCatching { error?.get("message")?.jsonPrimitive?.content }.getOrNull() ?: "HTTP $status"
    val retryAfter =
        runCatching {
            error?.get("context")?.jsonObject?.get("retry_after")?.jsonPrimitive?.let { it.intOrNull ?: it.content.toDouble().toInt() }
        }.getOrNull()
    return Failure.Rejected(status, code, message, retryAfter)
}

/** [Delivery] for an [Outcome]: offline or a 429 waits; any other refusal is dropped. */
public fun deliveryOf(outcome: Outcome<*>): Delivery =
    when (outcome) {
        is Outcome.Ok -> Delivery.SENT

        is Outcome.Err ->
            when (val f = outcome.failure) {
                Failure.Offline -> Delivery.LATER
                is Failure.Rejected -> if (f.status == TOO_MANY_REQUESTS) Delivery.LATER else Delivery.DROPPED
            }
    }

private const val TOO_MANY_REQUESTS = 429
