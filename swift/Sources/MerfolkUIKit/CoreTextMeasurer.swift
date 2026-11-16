// The CoreText text measurer (native architecture doc, section 4). Mirrors merfolk-android's
// StaticLayoutTextMeasurer.kt.
#if canImport(UIKit)
import CoreText
import Foundation
import UIKit
@_spi(Preview) import MerfolkCore

/// Measures labels with CoreText (`CTTypesetter`), for ``MermaidUIView`` and ``SceneRenderer``.
///
/// Requests carry design sizes in points; this measurer applies Dynamic Type (`UIFontMetrics`, the
/// body text style's scale for `contentSizeCategory`) and answers in points, the diagram's unit.
/// Lines are broken at the requested width with `CTTypesetterSuggestLineBreak`; each line's width,
/// ascent and descent come from a `CTLine` of its visible run, which is exactly what the renderer
/// draws, so drawn text always has the measured widths and is never re-wrapped.
///
/// A value type holding only `Sendable` values. Every call builds its own fonts and typesetters,
/// so it is safe to call from any thread at once.
public struct CoreTextMeasurer: Hashable, Sendable {
    public let font: MermaidFont
    /// The text-size setting the scale came from.
    public let contentSizeCategory: UIContentSizeCategory
    /// The text locale, for line breaking and glyph choice.
    public let locale: Locale
    /// Points per design point: the Dynamic Type scale (1 at the default `.large` size).
    public let fontScale: Double
    public let fingerprint: String

    /// A measurer for `contentSizeCategory` (`.unspecified` counts as the default, `.large`).
    public init(font: MermaidFont = .system, contentSizeCategory: UIContentSizeCategory = .large, locale: Locale = .current) {
        let category = contentSizeCategory == .unspecified ? UIContentSizeCategory.large : contentSizeCategory
        let traits = UITraitCollection(preferredContentSizeCategory: category)
        let scale = Double(UIFontMetrics(forTextStyle: .body).scaledValue(for: 1000.0, compatibleWith: traits)) / 1000.0
        self.init(font: font, contentSizeCategory: category, locale: locale, fontScale: scale)
    }

    /// A measurer with an explicit scale, for tests.
    public init(font: MermaidFont, contentSizeCategory: UIContentSizeCategory, locale: Locale, fontScale: Double) {
        self.font = font
        self.contentSizeCategory = contentSizeCategory
        self.locale = locale
        self.fontScale = fontScale
        let os = ProcessInfo.processInfo.operatingSystemVersion
        self.fingerprint =
            "coretext-1;ios=\(os.majorVersion).\(os.minorVersion).\(os.patchVersion);font=\(font.key);"
            + "category=\(contentSizeCategory.rawValue);scale=\(fontScale);locale=\(locale.identifier)"
    }

    /// A measurer for `traits`' text-size setting and the current locale.
    public static func make(for traits: UITraitCollection, font: MermaidFont = .system) -> CoreTextMeasurer {
        CoreTextMeasurer(font: font, contentSizeCategory: traits.preferredContentSizeCategory, locale: .current)
    }

    /// The font for text of design `size` and `weight`, at its scaled point size. Measuring and
    /// drawing both use this, so drawn lines have the measured widths.
    public func ctFont(size: Double, weight: Int) -> CTFont {
        let pointSize = CGFloat(size * fontScale)
        switch font {
        case .system:
            let type: CTFontUIFontType = weight >= 600 ? .emphasizedSystem : .system
            if let system = CTFontCreateUIFontForLanguage(type, pointSize, languageTag as CFString) { return system }
            return CTFontCreateWithName("Helvetica" as CFString, pointSize, nil)
        case .named(let name):
            let base = CTFontCreateWithName(name as CFString, pointSize, nil)
            if weight >= 600, let bold = CTFontCreateCopyWithSymbolicTraits(base, pointSize, nil, .traitBold, .traitBold) {
                return bold
            }
            return base
        }
    }

    /// `text` with `font` and this measurer's language. Colour comes from the context when drawing,
    /// so lines built from this string can be drawn in either palette.
    public func attributedString(_ text: String, font: CTFont) -> CFAttributedString {
        let attributes: [CFString: Any] = [
            kCTFontAttributeName: font,
            kCTLanguageAttributeName: languageTag as CFString,
            kCTForegroundColorFromContextAttributeName: kCFBooleanTrue as Any,
        ]
        if let string = CFAttributedStringCreate(nil, text as CFString, attributes as CFDictionary) { return string }
        return NSAttributedString(string: text) as CFAttributedString
    }

