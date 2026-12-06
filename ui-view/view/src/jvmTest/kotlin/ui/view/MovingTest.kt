package ui.view

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The moving nodes, as the web renderer's tests check them: a pager's pages and events, a
 * countdown's text, a wheel that turns only to the host's result, a scratch card's reveal. */
class MovingTest {
    private val fixtures = File(System.getProperty("ui.fixtures"))
    private val bundle = Bundle.parse(fixtures.resolve("bundle.json").readText())

    private fun text(id: String, said: String) = ViewNode(id = id, type = "text", props = JsonObject(mapOf("text" to JsonPrimitive(said))))

    private fun pager() = ViewNode(
        id = "p",
        type = "pager",
        children = listOf(
            ViewNode(id = "one", type = "column", children = listOf(text("one-t", "One"))),
            ViewNode(id = "two", type = "column", children = listOf(text("two-t", "Two"))),
        ),
    )

    @Test
    fun aTapOnTheEndSideMovesOnAndPastTheLastItIsDone() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(pager(), bundle = bundle, onEvent = { seen += it }) } }
        onNodeWithText("One").assertExists()
        onNodeWithTag("p").performTouchInput { click(centerRight) }
        onNodeWithText("Two").assertExists()
        onNodeWithTag("p").performTouchInput { click(centerRight) }
        assertEquals(listOf(UiEvent("p", "page", JsonPrimitive(1)), UiEvent("p", "done")), seen)
    }

    @Test
    fun aPagerInARunDrawsTheBarsAroundItsOwn() = runComposeUiTest {
        // A story among the row's: the others' bars before (full) and after (empty) its own two.
        val cases = listOf(
            Triple(JsonPrimitive(3), JsonPrimitive(4), 9),
            Triple(JsonPrimitive(0), JsonPrimitive(0), 2),
            Triple(JsonPrimitive("2"), JsonPrimitive(-5), 4),
            Triple(JsonPrimitive("x"), JsonPrimitive(1_000), 42),
        )
        var case by mutableStateOf(cases.first())
        setContent {
            val (before, after) = case
            Box(Modifier.width(300.dp)) {
                UiView(
                    pager().copy(props = JsonObject(mapOf("progress_before" to before, "progress_after" to after))),
                    bundle = bundle,
                )
            }
        }
        for (c in cases) {
            case = c
            waitForIdle()
            onAllNodesWithTag("p.bar", useUnmergedTree = true).assertCountEquals(c.third)
        }
    }

    @Test
    fun inArabicTheEndSideIsTheLeft() = runComposeUiTest {
        setContent { Box(Modifier.width(300.dp)) { UiView(pager(), bundle = bundle, locale = "ar") } }
        onNodeWithTag("p").performTouchInput { click(centerLeft) }
        onNodeWithText("Two").assertExists()
    }

    private fun timed(swipe: Boolean = true) = pager().let { p ->
        p.copy(props = JsonObject(mapOf("auto_advance_ms" to JsonPrimitive(1_000), "swipe" to JsonPrimitive(swipe))))
    }

    @Test
    fun aTapOnTheStartSideOfTheFirstPageSaysBack() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(pager(), bundle = bundle, onEvent = { seen += it }) } }
        onNodeWithTag("p").performTouchInput { click(centerLeft) }
        onNodeWithText("One").assertExists()
        assertEquals(listOf(UiEvent("p", "back")), seen)
    }

    @Test
    fun withSwipeOffADragIsTheHostsAndATapStillMoves() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(timed(swipe = false), bundle = bundle, onEvent = { seen += it }) } }
        mainClock.autoAdvance = false
        onNodeWithTag("p").performTouchInput { swipeLeft() }
        mainClock.advanceTimeBy(100)
        onNodeWithText("One").assertExists()
        assertTrue(seen.isEmpty())
        onNodeWithTag("p").performTouchInput { click(centerRight) }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Two").assertExists()
    }

    @Test
    fun withSwipeOnABackwardsSwipeOnTheFirstPageSaysBack() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(pager(), bundle = bundle, onEvent = { seen += it }) } }
        onNodeWithTag("p").performTouchInput { swipeRight() }
        onNodeWithTag("p").performTouchInput { swipeLeft() }
        onNodeWithText("Two").assertExists()
        assertEquals(listOf(UiEvent("p", "back"), UiEvent("p", "page", JsonPrimitive(1))), seen)
    }

    @Test
    fun itMovesOnByItselfAndAHeldPressPausesWhereItIs() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(timed(), bundle = bundle, onEvent = { seen += it }) } }
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(600)
        onNodeWithTag("p").performTouchInput { down(center) }
        mainClock.advanceTimeBy(2_000)
        onNodeWithText("One").assertExists()
        assertTrue(seen.isEmpty(), "held: it waits")
        onNodeWithTag("p").performTouchInput { up() }
        mainClock.advanceTimeBy(300)
        onNodeWithText("One").assertExists()
        mainClock.advanceTimeBy(300)
        onNodeWithText("Two").assertExists()
        assertEquals(listOf(UiEvent("p", "page", JsonPrimitive(1))), seen, "a released hold is not a tap")
    }

    @Test
    fun aPageWithAVideoMovesOnWhenTheVideoEnds() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        var end: (() -> Unit)? = null
        val player: VideoPlayer = { _, ended -> end = ended }
        val node = timed().let { p ->
            p.copy(children = listOf(ViewNode(id = "clip", type = "video", props = JsonObject(mapOf("url" to JsonPrimitive("v.mp4"))))) + p.children!!.drop(1))
        }
        setContent { Box(Modifier.width(300.dp)) { UiView(node, bundle = bundle, onEvent = { seen += it }, videoPlayer = player) } }
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(3_000)
        assertTrue(seen.isEmpty(), "not on the timer")
        end!!()
        mainClock.advanceTimeBy(100)
        onNodeWithText("Two").assertExists()
        assertEquals(listOf(UiEvent("clip", "ended"), UiEvent("p", "page", JsonPrimitive(1))), seen)
    }

    @Test
    fun aTapMovesByWhereItLandsTheReadingDirectionAndTheTapsMode() {
        // (x across 300, rtl, taps) -> step: 1 on, -1 back, 0 neither.
        val table = listOf(
            Triple(10f, false, "sides") to -1, Triple(150f, false, "sides") to 0, Triple(290f, false, "sides") to 1,
            Triple(10f, true, "sides") to 1, Triple(150f, true, "sides") to 0, Triple(290f, true, "sides") to -1,
            Triple(10f, false, "story") to -1, Triple(150f, false, "story") to 1, Triple(290f, false, "story") to 1,
            Triple(10f, true, "story") to 1, Triple(150f, true, "story") to 1, Triple(290f, true, "story") to -1,
            Triple(99f, false, "story") to -1, Triple(101f, false, "story") to 1, Triple(201f, true, "story") to -1,
        )
        for ((at, step) in table) {
            val (x, rtl, taps) = at
            assertEquals(step, tapTurn(x, 300f, rtl, taps), "x=$x rtl=$rtl taps=$taps")
        }
    }

    private fun story(pages: Int = 3) = ViewNode(
        id = "p",
        type = "pager",
        props = JsonObject(mapOf("taps" to JsonPrimitive("story"), "swipe" to JsonPrimitive(false), "auto_advance_ms" to JsonPrimitive(1_000))),
        children = (0 until pages).map { i ->
            ViewNode(
                id = "page$i",
                type = "stack",
                children = listOf(
                    ViewNode(id = "media$i", type = "column", style = JsonObject(mapOf("background" to JsonPrimitive("#ff0000"), "height" to JsonPrimitive(200)))),
                    ViewNode(
                        id = "over$i",
                        type = "column",
                        style = JsonObject(mapOf("background" to JsonPrimitive("#00ff00"))),
                        children = listOf(text("t$i", "Page $i")),
                    ),
                ),
            )
        },
    )

    @Test
    fun inAStoryOneTapIsOnePageAndTheMiddleGoesOn() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(story(), bundle = bundle, onEvent = { seen += it }) } }
        mainClock.autoAdvance = false
        onNodeWithTag("p").performTouchInput { click(center) }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Page 1").assertExists()
        onNodeWithTag("p").performTouchInput { click(centerRight) }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Page 2").assertExists()
        onNodeWithTag("p").performTouchInput { click(centerLeft) }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Page 1").assertExists()
        assertEquals(listOf(1, 2, 1).map { UiEvent("p", "page", JsonPrimitive(it)) }, seen)
    }

    @Test
    fun aHeldStoryPausesAndHidesItsChromeUntilLetGo() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        setContent { Box(Modifier.width(300.dp)) { UiView(story(), bundle = bundle, onEvent = { seen += it }) } }
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(100)
        assertTrue(green(), "the layer over the media shows")
        onNodeWithTag("p").performTouchInput { down(center) }
        mainClock.advanceTimeBy(2_500)
        onNodeWithTag("p").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "paused"))
        assertTrue(!green(), "held: the words layer faded out")
        onNodeWithText("Page 0").assertExists()
        onNodeWithTag("p").performTouchInput { up() }
        mainClock.advanceTimeBy(300)
        assertTrue(green(), "let go: back")
        onNodeWithText("Page 0").assertExists()
        assertTrue(seen.isEmpty(), "a hold is not a tap")
    }

    private fun ComposeUiTest.green(): Boolean {
        val image = onNodeWithTag("p").captureToImage().toAwtImage()
        for (y in 0 until image.height step 4) {
            for (x in 0 until image.width step 4) {
                val rgb = image.getRGB(x, y)
                if ((rgb shr 8 and 0xff) > 200 && (rgb shr 16 and 0xff) < 60) return true
            }
        }
        return false
    }

    @Test
    fun dotsShowOnePerPage() = runComposeUiTest {
        val node = pager().let { p ->
            p.copy(props = JsonObject(mapOf("progress_style" to JsonPrimitive("dots"))), children = p.children!! + ViewNode(id = "three", type = "column"))
        }
        setContent { Box(Modifier.width(300.dp)) { UiView(node, bundle = bundle) } }
        onAllNodesWithTag("p.dot").assertCountEquals(3)
    }

    @Test
    fun anIconOnlyButtonDrawsNoLabelAndSaysItToAScreenReader() = runComposeUiTest {
        val node = ViewNode(
            id = "x",
            type = "button",
            props = JsonObject(mapOf("icon" to JsonPrimitive("close"), "icon_only" to JsonPrimitive(true), "label" to JsonPrimitive("Close"))),
            action = Action(kind = "dismiss"),
        )
        setContent { Box(Modifier.width(300.dp)) { UiView(node, bundle = bundle) } }
        onNodeWithText("Close").assertDoesNotExist()
        onNodeWithContentDescription("Close").assertExists().assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(40.dp)
    }

    @Test
    fun noTwoNeighbouringWheelSlicesShareAColour() {
        for (n in 2..9) {
            for (i in 0 until n) {
                assertTrue(wheelFill(i, n) != wheelFill((i + 1) % n, n), "$n slices, $i")
            }
        }
    }

    @Test
    fun aCountdownReadsHoursMinutesSeconds() {
        assertEquals("01:02:03", countdownText(3_723_000, days = false))
        assertEquals("02:00:00:01", countdownText(172_801_000, days = false))
        assertEquals("00:00:00:05", countdownText(5_000, days = true))
    }

    @Test
    fun aPastCountdownShowsItsWordsAndSaysExpired() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        val node = ViewNode(
            id = "c",
            type = "countdown",
            props = JsonObject(mapOf("target" to JsonPrimitive("2020-01-01T00:00:00Z"), "expired_text" to JsonPrimitive("Over"))),
        )
        setContent { UiView(node, bundle = bundle, onEvent = { seen += it }) }
        onNodeWithText("Over").assertExists()
        waitForIdle()
        assertEquals(listOf(UiEvent("c", "expired")), seen)
    }

    @Test
    fun aWheelAsksTheHostAndLandsOnlyOnTheResultItGives() = runComposeUiTest {
        val asked = mutableListOf<UiAction>()
        val seen = mutableListOf<UiEvent>()
        var result by mutableStateOf<String?>(null)
        fun wheel() = ViewNode(
            id = "w",
            type = "wheel",
            props = JsonObject(
                mapOf(
                    "segments" to JsonArray(
                        listOf(
                            JsonObject(mapOf("id" to JsonPrimitive("big"), "label" to JsonPrimitive("SAR 100"))),
                            JsonObject(mapOf("id" to JsonPrimitive("lose"), "label" to JsonPrimitive("Next time"))),
                        ),
                    ),
                    "result" to (result?.let(::JsonPrimitive) ?: JsonNull),
                    "spin_ms" to JsonPrimitive(500),
                ),
            ),
            action = Action(kind = "tool", tool = "nida.play"),
        )
        setContent { Box(Modifier.width(300.dp)) { UiView(wheel(), bundle = bundle, onEvent = { seen += it }) { asked += it } } }
        onNodeWithText("Spin").performClick()
        assertEquals("nida.play", asked.single().action.tool)
        assertTrue(seen.isEmpty())
        result = "lose"
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        assertEquals(listOf(UiEvent("w", "landed", JsonPrimitive("lose"))), seen)
    }

    @Test
    fun aScratchCardOpensOnAPressToo() = runComposeUiTest {
        val seen = mutableListOf<UiEvent>()
        val node = ViewNode(id = "s", type = "scratch", children = listOf(text("prize", "SAR 5")))
        setContent { Box(Modifier.width(300.dp)) { UiView(node, bundle = bundle, onEvent = { seen += it }) } }
        onNodeWithText("SAR 5").assertExists()
        onNodeWithTag("s").performClick()
        waitForIdle()
        assertEquals(listOf(UiEvent("s", "revealed")), seen)
    }
}
