package ui.view

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Words over the renderer's own, by language then key. */
public typealias Catalog = Map<String, Map<String, String>>

/**
 * The renderer's own words: what the catalog's defaults name by key (a select's "Choose…", a
 * stepper's "Step {i} of {n}"), and the device's checks. Most come from the design seed's
 * catalogs; [OWN] holds the few the seed has no key for.
 */
private val OWN: Catalog = mapOf(
    "en" to mapOf(
        "ui.form.phone" to "Enter a phone number.",
        "ui.form.pattern" to "Check this value.",
        "ui.image.open" to "Open full size",
        "ui.unknown" to "This part can't be shown here.",
        "ui.pager.page" to "Page {n} of {of}",
        "ui.wheel.spin" to "Spin",
        "ui.scratch.reveal" to "Scratch to reveal",
    ),
    "ar" to mapOf(
        "ui.form.phone" to "أدخل رقم هاتف.",
        "ui.form.pattern" to "تحقّق من هذه القيمة.",
        "ui.image.open" to "فتح بالحجم الكامل",
        "ui.unknown" to "لا يمكن عرض هذا الجزء هنا.",
        "ui.pager.page" to "الصفحة {n} من {of}",
        "ui.wheel.spin" to "أدِر",
        "ui.scratch.reveal" to "اكشط لتكشف",
    ),
)

private val SEED: Catalog by lazy {
    ViewJson.parseToJsonElement(SEED_WORDS_JSON).jsonObject.mapValues { (_, words) ->
        words.jsonObject.mapValues { it.value.jsonPrimitive.content }
    }
}

private val NAME = Regex("""\{([a-zA-Z_][a-zA-Z0-9_]*)\}""")

private fun base(lang: String): String = lang.substringBefore('-')

/** `{name}` filled from [args]; a name not given stays as written. */
public fun format(text: String, args: Map<String, Any?> = emptyMap()): String =
    NAME.replace(text) { m -> if (m.groupValues[1] in args) args[m.groupValues[1]].toString() else m.value }

/** A key's words in [lang] (then its base, then English), from [extra], the seed, then the renderer's own. */
public fun word(key: String, lang: String, args: Map<String, Any?>? = null, extra: Catalog? = null): String {
    for (choice in listOf(lang, base(lang), "en")) {
        val text = extra?.get(choice)?.get(key) ?: SEED[choice]?.get(key) ?: OWN[choice]?.get(key)
        if (text != null) return format(text, args.orEmpty())
    }
    return key
}

/** Words of any form as text: plain, a language map (`$t`), or a catalog key (`$key`). */
public fun text(value: JsonElement?, lang: String, extra: Catalog? = null): String = when (value) {
    null, JsonNull -> ""

    is JsonPrimitive -> value.contentOrNull.orEmpty()

    is JsonObject -> {
        val map = value["\$t"] as? JsonObject
        val key = (value["\$key"] as? JsonPrimitive)?.contentOrNull
        when {
            map != null -> listOf(lang, base(lang), "en").firstNotNullOfOrNull { (map[it] as? JsonPrimitive)?.contentOrNull }
                ?: map.values.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

            key != null -> word(key, lang, (value["\$args"] as? JsonObject)?.mapValues { plainOf(it.value) }, extra)

            else -> value.toString()
        }
    }

    else -> value.toString()
}

private fun plainOf(value: JsonElement): Any? = (value as? JsonPrimitive)?.contentOrNull ?: value.toString()

private val RTL = setOf("ar", "fa", "he", "ur", "ps", "ckb", "dv", "yi")

/** Whether a language reads right to left. */
public fun isRtl(lang: String): Boolean = base(lang) in RTL
