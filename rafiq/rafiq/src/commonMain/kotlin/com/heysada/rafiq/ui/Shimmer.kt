package com.heysada.rafiq.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One sweep of the light across a skeleton, in milliseconds. */
private const val SWEEP_MILLIS = 1_200

/** How far the light travels, in pixels: past either edge of any row. */
private const val SWEEP_PIXELS = 1_600f

/** The light's own width, in pixels. */
private const val LIGHT_PIXELS = 400f

/** A light sweeping across, as content loads: the host's surface colours, so dark stays dark. */
internal fun Modifier.shimmer(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val light = MaterialTheme.colorScheme.surfaceContainerHighest
    val at by rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = -LIGHT_PIXELS,
        targetValue = SWEEP_PIXELS,
        animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    background(Brush.linearGradient(listOf(base, light, base), start = Offset(at, 0f), end = Offset(at + LIGHT_PIXELS, 0f)), shape)
}

/** A bar where words will be. */
@Composable
internal fun SkeletonLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    Box(modifier.fillMaxWidth(fraction).height(height).shimmer(RoundedCornerShape(height / 2)))
}

/** Words that shimmer while they are true: "Thinking…" as the run works. */
@Composable
internal fun ShimmerText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val bright = MaterialTheme.colorScheme.onSurface
    val at by rememberInfiniteTransition(label = "words").animateFloat(
        initialValue = -LIGHT_PIXELS,
        targetValue = SWEEP_PIXELS / 2,
        animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Text(
        text,
        modifier = modifier,
        style = style.copy(brush = Brush.linearGradient(listOf(ink, bright, ink), start = Offset(at, 0f), end = Offset(at + LIGHT_PIXELS / 2, 0f))),
    )
}

/** The assistant at work: its step in shimmering words, and nothing else (449). */
@Composable
internal fun ThinkingSkeleton(text: String, modifier: Modifier = Modifier) {
    ShimmerText(text, MaterialTheme.typography.bodyMedium, modifier.fillMaxWidth().testTag("thinking"))
}

/** A list loading: rows of skeleton where its rows will be. */
@Composable
internal fun SkeletonRows(rows: Int = 8, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(20.dp, 12.dp).testTag("skeleton"), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(rows) { i ->
            SkeletonLine(
                if (i % 3 == 0) {
                    0.8f
                } else if (i % 3 == 1) {
                    0.6f
                } else {
                    0.7f
                },
                height = 14.dp,
            )
        }
    }
}

/** A chat loading: bubbles of skeleton on both sides, newest at the bottom. */
@Composable
internal fun SkeletonChat(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp).testTag("skeleton"), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.Bottom)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { Box(Modifier.fillMaxWidth(0.55f).height(40.dp).shimmer(RoundedCornerShape(20.dp))) }
        SkeletonLine(0.9f)
        SkeletonLine(0.75f)
        SkeletonLine(0.5f)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { Box(Modifier.fillMaxWidth(0.4f).height(40.dp).shimmer(RoundedCornerShape(20.dp))) }
        SkeletonLine(0.85f)
        SkeletonLine(0.6f)
    }
}
