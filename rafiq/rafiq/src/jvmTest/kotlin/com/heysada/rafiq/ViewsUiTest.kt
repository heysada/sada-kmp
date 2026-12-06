package com.heysada.rafiq

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.chat.canAnswer
import com.heysada.rafiq.model.Component
import com.heysada.rafiq.model.PreviewAction
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.UiAlign
import com.heysada.rafiq.model.UiButton
import com.heysada.rafiq.model.UiButtonStyle
import com.heysada.rafiq.model.UiColumn
import com.heysada.rafiq.model.UiImage
import com.heysada.rafiq.model.UiKv
import com.heysada.rafiq.model.UiKvItem
import com.heysada.rafiq.model.UiPart
import com.heysada.rafiq.model.UiRow
import com.heysada.rafiq.model.UiText
import com.heysada.rafiq.model.UiTextStyle
import com.heysada.rafiq.model.Waiting
import com.heysada.rafiq.model.WaitingOn
import com.heysada.rafiq.ui.PartContext
import com.heysada.rafiq.ui.PartView
import com.heysada.rafiq.ui.RafiqTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Chat views (347): a tool's records as cards with their images and buttons. A view's buttons
 * answer whenever its message lists it as actionable, not only while a run waits on it. A picture of each language goes to
 * build/screenshots-347 (the images are addresses no test can load: their boxes show empty).
 */
class ViewsUiTest {
    private val out = File("build/screenshots-347").also { it.mkdirs() }

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", out.resolve("$name.png"))
    }

    private fun card(title: String, approve: String, edit: String, reject: String, n: Int): Component = UiRow(
        gap = 12,
        align = UiAlign.Start,
        children = listOf(
            UiImage("https://media.example.test/p/$n.png", title, 96, 96),
            UiColumn(
                gap = 4,
                children = listOf(
                    UiText(title, UiTextStyle.Subtitle),
                    UiKv(listOf(UiKvItem("Status", "pending"), UiKvItem("Channels", "Instagram feed, X post"))),
                    UiRow(
                        gap = 8,
                        children = listOf(
                            UiButton(approve, "approve-$n", UiButtonStyle.Primary),
                            UiButton(edit, "edit-$n", UiButtonStyle.Secondary),
                            UiButton(reject, "reject-$n", UiButtonStyle.Danger),
                        ),
                    ),
                ),
            ),
        ),
    )

    private val view = UiPart(
        "view-c1",
        listOf(card("Pay bills in one tap", "Approve", "Edit", "Reject", 0), card("Weekend cashback", "Approve", "Edit", "Reject", 1)),
    )
    private val arabic = UiPart(
        "view-c1",
        listOf(card("ادفع فواتيرك بلمسة", "اعتماد", "تعديل", "رفض", 0), card("استرداد نقدي في العطلة", "اعتماد", "تعديل", "رفض", 1)),
    )

    @Test
    fun aViewsButtonsAnswerWhileItIsActionableAndNoRunOfTheirsWaits() {
        val waitingElsewhere = run(status = RunStatus.Waiting, waiting = Waiting(WaitingOn.Confirm, "m9", "preview"))
        assertTrue(canAnswer(null, "m1", view, ME, listOf("view-c1")))
        assertTrue(canAnswer(waitingElsewhere.copy(startedBy = "u-2"), "m1", view, ME, listOf("view-c1")))
        assertFalse(canAnswer(waitingElsewhere, "m1", view, ME, listOf("view-c1")))
        assertFalse(canAnswer(null, "m1", view, ME))
        assertFalse(canAnswer(null, "m1", view, null, listOf("view-c1")))
    }

    @Test
    fun aPostCardAnswersWithItsActionInEnglish() = runComposeUiTest {
        val answers = mutableListOf<Pair<String, JsonElement>>()
        setContent {
            RafiqTheme(SEED, "en") {
                PartView(
                    view,
                    PartContext("m1", null, ME, answer = { id, v -> answers += id to v }, actionable = listOf("view-c1")),
                    Modifier.size(390.dp, 360.dp),
                )
            }
        }
        onNodeWithText("Pay bills in one tap").assertExists()
        shot("view-en")
        onAllNodes(androidx.compose.ui.test.hasText("Approve"))[0].assertIsEnabled().performClick()
        assertEquals(listOf<Pair<String, JsonElement>>("view-c1" to JsonPrimitive("approve-0")), answers)
    }

    @Test
    fun theSameViewInArabicIsReadOnlyOnceItIsNoLongerActionable() = runComposeUiTest {
        setContent {
            RafiqTheme(SEED, "ar") { PartView(arabic, PartContext("m1", null, ME), Modifier.size(390.dp, 360.dp)) }
        }
        onNodeWithText("ادفع فواتيرك بلمسة").assertExists()
        onAllNodes(androidx.compose.ui.test.hasText("اعتماد"))[0].assertIsNotEnabled()
        shot("view-ar")
    }
}
