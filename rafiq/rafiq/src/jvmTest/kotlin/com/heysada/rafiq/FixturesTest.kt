package com.heysada.rafiq

import com.heysada.rafiq.model.AudioPart
import com.heysada.rafiq.model.ChoicesPart
import com.heysada.rafiq.model.CitationPart
import com.heysada.rafiq.model.CopyPart
import com.heysada.rafiq.model.ErrorPart
import com.heysada.rafiq.model.FilePart
import com.heysada.rafiq.model.FormPart
import com.heysada.rafiq.model.GalleryPart
import com.heysada.rafiq.model.ImagePart
import com.heysada.rafiq.model.Message
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.PartAnswer
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.ToolProgressPart
import com.heysada.rafiq.model.UiButton
import com.heysada.rafiq.model.UiChip
import com.heysada.rafiq.model.UiColumn
import com.heysada.rafiq.model.UiImage
import com.heysada.rafiq.model.UiInput
import com.heysada.rafiq.model.UiKv
import com.heysada.rafiq.model.UiPart
import com.heysada.rafiq.model.UiResourcePart
import com.heysada.rafiq.model.UiRow
import com.heysada.rafiq.model.UiSelect
import com.heysada.rafiq.model.UiTable
import com.heysada.rafiq.model.UiText
import com.heysada.rafiq.model.UnknownPart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The fixtures under src/jvmTest/fixtures, which scripts/validate_fixtures.py checks against the
 * contract's schemas: every one reads, and writes back as the same JSON.
 */
class FixturesTest {
    private val root = File(System.getProperty("rafiq.fixtures"))

    private fun files(folder: String) = root.resolve(folder).listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }.also { assertTrue(it.isNotEmpty()) }

    @Test
    fun everyPartTypeReads() {
        val message = RafiqJson.decodeFromString(Message.serializer(), root.resolve("messages/every-part.json").readText())
        val types = message.parts.map { it::class }
        assertEquals(
            listOf(
                TextPart::class, ImagePart::class, FilePart::class, AudioPart::class, ToolProgressPart::class, PreviewPart::class,
                ChoicesPart::class, FormPart::class, GalleryPart::class, CopyPart::class, CitationPart::class, UiPart::class,
                UiResourcePart::class, ErrorPart::class,
            ),
            types,
        )
        val preview = message.parts.filterIsInstance<PreviewPart>().single()
        val column = preview.components.single() as UiColumn
        assertEquals(
            listOf(UiText::class, UiRow::class, UiImage::class, UiKv::class, UiTable::class, UiInput::class, UiSelect::class, UiButton::class),
            column.children.map { it::class },
        )
        assertEquals(listOf(UiChip::class, UiChip::class), (column.children[1] as UiRow).children.map { it::class })
        assertEquals("Send Layla two hundred and fifty", message.parts.filterIsInstance<AudioPart>().single().transcript)
        assertEquals(setOf("to", "amount"), message.parts.filterIsInstance<FormPart>().single().schema.required?.toSet())
    }

    @Test
    fun everyMessageWritesBackAsItCame() {
        for (file in files("messages")) {
            val text = file.readText()
            val message = RafiqJson.decodeFromString(Message.serializer(), text)
            assertEquals(same(RafiqJson.parseToJsonElement(text)), same(RafiqJson.encodeToJsonElement(Message.serializer(), message)), file.name)
        }
    }

    @Test
    fun everyAnswerReads() {
        for (file in files("answers")) {
            val answer = RafiqJson.decodeFromString(PartAnswer.serializer(), file.readText())
            assertEquals("p6", answer.partId, file.name)
        }
    }

    @Test
    fun aPartFromANewerContractIsKeptAsUnknown() {
        val raw = files("future").single().readText()
        val part = RafiqJson.decodeFromString(Part.serializer(), raw)
        part as UnknownPart
        assertEquals("poll", part.type)
        assertEquals(RafiqJson.parseToJsonElement(raw), RafiqJson.encodeToJsonElement(Part.serializer(), part))
        // Inside a message it doesn't break the message.
        val message = RafiqJson.decodeFromString(Message.serializer(), root.resolve("messages/minimal.json").readText())
        val withFuture = RafiqJson.encodeToJsonElement(Message.serializer(), message.copy(parts = message.parts + part))
        assertEquals(2, RafiqJson.decodeFromJsonElement(Message.serializer(), withFuture).parts.size)
    }

    /**
     * [element] as JSON means it: an optional field left out and one sent as null are the same (the
     * SDK writes no nulls), and so are `1` and `1.0`.
     */
    private fun same(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.filterValues { it !is JsonNull }.mapValues { same(it.value) })
        is JsonArray -> JsonArray(element.map(::same))
        is JsonPrimitive -> if (!element.isString && element.doubleOrNull != null) JsonPrimitive(element.double) else element
    }
}
