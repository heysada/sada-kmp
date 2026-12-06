package ui.view

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Draws a filled view (`design/node.v1`) with a design bundle's tokens and component defaults.
 *
 * - [bundle] the app's design (a host draws once it has come); [mode] light or dark; [locale] the reader's
 *   language (the renderer's own words, dates, and the direction unless [rtl] says);
 * - [disabled]: the viewer can't answer (what answers is not shown; the rest is drawn, off);
 * - [busy]: an answer is on its way (the pressed control shows it, nothing else answers);
 *
 * A press that asks the host calls [onAction] (`{node_id, action, values}`); a picture to open
 * full size calls [onExpand]; what a moving node did on its own (a pager's page, a countdown's end, a wheel
 * landing) calls [onEvent]. A `video` plays in the host's [videoPlayer], else shows its poster. Links, copying, dismissing and a stepped form's moves happen here.
 * [paused] holds every pager's clock and video where it is (a stories viewer turning to another story).
 * [state] holds what the person did; a view with the same id drawn again keeps it, and the host
 * calls [UiViewState.release] when it didn't take an answer.
 */
@Composable
public fun UiView(
    view: ViewNode,
    modifier: Modifier = Modifier,
    bundle: Bundle,
    mode: Mode = Mode.Light,
    locale: String = "en",
    rtl: Boolean? = null,
    disabled: Boolean = false,
    busy: Boolean = false,
    words: Catalog? = null,
    resolve: (String) -> String = { it },
    fonts: (String) -> FontFamily? = { null },
    datePicker: DatePicker? = null,
    state: UiViewState = rememberUiViewState(view),
    onExpand: (List<UiPicture>, Int) -> Unit = { _, _ -> },
    onLink: ((String) -> Unit)? = null,
    onEvent: (UiEvent) -> Unit = {},
    videoPlayer: VideoPlayer? = null,
    paused: Boolean = false,
    onAction: (UiAction) -> Unit = {},
) {
    // The host took the answer (busy) or settled it: the hold on a second one ends.
    LaunchedEffect(busy, disabled) { state.held = false }
    if (state.dismissed) return
    val tokens = remember(bundle, mode) { Tokens.of(bundle, mode) }
    val dir = rtl ?: isRtl(locale)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val ctx = Ctx(
        view = view, bundle = bundle, tokens = tokens, locale = locale, rtl = dir, disabled = disabled, busy = busy, words = words, state = state,
        resolve = resolve, fonts = fonts, datePicker = datePicker, onAction = onAction, onExpand = onExpand,
        onLink = onLink ?: { url -> runCatching { uri.openUri(url) }.let { } },
        copy = { text -> scope.launch { runCatching { clipboard.setClipEntry(plainText(text)) } } },
        onEvent = onEvent, videoPlayer = videoPlayer,
    )
    val root = Ink(
        color = tokens.colorAt("color.text") ?: Color(0xFF1B1F24),
        size = (tokens.lengthAt("font.size.base") ?: 14f).sp,
        lineHeight = tokens.numberAt("font.line_height.body")?.toFloat() ?: 1.5f,
        family = tokens.stringAt("font.family.body")?.let { fonts(it) } ?: FontFamily.Default,
    )
    CompositionLocalProvider(LocalLayoutDirection provides if (dir) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalInk provides root, LocalPaused provides paused) {
        Column(modifier) { Node(view, Place(Axis.None), ctx) }
    }
}

/** A view's state, kept while the view's id stays the same. */
@Composable
public fun rememberUiViewState(view: ViewNode): UiViewState = remember(view.id) { UiViewState(view) }

@Composable
internal fun Node(node: ViewNode, place: Place, ctx: Ctx) {
    if (!ctx.shows(node, place)) return
    when (node.type) {
        "column", "row", "card", "list" -> Layout(node, place, ctx)
        "stack" -> StackNode(node, place, ctx)
        "divider" -> Divider(node, place, ctx)
        "spacer" -> SpacerNode(node, place, ctx)
        "text" -> TextNode(node, place, ctx)
        "markdown" -> MarkdownNode(node, place, ctx)
        "icon" -> IconNode(node, place, ctx)
        "image" -> ImageNode(node, place, ctx)
        "chip", "badge" -> Chip(node, place, ctx)
        "kv" -> Kv(node, place, ctx)
        "table" -> Table(node, place, ctx)
        "button" -> ButtonNode(node, place, ctx)
        "link" -> LinkNode(node, place, ctx)
        "text_field", "number_field", "date_field" -> Input(node, place, ctx)
        "select" -> Select(node, place, ctx)
        "radio_group", "multi_select" -> Cards(node, place, ctx)
        "checkbox", "switch" -> Check(node, place, ctx)
        "option_card" -> OptionCardNode(node, place, ctx)
        "choice_group" -> ChoiceGroup(node, place, ctx)
        "stepper" -> Stepper(node, place, ctx)
        "gallery" -> Gallery(node, place, ctx)
        "copy_block" -> CopyBlock(node, place, ctx)
        "step" -> StepNode(node, place, ctx)
        "spinner" -> SpinnerNode(node, place, ctx)
        "time" -> TimeNode(node, place, ctx)
        "placeholder" -> PlaceholderNode(node, place, ctx)
        "disclosure" -> DisclosureNode(node, place, ctx)
        "pager" -> PagerNode(node, place, ctx)
        "video" -> VideoNode(node, place, ctx)
        "countdown" -> CountdownNode(node, place, ctx)
        "progress" -> ProgressNode(node, place, ctx)
        "wheel" -> WheelNode(node, place, ctx)
        "scratch" -> ScratchNode(node, place, ctx)
        else -> Unknown(node, place, ctx)
    }
}

/** Types that stretch across a column that stretches its children, as CSS's flex items do. */
private val KEEP_WIDTH = setOf("chip", "badge", "image", "icon", "spinner", "spacer")

/**
 * A node's size in its parent: `fill` takes the room left along a row (or the width of a column),
 * `wrap` its content, a number that many pixels; with no width, a column that stretches its
 * children stretches it. [grows] is a column beside others in a row: it takes the room left.
 */
@Suppress("CyclomaticComplexMethod")
internal fun Modifier.sized(read: Read, place: Place, type: String, grows: Boolean = false): Modifier {
    var m = this
    when (val w = read.size("width")) {
        Size.Fill -> m = if (place.axis == Axis.Row) m.then(place.weight?.invoke(1f) ?: Modifier) else m.fillMaxWidth()

        is Size.Fixed -> m = m.width(w.dp.dp)

        is Size.Share -> m = m.fillMaxWidth(w.fraction)

        Size.Wrap -> Unit

        null -> when {
            grows -> m = m.then(place.weight?.invoke(1f) ?: Modifier).let { if (place.flow) it.widthIn(min = 160.dp) else it }
            (place.axis == Axis.Column && place.stretch) || place.axis == Axis.None -> if (type !in KEEP_WIDTH) m = m.fillMaxWidth()
        }
    }
    when (val h = read.size("height")) {
        Size.Fill -> m = if (place.axis == Axis.Column) m.then(place.weight?.invoke(1f) ?: Modifier) else m.fillMaxHeight()
        is Size.Fixed -> m = m.height(h.dp.dp)
        is Size.Share -> m = m.fillMaxHeight(h.fraction)
        Size.Wrap -> Unit
        null -> if (place.fillHeight) m = m.fillMaxHeight()
    }
    return m
}

/** The states a pressable node is in now, from its interactions and the view. */
@Composable
internal fun statesOf(source: MutableInteractionSource, off: Boolean = false, selected: Boolean = false, invalid: Boolean = false, busy: Boolean = false): Set<String> {
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val on = mutableSetOf<String>()
    if (hovered && !off && !busy) on += "hover"
    if (pressed && !off && !busy) on += "pressed"
    if (focused) on += "focus"
    if (off) on += "disabled"
    if (selected) on += "selected"
    if (invalid) on += "invalid"
    if (busy) on += "busy"
    return on
}

/** The tag a node is found by in tests: its id. */
internal fun Modifier.tagged(node: ViewNode): Modifier = testTag(node.id)

private val ALIGN_V = mapOf("start" to Alignment.Top, "center" to Alignment.CenterVertically, "end" to Alignment.Bottom)
private val ALIGN_H = mapOf("start" to Alignment.Start, "center" to Alignment.CenterHorizontally, "end" to Alignment.End)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Layout(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val row = node.type == "row"
    // A column beside others in a row takes the room left, as a row's column always has.
    val grows = place.axis == Axis.Row && !row && "width" !in read
    val ink = read.ink(LocalInk.current)
    val gap = read.gap()
    val align = read.string("align") ?: "stretch"
    val justify = read.string("justify") ?: "start"
    val modifier = Modifier.tagged(node).sized(read, place, node.type, grows).box(read)
    val divided = node.type == "list" && look.props.bool("divided")
    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    val children = node.children.orEmpty()
    CompositionLocalProvider(LocalInk provides ink) {
        if (row) {
            val arrangement = when (justify) {
                "center" -> Arrangement.spacedBy(gap, Alignment.CenterHorizontally)
                "end" -> Arrangement.spacedBy(gap, Alignment.End)
                "between" -> Arrangement.SpaceBetween
                else -> Arrangement.spacedBy(gap)
            }
            if (look.props.bool("wrap") || look.props["wrap"] == null) {
                FlowRow(modifier, horizontalArrangement = arrangement, verticalArrangement = Arrangement.spacedBy(gap), itemVerticalAlignment = ALIGN_V[align] ?: Alignment.Top) {
                    val inner = place.copy(axis = Axis.Row, weight = { w -> Modifier.weight(w) }, stretch = false, flow = true, fillHeight = false)
                    for (c in children) Node(c, inner, ctx)
                }
            } else {
                val stretch = align == "stretch"
                Row(if (stretch) modifier.height(IntrinsicSize.Min) else modifier, horizontalArrangement = arrangement, verticalAlignment = ALIGN_V[align] ?: Alignment.Top) {
                    val inner = place.copy(axis = Axis.Row, weight = { w -> Modifier.weight(w) }, stretch = false, flow = false, fillHeight = stretch)
                    for (c in children) Node(c, inner, ctx)
                }
            }
        } else {
            val arrangement = when (justify) {
                "center" -> Arrangement.spacedBy(gap, Alignment.CenterVertically)
                "end" -> Arrangement.spacedBy(gap, Alignment.Bottom)
                "between" -> Arrangement.SpaceBetween
                else -> Arrangement.spacedBy(gap)
            }
            Column(modifier, verticalArrangement = arrangement, horizontalAlignment = ALIGN_H[align] ?: Alignment.Start) {
                val inner = place.copy(axis = Axis.Column, weight = { w -> Modifier.weight(w) }, stretch = align == "stretch", flow = false, fillHeight = false)
                var first = true
                for (c in children) {
                    if (divided && !first && ctx.shows(c, inner)) {
                        Box(Modifier.fillMaxWidth().height(1.dp).drawBehind { drawRect(border) })
                    }
                    if (ctx.shows(c, inner)) first = false
                    Node(c, inner, ctx)
                }
            }
        }
    }
}

/**
 * Layers: the first child sizes the stack, each later one lies over it at its full size (a column
 * in it puts its words where its `justify` says: `end` is the bottom).
 */
@Composable
private fun StackNode(node: ViewNode, place: Place, ctx: Ctx) {
    val read = ctx.read(ctx.look(node).style)
    val corners = read.corners() ?: Sides.Zero
    val shape = RoundedCornerShape(corners.top.dp, corners.end.dp, corners.bottom.dp, corners.start.dp)
    val inner = place.copy(axis = Axis.Column, weight = null, stretch = true, flow = false, fillHeight = false)
    val shown = node.children.orEmpty().filter { ctx.shows(it, inner) }
    if (shown.isEmpty()) return
    // A story pager's page: the layers over the media fade while it is held.
    val fade = LocalPageFade.current
    val over = if (fade == null) Modifier else Modifier.graphicsLayer { alpha = fade() }
    CompositionLocalProvider(LocalInk provides read.ink(LocalInk.current), LocalPageFade provides null) {
        Box(Modifier.tagged(node).sized(read, place, node.type).box(read).clip(shape)) {
            Node(shown.first(), inner, ctx)
            for (c in shown.drop(1)) {
                Box(Modifier.matchParentSize().then(over)) { Node(c, inner.copy(fillHeight = true), ctx) }
            }
        }
    }
}

@Composable
private fun Divider(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val width = read.sides("border_width")?.top ?: 1f
    val margin = read.sides("padding")?.top ?: 0f
    val color = read.color("border_color") ?: Color.LightGray
    Box(
        Modifier.tagged(node).sized(read, place, node.type).padding(vertical = margin.dp).fillMaxWidth().height(width.dp).drawBehind { drawRect(color) },
    )
}

@Composable
private fun SpacerNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val grow = look.props.bool("grow")
    val m = Modifier.tagged(node).sized(read, place, node.type).let { if (grow) it.then(place.weight?.invoke(1f) ?: Modifier) else it }
    Spacer(m)
}

