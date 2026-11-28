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
        let runs = request.styleRuns()
        let rtl = Self.paragraphDirections(request.text, request.direction)
        var wrapWidth = request.maxWidth
        if !request.breakWords && wrapWidth != .infinity {
            // No word is split: the text wraps at its widest word when that is wider.
            let widest = breakText(request, runs, rtl, .infinity).widestWord()
            if widest > wrapWidth { wrapWidth = widest }
        }
        let breaker = breakText(request, runs, rtl, wrapWidth)

        let lines = breaker.lines
        var width = 0.0
        var overflowed = false
        for line in lines {
            if line.width > width { width = line.width }
            if line.width > request.maxWidth { overflowed = true }
        }
        let height = Double(lines.count) * 1.25 * request.size
        return TextMeasurement(width: width, height: height, lines: lines, overflowed: overflowed, breaks: breaker.breaks())
    }

    /// `request`'s text broken into lines at `wrapWidth`.
    private func breakText(_ request: TextRequest, _ runs: [TextSpan], _ rtl: [Bool], _ wrapWidth: Double) -> LineBreaker {
        // parity: advanceUnits is an Int.
        let hyphenUnits = Int64(Self.advanceUnits(Self.hyphen, weight: request.weight, monospace: false))
        var breaker = LineBreaker(size: request.size, maxWidth: wrapWidth, reportBreaks: request.reportBreaks, hyphenUnits: hyphenUnits)
        var paragraph = 0
        breaker.startParagraph(0, rtl: rtl.first ?? false)
        var run = 0
        var offset = 0
        for unicodeScalar in request.text.unicodeScalars {
            let scalar = Int(unicodeScalar.value)
            let end = offset + (scalar > 0xFFFF ? 2 : 1)
            if scalar == Self.newline {
                breaker.endParagraph()
                paragraph += 1
                breaker.startParagraph(end, rtl: paragraph < rtl.count ? rtl[paragraph] : false)
            } else {
                // The runs cover the text, and a scalar takes the style of its first unit.
                while run + 1 < runs.count && runs[run].end <= offset { run += 1 }
                let style = run < runs.count ? runs[run].style : TextStyle(weight: request.weight)
                breaker.add(scalar, end: end, weight: style.weight, monospace: style.role == .monospace)
            }
            offset = end
        }
        breaker.endParagraph()
        return breaker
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

    /// Not strong in either direction: ASCII and Latin-1 punctuation, digits and symbols, combining
    /// marks, Arabic digits, general punctuation and symbols, CJK punctuation, variation selectors,
    /// fullwidth punctuation and digits, emoji. A small table, not the Unicode bidi classes
    /// (`conformance/README.md`, test measurer choice 15).
    static func isNeutral(_ scalar: Int) -> Bool {
        (0x0000...0x0040).contains(scalar) || (0x005B...0x0060).contains(scalar) || (0x007B...0x00A9).contains(scalar)
            || (0x00AB...0x00B4).contains(scalar) || (0x00B6...0x00B9).contains(scalar) || (0x00BB...0x00BF).contains(scalar)
            || scalar == 0x00D7 || scalar == 0x00F7 || (0x0300...0x036F).contains(scalar) || (0x0660...0x0669).contains(scalar)
            || (0x06F0...0x06F9).contains(scalar) || (0x2000...0x200D).contains(scalar) || (0x2010...0x2BFF).contains(scalar)
            || (0x3000...0x303F).contains(scalar) || (0xFE00...0xFE6F).contains(scalar) || scalar == 0xFEFF
            || (0xFF00...0xFF20).contains(scalar) || (0xFF3B...0xFF40).contains(scalar) || (0xFF5B...0xFF65).contains(scalar)
            || (0x1F000...0x1FAFF).contains(scalar)
    }

    /// Strong right to left, unless ``isNeutral(_:)``: Hebrew, Arabic, Syriac, Thaana, NKo, Samaritan,
    /// Mandaic and the Arabic extensions (U+0590–U+08FF), the right-to-left mark, the Hebrew and
    /// Arabic presentation forms, and the right-to-left blocks of plane 1 (U+10800–U+10FFF, U+1E800–U+1EFFF).
    /// Every other scalar that is not neutral is strong left to right.
    static func isStrongRtl(_ scalar: Int) -> Bool {
        (0x0590...0x08FF).contains(scalar) || scalar == 0x200F || (0xFB1D...0xFDFF).contains(scalar)
            || (0xFE70...0xFEFE).contains(scalar) || (0x10800...0x10FFF).contains(scalar) || (0x1E800...0x1EFFF).contains(scalar)
    }

    /// Whether each paragraph (text between `\n`s) runs right to left: `direction`, or for `.auto`
    /// its first strong character, left to right when it has none.
    static func paragraphDirections(_ text: String, _ direction: TextDirection) -> [Bool] {
        var result: [Bool] = []
        var found = false
        var rtl = false
        for unicodeScalar in text.unicodeScalars {
            let scalar = Int(unicodeScalar.value)
            if scalar == newline {
                result.append(resolve(direction, rtl))
                found = false
                rtl = false
            } else if !found && !isNeutral(scalar) {
                found = true
                rtl = isStrongRtl(scalar)
            }
        }
        result.append(resolve(direction, rtl))
        return result
    }

    private static func resolve(_ direction: TextDirection, _ firstStrongRtl: Bool) -> Bool {
        switch direction {
        case .ltr: false
        case .rtl: true
        case .auto: firstStrongRtl
        }
    }
}

