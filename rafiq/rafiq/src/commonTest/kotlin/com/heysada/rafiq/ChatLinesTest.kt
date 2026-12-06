package com.heysada.rafiq

import com.heysada.rafiq.chat.groupsOf
import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.Waiting
import com.heysada.rafiq.model.WaitingOn
import com.heysada.rafiq.ui.lastWaiting
import com.heysada.rafiq.ui.showsRunLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 432: the chat says it works while it works, and ends on the card the viewer answers. */
class ChatLinesTest {
    @Test
    fun theRunLineShowsWhileItWorksAndNeverUnderTheViewersOwnCard() {
        assertTrue(showsRunLine(run(status = RunStatus.Running), ME))
        assertTrue(showsRunLine(run(status = RunStatus.Queued), ME))
        assertTrue(showsRunLine(run(status = RunStatus.Failed), ME))
        val confirm = Waiting(WaitingOn.Confirm, "a1", "p")
        assertFalse(showsRunLine(run(status = RunStatus.Waiting, waiting = confirm), ME))
        assertTrue(showsRunLine(run(status = RunStatus.Waiting, startedBy = "u-other", waiting = confirm), ME))
        assertFalse(showsRunLine(run(status = RunStatus.Done), ME))
    }

    @Test
    fun theCardTheViewersRunWaitsOnIsLast() {
        val groups = groupsOf(
            listOf(
                envelope("h1", 1, author = AuthorType.Human, authorId = ME),
                envelope("a1", 2, runId = "r1"),
                envelope("h2", 3, author = AuthorType.Human, authorId = "u-other"),
            ),
            emptyList(),
        )
        val waits = run(status = RunStatus.Waiting, waiting = Waiting(WaitingOn.Confirm, "a1", "p"))
        assertEquals(listOf("h1", "h2", "a1"), lastWaiting(groups, waits, ME).map { it.key })
        assertEquals(listOf("h1", "a1", "h2"), lastWaiting(groups, waits, "u-other").map { it.key })
        assertEquals(listOf("h1", "a1", "h2"), lastWaiting(groups, null, ME).map { it.key })
    }
}
