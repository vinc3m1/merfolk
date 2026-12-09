/// The source after Mermaid's preprocessing, with a map back to the original offsets. Every diagram
/// family parses this text: `mermaid.parse` preprocesses the same way whatever the diagram type, and
/// `DiagramDetector.detect` reads its first word.
///
/// Steps, as `mermaid.parse` does them: line endings become `\n`, and in each `<tag …>` `="…"`
/// becomes `='…'` (Mermaid's cleanupText, `MermaidLexing.attributeQuotes`); frontmatter at the start and
/// every `%%{ … }%%` directive, wherever it starts, are cut out (`matchDirective`; the parser reads
/// them with `ConfigReader`); then lines that start with `%%` plus at least one more character, not
/// `{`, are comments and are removed with their newline (and any blank lines before them); leading white space is trimmed; the last `;` of a `style` or `classDef` line with a `#`
/// colour is dropped (Mermaid's encodeEntities, `styleSemicolons`); and one `\n` is appended, as
/// Mermaid does before lexing.
///
/// With `keepComments` the comment lines stay (Mermaid's `code.withComments`, which a diagram whose
/// database sets `preserveCommentsWhenParsing` parses: event modeling diagrams); `detectionText` then
/// has them too, so such a source is for a family's parser, never for `DiagramDetector`.
///
/// All text is UTF-16 code units, so every offset is a UTF-16 offset.
///
/// Port changes line by line to `MermaidSource.kt`.
final class MermaidSource {
    private let original: [UInt16]

    /// The cleaned text. Always ends with the appended `\n`.
    let text: [UInt16]

    /// Index in `text` of the appended `\n`: anything from here on is not in the source.
    let virtualNewline: Int

    /// Mermaid's `code.cleaned`: the text before encodeEntities and the appended `\n`, which Mermaid's
    /// detectType reads (`DiagramDetector.detect`). The same as `text` up to `virtualNewline` unless a
    /// style line lost a `;`.
    let detectionText: [UInt16]

    /// The original source with cleanupText's attribute quotes rewritten, at the same offsets: what the
    /// frontmatter and directive readers read (`frontmatter` and `directives` are offsets into it).
    let quotedSource: [UInt16]

    /// The frontmatter that was cut out, as a (start, end) pair of original offsets.
    let frontmatter: [Int]?

    /// The directives that were cut out, in order, each as original offsets: start, end, the type's
    /// start and end, the arguments' kind (`argsNone`, `argsWord` or `argsBody`) and their start
    /// and end (untrimmed).
    let directives: [[Int]]

    /// For each index of `text`, the original offset of its first unit.
    private let origStart: [Int]

    /// Original offsets where a line starts.
    private let lineStarts: [Int]

    /// An index was out of range: a bug, reported as MF9001 by the entry point.
    private(set) var faulted = false

