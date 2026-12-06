package com.heysada.rafiq

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import com.heysada.rafiq.ui.Block
import com.heysada.rafiq.ui.blocks
import com.heysada.rafiq.ui.flatLine
import com.heysada.rafiq.ui.inline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownTest {
    @Test
    fun blocksAreRead() {
        assertEquals(
            listOf(
                Block.Heading(2, "Title"),
                Block.Paragraph("one\ntwo"),
                Block.Bullet("•", "a"),
                Block.Bullet("2.", "b"),
                Block.Code("x = 1\n<b>"),
            ),
            blocks("## Title\none\ntwo\n\n- a\n2. b\n```kotlin\nx = 1\n<b>\n```"),
        )
    }

    @Test
    fun onlyWebLinksBecomeLinks() {
        val safe = inline("see [docs](https://example.com) and [bad](javascript:alert(1))", Color.Blue)
        // The unsafe link is left as its words.
        assertEquals("see docs and bad)", safe.text)
        val links = safe.getLinkAnnotations(0, safe.length).map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("https://example.com"), links)
    }

    @Test
    fun aStepsBoxLineDrawsItsMarkdown() {
        // Seen on the phone (375): the steps box showed "- **Logo:** …" as typed.
        val line = flatLine("Here is what I have:\n- **Logo:** the blue one\n## Next", Color.Blue)
        assertEquals("Here is what I have:\n• Logo: the blue one\nNext", line.text)
        val bold = line.spanStyles.single { it.item.fontWeight == FontWeight.Bold }
        assertEquals("Logo:", line.text.substring(bold.start, bold.end))
    }

    @Test
    fun htmlStaysText() {
        assertTrue(inline("<script>x</script> **bold**", Color.Blue).text.startsWith("<script>x</script> bold"))
    }
}
