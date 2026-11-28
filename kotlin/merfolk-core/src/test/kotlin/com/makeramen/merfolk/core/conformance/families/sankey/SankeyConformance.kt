package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.SankeyAlignment
import com.makeramen.merfolk.core.SankeyFamily
import com.makeramen.merfolk.core.SankeyLabelStyle
import com.makeramen.merfolk.core.SankeyLayout
import com.makeramen.merfolk.core.SankeyModel
import com.makeramen.merfolk.core.SankeyScene
import com.makeramen.merfolk.core.SankeySettings
import com.makeramen.merfolk.core.DiagramFamily

// The Sankey family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its element
// ids, and the comparison with Mermaid's sankey database and drawing as tools/oracle/families.mjs records
// them (nodes, links with their values, the `sankey:` settings, and the node boxes, link paths, colours
// and label anchors Mermaid's renderer drew, number for number).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Sankey/SankeyConformance.swift.

internal object SankeyConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = SankeyFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as SankeyModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("sankey")
        members["nodes"] = JsonArray(
            m.nodes.map { n ->
                JsonObject(linkedMapOf("id" to JsonString(n.id), "elementId" to JsonString(n.elementId), "range" to Fixtures.rangeJson(n.range)))
            },
        )
        members["links"] = JsonArray(
            m.links.map { l ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(l.elementId)
                o["source"] = JsonString(m.nodes[l.source].id)
                o["target"] = JsonString(m.nodes[l.target].id)
                o["value"] = Conformance.number(l.value)
                o["range"] = Fixtures.rangeJson(l.range)
                JsonObject(o)
            },
        )
        val s = m.settings
        val d = SankeySettings.DEFAULT
        val settings = LinkedHashMap<String, JsonValue>()
        if (s.width != d.width) settings["width"] = Conformance.number(s.width)
        if (s.height != d.height) settings["height"] = Conformance.number(s.height)
        if (s.nodeWidth != d.nodeWidth) settings["nodeWidth"] = Conformance.number(s.nodeWidth)
        if (s.nodePadding != d.nodePadding) settings["nodePadding"] = Conformance.number(s.nodePadding)
        if (s.alignment != d.alignment) settings["nodeAlignment"] = JsonString(alignment(s.alignment))
        if (s.showValues != d.showValues) settings["showValues"] = JsonBool(s.showValues)
        if (s.prefix != d.prefix) settings["prefix"] = JsonString(s.prefix)
        if (s.suffix != d.suffix) settings["suffix"] = JsonString(s.suffix)
        if (s.labelStyle != d.labelStyle) settings["labelStyle"] = JsonString(labelStyle(s.labelStyle))
        if (s.linkColor != d.linkColor) settings["linkColor"] = JsonString(s.linkColor)
        if (s.nodeColors.isNotEmpty()) {
            settings["nodeColors"] = JsonArray(s.nodeColors.map { JsonObject(linkedMapOf("id" to JsonString(it.id), "color" to JsonString(it.color))) })
        }
        if (settings.isNotEmpty()) members["settings"] = JsonObject(settings)
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun alignment(a: SankeyAlignment): String = when (a) {
        SankeyAlignment.JUSTIFY -> "justify"
        SankeyAlignment.LEFT -> "left"
        SankeyAlignment.RIGHT -> "right"
        SankeyAlignment.CENTER -> "center"
    }

    private fun labelStyle(s: SankeyLabelStyle): String = if (s == SankeyLabelStyle.OUTLINED) "outlined" else "legacy"

    override fun elementIds(model: DiagramModel): List<String> = SankeyFamily.elementIds(model as SankeyModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as SankeyModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compareList("nodes", x.array(db, "nodes").map { x.text(it as? JsonObject ?: JsonObject(emptyMap()), "id") }, m.nodes.map { it.id }, c)
        val links = x.array(db, "links")
        if (links.size != m.links.size) c.bug("links: Mermaid has ${links.size}, merfolk ${m.links.size}")
        for (k in 0 until minOf(links.size, m.links.size)) {
            val d = links[k] as? JsonObject ?: continue
            val l = m.links[k]
            x.compare("link $k source", x.text(d, "source"), m.nodes[l.source].id, c)
            x.compare("link $k target", x.text(d, "target"), m.nodes[l.target].id, c)
            x.compare("link $k value", x.numberText(d, "value"), JsNumber.string(l.value), c)
        }
        val config = db.members["config"] as? JsonObject
        if (config == null) {
            c.bug("Mermaid recorded no sankey config")
        } else {
            compareConfig(config, m.settings, c)
        }
        val drawn = db.members["drawn"] as? JsonObject
        if (drawn != null) compareDrawn(drawn, m, c)
    }

    private fun compareConfig(d: JsonObject, s: SankeySettings, c: MermaidOracle.Comparison) {
        val x = Conformance
        x.compare("width", x.numberText(d, "width"), JsNumber.string(s.width), c)
        x.compare("height", x.numberText(d, "height"), JsNumber.string(s.height), c)
        x.compare("nodeWidth", x.numberText(d, "nodeWidth"), JsNumber.string(s.nodeWidth), c)
        x.compare("nodePadding", x.numberText(d, "nodePadding"), JsNumber.string(s.nodePadding), c)
        x.compare("nodeAlignment", x.optional(d, "nodeAlignment"), alignment(s.alignment), c)
        x.compare("showValues", (d.members["showValues"] as? JsonBool)?.value?.toString() ?: "?", s.showValues.toString(), c)
        x.compare("prefix", x.text(d, "prefix"), s.prefix, c)
        x.compare("suffix", x.text(d, "suffix"), s.suffix, c)
        // The renderer asks `labelStyle === 'outlined'`: any other value draws as legacy.
        val style = if (x.optional(d, "labelStyle") == "outlined") "outlined" else "legacy"
        x.compare("labelStyle", style, labelStyle(s.labelStyle), c)
        x.compare("linkColor", x.optional(d, "linkColor"), s.linkColor, c)
        val colors = d.members["nodeColors"] as? JsonObject
        val theirs = ArrayList<String>()
        if (colors != null) for (k in colors.members.keys.sorted()) theirs.add(k + "=" + ((colors.members[k] as? JsonString)?.value ?: "?"))
        val ours = s.nodeColors.map { it.id + "=" + it.color }.sorted()
        x.compareList("nodeColors", theirs, ours, c)
    }

    /**
     * What Mermaid's renderer drew, against merfolk's layout of the same model as authored: d3-sankey's
     * numbers in the renderer's coordinates (before the view box), written as JavaScript writes them.
     */
    private fun compareDrawn(d: JsonObject, m: SankeyModel, c: MermaidOracle.Comparison) {
        val x = Conformance
        val kept = SankeyScene.keptLinks(m, Control()) ?: return
        val error = x.optional(d, "error")
        if (error != null) {
            // Mermaid's d3-sankey throws on a loop; merfolk leaves out the links that close one.
            if (error != "circular link" || kept.all { it }) c.bug("Mermaid's renderer failed ($error), merfolk lays the diagram out whole")
            return
        }
        if (!kept.all { it }) c.bug("merfolk leaves out a link Mermaid draws")
        // Where d3's arithmetic gives no number (a value that is not finite, every value 0), Mermaid
        // draws nothing there; merfolk lays such values out as 0, a documented difference.
        if (Json.write(d).contains("NaN")) return
        val s = m.settings
        val n = m.nodes.size
        val src = IntArray(m.links.size) { m.links[it].source }
        val tgt = IntArray(m.links.size) { m.links[it].target }
        val value = DoubleArray(m.links.size) { m.links[it].value }
        val padding = s.nodePadding + (if (s.showValues) 15.0 else 0.0)
        val l = SankeyLayout(n, src, tgt, value, s.alignment, s.nodeWidth, padding, 0.0, 0.0, s.width, s.height)
        l.run()
        val fills = nodeFills(m)
        // Mermaid looks a node's colour up in a plain object, so a node named after one of
        // Object.prototype's properties (`constructor`, `__proto__`, …) gets that property as its fill
        // and takes no palette slot; merfolk gives it the next slot (a documented difference).
        val colours = m.nodes.none { it.id in PROTOTYPE_NAMES }
        val nodes = x.array(d, "nodes")
        if (nodes.size != n) c.bug("drawn nodes: Mermaid ${nodes.size}, merfolk $n")
        for (i in 0 until minOf(n, nodes.size)) {
            val o = nodes[i] as? JsonObject ?: continue
            val at = "drawn node $i"
            x.compare("$at x", x.text(o, "x"), JsNumber.string(l.nx0[i]), c)
            x.compare("$at y", x.text(o, "y"), JsNumber.string(l.ny0[i]), c)
            x.compare("$at width", x.text(o, "width"), JsNumber.string(l.nx1[i] - l.nx0[i]), c)
            x.compare("$at height", x.text(o, "height"), JsNumber.string(l.ny1[i] - l.ny0[i]), c)
            if (colours) x.compare("$at fill", x.text(o, "fill"), fills[i], c)
        }
        val links = x.array(d, "links")
        if (links.size != m.links.size) c.bug("drawn links: Mermaid ${links.size}, merfolk ${m.links.size}")
        for (k in 0 until minOf(links.size, m.links.size)) {
            val o = links[k] as? JsonObject ?: continue
            val at = "drawn link $k"
            val sx = l.nx1[src[k]]
            val tx = l.nx0[tgt[k]]
            val mid = (sx + tx) / 2.0
            val path = "M" + js(sx) + "," + js(l.linkY0[k]) + "C" + js(mid) + "," + js(l.linkY0[k]) + "," + js(mid) + "," +
                js(l.linkY1[k]) + "," + js(tx) + "," + js(l.linkY1[k])
            x.compare("$at d", x.text(o, "d"), path, c)
            val w = l.linkWidth[k]
            x.compare("$at stroke-width", x.text(o, "strokeWidth"), js(if (w > 1.0) w else 1.0), c)
            val stroke = when (s.linkColor) {
                "gradient" -> "gradient:" + fills[src[k]] + ">" + fills[tgt[k]]
                "source" -> fills[src[k]]
                "target" -> fills[tgt[k]]
                else -> s.linkColor
            }
            if (colours) x.compare("$at stroke", x.text(o, "stroke"), stroke, c)
            if (s.linkColor == "gradient") {
                x.compare("$at x1", x.text(o, "x1"), js(sx), c)
                x.compare("$at x2", x.text(o, "x2"), js(tx), c)
            }
        }
        // Labels: one layer, or the outline's then the text's.
        val labels = x.array(d, "labels")
        val layers = if (s.labelStyle == SankeyLabelStyle.OUTLINED) listOf("sankey-label-bg", "sankey-label-fg") else listOf<String?>(null)
        if (labels.size != n * layers.size) c.bug("drawn labels: Mermaid ${labels.size}, merfolk ${n * layers.size}")
        var central = 0
        var most = 0.0
        for (i in 0 until n) if (l.nodeValue[i] > most) {
            most = l.nodeValue[i]
            central = l.layer[i]
        }
        for ((q, cls) in layers.withIndex()) {
            for (i in 0 until n) {
                val o = labels.getOrNull(q * n + i) as? JsonObject ?: continue
                val at = "drawn label $i"
                val right = if (s.labelStyle == SankeyLabelStyle.OUTLINED) l.layer[i] >= central else l.nx0[i] < s.width / 2.0
                x.compare("$at x", x.text(o, "x"), js(if (right) l.nx1[i] + 6.0 else l.nx0[i] - 6.0), c)
                x.compare("$at y", x.text(o, "y"), js((l.ny1[i] + l.ny0[i]) / 2.0), c)
                x.compare("$at dy", x.text(o, "dy"), if (s.showValues) "0em" else "0.35em", c)
                x.compare("$at anchor", x.text(o, "anchor"), if (right) "start" else "end", c)
                x.compare("$at class", x.optional(o, "class"), cls, c)
                val text = if (s.showValues) m.nodes[i].id + "\n" + s.prefix + SankeyScene.valueText(l.nodeValue[i]) + s.suffix else m.nodes[i].id
                x.compare("$at text", x.text(o, "text"), text, c)
            }
        }
    }

    private fun js(v: Double): String = JsNumber.string(v)

    /** Each node's fill as Mermaid writes it: its `nodeColors` value as written, else the next Tableau 10 colour. */
    private fun nodeFills(m: SankeyModel): List<String> {
        var slot = 0
        return m.nodes.map { n -> m.settings.colorOf(n.id) ?: TABLEAU10[slot++ % 10] }
    }

    private val TABLEAU10 = listOf("#4e79a7", "#f28e2c", "#e15759", "#76b7b2", "#59a14f", "#edc949", "#af7aa1", "#ff9da7", "#9c755f", "#bab0ab")

    private val PROTOTYPE_NAMES = setOf(
        "__proto__", "constructor", "hasOwnProperty", "isPrototypeOf", "propertyIsEnumerable", "toLocaleString", "toString", "valueOf",
        "__defineGetter__", "__defineSetter__", "__lookupGetter__", "__lookupSetter__",
    )

    private val TOP_KEYS = setOf("accDescr", "accTitle", "config", "diagramType", "drawn", "links", "nodes")
}
