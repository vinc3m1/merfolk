package com.makeramen.merfolk.core

import kotlin.math.floor

// The kanban board's layout and scene: internal. Port changes line by line to KanbanScene.swift.
// Arithmetic and floor only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's kanban renderer (diagrams/kanban/kanbanRenderer.ts) with its
// kanbanSection cluster and kanbanItem shape (rendering-util/rendering-elements/clusters.js and
// shapes/kanbanItem.ts; MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), with its fixed padding of 10:
// - Columns are `kanban.sectionWidth` (W, 200) wide, side by side 5 apart, their tops level. A
//   column's title is at its top, centred and wrapped at W; the cards start below the tallest title
//   (at least 25). A column is as tall as its cards plus 30 (at least 50), plus what the tallest
//   title has over 25.
// - Cards are W − 15 wide, 5 apart, their text wrapped at W − 25: the label (Markdown) at the top
//   left, 10 in, then on one row the ticket at the left and the assignee ending 10 from the right. A
//   card is its label's height plus 20, plus half the taller of the ticket and the assignee; the label
//   sits half that row above the middle, so the padding above and below is 10 less a quarter of the row.
//   Where the ticket and the assignee do not fit side by side (8 apart), Mermaid draws them over each
//   other; merfolk puts the assignee under the ticket, and the row is as tall as both.
// - A priority `Very High`, `High`, `Low` or `Very Low` (as written) is a line 4 wide, 2 in from the
//   left edge, in red, orange, blue or light blue; `Medium` and other values have none.
// - With `kanban.ticketBaseUrl` a ticket is a link (`#TICKET#` replaced by the ticket), underlined; the
//   card's tap carries it ([SceneElement.click]).
// - The canvas is the board with 10 around it (Mermaid's viewBox padding).
// Colours are the redux themes' as Mermaid's kanban styles apply them: column `n` (from 0) is Mermaid's
// `section-<n + 1>`, filled with `lighten(cScale<n + 2>, 10)` (merfolk's `kanbanSectionFill<n>`
// tokens; the eleventh column and later have no rule in Mermaid, which fills them black: merfolk takes
// the colours round again), its title in `cScaleLabel<n + 2>` (the rule for its SVG text: Mermaid's HTML
// title takes `textColor`, which is unreadable on the pale fill in the dark theme); cards filled with
// `background`, outlined 1 wide in `nodeBorder`, their text in `textColor`. Icons are data only.
//
// Adaptive, for a bounded width the row of columns does not fit at readable size: the columns are
// folded into rows of as many as fit the width class, 10 apart, each column as wide as the row allows
// (up to 2 W), so a phone shows one full-width column after another (Adaptations.STACK_COLUMNS).

internal object KanbanScene {
    private const val PADDING = 10.0
    private const val GAP = 5.0
    private const val ROW_GAP = 10.0
    private const val MIN_TITLE = 25.0
    private const val MIN_COLUMN = 50.0
    private const val CORNER = 5.0
    private const val PRIORITY_WIDTH = 4.0
    private const val MIN_WIDTH = 80.0

    /** The columns' colours cycle through Mermaid's ten `section-1` to `section-10` rules. */
    const val SLOTS = 10

    fun sectionFill(k: Int): String = "kanbanSectionFill" + (k % SLOTS)

    fun sectionLabel(k: Int): String = "cScaleLabel" + (k % SLOTS + 2)

    const val TEXT_COLOR = "textColor"

    private val RED = Rgba(0xff, 0x00, 0x00, 0xff)
    private val ORANGE = Rgba(0xff, 0xa5, 0x00, 0xff)
    private val BLUE = Rgba(0x00, 0x00, 0xff, 0xff)
    private val LIGHT_BLUE = Rgba(0xad, 0xd8, 0xe6, 0xff)

    /** kanbanItem's colorFromPriority: Mermaid's four names, as written; null for none. */
    fun priorityColor(priority: String?): Rgba? = when (priority) {
        "Very High" -> RED
        "High" -> ORANGE
        "Low" -> BLUE
        "Very Low" -> LIGHT_BLUE
        else -> null
    }

