package ui.view

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The words around a field: its label (with the required mark), hint and what is wrong. */
@Composable
private fun Label(node: ViewNode, props: JsonObject, ctx: Ctx, question: Boolean = false) {
    val label = ctx.say(props["label"])
    if (label.isEmpty()) return
    val ink = LocalInk.current
    val mark = props["required_mark"] != JsonPrimitive(false) && node.field?.required == true
    val size = if (question) ink.size else (ctx.tokens.lengthAt("font.size.label") ?: (ink.size.value * 0.92f)).sp
    val req = ctx.tokens.colorAt("component.input.required_mark") ?: ctx.tokens.colorAt("color.danger") ?: Color.Red
    Row {
        Words(label, ink = ink.copy(weight = FontWeight.SemiBold, size = size))
        if (mark) Words("*", Modifier.padding(start = 4.dp), ink.copy(weight = FontWeight.SemiBold, size = size, color = req))
    }
}

@Composable
private fun Hint(said: String, ctx: Ctx) {
    if (said.isEmpty()) return
    val ink = LocalInk.current
    Words(said, ink = ink.copy(color = ctx.tokens.colorAt("color.muted") ?: ink.color, size = (ctx.tokens.lengthAt("font.size.hint") ?: 12.32f).sp))
}

@Composable
private fun Problem(node: ViewNode, ctx: Ctx) {
    val error = ctx.state.errors[node.fieldName] ?: return
    val ink = LocalInk.current
    Words(
        error,
        Modifier.testTag("${node.id}~error").semantics { this.error(error) },
        ink.copy(color = ctx.tokens.colorAt("color.danger") ?: Color.Red, size = (ctx.tokens.lengthAt("font.size.hint") ?: 12.32f).sp),
    )
}

/** A field's wrapper takes its width and the gap; its box the rest. */
private fun Look.split(): Pair<Style, Look> {
    val wrap = style.filterKeys { it in setOf("gap", "width", "max_width", "opacity") }
    return wrap to copy(style = style - wrap.keys)
}

private val KEYBOARD = mapOf("email" to KeyboardType.Email, "phone" to KeyboardType.Phone, "url" to KeyboardType.Uri, "secret" to KeyboardType.Password)

@Composable
internal fun Input(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val (wrapStyle, boxLook) = look.split()
    val wrap = ctx.read(wrapStyle)
    val field = node.field
    val name = node.fieldName
    val kind = field?.kind ?: look.props.str("kind") ?: "text"
    val value = (ctx.state.values[name] as? Raw.Text)?.value.orEmpty()
    val invalid = name in ctx.state.errors
    val source = remember { MutableInteractionSource() }
    val on = statesOf(source, off = ctx.locked, invalid = invalid)
    val read = ctx.read(boxLook.at(on - "hover" - "pressed"))
    val ink = read.ink(LocalInk.current)
    val numeric = node.type == "number_field" || kind == "number" || kind == "integer"
    val date = node.type == "date_field"
    val multiline = node.type == "text_field" && kind == "multiline"
    val placeholder = ctx.say(look.props["placeholder"]).ifEmpty { if (date) DATE_HINTS[kind] ?: "" else "" }
    var picking by remember { mutableStateOf(false) }
    val picker = ctx.datePicker.takeIf { date && kind == "date" }
    Column(Modifier.tagged(node).sized(wrap, place, node.type).box(wrap), verticalArrangement = Arrangement.spacedBy(wrap.gap())) {
        Label(node, look.props, ctx)
        val box = Modifier.fillMaxWidth().box(read).let { if (multiline) it.heightIn(min = (ctx.tokens.lengthAt("component.input.multiline_min_height") ?: 72f).dp) else it }
        val textStyle = ink.style().copy(textDirection = if (numeric || date) TextDirection.Ltr else TextDirection.ContentOrLtr)
        BasicTextField(
            value = value,
            onValueChange = { ctx.state.set(name, Raw.Text(it)) },
            modifier = box.testTag("${node.id}~box").semantics { if (invalid) stateDescription = "invalid" }.let {
                if (picker != null && !ctx.locked) it.clickable { picking = true } else it
            },
            enabled = !ctx.locked,
            readOnly = picker != null,
            textStyle = textStyle,
            singleLine = !multiline,
            interactionSource = source,
            cursorBrush = SolidColor(ink.color),
            visualTransformation = if (kind == "secret") PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    numeric -> if (kind == "integer") KeyboardType.Number else KeyboardType.Decimal
                    else -> KEYBOARD[kind] ?: KeyboardType.Text
                },
                imeAction = if (place.stepper != null && !multiline) ImeAction.Next else ImeAction.Default,
            ),
            // Enter in a stepped form's box moves on, as Next does.
            keyboardActions = KeyboardActions(onNext = { place.stepper?.let { ctx.move(it, "next") } }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) Words(placeholder, ink = ink.copy(color = ctx.tokens.colorAt("color.muted") ?: ink.color))
                    inner()
                }
            },
        )
        Hint(ctx.say(look.props["hint"]), ctx)
        Problem(node, ctx)
    }
    if (picking && picker != null) {
        picker(kind, value) { picked ->
            picking = false
            if (picked != null) ctx.state.set(name, Raw.Text(picked))
        }
    }
}

