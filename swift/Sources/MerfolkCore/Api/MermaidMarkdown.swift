// Markdown fences, a message split into its Markdown text and its mermaid fences
// (docs/design/2026-11-30-markdown-fences.md): stable tier. Port changes line by line to MermaidMarkdown.kt.
//
// Text is handled as UTF-16 code units, as Kotlin's strings are. One pass over the lines, keeping CommonMark's
// block quotes and list items (the containers) and the open leaf block (a paragraph or a fenced code block).

/// Splits a Markdown message into its Markdown text and its ```` ```mermaid ```` fences, so a host draws the
/// text with its Markdown library and each fence with a merfolk view. See ``split(_:isComplete:)``.
public enum MermaidMarkdown {
    /// The parts of `markdown`, in order: Markdown text, and each mermaid fence (a fenced code block whose
    /// info string's first word is `mermaid`, in any case) as a ``MarkdownPart/diagram(_:)``. Fences are read
    /// as CommonMark reads them: backticks or tildes, three or more; a longer outer fence holds shorter inner
    /// ones, so a mermaid example inside a ```` ````markdown ```` fence stays text; fences in list items and
    /// block quotes are found, without the containers' markers. Text that is only white space is left out.
    ///
    /// Pass the whole message so far on every update, with `isComplete` false while it is still arriving:
    /// an unclosed fence is then an incomplete diagram, and a last line that has not ended and could still
    /// open or close a fence (`` ``` ``, `` ```mer ``) is held back, in no part. With `isComplete` true every
    /// diagram is complete. Never traps on input; linear in the message's length.
    public static func split(_ markdown: String, isComplete: Bool = true) -> [MarkdownPart] {
        var fences = MarkdownFences(Array(markdown.utf16), isComplete)
        return fences.split()
    }
}

/// A piece of a Markdown message, from ``MermaidMarkdown/split(_:isComplete:)``: Markdown text, or a mermaid
/// fence's diagram.
public enum MarkdownPart: Hashable, Sendable {
    case text(Text)
    case diagram(Diagram)

    /// Where the part is in the message: UTF-16 offsets (end exclusive) and 1-based lines and columns, as a
    /// diagnostic's range. A diagram's runs from the start of its opening fence's line to the end of its
    /// closing fence's line, line break included. The parts are in order and do not overlap.
    public var range: SourceRange {
        switch self {
        case .text(let text): return text.range
        case .diagram(let diagram): return diagram.range
        }
    }

    /// Markdown text, for the host's Markdown library. It is the message's text as written, except that
    /// after a diagram that closed inside a list item, the lines that still continue the item lose its
    /// indentation (a block quote's `>` stays), so a paragraph there is not read as an indented code block.
    /// Tabs before a block's text (or in a line's indentation that decides what the line is) are spaces there,
    /// and a lazy line that would start a block there (a setext underline) is indented 4 columns more, so each
    /// reads as in the message. That text ends where a line leaves the item, and the next part starts there, so
    /// a later item of the list (`2. Next step`) is read as a list item, not as more of the text before it.
    ///
    /// Each text part is read alone, so a reference link (`[x][a]`, `[a]`) whose definition (`[a]: /url`) is in
    /// another part of the message is not a link in it. To keep such links, give the Markdown library the whole
    /// message's definitions: put the definition lines, in the message's order, and a blank line before each text
    /// part (a definition draws nothing), or pass them as the library's reference map where it takes one.
    public struct Text: Hashable, Sendable, CustomStringConvertible {
        public let markdown: String
        public let range: SourceRange

        init(_ markdown: String, _ range: SourceRange) {
            self.markdown = markdown
            self.range = range
        }

        public var description: String { "MarkdownPart.Text(\(range), \"\(markdown)\")" }
    }

    /// A mermaid fence: the `source` to draw, whether it `isComplete`, and its `index` for the view's content id.
    public struct Diagram: Hashable, Sendable, CustomStringConvertible {
        /// The fence's body, for a view's `setSource`: the lines between the opening and the closing fence,
        /// each with its line break, without the fence's indentation or the markers of the list items and
        /// block quotes it is in. An empty line after one that ends with a lone `\r` ends with `\r` too, so the
        /// two are not read as one `\r\n`. The message's last line, with no line break, that is empty once the
        /// indentation and markers are off is a line break, so it is not lost. While the message streams, its
        /// last line may not have ended.
        public let source: String
        /// True when the fence has closed (a closing fence, or the end of the list item or block quote it is
        /// in) or the whole message is complete. Pass it as the view's `isComplete`: a diagram that has closed
        /// finishes, and shows its errors, before the message ends.
        public let isComplete: Bool
        /// The fence's place among the message's mermaid fences, 0 for the first. It does not change as the
        /// message grows, so `"\(messageID)-\(index)"` is the view's content id.
        public let index: Int
        public let range: SourceRange
        // One entry per body line and one for the end of the body: the offset in `source`, the offset in the
        // message, and the message's line and column there.
        private let map: [Int]
        // The length of `source` in UTF-16 units.
        private let sourceLength: Int

