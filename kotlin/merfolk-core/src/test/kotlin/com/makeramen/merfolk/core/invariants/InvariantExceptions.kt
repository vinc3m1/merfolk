package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SequenceKinds
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.conformance.FamilyConformance

// Where a family keeps a universal invariant in its own way, in one place, each with its reason.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Invariants/InvariantExceptions.swift.
internal object InvariantExceptions {
    /**
     * The model's element ids ([FamilyConformance.elementIds]) that the scene draws. All of them, but
     * a sequence diagram's block with nothing in it, which Mermaid does not draw either (its frame has
     * no extent), so it has no element: [drawn] is the scene's ids.
     */
    fun drawnModelIds(model: DiagramModel, drawn: Set<String>): List<String> {
        val ids = FamilyConformance.of(model).elementIds(model)
        if (model !is SequenceModel) return ids
        return ids.filter { !it.startsWith("block:") || it in drawn }
    }

    /**
     * Elements that are drawn by another element's group: a sequence diagram's `else`, `and` and
     * `option` sections are elements (so their conditions are read and tapped), drawn by their block's frame.
     */
    fun drawnByAnother(model: DiagramModel): Set<String> {
        if (model !is SequenceModel) return emptySet()
        val out = HashSet<String>()
        for (e in model.events) if (SequenceKinds.isDivider(e.kind)) e.elementId?.let { out.add(it) }
        return out
    }

    /**
     * The ids a fitted scene ([what]: "phone", "narrow, streaming, turned" or "transcript") keeps of
     * the authored [ids]: all of them, in order, with two exceptions, both open questions for the owner
     * (docs/testing.md, "Invariant tests"):
     * - a user journey stacked as cards for a phone lists each task's people on its card and drops the
     *   actor legend, so its `actor:` elements are gone;
     * - a sequence diagram's transcript shows participants as chips without their `box`, so its `box:`
     *   elements are gone, and it shows an empty block's header row, so that block is an element there.
     */
    fun keptWhenFitted(model: DiagramModel, what: String, fitted: Scene, ids: List<String>): List<String> {
        if (model is JourneyModel && fitted.elements.none { it.id.startsWith("actor:") }) return ids.filter { !it.startsWith("actor:") }
        if (model is SequenceModel && what == "transcript") {
            val drawn = fitted.elements.map { it.id }.toSet()
            return FamilyConformance.of(model).elementIds(model).filter { !it.startsWith("box:") && (it in ids || it in drawn) }
        }
        return ids
    }

    /**
     * The part of [el] that must be on the canvas: its bounds; for a Gantt chart the part right of the
     * canvas's left edge, since a task's label drawn outside left of its bar can run past that edge,
     * where Mermaid's view box cuts it too (and its section's box with it).
     */
    fun onCanvas(model: DiagramModel?, el: SceneElement): Box {
        val b = el.bounds
        if (model !is GanttModel || b.x >= 0.0) return b
        return Box(0.0, b.y, if (b.x + b.width > 0.0) b.x + b.width else 0.0, b.height)
    }
}
