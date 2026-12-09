package com.makeramen.merfolk.core

// The Ishikawa (fishbone) diagram family's entry points: internal. Port changes line by line to
// IshikawaFamily.swift.
//
// The parser is IshikawaLexer.kt and IshikawaParser.kt (Mermaid 12.2.0's ishikawa.jison and
// IshikawaDB), the model IshikawaModel.kt, the layout and scene IshikawaScene.kt (Mermaid's fishbone
// geometry from ishikawaRenderer.ts). [Families] and [DiagramModel] call only what is below.

internal object IshikawaFamily : DiagramFamily<IshikawaModel> {
    override val diagramType: DiagramType = DiagramType.ISHIKAWA
    override val corpusName: String = "ishikawa"
    override val mermaidIds: List<String> = listOf("ishikawa")
    override val displayName: String = "Ishikawa diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(SummaryNoun(ElementRole.CAUSE, "cause", "causes"))
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(860, 20)

    /** The effect's element id. */
    const val EFFECT_ID: String = "effect"

    /** A cause's element id: `cause:` and its place in source order. */
    fun causeId(index: Int): String = "cause:$index"

    override fun model(model: DiagramModel): IshikawaModel? = model as? IshikawaModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes, which may be during this
    // object's own initialization.

    /** `MF1861`: a line whose text starts with the word `ishikawa`, which Mermaid's lexer reads as the keyword. */
    val KEYWORD_LINE: DiagnosticCode get() = DiagnosticCode.family("MF1861")

    override val codes: List<DiagnosticCode> get() = listOf(KEYWORD_LINE)

    /** The family's settings: the `ishikawa:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = IshikawaConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as an Ishikawa diagram. Strict mode accepts and
     * rejects as Mermaid 12.2.0 does; lenient mode skips bad lines with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = IshikawaParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a fishbone that does not fit
     * [viewport] at readable size is drawn as an outline running down instead, when that is narrower;
     * after that ([prior]) it stays turned or turns back by [FlipPolicy]'s rule.
     */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: IshikawaModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = IshikawaScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: IshikawaModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        IshikawaScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the effect, then the causes. */
    fun elementIds(model: IshikawaModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size)
        for (n in model.nodes) ids.add(n.elementId)
        return ids
    }

    /** A diagram with a cause: drawn as an outline running down instead. */
    override fun canFlip(model: IshikawaModel): Boolean = model.nodes.size > 1

    /** An Ishikawa diagram has no direction; never called. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: IshikawaModel, direction: FlowDirection): IshikawaModel = model

    override fun longLabels(model: IshikawaModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, n.label)
        labels.check(null, model.title)
    }
}

/**
 * The `ishikawa:` settings merfolk draws with: `diagramPadding` (the margin round the diagram). The
 * others (`useMaxWidth`, the base diagram settings) are reported as ignored.
 */
internal class IshikawaConfigSection : ConfigSection() {
    override val key: String get() = "ishikawa"
    override val directiveConfigKey: String get() = "ishikawa"

    var diagramPadding: Double? = null

    override fun clear() {
        diagramPadding = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                if (key == "diagramPadding") diagramPadding = null
                continue
            }
            when (key) {
                "diagramPadding" -> {
                    // A margin of 0 to 1,000 points, as every family's padding.
                    val n = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
                    if (n != null && !n.isNaN()) {
                        diagramPadding = reader.clamped("ishikawa.$key", v, 0.0, 1000.0) ?: n
                    } else {
                        reader.ignoredValue("ishikawa.$key", "it is not a number", v.start, v.end)
                    }
                }
                else -> reader.ignored("ishikawa.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }
}
