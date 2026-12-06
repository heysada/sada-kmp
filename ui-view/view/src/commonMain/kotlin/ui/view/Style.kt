package ui.view

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** A node's style: each key the same on every platform (`background`, `padding`, …). */
public typealias Style = Map<String, JsonElement>

/** The states a node is restyled in, in the order they apply (a later one wins). */
public val STATES: List<String> = listOf("hover", "pressed", "focus", "disabled", "selected", "invalid", "busy")

/** A node's props, style and states: the component's defaults, its variant's, then its own. */
internal data class Look(val props: JsonObject, val style: Style, val states: Map<String, Style>) {
    /** The style in the states that hold now, each over the last. */
    fun at(on: Set<String>): Style {
        if (on.isEmpty()) return style
        var out = style
        for (s in STATES) if (s in on) states[s]?.let { out = out + it }
        return out
    }
}

/** Four logical sides (top, end, bottom, start) in dp. */
@Immutable
internal data class Sides(val top: Float, val end: Float, val bottom: Float, val start: Float) {
    val uniform: Boolean get() = top == end && end == bottom && bottom == start
    val any: Boolean get() = top > 0 || end > 0 || bottom > 0 || start > 0

    companion object {
        val Zero = Sides(0f, 0f, 0f, 0f)
    }
}

/** How a box is sized along one axis: as its content, as the room, or a length. */
internal sealed interface Size {
    data object Wrap : Size

    data object Fill : Size

    data class Fixed(val dp: Float) : Size

    /** A share of the parent's room (`85%`). */
    data class Share(val fraction: Float) : Size
}

/** The text a node and what is inside it are written in (CSS inherits these). */
@Immutable
internal data class Ink(
    val color: Color = Color.Unspecified,
    val size: TextUnit = 14.sp,
    val weight: FontWeight = FontWeight.Normal,
    val family: FontFamily = FontFamily.Default,
    val lineHeight: Float = 1.5f,
    val letterSpacing: TextUnit = TextUnit.Unspecified,
    val align: TextAlign = TextAlign.Start,
    val transform: String? = null,
    val decoration: TextDecoration? = null,
    val nowrap: Boolean = false,
) {
    fun style(): TextStyle = TextStyle(
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = family,
        lineHeight = if (size.isSpecified) (size.value * lineHeight).sp else lineHeight.em,
        letterSpacing = letterSpacing,
        textAlign = align,
        textDecoration = decoration,
        // CSS's half-leading: the line height is shared above and below every line, the first and the last too.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    fun cased(text: String): String = when (transform) {
        "uppercase" -> text.uppercase()
        "lowercase" -> text.lowercase()
        "capitalize" -> text.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        else -> text
    }
}

internal val LocalInk = staticCompositionLocalOf { Ink() }

private const val START = 3
private const val PERCENT = 100f
private const val HEAVIEST = 1000

/** A style read through a mode's tokens. */
@Suppress("TooManyFunctions")
internal class Read(private val tokens: Tokens, private val style: Style, private val fonts: (String) -> FontFamily?) {
    operator fun contains(key: String): Boolean = style[key] != null

    fun color(key: String): Color? = style[key]?.let(tokens::color)

    fun length(key: String): Float? = style[key]?.let(tokens::length)

    fun number(key: String): Double? = style[key]?.let(tokens::number)

    fun string(key: String): String? = style[key]?.let(tokens::string)

    /** Sides as one value or four (top, end, bottom, start). */
    fun sides(key: String): Sides? {
        val v = style[key] ?: return null
        if (v is JsonArray) {
            val l = v.map { tokens.length(it) ?: 0f }
            return Sides(l.getOrElse(0) { 0f }, l.getOrElse(1) { 0f }, l.getOrElse(2) { 0f }, l.getOrElse(START) { 0f })
        }
        val one = tokens.length(v) ?: return null
        return Sides(one, one, one, one)
    }

    /** Corners as one value or four (start-start, start-end, end-end, end-start). */
    fun corners(): Sides? = sides("radius")

    fun size(key: String): Size? {
        val v = style[key] ?: return null
        val word = tokens.string(v)
        return when {
            word == "wrap" -> Size.Wrap
            word == "fill" -> Size.Fill
            word != null && word.endsWith("%") -> word.dropLast(1).toFloatOrNull()?.let { Size.Share(it / PERCENT) }
            else -> tokens.length(v)?.let { Size.Fixed(it) }
        }
    }

