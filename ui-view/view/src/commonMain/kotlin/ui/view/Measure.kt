package ui.view

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

// Layouts that read the room they are given while they measure, not before (as BoxWithConstraints
// does): a row that stretches its children to its height asks for their sizes first, and a
// subcomposed layout can't say.

/**
 * A label beside its value: the label as wide as [labelWidth] says for the room (CSS's
 * `clamp(min, 34%, max)`), [gap] apart, the value in the rest, and an optional third child at
 * the end at its own width. The children come in that order.
 */
@Composable
internal fun LabelRow(labelWidth: (room: Float) -> Float, gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, c ->
        val room = if (c.hasBoundedWidth) c.maxWidth.toFloat() else 600f * density
        val g = gap.roundToPx()
        val label = (labelWidth(room / density) * density).toInt().coerceAtMost(c.maxWidth)
        val end = measurables.getOrNull(2)?.measure(Constraints())
        val endWidth = end?.let { it.width + g } ?: 0
        val first = measurables[0].measure(Constraints.fixedWidth(label))
        val rest = (room.toInt() - label - g - endWidth).coerceAtLeast(0)
        val second = measurables.getOrNull(1)?.measure(Constraints(maxWidth = rest))
        val height = maxOf(first.height, second?.height ?: 0, end?.height ?: 0)
        layout(room.toInt(), height) {
            first.placeRelative(0, 0)
            second?.placeRelative(label + g, 0)
            end?.placeRelative(room.toInt() - (end.width), 0)
        }
    }
}

/**
 * Tiles in rows: as many to a row as fit at [min] wide with [gap] between (CSS's
 * `repeat(auto-fill, minmax(min, 1fr))`), each as wide as its share, rows [gap] apart.
 */
@Composable
internal fun TileGrid(min: Dp, gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, c ->
        val room = if (c.hasBoundedWidth) c.maxWidth else (min.roundToPx() * 3)
        val g = gap.roundToPx()
        val per = maxOf(1, (room + g) / (min.roundToPx() + g))
        val width = (room - g * (per - 1)) / per
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
        val rows = placeables.chunked(per)
        val heights = rows.map { r -> r.maxOf { it.height } }
        val total = heights.sum() + g * (rows.size - 1).coerceAtLeast(0)
        layout(room, total) {
            var y = 0
            rows.forEachIndexed { i, r ->
                r.forEachIndexed { j, p -> p.placeRelative(j * (width + g), y) }
                y += heights[i] + g
            }
        }
    }
}
