package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.KanbanFamily
import com.makeramen.merfolk.core.KanbanItem
import com.makeramen.merfolk.core.KanbanModel
import com.makeramen.merfolk.core.DiagramFamily

// The kanban board family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's kanban database as tools/oracle/families.mjs records
// it: getData()'s nodes (each column, then every card whose column has its id), getSections() and the
// `kanban:` settings. Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Kanban/KanbanConformance.swift.

internal object KanbanConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = KanbanFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as KanbanModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("kanban")
        members["columns"] = JsonArray(
            m.columns.map { c ->
                val o = item(c.item)
                o["cards"] = JsonArray(c.cards.map { JsonObject(item(it)) })
                JsonObject(o)
            },
        )
        m.title?.let { members["title"] = JsonString(it) }
        if (m.sectionWidth != 200.0) members["sectionWidth"] = Json.decimalOrNull(m.sectionWidth)
        if (m.ticketBaseUrl.isNotEmpty()) members["ticketBaseUrl"] = JsonString(m.ticketBaseUrl)
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun item(n: KanbanItem): LinkedHashMap<String, JsonValue> {
        val o = LinkedHashMap<String, JsonValue>()
        o["id"] = JsonString(n.id)
        o["elementId"] = JsonString(n.elementId)
        o["label"] = JsonString(n.label)
        if (n.text != n.label) o["text"] = JsonString(n.text)
        if (n.spans.isNotEmpty()) o["spans"] = JsonArray(n.spans.map { SceneJson.span(it) })
        o["level"] = JsonNumber(n.level.toString())
        n.ticket?.let { o["ticket"] = JsonString(it) }
        n.priority?.let { o["priority"] = JsonString(it) }
        n.assigned?.let { o["assigned"] = JsonString(it) }
        n.icon?.let { o["icon"] = JsonString(it) }
        n.cssClass?.let { o["class"] = JsonString(it) }
        o["range"] = Fixtures.rangeJson(n.range)
        return o
    }

    override fun elementIds(model: DiagramModel): List<String> = KanbanFamily.elementIds(model as KanbanModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as KanbanModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        // getData(): each column, then every card whose column has the column's id (all of them when
        // two columns share an id), in the order they were added.
        val expected = ArrayList<Pair<KanbanItem, String?>>()
        for (column in m.columns) {
            expected.add(Pair(column.item, null))
            for (other in m.columns) {
                if (other.item.id != column.item.id) continue
                for (card in other.cards) expected.add(Pair(card, column.item.id))
            }
        }
        val nodes = x.array(db, "nodes")
        if (nodes.size != expected.size) c.bug("nodes: Mermaid has ${nodes.size}, merfolk ${expected.size}")
        for (k in 0 until minOf(nodes.size, expected.size)) {
            val d = nodes[k] as? JsonObject ?: continue
            val (n, parent) = expected[k]
            val at = "node $k"
            for (key in d.members.keys) {
                if (key !in NODE_KEYS) c.bug("$at: Mermaid recorded '$key', which merfolk does not model")
            }
            x.compare("$at id", x.text(d, "id"), n.id, c)
            label("$at label", x.text(d, "label"), n.label, c)
            x.compare("$at isGroup", (d.members["isGroup"] as? JsonBool)?.value?.toString(), (parent == null).toString(), c)
            x.compare("$at level", x.numberText(d, "level"), n.level.toString(), c)
            x.compare("$at parentId", x.optional(d, "parentId"), parent, c)
            x.compare("$at ticket", x.optional(d, "ticket"), n.ticket, c)
            // getData() leaves out a column's priority, assignee and icon.
            if (parent != null) {
                x.compare("$at priority", priority(d), n.priority, c)
                x.compare("$at assigned", x.optional(d, "assigned"), n.assigned, c)
                x.compare("$at icon", x.optional(d, "icon"), n.icon, c)
            }
        }
        val sections = x.array(db, "sections")
        if (sections.size != m.columns.size) c.bug("sections: Mermaid has ${sections.size}, merfolk ${m.columns.size}")
        for (k in 0 until minOf(sections.size, m.columns.size)) {
            val d = sections[k] as? JsonObject ?: continue
            val n = m.columns[k].item
            val at = "section $k"
            x.compare("$at id", x.text(d, "id"), n.id, c)
            label("$at label", x.text(d, "label"), n.label, c)
            x.compare("$at level", x.numberText(d, "level"), n.level.toString(), c)
            x.compare("$at icon", x.optional(d, "icon"), n.icon, c)
            x.compare("$at cssClasses", x.optional(d, "cssClasses"), n.cssClass, c)
        }
        val config = db.members["config"] as? JsonObject
        if (config != null) {
            x.compare("config ticketBaseUrl", x.optional(config, "ticketBaseUrl") ?: "", m.ticketBaseUrl, c)
            // merfolk draws a width from 80 to 2000, and takes none that is not a number.
            val width = config.members["sectionWidth"] as? JsonNumber
            if (width != null) {
                val v = JsNumber.parse(width.token)
                if (v >= 80.0 && v <= 2000.0) x.compare("config sectionWidth", width.token, JsNumber.string(m.sectionWidth), c)
            }
        }
    }

    /** A card's priority as the YAML gave it (text, a number, a boolean), as JavaScript's `String()` writes it; null for none. */
    private fun priority(d: JsonObject): String? = when (val v = d.members["priority"]) {
        null -> null
        is JsonBool -> v.value.toString()
        else -> Conformance.numberText(d, "priority")
    }

    /** A label: Mermaid's sanitizeText writes `<br/>` as `<br>`. */
    private fun label(field: String, mermaid: String, ours: String, c: MermaidOracle.Comparison) {
        val normal = ours.replace("<br/>", "<br>").replace("<br />", "<br>")
        Conformance.compare(field, mermaid, if (normal == mermaid) mermaid else ours, c)
    }

    private val TOP_KEYS = setOf("config", "diagramType", "nodes", "sections")
    private val NODE_KEYS = setOf("assigned", "icon", "id", "isGroup", "label", "level", "parentId", "priority", "ticket")
}
