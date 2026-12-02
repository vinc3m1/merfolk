package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Cancellation and work budgets in parse, layout and scene.
class ControlTest {
    private val merfolk = Merfolk()
    private val source = "flowchart TD\n  A[Start] --> B{Ok?}\n  B -->|yes| C([Done])\n  B -->|no| A\n  C --> D((End))\n"

    private fun model(): DiagramModel = merfolk.parse(source).model ?: error("no model")

    /** Units one whole render (parse + scene) uses. */
    private fun renderWork(): Long {
        val parse = Control()
        merfolk.parse(source, control = parse)
        val scene = Control()
        assertNotNull(merfolk.scene(model(), TestTextMeasurer(), control = scene).scene)
        return parse.workUsed + scene.workUsed
    }

    @Test
    fun aCancelledParseHasNoModelAndOneError() {
        val control = Control()
        control.cancel()
        val result = merfolk.parse(source, control = control)
        assertNull(result.model)
        assertEquals(listOf(DiagnosticCode.CANCELLED), result.diagnostics.map { it.code })
        assertEquals(StopReason.CANCELLED, control.stopReason)
    }

    @Test
    fun theHostCheckStopsTheParseAtTheNextStatement() {
        var checks = 0
        val control = Control(isCancelled = { ++checks > 2 })
        val result = merfolk.parse(source, control = control)
        assertNull(result.model)
        assertEquals(DiagnosticCode.CANCELLED, result.diagnostics.single().code)
        assertEquals(3, checks)
    }

