@file:Suppress("TooManyFunctions")

package ui.view

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.time.Instant

/**
 * "Other…": the option whose pick shows a text box; the person's words go in its place, and
 * alone (nothing written) it says they picked Other.
 */
public const val OTHER: String = "_other"

/** The most an "Other…" answer holds. */
public const val OTHER_CHARS: Int = 200

/** What a control holds: text, a yes or no (an empty [Text] is not chosen yet), or several picked values. */
public sealed interface Raw {
    public data class Text(val value: String) : Raw

    public data class Flag(val value: Boolean) : Raw

    public data class Many(val values: List<String>) : Raw
}

/** The components that collect a value (the catalog's `field` ones). */
public val FIELD_TYPES: Set<String> = setOf(
    "text_field", "number_field", "date_field", "select", "radio_group", "checkbox", "switch", "multi_select", "choice_group", "gallery",
)

/** Whether a field takes several values. */
public fun ViewNode.isMany(): Boolean = field?.kind == "multi_select" || (type == "choice_group" && (props?.get("multi") as? JsonPrimitive)?.booleanOrNull == true)

/** The name a field's value goes under. */
public val ViewNode.fieldName: String get() = field?.name ?: id

/** A field's first value: its default, or empty (a yes or no starts unchosen, never as no). */
public fun initial(node: ViewNode): Raw {
    val given = node.field?.default
    if (node.isMany()) return Raw.Many((given as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty())
    if (node.field?.kind == "boolean" || node.type == "checkbox" || node.type == "switch") {
        val flag = (given as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        return if (flag == null) Raw.Text("") else Raw.Flag(flag)
    }
    return Raw.Text(if (given == null || given is JsonNull) "" else (given as? JsonPrimitive)?.contentOrNull ?: given.toString())
}

/** The fields under a node, in order (a repeated node's copies each count). */
public fun fieldsIn(node: ViewNode): List<ViewNode> {
    val out = mutableListOf<ViewNode>()
    fun walk(n: ViewNode) {
        if (n.field != null && n.type in FIELD_TYPES) out += n
        n.children?.forEach(::walk)
    }
    walk(node)
    return out
}

private fun Raw?.empty(): Boolean = this == null || (this is Raw.Text && value.isEmpty()) || (this is Raw.Many && values.isEmpty())

/** A value as it is sent: a number for a number, a yes or no, a list for several. Null: empty. */
public fun typed(node: ViewNode, raw: Raw?): JsonElement? {
    if (raw.empty()) return null
    val kind = node.field?.kind
    return when (raw) {
        is Raw.Many -> JsonArray(raw.values.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map(::JsonPrimitive))

        is Raw.Flag -> JsonPrimitive(raw.value)

        is Raw.Text -> {
            val value = raw.value.trim()
            when {
                value.isEmpty() -> null
                kind == "number" || kind == "integer" -> value.toDoubleOrNull()?.let { number(it) } ?: JsonPrimitive(value)
                kind == "boolean" -> JsonPrimitive(value == "true")
                kind == "datetime" -> runCatching { JsonPrimitive(Instant.parse(withZone(value)).toString()) }.getOrDefault(JsonPrimitive(value))
                else -> JsonPrimitive(value)
            }
        }

        null -> null
    }
}

/** A whole number as one (`3`, not `3.0`), as JavaScript's `Number` sends it. */
internal fun number(value: Double): JsonPrimitive = if (value % 1.0 == 0.0 && kotlin.math.abs(value) < EXACT) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

/** The largest whole number a double holds exactly enough to send as one. */
private const val EXACT = 1e15

/** A local date and time (`2026-10-20T09:00`) read as UTC: the device's zone isn't known here. */
private fun withZone(value: String): String {
    val v = value.replace(' ', 'T')
    val zoned = v.endsWith("Z") || Regex("""[+-]\d{2}:?\d{2}$""").containsMatchIn(v.substringAfter('T', ""))
    val seconds = if (Regex("""T\d{2}:\d{2}$""").containsMatchIn(v)) "$v:00" else v
    return if (zoned) seconds else "${seconds}Z"
}

private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")
private val PHONE = Regex("""^\+?[0-9][0-9\s().-]{5,24}$""")
private val DATE = Regex("""^\d{4}-\d{2}-\d{2}""")
private val URL = Regex("""^https?://[^\s/$.?#][^\s]*$""", RegexOption.IGNORE_CASE)

private fun isUrl(value: String): Boolean = URL.matches(value)

/**
 * What is wrong with a field's value, in the reader's words, or null: required, its kind (a
 * number, a whole number, an email, a link, a phone, a date), then each rule with the rule's own
 * message (or the catalog's).
 */
@Suppress("CyclomaticComplexMethod", "ReturnCount", "LongMethod", "ComplexCondition")
public fun problem(node: ViewNode, raw: Raw?, lang: String, words: Catalog? = null): String? {
    val field = node.field ?: return null
    fun say(key: String, n: Any? = null, message: JsonElement? = null): String {
        val own = message?.takeUnless { it is JsonNull || (it is JsonPrimitive && it.contentOrNull.isNullOrEmpty()) }
        return if (own != null) text(own, lang, words) else word(key, lang, n?.let { mapOf("n" to it) }, words)
    }
    if (raw.empty() || (raw is Raw.Text && raw.value == OTHER)) return if (field.required) say("chat.form.required") else null
    val kind = field.kind
    val value = (raw as? Raw.Text)?.value?.trim().orEmpty()
    if (raw is Raw.Text) {
        val number = value.toDoubleOrNull()
        if ((kind == "number" || kind == "integer") && (number == null || !number.isFinite())) return say("chat.form.number")
        if (kind == "integer" && number != null && number % 1.0 != 0.0) return say("chat.form.integer")
        if (kind == "email" && !EMAIL.matches(value)) return say("chat.form.email")
        if (kind == "url" && !isUrl(value)) return say("chat.form.uri")
        if (kind == "phone" && !PHONE.matches(value)) return say("ui.form.phone")
        if ((kind == "date" || kind == "datetime") && !DATE.containsMatchIn(value)) return say("chat.form.date")
    }
    val count = (raw as? Raw.Many)?.values?.size
    for (rule in field.rules.orEmpty()) {
        val n = (rule.value as? JsonPrimitive)?.takeUnless { it is JsonNull }
        val shown: Any? = n?.let { if (it.isString) it.content else it.doubleOrNull?.let(::number)?.content ?: it.content }
        val num = n?.contentOrNull?.toDoubleOrNull() ?: Double.NaN
        val at = value.toDoubleOrNull() ?: Double.NaN
        val length = value.codePointCount()
        when (rule.kind) {
            "min" -> if (at < num) return say("chat.form.min", shown, rule.message)

            "max" -> if (at > num) return say("chat.form.max", shown, rule.message)

            "min_length" -> if (length < num) return say("chat.form.min_length", shown, rule.message)

            "max_length" -> if (length > num) return say("chat.form.max_length", shown, rule.message)

            "pattern" -> {
                // A pattern this platform can't read checks nothing here; the server checks it again.
                val pattern = runCatching { Regex("^(?:${n?.content})$") }.getOrNull()
                if (pattern != null && !pattern.matches(value)) return say("ui.form.pattern", null, rule.message)
            }

            "email" -> if (!EMAIL.matches(value)) return say("chat.form.email", null, rule.message)

            "url" -> if (!isUrl(value)) return say("chat.form.uri", null, rule.message)

            "phone" -> if (!PHONE.matches(value)) return say("ui.form.phone", null, rule.message)

            "min_items" -> if (count != null && count < num) return say("chat.form.min_items", shown, rule.message)

            "max_items" -> if (count != null && count > num) return say("chat.form.max_items", shown, rule.message)
        }
    }
    return null
}

/** Characters as people count them (an emoji is one), as the web's `[...value].length`. */
private fun String.codePointCount(): Int {
    var n = 0
    var i = 0
    while (i < length) {
        i += if (this[i].isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) 2 else 1
        n += 1
    }
    return n
}

/** A [JsonElement] as the text it reads as. */
internal fun JsonElement?.plain(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> contentOrNull.orEmpty()
    else -> toString()
}

/** A [JsonElement] as a number, when it is one. */
internal fun JsonElement?.numberOrNull(): Double? = (this as? JsonPrimitive)?.takeUnless { it.isString && it.content.isEmpty() }?.doubleOrNull
