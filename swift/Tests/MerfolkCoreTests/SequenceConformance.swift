@_spi(Preview) @testable import MerfolkCore

// The sequence family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's database (tools/oracle/families.mjs, projectSequence).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/SequenceConformance.kt.

struct SequenceConformance: FamilyConformance {
    static let hooks = SequenceConformance()

    private func dec(_ x: Double) -> JsonValue { (try? Json.decimal(x)) ?? .null }

    func modelJson(_ model: DiagramModel) -> JsonValue {
        guard case .sequence(let m) = model else { return .null }
        var out: [String: JsonValue] = [:]
        out["type"] = .string("sequence")
        var participants: [JsonValue] = []
        for p in m.participants {
            var o: [String: JsonValue] = [:]
            o["id"] = .string(p.id)
            o["elementId"] = .string(p.elementId)
            o["label"] = .string(p.label)
            o["type"] = .string(p.type)
            if p.wrap { o["wrap"] = .bool(true) }
            if let b = p.box { o["box"] = Json.integer(b) }
            if let c = p.createdAt { o["createdAt"] = Json.integer(c) }
            if let d = p.destroyedAt { o["destroyedAt"] = Json.integer(d) }
            if p.linkValues.count > 0 { o["links"] = jsArray(p.linkValues) }
            if p.properties.count > 0 { o["properties"] = jsArray(p.properties) }
            o["range"] = Fixtures.rangeJson(p.range)
            participants.append(.object(o))
        }
        out["participants"] = .array(participants)
        if !m.boxes.isEmpty {
            var boxes: [JsonValue] = []
            for b in m.boxes {
                var o: [String: JsonValue] = [:]
                if let n = b.name { o["name"] = .string(n) }
                o["fill"] = .string(b.fill)
                if b.wrap { o["wrap"] = .bool(true) }
                o["participants"] = .array(b.participants.map { .string($0) })
                o["range"] = Fixtures.rangeJson(b.range)
                boxes.append(.object(o))
            }
            out["boxes"] = .array(boxes)
        }
        out["events"] = .array(m.events.map { eventJson($0) })
        if let t = m.title { out["title"] = .string(t) }
        if let t = m.accTitle { out["accTitle"] = .string(t) }
        if let t = m.accDescr { out["accDescr"] = .string(t) }
        if let t = m.frontmatterTitle { out["frontmatterTitle"] = .string(t) }
        let changed = m.config.changed()
        if !changed.isEmpty {
            var c: [String: JsonValue] = [:]
            for (k, v) in changed {
                switch v {
                case .bool(let b): c[k] = .bool(b)
                case .number(let d): c[k] = dec(d)
                case .text(let s): c[k] = .string(s)
                }
            }
            out["config"] = .object(c)
        }
        return .object(out)
    }

    private func eventJson(_ e: SequenceEvent) -> JsonValue {
        var o: [String: JsonValue] = [:]
        o["index"] = Json.integer(e.index)
        o["kind"] = .string(e.kind.name)
        if let id = e.elementId { o["elementId"] = .string(id) }
        if let f = e.from { o["from"] = .string(f) }
        if let t = e.to { o["to"] = .string(t) }
        if let t = e.text { o["text"] = .string(t) }
        if e.wrap { o["wrap"] = .bool(true) }
        if e.activate { o["activate"] = .bool(true) }
        if let p = e.placement { o["placement"] = .string(placementName(p)) }
        if let c = e.centralConnection { o["centralConnection"] = .string(c.name) }
        if e.kind == .autonumber {
            if let s = e.autonumberStart { o["start"] = dec(s) }
            if let s = e.autonumberStep { o["step"] = dec(s) }
            o["visible"] = .bool(e.autonumberVisible)
        }
        if e.implicit { o["implicit"] = .bool(true) }
        o["range"] = Fixtures.rangeJson(e.range)
        return .object(o)
    }

    private func placementName(_ p: SequenceNotePlacement) -> String {
        switch p {
        case .leftOf: return "LEFTOF"
        case .rightOf: return "RIGHTOF"
        case .over: return "OVER"
        }
    }