    @Test
    fun aBudgetCutIsAnErrorAndNoModel() {
        val result = merfolk.parse(source, control = Control(workBudget = 3))
        assertNull(result.model)
        val d = result.diagnostics.single()
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, d.code)
        assertEquals(Severity.ERROR, d.severity)
        assertEquals("This diagram is too complex to draw: it needs more than the work budget of 3 units", d.message)
    }

    @Test
    fun workUnitsAreDeterministic() {
        val first = renderWork()
        assertTrue(first > 0)
        assertEquals(first, renderWork())
    }

    @Test
    fun theBudgetIsExactlyTheWorkUsed() {
        val parse = Control()
        val parsed = merfolk.parse(source, control = parse)
        assertEquals(parsed.diagnostics, merfolk.parse(source, control = Control(workBudget = parse.workUsed)).diagnostics)
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, merfolk.parse(source, control = Control(workBudget = parse.workUsed - 1)).diagnostics.single().code)

        val scene = Control()
        merfolk.scene(model(), TestTextMeasurer(), control = scene)
        assertNotNull(merfolk.scene(model(), TestTextMeasurer(), control = Control(workBudget = scene.workUsed)).scene)
        // Every budget below the full cost stops somewhere in plan, layout or scene, never with a scene.
        for (budget in 0 until scene.workUsed) {
            val control = Control(workBudget = budget)
            val result = merfolk.scene(model(), TestTextMeasurer(), control = control)
            assertNull(result.scene, "budget $budget")
            assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), result.diagnostics.map { it.code }, "budget $budget")
            assertEquals(StopReason.WORK_BUDGET, control.stopReason)
        }
    }

    @Test
    fun cancellingDuringMeasurementStopsBeforeLayout() {
        val control = Control()
        val measurer = object : TextMeasurer {
            override val fingerprint: String = "cancel-on-measure"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                control.cancel()
                return TestTextMeasurer().measure(batch)
            }
        }
        val result = merfolk.scene(model(), measurer, control = control)
        assertNull(result.scene)
        assertEquals(DiagnosticCode.CANCELLED, result.diagnostics.single().code)
    }

    @Test
    fun aLargeLayoutIsCutInsideTheCrossingCount() {
        // Ten nodes all wired to ten more: each crossing count costs 100 units for the one rank pair.
        val text = StringBuilder("flowchart TD\n")
        for (a in 0 until 10) for (b in 0 until 10) text.append("  a$a --> b$b\n")
        val m = merfolk.parse(text.toString()).model ?: error("no model")
        val full = Control()
        assertNotNull(merfolk.scene(m, TestTextMeasurer(), control = full).scene)
        val cut = Control(workBudget = full.workUsed / 2)
        assertNull(merfolk.scene(m, TestTextMeasurer(), control = cut).scene)
        assertTrue(cut.workUsed > cut.workBudget)
    }

    @Test
    fun measuredTextIsChargedByItsLength() {
        // One unit per 8 UTF-16 units of each request's text, as cut to the 2,000-unit label limit.
        fun units(label: String): Long {
            val m = merfolk.parse("flowchart TD\n  A[\"$label\"]\n").model ?: error("no model")
            val control = Control()
            assertNotNull(merfolk.scene(m, TestTextMeasurer(), control = control).scene)
            return control.workUsed
        }
        val one = units("a")
        assertEquals(one, units("abcdefg"))
        assertEquals(one + 1, units("abcdefgh"))
        assertEquals(one + 100, units("x".repeat(800)))
        assertEquals(one + 250, units("x".repeat(3_000)))
        assertEquals(3L, ChargedMeasurer.textUnits(listOf(TextRequest("x".repeat(8), 16.0), TextRequest("x".repeat(17), 16.0))))
        // A budget the request fits but its text does not stops the render.
        val m = merfolk.parse("flowchart TD\n  A[\"${"x".repeat(800)}\"]\n").model ?: error("no model")
        val cut = Control(workBudget = one + 99)
        val result = merfolk.scene(m, TestTextMeasurer(), control = cut)
        assertNull(result.scene)
        assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), result.diagnostics.map { it.code })
    }

    @Test
    fun aLongBatchIsMeasuredInCheckedPieces() {
        // 200 requests of 100 units: pieces of at most 64 requests and 4,096 units of text (40 here),
        // each charged and checked before the host measures it, with the answers in order.
        val batch = List(200) { TextRequest("x".repeat(100), 16.0) }
        val pieces = ArrayList<Int>()
        val host = object : TextMeasurer {
            override val fingerprint: String = "pieces"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                pieces.add(batch.size)
                return TestTextMeasurer().measure(batch)
            }
        }
        var checks = 0
        val control = Control { checks++; false }
        assertEquals(TestTextMeasurer().measure(batch), ChargedMeasurer(host, control).measure(batch))
        assertEquals(listOf(40, 40, 40, 40, 40), pieces)
        assertEquals(5, checks)
        assertEquals(ChargedMeasurer.textUnits(batch), control.workUsed)
        // Stopped part way, the rest is measured as empty text, in one piece.
        pieces.clear()
        val cut = Control(workBudget = 1_000)
        val measured = ChargedMeasurer(host, cut).measure(batch)
        assertEquals(StopReason.WORK_BUDGET, cut.stopReason)
        assertEquals(listOf(40, 40, 120), pieces)
        assertEquals(batch.size, measured.size)
        assertEquals(TestTextMeasurer().measure(TextRequest("", 16.0)), measured[199])
    }

    @Test
    fun parsingIsChargedByTheTextItReads() {
        // One unit per 8 UTF-16 units of the text, a line at a time as a statement step reaches it, in
        // every family, on top of its tokens and statements: a title 8,000 units longer costs 1,000 more.
        fun units(source: String): Long {
            val control = Control()
            assertNotNull(merfolk.parse(source, control = control).model)
            return control.workUsed
        }
        val short = units("pie title T\n\"a\" : 1\n")
        assertEquals(short + 1_000, units("pie title T" + "x".repeat(8_000) + "\n\"a\" : 1\n"))
        assertEquals(units("flowchart TD\n  A -->|y| B\n") + 1_000, units("flowchart TD\n  A -->|y" + "x".repeat(8_000) + "| B\n"))
        // A line is charged once, through its line break, when a step first reaches it; the units add
        // up to the text's length over 8 however the steps fall.
        val text = TextCharge("ab\ncdefgh\nijklmnopqrstuvw")
        assertEquals(listOf(0L, 0L, 1L, 0L, 2L), listOf(text.through(1), text.through(2), text.through(5), text.through(9), text.through(100)))
    }

    @Test
    fun aConfigListIsChargedByItsItems() {
        // A `themeVariables` list of thousands of items is one directive: its text is charged by length,
        // and each item read, each theme variable kept and each of its three derivations a unit (a check
        // every 64 items), so twice the items cost at least five units an item more.
        fun source(n: Int) = "%%{init: {\"themeVariables\": {\"pie1\": [" + List(n) { "\"x\"" }.joinToString(",") + "]}}}%%\npie\n\"a\" : 1\n"
        fun units(s: String): Long {
            val control = Control()
            assertNotNull(merfolk.parse(s, control = control).model)
            return control.workUsed
        }
        val fewer = units(source(1_280))
        val more = units(source(2_560))
        assertTrue(more - fewer >= 5L * 1_280, "${more - fewer}")
        // A budget the list's reading passes stops the parse there, with no model.
        val result = merfolk.parse(source(2_560), control = Control(workBudget = 1_000))
        assertNull(result.model)
        assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), result.diagnostics.map { it.code })
    }

    @Test
    fun aStatementPastTheBudgetStopsBeforeItsItems() {
        // An ER `class` of 300 ids by 300 names stores 90,000 names (ids × names, as Mermaid does), charged
        // before any is stored: a budget below that stops the parse at the statement, before its work.
        val source = "erDiagram\na\nclass " + List(300) { "a" }.joinToString(",") + " " + List(300) { "x" }.joinToString(",") + "\n"
        val full = Control()
        assertNotNull(merfolk.parse(source, control = full).model)
        val cut = Control(workBudget = 50_000)
        val result = merfolk.parse(source, control = cut)
        assertNull(result.model)
        assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), result.diagnostics.map { it.code })
        assertTrue(cut.workUsed >= 90_000 && cut.workUsed < full.workUsed, "${cut.workUsed} of ${full.workUsed}")
    }

    @Test
    fun onceStoppedAlwaysStopped() {
        val control = Control(workBudget = 1)
        assertTrue(control.charge(1))
        assertTrue(!control.charge(1))
        assertTrue(!control.charge(0))
        assertEquals(StopReason.WORK_BUDGET, control.stopReason)
    }

    @Test
    fun theWorkCounterSaturates() {
        val control = Control()
        assertTrue(control.charge(Long.MAX_VALUE - 1))
        assertTrue(control.charge(Long.MAX_VALUE))
        assertEquals(Control.UNLIMITED, control.workUsed)
    }

    @Test
    fun aNegativeBudgetIsRejected() {
        val e = assertFailsWith<IllegalArgumentException> { Control(workBudget = -1) }
        assertEquals("workBudget must not be negative, was -1", e.message)
    }
}
