package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.XyChartAxis
import com.makeramen.merfolk.core.XyChartAxisKind
import com.makeramen.merfolk.core.XyChartFamily
import com.makeramen.merfolk.core.XyChartModel
import com.makeramen.merfolk.core.XyChartOrientation
import com.makeramen.merfolk.core.XyChartPlotKind
import com.makeramen.merfolk.core.DiagramFamily

// The XY chart family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's XY chart database as tools/oracle/families.mjs records
// it (the axes, the plots with their `[x, value]` pairs, the orientation, the common texts).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/XyChart/XyChartConformance.swift.

internal object XyChartConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = XyChartFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as XyChartModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("xychart")
        m.title?.let { members["title"] = JsonString(it) }
        m.orientation?.let { members["orientation"] = JsonString(orientation(it)) }
        members["xAxis"] = axis(m.xAxis)
        members["yAxis"] = axis(m.yAxis)
        members["plots"] = JsonArray(
            m.plots.map { p ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(p.elementId)
                o["kind"] = JsonString(if (p.kind == XyChartPlotKind.BAR) "bar" else "line")
                o["title"] = JsonString(p.title)
                o["data"] = JsonArray(
                    p.data.map { d -> JsonArray(listOf(JsonString(d.x), d.value?.let { Conformance.number(it) } ?: JsonNull)) },
                )
                p.pointLabels?.let { labels -> o["pointLabels"] = JsonArray(labels.map { JsonString(it) }) }
                o["range"] = Fixtures.rangeJson(p.range)
                JsonObject(o)
            },
        )
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        settings(m, members)
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun orientation(o: XyChartOrientation): String = if (o == XyChartOrientation.HORIZONTAL) "horizontal" else "vertical"

    private fun axis(a: XyChartAxis): JsonValue {
        val o = LinkedHashMap<String, JsonValue>()
        o["kind"] = JsonString(if (a.kind == XyChartAxisKind.BAND) "band" else "linear")
        o["title"] = JsonString(a.title)
        if (a.kind == XyChartAxisKind.BAND) {
            o["categories"] = JsonArray(a.categories.map { JsonString(it) })
        } else {
            o["min"] = Conformance.number(a.min)
            o["max"] = Conformance.number(a.max)
        }
        return JsonObject(o)
    }

    /** The settings the source sets, by Mermaid's name (`xAxis.labelRotation`), numbers as strings. */
    private fun settings(m: XyChartModel, members: MutableMap<String, JsonValue>) {
        val s = m.settings
        val o = LinkedHashMap<String, JsonValue>()
        fun num(name: String, v: Double?) {
            if (v != null) o[name] = Conformance.number(v)
        }
        fun flag(name: String, v: Boolean?) {
            if (v != null) o[name] = JsonBool(v)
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
        s.chartOrientation?.let { o["chartOrientation"] = JsonString(orientation(it)) }
        num("plotReservedSpacePercent", s.plotReservedSpacePercent)
        for ((prefix, a) in listOf("xAxis." to s.xAxis, "yAxis." to s.yAxis)) {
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
        if (o.isNotEmpty()) members["settings"] = JsonObject(o)
    }

    override fun elementIds(model: DiagramModel): List<String> = XyChartFamily.elementIds(model as XyChartModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as XyChartModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title?.ifEmpty { null }, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        x.compare("orientation", x.optional(db, "orientation"), orientation(m.drawnOrientation), c)
        compareAxis("xAxis", db.members["xAxis"] as? JsonObject, m.xAxis, c)
        compareAxis("yAxis", db.members["yAxis"] as? JsonObject, m.yAxis, c)
        val plots = x.array(db, "plots")
        if (plots.size != m.plots.size) c.bug("plots: Mermaid has ${plots.size}, merfolk ${m.plots.size}")
        for (k in 0 until minOf(plots.size, m.plots.size)) {
            val d = plots[k] as? JsonObject ?: continue
            val p = m.plots[k]
            val at = "plot $k"
            x.compare("$at type", x.optional(d, "type"), if (p.kind == XyChartPlotKind.BAR) "bar" else "line", c)
            x.compare("$at title", x.text(d, "title"), p.title, c)
            val data = x.array(d, "data")
            if (data.size != p.data.size) c.bug("$at data: Mermaid has ${data.size} points, merfolk ${p.data.size}")
            for (i in 0 until minOf(data.size, p.data.size)) {
                val pair = (data[i] as? JsonArray)?.items ?: continue
                val dx = (pair.getOrNull(0) as? JsonString)?.value
                val dv = when (val v = pair.getOrNull(1)) {
                    is JsonNumber -> v.token
                    is JsonString -> v.value
                    else -> null
                }
                x.compare("$at point $i x", dx?.let { unencode(it) }, p.data[i].x, c)
                x.compare("$at point $i value", dv, p.data[i].value?.let { JsNumber.string(it) }, c)
            }
            val labels = if (d.members["pointLabels"] == null) null else x.strings(d, "pointLabels")
            if (labels != p.pointLabels) {
                if (labels == null || p.pointLabels == null) c.bug("$at pointLabels: Mermaid $labels, merfolk ${p.pointLabels}")
                else x.compareList("$at pointLabels", labels, p.pointLabels ?: emptyList(), c)
            }
        }
    }

    private fun compareAxis(at: String, d: JsonObject?, a: XyChartAxis, c: MermaidOracle.Comparison) {
        val x = Conformance
        if (d == null) {
            c.bug("$at: Mermaid recorded none")
            return
        }
        val kind = if (a.kind == XyChartAxisKind.BAND) "band" else "linear"
        x.compare("$at type", x.optional(d, "type"), kind, c)
        x.compare("$at title", x.text(d, "title"), a.title, c)
        if (a.kind == XyChartAxisKind.BAND) {
            x.compareList("$at categories", x.strings(d, "categories"), a.categories, c)
        } else {
            x.compare("$at min", x.numberText(d, "min"), JsNumber.string(a.min), c)
            x.compare("$at max", x.numberText(d, "max"), JsNumber.string(a.max), c)
        }
    }

    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private val TOP_KEYS = setOf("accDescr", "accTitle", "diagramType", "orientation", "plots", "title", "xAxis", "yAxis")
}