        init(_ source: String, _ sourceLength: Int, _ isComplete: Bool, _ index: Int, _ range: SourceRange, _ map: [Int]) {
            self.source = source
            self.sourceLength = sourceLength
            self.isComplete = isComplete
            self.index = index
            self.range = range
            self.map = map
        }

        /// The message offset of `sourceOffset`, a UTF-16 offset in `source` (such as a diagnostic's start).
        /// An offset outside `source` is clamped to it.
        public func messageOffset(_ sourceOffset: Int) -> Int {
            let o = clamp(sourceOffset)
            let k = entry(o)
            return map[k + 1] + (o - map[k])
        }

        /// `range`, a range in `source` (a diagnostic's from `validate`, `parse` or a view), as the same place
        /// in the message: offsets, lines and columns. Only its offsets are read.
        public func messageRange(_ range: SourceRange) -> SourceRange {
            let s = clamp(range.start)
            let e = clamp(range.end)
            let ks = entry(s)
            let ke = entry(e)
            return SourceRange(
                start: map[ks + 1] + (s - map[ks]), end: map[ke + 1] + (e - map[ke]),
                startLine: map[ks + 2], startColumn: map[ks + 3] + (s - map[ks]), endLine: map[ke + 2], endColumn: map[ke + 3] + (e - map[ke])
            )
        }

        private func clamp(_ offset: Int) -> Int { offset < 0 ? 0 : (offset > sourceLength ? sourceLength : offset) }

        /// The index in `map` of the last entry at or before `offset`.
        private func entry(_ offset: Int) -> Int {
            var lo = 0
            var hi = map.count / 4 - 1
            while lo < hi {
                let mid = (lo + hi + 1) / 2
                if map[mid * 4] <= offset { lo = mid } else { hi = mid - 1 }
            }
            return lo * 4
        }

        public var description: String {
            "MarkdownPart.Diagram(#\(index), \(isComplete ? "complete" : "incomplete"), \(range), \"\(source)\")"
        }
    }
}

/// One split of a message (docs/design/2026-11-30-markdown-fences.md, "The rules").
struct MarkdownFences {
    /// At most this many containers are open at once; a marker past that is text.
    private static let maxDepth = 64

    /// `mermaid`, as UTF-16 units.
    private static let mermaid: [UInt16] = Array("mermaid".utf16)

    /// A block quote or a list item.
    private enum ContainerKind { case quote, item }

    /// An open container: its `kind`; an item's content indentation in columns, from where its marker's
    /// indentation starts; whether an item holds anything yet; and where its markers end on the current line:
    /// the unit (a tab partly taken is the tab) and the column.
    private struct Container {
        let kind: ContainerKind
        let width: Int
        var hasContent: Bool
        var markersPos: Int
        var markersColumn: Int
    }

    /// The open leaf block, which decides what the next line can be. Each line leaves one of these, so every
    /// kind of line is a decision about it.
    private enum Leaf {
        /// Nothing a line can continue: before the first line, and after a blank line, a heading (ATX or setext),
        /// a thematic break, an indented code block or a fence.
        case none
        /// A paragraph: a lazy line continues it, a setext underline makes it a heading, and an empty item or an
        /// ordered one that does not start at 1 cannot interrupt it.
        case paragraph
        /// A fenced code block.
        case fence(Fence)
    }

    /// A fenced code block: its character, length and indentation; and the diagram being read when it is a
    /// mermaid fence, nil for any other (whose lines are text).
    private struct Fence {
        let char: UInt16
        let length: Int
        let indent: Int
        let diagram: OpenDiagram?
    }

    /// A mermaid fence being read: where it starts, its body, the body's map (MarkdownPart.Diagram.map), and the
    /// place after its last line read (the opening fence's or the body's).
    private final class OpenDiagram {
        let start: Int
        let line: Int
        var body: [UInt16] = []
        var map: [Int] = []
        var afterOffset = 0
        var afterLine = 0
        var afterColumn = 0

        init(_ start: Int, _ line: Int) {
            self.start = start
            self.line = line
        }
    }

    private let text: [UInt16]
    private let isComplete: Bool
    private let n: Int

    // The open containers, outermost first; past `depth` are closed ones whose places are reused.
    private var containers: [Container] = []
    private var depth = 0

    // The current line, and the cursor on it: the next unit, its column (a tab runs to the next multiple of
    // 4), and whether the tab there is partly taken.
    private var lineStart = 0
    private var lineEnd = 0
    private var pos = 0
    private var col = 0
    private var partial = false

    private var leaf = Leaf.none

    // The open paragraph's text while it may still be only link reference definitions (its first line starts
    // with `[`): each line from its first unit that is not a space or tab, with `\n`, as CommonMark keeps it.
    private var paragraphText: [UInt16] = []
    private var mayBeDefinitions = false

    // The text part being gathered, from where it starts; and how many of the open containers held the last
    // diagram, whose list indentation the text after it loses.
    private var textOut: [UInt16] = []
    private var textStartOffset = 0
    private var textStartLine = 1
    private var textStartColumn = 1
    private var stripDepth = 0

    // The cursor of a text line being written without the list indentation: the next unit and its column.
    private var outPos = 0
    private var outColumn = 0

    // The place after the last line read.
    private var afterOffset = 0
    private var afterLine = 1
    private var afterColumn = 1

