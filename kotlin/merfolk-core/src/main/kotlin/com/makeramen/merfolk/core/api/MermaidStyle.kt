package com.makeramen.merfolk.core

// How a Mermaid view looks: stable tier. Platform-neutral, so every view (and a later one on another
// platform) takes the same value; the platform parts (night mode, the font's typeface) are in the UI
// modules. Port changes line by line to MermaidStyle.swift.

/**
 * What a diagram's source may change about how it looks (docs/design/2026-11-30-host-styling.md,
 * section 1): its `themeVariables` (frontmatter, `%%{init}%%`), its element styles (`classDef`,
 * `class`, `:::`, `style`, `linkStyle`) and the colours a family's own statements set (C4's
 * `UpdateElementStyle`, a quadrant point's, a sequence `rect`'s). Each value trusts the source less
 * than the one before. Layout settings (direction, spacing, `curve`, a Gantt chart's `dateFormat`)
 * always apply: they say what the diagram is. A layout input: a change lays the diagram out again.
 *
 * An open value, not an enum: a `when` over it keeps an `else` branch. Hosts use the constants; equal
 * by [id].
 *
 * @property id the choice's name: `all`, `themeFromHost`, `colorsFromHost` or `none`.
 */
public class MermaidSourceStyles private constructor(public val id: String, internal val level: Int) {
    override fun equals(other: Any?): Boolean = other is MermaidSourceStyles && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /** Everything the source sets applies over the host's colours, as in Mermaid. The default. */
        @JvmField
        public val ALL: MermaidSourceStyles = MermaidSourceStyles("all", 0)

        /**
         * The host's theme: the source's `themeVariables` colours are dropped. Its element styles still
         * apply, colours included, so a model's highlight (`style err fill:#fdd`) keeps its meaning;
         * pair it with [MermaidContrast.HIGH] to keep their text readable.
         */
        @JvmField
        public val THEME_FROM_HOST: MermaidSourceStyles = MermaidSourceStyles("themeFromHost", 1)

        /**
         * Every colour from the host: also element styles' `fill`, `stroke` and `color`, and the
         * colours of C4 styles, quadrant points, sequence `box` and `rect`, and Sankey `nodeColors`.
         * Sizes, weights, italics and dashes still apply.
         */
        @JvmField
        public val COLORS_FROM_HOST: MermaidSourceStyles = MermaidSourceStyles("colorsFromHost", 2)

        /** Nothing from the source's styling: the diagram is drawn as if it had none. */
        @JvmField
        public val NONE: MermaidSourceStyles = MermaidSourceStyles("none", 3)
    }
}

/** Which palette a view draws with. */
public enum class MermaidColorScheme {
    /** Follows the system's dark theme (night mode on Android). */
    AUTOMATIC,
    LIGHT,
    DARK,
}

/**
 * Whether a view draws with increased contrast (docs/design/2026-11-30-host-styling.md, section 3): the
 * high-contrast variants of the host's colours ([MermaidColor.lightHighContrast]), then the contrast
 * floor, which paints text at least 4.5:1 against what is behind it and outlines, edges and dividers at
 * least 3:1 against the background, moving a colour that falls short toward black or white. A repaint.
 */
public enum class MermaidContrast {
    /** [HIGH] while the system asks for more contrast (Increase Contrast, high-contrast text), else [STANDARD]. */
    AUTOMATIC,

    /** The colours as resolved. */
    STANDARD,

    /** Always increased contrast: for diagrams from a source the host does not trust. */
    HIGH,
}

/**
 * The label font: a name on every platform. On Android a [Named] font draws with the typeface
 * registered for its name (`MermaidConfiguration.registerFont`, or merfolk-android's
 * `MermaidFont.of(name, typeface)`), else the system family of that name; on iOS, with the app's or
 * the system's font of that PostScript or family name.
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

    /** For the UI modules' helpers (merfolk-android's `MermaidFont.of(name, typeface)`). */
    public companion object
}

