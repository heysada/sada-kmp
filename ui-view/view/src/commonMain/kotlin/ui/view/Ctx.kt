package ui.view

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Actions that answer the part or move its form: a viewer who can't answer doesn't see them. */
internal val ANSWERING = setOf("answer", "submit", "next", "back", "skip", "tool")
private val CONTAINERS = setOf("column", "row", "list", "card", "stack")

/** Which way the parent lays its children out. */
internal enum class Axis { Row, Column, None }

/**
 * Where a node is drawn: the way its parent lays it out (and how a child grows in it), and the
 * group or stepper it is in.
 */
internal data class Place(
    val axis: Axis,
    val group: ViewNode? = null,
    val stepper: ViewNode? = null,
    val hide: ((ViewNode) -> Boolean)? = null,
    /** A child's share of the room left along a row or a column (`Modifier.weight`). */
    val weight: ((Float) -> Modifier)? = null,
    /** The parent stretches children across its axis (`align: stretch`). */
    val stretch: Boolean = false,
    /** The parent is a wrapping row: a growing child keeps at least its basis. */
    val flow: Boolean = false,
    /** The row stretches its children to its height. */
    val fillHeight: Boolean = false,
)

/** A host's date picker for a `date` field: it shows over the view and gives back `yyyy-MM-dd`, or null. */
public typealias DatePicker = @Composable (kind: String, current: String, done: (String?) -> Unit) -> Unit

private const val BOLD = 700
private const val SEMIBOLD = 600

