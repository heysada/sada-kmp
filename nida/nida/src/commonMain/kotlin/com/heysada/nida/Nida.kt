package com.heysada.nida

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.heysada.core.Dock
import com.heysada.core.DockCorner
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import ui.view.Mode
import ui.view.UiEvent
import ui.view.UiView
import ui.view.VideoPlayer
import ui.view.ViewNode
import ui.view.rememberUiViewState
import kotlin.math.roundToInt

/**
 * In-app messages for Compose apps (Android, iOS, desktop). [configure] once, [identify] the user,
 * put [NidaScope] around the app's content, and [MessageBanner] where a banner placement sits.
 * Popups, splashes, stories, floating buttons and toasts show over the app on their own.
 */
@Suppress("TooManyFunctions") // the SDK's one public facade: a call per thing a host does
public object Nida {
    /** The one engine behind the composables. */
    public var engine: NidaEngine = NidaEngine()
        private set

    public suspend fun configure(
        options: NidaOptions,
        client: HttpClient = HttpClient(),
        store: com.heysada.core.KeyValueStore? = null,
    ): Unit = engine.configure(options, client, store)

    /** Names the user ([NidaEngine.identify]): [attributes] reach the profiles service when the
     * options name it, and the placements are decided again once they have. */
    public suspend fun identify(
        externalId: String?,
        userHash: String? = null,
        attributes: Map<String, Any?> = emptyMap(),
    ): Unit = engine.identify(externalId, userHash, attributes)

    /** [identify] with no attributes, for a binary linked to this signature. */
    @Deprecated("identify(externalId, userHash, attributes)", level = DeprecationLevel.HIDDEN)
    public suspend fun identify(
        externalId: String?,
        userHash: String?,
    ): Unit = engine.identify(externalId, userHash, emptyMap())

    /** Something the user did: the messages set to show when it happens. */
    public suspend fun event(name: String): Unit = engine.trigger("event", name)

    /** The app opened a screen: the messages set to show on it. */
    public suspend fun screen(name: String): Unit = engine.trigger("screen", name)

    /**
     * Whether the floating button and the toast may show now: false over the app's own full-screen
     * moments (onboarding, a checkout, a picture viewer), true again after. They never show over
     * the SDK's own popups, splash or stories viewer. The same call is `AppMessages.showOverlays`
     * on Flutter and `setOverlaysShown` on the web.
     */
    public fun setOverlaysShown(shown: Boolean): Unit = engine.setOverlaysShown(shown)

    /**
     * The app switched its language: the placements are decided again in it when that changes
     * the variant asked. Light or dark is each composable's `mode`, so it follows the app as it
     * recomposes. The same call on Flutter and the web.
     */
    public suspend fun setLanguage(language: String): Unit = engine.setLanguage(language)

    public suspend fun refresh(): Unit = engine.decide(force = true)

    public suspend fun reportConversion(messageId: String): Boolean = engine.report(Interaction.Conversion, messageId)

    public suspend fun act(
        message: NidaMessage,
        act: Act,
    ): ActResult? = engine.act(message, act)

    public suspend fun setPushToken(
        token: String,
        provider: String,
        platform: String,
        environment: String = "production",
    ): Boolean = engine.setPushToken(token, provider, platform, environment)

    public suspend fun clearPushToken(): Boolean = engine.clearPushToken()

    public suspend fun handlePush(data: Map<String, String>): Boolean = engine.handlePush(data)

    /** Tests start again from nothing. */
    internal fun reset() {
        engine = NidaEngine()
    }
}

/** How a shown message closed. */
public enum class Closed { Cta, Dismissed, Ran }

/**
 * One message drawn from its view: its links report a click and go to the host, a dismiss closes
 * it, a format's own button asks the service (claim, play, check in) and the view the service
 * sends back takes this one's place.
 */
@Composable
public fun DesignedMessage(
    message: NidaMessage,
    modifier: Modifier = Modifier,
    hidden: Set<String> = emptySet(),
    mode: Mode = Mode.Light,
    videoPlayer: VideoPlayer? = null,
    onClosed: (Closed) -> Unit = {},
): Unit = Designed(message, modifier, hidden, mode, videoPlayer, onClosed = onClosed)

