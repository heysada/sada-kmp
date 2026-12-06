package com.heysada.sanad.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.heysada.sanad.fill

// The launcher: the round button a host may show instead of its own help button, with the number
// of replies the user hasn't read. Where it sits (the end side, above the host's own bars) is the
// platform entry's.

private const val MAX_SHOWN = 99

@Composable
public fun Launcher(
    unread: Int,
    label: String,
    unreadLabel: String,
    colour: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val said = if (unread > 0) "$label, ${fill(unreadLabel, "n" to "$unread")}" else label
    FloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        containerColor = colour ?: FloatingActionButtonDefaults.containerColor,
        modifier = modifier.size(56.dp).testTag("support-launcher").semantics { contentDescription = said },
    ) {
        BadgedBox(badge = { if (unread > 0) Badge(Modifier.testTag("support-launcher-badge")) { Text(if (unread > MAX_SHOWN) "$MAX_SHOWN+" else "$unread") } }) {
            Icon(SanadIcons.Chat, contentDescription = null)
        }
    }
}
