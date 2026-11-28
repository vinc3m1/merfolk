package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.CharClasses
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.StateModel
import com.makeramen.merfolk.core.StateShape
import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.StateFamily

// The state family's conformance hooks (see FamilyConformance.kt): `model.json`, the scene's element
// ids, and the comparison with Mermaid's database, whose projection (tools/oracle/families.mjs,
// projectState) records getData()'s nodes and edges, the classDefs, the links and the direction.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/State/StateConformance.swift.

internal object StateConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = StateFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as StateModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("state")
        members["direction"] = JsonString(m.direction.name)
        members["nodes"] = JsonArray(
            m.nodes.map { node ->
                val n = LinkedHashMap<String, JsonValue>()
                n["id"] = JsonString(node.id)
                n["elementId"] = JsonString(node.elementId)
                n["shape"] = node.shape?.let { JsonString(it.mermaidName) } ?: JsonNull
                n["label"] = JsonString(node.label)
                if (node.descriptions.isNotEmpty()) n["descriptions"] = JsonArray(node.descriptions.map { JsonString(it) })
                n["parent"] = node.parent?.let { JsonString(it) } ?: JsonNull
                if (node.isGroup) n["isGroup"] = JsonBool(true)
                node.direction?.let { n["direction"] = JsonString(it.name) }
                node.notePosition?.let { n["notePosition"] = JsonString(it) }
                node.noteFor?.let { n["noteFor"] = JsonString(it) }
                if (node.classes.isNotEmpty()) n["classes"] = JsonArray(node.classes.map { JsonString(it) })
                if (node.styles.isNotEmpty()) n["styles"] = JsonArray(node.styles.map { JsonString(it) })
                node.colorIndex?.let { n["colorIndex"] = Json.integer(it) }
                n["range"] = Fixtures.rangeJson(node.range)
                JsonObject(n)
            },
        )
        members["edges"] = JsonArray(
            m.edges.map { edge ->
                val e = LinkedHashMap<String, JsonValue>()
                e["elementId"] = JsonString(edge.elementId)
                e["id"] = JsonString(edge.id)
                e["from"] = JsonString(edge.from)
                e["to"] = JsonString(edge.to)
                e["label"] = edge.label?.let { JsonString(it) } ?: JsonNull
                if (edge.isNote) e["isNote"] = JsonBool(true)
                e["range"] = Fixtures.rangeJson(edge.range)
                JsonObject(e)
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
        if (m.links.isNotEmpty()) {
            members["links"] = JsonArray(
                m.links.map { l -> JsonObject(linkedMapOf("id" to JsonString(l.id), "url" to JsonString(l.url), "tooltip" to JsonString(l.tooltip))) },
            )
        }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.title?.let { members["title"] = JsonString(it) }
        return JsonObject(members)
    }

    /** The scene's elements: drawn states and notes in model order, then the edges, then the composite states. */
    override fun elementIds(model: DiagramModel): List<String> {
        val m = model as StateModel
        val ids = ArrayList<String>()
        for (node in m.nodes) if (drawnAsNode(node.shape, node.isGroup)) ids.add(node.elementId)
        for (edge in m.edges) ids.add(edge.elementId)
        for (node in m.nodes) if (node.isGroup && node.shape == StateShape.COMPOSITE) ids.add(node.elementId)
        return ids
    }

    private fun drawnAsNode(shape: StateShape?, isGroup: Boolean): Boolean = !isGroup && shape != StateShape.DIVIDER && shape != StateShape.NOTE_GROUP

    private val TOP_KEYS = listOf("accDescr", "accTitle", "classDefs", "diagramType", "direction", "edges", "links", "nodes", "title")
    private val NODE_KEYS = listOf("cssClasses", "cssStyles", "description", "dir", "id", "isGroup", "label", "parentId", "position", "shape", "type")
    private val EDGE_KEYS = listOf("arrowTypeEnd", "classes", "end", "id", "label", "pattern", "start")

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as StateModel
        for (k in db.members.keys) if (k !in TOP_KEYS) c.bug("Mermaid records '$k', which merfolk does not model")
        compareOptional("direction", string(db, "direction"), m.declaredDirection.name, c)
        compareOptional("accTitle", optional(db, "accTitle"), m.accTitle, c)
        compareOptional("accDescr", optional(db, "accDescr"), m.accDescr, c)
        // No `title`: the oracle records the database as getDiagramFromText leaves it, without the frontmatter
        // title (Mermaid passes that to the database only when it renders), and state diagrams have no title statement.

        // Mermaid's made-up ids (`divider-id-<n>` and a random one for a composite's last region) are
        // numbered by first appearance in the projection; merfolk's are numbered the same way here.
        val renamer = Renamer()
        val nodes = array(db, "nodes")
        if (nodes.size != m.nodes.size) c.bug("nodes: Mermaid has ${nodes.size}, merfolk ${m.nodes.size}")
        // In the projection's order: each node's descriptions, id, label and parent, then each edge's end, id and start.
        val ourDescriptions = ArrayList<List<String>>()
        val ourIds = ArrayList<String>()
        val ourLabels = ArrayList<String>()
        val ourParents = ArrayList<String?>()
        for (node in m.nodes) {
            ourDescriptions.add(node.descriptions.map { renamer.rename(it) })
            ourIds.add(renamer.rename(node.id))
            ourLabels.add(renamer.rename(node.label))
            ourParents.add(node.parent?.let { renamer.rename(it) })
        }
        val ourEdges = ArrayList<Triple<String, String, String>>()
        for (e in m.edges) {
            val to = renamer.rename(e.to)
            val id = renamer.rename(e.id)
            ourEdges.add(Triple(id, renamer.rename(e.from), to))
        }
        for (i in 0 until minOf(nodes.size, m.nodes.size)) {
            val v = nodes[i] as? JsonObject ?: throw JsonException("nodes[$i] must be an object")
            val node = m.nodes[i]
            val at = "nodes[$i] (${node.id})"
            for (k in v.members.keys) if (k !in NODE_KEYS) c.bug("$at: Mermaid records '$k', which merfolk does not model")
            if (string(v, "id") != ourIds[i]) c.bug("$at: id: Mermaid ${string(v, "id")}, merfolk ${ourIds[i]}")
            compareOptional("$at: shape", optional(v, "shape"), node.shape?.mermaidName, c)
            compareLabel("$at: label", optional(v, "label") ?: "", ourLabels[i], c)
            val described = stringList(v, "description")
            if (described.size != ourDescriptions[i].size) {
                c.bug("$at: description: Mermaid $described, merfolk ${ourDescriptions[i]}")
            } else {
                for (k in described.indices) compareLabel("$at: description[$k]", described[k], ourDescriptions[i][k], c)
            }
            compareOptional("$at: parentId", optional(v, "parentId"), ourParents[i], c)
            if (bool(v, "isGroup") != node.isGroup) c.bug("$at: isGroup: Mermaid ${bool(v, "isGroup")}, merfolk ${node.isGroup}")
            val type = if (node.isGroup) "group" else if (node.shape == StateShape.NOTE) "node" else null
            compareOptional("$at: type", optional(v, "type"), type, c)
            compareOptional("$at: dir", optional(v, "dir"), node.direction?.name, c)
            compareOptional("$at: position", optional(v, "position"), node.notePosition, c)
            compareStrings("$at: cssClasses", stringList(v, "cssClasses"), splitSpaces(node.mermaidClasses), c)
            compareStrings("$at: cssStyles", stringList(v, "cssStyles"), node.styles, c)
        }
        val edges = array(db, "edges")
        if (edges.size != m.edges.size) c.bug("edges: Mermaid has ${edges.size}, merfolk ${m.edges.size}")
        for (i in 0 until minOf(edges.size, m.edges.size)) {
            val v = edges[i] as? JsonObject ?: throw JsonException("edges[$i] must be an object")
            val edge = m.edges[i]
            val (id, from, to) = ourEdges[i]
            val at = "edges[$i] (${edge.id})"
            for (k in v.members.keys) if (k !in EDGE_KEYS) c.bug("$at: Mermaid records '$k', which merfolk does not model")
            if (string(v, "id") != id) c.bug("$at: id: Mermaid ${string(v, "id")}, merfolk $id")
            if (string(v, "start") != from) c.bug("$at: start: Mermaid ${string(v, "start")}, merfolk $from")
            if (string(v, "end") != to) c.bug("$at: end: Mermaid ${string(v, "end")}, merfolk $to")
            val label = optional(v, "label")
            if (label == null || edge.label == null) {
                if (label != edge.label) c.bug("$at: label: Mermaid ${label ?: "none"}, merfolk ${edge.label ?: "none"}")
            } else {
                compareLabel("$at: label", label, edge.label!!, c)
            }
            compareOptional("$at: arrowTypeEnd", optional(v, "arrowTypeEnd") ?: "", if (edge.isNote) "" else "arrow_barb", c)
            compareOptional("$at: pattern", optional(v, "pattern"), if (edge.isNote) "dashed" else null, c)
            val classes = if (edge.isNote) listOf("transition", "note-edge") else listOf("transition")
            compareStrings("$at: classes", stringList(v, "classes"), classes, c)
        }
        val defs = (db.members["classDefs"] as? JsonArray)?.items ?: emptyList()
        if (defs.size != m.classDefs.size) c.bug("classDefs: Mermaid has ${defs.size}, merfolk ${m.classDefs.size}")
        for (i in 0 until minOf(defs.size, m.classDefs.size)) {
            val d = defs[i] as? JsonObject ?: throw JsonException("classDefs[$i] must be an object")
            val ours2 = m.classDefs[i]
            if (string(d, "id") != ours2.id) c.bug("classDefs[$i]: id: Mermaid ${string(d, "id")}, merfolk ${ours2.id}")
            compareStrings("classDefs[$i]: styles", stringList(d, "styles"), ours2.styles, c)
            compareStrings("classDefs[$i]: textStyles", stringList(d, "textStyles"), ours2.textStyles, c)
        }
        val links = (db.members["links"] as? JsonArray)?.items ?: emptyList()
        if (links.size != m.links.size) c.bug("links: Mermaid has ${links.size}, merfolk ${m.links.size}")
        for (i in 0 until minOf(links.size, m.links.size)) {
            val l = links[i] as? JsonObject ?: throw JsonException("links[$i] must be an object")
            val ours3 = m.links[i]
            compareOptional("links[$i]: id", optional(l, "id"), ours3.id, c)
            compareOptional("links[$i]: url", optional(l, "url"), ours3.url, c)
            compareOptional("links[$i]: tooltip", optional(l, "tooltip"), ours3.tooltip, c)
        }
    }

    /**
     * The projection's renaming: `divider-id-<n>` and a generated id (Mermaid's `id-<random>-<n>`,
     * merfolk's `id-region-<n>`), wherever they appear, each numbered `divider-<k>` or `generated-<k>`
     * in order of first appearance.
     */
    private class Renamer {
        private val names = HashMap<String, String>()
        private var dividers = 0
        private var generated = 0

        fun rename(s: String): String {
            val out = StringBuilder()
            var i = 0
            while (i < s.length) {
                val end = tokenEnd(s, i)
                if (end < 0) {
                    out.append(s[i])
                    i++
                    continue
                }
                val token = s.substring(i, end)
                var name = names[token]
                if (name == null) {
                    name = if (token.startsWith("divider-id-")) {
                        dividers++
                        "divider-$dividers"
                    } else {
                        generated++
                        "generated-$generated"
                    }
                    names[token] = name
                }
                out.append(name)
                i = end
            }
            return out.toString()
        }

        /** `id-[0-9a-z]+-\d+` or `divider-id-\d+` at [i] (the first alternative tried first, as the regex does). */
        private fun tokenEnd(s: String, i: Int): Int {
            if (s.startsWith("id-", i)) {
                var j = i + 3
                val k = j
                while (j < s.length && (s[j] in '0'..'9' || s[j] in 'a'..'z')) j++
                // `[0-9a-z]+` is greedy and backtracks to leave a `-\d+`.
                var cut = j
                while (cut > k) {
                    if (cut < s.length && s[cut] == '-' && cut + 1 < s.length && s[cut + 1] in '0'..'9') {
                        var d = cut + 1
                        while (d < s.length && s[d] in '0'..'9') d++
                        return d
                    }
                    cut--
                }
            }
            if (s.startsWith("divider-id-", i)) {
                var d = i + 11
                while (d < s.length && s[d] in '0'..'9') d++
                if (d > i + 11) return d
            }
            return -1
        }
    }

    /** The projection's `/\s+/` split of Mermaid's class string, which merfolk keeps split at spaces as Mermaid's renderer does. */
    private fun splitSpaces(classes: List<String>): List<String> {
        val out = ArrayList<String>()
        for (c in classes) {
            var start = 0
            for (i in 0..c.length) {
                if (i == c.length || CharClasses.isJsSpace(c[i])) {
                    if (i > start) out.add(c.substring(start, i))
                    start = i + 1
                }
            }
        }
        return out
    }

    private fun compareOptional(field: String, mermaid: String?, ours: String?, c: MermaidOracle.Comparison) {
        if (mermaid != ours) c.bug("$field: Mermaid ${mermaid?.let { quote(it) } ?: "none"}, merfolk ${ours?.let { quote(it) } ?: "none"}")
    }

    private fun compareStrings(field: String, mermaid: List<String>, ours: List<String>, c: MermaidOracle.Comparison) {
        if (mermaid != ours) c.bug("$field: Mermaid $mermaid, merfolk $ours")
    }

    /**
     * A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk's model has it, is the same.
     * Labels went through DOMPurify in Mermaid, which merfolk does not port: a difference around `<`,
     * `>` or `&` is `html-label`.
     */
    private fun compareLabel(field: String, mermaid: String, ours: String, c: MermaidOracle.Comparison) {
        if (MermaidOracle.lineBreaks(mermaid) == ours) return
        val problem = "$field: Mermaid ${quote(mermaid)}, merfolk ${quote(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    private fun hasHtml(s: String): Boolean = s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0

    private fun quote(s: String): String = Json.write(JsonString(s)).removeSuffix("\n")

    private fun array(obj: JsonObject, key: String): List<JsonValue> = (obj.members[key] as? JsonArray)?.items ?: emptyList()

    private fun string(obj: JsonObject, key: String): String =
        (obj.members[key] as? JsonString)?.value ?: throw JsonException("$key must be a string")

    private fun optional(obj: JsonObject, key: String): String? = when (val v = obj.members[key]) {
        null, JsonNull -> null
        is JsonString -> v.value
        else -> throw JsonException("$key must be a string or null")
    }

    private fun bool(obj: JsonObject, key: String): Boolean = (obj.members[key] as? JsonBool)?.value ?: false

    private fun stringList(obj: JsonObject, key: String): List<String> {
        val v = obj.members[key] ?: return emptyList()
        val a = v as? JsonArray ?: throw JsonException("$key must be an array")
        return a.items.mapIndexed { j, n -> (n as? JsonString)?.value ?: throw JsonException("$key[$j] must be a string") }
    }
}
