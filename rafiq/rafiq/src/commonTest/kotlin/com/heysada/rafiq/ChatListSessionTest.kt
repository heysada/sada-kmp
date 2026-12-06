package com.heysada.rafiq

import com.heysada.rafiq.model.MemberRole
import com.heysada.rafiq.net.ChatListEvent
import com.heysada.rafiq.net.RafiqException
import com.heysada.rafiq.net.SseEvent
import com.heysada.rafiq.net.chatListEvent
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun listChatJson(id: String, title: String, role: String? = "owner", visibility: String = "private") =
    """{"id":"$id","title":"$title","language":"en","created_by":"u-1","created_at":"t","updated_at":"t","archived":false,""" +
        """"last_seq":1,"unread":0,"version":1,"visibility":"$visibility","role":${role?.let { "\"$it\"" }}}"""

class ChatListSessionTest {
    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"u-1","subject_name":"Sara","scopes":["chat"],"settings":{}}"""

    @Test
    fun theListStreamsEventsTheSdkKnows() {
        assertEquals(ChatListEvent.Changed, chatListEvent(SseEvent("chats", "{}")))
        assertEquals(ChatListEvent.Ping, chatListEvent(SseEvent("ping", "{}")))
        assertNull(chatListEvent(SseEvent("later", "{}")))
    }

    @Test
    fun aChangeOnTheStreamReadsTheListAgainAndAReconnectReadsItToo() = runTest {
        var reads = 0
        var connections = 0
        val (engine, _) = engine { s ->
            when {
                s.path == "/v1/chats/events" -> {
                    connections++
                    val body = if (connections == 1) {
                        // Ends after one change, as the server's stream does after a while.
                        ByteReadChannel("retry: 10\n\nevent: chats\ndata: {}\n\n")
                    } else {
                        ByteChannel(autoFlush = true).also { it.writeStringUtf8("event: ping\ndata: {}\n\n") }
                    }
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
                }

                s.path == "/v1/chats" -> {
                    reads++
                    json("[${listChatJson("c$reads", "Chat $reads")}]")
                }

                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.start()
        withContext(Dispatchers.Default) {
            // Opened (1), the change (2), the reconnect's Opened (3).
            withTimeout(10_000) { list.state.first { connections >= 2 && reads >= 3 } }
        }
        list.close()
        rafiq.close()
        assertTrue(list.state.value.loaded)
        assertEquals(MemberRole.Owner, list.state.value.chats.single().role)
    }

    @Test
    fun aServerWithoutTheStreamLeavesTheListAsRead() = runTest {
        var connections = 0
        var reads = 0
        val (engine, _) = engine { s ->
            when (s.path) {
                "/v1/chats/events" -> {
                    connections++
                    json("""{"detail":[{"msg":"not a uuid"}]}""", HttpStatusCode.UnprocessableEntity)
                }

                "/v1/chats" -> {
                    reads++
                    json("[${listChatJson("c1", "One")}]")
                }

                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.start()
        withContext(Dispatchers.Default) {
            withTimeout(10_000) { list.state.first { it.loaded } }
            delay(1_500)
        }
        list.close()
        rafiq.close()
        assertEquals(1, connections)
        assertEquals(1, reads)
    }

    @Test
    fun aDeleteHidesTheRowAtOnceAndARereadMeanwhileDoesNotBringItBack() = runTest {
        val answer = CompletableDeferred<Unit>()
        val (engine, seen) = engine { s ->
            when {
                s.path == "/v1/chats" -> json("[${listChatJson("c1", "One")},${listChatJson("c2", "Two")}]")

                s.path == "/v1/chats/c1" && s.method == "DELETE" -> {
                    answer.await()
                    respond("", HttpStatusCode.NoContent)
                }

                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.reload()
        withContext(Dispatchers.Default) {
            val deleting = async { list.delete("c1") }
            withTimeout(5_000) { list.state.first { "c1" in it.pending } }
            assertEquals(listOf("c2"), list.state.value.chats.map { it.id })
            // The server still lists it while the delete is on its way.
            list.reload()
            assertEquals(listOf("c2"), list.state.value.chats.map { it.id })
            answer.complete(Unit)
            deleting.await()
        }
        rafiq.close()
        assertEquals(emptySet(), list.state.value.pending)
        assertEquals(listOf("c2"), list.state.value.chats.map { it.id })
        assertTrue(seen.any { it.method == "DELETE" && it.path == "/v1/chats/c1" })
    }

    @Test
    fun aRefusedDeleteBringsTheRowBackWithTheServersWords() = runTest {
        val (engine, _) = engine { s ->
            when {
                s.path == "/v1/chats" -> json("[${listChatJson("c1", "One")}]")

                s.method == "DELETE" -> json(
                    """{"error":{"code":"run_state","message":"The AI is working in this chat: stop it, then delete it"}}""",
                    HttpStatusCode.Conflict,
                )

                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.reload()
        val e = assertFailsWith<RafiqException> { list.delete("c1") }
        rafiq.close()
        assertEquals(409, e.status)
        assertEquals("run_state", e.code)
        assertEquals("The AI is working in this chat: stop it, then delete it", e.message)
        assertEquals(listOf("c1"), list.state.value.chats.map { it.id })
        assertEquals(emptySet(), list.state.value.pending)
    }

    @Test
    fun aRenameShowsAtOnceAndARefusalPutsTheOldTitleBack() = runTest {
        var refuse = false
        val (engine, seen) = engine { s ->
            when {
                s.path == "/v1/chats" -> json("[${listChatJson("c1", "One")}]")
                s.method == "PATCH" && refuse -> json("""{"detail":"no"}""", HttpStatusCode.Forbidden)
                s.method == "PATCH" -> json(listChatJson("c1", "Renamed"))
                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.reload()
        list.rename("c1", "  Renamed ")
        assertEquals("Renamed", list.state.value.chats.single().title)
        assertEquals("""{"title":"Renamed"}""", seen.last { it.method == "PATCH" }.body)
        refuse = true
        assertFailsWith<RafiqException> { list.rename("c1", "Other") }
        assertEquals("Renamed", list.state.value.chats.single().title)
        rafiq.close()
    }

    @Test
    fun aMemberLeavesByRemovingThemselves() = runTest {
        val (engine, seen) = engine { s ->
            when {
                s.path == "/v1/app" -> json(app)
                s.path == "/v1/chats" -> json("[${listChatJson("c1", "One", role = "member")}]")
                s.method == "DELETE" -> respond("", HttpStatusCode.NoContent)
                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val list = rafiq.chatList()
        list.reload()
        list.leave("c1")
        rafiq.close()
        assertEquals("/v1/chats/c1/members/u-1", seen.last { it.method == "DELETE" }.path)
        assertTrue(list.state.value.chats.isEmpty())
    }
}
