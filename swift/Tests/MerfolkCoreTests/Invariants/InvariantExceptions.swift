@_spi(Preview) @testable import MerfolkCore

// Where a family keeps a universal invariant in its own way, in one place, each with its reason.
// Ported line by line from kotlin/merfolk-core/src/test/.../invariants/InvariantExceptions.kt.
enum InvariantExceptions {
    /// The model's element ids (`FamilyConformance.elementIds`) that the scene draws. All of them, but
    /// a sequence diagram's block with nothing in it, which Mermaid does not draw either (its frame has
    /// no extent), so it has no element: `drawn` is the scene's ids.
    static func drawnModelIds(_ model: DiagramModel, _ drawn: Set<String>) -> [String] {
        let ids = FamilyConformanceHooks.of(model).elementIds(model)
        guard case .sequence = model else { return ids }
        return ids.filter { !$0.hasPrefix("block:") || drawn.contains($0) }
    }

    /// Elements that are drawn by another element's group: a sequence diagram's `else`, `and` and
    /// `option` sections are elements (so their conditions are read and tapped), drawn by their block's frame.
    static func drawnByAnother(_ model: DiagramModel) -> Set<String> {
        guard case .sequence(let m) = model else { return [] }
        var out = Set<String>()
        for e in m.events where SequenceKinds.isDivider(e.kind) {
            if let id = e.elementId { out.insert(id) }
        }
        return out
    }

    /// The ids a fitted scene (`what`: "phone", "narrow, streaming, turned" or "transcript") keeps of
    /// the authored `ids`: all of them, in order, with two exceptions, both open questions for the owner
    /// (docs/testing.md, "Invariant tests"):
    /// - a user journey stacked as cards for a phone lists each task's people on its card and drops the
    ///   actor legend, so its `actor:` elements are gone;
    /// - a sequence diagram's transcript shows participants as chips without their `box`, so its `box:`
    ///   elements are gone, and it shows an empty block's header row, so that block is an element there.
    static func keptWhenFitted(_ model: DiagramModel, _ what: String, _ fitted: Scene, _ ids: [String]) -> [String] {
        if case .journey = model, !fitted.elements.contains(where: { $0.id.hasPrefix("actor:") }) {
            return ids.filter { !$0.hasPrefix("actor:") }
        }
        if case .sequence = model, what == "transcript" {
            let drawn = Set(fitted.elements.map(\.id))
            return FamilyConformanceHooks.of(model).elementIds(model).filter { !$0.hasPrefix("box:") && (ids.contains($0) || drawn.contains($0)) }
        }
        return ids
    }

    /// The part of `el` that must be on the canvas: its bounds; for a Gantt chart the part right of the
    /// canvas's left edge, since a task's label drawn outside left of its bar can run past that edge,
    /// where Mermaid's view box cuts it too (and its section's box with it); for a sequence message between
    /// participants that are not neighbours, its line (`messageLine`).
    static func onCanvas(_ model: DiagramModel?, _ el: SceneElement) -> Box {
        let b = el.bounds
        if case .sequence(let m) = model { return messageLine(m, el) ?? b }
        guard case .gantt = model, b.x < 0.0 else { return b }
        return Box(0.0, b.y, b.x + b.width > 0.0 ? b.x + b.width : 0.0, b.height)
    }

    /// A sequence message between two participants that are not neighbours: its line across, not its label.
    /// Mermaid makes room for a message's label only between neighbours (getMaxMessageWidthPerActor widens the
    /// gap after a participant for a message to the one declared next to it, or to itself) and bounds the
    /// diagram by a message's line (boundMessage), so a label wider than the lifelines it spans can run past
    /// the canvas's edge, where Mermaid's view box cuts it too (Mermaid 12.2.0 in Chromium, 2026-12-01). Nil
    /// for every other element.
    private static func messageLine(_ model: SequenceModel, _ el: SceneElement) -> Box? {
        if !el.id.hasPrefix("message:") { return nil }
        guard let e = model.events.first(where: { $0.elementId == el.id }), let from = e.from, let toId = e.to,
            let to = model.participant(toId) else { return nil }
        if from == to.id || from == to.prevActor || from == to.nextActor { return nil }
        guard case .polyline(let line) = el.hitShape else { return nil }
        var x0 = Double.infinity
        var x1 = -Double.infinity
        for p in line.points {
            if p.x < x0 { x0 = p.x }
            if p.x > x1 { x1 = p.x }
        }
        if x0 > x1 { return nil }
        return Box(x0, el.bounds.y, x1 - x0, el.bounds.height)
    }

    /// Whether a phone-fitted `scene`'s nodes must not overlap (PhoneFitInvariantsTests.swift). Not in families whose
    /// nodes are drawn over each other as Mermaid draws them, whatever the width: a pie's slices (their shapes
    /// share the centre), a quadrant chart's points (where the data puts them, over each other and the axes), an
    /// XY chart's bars (each series over the others), a radar's curves, and a packet's fields (a field's shape
    /// holds every piece of it, on several rows). And a block diagram only once it is reflowed: as authored its
    /// grid is Mermaid's arithmetic, which can put a block over its neighbour; an Ishikawa diagram only once it
    /// is an outline: as authored its fishbone is Mermaid's geometry, which can put a cause's box over the texts
    /// of the pair before it.
    static func shapesApartWhenFitted(_ model: DiagramModel, _ scene: Scene) -> Bool {
        switch model {
        case .pie, .quadrant, .xyChart, .radar, .packet: return false
        case .block: return scene.report.adaptations.contains("reflowColumns")
        case .ishikawa: return scene.report.adaptations.contains("flipDirection")
        default: return true
        }
    }

    /// Whether the element `id` is a shape that must keep apart from its siblings: not a user journey's actor
    /// legend rows, lines of text 20 points apart (Mermaid's) whose boxes are the text's 20.3-point line height.
    static func isShapeWhenFitted(_ model: DiagramModel, _ id: String) -> Bool {
        if case .journey = model, id.hasPrefix("actor:") { return false }
        return true
    }

    /// Whether a phone-fitted scene's nodes hold their labels and text. Not where a node's text is drawn outside
    /// it as Mermaid draws it: a pie's and a radar's labels (legend rows beside the chart), a packet field's bit
    /// numbers (above it), and an XY chart's axis labels (the first and last tick's label hang past the axis).
    static func labelsInsideWhenFitted(_ model: DiagramModel) -> Bool {
        switch model {
        case .pie, .radar, .packet, .xyChart: return false
        default: return true
        }
    }

    /// Whether a family's own invariants (FamilyInvariantsTests.swift) describe a phone-fitted `scene`. They describe
    /// the layout as authored, which most adaptations keep (wrapping, spacing, a flowchart's or a state diagram's
    /// turn, a block grid's reflow); not one that lays the diagram out another way: a timeline's, a mindmap's, an Ishikawa diagram's and
    /// a git graph's turn (periods down the page, an outline, commits down), a journey's stacked task cards, a
    /// kanban board's stacked columns, a packet's rows split to fewer bits, and an architecture grid turned.
    static func familyInvariantsHoldWhenFitted(_ model: DiagramModel, _ scene: Scene) -> Bool {
        let a = scene.report.adaptations
        switch model {
        case .timeline, .mindmap, .gitGraph, .ishikawa: return !a.contains("flipDirection")
        case .journey: return !a.contains("stackTasks")
        case .kanban: return !a.contains("stackColumns")
        case .packet: return !a.contains("splitRows")
        case .architecture: return !a.contains("turnGrid")
        default: return true
        }
    }
}