/**
 * Words in a node's ink: cased, one line when it doesn't wrap, at most `max_lines`. Their own
 * direction reads from their letters (neutral ones read left to right), as HTML's `dir="auto"`;
 * they line up with the view's reading direction (start is the right in Arabic), as an isolated
 * run (`<bdi>`) in the view's block does, unless [own]: then a block in their own direction, as a
 * text node with no alignment of its own is.
 */
@Composable
internal fun Words(text: String, modifier: Modifier = Modifier, ink: Ink = LocalInk.current, maxLines: Int = Int.MAX_VALUE, own: Boolean = false) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val align = if (own) {
        ink.align
    } else {
        when (ink.align) {
            TextAlign.Start -> if (rtl) TextAlign.Right else TextAlign.Left
            TextAlign.End -> if (rtl) TextAlign.Left else TextAlign.Right
            else -> ink.align
        }
    }
    BasicText(
        ink.cased(text),
        modifier = modifier,
        style = ink.style().copy(textDirection = TextDirection.ContentOrLtr, textAlign = align),
        softWrap = !ink.nowrap,
        maxLines = if (ink.nowrap) 1 else maxLines,
        overflow = if (maxLines != Int.MAX_VALUE || ink.nowrap) TextOverflow.Ellipsis else TextOverflow.Clip,
    )
}

