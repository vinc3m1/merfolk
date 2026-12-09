@_spi(Preview) @testable import MerfolkCore

// The Ishikawa family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's IshikawaDB as tools/oracle/families.mjs records it
// (each node's text and parent in preorder, and the title the DB sets to the effect's text). Port
// changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/ishikawa/IshikawaConformance.kt.

enum IshikawaConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { IshikawaFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .ishikawa(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("ishikawa")
            members["nodes"] = .array(
                m.nodes.map { n in
                    var o: [String: JsonValue] = [:]
                    o["index"] = .number(String(n.index))
                    o["elementId"] = .string(n.elementId)
                    o["label"] = .string(n.label)
                    o["level"] = .number(String(n.level))
                    o["parent"] = n.parent.map { .number(String($0)) } ?? .null
                    o["range"] = Fixtures.rangeJson(n.range)
                    return .object(o)
                }
            )
            if let v = m.title { members["title"] = .string(v) }
            if m.diagramPadding != 20.0 { members["diagramPadding"] = (try? Json.decimal(m.diagramPadding)) ?? .null }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .ishikawa(let m) = model else { return [] }
            return IshikawaFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .ishikawa(let m) = model else {
                c.bug("strict mode has no Ishikawa model")
                return
            }
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            let nodes = array(db, "nodes")
            if nodes.count != m.nodes.count { c.bug("nodes: Mermaid has \(nodes.count), merfolk \(m.nodes.count)") }
            for k in 0..<min(nodes.count, m.nodes.count) {
                guard case .object(let d) = nodes[k] else { continue }
                let n = m.nodes[k]
                let at = "node \(n.index)"
                for key in d.keys.sorted() where !nodeKeys.contains(key) {
                    c.bug("\(at): Mermaid recorded '\(key)', which merfolk does not model")
                }
                compare("\(at) text", text(d, "text"), n.label, &c)
                compare("\(at) parent", number(d, "parent"), n.parent.map { String($0) }, &c)
            }
            // IshikawaDB sets the diagram title to the effect's text (sanitized once more).
            compare("title", optional(db, "title"), m.effect?.label, &c)
        }

        private let topKeys: Set<String> = ["diagramType", "nodes", "title"]
        private let nodeKeys: Set<String> = ["parent", "text"]

        /// Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does.
        private func unencode(_ s: String) -> String { utf16String(ClassEntityText.decodeLoose(Array(s.utf16))) }

        private func optional(_ obj: [String: JsonValue], _ key: String) -> String? {
            if case .string(let s) = obj[key] { return unencode(s) }
            return nil
        }

        private func text(_ obj: [String: JsonValue], _ key: String) -> String { optional(obj, key) ?? "" }

        private func number(_ obj: [String: JsonValue], _ key: String) -> String? {
            if case .number(let s) = obj[key] { return s }
            return nil
        }

        private func array(_ obj: [String: JsonValue], _ key: String) -> [JsonValue] {
            if case .array(let a) = obj[key] { return a }
            return []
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
