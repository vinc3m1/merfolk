// Markdown string labels (`"`**bold** _italic_`"`): the text merfolk draws and its styled spans.
// Port changes line by line to MarkdownLabel.kt.
//
// Mermaid 12.2.0 draws a Markdown label with `markdownToHTML` (marked): paragraphs, `**strong**` and
// `*em*` (`__` and `_` too), backslash escapes, and line breaks where the source breaks the line. It
// shows any other block (a heading, a list, a quote, a rule) as its source text. This is the same subset,
// with CommonMark's rules for which `*` and `_` open and close emphasis. Text is UTF-16 code units, so
// span offsets are UTF-16 offsets.

/// A Markdown label as drawn: `text` with bold and italic `spans` (weight 700 for strong, italic for emphasis).
struct MarkdownText {
    let text: String
    let spans: [TextSpan]
}

enum MarkdownLabel {
    /// Strong text's weight.
    static let strongWeight = 700

    /// `markdown` (trimmed, `<br>` already turned into `\n`) as drawn: blocks one per line, a paragraph's
    /// line breaks kept and its emphasis turned into spans, other blocks as written.
    static func parse(_ markdown: String) -> MarkdownText {
        let units = Array(markdown.utf16)
        var lines: [[UInt16]] = []
        var start = 0
        while true {
            let nl = FlowSource.indexOf(units, ch("\n"), start)
            if nl < 0 {
                lines.append(Array(units[min(start, units.count)...]))
                break
            }
            lines.append(Array(units[start..<nl]))
            start = nl + 1
        }
        var out: [UInt16] = []
        var spans: [TextSpan] = []
        // A paragraph's lines, collected until a blank line or a block that interrupts it.
        var paragraph: [[UInt16]] = []
        var raw = false
        var first = true
        func flush() {
            if paragraph.isEmpty { return }
            if !first { out.append(ch("\n")) }
            first = false
            if raw {
                for k in 0..<paragraph.count {
                    if k > 0 { out.append(ch("\n")) }
                    out.append(contentsOf: paragraph[k])
                }
            } else {
                var sb: [UInt16] = []
                for k in 0..<paragraph.count {
                    if k > 0 { sb.append(ch("\n")) }
                    sb.append(contentsOf: paragraph[k])
                }
                inline(sb, &out, &spans)
            }
            paragraph.removeAll()
            raw = false
        }
        for line in lines {
            let text = trimEnd(trimStart(line))
            if text.isEmpty {
                flush()
                continue
            }
            let kind = blockKind(line)
            if kind == single {
                flush()
                raw = true
                paragraph.append(text)
                flush()
                continue
            }
            if kind == container {
                if !paragraph.isEmpty && !raw { flush() }
                raw = true
                paragraph.append(text)
                continue
            }
            if kind == underline && !paragraph.isEmpty && !raw {
                // A setext heading: the paragraph and its underline, as written.
                raw = true
                paragraph.append(text)
                flush()
                continue
            }
            paragraph.append(text)
        }
        flush()
        return MarkdownText(text: utf16String(out), spans: spans)
    }

    private static let paragraphBlock = 0
    private static let single = 1 // a heading, a rule or a fence line: a block of its own
    private static let container = 2 // a list item or a quote: later lines continue it
    private static let underline = 3 // `===` or `---` under a paragraph

    /// What block `line` starts, by CommonMark's rules (up to three spaces of indent).
    private static func blockKind(_ line: [UInt16]) -> Int {
        var i = 0
        while i < line.count && i < 3 && line[i] == ch(" ") { i += 1 }
        if i >= line.count { return paragraphBlock }
        let c = line[i]
        let n = line.count
        func at(_ k: Int) -> UInt16 { k >= 0 && k < n ? line[k] : 0 }
        func spaceOrEnd(_ k: Int) -> Bool { k >= n || line[k] == ch(" ") || line[k] == ch("\t") }
        if c == ch("#") {
            var k = i
            while k < n && line[k] == ch("#") { k += 1 }
            if k - i <= 6 && spaceOrEnd(k) { return single }
        }
        if c == ch(">") { return container }
        if (c == ch("`") || c == ch("~")) && i + 2 < n && at(i + 1) == c && at(i + 2) == c { return single }
        if c == ch("*") || c == ch("-") || c == ch("_") {
            var count = 0
            var k = i
            var only = true
            while k < n {
                if line[k] == c {
                    count += 1
                } else if line[k] != ch(" ") && line[k] != ch("\t") {
                    only = false
                }
                k += 1
            }
            if only && count >= 3 { return single }
        }
        if c == ch("=") || c == ch("-") {
            var k = i
            while k < n && line[k] == c { k += 1 }
            while k < n && (line[k] == ch(" ") || line[k] == ch("\t")) { k += 1 }
            if k >= n { return underline }
        }
        if (c == ch("-") || c == ch("*") || c == ch("+")) && spaceOrEnd(i + 1) { return container }
        if CharClasses.isDigit(c) {
            var k = i
            while k < n && k - i < 9 && CharClasses.isDigit(line[k]) { k += 1 }
            if k < n && (line[k] == ch(".") || line[k] == ch(")")) && spaceOrEnd(k + 1) { return container }
        }
        return paragraphBlock
    }

