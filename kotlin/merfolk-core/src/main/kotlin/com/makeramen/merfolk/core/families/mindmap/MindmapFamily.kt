package com.makeramen.merfolk.core

// The mindmap family's entry points: internal. Port changes line by line to MindmapFamily.swift.
//
// The parser is MindmapParser.kt (Mermaid 12.2.0's mindmap.jison and MindmapDB), the model
// MindmapModel.kt, the layout and scene MindmapScene.kt (Pele's tree layout, Mermaid's redux-color
// shapes and colours). [Families] and [DiagramModel] call only what is below.

internal object MindmapFamily : DiagramFamily<MindmapModel> {
    override val diagramType: DiagramType = DiagramType.MINDMAP
    override val corpusName: String = "mindmap"
    override val mermaidIds: List<String> = listOf("mindmap")
    override val displayName: String = "Mindmap"
    override val summaryNouns: List<SummaryNoun> = listOf(SummaryNoun(ElementRole.NODE, "node", "nodes"))
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(540, 20)

    override fun model(model: DiagramModel): MindmapModel? = model as? MindmapModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes, which may be during this
    // object's own initialization.

    /** `MF1541`: a node no more indented than the root (Mermaid: "There can be only one root"). */
    val SECOND_ROOT: DiagnosticCode get() = DiagnosticCode.family("MF1541")

    /** `MF1542`: `::icon(…)` or `:::class` before any node, which is a TypeError in Mermaid's MindmapDB. */
    val DECORATION_WITHOUT_NODE: DiagnosticCode get() = DiagnosticCode.family("MF1542")

    override val codes: List<DiagnosticCode> get() = listOf(SECOND_ROOT, DECORATION_WITHOUT_NODE)

    /** The family's settings: the `mindmap:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = MindmapConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a mindmap. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = MindmapParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a map whose branches spread to both
     * sides and do not fit [viewport] at readable size is drawn as an outline running down instead,
     * when that is narrower (Pele's `turnToFit`); after that ([prior]) it stays turned or turns back by
     * [FlipPolicy]'s rule.
     */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: MindmapModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = MindmapScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: MindmapModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        MindmapScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, then the edges. */
    fun elementIds(model: MindmapModel): List<String> {
        val ids = ArrayList<String>()
        for (n in model.nodes) ids.add(n.elementId)
        for (e in model.edges) ids.add(e.elementId)
        return ids
    }

    /** A map of more than one node: drawn as an outline instead. */
    override fun canFlip(model: MindmapModel): Boolean = model.nodes.size > 1

    /** A mindmap has no direction; never called. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: MindmapModel, direction: FlowDirection): MindmapModel = model

    override fun longLabels(model: MindmapModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, LongLabels.lexed(n.label))
        labels.check(null, model.title)
    }

    /** A node's `::icon(…)`: merfolk has no icon font, and draws the node without it. */
    override fun notDrawn(model: MindmapModel, out: NotDrawn) {
        for (n in model.nodes) {
            val icon = n.icon ?: continue
            out.icon(n.range, icon, "the node without it")
        }
    }
}

/**
 * The `mindmap:` settings merfolk draws with: `maxNodeWidth` (where labels wrap) and `colorBy`
 * (`depth` colours each level alike instead of each branch). The others (`padding`, `useMaxWidth`,
 * `layoutAlgorithm`, …) are reported as ignored.
 */
internal class MindmapConfigSection : ConfigSection() {
    override val key: String get() = "mindmap"
    override val directiveConfigKey: String get() = "mindmap"

    var maxNodeWidth: Double? = null
    var colorByDepth = false

    override fun clear() {
        maxNodeWidth = null
        colorByDepth = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "maxNodeWidth" -> maxNodeWidth = null
                    "colorBy" -> colorByDepth = false
                }
                continue
            }
            when (key) {
                // MindmapDB tests `colorBy === 'depth'`.
                "colorBy" -> colorByDepth = v.kind == ConfigValue.STRING && v.text == "depth"
                "maxNodeWidth" -> {
                    // merfolk wraps labels at up to 2,000 points.
                    val n = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
                    if (n != null && n > 0.0) {
                        maxNodeWidth = reader.clamped("mindmap.$key", v, 0.0, 2000.0) ?: n
                    } else {
                        reader.ignored("mindmap.$key", map.keyStarts[i], map.keyEnds[i])
                    }
                }
                else -> reader.ignored("mindmap.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }
}