private val DATE_HINTS = mapOf("date" to "YYYY-MM-DD", "time" to "HH:MM", "datetime" to "YYYY-MM-DD HH:MM")

@Composable
internal fun Select(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val (wrapStyle, boxLook) = look.split()
    val wrap = ctx.read(wrapStyle)
    val name = node.fieldName
    val many = node.isMany()
    val held = ctx.state.values[name]
    val chosen = when (held) {
        is Raw.Many -> held.values
        is Raw.Text -> listOfNotNull(held.value.takeIf { it.isNotEmpty() })
        is Raw.Flag -> listOf(held.value.toString())
        null -> emptyList()
    }
    val options = ctx.optionsOf(node, look.props)
    val invalid = name in ctx.state.errors
    val source = remember { MutableInteractionSource() }
    val on = statesOf(source, off = ctx.locked, invalid = invalid)
    val read = ctx.read(boxLook.at(on - "hover" - "pressed"))
    val ink = read.ink(LocalInk.current)
    var open by remember { mutableStateOf(false) }
    val shown = chosen.mapNotNull { v -> options.firstOrNull { it.value == v }?.let { ctx.say(it.label) } }.joinToString(", ")
    val muted = ctx.tokens.colorAt("color.muted") ?: ink.color
    Column(Modifier.tagged(node).sized(wrap, place, node.type).box(wrap), verticalArrangement = Arrangement.spacedBy(wrap.gap())) {
        Label(node, look.props, ctx)
        Box {
            Row(
                Modifier.fillMaxWidth().box(read).testTag("${node.id}~box")
                    .clickable(source, indication = null, enabled = !ctx.locked, role = Role.DropdownList) { open = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Words(shown.ifEmpty { ctx.say(look.props["placeholder"]) }, Modifier.weight(1f), if (shown.isEmpty()) ink.copy(color = muted) else ink)
                UiIcon("chevron_end", muted, 14.dp, Modifier.padding(start = 6.dp))
            }
            if (open) {
                Popup(onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                    val ground = ctx.tokens.colorAt("color.background") ?: Color.White
                    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
                    Column(
                        Modifier.width(260.dp).clip(RoundedCornerShape(8.dp)).drawBehind {
                            drawRoundRect(ground, cornerRadius = CornerRadius(8.dp.toPx()))
                            drawRoundRect(border, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }.padding(vertical = 4.dp),
                    ) {
                        for (o in options) {
                            val picked = o.value in chosen
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (many) {
                                        ctx.state.set(name, Raw.Many(if (picked) chosen - o.value else chosen + o.value))
                                    } else {
                                        ctx.state.set(name, Raw.Text(o.value))
                                        open = false
                                    }
                                }.padding(horizontal = 12.dp, vertical = 8.dp).testTag("${node.id}~${o.value}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Words(ctx.say(o.label), Modifier.weight(1f), LocalInk.current)
                                if (picked) UiIcon("check", ctx.tokens.colorAt("color.primary") ?: ink.color, 16.dp)
                            }
                        }
                    }
                }
            }
        }
        Hint(ctx.say(look.props["hint"]), ctx)
        Problem(node, ctx)
    }
}

@Composable
internal fun Check(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val name = node.fieldName
    val checked = (ctx.state.values[name] as? Raw.Flag)?.value == true
    val read = ctx.read(look.style)
    val primary = ctx.tokens.colorAt("color.primary") ?: Color.Blue
    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    val ground = ctx.tokens.colorAt("color.background") ?: Color.White
    val ink = read.ink(LocalInk.current)
    Column(Modifier.tagged(node).sized(read, place, node.type)) {
        Row(
            Modifier.clickable(enabled = !ctx.locked, role = if (node.type == "switch") Role.Switch else Role.Checkbox) { ctx.state.set(name, Raw.Flag(!checked)) }
                .semantics { selected = checked },
            horizontalArrangement = Arrangement.spacedBy(read.gap()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (node.type == "switch") {
                Box(
                    Modifier.size(34.dp, 20.dp).drawBehind {
                        drawRoundRect(if (checked) primary else border, cornerRadius = CornerRadius(size.height / 2))
                        val r = 8.dp.toPx()
                        val x = if (checked == (layoutDirection == LayoutDirection.Ltr)) size.width - 2.dp.toPx() - r else 2.dp.toPx() + r
                        drawCircle(ground, r, Offset(x, size.height / 2))
                    },
                )
            } else {
                Box(
                    Modifier.size(18.dp).drawBehind {
                        val rr = CornerRadius(3.dp.toPx())
                        if (checked) drawRoundRect(primary, cornerRadius = rr) else drawRoundRect(border, cornerRadius = rr, style = Stroke(1.5.dp.toPx()))
                    },
                    contentAlignment = Alignment.Center,
                ) { if (checked) UiIcon("check", ground, 14.dp, stroke = 3f) }
            }
            Words(ctx.say(look.props["label"]), ink = ink)
        }
        Hint(ctx.say(look.props["hint"]), ctx)
        Problem(node, ctx)
    }
}

/** "Other…"'s text box: the person's own answer. Done (the keyboard's) does what [done] does. */
@Composable
private fun OtherBox(name: String, placeholder: String, ctx: Ctx, done: (() -> Unit)?) {
    val hint = placeholder.ifEmpty { ctx.w("chat.form.other_hint") }
    val ink = LocalInk.current
    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    val ground = ctx.tokens.colorAt("color.background") ?: Color.White
    val radius = ctx.tokens.lengthAt("radius.option") ?: 12f
    val value = ctx.state.others[name].orEmpty()
    BasicTextField(
        value = value,
        onValueChange = { ctx.state.others[name] = it.take(OTHER_CHARS) },
        enabled = !ctx.locked,
        singleLine = true,
        textStyle = ink.style().copy(textDirection = TextDirection.ContentOrLtr),
        cursorBrush = SolidColor(ink.color),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
        modifier = Modifier.fillMaxWidth().heightIn(min = (ctx.tokens.lengthAt("component.option.min_height") ?: 44f).dp)
            .drawBehind {
                drawRoundRect(ground, cornerRadius = CornerRadius(radius.dp.toPx()))
                drawRoundRect(border, cornerRadius = CornerRadius(radius.dp.toPx()), style = Stroke(1.dp.toPx()))
            }
            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("other~$name").semantics { contentDescription = hint },
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Words(hint, ink = ink.copy(color = ctx.tokens.colorAt("color.muted") ?: ink.color))
                inner()
            }
        },
    )
}

