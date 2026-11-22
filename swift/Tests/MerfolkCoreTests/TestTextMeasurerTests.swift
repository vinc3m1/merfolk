import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../TestTextMeasurerTest.kt.
struct TestTextMeasurerTests {
    private let measurer = TestTextMeasurer()

    private func measure(_ text: String, size: Double = 10, maxWidth: Double = .infinity) -> TextMeasurement {
        measurer.measure(TextRequest(text, size: size, maxWidth: maxWidth))
    }

    /// The parts of a line that vary between cases.
    private struct Span: Equatable {
        let start: Int
        let end: Int
        let width: Double
        init(_ start: Int, _ end: Int, _ width: Double) {
            self.start = start
            self.end = end
            self.width = width
        }
    }

    private func spans(_ measurement: TextMeasurement) -> [Span] {
        measurement.lines.map { Span($0.start, $0.end, $0.width) }
    }

    @Test func fingerprint() {
        #expect(measurer.fingerprint == "merfolk-test-1")
    }

    @Test func advanceUnits() {
        func units(_ scalar: Int, weight: Int = 400, monospace: Bool = false) -> Int {
            TestTextMeasurer.advanceUnits(scalar, weight: weight, monospace: monospace)
        }
        let a = Int(("a" as Unicode.Scalar).value)
        let hyphen = Int(("-" as Unicode.Scalar).value)

        #expect(units(0x20) == 300)
        #expect(units(a) == 600)
        #expect(units(hyphen) == 600)
        for zero in [0x0300, 0x0301, 0x036F, 0x200B, 0x200C, 0x200D, 0xFE0F] {
            #expect(units(zero) == 0, "U+\(String(zero, radix: 16, uppercase: true))")
        }
        for wide in [
            0x1100, 0x115F, 0x2E80, 0x4E2D, 0xA4CF, 0xAC00, 0xD55C, 0xD7A3, 0xF900, 0xFAFF, 0xFF00, 0xFF60,
            0x1F300, 0x1F600, 0x1FAFF,
        ] {
            #expect(units(wide) == 1000, "U+\(String(wide, radix: 16, uppercase: true))")
        }
        for normal in [0x02FF, 0x0370, 0x10FF, 0x1160, 0x2E7F, 0xA4D0, 0xD7A4, 0xFE0E, 0xFF61, 0x1F2FF, 0x1FB00] {
            #expect(units(normal) == 600, "U+\(String(normal, radix: 16, uppercase: true))")
        }
        // Bold: times 11, integer-divided by 10.
        #expect(units(0x20, weight: 600) == 330)
        #expect(units(a, weight: 700) == 660)
        #expect(units(0x4E2D, weight: 600) == 1100)
        #expect(units(0x0301, weight: 600) == 0)
        #expect(units(a, weight: 599) == 600)
        // Monospace: 600 for every scalar that is not zero-width; bold applies after.
        #expect(units(0x20, monospace: true) == 600)
        #expect(units(0x4E2D, monospace: true) == 600)
        #expect(units(0x200B, monospace: true) == 0)
        #expect(units(0x20, weight: 600, monospace: true) == 660)
    }

    @Test func emptyTextIsOneEmptyLine() {
        let m = measure("")
        #expect(spans(m) == [Span(0, 0, 0)])
        #expect(m.width == 0)
        #expect(m.height == 12.5)
        #expect(m.overflowed == false)
    }

    @Test func singleLineMetrics() {
        let m = measure("abc")
        #expect(m.lines == [Line(start: 0, end: 3, width: 18, ascent: 8, descent: 2, baseline: 8)])
        #expect(m == TextMeasurement(width: 18, height: 12.5, lines: m.lines, overflowed: false))
    }

    @Test func widthIsOneMultiplyThenOneDivide() {
        #expect(measure("abc", size: 13).width == 23.4)
        #expect(measure("abc", size: 13).width == 1800.0 * 13.0 / 1000.0)
        let m = measure("a\nb", size: 14)
        #expect(m.lines[0].ascent == 0.8 * 14.0)
        #expect(m.lines[0].descent == 0.2 * 14.0)
        #expect(m.lines[1].baseline == 1.0 * 1.25 * 14.0 + 0.8 * 14.0)
        #expect(m.height == 2.0 * 1.25 * 14.0)
    }

    @Test func wrapsAfterSpaces() {
        let m = measure("aaa bbb", maxWidth: 30)
        #expect(spans(m) == [Span(0, 4, 18), Span(4, 7, 18)])
        #expect(m.lines.map(\.baseline) == [8, 20.5])
        #expect(m.height == 25)
        #expect(m.overflowed == false)
    }

