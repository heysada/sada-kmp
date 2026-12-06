package com.heysada.sanad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.heysada.sanad.ui.Messenger

/**
 * The messenger, over the host's own activity. It reads what to draw from [AppSupport]'s memory,
 * never from the Intent: the screenshot never leaves the process, not even through a Bundle.
 */
public class SupportActivity : ComponentActivity() {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shown = AppSupport.attach(this)
        if (shown == null) {
            // Recreated after the process died: the draft and the image are gone, so is Support.
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            Messenger(
                shown.first,
                start = shown.second,
                modifier = Modifier.semantics { testTagsAsResourceId = true }.windowInsetsPadding(WindowInsets.safeDrawing),
                onClose = ::finish,
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) AppSupport.detach(this)
    }
}
