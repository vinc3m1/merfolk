package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.RequirementFamily
import com.makeramen.merfolk.core.RequirementModel
import com.makeramen.merfolk.core.DiagramFamily

// The requirement diagram family's conformance hooks (see FamilyConformance.kt): its `model.json`
// model, its element ids, and the comparison with Mermaid's RequirementDB as tools/oracle/families.mjs
// records it (requirements, elements, relationships, classDefs, direction, accessibility). Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Requirement/RequirementConformance.swift.

internal object RequirementConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = RequirementFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as RequirementModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("requirement")
        members["direction"] = JsonString(m.direction.name)
        members["requirements"] = JsonArray(
            m.requirements.map { r ->
                val o = LinkedHashMap<String, JsonValue>()
                o["name"] = JsonString(r.name)
                o["elementId"] = JsonString(r.elementId)
                o["type"] = JsonString(r.type)
                if (r.requirementId.isNotEmpty()) o["requirementId"] = JsonString(r.requirementId)
                if (r.text.isNotEmpty()) o["text"] = JsonString(r.text)
                if (r.risk.isNotEmpty()) o["risk"] = JsonString(r.risk)
                if (r.verifyMethod.isNotEmpty()) o["verifyMethod"] = JsonString(r.verifyMethod)
                o["classes"] = JsonArray(r.classes.map { JsonString(it) })
                if (r.styles.isNotEmpty()) o["styles"] = JsonArray(r.styles.map { JsonString(it) })
                o["range"] = Fixtures.rangeJson(r.range)
                JsonObject(o)
            },
        )
        members["elements"] = JsonArray(
            m.elements.map { e ->
                val o = LinkedHashMap<String, JsonValue>()
                o["name"] = JsonString(e.name)
                o["elementId"] = JsonString(e.elementId)
                if (e.type.isNotEmpty()) o["type"] = JsonString(e.type)
                if (e.docRef.isNotEmpty()) o["docRef"] = JsonString(e.docRef)
                o["classes"] = JsonArray(e.classes.map { JsonString(it) })
                if (e.styles.isNotEmpty()) o["styles"] = JsonArray(e.styles.map { JsonString(it) })
                o["range"] = Fixtures.rangeJson(e.range)
                JsonObject(o)
            },
        )
        members["relationships"] = JsonArray(
            m.relationships.map { r ->
                JsonObject(
                    linkedMapOf(
                        "elementId" to JsonString(r.elementId),
                        "type" to JsonString(r.type),
                        "source" to JsonString(r.source),
                        "target" to JsonString(r.target),
                        "range" to Fixtures.rangeJson(r.range),
                    ),
                )
            },
        )
        if (m.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                m.classDefs.map { c ->
                    JsonObject(
                        linkedMapOf(
                            "id" to JsonString(c.id),
                            "styles" to JsonArray(c.styles.map { JsonString(it) }),
                            "textStyles" to JsonArray(c.textStyles.map { JsonString(it) }),
                        ),
                    )
                },
            )
        }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.title?.let { members["title"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = RequirementFamily.elementIds(model as RequirementModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as RequirementModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("direction", x.optional(db, "direction"), m.direction.name, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle?.ifEmpty { null }, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr?.ifEmpty { null }, c)
        val reqs = x.array(db, "requirements")
        if (reqs.size != m.requirements.size) c.bug("requirements: Mermaid has ${reqs.size}, merfolk ${m.requirements.size}")
        for (k in 0 until minOf(reqs.size, m.requirements.size)) {
            val d = reqs[k] as? JsonObject ?: continue
            val r = m.requirements[k]
            val at = "requirement $k"
            x.compare("$at name", x.text(d, "name"), r.name, c)
            x.compare("$at type", x.text(d, "type"), r.type, c)
            x.compare("$at requirementId", x.text(d, "requirementId"), r.requirementId, c)
            x.compare("$at text", x.text(d, "text"), r.text, c)
            x.compare("$at risk", x.text(d, "risk"), r.risk, c)
            x.compare("$at verifyMethod", x.text(d, "verifyMethod"), r.verifyMethod, c)
            x.compareList("$at classes", x.strings(d, "classes"), r.classes, c)
            x.compareList("$at cssStyles", x.strings(d, "cssStyles"), r.styles, c)
        }
        val els = x.array(db, "elements")
        if (els.size != m.elements.size) c.bug("elements: Mermaid has ${els.size}, merfolk ${m.elements.size}")
        for (k in 0 until minOf(els.size, m.elements.size)) {
            val d = els[k] as? JsonObject ?: continue
            val e = m.elements[k]
            val at = "element $k"
            x.compare("$at name", x.text(d, "name"), e.name, c)
            x.compare("$at type", x.text(d, "type"), e.type, c)
            x.compare("$at docRef", x.text(d, "docRef"), e.docRef, c)
            x.compareList("$at classes", x.strings(d, "classes"), e.classes, c)
            x.compareList("$at cssStyles", x.strings(d, "cssStyles"), e.styles, c)
        }
        val rels = x.array(db, "relations")
        if (rels.size != m.relationships.size) c.bug("relations: Mermaid has ${rels.size}, merfolk ${m.relationships.size}")
        for (k in 0 until minOf(rels.size, m.relationships.size)) {
            val d = rels[k] as? JsonObject ?: continue
            val r = m.relationships[k]
            val at = "relation $k"
            x.compare("$at type", x.text(d, "type"), r.type, c)
            x.compare("$at src", x.text(d, "src"), r.source, c)
            x.compare("$at dst", x.text(d, "dst"), r.target, c)
        }
        val defs = x.array(db, "classDefs")
        if (defs.size != m.classDefs.size) c.bug("classDefs: Mermaid has ${defs.size}, merfolk ${m.classDefs.size}")
        for (k in 0 until minOf(defs.size, m.classDefs.size)) {
            val d = defs[k] as? JsonObject ?: continue
            val def = m.classDefs[k]
            x.compare("classDef $k id", x.text(d, "id"), def.id, c)
            x.compareList("classDef ${def.id} styles", x.strings(d, "styles"), def.styles, c)
            x.compareList("classDef ${def.id} textStyles", x.strings(d, "textStyles"), def.textStyles, c)
        }
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "classDefs", "diagramType", "direction", "elements", "relations", "requirements", "title")
}
