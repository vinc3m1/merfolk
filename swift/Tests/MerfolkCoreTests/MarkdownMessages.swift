// Seeded random Markdown messages for MarkdownSplitPropertyTests.swift, each with what CommonMark reads in it: the
// body of every mermaid fence, in order, and where a line leaves a list item that held one. Ported line by line
// from kotlin/merfolk-core/src/test/.../MarkdownMessages.kt: draws come from KotlinRandom (Kotlin's Random,
// FlowParserTests.swift), so both languages split the same messages, and MarkdownSplitPropertyTests pins them.
// Only nextInt(n) is drawn, and Swift evaluates `a + b` and arguments left to right, as Kotlin does, so each draw
// keeps its place. The message is built as UTF-16 units, so offsets are the splitter's.
//
// The messages keep to Markdown whose reading is plain, so the generator knows it: a blank line after every
// paragraph, block quote and list (so no line is a lazy continuation, and no list item interrupts a paragraph),
// and none of the next top-level lines indented after a list. Within that: paragraphs, setext and ATX headings
// and thematic breaks, with the next block straight after them (a list numbered 10 or an empty item under a
// setext heading); mermaid fences of backticks or tildes, three to five long, indented 0 to 3, `mermaid` in any
// case and with more words; other fences and indented code holding mermaid fences, which stay text; lists
// (bullets, ordered from 1, 2 or 10 with `.` or `)`, empty items, a tab after the marker, nested lists) holding
// fences, text after them and block quotes; block quotes holding paragraphs and fences; fences left open at the
// end of the message, of a list item or of a quote; and every line ended by LF, CRLF or a lone CR, the last
// one sometimes not at all.

/// A message, the bodies of its mermaid fences (lines without line breaks), and where a part must start.
struct MarkdownMessage {
    let text: String
    let diagrams: [[String]]
    let cuts: [Int]
}

/// The messages of one seed, in order: `next()` writes the next.
final class MarkdownMessages {
    private var random: KotlinRandom
    private var sb: [UInt16] = []
    private var diagrams: [[String]] = []
    private var cuts: [Int] = []

    /// The prefix of the next line when it is a list item's first (its marker), else nil.
    private var first: String?

    /// The last line ended with a lone `\r`: an empty line after it must not end with `\n`, or the two make one break.
    private var lastCr = false

    /// A list item that held a diagram has ended: the next line that is not blank leaves it, and a part starts there.
    private var pendingCut = false

    /// A quote or a list has ended: what comes next in its container needs a blank line first.
    private var needBlank = false

    /// The block quotes being written (diagrams in them do not count for a list item's cut).
    private var quoteDepth = 0

    /// Diagrams written outside block quotes so far.
    private var direct = 0

    /// A fence was left open at the end of the message: nothing more is written.
    private var ended = false

    /// Where the last line starts, and where its line break does.
    private var lastLineStart = 0
    private var lastBreakStart = 0

    init(_ seed: Int32) { random = KotlinRandom(seed: seed) }

    private func int(_ n: Int) -> Int { Int(random.nextInt(Int32(n))) }

    private func chance(_ n: Int) -> Bool { random.nextInt(Int32(n)) == 0 }

    private func pick<T>(_ list: [T]) -> T { list[Int(random.nextInt(Int32(list.count)))] }

    func next() -> MarkdownMessage {
        sb = []
        diagrams = []
        cuts = []
        first = nil
        lastCr = false
        pendingCut = false
        needBlank = false
        quoteDepth = 0
        direct = 0
        ended = false
        let n = 1 + int(5)
        // The last block ended itself (a heading, a break, a fence): the next may follow with no blank line.
        var closedLeaf = false
        var afterList = false
        for i in 0..<n {
            if ended { break }
            if i > 0 && !(closedLeaf && chance(2)) { blank("") }
            needBlank = false
            let last = i == n - 1
            let k = int(11)
            closedLeaf = k >= 2 && k <= 6
            switch k {
            case 0, 1: paragraph("")
            case 2: setext()
            case 3: line("", pick(Self.headings))
            case 4, 5: _ = fence("", afterList ? 0 : int(4), last)
            case 6: if !afterList && chance(2) { indentedCode() } else { otherFence("") }
            case 7, 8: list("", 0, last)
            default: quote("", last)
            }
            afterList = k == 7 || k == 8
        }
        // One time in three the last line has no line break (unless it is empty).
        if sb.count > lastLineStart && lastBreakStart > lastLineStart && chance(3) { sb.removeSubrange(lastBreakStart...) }
        return MarkdownMessage(text: String(decoding: sb, as: UTF16.self), diagrams: diagrams, cuts: cuts)
    }

