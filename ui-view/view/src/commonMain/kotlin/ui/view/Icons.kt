package ui.view

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** The catalog's icons as 24-unit stroked paths, by the names its `icon` component and a button's `icon` take. */
private val PATHS: Map<String, List<String>> = mapOf(
    "check" to listOf("M5 12.5l4.5 4.5L19 7.5"),
    "close" to listOf("M6 6l12 12M18 6L6 18"),
    "chevron_end" to listOf("M9 6l6 6-6 6"),
    "copy" to listOf("M11 9h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M5 15V6a2 2 0 0 1 2-2h9"),
    "edit" to listOf("M4 20h4L19 9l-4-4L4 16v4z", "M13.5 6.5l4 4"),
    "file" to listOf("M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8l-5-5z", "M14 3v5h5"),
    "window" to listOf("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M3 9h18"),
    "stop" to listOf("M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z"),
    "reply" to listOf("M9 14L4 9l5-5", "M4 9h10a6 6 0 0 1 6 6v4"),
    "again" to listOf("M20 11a8 8 0 1 0-2.3 5.7", "M20 4v7h-7"),
    "teach" to listOf("M12 3l9 5-9 5-9-5 9-5z", "M7 11v5c3 2.5 7 2.5 10 0v-5"),
    "expand" to listOf("M14 4h6v6M10 20H4v-6M20 4l-7 7M4 20l7-7"),
    "plus" to listOf("M12 5v14M5 12h14"),
    "send" to listOf("M5 12h14M13 6l6 6-6 6"),
)

/** The icons this renderer draws. */
public val ICON_NAMES: Set<String> = PATHS.keys

private val cache = mutableMapOf<Pair<String, Float>, ImageVector>()

private fun vector(name: String, stroke: Float): ImageVector? {
    val paths = PATHS[name] ?: return null
    return cache.getOrPut(name to stroke) {
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (d in paths) {
            b.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        b.build()
    }
}

/** An icon of the catalog in [tint]; [mirror] turns it for a right-to-left reader (an arrow). */
@Composable
internal fun UiIcon(name: String, tint: Color, size: Dp, modifier: Modifier = Modifier, stroke: Float = 2f, mirror: Boolean = false) {
    val v = vector(name, stroke) ?: return
    val flip = mirror && LocalLayoutDirection.current == LayoutDirection.Rtl
    Image(v, contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier.size(size).let { if (flip) it.scale(-1f, 1f) else it })
}
