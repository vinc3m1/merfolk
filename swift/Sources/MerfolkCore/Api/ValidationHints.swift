// Fix hints for the mistakes models make most (docs/design/2026-11-29-validation.md, "Hints"): internal.
// A hint is one English sentence on a diagnostic, often with the fixed text; it never changes the
// verdict. Port changes line by line to ValidationHints.kt.
//
// Text is handled as UTF-16 code units, as Kotlin's strings are.

enum ValidationHints {
    /// The diagram headers a misspelt type is compared with, in the order a tie is settled: what merfolk
    /// draws, as Mermaid's documentation writes each.
    private static let headers: [String] = [
        "flowchart", "graph", "sequenceDiagram", "classDiagram", "stateDiagram-v2", "stateDiagram", "erDiagram", "journey",
        "gantt", "pie", "quadrantChart", "requirementDiagram", "gitGraph", "C4Context", "C4Container", "C4Component",
        "C4Dynamic", "C4Deployment", "mindmap", "timeline", "sankey-beta", "sankey", "xychart-beta", "xychart", "block-beta",
        "block", "packet-beta", "packet", "architecture-beta", "kanban", "radar-beta", "info", "eventmodeling",
        "treemap-beta", "treemap",
    ]

    /// How far from a diagnostic's start its line is read for a hint, in UTF-16 units each way, so a
    /// source of thousands of diagnostics on one long line costs each of them this much, not the line.
    private static let context = 200

    /// The lenient parse's statements, each with the nearest one at or before it that was not skipped, so
    /// finding the statement before a diagnostic is one search however many there are.
    struct Statements {
        private let spans: [StatementSpan]
        private let kept: [Int]

        init(_ spans: [StatementSpan]) {
            self.spans = spans
            var kept: [Int] = []
            kept.reserveCapacity(spans.count)
            var last = -1
            for i in spans.indices {
                if spans[i].kind != .skipped { last = i }
                kept.append(last)
            }
            self.kept = kept
        }

        /// The message or note whose text a `;` ended on `line`, before `start`: the last statement
        /// before `start` that was not skipped, when it is a message or a note on that line, its
        /// separator is a `;`, and that `;` is after the text's colon (within `context` units of the
        /// statement's start). Else nil.
        func cutBySemicolon(_ source: [UInt16], _ start: Int, _ line: Int) -> StatementSpan? {
            var lo = 0
            var hi = spans.count
            while lo < hi {
                let mid = (lo + hi) / 2
                if spans[mid].range.end <= start { lo = mid + 1 } else { hi = mid }
            }
            if lo == 0 { return nil }
            let k = kept[lo - 1]
            if k < 0 { return nil }
            let p = spans[k]
            if p.kind != .message && p.kind != .note { return nil }
            if p.range.startLine != line || p.range.endLine != line { return nil }
            let end = p.range.end
            if end < 1 || end > source.count || source[end - 1] != 0x3B || ValidationHints.endsEntity(source, p.range.start, end - 1) { return nil }
            if ValidationHints.colonIn(source, p.range.start, end - 1) < 0 { return nil }
            return p
        }
    }

    /// Whether the `;` at `semicolon` ends an entity code such as `#59;` (`#\w+;`) that starts at `start` or after.
    fileprivate static func endsEntity(_ source: [UInt16], _ start: Int, _ semicolon: Int) -> Bool {
        var i = semicolon - 1
        let floor = max(start, semicolon - context)
        while i >= floor && isWordUnit(source[i]) { i -= 1 }
        return i >= floor && i < semicolon - 1 && source[i] == 0x23
    }

    /// The first `:` from `start` to `end` (not included), at most `context` units on, or -1.
    fileprivate static func colonIn(_ source: [UInt16], _ start: Int, _ end: Int) -> Int {
        let to = min(end, start + context, source.count)
        var i = start
        while i < to {
            if source[i] == 0x3A { return i }
            i += 1
        }
        return -1
    }