    /// A JavaScript object as `[{key, value}, …]`, so its key order is kept in the sorted file.
    private func jsArray(_ o: JsObject) -> JsonValue {
        var items: [JsonValue] = []
        for i in 0..<o.keys.count where i < o.values.count {
            items.append(.object(["key": .string(utf16String(o.keys[i])), "value": jsValue(o.values[i])]))
        }
        return .array(items)
    }

    private func jsValue(_ v: JsValue) -> JsonValue {
        switch v {
        case .null: return .null
        case .bool(let b): return .bool(b)
        case .num(let d): return .string(jsNumber(d))
        case .str(let s): return .string(utf16String(s))
        case .arr(let items): return .array(items.map { jsValue($0) })
        case .obj(let o): return jsArray(o)
        }
    }

    /// A number as text for model.json (any value JSON.parse gives, written exactly).
    private func jsNumber(_ d: Double) -> String { d == d.rounded(.down) && abs(d) < 1e15 ? String(Int64(d)) : String(d) }

    func elementIds(_ model: DiagramModel) -> [String] {
        guard case .sequence(let m) = model else { return [] }
        var ids: [String] = []
        for p in m.participants { ids.append(p.elementId) }
        for e in m.events where e.kind == .note { ids.append("note:\(e.index)") }
        for e in m.events where e.kind.isMessage { ids.append("message:\(e.index)") }
        for e in m.events where SequenceKinds.isBlockStart(e.kind) { ids.append("block:\(e.index)") }
        for i in 0..<m.boxes.count { ids.append("box:\(i)") }
        return ids
    }

    // MARK: the Mermaid database

