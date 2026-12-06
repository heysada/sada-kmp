package com.heysada.sanad

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

// Where Compose draws with Skia (iOS, the desktop JVM): an image's pixels through Skia's own codecs.

internal fun skiaDecode(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

internal fun skiaBurn(
    png: ByteArray,
    rects: List<IntRect>,
): ByteArray? =
    runCatching {
        val image = Image.makeFromEncoded(png)
        val surface = Surface.makeRasterN32Premul(image.width, image.height)
        val canvas = surface.canvas
        canvas.drawImage(image, 0f, 0f)
        val black = Paint().apply { color = Color.BLACK }
        for (r in rects) canvas.drawRect(Rect.makeLTRB(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()), black)
        surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes
    }.getOrNull()
