// How a Mermaid view looks: stable tier. Mirrors merfolk-android's MermaidStyle.kt.
// iOS only. On macOS this module is empty, so `swift test` can build the whole package.
#if canImport(UIKit)
import UIKit
@_spi(Preview) import MerfolkCore

/// Which palette a view draws with.
public enum MermaidColorScheme: Hashable, Sendable {
    /// Follows the view's trait collection (`userInterfaceStyle`).
    case automatic
    case light
    case dark
}

/// The label font.
public enum MermaidFont: Hashable, Sendable {
    /// The system font (SF Pro).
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
/// (`clusterFill(slot:)`). The constants are the ones people set most.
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
    /// Mermaid's main seed: secondary and tertiary colours and borders derive from it.
    public static let primaryColor = MermaidToken("primaryColor")
    public static let primaryTextColor = MermaidToken("primaryTextColor")
    public static let primaryBorderColor = MermaidToken("primaryBorderColor")
    public static let secondaryColor = MermaidToken("secondaryColor")
    public static let tertiaryColor = MermaidToken("tertiaryColor")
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

    /// Palette slot `slot` (0–11): the border colours of clusters and other containers.
    public static func borderColor(slot: Int) -> MermaidToken { MermaidToken("borderColorArray[\(slot)]") }
    /// Palette slot `slot` (0–11): the fill of the subgraphs in that slot, in light. Subgraph k (in
    /// declaration order, outer before inner) takes slot k mod 12.
    public static func clusterFill(slot: Int) -> MermaidToken { MermaidToken("bkgColorArray[\(slot)]") }
}

/// A colour for each scheme, stored as 8-bit sRGB `0xAARRGGBB`.
public struct MermaidColor: Hashable, Sendable {
    public let light: UInt32
    public let dark: UInt32

    /// One `0xAARRGGBB` colour per scheme.
    public init(lightARGB: UInt32, darkARGB: UInt32) {
        self.light = lightARGB
        self.dark = darkARGB
    }

    /// The same `0xAARRGGBB` colour in light and dark.
    public init(argb: UInt32) {
        self.init(lightARGB: argb, darkARGB: argb)
    }

    /// A `UIColor` resolved for each scheme, so a dynamic colour gives its light and dark values.
    public init(_ color: UIColor) {
        self.init(light: color, dark: color)
    }

    public init(light: UIColor, dark: UIColor) {
        self.init(
            lightARGB: Self.argb(light.resolvedColor(with: UITraitCollection(userInterfaceStyle: .light))),
            darkARGB: Self.argb(dark.resolvedColor(with: UITraitCollection(userInterfaceStyle: .dark)))
        )
    }

    /// 8-bit sRGB, each channel clamped to 0–1 (extended-range colours lose what is outside sRGB).
    private static func argb(_ color: UIColor) -> UInt32 {
        guard let srgb = CGColorSpace(name: CGColorSpace.sRGB),
              let converted = color.cgColor.converted(to: srgb, intent: .defaultIntent, options: nil),
              let c = converted.components, c.count >= 4 else { return 0 }
        func byte(_ v: CGFloat) -> UInt32 { UInt32((min(max(v, 0), 1) * 255).rounded()) }
        return byte(c[3]) << 24 | byte(c[0]) << 16 | byte(c[1]) << 8 | byte(c[2])
    }
}

/// Whether a view uses the source's `themeVariables` (frontmatter or `%%{init}%%`) above the host's colours.
public enum MermaidSourceTheme: Hashable, Sendable {
    /// The source's colours win over the host's, as in Mermaid (theming doc, section 4).
    case honor
    /// The host's colours only: the source's `themeVariables` are dropped. Element styles still apply.
    case ignore
}

