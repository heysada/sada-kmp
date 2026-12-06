package com.heysada.rafiq.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import com.heysada.rafiq.model.ChoicesPart
import com.heysada.rafiq.model.FormPart
import com.heysada.rafiq.model.GalleryPart
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.UiPart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ui.view.Mode
import ui.view.UiAction
import ui.view.UiView
import ui.view.ViewNode
import ui.view.rememberUiViewState
import kotlin.time.Instant
import ui.view.DatePicker as ViewDatePicker

/**
 * What a view's press answers, as the part's own answer: a preview's action (Edit as
 * `{action: "edit"}`), a choice's value or the values picked, a gallery's ids, a form's values,
 * a `ui` part's action with its fields.
 */
public fun answerOfView(part: Part, press: UiAction): JsonElement {
    val kind = press.action.kind
    return when (part) {
        is PreviewPart -> if (press.action.value == JsonPrimitive("edit")) JsonObject(mapOf("action" to JsonPrimitive("edit"))) else press.action.value ?: JsonPrimitive(kind)

        is ChoicesPart -> if (kind == "answer") press.action.value ?: JsonPrimitive("") else press.values["choice"] ?: JsonPrimitive("")

        is GalleryPart -> press.values["picked"] ?: JsonArray(emptyList())

        is FormPart -> press.values

        is UiPart -> {
            val action = (press.action.value as? JsonPrimitive)?.content ?: press.action.tool ?: kind
            if (press.values.isEmpty()) {
                JsonPrimitive(action)
            } else {
                JsonObject(mapOf("action" to JsonPrimitive(action), "values" to press.values, "selected" to JsonArray(emptyList())))
            }
        }

        else -> press.action.value ?: press.values
    }
}

/**
 * A part drawn from its view with the app's bundle. A press answers as the part's own answer; the
 * view holds a second one until the chat settles the first, and answers again if it didn't go.
 */
@Composable
internal fun ViewPart(part: Part, view: ViewNode, context: PartContext, answerable: Boolean, modifier: Modifier = Modifier) {
    val bundle = LocalDesign.current
    LaunchedEffect(part.designVersion) { context.seen(part.designVersion) }
    val dark = hostIsDark()
    val language = LocalLanguage.current ?: if (LocalLayoutDirection.current == LayoutDirection.Rtl) "ar" else "en"
    val state = rememberUiViewState(view)
    var busy by remember(part.id) { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Pair<List<ViewerImage>, Int>?>(null) }
    UiView(
        view = view,
        modifier = modifier.testTag("view-${part.id}"),
        bundle = bundle,
        mode = if (dark) Mode.Dark else Mode.Light,
        locale = language,
        rtl = LocalLayoutDirection.current == LayoutDirection.Rtl,
        disabled = !answerable,
        busy = busy,
        resolve = context.resolve,
        datePicker = MaterialDatePicker,
        state = state,
        onExpand = { pictures, index -> viewing = pictures.map { ViewerImage(it.src, it.alt) } to index },
    ) { press ->
        busy = true
        context.answering(part.id, answerOfView(part, press)) { ok ->
            busy = false
            if (!ok) state.release()
        }
    }
    viewing?.let { (images, index) -> ImageViewer(images, index, onClose = { viewing = null }) }
}

/** A run's work box, as Rafiq drew it from the app's design (`rafiq.activity`): it answers nothing. */
@Composable
internal fun ActivityBox(view: ViewNode, modifier: Modifier = Modifier) {
    val language = LocalLanguage.current ?: if (LocalLayoutDirection.current == LayoutDirection.Rtl) "ar" else "en"
    UiView(
        view = view,
        modifier = modifier.testTag("activity"),
        bundle = LocalDesign.current,
        mode = if (hostIsDark()) Mode.Dark else Mode.Light,
        locale = language,
        rtl = LocalLayoutDirection.current == LayoutDirection.Rtl,
        disabled = true,
        state = rememberUiViewState(view),
    ) { }
}

/** The renderer's date fields pick with Material's date picker. */
@OptIn(ExperimentalMaterial3Api::class)
private val MaterialDatePicker: ViewDatePicker = { _, _, done ->
    val picker = rememberDatePickerState()
    DatePickerDialog(
        onDismissRequest = { done(null) },
        confirmButton = { TextButton(onClick = { done(picker.selectedDateMillis?.let(::isoDate)) }) { Text(rafiqStrings.done) } },
        dismissButton = { TextButton(onClick = { done(null) }) { Text(rafiqStrings.cancel) } },
    ) { DatePicker(picker) }
}

/** A date picker's day (midnight UTC, in milliseconds) as `yyyy-MM-dd`. */
internal fun isoDate(millis: Long): String = Instant.fromEpochMilliseconds(millis).toString().take(ISO_DATE_LENGTH)

private const val ISO_DATE_LENGTH = 10
