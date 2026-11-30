// The UIKit parts of MerfolkCore's values (MermaidStyle, MermaidColor, MermaidOptions, and the geometry
// of MermaidBounds, MermaidElement, MermaidTapEvent, MermaidPressEvent, MermaidViewport and MermaidViewportSnapshot): what
// needs a trait collection, a UIColor, a Date, a TimeZone, a CGRect or a CGPoint. Every point and
// rectangle the moved values give has a CoreGraphics form here, under the name it had before it moved
// (`location`, `viewFrame`, `frame`, `labelFrame`, `visibleRect`, `center`), for popovers and
// highlights. Mirrors merfolk-android's MermaidValues.kt.
#if canImport(UIKit)
import UIKit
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

    /// The colours to draw `diagram` with: neo-lite's, then `colors`, then the diagram's source
    /// `themeVariables` unless `sourceTheme` drops them. Resolves on every call; `SceneRenderer` keeps
    /// the last result.
    package func palette(dark: Bool, diagram: MermaidDiagram?) -> Palette {
        guard let diagram else { return palette(dark: dark) }
        return palette(dark: dark, scene: diagram.scene)
    }
}

extension MermaidColor {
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
