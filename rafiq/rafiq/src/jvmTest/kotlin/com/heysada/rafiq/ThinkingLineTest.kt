package com.heysada.rafiq

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.ui.ThinkingSkeleton
import kotlin.test.Test
import kotlin.test.assertTrue

/** 449: while the assistant works there is its word and nothing under it: one line's height. */
class ThinkingLineTest {
    @Test
    fun thinkingIsOneLineOfWords() = runComposeUiTest {
        setContent { MaterialTheme { ThinkingSkeleton("Thinking") } }
        val bounds = onNodeWithTag("thinking").getBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top < 32.dp, "taller than a line: ${bounds.bottom - bounds.top}")
    }
}
