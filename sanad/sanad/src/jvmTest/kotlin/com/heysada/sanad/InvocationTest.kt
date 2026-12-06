package com.heysada.sanad

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.sanad.ui.Draft
import com.heysada.sanad.ui.FloatingLauncher
import com.heysada.sanad.ui.ScreenshotPrompt
import com.heysada.core.CoreJson
import com.heysada.core.MemoryStore
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ui.view.ViewNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The ways into Support besides the host's button: shake, the launcher's drag, a contextual open. */
class InvocationTest {
    private val g = ShakeDetector.GRAVITY

    @Test fun `a shake is two spikes over the threshold within half a second, then a cooldown`() {
        val d = ShakeDetector()
        // Lying still (1 g) and walking (1.5 g) never shake it.
        for (t in 0L..2_000L step 20) assertFalse(d.reading(0.0, 0.0, g * if (t % 200 == 0L) 1.5 else 1.0, t))
        // One spike is a bump, not a shake.
        assertFalse(d.reading(3.0 * g, 0.0, 0.0, 3_000))
        // A second one 700 ms later is outside the window: still not a shake.
        assertFalse(d.reading(3.0 * g, 0.0, 0.0, 3_700))
        // Within 500 ms of it: a shake.
        assertTrue(d.reading(0.0, -3.0 * g, 0.0, 3_900))
        // Shaking on during the cooldown fires nothing more.
        assertFalse(d.reading(3.0 * g, 0.0, 0.0, 4_000))
        assertFalse(d.reading(3.0 * g, 0.0, 0.0, 4_100))
        // After it, the next shake fires.
        assertFalse(d.reading(3.0 * g, 0.0, 0.0, 5_500))
        assertTrue(d.reading(3.0 * g, 0.0, 0.0, 5_600))
    }

    @Test fun `the launcher snaps to the nearer side edge - logical in Arabic - kept on the screen`() {
        assertEquals(LauncherSpot(end = true, bottom = 172), snapLauncher(350.0, 600.0, 400.0, 800.0, rtl = false))
        assertEquals(false, snapLauncher(50.0, 600.0, 400.0, 800.0, rtl = false).end)
        assertEquals(true, snapLauncher(50.0, 600.0, 400.0, 800.0, rtl = true).end)
        assertEquals(724, snapLauncher(200.0, 5.0, 400.0, 800.0, rtl = false).bottom)
        assertEquals(20, snapLauncher(200.0, 900.0, 400.0, 800.0, rtl = false).bottom)
    }

    @Test fun `attributes keep flat snake_case values - the rest is left out - 20 at most`() {
        val clean =
            cleanAttributes(
                mapOf(
                    "order_id" to "A-1042",
                    "amount" to 12.5,
                    "count" to 3,
                    "retry" to false,
                    "note" to "x".repeat(300),
                    "Order-Id" to "bad",
                    "nested" to mapOf("a" to 1),
                    "nan" to Double.NaN,
                    "none" to null,
                ),
            )!!
        assertEquals(listOf("order_id", "amount", "count", "retry", "note"), clean.keys.toList())
        assertEquals(256, clean.getValue("note").jsonPrimitive.content.length)
        assertEquals(20, cleanAttributes((0 until 25).associate { "k$it" to it })!!.size)
        assertNull(cleanAttributes(emptyMap()))
        assertEquals("payment_failed", cleanTopic("  payment_failed "))
        assertNull(cleanTopic(" "))
        assertEquals(
            "Details from the app, sent too: payment failed · order id: A-1",
            describeAttached("payment_failed", JsonObject(mapOf("order_id" to JsonPrimitive("A-1"))), strings.getValue(SupportLanguage.En), SupportLanguage.En),
        )
        assertEquals(
            "Details from the app, sent too: Payment failed · Error: Card declined · amount: 867",
            describeAttached(
                "payment_failed",
                JsonObject(mapOf("error_code" to JsonPrimitive("card_declined"), "amount" to JsonPrimitive(867))),
                strings.getValue(SupportLanguage.En),
                SupportLanguage.En,
                mapOf("payment_failed" to "Payment failed", "error_code" to "Error", "card_declined" to "Card declined"),
            ),
        )
        val ar =
            describeAttached(
                null,
                JsonObject(mapOf("error_code" to JsonPrimitive("x"))),
                strings.getValue(SupportLanguage.Ar),
                SupportLanguage.Ar,
                mapOf("error_code" to "الخطأ"),
            )
        assertTrue(ar!!.contains("\u2068الخطأ\u2069: \u2068x\u2069"))
        assertNull(describeAttached(null, null, strings.getValue(SupportLanguage.En), SupportLanguage.En))
    }

