package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.GitCommitType
import com.makeramen.merfolk.core.GitGraphFamily
import com.makeramen.merfolk.core.GitGraphModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.DiagramFamily

// The git graph family's conformance hooks (see FamilyConformance.kt).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/GitGraph/GitGraphConformance.swift.
//
// `model.json` writes the model in Mermaid's field order. The `mermaidDb` comparison builds, from the
// model, the projection tools/oracle/families.mjs records from Mermaid's git graph database
// (`projectGit`, then the family's `compact`: null, false, empty lists and empty objects left out, the
// listed keys kept), with the same renaming of made-up ids: an id `<seq>-` and seven hex digits on the
// commit with that seq (not a merge with its own id) becomes `generated-<seq>` wherever it appears.
// Mermaid's ids are random and merfolk's derived, so only their form is compared. A difference in a
// string where either side holds `<`, `>` or `&` is `html-label` (Mermaid's DOMPurify, not ported).

internal object GitGraphConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = GitGraphFamily

    private val ALWAYS = setOf(
        "diagramType", "commits", "branches", "config", "direction", "currentBranch", "id", "type", "parents", "branch", "seq",
        "name", "mainBranchName", "showBranches", "showCommitLabel", "rotateCommitLabel", "parallelCommits", "mainBranchOrder",
        "message",
    )

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as GitGraphModel
        val o = LinkedHashMap<String, JsonValue>()
        o["type"] = JsonString("gitGraph")
        o["direction"] = JsonString(m.direction.name)
        o["commits"] = JsonArray(
            m.commits.map { c ->
                val j = LinkedHashMap<String, JsonValue>()
                j["id"] = JsonString(c.id)
                j["elementId"] = JsonString(c.elementId)
                if (c.generatedId) j["generatedId"] = JsonBool(true)
                j["seq"] = Json.integer(c.seq)
                j["type"] = JsonString(c.type.name)
                c.customType?.let { j["customType"] = JsonString(it.name) }
                if (c.customId) j["customId"] = JsonBool(true)
                if (c.message.isNotEmpty()) j["message"] = JsonString(c.message)
                if (c.tags.isNotEmpty()) j["tags"] = strings(c.tags)
                j["parents"] = strings(c.parents)
                j["branch"] = JsonString(c.branch)
                c.mergedBranch?.let { j["mergedBranch"] = JsonString(it) }
                c.pickedCommit?.let { j["pickedCommit"] = JsonString(it) }
                j["range"] = Fixtures.rangeJson(c.range)
                JsonObject(j)
            },
        )
        o["branches"] = JsonArray(
            m.branches.map { b ->
                val j = LinkedHashMap<String, JsonValue>()
                j["name"] = JsonString(b.name)
                j["elementId"] = JsonString(b.elementId)
                j["order"] = order(b.order)
                b.head?.let { j["head"] = JsonString(it) }
                b.range?.let { j["range"] = Fixtures.rangeJson(it) }
                JsonObject(j)
            },
        )
        o["currentBranch"] = JsonString(m.currentBranch)
        m.head?.let { o["head"] = JsonString(it) }
        val cfg = m.config
        if (cfg.mainBranchName != "main" || cfg.mainBranchOrder != 0.0 || !cfg.showBranches || !cfg.showCommitLabel ||
            !cfg.rotateCommitLabel || cfg.parallelCommits
        ) {
            val j = LinkedHashMap<String, JsonValue>()
            if (cfg.mainBranchName != "main") j["mainBranchName"] = JsonString(cfg.mainBranchName)
            if (cfg.mainBranchOrder != 0.0) j["mainBranchOrder"] = order(cfg.mainBranchOrder)
            if (!cfg.showBranches) j["showBranches"] = JsonBool(false)
            if (!cfg.showCommitLabel) j["showCommitLabel"] = JsonBool(false)
            if (!cfg.rotateCommitLabel) j["rotateCommitLabel"] = JsonBool(false)
            if (cfg.parallelCommits) j["parallelCommits"] = JsonBool(true)
            o["config"] = JsonObject(j)
        }
        m.accTitle?.let { o["accTitle"] = JsonString(it) }
        m.accDescr?.let { o["accDescr"] = JsonString(it) }
        m.title?.let { o["title"] = JsonString(it) }
        m.frontmatterTitle?.let { o["frontmatterTitle"] = JsonString(it) }
        if (m.themeVariables.isNotEmpty()) {
            o["themeVariables"] = JsonArray(
                m.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to Fixtures.rangeJson(v.range)))
                },
            )
        }
        return JsonObject(o)
    }

    /** An order: a decimal, or for one `model.json` cannot write (infinite, 10^15 or more) JavaScript's String() of it. */
    private fun order(d: Double): JsonValue =
        if (d.isFinite() && kotlin.math.abs(d) < 1e15) Json.decimal(d) else JsonString(JsNumber.string(d))

    /** A number as families.mjs's `plain` records it: finite as a number, otherwise its String(). */
    private fun plainNumber(d: Double): JsonValue = if (d.isFinite()) JsonNumber(JsNumber.string(d)) else JsonString(JsNumber.string(d))

    /**
     * Mermaid's `mainBranchOrder` as its branch sort reads it (`a.order - b.order`): JavaScript's
     * Number() of the value, recorded as `plain` records a number; a value that is NaN as it is.
     */
    private fun sortOrder(v: JsonValue): JsonValue {
        val d = when (v) {
            is JsonNumber -> JsNumber.parse(v.token)
            is JsonString -> JsNumber.parse(v.value)
            is JsonBool -> if (v.value) 1.0 else 0.0
            else -> null
        }
        if (d == null || d.isNaN()) return v
        return plainNumber(d)
    }

    private fun strings(list: List<String>): JsonValue = JsonArray(list.map { JsonString(it) })

    override fun elementIds(model: DiagramModel): List<String> = GitGraphFamily.elementIds(model as GitGraphModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val ours = strip(projection(model as GitGraphModel))
        diff("", truthyConfig(db), ours, c)
    }

    /**
     * Mermaid's settings as JavaScript reads them: its renderer tests the four flags for truth, so a
     * flag given as a string or a number is compared as true or false, and its branch sort subtracts
     * `mainBranchOrder`, so that is compared as a number ([sortOrder]).
     */
    private fun truthyConfig(db: JsonObject): JsonObject {
        val config = db.members["config"] as? JsonObject ?: return db
        val flags = LinkedHashMap<String, JsonValue>()
        for ((k, v) in config.members) {
            flags[k] = if (k == "mainBranchName") v else if (k == "mainBranchOrder") sortOrder(v) else JsonBool(truthy(v))
        }
        val out = LinkedHashMap(db.members)
        out["config"] = JsonObject(flags)
        return JsonObject(out)
    }

    private fun truthy(v: JsonValue): Boolean = when (v) {
        is JsonBool -> v.value
        is JsonString -> v.value.isNotEmpty()
        is JsonNumber -> v.token.toDoubleOrNull().let { it != null && it != 0.0 && !it.isNaN() }
        is JsonNull -> false
        else -> true
    }

    /** What families.mjs's `projectGit` records for [m], every key, made-up ids renamed. */
    fun projection(m: GitGraphModel): JsonObject {
        fun s(v: String?): JsonValue = if (v == null) JsonNull else JsonString(v)
        val renamed = HashMap<String, String>()
        for (c in m.commits) {
            if (madeUp(c.id, c.seq) && !(c.type == GitCommitType.MERGE && c.customId)) renamed[c.id] = "generated-${c.seq}"
        }
        fun rename(id: String?): JsonValue {
            if (id == null) return JsonNull
            renamed[id]?.let { return JsonString(it) }
            return JsonString(renameInside(id, renamed))
        }
        val commits = m.commits.map { c ->
            JsonObject(
                mapOf(
                    "branch" to JsonString(c.branch),
                    "customId" to JsonBool(c.customId),
                    "customType" to s(c.customType?.name),
                    "id" to rename(c.id),
                    "message" to JsonString(c.message),
                    "parents" to JsonArray(c.parents.map { rename(it) }),
                    "seq" to Json.integer(c.seq),
                    "tags" to JsonArray(c.tags.map { rename(it) }),
                    "type" to JsonString(c.type.name),
                ),
            )
        }
        val branches = m.branches.map { b -> JsonObject(mapOf("head" to rename(b.head), "name" to JsonString(b.name))) }
        val cfg = m.config
        val config = JsonObject(
            mapOf(
                "mainBranchName" to JsonString(cfg.mainBranchName),
                "mainBranchOrder" to plainNumber(cfg.mainBranchOrder),
                "parallelCommits" to JsonBool(cfg.parallelCommits),
                "rotateCommitLabel" to JsonBool(cfg.rotateCommitLabel),
                "showBranches" to JsonBool(cfg.showBranches),
                "showCommitLabel" to JsonBool(cfg.showCommitLabel),
            ),
        )
        return JsonObject(
            mapOf(
                "accDescr" to s(m.accDescr),
                "accTitle" to s(m.accTitle),
                "title" to s(m.title),
                "branches" to JsonArray(branches),
                "commits" to JsonArray(commits),
                "config" to config,
                "currentBranch" to JsonString(m.currentBranch),
                "diagramType" to JsonString("gitGraph"),
                "direction" to JsonString(m.direction.name),
                "head" to rename(m.head),
            ),
        )
    }

    /** `^(\d+)-[0-9a-f]{7}$` with the digits [seq]. */
    private fun madeUp(id: String, seq: Int): Boolean {
        val dash = id.indexOf('-')
        if (dash <= 0 || id.length != dash + 8) return false
        for (i in 0 until dash) if (id[i] !in '0'..'9') return false
        for (i in dash + 1 until id.length) if (id[i] !in '0'..'9' && id[i] !in 'a'..'f') return false
        return id.substring(0, dash) == seq.toString()
    }

    /** `s.replace(/\d+-[0-9a-f]{7}/g, …)`: each such run that is a renamed id becomes its new name. */
    private fun renameInside(s: String, renamed: Map<String, String>): String {
        if (renamed.isEmpty()) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] in '0'..'9') {
                var d = i
                while (d < s.length && s[d] in '0'..'9') d++
                if (d < s.length && s[d] == '-' && d + 8 <= s.length) {
                    var ok = true
                    for (q in d + 1 until d + 8) if (s[q] !in '0'..'9' && s[q] !in 'a'..'f') ok = false
                    if (ok) {
                        val token = s.substring(i, d + 8)
                        out.append(renamed[token] ?: token)
                        i = d + 8
                        continue
                    }
                }
                out.append(s, i, d)
                i = d
                continue
            }
            out.append(s[i])
            i++
        }
        return out.toString()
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
    private fun diff(path: String, a: JsonValue, b: JsonValue, c: MermaidOracle.Comparison) {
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
