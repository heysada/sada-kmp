package com.heysada.rafiq

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.rafiq.model.Visibility
import com.heysada.rafiq.net.ChatEvent
import com.heysada.rafiq.net.SseEvent
import com.heysada.rafiq.net.chatEvent
import com.heysada.rafiq.ui.RafiqChatScreen
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Team chats (346): the owner's Private / Team switch in the bar, every person's name over their
 * messages once the chat is shared, and the `@` list offering the client's people outside the chat
 * (a mention lets them in from that message).
 */
class TeamChatUiTest {
    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"$ME","subject_name":"Sara","scopes":["chat"],"settings":{}}"""

    private fun member(subject: String, name: String, role: String) =
        """{"subject":"$subject","name":"$name","role":"$role","visible_from_seq":null,"created_at":"t"}"""

    private fun human(seq: Long, author: String, name: String, text: String) =
        """{"seq":$seq,"version":$seq,"run_id":null,"superseded":false,"message":{"id":"00000000-0000-4000-8000-00000000000$seq","chat_id":"$CHAT",""" +
            """"author":{"type":"human","id":"$author","name":"$name"},"audience":"team","mentions":[],"parts":[{"id":"t","type":"text","markdown":"$text"}],"created_at":"t"}}"""

    private fun backend(owner: String, visibility: String = "private"): Pair<io.ktor.client.engine.mock.MockEngine, List<Seen>> {
        var shared = visibility
        return engine { s ->
            val chat = chatJson().dropLast(1) + ""","visibility":"$shared"}"""
            when {
                s.path == "/v1/app" -> json(app)

                s.path == "/v1/design/bundle" -> json(SEED_JSON)

                s.path == "/v1/people" -> json("""[{"subject":"u-2","name":"Omar"},{"subject":"u-3","name":"Lina"}]""")

                s.path == "/v1/chats/$CHAT" && s.method == "PATCH" -> {
                    shared = Json.parseToJsonElement(s.body).jsonObject.getValue("visibility").jsonPrimitive.content
                    json(chatJson().dropLast(1) + ""","visibility":"$shared"}""")
                }

                s.path == "/v1/chats/$CHAT" -> json(
                    """{"chat":$chat,"members":[${member(
                        ME,
                        "Sara",
                        if (owner == ME) "owner" else "member",
                    )},${member("u-2", "Omar", if (owner == ME) "member" else "owner")}],""" +
                        """"messages":[${human(1, ME, "Sara", "Draft is ready")},${human(2, "u-2", "Omar", "Looks good")}],"run":null,"queued":0}""",
                )

                s.path.endsWith("/events") -> respond(ByteChannel(autoFlush = true), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))

                s.path.endsWith("/messages") -> json("""{"message":${human(3, ME, "Sara", "x")},"run":null}""", HttpStatusCode.Created)

                else -> json("[]")
            }
        }
    }

    @Test
    fun theOwnerSwitchesTheChatToTeamAndEveryMessageCarriesItsWritersName() = runComposeUiTest {
        val (engine, seen) = backend(owner = ME)
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("share-team").fetchSemanticsNodes().isNotEmpty() }
        // Shared (two people): the viewer's own message carries "You", the teammate's their name.
        onNodeWithTag("author-00000000-0000-4000-8000-000000000001").assertTextEquals("You")
        onNodeWithTag("author-00000000-0000-4000-8000-000000000002").assertTextEquals("Omar")

        onNodeWithTag("share-team").performClick()
        waitUntil(timeoutMillis = 5_000) { seen.any { it.method == "PATCH" } }
        val patch = Json.parseToJsonElement(seen.first { it.method == "PATCH" }.body).jsonObject
        assertEquals("team", patch.getValue("visibility").jsonPrimitive.content)
        // The chat's latest page is read again: what the switch opened was never streamed.
        waitUntil(timeoutMillis = 5_000) { seen.count { it.method == "GET" && it.path == "/v1/chats/$CHAT" && it.query == "limit=50" } >= 2 }
    }

    @Test
    fun aMemberSeesTheTeamTagAndNoSwitch() = runComposeUiTest {
        val (engine, _) = backend(owner = "u-2", visibility = "team")
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("share-team-tag").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag("share-team").assertCountEquals(0)
        onAllNodesWithTag("share-private").assertCountEquals(0)
    }

    @Test
    fun theMentionListOffersTheTeamOutsideThePrivateChat() = runComposeUiTest {
        val (engine, seen) = backend(owner = ME)
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("share-team").fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { seen.any { it.path == "/v1/people" } }
        onNodeWithTag("composer").performTextInput("@Li")
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("mention-Lina").fetchSemanticsNodes().isNotEmpty() }
        // Omar is in the chat already: listed once, as a member.
        onNodeWithTag("mention-Lina").assertTextContains("Sees the chat from this message")
        onNodeWithTag("mention-Lina").performClick()
        onNodeWithTag("composer").performTextInput("join us")
        onNodeWithTag("send").performClick()
        waitUntil(timeoutMillis = 5_000) { seen.any { it.path.endsWith("/messages") } }
        val mentions = Json.parseToJsonElement(seen.last { it.path.endsWith("/messages") }.body).jsonObject.getValue("mentions").jsonArray
        assertEquals("u-3", mentions.single().jsonObject.getValue("id").jsonPrimitive.content)
    }

    @Test
    fun theStreamSaysWhoReadsTheChatChanged() {
        val event = chatEvent(SseEvent("chat", """{"visibility":"team","visible_from_seq":null}"""))
        assertEquals(ChatEvent.AccessChanged(Visibility.Team, null), event)
    }
}