/** [DesignedMessage], and what the stories viewer needs more: its view's events, a close that
 * reports no dismiss (closing the viewer never hides a story's ring), and [active]: false for a
 * story turning in or out of view, which counts nothing and holds still. */
@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun Designed(
    message: NidaMessage,
    modifier: Modifier = Modifier,
    hidden: Set<String> = emptySet(),
    mode: Mode = Mode.Light,
    videoPlayer: VideoPlayer? = null,
    reportDismiss: Boolean = true,
    active: Boolean = true,
    run: StoryRun? = null,
    onEvent: (UiEvent) -> Unit = {},
    onClosed: (Closed) -> Unit = {},
) {
    val engine = Nida.engine
    val design = engine.design ?: return
    val state by design.state.collectAsState()
    val redrawn by engine.redrawn.collectAsState()
    val acting by engine.acting.collectAsState()
    val bundle = state.bundle
    LaunchedEffect(design) { design.open() }
    val scope = rememberCoroutineScope()
    if (bundle == null) return
    var view = redrawn[message.id] ?: message.view
    if (hidden.isNotEmpty()) view = view.without(hidden)
    if (run != null) view = view.inRun(run)
    val viewState = rememberUiViewState(view)
    LaunchedEffect(message.id, active) {
        if (!active) return@LaunchedEffect
        engine.report(Interaction.Impression, message.id)
        if ((message.variant["pages"] as? JsonArray)?.isNotEmpty() == true) {
            engine.report(Interaction.PageView, message.id, 0)
        }
    }
    LaunchedEffect(viewState) {
        snapshotFlow { viewState.dismissed }.collect { gone ->
            if (gone) {
                if (reportDismiss) engine.report(Interaction.Dismiss, message.id)
                onClosed(Closed.Dismissed)
            }
        }
    }
    UiView(
        view = view,
        modifier = modifier.testTag("nida:${message.id}"),
        bundle = bundle,
        mode = mode,
        locale = message.language,
        rtl = message.rtl,
        busy = message.id in acting,
        state = viewState,
        onLink = { url ->
            scope.launch { engine.click(message, url) }
            onClosed(Closed.Cta)
        },
        onEvent = { e ->
            val page = (e.value as? JsonPrimitive)?.intOrNull
            if (e.event == "page" && page != null) scope.launch { engine.report(Interaction.PageView, message.id, page) }
            if (e.event == "done" && message.layout == "stories") onClosed(Closed.Ran)
            onEvent(e)
        },
        videoPlayer = videoPlayer,
        paused = !active,
        onAction = { a ->
            val act = Act.of((a.action.value as? JsonPrimitive)?.contentOrNull)
            if (act != null) scope.launch { engine.act(message, act) }
        },
    )
}

/** Where a story stands among the row's: the bars (a page each) of the stories before it and after it. */
internal data class StoryRun(val before: Int, val after: Int) {
    internal companion object {
        /** The run of the story at [at] among [stories], as the web's and Flutter's viewers count it. */
        fun of(stories: List<NidaMessage>, at: Int): StoryRun = StoryRun(
            before = stories.take(at).sumOf { it.pageCount },
            after = stories.drop(at + 1).sumOf { it.pageCount },
        )
    }
}

/** The view with every pager told its [run], so its bars span the whole row of stories. */
internal fun ViewNode.inRun(run: StoryRun): ViewNode = copy(
    props = if (type == "pager") {
        JsonObject(
            props.orEmpty() + mapOf(
                "progress_before" to JsonPrimitive(run.before),
                "progress_after" to JsonPrimitive(run.after),
            ),
        )
    } else {
        props
    },
    children = children?.map { it.inRun(run) },
)

private fun ViewNode.without(ids: Set<String>): ViewNode =
    copy(children = children?.filter { it.id !in ids }?.map { it.without(ids) })

