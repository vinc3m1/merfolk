@_spi(Preview) @testable import MerfolkCore

// The requirement diagram family's conformance hooks (see FamilyConformance.swift): its `model.json`
// model, its element ids, and the comparison with Mermaid's RequirementDB as tools/oracle/families.mjs
// records it (requirements, elements, relationships, classDefs, direction, accessibility). Port
// changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/requirement/RequirementConformance.kt.

enum RequirementConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { RequirementFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .requirement(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("requirement")
            members["direction"] = .string(m.direction.rawValue)
            members["requirements"] = .array(
                m.requirements.map { r in
                    var o: [String: JsonValue] = [:]
                    o["name"] = .string(r.name)
                    o["elementId"] = .string(r.elementId)
                    o["type"] = .string(r.type)
                    if !r.requirementId.isEmpty { o["requirementId"] = .string(r.requirementId) }
                    if !r.text.isEmpty { o["text"] = .string(r.text) }
                    if !r.risk.isEmpty { o["risk"] = .string(r.risk) }
                    if !r.verifyMethod.isEmpty { o["verifyMethod"] = .string(r.verifyMethod) }
                    o["classes"] = .array(r.classes.map { .string($0) })
                    if !r.styles.isEmpty { o["styles"] = .array(r.styles.map { .string($0) }) }
                    o["range"] = Fixtures.rangeJson(r.range)
                    return .object(o)
                }
            )
            members["elements"] = .array(
                m.elements.map { e in
                    var o: [String: JsonValue] = [:]
                    o["name"] = .string(e.name)
                    o["elementId"] = .string(e.elementId)
                    if !e.type.isEmpty { o["type"] = .string(e.type) }
                    if !e.docRef.isEmpty { o["docRef"] = .string(e.docRef) }
                    o["classes"] = .array(e.classes.map { .string($0) })
                    if !e.styles.isEmpty { o["styles"] = .array(e.styles.map { .string($0) }) }
                    o["range"] = Fixtures.rangeJson(e.range)
                    return .object(o)
                }
            )
            members["relationships"] = .array(
                m.relationships.map { r in
                    .object([
                        "elementId": .string(r.elementId), "type": .string(r.type), "source": .string(r.source), "target": .string(r.target),
                        "range": Fixtures.rangeJson(r.range),
                    ])
                }
            )
            if !m.classDefs.isEmpty {
                members["classDefs"] = .array(
                    m.classDefs.map { c in
                        .object([
                            "id": .string(c.id), "styles": .array(c.styles.map { .string($0) }), "textStyles": .array(c.textStyles.map { .string($0) }),
                        ])
                    }
                )
            }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.title { members["title"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .requirement(let m) = model else { return [] }
            return RequirementFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .requirement(let m) = model else {
                c.bug("strict mode has no requirement model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("direction", X.optional(db, "direction"), m.direction.rawValue, &c)
            X.compare("accTitle", X.optional(db, "accTitle"), X.nonEmpty(m.accTitle), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            let reqs = X.array(db, "requirements")
            if reqs.count != m.requirements.count { c.bug("requirements: Mermaid has \(reqs.count), merfolk \(m.requirements.count)") }
            for k in 0..<min(reqs.count, m.requirements.count) {
                guard case .object(let d) = reqs[k] else { continue }
                let r = m.requirements[k]
                let at = "requirement \(k)"
                X.compare("\(at) name", X.text(d, "name"), r.name, &c)
                X.compare("\(at) type", X.text(d, "type"), r.type, &c)
                X.compare("\(at) requirementId", X.text(d, "requirementId"), r.requirementId, &c)
                X.compare("\(at) text", X.text(d, "text"), r.text, &c)
                X.compare("\(at) risk", X.text(d, "risk"), r.risk, &c)
                X.compare("\(at) verifyMethod", X.text(d, "verifyMethod"), r.verifyMethod, &c)
                X.compareList("\(at) classes", X.strings(d, "classes"), r.classes, &c)
                X.compareList("\(at) cssStyles", X.strings(d, "cssStyles"), r.styles, &c)
            }
            let els = X.array(db, "elements")
            if els.count != m.elements.count { c.bug("elements: Mermaid has \(els.count), merfolk \(m.elements.count)") }
            for k in 0..<min(els.count, m.elements.count) {
                guard case .object(let d) = els[k] else { continue }
                let e = m.elements[k]
                let at = "element \(k)"
                X.compare("\(at) name", X.text(d, "name"), e.name, &c)
                X.compare("\(at) type", X.text(d, "type"), e.type, &c)
                X.compare("\(at) docRef", X.text(d, "docRef"), e.docRef, &c)
                X.compareList("\(at) classes", X.strings(d, "classes"), e.classes, &c)
                X.compareList("\(at) cssStyles", X.strings(d, "cssStyles"), e.styles, &c)
            }
            let rels = X.array(db, "relations")
            if rels.count != m.relationships.count { c.bug("relations: Mermaid has \(rels.count), merfolk \(m.relationships.count)") }
            for k in 0..<min(rels.count, m.relationships.count) {
                guard case .object(let d) = rels[k] else { continue }
                let r = m.relationships[k]
                let at = "relation \(k)"
                X.compare("\(at) type", X.text(d, "type"), r.type, &c)
                X.compare("\(at) src", X.text(d, "src"), r.source, &c)
                X.compare("\(at) dst", X.text(d, "dst"), r.target, &c)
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

        private let topKeys: Set<String> = [
            "accDescr", "accTitle", "classDefs", "diagramType", "direction", "elements", "relations", "requirements", "title",
        ]
    }
}
