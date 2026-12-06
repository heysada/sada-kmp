package com.heysada.rafiq.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ui.view.ViewJson
import ui.view.ViewNode

/**
 * One part of a message, as the contract's `part.v1` has it, told apart by `type`. A type this
 * build doesn't know reads as [UnknownPart], so a newer server never breaks an older app.
 */
@Serializable(with = PartSerializer::class)
public sealed interface Part {
    /** Unique in its message: what an answer points at. */
    public val id: String

    /** `part.v2`: how the part is drawn, its slot's published template filled with its data; null draws the part's own way. */
    public val view: ViewNode?

    /** `part.v2`: the design [view] came from. */
    public val designVersion: String?
}

/** Markdown text. */
@Serializable
public data class TextPart(
    override val id: String,
    val markdown: String,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

@Serializable
public data class ImagePart(
    override val id: String,
    val url: String,
    val alt: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** An uploaded file; [size] is in bytes. */
@Serializable
public data class FilePart(
    override val id: String,
    val url: String,
    val name: String,
    val mime: String,
    val size: Long,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** A voice note; [transcript] is there once it is transcribed. */
@Serializable
public data class AudioPart(
    override val id: String,
    val url: String,
    val mime: String,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val transcript: String? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

@Serializable
public enum class ToolStatus {
    @SerialName("running")
    Running,

    @SerialName("done")
    Done,

    @SerialName("failed")
    Failed,
}

/** A step the agent is taking. */
@Serializable
public data class ToolProgressPart(
    override val id: String,
    @SerialName("call_id") val callId: String,
    val title: String,
    val status: ToolStatus,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

@Serializable
public enum class PreviewAction {
    @SerialName("confirm")
    Confirm,

    @SerialName("edit")
    Edit,

    @SerialName("refuse")
    Refuse,
}

/** A change waiting for the person's yes. */
@Serializable
public data class PreviewPart(
    override val id: String,
    @SerialName("call_id") val callId: String,
    val tool: String,
    @SerialName("args_hash") val argsHash: String,
    val components: List<Component>,
    val actions: List<PreviewAction>,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

@Serializable
public data class ChoiceOption(
    val value: String,
    val label: String,
    val description: String? = null,
    val image: String? = null,
)

/** Options to pick from; one with a description or an image is drawn as a card. */
@Serializable
public data class ChoicesPart(
    override val id: String,
    val options: List<ChoiceOption>,
    val multi: Boolean,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** One of a multi-select's values with the name people read (`anyOf`'s `const` and `title`). */
@Serializable
public data class FormOption(
    @SerialName("const") val value: String,
    val title: String,
)

/** A multi-select's values: untitled ([enum]) or titled ([anyOf]). */
@Serializable
public data class FormItems(
    val type: String? = null,
    val enum: List<String>? = null,
    val anyOf: List<FormOption>? = null,
)

/**
 * One field of a form: a string, a number, an integer, a boolean, a choice of strings, or several
 * of them (`type` `array`, MCP elicitation's multi-select: [items], its `default` a list). A
 * choice whose last value is [OTHER_VALUE] takes the person's own words in its place.
 */
@Serializable
public data class FormField(
    val type: String,
    val title: String? = null,
    val description: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val format: String? = null,
    val minimum: Double? = null,
    val maximum: Double? = null,
    val default: JsonElement? = null,
    val enum: List<String>? = null,
    val enumNames: List<String>? = null,
    val items: FormItems? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
)

/** The last option of a choice the person may answer in their own words ("Other…"). */
public const val OTHER_VALUE: String = "_other"

/** A form's restricted JSON Schema: one flat object of [FormField]s. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class FormSchema(
    @EncodeDefault val type: String = "object",
    val title: String? = null,
    val description: String? = null,
    val properties: Map<String, FormField>,
    val required: List<String>? = null,
)

/** A form the person fills in; the answer is an object keyed by field. */
@Serializable
public data class FormPart(
    override val id: String,
    val schema: FormSchema,
    @SerialName("submit_label") val submitLabel: String? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

@Serializable
public data class GalleryItem(val id: String, val url: String, val alt: String? = null)

@Serializable
public enum class GallerySelect {
    @SerialName("one")
    One,

    @SerialName("many")
    Many,
}

/** An image picker; the answer is the chosen item's id, or the ids. */
@Serializable
public data class GalleryPart(
    override val id: String,
    val items: List<GalleryItem>,
    val select: GallerySelect,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** Text with a copy button; [lang] names the code's language when it is code. */
@Serializable
public data class CopyPart(
    override val id: String,
    val text: String,
    val lang: String? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** Where an answer came from. */
@Serializable
public data class CitationPart(
    override val id: String,
    val source: String,
    val title: String,
    val url: String? = null,
    val snippet: String? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** Declarative components, drawn natively. */
@Serializable
public data class UiPart(
    override val id: String,
    val components: List<Component>,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** A view served by one of the app's connections. */
@Serializable
public data class UiResourcePart(
    override val id: String,
    val uri: String,
    @SerialName("connection_id") val connectionId: String,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** What failed, and what to change. */
@Serializable
public data class ErrorPart(
    override val id: String,
    val code: String,
    val message: String,
    val hint: String? = null,
    val context: ErrorContext? = null,
    override val view: ViewNode? = null,
    @SerialName("design_version") override val designVersion: String? = null,
) : Part

/** An error's own facts: a provider's [vendor], and when a limit lifts ([resetsAt], ISO 8601). */
@Serializable
public data class ErrorContext(
    val vendor: String? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
    /** An org's own limit (`usage_limit_reached`): `chat`, `image` or `video`, and `day` or `week`. */
    val kind: String? = null,
    val window: String? = null,
)

/** A part of a type this build doesn't know, kept whole. */
public data class UnknownPart(
    override val id: String,
    val type: String,
    val raw: JsonObject,
    override val view: ViewNode? = null,
    override val designVersion: String? = null,
) : Part

internal object PartSerializer : KSerializer<Part> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("com.heysada.rafiq.model.Part")

    @Suppress("CyclomaticComplexMethod")
    override fun deserialize(decoder: Decoder): Part {
        val input = decoder as? JsonDecoder ?: throw SerializationException("a part is read from JSON")
        val raw = input.decodeJsonElement().jsonObject
        val type = raw["type"]?.jsonPrimitive?.content ?: throw SerializationException("a part has a type")
        val json = input.json
        val body = JsonObject(raw - "type")
        return when (type) {
            "text" -> json.decodeFromJsonElement(TextPart.serializer(), body)

            "image" -> json.decodeFromJsonElement(ImagePart.serializer(), body)

            "file" -> json.decodeFromJsonElement(FilePart.serializer(), body)

            "audio" -> json.decodeFromJsonElement(AudioPart.serializer(), body)

            "tool_progress" -> json.decodeFromJsonElement(ToolProgressPart.serializer(), body)

            "preview" -> json.decodeFromJsonElement(PreviewPart.serializer(), body)

            "choices" -> json.decodeFromJsonElement(ChoicesPart.serializer(), body)

            "form" -> json.decodeFromJsonElement(FormPart.serializer(), body)

            "gallery" -> json.decodeFromJsonElement(GalleryPart.serializer(), body)

            "copy" -> json.decodeFromJsonElement(CopyPart.serializer(), body)

            "citation" -> json.decodeFromJsonElement(CitationPart.serializer(), body)

            "ui" -> json.decodeFromJsonElement(UiPart.serializer(), body)

            "ui_resource" -> json.decodeFromJsonElement(UiResourcePart.serializer(), body)

            "error" -> json.decodeFromJsonElement(ErrorPart.serializer(), body)

            else -> UnknownPart(
                raw["id"]?.jsonPrimitive?.content.orEmpty(),
                type,
                raw,
                (raw["view"] as? JsonObject)?.let { runCatching { ViewJson.decodeFromJsonElement(ViewNode.serializer(), it) }.getOrNull() },
                (raw["design_version"] as? JsonPrimitive)?.content,
            )
        }
    }

    @Suppress("CyclomaticComplexMethod")
    override fun serialize(encoder: Encoder, value: Part) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("a part is written as JSON")
        val json = output.json
        val (type, body) = when (value) {
            is TextPart -> "text" to json.encodeToJsonElement(TextPart.serializer(), value)
            is ImagePart -> "image" to json.encodeToJsonElement(ImagePart.serializer(), value)
            is FilePart -> "file" to json.encodeToJsonElement(FilePart.serializer(), value)
            is AudioPart -> "audio" to json.encodeToJsonElement(AudioPart.serializer(), value)
            is ToolProgressPart -> "tool_progress" to json.encodeToJsonElement(ToolProgressPart.serializer(), value)
            is PreviewPart -> "preview" to json.encodeToJsonElement(PreviewPart.serializer(), value)
            is ChoicesPart -> "choices" to json.encodeToJsonElement(ChoicesPart.serializer(), value)
            is FormPart -> "form" to json.encodeToJsonElement(FormPart.serializer(), value)
            is GalleryPart -> "gallery" to json.encodeToJsonElement(GalleryPart.serializer(), value)
            is CopyPart -> "copy" to json.encodeToJsonElement(CopyPart.serializer(), value)
            is CitationPart -> "citation" to json.encodeToJsonElement(CitationPart.serializer(), value)
            is UiPart -> "ui" to json.encodeToJsonElement(UiPart.serializer(), value)
            is UiResourcePart -> "ui_resource" to json.encodeToJsonElement(UiResourcePart.serializer(), value)
            is ErrorPart -> "error" to json.encodeToJsonElement(ErrorPart.serializer(), value)
            is UnknownPart -> value.type to value.raw
        }
        output.encodeJsonElement(typed(type, body.jsonObject))
    }
}

/** [body] with its `type` written beside its fields. */
internal fun typed(type: String, body: JsonObject): JsonObject = JsonObject(mapOf("type" to JsonPrimitive(type)) + body)
