package ui.view

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * A screen from the design (ADR 035, `design/screen.v1`): a tree of components and of regions, the
 * parts an SDK keeps working itself. The document says where a region goes and how it looks; what
 * it does stays code. `sdk/ui/fixtures/regions.json` holds what every platform reads from it.
 */
@Serializable
public data class Screen(
    val id: String,
    val root: ScreenNode,
    val locked: List<String> = emptyList(),
)

/** A node of a screen, as the bundle carries it. */
@Serializable
public data class ScreenNode(
    val id: String,
    val type: String,
    val props: JsonObject? = null,
    val action: JsonObject? = null,
    val children: List<ScreenNode>? = null,
) {
    /** A switch of this region: on unless the design turned it off. */
    public fun on(name: String): Boolean = (props?.get(name) as? JsonPrimitive)?.booleanOrNull != false

    /** The nodes under this one, in the order the design puts them, itself first. */
    public fun flattened(): List<ScreenNode> = listOf(this) + children.orEmpty().flatMap { it.flattened() }
}

/** A screen by its id; left out, the one the app opens on. */
public fun Bundle.screen(id: String? = null): Screen? = screens[id ?: start.orEmpty()]

/** A region's look from the bundle's merged component defaults, in one mode. */
public class RegionLook internal constructor(private val style: JsonObject?, private val tokens: Tokens) {
    public fun color(key: String): Color? = style?.get(key)?.let(tokens::color)

    public fun length(key: String): Float? = style?.get(key)?.let(tokens::length)

    /** What a style key holds, for a shape a platform reads itself. */
    public fun value(key: String): JsonElement? = style?.get(key)
}

/** How the design dresses a region of type [type] in [mode]. */
public fun Bundle.region(type: String, mode: Mode): RegionLook = RegionLook(components[type]?.style, Tokens.of(this, mode))