/// How a Mermaid view looks (theming doc, section 8; v1 subset).
///
/// Only `font` and `fontSize` change the layout. `colorScheme`, `colors` and `drawBackground` are a
/// repaint.
public struct MermaidStyle: Hashable, Sendable {
    public var colorScheme: MermaidColorScheme
    public var font: MermaidFont
    /// Base label size in design points, before Dynamic Type scaling.
    public var fontSize: Double
    /// Fill the view with the theme's `background` token behind the diagram.
    public var drawBackground: Bool
    /// The host's theme colours (precedence level 2, under the source's `themeVariables`). They seed
    /// Mermaid's derivation as `themeVariables` do, so `.primaryColor` changes the colours derived from
    /// it, and any token can be set directly.
    public var colors: [MermaidToken: MermaidColor]
    /// Whether the source's `themeVariables` apply above `colors` (the default) or are dropped.
    /// `classDef`, `style` and `linkStyle` colours always apply.
    public var sourceTheme: MermaidSourceTheme

    public init(
        colorScheme: MermaidColorScheme = .automatic,
        font: MermaidFont = .system,
        fontSize: Double = 14.0,
        drawBackground: Bool = true,
        colors: [MermaidToken: MermaidColor] = [:],
        sourceTheme: MermaidSourceTheme = .honor
    ) {
        self.colorScheme = colorScheme
        self.font = font
        self.fontSize = fontSize
        self.drawBackground = drawBackground
        self.colors = colors
        self.sourceTheme = sourceTheme
    }

    /// The default: follows the system appearance.
    public static let automatic = MermaidStyle()
    /// Always the light palette.
    public static let light = MermaidStyle(colorScheme: .light)
    /// Always the dark palette.
    public static let dark = MermaidStyle(colorScheme: .dark)

    /// True when this style draws with the dark palette under `traits`.
    public func isDark(_ traits: UITraitCollection) -> Bool {
        switch colorScheme {
        case .light: false
        case .dark: true
        case .automatic: traits.userInterfaceStyle == .dark
        }
    }

    /// True when a change from `other` to this style needs a new measurement and layout.
    func changesLayout(from other: MermaidStyle) -> Bool {
        font != other.font || fontSize != other.fontSize
    }

    /// The colours to draw with: neo-lite's, with `colors` resolved for the light or dark scheme.
    /// Resolves on every call; `SceneRenderer` keeps the last result.
    package func palette(dark: Bool) -> Palette {
        let base = dark ? Theme.neoLite.dark : Theme.neoLite.light
        if colors.isEmpty { return base }
        return ThemeResolver.resolve(dark, hostOverrides(dark)).palette(base)
    }

    /// The colours to draw `diagram` with: neo-lite's, then `colors`, then the diagram's source
    /// `themeVariables` unless `sourceTheme` drops them. Resolves on every call; `SceneRenderer` keeps
    /// the last result.
    package func palette(dark: Bool, diagram: MermaidDiagram?) -> Palette {
        guard let diagram else { return palette(dark: dark) }
        let scene = diagram.scene
        let ignore = sourceTheme != .honor && !scene.sourceTheme.isEmpty
        // With no host colours the scene's own palettes already hold the source's.
        if colors.isEmpty && !ignore { return dark ? scene.dark : scene.light }
        // The scene's palettes name the tokens its family draws with (a sequence diagram has more
        // than neo-lite's); the host's colours, and the source's unless ignored, resolve onto them,
        // and the colours the family derives from those are derived again.
        let base = dark ? scene.dark : scene.light
        return ThemeResolver.resolve(dark, hostOverrides(dark), ignore ? [] : scene.sourceTheme).scenePalette(base, dark: dark)
    }

    private func hostOverrides(_ dark: Bool) -> [ThemeOverride] {
        let sorted = colors.sorted { $0.key.rawValue.utf16.lexicographicallyPrecedes($1.key.rawValue.utf16) }
        return sorted.map { entry -> ThemeOverride in
            let argb = dark ? entry.value.dark : entry.value.light
            let rgba = Rgba(Int((argb >> 16) & 0xff), Int((argb >> 8) & 0xff), Int(argb & 0xff), Int((argb >> 24) & 0xff))
            return ThemeOverride(entry.key.rawValue, rgba.hex())
        }
    }

    /// The core theme for this style: neo-lite with this style's metric tokens.
    package func theme() -> Theme {
        let base = Theme.neoLite
        if fontSize == base.metrics.fontSize { return base }
        return Theme(metrics: ThemeMetrics(fontSize: fontSize), geometry: base.geometry, light: base.light, dark: base.dark)
    }
}
#endif
