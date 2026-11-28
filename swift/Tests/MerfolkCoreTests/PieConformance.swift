@_spi(Preview) @testable import MerfolkCore

// The pie chart family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's PieDB as tools/oracle/families.mjs records it
// (sections with their labels and values, showData, the title and the accessibility texts). Port
// changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/pie/PieConformance.kt.

enum PieConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { PieFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .pie(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("pie")
            members["showData"] = .bool(m.showData)
            members["sections"] = .array(
                m.sections.map { s in
                    .object([
                        "label": .string(s.label),
                        "value": .string(JsNumber.string(s.value)),
                        "elementId": .string(s.elementId),
                        "range": Fixtures.rangeJson(s.range),
                    ])
                }
            )
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            if m.textPosition != PieModel.defaultTextPosition { members["textPosition"] = .string(JsNumber.string(m.textPosition)) }
            if m.donutHole != 0.0 { members["donutHole"] = .string(JsNumber.string(m.donutHole)) }
            if m.legendPosition != .right { members["legendPosition"] = .string(m.legendPosition.configName) }
            if !m.highlightSlice.isEmpty { members["highlightSlice"] = .string(m.highlightSlice) }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .pie(let m) = model else { return [] }
            return PieFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .pie(let m) = model else {
                c.bug("strict mode has no pie model")
                return
            }
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            compare("title", optional(db, "title"), m.title, &c)
            compare("accTitle", optional(db, "accTitle"), m.accTitle, &c)
            compare("accDescr", optional(db, "accDescr"), m.accDescr, &c)
            var showData = false
            if case .bool(let b) = db["showData"] { showData = b }
            if showData != m.showData { c.bug("showData: Mermaid \(showData), merfolk \(m.showData)") }
            var sections: [JsonValue] = []
            if case .array(let a) = db["sections"] { sections = a }
            if sections.count != m.sections.count { c.bug("sections: Mermaid has \(sections.count), merfolk \(m.sections.count)") }
            for k in 0..<min(sections.count, m.sections.count) {
                guard case .object(let d) = sections[k] else { continue }
                let s = m.sections[k]
                compare("section \(k) label", optional(d, "label") ?? "", s.label, &c)
                compare("section \(k) value", optional(d, "value") ?? "", JsNumber.string(s.value), &c)
            }
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "diagramType", "sections", "showData", "title"]

        /// Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does.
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

        private func hasHtml(_ s: String?) -> Bool {
            guard let s else { return false }
            return s.utf16.contains(ch("<")) || s.utf16.contains(ch(">")) || s.utf16.contains(ch("&"))
        }

        private func compare(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout MermaidOracle.Comparison) {
            if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
            let problem = "\(field): Mermaid \(show(mermaid)), merfolk \(show(ours))"
            if hasHtml(mermaid) || hasHtml(ours) { c.html(problem) } else { c.bug(problem) }
        }

        private func show(_ s: String?) -> String {
            guard let s else { return "null" }
            var out = Json.write(.string(s))
            if out.hasSuffix("\n") { out.removeLast() }
            return out
        }
    }
}