    /// Writes a line: the pending list marker or `rest`, then `content`, then a line break.
    private func line(_ rest: String, _ content: String) {
        let text = (first ?? rest) + content
        first = nil
        if pendingCut && text.contains(where: { !$0.isWhitespace }) {
            cuts.append(sb.count)
            pendingCut = false
        }
        lastLineStart = sb.count
        sb.append(contentsOf: text.utf16)
        lastBreakStart = sb.count
        let k = int(8)
        var end = k == 0 ? "\r" : k == 1 ? "\r\n" : "\n"
        if lastCr && text.isEmpty && end == "\n" { end = "\r" }
        sb.append(contentsOf: end.utf16)
        lastCr = end == "\r"
    }

    /// The part of `rest` up to its last `>`, and what follows it.
    private static func split(_ rest: String) -> (String, String) {
        let chars = Array(rest)
        let q = chars.lastIndex(of: ">") ?? -1
        return (String(chars[0..<(q + 1)]), String(chars[(q + 1)...]))
    }

    /// A blank line in a container whose lines start with `rest`: its `>`s, and its indentation or none.
    private func blank(_ rest: String) {
        let (quotes, tail) = Self.split(rest)
        line(quotes + (chance(2) ? tail : ""), "")
        needBlank = false
    }

    private func words() -> String {
        var s = pick(Self.firstWords)
        for _ in 0..<int(5) { s += " " + pick(Self.words) }
        return s
    }

    private func paragraph(_ rest: String) {
        for _ in 0..<(1 + int(2)) { line(rest, words()) }
    }

    private func setext() {
        paragraph("")
        line("", pick(Self.underlines))
    }

    /// A mermaid fence at `rest`, indented `indent`; left open (no closing fence: the end of the message or of its
    /// container closes it) one time in six when `mayStayOpen`. Returns whether it was left open.
    private func fence(_ rest: String, _ indent: Int, _ mayStayOpen: Bool) -> Bool {
        let mark = String(repeating: chance(3) ? "~" : "`", count: 3 + int(3))
        let pad = String(repeating: " ", count: indent)
        line(rest, pad + mark + pick(Self.infos))
        var body: [String] = []
        for k in 0..<(1 + int(4)) {
            if k > 0 && chance(5) {
                // A blank line in the body, with some of the fence's indentation or none.
                let (quotes, tail) = Self.split(rest)
                line(quotes + (chance(2) ? tail + String(repeating: " ", count: int(indent + 1)) : ""), "")
                body.append("")
            }
            let c = pick(Self.body)
            line(rest, pad + c)
            body.append(c)
        }
        let open = mayStayOpen && chance(6)
        if !open {
            line(rest, String(repeating: " ", count: int(4)) + mark + (chance(3) ? String(mark.prefix(int(3))) : "") + (chance(4) ? "  " : ""))
        }
        diagrams.append(body)
        if quoteDepth == 0 { direct += 1 }
        return open
    }

    /// A fence that is not mermaid's, or a longer one around a mermaid fence: text.
    private func otherFence(_ rest: String) {
        let outer = pick(Self.outerFences)
        line(rest, outer + pick(Self.outerInfos))
        let inner = outer == "```" ? "~~~" : "```"
        line(rest, inner + "mermaid")
        line(rest, pick(Self.body))
        line(rest, inner)
        line(rest, outer)
    }

    /// Indented code holding a mermaid fence: text. Four spaces or a tab.
    private func indentedCode() {
        let pad = chance(2) ? "\t" : "    "
        line("", pad + "```mermaid")
        line("", pad + pick(Self.body))
        line("", pad + "```")
    }

