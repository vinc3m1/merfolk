package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.QuadrantFamily
import com.makeramen.merfolk.core.QuadrantModel
import com.makeramen.merfolk.core.QuadrantStyle
import com.makeramen.merfolk.core.DiagramFamily

// The quadrant chart family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's quadrant database as tools/oracle/families.mjs records
// it (title, quadrant and axis labels, points with their class, coordinates and styles, classDefs).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Quadrant/QuadrantConformance.swift.

internal object QuadrantConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = QuadrantFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as QuadrantModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("quadrant")
        m.title?.let { members["title"] = JsonString(it) }
        members["quadrants"] = JsonArray(m.quadrants.map { JsonString(it) })
        members["xAxisLeft"] = JsonString(m.xAxisLeft)
        members["xAxisRight"] = JsonString(m.xAxisRight)
        members["yAxisBottom"] = JsonString(m.yAxisBottom)
        members["yAxisTop"] = JsonString(m.yAxisTop)
        members["points"] = JsonArray(
            m.points.map { p ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(p.elementId)
                o["label"] = JsonString(p.label)
                if (p.className.isNotEmpty()) o["className"] = JsonString(p.className)
                o["x"] = Conformance.number(p.x)
                o["y"] = Conformance.number(p.y)
                style(p.style, o)
                o["range"] = Fixtures.rangeJson(p.range)
                JsonObject(o)
            },
        )
        if (m.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                m.classDefs.map { d ->
                    val o = LinkedHashMap<String, JsonValue>()
                    o["name"] = JsonString(d.name)
                    style(d.style, o)
                    JsonObject(o)
                },
            )
        }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun style(s: QuadrantStyle, o: MutableMap<String, JsonValue>) {
        s.radius?.let { o["radius"] = Conformance.number(it) }
        s.color?.let { o["color"] = JsonString(it) }
        s.strokeColor?.let { o["strokeColor"] = JsonString(it) }
        s.strokeWidth?.let { o["strokeWidth"] = JsonString(it) }
    }

    override fun elementIds(model: DiagramModel): List<String> = QuadrantFamily.elementIds(model as QuadrantModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as QuadrantModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title?.ifEmpty { null }, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        x.compareList("quadrants", x.strings(db, "quadrants"), m.quadrants, c)
        x.compare("xAxisLeft", x.text(db, "xAxisLeft"), m.xAxisLeft, c)
        x.compare("xAxisRight", x.text(db, "xAxisRight"), m.xAxisRight, c)
        x.compare("yAxisBottom", x.text(db, "yAxisBottom"), m.yAxisBottom, c)
        x.compare("yAxisTop", x.text(db, "yAxisTop"), m.yAxisTop, c)
        val points = x.array(db, "points")
        if (points.size != m.points.size) c.bug("points: Mermaid has ${points.size}, merfolk ${m.points.size}")
        for (k in 0 until minOf(points.size, m.points.size)) {
            val d = points[k] as? JsonObject ?: continue
            val p = m.points[k]
            val at = "point $k"
            x.compare("$at text", x.text(d, "text"), p.label, c)
            x.compare("$at className", x.text(d, "className"), p.className, c)
            x.compare("$at x", x.numberText(d, "x"), JsNumber.string(p.x), c)
            x.compare("$at y", x.numberText(d, "y"), JsNumber.string(p.y), c)
            compareStyle(at, d, p.style, c)
        }
        val defs = x.array(db, "classDefs")
        if (defs.size != m.classDefs.size) c.bug("classDefs: Mermaid has ${defs.size}, merfolk ${m.classDefs.size}")
        for (k in 0 until minOf(defs.size, m.classDefs.size)) {
            val d = defs[k] as? JsonObject ?: continue
            val def = m.classDefs[k]
            x.compare("classDef $k name", x.text(d, "name"), def.name, c)
            compareStyle("classDef ${def.name}", d, def.style, c)
        }
    }

    private fun compareStyle(at: String, d: JsonObject, s: QuadrantStyle, c: MermaidOracle.Comparison) {
        val x = Conformance
        x.compare("$at radius", if (d.members["radius"] == null) null else x.numberText(d, "radius"), s.radius?.let { JsNumber.string(it) }, c)
        x.compare("$at color", x.optional(d, "color"), s.color, c)
        x.compare("$at strokeColor", x.optional(d, "strokeColor"), s.strokeColor, c)
        x.compare("$at strokeWidth", x.optional(d, "strokeWidth"), s.strokeWidth, c)
    }

    private val TOP_KEYS = setOf(
        "accDescr", "accTitle", "classDefs", "diagramType", "points", "quadrants", "title", "xAxisLeft", "xAxisRight",
        "yAxisBottom", "yAxisTop",
    )
}
