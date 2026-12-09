package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.ErFamily
import com.makeramen.merfolk.core.ErModel
import com.makeramen.merfolk.core.ErSettings
import com.makeramen.merfolk.core.DiagramFamily

// The er family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its element
// ids, and the comparison with Mermaid's ErDB as tools/oracle/families.mjs records it (entities,
// attributes, keys, comments, relationships, cardinalities, identifying or not, aliases, subgraphs,
// classDefs). Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Er/ErConformance.swift.

internal object ErConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = ErFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as ErModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("er")
        members["direction"] = JsonString(m.direction.name)
        members["entities"] = JsonArray(
            m.entities.map { e ->
                val o = LinkedHashMap<String, JsonValue>()
                o["name"] = JsonString(e.name)
                o["elementId"] = JsonString(e.elementId)
                e.alias?.let { o["alias"] = JsonString(it) }
                o["attributes"] = JsonArray(
                    e.attributes.map { a ->
                        val x = LinkedHashMap<String, JsonValue>()
                        x["type"] = JsonString(a.type)
                        x["name"] = JsonString(a.name)
                        if (a.keys.isNotEmpty()) x["keys"] = strings(a.keys)
                        if (a.comment.isNotEmpty()) x["comment"] = JsonString(a.comment)
                        JsonObject(x)
                    },
                )
                if (e.classes.isNotEmpty()) o["classes"] = strings(e.classes)
                if (e.styles.isNotEmpty()) o["styles"] = strings(e.styles)
                o["range"] = Fixtures.rangeJson(e.range)
                JsonObject(o)
            },
        )
        members["relationships"] = JsonArray(
            m.relationships.map { r ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(r.elementId)
                o["entityA"] = JsonString(r.entityA)
                o["entityB"] = JsonString(r.entityB)
                o["role"] = JsonString(r.role)
                o["cardA"] = JsonString(r.cardA.name)
                o["cardB"] = JsonString(r.cardB.name)
                o["identifying"] = JsonBool(r.identifying)
                o["range"] = Fixtures.rangeJson(r.range)
                JsonObject(o)
            },
        )
        if (m.subgraphs.isNotEmpty()) {
            members["subgraphs"] = JsonArray(
                m.subgraphs.map { s ->
                    val o = LinkedHashMap<String, JsonValue>()
                    o["id"] = JsonString(s.id)
                    o["elementId"] = JsonString(s.elementId)
                    o["title"] = JsonString(s.title)
                    o["members"] = strings(s.members)
                    o["direction"] = s.direction?.let { JsonString(it.name) } ?: JsonNull
                    if (s.classes.isNotEmpty()) o["classes"] = strings(s.classes)
                    if (s.styles.isNotEmpty()) o["styles"] = strings(s.styles)
                    o["range"] = Fixtures.rangeJson(s.range)
                    JsonObject(o)
                },
            )
        }
        if (m.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                m.classDefs.map { d ->
                    JsonObject(mapOf("id" to JsonString(d.id), "styles" to strings(d.styles), "textStyles" to strings(d.textStyles)))
                },
            )
        }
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
        val st = m.settings
        if (st != ErSettings.DEFAULT) {
            // The `er:` settings, when the source sets any: the three box sizes, and each spacing set.
            val settings = LinkedHashMap<String, JsonValue>()
            settings["diagramPadding"] = Conformance.number(st.diagramPadding)
            settings["entityPadding"] = Conformance.number(st.entityPadding)
            settings["minEntityWidth"] = Conformance.number(st.minEntityWidth)
            st.nodeSpacing?.let { settings["nodeSpacing"] = Conformance.number(it) }
            st.rankSpacing?.let { settings["rankSpacing"] = Conformance.number(it) }
            members["settings"] = JsonObject(settings)
        }
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = ErFamily.elementIds(model as ErModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as ErModel
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        compare("direction", text(db, "direction"), m.direction.name, c)
        compare("accTitle", optional(db, "accTitle"), m.accTitle, c)
        compare("accDescr", optional(db, "accDescr"), m.accDescr, c)
        // The ER grammar has no `title` statement; the frontmatter title is not in Mermaid's database.
        compare("title", optional(db, "title"), null, c)

        val entities = array(db, "entities")
        if (entities.size != m.entities.size) c.bug("entities: Mermaid has ${entities.size}, merfolk ${m.entities.size}")
        for (k in 0 until minOf(entities.size, m.entities.size)) {
            val d = entities[k] as? JsonObject ?: continue
            val e = m.entities[k]
            val at = "entity ${e.name}"
            for (key in d.members.keys) {
                if (key !in ENTITY_KEYS) c.bug("$at: Mermaid recorded '$key', which merfolk does not model")
            }
            compare("$at name", text(d, "name"), e.name, c)
            compare("$at label", text(d, "label"), e.name, c)
            compare("$at labelType", text(d, "labelType"), "markdown", c)
            compare("$at alias", text(d, "alias"), e.alias ?: "", c)
            compareList("$at cssClasses", strings(d, "cssClasses"), listOf("default") + e.classes, c)
            compareList("$at cssStyles", strings(d, "cssStyles"), e.styles, c)
            val attributes = array(d, "attributes")
            if (attributes.size != e.attributes.size) c.bug("$at: Mermaid has ${attributes.size} attributes, merfolk ${e.attributes.size}")
            for (a in 0 until minOf(attributes.size, e.attributes.size)) {
                val da = attributes[a] as? JsonObject ?: continue
                val ea = e.attributes[a]
                compare("$at attribute $a type", text(da, "type"), ea.type, c)
                compare("$at attribute $a name", text(da, "name"), ea.name, c)
                compareList("$at attribute $a keys", strings(da, "keys"), ea.keys, c)
                compare("$at attribute $a comment", text(da, "comment"), ea.comment, c)
            }
        }

        val relationships = array(db, "relationships")
        if (relationships.size != m.relationships.size) c.bug("relationships: Mermaid has ${relationships.size}, merfolk ${m.relationships.size}")
        for (k in 0 until minOf(relationships.size, m.relationships.size)) {
            val d = relationships[k] as? JsonObject ?: continue
            val r = m.relationships[k]
            val at = "relationship $k"
            compare("$at entityA", text(d, "entityA"), r.entityA, c)
            compare("$at entityB", text(d, "entityB"), r.entityB, c)
            compare("$at roleA", text(d, "roleA"), r.role, c)
            compare("$at cardA", text(d, "cardA"), r.cardA.name, c)
            compare("$at cardB", text(d, "cardB"), r.cardB.name, c)
            compare("$at relType", text(d, "relType"), if (r.identifying) "IDENTIFYING" else "NON_IDENTIFYING", c)
        }

        val subgraphs = array(db, "subgraphs")
        if (subgraphs.size != m.subgraphs.size) c.bug("subgraphs: Mermaid has ${subgraphs.size}, merfolk ${m.subgraphs.size}")
        for (k in 0 until minOf(subgraphs.size, m.subgraphs.size)) {
            val d = subgraphs[k] as? JsonObject ?: continue
            val s = m.subgraphs[k]
            val at = "subgraph ${s.id}"
            compare("$at id", text(d, "id"), s.id, c)
            compare("$at title", text(d, "title"), s.title, c)
            compare("$at labelType", text(d, "labelType"), "markdown", c)
            compare("$at dir", optional(d, "dir"), s.direction?.name, c)
            compareList("$at nodes", strings(d, "nodes"), s.members, c)
            compareList("$at classes", strings(d, "classes"), s.classes, c)
            compareList("$at cssStyles", strings(d, "cssStyles"), s.styles, c)
        }

        val classDefs = array(db, "classDefs")
        if (classDefs.size != m.classDefs.size) c.bug("classDefs: Mermaid has ${classDefs.size}, merfolk ${m.classDefs.size}")
        for (k in 0 until minOf(classDefs.size, m.classDefs.size)) {
            val d = classDefs[k] as? JsonObject ?: continue
            val def = m.classDefs[k]
            compare("classDef $k id", text(d, "id"), def.id, c)
            compareList("classDef ${def.id} styles", strings(d, "styles"), def.styles, c)
            compareList("classDef ${def.id} textStyles", strings(d, "textStyles"), def.textStyles, c)
        }
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "classDefs", "diagramType", "direction", "entities", "relationships", "subgraphs", "title")
    private val ENTITY_KEYS = setOf("alias", "attributes", "cssClasses", "cssStyles", "label", "labelType", "name")

    private fun strings(values: List<String>): JsonArray = JsonArray(values.map { JsonString(it) })

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does for names. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    private fun text(obj: JsonObject, key: String): String = optional(obj, key) ?: ""

    private fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    private fun strings(obj: JsonObject, key: String): List<String> = array(obj, key).map { (it as? JsonString)?.value?.let { s -> unencode(s) } ?: "" }

    private fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        c.string("$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}", mermaid, ours)
    }

    private fun compareList(field: String, mermaid: List<String>, ours: List<String>, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        c.strings("$field: Mermaid ${mermaid.map { show(it) }}, merfolk ${ours.map { show(it) }}", mermaid, ours)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
