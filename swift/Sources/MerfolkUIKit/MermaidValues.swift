// The UIKit parts of MerfolkCore's values (MermaidStyle, MermaidColor, MermaidOptions, and the geometry
// of MermaidBounds, MermaidElement, MermaidTapEvent, MermaidPressEvent, MermaidViewport and MermaidViewportSnapshot): what
// needs a trait collection, a UIColor, a Date, a TimeZone, a CGRect or a CGPoint. Every point and
// rectangle the moved values give has a CoreGraphics form here, under the name it had before it moved
// (`location`, `viewFrame`, `frame`, `labelFrame`, `visibleRect`, `center`), for popovers and
// highlights. Mirrors merfolk-android's MermaidValues.kt.
#if canImport(UIKit)
import UIKit
import os
@_spi(Preview) import MerfolkCore

extension MermaidStyle {
    /// True when this style draws with the dark palette under `traits`.
    public func isDark(_ traits: UITraitCollection) -> Bool {
        switch colorScheme {
        case .light: false
        case .dark: true
        case .automatic: traits.userInterfaceStyle == .dark
        }
    }

    /// True when this style draws with increased contrast under `traits`: `contrast` `.high`, or
    /// `.automatic` with Increase Contrast on (`accessibilityContrast == .high`; SwiftUI's
    /// `colorSchemeContrast == .increased` sets the same trait).
    public func isHighContrast(_ traits: UITraitCollection) -> Bool {
        isHighContrast(traits.accessibilityContrast == .high)
    }

    /// A style in UIKit's semantic colours (docs/design/2026-11-30-host-styling.md, section 5), with
    /// `systemBlue` as the accent: nodes on `secondarySystemBackground` with accent outlines and `label`
    /// text, edges in `secondaryLabel`, on `systemBackground`. Each colour is resolved light and dark and
    /// with Increase Contrast, so the system's own high-contrast values are drawn when it is on.
    public static var system: MermaidStyle { system(accent: .systemBlue) }

    /// ``system`` with `accent` (the app's tint colour, say) for node and participant outlines, and the
    /// rest of the style `base`'s. A dynamic `accent` is resolved light and dark and with Increase
    /// Contrast, as every colour of the style is.
    public static func system(accent: UIColor, base: MermaidStyle = MermaidStyle()) -> MermaidStyle {
        let background = MermaidColor(UIColor.systemBackground)
        let surface = MermaidColor(UIColor.secondarySystemBackground)
        let raised = MermaidColor(UIColor.tertiarySystemBackground)
        let outline = MermaidColor(accent)
        let label = MermaidColor(UIColor.label)
        let line = MermaidColor(UIColor.secondaryLabel)
        var colors: [MermaidToken: MermaidColor] = [
            .background: background, .edgeLabelBackground: background,
            .mainBkg: surface, .primaryColor: surface, .actorBkg: surface, .clusterBkg: surface,
            .nodeBorder: outline, .primaryBorderColor: outline, .actorBorder: outline,
            .nodeTextColor: label, .primaryTextColor: label, .textColor: label, .titleColor: label, .actorTextColor: label,
            .signalTextColor: label, .noteTextColor: label,
            .lineColor: line, .signalColor: line, .actorLineColor: line,
            .noteBkgColor: raised, .noteBorderColor: MermaidColor(UIColor.separator),
        ]
        for slot in 0..<12 { colors[.clusterFill(slot: slot)] = surface }
        var style = base
        style.colors = colors
        return style
    }

    /// The colours to draw `diagram` with: neo-lite's, then `colors`, then the diagram's source
    /// `themeVariables` (those `sourceStyles` kept). Resolves on every call; `SceneRenderer` keeps the
    /// last result.
    package func palette(dark: Bool, diagram: MermaidDiagram?) -> Palette {
        guard let diagram else { return palette(dark: dark) }
        return palette(dark: dark, scene: diagram.scene)
    }
}

extension MermaidColor {
    /// A `UIColor` resolved for each scheme and contrast, so a dynamic colour gives its light and dark
    /// values and, for Increase Contrast, its high-contrast ones (a system colour has its own).
    public init(_ color: UIColor) {
        self.init(light: color, dark: color)
    }

    public init(light: UIColor, dark: UIColor) {
        self.init(
            lightARGB: Self.argb(light.resolvedColor(with: Self.traits(.light, .normal))),
            darkARGB: Self.argb(dark.resolvedColor(with: Self.traits(.dark, .normal))),
            lightHighContrastARGB: Self.argb(light.resolvedColor(with: Self.traits(.light, .high))),
            darkHighContrastARGB: Self.argb(dark.resolvedColor(with: Self.traits(.dark, .high)))
        )
    }

