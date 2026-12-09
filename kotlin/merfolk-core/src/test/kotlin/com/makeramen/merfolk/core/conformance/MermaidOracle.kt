package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.CharClasses
import com.makeramen.merfolk.core.DiagramDetector
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.Families
import com.makeramen.merfolk.core.MermaidSource
import com.makeramen.merfolk.core.EdgeHead
import com.makeramen.merfolk.core.EdgeStroke
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.NodeShape
import com.makeramen.merfolk.core.Severity
import java.io.File

// The `mermaidDb` stage: merfolk against Mermaid 12.2.0's recorded verdict and flowchart database
// (`mermaid-db.json`, written by tools/oracle/), following conformance/README.md ("The Mermaid oracle").
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/MermaidOracle.swift.

internal object MermaidOracle {
    const val STAGE = "mermaidDb"

    /** The harvested flowchart corpus. */
    const val FAMILY = "mermaid-flowchart"

    /**
     * The harvested corpora, one folder per family of the registry (`mermaid-` and its corpus name,
     * tools/oracle/), in registry order: their categories make the summary tables, and the
     * regenerators manage their markers.
     */
    val FAMILIES: List<String> = Families.ALL.map { "mermaid-" + it.corpusName }

    /** The harvested corpus fixture [name] is in, or null for a fixture in no oracle folder. */
    fun familyOf(name: String): String? {
        for (f in FAMILIES) {
            if (name.startsWith("$f/")) return f
        }
        return null
    }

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
        "unsupported-family",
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
        // Both reject, but merfolk only because one of its families is still a stub: not agreement
        // (the family's fixtures stay pending until it lands).
        if (!accepts && stubFamily(source) && rejectCategory(source, parsed.strict.diagnostics) == UNSUPPORTED_FAMILY) {
            return Check(UNSUPPORTED_FAMILY, listOf("merfolk does not parse this diagram type yet"), detail)
        }
        if (!accepts) return Check(AGREE, emptyList(), detail)
        val model = parsed.strict.model
            ?: return Check("bug-model-differs", listOf("strict mode has no model"), "")
        val db = Json.parse(File(fixture.dir, "mermaid-db.json").readText(Charsets.UTF_8)) as? JsonObject
            ?: throw JsonException("mermaid-db.json is not an object")
        val c = Comparison()
        FamilyConformance.of(model).compareDb(db, model, c)
        val category = when {
            c.problems.isEmpty() -> AGREE
            c.htmlOnly -> "html-label"
            else -> "bug-model-differs"
        }
        return Check(category, c.problems, c.problems.firstOrNull() ?: "")
    }

    /** A diagram type merfolk does not parse yet: `MF1001` for a source Mermaid detects as one. */
    const val UNSUPPORTED_FAMILY = "unsupported-family"

    /**
     * Whether [source] is a diagram type merfolk does not parse yet: Mermaid detects a type, and it is
     * not a family merfolk has, or its family is still a stub.
     */
    fun unsupportedFamily(source: String): Boolean {
        val src = MermaidSource(source)
        val detected = DiagramDetector.detect(src.detectionText, src.text) ?: return false
        val family = detected.family ?: return true
        return !Families.isSupported(family)
    }

    /** Whether Mermaid detects [source] as one of merfolk's families that is still a stub. */
    fun stubFamily(source: String): Boolean {
        val src = MermaidSource(source)
        val family = DiagramDetector.detect(src.detectionText, src.text)?.family ?: return false
        return !Families.isSupported(family)
    }

    /** Why strict mode rejects a source Mermaid accepts, from its first error. */
    fun rejectCategory(source: String, diagnostics: List<Diagnostic>): String {
        val d = diagnostics.firstOrNull { it.severity == Severity.ERROR } ?: return "bug-rejects-valid"
        val start = d.range.start
        fun at(prefix: String): Boolean = start >= 0 && start <= source.length && source.startsWith(prefix, start)
        if (d.code.code == "MF1001" && unsupportedFamily(source)) return UNSUPPORTED_FAMILY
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

    /**
     * Problems found so far; [htmlOnly] stays true while every one is a string holding HTML that the
     * DOMPurify model does not reach (`html-label`).
     */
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

        /**
         * Mermaid's string [mermaid] and merfolk's [ours], which differ ([problem] says how). They are
         * equal when Mermaid's is merfolk's as DOMPurify writes it ([DomPurify.sanitize], [sawTag] as
         * there); `html-label` when merfolk's holds HTML the model does not reach; else a real difference.
         */
        fun string(problem: String, mermaid: String?, ours: String?, sawTag: Boolean = false) {
            when (verdict(mermaid, ours, sawTag)) {
                SAME -> {}
                HTML -> html(problem)
                else -> bug(problem)
            }
        }

        /** Two lists of strings, which differ ([problem] says how): [string]'s rule, item by item. */
        fun strings(problem: String, mermaid: List<String?>, ours: List<String?>) {
            if (mermaid.size != ours.size) {
                bug(problem)
                return
            }
            var worst = SAME
            for (k in mermaid.indices) worst = maxOf(worst, verdict(mermaid[k], ours[k], false))
            when (worst) {
                SAME -> {}
                HTML -> html(problem)
                else -> bug(problem)
            }
        }
    }

    private const val SAME = 0
    private const val HTML = 1
    private const val DIFFERENT = 2

    /** [SAME], [HTML] or [DIFFERENT], as [Comparison.string] decides. */
    private fun verdict(mermaid: String?, ours: String?, sawTag: Boolean): Int {
        if (mermaid == ours) return SAME
        if (mermaid == null || ours == null) return DIFFERENT
        val sanitized = DomPurify.sanitize(ours, sawTag) ?: return HTML
        return if (sanitized == mermaid) SAME else DIFFERENT
    }

    private val TOP_KEYS = listOf("accDescr", "accTitle", "classDefs", "diagramType", "direction", "edgeDefaults", "edges", "subgraphs", "vertices")
    private val VERTEX_KEYS = listOf(
        "assetHeight", "assetWidth", "classes", "constraint", "form", "icon", "id", "img", "label", "labelType", "link", "linkTarget",
        "pos", "shape", "styles", "tooltip",
    )
    private val EDGE_KEYS = listOf(
        "animate", "animation", "classes", "end", "id", "interpolate", "isUserDefinedId", "label", "labelType", "length", "start",
        "stroke", "style", "type",
    )
    private val SUBGRAPH_KEYS = listOf("classes", "dir", "id", "labelType", "nodes", "title")

    /** The keys of a vertex whose id is a subgraph's: its styles and classes are the cluster's. */
    private val SUBGRAPH_VERTEX_KEYS = listOf("classes", "id", "label", "labelType", "shape", "styles")

    /** The fields merfolk models; any other field Mermaid recorded is a difference. */
    fun compareModel(db: JsonObject, model: FlowchartModel, c: Comparison) {
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("$key: not modelled by merfolk")
        }
        val subgraphs = array(db, "subgraphs")
        // A vertex whose id is a subgraph's carries the subgraph's styles and the classes it is drawn with.
        val subgraphVertices = HashMap<String, JsonObject>()
        for (v in array(db, "vertices")) {
            val o = v as? JsonObject ?: throw JsonException("vertices must be objects")
            subgraphVertices[string(o, "id")] = o
        }
        compareSubgraphs(
            subgraphs,
            model.clusters.map {
                Cluster(it.id, it.title, it.direction?.name, it.children, it.classes, it.styles, it.titleMarkdown)
            },
            c, subgraphVertices,
        )
        compareClassDefs(array(db, "classDefs"), model, c)
        compareEdgeDefaults(db.members["edgeDefaults"], model, c)
        compareOptional("accTitle", optionalString(db, "accTitle"), model.accTitle, c)
        compareOptional("accDescr", optionalString(db, "accDescr"), model.accDescr, c)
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
            compareLabelOf("$path.label", string(v, "label"), optionalString(v, "labelType"), node.label, node.labelMarkdown, c)
            compareStrings("$path.classes", stringList(v, "classes"), node.classes, c)
            compareStrings("$path.styles", stringList(v, "styles"), node.styles, c)
            compareOptional("$path.link", optionalString(v, "link"), node.click?.link, c)
            compareOptional("$path.linkTarget", optionalString(v, "linkTarget"), node.click?.target, c)
            val tooltip = optionalString(v, "tooltip")
            val ours = node.tooltip
            if (tooltip != null && ours != null) {
                compareLabel("$path.tooltip", tooltip, ours, c, false)
            } else {
                compareOptional("$path.tooltip", tooltip, ours, c)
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
            compareStrings("$path.classes", stringList(e, "classes"), edge.classes, c)
            compareStrings("$path.style", stringList(e, "style"), edge.styles, c)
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
            // Mermaid's `interpolate`, from `linkStyle` or edge data's `curve`: its text when truthy.
            val interpolate = scalarText(e.members["interpolate"])
            if (interpolate != edge.interpolate) {
                c.bug("$path.interpolate: Mermaid ${interpolate ?: "null"}, merfolk ${edge.interpolate ?: "null"}")
            }
            val length = (e.members["length"] as? JsonNumber)?.token
            if (length != edge.length.toString()) c.bug("$path.length: Mermaid ${length ?: "null"}, merfolk ${edge.length}")
            val label = string(e, "label")
            val labelType = optionalString(e, "labelType")
            val ours = if (labelType == "markdown") edge.labelMarkdown else edge.label
            if (label.isEmpty()) {
                if (ours != null) c.bug("$path.label: Mermaid none, merfolk ${quote(ours)}")
            } else if (ours == null) {
                c.bug("$path.label: Mermaid ${quote(label)}, merfolk none")
            } else {
                compareLabelOf("$path.label", label, labelType, edge.label ?: "", edge.labelMarkdown, c)
            }
        }
    }

    /**
     * A cluster as the comparison sees it: [direction] by name (`TB`, `BT`, `LR`, `RL`) or null, and
     * [children] as element ids (`node:A`, `cluster:s`), in the model's order.
     */
    class Cluster(
        val id: String,
        val title: String,
        val direction: String?,
        val children: List<String>,
        val classes: List<String> = emptyList(),
        val styles: List<String> = emptyList(),
        val titleMarkdown: String? = null,
    )

    /**
     * Mermaid's `subgraphs` against the model's clusters, both inner before outer: same count; per
     * subgraph `id` equal, `title` as a label, `dir` equal (`TD` counts as `TB`, `null` as none),
     * `labelType` not `markdown`, and `nodes` the same ids as the cluster's children, in any order. A model with no
     * clusters for a source that has some is one difference (the model does not have subgraphs yet).
     */
    fun compareSubgraphs(subgraphs: List<JsonValue>, clusters: List<Cluster>, c: Comparison, vertices: Map<String, JsonObject> = emptyMap()) {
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
            compareLabelOf("$path.title", string(g, "title"), optionalString(g, "labelType"), cluster.title, cluster.titleMarkdown, c)
            // Drawn with the classes and styles of the vertex with its id, when there is one (FlowDB.getData).
            val vertex = vertices[id]
            if (vertex != null) {
                val vpath = "vertex ${quote(id)}"
                for (key in vertex.members.keys.sorted()) {
                    if (key !in SUBGRAPH_VERTEX_KEYS) c.bug("$vpath.$key: not modelled by merfolk")
                }
                compareStrings("$vpath.classes", stringList(vertex, "classes"), cluster.classes, c)
                compareStrings("$vpath.styles", stringList(vertex, "styles"), cluster.styles, c)
            } else {
                compareStrings("$path.classes", stringList(g, "classes"), cluster.classes, c)
                if (cluster.styles.isNotEmpty()) c.bug("$path.styles: Mermaid none, merfolk ${cluster.styles}")
            }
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

    /** `classDefs`, in order: id, styles and text styles exactly. */
    private fun compareClassDefs(defs: List<JsonValue>, model: FlowchartModel, c: Comparison) {
        if (defs.size != model.classDefs.size) c.bug("classDefs: Mermaid has ${defs.size}, merfolk ${model.classDefs.size}")
        for (i in 0 until minOf(defs.size, model.classDefs.size)) {
            val d = defs[i] as? JsonObject ?: throw JsonException("classDefs[$i] is not an object")
            val ours = model.classDefs[i]
            val id = string(d, "id")
            if (id != ours.id) c.bug("classDefs[$i].id: Mermaid ${quote(id)}, merfolk ${quote(ours.id)}")
            compareStrings("classDefs[$i].styles", stringList(d, "styles"), ours.styles, c)
            compareStrings("classDefs[$i].textStyles", stringList(d, "textStyles"), ours.textStyles, c)
        }
    }

    /** `edgeDefaults` (from `linkStyle default`): present exactly when the model has a default style or curve. */
    private fun compareEdgeDefaults(value: JsonValue?, model: FlowchartModel, c: Comparison) {
        if (value == null || value == JsonNull) {
            if (model.defaultInterpolate != null || model.defaultEdgeStyles.isNotEmpty()) {
                c.bug("edgeDefaults: Mermaid none, merfolk ${model.defaultInterpolate} ${model.defaultEdgeStyles}")
            }
            return
        }
        val d = value as? JsonObject ?: throw JsonException("edgeDefaults is not an object")
        compareOptional("edgeDefaults.interpolate", optionalString(d, "interpolate"), model.defaultInterpolate, c)
        compareStrings("edgeDefaults.style", stringList(d, "style"), model.defaultEdgeStyles, c)
    }

    private fun compareOptional(field: String, mermaid: String?, ours: String?, c: Comparison) {
        if (mermaid == ours) return
        c.bug("$field: Mermaid ${mermaid?.let { quote(it) } ?: "none"}, merfolk ${ours?.let { quote(it) } ?: "none"}")
    }

    private fun compareStrings(field: String, mermaid: List<String>, ours: List<String>, c: Comparison) {
        if (mermaid == ours) return
        c.bug("$field: Mermaid ${mermaid.joinToString(", ", "[", "]") { quote(it) }}, merfolk ${ours.joinToString(", ", "[", "]") { quote(it) }}")
    }

    /** A string list key that may be missing (an empty list). */
    private fun stringList(obj: JsonObject, key: String): List<String> {
        val v = obj.members[key] ?: return emptyList()
        val a = v as? JsonArray ?: throw JsonException("$key must be an array")
        return a.items.mapIndexed { j, n -> (n as? JsonString)?.value ?: throw JsonException("$key[$j] must be a string") }
    }

    /**
     * A label of the given Mermaid `labelType`: a Markdown one is compared with the model's Markdown source
     * (and the model must have one), any other with the label as drawn (and the model must have none).
     */
    private fun compareLabelOf(field: String, mermaid: String, labelType: String?, ours: String, oursMarkdown: String?, c: Comparison) {
        if (labelType == "markdown") {
            if (oursMarkdown == null) {
                c.bug("$field: Mermaid has a Markdown string, merfolk plain text")
                return
            }
            compareLabel(field, mermaid, oursMarkdown, c, false)
            return
        }
        if (oursMarkdown != null) c.bug("$field: Mermaid has plain text, merfolk a Markdown string")
        compareLabel(field, mermaid, ours, c)
    }

    /**
     * A label matches when Mermaid's, with `<br>` turned into `\n` as merfolk does (unless [breaks] is
     * false), is merfolk's, or merfolk's as DOMPurify writes it ([Comparison.string]). When Mermaid's
     * held a `<br>`, DOMPurify saw a `<` that merfolk's label, with a line break there, no longer holds.
     */
    private fun compareLabel(field: String, mermaid: String, ours: String, c: Comparison, breaks: Boolean = true) {
        val drawn = if (breaks) lineBreaks(mermaid) else mermaid
        if (drawn == ours) return
        c.string("$field: Mermaid ${quote(mermaid)}, merfolk ${quote(ours)}", drawn, ours, drawn != mermaid)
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

    /**
     * The summary table of one corpus: its fixtures by category, agreement first, then by count. The
     * flowchart corpus's first line reads as it did before families: `mermaid oracle (kotlin): …`.
     */
    fun summary(categories: List<String>, family: String = FAMILY): String {
        val counts = HashMap<String, Int>()
        for (c in categories) counts[c] = (counts[c] ?: 0) + 1
        val rows = counts.entries.sortedWith(
            compareBy<Map.Entry<String, Int>> { if (it.key == AGREE) 0 else 1 }.thenByDescending { it.value }.thenBy { it.key },
        )
        val which = if (family == FAMILY) "" else ", " + family.removePrefix("mermaid-")
        val sb = StringBuilder("mermaid oracle$which (${Fixtures.LANGUAGE}): ${categories.size} fixtures, ${counts[AGREE] ?: 0} agree")
        for (row in rows) sb.append("\n  ").append(row.key.padEnd(28)).append(row.value.toString().padStart(5))
        return sb.toString()
    }
}
