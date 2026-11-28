@_spi(Preview) @testable import MerfolkCore

// The block diagram family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's block database as tools/oracle/families.mjs records
// it (every block in the database's order with its children, the edges, the classDefs). Mermaid's
// made-up ids are `generated-<k>` in the recording; merfolk's (`id-<n>`) are renamed the same way, in
// the order their blocks are in the database.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/block/BlockConformance.kt.

enum BlockConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { BlockFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .block(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("block")
            members["nodes"] = .array(m.nodes.map { node($0) })
            members["database"] = .array(m.database.map { .number(String($0)) })
            members["edges"] = .array(
                m.edges.map { e in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(e.elementId)
                    o["id"] = .string(e.id)
                    o["start"] = e.start.map { .string($0) } ?? .null
                    o["end"] = e.end.map { .string($0) } ?? .null
                    if !e.label.isEmpty { o["label"] = .string(e.label) }
                    o["arrowStart"] = .string(e.arrowStart.mermaidName)
                    o["arrowEnd"] = .string(e.arrowEnd.mermaidName)
                    if e.thick { o["thick"] = .bool(true) }
                    if e.dotted { o["dotted"] = .bool(true) }
                    if let d = e.directions { o["directions"] = .array(d.map { .string($0) }) }
                    o["range"] = Fixtures.rangeJson(e.range)
                    return .object(o)
                }
            )
            if !m.classDefs.isEmpty {
                members["classDefs"] = .array(
                    m.classDefs.map { d in
                        .object([
                            "id": .string(d.id), "styles": .array(d.styles.map { .string($0) }),
                            "textStyles": .array(d.textStyles.map { .string($0) }),
                        ])
                    }
                )
            }
            if let v = m.padding { members["padding"] = Conformance.number(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func node(_ b: BlockNode) -> JsonValue {
            var o: [String: JsonValue] = [:]
            o["elementId"] = .string(b.elementId)
            o["id"] = b.id.map { .string($0) } ?? .null
            o["type"] = b.type.map { .string($0.mermaidName) } ?? .null
            o["label"] = b.label.map { .string($0) } ?? .null
            if let v = b.widthInColumns { o["widthInColumns"] = Conformance.number(v) }
            if let v = b.columns { o["columns"] = Conformance.number(v) }
            if let v = b.spaceCount { o["spaceCount"] = Conformance.number(v) }
            if let d = b.directions { o["directions"] = .array(d.map { .string($0) }) }
            if let c = b.classes { o["classes"] = .array(c.map { .string($0) }) }
            if let s = b.styles { o["styles"] = .array(s.map { .string($0) }) }
            if let v = b.colorIndex { o["colorIndex"] = .number(String(v)) }
            if !b.children.isEmpty { o["children"] = .array(b.children.map { .number(String($0)) }) }
            if b.generated { o["generated"] = .bool(true) }
            o["range"] = Fixtures.rangeJson(b.range)
            return .object(o)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .block(let m) = model else { return [] }
            return BlockFamily.elementIds(m)
        }

        /// The first `id-<digits>` in `s`, or nil.
        private static func generatedPrefix(_ s: [UInt16]) -> [UInt16]? {
            var i = 0
            while i + 3 < s.count {
                if s[i] == ch("i") && s[i + 1] == ch("d") && s[i + 2] == ch("-") && CharClasses.isDigit(s[i + 3]) {
                    var e = i + 3
                    while e < s.count && CharClasses.isDigit(s[e]) { e += 1 }
                    return Array(s[i..<e])
                }
                i += 1
            }
            return nil
        }

        /// Every `id-<digits>` in `s` replaced by its name in `names`, as Kotlin's regex replace does.
        private static func rename(_ s: String?, _ names: [[UInt16]: String]) -> String? {
            guard let s else { return nil }
            let u = Array(s.utf16)
            var out: [UInt16] = []
            var i = 0
            while i < u.count {
                if i + 3 < u.count && u[i] == ch("i") && u[i + 1] == ch("d") && u[i + 2] == ch("-") && CharClasses.isDigit(u[i + 3]) {
                    var e = i + 3
                    while e < u.count && CharClasses.isDigit(u[e]) { e += 1 }
                    let g = Array(u[i..<e])
                    if let name = names[g] { out.append(contentsOf: name.utf16) } else { out.append(contentsOf: g) }
                    i = e
                    continue
                }
                out.append(u[i])
                i += 1
            }
            return String(decoding: out, as: UTF16.self)
        }

        private func numberOrNil(_ d: [String: JsonValue], _ key: String) -> String? { d[key] == nil ? nil : Conformance.numberText(d, key) }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .block(let m) = model else {
                c.bug("strict mode has no block model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            // merfolk's made-up ids, `generated-<k>` by the database order of the blocks that have them.
            var names: [[UInt16]: String] = [:]
            var count = 0
            for i in m.database {
                let b = m.nodes[i]
                guard let id = b.id, b.generated, let base = Hooks.generatedPrefix(Array(id.utf16)) else { continue }
                if names[base] == nil {
                    count += 1
                    names[base] = "generated-\(count)"
                }
            }
            let blocks = X.array(db, "blocks")
            if blocks.count != m.database.count { c.bug("blocks: Mermaid has \(blocks.count), merfolk \(m.database.count)") }
            for k in 0..<min(blocks.count, m.database.count) {
                guard case .object(let d) = blocks[k] else { continue }
                let b = m.nodes[m.database[k]]
                let at = "block \(k)"
                X.compare("\(at) id", X.optional(d, "id"), Hooks.rename(b.id, names), &c)
                X.compare("\(at) type", X.optional(d, "type"), b.type?.mermaidName, &c)
                X.compare("\(at) label", X.optional(d, "label"), Hooks.rename(b.label, names), &c)
                X.compare("\(at) widthInColumns", numberOrNil(d, "widthInColumns"), b.widthInColumns.map { JsNumber.string($0) }, &c)
                X.compare("\(at) columns", numberOrNil(d, "columns"), b.columns.map { JsNumber.string($0) }, &c)
                X.compare("\(at) width", numberOrNil(d, "width"), b.spaceCount.map { JsNumber.string($0) }, &c)
                X.compare("\(at) colorIndex", numberOrNil(d, "colorIndex"), b.colorIndex.map { String($0) }, &c)
                X.compareList("\(at) directions", X.strings(d, "directions"), b.directions ?? [], &c)
                X.compareList("\(at) classes", X.strings(d, "classes"), b.classes ?? [], &c)
                X.compareList("\(at) styles", X.strings(d, "styles"), b.styles ?? [], &c)
                let children: [String?] = X.array(d, "children").map { v in
                    if case .string(let s) = v { return s }
                    return nil
                }
                let ours: [String?] = b.children.map { Hooks.rename(m.nodes[$0].id, names) }
                if children != ours { c.bug("\(at) children: Mermaid \(children), merfolk \(ours)") }
            }
            let edges = X.array(db, "edges")
            if edges.count != m.edges.count { c.bug("edges: Mermaid has \(edges.count), merfolk \(m.edges.count)") }
            for k in 0..<min(edges.count, m.edges.count) {
                guard case .object(let d) = edges[k] else { continue }
                let e = m.edges[k]
                let at = "edge \(k)"
                X.compare("\(at) id", X.optional(d, "id"), Hooks.rename(e.id, names), &c)
                X.compare("\(at) start", X.optional(d, "start"), Hooks.rename(e.start, names), &c)
                X.compare("\(at) end", X.optional(d, "end"), Hooks.rename(e.end, names), &c)
                X.compare("\(at) label", X.text(d, "label"), e.label, &c)
                X.compare("\(at) arrowTypeStart", X.text(d, "arrowTypeStart"), e.arrowStart.mermaidName, &c)
                X.compare("\(at) arrowTypeEnd", X.text(d, "arrowTypeEnd"), e.arrowEnd.mermaidName, &c)
                X.compare("\(at) thickness", X.text(d, "thickness"), e.thick ? "thick" : "normal", &c)
                X.compare("\(at) pattern", X.text(d, "pattern"), e.dotted ? "dotted" : "solid", &c)
                X.compareList("\(at) directions", X.strings(d, "directions"), e.directions ?? [], &c)
            }
            let defs = X.array(db, "classDefs")
            if defs.count != m.classDefs.count { c.bug("classDefs: Mermaid has \(defs.count), merfolk \(m.classDefs.count)") }
            for k in 0..<min(defs.count, m.classDefs.count) {
                guard case .object(let d) = defs[k] else { continue }
                let def = m.classDefs[k]
                X.compare("classDef \(k) id", X.text(d, "id"), def.id, &c)
                X.compareList("classDef \(def.id) styles", X.strings(d, "styles"), def.styles, &c)
                X.compareList("classDef \(def.id) textStyles", X.strings(d, "textStyles"), def.textStyles, &c)
            }
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "blocks", "classDefs", "diagramType", "edges", "title"]
    }
}
