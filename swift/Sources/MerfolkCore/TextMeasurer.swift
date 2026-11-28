// The text-measurement contract (native architecture doc, section 4): preview tier.
// Port changes line by line to TextMeasurer.kt.

/// Measures label text for layout. The platform supplies one (CoreText on iOS); tests and the
/// conformance corpus use ``TestTextMeasurer``.
///
/// Implementations must be callable from any background thread.
@_spi(Preview)
public protocol TextMeasurer: Sendable {
    /// Identifies everything that changes the numbers: font set, OS version, text-size setting, locale.
    var fingerprint: String { get }

    /// Measures every request. The result has the same count and order as `batch`.
    func measure(_ batch: [TextRequest]) -> [TextMeasurement]
}

/// Which font family a run of text uses.
@_spi(Preview)
public enum FontRole: Hashable, Sendable {
    /// The label font.
    case body
    /// The platform's monospaced font, for code.
    case monospace
}

/// The base direction of a request's paragraphs.
@_spi(Preview)
public enum TextDirection: Hashable, Sendable {
    /// Each paragraph from its first strong character; left to right when it has none.
    case auto
    case ltr
    case rtl
}

/// How a run of text is drawn. The size belongs to the request.
@_spi(Preview)
public struct TextStyle: Hashable, Sendable {
    /// 100 to 900; 400 is regular, 700 bold. The test measurer treats 600 and up as bold.
    /// Clamped to 1 to 1000 (CSS's range; Android's `Typeface.create` throws outside 0 to 1000).
    public let weight: Int
    public let italic: Bool
    public let role: FontRole

    public init(weight: Int = 400, italic: Bool = false, role: FontRole = .body) {
        self.weight = clampWeight(weight)
        self.italic = italic
        self.role = role
    }
}

/// A styled range of a request's text, such as a bold word or a code span in a Markdown label.
///
/// Offsets are UTF-16, end exclusive. A span sets the whole style of its range; where spans overlap,
/// the later one wins. Offsets are clamped to the text, and a scalar takes the style of its first
/// UTF-16 unit, so any list of spans is valid. ``styleRuns(_:weight:spans:)`` resolves a list into
/// plain runs.
@_spi(Preview)
public struct TextSpan: Hashable, Sendable {
    public let start: Int
    public let end: Int
    public let style: TextStyle

    public init(_ start: Int, _ end: Int, _ style: TextStyle) {
        self.start = start
        self.end = end
        self.style = style
    }

    /// The style of every part of `text`: runs in order that cover it exactly, never empty, with
    /// neighbours of different styles. Text outside every span is regular body text of `weight`.
    /// Empty text has no runs.
    public static func styleRuns(_ text: String, weight: Int, spans: [TextSpan]) -> [TextSpan] {
        let units = Array(text.utf16)
        let n = units.count
        var runs: [TextSpan] = []
        if n == 0 { return runs }
        let base = TextStyle(weight: weight)
        if spans.isEmpty {
            runs.append(TextSpan(0, n, base))
            return runs
        }
        // The span that styles each UTF-16 unit, or -1 for the base style. Spans are applied
        // last first and each unit is set once, so the later span wins: next[i] is the first
        // unset unit at or after i (path halving keeps this near O(n + spans)).
        var owner = [Int](repeating: -1, count: n)
        var next = Array(0...n)
        for k in spans.indices.reversed() {
            let s = clamp(spans[k].start, n)
            let e = clamp(spans[k].end, n)
            var i = firstUnset(&next, s)
            while i < e {
                owner[i] = k
                next[i] = i + 1
                i = firstUnset(&next, i + 1)
            }
        }
        // A low surrogate after a high one belongs to the scalar that starts at the high one.
        for i in 1..<n where UTF16.isTrailSurrogate(units[i]) && UTF16.isLeadSurrogate(units[i - 1]) {
            owner[i] = owner[i - 1]
        }
        var runStart = 0
        var runStyle = owner[0] < 0 ? base : spans[owner[0]].style
        for i in 1...n {
            let style: TextStyle? = i == n ? nil : (owner[i] < 0 ? base : spans[owner[i]].style)
            if style != runStyle {
                runs.append(TextSpan(runStart, i, runStyle))
                runStart = i
                if let style { runStyle = style }
            }
        }
        return runs
    }

