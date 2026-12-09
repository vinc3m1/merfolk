package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.IshikawaFamily
import com.makeramen.merfolk.core.IshikawaModel

// The Ishikawa family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's IshikawaDB as tools/oracle/families.mjs records it
// (each node's text and parent in preorder, and the title the DB sets to the effect's text). Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Ishikawa/IshikawaConformance.swift.

internal object IshikawaConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = IshikawaFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as IshikawaModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("ishikawa")
        members["nodes"] = JsonArray(
            m.nodes.map { n ->
                val o = LinkedHashMap<String, JsonValue>()
                o["index"] = JsonNumber(n.index.toString())
                o["elementId"] = JsonString(n.elementId)
                o["label"] = JsonString(n.label)
                o["level"] = JsonNumber(n.level.toString())
                o["parent"] = n.parent?.let { JsonNumber(it.toString()) } ?: JsonNull
                o["range"] = Fixtures.rangeJson(n.range)
                JsonObject(o)
            },
        )
        m.title?.let { members["title"] = JsonString(it) }
        if (m.diagramPadding != 20.0) members["diagramPadding"] = Json.decimalOrNull(m.diagramPadding)
        if (m.themeVariables.isNotEmpty()) {
            members["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = IshikawaFamily.elementIds(model as IshikawaModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as IshikawaModel
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        val nodes = array(db, "nodes")
        if (nodes.size != m.nodes.size) c.bug("nodes: Mermaid has ${nodes.size}, merfolk ${m.nodes.size}")
        for (k in 0 until minOf(nodes.size, m.nodes.size)) {
            val d = nodes[k] as? JsonObject ?: continue
            val n = m.nodes[k]
            val at = "node ${n.index}"
            for (key in d.members.keys) {
                if (key !in NODE_KEYS) c.bug("$at: Mermaid recorded '$key', which merfolk does not model")
            }
            compare("$at text", text(d, "text"), n.label, c)
            compare("$at parent", number(d, "parent"), n.parent?.toString(), c)
        }
        // IshikawaDB sets the diagram title to the effect's text (sanitized once more).
        compare("title", optional(db, "title"), m.effect?.label, c)
    }

    private val TOP_KEYS = setOf("diagramType", "nodes", "title")
    private val NODE_KEYS = setOf("parent", "text")

    /** Mermaid's entity placeholders turned back into the source's `#name;`, as the projection does. */
    private fun unencode(s: String): String = s.replace("ﬂ°°", "#").replace("ﬂ°", "#").replace("¶ß", ";")

    private fun optional(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonString)?.value?.let { unencode(it) }

    private fun text(obj: JsonObject, key: String): String = optional(obj, key) ?: ""

    private fun number(obj: JsonObject, key: String): String? = (obj.members[key] as? JsonNumber)?.token

    private fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    private fun hasHtml(s: String?): Boolean = s != null && (s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0)

    private fun compare(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid == ours) return
        val problem = "$field: Mermaid ${show(mermaid)}, merfolk ${show(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    private fun show(s: String?): String = if (s == null) "null" else Json.write(JsonString(s)).removeSuffix("\n")
}
