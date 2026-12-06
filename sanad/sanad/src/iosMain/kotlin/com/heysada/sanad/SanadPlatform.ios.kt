package com.heysada.sanad

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSItemProvider
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

// Standard output reaches Xcode's console and the device log. Not NSLog: its format is a C
// variadic, and a Kotlin String passed through one crashes Kotlin/Native.
internal actual fun log(message: String) {
    println("[support] $message")
}

public actual fun decodeImage(bytes: ByteArray): ImageBitmap? = skiaDecode(bytes)

public actual fun burn(
    png: ByteArray,
    rects: List<IntRect>,
): ByteArray? = skiaBurn(png, rects)

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isEmpty()) return out
    out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

/** The app's key window: the one the user sees. */
internal fun keyWindow(): UIWindow? {
    // Read as nullable: with no running app (a unit test's host-less bundle) UIKit answers nil here,
    // though the binding's type says it can't.
    val scenes: Set<*>? = UIApplication.sharedApplication.connectedScenes
    return scenes
        ?.filterIsInstance<UIWindowScene>()
        ?.flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
        ?.firstOrNull { it.isKeyWindow() }
}

internal fun topController(): UIViewController? {
    var top = keyWindow()?.rootViewController
    while (top?.presentedViewController != null) top = top.presentedViewController
    return top
}

private const val JPEG_QUALITY = 0.9

// Any image the picker hands over (a HEIC photo too): it is re-encoded as JPEG.
private const val IMAGE_TYPE = "public.image"

/** The picker's answer: the first image, re-encoded as JPEG (a HEIC photo can't be sent as it is). */
private class PickerDelegate(
    private val onPicked: (PickedImage) -> Unit,
) : NSObject(),
    PHPickerViewControllerDelegateProtocol {
    override fun picker(
        picker: PHPickerViewController,
        didFinishPicking: List<*>,
    ) {
        picker.dismissViewControllerAnimated(true, null)
        val provider: NSItemProvider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return
        provider.loadDataRepresentationForTypeIdentifier(IMAGE_TYPE) { data, _ ->
            val image = data?.let { UIImage(data = it) } ?: return@loadDataRepresentationForTypeIdentifier
            val jpeg = UIImageJPEGRepresentation(image, JPEG_QUALITY) ?: return@loadDataRepresentationForTypeIdentifier
            val picked = PickedImage(jpeg.toByteArray(), "image.jpg", "image/jpeg")
            dispatch_async(dispatch_get_main_queue()) { onPicked(picked) }
        }
    }
}

/** The system photo picker (PHPicker: no permission, the app sees only what is chosen). */
@Composable
public actual fun rememberImagePicker(onPicked: (PickedImage) -> Unit): () -> Unit {
    val delegate = remember { PickerDelegate(onPicked) }
    return {
        val config = PHPickerConfiguration().apply { setFilter(PHPickerFilter.imagesFilter) }
        val picker = PHPickerViewController(configuration = config).apply { setDelegate(delegate) }
        topController()?.presentViewController(picker, animated = true, completion = null)
    }
}
