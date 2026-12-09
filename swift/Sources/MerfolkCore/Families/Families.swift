// The one place that knows every diagram family: internal. Port changes line by line to Families.kt.
//
// Each family is one `DiagramFamily` enum in its own file (FlowchartFamily.swift for flowcharts, one
// <Name>Family.swift for each other family, such as SequenceFamily.swift or PieFamily.swift), with its
// model in its own file (one <Name>Model.swift for each family but the flowchart) and a case of
// DiagramModel, all in the family's folder (Families/Pie/ for PieFamily.swift and PieModel.swift), and
// `all` lists them. The flowchart's model, FlowchartModel.swift, is in Api/ because it also defines
// DiagramModel and the graph types other families share. Everything per family is derived from that
// list, so a family adds code to its own files, a DiagramModel case and a line here
// (conformance/README.md, "Adding a diagram family").

enum Families {
    /// Every diagram family, in registry order: the order of `DiagnosticCode.all`'s family codes, of
    /// README.md's table of families and of the conformance corpus's families. FamilyRegistryTests
    /// checks that conformance/diagnostics.md, tools/oracle/families.mjs, tools/ci/stages.yml, pitFamilies
    /// in merfolk-core/build.gradle.kts and tools/coverage/coverage-table.py list the same.
    static let all: [any DiagramFamily.Type] = [
        FlowchartFamily.self,
        SequenceFamily.self,
        StateFamily.self,
        ClassFamily.self,
        ErFamily.self,
        PieFamily.self,
        GanttFamily.self,
        MindmapFamily.self,
        TimelineFamily.self,
        GitGraphFamily.self,
        JourneyFamily.self,
        QuadrantFamily.self,
        XyChartFamily.self,
        RadarFamily.self,
        SankeyFamily.self,
        BlockFamily.self,
        PacketFamily.self,
        ArchitectureFamily.self,
        KanbanFamily.self,
        RequirementFamily.self,
        C4Family.self,
        InfoFamily.self,
        IshikawaFamily.self,
        EventModelingFamily.self,
        TreemapFamily.self,
    ]

    /// The family Mermaid's detector `id` means, or nil for a diagram type merfolk has no family for.
    static func forMermaidId(_ id: String) -> (any DiagramFamily.Type)? {
        for f in all where f.mermaidIds.contains(id) { return f }
        return nil
    }

    /// The family whose model `model` is; nil never happens, since every model is a family's.
    static func of(_ model: DiagramModel) -> (any DiagramFamily.Type)? {
        for f in all where f.owns(model) { return f }
        return nil
    }

    /// The family of diagrams of `type`, or nil for a type merfolk does not know.
    static func of(_ type: DiagramType) -> (any DiagramFamily.Type)? {
        for f in all where f.diagramType == type { return f }
        return nil
    }

    /// Parses `source`: the source length limit, Mermaid's preprocessing, Mermaid's detectType, then
    /// the family's parser. A source no detector matches goes to the flowchart parser, which reports
    /// it as an `MF1001` unknown diagram type (Mermaid's `UnknownDiagramError`) unless it is a
    /// flowchart after all; a diagram type merfolk has no family for is an `MF1001` naming it. Nil when an index was out of range (Kotlin throws there;
    /// `Merfolk.parse` reports the same MF9001).
    static func parse(_ text: String, _ mode: ParseMode, _ limits: Limits, _ control: Control) -> ParseResult? {
        guard let result = parseFamily(text, mode, limits, control) else { return nil }
        guard let model = result.model else { return result }
        let long = longLabels(model)
        if long.isEmpty { return result }
        return ParseResult(model: model, diagnostics: result.diagnostics + long, statements: result.statements, held: result.held)
    }

    private static func parseFamily(_ text: String, _ mode: ParseMode, _ limits: Limits, _ control: Control) -> ParseResult? {
        if let tooLong = ParseContext.sourceTooLong(text, limits) { return tooLong }
        let source = Array(text.utf16)
        let src = MermaidSource(source)
        guard let detected = DiagramDetector.detect(src.detectionText, src.text) else {
            let parser = FlowParser(units: source, mode, limits, control, prepared: src, detected: false)
            let result = parser.parse()
            return parser.faulted ? nil : result
        }
        let context = ParseContext(source, mode, limits, control, src, detected)
        let result: ParseResult
        if let family = detected.family {
            result = family.parse(context)
        } else {
            // The type's own config key, if it has one, is where its settings would be.
            let id = detected.mermaidId
            result = context.unsupportedFamily(IgnoredConfigSection(id, id))
        }
        return context.faulted ? nil : result
    }

    /// `MF3011` warnings for `model`'s texts past the label length limit (``LabelLength``), which are drawn
    /// cut (a Markdown label's text as its lexer is given it, `LongLabels.lexed`): one per element with
    /// such a text, over the element's range, in model order, then one over 0..0 for each diagram-level
    /// text (a title, an axis or a quadrant's name, a section). Each family's `DiagramFamily.longLabels`
    /// names its texts.
    static func longLabels(_ model: DiagramModel) -> [Diagnostic] {
        var w = LongLabels()
        for f in all {
            if f.longLabelsOf(model, &w) { break }
        }
        return w.diagnostics
    }

