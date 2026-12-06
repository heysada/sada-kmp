package ui.view

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import kotlin.time.Instant

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun plainText(text: String): ClipEntry = ClipEntry.withPlainText(text)

internal actual fun formatTime(at: Instant, locale: String, format: String): String {
    val date = NSDate.dateWithTimeIntervalSince1970(at.toEpochMilliseconds() / MILLIS)
    val formatter = NSDateFormatter()
    formatter.locale = NSLocale(localeIdentifier = locale)
    when (format) {
        "date" -> {
            formatter.dateStyle = NSDateFormatterMediumStyle
            formatter.timeStyle = NSDateFormatterNoStyle
        }

        "time" -> {
            formatter.dateStyle = NSDateFormatterNoStyle
            formatter.timeStyle = NSDateFormatterShortStyle
        }

        "reset" -> formatter.setLocalizedDateFormatFromTemplate(if (NSCalendar.currentCalendar.isDateInToday(date)) "jmm" else "EEEjmm")

        else -> {
            formatter.dateStyle = NSDateFormatterMediumStyle
            formatter.timeStyle = NSDateFormatterShortStyle
        }
    }
    return formatter.stringFromDate(date)
}

private const val MILLIS = 1000.0
