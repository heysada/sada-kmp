package com.heysada.rafiq

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.model.ChoiceOption
import com.heysada.rafiq.model.ChoicesPart
import com.heysada.rafiq.model.PreviewAction
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.WaitingOn
import com.heysada.rafiq.ui.PartContext
import com.heysada.rafiq.ui.PartView
import com.heysada.rafiq.ui.RafiqTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import ui.view.ViewJson
import ui.view.ViewNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** A `part.v2` part drawn from its view with the renderer: its presses answer as the part's own. */
class ViewPartUiTest {
    private fun view(name: String): ViewNode {
        val json = ViewJson.parseToJsonElement(File(System.getProperty("ui.fixtures"), "views/$name.json").readText()).jsonObject
        return ViewJson.decodeFromJsonElement(ViewNode.serializer(), json["view"] as JsonObject)
    }

    private val preview = PreviewPart(
        id = "p1",
        callId = "c1",
        tool = "posts.schedule",
        argsHash = "ab12",
        components = emptyList(),
        actions = listOf(PreviewAction.Confirm, PreviewAction.Edit, PreviewAction.Refuse),
        view = view("rafiq.preview.en"),
    )

    @Test
    fun aPreviewsViewAnswersConfirmOnceAndEditAsTheEditAction() = runComposeUiTest {
        val answers = mutableListOf<JsonElement>()
        var settle: ((Boolean) -> Unit)? = null
        val context = PartContext(
            "m1",
            run(status = com.heysada.rafiq.model.RunStatus.Waiting, waiting = com.heysada.rafiq.model.Waiting(WaitingOn.Confirm, "m1", "p1")),
            ME,
            answering = { _, value, settled ->
                answers += value
                settle = settled
            },
        )
        setContent { RafiqTheme(SEED, "en") { Box(Modifier.width(380.dp)) { PartView(preview, context) } } }
        onNodeWithTag("view-p1").assertExists()
        onNodeWithTag("confirm").performClick()
        onNodeWithTag("confirm").performClick()
        assertEquals(listOf<JsonElement>(JsonPrimitive("confirm")), answers)
        // It didn't go: the view answers again.
        settle!!(false)
        waitForIdle()
        onNodeWithTag("edit").performClick()
        assertEquals(JsonObject(mapOf("action" to JsonPrimitive("edit"))), answers.last())
    }

    @Test
    fun aViewerWhoCantAnswerSeesThePreviewWithoutItsButtons() = runComposeUiTest {
        setContent { RafiqTheme(SEED, "en") { Box(Modifier.width(380.dp)) { PartView(preview, PartContext("m1", null, ME)) } } }
        onNodeWithTag("view-p1").assertExists()
        onAllNodesWithTag("confirm").assertCountEquals(0)
    }

    @Test
    fun aChoiceFromItsViewAnswersWithTheValue() = runComposeUiTest {
        val answers = mutableListOf<JsonElement>()
        val part = ChoicesPart("p2", listOf(ChoiceOption("today", "Today"), ChoiceOption("tomorrow", "Tomorrow")), multi = false, view = view("rafiq.choices.en"))
        val context = PartContext(
            "m1",
            run(status = com.heysada.rafiq.model.RunStatus.Waiting, waiting = com.heysada.rafiq.model.Waiting(WaitingOn.Choices, "m1", "p2")),
            ME,
            answer = { _, v -> answers += v },
        )
        setContent { RafiqTheme(SEED, "en") { Box(Modifier.width(380.dp)) { PartView(part, context) } } }
        onNodeWithTag("option.1").performClick()
        assertEquals(listOf<JsonElement>(JsonPrimitive("tomorrow")), answers)
    }
}
