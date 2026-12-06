package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.chat.canAnswer
import com.heysada.rafiq.model.AudioPart
import com.heysada.rafiq.model.FilePart
import com.heysada.rafiq.model.ImagePart
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.UiPart
import com.heysada.rafiq.model.UiResourcePart
import com.heysada.rafiq.model.UnknownPart
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** What a part needs from its chat: the run (to know whether it may be answered), the viewer, and how to answer. */
public data class PartContext(
    val messageId: String,
    val run: Run?,
    val viewer: String?,
    /** A file link as one the app can open. */
    val resolve: (String) -> String = { it },
    /** Sends `{message_id, part_id, value}`. */
    val answer: (partId: String, value: JsonElement) -> Unit = { _, _ -> },
    /** The message's views whose buttons still answer (`actionable`). */
    val actionable: List<String> = emptyList(),
    /**
     * Sends an answer and says when it is settled: true once the chat took it, false when it
     * didn't go (a part drawn from its view then answers again).
     */
    val answering: (partId: String, value: JsonElement, settled: (Boolean) -> Unit) -> Unit = { id, value, settled ->
        answer(id, value)
        settled(true)
    },
    /** A part drawn from a design version: the chat asks for the bundle again when it isn't the one held. */
    val seen: (String?) -> Unit = {},
)

private const val KB = 1024.0
private const val TENTHS = 10.0

/** [value] with one decimal. */
private fun tenths(value: Double): String = ((value * TENTHS).toLong() / TENTHS).toString()

private fun size(bytes: Long): String = when {
    bytes < KB -> "$bytes B"
    bytes < KB * KB -> "${tenths(bytes / KB)} KB"
    else -> "${tenths(bytes / KB / KB)} MB"
}

/**
 * One part of a message: its view, drawn by the design's renderer, for every kind a slot holds;
 * a picture, a file, a voice note and an app's own `ui` components drawn here. A kind a slot holds
 * that came without its view says so, never drawn another way.
 */
@Composable
public fun PartView(part: Part, context: PartContext, modifier: Modifier = Modifier) {
    val strings = rafiqStrings
    val answerable = canAnswer(context.run, context.messageId, part, context.viewer, context.actionable)
    val answer: (JsonElement) -> Unit = { context.answer(part.id, it) }
    val view = part.view
    if (view != null) {
        Column(modifier.testTag("part-${part.id}")) { ViewPart(part, view, context, answerable) }
        return
    }
    Column(modifier.testTag("part-${part.id}")) {
        when (part) {
            is ImagePart -> ViewableImage(
                url = context.resolve(part.url),
                alt = part.alt,
                imageModifier = Modifier.widthIn(max = 280.dp).height(180.dp),
                tag = "image-${part.id}",
            )

            is FilePart -> FileRow(part.name, "${part.mime} · ${size(part.size)}", context.resolve(part.url))

            is AudioPart -> AudioView(part, context)

            is UiPart -> Components(part.components, context.resolve, if (answerable) { action -> answer(JsonPrimitive(action)) } else null)

            is UiResourcePart -> Placeholder(strings.externalView)

            is UnknownPart -> Placeholder(strings.unsupported)

            else -> Placeholder(strings.unfit)
        }
    }
}

@Composable
private fun Placeholder(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun FileRow(name: String, detail: String, url: String) {
    val uri = LocalUriHandler.current
    OutlinedCard(Modifier.widthIn(max = 320.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text(rafiqStrings.openFile) }
        }
    }
}

/** A voice note: its transcript, and Play, which hands the link to the platform (the SDK has no player of its own). */
@Composable
private fun AudioView(part: AudioPart, context: PartContext) {
    val strings = rafiqStrings
    val uri = LocalUriHandler.current
    OutlinedCard(Modifier.widthIn(max = 320.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runCatching { uri.openUri(context.resolve(part.url)) } }) { Text("▶ " + strings.play) }
                part.durationMs?.let { Text("${it / 60_000}:${((it / 1000) % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.bodySmall) }
            }
            val transcript = part.transcript
            if (transcript.isNullOrBlank()) {
                Text(strings.noTranscript, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(strings.transcript, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(transcript, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