@Composable
private fun TextNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val ink = read.ink(LocalInk.current)
    val said = ctx.say(look.props["text"])
    val max = read.number("max_lines")?.toInt() ?: Int.MAX_VALUE
    if (look.props.str("variant") == "code") {
        CodeBlock(said, Modifier.tagged(node).sized(read, place, node.type).box(read), ink, ctx)
        return
    }
    Words(said, Modifier.tagged(node).sized(read, place, node.type).box(read), ink, max, own = "text_align" !in read)
}

/** Code: monospace, left to right, on the code ground, its long lines scrolled. */
@Composable
internal fun CodeBlock(text: String, modifier: Modifier, ink: Ink, ctx: Ctx) {
    val ground = ctx.tokens.colorAt("color.surface_alt") ?: Color(0xFFF1F2F2)
    val radius = ctx.tokens.lengthAt("radius.control") ?: 8f
    val mono = ctx.tokens.stringAt("font.family.mono")?.let(ctx.fonts) ?: FontFamily.Monospace
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier
                .drawBehind { drawRoundRect(ground, cornerRadius = CornerRadius(radius.dp.toPx())) }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            BasicText(text, style = ink.copy(family = mono).style().copy(fontSize = ink.size * 0.92f), softWrap = false)
        }
    }
}