    @Test func widthEqualToMaxWidthFits() {
        #expect(spans(measure("aa bb", maxWidth: 27)) == [Span(0, 5, 27)])
        #expect(spans(measure("aa bb", maxWidth: 26.9)) == [Span(0, 3, 12), Span(3, 5, 12)])
    }

    @Test func trailingSpacesAreNotCounted() {
        let m = measure("ab   ")
        #expect(spans(m) == [Span(0, 5, 12)])
    }

    @Test func leadingSpacesAreCounted() {
        #expect(spans(measure("  ab")) == [Span(0, 4, 18)])
    }

    @Test func newlineForcesBreak() {
        #expect(spans(measure("a\nb")) == [Span(0, 1, 6), Span(2, 3, 6)])
        #expect(spans(measure("a\n")) == [Span(0, 1, 6), Span(2, 2, 0)])
        #expect(spans(measure("\n")) == [Span(0, 0, 0), Span(1, 1, 0)])
    }

    @Test func breaksAfterHyphen() {
        let m = measure("well-known", maxWidth: 40)
        #expect(spans(m) == [Span(0, 5, 30), Span(5, 10, 30)])
    }

    @Test func overlongSegmentOverflows() {
        let m = measure("abcdefgh", maxWidth: 20)
        #expect(spans(m) == [Span(0, 8, 48)])
        #expect(m.overflowed == true)
        let n = measure("ab abcdefgh ab", maxWidth: 20)
        #expect(spans(n) == [Span(0, 3, 12), Span(3, 12, 48), Span(12, 14, 12)])
        #expect(n.width == 48)
        #expect(n.overflowed == true)
    }

    @Test func breaksAroundWideScalars() {
        let m = measure("中文字", maxWidth: 25)
        #expect(spans(m) == [Span(0, 2, 20), Span(2, 3, 10)])
        #expect(spans(measure("ab中cd", maxWidth: 15)) == [Span(0, 2, 12), Span(2, 3, 10), Span(3, 5, 12)])
    }

    @Test func spacesHangAfterAnOverflowingLine() {
        let m = measure("中 x", maxWidth: 5)
        #expect(spans(m) == [Span(0, 2, 10), Span(2, 3, 6)])
        #expect(m.overflowed == true)
    }

    @Test func offsetsAreUtf16() {
        // U+1F600 is two UTF-16 units and one wide scalar.
        #expect(spans(measure("a\u{1F600}b")) == [Span(0, 4, 22)])
        // A combining mark adds no width.
        #expect(spans(measure("e\u{0301}")) == [Span(0, 2, 6)])
    }

    @Test func batchKeepsOrder() {
        let batch = [TextRequest("abc", size: 10), TextRequest("a", size: 20), TextRequest("", size: 10)]
        #expect(measurer.measure(batch).map(\.width) == [18, 12, 0])
    }

    /// A run as (start, end, style), for comparing.
    private struct Run: Equatable {
        let start: Int
        let end: Int
        let style: TextStyle
        init(_ start: Int, _ end: Int, _ style: TextStyle) {
            self.start = start
            self.end = end
            self.style = style
        }
    }

