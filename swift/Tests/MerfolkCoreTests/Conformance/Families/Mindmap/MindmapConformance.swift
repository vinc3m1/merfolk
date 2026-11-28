@_spi(Preview) @testable import MerfolkCore

// The mindmap family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's MindmapDB as tools/oracle/families.mjs records it
// (each node's counter id, id, description, type, level, parent, section, icon and class). Port
// changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/mindmap/MindmapConformance.kt.

enum MindmapConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { MindmapFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .mindmap(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("mindmap")
            members["nodes"] = .array(
                m.nodes.map { n in
                    var o: [String: JsonValue] = [:]
                    o["index"] = .number(String(n.index))
                    o["id"] = .string(n.id)
                    o["elementId"] = .string(n.elementId)
                    o["label"] = .string(n.label)
                    if Array(n.text.utf16) != Array(n.label.utf16) { o["text"] = .string(n.text) }
                    if !n.spans.isEmpty { o["spans"] = .array(n.spans.map { SceneJson.span($0) }) }
                    o["shape"] = .string(String(n.shape.rawValue.lowercased().map { $0 == "_" ? "-" : $0 }))
                    o["level"] = .number(String(n.level))
                    o["parent"] = n.parent.map { .number(String($0)) } ?? .null
                    o["section"] = n.section.map { .number(String($0)) } ?? .null
                    if let icon = n.icon { o["icon"] = .string(icon) }
                    if let cls = n.cssClass { o["class"] = .string(cls) }
                    o["range"] = Fixtures.rangeJson(n.range)
                    return .object(o)
                }
            )
            if let v = m.title { members["title"] = .string(v) }
            if m.maxNodeWidth != 200.0 { members["maxNodeWidth"] = (try? Json.decimal(m.maxNodeWidth)) ?? .null }
            if m.colorByDepth { members["colorByDepth"] = .bool(true) }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .mindmap(let m) = model else { return [] }
            return MindmapFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .mindmap(let m) = model else {
                c.bug("strict mode has no mindmap model")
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
                compare("\(at) id", number(d, "id"), String(n.index), &c)
                compare("\(at) nodeId", text(d, "nodeId"), n.id, &c)
                compare("\(at) descr", text(d, "descr"), n.label, &c)
                compare("\(at) type", text(d, "type"), n.shape.rawValue, &c)
                compare("\(at) level", number(d, "level"), String(n.level), &c)
                compare("\(at) parent", number(d, "parent"), n.parent.map { String($0) }, &c)
                compare("\(at) section", number(d, "section"), n.section.map { String($0) }, &c)
                compare("\(at) icon", optional(d, "icon"), n.icon, &c)
                compare("\(at) class", optional(d, "class"), n.cssClass, &c)
            }
        }

        private let topKeys: Set<String> = ["diagramType", "nodes"]
        private let nodeKeys: Set<String> = ["class", "descr", "icon", "id", "level", "nodeId", "parent", "section", "type"]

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

extension ClassEntityText {
    /// The conformance runners' unencode: `ﬂ°°` and `ﬂ°` to `#`, `¶ß` to `;` (Kotlin's three replaces).
    static func decodeLoose(_ u: [UInt16]) -> [UInt16] {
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
        return out
    }
}
