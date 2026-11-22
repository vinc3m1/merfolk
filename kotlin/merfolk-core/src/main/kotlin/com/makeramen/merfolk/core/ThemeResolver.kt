package com.makeramen.merfolk.core

// The theme colour resolver (theming doc, sections 4 and 5): internal tier. Port changes line by line
// to ThemeResolver.swift.

/**
 * One colour override: a Mermaid `themeVariables` name (or merfolk's `shadowColor`; arrays as
 * `borderColorArray[3]`, the `xyChart` object as `xyChart.titleColor`) and a CSS colour as khroma
 * reads it: `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb()`, `rgba()`, `hsl()`, `hsla()` or a colour name.
 * [range] is where a source override was written; host overrides have none.
 */
@MerfolkInternal
public class ThemeOverride(
    public val name: String,
    public val value: String,
    public val range: SourceRange = NO_RANGE,
) {
    private companion object {
        val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)
    }
}

/** Every resolved theme colour for one scheme, in derivation order, and the overrides' problems. */
@MerfolkInternal
public class ResolvedColors(public val entries: List<PaletteEntry>, public val diagnostics: List<Diagnostic>) {
    /** The colour of [name], or null if the theme has none. */
    public fun color(name: String): Rgba? {
        for (entry in entries) {
            if (entry.name == name) return entry.color
        }
        return null
    }

    /** The tokens of [base], in its order, with this table's colours (a token it lacks keeps [base]'s). */
    public fun palette(base: Palette): Palette {
        val out = ArrayList<PaletteEntry>(base.entries.size)
        for (entry in base.entries) out.add(PaletteEntry(entry.name, color(entry.name) ?: entry.color))
        return Palette(out)
    }
}

/**
 * Resolves theme colours as Mermaid 12.2.0 does for `redux-color` (light) and `redux-dark-color`
 * (dark), with merfolk's precedence: merfolk's default, then the host's overrides, then the source's
 * (`themeVariables` from frontmatter or `%%{init}%%`; a host that drops them passes none). The
 * overrides are copied into the theme's seeds, every derived colour is computed, and the overrides
 * are applied again, so a derived colour can be overridden too. With no overrides the flowchart
 * tokens are exactly [Theme.NEO_LITE]'s palettes.
 *
 * The source hook: when the parser reads `themeVariables`, it passes them here as [ThemeOverride]s
 * with their ranges; names in [NON_COLOR_NAMES] (sizes, fonts, `darkMode`) are its own to handle.
 */
@MerfolkInternal
public object ThemeResolver {
    /** merfolk's own token: the hard shadow under nodes (theming doc, section 2). */
    private val SHADOW_LIGHT = Rgba(0x00, 0x00, 0x00, 0x0f) // black, Mermaid's flood-opacity 0.06
    private val SHADOW_DARK = Rgba(0x00, 0x00, 0x00, 0x3d) // merfolk: black at 24%

    /**
     * Mermaid `themeVariables` of the redux themes whose values are not colours. The resolver skips
     * them without a diagnostic.
     */
    public val NON_COLOR_NAMES: List<String> = listOf(
        "darkMode", "fontFamily", "fontSize", "fontWeight", "THEME_COLOR_LIMIT", "radius", "strokeWidth",
        "useGradient", "dropShadow", "nodeShadow", "noteFontWeight", "archEdgeWidth", "archGroupBorderWidth",
        "pieTitleTextSize", "pieSectionTextSize", "pieLegendTextSize", "pieStrokeWidth", "pieOuterStrokeWidth",
        "pieOpacity", "requirementBorderSize", "tagLabelFontSize", "commitLabelFontSize", "xyChart.plotColorPalette",
    )

    /** Resolves every theme colour for the light (or [dark]) scheme. */
    public fun resolve(dark: Boolean, host: List<ThemeOverride>, source: List<ThemeOverride> = emptyList()): ResolvedColors {
        val diagnostics = ArrayList<Diagnostic>()
        val overrides = ArrayList<Pair<String, ThemeColor>>()
        read(host, overrides, diagnostics)
        read(source, overrides, diagnostics)
        val v = ThemeDerivation.calculate(dark, overrides)
        val entries = ArrayList<PaletteEntry>()
        var hasShadow = false
        for (name in v.names()) {
            val color = v[name] ?: continue
            if (name == Tokens.SHADOW_COLOR) hasShadow = true
            entries.add(PaletteEntry(name, color.toRgba()))
        }
        if (!hasShadow) entries.add(PaletteEntry(Tokens.SHADOW_COLOR, if (dark) SHADOW_DARK else SHADOW_LIGHT))
        return ResolvedColors(entries, diagnostics)
    }

    private fun read(list: List<ThemeOverride>, out: MutableList<Pair<String, ThemeColor>>, diagnostics: MutableList<Diagnostic>) {
        for (o in list) {
            if (o.name in NON_COLOR_NAMES) continue
            val color = ThemeColor.parse(o.value)
            if (color == null) {
                diagnostics.add(
                    Diagnostic(
                        DiagnosticCode.INVALID_THEME_COLOR,
                        Severity.WARNING,
                        "The value of theme colour ${o.name} is not a colour; it is ignored",
                        o.range,
                    ),
                )
                continue
            }
            out.add(Pair(o.name, color))
        }
    }
}