    @Test fun `a contextual open sends the topic as category and the attributes, lists them, and starts the message`() =
        runTest {
            val sheet =
                CoreJson
                    .parseToJsonElement(File(System.getProperty("ui.fixtures")!!).resolve("views/sanad.sheet.en.json").readText())
                    .jsonObject
                    .getValue("view")
            val backend =
                Backend(StandardTestDispatcher(testScheduler)) {
                    val path = it.url.encodedPath
                    when {
                        path.endsWith("/config") -> json("""{"name":"Shop","languages":["en"],"sheet_view":$sheet}""")
                        path.endsWith("/tickets") -> json("""{"id":"t1","created_at":"2026-11-06T10:00:00Z","screenshot_attached":false}""", HttpStatusCode.Created)
                        else -> json("{}", HttpStatusCode.NotFound)
                    }
                }
            val core = SupportCore(AppSupportOptions("pk_test", "https://support.test/"), MemoryStore(), backgroundScope, "test", backend.client)
            val with =
                OpenWith(
                    "payment_failed",
                    mapOf("order_id" to "A-1042", "amount" to 12.5),
                    "My payment failed",
                    mapOf("payment_failed" to "Payment failed", "order_id" to "Order"),
                )
            val o = assertNotNull(core.prepare(PlatformFacts("android", "15", "phone", "en"), null, null, null, with))
            assertTrue("Payment failed · Order: A-1042 · amount: 12.5" in o.contextLine, o.contextLine)
            fun ViewNode.find(id: String): ViewNode? = if (this.id == id) this else children.orEmpty().firstNotNullOfOrNull { it.find(id) }
            assertFalse(o.offline, "offline")
            val form = assertNotNull(o.form)
            assertEquals(JsonPrimitive("My payment failed"), form.find("message")?.field?.default)

            assertEquals(SendOutcome.Sent, o.onSend(Draft("My payment failed", null, null, null)))
            val sent = backend.requests.single { it.url.encodedPath.endsWith("/tickets") }.text()
            val payload = CoreJson.parseToJsonElement(sent.substringAfter("{").let { "{$it" }.substringBeforeLast("}") + "}").jsonObject
            assertEquals("payment_failed", payload.getValue("category").jsonPrimitive.content)
            assertEquals(
                JsonObject(mapOf("order_id" to JsonPrimitive("A-1042"), "amount" to JsonPrimitive(12.5))),
                payload.getValue("attributes"),
            )
        }

    @Test fun `the floating launcher - a drag moves it and is not a tap - a tap opens`() =
        runComposeUiTest {
            var opened = 0
            var moved = Offset.Zero
            var ended = 0
            setContent {
                FloatingLauncher(
                    unread = 3,
                    t = strings.getValue(SupportLanguage.En),
                    onDrag = { moved += it },
                    onDragEnd = { ended++ },
                    onClick = { opened++ },
                )
            }
            onNodeWithTag("support-launcher").performTouchInput { swipe(center, center + Offset(-150f, -200f)) }
            assertEquals(0, opened)
            assertEquals(1, ended)
            assertTrue(moved.x < -100f && moved.y < -100f, "$moved")
            onNodeWithTag("support-launcher-badge", useUnmergedTree = true).assertExists()
            onNodeWithTag("support-launcher").performTouchInput { click() }
            assertEquals(1, opened)
        }

    @Test fun `the screenshot prompt opens support or goes, in the user's language`() =
        runComposeUiTest {
            var opened = 0
            var dismissed = 0
            setContent {
                ScreenshotPrompt(strings.getValue(SupportLanguage.Ar), SupportLanguage.Ar, onOpen = { opened++ }, onDismiss = { dismissed++ })
            }
            onNodeWithText("تحتاج مساعدة فيما يظهر على الشاشة؟").assertExists()
            onNodeWithTag("support-prompt-open").performClick()
            onNodeWithTag("support-prompt-dismiss").performClick()
            assertEquals(1, opened)
            assertEquals(1, dismissed)
        }
}
