import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Same tests as kotlin/merfolk-core/src/test/.../MarkdownSplitPropertyTest.kt, on the same messages.
// MermaidMarkdown.split on seeded random messages (MarkdownMessages.swift), beyond what the corpus's hand-written
// messages pin (conformance/fixtures/markdown/): setext headings, lists with diagrams and text after them, nested
// lists and quotes, fences left open, CR, CRLF and LF mixed, tabs. For each message, both splits keep the parts'
// rules and every prefix keeps the streaming promises (no diagram removed, index and start fixed, a complete
// diagram never changes, an incomplete one's source only grows), as the conformance runner checks them
// (MarkdownStage); and the complete split finds exactly the generator's diagrams, line for line, with a part
// starting at each line that leaves a list item that held one. The second test pins the messages and both splits
// of each, the same numbers as Kotlin's, so the two languages agree on them.
struct MarkdownSplitPropertyTests {
    private static let seed: Int32 = 20_261_201

    /// Messages a run checks: 300, or the `MERFOLK_MARKDOWN_MESSAGES` environment variable (the nightly run).
    private static let count: Int = {
        guard let text = ProcessInfo.processInfo.environment["MERFOLK_MARKDOWN_MESSAGES"], let n = Int(text), n > 0 else { return 300 }
        return n
    }()

    /// Added to the seed by the `MERFOLK_MARKDOWN_OFFSET` environment variable: the nightly run's number.
    private static let offset: Int32 = Int32(ProcessInfo.processInfo.environment["MERFOLK_MARKDOWN_OFFSET"] ?? "") ?? 0

    private static let maxMessages: Int = Int(ProcessInfo.processInfo.environment["MERFOLK_INVARIANT_MESSAGES"] ?? "") ?? 12

    /// The messages the pins cover, the first of the pinned seed.
    private static let pinned = 300
    private static let messagesPin = "73238 33d3ced2"
    private static let splitsPin = "376b151f"

    @Test func everyMessageKeepsTheSplittersPromises() {
        let gen = MarkdownMessages(Self.seed &+ Self.offset)
        var failures: [String] = []
        var count = 0
        for i in 0..<Self.count {
            let m = gen.next()
            let problem: String?
            do {
                problem = try Self.problem(m)
            } catch {
                problem = "\(error)"
            }
            guard let problem else { continue }
            count += 1
            if failures.count < Self.maxMessages {
                failures.append("message #\(i)" + (Self.offset != 0 ? " (MERFOLK_MARKDOWN_OFFSET=\(Self.offset))" : "") + ": \(problem)\n  \(Json.write(.string(m.text)))")
            }
        }
        if count > 0 {
            Issue.record(Comment(rawValue: "\(count) of \(Self.count) messages break a promise; the first \(failures.count):\n\n" + failures.joined(separator: "\n\n")))
        }
    }

    /// What is wrong with `m`'s splits, or nil.
    private static func problem(_ m: MarkdownMessage) throws -> String? {
        let units = Array(m.text.utf16)
        let complete = MermaidMarkdown.split(m.text, isComplete: true)
        let streaming = MermaidMarkdown.split(m.text, isComplete: false)
        try MarkdownStage.checkParts(units, complete)
        try MarkdownStage.checkParts(units, streaming)
        try MarkdownStage.checkPrefixes(units)
        let found = complete.compactMap { part -> MarkdownPart.Diagram? in
            if case .diagram(let d) = part { return d }
            return nil
        }
        let bodies = found.map { lines($0.source) }
        if bodies != m.diagrams { return "the diagrams are \(bodies), not \(m.diagrams)" }
        if found.contains(where: { !$0.isComplete }) { return "a diagram of the complete message is incomplete" }
        let streamed = streaming.filter { if case .diagram = $0 { return true } else { return false } }.count
        if streamed != m.diagrams.count { return "streaming, \(streamed) diagrams, not \(m.diagrams.count)" }
        let starts = Set(complete.map(\.range.start))
        for cut in m.cuts where !starts.contains(cut) {
            return "no part starts at \(cut), where a line leaves a list item that held a diagram (parts at \(complete.map(\.range.start)))"
        }
        return nil
    }

    /// A diagram's source as lines: cut at each line break, white space at their ends dropped, no line after the last break.
    private static func lines(_ source: String) -> [String] {
        let u = Array(source.utf16)
        var out: [String] = []
        var start = 0
        var i = 0
        func trimmed(_ a: Int, _ b: Int) -> String {
            var e = b
            while e > a, u[e - 1] == 0x20 || u[e - 1] == 0x09 { e -= 1 }
            return String(decoding: u[a..<e], as: UTF16.self)
        }
        while i < u.count {
            let c = u[i]
            if c == 0x0A || c == 0x0D {
                out.append(trimmed(start, i))
                if c == 0x0D && i + 1 < u.count && u[i + 1] == 0x0A { i += 1 }
                start = i + 1
            }
            i += 1
        }
        if start < u.count { out.append(trimmed(start, u.count)) }
        return out
    }

    @Test func bothLanguagesSplitTheMessagesAlike() {
        // FNV-1a (32 bits) over the messages' UTF-16 units, and over both splits of each as the corpus writes them,
        // each followed by the unit 0xFFFF; the same numbers in MarkdownSplitPropertyTest.kt.
        let gen = MarkdownMessages(Self.seed)
        var messages: UInt32 = 0x811c9dc5
        var splits: UInt32 = 0x811c9dc5
        var length = 0
        for _ in 0..<Self.pinned {
            let m = gen.next()
            for c in m.text.utf16 {
                messages = (messages ^ UInt32(c)) &* 16777619
                length += 1
            }
            messages = (messages ^ 0xFFFF) &* 16777619
            for complete in [true, false] {
                for c in Json.write(MarkdownStage.partsJson(MermaidMarkdown.split(m.text, isComplete: complete))).utf16 {
                    splits = (splits ^ UInt32(c)) &* 16777619
                }
                splits = (splits ^ 0xFFFF) &* 16777619
            }
        }
        #expect("\(length) \(String(messages, radix: 16))" == Self.messagesPin, "the messages")
        #expect(String(splits, radix: 16) == Self.splitsPin, "both splits of the messages")
    }
}
