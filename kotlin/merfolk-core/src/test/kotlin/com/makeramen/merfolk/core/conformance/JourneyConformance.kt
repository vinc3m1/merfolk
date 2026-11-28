package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JourneyFamily
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The user journey family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's journey database as tools/oracle/families.mjs
// records it (sections, tasks with their section, score and people, actors, title, accessibility).
// Port changes line by line to swift/Tests/MerfolkCoreTests/JourneyConformance.swift.

internal object JourneyConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = JourneyFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as JourneyModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("journey")
        m.title?.let { members["title"] = JsonString(it) }
        members["sections"] = strings(m.sections)
        members["tasks"] = JsonArray(
            m.tasks.map { t ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(t.elementId)
                o["name"] = JsonString(t.name)
                o["section"] = JsonString(t.section)
                o["score"] = Conformance.number(t.score)
                o["people"] = strings(t.people)
                o["range"] = Fixtures.rangeJson(t.range)
                JsonObject(o)
            },
        )
        members["actors"] = strings(m.actors)
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = JourneyFamily.elementIds(model as JourneyModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as JourneyModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title?.ifEmpty { null }, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        x.compareList("sections", x.strings(db, "sections"), m.sections, c)
        x.compareList("actors", x.strings(db, "actors"), m.actors, c)
        val tasks = x.array(db, "tasks")
        if (tasks.size != m.tasks.size) c.bug("tasks: Mermaid has ${tasks.size}, merfolk ${m.tasks.size}")
        for (k in 0 until minOf(tasks.size, m.tasks.size)) {
            val d = tasks[k] as? JsonObject ?: continue
            val t = m.tasks[k]
            val at = "task $k"
            x.compare("$at task", x.text(d, "task"), t.name, c)
            x.compare("$at section", x.text(d, "section"), t.section, c)
            x.compareList("$at people", x.strings(d, "people"), t.people, c)
            x.compare("$at score", x.numberText(d, "score"), JsNumber.string(t.score), c)
        }
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "actors", "diagramType", "sections", "tasks", "title")

    private fun strings(values: List<String>): JsonArray = JsonArray(values.map { JsonString(it) })
}

/** What the journey and quadrant hooks share: reading the recorded database and comparing with it. */
internal object Conformance {
    /**
     * A number as `model.json` writes it: a string of what JavaScript writes (`"5"`, `"1e+308"`,
     * `"NaN"`), compared exactly. As a JSON number, a score with an exponent or more than three
     * decimals would fail the runners' rule for geometry decimals.
     */
    fun number(v: Double): JsonValue = JsonString(JsNumber.string(v))

    fun themeVariables(list: List<com.makeramen.merfolk.core.ThemeVariable>, members: MutableMap<String, JsonValue>) {
        if (list.isEmpty()) return
        members["themeVariables"] = JsonArray(
            list.map { v ->
                JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
            },
        )
    }

    /** A recorded number as JavaScript wrote it (`"NaN"` is recorded as a string). */
    fun numberText(obj: JsonObject, key: String): String = when (val v = obj.members[key]) {
        is JsonNumber -> v.token
        is JsonString -> v.value
        else -> "null"
    }

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    fun text(obj: JsonObject, key: String): String = optional(obj, key) ?: ""

    fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    fun strings(obj: JsonObject, key: String): List<String> = array(obj, key).map { (it as? JsonString)?.value?.let { s -> unencode(s) } ?: "" }

    private fun hasHtml(s: String?): Boolean = s != null && (s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0)

    fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    fun compareList(field: String, mermaid: List<String>, ours: List<String>, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${mermaid.map { show(it) }}, merfolk ${ours.map { show(it) }}"
        if (mermaid.any { hasHtml(it) } || ours.any { hasHtml(it) }) c.html(problem) else c.bug(problem)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