    private static let always: Set<String> = ["actors", "boxes", "messages", "id", "type", "name", "description", "fill", "actorKeys", "diagramType"]

    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
        guard case .sequence(let m) = model else {
            c.bug("strict mode has no sequence model")
            return
        }
        diff("", .object(db), projection(m), &c)
    }

    /// The model as `mermaid-db.json` would hold it (projectSequence, then the compact form).
    func projection(_ m: SequenceModel) -> JsonValue {
        var out: [(String, JsonValue?)] = []
        out.append(("accDescr", text(m.accDescr)))
        out.append(("accTitle", text(m.accTitle)))
        out.append(("title", text(m.title)))
        var actors: [JsonValue] = []
        for p in m.participants {
            var a: [(String, JsonValue?)] = []
            a.append(("box", p.box.map { .number(String($0)) }))
            a.append(("created", p.createdAt.map { .number(String($0)) }))
            a.append(("description", .string(p.label)))
            a.append(("destroyed", p.destroyedAt.map { .number(String($0)) }))
            a.append(("id", .string(p.id)))
            a.append(("links", jsObject(p.linkValues)))
            a.append(("name", .string(p.id)))
            a.append(("properties", jsObject(p.properties)))
            a.append(("type", .string(p.type)))
            a.append(("wrap", .bool(p.wrap)))
            actors.append(compact(a))
        }
        out.append(("actors", .array(actors)))
        var boxes: [JsonValue] = []
        for b in m.boxes {
            var o: [(String, JsonValue?)] = []
            o.append(("actorKeys", .array(b.participants.map { .string($0) })))
            o.append(("fill", .string(b.fill)))
            o.append(("name", b.name.map { .string($0) } ?? .null))
            o.append(("wrap", .bool(b.wrap)))
            boxes.append(compact(o))
        }
        out.append(("boxes", .array(boxes)))
        out.append(("diagramType", .string("sequence")))
        var messages: [JsonValue] = []
        for e in m.events where !e.implicit {
            var o: [(String, JsonValue?)] = []
            o.append(("activate", .bool(e.activate)))
            o.append(("centralConnection", e.centralConnection.map { .number(String(SequenceKinds.number($0))) }))
            o.append(("from", e.from.map { .string($0) }))
            o.append(("id", .string(String(e.index))))
            if e.kind == .autonumber {
                var n: [(String, JsonValue?)] = []
                n.append(("start", e.autonumberStart.map { .number(String($0)) }))
                n.append(("step", e.autonumberStep.map { .number(String($0)) }))
                n.append(("visible", .bool(e.autonumberVisible)))
                let obj = compact(n)
                if case .object(let members) = obj, !members.isEmpty {
                    o.append(("message", obj))
                } else {
                    o.append(("message", nil))
                }
            } else {
                o.append(("message", .string(e.text ?? "")))
            }
            o.append(("placement", e.placement.map { .string(placementName($0)) }))
            o.append(("to", e.to.map { .string($0) }))
            o.append(("type", .string(e.kind.name)))
            o.append(("wrap", .bool(e.wrap)))
            messages.append(compact(o))
        }
        out.append(("messages", .array(messages)))
        return compact(out)
    }

    private func text(_ s: String?) -> JsonValue? {
        guard let s, !s.isEmpty else { return nil }
        return .string(s)
    }

    private func jsObject(_ o: JsObject) -> JsonValue? {
        if o.count == 0 { return nil }
        var m: [String: JsonValue] = [:]
        for i in 0..<o.keys.count where i < o.values.count { m[utf16String(o.keys[i])] = jsPlain(o.values[i]) }
        return .object(m)
    }

    // As the projection's `plain` and then `strip` leave a JSON value.
    private func jsPlain(_ v: JsValue) -> JsonValue {
        switch v {
        case .null: return .null
        case .bool(let b): return .bool(b)
        case .num(let d): return .number(String(d))
        case .str(let s): return .string(utf16String(s))
        case .arr(let items): return .array(items.map { jsPlain($0) })
        case .obj(let o):
            var m: [String: JsonValue] = [:]
            for i in 0..<o.keys.count where i < o.values.count { m[utf16String(o.keys[i])] = jsPlain(o.values[i]) }
            return .object(m)
        }
    }

    /// The projection's `strip`: null, false, empty lists and objects left out, but not the always-kept keys.
    private func compact(_ m: [(String, JsonValue?)]) -> JsonValue {
        var out: [String: JsonValue] = [:]
        for (k, v) in m {
            var empty = false
            switch v {
            case nil, .null?, .bool(false)?: empty = true
            case .array(let items)?: empty = items.isEmpty
            case .object(let members)?: empty = members.isEmpty
            default: empty = false
            }
            if SequenceConformance.always.contains(k) || !empty { out[k] = v ?? .null }
        }
        return .object(out)
    }

    private func diff(_ path: String, _ actual: JsonValue, _ expected: JsonValue, _ c: inout MermaidOracle.Comparison) {
        switch (actual, expected) {
        case (.object(let a), .object(let e)):
            for k in Set(a.keys).union(e.keys).sorted() {
                switch (a[k], e[k]) {
                case (nil, let ev?): c.bug("\(path).\(k): merfolk has \(short(ev)), Mermaid has none")
                case (let av?, nil): c.bug("\(path).\(k): Mermaid has \(short(av)), merfolk has none")
                case (let av?, let ev?): diff("\(path).\(k)", av, ev, &c)
                default: break
                }
            }
        case (.array(let a), .array(let e)):
            if a.count != e.count {
                c.bug("\(path): Mermaid has \(a.count) items, merfolk \(e.count)")
                return
            }
            for i in 0..<a.count { diff("\(path)[\(i)]", a[i], e[i], &c) }
        case (.number(let a), .number(let e)):
            if Double(a) != Double(e) { c.bug("\(path): Mermaid \(a), merfolk \(e)") }
        case (.string(let a), .string(let e)):
            if a.utf16.elementsEqual(e.utf16) { return }
            if html(a) || html(e) {
                c.html("\(path): Mermaid '\(a)', merfolk '\(e)'")
            } else {
                c.bug("\(path): Mermaid '\(a)', merfolk '\(e)'")
            }
        default:
            if actual != expected { c.bug("\(path): Mermaid \(short(actual)), merfolk \(short(expected))") }
        }
    }

    private func html(_ s: String) -> Bool { s.contains("<") || s.contains(">") || s.contains("&") }

    private func short(_ v: JsonValue) -> String {
        let s: String
        switch v {
        case .string(let t): s = "'" + t + "'"
        case .number(let t): s = t
        case .bool(let b): s = String(b)
        case .null: s = "null"
        case .array(let items): s = "a list of \(items.count)"
        case .object: s = "an object"
        }
        return s.count > 80 ? String(s.prefix(80)) + "…" : s
    }
}