    /// The hint for `d`, a diagnostic of `source` (its UTF-16 units; of Mermaid's type `type`, with the
    /// lenient parse's `statements`), or nil.
    static func hint(_ d: Diagnostic, _ source: [UInt16], _ type: String?, _ statements: Statements) -> String? {
        find(d, source, type, statements)
    }

    private static func find(_ d: Diagnostic, _ source: [UInt16], _ type: String?, _ statements: Statements) -> String? {
        switch d.code {
        case .notDrawn:
            if d.message.utf16HasPrefix("The image") { return "Leave the image out: merfolk does not fetch images" }
            if type == "architecture" { return "Use one of the built-in icons (cloud, database, disk, internet, server), or leave the icon out" }
            return "Leave the icon out: merfolk has no icon fonts or icon packs"
        case .codeFence:
            return "Remove the code fence line: it is Markdown, not part of the diagram"
        case .workBudgetExceeded, .nearWorkBudget:
            return "Make the diagram smaller, or split it into several: fewer elements, links and statements, or shorter labels"
        case .nothingToDraw:
            guard let example = example(type) else { return "Add the diagram's statements after the header" }
            return "Add the diagram's statements after the header, such as \(example)"
        default:
            break
        }
        if d.severity == .info { return nil }
        // The diagnostic's line, at most `context` units on either side of its start; `whole` when that is all of it.
        let start = min(d.range.start, source.count)
        let lineStart = lineStart(source, d.range)
        let from = max(lineStart, start - context)
        var to = from
        let cap = min(source.count, start + context)
        while to < cap && source[to] != 0x0A && source[to] != 0x0D { to += 1 }
        let whole = from == lineStart && (to == source.count || source[to] == 0x0A || source[to] == 0x0D)
        let line = Array(source[from..<to])
        if line.contains(0x201C) || line.contains(0x201D) {
            let quotes = "Use straight double quotes (\") around the label; \u{201C} and \u{201D} are text to Mermaid, not quotes"
            if !whole { return quotes }
            return quotes + ": " + utf16String(trimmed(line).map { $0 == 0x201C || $0 == 0x201D ? 0x22 : $0 })
        }
        if d.code == .unknownDiagramType { return header(source, d, type) }
        let tokenish = d.code == .unexpectedToken || d.code == .unrecognizedText
        if type == "flowchart-v2" && d.code == .unexpectedToken && d.range.end - start == 3
            && source[start..<min(start + 3, source.count)].elementsEqual("end".utf16) && !isBlank(source, from, start)
        {
            return "'end' is a keyword: write the id as 'End' or 'END', or give the node a label, such as endNode[end]"
        }
        if type == "flowchart-v2" && tokenish {
            if let quoted = quotedLabel(source, from, to, start) { return "Put the label in double quotes: \(quoted)" }
        }
        if type == "sequence" && tokenish {
            if let cut = statements.cutBySemicolon(source, start, d.range.startLine) { return semicolon(source, cut) }
            return pipeLabel(line, whole)
        }
        return nil
    }

    /// An example statement for a diagram of Mermaid's type `type`, quoted, or nil for none.
    private static func example(_ type: String?) -> String? {
        switch type {
        case "flowchart-v2": "'A --> B'"
        case "sequence": "'Alice->>Bob: Hello'"
        case "classDiagram": "'Animal <|-- Duck'"
        case "stateDiagram": "'[*] --> Still'"
        case "er": "'CUSTOMER ||--o{ ORDER : places'"
        case "pie": "'\"Dogs\" : 386'"
        case "gantt": "'Write the draft : 2026-01-05, 3d'"
        default: nil
        }
    }

