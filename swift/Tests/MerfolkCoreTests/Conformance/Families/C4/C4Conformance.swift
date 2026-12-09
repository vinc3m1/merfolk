@_spi(Preview) @testable import MerfolkCore

// The C4 diagram family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's C4 database as tools/oracle/families.mjs records it
// (every element, boundary and relationship key by key, the title, accDescr, the C4 type and the row
// counts). Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/c4/C4Conformance.kt.

enum C4Conformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { C4Family.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .c4(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("c4")
            members["c4Type"] = .string(m.c4Type)
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            members["shapeInRow"] = Conformance.number(m.shapeInRow)
            members["boundaryInRow"] = Conformance.number(m.boundaryInRow)
            members["elements"] = .array(m.elements.map { record($0.elementId, $0.fields, Fixtures.rangeJson($0.range)) })
            members["boundaries"] = .array(m.boundaries.map { record($0.elementId, $0.fields, Fixtures.rangeJson($0.range)) })
            members["rels"] = .array(m.rels.map { record($0.elementId, $0.fields, Fixtures.rangeJson($0.range)) })
            let s = m.settings
            if s != C4Settings.standard {
                var settings: [String: JsonValue] = [
                    "diagramMarginX": Conformance.number(s.diagramMarginX), "diagramMarginY": Conformance.number(s.diagramMarginY),
                    "shapeMargin": Conformance.number(s.shapeMargin), "shapePadding": Conformance.number(s.shapePadding),
                    "width": Conformance.number(s.width), "height": Conformance.number(s.height),
                    "nextLinePaddingX": Conformance.number(s.nextLinePaddingX), "wrap": .bool(s.wrap),
                ]
                // The per-type colours set, by config key.
                var colors: [String: JsonValue] = [:]
                for type in C4Settings.elementTypes {
                    if let c = s.color(type, false) { colors[type + "_bg_color"] = .string(c.hex()) }
                    if let c = s.color(type, true) { colors[type + "_border_color"] = .string(c.hex()) }
                }
                if !colors.isEmpty { settings["colors"] = .object(colors) }
                members["settings"] = .object(settings)
            }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func record(_ id: String, _ fields: [C4Field], _ range: JsonValue) -> JsonValue {
            .object(["elementId": .string(id), "fields": fieldsJson(fields), "range": range])
        }

        /// `fields` as the projection writes the object: a value per key, `{text}` and `{key: value}` as objects; false left out.
        private func fieldsJson(_ fields: [C4Field]) -> JsonValue {
            var o: [String: JsonValue] = [:]
            for f in fields {
                let v = f.value
                let json: JsonValue
                switch v.form {
                case .string: json = .string(v.text)
                case .text: json = .object(["text": .string(v.text)])
                case .object: json = .object([v.key: .string(v.text)])
                case .textObject: json = .object(["text": .object([v.key: .string(v.text)])])
                case .number: json = v.number.isNaN || v.number.isInfinite ? .string(JsNumber.string(v.number)) : .number(JsNumber.string(v.number))
                case .boolean:
                    if v.text != "true" { continue }
                    json = .bool(true)
                }
                o[f.name] = json
            }
            return .object(o)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .c4(let m) = model else { return [] }
            return C4Family.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .c4(let m) = model else {
                c.bug("strict mode has no C4 model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("c4Type", X.optional(db, "c4Type"), m.c4Type, &c)
            X.compare("title", X.optional(db, "title"), X.nonEmpty(m.title), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            X.compare("c4ShapeInRow", X.numberText(db, "c4ShapeInRow"), JsNumber.string(m.shapeInRow), &c)
            X.compare("c4BoundaryInRow", X.numberText(db, "c4BoundaryInRow"), JsNumber.string(m.boundaryInRow), &c)
            compareRecords("shapes", X.array(db, "shapes"), m.elements.map { $0.fields }, &c)
            compareRecords("boundaries", X.array(db, "boundaries"), m.boundaries.map { $0.fields }, &c)
            compareRecords("rels", X.array(db, "rels"), m.rels.map { $0.fields }, &c)
        }

        private func compareRecords(_ what: String, _ recorded: [JsonValue], _ ours: [[C4Field]], _ c: inout MermaidOracle.Comparison) {
            if recorded.count != ours.count { c.bug("\(what): Mermaid has \(recorded.count), merfolk \(ours.count)") }
            for k in 0..<min(recorded.count, ours.count) {
                compareJson("\(what) \(k)", unencode(recorded[k]), fieldsJson(ours[k]), &c)
            }
        }

        /// A structural comparison: each difference by its path; two strings as `Conformance.compare` compares them.
        private func compareJson(_ at: String, _ mermaid: JsonValue?, _ ours: JsonValue?, _ c: inout MermaidOracle.Comparison) {
            if case .object(let a) = mermaid, case .object(let b) = ours {
                let keys = Set(a.keys).union(b.keys).sorted { Array($0.utf16).lexicographicallyPrecedes(Array($1.utf16)) }
                for key in keys { compareJson("\(at).\(key)", a[key], b[key], &c) }
                return
            }
            if mermaid == ours { return }
            if case .string(let a) = mermaid, case .string(let b) = ours {
                Conformance.compare(at, a, b, &c)
                return
            }
            c.bug("\(at): Mermaid \(show(mermaid)), merfolk \(show(ours))")
        }

        private func show(_ v: JsonValue?) -> String {
            guard let v else { return "nothing" }
            var out = Json.write(v)
            if out.hasSuffix("\n") { out.removeLast() }
            return out.replacingOccurrences(of: "\n", with: " ")
        }

        /// Mermaid's entity placeholders turned back into `#name;` in every string and key.
        private func unencode(_ v: JsonValue) -> JsonValue {
            switch v {
            case .string(let s): return .string(unencode(s))
            case .array(let a): return .array(a.map { unencode($0) })
            case .object(let o):
                var out: [String: JsonValue] = [:]
                for (k, value) in o { out[unencode(k)] = unencode(value) }
                return .object(out)
            default: return v
            }
        }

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

        private let topKeys: Set<String> = ["accDescr", "boundaries", "c4BoundaryInRow", "c4ShapeInRow", "c4Type", "diagramType", "rels", "shapes", "title"]
    }
}
