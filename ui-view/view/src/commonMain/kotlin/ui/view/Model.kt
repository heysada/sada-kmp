package ui.view

import androidx.compose.runtime.Composable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The shapes the renderer reads: `design/node.v1` (a filled view) and `design/bundle.v1`.

/** How the renderer reads a view or a bundle: a field it doesn't know is skipped. */
public val ViewJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** A light or dark set of tokens. */
public enum class Mode(public val key: String) {
    Light("light"),
    Dark("dark"),
}

/** What a press asks for: an answer, a form's submit, a tool, a link, a copy, a stepper's move. */
@Serializable
public data class Action(
    val kind: String,
    val value: JsonElement? = null,
    val form: String? = null,
    val tool: String? = null,
    val args: JsonObject? = null,
    val url: String? = null,
    val text: String? = null,
)

/** A field's check; [message] is words (plain, a language map or a catalog key). */
@Serializable
public data class Rule(val kind: String, val value: JsonElement? = null, val message: JsonElement? = null)

/** One of a field's options. */
@Serializable
public data class Option(
    val value: String,
    val label: JsonElement = JsonPrimitive(""),
    val description: JsonElement? = null,
    val image: String? = null,
)

/** What a field collects: its name in the answer, its kind, and its checks. */
@Serializable
public data class Field(
    val name: String,
    val kind: String,
    val required: Boolean = false,
    val default: JsonElement? = null,
    val options: List<Option>? = null,
    val other: Boolean = false,
    val rules: List<Rule>? = null,
)

/** One node of a filled view. */
@Serializable
public data class ViewNode(
    val id: String,
    val type: String,
    val props: JsonObject? = null,
    val style: JsonObject? = null,
    val states: Map<String, JsonObject>? = null,
    val action: Action? = null,
    val field: Field? = null,
    val children: List<ViewNode>? = null,
)

/** A component's defaults in a bundle. */
@Serializable
public data class ComponentDefaults(
    val props: JsonObject? = null,
    val style: JsonObject? = null,
    val states: Map<String, JsonObject>? = null,
)

/** An app's design: both modes' resolved tokens and each component's defaults. */
@Serializable
public data class Bundle(
    val version: String,
    val catalog: String = "",
    val tokens: Map<String, Map<String, JsonPrimitive>> = emptyMap(),
    val components: Map<String, ComponentDefaults> = emptyMap(),
    @SerialName("templates") val templates: JsonElement? = null,
    /** Each screen by its id (ADR 035); an SDK route carries only its own product's. */
    val screens: Map<String, Screen> = emptyMap(),
    /** The screen an app opens on. */
    val start: String? = null,
) {
    public companion object {
        /** A bundle as the design service sends it. */
        public fun parse(json: String): Bundle = ViewJson.decodeFromString(serializer(), json)
    }

    /** Whether this bundle has what the renderer draws with: both modes' tokens and the components. */
    public val usable: Boolean get() = version.isNotEmpty() && "light" in tokens && "dark" in tokens && components.isNotEmpty()
}

/** What a press asks of the host: the node, its action, and the values it sends. */
public data class UiAction(val nodeId: String, val action: Action, val values: JsonObject)

/** What a moving node did on its own: a pager's `page` (its index) and `done`, a video's `ended`,
 * a countdown's `expired`, a wheel's `landed` (the segment id), a scratch card's `revealed`. */
public data class UiEvent(val nodeId: String, val event: String, val value: JsonElement? = null)

/** What a `video` node asks the host's player to play; [paused]: hold it where it is (its pager is
 * held, or the host paused the view). */
public data class VideoRequest(
    val url: String,
    val poster: String?,
    val autoplay: Boolean,
    val muted: Boolean,
    val loop: Boolean,
    val paused: Boolean = false,
)

/** A host's video player (a product SDK's, over the platform's own): it plays [VideoRequest] and
 * calls `ended` when it has played through. Without one, a video draws its poster. */
public typealias VideoPlayer = @Composable (request: VideoRequest, ended: () -> Unit) -> Unit

/** A picture to open full size: the pictures around it, and which one. */
public data class UiPicture(val src: String, val alt: String)

/** This node or the one under it with [id]. */
public fun ViewNode.find(id: String?): ViewNode? {
    if (id == null) return null
    if (this.id == id) return this
    for (c in children.orEmpty()) c.find(id)?.let { return it }
    return null
}
