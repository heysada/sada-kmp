package ui.view

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewUiTest {
    private val fixtures = File(System.getProperty("ui.fixtures"))
    private val bundle = Bundle.parse(fixtures.resolve("bundle.json").readText())

    private fun view(name: String): ViewNode {
        val json = ViewJson.parseToJsonElement(fixtures.resolve("views/$name.json").readText()).jsonObject
        return ViewJson.decodeFromJsonElement(ViewNode.serializer(), json["view"] as JsonObject)
    }

    // As a story's page sets it: the picture as wide as the page.
    private val fill = JsonObject(mapOf("width" to JsonPrimitive("fill"), "max_width" to JsonPrimitive("fill")))

    @Test
    fun aCroppedPictureWithAHeightAndNoWidthFillsTheWidthItIsGiven() = runComposeUiTest {
        val props = mapOf(
            "url" to JsonPrimitive("https://example.com/tall.png"),
            "fit" to JsonPrimitive("crop"),
            "height" to JsonPrimitive(120),
            "expandable" to JsonPrimitive(false),
            "alt" to JsonPrimitive("A tall picture"),
        )
        setContent { Box(Modifier.width(380.dp)) { UiView(ViewNode(id = "pic", type = "image", props = JsonObject(props), style = fill), bundle = bundle) } }
        onNodeWithContentDescription("A tall picture").assertWidthIsEqualTo(380.dp).assertHeightIsEqualTo(120.dp)
    }

    @Test
    fun aPreviewsConfirmPressedTwiceAnswersOnce() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        var busy by mutableStateOf(false)
        setContent {
            Box(Modifier.width(380.dp)) {
                UiView(view("rafiq.preview.en"), bundle = bundle, busy = busy) { seen += it }
            }
        }
        onNodeWithTag("confirm").performClick()
        onNodeWithTag("confirm").performClick()
        assertEquals(1, seen.size)
        assertEquals(JsonPrimitive("confirm"), seen.single().action.value)
        // The chat takes it (busy); the controls stay off until it's settled.
        busy = true
        waitForIdle()
        onNodeWithTag("refuse").performClick()
        assertEquals(1, seen.size)
    }

    @Test
    fun aReleasedAnswerCanBeGivenAgain() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        val state = UiViewState(view("rafiq.preview.en"))
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.preview.en"), bundle = bundle, state = state) { seen += it } } }
        onNodeWithTag("edit").performClick()
        onNodeWithTag("edit").performClick()
        assertEquals(1, seen.size)
        state.release()
        onNodeWithTag("edit").performClick()
        assertEquals(2, seen.size)
    }

    @Test
    fun aViewerWhoCantAnswerSeesNoAnsweringControl() = runComposeUiTest {
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.preview.en"), bundle = bundle, disabled = true) } }
        onAllNodesWithTag("confirm").assertCountEquals(0)
        onAllNodesWithTag("actions").assertCountEquals(0)
        onNodeWithText("Schedule a post").assertExists()
    }

    @Test
    fun aChoiceAnswersWithItsValueAtOneTap() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.choices.en"), bundle = bundle) { seen += it } } }
        // A single choice answers with a tap: its submit waits until "Other…" is open.
        onAllNodesWithTag("choose").assertCountEquals(0)
        onNodeWithTag("option.1").performClick()
        assertEquals(JsonPrimitive("tomorrow"), seen.single().action.value)
        assertEquals(JsonObject(mapOf("choice" to JsonPrimitive("tomorrow"))), seen.single().values)
    }

    @Test
    fun otherOpensABoxAndItsWordsAreTheAnswer() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.choices.en"), bundle = bundle) { seen += it } } }
        onNodeWithTag("option.2").performClick()
        onNodeWithTag("other~choice").performTextInput("Next week")
        onNodeWithTag("choose").performClick()
        assertEquals(JsonObject(mapOf("choice" to JsonPrimitive("Next week"))), seen.single().values)
    }

    @Test
    fun aSteppedFormChecksEachFieldReviewsThenSends() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.form.en"), bundle = bundle) { seen += it } } }
        onNodeWithText("Step 1 of 5").assertExists()
        onNodeWithTag("next").performClick()
        onNodeWithTag("field.0~error").assertExists()
        onNodeWithTag("field.0~box").performTextInput("Autumn")
        onNodeWithTag("next").performClick()
        onNodeWithText("Step 2 of 5").assertExists()
        onNodeWithTag("field.1~box").performTextInput("2.5")
        onNodeWithTag("next").performClick()
        onNodeWithText("Enter a whole number.").assertExists()
        // Not needed: it may be skipped, and its wrong value goes with the skip.
        onNodeWithTag("skip").performClick()
        onNodeWithText("Step 3 of 5").assertExists()
        // Needed: no skip.
        onAllNodesWithTag("skip").assertCountEquals(0)
        onNodeWithTag("field.2~box").performTextInput("2026-11-01")
        onNodeWithTag("next").performClick()
        // A choice of one moves on at a tap.
        onNodeWithTag("field.3~${firstOption("rafiq.form.en", "field.3")}").performClick()
        onNodeWithTag("field.4~true").performClick()
        onNodeWithText("Your answers").assertExists()
        onNodeWithTag("submit").performClick()
        val sent = seen.single()
        assertEquals("submit", sent.action.kind)
        assertEquals(JsonPrimitive("Autumn"), sent.values["name"])
        assertEquals(JsonPrimitive(true), sent.values["public"])
        assertTrue("budget" !in sent.values)
        assertEquals(JsonPrimitive("2026-11-01"), sent.values["start"])
    }

    private fun firstOption(name: String, id: String): String {
        val field = view(name).find(id)!!.field!!
        return field.options!!.first().value
    }

    @Test
    fun anArabicViewReadsRightToLeft() = runComposeUiTest {
        setContent { Box(Modifier.width(380.dp)) { UiView(view("rafiq.preview.ar"), bundle = bundle, locale = "ar") } }
        onAllNodesWithText("تأكيد", substring = true).assertCountEquals(1)
    }

    @Test
    fun aComponentThisRendererDoesntKnowDrawsAPlaceholderWithItsChildren() = runComposeUiTest {
        val node = ViewNode(
            id = "x",
            type = "carousel",
            children = listOf(ViewNode(id = "t", type = "text", props = JsonObject(mapOf("text" to JsonPrimitive("Inside"))))),
        )
        setContent { UiView(node, bundle = bundle) }
        onNodeWithText("This part can't be shown here.").assertExists()
        onNodeWithText("Inside").assertExists()
    }

    @Test
    fun aGallerysPicksAreSentByItsSubmit() = runComposeUiTest {
        val seen = mutableListOf<UiAction>()
        val v = view("rafiq.gallery.en")
        setContent { Box(Modifier.width(380.dp)) { UiView(v, bundle = bundle) { seen += it } } }
        val gallery = fieldsIn(v).single()
        val ids = (gallery.props!!["items"] as JsonArray).map { (it as JsonObject)["id"]!!.toString().trim('"') }
        val submit = v.findSubmit()!!
        onNodeWithTag(submit.id).performClick()
        assertEquals(0, seen.size)
        onAllNodesWithText(ids.first(), substring = true).assertCountEquals(0)
        onNodeWithTag(gallery.id).assertExists()
    }

    private fun ViewNode.findSubmit(): ViewNode? {
        if (action?.kind == "submit") return this
        return children.orEmpty().firstNotNullOfOrNull { it.findSubmit() }
    }
}