    /// For an `MF1001`: a code fence before the header (remove it, and its closing fence), text before a
    /// header on a later line (remove it), or a first word near a header merfolk draws (did you mean).
    private static func header(_ source: [UInt16], _ d: Diagnostic, _ type: String?) -> String? {
        let first = trimmed(text(source, d.range))
        if first.isEmpty { return nil }
        let later = laterHeader(source, d.range.end)
        let text = utf16String(first)
        if first.starts(with: "```".utf16) || first.starts(with: "~~~".utf16) {
            let closing = hasClosingFence(source, d.range.end, first[0])
            let mark = utf16String([first[0], first[0], first[0]])
            let fence = "Remove the Markdown code fence line '\(text)'" + (closing ? " and the closing '\(mark)'" : "")
            if let later { return "\(fence); the source starts with the diagram type, here '\(later)'" }
            return "\(fence); the source starts with the diagram type"
        }
        if let later { return "Remove the text before '\(later)'; the source starts with the diagram type" }
        // A type Mermaid knows and merfolk does not draw is spelt right.
        if type != nil && type != "flowchart-v2" { return nil }
        var wordEnd = 0
        while wordEnd < first.count && !CharClasses.isJsSpace(first[wordEnd]) { wordEnd += 1 }
        let word = Array(first[0..<wordEnd])
        guard let near = nearest(word) else { return nil }
        return "Did you mean '\(near)'? Write the first line as '" + near + utf16String(first[wordEnd...]) + "'"
    }

    /// The first line after `from` whose first word is one of `headers`, trimmed, or nil.
    private static func laterHeader(_ source: [UInt16], _ from: Int) -> String? {
        var start = from
        while start < source.count {
            var end = start
            while end < source.count && source[end] != 0x0A && source[end] != 0x0D { end += 1 }
            let text = trimmed(Array(source[start..<end]))
            var wordEnd = 0
            while wordEnd < text.count && !CharClasses.isJsSpace(text[wordEnd]) { wordEnd += 1 }
            if wordEnd > 0 && isHeader(text[0..<wordEnd]) { return utf16String(text) }
            start = end + 1
        }
        return nil
    }

    private static func isHeader(_ word: ArraySlice<UInt16>) -> Bool {
        for h in headers where h.utf16.elementsEqual(word) { return true }
        return false
    }

    /// Whether a line after `from` is a fence of `mark`s.
    private static func hasClosingFence(_ source: [UInt16], _ from: Int, _ mark: UInt16) -> Bool {
        var start = from
        while start < source.count {
            var end = start
            while end < source.count && source[end] != 0x0A && source[end] != 0x0D { end += 1 }
            let text = trimmed(Array(source[start..<end]))
            if text.count >= 3 && text[0] == mark && text[1] == mark && text[2] == mark { return true }
            start = end + 1
        }
        return false
    }

    /// The header nearest `word`: the same in any case, else the nearest by edit distance (a swap of two
    /// letters counts once) of at most 2 and at most a third of `word`'s length, else one `word` begins
    /// (four letters or more: `sequence`, `class`, `state`). Ties go to the earlier of `headers`.
    private static func nearest(_ word: [UInt16]) -> String? {
        if word.isEmpty { return nil }
        let w = asciiLower(word)
        var best: String?
        var bestDistance = Int.max
        for h in headers {
            let d = distance(w, asciiLower(Array(h.utf16)))
            if d < bestDistance {
                best = h
                bestDistance = d
            }
        }
        if let best, bestDistance <= 2 && bestDistance * 3 <= word.count { return best }
        if word.count >= 4 {
            for h in headers where asciiLower(Array(h.utf16)).starts(with: w) { return h }
        }
        return nil
    }

