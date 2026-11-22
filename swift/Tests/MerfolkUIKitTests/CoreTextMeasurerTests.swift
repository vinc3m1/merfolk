// Runs on the iOS Simulator. Mirrors merfolk-android's StaticLayoutTextMeasurerTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
import os
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

struct CoreTextMeasurerTests {
    let measurer = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: Locale(identifier: "en_US"))

    func one(_ text: String, maxWidth: Double = .infinity) -> TextMeasurement {
        measurer.measure([TextRequest(text, size: 14.0, maxWidth: maxWidth)])[0]
    }

    @Test func oneLineHasItsRangeAndMetrics() {
        let m = one("Hello")
        #expect(m.lines.count == 1)
        let line = m.lines[0]
        #expect(line.start == 0)
        #expect(line.end == 5)
        #expect(line.width > 20.0 && line.width < 60.0)
        #expect(line.ascent > 0.0 && line.descent > 0.0)
        #expect(abs(line.ascent - line.baseline) < 0.01)
        #expect(line.width == m.width)
        #expect(abs(line.ascent + line.descent - m.height) < 0.6)
        #expect(m.overflowed == false)
    }

    /// The text of each line, with a hyphen where the line has one.
    func texts(_ text: String, _ m: TextMeasurement) -> [String] {
        let units = Array(text.utf16)
        return m.lines.map { line in
            let s = String(decoding: units[line.start..<line.end], as: UTF16.self)
            var trimmed = s
            while trimmed.hasSuffix(" ") { trimmed.removeLast() }
            return trimmed + (line.hyphen ? "-" : "")
        }
    }

    @Test func aWordWiderThanTheWidthIsNeverSplit() {
        // The sequence guard the iOS demo drew as "[everythin / g in stock]" at a phone's width.
        let text = "[everything in stock]"
        let word = one("[everything").width
        let m = one(text, maxWidth: word - 10.0)
        #expect(texts(text, m) == ["[everything", "in stock]"])
        #expect(m.overflowed)
    }

    @Test func textThatFitsSkipsTheWidestWordPass() {
        let passes = OSAllocatedUnfairLock(initialState: 0)
        CoreTextMeasurer.$wordPasses.withValue(passes) {
            // A short label well within its width: one layout, no word pass.
            let m = one("Short label", maxWidth: 200.0)
            #expect(m.lines.count == 1)
            #expect(passes.withLock { $0 } == 0)
            // Text that wraps still looks for its widest word.
            _ = one("[everything in stock]", maxWidth: 40.0)
            #expect(passes.withLock { $0 } == 1)
        }
    }

    @Test func breakWordsBreaksAnOverlongWordWithHyphensAsMermaid() {
        let text = "one Supercalifragilisticexpialidocious two"
        let maxWidth = one("Supercalifra").width
        let m = measurer.measure([TextRequest(text, size: 14.0, maxWidth: maxWidth, breakWords: true)])[0]
        let lines = texts(text, m)
        #expect(lines.first == "one")
        #expect(lines.count >= 3)
        // The long word's pieces but its last end with a hyphen and reach the width; words that fit stay whole.
        #expect(m.lines.count > 1 && m.lines[1].hyphen)
        for line in m.lines where line.hyphen { #expect(line.width >= maxWidth) }
        #expect(m.lines.last?.hyphen == false)
        #expect(lines.last?.hasSuffix("two") == true)
        let joined = lines.map { $0.hasSuffix("-") ? String($0.dropLast()) : $0 }.joined().replacingOccurrences(of: " ", with: "")
        #expect(joined == text.replacingOccurrences(of: " ", with: ""))
    }

    @Test func breakWordsKeepsAWordThatFits() {
        let text = "[everything in stock]"
        let maxWidth = one("[everything").width + 1.0
        let m = measurer.measure([TextRequest(text, size: 14.0, maxWidth: maxWidth, breakWords: true)])[0]
        #expect(texts(text, m) == ["[everything", "in stock]"])
        #expect(m.lines.allSatisfy { !$0.hyphen })
    }

    @Test func trailingSpacesAreInTheRangeButNotTheWidth() {
        let bare = one("ab")
        let spaced = one("ab   ")
        #expect(spaced.lines[0].end == 5)
        #expect(abs(bare.width - spaced.width) < 0.01)
    }

    @Test func aNewlineEndsALineAndIsNotInEitherRange() {
        let m = one("one\ntwo")
        #expect(m.lines.count == 2)
        #expect(m.lines[0].start == 0)
        #expect(m.lines[0].end == 3)
        #expect(m.lines[1].start == 4)
        #expect(m.lines[1].end == 7)
        #expect(m.lines[1].baseline > m.lines[0].baseline)
        #expect(abs(m.height - 2 * (m.lines[0].ascent + m.lines[0].descent)) < 1.0)
    }

    @Test func aTrailingNewlineAddsAnEmptyLastLine() {
        let m = one("one\n")
        #expect(m.lines.count == 2)
        #expect(m.lines[1].start == 4 && m.lines[1].end == 4)
        #expect(m.lines[1].width == 0.0)
    }

    @Test func emptyTextHasOneEmptyLine() {
        let m = one("")
        #expect(m.lines.count == 1)
        #expect(m.lines[0].start == 0 && m.lines[0].end == 0)
        #expect(m.width == 0.0)
        #expect(m.height > 0.0)
    }

    @Test func longTextWrapsWithinTheWidthAndCoversEveryCodeUnit() {
        let text = "A node label that is long enough to wrap onto more lines"
        let m = one(text, maxWidth: 120.0)
        #expect(m.lines.count >= 3)
        var expectedStart = 0
        for line in m.lines {
            #expect(line.start == expectedStart)
            #expect(line.width <= 120.0 + 1e-6, "\(line.width) fits 120")
            expectedStart = line.end
        }
        #expect(m.lines.last?.end == text.utf16.count)
        #expect(m.width <= 120.0 + 1e-6)
        #expect(one(text).lines.count == 1)
    }

    @Test func offsetsAreUtf16() {
        let m = one("🙂 ok\nb")
        #expect(m.lines.count == 2)
        #expect(m.lines[0].end == 5)  // the emoji is two UTF-16 units
        #expect(m.lines[1].start == 6)
    }

    @Test func aBiggerTextSizeMeasuresWiderAndChangesTheFingerprint() {
        let big = CoreTextMeasurer(font: .system, contentSizeCategory: .accessibilityExtraExtraExtraLarge, locale: Locale(identifier: "en_US"))
        #expect(big.fontScale > 2.0)
        #expect(measurer.fontScale == 1.0)
        let a = measurer.measure([TextRequest("Diamond", size: 14.0)])[0]
        let b = big.measure([TextRequest("Diamond", size: 14.0)])[0]
        // SF Pro's tracking tightens at larger sizes, so the growth is a little under the scale.
        #expect(b.width > a.width * big.fontScale * 0.8 && b.width < a.width * big.fontScale * 1.05)
        #expect(measurer.fingerprint != big.fingerprint)
        let german = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: Locale(identifier: "de_DE"))
        #expect(measurer.fingerprint != german.fingerprint)
        let named = CoreTextMeasurer(font: .named("Courier"), contentSizeCategory: .large, locale: Locale(identifier: "en_US"))
        #expect(measurer.fingerprint != named.fingerprint)
    }

    @Test func isSafeToCallFromManyThreadsAtOnce() {
        let batch = (0..<50).map { TextRequest("Label number \($0) with some words", size: 14.0, maxWidth: 120.0) }
        let expected = measurer.measure(batch)
        let results = OSAllocatedUnfairLock(initialState: [[TextMeasurement]](repeating: [], count: 8))
        let m = measurer
        DispatchQueue.concurrentPerform(iterations: 8) { i in
            let r = m.measure(batch)
            results.withLock { $0[i] = r }
        }
        for r in results.withLock({ $0 }) { #expect(r == expected) }
    }

    private func width(_ request: TextRequest) -> Double { measurer.measure([request])[0].width }

    /// `text`'s width at 14 pt in `base`, with `font` on `range` when given, measured directly.
    private func expected(_ text: String, _ base: UIFont, _ range: NSRange? = nil, _ font: UIFont? = nil) -> Double {
        let string = NSMutableAttributedString(string: text, attributes: [.font: base])
        if let range, let font { string.addAttribute(.font, value: font, range: range) }
        let line = CTLineCreateWithAttributedString(string)
        return Double(CTLineGetTypographicBounds(line, nil, nil, nil))
    }

    @Test func weightAndSpansUseTheirFonts() {
        // Bold need not be wider in every system font, so compare with the fonts measured directly.
        let text = "Bold and code"
        let regular = UIFont.systemFont(ofSize: 14)
        let bold = UIFont.systemFont(ofSize: 14, weight: .bold)
        let code = UIFont.monospacedSystemFont(ofSize: 14, weight: .regular)
        #expect(abs(width(TextRequest(text, size: 14)) - expected(text, regular)) < 0.01)
        #expect(abs(width(TextRequest(text, size: 14, weight: 700)) - expected(text, bold)) < 0.01)
        let oneBold = width(TextRequest(text, size: 14, spans: [TextSpan(0, 4, TextStyle(weight: 700))]))
        #expect(abs(oneBold - expected(text, regular, NSRange(location: 0, length: 4), bold)) < 0.01)
        let oneCode = width(TextRequest(text, size: 14, spans: [TextSpan(9, 13, TextStyle(weight: 400, italic: false, role: .monospace))]))
        #expect(abs(oneCode - expected(text, regular, NSRange(location: 9, length: 4), code)) < 0.01)
        // A weight-400 span inside a bold request is regular again.
        #expect(abs(width(TextRequest(text, size: 14, weight: 700, spans: [TextSpan(0, 13, TextStyle())])) - expected(text, regular)) < 0.01)
        // Monospace: narrow letters get a full cell.
        let mono = TextStyle(weight: 400, italic: false, role: .monospace)
        #expect(width(TextRequest("iiii", size: 14, spans: [TextSpan(0, 4, mono)])) > width(TextRequest("iiii", size: 14)) * 1.3)
        let italic = measurer.ctFont(size: 14, style: TextStyle(weight: 400, italic: true))
        #expect(CTFontGetSymbolicTraits(italic).contains(.traitItalic))
        #expect(CoreTextMeasurer.uiWeight(700) == .bold && CoreTextMeasurer.uiWeight(599) == .semibold && CoreTextMeasurer.uiWeight(400) == .regular)
    }

    @Test func styledSpansWrapByTheirOwnWidths() {
        let text = "iiii iiii iiii"
        let fits = one(text).width + 1.0
        #expect(measurer.measure([TextRequest(text, size: 14, maxWidth: fits)])[0].lines.count == 1)
        let mono = TextStyle(weight: 400, italic: false, role: .monospace)
        let m = measurer.measure([TextRequest(text, size: 14, maxWidth: fits, spans: [TextSpan(5, 14, mono)])])[0]
        #expect(m.lines.count > 1)
    }

    @Test func linesReportTheirParagraphDirection() {
        func rtl(_ text: String, _ direction: TextDirection = .auto, maxWidth: Double = .infinity) -> [Bool] {
            measurer.measure([TextRequest(text, size: 14, maxWidth: maxWidth, direction: direction)])[0].lines.map(\.rtl)
        }

        #expect(rtl("שלום עולם") == [true])
        #expect(rtl("123 مرحبا") == [true])
        #expect(rtl("abc שלום") == [false])
        #expect(rtl("abc\nשלום") == [false, true])
        #expect(rtl("abc", .rtl) == [true])
        #expect(rtl("שלום", .ltr) == [false])
        let wrapped = rtl("שלום עולם abc def ghi", maxWidth: 50)
        #expect(wrapped.count > 1 && wrapped.allSatisfy { $0 }, "\(wrapped)")
        // Strong characters that are not letters count: the marks, and digits of scripts with strong
        // classes. An isolate's contents do not; U+2028 breaks the line but not the bidi paragraph.
        #expect(rtl("\u{200F}abc") == [true])
        #expect(rtl("\u{200E}שלום") == [false])
        #expect(rtl("\u{061C}abc") == [true])
        #expect(rtl("\u{0966}שלום") == [false])
        #expect(rtl("\u{2067}שלום\u{2069} abc") == [false])
        #expect(rtl("abc\u{2028}שלום") == [false, false])
        #expect(rtl("שלום\u{2028}abc") == [true, true])
        #expect(rtl("abc\r\nשלום\u{2029}abc") == [false, true, false])
        // A line's width does not depend on its direction.
        let ltr = width(TextRequest("abc def", size: 14, direction: .ltr))
        #expect(abs(ltr - width(TextRequest("abc def", size: 14, direction: .rtl))) < 0.5)
    }

    @Test func breakWidthsWhenAsked() throws {
        #expect(one("Start the process").breaks == nil)
        let m = measurer.measure([TextRequest("Start the process", size: 14, reportBreaks: true)])[0]
        let breaks = try #require(m.breaks)
        #expect(breaks.map(\.offset) == [6, 10, 17])
        #expect(breaks.map(\.forced) == [false, false, true])
        try #require(breaks.count == 3)
        #expect(breaks[0].trailingSpace > 0 && breaks[1].trailingSpace > 0)
        #expect(abs(breaks[2].trailingSpace) < 0.01)
        #expect(breaks[0].widthBefore < breaks[1].widthBefore && breaks[1].widthBefore < breaks[2].widthBefore)
        #expect(abs(m.width - breaks[2].widthBefore) < 0.01)

        let paragraphs = try #require(measurer.measure([TextRequest("ab\n\ncd", size: 14, reportBreaks: true)])[0].breaks)
        #expect(paragraphs.map(\.offset) == [2, 3, 6])
        #expect(paragraphs.map(\.forced) == [true, true, true])
        try #require(paragraphs.count == 3)
        #expect(paragraphs[1].widthBefore == 0)
        #expect(abs(paragraphs[0].widthBefore - paragraphs[2].widthBefore) < 1.0)
    }

    @Test func breakWidthsRewrapLikeTheTypesetter() throws {
        let text = "A node label that is long enough to wrap onto more lines"
        for maxWidth in [60.0, 90.0, 120.0, 200.0] {
            let m = measurer.measure([TextRequest(text, size: 14, maxWidth: maxWidth, reportBreaks: true)])[0]
            // Greedy fill over the breaks, the first segment of a line always taken.
            var ends: [Int] = []
            var lineStartWidth = 0.0
            var current: Break?
            for b in try #require(m.breaks) {
                if let c = current, b.widthBefore - lineStartWidth > maxWidth + 0.01 {
                    ends.append(c.offset)
                    lineStartWidth = c.widthBefore + c.trailingSpace
                }
                current = b
            }
            ends.append(text.utf16.count)
            #expect(m.lines.map(\.end) == ends, "at \(maxWidth)")
        }
    }
}
#endif
