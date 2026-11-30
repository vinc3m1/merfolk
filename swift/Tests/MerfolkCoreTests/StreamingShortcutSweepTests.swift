import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// The streaming session's no-parse answer never changes a step. Port changes line by line to
// StreamingShortcutSweepTest.kt.
//
// Every conformance source (its first 1,500 units) streams in twice, as every prefix and in chunks of
// one to seven units, into a session with the no-parse answer and one without; the steps must be the
// same. By default every 32nd source, in path order; MERFOLK_STREAM_SWEEP=all runs every one (the
// nightly workflow does).
struct StreamingShortcutSweepTests {
    static let stride = 32
    static let cap = 1500

    @Test func theNoParseAnswerNeverChangesAStep() throws {
        let dir = ConformanceTests.conformanceDir().appendingPathComponent("fixtures")
        var files: [String] = []
        if let paths = FileManager.default.enumerator(atPath: dir.path) {
            for case let path as String in paths where path.hasSuffix("/source.mmd") { files.append(path) }
        }
        files.sort { $0.utf16.lexicographicallyPrecedes($1.utf16) }
        try #require(!files.isEmpty, "no sources found under \(dir.path)")
        let all = ProcessInfo.processInfo.environment["MERFOLK_STREAM_SWEEP"] == "all"
        var failures: [String] = []
        var count = 0
        for (index, name) in files.enumerated() {
            if !all && index % Self.stride != 0 { continue }
            count += 1
            let source = Self.capped(try Fixtures.readText(dir.appendingPathComponent(name)))
            for chunked in [false, true] {
                guard let difference = Self.firstDifference(source, Self.updates(source, chunked, index)) else { continue }
                failures.append("\(name) (\(chunked ? "chunks" : "every prefix")): \(difference)")
                break
            }
        }
        #expect(
            failures.isEmpty,
            "\(failures.count) of \(count) sources stream differently with the no-parse answer:\n\(failures.prefix(20).joined(separator: "\n"))"
        )
    }

    /// The first `cap` units of `source`, not splitting a surrogate pair.
    static func capped(_ source: String) -> [UInt16] {
        let units = Array(source.utf16)
        if units.count <= cap { return units }
        return Array(units[0..<(UTF16.isLeadSurrogate(units[cap - 1]) ? cap - 1 : cap)])
    }

    /// The streaming updates of `source`: every prefix that does not split a surrogate pair, or
    /// chunks of one to seven units (from `seed`), then the whole source as final.
    static func updates(_ source: [UInt16], _ chunked: Bool, _ seed: Int) -> [[UInt16]] {
        var out: [[UInt16]] = [[]]
        var state = UInt64(bitPattern: Int64(seed)) &* 2654435761 &+ 1
        var end = 0
        while end < source.count {
            var step = 1
            if chunked {
                state = state &* 6364136223846793005 &+ 1442695040888963407
                step = 1 + Int((state >> 33) % 7)
            }
            end = min(source.count, end + step)
            if end < source.count && UTF16.isLeadSurrogate(source[end - 1]) { end += 1 }
            out.append(Array(source[0..<end]))
        }
        return out
    }

    /// Where a session with the no-parse answer first answers `updates` differently from one without; nil when never.
    static func firstDifference(_ source: [UInt16], _ updates: [[UInt16]]) -> String? {
        let fast = StreamingSession()
        let slow = StreamingSession()
        slow.fastPath = false
        for k in 0...updates.count {
            let units = k < updates.count ? updates[k] : source
            let text = String(decoding: units, as: UTF16.self)
            let final = k == updates.count
            let a = describe(fast.update(text, isComplete: final))
            let b = describe(slow.update(text, isComplete: final))
            if a != b { return "at \(units.count) units ('\(tail(units))'): \(a), without it \(b)" }
        }
        return nil
    }

    static func describe(_ step: StreamStep) -> String {
        switch step {
        case .unchanged: return "unchanged"
        case .render(let r): return "render(\(r.source.utf16.count) units, isComplete=\(r.isComplete), directionHeld=\(r.directionHeld))"
        }
    }

    private static func tail(_ units: [UInt16]) -> String {
        let s = String(decoding: units.suffix(40), as: UTF16.self)
        return s.replacingOccurrences(of: "\n", with: "\\n").replacingOccurrences(of: "\r", with: "\\r")
    }
}
