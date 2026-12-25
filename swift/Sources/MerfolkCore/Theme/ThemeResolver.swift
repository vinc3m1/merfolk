// The theme colour resolver (theming doc, sections 4 and 5): internal tier (`package` access, Kotlin's
// @MerfolkInternal). Port changes line by line to ThemeResolver.kt.

/// One colour override: a Mermaid `themeVariables` name (or merfolk's `shadowColor`; arrays as
/// `borderColorArray[3]`, the `xyChart` object as `xyChart.titleColor`) and a CSS colour in the
/// syntax khroma reads: `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb()`, `rgba()`, `hsl()`, `hsla()` or a
/// colour name (CSS's names, `cyan`, `steelblue` and `tomato` included). `range` is where a source
/// override was written; host overrides have none.
package struct ThemeOverride: Hashable, Sendable {
    package let name: String
    package let value: String
    package let range: SourceRange

    package init(_ name: String, _ value: String, range: SourceRange = ThemeOverride.noRange) {
        self.name = name
        self.value = value
        self.range = range
    }

    package static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
}

/// Every resolved theme colour for one scheme, in derivation order, and the overrides' problems.
package struct ResolvedColors: Hashable, Sendable {
    package let entries: [PaletteEntry]
    package let diagnostics: [Diagnostic]

    // `color`'s index: each name's first entry, as the scan it replaces found (performance note,
    // docs/research/2026-11-22-performance.md). Names by UTF-16 code units, as Kotlin compares them.
    // Lookup only, never iterated; derived from `entries`, so equality and hashing leave it out.
    // Swift: built here, where Kotlin builds it on first lookup (a struct has no lazy stored value; the
    // derivation that comes before it costs far more).
    private let index: [ThemeName: Rgba]

    package init(_ entries: [PaletteEntry], _ diagnostics: [Diagnostic]) {
        self.entries = entries
        self.diagnostics = diagnostics
        var index: [ThemeName: Rgba] = [:]
        index.reserveCapacity(entries.count)
        for entry in entries where index[ThemeName(entry.name)] == nil { index[ThemeName(entry.name)] = entry.color }
        self.index = index
    }

    package static func == (a: ResolvedColors, b: ResolvedColors) -> Bool {
        a.entries == b.entries && a.diagnostics == b.diagnostics
    }

    package func hash(into hasher: inout Hasher) {
        hasher.combine(entries)
        hasher.combine(diagnostics)
    }

    /// The colour of `name`, or nil if the theme has none.
    package func color(_ name: String) -> Rgba? { index[ThemeName(name)] }

    /// The tokens of `base`, in its order, with this table's colours (a token it lacks keeps `base`'s).
    /// The scene's cluster tokens are the palette slots `borderColorArray[k]` and `bkgColorArray[k]`
    /// (conformance README, "Cluster colours"). `redux-dark-color` has no `bkgColorArray`, so there a
    /// cluster fill is `clusterBkg`, and a fill slot this table lacks takes its `clusterBkg`: an
    /// override of `clusterBkg` then colours dark clusters as it does in Mermaid.
    package func palette(_ base: Palette) -> Palette {
        let clusterBkg = color("clusterBkg")
        var out: [PaletteEntry] = []
        out.reserveCapacity(base.entries.count)
        for entry in base.entries {
            var c = color(entry.name)
            if c == nil, let fill = clusterBkg, entry.name.utf16.starts(with: Self.clusterFillPrefix.utf16) { c = fill }
            out.append(PaletteEntry(entry.name, c ?? entry.color))
        }
        return Palette(out)
    }

    /// `palette` for a scene's own palette (`Scene.light` or `Scene.dark`, as `dark` says), and the
    /// colours a family derives from others in it derived again from this table: a sequence diagram's
    /// participant and activation fills and its `rect` fill, a pie chart's slice fills and outline at
    /// its opacity, a Gantt chart's section bands and grid, a timeline's fills, a git graph's branch
    /// label fills, a quadrant chart's point fill and outline, a radar chart's curve and ring fills, a
    /// Sankey diagram's link colours, a packet diagram's colours, a C4 diagram's boundary, relationship
    /// and title colours. So host colours reach them, and a view that drops the source's `themeVariables`
    /// drops them there too. A palette without them is `palette`'s.
    package func scenePalette(_ base: Palette, dark: Bool) -> Palette {
        let p = palette(base)
        var derived: [PaletteEntry] = []
        for f in Families.all { derived += f.derivedColors(self, base, dark: dark) }
        var out: [PaletteEntry] = []
        out.reserveCapacity(p.entries.count)
        for entry in p.entries {
            var c = entry.color
            for d in derived where d.name.utf16.elementsEqual(entry.name.utf16) {
                c = d.color
                break
            }
            out.append(PaletteEntry(entry.name, c))
        }
        return Palette(out)
    }

    private static let clusterFillPrefix = "bkgColorArray["
}

