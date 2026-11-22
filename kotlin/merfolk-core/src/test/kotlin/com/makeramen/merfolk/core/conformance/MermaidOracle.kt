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
    private val VERTEX_KEYS = listOf("id", "label", "labelType", "shape")
    private val EDGE_KEYS = listOf("end", "id", "label", "labelType", "length", "start", "stroke", "type")

    /** The fields merfolk models; any other field Mermaid recorded is a difference. */
    fun compareModel(db: JsonObject, model: FlowchartModel, c: Comparison) {
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("$key: not modelled by merfolk")
        }
        val subgraphs = array(db, "subgraphs")
        if (subgraphs.isNotEmpty()) c.bug("subgraphs: Mermaid has ${subgraphs.size}, merfolk models none")
        val classDefs = array(db, "classDefs")
        if (classDefs.isNotEmpty()) c.bug("classDefs: Mermaid has ${classDefs.size}, merfolk models none")
        val direction = when (val d = db.members["direction"]) {
            null, JsonNull -> "TB"
            is JsonString -> d.value
            else -> throw JsonException("direction must be a string or null")
        }
        if (direction != model.direction.name) c.bug("direction: Mermaid $direction, merfolk ${model.direction.name}")

        val vertices = array(db, "vertices")
        if (vertices.size != model.nodes.size) c.bug("vertices: Mermaid has ${vertices.size}, merfolk ${model.nodes.size}")
        for (i in 0 until minOf(vertices.size, model.nodes.size)) {
            val v = vertices[i] as? JsonObject ?: throw JsonException("vertices[$i] is not an object")
            val node = model.nodes[i]
            val path = "vertices[$i]"
            for (key in v.members.keys.sorted()) {
                if (key !in VERTEX_KEYS) c.bug("$path.$key: not modelled by merfolk")
            }
            val id = string(v, "id")
            if (id != node.id) c.bug("$path.id: Mermaid ${quote(id)}, merfolk ${quote(node.id)}")
            compareLabel(path, string(v, "label"), node.label, c)
            if (optionalString(v, "labelType") == "markdown") c.bug("$path.labelType: markdown, not modelled by merfolk")
            val shape = optionalString(v, "shape")
            val expected = when (node.shape) {
                NodeShape.RECTANGLE -> shape == null || shape == "square"
                NodeShape.ROUND -> shape == "round"
                NodeShape.STADIUM -> shape == "stadium"
                NodeShape.DIAMOND -> shape == "diamond"
                NodeShape.CIRCLE -> shape == "circle"
            }
            if (!expected) c.bug("$path.shape: Mermaid ${shape ?: "null"}, merfolk ${node.shape.name.lowercase()}")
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
            val type = optionalString(e, "type")
            val head = when (type) {
                "arrow_point" -> EdgeHead.ARROW
                "arrow_open" -> EdgeHead.NONE
                else -> null
            }
            if (head != edge.head) c.bug("$path.type: Mermaid ${type ?: "null"}, merfolk head ${edge.head.name.lowercase()}")
            val strokeName = optionalString(e, "stroke")
            val stroke = when (strokeName) {
                "normal" -> EdgeStroke.SOLID
                "dotted" -> EdgeStroke.DOTTED
                "thick" -> EdgeStroke.THICK
                else -> null
            }
            if (stroke != edge.stroke) c.bug("$path.stroke: Mermaid ${strokeName ?: "null"}, merfolk ${edge.stroke.name.lowercase()}")
            val length = (e.members["length"] as? JsonNumber)?.token
            if (length != edge.length.toString()) c.bug("$path.length: Mermaid ${length ?: "null"}, merfolk ${edge.length}")
            val label = string(e, "label")
            val ours = edge.label
            if (label.isEmpty()) {
                if (ours != null) c.bug("$path.label: Mermaid none, merfolk ${quote(ours)}")
            } else if (ours == null) {
                c.bug("$path.label: Mermaid ${quote(label)}, merfolk none")
            } else {
                compareLabel(path, label, ours, c)
            }
            if (optionalString(e, "labelType") == "markdown") c.bug("$path.labelType: markdown, not modelled by merfolk")
        }
    }

    /**
     * A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk does, is the same string.
     * Mermaid's labels went through DOMPurify (`<` can come back as `&lt;`), which merfolk does not port,
     * so a difference where either side holds `<`, `>` or `&` counts as `html-label`.
     */
    private fun compareLabel(path: String, mermaid: String, ours: String, c: Comparison) {
        if (lineBreaks(mermaid) == ours) return
        val problem = "$path.label: Mermaid ${quote(mermaid)}, merfolk ${quote(ours)}"
        if (hasHtml(mermaid) || hasHtml(ours)) c.html(problem) else c.bug(problem)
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
