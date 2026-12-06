package ui.view

import androidx.compose.ui.platform.ClipEntry
import kotlin.time.Instant

/** [text] as the platform's clipboard holds plain text. */
internal expect fun plainText(text: String): ClipEntry

/**
 * [at] in the device's time zone, in [locale]: `date` (medium), `time` (short), `datetime` (both), or
 * `reset` (a clock time, with the weekday when it isn't today).
 */
internal expect fun formatTime(at: Instant, locale: String, format: String): String
