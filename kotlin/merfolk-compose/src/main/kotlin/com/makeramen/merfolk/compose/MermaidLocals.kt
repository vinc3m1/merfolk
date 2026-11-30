package com.makeramen.merfolk.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.resolveAsTypeface
import com.makeramen.merfolk.android.SystemContrast
import com.makeramen.merfolk.android.of
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidStyle

// The Compose idioms for styling (docs/design/2026-11-30-host-styling.md, section 5): one style for a
// screen, the app's own dark theme, and a FontFamily as a MermaidFont.

/**
 * The style [Mermaid] and [MermaidViewer] draw with when they are given none. Provide it once in an
 * app's theme function, so every diagram on the screen follows it:
 *
 * ```kotlin
 * CompositionLocalProvider(
 *     LocalMermaidStyle provides MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST),
 *     LocalMermaidDarkTheme provides darkTheme,
 * ) { content() }
 * ```
 */
public val LocalMermaidStyle: ProvidableCompositionLocal<MermaidStyle> = staticCompositionLocalOf { MermaidStyle() }

/**
 * The app's own dark theme, which [com.makeramen.merfolk.core.MermaidColorScheme.AUTOMATIC] follows
 * when set: for an app with a dark-mode setting of its own. Null, the default, follows the system
 * (`isSystemInDarkTheme()`).
 */
public val LocalMermaidDarkTheme: ProvidableCompositionLocal<Boolean?> = staticCompositionLocalOf { null }

/**
 * A [MermaidFont] that draws with [fontFamily] at [weight], under [name]: the family is resolved to a
 * typeface with the composition's font resolver and registered for [name]
 * (`MermaidConfiguration.registerFont`), again when a downloadable font finishes loading. One name
 * stands for one typeface, so give each family its own name. Pass it as [MermaidStyle.font].
 */
@Composable
public fun rememberMermaidFont(name: String, fontFamily: FontFamily, weight: FontWeight = FontWeight.Normal): MermaidFont {
    val resolver = LocalFontFamilyResolver.current
    val typeface by remember(resolver, fontFamily, weight) { resolver.resolveAsTypeface(fontFamily, weight) }
    return remember(name, typeface) { MermaidFont.of(name, typeface) }
}

/** Whether [style] draws with increased contrast now: its own setting, or the system's, watched while composed. */
@Composable
internal fun rememberHighContrast(style: MermaidStyle): Boolean {
    val context = LocalContext.current
    var system by remember(context) { mutableStateOf(SystemContrast.isHigh(context)) }
    DisposableEffect(context) {
        system = SystemContrast.isHigh(context)
        val stop = SystemContrast.watch(context) { system = SystemContrast.isHigh(context) }
        onDispose { stop() }
    }
    return style.isHighContrast(system)
}