    /**
     * The tokens a kanban scene derives from other colours: each column slot's fill, Mermaid's
     * `lighten(cScale<k + 2>, 10)` (neither redux theme sets `darkMode`, so both lighten).
     * [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors): List<PaletteEntry> {
        val out = ArrayList<PaletteEntry>(SLOTS)
        for (k in 0 until SLOTS) {
            val c = resolved.color("cScale" + (k + 2)) ?: Rgba(0xff, 0xff, 0xff, 0xff)
            val lighter = ThemeColor.lighten(ThemeColor.rgba(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble(), c.alpha / 255.0), 10.0)
            out.add(PaletteEntry(sectionFill(k), lighter.toRgba()))
        }
        return out
    }

    /** [theme]'s palette for [dark] with the kanban tokens added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + SLOTS * 2 + 1)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT_COLOR, resolved.color(TEXT_COLOR) ?: Rgba(0, 0, 0, 0xff)))
        for (k in 0 until SLOTS) entries.add(PaletteEntry(sectionLabel(k), resolved.color(sectionLabel(k)) ?: Rgba(0, 0, 0, 0xff)))
        entries.addAll(derived(resolved))
        return Palette(entries)
    }

    /** The column width a model is drawn with: `kanban.sectionWidth` (80 to 2000). */
    private fun ownWidth(model: KanbanModel): Double = model.sectionWidth

    /** Mermaid's row of columns: [n] columns [w] wide, 5 apart, with the padding around. */
    private fun authoredWidth(n: Int, w: Double): Double = n * (w + GAP) - GAP + PADDING * 2.0

    /** How the columns are placed: [perRow] to a row, each [width] wide; [stacked] when folded into rows. */
    private class Plan(val width: Double, val perRow: Int, val stacked: Boolean)

    private fun plan(model: KanbanModel, viewport: Viewport, policy: LayoutPolicy, fontSize: Double): Plan {
        val n = model.columns.size
        val own = ownWidth(model)
        val budget = viewport.budget(fontSize)
        if (policy != LayoutPolicy.ADAPTIVE || budget == Double.POSITIVE_INFINITY || n < 2 || !(authoredWidth(n, own) > budget)) {
            return Plan(own, if (n < 1) 1 else n, false)
        }
        val room = viewport.widthClass.floor - PADDING * 2.0
        val fit = floor((room + GAP) / (own + GAP))
        var perRow = if (fit < 1.0) 0 else if (fit >= 1000000.0) 1000000 else fit.toInt()
        if (perRow < 1) perRow = 1
        if (perRow >= n) return Plan(own, n, false)
        var w = floor((room + GAP) / perRow) - GAP
        if (w > own * 2.0) w = own * 2.0
        if (w < MIN_WIDTH) w = MIN_WIDTH
        return Plan(w, perRow, true)
    }

    private class MeasurerFailed : RuntimeException()

