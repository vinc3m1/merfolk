package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.C4Family
import com.makeramen.merfolk.core.C4Field
import com.makeramen.merfolk.core.C4Model
import com.makeramen.merfolk.core.C4Settings
import com.makeramen.merfolk.core.C4ValueForm
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The C4 diagram family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's C4 database as tools/oracle/families.mjs records it
// (every element, boundary and relationship key by key, the title, accDescr, the C4 type and the row
// counts). Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/C4/C4Conformance.swift.

internal object C4Conformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = C4Family

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as C4Model
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("c4")
        members["c4Type"] = JsonString(m.c4Type)
        m.title?.let { members["title"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        members["shapeInRow"] = Conformance.number(m.shapeInRow)
        members["boundaryInRow"] = Conformance.number(m.boundaryInRow)
        members["elements"] = JsonArray(m.elements.map { record(it.elementId, it.fields, Fixtures.rangeJson(it.range)) })
        members["boundaries"] = JsonArray(m.boundaries.map { record(it.elementId, it.fields, Fixtures.rangeJson(it.range)) })
        members["rels"] = JsonArray(m.rels.map { record(it.elementId, it.fields, Fixtures.rangeJson(it.range)) })
        val s = m.settings
        val d = com.makeramen.merfolk.core.C4Model("C4Context", emptyList(), emptyList(), emptyList()).settings
        if (s != d) {
            val settings = linkedMapOf<String, JsonValue>(
                "diagramMarginX" to Conformance.number(s.diagramMarginX), "diagramMarginY" to Conformance.number(s.diagramMarginY),
                "shapeMargin" to Conformance.number(s.shapeMargin), "shapePadding" to Conformance.number(s.shapePadding),
                "width" to Conformance.number(s.width), "height" to Conformance.number(s.height),
                "nextLinePaddingX" to Conformance.number(s.nextLinePaddingX), "wrap" to JsonBool(s.wrap),
            )
            // The per-type colours set, by config key.
            val colors = LinkedHashMap<String, JsonValue>()
            for (k in C4Settings.ELEMENT_TYPES.indices) {
                val type = C4Settings.ELEMENT_TYPES[k]
                s.color(type, false)?.let { colors[type + "_bg_color"] = JsonString(it.hex()) }
                s.color(type, true)?.let { colors[type + "_border_color"] = JsonString(it.hex()) }
            }
            if (colors.isNotEmpty()) settings["colors"] = JsonObject(colors)
            members["settings"] = JsonObject(settings)
        }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun record(id: String, fields: List<C4Field>, range: JsonValue): JsonValue {
        val o = LinkedHashMap<String, JsonValue>()
        o["elementId"] = JsonString(id)
        o["fields"] = fieldsJson(fields)
        o["range"] = range
        return JsonObject(o)
    }

    /** [fields] as the projection writes the object: a value per key, `{text}` and `{key: value}` as objects; false left out. */
    private fun fieldsJson(fields: List<C4Field>): JsonObject {
        val o = LinkedHashMap<String, JsonValue>()
        for (f in fields) {
            val v = f.value
            val json: JsonValue = when (v.form) {
                C4ValueForm.STRING -> JsonString(v.text)
                C4ValueForm.TEXT -> JsonObject(mapOf("text" to JsonString(v.text)))
                C4ValueForm.OBJECT -> JsonObject(mapOf(v.key to JsonString(v.text)))
                C4ValueForm.TEXT_OBJECT -> JsonObject(mapOf("text" to JsonObject(mapOf(v.key to JsonString(v.text)))))
                C4ValueForm.NUMBER -> if (v.number.isNaN() || v.number.isInfinite()) JsonString(JsNumber.string(v.number)) else JsonNumber(JsNumber.string(v.number))
                C4ValueForm.BOOLEAN -> {
                    if (v.text != "true") continue
                    JsonBool(true)
                }
            }
            o[f.name] = json
        }
        return JsonObject(o)
    }

    override fun elementIds(model: DiagramModel): List<String> = C4Family.elementIds(model as C4Model)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as C4Model
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("c4Type", x.optional(db, "c4Type"), m.c4Type, c)
        x.compare("title", x.optional(db, "title"), m.title?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        x.compare("c4ShapeInRow", x.numberText(db, "c4ShapeInRow"), JsNumber.string(m.shapeInRow), c)
        x.compare("c4BoundaryInRow", x.numberText(db, "c4BoundaryInRow"), JsNumber.string(m.boundaryInRow), c)
        compareRecords("shapes", x.array(db, "shapes"), m.elements.map { it.fields }, c)
        compareRecords("boundaries", x.array(db, "boundaries"), m.boundaries.map { it.fields }, c)
        compareRecords("rels", x.array(db, "rels"), m.rels.map { it.fields }, c)
    }

    private fun compareRecords(what: String, recorded: List<JsonValue>, ours: List<List<C4Field>>, c: MermaidOracle.Comparison) {
        if (recorded.size != ours.size) c.bug("$what: Mermaid has ${recorded.size}, merfolk ${ours.size}")
        for (k in 0 until minOf(recorded.size, ours.size)) {
            compareJson("$what $k", unencode(recorded[k]), fieldsJson(ours[k]), c)
        }
    }

    /** A structural comparison: each difference by its path; two strings as `Conformance.compare` compares them. */
    private fun compareJson(at: String, mermaid: JsonValue?, ours: JsonValue?, c: MermaidOracle.Comparison) {
        if (mermaid is JsonObject && ours is JsonObject) {
            val keys = (mermaid.members.keys + ours.members.keys).sorted()
            for (key in keys) compareJson("$at.$key", mermaid.members[key], ours.members[key], c)
            return
        }
        if (mermaid == ours) return
        if (mermaid is JsonString && ours is JsonString) {
            Conformance.compare(at, mermaid.value, ours.value, c)
            return
        }
        c.bug("$at: Mermaid ${show(mermaid)}, merfolk ${show(ours)}")
    }

    private fun show(v: JsonValue?): String = if (v == null) "nothing" else Json.write(v).removeSuffix("\n").replace("\n", " ")

    /** Mermaid's entity placeholders turned back into `#name;` in every string and key. */
    private fun unencode(v: JsonValue): JsonValue = when (v) {
        is JsonString -> JsonString(unencode(v.value))
        is JsonArray -> JsonArray(v.items.map { unencode(it) })
        is JsonObject -> {
            val o = LinkedHashMap<String, JsonValue>()
            for ((k, value) in v.members) o[unencode(k)] = unencode(value)
            JsonObject(o)
        }
        else -> v
    }

    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private val TOP_KEYS = setOf("accDescr", "boundaries", "c4BoundaryInRow", "c4ShapeInRow", "c4Type", "diagramType", "rels", "shapes", "title")
}
