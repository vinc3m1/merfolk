@_spi(Preview) @testable import MerfolkCore

// The quadrant chart family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's quadrant database as tools/oracle/families.mjs records
// it (title, quadrant and axis labels, points with their class, coordinates and styles, classDefs).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/quadrant/QuadrantConformance.kt.

enum QuadrantConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { QuadrantFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .quadrant(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("quadrant")
            if let v = m.title { members["title"] = .string(v) }
            members["quadrants"] = .array(m.quadrants.map { .string($0) })
            members["xAxisLeft"] = .string(m.xAxisLeft)
            members["xAxisRight"] = .string(m.xAxisRight)
            members["yAxisBottom"] = .string(m.yAxisBottom)
            members["yAxisTop"] = .string(m.yAxisTop)
            members["points"] = .array(
                m.points.map { p in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(p.elementId)
                    o["label"] = .string(p.label)
                    if !p.className.isEmpty { o["className"] = .string(p.className) }
                    o["x"] = Conformance.number(p.x)
                    o["y"] = Conformance.number(p.y)
                    style(p.style, &o)
                    o["range"] = Fixtures.rangeJson(p.range)
                    return .object(o)
                }
            )
            if !m.classDefs.isEmpty {
                members["classDefs"] = .array(
                    m.classDefs.map { d in
                        var o: [String: JsonValue] = [:]
                        o["name"] = .string(d.name)
                        style(d.style, &o)
                        return .object(o)
                    }
                )
            }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func style(_ s: QuadrantStyle, _ o: inout [String: JsonValue]) {
            if let v = s.radius { o["radius"] = Conformance.number(v) }
            if let v = s.color { o["color"] = .string(v) }
            if let v = s.strokeColor { o["strokeColor"] = .string(v) }
            if let v = s.strokeWidth { o["strokeWidth"] = .string(v) }
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .quadrant(let m) = model else { return [] }
            return QuadrantFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .quadrant(let m) = model else {
                c.bug("strict mode has no quadrant model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), X.nonEmpty(m.title), &c)
            X.compare("accTitle", X.optional(db, "accTitle"), X.nonEmpty(m.accTitle), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            X.compareList("quadrants", X.strings(db, "quadrants"), m.quadrants, &c)
            X.compare("xAxisLeft", X.text(db, "xAxisLeft"), m.xAxisLeft, &c)
            X.compare("xAxisRight", X.text(db, "xAxisRight"), m.xAxisRight, &c)
            X.compare("yAxisBottom", X.text(db, "yAxisBottom"), m.yAxisBottom, &c)
            X.compare("yAxisTop", X.text(db, "yAxisTop"), m.yAxisTop, &c)
            let points = X.array(db, "points")
            if points.count != m.points.count { c.bug("points: Mermaid has \(points.count), merfolk \(m.points.count)") }
            for k in 0..<min(points.count, m.points.count) {
                guard case .object(let d) = points[k] else { continue }
                let p = m.points[k]
                let at = "point \(k)"
                X.compare("\(at) text", X.text(d, "text"), p.label, &c)
                X.compare("\(at) className", X.text(d, "className"), p.className, &c)
                X.compare("\(at) x", X.numberText(d, "x"), JsNumber.string(p.x), &c)
                X.compare("\(at) y", X.numberText(d, "y"), JsNumber.string(p.y), &c)
                compareStyle(at, d, p.style, &c)
            }
            let defs = X.array(db, "classDefs")
            if defs.count != m.classDefs.count { c.bug("classDefs: Mermaid has \(defs.count), merfolk \(m.classDefs.count)") }
            for k in 0..<min(defs.count, m.classDefs.count) {
                guard case .object(let d) = defs[k] else { continue }
                let def = m.classDefs[k]
                X.compare("classDef \(k) name", X.text(d, "name"), def.name, &c)
                compareStyle("classDef \(def.name)", d, def.style, &c)
            }
        }

        private func compareStyle(_ at: String, _ d: [String: JsonValue], _ s: QuadrantStyle, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            X.compare("\(at) radius", d["radius"] == nil ? nil : X.numberText(d, "radius"), s.radius.map { JsNumber.string($0) }, &c)
            X.compare("\(at) color", X.optional(d, "color"), s.color, &c)
            X.compare("\(at) strokeColor", X.optional(d, "strokeColor"), s.strokeColor, &c)
            X.compare("\(at) strokeWidth", X.optional(d, "strokeWidth"), s.strokeWidth, &c)
        }

        private let topKeys: Set<String> = [
            "accDescr", "accTitle", "classDefs", "diagramType", "points", "quadrants", "title", "xAxisLeft", "xAxisRight", "yAxisBottom",
            "yAxisTop",
        ]
    }
}
