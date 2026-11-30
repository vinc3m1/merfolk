// The git graph family's entry points: internal. Port changes line by line to GitGraphFamily.kt.
//
// The lexer is GitGraphLexer.swift, the parser and database GitGraphParser.swift (Mermaid 12.2.0's
// gitGraph.langium and gitGraphAst.ts), the model GitGraphModel.swift, and the layout and scene
// GitGraphScene.swift (Pele's git renderer, in Mermaid's redux colours). `Families` and `DiagramModel`
// call only what is below.

enum GitGraphFamily: DiagramFamily {
    typealias Model = GitGraphModel

    static let diagramType = DiagramType.gitGraph
    static let corpusName = "gitgraph"
    static let mermaidIds: [String] = ["gitGraph"]
    static let displayName = "Git graph"
    static let nodeRole = ElementRole.commit
    static let clusterRole = ElementRole.branch
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.commit, "commit", "commits"), SummaryNoun(.branch, "branch", "branches")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(580, 20)

    static func model(_ model: DiagramModel) -> GitGraphModel? { if case .gitGraph(let m) = model { m } else { nil } }

    static func wrap(_ model: GitGraphModel) -> DiagramModel { .gitGraph(model) }

    /// `MF1581`: a statement Mermaid's git graph database throws on (the message is Mermaid's).
    static var rejectedByDatabase: DiagnosticCode { DiagnosticCode.family("MF1581") }

    /// `MF2581`: a commit id given twice; Mermaid keeps only the later commit, so the earlier one is not drawn.
    static var duplicateCommitId: DiagnosticCode { DiagnosticCode.family("MF2581") }

    static var codes: [DiagnosticCode] { [rejectedByDatabase, duplicateCommitId] }

    /// The family's settings: the `gitGraph:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `gitGraph`.
    static func configSection() -> ConfigSection { GitGraphConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a git graph (`ParseContext.detected` has the
    /// header word). Strict mode accepts and rejects as Mermaid 12.2.0 does; lenient mode skips bad
    /// statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { GitGraphParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `.adaptive`, a graph that runs across (LR) and is wider than
    /// `viewport` allows at readable size is drawn down (TB) instead when that is narrower, as Pele's
    /// `turnToFit` does; after a turn (`prior`) it stays turned or turns back by `FlipPolicy`'s rule.
    static func scene(
        _ model: GitGraphModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        GitGraphScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: GitGraphModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        GitGraphScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the commits (seq order), the
    /// parent links, then the branches (drawing order) when they are shown.
    static func elementIds(_ model: GitGraphModel) -> [String] {
        var ids: [String] = []
        for c in model.commits { ids.append(c.elementId) }
        for link in links(model) { ids.append(link.elementId) }
        if model.config.showBranches {
            for b in model.branches { ids.append(b.elementId) }
        }
        return ids
    }

    /// A line from a commit's parent to it: `parent` and `child` are indices into the model's commits,
    /// `index` the parent's place in the child's parents (1 for a merge's merged branch or a
    /// cherry-pick's picked commit). `elementId` is `edge:` + parent id + `->` + child id + `#n`, n
    /// counting earlier links with the same text.
    struct Link {
        let parent: Int
        let child: Int
        let index: Int
        let elementId: String
    }

    /// Every link drawn, in Mermaid's order (each commit's parents in turn); a parent no longer in the
    /// map (its id was reused) or the commit itself is skipped, as Pele's renderer does.
    static func links(_ model: GitGraphModel) -> [Link] {
        var byId: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in 0..<model.commits.count { byId[Array(model.commits[k].id.utf16)] = k }
        var seen: [[UInt16]: Int] = [:] // lookup only, never iterated
        var out: [Link] = []
        for k in 0..<model.commits.count {
            let c = model.commits[k]
            for j in 0..<c.parents.count {
                guard let p = byId[Array(c.parents[j].utf16)] else { continue }
                if p == k { continue }
                let base = "edge:" + c.parents[j] + "->" + c.id
                let key = Array(base.utf16)
                let n = seen[key] ?? 0
                seen[key] = n + 1
                out.append(Link(parent: p, child: k, index: j, elementId: base + "#" + String(n)))
            }
        }
        return out
    }

    /// A graph that runs across (LR).
    static func canFlip(_ model: GitGraphModel) -> Bool { model.direction == .lr }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: GitGraphModel, _ direction: FlowDirection) -> GitGraphModel {
        GitGraphModel(
            direction, model.commits, model.branches, model.currentBranch, model.head, config: model.config, accTitle: model.accTitle,
            accDescr: model.accDescr, title: model.title, frontmatterTitle: model.frontmatterTitle, themeVariables: model.themeVariables
        )
    }

    static func longLabels(_ model: GitGraphModel, _ labels: inout LongLabels) {
        // A commit's message is not drawn; its id is, unless Mermaid leaves it out.
        for c in model.commits { labels.check(c.range, [GitGraphScene.labelled(model, c) ? c.id : nil] + c.tags) }
        for b in model.branches { labels.check(b.range, b.name) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        GitGraphScene.derived(resolved, dark)
    }
}