    /// The optimal string alignment distance: insertions, deletions, substitutions and swaps of neighbours.
    private static func distance(_ a: [UInt16], _ b: [UInt16]) -> Int {
        let rows = a.count + 1
        let cols = b.count + 1
        var d = [Int](repeating: 0, count: rows * cols)
        for i in 0..<rows { d[i * cols] = i }
        for j in 0..<cols { d[j] = j }
        for i in 1..<rows {
            for j in 1..<cols {
                let cost = a[i - 1] == b[j - 1] ? 0 : 1
                var v = d[(i - 1) * cols + j] + 1
                let insert = d[i * cols + j - 1] + 1
                if insert < v { v = insert }
                let substitute = d[(i - 1) * cols + j - 1] + cost
                if substitute < v { v = substitute }
                if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] {
                    let swap = d[(i - 2) * cols + j - 2] + 1
                    if swap < v { v = swap }
                }
                d[i * cols + j] = v
            }
        }
        return d[rows * cols - 1]
    }

    /// For a `(`, `)`, `[`, `]`, `{`, `}` or `|` at `at` inside a node's label on the line `lineStart` to
    /// `lineEnd`: the node with its label in double quotes (`A["foo (bar)"]`), or nil when the line has
    /// no such node.
    private static func quotedLabel(_ source: [UInt16], _ lineStart: Int, _ lineEnd: Int, _ at: Int) -> String? {
        if at >= lineEnd { return nil }
        let c = source[at]
        if c != 0x28 && c != 0x29 && c != 0x5B && c != 0x5D && c != 0x7B && c != 0x7D && c != 0x7C { return nil }
        // The shape's opening bracket: the nearest one before `at` that follows an id or another bracket.
        var open = at - 1
        while open >= lineStart {
            let o = source[open]
            if (o == 0x5B || o == 0x28 || o == 0x7B) && open > lineStart && (isIdUnit(source[open - 1]) || isOpening(source[open - 1])) { break }
            open -= 1
        }
        if open < lineStart { return nil }
        var openStart = open
        while openStart - 1 > lineStart && isOpening(source[openStart - 1]) { openStart -= 1 }
        var idStart = openStart
        while idStart > lineStart && isIdUnit(source[idStart - 1]) { idStart -= 1 }
        if idStart == openStart { return nil }
        let opener = Array(source[openStart...open])
        var closer: [UInt16] = []
        var k = opener.count - 1
        while k >= 0 {
            closer.append(closing(opener[k]))
            k -= 1
        }
        let close = lastIndex(source, closer, lineEnd - closer.count)
        if close <= at || close + closer.count > lineEnd { return nil }
        let label = Array(source[(open + 1)..<close])
        if label.contains(0x22) { return nil }
        return utf16String(source[idStart..<openStart]) + utf16String(opener) + "\"" + utf16String(label) + "\"" + utf16String(closer)
    }

    /// Kotlin's `lastIndexOf(needle, from)`: the last start at or before `from` where `needle` is, or -1.
    private static func lastIndex(_ s: [UInt16], _ needle: [UInt16], _ from: Int) -> Int {
        var i = min(from, s.count - needle.count)
        while i >= 0 {
            if s[i..<(i + needle.count)].elementsEqual(needle) { return i }
            i -= 1
        }
        return -1
    }

    /// For a sequence message written with a flowchart's pipe label (`Alice->>|hello| Bob`): the hint, with
    /// the message rewritten when it has that shape and `line` is `whole`, else in general.
    private static func pipeLabel(_ line: [UInt16], _ whole: Bool) -> String? {
        let t = trimmed(line)
        guard let first = t.firstIndex(of: 0x7C) else { return nil }
        let general = "A sequence message's text goes after a colon, as in Alice->>Bob: hello; |text| is flowchart syntax"
        guard let second = t[(first + 1)...].firstIndex(of: 0x7C), whole else { return general }
        let before = trimmed(Array(t[0..<first]))
        let label = trimmed(Array(t[(first + 1)..<second]))
        let after = trimmed(Array(t[(second + 1)...]))
        if before.isEmpty || after.isEmpty || after.contains(0x3A) || label.isEmpty { return general }
        let end = before[before.count - 1]
        if end != 0x3E && end != 0x29 && end != 0x78 { return general }
        return "A sequence message's text goes after a colon: \(utf16String(before))\(utf16String(after)): \(utf16String(label)) (|text| is flowchart syntax)"
    }

    /// For a message or note `p` whose text a `;` ended, so the rest of its line is a statement of its
    /// own: the hint, with the line from `p` on rewritten when it is at most `context` units long, each
    /// `;` after the text's colon that more text follows written `#59;` (an entity code such as `#59;`
    /// kept as it is). Mermaid turns `#59;` into a semicolon when it draws the text.
    private static func semicolon(_ source: [UInt16], _ p: StatementSpan) -> String {
        let what = p.kind == .note ? "note" : "message"
        let general = "A ';' ends a statement in Mermaid, so the \(what)'s text stops there; write #59; for a semicolon in the text"
        let from = p.range.start
        let colon = colonIn(source, from, p.range.end - 1)
        var end = p.range.end
        while end - from <= context && end < source.count && source[end] != 0x0A && source[end] != 0x0D { end += 1 }
        if end - from > context { return general }
        while end > colon && CharClasses.isJsSpace(source[end - 1]) { end -= 1 }
        // The last unit of text: a `;` after it ends the statement, as it should.
        var last = end - 1
        while last > colon && (source[last] == 0x3B || CharClasses.isJsSpace(source[last])) { last -= 1 }
        var out: [UInt16] = []
        out.reserveCapacity(end - from + 8)
        out.append(contentsOf: source[from...colon])
        var i = colon + 1
        while i < end {
            let c = source[i]
            if c == 0x23 {
                var j = i + 1
                while j < end && isWordUnit(source[j]) { j += 1 }
                if j > i + 1 && j < end && source[j] == 0x3B {
                    out.append(contentsOf: source[i...j])
                    i = j + 1
                    continue
                }
            }
            if c == 0x3B && i < last { out.append(contentsOf: "#59;".utf16) } else { out.append(c) }
            i += 1
        }
        return general + ": " + utf16String(out)
    }

    /// A unit of JavaScript's `\w`, as Mermaid's entity code pattern `#\w+;` reads it: an ASCII letter, digit or `_`.
    private static func isWordUnit(_ c: UInt16) -> Bool {
        (c >= 0x61 && c <= 0x7A) || (c >= 0x41 && c <= 0x5A) || (c >= 0x30 && c <= 0x39) || c == 0x5F
    }

    private static func isOpening(_ c: UInt16) -> Bool { c == 0x5B || c == 0x28 || c == 0x7B }

    private static func closing(_ c: UInt16) -> UInt16 {
        switch c {
        case 0x5B: 0x5D
        case 0x28: 0x29
        default: 0x7D
        }
    }

    /// A unit a node id may have: an ASCII letter, digit, `_` or `-`, or anything outside ASCII but white space.
    private static func isIdUnit(_ c: UInt16) -> Bool {
        (c >= 0x61 && c <= 0x7A) || (c >= 0x41 && c <= 0x5A) || (c >= 0x30 && c <= 0x39) || c == 0x5F || c == 0x2D
            || (c > 127 && !CharClasses.isJsSpace(c))
    }

    /// The text of `range`, cut to `source`.
    private static func text(_ source: [UInt16], _ range: SourceRange) -> [UInt16] {
        let start = min(range.start, source.count)
        let end = max(start, min(range.end, source.count))
        return Array(source[start..<end])
    }

    /// Where the line of `range`'s start begins.
    private static func lineStart(_ source: [UInt16], _ range: SourceRange) -> Int {
        let s = range.start - (range.startColumn - 1)
        return s < 0 ? 0 : s > source.count ? source.count : s
    }

    private static func isBlank(_ source: [UInt16], _ start: Int, _ end: Int) -> Bool {
        var i = start
        while i < end {
            if !CharClasses.isJsSpace(source[i]) { return false }
            i += 1
        }
        return true
    }

    /// `s` without JavaScript white space at either end.
    private static func trimmed(_ s: [UInt16]) -> [UInt16] {
        var a = 0
        var b = s.count
        while a < b && CharClasses.isJsSpace(s[a]) { a += 1 }
        while b > a && CharClasses.isJsSpace(s[b - 1]) { b -= 1 }
        return Array(s[a..<b])
    }

    /// `s` with ASCII capitals made small: the headers are ASCII.
    private static func asciiLower(_ s: [UInt16]) -> [UInt16] {
        s.map { $0 >= 0x41 && $0 <= 0x5A ? $0 + 32 : $0 }
    }
}