    private var parts: [MarkdownPart] = []
    private var diagrams = 0

    init(_ text: [UInt16], _ isComplete: Bool) {
        self.text = text
        self.isComplete = isComplete
        self.n = text.count
    }

    mutating func split() -> [MarkdownPart] {
        var start = 0
        var lineNo = 1
        while start < n {
            var end = start
            while end < n && text[end] != 0x0A && text[end] != 0x0D { end += 1 }
            let next = end == n ? n : (text[end] == 0x0D && end + 1 < n && text[end + 1] == 0x0A ? end + 2 : end + 1)
            // While streaming, a line has not ended until its line break has, and a lone \r at the very end may
            // still be the first half of \r\n.
            let unfinished = !isComplete && (end == n || (text[end] == 0x0D && end + 1 == n))
            if !line(start, end, next, lineNo, unfinished) { break }
            start = next
            lineNo += 1
        }
        if case .fence(let open) = leaf, let diagram = open.diagram {
            finishDiagram(diagram, diagram.afterOffset, diagram.afterLine, diagram.afterColumn, false)
        }
        flushText(afterOffset, afterLine, afterColumn)
        return parts
    }

    /// Reads one line; false when it is held back, which ends the split.
    private mutating func line(_ start: Int, _ end: Int, _ next: Int, _ lineNo: Int, _ unfinished: Bool) -> Bool {
        lineStart = start
        lineEnd = end
        pos = start
        col = 0
        partial = false
        // Continue the open containers.
        var matched = 0
        while matched < depth {
            if containers[matched].kind == .quote {
                if !quoteMarker() { break }
            } else {
                let ind = indent()
                if restBlank() {
                    if !containers[matched].hasContent { break }
                    advanceColumns(ind)
                } else if ind >= containers[matched].width {
                    advanceColumns(containers[matched].width)
                } else {
                    break
                }
            }
            containers[matched].markersPos = pos
            containers[matched].markersColumn = col
            matched += 1
        }
        let allMatched = matched == depth
        // Whether the line leaves a list item that was open before it, which its indentation kept it out of.
        let outOfItem = !allMatched && containers[matched].kind == .item
        // Only spaces so far where a container's markers should be: the line may still continue it.
        if unfinished && !allMatched && restBlank() { return false }
        if case .fence(let fence) = leaf {
            let diagram = fence.diagram
            if allMatched {
                if unfinished && mayClose(fence) { return false }
                if closingFence(fence) {
                    setAfter(start, end, next, lineNo)
                    leaf = .none
                    if let diagram {
                        finishDiagram(diagram, afterOffset, afterLine, afterColumn, true)
                        stripDepth = depth
                    } else {
                        appendText(start, next, matched, col + indent(), 0, 0)
                    }
                    return true
                }
                if let diagram {
                    advanceColumns(min(indent(), fence.indent))
                    addBodyLine(diagram, restStart(), end, next, lineNo)
                } else {
                    // CommonMark takes up to the fence's indentation off the line, and a tab it or the containers
                    // take in part is spaces. Whether a line closes the fence depends on its indentation being under
                    // 4 columns.
                    let taken = min(indent(), fence.indent)
                    let limit = closingRun(fence) ? 4 : 0
                    appendText(start, next, matched, col + (partial && taken == 0 ? 1 : taken), 0, limit)
                }
                setAfter(start, end, next, lineNo)
                return true
            }
            // The container the fence is in has ended, and the fence with it.
            leaf = .none
            if let diagram {
                finishDiagram(diagram, diagram.afterOffset, diagram.afterLine, diagram.afterColumn, true)
                stripDepth = matched
            }
        }
        // Whether the line leaves a list item that held the last diagram (which matters if it is not lazy).
        var leavesItem = false
        var i = matched
        while i < stripDepth {
            if containers[i].kind == .item { leavesItem = true }
            i += 1
        }
        // Open new containers. A line in every container of an open paragraph may interrupt it, but not with
        // an empty item or an ordered one that does not start at 1; or it may be its setext underline.
        let inParagraph = allMatched && isParagraph
        var opened = 0
        while matched + opened < Self.maxDepth {
            let ind = indent()
            if ind > 3 { break }
            let f = firstNonSpace()
            if f >= lineEnd { break }
            if text[f] == 0x3E {
                _ = quoteMarker()
                push(matched + opened, .quote, 0, false)
                opened += 1
                continue
            }
            let markerEnd = listMarkerEnd(f)
            if markerEnd < 0 || thematicBreak(f) { break }
            let empty = skipSpaces(markerEnd) >= lineEnd
            if inParagraph && opened == 0 && (empty || (isDigit(text[f]) && !isOne(f, markerEnd - 1))) { break }
            advanceColumns(ind)
            let markerWidth = markerEnd - pos
            pos = markerEnd
            col += markerWidth
            let spaces = indent()
            let width: Int
            if empty || spaces >= 5 {
                width = ind + markerWidth + 1
                if !empty { advanceColumns(1) }
            } else {
                width = ind + markerWidth + spaces
                advanceColumns(spaces)
            }
            push(matched + opened, .item, width, !empty)
            opened += 1
        }
        let blank = restBlank()
        if unfinished && mayOpenMermaid() { return false }
        // A paragraph's lazy continuation line keeps its containers open.
        let lazy = !allMatched && opened == 0 && isParagraph && !blank && !startsBlock()
        if !lazy {
            if stripDepth > matched {
                // The text after the diagram, read without the item's indentation, ends here: a host's Markdown
                // library reads each text part alone, and would take `2. Next` as more of a paragraph before it.
                if leavesItem { flushText(start, lineNo, 1) }
                stripDepth = matched
            }
            // A paragraph ends with its container, and cannot go on in a new one.
            if opened > 0 || !allMatched { leaf = .none }
            depth = matched + opened
        }
        if lazy {
            markContent()
            paragraphLine(true)
            appendText(start, next, matched, col + indent(), shieldColumns(matched), 0)
        } else if blank {
            leaf = .none
            // In an indented code block, a blank line's text starts 4 columns in.
            appendText(start, next, matched, col + min(indent(), 4), 0, 0)
        } else {
            let ind = indent()
            let f = firstNonSpace()
            let run = ind <= 3 ? fenceRun(f) : 0
            // Where the leaf's text starts: after the line's indentation, or 4 columns in for an indented code block.
            var textColumn = col + ind
            // The indentation that would make the line something else, when its widths still decide what it is.
            var limit = 0
            markContent()
            if run > 0 {
                let diagram = isMermaidInfo(f + run) ? startDiagram(start, lineNo) : nil
                leaf = .fence(Fence(char: text[f], length: run, indent: ind, diagram: diagram))
                if let diagram {
                    setAfter(start, end, next, lineNo)
                    diagram.afterOffset = afterOffset
                    diagram.afterLine = afterLine
                    diagram.afterColumn = afterColumn
                    return true
                }
            } else if ind >= 4 {
                // An indented code block, or a paragraph's continuation: the leaf stays as it was. A code line that
                // leaves an item is not indented as far as the item's width.
                if isParagraph {
                    paragraphLine(true)
                } else {
                    textColumn = col + 4
                    if outOfItem && opened == 0 { limit = containers[matched].width }
                }
            } else if atxHeading(f) || thematicBreak(f) {
                leaf = .none
            } else if inParagraph && opened == 0 && setextUnderline(f) {
                if mayBeDefinitions && onlyDefinitions() {
                    // CommonMark takes the definitions off first, and with nothing left the underline is the
                    // paragraph's text, which goes on; it cannot be a definition, nor can what follows it.
                    mayBeDefinitions = false
                    paragraphText.removeAll(keepingCapacity: true)
                } else {
                    // The paragraph is a heading now, which no line continues.
                    leaf = .none
                }
            } else {
                paragraphLine(isParagraph)
                leaf = .paragraph
            }
            appendText(start, next, matched, textColumn, 0, limit)
        }
        setAfter(start, end, next, lineNo)
        return true
    }

