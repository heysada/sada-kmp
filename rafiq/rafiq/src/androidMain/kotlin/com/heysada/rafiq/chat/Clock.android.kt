package com.heysada.rafiq.chat

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Instant

internal actual fun dateTime(at: Instant, language: String?): String {
    val locale = language?.let(Locale::forLanguageTag) ?: Locale.getDefault()
    val time = java.time.Instant.ofEpochMilli(at.toEpochMilliseconds()).atZone(ZoneId.systemDefault())
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(time)
}

internal actual fun deviceTimeZone(): String? = runCatching { timeZoneOrNull(ZoneId.systemDefault().id) }.getOrNull()
