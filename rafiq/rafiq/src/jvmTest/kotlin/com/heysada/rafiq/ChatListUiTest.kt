package com.heysada.rafiq

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.rafiq.ui.RafiqChatScreen
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The chat list: live from its stream, and each row's menu (rename for anyone, delete for the
 * owner, leave for a private chat's member, nothing more on a team chat the viewer only reads).
 */
class ChatListUiTest {
    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"$ME","subject_name":"Sara","scopes":["chat"],"settings":{}}"""

    private class Server {
        var chats = listOf(
            listChatJson("c-own", "Mine", role = "owner"),
            listChatJson("c-mem", "Theirs", role = "member"),
            listChatJson("c-team", "Team's", role = null, visibility = "team"),
        )
        val stream = ByteChannel(autoFlush = true)
    }

    private fun backend(server: Server) = engine { s ->
        when {
            s.path == "/v1/app" -> json(app)

            s.path == "/v1/design/bundle" -> json(SEED_JSON)

            s.path == "/v1/chats/events" -> respond(server.stream, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))

            s.path == "/v1/chats" && s.method == "GET" -> json("[" + server.chats.joinToString(",") + "]")

            s.path == "/v1/chats/c-own" && s.method == "DELETE" -> {
                server.chats = server.chats.filterNot { "c-own" in it }
                respond("", HttpStatusCode.NoContent)
            }

            s.path == "/v1/chats/c-own" && s.method == "PATCH" -> json(listChatJson("c-own", "Renamed"))

            s.path.endsWith("/events") -> respond(ByteChannel(autoFlush = true), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))

            else -> json("[]")
        }
    }

    @Test
    fun eachRowOffersWhatTheViewerMayDo() = runComposeUiTest {
        val (engine, seen) = backend(Server())
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("open-chats").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("open-chats").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-menu-c-team").fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("chat-menu-c-own").performClick()
        onAllNodesWithTag("chat-rename-c-own").assertCountEquals(1)
        onAllNodesWithTag("chat-delete-c-own").assertCountEquals(1)
        onAllNodesWithTag("chat-leave-c-own").assertCountEquals(0)
        onNodeWithTag("chat-rename-c-own").performClick()

        // The viewer's own chat renamed: the dialog's title goes to the server, the row shows it.
        onNodeWithTag("rename-title").performTextClearance()
        onNodeWithTag("rename-title").performTextInput("Renamed")
        onNodeWithTag("rename-save").performClick()
        waitUntil(timeoutMillis = 5_000) { seen.any { it.method == "PATCH" } }
        assertEquals("""{"title":"Renamed"}""", seen.last { it.method == "PATCH" }.body)
        waitUntil(timeoutMillis = 5_000) {
            runCatching { onNodeWithTag("chat-title-c-own", useUnmergedTree = true).assertTextEquals("Renamed") }.isSuccess
        }

        onNodeWithTag("chat-menu-c-mem").performClick()
        onAllNodesWithTag("chat-leave-c-mem").assertCountEquals(1)
        onAllNodesWithTag("chat-delete-c-mem").assertCountEquals(0)
        onNodeWithTag("chat-rename-c-mem").performClick()
        onAllNodesWithTag("rename-title").assertCountEquals(1)
    }

    @Test
    fun aTeamChatTheViewerOnlyReadsOffersRenameOnly() = runComposeUiTest {
        val (engine, _) = backend(Server())
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("open-chats").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("open-chats").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-menu-c-team").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat-menu-c-team").performClick()
        onAllNodesWithTag("chat-rename-c-team").assertCountEquals(1)
        onAllNodesWithTag("chat-delete-c-team").assertCountEquals(0)
        onAllNodesWithTag("chat-leave-c-team").assertCountEquals(0)
    }

    @Test
    fun theOwnerDeletesAfterConfirmingAndANewChatElsewhereShowsLive() = runComposeUiTest {
        val server = Server()
        val (engine, seen) = backend(server)
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("open-chats").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("open-chats").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-menu-c-own").fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("chat-menu-c-own").performClick()
        onNodeWithTag("chat-delete-c-own").performClick()
        // Nothing goes before the confirmation.
        assertEquals(0, seen.count { it.method == "DELETE" })
        onNodeWithTag("remove-confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-c-own").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, seen.count { it.method == "DELETE" && it.path == "/v1/chats/c-own" })

        // Someone starts a chat with the viewer elsewhere: the stream says so and the list shows it.
        server.chats = listOf(listChatJson("c-new", "Hello", role = "member")) + server.chats
        runBlocking { server.stream.writeStringUtf8("event: chats\ndata: {}\n\n") }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-c-new").fetchSemanticsNodes().isNotEmpty() }
    }
}
