package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.TreemapColors
import com.makeramen.merfolk.core.TreemapFamily
import com.makeramen.merfolk.core.TreemapLayout
import com.makeramen.merfolk.core.TreemapModel
import com.makeramen.merfolk.core.TreemapScene
import com.makeramen.merfolk.core.TreemapSettings
import com.makeramen.merfolk.core.TreemapValues

// The treemap family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's TreeMapDB as tools/oracle/families.mjs records it (the
// tree, the classDefs, the settings the renderer reads, the title and the accessibility texts), and
// with what Mermaid's renderer drew (`drawn`: d3's rectangles, their colour slots and value texts).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Treemap/TreemapConformance.swift.

internal object TreemapConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = TreemapFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as TreemapModel
        val x = Conformance
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("treemap")
        m.title?.let { members["title"] = JsonString(it) }
        members["nodes"] = JsonArray(
            m.nodes.map { n ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(n.elementId)
                o["kind"] = JsonString(if (n.isLeaf) "leaf" else "section")
                o["name"] = JsonString(n.name)
                n.value?.let { o["value"] = x.number(it) }
                n.classSelector?.let { o["classSelector"] = JsonString(it) }
                if (n.styles.isNotEmpty()) o["styles"] = JsonArray(n.styles.map { JsonString(it) })
                if (n.indent != 0) o["indent"] = JsonNumber(n.indent.toString())
                if (n.parent >= 0) o["parent"] = JsonNumber(n.parent.toString())
                o["range"] = Fixtures.rangeJson(n.range)
                JsonObject(o)
            },
        )
        if (m.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                m.classDefs.map { d -> JsonObject(mapOf("id" to JsonString(d.id), "styles" to JsonArray(d.styles.map { JsonString(it) }))) },
            )
        }
        val s = m.settings
        val d = TreemapSettings.DEFAULT
        val settings = LinkedHashMap<String, JsonValue>()
        if (s.padding != d.padding) settings["padding"] = x.number(s.padding)
        if (s.diagramPadding != d.diagramPadding) settings["diagramPadding"] = x.number(s.diagramPadding)
        if (s.showValues != d.showValues) settings["showValues"] = JsonBool(s.showValues)
        if (s.nodeWidth != d.nodeWidth) settings["nodeWidth"] = x.number(s.nodeWidth)
        if (s.nodeHeight != d.nodeHeight) settings["nodeHeight"] = x.number(s.nodeHeight)
        if (s.valueFormat != d.valueFormat) settings["valueFormat"] = JsonString(s.valueFormat)
        if (settings.isNotEmpty()) members["settings"] = JsonObject(settings)
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        x.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = TreemapFamily.elementIds(model as TreemapModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as TreemapModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr, c)
        // The tree, in preorder: Mermaid's source order.
        val flat = ArrayList<Pair<JsonObject, Int>>()
        fun walk(list: List<JsonValue>, parent: Int) {
            for (v in list) {
                val o = v as? JsonObject ?: continue
                val k = flat.size
                flat.add(o to parent)
                walk(x.array(o, "children"), k)
            }
        }
        walk(x.array(db, "nodes"), -1)
        if (flat.size != m.nodes.size) c.bug("nodes: Mermaid has ${flat.size}, merfolk ${m.nodes.size}")
        for (k in 0 until minOf(flat.size, m.nodes.size)) {
            val (o, parent) = flat[k]
            val n = m.nodes[k]
            val at = "node $k"
            x.compare("$at kind", x.optional(o, "kind"), if (n.isLeaf) "leaf" else "section", c)
            x.compare("$at name", x.text(o, "name"), n.name, c)
            x.compare("$at value", x.optional(o, "value"), n.value?.let { JsNumber.string(it) }, c)
            x.compare("$at classSelector", x.optional(o, "classSelector"), n.classSelector, c)
            x.compareList("$at cssCompiledStyles", x.strings(o, "cssCompiledStyles"), n.styles, c)
            if (parent != n.parent) c.bug("$at parent: Mermaid $parent, merfolk ${n.parent}")
        }
        val defs = x.array(db, "classDefs")
        if (defs.size != m.classDefs.size) c.bug("classDefs: Mermaid has ${defs.size}, merfolk ${m.classDefs.size}")
        for (k in 0 until minOf(defs.size, m.classDefs.size)) {
            val o = defs[k] as? JsonObject ?: continue
            val d = m.classDefs[k]
            x.compare("classDef $k id", x.text(o, "id"), d.id, c)
            x.compareList("classDef $k styles", x.strings(o, "styles"), d.styles, c)
            x.compareList("classDef $k textStyles", x.strings(o, "textStyles"), d.styles.filter { it in LABEL_KEYS }, c)
        }
        val config = db.members["config"] as? JsonObject
        if (config == null) {
            c.bug("Mermaid recorded no treemap config")
        } else {
            val s = m.settings
            x.compare("config padding", x.numberText(config, "padding"), JsNumber.string(s.padding), c)
            x.compare("config diagramPadding", x.numberText(config, "diagramPadding"), JsNumber.string(s.diagramPadding), c)
            x.compare("config nodeWidth", x.numberText(config, "nodeWidth"), JsNumber.string(s.nodeWidth), c)
            x.compare("config nodeHeight", x.numberText(config, "nodeHeight"), JsNumber.string(s.nodeHeight), c)
            x.compare("config valueFormat", x.optional(config, "valueFormat"), s.valueFormat, c)
            val showValues = (config.members["showValues"] as? JsonBool)?.value ?: false
            if (showValues != s.showValues) c.bug("config showValues: Mermaid $showValues, merfolk ${s.showValues}")
        }
        val drawn = db.members["drawn"] as? JsonObject
        if (drawn != null) compareDrawn(drawn, m, c)
    }

    /**
     * What Mermaid's renderer drew, against merfolk's layout of the same model as authored: d3's
     * rectangles in the renderer's coordinates (below the title, before the view box), written as
     * JavaScript writes them; each one's fill slot, as the index of its colour among the colours in
     * drawing order; and each value text.
     */
    private fun compareDrawn(d: JsonObject, m: TreemapModel, c: MermaidOracle.Comparison) {
        val x = Conformance
        val error = x.optional(d, "error")
        if (error != null) {
            c.bug("Mermaid's renderer failed ($error)")
            return
        }
        val s = m.settings
        val layout = TreemapLayout(m, s.width, s.height, s.padding)
        val colors = TreemapColors(m, layout)
        val values = TreemapValues.of(s.valueFormat)
        val title = m.drawnTitle ?: ""
        x.compare("drawn title", x.optional(d, "title"), if (title.isEmpty()) null else title, c)
        x.compare("drawn titleHeight", x.optional(d, "titleHeight"), if (title.isEmpty()) "0" else "30", c)
        // Fill slots as their colours' order of first appearance: sections, then leaves.
        val firstSeen = HashMap<Int, Int>()
        fun seen(slot: Int): String = (firstSeen[slot] ?: firstSeen.size.also { firstSeen[slot] = it }).toString()
        val sections = x.array(d, "sections")
        if (sections.size != colors.sections.size) c.bug("drawn sections: Mermaid ${sections.size}, merfolk ${colors.sections.size}")
        for (k in 0 until minOf(sections.size, colors.sections.size)) {
            val o = sections[k] as? JsonObject ?: continue
            val i = colors.sections[k]
            val at = "drawn section $k (${TreemapScene.nameOf(m, i)})"
            box(o, layout, i, at, c)
            x.compare("$at fill", x.numberText(o, "fill"), seen(colors.fill[i]), c)
            val hidden = (o.members["hidden"] as? JsonBool)?.value ?: false
            if (hidden != (i == 0)) c.bug("$at hidden: Mermaid $hidden, merfolk ${i == 0}")
            if (i != 0) x.compare("$at value", x.optional(o, "value"), if (s.showValues) TreemapScene.valueOf(values, layout.value[i]) else null, c)
        }
        val leaves = x.array(d, "leaves")
        if (leaves.size != colors.leaves.size) c.bug("drawn leaves: Mermaid ${leaves.size}, merfolk ${colors.leaves.size}")
        for (k in 0 until minOf(leaves.size, colors.leaves.size)) {
            val o = leaves[k] as? JsonObject ?: continue
            val i = colors.leaves[k]
            val at = "drawn leaf $k (${TreemapScene.nameOf(m, i)})"
            box(o, layout, i, at, c)
            x.compare("$at fill", x.numberText(o, "fill"), seen(colors.fill[i]), c)
            x.compare("$at value", x.optional(o, "value"), if (s.showValues) TreemapScene.valueOf(values, layout.value[i]) else null, c)
        }
    }

    private fun box(o: JsonObject, l: TreemapLayout, i: Int, at: String, c: MermaidOracle.Comparison) {
        val x = Conformance
        x.compare("$at x", x.optional(o, "x"), JsNumber.string(l.x0[i]), c)
        x.compare("$at y", x.optional(o, "y"), JsNumber.string(l.y0[i]), c)
        x.compare("$at width", x.optional(o, "width"), JsNumber.string(l.x1[i] - l.x0[i]), c)
        x.compare("$at height", x.optional(o, "height"), JsNumber.string(l.y1[i] - l.y0[i]), c)
    }

    /** Mermaid's isLabelStyle names, which addClass compares whole declarations with. */
    private val LABEL_KEYS = setOf(
        "color", "font-size", "font-family", "font-weight", "font-style", "text-decoration", "text-align", "text-transform", "line-height",
        "letter-spacing", "word-spacing", "text-shadow", "text-overflow", "white-space", "word-wrap", "word-break", "overflow-wrap", "hyphens",
    )

    private val TOP_KEYS = setOf("accDescr", "accTitle", "classDefs", "config", "diagramType", "drawn", "nodes", "title")
}
