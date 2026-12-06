package com.heysada.sanad.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.heysada.sanad.AnswerSource
import com.heysada.sanad.SendOutcome
import com.heysada.sanad.SupportLanguage
import com.heysada.sanad.Turn
import com.heysada.sanad.burn
import com.heysada.sanad.decodeImage
import com.heysada.sanad.fill
import com.heysada.sanad.isolateAuto
import com.heysada.sanad.pngSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ui.view.Bundle
import ui.view.Mode
import ui.view.UiView
import ui.view.ViewNode
import ui.view.rememberUiViewState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// The contact form, in the app's design (ADR 031): sanad-support's view drawn with the design
// bundle (the shared renderer, `ui.view.UiView`), with the help assistant before it when the app has
// one, and the consented screenshot after it. What the preview shows is exactly what is sent:
// redactions are burned into the bytes, never overlaid. A sent form starts a conversation.

/**
 * sanad-support keeps at most this many turns with a ticket (TicketIn.conversation); the form lists
 * and sends the latest ones, so what the user sees attached is exactly what is sent.
 */
public const val MAX_TURNS: Int = 30

private const val HISTORY_TURNS = 6
private const val QUESTION_CHARS = 1000

public enum class ScreenshotMode {
    Off,
    Ask,
    Attached,
    ;

    public companion object {
        public fun of(s: String): ScreenshotMode = entries.firstOrNull { it.name.lowercase() == s } ?: Off
    }
}

/** What the user sends from the form. */
public class Draft(
    public val message: String,
    public val email: String?,
    public val conversation: List<Turn>?,
    public val screenshot: ByteArray?,
)

private enum class Step { Assistant, Form, Done }

@Composable
internal fun ColumnScope.ContactBody(
    o: MessengerOptions,
    view: ViewNode,
    bundle: Bundle,
    mode: Mode,
    onClose: () -> Unit,
) {
    val t = o.t
    val scope = rememberCoroutineScope()
    var showing by remember { mutableStateOf(if (o.assistant && !o.offline) Step.Assistant else Step.Form) }
    val turns = remember { mutableStateListOf<Turn>() }
    val sources = remember { mutableStateMapOf<Int, List<AnswerSource>>() } // turn index → its sources
    var thinking by remember { mutableStateOf(false) }
    var lastUnanswered by remember { mutableStateOf(false) }
    var keepConversation by remember { mutableStateOf(true) }
    var question by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<SendOutcome?>(null) }
    val shot =
        remember {
            val s = if (o.offline || o.mode == ScreenshotMode.Off) null else o.screenshot
            // not a PNG we made: never show what we can't preview
            mutableStateOf(s?.takeIf { pngSize(it) != null })
        }
    // The user's screenshot choices live with the sheet, not the form: going back to the assistant
    // and returning must not undo a Remove.
    val preview = remember { PreviewState(o.mode == ScreenshotMode.Attached) }

    fun ask() {
        val q = question.trim()
        if (q.isEmpty() || thinking) return
        val history = turns.takeLast(HISTORY_TURNS)
        turns += Turn("user", q)
        question = ""
        thinking = true
        scope.launch {
            val reply = o.onAsk(q, history)
            thinking = false
            val answer =
                if (reply.answered && reply.text != null) {
                    reply.text
                } else if (reply.reason == "unavailable" || reply.reason == "limit") {
                    t.assistantUnavailable
                } else {
                    t.noAnswer
                }
            turns += Turn("assistant", answer)
            if (reply.answered) sources[turns.size - 1] = reply.sources
            lastUnanswered = !reply.answered
        }
    }

    when (showing) {
        Step.Assistant ->
            Assistant(
                o = o,
                turns = turns,
                sources = sources,
                thinking = thinking,
                lastUnanswered = lastUnanswered,
                question = question,
                onQuestion = { question = it },
                onAsk = ::ask,
                toForm = { showing = Step.Form },
            )

        Step.Form ->
            Form(
                o = o,
                view = view,
                bundle = bundle,
                mode = mode,
                turns = turns,
                keepConversation = keepConversation,
                onKeepConversation = { keepConversation = it },
                shot = shot.value,
                onShot = { shot.value = it },
                preview = preview,
                error = error,
                sending = sending,
                toAssistant = { showing = Step.Assistant },
                onClose = onClose,
                onSend = send@{ form, attachedShot, refused ->
                    val text = form.message.trim()
                    if (text.isEmpty()) {
                        error = t.messageRequired
                        refused()
                        return@send
                    }
                    sending = true
                    error = null
                    val kept = turns.takeLast(MAX_TURNS)
                    scope.launch {
                        val result =
                            o.onSend(
                                Draft(
                                    message = text,
                                    email = form.email.trim().ifEmpty { null },
                                    conversation = if (keepConversation && kept.isNotEmpty()) kept.toList() else null,
                                    screenshot = attachedShot,
                                ),
                            )
                        sending = false
                        when (result) {
                            SendOutcome.Sent, SendOutcome.Queued -> {
                                outcome = result
                                showing = Step.Done
                            }

                            SendOutcome.QueueFull -> error = t.queueFull

                            SendOutcome.RateLimited -> error = t.rateLimited

                            is SendOutcome.Failed -> error = fill(t.failed, "message" to result.message)
                        }
                        if (showing != Step.Done) refused()
                    }
                },
            )

        Step.Done -> Done(o, outcome, onClose)
    }
}

