package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.ElementRole
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.Line
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// The render step and the state rule, on the JVM with the core's deterministic measurer.
class RenderPipelineTest {
    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()

    private fun render(source: String): RenderResult = RenderPipeline.renderComplete(source, measurer, style)

    @Test
    fun aFlowchartIsReadyWithItsElementsInReadingOrder() {
        val result = render("flowchart LR\n  A[One] -->|go| B(Two)\n")
        result as RenderResult.Ready
        val d = result.diagram
        assertTrue(d.width > 0.0 && d.height > 0.0)
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), d.elements.map { it.id })
        assertEquals(listOf(0, 1, 2), d.elements.map { it.order })
        assertEquals(MermaidElementKind.EDGE, d.elements[2].kind)
        assertEquals("Flowchart, 2 nodes, 1 connection", d.summary.text)
        assertFalse(d.isPartial)
        // The edge's label box is inside its bounds; nodes have none.
        val label = assertNotNullAnd(d.elements[2].labelBounds)
        val edge = d.elements[2]
        assertTrue(label.left >= edge.left && label.left + label.width <= edge.left + edge.width + 1e-9)
        assertTrue(label.width > 0.0 && label.height > 0.0)
        assertNull(d.elements[0].labelBounds)
        val tap = MermaidTapEvent.of(edge, 15f, 25f, 10f, 20f, 30f, 60f)
        assertEquals(label, tap.labelBounds)
        assertEquals(MermaidBounds(edge.left, edge.top, edge.width, edge.height), tap.bounds)
        assertSame(edge, tap.element)
        assertEquals(15f, tap.x)
        assertEquals(MermaidBounds(10.0, 20.0, 20.0, 40.0), tap.viewBounds)
        val click = MermaidTapEvent.centred(edge, 10f, 20f, 30f, 60f)
        assertEquals(20f, click.x)
        assertEquals(40f, click.y)
    }

    @Test
    fun aPieChartIsDescribedAsOneWithItsSlices() {
        // Not "Flowchart, 3 nodes": the type, the roles and the summary come from the core.
        val result = render("pie\n  \"Dogs\" : 3\n  \"Cats\" : 2\n  \"Fish\" : 1\n")
        result as RenderResult.Ready
        val d = result.diagram
        assertEquals(DiagramType.PIE, d.type)
        assertEquals(listOf(ElementRole.SLICE), d.elements.map { it.role }.distinct())
        assertEquals(MermaidElementKind.NODE, d.elements[0].kind)
        assertEquals("Pie chart, 3 slices", d.summary.text)
        assertEquals("Pie chart, 3 slices", d.accessibilityLabel)
        assertEquals(listOf(3), d.summary.counts.map { it.count })
    }

    @Test
    fun openValuesKeepNamesThisVersionDoesNotKnow() {
        assertEquals(MermaidAdaptationKind.PINNED_COLUMN, MermaidAdaptationKind.of("pinnedColumn"))
        val later = MermaidAdaptationKind.of("collapseClusters")
        assertEquals("collapseClusters", later.id)
        assertFalse(later in MermaidAdaptationKind.KNOWN)
        assertEquals(MermaidElementKind("label"), MermaidElementKind("label"))
    }

    @Test
    fun anInvisibleLinkWithoutALabelIsNoConnection() {
        val result = render("flowchart LR\n  A ~~~ B\n  A ~~~|x| C\n  A --> D\n")
        result as RenderResult.Ready
        val d = result.diagram
        assertEquals(listOf("edge:A->C#0", "edge:A->D#0"), d.elements.filter { it.kind == MermaidElementKind.EDGE }.map { it.id })
        assertEquals("Flowchart, 4 nodes, 2 connections", d.summary.text)
    }

    @Test
    fun hitTestingFindsTheNodeAtItsCentre() {
        val d = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val a = d.elements.first { it.id == "node:A" }
        assertEquals("node:A", d.hitTest(a.left + a.width / 2, a.top + a.height / 2, 0.0)?.id)
        assertNull(d.hitTest(-100.0, -100.0, 1.0))
    }

    @Test
    fun aSecondRenderOfTheSameInputsIsACacheHitWithNoLayout() {
        val source = "flowchart TD\n  cacheA --> cacheB\n"
        val first = render(source) as RenderResult.Ready
        val builds = MermaidDebug.sceneBuilds
        val second = render(source) as RenderResult.Ready
        assertSame(first.diagram.scene, second.diagram.scene)
        assertEquals(builds, MermaidDebug.sceneBuilds)
    }

    @Test
    fun blankAndHeaderOnlySourcesAreEmpty() {
        assertTrue(render("") is RenderResult.Empty)
        assertTrue(render("   \n") is RenderResult.Empty)
        assertTrue(render("flowchart TD\n") is RenderResult.Empty)
        // While streaming, an unfinished header is a placeholder, not an error.
        val request = assertNotNullAnd(MermaidStream().update("flowch", false)).core
        assertTrue(RenderPipeline.quick(request, MermaidRendering.key(request, measurer, style)) is RenderResult.Empty)
    }

    @Test
    fun everyStatementSkippedFailsWithTheWarnings() {
        val result = render("flowchart TD\n  A[open label\n")
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.UNTERMINATED, result.diagnostics.first().code)
    }

    @Test
    fun anErrorFails() {
        val result = render("info\n")
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, result.diagnostics.first().code)
    }

    @Test
    fun aFailureKeepsTheLastGoodDiagram() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidRendering.next(RenderResult.Ready(good), true, MermaidState.Placeholder())
        val failed = MermaidRendering.next(render("info\n"), true, ready)
        failed as MermaidState.Failed
        assertSame(good, failed.lastGood)
        assertTrue(failed.message.startsWith("MF1001"))
        // Failing again keeps the same last good diagram.
        val again = MermaidRendering.next(render("info\n"), true, failed) as MermaidState.Failed
        assertSame(good, again.lastGood)
    }

    @Test
    fun errorsAreHeldBackWhileStreaming() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidState.Ready(good)
        assertSame(ready, MermaidRendering.next(render("info\n"), false, ready))
    }

    @Test
    fun thePlaceholderCarriesTheCoreEstimate() {
        val source = "flowchart TD\n  A --> B\n  B --> C\n"
        val request = assertNotNullAnd(MermaidStream().update(source, true))
        val pending = MermaidRendering.pending(request, MermaidState.Placeholder()) as MermaidState.Placeholder
        assertEquals(Merfolk().estimatedSize(source), pending.estimate)
        assertEquals(Merfolk().estimatedSize(source, 100.0).height, pending.estimatedHeight(100.0), 0.0)
        // Once something is drawn, a pending render keeps it on screen.
        val ready = MermaidState.Ready((render(source) as RenderResult.Ready).diagram)
        assertSame(ready, MermaidRendering.pending(request, ready))
        // For a width class, the estimate is the one for that width: a chain too wide for 284 dp is
        // guessed running down, as the planner will draw it.
        val chain = "flowchart LR\n  A --> B --> C\n"
        val lr = assertNotNullAnd(MermaidStream().update(chain, true))
        val adapted = MermaidRendering.pending(lr, MermaidState.Placeholder(), MermaidLayoutTarget.of(284.0, MermaidAdaptation.ADAPTIVE)) as MermaidState.Placeholder
        assertEquals(Merfolk().estimatedSize(chain, 284.0), adapted.estimate)
        assertEquals(EstimatedSize(168.0, 212.5), adapted.estimate)
        val authored = MermaidRendering.pending(lr, MermaidState.Placeholder(), MermaidLayoutTarget.of(284.0, MermaidAdaptation.AS_AUTHORED)) as MermaidState.Placeholder
        assertEquals(Merfolk().estimatedSize(chain), authored.estimate)
    }

    @Test
    fun aDifferentFontSizeOrDirectionIsADifferentKey() {
        val request = assertNotNullAnd(MermaidStream().update("flowchart TD\n  x\n", true)).core
        val a = MermaidRendering.key(request, measurer, MermaidStyle())
        val b = MermaidRendering.key(request, measurer, MermaidStyle(fontSize = 18.0))
        val c = MermaidRendering.key(request, measurer, MermaidStyle(colorScheme = MermaidColorScheme.DARK, drawBackground = false))
        assertTrue(a != b)
        assertEquals(a, c)
        val lr = assertNotNullAnd(MermaidStream().update("flowchart LR\n  x\n", true)).core
        assertTrue(MermaidRendering.key(lr, measurer, style) != a)
    }

    @Test
    fun aStreamAsksForRendersOnlyWhenAStatementCompletes() {
        val stream = MermaidStream()
        val source = "flowchart TD\n  A --> B\n  B --> C\n"
        val requests = ArrayList<MermaidRequest>()
        for (end in 0..source.length) stream.update(source.substring(0, end), false)?.let { requests.add(it) }
        stream.update(source, true)?.let { requests.add(it) }
        assertEquals(listOf(0, 13, 23, 33, 33), requests.map { it.source.length })
        assertEquals(listOf(false, false, false, false, true), requests.map { it.isComplete })
        assertEquals((1L..5L).toList(), requests.map { it.sequence })
        assertSame(requests.last(), stream.current)
        val partial = RenderPipeline.render(requests[2].core, MermaidRendering.key(requests[2].core, measurer, style), measurer, style.theme(), Control())
        assertTrue((partial as RenderResult.Ready).diagram.isPartial)
    }

    @Test
    fun aCancelledRenderIsNeverCached() {
        val source = "flowchart TD\n  cancelA --> cancelB\n"
        val control = Control()
        control.cancel()
        val request = assertNotNullAnd(MermaidStream().update(source, true)).core
        val key = MermaidRendering.key(request, measurer, style)
        val cancelled = MermaidDebug.cancelledRenders
        assertSame(RenderResult.Cancelled, RenderPipeline.render(request, key, measurer, style.theme(), control))
        assertEquals(cancelled + 1, MermaidDebug.cancelledRenders)
        assertNull(RenderPipeline.quick(request, key))
        val current = MermaidState.Placeholder()
        assertSame(current, MermaidRendering.next(RenderResult.Cancelled, true, current))
    }

    @Test
    fun aDiagramThatCannotBeLaidOutFailsAndIsNeverCached() {
        // A label 999,999 wide is a valid measurement, but the node around it is wider than the
        // layout takes (1e6): the scene is an internal error, and a failure is never cached.
        val huge = object : TextMeasurer {
            override val fingerprint: String = "huge"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> =
                batch.map { TextMeasurement(999_999.0, 10.0, listOf(Line(0, it.text.length, 999_999.0, 8.0, 2.0, 8.0)), false) }
        }
        val source = "flowchart TD\n  huge1 --> huge2\n"
        val builds = MermaidDebug.sceneBuilds
        val failed = RenderPipeline.renderComplete(source, huge, style) as RenderResult.Failed
        assertEquals(listOf(DiagnosticCode.INTERNAL_ERROR), failed.diagnostics.map { it.code })
        val request = assertNotNullAnd(MermaidStream().update(source, true)).core
        assertNull(RenderPipeline.quick(request, MermaidRendering.key(request, huge, style)))
        assertTrue(RenderPipeline.renderComplete(source, huge, style) is RenderResult.Failed)
        assertEquals(builds + 2, MermaidDebug.sceneBuilds)
    }

    @Test
    fun cancellingTheCoroutineStopsTheCore() {
        val source = "flowchart TD\n  coA --> coB\n"
        val request = assertNotNullAnd(MermaidStream().update(source, true)).core
        var job: Job? = null
        // The measurer cancels the coroutine that called it; the core's next check sees it.
        val cancelling = object : TextMeasurer {
            override val fingerprint: String = "cancelling"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                job?.cancel()
                return TestTextMeasurer().measure(batch)
            }
        }
        val builds = MermaidDebug.sceneBuilds
        val cancelled = MermaidDebug.cancelledRenders
        runBlocking {
            val deferred = async { MermaidRendering.renderResult(request, cancelling, style) }
            job = deferred
            try {
                deferred.await()
                fail("expected cancellation")
            } catch (e: CancellationException) {
                // expected
            }
        }
        assertEquals(builds + 1, MermaidDebug.sceneBuilds)
        assertEquals(cancelled + 1, MermaidDebug.cancelledRenders)
        assertNull(RenderPipeline.quick(request, MermaidRendering.key(request, cancelling, style)))
    }

    private fun <T> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    @Test
    fun clicksAndAccessibilityReachTheDiagram() {
        val source = "flowchart TD\n  accTitle: Pipeline\n  accDescr: Build then ship\n  A[Build] --> B[Ship] --> C\n" +
            "  click A href \"https://Example.com\" \"Docs\" _blank\n  click B call ship(B, 2)\n"
        val d = (render(source) as RenderResult.Ready).diagram
        assertEquals("Pipeline", d.accessibilityTitle)
        assertEquals("Build then ship", d.accessibilityDescription)
        assertEquals("Pipeline", d.accessibilityLabel)
        assertEquals("Pipeline. Build then ship", d.contentDescription)
        val a = MermaidTapEvent.centred(d.elements.first { it.id == "node:A" }, 0f, 0f, 10f, 10f)
        assertEquals("https://example.com/", a.link)
        assertEquals("_blank", a.linkTarget)
        assertEquals("Docs", a.tooltip)
        assertNull(a.callback)
        val b = MermaidTapEvent.centred(d.elements.first { it.id == "node:B" }, 0f, 0f, 10f, 10f)
        assertEquals("ship", b.callback)
        assertEquals(listOf("B", "2"), b.callbackArguments)
        assertNull(b.link)
        val c = MermaidTapEvent.centred(d.elements.first { it.id == "node:C" }, 0f, 0f, 10f, 10f)
        assertNull(c.link)
        assertNull(c.callback)
        // Without accTitle the summary is the label.
        val plain = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        assertEquals(plain.summary.text, plain.contentDescription)
    }

    @Test
    fun sourceThemeVariablesColourTheDiagramUnlessTheHostIgnoresThem() {
        val d = (render("%%{init: {\"themeVariables\": {\"lineColor\": \"#ff0000\"}}}%%\nflowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val red = com.makeramen.merfolk.core.Rgba(0xff, 0, 0, 0xff)
        val line = com.makeramen.merfolk.core.Tokens.LINE_COLOR
        assertEquals(red, MermaidStyle().palette(false, d).color(line))
        assertEquals(red, MermaidStyle().palette(true, d).color(line))
        // The source is above the host, as in Mermaid.
        val green = MermaidStyle(colors = mapOf(MermaidToken.LINE_COLOR to MermaidColor(0xff00ff00.toInt())))
        assertEquals(red, green.palette(false, d).color(line))
        // A host that ignores the source theme keeps its own colours.
        val ignoring = green.withSourceTheme(MermaidSourceTheme.IGNORE)
        assertEquals(com.makeramen.merfolk.core.Rgba(0, 0xff, 0, 0xff), ignoring.palette(false, d).color(line))
        assertEquals(
            com.makeramen.merfolk.core.Theme.NEO_LITE.light.color(line),
            MermaidStyle(sourceTheme = MermaidSourceTheme.IGNORE).palette(false, d).color(line),
        )
    }

    @Test
    fun aSequenceDiagramsDerivedFillsFollowTheHostAndAnIgnoredSourceTheme() {
        val init = "%%{init: {\"themeVariables\": {\"actorBkg\": \"#ff0000\", \"signalColor\": \"#00ff00\", \"mainBkg\": \"#0000ff\"}}}%%\n"
        val body = "sequenceDiagram\n  A->>B: hi\n  activate B\n  B->>A: ok\n  deactivate B\n"
        val themed = (render(init + body) as RenderResult.Ready).diagram
        val plain = (render(body) as RenderResult.Ready).diagram
        val actor = "actorFill[0]"
        val activation = "activationFill[0]"
        // Honoured, the source colours the derived fills (dark has no palette slots, so actorBkg and mainBkg show).
        assertEquals(com.makeramen.merfolk.core.Rgba(0xff, 0, 0, 0xff), MermaidStyle().palette(true, themed).color(actor))
        assertEquals(com.makeramen.merfolk.core.Rgba(0, 0, 0xff, 0xff), MermaidStyle().palette(true, themed).color(activation))
        // Ignored, the derived fills drop it too, as signalColor does.
        val ignoring = MermaidStyle(sourceTheme = MermaidSourceTheme.IGNORE)
        for (dark in listOf(false, true)) {
            val want = if (dark) plain.scene.dark else plain.scene.light
            val got = ignoring.palette(dark, themed)
            for (name in listOf(actor, activation, "rectBkgColor", "signalColor")) {
                assertEquals("$name, dark $dark", want.color(name), got.color(name))
            }
        }
        // A host actorBkg reaches the participants' fill, a host mainBkg the activations'.
        val host = MermaidStyle(colors = mapOf(MermaidToken("actorBkg") to MermaidColor(0xff123456.toInt())))
        assertEquals(com.makeramen.merfolk.core.Rgba(0x12, 0x34, 0x56, 0xff), host.palette(true, plain).color(actor))
        val main = MermaidStyle(colors = mapOf(MermaidToken.MAIN_BKG to MermaidColor(0xff123456.toInt())))
        assertEquals(com.makeramen.merfolk.core.Rgba(0x12, 0x34, 0x56, 0xff), main.palette(true, plain).color(activation))
    }

    @Test
    fun theSceneCacheEvictsByWeightAndKeepsNoSceneHeavierThanItsCap() {
        val scenes = (0 until 4).map { i ->
            val source = "flowchart TD\n" + (0 until 10).joinToString("\n") { k -> "  w${i}x$k --> w${i}y$k" }
            (render(source) as RenderResult.Ready).diagram.scene
        }
        val w = SceneCache.weight(scenes[0])
        assertTrue(w > 40)
        // Room for two by weight, ten by count: the third evicts the least recently used.
        val cache = SceneCache(10, 2L * w + w / 2)
        val keys = scenes.indices.map { RenderKey("k$it", null, "f", 14.0) }
        cache[keys[0]] = scenes[0]
        cache[keys[1]] = scenes[1]
        assertSame(scenes[0], cache[keys[0]])
        cache[keys[2]] = scenes[2]
        assertNull(cache[keys[1]])
        assertSame(scenes[0], cache[keys[0]])
        assertSame(scenes[2], cache[keys[2]])
        assertEquals(2L * w, cache.weight())
        // Replacing a key counts it once.
        cache[keys[2]] = scenes[3]
        assertEquals(2L * w, cache.weight())
        // A scene heavier than the whole cap is not kept, and evicts nothing.
        val small = SceneCache(10, w.toLong() - 1)
        small[keys[0]] = scenes[0]
        assertNull(small[keys[0]])
        assertEquals(0L, small.weight())
        cache.clear()
        assertEquals(0L, cache.weight())
    }

    @Test
    fun coloursPackAsArgb() {
        assertEquals(0x0f000000, SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0, 0, 0, 0x0f)))
        assertEquals(0xff28253d.toInt(), SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0x28, 0x25, 0x3d, 0xff)))
        assertEquals(0x0f, SceneRenderer.alpha(0x0f000000))
    }
}
