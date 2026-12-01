package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.BlockType
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import kotlin.math.abs
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

// The scene geometry a phone fit keeps, for every family: each family's seeded random sources
// (InvariantSources.kt, with the extra grids of InvariantSources.phoneFitFamilies) fitted to content widths of
// 240, 320, 358 and 390 points by the adaptive planner, the scenes the views draw on a phone. The universal and
// family invariants check the scene as authored; on a phone the planner reflows, wraps, stacks and turns it,
// and a reflow can put a block over its neighbour while every authored check passes (the Block reflow, before
// 964a4b39d, overlapped hundreds of pairs in 20,000 random sources). One dynamic test per family and invariant,
// named "<family>: phone fit: <invariant>". The Swift twin is
// swift/Tests/MerfolkCoreTests/Invariants/PhoneFitInvariantsTests.swift, with the same checks in the same
// order. docs/testing.md, "Invariant tests", says what each one guards.
class PhoneFitInvariantsTest {
    private class Invariant(val name: String, val check: (InvariantCase, Scene, Failures) -> Unit)

    private val invariants = listOf(
        Invariant("geometry is finite and on the canvas", ::geometryIsFinite),
        Invariant("parents hold their children", ::parentsHoldChildren),
        Invariant("shapes do not overlap", ::shapesApart),
        Invariant("labels inside their shapes", ::labelsInside),
        Invariant("block rows and groups hold their blocks", ::blockGrid),
        Invariant("its family's own invariants", ::familyInvariants),
    )

    private val familyChecks = FamilyInvariantsTest().checks

    @TestFactory
    fun everyFamily(): List<DynamicContainer> = (InvariantSources.families + InvariantSources.phoneFitFamilies).map { family ->
        // Each source is fitted once per width, every invariant checked on it, and only the failures kept.
        val results by lazy {
            val failures = invariants.map { Failures("${family.name}: phone fit: ${it.name}") }
            for ((i, s) in family.sources().withIndex()) {
                val case = InvariantCase(family, i, s)
                if (case.model == null) continue
                for (width in WIDTHS) {
                    val result = case.scene(Viewport(WidthClass.of(width)), LayoutPolicy.ADAPTIVE)
                    val scene = result.scene
                    for ((k, inv) in invariants.withIndex()) {
                        val f = failures[k]
                        f.context = "at $width points (${scene?.report?.adaptations?.joinToString(", ")}): "
                        if (scene == null) {
                            if (k == 0) f.add(case, "no scene: ${result.diagnostics}")
                            continue
                        }
                        inv.check(case, scene, f)
                    }
                }
            }
            failures
        }
        DynamicContainer.dynamicContainer(
            family.name,
            invariants.mapIndexed { k, inv ->
                DynamicTest.dynamicTest("${family.name}: phone fit: ${inv.name}") { results[k].assertNone() }
            },
        )
    }