/**
 * One option as a card: its picture, its words and a mark (a tick once picked, an arrow where
 * a tap answers, a working glyph while the answer goes).
 */
@Composable
private fun OptionCard(
    tag: String,
    look: Look,
    ctx: Ctx,
    label: String,
    description: String?,
    image: String?,
    on: Boolean,
    goes: Boolean,
    sending: Boolean,
    pick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val states = statesOf(source, off = ctx.locked, selected = on, busy = sending)
    val read = ctx.read(look.at(states))
    val ink = read.ink(LocalInk.current)
    val mark = look.props.str("mark") ?: "auto"
    val markColor = if (on) ctx.tokens.colorAt("color.primary") ?: ink.color else ctx.tokens.colorAt("component.option.mark") ?: ctx.tokens.colorAt("color.muted") ?: ink.color
    val src = image?.let(ctx.resolve)
    val m = Modifier.fillMaxWidth().box(read, pad = src == null).testTag(tag)
        .hoverable(source)
        .clickable(source, indication = null, enabled = !ctx.locked, role = Role.RadioButton, onClick = pick)
        .semantics { selected = on }
    val words = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Words(label, ink = ink.copy(weight = FontWeight.SemiBold))
            if (!description.isNullOrEmpty()) {
                Words(description, ink = ink.copy(color = ctx.tokens.colorAt("color.muted") ?: ink.color, size = (ctx.tokens.lengthAt("font.size.description") ?: 12.6f).sp))
            }
        }
    }
    CompositionLocalProvider(LocalInk provides ink) {
        if (src != null) {
            Box {
                Column(m.padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(read.gap())) {
                    val r = ctx.tokens.lengthAt("radius.option_picture") ?: 7.2f
                    AsyncImage(
                        src,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(r.dp)),
                    )
                    words(Modifier.padding(horizontal = 6.dp))
                }
                ExpandButton(ctx, listOf(UiPicture(src, label)), 0, Modifier.align(Alignment.TopEnd))
            }
        } else {
            Row(m, horizontalArrangement = Arrangement.spacedBy(read.gap()), verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f))
                when {
                    sending -> Spin(markColor, 14.dp)
                    mark == "none" -> Unit
                    on && (mark == "auto" || mark == "check") -> UiIcon("check", markColor, 16.dp)
                    (goes && mark == "auto") || mark == "chevron" -> UiIcon("chevron_end", markColor, 16.dp, mirror = true)
                }
            }
        }
    }
}

