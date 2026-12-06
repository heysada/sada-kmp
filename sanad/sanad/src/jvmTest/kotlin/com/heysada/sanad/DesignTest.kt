package com.heysada.sanad

import com.heysada.core.CoreJson
import com.heysada.core.MemoryStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ui.view.ViewNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The contact form from the app's design, and what the device saves for offline. */
class DesignTest {
    private val fixtures = File(System.getProperty("ui.fixtures")!!)

    private fun sheet(lang: String): JsonObject =
        CoreJson.parseToJsonElement(fixtures.resolve("views/sanad.sheet.$lang.json").readText()).jsonObject.getValue("view").jsonObject

    private fun ids(node: ViewNode): List<String> = listOf(node.id) + node.children.orEmpty().flatMap(::ids)

    private fun ViewNode.find(id: String): ViewNode? = if (this.id == id) this else children.orEmpty().firstNotNullOfOrNull { it.find(id) }

    @Test fun `the form keeps its buttons, leaves the header to the messenger, and fills the email`() {
        val view = sheetView(sheet("en"), "me@example.com")!!
        val all = ids(view)
        assertTrue(all.containsAll(listOf("message", "email", "send", "cancel", "body")))
        assertFalse("header" in all)
        assertFalse("header_line" in all)
        assertTrue("footer_line" in all) // only what leads the form goes
        assertEquals("\"me@example.com\"", view.find("email")?.field?.default.toString())
    }

    @Test fun `what can't carry the form is none - no view, not a view, no message or send`() {
        assertNull(sheetView(null, null))
        assertNull(sheetView(CoreJson.parseToJsonElement("""{"type":"column"}""").jsonObject, null))
        assertNull(sheetView(CoreJson.parseToJsonElement("""{"id":"x","type":"column","children":[{"id":"message","type":"text"}]}""").jsonObject, null))
        val en = sheet("en")
        val kept = JsonArray(en.getValue("children").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content != "footer" })
        assertNull(sheetView(JsonObject(en + ("children" to kept)), null))
    }

    @Test fun `a config is saved per app and language, and offline only that language's is used`() =
        runTest {
            val store = MemoryStore()
            val answer = """{"name":"Wallet","team_name":null,"languages":["en","ar"],"screenshot_mode":"off","sheet_view":${sheet("en")},"design_version":"v1"}"""
            assertEquals("v1", savedConfig(store, "https://a", "pk", "en", answer)?.designVersion)
            // Offline: the one saved for English; Arabic was never saved, so there is none.
            assertEquals("v1", savedConfig(store, "https://a", "pk", "en", null)?.designVersion)
            assertNull(savedConfig(store, "https://a", "pk", "ar", null))
            assertNull(savedConfig(store, "https://a", "pk2", "en", null))
        }

    @Test fun `a bundle shelf is one app's`() =
        runTest {
            val store = MemoryStore()
            DesignShelf(store, "https://a", "pk", this).save("x")
            testScheduler.advanceUntilIdle()
            assertEquals("x", DesignShelf(store, "https://a", "pk", this).also { it.fetch() }.load())
            assertNull(DesignShelf(store, "https://a", "pk2", this).also { it.fetch() }.load())
        }
}
