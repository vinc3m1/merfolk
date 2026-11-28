@_spi(Preview) @testable import MerfolkCore

// The Gantt family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's ganttDb as tools/oracle/families.mjs records it
// (the settings, sections, links, and the tasks as getTasks() schedules them, under the oracle's
// clock). Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/gantt/GanttConformance.kt.

enum GanttConformance {
    static let hooks = Hooks()

    /// The clock the oracle records Mermaid under (families.mjs, `GANTT_NOW`): 2024-05-16T12:34:56.789
    /// in UTC. `model.json` and the `mermaidDb` comparison schedule with it.
    static let now = 1715862896789.0

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { GanttFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .gantt(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("gantt")
            members["dateFormat"] = .string(m.dateFormat)
            if !m.axisFormat.isEmpty { members["axisFormat"] = .string(m.axisFormat) }
            if let t = m.tickInterval { members["tickInterval"] = .string(t) }
            if !m.todayMarker.isEmpty { members["todayMarker"] = .string(m.todayMarker) }
            if !m.includes.isEmpty { members["includes"] = strings(m.includes) }
            if !m.excludes.isEmpty { members["excludes"] = strings(m.excludes) }
            if m.inclusiveEndDates { members["inclusiveEndDates"] = .bool(true) }
            if m.weekday != "sunday" { members["weekday"] = .string(m.weekday) }
            if m.weekend != "saturday" { members["weekend"] = .string(m.weekend) }
            if !m.sections.isEmpty { members["sections"] = strings(m.sections) }
            let schedule = GanttSchedule.schedule(m, GanttConformance.now)
            var tasks: [JsonValue] = []
            for (k, t) in m.tasks.enumerated() {
                var o: [String: JsonValue] = [:]
                o["id"] = t.id.map { .string($0) } ?? .null
                o["elementId"] = .string(t.elementId)
                o["label"] = .string(t.label)
                o["section"] = .string(t.section)
                var tags: [String] = []
                if t.active { tags.append("active") }
                if t.done { tags.append("done") }
                if t.crit { tags.append("crit") }
                if t.milestone { tags.append("milestone") }
                if t.vert { tags.append("vert") }
                if !tags.isEmpty { o["tags"] = strings(tags) }
                o["order"] = Json.integer(t.order)
                o["start"] = t.start.map { .string($0) } ?? .null
                o["end"] = t.end.map { .string($0) } ?? .null
                if !t.classes.isEmpty { o["classes"] = strings(t.classes) }
                if let click = t.click {
                    var x: [String: JsonValue] = [:]
                    if let link = click.link { x["link"] = .string(link) }
                    if let callback = click.callback {
                        x["callback"] = .string(callback)
                        x["callbackArgs"] = strings(click.callbackArgs)
                    }
                    o["click"] = .object(x)
                }
                if k < schedule.tasks.count {
                    let s = schedule.tasks[k]
                    o["startTime"] = time(s.start)
                    o["endTime"] = time(s.end)
                    if !s.renderEnd.isNaN { o["renderEndTime"] = time(s.renderEnd) }
                }
                o["range"] = Fixtures.rangeJson(t.range)
                tasks.append(.object(o))
            }
            members["tasks"] = .array(tasks)
            if let e = schedule.error { members["scheduleError"] = .string(e) }
            if let t = m.diagramTitle { members["diagramTitle"] = .string(t) }
            if let t = m.accTitle { members["accTitle"] = .string(t) }
            if let t = m.accDescr { members["accDescr"] = .string(t) }
            if let t = m.title { members["title"] = .string(t) }
            if !m.themeVariables.isEmpty {
                members["themeVariables"] = .array(m.themeVariables.map { v in
                    .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)])
                })
            }
            return .object(members)
        }

        /// A time as `model.json` writes it: whole milliseconds, `"Invalid Date"`, or null for unset.
        private func time(_ t: Double) -> JsonValue {
            if t == GanttSchedule.unset { return .null }
            if t.isNaN { return .string("Invalid Date") }
            return .number(JsNumber.string(t))
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .gantt(let m) = model else { return [] }
            return GanttFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .gantt(let m) = model else {
                c.bug("merfolk's model is not a Gantt chart")
                return
            }
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            compare("accTitle", optional(db, "accTitle"), m.accTitle?.isEmpty ?? true ? nil : m.accTitle, &c)
            compare("accDescr", optional(db, "accDescr"), m.accDescr?.isEmpty ?? true ? nil : m.accDescr, &c)
            compare("title", optional(db, "title"), m.diagramTitle?.isEmpty ?? true ? nil : m.diagramTitle, &c)
            compare("dateFormat", text(db, "dateFormat"), m.dateFormat, &c)
            compare("axisFormat", text(db, "axisFormat"), m.axisFormat, &c)
            compare("tickInterval", optional(db, "tickInterval"), m.tickInterval, &c)
            compare("todayMarker", text(db, "todayMarker"), m.todayMarker, &c)
            compare("weekday", text(db, "weekday"), m.weekday, &c)
            compareList("includes", strings(db, "includes"), m.includes, &c)
            compareList("excludes", strings(db, "excludes"), m.excludes, &c)
            compare("inclusiveEndDates", String(bool(db, "inclusiveEndDates")), String(m.inclusiveEndDates), &c)
            compareList("sections", strings(db, "sections"), m.sections, &c)
            let links = array(db, "links")
            if links.count != m.links.count { c.bug("links: Mermaid has \(links.count), merfolk \(m.links.count)") }
            for k in 0..<min(links.count, m.links.count) {
                guard case .object(let d) = links[k] else { continue }
                compare("link \(k) id", text(d, "id"), m.links[k].id, &c)
                compare("link \(k) url", text(d, "url"), m.links[k].url, &c)
            }

            let schedule = GanttSchedule.schedule(m, GanttConformance.now)
            let error = optional(db, "tasksError")
            if error != nil || schedule.error != nil {
                if let error {
                    if let ours = schedule.error {
                        if error.hasPrefix("Invalid date:") || error.hasPrefix("Failed to find") {
                            compare("tasksError", error, ours, &c)
                        } else if !schedule.typeError {
                            c.bug("getTasks: Mermaid fails with a TypeError (\(error)), merfolk with '\(ours)'")
                        }
                    } else {
                        c.bug("getTasks: Mermaid fails (\(error)), merfolk schedules the tasks")
                    }
                } else {
                    c.bug("getTasks: Mermaid schedules the tasks, merfolk fails: \(schedule.error ?? "")")
                }
                return
            }
            let tasks = array(db, "tasks")
            if tasks.count != m.tasks.count { c.bug("tasks: Mermaid has \(tasks.count), merfolk \(m.tasks.count)") }
            for k in 0..<min(tasks.count, m.tasks.count, schedule.tasks.count) {
                guard case .object(let d) = tasks[k] else { continue }
                let t = m.tasks[k]
                let s = schedule.tasks[k]
                let at = "task \(k) (\(t.elementId))"
                for key in d.keys.sorted() where !taskKeys.contains(key) {
                    c.bug("\(at): Mermaid recorded '\(key)', which merfolk does not model")
                }
                compare("\(at) id", optional(d, "id"), t.id, &c)
                compare("\(at) task", text(d, "task"), t.label, &c)
                compare("\(at) section", text(d, "section"), t.section, &c)
                compare("\(at) order", number(d, "order"), String(t.order), &c)
                for (tag, ours) in [("active", t.active), ("done", t.done), ("crit", t.crit), ("milestone", t.milestone), ("vert", t.vert)] {
                    compare("\(at) \(tag)", String(bool(d, tag)), String(ours), &c)
                }
                compareList("\(at) classes", strings(d, "classes"), t.classes, &c)
                compare("\(at) startTime", timeText(d, "startTime"), ours(s.start), &c)
                compare("\(at) endTime", timeText(d, "endTime"), ours(s.end), &c)
                compare("\(at) renderEndTime", timeText(d, "renderEndTime"), s.renderEnd.isNaN ? nil : ours(s.renderEnd), &c)
                compare("\(at) processed", String(bool(d, "processed")), String(s.processed), &c)
                compare("\(at) manualEndTime", String(bool(d, "manualEndTime")), String(s.manualEndTime), &c)
            }
        }

        private func ours(_ t: Double) -> String? {
            if t == GanttSchedule.unset { return nil }
            if t.isNaN { return "Invalid Date" }
            return JsNumber.string(t)
        }

        private func timeText(_ obj: [String: JsonValue], _ key: String) -> String? {
            switch obj[key] {
            case .number(let n): return n
            case .string(let s): return s
            default: return nil
            }
        }

        private let topKeys: Set<String> = [
            "accDescr", "accTitle", "axisFormat", "dateFormat", "diagramType", "excludes", "inclusiveEndDates", "includes", "links",
            "sections", "tasks", "tasksError", "tickInterval", "title", "todayMarker", "weekday",
        ]
        private let taskKeys: Set<String> = [
            "active", "classes", "crit", "done", "endTime", "id", "manualEndTime", "milestone", "order", "processed", "renderEndTime",
            "section", "startTime", "task", "vert",
        ]

        private func strings(_ values: [String]) -> JsonValue { .array(values.map { .string($0) }) }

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

        private func text(_ obj: [String: JsonValue], _ key: String) -> String { optional(obj, key) ?? "" }

        private func number(_ obj: [String: JsonValue], _ key: String) -> String? {
            if case .number(let n) = obj[key] { return n }
            return nil
        }

        private func bool(_ obj: [String: JsonValue], _ key: String) -> Bool {
            if case .bool(let b) = obj[key] { return b }
            return false
        }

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

        private func compareList(_ field: String, _ mermaid: [String], _ ours: [String], _ c: inout MermaidOracle.Comparison) {
            if mermaid.map({ Array($0.utf16) }) == ours.map({ Array($0.utf16) }) { return }
            let problem = "\(field): Mermaid \(mermaid.map { show($0) }), merfolk \(ours.map { show($0) })"
            if mermaid.contains(where: { hasHtml($0) }) || ours.contains(where: { hasHtml($0) }) { c.html(problem) } else { c.bug(problem) }
        }

        private func show(_ s: String?) -> String {
            guard let s else { return "null" }
            var out = Json.write(.string(s))
            if out.hasSuffix("\n") { out.removeLast() }
            return out
        }
    }
}
