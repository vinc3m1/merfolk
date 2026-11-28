package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Adaptations
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.LayoutFlowchart
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The planner's tier 1 on the Mermaid oracle corpus (`conformance/fixtures/mermaid-flowchart/`), at a
 * phone's 358-point content width (layout strategy doc, section 8, "Checks on adaptive output"):
 * how many flowcharts are readable (body text at least 11 points when the whole diagram fits the
 * width) as authored and adapted, and the invariants every adapted plan must keep.
 *
 * Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/PhoneFitReportTests.swift.
 */
class PhoneFitReportTest {
    @Test
    fun oracleCorpusAt358() {
        val conformanceDir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val names = Fixtures.discover(conformanceDir).filter { it.startsWith("mermaid-flowchart/") }
        assertTrue(names.isNotEmpty(), "no mermaid-flowchart fixtures")
        val report = PhoneFit.run(conformanceDir, names)
        println(report.summary(Fixtures.LANGUAGE))
        if (report.failures.isNotEmpty()) fail("${report.failures.size} phone-fit invariant(s) failed:\n" + report.failures.joinToString("\n"))
    }
}

/** Counts and checks for [PhoneFitReportTest]. */
internal object PhoneFit {
    const val WIDTH = 358.0
    const val MIN_TEXT = 11.0

    class Counts {
        var flowcharts = 0
        var authored = 0
        var adapted = 0
        var compact = 0
        var wrapped = 0
        var narrowed = 0
        var flipped = 0
    }

    class Report(val all: Counts, val agreeing: Counts, val failures: List<String>) {
        fun summary(language: String): String =
            "phone fit at 358 pt ($language): ${all.flowcharts} flowcharts, readable as authored ${all.authored}, adapted ${all.adapted} " +
                "(compact spacing ${all.compact}, wrapped labels ${all.wrapped}, narrowed nodes ${all.narrowed}, flipped ${all.flipped}); " +
                "of the ${agreeing.flowcharts} agreeing with Mermaid: as authored ${agreeing.authored}, adapted ${agreeing.adapted}"
    }