    private static func clamp(_ offset: Int, _ length: Int) -> Int { offset < 0 ? 0 : (offset > length ? length : offset) }

    /// The first unset unit at or after `i` in `next` (see ``styleRuns(_:weight:spans:)``), halving the path it walks.
    private static func firstUnset(_ next: inout [Int], _ i: Int) -> Int {
        var x = i
        while next[x] != x {
            next[x] = next[next[x]]
            x = next[x]
        }
        return x
    }
}

/// The label length limit (native architecture doc, section 10): a text longer than ``maxLength`` UTF-16
/// units is drawn as its first ``maxLength`` - 1 and ``marker`` (one unit fewer when that would split a
/// surrogate pair). Every ``TextRequest`` is cut so, and a Markdown label before it is lexed, so no label
/// costs the measurer, the layout or the lexer more than the limit. The model keeps the whole text, so
/// accessibility labels, ids and links do; the parse warns of each (`MF3011`).
enum LabelLength {
    static let maxLength = 2_000

    /// What ends a cut text.
    static let marker = "\u{2026}"

    /// Whether `text` is longer than the limit, reading no more of it than the limit and a unit.
    static func isLong(_ text: String) -> Bool {
        if text.utf8.count <= maxLength { return false }
        var n = 0
        for _ in text.utf16 {
            n += 1
            if n > maxLength { return true }
        }
        return false
    }

    /// The part of `units` a cut keeps: all of them when they are within the limit.
    static func head(_ units: [UInt16]) -> [UInt16] {
        if units.count <= maxLength { return units }
        var keep = maxLength - 1
        if UTF16.isLeadSurrogate(units[keep - 1]) && UTF16.isTrailSurrogate(units[keep]) { keep -= 1 }
        return Array(units[0..<keep])
    }

    /// `text` as drawn: cut, with ``marker``, when it is longer than the limit.
    static func cut(_ text: String) -> String {
        if !isLong(text) { return text }
        return utf16String(head(Array(text.utf16.prefix(maxLength + 1)))) + marker
    }
}

/// One piece of text to measure.
@_spi(Preview)
public struct TextRequest: Hashable, Sendable {
    /// The text, cut to its first 1,999 UTF-16 units and `…` when it is longer than 2,000 (the label
    /// length limit, native architecture doc, section 10), never inside a surrogate pair.
    public let text: String
    /// Font size in design points, before any font scaling.
    public let size: Double
    /// Wrap width; `.infinity` means no wrapping. Lines break only where a line may break (after
    /// spaces, and where the platform's line-break rules allow), never inside a word, except as
    /// `breakWords` says.
    public let maxWidth: Double
    /// The weight of text outside `spans`, clamped as ``TextStyle/weight`` is.
    public let weight: Int
    /// Styled ranges of `text`; see ``TextSpan``.
    public let spans: [TextSpan]
    /// The base direction of each paragraph (text between `\n`s).
    public let direction: TextDirection
    /// Asks for ``TextMeasurement/breaks``. Off by default: platform measurers pay for them with one
    /// extra width measurement per break opportunity.
    public let reportBreaks: Bool
    /// What happens to a word (the text between two break opportunities, without its trailing
    /// spaces) wider than `maxWidth`. False: the text wraps at the widest such word instead, so no
    /// word is split, as a Mermaid HTML label's box (a CSS table) grows to its widest word. True: the
    /// word is broken as Mermaid's `wrapLabel` breaks it (`breakString`): characters are taken one at
    /// a time, a piece ends after the one that brings it to at least `maxWidth`, and every piece but
    /// the last ends with a hyphen (``Line/hyphen``). Sequence diagrams use this.
    public let breakWords: Bool

