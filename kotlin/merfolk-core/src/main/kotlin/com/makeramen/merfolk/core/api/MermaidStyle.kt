package com.makeramen.merfolk.core

// How a Mermaid view looks: stable tier. Platform-neutral, so every view (and a later one on another
// platform) takes the same value; the platform parts (night mode, the font's typeface) are in the UI
// modules. Port changes line by line to MermaidStyle.swift.

/** Whether a view uses the source's `themeVariables` (frontmatter or `%%{init}%%`) above the host's colours. */
public enum class MermaidSourceTheme {
    /** The source's colours win over the host's, as in Mermaid (theming doc, section 4). */
    HONOR,

    /** The host's colours only: the source's `themeVariables` are dropped. Element styles still apply. */
    IGNORE,
}

/** Which palette a view draws with. */
public enum class MermaidColorScheme {
    /** Follows the system's dark theme (night mode on Android). */
    AUTOMATIC,
    LIGHT,
    DARK,
}

/**
 * The label font: a name on every platform. On Android a [Named] font draws with the typeface
 * registered for its name (`MermaidConfiguration.registerFont`), else the system family of that
 * name; on iOS, with the app's or the system's font of that PostScript or family name.
 */
public sealed class MermaidFont {
    /** Identifies the font in the measurer fingerprint and the scene cache key. */
    public abstract val key: String

    /** The system font (Roboto, or the device's default; SF Pro on iOS). */
    public object System : MermaidFont() {
        override val key: String get() = "system"

        override fun toString(): String = "System"
    }

    /**
     * A host font by name. Equal names are assumed to measure the same, so one name stands for one
     * typeface. Its [key] carries the name's length, so no name can read as another font's key or as
     * more of the fingerprint (a name with `;` in it).
     */
    public class Named(public val name: String) : MermaidFont() {
        override val key: String get() = "named:${name.length}:$name"

        override fun equals(other: Any?): Boolean = other is Named && name == other.name

        override fun hashCode(): Int = name.hashCode()

        override fun toString(): String = "Named($name)"
    }
}

/**
 * A theme colour token: any Mermaid `themeVariables` colour name, or merfolk's `shadowColor`.
 * Palette slots are `borderColorArray[i]` ([borderColor]) and `bkgColorArray[i]` ([clusterFill]).
 * The constants are the ones people set most.
 *
 * A plain class, so Java can make one (`new MermaidToken("pie1")`). Equal by [name].
 */
public class MermaidToken(public val name: String) {
    override fun equals(other: Any?): Boolean = other is MermaidToken && name == other.name

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        /** Behind the diagram (drawn when [MermaidStyle.drawBackground]); seeds `lineColor`. */
        @JvmField
        public val BACKGROUND: MermaidToken = MermaidToken("background")

        /** Mermaid's main seed: secondary and tertiary colours and borders derive from it. */
        @JvmField
        public val PRIMARY_COLOR: MermaidToken = MermaidToken("primaryColor")

        @JvmField
        public val PRIMARY_TEXT_COLOR: MermaidToken = MermaidToken("primaryTextColor")

        @JvmField
        public val PRIMARY_BORDER_COLOR: MermaidToken = MermaidToken("primaryBorderColor")

        @JvmField
        public val SECONDARY_COLOR: MermaidToken = MermaidToken("secondaryColor")

        @JvmField
        public val TERTIARY_COLOR: MermaidToken = MermaidToken("tertiaryColor")

        /** Edges and arrowheads. */
        @JvmField
        public val LINE_COLOR: MermaidToken = MermaidToken("lineColor")

        /** Node fill. */
        @JvmField
        public val MAIN_BKG: MermaidToken = MermaidToken("mainBkg")

        /** Node outline. */
        @JvmField
        public val NODE_BORDER: MermaidToken = MermaidToken("nodeBorder")

        /** Node and edge label text. */
        @JvmField
        public val NODE_TEXT_COLOR: MermaidToken = MermaidToken("nodeTextColor")

        /**
         * Subgraph fill in the dark scheme, which has no fill palette. In light, subgraphs are filled
         * from the palette slots ([clusterFill]), which outrank it in Mermaid too.
         */
        @JvmField
        public val CLUSTER_BKG: MermaidToken = MermaidToken("clusterBkg")

        /** Mermaid's plain subgraph outline. Not drawn: the palette slots ([borderColor]) outrank it, as in Mermaid. */
        @JvmField
        public val CLUSTER_BORDER: MermaidToken = MermaidToken("clusterBorder")

        /** Subgraph titles. */
        @JvmField
        public val TITLE_COLOR: MermaidToken = MermaidToken("titleColor")

        /** The box behind an edge label. */
        @JvmField
        public val EDGE_LABEL_BACKGROUND: MermaidToken = MermaidToken("edgeLabelBackground")

        /** merfolk's hard shadow under nodes; transparent turns it off. */
        @JvmField
        public val SHADOW_COLOR: MermaidToken = MermaidToken("shadowColor")

        /** Palette slot [slot] (0–11): the border colours of clusters and other containers. */
        @JvmStatic
        public fun borderColor(slot: Int): MermaidToken = MermaidToken("borderColorArray[$slot]")

