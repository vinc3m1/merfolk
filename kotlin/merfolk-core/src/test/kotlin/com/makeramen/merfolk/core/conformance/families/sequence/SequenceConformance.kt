package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.JsObject
import com.makeramen.merfolk.core.JsValue
import com.makeramen.merfolk.core.SequenceEvent
import com.makeramen.merfolk.core.SequenceEventKind
import com.makeramen.merfolk.core.SequenceKinds
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.SequenceNotePlacement
import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.SequenceFamily

// The sequence family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's database (tools/oracle/families.mjs, projectSequence).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Sequence/SequenceConformance.swift.

internal object SequenceConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = SequenceFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as SequenceModel
        val out = LinkedHashMap<String, JsonValue>()
        out["type"] = JsonString("sequence")
        val participants = ArrayList<JsonValue>()
        for (p in m.participants) {
            val o = LinkedHashMap<String, JsonValue>()
            o["id"] = JsonString(p.id)
            o["elementId"] = JsonString(p.elementId)
            o["label"] = JsonString(p.label)
            o["type"] = JsonString(p.type)
            if (p.wrap) o["wrap"] = JsonBool(true)
            p.box?.let { o["box"] = Json.integer(it) }
            p.createdAt?.let { o["createdAt"] = Json.integer(it) }
            p.destroyedAt?.let { o["destroyedAt"] = Json.integer(it) }
            if (p.linkValues.size > 0) o["links"] = jsArray(p.linkValues)
            if (p.properties.size > 0) o["properties"] = jsArray(p.properties)
            o["range"] = Fixtures.rangeJson(p.range)
            participants.add(JsonObject(o))
        }
        out["participants"] = JsonArray(participants)
        if (m.boxes.isNotEmpty()) {
            val boxes = ArrayList<JsonValue>()
            for (b in m.boxes) {
                val o = LinkedHashMap<String, JsonValue>()
                b.name?.let { o["name"] = JsonString(it) }
                o["fill"] = JsonString(b.fill)
                if (b.wrap) o["wrap"] = JsonBool(true)
                o["participants"] = JsonArray(b.participants.map { JsonString(it) })
                o["range"] = Fixtures.rangeJson(b.range)
                boxes.add(JsonObject(o))
            }
            out["boxes"] = JsonArray(boxes)
        }
        val events = ArrayList<JsonValue>()
        for (e in m.events) events.add(eventJson(e))
        out["events"] = JsonArray(events)
        m.title?.let { out["title"] = JsonString(it) }
        m.accTitle?.let { out["accTitle"] = JsonString(it) }
        m.accDescr?.let { out["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { out["frontmatterTitle"] = JsonString(it) }
        val changed = m.config.changed()
        if (changed.isNotEmpty()) {
            val c = LinkedHashMap<String, JsonValue>()
            for ((k, v) in changed) {
                c[k] = when (v) {
                    is Boolean -> JsonBool(v)
                    is Double -> Json.decimalOrNull(v)
                    else -> JsonString(v.toString())
                }
            }
            out["config"] = JsonObject(c)
        }
        return JsonObject(out)
    }

    private fun eventJson(e: SequenceEvent): JsonValue {
        val o = LinkedHashMap<String, JsonValue>()
        o["index"] = Json.integer(e.index)
        o["kind"] = JsonString(e.kind.name)
        e.elementId?.let { o["elementId"] = JsonString(it) }
        e.from?.let { o["from"] = JsonString(it) }
        e.to?.let { o["to"] = JsonString(it) }
        e.text?.let { o["text"] = JsonString(it) }
        if (e.wrap) o["wrap"] = JsonBool(true)
        if (e.activate) o["activate"] = JsonBool(true)
        e.placement?.let { o["placement"] = JsonString(placementName(it)) }
        e.centralConnection?.let { o["centralConnection"] = JsonString(it.name) }
        if (e.kind == SequenceEventKind.AUTONUMBER) {
            e.autonumberStart?.let { o["start"] = Json.decimalOrNull(it) }
            e.autonumberStep?.let { o["step"] = Json.decimalOrNull(it) }
            o["visible"] = JsonBool(e.autonumberVisible)
        }
        if (e.implicit) o["implicit"] = JsonBool(true)
        o["range"] = Fixtures.rangeJson(e.range)
        return JsonObject(o)
    }

    private fun placementName(p: SequenceNotePlacement): String = when (p) {
        SequenceNotePlacement.LEFT_OF -> "LEFTOF"
        SequenceNotePlacement.RIGHT_OF -> "RIGHTOF"
        SequenceNotePlacement.OVER -> "OVER"
    }

    /** A JavaScript object as `[{key, value}, …]`, so its key order is kept in the sorted file. */
    private fun jsArray(o: JsObject): JsonValue {
        val items = ArrayList<JsonValue>()
        for (i in 0 until o.size) items.add(JsonObject(mapOf("key" to JsonString(o.key(i)), "value" to jsValue(o.value(i)))))
        return JsonArray(items)
    }

    private fun jsValue(v: JsValue): JsonValue = when (v) {
        JsValue.Null -> JsonNull
        is JsValue.Bool -> JsonBool(v.value)
        is JsValue.Num -> JsonString(jsNumber(v.value))
        is JsValue.Str -> JsonString(v.value)
        is JsValue.Arr -> JsonArray(v.items.map { jsValue(it) })
        is JsValue.Obj -> jsArray(v.value)
    }

    /** A number as text for model.json (any value JSON.parse gives), as JavaScript writes it. */
    private fun jsNumber(d: Double): String = JsNumber.string(d)

    override fun elementIds(model: DiagramModel): List<String> {
        val m = model as SequenceModel
        val ids = ArrayList<String>()
        for (p in m.participants) ids.add(p.elementId)
        for (e in m.events) if (e.kind == SequenceEventKind.NOTE) ids.add("note:${e.index}")
        for (e in m.events) if (e.kind.isMessage) ids.add("message:${e.index}")
        for (e in m.events) if (SequenceKinds.isBlockStart(e.kind) || SequenceKinds.isDivider(e.kind)) ids.add("block:${e.index}")
        for (i in m.boxes.indices) ids.add("box:$i")
        return ids
    }

    // ---- the Mermaid database ----

    private val ALWAYS = setOf("actors", "boxes", "messages", "id", "type", "name", "description", "fill", "actorKeys", "diagramType")

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val expected = projection(model as SequenceModel)
        diff("", JsonObject(db.members), expected, c)
    }

    /** The model as `mermaid-db.json` would hold it (projectSequence, then the compact form). */
    fun projection(m: SequenceModel): JsonValue {
        val out = LinkedHashMap<String, JsonValue?>()
        out["accDescr"] = text(m.accDescr)
        out["accTitle"] = text(m.accTitle)
        out["title"] = text(m.title)
        val actors = ArrayList<JsonValue>()
        for (p in m.participants) {
            val a = LinkedHashMap<String, JsonValue?>()
            a["box"] = p.box?.let { JsonNumber(it.toString()) }
            a["created"] = p.createdAt?.let { JsonNumber(it.toString()) }
            a["description"] = JsonString(p.label)
            a["destroyed"] = p.destroyedAt?.let { JsonNumber(it.toString()) }
            a["id"] = JsonString(p.id)
            a["links"] = jsObject(p.linkValues)
            a["name"] = JsonString(p.id)
            a["properties"] = jsObject(p.properties)
            a["type"] = JsonString(p.type)
            a["wrap"] = JsonBool(p.wrap)
            actors.add(compact(a))
        }
        out["actors"] = JsonArray(actors)
        val boxes = ArrayList<JsonValue>()
        for (b in m.boxes) {
            val o = LinkedHashMap<String, JsonValue?>()
            o["actorKeys"] = JsonArray(b.participants.map { JsonString(it) })
            o["fill"] = JsonString(b.fill)
            o["name"] = b.name?.let { JsonString(it) } ?: JsonNull
            o["wrap"] = JsonBool(b.wrap)
            boxes.add(compact(o))
        }
        out["boxes"] = JsonArray(boxes)
        out["diagramType"] = JsonString("sequence")
        val messages = ArrayList<JsonValue>()
        for (e in m.events) {
            if (e.implicit) continue
            val o = LinkedHashMap<String, JsonValue?>()
            o["activate"] = JsonBool(e.activate)
            o["centralConnection"] = e.centralConnection?.let { JsonNumber(SequenceKinds.number(it).toString()) }
            o["from"] = e.from?.let { JsonString(it) }
            o["id"] = JsonString(e.index.toString())
            if (e.kind == SequenceEventKind.AUTONUMBER) {
                val n = LinkedHashMap<String, JsonValue?>()
                n["start"] = e.autonumberStart?.let { JsonNumber(it.toString()) }
                n["step"] = e.autonumberStep?.let { JsonNumber(it.toString()) }
                n["visible"] = JsonBool(e.autonumberVisible)
                val obj = compact(n)
                o["message"] = if (obj.members.isEmpty()) null else obj
            } else {
                o["message"] = JsonString(e.text ?: "")
            }
            o["placement"] = e.placement?.let { JsonString(placementName(it)) }
            o["to"] = e.to?.let { JsonString(it) }
            o["type"] = JsonString(e.kind.name)
            o["wrap"] = JsonBool(e.wrap)
            messages.add(compact(o))
        }
        out["messages"] = JsonArray(messages)
        return compact(out)
    }

    private fun text(s: String?): JsonValue? = if (s.isNullOrEmpty()) null else JsonString(s)

    private fun jsObject(o: JsObject): JsonValue? {
        if (o.size == 0) return null
        val m = LinkedHashMap<String, JsonValue?>()
        for (i in 0 until o.size) m[o.key(i)] = jsPlain(o.value(i))
        return JsonObject(m.mapValues { it.value ?: JsonNull })
    }

    // As the projection's `plain` and then `strip` leave a JSON value.
    private fun jsPlain(v: JsValue): JsonValue = when (v) {
        JsValue.Null -> JsonNull
        is JsValue.Bool -> JsonBool(v.value)
        is JsValue.Num -> JsonNumber(v.value.toString())
        is JsValue.Str -> JsonString(v.value)
        is JsValue.Arr -> JsonArray(v.items.map { jsPlain(it) })
        is JsValue.Obj -> {
            val m = LinkedHashMap<String, JsonValue?>()
            for (i in 0 until v.value.size) m[v.value.key(i)] = jsPlain(v.value.value(i))
            JsonObject(m.mapValues { it.value ?: JsonNull })
        }
    }

    /** The projection's `strip`: null, false, empty lists and objects, and `centralConnection` 0 left out, but not the ALWAYS keys. */
    private fun compact(m: Map<String, JsonValue?>): JsonObject {
        val out = LinkedHashMap<String, JsonValue>()
        for ((k, v) in m) {
            val empty = v == null || v == JsonNull || v == JsonBool(false) ||
                (v is JsonArray && v.items.isEmpty()) || (v is JsonObject && v.members.isEmpty())
            if (k in ALWAYS || !empty) out[k] = v ?: JsonNull
        }
        return JsonObject(out)
    }

    private fun diff(path: String, actual: JsonValue, expected: JsonValue, c: MermaidOracle.Comparison) {
        if (actual is JsonObject && expected is JsonObject) {
            val keys = (actual.members.keys + expected.members.keys).toSortedSet()
            for (k in keys) {
                val a = actual.members[k]
                val e = expected.members[k]
                if (a == null) {
                    c.bug("$path.$k: merfolk has ${short(e)}, Mermaid has none")
                } else if (e == null) {
                    c.bug("$path.$k: Mermaid has ${short(a)}, merfolk has none")
                } else {
                    diff("$path.$k", a, e, c)
                }
            }
            return
        }
        if (actual is JsonArray && expected is JsonArray) {
            if (actual.items.size != expected.items.size) {
                c.bug("$path: Mermaid has ${actual.items.size} items, merfolk ${expected.items.size}")
                return
            }
            for (i in actual.items.indices) diff("$path[$i]", actual.items[i], expected.items[i], c)
            return
        }
        if (actual is JsonNumber && expected is JsonNumber) {
            if (actual.token.toDouble() != expected.token.toDouble()) c.bug("$path: Mermaid ${actual.token}, merfolk ${expected.token}")
            return
        }
        if (actual == expected) return
        if (actual is JsonString && expected is JsonString && (html(actual.value) || html(expected.value))) {
            c.html("$path: Mermaid '${actual.value}', merfolk '${expected.value}'")
            return
        }
        c.bug("$path: Mermaid ${short(actual)}, merfolk ${short(expected)}")
    }

    private fun html(s: String): Boolean = s.indexOf('<') >= 0 || s.indexOf('>') >= 0 || s.indexOf('&') >= 0

    private fun short(v: JsonValue?): String {
        val s = when (v) {
            null -> "nothing"
            is JsonString -> "'" + v.value + "'"
            is JsonNumber -> v.token
            is JsonBool -> v.value.toString()
            JsonNull -> "null"
            is JsonArray -> "a list of ${v.items.size}"
            is JsonObject -> "an object"
        }
        return if (s.length > 80) s.substring(0, 80) + "…" else s
    }
}