    /// Measures every request, in order (the core's `TextMeasurer` contract).
    @_spi(Preview)
    public func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        var fonts: [Double: CTFont] = [:]
        var result: [TextMeasurement] = []
        result.reserveCapacity(batch.count)
        for request in batch {
            let font: CTFont
            if let cached = fonts[request.size] {
                font = cached
            } else {
                font = ctFont(size: request.size, weight: SceneBuilder.labelWeight)
                fonts[request.size] = font
            }
            result.append(measure(request, font))
        }
        return result
    }

    private func measure(_ request: TextRequest, _ font: CTFont) -> TextMeasurement {
        let text = request.text
        let units = Array(text.utf16)
        let length = units.count
        let typesetter = CTTypesetterCreateWithAttributedString(attributedString(text, font: font))
        let breakWidth: Double = request.maxWidth.isFinite ? (request.maxWidth > 1.0 ? request.maxWidth : 1.0) : 1.0e7
        let fontAscent = Double(CTFontGetAscent(font))
        let fontDescent = Double(CTFontGetDescent(font))
        let fontLeading = Double(CTFontGetLeading(font))

        var lines: [Line] = []
        var top = 0.0
        var width = 0.0
        var overflowed = false
        var start = 0
        var endedWithBreak = false

        func addLine(_ lineStart: Int, _ contentEnd: Int) {
            let visible = Self.visibleEnd(units, lineStart, contentEnd)
            var lineWidth = 0.0
            var ascent = fontAscent
            var descent = fontDescent
            var leading = fontLeading
            if visible > lineStart {
                let line = CTTypesetterCreateLine(typesetter, CFRange(location: lineStart, length: visible - lineStart))
                var a: CGFloat = 0
                var d: CGFloat = 0
                var l: CGFloat = 0
                lineWidth = Double(CTLineGetTypographicBounds(line, &a, &d, &l))
                // A fallback font (emoji, CJK) can be taller than the label font.
                if Double(a) > ascent { ascent = Double(a) }
                if Double(d) > descent { descent = Double(d) }
                if Double(l) > leading { leading = Double(l) }
            }
            if lineWidth > width { width = lineWidth }
            if lineWidth > request.maxWidth + 0.001 { overflowed = true }
            lines.append(Line(start: lineStart, end: contentEnd, width: lineWidth, ascent: ascent, descent: descent, baseline: top + ascent))
            top += ascent + descent + leading
        }

        while start < length {
            var count = CTTypesetterSuggestLineBreak(typesetter, start, breakWidth)
            if count <= 0 { count = 1 }
            if start + count > length { count = length - start }
            let end = start + count
            // The line's range leaves out the hard break that ends it (`\n`, `\r\n`, `\r`).
            var contentEnd = end
            endedWithBreak = false
            if contentEnd > start, units[contentEnd - 1] == 0x0A || units[contentEnd - 1] == 0x0D || units[contentEnd - 1] == 0x2028 {
                endedWithBreak = true
                contentEnd -= 1
                if contentEnd > start && units[contentEnd] == 0x0A && units[contentEnd - 1] == 0x0D { contentEnd -= 1 }
            }
            addLine(start, contentEnd)
            start = end
        }
        // An empty label, or one ending in a line break, still has a (last) empty line.
        if lines.isEmpty || endedWithBreak { addLine(length, length) }
        return TextMeasurement(width: width, height: top, lines: lines, overflowed: overflowed)
    }

    /// The BCP 47 tag CoreText gets as the text language.
    private var languageTag: String { locale.identifier(.bcp47) }

    /// The end of `units[start..<end]` without trailing whitespace. Shared with the renderer, which
    /// draws the same visible run.
    static func visibleEnd(_ units: [UInt16], _ start: Int, _ end: Int) -> Int {
        var e = end < units.count ? end : units.count
        while e > start && isWhitespace(units[e - 1]) { e -= 1 }
        return e
    }

    private static func isWhitespace(_ unit: UInt16) -> Bool {
        switch unit {
        case 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20, 0x85, 0xA0, 0x1680, 0x2000...0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000: true
        default: false
        }
    }
}
@_spi(Preview)
extension CoreTextMeasurer: TextMeasurer {}
#endif
