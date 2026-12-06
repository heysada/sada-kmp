package com.heysada.rafiq.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.model.AppInfo
import ui.material.designColours
import ui.view.Bundle
import ui.view.Mode
import ui.view.Tokens

internal val LocalStrings = staticCompositionLocalOf { RafiqStrings.English }

/** The screens' language (`ar`, `en-GB`, …), for dates and times; null is the device's. */
internal val LocalLanguage = staticCompositionLocalOf<String?> { null }

/** The app's design bundle (ADR 031), which [RafiqTheme] provides: every part's view draws with it. */
public val LocalDesign: ProvidableCompositionLocal<Bundle> = staticCompositionLocalOf {
    error("A part is drawn inside RafiqTheme, which holds the app's design")
}

/** The words the screens show, from inside one. */
public val rafiqStrings: RafiqStrings
    @Composable get() = LocalStrings.current

/** The app's brand as its design names it (`brand.name`, `brand.assistant_name`, `brand.logo`). */
public data class Brand(val name: String?, val assistantName: String?, val logo: String?)

private fun Tokens.word(path: String): String? = stringAt(path)?.trim()?.takeIf { it.isNotEmpty() }

/** A logo the screens may load: https, http, or a path on the API. */
private val LOGO = Regex("^(https?://|/)", RegexOption.IGNORE_CASE)

public fun brandOf(bundle: Bundle): Brand {
    val tokens = Tokens.of(bundle, Mode.Light)
    return Brand(
        name = tokens.word("brand.name"),
        assistantName = tokens.word("brand.assistant_name"),
        logo = tokens.word("brand.logo")?.takeIf(LOGO::containsMatchIn),
    )
}

/** What the screens call the assistant: the client's choice, else the design's brand, else the app's name. */
public fun assistantName(app: AppInfo?, bundle: Bundle): String {
    val brand = brandOf(bundle)
    return app?.settings?.assistantName?.takeIf { it.isNotBlank() }
        ?: brand.assistantName
        ?: brand.name
        ?: app?.name.orEmpty()
}

/** Whether the host shows its screens dark: its own Material theme's background says so. */
@Composable
public fun hostIsDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < HALF

private const val HALF = 0.5f

/**
 * The screens' frame: the app's design (its colours, and the bundle every part's view draws with),
 * the words of [language] and its direction; light or dark as the host's own theme is ([dark]). The SDK's screens put themselves in it; a host only
 * needs it to draw the SDK's parts in its own screens.
 */
@Composable
public fun RafiqTheme(
    bundle: Bundle,
    language: String?,
    strings: (String?) -> RafiqStrings = RafiqStrings::of,
    dark: Boolean = hostIsDark(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = designColours(bundle, dark), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalDesign provides bundle,
            LocalStrings provides strings(language),
            LocalLanguage provides language,
            LocalLayoutDirection provides if (isArabic(language)) LayoutDirection.Rtl else LayoutDirection.Ltr,
            content = content,
        )
    }
}

/**
 * A screen in its frame, once the app's design has come: [content] is drawn in [RafiqTheme]. Until
 * then a line says it loads, or that the design can't be read now; the keeper reads it while the
 * screen shows.
 */
@Composable
internal fun Designed(rafiq: Rafiq, app: AppInfo?, strings: (String?) -> RafiqStrings, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    DisposableEffect(rafiq) {
        rafiq.design.open()
        onDispose { rafiq.design.close() }
    }
    val design by rafiq.design.state.collectAsState()
    val language = languageOf(rafiq, app)
    val bundle = design.bundle
    if (bundle != null) {
        RafiqTheme(bundle, language, strings, content = content)
        return
    }
    val words = strings(language)
    Box(modifier.fillMaxSize().testTag("design-gate"), contentAlignment = Alignment.Center) {
        Text(if (design.failed) words.designUnavailable else words.loading, Modifier.padding(24.dp))
    }
}
