package com.heysada.sanad

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect

// The screenshot's pixels: what the preview shows is exactly what is sent, so a redaction is burned
// into the bytes (decode, draw black, encode PNG again), never laid over them.

/** The largest side the screenshot is sent at. */
public const val MAX_SIDE: Int = 4096

private const val PNG_HEADER = 24
private val PNG_SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
private const val WIDTH_AT = 16
private const val HEIGHT_AT = 20
private const val U32 = 4
private const val BYTE = 0xff
private const val BITS = 8

/** A PNG's size from its IHDR header (the width and height, big-endian), or null when it isn't a PNG. */
public fun pngSize(b: ByteArray): Pair<Int, Int>? {
    if (b.size < PNG_HEADER || PNG_SIGNATURE.indices.any { b[it] != PNG_SIGNATURE[it] }) return null
    fun u32(at: Int) = (0 until U32).fold(0) { acc, i -> (acc shl BITS) or (b[at + i].toInt() and BYTE) }
    return u32(WIDTH_AT) to u32(HEIGHT_AT)
}

/** Physical pixels per point in the image: the screen's density, at most 2, and small enough for [MAX_SIDE]. */
public fun captureScale(
    density: Float,
    widthDp: Float,
    heightDp: Float,
): Float = minOf(density.coerceIn(1f, 2f), MAX_SIDE / maxOf(widthDp, heightDp, 1f))

/** Encoded image bytes (PNG, JPEG) as a bitmap to draw, or null. */
public expect fun decodeImage(bytes: ByteArray): ImageBitmap?

/** [png] with black boxes burned into [rects] (image pixels), encoded as PNG again; null when it can't be read. */
public expect fun burn(
    png: ByteArray,
    rects: List<IntRect>,
): ByteArray?

/** An image the user picked to send: its bytes, a file name and `image/png` or `image/jpeg`. */
public class PickedImage(
    public val bytes: ByteArray,
    public val name: String,
    public val contentType: String,
)

/** The platform's photo picker (no permission needed); the returned function opens it. */
@Composable
public expect fun rememberImagePicker(onPicked: (PickedImage) -> Unit): () -> Unit