@Composable
private fun MarkdownNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val ink = read.ink(LocalInk.current)
    val t = ctx.tokens
    MarkdownBlocks(
        source = look.props.str("markdown").orEmpty(),
        style = ink.style().copy(textDirection = TextDirection.ContentOrLtr),
        link = t.colorAt("color.primary") ?: Color(0xFF3B5BDB),
        muted = t.colorAt("color.muted") ?: Color.Gray,
        border = t.colorAt("color.border") ?: Color.LightGray,
        code = t.colorAt("color.surface_alt") ?: Color(0xFFF1F2F2),
        modifier = Modifier.tagged(node).sized(read, place, node.type).box(read),
        copy = ctx.copy,
        copyWord = { copied -> ctx.w(if (copied) "chat.part.copied" else "chat.part.copy") },
    )
}

@Composable
private fun IconNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val size = ctx.tokens.length(look.props["size"]) ?: 16f
    val color = read.color("foreground") ?: LocalInk.current.color
    Box(Modifier.tagged(node).sized(read, place, node.type).box(read)) { UiIcon(look.props.str("name").orEmpty(), color, size.dp) }
}

@Composable
private fun LinkNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val ink = read.ink(LocalInk.current)
    val href = node.action?.url?.let { safeHref(ctx.resolve(it)) }
    var label = ctx.say(look.props["label"])
    if (look.props.bool("short") && href != null) label = hostOf(href) ?: label
    val m = Modifier.tagged(node).sized(read, place, node.type).box(read)
    if (href == null) {
        Words(label, m, ink)
        return
    }
    Words(
        label,
        m.clickable(role = Role.Button) { ctx.onLink(href) }.semantics { contentDescription = label },
        ink.copy(decoration = ink.decoration ?: TextDecoration.Underline),
    )
}