    fun run(conformanceDir: File, names: List<String>): Report {
        val all = Counts()
        val agreeing = Counts()
        val failures = ArrayList<String>()
        val viewport = Viewport(WidthClass.of(WIDTH), MIN_TEXT)
        val readable = WIDTH * 14.0 / MIN_TEXT
        for (name in names) {
            val fixture = Fixtures.load(conformanceDir, name)
            if (fixture.mermaid != "accept") continue
            val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
            val merfolk = Merfolk(fixture.limits)
            val model = merfolk.parse(source, ParseMode.LENIENT).model as? FlowchartModel ?: continue
            if (model.nodes.isEmpty()) continue
            val agrees = MermaidOracle.evaluate(fixture).category == MermaidOracle.AGREE
            val authored = merfolk.scene(model, TestTextMeasurer()).scene ?: continue
            val adapted = merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE).scene
            if (adapted == null) {
                failures.add("$name: no adapted scene")
                continue
            }
            check(name, model, authored, adapted, viewport, merfolk, failures)
            for (counts in if (agrees) listOf(all, agreeing) else listOf(all)) {
                counts.flowcharts++
                if (authored.width <= readable) counts.authored++
                if (adapted.width <= readable) counts.adapted++
                if (Adaptations.COMPACT_SPACING in adapted.report.adaptations) counts.compact++
                if (Adaptations.WRAP_LABELS in adapted.report.adaptations) counts.wrapped++
                if (Adaptations.NARROW_NODES in adapted.report.adaptations) counts.narrowed++
                if (Adaptations.FLIP_DIRECTION in adapted.report.adaptations) counts.flipped++
            }
        }
        return Report(all, agreeing, failures)
    }

    private fun check(name: String, model: FlowchartModel, authored: Scene, adapted: Scene, viewport: Viewport, merfolk: Merfolk, failures: MutableList<String>) {
        val r = adapted.report
        // Every element accounted for, in the same order.
        if (authored.elements.map { it.id } != adapted.elements.map { it.id }) failures.add("$name: the adapted scene's elements differ")
        // At most two measure rounds, and six layouts plus the re-check.
        if (r.measureRounds > 2 || r.layouts > 7) failures.add("$name: ${r.measureRounds} measure rounds, ${r.layouts} layouts")
        if ((Adaptations.WRAP_LABELS in r.adaptations) != (r.wrappedLabels > 0)) failures.add("$name: adaptations ${r.adaptations} with ${r.wrappedLabels} labels wrapped")
        val narrowed = Adaptations.NARROW_NODES in r.adaptations
        val wrapWidth = r.wrapWidth
        if (narrowed && !(wrapWidth != null && wrapWidth < 120.0)) failures.add("$name: narrowNodes with wrap width $wrapWidth")
        if ((wrapWidth != null) != (narrowed || r.wrappedLabels > 0)) failures.add("$name: wrap width $wrapWidth with adaptations ${r.adaptations}")
        checkOwnDirections(name, model, viewport, failures)
        val budget = viewport.budget(14.0)
        if (r.fits != (adapted.width <= budget)) failures.add("$name: report says fits=${r.fits} at width ${adapted.width}")
        if (authored.width <= budget && r.adaptations.isNotEmpty()) failures.add("$name: fits as authored but adapted ${r.adaptations}")
        // Never wider than as authored by more than the re-measure can move it.
        if (adapted.width > authored.width + 1.0) failures.add("$name: adapted ${adapted.width} wider than authored ${authored.width}")
        val flips = Adaptations.FLIP_DIRECTION in r.adaptations
        if (flips && !(model.direction == FlowDirection.LR || model.direction == FlowDirection.RL)) failures.add("$name: flipped a ${model.direction} diagram")
        if (flips && !r.fits) failures.add("$name: flipped but does not fit")
        if (r.decision.flipped != flips) failures.add("$name: decision ${r.decision} but adaptations ${r.adaptations}")
        // Deterministic.
        val again = merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE).scene
        if (again == null || again.width != adapted.width || again.height != adapted.height) failures.add("$name: not deterministic")
        // No flip-flop between w and w × 1.15 with the prior decision passed: after going there and
        // back once, the decision stays put.
        val wider = Viewport(WidthClass.of(viewport.widthClass.floor * 1.15), viewport.minTextSize)
        var decision = r.decision
        val seen = ArrayList<AdaptationDecision>()
        for (step in 0 until 4) {
            val v = if (step % 2 == 0) wider else viewport
            val s = merfolk.scene(model, TestTextMeasurer(), viewport = v, policy = LayoutPolicy.ADAPTIVE, prior = decision).scene ?: break
            decision = s.report.decision
            seen.add(decision)
        }
        if (seen.size == 4 && (seen[1] != seen[2] || seen[2] != seen[3])) failures.add("$name: flip-flops between ${viewport.widthClass} and ${wider.widthClass}: $seen")
        // While streaming, a flip holds (on a diagram that may turn: none of its clusters' own
        // directions is drawn as the top level).
        if ((model.direction == FlowDirection.LR || model.direction == FlowDirection.RL) && !LayoutFlowchart.ownDirectionFollowsTop(model)) {
            val streaming = Viewport(WidthClass.of(2048.0), viewport.minTextSize, streaming = true)
            val held = merfolk.scene(model, TestTextMeasurer(), viewport = streaming, policy = LayoutPolicy.ADAPTIVE, prior = AdaptationDecision.FLIPPED).scene
            if (held == null || !held.report.decision.flipped) failures.add("$name: a flip did not hold while streaming")
        }
    }

    /** Every cluster with its own `direction` is drawn in the same direction adapted as authored. */
    private fun checkOwnDirections(name: String, model: FlowchartModel, viewport: Viewport, failures: MutableList<String>) {
        if (model.clusters.none { it.direction != null }) return
        val planner = Planner(Theme.NEO_LITE)
        val authored = planner.run(model, TestTextMeasurer()).planned ?: return
        val adapted = planner.run(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE).planned ?: return
        for (j in model.clusters.indices) {
            if (model.clusters[j].direction == null) continue
            val a = authored.layout.clusters[j].direction
            val b = adapted.layout.clusters[j].direction
            if (a != b) failures.add("$name: cluster ${model.clusters[j].id} drawn $a as authored but $b adapted")
        }
    }
}
