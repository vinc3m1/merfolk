// Clean-ups of label text that several families share: the text as Mermaid's SVG shows it, the text
// on one line, as a screen reader reads a label and a message quotes one, and a text built from pieces
// cut as a label is. Internal. Port changes line by line to LabelText.kt.

enum LabelText {
    /// CSS's white space handling for SVG text: runs of white space as one space, none at either end.
    static func displayText(_ s: String) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(s.utf16.count)
        var pending = false
        for c in s.utf16 {
            if isDisplaySpace(c) {
                pending = !out.isEmpty
                continue
            }
            if pending { out.append(ch(" ")) }
            pending = false
            out.append(c)
        }
        return utf16String(out)
    }

    /// `s` on one line: each line break (`\n`) as a space.
    static func oneLine(_ s: String) -> String { utf16String(oneLine(Array(s.utf16))) }

    /// `oneLine` on UTF-16 code units.
    static func oneLine(_ s: [UInt16]) -> [UInt16] { s.map { $0 == ch("\n") ? ch(" ") : $0 } }

    /// `s` with each run of the white space `displayText` drops or joins as one space: the same to
    /// `displayText` wherever `s` is joined, and never longer than twice what it shows, plus one.
    static func joinedSpace(_ s: String) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(s.utf16.count)
        var space = false
        for c in s.utf16 {
            let white = isDisplaySpace(c)
            if !white || !space { out.append(white ? ch(" ") : c) }
            space = white
        }
        return utf16String(out)
    }

    static func isDisplaySpace(_ c: UInt16) -> Bool { c == ch(" ") || c == ch("\t") || c == ch("\n") || c == ch("\r") || c == 0x0C }
}

/// `LabelText.displayText` of pieces joined, kept only as far as a `TextRequest` keeps it: once it is
/// longer than the label length limit, the rest of the pieces is not read, so `text()`'s cut
/// (`LabelLength.cut`) is the one the whole text would have. For a label that joins another text on
/// every element (Sankey's `prefix` and `suffix` on every node's value), with long white space runs
/// joined first (`LabelText.joinedSpace`), so that it costs the limit each time, not its length.
final class CutDisplayText {
    private var out: [UInt16] = []
    private var pending = false

    /// Appends `s` as `LabelText.displayText` would, until the text is past the limit.
    @discardableResult
    func add(_ s: String) -> CutDisplayText {
        for c in s.utf16 {
            if out.count > LabelLength.maxLength { break }
            if LabelText.isDisplaySpace(c) {
                pending = !out.isEmpty
                continue
            }
            if pending { out.append(ch(" ")) }
            pending = false
            out.append(c)
        }
        return self
    }

    func text() -> String { utf16String(out) }
}

/// A text made of pieces and kept only as far as the label length limit keeps it (`LabelLength.cut`):
/// for a text that repeats other texts on every element (a curve's spoken text names every axis, a
/// bar's its category), so that a long text repeated on every element costs the limit each time, not
/// its length. `text()` is what `LabelLength.cut` makes of all the pieces joined.
final class CutText {
    private var out: [UInt16] = []

    /// The UTF-16 units kept so far: at most one more than the limit.
    var length: Int { out.count }

    /// Whether more pieces would change nothing: the text is already past the limit.
    var isFull: Bool { out.count > LabelLength.maxLength }

    /// Appends `s`, or as much of it as the limit keeps.
    @discardableResult
    func add(_ s: String) -> CutText {
        let room = LabelLength.maxLength + 1 - out.count
        if room > 0 { out.append(contentsOf: s.utf16.prefix(room)) }
        return self
    }

    func text() -> String { out.count <= LabelLength.maxLength ? utf16String(out) : utf16String(LabelLength.head(out)) + LabelLength.marker }

    /// Charges `control` for building this text, which a scene does for every element (its spoken
    /// label): a unit for every `textPerUnit` UTF-16 units kept, and a check. False once work must stop.
    func charge(_ control: Control) -> Bool { control.charge(out.count / Self.textPerUnit) }

    /// UTF-16 units built per work unit, as for class text searched and Gantt text read.
    static let textPerUnit = 16
}
