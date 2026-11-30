// The renderer's own test set, conformance/render/ (its README.md): committed scenes that the
// platform renderers draw into golden images. Port changes line by line to
// kotlin/merfolk-core/src/testFixtures/.../scenejson/RenderCases.kt.
import Foundation

/// One case: `name` is its directory relative to conformance/render/ (`flowchart/edge-labels`), `scene`
/// its `scene.json`. Each case is drawn once per scheme in `schemes` (`light`, `dark`) at `scale` pixels
/// per diagram point. With `scrollX` or `scrollY` (diagram points) it is drawn as a view shows it scrolled
/// that far left and up, with its pinned header and column (a sequence diagram's participants, a Gantt
/// chart's task names) drawn over it. With `high` it is drawn with high contrast: the contrast floor
/// (docs/design/2026-11-30-host-styling.md, section 3).
package struct RenderCase: Sendable {
    package let name: String
    package let description: String
    package let from: String?
    package let scene: URL
    package let schemes: [String]
    package let scale: Double
    package let scrollX: Double
    package let scrollY: Double
    package let high: Bool
}

package enum RenderCases {
    /// conformance/render/ in this checkout, found from this file's path; `MERFOLK_RENDER_DIR` overrides it.
    package static func renderDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["MERFOLK_RENDER_DIR"] { return URL(fileURLWithPath: override) }
        return repoRoot().appendingPathComponent("conformance/render")
    }

    /// The repository root, found from this source file's path (swift/TestSupport/MerfolkGoldenSupport/).
    package static func repoRoot() -> URL {
        URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    }

    /// Every directory under `renderDir` that holds a `case.json`, sorted by name.
    package static func load(_ renderDir: URL = renderDir()) throws -> [RenderCase] {
        guard let paths = FileManager.default.enumerator(atPath: renderDir.path) else { throw SceneJsonError("no render cases at \(renderDir.path)") }
        var cases: [RenderCase] = []
        for case let path as String in paths where path == "case.json" || path.hasSuffix("/case.json") {
            let name = String(path.dropLast("/case.json".count))
            cases.append(try load(renderDir, name))
        }
        return cases.sorted { $0.name.utf16.lexicographicallyPrecedes($1.name.utf16) }
    }

    private static func load(_ renderDir: URL, _ name: String) throws -> RenderCase {
        let dir = renderDir.appendingPathComponent(name)
        let text = try String(contentsOf: dir.appendingPathComponent("case.json"), encoding: .utf8)
        guard case .object(let pairs) = try MiniJson.parse(text) else { throw SceneJsonError("\(name)/case.json: expected an object") }
        var o: [String: MiniJson.Value] = [:]
        for (k, v) in pairs { o[k] = v }
        let known: Set<String> = ["description", "from", "fromAdapt", "schemes", "scale", "scrollX", "scrollY", "contrast"]
        let unknown = pairs.map(\.key).filter { !known.contains($0) }
        if !unknown.isEmpty { throw SceneJsonError("\(name)/case.json: unknown keys \(unknown)") }
        var schemes = ["light", "dark"]
        if case .array(let items) = o["schemes"] {
            schemes = try items.map {
                guard case .string(let s) = $0 else { throw SceneJsonError("\(name)/case.json: schemes must be strings") }
                return s
            }
        }
        if schemes.isEmpty || schemes.contains(where: { $0 != "light" && $0 != "dark" }) {
            throw SceneJsonError("\(name)/case.json: schemes must be light and/or dark")
        }
        guard case .string(let description) = o["description"] else { throw SceneJsonError("\(name)/case.json: description is required") }
        var contrast = "standard"
        if case .string(let c) = o["contrast"] { contrast = c }
        if contrast != "standard" && contrast != "high" { throw SceneJsonError("\(name)/case.json: contrast must be standard or high") }
        let scene = dir.appendingPathComponent("scene.json")
        guard FileManager.default.fileExists(atPath: scene.path) else { throw SceneJsonError("\(name): no scene.json") }
        func number(_ key: String, _ fallback: Double) -> Double {
            if case .number(let t) = o[key], let d = Double(t) { return d }
            return fallback
        }
        var from: String?
        if case .string(let f) = o["from"] { from = f }
        return RenderCase(
            name: name, description: description, from: from, scene: scene, schemes: schemes,
            scale: number("scale", 2), scrollX: number("scrollX", 0), scrollY: number("scrollY", 0), high: contrast == "high"
        )
    }
}

/// One end-to-end case in conformance/render/views/: `source` drawn by the platform's real view (the
/// parser, the platform measurer, the planner, the renderer) `width` points wide, once per scheme in
/// `schemes`. `name` is its directory name.
package struct ViewCase: Sendable {
    package let name: String
    package let description: String
    package let source: String
    package let width: Double
    package let schemes: [String]
}

package enum ViewCases {
    /// Every directory under `renderDir`/views that holds a `view.json`, sorted by name.
    package static func load(_ renderDir: URL = RenderCases.renderDir()) throws -> [ViewCase] {
        let views = renderDir.appendingPathComponent("views")
        let names = try FileManager.default.contentsOfDirectory(atPath: views.path)
        var cases: [ViewCase] = []
        for name in names where FileManager.default.fileExists(atPath: views.appendingPathComponent(name + "/view.json").path) {
            let dir = views.appendingPathComponent(name)
            let text = try String(contentsOf: dir.appendingPathComponent("view.json"), encoding: .utf8)
            guard case .object(let pairs) = try MiniJson.parse(text) else { throw SceneJsonError("views/\(name)/view.json: expected an object") }
            var o: [String: MiniJson.Value] = [:]
            for (k, v) in pairs { o[k] = v }
            let unknown = pairs.map(\.key).filter { !["description", "schemes", "width"].contains($0) }
            if !unknown.isEmpty { throw SceneJsonError("views/\(name)/view.json: unknown keys \(unknown)") }
            var schemes = ["light"]
            if case .array(let items) = o["schemes"] {
                schemes = try items.map {
                    guard case .string(let s) = $0 else { throw SceneJsonError("views/\(name)/view.json: schemes must be strings") }
                    return s
                }
            }
            if schemes.isEmpty || schemes.contains(where: { $0 != "light" && $0 != "dark" }) {
                throw SceneJsonError("views/\(name)/view.json: schemes must be light and/or dark")
            }
            guard case .string(let description) = o["description"] else { throw SceneJsonError("views/\(name)/view.json: description is required") }
            guard case .number(let w) = o["width"], let width = Double(w) else { throw SceneJsonError("views/\(name)/view.json: width is required") }
            let source = try String(contentsOf: dir.appendingPathComponent("source.mmd"), encoding: .utf8)
            cases.append(ViewCase(name: name, description: description, source: source, width: width, schemes: schemes))
        }
        return cases.sorted { $0.name.utf16.lexicographicallyPrecedes($1.name.utf16) }
    }
}