    private static func traits(_ style: UIUserInterfaceStyle, _ contrast: UIAccessibilityContrast) -> UITraitCollection {
        UITraitCollection(traitsFrom: [UITraitCollection(userInterfaceStyle: style), UITraitCollection(accessibilityContrast: contrast)])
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

extension MermaidFont {
    /// The font `font` draws with: ``MermaidFont/system`` for the system font, else
    /// ``MermaidFont/named(_:)`` with its PostScript name. Only the face counts: the size is the style's
    /// ``MermaidStyle/fontSize``.
    public init(_ font: UIFont) {
        let system = UIFont.systemFont(ofSize: font.pointSize)
        if font.familyName == system.familyName || font.familyName.hasPrefix(".") {
            self = .system
        } else {
            self = .named(font.fontName)
        }
    }
}

/// The views' warning about host colour tokens no diagram family reads (docs/design/2026-11-30-host-styling.md,
/// section 4): a log line, once per token name, in debug builds only.
enum UnreadTokens {
    private static let warned = OSAllocatedUnfairLock(initialState: Set<String>())
    private static let log = Logger(subsystem: "com.makeramen.merfolk", category: "style")

    /// Logs each of `style`'s colour tokens no family draws with or derives from, once a process.
    static func warn(_ style: MermaidStyle) {
        let fresh = warned.withLock { seen -> [MermaidToken: MermaidColor] in
            var out: [MermaidToken: MermaidColor] = [:]
            for (token, color) in style.colors where !seen.contains(token.rawValue) {
                seen.insert(token.rawValue)
                out[token] = color
            }
            return out
        }
        if fresh.isEmpty { return }
        var only = style
        only.colors = fresh
        for token in only.unreadTokens() {
            log.warning(
                "MermaidStyle colour token '\(token.rawValue, privacy: .public)' is drawn by no diagram family, so it changes nothing: a misspelt name, or one Mermaid's default theme does not use (such as git0). The README's Theming table says which token paints what."
            )
        }
    }
}

extension MermaidOptions {
    /// Options with the clock at `now`, read in `timeZone` (its identifier is kept as
    /// ``MermaidOptions/timeZoneID``; nil, the default, for the device's zone when the view renders).
    /// Whole milliseconds, as on Android; a date that is not a time Android's milliseconds can hold (a
    /// NaN interval, or beyond them) is no clock.
    public init(adaptation: MermaidAdaptation = .adaptive, now: Date, timeZone: TimeZone? = nil) {
        self.init(adaptation: adaptation, now: Self.milliseconds(now), timeZoneID: timeZone?.identifier)
    }

    /// `date` in whole milliseconds since 1970-01-01 UTC, rounded down, or nil when it is not a time
    /// an `Int` holds.
    static func milliseconds(_ date: Date) -> Int? {
        let ms = (date.timeIntervalSince1970 * 1000).rounded(.down)
        guard ms.isFinite, ms >= -9_223_372_036_854_775_808.0, ms < 9_223_372_036_854_775_808.0 else { return nil }
        return Int(ms)  // parity: checked above, finite and in range
    }

    /// The zone ``now`` is read in: ``timeZoneID``'s (UTC for an id the system does not know, as on
    /// Android), else the device's now.
    var zone: TimeZone {
        guard let id = timeZoneID else { return .current }
        return TimeZone(identifier: id) ?? TimeZone(secondsFromGMT: 0) ?? .current
    }

    /// The layout target for content `width` points wide, readable at `minimumTextSize`: the planner's input.
    func target(width: Double, minimumTextSize: Double) -> MermaidLayoutTarget {
        MermaidLayoutTarget.of(width: width, adaptation: adaptation, minimumTextSize: minimumTextSize)
            .withClock(milliseconds: now, timeZone: zone)
    }
}
extension MermaidBounds {
    /// These bounds as a `CGRect`: origin (``left``, ``top``), size ``width`` x ``height``.
    public var cgRect: CGRect { CGRect(x: left, y: top, width: width, height: height) }

    /// `rect`'s origin and size, as they are: ``cgRect`` gives `rect` back.
    public init(_ rect: CGRect) {
        self.init(left: Double(rect.origin.x), top: Double(rect.origin.y), width: Double(rect.size.width), height: Double(rect.size.height))
    }
}

extension MermaidElement {
    /// ``bounds`` as a `CGRect`: the drawn extent in diagram points, label included, shadow not.
    public var frame: CGRect { bounds.cgRect }

    /// ``labelBounds`` as a `CGRect`, or nil.
    public var labelFrame: CGRect? { labelBounds?.cgRect }
}

extension MermaidTapEvent {
    /// (``x``, ``y``) as a `CGPoint`: where the tap was, in view points.
    public var location: CGPoint { CGPoint(x: x, y: y) }

    /// ``viewBounds`` as a `CGRect`: the element's drawn extent in view points, to anchor a popover
    /// (`popoverPresentationController.sourceRect`) or a highlight.
    public var viewFrame: CGRect { viewBounds.cgRect }

    /// ``bounds`` as a `CGRect`, in diagram points.
    public var frame: CGRect { bounds.cgRect }

    /// ``labelBounds`` as a `CGRect`, in diagram points, or nil.
    public var labelFrame: CGRect? { labelBounds?.cgRect }
}

extension MermaidPressEvent {
    /// (``x``, ``y``) as a `CGPoint`: where the press was, in view points, to anchor a menu or a popover.
    public var location: CGPoint { CGPoint(x: x, y: y) }

    /// ``viewBounds`` as a `CGRect`: the pressed element's drawn extent in view points, or nil on empty space.
    public var viewFrame: CGRect? { viewBounds?.cgRect }
}

extension MermaidViewport {
    /// ``visibleBounds`` as a `CGRect`, in diagram points.
    public var visibleRect: CGRect { visibleBounds.cgRect }
}

extension MermaidViewportSnapshot {
    /// (``centerX``, ``centerY``) as a `CGPoint`, in diagram points.
    public var center: CGPoint { CGPoint(x: centerX, y: centerY) }

    /// A snapshot of `scale` with diagram point `center` at the centre of the view.
    public init(scale: CGFloat, center: CGPoint) {
        self.init(scale: Double(scale), centerX: Double(center.x), centerY: Double(center.y))
    }
}
#endif
