package com.heysada.rafiq.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private const val GRID = 24f
private const val STROKE = 2f

/** A 24-unit line icon, drawn in the content colour (an Icon tints it). */
private fun lineIcon(name: String, autoMirror: Boolean = false, draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, GRID, GRID, autoMirror = autoMirror).path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = STROKE,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = draw,
    ).build()

/** The SDK's few icons: line drawings, so the SDK needs no icon library. */
internal object RafiqIcons {
    /** Two lines, the chats list (a menu). */
    val Chats: ImageVector = lineIcon("chats", autoMirror = true) {
        moveTo(4f, 8f)
        lineTo(20f, 8f)
        moveTo(4f, 16f)
        lineTo(14f, 16f)
    }

    /** A pencil over a square: a new chat. */
    val NewChat: ImageVector = lineIcon("new-chat") {
        moveTo(12f, 4f)
        lineTo(6f, 4f)
        curveTo(4.9f, 4f, 4f, 4.9f, 4f, 6f)
        lineTo(4f, 18f)
        curveTo(4f, 19.1f, 4.9f, 20f, 6f, 20f)
        lineTo(18f, 20f)
        curveTo(19.1f, 20f, 20f, 19.1f, 20f, 18f)
        lineTo(20f, 12f)
        moveTo(18.4f, 3.6f)
        curveTo(19.2f, 2.8f, 20.4f, 2.8f, 21.2f, 3.6f)
        curveTo(22f, 4.4f, 22f, 5.6f, 21.2f, 6.4f)
        lineTo(12f, 15.6f)
        lineTo(8f, 16.5f)
        lineTo(8.9f, 12.5f)
        close()
    }

    /** An arrow pointing up: send. */
    val Send: ImageVector = lineIcon("send") {
        moveTo(12f, 19f)
        lineTo(12f, 5f)
        moveTo(6f, 11f)
        lineTo(12f, 5f)
        lineTo(18f, 11f)
    }

    /** A plus: attach. */
    val Mic: ImageVector = lineIcon("mic") {
        moveTo(12f, 4f)
        arcTo(3f, 3f, 0f, false, true, 15f, 7f)
        verticalLineTo(12f)
        arcTo(3f, 3f, 0f, false, true, 9f, 12f)
        verticalLineTo(7f)
        arcTo(3f, 3f, 0f, false, true, 12f, 4f)
        close()
        moveTo(6f, 11.5f)
        arcTo(6f, 6f, 0f, false, false, 18f, 11.5f)
        moveTo(12f, 17.5f)
        verticalLineTo(21f)
    }

    val Plus: ImageVector = lineIcon("plus") {
        moveTo(12f, 5f)
        lineTo(12f, 19f)
        moveTo(5f, 12f)
        lineTo(19f, 12f)
    }

    /** A cross: close, take away. */
    val Close: ImageVector = lineIcon("close") {
        moveTo(6f, 6f)
        lineTo(18f, 18f)
        moveTo(18f, 6f)
        lineTo(6f, 18f)
    }

    /** An arrow to the start: back. */
    val Back: ImageVector = lineIcon("back", autoMirror = true) {
        moveTo(19f, 12f)
        lineTo(5f, 12f)
        moveTo(11f, 6f)
        lineTo(5f, 12f)
        lineTo(11f, 18f)
    }

    /** A circling arrow: ask again. */
    val Regenerate: ImageVector = lineIcon("regenerate") {
        moveTo(20f, 12f)
        curveTo(20f, 16.4f, 16.4f, 20f, 12f, 20f)
        curveTo(7.6f, 20f, 4f, 16.4f, 4f, 12f)
        curveTo(4f, 7.6f, 7.6f, 4f, 12f, 4f)
        curveTo(14.6f, 4f, 16.9f, 5.2f, 18.3f, 7.2f)
        moveTo(19f, 3f)
        lineTo(19f, 8f)
        lineTo(14f, 8f)
    }

    /** Two sheets, one over the other: copy. */
    val Copy: ImageVector = lineIcon("copy") {
        moveTo(11f, 9f)
        horizontalLineToRelative(7f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
        verticalLineToRelative(7f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        horizontalLineToRelative(-7f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        verticalLineToRelative(-7f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
        close()
        moveTo(5f, 15f)
        verticalLineTo(6f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
        horizontalLineToRelative(9f)
    }

    /** A thumb up: a good answer. */
    val ThumbUp: ImageVector = lineIcon("thumb-up") {
        moveTo(7f, 10f)
        verticalLineTo(21f)
        horizontalLineTo(4f)
        verticalLineTo(10f)
        close()
        moveTo(7f, 10f)
        lineTo(11f, 3f)
        arcToRelative(2f, 2f, 0f, false, true, 3f, 2f)
        lineTo(13f, 10f)
        horizontalLineToRelative(6f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2.3f)
        lineTo(19.6f, 19.3f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 1.7f)
        horizontalLineTo(7f)
    }

    /** A thumb down: a bad answer. */
    val ThumbDown: ImageVector = lineIcon("thumb-down") {
        moveTo(17f, 14f)
        verticalLineTo(3f)
        horizontalLineTo(20f)
        verticalLineTo(14f)
        close()
        moveTo(17f, 14f)
        lineTo(13f, 21f)
        arcToRelative(2f, 2f, 0f, false, true, -3f, -2f)
        lineTo(11f, 14f)
        horizontalLineTo(5f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2.3f)
        lineTo(4.4f, 4.7f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -1.7f)
        horizontalLineTo(17f)
    }

    /** Three dots: more. */
    val More: ImageVector = lineIcon("more") {
        moveTo(5f, 12f)
        lineTo(5.01f, 12f)
        moveTo(12f, 12f)
        lineTo(12.01f, 12f)
        moveTo(19f, 12f)
        lineTo(19.01f, 12f)
    }

    /** Two arrows to the corners: open full size. */
    val Expand: ImageVector = lineIcon("expand") {
        moveTo(14f, 4f)
        lineTo(20f, 4f)
        lineTo(20f, 10f)
        moveTo(20f, 4f)
        lineTo(14f, 10f)
        moveTo(10f, 20f)
        lineTo(4f, 20f)
        lineTo(4f, 14f)
        moveTo(4f, 20f)
        lineTo(10f, 14f)
    }

    /** A chevron to the start: the one before. */
    val Previous: ImageVector = lineIcon("previous", autoMirror = true) {
        moveTo(15f, 5f)
        lineTo(8f, 12f)
        lineTo(15f, 19f)
    }

    /** A chevron to the end: the one after. */
    val Next: ImageVector = lineIcon("next", autoMirror = true) {
        moveTo(9f, 5f)
        lineTo(16f, 12f)
        lineTo(9f, 19f)
    }

    /** A chevron down: open. */
    val ChevronDown: ImageVector = lineIcon("chevron-down") {
        moveTo(6f, 9f)
        lineTo(12f, 15f)
        lineTo(18f, 9f)
    }
}