    init(_ original: [UInt16], keepComments: Bool = false) {
        self.original = original
        var fault = false

        // 1. Line endings: "\r\n" and a lone "\r" become "\n".
        var norm: [UInt16] = []
        norm.reserveCapacity(original.count)
        var normOrig = [Int](repeating: 0, count: original.count + 1)
        var i = 0
        while i < original.count {
            let c = original.checked(i, or: 0, fault: &fault)
            normOrig.checkedSet(norm.count, i, fault: &fault)
            if c == ch("\r") {
                norm.append(ch("\n"))
                i += i + 1 < original.count && original.checked(i + 1, or: 0, fault: &fault) == ch("\n") ? 2 : 1
            } else {
                norm.append(c)
                i += 1
            }
        }
        normOrig.checkedSet(norm.count, original.count, fault: &fault)
        let n = norm.count

        // Then, still in cleanupText, `/<(\w+)([^>]*)>/g` rewrites `="([^"]*)"` as `='$1'` in each tag's
        // attributes. Each `"` becomes a `'` in place, so every offset stays.
        let quoted = MermaidLexing.attributeQuotes(norm)
        var rewritten: [UInt16]?
        for k in 0..<n {
            let q = quoted.checked(k, or: 0, fault: &fault)
            if q == norm[k] { continue }
            norm[k] = q
            if rewritten == nil { rewritten = original }
            let at = normOrig.checked(k, or: 0, fault: &fault)
            rewritten?.checkedSet(at, q, fault: &fault)
        }
        quotedSource = rewritten ?? original

        // 2. Frontmatter, then every directive wherever it starts (Mermaid's removeDirectives), as
        // (start, end) pairs of indices into norm, in order.
        var cut: [Int] = []
        var pos = 0
        let fm = MermaidSource.frontmatterEnd(norm)
        var fmRange: [Int]?
        if fm > 0 {
            cut.append(0)
            cut.append(fm)
            fmRange = [normOrig.checked(0, or: 0, fault: &fault), normOrig.checked(fm, or: 0, fault: &fault)]
            pos = fm
        }
        var directiveRanges: [[Int]] = []
        while pos < n {
            let at = MermaidSource.indexOf(norm, "%%{", pos)
            if at < 0 { break }
            guard let match = MermaidSource.matchDirective(norm, at) else {
                pos = at + 1
                continue
            }
            cut.append(at)
            cut.append(match.checked(0, or: n, fault: &fault))
            var range = [normOrig.checked(at, or: 0, fault: &fault)]
            for (k, value) in match.enumerated() {
                range.append(k == 3 ? value : normOrig.checked(value, or: 0, fault: &fault))
            }
            directiveRanges.append(range)
            pos = match.checked(0, or: n, fault: &fault)
        }

        // 3. What is left, then Mermaid's cleanupComments on it, `/^\s*%%(?!{)[^\n]+\n?/gm`: from a line
        // start (the start, or after `\n`, `\r`, U+2028 or U+2029, as JavaScript's multiline `^` takes
        // them), white space (newlines too), `%%`, at least one more character, not `{`, to the next
        // `\n` (U+2028 and U+2029 do not end it), and that `\n`, are removed. A blank line before a
        // comment goes with it, as the white space matches across it.
        var kept: [UInt16] = []
        kept.reserveCapacity(n)
        var keptNorm = [Int](repeating: 0, count: n + 1)
        var c0 = 0
        var k0 = 0
        while k0 < n {
            if c0 < cut.count && k0 >= cut.checked(c0, or: 0, fault: &fault) {
                k0 = max(k0, cut.checked(c0 + 1, or: n, fault: &fault))
                c0 += 2
                continue
            }
            keptNorm.checkedSet(kept.count, k0, fault: &fault)
            kept.append(norm.checked(k0, or: 0, fault: &fault))
            k0 += 1
        }
        let m = kept.count
        var removed: [Int] = []
        pos = keepComments ? m : 0
        while pos < m {
            let lineStart = pos
            var q = pos
            while q < m && CharClasses.isJsSpace(kept.checked(q, or: 0, fault: &fault)) { q += 1 }
            if MermaidSource.startsWith(kept, "%%", q) && q + 2 < m && kept.checked(q + 2, or: 0, fault: &fault) != ch("\n") &&
                kept.checked(q + 2, or: 0, fault: &fault) != ch("{") {
                var lineEnd = q + 2
                while lineEnd < m && kept.checked(lineEnd, or: 0, fault: &fault) != ch("\n") { lineEnd += 1 }
                let end = lineEnd < m ? lineEnd + 1 : m
                removed.append(lineStart)
                removed.append(end)
                pos = end
                continue
            }
            // Every line start up to q reaches the same q and fails too: the next try is a line start after it.
            var next = q > pos ? q + 1 : pos + 1
            while next < m && !CharClasses.isDotLineEnd(kept.checked(next - 1, or: 0, fault: &fault)) { next += 1 }
            pos = next
        }

        // 4. Copy the rest, trimming leading white space, then append "\n".
        var out: [UInt16] = []
        out.reserveCapacity(m + 1)
        var map = [Int](repeating: 0, count: m + 2)
        var r = 0
        var k = 0
        var started = false
        while k < m {
            if r < removed.count && k >= removed.checked(r, or: 0, fault: &fault) {
                k = max(k, removed.checked(r + 1, or: m, fault: &fault))
                r += 2
                continue
            }
            let c = kept.checked(k, or: 0, fault: &fault)
            if !started && CharClasses.isJsSpace(c) {
                k += 1
                continue
            }
            started = true
            map.checkedSet(out.count, normOrig.checked(keptNorm.checked(k, or: 0, fault: &fault), or: 0, fault: &fault), fault: &fault)
            out.append(c)
            k += 1
        }
        // 5. Mermaid's encodeEntities drops the last `;` of a line with a `style` or `classDef` colour.
        let cleaned = out
        let dropped = MermaidSource.styleSemicolons(out)
        if !dropped.isEmpty {
            var w = 0
            var d = 0
            for r in 0..<out.count {
                if d < dropped.count && dropped[d] == r {
                    d += 1
                    continue
                }
                out[w] = out[r]
                map.checkedSet(w, map.checked(r, or: 0, fault: &fault), fault: &fault)
                w += 1
            }
            out.removeLast(out.count - w)
        }
        virtualNewline = out.count
        map.checkedSet(out.count, original.count, fault: &fault)
        out.append(ch("\n"))
        map.checkedSet(out.count, original.count, fault: &fault)
        text = out
        detectionText = cleaned
        origStart = map
        frontmatter = fmRange
        directives = directiveRanges

        // Line starts in the original: after "\n", after "\r\n", after a lone "\r".
        var starts: [Int] = []
        starts.append(0)
        var j = 0
        while j < original.count {
            let c = original.checked(j, or: 0, fault: &fault)
            if c == ch("\n") {
                starts.append(j + 1)
            } else if c == ch("\r") {
                if j + 1 < original.count && original.checked(j + 1, or: 0, fault: &fault) == ch("\n") { j += 1 }
                starts.append(j + 1)
            }
            j += 1
        }
        lineStarts = starts
        faulted = fault
    }

