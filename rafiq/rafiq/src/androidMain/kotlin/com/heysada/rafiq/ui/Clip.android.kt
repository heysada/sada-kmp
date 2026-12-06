package com.heysada.rafiq.ui

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry

internal actual fun plainText(text: String): ClipEntry = ClipEntry(ClipData.newPlainText("text", text))
