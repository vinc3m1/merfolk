import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore
import MerfolkGoldenSupport

// The scene.json reader the golden-image tests draw from (swift/TestSupport/MerfolkGoldenSupport;
// docs/testing.md, "Golden images") is the writer's exact inverse: every scene.json in the corpus and in
// the renderer's own set (conformance/render/) reads into a Scene that writes back to the same bytes.
// Same cases as kotlin/merfolk-core/src/test/.../conformance/SceneJsonReaderTest.kt.
struct SceneJsonReaderTests {
    @Test func everySceneJsonReadsBackToTheSameBytes() throws {
        let dir = ConformanceTests.conformanceDir()
        let files = sceneFiles(dir)
        #expect(files.count > 100, "expected the corpus's scene.json files, found \(files.count)")
        var failures: [String] = []
        for file in files {
            let text = try String(contentsOf: file, encoding: .utf8)
            let name = String(file.path.dropFirst(dir.path.count + 1))
            do {
                let written = Json.write(try SceneJson.scene(try SceneJsonReader.read(text)))
                if written != text { failures.append("\(name): \(firstDifference(text, written))") }
            } catch {
                failures.append("\(name): \(error)")
            }
        }
        print("scene.json reader (swift): \(files.count) files, \(failures.count) failed")
        #expect(failures.isEmpty, "\(failures.prefix(20).joined(separator: "\n"))")
    }

    @Test func malformedScenesSayWhere() {
        let text = """
            {"width": 1.000, "height": 1.000, "palettes": {"light": {}, "dark": {}}, "elements": [], \
            "report": {"adaptations": [], "measurerFallback": false}, "ops": [{"op": "blob"}]}
            """
        do {
            _ = try SceneJsonReader.read(text)
            Issue.record("expected an error")
        } catch let e as SceneJsonError {
            #expect(e.message == ".ops[0].op: unknown op \"blob\"")
        } catch {
            Issue.record("unexpected error \(error)")
        }
        #expect(throws: SceneJsonError.self) { try SceneJsonReader.read("{\"width\": 1.000") }
    }

    private func sceneFiles(_ dir: URL) -> [URL] {
        var out: [URL] = []
        for sub in ["fixtures", "render"] {
            let root = dir.appendingPathComponent(sub)
            guard let paths = FileManager.default.enumerator(atPath: root.path) else { continue }
            for case let path as String in paths where path == "scene.json" || path.hasSuffix("/scene.json") {
                out.append(root.appendingPathComponent(path))
            }
        }
        return out.sorted { $0.path < $1.path }
    }

    private func firstDifference(_ expected: String, _ actual: String) -> String {
        let e = expected.split(separator: "\n", omittingEmptySubsequences: false)
        let a = actual.split(separator: "\n", omittingEmptySubsequences: false)
        for i in 0..<max(e.count, a.count) {
            let el = i < e.count ? String(e[i]) : "<end>"
            let al = i < a.count ? String(a[i]) : "<end>"
            if el != al {
                return "first difference on line \(i + 1): expected \"\(el.trimmingCharacters(in: .whitespaces))\", wrote \"\(al.trimmingCharacters(in: .whitespaces))\""
            }
        }
        return "same lines"
    }
}
