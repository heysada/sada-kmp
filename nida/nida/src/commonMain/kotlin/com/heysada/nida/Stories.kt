package com.heysada.nida

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import ui.view.Bundle
import ui.view.Mode
import ui.view.Tokens
import ui.view.VideoPlayer
import ui.view.format
import ui.view.region
import kotlin.math.abs
import kotlin.math.sign

// A stories placement as a row of rings (the design's `stories_row` region), and the viewer a ring
// opens over the app: each story its designed view, one after the other in the row's order. A
// story counts once it opens in the viewer (an impression), never when its ring draws.

/** The SDK's own words for a ring, by language. */
private val WORDS: Map<String, Map<String, String>> =
    mapOf(
        "en" to mapOf("new" to "{label}, new story", "seen" to "{label}, seen"),
        "ar" to mapOf("new" to "{label}، قصة جديدة", "seen" to "{label}، تمت مشاهدتها"),
    )

internal fun ringWords(
    label: String,
    seen: Boolean,
    language: String,
): String {
    val words = WORDS[language.substringBefore('-')] ?: WORDS.getValue("en")
    return format(words.getValue(if (seen) "seen" else "new"), mapOf("label" to label))
}

/** How the design dresses the row (ADR 035's `stories_row` region), each with its seed default. */
private data class RingLook(
    val unseenStart: Color,
    val unseenEnd: Color,
    val seen: Color,
    val label: Color,
    val width: Float,
    val stroke: Float,
    val gap: Float,
    val fontSize: Float,
)

private fun ringLook(
    bundle: Bundle?,
    mode: Mode,
): RingLook {
    val tokens = bundle?.let { Tokens.of(it, mode) }
    val region = bundle?.region("stories_row", mode)
    fun token(path: String, fallback: Long) = tokens?.colorAt(path) ?: Color(fallback)
    return RingLook(
        unseenStart = region?.color("border_color") ?: token("color.primary", PRIMARY),
        unseenEnd = region?.color("outline_color") ?: token("color.warning", WARNING),
        seen = region?.color("background") ?: token("color.border", BORDER),
        label = region?.color("foreground") ?: token("color.text", TEXT),
        width = region?.length("width") ?: RING_DP,
        stroke = region?.length("border_width") ?: STROKE_DP,
        gap = region?.length("gap") ?: GAP_DP,
        fontSize = region?.length("font_size") ?: FONT_SP,
    )
}

/**
 * A stories placement as a row of rings, as the app's design draws it: the stories not yet watched
 * first (a gradient ring), then the watched ones (a grey ring), each in the server's order. A tap
 * opens the viewer over the app ([NidaScope]) on that story. Nothing when the placement has none.
 * The placement's `max_shown` (panel → Placements) is how many rings it can hold.
 */
@Composable
public fun StoriesRow(
    placement: String,
    modifier: Modifier = Modifier,
    mode: Mode = Mode.Light,
) {
    val engine = Nida.engine
    val lists by engine.readyLists.collectAsState()
    val seen by engine.seenStories.collectAsState()
    val dismissed by engine.dismissed.collectAsState()
    val stories = storyOrder(lists[placement].orEmpty().filter { it.id !in dismissed }, seen)
    if (stories.isEmpty()) return
    val bundle = engine.design?.state?.collectAsState()?.value?.bundle
    LaunchedEffect(engine.design) { engine.design?.open() }
    val look = ringLook(bundle, mode)
    val language = stories.first().language
    val rtl = stories.first().rtl || language == "ar"
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        LazyRow(
            modifier.fillMaxWidth().testTag("nida:stories:$placement"),
            contentPadding = PaddingValues(horizontal = look.gap.dp, vertical = (look.gap / 2).dp),
            horizontalArrangement = Arrangement.spacedBy(look.gap.dp),
        ) {
            itemsIndexed(stories, key = { _, m -> m.id }) { i, m ->
                Ring(m, m.id in seen, look, language) { engine.openStories(stories, i) }
            }
        }
    }
}

