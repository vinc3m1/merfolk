@_spi(Preview) @testable import MerfolkCore

// The class family's conformance hooks (see FamilyConformance.swift).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/class/ClassConformance.kt.
//
// `model.json` writes the model in Mermaid's field order. The `mermaidDb` comparison builds, from the
// model, the projection tools/oracle/families.mjs records from Mermaid's ClassDB (`projectClass`, then
// the class family's `compact`: null, false, empty lists and empty objects left out, the listed keys
// kept), and compares the two trees. A difference in a string where either side holds `<`, `>` or `&`
// is `html-label` (Mermaid's DOMPurify, not ported); any other is a real difference.

enum ClassConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { ClassFamily.self }

        private static let always: Set<String> = ["diagramType", "classes", "relations", "direction", "id", "label", "id1", "id2", "type1", "type2", "lineType"]

        private func strings(_ list: [String]) -> JsonValue { .array(list.map { .string($0) }) }

        private func memberJson(_ m: ClassMemberModel) -> JsonValue {
            var j: [String: JsonValue] = [:]
            j["text"] = .string(m.displayText)
            j["id"] = .string(m.id)
            if !m.visibility.isEmpty { j["visibility"] = .string(m.visibility) }
            if !m.classifier.isEmpty { j["classifier"] = .string(m.classifier) }
            if let p = m.parameters { j["parameters"] = .string(p) }
            if let r = m.returnType, !r.isEmpty { j["returnType"] = .string(r) }
            return .object(j)
        }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .classDiagram(let m) = model else { return .null }
            var o: [String: JsonValue] = [:]
            o["type"] = .string("class")
            o["direction"] = .string(m.dir.rawValue)
            o["classes"] = .array(
                m.classes.map { c in
                    var n: [String: JsonValue] = [:]
                    n["id"] = .string(c.id)
                    n["elementId"] = .string(c.elementId)
                    n["label"] = .string(c.label)
                    if !c.type.isEmpty { n["type"] = .string(c.type) }
                    n["range"] = Fixtures.rangeJson(c.range)
                    if !c.annotations.isEmpty { n["annotations"] = strings(c.annotations) }
                    if !c.members.isEmpty { n["members"] = .array(c.members.map { memberJson($0) }) }
                    if !c.methods.isEmpty { n["methods"] = .array(c.methods.map { memberJson($0) }) }
                    if c.cssClasses != "default" { n["cssClasses"] = .string(c.cssClasses) }
                    if !c.styles.isEmpty { n["styles"] = strings(c.styles) }
                    if let p = c.parent { n["parent"] = .string(p) }
                    if let l = c.link { n["link"] = .string(l) }
                    if let l = c.linkTarget { n["linkTarget"] = .string(l) }
                    if let cb = c.callback {
                        n["callback"] = .string(cb)
                        n["callbackArgs"] = strings(c.callbackArgs)
                    }
                    if let t = c.tooltip { n["tooltip"] = .string(t) }
                    return .object(n)
                })
            o["relations"] = .array(
                m.relations.map { r in
                    var e: [String: JsonValue] = [:]
                    e["elementId"] = .string(r.elementId)
                    e["id1"] = .string(r.id1)
                    e["id2"] = .string(r.id2)
                    e["type1"] = .string(r.type1.mermaidName)
                    e["type2"] = .string(r.type2.mermaidName)
                    e["line"] = .string(r.dotted ? "dotted" : "solid")
                    if r.title1 != "none" { e["cardinality1"] = .string(r.title1) }
                    if r.title2 != "none" { e["cardinality2"] = .string(r.title2) }
                    if let t = r.title { e["label"] = .string(t) }
                    e["range"] = Fixtures.rangeJson(r.range)
                    return .object(e)
                })
            if !m.notes.isEmpty {
                o["notes"] = .array(
                    m.notes.map { n in
                        var j: [String: JsonValue] = [:]
                        j["id"] = .string(n.id)
                        if let f = n.forClass { j["for"] = .string(f) }
                        j["text"] = .string(n.text)
                        if let p = n.parent { j["parent"] = .string(p) }
                        j["range"] = Fixtures.rangeJson(n.range)
                        return .object(j)
                    })
            }
            if !m.namespaces.isEmpty {
                o["namespaces"] = .array(
                    m.namespaces.map { ns in
                        var j: [String: JsonValue] = [:]
                        j["id"] = .string(ns.id)
                        j["label"] = .string(ns.label)
                        if let p = ns.parent { j["parent"] = .string(p) }
                        j["explicit"] = .bool(ns.explicit)
                        j["classes"] = strings(ns.classes)
                        if !ns.notes.isEmpty { j["notes"] = strings(ns.notes) }
                        if !ns.children.isEmpty { j["children"] = strings(ns.children) }
                        j["range"] = Fixtures.rangeJson(ns.range)
                        return .object(j)
                    })
            }
            if !m.interfaces.isEmpty {
                o["interfaces"] = .array(
                    m.interfaces.map { i in
                        .object(["id": .string(i.id), "label": .string(i.label), "classId": .string(i.classId), "range": Fixtures.rangeJson(i.range)])
                    })
            }
            if !m.classDefs.isEmpty {
                o["classDefs"] = .array(
                    m.classDefs.map { d in .object(["id": .string(d.id), "styles": strings(d.styles), "textStyles": strings(d.textStyles)]) })
            }
            if let t = m.accTitle { o["accTitle"] = .string(t) }
            if let d = m.accDescr { o["accDescr"] = .string(d) }
            if let t = m.title { o["title"] = .string(t) }
            let cfg = m.config
            if cfg.hideEmptyMembersBox || !cfg.hierarchicalNamespaces || cfg.nodeSpacing != nil || cfg.rankSpacing != nil {
                var j: [String: JsonValue] = [:]
                if cfg.hideEmptyMembersBox { j["hideEmptyMembersBox"] = .bool(true) }
                if !cfg.hierarchicalNamespaces { j["hierarchicalNamespaces"] = .bool(false) }
                if let v = cfg.nodeSpacing { j["nodeSpacing"] = (try? Json.decimal(v)) ?? .null }
                if let v = cfg.rankSpacing { j["rankSpacing"] = (try? Json.decimal(v)) ?? .null }
                o["config"] = .object(j)
            }
            return .object(o)
        }

        /// Scene element order: classes, notes, interfaces; then note links and relations; then namespaces.
        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .classDiagram(let m) = model else { return [] }
            var ids: [String] = []
            for c in m.classes { ids.append(c.elementId) }
            for n in m.notes { ids.append(n.elementId) }
            for i in m.interfaces { ids.append(i.elementId) }
            let classIds = Set(m.classes.map { $0.id })
            for n in m.notes {
                if let f = n.forClass, classIds.contains(f) { ids.append("link:" + n.id) }
            }
            for r in m.relations { ids.append(r.elementId) }
            for ns in m.namespaces where m.config.hierarchicalNamespaces || ns.explicit { ids.append(ns.elementId) }
            return ids
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .classDiagram(let m) = model else {
                c.bug("not a class diagram")
                return
            }
            diff("", .object(db), strip(projection(m)), &c)
        }

        /// What families.mjs's `projectClass` records for `m`, every key.
        func projection(_ m: ClassModel) -> JsonValue {
            func s(_ v: String?) -> JsonValue { v.map { .string($0) } ?? .null }
            func member(_ x: ClassMemberModel) -> JsonValue {
                .object([
                    "classifier": .string(x.classifier), "id": .string(x.id), "memberType": .string(x.isMethod ? "method" : "attribute"),
                    "parameters": s(x.parameters), "returnType": s(x.returnType), "text": .string(x.mermaidText), "visibility": .string(x.visibility),
                ])
            }
            let classes: [JsonValue] = m.classes.map { c in
                .object([
                    "annotations": strings(c.annotations), "cssClasses": strings(splitSpaces(c.cssClasses)), "haveCallback": .bool(c.haveCallback),
                    "id": .string(c.id), "label": .string(c.label), "link": s(c.link), "linkTarget": s(c.linkTarget),
                    "members": .array(c.members.map { member($0) }), "methods": .array(c.methods.map { member($0) }), "parent": s(c.parent),
                    "styles": strings(c.styles), "text": .string(c.text), "tooltip": s(c.tooltip), "type": .string(c.type),
                ])
            }
            let relations: [JsonValue] = m.relations.map { r in
                .object([
                    "id1": .string(r.id1), "id2": .string(r.id2), "lineType": .string(r.dotted ? "DOTTED_LINE" : "LINE"),
                    "relationTitle1": .string(r.title1), "relationTitle2": .string(r.title2), "style": .array([]), "title": s(r.title),
                    "type1": .string(r.type1.mermaidName), "type2": .string(r.type2.mermaidName),
                ])
            }
            let notes: [JsonValue] = m.notes.map { n in
                .object(["class": s(n.forClass), "id": .string(n.id), "parent": s(n.parent), "text": .string(n.text)])
            }
            let namespaces: [JsonValue] = m.namespaces.map { ns in
                .object([
                    "children": strings(ns.children), "classes": strings(ns.classes), "explicit": .bool(ns.explicit), "id": .string(ns.id),
                    "label": .string(ns.label), "notes": strings(ns.notes), "parent": s(ns.parent),
                ])
            }
            let defs: [JsonValue] = m.classDefs.map { d in .object(["id": .string(d.id), "styles": strings(d.styles), "textStyles": strings(d.textStyles)]) }
            let interfaces: [JsonValue] = m.interfaces.map { i in .object(["classId": .string(i.classId), "id": .string(i.id), "label": .string(i.label)]) }
            return .object([
                "accDescr": s(m.accDescr.flatMap { $0.isEmpty ? nil : $0 }), "accTitle": s(m.accTitle.flatMap { $0.isEmpty ? nil : $0 }), "title": .null,
                "classDefs": .array(defs), "classes": .array(classes), "diagramType": .string("classDiagram"), "direction": .string(m.dir.rawValue),
                "interfaces": .array(interfaces), "namespaces": .array(namespaces), "notes": .array(notes), "relations": .array(relations),
            ])
        }

        /// JavaScript's `s.trim().split(/\s+/).filter(x => x.length > 0)` for ASCII white space.
        private func splitSpaces(_ s: String) -> [String] {
            var out: [String] = []
            var cur: [UInt16] = []
            for u in s.utf16 {
                if u == 0x20 || u == 0x09 || u == 0x0A || u == 0x0D {
                    if !cur.isEmpty { out.append(String(decoding: cur, as: UTF16.self)) }
                    cur = []
                } else {
                    cur.append(u)
                }
            }
            if !cur.isEmpty { out.append(String(decoding: cur, as: UTF16.self)) }
            return out
        }

        /// families.mjs's `strip`: null, false, empty lists and empty objects left out, except `always` keys.
        private func strip(_ v: JsonValue) -> JsonValue {
            switch v {
            case .array(let items): return .array(items.map { strip($0) })
            case .object(let members):
                var out: [String: JsonValue] = [:]
                for (k, x) in members {
                    let sv = strip(x)
                    var empty = false
                    switch sv {
                    case .null: empty = true
                    case .bool(let b): empty = !b
                    case .array(let a): empty = a.isEmpty
                    case .object(let o): empty = o.isEmpty
                    default: empty = false
                    }
                    if Hooks.always.contains(k) || !empty { out[k] = sv }
                }
                return .object(out)
            default: return v
            }
        }

        private func hasHtml(_ s: String) -> Bool { s.contains("<") || s.contains(">") || s.contains("&") }

        private func htmlIn(_ v: JsonValue) -> Bool {
            switch v {
            case .string(let s): return hasHtml(s)
            case .array(let a): return a.contains { htmlIn($0) }
            case .object(let o): return o.values.contains { htmlIn($0) }
            default: return false
            }
        }

        private func written(_ v: JsonValue) -> String {
            var s = Json.write(v)
            while s.hasSuffix("\n") { s.removeLast() }
            return s
        }

        /// Adds each difference between Mermaid's `a` and merfolk's `b` at `path` to `c`.
        private func diff(_ path: String, _ a: JsonValue, _ b: JsonValue, _ c: inout MermaidOracle.Comparison, plain: Bool = false) {
            // A class whose Mermaid side has `&lt;` or `&gt;` went through DOMPurify somewhere (a member
            // line `A : <<x>>` loses its annotation to it): every difference in it counts as HTML.
            let inHtml = !plain && path.hasPrefix("classes[") && path.hasSuffix("]") && !path.contains(".") && htmlIn(a)
            if inHtml {
                var probe = MermaidOracle.Comparison()
                diff(path, a, b, &probe, plain: true)
                for p in probe.problems { c.html(p) }
                return
            }
            if case .object(let x) = a, case .object(let y) = b {
                for k in Set(x.keys).union(y.keys).sorted() {
                    let p = path.isEmpty ? k : "\(path).\(k)"
                    switch (x[k], y[k]) {
                    case (nil, let yv?):
                        let only = "\(p): only merfolk has \(written(yv))"
                        if htmlIn(yv) { c.html(only) } else { c.bug(only) }
                    case (let xv?, nil):
                        if htmlIn(xv) { c.html("\(p): only Mermaid has it") } else { c.bug("\(p): only Mermaid has \(written(xv))") }
                    case (let xv?, let yv?): diff(p, xv, yv, &c)
                    default: break
                    }
                }
                return
            }
            if case .array(let x) = a, case .array(let y) = b {
                if x.count != y.count {
                    c.bug("\(path): Mermaid has \(x.count), merfolk \(y.count)")
                    return
                }
                for i in 0..<x.count { diff("\(path)[\(i)]", x[i], y[i], &c) }
                return
            }
            if a == b { return }
            let problem = "\(path): Mermaid \(written(a)), merfolk \(written(b))"
            var html = false
            if case .string(let s) = a, hasHtml(s) { html = true }
            if case .string(let s) = b, hasHtml(s) { html = true }
            if html { c.html(problem) } else { c.bug(problem) }
        }
    }
}
