package com.heysada.rafiq.chat

import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import kotlin.time.Instant

internal actual fun dateTime(at: Instant, language: String?): String {
    val date = NSDate.dateWithTimeIntervalSince1970(at.toEpochMilliseconds() / MILLIS)
    val formatter = NSDateFormatter()
    formatter.locale = language?.let { NSLocale(localeIdentifier = it) } ?: NSLocale.currentLocale
    formatter.dateStyle = NSDateFormatterMediumStyle
    formatter.timeStyle = NSDateFormatterShortStyle
    return formatter.stringFromDate(date)
}

internal actual fun deviceTimeZone(): String? = timeZoneOrNull(NSTimeZone.localTimeZone.name)

private const val MILLIS = 1000.0
