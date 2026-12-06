package com.heysada.rafiq.ui

import androidx.compose.ui.platform.ClipEntry

/** [text] as the platform's clipboard holds plain text. */
internal expect fun plainText(text: String): ClipEntry
