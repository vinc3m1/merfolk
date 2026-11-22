// The theme colour resolver (theming doc, sections 4 and 5): internal tier (`package` access, Kotlin's
// @MerfolkInternal). Port changes line by line to ThemeResolver.kt.

/// One colour override: a Mermaid `themeVariables` name (or merfolk's `shadowColor`; arrays as
/// `borderColorArray[3]`, the `xyChart` object as `xyChart.titleColor`) and a CSS colour as khroma
/// reads it: `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb()`, `rgba()`, `hsl()`, `hsla()` or a colour name.
/// `range` is where a source override was written; host overrides have none.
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

    package init(_ entries: [PaletteEntry], _ diagnostics: [Diagnostic]) {
        self.entries = entries
        self.diagnostics = diagnostics
    }

    /// The colour of `name`, or nil if the theme has none.
    package func color(_ name: String) -> Rgba? {
        for entry in entries {
            if entry.name.utf16.elementsEqual(name.utf16) { return entry.color }
        }
        return nil
    }

    /// The tokens of `base`, in its order, with this table's colours (a token it lacks keeps `base`'s).
    package func palette(_ base: Palette) -> Palette {
        var out: [PaletteEntry] = []
        out.reserveCapacity(base.entries.count)
        for entry in base.entries { out.append(PaletteEntry(entry.name, color(entry.name) ?? entry.color)) }
        return Palette(out)
    }
}

/// Resolves theme colours as Mermaid 12.2.0 does for `redux-color` (light) and `redux-dark-color`
/// (dark), with merfolk's precedence: merfolk's default, then the host's overrides, then the source's
/// (`themeVariables` from frontmatter or `%%{init}%%`; a host that drops them passes none). The
/// overrides are copied into the theme's seeds, every derived colour is computed, and the overrides
/// are applied again, so a derived colour can be overridden too. With no overrides the flowchart
/// tokens are exactly `Theme.neoLite`'s palettes.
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
    ]

    /// Resolves every theme colour for the light (or `dark`) scheme.
    package static func resolve(_ dark: Bool, _ host: [ThemeOverride], _ source: [ThemeOverride] = []) -> ResolvedColors {
        var diagnostics: [Diagnostic] = []
        var overrides: [(String, ThemeColor)] = []
        read(host, &overrides, &diagnostics)
        read(source, &overrides, &diagnostics)
        let v = ThemeDerivation.calculate(dark, overrides)
        var entries: [PaletteEntry] = []
        var hasShadow = false
        for name in v.names() {
            guard let color = v[name] else { continue }
            if name.utf16.elementsEqual(Tokens.shadowColor.utf16) { hasShadow = true }
            entries.append(PaletteEntry(name, color.toRgba()))
        }
        if !hasShadow { entries.append(PaletteEntry(Tokens.shadowColor, dark ? shadowDark : shadowLight)) }
        return ResolvedColors(entries, diagnostics)
    }

    private static func read(_ list: [ThemeOverride], _ out: inout [(String, ThemeColor)], _ diagnostics: inout [Diagnostic]) {
        for o in list {
            if nonColorNames.contains(where: { $0.utf16.elementsEqual(o.name.utf16) }) { continue }
            guard let color = ThemeColor.parse(o.value) else {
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
            out.append((o.name, color))
        }
    }
}
