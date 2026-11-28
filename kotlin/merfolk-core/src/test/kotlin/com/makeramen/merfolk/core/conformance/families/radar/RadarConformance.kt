package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.RadarFamily
import com.makeramen.merfolk.core.RadarGraticule
import com.makeramen.merfolk.core.RadarModel
import com.makeramen.merfolk.core.DiagramFamily

// The radar chart family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's radar database as tools/oracle/families.mjs records it
// (axes, curves with their entries, options, the common texts).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Radar/RadarConformance.swift.

internal object RadarConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = RadarFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as RadarModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("radar")
        m.title?.let { members["title"] = JsonString(it) }
        members["axes"] = JsonArray(
            m.axes.map { a ->
                JsonObject(
                    linkedMapOf(
                        "elementId" to JsonString(a.elementId), "name" to JsonString(a.name), "label" to JsonString(a.label),
                        "range" to Fixtures.rangeJson(a.range),
                    ),
                )
            },
        )
        members["curves"] = JsonArray(
            m.curves.map { c ->
                JsonObject(
                    linkedMapOf(
                        "elementId" to JsonString(c.elementId), "name" to JsonString(c.name), "label" to JsonString(c.label),
                        "entries" to JsonArray(c.entries.map { Conformance.number(it) }), "range" to Fixtures.rangeJson(c.range),
                    ),
                )
            },
        )
        val options = LinkedHashMap<String, JsonValue>()
        options["showLegend"] = JsonBool(m.showLegend)
        options["ticks"] = Conformance.number(m.ticks)
        m.max?.let { options["max"] = Conformance.number(it) }
        options["min"] = Conformance.number(m.min)
        options["graticule"] = JsonString(if (m.graticule == RadarGraticule.POLYGON) "polygon" else "circle")
        members["options"] = JsonObject(options)
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        val s = m.settings
        val settings = LinkedHashMap<String, JsonValue>()
        for ((name, v) in listOf(
            "width" to s.width, "height" to s.height, "marginTop" to s.marginTop, "marginRight" to s.marginRight,
            "marginBottom" to s.marginBottom, "marginLeft" to s.marginLeft, "axisScaleFactor" to s.axisScaleFactor,
            "axisLabelFactor" to s.axisLabelFactor, "curveTension" to s.curveTension,
        )) {
            if (v != null) settings[name] = Conformance.number(v)
        }
        if (settings.isNotEmpty()) members["settings"] = JsonObject(settings)
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = RadarFamily.elementIds(model as RadarModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as RadarModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title?.ifEmpty { null }, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        val axes = x.array(db, "axes")
        if (axes.size != m.axes.size) c.bug("axes: Mermaid has ${axes.size}, merfolk ${m.axes.size}")
        for (k in 0 until minOf(axes.size, m.axes.size)) {
            val d = axes[k] as? JsonObject ?: continue
            x.compare("axis $k name", x.text(d, "name"), m.axes[k].name, c)
            x.compare("axis $k label", x.text(d, "label"), m.axes[k].label, c)
        }
        val curves = x.array(db, "curves")
        if (curves.size != m.curves.size) c.bug("curves: Mermaid has ${curves.size}, merfolk ${m.curves.size}")
        for (k in 0 until minOf(curves.size, m.curves.size)) {
            val d = curves[k] as? JsonObject ?: continue
            val curve = m.curves[k]
            x.compare("curve $k name", x.text(d, "name"), curve.name, c)
            x.compare("curve $k label", x.text(d, "label"), curve.label, c)
            val entries = x.array(d, "entries").map { (it as? JsonNumber)?.token ?: (it as? JsonString)?.value ?: "null" }
            if (entries != curve.entries.map { JsNumber.string(it) }) c.bug("curve $k entries: Mermaid $entries, merfolk ${curve.entries.map { JsNumber.string(it) }}")
        }
        val o = db.members["options"] as? JsonObject
        if (o == null) {
            c.bug("options: Mermaid recorded none")
            return
        }
        val legend = (o.members["showLegend"] as? JsonBool)?.value ?: false
        if (legend != m.showLegend) c.bug("showLegend: Mermaid $legend, merfolk ${m.showLegend}")
        x.compare("ticks", x.numberText(o, "ticks"), JsNumber.string(m.ticks), c)
        x.compare("max", if (o.members["max"] == null) null else x.numberText(o, "max"), m.max?.let { JsNumber.string(it) }, c)
        x.compare("min", x.numberText(o, "min"), JsNumber.string(m.min), c)
        x.compare("graticule", x.optional(o, "graticule"), if (m.graticule == RadarGraticule.POLYGON) "polygon" else "circle", c)
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "axes", "curves", "diagramType", "options", "title")
}
