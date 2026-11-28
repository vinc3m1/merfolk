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
}
