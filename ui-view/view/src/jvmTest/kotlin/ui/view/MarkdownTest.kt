package ui.view

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** `sdk/ui/fixtures/markdown.json`: what the three renderers' parsers agree on, and how it draws. */
class MarkdownTest {
    private val fixtures = File(System.getProperty("ui.fixtures"))

    private fun strings(value: JsonElement?): List<String> = value!!.jsonArray.map { it.jsonPrimitive.content }

    private fun expected(block: JsonObject): Block {
        fun text(key: String) = block[key]!!.jsonPrimitive.content
        return when (text("type")) {
            "paragraph" -> Block.Paragraph(text("text").split("\n"))
            "heading" -> Block.Heading(block["level"]!!.jsonPrimitive.int, text("text"))
            "items" -> Block.Items(block["ordered"]!!.jsonPrimitive.boolean, strings(block["items"]))
            "quote" -> Block.Quote(text("text").split("\n"))
            "code" -> Block.Code(text("text"), text("lang"))
            else -> Block.Table(strings(block["align"]), strings(block["head"]), block["rows"]!!.jsonArray.map { strings(it) })
        }
    }

    @Test
    fun everyCaseParsesAsTheFixtureSays() {
        val cases = ViewJson.parseToJsonElement(fixtures.resolve("markdown.json").readText()) as JsonArray
        for (case in cases.map { it.jsonObject }) {
            val source = (case["source"] as JsonPrimitive).content
            assertEquals(case["blocks"]!!.jsonArray.map { expected(it.jsonObject) }, blocks(source), case["name"].toString())
        }
    }

    @Test
    fun aTableDrawsItsCellsAndCodeCopiesItsText() = runComposeUiTest {
        var copied = ""
        setContent {
            MarkdownBlocks(
                source = "| القناة | الوقت |\n|---|---|\n| **X** | 8 |\n\n```python\nprint(1)\n```",
                style = TextStyle(fontSize = 14.sp, color = Color.Black),
                link = Color.Blue,
                muted = Color.Gray,
                border = Color.LightGray,
                code = Color.LightGray,
                modifier = Modifier.width(280.dp),
                copy = { copied = it },
                copyWord = { if (it) "Copied" else "Copy" },
            )
        }
        onNodeWithText("القناة").assertIsDisplayed()
        onNodeWithText("X").assertIsDisplayed()
        onNodeWithText("python").assertIsDisplayed()
        onNodeWithTag("md-copy").performClick()
        assertEquals("print(1)", copied)
    }
}
