@_spi(Preview) @testable import MerfolkCore

// The user journey family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's journey database as tools/oracle/families.mjs
// records it (sections, tasks with their section, score and people, actors, title, accessibility).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/journey/JourneyConformance.kt.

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
            let s = m.settings
            if s != JourneySettings.standard {
                // The `journey:` settings, when the source sets any: every one, the title's colour when it has one.
                var settings: [String: JsonValue] = [
                    "diagramMarginX": Conformance.number(s.diagramMarginX), "diagramMarginY": Conformance.number(s.diagramMarginY),
                    "leftMargin": Conformance.number(s.leftMargin), "maxLabelWidth": Conformance.number(s.maxLabelWidth),
                    "width": Conformance.number(s.width), "height": Conformance.number(s.height),
                    "boxTextMargin": Conformance.number(s.boxTextMargin), "taskMargin": Conformance.number(s.taskMargin),
                    "taskFontSize": Conformance.number(s.taskFontSize), "textPlacement": .string(s.textPlacement),
                    "titleFontSize": Conformance.number(s.titleFontSize),
                ]
                if let c = s.titleColor { settings["titleColor"] = .string(c.hex()) }
                members["settings"] = .object(settings)
            }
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
