import Foundation
@_spi(Preview) @testable import MerfolkCore

// Loads, runs and compares conformance fixtures, following conformance/README.md.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/Fixtures.kt.

enum Fixtures {
    /// This implementation's name in `pendingIn`.
    static let language = "swift"
    static let languages = ["kotlin", "swift"]

    /// Geometry tolerance in thousandths: two steps of the three-decimal rounding.
    static let geometryTolerance: Int64 = 2

    /// Tolerance per stage file, in thousandths. Stages not listed here are not supported yet.
    private static let stageTolerance: [String: Int64] = ["measure": geometryTolerance]

    struct Fixture {
        let name: String
        let dir: URL
        let stages: [String]
        let pendingIn: [String]
    }

    enum Outcome { case passed, failed, pending, pendingButPassed }

    /// The pendingIn rule: a pending fixture must fail; one that passes fails the build.
    static func outcome(passed: Bool, pending: Bool) -> Outcome {
        if pending && passed { return .pendingButPassed }
        if pending { return .pending }
        if passed { return .passed }
        return .failed
    }

    /// Every directory under `fixtures/` that holds a `fixture.json`, sorted by relative path.
    static func discover(_ conformanceDir: URL) -> [String] {
        let root = conformanceDir.appendingPathComponent("fixtures")
        guard let paths = FileManager.default.enumerator(atPath: root.path) else { return [] }
        var names: [String] = []
        for case let path as String in paths where path == "fixture.json" || path.hasSuffix("/fixture.json") {
            var name = String(path.dropLast("fixture.json".count))
            if name.hasSuffix("/") { name.removeLast() }
            if !name.isEmpty { names.append(name) }
        }
        return names.sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
    }

    static func readText(_ url: URL) throws -> String {
        String(decoding: try Data(contentsOf: url), as: UTF8.self)
    }

    static func load(_ conformanceDir: URL, _ name: String) throws -> Fixture {
        let dir = conformanceDir.appendingPathComponent("fixtures").appendingPathComponent(name)
        guard case .object(let meta) = try Json.parse(readText(dir.appendingPathComponent("fixture.json"))) else {
            throw JsonError("fixture.json is not an object")
        }
        let stages = try stringList(meta["stages"], "stages")
        if stages.isEmpty { throw JsonError("stages is empty") }
        let pendingIn = meta["pendingIn"] != nil ? try stringList(meta["pendingIn"], "pendingIn") : []
        for language in pendingIn where !languages.contains(language) {
            throw JsonError("unknown language in pendingIn: \(language)")
        }
        return Fixture(name: name, dir: dir, stages: stages, pendingIn: pendingIn)
    }

    private static func stringList(_ value: JsonValue?, _ key: String) throws -> [String] {
        guard case .array(let items) = value else { throw JsonError("\(key) must be an array of strings") }
        return try items.map {
            guard case .string(let s) = $0 else { throw JsonError("\(key) must be an array of strings") }
            return s
        }
    }

    /// What one stage produced (nil if it could not run), and the problems found; none means it matched.
    struct StageResult {
        let actual: JsonValue?
        let problems: [String]
    }

    /// Runs `stage` and compares it with `<stage>.json`. `maxDiff` keeps the largest decimal difference seen.
    static func runStage(_ fixture: Fixture, _ stage: String, maxDiff: inout Int64) -> StageResult {
        guard let tolerance = stageTolerance[stage] else {
            return StageResult(actual: nil, problems: ["stage '\(stage)' is not supported in \(language) yet"])
        }
        let actual: JsonValue
        do {
            actual = try produce(fixture, stage)
        } catch {
            return StageResult(actual: nil, problems: ["stage '\(stage)' threw: \(error)"])
        }
        let expectedURL = fixture.dir.appendingPathComponent("\(stage).json")
        if !FileManager.default.fileExists(atPath: expectedURL.path) {
            return StageResult(actual: actual, problems: ["missing \(stage).json"])
        }
        let expected: JsonValue
        let written: JsonValue
        do {
            expected = try Json.parse(readText(expectedURL))
            // Compare what the canonical writer produces, so both sides are in three-decimal form.
            written = try Json.parse(Json.write(actual))
        } catch {
            return StageResult(actual: actual, problems: ["\(stage).json: \(error)"])
        }
        var problems: [String] = []
        compare(expected, written, path: stage, tolerance: tolerance, problems: &problems, maxDiff: &maxDiff)
        return StageResult(actual: actual, problems: problems)
    }

    private static func produce(_ fixture: Fixture, _ stage: String) throws -> JsonValue {
        switch stage {
        case "measure":
            return try measurementJson(TestTextMeasurer().measure(readRequest(fixture.dir.appendingPathComponent("request.json"))))
        default:
            throw JsonError("unsupported stage \(stage)")
        }
    }

