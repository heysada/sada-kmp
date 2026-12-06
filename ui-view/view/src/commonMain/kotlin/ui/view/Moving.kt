package ui.view

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.time.Clock
import kotlin.time.Instant

// Moving nodes: a pager, a video, a countdown, a progress bar, a prize wheel, a scratch card, as the
// web renderer draws them. What each does on its own goes to the host as a [UiEvent]; what it
// decides (a wheel's prize) comes from the host, never from here.

private const val SWIPE_DP = 40f
private const val TICK_MS = 32L
private const val TURNS = 5
private const val FULL = 360f
private const val SECOND_MS = 1000L
private const val SCRATCH_GRID = 12
private const val LABEL_AT = 0.6f
private const val HOLD_MS = 200L
private const val FADE_MS = 150
private const val DOT_DP = 6
private const val DOT_ON_DP = 16
private const val DOTS_SCRIM = 0.35f
private const val DOT_OFF = 0.6f

/** Which way a tap at [x] on a pager [width] wide moves it: 1 on, -1 back, 0 neither. The start
 * third (the left, the right in Arabic) goes back; with [taps] `sides` the end third goes on, with
 * `story` everywhere past the start third does. */
internal fun tapTurn(x: Float, width: Float, rtl: Boolean, taps: String): Int {
    val third = width / 3f
    val fromStart = if (rtl) width - x else x
    return when {
        fromStart < third -> -1
        taps == "story" -> 1
        fromStart > width - third -> 1
        else -> 0
    }
}

/** A press on a pager that went up (or was taken by a drag, [up] null) before it became a hold. */
private class Released(val up: PointerInputChange?)

