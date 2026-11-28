@_spi(Preview) @testable import MerfolkCore

// The state family's conformance hooks (see FamilyConformance.swift): `model.json`, the scene's element
// ids, and the comparison with Mermaid's database, whose projection (tools/oracle/families.mjs,
// projectState) records getData()'s nodes and edges, the classDefs, the links and the direction.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/state/StateConformance.kt.

enum StateConformance {
    static let hooks = StateHooks()
}

struct StateHooks: FamilyConformance {
    var family: any DiagramFamily.Type { StateFamily.self }

    func modelJson(_ model: DiagramModel) -> JsonValue {
        guard case .state(let m) = model else { return .null }
        var members: [String: JsonValue] = [:]
        members["type"] = .string("state")
        members["direction"] = .string(m.drawnDirection.rawValue)
        members["nodes"] = .array(
            m.nodes.map { node in
                var n: [String: JsonValue] = [:]
                n["id"] = .string(node.id)
                n["elementId"] = .string(node.elementId)
                n["shape"] = node.shape.map { .string($0.mermaidName) } ?? .null
                n["label"] = .string(node.label)
                if !node.descriptions.isEmpty { n["descriptions"] = .array(node.descriptions.map { .string($0) }) }
                n["parent"] = node.parent.map { .string($0) } ?? .null
                if node.isGroup { n["isGroup"] = .bool(true) }
                if let d = node.direction { n["direction"] = .string(d.rawValue) }
                if let p = node.notePosition { n["notePosition"] = .string(p) }
                if let f = node.noteFor { n["noteFor"] = .string(f) }
                if !node.classes.isEmpty { n["classes"] = .array(node.classes.map { .string($0) }) }
                if !node.styles.isEmpty { n["styles"] = .array(node.styles.map { .string($0) }) }
                if let c = node.colorIndex { n["colorIndex"] = Json.integer(c) }
                n["range"] = Fixtures.rangeJson(node.range)
                return .object(n)
            }
        )
        members["edges"] = .array(
            m.edges.map { edge in
                var e: [String: JsonValue] = [:]
                e["elementId"] = .string(edge.elementId)
                e["id"] = .string(edge.id)
                e["from"] = .string(edge.from)
                e["to"] = .string(edge.to)
                e["label"] = edge.label.map { .string($0) } ?? .null
                if edge.isNote { e["isNote"] = .bool(true) }
                e["range"] = Fixtures.rangeJson(edge.range)
                return .object(e)
            }
        )
        if !m.classDefs.isEmpty {
            members["classDefs"] = .array(
                m.classDefs.map { d in
                    .object(["id": .string(d.id), "styles": .array(d.styles.map { .string($0) }), "textStyles": .array(d.textStyles.map { .string($0) })])
                }
            )
        }
        if !m.links.isEmpty {
            members["links"] = .array(m.links.map { l in .object(["id": .string(l.id), "url": .string(l.url), "tooltip": .string(l.tooltip)]) })
        }
        if let t = m.accTitle { members["accTitle"] = .string(t) }
        if let d = m.accDescr { members["accDescr"] = .string(d) }
        if let t = m.title { members["title"] = .string(t) }
        return .object(members)
    }

    /// The scene's elements: drawn states and notes in model order, then the edges, then the composite states.
    func elementIds(_ model: DiagramModel) -> [String] {
        guard case .state(let m) = model else { return [] }
        var ids: [String] = []
        for node in m.nodes where drawnAsNode(node.shape, node.isGroup) { ids.append(node.elementId) }
        for edge in m.edges { ids.append(edge.elementId) }
        for node in m.nodes where node.isGroup && node.shape == .composite { ids.append(node.elementId) }
        return ids
    }

    private func drawnAsNode(_ shape: StateShape?, _ isGroup: Bool) -> Bool { !isGroup && shape != .divider && shape != .noteGroup }

