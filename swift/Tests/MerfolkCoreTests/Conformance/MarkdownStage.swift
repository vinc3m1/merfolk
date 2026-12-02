import Foundation
@_spi(Preview) @testable import MerfolkCore

// The `markdown` stage (conformance/README.md): `MermaidMarkdown.split(message.txt, isComplete:)` for the message
// complete and still streaming, as `markdown.json`; and, not in the file, what the splitter promises, checked on
// both splits of every prefix of the message (docs/design/2026-11-30-markdown-fences.md). Port changes line by
// line to kotlin/merfolk-core/src/test/.../conformance/MarkdownStage.kt.

enum MarkdownStage {
    static let stage = "markdown"

    static func json(_ fixture: Fixtures.Fixture) throws -> JsonValue {
        let message = try Fixtures.readText(fixture.dir.appendingPathComponent("message.txt"))
        let complete = MermaidMarkdown.split(message, isComplete: true)
        let streaming = MermaidMarkdown.split(message, isComplete: false)
        let units = Array(message.utf16)
        try checkParts(units, complete)
        try checkParts(units, streaming)
        try checkPrefixes(units)
        return .object(["complete": partsJson(complete), "streaming": partsJson(streaming)])
    }

    static func partsJson(_ parts: [MarkdownPart]) -> JsonValue {
        .array(parts.map { part -> JsonValue in
            switch part {
            case .text(let text):
                return .object(["kind": .string("text"), "markdown": .string(text.markdown), "range": Fixtures.rangeJson(text.range)])
            case .diagram(let d):
                return .object([
                    "kind": .string("diagram"),
                    "index": Json.integer(d.index),
                    "isComplete": .bool(d.isComplete),
                    "source": .string(d.source),
                    "range": Fixtures.rangeJson(d.range),
                    "map": .array(mapPoints(Array(d.source.utf16)).map { o -> JsonValue in
                        let r = d.messageRange(SourceRange(start: o, end: o, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1))
                        return .object([
                            "source": Json.integer(o),
                            "offset": Json.integer(r.start),
                            "line": Json.integer(r.startLine),
                            "column": Json.integer(r.startColumn),
                        ])
                    }),
                ])
            }
        })
    }

    /// The start of each of `source`'s lines, and its end.
    private static func mapPoints(_ source: [UInt16]) -> [Int] {
        var points = [0]
        var i = 0
        while i < source.count {
            let c = source[i]
            if c == 0x0A || c == 0x0D {
                if c == 0x0D && i + 1 < source.count && source[i + 1] == 0x0A { i += 1 }
                if i + 1 < source.count { points.append(i + 1) }
            }
            i += 1
        }
        if points.last != source.count { points.append(source.count) }
        return points
    }

    /// The line and column of each offset of `text`, as merfolk's ranges count them.
    private static func positions(_ text: [UInt16]) -> ([Int], [Int]) {
        var lines = [Int](repeating: 0, count: text.count + 1)
        var columns = [Int](repeating: 0, count: text.count + 1)
        var line = 1
        var lineStart = 0
        var i = 0
        while i <= text.count {
            lines[i] = line
            columns[i] = i - lineStart + 1
            if i < text.count {
                let c = text[i]
                if c == 0x0A || (c == 0x0D && !(i + 1 < text.count && text[i + 1] == 0x0A)) {
                    line += 1
                    lineStart = i + 1
                }
            }
            i += 1
        }
        return (lines, columns)
    }

    private static func checkRange(_ what: String, _ r: SourceRange, _ at: ([Int], [Int]), _ length: Int) throws {
        if r.start < 0 || r.start > r.end || r.end > length { throw JsonError("\(what): range \(r) is not inside the message") }
        if at.0[r.start] != r.startLine || at.1[r.start] != r.startColumn || at.0[r.end] != r.endLine || at.1[r.end] != r.endColumn {
            throw JsonError("\(what): the lines and columns of \(r) do not match its offsets")
        }
    }

