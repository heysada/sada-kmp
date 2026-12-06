package com.heysada.sanad

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.WeakHashMap
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The screenshot: one still image of the host's own window as the user sees it, taken the
// moment Support opens and before the SDK draws anything. `PixelCopy` of the activity's window sees
// only that window: no system prompt, no other apps, no status bar, no dialogs (their own windows).
// The masks are burned into the pixels before anyone sees the preview.

/** PNG is lossless: the quality is ignored, 100 says so. */
private const val PNG_QUALITY = 100

/**
 * Marks a composable that must never leave the device: card numbers, balances, personal details. It
 * is blacked out of the screenshot before the user sees the preview.
 */
public fun Modifier.supportMask(): Modifier = this then SupportMaskElement

private object SupportMaskElement : ModifierNodeElement<SupportMaskNode>() {
    override fun create(): SupportMaskNode = SupportMaskNode()

    override fun update(node: SupportMaskNode): Unit = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "supportMask"
    }

    override fun hashCode(): Int = "supportMask".hashCode()

    override fun equals(other: Any?): Boolean = other === this
}

/** Where each marked composable is, and in which window; forgotten when it leaves the composition. */
private class SupportMaskNode :
    Modifier.Node(),
    GlobalPositionAwareModifierNode,
    CompositionLocalConsumerModifierNode {
    var coordinates: LayoutCoordinates? = null
    var view: View? = null

    override fun onAttach() {
        composeMasks.add(this)
    }

    override fun onDetach() {
        composeMasks.remove(this)
        coordinates = null
        view = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        view = currentValueOf(LocalView)
    }
}

private val composeMasks: MutableSet<SupportMaskNode> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

private val maskedViews: MutableSet<View> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

/** Mark a View that must never leave the device (the Views counterpart of [supportMask]). */
internal fun markMasked(
    view: View,
    masked: Boolean,
) {
    if (masked) maskedViews.add(view) else maskedViews.remove(view)
}

/**
 * What is blacked out, in window pixels: every [supportMask] and [AppSupport.mask], every password
 * field (Views and Compose), and every WebView, SurfaceView and TextureView (they can't be copied
 * reliably, and must never read as a blank bit of real content). Masking too much is safe.
 */
internal fun maskRects(root: View): List<Rect> {
    val rects = mutableListOf<Rect>()
    val location = IntArray(2)

    fun add(r: RectF) {
        outward(r, root)?.let { rects += it }
    }

    fun visit(v: View) {
        if (isMaskedView(v) && v.width > 0 && v.height > 0) {
            v.getLocationInWindow(location)
            add(RectF(location[0].toFloat(), location[1].toFloat(), (location[0] + v.width).toFloat(), (location[1] + v.height).toFloat()))
            return // everything inside is covered already
        }
        composePasswords(v).forEach(::add)
        if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
    }
    visit(root)
    val marked = synchronized(composeMasks) { composeMasks.toList() }
    for (node in marked) {
        val c = node.coordinates?.takeIf { it.isAttached && node.view?.rootView === root } ?: continue
        val b = c.boundsInWindow()
        add(RectF(b.left, b.top, b.right, b.bottom))
    }
    return rects
}

/** [r] in whole pixels, rounded outward (no sliver of a masked edge survives), inside [root]; null when none is left. */
private fun outward(
    r: RectF,
    root: View,
): Rect? {
    val out = Rect(floor(r.left).toInt(), floor(r.top).toInt(), ceil(r.right).toInt(), ceil(r.bottom).toInt())
    return out.takeIf { it.intersect(0, 0, root.width, root.height) && it.width() > 0 && it.height() > 0 }
}

/** A View blacked out whole: one the host marked, a password field, or one that can't be copied reliably. */
private fun isMaskedView(v: View): Boolean =
    v in maskedViews || v is WebView || v is SurfaceView || v is TextureView || (v is TextView && isPassword(v))

private fun isPassword(v: TextView): Boolean {
    val variation = v.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
    return v.transformationMethod is PasswordTransformationMethod ||
        variation == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) ||
        variation == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
        variation == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) ||
        variation == (InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
}

/**
 * Compose password fields (PasswordVisualTransformation, SecureTextField) carry the Password
 * semantics. A composition's semantics are reached through [ViewRootForTest], the one public door to
 * them; best effort, since [supportMask] doesn't depend on it.
 */
@SuppressLint("VisibleForTests")
@Suppress("TooGenericExceptionCaught") // a test door's failure must never stop the screenshot
private fun composePasswords(v: View): List<RectF> =
    try {
        val owner = (v as? ViewRootForTest)?.semanticsOwner ?: return emptyList()
        val origin = IntArray(2).also { v.getLocationInWindow(it) }
        val found = mutableListOf<RectF>()
        fun walk(node: SemanticsNode) {
            if (node.config.getOrNull(SemanticsProperties.Password) != null) {
                // Bounds in the compose view; offset to the window for a view that isn't at 0,0.
                val b = node.boundsInRoot
                found += RectF(b.left + origin[0], b.top + origin[1], b.right + origin[0], b.bottom + origin[1])
                return
            }
            node.children.forEach(::walk)
        }
        walk(owner.unmergedRootSemanticsNode)
        found
    } catch (e: RuntimeException) {
        log("password fields: ${e.javaClass.simpleName}")
        emptyList()
    }

/** The host's window as PNG bytes, masked and scaled. Null when it can't be taken. Main thread. */
internal suspend fun captureWindow(activity: Activity): ByteArray? {
    val window = activity.window ?: return null
    val root = window.peekDecorView() ?: return null
    if (root.width <= 0 || root.height <= 0 || !root.isAttachedToWindow) return null
    val masks = maskRects(root) // now, while the host's layout is the one being copied
    val bitmap = createBitmap(root.width, root.height)
    val copied =
        suspendCancellableCoroutine { cont ->
            try {
                PixelCopy.request(window, bitmap, { result -> cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            } catch (e: IllegalArgumentException) {
                log("screenshot: ${e.message}") // no surface yet
                cont.resume(false)
            }
        }
    if (!copied) {
        bitmap.recycle()
        return null
    }
    val density = activity.resources.displayMetrics.density
    val scale = captureScale(density, root.width / density, root.height / density) / density
    return withContext(Dispatchers.Default) { burnBitmap(bitmap, masks, scale) }
}

/**
 * Draw black boxes into the image, scale it by [scale] and encode it as PNG: the result is exactly
 * what is sent. Consumes [bitmap].
 */
internal fun burnBitmap(
    bitmap: Bitmap,
    rects: List<Rect>,
    scale: Float = 1f,
): ByteArray? {
    val mutable = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true).also { bitmap.recycle() }
    val canvas = Canvas(mutable)
    val black = Paint().apply { color = Color.BLACK }
    for (r in rects) canvas.drawRect(r, black)
    val out =
        if (scale < 1f) {
            Bitmap
                .createScaledBitmap(mutable, max(1, (mutable.width * scale).roundToInt()), max(1, (mutable.height * scale).roundToInt()), true)
                .also { mutable.recycle() }
        } else {
            mutable
        }
    return try {
        ByteArrayOutputStream().use { s ->
            if (out.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, s)) s.toByteArray() else null
        }
    } finally {
        out.recycle()
    }
}
