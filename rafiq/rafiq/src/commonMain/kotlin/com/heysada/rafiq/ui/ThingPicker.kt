package com.heysada.rafiq.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.model.Mention
import com.heysada.rafiq.model.Thing
import com.heysada.rafiq.model.ThingKind
import kotlinx.coroutines.delay

/** How many things one message may point at (the server's limit). */
internal const val MAX_POINTED = 10

/** A pause after the last key before the list is asked for again. */
private const val TYPING_PAUSE_MILLIS = 250L

/** The longest `@words` the list searches for: a title of a few words, not a sentence. */
private const val MAX_QUERY = 48

/** Of the words after `@`, how many spaces it may hold before it is only text. */
private const val MAX_SPACES = 5

/** The highlight's background, over the primary colour. */
private const val MARK_ALPHA = 0.12f

/**
 * Something the composer can `@`: the assistant, a member, or one of the product's things. Its
 * [label] goes into the text as `@label`; the text keeps it, and a send names what is still there.
 */
internal data class Pick(val label: String, val mention: Mention? = null, val thing: Thing? = null, val note: String = "") {
    val key: String get() = thing?.uri ?: mention?.let { it.kind.name + ":" + it.id } ?: label
}

/**
 * The `@words` being typed at the cursor, if any: where its `@` is and the words after it. The
 * words may hold spaces (`@winter offer` finds a post by its title); a new line, another `@`, or a
 * pick already written there (`@Launch ` with more after it) ends it.
 */
internal fun mentionQuery(value: TextFieldValue, picked: Collection<String> = emptyList()): Pair<Int, String>? {
    val before = value.text.substring(0, value.selection.start.coerceIn(0, value.text.length))
    val at = before.lastIndexOf('@')
    if (at < 0 || (at > 0 && !before[at - 1].isWhitespace())) return null
    val word = before.substring(at + 1)
    val text = '\n' in word || word.startsWith(" ")
    if (text || word.length > MAX_QUERY || word.count { it == ' ' } > MAX_SPACES) return null
    if (picked.any { word.startsWith(it) && word.length > it.length }) return null
    return at to word
}

/** The text with [query]'s `@words` swapped for `@label `, and where the cursor goes after it. */
internal fun inserted(value: TextFieldValue, query: Pair<Int, String>, label: String): TextFieldValue {
    val (start, word) = query
    val text = value.text
    val rest = text.substring((start + 1 + word.length).coerceAtMost(text.length)).removePrefix(" ")
    val mention = "@$label "
    return TextFieldValue(text.substring(0, start) + mention + rest, androidx.compose.ui.text.TextRange(start + mention.length))
}

/**
 * The `@` list over the composer, as in the Claude app: the people and the assistant whose names
 * hold each of [word]'s words, and the product's things the server finds for them (every kind,
 * every word, in the server's order).
 * A tap is [onPick]; nothing is shown while nothing matches a word of more than one part. The
 * composer gives it only the room the field leaves (the keyboard up), so the field stays in view.
 */
@Composable
internal fun MentionList(rafiq: Rafiq, word: String, people: List<Pick>, onPick: (Pick) -> Unit, modifier: Modifier = Modifier) {
    val strings = rafiqStrings
    var found by remember(rafiq) { mutableStateOf<List<Thing>>(emptyList()) }
    var kinds by remember(rafiq) { mutableStateOf<List<ThingKind>>(emptyList()) }
    var asked by remember(rafiq) { mutableStateOf<String?>(null) }
    LaunchedEffect(rafiq, word) {
        if (word.isNotEmpty()) delay(TYPING_PAUSE_MILLIS)
        runCatching { rafiq.api.things(query = word.trim()) }.onSuccess {
            found = it.things
            kinds = it.kinds.ifEmpty { kinds }
        }
        asked = word
    }
    val q = word.trim()
    val titles = kinds.associate { it.kind to it.title }
    val words = q.split(' ').filter { it.isNotEmpty() }
    // People are matched here, word by word; things come as the server found and ranked them.
    val matches = people.filter { pick -> words.all { pick.label.contains(it, ignoreCase = true) } } +
        found.map { Pick(it.title, thing = it, note = titles[it.kind] ?: it.kind) }
    // A word of more than one part that matches nothing is likely just text with an `@` in it.
    if (matches.isEmpty() && (q.contains(' ') || asked != word)) return
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("mention-picker"),
    ) {
        if (matches.isEmpty()) {
            Text(
                strings.noMatches,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp, 14.dp),
            )
            return@Surface
        }
        LazyColumn(Modifier.heightIn(max = 264.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
            items(matches, key = { it.key }) { pick ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(pick) }.padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag(pick.thing?.let { "thing-" + it.uri } ?: ("mention-" + pick.label)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Initial(pick.label)
                    Column(Modifier.weight(1f)) {
                        Text(pick.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        val note = pick.thing?.description?.takeIf { it.isNotBlank() }?.let { pick.note + " · " + it } ?: pick.note
                        if (note.isNotBlank()) {
                            Text(
                                note,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A round mark with a name's first letter, for a row of the `@` list. */
@Composable
private fun Initial(label: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(32.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label.trim().take(1).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** Shows each written `@label` of [labels] highlighted, as a mention, and leaves the text as typed. */
internal class MentionHighlight(private val labels: List<String>, private val colour: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(highlighted(text.text, labels, colour), OffsetMapping.Identity)

    override fun equals(other: Any?): Boolean = other is MentionHighlight && other.labels == labels && other.colour == colour

    override fun hashCode(): Int = labels.hashCode() * 31 + colour.hashCode()
}

internal fun highlighted(text: String, labels: List<String>, colour: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    val style = SpanStyle(color = colour, background = colour.copy(alpha = MARK_ALPHA), fontWeight = FontWeight.Medium)
    labels.filter { it.isNotEmpty() }.forEach { label ->
        val mark = "@$label"
        var from = text.indexOf(mark)
        while (from >= 0) {
            addStyle(style, from, from + mark.length)
            from = text.indexOf(mark, from + mark.length)
        }
    }
}

/** A thing an ask put in the composer, as a chip the person can take away. */
@Composable
internal fun PointedChip(thing: Thing, onRemove: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.clickable(onClick = onRemove).testTag("pointed-" + thing.uri),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("@" + thing.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(max = 200.dp))
            Icon(RafiqIcons.Close, rafiqStrings.cancel, Modifier.padding(start = 4.dp).size(14.dp))
        }
    }
}

/** The things a sent message points at, under its words. */
@Composable
internal fun PointedLine(things: List<Thing>) {
    Text(
        things.joinToString(" · ") { "@" + it.title },
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag("things"),
    )
}