/** A radio group or a multi-select: its options as cards (or a plain list), one tap each. */
@Composable
internal fun Cards(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val props = look.props
    val name = node.fieldName
    val many = node.isMany()
    val boolean = node.field?.kind == "boolean"
    val options = ctx.optionsOf(node, props)
    val held = ctx.state.values[name]
    val shown = name in ctx.state.touched || node.field?.default != null
    val list: List<String> = if (!shown) {
        emptyList()
    } else {
        when (held) {
            is Raw.Many -> held.values
            is Raw.Text -> listOf(held.value)
            is Raw.Flag -> listOf(held.value.toString())
            null -> emptyList()
        }
    }
    val open = name in ctx.state.otherOpen
    val optionLook = ctx.look(ViewNode(id = "${node.id}~o", type = "option_card"))
    val read = ctx.read(look.at(if (ctx.locked) setOf("disabled") else emptySet()))
    val plain = props.str("layout") == "list"
    val pick = { value: String ->
        when {
            value == OTHER -> ctx.toggleOther(name, !many)

            many -> {
                val now = (held as? Raw.Many)?.values.orEmpty()
                ctx.state.set(name, Raw.Many(if (value in now) now - value else now + value))
            }

            else -> {
                ctx.state.closeOther(name)
                ctx.state.set(name, if (boolean) Raw.Flag(value == "true") else Raw.Text(value))
                place.stepper?.let { ctx.move(it, "next", null, "${node.id}~$value") }
            }
        }
    }
    Column(Modifier.tagged(node).sized(read, place, node.type).box(read), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(node, props, ctx, question = true)
            Hint(ctx.say(props["hint"]), ctx)
            if (many) Hint(ctx.say(props["several_hint"]), ctx)
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (plain) 6.dp else read.gap())) {
            for (o in options) {
                val on = if (o.value == OTHER) open else o.value in list
                if (plain) {
                    PlainOption(node, ctx.say(o.label), many, on, ctx) { pick(o.value) }
                } else {
                    OptionCard(
                        tag = "${node.id}~${o.value}",
                        look = optionLook,
                        ctx = ctx,
                        label = ctx.say(o.label),
                        description = ctx.say(o.description).ifEmpty { null },
                        image = o.image,
                        on = on,
                        goes = !many && o.value != OTHER && !ctx.locked,
                        sending = ctx.sending("${node.id}~${o.value}"),
                    ) { pick(o.value) }
                }
            }
        }
        if (open && !ctx.disabled) OtherBox(name, ctx.say(props["other_placeholder"]), ctx) { place.stepper?.let { ctx.move(it, "next") } }
        Problem(node, ctx)
    }
}

