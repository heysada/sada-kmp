package com.heysada.sanad

import com.heysada.core.CoreJson
import com.heysada.core.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ui.view.BundleShelf
import ui.view.ViewJson
import ui.view.ViewNode

// The contact form drawn from the app's design (ADR 031): sanad-support fills it from the published
// design, and the device draws it with the design's bundle. Offline it draws the form and the
// bundle it saved last (per app, the form per language too) and queues what is sent; with nothing
// saved, Support can't be reached. It never draws a form another way.

private const val DESIGN_KEY = "support.design"
private const val CONFIG_KEY = "support.config"

private fun nodes(node: ViewNode): Sequence<ViewNode> =
    sequence {
        yield(node)
        for (child in node.children.orEmpty()) yieldAll(nodes(child))
    }

/** A node that is a field, or a button that submits, here or below. */
private fun answers(node: ViewNode): Boolean = nodes(node).any { it.field != null || it.action?.kind == "submit" }

/**
 * The form's view, ready to draw, or null when it can't send: not a view, or one missing the
 * locked `message` field or the `send` button. The messenger keeps its own header, so the view's
 * leading top-level parts with no field and no submit (the template's header) are left out; the
 * email field starts with what the host knows. Sanad web's `sheetView` holds the same rules.
 */
public fun sheetView(
    json: JsonObject?,
    email: String?,
    message: String? = null,
): ViewNode? {
    val view = json?.let { runCatching { ViewJson.decodeFromJsonElement(ViewNode.serializer(), it) }.getOrNull() } ?: return null
    val all = nodes(view).toList()
    if (all.none { it.id == "message" && it.field?.name == "message" }) return null
    if (all.none { it.id == "send" && it.action?.kind == "submit" }) return null
    fun fill(node: ViewNode): ViewNode {
        val field = node.field
        val filled =
            when {
                field?.name == "email" && !email.isNullOrBlank() -> node.copy(field = field.copy(default = JsonPrimitive(email)))
                field?.name == "message" && !message.isNullOrBlank() -> node.copy(field = field.copy(default = JsonPrimitive(message)))
                else -> node
            }
        return filled.copy(children = node.children?.map(::fill))
    }
    val root = fill(view)
    val children = root.children ?: return root
    val first = children.indexOfFirst(::answers)
    return if (first > 0) root.copy(children = children.drop(first)) else root
}

/**
 * One app's saved bundle: the keeper's shelf. The keeper reads it synchronously, so what the store
 * holds is read once before ([load]), and a save goes to the store in [scope].
 */
internal class DesignShelf(
    private val store: KeyValueStore,
    apiUrl: String,
    appKey: String,
    private val scope: CoroutineScope,
) : BundleShelf {
    private val key = "$DESIGN_KEY|$apiUrl|$appKey"
    private var held: String? = null

    suspend fun fetch() {
        held = runCatching { store.get(key) }.getOrNull()
    }

    override fun load(): String? = held

    override fun save(value: String) {
        held = value
        scope.launch { runCatching { store.set(key, value) } }
    }
}

/**
 * The config sanad-support answered for the app in [lang], saved for offline ([answered] as it
 * came); or, offline, the one saved. Storage that fails keeps what was answered.
 */
internal suspend fun savedConfig(
    store: KeyValueStore,
    apiUrl: String,
    appKey: String,
    lang: String,
    answered: String?,
): SupportConfig? {
    val key = "$CONFIG_KEY|$apiUrl|$appKey|$lang"
    val text =
        runCatching {
            if (answered != null) answered.also { store.set(key, it) } else store.get(key)
        }.getOrElse { answered } ?: return null
    return runCatching { CoreJson.decodeFromString(SupportConfig.serializer(), text) }.getOrNull()
}