    /// `MF2009` warnings for what `model` has that merfolk reads and Mermaid draws but merfolk does not
    /// (icons and images), one per element, in model order: `Merfolk.validate`'s, never the parse's. Each
    /// family's `DiagramFamily.notDrawn` names them.
    static func notDrawn(_ model: DiagramModel) -> [Diagnostic] {
        var out = NotDrawn()
        for f in all {
            if f.notDrawnOf(model, &out) { break }
        }
        return out.diagnostics
    }

    /// The scene for `model`: `Merfolk.scene`'s work, by family. `now` is the host's clock, for Gantt
    /// charts. Every family measures through `ChargedMeasurer`, so measured text is charged to
    /// `control`; a render `control` stopped has no scene, whichever check saw it. A scene drawn after
    /// optional layout work stopped at its share of the budget (`Control.optionalCut`) notes it with
    /// an `MF3013`, after the family's own diagnostics.
    static func scene(
        _ model: DiagramModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double? = nil
    ) -> SceneResult {
        let charged = ChargedMeasurer(measurer, control)
        for f in all {
            guard let result = f.sceneOf(model, charged, theme, control, viewport: viewport, policy: policy, prior: prior, now: now) else {
                continue
            }
            if result.scene != nil && control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            if result.scene != nil && control.optionalCut { return SceneResult(result.scene, result.diagnostics + [Merfolk.cutShortDiagnostic(control)]) }
            return result
        }
        return notDrawnYet("Diagrams of no family")
    }

    /// The size guess for `model` laid out for `viewport` under `policy`, before it is fitted to a width.
    static func estimate(_ model: DiagramModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        for f in all {
            if let size = f.estimateOf(model, viewport: viewport, policy: policy) { return size }
        }
        return EstimatedSize.zero
    }

    /// `model` drawn in `direction` instead of its own, for the streaming session's direction hold.
    /// Only called for a model whose `DiagramModel.direction` is not nil.
    static func withDirection(_ model: DiagramModel, _ direction: FlowDirection) -> DiagramModel {
        for f in all {
            if let directed = f.withDirectionOf(model, direction) { return directed }
        }
        return model
    }

    /// Whether `model`'s family may turn it to fit a narrow width (`FlipPolicy.canFlip`).
    static func canFlip(_ model: DiagramModel) -> Bool {
        for f in all {
            if let can = f.canFlipOf(model) { return can }
        }
        return false
    }

    /// Whether `family` parses its diagrams yet (`DiagramFamily.supported`).
    static func isSupported(_ family: any DiagramFamily.Type) -> Bool { family.supported }

    /// Every family's own diagnostic codes, in registry order (the shared ones are in `DiagnosticCode.all` first).
    static var familyCodes: [DiagnosticCode] {
        var out: [DiagnosticCode] = []
        for f in all { out += f.codes }
        return out
    }

    /// The answer of a family that does not draw yet: no scene, and an internal error naming it.
    static func notDrawnYet(_ what: String) -> SceneResult {
        SceneResult(nil, [Merfolk.internalErrorDiagnostic("\(what) are not drawn yet")])
    }
}

/// `Families.notDrawn`' list: one `MF2009` warning per call.
struct NotDrawn {
    var diagnostics: [Diagnostic] = []

    /// The icon `name` of the element over `range` is not drawn; merfolk draws `instead`.
    mutating func icon(_ range: SourceRange, _ name: String, _ instead: String) {
        diagnostics.append(
            Diagnostic(code: .notDrawn, severity: .warning, message: "The icon '\(name)' is not drawn: merfolk draws \(instead)", range: range)
        )
    }

    /// The image at `url` of the element over `range` is not drawn; merfolk draws `instead`.
    mutating func image(_ range: SourceRange, _ url: String, _ instead: String) {
        diagnostics.append(
            Diagnostic(code: .notDrawn, severity: .warning, message: "The image '\(url)' is not drawn: merfolk draws \(instead)", range: range)
        )
    }
}

/// `Families.longLabels`' list: one warning per call that has a text past the limit.
struct LongLabels {
    var diagnostics: [Diagnostic] = []

    mutating func check(_ range: SourceRange?, _ texts: String?...) { check(range, texts) }

    mutating func check(_ range: SourceRange?, _ texts: [String?]) {
        for t in texts {
            guard let t, LabelLength.isLong(t) else { continue }
            diagnostics.append(
                Diagnostic(
                    code: .labelTooLong, severity: .warning,
                    message: "A label is longer than the limit of \(LabelLength.maxLength) characters; it is drawn cut, ending in …",
                    range: range ?? SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
                )
            )
            return
        }
    }

    /// What `MarkdownLabel.parse` is given for a Markdown label written `raw`, trimmed and with `<br>` a
    /// line break, which is what its cut is made on: a label past the limit only by its `<br>`s is drawn
    /// whole. Never longer than `raw`, so a short one is `raw` itself.
    static func lexed(_ raw: String) -> String {
        LabelLength.isLong(raw) ? MermaidLexing.breakLines(MermaidLexing.jsTrim(raw)) : raw
    }
}
