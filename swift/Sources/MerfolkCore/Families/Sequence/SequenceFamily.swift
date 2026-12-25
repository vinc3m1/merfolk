// The sequence diagram family's entry points: internal. Port changes line by line to SequenceFamily.kt.
//
// The parser is SequenceParser.swift (over SequenceLexer.swift), the model SequenceModel.swift, the
// settings SequenceConfig.swift, the layout SequenceLayout.swift (Mermaid's sequenceRenderer maths), the
// scene SequenceScene.swift, and SequenceTranscript.swift the transcript a host can ask for instead
// (`LayoutPolicy.transcript`). `Families` and `DiagramModel` call only what is below.

enum SequenceFamily: DiagramFamily {
    typealias Model = SequenceModel

    static let diagramType = DiagramType.sequence
    static let corpusName = "sequence"
    static let mermaidIds: [String] = ["sequence"]
    static let displayName = "Sequence diagram"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.participant, "participant", "participants"),
        SummaryNoun(.message, "message", "messages"),
        SummaryNoun(.note, "note", "notes"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(100, 100)
    static var hasTranscript: Bool { true }

    static func model(_ model: DiagramModel) -> SequenceModel? { if case .sequence(let m) = model { m } else { nil } }

    static func wrap(_ model: SequenceModel) -> DiagramModel { .sequence(model) }

    static let codes: [DiagnosticCode] = SequenceParser.codes

    /// The `sequence:` settings of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { SequenceConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a sequence diagram.
    static func parse(_ context: ParseContext) -> ParseResult { SequenceParser(context).parse() }

    /// Thrown inside a layout when the host's measurer fails, to measure everything again with the test measurer.
    private struct MeasurerFailed: Error {}

    /// The host's measurer, one request at a time, checked as the flowchart planner checks it.
    private struct Guarded: SequenceMeasure {
        let measurer: any TextMeasurer

        func measure(_ request: TextRequest) throws -> TextMeasurement {
            let out = measurer.measure([request])
            guard out.count == 1, let m = out.first else { throw MeasurerFailed() }
            if !(m.width >= 0.0) || !(m.height >= 0.0) || m.width.isInfinite || m.height.isInfinite { throw MeasurerFailed() }
            return m
        }
    }

    private struct Test: SequenceMeasure {
        func measure(_ request: TextRequest) throws -> TextMeasurement {
            guard let m = TestTextMeasurer().measure([request]).first else { throw MeasurerFailed() }
            return m
        }
    }

    /// `Merfolk.scene` for `model`. As authored: Mermaid's layout. `.adaptive` for a bounded width: the
    /// bottom row of participants is left out (the view keeps the top row in sight instead,
    /// `Scene.stickyHeader`); then, while the diagram is wider than the width allows at readable size,
    /// or a note's text is wider than its note (`notesOverflow`), messages, notes and participant names
    /// wrap at Mermaid's participant width, then the participants move closer together and narrower
    /// (layout strategy doc, section 4.4). `.transcript`: the messages as a list (`SequenceTranscript`).
    static func scene(
        _ model: SequenceModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        var result: SceneResult
        do {
            result = try sceneWith(model, Guarded(measurer: measurer), false, theme, control, viewport, policy)
        } catch {
            do {
                result = try sceneWith(model, Test(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return result
    }

    private static func sceneWith(
        _ model: SequenceModel, _ measure: any SequenceMeasure, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> SceneResult {
        let fontSize = theme.metrics.fontSize
        if policy == .transcript {
            guard let scene = try SequenceTranscript.build(model, measure, theme, viewport, fallback, control) else {
                return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
            }
            return SceneResult(scene, [])
        }
        let budget = viewport.budget(fontSize)
        let adaptive = policy == .adaptive && budget != Double.infinity
        var conf = model.config
        var adaptations: [String] = []
        if adaptive && conf.mirrorActors {
            conf = conf.withMirrorActors(false)
            adaptations.append(Adaptations.hideFooter)
        }
        var layouts = 1
        if !control.charge(model.events.count + model.participants.count) {
            return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
        }
        var geometry = try SequenceLayout(model, measure, conf, fontSize, false, control).run()
        let overflow = adaptive && notesOverflow(geometry)
        if adaptive && (geometry.width > budget || overflow) {
            layouts += 1
            let wrapped = try SequenceLayout(model, measure, conf, fontSize, true, control).run()
            if wrapped.width < geometry.width || overflow {
                geometry = wrapped
                adaptations.append(Adaptations.wrapLabels)
            }
            if geometry.width > budget {
                layouts += 1
                let compact = conf.compact()
                let tight = try SequenceLayout(model, measure, compact, fontSize, true, control).run()
                if tight.width < geometry.width {
                    geometry = tight
                    conf = compact
                    if !adaptations.contains(Adaptations.wrapLabels) { adaptations.append(Adaptations.wrapLabels) }
                    adaptations.append(Adaptations.compactSpacing)
                }
            }
        }
        let fits = !viewport.widthClass.isBounded || geometry.width <= budget
        let floor = viewport.widthClass.floor
        let fitScale = viewport.widthClass.isBounded && geometry.width > floor ? floor / geometry.width : 1.0
        var ordered: [String] = []
        for a in adaptationOrder where adaptations.contains(a) { ordered.append(a) }
        let report = AdaptationReport(
            ordered, fallback, policy, policy == .adaptive ? viewport.widthClass : .unbounded, nil, nil, 0, fits, fontSize * fitScale, 1, layouts,
            .none
        )
        guard let scene = SequenceScene.build(model, geometry, theme, report, control) else {
            return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
        }
        return SceneResult(scene, [])
    }

    private static let adaptationOrder = [Adaptations.compactSpacing, Adaptations.wrapLabels, Adaptations.hideFooter]

    /// Whether a note's text, on the lines it was measured on, is wider than the room its note leaves it (by
    /// more than a point). Mermaid makes room between two participants for a note over both only when the
    /// note names them left to right (`Note over A,B` with A drawn first): over them named right to left, the
    /// note is as wide as their span and a long text runs out of it (and can run off the diagram), as Mermaid
    /// 12.2.0 draws it. The phone fit wraps it, as it wraps the same note named left to right.
    private static func notesOverflow(_ g: SequenceGeometry) -> Bool {
        for n in g.notes {
            guard let m = n.text else { continue }
            if m.width > n.width - 2.0 * g.conf.noteMargin + 1.0 { return true }
        }
        return false
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    /// Mermaid's participant width and spacing across, and a row per message and note down, the
    /// participant rows above and (unless the adaptive layout leaves it out) below.
    static func estimate(_ model: SequenceModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        let conf = model.config
        let n = model.participants.isEmpty ? 1 : model.participants.count
        let width = Double(n) * conf.width + Double(n - 1) * conf.actorMargin + 2.0 * conf.diagramMarginX
        var rows = 0.0
        for e in model.events {
            if e.kind.isMessage {
                rows += (e.from ?? "").utf16.elementsEqual((e.to ?? "").utf16) && e.from != nil ? 80.0 : 50.0
            } else if e.kind == .note {
                rows += 50.0
            } else if SequenceKinds.isBlockStart(e.kind) || SequenceKinds.isDivider(e.kind) {
                rows += 30.0
            } else if SequenceKinds.isBlockEnd(e.kind) {
                rows += 10.0
            }
        }
        let header = 73.0
        let bounded = viewport.widthClass.isBounded
        let mirror = conf.mirrorActors && !(policy == .adaptive && bounded)
        var height = header + rows + 2.0 * conf.diagramMarginY + 30.0
        if mirror { height += header + 3.0 * conf.boxMargin }
        if policy == .transcript {
            let w = bounded ? viewport.widthClass.floor : 360.0
            var lines = 1.0
            for e in model.events where e.kind.isMessage || e.kind == .note || SequenceKinds.isBlockStart(e.kind) { lines += 1.0 }
            return EstimatedSize(width: w, height: 48.0 + lines * 30.0)
        }
        return EstimatedSize(width: width, height: height)
    }

    /// Sequence diagrams have no direction: the model as it is.
    static func withDirection(_ model: SequenceModel, _ direction: FlowDirection) -> SequenceModel { model }

    static func longLabels(_ model: SequenceModel, _ labels: inout LongLabels) {
        for p in model.participants { labels.check(p.range, p.label) }
        for b in model.boxes { labels.check(b.range, b.name) }
        for e in model.events { labels.check(e.range, e.text) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    /// A participant's `properties` icon, which Mermaid draws in the corner of a box, a stack or a queue
    /// (`@name` one of its own, else an image's URL): merfolk draws none.
    static func notDrawn(_ model: SequenceModel, _ out: inout NotDrawn) {
        for p in model.participants {
            if p.type != "participant" && p.type != "collections" && p.type != "queue" { continue }
            guard case .str(let value)? = p.properties.get(Array("icon".utf16)) else { continue }
            let icon = MermaidLexing.jsTrim(value)
            guard let first = icon.first else { continue }
            if first == 0x40 {
                out.icon(p.range, utf16String(icon), "the participant without it")
            } else {
                out.image(p.range, utf16String(icon), "the participant without it")
            }
        }
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        SequenceScene.derived(resolved, dark)
    }
}