    /// Whether a source line is the message's text at its place, unit for unit, except for the one line break the
    /// splitter writes as another: an empty line `afterLoneCarriageReturn`, after a source line that ends with a
    /// lone `\r`, is `\r` in the source where the message has `\n`.
    static func sameLine(_ inMessage: ArraySlice<UInt16>, _ inSource: ArraySlice<UInt16>, _ afterLoneCarriageReturn: Bool) -> Bool {
        inMessage.elementsEqual(inSource) || (afterLoneCarriageReturn && Array(inSource) == [0x0D] && Array(inMessage) == [0x0A])
    }

    /// The parts are in order, inside the message and apart; ranges agree with offsets; indexes count from 0; each body line maps onto the same text.
    static func checkParts(_ message: [UInt16], _ parts: [MarkdownPart]) throws {
        let at = positions(message)
        var end = 0
        var index = 0
        for (i, part) in parts.enumerated() {
            let r = part.range
            try checkRange("part \(i)", r, at, message.count)
            if r.start < end { throw JsonError("part \(i) starts at \(r.start), before the previous part's end \(end)") }
            end = r.end
            guard case .diagram(let d) = part else { continue }
            if d.index != index { throw JsonError("diagram \(index) has index \(d.index)") }
            index += 1
            let source = Array(d.source.utf16)
            let points = mapPoints(source)
            for (k, a) in points.enumerated() {
                let r0 = d.messageRange(SourceRange(start: a, end: a, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1))
                if r0.start != d.messageOffset(a) { throw JsonError("diagram \(d.index): messageRange and messageOffset differ at \(a)") }
                try checkRange("diagram \(d.index) at \(a)", r0, at, message.count)
                if r0.start < r.start || r0.start > r.end { throw JsonError("diagram \(d.index): source offset \(a) maps outside the diagram") }
                if k + 1 >= points.count { break }
                let b = points[k + 1]
                let m = r0.start
                // The message's last line, with no line break and empty once its markers and indentation are off,
                // is a line break at the source's end.
                if m == message.count && b == source.count && b - a == 1 && (source[a] == 0x0A || source[a] == 0x0D) { break }
                if m + (b - a) > message.count || !sameLine(message[m..<(m + (b - a))], source[a..<b], a > 0 && source[a - 1] == 0x0D) {
                    throw JsonError("diagram \(d.index): source line at \(a) does not map onto the same text in the message")
                }
            }
        }
    }

    /// For each prefix of `message` that does not split a surrogate pair, both splits keep the rules above; and
    /// while streaming, diagrams are only added, keep their index and start, never change once complete, and an
    /// incomplete one's source only grows at its end.
    static func checkPrefixes(_ message: [UInt16]) throws {
        var previous: [MarkdownPart.Diagram] = []
        var end = 0
        while end <= message.count {
            defer { end += 1 }
            if end >= 1 && end < message.count && UTF16.isTrailSurrogate(message[end]) && UTF16.isLeadSurrogate(message[end - 1]) { continue }
            let prefix = Array(message[0..<end])
            let text = String(decoding: prefix, as: UTF16.self)
            let streaming = MermaidMarkdown.split(text, isComplete: false)
            try checkParts(prefix, streaming)
            try checkParts(prefix, MermaidMarkdown.split(text, isComplete: true))
            let diagrams = streaming.compactMap { part -> MarkdownPart.Diagram? in
                if case .diagram(let d) = part { return d }
                return nil
            }
            if diagrams.count < previous.count { throw JsonError("prefix \(end): \(diagrams.count) diagrams, \(previous.count) before") }
            for d in previous {
                let now = diagrams[d.index]
                if d.isComplete && now != d { throw JsonError("prefix \(end): complete diagram \(d.index) changed: \(d) to \(now)") }
                if now.range.start != d.range.start || !now.source.utf16.starts(with: d.source.utf16) {
                    throw JsonError("prefix \(end): diagram \(d.index) did not only grow: \(d) to \(now)")
                }
            }
            previous = diagrams
        }
    }
}
