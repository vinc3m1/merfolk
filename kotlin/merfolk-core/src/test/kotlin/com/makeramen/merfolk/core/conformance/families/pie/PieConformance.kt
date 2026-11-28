package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.PieFamily
import com.makeramen.merfolk.core.PieLegendPosition
import com.makeramen.merfolk.core.PieModel
import com.makeramen.merfolk.core.DiagramFamily

// The pie chart family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's PieDB as tools/oracle/families.mjs records it
// (sections with their labels and values, showData, the title and the accessibility texts). Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Pie/PieConformance.swift.

internal object PieConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = PieFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as PieModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("pie")
        members["showData"] = JsonBool(m.showData)
        members["sections"] = JsonArray(
            m.sections.map { s ->
                JsonObject(
                    mapOf(
                        "label" to JsonString(s.label),
                        "value" to JsonString(JsNumber.string(s.value)),
                        "elementId" to JsonString(s.elementId),
                        "range" to Fixtures.rangeJson(s.range),
                    ),
                )
            },
        )
        m.title?.let { members["title"] = JsonString(it) }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        if (m.textPosition != PieModel.DEFAULT_TEXT_POSITION) members["textPosition"] = JsonString(JsNumber.string(m.textPosition))
        if (m.donutHole != 0.0) members["donutHole"] = JsonString(JsNumber.string(m.donutHole))
        if (m.legendPosition != PieLegendPosition.RIGHT) members["legendPosition"] = JsonString(m.legendPosition.configName)
        if (m.highlightSlice.isNotEmpty()) members["highlightSlice"] = JsonString(m.highlightSlice)
        if (m.themeVariables.isNotEmpty()) {
            members["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = PieFamily.elementIds(model as PieModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as PieModel
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        compare("title", optional(db, "title"), m.title, c)
        compare("accTitle", optional(db, "accTitle"), m.accTitle, c)
        compare("accDescr", optional(db, "accDescr"), m.accDescr, c)
        val showData = (db.members["showData"] as? JsonBool)?.value ?: false
        if (showData != m.showData) c.bug("showData: Mermaid $showData, merfolk ${m.showData}")
        val sections = (db.members["sections"] as? JsonArray)?.items ?: emptyList()
        if (sections.size != m.sections.size) c.bug("sections: Mermaid has ${sections.size}, merfolk ${m.sections.size}")
        for (k in 0 until minOf(sections.size, m.sections.size)) {
            val d = sections[k] as? JsonObject ?: continue
            val s = m.sections[k]
            compare("section $k label", optional(d, "label") ?: "", s.label, c)
            compare("section $k value", optional(d, "value") ?: "", JsNumber.string(s.value), c)
        }
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "diagramType", "sections", "showData", "title")

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    private fun hasHtml(s: String?): Boolean = s != null && (s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0)

    private fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
