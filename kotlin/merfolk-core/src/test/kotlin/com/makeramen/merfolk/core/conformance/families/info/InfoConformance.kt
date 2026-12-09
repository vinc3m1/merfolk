package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.InfoFamily
import com.makeramen.merfolk.core.InfoModel
import com.makeramen.merfolk.core.InfoScene
import com.makeramen.merfolk.core.JsNumber

// The info diagram family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with what tools/oracle/families.mjs records of Mermaid's info
// diagram: the database's version, the title and accessibility texts its Langium grammar read (which
// the database drops), and what its renderer drew. Port changes line by line to
// swift/Tests/MerfolkCoreTests/Conformance/Families/Info/InfoConformance.swift.

internal object InfoConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = InfoFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as InfoModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("info")
        members["version"] = JsonString(m.version)
        members["elementId"] = JsonString(m.elementId)
        members["range"] = Fixtures.rangeJson(m.range)
        if (m.showInfo) members["showInfo"] = JsonBool(true)
        m.title?.let { members["title"] = JsonString(it) }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = InfoFamily.elementIds(model as InfoModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as InfoModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("version", x.optional(db, "version"), m.version, c)
        val parsed = db.members["parsed"] as? JsonObject ?: JsonObject(emptyMap())
        for (key in parsed.members.keys.sorted()) {
            if (key !in PARSED_KEYS) c.bug("Mermaid's grammar read '$key', which merfolk does not model")
        }
        x.compare("parsed title", x.optional(parsed, "title"), m.title, c)
        x.compare("parsed accTitle", x.optional(parsed, "accTitle"), m.accTitle, c)
        x.compare("parsed accDescr", x.optional(parsed, "accDescr"), m.accDescr, c)
        val drawn = db.members["drawn"] as? JsonObject
        if (drawn == null) c.bug("Mermaid recorded no drawing") else compareDrawn(drawn, m, c)
    }

    /** What Mermaid's renderer drew, against the constants merfolk's scene draws with as authored. */
    private fun compareDrawn(d: JsonObject, m: InfoModel, c: MermaidOracle.Comparison) {
        val x = Conformance
        val error = x.optional(d, "error")
        if (error != null) {
            c.bug("Mermaid's renderer failed ($error)")
            return
        }
        x.compare("drawn text", x.text(d, "text"), InfoScene.text(m), c)
        x.compare("drawn x", x.text(d, "x"), JsNumber.string(InfoScene.TEXT_X), c)
        x.compare("drawn y", x.text(d, "y"), JsNumber.string(InfoScene.BASELINE), c)
        x.compare("drawn font-size", x.text(d, "fontSize"), JsNumber.string(InfoScene.SIZE), c)
        x.compare("drawn anchor", x.text(d, "anchor"), "middle", c)
        x.compare("drawn max-width", x.text(d, "maxWidth"), JsNumber.string(InfoScene.WIDTH) + "px", c)
    }

    private val TOP_KEYS = setOf("diagramType", "drawn", "parsed", "version")
    private val PARSED_KEYS = setOf("accDescr", "accTitle", "title")
}
