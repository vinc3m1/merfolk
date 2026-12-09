package com.makeramen.merfolk.core

// The one place that knows every diagram family: internal. Port changes line by line to Families.swift.
//
// Each family is one [DiagramFamily] object in its own file (FlowchartFamily.kt for flowcharts, one
// <Name>Family.kt for each other family, such as SequenceFamily.kt or PieFamily.kt), with its model in
// its own file (one <Name>Model.kt for each family but the flowchart), all in the family's folder
// (families/pie/ for PieFamily.kt and PieModel.kt), and [ALL] lists them. The flowchart's model,
// FlowchartModel.kt, is in api/ because it also defines DiagramModel and the graph types other
// families share. Everything per family is derived from that list, so a family adds code to its own
// files and a line here (conformance/README.md, "Adding a diagram family").

internal object Families {
    /**
     * Every diagram family, in registry order: the order of [DiagnosticCode.ALL]'s family codes, of
     * README.md's table of families and of the conformance corpus's families. FamilyRegistryTest checks
     * that conformance/diagnostics.md, tools/oracle/families.mjs, tools/ci/stages.yml, pitFamilies in
     * merfolk-core/build.gradle.kts and tools/coverage/coverage-table.py list the same.
     */
    val ALL: List<DiagramFamily<*>> = listOf(
        FlowchartFamily,
        SequenceFamily,
        StateFamily,
        ClassFamily,
        ErFamily,
        PieFamily,
        GanttFamily,
        MindmapFamily,
        TimelineFamily,
        GitGraphFamily,
        JourneyFamily,
        QuadrantFamily,
        XyChartFamily,
        RadarFamily,
        SankeyFamily,
        BlockFamily,
        PacketFamily,
        ArchitectureFamily,
        KanbanFamily,
        RequirementFamily,
        C4Family,
        InfoFamily,
        IshikawaFamily,
        EventModelingFamily,
        TreemapFamily,
    )

    /** The family Mermaid's detector [id] means, or null for a diagram type merfolk has no family for. */
    fun forMermaidId(id: String): DiagramFamily<*>? {
        for (f in ALL) {
            if (id in f.mermaidIds) return f
        }
        return null
    }

    /** The family whose model [model] is; null never happens, since every model is a family's. */
    fun of(model: DiagramModel): DiagramFamily<*>? {
        for (f in ALL) {
            if (f.model(model) != null) return f
        }
        return null
    }

    /** The family of diagrams of [type], or null for a type merfolk does not know. */
    fun of(type: DiagramType): DiagramFamily<*>? {
        for (f in ALL) {
            if (f.diagramType == type) return f
        }
        return null
    }

    /**
     * Parses [source]: the source length limit, Mermaid's preprocessing, Mermaid's detectType, then
     * the family's parser. A source no detector matches goes to the flowchart parser, which reports
     * it as an `MF1001` unknown diagram type (Mermaid's `UnknownDiagramError`) unless it is a
     * flowchart after all; a diagram type merfolk has no family for is an `MF1001` naming it.
     */
    fun parse(source: String, mode: ParseMode, limits: Limits, control: Control): ParseResult {
        val result = parseFamily(source, mode, limits, control)
        val model = result.model ?: return result
        val long = longLabels(model)
        if (long.isEmpty()) return result
        return ParseResult(model, result.diagnostics + long, result.statements, result.held)
    }

    private fun parseFamily(source: String, mode: ParseMode, limits: Limits, control: Control): ParseResult {
        ParseContext.sourceTooLong(source, limits)?.let { return it }
        val src = MermaidSource(source)
        val detected = DiagramDetector.detect(src.detectionText, src.text)
            ?: return FlowParser(source, mode, limits, control, src, detected = false).parse()
        val context = ParseContext(source, mode, limits, control, src, detected)
        val family = detected.family
        if (family != null) return family.parse(context)
        // The type's own config key, if it has one, is where its settings would be.
        val id = detected.mermaidId
        return context.unsupportedFamily(IgnoredConfigSection(id, id))
    }

    /**
     * `MF3011` warnings for [model]'s texts past the label length limit ([LabelLength]), which are
     * drawn cut (a Markdown label's text as its lexer is given it, [LongLabels.lexed]): one per element
     * with such a text, over the element's range, in model order, then one over 0..0 for each
     * diagram-level text (a title, an axis or a quadrant's name, a section). Each family's
     * [DiagramFamily.longLabels] names its texts.
     */
    fun longLabels(model: DiagramModel): List<Diagnostic> {
        val w = LongLabels()
        for (f in ALL) {
            if (f.longLabelsOf(model, w)) break
        }
        return w.diagnostics
    }

