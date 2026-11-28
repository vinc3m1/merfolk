package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.ClassMemberModel
import com.makeramen.merfolk.core.ClassModel
import com.makeramen.merfolk.core.ClassRelationType
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.ClassFamily

// The class family's conformance hooks (see FamilyConformance.kt).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Class/ClassConformance.swift.
//
// `model.json` writes the model in Mermaid's field order. The `mermaidDb` comparison builds, from the
// model, the projection tools/oracle/families.mjs records from Mermaid's ClassDB (`projectClass`, then
// the class family's `compact`: null, false, empty lists and empty objects left out, the listed keys
// kept), and compares the two trees. A difference in a string where either side holds `<`, `>` or `&`
// is `html-label` (Mermaid's DOMPurify, not ported); any other is a real difference.

internal object ClassConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = ClassFamily

    private val ALWAYS = setOf("diagramType", "classes", "relations", "direction", "id", "label", "id1", "id2", "type1", "type2", "lineType")

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as ClassModel
        val o = LinkedHashMap<String, JsonValue>()
        o["type"] = JsonString("class")
        o["direction"] = JsonString(m.direction.name)
        o["classes"] = JsonArray(
            m.classes.map { c ->
                val n = LinkedHashMap<String, JsonValue>()
                n["id"] = JsonString(c.id)
                n["elementId"] = JsonString(c.elementId)
                n["label"] = JsonString(c.label)
                if (c.type.isNotEmpty()) n["type"] = JsonString(c.type)
                n["range"] = Fixtures.rangeJson(c.range)
                if (c.annotations.isNotEmpty()) n["annotations"] = strings(c.annotations)
                if (c.members.isNotEmpty()) n["members"] = JsonArray(c.members.map { memberJson(it) })
                if (c.methods.isNotEmpty()) n["methods"] = JsonArray(c.methods.map { memberJson(it) })
                if (c.cssClasses != "default") n["cssClasses"] = JsonString(c.cssClasses)
                if (c.styles.isNotEmpty()) n["styles"] = strings(c.styles)
                c.parent?.let { n["parent"] = JsonString(it) }
                c.link?.let { n["link"] = JsonString(it) }
                c.linkTarget?.let { n["linkTarget"] = JsonString(it) }
                c.callback?.let {
                    n["callback"] = JsonString(it)
                    n["callbackArgs"] = strings(c.callbackArgs)
                }
                c.tooltip?.let { n["tooltip"] = JsonString(it) }
                JsonObject(n)
            },
        )
        o["relations"] = JsonArray(
            m.relations.map { r ->
                val e = LinkedHashMap<String, JsonValue>()
                e["elementId"] = JsonString(r.elementId)
                e["id1"] = JsonString(r.id1)
                e["id2"] = JsonString(r.id2)
                e["type1"] = JsonString(r.type1.mermaidName)
                e["type2"] = JsonString(r.type2.mermaidName)
                e["line"] = JsonString(if (r.dotted) "dotted" else "solid")
                if (r.title1 != "none") e["cardinality1"] = JsonString(r.title1)
                if (r.title2 != "none") e["cardinality2"] = JsonString(r.title2)
                r.title?.let { e["label"] = JsonString(it) }
                e["range"] = Fixtures.rangeJson(r.range)
                JsonObject(e)
            },
        )
        if (m.notes.isNotEmpty()) {
            o["notes"] = JsonArray(
                m.notes.map { n ->
                    val j = LinkedHashMap<String, JsonValue>()
                    j["id"] = JsonString(n.id)
                    n.forClass?.let { j["for"] = JsonString(it) }
                    j["text"] = JsonString(n.text)
                    n.parent?.let { j["parent"] = JsonString(it) }
                    j["range"] = Fixtures.rangeJson(n.range)
                    JsonObject(j)
                },
            )
        }
        if (m.namespaces.isNotEmpty()) {
            o["namespaces"] = JsonArray(
                m.namespaces.map { ns ->
                    val j = LinkedHashMap<String, JsonValue>()
                    j["id"] = JsonString(ns.id)
                    j["label"] = JsonString(ns.label)
                    ns.parent?.let { j["parent"] = JsonString(it) }
                    j["explicit"] = JsonBool(ns.explicit)
                    j["classes"] = strings(ns.classes)
                    if (ns.notes.isNotEmpty()) j["notes"] = strings(ns.notes)
                    if (ns.children.isNotEmpty()) j["children"] = strings(ns.children)
                    j["range"] = Fixtures.rangeJson(ns.range)
                    JsonObject(j)
                },
            )
        }
        if (m.interfaces.isNotEmpty()) {
            o["interfaces"] = JsonArray(
                m.interfaces.map { i ->
                    JsonObject(linkedMapOf("id" to JsonString(i.id), "label" to JsonString(i.label), "classId" to JsonString(i.classId), "range" to Fixtures.rangeJson(i.range)))
                },
            )
        }
        if (m.classDefs.isNotEmpty()) {
            o["classDefs"] = JsonArray(
                m.classDefs.map { d -> JsonObject(linkedMapOf("id" to JsonString(d.id), "styles" to strings(d.styles), "textStyles" to strings(d.textStyles))) },
            )
        }
        m.accTitle?.let { o["accTitle"] = JsonString(it) }
        m.accDescr?.let { o["accDescr"] = JsonString(it) }
        m.title?.let { o["title"] = JsonString(it) }
        val cfg = m.config
        if (cfg.hideEmptyMembersBox || !cfg.hierarchicalNamespaces || cfg.nodeSpacing != null || cfg.rankSpacing != null) {
            val j = LinkedHashMap<String, JsonValue>()
            if (cfg.hideEmptyMembersBox) j["hideEmptyMembersBox"] = JsonBool(true)
            if (!cfg.hierarchicalNamespaces) j["hierarchicalNamespaces"] = JsonBool(false)
            cfg.nodeSpacing?.let { j["nodeSpacing"] = Json.decimalOrNull(it) }
            cfg.rankSpacing?.let { j["rankSpacing"] = Json.decimalOrNull(it) }
            o["config"] = JsonObject(j)
        }
        return JsonObject(o)
    }

    private fun strings(list: List<String>): JsonValue = JsonArray(list.map { JsonString(it) })

    private fun memberJson(m: ClassMemberModel): JsonValue {
        val j = LinkedHashMap<String, JsonValue>()
        j["text"] = JsonString(m.displayText)
        j["id"] = JsonString(m.id)
        if (m.visibility.isNotEmpty()) j["visibility"] = JsonString(m.visibility)
        if (m.classifier.isNotEmpty()) j["classifier"] = JsonString(m.classifier)
        m.parameters?.let { j["parameters"] = JsonString(it) }
        m.returnType?.let { if (it.isNotEmpty()) j["returnType"] = JsonString(it) }
        return JsonObject(j)
    }

    /** Scene element order: classes, notes, interfaces; then note links and relations; then namespaces. */
    override fun elementIds(model: DiagramModel): List<String> {
        val m = model as ClassModel
        val ids = ArrayList<String>()
        for (c in m.classes) ids.add(c.elementId)
        for (n in m.notes) ids.add(n.elementId)
        for (i in m.interfaces) ids.add(i.elementId)
        val classIds = HashSet<String>()
        for (c in m.classes) classIds.add(c.id)
        for (n in m.notes) {
            val f = n.forClass
            if (f != null && f in classIds) ids.add("link:" + n.id)
        }
        for (r in m.relations) ids.add(r.elementId)
        for (ns in m.namespaces) if (m.config.hierarchicalNamespaces || ns.explicit) ids.add(ns.elementId)
        return ids
    }

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val ours = strip(projection(model as ClassModel))
        diff("", db, ours, c)
    }

    /** What families.mjs's `projectClass` records for [m], every key. */
    fun projection(m: ClassModel): JsonObject {
        fun s(v: String?): JsonValue = if (v == null) JsonNull else JsonString(v)
        fun member(x: ClassMemberModel): JsonValue = JsonObject(
            mapOf(
                "classifier" to JsonString(x.classifier),
                "id" to JsonString(x.id),
                "memberType" to JsonString(if (x.isMethod) "method" else "attribute"),
                "parameters" to s(x.parameters),
                "returnType" to s(x.returnType),
                "text" to JsonString(x.mermaidText),
                "visibility" to JsonString(x.visibility),
            ),
        )
        val classes = m.classes.map { c ->
            JsonObject(
                mapOf(
                    "annotations" to strings(c.annotations),
                    "cssClasses" to strings(splitSpaces(c.cssClasses)),
                    "haveCallback" to JsonBool(c.haveCallback),
                    "id" to JsonString(c.id),
                    "label" to JsonString(c.label),
                    "link" to s(c.link),
                    "linkTarget" to s(c.linkTarget),
                    "members" to JsonArray(c.members.map { member(it) }),
                    "methods" to JsonArray(c.methods.map { member(it) }),
                    "parent" to s(c.parent),
                    "styles" to strings(c.styles),
                    "text" to JsonString(c.text),
                    "tooltip" to s(c.tooltip),
                    "type" to JsonString(c.type),
                ),
            )
        }
        fun relationName(t: ClassRelationType): String = t.mermaidName
        val relations = m.relations.map { r ->
            JsonObject(
                mapOf(
                    "id1" to JsonString(r.id1),
                    "id2" to JsonString(r.id2),
                    "lineType" to JsonString(if (r.dotted) "DOTTED_LINE" else "LINE"),
                    "relationTitle1" to JsonString(r.title1),
                    "relationTitle2" to JsonString(r.title2),
                    "style" to JsonArray(emptyList()),
                    "title" to s(r.title),
                    "type1" to JsonString(relationName(r.type1)),
                    "type2" to JsonString(relationName(r.type2)),
                ),
            )
        }
        val notes = m.notes.map { n ->
            JsonObject(mapOf("class" to s(n.forClass), "id" to JsonString(n.id), "parent" to s(n.parent), "text" to JsonString(n.text)))
        }
        val namespaces = m.namespaces.map { ns ->
            JsonObject(
                mapOf(
                    "children" to strings(ns.children),
                    "classes" to strings(ns.classes),
                    "explicit" to JsonBool(ns.explicit),
                    "id" to JsonString(ns.id),
                    "label" to JsonString(ns.label),
                    "notes" to strings(ns.notes),
                    "parent" to s(ns.parent),
                ),
            )
        }
        val defs = m.classDefs.map { d -> JsonObject(mapOf("id" to JsonString(d.id), "styles" to strings(d.styles), "textStyles" to strings(d.textStyles))) }
        val interfaces = m.interfaces.map { i -> JsonObject(mapOf("classId" to JsonString(i.classId), "id" to JsonString(i.id), "label" to JsonString(i.label))) }
        return JsonObject(
            mapOf(
                "accDescr" to s(m.accDescr?.takeIf { it.isNotEmpty() }),
                "accTitle" to s(m.accTitle?.takeIf { it.isNotEmpty() }),
                "title" to JsonNull,
                "classDefs" to JsonArray(defs),
                "classes" to JsonArray(classes),
                "diagramType" to JsonString("classDiagram"),
                "direction" to JsonString(m.direction.name),
                "interfaces" to JsonArray(interfaces),
                "namespaces" to JsonArray(namespaces),
                "notes" to JsonArray(notes),
                "relations" to JsonArray(relations),
            ),
        )
    }

    /** JavaScript's `s.trim().split(/\s+/).filter(x => x.length > 0)` for ASCII white space. */
    private fun splitSpaces(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in s) {
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                if (sb.isNotEmpty()) out.add(sb.toString())
                sb.setLength(0)
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    /** families.mjs's `strip`: null, false, empty lists and empty objects left out, except [ALWAYS] keys. */
    private fun strip(v: JsonValue): JsonValue = when (v) {
        is JsonArray -> JsonArray(v.items.map { strip(it) })
        is JsonObject -> {
            val out = LinkedHashMap<String, JsonValue>()
            for ((k, x) in v.members) {
                val sv = strip(x)
                val empty = sv is JsonNull || sv == JsonBool(false) || (sv is JsonArray && sv.items.isEmpty()) ||
                    (sv is JsonObject && sv.members.isEmpty())
                if (k in ALWAYS || !empty) out[k] = sv
            }
            JsonObject(out)
        }
        else -> v
    }

    private fun hasHtml(s: String): Boolean = s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0

    /** Adds each difference between Mermaid's [a] and merfolk's [b] at [path] to [c]. */
    private fun diff(path: String, a: JsonValue, b: JsonValue, c: MermaidOracle.Comparison, plain: Boolean = false) {
        // A class whose Mermaid side has `&lt;` or `&gt;` went through DOMPurify somewhere (a member
        // line `A : <<x>>` loses its annotation to it): every difference in it counts as HTML.
        val inHtml = !plain && (path.startsWith("classes[") && path.endsWith("]") && path.indexOf('.') < 0 && htmlIn(a))
        if (inHtml) {
            val probe = MermaidOracle.Comparison()
            diff(path, a, b, probe, true)
            for (p in probe.problems) c.html(p)
            return
        }
        if (a is JsonObject && b is JsonObject) {
            for (k in (a.members.keys + b.members.keys).toSortedSet()) {
                val x = a.members[k]
                val y = b.members[k]
                val p = if (path.isEmpty()) k else "$path.$k"
                if (x == null) {
                    val only = "$p: only merfolk has ${Json.write(y ?: JsonNull).trim()}"
                    if (y != null && htmlIn(y)) c.html(only) else c.bug(only)
                } else if (y == null) {
                    if (htmlIn(x)) c.html("$p: only Mermaid has it") else c.bug("$p: only Mermaid has ${Json.write(x).trim()}")
                } else {
                    diff(p, x, y, c)
                }
            }
            return
        }
        if (a is JsonArray && b is JsonArray) {
            if (a.items.size != b.items.size) {
                c.bug("$path: Mermaid has ${a.items.size}, merfolk ${b.items.size}")
                return
            }
            for (i in a.items.indices) diff("$path[$i]", a.items[i], b.items[i], c)
            return
        }
        if (a == b) return
        val problem = "$path: Mermaid ${Json.write(a).trim()}, merfolk ${Json.write(b).trim()}"
        if ((a is JsonString && hasHtml(a.value)) || (b is JsonString && hasHtml(b.value))) c.html(problem) else c.bug(problem)
    }

    private fun htmlIn(v: JsonValue): Boolean = when (v) {
        is JsonString -> hasHtml(v.value)
        is JsonArray -> v.items.any { htmlIn(it) }
        is JsonObject -> v.members.values.any { htmlIn(it) }
        else -> false
    }
}