/** Its children one at a time: a tap moves one page ([tapTurn], in the reading direction); a swipe
 * towards the start moves on (unless `swipe` is off: the drag is the host's). With
 * `auto_advance_ms` (or a page's own `duration_ms`) it moves on by itself, its progress (`bars`
 * across the top, or `dots` at the bottom) filling as it goes; a page with a video the host plays
 * moves on when the video ends. A press pauses it where it is; held past [HOLD_MS] it is no tap,
 * and with `taps: story` the bars and every layer of the page over its first (the media) fade out
 * until it is let go. Past the last it says `done` (or starts again, `loop`); before the first, `back`. */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun PagerNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val pages = node.children.orEmpty()
    if (pages.isEmpty()) return
    var at by remember(node.id) { mutableIntStateOf(0) }
    val loop = look.props.bool("loop")
    val swipe = look.props["swipe"] != JsonPrimitive(false)
    val taps = look.props.str("taps") ?: "sides"
    val story = taps == "story"
    val go: (Int) -> Unit = { asked ->
        when {
            asked >= pages.size && !loop -> ctx.onEvent(UiEvent(node.id, "done"))

            asked < 0 && !loop -> ctx.onEvent(UiEvent(node.id, "back"))

            else -> {
                val to = (asked + pages.size) % pages.size
                if (to != at) {
                    at = to
                    ctx.onEvent(UiEvent(node.id, "page", JsonPrimitive(to)))
                }
            }
        }
    }
    val shown = at.coerceIn(0, pages.size - 1)
    val own = (pages[shown].props?.get("duration_ms") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        ?: (look.props["auto_advance_ms"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        ?: 0L
    val timed = own > 0
    val video = ctx.videoPlayer != null && pages[shown].has("video")
    var pressed by remember(node.id) { mutableStateOf(false) }
    var held by remember(node.id) { mutableStateOf(false) }
    val paused = pressed || held || LocalPaused.current
    var elapsed by remember(node.id, shown) { mutableLongStateOf(0L) }
    var ended by remember(node.id, shown) { mutableStateOf(false) }
    LaunchedEffect(node.id, shown, own, paused, video) {
        if (timed && !paused && !video) {
            while (elapsed < own) {
                delay(TICK_MS)
                elapsed = minOf(own, elapsed + TICK_MS)
            }
            go(shown + 1)
        }
    }
    val chrome = remember(node.id) { Animatable(1f) }
    LaunchedEffect(node.id, held, story) {
        val to = if (held && story) 0f else 1f
        if (chrome.targetValue != to) chrome.animateTo(to, tween(FADE_MS))
    }
    val pageIds = remember(node.id, shown) { pages[shown].ids() }
    val inner = ctx.listening { e ->
        if (video && e.event == "ended" && e.nodeId in pageIds) {
            ended = true
            go(shown + 1)
        }
    }
    val filled: (Int) -> Float = { i ->
        when {
            i < shown -> 1f
            i > shown -> 0f
            video -> if (ended) 1f else 0f
            timed -> elapsed.toFloat() / own
            else -> 1f
        }
    }
    var width by remember { mutableIntStateOf(1) }
    val step by rememberUpdatedState<(Float) -> Unit> { x ->
        val by = tapTurn(x, width.toFloat(), ctx.rtl, taps)
        if (by != 0) go(shown + by)
    }
    Box(
        Modifier.tagged(node).sized(read, place, node.type).box(read)
            .onSizeChanged { width = max(it.width, 1) }
            .semantics {
                contentDescription = ctx.w("ui.pager.page", mapOf("n" to shown + 1, "of" to pages.size))
                if (held) stateDescription = "paused"
            }
            .pointerInput(node.id) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressed = true
                    try {
                        val released = withTimeoutOrNull(HOLD_MS) { Released(waitForUpOrCancellation()) }
                        if (released == null) {
                            // A hold: a pause, never a tap; it ends when it is let go (or a drag takes it).
                            held = true
                            waitForUpOrCancellation()
                        } else {
                            val up = released.up
                            // One tap, one page: a press that moved (the host's swipe) is no tap.
                            if (up != null && (up.position - down.position).getDistance() <= viewConfiguration.touchSlop) {
                                up.consume()
                                pressed = false
                                step(up.position.x)
                            }
                        }
                    } finally {
                        held = false
                        pressed = false
                    }
                }
            }
            .then(
                if (!swipe) {
                    Modifier
                } else {
                    Modifier.pointerInput(node.id, ctx.rtl, shown) {
                        var dx = 0f
                        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                            if (abs(dx) >= SWIPE_DP * density) {
                                val forward = if (ctx.rtl) dx > 0 else dx < 0
                                go(if (forward) shown + 1 else shown - 1)
                            }
                        }) { change, drag ->
                            change.consume()
                            dx += drag
                        }
                    }
                },
            ),
    ) {
        CompositionLocalProvider(LocalPaused provides paused, LocalPageFade provides if (story) ({ chrome.value }) else null) {
            Node(pages[shown], place.copy(axis = Axis.Column, stretch = true), inner)
        }
        if (look.props["show_progress"] != JsonPrimitive(false)) {
            val fade = Modifier.graphicsLayer { alpha = chrome.value }
            if (look.props.str("progress_style") == "dots") {
                Dots(node.id, pages.size, shown, fade.align(Alignment.BottomCenter))
            } else {
                Bars(
                    node.id,
                    lead(look.props["progress_before"]),
                    pages.size,
                    lead(look.props["progress_after"]),
                    filled,
                    fade.align(Alignment.TopCenter),
                )
            }
        }
    }
}

/** Bars a pager draws for the pagers around it (`progress_before`, `progress_after`): 0 to 40. */
internal fun lead(value: JsonElement?): Int =
    (value as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }
        ?.let { floor(it).toInt().coerceIn(0, MAX_LEAD_BARS) } ?: 0

private const val MAX_LEAD_BARS = 40

/** A segment a page across the top: done full, the current filling, the rest empty (from the
 * reading start). A pager in a run of others (a story among the row's) draws theirs too: [before]
 * full, [after] empty, so the bars show the whole run and where this one is in it. */
@Composable
private fun Bars(id: String, before: Int, count: Int, after: Int, filled: (Int) -> Float, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(before + count + after) { j ->
            val i = j - before
            Box(
                Modifier.testTag("$id.bar").weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.45f)),
            ) {
                val f = when {
                    i < 0 -> 1f
                    i >= count -> 0f
                    else -> filled(i)
                }.coerceIn(0f, 1f)
                if (f > 0f) Box(Modifier.fillMaxWidth(f).height(3.dp).background(Color.White))
            }
        }
    }
}

