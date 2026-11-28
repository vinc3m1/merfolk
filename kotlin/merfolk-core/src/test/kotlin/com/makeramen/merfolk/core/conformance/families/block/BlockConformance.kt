package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.BlockFamily
import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.BlockNode
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The block diagram family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's block database as tools/oracle/families.mjs records
// it (every block in the database's order with its children, the edges, the classDefs). Mermaid's
// made-up ids are `generated-<k>` in the recording; merfolk's (`id-<n>`) are renamed the same way, in
// the order their blocks are in the database.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Block/BlockConformance.swift.

internal object BlockConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = BlockFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as BlockModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("block")
        members["nodes"] = JsonArray(m.nodes.map { node(it) })
        members["database"] = JsonArray(m.database.map { JsonNumber(it.toString()) })
        members["edges"] = JsonArray(
            m.edges.map { e ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(e.elementId)
                o["id"] = JsonString(e.id)
                o["start"] = e.start?.let { JsonString(it) } ?: JsonNull
                o["end"] = e.end?.let { JsonString(it) } ?: JsonNull
                if (e.label.isNotEmpty()) o["label"] = JsonString(e.label)
                o["arrowStart"] = JsonString(e.arrowStart.mermaidName)
                o["arrowEnd"] = JsonString(e.arrowEnd.mermaidName)
                if (e.thick) o["thick"] = JsonBool(true)
                if (e.dotted) o["dotted"] = JsonBool(true)
                e.directions?.let { d -> o["directions"] = JsonArray(d.map { JsonString(it) }) }
                o["range"] = Fixtures.rangeJson(e.range)
                JsonObject(o)
            },
        )
        if (m.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                m.classDefs.map { d ->
                    JsonObject(
                        linkedMapOf(
                            "id" to JsonString(d.id),
                            "styles" to JsonArray(d.styles.map { JsonString(it) }),
                            "textStyles" to JsonArray(d.textStyles.map { JsonString(it) }),
                        ),
                    )
                },
            )
        }
        m.padding?.let { members["padding"] = Conformance.number(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun node(b: BlockNode): JsonValue {
        val o = LinkedHashMap<String, JsonValue>()
        o["elementId"] = JsonString(b.elementId)
        o["id"] = b.id?.let { JsonString(it) } ?: JsonNull
        o["type"] = b.type?.let { JsonString(it.mermaidName) } ?: JsonNull
        o["label"] = b.label?.let { JsonString(it) } ?: JsonNull
        b.widthInColumns?.let { o["widthInColumns"] = Conformance.number(it) }
        b.columns?.let { o["columns"] = Conformance.number(it) }
        b.spaceCount?.let { o["spaceCount"] = Conformance.number(it) }
        b.directions?.let { d -> o["directions"] = JsonArray(d.map { JsonString(it) }) }
        b.classes?.let { c -> o["classes"] = JsonArray(c.map { JsonString(it) }) }
        b.styles?.let { s -> o["styles"] = JsonArray(s.map { JsonString(it) }) }
        b.colorIndex?.let { o["colorIndex"] = JsonNumber(it.toString()) }
        if (b.children.isNotEmpty()) o["children"] = JsonArray(b.children.map { JsonNumber(it.toString()) })
        if (b.generated) o["generated"] = JsonBool(true)
        o["range"] = Fixtures.rangeJson(b.range)
        return JsonObject(o)
    }

    override fun elementIds(model: DiagramModel): List<String> = BlockFamily.elementIds(model as BlockModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as BlockModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        // merfolk's made-up ids, `generated-<k>` by the database order of the blocks that have them.
        val names = HashMap<String, String>()
        for (i in m.database) {
            val b = m.nodes[i]
            val id = b.id ?: continue
            if (!b.generated) continue
            val base = GENERATED.find(id)?.value ?: continue
            if (!names.containsKey(base)) names[base] = "generated-" + (names.size + 1)
        }
        fun rename(s: String?): String? = s?.let { GENERATED.replace(it) { r -> names[r.value] ?: r.value } }

        val blocks = x.array(db, "blocks")
        if (blocks.size != m.database.size) c.bug("blocks: Mermaid has ${blocks.size}, merfolk ${m.database.size}")
        for (k in 0 until minOf(blocks.size, m.database.size)) {
            val d = blocks[k] as? JsonObject ?: continue
            val b = m.nodes[m.database[k]]
            val at = "block $k"
            x.compare("$at id", x.optional(d, "id"), rename(b.id), c)
            x.compare("$at type", x.optional(d, "type"), b.type?.mermaidName, c)
            x.compare("$at label", x.optional(d, "label"), rename(b.label), c)
            x.compare("$at widthInColumns", numberOrNull(d, "widthInColumns"), b.widthInColumns?.let { JsNumber.string(it) }, c)
            x.compare("$at columns", numberOrNull(d, "columns"), b.columns?.let { JsNumber.string(it) }, c)
            x.compare("$at width", numberOrNull(d, "width"), b.spaceCount?.let { JsNumber.string(it) }, c)
            x.compare("$at colorIndex", numberOrNull(d, "colorIndex"), b.colorIndex?.toString(), c)
            x.compareList("$at directions", x.strings(d, "directions"), b.directions ?: emptyList(), c)
            x.compareList("$at classes", x.strings(d, "classes"), b.classes ?: emptyList(), c)
            x.compareList("$at styles", x.strings(d, "styles"), b.styles ?: emptyList(), c)
            val children = x.array(d, "children").map { (it as? JsonString)?.value }
            val ours = b.children.map { rename(m.nodes[it].id) }
            if (children != ours) c.bug("$at children: Mermaid $children, merfolk $ours")
        }
        val edges = x.array(db, "edges")
        if (edges.size != m.edges.size) c.bug("edges: Mermaid has ${edges.size}, merfolk ${m.edges.size}")
        for (k in 0 until minOf(edges.size, m.edges.size)) {
            val d = edges[k] as? JsonObject ?: continue
            val e = m.edges[k]
            val at = "edge $k"
            x.compare("$at id", x.optional(d, "id"), rename(e.id), c)
            x.compare("$at start", x.optional(d, "start"), rename(e.start), c)
            x.compare("$at end", x.optional(d, "end"), rename(e.end), c)
            x.compare("$at label", x.text(d, "label"), e.label, c)
            x.compare("$at arrowTypeStart", x.text(d, "arrowTypeStart"), e.arrowStart.mermaidName, c)
            x.compare("$at arrowTypeEnd", x.text(d, "arrowTypeEnd"), e.arrowEnd.mermaidName, c)
            x.compare("$at thickness", x.text(d, "thickness"), if (e.thick) "thick" else "normal", c)
            x.compare("$at pattern", x.text(d, "pattern"), if (e.dotted) "dotted" else "solid", c)
            x.compareList("$at directions", x.strings(d, "directions"), e.directions ?: emptyList(), c)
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

    /** A recorded number as JavaScript writes it, or null when it is not there. */
    private fun numberOrNull(d: JsonObject, key: String): String? = if (d.members[key] == null) null else Conformance.numberText(d, key)

    private val GENERATED = Regex("id-\\d+")

    private val TOP_KEYS = setOf("accDescr", "accTitle", "blocks", "classDefs", "diagramType", "edges", "title")
}
