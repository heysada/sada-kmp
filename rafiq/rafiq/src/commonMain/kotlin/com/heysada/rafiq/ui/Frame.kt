package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.model.AppInfo

/**
 * A screen's top bar, flat on the screen's background: the way back or close at the start, the
 * title (with the app's logo), actions at the end. [navigation] is the icon of the way back.
 */
@Composable
internal fun Bar(
    title: String,
    logo: String?,
    onBack: (() -> Unit)?,
    backLabel: String,
    navigation: ImageVector = RafiqIcons.Back,
    backTag: String = "bar-back",
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = BAR_HEIGHT).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onBack != null) BarIcon(navigation, backLabel, onBack, Modifier.testTag(backTag))
            if (logo != null) AsyncImage(logo, null, Modifier.padding(start = if (onBack == null) 12.dp else 0.dp).size(28.dp).clip(CircleShape))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = if (onBack == null && logo == null) 12.dp else 4.dp),
            )
            actions()
        }
    }
}

/** A bar's round icon button, described for screen readers by [label]. */
@Composable
internal fun BarIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) }
}

internal val BAR_HEIGHT = 56.dp

/** The app, read once per [Rafiq]; null until it comes (or when it can't be read). */
@Composable
internal fun appOf(rafiq: Rafiq): AppInfo? {
    val app by rafiq.app.collectAsState()
    LaunchedEffect(rafiq) { runCatching { rafiq.loadApp() } }
    return app
}

/** The screens' language: the host's choice, the client's setting, else the app's locale. */
internal fun languageOf(rafiq: Rafiq, app: AppInfo?): String? = rafiq.language ?: app?.settings?.language ?: app?.locale

/** The design's logo, as a link the screens can load. */
@Composable
internal fun logoOf(rafiq: Rafiq): String? = brandOf(LocalDesign.current).logo?.let(rafiq.api::resolveUrl)