/**
 * A theme colour token: any Mermaid `themeVariables` colour name, or merfolk's `shadowColor`.
 * Palette slots are `borderColorArray[i]` ([borderColor]) and `bkgColorArray[i]` ([clusterFill]).
 * The constants are the ones people set most, and the README's "Theming" table says what each
 * family draws with. A name no family reads is logged in a debuggable app.
 *
 * In Mermaid's default theme (merfolk's), [PRIMARY_COLOR] does not recolour flowchart nodes: the
 * theme sets [MAIN_BKG] and [NODE_BORDER] itself. Set those for nodes.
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

        /**
         * Mermaid's main seed: secondary and tertiary colours derive from it, and through them pie
         * slices, mindmap and timeline sections. Not flowchart nodes: set [MAIN_BKG] for those.
         */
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

        /** Text outside shapes in most families (a git graph's, a Gantt chart's axis, a pie's legend seed). */
        @JvmField
        public val TEXT_COLOR: MermaidToken = MermaidToken("textColor")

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

        // Pie charts.

        /** A pie's slice outlines. */
        @JvmField
        public val PIE_STROKE_COLOR: MermaidToken = MermaidToken("pieStrokeColor")

        /** The circle around a pie. */
        @JvmField
        public val PIE_OUTER_STROKE_COLOR: MermaidToken = MermaidToken("pieOuterStrokeColor")

        @JvmField
        public val PIE_TITLE_TEXT_COLOR: MermaidToken = MermaidToken("pieTitleTextColor")

        /** The percentages on the slices. */
        @JvmField
        public val PIE_SECTION_TEXT_COLOR: MermaidToken = MermaidToken("pieSectionTextColor")

        @JvmField
        public val PIE_LEGEND_TEXT_COLOR: MermaidToken = MermaidToken("pieLegendTextColor")

        // Sequence diagrams.

        /** A participant's fill in the dark scheme (in light, participants take the palette's [clusterFill] slots). */
        @JvmField
        public val ACTOR_BKG: MermaidToken = MermaidToken("actorBkg")

        @JvmField
        public val ACTOR_BORDER: MermaidToken = MermaidToken("actorBorder")

        @JvmField
        public val ACTOR_TEXT_COLOR: MermaidToken = MermaidToken("actorTextColor")

        /** A participant's lifeline. */
        @JvmField
        public val ACTOR_LINE_COLOR: MermaidToken = MermaidToken("actorLineColor")

        /** Message arrows. */
        @JvmField
        public val SIGNAL_COLOR: MermaidToken = MermaidToken("signalColor")

        @JvmField
        public val SIGNAL_TEXT_COLOR: MermaidToken = MermaidToken("signalTextColor")

        @JvmField
        public val NOTE_BKG_COLOR: MermaidToken = MermaidToken("noteBkgColor")

        @JvmField
        public val NOTE_BORDER_COLOR: MermaidToken = MermaidToken("noteBorderColor")

        @JvmField
        public val NOTE_TEXT_COLOR: MermaidToken = MermaidToken("noteTextColor")

        /** The tab of a `loop`, `alt` or `opt` block. */
        @JvmField
        public val LABEL_BOX_BKG_COLOR: MermaidToken = MermaidToken("labelBoxBkgColor")

        /** A `loop`, `alt` or `opt` block's condition text. */
        @JvmField
        public val LOOP_TEXT_COLOR: MermaidToken = MermaidToken("loopTextColor")

        /** The numbers of `autonumber`. */
        @JvmField
        public val SEQUENCE_NUMBER_COLOR: MermaidToken = MermaidToken("sequenceNumberColor")

        // Gantt charts.

        @JvmField
        public val TASK_BKG_COLOR: MermaidToken = MermaidToken("taskBkgColor")

        @JvmField
        public val TASK_BORDER_COLOR: MermaidToken = MermaidToken("taskBorderColor")

        /** A task's name inside its bar. */
        @JvmField
        public val TASK_TEXT_COLOR: MermaidToken = MermaidToken("taskTextColor")

        @JvmField
        public val ACTIVE_TASK_BKG_COLOR: MermaidToken = MermaidToken("activeTaskBkgColor")

        @JvmField
        public val DONE_TASK_BKG_COLOR: MermaidToken = MermaidToken("doneTaskBkgColor")

        @JvmField
        public val CRIT_BKG_COLOR: MermaidToken = MermaidToken("critBkgColor")

        @JvmField
        public val CRIT_BORDER_COLOR: MermaidToken = MermaidToken("critBorderColor")

        /** The band behind a section's rows (drawn at 20%). */
        @JvmField
        public val SECTION_BKG_COLOR: MermaidToken = MermaidToken("sectionBkgColor")

        @JvmField
        public val TODAY_LINE_COLOR: MermaidToken = MermaidToken("todayLineColor")

        /** Palette slot [slot] (0–11): the border colours of clusters and other containers. */
        @JvmStatic
        public fun borderColor(slot: Int): MermaidToken = MermaidToken("borderColorArray[$slot]")

        /**
         * Palette slot [slot] (0–11): the fill of the subgraphs in that slot, in light. Subgraph k
         * (in declaration order, outer before inner) takes slot k mod 12.
         */
        @JvmStatic
        public fun clusterFill(slot: Int): MermaidToken = MermaidToken("bkgColorArray[$slot]")

        /** Pie slice [n] (1–12, as Mermaid numbers them: `pie1` is the first slice's). */
        @JvmStatic
        public fun pie(n: Int): MermaidToken = MermaidToken("pie$n")

        /**
         * Git graph branch [slot] (0–11, in the order branches are made): the same token as
         * [borderColor], since Mermaid's default theme colours branches from the palette. Mermaid's
         * classic `git0` to `git7` are not read.
         */
        @JvmStatic
        public fun gitBranch(slot: Int): MermaidToken = borderColor(slot)
    }
}

