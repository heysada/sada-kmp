package com.heysada.rafiq.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One declarative component of a `ui` or `preview` part, told apart by `type`. Only [UiColumn] and
 * [UiRow] hold children. A type this build doesn't know reads as [UnknownComponent].
 */
@Serializable(with = ComponentSerializer::class)
public sealed interface Component

@Serializable
public enum class UiAlign {
    @SerialName("start")
    Start,

    @SerialName("center")
    Center,

    @SerialName("end")
    End,

    @SerialName("stretch")
    Stretch,
}

/** Children stacked top to bottom. */
@Serializable
public data class UiColumn(val children: List<Component>, val gap: Int? = null, val align: UiAlign? = null) : Component

/** Children side by side, start to end. */
@Serializable
public data class UiRow(val children: List<Component>, val gap: Int? = null, val align: UiAlign? = null) : Component

@Serializable
public enum class UiTextStyle {
    @SerialName("title")
    Title,

    @SerialName("subtitle")
    Subtitle,

    @SerialName("body")
    Body,

    @SerialName("caption")
    Caption,

    @SerialName("code")
    Code,
}

@Serializable
public data class UiText(val text: String, val style: UiTextStyle? = null) : Component

@Serializable
public data class UiImage(
    val url: String,
    val alt: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** Still being made (424): a shimmer in its box, and [url] is only a stand-in. */
    val loading: Boolean? = null,
) : Component

@Serializable
public enum class UiButtonStyle {
    @SerialName("primary")
    Primary,

    @SerialName("secondary")
    Secondary,

    @SerialName("danger")
    Danger,
}

/** A button; tapping it answers the part with [action]. */
@Serializable
public data class UiButton(val label: String, val action: String, val style: UiButtonStyle? = null) : Component

/** A small label, selectable when it has a [value]. */
@Serializable
public data class UiChip(val label: String, val value: String? = null, val selected: Boolean? = null) : Component

/** A text field; its value is submitted under [name]. */
@Serializable
public data class UiInput(
    val name: String,
    val label: String? = null,
    val placeholder: String? = null,
    val value: String? = null,
    val multiline: Boolean? = null,
) : Component

@Serializable
public data class UiOption(val value: String, val label: String)

/** A picker over fixed options; its value is submitted under [name]. */
@Serializable
public data class UiSelect(
    val name: String,
    val label: String? = null,
    val options: List<UiOption>,
    val multi: Boolean? = null,
) : Component

@Serializable
public data class UiTableColumn(val key: String, val label: String)

/** Rows keyed by the columns' keys; a cell is a string, a number, a boolean or null. */
@Serializable
public data class UiTable(val columns: List<UiTableColumn>, val rows: List<Map<String, JsonPrimitive>>) : Component

@Serializable
public data class UiKvItem(val key: String, val value: String)

/** Label and value pairs. */
@Serializable
public data class UiKv(val items: List<UiKvItem>) : Component

/** A component of a type this build doesn't know, kept whole. */
public data class UnknownComponent(val type: String, val raw: JsonObject) : Component

internal object ComponentSerializer : KSerializer<Component> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("com.heysada.rafiq.model.Component")

    override fun deserialize(decoder: Decoder): Component {
        val input = decoder as? JsonDecoder ?: throw SerializationException("a component is read from JSON")
        val raw = input.decodeJsonElement().jsonObject
        val type = raw["type"]?.jsonPrimitive?.content ?: throw SerializationException("a component has a type")
        val json = input.json
        val body = JsonObject(raw - "type")
        return when (type) {
            "column" -> json.decodeFromJsonElement(UiColumn.serializer(), body)
            "row" -> json.decodeFromJsonElement(UiRow.serializer(), body)
            "text" -> json.decodeFromJsonElement(UiText.serializer(), body)
            "image" -> json.decodeFromJsonElement(UiImage.serializer(), body)
            "button" -> json.decodeFromJsonElement(UiButton.serializer(), body)
            "chip" -> json.decodeFromJsonElement(UiChip.serializer(), body)
            "input" -> json.decodeFromJsonElement(UiInput.serializer(), body)
            "select" -> json.decodeFromJsonElement(UiSelect.serializer(), body)
            "table" -> json.decodeFromJsonElement(UiTable.serializer(), body)
            "kv" -> json.decodeFromJsonElement(UiKv.serializer(), body)
            else -> UnknownComponent(type, raw)
        }
    }

    override fun serialize(encoder: Encoder, value: Component) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("a component is written as JSON")
        val json = output.json
        val (type, body) = when (value) {
            is UiColumn -> "column" to json.encodeToJsonElement(UiColumn.serializer(), value)
            is UiRow -> "row" to json.encodeToJsonElement(UiRow.serializer(), value)
            is UiText -> "text" to json.encodeToJsonElement(UiText.serializer(), value)
            is UiImage -> "image" to json.encodeToJsonElement(UiImage.serializer(), value)
            is UiButton -> "button" to json.encodeToJsonElement(UiButton.serializer(), value)
            is UiChip -> "chip" to json.encodeToJsonElement(UiChip.serializer(), value)
            is UiInput -> "input" to json.encodeToJsonElement(UiInput.serializer(), value)
            is UiSelect -> "select" to json.encodeToJsonElement(UiSelect.serializer(), value)
            is UiTable -> "table" to json.encodeToJsonElement(UiTable.serializer(), value)
            is UiKv -> "kv" to json.encodeToJsonElement(UiKv.serializer(), value)
            is UnknownComponent -> value.type to value.raw
        }
        output.encodeJsonElement(typed(type, body.jsonObject))
    }
}
