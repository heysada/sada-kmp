package com.heysada.rafiq.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.chat.linkHost
import com.heysada.rafiq.chat.shownValue
import com.heysada.rafiq.model.Component
import com.heysada.rafiq.model.UiAlign
import com.heysada.rafiq.model.UiButton
import com.heysada.rafiq.model.UiButtonStyle
import com.heysada.rafiq.model.UiChip
import com.heysada.rafiq.model.UiColumn
import com.heysada.rafiq.model.UiImage
import com.heysada.rafiq.model.UiInput
import com.heysada.rafiq.model.UiKv
import com.heysada.rafiq.model.UiRow
import com.heysada.rafiq.model.UiSelect
import com.heysada.rafiq.model.UiTable
import com.heysada.rafiq.model.UiText
import com.heysada.rafiq.model.UiTextStyle
import com.heysada.rafiq.model.UnknownComponent
import kotlinx.serialization.json.JsonNull

/**
 * Declarative components drawn natively. A button answers the part with its `action` when
 * [onAction] is given (the run waits on this part, and the viewer may answer); otherwise it is
 * drawn without a click. Inputs and selects keep their values on the device.
 */
@Composable
internal fun Components(components: List<Component>, resolve: (String) -> String, onAction: ((String) -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        components.forEach { ComponentView(it, resolve, onAction) }
    }
}

@Composable
private fun ComponentView(component: Component, resolve: (String) -> String, onAction: ((String) -> Unit)?) {
    when (component) {
        is UiColumn -> Column(
            verticalArrangement = Arrangement.spacedBy((component.gap ?: 8).dp),
            horizontalAlignment = when (component.align) {
                UiAlign.Center -> Alignment.CenterHorizontally
                UiAlign.End -> Alignment.End
                else -> Alignment.Start
            },
        ) { component.children.forEach { ComponentView(it, resolve, onAction) } }

        is UiRow -> {
            // A card's row (an image beside a column of words) fills the width, the column taking
            // what is left; a row of buttons or chips scrolls sideways.
            val card = component.children.any { it is UiColumn }
            Row(
                if (card) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy((component.gap ?: 8).dp),
                verticalAlignment = when (component.align) {
                    UiAlign.Start -> Alignment.Top
                    UiAlign.End -> Alignment.Bottom
                    else -> Alignment.CenterVertically
                },
            ) {
                component.children.forEach {
                    if (card && it is UiColumn) {
                        Box(Modifier.weight(1f)) { ComponentView(it, resolve, onAction) }
                    } else {
                        ComponentView(it, resolve, onAction)
                    }
                }
            }
        }

        is UiText -> Text(
            component.text,
            style = when (component.style) {
                UiTextStyle.Title -> MaterialTheme.typography.titleMedium
                UiTextStyle.Subtitle -> MaterialTheme.typography.titleSmall
                UiTextStyle.Caption -> MaterialTheme.typography.labelSmall
                else -> MaterialTheme.typography.bodyMedium
            },
            fontFamily = if (component.style == UiTextStyle.Code) FontFamily.Monospace else null,
        )

        is UiImage -> if (component.loading == true) {
            LoadingImage(component)
        } else {
            ViewableImage(
                url = resolve(component.url),
                alt = component.alt,
                contentScale = if (component.width != null && component.height != null) ContentScale.Crop else ContentScale.Fit,
                imageModifier = if (component.width != null && component.height != null) {
                    Modifier.size(component.width.dp, component.height.dp).clip(MaterialTheme.shapes.small)
                } else {
                    Modifier.widthIn(max = 280.dp)
                },
            )
        }

        is UiButton -> {
            val click = { onAction?.invoke(component.action) ?: Unit }
            when (component.style) {
                UiButtonStyle.Secondary -> OutlinedButton(onClick = click, enabled = onAction != null) { Text(component.label) }

                UiButtonStyle.Danger -> Button(
                    onClick = click,
                    enabled = onAction != null,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(component.label) }

                else -> Button(onClick = click, enabled = onAction != null) { Text(component.label) }
            }
        }

        is UiChip -> {
            var selected by remember(component) { mutableStateOf(component.selected == true) }
            FilterChip(
                selected = selected,
                onClick = { if (component.value != null) selected = !selected },
                label = { Text(component.label) },
                enabled = true,
            )
        }

        is UiInput -> {
            var value by remember(component) { mutableStateOf(component.value.orEmpty()) }
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = component.label?.let { { Text(it) } },
                placeholder = component.placeholder?.let { { Text(it) } },
                singleLine = component.multiline != true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UiSelect -> {
            var open by remember { mutableStateOf(false) }
            var chosen by remember(component) { mutableStateOf<String?>(null) }
            Column {
                component.label?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                OutlinedButton(onClick = { open = true }) {
                    Text(component.options.firstOrNull { it.value == chosen }?.label ?: rafiqStrings.choose)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    component.options.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = {
                            chosen = option.value
                            open = false
                        })
                    }
                }
            }
        }

        is UiTable -> Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row { component.columns.forEach { Cell(it.label, bold = true) } }
            HorizontalDivider()
            component.rows.forEach { row ->
                Row {
                    component.columns.forEach { column ->
                        val cell = row[column.key]
                        Cell(if (cell == null || cell is JsonNull) "" else shownValue(cell.content))
                    }
                }
            }
        }

        is UiKv -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            component.items.forEach { item ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(item.key, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    val host = linkHost(item.value)
                    if (host != null) {
                        val uri = LocalUriHandler.current
                        Text(
                            host,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f).clickable { runCatching { uri.openUri(item.value) } },
                        )
                    } else {
                        Text(shownValue(item.value), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        is UnknownComponent -> Text(rafiqStrings.unsupported, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Cell(text: String, bold: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (bold) FontWeight.SemiBold else null,
        modifier = Modifier.widthIn(min = 96.dp, max = 200.dp).padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/** A picture on its way (424): its box pulses until the card is read again with the picture. */
@Composable
private fun LoadingImage(image: UiImage) {
    val label = rafiqStrings.imageLoading
    val pulse by rememberInfiniteTransition(label = "image-loading").animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "image-loading-alpha",
    )
    Box(
        Modifier
            .size((image.width ?: 160).dp, (image.height ?: 120).dp)
            .clip(MaterialTheme.shapes.small)
            .alpha(pulse)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = label }
            .testTag("image-loading"),
    )
}