@Composable
private fun ColumnScope.Assistant(
    o: MessengerOptions,
    turns: List<Turn>,
    sources: Map<Int, List<AnswerSource>>,
    thinking: Boolean,
    lastUnanswered: Boolean,
    question: String,
    onQuestion: (String) -> Unit,
    onAsk: () -> Unit,
    toForm: () -> Unit,
) {
    val t = o.t
    val scroll = rememberScrollState()
    LaunchedEffect(turns.size, thinking) { scroll.animateScrollTo(scroll.maxValue) }
    Column(
        Modifier
            .weight(1f, fill = false)
            .heightIn(max = 480.dp)
            .verticalScroll(scroll)
            .padding(16.dp),
    ) {
        Text(t.assistantIntro)
        Spacer(Modifier.height(12.dp))
        turns.forEachIndexed { i, turn -> Bubble(o, turn, sources[i].orEmpty()) }
        if (thinking) {
            Text(t.thinking, fontStyle = FontStyle.Italic, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (lastUnanswered) {
            TextButton(onClick = toForm, modifier = Modifier.testTag("support-didnt-help")) { Text(t.didntHelp) }
        }
    }
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = question,
            onValueChange = { if (it.length <= QUESTION_CHARS) onQuestion(it) },
            placeholder = { Text(t.askPlaceholder) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onAsk() }),
            modifier = Modifier.weight(1f).testTag("support-question"),
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = onAsk, enabled = !thinking, modifier = Modifier.testTag("support-ask")) { Text(t.ask) }
    }
    OutlinedButton(
        onClick = toForm,
        modifier =
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .testTag("support-contact"),
    ) { Text(t.contactInstead) }
}

@Composable
private fun Bubble(
    o: MessengerOptions,
    turn: Turn,
    from: List<AnswerSource>,
) {
    val mine = turn.role == "user"
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(if (mine) scheme.primary else scheme.surfaceVariant, RoundedCornerShape(12.dp))
                .padding(10.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "${if (mine) o.t.you else o.t.assistantName}: ${turn.text}"
                },
        ) {
            Text(turn.text, color = if (mine) scheme.onPrimary else scheme.onSurface)
            if (from.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "${o.t.source} ${from.joinToString(" · ") { isolateAuto(it.title) }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (mine) scheme.onPrimary else scheme.onSurface,
                )
            }
        }
    }
}

/** What the drawn form said when its `send` was pressed. */
private data class Said(
    val message: String,
    val email: String,
)

private fun said(
    values: JsonObject,
    name: String,
): String = (values[name] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

@Composable
private fun ColumnScope.Form(
    o: MessengerOptions,
    view: ViewNode,
    bundle: Bundle,
    mode: Mode,
    turns: List<Turn>,
    keepConversation: Boolean,
    onKeepConversation: (Boolean) -> Unit,
    shot: ByteArray?,
    onShot: (ByteArray?) -> Unit,
    preview: PreviewState,
    error: String?,
    sending: Boolean,
    toAssistant: () -> Unit,
    onClose: () -> Unit,
    onSend: (Said, ByteArray?, refused: () -> Unit) -> Unit,
) {
    val t = o.t
    val state = rememberUiViewState(view)
    // The drawn form's `close`/`cancel` hides it: the sheet closes with it.
    LaunchedEffect(state) { snapshotFlow { state.dismissed }.collect { if (it) onClose() } }
    Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (o.offline) Note(t.offlineForm)
            if (o.assistant && !o.offline) {
                TextButton(onClick = toAssistant) { Text(t.backToAssistant) }
            }
        }
        UiView(
            view = view,
            modifier = Modifier.fillMaxWidth().testTag("support-form"),
            bundle = bundle,
            mode = mode,
            locale = o.language.code,
            rtl = o.language == SupportLanguage.Ar,
            busy = sending,
            state = state,
        ) { press ->
            if (press.action.kind != "submit") return@UiView
            onSend(Said(said(press.values, "message"), said(press.values, "email")), if (preview.attached) shot else null) { state.release() }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (turns.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onKeepConversation(!keepConversation) }
                        .testTag("support-keep-conversation"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = keepConversation, onCheckedChange = onKeepConversation)
                    Text(fill(t.attachConversation, "n" to "${min(turns.size, MAX_TURNS)}"))
                }
            }
            if (shot != null) {
                Spacer(Modifier.height(12.dp))
                Screenshot(o, shot, onShot, preview)
            }
            Spacer(Modifier.height(12.dp))
            Text(o.contextLine, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("support-context"))
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("support-error"))
            }
        }
    }
}

