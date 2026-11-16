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
}
