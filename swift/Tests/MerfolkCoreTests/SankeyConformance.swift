@_spi(Preview) @testable import MerfolkCore

// The Sankey family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its element
// ids, and the comparison with Mermaid's sankey database and drawing as tools/oracle/families.mjs records
// them (nodes, links with their values, the `sankey:` settings, and the node boxes, link paths, colours
// and label anchors Mermaid's renderer drew, number for number).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/sankey/SankeyConformance.kt.

enum SankeyConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { SankeyFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .sankey(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("sankey")
            members["nodes"] = .array(
                m.nodes.map { n in .object(["id": .string(n.id), "elementId": .string(n.elementId), "range": Fixtures.rangeJson(n.range)]) }
            )
            members["links"] = .array(
                m.links.map { l in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(l.elementId)
                    o["source"] = .string(m.nodes[l.source].id)
                    o["target"] = .string(m.nodes[l.target].id)
                    o["value"] = Conformance.number(l.value)
                    o["range"] = Fixtures.rangeJson(l.range)
                    return .object(o)
                }
            )
            let s = m.settings
            let d = SankeySettings.standard
            var settings: [String: JsonValue] = [:]
            if s.width != d.width { settings["width"] = Conformance.number(s.width) }
            if s.height != d.height { settings["height"] = Conformance.number(s.height) }
            if s.nodeWidth != d.nodeWidth { settings["nodeWidth"] = Conformance.number(s.nodeWidth) }
            if s.nodePadding != d.nodePadding { settings["nodePadding"] = Conformance.number(s.nodePadding) }
            if s.alignment != d.alignment { settings["nodeAlignment"] = .string(s.alignment.rawValue) }
            if s.showValues != d.showValues { settings["showValues"] = .bool(s.showValues) }
            if s.prefix != d.prefix { settings["prefix"] = .string(s.prefix) }
            if s.suffix != d.suffix { settings["suffix"] = .string(s.suffix) }
            if s.labelStyle != d.labelStyle { settings["labelStyle"] = .string(s.labelStyle.rawValue) }
            if s.linkColor != d.linkColor { settings["linkColor"] = .string(s.linkColor) }
            if !s.nodeColors.isEmpty {
                settings["nodeColors"] = .array(s.nodeColors.map { .object(["id": .string($0.id), "color": .string($0.color)]) })
            }
            if !settings.isEmpty { members["settings"] = .object(settings) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .sankey(let m) = model else { return [] }
            return SankeyFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .sankey(let m) = model else {
                c.bug("strict mode has no sankey model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compareList(
                "nodes",
                X.array(db, "nodes").map { v in
                    if case .object(let o) = v { return X.text(o, "id") }
                    return ""
                },
                m.nodes.map { $0.id }, &c
            )
            let links = X.array(db, "links")
            if links.count != m.links.count { c.bug("links: Mermaid has \(links.count), merfolk \(m.links.count)") }
            for k in 0..<min(links.count, m.links.count) {
                guard case .object(let d) = links[k] else { continue }
                let l = m.links[k]
                X.compare("link \(k) source", X.text(d, "source"), m.nodes[l.source].id, &c)
                X.compare("link \(k) target", X.text(d, "target"), m.nodes[l.target].id, &c)
                X.compare("link \(k) value", X.numberText(d, "value"), JsNumber.string(l.value), &c)
            }
            if case .object(let config) = db["config"] {
                compareConfig(config, m.settings, &c)
            } else {
                c.bug("Mermaid recorded no sankey config")
            }
            if case .object(let drawn) = db["drawn"] { compareDrawn(drawn, m, &c) }
        }

        private func compareConfig(_ d: [String: JsonValue], _ s: SankeySettings, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            X.compare("width", X.numberText(d, "width"), JsNumber.string(s.width), &c)
            X.compare("height", X.numberText(d, "height"), JsNumber.string(s.height), &c)
            X.compare("nodeWidth", X.numberText(d, "nodeWidth"), JsNumber.string(s.nodeWidth), &c)
            X.compare("nodePadding", X.numberText(d, "nodePadding"), JsNumber.string(s.nodePadding), &c)
            X.compare("nodeAlignment", X.optional(d, "nodeAlignment"), s.alignment.rawValue, &c)
            var shown = "?"
            if case .bool(let b) = d["showValues"] { shown = b ? "true" : "false" }
            X.compare("showValues", shown, s.showValues ? "true" : "false", &c)
            X.compare("prefix", X.text(d, "prefix"), s.prefix, &c)
            X.compare("suffix", X.text(d, "suffix"), s.suffix, &c)
            // The renderer asks `labelStyle === 'outlined'`: any other value draws as legacy.
            let style = X.optional(d, "labelStyle") == "outlined" ? "outlined" : "legacy"
            X.compare("labelStyle", style, s.labelStyle.rawValue, &c)
            X.compare("linkColor", X.optional(d, "linkColor"), s.linkColor, &c)
            var theirs: [String] = []
            if case .object(let colors) = d["nodeColors"] {
                for k in colors.keys.sorted(by: { Array($0.utf16).lexicographicallyPrecedes(Array($1.utf16)) }) {
                    var v = "?"
                    if case .string(let t) = colors[k] { v = t }
                    theirs.append(k + "=" + v)
                }
            }
            let ours = s.nodeColors.map { $0.id + "=" + $0.color }.sorted(by: { Array($0.utf16).lexicographicallyPrecedes(Array($1.utf16)) })
            X.compareList("nodeColors", theirs, ours, &c)
        }

        /// What Mermaid's renderer drew, against merfolk's layout of the same model as authored: d3-sankey's
        /// numbers in the renderer's coordinates (before the view box), written as JavaScript writes them.
        private func compareDrawn(_ d: [String: JsonValue], _ m: SankeyModel, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            guard let kept = SankeyScene.keptLinks(m, Control()) else { return }
            if let error = X.optional(d, "error") {
                // Mermaid's d3-sankey throws on a loop; merfolk leaves out the links that close one.
                if error != "circular link" || kept.allSatisfy({ $0 }) { c.bug("Mermaid's renderer failed (\(error)), merfolk lays the diagram out whole") }
                return
            }
            if !kept.allSatisfy({ $0 }) { c.bug("merfolk leaves out a link Mermaid draws") }
            // Where d3's arithmetic gives no number (a value that is not finite, every value 0), Mermaid
            // draws nothing there; merfolk lays such values out as 0, a documented difference.
            if Json.write(.object(d)).contains("NaN") { return }
            let s = m.settings
            let n = m.nodes.count
            let src = m.links.map { $0.source }
            let tgt = m.links.map { $0.target }
            let value = m.links.map { $0.value }
            let padding = s.nodePadding + (s.showValues ? 15.0 : 0.0)
            let l = SankeyLayout(n, src, tgt, value, s.alignment, s.nodeWidth, padding, 0.0, 0.0, s.width, s.height)
            l.run()
            let fills = nodeFills(m)
            // Mermaid looks a node's colour up in a plain object, so a node named after one of
            // Object.prototype's properties (`constructor`, `__proto__`, …) gets that property as its fill
            // and takes no palette slot; merfolk gives it the next slot (a documented difference).
            let colours = !m.nodes.contains { prototypeNames.contains($0.id) }
            let nodes = X.array(d, "nodes")
            if nodes.count != n { c.bug("drawn nodes: Mermaid \(nodes.count), merfolk \(n)") }
            for i in 0..<min(n, nodes.count) {
                guard case .object(let o) = nodes[i] else { continue }
                let at = "drawn node \(i)"
                X.compare("\(at) x", X.text(o, "x"), js(l.nx0[i]), &c)
                X.compare("\(at) y", X.text(o, "y"), js(l.ny0[i]), &c)
                X.compare("\(at) width", X.text(o, "width"), js(l.nx1[i] - l.nx0[i]), &c)
                X.compare("\(at) height", X.text(o, "height"), js(l.ny1[i] - l.ny0[i]), &c)
                if colours { X.compare("\(at) fill", X.text(o, "fill"), fills[i], &c) }
            }
            let links = X.array(d, "links")
            if links.count != m.links.count { c.bug("drawn links: Mermaid \(links.count), merfolk \(m.links.count)") }
            for k in 0..<min(links.count, m.links.count) {
                guard case .object(let o) = links[k] else { continue }
                let at = "drawn link \(k)"
                let sx = l.nx1[src[k]]
                let tx = l.nx0[tgt[k]]
                let mid = (sx + tx) / 2.0
                let path = "M" + js(sx) + "," + js(l.linkY0[k]) + "C" + js(mid) + "," + js(l.linkY0[k]) + "," + js(mid) + ","
                    + js(l.linkY1[k]) + "," + js(tx) + "," + js(l.linkY1[k])
                X.compare("\(at) d", X.text(o, "d"), path, &c)
                let w = l.linkWidth[k]
                X.compare("\(at) stroke-width", X.text(o, "strokeWidth"), js(w > 1.0 ? w : 1.0), &c)
                let stroke: String
                switch s.linkColor {
                case "gradient": stroke = "gradient:" + fills[src[k]] + ">" + fills[tgt[k]]
                case "source": stroke = fills[src[k]]
                case "target": stroke = fills[tgt[k]]
                default: stroke = s.linkColor
                }
                if colours { X.compare("\(at) stroke", X.text(o, "stroke"), stroke, &c) }
                if s.linkColor == "gradient" {
                    X.compare("\(at) x1", X.text(o, "x1"), js(sx), &c)
                    X.compare("\(at) x2", X.text(o, "x2"), js(tx), &c)
                }
            }
            // Labels: one layer, or the outline's then the text's.
            let labels = X.array(d, "labels")
            let layers: [String?] = s.labelStyle == .outlined ? ["sankey-label-bg", "sankey-label-fg"] : [nil]
            if labels.count != n * layers.count { c.bug("drawn labels: Mermaid \(labels.count), merfolk \(n * layers.count)") }
            var central = 0
            var most = 0.0
            for i in 0..<n where l.nodeValue[i] > most {
                most = l.nodeValue[i]
                central = l.layer[i]
            }
            for (q, cls) in layers.enumerated() {
                for i in 0..<n {
                    let index = q * n + i
                    guard index < labels.count, case .object(let o) = labels[index] else { continue }
                    let at = "drawn label \(i)"
                    let right = s.labelStyle == .outlined ? l.layer[i] >= central : l.nx0[i] < s.width / 2.0
                    X.compare("\(at) x", X.text(o, "x"), js(right ? l.nx1[i] + 6.0 : l.nx0[i] - 6.0), &c)
                    X.compare("\(at) y", X.text(o, "y"), js((l.ny1[i] + l.ny0[i]) / 2.0), &c)
                    X.compare("\(at) dy", X.text(o, "dy"), s.showValues ? "0em" : "0.35em", &c)
                    X.compare("\(at) anchor", X.text(o, "anchor"), right ? "start" : "end", &c)
                    X.compare("\(at) class", X.optional(o, "class"), cls, &c)
                    let text = s.showValues ? m.nodes[i].id + "\n" + s.prefix + SankeyScene.valueText(l.nodeValue[i]) + s.suffix : m.nodes[i].id
                    X.compare("\(at) text", X.text(o, "text"), text, &c)
                }
            }
        }

        private func js(_ v: Double) -> String { JsNumber.string(v) }

        /// Each node's fill as Mermaid writes it: its `nodeColors` value as written, else the next Tableau 10 colour.
        private func nodeFills(_ m: SankeyModel) -> [String] {
            var slot = 0
            return m.nodes.map { n in
                if let c = m.settings.colorOf(n.id) { return c }
                let f = tableau10[slot % 10]
                slot += 1
                return f
            }
        }

        private let tableau10 = ["#4e79a7", "#f28e2c", "#e15759", "#76b7b2", "#59a14f", "#edc949", "#af7aa1", "#ff9da7", "#9c755f", "#bab0ab"]

        private let prototypeNames: Set<String> = [
            "__proto__", "constructor", "hasOwnProperty", "isPrototypeOf", "propertyIsEnumerable", "toLocaleString", "toString", "valueOf",
            "__defineGetter__", "__defineSetter__", "__lookupGetter__", "__lookupSetter__",
        ]

        private let topKeys: Set<String> = ["accDescr", "accTitle", "config", "diagramType", "drawn", "links", "nodes"]
    }
}
