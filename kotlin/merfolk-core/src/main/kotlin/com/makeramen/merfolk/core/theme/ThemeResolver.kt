package com.makeramen.merfolk.core

// The theme colour resolver (theming doc, sections 4 and 5): internal tier. Port changes line by line
// to ThemeResolver.swift.

/**
 * One colour override: a Mermaid `themeVariables` name (or merfolk's `shadowColor`; arrays as
 * `borderColorArray[3]`, the `xyChart` object as `xyChart.titleColor`) and a CSS colour in the
 * syntax khroma reads: `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb()`, `rgba()`, `hsl()`, `hsla()` or a
 * colour name (CSS's names, `cyan`, `steelblue` and `tomato` included). [range] is where a source
 * override was written; host overrides have none.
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
    // [color]'s index: each name's first entry, as the scan it replaces found (performance note,
    // docs/research/2026-11-22-performance.md). Built on first lookup: the parser resolves only for
    // the diagnostics. Lookup only, never iterated.
    private val index by lazy(LazyThreadSafetyMode.PUBLICATION) {
        HashMap<String, Rgba>(entries.size * 2).also { map ->
            for (entry in entries) map.putIfAbsent(entry.name, entry.color)
        }
    }

    /** The colour of [name], or null if the theme has none. */
    public fun color(name: String): Rgba? = index[name]

    /**
     * The tokens of [base], in its order, with this table's colours (a token it lacks keeps [base]'s).
     * The scene's cluster tokens are the palette slots `borderColorArray[k]` and `bkgColorArray[k]`
     * (conformance README, "Cluster colours"). `redux-dark-color` has no `bkgColorArray`, so there a
     * cluster fill is `clusterBkg`, and a fill slot this table lacks takes its `clusterBkg`: an
     * override of `clusterBkg` then colours dark clusters as it does in Mermaid.
     */
    public fun palette(base: Palette): Palette {
        val clusterBkg = color("clusterBkg")
        val out = ArrayList<PaletteEntry>(base.entries.size)
        for (entry in base.entries) {
            var c = color(entry.name)
            if (c == null && clusterBkg != null && entry.name.startsWith(CLUSTER_FILL_PREFIX)) c = clusterBkg
            out.add(PaletteEntry(entry.name, c ?: entry.color))
        }
        return Palette(out)
    }

    /**
     * [palette] for a scene's own palette ([Scene.light] or [Scene.dark], as [dark] says), and the
     * colours a family derives from others in it derived again from this table: a sequence diagram's
     * participant and activation fills and its `rect` fill, a pie chart's slice fills and outline at
     * its opacity, a Gantt chart's section bands and grid, a timeline's fills, a git graph's branch
     * label fills, a quadrant chart's point fill and outline, a radar chart's curve and ring fills, a
     * Sankey diagram's link colours, a packet diagram's colours, a C4 diagram's boundary, relationship
     * and title colours. So host colours reach them, and a view
     * that drops the source's `themeVariables` drops them there too. A palette without them is
     * [palette]'s.
     */
    public fun scenePalette(base: Palette, dark: Boolean): Palette {
        val p = palette(base)
        val derived = ArrayList<PaletteEntry>()
        for (f in Families.ALL) derived.addAll(f.derivedColors(this, base, dark))
        val out = ArrayList<PaletteEntry>(p.entries.size)
        for (entry in p.entries) {
            var c = entry.color
            for (d in derived) {
                if (d.name == entry.name) {
                    c = d.color
                    break
                }
            }
            out.add(PaletteEntry(entry.name, c))
        }
        return Palette(out)
    }

    private companion object {
        const val CLUSTER_FILL_PREFIX = "bkgColorArray["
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
 * Mermaid reads colours with khroma where it derives from them, and leaves the rest to the
 * browser's CSS. So a CSS colour khroma cannot read (`tomato`) is kept where only CSS reads it
 * (`nodeBorder`), and ignored with a warning where Mermaid would throw: when the derivation reads it
 * (`primaryColor`), or the flowchart's styles do ([KHROMA_READS]).
 *
 * An empty value (what Mermaid's sanitizeDirective leaves of a source value with other characters
 * than letters, digits, spaces and `#%(),.;`) is false where the derivation falls back with `||`, so
 * the derived colour is used there, and makes Mermaid throw where khroma reads it. Nothing draws an
 * empty value, so its token keeps merfolk's default, with a warning.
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
        "radar.axisStrokeWidth", "radar.axisLabelFontSize", "radar.curveOpacity", "radar.curveStrokeWidth", "radar.graticuleOpacity",
        "radar.graticuleStrokeWidth", "radar.legendBoxSize", "radar.legendFontSize",
        "packet.byteFontSize", "packet.labelFontSize", "packet.titleFontSize", "packet.blockStrokeWidth",
        "treemap.labelFontSize", "treemap.titleFontSize", "treemap.valueFontSize",
    )

    /** [NON_COLOR_NAMES] for lookup: a list of thousands of variables is not compared with each. */
    private val NON_COLOR_SET: Set<String> = HashSet(NON_COLOR_NAMES) // lookup only, never iterated

    /**
     * Variables the flowchart's styles read with khroma (Mermaid's `flowchart/styles.ts` fades
     * `edgeLabelBackground` with `khroma.channel`), so the render throws on a colour khroma cannot read.
     */
    private val KHROMA_READS: List<String> = listOf("edgeLabelBackground")

    /** Resolves every theme colour for the light (or [dark]) scheme. */
    public fun resolve(dark: Boolean, host: List<ThemeOverride>, source: List<ThemeOverride> = emptyList()): ResolvedColors {
        // Without overrides the result depends on the scheme only, and every scene of every family but
        // the flowchart asks for it: derived once per scheme (performance note).
        if (host.isEmpty() && source.isEmpty()) return if (dark) Unoverridden.DARK else Unoverridden.LIGHT
        return derive(dark, host, source, null) ?: ResolvedColors(emptyList(), emptyList()) // never null without a charge
    }

    /** Overrides read, diagnostics written and colours put in the table between two checks of a charged [resolve]. */
    private const val CHECK_EVERY = 256

    /**
     * [resolve], charged as it goes to [charge] (a scene's Control, or a parse's), so a source's list
     * of thousands of theme variables is paid for wherever it is derived
     * (docs/design/2026-12-01-render-limits.md): one unit per override before they are read (their
     * reading and the first derivation, each in proportion to them), one per override kept before
     * each derivation again after one dropped a colour khroma cannot read, and a check every
     * [CHECK_EVERY] overrides read, diagnostics written and colours put in the table. Null once
     * [charge] says stop.
     */
    internal fun resolve(dark: Boolean, host: List<ThemeOverride>, source: List<ThemeOverride>, charge: (Long) -> Boolean): ResolvedColors? {
        if (host.isEmpty() && source.isEmpty()) return if (dark) Unoverridden.DARK else Unoverridden.LIGHT
        return derive(dark, host, source, charge)
    }

    /**
     * A scene's colours for [dark] with the source's [source] overrides, charged to [control] as the
     * charged [resolve] says; once it stops, the colours without them (the render has stopped, and its
     * scene is dropped).
     */
    internal fun forScene(dark: Boolean, source: List<ThemeOverride>, control: Control): ResolvedColors =
        resolve(dark, emptyList(), source, control::charge) ?: resolve(dark, emptyList())

    /** [resolve] with no overrides, derived once per scheme on first use. */
    private object Unoverridden {
        val LIGHT: ResolvedColors = derive(false, emptyList(), emptyList(), null) ?: ResolvedColors(emptyList(), emptyList()) // never null without a charge
        val DARK: ResolvedColors = derive(true, emptyList(), emptyList(), null) ?: ResolvedColors(emptyList(), emptyList()) // never null without a charge
    }

    /**
     * The colours for [dark] with [host]'s and then [source]'s overrides, charged to [charge] when there
     * is one (the charged [resolve]); null once it says stop.
     */
    private fun derive(dark: Boolean, host: List<ThemeOverride>, source: List<ThemeOverride>, charge: ((Long) -> Boolean)?): ResolvedColors? {
        if (charge != null && !charge(host.size.toLong() + source.size)) return null
        var ticks = 0
        fun tick(): Boolean {
            ticks++
            if (charge == null || ticks % CHECK_EVERY != 0) return true
            return charge(0)
        }
        val diagnostics = ArrayList<Diagnostic>()
        val accepted = ArrayList<Pair<ThemeOverride, ThemeColor>>()
        if (!read(host, accepted, diagnostics, ::tick) || !read(source, accepted, diagnostics, ::tick)) return null
        // Where Mermaid throws on a colour khroma cannot read, drop that override and derive again;
        // each pass drops one, so this ends. A pass after the first is charged its overrides before it.
        var v: ThemeVariables
        var pass = 0
        while (true) {
            if (pass > 0 && charge != null && !charge(accepted.size.toLong())) return null
            pass++
            val overrides = ArrayList<Pair<String, ThemeColor>>(accepted.size)
            for (i in accepted.indices) overrides.add(Pair(accepted[i].first.name, accepted[i].second.withOrigin(i)))
            v = ThemeDerivation.calculate(dark, overrides)
            var failure = v.khromaFailure
            if (failure < 0) {
                for (name in KHROMA_READS) {
                    val color = v[name] ?: continue
                    if (color.kind != ThemeColor.KHROMA) {
                        failure = color.origin
                        break
                    }
                }
            }
            if (failure < 0 || failure >= accepted.size) break
            val o = accepted[failure].first
            diagnostics.add(
                Diagnostic(
                    DiagnosticCode.INVALID_THEME_COLOR,
                    Severity.WARNING,
                    "Mermaid computes with theme colour ${o.name}, and its colour library cannot read the value; it is ignored",
                    o.range,
                ),
            )
            accepted.removeAt(failure)
        }
        for ((o, color) in accepted) {
            if (color.kind != ThemeColor.EMPTY) continue
            if (!tick()) return null
            diagnostics.add(
                Diagnostic(
                    DiagnosticCode.INVALID_THEME_COLOR,
                    Severity.WARNING,
                    "The value of theme colour ${o.name} is empty (Mermaid empties a value with characters other than " +
                        "letters, digits, spaces and #%(),.;), so merfolk draws its default",
                    o.range,
                ),
            )
        }
        val entries = ArrayList<PaletteEntry>()
        var hasShadow = false
        for (name in v.names()) {
            if (!tick()) return null
            val color = v[name] ?: continue
            if (color.kind == ThemeColor.EMPTY) continue
            if (name == Tokens.SHADOW_COLOR) hasShadow = true
            entries.add(PaletteEntry(name, color.toRgba()))
        }
        if (!hasShadow) entries.add(PaletteEntry(Tokens.SHADOW_COLOR, if (dark) SHADOW_DARK else SHADOW_LIGHT))
        return ResolvedColors(entries, diagnostics)
    }

    /**
     * The indices of the [source] overrides whose value makes Mermaid 12.2.0's parse throw: its theme
     * derivation (`redux-color`, which `mermaid.parse` runs) computes with the variable, and khroma cannot
     * read the value (not a colour, or a CSS name khroma lacks). One probe derivation per such value
     * of a name the derivation reads ([ThemeDerivation.LIGHT_NAMES]: no other name is ever read, so it
     * cannot throw); values khroma reads never throw. Values only the render reads
     * (`edgeLabelBackground`) do not count.
     */
    public fun rejectedByMermaid(source: List<ThemeOverride>): List<Int> {
        val out = ArrayList<Int>()
        for (i in source.indices) {
            val o = source[i]
            if (o.name in NON_COLOR_SET || o.name !in ThemeDerivation.LIGHT_NAMES) continue
            val color = if (o.value.isEmpty()) ThemeColor.empty() else ThemeColor.parseOverride(o.value)
            // A value khroma cannot read at all stands in as a CSS colour it cannot read either.
            val probe = color ?: ThemeColor.cssOnlyColor(0, 0, 0)
            if (probe.kind != ThemeColor.CSS_ONLY && probe.kind != ThemeColor.EMPTY) continue
            val v = ThemeDerivation.calculate(false, listOf(Pair(o.name, probe.withOrigin(0))))
            if (v.khromaFailure == 0) out.add(i)
        }
        return out
    }

    /** Reads [list]'s colours into [out], a [tick] each; false once one says stop. */
    private fun read(
        list: List<ThemeOverride>,
        out: MutableList<Pair<ThemeOverride, ThemeColor>>,
        diagnostics: MutableList<Diagnostic>,
        tick: () -> Boolean,
    ): Boolean {
        for (o in list) {
            if (!tick()) return false
            if (o.name in NON_COLOR_SET) continue
            val color = if (o.value.isEmpty()) ThemeColor.empty() else ThemeColor.parseOverride(o.value)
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
            out.add(Pair(o, color))
        }
        return true
    }
}