/** Everything a node draws with, and what a press does: the web renderer's logic, one function each. */
@Suppress("TooManyFunctions")
internal class Ctx(
    val view: ViewNode,
    val bundle: Bundle,
    val tokens: Tokens,
    val locale: String,
    val rtl: Boolean,
    val disabled: Boolean,
    val busy: Boolean,
    val words: Catalog?,
    val state: UiViewState,
    val resolve: (String) -> String,
    val fonts: (String) -> FontFamily?,
    val datePicker: DatePicker?,
    val onAction: (UiAction) -> Unit,
    val onExpand: (List<UiPicture>, Int) -> Unit,
    val onLink: (String) -> Unit,
    val copy: (String) -> Unit,
    val onEvent: (UiEvent) -> Unit = {},
    val videoPlayer: VideoPlayer? = null,
) {
    fun has(path: String): Boolean = path in tokens

    /** The same, with [listen] hearing each event after the host (a pager hears its page's video end). */
    fun listening(listen: (UiEvent) -> Unit): Ctx = Ctx(
        view = view, bundle = bundle, tokens = tokens, locale = locale, rtl = rtl, disabled = disabled, busy = busy, words = words,
        state = state, resolve = resolve, fonts = fonts, datePicker = datePicker, onAction = onAction, onExpand = onExpand,
        onLink = onLink, copy = copy, onEvent = { e ->
            onEvent(e)
            listen(e)
        }, videoPlayer = videoPlayer,
    )

    fun say(value: JsonElement?, args: Map<String, Any?>? = null): String {
        val said = text(value, locale, words)
        return if (args != null) format(said, args) else said
    }

    fun w(key: String, args: Map<String, Any?>? = null): String = word(key, locale, args, words)

    fun read(style: Style): Read = Read(tokens, style, fonts)

    // The look --------------------------------------------------------------------------------

    fun look(node: ViewNode, type: String = node.type): Look {
        val d = bundle.components[type]
        val props = JsonObject(d?.props.orEmpty() + node.props.orEmpty())
        val variant = variant(type, props)
        val style = d?.style.orEmpty() + variant.first + node.style.orEmpty()
        val states = merge(d?.states, variant.second, node.states)
        return Look(props, style, states)
    }

    private fun merge(vararg all: Map<String, Style>?): Map<String, Style> {
        val out = mutableMapOf<String, Style>()
        for (states in all) for ((name, style) in states.orEmpty()) out[name] = out[name].orEmpty() + style
        return out
    }

    private fun ref(path: String): JsonPrimitive? = if (has(path)) JsonPrimitive("{$path}") else null

    /** What a variant prop means, in tokens the bundle has. */
    @Suppress("CyclomaticComplexMethod")
    private fun variant(type: String, props: JsonObject): Pair<Style, Map<String, Style>> {
        val style = mutableMapOf<String, JsonElement?>()
        val states = mutableMapOf<String, Style>()
        when (type) {
            "button" -> {
                val v = props.str("variant") ?: "secondary"
                val at = "component.button.$v"
                if (has("$at.background")) {
                    style["background"] = ref("$at.background")
                    style["foreground"] = ref("$at.foreground")
                    style["border_color"] = ref("$at.border")
                    ref("$at.hover_background")?.let { states["hover"] = mapOf("background" to it) }
                }
                if (props.str("size") == "small" && has("component.button.small.min_height")) {
                    val y = JsonPrimitive("{component.button.small.padding_y}")
                    val x = JsonPrimitive("{component.button.small.padding_x}")
                    style["min_height"] = JsonPrimitive("{component.button.small.min_height}")
                    style["padding"] = kotlinx.serialization.json.JsonArray(listOf(y, x, y, x))
                    style["font_size"] = ref("component.button.small.font_size")
                }
            }

            "text" -> when (props.str("variant")) {
                "title" -> {
                    style["font_size"] = ref("font.size.title")
                    style["font_weight"] = ref("font.weight.bold") ?: JsonPrimitive(BOLD)
                }

                "subtitle" -> style["font_weight"] = ref("font.weight.semibold") ?: JsonPrimitive(SEMIBOLD)

                "caption" -> {
                    style["foreground"] = ref("color.muted")
                    style["font_size"] = ref("font.size.caption")
                }

                "code" -> {
                    style["font_family"] = ref("font.family.mono")
                    style["font_size"] = ref("font.size.code")
                }
            }

            "chip", "badge" -> {
                val at = when (props.str("tone")) {
                    "primary" -> "color.primary"
                    "danger" -> "color.danger"
                    "success" -> "color.success"
                    else -> null
                }
                if (at != null && has(at)) style["foreground"] = JsonPrimitive("{$at}")
            }
        }
        @Suppress("UNCHECKED_CAST")
        return (style.filterValues { it != null } as Style) to states
    }

    // Whether a node draws ----------------------------------------------------------------------

    /** A viewer who can't answer sees no answering control, and a layout left with nothing in it goes too. */
    @Suppress("CyclomaticComplexMethod", "ComplexCondition")
    fun shows(node: ViewNode, place: Place): Boolean {
        if (place.hide?.invoke(node) == true) return false
        val kind = node.action?.kind
        val pressable = node.type == "button" || node.type == "chip" || node.type == "link"
        if (pressable && kind != null && kind in ANSWERING && disabled) return false
        if (node.type == "button" && kind == "submit" && submitWaits(node)) return false
        val children = node.children
        if (node.type in CONTAINERS && !children.isNullOrEmpty()) {
            val inner = place.copy(axis = if (node.type == "row") Axis.Row else Axis.Column)
            return children.any { it.type != "spacer" && shows(it, inner) }
        }
        return true
    }

    // Pressing ----------------------------------------------------------------------------------

    /** Nothing answers: the viewer can't, or an answer is on its way. */
    val locked: Boolean get() = disabled || busy

    fun sending(name: String): Boolean = busy && state.sent == name

    fun find(id: String?): ViewNode? = view.find(id)

    /** The values the fields under [scope] send, by name; an empty one is left out. */
    fun collect(scope: ViewNode?): JsonObject {
        val out = linkedMapOf<String, JsonElement>()
        if (scope == null) return JsonObject(out)
        for (f in fieldsIn(scope)) typed(f, answerOf(f))?.let { out[f.fieldName] = it }
        return JsonObject(out)
    }

    /** A field's answer: what it holds, with the person's own words in place of "Other…". */
    fun answerOf(f: ViewNode): Raw {
        val name = f.fieldName
        val held = state.values[name] ?: initial(f)
        if (name !in state.otherOpen) return held
        val own = state.others[name].orEmpty().trim().ifEmpty { OTHER }
        return if (held is Raw.Many) Raw.Many(held.values.filter { it != OTHER } + own) else Raw.Text(own)
    }

    /** Checks the fields under [scope]; shows what is wrong and returns false. */
    fun valid(scope: ViewNode): Boolean {
        val fields = fieldsIn(scope)
        val found = mutableMapOf<String, String>()
        for (f in fields) problem(f, answerOf(f), locale, words)?.let { found[f.fieldName] = it }
        for (f in fields) state.errors.remove(f.fieldName)
        state.errors.putAll(found)
        return found.isEmpty()
    }

    fun emit(name: String, node: ViewNode, action: Action, values: JsonObject) {
        if (locked || state.held) return
        state.held = true
        state.sent = name
        onAction(UiAction(node.id, action, values))
    }

    fun press(node: ViewNode, place: Place) {
        val action = node.action ?: return
        when (action.kind) {
            "answer" -> {
                val group = place.group
                if (group?.field != null) pickCard(group, node) else emit(node.id, node, action, collect(view))
            }

            "tool" -> emit(node.id, node, action, collect(view))

            "submit" -> submit(node, find(action.form) ?: view)

            "next", "back", "skip" -> (find(action.form) ?: place.stepper)?.let { move(it, action.kind, node) }

            "copy" -> {
                copy(action.text ?: node.props.str("text").orEmpty())
                if (node.id !in state.copied) state.copied += node.id
            }

            "dismiss" -> state.dismissed = true

            "link" -> action.url?.let { url -> safeHref(resolve(url))?.let(onLink) }
        }
    }

    /** Sends the fields under [scope] once they pass; [sentAs] names what shows it going. */
    fun submit(node: ViewNode, scope: ViewNode?, sentAs: String = node.id) {
        if (scope == null || locked || state.held) return
        if (!valid(scope)) {
            // A stepped form goes back to the first field that needs the person.
            if (scope.type == "stepper") {
                val first = pages(scope).indexOfFirst { it.fieldName in state.errors }
                if (first >= 0) goTo(scope, first)
            }
            return
        }
        emit(sentAs, node, node.action ?: return, collect(scope))
    }

    fun toggleOther(name: String, only: Boolean) {
        if (name in state.otherOpen && !only) {
            state.otherOpen.remove(name)
        } else if (name !in state.otherOpen) {
            state.otherOpen += name
        }
    }

    /** A card in a group: several toggle, "Other…" opens its box, one answers at once. */
    fun pickCard(group: ViewNode, card: ViewNode) {
        if (locked || state.held) return
        val name = group.fieldName
        val value = card.action?.value.plain()
        if (value == OTHER) {
            toggleOther(name, !group.isMany())
            if (!group.isMany()) state.set(name, Raw.Text(""))
            return
        }
        if (group.isMany()) {
            val now = (state.values[name] as? Raw.Many)?.values.orEmpty()
            state.set(name, Raw.Many(if (value in now) now - value else now + value))
            return
        }
        state.closeOther(name)
        state.set(name, Raw.Text(value))
        emit(card.id, card, card.action ?: return, JsonObject(mapOf(name to JsonPrimitive(value))))
    }

    /** The submit button that sends a group. */
    fun submitFor(group: ViewNode): ViewNode? = walk(view) { it.action?.kind == "submit" && it.action.form == group.id }

    /** A single choice answers with a tap: its submit shows only once "Other…" is open. */
    fun submitWaits(node: ViewNode): Boolean {
        val scope = find(node.action?.form) ?: return false
        if (scope.type != "choice_group" || scope.isMany()) return false
        return scope.fieldName !in state.otherOpen
    }

    /** A submit for a group or gallery with nothing picked can't be pressed yet. */
    fun nothingChosen(node: ViewNode): Boolean {
        val scope = find(node.action?.form) ?: return false
        if (scope.type != "choice_group" && scope.type != "gallery") return false
        return when (val answer = answerOf(scope)) {
            is Raw.Many -> answer.values.isEmpty()
            is Raw.Text -> answer.value.isEmpty()
            is Raw.Flag -> false
        }
    }

    // A stepped form ----------------------------------------------------------------------------

    fun pages(stepper: ViewNode): List<ViewNode> = stepper.children.orEmpty().filter { it.field != null && it.type in FIELD_TYPES }

    /** A field whose tap answers it (one of several, no "Other…" words open): no Next. */
    fun taps(field: ViewNode): Boolean = field.type == "radio_group" && field.fieldName !in state.otherOpen

    fun goTo(stepper: ViewNode, step: Int) {
        state.steps[stepper.id] = step
        state.moved = stepper.id
    }

    @Suppress("CyclomaticComplexMethod")
    fun move(stepper: ViewNode, kind: String, pressed: ViewNode? = null, sentAs: String? = null) {
        if (locked || state.held) return
        val pages = pages(stepper)
        val review = look(stepper).props.bool("review") && pages.size > 1
        val step = state.steps[stepper.id] ?: 0
        if (kind == "back") return goTo(stepper, maxOf(0, step - 1))
        val page = pages.getOrNull(step) ?: return
        val name = page.fieldName
        if (kind == "skip") {
            state.values[name] = initial(page.copy(field = page.field?.copy(default = null)))
            state.touched.remove(name)
            state.closeOther(name)
            state.errors.remove(name)
            return goTo(stepper, step + 1)
        }
        if (!valid(page)) return
        if (name !in state.touched) state.touched += name
        if (pages.size == 1 || (!review && step == pages.size - 1)) {
            stepperSubmit(stepper)?.let { submit(it, stepper, sentAs ?: pressed?.id ?: it.id) }
            return
        }
        goTo(stepper, step + 1)
    }

    fun stepperSubmit(stepper: ViewNode): ViewNode? {
        val test = { n: ViewNode -> n.action?.kind == "submit" && (n.action.form == null || n.action.form == stepper.id) }
        return walk(stepper, test) ?: walk(view, test)
    }

    /** What a field's answer reads as: an option's name, Yes or No, or what was typed. */
    @Suppress("ReturnCount")
    fun shown(field: ViewNode): String? {
        val raw = answerOf(field)
        val props = look(field).props
        if (raw is Raw.Flag || field.field?.kind == "boolean") {
            val yes = when (raw) {
                is Raw.Flag -> raw.value
                is Raw.Text -> if (raw.value.isEmpty()) return null else raw.value == "true"
                is Raw.Many -> return null
            }
            return if (yes) say(props["yes_label"]).ifEmpty { w("chat.form.yes") } else say(props["no_label"]).ifEmpty { w("chat.form.no") }
        }
        val options = optionsOf(field, props)
        val named = { v: String -> options.firstOrNull { it.value == v }?.let { say(it.label) } ?: v }
        return when (raw) {
            is Raw.Many -> raw.values.map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.joinToString(if (rtl) "، " else ", ") { named(it) }
            is Raw.Text -> raw.value.trim().takeIf { it.isNotEmpty() }?.let(named)
            is Raw.Flag -> null
        }
    }

    fun label(field: ViewNode): String = say(look(field).props["label"]).ifEmpty { field.fieldName }

    fun optionsOf(node: ViewNode, props: JsonObject): List<Option> {
        if (node.field?.kind == "boolean") {
            return listOf(
                Option("true", JsonPrimitive(say(props["yes_label"]).ifEmpty { w("chat.form.yes") })),
                Option("false", JsonPrimitive(say(props["no_label"]).ifEmpty { w("chat.form.no") })),
            )
        }
        return node.field?.options.orEmpty()
    }
}

private fun walk(n: ViewNode, test: (ViewNode) -> Boolean): ViewNode? {
    if (test(n)) return n
    for (c in n.children.orEmpty()) walk(c, test)?.let { return it }
    return null
}

internal fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

internal fun JsonObject?.bool(key: String): Boolean = (this?.get(key) as? JsonPrimitive)?.booleanOrNull == true