    private fun geometryIsFinite(case: InvariantCase, scene: Scene, f: Failures) {
        f.check(case, scene.width.isFinite() && scene.height.isFinite() && scene.width >= 0.0 && scene.height >= 0.0) { "size ${scene.width} x ${scene.height}" }
        var bad: String? = null
        for (op in InvariantChecks.allOps(scene)) InvariantChecks.numbers(op) { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" }
        for (el in scene.elements) {
            InvariantChecks.box(el.bounds, "${el.id} bounds") { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" }
            InvariantChecks.hitShapeNumbers(el.hitShape) { v, what -> if (!v.isFinite() && bad == null) bad = "${el.id} $what is $v" }
            el.labelBounds?.let { InvariantChecks.box(it, "${el.id} label") { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" } }
        }
        f.check(case, bad == null) { "non-finite: $bad" }
        val canvas = Box(0.0, 0.0, scene.width, scene.height)
        for (el in scene.elements) {
            f.check(case, el.bounds.width >= 0.0 && el.bounds.height >= 0.0) { "${el.id} has negative bounds ${el.bounds}" }
            val box = InvariantExceptions.onCanvas(case.model, el)
            f.check(case, InvariantChecks.contains(canvas, box, 0.5)) { "${el.id} bounds $box are off the ${scene.width} x ${scene.height} canvas" }
        }
    }

    private fun parentsHoldChildren(case: InvariantCase, scene: Scene, f: Failures) {
        val byId = scene.elements.associateBy { it.id }
        for (el in scene.elements) {
            val p = el.parent ?: continue
            val parent = byId[p]
            f.check(case, parent != null && parent.kind == ElementKind.CLUSTER) { "${el.id}'s parent $p is not a cluster in the scene" }
            if (parent != null) f.check(case, InvariantChecks.contains(parent.bounds, el.bounds)) { "${el.id} ${el.bounds} is outside its parent $p ${parent.bounds}" }
        }
    }

    /** No two nodes with the same parent overlap: the boxes of their hit shapes, the shapes drawn without the labels some draw beside them. */
    private fun shapesApart(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model ?: return
        if (!InvariantExceptions.shapesApartWhenFitted(model, scene)) return
        val byParent = scene.elements.filter { it.kind == ElementKind.NODE && InvariantExceptions.isShapeWhenFitted(model, it.id) }.groupBy { it.parent }
        for ((_, els) in byParent) {
            for (i in els.indices) {
                for (j in i + 1 until els.size) {
                    val a = InvariantChecks.shapeBounds(els[i].hitShape)
                    val b = InvariantChecks.shapeBounds(els[j].hitShape)
                    f.check(case, !InvariantChecks.overlap(a, b, 1e-6)) { "${els[i].id} $a overlaps ${els[j].id} $b" }
                }
            }
        }
    }

    /**
     * A node's label box, and the text its own draw groups draw (not turned: the lines' extent across, the text
     * box's down), are inside its bounds, within 0.5 (text is placed at the measurer's half points): a label
     * wrapped for a narrower shape than it is drawn in reaches out of it.
     */
    private fun labelsInside(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model ?: return
        if (!InvariantExceptions.labelsInsideWhenFitted(model)) return
        val text = HashMap<String, MutableList<DrawOp.Text>>()
        fun walk(op: DrawOp, owner: String?) {
            when (op) {
                is DrawOp.Group -> for (child in op.ops) walk(child, op.elementId)
                is DrawOp.Text -> if (owner != null && op.rotation == null && op.lines.isNotEmpty()) text.getOrPut(owner) { ArrayList() }.add(op)
                else -> {}
            }
        }
        for (op in scene.ops) walk(op, null)
        for (el in scene.elements) {
            if (el.kind != ElementKind.NODE) continue
            el.labelBounds?.let { l -> f.check(case, InvariantChecks.contains(el.bounds, l, 0.5)) { "${el.id}'s label $l is outside its bounds ${el.bounds}" } }
            for (t in text[el.id] ?: emptyList()) {
                if (InvariantExceptions.noteTextMayOverflow(model, el.id, t.lines.size)) continue
                var x0 = t.lines[0].x
                var x1 = x0 + t.lines[0].width
                for (line in t.lines) {
                    if (line.x < x0) x0 = line.x
                    if (line.x + line.width > x1) x1 = line.x + line.width
                }
                val drawn = Box(x0, t.box.y, x1 - x0, t.box.height)
                f.check(case, InvariantChecks.contains(el.bounds, drawn, 0.5)) { "${el.id}'s text $drawn (\"${t.text}\") is outside its bounds ${el.bounds}" }
            }
        }
    }

    /**
     * Reflowed for a phone, a block diagram's grid holds its blocks: each block is inside the group the model
     * puts it in (the scene's parent is only set where Mermaid's grid keeps it inside); no two blocks of a group
     * overlap; and blocks in different rows do not overlap even in height, so no block reaches into the row
     * below. Two blocks are in one row when each one's centre is within half the other's height (a block
     * arrow sits 2 points off its row's centre). As authored the grid is Mermaid's arithmetic, overlaps and all.
     */
    private fun blockGrid(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as? BlockModel ?: return
        if (BLOCK_REFLOW !in scene.report.adaptations) return
        val byId = scene.elements.associateBy { it.id }
        for (node in model.nodes) {
            if (node.type != BlockType.COMPOSITE) continue
            val outer = byId[node.elementId]?.bounds
            val kids = node.children.mapNotNull { byId[model.nodes[it].elementId] }.distinctBy { it.id }
            if (outer != null) {
                for (c in node.children) {
                    val child = model.nodes[c]
                    val k = byId[child.elementId] ?: continue
                    if (InvariantExceptions.spanMayOverflowWhenReflowed(node, child)) continue
                    f.check(case, InvariantChecks.contains(outer, k.bounds)) { "${k.id} ${k.bounds} is outside its group ${node.elementId} $outer" }
                }
            }
            for (p in kids.indices) {
                for (q in p + 1 until kids.size) {
                    val a = kids[p].bounds
                    val b = kids[q].bounds
                    val dy = abs(a.y + a.height / 2.0 - (b.y + b.height / 2.0))
                    if (dy < minOf(a.height, b.height) / 2.0) {
                        f.check(case, !InvariantChecks.overlap(a, b)) { "${kids[p].id} $a overlaps ${kids[q].id} $b in their row" }
                    } else {
                        f.check(case, a.y + a.height <= b.y + InvariantChecks.EPS || b.y + b.height <= a.y + InvariantChecks.EPS) {
                            "${kids[p].id} $a and ${kids[q].id} $b reach into each other's rows"
                        }
                    }
                }
            }
        }
    }

    /**
     * The family's own invariants (FamilyInvariantsTest.kt) on an adapted scene, where the adaptation keeps the
     * layout they describe (a scene not adapted is the one FamilyInvariantsTest checks). Not on the extra
     * generators' sources, which the family's checks were not written for (a block arrow ends its links off its
     * drawn outline, as in Mermaid); the checks above are theirs.
     */
    private fun familyInvariants(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model ?: return
        if (scene.report.adaptations.isEmpty() || case.family in InvariantSources.phoneFitFamilies) return
        if (!InvariantExceptions.familyInvariantsHoldWhenFitted(model, scene)) return
        familyChecks.getValue(case.family.name)(case, scene, f)
    }

    private companion object {
        /** Content widths: a small phone, a narrow one, the corpus's phone and a large one. */
        val WIDTHS = listOf(240.0, 320.0, 358.0, 390.0)

        const val BLOCK_REFLOW = "reflowColumns"
    }
}