/// Splits a paragraph into segments at break opportunities, then fills lines greedily.
/// Offsets are UTF-16; widths are kept as 64-bit integer units until a line or break is closed.
private struct LineBreaker {
    private let size: Double
    private let maxWidth: Double
    private let reportBreaks: Bool
    private let hyphenUnits: Int64
    private(set) var lines: [Line] = []

    // The segment being built: text since the last break opportunity.
    private var segmentStart = 0
    private var segmentEnd = 0
    private var segmentUnits: Int64 = 0
    private var segmentTrailingSpaceUnits: Int64 = 0
    private var segmentAllSpaces = true
    private var segmentEndsWithSpace = false

    // The segment's scalars, for breaking a word too wide for a line of its own: where each ends,
    // its units and whether it is zero width; and the widest word so far, without trailing spaces.
    private var scalarEnds: [Int] = []
    private var scalarUnits: [Int64] = []
    private var scalarZeroWidth: [Bool] = []
    private var segmentWordScalars = 0
    private var widestWordUnits: Int64 = 0

    // The line being filled.
    private var lineStart = 0
    private var lineEnd = 0
    private var lineUnits: Int64 = 0
    private var lineTrailingSpaceUnits: Int64 = 0
    private var lineEmpty = true

    // The paragraph: its direction, and for breaks the units since its start.
    private var paragraphRtl = false
    private var paragraphUnits: Int64 = 0
    private var paragraphTrailingSpaceUnits: Int64 = 0
    private var paragraphFirstBreak = 0
    private var pending: [PendingBreak] = []

    private struct PendingBreak {
        let offset: Int
        let units: Int64
        let trailingSpaceUnits: Int64
        var forced: Bool
    }

    init(size: Double, maxWidth: Double, reportBreaks: Bool, hyphenUnits: Int64) {
        self.size = size
        self.maxWidth = maxWidth
        self.reportBreaks = reportBreaks
        self.hyphenUnits = hyphenUnits
    }

    mutating func startParagraph(_ start: Int, rtl: Bool) {
        segmentStart = start
        segmentEnd = start
        lineStart = start
        lineEnd = start
        paragraphRtl = rtl
        paragraphUnits = 0
        paragraphTrailingSpaceUnits = 0
        paragraphFirstBreak = pending.count
    }

    /// Adds one scalar that ends at UTF-16 offset `end`, in `weight` and the monospace font if `monospace`.
    mutating func add(_ scalar: Int, end: Int, weight: Int, monospace: Bool) {
        // parity: advanceUnits is an Int.
        let units = Int64(TestTextMeasurer.advanceUnits(scalar, weight: weight, monospace: monospace))
        let wide = TestTextMeasurer.isWide(scalar)
        let space = scalar == TestTextMeasurer.space
        // Break before a wide scalar, and after a run of spaces.
        if segmentEnd > segmentStart && (wide || (!space && segmentEndsWithSpace)) { closeSegment() }
        segmentEnd = end
        segmentUnits += units
        scalarEnds.append(end)
        scalarUnits.append(units)
        scalarZeroWidth.append(TestTextMeasurer.isZeroWidth(scalar))
        if space {
            segmentTrailingSpaceUnits += units
        } else {
            segmentTrailingSpaceUnits = 0
            segmentAllSpaces = false
            segmentWordScalars = scalarEnds.count
        }
        segmentEndsWithSpace = space
        // Break after a wide scalar, and after a hyphen.
        if wide || scalar == TestTextMeasurer.hyphen { closeSegment() }
    }

    mutating func endParagraph() {
        closeSegment()
        closeLine()
        if !reportBreaks { return }
        // The paragraph's last break is its end; an empty paragraph has only that.
        if pending.count > paragraphFirstBreak {
            pending[pending.count - 1].forced = true
        } else {
            pending.append(PendingBreak(offset: segmentEnd, units: 0, trailingSpaceUnits: 0, forced: true))
        }
    }

