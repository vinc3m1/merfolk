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

    /// Identifies the font in the measurer fingerprint and so in the scene cache key.
    public var key: String {
        switch self {
        case .system: "system"
        case .named(let name): "named:\(name)"
        }
    }
}

/// How a Mermaid view looks (theming doc, section 8; v1 subset).
///
/// Only `font` and `fontSize` change the layout. `colorScheme` and `drawBackground` are a repaint.
public struct MermaidStyle: Hashable, Sendable {
    public var colorScheme: MermaidColorScheme
    public var font: MermaidFont
    /// Base label size in design points, before Dynamic Type scaling.
    public var fontSize: Double
    /// Fill the view with the theme's `background` token behind the diagram.
    public var drawBackground: Bool

    public init(
        colorScheme: MermaidColorScheme = .automatic,
        font: MermaidFont = .system,
        fontSize: Double = 14.0,
        drawBackground: Bool = true
    ) {
        self.colorScheme = colorScheme
        self.font = font
        self.fontSize = fontSize
        self.drawBackground = drawBackground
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

    /// The core theme for this style: neo-lite with this style's metric tokens.
    package func theme() -> Theme {
        let base = Theme.neoLite
        if fontSize == base.metrics.fontSize { return base }
        return Theme(metrics: ThemeMetrics(fontSize: fontSize), geometry: base.geometry, light: base.light, dark: base.dark)
    }
}
#endif
