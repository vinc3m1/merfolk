// How a Mermaid view looks: stable tier. Platform-neutral, so every view (and a later one on another
// platform) takes the same value; the platform parts (the trait collection, UIColor) are in the UI
// modules. Port changes line by line to MermaidStyle.kt.

/// What a diagram's source may change about how it looks (docs/design/2026-11-30-host-styling.md,
/// section 1): its `themeVariables` (frontmatter, `%%{init}%%`), its element styles (`classDef`,
/// `class`, `:::`, `style`, `linkStyle`) and the colours a family's own statements set (C4's
/// `UpdateElementStyle`, a quadrant point's, a sequence `rect`'s). Each value trusts the source less
/// than the one before. Layout settings (direction, spacing, `curve`, a Gantt chart's `dateFormat`)
/// always apply: they say what the diagram is. A layout input: a change lays the diagram out again.
///
/// An open value, not an enum: a `switch` over it keeps a `default` branch. Hosts use the constants;
/// equal by `id`.
public struct MermaidSourceStyles: Hashable, Sendable, CustomStringConvertible {
    /// The choice's name: `all`, `themeFromHost`, `colorsFromHost` or `none`.
    public let id: String
    let level: Int

    private init(_ id: String, _ level: Int) {
        self.id = id
        self.level = level
    }

    public static func == (a: MermaidSourceStyles, b: MermaidSourceStyles) -> Bool { a.id == b.id }

    public func hash(into hasher: inout Hasher) { hasher.combine(id) }

    public var description: String { id }

    /// Everything the source sets applies over the host's colours, as in Mermaid. The default.
    public static let all = MermaidSourceStyles("all", 0)

    /// The host's theme: the source's `themeVariables` colours are dropped. Its element styles still
    /// apply, colours included, so a model's highlight (`style err fill:#fdd`) keeps its meaning; pair
    /// it with `MermaidContrast.high` to keep their text readable.
    public static let themeFromHost = MermaidSourceStyles("themeFromHost", 1)

    /// Every colour from the host: also element styles' `fill`, `stroke` and `color`, and the colours
    /// of C4 styles, quadrant points, sequence `box` and `rect`, and Sankey `nodeColors`. Sizes,
    /// weights, italics and dashes still apply.
    public static let colorsFromHost = MermaidSourceStyles("colorsFromHost", 2)

    /// Nothing from the source's styling: the diagram is drawn as if it had none.
    public static let none = MermaidSourceStyles("none", 3)
}

/// Which palette a view draws with.
public enum MermaidColorScheme: Hashable, Sendable {
    /// Follows the system's appearance (the view's trait collection on iOS).
    case automatic
    case light
    case dark
}

/// Whether a view draws with increased contrast (docs/design/2026-11-30-host-styling.md, section 3):
/// the high-contrast variants of the host's colours (``MermaidColor/lightHighContrast``), then the
/// contrast floor, which paints text at least 4.5:1 against what is behind it and outlines, edges and
/// dividers at least 3:1 against the background, moving a colour that falls short toward black or
/// white. A repaint.
public enum MermaidContrast: Hashable, Sendable {
    /// `.high` while the system asks for more contrast (Increase Contrast), else `.standard`.
    case automatic
    /// The colours as resolved.
    case standard
    /// Always increased contrast: for diagrams from a source the host does not trust.
    case high
}

/// The label font: a name on every platform. On iOS a named font is the app's or the system's font of
/// that PostScript or family name (MerfolkUIKit's `MermaidFont(_:)` takes a `UIFont`); on Android, the
/// typeface registered for the name.
public enum MermaidFont: Hashable, Sendable {
    /// The system font (SF Pro; Roboto on Android).
    case system
    /// A font by PostScript or family name. Equal names are assumed to measure the same.
    case named(String)

    /// Identifies the font in the measurer fingerprint and so in the scene cache key. A name's key
    /// carries its length (in UTF-16 code units, as on Android), so no name can read as another font's
    /// key or as more of the fingerprint (a name with `;` in it).
    public var key: String {
        switch self {
        case .system: "system"
        case .named(let name): "named:\(name.utf16.count):\(name)"
        }
    }
}

/// A theme colour token: any Mermaid `themeVariables` colour name, or merfolk's `shadowColor`.
/// Palette slots are `borderColorArray[i]` (`borderColor(slot:)`) and `bkgColorArray[i]`
/// (`clusterFill(slot:)`). The constants are the ones people set most, and the README's "Theming"
/// table says what each family draws with. A name no family reads is logged in a debug build.
///
/// In Mermaid's default theme (merfolk's), `.primaryColor` does not recolour flowchart nodes: the
/// theme sets `.mainBkg` and `.nodeBorder` itself. Set those for nodes.
public struct MermaidToken: Hashable, Sendable, RawRepresentable {
    public let rawValue: String