    private static let topKeys: Set<String> = ["accDescr", "accTitle", "classDefs", "diagramType", "direction", "edges", "links", "nodes", "title"]
    private static let nodeKeys: Set<String> = ["cssClasses", "cssStyles", "description", "dir", "id", "isGroup", "label", "parentId", "position", "shape", "type"]
    private static let edgeKeys: Set<String> = ["arrowTypeEnd", "classes", "end", "id", "label", "pattern", "start"]

    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
        guard case .state(let m) = model else {
            c.bug("strict mode has no state model")
            return
        }
        for k in db.keys.sorted() where !Self.topKeys.contains(k) { c.bug("Mermaid records '\(k)', which merfolk does not model") }
        compareOptional("direction", try string(db, "direction"), m.declaredDirection.rawValue, &c)
        compareOptional("accTitle", try optional(db, "accTitle"), m.accTitle, &c)
        compareOptional("accDescr", try optional(db, "accDescr"), m.accDescr, &c)
        // No `title`: the oracle records the database as getDiagramFromText leaves it, without the frontmatter
        // title (Mermaid passes that to the database only when it renders), and state diagrams have no title statement.

        // Mermaid's made-up ids (`divider-id-<n>` and a random one for a composite's last region) are
        // numbered by first appearance in the projection; merfolk's are numbered the same way here.
        let renamer = Renamer()
        let nodes = array(db, "nodes")
        if nodes.count != m.nodes.count { c.bug("nodes: Mermaid has \(nodes.count), merfolk \(m.nodes.count)") }
        // In the projection's order: each node's descriptions, id, label and parent, then each edge's end, id and start.
        var ourDescriptions: [[String]] = []
        var ourIds: [String] = []
        var ourLabels: [String] = []
        var ourParents: [String?] = []
        for node in m.nodes {
            ourDescriptions.append(node.descriptions.map { renamer.rename($0) })
            ourIds.append(renamer.rename(node.id))
            ourLabels.append(renamer.rename(node.label))
            ourParents.append(node.parent.map { renamer.rename($0) })
        }
        var ourEdges: [(String, String, String)] = []
        for e in m.edges {
            let to = renamer.rename(e.to)
            let id = renamer.rename(e.id)
            ourEdges.append((id, renamer.rename(e.from), to))
        }
        for i in 0..<min(nodes.count, m.nodes.count) {
            guard case .object(let v) = nodes[i] else { throw JsonError("nodes[\(i)] must be an object") }
            let node = m.nodes[i]
            let at = "nodes[\(i)] (\(node.id))"
            for k in v.keys.sorted() where !Self.nodeKeys.contains(k) { c.bug("\(at): Mermaid records '\(k)', which merfolk does not model") }
            let id = try string(v, "id")
            if !id.utf16.elementsEqual(ourIds[i].utf16) { c.bug("\(at): id: Mermaid \(id), merfolk \(ourIds[i])") }
            compareOptional("\(at): shape", try optional(v, "shape"), node.shape?.mermaidName, &c)
            compareLabel("\(at): label", try optional(v, "label") ?? "", ourLabels[i], &c)
            let described = try stringList(v, "description")
            if described.count != ourDescriptions[i].count {
                c.bug("\(at): description: Mermaid \(described), merfolk \(ourDescriptions[i])")
            } else {
                for k in 0..<described.count { compareLabel("\(at): description[\(k)]", described[k], ourDescriptions[i][k], &c) }
            }
            compareOptional("\(at): parentId", try optional(v, "parentId"), ourParents[i], &c)
            if bool(v, "isGroup") != node.isGroup { c.bug("\(at): isGroup: Mermaid \(bool(v, "isGroup")), merfolk \(node.isGroup)") }
            let type: String? = node.isGroup ? "group" : node.shape == .note ? "node" : nil
            compareOptional("\(at): type", try optional(v, "type"), type, &c)
            compareOptional("\(at): dir", try optional(v, "dir"), node.direction?.rawValue, &c)
            compareOptional("\(at): position", try optional(v, "position"), node.notePosition, &c)
            compareStrings("\(at): cssClasses", try stringList(v, "cssClasses"), splitSpaces(node.mermaidClasses), &c)
            compareStrings("\(at): cssStyles", try stringList(v, "cssStyles"), node.styles, &c)
        }
        let edges = array(db, "edges")
        if edges.count != m.edges.count { c.bug("edges: Mermaid has \(edges.count), merfolk \(m.edges.count)") }
        for i in 0..<min(edges.count, m.edges.count) {
            guard case .object(let v) = edges[i] else { throw JsonError("edges[\(i)] must be an object") }
            let edge = m.edges[i]
            let (id, from, to) = ourEdges[i]
            let at = "edges[\(i)] (\(edge.id))"
            for k in v.keys.sorted() where !Self.edgeKeys.contains(k) { c.bug("\(at): Mermaid records '\(k)', which merfolk does not model") }
            let mid = try string(v, "id")
            if !mid.utf16.elementsEqual(id.utf16) { c.bug("\(at): id: Mermaid \(mid), merfolk \(id)") }
            let start = try string(v, "start")
            if !start.utf16.elementsEqual(from.utf16) { c.bug("\(at): start: Mermaid \(start), merfolk \(from)") }
            let end = try string(v, "end")
            if !end.utf16.elementsEqual(to.utf16) { c.bug("\(at): end: Mermaid \(end), merfolk \(to)") }
            let label = try optional(v, "label")
            if let label, let ours = edge.label {
                compareLabel("\(at): label", label, ours, &c)
            } else if label != nil || edge.label != nil {
                c.bug("\(at): label: Mermaid \(label ?? "none"), merfolk \(edge.label ?? "none")")
            }
            compareOptional("\(at): arrowTypeEnd", try optional(v, "arrowTypeEnd") ?? "", edge.isNote ? "" : "arrow_barb", &c)
            compareOptional("\(at): pattern", try optional(v, "pattern"), edge.isNote ? "dashed" : nil, &c)
            let classes = edge.isNote ? ["transition", "note-edge"] : ["transition"]
            compareStrings("\(at): classes", try stringList(v, "classes"), classes, &c)
        }
        let defs = array(db, "classDefs")
        if defs.count != m.classDefs.count { c.bug("classDefs: Mermaid has \(defs.count), merfolk \(m.classDefs.count)") }
        for i in 0..<min(defs.count, m.classDefs.count) {
            guard case .object(let d) = defs[i] else { throw JsonError("classDefs[\(i)] must be an object") }
            let ours = m.classDefs[i]
            let did = try string(d, "id")
            if !did.utf16.elementsEqual(ours.id.utf16) { c.bug("classDefs[\(i)]: id: Mermaid \(did), merfolk \(ours.id)") }
            compareStrings("classDefs[\(i)]: styles", try stringList(d, "styles"), ours.styles, &c)
            compareStrings("classDefs[\(i)]: textStyles", try stringList(d, "textStyles"), ours.textStyles, &c)
        }
        let links = array(db, "links")
        if links.count != m.links.count { c.bug("links: Mermaid has \(links.count), merfolk \(m.links.count)") }
        for i in 0..<min(links.count, m.links.count) {
            guard case .object(let l) = links[i] else { throw JsonError("links[\(i)] must be an object") }
            let ours = m.links[i]
            compareOptional("links[\(i)]: id", try optional(l, "id"), ours.id, &c)
            compareOptional("links[\(i)]: url", try optional(l, "url"), ours.url, &c)
            compareOptional("links[\(i)]: tooltip", try optional(l, "tooltip"), ours.tooltip, &c)
        }
    }

    /// The projection's `/\s+/` split of Mermaid's class string, which merfolk keeps split at spaces as Mermaid's renderer does.
    private func splitSpaces(_ classes: [String]) -> [String] {
        var out: [String] = []
        for c in classes {
            let u = Array(c.utf16)
            var start = 0
            for i in 0...u.count where i == u.count || CharClasses.isJsSpace(u[i]) {
                if i > start { out.append(utf16String(u[start..<i])) }
                start = i + 1
            }
        }
        return out
    }

    /// The projection's renaming: `divider-id-<n>` and a generated id (Mermaid's `id-<random>-<n>`,
    /// merfolk's `id-region-<n>`), wherever they appear, each numbered `divider-<k>` or `generated-<k>`
    /// in order of first appearance.
    private final class Renamer {
        private var names: [[UInt16]: String] = [:]
        private var dividers = 0
        private var generated = 0

        func rename(_ s: String) -> String {
            let u = Array(s.utf16)
            var out: [UInt16] = []
            var i = 0
            while i < u.count {
                let end = tokenEnd(u, i)
                if end < 0 {
                    out.append(u[i])
                    i += 1
                    continue
                }
                let token = Array(u[i..<end])
                let name: String
                if let existing = names[token] {
                    name = existing
                } else {
                    if MermaidSource.startsWith(token, "divider-id-", 0) {
                        dividers += 1
                        name = "divider-\(dividers)"
                    } else {
                        generated += 1
                        name = "generated-\(generated)"
                    }
                    names[token] = name
                }
                out.append(contentsOf: name.utf16)
                i = end
            }
            return utf16String(out)
        }

        private func isDigit(_ c: UInt16) -> Bool { c >= ch("0") && c <= ch("9") }

        /// `id-[0-9a-z]+-\d+` or `divider-id-\d+` at `i` (the first alternative tried first, as the regex does).
        private func tokenEnd(_ s: [UInt16], _ i: Int) -> Int {
            if MermaidSource.startsWith(s, "id-", i) {
                var j = i + 3
                let k = j
                while j < s.count && (isDigit(s[j]) || (s[j] >= ch("a") && s[j] <= ch("z"))) { j += 1 }
                // `[0-9a-z]+` is greedy and backtracks to leave a `-\d+`.
                var cut = j
                while cut > k {
                    if cut < s.count && s[cut] == ch("-") && cut + 1 < s.count && isDigit(s[cut + 1]) {
                        var d = cut + 1
                        while d < s.count && isDigit(s[d]) { d += 1 }
                        return d
                    }
                    cut -= 1
                }
            }
            if MermaidSource.startsWith(s, "divider-id-", i) {
                var d = i + 11
                while d < s.count && isDigit(s[d]) { d += 1 }
                if d > i + 11 { return d }
            }
            return -1
        }
    }

    private func compareOptional(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout MermaidOracle.Comparison) {
        let same: Bool
        if let mermaid, let ours { same = mermaid.utf16.elementsEqual(ours.utf16) } else { same = mermaid == nil && ours == nil }
        if !same { c.bug("\(field): Mermaid \(mermaid.map { quote($0) } ?? "none"), merfolk \(ours.map { quote($0) } ?? "none")") }
    }

    private func compareStrings(_ field: String, _ mermaid: [String], _ ours: [String], _ c: inout MermaidOracle.Comparison) {
        let same = mermaid.count == ours.count && zip(mermaid, ours).allSatisfy { $0.utf16.elementsEqual($1.utf16) }
        if !same { c.bug("\(field): Mermaid \(listText(mermaid)), merfolk \(listText(ours))") }
    }

    /// Kotlin's `List.toString()`, for messages.
    private func listText(_ items: [String]) -> String { "[" + items.joined(separator: ", ") + "]" }

    /// A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk's model has it, is the same.
    /// Labels went through DOMPurify in Mermaid, which merfolk does not port: a difference around `<`,
    /// `>` or `&` is `html-label`.
    private func compareLabel(_ field: String, _ mermaid: String, _ ours: String, _ c: inout MermaidOracle.Comparison) {
        if MermaidOracle.lineBreaks(mermaid).utf16.elementsEqual(ours.utf16) { return }
        let problem = "\(field): Mermaid \(quote(mermaid)), merfolk \(quote(ours))"
        if hasHtml(mermaid) || hasHtml(ours) { c.html(problem) } else { c.bug(problem) }
    }

    private func hasHtml(_ s: String) -> Bool { s.utf16.contains(ch("<")) || s.utf16.contains(ch(">")) || s.utf16.contains(ch("&")) }

    private func quote(_ s: String) -> String {
        let w = Json.write(.string(s))
        return w.hasSuffix("\n") ? String(w.dropLast()) : w
    }

    private func array(_ obj: [String: JsonValue], _ key: String) -> [JsonValue] {
        if case .array(let items) = obj[key] { return items }
        return []
    }

    private func string(_ obj: [String: JsonValue], _ key: String) throws -> String {
        if case .string(let s) = obj[key] { return s }
        throw JsonError("\(key) must be a string")
    }

    private func optional(_ obj: [String: JsonValue], _ key: String) throws -> String? {
        switch obj[key] {
        case nil, .null: return nil
        case .string(let s): return s
        default: throw JsonError("\(key) must be a string or null")
        }
    }

    private func bool(_ obj: [String: JsonValue], _ key: String) -> Bool {
        if case .bool(let b) = obj[key] { return b }
        return false
    }

    private func stringList(_ obj: [String: JsonValue], _ key: String) throws -> [String] {
        guard let v = obj[key] else { return [] }
        guard case .array(let a) = v else { throw JsonError("\(key) must be an array") }
        return try a.enumerated().map { j, n in
            guard case .string(let s) = n else { throw JsonError("\(key)[\(j)] must be a string") }
            return s
        }
    }
}
