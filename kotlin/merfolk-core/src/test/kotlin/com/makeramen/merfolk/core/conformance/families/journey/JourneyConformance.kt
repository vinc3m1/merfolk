package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JourneyFamily
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.JourneySettings
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The user journey family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's journey database as tools/oracle/families.mjs
// records it (sections, tasks with their section, score and people, actors, title, accessibility).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Journey/JourneyConformance.swift.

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
        val s = m.settings
        if (s != JourneySettings.DEFAULT) {
            // The `journey:` settings, when the source sets any: every one, the title's colour when it has one.
            val settings = LinkedHashMap<String, JsonValue>()
            settings["diagramMarginX"] = Conformance.number(s.diagramMarginX)
            settings["diagramMarginY"] = Conformance.number(s.diagramMarginY)
            settings["leftMargin"] = Conformance.number(s.leftMargin)
            settings["maxLabelWidth"] = Conformance.number(s.maxLabelWidth)
            settings["width"] = Conformance.number(s.width)
            settings["height"] = Conformance.number(s.height)
            settings["boxTextMargin"] = Conformance.number(s.boxTextMargin)
            settings["taskMargin"] = Conformance.number(s.taskMargin)
            settings["taskFontSize"] = Conformance.number(s.taskFontSize)
            settings["textPlacement"] = JsonString(s.textPlacement)
            settings["titleFontSize"] = Conformance.number(s.titleFontSize)
            s.titleColor?.let { settings["titleColor"] = JsonString(it.hex()) }
            members["settings"] = JsonObject(settings)
        }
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