    public init(rawValue: String) {
        self.rawValue = rawValue
    }

    public init(_ name: String) {
        self.rawValue = name
    }

    /// Behind the diagram (drawn when `drawBackground`); seeds `lineColor`.
    public static let background = MermaidToken("background")
    /// Mermaid's main seed: secondary and tertiary colours derive from it, and through them pie slices,
    /// mindmap and timeline sections. Not flowchart nodes: set `.mainBkg` for those.
    public static let primaryColor = MermaidToken("primaryColor")
    public static let primaryTextColor = MermaidToken("primaryTextColor")
    public static let primaryBorderColor = MermaidToken("primaryBorderColor")
    public static let secondaryColor = MermaidToken("secondaryColor")
    public static let tertiaryColor = MermaidToken("tertiaryColor")
    /// Text outside shapes in most families (a git graph's, a Gantt chart's axis, a pie's legend seed).
    public static let textColor = MermaidToken("textColor")
    /// Edges and arrowheads.
    public static let lineColor = MermaidToken("lineColor")
    /// Node fill.
    public static let mainBkg = MermaidToken("mainBkg")
    /// Node outline.
    public static let nodeBorder = MermaidToken("nodeBorder")
    /// Node and edge label text.
    public static let nodeTextColor = MermaidToken("nodeTextColor")
    /// Subgraph fill in the dark scheme, which has no fill palette. In light, subgraphs are filled
    /// from the palette slots (``clusterFill(slot:)``), which outrank it in Mermaid too.
    public static let clusterBkg = MermaidToken("clusterBkg")
    /// Mermaid's plain subgraph outline. Not drawn: the palette slots (``borderColor(slot:)``)
    /// outrank it, as in Mermaid.
    public static let clusterBorder = MermaidToken("clusterBorder")
    /// Subgraph titles.
    public static let titleColor = MermaidToken("titleColor")
    /// The box behind an edge label.
    public static let edgeLabelBackground = MermaidToken("edgeLabelBackground")
    /// merfolk's hard shadow under nodes; clear turns it off.
    public static let shadowColor = MermaidToken("shadowColor")

    // Pie charts.

    /// A pie's slice outlines.
    public static let pieStrokeColor = MermaidToken("pieStrokeColor")
    /// The circle around a pie.
    public static let pieOuterStrokeColor = MermaidToken("pieOuterStrokeColor")
    public static let pieTitleTextColor = MermaidToken("pieTitleTextColor")
    /// The percentages on the slices.
    public static let pieSectionTextColor = MermaidToken("pieSectionTextColor")
    public static let pieLegendTextColor = MermaidToken("pieLegendTextColor")

    // Sequence diagrams.

    /// A participant's fill in the dark scheme (in light, participants take the palette's
    /// ``clusterFill(slot:)`` slots).
    public static let actorBkg = MermaidToken("actorBkg")
    public static let actorBorder = MermaidToken("actorBorder")
    public static let actorTextColor = MermaidToken("actorTextColor")
    /// A participant's lifeline.
    public static let actorLineColor = MermaidToken("actorLineColor")
    /// Message arrows.
    public static let signalColor = MermaidToken("signalColor")
    public static let signalTextColor = MermaidToken("signalTextColor")
    public static let noteBkgColor = MermaidToken("noteBkgColor")
    public static let noteBorderColor = MermaidToken("noteBorderColor")
    public static let noteTextColor = MermaidToken("noteTextColor")
    /// The tab of a `loop`, `alt` or `opt` block.
    public static let labelBoxBkgColor = MermaidToken("labelBoxBkgColor")
    /// A `loop`, `alt` or `opt` block's condition text.
    public static let loopTextColor = MermaidToken("loopTextColor")
    /// The numbers of `autonumber`.
    public static let sequenceNumberColor = MermaidToken("sequenceNumberColor")

    // Gantt charts.

    public static let taskBkgColor = MermaidToken("taskBkgColor")
    public static let taskBorderColor = MermaidToken("taskBorderColor")
    /// A task's name inside its bar.
    public static let taskTextColor = MermaidToken("taskTextColor")
    public static let activeTaskBkgColor = MermaidToken("activeTaskBkgColor")
    public static let doneTaskBkgColor = MermaidToken("doneTaskBkgColor")
    public static let critBkgColor = MermaidToken("critBkgColor")
    public static let critBorderColor = MermaidToken("critBorderColor")
    /// The band behind a section's rows (drawn at 20%).
    public static let sectionBkgColor = MermaidToken("sectionBkgColor")
    public static let todayLineColor = MermaidToken("todayLineColor")

