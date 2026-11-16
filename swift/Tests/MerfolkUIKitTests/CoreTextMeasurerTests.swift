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
}
#endif
