package com.heysada.nida

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.core.Dock
import com.heysada.core.DockCorner
import com.heysada.core.MemoryStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

// The composables drawing the design's own fixture views (sdk/ui/fixtures): a banner's link goes to
// the host as a click, a coupon's claim swaps in the view the service sends back, a splash keeps
// its skip until its time and closes by itself, a floating button floats over the app.

private val fixtures = File(System.getProperty("ui.fixtures"))

private fun view(slot: String): String {
    val text = fixtures.resolve("views/$slot.json").readText()
    return ui.view.ViewJson
        .parseToJsonElement(text)
        .let { (it as kotlinx.serialization.json.JsonObject)["view"].toString() }
}

private fun decision(
    placement: String,
    id: String,
    slot: String,
    type: String = "banner",
    extra: String = "",
): String =
    """{"placement":"$placement","test":false,"push_data":null,"message":{"id":"$id","type":"$type",
    "variant":{"language":"en","dir":"ltr","title":"Hello","cta_url":"shop://offer/1"},
    "view":${view(slot)},"design_version":"v1"$extra}}"""

private fun client(
    decisions: List<String>,
    claimed: String? = null,
): Pair<HttpClient, MutableList<String>> {
    val asked = mutableListOf<String>()
    val bundle = fixtures.resolve("bundle.json").readText()
    return HttpClient(
        MockEngine { r ->
            asked += r.url.encodedPath
            val body =
                when (r.url.encodedPath) {
                    DESIGN -> bundle
                    DECIDE -> """{"decisions":[${decisions.joinToString(",")}],"decided_at":"2026-11-03T10:00:00Z","token":null}"""
                    Act.Claim.path -> claimed ?: "{}"
                    else -> """{"stored":1,"duplicates":0,"unknown":0,"test":0}"""
                }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) to asked
}

private fun start(
    decisions: List<String>,
    claimed: String? = null,
    opened: MutableList<String> = mutableListOf(),
): MutableList<String> {
    Nida.reset()
    val (http, asked) = client(decisions, claimed)
    runBlocking {
        Nida.configure(
            NidaOptions(
                appKey = "ipk_test",
                apiUrl = "https://inapp.test",
                placements = listOf("home_top", "home_popup"),
                onOpenUrl = { url, m -> opened += "$url ${m.id}" },
            ),
            http,
            MemoryStore(),
        )
        Nida.identify("u-a")
    }
    return asked
}

class FormatsUiTest {
    @Test
    fun aBannersLinkIsAClickThroughTheHost() =
        runComposeUiTest {
            val opened = mutableListOf<String>()
            start(listOf(decision("home_top", "m-1", "nida.banner.en")), opened = opened)
            setContent { NidaScope { MessageBanner("home_top") } }
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("New this week").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("See more").performClick()
            waitForIdle()
            assertEquals(listOf("https://example.com/offer m-1"), opened)
        }

    @Test
    fun aCouponsClaimSwapsInTheViewTheServiceSendsBack() =
        runComposeUiTest {
            val claimed =
                """{"status":"claimed","code":"SAVE20","design_version":"v1","view":{"id":"coupon","type":"column",
                "children":[{"id":"code","type":"text","props":{"text":"SAVE20","variant":"code"}}]}}"""
            val asked =
                start(
                    listOf(decision("home_top", "m-c", "nida.coupon.en", extra = ""","layout":"coupon","content":{"layout":"coupon"}""")),
                    claimed,
                )
            setContent { NidaScope { MessageBanner("home_top") } }
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Claim").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Claim").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("SAVE20").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, asked.count { it == Act.Claim.path })
            assertEquals(0, onAllNodesWithText("Claim").fetchSemanticsNodes().size)
        }

    @Test
    fun aSplashKeepsItsSkipUntilItsTimeAndClosesByItself() =
        runComposeUiTest {
            start(
                listOf(
                    decision(
                        "home_popup",
                        "m-s",
                        "nida.splash.en",
                        type = "inapp",
                        extra = ""","layout":"splash","content":{"layout":"splash","skip_after_seconds":2,"duration_seconds":4}""",
                    ),
                ),
            )
            mainClock.autoAdvance = false
            setContent { NidaScope { androidx.compose.material3.Text("the app") } }
            mainClock.advanceTimeBy(200)
            waitUntil(timeoutMillis = 5_000) {
                mainClock.advanceTimeBy(50)
                onAllNodesWithText("New this week").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(0, onAllNodesWithText("Skip").fetchSemanticsNodes().size, "no skip before its time")
            mainClock.advanceTimeBy(2_100)
            assertEquals(1, onAllNodesWithText("Skip").fetchSemanticsNodes().size)
            mainClock.advanceTimeBy(2_100)
            assertEquals(0, onAllNodesWithText("New this week").fetchSemanticsNodes().size, "it closes after its time")
        }

    @Test
    fun aFloatingButtonFloatsOverTheAppNotWhereTheBannerSits() =
        runComposeUiTest {
            start(
                listOf(
                    decision("home_top", "m-f", "nida.floating.en", extra = ""","layout":"floating","content":{"layout":"floating"}"""),
                ),
            )
            setContent { NidaScope { MessageBanner("home_top") } }
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithText("New this week").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("nida:floating:m-f").assertExists()
            // The host's own full-screen moment: nothing floats; after it, the button is back.
            Nida.setOverlaysShown(false)
            waitForIdle()
            onNodeWithTag("nida:floating:m-f").assertDoesNotExist()
            Nida.setOverlaysShown(true)
            waitForIdle()
            onNodeWithTag("nida:floating:m-f").assertExists()
        }

    @Test
    fun aRestingCardSitsAboveAnotherSdksLauncherDockedInItsCornerAndBackDownWhenItGoes() =
        runComposeUiTest {
            Dock.clear()
            // A support launcher resting 90 above the bottom edge, 56 tall: it reaches 146.
            Dock.claim("support-launcher-test", DockCorner.BottomRight, 146)
            start(
                listOf(
                    decision("home_top", "m-f", "nida.floating.en", extra = ""","layout":"floating","content":{"layout":"floating"}"""),
                ),
            )
            setContent { NidaScope { MessageBanner("home_top") } }
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithText("New this week").fetchSemanticsNodes().isNotEmpty()
            }
            fun gap(): Int {
                val root = onRoot().getUnclippedBoundsInRoot().bottom
                return (root - onNodeWithTag("nida:floating:m-f").getUnclippedBoundsInRoot().bottom).value.roundToInt()
            }
            assertEquals(146 + 12, gap(), "above the launcher, with a gap")
            assertEquals(0, Dock.below("support-launcher-test", DockCorner.BottomRight), "the launcher keeps the edge")
            runOnIdle { Dock.release("support-launcher-test") }
            waitForIdle()
            assertEquals(96, gap(), "back at its own rest once the launcher went")
            Dock.clear()
        }
}
