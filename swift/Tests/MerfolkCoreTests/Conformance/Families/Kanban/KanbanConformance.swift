import Foundation
@_spi(Preview) @testable import MerfolkCore

// The kanban board family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's kanban database as tools/oracle/families.mjs records
// it: getData()'s nodes (each column, then every card whose column has its id), getSections() and the
// `kanban:` settings. Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/kanban/KanbanConformance.kt.

enum KanbanConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { KanbanFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .kanban(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("kanban")
            members["columns"] = .array(
                m.columns.map { c in
                    var o = item(c.item)
                    o["cards"] = .array(c.cards.map { .object(item($0)) })
                    return .object(o)
                }
            )
            if let v = m.title { members["title"] = .string(v) }
            if m.sectionWidth != 200.0 { members["sectionWidth"] = (try? Json.decimal(m.sectionWidth)) ?? .null }
            if !m.ticketBaseUrl.isEmpty { members["ticketBaseUrl"] = .string(m.ticketBaseUrl) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func item(_ n: KanbanItem) -> [String: JsonValue] {
            var o: [String: JsonValue] = [:]
            o["id"] = .string(n.id)
            o["elementId"] = .string(n.elementId)
            o["label"] = .string(n.label)
            if Array(n.text.utf16) != Array(n.label.utf16) { o["text"] = .string(n.text) }
            if !n.spans.isEmpty { o["spans"] = .array(n.spans.map { SceneJson.span($0) }) }
            o["level"] = .number(String(n.level))
            if let v = n.ticket { o["ticket"] = .string(v) }
            if let v = n.priority { o["priority"] = .string(v) }
            if let v = n.assigned { o["assigned"] = .string(v) }
            if let v = n.icon { o["icon"] = .string(v) }
            if let v = n.cssClass { o["class"] = .string(v) }
            o["range"] = Fixtures.rangeJson(n.range)
            return o
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .kanban(let m) = model else { return [] }
            return KanbanFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .kanban(let m) = model else {
                c.bug("strict mode has no kanban model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            // getData(): each column, then every card whose column has the column's id (all of them when
            // two columns share an id), in the order they were added.
            var expected: [(KanbanItem, String?)] = []
            for column in m.columns {
                expected.append((column.item, nil))
                for other in m.columns where Array(other.item.id.utf16) == Array(column.item.id.utf16) {
                    for card in other.cards { expected.append((card, column.item.id)) }
                }
            }
            let nodes = X.array(db, "nodes")
            if nodes.count != expected.count { c.bug("nodes: Mermaid has \(nodes.count), merfolk \(expected.count)") }
            for k in 0..<min(nodes.count, expected.count) {
                guard case .object(let d) = nodes[k] else { continue }
                let (n, parent) = expected[k]
                let at = "node \(k)"
                for key in d.keys where !nodeKeys.contains(key) {
                    c.bug("\(at): Mermaid recorded '\(key)', which merfolk does not model")
                }
                X.compare("\(at) id", X.text(d, "id"), n.id, &c)
                label("\(at) label", X.text(d, "label"), n.label, &c)
                var isGroup: String?
                if case .bool(let b) = d["isGroup"] { isGroup = b ? "true" : "false" }
                X.compare("\(at) isGroup", isGroup, parent == nil ? "true" : "false", &c)
                X.compare("\(at) level", X.numberText(d, "level"), String(n.level), &c)
                X.compare("\(at) parentId", X.optional(d, "parentId"), parent, &c)
                X.compare("\(at) ticket", X.optional(d, "ticket"), n.ticket, &c)
                // getData() leaves out a column's priority, assignee and icon.
                if parent != nil {
                    X.compare("\(at) priority", priority(d), n.priority, &c)
                    X.compare("\(at) assigned", X.optional(d, "assigned"), n.assigned, &c)
                    X.compare("\(at) icon", X.optional(d, "icon"), n.icon, &c)
                }
            }
            let sections = X.array(db, "sections")
            if sections.count != m.columns.count { c.bug("sections: Mermaid has \(sections.count), merfolk \(m.columns.count)") }
            for k in 0..<min(sections.count, m.columns.count) {
                guard case .object(let d) = sections[k] else { continue }
                let n = m.columns[k].item
                let at = "section \(k)"
                X.compare("\(at) id", X.text(d, "id"), n.id, &c)
                label("\(at) label", X.text(d, "label"), n.label, &c)
                X.compare("\(at) level", X.numberText(d, "level"), String(n.level), &c)
                X.compare("\(at) icon", X.optional(d, "icon"), n.icon, &c)
                X.compare("\(at) cssClasses", X.optional(d, "cssClasses"), n.cssClass, &c)
            }
            if case .object(let config) = db["config"] {
                X.compare("config ticketBaseUrl", X.optional(config, "ticketBaseUrl") ?? "", m.ticketBaseUrl, &c)
                // merfolk draws a width from 80 to 2000, and takes none that is not a number.
                if case .number(let token) = config["sectionWidth"] {
                    let v = JsNumber.parse(token)
                    if v >= 80.0 && v <= 2000.0 { X.compare("config sectionWidth", token, JsNumber.string(m.sectionWidth), &c) }
                }
            }
        }

        /// A card's priority as the YAML gave it (text, a number, a boolean), as JavaScript's `String()` writes it; nil for none.
        private func priority(_ d: [String: JsonValue]) -> String? {
            switch d["priority"] {
            case nil: return nil
            case .bool(let b): return b ? "true" : "false"
            default: return Conformance.numberText(d, "priority")
            }
        }

        /// A label: Mermaid's sanitizeText writes `<br/>` as `<br>`.
        private func label(_ field: String, _ mermaid: String, _ ours: String, _ c: inout MermaidOracle.Comparison) {
            let normal = ours.replacingOccurrences(of: "<br/>", with: "<br>").replacingOccurrences(of: "<br />", with: "<br>")
            Conformance.compare(field, mermaid, Array(normal.utf16) == Array(mermaid.utf16) ? mermaid : ours, &c)
        }

        private let topKeys: Set<String> = ["config", "diagramType", "nodes", "sections"]
        private let nodeKeys: Set<String> = ["assigned", "icon", "id", "isGroup", "label", "level", "parentId", "priority", "ticket"]
    }
}
