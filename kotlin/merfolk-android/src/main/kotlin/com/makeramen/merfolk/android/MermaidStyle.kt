package com.makeramen.merfolk.android

import android.content.res.Configuration
import android.graphics.Typeface
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.ThemeMetrics

/** Which palette a view draws with. */
public enum class MermaidColorScheme {
    /** Follows the system night mode (`uiMode`). */
    Automatic,
    Light,
    Dark,
}

/** The label font. */
public sealed class MermaidFont {
    /** Identifies the font in the measurer fingerprint and the scene cache key. */
    public abstract val key: String
    public abstract val typeface: Typeface

    /** The system font (Roboto, or the device's default). */
    public object System : MermaidFont() {
        override val key: String get() = "system"
        override val typeface: Typeface get() = Typeface.DEFAULT
    }

    /** A host font. [name] must identify [typeface]: equal names are assumed to measure the same. */
    public class Named(public val name: String, override val typeface: Typeface) : MermaidFont() {
        override val key: String get() = "named:$name"

        override fun equals(other: Any?): Boolean = other is Named && name == other.name

        override fun hashCode(): Int = name.hashCode()
    }
}

/**
 * How a Mermaid view looks (theming doc, section 8; v1 subset).
 *
 * Only [font] and [fontSize] change the layout. [colorScheme] and [drawBackground] are a repaint.
 *
 * @property fontSize base label size in design points (scaled by the user's text-size setting).
 * @property drawBackground fill the view with the theme's `background` token behind the diagram.
 */
public data class MermaidStyle(
    val colorScheme: MermaidColorScheme = MermaidColorScheme.Automatic,
    val font: MermaidFont = MermaidFont.System,
    val fontSize: Double = 14.0,
    val drawBackground: Boolean = true,
) {
    /** True when this style draws with the dark palette under [configuration]. */
    public fun isDark(configuration: Configuration): Boolean = when (colorScheme) {
        MermaidColorScheme.Light -> false
        MermaidColorScheme.Dark -> true
        MermaidColorScheme.Automatic ->
            (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** The core theme for this style: neo-lite with this style's metric tokens. */
    public fun theme(): Theme {
        val base = Theme.NEO_LITE
        if (fontSize == base.metrics.fontSize) return base
        return Theme(ThemeMetrics(fontSize = fontSize), base.geometry, base.light, base.dark)
    }
}
