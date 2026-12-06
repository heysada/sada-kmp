package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.model.Scopes
import com.heysada.rafiq.model.Skill
import com.heysada.rafiq.model.SkillInput
import kotlinx.coroutines.launch

/**
 * Private Skills references for this client: the list, and with `kb.write` adding, changing and
 * switching entries off (an entry is never deleted). Without `kb.write` it is read-only; without
 * `kb.read` it says so.
 */
@Composable
public fun RafiqKnowledgeScreen(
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
        var entries by remember { mutableStateOf<List<Skill>?>(null) }
        var failed by remember { mutableStateOf(false) }
        var attempt by remember { mutableStateOf(0) }
        var editing by remember { mutableStateOf<Skill?>(null) }
        var adding by remember { mutableStateOf(false) }
        val canRead = app?.can(Scopes.KNOWLEDGE_READ) == true
        val canWrite = app?.can(Scopes.KNOWLEDGE_WRITE) == true
        LaunchedEffect(attempt, canRead) {
            if (!canRead) return@LaunchedEffect
            failed = false
            runCatching { rafiq.api.skills() }.onSuccess { entries = it }.onFailure { failed = true }
        }
        fun replace(entry: Skill) {
            entries = entries.orEmpty().let { list -> if (list.any { it.id == entry.id }) list.map { if (it.id == entry.id) entry else it } else list + entry }
        }
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                topBar = {
                    Bar(words.knowledge, logoOf(rafiq), onClose, words.close, RafiqIcons.Close) {
                        if (canWrite) {
                            TextButton(onClick = { adding = true }, modifier = Modifier.testTag("knowledge-add")) {
                                Text(words.addEntry)
                            }
                        }
                    }
                },
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                val list = entries
                Box(Modifier.padding(padding).fillMaxSize()) {
                    when {
                        app == null -> SkeletonRows()

                        !canRead -> Centered { Text(words.notAllowed) }

                        list == null && failed -> Retry(words.somethingWrong) { attempt++ }

                        list == null -> SkeletonRows()

                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!canWrite) item { Text(words.readOnly, style = MaterialTheme.typography.bodySmall) }
                            if (list.isEmpty()) item { Text(words.noKnowledge, modifier = Modifier.padding(12.dp)) }
                            items(list, key = { it.id }) { entry ->
                                OutlinedCard(onClick = { if (canWrite) editing = entry }, enabled = canWrite, modifier = Modifier.fillMaxWidth().testTag("entry-${entry.id}")) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.name, style = MaterialTheme.typography.titleSmall)
                                            Text(entry.facts, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                            if (entry.source == "chat") Text(words.fromChat, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                        Switch(
                                            checked = entry.status == "active",
                                            enabled = canWrite,
                                            onCheckedChange = { on ->
                                                scope.launch {
                                                    runCatching { rafiq.api.updateSkill(entry.id, entry.revision, entry.input().copy(status = if (on) "active" else "inactive")) }
                                                        .onSuccess(::replace)
                                                        .onFailure { snackbar.showSnackbar(words.failure(it)) }
                                                }
                                            },
                                            modifier = Modifier.testTag("entry-switch-${entry.id}"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val open = editing
        if (adding || open != null) {
            EntryDialog(
                entry = open,
                onDismiss = {
                    adding = false
                    editing = null
                },
                onSave = { skill ->
                    scope.launch {
                        runCatching {
                            if (open == null) rafiq.api.addSkill(skill) else rafiq.api.updateSkill(open.id, open.revision, skill)
                        }.onSuccess {
                            replace(it)
                            adding = false
                            editing = null
                        }.onFailure { snackbar.showSnackbar(words.failure(it)) }
                    }
                },
            )
        }
    }
}

private fun Skill.input(): SkillInput = SkillInput(name, content, triggerWords, facts, applyTo, activation, status)

@Composable
private fun EntryDialog(entry: Skill?, onDismiss: () -> Unit, onSave: (SkillInput) -> Unit) {
    val words = rafiqStrings
    var name by remember(entry) { mutableStateOf(entry?.name.orEmpty()) }
    var content by remember(entry) { mutableStateOf(entry?.content.orEmpty()) }
    var triggers by remember(entry) { mutableStateOf(entry?.triggerWords.orEmpty().joinToString("\n")) }
    var facts by remember(entry) { mutableStateOf(entry?.facts.orEmpty()) }
    var applyTo by remember(entry) { mutableStateOf(entry?.applyTo ?: listOf("text")) }
    var activation by remember(entry) { mutableStateOf(entry?.activation ?: "always") }
    var status by remember(entry) { mutableStateOf(entry?.status ?: "active") }
    val phrases = triggers.lines().map(String::trim).filter(String::isNotEmpty).distinct()
    val valid =
        name.isNotBlank() && name.length <= 120 && content.isNotBlank() && content.length <= 1024 && facts.isNotBlank() && facts.length <= 100000 && phrases.size <= 20 &&
            applyTo.isNotEmpty() &&
            (activation != "matching" || phrases.isNotEmpty())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) words.addEntry else words.editEntry) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(words.skillName) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("skill-name"))
                OutlinedTextField(content, { content = it }, label = { Text(words.skillContent) }, modifier = Modifier.fillMaxWidth().testTag("skill-content"))
                OutlinedTextField(triggers, { triggers = it }, label = { Text(words.skillTriggers) }, modifier = Modifier.fillMaxWidth().testTag("skill-triggers"))
                OutlinedTextField(facts, { facts = it }, label = { Text(words.facts) }, minLines = 4, modifier = Modifier.fillMaxWidth().testTag("skill-facts"))
                Text(words.skillApplyTo)
                listOf("text" to words.skillText, "image" to words.skillImage, "video" to words.skillVideo).forEach { (value, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(value in applyTo, { checked -> applyTo = if (checked) applyTo + value else applyTo - value })
                        Text(label)
                    }
                }
                Text(words.skillWhen)
                listOf("always" to words.skillAlways, "matching" to words.skillMatching, "on_request" to words.skillOnRequest).forEach { (value, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(activation == value, { activation = value })
                        Text(label)
                    }
                }
                Text(words.skillStatus)
                listOf("active" to words.skillActive, "inactive" to words.skillInactive).forEach { (value, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(status == value, { status = value })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(SkillInput(name.trim(), content.trim(), phrases, facts.trim(), applyTo, activation, status))
            }, modifier = Modifier.testTag("skill-save")) {
                Text(words.save)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(words.cancel) } },
    )
}