/// Resolves theme colours as Mermaid 12.2.0 does for `redux-color` (light) and `redux-dark-color`
/// (dark), with merfolk's precedence: merfolk's default, then the host's overrides, then the source's
/// (`themeVariables` from frontmatter or `%%{init}%%`; a host that drops them passes none). The
/// overrides are copied into the theme's seeds, every derived colour is computed, and the overrides
/// are applied again, so a derived colour can be overridden too. With no overrides the flowchart
/// tokens are exactly `Theme.neoLite`'s palettes.
///
/// Mermaid reads colours with khroma where it derives from them, and leaves the rest to the
/// browser's CSS. So a CSS colour khroma cannot read (`tomato`) is kept where only CSS reads it
/// (`nodeBorder`), and ignored with a warning where Mermaid would throw: when the derivation reads it
/// (`primaryColor`), or the flowchart's styles do (`khromaReads`).
///
/// An empty value (what Mermaid's sanitizeDirective leaves of a source value with other characters
/// than letters, digits, spaces and `#%(),.;`) is false where the derivation falls back with `||`, so
/// the derived colour is used there, and makes Mermaid throw where khroma reads it. Nothing draws an
/// empty value, so its token keeps merfolk's default, with a warning.
///
/// The source hook: when the parser reads `themeVariables`, it passes them here as `ThemeOverride`s
/// with their ranges; names in `nonColorNames` (sizes, fonts, `darkMode`) are its own to handle.
package enum ThemeResolver {
    /// merfolk's own token: the hard shadow under nodes (theming doc, section 2).
    private static let shadowLight = Rgba(0x00, 0x00, 0x00, 0x0f) // black, Mermaid's flood-opacity 0.06
    private static let shadowDark = Rgba(0x00, 0x00, 0x00, 0x3d) // merfolk: black at 24%

    /// Mermaid `themeVariables` of the redux themes whose values are not colours. The resolver skips
    /// them without a diagnostic.
    package static let nonColorNames: [String] = [
        "darkMode", "fontFamily", "fontSize", "fontWeight", "THEME_COLOR_LIMIT", "radius", "strokeWidth",
        "useGradient", "dropShadow", "nodeShadow", "noteFontWeight", "archEdgeWidth", "archGroupBorderWidth",
        "pieTitleTextSize", "pieSectionTextSize", "pieLegendTextSize", "pieStrokeWidth", "pieOuterStrokeWidth",
        "pieOpacity", "requirementBorderSize", "tagLabelFontSize", "commitLabelFontSize", "xyChart.plotColorPalette",
        "radar.axisStrokeWidth", "radar.axisLabelFontSize", "radar.curveOpacity", "radar.curveStrokeWidth", "radar.graticuleOpacity",
        "radar.graticuleStrokeWidth", "radar.legendBoxSize", "radar.legendFontSize",
        "packet.byteFontSize", "packet.labelFontSize", "packet.titleFontSize", "packet.blockStrokeWidth",
        "treemap.labelFontSize", "treemap.titleFontSize", "treemap.valueFontSize",
    ]

    /// `nonColorNames` for lookup: a list of thousands of variables is not compared with each.
    private static let nonColorSet: Set<ThemeName> = Set(nonColorNames.map(ThemeName.init)) // lookup only, never iterated

    /// Variables the flowchart's styles read with khroma (Mermaid's `flowchart/styles.ts` fades
    /// `edgeLabelBackground` with `khroma.channel`), so the render throws on a colour khroma cannot read.
    private static let khromaReads: [String] = ["edgeLabelBackground"]

    /// Resolves every theme colour for the light (or `dark`) scheme.
    package static func resolve(_ dark: Bool, _ host: [ThemeOverride], _ source: [ThemeOverride] = []) -> ResolvedColors {
        // Without overrides the result depends on the scheme only, and every scene of every family but
        // the flowchart asks for it: derived once per scheme (performance note).
        if host.isEmpty && source.isEmpty { return dark ? unoverriddenDark : unoverriddenLight }
        return derive(dark, host, source, nil) ?? ResolvedColors([], []) // never nil without a charge
    }

    /// Overrides read, diagnostics written and colours put in the table between two checks of a charged `resolve`.
    private static let checkEvery = 256

    /// `resolve`, charged as it goes to `charge` (a scene's Control, or a parse's), so a source's list
    /// of thousands of theme variables is paid for wherever it is derived
    /// (docs/design/2026-12-01-render-limits.md): one unit per override before they are read (their
    /// reading and the first derivation, each in proportion to them), one per override kept before
    /// each derivation again after one dropped a colour khroma cannot read, and a check every
    /// `checkEvery` overrides read, diagnostics written and colours put in the table. Nil once `charge`
    /// says stop.
    package static func resolve(_ dark: Bool, _ host: [ThemeOverride], _ source: [ThemeOverride], charge: @escaping (Int) -> Bool) -> ResolvedColors? {
        if host.isEmpty && source.isEmpty { return dark ? unoverriddenDark : unoverriddenLight }
        return derive(dark, host, source, charge)
    }

    /// A scene's colours for `dark` with the source's `source` overrides, charged to `control` as
    /// `resolve(_:_:_:charge:)` says; once it stops, the colours without them (the render has stopped,
    /// and its scene is dropped).
    package static func forScene(_ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> ResolvedColors {
        resolve(dark, [], source) { control.charge($0) } ?? resolve(dark, [])
    }

    /// `resolve` with no overrides, derived once per scheme on first use (a static let is lazy and
    /// thread-safe, as Kotlin's object initialisation is).
    private static let unoverriddenLight = derive(false, [], [], nil) ?? ResolvedColors([], []) // never nil without a charge
    private static let unoverriddenDark = derive(true, [], [], nil) ?? ResolvedColors([], []) // never nil without a charge

    /// The colours for `dark` with `host`'s and then `source`'s overrides, charged to `charge` when
    /// there is one (`resolve(_:_:_:charge:)`); nil once it says stop.
    private static func derive(_ dark: Bool, _ host: [ThemeOverride], _ source: [ThemeOverride], _ charge: ((Int) -> Bool)?) -> ResolvedColors? {
        if let charge, !charge(host.count + source.count) { return nil }
        var ticks = 0
        func tick() -> Bool {
            ticks += 1
            guard let charge, ticks % checkEvery == 0 else { return true }
            return charge(0)
        }
        var diagnostics: [Diagnostic] = []
        var accepted: [(ThemeOverride, ThemeColor)] = []
        if !read(host, &accepted, &diagnostics, tick) || !read(source, &accepted, &diagnostics, tick) { return nil }
        // Where Mermaid throws on a colour khroma cannot read, drop that override and derive again;
        // each pass drops one, so this ends. A pass after the first is charged its overrides before it.
        var v: ThemeVariables
        var pass = 0
        while true {
            if pass > 0, let charge, !charge(accepted.count) { return nil }
            pass += 1
            var overrides: [(String, ThemeColor)] = []
            overrides.reserveCapacity(accepted.count)
            for i in 0..<accepted.count { overrides.append((accepted[i].0.name, accepted[i].1.withOrigin(i))) }
            v = ThemeDerivation.calculate(dark, overrides)
            var failure = v.khromaFailure
            if failure < 0 {
                for name in khromaReads {
                    guard let color = v[name] else { continue }
                    if color.kind != ThemeColor.khroma {
                        failure = color.origin
                        break
                    }
                }
            }
            if failure < 0 || failure >= accepted.count { break }
            let o = accepted[failure].0
            diagnostics.append(
                Diagnostic(
                    code: .invalidThemeColor,
                    severity: .warning,
                    message: "Mermaid computes with theme colour \(o.name), and its colour library cannot read the value; it is ignored",
                    range: o.range
                )
            )
            accepted.remove(at: failure)
        }
        for (o, color) in accepted where color.kind == ThemeColor.empty {
            if !tick() { return nil }
            diagnostics.append(
                Diagnostic(
                    code: .invalidThemeColor,
                    severity: .warning,
                    message: "The value of theme colour \(o.name) is empty (Mermaid empties a value with characters other than " +
                        "letters, digits, spaces and #%(),.;), so merfolk draws its default",
                    range: o.range
                )
            )
        }
        var entries: [PaletteEntry] = []
        var hasShadow = false
        for name in v.names() {
            if !tick() { return nil }
            guard let color = v[name] else { continue }
            if color.kind == ThemeColor.empty { continue }
            if name.utf16.elementsEqual(Tokens.shadowColor.utf16) { hasShadow = true }
            entries.append(PaletteEntry(name, color.toRgba()))
        }
        if !hasShadow { entries.append(PaletteEntry(Tokens.shadowColor, dark ? shadowDark : shadowLight)) }
        return ResolvedColors(entries, diagnostics)
    }

    /// The indices of the `source` overrides whose value makes Mermaid 12.2.0's parse throw: its theme
    /// derivation (`redux-color`, which `mermaid.parse` runs) computes with the variable, and khroma cannot
    /// read the value (not a colour, or a CSS name khroma lacks). One probe derivation per such value
    /// of a name the derivation reads (`ThemeDerivation.lightNames`: no other name is ever read, so it
    /// cannot throw); values khroma reads never throw. Values only the render reads
    /// (`edgeLabelBackground`) do not count.
    package static func rejectedByMermaid(_ source: [ThemeOverride]) -> [Int] {
        var out: [Int] = []
        for i in 0..<source.count {
            let o = source[i]
            if nonColorSet.contains(ThemeName(o.name)) || !ThemeDerivation.lightNames.contains(ThemeName(o.name)) {
                continue
            }
            // A value khroma cannot read at all stands in as a CSS colour it cannot read either.
            let color = o.value.isEmpty ? ThemeColor.emptyColor() : ThemeColor.parseOverride(o.value)
            let probe = color ?? ThemeColor.cssOnlyColor(0, 0, 0)
            if probe.kind != ThemeColor.cssOnly && probe.kind != ThemeColor.empty { continue }
            let v = ThemeDerivation.calculate(false, [(o.name, probe.withOrigin(0))])
            if v.khromaFailure == 0 { out.append(i) }
        }
        return out
    }

    /// Reads `list`'s colours into `out`, a `tick` each; false once one says stop.
    private static func read(
        _ list: [ThemeOverride], _ out: inout [(ThemeOverride, ThemeColor)], _ diagnostics: inout [Diagnostic], _ tick: () -> Bool
    ) -> Bool {
        for o in list {
            if !tick() { return false }
            if nonColorSet.contains(ThemeName(o.name)) { continue }
            guard let color = o.value.isEmpty ? ThemeColor.emptyColor() : ThemeColor.parseOverride(o.value) else {
                diagnostics.append(
                    Diagnostic(
                        code: .invalidThemeColor,
                        severity: .warning,
                        message: "The value of theme colour \(o.name) is not a colour; it is ignored",
                        range: o.range
                    )
                )
                continue
            }
            out.append((o, color))
        }
        return true
    }
}
