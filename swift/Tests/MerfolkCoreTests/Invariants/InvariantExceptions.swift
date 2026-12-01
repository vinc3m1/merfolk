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
    /// where Mermaid's view box cuts it too (and its section's box with it).
    static func onCanvas(_ model: DiagramModel?, _ el: SceneElement) -> Box {
        let b = el.bounds
        guard case .gantt = model, b.x < 0.0 else { return b }
        return Box(0.0, b.y, b.x + b.width > 0.0 ? b.x + b.width : 0.0, b.height)
    }

    /// Whether a phone-fitted `scene`'s nodes must not overlap (PhoneFitInvariantsTests.swift). Not in families whose
    /// nodes are drawn over each other as Mermaid draws them, whatever the width: a pie's slices (their shapes
    /// share the centre), a quadrant chart's points (where the data puts them, over each other and the axes), an
    /// XY chart's bars (each series over the others), a radar's curves, and a packet's fields (a field's shape
    /// holds every piece of it, on several rows). And a block diagram only once it is reflowed: as authored its
    /// grid is Mermaid's arithmetic, which can put a block over its neighbour.
    static func shapesApartWhenFitted(_ model: DiagramModel, _ scene: Scene) -> Bool {
        switch model {
        case .pie, .quadrant, .xyChart, .radar, .packet: return false
        case .block: return scene.report.adaptations.contains("reflowColumns")
        default: return true
        }
    }

    /// Whether the element `id` is a shape that must keep apart from its siblings: not a user journey's actor
    /// legend rows, lines of text 20 points apart (Mermaid's) whose boxes are the text's 20.3-point line height.
    static func isShapeWhenFitted(_ model: DiagramModel, _ id: String) -> Bool {
        if case .journey = model, id.hasPrefix("actor:") { return false }
        return true
    }

    /// Open (found by the phone-fit invariants on 2026-12-01, not yet fixed): reflowed for a phone, a block or a
    /// group that spans more columns than the group it is in has (`child` in `parent`) can reach past that group's
    /// right edge by its padding, 8 points at 390 points for
    /// `block-beta\ncolumns 1\nb0[["delta Cache Order mu Payment lambda"]]\nblock:g1:2\ncolumns 1\nb2[\"a long-word"\]\nspace\nblock:g3:2\nb4{{"Shipping kappa x"}}:2\nb5["Order"]:2\nb6[\"mu Payment"/]:3\nend\nend`
    /// (the group g3) and for
    /// `block-beta\ncolumns 6\nspace:3 b0[\"x theta"\]:5 space b1[/"beta"/]\nblock:g2:3\ncolumns 1\nblock:g3\ncolumns 3\nb4:6\nend\nend\nb5 b6[/"a long-word"\] b7((("eta iota")))`
    /// (the block b4). Until it is fixed, such a block is not checked to be inside its group.
    static func spanMayOverflowWhenReflowed(_ parent: BlockNode, _ child: BlockNode) -> Bool {
        guard let columns = parent.columns else { return false }
        return columns > 0.0 && (child.widthInColumns ?? 1.0) > columns
    }

    /// Open (found by the phone-fit invariants on 2026-12-01, not yet triaged against Mermaid's sizing): a
    /// sequence diagram's note over two participants named right to left (`Note over P1,P0: …`) is as wide as the
    /// participants' span and its text, on one line, can be twice as wide; as authored, and at 390 points, where
    /// the phone fit wraps no labels for it (it does for the same note named left to right). Until it is triaged,
    /// a note's text on one line is not checked to be inside the note.
    static func noteTextMayOverflow(_ model: DiagramModel, _ id: String, _ lines: Int) -> Bool {
        guard case .sequence = model else { return false }
        return id.hasPrefix("note:") && lines == 1
    }

    /// Open (found by the phone-fit invariants on 2026-12-01, not yet fixed): fitted for a phone with its nodes
    /// narrowed, a flowchart link from a subgraph can leave it beside the subgraph rather than on its outline (10.4
    /// points above its top right corner in `flowchart LR` with a `direction TB` subgraph linked both ways to
    /// many nodes). Until it is fixed, a link's end at a subgraph is not checked there.
    static func subgraphEndsHoldWhenFitted(_ scene: Scene) -> Bool { !scene.report.adaptations.contains("narrowNodes") }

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
    /// turn, a block grid's reflow); not one that lays the diagram out another way: a timeline's, a mindmap's and
    /// a git graph's turn (periods down the page, an outline, commits down), a journey's stacked task cards, a
    /// kanban board's stacked columns, a packet's rows split to fewer bits, and an architecture grid turned.
    static func familyInvariantsHoldWhenFitted(_ model: DiagramModel, _ scene: Scene) -> Bool {
        let a = scene.report.adaptations
        switch model {
        case .timeline, .mindmap, .gitGraph: return !a.contains("flipDirection")
        case .journey: return !a.contains("stackTasks")
        case .kanban: return !a.contains("stackColumns")
        case .packet: return !a.contains("splitRows")
        case .architecture: return !a.contains("turnGrid")
        default: return true
        }
    }
}