    /// Whether the open leaf is a paragraph.
    private var isParagraph: Bool {
        if case .paragraph = leaf { return true }
        return false
    }

    /// Sets the place after the line from `start` to `end` (its line break up to `next`).
    private mutating func setAfter(_ start: Int, _ end: Int, _ next: Int, _ lineNo: Int) {
        if next > end {
            afterOffset = next
            afterLine = lineNo + 1
            afterColumn = 1
        } else {
            afterOffset = end
            afterLine = lineNo
            afterColumn = end - start + 1
        }
    }

    private mutating func push(_ index: Int, _ kind: ContainerKind, _ width: Int, _ content: Bool) {
        if index > 0 && containers[index - 1].kind == .item { containers[index - 1].hasContent = true }
        let container = Container(kind: kind, width: width, hasContent: content, markersPos: pos, markersColumn: col)
        if index < containers.count { containers[index] = container } else { containers.append(container) }
    }

    /// The innermost container now holds something.
    private mutating func markContent() {
        if depth > 0 && containers[depth - 1].kind == .item { containers[depth - 1].hasContent = true }
    }

    /// The text line from `start` to `next`, without the list indentation of the containers that held the last
    /// diagram (their block quotes' markers stay). Once indentation is gone a tab after it may span other columns,
    /// so on such a line the tabs before `textColumn`, where its leaf block's text starts (all of a tab that runs
    /// past it), are written as the spaces they span in the message. A lazy line that would start a block without
    /// that indentation is written `shield` columns further in (one more after a `>` with no space, which takes
    /// one), where it is the paragraph's text again (see `shieldColumns`). A tab past `textColumn` is kept, so code
    /// shows as written, except in the indentation of a line whose width decides what it is: with a `limit` (0 for
    /// none), the line's indentation from the cursor reaching `limit` columns makes it something else (it would not
    /// close its fence, or would continue an item it leaves). When the tabs' widths in the text put it on the other
    /// side of `limit` than in the message, that indentation is the spaces it spans in the message too.
    private mutating func appendText(_ start: Int, _ next: Int, _ matched: Int, _ textColumn: Int, _ shield: Int, _ limit: Int) {
        let k = min(stripDepth, matched)
        var strips = shield > 0
        var i = 0
        while i < k {
            if containers[i].kind == .item { strips = true }
            i += 1
        }
        if !strips {
            Self.appendLine(&textOut, text, start, next)
            return
        }
        let before = textOut.count
        outPos = start
        outColumn = 0
        i = 0
        while i < k {
            if containers[i].kind == .quote { writeColumns(containers[i].markersColumn, false) }
            outPos = containers[i].markersPos
            outColumn = containers[i].markersColumn
            i += 1
        }
        // A `>` with no space after it would take the first of those columns as its own.
        let pad = shield > 0 && textOut.count > before && textOut.last == 0x3E ? shield + 1 : shield
        textOut.append(contentsOf: repeatElement(0x20, count: pad))
        writeColumns(textColumn, true)
        if limit > 0 && reachesInText(before, limit) != (indent() >= limit) { writeColumns(col + indent(), true) }
        Self.appendLine(&textOut, text, outPos, next)
        if textOut.count == before && next == lineEnd { Self.appendBreak(&textOut) }
    }

