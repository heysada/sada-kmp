package ui.view

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private fun field(
        kind: String,
        required: Boolean = false,
        rules: List<Rule> = emptyList(),
        type: String = "text_field",
        default: kotlinx.serialization.json.JsonElement? = null,
    ) =
        ViewNode(id = "f", type = type, field = Field(name = "f", kind = kind, required = required, rules = rules, default = default))

    @Test
    fun aRequiredFieldLeftEmptyIsNeeded() {
        assertEquals("This is needed.", problem(field("text", required = true), Raw.Text(""), "en"))
        val arabic = problem(field("text", required = true), Raw.Text(""), "ar")
        assertTrue(arabic != null && arabic != "This is needed.")
        assertNull(problem(field("text"), Raw.Text(""), "en"))
    }

    @Test
    fun aNumberAndAWholeNumberAreChecked() {
        assertEquals("Enter a number.", problem(field("number"), Raw.Text("abc"), "en"))
        assertEquals("Enter a whole number.", problem(field("integer"), Raw.Text("2.5"), "en"))
        assertNull(problem(field("integer"), Raw.Text("3"), "en"))
    }

    @Test
    fun eachRuleSaysItsOwnMessageOrTheCatalogs() {
        val min = Rule("min", JsonPrimitive(10))
        assertEquals("At least 10.", problem(field("integer", rules = listOf(min)), Raw.Text("3"), "en"))
        val own = Rule("max_length", JsonPrimitive(3), JsonObject(mapOf("\$t" to JsonObject(mapOf("en" to JsonPrimitive("Short, please"))))))
        assertEquals("Short, please", problem(field("text", rules = listOf(own)), Raw.Text("long"), "en"))
        val pattern = Rule("pattern", JsonPrimitive("[A-Z]{2}\\d+"))
        assertEquals("Check this value.", problem(field("text", rules = listOf(pattern)), Raw.Text("x1"), "en"))
        assertNull(problem(field("text", rules = listOf(pattern)), Raw.Text("AB12"), "en"))
    }

    @Test
    fun aValueIsSentAsItsKind() {
        assertEquals(JsonPrimitive(3), typed(field("integer"), Raw.Text(" 3 ")))
        assertEquals(JsonPrimitive(2.5), typed(field("number"), Raw.Text("2.5")))
        assertEquals(JsonPrimitive(true), typed(field("boolean"), Raw.Text("true")))
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))), typed(field("multi_select", type = "multi_select"), Raw.Many(listOf("a", " b", "a", ""))))
        assertNull(typed(field("text"), Raw.Text("  ")))
    }

    @Test
    fun aYesOrNoStartsUnchosen() {
        assertEquals(Raw.Text(""), initial(field("boolean", type = "radio_group")))
        assertEquals(Raw.Flag(true), initial(field("boolean", type = "switch", default = JsonPrimitive(true))))
        assertEquals(Raw.Many(listOf("x")), initial(field("multi_select", type = "multi_select", default = JsonArray(listOf(JsonPrimitive("x"))))))
    }

    @Test
    fun wordsComeFromALanguageMapOrAKey() {
        assertEquals("مرحبا", text(JsonObject(mapOf("\$t" to JsonObject(mapOf("en" to JsonPrimitive("Hi"), "ar" to JsonPrimitive("مرحبا"))))), "ar-SA"))
        assertEquals(
            "Step 2 of 5",
            text(
                JsonObject(
                    mapOf(
                        "\$key" to JsonPrimitive("chat.form.step"),
                        "\$args" to JsonObject(mapOf("i" to JsonPrimitive(2), "n" to JsonPrimitive(5))),
                    ),
                ),
                "en",
            ),
        )
        assertEquals("Mine", word("chat.form.send", "en", extra = mapOf("en" to mapOf("chat.form.send" to "Mine"))))
        assertTrue(isRtl("ar") && !isRtl("en-GB"))
    }

    @Test
    fun aColourIsReadAndWrittenAsCssDoes() {
        assertEquals("#ff0000", hex(parseColor("#f00")!!))
        assertEquals("#00000073", hex(parseColor("#00000073")!!))
    }
}
