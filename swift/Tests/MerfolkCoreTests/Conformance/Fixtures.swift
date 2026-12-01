import Foundation
@_spi(Preview) @testable import MerfolkCore

// Loads, runs and compares conformance fixtures, following conformance/README.md.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/Fixtures.kt.

enum Fixtures {
    /// This implementation's name in `pendingIn`.
    static let language = "swift"
    static let languages = ["kotlin", "swift"]

    /// Geometry tolerance in thousandths: none. Both languages compute every coordinate with the same
    /// correctly rounded operations (tools/check-float-ops.sh), so they agree to the bit and so do their
    /// three-decimal files; any difference is drift, not noise (conformance/README.md, comparison rules).
    static let geometryTolerance: Int64 = 0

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
        MarkdownStage.stage: 0,
        StyledStage.stage: geometryTolerance,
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
        /// The host's clock (milliseconds of local wall-clock time) given to every scene, or nil for none.
        var now: Double? = nil
        /// The work budget of every scene (a `Control` of its own each), or nil for none.
        var workBudget: Int? = nil

        /// A `Control` for one scene: `workBudget`'s, or none.
        func control() -> Control { Control(workBudget: workBudget ?? Control.unlimited) }

        /// The test measurer, with the text it measures charged to `control` as `Merfolk.scene` charges
        /// it, so that a planner run here charges what the same scene would.
        func measurer(_ control: Control) -> any TextMeasurer { ChargedMeasurer(TestTextMeasurer(), control) }
    }

    enum Outcome { case passed, failed, pending, pendingButPassed }

    /// The pendingIn rule: a pending fixture must fail; one that passes fails the build.
    static func outcome(passed: Bool, pending: Bool) -> Outcome {
        if pending && passed { return .pendingButPassed }
        if pending { return .pending }
        if passed { return .passed }
        return .failed
    }

    /// The diagram families, named as their harvested corpora are (`mermaid-<family>`).
    static let diagramFamilies: [String] = MermaidOracle.families.map { String($0.dropFirst("mermaid-".count)) }

    /// The diagram family fixture `name` belongs to, from its top folder: `mermaid-<family>`, `class-diagram`,
    /// or `<family>-<anything>`. Nil for the shared folders (`test-measurer`, `theme`, `diagram-family`, `host-style`,
    /// `fuzz-regressions`, `validate`, `markdown`) and any other folder not named for a family: those run in every scoped run. The
    /// same rule is in tools/ci/affected.rb.
    static func familyOf(_ name: String) -> String? {
        let top = name.split(separator: "/", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? name
        let family: String
        if top.hasPrefix("mermaid-") {
            family = String(top.dropFirst("mermaid-".count))
        } else if top == "class-diagram" {
            family = "class"
        } else {
            family = top.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? top
        }
        return diagramFamilies.contains(family) ? family : nil
    }

    /// The families a run is scoped to, from `MERFOLK_FAMILIES` (comma-separated, such as `pie,gantt`; CI sets
    /// it on pull requests from tools/ci/affected.rb). Nil, for every family, when it is unset, empty or
    /// `all`; empty for `none` (the shared fixtures only). A name that is not a family throws, so a typo
    /// cannot skip the corpus.
    static func selectedFamilies(_ value: String?) throws -> Set<String>? {
        let names = (value ?? "").split(separator: ",", omittingEmptySubsequences: false)
            .map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        if names.isEmpty || names == ["all"] { return nil }
        if names == ["none"] { return [] }
        let unknown = names.filter { !diagramFamilies.contains($0) }
        if !unknown.isEmpty {
            throw JsonError("MERFOLK_FAMILIES: not a diagram family: \(unknown.joined(separator: ", ")); use some of \(diagramFamilies.joined(separator: ","))")
        }
        return Set(names)
    }

    /// How the summary line names a scoped run: empty for every family.
    static func scopeLabel(_ families: Set<String>?) -> String {
        guard let families else { return "" }
        if families.isEmpty { return "; the shared fixtures only" }
        return "; families \(families.sorted().joined(separator: ",")) and the shared fixtures"
    }

    /// The fixtures of `names` that a run scoped to `families` runs: theirs and every shared one (all when nil).
    static func select(_ names: [String], _ families: Set<String>?) -> [String] {
        guard let families else { return names }
        return names.filter { name in familyOf(name).map { families.contains($0) } ?? true }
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
        if mermaid == nil && stages.contains(ValidateStage.stage) { throw JsonError("fixtures with a \(ValidateStage.stage) stage need \"mermaid\"") }
        let pendingReason = try readPendingReason(meta["pendingReason"], pendingIn)
        if stages.contains(MermaidOracle.stage) {
            for language in pendingIn where pendingReason[language] == nil {
                throw JsonError("pendingIn \(language) without pendingReason.\(language)")
            }
        }
        return Fixture(
            name: name, dir: dir, stages: stages, pendingIn: pendingIn, mermaid: mermaid,
            mermaidException: mermaidException, limits: try readLimits(meta["limits"]), pendingReason: pendingReason,
            now: try readNow(meta["now"]), workBudget: try readWorkBudget(meta["workBudget"])
        )
    }

    /// `"workBudget": 10000`: the work budget of every scene, a positive integer number of units.
    private static func readWorkBudget(_ value: JsonValue?) throws -> Int? {
        guard let value else { return nil }
        guard case .number(let token) = value, let units = Int(token), units > 0 else { throw JsonError("workBudget must be a positive integer") }
        return units
    }

    /// `"now": 1715862896789`: the clock for the scenes, an integer number of milliseconds.
    private static func readNow(_ value: JsonValue?) throws -> Double? {
        guard let value else { return nil }
        guard case .number(let token) = value, let ms = Int64(token) else { throw JsonError("now must be an integer number of milliseconds") }
        return Double(ms)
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

    private static let limitKeys = ["maxSourceLength", "maxNodes", "maxEdges", "maxSubgraphDepth", "maxSubgraphs", "maxMessages", "maxMembers"]

    /// `"limits": {"maxSourceLength": 20, "maxNodes": 3, "maxEdges": 3, "maxSubgraphDepth": 2, "maxSubgraphs": 2,
    /// "maxMessages": 4, "maxMembers": 5}`, each optional.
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
            maxSubgraphs: try int("maxSubgraphs", defaults.maxSubgraphs),
            maxMessages: try int("maxMessages", defaults.maxMessages),
            maxMembers: try int("maxMembers", defaults.maxMembers)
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
        // Compared as exact text, not as JSON values: ValidateStage.
        if stage == ValidateStage.stage {
            do {
                return StageResult(actual: nil, problems: try ValidateStage.check(fixture))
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

    static func produce(_ fixture: Fixture, _ stage: String) throws -> JsonValue {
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
            return try sceneJson(fixture)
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
        case MarkdownStage.stage:
            return try MarkdownStage.json(fixture)
        case StyledStage.stage:
            return try StyledStage.json(fixture)
        default:
            throw JsonError("unsupported stage \(stage)")
        }
    }

    /// `scene.json`: a flowchart planned with `styles.json` and built with `SceneBuilder` (as before
    /// families); any other family's lenient model through `Merfolk(limits).scene` with the test measurer.
    private static func sceneJson(_ fixture: Fixture) throws -> JsonValue {
        guard let model = try parseSource(fixture).lenient.model else { throw JsonError("source.mmd has no model") }
        if case .flowchart = model { return try SceneJson.scene(uniqueIds(SceneBuilder.build(plan(fixture), Theme.neoLite))) }
        let result = Merfolk(limits: fixture.limits).scene(model, TestTextMeasurer(), control: fixture.control(), now: fixture.now)
        guard let scene = result.scene else { throw JsonError("no scene: \(result.diagnostics)") }
        return try SceneJson.scene(uniqueIds(scene))
    }

    /// `scene`, after checking that no two of its elements share an id (taps, accessibility and streaming key on it).
    private static func uniqueIds(_ scene: Scene) throws -> Scene {
        var seen = Set<[UInt16]>()
        for e in scene.elements where !seen.insert(Array(e.id.utf16)).inserted {
            throw JsonError("two scene elements have the id \(e.id)")
        }
        return scene
    }

    /// `sceneDiagnostics.json`: `Merfolk(limits).scene` of the lenient model with the test measurer, for
    /// a diagram that parses but cannot be drawn: whether there is a scene, and the diagnostics.
    private static func sceneDiagnosticsJson(_ fixture: Fixture) throws -> JsonValue {
        guard let model = try parseSource(fixture).lenient.model else { throw JsonError("source.mmd has no model") }
        let result = Merfolk(limits: fixture.limits).scene(model, TestTextMeasurer(), control: fixture.control(), now: fixture.now)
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
        // Ids only grow: each render keeps every id the one before it had (a node may become the
        // cluster of a subgraph with its id, `flowchart-subgraph/stream-node-becomes-a-cluster`).
        var before: [String] = []
        return .array(try readSteps(fixture).map { input in
            switch session.update(input.source, isComplete: input.isFinal) {
            case .unchanged: return .object(["step": .string("unchanged")])
            case .render(let request):
                var ids: [String] = []
                if let model = request.model { ids = FamilyConformanceHooks.of(model).elementIds(model) }
                let now = Set(ids.map { Array($0.utf16) })
                for id in before where !now.contains(Array(id.utf16)) {
                    if id.hasPrefix("node:") && now.contains(Array(("cluster:" + id.dropFirst(5)).utf16)) { continue }
                    throw JsonError("the render of cut \(request.source.utf16.count) drops the id \(id)")
                }
                before = ids
                return streamRequestJson(request)
            }
        })
    }

    private static func streamRequestJson(_ r: StreamRequest) -> JsonValue {
        var direction: JsonValue = .null
        var ids: [JsonValue] = []
        if let model = r.model {
            if let d = model.direction { direction = .string(d.rawValue) }
            for id in FamilyConformanceHooks.of(model).elementIds(model) { ids.append(.string(id)) }
        }
        return .object([
            "step": .string("render"),
            "isFinal": .bool(r.isComplete),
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
        let control = fixture.control()
        let outcome = Planner(Theme.neoLite).run(try withStyles(model, fixture), fixture.measurer(control), control)
        guard let planned = outcome.planned else { throw JsonError("layout failed: \(outcome.error ?? "nil")") }
        return planned
    }

    /// `model` with the label spans of `styles.json`, if the fixture has one, in place of the parser's:
    /// spans Markdown cannot write (monospace, or styles on right-to-left text) for the measurer and scene.
    private static func withStyles(_ model: FlowchartModel, _ fixture: Fixture) throws -> FlowchartModel {
        guard let styles = try readStyles(fixture) else { return model }
        let nodeSpans = styles.nodes
        let edgeSpans = styles.edges
        let nodes = model.nodes.enumerated().map { i, n in
            i >= nodeSpans.count ? n : FlowNode(
                id: n.id, elementId: n.elementId, label: n.label, shape: n.shape, range: n.range, parent: n.parent, classes: n.classes,
                styles: n.styles, labelMarkdown: n.labelMarkdown, labelSpans: nodeSpans[i], click: n.click, tooltip: n.tooltip,
                asset: n.asset
            )
        }
        let edges = model.edges.enumerated().map { i, e in
            i >= edgeSpans.count ? e : FlowEdge(
                elementId: e.elementId, from: e.from, to: e.to, stroke: e.stroke, head: e.head, length: e.length, label: e.label,
                range: e.range, mermaidId: e.mermaidId, startHead: e.startHead, userId: e.userId, animate: e.animate,
                animation: e.animation, classes: e.classes, styles: e.styles, interpolate: e.interpolate, labelMarkdown: e.labelMarkdown,
                labelSpans: edgeSpans[i]
            )
        }
        return FlowchartModel(
            direction: model.direction, nodes: nodes, edges: edges, clusters: model.clusters, classDefs: model.classDefs,
            defaultEdgeStyles: model.defaultEdgeStyles, defaultInterpolate: model.defaultInterpolate, accTitle: model.accTitle,
            accDescr: model.accDescr, title: model.title, config: model.config
        )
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
            case .string("transcript"): policy = .transcript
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
    /// report, the layout (as in `layout.json`) and the scene's reading order. Another family's
    /// model goes through `Merfolk(limits).scene` with the case, and its whole scene (as in
    /// `scene.json`) stands in for the layout.
    private static func adaptJson(_ fixture: Fixture) throws -> JsonValue {
        guard let lenient = try parseSource(fixture).lenient.model else { throw JsonError("source.mmd has no model") }
        guard case .flowchart(let parsed) = lenient else { return try familyAdaptJson(fixture, lenient) }
        let model = try withStyles(parsed, fixture)
        return .array(try readViewports(fixture).map { c in
            let control = fixture.control()
            let outcome = Planner(Theme.neoLite).run(model, fixture.measurer(control), control, viewport: c.viewport, policy: c.policy, prior: c.prior)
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

    /// `adaptJson` for a model of another family: for each case, `Merfolk(limits).scene` with the
    /// case's viewport, policy and prior and the test measurer: the case, the report, the whole scene
    /// (as in `scene.json`, its sticky header too) and the reading order.
    private static func familyAdaptJson(_ fixture: Fixture, _ model: DiagramModel) throws -> JsonValue {
        .array(try readViewports(fixture).map { c in
            let result = Merfolk(limits: fixture.limits).scene(
                model, TestTextMeasurer(), control: fixture.control(), viewport: c.viewport, policy: c.policy, prior: c.prior, now: fixture.now
            )
            guard let scene = result.scene else { throw JsonError("no scene: \(result.diagnostics)") }
            return .object([
                "widthClass": .string(c.viewport.widthClass.name),
                "minTextSize": try Json.decimal(c.viewport.minTextSize),
                "streaming": .bool(c.viewport.streaming),
                "policy": .string(policyName(c.policy)),
                "prior": decisionJson(c.prior),
                "report": try reportJson(scene.report),
                "scene": try SceneJson.scene(scene),
                "reading": .array(scene.accessibilityOrder().map { .string($0.id) }),
            ])
        })
    }

    private static func policyName(_ policy: LayoutPolicy) -> String {
        switch policy {
        case .adaptive: return "adaptive"
        case .asAuthored: return "asAuthored"
        case .transcript: return "transcript"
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
    private static func readStyles(_ fixture: Fixture) throws -> (nodes: [[TextSpan]], edges: [[TextSpan]])? {
        let url = fixture.dir.appendingPathComponent("styles.json")
        guard FileManager.default.fileExists(atPath: url.path) else { return nil }
        guard case .object(let json) = try Json.parse(readText(url)) else { throw JsonError("styles.json is not an object") }
        for key in json.keys where key != "nodes" && key != "edges" { throw JsonError("styles.json: unknown key \(key)") }
        func lists(_ key: String) throws -> [[TextSpan]] {
            guard let value = json[key] else { return [] }
            guard case .array(let items) = value else { throw JsonError("styles.json: \(key) must be an array") }
            return try items.map { try readSpans($0, "styles.json \(key)") }
        }
        return (try lists("nodes"), try lists("edges"))
    }

    /// A node's `asset`: the keys shape data set; sizes as decimals.
    static func assetJson(_ a: NodeAsset) -> JsonValue {
        var m: [String: JsonValue] = [:]
        if let v = a.icon { m["icon"] = .string(v) }
        if let v = a.image { m["image"] = .string(v) }
        if let v = a.form { m["form"] = .string(v) }
        if let v = a.pos { m["pos"] = .string(v) }
        if let v = a.constraint { m["constraint"] = .string(v) }
        if let v = a.width { m["width"] = (try? Json.decimal(v)) ?? .null }
        if let v = a.height { m["height"] = (try? Json.decimal(v)) ?? .null }
        return .object(m)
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

    private static func headName(_ head: EdgeHead) -> String {
        switch head {
        case .arrow: return "arrow"
        case .none: return "none"
        case .cross: return "cross"
        case .circle: return "circle"
        }
    }

    /// `model.json`: the lenient model (or null) and the statements. A model with clusters also has
    /// `clusters`, and a `parent` on every node; one without is written as before clusters existed.
    static func parseJson(_ result: ParseResult) -> JsonValue {
        let modelJson: JsonValue = result.model.map { FamilyConformanceHooks.of($0).modelJson($0) } ?? .null
        let statements: JsonValue = .array(result.statements.map { s in
            let kind: String
            switch s.kind {
            case .header: kind = "header"
            case .graph: kind = "graph"
            case .subgraph: kind = "subgraph"
            case .end: kind = "end"
            case .direction: kind = "direction"
            case .style: kind = "style"
            case .click: kind = "click"
            case .accessibility: kind = "accessibility"
            case .skipped: kind = "skipped"
            case .declaration: kind = "declaration"
            case .message: kind = "message"
            case .note: kind = "note"
            case .divider: kind = "divider"
            case .activation: kind = "activation"
            case .title: kind = "title"
            case .setting: kind = "setting"
            }
            return .object(["kind": .string(kind), "complete": .bool(s.complete), "range": rangeJson(s.range)])
        })
        return .object(["model": modelJson, "statements": statements])
    }

    /// The flowchart's `model` object in `model.json` (see conformance/README.md).
    static func flowchartModelJson(_ model: FlowchartModel) -> JsonValue {
        let hasClusters = !model.clusters.isEmpty
        var members: [String: JsonValue] = [
            "type": .string("flowchart"),
            "direction": .string(model.direction.rawValue),
            "nodes": .array(model.nodes.map { node in
                var n: [String: JsonValue] = [
                    "id": .string(node.id),
                    "elementId": .string(node.elementId),
                    "label": .string(node.label),
                    "shape": .string(node.shape.modelName),
                    "range": rangeJson(node.range),
                ]
                if hasClusters { n["parent"] = node.parent.map { .string($0) } ?? .null }
                styleJson(&n, node.classes, node.styles, node.labelMarkdown, node.labelSpans, "label")
                if let click = node.click {
                    var m: [String: JsonValue] = [:]
                    if let link = click.link { m["link"] = .string(link) }
                    if let target = click.target { m["target"] = .string(target) }
                    if let callback = click.callback {
                        m["callback"] = .string(callback)
                        m["callbackArgs"] = .array(click.callbackArgs.map { .string($0) })
                    }
                    n["click"] = .object(m)
                }
                if let tooltip = node.tooltip { n["tooltip"] = .string(tooltip) }
                if let asset = node.asset { n["asset"] = assetJson(asset) }
                return .object(n)
            }),
            "edges": .array(model.edges.map { edge in
                let stroke: String
                switch edge.stroke {
                case .solid: stroke = "solid"
                case .dotted: stroke = "dotted"
                case .thick: stroke = "thick"
                case .invisible: stroke = "invisible"
                }
                var e: [String: JsonValue] = [
                    "elementId": .string(edge.elementId),
                    "from": .string(edge.from),
                    "to": .string(edge.to),
                    "stroke": .string(stroke),
                    "head": .string(headName(edge.head)),
                    "length": Json.integer(edge.length),
                    "label": edge.label.map { .string($0) } ?? .null,
                    "range": rangeJson(edge.range),
                    "mermaidId": .string(edge.mermaidId),
                ]
                // Written only when set, so edges without them read as before they existed.
                if edge.startHead != .none { e["startHead"] = .string(headName(edge.startHead)) }
                if let userId = edge.userId { e["userId"] = .string(userId) }
                if edge.animate { e["animate"] = .bool(true) }
                if let animation = edge.animation { e["animation"] = .string(animation) }
                styleJson(&e, edge.classes, edge.styles, edge.labelMarkdown, edge.labelSpans, "label")
                if let interpolate = edge.interpolate { e["interpolate"] = .string(interpolate) }
                return .object(e)
            }),
        ]
        if hasClusters {
            members["clusters"] = .array(model.clusters.map { c in
                var m: [String: JsonValue] = [
                    "id": .string(c.id),
                    "elementId": .string(c.elementId),
                    "title": .string(c.title),
                    "parent": c.parent.map { .string($0) } ?? .null,
                    "direction": c.direction.map { .string($0.rawValue) } ?? .null,
                    "children": .array(c.children.map { .string($0) }),
                    "range": rangeJson(c.range),
                ]
                styleJson(&m, c.classes, c.styles, c.titleMarkdown, c.titleSpans, "title")
                return .object(m)
            })
        }
        if !model.classDefs.isEmpty {
            members["classDefs"] = .array(model.classDefs.map { d in
                .object([
                    "id": .string(d.id),
                    "styles": .array(d.styles.map { .string($0) }),
                    "textStyles": .array(d.textStyles.map { .string($0) }),
                ])
            })
        }
        if !model.defaultEdgeStyles.isEmpty { members["defaultEdgeStyles"] = .array(model.defaultEdgeStyles.map { .string($0) }) }
        if let v = model.defaultInterpolate { members["defaultInterpolate"] = .string(v) }
        if let v = model.accTitle { members["accTitle"] = .string(v) }
        if let v = model.accDescr { members["accDescr"] = .string(v) }
        if let v = model.title { members["title"] = .string(v) }
        if model.config != .default { members["config"] = configJson(model.config) }
        return .object(members)
    }

    /// The style keys of a node, edge or cluster, each only when set, so a model without styles is written
    /// as before they existed: `classes`, `styles`, and the Markdown source and spans of its `label` (`label`
    /// or `title`) as `labelMarkdown` and `labelSpans` (or `titleMarkdown`, `titleSpans`).
    private static func styleJson(
        _ out: inout [String: JsonValue], _ classes: [String], _ styles: [String], _ markdown: String?, _ spans: [TextSpan], _ label: String
    ) {
        if !classes.isEmpty { out["classes"] = .array(classes.map { .string($0) }) }
        if !styles.isEmpty { out["styles"] = .array(styles.map { .string($0) }) }
        if let markdown { out[label + "Markdown"] = .string(markdown) }
        if !spans.isEmpty { out[label + "Spans"] = .array(spans.map { SceneJson.span($0) }) }
    }

    /// The model's `config`, each key only when it is not the default.
    private static func configJson(_ config: FlowConfig) -> JsonValue {
        var m: [String: JsonValue] = [:]
        if !config.themeVariables.isEmpty {
            m["themeVariables"] = .array(config.themeVariables.map { v in
                .object(["name": .string(v.name), "value": .string(v.value), "range": rangeJson(v.range)])
            })
        }
        if let v = config.curve { m["curve"] = .string(v) }
        if let v = config.nodeSpacing { m["nodeSpacing"] = (try? Json.decimal(v)) ?? .null }
        if let v = config.rankSpacing { m["rankSpacing"] = (try? Json.decimal(v)) ?? .null }
        if let v = config.wrappingWidth { m["wrappingWidth"] = (try? Json.decimal(v)) ?? .null }
        if !config.markdownAutoWrap { m["markdownAutoWrap"] = .bool(false) }
        if config.inheritDir { m["inheritDir"] = .bool(true) }
        return .object(m)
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
        let breakWords: Bool
        switch json["breakWords"] {
        case nil: breakWords = false
        case .bool(let value): breakWords = value
        default: throw JsonError("request.json: breakWords must be a boolean")
        }
        return TextRequest(
            text, size: size, maxWidth: maxWidth, weight: weight, spans: spans, direction: direction, reportBreaks: breaks,
            breakWords: breakWords
        )
    }

    private static let requestKeys: Set<String> = ["text", "size", "maxWidth", "weight", "spans", "direction", "breaks", "breakWords"]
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
            if line.hyphen { l["hyphen"] = .bool(true) }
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
