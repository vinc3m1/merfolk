package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.HitTest
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import com.makeramen.merfolk.core.conformance.FamilyConformance
import com.makeramen.merfolk.core.conformance.Json
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

// The invariants every diagram family keeps, checked on each family's seeded random sources
// (InvariantSources.kt). One dynamic test per family and invariant, named "<family>: <invariant>".
// The Swift twin is swift/Tests/MerfolkCoreTests/Invariants/UniversalInvariantsTests.swift, with the same checks
// in the same order. docs/testing.md, "Invariant tests", says what each one guards.
class UniversalInvariantsTest {
    private class Invariant(val name: String, val check: (InvariantCase, Failures) -> Unit)

    private val invariants = listOf(
        Invariant("parses without errors", ::parsesWithoutErrors),
        Invariant("draws a scene", ::drawsAScene),
        Invariant("ids are unique and are the model's", ::idsAreUniqueAndTheModels),
        Invariant("accessibility labels and order", ::accessibility),
        Invariant("geometry is finite and on the canvas", ::geometryIsFinite),
        Invariant("parents hold their children", ::parentsHoldChildren),
        Invariant("every element is drawn", ::everyElementIsDrawn),
        Invariant("hit testing finds each element", ::hitTesting),
        Invariant("deterministic", ::deterministic),
        Invariant("theme colours change only colours", ::themeChangesOnlyColours),
        Invariant("estimated size is finite", ::estimatedSize),
        Invariant("phone fit keeps every element", ::phoneFitKeepsEveryElement),
        Invariant("streaming only grows", ::streamingOnlyGrows),
    )

    @TestFactory
    fun everyFamily(): List<DynamicContainer> = InvariantSources.families.map { family ->
        val cases = family.sources().mapIndexed { i, s -> InvariantCase(family, i, s) }
        DynamicContainer.dynamicContainer(
            family.name,
            invariants.map { inv ->
                DynamicTest.dynamicTest("${family.name}: ${inv.name}") {
                    val failures = Failures("${family.name}: ${inv.name}")
                    for (case in cases) inv.check(case, failures)
                    failures.assertNone()
                }
            },
        )
    }

    private fun parsesWithoutErrors(case: InvariantCase, f: Failures) {
        val errors = InvariantChecks.errors(case.parse)
        f.check(case, case.model != null && errors.isEmpty()) { "parse: model ${case.model?.let { it::class.simpleName }}, errors $errors" }
        val model = case.model ?: return
        val type = (FamilyConformance.of(model).modelJson(model) as com.makeramen.merfolk.core.conformance.JsonObject).members["type"]
        val expected = if (case.family.name == "flowchart") null else com.makeramen.merfolk.core.conformance.JsonString(case.family.name)
        if (expected != null) f.check(case, type == expected) { "parse: a ${Json.write(type ?: com.makeramen.merfolk.core.conformance.JsonNull)} model" }
    }

    private fun drawsAScene(case: InvariantCase, f: Failures) {
        if (case.model == null) return
        val r = case.authoredResult
        f.check(case, r.scene != null && r.diagnostics.none { it.severity == Severity.ERROR }) { "scene: ${r.scene != null}, diagnostics ${r.diagnostics}" }
    }

    private fun idsAreUniqueAndTheModels(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val model = case.model ?: return
        val ids = scene.elements.map { it.id }
        val seen = HashSet<String>()
        for (id in ids) {
            f.check(case, id.isNotEmpty()) { "an element with an empty id" }
            f.check(case, seen.add(id)) { "duplicate element id '$id'" }
        }
        val expected = InvariantExceptions.drawnModelIds(model, ids.toSet())
        f.check(case, ids == expected) { "scene ids $ids are not the model's $expected" }
    }

    private fun accessibility(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        for (el in scene.elements) f.check(case, el.accessibilityLabel.isNotBlank()) { "${el.id} has a blank accessibility label" }
        val order = scene.elements.map { it.accessibilityOrder }.sorted()
        f.check(case, order == scene.elements.indices.toList()) { "accessibility order is not a permutation: ${orderProblems(scene.elements)}" }
    }

