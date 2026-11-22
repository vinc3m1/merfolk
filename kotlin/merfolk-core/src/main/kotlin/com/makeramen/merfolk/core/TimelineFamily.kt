package com.makeramen.merfolk.core

// The timeline family's entry points: internal. Port changes line by line to TimelineFamily.swift.
//
// The parser is TimelineParser.kt (Mermaid 12.2.0's timeline.jison and timelineDb.js), the model
// TimelineModel.kt, the layout and scene TimelineScene.kt (Pele's timeline renderer, Mermaid's
// redux-color section colours). [Families] and [DiagramModel] call only what is below.

internal object TimelineFamily {
    // Getters, not fields: DiagnosticCode.ALL reads CODES while it initializes.

    /** `MF1561`: an event (`: text`) before any time period, a TypeError in Mermaid's timeline DB. */
    val EVENT_WITHOUT_PERIOD: DiagnosticCode get() = DiagnosticCode.family("MF1561")

    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1600-MF1699, MF2600-MF2699, MF3600-MF3699, MF4600-MF4699.
     */
    val CODES: List<DiagnosticCode> get() = listOf(EVENT_WITHOUT_PERIOD)

    /** The family's settings: the `timeline:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = TimelineConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a timeline. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = TimelineParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a timeline that runs across and does
     * not fit [viewport] at readable size is drawn running down instead (as `timeline TD` draws it)
     * when that is narrower (Pele's `turnToFit`); after that ([prior]) the narrower of the two is kept.
     */
    fun scene(
        model: TimelineModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = TimelineScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: TimelineModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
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

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    fun withDirection(model: TimelineModel, direction: FlowDirection): TimelineModel = TimelineModel(
        if (direction == FlowDirection.TB || direction == FlowDirection.BT) FlowDirection.TB else FlowDirection.LR,
        model.sections, model.periods, model.title, model.accTitle, model.accDescr, model.frontmatterTitle,
        model.themeVariables, model.disableMulticolor,
    )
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
