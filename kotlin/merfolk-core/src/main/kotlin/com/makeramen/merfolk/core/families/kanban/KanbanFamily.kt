package com.makeramen.merfolk.core

// The kanban board family's entry points: internal. Port changes line by line to KanbanFamily.swift.
//
// The lexer is OutlineLexer's kanban mode (OutlineLexer.kt), the parser KanbanParser.kt (Mermaid
// 12.2.0's kanban.jison and kanban database), the model KanbanModel.kt, the layout and scene
// KanbanScene.kt (Mermaid's kanban renderer and its kanbanSection and kanbanItem shapes). [Families]
// and [DiagramModel] call only what is below.

internal object KanbanFamily : DiagramFamily<KanbanModel> {
    override val diagramType: DiagramType = DiagramType.KANBAN
    override val corpusName: String = "kanban"
    override val mermaidIds: List<String> = listOf("kanban")
    override val displayName: String = "Kanban board"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.COLUMN, "column", "columns"),
        SummaryNoun(ElementRole.CARD, "card", "cards"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(760, 20)

    override fun model(model: DiagramModel): KanbanModel? = model as? KanbanModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes, which may be during this
    // object's own initialization.

    /**
     * `MF1761`: a node after a card indented less than the first column (Mermaid's database: "Items
     * without section detected").
     */
    val CARD_WITHOUT_COLUMN: DiagnosticCode get() = DiagnosticCode.family("MF1761")

    /** `MF1762`: `::icon(…)` or `:::class` before any node, which is a TypeError in Mermaid's database. */
    val DECORATION_WITHOUT_NODE: DiagnosticCode get() = DiagnosticCode.family("MF1762")

    override val codes: List<DiagnosticCode> get() = listOf(CARD_WITHOUT_COLUMN, DECORATION_WITHOUT_NODE)

    /** The family's settings: the `kanban:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = KanbanConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a kanban board. Strict mode accepts and
     * rejects as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = KanbanParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a board whose row of columns does not
     * fit [viewport] at readable size is folded into rows of columns as wide as the width class allows.
     */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: KanbanModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = KanbanScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: KanbanModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        KanbanScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: each column, then its cards. */
    fun elementIds(model: KanbanModel): List<String> {
        val ids = ArrayList<String>()
        for (c in model.columns) {
            ids.add(c.item.elementId)
            for (card in c.cards) ids.add(card.elementId)
        }
        return ids
    }

    /** A kanban board has no direction; never called. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: KanbanModel, direction: FlowDirection): KanbanModel = model

    override fun longLabels(model: KanbanModel, labels: LongLabels) {
        for (c in model.columns) {
            labels.check(c.item.range, LongLabels.lexed(c.item.label))
            for (card in c.cards) labels.check(card.range, LongLabels.lexed(card.label), card.ticket, card.assigned)
        }
        labels.check(null, model.title)
    }

    /** A column's or a card's `::icon(…)` or shape data `icon`: merfolk has no icon font, and draws it without the icon. */
    override fun notDrawn(model: KanbanModel, out: NotDrawn) {
        for (c in model.columns) {
            c.item.icon?.let { out.icon(c.item.range, it, "the column without it") }
            for (card in c.cards) {
                val icon = card.icon ?: continue
                out.icon(card.range, icon, "the card without it")
            }
        }
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        KanbanScene.derived(resolved)
}

/**
 * The `kanban:` settings merfolk draws with: `sectionWidth` (a column's width) and `ticketBaseUrl` (a
 * card's ticket link). The others (`padding`, `useMaxWidth`) are reported as ignored.
 */
internal class KanbanConfigSection : ConfigSection() {
    override val key: String get() = "kanban"
    override val directiveConfigKey: String get() = "kanban"

    var sectionWidth: Double? = null
    var ticketBaseUrl: String? = null

    override fun clear() {
        sectionWidth = null
        ticketBaseUrl = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "sectionWidth" -> sectionWidth = null
                    "ticketBaseUrl" -> ticketBaseUrl = null
                }
                continue
            }
            when (key) {
                "sectionWidth" -> {
                    // Mermaid's renderer takes `sectionWidth || 200` ; merfolk draws a number from 80 to 2000.
                    val n = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
                    if (n != null && n > 0.0) {
                        sectionWidth = reader.clamped("kanban.$key", v, 80.0, 2000.0) ?: n
                    } else {
                        reader.ignored("kanban.$key", map.keyStarts[i], map.keyEnds[i])
                    }
                }
                "ticketBaseUrl" -> {
                    if (v.kind == ConfigValue.STRING) {
                        ticketBaseUrl = v.text
                    } else {
                        reader.ignored("kanban.$key", map.keyStarts[i], map.keyEnds[i])
                    }
                }
                else -> reader.ignored("kanban.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }
}