    fun scene(model: KanbanModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var scene: Scene?
        try {
            scene = build(model, measurer, false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /** One card's texts: indices into the requests, -1 for none. */
    private class CardTexts(val label: Int, val ticket: Int, val assigned: Int)

    /** A ticket's link ([KanbanModel.ticketLink]) and the tap that carries it, sanitised. */
    private class TicketLink(val link: String?, val click: FlowClick?)

    private fun build(
        model: KanbanModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        val plan = plan(model, viewport, policy, fontSize)
        val w = plan.width
        val cardWidth = w - PADDING * 1.5
        val textWidth = cardWidth - PADDING
        var count = 0L
        for (c in model.columns) count += 1 + c.cards.size
        if (!control.charge(count + 1)) return null

        // The texts, measured in a batch: per column its title, then per card its label, ticket and assignee.
        val requests = ArrayList<TextRequest>()
        val titleAt = IntArray(model.columns.size)
        val cardTexts = ArrayList<List<CardTexts>>(model.columns.size)
        for (k in model.columns.indices) {
            val column = model.columns[k]
            titleAt[k] = requests.size
            requests.add(TextRequest(column.item.text, fontSize, w, 400, column.item.spans))
            val list = ArrayList<CardTexts>(column.cards.size)
            for (card in column.cards) {
                val label = requests.size
                requests.add(TextRequest(card.text, fontSize, textWidth, 400, card.spans))
                var ticket = -1
                val t = card.ticket
                if (t != null && t.isNotEmpty()) {
                    ticket = requests.size
                    requests.add(TextRequest(t, fontSize, textWidth))
                }
                var assigned = -1
                val a = card.assigned
                if (a != null && a.isNotEmpty()) {
                    assigned = requests.size
                    requests.add(TextRequest(a, fontSize, textWidth))
                }
                list.add(CardTexts(label, ticket, assigned))
            }
            cardTexts.add(list)
        }
        val measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()

        // The tallest title sets where every column's cards start.
        var titleHeight = MIN_TITLE
        for (k in model.columns.indices) {
            val h = measured[titleAt[k]].height
            if (h > titleHeight) titleHeight = h
        }

        // Each column's cards from the top of its column, and its height.
        val cardTop = ArrayList<DoubleArray>(model.columns.size)
        val cardHeight = ArrayList<DoubleArray>(model.columns.size)
        val columnHeight = DoubleArray(model.columns.size)
        for (k in model.columns.indices) {
            val list = cardTexts[k]
            val tops = DoubleArray(list.size)
            val heights = DoubleArray(list.size)
            var y = titleHeight
            for (j in list.indices) {
                val t = list[j]
                val m = row(measured, t, textWidth)
                val h = measured[t.label].height + PADDING * 2.0 + m / 2.0
                tops[j] = y
                heights[j] = h
                y = y + h + GAP
            }
            var height = y - titleHeight + PADDING * 3.0
            if (height < MIN_COLUMN) height = MIN_COLUMN
            columnHeight[k] = height + (titleHeight - MIN_TITLE)
            cardTop.add(tops)
            cardHeight.add(heights)
        }

        // Columns in rows of plan.perRow, the rows 10 apart.
        val left = DoubleArray(model.columns.size)
        val top = DoubleArray(model.columns.size)
        var rowTop = PADDING
        var k0 = 0
        var right = PADDING
        while (k0 < model.columns.size) {
            var k1 = k0 + plan.perRow
            if (k1 > model.columns.size) k1 = model.columns.size
            var tallest = 0.0
            for (k in k0 until k1) {
                left[k] = PADDING + (k - k0) * (w + GAP)
                top[k] = rowTop
                if (columnHeight[k] > tallest) tallest = columnHeight[k]
                if (left[k] + w > right) right = left[k] + w
            }
            rowTop = rowTop + tallest + ROW_GAP
            k0 = k1
        }
        val boardBottom = if (model.columns.isEmpty()) PADDING else rowTop - ROW_GAP

        val columnOps = ArrayList<DrawOp>()
        val cardOps = ArrayList<DrawOp>()
        val elements = ArrayList<SceneElement>()
        var order = 0
        val textColor = ColorRef.Token(TEXT_COLOR)
        val border = Stroke(ColorRef.Token(Tokens.NODE_BORDER), 1.0, emptyList())
        // Each ticket's link and tap, made and sanitised once, by the ticket, and charged one unit a UTF-16
        // unit of the link: every card's link repeats the base URL, which may be as long as the source.
        val ticketLinks = HashMap<String, TicketLink>() // lookup only, never iterated
        for (k in model.columns.indices) {
            if (!control.charge(1)) return null
            val column = model.columns[k]
            val x = left[k]
            val y = top[k]
            val box = Box(x, y, w, columnHeight[k])
            val title = measured[titleAt[k]]
            val titleOp = SceneText.placed(
                requests[titleAt[k]], title, x + w / 2.0 - title.width / 2.0, y, title.width, TextAlign.CENTER,
                ColorRef.Token(sectionLabel(k)),
            )
            // In the neo look `[data-look="neo"].cluster rect` (nodeBorder) outranks `.section-N rect`'s stroke.
            columnOps.add(DrawOp.Group(column.item.elementId, listOf(DrawOp.Rect(x, y, w, columnHeight[k], CORNER, ColorRef.Token(sectionFill(k)), border), titleOp)))
            val n = column.cards.size
            val spoken = "Column: " + spoken(column.item) + ", " + n + (if (n == 1) " card" else " cards")
            elements.add(SceneElement(column.item.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, CORNER), null, spoken, order++, null, column.item.range))
            val cx = x + w / 2.0
            for (j in column.cards.indices) {
                val card = column.cards[j]
                val t = cardTexts[k][j]
                val h = cardHeight[k][j]
                val cy = y + cardTop[k][j] + h / 2.0
                val m = row(measured, t, textWidth)
                val cardLeft = cx - cardWidth / 2.0
                val cardBox = Box(cardLeft, cy - h / 2.0, cardWidth, h)
                val ops = ArrayList<DrawOp>()
                ops.add(DrawOp.Rect(cardBox.x, cardBox.y, cardBox.width, cardBox.height, CORNER, ColorRef.Token(Tokens.BACKGROUND), border))
                val priority = priorityColor(card.priority)
                if (priority != null) {
                    val lx = cardBox.x + 2.0
                    ops.add(
                        DrawOp.Path(
                            listOf(PathCommand.MoveTo(lx, cardBox.y + 2.0), PathCommand.LineTo(lx, cardBox.y + h - 2.0)), null,
                            Stroke(ColorRef.Literal(priority), PRIORITY_WIDTH, emptyList()),
                        ),
                    )
                }
                val label = measured[t.label]
                val textLeft = cardLeft + PADDING
                ops.add(SceneText.placed(requests[t.label], label, textLeft, cy - m / 2.0 - label.height / 2.0, label.width, TextAlign.LEFT, textColor))
                val rowY = cy - m / 2.0 + label.height / 2.0
                val ticket = card.ticket
                var tl: TicketLink? = null
                if (ticket != null) {
                    tl = ticketLinks[ticket]
                    if (tl == null) {
                        val made = model.ticketLink(card)
                        if (made != null && !control.charge(made.length.toLong())) return null
                        // The tap carries the link after Mermaid's URL sanitising, as every family's does: Mermaid
                        // writes the raw link as the anchor's href, and DOMPurify drops a javascript:, data: or
                        // vbscript: one.
                        tl = TicketLink(made, if (made == null) null else LinkUrl.format(made)?.let { FlowClick(it, "_blank", null, emptyList()) })
                        ticketLinks[ticket] = tl
                    }
                }
                val link = tl?.link
                if (t.ticket >= 0) {
                    val tm = measured[t.ticket]
                    val op = SceneText.placed(requests[t.ticket], tm, textLeft, rowY, tm.width, TextAlign.LEFT, textColor)
                    ops.add(op)
                    if (link != null) ops.add(underline(op, textColor))
                }
                if (t.assigned >= 0) {
                    val am = measured[t.assigned]
                    val below = if (stacked(measured, t, textWidth)) measured[t.ticket].height else 0.0
                    ops.add(SceneText.placed(requests[t.assigned], am, cardLeft + cardWidth - PADDING - am.width, rowY + below, am.width, TextAlign.LEFT, textColor))
                }
                cardOps.add(DrawOp.Group(card.elementId, ops))
                val click = tl?.click
                elements.add(
                    SceneElement(
                        card.elementId, ElementKind.NODE, cardBox, HitShape.RoundedRect(cardBox, CORNER), null, spokenCard(card),
                        order++, column.item.elementId, card.range, click,
                    ),
                )
            }
        }

        val ops = ArrayList<DrawOp>(columnOps.size + cardOps.size)
        ops.addAll(columnOps)
        ops.addAll(cardOps)
        val width = right + PADDING
        val height = boardBottom + PADDING
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val budget = viewport.budget(fontSize)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || width <= budget
        val fitScale = if (viewport.widthClass.isBounded && width > viewport.widthClass.floor) viewport.widthClass.floor / width else 1.0
        val report = AdaptationReport(
            if (plan.stacked) listOf(Adaptations.STACK_COLUMNS) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            fontSize * fitScale, 1, 1, AdaptationDecision.NONE,
        )
        return Scene(width, height, light, dark, ops, elements, report, model.title, null, source)
    }

    /** Whether a card's ticket and assignee are too wide to share a row at [textWidth] (8 apart). */
    private fun stacked(measured: List<TextMeasurement>, t: CardTexts, textWidth: Double): Boolean =
        t.ticket >= 0 && t.assigned >= 0 && measured[t.ticket].width + measured[t.assigned].width + 8.0 > textWidth

    /** The height of a card's ticket and assignee row: the taller of the two (0 for neither), or both when stacked. */
    private fun row(measured: List<TextMeasurement>, t: CardTexts, textWidth: Double): Double {
        val a = if (t.ticket >= 0) measured[t.ticket].height else 0.0
        val b = if (t.assigned >= 0) measured[t.assigned].height else 0.0
        if (stacked(measured, t, textWidth)) return a + b
        return if (a > b) a else b
    }

    /** A link's underline: under each line, a tenth of the size below its baseline, a fourteenth of the size thick. */
    private fun underline(op: DrawOp.Text, color: ColorRef): DrawOp {
        val commands = ArrayList<PathCommand>(op.lines.size * 2)
        for (line in op.lines) {
            val y = line.baseline + op.size / 10.0
            commands.add(PathCommand.MoveTo(line.x, y))
            commands.add(PathCommand.LineTo(line.x + line.width, y))
        }
        return DrawOp.Path(commands, null, Stroke(color, op.size / 14.0, emptyList()))
    }

    /** What a node's text is read as: as drawn, on one line. */
    private fun spoken(item: KanbanItem): String = LabelText.oneLine(item.text)

    /** What a card is read as: its text, then its ticket, assignee and priority. */
    private fun spokenCard(card: KanbanItem): String {
        val b = StringBuilder(spoken(card))
        card.ticket?.let { if (it.isNotEmpty()) b.append(", ticket ").append(it) }
        card.assigned?.let { if (it.isNotEmpty()) b.append(", assigned to ").append(it) }
        card.priority?.let { if (it.isNotEmpty()) b.append(", priority ").append(it) }
        return b.toString()
    }

    /**
     * [EstimatedSize.of] for [model]: Mermaid's row of columns, each as tall as its cards at one line
     * each; folded into rows of columns as wide as the width class when adaptive and it does not fit.
     */
    fun estimate(model: KanbanModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val fontSize = Theme.NEO_LITE.metrics.fontSize
        val plan = plan(model, viewport, policy, fontSize)
        val line = fontSize * 1.5
        val card = line + PADDING * 2.0 + GAP
        var width = PADDING
        var height = PADDING
        var k0 = 0
        while (k0 < model.columns.size) {
            var k1 = k0 + plan.perRow
            if (k1 > model.columns.size) k1 = model.columns.size
            var tallest = 0.0
            for (k in k0 until k1) {
                var h = model.columns[k].cards.size * card + PADDING * 3.0
                if (h < MIN_COLUMN) h = MIN_COLUMN
                if (h > tallest) tallest = h
            }
            val rowWidth = PADDING + (k1 - k0) * (plan.width + GAP) - GAP
            if (rowWidth > width) width = rowWidth
            height = height + tallest + ROW_GAP
            k0 = k1
        }
        return EstimatedSize(width + PADDING, height - ROW_GAP + PADDING)
    }
}
