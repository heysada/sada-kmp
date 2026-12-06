package com.heysada.sanad

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntRect

private const val TAG = "support"

internal actual fun log(message: String) {
    try {
        Log.i(TAG, message)
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
    ) {
        println("[$TAG] $message") // plain JVM tests: android.util.Log is a stub there
    }
}

public actual fun decodeImage(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

public actual fun burn(
    png: ByteArray,
    rects: List<IntRect>,
): ByteArray? {
    val decoded: Bitmap = BitmapFactory.decodeByteArray(png, 0, png.size, BitmapFactory.Options().apply { inMutable = true }) ?: return null
    return burnBitmap(decoded, rects.map { Rect(it.left, it.top, it.right, it.bottom) })
}

/** The photo picker (Android's, with no permission), reading the chosen image into memory. */
@Composable
public actual fun rememberImagePicker(onPicked: (PickedImage) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val resolver = context.contentResolver
            val type = resolver.getType(uri)?.takeIf { it == "image/png" || it == "image/jpeg" }
            val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (type == null || bytes == null) {
                log("picked image: not a PNG or a JPEG")
                return@rememberLauncherForActivityResult
            }
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "png"
            onPicked(PickedImage(bytes, "image.$ext", type))
        }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}