/** The screenshot choices the user made, held for as long as the messenger is open. */
internal class PreviewState(
    attached: Boolean,
) {
    var attached by mutableStateOf(attached)
    var touched by mutableStateOf(false) // the user has attached or removed it at least once
    var redacting by mutableStateOf(false)
    val undo = mutableStateListOf<ByteArray>()
}

@Composable
private fun Screenshot(
    o: MessengerOptions,
    shot: ByteArray,
    onShot: (ByteArray?) -> Unit,
    p: PreviewState,
) {
    val t = o.t
    val scope = rememberCoroutineScope()
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    val image = remember(shot) { decodeImage(shot) }
    val (w, h) = remember(shot) { pngSize(shot) ?: (1 to 1) }
    val density = LocalDensity.current

    Text(t.screenshot, style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The preview always lays out left to right: the drag maps to the image's own pixels.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier
                    .heightIn(max = 280.dp)
                    .aspectRatio(w.toFloat() / h.toFloat())
                    .alpha(if (p.attached) 1f else 0.4f)
                    .border(if (p.redacting) 2.dp else 1.dp, if (p.redacting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    .testTag("support-preview")
                    // Keyed on the bytes: each box burns into the image the previous box made.
                    .pointerInput(p.redacting, shot) {
                        if (!p.redacting) return@pointerInput
                        awaitEachGesture {
                            // The box starts where the finger went down, not where the touch slop ended.
                            val down = awaitFirstDown()
                            val a = down.position
                            var b = a
                            dragStart = a
                            dragNow = a
                            drag(down.id) { change ->
                                change.consume()
                                b = change.position
                                dragNow = b
                            }
                            dragStart = null
                            dragNow = null
                            if (abs(a.x - b.x) > 2 && abs(a.y - b.y) > 2) {
                                val factor = w / size.width.toFloat()
                                val r =
                                    IntRect(
                                        floor(min(a.x, b.x) * factor).toInt(),
                                        floor(min(a.y, b.y) * factor).toInt(),
                                        ceil(max(a.x, b.x) * factor).toInt(),
                                        ceil(max(a.y, b.y) * factor).toInt(),
                                    )
                                scope.launch {
                                    val burned = withContext(Dispatchers.Default) { burn(shot, listOf(r)) }
                                    if (burned != null) {
                                        p.undo += shot
                                        onShot(burned)
                                    }
                                }
                            }
                        }
                    },
            ) {
                if (image != null) {
                    Image(image, contentDescription = t.screenshot, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                }
                val a = dragStart
                val b = dragNow
                if (a != null && b != null) {
                    with(density) {
                        Box(
                            Modifier
                                .offset(min(a.x, b.x).toDp(), min(a.y, b.y).toDp())
                                .size(abs(a.x - b.x).toDp(), abs(a.y - b.y).toDp())
                                .background(Color.Black),
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { p.redacting = !p.redacting }, enabled = p.attached, modifier = Modifier.testTag("support-redact")) {
            Text(if (p.redacting) t.redactDone else t.redact)
        }
        OutlinedButton(
            onClick = { onShot(p.undo.removeAt(p.undo.lastIndex)) },
            enabled = p.attached && p.undo.isNotEmpty(),
            modifier = Modifier.testTag("support-undo"),
        ) { Text(t.undo) }
        OutlinedButton(
            onClick = {
                p.attached = !p.attached
                p.touched = true
                if (!p.attached) p.redacting = false
            },
            modifier = Modifier.testTag("support-attach"),
        ) { Text(if (p.attached) t.remove else t.attach) }
    }
    Text(
        when {
            p.redacting -> t.redactHint
            p.attached -> t.screenshotHint
            p.touched -> t.removed
            else -> t.notAttached
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ColumnScope.Done(
    o: MessengerOptions,
    outcome: SendOutcome?,
    onClose: () -> Unit,
) {
    Column(Modifier.padding(16.dp)) {
        Text(
            if (outcome == SendOutcome.Queued) o.t.queued else fill(o.t.sent, "team" to o.team),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag("support-done"),
        )
        if (outcome == SendOutcome.Sent) {
            Spacer(Modifier.height(8.dp))
            Text(o.t.sentReply)
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth().testTag("support-done-close")) { Text(o.t.close) }
    }
}
