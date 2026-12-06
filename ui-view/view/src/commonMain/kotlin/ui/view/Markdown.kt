package ui.view

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay

// A small markdown: headings, paragraphs, lists, quotes, code, tables, bold, italic and links. Text
// is only ever drawn as text; HTML in a message is shown, never run. `sdk/ui/fixtures/markdown.json`
// is what the three renderers' parsers agree on.

private val INLINE = Regex(
    """(`[^`\n]+`)|(\*\*[^*\n]+\*\*)|(\*[^*\s][^*\n]*\*)|(\[[^\]\n]+\]\([^)\s]+\))|(https?://[^\s<>()]+[^\s<>().,;:!?'"])""",
)
private val BULLET = Regex("""^\s*[-*+]\s+(.*)$""")
private val NUMBER = Regex("""^\s*\d+[.)]\s+(.*)$""")
private val HEADING = Regex("""^(#{1,4})\s+(.*)$""")
private val QUOTE = Regex("""^>\s?(.*)$""")
private val FENCE = Regex("""^ {0,3}(`{3,})\s*([^\s`]*)""")
private val DIVIDER = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$""")
private val CELL = Regex("""(?<!\\)\|""")
private val RTL_LETTER = Regex("""[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]""")

/** How wide a table's column grows before its words wrap. */
private val COLUMN_MAX = 240.dp

/** How long a copy button shows its tick. */
private const val COPIED_MILLIS = 2_000L

/** A link a message may open: the web and mail, nothing that runs. */
public fun safeHref(url: String): String? {
    val u = url.trim()
    val ok = Regex("""^(https?://[^\s/$.?#][^\s]*|mailto:[^\s]+)$""", RegexOption.IGNORE_CASE).matches(u)
    return if (ok) u else null
}

