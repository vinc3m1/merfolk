package com.makeramen.merfolk.core

// The mindmap family's entry points: internal. Port changes line by line to MindmapFamily.swift.
//
// The parser is MindmapParser.kt (Mermaid 12.2.0's mindmap.jison and MindmapDB), the model
// MindmapModel.kt, the layout and scene MindmapScene.kt (Pele's tree layout, Mermaid's redux-color
// shapes and colours). [Families] and [DiagramModel] call only what is below.

internal object MindmapFamily {
    // Getters, not fields: DiagnosticCode.ALL reads CODES while it initializes, which may be during this
    // object's own initialization.

    /** `MF1541`: a node no more indented than the root (Mermaid: "There can be only one root"). */
    val SECOND_ROOT: DiagnosticCode get() = DiagnosticCode.family("MF1541")

    /** `MF1542`: `::icon(…)` or `:::class` before any node, which is a TypeError in Mermaid's MindmapDB. */
    val DECORATION_WITHOUT_NODE: DiagnosticCode get() = DiagnosticCode.family("MF1542")

    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1500-MF1599, MF2500-MF2599, MF3500-MF3599, MF4500-MF4599.
     */
    val CODES: List<DiagnosticCode> get() = listOf(SECOND_ROOT, DECORATION_WITHOUT_NODE)

    /** The family's settings: the `mindmap:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = MindmapConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a mindmap. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = MindmapParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a map whose branches spread to both
     * sides and do not fit [viewport] at readable size is drawn as an outline running down instead,
     * when that is narrower (Pele's `turnToFit`); after that ([prior]) the narrower of the two is kept.
     */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: MindmapModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = MindmapScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: MindmapModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        MindmapScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, then the edges. */
    fun elementIds(model: MindmapModel): List<String> {
        val ids = ArrayList<String>()
        for (n in model.nodes) ids.add(n.elementId)
        for (e in model.edges) ids.add(e.elementId)
        return ids
    }

    /** A mindmap has no direction; never called. */
    @Suppress("UNUSED_PARAMETER")
    fun withDirection(model: MindmapModel, direction: FlowDirection): MindmapModel = model

    /** [s] on one line, for messages: each line break as a space. */
    fun oneLine(s: String): String = s.replace('\n', ' ')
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
