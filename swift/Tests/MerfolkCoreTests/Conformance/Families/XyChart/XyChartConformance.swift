@_spi(Preview) @testable import MerfolkCore

// The XY chart family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's XY chart database as tools/oracle/families.mjs records
// it (the axes, the plots with their `[x, value]` pairs, the orientation, the common texts).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/xychart/XyChartConformance.kt.

enum XyChartConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { XyChartFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .xyChart(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("xychart")
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.orientation { members["orientation"] = .string(orientation(v)) }
            members["xAxis"] = axis(m.xAxis)
            members["yAxis"] = axis(m.yAxis)
            members["plots"] = .array(
                m.plots.map { p in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(p.elementId)
                    o["kind"] = .string(p.kind == .bar ? "bar" : "line")
                    o["title"] = .string(p.title)
                    o["data"] = .array(p.data.map { d in .array([.string(d.x), d.value.map { Conformance.number($0) } ?? .null]) })
                    if let labels = p.pointLabels { o["pointLabels"] = .array(labels.map { .string($0) }) }
                    o["range"] = Fixtures.rangeJson(p.range)
                    return .object(o)
                }
            )
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            settings(m, &members)
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func orientation(_ o: XyChartOrientation) -> String { o == .horizontal ? "horizontal" : "vertical" }

        private func axis(_ a: XyChartAxis) -> JsonValue {
            var o: [String: JsonValue] = [:]
            o["kind"] = .string(a.kind == .band ? "band" : "linear")
            o["title"] = .string(a.title)
            if a.kind == .band {
                o["categories"] = .array(a.categories.map { .string($0) })
            } else {
                o["min"] = Conformance.number(a.min)
                o["max"] = Conformance.number(a.max)
            }
            return .object(o)
        }

        /// The settings the source sets, by Mermaid's name (`xAxis.labelRotation`), numbers as strings.
        private func settings(_ m: XyChartModel, _ members: inout [String: JsonValue]) {
            let s = m.settings
            var o: [String: JsonValue] = [:]
            func num(_ name: String, _ v: Double?) {
                if let v { o[name] = Conformance.number(v) }
            }
            func flag(_ name: String, _ v: Bool?) {
                if let v { o[name] = .bool(v) }
            }
            num("width", s.width)
            num("height", s.height)
            num("titleFontSize", s.titleFontSize)
            num("titlePadding", s.titlePadding)
            flag("showTitle", s.showTitle)
            flag("showLegend", s.showLegend)
            num("legendFontSize", s.legendFontSize)
            num("legendPadding", s.legendPadding)
            flag("showDataLabel", s.showDataLabel)
            flag("showDataLabelOutsideBar", s.showDataLabelOutsideBar)
            if let v = s.chartOrientation { o["chartOrientation"] = .string(orientation(v)) }
            num("plotReservedSpacePercent", s.plotReservedSpacePercent)
            for (prefix, a) in [("xAxis.", s.xAxis), ("yAxis.", s.yAxis)] {
                flag(prefix + "showLabel", a.showLabel)
                num(prefix + "labelFontSize", a.labelFontSize)
                num(prefix + "labelPadding", a.labelPadding)
                flag(prefix + "showTitle", a.showTitle)
                num(prefix + "titleFontSize", a.titleFontSize)
                num(prefix + "titlePadding", a.titlePadding)
                flag(prefix + "showTick", a.showTick)
                num(prefix + "tickLength", a.tickLength)
                num(prefix + "tickWidth", a.tickWidth)
                flag(prefix + "showAxisLine", a.showAxisLine)
                num(prefix + "axisLineWidth", a.axisLineWidth)
                num(prefix + "labelRotation", a.labelRotation)
            }
            if !o.isEmpty { members["settings"] = .object(o) }
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .xyChart(let m) = model else { return [] }
            return XyChartFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .xyChart(let m) = model else {
                c.bug("strict mode has no XY chart model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), X.nonEmpty(m.title), &c)
            X.compare("accTitle", X.optional(db, "accTitle"), X.nonEmpty(m.accTitle), &c)
            X.compare("accDescr", X.optional(db, "accDescr"), X.nonEmpty(m.accDescr), &c)
            X.compare("orientation", X.optional(db, "orientation"), orientation(m.drawnOrientation), &c)
            compareAxis("xAxis", db["xAxis"], m.xAxis, &c)
            compareAxis("yAxis", db["yAxis"], m.yAxis, &c)
            let plots = X.array(db, "plots")
            if plots.count != m.plots.count { c.bug("plots: Mermaid has \(plots.count), merfolk \(m.plots.count)") }
            for k in 0..<min(plots.count, m.plots.count) {
                guard case .object(let d) = plots[k] else { continue }
                let p = m.plots[k]
                let at = "plot \(k)"
                X.compare("\(at) type", X.optional(d, "type"), p.kind == .bar ? "bar" : "line", &c)
                X.compare("\(at) title", X.text(d, "title"), p.title, &c)
                let data = X.array(d, "data")
                if data.count != p.data.count { c.bug("\(at) data: Mermaid has \(data.count) points, merfolk \(p.data.count)") }
                for i in 0..<min(data.count, p.data.count) {
                    guard case .array(let pair) = data[i] else { continue }
                    var dx: String?
                    if pair.count > 0, case .string(let s) = pair[0] { dx = s }
                    var dv: String?
                    if pair.count > 1 {
                        switch pair[1] {
                        case .number(let t): dv = t
                        case .string(let s): dv = s
                        default: dv = nil
                        }
                    }
                    X.compare("\(at) point \(i) x", dx.map { unencode($0) }, p.data[i].x, &c)
                    X.compare("\(at) point \(i) value", dv, p.data[i].value.map { JsNumber.string($0) }, &c)
                }
                let labels: [String]? = d["pointLabels"] == nil ? nil : X.strings(d, "pointLabels")
                let ours = p.pointLabels
                if labels.map({ $0.map { Array($0.utf16) } }) != ours.map({ $0.map { Array($0.utf16) } }) {
                    if let labels, let ours {
                        X.compareList("\(at) pointLabels", labels, ours, &c)
                    } else {
                        c.bug("\(at) pointLabels: Mermaid \(labels.map { "\($0)" } ?? "null"), merfolk \(ours.map { "\($0)" } ?? "null")")
                    }
                }
            }
        }

        private func compareAxis(_ at: String, _ value: JsonValue?, _ a: XyChartAxis, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            guard case .object(let d) = value else {
                c.bug("\(at): Mermaid recorded none")
                return
            }
            X.compare("\(at) type", X.optional(d, "type"), a.kind == .band ? "band" : "linear", &c)
            X.compare("\(at) title", X.text(d, "title"), a.title, &c)
            if a.kind == .band {
                X.compareList("\(at) categories", X.strings(d, "categories"), a.categories, &c)
            } else {
                X.compare("\(at) min", X.numberText(d, "min"), JsNumber.string(a.min), &c)
                X.compare("\(at) max", X.numberText(d, "max"), JsNumber.string(a.max), &c)
            }
        }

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

        private let topKeys: Set<String> = ["accDescr", "accTitle", "diagramType", "orientation", "plots", "title", "xAxis", "yAxis"]
    }
}
