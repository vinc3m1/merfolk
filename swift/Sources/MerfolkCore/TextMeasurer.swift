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

/// One piece of text to measure.
@_spi(Preview)
public struct TextRequest: Hashable, Sendable {
    public let text: String
    /// Font size in design points, before any font scaling.
    public let size: Double
    /// Wrap width; `.infinity` means no wrapping.
    public let maxWidth: Double

    public init(_ text: String, size: Double, maxWidth: Double = .infinity) {
        self.text = text
        self.size = size
        self.maxWidth = maxWidth
    }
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

    public init(width: Double, height: Double, lines: [Line], overflowed: Bool) {
        self.width = width
        self.height = height
        self.lines = lines
        self.overflowed = overflowed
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

    public init(start: Int, end: Int, width: Double, ascent: Double, descent: Double, baseline: Double) {
        self.start = start
        self.end = end
        self.width = width
        self.ascent = ascent
        self.descent = descent
        self.baseline = baseline
    }
}