@Composable
private fun PlainOption(node: ViewNode, label: String, many: Boolean, on: Boolean, ctx: Ctx, pick: () -> Unit) {
    val primary = ctx.tokens.colorAt("color.primary") ?: Color.Blue
    val border = ctx.tokens.colorAt("color.border") ?: Color.LightGray
    Row(
        Modifier.clickable(enabled = !ctx.locked, role = if (many) Role.Checkbox else Role.RadioButton, onClick = pick).semantics { selected = on }.testTag("${node.id}~$label"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(16.dp).drawBehind {
                if (many) {
                    val rr = CornerRadius(3.dp.toPx())
                    if (on) drawRoundRect(primary, cornerRadius = rr) else drawRoundRect(border, cornerRadius = rr, style = Stroke(1.5.dp.toPx()))
                } else {
                    drawCircle(if (on) primary else border, style = Stroke(1.5.dp.toPx()))
                    if (on) drawCircle(primary, size.minDimension / 4)
                }
            },
        )
        Words(label)
    }
}

@Composable
internal fun OptionCardNode(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val group = place.group
    val name = group?.fieldName.orEmpty()
    val value = (node.action?.value ?: node.props?.get("value")).plain()
    val many = group?.isMany() == true
    val held = if (group != null) ctx.state.values[name] else null
    val on = when {
        value == OTHER -> name in ctx.state.otherOpen
        held is Raw.Many -> value in held.values
        held is Raw.Text -> held.value == value && value.isNotEmpty()
        else -> false
    }
    OptionCard(
        tag = node.id,
        look = look,
        ctx = ctx,
        label = ctx.say(look.props["label"]),
        description = ctx.say(look.props["description"]).ifEmpty { null },
        image = look.props.str("image"),
        on = on,
        goes = !many && value != OTHER && !ctx.locked,
        sending = ctx.sending(node.id),
    ) { ctx.press(node, place) }
}

@Composable
internal fun ChoiceGroup(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val name = node.fieldName
    val open = name in ctx.state.otherOpen
    val send = {
        ctx.submitFor(node)?.let { ctx.press(it, place) }
        Unit
    }
    Column(Modifier.tagged(node).sized(read, place, node.type).box(read), verticalArrangement = Arrangement.spacedBy(read.gap())) {
        val inner = place.copy(axis = Axis.Column, group = node, stretch = true, weight = null)
        for (c in node.children.orEmpty()) Node(c, inner, ctx)
        if (open && !ctx.disabled) OtherBox(name, ctx.say(look.props["other_placeholder"]), ctx, send)
        Problem(node, ctx)
    }
}

