package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.CharClasses
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.EdgeHead
import com.makeramen.merfolk.core.EdgeStroke
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.NodeShape
import com.makeramen.merfolk.core.Severity
import java.io.File

// The `mermaidDb` stage: merfolk against Mermaid 12.2.0's recorded verdict and flowchart database
// (`mermaid-db.json`, written by tools/oracle/), following conformance/README.md ("The Mermaid oracle").
// Port changes line by line to swift/Tests/MerfolkCoreTests/MermaidOracle.swift.

internal object MermaidOracle {
    const val STAGE = "mermaidDb"
    const val AGREE = "agree"

    /** Strict mode disagrees with Mermaid on purpose (`mermaidException`). */
    const val EXCEPTION = "exception"

    /** Why merfolk and Mermaid disagree; each `pendingReason` entry must be one of these. */
    val CATEGORIES = listOf(
        "unsupported-subgraph",
        "unsupported-classDef",
        "unsupported-class",
        "unsupported-style",
        "unsupported-linkStyle",
        "unsupported-click",
        "unsupported-accessibility",
        "unsupported-statement",
        "unsupported-shape",
        "unsupported-edge",
        "unsupported-node-list",
        "unsupported-shape-data",
        "unsupported-markdown",
        "unsupported-frontmatter",
        "unsupported-directive",
        "unsupported-elk",
        "unsupported-syntax",
        "html-label",
        "limit",
        "bug-rejects-valid",
        "bug-accepts-invalid",
        "bug-model-differs",
        "bug-internal-error",
    )

    /**
     * The category ([AGREE], [EXCEPTION] or one of [CATEGORIES]), the model differences found, and one
     * line for the report: strict mode's first error, or the first difference.
     */
    class Check(val category: String, val problems: List<String>, val detail: String)

    /**
     * Compares strict mode with `mermaid` and, when both accept, the model with `mermaid-db.json`. Only
     * model differences are problems here; [Fixtures.oracleProblems] reports a verdict that differs.
     */
    fun evaluate(fixture: Fixtures.Fixture): Check {
        val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
        val parsed = Fixtures.parseSource(fixture)
        val accepts = !parsed.strict.hasErrors
        val mermaidAccepts = fixture.mermaid == "accept"
        val firstError = parsed.strict.diagnostics.firstOrNull { it.severity == Severity.ERROR }
        val detail = if (firstError == null) "" else {
            "${firstError.code.code} ${firstError.range.startLine}:${firstError.range.startColumn} ${firstError.message}"
        }
        if (accepts != mermaidAccepts) {
            if (fixture.mermaidException != null) return Check(EXCEPTION, emptyList(), detail)
            return Check(if (accepts) "bug-accepts-invalid" else rejectCategory(source, parsed.strict.diagnostics), emptyList(), detail)
        }
        if (!accepts) return Check(AGREE, emptyList(), detail)
        val model = parsed.strict.model as? FlowchartModel
            ?: return Check("bug-model-differs", listOf("strict mode has no flowchart model"), "")
        val db = Json.parse(File(fixture.dir, "mermaid-db.json").readText(Charsets.UTF_8)) as? JsonObject
            ?: throw JsonException("mermaid-db.json is not an object")
        val c = Comparison()
        compareModel(db, model, c)
        val category = when {
            c.problems.isEmpty() -> AGREE
            c.htmlOnly -> "html-label"
            else -> "bug-model-differs"
        }
        return Check(category, c.problems, c.problems.firstOrNull() ?: "")
    }

    /** Why strict mode rejects a source Mermaid accepts, from its first error. */
    fun rejectCategory(source: String, diagnostics: List<Diagnostic>): String {
        val d = diagnostics.firstOrNull { it.severity == Severity.ERROR } ?: return "bug-rejects-valid"
        val start = d.range.start
        fun at(prefix: String): Boolean = start >= 0 && start <= source.length && source.startsWith(prefix, start)
        return when (d.code.code) {
            "MF2001" -> when {
                at("subgraph") || at("end") || at("direction") -> "unsupported-subgraph"
                at("classDef") -> "unsupported-classDef"
                at("class") -> "unsupported-class"
                at("style") -> "unsupported-style"
                at("linkStyle") -> "unsupported-linkStyle"
                at("click") -> "unsupported-click"
                at("accTitle") || at("accDescr") -> "unsupported-accessibility"
                else -> "unsupported-statement"
            }
            "MF2002" -> "unsupported-shape"
            "MF2003" -> "unsupported-edge"
            "MF2004" -> when {
                at("&") -> "unsupported-node-list"
                at(":::") -> "unsupported-class"
                at("@") -> "unsupported-shape-data"
                at("\"`") || at("`") -> "unsupported-markdown"
                at("---") -> "unsupported-frontmatter"
                at("%%") -> "unsupported-directive"
                at("flowchart-elk") -> "unsupported-elk"
                else -> "unsupported-syntax"
            }
            "MF3001", "MF3002", "MF3003" -> "limit"
            "MF9001" -> "bug-internal-error"
            else -> "bug-rejects-valid"
        }
    }

