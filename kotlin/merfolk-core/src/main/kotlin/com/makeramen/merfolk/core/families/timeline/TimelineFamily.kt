package com.makeramen.merfolk.core

// The timeline family's entry points: internal. Port changes line by line to TimelineFamily.swift.
//
// The parser is TimelineParser.kt (Mermaid 12.2.0's timeline.jison and timelineDb.js), the model
// TimelineModel.kt, the layout and scene TimelineScene.kt (Pele's timeline renderer, Mermaid's
// redux-color section colours). [Families] and [DiagramModel] call only what is below.

internal object TimelineFamily : DiagramFamily<TimelineModel> {
    override val diagramType: DiagramType = DiagramType.TIMELINE
    override val corpusName: String = "timeline"
    override val mermaidIds: List<String> = listOf("timeline")
    override val displayName: String = "Timeline"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.PERIOD, "period", "periods"),
        SummaryNoun(ElementRole.EVENT, "event", "events"),
        SummaryNoun(ElementRole.SECTION, "section", "sections"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(560, 20)

    override fun model(model: DiagramModel): TimelineModel? = model as? TimelineModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes.

    /** `MF1561`: an event (`: text`) before any time period, a TypeError in Mermaid's timeline DB. */
    val EVENT_WITHOUT_PERIOD: DiagnosticCode get() = DiagnosticCode.family("MF1561")

    override val codes: List<DiagnosticCode> get() = listOf(EVENT_WITHOUT_PERIOD)

    /** The family's settings: the `timeline:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = TimelineConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a timeline. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = TimelineParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a timeline that runs across and does
     * not fit [viewport] at readable size is drawn running down instead (as `timeline TD` draws it)
     * when that is narrower (Pele's `turnToFit`); after that ([prior]) it stays turned or turns back by
     * [FlipPolicy]'s rule.
     */
    override fun scene(
        model: TimelineModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = TimelineScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: TimelineModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        TimelineScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene, in its element-table order: the time periods, each followed
     * by its events, then the sections.
     */
    fun elementIds(model: TimelineModel): List<String> {
        val ids = ArrayList<String>()
        for (p in model.periods) {
            ids.add(p.elementId)
            for (e in p.events) ids.add(e.elementId)
        }
        for (s in model.sections) ids.add(s.elementId)
        return ids
    }

    /** A timeline that runs across and has a period. */
    override fun canFlip(model: TimelineModel): Boolean = model.direction != FlowDirection.TB && model.periods.isNotEmpty()

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    override fun withDirection(model: TimelineModel, direction: FlowDirection): TimelineModel = TimelineModel(
        if (direction == FlowDirection.TB || direction == FlowDirection.BT) FlowDirection.TB else FlowDirection.LR,
        model.sections, model.periods, model.title, model.accTitle, model.accDescr, model.frontmatterTitle,
        model.themeVariables, model.disableMulticolor,
    )

    override fun longLabels(model: TimelineModel, labels: LongLabels) {
        for (s in model.sections) labels.check(s.range, s.name)
        for (p in model.periods) {
            labels.check(p.range, p.text)
            for (e in p.events) labels.check(e.range, e.text)
        }
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        TimelineScene.derived(resolved, dark)
}

/**
 * The `timeline:` settings merfolk draws with: `disableMulticolor` (JavaScript truthiness, as
 * Mermaid's renderer tests it). The others (`padding`, `leftMargin`, `useMaxWidth`, …) are reported
 * as ignored.
 */
internal class TimelineConfigSection : ConfigSection() {
    override val key: String get() = "timeline"
    override val directiveConfigKey: String get() = "timeline"

    var disableMulticolor = false

    override fun clear() {
        disableMulticolor = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull && key == "disableMulticolor") disableMulticolor = false
                continue
            }
            if (key == "disableMulticolor") {
                disableMulticolor = v.truthy()
            } else {
                reader.ignored("timeline.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }
}
