@_spi(Preview) @testable import MerfolkCore

// The er family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its element
// ids, and the comparison with Mermaid's ErDB as tools/oracle/families.mjs records it (entities,
// attributes, keys, comments, relationships, cardinalities, identifying or not, aliases, subgraphs,
// classDefs). Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/er/ErConformance.kt.

enum ErConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { ErFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .er(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("er")
            members["direction"] = .string(m.direction.rawValue)
            members["entities"] = .array(
                m.entities.map { e in
                    var o: [String: JsonValue] = [:]
                    o["name"] = .string(e.name)
                    o["elementId"] = .string(e.elementId)
                    if let alias = e.alias { o["alias"] = .string(alias) }
                    o["attributes"] = .array(
                        e.attributes.map { a in
                            var x: [String: JsonValue] = [:]
                            x["type"] = .string(a.type)
                            x["name"] = .string(a.name)
                            if !a.keys.isEmpty { x["keys"] = strings(a.keys) }
                            if !a.comment.isEmpty { x["comment"] = .string(a.comment) }
                            return .object(x)
                        }
                    )
                    if !e.classes.isEmpty { o["classes"] = strings(e.classes) }
                    if !e.styles.isEmpty { o["styles"] = strings(e.styles) }
                    o["range"] = Fixtures.rangeJson(e.range)
                    return .object(o)
                }
            )
            members["relationships"] = .array(
                m.relationships.map { r in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(r.elementId)
                    o["entityA"] = .string(r.entityA)
                    o["entityB"] = .string(r.entityB)
                    o["role"] = .string(r.role)
                    o["cardA"] = .string(r.cardA.rawValue)
                    o["cardB"] = .string(r.cardB.rawValue)
                    o["identifying"] = .bool(r.identifying)
                    o["range"] = Fixtures.rangeJson(r.range)
                    return .object(o)
                }
            )
            if !m.subgraphs.isEmpty {
                members["subgraphs"] = .array(
                    m.subgraphs.map { s in
                        var o: [String: JsonValue] = [:]
                        o["id"] = .string(s.id)
                        o["elementId"] = .string(s.elementId)
                        o["title"] = .string(s.title)
                        o["members"] = strings(s.members)
                        o["direction"] = s.direction.map { .string($0.rawValue) } ?? .null
                        if !s.classes.isEmpty { o["classes"] = strings(s.classes) }
                        if !s.styles.isEmpty { o["styles"] = strings(s.styles) }
                        o["range"] = Fixtures.rangeJson(s.range)
                        return .object(o)
                    }
                )
            }
            if !m.classDefs.isEmpty {
                members["classDefs"] = .array(
                    m.classDefs.map { d in .object(["id": .string(d.id), "styles": strings(d.styles), "textStyles": strings(d.textStyles)]) }
                )
            }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.title { members["title"] = .string(v) }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            let st = m.settings
            if st != ErSettings.standard {
                // The `er:` settings, when the source sets any: the three box sizes, and each spacing set.
                var settings: [String: JsonValue] = [
                    "diagramPadding": Conformance.number(st.diagramPadding), "entityPadding": Conformance.number(st.entityPadding),
                    "minEntityWidth": Conformance.number(st.minEntityWidth),
                ]
                if let v = st.nodeSpacing { settings["nodeSpacing"] = Conformance.number(v) }
                if let v = st.rankSpacing { settings["rankSpacing"] = Conformance.number(v) }
                members["settings"] = .object(settings)
            }
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .er(let m) = model else { return [] }
            return ErFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .er(let m) = model else {
                c.bug("strict mode has no er model")
                return
            }
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            compare("direction", text(db, "direction"), m.direction.rawValue, &c)
            compare("accTitle", optional(db, "accTitle"), m.accTitle, &c)
            compare("accDescr", optional(db, "accDescr"), m.accDescr, &c)
            // The ER grammar has no `title` statement; the frontmatter title is not in Mermaid's database.
            compare("title", optional(db, "title"), nil, &c)

            let entities = array(db, "entities")
            if entities.count != m.entities.count { c.bug("entities: Mermaid has \(entities.count), merfolk \(m.entities.count)") }
            for k in 0..<min(entities.count, m.entities.count) {
                guard case .object(let d) = entities[k] else { continue }
                let e = m.entities[k]
                let at = "entity \(e.name)"
                for key in d.keys.sorted() where !entityKeys.contains(key) {
                    c.bug("\(at): Mermaid recorded '\(key)', which merfolk does not model")
                }
                compare("\(at) name", text(d, "name"), e.name, &c)
                compare("\(at) label", text(d, "label"), e.name, &c)
                compare("\(at) labelType", text(d, "labelType"), "markdown", &c)
                compare("\(at) alias", text(d, "alias"), e.alias ?? "", &c)
                compareList("\(at) cssClasses", strings(d, "cssClasses"), ["default"] + e.classes, &c)
                compareList("\(at) cssStyles", strings(d, "cssStyles"), e.styles, &c)
                let attributes = array(d, "attributes")
                if attributes.count != e.attributes.count { c.bug("\(at): Mermaid has \(attributes.count) attributes, merfolk \(e.attributes.count)") }
                for a in 0..<min(attributes.count, e.attributes.count) {
                    guard case .object(let da) = attributes[a] else { continue }
                    let ea = e.attributes[a]
                    compare("\(at) attribute \(a) type", text(da, "type"), ea.type, &c)
                    compare("\(at) attribute \(a) name", text(da, "name"), ea.name, &c)
                    compareList("\(at) attribute \(a) keys", strings(da, "keys"), ea.keys, &c)
                    compare("\(at) attribute \(a) comment", text(da, "comment"), ea.comment, &c)
                }
            }

            let relationships = array(db, "relationships")
            if relationships.count != m.relationships.count {
                c.bug("relationships: Mermaid has \(relationships.count), merfolk \(m.relationships.count)")
            }
            for k in 0..<min(relationships.count, m.relationships.count) {
                guard case .object(let d) = relationships[k] else { continue }
                let r = m.relationships[k]
                let at = "relationship \(k)"
                compare("\(at) entityA", text(d, "entityA"), r.entityA, &c)
                compare("\(at) entityB", text(d, "entityB"), r.entityB, &c)
                compare("\(at) roleA", text(d, "roleA"), r.role, &c)
                compare("\(at) cardA", text(d, "cardA"), r.cardA.rawValue, &c)
                compare("\(at) cardB", text(d, "cardB"), r.cardB.rawValue, &c)
                compare("\(at) relType", text(d, "relType"), r.identifying ? "IDENTIFYING" : "NON_IDENTIFYING", &c)
            }

            let subgraphs = array(db, "subgraphs")
            if subgraphs.count != m.subgraphs.count { c.bug("subgraphs: Mermaid has \(subgraphs.count), merfolk \(m.subgraphs.count)") }
            for k in 0..<min(subgraphs.count, m.subgraphs.count) {
                guard case .object(let d) = subgraphs[k] else { continue }
                let s = m.subgraphs[k]
                let at = "subgraph \(s.id)"
                compare("\(at) id", text(d, "id"), s.id, &c)
                compare("\(at) title", text(d, "title"), s.title, &c)
                compare("\(at) labelType", text(d, "labelType"), "markdown", &c)
                compare("\(at) dir", optional(d, "dir"), s.direction?.rawValue, &c)
                compareList("\(at) nodes", strings(d, "nodes"), s.members, &c)
                compareList("\(at) classes", strings(d, "classes"), s.classes, &c)
                compareList("\(at) cssStyles", strings(d, "cssStyles"), s.styles, &c)
            }

            let classDefs = array(db, "classDefs")
            if classDefs.count != m.classDefs.count { c.bug("classDefs: Mermaid has \(classDefs.count), merfolk \(m.classDefs.count)") }
            for k in 0..<min(classDefs.count, m.classDefs.count) {
                guard case .object(let d) = classDefs[k] else { continue }
                let def = m.classDefs[k]
                compare("classDef \(k) id", text(d, "id"), def.id, &c)
                compareList("classDef \(def.id) styles", strings(d, "styles"), def.styles, &c)
                compareList("classDef \(def.id) textStyles", strings(d, "textStyles"), def.textStyles, &c)
            }
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "classDefs", "diagramType", "direction", "entities", "relationships", "subgraphs", "title"]
        private let entityKeys: Set<String> = ["alias", "attributes", "cssClasses", "cssStyles", "label", "labelType", "name"]