    /** Problems found so far; [htmlOnly] stays true while every one is a label that differs only around HTML. */
    class Comparison {
        val problems = ArrayList<String>()
        var htmlOnly = true

        fun bug(problem: String) {
            problems.add(problem)
            htmlOnly = false
        }

        fun html(problem: String) {
            problems.add(problem)
        }
    }

    private val TOP_KEYS = listOf("classDefs", "diagramType", "direction", "edges", "subgraphs", "vertices")
    private val VERTEX_KEYS = listOf(
        "id", "label", "labelType", "shape", "icon", "img", "form", "pos", "constraint", "assetWidth", "assetHeight",
    )
    private val EDGE_KEYS = listOf(
        "animate", "animation", "end", "id", "interpolate", "isUserDefinedId", "label", "labelType", "length", "start", "stroke", "type",
    )
    private val SUBGRAPH_KEYS = listOf("dir", "id", "labelType", "nodes", "title")

    /** The fields merfolk models; any other field Mermaid recorded is a difference. */
    fun compareModel(db: JsonObject, model: FlowchartModel, c: Comparison) {
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("$key: not modelled by merfolk")
        }
        val subgraphs = array(db, "subgraphs")
        compareSubgraphs(subgraphs, model.clusters.map { Cluster(it.id, it.title, it.direction?.name, it.children) }, c)
        val classDefs = array(db, "classDefs")
        if (classDefs.isNotEmpty()) c.bug("classDefs: Mermaid has ${classDefs.size}, merfolk models none")
        val direction = when (val d = db.members["direction"]) {
            null, JsonNull -> "TB"
            is JsonString -> d.value
            else -> throw JsonException("direction must be a string or null")
        }
        if (direction != model.direction.name) c.bug("direction: Mermaid $direction, merfolk ${model.direction.name}")

        // Mermaid also lists a subgraph id as a vertex once an edge names it; it draws only the
        // cluster, and merfolk's model has no node for it.
        val subgraphIds = HashSet<String>()
        for (i in subgraphs.indices) {
            val g = subgraphs[i] as? JsonObject ?: throw JsonException("subgraphs[$i] is not an object")
            subgraphIds.add(string(g, "id"))
        }
        val all = array(db, "vertices")
        val vertices = ArrayList<JsonObject>()
        val indices = ArrayList<Int>()
        for (i in all.indices) {
            val v = all[i] as? JsonObject ?: throw JsonException("vertices[$i] is not an object")
            if (string(v, "id") in subgraphIds) continue
            vertices.add(v)
            indices.add(i)
        }
        if (vertices.size != model.nodes.size) c.bug("vertices: Mermaid has ${vertices.size}, merfolk ${model.nodes.size}")
        for (i in 0 until minOf(vertices.size, model.nodes.size)) {
            val v = vertices[i]
            val node = model.nodes[i]
            val path = "vertices[${indices[i]}]"
            for (key in v.members.keys.sorted()) {
                if (key !in VERTEX_KEYS) c.bug("$path.$key: not modelled by merfolk")
            }
            val id = string(v, "id")
            if (id != node.id) c.bug("$path.id: Mermaid ${quote(id)}, merfolk ${quote(node.id)}")
            compareLabel("$path.label", string(v, "label"), node.label, c)
            val markdown = optionalString(v, "labelType") == "markdown"
            if (markdown != node.markdown) {
                c.bug("$path.labelType: Mermaid ${optionalString(v, "labelType") ?: "null"}, merfolk ${if (node.markdown) "markdown" else "not markdown"}")
            }
            val shape = optionalString(v, "shape")
            if (NodeShape.forMermaidType(shape) != node.shape) c.bug("$path.shape: Mermaid ${shape ?: "null"}, merfolk ${node.shape.modelName}")
            val asset = node.asset
            compareText("$path.icon", optionalString(v, "icon"), asset?.icon, c)
            compareText("$path.img", optionalString(v, "img"), asset?.image, c)
            compareText("$path.form", optionalString(v, "form"), asset?.form, c)
            compareText("$path.pos", optionalString(v, "pos"), asset?.pos, c)
            compareText("$path.constraint", optionalString(v, "constraint"), asset?.constraint, c)
            compareNumber("$path.assetWidth", v.members["assetWidth"], asset?.width, c)
            compareNumber("$path.assetHeight", v.members["assetHeight"], asset?.height, c)
        }

