package com.heysada.sanad

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The ways into Support besides the host's own button, as the standard support SDKs have them
// (Instabug's invocation events, Shake's, Intercom's launcher): a shake, the user taking a
// screenshot, and a floating launcher, each switched on by the host at configure time; and a
// contextual open (a topic and the app's own key/values) so a failure opens support already filled
// in. The logic every platform shares is here and pure; Android and iOS feed it their sensors.

/** What a shake opens: a small chooser (report a problem, get help), or the contact form at once. */
public enum class ShakeAction { Chooser, Contact }

/**
 * The ways in the SDK listens for, set once in [AppSupportOptions]. All off by default: a shake
 * and a screenshot prompt are the host's choice, as is a launcher it didn't place itself.
 */
public data class SupportInvocations(
    /** Shaking the device opens [shakeAction] (Android's accelerometer, iOS's CoreMotion). */
    val shake: Boolean = false,
    val shakeAction: ShakeAction = ShakeAction.Chooser,
    /**
     * After the user takes a screenshot, a prompt that doesn't block: "Need help with what's on
     * screen?". Android 14 and later (`ScreenCaptureCallback`); iOS always.
     */
    val screenshot: Boolean = false,
    /** The floating launcher on every screen of the app: draggable, it snaps to a side edge. */
    val launcher: Boolean = false,
)

/** What an open sends along: the topic, the app's key/values and a message to start from. */
public data class OpenWith(
    /** What the user needs help with, in the app's own words: `payment_failed`, `order_issue`. */
    val topic: String? = null,
    /**
     * What the app knew when the user asked (an order id, an error code, an amount): at most 20
     * keys of lowercase a-z, 0-9 and `_` (a letter first, at most 40), each a String (at most
     * 256), a Number or a Boolean. Anything else is left out, never sent.
     */
    val attributes: Map<String, Any?> = emptyMap(),
    /** The message field starts with this; the user can change it. */
    val message: String? = null,
    /**
     * The app's codes as the user reads them, in the user's language: the topic, each attribute's
     * key and any coded value (`"payment_failed" to "Payment failed", "error_code" to "Error"`).
     * Only what the user sees under the form; a code with none is written out ("error code").
     */
    val words: Map<String, String> = emptyMap(),
)

public const val MAX_ATTRIBUTES: Int = 20
private val ATTRIBUTE_KEY = Regex("^[a-z][a-z0-9_]{0,39}$")
private const val MAX_ATTRIBUTE_VALUE = 256
private const val MAX_TOPIC = 64

/** The topic as sanad-support takes it (`category`, at most 64), or null when blank. */
public fun cleanTopic(topic: String?): String? = topic?.trim()?.take(MAX_TOPIC)?.takeIf { it.isNotEmpty() }

/**
 * The attributes sanad-support accepts, in the order given: a key that isn't snake case, a value
 * that isn't flat or a number that isn't finite is left out (and logged), a long text is cut, and
 * only the first 20 go. Null when none is left. Never throws.
 */
public fun cleanAttributes(attributes: Map<String, Any?>): JsonObject? {
    val flat =
        attributes.mapNotNull { (key, value) ->
            flatValue(value)?.takeIf { ATTRIBUTE_KEY.matches(key) }?.let { key to it }
                ?: null.also { log("attribute $key left out: a snake_case key and a flat value") }
        }
    if (flat.size > MAX_ATTRIBUTES) log("only the first $MAX_ATTRIBUTES attributes are sent")
    return flat.take(MAX_ATTRIBUTES).takeIf { it.isNotEmpty() }?.let { JsonObject(it.toMap()) }
}

/** A flat value as JSON: text (cut), a finite number, true/false; null for anything else. */
private fun flatValue(value: Any?): JsonPrimitive? =
    when (value) {
        is String -> JsonPrimitive(value.take(MAX_ATTRIBUTE_VALUE))
        is Boolean -> JsonPrimitive(value)
        is Double -> value.takeIf { it.isFinite() }?.let(::JsonPrimitive)
        is Float -> value.takeIf { it.isFinite() }?.let(::JsonPrimitive)
        is Number -> JsonPrimitive(value)
        else -> null
    }

