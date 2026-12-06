package com.heysada.rafiq

import com.heysada.rafiq.chat.canAnswer
import com.heysada.rafiq.chat.canEdit
import com.heysada.rafiq.chat.canRegenerate
import com.heysada.rafiq.chat.previewActions
import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.PreviewAction
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.UiText
import com.heysada.rafiq.model.Waiting
import com.heysada.rafiq.model.WaitingOn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RulesTest {
    private val preview = PreviewPart("p6", "call-2", "bank.transfer", "h", listOf(UiText("x")), listOf(PreviewAction.Confirm, PreviewAction.Refuse))
    private val waiting = run(status = RunStatus.Waiting, waiting = Waiting(WaitingOn.Confirm, "m1", "p6"))

    @Test
    fun aPreviewHasItsActionsOnlyForTheStarterWhileTheRunWaitsOnIt() {
        assertEquals(preview.actions, previewActions(waiting, "m1", preview, ME))
        // Someone else in the chat sees it without buttons.
        assertEquals(emptyList(), previewActions(waiting, "m1", preview, "u-2"))
        // Another part, another message, or a run that has ended: none.
        assertEquals(emptyList(), previewActions(waiting, "m1", preview.copy(id = "p7"), ME))
        assertEquals(emptyList(), previewActions(waiting, "m2", preview, ME))
        assertEquals(emptyList(), previewActions(waiting.copy(status = RunStatus.Done), "m1", preview, ME))
        assertEquals(emptyList(), previewActions(null, "m1", preview, ME))
        // Waiting on the same part but for a form, not a confirm.
        assertEquals(emptyList(), previewActions(waiting.copy(waiting = Waiting(WaitingOn.Form, "m1", "p6")), "m1", preview, ME))
        assertEquals(emptyList(), previewActions(waiting, "m1", preview, null))
    }

    @Test
    fun onlyTheStarterAnswersTheWaitedOnPart() {
        val form = run(status = RunStatus.Waiting, waiting = Waiting(WaitingOn.Form, "m1", "f"))
        assertTrue(canAnswer(form, "m1", TextPart("f", ""), ME))
        assertFalse(canAnswer(form, "m1", TextPart("f", ""), "u-2"))
        assertFalse(canAnswer(form, "m1", TextPart("g", ""), ME))
    }

    @Test
    fun editIsForOnesOwnMessages() {
        assertTrue(canEdit(envelope("a", 1, author = AuthorType.Human, authorId = ME), ME))
        assertFalse(canEdit(envelope("a", 1, author = AuthorType.Human, authorId = "u-2"), ME))
        assertFalse(canEdit(envelope("a", 1, author = AuthorType.Assistant), ME))
        assertFalse(canEdit(envelope("a", 1, author = AuthorType.Human, authorId = ME, superseded = true), ME))
    }

    @Test
    fun onlyTheLatestAnswerIsAskedAgainAndNotWhileARunWorks() {
        val messages = listOf(envelope("a", 1), envelope("q", 2, author = AuthorType.Human, authorId = ME), envelope("b", 3), envelope("c", 4, superseded = true))
        assertTrue(canRegenerate(messages[2], messages, null))
        assertFalse(canRegenerate(messages[0], messages, null))
        assertFalse(canRegenerate(messages[2], messages, run(status = RunStatus.Running)))
        assertTrue(canRegenerate(messages[2], messages, run(status = RunStatus.Done)))
    }
}