    public init(
        _ text: String, size: Double, maxWidth: Double = .infinity, weight: Int = 400, spans: [TextSpan] = [],
        direction: TextDirection = .auto, reportBreaks: Bool = false, breakWords: Bool = false
    ) {
        self.text = LabelLength.cut(text)
        self.size = size
        self.maxWidth = maxWidth
        self.weight = clampWeight(weight)
        self.spans = spans
        self.direction = direction
        self.reportBreaks = reportBreaks
        self.breakWords = breakWords
    }

    /// ``TextSpan/styleRuns(_:weight:spans:)`` of this request.
    public func styleRuns() -> [TextSpan] { TextSpan.styleRuns(text, weight: weight, spans: spans) }
}

/// The measured text: its lines, and the size of the box they fill.
@_spi(Preview)
public struct TextMeasurement: Hashable, Sendable {
    /// The widest line.
    public let width: Double
    public let height: Double
    public let lines: [Line]
    /// True when some line is wider than the request's `maxWidth`.
    public let overflowed: Bool
    /// The break opportunities, when the request asked for them; otherwise nil.
    public let breaks: [Break]?

    public init(width: Double, height: Double, lines: [Line], overflowed: Bool, breaks: [Break]? = nil) {
        self.width = width
        self.height = height
        self.lines = lines
        self.overflowed = overflowed
        self.breaks = breaks
    }
}

/// One line of measured text.
@_spi(Preview)
public struct Line: Hashable, Sendable {
    /// UTF-16 offset of the first unit in the line.
    public let start: Int
    /// UTF-16 offset just past the line, including trailing spaces but not a `\n`.
    public let end: Int
    /// The line's width without trailing spaces.
    public let width: Double
    public let ascent: Double
    public let descent: Double
    /// Distance from the top of the text box to this line's baseline.
    public let baseline: Double
    /// True when the line's paragraph runs right to left. Renderers draw the line in that direction;
    /// its box is the same either way.
    public let rtl: Bool
    /// True when the line ends inside a word broken by ``TextRequest/breakWords``: renderers draw a
    /// hyphen (U+002D) after the line's text, in the request's base weight, and `width` includes the
    /// hyphen.
    public let hyphen: Bool

    public init(
        start: Int, end: Int, width: Double, ascent: Double, descent: Double, baseline: Double, rtl: Bool = false,
        hyphen: Bool = false
    ) {
        self.start = start
        self.end = end
        self.width = width
        self.ascent = ascent
        self.descent = descent
        self.baseline = baseline
        self.rtl = rtl
        self.hyphen = hyphen
    }
}

/// A place where a line may end, so the planner can re-wrap a label to a narrower width by
/// arithmetic (native architecture doc, section 4). The re-wrapped width is then measured for real.
///
/// Widths run from the start of the break's paragraph. A line from break `a` (or the paragraph
/// start) to break `b` is `b.widthBefore - (a.widthBefore + a.trailingSpace)` wide.
@_spi(Preview)
public struct Break: Hashable, Sendable {
    /// UTF-16 offset where the line would end; the next line starts here, or after the `\n` when `forced`.
    public let offset: Int
    /// Width from the paragraph start to `offset`, without the spaces just before it.
    public let widthBefore: Double
    /// Width of the spaces just before `offset`.
    public let trailingSpace: Double
    /// True at the end of each paragraph: before a `\n`, and at the end of the text.
    public let forced: Bool

    public init(offset: Int, widthBefore: Double, trailingSpace: Double, forced: Bool) {
        self.offset = offset
        self.widthBefore = widthBefore
        self.trailingSpace = trailingSpace
        self.forced = forced
    }
}

/// A font weight in 1 to 1000, the range every platform accepts.
func clampWeight(_ weight: Int) -> Int { weight < 1 ? 1 : (weight > 1000 ? 1000 : weight) }