    /// The original offset of text index `i`. The appended `\n` maps to the end of the source.
    func originalStart(_ i: Int) -> Int {
        i >= virtualNewline ? original.count : origStart.checked(i, or: 0, fault: &faulted)
    }

    /// The original offset just past text index `i`.
    func originalEnd(_ i: Int) -> Int {
        if i >= virtualNewline { return original.count }
        let o = origStart.checked(i, or: 0, fault: &faulted)
        if original.checked(o, or: 0, fault: &faulted) == ch("\r") && o + 1 < original.count &&
            original.checked(o + 1, or: 0, fault: &faulted) == ch("\n") { return o + 2 }
        return o + 1
    }

    /// A range of text indices `[start, end)` as an original source range.
    func range(_ start: Int, _ end: Int) -> SourceRange {
        let s = originalStart(start)
        let e = end <= start ? s : originalEnd(end - 1)
        return originalRange(s, max(s, e))
    }

    /// A range of original offsets with its lines and columns.
    func originalRange(_ start: Int, _ end: Int) -> SourceRange {
        let startLine = lineIndex(start)
        let endLine = lineIndex(end)
        return SourceRange(
            start: start, end: end,
            startLine: startLine + 1, startColumn: start - lineStarts.checked(startLine, or: 0, fault: &faulted) + 1,
            endLine: endLine + 1, endColumn: end - lineStarts.checked(endLine, or: 0, fault: &faulted) + 1
        )
    }

    private func lineIndex(_ offset: Int) -> Int {
        var lo = 0
        var hi = lineStarts.count - 1
        while lo < hi {
            let mid = (lo + hi + 1) / 2
            if lineStarts.checked(mid, or: 0, fault: &faulted) <= offset { lo = mid } else { hi = mid - 1 }
        }
        return lo
    }