    /// The break opportunities, or nil when the request did not ask for them.
    func breaks() -> [Break]? {
        if !reportBreaks { return nil }
        var result: [Break] = []
        result.reserveCapacity(pending.count)
        for b in pending {
            result.append(Break(offset: b.offset, widthBefore: width(b.units), trailingSpace: width(b.trailingSpaceUnits), forced: b.forced))
        }
        return result
    }

    /// The width of the widest word (a segment without its trailing spaces) seen.
    func widestWord() -> Double { width(widestWordUnits) }

    private mutating func closeSegment() {
        if segmentEnd == segmentStart { return }
        if segmentUnits - segmentTrailingSpaceUnits > widestWordUnits { widestWordUnits = segmentUnits - segmentTrailingSpaceUnits }
        // A segment of only spaces always hangs at the end of the line it follows.
        if !lineEmpty && !segmentAllSpaces {
            let units = lineUnits + segmentUnits
            if width(units - segmentTrailingSpaceUnits) > maxWidth { closeLine() }
        }
        if lineEmpty && !segmentAllSpaces && width(segmentUnits - segmentTrailingSpaceUnits) > maxWidth {
            breakWord()
        } else {
            lineUnits += segmentUnits
            lineTrailingSpaceUnits = segmentAllSpaces ? lineTrailingSpaceUnits + segmentUnits : segmentTrailingSpaceUnits
        }
        lineEnd = segmentEnd
        lineEmpty = false
        if reportBreaks { addBreak() }

        segmentStart = segmentEnd
        segmentUnits = 0
        segmentTrailingSpaceUnits = 0
        segmentAllSpaces = true
        segmentEndsWithSpace = false
        scalarEnds.removeAll(keepingCapacity: true)
        scalarUnits.removeAll(keepingCapacity: true)
        scalarZeroWidth.removeAll(keepingCapacity: true)
        segmentWordScalars = 0
    }

    /// Breaks the segment being closed, a word wider than `maxWidth` on an empty line, as Mermaid's
    /// `breakString` does: scalars are taken one at a time, and a piece ends after the scalar that
    /// brings its width to at least `maxWidth` (zero-width scalars after it stay with it). Every piece
    /// but the last is a line of its own ending in a hyphen; the last, with the segment's trailing
    /// spaces, is the line being filled.
    private mutating func breakWord() {
        var pieceUnits: Int64 = 0
        var k = 0
        while k < segmentWordScalars {
            pieceUnits += scalarUnits[k]
            if width(pieceUnits) >= maxWidth {
                while k + 1 < segmentWordScalars && scalarZeroWidth[k + 1] {
                    k += 1
                    pieceUnits += scalarUnits[k]
                }
                if k + 1 < segmentWordScalars {
                    lineEnd = scalarEnds[k]
                    lineUnits = pieceUnits + hyphenUnits
                    lineTrailingSpaceUnits = 0
                    closeLine(hyphen: true)
                    pieceUnits = 0
                }
            }
            k += 1
        }
        lineUnits = pieceUnits + segmentTrailingSpaceUnits
        lineTrailingSpaceUnits = segmentTrailingSpaceUnits
    }

    /// The break at the end of the segment being closed. Spaces never start a line, so a segment of
    /// only spaces moves the break before it (if any in this paragraph) to its end.
    private mutating func addBreak() {
        let units = paragraphUnits + segmentUnits
        let trailing = segmentAllSpaces ? paragraphTrailingSpaceUnits + segmentUnits : segmentTrailingSpaceUnits
        if segmentAllSpaces && pending.count > paragraphFirstBreak { pending.removeLast() }
        pending.append(PendingBreak(offset: segmentEnd, units: units - trailing, trailingSpaceUnits: trailing, forced: false))
        paragraphUnits = units
        paragraphTrailingSpaceUnits = trailing
    }

    private mutating func closeLine(hyphen: Bool = false) {
        let index = lines.count
        let baseline = Double(index) * 1.25 * size + 0.8 * size
        lines.append(Line(
            start: lineStart, end: lineEnd, width: width(lineUnits - lineTrailingSpaceUnits),
            ascent: 0.8 * size, descent: 0.2 * size, baseline: baseline, rtl: paragraphRtl, hyphen: hyphen
        ))
        lineStart = lineEnd
        lineUnits = 0
        lineTrailingSpaceUnits = 0
        lineEmpty = true
    }

    private func width(_ units: Int64) -> Double { Double(units) * size / 1000.0 }
}