/** One story's ring: its picture in a gradient (unseen) or grey (seen) ring, its label under it. */
@Composable
private fun Ring(
    m: NidaMessage,
    seen: Boolean,
    look: RingLook,
    language: String,
    open: () -> Unit,
) {
    val label = m.ringLabel
    val said = ringWords(label, seen, language)
    val brush =
        if (seen) null else listOf(look.unseenStart, look.unseenEnd)
    Column(
        Modifier
            .width(look.width.dp)
            .testTag("nida:ring:${m.id}")
            .clickable(onClick = open)
            .clearAndSetSemantics {
                contentDescription = said
                role = Role.Button
                onClick {
                    open()
                    true
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(look.width.dp).drawBehind {
                val px = look.stroke.dp.toPx()
                // Unseen: the design's two colours at 45° (bottom left to top right); seen: grey.
                val paint = brush?.let { Brush.linearGradient(it, start = Offset(0f, size.height), end = Offset(size.width, 0f)) } ?: SolidColor(look.seen)
                drawCircle(paint, radius = size.minDimension / 2 - px / 2, style = Stroke(px))
            },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding((look.stroke + INSET_DP).dp)
                    .clip(CircleShape)
                    .background(look.seen),
            ) {
                m.ringPicture?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        if (label.isNotEmpty()) {
            Text(
                label,
                color = look.label,
                fontSize = look.fontSize.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** One story's ring, opening only it. */
@Deprecated("A stories placement is a row: StoriesRow(placement).", ReplaceWith("StoriesRow(message.placement, modifier)"))
@Composable
public fun StoriesRing(
    message: NidaMessage,
    modifier: Modifier = Modifier,
    mode: Mode = Mode.Light,
) {
    val engine = Nida.engine
    val seen by engine.seenStories.collectAsState()
    val bundle = engine.design?.state?.collectAsState()?.value?.bundle
    Box(modifier) {
        Ring(message, message.id in seen, ringLook(bundle, mode), message.language) { engine.openStories(listOf(message)) }
    }
}

/** Whether the person asked for less motion: the stories viewer then cross-fades from story to
 * story instead of turning a cube. The host provides it from the platform's setting. */
public val LocalNidaReducedMotion: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** What a sideways drag of the stories viewer does when it is let go. */
internal enum class Release { Next, Previous, SpringBack, Close }

/**
 * The end of a sideways drag of [dx] px at [velocity] px/ms across a stage [width] px wide: past a
 * third of the width, or a fling faster than [FLING_DP_PER_MS] the same way past [NUDGE_DP], it turns to the next
 * story (towards the reading start: the left, the right in Arabic) or the previous one; past the
 * last it closes, before the first it springs back, as does anything shorter.
 */
internal fun storyRelease(
    dx: Float,
    velocity: Float,
    width: Float,
    density: Float,
    rtl: Boolean,
    first: Boolean,
    last: Boolean,
): Release {
    // As the web's dragTurn: a fling is fast, the same way, and more than a nudge.
    val fling = abs(velocity) > FLING_DP_PER_MS * density && abs(dx) > NUDGE_DP * density && (velocity > 0) == (dx > 0)
    if (abs(dx) <= width * TURN_AT && !fling) return Release.SpringBack
    val forward = if (rtl) dx > 0 else dx < 0
    return when {
        forward && last -> Release.Close
        forward -> Release.Next
        first -> Release.SpringBack
        else -> Release.Previous
    }
}

/** A drag down of [dy] px closes the viewer past [CLOSE_DOWN_DP]. */
internal fun closesDown(
    dy: Float,
    density: Float,
): Boolean = dy > CLOSE_DOWN_DP * density

/** A drag towards nothing (before the first story) moves a fraction of the finger's way. */
internal fun rubberBand(dx: Float): Float = dx * RUBBER

/** The stage: 9:16, as large as fits; [wide] centres it at the height less [WIDE_MARGIN_DP] with
 * chevrons beside it, else it fills the width (letterboxed above and below). */
internal data class Stage(
    val width: Dp,
    val height: Dp,
    val wide: Boolean,
)

internal fun stageOf(
    width: Dp,
    height: Dp,
): Stage {
    val wide = width >= WIDE_DP.dp && width > height * RATIO + (CHEVRON_DP * 2).dp
    if (wide) {
        val h = height - WIDE_MARGIN_DP.dp
        return Stage(h * RATIO, h, true)
    }
    val h = width / RATIO
    return if (h <= height) Stage(width, h, false) else Stage(height * RATIO, height, false)
}

/** One face of the cube at [position] (0 in front, -1 turned out to the left, 1 to the right): it
 * slides with the finger and turns about its edge shared with the face beside it. */
private fun Modifier.cubeFace(position: () -> Float): Modifier =
    graphicsLayer {
        val p = position()
        translationX = p * size.width
        rotationY = QUARTER * p
        transformOrigin = TransformOrigin(if (p < 0f) 1f else 0f, HALF)
        cameraDistance = CAMERA * density
    }

/**
 * The stories over the app, from the one a ring opened, in the row's order, on a 9:16 stage. A
 * story's pager owns its taps and holds (`taps: story`); past its last page it goes to the next
 * story (after the last, the viewer closes), back before its first page to the previous one's
 * first page. A sideways drag turns a cube with the finger ([storyRelease] decides on release;
 * mirrored in Arabic), a drag down shrinks the story and closes past [CLOSE_DOWN_DP]; on a wide
 * window chevrons and the arrow keys move too, and Escape closes. With [LocalNidaReducedMotion]
 * stories cross-fade. The story's close and a page's link (a click the host opens) close it.
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun StoriesViewer(
    open: OpenStories,
    mode: Mode,
    videoPlayer: VideoPlayer?,
    close: () -> Unit,
) {
    val engine = Nida.engine
    val stories = open.stories
    var at by remember(open) { mutableIntStateOf(open.start) }
    var dragX by remember(open) { mutableFloatStateOf(0f) }
    var dragY by remember(open) { mutableFloatStateOf(0f) }
    var turning by remember(open) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reduced = LocalNidaReducedMotion.current
    val rtl = stories[at].rtl
    val language = stories[at].language
    val focus = remember { FocusRequester() }
    LaunchedEffect(open, at) {
        if (stories[at].pageCount <= 1) engine.markStorySeen(stories[at].id)
    }
    LaunchedEffect(open) { runCatching { focus.requestFocus() } }
    // The drags are the whole screen's (a phone's stage is its width); what they drive is the stage's.
    val drive = remember(open) { Drive() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .testTag("nida:stories")
            .pointerInput(open, rtl) {
                storyDrags(
                    onX = { dx ->
                        val back = if (rtl) dx < 0 else dx > 0
                        dragX = if (back && at == 0) rubberBand(dx) else dx
                    },
                    onY = { dy -> dragY = dy.coerceAtLeast(0f) },
                    onEnd = { horizontal, velocity ->
                        if (horizontal) {
                            when (storyRelease(dragX, velocity, drive.width, density, rtl, at == 0, at == stories.lastIndex)) {
                                Release.Next -> drive.move(1)
                                Release.Previous -> drive.move(-1)
                                Release.Close -> close()
                                Release.SpringBack -> drive.springBack()
                            }
                        } else if (closesDown(dragY, density)) {
                            close()
                        } else {
                            drive.springBack()
                        }
                    },
                    busy = { turning },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val stage = stageOf(maxWidth, maxHeight)
        val px = LocalDensity.current.density
        val width = stage.width.value * px
        // Turns to the story [by] away (1 next, -1 previous), the cube following through unless
        // motion is reduced; past the last it closes.
        val move: (Int) -> Unit = { by ->
            if (!turning) {
                val to = at + by
                if (by > 0) scope.launch { engine.markStorySeen(stories[at].id) }
                when {
                    to >= stories.size -> close()

                    to < 0 -> Unit

                    reduced -> at = to

                    else -> {
                        turning = true
                        val forward = by > 0
                        val toward = if (forward == !rtl) -width else width
                        scope.launch {
                            animate(dragX, toward, animationSpec = tween(TURN_MS, easing = LinearOutSlowInEasing)) { v, _ -> dragX = v }
                            at = to
                            dragX = 0f
                            turning = false
                        }
                    }
                }
            }
        }
        val springBack: () -> Unit = {
            scope.launch {
                launch { animate(dragX, 0f, animationSpec = tween(TURN_MS, easing = LinearOutSlowInEasing)) { v, _ -> dragX = v } }
                launch { animate(dragY, 0f, animationSpec = tween(TURN_MS, easing = LinearOutSlowInEasing)) { v, _ -> dragY = v } }
            }
        }
        drive.width = width
        drive.move = move
        drive.springBack = springBack
        val downAt = { (dragY / (CLOSE_RANGE_DP * px)).coerceIn(0f, 1f) }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - downAt() }.background(Color.Black))
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (stage.wide) Chevron(back = true, language = language, shown = at > 0) { move(-1) }
                Box(
                    Modifier
                        .size(stage.width, stage.height)
                        .graphicsLayer {
                            translationY = dragY
                            val s = 1f - (1f - SHRUNK) * downAt()
                            scaleX = s
                            scaleY = s
                        }.focusRequester(focus)
                        .focusable()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionRight -> move(if (rtl) -1 else 1)
                                Key.DirectionLeft -> move(if (rtl) 1 else -1)
                                Key.Escape -> close()
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        }.clipToBounds(),
                ) {
                    if (reduced) {
                        Crossfade(targetState = at, animationSpec = tween(FADE_MS), label = "story") { i ->
                            Face(stories[i], StoryRun.of(stories, i), true, mode, videoPlayer, Modifier, move, close)
                        }
                    } else {
                        val side by remember(open) { derivedStateOf { sign(dragX) } }
                        // The neighbour on the other face shows only while the cube turns.
                        val beside = when {
                            side < 0f -> if (rtl) at - 1 else at + 1
                            side > 0f -> if (rtl) at + 1 else at - 1
                            else -> -1
                        }
                        if (beside in stories.indices) {
                            key(stories[beside].id) {
                                val pos = { dragX / width + if (side < 0f) 1f else -1f }
                                Face(stories[beside], StoryRun.of(stories, beside), false, mode, videoPlayer, Modifier.cubeFace(pos), move, close)
                            }
                        }
                        val still by remember(open) { derivedStateOf { dragX == 0f } }
                        key(stories[at].id) {
                            Face(stories[at], StoryRun.of(stories, at), !turning && still, mode, videoPlayer, Modifier.cubeFace { dragX / width }, move, close)
                        }
                    }
                }
                if (stage.wide) Chevron(back = false, language = language, shown = true) { move(1) }
            }
        }
    }
}

/** What the viewer's drags drive, as the stage last drew it. */
private class Drive {
    var width: Float = 1f
    var move: (Int) -> Unit = {}
    var springBack: () -> Unit = {}
}

/** One story on the stage; [active]: the one in front (it counts and plays; a face turning away
 * or coming in is still). */
@Composable
private fun Face(
    m: NidaMessage,
    run: StoryRun,
    active: Boolean,
    mode: Mode,
    videoPlayer: VideoPlayer?,
    modifier: Modifier,
    move: (Int) -> Unit,
    close: () -> Unit,
) {
    val engine = Nida.engine
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Designed(
            m,
            Modifier.fillMaxWidth(),
            mode = mode,
            videoPlayer = videoPlayer,
            reportDismiss = false,
            active = active,
            run = run,
            onEvent = { e ->
                val page = (e.value as? JsonPrimitive)?.intOrNull
                if (e.event == "page" && page == m.pageCount - 1) scope.launch { engine.markStorySeen(m.id) }
                if (e.event == "back") move(-1)
            },
        ) { closed -> if (closed == Closed.Ran) move(1) else close() }
    }
}

/** A wide window's ‹ or › beside the stage (mirrored in Arabic). */
@Composable
private fun Chevron(
    back: Boolean,
    language: String,
    shown: Boolean,
    go: () -> Unit,
) {
    val words = CHEVRON_WORDS[language.substringBefore('-')] ?: CHEVRON_WORDS.getValue("en")
    val said = words[if (back) 0 else 1]
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.padding(horizontal = CHEVRON_GAP_DP.dp).size(CHEVRON_DP.dp), contentAlignment = Alignment.Center) {
        if (shown) {
            Box(
                Modifier
                    .size(CHEVRON_DP.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = CHEVRON_GROUND))
                    .testTag(if (back) "nida:stories:previous" else "nida:stories:next")
                    .clickable(onClickLabel = said, role = Role.Button, onClick = go)
                    .semantics { contentDescription = said },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (back == !rtl) "‹" else "›", color = Color.White, fontSize = CHEVRON_SP.sp)
            }
        }
    }
}

private val CHEVRON_WORDS =
    mapOf(
        "en" to listOf("Previous story", "Next story"),
        "ar" to listOf("القصة السابقة", "القصة التالية"),
    )

/**
 * The viewer's drags, after the touch slop and locked to the axis they started on: sideways
 * [onX] (the total), down [onY]; let go, [onEnd] with whether it was sideways and its speed
 * (px/ms). A press that never moved is the pager's (a tap or a hold).
 */
private suspend fun PointerInputScope.storyDrags(
    onX: (Float) -> Unit,
    onY: (Float) -> Unit,
    onEnd: (horizontal: Boolean, velocity: Float) -> Unit,
    busy: () -> Boolean,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (busy()) return@awaitEachGesture
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var horizontal: Boolean? = null
        var total = Offset.Zero
        var change: PointerInputChange? = down
        while (change != null && change.pressed) {
            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }
            if (change == null) continue
            total += change.positionChange()
            if (horizontal == null && total.getDistance() > viewConfiguration.touchSlop) {
                horizontal = abs(total.x) >= abs(total.y)
            }
            horizontal?.let { sideways ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                if (sideways) onX(total.x) else onY(total.y)
            }
        }
        val axis = horizontal ?: return@awaitEachGesture
        val v = tracker.calculateVelocity()
        onEnd(axis, (if (axis) v.x else v.y) / MS_PER_SECOND)
    }
}

private const val PRIMARY = 0xFF3B5BDB
private const val WARNING = 0xFFF59F00
private const val BORDER = 0xFFDEE2E6
private const val TEXT = 0xFF1B1F24
private const val RING_DP = 68f
private const val STROKE_DP = 3f
private const val GAP_DP = 12f
private const val FONT_SP = 12f
private const val INSET_DP = 2f
private const val FLING_DP_PER_MS = 0.5f
private const val CLOSE_DOWN_DP = 120f
private const val NUDGE_DP = 20f
private const val TURN_AT = 1f / 3f
private const val CLOSE_RANGE_DP = 400f
private const val SHRUNK = 0.85f
private const val RUBBER = 0.3f
private const val RATIO = 9f / 16f
private const val WIDE_DP = 600f
private const val WIDE_MARGIN_DP = 48
private const val CHEVRON_DP = 44
private const val CHEVRON_GAP_DP = 16
private const val CHEVRON_SP = 28
private const val CHEVRON_GROUND = 0.2f
private const val TURN_MS = 250
private const val FADE_MS = 150
private const val QUARTER = 90f
private const val HALF = 0.5f
private const val CAMERA = 12f
private const val MS_PER_SECOND = 1000f
