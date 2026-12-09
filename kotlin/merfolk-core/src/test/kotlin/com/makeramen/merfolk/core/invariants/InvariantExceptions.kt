package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.ArchitectureModel
import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.BlockType
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.GitGraphModel
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.IshikawaModel
import com.makeramen.merfolk.core.KanbanModel
import com.makeramen.merfolk.core.MindmapModel
import com.makeramen.merfolk.core.PacketModel
import com.makeramen.merfolk.core.PieModel
import com.makeramen.merfolk.core.QuadrantModel
import com.makeramen.merfolk.core.RadarModel
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SequenceKinds
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.TimelineModel
import com.makeramen.merfolk.core.XyChartModel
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
     * where Mermaid's view box cuts it too (and its section's box with it); for a sequence message between
     * participants that are not neighbours, its line ([messageLine]).
     */
    fun onCanvas(model: DiagramModel?, el: SceneElement): Box {
        val b = el.bounds
        if (model is SequenceModel) return messageLine(model, el) ?: b
        if (model !is GanttModel || b.x >= 0.0) return b
        return Box(0.0, b.y, if (b.x + b.width > 0.0) b.x + b.width else 0.0, b.height)
    }

    /**
     * A sequence message between two participants that are not neighbours: its line across, not its label.
     * Mermaid makes room for a message's label only between neighbours (getMaxMessageWidthPerActor widens the
     * gap after a participant for a message to the one declared next to it, or to itself) and bounds the
     * diagram by a message's line (boundMessage), so a label wider than the lifelines it spans can run past
     * the canvas's edge, where Mermaid's view box cuts it too (Mermaid 12.2.0 in Chromium, 2026-12-01). Null
     * for every other element.
     */
    private fun messageLine(model: SequenceModel, el: SceneElement): Box? {
        if (!el.id.startsWith("message:")) return null
        val e = model.events.firstOrNull { it.elementId == el.id } ?: return null
        val from = e.from ?: return null
        val to = model.participant(e.to ?: return null) ?: return null
        if (from == to.id || from == to.prevActor || from == to.nextActor) return null
        val line = el.hitShape as? HitShape.Polyline ?: return null
        var x0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        for (p in line.points) {
            if (p.x < x0) x0 = p.x
            if (p.x > x1) x1 = p.x
        }
        if (x0 > x1) return null
        return Box(x0, el.bounds.y, x1 - x0, el.bounds.height)
    }

    /**
     * Whether a phone-fitted [scene]'s nodes must not overlap (PhoneFitInvariantsTest.kt). Not in families whose
     * nodes are drawn over each other as Mermaid draws them, whatever the width: a pie's slices (their shapes
     * share the centre), a quadrant chart's points (where the data puts them, over each other and the axes), an
     * XY chart's bars (each series over the others), a radar's curves, and a packet's fields (a field's shape
     * holds every piece of it, on several rows). And a block diagram only once it is reflowed: as authored its
     * grid is Mermaid's arithmetic, which can put a block over its neighbour; an Ishikawa diagram only once it
     * is an outline: as authored its fishbone is Mermaid's geometry, which can put a cause's box over the texts
     * of the pair before it.
     */
    fun shapesApartWhenFitted(model: DiagramModel, scene: Scene): Boolean = when (model) {
        is PieModel, is QuadrantModel, is XyChartModel, is RadarModel, is PacketModel -> false
        is BlockModel -> "reflowColumns" in scene.report.adaptations
        is IshikawaModel -> "flipDirection" in scene.report.adaptations
        else -> true
    }

    /**
     * Whether the element [id] is a shape that must keep apart from its siblings: not a user journey's actor
     * legend rows, lines of text 20 points apart (Mermaid's) whose boxes are the text's 20.3-point line height.
     */
    fun isShapeWhenFitted(model: DiagramModel, id: String): Boolean = !(model is JourneyModel && id.startsWith("actor:"))

    /**
     * Whether a phone-fitted scene's nodes hold their labels and text. Not where a node's text is drawn outside
     * it as Mermaid draws it: a pie's and a radar's labels (legend rows beside the chart), a packet field's bit
     * numbers (above it), and an XY chart's axis labels (the first and last tick's label hang past the axis).
     */
    fun labelsInsideWhenFitted(model: DiagramModel): Boolean = model !is PieModel && model !is RadarModel && model !is PacketModel && model !is XyChartModel

    /**
     * Whether a family's own invariants (FamilyInvariantsTest.kt) describe a phone-fitted [scene]. They describe
     * the layout as authored, which most adaptations keep (wrapping, spacing, a flowchart's or a state diagram's
     * turn, a block grid's reflow); not one that lays the diagram out another way: a timeline's, a mindmap's, an Ishikawa diagram's and
     * a git graph's turn (periods down the page, an outline, commits down), a journey's stacked task cards, a
     * kanban board's stacked columns, a packet's rows split to fewer bits, and an architecture grid turned.
     */
    fun familyInvariantsHoldWhenFitted(model: DiagramModel, scene: Scene): Boolean {
        val a = scene.report.adaptations
        return when (model) {
            is TimelineModel, is MindmapModel, is GitGraphModel, is IshikawaModel -> "flipDirection" !in a
            is JourneyModel -> "stackTasks" !in a
            is KanbanModel -> "stackColumns" !in a
            is PacketModel -> "splitRows" !in a
            is ArchitectureModel -> "turnGrid" !in a
            else -> true
        }
    }
}
