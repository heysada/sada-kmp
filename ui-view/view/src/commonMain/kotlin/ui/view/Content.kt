package ui.view

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

private val ISO_TIME = Regex("""^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})$""")

/** A working glyph: a ring with a gap, turning. */
@Composable
internal fun Spin(color: Color, size: Dp) {
    val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart))
    Box(
        Modifier.size(size).rotate(turn).drawBehind {
            val w = 1.5.dp.toPx()
            drawArc(color.copy(alpha = color.alpha * 0.75f), -90f, 270f, false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w))
        },
    )
}

/** The corner button that opens a picture full size. */
@Composable
internal fun ExpandButton(ctx: Ctx, pictures: List<UiPicture>, index: Int, modifier: Modifier = Modifier) {
    val label = ctx.w("ui.image.open")
    Box(
        modifier.padding(6.dp).size(28.dp).clip(RoundedCornerShape(8.dp)).drawBehind { drawRect(Color.Black.copy(alpha = 0.55f)) }
            .clickable(role = Role.Button) { ctx.onExpand(pictures, index) }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { UiIcon("expand", Color.White, 15.dp) }
}

@Composable
internal fun ImageNode(node: ViewNode, place: Place, ctx: Ctx, pictures: List<UiPicture>? = null, index: Int = 0) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val src = ctx.resolve(look.props.str("url").orEmpty())
    val alt = ctx.say(look.props["alt"])
    val w = ctx.tokens.length(look.props["width"])
    val h = ctx.tokens.length(look.props["height"])
    // A fixed width and height, as props or as style (a ring's picture): the picture fills that box.
    val sized = (w != null && h != null) || (read.size("width") is Size.Fixed && read.size("height") is Size.Fixed)
    val crop = look.props.str("fit") == "crop" || sized
    val corners = read.corners() ?: Sides.Zero
    val shape = RoundedCornerShape(corners.top.dp, corners.end.dp, corners.bottom.dp, corners.start.dp)
    val all = pictures ?: listOf(UiPicture(src, alt))
    // `expandable: false` (a story's page): no full-size view, and no tap taken from what holds it
    // (a pager's sides).
    val expandable = look.props["expandable"] != JsonPrimitive(false)
    // A shape (`aspect_ratio`) sizes the picture's box from its width, as the other renderers do.
    val ratio = read.number("aspect_ratio")?.toFloat()?.takeIf { it > 0f && !sized }
    var m = Modifier.tagged(node).sized(read, place, node.type)
    if (w != null) m = m.width(w.dp)
    if (h != null) m = m.height(h.dp)
    if (ratio != null) m = m.aspectRatio(ratio)
    Box(m.box(read, background = false).clip(shape)) {
        AsyncImage(
            model = src,
            contentDescription = alt,
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            modifier = when {
                sized || ratio != null -> Modifier.matchParentSize()

                // A cropped picture with a height and no width is a strip: it fills the width it is
                // given (a story's page, a header), whatever the picture's own shape.
                crop && h != null && w == null -> Modifier.fillMaxWidth().height(h.dp)

                else -> Modifier.widthIn(max = 320.dp)
            }.then(if (expandable) Modifier.clickable { ctx.onExpand(all, index) } else Modifier),
        )
        if (expandable) ExpandButton(ctx, all, index, Modifier.align(Alignment.TopEnd))
    }
}

/** A record's value as people read it: a web address as its host (a link), an ISO time in their locale; anything else as it came. */
@Composable
private fun Value(value: JsonElement?, href: String?, ctx: Ctx, ink: Ink) {
    val said = ctx.say(value)
    val web = said.startsWith("https:") || said.startsWith("http:")
    val link = safeHref(href ?: if (web) said else "")
    if (link != null) {
        val shown = if (href != null) said else hostOf(link) ?: said
        val color = ctx.tokens.colorAt("color.primary") ?: ink.color
        Words(shown, Modifier.clickable(role = Role.Button) { ctx.onLink(link) }, ink.copy(color = color, decoration = TextDecoration.Underline))
        return
    }
    Words(timeOrSelf(said, ctx.locale, "datetime"), ink = ink)
}

