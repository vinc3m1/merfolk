@_spi(Preview) @testable import MerfolkCore

// The radar chart family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's radar database as tools/oracle/families.mjs records it
// (axes, curves with their entries, options, the common texts).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/radar/RadarConformance.kt.

enum RadarConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { RadarFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .radar(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("radar")
            if let v = m.title { members["title"] = .string(v) }
            members["axes"] = .array(
                m.axes.map { a in
                    .object([
                        "elementId": .string(a.elementId), "name": .string(a.name), "label": .string(a.label), "range": Fixtures.rangeJson(a.range),
                    ])
                }
            )
            members["curves"] = .array(
                m.curves.map { c in
                    .object([
                        "elementId": .string(c.elementId), "name": .string(c.name), "label": .string(c.label),
                        "entries": .array(c.entries.map { Conformance.number($0) }), "range": Fixtures.rangeJson(c.range),
                    ])
                }
            )
            var options: [String: JsonValue] = [:]
            options["showLegend"] = .bool(m.showLegend)
            options["ticks"] = Conformance.number(m.ticks)
            if let v = m.max { options["max"] = Conformance.number(v) }
            options["min"] = Conformance.number(m.min)
            options["graticule"] = .string(m.graticule == .polygon ? "polygon" : "circle")
            members["options"] = .object(options)
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            let s = m.settings
            var settings: [String: JsonValue] = [:]
            let pairs: [(String, Double?)] = [
                ("width", s.width), ("height", s.height), ("marginTop", s.marginTop), ("marginRight", s.marginRight),
                ("marginBottom", s.marginBottom), ("marginLeft", s.marginLeft), ("axisScaleFactor", s.axisScaleFactor),
                ("axisLabelFactor", s.axisLabelFactor), ("curveTension", s.curveTension),
            ]
            for (name, v) in pairs {
                if let v { settings[name] = Conformance.number(v) }
            }
            if !settings.isEmpty { members["settings"] = .object(settings) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .radar(let m) = model else { return [] }
            return RadarFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .radar(let m) = model else {
                c.bug("strict mode has no radar model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), X.nonEmpty(m.title), &c)
            X.compare("accTitle", X.optional(db, "accTitle"), X.nonEmpty(m.accTitle), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            let axes = X.array(db, "axes")
            if axes.count != m.axes.count { c.bug("axes: Mermaid has \(axes.count), merfolk \(m.axes.count)") }
            for k in 0..<min(axes.count, m.axes.count) {
                guard case .object(let d) = axes[k] else { continue }
                X.compare("axis \(k) name", X.text(d, "name"), m.axes[k].name, &c)
                X.compare("axis \(k) label", X.text(d, "label"), m.axes[k].label, &c)
            }
            let curves = X.array(db, "curves")
            if curves.count != m.curves.count { c.bug("curves: Mermaid has \(curves.count), merfolk \(m.curves.count)") }
            for k in 0..<min(curves.count, m.curves.count) {
                guard case .object(let d) = curves[k] else { continue }
                let curve = m.curves[k]
                X.compare("curve \(k) name", X.text(d, "name"), curve.name, &c)
                X.compare("curve \(k) label", X.text(d, "label"), curve.label, &c)
                let entries: [String] = X.array(d, "entries").map { v in
                    switch v {
                    case .number(let t): return t
                    case .string(let s): return s
                    default: return "null"
                    }
                }
                let ours = curve.entries.map { JsNumber.string($0) }
                if entries != ours { c.bug("curve \(k) entries: Mermaid \(entries), merfolk \(ours)") }
            }
            guard case .object(let o) = db["options"] else {
                c.bug("options: Mermaid recorded none")
                return
            }
            var legend = false
            if case .bool(let b) = o["showLegend"] { legend = b }
            if legend != m.showLegend { c.bug("showLegend: Mermaid \(legend), merfolk \(m.showLegend)") }
            X.compare("ticks", X.numberText(o, "ticks"), JsNumber.string(m.ticks), &c)
            X.compare("max", o["max"] == nil ? nil : X.numberText(o, "max"), m.max.map { JsNumber.string($0) }, &c)
            X.compare("min", X.numberText(o, "min"), JsNumber.string(m.min), &c)
            X.compare("graticule", X.optional(o, "graticule"), m.graticule == .polygon ? "polygon" : "circle", &c)
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "axes", "curves", "diagramType", "options", "title"]
    }
}
