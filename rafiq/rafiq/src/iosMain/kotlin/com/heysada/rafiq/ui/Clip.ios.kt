package com.heysada.rafiq.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun plainText(text: String): ClipEntry = ClipEntry.withPlainText(text)
