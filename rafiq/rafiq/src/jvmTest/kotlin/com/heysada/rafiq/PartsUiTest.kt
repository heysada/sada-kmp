package com.heysada.rafiq

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import com.heysada.rafiq.model.ChoicesPart
import com.heysada.rafiq.model.ErrorPart
import com.heysada.rafiq.model.FormPart
import com.heysada.rafiq.model.ImagePart
import com.heysada.rafiq.model.Message
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.ToolProgressPart
import com.heysada.rafiq.ui.ActivityBox
import com.heysada.rafiq.ui.PartContext
import com.heysada.rafiq.ui.PartView
import com.heysada.rafiq.ui.RafiqTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ui.view.ViewNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PartsUiTest {
    private val message = RafiqJson.decodeFromString(Message.serializer(), File(System.getProperty("rafiq.fixtures"), "messages/every-part.json").readText())

    @Test
    fun aKindASlotHoldsWithoutItsViewSaysSoAndIsNeverDrawnAnotherWay() = runComposeUiTest {
        val slotted = message.parts.filter { it is PreviewPart || it is FormPart || it is ChoicesPart || it is ErrorPart || it is ToolProgressPart || it is TextPart }
        setContent {
            RafiqTheme(SEED, "en") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    slotted.forEach { PartView(it, PartContext(message.id, null, ME)) }
                }
            }
        }
        onAllNodes(hasText("This part came without its design, so it can't be shown.")).assertCountEquals(slotted.size)
        onAllNodesWithTag("preview-confirm").assertCountEquals(0)
    }

    @Test
    fun aPictureOnItsWayPulsesInItsBoxAndItsStandInIsNeverLoaded() = runComposeUiTest {
        // 424: a post's channel whose image is being made: `loading`, with an empty stand-in url.
        val card = RafiqJson.decodeFromString(
            Part.serializer(),
            """{"id":"u1","type":"ui","components":[{"type":"row","gap":12,"children":[
            {"type":"image","url":"data:image/svg+xml,","alt":"X post","width":96,"height":96,"loading":true},
            {"type":"text","text":"Image on the way…","style":"caption"}]}]}""",
        )
        val seen = mutableListOf<String>()
        setContent {
            RafiqTheme(SEED, "en") {
                PartView(
                    card,
                    PartContext(message.id, null, ME, resolve = {
                        seen += it
                        it
                    }),
                )
            }
        }
        onNodeWithTag("image-loading").assertExists().assertContentDescriptionEquals("Making the image…")
        onNodeWithText("Image on the way…").assertExists()
        assertTrue(seen.isEmpty(), seen.toString())
    }

    @Test
    fun aPictureIsDrawnHereAndRightToLeftInArabic() = runComposeUiTest {
        var direction: LayoutDirection? = null
        val image = message.parts.filterIsInstance<ImagePart>().first()
        setContent {
            RafiqTheme(SEED, "ar") {
                direction = LocalLayoutDirection.current
                PartView(image, PartContext(message.id, null, ME))
            }
        }
        assertEquals(LayoutDirection.Rtl, direction)
        onNodeWithTag("part-${image.id}").assertExists()
        onAllNodes(hasText("This part came without its design, so it can't be shown.")).assertCountEquals(0)
    }

    @Test
    fun theRunsBoxIsRafiqsDrawnByTheDesignAndOpensOnATap() = runComposeUiTest {
        val step = ViewNode(
            "s",
            "step",
            props = buildJsonObject {
                put("title", "Searched")
                put("status", "failed")
            },
        )
        fun box(summary: String, open: Boolean) = ViewNode(
            "activity",
            "disclosure",
            props = buildJsonObject {
                put("summary", summary)
                put("open", open)
            },
            children = listOf(step),
        )
        var view by mutableStateOf(box("Working…", true))
        setContent { RafiqTheme(SEED, "en") { ActivityBox(view) } }
        onNodeWithText("Working…").assertExists()
        onNodeWithText("Searched").assertExists()
        view = box("Worked for 12s · 1 step · 1 failed", false)
        waitForIdle()
        onNodeWithText("Worked for 12s · 1 step · 1 failed").assertExists()
        onAllNodes(hasText("Searched")).assertCountEquals(0)
        onNodeWithText("Worked for 12s · 1 step · 1 failed").performClick()
        onNodeWithText("Searched").assertExists()
    }
}
