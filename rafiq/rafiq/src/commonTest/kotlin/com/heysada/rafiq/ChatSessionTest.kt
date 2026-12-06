package com.heysada.rafiq

import com.heysada.rafiq.chat.ClientResponse
import com.heysada.rafiq.chat.Connection
import com.heysada.rafiq.chat.backoffMillis
import com.heysada.rafiq.model.Person
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ChatSessionTest {
    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"u-1","subject_name":"Sara","scopes":["chat"],"settings":{}}"""
    private val waitingRun =
        """{"id":"r1","status":"waiting","started_by":"u-1","created_at":"t","waiting":{"on":"client","client_call":""" +
            """{"id":"c1","name":"balance","input":{},"request":{"method":"GET","url":"/balance"}}}}"""

    @Test
    fun theStreamMergesCatchesUpAfterTheLastSeqAndMakesTheClientCallOnce() = runTest {
        var connections = 0
        val reads = mutableListOf<String>()
        val results = mutableListOf<String>()
        val delivered = CompletableDeferred<Unit>()
        val (engine, _) = engine { s ->
            when {
                s.path == "/v1/app" -> json(app)

                s.path == "/v1/chats/$CHAT" -> {
                    reads += s.query
                    json("""{"chat":${chatJson()},"members":[],"messages":[${envelopeJson(seq = 1)}],"run":$waitingRun,"queued":0}""")
                }

                s.path.endsWith("/events") -> {
                    connections++
                    // The same waiting run again, and a newer version of the message split across frames.
                    val body = if (connections == 1) {
                        ByteReadChannel(
                            "retry: 10\n\nevent: run\ndata: $waitingRun\n\nevent: message\ndata: ${envelopeJson(
                                seq = 1,
                                version = 3,
                            )}\n\nevent: message\ndata: ${envelopeJson(seq = 1, version = 2)}\n\n",
                        )
                    } else {
                        // Left open, as a live stream is: the session stays Live until it is closed.
                        ByteChannel(autoFlush = true).also { it.writeStringUtf8("event: ping\ndata: {}\n\n") }
                    }
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
                }

                s.path.endsWith("/tool-result") -> {
                    results += s.body
                    delivered.complete(Unit)
                    json(RUN_JSON)
                }

                else -> json("{}", HttpStatusCode.NotFound)
            }
        }
        var calls = 0
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, clientCaller = {
            calls++
            ClientResponse(200, """{"balance":10}""")
        }, engine = engine)
        val session = rafiq.chat(CHAT)
        session.start()
        // The session runs on its own dispatcher: wait in real time.
        withContext(Dispatchers.Default) {
            val reached = withTimeoutOrNull(10_000) {
                delivered.await()
                session.state.first { it.connection == Connection.Live && connections >= 2 && it.messages.singleOrNull()?.version == 3L }
            }
            assertNotNull(reached, "connections=$connections reads=$reads results=$results calls=$calls state=${session.state.value}")
        }
        session.close()
        rafiq.close()
        assertEquals(1, calls)
        assertEquals(1, results.size)
        assertEquals("v3", session.state.value.messages.single().message.text)
        // The first read is the latest page; the next ones start after the last message seen.
        // and say the highest version seen (the read's chat was at 1, the stream's message at 3).
        assertEquals("limit=50", reads.first())
        assertEquals("after=1&after_version=3", reads[1])
    }

    @Test
    fun typingGoesAtMostOnceEveryFewSecondsAndTheOthersTypingIsShown() = runTest {
        val typed = mutableListOf<String>()
        val (engine, _) = engine { s ->
            when {
                s.path == "/v1/app" -> json(app)

                s.path == "/v1/chats/$CHAT/typing" -> {
                    typed += s.method
                    respond("", HttpStatusCode.NoContent)
                }

                s.path == "/v1/chats/$CHAT" -> json("""{"chat":${chatJson()},"members":[],"messages":[],"run":null,"queued":0}""")

                s.path.endsWith("/events") -> {
                    val body = ByteChannel(autoFlush = true).also {
                        it.writeStringUtf8("event: typing\ndata: {\"typing\":[{\"subject\":\"u-2\",\"name\":\"Layla\"}]}\n\n")
                    }
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
                }

                else -> json("{}", HttpStatusCode.NotFound)
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val session = rafiq.chat(CHAT)
        session.start()
        repeat(3) { session.typing() }
        withContext(Dispatchers.Default) {
            val shown = withTimeoutOrNull(10_000) { session.state.first { it.typing.isNotEmpty() } }
            assertNotNull(shown, "state=${session.state.value}")
            withTimeoutOrNull(5_000) { while (typed.isEmpty()) kotlinx.coroutines.delay(10) }
        }
        session.close()
        rafiq.close()
        assertEquals(listOf(Person("u-2", "Layla")), session.state.value.typing)
        assertEquals(listOf("POST"), typed)
    }

    @Test
    fun aChatOpensAtItsLatestPageAndReadsOlderPagesBeforeItsFirstMessage() = runTest {
        val reads = mutableListOf<String>()
        fun page(vararg seqs: Long, more: Boolean) =
            """{"chat":${chatJson()},"members":[],"messages":[${seqs.joinToString(",") {
                envelopeJson(seq = it, id = "00000000-0000-0000-0000-00000000000$it")
            }}],"run":null,"queued":0,"has_more":$more}"""
        val (engine, _) = engine { s ->
            when {
                s.path == "/v1/app" -> json(app)

                s.path == "/v1/chats/$CHAT" -> {
                    reads += s.query
                    when (s.query) {
                        "limit=50" -> json(page(4, 5, more = true))
                        "limit=50&before=4" -> json(page(2, 3, more = true))
                        else -> json(page(1, more = false))
                    }
                }

                s.path.endsWith("/events") ->
                    respond(
                        ByteChannel(autoFlush = true).also { it.writeStringUtf8("event: ping\ndata: {}\n\n") },
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "text/event-stream"),
                    )

                else -> json("{}", HttpStatusCode.NotFound)
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val session = rafiq.chat(CHAT)
        session.start()
        withContext(Dispatchers.Default) {
            assertNotNull(withTimeoutOrNull(10_000) { session.state.first { it.loaded } }, "reads=$reads")
            assertEquals(listOf(4L, 5L), session.state.value.messages.map { it.seq })
            assertEquals(true, session.state.value.hasMore)
            session.loadOlder()
            session.loadOlder()
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L), session.state.value.messages.map { it.seq })
            assertEquals(false, session.state.value.hasMore)
            // Nothing older is left: no read goes.
            session.loadOlder()
        }
        session.close()
        rafiq.close()
        assertEquals(listOf("limit=50", "limit=50&before=4", "limit=50&before=2"), reads.filter { "limit" in it })
    }

    @Test
    fun backoffGrowsAndIsCapped() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (1..7).map(::backoffMillis))
    }
}
