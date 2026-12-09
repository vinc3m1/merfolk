import Foundation
@_spi(Preview) @testable import MerfolkCore

// The `mermaidDb` stage: merfolk against Mermaid 12.2.0's recorded verdict and flowchart database
// (`mermaid-db.json`, written by tools/oracle/), following conformance/README.md ("The Mermaid oracle").
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/MermaidOracle.kt.

enum MermaidOracle {
    static let stage = "mermaidDb"
    static let agree = "agree"

    /// The harvested flowchart corpus.
    static let family = "mermaid-flowchart"

    /// The harvested corpora, one folder per family of the registry (`mermaid-` and its corpus name,
    /// tools/oracle/), in registry order: their categories make the summary tables, and the
    /// regenerators manage their markers.
    static let families: [String] = Families.all.map { "mermaid-" + $0.corpusName }

    /// The harvested corpus fixture `name` is in, or nil for a fixture in no oracle folder.
    static func familyOf(_ name: String) -> String? {
        for f in families where name.hasPrefix(f + "/") { return f }
        return nil
    }

    /// Strict mode disagrees with Mermaid on purpose (`mermaidException`).
    static let exception = "exception"

    /// Why merfolk and Mermaid disagree; each `pendingReason` entry must be one of these.
    static let categories = [
        "unsupported-subgraph",
        "unsupported-classDef",
        "unsupported-class",
        "unsupported-style",
        "unsupported-linkStyle",
        "unsupported-click",
        "unsupported-accessibility",
        "unsupported-statement",
        "unsupported-shape",
        "unsupported-edge",
        "unsupported-node-list",
        "unsupported-shape-data",
        "unsupported-markdown",
        "unsupported-frontmatter",
        "unsupported-directive",
        "unsupported-elk",
        "unsupported-syntax",
        "unsupported-family",
        "html-label",
        "limit",
        "bug-rejects-valid",
        "bug-accepts-invalid",
        "bug-model-differs",
        "bug-internal-error",
    ]

    /// The category (`agree`, `exception` or one of `categories`), the model differences found, and one
    /// line for the report: strict mode's first error, or the first difference.
    struct Check {
        let category: String
        let problems: [String]
        let detail: String
    }

    /// Compares strict mode with `mermaid` and, when both accept, the model with `mermaid-db.json`. Only
    /// model differences are problems here; `Fixtures.oracleProblems` reports a verdict that differs.
    static func evaluate(_ fixture: Fixtures.Fixture) throws -> Check {
        let source = try Fixtures.readText(fixture.dir.appendingPathComponent("source.mmd"))
        let parsed = try Fixtures.parseSource(fixture)
        let accepts = !parsed.strict.hasErrors
        let mermaidAccepts = fixture.mermaid == "accept"
        let firstError = parsed.strict.diagnostics.first { $0.severity == .error }
        var detail = ""
        if let firstError {
            detail = "\(firstError.code.code) \(firstError.range.startLine):\(firstError.range.startColumn) \(firstError.message)"
        }
        if accepts != mermaidAccepts {
            if fixture.mermaidException != nil { return Check(category: exception, problems: [], detail: detail) }
            return Check(
                category: accepts ? "bug-accepts-invalid" : rejectCategory(source, parsed.strict.diagnostics), problems: [],
                detail: detail
            )
        }
        // Both reject, but merfolk only because one of its families is still a stub: not agreement
        // (the family's fixtures stay pending until it lands).
        if !accepts && stubFamily(source) && rejectCategory(source, parsed.strict.diagnostics) == unsupportedFamilyCategory {
            return Check(category: unsupportedFamilyCategory, problems: ["merfolk does not parse this diagram type yet"], detail: detail)
        }
        if !accepts { return Check(category: agree, problems: [], detail: detail) }
        guard let model = parsed.strict.model else {
            return Check(category: "bug-model-differs", problems: ["strict mode has no model"], detail: "")
        }
        guard case .object(let db) = try Json.parse(Fixtures.readText(fixture.dir.appendingPathComponent("mermaid-db.json"))) else {
            throw JsonError("mermaid-db.json is not an object")
        }
        var c = Comparison()
        try FamilyConformanceHooks.of(model).compareDb(db, model, &c)
        let category: String
        if c.problems.isEmpty {
            category = agree
        } else if c.htmlOnly {
            category = "html-label"
        } else {
            category = "bug-model-differs"
        }
        return Check(category: category, problems: c.problems, detail: c.problems.first ?? "")
    }

