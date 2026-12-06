package com.heysada.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

internal fun MockRequestHandleScope.reply(
    body: String,
    status: Int = 200,
): HttpResponseData = respond(body, HttpStatusCode.fromValue(status), headersOf(HttpHeaders.ContentType, "application/json"))

internal fun transport(answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): Transport =
    Transport("https://s.example/", mapOf("X-App-Key" to "k"), HttpClient(MockEngine { answer(it) }))

internal fun HttpRequestData.text(): String = (body as TextContent).text

private fun obj(vararg pairs: Pair<String, Any>): JsonObject =
    buildJsonObject {
        pairs.forEach { (k, v) -> put(k, if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString())) }
    }

class TransportTest {
    @Test
    fun sendsItsHeaders_2xxParses_5xxAndTransportErrorsAreOffline() =
        runTest {
            lateinit var seen: HttpRequestData
            val ok =
                transport {
                    seen = it
                    reply("""{"n":1}""", 202)
                }.postJson("/a", obj("x" to 1)) { it.getValue("n").jsonPrimitive.int }
            assertEquals(Outcome.Ok(1), ok)
            assertEquals("https://s.example/a", seen.url.toString())
            assertEquals("k", seen.headers["X-App-Key"])
            assertTrue((seen.body as TextContent).contentType.toString().startsWith("application/json"))
            assertEquals("""{"x":1}""", seen.text())

            assertEquals(Outcome.Err(Failure.Offline), transport { reply("{}", 503) }.getJson("/a") { it })
            assertEquals(Outcome.Err(Failure.Offline), transport { error("no route") }.getJson("/a") { it })
            assertEquals(Outcome.Err(Failure.Offline), transport { reply("<html>") }.getJson("/a") { it })
        }

    @Test
    fun callRunsTheCallersBuild_aMultipartBodyReachesTheWire() =
        runTest {
            lateinit var seen: HttpRequestData
            val ok =
                transport {
                    seen = it
                    reply("""{"n":2}""")
                }.call(HttpMethod.Post, "/upload", null, emptyMap(), build = {
                    header("X-Built", "yes")
                    setBody(MultiPartFormDataContent(formData { append("note", "hi") }))
                }) { it.jsonObject.getValue("n").jsonPrimitive.int }
            assertEquals(Outcome.Ok(2), ok)
            assertEquals("yes", seen.headers["X-Built"])
            assertIs<MultiPartFormDataContent>(seen.body)
            assertEquals("k", seen.headers["X-App-Key"])
        }

    @Test
    fun a4xxIsRejectedWithTheErrorEnvelopeOrTheStatusAlone() =
        runTest {
            val limited =
                transport {
                    reply("""{"error":{"code":"rate_limited","message":"slow down","context":{"retry_after":30}}}""", 429)
                }.getJson("/a") { it }
            assertEquals(Outcome.Err(Failure.Rejected(429, "rate_limited", "slow down", 30)), limited)
            val html = transport { reply("<h1>no</h1>", 403) }.getJson("/a") { it }
            assertEquals(Outcome.Err(Failure.Rejected(403, "http_error", "HTTP 403")), html)
            assertEquals(Delivery.LATER, deliveryOf(limited))
            assertEquals(Delivery.DROPPED, deliveryOf(html))
            assertEquals(Delivery.SENT, deliveryOf(Outcome.Ok(1)))
        }

    @Test
    fun aJsonArrayParsesItemByItem_anObjectWhereAnArrayBelongsIsNot() =
        runTest {
            val list = transport { reply("""[{"n":1},{"n":2}]""") }.getJsonList("/a") { it.getValue("n").jsonPrimitive.int }
            assertEquals(Outcome.Ok(listOf(1, 2)), list)
            assertEquals(Outcome.Err(Failure.Offline), transport { reply("""{"n":1}""") }.getJsonList("/a") { it })
            assertEquals(Outcome.Err(Failure.Offline), transport { reply("[1]") }.getJson("/a") { it })
        }
}

class QueueTest {
    private val t0 = Instant.parse("2026-09-25T00:00:00Z")

    private fun BoundedQueue.ints(key: String = "i") = suspend { load().map { it.getValue(key).jsonPrimitive.content } }

