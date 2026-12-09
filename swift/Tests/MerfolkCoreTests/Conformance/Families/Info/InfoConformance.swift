@_spi(Preview) @testable import MerfolkCore

// The info diagram family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with what tools/oracle/families.mjs records of Mermaid's info
// diagram: the database's version, the title and accessibility texts its Langium grammar read (which
// the database drops), and what its renderer drew. Port changes line by line to
// kotlin/merfolk-core/src/test/.../conformance/families/info/InfoConformance.kt.

enum InfoConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { InfoFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .info(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("info")
            members["version"] = .string(m.version)
            members["elementId"] = .string(m.elementId)
            members["range"] = Fixtures.rangeJson(m.range)
            if m.showInfo { members["showInfo"] = .bool(true) }
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .info(let m) = model else { return [] }
            return InfoFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .info(let m) = model else {
                c.bug("strict mode has no info model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("version", X.optional(db, "version"), m.version, &c)
            var parsed: [String: JsonValue] = [:]
            if case .object(let o) = db["parsed"] { parsed = o }
            for key in parsed.keys.sorted() where !parsedKeys.contains(key) {
                c.bug("Mermaid's grammar read '\(key)', which merfolk does not model")
            }
            X.compare("parsed title", X.optional(parsed, "title"), m.title, &c)
            X.compare("parsed accTitle", X.optional(parsed, "accTitle"), m.accTitle, &c)
            X.compare("parsed accDescr", X.optional(parsed, "accDescr"), m.accDescr, &c)
            if case .object(let drawn) = db["drawn"] {
                compareDrawn(drawn, m, &c)
            } else {
                c.bug("Mermaid recorded no drawing")
            }
        }

        /// What Mermaid's renderer drew, against the constants merfolk's scene draws with as authored.
        private func compareDrawn(_ d: [String: JsonValue], _ m: InfoModel, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            if let error = X.optional(d, "error") {
                c.bug("Mermaid's renderer failed (\(error))")
                return
            }
            X.compare("drawn text", X.text(d, "text"), InfoScene.text(m), &c)
            X.compare("drawn x", X.text(d, "x"), JsNumber.string(InfoScene.textX), &c)
            X.compare("drawn y", X.text(d, "y"), JsNumber.string(InfoScene.baseline), &c)
            X.compare("drawn font-size", X.text(d, "fontSize"), JsNumber.string(InfoScene.size), &c)
            X.compare("drawn anchor", X.text(d, "anchor"), "middle", &c)
            X.compare("drawn max-width", X.text(d, "maxWidth"), JsNumber.string(InfoScene.width) + "px", &c)
        }

        private let topKeys: Set<String> = ["diagramType", "drawn", "parsed", "version"]
        private let parsedKeys: Set<String> = ["accDescr", "accTitle", "title"]
    }
}
