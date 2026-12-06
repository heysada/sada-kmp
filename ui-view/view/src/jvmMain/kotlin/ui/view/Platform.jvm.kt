package ui.view

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.StringSelection
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Instant

internal actual fun formatTime(at: Instant, locale: String, format: String): String {
    val lang = Locale.forLanguageTag(locale)
    val zone = ZoneId.systemDefault()
    val time = java.time.Instant.ofEpochMilli(at.toEpochMilliseconds()).atZone(zone)
    return when (format) {
        "date" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(lang).format(time)

        "time" -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(lang).format(time)

        "reset" -> {
            val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(lang).format(time)
            if (time.toLocalDate() == LocalDate.now(zone)) clock else "${DateTimeFormatter.ofPattern("EEE", lang).format(time)} $clock"
        }

        else -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(lang).format(time)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun plainText(text: String): ClipEntry = ClipEntry(StringSelection(text))