        private func strings(_ values: [String]) -> JsonValue { .array(values.map { .string($0) }) }

        /// Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does for names.
        private func unencode(_ s: String) -> String {
            let u = Array(s.utf16)
            var out: [UInt16] = []
            var i = 0
            while i < u.count {
                if u[i] == 0xFB02 && i + 1 < u.count && u[i + 1] == 0x00B0 {
                    out.append(ch("#"))
                    i += (i + 2 < u.count && u[i + 2] == 0x00B0) ? 3 : 2
                    continue
                }
                if u[i] == 0x00B6 && i + 1 < u.count && u[i + 1] == 0x00DF {
                    out.append(ch(";"))
                    i += 2
                    continue
                }
                out.append(u[i])
                i += 1
            }
            return String(decoding: out, as: UTF16.self)
        }

        private func optional(_ obj: [String: JsonValue], _ key: String) -> String? {
            if case .string(let s) = obj[key] { return unencode(s) }
            return nil
        }

        private func text(_ obj: [String: JsonValue], _ key: String) -> String { optional(obj, key) ?? "" }

        private func array(_ obj: [String: JsonValue], _ key: String) -> [JsonValue] {
            if case .array(let a) = obj[key] { return a }
            return []
        }

        private func strings(_ obj: [String: JsonValue], _ key: String) -> [String] {
            array(obj, key).map { v in
                if case .string(let s) = v { return unencode(s) }
                return ""
            }
        }

        private func compare(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout MermaidOracle.Comparison) {
            if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
            c.string("\(field): Mermaid \(show(mermaid)), merfolk \(show(ours))", mermaid, ours)
        }

        private func compareList(_ field: String, _ mermaid: [String], _ ours: [String], _ c: inout MermaidOracle.Comparison) {
            if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
            c.strings("\(field): Mermaid \(mermaid.map { show($0) }), merfolk \(ours.map { show($0) })", mermaid, ours)
        }

        private func show(_ s: String?) -> String {
            guard let s else { return "null" }
            var out = Json.write(.string(s))
            if out.hasSuffix("\n") { out.removeLast() }
            return out
        }
    }
}