    /// Palette slot `slot` (0–11): the border colours of clusters and other containers.
    public static func borderColor(slot: Int) -> MermaidToken { MermaidToken("borderColorArray[\(slot)]") }
    /// Palette slot `slot` (0–11): the fill of the subgraphs in that slot, in light. Subgraph k (in
    /// declaration order, outer before inner) takes slot k mod 12.
    public static func clusterFill(slot: Int) -> MermaidToken { MermaidToken("bkgColorArray[\(slot)]") }
    /// Pie slice `n` (1–12, as Mermaid numbers them: `pie1` is the first slice's).
    public static func pie(_ n: Int) -> MermaidToken { MermaidToken("pie\(n)") }
    /// Git graph branch `slot` (0–11, in the order branches are made): the same token as
    /// ``borderColor(slot:)``, since Mermaid's default theme colours branches from the palette.
    /// Mermaid's classic `git0` to `git7` are not read.
    public static func gitBranch(_ slot: Int) -> MermaidToken { borderColor(slot: slot) }
}

/// A colour for each scheme, stored as 8-bit sRGB `0xAARRGGBB`, with a high-contrast variant of each
/// (`MermaidContrast.high`) that is the same colour unless given. MerfolkUIKit adds initialisers from a
/// `UIColor` (which resolve all four), and MerfolkSwiftUI from a SwiftUI `Color`.
public struct MermaidColor: Hashable, Sendable {
    public let light: UInt32
    public let dark: UInt32
    public let lightHighContrast: UInt32
    public let darkHighContrast: UInt32

    /// One `0xAARRGGBB` colour per scheme, and per scheme with high contrast (each the scheme's own unless given).
    public init(lightARGB: UInt32, darkARGB: UInt32, lightHighContrastARGB: UInt32? = nil, darkHighContrastARGB: UInt32? = nil) {
        self.light = lightARGB
        self.dark = darkARGB
        self.lightHighContrast = lightHighContrastARGB ?? lightARGB
        self.darkHighContrast = darkHighContrastARGB ?? darkARGB
    }

    /// The same `0xAARRGGBB` colour in light and dark.
    public init(argb: UInt32) {
        self.init(lightARGB: argb, darkARGB: argb)
    }

    /// The colour for the dark or light scheme, with high contrast or not.
    package func of(dark: Bool, high: Bool) -> UInt32 { dark ? (high ? darkHighContrast : self.dark) : (high ? lightHighContrast : light) }

    /// True when a high-contrast variant differs from its scheme's colour.
    var hasHighContrast: Bool { lightHighContrast != light || darkHighContrast != dark }
}

/// How a Mermaid view looks (docs/design/2026-11-30-host-styling.md).
///
/// `font`, `fontSize`, `sourceStyles` and `minFontSize` change the layout. `colorScheme`, `colors`,
/// `drawBackground` and `contrast` are a repaint.
public struct MermaidStyle: Hashable, Sendable {
    public var colorScheme: MermaidColorScheme
    public var font: MermaidFont
    /// Base label size in design points, before Dynamic Type scaling.
    public var fontSize: Double
    /// Fill the view with the theme's `background` token behind the diagram. The contrast floor
    /// measures against `background` whether or not it is drawn, so a host that turns it off sets
    /// `background` to the colour behind the view.
    public var drawBackground: Bool
    /// The host's theme colours (precedence level 2, under the source's `themeVariables`). They seed
    /// Mermaid's derivation as `themeVariables` do, so `.primaryColor` changes the colours derived from
    /// it, and any token can be set directly.
    public var colors: [MermaidToken: MermaidColor]
    /// What the source's own styling may change: everything (the default, as in Mermaid), or less, down
    /// to nothing, for a source the host does not trust.
    public var sourceStyles: MermaidSourceStyles
    /// Increased contrast: `.automatic` (the default) follows the system's setting.
    public var contrast: MermaidContrast
    /// The smallest text size a source may set (an element style's `font-size`, a `themeVariables` size
    /// such as `pieSectionTextSize`); 0, the default, for none. A host that draws untrusted text sets it
    /// to `MermaidZoom.defaultMinTextSize`.
    public var minFontSize: Double

