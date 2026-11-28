package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.JsNumber
import com.makeramen.merfolk.core.PacketFamily
import com.makeramen.merfolk.core.PacketModel
import com.makeramen.merfolk.core.DiagramFamily

// The packet diagram family's conformance hooks (see FamilyConformance.kt): its `model.json` model,
// its element ids, and the comparison with Mermaid's PacketDB as tools/oracle/families.mjs records it
// (the rows of pieces, the settings the renderer reads, the title and the accessibility texts). Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Families/Packet/PacketConformance.swift.

internal object PacketConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = PacketFamily

    override fun modelJson(model: DiagramModel): JsonValue {
        val m = model as PacketModel
        val x = Conformance
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("packet")
        m.title?.let { members["title"] = JsonString(it) }
        members["fields"] = JsonArray(
            m.fields.map { f ->
                JsonObject(
                    mapOf(
                        "elementId" to JsonString(f.elementId),
                        "start" to x.number(f.start),
                        "end" to x.number(f.end),
                        "label" to JsonString(f.label),
                        "range" to Fixtures.rangeJson(f.range),
                    ),
                )
            },
        )
        members["rows"] = JsonArray(
            m.rows.map { row ->
                JsonArray(
                    row.map { b ->
                        JsonObject(
                            mapOf(
                                "start" to x.number(b.start),
                                "end" to x.number(b.end),
                                "bits" to x.number(b.bits),
                                "field" to JsonNumber(b.field.toString()),
                            ),
                        )
                    },
                )
            },
        )
        if (m.bitsPerRow != 32) members["bitsPerRow"] = JsonNumber(m.bitsPerRow.toString())
        if (m.bitWidth != 32.0) members["bitWidth"] = x.number(m.bitWidth)
        if (m.rowHeight != 32.0) members["rowHeight"] = x.number(m.rowHeight)
        if (m.paddingX != 5.0) members["paddingX"] = x.number(m.paddingX)
        if (m.paddingY != 5.0) members["paddingY"] = x.number(m.paddingY)
        if (!m.showBits) members["showBits"] = JsonBool(false)
        if (m.descending) members["bitOrder"] = JsonString("descending")
        m.accTitle?.let { members["accTitle"] = JsonString(it) }
        m.accDescr?.let { members["accDescr"] = JsonString(it) }
        m.frontmatterTitle?.let { members["frontmatterTitle"] = JsonString(it) }
        x.themeVariables(m.themeVariables, members)
        return JsonObject(members)
    }

    override fun elementIds(model: DiagramModel): List<String> = PacketFamily.elementIds(model as PacketModel)

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        val m = model as PacketModel
        val x = Conformance
        for (key in db.members.keys.sorted()) {
            if (key !in TOP_KEYS) c.bug("Mermaid recorded '$key', which merfolk does not model")
        }
        x.compare("title", x.optional(db, "title"), m.title, c)
        x.compare("accTitle", x.optional(db, "accTitle"), m.accTitle, c)
        x.compare("accDescr", x.optional(db, "accDescr"), m.accDescr, c)
        val words = x.array(db, "words")
        if (words.size != m.rows.size) c.bug("words: Mermaid has ${words.size}, merfolk ${m.rows.size}")
        for (r in 0 until minOf(words.size, m.rows.size)) {
            val word = (words[r] as? JsonArray)?.items ?: emptyList()
            val row = m.rows[r]
            if (word.size != row.size) c.bug("word $r: Mermaid has ${word.size} blocks, merfolk ${row.size}")
            for (k in 0 until minOf(word.size, row.size)) {
                val d = word[k] as? JsonObject ?: continue
                val b = row[k]
                val at = "word $r block $k"
                x.compare("$at start", x.numberText(d, "start"), JsNumber.string(b.start), c)
                x.compare("$at end", x.numberText(d, "end"), JsNumber.string(b.end), c)
                x.compare("$at bits", x.numberText(d, "bits"), JsNumber.string(b.bits), c)
                x.compare("$at label", x.text(d, "label"), b.label, c)
            }
        }
        val config = db.members["config"] as? JsonObject ?: JsonObject(emptyMap())
        val showBits = (config.members["showBits"] as? JsonBool)?.value ?: false
        if (showBits != m.showBits) c.bug("config showBits: Mermaid $showBits, merfolk ${m.showBits}")
        x.compare("config bitsPerRow", x.numberText(config, "bitsPerRow"), m.bitsPerRow.toString(), c)
        x.compare("config bitWidth", x.numberText(config, "bitWidth"), JsNumber.string(m.bitWidth), c)
        x.compare("config rowHeight", x.numberText(config, "rowHeight"), JsNumber.string(m.rowHeight), c)
        x.compare("config paddingX", x.numberText(config, "paddingX"), JsNumber.string(m.paddingX), c)
        val paddingY = m.paddingY + if (m.showBits) 10.0 else 0.0
        x.compare("config paddingY", x.numberText(config, "paddingY"), JsNumber.string(paddingY), c)
        x.compare("config bitOrder", x.text(config, "bitOrder"), if (m.descending) "descending" else "ascending", c)
    }

    private val TOP_KEYS = setOf("accDescr", "accTitle", "config", "diagramType", "title", "words")
}
