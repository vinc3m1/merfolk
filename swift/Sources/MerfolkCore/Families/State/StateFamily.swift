// The state diagram family's entry points: internal. Port changes line by line to StateFamily.kt.
//
// The parser is StateLexer.swift and StateParser.swift (Mermaid 12.2.0's stateDiagram.jison and
// StateDB), the model StateModel.swift, the layout StateLayout.swift (Pele's state renderer on the
// compound layout) and the scene StateScene.swift. `Families` and `DiagramModel` call only what is below.

enum StateFamily: DiagramFamily {
    typealias Model = StateModel

    static let diagramType = DiagramType.state
    static let corpusName = "state"
    static let mermaidIds: [String] = ["stateDiagram"]
    static let displayName = "State diagram"
    static let nodeRole = ElementRole.state
    static let edgeRole = ElementRole.transition
    static let clusterRole = ElementRole.compositeState
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.state, "state", "states"),
        SummaryNoun(.transition, "transition", "transitions"),
        SummaryNoun(.compositeState, "composite state", "composite states"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(200, 100)

    static func model(_ model: DiagramModel) -> StateModel? { if case .state(let m) = model { m } else { nil } }

    static func wrap(_ model: StateModel) -> DiagramModel { .state(model) }

    /// `MF1201`: Mermaid's lexer throws on a composite state whose name has a space (`state a b {`).
    static var stateNameNotOneWord: DiagnosticCode { DiagnosticCode.family("MF1201") }

    /// `MF1202`: a composite state with descriptions besides its label, which Mermaid's StateDB throws on.
    static var groupDescription: DiagnosticCode { DiagnosticCode.family("MF1202") }

    static var codes: [DiagnosticCode] { [stateNameNotOneWord, groupDescription] }

    /// The family's settings: the `state:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `stateDiagram`.
    static func configSection() -> ConfigSection { IgnoredConfigSection("state", "stateDiagram") }

    /// Parses `context`'s source, which Mermaid detects as a state diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { StateParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not. Under
    /// `LayoutPolicy.adaptive`, a top level that runs across (LR, RL) and does not fit `viewport` at
    /// readable size is drawn down instead (TB, BT) when that is narrower, as Pele's `turnToFit` does;
    /// after a flip (`prior`) it stays turned or turns back by `FlipPolicy`'s rule.
    static func scene(
        _ model: StateModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        let items = model.nodes.count + model.edges.count
        if items > PeleLayout.maxItems {
            let message = "The diagram has \(items) nodes, subgraphs and edges to lay out; the limit is \(PeleLayout.maxItems)"
            return SceneResult(nil, [Diagnostic(code: .tooLargeToLayOut, severity: .error, message: message, range: diagramRange(model))])
        }
        let budget = viewport.budget(theme.metrics.fontSize)
        var direction = model.drawnDirection
        let outcome = StateLayout.layout(model, measurer, theme, control, direction)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        guard var laidOut = outcome.laidOut else {
            return SceneResult(nil, [Merfolk.layoutFailedDiagnostic(outcome.error, diagramRange(model))])
        }
        var layouts = 1
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let flip = FlipPolicy.of(canFlip: policy == .adaptive && canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        if flip.tries(laidOut.width) {
            let down: FlowDirection = direction == .rl ? .bt : .tb
            let turned = StateLayout.layout(model, measurer, theme, control, down)
            layouts += 1
            if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            if let t = turned.laidOut, flip.narrower(t.width, laidOut.width) {
                laidOut = t
                direction = down
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision.flippedDecision
            }
        }
        let size = theme.metrics.fontSize
        let floor = viewport.widthClass.floor
        let fitTextSize = !viewport.widthClass.isBounded || !(laidOut.width > floor) ? size : size * (floor / laidOut.width)
        let report = AdaptationReport(
            adaptations, laidOut.measurerFallback, policy, viewport.widthClass, direction, nil, 0,
            laidOut.width <= budget, fitTextSize, layouts, layouts, decision
        )
        let scene = StateScene.build(model, laidOut, theme, report, control)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// From the start of the earliest node or edge range to the end of the latest.
    private static func diagramRange(_ model: StateModel) -> SourceRange {
        var first: SourceRange?
        var last: SourceRange?
        for n in model.nodes {
            if first == nil || n.range.start < (first?.start ?? 0) { first = n.range }
            if last == nil || n.range.end > (last?.end ?? 0) { last = n.range }
        }
        for e in model.edges {
            if first == nil || e.range.start < (first?.start ?? 0) { first = e.range }
            if last == nil || e.range.end > (last?.end ?? 0) { last = e.range }
        }
        guard let f = first, let l = last else { return SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1) }
        return SourceRange(start: f.start, end: l.end, startLine: f.startLine, startColumn: f.startColumn, endLine: l.endLine, endColumn: l.endColumn)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    /// States laid out in ranks of up to six, at a typical state's size and Pele's state spacing, with
    /// the composite states' padding; under `LayoutPolicy.adaptive`, turned down when that fits where
    /// across does not, as the scene does.
    static func estimate(_ model: StateModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        var states = 0
        var composites = 0
        for node in model.nodes {
            if node.isGroup {
                if node.shape == .composite { composites += 1 }
            } else {
                states += 1
            }
        }
        if states == 0 && composites == 0 { return .zero }
        let authored = guess(states, composites, model.drawnDirection)
        if policy != .adaptive { return authored }
        let budget = viewport.budget(Theme.neoLite.metrics.fontSize)
        if authored.width <= budget { return authored }
        if model.drawnDirection != .lr && model.drawnDirection != .rl { return authored }
        let turned = guess(states, composites, model.drawnDirection == .rl ? .bt : .tb)
        return turned.width < authored.width ? turned : authored
    }

    private static func guess(_ states: Int, _ composites: Int, _ direction: FlowDirection) -> EstimatedSize {
        let m = Theme.neoLite.metrics
        let n = states > 0 ? states : 1
        let nodeWidth = 100.0
        let nodeHeight = m.fontSize * 1.25 + 20.0
        let breadth = 1 + (n - 1) / 6
        let ranks = (n + breadth - 1) / breadth
        let room = Double(composites) * 32.0
        let pad = m.diagramPadding * 2.0
        let across = Double(breadth)
        let along = Double(ranks)
        if direction == .lr || direction == .rl {
            return EstimatedSize(
                width: pad + room + along * nodeWidth + (along - 1.0) * 44.0, height: pad + room + across * nodeHeight + (across - 1.0) * 40.0
            )
        }
        return EstimatedSize(
            width: pad + room + across * nodeWidth + (across - 1.0) * 40.0, height: pad + room + along * nodeHeight + (along - 1.0) * 44.0
        )
    }

    /// A top level that runs across (LR, RL).
    static func canFlip(_ model: StateModel) -> Bool { model.drawnDirection == .lr || model.drawnDirection == .rl }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: StateModel, _ direction: FlowDirection) -> StateModel {
        StateModel(
            direction: direction, nodes: model.nodes, edges: model.edges, classDefs: model.classDefs, links: model.links,
            accTitle: model.accTitle, accDescr: model.accDescr, title: model.title, themeVariables: model.themeVariables,
            markdownAutoWrap: model.markdownAutoWrap, declaredDirection: model.declaredDirection
        )
    }

    static func longLabels(_ model: StateModel, _ labels: inout LongLabels) {
        for n in model.nodes { labels.check(n.range, [n.label] + n.descriptions) }
        for e in model.edges { labels.check(e.range, e.label) }
        labels.check(nil, model.title)
    }
}