    /// Whether the line's indentation from the cursor reaches `limit` columns in the text being written (which holds
    /// `before` units before this line), where the tabs past the write cursor span their widths from the text's
    /// columns, not the message's.
    private func reachesInText(_ before: Int, _ limit: Int) -> Bool {
        // The columns the text has lost before the write cursor: the stripped indentation.
        let lost = outColumn - (textOut.count - before)
        var c = outColumn - lost
        var i = outPos
        while i < lineEnd && isSpace(text[i]) {
            c = text[i] == 0x09 ? (c / 4 + 1) * 4 : c + 1
            i += 1
        }
        return c - (col - lost) >= limit
    }

    /// Writes the line from the write cursor up to column `to`, each tab as the spaces it spans: the part of a tab
    /// before `to` when it runs past, or all of it when `wholeTabs`.
    private mutating func writeColumns(_ to: Int, _ wholeTabs: Bool) {
        while outColumn < to && outPos < lineEnd {
            if text[outPos] == 0x09 {
                let tabEnd = (outColumn / 4 + 1) * 4
                let stop = wholeTabs || tabEnd <= to ? tabEnd : to
                while outColumn < stop {
                    textOut.append(0x20)
                    outColumn += 1
                }
                if stop == tabEnd { outPos += 1 }
            } else {
                textOut.append(text[outPos])
                outPos += 1
                outColumn += 1
            }
        }
    }

    /// How many columns further in a lazy line, which matched only the first `matched` containers, is written in the
    /// text after a diagram, or 0 when it needs none. Where only list items are missing, once the indentation of those
    /// that held the diagram is gone the line continues as many of the items opened since as it is indented for; with
    /// less than 4 columns left it may then start a block, which a lazy line never does: a setext underline (when it
    /// is in every container of its paragraph), or, when the line is indented 4 or more in the message (which kept it
    /// from starting one there), a fence, a heading, a thematic break, a block quote or a list item. 4 columns more,
    /// and the widths of the items it falls short of, put it in every container with 4 left: the paragraph's text. A
    /// missing block quote's `>` keeps it lazy there.
    private func shieldColumns(_ matched: Int) -> Int {
        if matched >= stripDepth { return 0 }
        var width = 0
        var i = matched
        while i < depth {
            if containers[i].kind == .quote { return 0 }
            if i >= stripDepth { width += containers[i].width }
            i += 1
        }
        let ind = indent()
        // The columns left after the items it continues, which it takes in order.
        var rest = ind
        i = stripDepth
        while i < depth {
            if rest < containers[i].width { break }
            rest -= containers[i].width
            i += 1
        }
        if rest >= 4 { return 0 }
        let all = ind - rest == width
        let f = firstNonSpace()
        let opens = (all && setextUnderline(f))
            || (ind >= 4 && (fenceRun(f) > 0 || atxHeading(f) || thematicBreak(f) || text[f] == 0x3E || listMarkerEnd(f) >= 0))
        return opens ? 4 + width - (ind - rest) : 0
    }

    /// Writes the message's line from `from` to `next` (its end, line break included) to `out`. When `out` ends
    /// with a lone `\r` and the piece is an empty line's `\n` (its indentation or markers were taken off), the
    /// two would read as one `\r\n`, which merges two lines: the `\n` is written as `\r`, so the lines stay one
    /// to one with the message's. Static, with the text passed in: `out` may be `textOut`, and a method on `self`
    /// would copy it for every line.
    private static func appendLine(_ out: inout [UInt16], _ text: [UInt16], _ from: Int, _ next: Int) {
        if from < next && text[from] == 0x0A && out.last == 0x0D {
            out.append(0x0D)
            out.append(contentsOf: text[(from + 1)..<next])
        } else {
            out.append(contentsOf: text[from..<next])
        }
    }

    /// Ends `out` with a line break for the message's last line, which has none and is empty once its indentation
    /// or markers are off: written as nothing it would be lost, where CommonMark still reads a line (a fence's last,
    /// empty, line). `\r` after a lone `\r`, as in `appendLine`.
    private static func appendBreak(_ out: inout [UInt16]) {
        out.append(out.last == 0x0D ? 0x0D : 0x0A)
    }

