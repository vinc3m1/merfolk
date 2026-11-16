/// The source after Mermaid's preprocessing, with a map back to the original offsets.
///
/// Steps, as `mermaid.parse` does them: line endings become `\n`; frontmatter at the start and
/// `%%{ … }%%` directives at a line start are cut out (and reported, since merfolk does not support
/// them yet); lines that start with `%%` plus at least one more character are comments and are removed
/// with their newline; leading white space is trimmed; and one `\n` is appended, as Mermaid does
/// before lexing.
///
/// All text is UTF-16 code units, so every offset is a UTF-16 offset.
///
/// Port changes line by line to `FlowSource.kt`.
final class FlowSource {
    private let original: [UInt16]

    /// The cleaned text. Always ends with the appended `\n`.
    let text: [UInt16]

    /// Index in `text` of the appended `\n`: anything from here on is not in the source.
    let virtualNewline: Int

    /// Frontmatter and directives that were cut out, as (start, end) pairs of original offsets.
    let frontmatter: [Int]?
    let directives: [[Int]]

    /// For each index of `text`, the original offset of its first unit.
    private let origStart: [Int]

    /// Original offsets where a line starts.
    private let lineStarts: [Int]

    /// An index was out of range: a bug, reported as MF9001 by the entry point.
    private(set) var faulted = false

    init(_ original: [UInt16]) {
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

        // 2. Regions to remove, as (start, end) pairs of indices into norm, in order.
        var removed: [Int] = []
        var pos = 0
        let fm = FlowSource.frontmatterEnd(norm)
        var fmRange: [Int]?
        if fm > 0 {
            removed.append(0)
            removed.append(fm)
            fmRange = [normOrig.checked(0, or: 0, fault: &fault), normOrig.checked(fm, or: 0, fault: &fault)]
            pos = fm
        }
        var directiveRanges: [[Int]] = []
        while pos < n {
            let lineStart = pos
            var q = pos
            while q < n && norm.checked(q, or: 0, fault: &fault) != ch("\n") && CharClasses.isJsSpace(norm.checked(q, or: 0, fault: &fault)) { q += 1 }
            var lineEnd = q
            while lineEnd < n && norm.checked(lineEnd, or: 0, fault: &fault) != ch("\n") { lineEnd += 1 }
            if FlowSource.startsWith(norm, "%%{", q) {
                let close = FlowSource.indexOf(norm, "}%%", q + 3)
                let end = close < 0 ? n : close + 3
                removed.append(q)
                removed.append(end)
                directiveRanges.append([normOrig.checked(q, or: 0, fault: &fault), normOrig.checked(end, or: 0, fault: &fault)])
                pos = end
                // The rest of the line after a directive is ordinary text.
                while pos < n && norm.checked(pos, or: 0, fault: &fault) != ch("\n") { pos += 1 }
                if pos < n { pos += 1 }
                continue
            }
            if FlowSource.startsWith(norm, "%%", q) && q + 2 < n && norm.checked(q + 2, or: 0, fault: &fault) != ch("\n") &&
                norm.checked(q + 2, or: 0, fault: &fault) != ch("{") {
                let end = lineEnd < n ? lineEnd + 1 : n
                removed.append(lineStart)
                removed.append(end)
                pos = end
                continue
            }
            pos = lineEnd < n ? lineEnd + 1 : n
        }

        // 3. Copy what is left, trimming leading white space, then append "\n".
        var out: [UInt16] = []
        out.reserveCapacity(n + 1)
        var map = [Int](repeating: 0, count: n + 2)
        var r = 0
        var k = 0
        var started = false
        while k < n {
            if r < removed.count && k >= removed.checked(r, or: 0, fault: &fault) {
                k = max(k, removed.checked(r + 1, or: n, fault: &fault))
                r += 2
                continue
            }
            let c = norm.checked(k, or: 0, fault: &fault)
            if !started && CharClasses.isJsSpace(c) {
                k += 1
                continue
            }
            started = true
            map.checkedSet(out.count, normOrig.checked(k, or: 0, fault: &fault), fault: &fault)
            out.append(c)
            k += 1
        }
        virtualNewline = out.count
        map.checkedSet(out.count, original.count, fault: &fault)
        out.append(ch("\n"))
        map.checkedSet(out.count, original.count, fault: &fault)
        text = out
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

    static func startsWith(_ s: [UInt16], _ prefix: String, _ at: Int) -> Bool {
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
