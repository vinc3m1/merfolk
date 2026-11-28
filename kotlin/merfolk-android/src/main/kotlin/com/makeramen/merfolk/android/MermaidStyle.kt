package com.makeramen.merfolk.android

import android.content.res.Configuration
import android.graphics.Typeface
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.Rgba
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.ThemeMetrics
import com.makeramen.merfolk.core.ThemeOverride
import com.makeramen.merfolk.core.ThemeResolver

/** Whether a view uses the source's `themeVariables` (frontmatter or `%%{init}%%`) above the host's colours. */
public enum class MermaidSourceTheme {
    /** The source's colours win over the host's, as in Mermaid (theming doc, section 4). */
    Honor,

    /** The host's colours only: the source's `themeVariables` are dropped. Element styles still apply. */
    Ignore,
}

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

    /**
     * A host font. [name] must identify [typeface]: equal names are assumed to measure the same. Its
     * [key] carries the name's length, so no name can read as another font's key or as more of the
     * fingerprint (a name with `;` in it).
     */
    public class Named(public val name: String, override val typeface: Typeface) : MermaidFont() {
        override val key: String get() = "named:${name.length}:$name"

        override fun equals(other: Any?): Boolean = other is Named && name == other.name

        override fun hashCode(): Int = name.hashCode()
    }
}

/**
 * A theme colour token: any Mermaid `themeVariables` colour name, or merfolk's `shadowColor`.
 * Palette slots are `borderColorArray[i]` ([borderColor]) and `bkgColorArray[i]` ([clusterFill]).
 * The constants are the ones people set most.
 */
@JvmInline
public value class MermaidToken(public val name: String) {
    public companion object {
        /** Behind the diagram (drawn when [MermaidStyle.drawBackground]); seeds `lineColor`. */
        public val Background: MermaidToken = MermaidToken("background")

        /** Mermaid's main seed: secondary and tertiary colours and borders derive from it. */
        public val PrimaryColor: MermaidToken = MermaidToken("primaryColor")
        public val PrimaryTextColor: MermaidToken = MermaidToken("primaryTextColor")
        public val PrimaryBorderColor: MermaidToken = MermaidToken("primaryBorderColor")
        public val SecondaryColor: MermaidToken = MermaidToken("secondaryColor")
        public val TertiaryColor: MermaidToken = MermaidToken("tertiaryColor")

        /** Edges and arrowheads. */
        public val LineColor: MermaidToken = MermaidToken("lineColor")

        /** Node fill. */
        public val MainBkg: MermaidToken = MermaidToken("mainBkg")

        /** Node outline. */
        public val NodeBorder: MermaidToken = MermaidToken("nodeBorder")

        /** Node and edge label text. */
        public val NodeTextColor: MermaidToken = MermaidToken("nodeTextColor")

        /**
         * Subgraph fill in the dark scheme, which has no fill palette. In light, subgraphs are filled
         * from the palette slots ([clusterFill]), which outrank it in Mermaid too.
         */
        public val ClusterBkg: MermaidToken = MermaidToken("clusterBkg")

        /** Mermaid's plain subgraph outline. Not drawn: the palette slots ([borderColor]) outrank it, as in Mermaid. */
        public val ClusterBorder: MermaidToken = MermaidToken("clusterBorder")

        /** Subgraph titles. */
        public val TitleColor: MermaidToken = MermaidToken("titleColor")

        /** The box behind an edge label. */
        public val EdgeLabelBackground: MermaidToken = MermaidToken("edgeLabelBackground")

        /** merfolk's hard shadow under nodes; transparent turns it off. */
        public val ShadowColor: MermaidToken = MermaidToken("shadowColor")

        /** Palette slot [slot] (0–11): the border colours of clusters and other containers. */
        public fun borderColor(slot: Int): MermaidToken = MermaidToken("borderColorArray[$slot]")

        /**
         * Palette slot [slot] (0–11): the fill of the subgraphs in that slot, in light. Subgraph k
         * (in declaration order, outer before inner) takes slot k mod 12.
         */
        public fun clusterFill(slot: Int): MermaidToken = MermaidToken("bkgColorArray[$slot]")
    }
}

