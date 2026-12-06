package com.heysada.sanad

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect

// The desktop JVM runs the tests: the images go through Skia, as on iOS, and nothing is picked.

internal actual fun log(message: String) {
    println("[support] $message")
}

public actual fun decodeImage(bytes: ByteArray): ImageBitmap? = skiaDecode(bytes)

public actual fun burn(
    png: ByteArray,
    rects: List<IntRect>,
): ByteArray? = skiaBurn(png, rects)

@Composable
public actual fun rememberImagePicker(onPicked: (PickedImage) -> Unit): () -> Unit = { log("no image picker on the desktop JVM") }
