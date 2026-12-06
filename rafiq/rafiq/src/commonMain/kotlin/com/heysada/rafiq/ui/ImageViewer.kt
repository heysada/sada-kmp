package com.heysada.rafiq.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** An image a viewer shows: its link, as the app opens it, and its words for a screen reader. */
public data class ViewerImage(val url: String, val alt: String? = null)

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val SCRIM = 0.92f
private const val BUTTON_SCRIM = 0.45f

/**
 * An image with a small expand button in its top end corner that opens it full size ([ImageViewer]).
 * [images] and [index]: a gallery's images, paged in the viewer from this one. The button sits
 * over the image, so a tap on the image itself still does what the host gave it (a pick).
 */
@Composable
internal fun ViewableImage(
    url: String,
    alt: String?,
    modifier: Modifier = Modifier,
    /** The image's own size: the button keeps to its corner. */
    imageModifier: Modifier = Modifier.fillMaxSize(),
    contentScale: ContentScale = ContentScale.Fit,
    images: List<ViewerImage> = listOf(ViewerImage(url, alt)),
    index: Int = 0,
    tag: String = "image",
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        AsyncImage(url, alt, imageModifier, contentScale = contentScale)
        ExpandButton(onClick = { open = true }, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).testTag("$tag-expand"))
    }
    if (open) ImageViewer(images, index, onClose = { open = false })
}

@Composable
private fun ExpandButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = BUTTON_SCRIM), contentColor = Color.White),
        modifier = modifier.size(28.dp),
    ) { Icon(RafiqIcons.Expand, rafiqStrings.openImage, Modifier.size(14.dp)) }
}

/**
 * Images full size over everything: pinch or double tap to zoom, drag to look around once zoomed,
 * swipe or the arrows for the next. The close button, the back gesture and a tap outside close it.
 */
@Composable
public fun ImageViewer(images: List<ViewerImage>, index: Int = 0, onClose: () -> Unit) {
    if (images.isEmpty()) return
    val strings = rafiqStrings
    val pager = rememberPagerState(initialPage = index.coerceIn(0, images.lastIndex)) { images.size }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM)).testTag("image-viewer")) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> ZoomableImage(images[page], onClose) }
            ViewerButton(RafiqIcons.Close, strings.closeImage, onClose, Modifier.align(Alignment.TopEnd).testTag("image-viewer-close"))
            if (images.size > 1) {
                if (pager.currentPage > 0) {
                    ViewerButton(RafiqIcons.Previous, strings.previousImage, {
                        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                    }, Modifier.align(Alignment.CenterStart).testTag("image-viewer-previous"))
                }
                if (pager.currentPage < images.lastIndex) {
                    ViewerButton(RafiqIcons.Next, strings.nextImage, {
                        scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    }, Modifier.align(Alignment.CenterEnd).testTag("image-viewer-next"))
                }
                Text(
                    "${pager.currentPage + 1} / ${images.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ViewerButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = BUTTON_SCRIM), contentColor = Color.White),
        modifier = modifier.padding(12.dp).size(44.dp),
    ) { Icon(icon, label, Modifier.size(22.dp)) }
}

/** One image of the viewer: zoomed by a pinch or a double tap; a pan moves it only once zoomed, so a swipe pages. */
@Composable
private fun ZoomableImage(image: ViewerImage, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { _, zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        offset = if (scale > 1f) offset + pan * scale else Offset.Zero
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else DOUBLE_TAP_ZOOM
                        offset = Offset.Zero
                    },
                    onTap = { if (scale == 1f) onClose() },
                )
            }
            .transformable(state, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            image.url,
            image.alt,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}