    fun ink(over: Ink): Ink {
        var ink = over
        color("foreground")?.let { ink = ink.copy(color = it) }
        length("font_size")?.let { ink = ink.copy(size = it.sp) }
        number("font_weight")?.let { ink = ink.copy(weight = FontWeight(it.toInt().coerceIn(1, HEAVIEST))) }
        string("font_family")?.let { ink = ink.copy(family = family(it)) }
        number("line_height")?.let { ink = ink.copy(lineHeight = it.toFloat()) }
        length("letter_spacing")?.let { ink = ink.copy(letterSpacing = it.sp) }
        string("text_align")?.let { ink = ink.copy(align = align(it)) }
        string("text_transform")?.let { ink = ink.copy(transform = it) }
        string("text_decoration")?.let { ink = ink.copy(decoration = decoration(it)) }
        string("white_space")?.let { ink = ink.copy(nowrap = it == "nowrap") }
        return ink
    }

    private fun family(name: String): FontFamily = fonts(name) ?: when (name.lowercase()) {
        "ui-monospace", "monospace" -> FontFamily.Monospace
        "serif" -> FontFamily.Serif
        else -> FontFamily.Default
    }

    private fun align(v: String): TextAlign = when (v) {
        "center" -> TextAlign.Center
        "end" -> TextAlign.End
        "justify" -> TextAlign.Justify
        else -> TextAlign.Start
    }

    private fun decoration(v: String): TextDecoration? = when (v) {
        "underline" -> TextDecoration.Underline
        "line_through" -> TextDecoration.LineThrough
        else -> null
    }
}

private val ELEVATION = listOf(0f, 1.5f, 4f, 8f, 14f, 22f)

/**
 * A node's box from its style: its size limits, opacity, shadow, background and border (each
 * side its own width, the corners their own radius), then its padding. Sizes along the parent's
 * axis are the layout's ([Place]); the rest are here.
 */
@Suppress("CyclomaticComplexMethod", "ComplexCondition")
internal fun Modifier.box(read: Read, background: Boolean = true, pad: Boolean = true): Modifier {
    var m = this
    read.size("min_width")?.let { if (it is Size.Fixed) m = m.widthIn(min = it.dp.dp) }
    read.size("min_height")?.let { if (it is Size.Fixed) m = m.heightIn(min = it.dp.dp) }
    read.size("max_width")?.let {
        if (it is Size.Fixed) m = m.widthIn(max = it.dp.dp)
        if (it is Size.Share) m = m.maxWidthShare(it.fraction)
    }
    read.size("max_height")?.let { if (it is Size.Fixed) m = m.heightIn(max = it.dp.dp) }
    read.number("opacity")?.let { m = m.alpha(it.toFloat().coerceIn(0f, 1f)) }
    val corners = read.corners() ?: Sides.Zero
    val shape = RoundedCornerShape(corners.top.dp, corners.end.dp, corners.bottom.dp, corners.start.dp)
    read.number("elevation")?.let { level -> ELEVATION.getOrNull(level.toInt())?.takeIf { it > 0 }?.let { m = m.shadow(it.dp, shape, clip = false) } }
    val outline = read.length("outline_width")
    val outlineColor = read.color("outline_color")
    if (outline != null && outline > 0 && outlineColor != null) {
        val offset = read.length("outline_offset") ?: 0f
        m = m.drawBehind {
            val grow = (offset + outline / 2).dp.toPx()
            val rr = roundRect(corners, layoutDirection, -grow, -grow, size.width + grow, size.height + grow, density, grow)
            drawPath(Path().apply { addRoundRect(rr) }, outlineColor, style = Stroke(outline.dp.toPx()))
        }
    }
    val fill = if (background) read.color("background") else null
    val widths = read.sides("border_width") ?: Sides.Zero
    val borderColor = read.color("border_color")
    if ((fill != null && fill.alpha > 0f) || (widths.any && borderColor != null)) {
        m = m.drawBehind {
            val outer = Path().apply { addRoundRect(roundRect(corners, layoutDirection, 0f, 0f, size.width, size.height, density, 0f)) }
            if (fill != null && fill.alpha > 0f) drawPath(outer, fill)
            if (widths.any && borderColor != null) {
                val rtl = layoutDirection == LayoutDirection.Rtl
                val left = (if (rtl) widths.end else widths.start).dp.toPx()
                val right = (if (rtl) widths.start else widths.end).dp.toPx()
                val top = widths.top.dp.toPx()
                val bottom = widths.bottom.dp.toPx()
                val inner = Path().apply {
                    addRoundRect(innerRect(roundRect(corners, layoutDirection, 0f, 0f, size.width, size.height, density, 0f), left, top, right, bottom))
                }
                drawPath(Path.combine(PathOperation.Difference, outer, inner), borderColor)
            }
        }
    }
    // The border is drawn inside the box, as CSS's border box: the padding starts past it.
    if (pad) {
        val p = read.sides("padding") ?: Sides.Zero
        m = m.padding(PaddingValues(start = (p.start + widths.start).dp, top = (p.top + widths.top).dp, end = (p.end + widths.end).dp, bottom = (p.bottom + widths.bottom).dp))
    } else if (widths.any) {
        m = m.padding(PaddingValues(start = widths.start.dp, top = widths.top.dp, end = widths.end.dp, bottom = widths.bottom.dp))
    }
    return m
}