    /// Ends the text part at the given place, where the next one starts: a part unless it is only white space.
    private mutating func flushText(_ offset: Int, _ line: Int, _ column: Int) {
        var blank = true
        for u in textOut where u != 0x20 && u != 0x09 && u != 0x0A && u != 0x0D {
            blank = false
            break
        }
        if !blank {
            let range = SourceRange(start: textStartOffset, end: offset, startLine: textStartLine, startColumn: textStartColumn, endLine: line, endColumn: column)
            parts.append(.text(MarkdownPart.Text(utf16String(textOut), range)))
        }
        textOut.removeAll(keepingCapacity: true)
        textStartOffset = offset
        textStartLine = line
        textStartColumn = column
    }

    /// A mermaid fence opens on the line at `start`: the text part before it ends.
    private mutating func startDiagram(_ start: Int, _ lineNo: Int) -> OpenDiagram {
        flushText(start, lineNo, 1)
        return OpenDiagram(start, lineNo)
    }

    /// A body line of `diagram`: from `contentStart`, after the markers and the fence's indentation, to `next`.
    private func addBodyLine(_ diagram: OpenDiagram, _ contentStart: Int, _ end: Int, _ next: Int, _ lineNo: Int) {
        diagram.map.append(diagram.body.count)
        diagram.map.append(contentStart)
        diagram.map.append(lineNo)
        diagram.map.append(contentStart - lineStart + 1)
        Self.appendLine(&diagram.body, text, contentStart, next)
        if contentStart == next { Self.appendBreak(&diagram.body) }
        if next > end {
            diagram.afterOffset = next
            diagram.afterLine = lineNo + 1
            diagram.afterColumn = 1
        } else {
            diagram.afterOffset = end
            diagram.afterLine = lineNo
            diagram.afterColumn = end - lineStart + 1
        }
    }

    /// `diagram` ends at the given place: `closed` by its closing fence or its container.
    private mutating func finishDiagram(_ diagram: OpenDiagram, _ offset: Int, _ line: Int, _ column: Int, _ closed: Bool) {
        diagram.map.append(diagram.body.count)
        diagram.map.append(diagram.afterOffset)
        diagram.map.append(diagram.afterLine)
        diagram.map.append(diagram.afterColumn)
        let range = SourceRange(start: diagram.start, end: offset, startLine: diagram.line, startColumn: 1, endLine: line, endColumn: column)
        parts.append(.diagram(MarkdownPart.Diagram(utf16String(diagram.body), diagram.body.count, closed || isComplete, diagrams, range, diagram.map)))
        diagrams += 1
        textStartOffset = offset
        textStartLine = line
        textStartColumn = column
    }

    /// Takes a block quote's marker: `>` after at most 3 columns, and one space or tab after it.
    private mutating func quoteMarker() -> Bool {
        let ind = indent()
        let f = firstNonSpace()
        if ind > 3 || f >= lineEnd || text[f] != 0x3E { return false }
        advanceColumns(ind)
        pos += 1
        col += 1
        partial = false
        if pos < lineEnd && isSpace(text[pos]) { advanceColumns(1) }
        return true
    }

    /// The end of the list marker at `f` (`-`, `+`, `*`, or 1 to 9 digits and `.` or `)`, then a space, a tab or the line's end), or -1.
    private func listMarkerEnd(_ f: Int) -> Int {
        let c = text[f]
        var i = f
        if c == 0x2D || c == 0x2B || c == 0x2A {
            i = f + 1
        } else {
            while i < lineEnd && isDigit(text[i]) { i += 1 }
            if i == f || i - f > 9 || i >= lineEnd || (text[i] != 0x2E && text[i] != 0x29) { return -1 }
            i += 1
        }
        return i >= lineEnd || isSpace(text[i]) ? i : -1
    }

    /// Whether the digits from `f` up to `end` (not included) are the number 1.
    private func isOne(_ f: Int, _ end: Int) -> Bool {
        var i = f
        while i < end - 1 {
            if text[i] != 0x30 { return false }
            i += 1
        }
        return text[end - 1] == 0x31
    }

    /// Three or more `-`, `*` or `_` from `f`, with only spaces and tabs between and after.
    private func thematicBreak(_ f: Int) -> Bool {
        if f >= lineEnd { return false }
        let c = text[f]
        if c != 0x2D && c != 0x2A && c != 0x5F { return false }
        var count = 0
        var i = f
        while i < lineEnd {
            let u = text[i]
            if u == c { count += 1 } else if !isSpace(u) { return false }
            i += 1
        }
        return count >= 3
    }

    /// One to six `#` from `f`, then a space, a tab or the line's end.
    private func atxHeading(_ f: Int) -> Bool {
        var i = f
        while i < lineEnd && text[i] == 0x23 { i += 1 }
        let count = i - f
        return count >= 1 && count <= 6 && (i >= lineEnd || isSpace(text[i]))
    }

    /// A setext heading's underline from `f`: a run of `=` or of `-`, then only spaces and tabs.
    private func setextUnderline(_ f: Int) -> Bool {
        if f >= lineEnd { return false }
        let c = text[f]
        if c != 0x3D && c != 0x2D { return false }
        var i = f
        while i < lineEnd && text[i] == c { i += 1 }
        return skipSpaces(i) >= lineEnd
    }

