@_spi(Preview) @testable import MerfolkCore

// The architecture diagram family's conformance hooks (see FamilyConformance.swift): its `model.json`
// model, its element ids, and the comparison with Mermaid's ArchitectureDB as tools/oracle/families.mjs
// records it (groups, services and junctions, edges with their sides, arrows and {group} modifiers, the
// align hints, the settings the renderer reads, the title and the accessibility texts). Port changes
// line by line to kotlin/merfolk-core/src/test/.../conformance/families/architecture/ArchitectureConformance.kt.

enum ArchitectureConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { ArchitectureFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .architecture(let m) = model else { return .null }
            typealias X = Conformance
            var members: [String: JsonValue] = [:]
            members["type"] = .string("architecture")
            if let v = m.title { members["title"] = .string(v) }
            members["groups"] = .array(
                m.groups.map { g in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(g.elementId)
                    o["id"] = .string(g.id)
                    if let v = g.icon { o["icon"] = .string(v) }
                    if let v = g.title { o["title"] = .string(v) }
                    if let v = g.parent { o["parent"] = .string(v) }
                    o["range"] = Fixtures.rangeJson(g.range)
                    return .object(o)
                }
            )
            members["nodes"] = .array(
                m.nodes.map { n in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(n.elementId)
                    o["id"] = .string(n.id)
                    o["kind"] = .string(n.kind == .service ? "service" : "junction")
                    if let v = n.icon { o["icon"] = .string(v) }
                    if let v = n.iconText { o["iconText"] = .string(v) }
                    if let v = n.title { o["title"] = .string(v) }
                    if let v = n.parent { o["parent"] = .string(v) }
                    o["range"] = Fixtures.rangeJson(n.range)
                    return .object(o)
                }
            )
            members["edges"] = .array(
                m.edges.map { e in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(e.elementId)
                    o["lhsId"] = .string(e.lhsId)
                    o["lhsSide"] = .string(e.lhsSide.letter)
                    if e.lhsInto { o["lhsInto"] = .bool(true) }
                    if e.lhsGroup { o["lhsGroup"] = .bool(true) }
                    o["rhsId"] = .string(e.rhsId)
                    o["rhsSide"] = .string(e.rhsSide.letter)
                    if e.rhsInto { o["rhsInto"] = .bool(true) }
                    if e.rhsGroup { o["rhsGroup"] = .bool(true) }
                    if let v = e.title { o["title"] = .string(v) }
                    o["range"] = Fixtures.rangeJson(e.range)
                    return .object(o)
                }
            )
            if !m.alignments.isEmpty {
                members["alignments"] = .array(
                    m.alignments.map { a in
                        .object([
                            "direction": .string(a.row ? "row" : "column"),
                            "members": .array(a.members.map { .string($0) }),
                            "range": Fixtures.rangeJson(a.range),
                        ])
                    }
                )
            }
            if m.iconSize != 80.0 { members["iconSize"] = X.number(m.iconSize) }
            if m.padding != 40.0 { members["padding"] = X.number(m.padding) }
            if m.fontSize != 16.0 { members["fontSize"] = X.number(m.fontSize) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            X.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .architecture(let m) = model else { return [] }
            return ArchitectureFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .architecture(let m) = model else {
                c.bug("strict mode has no architecture model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), m.title, &c)
            X.compare("accTitle", X.optional(db, "accTitle"), m.accTitle, &c)
            X.compare("accDescr", X.optional(db, "accDescr"), m.accDescr, &c)
            let groups = X.array(db, "groups")
            if groups.count != m.groups.count { c.bug("groups: Mermaid has \(groups.count), merfolk \(m.groups.count)") }
            for k in 0..<min(groups.count, m.groups.count) {
                guard case .object(let d) = groups[k] else { continue }
                let g = m.groups[k]
                let at = "group \(k)"
                X.compare("\(at) id", X.text(d, "id"), g.id, &c)
                X.compare("\(at) icon", X.optional(d, "icon"), g.icon, &c)
                X.compare("\(at) title", X.optional(d, "title"), g.title, &c)
                X.compare("\(at) in", X.optional(d, "in"), g.parent, &c)
            }
            let nodes = X.array(db, "nodes")
            if nodes.count != m.nodes.count { c.bug("nodes: Mermaid has \(nodes.count), merfolk \(m.nodes.count)") }
            for k in 0..<min(nodes.count, m.nodes.count) {
                guard case .object(let d) = nodes[k] else { continue }
                let n = m.nodes[k]
                let at = "node \(k)"
                X.compare("\(at) id", X.text(d, "id"), n.id, &c)
                X.compare("\(at) type", X.text(d, "type"), n.kind == .service ? "service" : "junction", &c)
                X.compare("\(at) icon", X.optional(d, "icon"), n.icon, &c)
                X.compare("\(at) iconText", X.optional(d, "iconText"), n.iconText, &c)
                X.compare("\(at) title", X.optional(d, "title"), n.title, &c)
                X.compare("\(at) in", X.optional(d, "in"), n.parent, &c)
            }
            let edges = X.array(db, "edges")
            if edges.count != m.edges.count { c.bug("edges: Mermaid has \(edges.count), merfolk \(m.edges.count)") }
            for k in 0..<min(edges.count, m.edges.count) {
                guard case .object(let d) = edges[k] else { continue }
                let e = m.edges[k]
                let at = "edge \(k)"
                X.compare("\(at) lhsId", X.text(d, "lhsId"), e.lhsId, &c)
                X.compare("\(at) lhsDir", X.text(d, "lhsDir"), e.lhsSide.letter, &c)
                X.compare("\(at) rhsId", X.text(d, "rhsId"), e.rhsId, &c)
                X.compare("\(at) rhsDir", X.text(d, "rhsDir"), e.rhsSide.letter, &c)
                X.compare("\(at) title", X.optional(d, "title"), e.title, &c)
                for (key, ours) in [("lhsInto", e.lhsInto), ("lhsGroup", e.lhsGroup), ("rhsInto", e.rhsInto), ("rhsGroup", e.rhsGroup)] {
                    var theirs = false
                    if case .bool(let b) = d[key] { theirs = b }
                    if theirs != ours { c.bug("\(at) \(key): Mermaid \(theirs), merfolk \(ours)") }
                }
            }
            let hints = X.array(db, "layoutHints")
            if hints.count != m.alignments.count { c.bug("layoutHints: Mermaid has \(hints.count), merfolk \(m.alignments.count)") }
            for k in 0..<min(hints.count, m.alignments.count) {
                guard case .object(let d) = hints[k] else { continue }
                let a = m.alignments[k]
                X.compare("layoutHint \(k) direction", X.text(d, "direction"), a.row ? "row" : "column", &c)
                X.compareList("layoutHint \(k) members", X.strings(d, "members"), a.members, &c)
            }
            var config: [String: JsonValue] = [:]
            if case .object(let o) = db["config"] { config = o }
            X.compare("config iconSize", X.numberText(config, "iconSize"), JsNumber.string(m.iconSize), &c)
            X.compare("config padding", X.numberText(config, "padding"), JsNumber.string(m.padding), &c)
            X.compare("config fontSize", X.numberText(config, "fontSize"), JsNumber.string(m.fontSize), &c)
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "config", "diagramType", "edges", "groups", "layoutHints", "nodes", "title"]
    }
}