/** A box's rounded rectangle, its logical corners placed for the reading direction. */
private fun roundRect(c: Sides, dir: LayoutDirection, l: Float, t: Float, r: Float, b: Float, density: Float, grow: Float): RoundRect {
    val rtl = dir == LayoutDirection.Rtl
    fun rad(dp: Float) = if (dp <= 0f) CornerRadius.Zero else (dp * density + grow).let { CornerRadius(it, it) }
    val ts = rad(c.top)
    val te = rad(c.end)
    val be = rad(c.bottom)
    val bs = rad(c.start)
    val rect = RoundRect(
        left = l,
        top = t,
        right = r,
        bottom = b,
        topLeftCornerRadius = if (rtl) te else ts,
        topRightCornerRadius = if (rtl) ts else te,
        bottomRightCornerRadius = if (rtl) bs else be,
        bottomLeftCornerRadius = if (rtl) be else bs,
    )
    return clamp(rect)
}

/** Radii larger than the box are scaled down together, as CSS does (a pill's 999). */
private fun clamp(r: RoundRect): RoundRect {
    val w = r.width
    val h = r.height
    if (w <= 0f || h <= 0f) return r
    val f = listOf(
        w / (r.topLeftCornerRadius.x + r.topRightCornerRadius.x),
        w / (r.bottomLeftCornerRadius.x + r.bottomRightCornerRadius.x),
        h / (r.topLeftCornerRadius.y + r.bottomLeftCornerRadius.y),
        h / (r.topRightCornerRadius.y + r.bottomRightCornerRadius.y),
    ).filter { it.isFinite() }.minOrNull()?.coerceAtMost(1f) ?: 1f
    if (f >= 1f) return r
    fun s(c: CornerRadius) = CornerRadius(c.x * f, c.y * f)
    return RoundRect(r.left, r.top, r.right, r.bottom, s(r.topLeftCornerRadius), s(r.topRightCornerRadius), s(r.bottomRightCornerRadius), s(r.bottomLeftCornerRadius))
}

/** The rectangle inside a border: each side in by its width, each corner's radius less by its sides'. */
private fun innerRect(o: RoundRect, l: Float, t: Float, r: Float, b: Float): RoundRect {
    fun c(c: CornerRadius, x: Float, y: Float) = CornerRadius((c.x - x).coerceAtLeast(0f), (c.y - y).coerceAtLeast(0f))
    return RoundRect(
        o.left + l,
        o.top + t,
        o.right - r,
        o.bottom - b,
        c(o.topLeftCornerRadius, l, t),
        c(o.topRightCornerRadius, r, t),
        c(o.bottomRightCornerRadius, r, b),
        c(o.bottomLeftCornerRadius, l, b),
    )
}

/** At most [fraction] of the room the parent gives. */
internal fun Modifier.maxWidthShare(fraction: Float): Modifier = layout { measurable, c ->
    val most = if (c.hasBoundedWidth) (c.maxWidth * fraction).toInt() else c.maxWidth
    val p = measurable.measure(c.copy(minWidth = minOf(c.minWidth, most), maxWidth = most))
    layout(p.width, p.height) { p.placeRelative(0, 0) }
}

/** A gap in dp, or none. */
internal fun Read.gap(): Dp = (length("gap") ?: 0f).dp