/** A banner placement where the app puts it: the message decided for it, or nothing; a stories
 * placement is a row of rings ([StoriesRow]) that open the stories. */
@Composable
public fun MessageBanner(
    placement: String,
    modifier: Modifier = Modifier,
    mode: Mode = Mode.Light,
) {
    val engine = Nida.engine
    val ready by engine.ready.collectAsState()
    val dismissed by engine.dismissed.collectAsState()
    val m = ready[placement]?.takeIf { it.inline && it.id !in dismissed } ?: return
    if (m.layout == "stories") {
        StoriesRow(placement, modifier, mode)
        return
    }
    DesignedMessage(m, modifier, mode = mode)
}

/**
 * Around the app's content: what shows over it. One presented message at a time (the next
 * waits): a dialog, a bottom sheet or a full page as the format's `presentation` says, closed
 * after `close_after_seconds`; a splash with its skip after its time and its own close; a story;
 * the stories viewer a ring opened; a floating button the user can drag; a toast for a few seconds, once a session.
 */
@Composable
public fun NidaScope(
    modifier: Modifier = Modifier,
    mode: Mode = Mode.Light,
    videoPlayer: VideoPlayer? = null,
    onIdle: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val engine = Nida.engine
    val ready by engine.ready.collectAsState()
    val dismissed by engine.dismissed.collectAsState()
    val waiting by engine.waiting.collectAsState()
    var showing by remember { mutableStateOf<NidaMessage?>(null) }
    val story by engine.opened.collectAsState()
    val overlaysShown by engine.overlaysShown.collectAsState()
    LaunchedEffect(waiting, showing, story) {
        if (showing == null && story == null) {
            val next = engine.nextPresented()
            if (next != null) showing = next else onIdle?.invoke()
        }
    }
    val toastsShown = remember { mutableSetOf<String>() }
    Box(modifier.fillMaxSize()) {
        content()
        if (engine.options?.presentPopups == false) return@Box
        val over = ready.values.filter { it.id !in dismissed }
        val stories = story
        val shown = showing
        // Nothing floats over a presented message or the stories viewer, nor where the host said
        // not to (a toast waits: its time starts once it shows).
        if (shown == null && stories == null && overlaysShown) {
            over.filter { it.layout == "floating" }.forEach { Floating(it, mode) }
            over.filter { it.layout == "toast" && it.id !in toastsShown }.forEach { t ->
                Toast(t, mode) { toastsShown += t.id }
            }
        }
        if (stories != null) {
            StoriesViewer(stories, mode, videoPlayer) { engine.closeStories() }
        } else if (shown != null) {
            Presented(shown, mode, videoPlayer) { showing = null }
        }
    }
}

@Composable
private fun Presented(
    m: NidaMessage,
    mode: Mode,
    videoPlayer: VideoPlayer?,
    close: () -> Unit,
) {
    val engine = Nida.engine
    val splash = m.layout == "splash"
    val kind =
        when {
            splash -> "page"
            m.layout == "stories" -> "page"
            m.layout == "popup" -> m.word("presentation") ?: "center"
            m.type == "inapp" -> "page"
            else -> "center"
        }
    val skipAfter = m.num("skip_after_seconds", SKIP_SECONDS)
    var canSkip by remember(m.id) { mutableStateOf(!splash || skipAfter <= 0) }
    val closeAfter = if (splash) m.num("duration_seconds", SPLASH_SECONDS) else m.num("close_after_seconds", 0)
    LaunchedEffect(m.id) {
        if (!canSkip) {
            delay(skipAfter * MILLIS)
            canSkip = true
        }
    }
    LaunchedEffect(m.id) {
        if (closeAfter > 0) {
            delay(closeAfter * MILLIS)
            close()
        }
    }
    val outside = !splash && m.flag("dismiss_outside", true)
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(SCRIM))
            .testTag("nida:scrim")
            .clickable(enabled = outside) {
                scope.launch { engine.report(Interaction.Dismiss, m.id) }
                close()
            },
        contentAlignment = if (kind == "bottom_sheet") Alignment.BottomCenter else Alignment.Center,
    ) {
        val shape = if (kind == "page") RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
        val size =
            when (kind) {
                "page" -> Modifier.fillMaxSize()
                "bottom_sheet" -> Modifier.fillMaxWidth()
                else -> Modifier.widthIn(max = 420.dp).padding(16.dp)
            }
        Surface(size.testTag("nida:panel:$kind").clickable(enabled = false) {}, shape = shape) {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                DesignedMessage(
                    m,
                    hidden = if (canSkip) emptySet() else setOf("dismiss"),
                    mode = mode,
                    videoPlayer = videoPlayer,
                ) { close() }
            }
        }
    }
}