        /**
         * Palette slot [slot] (0–11): the fill of the subgraphs in that slot, in light. Subgraph k
         * (in declaration order, outer before inner) takes slot k mod 12.
         */
        @JvmStatic
        public fun clusterFill(slot: Int): MermaidToken = MermaidToken("bkgColorArray[$slot]")
    }
}

/** A colour for each scheme, as 8-bit sRGB ARGB ints (`0xAARRGGBB`, as `android.graphics.Color` holds them). */
public class MermaidColor(public val light: Int, public val dark: Int) {
    /** The same colour in light and dark. */
    public constructor(argb: Int) : this(argb, argb)

    override fun equals(other: Any?): Boolean = other is MermaidColor && light == other.light && dark == other.dark

    override fun hashCode(): Int = 31 * light + dark

    override fun toString(): String = "MermaidColor(light=#${Integer.toHexString(light)}, dark=#${Integer.toHexString(dark)})"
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
 *   [MermaidToken.PRIMARY_COLOR] changes the colours derived from it, and any token can be set directly.
 * @property sourceTheme whether the source's `themeVariables` apply above [colors] (the default) or are
 *   dropped. `classDef`, `style` and `linkStyle` colours always apply.
 *
 * Immutable. A plain class, not a `data class`, so a later version can add options without breaking
 * hosts: change one with the `with…` functions (`style.withFontSize(16.0)`).
 */
public class MermaidStyle @JvmOverloads constructor(
    public val colorScheme: MermaidColorScheme = MermaidColorScheme.AUTOMATIC,
    public val font: MermaidFont = MermaidFont.System,
    public val fontSize: Double = 14.0,
    public val drawBackground: Boolean = true,
    public val colors: Map<MermaidToken, MermaidColor> = emptyMap(),
    public val sourceTheme: MermaidSourceTheme = MermaidSourceTheme.HONOR,
) {
    /** This style with [colorScheme]. */
    public fun withColorScheme(colorScheme: MermaidColorScheme): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    /** This style with [font]. */
    public fun withFont(font: MermaidFont): MermaidStyle = MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    /** This style with [fontSize]. */
    public fun withFontSize(fontSize: Double): MermaidStyle = MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    /** This style with [drawBackground]. */
    public fun withDrawBackground(drawBackground: Boolean): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    /** This style with [colors] instead of its own. */
    public fun withColors(colors: Map<MermaidToken, MermaidColor>): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    /** This style with [sourceTheme]. */
    public fun withSourceTheme(sourceTheme: MermaidSourceTheme): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceTheme)

    override fun equals(other: Any?): Boolean =
        other is MermaidStyle && colorScheme == other.colorScheme && font == other.font && fontSize == other.fontSize &&
            drawBackground == other.drawBackground && colors == other.colors && sourceTheme == other.sourceTheme

    override fun hashCode(): Int {
        var result = colorScheme.hashCode()
        result = 31 * result + font.hashCode()
        result = 31 * result + fontSize.hashCode()
        result = 31 * result + drawBackground.hashCode()
        result = 31 * result + colors.hashCode()
        result = 31 * result + sourceTheme.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidStyle(colorScheme=$colorScheme, font=${font.key}, fontSize=$fontSize, drawBackground=$drawBackground, " +
            "colors=$colors, sourceTheme=$sourceTheme)"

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
     * The colours to draw [scene] with: neo-lite's, then [colors], then the scene's source
     * `themeVariables` unless [sourceTheme] drops them. [cached] keeps the light and dark pair by its
     * key (the diagram's cache, for the last style drawn with) and resolves it when it has none.
     */
    @MerfolkInternal
    public fun palette(dark: Boolean, scene: Scene, cached: (key: Any, resolve: () -> Array<Palette>) -> Array<Palette>): Palette {
        val source = scene.sourceTheme
        val ignore = sourceTheme == MermaidSourceTheme.IGNORE && source.isNotEmpty()
        // With no host colours the scene's own palettes already hold the source's.
        if (colors.isEmpty() && !ignore) return if (dark) scene.dark else scene.light
        // The scene's palettes name the tokens its family draws with (a sequence diagram has more
        // than neo-lite's); the host's colours, and the source's unless ignored, resolve onto them,
        // and the colours the family derives from those are derived again.
        val used = if (ignore) emptyList() else source
        val p = cached(colors to ignore) {
            arrayOf(resolve(false, used).scenePalette(scene.light, false), resolve(true, used).scenePalette(scene.dark, true))
        }
        return p[if (dark) 1 else 0]
    }

    /** The core theme for this style: neo-lite with this style's metric tokens. */
    @MerfolkInternal
    public fun theme(): Theme {
        val base = Theme.NEO_LITE
        if (fontSize == base.metrics.fontSize) return base
        return Theme(ThemeMetrics(fontSize = fontSize), base.geometry, base.light, base.dark)
    }

    public companion object {
        /** The default: follows the system's dark theme. */
        @JvmField
        public val AUTOMATIC: MermaidStyle = MermaidStyle()

        /** Always the light palette. */
        @JvmField
        public val LIGHT: MermaidStyle = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)

        /** Always the dark palette. */
        @JvmField
        public val DARK: MermaidStyle = MermaidStyle(colorScheme = MermaidColorScheme.DARK)
    }
}
