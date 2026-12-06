package com.heysada.sanad

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.sanad.ui.Messenger
import com.heysada.sanad.ui.MessengerOptions
import com.heysada.sanad.ui.ScreenshotMode
import com.heysada.sanad.ui.Start
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ui.view.BundleAnswer
import ui.view.DesignKeeper
import kotlin.test.Test
import kotlin.test.assertTrue

// The messenger's screens against a stand-in sanad-support: the home, a thread with an image, the
// team's read mark and a reply, and the help center. No design bundle: Material's own colours.
class MessengerUiTest {
    private val home =
        """{"name":"Wallet","team_name":"Wallet team","language":"en","greeting":"Hi there","team_avatars":[],"reply_time":"minutes",
           |"collections":[{"name":"Billing","count":2}],"recent":$CONVERSATION,"unread":1}
        """.trimMargin()
    private val thread =
        """{"id":"c1","status":"open","origin":"user","created_at":"2026-11-03T09:00:00Z","last_message":null,"unread":0,
           |"agent_seen_at":"2026-11-03T10:02:00Z","messages":[
           |{"id":"u1","author":"user","text":"My transfer is stuck","created_at":"2026-11-03T10:01:00Z","attachments":[]},
           |{"id":"a1","author":"agent","text":"","created_at":"2026-11-03T10:03:00Z","attachments":[
           |{"id":"i1","content_type":"image/png","name":"fix.png","width":10,"height":10,"url":"/sdk/v1/attachments/i1?org=o&exp=9&sig=s","expires_at":"t"}]}]}
        """.trimMargin()

    private fun backend(): Backend =
        Backend { r ->
            when {
                r.url.encodedPath == "/sdk/v1/home" -> json(home)

                r.url.encodedPath == "/sdk/v1/conversations/c1" -> json(thread)

                r.url.encodedPath.endsWith("/messages") -> json("""{"id":"u2","author":"user","text":"Thanks","created_at":"2026-11-03T10:04:00Z"}""")

                r.url.encodedPath.endsWith("/seen") || r.url.encodedPath.endsWith("/typing") -> none()

                r.url.encodedPath == "/sdk/v1/articles" ->
                    json("""[{"id":"ar1","title":"Refunds","excerpt":"How refunds work","collection":"Billing","url":null,"updated_at":"t"}]""")

                r.url.encodedPath == "/sdk/v1/articles/ar1" ->
                    json("""{"id":"ar1","title":"Refunds","body":"Refunds take 3 days.","collection":"Billing","url":null,"updated_at":"t"}""")

                r.url.encodedPath == "/sdk/v1/conversations" -> json("[$CONVERSATION]")

                else -> json("{}")
            }
        }

    private fun options(
        b: Backend,
        bundle: String? = null,
    ): MessengerOptions {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = b.api()
        val feed = LiveFeed(open = { _, _ -> StreamEnd.Refused(499) }, scope = scope)
        val t = strings.getValue(SupportLanguage.En)
        return MessengerOptions(
            t = t,
            language = SupportLanguage.En,
            team = "Wallet team",
            screenshot = null,
            mode = ScreenshotMode.Off,
            offline = false,
            contextLine = "",
            assistant = false,
            form = null,
            design =
            DesignKeeper(
                read = { if (bundle == null) BundleAnswer(503, "", null) else BundleAnswer(200, bundle, "v1") },
                scope = scope,
            ),
            session = MessengerSession(api, feed, scope, { SupportLanguage.En }),
            resolve = api::resolve,
            onAsk = { _, _ -> AnswerOut(answered = false) },
            onSend = { SendOutcome.Sent },
        )
    }

    @Test fun `the home welcomes, says how soon the team replies, and continues the recent conversation`() =
        runComposeUiTest {
            val b = backend()
            setContent { Messenger(options(b), onClose = {}) }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Hi there")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("support-reply-time").assertIsDisplayed()
            onNodeWithText("Wallet team usually replies in a few minutes").assertIsDisplayed()
            onNodeWithText("Continue your conversation").assertIsDisplayed()
            onNodeWithTag("support-tab-conversations").assertIsDisplayed()
        }

    @Test fun `the messenger draws in the app's light or dark, and switches while open`() =
        runComposeUiTest {
            val b = backend()
            val seed = java.io.File(System.getProperty("ui.fixtures")).resolve("bundle.json").readText()
            setContent { Messenger(options(b, seed), onClose = {}) }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Hi there")).fetchSemanticsNodes().isNotEmpty() }
            fun corner() = onNodeWithTag("support-messenger").captureToImage().toPixelMap()[2, 2]
            com.heysada.sanad.ui.SupportLook.setDarkMode(false)
            waitForIdle()
            val light = corner()
            com.heysada.sanad.ui.SupportLook.setDarkMode(true)
            waitForIdle()
            val dark = corner()
            com.heysada.sanad.ui.SupportLook.setDarkMode(null)
            assertTrue(dark != light, "the dark background is not the light one")
            assertTrue(dark.red + dark.green + dark.blue < light.red + light.green + light.blue, "darker")
        }

    @Test fun `a thread shows the team's image, Seen under the message it read, and sends a reply`() =
        runComposeUiTest {
            val b = backend()
            setContent { Messenger(options(b), start = Start.Conversation("c1"), onClose = {}) }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("My transfer is stuck")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("support-seen").assertIsDisplayed()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("support-image")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("support-reply").performTextInput("Thanks")
            onNodeWithTag("support-send").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Thanks")).fetchSemanticsNodes().size >= 1 && b.requests.any { it.url.encodedPath.endsWith("/messages") } }
            assertTrue(b.requests.any { it.url.encodedPath == "/sdk/v1/conversations/c1/seen" })
        }

    @Test fun `the help center searches and opens an article`() =
        runComposeUiTest {
            val b = backend()
            setContent { Messenger(options(b), start = Start.Help, onClose = {}) }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Refunds")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Refunds").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Refunds take 3 days.")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("support-article-title").assertIsDisplayed()
        }

    @Test fun `with no contact form to draw, it says Support can't be reached`() =
        runComposeUiTest {
            val b = backend()
            setContent { Messenger(options(b), start = Start.Contact, onClose = {}) }
            onNodeWithTag("support-unreachable").assertIsDisplayed()
        }
}