    /// The `;` that Mermaid's encodeEntities removes, in order: on each line, `/style.*:\S*#.*;/` and then
    /// `/classDef.*:\S*#.*;/` each drop the last `;` of their match (so `style A fill:#f9f;` reads as
    /// `style A fill:#f9f`). A match runs from the first `style` (or `classDef`) on the line, needs a
    /// `:` after it with a `#` after that and no white space between, and ends at the last `;` after
    /// that `#`. Lines end where JavaScript's `.` stops.
    static func styleSemicolons(_ s: [UInt16]) -> [Int] {
        var dropped: [Int] = []
        var lineStart = 0
        let n = s.count
        while lineStart <= n {
            var lineEnd = lineStart
            while lineEnd < n && !isJsLineEnd(s[lineEnd]) { lineEnd += 1 }
            var first = -1
            for keyword in ["style", "classDef"] {
                let semi = matchEnd(s, lineStart, lineEnd, keyword, first)
                if semi >= 0 {
                    dropped.append(semi)
                    first = semi
                }
            }
            lineStart = lineEnd + 1
        }
        // parity: Ints: equal elements cannot be told apart.
        dropped.sort()
        return dropped
    }

    static let argsNone = 0
    static let argsWord = 1
    static let argsBody = 2

    /// Mermaid's directiveRegex at `at` (on `%%{`):
    /// `%%{\s*(?:(\w+)\s*:|(\w+))\s*(?:(\w+)|((?:(?!}%%).|\r?\n)*))?\s*(?:}%%)?`. Returns the match end,
    /// the type's start and end, the arguments' kind and their start and end, or nil when it does not
    /// match (no word after `%%{`). The body runs to `}%%`, to a U+2028 or U+2029 (which `.` does not
    /// match), or to the end of the text; the close is optional.
    static func matchDirective(_ s: [UInt16], _ at: Int) -> [Int]? {
        var fault = false
        let n = s.count
        var p = at + 3
        while p < n && CharClasses.isJsSpace(s.checked(p, or: 0, fault: &fault)) { p += 1 }
        let typeStart = p
        while p < n && CharClasses.isWord(s.checked(p, or: 0, fault: &fault)) { p += 1 }
        let typeEnd = p
        if typeEnd == typeStart { return nil }
        var q = p
        while q < n && CharClasses.isJsSpace(s.checked(q, or: 0, fault: &fault)) { q += 1 }
        if q < n && s.checked(q, or: 0, fault: &fault) == ch(":") { p = q + 1 }
        while p < n && CharClasses.isJsSpace(s.checked(p, or: 0, fault: &fault)) { p += 1 }
        let argsStart = p
        let kind: Int
        if p < n && CharClasses.isWord(s.checked(p, or: 0, fault: &fault)) {
            while p < n && CharClasses.isWord(s.checked(p, or: 0, fault: &fault)) { p += 1 }
            kind = argsWord
        } else {
            while p < n && !startsWith(s, "}%%", p) &&
                (s.checked(p, or: 0, fault: &fault) == ch("\n") || !CharClasses.isDotLineEnd(s.checked(p, or: 0, fault: &fault))) { p += 1 }
            kind = p > argsStart ? argsBody : argsNone
        }
        let argsEnd = p
        while p < n && CharClasses.isJsSpace(s.checked(p, or: 0, fault: &fault)) { p += 1 }
        if startsWith(s, "}%%", p) { p += 3 }
        return [p, typeStart, typeEnd, kind, argsStart, argsEnd]
    }

    private static func isJsLineEnd(_ c: UInt16) -> Bool { c == ch("\n") || c == ch("\r") || c == 0x2028 || c == 0x2029 }

    /// The `;` the keyword's regex drops on the line `start` to `end`, or -1. `skip` is a `;` an earlier
    /// regex already dropped (it is no longer in the text).
    private static func matchEnd(_ s: [UInt16], _ start: Int, _ end: Int, _ keyword: String, _ skip: Int) -> Int {
        let at = indexOf(Array(s[start..<end]), keyword, 0)
        if at < 0 { return -1 }
        var lastSemi = -1
        for i in start..<end where s[i] == ch(";") && i != skip {
            lastSemi = i
        }
        if lastSemi < 0 { return -1 }
        // A `:` after the keyword, then non-space characters to a `#` before the last `;`: one pass,
        // remembering whether a `:` came since the last white space (a scan from every `:` was
        // quadratic in the line's length).
        var colon = false
        var c = start + at + keyword.utf16.count
        while c < lastSemi {
            let u = s[c]
            if u == ch("#") && colon { return lastSemi }
            if u == ch(":") {
                colon = true
            } else if c != skip && CharClasses.isJsSpace(u) {
                colon = false
            }
            c += 1
        }
        return -1
    }