    private static func readRequest(_ url: URL) throws -> TextRequest {
        guard case .object(let json) = try Json.parse(readText(url)) else { throw JsonError("request.json is not an object") }
        guard case .string(let text) = json["text"] else { throw JsonError("request.json: text must be a string") }
        guard case .number(let sizeToken) = json["size"], let size = Double(sizeToken) else {
            throw JsonError("request.json: size must be a number")
        }
        let maxWidth: Double
        switch json["maxWidth"] {
        case .null: maxWidth = .infinity
        case .number(let token):
            guard let value = Double(token) else { throw JsonError("request.json: maxWidth must be a number or null") }
            maxWidth = value
        default: throw JsonError("request.json: maxWidth must be a number or null")
        }
        return TextRequest(text, size: size, maxWidth: maxWidth)
    }

    static func measurementJson(_ m: TextMeasurement) throws -> JsonValue {
        .object([
            "width": try Json.decimal(m.width),
            "height": try Json.decimal(m.height),
            "overflowed": .bool(m.overflowed),
            "lines": .array(try m.lines.map { line in
                .object([
                    "start": Json.integer(line.start),
                    "end": Json.integer(line.end),
                    "width": try Json.decimal(line.width),
                    "ascent": try Json.decimal(line.ascent),
                    "descent": try Json.decimal(line.descent),
                    "baseline": try Json.decimal(line.baseline),
                ])
            }),
        ])
    }

    /// Compares `expected` with `actual`. Integers (no `.` or exponent) must match exactly; decimals must
    /// be in three-decimal form and within `tolerance` thousandths. Everything else is exact.
    static func compare(
        _ expected: JsonValue, _ actual: JsonValue, path: String, tolerance: Int64,
        problems: inout [String], maxDiff: inout Int64
    ) {
        switch expected {
        case .object(let e):
            guard case .object(let a) = actual else { return problems.append(mismatch(path, expected, actual)) }
            for key in Json.sortedKeys(e) {
                guard let expectedValue = e[key] else { continue }
                if let actualValue = a[key] {
                    compare(expectedValue, actualValue, path: "\(path).\(key)", tolerance: tolerance, problems: &problems, maxDiff: &maxDiff)
                } else {
                    problems.append("\(path).\(key): missing")
                }
            }
            for key in Json.sortedKeys(a) where e[key] == nil {
                problems.append("\(path).\(key): unexpected")
            }
        case .array(let e):
            guard case .array(let a) = actual else { return problems.append(mismatch(path, expected, actual)) }
            if e.count != a.count {
                problems.append("\(path): expected \(e.count) items, got \(a.count)")
                return
            }
            for i in e.indices {
                compare(e[i], a[i], path: "\(path)[\(i)]", tolerance: tolerance, problems: &problems, maxDiff: &maxDiff)
            }
        case .number(let e):
            guard case .number(let a) = actual else { return problems.append(mismatch(path, expected, actual)) }
            if isInteger(e) || isInteger(a) {
                if e != a { problems.append("\(path): expected \(e), got \(a)") }
                return
            }
            guard let em = thousandths(e), let am = thousandths(a) else {
                problems.append("\(path): decimals must have one to three decimal places, got expected \(e), actual \(a)")
                return
            }
            let diff = abs(em - am)
            if diff > maxDiff { maxDiff = diff }
            if diff > tolerance { problems.append("\(path): expected \(e), got \(a)") }
        default:
            if expected != actual { problems.append(mismatch(path, expected, actual)) }
        }
    }

    private static func mismatch(_ path: String, _ expected: JsonValue, _ actual: JsonValue) -> String {
        "\(path): expected \(Json.write(expected).dropLast()), got \(Json.write(actual).dropLast())"
    }

    private static func isInteger(_ token: String) -> Bool {
        !token.contains { $0 == "." || $0 == "e" || $0 == "E" }
    }

    /// `-12.5` → -12500. Nil unless the token is `-?digits.digits` with one to three decimals.
    static func thousandths(_ token: String) -> Int64? {
        var body = Substring(token)
        let negative = body.hasPrefix("-")
        if negative { body = body.dropFirst() }
        guard let dot = body.firstIndex(of: ".") else { return nil }
        let whole = body[..<dot]
        let fraction = body[body.index(after: dot)...]
        if whole.isEmpty || whole.count > 15 || fraction.isEmpty || fraction.count > 3 { return nil }
        let isDigit: (Character) -> Bool = { $0 >= "0" && $0 <= "9" }
        if !whole.allSatisfy(isDigit) || !fraction.allSatisfy(isDigit) { return nil }
        var padded = String(fraction)
        while padded.count < 3 { padded += "0" }
        guard let w = Int64(whole), let f = Int64(padded) else { return nil }
        let value = w * 1000 + f
        return negative ? -value : value
    }
}