@Composable
private fun ButtonNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val kind = node.action?.kind
    val answers = kind != null && kind in ANSWERING
    val off = answers && (ctx.locked || (kind == "submit" && ctx.nothingChosen(node)))
    val sending = ctx.sending(node.id)
    val source = remember { MutableInteractionSource() }
    val on = statesOf(source, off = off, busy = sending)
    val read = ctx.read(look.at(on))
    val ink = read.ink(LocalInk.current).copy(nowrap = true)
    val icon = look.props.str("icon")
    if (icon != null && look.props.bool("icon_only")) {
        IconButton(node, place, ctx, read, icon, ink, off, sending, source)
        return
    }
    Row(
        Modifier.tagged(node).sized(read, place, node.type).box(read)
            .hoverable(source)
            .clickable(source, indication = null, enabled = !off, role = Role.Button) { ctx.press(node, place) }
            .semantics { if (sending) stateDescription = "busy" },
        horizontalArrangement = Arrangement.spacedBy(read.gap(), Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalInk provides ink) {
            val iconSize = ctx.tokens.lengthAt("component.button.icon_size") ?: 16f
            if (sending) {
                Spin(ink.color, (ink.size.value * 0.85f).dp)
            } else if (icon != null) {
                UiIcon(icon, ink.color, iconSize.dp)
            }
            Words(ctx.say(look.props["label"]), ink = ink)
        }
    }
}

/** A button that is only its icon (`icon_only`), centred in at least a 40 dp square; its label is
 * what a screen reader says. */
@Suppress("LongParameterList")
@Composable
private fun IconButton(node: ViewNode, place: Place, ctx: Ctx, read: Read, icon: String, ink: Ink, off: Boolean, sending: Boolean, source: MutableInteractionSource) {
    val label = ctx.say(ctx.look(node).props["label"])
    Box(
        // The whole square takes the press and is what a screen reader reads; the border draws inside it.
        Modifier.tagged(node).sizeIn(minWidth = ICON_HIT, minHeight = ICON_HIT).sized(read, place, node.type)
            .hoverable(source)
            .clickable(source, indication = null, enabled = !off, role = Role.Button) { ctx.press(node, place) }
            .semantics {
                contentDescription = label
                if (sending) stateDescription = "busy"
            }
            .box(read, pad = false),
        contentAlignment = Alignment.Center,
    ) {
        if (sending) Spin(ink.color, ICON_SIZE) else UiIcon(icon, ink.color, ICON_SIZE)
    }
}