    static func startsWith(_ s: [UInt16], _ prefix: String, _ at: Int) -> Bool {
        // An ASCII prefix (every one the lexers pass) is compared byte by byte from its UTF-8 storage:
        // walking a String's UTF-16 view costs far more than the comparison, and the flowchart lexer
        // asks at every token. A byte past ASCII falls back to the UTF-16 view.
        let ascii: Bool? = prefix.utf8.withContiguousStorageIfAvailable { bytes -> Bool? in
            if at < 0 { return false }
            var i = at
            for b in bytes {
                if b >= 0x80 { return nil }
                if i >= s.count || s[i] != UInt16(b) { return false }
                i += 1
            }
            return true
        } ?? nil
        if let ascii { return ascii }
        let units = prefix.utf16
        if at < 0 || at + units.count > s.count { return false }
        var i = at
        for u in units {
            if i >= s.count || s[i] != u { return false }
            i += 1
        }
        return true
    }

    static func startsWith(_ s: [UInt16], _ prefix: [UInt16], _ at: Int) -> Bool {
        if at < 0 || at + prefix.count > s.count { return false }
        var i = at
        for u in prefix {
            if i >= s.count || s[i] != u { return false }
            i += 1
        }
        return true
    }

    static func indexOf(_ s: [UInt16], _ needle: String, _ from: Int) -> Int {
        var i = from
        let length = needle.utf16.count
        while i + length <= s.count {
            if startsWith(s, needle, i) { return i }
            i += 1
        }
        return -1
    }

    /// The first index of `unit` in `s` at or after `from`, or -1, as Kotlin's `String.indexOf(Char, from)`.
    static func indexOf(_ s: [UInt16], _ unit: UInt16, _ from: Int) -> Int {
        var i = max(from, 0)
        while i < s.count {
            if s[i] == unit { return i }
            i += 1
        }
        return -1
    }

    /// End of a frontmatter block at the start of `s`, or 0 if there is none. As Mermaid's
    /// matchFrontMatter: optional indent, `---`, white space up to a newline, then a later line
    /// that is the same indent and `---`, followed by white space that holds a newline.
    static func frontmatterEnd(_ s: [UInt16]) -> Int {
        var fault = false
        let n = s.count
        var cursor = 0
        while cursor < n && s.checked(cursor, or: 0, fault: &fault) != ch("\n") && CharClasses.isJsSpace(s.checked(cursor, or: 0, fault: &fault)) { cursor += 1 }
        if !startsWith(s, "---", cursor) { return 0 }
        var i = cursor + 3
        var openingEnd = -1
        while i < n && CharClasses.isJsSpace(s.checked(i, or: 0, fault: &fault)) {
            if s.checked(i, or: 0, fault: &fault) == ch("\n") && openingEnd < 0 { openingEnd = i }
            i += 1
        }
        if openingEnd < 0 { return 0 }
        let fence = s.checkedSlice(0, cursor, fault: &fault) + Array("---".utf16)
        var j = openingEnd + 1
        while j < n {
            if s.checked(j, or: 0, fault: &fault) == ch("\n") && startsWith(s, fence, j + 1) {
                var k = j + 1 + fence.count
                var lastBreak = -1
                while k < n && CharClasses.isJsSpace(s.checked(k, or: 0, fault: &fault)) {
                    if s.checked(k, or: 0, fault: &fault) == ch("\n") { lastBreak = k }
                    k += 1
                }
                if lastBreak >= 0 { return lastBreak + 1 }
            }
            j += 1
        }
        return 0
    }
}
