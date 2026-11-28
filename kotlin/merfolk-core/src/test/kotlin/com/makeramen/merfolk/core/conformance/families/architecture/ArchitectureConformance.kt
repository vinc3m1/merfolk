package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.ArchitectureFamily
import com.makeramen.merfolk.core.ArchitectureModel
import com.makeramen.merfolk.core.ArchitectureNodeKind
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The architecture diagram family's conformance hooks (see FamilyConformance.kt): its `model.json`
// model, its element ids, and the comparison with Mermaid's ArchitectureDB as tools/oracle/families.mjs
// records it (groups, services and junctions, edges with their sides, arrows and {group} modifiers, the
// align hints, the settings the renderer reads, the title and the accessibility texts). Port changes
// line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Architecture/ArchitectureConformance.swift.

internal object ArchitectureConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = ArchitectureFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as ArchitectureModel
        val x = Conformance
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("architecture")
        m.title?.let { members["title"] = JsonString(it) }
        members["groups"] = JsonArray(
            m.groups.map { g ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(g.elementId)
                o["id"] = JsonString(g.id)
                g.icon?.let { o["icon"] = JsonString(it) }
                g.title?.let { o["title"] = JsonString(it) }
                g.parent?.let { o["parent"] = JsonString(it) }
                o["range"] = Fixtures.rangeJson(g.range)
                JsonObject(o)
            },
        )
        members["nodes"] = JsonArray(
            m.nodes.map { n ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(n.elementId)
                o["id"] = JsonString(n.id)
                o["kind"] = JsonString(if (n.kind == ArchitectureNodeKind.SERVICE) "service" else "junction")
                n.icon?.let { o["icon"] = JsonString(it) }
                n.iconText?.let { o["iconText"] = JsonString(it) }
                n.title?.let { o["title"] = JsonString(it) }
                n.parent?.let { o["parent"] = JsonString(it) }
                o["range"] = Fixtures.rangeJson(n.range)
                JsonObject(o)
            },
        )
        members["edges"] = JsonArray(
            m.edges.map { e ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(e.elementId)
                o["lhsId"] = JsonString(e.lhsId)
                o["lhsSide"] = JsonString(e.lhsSide.letter)
                if (e.lhsInto) o["lhsInto"] = JsonBool(true)
                if (e.lhsGroup) o["lhsGroup"] = JsonBool(true)
                o["rhsId"] = JsonString(e.rhsId)
                o["rhsSide"] = JsonString(e.rhsSide.letter)
                if (e.rhsInto) o["rhsInto"] = JsonBool(true)
                if (e.rhsGroup) o["rhsGroup"] = JsonBool(true)
                e.title?.let { o["title"] = JsonString(it) }
                o["range"] = Fixtures.rangeJson(e.range)
                JsonObject(o)
            },
        )
        if (m.alignments.isNotEmpty()) {
            members["alignments"] = JsonArray(
                m.alignments.map { a ->
                    JsonObject(
                        mapOf(
                            "direction" to JsonString(if (a.row) "row" else "column"),
                            "members" to JsonArray(a.members.map { JsonString(it) }),
                            "range" to Fixtures.rangeJson(a.range),
                        ),
                    )
                },
            )
        }
        if (m.iconSize != 80.0) members["iconSize"] = x.number(m.iconSize)
        if (m.padding != 40.0) members["padding"] = x.number(m.padding)
        if (m.fontSize != 16.0) members["fontSize"] = x.number(m.fontSize)
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        x.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = ArchitectureFamily.elementIds(model as ArchitectureModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as ArchitectureModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr, c)
        val groups = x.array(db, "groups")
        if (groups.size != m.groups.size) c.bug("groups: Mermaid has ${groups.size}, merfolk ${m.groups.size}")
        for (k in 0 until minOf(groups.size, m.groups.size)) {
            val d = groups[k] as? JsonObject ?: continue
            val g = m.groups[k]
            val at = "group $k"
            x.compare("$at id", x.text(d, "id"), g.id, c)
            x.compare("$at icon", x.optional(d, "icon"), g.icon, c)
            x.compare("$at title", x.optional(d, "title"), g.title, c)
            x.compare("$at in", x.optional(d, "in"), g.parent, c)
        }
        val nodes = x.array(db, "nodes")
        if (nodes.size != m.nodes.size) c.bug("nodes: Mermaid has ${nodes.size}, merfolk ${m.nodes.size}")
        for (k in 0 until minOf(nodes.size, m.nodes.size)) {
            val d = nodes[k] as? JsonObject ?: continue
            val n = m.nodes[k]
            val at = "node $k"
            x.compare("$at id", x.text(d, "id"), n.id, c)
            x.compare("$at type", x.text(d, "type"), if (n.kind == ArchitectureNodeKind.SERVICE) "service" else "junction", c)
            x.compare("$at icon", x.optional(d, "icon"), n.icon, c)
            x.compare("$at iconText", x.optional(d, "iconText"), n.iconText, c)
            x.compare("$at title", x.optional(d, "title"), n.title, c)
            x.compare("$at in", x.optional(d, "in"), n.parent, c)
        }
        val edges = x.array(db, "edges")
        if (edges.size != m.edges.size) c.bug("edges: Mermaid has ${edges.size}, merfolk ${m.edges.size}")
        for (k in 0 until minOf(edges.size, m.edges.size)) {
            val d = edges[k] as? JsonObject ?: continue
            val e = m.edges[k]
            val at = "edge $k"
            x.compare("$at lhsId", x.text(d, "lhsId"), e.lhsId, c)
            x.compare("$at lhsDir", x.text(d, "lhsDir"), e.lhsSide.letter, c)
            x.compare("$at rhsId", x.text(d, "rhsId"), e.rhsId, c)
            x.compare("$at rhsDir", x.text(d, "rhsDir"), e.rhsSide.letter, c)
            x.compare("$at title", x.optional(d, "title"), e.title, c)
            for ((key, ours) in listOf("lhsInto" to e.lhsInto, "lhsGroup" to e.lhsGroup, "rhsInto" to e.rhsInto, "rhsGroup" to e.rhsGroup)) {
                val theirs = (d.members[key] as? JsonBool)?.value ?: false
                if (theirs != ours) c.bug("$at $key: Mermaid $theirs, merfolk $ours")
            }
        }
        val hints = x.array(db, "layoutHints")
        if (hints.size != m.alignments.size) c.bug("layoutHints: Mermaid has ${hints.size}, merfolk ${m.alignments.size}")
        for (k in 0 until minOf(hints.size, m.alignments.size)) {
            val d = hints[k] as? JsonObject ?: continue
            val a = m.alignments[k]
            x.compare("layoutHint $k direction", x.text(d, "direction"), if (a.row) "row" else "column", c)
            x.compareList("layoutHint $k members", x.strings(d, "members"), a.members, c)
        }
        val config = db.members["config"] as? JsonObject ?: JsonObject(emptyMap())
        x.compare("config iconSize", x.numberText(config, "iconSize"), JsNumber.string(m.iconSize), c)
        x.compare("config padding", x.numberText(config, "padding"), JsNumber.string(m.padding), c)
        x.compare("config fontSize", x.numberText(config, "fontSize"), JsNumber.string(m.fontSize), c)
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "config", "diagramType", "edges", "groups", "layoutHints", "nodes", "title")
}
