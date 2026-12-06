package com.heysada.sanad.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// The few icons the messenger draws, as strokes on a 24-point grid (no icon font, no resources).

private const val GRID = 24f

private fun icon(
    name: String,
    autoMirror: Boolean = false,
    draw: PathBuilder.() -> Unit,
): ImageVector =
    ImageVector
        .Builder(name, GRID.dp, GRID.dp, GRID, GRID, autoMirror = autoMirror)
        .path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
        .build()

// The points of each path are its drawing, not numbers to name.
@Suppress("MagicNumber")
internal object SanadIcons {
    val Close =
        icon("close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    val Back =
        icon("back", autoMirror = true) {
            moveTo(15f, 5f)
            lineTo(8f, 12f)
            lineTo(15f, 19f)
        }
    val Send =
        icon("send", autoMirror = true) {
            moveTo(4f, 12f)
            lineTo(20f, 4f)
            lineTo(14f, 20f)
            lineTo(11f, 13f)
            close()
        }
    val Image =
        icon("image") {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(4f, 16f)
            lineTo(9f, 11f)
            lineTo(14f, 16f)
            moveTo(13f, 14f)
            lineTo(16f, 11f)
            lineTo(20f, 15f)
        }
    val Chat =
        icon("chat", autoMirror = true) {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 16f)
            lineTo(9f, 16f)
            lineTo(4f, 20f)
            close()
        }
    val Home =
        icon("home") {
            moveTo(4f, 11f)
            lineTo(12f, 4f)
            lineTo(20f, 11f)
            moveTo(6f, 10f)
            lineTo(6f, 20f)
            lineTo(18f, 20f)
            lineTo(18f, 10f)
        }
    val Help =
        icon("help") {
            moveTo(9f, 9f)
            curveTo(9f, 5f, 15f, 5f, 15f, 9f)
            curveTo(15f, 12f, 12f, 12f, 12f, 15f)
            moveTo(12f, 19f)
            lineTo(12f, 19.01f)
        }
    val Search =
        icon("search") {
            moveTo(15.5f, 15.5f)
            lineTo(20f, 20f)
            moveTo(17f, 10.5f)
            curveTo(17f, 14.09f, 14.09f, 17f, 10.5f, 17f)
            curveTo(6.91f, 17f, 4f, 14.09f, 4f, 10.5f)
            curveTo(4f, 6.91f, 6.91f, 4f, 10.5f, 4f)
            curveTo(14.09f, 4f, 17f, 6.91f, 17f, 10.5f)
        }
}
