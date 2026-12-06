package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** One block of the markdown the SDK draws. */
internal sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block

    data class Paragraph(val text: String) : Block

    data class Bullet(val marker: String, val text: String) : Block

    data class Code(val text: String) : Block
}

private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val BULLET = Regex("^\\s*[-*+]\\s+(.*)$")
private val NUMBERED = Regex("^\\s*(\\d{1,3})[.)]\\s+(.*)$")

/**
 * The markdown subset the SDK draws: headings, paragraphs, bullets and numbered items, fenced code,
 * and inline bold, italic, code and links. Anything else (HTML among it) stays text: nothing in a
 * message is ever run or loaded.
 */
internal fun blocks(markdown: String): List<Block> {
    val out = mutableListOf<Block>()
    val paragraph = StringBuilder()
    fun flush() {
        if (paragraph.isNotBlank()) out += Block.Paragraph(paragraph.toString().trim())
        paragraph.clear()
    }
    val lines = markdown.replace("\r\n", "\n").split('\n')
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        when {
            line.trimStart().startsWith("```") -> {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i])
                    i++
                }
                out += Block.Code(code.toString())
            }

            line.isBlank() -> flush()

            HEADING.matches(line) -> {
                flush()
                val m = HEADING.find(line)!!
                out += Block.Heading(m.groupValues[1].length, m.groupValues[2])
            }

            BULLET.matches(line) -> {
                flush()
                out += Block.Bullet("•", BULLET.find(line)!!.groupValues[1])
            }

            NUMBERED.matches(line) -> {
                flush()
                val m = NUMBERED.find(line)!!
                out += Block.Bullet(m.groupValues[1] + ".", m.groupValues[2])
            }

            else -> {
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(line)
            }
        }
        i++
    }
    flush()
    return out
}

/** Links open only on the web's own schemes: a `javascript:` or `intent:` link stays text. */
internal fun safeLink(url: String): Boolean = url.startsWith("https://") || url.startsWith("http://") || url.startsWith("mailto:")

private val INLINE = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|\\[([^\\]]+)]\\(([^)\\s]+)\\)|\\*([^*]+)\\*|(?<![A-Za-z0-9])_([^_]+)_(?![A-Za-z0-9])")

private const val BOLD_STARS = 1
private const val BOLD_UNDERSCORES = 2
private const val CODE = 3
private const val LINK_LABEL = 4
private const val LINK_URL = 5
private const val ITALIC_STAR = 6
private const val ITALIC_UNDERSCORE = 7

/** Inline markdown as styled text. */
internal fun inline(text: String, linkColour: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(at, m.range.first))
        // The pattern's groups, in order: **bold**, __bold__, `code`, [label](url), *italic*, _italic_.
        val group = m.groupValues
        val stars = group[BOLD_STARS]
        val underscores = group[BOLD_UNDERSCORES]
        val code = group[CODE]
        val label = group[LINK_LABEL]
        val url = group[LINK_URL]
        val italic = group[ITALIC_STAR]
        val underlined = group[ITALIC_UNDERSCORE]
        when {
            stars.isNotEmpty() || underscores.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stars.ifEmpty { underscores }) }

            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }

            label.isNotEmpty() && safeLink(url) -> withLink(
                LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColour, textDecoration = TextDecoration.Underline))),
            ) { append(label) }

            label.isNotEmpty() -> append(label)

            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic.ifEmpty { underlined }) }
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}

/**
 * Markdown as one small run of text, for a line of the steps box: each block on its own line, a
 * bullet with its marker, a heading as its words, inline styles kept ("- **Logo:** x" → "• Logo: x").
 */
internal fun flatLine(markdown: String, linkColour: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    blocks(markdown).forEachIndexed { i, block ->
        if (i > 0) append('\n')
        when (block) {
            is Block.Heading -> append(inline(block.text, linkColour))

            is Block.Paragraph -> append(inline(block.text, linkColour))

            is Block.Bullet -> {
                append(block.marker + " ")
                append(inline(block.text, linkColour))
            }

            is Block.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(block.text) }
        }
    }
}
