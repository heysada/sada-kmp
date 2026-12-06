package com.heysada.rafiq

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.heysada.rafiq.model.Thing
import com.heysada.rafiq.ui.RafiqAsk
import com.heysada.rafiq.ui.RafiqChatScreen
import com.heysada.rafiq.ui.inserted
import com.heysada.rafiq.ui.mentionQuery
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
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * The composer `@`-mentions the product's things by their titles, as the Claude app does: the
 * words after `@` (spaces and all) go to the server, a tap writes `@Title` into the text, and the
 * message names what its text still holds. A new chat is made only when its first message goes.
 */
class ThingPickerUiTest {
    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"u-1","subject_name":"Sara","scopes":["chat"],"settings":{}}"""
    private val kinds = """[{"kind":"post","title":"A post"},{"kind":"campaign","title":"A campaign"}]"""
    private val posts = listOf("p1" to "Launch", "p2" to "Winter offer", "p3" to "Spring")
    private fun thing(id: String, title: String) = """{"uri":"post://$id","kind":"post","title":"$title","description":"draft"}"""

    private fun backend(): Pair<io.ktor.client.engine.mock.MockEngine, List<Seen>> {
        var sent: String? = null
        return engine { s ->
            when {
                s.path == "/v1/app" -> json(app)

                s.path == "/v1/design/bundle" -> json(SEED_JSON)

                s.path == "/v1/things" -> {
                    // Every word, in any order or in part, as the server matches them.
                    val words = Regex("q=([^&]*)").find(s.query)?.groupValues?.get(1).orEmpty()
                        .replace("+", " ").replace("%20", " ").split(' ').filter { it.isNotEmpty() }
                    val listed = posts.filter { (_, title) -> words.all { title.contains(it, ignoreCase = true) } }
                    json("""{"kinds":$kinds,"things":[${listed.joinToString(",") { thing(it.first, it.second) }}]}""")
                }

                s.path == "/v1/chats" && s.method == "POST" -> json("""{"chat":${chatJson()},"members":[],"messages":[],"run":null,"queued":0}""", HttpStatusCode.Created)

                s.path == "/v1/chats/$CHAT" -> json("""{"chat":${chatJson()},"members":[],"messages":[${sent.orEmpty()}],"run":null,"queued":0}""")

                s.path.endsWith("/events") -> respond(ByteChannel(autoFlush = true), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))

                s.path.endsWith("/messages") -> {
                    val named = Json.parseToJsonElement(s.body).jsonObject["things"]?.jsonArray.orEmpty().joinToString(",") {
                        val uri = it.jsonObject.getValue("uri").jsonPrimitive.content
                        """{"uri":"$uri","kind":"post","title":"${it.jsonObject.getValue("title").jsonPrimitive.content}"}"""
                    }
                    val envelope = envelopeJson(seq = 2, id = "2b4e28ba-2fa1-11d2-883f-0016d3cca427").dropLast(1) + ""","things":[$named]}"""
                    sent = envelope
                    json("""{"message":$envelope,"run":null}""", HttpStatusCode.Created)
                }

                else -> json("[]")
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.composerText(): String =
        onNodeWithTag("composer").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @Test
    fun typedWordsFindThingsByTitleAndTheFirstMessageMakesTheChat() = runComposeUiTest {
        val (engine, seen) = backend()
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        var taken = 0
        setContent { RafiqChatScreen(rafiq, ask = RafiqAsk(listOf(Thing("post://p1", "post", "Launch"))), onAsked = { taken++ }) }
        // The link's post is in the new chat's composer; the chat isn't made yet.
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("pointed-post://p1").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, taken)
        onNodeWithTag("greeting").assertIsDisplayed()
        // No `@` button: the list opens from the text alone.
        onAllNodesWithTag("point").assertCountEquals(0)

        // Two words of a title, with a space between: the server is asked for both, with no kind.
        onNodeWithTag("composer").performTextInput("compare with @winter off")
        waitUntil(timeoutMillis = 5_000) { seen.any { it.path == "/v1/things" && "winter" in it.query && "off" in it.query } }
        assertFalse(seen.any { it.path == "/v1/things" && "kind=" in it.query })
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("thing-post://p2").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag("thing-post://p3").assertCountEquals(0)
        onNodeWithTag("thing-post://p2").performClick()
        assertEquals("compare with @Winter offer ", composerText())
        onAllNodesWithTag("mention-picker").assertCountEquals(0)

        onNodeWithTag("composer").performTextInput("and @spr")
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("thing-post://p3").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("thing-post://p3").performClick()
        assertFalse(seen.any { it.path == "/v1/chats" && it.method == "POST" })
        onNodeWithTag("send").performClick()

        waitUntil(timeoutMillis = 5_000) { seen.any { it.path.endsWith("/messages") } }
        val made = seen.filter { it.path == "/v1/chats" && it.method == "POST" }
        assertEquals(1, made.size)
        // The chat is made in the screens' language: the model's fallback for a message too short to tell.
        assertEquals("en", Json.parseToJsonElement(made.single().body).jsonObject.getValue("language").jsonPrimitive.content)
        val body = Json.parseToJsonElement(seen.last { it.path.endsWith("/messages") }.body).jsonObject
        // The text keeps the mentions as written; the message names each thing once.
        assertEquals("compare with @Winter offer and @Spring", body.getValue("text").jsonPrimitive.content)
        assertEquals(
            listOf("post://p1" to "Launch", "post://p2" to "Winter offer", "post://p3" to "Spring"),
            body.getValue("things").jsonArray.map { it.jsonObject.getValue("uri").jsonPrimitive.content to it.jsonObject.getValue("title").jsonPrimitive.content },
        )
        // Sent: the chat opens, the composer is clear, and the message shows what it pointed at.
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("things").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag("pointed").assertCountEquals(0)
        assertEquals("", composerText())
        rafiq.close()
    }

    @Test
    fun anotherClientOpensOnItsOwnNewChatNotTheLastClientsThings() = runComposeUiTest {
        val (first, _) = backend()
        val (second, seenBySecond) = backend()
        val one = Rafiq.init("https://a.example", session = { "t" }, engine = first, language = "en")
        val two = Rafiq.init("https://b.example", session = { "t" }, engine = second)
        var client by mutableStateOf(one)
        val ask = RafiqAsk(listOf(Thing("post://p1", "post", "Launch")))
        setContent { RafiqChatScreen(client, ask = ask) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("pointed-post://p1").fetchSemanticsNodes().isNotEmpty() }

        // A host switching products: the pointed post was the first client's.
        client = two
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("greeting").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag("pointed-post://p1").assertCountEquals(0)
        assertFalse(seenBySecond.any { it.path.startsWith("/v1/chats") })

        // The bar opens the list of chats, and its new-chat button comes back to a new chat.
        onNodeWithTag("open-chats").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chats").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("new-chat").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("greeting").fetchSemanticsNodes().isNotEmpty() }
        one.close()
        two.close()
    }

    @Test
    fun theAtWordsRunPastSpacesAndEndAtAPick() {
        fun at(text: String, picked: List<String> = emptyList()) = mentionQuery(TextFieldValue(text, TextRange(text.length)), picked)
        assertEquals(13 to "winter off", at("compare with @winter off"))
        assertEquals(0 to "", at("@"))
        // An `@` inside a word (an address) is text.
        assertNull(at("mail sara@bank"))
        // A new line, or a space straight after `@`, ends it.
        assertNull(at("@winter\noffer"))
        assertNull(at("@ winter"))
        // A pick written in the text, with more after it, is not asked about again.
        assertNull(at("@Winter offer and more", listOf("Winter offer")))
        val value = TextFieldValue("see @win please", TextRange(8))
        val swapped = inserted(value, 4 to "win", "Winter offer")
        assertEquals("see @Winter offer please", swapped.text)
        assertEquals(TextRange(18), swapped.selection)
    }
}