@Composable
internal fun Stepper(node: ViewNode, place: Place, ctx: Ctx) {
    val look = ctx.look(node)
    val read = ctx.read(look.style)
    val props = look.props
    val pages = ctx.pages(node)
    val chrome = node.children.orEmpty().filter { it !in pages }
    val inner = Place(axis = Axis.Column, stepper = node, stretch = true)
    val muted = ctx.tokens.colorAt("color.muted") ?: LocalInk.current.color
    val modifier = Modifier.tagged(node).sized(read, place, node.type).box(read)
    if (props.str("mode") == "all") {
        val hide = { b: ViewNode -> b.action?.kind in setOf("next", "back", "skip") }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(read.gap())) {
            for (p in pages) Node(p, inner, ctx)
            for (c in chrome) Node(c, inner.copy(hide = hide), ctx)
        }
        return
    }
    val many = pages.size > 1
    if (ctx.disabled) {
        // Not this viewer's to answer, or answered: what was asked, and any answers given here.
        Column(modifier.semantics { stateDescription = "closed" }) {
            Review(pages.map { p -> ctx.label(p) to (if (p.fieldName in ctx.state.touched) ctx.shown(p) else null) }, ctx, null, null, null)
        }
        return
    }
    val review = props.bool("review") && many
    val last = if (review) pages.size else pages.size - 1
    val step = minOf(ctx.state.steps[node.id] ?: 0, maxOf(0, last))
    val onReview = review && step == pages.size
    val current = if (onReview) null else pages.getOrNull(step)
    val taps = current?.let { ctx.taps(it) } ?: false
    val required = current?.field?.required == true
    val hide = { b: ViewNode ->
        val kind = b.action?.kind
        if (b.action?.form != null && b.action.form != node.id) {
            false
        } else {
            when (kind) {
                "back" -> !(many && step > 0)
                "skip" -> !(many && !onReview && !required)
                "next" -> !(many && !onReview && !taps && (review || step < pages.size - 1))
                "submit" -> !(onReview || (!taps && (!many || (!review && step == pages.size - 1))))
                else -> false
            }
        }
    }
    val countInk = LocalInk.current.copy(
        color = muted,
        size = (ctx.tokens.lengthAt("component.stepper.count_size") ?: 11.48f).sp,
        weight = FontWeight.SemiBold,
        letterSpacing = (ctx.tokens.lengthAt("component.stepper.count_letter_spacing") ?: 0.23f).sp,
    )
    Column(modifier.semantics { stateDescription = if (onReview) "review" else "step $step" }, verticalArrangement = Arrangement.spacedBy(read.gap())) {
        if (many && !onReview) Words(ctx.say(props["count_text"], mapOf("i" to step + 1, "n" to pages.size)), ink = countInk)
        if (onReview) {
            Words(ctx.say(props["review_title"]), ink = countInk)
            Review(
                pages.map { p -> ctx.label(p) to ctx.shown(p) },
                ctx,
                ctx.say(props["skipped_text"]),
                { q -> ctx.say(props["change_text"], mapOf("name" to q)) },
            ) { i -> ctx.goTo(node, i) }
        } else if (current != null) {
            Node(current, inner, ctx)
        }
        for (c in chrome) Node(c, inner.copy(hide = hide), ctx)
    }
}

/** A form's questions and answers, each with a Change button when [change] is given. */
@Composable
private fun Review(rows: List<Pair<String, String?>>, ctx: Ctx, skipped: String?, changeText: ((String) -> String)? = null, change: ((Int) -> Unit)?) {
    val ink = LocalInk.current
    val muted = ctx.tokens.colorAt("color.muted") ?: ink.color
    val border = (ctx.tokens.colorAt("color.border") ?: Color.LightGray).let { it.copy(alpha = it.alpha * 0.6f) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, (q, a) ->
            val rule = if (i < rows.size - 1) Modifier.drawBehind { drawLine(border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) } else Modifier
            LabelRow({ room -> (room * 0.34f).coerceIn(88f, 200f) }, 10.dp, Modifier.fillMaxWidth().then(rule).padding(vertical = 6.dp).testTag("review~$i")) {
                Words(q, ink = ink.copy(color = muted, size = ink.size * 0.92f))
                Box {
                    if (a != null) {
                        Words(a, ink = ink.copy(weight = FontWeight.SemiBold))
                    } else if (skipped != null) {
                        Words(skipped, ink = ink.copy(color = muted))
                    }
                }
                if (change != null) {
                    val label = changeText?.invoke(q) ?: q
                    Box(
                        Modifier.size(26.dp).clip(RoundedCornerShape(50)).clickable(enabled = !ctx.locked, role = Role.Button) { change(i) }
                            .semantics { contentDescription = label }.testTag("change~$i"),
                        contentAlignment = Alignment.Center,
                    ) { UiIcon("edit", muted, 14.dp) }
                }
            }
        }
    }
}
