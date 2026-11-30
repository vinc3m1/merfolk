package com.makeramen.merfolk.core

// The class diagram family's entry points: internal. Port changes line by line to ClassFamily.swift.
//
// [Families] and [DiagramModel] call only what is below; keep the signatures. The family itself is
// in Class*.kt: the lexer and parser (ClassLexer.kt, ClassParser.kt, on [ParseContext] and
// [MermaidLexing]), the model (ClassModel.kt), member and entity text (ClassText.kt,
// ClassEntityText.kt), and the layout, scene and size guess (ClassScene.kt, with [SceneMarkers] and
// [SceneText]). Its config section is in ClassParser.kt, and its diagnostic codes are listed here.

internal object ClassFamily : DiagramFamily<ClassModel> {
    override val diagramType: DiagramType = DiagramType.CLASS
    override val corpusName: String = "class"
    override val mermaidIds: List<String> = listOf("classDiagram")
    override val displayName: String = "Class diagram"
    override val edgeRole: ElementRole = ElementRole.RELATION
    override val clusterRole: ElementRole = ElementRole.NAMESPACE
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.CLASS, "class", "classes"),
        SummaryNoun(ElementRole.INTERFACE, "interface", "interfaces"),
        SummaryNoun(ElementRole.RELATION, "relation", "relations"),
        SummaryNoun(ElementRole.NAMESPACE, "namespace", "namespaces"),
        SummaryNoun(ElementRole.NOTE, "note", "notes"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(300, 100)

    override fun model(model: DiagramModel): ClassModel? = model as? ClassModel

    override val codes: List<DiagnosticCode>
        get() = listOf(ClassParser.CLASS_NOT_DECLARED, ClassParser.INVALID_METHOD)

    /**
     * The family's settings: the `class:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `classDiagram`.
     */
    override fun configSection(): ConfigSection = ClassConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a class diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = ClassParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    override fun scene(
        model: ClassModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = ClassScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: ClassModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = ClassScene.estimate(model, viewport, policy)

    /** A diagram running across (LR, RL). */
    override fun canFlip(model: ClassModel): Boolean = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    override fun withDirection(model: ClassModel, direction: FlowDirection): ClassModel = model.withDirection(direction)

    override fun longLabels(model: ClassModel, labels: LongLabels) {
        for (c in model.classes) {
            val texts = ArrayList<String?>()
            texts.add(c.label)
            for (m in c.members) texts.add(m.displayText)
            for (m in c.methods) texts.add(m.displayText)
            texts.addAll(c.annotations)
            labels.check(c.range, *texts.toTypedArray())
        }
        for (r in model.relations) labels.check(r.range, r.title, r.title1, r.title2)
        for (n in model.notes) labels.check(n.range, n.text)
        for (n in model.namespaces) labels.check(n.range, n.label)
        for (i in model.interfaces) labels.check(i.range, i.label)
        labels.check(null, model.title)
    }
}
