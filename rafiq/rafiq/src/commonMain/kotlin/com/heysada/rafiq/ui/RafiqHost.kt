package com.heysada.rafiq.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.heysada.rafiq.Rafiq

/** The SDK's screens a host can open. */
public enum class RafiqScreen { Chat, Knowledge, Settings }

/** Which SDK screen is open over the host's content, if any. Open one from any button. */
@Stable
public class RafiqHostState {
    public var screen: RafiqScreen? by mutableStateOf(null)
        private set
    public var chatId: String? by mutableStateOf(null)
        private set

    /** Opens [screen]; for the chat, [chatId] opens that conversation at once. */
    public fun open(screen: RafiqScreen, chatId: String? = null) {
        this.chatId = chatId
        this.screen = screen
    }

    public fun close() {
        screen = null
        chatId = null
    }
}

@Composable
public fun rememberRafiqHostState(): RafiqHostState = remember { RafiqHostState() }

/**
 * The host's [content], with the SDK screen [state] names drawn over it, full screen. A host that
 * routes its own way can place [RafiqChatScreen], [RafiqKnowledgeScreen] and [RafiqSettingsScreen]
 * in its navigation instead.
 */
@Composable
public fun RafiqHost(
    rafiq: Rafiq,
    state: RafiqHostState,
    attachments: AttachmentPicker? = null,
    strings: (String?) -> RafiqStrings = RafiqStrings::of,
    content: @Composable () -> Unit,
) {
    content()
    val screen = state.screen ?: return
    Dialog(onDismissRequest = state::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        when (screen) {
            RafiqScreen.Chat -> RafiqChatScreen(rafiq, chatId = state.chatId, onClose = state::close, attachments = attachments, strings = strings)
            RafiqScreen.Knowledge -> RafiqKnowledgeScreen(rafiq, onClose = state::close, strings = strings)
            RafiqScreen.Settings -> RafiqSettingsScreen(rafiq, onClose = state::close, strings = strings)
        }
    }
}
