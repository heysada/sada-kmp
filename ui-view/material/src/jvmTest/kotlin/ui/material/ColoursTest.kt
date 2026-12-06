package ui.material

import androidx.compose.material3.ColorScheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ui.view.Bundle
import ui.view.Mode
import ui.view.Tokens
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ColoursTest {
    private val fixtures = File(System.getProperty("ui.fixtures"))
    private val bundle = Bundle.parse(fixtures.resolve("bundle.json").readText())
    private val chrome = Json.parseToJsonElement(fixtures.resolve("chrome.json").readText()).jsonObject

    private fun ColorScheme.role(name: String) =
        when (name) {
            "primary" -> primary
            "surfaceTint" -> surfaceTint
            "onPrimary" -> onPrimary
            "background" -> background
            "surface" -> surface
            "onBackground" -> onBackground
            "onSurface" -> onSurface
            "onSurfaceVariant" -> onSurfaceVariant
            "surfaceVariant" -> surfaceVariant
            "surfaceContainer" -> surfaceContainer
            "surfaceContainerHigh" -> surfaceContainerHigh
            "surfaceContainerHighest" -> surfaceContainerHighest
            "secondaryContainer" -> secondaryContainer
            "onSecondaryContainer" -> onSecondaryContainer
            "outline" -> outline
            "outlineVariant" -> outlineVariant
            "error" -> error
            else -> error("chrome.json names a Material role this table doesn't: $name")
        }

    @Test
    fun everyMaterialRoleWearsTheTokenTheSharedTableNames() {
        val roles = chrome["roles"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        val material = chrome["material"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        for (mode in Mode.entries) {
            val scheme = designColours(bundle, dark = mode == Mode.Dark)
            val tokens = Tokens.of(bundle, mode)
            for ((name, role) in material) {
                assertEquals(tokens.colorAt(roles.getValue(role)), scheme.role(name), "${mode.key} $name ← $role")
            }
        }
    }
}
