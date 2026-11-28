package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.MindmapFamily
import com.makeramen.merfolk.core.MindmapModel
import com.makeramen.merfolk.core.DiagramFamily

// The mindmap family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's MindmapDB as tools/oracle/families.mjs records it
// (each node's counter id, id, description, type, level, parent, section, icon and class). Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Mindmap/MindmapConformance.swift.

internal object MindmapConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = MindmapFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as MindmapModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("mindmap")
        members["nodes"] = JsonArray(
            m.nodes.map { n ->
                val o = LinkedHashMap<String, JsonValue>()
                o["index"] = JsonNumber(n.index.toString())
                o["id"] = JsonString(n.id)
                o["elementId"] = JsonString(n.elementId)
                o["label"] = JsonString(n.label)
                if (n.text != n.label) o["text"] = JsonString(n.text)
                if (n.spans.isNotEmpty()) o["spans"] = JsonArray(n.spans.map { SceneJson.span(it) })
                o["shape"] = JsonString(n.shape.name.lowercase().replace('_', '-'))
                o["level"] = JsonNumber(n.level.toString())
                o["parent"] = n.parent?.let { JsonNumber(it.toString()) } ?: JsonNull
                o["section"] = n.section?.let { JsonNumber(it.toString()) } ?: JsonNull
                n.icon?.let { o["icon"] = JsonString(it) }
                n.cssClass?.let { o["class"] = JsonString(it) }
                o["range"] = Fixtures.rangeJson(n.range)
                JsonObject(o)
            },
        )
        m.title?.let { members["title"] = JsonString(it) }
        if (m.maxNodeWidth != 200.0) members["maxNodeWidth"] = Json.decimalOrNull(m.maxNodeWidth)
        if (m.colorByDepth) members["colorByDepth"] = JsonBool(true)
        if (m.themeVariables.isNotEmpty()) {
            members["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = MindmapFamily.elementIds(model as MindmapModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as MindmapModel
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
            compare("$at id", number(d, "id"), n.index.toString(), c)
            compare("$at nodeId", text(d, "nodeId"), n.id, c)
            compare("$at descr", text(d, "descr"), n.label, c)
            compare("$at type", text(d, "type"), n.shape.name, c)
            compare("$at level", number(d, "level"), n.level.toString(), c)
            compare("$at parent", number(d, "parent"), n.parent?.toString(), c)
            compare("$at section", number(d, "section"), n.section?.toString(), c)
            compare("$at icon", optional(d, "icon"), n.icon, c)
            compare("$at class", optional(d, "class"), n.cssClass, c)
        }
    }

    private val TOP_KEYS = setOf("diagramType", "nodes")
    private val NODE_KEYS = setOf("class", "descr", "icon", "id", "level", "nodeId", "parent", "section", "type")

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
