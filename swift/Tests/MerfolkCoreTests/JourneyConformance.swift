@_spi(Preview) @testable import MerfolkCore

// The user journey family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's journey database as tools/oracle/families.mjs
// records it (sections, tasks with their section, score and people, actors, title, accessibility).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/JourneyConformance.kt.

enum JourneyConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { JourneyFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .journey(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("journey")
            if let v = m.title { members["title"] = .string(v) }
            members["sections"] = strings(m.sections)
            members["tasks"] = .array(
                m.tasks.map { t in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(t.elementId)
                    o["name"] = .string(t.name)
                    o["section"] = .string(t.section)
                    o["score"] = Conformance.number(t.score)
                    o["people"] = strings(t.people)
                    o["range"] = Fixtures.rangeJson(t.range)
                    return .object(o)
                }
            )
            members["actors"] = strings(m.actors)
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .journey(let m) = model else { return [] }
            return JourneyFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .journey(let m) = model else {
                c.bug("strict mode has no journey model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), X.nonEmpty(m.title), &c)
            X.compare("accTitle", X.optional(db, "accTitle"), X.nonEmpty(m.accTitle), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            X.compareList("sections", X.strings(db, "sections"), m.sections, &c)
            X.compareList("actors", X.strings(db, "actors"), m.actors, &c)
            let tasks = X.array(db, "tasks")
            if tasks.count != m.tasks.count { c.bug("tasks: Mermaid has \(tasks.count), merfolk \(m.tasks.count)") }
            for k in 0..<min(tasks.count, m.tasks.count) {
                guard case .object(let d) = tasks[k] else { continue }
                let t = m.tasks[k]
                let at = "task \(k)"
                X.compare("\(at) task", X.text(d, "task"), t.name, &c)
                X.compare("\(at) section", X.text(d, "section"), t.section, &c)
                X.compareList("\(at) people", X.strings(d, "people"), t.people, &c)
                X.compare("\(at) score", X.numberText(d, "score"), JsNumber.string(t.score), &c)
            }
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "actors", "diagramType", "sections", "tasks", "title"]

        private func strings(_ values: [String]) -> JsonValue { .array(values.map { .string($0) }) }
    }
}

/// What the journey and quadrant hooks share: reading the recorded database and comparing with it.
enum Conformance {
    /// A number as `model.json` writes it: a string of what JavaScript writes (`"5"`, `"1e+308"`,
    /// `"NaN"`), compared exactly. As a JSON number, a score with an exponent or more than three
    /// decimals would fail the runners' rule for geometry decimals.
    static func number(_ v: Double) -> JsonValue { .string(JsNumber.string(v)) }

    static func themeVariables(_ list: [ThemeVariable], _ members: inout [String: JsonValue]) {
        if list.isEmpty { return }
        members["themeVariables"] = .array(
            list.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
        )
    }

    /// `s`, or nil when it is nil or empty.
    static func nonEmpty(_ s: String?) -> String? {
        guard let s, !s.isEmpty else { return nil }
        return s
    }

    /// A recorded number as JavaScript wrote it (`"NaN"` is recorded as a string).
    static func numberText(_ obj: [String: JsonValue], _ key: String) -> String {
        switch obj[key] {
        case .number(let t): return t
        case .string(let s): return s
        default: return "null"
        }
    }

    /// Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does.
    private static func unencode(_ s: String) -> String {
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

    static func optional(_ obj: [String: JsonValue], _ key: String) -> String? {
        if case .string(let s) = obj[key] { return unencode(s) }
        return nil
    }

    static func text(_ obj: [String: JsonValue], _ key: String) -> String { optional(obj, key) ?? "" }

    static func array(_ obj: [String: JsonValue], _ key: String) -> [JsonValue] {
        if case .array(let a) = obj[key] { return a }
        return []
    }

    static func strings(_ obj: [String: JsonValue], _ key: String) -> [String] {
        array(obj, key).map { v in
            if case .string(let s) = v { return unencode(s) }
            return ""
        }
    }

    private static func hasHtml(_ s: String?) -> Bool {
        guard let s else { return false }
        return s.utf16.contains(ch("<")) || s.utf16.contains(ch(">")) || s.utf16.contains(ch("&"))
    }

    static func compare(_ field: String, _ mermaid: String?, _ ours: String?, _ c: inout MermaidOracle.Comparison) {
        if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
        let problem = "\(field): Mermaid \(show(mermaid)), merfolk \(show(ours))"
        if hasHtml(mermaid) || hasHtml(ours) { c.html(problem) } else { c.bug(problem) }
    }

    static func compareList(_ field: String, _ mermaid: [String], _ ours: [String], _ c: inout MermaidOracle.Comparison) {
        if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
        let problem = "\(field): Mermaid \(mermaid.map { show($0) }), merfolk \(ours.map { show($0) })"
        if mermaid.contains(where: { hasHtml($0) }) || ours.contains(where: { hasHtml($0) }) { c.html(problem) } else { c.bug(problem) }
    }

    private static func show(_ s: String?) -> String {
        guard let s else { return "null" }
        var out = Json.write(.string(s))
        if out.hasSuffix("\n") { out.removeLast() }
        return out
    }
}