private fun timeOrSelf(said: String, locale: String, format: String): String {
    if (!ISO_TIME.matches(said)) return said
    val at = runCatching { Instant.parse(said.replaceFirst(' ', 'T')) }.getOrNull() ?: return said
    return formatTime(at, locale, format)
}

@Composable
internal fun Kv(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style - "gap")
    val gap = ctx.tokens.length(look.style["gap"]) ?: 4f
    val ink = read.ink(LocalInk.current)
    val items = (look.props["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val muted = ctx.tokens.colorAt("color.muted") ?: ink.color
    val min = ctx.tokens.lengthAt("component.kv.label_min") ?: 88f
    val max = ctx.tokens.lengthAt("component.kv.label_max") ?: 200f
    val columnGap = ctx.tokens.lengthAt("component.kv.column_gap") ?: 16f
    Column(Modifier.tagged(node).sized(read, place, node.type).box(read), verticalArrangement = Arrangement.spacedBy(gap.dp)) {
        for (item in items) {
            LabelRow({ room -> (room * 0.34f).coerceIn(min, max) }, columnGap.dp) {
                Words(ctx.say(item["label"]), ink = ink.copy(color = muted))
                Box { Value(item["value"], item.str("href"), ctx, ink.copy(weight = FontWeight.SemiBold)) }
            }
        }
    }
}

@Composable
internal fun Table(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style - "padding" - "border_color")
    val cellPad = ctx.read(look.style).sides("padding") ?: Sides(6f, 10f, 6f, 10f)
    val line = ctx.read(look.style).color("border_color") ?: Color.LightGray
    val ink = read.ink(LocalInk.current)
    val muted = ctx.tokens.colorAt("color.muted") ?: ink.color
    val columns = (look.props["columns"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val rows = (look.props["rows"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val pad = Modifier.padding(start = cellPad.start.dp, top = cellPad.top.dp, end = cellPad.end.dp, bottom = cellPad.bottom.dp)
    val rule = Modifier.drawBehind {
        val y = size.height - 0.5.dp.toPx()
        drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }
    TableLayout(columns.size, Modifier.tagged(node).sized(read, place, node.type).box(read)) {
        for (c in columns) Box(rule.then(pad)) { Words(ctx.say(c["label"]), ink = ink.copy(color = muted, weight = FontWeight.SemiBold)) }
        for (r in rows) for (c in columns) Box(rule.then(pad)) { Value(r[c.str("key").orEmpty()], null, ctx, ink) }
    }
}

/**
 * Cells in rows of [columns], each column as wide as its widest cell, and the room left shared
 * out by those widths (as a table of `inline-size: 100%` does); wider than the room, each column
 * gives up its share and its words wrap.
 */
@Composable
private fun TableLayout(columns: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        if (columns == 0) return@Layout layout(0, 0) {}
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val widths = IntArray(columns)
        measurables.forEachIndexed { i, m -> widths[i % columns] = maxOf(widths[i % columns], m.maxIntrinsicWidth(Constraints.Infinity)) }
        val total = widths.sum().coerceAtLeast(1)
        if (total > room) {
            for (i in 0 until columns) widths[i] = (widths[i].toLong() * room / total).toInt()
        } else if (total < room && room != Int.MAX_VALUE) {
            val extra = room - total
            var given = 0
            for (i in 0 until columns) {
                val share = if (i == columns - 1) extra - given else extra * widths[i] / total
                widths[i] += share
                given += share
            }
        }
        val rowCount = (measurables.size + columns - 1) / columns
        val heights = IntArray(rowCount) { r -> (0 until columns).maxOf { c -> measurables.getOrNull(r * columns + c)?.maxIntrinsicHeight(widths[c]) ?: 0 } }
        // Each cell takes its row's height, so the rules line up.
        val cells = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(widths[i % columns], heights[i / columns])) }
        val width = widths.sum()
        layout(width, heights.sum()) {
            var y = 0
            for (r in 0 until rowCount) {
                var x = 0
                for (c in 0 until columns) {
                    cells.getOrNull(r * columns + c)?.placeRelative(x, y)
                    x += widths[c]
                }
                y += heights[r]
            }
        }
    }
}

@Composable
internal fun Gallery(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val name = node.fieldName
    val many = node.isMany()
    val items = (look.props["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val gap = ctx.tokens.length(look.style["gap"]) ?: 8f
    val min = ctx.tokens.length(look.props["tile_min"]) ?: 96f
    val held = ctx.state.values[name]
    val picked = when (held) {
        is Raw.Many -> held.values
        is Raw.Text -> listOfNotNull(held.value.takeIf { it.isNotEmpty() })
        else -> emptyList()
    }
    val pictures = items.mapIndexed { i, item -> UiPicture(ctx.resolve(item.str("url").orEmpty()), ctx.say(item["alt"]).ifEmpty { "${ctx.w("chat.part.pictures")} ${i + 1}" }) }
    val primary = ctx.tokens.colorAt("color.primary") ?: Color.Blue
    val onPrimary = ctx.tokens.colorAt("color.on_primary") ?: Color.White
    val tick = ctx.tokens.lengthAt("component.tile.tick_size") ?: 20f
    TileGrid(min.dp, gap.dp, Modifier.tagged(node).sized(ctx.read(emptyMap()), place, node.type)) {
        items.forEachIndexed { i, item ->
            val id = item.str("id").orEmpty()
            val on = id in picked
            val read = ctx.read(
                look.at(
                    buildSet {
                        if (on) add("selected")
                        if (ctx.locked) add("disabled")
                    },
                ) - "gap",
            )
            Box {
                Box(
                    Modifier.fillMaxWidth().aspectRatio((read.number("aspect_ratio") ?: 1.0).toFloat()).box(read).clip(RoundedCornerShape((read.corners()?.top ?: 0f).dp))
                        .clickable(enabled = !ctx.locked, role = Role.Checkbox) {
                            ctx.state.set(name, if (many) Raw.Many(if (on) picked - id else picked + id) else Raw.Text(id))
                        }
                        .semantics {
                            contentDescription = pictures[i].alt
                            selected = on
                        },
                ) {
                    AsyncImage(pictures[i].src, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    if (on) {
                        Box(
                            Modifier.padding(4.dp).size(tick.dp).clip(RoundedCornerShape(50)).drawBehind { drawRect(primary) }.align(Alignment.TopStart),
                            contentAlignment = Alignment.Center,
                        ) { UiIcon("check", onPrimary, 12.dp, stroke = 3f) }
                    }
                }
                ExpandButton(ctx, pictures, i, Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

@Composable
internal fun CopyBlock(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val ink = read.ink(LocalInk.current)
    val lang = look.props.str("lang").orEmpty()
    val copied = node.id in ctx.state.copied
    val muted = ctx.tokens.colorAt("color.muted") ?: ink.color
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            ctx.state.copied.remove(node.id)
        }
    }
    val button = ctx.look(ViewNode(id = "${node.id}~copy", type = "button", props = JsonObject(mapOf("size" to JsonPrimitive("small")))))
    val bRead = ctx.read(button.style)
    val bInk = bRead.ink(LocalInk.current.copy(color = muted))
    Box(Modifier.tagged(node).sized(read, place, node.type)) {
        val body = if (lang.isEmpty()) ink.copy(family = LocalInk.current.family, size = LocalInk.current.size) else ink
        Box(Modifier.fillMaxWidth().box(read)) {
            CompositionLocalProvider(LocalLayoutDirection provides if (lang.isEmpty()) LocalLayoutDirection.current else LayoutDirection.Ltr) {
                Words(look.props.str("text").orEmpty(), ink = body)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(lang, Modifier.weight(1f), ink = LocalInk.current.copy(color = muted, size = LocalInk.current.size * 0.85f))
            Row(
                Modifier.box(bRead).clickable(role = Role.Button) {
                    ctx.press(
                        if (node.action !=
                            null
                        ) {
                            node
                        } else {
                            node.copy(action = Action(kind = "copy"))
                        },
                        place,
                    )
                }.tagged(ViewNode("${node.id}~copy", "button")),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UiIcon(if (copied) "check" else "copy", bInk.color, 16.dp)
                Words(ctx.say(if (copied) look.props["copied_label"] else look.props["copy_label"]), ink = bInk)
            }
        }
    }
}

@Composable
internal fun StepNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val status = look.props.str("status") ?: "pending"
    val circle = look.props.str("glyph") == "circle"
    val ink = read.ink(LocalInk.current)
    val titleInk = if (status == "running" && node.style?.get("foreground") == null) ink.copy(color = ctx.tokens.colorAt("component.step.running_foreground") ?: ink.color) else ink
    val failed = ctx.tokens.colorAt("component.step.failed_icon") ?: ctx.tokens.colorAt("color.danger") ?: ink.color
    val glyphColor = if (status == "failed") failed else ink.color
    val em = ink.size.value
    val box = if (circle) (ctx.tokens.lengthAt("component.plan.tick_size") ?: 14f) else em
    Row(
        Modifier.tagged(node).sized(read, place, node.type).box(read).semantics { contentDescription = ctx.w("chat.tool.${if (status == "pending") "running" else status}") },
        horizontalArrangement = Arrangement.spacedBy(read.gap()),
    ) {
        Box(
            Modifier.offset(y = (em * 0.2f).dp).size(box.dp).let {
                if (circle) it.drawBehind { drawCircle(glyphColor, style = Stroke(1.5.dp.toPx()), radius = size.minDimension / 2 - 0.75.dp.toPx()) } else it
            },
            contentAlignment = Alignment.Center,
        ) {
            val inner = (if (circle) box * 0.7f else em * 0.95f).dp
            when (status) {
                "done" -> UiIcon("check", glyphColor, inner, stroke = 2.4f)
                "failed" -> UiIcon("close", glyphColor, inner, stroke = 2.4f)
                "running" -> Spin(glyphColor, (em * 0.85f).dp)
            }
        }
        Words(ctx.say(look.props["title"]), Modifier.weight(1f, fill = false), titleInk)
    }
}

/**
 * Its summary, and its children under it once opened: open as `open` says when drawn, and again
 * whenever `open` changes; a tap on the summary opens or closes it in between.
 */
@Composable
internal fun DisclosureNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val ink = read.ink(LocalInk.current)
    val children = node.children.orEmpty()
    val given = look.props.bool("open")
    var open by remember(node.id) { mutableStateOf(given) }
    LaunchedEffect(given) { open = given }
    CompositionLocalProvider(LocalInk provides ink) {
        Column(Modifier.tagged(node).sized(read, place, node.type).box(read), verticalArrangement = Arrangement.spacedBy(read.gap())) {
            Row(
                Modifier.clickable(enabled = children.isNotEmpty()) { open = !open },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Words(ctx.say(look.props["summary"]), Modifier.weight(1f, fill = false), ink)
                if (children.isNotEmpty()) {
                    val side = (ink.size.value * 0.95f).dp
                    if (open) UiIcon("chevron_end", ink.color, side, Modifier.rotate(90f)) else UiIcon("chevron_end", ink.color, side, mirror = true)
                }
            }
            if (open && children.isNotEmpty()) {
                Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(read.gap())) {
                    val inner = place.copy(axis = Axis.Column, weight = { w -> Modifier.weight(w) }, stretch = true, flow = false, fillHeight = false)
                    for (c in children) Node(c, inner, ctx)
                }
            }
        }
    }
}

@Composable
internal fun SpinnerNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val size = ctx.tokens.length(look.props["size"]) ?: 16f
    val width = read.sides("border_width")?.top ?: 2f
    val track = read.color("border_color") ?: Color.LightGray
    val color = read.color("foreground") ?: LocalInk.current.color
    val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart))
    Box(
        Modifier.tagged(node).sized(read, place, node.type).size(size.dp).semantics { contentDescription = "progress" }.drawBehind {
            val w = width.dp.toPx()
            drawCircle(track, radius = this.size.minDimension / 2 - w / 2, style = Stroke(w))
        }.rotate(turn).drawBehind {
            val w = width.dp.toPx()
            drawArc(color, -135f, 90f, false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w))
        },
    )
}

@Composable
internal fun TimeNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val raw = look.props.str("value").orEmpty()
    val at = runCatching { Instant.parse(raw) }.getOrNull()
    val said = if (at == null) raw else formatTime(at, ctx.locale, look.props.str("format") ?: "datetime")
    val words = if (look.props["text"] != null) ctx.say(look.props["text"], mapOf("time" to said)) else said
    Words(words, Modifier.tagged(node).sized(read, place, node.type).box(read), read.ink(LocalInk.current))
}