    /// The rest of the line, from its first unit that is not a space or tab, is the open paragraph's first line,
    /// or `more` of it: kept while the paragraph may still be only link reference definitions.
    private mutating func paragraphLine(_ more: Bool) {
        let f = firstNonSpace()
        if !more {
            paragraphText.removeAll(keepingCapacity: true)
            mayBeDefinitions = f < lineEnd && text[f] == 0x5B
        }
        if mayBeDefinitions {
            paragraphText.append(contentsOf: text[f..<lineEnd])
            paragraphText.append(0x0A)
        }
    }

    /// Whether the open paragraph is only link reference definitions, as CommonMark takes them off its start
    /// before a setext underline. Each is read once: the underline ends the paragraph or this text.
    private func onlyDefinitions() -> Bool {
        var i = 0
        while i < paragraphText.count {
            i = Self.definitionEnd(paragraphText, i)
            if i < 0 { return false }
        }
        return true
    }

    /// The end of the link reference definition at `start` in `s` (after its line break), or -1: a label, `:`, a
    /// destination, an optional title, then only spaces and tabs on the line. Each part may start on the next
    /// line. As commonmark.js 0.31 reads them, except that tabs count as spaces, as the spec and cmark 0.31.1 have it.
    private static func definitionEnd(_ s: [UInt16], _ start: Int) -> Int {
        let n = s.count
        // The label: `[`, at most 999 units with no unescaped bracket and not only white space, `]`.
        if s[start] != 0x5B { return -1 }
        var i = start + 1
        var blank = true
        while true {
            if i >= n || i - start > 1000 { return -1 }
            let c = s[i]
            if c == 0x5D { break }
            if c == 0x5B { return -1 }
            if c != 0x20 && c != 0x09 && c != 0x0A { blank = false }
            if c == 0x5C {
                if i + 1 >= n { return -1 }
                i += 1
            }
            i += 1
        }
        if blank || i + 1 >= n || s[i + 1] != 0x3A { return -1 }
        i = skipSpaceAndLine(s, i + 2)
        // The destination: `<…>` without line breaks or unescaped angle brackets, or units up to white space
        // with balanced parentheses (not empty).
        if i < n && s[i] == 0x3C {
            i += 1
            while true {
                if i >= n { return -1 }
                let c = s[i]
                if c == 0x3E { break }
                if c == 0x3C || c == 0x0A { return -1 }
                if c == 0x5C {
                    if i + 1 >= n || s[i + 1] == 0x0A { return -1 }
                    i += 1
                }
                i += 1
            }
            i += 1
        } else {
            let from = i
            var parens = 0
            while i < n {
                let c = s[i]
                if c == 0x5C && i + 1 < n && isPunctuation(s[i + 1]) {
                    i += 2
                } else if c == 0x28 {
                    parens += 1
                    i += 1
                } else if c == 0x29 {
                    if parens < 1 { break }
                    parens -= 1
                    i += 1
                } else if c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0B || c == 0x0C || c == 0x0D {
                    break
                } else {
                    i += 1
                }
            }
            if (i == from && (i >= n || s[i] != 0x29)) || parens != 0 { return -1 }
        }
        // The title, after a space, a tab or a line break: `"…"`, `'…'` or `(…)`; a definition whose title is not
        // the end of its line ends with its destination, if that is.
        let beforeTitle = i
        let t = skipSpaceAndLine(s, i)
        if t > beforeTitle && t < n {
            let close: UInt16
            switch s[t] {
            case 0x22: close = 0x22
            case 0x27: close = 0x27
            case 0x28: close = 0x29
            default: close = 0x20
            }
            var j = t + 1
            while close != 0x20 && j < n {
                let c = s[j]
                if c == close {
                    let end = definitionLineEnd(s, j + 1)
                    if end >= 0 { return end }
                    break
                }
                if close == 0x29 && c == 0x28 { break }
                if c == 0x5C { j += 1 }
                j += 1
            }
        }
        return definitionLineEnd(s, beforeTitle)
    }

    /// Spaces and tabs from `from` in `s`, then at most one line break and the spaces and tabs after it.
    private static func skipSpaceAndLine(_ s: [UInt16], _ from: Int) -> Int {
        var i = from
        while i < s.count && (s[i] == 0x20 || s[i] == 0x09) { i += 1 }
        if i < s.count && s[i] == 0x0A {
            i += 1
            while i < s.count && (s[i] == 0x20 || s[i] == 0x09) { i += 1 }
        }
        return i
    }

    /// After spaces and tabs from `from` in `s`, the end of the line (after its line break), or -1 if more follows.
    private static func definitionLineEnd(_ s: [UInt16], _ from: Int) -> Int {
        var i = from
        while i < s.count && (s[i] == 0x20 || s[i] == 0x09) { i += 1 }
        return i == s.count ? i : (s[i] == 0x0A ? i + 1 : -1)
    }

    /// ASCII punctuation, which a backslash escapes.
    private static func isPunctuation(_ u: UInt16) -> Bool {
        (u >= 0x21 && u <= 0x2F) || (u >= 0x3A && u <= 0x40) || (u >= 0x5B && u <= 0x60) || (u >= 0x7B && u <= 0x7E)
    }

