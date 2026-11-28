// Markdown string labels (`"`**bold** _italic_`"`): the text merfolk draws and its styled spans.
// Port changes line by line to MarkdownLabel.kt.
//
// Mermaid 12.2.0 draws a Markdown label with `markdownToHTML` (marked): paragraphs, `**strong**` and
// `*em*` (`__` and `_` too), backslash escapes, and line breaks where the source breaks the line. It
// shows any other block (a heading, a list, a quote, a rule) as its source text. This is the same subset;
// a paragraph's inline text is lexed as marked lexes it (`MarkedInline`), not by CommonMark's rules.
// Text is UTF-16 code units, so span offsets are UTF-16 offsets.

/// A Markdown label as drawn: `text` with bold and italic `spans` (weight 700 for strong, italic for emphasis).
struct MarkdownText {
    let text: String
    let spans: [TextSpan]
}

enum MarkdownLabel {
    /// Strong text's weight.
    static let strongWeight = 700

    /// `markdown` (trimmed, `<br>` already turned into `\n`) as drawn: blocks one per line, a paragraph's
    /// line breaks kept and its emphasis turned into spans, other blocks as written. Past the label length
    /// limit only its head is read, and the text drawn ends in `…` (``LabelLength``). Each paragraph's
    /// inline lexing is charged to `control`, when there is one (where a parser reads the label), a unit
    /// per UTF-16 unit.
    static func parse(_ markdown: String, _ control: Control? = nil) -> MarkdownText {
        let cut = LabelLength.isLong(markdown)
        let source = cut ? utf16String(LabelLength.head(Array(markdown.utf16.prefix(LabelLength.maxLength + 1)))) : markdown
        let drawn = parseWhole(source, control)
        if !cut { return drawn }
        return MarkdownText(text: drawn.text + LabelLength.marker, spans: drawn.spans)
    }

    private static func parseWhole(_ markdown: String, _ control: Control?) -> MarkdownText {
        let units = Array(markdown.utf16)
        var lines: [[UInt16]] = []
        var start = 0
        while true {
            let nl = MermaidSource.indexOf(units, ch("\n"), start)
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
                inline(sb, &out, &spans, control)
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

    /// One paragraph's inline text into `out`, with its emphasis as spans in `spans` (offsets into `out`):
    /// marked's inline lexer as Mermaid draws its tokens (`MarkedInline`).
    private static func inline(_ text: [UInt16], _ out: inout [UInt16], _ spans: inout [TextSpan], _ control: Control?) {
        let base = out.count
        var styles: [Int] = []
        MarkedInline.lex(text, &out, &styles, control)
        let length = out.count - base
        var runStart = -1
        var runStyle = 0
        for k in 0...length {
            let style = k < length && k < styles.count ? styles[k] : 0
            if runStart >= 0 && style != runStyle {
                let bold = runStyle & MarkedInline.bold != 0
                let italic = runStyle & MarkedInline.italic != 0
                spans.append(TextSpan(base + runStart, base + k, TextStyle(weight: bold ? strongWeight : 400, italic: italic)))
                runStart = -1
            }
            if runStart < 0 && style != 0 {
                runStart = k
                runStyle = style
            }
        }
    }
}