    /**
     * `MF2009` warnings for what [model] has that merfolk reads and Mermaid draws but merfolk does not
     * (icons and images), one per element, in model order: [Merfolk.validate]'s, never the parse's. Each
     * family's [DiagramFamily.notDrawn] names them.
     */
    fun notDrawn(model: DiagramModel): List<Diagnostic> {
        val out = NotDrawn()
        for (f in ALL) {
            if (f.notDrawnOf(model, out)) break
        }
        return out.diagnostics
    }

    /**
     * The scene for [model]: [Merfolk.scene]'s work, by family. [now] is the host's clock, for Gantt
     * charts. Every family measures through [ChargedMeasurer], so measured text is charged to
     * [control]; a render [control] stopped has no scene, whichever check saw it. A scene drawn after
     * optional layout work stopped at its share of the budget ([Control.optionalCut]) notes it with
     * an `MF3013`, after the family's own diagnostics.
     */
    fun scene(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double? = null,
    ): SceneResult {
        val charged = ChargedMeasurer(measurer, control)
        for (f in ALL) {
            val result = f.sceneOf(model, charged, theme, control, viewport, policy, prior, now) ?: continue
            if (result.scene != null && control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            if (result.scene != null && control.optionalCut) return SceneResult(result.scene, result.diagnostics + Merfolk.cutShortDiagnostic(control))
            return result
        }
        return notDrawnYet("Diagrams of no family")
    }

    /** The size guess for [model] laid out for [viewport] under [policy], before it is fitted to a width. */
    fun estimate(model: DiagramModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        for (f in ALL) {
            val size = f.estimateOf(model, viewport, policy)
            if (size != null) return size
        }
        return EstimatedSize.ZERO
    }

    /**
     * [model] drawn in [direction] instead of its own, for the streaming session's direction hold.
     * Only called for a model whose [DiagramModel.direction] is not null.
     */
    fun withDirection(model: DiagramModel, direction: FlowDirection): DiagramModel {
        for (f in ALL) {
            val directed = f.withDirectionOf(model, direction)
            if (directed != null) return directed
        }
        return model
    }

    /** Whether [model]'s family may turn it to fit a narrow width ([FlipPolicy.canFlip]). */
    fun canFlip(model: DiagramModel): Boolean {
        for (f in ALL) {
            val can = f.canFlipOf(model)
            if (can != null) return can
        }
        return false
    }

    /** Whether [family] parses its diagrams yet ([DiagramFamily.supported]). */
    fun isSupported(family: DiagramFamily<*>): Boolean = family.supported

    /** Every family's own diagnostic codes, in registry order (the shared ones are in [DiagnosticCode.ALL] first). */
    val familyCodes: List<DiagnosticCode>
        get() {
            val out = ArrayList<DiagnosticCode>()
            for (f in ALL) out.addAll(f.codes)
            return out
        }

    /** The answer of a family that does not draw yet: no scene, and an internal error naming it. */
    fun notDrawnYet(what: String): SceneResult =
        SceneResult(null, listOf(Merfolk.internalErrorDiagnostic("$what are not drawn yet")))
}

/** [Families.notDrawn]' list: one `MF2009` warning per call. */
internal class NotDrawn {
    val diagnostics = ArrayList<Diagnostic>()

    /** The icon [name] of the element over [range] is not drawn; merfolk draws [instead]. */
    fun icon(range: SourceRange, name: String, instead: String) {
        diagnostics.add(Diagnostic(DiagnosticCode.NOT_DRAWN, Severity.WARNING, "The icon '$name' is not drawn: merfolk draws $instead", range))
    }

    /** The image at [url] of the element over [range] is not drawn; merfolk draws [instead]. */
    fun image(range: SourceRange, url: String, instead: String) {
        diagnostics.add(Diagnostic(DiagnosticCode.NOT_DRAWN, Severity.WARNING, "The image '$url' is not drawn: merfolk draws $instead", range))
    }
}

/** [Families.longLabels]' list: one warning per call that has a text past the limit. */
internal class LongLabels {
    val diagnostics = ArrayList<Diagnostic>()

    fun check(range: SourceRange?, vararg texts: String?) {
        for (t in texts) {
            if (t != null && t.length > LabelLength.MAX_LENGTH) {
                diagnostics.add(
                    Diagnostic(
                        DiagnosticCode.LABEL_TOO_LONG, Severity.WARNING,
                        "A label is longer than the limit of ${LabelLength.MAX_LENGTH} characters; it is drawn cut, ending in …",
                        range ?: SourceRange(0, 0, 1, 1, 1, 1),
                    ),
                )
                return
            }
        }
    }

    companion object {
        /**
         * What [MarkdownLabel.parse] is given for a Markdown label written [raw], trimmed and with `<br>` a
         * line break, which is what its cut is made on: a label past the limit only by its `<br>`s is drawn
         * whole. Never longer than [raw], so a short one is [raw] itself.
         */
        fun lexed(raw: String): String =
            if (raw.length <= LabelLength.MAX_LENGTH) raw else MermaidLexing.breakLines(MermaidLexing.jsTrim(raw))
    }
}
