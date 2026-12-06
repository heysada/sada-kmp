package com.heysada.rafiq.chat

import kotlin.time.Instant

/** [at] as a date and a clock time in the device's time zone, in [language]. */
internal expect fun dateTime(at: Instant, language: String?): String

/** The device's IANA time zone (`Asia/Riyadh`), or null when it can't be told. */
internal expect fun deviceTimeZone(): String?

private val zoneName = Regex("""^[A-Za-z][A-Za-z0-9_+\-/]{0,63}$""")

/** [zone] when it reads as an IANA name, the header Rafiq takes it in; else null. */
internal fun timeZoneOrNull(zone: String?): String? = zone?.takeIf { zoneName.matches(it) }

private val isoTime = Regex("""^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})$""")

/** A record's value as people read it: an ISO time (`2026-10-16T04:39:50.06Z`) as a date and a
 * time in their own zone; anything else as it came. */
public fun shownValue(text: String, language: String? = null, format: (Instant) -> String = { dateTime(it, language) }): String {
    if (!isoTime.matches(text)) return text
    val at = runCatching { Instant.parse(text.replaceFirst(" ", "T")) }.getOrNull() ?: return text
    return format(at)
}

/** A record's web address as a short link's words: its host without `www.`; null for anything
 * that is not an http(s) address. */
public fun linkHost(text: String): String? {
    val match = Regex("""^https?://([^/?#:]+)""").find(text) ?: return null
    return match.groupValues[1].removePrefix("www.").takeIf { it.isNotEmpty() }
}
