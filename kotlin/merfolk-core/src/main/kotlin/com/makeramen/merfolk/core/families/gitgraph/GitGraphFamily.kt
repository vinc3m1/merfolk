package com.makeramen.merfolk.core

// The git graph family's entry points: internal. Port changes line by line to GitGraphFamily.swift.
//
// The lexer is GitGraphLexer.kt, the parser and database GitGraphParser.kt (Mermaid 12.2.0's
// gitGraph.langium and gitGraphAst.ts), the model GitGraphModel.kt, and the layout and scene
// GitGraphScene.kt (Pele's git renderer, in Mermaid's redux colours). [Families] and [DiagramModel]
// call only what is below.

internal object GitGraphFamily : DiagramFamily<GitGraphModel> {
    override val diagramType: DiagramType = DiagramType.GIT_GRAPH
    override val corpusName: String = "gitgraph"
    override val mermaidIds: List<String> = listOf("gitGraph")
    override val displayName: String = "Git graph"
    override val nodeRole: ElementRole = ElementRole.COMMIT
    override val clusterRole: ElementRole = ElementRole.BRANCH
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.COMMIT, "commit", "commits"),
        SummaryNoun(ElementRole.BRANCH, "branch", "branches"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(580, 20)

    override fun model(model: DiagramModel): GitGraphModel? = model as? GitGraphModel

    // Getters, not fields: DiagnosticCode.ALL reads codes while it initializes, which may be during this
    // object's own initialization.

    /** `MF1581`: a statement Mermaid's git graph database throws on (the message is Mermaid's). */
    val REJECTED_BY_DATABASE: DiagnosticCode get() = DiagnosticCode.family("MF1581")

    /** `MF2581`: a commit id given twice; Mermaid keeps only the later commit, so the earlier one is not drawn. */
    val DUPLICATE_COMMIT_ID: DiagnosticCode get() = DiagnosticCode.family("MF2581")

    override val codes: List<DiagnosticCode> get() = listOf(REJECTED_BY_DATABASE, DUPLICATE_COMMIT_ID)

    /**
     * The family's settings: the `gitGraph:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `gitGraph`.
     */
    override fun configSection(): ConfigSection = GitGraphConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a git graph ([ParseContext.detected] has the
     * header word). Strict mode accepts and rejects as Mermaid 12.2.0 does; lenient mode skips bad
     * statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = GitGraphParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a graph that runs across (LR) and is
     * wider than [viewport] allows at readable size is drawn down (TB) instead when that is narrower,
     * as Pele's `turnToFit` does; after a turn ([prior]) it stays turned or turns back by [FlipPolicy]'s rule.
     */
    override fun scene(
        model: GitGraphModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = GitGraphScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: GitGraphModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        GitGraphScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene, in its element-table order: the commits (seq order), the
     * parent links, then the branches (drawing order) when they are shown.
     */
    fun elementIds(model: GitGraphModel): List<String> {
        val ids = ArrayList<String>()
        for (c in model.commits) ids.add(c.elementId)
        for (link in links(model)) ids.add(link.elementId)
        if (model.config.showBranches) for (b in model.branches) ids.add(b.elementId)
        return ids
    }

    /**
     * A line from a commit's parent to it: [parent] and [child] are indices into the model's commits,
     * [index] the parent's place in the child's parents (1 for a merge's merged branch or a
     * cherry-pick's picked commit). [elementId] is `edge:` + parent id + `->` + child id + `#n`, n
     * counting earlier links with the same text.
     */
    class Link(val parent: Int, val child: Int, val index: Int, val elementId: String)

    /**
     * Every link drawn, in Mermaid's order (each commit's parents in turn); a parent no longer in the
     * map (its id was reused) or the commit itself is skipped, as Pele's renderer does.
     */
    fun links(model: GitGraphModel): List<Link> {
        val byId = HashMap<String, Int>() // lookup only, never iterated
        for (k in model.commits.indices) byId[model.commits[k].id] = k
        val seen = HashMap<String, Int>() // lookup only, never iterated
        val out = ArrayList<Link>()
        for (k in model.commits.indices) {
            val c = model.commits[k]
            for (j in c.parents.indices) {
                val p = byId[c.parents[j]] ?: continue
                if (p == k) continue
                val base = "edge:" + c.parents[j] + "->" + c.id
                val n = seen[base] ?: 0
                seen[base] = n + 1
                out.add(Link(p, k, j, "$base#$n"))
            }
        }
        return out
    }

    /** A graph that runs across (LR). */
    override fun canFlip(model: GitGraphModel): Boolean = model.direction == FlowDirection.LR

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    override fun withDirection(model: GitGraphModel, direction: FlowDirection): GitGraphModel = GitGraphModel(
        direction, model.commits, model.branches, model.currentBranch, model.head, model.config, model.accTitle,
        model.accDescr, model.title, model.frontmatterTitle, model.themeVariables,
    )

    override fun longLabels(model: GitGraphModel, labels: LongLabels) {
        // A commit's message is not drawn; its id is, unless Mermaid leaves it out.
        for (c in model.commits) labels.check(c.range, if (GitGraphScene.labelled(model, c)) c.id else null, *c.tags.toTypedArray())
        for (b in model.branches) labels.check(b.range, b.name)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        GitGraphScene.derived(resolved, dark)
}