/**
 * A colour for each scheme, as 8-bit sRGB ARGB ints (`0xAARRGGBB`, as `android.graphics.Color` holds
 * them), with a high-contrast variant of each ([MermaidContrast.HIGH]) that is the same colour unless
 * given.
 */
public class MermaidColor @JvmOverloads constructor(
    public val light: Int,
    public val dark: Int,
    public val lightHighContrast: Int = light,
    public val darkHighContrast: Int = dark,
) {
    /** The same colour in light and dark. */
    public constructor(argb: Int) : this(argb, argb)

    /** The colour for the [dark] or light scheme, with [high] contrast or not. */
    @MerfolkInternal
    public fun of(dark: Boolean, high: Boolean): Int = if (dark) (if (high) darkHighContrast else this.dark) else if (high) lightHighContrast else light

    /** True when a high-contrast variant differs from its scheme's colour. */
    internal val hasHighContrast: Boolean get() = lightHighContrast != light || darkHighContrast != dark

    override fun equals(other: Any?): Boolean =
        other is MermaidColor && light == other.light && dark == other.dark && lightHighContrast == other.lightHighContrast &&
            darkHighContrast == other.darkHighContrast

    override fun hashCode(): Int {
        var result = 31 * light + dark
        result = 31 * result + lightHighContrast
        result = 31 * result + darkHighContrast
        return result
    }

    override fun toString(): String {
        val base = "MermaidColor(light=#${Integer.toHexString(light)}, dark=#${Integer.toHexString(dark)}"
        if (!hasHighContrast) return "$base)"
        return "$base, lightHighContrast=#${Integer.toHexString(lightHighContrast)}, darkHighContrast=#${Integer.toHexString(darkHighContrast)})"
    }
}