/** A web address's host without `www.`, or null. */
public fun hostOf(url: String): String? = Regex("""^https?://([^/?#:]+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.removePrefix("www.")

internal sealed interface Block {
    data class Paragraph(val lines: List<String>) : Block

    data class Heading(val level: Int, val text: String) : Block

    data class Items(val ordered: Boolean, val items: List<String>) : Block

    data class Quote(val lines: List<String>) : Block

    data class Code(val text: String, val lang: String = "") : Block

    data class Table(val align: List<String>, val head: List<String>, val rows: List<List<String>>) : Block
}

/** A table row's cells: outer pipes dropped, `\|` a pipe of the cell's own. */
private fun cells(row: String): List<String> {
    val trimmed = row.trim().removePrefix("|")
    val bare = if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) trimmed.dropLast(1) else trimmed
    return bare.split(CELL).map { it.trim().replace("\\|", "|") }
}

private fun alignOf(cell: String): String {
    val left = cell.startsWith(":")
    val right = cell.endsWith(":")
    return when {
        left && right -> "center"
        right -> "end"
        left -> "start"
        else -> ""
    }
}

/** A table starts here: a row of cells over a divider of as many. Half typed, it is still words. */
private fun tableAt(rows: List<String>, i: Int): Boolean = '|' in rows[i] &&
    i + 1 < rows.size &&
    '|' in rows[i + 1] &&
    DIVIDER.matches(rows[i + 1]) &&
    cells(rows[i]).size == cells(rows[i + 1]).size

/** The fence that closes one of [opening] backticks: as long, with no language. */
private fun closes(row: String, opening: Int): Boolean {
    val match = FENCE.find(row) ?: return false
    return match.groupValues[1].length >= opening && match.groupValues[2].isEmpty() && row.trim().all { it == '`' }
}

@Suppress("CyclomaticComplexMethod", "ComplexCondition")
internal fun blocks(source: String): List<Block> {
    val rows = source.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    val out = mutableListOf<Block>()
    var i = 0
    fun take(p: Regex): List<String> {
        val taken = mutableListOf<String>()
        while (i < rows.size) {
            val m = p.find(rows[i]) ?: break
            taken += m.groupValues[1]
            i += 1
        }
        return taken
    }
    while (i < rows.size) {
        val row = rows[i]
        when {
            row.isBlank() -> i += 1

            FENCE.containsMatchIn(row) -> {
                val fence = FENCE.find(row)!!
                val code = mutableListOf<String>()
                i += 1
                while (i < rows.size && !closes(rows[i], fence.groupValues[1].length)) {
                    code += rows[i]
                    i += 1
                }
                i += 1
                out += Block.Code(code.joinToString("\n"), fence.groupValues[2])
            }

            tableAt(rows, i) -> {
                val head = cells(row)
                val align = cells(rows[i + 1]).map(::alignOf)
                i += 2
                val body = mutableListOf<List<String>>()
                while (i < rows.size && rows[i].isNotBlank() && '|' in rows[i]) {
                    val said = cells(rows[i])
                    body += head.indices.map { said.getOrElse(it) { "" } }
                    i += 1
                }
                out += Block.Table(align, head, body)
            }

            HEADING.matches(row) -> {
                val m = HEADING.find(row)!!
                i += 1
                out += Block.Heading(m.groupValues[1].length, m.groupValues[2])
            }

            BULLET.matches(row) -> out += Block.Items(false, take(BULLET))

            NUMBER.matches(row) -> out += Block.Items(true, take(NUMBER))

            QUOTE.matches(row) -> out += Block.Quote(take(QUOTE))

            else -> {
                val p = mutableListOf<String>()
                while (i < rows.size && rows[i].isNotBlank() &&
                    listOf(FENCE, HEADING, BULLET, NUMBER, QUOTE).none { it.containsMatchIn(rows[i]) && (it == FENCE || it.matches(rows[i])) } &&
                    !tableAt(rows, i)
                ) {
                    p += rows[i]
                    i += 1
                }
                out += Block.Paragraph(p)
            }
        }
    }
    return out
}

/** [text]'s inline marks: code, bold, italic, links (bare or `[words](href)`). */
internal fun inline(text: String, link: Color, code: Color): AnnotatedString = buildAnnotatedString { appendInline(text, link, code) }

@Suppress("DestructuringDeclarationWithTooManyEntries")
private fun AnnotatedString.Builder.appendInline(text: String, link: Color, code: Color) {
    var last = 0
    for (m in INLINE.findAll(text)) {
        if (m.range.first > last) append(text.substring(last, m.range.first))
        val (c, bold, italic, anchor, bare) = m.destructured
        when {
            c.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.92.em, background = code)) { append(c.drop(1).dropLast(1)) }

            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(bold.drop(2).dropLast(2), link, code) }

            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(italic.drop(1).dropLast(1), link, code) }

            anchor.isNotEmpty() -> {
                val split = anchor.lastIndexOf("](")
                val href = safeHref(anchor.substring(split + 2, anchor.length - 1))
                val words = anchor.substring(1, split)
                if (href == null) appendInline(words, link, code) else linked(href, link) { appendInline(words, link, code) }
            }

            else -> {
                val href = safeHref(bare)
                if (href == null) append(bare) else linked(href, link) { append(bare) }
            }
        }
        last = m.range.last + 1
    }
    if (last < text.length) append(text.substring(last))
}

private fun AnnotatedString.Builder.linked(href: String, color: Color, body: AnnotatedString.Builder.() -> Unit) {
    withLink(LinkAnnotation.Url(href, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) { body() }
}

/** A message's code: its language over it, a copy icon, and the code running left to right. */
@Composable
private fun CodeBlock(block: Block.Code, style: TextStyle, muted: Color, ground: Color, copy: (String) -> Unit, copyWord: (Boolean) -> String) {
    var copied by remember(block.text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MILLIS)
            copied = false
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().testTag("md-code").drawBehind { drawRoundRect(ground, cornerRadius = CornerRadius(8.dp.toPx())) }) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(block.lang, style = style.copy(color = muted, fontSize = style.fontSize * 0.85f), modifier = Modifier.weight(1f))
                val label = copyWord(copied)
                Box(
                    Modifier.size(36.dp).testTag("md-copy").semantics(mergeDescendants = true) { contentDescription = label }.clickable(role = Role.Button) {
                        copy(block.text)
                        copied = true
                    },
                    contentAlignment = Alignment.Center,
                ) { UiIcon(if (copied) "check" else "copy", muted, 16.dp) }
            }
            BasicText(
                block.text,
                style = style.copy(fontFamily = FontFamily.Monospace, fontSize = style.fontSize * 0.92f, textDirection = TextDirection.Ltr),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            )
        }
    }
}

/** A table: each column as wide as its widest cell, to [COLUMN_MAX], a row as tall as its tallest. */
@Composable
private fun TableBlock(block: Block.Table, style: TextStyle, link: Color, border: Color, ground: Color, inlineCode: Color) {
    val first = (block.head + block.rows.flatten()).firstNotNullOfOrNull { cell -> cell.firstOrNull { it.isLetter() } }
    val rtl = first != null && RTL_LETTER.matches(first.toString())
    val columns = block.head.size
    val all = listOf(block.head) + block.rows
    val cell = @Composable { text: String, row: Int, column: Int ->
        val align = when (block.align.getOrNull(column)) {
            "center" -> TextAlign.Center
            "end" -> TextAlign.End
            else -> TextAlign.Start
        }
        val head = row == 0
        Box(
            Modifier.drawBehind {
                if (head) drawRect(ground)
                val line = 1.dp.toPx()
                drawRect(border, topLeft = Offset(0f, size.height - line), size = Size(size.width, line))
                if (head) drawRect(border, size = Size(size.width, line))
            }.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            BasicText(
                inline(text, link, inlineCode),
                style = style.copy(fontWeight = if (head) FontWeight.SemiBold else style.fontWeight, textAlign = align),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Box(Modifier.fillMaxWidth().testTag("md-table").horizontalScroll(rememberScrollState())) {
            Layout(content = { all.forEachIndexed { r, row -> row.forEachIndexed { c, text -> cell(text, r, c) } } }) { measurables, _ ->
                val cap = COLUMN_MAX.roundToPx()
                val widths = IntArray(columns) { c -> all.indices.maxOf { r -> measurables[r * columns + c].maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(cap) } }
                val heights = IntArray(all.size) { r -> (0 until columns).maxOf { c -> measurables[r * columns + c].minIntrinsicHeight(widths[c]) } }
                val placed = measurables.mapIndexed { at, m -> m.measure(Constraints.fixed(widths[at % columns], heights[at / columns])) }
                layout(widths.sum(), heights.sum()) {
                    var y = 0
                    for (r in all.indices) {
                        var x = 0
                        for (c in 0 until columns) {
                            placed[r * columns + c].placeRelative(x, y)
                            x += widths[c]
                        }
                        y += heights[r]
                    }
                }
            }
        }
    }
}

/**
 * Markdown drawn as blocks in [style]; [link] colours links, [muted] a quote, [code] a code block's
 * ground. [copy] takes a code block's text; [copyWord] names its button, copied or not.
 */
@Composable
@Suppress("LongParameterList")
internal fun MarkdownBlocks(
    source: String,
    style: TextStyle,
    link: Color,
    muted: Color,
    border: Color,
    code: Color,
    modifier: Modifier = Modifier,
    copy: (String) -> Unit = {},
    copyWord: (Boolean) -> String = { "" },
) {
    val all = blocks(source)
    val inlineCode = style.color.copy(alpha = 0.08f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy((style.fontSize.value * 0.6f).dp)) {
        for (b in all) {
            when (b) {
                is Block.Paragraph -> BasicText(inline(b.lines.joinToString("\n"), link, inlineCode), style = style)

                is Block.Heading -> {
                    val scale = when (b.level) {
                        1 -> 1.2f
                        2 -> 1.08f
                        else -> 1f
                    }
                    BasicText(
                        inline(b.text, link, inlineCode),
                        style = style.copy(
                            fontSize = style.fontSize * scale,
                            fontWeight = FontWeight.Bold,
                            lineHeight =
                            style.fontSize * scale * 1.3f,
                        ),
                    )
                }

                is Block.Items -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    b.items.forEachIndexed { n, item ->
                        Row {
                            BasicText(if (b.ordered) "${n + 1}." else "•", style = style, modifier = Modifier.widthIn(min = (style.fontSize.value * 1.4f).dp))
                            BasicText(inline(item, link, inlineCode), style = style, modifier = Modifier.weight(1f))
                        }
                    }
                }

                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(3.dp).fillMaxHeight().drawBehind { drawRect(border) }) {}
                    BasicText(inline(b.lines.joinToString("\n"), link, inlineCode), style = style.copy(color = muted), modifier = Modifier.padding(start = 10.dp))
                }

                is Block.Code -> CodeBlock(b, style, muted, code, copy, copyWord)

                is Block.Table -> TableBlock(b, style, link, border, code, inlineCode)
            }
        }
    }
}
