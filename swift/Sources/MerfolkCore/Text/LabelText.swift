// Clean-ups of label text that several families share: the text as Mermaid's SVG shows it, and the
// text on one line, as a screen reader reads a label and a message quotes one. Internal. Port changes
// line by line to LabelText.kt.

enum LabelText {
    /// CSS's white space handling for SVG text: runs of white space as one space, none at either end.
    static func displayText(_ s: String) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(s.utf16.count)
        var pending = false
        for c in s.utf16 {
            if c == ch(" ") || c == ch("\t") || c == ch("\n") || c == ch("\r") || c == 0x0C {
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
}
