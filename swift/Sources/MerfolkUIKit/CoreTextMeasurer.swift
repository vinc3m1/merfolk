// The CoreText text measurer (native architecture doc, section 4). Mirrors merfolk-android's
// StaticLayoutTextMeasurer.kt.
#if canImport(UIKit)
import CoreText
import Foundation
import UIKit
import os
@_spi(Preview) import MerfolkCore

/// Measures labels with CoreText (`CTTypesetter`), for ``MermaidUIView`` and ``SceneRenderer``.
///
/// Requests carry design sizes in points; this measurer applies Dynamic Type (`UIFontMetrics`, the
/// body text style's scale for `contentSizeCategory`) and answers in points, the diagram's unit.
/// Lines are broken at the requested width with `CTTypesetterSuggestLineBreak`; each line's width,
/// ascent and descent come from a `CTLine` of its visible run, which is exactly what the renderer
/// draws, so drawn text always has the measured widths and is never re-wrapped.
///
/// CoreText splits a word that is wider than the width; this measurer never lets it. Without
/// ``TextRequest/breakWords`` the break width is the widest word's when that is wider than the
/// request's. With it, lines are filled between line-break units here, and a word wider than the
/// width is broken as Mermaid's `breakString` breaks it, with a hyphen (``Line/hyphen``).
///
/// Spans become font attributes on each style run (the core's ``TextSpan/styleRuns(_:weight:spans:)``):
/// system weights, italic by symbolic trait, monospace as the monospaced system font. A left-to-right
/// or right-to-left request sets the paragraph style's base writing direction; `auto` leaves it
/// natural (first strong character). Each line reports its paragraph's direction, read from CoreText.
/// Break widths come from `CFStringTokenizer`'s line-break units, measured with lines of the same
/// typesetter.
///
/// A value type holding only `Sendable` values. Every call builds its own fonts and typesetters,
/// so it is safe to call from any thread at once.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct CoreTextMeasurer: Hashable, Sendable {
    package let font: MermaidFont
    /// The text-size setting the scale came from.
    package let contentSizeCategory: UIContentSizeCategory
    /// The text locale, for line breaking and glyph choice.
    package let locale: Locale
    /// Points per design point: the Dynamic Type scale (1 at the default `.large` size).
    package let fontScale: Double
    /// Bold Text (`legibilityWeight == .bold`): every weight is drawn a step heavier.
    package let boldText: Bool
    package let fingerprint: String

    /// A measurer for `contentSizeCategory` (`.unspecified` counts as the default, `.large`).
    package init(font: MermaidFont = .system, contentSizeCategory: UIContentSizeCategory = .large, locale: Locale = .current, boldText: Bool = false) {
        let category = contentSizeCategory == .unspecified ? UIContentSizeCategory.large : contentSizeCategory
        let traits = UITraitCollection(preferredContentSizeCategory: category)
        let scale = Double(UIFontMetrics(forTextStyle: .body).scaledValue(for: 1000.0, compatibleWith: traits)) / 1000.0
        self.init(font: font, contentSizeCategory: category, locale: locale, fontScale: scale, boldText: boldText)
    }

    /// A measurer with an explicit scale, for tests.
    package init(font: MermaidFont, contentSizeCategory: UIContentSizeCategory, locale: Locale, fontScale: Double, boldText: Bool = false) {
        self.font = font
        self.contentSizeCategory = contentSizeCategory
        self.locale = locale
        self.fontScale = fontScale
        self.boldText = boldText
        let os = ProcessInfo.processInfo.operatingSystemVersion
        self.fingerprint =
            "coretext-1;ios=\(os.majorVersion).\(os.minorVersion).\(os.patchVersion);font=\(font.key);"
            + "category=\(contentSizeCategory.rawValue);scale=\(fontScale);locale=\(locale.identifier)" + (boldText ? ";bold" : "")
    }

    /// A measurer for `traits`' text-size and Bold Text settings and the current locale.
    package static func make(for traits: UITraitCollection, font: MermaidFont = .system) -> CoreTextMeasurer {
        CoreTextMeasurer(font: font, contentSizeCategory: traits.preferredContentSizeCategory, locale: .current, boldText: traits.legibilityWeight == .bold)
    }

    /// `weight` as drawn: with Bold Text, regular and medium as semibold, and semibold and above one step
    /// heavier (at most 900), as UIKit's own text responds to it.
    package func drawnWeight(_ weight: Int) -> Int {
        guard boldText else { return weight }
        return weight < 600 ? 600 : min(weight + 100, 900)
    }

    /// The font for text of design `size` and `weight`, at its scaled point size. Measuring and
    /// drawing both use this, so drawn lines have the measured widths.
    package func ctFont(size: Double, weight: Int) -> CTFont { ctFont(size: size, style: TextStyle(weight: weight)) }

    /// The font for a style run of design `size`: the label font at the style's weight, or the
    /// monospaced system font for code; slanted when italic.
    package func ctFont(size: Double, style requested: TextStyle) -> CTFont {
        let style = boldText ? TextStyle(weight: drawnWeight(requested.weight), italic: requested.italic, role: requested.role) : requested
        let pointSize = CGFloat(size * fontScale)
        var result: CTFont
        if style.role == .monospace {
            result = UIFont.monospacedSystemFont(ofSize: pointSize, weight: Self.uiWeight(style.weight)) as CTFont
        } else {
            switch font {
            case .system:
                if style.weight == 400, let system = CTFontCreateUIFontForLanguage(.system, pointSize, languageTag as CFString) {
                    result = system
                } else {
                    result = UIFont.systemFont(ofSize: pointSize, weight: Self.uiWeight(style.weight)) as CTFont
                }
            case .named(let name):
                result = CTFontCreateWithName(name as CFString, pointSize, nil)
                if style.weight >= 600, let bold = CTFontCreateCopyWithSymbolicTraits(result, pointSize, nil, .traitBold, .traitBold) {
                    result = bold
                }
            }
        }
        if style.italic, let slanted = CTFontCreateCopyWithSymbolicTraits(result, pointSize, nil, .traitItalic, .traitItalic) {
            result = slanted
        }
        return result
    }

    /// The nearest of UIKit's nine weights to a CSS-style weight (100 to 900).
    static func uiWeight(_ weight: Int) -> UIFont.Weight {
        switch weight {
        case ..<150: .ultraLight
        case ..<250: .thin
        case ..<350: .light
        case ..<450: .regular
        case ..<550: .medium
        case ..<650: .semibold
        case ..<750: .bold
        case ..<850: .heavy
        default: .black
        }
    }

    /// `text` in regular body text of `weight`, with each style run of `spans` in its own font and
    /// the base writing direction of `direction`. Measuring and drawing both use this.
    package func attributedString(_ text: String, size: Double, weight: Int, spans: [TextSpan], direction: TextDirection) -> CFAttributedString {
        let base = ctFont(size: size, weight: weight)
        guard let string = CFAttributedStringCreateMutable(nil, 0) else { return attributedString(text, font: base) }
        CFAttributedStringReplaceString(string, CFRange(location: 0, length: 0), text as CFString)
        let length = CFAttributedStringGetLength(string)
        let all = CFRange(location: 0, length: length)
        CFAttributedStringSetAttribute(string, all, kCTFontAttributeName, base)
        CFAttributedStringSetAttribute(string, all, kCTLanguageAttributeName, languageTag as CFString)
        CFAttributedStringSetAttribute(string, all, kCTForegroundColorFromContextAttributeName, kCFBooleanTrue)
        if direction != .auto {
            var writing: CTWritingDirection = direction == .rtl ? .rightToLeft : .leftToRight
            let style = withUnsafeMutablePointer(to: &writing) { pointer in
                var setting = CTParagraphStyleSetting(
                    spec: .baseWritingDirection, valueSize: MemoryLayout<CTWritingDirection>.size, value: pointer
                )
                return CTParagraphStyleCreate(&setting, 1)
            }
            CFAttributedStringSetAttribute(string, all, kCTParagraphStyleAttributeName, style)
        }
        if !spans.isEmpty {
            let regular = TextStyle(weight: weight)
            for run in TextSpan.styleRuns(text, weight: weight, spans: spans) where run.style != regular {
                guard run.start >= 0, run.end <= length, run.start < run.end else { continue }
                let range = CFRange(location: run.start, length: run.end - run.start)
                CFAttributedStringSetAttribute(string, range, kCTFontAttributeName, ctFont(size: size, style: run.style))
            }
        }
        return string
    }

    /// `text` with `font` and this measurer's language. Colour comes from the context when drawing,
    /// so lines built from this string can be drawn in either palette.
    package func attributedString(_ text: String, font: CTFont) -> CFAttributedString {
        let attributes: [CFString: Any] = [
            kCTFontAttributeName: font,
            kCTLanguageAttributeName: languageTag as CFString,
            kCTForegroundColorFromContextAttributeName: kCFBooleanTrue as Any,
        ]
        if let string = CFAttributedStringCreate(nil, text as CFString, attributes as CFDictionary) { return string }
        return NSAttributedString(string: text) as CFAttributedString
    }

    /// Measures every request, in order (the core's `TextMeasurer` contract).
    package func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        var fonts: [FontKey: CTFont] = [:]
        var result: [TextMeasurement] = []
        result.reserveCapacity(batch.count)
        for request in batch {
            let key = FontKey(size: request.size, weight: request.weight)
            let font: CTFont
            if let cached = fonts[key] {
                font = cached
            } else {
                font = ctFont(size: request.size, weight: request.weight)
                fonts[key] = font
            }
            result.append(measure(request, font))
        }
        return result
    }

    private struct FontKey: Hashable {
        let size: Double
        let weight: Int
    }

    private func measure(_ request: TextRequest, _ font: CTFont) -> TextMeasurement {
        let text = request.text
        let units = Array(text.utf16)
        let length = units.count
        let string: CFAttributedString
        if request.spans.isEmpty && request.direction == .auto {
            string = attributedString(text, font: font)
        } else {
            string = attributedString(text, size: request.size, weight: request.weight, spans: request.spans, direction: request.direction)
        }
        let typesetter = CTTypesetterCreateWithAttributedString(string)
        let directions = paragraphDirections(units, request.direction, font)
        var paragraph = 0
        let breakWords = request.breakWords && request.maxWidth.isFinite
        var breakWidth: Double = request.maxWidth.isFinite ? (request.maxWidth > 1.0 ? request.maxWidth : 1.0) : 1.0e7
        if request.maxWidth.isFinite && !breakWords {
            // CoreText splits a word wider than the width; no word is split, so the text wraps at its
            // widest word when that is wider (TextRequest.breakWords), with a little to spare. Text
            // whose every paragraph fits on one line has no word wider than the width, so the word
            // pass (a tokenizer and a width per word) runs only for text that wraps.
            let fits = Self.paragraphs(units).allSatisfy { self.width(typesetter, $0.lowerBound, $0.upperBound) <= breakWidth }
            if !fits {
                let widest = widestWord(text, units, typesetter)
                if widest > breakWidth { breakWidth = widest + 0.01 }
            }
        }
        let fontAscent = Double(CTFontGetAscent(font))
        let fontDescent = Double(CTFontGetDescent(font))
        let fontLeading = Double(CTFontGetLeading(font))

        var lines: [Line] = []
        var top = 0.0
        var width = 0.0
        var overflowed = false
        var start = 0
        var endedWithBreak = false

        func addLine(_ lineStart: Int, _ contentEnd: Int, hyphen: Bool = false) {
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
            if hyphen { lineWidth += hyphenWidth(font) }
            if lineWidth > width { width = lineWidth }
            if lineWidth > request.maxWidth + 0.001 { overflowed = true }
            // Lines come in order, so the paragraph holding this line's start only moves forward.
            while paragraph + 1 < directions.count && directions[paragraph + 1].start <= lineStart { paragraph += 1 }
            let lineRtl = paragraph < directions.count ? directions[paragraph].rtl : false
            lines.append(Line(
                start: lineStart, end: contentEnd, width: lineWidth, ascent: ascent, descent: descent, baseline: top + ascent, rtl: lineRtl,
                hyphen: hyphen
            ))
            top += ascent + descent + leading
        }

        if breakWords {
            // Lines filled between line-break units here, a word wider than the width broken as
            // Mermaid's breakString breaks it: composed characters taken one at a time, a piece
            // ending at the one that reaches the width, every piece but the last with a hyphen.
            let cfText = text as CFString
            for range in Self.paragraphs(units) {
                var lineStart = range.lowerBound
                var lineEnd = range.lowerBound
                var last = range.lowerBound
                for end in wordEnds(cfText, range) {
                    if lineEnd > lineStart && self.width(typesetter, lineStart, Self.visibleEnd(units, lineStart, end)) > breakWidth {
                        addLine(lineStart, lineEnd)
                        lineStart = lineEnd
                    }
                    let wordEnd = Self.visibleEnd(units, last, end)
                    if lineStart == last && self.width(typesetter, last, wordEnd) > breakWidth {
                        var pieceStart = last
                        var at = last
                        while at < wordEnd {
                            let composed = CFStringGetRangeOfComposedCharactersAtIndex(cfText, at)
                            let next = composed.location + composed.length > at ? composed.location + composed.length : at + 1
                            if next < wordEnd && self.width(typesetter, pieceStart, next) >= breakWidth {
                                addLine(pieceStart, next, hyphen: true)
                                pieceStart = next
                            }
                            at = next
                        }
                        lineStart = pieceStart
                    }
                    lineEnd = end
                    last = end
                }
                addLine(lineStart, range.upperBound)
            }
            start = length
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
        let breaks = request.reportBreaks ? breaks(text, units, typesetter) : nil
        return TextMeasurement(width: width, height: top, lines: lines, overflowed: overflowed, breaks: breaks)
    }

    /// Where a line may end in the paragraph `range`: each line-break unit's start inside it (by
    /// `CFStringTokenizer`, for this measurer's locale), then the paragraph's end.
    private func wordEnds(_ string: CFString, _ range: Range<Int>) -> [Int] {
        var ends: [Int] = []
        if range.isEmpty { return [range.upperBound] }
        let cfRange = CFRange(location: range.lowerBound, length: range.count)
        if let tokenizer = CFStringTokenizerCreate(nil, string, cfRange, kCFStringTokenizerUnitLineBreak, locale as CFLocale) {
            while CFStringTokenizerAdvanceToNextToken(tokenizer) != [] {
                let token = CFStringTokenizerGetCurrentTokenRange(tokenizer)
                if token.location > range.lowerBound && token.location < range.upperBound { ends.append(token.location) }
            }
        }
        ends.append(range.upperBound)
        return ends
    }

    /// The widest word of `text`: the widest run between two line-break units, without trailing white space.
    private func widestWord(_ text: String, _ units: [UInt16], _ typesetter: CTTypesetter) -> Double {
        Self.wordPasses?.withLock { $0 += 1 }
        var widest = 0.0
        let string = text as CFString
        for range in Self.paragraphs(units) {
            var last = range.lowerBound
            for end in wordEnds(string, range) where end > last {
                let w = width(typesetter, last, Self.visibleEnd(units, last, end))
                if w > widest { widest = w }
                last = end
            }
        }
        return widest
    }

    /// The width of a hyphen in `font`, drawn after a word broken across lines.
    private func hyphenWidth(_ font: CTFont) -> Double {
        Double(CTLineGetTypographicBounds(CTLineCreateWithAttributedString(attributedString("-", font: font)), nil, nil, nil))
    }

    /// The paragraphs (text between hard line breaks) of `text`, as UTF-16 ranges.
    private static func paragraphs(_ units: [UInt16]) -> [Range<Int>] {
        var result: [Range<Int>] = []
        var start = 0
        var i = 0
        while i < units.count {
            let u = units[i]
            if u == 0x0A || u == 0x0D || u == 0x2028 {
                result.append(start..<i)
                // `\r\n` is one break.
                if u == 0x0D && i + 1 < units.count && units[i + 1] == 0x0A { i += 1 }
                start = i + 1
            }
            i += 1
        }
        result.append(start..<units.count)
        return result
    }

    /// Where each bidi paragraph starts and whether it runs right to left: the request's direction,
    /// or for `auto` the direction CoreText gives the paragraph. Bidi paragraphs end at a bidi
    /// paragraph separator (`\n`, `\r`, U+001C–U+001E, U+0085, U+2029), not at U+2028, which only
    /// breaks the line.
    private func paragraphDirections(_ units: [UInt16], _ direction: TextDirection, _ font: CTFont) -> [(start: Int, rtl: Bool)] {
        var result: [(start: Int, rtl: Bool)] = []
        var start = 0
        var i = 0
        while i <= units.count {
            let separator = i < units.count && Self.isBidiParagraphSeparator(units[i])
            if i == units.count || separator {
                let rtl: Bool
                switch direction {
                case .ltr: rtl = false
                case .rtl: rtl = true
                case .auto: rtl = autoRtl(units, start, i, font)
                }
                result.append((start, rtl))
                // `\r\n` is one separator.
                if separator && units[i] == 0x0D && i + 1 < units.count && units[i + 1] == 0x0A { i += 1 }
                start = i + 1
            }
            i += 1
        }
        return result
    }

    /// Whether CoreText runs the paragraph `units[start..<end]` right to left. A paragraph separator
    /// takes the paragraph's level (bidi rule L1), so this typesets the paragraph followed by
    /// U+2029 and reads the direction of the separator's run. That is CoreText's own first-strong
    /// rule, marks (U+200E, U+200F, U+061C) and isolates included. Text with nothing from U+0590 up
    /// has no right-to-left or explicit bidi character, so it is left to right without typesetting.
    private func autoRtl(_ units: [UInt16], _ start: Int, _ end: Int, _ font: CTFont) -> Bool {
        var any = false
        for i in start..<end where units[i] >= 0x0590 {
            any = true
            break
        }
        if !any { return false }
        let probe = String(decoding: units[start..<end], as: UTF16.self) + "\u{2029}"
        let line = CTLineCreateWithAttributedString(attributedString(probe, font: font))
        let separator = CFIndex(probe.utf16.count - 1)
        guard let runs = CTLineGetGlyphRuns(line) as? [CTRun] else { return false }
        for run in runs {
            let range = CTRunGetStringRange(run)
            if range.location <= separator && separator < range.location + range.length {
                return CTRunGetStatus(run).contains(.rightToLeft)
            }
        }
        return false
    }

    private static func isBidiParagraphSeparator(_ unit: UInt16) -> Bool {
        switch unit {
        case 0x0A, 0x0D, 0x1C...0x1E, 0x85, 0x2029: true
        default: false
        }
    }

    /// The break opportunities of each paragraph, from `CFStringTokenizer`'s line-break units for
    /// this measurer's locale, with widths from the paragraph start (``Break``).
    private func breaks(_ text: String, _ units: [UInt16], _ typesetter: CTTypesetter) -> [Break] {
        var result: [Break] = []
        let string = text as CFString
        for range in Self.paragraphs(units) {
            if range.isEmpty {
                result.append(Break(offset: range.lowerBound, widthBefore: 0, trailingSpace: 0, forced: true))
                continue
            }
            // A line may end where a token starts inside the paragraph, and at the paragraph end.
            var ends: [Int] = []
            let cfRange = CFRange(location: range.lowerBound, length: range.count)
            if let tokenizer = CFStringTokenizerCreate(nil, string, cfRange, kCFStringTokenizerUnitLineBreak, locale as CFLocale) {
                while CFStringTokenizerAdvanceToNextToken(tokenizer) != [] {
                    let token = CFStringTokenizerGetCurrentTokenRange(tokenizer)
                    if token.location > range.lowerBound && token.location < range.upperBound { ends.append(token.location) }
                }
            }
            ends.append(range.upperBound)
            var last = range.lowerBound
            for end in ends where end > last {
                let visible = Self.visibleEnd(units, range.lowerBound, end)
                let before = width(typesetter, range.lowerBound, visible)
                let all = width(typesetter, range.lowerBound, end)
                result.append(Break(offset: end, widthBefore: before, trailingSpace: all > before ? all - before : 0, forced: end == range.upperBound))
                last = end
            }
        }
        return result
    }

    /// Counts the widest-word passes made while it is bound, for the device tests.
    @TaskLocal static var wordPasses: OSAllocatedUnfairLock<Int>?

    /// The typographic width of `start..<end`, trailing white space included.
    private func width(_ typesetter: CTTypesetter, _ start: Int, _ end: Int) -> Double {
        if end <= start { return 0 }
        let line = CTTypesetterCreateLine(typesetter, CFRange(location: start, length: end - start))
        return Double(CTLineGetTypographicBounds(line, nil, nil, nil))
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
extension CoreTextMeasurer: TextMeasurer {}
#endif
