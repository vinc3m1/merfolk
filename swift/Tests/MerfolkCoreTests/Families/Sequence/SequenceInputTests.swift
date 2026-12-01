import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/sequence/SequenceInputTest.kt.
// Hostile sequence diagram input: JSON nested deep, and one statement with many keys.
struct SequenceInputTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func parseBoth(_ source: String) -> (ParseResult, ParseResult) {
        let m = Merfolk()
        return (m.parse(source, mode: .strict), m.parse(source, mode: .lenient))
    }

    private func sequence(_ r: ParseResult) -> SequenceModel? {
        if case .sequence(let m) = r.model { return m }
        return nil
    }

    /// What a test on another thread found; written before the thread signals, read after.
    private final class Notes: @unchecked Sendable {
        var lines: [String] = []
    }

    /// Runs `body` on a thread with the 512 KB stack of Swift's cooperative pool, where the views render.
    private func onSmallStack(_ body: @escaping @Sendable () -> Void) {
        let done = DispatchSemaphore(value: 0)
        let thread = Thread {
            body()
            done.signal()
        }
        thread.stackSize = 512 * 1024
        thread.start()
        done.wait()
    }

    @Test func jsonNestedPastTheLimitIsIgnoredWithAWarning() {
        let n = 12000
        let source = "sequenceDiagram\nproperties A: " + String(repeating: "[", count: n) + String(repeating: "]", count: n)
            + "\nlinks A: {\"a\": " + String(repeating: "[", count: n) + String(repeating: "]", count: n) + "}\n"
        let outcome = Notes()
        onSmallStack {
            var notes: [String] = []
            let (strict, lenient) = parseBoth(source)
            guard let sm = sequence(strict), let lm = sequence(lenient) else {
                outcome.lines = ["no model"]
                return
            }
            // Comparing and hashing the models walks every value they keep; so does freeing them.
            if sm != lm { notes.append("models differ") }
            if sm.hashValue != lm.hashValue { notes.append("hashes differ") }
            notes.append(lenient.diagnostics.map { $0.code.code }.joined(separator: ","))
            notes.append("\(sm.participants[0].properties.count) \(sm.participants[0].linkValues.count)")
            if Merfolk().scene(.sequence(lm), TestTextMeasurer()).scene == nil { notes.append("no scene") }
            outcome.lines = notes
        }
        #expect(outcome.lines == ["MF2103,MF2103", "0 0"])
    }

    @Test func jsonAtTheLimitIsKept() {
        let ok = String(repeating: "[", count: JsJson.maxDepth) + String(repeating: "]", count: JsJson.maxDepth)
        let parsed = JsJson.parse(Array(ok.utf16))
        #expect(!parsed.tooDeep && parsed.value != nil)
        let deep = JsJson.parse(Array(("[" + ok + "]").utf16))
        #expect(deep.tooDeep && deep.value == nil)
    }

    @Test func oneStatementWithManyKeys() throws {
        // The parse and the scene charge their units, the same in Kotlin and Swift; their time per unit is
        // the performance gate's coverage check's (its hostile inputs `sequence properties of one long
        // string` and `of a wide list`, tools/perf/budget/inputs.py). The parse charges the statement's text
        // (a unit per 8 UTF-16 units) and the list's 24,901 values a unit per 64, with a check each.
        let m = Merfolk()
        let long = "sequenceDiagram\nproperties A: \"" + String(repeating: "x", count: 49000) + "\"\n"
        let wide = "sequenceDiagram\nproperties A: [" + String(repeating: "1,", count: 24900) + "1]\n"
        for (source, expected) in [(long, 6132), (wide, 6621)] {
            let (strict, lenient) = parseBoth(source)
            guard let lm = sequence(lenient) else { throw Failure(description: "no model") }
            #expect(sequence(strict) == lm)
            let parse = Control()
            _ = m.parse(source, control: parse)
            let scene = Control()
            #expect(m.scene(.sequence(lm), TestTextMeasurer(), control: scene).scene != nil)
            let units: [Int] = [parse.workUsed, scene.workUsed]
            #expect(units == [expected, 2])
            #expect(lm.participants[0].properties.count > 24000)
        }
        // Keys out of order still land in JavaScript's order.
        var o = JsObject()
        for k in ["b", "2", "a", "0", "1", "b", "4294967295", "10"] { o.set(Array(k.utf16), .str(Array(k.utf16))) }
        #expect((0..<o.count).map { utf16String(o.key($0)) } == ["0", "1", "2", "10", "b", "a", "4294967295"])
        #expect(o.get(Array("10".utf16)) == .str(Array("10".utf16)))
        #expect(o.get(Array("3".utf16)) == nil)
    }
}