    private static func trimStart(_ s: [UInt16]) -> [UInt16] {
        var i = 0
        while i < s.count && (s[i] == ch(" ") || s[i] == ch("\t")) { i += 1 }
        return Array(s[i...])
    }

    private static func trimEnd(_ s: [UInt16]) -> [UInt16] {
        var e = s.count
        while e > 0 && (s[e - 1] == ch(" ") || s[e - 1] == ch("\t")) { e -= 1 }
        return Array(s[0..<e])
    }

    /// A run of `*` or `_`: its character, how many are left as text, and whether it can open or close emphasis.
    private final class Delimiter {
        let char: UInt16
        var count: Int
        let original: Int
        let canOpen: Bool
        let canClose: Bool
        /// Where its text starts in the output, once known.
        var outStart = 0

        init(_ char: UInt16, _ count: Int, _ original: Int, _ canOpen: Bool, _ canClose: Bool) {
            self.char = char
            self.count = count
            self.original = original
            self.canOpen = canOpen
            self.canClose = canClose
        }
    }

    /// One paragraph's inline text into `out`, with its emphasis as spans in `spans` (offsets into `out`).
    /// CommonMark's delimiter-run algorithm ("process emphasis"), without links, code spans or HTML,
    /// which Mermaid shows as written.
    private static func inline(_ text: [UInt16], _ out: inout [UInt16], _ spans: inout [TextSpan]) {
        // Pieces: text (an index into texts) or a delimiter (an index into delimiters), in order.
        var texts: [[UInt16]] = []
        var delimiters: [Delimiter] = []
        var pieceIsDelimiter: [Bool] = []
        var pieceIndex: [Int] = []
        var buffer: [UInt16] = []
        var i = 0
        let n = text.count
        func flushText() {
            if buffer.isEmpty { return }
            pieceIsDelimiter.append(false)
            pieceIndex.append(texts.count)
            texts.append(buffer)
            buffer.removeAll()
        }
        while i < n {
            let c = text[i]
            if c == ch("\\") && i + 1 < n && isAsciiPunctuation(text[i + 1]) {
                buffer.append(text[i + 1])
                i += 2
                continue
            }
            if c == ch("*") || c == ch("_") {
                var k = i
                while k < n && text[k] == c { k += 1 }
                let before = i == 0 ? ch(" ") : text[i - 1]
                let after = k >= n ? ch(" ") : text[k]
                let leftFlanking = !isWhite(after) && (!isPunctuation(after) || isWhite(before) || isPunctuation(before))
                let rightFlanking = !isWhite(before) && (!isPunctuation(before) || isWhite(after) || isPunctuation(after))
                let canOpen: Bool
                let canClose: Bool
                if c == ch("*") {
                    canOpen = leftFlanking
                    canClose = rightFlanking
                } else {
                    canOpen = leftFlanking && (!rightFlanking || isPunctuation(before))
                    canClose = rightFlanking && (!leftFlanking || isPunctuation(after))
                }
                flushText()
                pieceIsDelimiter.append(true)
                pieceIndex.append(delimiters.count)
                delimiters.append(Delimiter(c, k - i, k - i, canOpen, canClose))
                i = k
                continue
            }
            buffer.append(c)
            i += 1
        }
        flushText()

        // Process emphasis, as CommonMark does: each closer, first to last, with the nearest opener before
        // it that matches. The delimiters still in play are a linked list, and the search for an opener
        // stops where an earlier search for the same kind of closer failed, so this is linear.
        let count = delimiters.count
        var prev = (0..<count).map { $0 - 1 }
        var next = (0..<count).map { $0 + 1 < count ? $0 + 1 : -1 }
        func remove(_ k: Int) {
            let p = prev[k]
            let q = next[k]
            if p >= 0 { next[p] = q }
            if q >= 0 { prev[q] = p }
        }
        // By character, by whether the closer can open, and by its length mod 3.
        var bottom = [Int](repeating: -1, count: 12)
        var matchOpener: [Int] = []
        var matchCloser: [Int] = []
        var matchStrong: [Bool] = []
        var current = count > 0 ? 0 : -1
        while current >= 0 {
            let d = delimiters[current]
            if !d.canClose {
                current = next[current]
                continue
            }
            let key = (d.char == ch("*") ? 0 : 6) + (d.canOpen ? 3 : 0) + d.original % 3
            var opener = prev[current]
            var found = -1
            while opener >= 0 && opener > bottom[key] {
                let o = delimiters[opener]
                if o.char == d.char && o.canOpen {
                    // The rule of 3.
                    let both = o.canClose || d.canOpen
                    if !both || (o.original + d.original) % 3 != 0 || (o.original % 3 == 0 && d.original % 3 == 0) {
                        found = opener
                        break
                    }
                }
                opener = prev[opener]
            }
            if found < 0 {
                bottom[key] = prev[current]
                let after = next[current]
                if !d.canOpen { remove(current) }
                current = after
                continue
            }
            let o = delimiters[found]
            let strong = o.count >= 2 && d.count >= 2
            let use = strong ? 2 : 1
            o.count -= use
            d.count -= use
            matchOpener.append(found)
            matchCloser.append(current)
            matchStrong.append(strong)
            // The delimiters between them are out of play.
            next[found] = current
            prev[current] = found
            if o.count == 0 { remove(found) }
            if d.count == 0 {
                let after = next[current]
                remove(current)
                current = after
            }
        }

        // The output, and where each delimiter's leftover text starts.
        let base = out.count
        for p in 0..<pieceIsDelimiter.count {
            if pieceIsDelimiter[p] {
                let d = delimiters[pieceIndex[p]]
                d.outStart = out.count
                for _ in 0..<d.count { out.append(d.char) }
            } else {
                out.append(contentsOf: texts[pieceIndex[p]])
            }
        }
        if matchOpener.isEmpty { return }
        // Bold and italic depth per unit, then runs.
        let length = out.count - base
        var bold = [Int](repeating: 0, count: length + 1)
        var italic = [Int](repeating: 0, count: length + 1)
        for m in 0..<matchOpener.count {
            let o = delimiters[matchOpener[m]]
            let c = delimiters[matchCloser[m]]
            let s = o.outStart + o.count - base
            let e = c.outStart - base
            if e <= s || s < 0 || e > length { continue }
            if matchStrong[m] {
                bold[s] += 1
                bold[e] -= 1
            } else {
                italic[s] += 1
                italic[e] -= 1
            }
        }
        var b = 0
        var it = 0
        var runStart = -1
        var runBold = false
        var runItalic = false
        for k in 0...length {
            if k < length {
                b += bold[k]
                it += italic[k]
            }
            let nb = k < length && b > 0
            let ni = k < length && it > 0
            if runStart >= 0 && (nb != runBold || ni != runItalic) {
                spans.append(TextSpan(base + runStart, base + k, TextStyle(weight: runBold ? strongWeight : 400, italic: runItalic)))
                runStart = -1
            }
            if runStart < 0 && (nb || ni) {
                runStart = k
                runBold = nb
                runItalic = ni
            }
        }
    }

    private static func isWhite(_ c: UInt16) -> Bool {
        c == ch(" ") || c == ch("\t") || c == ch("\n") || c == ch("\r") || c == 0x0C || c == 0xA0 ||
            (c >= 0x2000 && c <= 0x200A) || c == 0x3000 || c == 0x202F || c == 0x205F || c == 0x1680
    }

    private static func isAsciiPunctuation(_ c: UInt16) -> Bool {
        (c >= ch("!") && c <= ch("/")) || (c >= ch(":") && c <= ch("@")) || (c >= ch("[") && c <= ch("`")) || (c >= ch("{") && c <= ch("~"))
    }

    /// ASCII punctuation, and the general punctuation and symbol blocks (an approximation of Unicode's P and S classes).
    private static func isPunctuation(_ c: UInt16) -> Bool {
        isAsciiPunctuation(c) || (c >= 0xA1 && c <= 0xBF) || c == 0xD7 || c == 0xF7 || (c >= 0x2010 && c <= 0x2027) ||
            (c >= 0x2030 && c <= 0x205E) || (c >= 0x3001 && c <= 0x3003) || (c >= 0x3008 && c <= 0x3011)
    }
}
