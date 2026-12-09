@_spi(Preview) @testable import MerfolkCore

// The treemap family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's TreeMapDB as tools/oracle/families.mjs records it (the
// tree, the classDefs, the settings the renderer reads, the title and the accessibility texts), and
// with what Mermaid's renderer drew (`drawn`: d3's rectangles, their colour slots and value texts).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/treemap/TreemapConformance.kt.

enum TreemapConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { TreemapFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .treemap(let m) = model else { return .null }
            typealias X = Conformance
            var members: [String: JsonValue] = [:]
            members["type"] = .string("treemap")
            if let v = m.title { members["title"] = .string(v) }
            members["nodes"] = .array(
                m.nodes.map { n in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(n.elementId)
                    o["kind"] = .string(n.isLeaf ? "leaf" : "section")
                    o["name"] = .string(n.name)
                    if let v = n.value { o["value"] = X.number(v) }
                    if let v = n.classSelector { o["classSelector"] = .string(v) }
                    if !n.styles.isEmpty { o["styles"] = .array(n.styles.map { .string($0) }) }
                    if n.indent != 0 { o["indent"] = .number(String(n.indent)) }
                    if n.parent >= 0 { o["parent"] = .number(String(n.parent)) }
                    o["range"] = Fixtures.rangeJson(n.range)
                    return .object(o)
                }
            )
            if !m.classDefs.isEmpty {
                members["classDefs"] = .array(
                    m.classDefs.map { d in .object(["id": .string(d.id), "styles": .array(d.styles.map { .string($0) })]) }
                )
            }
            let s = m.settings
            let d = TreemapSettings.defaults
            var settings: [String: JsonValue] = [:]
            if s.padding != d.padding { settings["padding"] = X.number(s.padding) }
            if s.diagramPadding != d.diagramPadding { settings["diagramPadding"] = X.number(s.diagramPadding) }
            if s.showValues != d.showValues { settings["showValues"] = .bool(s.showValues) }
            if s.nodeWidth != d.nodeWidth { settings["nodeWidth"] = X.number(s.nodeWidth) }
            if s.nodeHeight != d.nodeHeight { settings["nodeHeight"] = X.number(s.nodeHeight) }
            if !s.valueFormat.utf16Equal(d.valueFormat) { settings["valueFormat"] = .string(s.valueFormat) }
            if !settings.isEmpty { members["settings"] = .object(settings) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            X.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .treemap(let m) = model else { return [] }
            return TreemapFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .treemap(let m) = model else {
                c.bug("strict mode has no treemap model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), m.title, &c)
            X.compare("accTitle", X.optional(db, "accTitle"), m.accTitle, &c)
            X.compare("accDescr", X.optional(db, "accDescr"), m.accDescr, &c)
            // The tree, in preorder: Mermaid's source order.
            var flat: [([String: JsonValue], Int)] = []
            func walk(_ list: [JsonValue], _ parent: Int) {
                for v in list {
                    guard case .object(let o) = v else { continue }
                    let k = flat.count
                    flat.append((o, parent))
                    walk(X.array(o, "children"), k)
                }
            }
            walk(X.array(db, "nodes"), -1)
            if flat.count != m.nodes.count { c.bug("nodes: Mermaid has \(flat.count), merfolk \(m.nodes.count)") }
            for k in 0..<min(flat.count, m.nodes.count) {
                let (o, parent) = flat[k]
                let n = m.nodes[k]
                let at = "node \(k)"
                X.compare("\(at) kind", X.optional(o, "kind"), n.isLeaf ? "leaf" : "section", &c)
                X.compare("\(at) name", X.text(o, "name"), n.name, &c)
                X.compare("\(at) value", X.optional(o, "value"), n.value.map { JsNumber.string($0) }, &c)
                X.compare("\(at) classSelector", X.optional(o, "classSelector"), n.classSelector, &c)
                X.compareList("\(at) cssCompiledStyles", X.strings(o, "cssCompiledStyles"), n.styles, &c)
                if parent != n.parent { c.bug("\(at) parent: Mermaid \(parent), merfolk \(n.parent)") }
            }
            let defs = X.array(db, "classDefs")
            if defs.count != m.classDefs.count { c.bug("classDefs: Mermaid has \(defs.count), merfolk \(m.classDefs.count)") }
            for k in 0..<min(defs.count, m.classDefs.count) {
                guard case .object(let o) = defs[k] else { continue }
                let d = m.classDefs[k]
                X.compare("classDef \(k) id", X.text(o, "id"), d.id, &c)
                X.compareList("classDef \(k) styles", X.strings(o, "styles"), d.styles, &c)
                X.compareList("classDef \(k) textStyles", X.strings(o, "textStyles"), d.styles.filter { labelKeys.contains($0) }, &c)
            }
            if case .object(let config) = db["config"] {
                let s = m.settings
                X.compare("config padding", X.numberText(config, "padding"), JsNumber.string(s.padding), &c)
                X.compare("config diagramPadding", X.numberText(config, "diagramPadding"), JsNumber.string(s.diagramPadding), &c)
                X.compare("config nodeWidth", X.numberText(config, "nodeWidth"), JsNumber.string(s.nodeWidth), &c)
                X.compare("config nodeHeight", X.numberText(config, "nodeHeight"), JsNumber.string(s.nodeHeight), &c)
                X.compare("config valueFormat", X.optional(config, "valueFormat"), s.valueFormat, &c)
                var showValues = false
                if case .bool(let b) = config["showValues"] { showValues = b }
                if showValues != s.showValues { c.bug("config showValues: Mermaid \(showValues), merfolk \(s.showValues)") }
            } else {
                c.bug("Mermaid recorded no treemap config")
            }
            if case .object(let drawn) = db["drawn"] { compareDrawn(drawn, m, &c) }
        }

        /// What Mermaid's renderer drew, against merfolk's layout of the same model as authored: d3's
        /// rectangles in the renderer's coordinates (below the title, before the view box), written as
        /// JavaScript writes them; each one's fill slot, as the index of its colour among the colours in
        /// drawing order; and each value text.
        private func compareDrawn(_ d: [String: JsonValue], _ m: TreemapModel, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            if let error = X.optional(d, "error") {
                c.bug("Mermaid's renderer failed (\(error))")
                return
            }
            let s = m.settings
            let layout = TreemapLayout(m, s.width, s.height, s.padding)
            let colors = TreemapColors(m, layout)
            let values = TreemapValues.of(s.valueFormat)
            let title = m.drawnTitle ?? ""
            X.compare("drawn title", X.optional(d, "title"), title.isEmpty ? nil : title, &c)
            X.compare("drawn titleHeight", X.optional(d, "titleHeight"), title.isEmpty ? "0" : "30", &c)
            // Fill slots as their colours' order of first appearance: sections, then leaves.
            var firstSeen: [Int: Int] = [:]
            func seen(_ slot: Int) -> String {
                if let k = firstSeen[slot] { return String(k) }
                let k = firstSeen.count
                firstSeen[slot] = k
                return String(k)
            }
            let sections = X.array(d, "sections")
            if sections.count != colors.sections.count { c.bug("drawn sections: Mermaid \(sections.count), merfolk \(colors.sections.count)") }
            for k in 0..<min(sections.count, colors.sections.count) {
                guard case .object(let o) = sections[k] else { continue }
                let i = colors.sections[k]
                let at = "drawn section \(k) (\(TreemapScene.nameOf(m, i)))"
                box(o, layout, i, at, &c)
                X.compare("\(at) fill", X.numberText(o, "fill"), seen(colors.fill[i]), &c)
                var hidden = false
                if case .bool(let b) = o["hidden"] { hidden = b }
                if hidden != (i == 0) { c.bug("\(at) hidden: Mermaid \(hidden), merfolk \(i == 0)") }
                if i != 0 {
                    X.compare("\(at) value", X.optional(o, "value"), s.showValues ? TreemapScene.valueOf(values, layout.value[i]) : nil, &c)
                }
            }
            let leaves = X.array(d, "leaves")
            if leaves.count != colors.leaves.count { c.bug("drawn leaves: Mermaid \(leaves.count), merfolk \(colors.leaves.count)") }
            for k in 0..<min(leaves.count, colors.leaves.count) {
                guard case .object(let o) = leaves[k] else { continue }
                let i = colors.leaves[k]
                let at = "drawn leaf \(k) (\(TreemapScene.nameOf(m, i)))"
                box(o, layout, i, at, &c)
                X.compare("\(at) fill", X.numberText(o, "fill"), seen(colors.fill[i]), &c)
                X.compare("\(at) value", X.optional(o, "value"), s.showValues ? TreemapScene.valueOf(values, layout.value[i]) : nil, &c)
            }
        }

        private func box(_ o: [String: JsonValue], _ l: TreemapLayout, _ i: Int, _ at: String, _ c: inout MermaidOracle.Comparison) {
            typealias X = Conformance
            X.compare("\(at) x", X.optional(o, "x"), JsNumber.string(l.x0[i]), &c)
            X.compare("\(at) y", X.optional(o, "y"), JsNumber.string(l.y0[i]), &c)
            X.compare("\(at) width", X.optional(o, "width"), JsNumber.string(l.x1[i] - l.x0[i]), &c)
            X.compare("\(at) height", X.optional(o, "height"), JsNumber.string(l.y1[i] - l.y0[i]), &c)
        }

        /// Mermaid's isLabelStyle names, which addClass compares whole declarations with.
        private let labelKeys: Set<String> = [
            "color", "font-size", "font-family", "font-weight", "font-style", "text-decoration", "text-align", "text-transform", "line-height",
            "letter-spacing", "word-spacing", "text-shadow", "text-overflow", "white-space", "word-wrap", "word-break", "overflow-wrap", "hyphens",
        ]

        private let topKeys: Set<String> = ["accDescr", "accTitle", "classDefs", "config", "diagramType", "drawn", "nodes", "title"]
    }
}