    /// A list in a container whose lines start with `rest`, `depth` lists deep; the message's last block when `last`.
    private func list(_ rest: String, _ depth: Int, _ last: Bool) {
        let ordered = chance(2)
        let delimiter = chance(3) ? ")" : "."
        var number = pick(Self.starts)
        let bullet = pick(Self.bullets)
        let items = 1 + int(3)
        for k in 0..<items {
            if ended { return }
            let marker = ordered ? "\(number)\(delimiter)" : bullet
            number += 1
            let lastItem = k == items - 1
            let open = item(rest, marker, depth, last && lastItem, !lastItem)
            // A fence left open is closed by the next item's marker, with no blank line between.
            if !lastItem && !open && (needBlank || chance(3)) { blank(rest) }
        }
        needBlank = true
    }

    /// One list item: its marker line, then fences, text, block quotes and a nested list. Returns whether it ends in
    /// a fence left open, which the next item's marker closes (`mayLeaveOpen`) or the end of the message (`last`).
    private func item(_ rest: String, _ marker: String, _ depth: Int, _ last: Bool, _ mayLeaveOpen: Bool) -> Bool {
        let tab = rest.isEmpty && chance(4)
        let empty = !tab && chance(6)
        let inner: String
        if tab {
            // A tab after the marker reaches column 4: the item's content starts there, and its lines are indented
            // by a tab or four spaces.
            first = marker + "\t"
            inner = chance(2) ? "\t" : "    "
        } else {
            let spaces = empty ? 1 : 1 + int(2)
            first = rest + marker + (empty ? "" : String(repeating: " ", count: spaces))
            inner = rest + String(repeating: " ", count: marker.utf16.count + spaces)
        }
        let before = direct
        line(inner, empty ? "" : words())
        var open = false
        let blocks = (empty ? 1 : 0) + int(3)
        for b in 0..<blocks {
            if ended { return false }
            open = false
            let lastBlock = b == blocks - 1
            let k = int(6)
            // An empty item's content starts on the next line; a nested list starts after a blank line.
            if needBlank || (!(empty && b == 0) && (k >= 4 || chance(2))) { blank(inner) }
            switch k {
            case 0, 1:
                open = fence(inner, int(4), lastBlock && (mayLeaveOpen || last))
                if open && last { ended = true }
            case 2: paragraph(inner)
            case 3: quote(inner, last && lastBlock)
            default: if depth == 0 && !(empty && b == 0) { list(inner, depth + 1, last && lastBlock) } else { paragraph(inner) }
            }
        }
        if direct > before && !ended { pendingCut = true }
        return open
    }

    /// A block quote in a container whose lines start with `rest`: paragraphs and fences, the last one maybe open.
    private func quote(_ rest: String, _ last: Bool) {
        quoteDepth += 1
        let q = rest + "> "
        let blocks = 1 + int(2)
        for b in 0..<blocks {
            if b > 0 { blank(q) }
            if chance(2) {
                paragraph(q)
            } else if fence(q, int(4), b == blocks - 1) && last {
                ended = true
            }
        }
        quoteDepth -= 1
        needBlank = true
    }

    private static let headings = ["# Title", "## Steps:", "***", "___", "### Notes ###"]
    private static let underlines = ["===", "=", "-", "--", "---"]
    private static let infos = ["mermaid", "Mermaid", "mermaid title here", " mermaid", "MERMAID"]
    private static let outerFences = ["````", "~~~", "```"]
    private static let outerInfos = ["markdown", "js", ""]
    private static let body = ["graph TD", "  A --> B", "A-->B;", "%% a note", "sequenceDiagram", "    A->>B: hi", "x\ty", "  C[\"a b\"]"]
    private static let firstWords = ["Step:", "This", "Here", "alpha", "x\ty", "Note", "mermaid"]
    private static let words = ["beta", "`code`", "*em*", "x\ty", "```mermaid", "1.", "-", "> q", "[link](u)", "~~~", "shows X."]
    private static let starts = [1, 1, 2, 10]
    private static let bullets = ["-", "*", "+"]
}
