package ui.material

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ui.view.Bundle
import ui.view.Mode
import ui.view.Tokens

/**
 * The design's colours as Material's, light or dark, for what a host draws around its views (a
 * screen's frame, a sheet's header and tabs). The one table every platform holds:
 * `sdk/ui/fixtures/chrome.json` (Flutter's `uiThemeData`, the web's `chromeOf`); a role the bundle
 * has no colour for keeps Material's own.
 */
public fun designColours(bundle: Bundle, dark: Boolean): ColorScheme {
    val tokens = Tokens.of(bundle, if (dark) Mode.Dark else Mode.Light)
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
    fun pick(path: String, now: Color) = tokens.colorAt(path) ?: now
    val primary = pick("color.primary", scheme.primary)
    val background = pick("color.background", scheme.background)
    val text = pick("color.text", scheme.onSurface)
    val surface = pick("color.surface", scheme.surfaceVariant)
    val border = pick("color.border", scheme.outline)
    return scheme.copy(
        primary = primary,
        surfaceTint = primary,
        onPrimary = pick("color.on_primary", scheme.onPrimary),
        background = background,
        surface = background,
        onBackground = text,
        onSurface = text,
        onSurfaceVariant = pick("color.muted", scheme.onSurfaceVariant),
        surfaceVariant = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = pick("color.surface_alt", scheme.surfaceContainerHighest),
        secondaryContainer = pick("color.tint", scheme.secondaryContainer),
        onSecondaryContainer = text,
        outline = border,
        outlineVariant = border,
        error = pick("color.danger", scheme.error),
    )
}
