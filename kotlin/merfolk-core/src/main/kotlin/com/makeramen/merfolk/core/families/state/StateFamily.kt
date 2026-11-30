package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout

// The state diagram family's entry points: internal. Port changes line by line to StateFamily.swift.
//
// The parser is StateLexer.kt and StateParser.kt (Mermaid 12.2.0's stateDiagram.jison and StateDB),
// the model StateModel.kt, the layout StateLayout.kt (Pele's state renderer on the compound layout)
// and the scene StateScene.kt. [Families] and [DiagramModel] call only what is below.

internal object StateFamily : DiagramFamily<StateModel> {
    override val diagramType: DiagramType = DiagramType.STATE
    override val corpusName: String = "state"
    override val mermaidIds: List<String> = listOf("stateDiagram")
    override val displayName: String = "State diagram"
    override val nodeRole: ElementRole = ElementRole.STATE
    override val edgeRole: ElementRole = ElementRole.TRANSITION
    override val clusterRole: ElementRole = ElementRole.COMPOSITE_STATE
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.STATE, "state", "states"),
        SummaryNoun(ElementRole.TRANSITION, "transition", "transitions"),
        SummaryNoun(ElementRole.COMPOSITE_STATE, "composite state", "composite states"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(200, 100)

    override fun model(model: DiagramModel): StateModel? = model as? StateModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes, which may be during this
    // object's own initialization.

    /** `MF1201`: Mermaid's lexer throws on a composite state whose name has a space (`state a b {`). */
    val STATE_NAME_NOT_ONE_WORD: DiagnosticCode get() = DiagnosticCode.family("MF1201")

    /** `MF1202`: a composite state with descriptions besides its label, which Mermaid's StateDB throws on. */
    val GROUP_DESCRIPTION: DiagnosticCode get() = DiagnosticCode.family("MF1202")

    override val codes: List<DiagnosticCode> get() = listOf(STATE_NAME_NOT_ONE_WORD, GROUP_DESCRIPTION)

    /**
     * The family's settings: the `state:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `stateDiagram`.
     */
    override fun configSection(): ConfigSection = IgnoredConfigSection("state", "stateDiagram")

    /**
     * Parses [context]'s source, which Mermaid detects as a state diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = StateParser(context).parse()

    /**
     * [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. Under
     * [LayoutPolicy.ADAPTIVE], a top level that runs across (LR, RL) and does not fit [viewport] at
     * readable size is drawn down instead (TB, BT) when that is narrower, as Pele's `turnToFit` does;
     * after a flip ([prior]) it stays turned or turns back by [FlipPolicy]'s rule.
     */
    override fun scene(
        model: StateModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult {
        val items = model.nodes.size.toLong() + model.edges.size.toLong()
        if (items > PeleLayout.MAX_ITEMS.toLong()) {
            val message = "The diagram has $items nodes, subgraphs and edges to lay out; the limit is ${PeleLayout.MAX_ITEMS}"
            return SceneResult(null, listOf(Diagnostic(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR, message, diagramRange(model))))
        }
        val budget = viewport.budget(theme.metrics.fontSize)
        var direction = model.direction
        val outcome = StateLayout.layout(model, measurer, theme, control, direction)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var laidOut = outcome.laidOut ?: return SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(outcome.error, diagramRange(model))))
        var layouts = 1
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val flip = FlipPolicy.of(policy == LayoutPolicy.ADAPTIVE && canFlip(model), budget, viewport.streaming, prior)
        if (flip.tries(laidOut.width)) {
            val down = if (direction == FlowDirection.RL) FlowDirection.BT else FlowDirection.TB
            val turned = StateLayout.layout(model, measurer, theme, control, down)
            layouts++
            if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            val t = turned.laidOut
            if (t != null && flip.narrower(t.width, laidOut.width)) {
                laidOut = t
                direction = down
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision.FLIPPED
            }
        }
        val size = theme.metrics.fontSize
        val floor = viewport.widthClass.floor
        val fitTextSize = if (!viewport.widthClass.isBounded || !(laidOut.width > floor)) size else size * (floor / laidOut.width)
        val report = AdaptationReport(
            adaptations, laidOut.measurerFallback, policy, viewport.widthClass, direction, null, 0,
            laidOut.width <= budget, fitTextSize, layouts, layouts, decision,
        )
        val scene = StateScene.build(model, laidOut, theme, report, control)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /** From the start of the earliest node or edge range to the end of the latest. */
    private fun diagramRange(model: StateModel): SourceRange {
        var first: SourceRange? = null
        var last: SourceRange? = null
        for (n in model.nodes) {
            if (first == null || n.range.start < first.start) first = n.range
            if (last == null || n.range.end > last.end) last = n.range
        }
        for (e in model.edges) {
            if (first == null || e.range.start < first.start) first = e.range
            if (last == null || e.range.end > last.end) last = e.range
        }
        if (first == null || last == null) return SourceRange(0, 0, 1, 1, 1, 1)
        return SourceRange(first.start, last.end, first.startLine, first.startColumn, last.endLine, last.endColumn)
    }

    /**
     * [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured.
     * States laid out in ranks of up to six, at a typical state's size and Pele's state spacing, with
     * the composite states' padding; under [LayoutPolicy.ADAPTIVE], turned down when that fits where
     * across does not, as the scene does.
     */
    override fun estimate(model: StateModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        var states = 0
        var composites = 0
        for (node in model.nodes) {
            if (node.isGroup) {
                if (node.shape == StateShape.COMPOSITE) composites++
            } else {
                states++
            }
        }
        if (states == 0 && composites == 0) return EstimatedSize.ZERO
        val authored = guess(states, composites, model.direction)
        if (policy != LayoutPolicy.ADAPTIVE) return authored
        val budget = viewport.budget(Theme.NEO_LITE.metrics.fontSize)
        if (authored.width <= budget) return authored
        if (model.direction != FlowDirection.LR && model.direction != FlowDirection.RL) return authored
        val turned = guess(states, composites, if (model.direction == FlowDirection.RL) FlowDirection.BT else FlowDirection.TB)
        return if (turned.width < authored.width) turned else authored
    }

    private fun guess(states: Int, composites: Int, direction: FlowDirection): EstimatedSize {
        val m = Theme.NEO_LITE.metrics
        val n = if (states > 0) states else 1
        val nodeWidth = 100.0
        val nodeHeight = m.fontSize * 1.25 + 20.0
        val breadth = 1 + (n - 1) / 6
        val ranks = (n + breadth - 1) / breadth
        val room = composites * 32.0
        val pad = m.diagramPadding * 2.0
        val across = breadth.toDouble()
        val along = ranks.toDouble()
        return if (direction == FlowDirection.LR || direction == FlowDirection.RL) {
            EstimatedSize(pad + room + along * nodeWidth + (along - 1.0) * 44.0, pad + room + across * nodeHeight + (across - 1.0) * 40.0)
        } else {
            EstimatedSize(pad + room + across * nodeWidth + (across - 1.0) * 40.0, pad + room + along * nodeHeight + (along - 1.0) * 44.0)
        }
    }

    /** A top level that runs across (LR, RL). */
    override fun canFlip(model: StateModel): Boolean = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    override fun withDirection(model: StateModel, direction: FlowDirection): StateModel = StateModel(
        direction, model.nodes, model.edges, model.classDefs, model.links, model.accTitle, model.accDescr, model.title,
        model.themeVariables, model.markdownAutoWrap, model.declaredDirection,
    )

    override fun longLabels(model: StateModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, n.label, *n.descriptions.toTypedArray())
        for (e in model.edges) labels.check(e.range, e.label)
        labels.check(null, model.title)
    }
}