@Composable
private fun Floating(
    m: NidaMessage,
    mode: Mode,
) {
    val engine = Nida.engine
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current.density
        val side = FLOAT_DP * density
        val pos = m.word("position") ?: "bottom_end"
        val rtl = m.rtl
        val end = pos.endsWith("end") != rtl
        var x by remember(m.id) { mutableStateOf(if (end) w - side - side / 6 else side / 6) }
        // Null while it rests at the bottom: placed by its bottom edge, above whatever another
        // SDK docked in its corner (a launcher), and claiming its own place there in turn.
        var y by remember(m.id) { mutableStateOf(if (pos.startsWith("middle")) (h - side) / 2 else null) }
        val dockId = "nida-floating-${m.id}"
        val docked by Dock.changes.collectAsState()
        // `offset` mirrors x in a right-to-left layout: the physical corner follows it.
        val right = (x + side / 2 > w / 2) != (LocalLayoutDirection.current == LayoutDirection.Rtl)
        val corner = if (right) DockCorner.BottomRight else DockCorner.BottomLeft
        // Read again whenever a launcher comes, goes or moves (the dock's `changes`).
        val under = remember(docked, corner) { Dock.below(dockId, corner, DOCK_RANK) }
        val bottom = if (under > 0) maxOf(FLOAT_DP, under + DOCK_GAP_DP) else FLOAT_DP
        val rest = y ?: (h - side - bottom * density)
        LaunchedEffect(y, rest, corner) {
            if (y == null) {
                Dock.claim(dockId, corner, ((h - rest) / density).roundToInt(), DOCK_RANK)
            } else {
                Dock.release(dockId) // dragged where the user put it, or mid-screen: no corner
            }
        }
        DisposableEffect(dockId) { onDispose { Dock.release(dockId) } }
        val drag = m.flag("draggable", true)
        Surface(
            Modifier
                .offset { IntOffset(x.roundToInt(), rest.roundToInt()) }
                .size(FLOAT_DP.dp)
                .testTag("nida:floating:${m.id}")
                .pointerInput(m.id, drag) {
                    if (drag) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            x = (x + amount.x).coerceIn(0f, w - side)
                            y = ((y ?: rest) + amount.y).coerceIn(0f, h - side)
                        }
                    }
                },
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 6.dp,
        ) { DesignedMessage(m, mode = mode) }
    }
}

@Composable
private fun Toast(
    m: NidaMessage,
    mode: Mode,
    done: () -> Unit,
) {
    var shown by remember(m.id) { mutableStateOf(true) }
    LaunchedEffect(m.id) {
        delay(TOAST_MILLIS)
        shown = false
        done()
    }
    if (!shown) return
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        Surface(
            Modifier.widthIn(max = 520.dp).testTag("nida:toast:${m.id}"),
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 4.dp,
        ) { DesignedMessage(m, mode = mode) }
    }
}

private const val SKIP_SECONDS = 3
private const val SPLASH_SECONDS = 5
private const val MILLIS = 1000L
private const val TOAST_MILLIS = 5000L
private const val FLOAT_DP = 96

// A floating card comes and goes: it rests above a launcher that stays (the dock's ranks), with a
// gap above it.
private const val DOCK_RANK = 1
private const val DOCK_GAP_DP = 12
private const val SCRIM = 0x80000000