private val CODE = Regex("^[a-z][a-z0-9]*(_[a-z0-9]+)+$")

/** An app's code as the user reads it: the app's own words for it, else written out. */
private fun read(code: String, words: Map<String, String>): String =
    words[code]?.trim()?.takeIf { it.isNotEmpty() } ?: code.replace('_', ' ')

/**
 * "Details from the app, sent too: Payment failed · Error: Card declined · Order: A-1042", or null
 * with none: the user sees what goes, in words ([words]), never the app's raw keys.
 */
public fun describeAttached(
    topic: String?,
    attributes: JsonObject?,
    t: Strings,
    language: SupportLanguage,
    words: Map<String, String> = emptyMap(),
): String? {
    // Each piece keeps its own direction (an Arabic label, a Latin code or number) in either page.
    fun own(s: String) = if (language == SupportLanguage.Ar) isolateAuto(s) else s
    fun shown(v: JsonPrimitive): String =
        if (v.isString && (v.content in words || CODE.matches(v.content))) read(v.content, words) else v.content
    val items =
        buildList {
            topic?.let { add(own(read(it, words))) }
            attributes?.forEach { (k, v) -> add("${own(read(k, words))}: ${own(shown(v as JsonPrimitive))}") }
        }
    return if (items.isEmpty()) null else fill(t.attached, "items" to items.joinToString(" · "))
}

/**
 * A shake, from the accelerometer's readings (m/s², gravity included, as Android's
 * `TYPE_ACCELEROMETER` gives them; iOS's g are multiplied by [GRAVITY]): [spikes] readings over
 * [thresholdG] times gravity within [windowMs] are one shake, and none fires again for [cooldownMs]
 * after it. A device lying still reads 1 g, a brisk shake 2.5–4 g; walking and a phone set down
 * stay under the threshold or give one spike.
 */
public class ShakeDetector(
    private val thresholdG: Double = 2.7,
    private val spikes: Int = 2,
    private val windowMs: Long = 500,
    private val cooldownMs: Long = 1_500,
) {
    private val recent = ArrayDeque<Long>()
    private var lastShake = Long.MIN_VALUE / 2

    /** One reading at [timeMs]; true when it completes a shake. */
    public fun reading(
        x: Double,
        y: Double,
        z: Double,
        timeMs: Long,
    ): Boolean {
        val g = sqrt(x * x + y * y + z * z) / GRAVITY
        if (g < thresholdG) return false
        while (recent.isNotEmpty() && timeMs - recent.first() > windowMs) recent.removeFirst()
        recent.addLast(timeMs)
        if (recent.size < spikes || timeMs - lastShake < cooldownMs) return false
        recent.clear()
        lastShake = timeMs
        return true
    }

    public companion object {
        public const val GRAVITY: Double = 9.80665
    }
}

/** Which side the launcher snaps to, and how far above the bottom it sits (in the caller's units). */
public data class LauncherSpot(
    /** The end side: the right in a left-to-right layout, the left in an Arabic one. */
    val end: Boolean,
    val bottom: Int,
)

/**
 * Where a dragged launcher comes to rest: the nearer side edge (logical, so the end is the left in
 * right-to-left), at the height it was dropped, kept [margin] inside the screen. [x]/[y] are the
 * button's centre, in the same units as [width], [height], [size] and [margin].
 */
public fun snapLauncher(
    x: Double,
    y: Double,
    width: Double,
    height: Double,
    rtl: Boolean,
    size: Double = 56.0,
    margin: Double = 20.0,
): LauncherSpot {
    val right = x >= width / 2
    val top = max(margin, height - size - margin)
    val bottom = min(top, max(margin, height - y - size / 2))
    return LauncherSpot(end = right != rtl, bottom = bottom.roundToInt())
}
