@_spi(Preview) @testable import MerfolkCore

// The timeline family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's timeline DB as tools/oracle/families.mjs records it
// (the direction, sections, tasks with their section and events, title and accessibility fields).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/timeline/TimelineConformance.kt.

enum TimelineConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { TimelineFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .timeline(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("timeline")
            members["direction"] = .string(m.direction.rawValue)
            members["sections"] = .array(
                m.sections.map { s in .object(["name": .string(s.name), "elementId": .string(s.elementId), "range": Fixtures.rangeJson(s.range)]) }
            )
            members["periods"] = .array(
                m.periods.map { p in
                    var o: [String: JsonValue] = [:]
                    o["text"] = .string(p.text)
                    o["elementId"] = .string(p.elementId)
                    o["section"] = p.section.map { .number(String($0)) } ?? .null
                    o["events"] = .array(
                        p.events.map { e in .object(["text": .string(e.text), "elementId": .string(e.elementId), "range": Fixtures.rangeJson(e.range)]) }
                    )
                    o["range"] = Fixtures.rangeJson(p.range)
                    return .object(o)
                }
            )
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            if m.disableMulticolor { members["disableMulticolor"] = .bool(true) }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .timeline(let m) = model else { return [] }
            return TimelineFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .timeline(let m) = model else {
                c.bug("strict mode has no timeline model")
                return
            }
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            compare("direction", text(db, "direction"), m.direction == .tb ? "TD" : "LR", &c)
            compare("title", optional(db, "title"), nonEmpty(m.title), &c)
            compare("accTitle", optional(db, "accTitle"), nonEmpty(m.accTitle), &c)
            compare("accDescr", optional(db, "accDescr"), nonEmpty(m.accDescr), &c)
            let sections = strings(db, "sections")
            let ours = m.sections.map { $0.name }
            if sections.map({ Array($0.utf16) }) != ours.map({ Array($0.utf16) }) {
                let problem = "sections: Mermaid \(sections.map { show($0) }), merfolk \(ours.map { show($0) })"
                if sections.contains(where: { hasHtml($0) }) { c.html(problem) } else { c.bug(problem) }
            }
            let tasks = array(db, "tasks")
            if tasks.count != m.periods.count { c.bug("tasks: Mermaid has \(tasks.count), merfolk \(m.periods.count)") }
            for k in 0..<min(tasks.count, m.periods.count) {
                guard case .object(let d) = tasks[k] else { continue }
                let p = m.periods[k]
                let at = "task \(k)"
                for key in d.keys.sorted() where !taskKeys.contains(key) {
                    c.bug("\(at): Mermaid recorded '\(key)', which merfolk does not model")
                }
                compare("\(at) task", text(d, "task"), p.text, &c)
                compare("\(at) section", text(d, "section"), p.sectionName, &c)
                let events = strings(d, "events")
                let oursEvents = p.events.map { $0.text }
                if events.map({ Array($0.utf16) }) != oursEvents.map({ Array($0.utf16) }) {
                    c.bug("\(at) events: Mermaid \(events.map { show($0) }), merfolk \(oursEvents.map { show($0) })")
                }
            }
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "diagramType", "direction", "sections", "tasks", "title"]
        private let taskKeys: Set<String> = ["events", "section", "task"]

        private func nonEmpty(_ s: String?) -> String? {
            guard let s, !s.isEmpty else { return nil }
            return s
        }

        /// Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does.
        private func unencode(_ s: String) -> String { utf16String(ClassEntityText.decodeLoose(Array(s.utf16))) }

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
