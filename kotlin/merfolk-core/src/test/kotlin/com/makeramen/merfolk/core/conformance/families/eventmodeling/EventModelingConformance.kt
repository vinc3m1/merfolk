package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.EventModelingFamily
import com.makeramen.merfolk.core.EventModelingGwtEntry
import com.makeramen.merfolk.core.EventModelingLayout
import com.makeramen.merfolk.core.EventModelingModel
import com.makeramen.merfolk.core.JsNumber

// The event modeling family's conformance hooks (see FamilyConformance.kt): its `model.json` model, its
// element ids, and the comparison with Mermaid's database as tools/oracle/families.mjs records it: the
// Langium tree's statements, then what getState() makes of them that no text measurement decides (the
// swimlanes, each frame's lane, the relations) and the padding. Port changes line by line to
// swift/Tests/MerfolkCoreTests/Conformance/Families/EventModeling/EventModelingConformance.swift.

internal object EventModelingConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = EventModelingFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as EventModelingModel
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("eventmodeling")
        members["frames"] = JsonArray(
            m.frames.map { f ->
                val o = LinkedHashMap<String, JsonValue>()
                o["elementId"] = JsonString(f.elementId)
                o["name"] = JsonString(f.name)
                if (f.reset) o["reset"] = JsonBool(true)
                o["entityType"] = JsonString(f.entityType)
                o["identifier"] = JsonString(f.identifier)
                if (f.sources.isNotEmpty()) o["sources"] = JsonArray(f.sources.map { JsonString(it) })
                f.dataReference?.let { o["dataReference"] = JsonString(it) }
                f.dataType?.let { o["dataType"] = JsonString(it) }
                f.dataInline?.let { o["dataInline"] = JsonString(it) }
                o["range"] = Fixtures.rangeJson(f.range)
                JsonObject(o)
            },
        )
        if (m.data.isNotEmpty()) {
            members["data"] = JsonArray(
                m.data.map { d ->
                    val o = LinkedHashMap<String, JsonValue>()
                    o["name"] = JsonString(d.name)
                    d.dataType?.let { o["dataType"] = JsonString(it) }
                    o["block"] = JsonString(d.block)
                    o["range"] = Fixtures.rangeJson(d.range)
                    JsonObject(o)
                },
            )
        }
        if (m.notes.isNotEmpty()) {
            members["notes"] = JsonArray(
                m.notes.map { n ->
                    val o = LinkedHashMap<String, JsonValue>()
                    o["frame"] = JsonString(n.frame)
                    n.dataType?.let { o["dataType"] = JsonString(it) }
                    o["block"] = JsonString(n.block)
                    o["range"] = Fixtures.rangeJson(n.range)
                    JsonObject(o)
                },
            )
        }
        if (m.entities.isNotEmpty()) {
            members["entities"] = JsonArray(m.entities.map { e -> JsonObject(mapOf("name" to JsonString(e.name), "range" to Fixtures.rangeJson(e.range))) })
        }
        if (m.gwts.isNotEmpty()) {
            members["gwts"] = JsonArray(
                m.gwts.map { g ->
                    val o = LinkedHashMap<String, JsonValue>()
                    o["frame"] = JsonString(g.frame)
                    o["given"] = entries(g.givenEntries)
                    if (g.whenEntries.isNotEmpty()) o["when"] = entries(g.whenEntries)
                    o["then"] = entries(g.thenEntries)
                    o["range"] = Fixtures.rangeJson(g.range)
                    JsonObject(o)
                },
            )
        }
        m.title?.let { members["title"] = JsonString(it) }
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        if (m.padding != 30.0) members["padding"] = Conformance.number(m.padding)
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        Conformance.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    private fun entries(list: List<EventModelingGwtEntry>): JsonValue =
        JsonArray(list.map { JsonObject(mapOf("entityType" to JsonString(it.entityType), "entity" to JsonString(it.entity))) })

    override fun elementIds(model: DiagramModel): List<String> = EventModelingFamily.elementIds(model as EventModelingModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as EventModelingModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr, c)
        val frames = x.array(db, "frames")
        if (frames.size != m.frames.size) c.bug("frames: Mermaid has ${frames.size}, merfolk ${m.frames.size}")
        for (k in 0 until minOf(frames.size, m.frames.size)) {
            val d = frames[k] as? JsonObject ?: continue
            val f = m.frames[k]
            val at = "frame $k"
            x.compare("$at name", x.optional(d, "name"), f.name, c)
            val reset = (d.members["reset"] as? JsonBool)?.value ?: false
            if (reset != f.reset) c.bug("$at reset: Mermaid $reset, merfolk ${f.reset}")
            x.compare("$at modelEntityType", x.optional(d, "modelEntityType"), f.entityType, c)
            x.compare("$at entityIdentifier", x.optional(d, "entityIdentifier"), f.identifier, c)
            x.compareList("$at sourceFrames", x.strings(d, "sourceFrames"), f.sources, c)
            x.compare("$at dataReference", x.optional(d, "dataReference"), f.dataReference, c)
            x.compare("$at dataType", x.optional(d, "dataType"), f.dataType, c)
            x.compare("$at dataInlineValue", x.optional(d, "dataInlineValue"), f.dataInline, c)
        }
        val data = x.array(db, "dataEntities")
        if (data.size != m.data.size) c.bug("dataEntities: Mermaid has ${data.size}, merfolk ${m.data.size}")
        for (k in 0 until minOf(data.size, m.data.size)) {
            val d = data[k] as? JsonObject ?: continue
            x.compare("data $k name", x.optional(d, "name"), m.data[k].name, c)
            x.compare("data $k dataType", x.optional(d, "dataType"), m.data[k].dataType, c)
            x.compare("data $k dataBlockValue", x.optional(d, "dataBlockValue"), m.data[k].block, c)
        }
        val notes = x.array(db, "noteEntities")
        if (notes.size != m.notes.size) c.bug("noteEntities: Mermaid has ${notes.size}, merfolk ${m.notes.size}")
        for (k in 0 until minOf(notes.size, m.notes.size)) {
            val d = notes[k] as? JsonObject ?: continue
            x.compare("note $k sourceFrame", x.optional(d, "sourceFrame"), m.notes[k].frame, c)
            x.compare("note $k dataType", x.optional(d, "dataType"), m.notes[k].dataType, c)
            x.compare("note $k dataBlockValue", x.optional(d, "dataBlockValue"), m.notes[k].block, c)
        }
        x.compareList("modelEntities", x.array(db, "modelEntities").map { x.text(it as? JsonObject ?: JsonObject(emptyMap()), "name") }, m.entities.map { it.name }, c)
        val gwts = x.array(db, "gwtEntities")
        if (gwts.size != m.gwts.size) c.bug("gwtEntities: Mermaid has ${gwts.size}, merfolk ${m.gwts.size}")
        for (k in 0 until minOf(gwts.size, m.gwts.size)) {
            val d = gwts[k] as? JsonObject ?: continue
            val g = m.gwts[k]
            x.compare("gwt $k sourceFrame", x.optional(d, "sourceFrame"), g.frame, c)
            x.compareList("gwt $k given", x.strings(d, "given"), g.givenEntries.map { it.entity }, c)
            x.compareList("gwt $k when", x.strings(d, "when"), g.whenEntries.map { it.entity }, c)
            x.compareList("gwt $k then", x.strings(d, "then"), g.thenEntries.map { it.entity }, c)
        }
        // What getState() makes of the tree.
        val s = EventModelingLayout.structure(m)
        val lanes = x.array(db, "swimlanes")
        if (lanes.size != s.lanes) c.bug("swimlanes: Mermaid has ${lanes.size}, merfolk ${s.lanes}")
        for (k in 0 until minOf(lanes.size, s.lanes)) {
            val d = lanes[k] as? JsonObject ?: continue
            x.compare("swimlane $k index", x.numberText(d, "index"), s.laneIndex[k].toString(), c)
            x.compare("swimlane $k label", x.optional(d, "label"), s.laneLabel[k], c)
        }
        val boxes = x.array(db, "boxes")
        if (boxes.size != m.frames.size) c.bug("boxes: Mermaid has ${boxes.size}, merfolk ${m.frames.size}")
        for (k in 0 until minOf(boxes.size, m.frames.size)) {
            val d = boxes[k] as? JsonObject ?: continue
            x.compare("box $k frame", x.optional(d, "frame"), m.frames[k].name, c)
            x.compare("box $k swimlane", x.numberText(d, "swimlane"), s.laneIndex[s.laneOf[k]].toString(), c)
        }
        val relations = x.array(db, "relations")
        if (relations.size != s.relations) c.bug("relations: Mermaid has ${relations.size}, merfolk ${s.relations}")
        for (k in 0 until minOf(relations.size, s.relations)) {
            val d = relations[k] as? JsonObject ?: continue
            x.compare("relation $k source", x.optional(d, "source"), m.frames[s.source[k]].name, c)
            x.compare("relation $k target", x.optional(d, "target"), m.frames[s.target[k]].name, c)
        }
        val config = db.members["config"] as? JsonObject ?: JsonObject(emptyMap())
        x.compare("config padding", x.numberText(config, "padding"), JsNumber.string(m.padding), c)
    }

    private val TOP_KEYS = setOf(
        "accDescr", "accTitle", "boxes", "config", "dataEntities", "diagramType", "frames", "gwtEntities", "modelEntities", "noteEntities",
        "relations", "swimlanes", "title",
    )
}
