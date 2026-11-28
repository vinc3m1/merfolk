package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.TimelineFamily
import com.makeramen.merfolk.core.TimelineModel
import com.makeramen.merfolk.core.DiagramFamily

// The timeline family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's timeline DB as tools/oracle/families.mjs records it
// (the direction, sections, tasks with their section and events, title and accessibility fields).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Timeline/TimelineConformance.swift.

internal object TimelineConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = TimelineFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as TimelineModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("timeline")
        members["direction"] = JsonString(m.direction.name)
        members["sections"] = JsonArray(
            m.sections.map { s ->
                JsonObject(linkedMapOf("name" to JsonString(s.name), "elementId" to JsonString(s.elementId), "range" to Fixtures.rangeJson(s.range)))
            },
        )
        members["periods"] = JsonArray(
            m.periods.map { p ->
                val o = LinkedHashMap<String, JsonValue>()
                o["text"] = JsonString(p.text)
                o["elementId"] = JsonString(p.elementId)
                o["section"] = p.section?.let { JsonNumber(it.toString()) } ?: JsonNull
                o["events"] = JsonArray(
                    p.events.map { e ->
                        JsonObject(linkedMapOf("text" to JsonString(e.text), "elementId" to JsonString(e.elementId), "range" to Fixtures.rangeJson(e.range)))
                    },
                )
                o["range"] = Fixtures.rangeJson(p.range)
                JsonObject(o)
            },
        )
        m.title?.let { members["title"] = JsonString(it) }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        if (m.disableMulticolor) members["disableMulticolor"] = JsonBool(true)
        if (m.themeVariables.isNotEmpty()) {
            members["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = TimelineFamily.elementIds(model as TimelineModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as TimelineModel
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        compare("direction", text(db, "direction"), if (m.direction == FlowDirection.TB) "TD" else "LR", c)
        compare("title", optional(db, "title"), m.title?.takeIf { it.isNotEmpty() }, c)
        compare("accTitle", optional(db, "accTitle"), m.accTitle?.takeIf { it.isNotEmpty() }, c)
        compare("accDescr", optional(db, "accDescr"), m.accDescr?.takeIf { it.isNotEmpty() }, c)
        val sections = array(db, "sections").map { (it as? JsonString)?.value?.let { s -> unencode(s) } ?: "" }
        val ours = m.sections.map { it.name }
        if (sections != ours) {
            val problem = "sections: Mermaid ${sections.map { show(it) }}, merfolk ${ours.map { show(it) }}"
            if (sections.any { hasHtml(it) }) c.html(problem) else c.bug(problem)
        }
        val tasks = array(db, "tasks")
        if (tasks.size != m.periods.size) c.bug("tasks: Mermaid has ${tasks.size}, merfolk ${m.periods.size}")
        for (k in 0 until minOf(tasks.size, m.periods.size)) {
            val d = tasks[k] as? JsonObject ?: continue
            val p = m.periods[k]
            val at = "task $k"
            for (key in d.members.keys) {
                if (key !in TASK_KEYS) c.bug("$at: Mermaid recorded '$key', which merfolk does not model")
            }
            compare("$at task", text(d, "task"), p.text, c)
            compare("$at section", text(d, "section"), p.sectionName, c)
            val events = array(d, "events").map { (it as? JsonString)?.value?.let { s -> unencode(s) } ?: "" }
            val oursEvents = p.events.map { it.text }
            if (events != oursEvents) c.bug("$at events: Mermaid ${events.map { show(it) }}, merfolk ${oursEvents.map { show(it) }}")
        }
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "diagramType", "direction", "sections", "tasks", "title")
    private val TASK_KEYS = setOf("events", "section", "task")

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    private fun text(obj: JsonObject, key: String): String = optional(obj, key) ?: ""

    private fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    private fun hasHtml(s: String?): Boolean = s != null && (s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0)

    private fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