    /// A diagram type merfolk does not parse yet: `MF1001` for a source Mermaid detects as one.
    static let unsupportedFamilyCategory = "unsupported-family"

    /// Whether `source` is a diagram type merfolk does not parse yet: Mermaid detects a type, and it is
    /// not a family merfolk has, or its family is still a stub.
    static func unsupportedFamily(_ source: String) -> Bool {
        let src = MermaidSource(Array(source.utf16))
        guard let detected = DiagramDetector.detect(src.detectionText, src.text) else { return false }
        guard let family = detected.family else { return true }
        return !Families.isSupported(family)
    }

    /// Whether Mermaid detects `source` as one of merfolk's families that is still a stub.
    static func stubFamily(_ source: String) -> Bool {
        let src = MermaidSource(Array(source.utf16))
        guard let family = DiagramDetector.detect(src.detectionText, src.text)?.family else { return false }
        return !Families.isSupported(family)
    }

    /// Why strict mode rejects a source Mermaid accepts, from its first error.
    static func rejectCategory(_ source: String, _ diagnostics: [Diagnostic]) -> String {
        guard let d = diagnostics.first(where: { $0.severity == .error }) else { return "bug-rejects-valid" }
        if d.code.code == "MF1001" && unsupportedFamily(source) { return unsupportedFamilyCategory }
        let units = Array(source.utf16)
        let start = d.range.start
        func at(_ prefix: String) -> Bool {
            let p = Array(prefix.utf16)
            if start < 0 || start > units.count || units.count - start < p.count { return false }
            return Array(units[start..<(start + p.count)]) == p
        }
        switch d.code.code {
        case "MF2001":
            if at("subgraph") || at("end") || at("direction") { return "unsupported-subgraph" }
            if at("classDef") { return "unsupported-classDef" }
            if at("class") { return "unsupported-class" }
            if at("style") { return "unsupported-style" }
            if at("linkStyle") { return "unsupported-linkStyle" }
            if at("click") { return "unsupported-click" }
            if at("accTitle") || at("accDescr") { return "unsupported-accessibility" }
            return "unsupported-statement"
        case "MF2002": return "unsupported-shape"
        case "MF2003": return "unsupported-edge"
        case "MF2004":
            if at("&") { return "unsupported-node-list" }
            if at(":::") { return "unsupported-class" }
            if at("@") { return "unsupported-shape-data" }
            if at("\"`") || at("`") { return "unsupported-markdown" }
            if at("---") { return "unsupported-frontmatter" }
            if at("%%") { return "unsupported-directive" }
            if at("flowchart-elk") { return "unsupported-elk" }
            return "unsupported-syntax"
        case "MF3001", "MF3002", "MF3003": return "limit"
        case "MF9001": return "bug-internal-error"
        default: return "bug-rejects-valid"
        }
    }

    /// Problems found so far; `htmlOnly` stays true while every one is a string holding HTML that the
    /// DOMPurify model does not reach (`html-label`).
    struct Comparison {
        var problems: [String] = []
        var htmlOnly = true

        mutating func bug(_ problem: String) {
            problems.append(problem)
            htmlOnly = false
        }

        mutating func html(_ problem: String) {
            problems.append(problem)
        }

        /// Mermaid's string `mermaid` and merfolk's `ours`, which differ (`problem` says how). They are
        /// equal when Mermaid's is merfolk's as DOMPurify writes it (`DomPurify.sanitize`, `sawTag` as
        /// there); `html-label` when merfolk's holds HTML the model does not reach; else a real difference.
        mutating func string(_ problem: String, _ mermaid: String?, _ ours: String?, sawTag: Bool = false) {
            switch MermaidOracle.verdict(mermaid, ours, sawTag) {
            case MermaidOracle.sameVerdict: break
            case MermaidOracle.htmlVerdict: html(problem)
            default: bug(problem)
            }
        }

        /// Two lists of strings, which differ (`problem` says how): `string`'s rule, item by item.
        mutating func strings(_ problem: String, _ mermaid: [String?], _ ours: [String?]) {
            if mermaid.count != ours.count {
                bug(problem)
                return
            }
            var worst = MermaidOracle.sameVerdict
            for k in mermaid.indices { worst = max(worst, MermaidOracle.verdict(mermaid[k], ours[k], false)) }
            switch worst {
            case MermaidOracle.sameVerdict: break
            case MermaidOracle.htmlVerdict: html(problem)
            default: bug(problem)
            }
        }
    }

    fileprivate static let sameVerdict = 0
    fileprivate static let htmlVerdict = 1
    fileprivate static let differentVerdict = 2