    /** The elements that break the reading order: those that share an order, and those out of range. */
    private fun orderProblems(elements: List<com.makeramen.merfolk.core.SceneElement>): String {
        val byOrder = elements.groupBy { it.accessibilityOrder }
        val shared = byOrder.filter { it.value.size > 1 }.entries.sortedBy { it.key }.map { (k, els) -> "$k: ${els.map { it.id }}" }
        val outside = elements.filter { it.accessibilityOrder !in elements.indices }.map { "${it.id} (${it.accessibilityOrder})" }
        return "shared ${shared.ifEmpty { listOf("none") }.joinToString("; ")}, out of 0..${elements.size - 1} ${outside.ifEmpty { listOf("none") }}"
    }

    private fun geometryIsFinite(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        f.check(case, scene.width.isFinite() && scene.height.isFinite() && scene.width >= 0.0 && scene.height >= 0.0) { "size ${scene.width} x ${scene.height}" }
        var bad: String? = null
        for (op in InvariantChecks.allOps(scene)) InvariantChecks.numbers(op) { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" }
        for (el in scene.elements) {
            InvariantChecks.box(el.bounds, "${el.id} bounds") { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" }
            InvariantChecks.hitShapeNumbers(el.hitShape) { v, what -> if (!v.isFinite() && bad == null) bad = "${el.id} $what is $v" }
            el.labelBounds?.let { InvariantChecks.box(it, "${el.id} label") { v, what -> if (!v.isFinite() && bad == null) bad = "$what is $v" } }
        }
        f.check(case, bad == null) { "non-finite: $bad" }
        val canvas = com.makeramen.merfolk.core.Box(0.0, 0.0, scene.width, scene.height)
        for (el in scene.elements) {
            f.check(case, el.bounds.width >= 0.0 && el.bounds.height >= 0.0) { "${el.id} has negative bounds ${el.bounds}" }
            val box = InvariantExceptions.onCanvas(case.model, el)
            f.check(case, InvariantChecks.contains(canvas, box, 0.5)) { "${el.id} bounds $box are off the ${scene.width} x ${scene.height} canvas" }
        }
    }

    private fun parentsHoldChildren(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val byId = scene.elements.associateBy { it.id }
        for (el in scene.elements) {
            val p = el.parent ?: continue
            val parent = byId[p]
            f.check(case, parent != null && parent.kind == ElementKind.CLUSTER) { "${el.id}'s parent $p is not a cluster in the scene" }
            if (parent != null) f.check(case, InvariantChecks.contains(parent.bounds, el.bounds)) { "${el.id} ${el.bounds} is outside its parent $p ${parent.bounds}" }
        }
    }

    private fun everyElementIsDrawn(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val drawn = HashSet<String>()
        for (op in InvariantChecks.allOps(scene)) if (op is DrawOp.Group) drawn.add(op.elementId)
        val ids = scene.elements.map { it.id }.toSet()
        val model = case.model ?: return
        val undrawn = InvariantExceptions.drawnByAnother(model)
        for (el in scene.elements) f.check(case, el.id in drawn || el.id in undrawn) { "${el.id} has no draw group" }
        for (id in drawn) f.check(case, id in ids) { "a draw group for $id, which is not an element" }
    }

    private fun hitTesting(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val byId = scene.elements.associateBy { it.id }
        for (el in scene.elements) {
            val points = ArrayList<com.makeramen.merfolk.core.Point>()
            InvariantChecks.interiorPoint(el.hitShape)?.let { points.add(it) }
            el.labelBounds?.let { points.add(InvariantChecks.center(it)) }
            f.check(case, points.isNotEmpty() || el.kind == ElementKind.EDGE) { "${el.id} has no point inside its hit shape ${el.hitShape}" }
            for (p in points) {
                val hit = scene.hitTest(p.x, p.y, 0.0)
                if (hit == el.id) continue
                val other = hit?.let { byId[it] }
                if (other == null) {
                    f.add(case, "hit test at (${p.x}, ${p.y}) inside ${el.id} found nothing")
                    continue
                }
                // Another element may win only by hit testing's priority (HitTest.hitTest): a higher
                // tier, or the same tier and at least as near (a cluster: also inside, and smaller).
                val mine = InvariantChecks.tier(el, p.x, p.y)
                val theirs = InvariantChecks.tier(other, p.x, p.y)
                val ok = when {
                    theirs < mine -> true
                    theirs > mine -> false
                    mine == 3 -> HitTest.distance(other.hitShape, p.x, p.y) <= 0.0 &&
                        other.bounds.width * other.bounds.height <= el.bounds.width * el.bounds.height + InvariantChecks.EPS
                    else -> InvariantChecks.tierDistance(other, mine, p.x, p.y) <= InvariantChecks.tierDistance(el, mine, p.x, p.y) + InvariantChecks.EPS
                }
                f.check(case, ok) { "hit test at (${p.x}, ${p.y}) inside ${el.id} found ${other.id}, which does not come first" }
            }
        }
    }

    private fun deterministic(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val again = case.scene(merfolk = Merfolk()).scene
        f.check(case, again != null && InvariantChecks.sceneJson(scene) == InvariantChecks.sceneJson(again)) { "a second run drew a different scene" }
        val reparsed = Merfolk().parse(case.source).model
        val model = case.model ?: return
        f.check(case, reparsed != null && Json.write(FamilyConformance.of(model).modelJson(model)) == Json.write(FamilyConformance.of(reparsed).modelJson(reparsed))) {
            "a second parse made a different model"
        }
        val phone = case.phoneResult.scene ?: return
        val phoneAgain = case.scene(InvariantCase.PHONE, LayoutPolicy.ADAPTIVE).scene
        f.check(case, phoneAgain != null && InvariantChecks.sceneJson(phone) == InvariantChecks.sceneJson(phoneAgain)) { "a second phone fit drew a different scene" }
    }

    private fun themeChangesOnlyColours(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val light = scene.light.entries.map { it.name }
        val dark = scene.dark.entries.map { it.name }
        f.check(case, light == dark) {
            val l = light.toSet()
            val d = dark.toSet()
            if (l == d) "the light and dark palettes list the same tokens in different orders" else "the light and dark palettes have different tokens: only light ${light.filter { it !in d }}, only dark ${dark.filter { it !in l }}"
        }
        // Every token the scene paints with has a colour in both schemes. (Literal colours are the same
        // in both: Mermaid's fixed colours, as for C4 elements, and the source's own styles.)
        val names = light.toSet()
        for (op in InvariantChecks.allOps(scene)) {
            for (c in InvariantChecks.colors(op)) {
                if (c is ColorRef.Token) f.check(case, c.name in names) { "token ${c.name} is in neither palette" }
            }
        }
        // Swapping the theme's palettes changes the palettes and nothing else.
        val t = Theme.NEO_LITE
        val swapped = case.scene(theme = Theme(t.metrics, t.geometry, t.dark, t.light)).scene
        f.check(case, swapped != null && InvariantChecks.geometryJson(swapped) == InvariantChecks.geometryJson(scene)) { "other theme colours changed more than the palettes" }
    }

    private fun estimatedSize(case: InvariantCase, f: Failures) {
        val merfolk = Merfolk()
        val natural = merfolk.estimatedSize(case.source)
        f.check(case, natural.width.isFinite() && natural.height.isFinite() && natural.width >= 0.0 && natural.height >= 0.0) { "estimated size $natural" }
        for (w in listOf(358.0, 120.0)) {
            val fitted = merfolk.estimatedSize(case.source, w)
            f.check(case, fitted.width.isFinite() && fitted.height.isFinite() && fitted.width <= w + InvariantChecks.EPS && fitted.height >= 0.0) { "estimated size at $w: $fitted" }
        }
        val scene = case.authored ?: return
        if (scene.elements.isNotEmpty()) f.check(case, natural.width > 0.0 && natural.height > 0.0) { "estimated size $natural for a scene with ${scene.elements.size} elements" }
    }

    private fun phoneFitKeepsEveryElement(case: InvariantCase, f: Failures) {
        val scene = case.authored ?: return
        val model = case.model ?: return
        val ids = scene.elements.map { it.id }
        val fits = ArrayList<Pair<String, Scene?>>()
        fits.add("phone" to case.phoneResult.scene)
        fits.add("narrow, streaming, turned" to case.scene(Viewport(WidthClass.of(200.0), streaming = true), LayoutPolicy.ADAPTIVE, AdaptationDecision.FLIPPED).scene)
        if (model is SequenceModel) fits.add("transcript" to case.scene(InvariantCase.PHONE, LayoutPolicy.TRANSCRIPT).scene)
        for ((what, fitted) in fits) {
            if (fitted == null) {
                f.add(case, "$what: no scene")
                continue
            }
            val kept = InvariantExceptions.keptWhenFitted(model, what, fitted, ids)
            f.check(case, fitted.elements.map { it.id } == kept) { "$what: ids ${fitted.elements.map { it.id }}, as authored $ids" }
            for (el in fitted.elements) f.check(case, el.accessibilityLabel.isNotBlank()) { "$what: ${el.id} has a blank accessibility label" }
        }
        val phone = case.phoneResult.scene ?: return
        // The report agrees with itself: it fits exactly when its text, scaled to the width class's
        // floor, is still readable; and a diagram that fits as authored is not adapted.
        val r = phone.report
        val readable = r.fitTextSize >= InvariantCase.PHONE.minTextSize - InvariantChecks.EPS
        f.check(case, r.fits == readable) { "phone: the report says fits=${r.fits} with text at ${r.fitTextSize} when fitted (width ${phone.width})" }
        val authoredReport = case.scene(InvariantCase.PHONE, LayoutPolicy.AS_AUTHORED).scene?.report
        if (authoredReport != null && authoredReport.fitTextSize >= InvariantCase.PHONE.minTextSize) {
            f.check(case, r.adaptations.isEmpty()) { "phone: readable as authored (text at ${authoredReport.fitTextSize}) but adapted ${r.adaptations}" }
        }
    }

    private fun streamingOnlyGrows(case: InvariantCase, f: Failures) {
        val final = case.authored ?: return
        val session = StreamingSession()
        // Every other source streams with the fast path off, so each prefix is parsed: as when a token
        // brings a line break into a statement that is still open (`A\n--> B` cut after the `-`),
        // which is where the session must hold its last render rather than draw less.
        session.fastPath = case.index % 2 == 0
        var last: Scene? = null
        var lastIds = emptyList<String>()
        val s = case.source
        for (end in 1..s.length) {
            val step = session.update(s.substring(0, end), false)
            if (step !is StreamStep.Render) continue
            val model = step.request.model ?: continue
            val result = Merfolk().scene(model, com.makeramen.merfolk.core.TestTextMeasurer())
            val scene = result.scene
            if (scene == null) {
                f.add(case, "streaming: no scene at $end of ${s.length}: ${result.diagnostics}")
                return
            }
            val ids = scene.elements.map { it.id }
            val now = ids.toSet()
            val lost = lastIds.filter { it !in now }
            f.check(case, lost.isEmpty()) { "streaming: at $end of ${s.length} the ids $lost went away" }
            val kinds = scene.elements.associate { it.id to it.kind }
            for (el in last?.elements ?: emptyList()) {
                val k = kinds[el.id] ?: continue
                f.check(case, k == el.kind) { "streaming: ${el.id} changed from ${el.kind} to $k" }
            }
            last = scene
            lastIds = ids
        }
        val step = session.update(s, true)
        val request = (step as? StreamStep.Render)?.request
        f.check(case, request != null && request.isComplete) { "streaming: the final update did not render" }
        val model = request?.model ?: return
        val scene = Merfolk().scene(model, com.makeramen.merfolk.core.TestTextMeasurer()).scene
        f.check(case, scene != null && InvariantChecks.sceneJson(scene) == InvariantChecks.sceneJson(final)) { "streaming: the final scene is not the authored one" }
        val finalIds = final.elements.map { it.id }.toSet()
        f.check(case, lastIds.all { it in finalIds }) { "streaming: ids ${lastIds.filter { it !in finalIds }} are gone from the final scene" }
    }

}
