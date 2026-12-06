package com.heysada.nida

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.heysada.core.MemoryStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// A stories placement on the composables: a row of rings (unseen first), the viewer a ring opens
// (story to story on the pager's done and back and on a swipe, mirrored in Arabic), an impression
// only when a story opens, and the rings' words.

private val fixtures = File(System.getProperty("ui.fixtures"))

private fun view(slot: String): String =
    ui.view.ViewJson
        .parseToJsonElement(fixtures.resolve("views/$slot.json").readText())
        .let { (it as kotlinx.serialization.json.JsonObject)["view"].toString() }

private fun story(
    id: String,
    lang: String = "en",
): String {
    val dir = if (lang == "ar") "rtl" else "ltr"
    return """{"id":"$id","type":"banner","variant":{"language":"$lang","dir":"$dir","title":"T-$id",
    "pages":[{"media":{"kind":"image","url":"https://cdn.test/$id.png"}},{"media":{"kind":"image","url":"https://cdn.test/2.png"}}]},
    "view":${view("nida.stories.$lang")},"design_version":"v1","layout":"stories",
    "content":{"layout":"stories","ring_label":"R-$id"},"test":false}"""
}

/** The service: a stories placement of [ids]; the events it is sent, kept. */
private class Stand(
    ids: List<String>,
    lang: String = "en",
) {
    val events: MutableList<Pair<String, String>> = Collections.synchronizedList(mutableListOf())
    private val all = ids.map { story(it, lang) }
    private val decided =
        """{"decisions":[{"placement":"home_top","test":false,"push_data":null,"message":${all.first()},
        "messages":[${all.joinToString(",")}]}],"decided_at":"2026-11-03T10:00:00Z","token":null}"""

    val client =
        HttpClient(
            MockEngine { r ->
                val body =
                    when (r.url.encodedPath) {
                        DESIGN -> fixtures.resolve("bundle.json").readText()

                        DECIDE -> decided

                        else -> {
                            val sent = (r.body as? TextContent)?.text
                            sent?.let { text ->
                                Json.parseToJsonElement(text).jsonObject["events"]?.jsonArray?.forEach {
                                    val e = it.jsonObject
                                    events += e["kind"]!!.jsonPrimitive.content to e["message_id"]!!.jsonPrimitive.content
                                }
                            }
                            """{"stored":1,"duplicates":0,"unknown":0,"test":0}"""
                        }
                    }
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
}

private fun start(
    stand: Stand,
    store: MemoryStore = MemoryStore(),
    language: String = "en",
    opened: MutableList<String> = mutableListOf(),
) {
    Nida.reset()
    runBlocking {
        Nida.configure(
            NidaOptions(
                appKey = "ipk_test",
                apiUrl = "https://inapp.test",
                placements = listOf("home_top"),
                language = language,
                onOpenUrl = { url, m -> opened += "$url ${m.id}" },
            ),
            stand.client,
            store,
        )
        Nida.identify("u-a")
    }
}

private fun ComposeUiTest.showing(id: String) {
    waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("nida:$id").fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
}

private fun ComposeUiTest.rowDrawn() {
    waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("nida:stories:home_top").fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
}

private fun ComposeUiTest.viewerClosed(): Boolean = onAllNodesWithTag("nida:stories").fetchSemanticsNodes().isEmpty()

private fun ComposeUiTest.left(tag: String): Float = onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value

/** Waits (in real time) until the events the SDK flushes include [kind] for [id]. */
private fun Stand.waitFor(
    kind: String,
    id: String,
) {
    repeat(100) {
        runBlocking { Nida.engine.flush() }
        if (kind to id in events) return
        Thread.sleep(20)
    }
}

class StoriesUiTest {
    @Test
    fun theRowPutsUnwatchedStoriesFirstAndSaysWhichIsNew() =
        runComposeUiTest {
            val store = MemoryStore()
            start(Stand(listOf("s-1", "s-2", "s-3")), store)
            runBlocking { Nida.engine.markStorySeen("s-2") }
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            assertTrue(left("nida:ring:s-1") < left("nida:ring:s-3"))
            assertTrue(left("nida:ring:s-3") < left("nida:ring:s-2"), "the watched one goes last")
            onNodeWithContentDescription("R-s-1, new story").assertExists()
            onNodeWithContentDescription("R-s-2, seen").assertExists()
            onNodeWithTag("nida:stories:home_top").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
        }

    @Test
    fun aStoryCountsWhenItOpensNotWhenItsRingDraws() =
        runComposeUiTest {
            val stand = Stand(listOf("s-1", "s-2"))
            start(stand)
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            runBlocking { Nida.engine.flush() }
            assertTrue(stand.events.none { it.first == "impression" }, "a ring is not an impression")
            onNodeWithTag("nida:ring:s-2").performClick()
            showing("s-2")
            stand.waitFor("impression", "s-2")
            assertEquals(listOf("impression" to "s-2"), stand.events.filter { it.first == "impression" })
        }

    @Test
    fun theBarsSpanTheRowWithTheOpenStoryInItsPlace() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2", "s-3")))
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-2").performClick()
            showing("s-2")
            // Two pages a story: s-1's two, s-2's own two, s-3's two.
            onAllNodesWithTag("pager.bar", useUnmergedTree = true).assertCountEquals(6)
            assertEquals(StoryRun(before = 2, after = 2), StoryRun.of(Nida.engine.stories("home_top"), 1))
        }

    @Test
    fun theViewerGoesStoryToStoryOnDoneAndBackAndClosesAfterTheLast() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2")))
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            showing("s-2")
            assertTrue("s-1" in Nida.engine.seenStories.value, "moved past: watched")
            onNodeWithTag("pager").performTouchInput { click(centerLeft) }
            showing("s-1")
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            showing("s-2")
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            onNodeWithTag("pager").performTouchInput { click(centerRight) }
            waitForIdle()
            assertTrue(viewerClosed(), "after the last story it closes")
            assertEquals(setOf("s-1", "s-2"), Nida.engine.seenStories.value)
            onNodeWithContentDescription("R-s-1, seen").assertExists()
        }

    @Test
    fun aSwipeMovesBetweenStoriesAndDownCloses() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2")))
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithTag("nida:stories").performTouchInput { swipeLeft() }
            showing("s-2")
            onNodeWithTag("nida:stories").performTouchInput { swipeRight() }
            showing("s-1")
            onNodeWithTag("nida:stories").performTouchInput { swipeDown() }
            waitForIdle()
            assertTrue(viewerClosed())
        }

    @Test
    fun inArabicTheRowStartsAtTheRightAndASwipeToTheRightIsNext() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2"), lang = "ar"), language = "ar")
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            assertTrue(left("nida:ring:s-1") > left("nida:ring:s-2"), "the first ring is on the right")
            onNodeWithContentDescription("R-s-1، قصة جديدة").assertExists()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithTag("nida:stories").performTouchInput { swipeRight() }
            showing("s-2")
        }

    @Test
    fun theStorysCloseClosesTheViewerAndLeavesItsRing() =
        runComposeUiTest {
            val stand = Stand(listOf("s-1", "s-2"))
            start(stand)
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithText("Close").assertDoesNotExist()
            onNodeWithContentDescription("Close").performClick()
            waitForIdle()
            assertTrue(viewerClosed())
            onNodeWithTag("nida:ring:s-1").assertExists()
            runBlocking { Nida.engine.flush() }
            assertTrue(stand.events.none { it.first == "dismiss" }, "closing reports nothing")
        }

    @Test
    fun aShortSlowDragSpringsBackAndAFlingTurns() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2")))
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithTag("nida:stories").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 60f, durationMillis = 800) }
            waitForIdle()
            assertTrue(onAllNodesWithTag("nida:s-2").fetchSemanticsNodes().isEmpty(), "sprung back")
            onNodeWithTag("nida:s-1").assertExists()
            onNodeWithTag("nida:stories").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 60f, durationMillis = 50) }
            showing("s-2")
        }

    @Test
    fun aWideWindowCentresTheStoryWithChevrons() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2")))
            setContent { NidaScope { MessageBanner("home_top") } }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            val screen = onRoot().getUnclippedBoundsInRoot()
            val story = onNodeWithTag("nida:s-1").getUnclippedBoundsInRoot()
            assertTrue(screen.right - screen.left >= 600.dp, "the test window is wide")
            assertEquals(((screen.bottom - screen.top).value - 48f) * 9f / 16f, (story.right - story.left).value, 1f)
            onNodeWithContentDescription("Next story").performClick()
            showing("s-2")
            onNodeWithContentDescription("Previous story").performClick()
            showing("s-1")
        }

    @Test
    fun withReducedMotionASwipeStillMoves() =
        runComposeUiTest {
            start(Stand(listOf("s-1", "s-2")))
            setContent {
                CompositionLocalProvider(LocalNidaReducedMotion provides true) { NidaScope { MessageBanner("home_top") } }
            }
            rowDrawn()
            onNodeWithTag("nida:ring:s-1").performClick()
            showing("s-1")
            onNodeWithTag("nida:stories").performTouchInput { swipeLeft() }
            showing("s-2")
        }

    @Test
    fun aDragEndsByItsDistanceItsSpeedAndWhereItIs() {
        val d = 2f
        val w = 600f
        fun end(dx: Float, v: Float = 0f, rtl: Boolean = false, first: Boolean = false, last: Boolean = false) =
            storyRelease(dx, v, w, d, rtl, first, last)
        assertEquals(Release.SpringBack, end(-150f), "short and slow")
        assertEquals(Release.Next, end(-201f), "past a third")
        assertEquals(Release.Previous, end(201f))
        assertEquals(Release.Next, end(-50f, v = -1.1f), "a fling")
        assertEquals(Release.SpringBack, end(-50f, v = -0.9f), "too slow to be a fling")
        assertEquals(Release.SpringBack, end(-30f, v = -3f), "a fast nudge is no fling")
        assertEquals(Release.SpringBack, end(-50f, v = 1.5f), "a fling the other way")
        assertEquals(Release.Next, end(201f, rtl = true), "Arabic: to the right is next")
        assertEquals(Release.Previous, end(-201f, rtl = true))
        assertEquals(Release.Close, end(-201f, last = true), "past the last")
        assertEquals(Release.SpringBack, end(201f, first = true), "before the first")
        assertTrue(closesDown(241f, d))
        assertTrue(!closesDown(239f, d))
        assertEquals(30f, rubberBand(100f), 0.01f)
    }

    @Test
    fun theStageIsNineBySixteenAsLargeAsFits() {
        assertEquals(Stage(400.dp, (400f * 16f / 9f).dp, wide = false), stageOf(400.dp, 900.dp), "a phone fills its width")
        assertEquals(Stage(450.dp * (9f / 16f), 450.dp, wide = false), stageOf(400.dp, 450.dp), "a short window: its height")
        assertEquals(Stage(752.dp * (9f / 16f), 752.dp, wide = true), stageOf(1200.dp, 800.dp), "a wide window: height - 48")
    }
}
