package ui.view

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToInt

private val REF = Regex("""^\{([a-z0-9_-]+(?:\.[a-z0-9_-]+)*)\}$""")

/** The token a value names (`{color.primary}`), or null for a plain value. */
public fun refOf(value: JsonElement?): String? {
    val p = value as? JsonPrimitive ?: return null
    if (!p.isString) return null
    return REF.find(p.content)?.groupValues?.get(1)
}

/** A mode's tokens, read by the view's nodes. */
public class Tokens internal constructor(private val values: Map<String, JsonPrimitive>) {
    public operator fun contains(path: String): Boolean = path in values

    public operator fun get(path: String): JsonPrimitive? = values[path]

    /** [value] with a token reference read: the token's value, or the value as written. */
    public fun resolve(value: JsonElement?): JsonElement? {
        val ref = refOf(value) ?: return value
        return values[ref]
    }

    /** A colour: a token's, or one written as `#rgb`, `#rrggbb`, `#rrggbbaa`; null for none (`currentColor`). */
    public fun color(value: JsonElement?): Color? = parseColor(resolve(value).plain())

    /** A length in logical pixels: a number, or a token holding one. */
    public fun length(value: JsonElement?): Float? = (resolve(value) as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

    /** A number without a unit (a weight, an opacity), or a token holding one. */
    public fun number(value: JsonElement?): Double? = (resolve(value) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

    /** Words or a name: a token's, or the value as written. */
    public fun string(value: JsonElement?): String? = (resolve(value) as? JsonPrimitive)?.contentOrNull

    /** The colour token at [path]. */
    public fun colorAt(path: String): Color? = values[path]?.contentOrNull?.let(::parseColor)

    /** The length token at [path], in logical pixels. */
    public fun lengthAt(path: String): Float? = values[path]?.contentOrNull?.toFloatOrNull()

    /** The number token at [path]. */
    public fun numberAt(path: String): Double? = values[path]?.contentOrNull?.toDoubleOrNull()

    /** The token at [path] as words (a font's name). */
    public fun stringAt(path: String): String? = values[path]?.contentOrNull

    public companion object {
        /** [mode]'s tokens of [bundle]. */
        public fun of(bundle: Bundle, mode: Mode): Tokens = Tokens(bundle.tokens[mode.key] ?: bundle.tokens["light"].orEmpty())
    }
}

private const val CHANNEL = 255f
private const val HEX = 16
private const val RGB = 6
private const val OPAQUE = 0xFF000000

/** A colour as `#rrggbb`, or `#rrggbbaa` when it isn't opaque. */
public fun hex(color: Color): String {
    fun two(x: Float) = (x * CHANNEL).roundToInt().coerceIn(0, CHANNEL.toInt()).toString(HEX).padStart(2, '0')
    val rgb = "#${two(color.red)}${two(color.green)}${two(color.blue)}"
    return if (color.alpha >= 1f) rgb else rgb + two(color.alpha)
}

/** `#rgb`, `#rrggbb`, `#rrggbbaa` or `transparent`; anything else is no colour. */
public fun parseColor(value: String): Color? {
    val v = value.trim()
    if (v.equals("transparent", ignoreCase = true)) return Color.Transparent
    if (!v.startsWith("#")) return null
    val h = v.drop(1)
    val full = when (h.length) {
        3, 4 -> h.map { "$it$it" }.joinToString("")
        6, 8 -> h
        else -> return null
    }
    val n = full.toLongOrNull(16) ?: return null
    return if (full.length == RGB) {
        Color(OPAQUE or n)
    } else {
        Color(red = ((n shr 24) and 0xFF) / 255f, green = ((n shr 16) and 0xFF) / 255f, blue = ((n shr 8) and 0xFF) / 255f, alpha = (n and 0xFF) / 255f)
    }
}
