package com.makeramen.merfolk.core

// The sequence diagram family's entry points: internal. Port changes line by line to SequenceFamily.swift.
//
// The parser is SequenceParser.kt (over SequenceLexer.kt), the model SequenceModel.kt, the settings
// SequenceConfig.kt, the layout SequenceLayout.kt (Mermaid's sequenceRenderer maths), the scene
// SequenceScene.kt, and SequenceTranscript.kt the transcript a host can ask for instead
// ([LayoutPolicy.TRANSCRIPT]). [Families] and [DiagramModel] call only what is below.

internal object SequenceFamily : DiagramFamily<SequenceModel> {
    override val diagramType: DiagramType = DiagramType.SEQUENCE
    override val corpusName: String = "sequence"
    override val mermaidIds: List<String> = listOf("sequence")
    override val displayName: String = "Sequence diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.PARTICIPANT, "participant", "participants"),
        SummaryNoun(ElementRole.MESSAGE, "message", "messages"),
        SummaryNoun(ElementRole.NOTE, "note", "notes"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(100, 100)
    override val hasTranscript: Boolean get() = true

    override fun model(model: DiagramModel): SequenceModel? = model as? SequenceModel

    override val codes: List<DiagnosticCode> = SequenceParser.CODES

    /** The `sequence:` settings of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = SequenceConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a sequence diagram. */
    override fun parse(context: ParseContext): ParseResult = SequenceParser(context).parse()

    /** Thrown inside a layout when the host's measurer fails, to measure everything again with the test measurer. */
    private class MeasurerFailed : RuntimeException()

    /** The host's measurer, one request at a time, checked as the flowchart planner checks it. */
    private class Guarded(private val measurer: TextMeasurer) : SequenceMeasure {
        override fun measure(request: TextRequest): TextMeasurement {
            val out = try {
                measurer.measure(listOf(request))
            } catch (e: Exception) {
                throw MeasurerFailed()
            }
            if (out.size != 1) throw MeasurerFailed()
            val m = out[0]
            if (!(m.width >= 0.0) || !(m.height >= 0.0) || m.width.isInfinite() || m.height.isInfinite()) throw MeasurerFailed()
            return m
        }
    }

    private class Test : SequenceMeasure {
        private val test = TestTextMeasurer()

        override fun measure(request: TextRequest): TextMeasurement = test.measure(listOf(request))[0]
    }

    /**
     * [Merfolk.scene] for [model]. As authored: Mermaid's layout. [LayoutPolicy.ADAPTIVE] for a bounded
     * width: the bottom row of participants is left out (the view keeps the top row in sight instead,
     * [Scene.stickyHeader]); then, while the diagram is wider than the width allows at readable size,
     * or a note's text is wider than its note ([notesOverflow]), messages, notes and participant names
     * wrap at Mermaid's participant width, then the participants move closer together and narrower
     * (layout strategy doc, section 4.4). [LayoutPolicy.TRANSCRIPT]:
     * the messages as a list ([SequenceTranscript]).
     */
    override fun scene(
        model: SequenceModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        @Suppress("UNUSED_PARAMETER") prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult {
        var result: SceneResult
        try {
            result = sceneWith(model, Guarded(measurer), false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            result = try {
                sceneWith(model, Test(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return result
    }

    private fun sceneWith(
        model: SequenceModel,
        measure: SequenceMeasure,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): SceneResult {
        val fontSize = theme.metrics.fontSize
        if (policy == LayoutPolicy.TRANSCRIPT) {
            val scene = SequenceTranscript.build(model, measure, theme, viewport, fallback, control)
                ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            return SceneResult(scene, emptyList())
        }
        val budget = viewport.budget(fontSize)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        var conf = model.config
        val adaptations = ArrayList<String>()
        if (adaptive && conf.mirrorActors) {
            conf = conf.withMirrorActors(false)
            adaptations.add(Adaptations.HIDE_FOOTER)
        }
        var layouts = 1
        if (!control.charge(model.events.size.toLong() + model.participants.size)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var geometry = SequenceLayout(model, measure, conf, fontSize, false, control).run()
        val overflow = adaptive && notesOverflow(geometry)
        if (adaptive && (geometry.width > budget || overflow)) {
            layouts++
            val wrapped = SequenceLayout(model, measure, conf, fontSize, true, control).run()
            if (wrapped.width < geometry.width || overflow) {
                geometry = wrapped
                adaptations.add(Adaptations.WRAP_LABELS)
            }
            if (geometry.width > budget) {
                layouts++
                val compact = conf.compact()
                val tight = SequenceLayout(model, measure, compact, fontSize, true, control).run()
                if (tight.width < geometry.width) {
                    geometry = tight
                    conf = compact
                    if (Adaptations.WRAP_LABELS !in adaptations) adaptations.add(Adaptations.WRAP_LABELS)
                    adaptations.add(Adaptations.COMPACT_SPACING)
                }
            }
        }
        val fits = !viewport.widthClass.isBounded || geometry.width <= budget
        val fitScale = if (viewport.widthClass.isBounded && geometry.width > viewport.widthClass.floor) viewport.widthClass.floor / geometry.width else 1.0
        val ordered = ArrayList<String>()
        for (a in ADAPTATION_ORDER) if (a in adaptations) ordered.add(a)
        val report = AdaptationReport(
            ordered, fallback, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED, null,
            null, 0, fits, fontSize * fitScale, 1, layouts, AdaptationDecision.NONE,
        )
        val scene = SequenceScene.build(model, geometry, theme, report, control)
            ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    private val ADAPTATION_ORDER = listOf(Adaptations.COMPACT_SPACING, Adaptations.WRAP_LABELS, Adaptations.HIDE_FOOTER)

    /**
     * Whether a note's text, on the lines it was measured on, is wider than the room its note leaves it (by
     * more than a point). Mermaid makes room between two participants for a note over both only when the
     * note names them left to right (`Note over A,B` with A drawn first): over them named right to left, the
     * note is as wide as their span and a long text runs out of it (and can run off the diagram), as Mermaid
     * 12.2.0 draws it. The phone fit wraps it, as it wraps the same note named left to right.
     */
    private fun notesOverflow(g: SequenceGeometry): Boolean {
        for (n in g.notes) {
            val m = n.text ?: continue
            if (m.width > n.width - 2.0 * g.conf.noteMargin + 1.0) return true
        }
        return false
    }

    /**
     * [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured.
     * Mermaid's participant width and spacing across, and a row per message and note down, the
     * participant rows above and (unless the adaptive layout leaves it out) below.
     */
    override fun estimate(model: SequenceModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val conf = model.config
        val n = if (model.participants.isEmpty()) 1 else model.participants.size
        val width = n * conf.width + (n - 1) * conf.actorMargin + 2.0 * conf.diagramMarginX
        var rows = 0.0
        for (e in model.events) {
            rows += when {
                e.kind.isMessage -> if (e.from == e.to) 80.0 else 50.0
                e.kind == SequenceEventKind.NOTE -> 50.0
                SequenceKinds.isBlockStart(e.kind) || SequenceKinds.isDivider(e.kind) -> 30.0
                SequenceKinds.isBlockEnd(e.kind) -> 10.0
                else -> 0.0
            }
        }
        val header = 73.0
        val bounded = viewport.widthClass.isBounded
        val mirror = conf.mirrorActors && !(policy == LayoutPolicy.ADAPTIVE && bounded)
        var height = header + rows + 2.0 * conf.diagramMarginY + 30.0
        if (mirror) height += header + 3.0 * conf.boxMargin
        if (policy == LayoutPolicy.TRANSCRIPT) {
            val w = if (bounded) viewport.widthClass.floor else 360.0
            var lines = 1.0
            for (e in model.events) if (e.kind.isMessage || e.kind == SequenceEventKind.NOTE || SequenceKinds.isBlockStart(e.kind)) lines += 1.0
            return EstimatedSize(w, 48.0 + lines * 30.0)
        }
        return EstimatedSize(width, height)
    }

    /** Sequence diagrams have no direction: the model as it is. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: SequenceModel, direction: FlowDirection): SequenceModel = model

    override fun longLabels(model: SequenceModel, labels: LongLabels) {
        for (p in model.participants) labels.check(p.range, p.label)
        for (b in model.boxes) labels.check(b.range, b.name)
        for (e in model.events) labels.check(e.range, e.text)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    /**
     * A participant's `properties` icon, which Mermaid draws in the corner of a box, a stack or a queue
     * (`@name` one of its own, else an image's URL): merfolk draws none.
     */
    override fun notDrawn(model: SequenceModel, out: NotDrawn) {
        for (p in model.participants) {
            if (p.type != "participant" && p.type != "collections" && p.type != "queue") continue
            val value = p.properties.get("icon") as? JsValue.Str ?: continue
            val icon = MermaidLexing.jsTrim(value.value)
            if (icon.isEmpty()) continue
            if (icon[0] == '@') {
                out.icon(p.range, icon, "the participant without it")
            } else {
                out.image(p.range, icon, "the participant without it")
            }
        }
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        SequenceScene.derived(resolved, dark)
}