    @Test func styleRunsCoverTheText() {
        let bold = TextStyle(weight: 700)
        let mono = TextStyle(weight: 400, italic: false, role: .monospace)
        func runs(_ text: String, _ spans: [TextSpan], weight: Int = 400) -> [Run] {
            TextSpan.styleRuns(text, weight: weight, spans: spans).map { Run($0.start, $0.end, $0.style) }
        }

        #expect(runs("", [TextSpan(0, 1, bold)]) == [])
        #expect(runs("abc", []) == [Run(0, 3, TextStyle())])
        #expect(runs("abc", [], weight: 700) == [Run(0, 3, TextStyle(weight: 700))])
        #expect(runs("abc", [TextSpan(1, 2, bold)]) == [Run(0, 1, TextStyle()), Run(1, 2, bold), Run(2, 3, TextStyle())])
        // Later spans win; equal neighbours merge; offsets are clamped; an empty or reversed span does nothing.
        #expect(runs("abcdef", [TextSpan(0, 4, bold), TextSpan(2, 6, mono)]) == [Run(0, 2, bold), Run(2, 6, mono)])
        #expect(runs("abc", [TextSpan(-1, 2, bold), TextSpan(2, 9, bold), TextSpan(2, 1, mono)]) == [Run(0, 3, bold)])
        // A scalar takes the style of its first unit.
        #expect(runs("a\u{1F600}b", [TextSpan(2, 4, bold)]) == [Run(0, 3, TextStyle()), Run(3, 4, bold)])
        #expect(
            runs("a\u{1F600}b", [TextSpan(1, 2, bold)]) == [Run(0, 1, TextStyle()), Run(1, 3, bold), Run(3, 4, TextStyle())]
        )
    }

    @Test func spansChangeAdvances() {
        let bold = TextStyle(weight: 700)
        #expect(measurer.measure(TextRequest("abcdefghij", size: 10, weight: 700)).width == 66)
        #expect(measurer.measure(TextRequest("abcdefghij", size: 10, weight: 599)).width == 60)
        #expect(measurer.measure(TextRequest("abc", size: 10, spans: [TextSpan(1, 2, bold)])).width == 18.6)
        #expect(measurer.measure(TextRequest("abc", size: 10, spans: [TextSpan(0, 3, TextStyle(weight: 400, italic: true))])).width == 18)
        let mono = TextStyle(weight: 400, italic: false, role: .monospace)
        #expect(measurer.measure(TextRequest("a \u{4E2D}b", size: 10, spans: [TextSpan(0, 4, mono)])).width == 24)
    }

    @Test func weightsAreClamped() {
        #expect([-5, 0, 1, 400, 1000, 5000].map { TextStyle(weight: $0).weight } == [1, 1, 1, 400, 1000, 1000])
        #expect([Int.min, Int.max].map { TextRequest("a", size: 10, weight: $0).weight } == [1, 1000])
        // Clamping never changes which side of 600 a weight is on.
        #expect(measurer.measure(TextRequest("abcdefghij", size: 10, weight: 5000)).width == 66)
        #expect(measurer.measure(TextRequest("abcdefghij", size: 10, spans: [TextSpan(0, 10, TextStyle(weight: -5))])).width == 60)
    }

    /// Many overlapping spans resolve as a unit-by-unit "later span wins" would, and fast.
    @Test func manySpansResolveLaterFirst() {
        let styles = [TextStyle(), TextStyle(weight: 700), TextStyle(weight: 400, italic: true), TextStyle(weight: 400, italic: false, role: .monospace)]
        var seed: UInt64 = 7
        func next(_ bound: Int) -> Int {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            return Int((seed >> 33) % UInt64(bound))
        }
        for c in 0..<200 {
            let text = String(repeating: "ab\u{1F600}c d", count: 1 + next(4))
            let units = Array(text.utf16)
            let n = units.count
            var spans: [TextSpan] = []
            for _ in 0..<next(8) {
                let start = next(n + 2) - 1
                let end = next(n + 2) - 1
                spans.append(TextSpan(start, end, styles[next(styles.count)]))
            }
            var expected = [TextStyle](repeating: TextStyle(), count: n)
            for span in spans {
                for i in stride(from: max(span.start, 0), to: min(span.end, n), by: 1) { expected[i] = span.style }
            }
            for i in stride(from: 1, to: n, by: 1) where UTF16.isTrailSurrogate(units[i]) { expected[i] = expected[i - 1] }
            var actual = [TextStyle](repeating: TextStyle(), count: n)
            for run in TextSpan.styleRuns(text, weight: 400, spans: spans) {
                for i in run.start..<run.end { actual[i] = run.style }
            }
            #expect(actual == expected, "case \(c)")
        }
        // 20 000 spans over a 20 000-unit label: linear, not 400 million steps.
        let long = String(repeating: "a", count: 20_000)
        let all = (0..<20_000).map { TextSpan(0, 20_000, styles[1 + $0 % 3]) }
        #expect(TextSpan.styleRuns(long, weight: 400, spans: all) == [TextSpan(0, 20_000, styles[1 + 19_999 % 3])])
    }

    @Test func strongDirectionTable() {
        let rtl = [
            0x05D0, 0x0627, 0x0710, 0x0780, 0x07CA, 0x0800, 0x08FF, 0x200F, 0xFB1D, 0xFDFF, 0xFE70, 0xFEFE,
            0x10800, 0x10FFF, 0x1E800, 0x1E900, 0x1EFFF,
        ]
        for scalar in rtl {
            #expect(TestTextMeasurer.isStrongRtl(scalar) && !TestTextMeasurer.isNeutral(scalar), "U+\(String(scalar, radix: 16))")
        }
        let neutral = [
            0x20, 0x31, 0x40, 0x5B, 0x7B, 0xA0, 0xAB, 0xB6, 0xBB, 0xD7, 0xF7, 0x0301, 0x0661, 0x06F5, 0x200B, 0x2014,
            0x3001, 0xFE0F, 0xFEFF, 0xFF01, 0xFF3B, 0xFF5B, 0x1F600,
        ]
        for scalar in neutral { #expect(TestTextMeasurer.isNeutral(scalar), "U+\(String(scalar, radix: 16))") }
        let ltr = [0x41, 0x7A, 0xAA, 0xB5, 0xBA, 0xC0, 0xE9, 0x0370, 0x0915, 0x200E, 0x4E2D, 0xAC00, 0xFB00, 0xFF21, 0x10000, 0x1D400]
        for scalar in ltr {
            #expect(!(TestTextMeasurer.isNeutral(scalar) || TestTextMeasurer.isStrongRtl(scalar)), "U+\(String(scalar, radix: 16))")
        }
    }

    @Test func linesCarryTheirParagraphDirection() {
        func rtl(_ text: String, _ direction: TextDirection = .auto, maxWidth: Double = .infinity) -> [Bool] {
            measurer.measure(TextRequest(text, size: 10, maxWidth: maxWidth, direction: direction)).lines.map(\.rtl)
        }

        #expect(rtl("") == [false])
        #expect(rtl("שלום") == [true])
        #expect(rtl("12 (שלום) abc") == [true])
        #expect(rtl("abc שלום") == [false])
        #expect(rtl("a\nשלום\n1") == [false, true, false])
        #expect(rtl("שלום abcd", maxWidth: 30) == [true, true])
        #expect(rtl("a\nb", .rtl) == [true, true])
        #expect(rtl("שלום", .ltr) == [false])
    }

    @Test func breaksOnlyWhenAsked() {
        #expect(measure("a b").breaks == nil)
        let m = measurer.measure(TextRequest("a b", size: 10, reportBreaks: true))
        #expect(
            m.breaks == [
                Break(offset: 2, widthBefore: 6, trailingSpace: 3, forced: false), Break(offset: 3, widthBefore: 15, trailingSpace: 0, forced: true),
            ]
        )
    }

    /// Re-wraps by arithmetic from the breaks, as the planner will: the same greedy fill as the
    /// measurer, so it must give the measurer's own lines. Size 1000 keeps every width an integer.
    @Test func breaksRewrapToTheMeasuredLines() {
        let alphabet = ["a", "bb", " ", "  ", "-", "\u{4E2D}", "\n", "\u{E9}", "\u{1F600}", "\u{5E9}\u{5C1}"]
        var seed: UInt64 = 20261121
        func next(_ bound: Int) -> Int {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            return Int((seed >> 33) % UInt64(bound))
        }
        for c in 0..<300 {
            var text = ""
            for _ in 0..<next(12) { text += alphabet[next(alphabet.count)] }
            var styled: [TextSpan] = []
            let length = text.utf16.count
            for _ in 0..<next(3) {
                let start = next(length + 1)
                let weight = next(2) == 0 ? 700 : 400
                let role: FontRole = next(2) == 0 ? .monospace : .body
                styled.append(TextSpan(start, start + next(4), TextStyle(weight: weight, italic: false, role: role)))
            }
            let maxWidth = Double(next(8) * 500)
            let m = measurer.measure(TextRequest(text, size: 1000, maxWidth: maxWidth, spans: styled, reportBreaks: true))
            // A word wider than maxWidth widens the fill to it (TextRequest.breakWords false).
            let fill = max(maxWidth, LabelWrap.widestWord(m.breaks ?? []))
            #expect(rewrap(m.breaks ?? [], fill) == spans(m), "case \(c): \"\(text)\" at \(maxWidth)")
        }
    }

    /// Greedy fill over break widths: the first segment of a line is always taken.
    private func rewrap(_ breaks: [Break], _ maxWidth: Double) -> [Span] {
        var lines: [Span] = []
        var lineStart = 0
        var lineStartWidth = 0.0
        var current: Break?
        for b in breaks {
            if let c = current, b.widthBefore - lineStartWidth > maxWidth {
                lines.append(Span(lineStart, c.offset, c.widthBefore - lineStartWidth))
                lineStart = c.offset
                lineStartWidth = c.widthBefore + c.trailingSpace
            }
            current = b
            if b.forced {
                lines.append(Span(lineStart, b.offset, b.widthBefore - lineStartWidth))
                lineStart = b.offset + 1
                lineStartWidth = 0
                current = nil
            }
        }
        return lines
    }
}
