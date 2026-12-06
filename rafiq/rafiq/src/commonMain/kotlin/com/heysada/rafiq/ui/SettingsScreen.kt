package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.model.Change
import com.heysada.rafiq.model.ClientSettings
import com.heysada.rafiq.model.Scopes
import com.heysada.rafiq.model.SettingsChange
import kotlinx.coroutines.launch

/** The change that turns [before] into what the form holds: an emptied field goes back to the app's. */
internal fun settingsChange(before: ClientSettings, language: String?, name: String, instructions: String): SettingsChange {
    fun change(old: String?, new: String?): Change<String> {
        val value = new?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            value == old -> Change.Keep
            value == null -> Change.Clear
            else -> Change.Set(value)
        }
    }
    return SettingsChange(change(before.language, language), change(before.assistantName, name), change(before.instructions, instructions))
}

/**
 * The client's choices for its assistant: the language a new chat is in, what the assistant calls
 * itself and a few lines of instructions. Read-only without `settings.write`.
 */
@Composable
public fun RafiqSettingsScreen(
    rafiq: Rafiq,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    strings: (String?) -> RafiqStrings = RafiqStrings::of,
) {
    val app = appOf(rafiq)
    Designed(rafiq, app, strings) {
        val words = rafiqStrings
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(topBar = { Bar(words.settings, logoOf(rafiq), onClose, words.close, RafiqIcons.Close) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                if (app == null) {
                    SkeletonRows()
                    return@Scaffold
                }
                val canWrite = app.can(Scopes.SETTINGS_WRITE)
                var saved by remember(app) { mutableStateOf(app.settings) }
                var language by remember(app) { mutableStateOf(app.settings.language) }
                var name by remember(app) { mutableStateOf(app.settings.assistantName.orEmpty()) }
                var instructions by remember(app) { mutableStateOf(app.settings.instructions.orEmpty()) }
                var saving by remember { mutableStateOf(false) }
                Column(
                    Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!canWrite) Text(words.readOnly, style = MaterialTheme.typography.bodySmall)
                    Text(words.language, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null to words.appDefault, "en" to words.english, "ar" to words.arabic).forEach { (code, label) ->
                            FilterChip(
                                selected = language == code,
                                onClick = { language = code },
                                enabled = canWrite,
                                label = { Text(label) },
                                modifier = Modifier.testTag("language-${code ?: "app"}"),
                            )
                        }
                    }
                    OutlinedTextField(
                        name,
                        { name = it },
                        label = { Text(words.assistantName) },
                        placeholder = { Text(assistantName(app.copy(settings = ClientSettings()), LocalDesign.current)) },
                        enabled = canWrite,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings-name"),
                    )
                    OutlinedTextField(
                        instructions,
                        { instructions = it },
                        label = { Text(words.instructions) },
                        placeholder = { Text(words.instructionsHint) },
                        enabled = canWrite,
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth().testTag("settings-instructions"),
                    )
                    if (canWrite) {
                        Button(
                            enabled = !saving,
                            onClick = {
                                saving = true
                                scope.launch {
                                    runCatching { rafiq.api.updateSettings(settingsChange(saved, language, name, instructions)) }
                                        .onSuccess {
                                            saved = it
                                            runCatching { rafiq.loadApp(refresh = true) }
                                            snackbar.showSnackbar(words.saved)
                                        }
                                        .onFailure { snackbar.showSnackbar(words.failure(it)) }
                                    saving = false
                                }
                            },
                            modifier = Modifier.testTag("settings-save"),
                        ) { Text(words.save) }
                    }
                }
            }
        }
    }
}