/** A colour for each scheme, as ARGB ints (`android.graphics.Color`). */
public data class MermaidColor(val light: Int, val dark: Int) {
    /** The same colour in light and dark. */
    public constructor(argb: Int) : this(argb, argb)
}

/**
 * How a Mermaid view looks (theming doc, section 8; v1 subset).
 *
 * Only [font] and [fontSize] change the layout. [colorScheme], [colors] and [drawBackground] are a
 * repaint.
 *
 * @property fontSize base label size in design points (scaled by the user's text-size setting).
 * @property drawBackground fill the view with the theme's `background` token behind the diagram.
 * @property colors the host's theme colours (precedence level 2, under the source's
 *   `themeVariables`). They seed Mermaid's derivation as `themeVariables` do, so
 *   [MermaidToken.PrimaryColor] changes the colours derived from it, and any token can be set directly.
 * @property sourceTheme whether the source's `themeVariables` apply above [colors] (the default) or are
 *   dropped. `classDef`, `style` and `linkStyle` colours always apply.
 */
public data class MermaidStyle(
    val colorScheme: MermaidColorScheme = MermaidColorScheme.Automatic,
    val font: MermaidFont = MermaidFont.System,
    val fontSize: Double = 14.0,
    val drawBackground: Boolean = true,
    val colors: Map<MermaidToken, MermaidColor> = emptyMap(),
    val sourceTheme: MermaidSourceTheme = MermaidSourceTheme.Honor,
) {
    /** The light and dark palettes for [colors], resolved once per style. */
    private val palettes: Array<Palette> by lazy {
        val base = Theme.NEO_LITE
        if (colors.isEmpty()) {
            arrayOf(base.light, base.dark)
        } else {
            arrayOf(resolve(false).palette(base.light), resolve(true).palette(base.dark))
        }
    }

    private fun resolve(dark: Boolean, source: List<ThemeOverride> = emptyList()) = ThemeResolver.resolve(
        dark,
        colors.entries.sortedBy { it.key.name }.map { (token, color) ->
            val argb = if (dark) color.dark else color.light
            ThemeOverride(token.name, Rgba((argb ushr 16) and 0xff, (argb ushr 8) and 0xff, argb and 0xff, (argb ushr 24) and 0xff).hex())
        },
        source,
    )

    /** The colours to draw with: neo-lite's, with [colors] resolved for the light or [dark] scheme. */
    @MerfolkInternal
    public fun palette(dark: Boolean): Palette = palettes[if (dark) 1 else 0]

    /**
     * The colours to draw [diagram] with: neo-lite's, then [colors], then the diagram's source
     * `themeVariables` unless [sourceTheme] drops them. Cached on the diagram for this style.
     */
    @MerfolkInternal
    public fun palette(dark: Boolean, diagram: MermaidDiagram?): Palette {
        if (diagram == null) return palette(dark)
        val scene = diagram.scene
        val source = scene.sourceTheme
        val ignore = sourceTheme == MermaidSourceTheme.Ignore && source.isNotEmpty()
        // With no host colours the scene's own palettes already hold the source's.
        if (colors.isEmpty() && !ignore) return if (dark) scene.dark else scene.light
        // The scene's palettes name the tokens its family draws with (a sequence diagram has more
        // than neo-lite's); the host's colours, and the source's unless ignored, resolve onto them,
        // and the colours the family derives from those are derived again.
        val used = if (ignore) emptyList() else source
        val p = diagram.palettes(colors to ignore) {
            arrayOf(resolve(false, used).scenePalette(scene.light, false), resolve(true, used).scenePalette(scene.dark, true))
        }
        return p[if (dark) 1 else 0]
    }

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
