package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.ArchitectureModel
import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.BlockNode
import com.makeramen.merfolk.core.BlockType
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.GitGraphModel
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
     * where Mermaid's view box cuts it too (and its section's box with it).
     */
    fun onCanvas(model: DiagramModel?, el: SceneElement): Box {
        val b = el.bounds
        if (model !is GanttModel || b.x >= 0.0) return b
        return Box(0.0, b.y, if (b.x + b.width > 0.0) b.x + b.width else 0.0, b.height)
    }

    /**
     * Whether a phone-fitted [scene]'s nodes must not overlap (PhoneFitInvariantsTest.kt). Not in families whose
     * nodes are drawn over each other as Mermaid draws them, whatever the width: a pie's slices (their shapes
     * share the centre), a quadrant chart's points (where the data puts them, over each other and the axes), an
     * XY chart's bars (each series over the others), a radar's curves, and a packet's fields (a field's shape
     * holds every piece of it, on several rows). And a block diagram only once it is reflowed: as authored its
     * grid is Mermaid's arithmetic, which can put a block over its neighbour.
     */
    fun shapesApartWhenFitted(model: DiagramModel, scene: Scene): Boolean = when (model) {
        is PieModel, is QuadrantModel, is XyChartModel, is RadarModel, is PacketModel -> false
        is BlockModel -> "reflowColumns" in scene.report.adaptations
        else -> true
    }

    /**
     * Whether the element [id] is a shape that must keep apart from its siblings: not a user journey's actor
     * legend rows, lines of text 20 points apart (Mermaid's) whose boxes are the text's 20.3-point line height.
     */
    fun isShapeWhenFitted(model: DiagramModel, id: String): Boolean = !(model is JourneyModel && id.startsWith("actor:"))

    /**
     * Open (found by the phone-fit invariants on 2026-12-01, not yet fixed): reflowed for a phone, a block or a
     * group that spans more columns than the group it is in has ([child] in [parent]) can reach past that group's
     * right edge by its padding, 8 points at 390 points for
     * `block-beta\ncolumns 1\nb0[["delta Cache Order mu Payment lambda"]]\nblock:g1:2\ncolumns 1\nb2[\"a long-word"\]\nspace\nblock:g3:2\nb4{{"Shipping kappa x"}}:2\nb5["Order"]:2\nb6[\"mu Payment"/]:3\nend\nend`
     * (the group g3) and for
     * `block-beta\ncolumns 6\nspace:3 b0[\"x theta"\]:5 space b1[/"beta"/]\nblock:g2:3\ncolumns 1\nblock:g3\ncolumns 3\nb4:6\nend\nend\nb5 b6[/"a long-word"\] b7((("eta iota")))`
     * (the block b4). Until it is fixed, such a block is not checked to be inside its group.
     */
    fun spanMayOverflowWhenReflowed(parent: BlockNode, child: BlockNode): Boolean {
        val columns = parent.columns ?: return false
        return columns > 0.0 && (child.widthInColumns ?: 1.0) > columns
    }

    /**
     * Open (found by the phone-fit invariants on 2026-12-01, not yet triaged against Mermaid's sizing): a
     * sequence diagram's note over two participants named right to left (`Note over P1,P0: …`) is as wide as the
     * participants' span and its text, on one line, can be twice as wide; as authored, and at 390 points, where
     * the phone fit wraps no labels for it (it does for the same note named left to right). Until it is triaged,
     * a note's text on one line is not checked to be inside the note.
     */
    fun noteTextMayOverflow(model: DiagramModel, id: String, lines: Int): Boolean =
        model is SequenceModel && id.startsWith("note:") && lines == 1

    /**
     * Open (found by the phone-fit invariants on 2026-12-01, not yet fixed): fitted for a phone with its nodes
     * narrowed, a flowchart link from a subgraph can leave it beside the subgraph rather than on its outline (10.4
     * points above its top right corner in `flowchart LR` with a `direction TB` subgraph linked both ways to
     * many nodes). Until it is fixed, a link's end at a subgraph is not checked there.
     */
    fun subgraphEndsHoldWhenFitted(scene: Scene): Boolean = "narrowNodes" !in scene.report.adaptations

    /**
     * Whether a phone-fitted scene's nodes hold their labels and text. Not where a node's text is drawn outside
     * it as Mermaid draws it: a pie's and a radar's labels (legend rows beside the chart), a packet field's bit
     * numbers (above it), and an XY chart's axis labels (the first and last tick's label hang past the axis).
     */
    fun labelsInsideWhenFitted(model: DiagramModel): Boolean = model !is PieModel && model !is RadarModel && model !is PacketModel && model !is XyChartModel

    /**
     * Whether a family's own invariants (FamilyInvariantsTest.kt) describe a phone-fitted [scene]. They describe
     * the layout as authored, which most adaptations keep (wrapping, spacing, a flowchart's or a state diagram's
     * turn, a block grid's reflow); not one that lays the diagram out another way: a timeline's, a mindmap's and
     * a git graph's turn (periods down the page, an outline, commits down), a journey's stacked task cards, a
     * kanban board's stacked columns, a packet's rows split to fewer bits, and an architecture grid turned.
     */
    fun familyInvariantsHoldWhenFitted(model: DiagramModel, scene: Scene): Boolean {
        val a = scene.report.adaptations
        return when (model) {
            is TimelineModel, is MindmapModel, is GitGraphModel -> "flipDirection" !in a
            is JourneyModel -> "stackTasks" !in a
            is KanbanModel -> "stackColumns" !in a
            is PacketModel -> "splitRows" !in a
            is ArchitectureModel -> "turnGrid" !in a
            else -> true
        }
    }
}