private val ICON_HIT = 40.dp
private val ICON_SIZE = 24.dp

@Composable
private fun Chip(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val pressable = node.type == "chip" && node.action != null
    val source = remember { MutableInteractionSource() }
    val sending = ctx.sending(node.id)
    val on = if (pressable) statesOf(source, off = ctx.locked, busy = sending) else emptySet()
    val read = ctx.read(look.at(on))
    val base = LocalInk.current
    val size = ctx.tokens.lengthAt("component.chip.font_size")
    val ink = read.ink(if (node.type == "chip" && size != null) base.copy(size = size.sp) else base)
    var m = Modifier.tagged(node).sized(read, place, node.type).box(read)
    if (pressable) m = m.hoverable(source).clickable(source, indication = null, enabled = !ctx.locked, role = Role.Button) { ctx.press(node, place) }
    Row(m, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sending) Spin(ink.color, (ink.size.value * 0.85f).dp)
        Words(ctx.say(look.props["label"]), ink = ink)
    }
}

@Composable
private fun Unknown(node: ViewNode, place: Place, ctx: Ctx) {
    val read = ctx.read(node.style.orEmpty())
    PlaceholderBox(Modifier.tagged(node).sized(read, place, node.type).box(read), ctx, ctx.w("ui.unknown")) {
        for (c in node.children.orEmpty()) Node(c, place.copy(axis = Axis.Column, stretch = true), ctx)
    }
}

/** A muted, dashed box with the window icon: a view that can't be shown, or a resource. */
@Composable
internal fun PlaceholderBox(modifier: Modifier, ctx: Ctx, said: String, children: (@Composable () -> Unit)? = null) {
    val muted = ctx.tokens.colorAt("color.muted") ?: Color.Gray
    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    val radius = ctx.tokens.lengthAt("radius.card") ?: 12f
    val ink = LocalInk.current.copy(color = muted)
    Column(
        modifier.drawBehind {
            drawRoundRect(
                border,
                cornerRadius = CornerRadius(radius.dp.toPx()),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            UiIcon("window", muted, 18.dp)
            Words(said, ink = ink)
        }
        children?.invoke()
    }
}

@Composable
private fun PlaceholderNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    if (look.props.bool("loading")) {
        LoadingBox(Modifier.tagged(node).sized(read, place, node.type), ctx, ctx.say(look.props["text"]))
        return
    }
    PlaceholderBox(Modifier.tagged(node).sized(read, place, node.type).box(read), ctx, ctx.say(look.props["text"]))
}

/** Something on its way (`loading`): a skeleton with a light sweeping across it, its words under it. */
@Composable
private fun LoadingBox(modifier: Modifier, ctx: Ctx, said: String) {
    val muted = ctx.tokens.colorAt("color.muted") ?: Color.Gray
    val base = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    val radius = ctx.tokens.lengthAt("radius.card") ?: 12f
    val at by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = -LIGHT,
        targetValue = SWEEP,
        animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(LOADING_HEIGHT).clip(RoundedCornerShape(radius.dp))
                .background(Brush.linearGradient(listOf(base.copy(alpha = 0.35f), base.copy(alpha = 0.8f), base.copy(alpha = 0.35f)), Offset(at, 0f), Offset(at + LIGHT, 0f))),
        )
        if (said.isNotEmpty()) Words(said, ink = LocalInk.current.copy(color = muted))
    }
}

private const val SWEEP_MILLIS = 1_200
private const val SWEEP = 1_600f
private const val LIGHT = 400f
private val LOADING_HEIGHT = 180.dp

/** A heavier weight than [w], for a title in [Ink]. */
internal fun semibold(ink: Ink): Ink = ink.copy(weight = FontWeight.SemiBold)
