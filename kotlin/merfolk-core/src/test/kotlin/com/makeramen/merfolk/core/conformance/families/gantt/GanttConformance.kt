package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.GanttFamily
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.GanttSchedule
import com.makeramen.merfolk.core.GanttScheduleResult
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The Gantt family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's ganttDb as tools/oracle/families.mjs records it
// (the settings, sections, links, and the tasks as getTasks() schedules them, under the oracle's
// clock). Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Gantt/GanttConformance.swift.

internal object GanttConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = GanttFamily

    /**
     * The clock the oracle records Mermaid under (families.mjs, `GANTT_NOW`): 2024-05-16T12:34:56.789
     * in UTC. `model.json` and the `mermaidDb` comparison schedule with it.
     */
    const val NOW: Double = 1715862896789.0

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as GanttModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("gantt")
        members["dateFormat"] = JsonString(m.dateFormat)
        if (m.axisFormat.isNotEmpty()) members["axisFormat"] = JsonString(m.axisFormat)
        m.tickInterval?.let { members["tickInterval"] = JsonString(it) }
        if (m.todayMarker.isNotEmpty()) members["todayMarker"] = JsonString(m.todayMarker)
        if (m.includes.isNotEmpty()) members["includes"] = strings(m.includes)
        if (m.excludes.isNotEmpty()) members["excludes"] = strings(m.excludes)
        if (m.inclusiveEndDates) members["inclusiveEndDates"] = JsonBool(true)
        if (m.weekday != "sunday") members["weekday"] = JsonString(m.weekday)
        if (m.weekend != "saturday") members["weekend"] = JsonString(m.weekend)
        if (m.sections.isNotEmpty()) members["sections"] = strings(m.sections)
        val schedule = GanttSchedule.schedule(m, NOW)
        members["tasks"] = JsonArray(
            m.tasks.mapIndexed { k, t ->
                val o = LinkedHashMap<String, JsonValue>()
                o["id"] = t.id?.let { JsonString(it) } ?: JsonNull
                o["elementId"] = JsonString(t.elementId)
                o["label"] = JsonString(t.label)
                o["section"] = JsonString(t.section)
                val tags = ArrayList<String>()
                if (t.active) tags.add("active")
                if (t.done) tags.add("done")
                if (t.crit) tags.add("crit")
                if (t.milestone) tags.add("milestone")
                if (t.vert) tags.add("vert")
                if (tags.isNotEmpty()) o["tags"] = strings(tags)
                o["order"] = Json.integer(t.order)
                o["start"] = t.start?.let { JsonString(it) } ?: JsonNull
                o["end"] = t.end?.let { JsonString(it) } ?: JsonNull
                if (t.classes.isNotEmpty()) o["classes"] = strings(t.classes)
                t.click?.let { click ->
                    val x = LinkedHashMap<String, JsonValue>()
                    click.link?.let { x["link"] = JsonString(it) }
                    click.callback?.let { x["callback"] = JsonString(it) }
                    if (click.callback != null) x["callbackArgs"] = strings(click.callbackArgs)
                    o["click"] = JsonObject(x)
                }
                val s = schedule.tasks.getOrNull(k)
                if (s != null) {
                    o["startTime"] = time(s.start)
                    o["endTime"] = time(s.end)
                    if (!s.renderEnd.isNaN()) o["renderEndTime"] = time(s.renderEnd)
                }
                o["range"] = Fixtures.rangeJson(t.range)
                JsonObject(o)
            },
        )
        schedule.error?.let { members["scheduleError"] = JsonString(it) }
        m.diagramTitle?.let { members["diagramTitle"] = JsonString(it) }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.title?.let { members["title"] = JsonString(it) }
        if (m.themeVariables.isNotEmpty()) {
            members["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(members)
    }

    /** A time as `model.json` writes it: whole milliseconds, `"Invalid Date"`, or null for unset. */
    private fun time(t: Double): JsonValue = when {
        t == GanttSchedule.UNSET -> JsonNull
        t.isNaN() -> JsonString("Invalid Date")
        else -> JsonNumber(JsNumber.string(t))
    }

    override fun elementIds(model: DiagramModel): List<String> = GanttFamily.elementIds(model as GanttModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as GanttModel
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        compare("accTitle", optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        compare("accDescr", optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        compare("title", optional(db, "title"), m.diagramTitle?.ifEmpty { null }, c)
        compare("dateFormat", text(db, "dateFormat"), m.dateFormat, c)
        compare("axisFormat", text(db, "axisFormat"), m.axisFormat, c)
        compare("tickInterval", optional(db, "tickInterval"), m.tickInterval, c)
        compare("todayMarker", text(db, "todayMarker"), m.todayMarker, c)
        compare("weekday", text(db, "weekday"), m.weekday, c)
        compareList("includes", strings(db, "includes"), m.includes, c)
        compareList("excludes", strings(db, "excludes"), m.excludes, c)
        compare("inclusiveEndDates", bool(db, "inclusiveEndDates").toString(), m.inclusiveEndDates.toString(), c)
        compareList("sections", strings(db, "sections"), m.sections, c)
        val links = array(db, "links")
        if (links.size != m.links.size) c.bug("links: Mermaid has ${links.size}, merfolk ${m.links.size}")
        for (k in 0 until minOf(links.size, m.links.size)) {
            val d = links[k] as? JsonObject ?: continue
            compare("link $k id", text(d, "id"), m.links[k].first, c)
            compare("link $k url", text(d, "url"), m.links[k].second, c)
        }

        val schedule: GanttScheduleResult = GanttSchedule.schedule(m, NOW)
        val error = optional(db, "tasksError")
        if (error != null || schedule.error != null) {
            when {
                error == null -> c.bug("getTasks: Mermaid schedules the tasks, merfolk fails: ${schedule.error}")
                schedule.error == null -> c.bug("getTasks: Mermaid fails ($error), merfolk schedules the tasks")
                error.startsWith("Invalid date:") || error.startsWith("Failed to find") ->
                    compare("tasksError", error, schedule.error, c)
                !schedule.typeError -> c.bug("getTasks: Mermaid fails with a TypeError ($error), merfolk with '${schedule.error}'")
            }
            return
        }
        val tasks = array(db, "tasks")
        if (tasks.size != m.tasks.size) c.bug("tasks: Mermaid has ${tasks.size}, merfolk ${m.tasks.size}")
        for (k in 0 until minOf(tasks.size, m.tasks.size)) {
            val d = tasks[k] as? JsonObject ?: continue
            val t = m.tasks[k]
            val s = schedule.tasks[k]
            val at = "task $k (${t.elementId})"
            for (key in d.members.keys) {
                if (key !in TASK_KEYS) c.bug("$at: Mermaid recorded '$key', which merfolk does not model")
            }
            compare("$at id", optional(d, "id"), t.id, c)
            compare("$at task", text(d, "task"), t.label, c)
            compare("$at section", text(d, "section"), t.section, c)
            compare("$at order", number(d, "order"), t.order.toString(), c)
            for ((tag, ours) in listOf("active" to t.active, "done" to t.done, "crit" to t.crit, "milestone" to t.milestone, "vert" to t.vert)) {
                compare("$at $tag", bool(d, tag).toString(), ours.toString(), c)
            }
            compareList("$at classes", strings(d, "classes"), t.classes, c)
            compare("$at startTime", timeText(d, "startTime"), ours(s.start), c)
            compare("$at endTime", timeText(d, "endTime"), ours(s.end), c)
            compare("$at renderEndTime", timeText(d, "renderEndTime"), if (s.renderEnd.isNaN()) null else ours(s.renderEnd), c)
            compare("$at processed", bool(d, "processed").toString(), s.processed.toString(), c)
            compare("$at manualEndTime", bool(d, "manualEndTime").toString(), s.manualEndTime.toString(), c)
        }
    }

    private fun ours(t: Double): String? = when {
        t == GanttSchedule.UNSET -> null
        t.isNaN() -> "Invalid Date"
        else -> JsNumber.string(t)
    }

    private fun timeText(obj: JsonObject, key: String): String? = when (val v = obj.members[key]) {
        is JsonNumber -> v.token
        is JsonString -> v.value
        else -> null
    }

    private val TOP_KEYS = setOf(
        "accDescr", "accTitle", "axisFormat", "dateFormat", "diagramType", "excludes", "inclusiveEndDates", "includes", "links",
        "sections", "tasks", "tasksError", "tickInterval", "title", "todayMarker", "weekday",
    )
    private val TASK_KEYS = setOf(
        "active", "classes", "crit", "done", "endTime", "id", "manualEndTime", "milestone", "order", "processed", "renderEndTime",
        "section", "startTime", "task", "vert",
    )

    private fun strings(values: List<String>): JsonArray = JsonArray(values.map { JsonString(it) })

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    private fun text(obj: JsonObject, key: String): String = optional(obj, key) ?: ""

    private fun number(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonNumber)?.token

    private fun bool(obj: JsonObject, key: String): Boolean = (obj.members[key] as? JsonBool)?.value == true

    private fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    private fun strings(obj: JsonObject, key: String): List<String> = array(obj, key).map { (it as? JsonString)?.value?.let { s -> unencode(s) } ?: "" }

    private fun hasHtml(s: String?): Boolean = s != null && (s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0)

    private fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    private fun compareList(field: String, mermaid: List<String>, ours: List<String>, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${mermaid.map { show(it) }}, merfolk ${ours.map { show(it) }}"
        if (mermaid.any { hasHtml(it) } || ours.any { hasHtml(it) }) c.html(problem) else c.bug(problem)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
