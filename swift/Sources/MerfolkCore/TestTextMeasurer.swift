/// The deterministic test measurer from section 4.1 of the native architecture doc, with the
/// clarifications in `conformance/README.md`. It gives bit-identical numbers in Kotlin and Swift:
/// advances are integers in 1/1000 em, and each width is one multiply and one divide at the end.
///
/// Port changes line by line to `TestTextMeasurer.kt`.
@_spi(Preview)
public struct TestTextMeasurer: TextMeasurer {
    public init() {}

    public var fingerprint: String { "merfolk-test-1" }

    public func measure(_ batch: [TextRequest]) -> [TextMeasurement] { batch.map { measure($0) } }

    /// Measures one request.
    public func measure(_ request: TextRequest) -> TextMeasurement {
        var breaker = LineBreaker(size: request.size, maxWidth: request.maxWidth)
        var offset = 0
        for unicodeScalar in request.text.unicodeScalars {
            let scalar = Int(unicodeScalar.value)
            let end = offset + (scalar > 0xFFFF ? 2 : 1)
            if scalar == Self.newline {
                breaker.endParagraph()
                breaker.startParagraph(end)
            } else {
                breaker.add(scalar, end: end)
            }
            offset = end
        }
        breaker.endParagraph()

        let lines = breaker.lines
        var width = 0.0
        var overflowed = false
        for line in lines {
            if line.width > width { width = line.width }
            if line.width > request.maxWidth { overflowed = true }
        }
        let height = Double(lines.count) * 1.25 * request.size
        return TextMeasurement(width: width, height: height, lines: lines, overflowed: overflowed)
    }

    static let space = 0x20
    static let hyphen = 0x2D
    static let newline = 0x0A

    /// Advance of one scalar in 1/1000 em. Bold is `weight >= 600`.
    static func advanceUnits(_ scalar: Int, weight: Int, monospace: Bool) -> Int {
        var units: Int
        if scalar == space {
            units = 300
        } else if isZeroWidth(scalar) {
            units = 0
        } else if isWide(scalar) {
            units = 1000
        } else {
            units = 600
        }
        if monospace && units != 0 { units = 600 }
        if weight >= 600 { units = units * 11 / 10 }
        return units
    }

    static func isZeroWidth(_ scalar: Int) -> Bool {
        (0x0300...0x036F).contains(scalar) || (0x200B...0x200D).contains(scalar) || scalar == 0xFE0F
    }

    /// The 1000-unit class. Breaks fall before and after each of these.
    static func isWide(_ scalar: Int) -> Bool {
        (0x1100...0x115F).contains(scalar) || (0x2E80...0xA4CF).contains(scalar) || (0xAC00...0xD7A3).contains(scalar)
            || (0xF900...0xFAFF).contains(scalar) || (0xFF00...0xFF60).contains(scalar)
            || (0x1F300...0x1FAFF).contains(scalar)
    }
}

/// Splits a paragraph into segments at break opportunities, then fills lines greedily.
/// Offsets are UTF-16; widths are kept as 64-bit integer units until a line is closed.
private struct LineBreaker {
    private let size: Double
    private let maxWidth: Double
    private(set) var lines: [Line] = []

    // The segment being built: text since the last break opportunity.
    private var segmentStart = 0
    private var segmentEnd = 0
    private var segmentUnits: Int64 = 0
    private var segmentTrailingSpaceUnits: Int64 = 0
    private var segmentAllSpaces = true
    private var segmentEndsWithSpace = false

    // The line being filled.
    private var lineStart = 0
    private var lineEnd = 0
    private var lineUnits: Int64 = 0
    private var lineTrailingSpaceUnits: Int64 = 0
    private var lineEmpty = true

    init(size: Double, maxWidth: Double) {
        self.size = size
        self.maxWidth = maxWidth
    }

    mutating func startParagraph(_ start: Int) {
        segmentStart = start
        segmentEnd = start
        lineStart = start
        lineEnd = start
    }

    /// Adds one scalar that ends at UTF-16 offset `end`.
    mutating func add(_ scalar: Int, end: Int) {
        let units = Int64(TestTextMeasurer.advanceUnits(scalar, weight: 400, monospace: false))
        let wide = TestTextMeasurer.isWide(scalar)
        let space = scalar == TestTextMeasurer.space
        // Break before a wide scalar, and after a run of spaces.
        if segmentEnd > segmentStart && (wide || (!space && segmentEndsWithSpace)) { closeSegment() }
        segmentEnd = end
        segmentUnits += units
        if space {
            segmentTrailingSpaceUnits += units
        } else {
            segmentTrailingSpaceUnits = 0
            segmentAllSpaces = false
        }
        segmentEndsWithSpace = space
        // Break after a wide scalar, and after a hyphen.
        if wide || scalar == TestTextMeasurer.hyphen { closeSegment() }
    }

    mutating func endParagraph() {
        closeSegment()
        closeLine()
    }

    private mutating func closeSegment() {
        if segmentEnd == segmentStart { return }
        // A segment of only spaces always hangs at the end of the line it follows.
        if !lineEmpty && !segmentAllSpaces {
            let units = lineUnits + segmentUnits
            if width(units - segmentTrailingSpaceUnits) > maxWidth { closeLine() }
        }
        lineUnits += segmentUnits
        lineTrailingSpaceUnits = segmentAllSpaces ? lineTrailingSpaceUnits + segmentUnits : segmentTrailingSpaceUnits
        lineEnd = segmentEnd
        lineEmpty = false

        segmentStart = segmentEnd
        segmentUnits = 0
        segmentTrailingSpaceUnits = 0
        segmentAllSpaces = true
        segmentEndsWithSpace = false
    }

    private mutating func closeLine() {
        let index = lines.count
        let baseline = Double(index) * 1.25 * size + 0.8 * size
        lines.append(Line(
            start: lineStart, end: lineEnd, width: width(lineUnits - lineTrailingSpaceUnits),
            ascent: 0.8 * size, descent: 0.2 * size, baseline: baseline
        ))
        lineStart = lineEnd
        lineUnits = 0
        lineTrailingSpaceUnits = 0
        lineEmpty = true
    }

    private func width(_ units: Int64) -> Double { Double(units) * size / 1000.0 }
}