    public init(
        colorScheme: MermaidColorScheme = .automatic,
        font: MermaidFont = .system,
        fontSize: Double = 14.0,
        drawBackground: Bool = true,
        colors: [MermaidToken: MermaidColor] = [:],
        sourceStyles: MermaidSourceStyles = .all,
        contrast: MermaidContrast = .automatic,
        minFontSize: Double = 0
    ) {
        self.colorScheme = colorScheme
        self.font = font
        self.fontSize = fontSize
        self.drawBackground = drawBackground
        self.colors = colors
        self.sourceStyles = sourceStyles
        self.contrast = contrast
        self.minFontSize = minFontSize
    }

    /// True when a change from `other` to this style needs a new measurement and layout.
    package func changesLayout(from other: MermaidStyle) -> Bool {
        font != other.font || fontSize != other.fontSize || sourceStyles != other.sourceStyles || minFontSize != other.minFontSize
    }

    /// Whether to draw with increased contrast when the system's setting is `systemHigh`. For the views.
    package func isHighContrast(_ systemHigh: Bool) -> Bool {
        switch contrast {
        case .automatic: systemHigh
        case .standard: false
        case .high: true
        }
    }

    /// True when some colour has a high-contrast variant of its own.
    private var hasHighContrast: Bool { colors.values.contains { $0.hasHighContrast } }

    /// The colours to draw with: neo-lite's, with `colors` resolved for the light or dark scheme, with
    /// high contrast or not. Resolves on every call; `SceneRenderer` keeps the last result.
    package func palette(dark: Bool, high: Bool = false) -> Palette {
        let base = dark ? Theme.neoLite.dark : Theme.neoLite.light
        if colors.isEmpty { return base }
        return ThemeResolver.resolve(dark, hostOverrides(dark, high && hasHighContrast)).palette(base)
    }

    /// The colours to draw `scene` with: neo-lite's, then `colors`, then the scene's source
    /// `themeVariables` (those `sourceStyles` kept when the scene was built), with high contrast or
    /// not. Resolves on every call; `SceneRenderer` keeps the last result.
    package func palette(dark: Bool, high: Bool = false, scene: Scene) -> Palette {
        // With no host colours the scene's own palettes already hold the source's.
        if colors.isEmpty { return dark ? scene.dark : scene.light }
        // The scene's palettes name the tokens its family draws with (a sequence diagram has more
        // than neo-lite's); the host's colours, then the source's, resolve onto them, and the colours
        // the family derives from those are derived again.
        let base = dark ? scene.dark : scene.light
        return ThemeResolver.resolve(dark, hostOverrides(dark, high && hasHighContrast), scene.sourceTheme).scenePalette(base, dark: dark)
    }

    private func hostOverrides(_ dark: Bool, _ high: Bool) -> [ThemeOverride] {
        // parity: the keys are distinct, so the order is total and stability cannot matter
        let sorted = colors.sorted { $0.key.rawValue.utf16.lexicographicallyPrecedes($1.key.rawValue.utf16) }
        return sorted.map { entry -> ThemeOverride in
            let argb = entry.value.of(dark: dark, high: high)
            // parity: UInt32 channels to Int, no Double involved
            let rgba = Rgba(Int((argb >> 16) & 0xff), Int((argb >> 8) & 0xff), Int(argb & 0xff), Int((argb >> 24) & 0xff))
            return ThemeOverride(entry.key.rawValue, rgba.hex())
        }
    }

    /// The core theme for this style: neo-lite with this style's metric tokens and its `sourceStyles`
    /// and `minFontSize`.
    package func theme() -> Theme {
        let base = Theme.neoLite
        let sources = SourceFilter.of(sourceStyles, minFontSize)
        if fontSize == base.metrics.fontSize && sources.isAll { return base }
        let metrics = fontSize == base.metrics.fontSize ? base.metrics : ThemeMetrics(fontSize: fontSize)
        return Theme(metrics: metrics, geometry: base.geometry, light: base.light, dark: base.dark, sources: sources)
    }

    /// The tokens in `colors` that no family draws with or derives from (``ThemeTokens/isRead(_:)``),
    /// in name order: for the views' warning in debug builds. A couple of derivations per token.
    package func unreadTokens() -> [MermaidToken] {
        // parity: the keys are distinct, so the order is total and stability cannot matter
        let sorted = colors.keys.sorted { $0.rawValue.utf16.lexicographicallyPrecedes($1.rawValue.utf16) }
        return sorted.filter { !ThemeTokens.isRead($0.rawValue) }
    }

    /// The default: follows the system appearance.
    public static let automatic = MermaidStyle()
    /// Always the light palette.
    public static let light = MermaidStyle(colorScheme: .light)
    /// Always the dark palette.
    public static let dark = MermaidStyle(colorScheme: .dark)
}
