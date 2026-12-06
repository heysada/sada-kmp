package com.heysada.sanad.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.heysada.sanad.Strings
import com.heysada.sanad.SupportLanguage

// What the SDK draws over the host's own screens when the host switches it on: the floating
// launcher (the launcher, draggable: each platform moves the small view it sits in by the deltas
// and snaps it with snapLauncher once let go) and the prompt after a screenshot.

/**
 * The launcher as the SDK floats it: [Launcher], and a drag reports each move ([onDrag], in px)
 * and its end ([onDragEnd]); a tap opens.
 */
@Composable
public fun FloatingLauncher(
    unread: Int,
    t: Strings,
    colour: Color? = null,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onClick: () -> Unit,
) {
    Launcher(
        unread = unread,
        label = t.launcher,
        unreadLabel = t.unread,
        colour = colour,
        modifier =
        Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = onDragEnd,
                onDragCancel = onDragEnd,
            ) { change, delta ->
                change.consume()
                onDrag(delta)
            }
        },
        onClick = onClick,
    )
}

/**
 * The prompt after the user took a screenshot: one line and two buttons, at the top of the
 * screen (the system's own screenshot preview holds the bottom), never blocking it. It goes on its
 * own after ten seconds (the platform's timer).
 */
@Composable
public fun ScreenshotPrompt(
    t: Strings,
    language: SupportLanguage,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val direction = if (language == SupportLanguage.Ar) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1F2328),
            contentColor = Color.White,
            shadowElevation = 6.dp,
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("support-screenshot-prompt")
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Text(t.screenshotPrompt, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("support-prompt-dismiss")) {
                    Text(t.notNow, color = Color(0xFFB7BDC6))
                }
                TextButton(onClick = onOpen, modifier = Modifier.testTag("support-prompt-open")) {
                    Text(t.getHelp, color = Color(0xFF7DB4FF))
                }
            }
        }
    }
}
