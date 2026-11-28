import CryptoKit
import Foundation
import Testing

@_spi(Preview) @testable import MerfolkCore

/// The cross-language differential's Swift side (tools/xfuzz/README.md), run by `tools/xfuzz/xfuzz.py`:
/// off unless `MERFOLK_XFUZZ_DIR` names a directory. Runs every input in `<dir>/inputs/<id>/`
/// (`source.mmd`, `steps.json`, `viewports.json`, `input.json`) through every stage the conformance
/// runner has, serialised with the corpus's canonical writer, so the Kotlin side's must be
/// byte-identical. By default it writes `<dir>/swift.tsv`: `id<TAB>stage<TAB>digest` per line, sorted,
/// the digest the first 16 hex digits of the SHA-256 of the stage's canonical JSON. With
/// `MERFOLK_XFUZZ_FULL=1` it writes `<dir>/swift/<id>.json` instead, every stage in full, to see what
/// differs. Errors a stage throws go to `<dir>/swift/<id>.errors.txt` (not compared) and stand in the
/// JSON as `{"error": "<stage> failed"}`. Each input leaves `<dir>/swift/<id>.running` while it runs,
/// so after a trap the driver knows which inputs were in flight.
///
/// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/DifferentialDump.kt.
struct DifferentialTests {
    @Test func dump() throws {
        guard let path = ProcessInfo.processInfo.environment["MERFOLK_XFUZZ_DIR"] else { return }
        let dir = URL(fileURLWithPath: path)
        let inputs = dir.appendingPathComponent("inputs")
        let ids = try FileManager.default.contentsOfDirectory(atPath: inputs.path).filter { name in
            var isDir: ObjCBool = false
            return FileManager.default.fileExists(atPath: inputs.appendingPathComponent(name).path, isDirectory: &isDir) && isDir.boolValue
        }.sorted()
        let out = dir.appendingPathComponent(Fixtures.language)
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        let full = ProcessInfo.processInfo.environment["MERFOLK_XFUZZ_FULL"] == "1"
        let started = Date()
        let failed = Counter()
        let digests = Lines(ids.count)
        // Dispatch's worker threads have an iOS secondary thread's 512 KB stack, as the fuzzers use.
        DispatchQueue.concurrentPerform(iterations: ids.count) { i in
            let id = ids[i]
            let running = out.appendingPathComponent("\(id).running")
            FileManager.default.createFile(atPath: running.path, contents: nil)
            var errors = ""
            let json = Self.outputs(inputs.appendingPathComponent(id), &errors)
            if full {
                try? Json.write(json).write(to: out.appendingPathComponent("\(id).json"), atomically: true, encoding: .utf8)
            } else if case .object(let members) = json {
                var lines = ""
                for stage in Json.sortedKeys(members) {
                    lines += id + "\t" + stage + "\t" + Self.digest(Json.write(members[stage]!)) + "\n"
                }
                digests.set(i, lines)
            }
            let errorFile = out.appendingPathComponent("\(id).errors.txt")
            if errors.isEmpty {
                try? FileManager.default.removeItem(at: errorFile)
            } else {
                failed.add()
                try? errors.write(to: errorFile, atomically: true, encoding: .utf8)
            }
            try? FileManager.default.removeItem(at: running)
        }
        if !full {
            try digests.joined().write(to: dir.appendingPathComponent("\(Fixtures.language).tsv"), atomically: true, encoding: .utf8)
        }
        let seconds = Date().timeIntervalSince(started)
        print("xfuzz dump (\(Fixtures.language)): \(ids.count) inputs in \(String(format: "%.1f", seconds)) s, \(failed.value) with a stage error")
    }

    /// The first 16 hex digits of the SHA-256 of `text`'s UTF-8 bytes.
    static func digest(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    /// Every stage's output for the input in `inputDir`, as one object keyed by stage.
    static func outputs(_ inputDir: URL, _ errors: inout String) -> JsonValue {
        var now: Double?
        if let text = try? Fixtures.readText(inputDir.appendingPathComponent("input.json")), case .object(let meta)? = try? Json.parse(text),
            case .number(let token)? = meta["now"], let ms = Int64(token)
        {
            now = Double(ms)
        }
        let fixture = Fixtures.Fixture(
            name: inputDir.lastPathComponent, dir: inputDir, stages: [], pendingIn: [], mermaid: nil, mermaidException: nil, limits: Limits(),
            pendingReason: [:], now: now
        )
        var result: [String: JsonValue] = [:]
        func stage(_ name: String) {
            do {
                result[name] = try Fixtures.produce(fixture, name)
            } catch {
                errors += "\(name): \(error)\n"
                result[name] = .object(["error": .string("\(name) failed")])
            }
        }
        stage("diagnostics")
        stage("model")
        stage("estimate")
        stage("stream")
        var model: DiagramModel?
        do {
            model = try Fixtures.parseSource(fixture).lenient.model
        } catch {
            errors += "parse: \(error)\n"
        }
        if let model {
            stage("sceneDiagnostics")
            var scene: Scene?
            if case .flowchart = model {
                stage("layout")
                do {
                    scene = SceneBuilder.build(try Fixtures.plan(fixture), Theme.neoLite)
                } catch {
                    errors += "scene: \(error)\n"
                }
            } else {
                scene = Merfolk(limits: fixture.limits).scene(model, TestTextMeasurer(), now: fixture.now).scene
            }
            if let scene {
                stage("scene")
                result["hits"] = hits(scene)
            }
            stage("adapt")
        }
        return .object(result)
    }

    /// What a tap hits: at each element's bounds centre, exactly and within 8 points, and on a 6 by 6 grid.
    static func hits(_ scene: Scene) -> JsonValue {
        func id(_ s: String?) -> JsonValue { s.map { .string($0) } ?? .null }
        var centres: [JsonValue] = []
        for e in scene.elements {
            let x = e.bounds.x + e.bounds.width / 2.0
            let y = e.bounds.y + e.bounds.height / 2.0
            centres.append(.array([id(scene.hitTest(x, y, 0.0)), id(scene.hitTest(x, y, 8.0))]))
        }
        var grid: [JsonValue] = []
        for j in 0..<6 {
            for i in 0..<6 {
                grid.append(id(scene.hitTest(scene.width * (Double(i) + 0.5) / 6.0, scene.height * (Double(j) + 0.5) / 6.0, 4.0)))
            }
        }
        return .object(["centres": .array(centres), "grid": .array(grid)])
    }

    /// One text per input, written by the dump's worker threads.
    final class Lines: @unchecked Sendable {
        private let lock = NSLock()
        private var texts: [String]
        init(_ count: Int) { texts = [String](repeating: "", count: count) }
        func set(_ i: Int, _ text: String) {
            lock.lock()
            texts[i] = text
            lock.unlock()
        }
        func joined() -> String {
            lock.lock()
            defer { lock.unlock() }
            return texts.joined()
        }
    }

    /// A count shared by the dump's worker threads.
    final class Counter: @unchecked Sendable {
        private let lock = NSLock()
        private var count = 0
        func add() {
            lock.lock()
            count += 1
            lock.unlock()
        }
        var value: Int {
            lock.lock()
            defer { lock.unlock() }
            return count
        }
    }
}