    /// Whether the rest of the line starts another block (a fence, a heading, a thematic break), so is not a lazy line.
    private func startsBlock() -> Bool {
        if indent() > 3 { return false }
        let f = firstNonSpace()
        return fenceRun(f) > 0 || atxHeading(f) || thematicBreak(f)
    }

    /// The length of the opening fence at `f` (three or more backticks or tildes; no backtick after backticks), or 0.
    private func fenceRun(_ f: Int) -> Int {
        if f >= lineEnd { return 0 }
        let c = text[f]
        if c != 0x60 && c != 0x7E { return 0 }
        var i = f
        while i < lineEnd && text[i] == c { i += 1 }
        let run = i - f
        if run < 3 { return 0 }
        if c == 0x60 {
            while i < lineEnd {
                if text[i] == 0x60 { return 0 }
                i += 1
            }
        }
        return run
    }

    /// Whether the info string from `from` has `mermaid`, in any case, as its first word.
    private func isMermaidInfo(_ from: Int) -> Bool {
        let j = skipSpaces(from)
        var k = j
        while k < lineEnd && !isSpace(text[k]) { k += 1 }
        return k - j == Self.mermaid.count && matchesMermaid(j, k)
    }

    /// Whether the units from `from` to `to` are the start of `mermaid`, in any ASCII case.
    private func matchesMermaid(_ from: Int, _ to: Int) -> Bool {
        if to - from > Self.mermaid.count { return false }
        var i = from
        while i < to {
            var u = text[i]
            if u >= 0x41 && u <= 0x5A { u += 32 }
            if u != Self.mermaid[i - from] { return false }
            i += 1
        }
        return true
    }

    /// A closing fence for `fence`: its character, at least as many, after at most 3 columns, then only spaces and tabs.
    private func closingFence(_ fence: Fence) -> Bool {
        indent() <= 3 && closingRun(fence)
    }

    /// The rest of the line, after its indentation, is a run of `fence`'s character as long as its, then only spaces and tabs.
    private func closingRun(_ fence: Fence) -> Bool {
        let f = firstNonSpace()
        var i = f
        while i < lineEnd && text[i] == fence.char { i += 1 }
        if i - f < fence.length { return false }
        return skipSpaces(i) >= lineEnd
    }

    /// An unfinished line in `fence` that may still become its closing fence: spaces, perhaps a run of its character, spaces.
    private func mayClose(_ fence: Fence) -> Bool {
        var i = firstNonSpace()
        while i < lineEnd && text[i] == fence.char { i += 1 }
        return skipSpaces(i) >= lineEnd
    }

    /// An unfinished line that is, or may still become, an opening mermaid fence.
    private func mayOpenMermaid() -> Bool {
        if indent() > 3 { return false }
        let f = firstNonSpace()
        if f >= lineEnd { return true }
        let c = text[f]
        if c != 0x60 && c != 0x7E { return false }
        var i = f
        while i < lineEnd && text[i] == c { i += 1 }
        if i >= lineEnd { return true }
        if i - f < 3 { return false }
        if c == 0x60 {
            var k = i
            while k < lineEnd {
                if text[k] == 0x60 { return false }
                k += 1
            }
        }
        let j = skipSpaces(i)
        var k = j
        while k < lineEnd && !isSpace(text[k]) { k += 1 }
        // A word that has ended must be `mermaid`; one still arriving, the start of it.
        return k < lineEnd ? k - j == Self.mermaid.count && matchesMermaid(j, k) : matchesMermaid(j, k)
    }

    /// Columns of spaces and tabs from the cursor.
    private func indent() -> Int {
        var i = pos
        var c = col
        while i < lineEnd {
            let u = text[i]
            if u == 0x20 { c += 1 } else if u == 0x09 { c = (c / 4 + 1) * 4 } else { break }
            i += 1
        }
        return c - col
    }

    /// Takes `count` columns of spaces and tabs; a tab wider than what is left is taken in part.
    private mutating func advanceColumns(_ count: Int) {
        var left = count
        while left > 0 && pos < lineEnd {
            let u = text[pos]
            if u == 0x20 {
                pos += 1
                col += 1
                left -= 1
                partial = false
            } else if u == 0x09 {
                let tabEnd = (col / 4 + 1) * 4
                let width = tabEnd - col
                if width <= left {
                    pos += 1
                    col = tabEnd
                    left -= width
                    partial = false
                } else {
                    col += left
                    left = 0
                    partial = true
                }
            } else {
                break
            }
        }
    }

    /// Where the rest of the line starts as text: a tab partly taken is taken whole.
    private func restStart() -> Int { partial ? pos + 1 : pos }

    private func firstNonSpace() -> Int { skipSpaces(pos) }

    private func skipSpaces(_ from: Int) -> Int {
        var i = from
        while i < lineEnd && isSpace(text[i]) { i += 1 }
        return i
    }

    private func restBlank() -> Bool { firstNonSpace() >= lineEnd }

    private func isSpace(_ u: UInt16) -> Bool { u == 0x20 || u == 0x09 }

    private func isDigit(_ u: UInt16) -> Bool { u >= 0x30 && u <= 0x39 }
}