    /// `sameVerdict`, `htmlVerdict` or `differentVerdict`, as `Comparison.string` decides.
    fileprivate static func verdict(_ mermaid: String?, _ ours: String?, _ sawTag: Bool) -> Int {
        if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return sameVerdict }
        guard let mermaid, let ours else { return differentVerdict }
        guard let sanitized = DomPurify.sanitize(ours, sawTag) else { return htmlVerdict }
        return same(sanitized, mermaid) ? sameVerdict : differentVerdict
    }

    private static let topKeys = ["accDescr", "accTitle", "classDefs", "diagramType", "direction", "edgeDefaults", "edges", "subgraphs", "vertices"]
    private static let vertexKeys = [
        "assetHeight", "assetWidth", "classes", "constraint", "form", "icon", "id", "img", "label", "labelType", "link", "linkTarget",
        "pos", "shape", "styles", "tooltip",
    ]
    private static let edgeKeys = [
        "animate", "animation", "classes", "end", "id", "interpolate", "isUserDefinedId", "label", "labelType", "length", "start",
        "stroke", "style", "type",
    ]
    private static let subgraphKeys = ["classes", "dir", "id", "labelType", "nodes", "title"]

    /// The keys of a vertex whose id is a subgraph's: its styles and classes are the cluster's.
    private static let subgraphVertexKeys = ["classes", "id", "label", "labelType", "shape", "styles"]

    /// UTF-16 equality, as Kotlin's `==` (conformance/README.md, parser choice 12).
    private static func same(_ a: String, _ b: String) -> Bool { Array(a.utf16) == Array(b.utf16) }

    private static func name(_ head: EdgeHead) -> String {
        switch head {
        case .arrow: return "arrow"
        case .none: return "none"
        case .cross: return "cross"
        case .circle: return "circle"
        }
    }

    /// Mermaid's name for a mark at the end of an edge: `arrow_open` for none.
    private static func mermaidHead(_ head: EdgeHead) -> String {
        switch head {
        case .none: return "arrow_open"
        case .arrow: return "arrow_point"
        case .cross: return "arrow_cross"
        case .circle: return "arrow_circle"
        }
    }

    // `animate`, `animation` and `interpolate` are recorded as FlowDB holds them (whatever edge data
    // gave), and merfolk keeps what Mermaid's renderer reads: `animate`'s truthiness, and the others'
    // String() when truthy (a falsy curve falls back to the default).

    /// JavaScript's truthiness of a recorded value; a missing one is false.
    private static func truthy(_ v: JsonValue?) -> Bool {
        switch v {
        case nil, .null?: return false
        case .bool(let b)?: return b
        case .string(let s)?: return !s.utf16.isEmpty
        case .number(let token)?: return token.contains { $0 >= "1" && $0 <= "9" }
        default: return true
        }
    }

    /// A recorded value as merfolk keeps it: its text when truthy, else nil.
    private static func scalarText(_ v: JsonValue?) throws -> String? {
        truthy(v) ? jsString(v) : nil
    }

    /// JavaScript's String() of a recorded value (a number's JSON token is already what String() gives).
    private static func jsString(_ v: JsonValue?) -> String {
        switch v {
        case nil, .null?: return "null"
        case .string(let s)?: return s
        case .bool(let b)?: return b ? "true" : "false"
        case .number(let token)?: return token
        case .array(let items)?: return items.map { $0 == .null ? "" : jsString($0) }.joined(separator: ",")
        case .object?: return "[object Object]"
        }
    }

    private static func name(_ stroke: EdgeStroke) -> String {
        switch stroke {
        case .solid: return "solid"
        case .dotted: return "dotted"
        case .thick: return "thick"
        case .invisible: return "invisible"
        }
    }

    /// The fields merfolk models; any other field Mermaid recorded is a difference.
    static func compareModel(_ db: [String: JsonValue], _ model: FlowchartModel, _ c: inout Comparison) throws {
        for key in Json.sortedKeys(db) where !topKeys.contains(key) {
            c.bug("\(key): not modelled by merfolk")
        }
        let subgraphs = try array(db, "subgraphs")
        // A vertex whose id is a subgraph's carries the subgraph's styles and the classes it is drawn with.
        var subgraphVertices: [[UInt16]: [String: JsonValue]] = [:]
        for v in try array(db, "vertices") {
            guard case .object(let o) = v else { throw JsonError("vertices must be objects") }
            subgraphVertices[Array(try string(o, "id").utf16)] = o
        }
        let clusters = model.clusters.map {
            Cluster(
                id: $0.id, title: $0.title, direction: $0.direction?.rawValue, children: $0.children, classes: $0.classes, styles: $0.styles,
                titleMarkdown: $0.titleMarkdown
            )
        }
        try compareSubgraphs(subgraphs, clusters, &c, subgraphVertices)
        try compareClassDefs(try array(db, "classDefs"), model, &c)
        try compareEdgeDefaults(db["edgeDefaults"], model, &c)
        compareOptional("accTitle", try optionalString(db, "accTitle"), model.accTitle, &c)
        compareOptional("accDescr", try optionalString(db, "accDescr"), model.accDescr, &c)
        let direction: String
        switch db["direction"] {
        case nil, .null?: direction = "TB"
        case .string(let d)?: direction = d
        default: throw JsonError("direction must be a string or null")
        }
        if !same(direction, model.direction.rawValue) {
            c.bug("direction: Mermaid \(direction), merfolk \(model.direction.rawValue)")
        }

        // Mermaid also lists a subgraph id as a vertex once an edge names it; it draws only the
        // cluster, and merfolk's model has no node for it.
        var subgraphIds = Set<[UInt16]>()
        for i in subgraphs.indices {
            guard case .object(let g) = subgraphs[i] else { throw JsonError("subgraphs[\(i)] is not an object") }
            subgraphIds.insert(Array(try string(g, "id").utf16))
        }
        let all = try array(db, "vertices")
        var vertices: [[String: JsonValue]] = []
        var indices: [Int] = []
        for i in all.indices {
            guard case .object(let v) = all[i] else { throw JsonError("vertices[\(i)] is not an object") }
            if subgraphIds.contains(Array(try string(v, "id").utf16)) { continue }
            vertices.append(v)
            indices.append(i)
        }
        if vertices.count != model.nodes.count { c.bug("vertices: Mermaid has \(vertices.count), merfolk \(model.nodes.count)") }
        for i in 0..<min(vertices.count, model.nodes.count) {
            let v = vertices[i]
            let node = model.nodes[i]
            let path = "vertices[\(indices[i])]"
            for key in Json.sortedKeys(v) where !vertexKeys.contains(key) {
                c.bug("\(path).\(key): not modelled by merfolk")
            }
            let id = try string(v, "id")
            if !same(id, node.id) { c.bug("\(path).id: Mermaid \(quote(id)), merfolk \(quote(node.id))") }
            compareLabelOf("\(path).label", try string(v, "label"), try optionalString(v, "labelType"), node.label, node.labelMarkdown, &c)
            compareStrings("\(path).classes", try stringList(v, "classes"), node.classes, &c)
            compareStrings("\(path).styles", try stringList(v, "styles"), node.styles, &c)
            compareOptional("\(path).link", try optionalString(v, "link"), node.click?.link, &c)
            compareOptional("\(path).linkTarget", try optionalString(v, "linkTarget"), node.click?.target, &c)
            let tooltip = try optionalString(v, "tooltip")
            if let tooltip, let ours = node.tooltip {
                compareLabel("\(path).tooltip", tooltip, ours, &c, breaks: false)
            } else {
                compareOptional("\(path).tooltip", tooltip, node.tooltip, &c)
            }
            let shape = try optionalString(v, "shape")
            if NodeShape.forMermaidType(shape) != node.shape { c.bug("\(path).shape: Mermaid \(shape ?? "null"), merfolk \(node.shape.modelName)") }
            let asset = node.asset
            compareText("\(path).icon", try optionalString(v, "icon"), asset?.icon, &c)
            compareText("\(path).img", try optionalString(v, "img"), asset?.image, &c)
            compareText("\(path).form", try optionalString(v, "form"), asset?.form, &c)
            compareText("\(path).pos", try optionalString(v, "pos"), asset?.pos, &c)
            compareText("\(path).constraint", try optionalString(v, "constraint"), asset?.constraint, &c)
            try compareNumber("\(path).assetWidth", v["assetWidth"], asset?.width, &c)
            try compareNumber("\(path).assetHeight", v["assetHeight"], asset?.height, &c)
        }

        let edges = try array(db, "edges")
        if edges.count != model.edges.count { c.bug("edges: Mermaid has \(edges.count), merfolk \(model.edges.count)") }
        for i in 0..<min(edges.count, model.edges.count) {
            guard case .object(let e) = edges[i] else { throw JsonError("edges[\(i)] is not an object") }
            let edge = model.edges[i]
            let path = "edges[\(i)]"
            for key in Json.sortedKeys(e) where !edgeKeys.contains(key) {
                c.bug("\(path).\(key): not modelled by merfolk")
            }
            compareStrings("\(path).classes", try stringList(e, "classes"), edge.classes, &c)
            compareStrings("\(path).style", try stringList(e, "style"), edge.styles, &c)
            let start = try string(e, "start")
            let end = try string(e, "end")
            if !same(start, edge.from) || !same(end, edge.to) {
                c.bug("\(path): Mermaid \(quote(start)) to \(quote(end)), merfolk \(quote(edge.from)) to \(quote(edge.to))")
            }
            let id = try string(e, "id")
            if !same(id, edge.mermaidId) { c.bug("\(path).id: Mermaid \(quote(id)), merfolk \(quote(edge.mermaidId))") }
            let userDefined = e["isUserDefinedId"] == .bool(true)
            if userDefined != (edge.userId != nil) { c.bug("\(path).isUserDefinedId: Mermaid \(userDefined), merfolk \(edge.userId != nil)") }
            let type = try optionalString(e, "type")
            let ourType = edge.startHead != .none ? "double_" + mermaidHead(edge.startHead) : mermaidHead(edge.head)
            if type != ourType {
                c.bug("\(path).type: Mermaid \(type ?? "null"), merfolk heads \(name(edge.startHead)) and \(name(edge.head))")
            }
            let strokeName = try optionalString(e, "stroke")
            let stroke: EdgeStroke?
            switch strokeName {
            case "normal"?: stroke = .solid
            case "dotted"?: stroke = .dotted
            case "thick"?: stroke = .thick
            case "invisible"?: stroke = .invisible
            default: stroke = nil
            }
            if stroke != edge.stroke { c.bug("\(path).stroke: Mermaid \(strokeName ?? "null"), merfolk \(name(edge.stroke))") }
            let animate = truthy(e["animate"])
            if animate != edge.animate { c.bug("\(path).animate: Mermaid \(animate), merfolk \(edge.animate)") }
            let animation = try scalarText(e["animation"])
            if animation != edge.animation { c.bug("\(path).animation: Mermaid \(animation ?? "null"), merfolk \(edge.animation ?? "null")") }
            // Mermaid's `interpolate`, from `linkStyle` or edge data's `curve`: its text when truthy.
            let interpolate = try scalarText(e["interpolate"])
            if interpolate != edge.interpolate {
                c.bug("\(path).interpolate: Mermaid \(interpolate ?? "null"), merfolk \(edge.interpolate ?? "null")")
            }
            var length: String?
            if case .number(let token)? = e["length"] { length = token }
            if length != String(edge.length) { c.bug("\(path).length: Mermaid \(length ?? "null"), merfolk \(edge.length)") }
            let label = try string(e, "label")
            let labelType = try optionalString(e, "labelType")
            let ours = labelType == "markdown" ? edge.labelMarkdown : edge.label
            if label.utf16.isEmpty {
                if let ours { c.bug("\(path).label: Mermaid none, merfolk \(quote(ours))") }
            } else if ours != nil {
                compareLabelOf("\(path).label", label, labelType, edge.label ?? "", edge.labelMarkdown, &c)
            } else {
                c.bug("\(path).label: Mermaid \(quote(label)), merfolk none")
            }
        }
    }

    /// A cluster as the comparison sees it: `direction` by name (`TB`, `BT`, `LR`, `RL`) or nil, and
    /// `children` as element ids (`node:A`, `cluster:s`), in the model's order.
    struct Cluster {
        let id: String
        let title: String
        let direction: String?
        let children: [String]
        var classes: [String] = []
        var styles: [String] = []
        var titleMarkdown: String?
    }

    /// Mermaid's `subgraphs` against the model's clusters, both inner before outer: same count; per
    /// subgraph `id` equal, `title` as a label, `dir` equal (`TD` counts as `TB`, `null` as none),
    /// `labelType` not `markdown`, and `nodes` the same ids as the cluster's children, in any order.
    /// A model with no clusters for a source that has some is one difference (the model does not have
    /// subgraphs yet).
    static func compareSubgraphs(
        _ subgraphs: [JsonValue], _ clusters: [Cluster], _ c: inout Comparison, _ vertices: [[UInt16]: [String: JsonValue]] = [:]
    ) throws {
        if subgraphs.isEmpty && clusters.isEmpty { return }
        if clusters.isEmpty {
            c.bug("subgraphs: Mermaid has \(subgraphs.count), merfolk models none")
            return
        }
        if subgraphs.count != clusters.count { c.bug("subgraphs: Mermaid has \(subgraphs.count), merfolk \(clusters.count)") }
        for i in 0..<min(subgraphs.count, clusters.count) {
            guard case .object(let g) = subgraphs[i] else { throw JsonError("subgraphs[\(i)] is not an object") }
            let cluster = clusters[i]
            let path = "subgraphs[\(i)]"
            for key in Json.sortedKeys(g) where !subgraphKeys.contains(key) {
                c.bug("\(path).\(key): not modelled by merfolk")
            }
            let id = try string(g, "id")
            if !same(id, cluster.id) { c.bug("\(path).id: Mermaid \(quote(id)), merfolk \(quote(cluster.id))") }
            compareLabelOf("\(path).title", try string(g, "title"), try optionalString(g, "labelType"), cluster.title, cluster.titleMarkdown, &c)
            // Drawn with the classes and styles of the vertex with its id, when there is one (FlowDB.getData).
            if let vertex = vertices[Array(id.utf16)] {
                let vpath = "vertex \(quote(id))"
                for key in Json.sortedKeys(vertex) where !subgraphVertexKeys.contains(key) {
                    c.bug("\(vpath).\(key): not modelled by merfolk")
                }
                compareStrings("\(vpath).classes", try stringList(vertex, "classes"), cluster.classes, &c)
                compareStrings("\(vpath).styles", try stringList(vertex, "styles"), cluster.styles, &c)
            } else {
                compareStrings("\(path).classes", try stringList(g, "classes"), cluster.classes, &c)
                if !cluster.styles.isEmpty { c.bug("\(path).styles: Mermaid none, merfolk \(cluster.styles)") }
            }
            var dir = try optionalString(g, "dir")
            if dir == "TD" { dir = "TB" }
            if dir != cluster.direction { c.bug("\(path).dir: Mermaid \(dir ?? "null"), merfolk \(cluster.direction ?? "null")") }
            var nodes: [String] = []
            for (j, n) in try array(g, "nodes").enumerated() {
                guard case .string(let node) = n else { throw JsonError("\(path).nodes[\(j)] must be a string") }
                nodes.append(node)
            }
            let members = cluster.children.map { child -> String in
                let scalars = child.unicodeScalars
                guard let colon = scalars.firstIndex(of: ":") else { return child }
                return String(scalars[scalars.index(after: colon)...])
            }
            // As a set: Mermaid's order follows its grammar (`a1 --> a2` lists a2 first).
            if sortedUtf16(nodes).map({ Array($0.utf16) }) != sortedUtf16(members).map({ Array($0.utf16) }) {
                let theirs = nodes.map { quote($0) }.joined(separator: ", ")
                let ours = members.map { quote($0) }.joined(separator: ", ")
                c.bug("\(path).nodes: Mermaid [\(theirs)], merfolk [\(ours)]")
            }
        }
    }

    private static func sortedUtf16(_ a: [String]) -> [String] {
        a.sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
    }

    /// `classDefs`, in order: id, styles and text styles exactly.
    private static func compareClassDefs(_ defs: [JsonValue], _ model: FlowchartModel, _ c: inout Comparison) throws {
        if defs.count != model.classDefs.count { c.bug("classDefs: Mermaid has \(defs.count), merfolk \(model.classDefs.count)") }
        for i in 0..<min(defs.count, model.classDefs.count) {
            guard case .object(let d) = defs[i] else { throw JsonError("classDefs[\(i)] is not an object") }
            let ours = model.classDefs[i]
            let id = try string(d, "id")
            if !same(id, ours.id) { c.bug("classDefs[\(i)].id: Mermaid \(quote(id)), merfolk \(quote(ours.id))") }
            compareStrings("classDefs[\(i)].styles", try stringList(d, "styles"), ours.styles, &c)
            compareStrings("classDefs[\(i)].textStyles", try stringList(d, "textStyles"), ours.textStyles, &c)
        }
    }

    /// `edgeDefaults` (from `linkStyle default`): present exactly when the model has a default style or curve.
    private static func compareEdgeDefaults(_ value: JsonValue?, _ model: FlowchartModel, _ c: inout Comparison) throws {
        guard let value, value != .null else {
            if model.defaultInterpolate != nil || !model.defaultEdgeStyles.isEmpty {
                c.bug("edgeDefaults: Mermaid none, merfolk \(model.defaultInterpolate ?? "null") \(model.defaultEdgeStyles)")
            }
            return
        }
        guard case .object(let d) = value else { throw JsonError("edgeDefaults is not an object") }
        compareOptional("edgeDefaults.interpolate", try optionalString(d, "interpolate"), model.defaultInterpolate, &c)
        compareStrings("edgeDefaults.style", try stringList(d, "style"), model.defaultEdgeStyles, &c)
    }

    private static func compareOptional(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout Comparison) {
        if let mermaid, let ours, same(mermaid, ours) { return }
        if mermaid == nil && ours == nil { return }
        c.bug("\(field): Mermaid \(mermaid.map { quote($0) } ?? "none"), merfolk \(ours.map { quote($0) } ?? "none")")
    }

    private static func compareStrings(_ field: String, _ mermaid: [String], _ ours: [String], _ c: inout Comparison) {
        if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
        let theirs = mermaid.map { quote($0) }.joined(separator: ", ")
        let mine = ours.map { quote($0) }.joined(separator: ", ")
        c.bug("\(field): Mermaid [\(theirs)], merfolk [\(mine)]")
    }

    /// A string list key that may be missing (an empty list).
    private static func stringList(_ obj: [String: JsonValue], _ key: String) throws -> [String] {
        guard let v = obj[key] else { return [] }
        guard case .array(let items) = v else { throw JsonError("\(key) must be an array") }
        var out: [String] = []
        for (j, n) in items.enumerated() {
            guard case .string(let s) = n else { throw JsonError("\(key)[\(j)] must be a string") }
            out.append(s)
        }
        return out
    }

    /// A label of the given Mermaid `labelType`: a Markdown one is compared with the model's Markdown source
    /// (and the model must have one), any other with the label as drawn (and the model must have none).
    private static func compareLabelOf(
        _ field: String, _ mermaid: String, _ labelType: String?, _ ours: String, _ oursMarkdown: String?, _ c: inout Comparison
    ) {
        if labelType == "markdown" {
            guard let oursMarkdown else {
                c.bug("\(field): Mermaid has a Markdown string, merfolk plain text")
                return
            }
            compareLabel(field, mermaid, oursMarkdown, &c, breaks: false)
            return
        }
        if oursMarkdown != nil { c.bug("\(field): Mermaid has plain text, merfolk a Markdown string") }
        compareLabel(field, mermaid, ours, &c)
    }

    /// A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk does (unless `breaks` is
    /// false), is merfolk's, or merfolk's as DOMPurify writes it (`Comparison.string`). When Mermaid's
    /// held a `<br>`, DOMPurify saw a `<` that merfolk's label, with a line break there, no longer holds.
    private static func compareLabel(_ field: String, _ mermaid: String, _ ours: String, _ c: inout Comparison, breaks: Bool = true) {
        let drawn = breaks ? lineBreaks(mermaid) : mermaid
        if same(drawn, ours) { return }
        c.string("\(field): Mermaid \(quote(mermaid)), merfolk \(quote(ours))", drawn, ours, sawTag: !same(drawn, mermaid))
    }

    /// `<br>`, `<br/>` and `<br />` (any case, any JavaScript white space before the `/`) become `\n`.
    static func lineBreaks(_ text: String) -> String {
        let s = Array(text.utf16)
        if !s.contains(0x3C) { return text }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if c == 0x3C && i + 2 < s.count && (s[i + 1] == 0x62 || s[i + 1] == 0x42) && (s[i + 2] == 0x72 || s[i + 2] == 0x52) {
                var j = i + 3
                while j < s.count && CharClasses.isJsSpace(s[j]) { j += 1 }
                if j < s.count && s[j] == 0x2F { j += 1 }
                if j < s.count && s[j] == 0x3E {
                    out.append(0x0A)
                    i = j + 1
                    continue
                }
            }
            out.append(c)
            i += 1
        }
        return String(decoding: out, as: UTF16.self)
    }

    /// An icon or image field: Mermaid's value (left out when not set) and merfolk's, exactly.
    private static func compareText(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout Comparison) {
        let equal: Bool
        if let mermaid, let ours { equal = same(mermaid, ours) } else { equal = mermaid == nil && ours == nil }
        if !equal { c.bug("\(field): Mermaid \(mermaid.map { quote($0) } ?? "none"), merfolk \(ours.map { quote($0) } ?? "none")") }
    }

    /// `assetWidth` or `assetHeight`: Mermaid's number (left out when not set) and merfolk's, as numbers.
    private static func compareNumber(_ field: String, _ mermaid: JsonValue?, _ ours: Double?, _ c: inout Comparison) throws {
        let value: Double?
        switch mermaid {
        case nil, .null?: value = nil
        case .number(let token)?: value = Double(token)
        default: throw JsonError("\(field) must be a number or null")
        }
        if value != ours { c.bug("\(field): Mermaid \(value.map { "\($0)" } ?? "none"), merfolk \(ours.map { "\($0)" } ?? "none")") }
    }

    private static func quote(_ s: String) -> String {
        String(Json.write(.string(s)).dropLast())
    }

    private static func array(_ obj: [String: JsonValue], _ key: String) throws -> [JsonValue] {
        guard case .array(let items)? = obj[key] else { throw JsonError("\(key) must be an array") }
        return items
    }

    private static func string(_ obj: [String: JsonValue], _ key: String) throws -> String {
        guard case .string(let s)? = obj[key] else { throw JsonError("\(key) must be a string") }
        return s
    }

    private static func optionalString(_ obj: [String: JsonValue], _ key: String) throws -> String? {
        switch obj[key] {
        case nil, .null?: return nil
        case .string(let s)?: return s
        default: throw JsonError("\(key) must be a string or null")
        }
    }

    /// A normal run: a fixture pending in this language must record the category it gets now, so a
    /// fixture that moves to another category (a `bug-*` one, say) cannot stay hidden behind an old
    /// reason. Returns the failure, or nil.
    static func staleReason(_ fixture: Fixtures.Fixture, category: String) -> String? {
        if !fixture.pendingIn.contains(Fixtures.language) { return nil }
        let recorded = fixture.pendingReason[Fixtures.language]
        if recorded == category { return nil }
        return "pendingReason.\(Fixtures.language) is \(recorded ?? "missing") but the category is now \(category); "
            + "run the \(Fixtures.language) regenerator and review the change"
    }

    /// Regenerating: sets this language in `pendingIn` exactly when the fixture fails, and this
    /// language's `pendingReason` entry to `category` while it fails. Other languages' entries stay as
    /// they are; each key goes once no language is left in it. Returns whether `fixture.json` changed.
    static func updateMarkers(_ fixture: Fixtures.Fixture, failing: Bool, category: String) throws -> Bool {
        let url = fixture.dir.appendingPathComponent("fixture.json")
        let text = try Fixtures.readText(url)
        guard case .object(let meta) = try Json.parse(text) else { throw JsonError("fixture.json is not an object") }
        let pendingIn = Fixtures.languages.filter { $0 == Fixtures.language ? failing : fixture.pendingIn.contains($0) }
        var reasons: [String: JsonValue] = [:]
        for language in pendingIn {
            let reason = language == Fixtures.language ? category : fixture.pendingReason[language]
            if let reason { reasons[language] = .string(reason) }
        }
        var members = meta
        members["pendingIn"] = pendingIn.isEmpty ? nil : .array(pendingIn.map { .string($0) })
        members["pendingReason"] = reasons.isEmpty ? nil : .object(reasons)
        let updated = Json.write(.object(members))
        if Array(updated.utf8) == Array(text.utf8) { return false }
        try updated.write(to: url, atomically: true, encoding: .utf8)
        return true
    }

    /// The summary table: fixtures with a `mermaidDb` stage by category, agreement first, then by count.
    /// The summary table of one corpus: its fixtures by category, agreement first, then by count. The
    /// flowchart corpus's first line reads as it did before families: `mermaid oracle (swift): …`.
    static func summary(_ categories: [String], family corpus: String = family) -> String {
        var counts: [String: Int] = [:]
        for c in categories { counts[c, default: 0] += 1 }
        let rows = counts.sorted { a, b in
            let ra = a.key == agree ? 0 : 1
            let rb = b.key == agree ? 0 : 1
            if ra != rb { return ra < rb }
            if a.value != b.value { return a.value > b.value }
            return a.key.utf16.lexicographicallyPrecedes(b.key.utf16)
        }
        let which = corpus == family ? "" : ", " + corpus.replacingOccurrences(of: "mermaid-", with: "")
        var out = "mermaid oracle\(which) (\(Fixtures.language)): \(categories.count) fixtures, \(counts[agree] ?? 0) agree"
        for row in rows {
            out += "\n  " + padEnd(row.key, 28) + padStart(String(row.value), 5)
        }
        return out
    }

    private static func padEnd(_ s: String, _ width: Int) -> String {
        s + String(repeating: " ", count: max(0, width - s.utf16.count))
    }

    private static func padStart(_ s: String, _ width: Int) -> String {
        String(repeating: " ", count: max(0, width - s.utf16.count)) + s
    }
}
