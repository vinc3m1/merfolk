package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.DrawStep
import com.makeramen.merfolk.core.ElementRole
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.Line
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidAdaptationKind
import com.makeramen.merfolk.core.MermaidBounds
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidSourceStyles
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.StopReason
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.Verdict
import com.makeramen.merfolk.core.drawStep
import com.makeramen.merfolk.core.MermaidToken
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
    private companion object {
        /**
         * tools/perf/work-units.tsv's groups that are not conformance fixtures, or not legitimate ones:
         * hostile, the audit's, the regression, scale and chat inputs, and the corpus's fuzz regressions.
         */
        val NOT_FIXTURES = setOf("hostile", "audit", "regression", "scale", "chat", "fuzz-regressions")
    }

    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()

    private fun render(source: String, with: MermaidStyle = style): RenderResult = RenderPipeline.renderComplete(source, measurer, with)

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
        assertTrue(label.left >= edge.bounds.left && label.left + label.width <= edge.bounds.left + edge.bounds.width + 1e-9)
        assertTrue(label.width > 0.0 && label.height > 0.0)
        assertNull(d.elements[0].labelBounds)
        val onScreen = MermaidBounds(10.0, 20.0, 20.0, 40.0)
        val tap = MermaidTapEvent.of(edge, 15.0, 25.0, onScreen)
        assertEquals(label, tap.labelBounds)
        assertEquals(edge.bounds, tap.bounds)
        assertSame(edge, tap.element)
        assertEquals(15.0, tap.x, 0.0)
        assertEquals(25.0, tap.y, 0.0)
        assertEquals(onScreen, tap.viewBounds)
        assertEquals(30.0, tap.viewBounds.right, 0.0)
        assertEquals(60.0, tap.viewBounds.bottom, 0.0)
        val click = MermaidTapEvent.centred(edge, onScreen)
        assertEquals(20.0, click.x, 0.0)
        assertEquals(40.0, click.y, 0.0)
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
        assertEquals("node:A", d.hitTest(a.bounds.left + a.bounds.width / 2, a.bounds.top + a.bounds.height / 2, 0.0)?.id)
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
        val result = render("venn-beta\n")
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, result.diagnostics.first().code)
    }

    @Test
    fun aFailureKeepsTheLastGoodDiagram() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidRendering.next(RenderResult.Ready(good), true, MermaidState.Placeholder())
        val failed = MermaidRendering.next(render("venn-beta\n"), true, ready)
        failed as MermaidState.Failed
        assertSame(good, failed.lastGood)
        assertTrue(failed.message.startsWith("MF1001"))
        // Failing again keeps the same last good diagram.
        val again = MermaidRendering.next(render("venn-beta\n"), true, failed) as MermaidState.Failed
        assertSame(good, again.lastGood)
    }

    @Test
    fun errorsAreHeldBackWhileStreaming() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidState.Ready(good)
        assertSame(ready, MermaidRendering.next(render("venn-beta\n"), false, ready))
    }

    @Test
    fun thePlaceholderCarriesTheCoreEstimate() {
        val source = "flowchart TD\n  A --> B\n  B --> C\n"
        val request = assertNotNullAnd(MermaidStream().update(source, true))
        val pending = MermaidRendering.pending(request, MermaidState.Placeholder()) as MermaidState.Placeholder
        assertEquals(Merfolk().estimatedSize(source), pending.estimate)
        assertEquals(Merfolk().estimatedSize(source, 100.0).height, pending.estimatedHeight(100.0), 0.0)
        // Once something of the same content is drawn, a pending render keeps it on screen; another
        // content's diagram never stays for it.
        val mine = RenderPipeline.render(
            request.core, MermaidRendering.key(request.core, measurer, style), measurer, style.theme(), Control(), request.stream, request.lineage,
        ) as RenderResult.Ready
        val ready = MermaidState.Ready(mine.diagram)
        assertSame(ready, MermaidRendering.pending(request, ready))
        val other = MermaidState.Ready((render(source) as RenderResult.Ready).diagram)
        assertTrue(MermaidRendering.pending(request, other) is MermaidState.Placeholder)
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
        // layout takes (1e6): the diagram is too large to lay out, and a failure is never cached.
        val huge = object : TextMeasurer {
            override val fingerprint: String = "huge"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> =
                batch.map { TextMeasurement(999_999.0, 10.0, listOf(Line(0, it.text.length, 999_999.0, 8.0, 2.0, 8.0)), false) }
        }
        val source = "flowchart TD\n  huge1 --> huge2\n"
        val builds = MermaidDebug.sceneBuilds
        val failed = RenderPipeline.renderComplete(source, huge, style) as RenderResult.Failed
        assertEquals(listOf(DiagnosticCode.TOO_LARGE_TO_LAY_OUT), failed.diagnostics.map { it.code })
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
        val a = MermaidTapEvent.centred(d.elements.first { it.id == "node:A" }, MermaidBounds(0.0, 0.0, 10.0, 10.0))
        assertEquals("https://example.com/", a.link)
        assertEquals("_blank", a.linkTarget)
        assertEquals("Docs", a.tooltip)
        assertNull(a.callback)
        val b = MermaidTapEvent.centred(d.elements.first { it.id == "node:B" }, MermaidBounds(0.0, 0.0, 10.0, 10.0))
        assertEquals("ship", b.callback)
        assertEquals(listOf("B", "2"), b.callbackArguments)
        assertNull(b.link)
        val c = MermaidTapEvent.centred(d.elements.first { it.id == "node:C" }, MermaidBounds(0.0, 0.0, 10.0, 10.0))
        assertNull(c.link)
        assertNull(c.callback)
        // Without accTitle the summary is the label.
        val plain = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        assertEquals(plain.summary.text, plain.contentDescription)
    }

    @Test
    fun sourceThemeVariablesColourTheDiagramUnlessTheHostTakesTheTheme() {
        val source = "%%{init: {\"themeVariables\": {\"lineColor\": \"#ff0000\"}}}%%\nflowchart TD\n  A --> B\n"
        val d = (render(source) as RenderResult.Ready).diagram
        val red = com.makeramen.merfolk.core.Rgba(0xff, 0, 0, 0xff)
        val line = com.makeramen.merfolk.core.Tokens.LINE_COLOR
        assertEquals(red, MermaidStyle().palette(false, d).color(line))
        assertEquals(red, MermaidStyle().palette(true, d).color(line))
        // The source is above the host, as in Mermaid.
        val green = MermaidStyle(colors = mapOf(MermaidToken.LINE_COLOR to MermaidColor(0xff00ff00.toInt())))
        assertEquals(red, green.palette(false, d).color(line))
        // A host that takes the theme keeps its own colours: the scene is built without the source's.
        val ignoring = green.withSourceStyles(MermaidSourceStyles.THEME_FROM_HOST)
        val ignored = (render(source, ignoring) as RenderResult.Ready).diagram
        assertEquals(com.makeramen.merfolk.core.Rgba(0, 0xff, 0, 0xff), ignoring.palette(false, ignored).color(line))
        val plainStyle = MermaidStyle(sourceStyles = MermaidSourceStyles.THEME_FROM_HOST)
        val plain = (render(source, plainStyle) as RenderResult.Ready).diagram
        assertEquals(com.makeramen.merfolk.core.Theme.NEO_LITE.light.color(line), plainStyle.palette(false, plain).color(line))
    }

    @Test
    fun aSequenceDiagramsDerivedFillsFollowTheHostAndATakenTheme() {
        val init = "%%{init: {\"themeVariables\": {\"actorBkg\": \"#ff0000\", \"signalColor\": \"#00ff00\", \"mainBkg\": \"#0000ff\"}}}%%\n"
        val body = "sequenceDiagram\n  A->>B: hi\n  activate B\n  B->>A: ok\n  deactivate B\n"
        val themed = (render(init + body) as RenderResult.Ready).diagram
        val plain = (render(body) as RenderResult.Ready).diagram
        val actor = "actorFill[0]"
        val activation = "activationFill[0]"
        // Honoured, the source colours the derived fills (dark has no palette slots, so actorBkg and mainBkg show).
        assertEquals(com.makeramen.merfolk.core.Rgba(0xff, 0, 0, 0xff), MermaidStyle().palette(true, themed).color(actor))
        assertEquals(com.makeramen.merfolk.core.Rgba(0, 0, 0xff, 0xff), MermaidStyle().palette(true, themed).color(activation))
        // Taken by the host, the derived fills drop it too, as signalColor does.
        val ignoring = MermaidStyle(sourceStyles = MermaidSourceStyles.THEME_FROM_HOST)
        val ignored = (render(init + body, ignoring) as RenderResult.Ready).diagram
        for (dark in listOf(false, true)) {
            val want = if (dark) plain.scene.dark else plain.scene.light
            val got = ignoring.palette(dark, ignored)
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
        assertSame(scenes[0], cache[keys[0]]?.scene)
        cache[keys[2]] = scenes[2]
        assertNull(cache[keys[1]])
        assertSame(scenes[0], cache[keys[0]]?.scene)
        assertSame(scenes[2], cache[keys[2]]?.scene)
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
    fun textWeighsByItsLength() {
        val short = (render("flowchart TD\n  A[short]\n") as RenderResult.Ready).diagram.scene
        val long = (render("flowchart TD\n  A[" + "word ".repeat(400) + "]\n") as RenderResult.Ready).diagram.scene
        // The same ops; the long label's 2,000 characters weigh about 2,000 / 16 more (and its lines).
        assertTrue("${SceneCache.weight(long)} vs ${SceneCache.weight(short)}", SceneCache.weight(long) >= SceneCache.weight(short) + 2000 / SceneCache.TEXT_UNITS_PER_WEIGHT)
    }

    // Content identity: a diagram is kept behind an error only for the stream that drew it.

    @Test
    fun anotherContentsDiagramIsNeverKeptBehindAnError() {
        val a = MermaidStream()
        val aRequest = assertNotNullAnd(a.update("flowchart TD\n  idA1 --> idA2\n", true))
        val good = RenderPipeline.render(
            aRequest.core, MermaidRendering.key(aRequest.core, measurer, style), measurer, style.theme(), Control(), aRequest.stream, aRequest.lineage,
        ) as RenderResult.Ready
        val shown = MermaidState.Ready(good.diagram)
        // The same stream fails: its last good diagram stays.
        val broken = render("venn-beta\n")
        val same = MermaidRendering.next(broken, true, shown, aRequest.lineage) as MermaidState.Failed
        assertSame(good.diagram, same.lastGood)
        // Another stream fails: nothing of A stays, not even behind the error.
        val b = MermaidStream()
        assertTrue(b.lineage != a.lineage)
        val other = MermaidRendering.next(broken, true, shown, b.lineage) as MermaidState.Failed
        assertNull(other.lastGood)
        // Held back while streaming, but never as A's diagram.
        assertTrue(MermaidRendering.next(broken, false, shown, b.lineage) is MermaidState.Placeholder)
        assertSame(shown, MermaidRendering.next(broken, false, shown, a.lineage))
        assertTrue(MermaidRendering.next(RenderResult.Cancelled, true, shown, b.lineage) is MermaidState.Placeholder)
    }

    // The parse cache: a source seen before is not parsed again.

    @Test
    fun aSourceSeenBeforeIsNotParsedAgain() {
        val source = "flowchart TD\n  pc1 --> pc2\n  pc2 --> pc3\n"
        val parses = MermaidDebug.parseCounter.get()
        // Streamed to its end, then the same text complete: the final update reuses the last parse.
        val stream = MermaidStream()
        stream.update(source, false)
        val streamed = MermaidDebug.parseCounter.get() - parses
        assertTrue(streamed >= 1)
        assertNotNull(stream.update(source, true))
        assertEquals(streamed, MermaidDebug.parseCounter.get() - parses)
        // A second view with the same source: no parse at all, and it knows it can take it on the main thread.
        assertTrue(RenderPipeline.hasParse(source))
        assertNotNull(MermaidStream().update(source, true))
        assertEquals(streamed, MermaidDebug.parseCounter.get() - parses)
    }

    // The work budget, the backstop and the clocks (docs/design/2026-12-01-render-limits.md).

    /** A flowchart of [n] links: more checks of its Control than the backstop's one in 64. */
    private fun chain(n: Int, tag: String): String = "flowchart TD\n" + (0 until n).joinToString("") { "  $tag$it --> $tag${it + 1}\n" }

    /** A CPU clock that reads [step] nanoseconds more at each read: every read is past the backstop. */
    private fun jumpingClock(step: Long = 31_000_000_000L): () -> Long {
        val now = java.util.concurrent.atomic.AtomicLong()
        return { now.getAndAdd(step) }
    }

    /** Runs [block] with the backstop's bug reports collected in the list it is given. */
    private fun <T> withBackstopLog(block: (List<String>) -> T): T {
        val lines = java.util.Collections.synchronizedList(ArrayList<String>())
        val old = RenderLog.sink
        RenderLog.sink = { lines.add(it) }
        try {
            return block(lines)
        } finally {
            RenderLog.sink = old
        }
    }

    @Test
    fun theBackstopStopsARenderWithMF3014ReportsItAsABugAndCachesNothing() {
        val source = chain(40, "bs")
        val request = assertNotNullAnd(MermaidStream().update(source, true)).core
        val limits = RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = jumpingClock())
        withBackstopLog { log ->
            val result = runBlocking { MermaidRendering.renderResult(request, measurer, style, limits = limits) }
            result as RenderResult.Failed
            assertEquals(listOf(DiagnosticCode.TOOK_TOO_LONG), result.diagnostics.map { it.code })
            assertEquals("This diagram took too long to draw on this device: it was stopped after 30 seconds of work", result.diagnostics[0].message)
            // Reported as a bug, naming the source by its length and hash, never its text.
            val line = log.single()
            assertTrue(line, line.startsWith("MF3014: ") && line.contains("This is a bug in merfolk"))
            assertTrue(line, line.contains("${source.length} UTF-16 units, FNV-1a ${java.lang.Long.toHexString(SavedZoom.hash(source, source.length))}"))
            assertFalse(line, line.contains("bs1"))
        }
        // Nothing kept: the device's time, not the diagram's. With the real clock the same render draws.
        assertNull(RenderPipeline.quick(request, MermaidRendering.key(request, measurer, style), budget = Control.DEFAULT_WORK_BUDGET))
        assertTrue(runBlocking { MermaidRendering.renderResult(request, measurer, style) } is RenderResult.Ready)
    }

    @Test
    fun theBackstopHoldsWithNoWorkBudgetAndReadsTheClockAtOneCheckIn64() {
        var reads = 0
        val clock = jumpingClock()
        val rc = RenderControl(RenderLimits(Control.UNLIMITED, cpuClock = { reads++; clock() })) { false }
        rc.phase {
            for (i in 1 until RenderLimits.CPU_CHECK_INTERVAL) assertTrue(rc.control.charge(1L))
            // The phase's start was the only read so far.
            assertEquals(1, reads)
            assertFalse(rc.control.charge(1L))
            assertEquals(2, reads)
        }
        assertTrue(rc.backstopped)
        assertEquals(StopReason.CANCELLED, rc.control.stopReason)
        // The host's cancellation is not the backstop.
        val cancelled = RenderControl(RenderLimits(Control.UNLIMITED, cpuClock = jumpingClock())) { true }
        assertFalse(cancelled.control.charge(1L))
        assertFalse(cancelled.backstopped)
    }

    @Test
    fun aRenderOverItsWorkBudgetFailsWithMF3004AndIsRememberedWithTheBudget() {
        val source = chain(30, "wb")
        val request = assertNotNullAnd(MermaidStream().update(source, true)).core
        val small = RenderLimits(50L)
        val result = runBlocking { MermaidRendering.renderResult(request, measurer, style, limits = small) }
        result as RenderResult.Failed
        val over = result.diagnostics.last()
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, over.code)
        assertEquals("This diagram is too complex to draw: it needs more than the work budget of 50 units", over.message)
        // Kept with its budget, keyed as the scene: the same render fails at once, with no layout; another budget is another render.
        val key = MermaidRendering.key(request, measurer, style)
        val known = RenderPipeline.quick(request, key, budget = 50L)
        known as RenderResult.Failed
        assertEquals(result.diagnostics, known.diagnostics)
        assertNull(RenderPipeline.quick(request, key, budget = 51L))
        val builds = MermaidDebug.sceneBuildCounter.get()
        assertTrue(runBlocking { MermaidRendering.renderResult(request, measurer, style, limits = small) } is RenderResult.Failed)
        assertEquals(builds, MermaidDebug.sceneBuildCounter.get())
        // A budget it fits in draws it, and its scene replaces the failure.
        assertTrue(runBlocking { MermaidRendering.renderResult(request, measurer, style, limits = RenderLimits(Control.DEFAULT_WORK_BUDGET)) } is RenderResult.Ready)
        assertTrue(RenderPipeline.quick(request, key, budget = 50L) is RenderResult.Ready)
    }

    @Test
    fun aParseOverItsWorkBudgetIsRememberedWithTheBudget() {
        val source = chain(30, "pb") + "%% ${java.util.UUID.randomUUID()}\n"
        val parses = MermaidDebug.parseCounter.get()
        val step = MermaidStream().update(source, true, RenderControl(RenderLimits(20L)) { false }.control, false)
        step as MermaidStream.Step.Render
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, step.request.core.diagnostics.last().code)
        assertEquals(DrawStep.FAIL, step.request.core.drawStep)
        assertEquals(parses + 1, MermaidDebug.parseCounter.get())
        // For that budget only: a view's first frame takes it with no parse (a list row scrolled back).
        assertFalse(RenderPipeline.hasParse(source))
        assertNotNull(RenderPipeline.cachedParse(source, 20L))
        assertNull(RenderPipeline.cachedParse(source, 21L))
        val again = MermaidStream().update(source, true, RenderControl(RenderLimits(20L)) { false }.control, false)
        assertTrue(again is MermaidStream.Step.Render)
        assertEquals(parses + 1, MermaidDebug.parseCounter.get())
        // A larger budget parses it whole, which then serves every budget.
        assertTrue(MermaidStream().update(source, true, RenderControl(RenderLimits(Control.DEFAULT_WORK_BUDGET)) { false }.control, false) is MermaidStream.Step.Render)
        assertTrue(RenderPipeline.hasParse(source))
        assertNotNull(RenderPipeline.cachedParse(source, 20L)?.model)
    }

    @Test
    fun aParseTheBudgetStoppedIsKeptApartFromTheWholeParses() {
        val cache = ParseCache(4, 100L)
        val stopped = Merfolk().parse("flowchart TD\n  sA --> sB\n", control = Control(1L))
        assertNull(stopped.model)
        cache.set("over", stopped, stoppedAt = 1L)
        // Whole parses, more than the cache holds, of more units than it holds: the stopped one stays.
        val whole = Merfolk().parse("flowchart TD\n  A\n")
        for (i in 0 until 10) cache["row $i".padEnd(30, '.')] = whole
        assertNotNull(cache.get("over", 1L))
        assertNull(cache.get("over", 2L))
        assertFalse(cache.contains("over"))
        // ...and the stopped ones never push the whole ones out.
        for (i in 0 until 10) cache.set("over $i".padEnd(30, '.'), stopped, stoppedAt = 1L)
        assertTrue(cache.contains("row 9".padEnd(30, '.')))
        assertTrue(cache.contains("row 7".padEnd(30, '.')))
        assertFalse(cache.contains("row 6".padEnd(30, '.')))
        // Within their own bounds: four, and 100 units.
        assertNull(cache.get("over", 1L))
        assertNull(cache.get("over 6".padEnd(30, '.'), 1L))
        assertNotNull(cache.get("over 7".padEnd(30, '.'), 1L))
        // A whole parse serves every budget, and replaces the stopped one.
        cache["over 9".padEnd(30, '.')] = whole
        assertTrue(cache.contains("over 9".padEnd(30, '.')))
        assertNotNull(cache.get("over 9".padEnd(30, '.'), 1L)?.model)
        cache.clear()
        assertNull(cache.get("over 8".padEnd(30, '.'), 1L))
    }

    @Test
    fun theDefaultBudgetCoversTheLargestLegitimateRenders() {
        // The render-limits design's headroom (docs/design/2026-12-01-render-limits.md, "Sizing the
        // budget"): the largest render, a view's parse and its larger scene, of the Mermaid-harvested
        // corpus and of the chat set (diagrams of the kind a model writes in a chat reply) uses at most
        // a twentieth of the budget, and of every conformance fixture (less its fuzz regressions) at
        // most a third. tools/perf/work-units.tsv has every input's units; the performance gate keeps
        // it exact in both languages.
        val file = java.io.File(checkNotNull(System.getProperty("merfolk.workUnits")) { "merfolk.workUnits is not set: run the tests through Gradle" })
        val fixtures = java.io.File(checkNotNull(System.getProperty("merfolk.fixtures")) { "merfolk.fixtures is not set: run the tests through Gradle" })
        // The harvested corpus's folders, as the gate names them: `mermaid-flowchart` is `flowchart`.
        val harvested = fixtures.listFiles().orEmpty().map { it.name }.filter { it.startsWith("mermaid-") }.map { it.removePrefix("mermaid-") }.toSet()
        assertTrue("$harvested", harvested.size > 20)
        class Largest(val what: String, val share: Long) {
            var units = 0L
            var key = ""
            var rows = 0

            fun add(key: String, units: Long) {
                rows++
                if (units > this.units) {
                    this.units = units
                    this.key = key
                }
            }

            fun check(atLeast: Int) {
                assertTrue("$rows $what in ${file.path}", rows >= atLeast)
                assertTrue("$what: $key uses $units units, more than 1/$share of ${Control.DEFAULT_WORK_BUDGET}", units * share <= Control.DEFAULT_WORK_BUDGET)
            }
        }
        val corpus = Largest("Mermaid-harvested renders", 20)
        val chat = Largest("chat renders", 20)
        val every = Largest("fixture renders", 3)
        for (line in file.readLines(Charsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("input\t")) continue
            val cols = line.split('\t')
            val group = cols[0].substringBefore('/')
            val render = cols[1].toLong() + maxOf(cols[2].toLong(), cols[3].toLong())
            if (group == "chat") chat.add(cols[0], render)
            if (group in NOT_FIXTURES) continue
            every.add(cols[0], render)
            if (group in harvested) corpus.add(cols[0], render)
        }
        corpus.check(4_500)
        chat.check(30)
        every.check(6_000)
        // The views', the configuration's and validate's budget is one constant; the clocks only report.
        assertEquals(Control.DEFAULT_WORK_BUDGET, MermaidConfiguration.workBudget)
        assertEquals(Control.DEFAULT_WORK_BUDGET, RenderLimits.DEFAULT.workBudget)
        assertEquals(1_000L, RenderLimits.DRAWING_AFTER_MS)
        assertEquals(30L, RenderLimits.BACKSTOP_SECONDS)
        assertEquals(30_000_000_000L, RenderLimits.DEFAULT.backstopNanos)
        assertEquals(64, RenderLimits.CPU_CHECK_INTERVAL)
    }

    /**
     * The render-limits design's test plan item 7: for every conformance fixture, `Merfolk.validate`'s
     * verdict and its `MF3004` are the views': a view's render (its parse and the phone's layout at the
     * 360-point width class, on one Control with the views' budget, with the test measurer) fails or
     * draws exactly when validate says, and runs out of the budget exactly when validate says so.
     */
    @Test
    fun validateSaysWhatTheViewsDoForEveryFixture() {
        val dir = java.io.File(checkNotNull(System.getProperty("merfolk.fixtures")) { "merfolk.fixtures is not set: run the tests through Gradle" })
        val sources = dir.listFiles().orEmpty().flatMap { group -> group.listFiles().orEmpty().map { java.io.File(it, "source.mmd") } }
            .filter { it.isFile }.sortedBy { it.path }
        assertTrue("${sources.size} fixtures in ${dir.path}", sources.size > 6_000)
        val target = MermaidLayoutTarget.of(360.0, MermaidAdaptation.ADAPTIVE)
        val theme = style.theme()
        val disagree = ArrayList<String>()
        var drawn = 0
        for (file in sources) {
            val source = file.readText(Charsets.UTF_8)
            val v = Merfolk().validate(source)
            // The view's render, as a view's loop runs it: the stream's parse and the layout charged to one Control.
            val control = Control(Control.DEFAULT_WORK_BUDGET)
            val session = StreamingSession(RenderPipeline.merfolk) { RenderPipeline.merfolk.parse(it, control = control) }
            val request = (session.update(source, true) as? StreamStep.Render)?.request
            val result = if (request == null) RenderResult.Empty(EstimatedSize.ZERO) else RenderPipeline.render(request, MermaidRendering.key(request, measurer, style, target), measurer, theme, control)
            val viewDraws = result is RenderResult.Ready
            val viewOver = result is RenderResult.Failed && result.diagnostics.any { it.code == DiagnosticCode.WORK_BUDGET_EXCEEDED }
            val validateOver = v.diagnostics.any { it.code == DiagnosticCode.WORK_BUDGET_EXCEEDED }
            if (viewDraws) drawn++
            if (viewDraws != (v.verdict != Verdict.FAILS) || viewOver != validateOver) {
                disagree.add("${file.parentFile.parentFile.name}/${file.parentFile.name}: validate ${v.verdict} (MF3004 $validateOver), the view ${result.javaClass.simpleName} (MF3004 $viewOver)")
            }
        }
        assertTrue("${disagree.size} of ${sources.size} disagree:\n" + disagree.take(20).joinToString("\n"), disagree.isEmpty())
        assertTrue("$drawn of ${sources.size} drawn", drawn > sources.size / 2)
    }

    @Test
    fun anUpdateCancelledBeforeItGetsTheStreamLeavesItAsTheNewerOneLeftIt() {
        // A view's renders run at once on Dispatchers.Default: a cancelled render's update can reach
        // the stream after the update of the render that replaced it. Its older source must change nothing.
        val stream = MermaidStream()
        val old = "flowchart TD\n  co1 --> co2\n%% ${java.util.UUID.randomUUID()}\n"
        val newer = "flowchart TD\n  cn1 --> cn2\n%% ${java.util.UUID.randomUUID()}\n"
        // The older source was seen before: its parse is cached, so no check in a parse can stop it.
        assertNotNull(MermaidStream().update(old, true))
        val fresh = RenderControl(RenderLimits.DEFAULT) { false }
        val shown = runBlocking { MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(newer, true, false), fresh) }
        shown as MermaidStream.Step.Render
        val cancelled = RenderControl(RenderLimits.DEFAULT) { true }
        val late = runBlocking { MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(old, true, false), cancelled) }
        assertSame("the late update was taken: $late", MermaidStream.Step.Stopped, late)
        assertSame(shown.request, stream.current)
        // The session still has the newer source: the same text again is nothing new.
        assertNull(stream.update(newer, true))
        // A late source never seen before (its parse would stop at its first check) leaves it so too.
        val unseen = "flowchart TD\n  cu1 --> cu2\n%% ${java.util.UUID.randomUUID()}\n"
        val lateUnseen = runBlocking { MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(unseen, true, false), cancelled) }
        assertSame(MermaidStream.Step.Stopped, lateUnseen)
        assertSame(shown.request, stream.current)
        assertNull(stream.update(newer, true))
    }

    @Test
    fun aParseStoppedByTheBackstopStartsTheStreamAgain() {
        val source = chain(80, "sp")
        val stream = MermaidStream()
        val stopped = RenderControl(RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = jumpingClock())) { false }
        // A complete source stopped mid-parse: nothing to show, nothing cached.
        assertSame(MermaidStream.Step.Stopped, stream.update(source + "%% stopped\n", true, stopped.control, false))
        assertTrue(stopped.backstopped)
        assertFalse(RenderPipeline.hasParse(source + "%% stopped\n"))
        assertNull(RenderPipeline.cachedParse(source + "%% stopped\n", Control.DEFAULT_WORK_BUDGET))
        // The next update parses it all again and draws.
        assertTrue(stream.update(source + "%% stopped\n", true, Control(), false) is MermaidStream.Step.Render)
        // Streaming, a stopped parse holds what is shown.
        val partial = RenderControl(RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = jumpingClock())) { false }
        assertSame(MermaidStream.Step.Stopped, MermaidStream().update(chain(80, "sq"), false, partial.control, false))
    }

    @Test
    fun theBackstopCountsTheRenderThreadsCpuTimeNotWaits() {
        // A backstop of one second of CPU time: the render goes back to the main thread and waits
        // behind other views' renders longer than that, which uses no CPU time of its own.
        val stream = MermaidStream()
        val rc = RenderControl(RenderLimits(Control.DEFAULT_WORK_BUDGET, backstopNanos = 1_000_000_000L)) { false }
        val update = MermaidRendering.SourceUpdate(chain(80, "dw"), true, false)
        val step = runBlocking { MermaidRendering.updateStream(stream, update, rc) } as MermaidStream.Step.Render
        Thread.sleep(1_500)
        val result = runBlocking { MermaidRendering.renderResult(step.request.core, measurer, style, rc = rc) }
        assertTrue("$result", result is RenderResult.Ready)
        assertFalse(rc.backstopped)
        // The thread's CPU time moves with work on it, not with sleep.
        val before = ThreadCpuTime.now()
        Thread.sleep(200)
        val slept = ThreadCpuTime.now() - before
        var sink = 0L
        val start = ThreadCpuTime.now()
        while (ThreadCpuTime.now() - start < 50_000_000L) sink += System.nanoTime() and 1L
        assertTrue("$slept ns of CPU time in 200 ms of sleep", slept < 100_000_000L)
        assertTrue(sink >= 0L)
    }

    @Test
    fun onlyTheTimeInsideThePhasesCounts() {
        var now = 0L
        val rc = RenderControl(RenderLimits(Control.DEFAULT_WORK_BUDGET, backstopNanos = 100L, cpuClock = { now })) { false }
        rc.phase { now += 60L }
        now += 1_000L // between the phases
        rc.phase {
            now += 30L
            repeat(RenderLimits.CPU_CHECK_INTERVAL) { assertTrue(rc.control.charge(1L)) }
            now += 20L
            repeat(RenderLimits.CPU_CHECK_INTERVAL - 1) { assertTrue(rc.control.charge(1L)) }
            assertFalse(rc.control.charge(1L))
        }
        assertTrue(rc.backstopped)
    }

    @Test
    fun aStreamedReplyKeepsItsPrefixesOutOfTheSharedParseCache() {
        // A list row's complete source, parsed once.
        val row = "flowchart TD\n  rowA --> rowB\n  %% ${java.util.UUID.randomUUID()}\n"
        assertNotNull(MermaidStream().update(row, true))
        assertTrue(RenderPipeline.hasParse(row))
        // A long streamed reply: 80 updates of about 2,000 code units each, far over the cache's 100,000 units.
        val reply = MermaidStream()
        val sb = StringBuilder("flowchart TD\n")
        var text = ""
        for (i in 0 until 80) {
            sb.append("  sr$i[\"").append("a long label for statement number $i ".repeat(2)).append("\"] --> sr${i + 1}\n")
            text = sb.toString()
            reply.update(text, false)
            assertFalse("no streamed prefix in the shared cache", RenderPipeline.hasParse(text))
        }
        // The row's parse is still there: scrolled back, it draws on its first frame.
        assertTrue(RenderPipeline.hasParse(row))
        // The reply's final text is the last streamed one: no second parse, and now shared.
        val parses = MermaidDebug.parseCounter.get()
        assertNotNull(reply.update(text, true))
        assertEquals(parses, MermaidDebug.parseCounter.get())
        assertTrue(RenderPipeline.hasParse(text))
    }

    @Test
    fun aSourceLongerThanTheParseCacheHoldsIsNeitherKeptNorLookedUp() {
        val cache = ParseCache(4, 10L)
        val parsed = Merfolk().parse("flowchart TD\n  A\n")
        cache["0123456789"] = parsed
        assertTrue(cache.contains("0123456789"))
        cache["0123456789A"] = parsed
        assertFalse(cache.contains("0123456789A"))
        assertNull(cache["0123456789A"])
        // A complete source past the core's limit fails with MF3001 and stays out of the shared cache.
        val huge = "flowchart TD\n" + "  A --> B\n".repeat(12_000)
        val request = checkNotNull(MermaidStream().update(huge, true))
        assertEquals(listOf(DiagnosticCode.SOURCE_TOO_LONG), request.core.diagnostics.map { it.code })
        assertFalse(RenderPipeline.hasParse(huge))
        assertNull(RenderPipeline.cachedParse(huge))
    }

    @Test
    fun theMainThreadNeverWaitsForAStreamThatIsParsing() {
        val source = "flowchart TD\n  mt1 --> mt2\n  mt2 --> mt3\n"
        val parsed = Merfolk().parse(source)
        val stream = MermaidStream()
        val inParse = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        // A render's parse that holds the stream (a cancelled one, until its next check).
        val holding = Control(Control.DEFAULT_WORK_BUDGET) {
            inParse.countDown()
            release.await()
            false
        }
        val worker = Thread { stream.update("flowchart TD\n  mt0 --> mt1\n", true, holding, false) }
        worker.start()
        assertTrue(inParse.await(10, java.util.concurrent.TimeUnit.SECONDS))
        // The main thread's peek does not wait: it leaves the source to the render.
        assertNull(stream.take(source, parsed, false))
        assertNull(stream.current)
        release.countDown()
        worker.join(10_000)
        // Free again: it takes the cached parse, with no parse of its own.
        val parses = MermaidDebug.parseCounter.get()
        val step = stream.take(source, parsed, false) as MermaidStream.Step.Render
        assertSame(parsed, step.request.core.parse)
        assertEquals(parses, MermaidDebug.parseCounter.get())
        assertSame(step.request, stream.current)
    }

    @Test
    fun aMeasurerThatRunsOutOfMemoryFailsTheRenderWithMF9001() {
        val request = assertNotNullAnd(MermaidStream().update("flowchart TD\n  oom1 --> oom2\n", true)).core
        val exhausted = object : TextMeasurer {
            override val fingerprint: String = "out-of-memory"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> = throw OutOfMemoryError("test")
        }
        val result = runBlocking { MermaidRendering.renderResult(request, exhausted, style) }
        result as RenderResult.Failed
        assertEquals(listOf(DiagnosticCode.INTERNAL_ERROR), result.diagnostics.map { it.code })
        assertEquals("Internal error in merfolk: out of memory", result.diagnostics[0].message)
    }

    @Test
    fun cachesEmptyOnCriticalMemoryAndInTheBackgroundNotWhenTheUiIsHidden() {
        @Suppress("DEPRECATION")
        run {
            assertFalse(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
            assertFalse(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
            assertTrue(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
            assertFalse(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
            assertTrue(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
            assertTrue(RenderPipeline.clearsCachesAt(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
        }
    }

    @Test
    fun aSkippedCompleteUpdateEndsTheStream() {
        val stream = MermaidStream()
        val first = assertNotNullAnd(stream.update("flowchart LR\n  s1 --> s2\n", false))
        // The complete update in between was skipped (a newer source came first): the next starts a new stream.
        val next = (stream.update("flowchart LR\n  s1 --> s2\n  s2 --> s3\n", false, null, afterComplete = true) as MermaidStream.Step.Render).request
        assertTrue(next.stream != first.stream)
        assertEquals(first.lineage, next.lineage)
    }

    @Test
    fun coloursPackAsArgb() {
        assertEquals(0x0f000000, SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0, 0, 0, 0x0f)))
        assertEquals(0xff28253d.toInt(), SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0x28, 0x25, 0x3d, 0xff)))
        assertEquals(0x0f, SceneRenderer.alpha(0x0f000000))
    }
}