/** A dot a page at the bottom centre on a light scrim, the current one a pill (from the reading start). */
@Composable
private fun Dots(id: String, count: Int, current: Int, modifier: Modifier) {
    Row(
        modifier.padding(bottom = 8.dp).clip(CircleShape).background(Color.White.copy(alpha = DOTS_SCRIM))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val on = i == current
            Box(
                Modifier.testTag("$id.dot").size(width = if (on) DOT_ON_DP.dp else DOT_DP.dp, height = DOT_DP.dp).clip(CircleShape)
                    .background(if (on) Color.White else Color.White.copy(alpha = DOT_OFF)),
            )
        }
    }
}

/** The page's own pause (a pager held, or the host's [UiView] `paused`): a video in it waits. */
internal val LocalPaused = staticCompositionLocalOf { false }

/** A story pager's chrome alpha, for the layers of its page over the first (the media); a stack
 * takes it for its own layers and passes none further down. */
internal val LocalPageFade = compositionLocalOf<(() -> Float)?> { null }

private fun ViewNode.has(type: String): Boolean = this.type == type || children.orEmpty().any { it.has(type) }

private fun ViewNode.ids(): Set<String> = setOf(id) + children.orEmpty().flatMap { it.ids() }

/** A video: the host's player when it gave one ([VideoPlayer]), else the poster still. */
@Composable
internal fun VideoNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val url = ctx.resolve(look.props.str("url").orEmpty())
    val poster = look.props.str("poster_url")?.let(ctx.resolve)
    val m = Modifier.tagged(node).sized(read, place, node.type).box(read, background = false)
    val player = ctx.videoPlayer
    Box(m.fillMaxWidth()) {
        if (player != null) {
            player(
                VideoRequest(
                    url = url,
                    poster = poster,
                    autoplay = look.props["autoplay"] != JsonPrimitive(false),
                    muted = look.props["muted"] != JsonPrimitive(false),
                    loop = look.props.bool("loop"),
                    paused = LocalPaused.current,
                ),
            ) { ctx.onEvent(UiEvent(node.id, "ended")) }
        } else if (poster != null) {
            AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Time left to `target` on the device's clock, each second; past it, `expired_text` and one `expired`. */
@Composable
internal fun CountdownNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val target = runCatching { Instant.parse(look.props.str("target").orEmpty()) }.getOrNull()
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    val left = if (target == null) 0L else max(0L, target.toEpochMilliseconds() - now)
    LaunchedEffect(node.id, left == 0L) {
        if (left == 0L) {
            ctx.onEvent(UiEvent(node.id, "expired"))
        } else {
            while (true) {
                delay(SECOND_MS)
                now = Clock.System.now().toEpochMilliseconds()
            }
        }
    }
    val m = Modifier.tagged(node).sized(read, place, node.type).box(read)
    if (left == 0L) {
        Words(ctx.say(look.props["expired_text"]), m, read.ink(LocalInk.current))
        return
    }
    Words(countdownText(left, look.props.str("format") == "dhms"), m.semantics { contentDescription = "timer" }, read.ink(LocalInk.current))
}

/** `HH:MM:SS`, with the days first when there are any or [days] asks. */
internal fun countdownText(leftMs: Long, days: Boolean): String {
    val s = leftMs / SECOND_MS
    val d = s / 86_400
    val parts = listOf((s / 3600) % 24, (s / 60) % 60, s % 60)
    val shown = if (days || d > 0) listOf(d) + parts else parts
    return shown.joinToString(":") { it.toString().padStart(2, '0') }
}

@Composable
internal fun ProgressNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val value = ((look.props["value"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
    val fill = ctx.tokens.colorAt("color.primary") ?: Color(0xFF3B5BDB)
    val track = ctx.tokens.colorAt("color.surface_alt") ?: Color(0x1F000000)
    val label = look.props["label"]?.let { ctx.say(it) }.orEmpty()
    Column(Modifier.tagged(node).sized(read, place, node.type), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track)
                .semantics { contentDescription = "${(value * 100).toInt()}%" },
        ) {
            Box(Modifier.fillMaxWidth(value).height(8.dp).background(fill))
        }
        if (label.isNotEmpty()) Words(label, ink = read.ink(LocalInk.current))
    }
}

/** A wheel of `segments`. Pressed, it asks the host (its action); it turns only once the host
 * sets `result`, the segment the server drew, and then says `landed`. */
@Composable
internal fun WheelNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val segments = (look.props["segments"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val count = max(segments.size, 1)
    val slice = FULL / count
    val result = look.props.str("result")
    val index = segments.indexOfFirst { it.str("id") == result }
    val spinMs = (look.props["spin_ms"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 4000
    val angle = remember(node.id) { Animatable(0f) }
    LaunchedEffect(node.id, index) {
        if (index >= 0) {
            val to = FULL * TURNS + (FULL - (index * slice + slice / 2))
            angle.animateTo(to, tween(spinMs, easing = CubicBezierEasing(0.17f, 0.67f, 0.21f, 1f)))
            ctx.onEvent(UiEvent(node.id, "landed", JsonPrimitive(result)))
        }
    }
    val colors = segments.mapIndexed { i, s -> ctx.tokens.color(s["color"]) ?: wheelFill(i, segments.size) }
    val ink = LocalInk.current
    Box(Modifier.tagged(node).sized(read, place, node.type).widthIn(max = 300.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().rotate(angle.value)) {
            colors.forEachIndexed { i, c -> drawArc(c, -90f + i * slice, slice, useCenter = true) }
        }
        Box(Modifier.fillMaxSize().rotate(angle.value)) {
            segments.forEachIndexed { i, s ->
                val mid = (i * slice + slice / 2 - 90f) * PI.toFloat() / 180f
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = BiasAlignment(cos(mid) * LABEL_AT, sin(mid) * LABEL_AT),
                ) { Words(ctx.say(s["label"]), ink = ink.copy(color = Color.White), maxLines = 1) }
            }
        }
        val spun = index >= 0
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(ctx.tokens.colorAt("color.surface") ?: Color.White)
                .clickable(enabled = !spun && !ctx.locked && node.action != null, role = Role.Button) { ctx.press(node, place) },
            contentAlignment = Alignment.Center,
        ) { Words(ctx.w("ui.wheel.spin"), ink = ink) }
    }
}

/** A segment's colour when it names none: two alternate, and an odd count's last takes a third, as
 * the last slice touches the first (three prizes read as two slices otherwise). */
internal fun wheelFill(index: Int, count: Int): Color =
    if (count > 1 && count % 2 == 1 && index == count - 1) WHEEL_FILLS[2] else WHEEL_FILLS[index % 2]

private val WHEEL_FILLS = listOf(Color(0xFFF59F00), Color(0xFFE8590C), Color(0xFFD6336C))

/** Its child under a cover the person scratches away; past `reveal_at` of it, it says `revealed`. */
@Composable
internal fun ScratchNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val cover = ctx.tokens.color(look.props["cover_color"]) ?: Color(0xFFADB5BD)
    val threshold = ((look.props["reveal_at"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0.5f).coerceIn(0.05f, 0.95f)
    var open by remember(node.id) { mutableStateOf(false) }
    val strokes = remember(node.id) { mutableStateListOf<Offset>() }
    val cells = remember(node.id) { mutableSetOf<Int>() }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val reveal = {
        if (!open) {
            open = true
            ctx.onEvent(UiEvent(node.id, "revealed"))
        }
    }
    Box(Modifier.tagged(node).sized(read, place, node.type).box(read).onSizeChanged { size = it }) {
        node.children?.firstOrNull()?.let { Node(it, place.copy(axis = Axis.Column, stretch = true), ctx) }
        if (!open) {
            Canvas(
                Modifier.matchParentSize()
                    .semantics { contentDescription = ctx.w("ui.scratch.reveal") }
                    .clickable(role = Role.Button, onClickLabel = ctx.w("ui.scratch.reveal")) { reveal() }
                    .pointerInput(node.id) {
                        detectDragGestures { change, _ ->
                            val p = change.position
                            strokes += p
                            val cx = (p.x / max(size.width, 1) * SCRATCH_GRID).toInt().coerceIn(0, SCRATCH_GRID - 1)
                            val cy = (p.y / max(size.height, 1) * SCRATCH_GRID).toInt().coerceIn(0, SCRATCH_GRID - 1)
                            cells += cy * SCRATCH_GRID + cx
                            if (cells.size >= threshold * SCRATCH_GRID * SCRATCH_GRID) reveal()
                        }
                    },
            ) {
                val holes = Path().apply { strokes.forEach { addOval(Rect(it, 22.dp.toPx())) } }
                clipPath(holes, ClipOp.Difference) { drawRect(cover) }
            }
        }
    }
}