    @Test
    fun refusesPastItsCount_forgetsPastItsAge_neverQueuesAnOversizedItem() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 3, maxAge = 3.days, maxBytes = 40)
            repeat(3) { assertTrue(q.push(obj("i" to it), now = t0)) }
            assertFalse(q.push(obj("i" to 3), now = t0))
            assertFalse(q.push(obj("big" to "x".repeat(64)), now = t0))
            assertEquals(3, q.load(now = t0 + 2.days).size)
            assertTrue(q.load(now = t0 + 3.days).isEmpty())
        }

    @Test
    fun dropOldestMakesRoomInstead() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 2, maxAge = 7.days, whenFull = WhenFull.DROP_OLDEST)
            repeat(4) { assertTrue(q.push(obj("i" to it))) }
            assertEquals(listOf("2", "3"), q.ints()())
        }

    @Test
    fun flushGoesOldestFirstInBatches_stopsOnLater_dropsRefusals() =
        runTest {
            val store = MemoryStore()
            val q = BoundedQueue(store, key = "q", maxItems = 10, maxAge = 7.days)
            listOf("a", "b", "c", "d", "e").forEach { q.push(obj("m" to it)) }
            val outcomes = ArrayDeque(listOf(Delivery.SENT, Delivery.DROPPED, Delivery.LATER))
            val batches = mutableListOf<List<String>>()
            val sent =
                q.flush(batch = 2) { items ->
                    batches += items.map { it.getValue("m").jsonPrimitive.content }
                    outcomes.removeFirst()
                }
            assertEquals(2, sent)
            assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")), batches)
            assertEquals(listOf("e"), q.ints("m")())
            assertEquals(1, q.flush { Delivery.SENT })
            assertFalse("q" in store.data)
        }

    @Test
    fun anItemPushedWhileAFlushIsSendingIsKept() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 10, maxAge = 7.days)
            q.push(obj("m" to "a"))
            val sent =
                q.flush {
                    q.push(obj("m" to "during"))
                    Delivery.SENT
                }
            assertEquals(1, sent)
            assertEquals(listOf("during"), q.ints("m")())
        }

    @Test
    fun aFlushAskedForWhileOneRunsWaitsForItThenSendsWhatWasPushedMeanwhile() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 10, maxAge = 7.days)
            q.push(obj("m" to "a"))
            val seen = mutableListOf<String>()
            var second: Deferred<Int>? = null
            lateinit var send: suspend (List<JsonObject>) -> Delivery
            send = { items ->
                val m = items.first().getValue("m").jsonPrimitive.content
                seen += m
                if (m == "a") {
                    q.push(obj("m" to "during"))
                    second = async { q.flush(send = send) } // the app coming back online meanwhile
                }
                Delivery.SENT
            }
            assertEquals(1, q.flush(send = send))
            // When the second returns, what it was asked for has been sent: "not later" is delivered.
            assertEquals(1, second!!.await())
            assertEquals(listOf("a", "during"), seen)
            assertTrue(q.load().isEmpty())
        }

    @Test
    fun aFlushAskedForWhileOneStopsOnLaterTriesItselfAndSaysLaterToo() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 10, maxAge = 7.days)
            q.push(obj("m" to "a"))
            var calls = 0
            var second: Deferred<Int>? = null
            lateinit var send: suspend (List<JsonObject>) -> Delivery
            send = {
                calls++
                if (calls == 1) second = async { q.flush(send = send) }
                Delivery.LATER
            }
            assertEquals(0, q.flush(send = send))
            assertEquals(0, second!!.await())
            assertEquals(2, calls)
            assertEquals(1, q.load().size)
        }

    @Test
    fun aSendThatThrowsKeepsEverything_clearForgetsIt() =
        runTest {
            val q = BoundedQueue(MemoryStore(), key = "q", maxItems = 10, maxAge = 7.days)
            q.push(obj("m" to "a"))
            assertEquals(0, q.flush { error("x") })
            assertEquals(1, q.load().size)
            q.clear()
            assertTrue(q.load().isEmpty())
        }
}

internal class BrokenStore : KeyValueStore {
    override suspend fun get(key: String): String? = error("no storage")

    override suspend fun set(
        key: String,
        value: String,
    ): Unit = error("no storage")

    override suspend fun remove(key: String): Unit = error("no storage")
}

class ConsentAndIdentityTest {
    @Test
    fun anOptOutPersists_strictModeWaitsForAGrant() =
        runTest {
            val store = MemoryStore()
            val c = Consent(store, prefix = "errors").apply { load() }
            assertTrue(c.allowed)
            c.setEnabled(false)
            val again = Consent(store, prefix = "errors").apply { load() }
            assertFalse(again.allowed)
            again.setEnabled(true)

            val strict = Consent(store, prefix = "errors", requireConsent = true).apply { load() }
            assertFalse(strict.allowed)
            strict.grant()
            val later = Consent(store, prefix = "errors", requireConsent = true).apply { load() }
            assertTrue(later.allowed)
            later.revoke()
            assertFalse(later.allowed)
        }

    @Test
    fun identifyPersistsAnOpaqueIdCutTo128_nullForgetsIt() =
        runTest {
            val store = MemoryStore()
            Identity(store, prefix = "errors").identify("  u-1  ")
            val next = Identity(store, prefix = "errors").apply { load() }
            assertEquals("u-1", next.userId)
            next.identify("x".repeat(200))
            assertEquals(128, next.userId?.length)
            next.identify(null)
            assertFalse("errors.user" in store.data)
        }

    @Test
    fun theInstallIdIsRandom_kept_andAnonymousWithoutStorage() =
        runTest {
            val store = MemoryStore()
            val a = installId(store, "i")
            assertTrue(Regex("^[0-9a-f]{32}$").matches(a))
            assertEquals(a, installId(store, "i"))
            assertEquals("anonymous", installId(BrokenStore(), "i"))
        }

    @Test
    fun aUuidIsVersion4() {
        val ids = List(50) { uuid4() }
        ids.forEach { assertTrue(UUID4.matches(it), it) }
        assertEquals(50, ids.toSet().size)
    }
}

internal val UUID4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

class PlatformTest {
    @Test
    fun majorOfKeepsTheLeadingNumber_deviceClassByTheShortestSide() {
        assertEquals("15", majorOf("15"))
        assertEquals("17", majorOf("17.4.1"))
        assertNull(majorOf("Baklava"))
        assertNull(majorOf(null))
        assertEquals("phone", deviceClass(390.0))
        assertEquals("tablet", deviceClass(800.0))
        assertEquals("abc", cut("abcdef", 3))
        assertNull(cut("", 3))
        assertIs<String>(osNameAndMajor().first)
    }
}

class TimeoutTest {
    @Test
    fun aServiceSlowerThanTheTimeoutIsOffline() =
        runTest {
            val slow =
                Transport(
                    "https://s.example",
                    emptyMap(),
                    HttpClient(
                        MockEngine {
                            delay(5_000)
                            reply("{}")
                        },
                    ),
                    timeout = 50.milliseconds,
                )
            assertEquals(Outcome.Err(Failure.Offline), slow.getJson("/a") { it })
        }
}
