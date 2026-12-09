package com.makeramen.merfolk.core

// The event modeling diagram family's entry points: internal. Port changes line by line to
// EventModelingFamily.swift.
//
// Its lexer and parser are EventModelingParser.kt (Mermaid 12.2.0's Langium grammar and the checks of
// its database's setAst), its model EventModelingModel.kt, where its frames go EventModelingLayout.kt
// (Mermaid's getState) and its scene EventModelingScene.kt (Mermaid's renderer). [Families] and
// [DiagramModel] call only what is below.

internal object EventModelingFamily : DiagramFamily<EventModelingModel> {
    override val diagramType: DiagramType = DiagramType.EVENT_MODELING
    override val corpusName: String = "eventmodeling"
    override val mermaidIds: List<String> = listOf("eventmodeling")
    override val displayName: String = "Event modeling diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.FRAME, "frame", "frames"),
        SummaryNoun(ElementRole.SWIMLANE, "swimlane", "swimlanes"),
        SummaryNoun(ElementRole.RELATION, "relation", "relations"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(880, 20)

    override fun model(model: DiagramModel): EventModelingModel? = model as? EventModelingModel

    override val codes: List<DiagnosticCode> get() = listOf(EventModelingParser.DUPLICATE_FRAME)

    /** The family's settings: the `eventmodeling:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = EventModelingConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as an event modeling diagram. Its database sets
     * `preserveCommentsWhenParsing`, so Mermaid parses the text with its `%%` comment lines (the lexer
     * hides them; inside a data block they are its text), unless that text is longer than Mermaid's
     * `maxTextSize`, when it parses the text without them.
     */
    override fun parse(context: ParseContext): ParseResult {
        val src = MermaidSource(context.source, keepComments = true)
        if (src.virtualNewline > MAX_TEXT_SIZE) return EventModelingParser(context).parse()
        return EventModelingParser(ParseContext(context.source, context.mode, context.limits, context.control, src, context.detected)).parse()
    }

    /** Mermaid's `maxTextSize`: past it, Mermaid parses the text without its comments. */
    private const val MAX_TEXT_SIZE = 50_000

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a diagram that does not fit [viewport]
     * at readable size has its timeline turned to run down when that is narrower; after that ([prior])
     * it stays turned or turns back by [FlipPolicy]'s rule.
     */
    override fun scene(
        model: EventModelingModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = EventModelingScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: EventModelingModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        EventModelingScene.estimate(model, viewport, policy)

    /** A diagram with a frame: its timeline may be turned to run down. */
    override fun canFlip(model: EventModelingModel): Boolean = model.frames.isNotEmpty()

    /** The element ids of [model]'s scene, in its element-table order: the frames, the relations, then the swimlanes. */
    fun elementIds(model: EventModelingModel): List<String> {
        val s = EventModelingLayout.structure(model)
        val ids = ArrayList<String>(model.frames.size + s.relations + s.lanes)
        for (f in model.frames) ids.add(f.elementId)
        for (r in 0 until s.relations) ids.add("relation:$r")
        for (k in 0 until s.lanes) ids.add(EventModelingScene.laneId(s, k))
        return ids
    }

    override fun longLabels(model: EventModelingModel, labels: LongLabels) {
        for (f in model.frames) labels.check(f.range, f.identifier, f.dataInline)
        for (d in model.data) labels.check(d.range, d.block)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        EventModelingScene.derived(resolved, dark)
}
