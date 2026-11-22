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
    private static let stageTolerance: [String: Int64] = [
        "measure": geometryTolerance,
        "diagnostics": 0,
        "model": 0,
        "layout": geometryTolerance,
        "scene": geometryTolerance,
        "sceneDiagnostics": 0,
        "stream": 0,
        "estimate": geometryTolerance,
        "theme": 0,
        "adapt": geometryTolerance,
    ]

    /// `mermaid` is Mermaid 12.2.0's verdict on `source.mmd` ("accept" or "reject"); `mermaidException`
    /// explains why strict mode disagrees with it on purpose. `pendingReason` is, per language in
    /// `pendingIn`, why a pending `mermaidDb` fixture fails there (one of `MermaidOracle.categories`).
    struct Fixture {
        let name: String
        let dir: URL
        let stages: [String]
        let pendingIn: [String]
        let mermaid: String?
        let mermaidException: String?
        let limits: Limits
        let pendingReason: [String: String]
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
        let mermaid = try optionalString(meta, "mermaid")
        if let mermaid, mermaid != "accept" && mermaid != "reject" { throw JsonError("mermaid must be \"accept\" or \"reject\"") }
        if mermaid == nil && stages.contains("diagnostics") { throw JsonError("fixtures with a diagnostics stage need \"mermaid\"") }
        let mermaidException = try optionalString(meta, "mermaidException")
        if mermaid == nil && stages.contains(MermaidOracle.stage) { throw JsonError("fixtures with a \(MermaidOracle.stage) stage need \"mermaid\"") }
        let pendingReason = try readPendingReason(meta["pendingReason"], pendingIn)
        if stages.contains(MermaidOracle.stage) {
            for language in pendingIn where pendingReason[language] == nil {
                throw JsonError("pendingIn \(language) without pendingReason.\(language)")
            }
        }
        return Fixture(
            name: name, dir: dir, stages: stages, pendingIn: pendingIn, mermaid: mermaid,
            mermaidException: mermaidException, limits: try readLimits(meta["limits"]), pendingReason: pendingReason
        )
    }

    private static func optionalString(_ meta: [String: JsonValue], _ key: String) throws -> String? {
        guard let value = meta[key] else { return nil }
        guard case .string(let s) = value else { throw JsonError("\(key) must be a string") }
        return s
    }

    /// `"pendingReason": {"kotlin": "unsupported-edge"}`: a category for some of the languages in `pendingIn`.
    private static func readPendingReason(_ value: JsonValue?, _ pendingIn: [String]) throws -> [String: String] {
        guard let value else { return [:] }
        guard case .object(let obj) = value else { throw JsonError("pendingReason must be an object") }
        for key in Json.sortedKeys(obj) where !languages.contains(key) {
            throw JsonError("unknown language in pendingReason: \(key)")
        }
        var reasons: [String: String] = [:]
        for language in languages {
            guard let v = obj[language] else { continue }
            guard case .string(let reason) = v else { throw JsonError("pendingReason.\(language) must be a string") }
            if !MermaidOracle.categories.contains(reason) { throw JsonError("unknown pendingReason.\(language): \(reason)") }
            if !pendingIn.contains(language) { throw JsonError("pendingReason.\(language) without pendingIn \(language)") }
            reasons[language] = reason
        }
        return reasons
    }

    private static let limitKeys = ["maxSourceLength", "maxNodes", "maxEdges", "maxSubgraphDepth", "maxSubgraphs"]

    /// `"limits": {"maxSourceLength": 20, "maxNodes": 3, "maxEdges": 3, "maxSubgraphDepth": 2, "maxSubgraphs": 2}`, each optional.
    private static func readLimits(_ value: JsonValue?) throws -> Limits {
        let defaults = Limits()
        guard let value else { return defaults }
        guard case .object(let obj) = value else { throw JsonError("limits must be an object") }
        for key in Json.sortedKeys(obj) where !limitKeys.contains(key) {
            throw JsonError("unknown key in limits: \(key)")
        }
        func int(_ key: String, _ defaultValue: Int) throws -> Int {
            guard let v = obj[key] else { return defaultValue }
            // Kotlin's Int is 32 bits (toIntOrNull); accept the same range here.
            guard case .number(let token) = v, let n = Int32(token) else { throw JsonError("limits.\(key) must be an integer") }
            return Int(n)
        }
        return try Limits(
            maxSourceLength: try int("maxSourceLength", defaults.maxSourceLength),
            maxNodes: try int("maxNodes", defaults.maxNodes),
            maxEdges: try int("maxEdges", defaults.maxEdges),
            maxSubgraphDepth: try int("maxSubgraphDepth", defaults.maxSubgraphDepth),
            maxSubgraphs: try int("maxSubgraphs", defaults.maxSubgraphs)
        )
    }

    /// Parses `source.mmd` in both modes.
    struct Parsed {
        let strict: ParseResult
        let lenient: ParseResult
    }

    static func parseSource(_ fixture: Fixture) throws -> Parsed {
        let source = try readText(fixture.dir.appendingPathComponent("source.mmd"))
        let merfolk = Merfolk(limits: fixture.limits)
        return Parsed(strict: merfolk.parse(source, mode: .strict), lenient: merfolk.parse(source, mode: .lenient))
    }

    /// Strict mode must accept exactly when Mermaid does, unless the fixture says why not.
    static func oracleProblems(_ fixture: Fixture) -> [String] {
        guard let mermaid = fixture.mermaid else { return [] }
        let accepts: Bool
        do {
            accepts = !(try parseSource(fixture).strict.hasErrors)
        } catch {
            return ["oracle: parsing threw: \(error)"]
        }
        let agrees = accepts == (mermaid == "accept")
        let ours = accepts ? "accepts" : "rejects"
        if agrees && fixture.mermaidException != nil {
            return ["oracle: strict mode \(ours), as Mermaid does; remove mermaidException"]
        }
        if !agrees && fixture.mermaidException == nil {
            return ["oracle: strict mode \(ours) but Mermaid's verdict is \"\(mermaid)\"; fix it or add mermaidException"]
        }
        return []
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
        // Compared with Mermaid's recorded database, not with an expected file of its own: never regenerated.
        if stage == MermaidOracle.stage {
            do {
                return StageResult(actual: nil, problems: try MermaidOracle.evaluate(fixture).problems)
            } catch {
                return StageResult(actual: nil, problems: ["stage '\(stage)' threw: \(error)"])
            }
        }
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
        case "diagnostics":
            let parsed = try parseSource(fixture)
            return .object(["strict": diagnosticsJson(parsed.strict.diagnostics), "lenient": diagnosticsJson(parsed.lenient.diagnostics)])
        case "model":
            let parsed = try parseSource(fixture)
            // Strict mode gives no model after an error, and otherwise the same model as lenient mode.
            let strictModel = parsed.strict.model
            if parsed.strict.hasErrors && strictModel != nil { throw JsonError("strict mode has errors but a model") }
            if !parsed.strict.hasErrors && strictModel != parsed.lenient.model { throw JsonError("strict and lenient models differ") }
            return parseJson(parsed.lenient)
        case "layout":
            return try SceneJson.layout(plan(fixture))
        case "scene":
            return try SceneJson.scene(SceneBuilder.build(plan(fixture), Theme.neoLite))
        case "sceneDiagnostics":
            return try sceneDiagnosticsJson(fixture)
        case "stream":
            return try streamJson(fixture)
        case "estimate":
            return try estimateJson(fixture)
        case "theme":
            return try themeJson(fixture)
        case "adapt":
            return try adaptJson(fixture)
        default:
            throw JsonError("unsupported stage \(stage)")
        }
    }

    /// `sceneDiagnostics.json`: `Merfolk(limits).scene` of the lenient model with the test measurer, for
    /// a diagram that parses but cannot be drawn: whether there is a scene, and the diagnostics.
    private static func sceneDiagnosticsJson(_ fixture: Fixture) throws -> JsonValue {
        guard let model = try parseSource(fixture).lenient.model else { throw JsonError("source.mmd has no model") }
        let result = Merfolk(limits: fixture.limits).scene(model, TestTextMeasurer())
        return .object(["scene": .bool(result.scene != nil), "diagnostics": diagnosticsJson(result.diagnostics)])
    }

    /// The widths `estimate.json` is checked at: unbounded (`null`), and a phone's 320 points.
    private static let estimateWidths: [Int?] = [nil, 320]

    /// `estimate.json`: `Merfolk(limits).estimatedSize(source, width)` at each of `estimateWidths`.
    private static func estimateJson(_ fixture: Fixture) throws -> JsonValue {
        let source = try readText(fixture.dir.appendingPathComponent("source.mmd"))
        let merfolk = Merfolk(limits: fixture.limits)
        return .array(try estimateWidths.map { w in
            let size = merfolk.estimatedSize(source, width: w.map { Double($0) } ?? .infinity)
            return .object([
                "width": w.map { Json.integer($0) } ?? .null,
                "estimated": .object(["width": try Json.decimal(size.width), "height": try Json.decimal(size.height)]),
            ])
        })
    }

    /// `theme.json`: `ThemeResolver.resolve` of `overrides.json` (`{"scheme": "light"|"dark", "host":
    /// {name: colour}, "source": {name: colour}}`, the objects optional), each object's names in
    /// UTF-16 order: every resolved token as `#rrggbbaa`, and the diagnostics.
    private static func themeJson(_ fixture: Fixture) throws -> JsonValue {
        guard case .object(let json) = try Json.parse(readText(fixture.dir.appendingPathComponent("overrides.json"))) else {
            throw JsonError("overrides.json is not an object")
        }
        for key in Json.sortedKeys(json) where key != "scheme" && key != "host" && key != "source" {
            throw JsonError("overrides.json: unknown key \(key)")
        }
        let dark: Bool
        switch json["scheme"] {
        case .string("light"): dark = false
        case .string("dark"): dark = true
        default: throw JsonError("overrides.json: scheme must be \"light\" or \"dark\"")
        }
        let resolved = ThemeResolver.resolve(dark, try themeOverrides(json, "host"), try themeOverrides(json, "source"))
        var tokens: [String: JsonValue] = [:]
        for entry in resolved.entries {
            if tokens[entry.name] != nil { throw JsonError("token \(entry.name) resolved twice") }
            tokens[entry.name] = .string(entry.color.hex())
        }
        return .object(["tokens": .object(tokens), "diagnostics": diagnosticsJson(resolved.diagnostics)])
    }

    private static func themeOverrides(_ json: [String: JsonValue], _ key: String) throws -> [ThemeOverride] {
        guard let value = json[key] else { return [] }
        guard case .object(let obj) = value else { throw JsonError("overrides.json: \(key) must be an object") }
        return try Json.sortedKeys(obj).map { name in
            guard case .string(let colour) = obj[name] else { throw JsonError("overrides.json: \(key).\(name) must be a string") }
            return ThemeOverride(name, colour)
        }
    }

    /// One `update(source, isFinal)` call of a stream fixture.
    struct StreamInput {
        let source: String
        let isFinal: Bool
    }

    /// `steps.json`: `{"everyPrefix": true}` (every prefix of `source.mmd` that does not split a
    /// surrogate pair, shortest first, not final; then the whole source, final), or `{"steps": [...]}`
    /// with each step one of `{"end": n}` (the first n UTF-16 units of `source.mmd`), `{"text": "..."}`
    /// or `{}` (all of `source.mmd`), plus `"isFinal"` (default false).
    static func readSteps(_ fixture: Fixture) throws -> [StreamInput] {
        let source = try readText(fixture.dir.appendingPathComponent("source.mmd"))
        let units = Array(source.utf16)
        guard case .object(let json) = try Json.parse(readText(fixture.dir.appendingPathComponent("steps.json"))) else {
            throw JsonError("steps.json is not an object")
        }
        for key in Json.sortedKeys(json) where key != "everyPrefix" && key != "steps" {
            throw JsonError("steps.json: unknown key \(key)")
        }
        if json["everyPrefix"] == .bool(true) {
            if json["steps"] != nil { throw JsonError("steps.json: everyPrefix and steps together") }
            var out: [StreamInput] = []
            for end in 0...units.count {
                if end > 0 && end < units.count && UTF16.isLeadSurrogate(units[end - 1]) { continue }
                out.append(StreamInput(source: String(decoding: units[0..<end], as: UTF16.self), isFinal: false))
            }
            out.append(StreamInput(source: source, isFinal: true))
            return out
        }
        guard case .array(let steps) = json["steps"] else { throw JsonError("steps.json: steps must be an array") }
        return try steps.map { item in
            guard case .object(let step) = item else { throw JsonError("steps.json: each step must be an object") }
            for key in Json.sortedKeys(step) where key != "end" && key != "text" && key != "isFinal" {
                throw JsonError("steps.json: unknown step key \(key)")
            }
            let end = step["end"]
            let text = step["text"]
            let isFinal: Bool
            switch step["isFinal"] {
            case nil: isFinal = false
            case .bool(let f): isFinal = f
            default: throw JsonError("steps.json: isFinal must be a boolean")
            }
            let value: String
            if end != nil && text != nil {
                throw JsonError("steps.json: end and text together")
            } else if let end {
                guard case .number(let token) = end, let n = Int(token) else { throw JsonError("steps.json: end must be an integer") }
                if n < 0 || n > units.count { throw JsonError("steps.json: end \(n) is outside source.mmd") }
                if n > 0 && n < units.count && UTF16.isLeadSurrogate(units[n - 1]) {
                    throw JsonError("steps.json: end \(n) splits a surrogate pair")
                }
                value = String(decoding: units[0..<n], as: UTF16.self)
            } else if let text {
                guard case .string(let t) = text else { throw JsonError("steps.json: text must be a string") }
                value = t
            } else {
                value = source
            }
            return StreamInput(source: value, isFinal: isFinal)
        }
    }

    /// `stream.json`: one entry per step of `steps.json`, from one `StreamingSession(Merfolk(limits))`.
    private static func streamJson(_ fixture: Fixture) throws -> JsonValue {
        let session = StreamingSession(merfolk: Merfolk(limits: fixture.limits))
        return .array(try readSteps(fixture).map { input in
            switch session.update(input.source, isFinal: input.isFinal) {
            case .unchanged: return .object(["step": .string("unchanged")])
            case .render(let request): return streamRequestJson(request)
            }
        })
    }

    private static func streamRequestJson(_ r: StreamRequest) -> JsonValue {
        var direction: JsonValue = .null
        var ids: [JsonValue] = []
        if case .flowchart(let model) = r.model {
            direction = .string(model.direction.rawValue)
            for node in model.nodes { ids.append(.string(node.elementId)) }
            for edge in model.edges { ids.append(.string(edge.elementId)) }
            for cluster in model.clusters { ids.append(.string(cluster.elementId)) }
        }
        return .object([
            "step": .string("render"),
            "isFinal": .bool(r.isFinal),
            "cut": Json.integer(r.source.utf16.count),
            "statements": Json.integer(r.parse.statements.count),
            "direction": direction,
            "directionHeld": .bool(r.directionHeld),
            "ids": .array(ids),
            "diagnostics": shortDiagnosticsJson(r.diagnostics),
            "heldBack": shortDiagnosticsJson(r.heldBack),
        ])
    }

    /// Diagnostics as code and UTF-16 offsets only (`diagnostics.json` pins the rest).
    private static func shortDiagnosticsJson(_ list: [Diagnostic]) -> JsonValue {
        .array(list.map { d in
            .object(["code": .string(d.code.code), "start": Json.integer(d.range.start), "end": Json.integer(d.range.end)])
        })
    }

    /// The lenient model of `source.mmd`, measured with the test measurer and laid out in neo-lite.
    static func plan(_ fixture: Fixture) throws -> PlannedLayout {
        guard case .flowchart(let model) = try parseSource(fixture).lenient.model else {
            throw JsonError("source.mmd has no flowchart model")
        }
        let outcome = Planner(Theme.neoLite).run(model, TestTextMeasurer(), styles: try readStyles(fixture))
        guard let planned = outcome.planned else { throw JsonError("layout failed: \(outcome.error ?? "nil")") }
        return planned
    }

    /// One case of `viewports.json`: what the view passes the planner.
    struct ViewportCase {
        let viewport: Viewport
        let policy: LayoutPolicy
        let prior: AdaptationDecision?
    }

    private static let viewportKeys: Set<String> = ["width", "minTextSize", "streaming", "policy", "prior"]

    /// `viewports.json`: a non-empty array of `{"width": points or null, "minTextSize": 11,
    /// "streaming": false, "policy": "adaptive" | "asAuthored", "prior": null | {"flipped": bool}}`,
    /// only `width` required. A width is turned into its width class, as views do.
    static func readViewports(_ fixture: Fixture) throws -> [ViewportCase] {
        guard case .array(let items) = try Json.parse(readText(fixture.dir.appendingPathComponent("viewports.json"))) else {
            throw JsonError("viewports.json is not an array")
        }
        if items.isEmpty { throw JsonError("viewports.json is empty") }
        return try items.map { item in
            guard case .object(let obj) = item else { throw JsonError("viewports.json: each case must be an object") }
            for key in Json.sortedKeys(obj) where !viewportKeys.contains(key) {
                throw JsonError("viewports.json: unknown key \(key)")
            }
            let width: WidthClass
            switch obj["width"] {
            case .null: width = .unbounded
            case .number(let token):
                guard let w = Double(token) else { throw JsonError("viewports.json: width must be a number or null") }
                width = WidthClass.of(w)
            default: throw JsonError("viewports.json: width must be a number or null")
            }
            let minTextSize: Double
            switch obj["minTextSize"] {
            case nil: minTextSize = Viewport.defaultMinTextSize
            case .number(let token):
                guard let m = Double(token) else { throw JsonError("viewports.json: minTextSize must be a number") }
                minTextSize = m
            default: throw JsonError("viewports.json: minTextSize must be a number")
            }
            let streaming: Bool
            switch obj["streaming"] {
            case nil: streaming = false
            case .bool(let b): streaming = b
            default: throw JsonError("viewports.json: streaming must be a boolean")
            }
            let policy: LayoutPolicy
            switch obj["policy"] {
            case nil, .string("adaptive"): policy = .adaptive
            case .string("asAuthored"): policy = .asAuthored
            default: throw JsonError("viewports.json: policy must be \"adaptive\" or \"asAuthored\"")
            }
            let prior: AdaptationDecision?
            switch obj["prior"] {
            case nil, .null: prior = nil
            case .object(let p):
                for key in Json.sortedKeys(p) where key != "flipped" {
                    throw JsonError("viewports.json: unknown prior key \(key)")
                }
                guard case .bool(let flipped) = p["flipped"] else { throw JsonError("viewports.json: prior.flipped must be a boolean") }
                prior = AdaptationDecision(flipped: flipped)
            default: throw JsonError("viewports.json: prior must be null or an object")
            }
            return ViewportCase(viewport: Viewport(width, minTextSize: minTextSize, streaming: streaming), policy: policy, prior: prior)
        }
    }

    /// `adapt.json`: for each case of `viewports.json`, in order, the planner's run on the lenient
    /// model with the test measurer: the case as planned (its width class first), the adaptation
    /// report, the layout (as in `layout.json`) and the scene's reading order.
    private static func adaptJson(_ fixture: Fixture) throws -> JsonValue {
        guard case .flowchart(let model) = try parseSource(fixture).lenient.model else {
            throw JsonError("source.mmd has no flowchart model")
        }
        let styles = try readStyles(fixture)
        return .array(try readViewports(fixture).map { c in
            let outcome = Planner(Theme.neoLite).run(model, TestTextMeasurer(), styles: styles, viewport: c.viewport, policy: c.policy, prior: c.prior)
            guard let planned = outcome.planned else { throw JsonError("layout failed: \(outcome.error ?? "nil")") }
            let scene = SceneBuilder.build(planned, Theme.neoLite)
            return .object([
                "widthClass": .string(c.viewport.widthClass.name),
                "minTextSize": try Json.decimal(c.viewport.minTextSize),
                "streaming": .bool(c.viewport.streaming),
                "policy": .string(policyName(c.policy)),
                "prior": decisionJson(c.prior),
                "report": try reportJson(planned.report),
                "layout": try SceneJson.layout(planned),
                "reading": .array(scene.accessibilityOrder().map { .string($0.id) }),
            ])
        })
    }

    private static func policyName(_ policy: LayoutPolicy) -> String {
        switch policy {
        case .adaptive: return "adaptive"
        case .asAuthored: return "asAuthored"
        }
    }

    private static func decisionJson(_ d: AdaptationDecision?) -> JsonValue {
        guard let d else { return .null }
        return .object(["flipped": .bool(d.flipped)])
    }

    /// An ``AdaptationReport``, every field.
    static func reportJson(_ r: AdaptationReport) throws -> JsonValue {
        .object([
            "adaptations": .array(r.adaptations.map { .string($0) }),
            "measurerFallback": .bool(r.measurerFallback),
            "direction": r.direction.map { .string($0.rawValue) } ?? .null,
            "wrapWidth": try r.wrapWidth.map { try Json.decimal($0) } ?? .null,
            "wrappedLabels": Json.integer(r.wrappedLabels),
            "fits": .bool(r.fits),
            "fitTextSize": try Json.decimal(r.fitTextSize),
            "measureRounds": Json.integer(r.measureRounds),
            "layouts": Json.integer(r.layouts),
            "decision": decisionJson(r.decision),
        ])
    }

    /// `styles.json`, if the fixture has one: `{"nodes": [[span, ...], ...], "edges": [...]}`, by model index.
    private static func readStyles(_ fixture: Fixture) throws -> LabelStyles {
        let url = fixture.dir.appendingPathComponent("styles.json")
        guard FileManager.default.fileExists(atPath: url.path) else { return .none }
        guard case .object(let json) = try Json.parse(readText(url)) else { throw JsonError("styles.json is not an object") }
        for key in json.keys where key != "nodes" && key != "edges" { throw JsonError("styles.json: unknown key \(key)") }
        func lists(_ key: String) throws -> [[TextSpan]] {
            guard let value = json[key] else { return [] }
            guard case .array(let items) = value else { throw JsonError("styles.json: \(key) must be an array") }
            return try items.map { try readSpans($0, "styles.json \(key)") }
        }
        return LabelStyles(nodeSpans: try lists("nodes"), edgeSpans: try lists("edges"))
    }

    static func rangeJson(_ r: SourceRange) -> JsonValue {
        .object([
            "start": Json.integer(r.start),
            "end": Json.integer(r.end),
            "startLine": Json.integer(r.startLine),
            "startColumn": Json.integer(r.startColumn),
            "endLine": Json.integer(r.endLine),
            "endColumn": Json.integer(r.endColumn),
        ])
    }

    static func diagnosticsJson(_ list: [Diagnostic]) -> JsonValue {
        .array(list.map { d in
            let severity: String
            switch d.severity {
            case .error: severity = "error"
            case .warning: severity = "warning"
            case .info: severity = "info"
            }
            return .object([
                "code": .string(d.code.code),
                "severity": .string(severity),
                "message": .string(d.message),
                "range": rangeJson(d.range),
            ])
        })
    }

    /// `model.json`: the lenient model (or null) and the statements. A model with clusters also has
    /// `clusters`, and a `parent` on every node; one without is written as before clusters existed.
    static func parseJson(_ result: ParseResult) -> JsonValue {
        let modelJson: JsonValue
        if case .flowchart(let model) = result.model {
            let hasClusters = !model.clusters.isEmpty
            var members: [String: JsonValue] = [
                "type": .string("flowchart"),
                "direction": .string(model.direction.rawValue),
                "nodes": .array(model.nodes.map { node in
                    let shape: String
                    switch node.shape {
                    case .rectangle: shape = "rectangle"
                    case .round: shape = "round"
                    case .stadium: shape = "stadium"
                    case .diamond: shape = "diamond"
                    case .circle: shape = "circle"
                    }
                    var n: [String: JsonValue] = [
                        "id": .string(node.id),
                        "elementId": .string(node.elementId),
                        "label": .string(node.label),
                        "shape": .string(shape),
                        "range": rangeJson(node.range),
                    ]
                    if hasClusters { n["parent"] = node.parent.map { .string($0) } ?? .null }
                    return .object(n)
                }),
                "edges": .array(model.edges.map { edge in
                    let stroke: String
                    switch edge.stroke {
                    case .solid: stroke = "solid"
                    case .dotted: stroke = "dotted"
                    case .thick: stroke = "thick"
                    }
                    let head: String
                    switch edge.head {
                    case .arrow: head = "arrow"
                    case .none: head = "none"
                    }
                    return .object([
                        "elementId": .string(edge.elementId),
                        "from": .string(edge.from),
                        "to": .string(edge.to),
                        "stroke": .string(stroke),
                        "head": .string(head),
                        "length": Json.integer(edge.length),
                        "label": edge.label.map { .string($0) } ?? .null,
                        "range": rangeJson(edge.range),
                    ])
                }),
            ]
            if hasClusters {
                members["clusters"] = .array(model.clusters.map { c in
                    .object([
                        "id": .string(c.id),
                        "elementId": .string(c.elementId),
                        "title": .string(c.title),
                        "parent": c.parent.map { .string($0) } ?? .null,
                        "direction": c.direction.map { .string($0.rawValue) } ?? .null,
                        "children": .array(c.children.map { .string($0) }),
                        "range": rangeJson(c.range),
                    ])
                })
            }
            modelJson = .object(members)
        } else {
            modelJson = .null
        }
        let statements: JsonValue = .array(result.statements.map { s in
            let kind: String
            switch s.kind {
            case .header: kind = "header"
            case .graph: kind = "graph"
            case .subgraph: kind = "subgraph"
            case .end: kind = "end"
            case .direction: kind = "direction"
            case .skipped: kind = "skipped"
            }
            return .object(["kind": .string(kind), "complete": .bool(s.complete), "range": rangeJson(s.range)])
        })
        return .object(["model": modelJson, "statements": statements])
    }

    private static func readRequest(_ url: URL) throws -> TextRequest {
        guard case .object(let json) = try Json.parse(readText(url)) else { throw JsonError("request.json is not an object") }
        for key in json.keys where !requestKeys.contains(key) { throw JsonError("request.json: unknown key \(key)") }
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
        let weight = try optionalInt(json, "weight", 400, "request.json")
        let spans = try readSpans(json["spans"], "request.json")
        let direction: TextDirection
        switch json["direction"] {
        case nil, .string("auto"): direction = .auto
        case .string("ltr"): direction = .ltr
        case .string("rtl"): direction = .rtl
        default: throw JsonError("request.json: direction must be \"auto\", \"ltr\" or \"rtl\"")
        }
        let breaks: Bool
        switch json["breaks"] {
        case nil: breaks = false
        case .bool(let value): breaks = value
        default: throw JsonError("request.json: breaks must be a boolean")
        }
        return TextRequest(text, size: size, maxWidth: maxWidth, weight: weight, spans: spans, direction: direction, reportBreaks: breaks)
    }

    private static let requestKeys: Set<String> = ["text", "size", "maxWidth", "weight", "spans", "direction", "breaks"]
    private static let spanKeys: Set<String> = ["start", "end", "weight", "italic", "role"]

    /// A list of spans, each `{"start", "end", "weight", "italic", "role"}`; the last three default to 400, false and "body".
    static func readSpans(_ value: JsonValue?, _ location: String) throws -> [TextSpan] {
        guard let value else { return [] }
        guard case .array(let items) = value else { throw JsonError("\(location): spans must be an array") }
        return try items.map { item in
            guard case .object(let obj) = item else { throw JsonError("\(location): a span must be an object") }
            for key in obj.keys where !spanKeys.contains(key) { throw JsonError("\(location): unknown span key \(key)") }
            guard case .number(let startToken) = obj["start"], let start = Int(startToken) else {
                throw JsonError("\(location): span start must be an integer")
            }
            guard case .number(let endToken) = obj["end"], let end = Int(endToken) else {
                throw JsonError("\(location): span end must be an integer")
            }
            let weight = try optionalInt(obj, "weight", 400, location)
            let italic: Bool
            switch obj["italic"] {
            case nil: italic = false
            case .bool(let v): italic = v
            default: throw JsonError("\(location): span italic must be a boolean")
            }
            let role: FontRole
            switch obj["role"] {
            case nil, .string("body"): role = .body
            case .string("monospace"): role = .monospace
            default: throw JsonError("\(location): span role must be \"body\" or \"monospace\"")
            }
            return TextSpan(start, end, TextStyle(weight: weight, italic: italic, role: role))
        }
    }

    private static func optionalInt(_ obj: [String: JsonValue], _ key: String, _ defaultValue: Int, _ location: String) throws -> Int {
        guard let v = obj[key] else { return defaultValue }
        guard case .number(let token) = v, let n = Int(token) else { throw JsonError("\(location): \(key) must be an integer") }
        return n
    }

    /// A measurement. A line's `rtl` is written only when true, and `breaks` only when the request
    /// asked for them, so files from before these existed stay as they were.
    static func measurementJson(_ m: TextMeasurement) throws -> JsonValue {
        var members: [String: JsonValue] = [:]
        members["width"] = try Json.decimal(m.width)
        members["height"] = try Json.decimal(m.height)
        members["overflowed"] = .bool(m.overflowed)
        members["lines"] = .array(try m.lines.map { line in
            var l: [String: JsonValue] = [:]
            l["start"] = Json.integer(line.start)
            l["end"] = Json.integer(line.end)
            l["width"] = try Json.decimal(line.width)
            l["ascent"] = try Json.decimal(line.ascent)
            l["descent"] = try Json.decimal(line.descent)
            l["baseline"] = try Json.decimal(line.baseline)
            if line.rtl { l["rtl"] = .bool(true) }
            return .object(l)
        })
        if let breaks = m.breaks {
            members["breaks"] = .array(try breaks.map { b in
                .object([
                    "offset": Json.integer(b.offset),
                    "widthBefore": try Json.decimal(b.widthBefore),
                    "trailingSpace": try Json.decimal(b.trailingSpace),
                    "forced": .bool(b.forced),
                ])
            })
        }
        return .object(members)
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
