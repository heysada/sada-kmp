package com.heysada.rafiq

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf

/** A request the fake server saw: what the tests assert on. */
internal data class Seen(
    val method: String,
    val path: String,
    val query: String,
    val auth: String?,
    val body: String,
    val contentType: String?,
    val zone: String? = null,
    val ifNoneMatch: String? = null,
)

internal fun HttpRequestData.seen(): Seen {
    val bytes = when (val content = body) {
        is OutgoingContent.ByteArrayContent -> content.bytes()
        else -> ByteArray(0)
    }
    return Seen(
        method.value,
        url.encodedPath,
        url.encodedQuery,
        headers[HttpHeaders.Authorization],
        bytes.decodeToString(),
        body.contentType?.toString(),
        headers["X-Time-Zone"],
        headers[HttpHeaders.IfNoneMatch],
    )
}

internal fun MockRequestHandleScope.json(text: String, status: HttpStatusCode = HttpStatusCode.OK): HttpResponseData =
    respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))

/**
 * What the fake server saw, safe to read while it still serves: each request replaces the list
 * instead of growing it, so a test's `waitUntil` never iterates a list the engine's thread is
 * adding to (a ConcurrentModificationException failed TeamChatUiTest at random, 362).
 */
internal class SeenLog : AbstractList<Seen>() {
    private var items: List<Seen> = emptyList()
    override val size: Int get() = items.size
    override fun get(index: Int): Seen = items[index]
    override fun iterator(): Iterator<Seen> = items.iterator()
    fun add(s: Seen) {
        items = items + s
    }
}

internal fun engine(handler: suspend MockRequestHandleScope.(Seen) -> HttpResponseData): Pair<MockEngine, List<Seen>> {
    val seen = SeenLog()
    val engine = MockEngine { request ->
        val s = request.seen()
        seen.add(s)
        handler(s)
    }
    return engine to seen
}

internal const val RUN_JSON = """{"id":"r1","status":"running","started_by":"u-1","created_at":"2026-10-12T09:30:00Z"}"""