/**
 * How a Mermaid view looks (docs/design/2026-11-30-host-styling.md).
 *
 * [font], [fontSize], [sourceStyles] and [minFontSize] change the layout. [colorScheme], [colors],
 * [drawBackground] and [contrast] are a repaint.
 *
 * @property fontSize base label size in design points (scaled by the user's text-size setting).
 * @property drawBackground fill the view with the theme's `background` token behind the diagram. The
 *   contrast floor measures against `background` whether or not it is drawn, so a host that turns it
 *   off sets `background` to the colour behind the view.
 * @property colors the host's theme colours (precedence level 2, under the source's
 *   `themeVariables`). They seed Mermaid's derivation as `themeVariables` do, so
 *   [MermaidToken.PRIMARY_COLOR] changes the colours derived from it, and any token can be set directly.
 * @property sourceStyles what the source's own styling may change: everything (the default, as in
 *   Mermaid), or less, down to nothing, for a source the host does not trust.
 * @property contrast increased contrast: [MermaidContrast.AUTOMATIC] (the default) follows the system's
 *   setting.
 * @property minFontSize the smallest text size a source may set (an element style's `font-size`, a
 *   `themeVariables` size such as `pieSectionTextSize`); 0, the default, for none. A host that draws
 *   untrusted text sets it to [MermaidZoom.DEFAULT_MIN_TEXT_SIZE].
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
    public val sourceStyles: MermaidSourceStyles = MermaidSourceStyles.ALL,
    public val contrast: MermaidContrast = MermaidContrast.AUTOMATIC,
    public val minFontSize: Double = 0.0,
) {
    /** This style with [colorScheme]. */
    public fun withColorScheme(colorScheme: MermaidColorScheme): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [font]. */
    public fun withFont(font: MermaidFont): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [fontSize]. */
    public fun withFontSize(fontSize: Double): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [drawBackground]. */
    public fun withDrawBackground(drawBackground: Boolean): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [colors] instead of its own. */
    public fun withColors(colors: Map<MermaidToken, MermaidColor>): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [sourceStyles]. */
    public fun withSourceStyles(sourceStyles: MermaidSourceStyles): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [contrast]. */
    public fun withContrast(contrast: MermaidContrast): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    /** This style with [minFontSize]. */
    public fun withMinFontSize(minFontSize: Double): MermaidStyle =
        MermaidStyle(colorScheme, font, fontSize, drawBackground, colors, sourceStyles, contrast, minFontSize)

    override fun equals(other: Any?): Boolean =
        other is MermaidStyle && colorScheme == other.colorScheme && font == other.font && fontSize == other.fontSize &&
            drawBackground == other.drawBackground && colors == other.colors && sourceStyles == other.sourceStyles &&
            contrast == other.contrast && minFontSize == other.minFontSize

    override fun hashCode(): Int {
        var result = colorScheme.hashCode()
        result = 31 * result + font.hashCode()
        result = 31 * result + fontSize.hashCode()
        result = 31 * result + drawBackground.hashCode()
        result = 31 * result + colors.hashCode()
        result = 31 * result + sourceStyles.hashCode()
        result = 31 * result + contrast.hashCode()
        result = 31 * result + minFontSize.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidStyle(colorScheme=$colorScheme, font=${font.key}, fontSize=$fontSize, drawBackground=$drawBackground, " +
            "colors=$colors, sourceStyles=$sourceStyles, contrast=$contrast, minFontSize=$minFontSize)"

    /** True when going from [other] to this style needs a new measurement and layout. For the views. */
    @MerfolkInternal
    public fun changesLayout(other: MermaidStyle): Boolean =
        font != other.font || fontSize != other.fontSize || sourceStyles != other.sourceStyles || minFontSize != other.minFontSize

    /** Whether to draw with increased contrast when the system's setting is [systemHigh]. For the views. */
    @MerfolkInternal
    public fun isHighContrast(systemHigh: Boolean): Boolean = when (contrast) {
        MermaidContrast.AUTOMATIC -> systemHigh
        MermaidContrast.STANDARD -> false
        MermaidContrast.HIGH -> true
    }

    /** Light, dark, light high contrast, dark high contrast. */
    private fun index(dark: Boolean, high: Boolean): Int = (if (dark) 1 else 0) + (if (high) 2 else 0)

    /** True when some colour has a high-contrast variant of its own. */
    private val hasHighContrast: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) { colors.values.any { it.hasHighContrast } }

    /** The four palettes for [colors], resolved once per style. */
    private val palettes: Array<Palette> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val base = Theme.NEO_LITE
        if (colors.isEmpty()) {
            arrayOf(base.light, base.dark, base.light, base.dark)
        } else {
            val light = resolve(false, false).palette(base.light)
            val dark = resolve(true, false).palette(base.dark)
            if (!hasHighContrast) {
                arrayOf(light, dark, light, dark)
            } else {
                arrayOf(light, dark, resolve(false, true).palette(base.light), resolve(true, true).palette(base.dark))
            }
        }
    }

    private fun resolve(dark: Boolean, high: Boolean, source: List<ThemeOverride> = emptyList()) = ThemeResolver.resolve(
        dark,
        colors.entries.sortedBy { it.key.name }.map { (token, color) ->
            val argb = color.of(dark, high)
            ThemeOverride(token.name, Rgba((argb ushr 16) and 0xff, (argb ushr 8) and 0xff, argb and 0xff, (argb ushr 24) and 0xff).hex())
        },
        source,
    )

    /** The colours to draw with: neo-lite's, with [colors] resolved for the light or [dark] scheme, with [high] contrast or not. */
    @MerfolkInternal
    @JvmOverloads
    public fun palette(dark: Boolean, high: Boolean = false): Palette = palettes[index(dark, high)]

    /**
     * The colours to draw [scene] with: neo-lite's, then [colors], then the scene's source
     * `themeVariables` (those [sourceStyles] kept when the scene was built), with [high] contrast or
     * not. [cached] keeps the four palettes by their key (the diagram's cache, for the last style drawn
     * with) and resolves them when it has none.
     */
    @MerfolkInternal
    public fun palette(dark: Boolean, high: Boolean, scene: Scene, cached: (key: Any, resolve: () -> Array<Palette>) -> Array<Palette>): Palette {
        // With no host colours the scene's own palettes already hold the source's.
        if (colors.isEmpty()) return if (dark) scene.dark else scene.light
        // The scene's palettes name the tokens its family draws with (a sequence diagram has more
        // than neo-lite's); the host's colours, then the source's, resolve onto them, and the colours
        // the family derives from those are derived again.
        val source = scene.sourceTheme
        val p = cached(colors) {
            val light = resolve(false, false, source).scenePalette(scene.light, false)
            val dark = resolve(true, false, source).scenePalette(scene.dark, true)
            if (!hasHighContrast) {
                arrayOf(light, dark, light, dark)
            } else {
                arrayOf(
                    light, dark, resolve(false, true, source).scenePalette(scene.light, false),
                    resolve(true, true, source).scenePalette(scene.dark, true),
                )
            }
        }
        return p[index(dark, high)]
    }

    /** The core theme for this style: neo-lite with this style's metric tokens and its [sourceStyles] and [minFontSize]. */
    @MerfolkInternal
    public fun theme(): Theme {
        val base = Theme.NEO_LITE
        val sources = SourceFilter.of(sourceStyles, minFontSize)
        if (fontSize == base.metrics.fontSize && sources.isAll) return base
        val metrics = if (fontSize == base.metrics.fontSize) base.metrics else ThemeMetrics(fontSize = fontSize)
        return Theme(metrics, base.geometry, base.light, base.dark, sources)
    }

    /**
     * The tokens in [colors] that no family draws with or derives from ([ThemeTokens.isRead]), in name
     * order: for the views' warning in debuggable apps. A couple of derivations per token.
     */
    @MerfolkInternal
    public fun unreadTokens(): List<MermaidToken> {
        val out = ArrayList<MermaidToken>()
        for (token in colors.keys.sortedBy { it.name }) {
            if (!ThemeTokens.isRead(token.name)) out.add(token)
        }
        return out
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