        val edges = array(db, "edges")
        if (edges.size != model.edges.size) c.bug("edges: Mermaid has ${edges.size}, merfolk ${model.edges.size}")
        for (i in 0 until minOf(edges.size, model.edges.size)) {
            val e = edges[i] as? JsonObject ?: throw JsonException("edges[$i] is not an object")
            val edge = model.edges[i]
            val path = "edges[$i]"
            for (key in e.members.keys.sorted()) {
                if (key !in EDGE_KEYS) c.bug("$path.$key: not modelled by merfolk")
            }
            val start = string(e, "start")
            val end = string(e, "end")
            if (start != edge.from || end != edge.to) {
                c.bug("$path: Mermaid ${quote(start)} to ${quote(end)}, merfolk ${quote(edge.from)} to ${quote(edge.to)}")
            }
            val id = string(e, "id")
            if (id != edge.mermaidId) c.bug("$path.id: Mermaid ${quote(id)}, merfolk ${quote(edge.mermaidId)}")
            val userDefined = e.members["isUserDefinedId"] == JsonBool(true)
            if (userDefined != (edge.userId != null)) c.bug("$path.isUserDefinedId: Mermaid $userDefined, merfolk ${edge.userId != null}")
            val type = optionalString(e, "type")
            val ourType = when {
                edge.startHead != EdgeHead.NONE -> "double_" + mermaidHead(edge.startHead)
                else -> mermaidHead(edge.head)
            }
            if (type != ourType) {
                c.bug("$path.type: Mermaid ${type ?: "null"}, merfolk heads ${edge.startHead.name.lowercase()} and ${edge.head.name.lowercase()}")
            }
            val strokeName = optionalString(e, "stroke")
            val stroke = when (strokeName) {
                "normal" -> EdgeStroke.SOLID
                "dotted" -> EdgeStroke.DOTTED
                "thick" -> EdgeStroke.THICK
                "invisible" -> EdgeStroke.INVISIBLE
                else -> null
            }
            if (stroke != edge.stroke) c.bug("$path.stroke: Mermaid ${strokeName ?: "null"}, merfolk ${edge.stroke.name.lowercase()}")
            val animate = truthy(e.members["animate"])
            if (animate != edge.animate) c.bug("$path.animate: Mermaid $animate, merfolk ${edge.animate}")
            val animation = scalarText(e.members["animation"])
            if (animation != edge.animation) c.bug("$path.animation: Mermaid ${animation ?: "null"}, merfolk ${edge.animation ?: "null"}")
            val curve = scalarText(e.members["interpolate"])
            if (curve != edge.curve) c.bug("$path.interpolate: Mermaid ${curve ?: "null"}, merfolk curve ${edge.curve ?: "null"}")
            val length = (e.members["length"] as? JsonNumber)?.token
            if (length != edge.length.toString()) c.bug("$path.length: Mermaid ${length ?: "null"}, merfolk ${edge.length}")
            val label = string(e, "label")
            val ours = edge.label
            if (label.isEmpty()) {
                if (ours != null) c.bug("$path.label: Mermaid none, merfolk ${quote(ours)}")
            } else if (ours == null) {
                c.bug("$path.label: Mermaid ${quote(label)}, merfolk none")
            } else {
                compareLabel("$path.label", label, ours, c)
            }
            if (optionalString(e, "labelType") == "markdown") c.bug("$path.labelType: markdown, not modelled by merfolk")
        }
    }

    /**
     * A cluster as the comparison sees it: [direction] by name (`TB`, `BT`, `LR`, `RL`) or null, and
     * [children] as element ids (`node:A`, `cluster:s`), in the model's order.
     */
    class Cluster(val id: String, val title: String, val direction: String?, val children: List<String>)

    /**
     * Mermaid's `subgraphs` against the model's clusters, both inner before outer: same count; per
     * subgraph `id` equal, `title` as a label, `dir` equal (`TD` counts as `TB`, `null` as none),
     * `labelType` not `markdown`, and `nodes` the same ids as the cluster's children, in any order. A model with no
     * clusters for a source that has some is one difference (the model does not have subgraphs yet).
     */
    fun compareSubgraphs(subgraphs: List<JsonValue>, clusters: List<Cluster>, c: Comparison) {
        if (subgraphs.isEmpty() && clusters.isEmpty()) return
        if (clusters.isEmpty()) {
            c.bug("subgraphs: Mermaid has ${subgraphs.size}, merfolk models none")
            return
        }
        if (subgraphs.size != clusters.size) c.bug("subgraphs: Mermaid has ${subgraphs.size}, merfolk ${clusters.size}")
        for (i in 0 until minOf(subgraphs.size, clusters.size)) {
            val g = subgraphs[i] as? JsonObject ?: throw JsonException("subgraphs[$i] is not an object")
            val cluster = clusters[i]
            val path = "subgraphs[$i]"
            for (key in g.members.keys.sorted()) {
                if (key !in SUBGRAPH_KEYS) c.bug("$path.$key: not modelled by merfolk")
            }
            val id = string(g, "id")
            if (id != cluster.id) c.bug("$path.id: Mermaid ${quote(id)}, merfolk ${quote(cluster.id)}")
            compareLabel("$path.title", string(g, "title"), cluster.title, c)
            if (optionalString(g, "labelType") == "markdown") c.bug("$path.labelType: markdown, not modelled by merfolk")
            val dir = when (val d = optionalString(g, "dir")) {
                "TD" -> "TB"
                else -> d
            }
            if (dir != cluster.direction) c.bug("$path.dir: Mermaid ${dir ?: "null"}, merfolk ${cluster.direction ?: "null"}")
            val nodes = array(g, "nodes").mapIndexed { j, n -> (n as? JsonString)?.value ?: throw JsonException("$path.nodes[$j] must be a string") }
            val members = cluster.children.map { it.substring(it.indexOf(':') + 1) }
            // As a set: Mermaid's order follows its grammar (`a1 --> a2` lists a2 first).
            if (nodes.sorted() != members.sorted()) {
                c.bug("$path.nodes: Mermaid ${nodes.joinToString(", ", "[", "]") { quote(it) }}, merfolk ${members.joinToString(", ", "[", "]") { quote(it) }}")
            }
        }
    }

    /**
     * A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk does, is the same string.
     * Mermaid's labels went through DOMPurify (`<` can come back as `&lt;`), which merfolk does not port,
     * so a difference where either side holds `<`, `>` or `&` counts as `html-label`.
     */
    private fun compareLabel(field: String, mermaid: String, ours: String, c: Comparison) {
        if (lineBreaks(mermaid) == ours) return
        val problem = "$field: Mermaid ${quote(mermaid)}, merfolk ${quote(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
    }

    /** Mermaid's name for a mark at the end of an edge: `arrow_open` for none. */
    private fun mermaidHead(head: EdgeHead): String = when (head) {
        EdgeHead.NONE -> "arrow_open"
        EdgeHead.ARROW -> "arrow_point"
        EdgeHead.CROSS -> "arrow_cross"
        EdgeHead.CIRCLE -> "arrow_circle"
    }

    // `animate`, `animation` and `interpolate` are recorded as FlowDB holds them (whatever edge data
    // gave), and merfolk keeps what Mermaid's renderer reads: `animate`'s truthiness, and the others'
    // String() when truthy (a falsy curve falls back to the default).

    /** JavaScript's truthiness of a recorded value; a missing one is false. */
    private fun truthy(v: JsonValue?): Boolean = when (v) {
        null, JsonNull -> false
        is JsonBool -> v.value
        is JsonString -> v.value.isNotEmpty()
        is JsonNumber -> v.token.any { it in '1'..'9' }
        else -> true
    }

    /** A recorded value as merfolk keeps it: its text when truthy, else null. */
    private fun scalarText(v: JsonValue?): String? = if (!truthy(v)) null else jsString(v)

    /** JavaScript's String() of a recorded value (a number's JSON token is already what String() gives). */
    private fun jsString(v: JsonValue?): String = when (v) {
        null, JsonNull -> "null"
        is JsonString -> v.value
        is JsonBool -> v.value.toString()
        is JsonNumber -> v.token
        is JsonArray -> v.items.joinToString(",") { if (it == JsonNull) "" else jsString(it) }
        is JsonObject -> "[object Object]"
    }

    /** An icon or image field: Mermaid's value (left out when not set) and merfolk's, exactly. */
    private fun compareText(field: String, mermaid: String?, ours: String?, c: Comparison) {
        if (mermaid != ours) c.bug("$field: Mermaid ${mermaid?.let { quote(it) } ?: "none"}, merfolk ${ours?.let { quote(it) } ?: "none"}")
    }

    /** `assetWidth` or `assetHeight`: Mermaid's number (left out when not set) and merfolk's, as numbers. */
    private fun compareNumber(field: String, mermaid: JsonValue?, ours: Double?, c: Comparison) {
        val value = when (mermaid) {
            null, JsonNull -> null
            is JsonNumber -> mermaid.token.toDouble()
            else -> throw JsonException("$field must be a number or null")
        }
        if (value != ours) c.bug("$field: Mermaid ${value ?: "none"}, merfolk ${ours ?: "none"}")
    }

    private fun hasHtml(s: String): Boolean = s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0

    /** `<br>`, `<br/>` and `<br />` (any case, any JavaScript white space before the `/`) become `\n`. */
    fun lineBreaks(s: String): String {
        if (s.indexOf('<') < 0) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '<' && i + 2 < s.length && (s[i + 1] == 'b' || s[i + 1] == 'B') && (s[i + 2] == 'r' || s[i + 2] == 'R')) {
                var j = i + 3
                while (j < s.length && CharClasses.isJsSpace(s[j])) j++
                if (j < s.length && s[j] == '/') j++
                if (j < s.length && s[j] == '>') {
                    out.append('\n')
                    i = j + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun quote(s: String): String = Json.write(JsonString(s)).removeSuffix("\n")

    private fun array(obj: JsonObject, key: String): List<JsonValue> =
        (obj.members[key] as? JsonArray)?.items ?: throw JsonException("$key must be an array")

    private fun string(obj: JsonObject, key: String): String =
        (obj.members[key] as? JsonString)?.value ?: throw JsonException("$key must be a string")

    private fun optionalString(obj: JsonObject, key: String): String? = when (val v = obj.members[key]) {
        null, JsonNull -> null
        is JsonString -> v.value
        else -> throw JsonException("$key must be a string or null")
    }

    /**
     * A normal run: a fixture pending in this language must record the category it gets now, so a
     * fixture that moves to another category (a `bug-*` one, say) cannot stay hidden behind an old
     * reason. Returns the failure, or null.
     */
    fun staleReason(fixture: Fixtures.Fixture, category: String): String? {
        if (Fixtures.LANGUAGE !in fixture.pendingIn) return null
        val recorded = fixture.pendingReason[Fixtures.LANGUAGE]
        if (recorded == category) return null
        return "pendingReason.${Fixtures.LANGUAGE} is ${recorded ?: "missing"} but the category is now $category; " +
            "run the ${Fixtures.LANGUAGE} regenerator and review the change"
    }

    /**
     * Regenerating: sets this language in `pendingIn` exactly when the fixture fails, and this
     * language's `pendingReason` entry to [category] while it fails. Other languages' entries stay as
     * they are; each key goes once no language is left in it. Returns whether `fixture.json` changed.
     */
    fun updateMarkers(fixture: Fixtures.Fixture, failing: Boolean, category: String): Boolean {
        val file = File(fixture.dir, "fixture.json")
        val text = file.readText(Charsets.UTF_8)
        val meta = Json.parse(text) as? JsonObject ?: throw JsonException("fixture.json is not an object")
        val pendingIn = Fixtures.LANGUAGES.filter { if (it == Fixtures.LANGUAGE) failing else it in fixture.pendingIn }
        val reasons = LinkedHashMap<String, JsonValue>()
        for (language in pendingIn) {
            val reason = if (language == Fixtures.LANGUAGE) category else fixture.pendingReason[language]
            if (reason != null) reasons[language] = JsonString(reason)
        }
        val members = LinkedHashMap(meta.members)
        if (pendingIn.isEmpty()) members.remove("pendingIn") else members["pendingIn"] = JsonArray(pendingIn.map { JsonString(it) })
        if (reasons.isEmpty()) members.remove("pendingReason") else members["pendingReason"] = JsonObject(reasons)
        val updated = Json.write(JsonObject(members))
        if (updated == text) return false
        file.writeText(updated, Charsets.UTF_8)
        return true
    }

    /** The summary table: fixtures with a `mermaidDb` stage by category, agreement first, then by count. */
    fun summary(categories: List<String>): String {
        val counts = HashMap<String, Int>()
        for (c in categories) counts[c] = (counts[c] ?: 0) + 1
        val rows = counts.entries.sortedWith(
            compareBy<Map.Entry<String, Int>> { if (it.key == AGREE) 0 else 1 }.thenByDescending { it.value }.thenBy { it.key },
        )
        val sb = StringBuilder("mermaid oracle (${Fixtures.LANGUAGE}): ${categories.size} fixtures, ${counts[AGREE] ?: 0} agree")
        for (row in rows) sb.append("\n  ").append(row.key.padEnd(28)).append(row.value.toString().padStart(5))
        return sb.toString()
    }
}
