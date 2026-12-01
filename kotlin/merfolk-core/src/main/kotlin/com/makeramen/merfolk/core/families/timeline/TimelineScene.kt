package com.makeramen.merfolk.core

// The timeline's layout and scene: internal. Port changes line by line to TimelineScene.swift.
// Arithmetic, floor, ceil, min and max only (tools/check-float-ops.sh).
//
// The layout is obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/timeline/render.ts (MIT License,
// Copyright (c) 2026 kepano; the full notice is in THIRD_PARTY_NOTICES.md). Across (`timeline`,
// `timeline LR`): section headers over their columns, a column per time period with its box above
// the axis and its events stacked below, a dot where it meets the axis, the axis ending in an arrow.
// Down (`timeline TD`, and the adaptive policy's turn for a narrow view, Pele's `turnToFit`): the
// periods in a column on the left, the axis to their right, each period's events in a column right
// of it on a spine, section headers across the whole width; in a view of bounded width the two
// columns share the width the view has at its smallest text, each narrowed to its widest label (at
// least 72), so the timeline fits a phone. Differences from Pele: a label too wide for its column
// widens the column instead of being cut between characters; texts are drawn at Mermaid's redux
// weight (600).
//
// Differences from Mermaid's own renderer, besides the geometry: Mermaid groups periods by section
// name (two sections of one name both draw every period of that name) and draws no period declared
// before the first section when there are sections; here each period is under the section it was
// declared in, and periods before the first section lead, in neutral colours, as in Pele.
//
// The colours are Mermaid's redux-color timeline (diagrams/timeline/styles.js): a section's header,
// periods and events take palette slot `k` (the section's index, or without sections each period's
// own index unless `timeline.disableMulticolor`, mod 12): filled with `borderColorArray[k]` in light
// (`mainBkg` in dark) and outlined with it; events drawn as Mermaid's `brightness(120%)` filter draws
// them, each channel times 1.2; text in `nodeBorder`, weight 600; the axis and the connectors in
// `nodeBorder`, 2 wide, the connectors dashed as Mermaid's; each box casting the shared 4,4
// `shadowColor` shadow, as the neo look's drop shadow (neo-lite is redux-color in the neo look).

internal object TimelineScene {
    // Pele's measures.
    private const val PAD_X = 12.0
    private const val PAD_Y = 8.0
    private const val MIN_TEXT = 152.0
    private const val MAX_TEXT = 216.0
    private const val EVENT_TEXT_TD = 264.0
    private const val GAP = 20.0
    private const val AXIS = 20.0
    private const val SPINE = 14.0
    private const val EVENT_GAP = 8.0
    private const val SECTION_GAP = 8.0
    private const val TAIL = 12.0
    private const val ARROW = 8.0
    private const val DOT = 4.0
    private const val MIN_FIT = 72.0

    /** Mermaid's redux `fontWeight`. */
    private const val WEIGHT = 600
    private const val TITLE_WEIGHT = 700
    private const val LINE_WIDTH = 2.0
    private const val SLOTS = 12

    /** A period's, section's and event's fill in palette slot [k]: `borderColorArray[k]` in light, `mainBkg` in dark. */
    fun fillToken(k: Int): String = "timelineFill[$k]"

    /** An event's fill in slot [k]: the period's fill through Mermaid's `brightness(120%)`. */
    fun eventFillToken(k: Int): String = "timelineEventFill[$k]"

    /** An event's outline in slot [k]: `borderColorArray[k]` through `brightness(120%)`. */
    fun eventStrokeToken(k: Int): String = "timelineEventStroke[$k]"

    /** Each channel times 1.2, rounded, at most 255: CSS `brightness(120%)`. */
    private fun brighter(c: Rgba): Rgba = Rgba(bright(c.red), bright(c.green), bright(c.blue), c.alpha)

    private fun bright(v: Int): Int {
        val b = (v * 12 + 5) / 10
        return if (b > 255) 255 else b
    }

    /**
     * The tokens a timeline scene derives from other colours, from [resolved] for [dark]; so host
     * colours reach them ([ResolvedColors.scenePalette]).
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val out = ArrayList<PaletteEntry>(3 * SLOTS)
        val mainBkg = resolved.color(Tokens.MAIN_BKG) ?: Rgba(0xff, 0xff, 0xff, 0xff)
        for (k in 0 until SLOTS) {
            val border = resolved.color(Tokens.clusterBorder(k)) ?: mainBkg
            val fill = if (dark) mainBkg else border
            out.add(PaletteEntry(fillToken(k), fill))
            out.add(PaletteEntry(eventFillToken(k), brighter(fill)))
            out.add(PaletteEntry(eventStrokeToken(k), brighter(border)))
        }
        return out
    }

    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 3 * SLOTS)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    /** A group of periods: a section's (by index), or those before the first section (-1). */
    private class Group(val section: Int) {
        val periods = ArrayList<Int>()
    }

    /** Measures a batch, or null when the control says stop. */
    private fun interface Measure {
        fun measure(requests: List<TextRequest>): List<TextMeasurement>?
    }

    /** Text placed by the layout: a request, its measurement, and the box it is centred in. */
    private class Placed(val request: TextRequest, val measured: TextMeasurement, val cx: Double, val cy: Double)

    /** A box of the layout: its element, rectangle, colours, and text. */
    private class Item(
        val elementId: String,
        val kind: ElementKind,
        val box: Box,
        val fill: String,
        val stroke: String,
        val text: Placed,
        val parent: String?,
        val range: SourceRange,
        val spoken: String,
        val extra: List<DrawOp>,
    )

    private class Laid {
        var width = 0.0
        var height = 0.0
        val axis = ArrayList<DrawOp>()
        val items = ArrayList<Item>()
        var title: Placed? = null
        var rounds = 0
    }

    fun scene(
        model: TimelineModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val size = theme.metrics.fontSize
        val budget = viewport.budget(size)
        var fallback = false
        var stopped = false
        val measure = Measure { requests ->
            if (stopped || !control.charge(requests.size.toLong())) {
                stopped = true
                null
            } else {
                var m = Planner.measureOnce(measurer, requests)
                if (!control.charge(0)) {
                    stopped = true
                    null
                } else {
                    if (m == null) {
                        fallback = true
                        m = TestTextMeasurer().measure(requests)
                    }
                    m
                }
            }
        }
        val authoredDown = model.direction == FlowDirection.TB
        var laid = layout(model, theme, measure, authoredDown, budget) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var down = authoredDown
        var layouts = 1
        var rounds = laid.rounds
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val flip = FlipPolicy.of(adaptive && TimelineFamily.canFlip(model), budget, viewport.streaming, prior)
        if (flip.tries(laid.width)) {
            val turned = layout(model, theme, measure, true, budget) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            layouts++
            rounds += turned.rounds
            if (flip.narrower(turned.width, laid.width)) {
                laid = turned
                down = true
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision.FLIPPED
            }
        }
        val floor = viewport.widthClass.floor
        val fitTextSize = if (!viewport.widthClass.isBounded || !(laid.width > floor)) size else size * (floor / laid.width)
        val report = AdaptationReport(
            adaptations, fallback, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED,
            if (down) FlowDirection.TB else FlowDirection.LR, null, 0, !viewport.widthClass.isBounded || laid.width <= budget,
            fitTextSize, rounds, layouts, decision,
        )
        return SceneResult(build(model, laid, theme, report, control), emptyList())
    }

    /**
     * The size guess for [model]: the layout run on texts guessed from their length (0.6 em a
     * character, wrapped at the column, 1.25 em a line), turned down under [LayoutPolicy.ADAPTIVE] as
     * the scene does when that is narrower.
     */
    fun estimate(model: TimelineModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val theme = Theme.NEO_LITE
        val budget = viewport.budget(theme.metrics.fontSize)
        val guess = Measure { requests ->
            val out = ArrayList<TextMeasurement>(requests.size)
            for (r in requests) {
                var natural = 0.0
                var lines = 0.0
                for (line in r.text.split('\n')) {
                    val w = line.length * 0.6 * r.size
                    val wraps = if (w > r.maxWidth) ceil(w / r.maxWidth) else 1.0
                    lines += wraps
                    val lw = if (w > r.maxWidth) r.maxWidth else w
                    if (lw > natural) natural = lw
                }
                out.add(TextMeasurement(natural, lines * 1.25 * r.size, emptyList(), false))
            }
            out
        }
        val authoredDown = model.direction == FlowDirection.TB
        val laid = layout(model, theme, guess, authoredDown, budget) ?: return EstimatedSize.ZERO
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && !authoredDown && laid.width > budget && model.periods.isNotEmpty()) {
            val turned = layout(model, theme, guess, true, budget) ?: return EstimatedSize(laid.width, laid.height)
            if (turned.width < laid.width) return EstimatedSize(turned.width, turned.height)
        }
        return EstimatedSize(laid.width, laid.height)
    }

    /**
     * What a time period, event, section or title shows: Mermaid draws them as plain text, breaking
     * lines at `<br>` and at white space it collapses.
     */
    fun display(text: String): String {
        val broken = MermaidLexing.breakLines(text)
        val out = StringBuilder(broken.length)
        var lineStart = true
        var space = false
        for (c in broken) {
            if (c == '\n') {
                out.append('\n')
                lineStart = true
                space = false
                continue
            }
            if (CharClasses.isJsSpace(c)) {
                if (!lineStart) space = true
                continue
            }
            if (space) out.append(' ')
            space = false
            lineStart = false
            out.append(c)
        }
        return out.toString()
    }

    private fun request(text: String, size: Double, width: Double, weight: Int): TextRequest =
        TextRequest(display(text), size, width, weight)

    private fun round(v: Double): Double = floor(v + 0.5)

    private fun layout(model: TimelineModel, theme: Theme, measure: Measure, vertical: Boolean, budget: Double): Laid? {
        val laid = Laid()
        val size = theme.metrics.fontSize
        val small = round(size * 0.875)
        val pad = theme.metrics.diagramPadding
        val multicolor = !model.disableMulticolor
        val periods = model.periods
        val hasSections = model.sections.isNotEmpty()

        val groups = ArrayList<Group>()
        for (k in model.sections.indices) groups.add(Group(k))
        val leading = Group(-1)
        for (i in periods.indices) {
            val s = periods[i].section
            if (s != null && s >= 0 && s < groups.size) groups[s].periods.add(i) else leading.periods.add(i)
        }
        if (leading.periods.isNotEmpty()) groups.add(0, leading)

        // Columns widen, up to a point, for a word that would not fit. Running down, the two columns
        // share the width the view has, in whole points so that the rounded-up width stays in it.
        val room = if (vertical && budget != Double.POSITIVE_INFINITY) floor(budget) - 2.0 * pad else Double.POSITIVE_INFINITY
        val taken = AXIS + SPINE * 2.0 + 4.0 * PAD_X
        val periodText = min(MIN_TEXT, max(80.0, round((room - taken) * 0.38)))
        var eventText = min(EVENT_TEXT_TD, max(110.0, room - taken - periodText))
        var textW = periodText

        // Each measurement goes with the request it answers, and so with the widths it was taken at.
        var requested: List<TextRequest> = emptyList()
        var requestedTextW = textW
        var requestedEventW = textW
        fun measureTexts(): List<TextMeasurement>? {
            val requests = ArrayList<TextRequest>()
            for (p in periods) requests.add(request(p.text, size, textW, WEIGHT))
            val eventW = if (vertical) eventText else textW
            for (p in periods) for (e in p.events) requests.add(request(e.text, small, eventW, WEIGHT))
            requested = requests
            requestedTextW = textW
            requestedEventW = eventW
            laid.rounds++
            return measure.measure(requests)
        }

        var measured = measureTexts() ?: return null
        var widest = 0.0
        var widestEvent = 0.0
        for (k in periods.indices) widest = max(widest, measured[k].width)
        for (k in periods.size until measured.size) widestEvent = max(widestEvent, measured[k].width)
        if (!vertical) widest = max(widest, widestEvent)
        var overflow = widest > textW
        if (vertical && widestEvent > eventText) overflow = true
        if (overflow) {
            textW = min(max(ceil(widest), periodText), if (room == Double.POSITIVE_INFINITY) MAX_TEXT else periodText)
            measured = measureTexts() ?: return null
            // merfolk does not cut a word between characters, as Pele does: a column widens to its widest text.
            for (k in periods.indices) textW = max(textW, measured[k].width)
            if (!vertical) for (k in periods.size until measured.size) textW = max(textW, measured[k].width)
            if (vertical) for (k in periods.size until measured.size) eventText = max(eventText, measured[k].width)
        }
        // Running down in a view of bounded width, each column narrows to its widest text (at least
        // 72), so short labels make a narrow timeline, measured again at the narrower widths.
        if (room != Double.POSITIVE_INFINITY) {
            var longestPeriod = 0.0
            var longestEvent = 0.0
            for (k in periods.indices) longestPeriod = max(longestPeriod, measured[k].width)
            for (k in periods.size until measured.size) longestEvent = max(longestEvent, measured[k].width)
            val narrowPeriod = min(textW, max(ceil(longestPeriod), MIN_FIT))
            val narrowEvent = min(eventText, max(ceil(longestEvent), MIN_FIT))
            if (narrowPeriod < textW || narrowEvent < eventText) {
                textW = narrowPeriod
                eventText = narrowEvent
                measured = measureTexts() ?: return null
                for (k in periods.indices) textW = max(textW, measured[k].width)
                for (k in periods.size until measured.size) eventText = max(eventText, measured[k].width)
            }
        }
        // A column that widened for a word after its last measurement: its texts are measured again at
        // the final width, so each breaks into the lines of the chip it is drawn in.
        val eventTextW = if (vertical) eventText else textW
        if (requestedTextW != textW || requestedEventW != eventTextW) measured = measureTexts() ?: return null
        val periodMeasured = ArrayList<TextMeasurement>(periods.size)
        val periodRequests = ArrayList<TextRequest>(periods.size)
        val eventMeasured = ArrayList<List<TextMeasurement>>(periods.size)
        val eventRequests = ArrayList<List<TextRequest>>(periods.size)
        var at = periods.size
        for (k in periods.indices) {
            periodMeasured.add(measured[k])
            periodRequests.add(requested[k])
        }
        for (k in periods.indices) {
            val ms = ArrayList<TextMeasurement>()
            val rs = ArrayList<TextRequest>()
            for (e in periods[k].events) {
                ms.add(measured[at])
                rs.add(requested[at])
                at++
            }
            eventMeasured.add(ms)
            eventRequests.add(rs)
        }

        val lineHeight = round(size * 1.5)
        val eventLine = round(small * 1.5)
        val colW = textW + 2.0 * PAD_X
        val eventW = eventTextW + 2.0 * PAD_X
        fun chipHeight(m: TextMeasurement): Double = max(m.height, lineHeight) + 2.0 * PAD_Y
        fun eventHeight(m: TextMeasurement): Double = max(m.height, eventLine) + 2.0 * PAD_Y

        // The palette slot of a period in a group, or -1 for the neutral colours.
        fun slotOf(group: Group, period: Int): Int = when {
            group.section >= 0 -> group.section % SLOTS
            hasSections -> -1
            multicolor -> period % SLOTS
            else -> 0
        }

        var hasEvents = false
        for (p in periods) if (p.events.isNotEmpty()) hasEvents = true
        var slots = 0
        for (g in groups) slots += max(g.periods.size, 1)
        val pitch = colW + GAP
        val drawn = periods.isNotEmpty()
        val bodyW = if (vertical) {
            colW + (if (hasEvents) AXIS + SPINE * 2.0 + eventW else if (drawn) AXIS + TAIL else 0.0)
        } else {
            if (slots > 0) slots * pitch - GAP + (if (drawn) TAIL + ARROW else 0.0) else 0.0
        }

        // Section headers and the title, measured once the columns are known.
        val sectionWidth = DoubleArray(groups.size)
        var slot = 0
        for (g in groups.indices) {
            val span = max(groups[g].periods.size, 1)
            sectionWidth[g] = if (vertical) bodyW else span * pitch - GAP
            slot += span
        }
        val second = ArrayList<TextRequest>()
        val sectionAt = IntArray(groups.size) { -1 }
        for (g in groups.indices) {
            val s = groups[g].section
            if (s < 0) continue
            sectionAt[g] = second.size
            second.add(request(model.sections[s].name, size, max(sectionWidth[g] - 2.0 * PAD_X, 1.0), WEIGHT))
        }
        val title = model.title?.let { display(it) }?.takeIf { it.isNotEmpty() }
        val titleAt = if (title != null) second.size else -1
        if (title != null) second.add(TextRequest(title, size, max(bodyW, 320.0), TITLE_WEIGHT))
        val secondMeasured = if (second.isEmpty()) emptyList() else {
            laid.rounds++
            measure.measure(second) ?: return null
        }

        val titleH = if (titleAt >= 0 && secondMeasured[titleAt].height > 0.0) secondMeasured[titleAt].height + 16.0 else 0.0
        val titleW = if (titleAt >= 0) secondMeasured[titleAt].width else 0.0
        val width = max(bodyW, titleW)
        val left = pad + (width - bodyW) / 2.0
        val top = pad + titleH

        fun fill(k: Int): String = if (k < 0) Tokens.MAIN_BKG else fillToken(k)
        fun stroke(k: Int): String = if (k < 0) Tokens.NODE_BORDER else Tokens.clusterBorder(k)
        fun eventFill(k: Int): String = if (k < 0) Tokens.MAIN_BKG else eventFillToken(k)
        fun eventStroke(k: Int): String = if (k < 0) Tokens.NODE_BORDER else eventStrokeToken(k)
        val line = Stroke(ColorRef.Token(Tokens.NODE_BORDER), LINE_WIDTH, emptyList())
        val dashed = Stroke(ColorRef.Token(Tokens.NODE_BORDER), LINE_WIDTH, listOf(5.0, 5.0))

        fun header(g: Int, x: Double, y: Double, w: Double, h: Double) {
            val s = groups[g].section
            val k = s % SLOTS
            val section = model.sections[s]
            val at = sectionAt[g]
            laid.items.add(
                Item(
                    section.elementId, ElementKind.CLUSTER, Box(x, y, w, h), fill(k), stroke(k),
                    Placed(second[at], secondMeasured[at], x + w / 2.0, y + h / 2.0), null, section.range,
                    speakable(section.name), emptyList(),
                ),
            )
        }

        fun dot(x: Double, y: Double, k: Int): DrawOp =
            DrawOp.Ellipse(x, y, DOT, DOT, ColorRef.Token(stroke(k)), Stroke(ColorRef.Token(Tokens.BACKGROUND), 2.0, emptyList()))

        fun sectionId(group: Group): String? = if (group.section >= 0) model.sections[group.section].elementId else null

        var height: Double
        if (vertical) {
            val axisX = left + colW + AXIS
            val spineX = axisX + SPINE
            val eventsX = spineX + SPINE
            var y = top
            for (g in groups.indices) {
                val group = groups[g]
                if (group.section >= 0) {
                    val h = chipHeight(secondMeasured[sectionAt[g]])
                    header(g, left, y, bodyW, h)
                    y += h + SECTION_GAP + 4.0
                }
                for (i in group.periods) {
                    val k = slotOf(group, i)
                    val h = chipHeight(periodMeasured[i])
                    // A period and its first event share one centre line, so the line between them runs straight.
                    val first = if (eventMeasured[i].isNotEmpty()) eventHeight(eventMeasured[i][0]) else h
                    val cy = y + max(h, first) / 2.0
                    val pen = Pen()
                    pen.moveTo(left + colW, cy)
                    pen.lineTo(axisX, cy)
                    var ey = cy - first / 2.0
                    var last = cy
                    val cards = ArrayList<Item>()
                    for (e in eventMeasured[i].indices) {
                        val eh = eventHeight(eventMeasured[i][e])
                        last = ey + eh / 2.0
                        pen.moveTo(spineX, last)
                        pen.lineTo(eventsX, last)
                        val event = periods[i].events[e]
                        cards.add(
                            Item(
                                event.elementId, ElementKind.NODE, Box(eventsX, ey, eventW, eh), eventFill(k), eventStroke(k),
                                Placed(eventRequests[i][e], eventMeasured[i][e], eventsX + eventW / 2.0, ey + eh / 2.0),
                                sectionId(group), event.range, speakable(event.text), emptyList(),
                            ),
                        )
                        ey += eh + EVENT_GAP
                    }
                    if (cards.isNotEmpty()) {
                        pen.moveTo(axisX, cy)
                        pen.lineTo(spineX, cy)
                        pen.lineTo(spineX, last)
                    }
                    val p = periods[i]
                    laid.items.add(
                        Item(
                            p.elementId, ElementKind.NODE, Box(left, cy - h / 2.0, colW, h), fill(k), stroke(k),
                            Placed(periodRequests[i], periodMeasured[i], left + colW / 2.0, cy), sectionId(group), p.range,
                            speakable(p.text), listOf(DrawOp.Path(pen.commands, null, dashed), dot(axisX, cy, k)),
                        ),
                    )
                    laid.items.addAll(cards)
                    y = max(cy + h / 2.0, ey - EVENT_GAP) + GAP
                }
                if (group.periods.isEmpty()) y += GAP - SECTION_GAP - 4.0
            }
            if (groups.isNotEmpty()) y -= GAP
            if (drawn) {
                val tip = y + TAIL + ARROW
                val axis = Pen()
                axis.moveTo(axisX, top)
                axis.lineTo(axisX, tip - ARROW + 1.0)
                laid.axis.add(DrawOp.Path(axis.commands, null, line))
                laid.axis.add(arrow(axisX, tip, 0.0, 1.0))
                y = tip
            }
            height = y + pad
        } else {
            var headerH = 0.0
            for (g in groups.indices) if (sectionAt[g] >= 0) headerH = max(headerH, chipHeight(secondMeasured[sectionAt[g]]))
            var chipH = 0.0
            for (m in periodMeasured) chipH = max(chipH, chipHeight(m))
            val periodsY = top + (if (hasSections) headerH + SECTION_GAP else 0.0)
            val axisY = periodsY + chipH + (if (chipH > 0.0) AXIS else 0.0)
            val eventsY = axisY + AXIS
            var bottom = if (drawn) axisY + TAIL else top + headerH
            slot = 0
            for (g in groups.indices) {
                val group = groups[g]
                val span = max(group.periods.size, 1)
                val gx = left + slot * pitch
                if (group.section >= 0) header(g, gx, top, span * pitch - GAP, headerH)
                for (kk in group.periods.indices) {
                    val i = group.periods[kk]
                    val k = slotOf(group, i)
                    val x = gx + kk * pitch
                    val cx = x + colW / 2.0
                    val pen = Pen()
                    pen.moveTo(cx, periodsY + chipH)
                    pen.lineTo(cx, if (eventMeasured[i].isNotEmpty()) eventsY else axisY)
                    var ey = eventsY
                    val cards = ArrayList<Item>()
                    for (e in eventMeasured[i].indices) {
                        val eh = eventHeight(eventMeasured[i][e])
                        if (ey > eventsY) {
                            pen.moveTo(cx, ey - EVENT_GAP)
                            pen.lineTo(cx, ey)
                        }
                        val event = periods[i].events[e]
                        cards.add(
                            Item(
                                event.elementId, ElementKind.NODE, Box(x, ey, eventW, eh), eventFill(k), eventStroke(k),
                                Placed(eventRequests[i][e], eventMeasured[i][e], x + eventW / 2.0, ey + eh / 2.0),
                                sectionId(group), event.range, speakable(event.text), emptyList(),
                            ),
                        )
                        ey += eh + EVENT_GAP
                    }
                    bottom = max(bottom, ey - EVENT_GAP)
                    val p = periods[i]
                    laid.items.add(
                        Item(
                            p.elementId, ElementKind.NODE, Box(x, periodsY, colW, chipH), fill(k), stroke(k),
                            Placed(periodRequests[i], periodMeasured[i], cx, periodsY + chipH / 2.0), sectionId(group), p.range,
                            speakable(p.text), listOf(DrawOp.Path(pen.commands, null, dashed), dot(cx, axisY, k)),
                        ),
                    )
                    laid.items.addAll(cards)
                }
                slot += span
            }
            if (drawn) {
                val tip = left + bodyW
                val axis = Pen()
                axis.moveTo(left, axisY)
                axis.lineTo(tip - ARROW + 1.0, axisY)
                laid.axis.add(DrawOp.Path(axis.commands, null, line))
                laid.axis.add(arrow(tip, axisY, 1.0, 0.0))
            }
            height = bottom + pad
        }
        laid.width = ceil(width + 2.0 * pad)
        laid.height = ceil(max(height, pad * 2.0))
        if (titleAt >= 0) {
            laid.title = Placed(second[titleAt], secondMeasured[titleAt], laid.width / 2.0, pad + secondMeasured[titleAt].height / 2.0)
        }
        return laid
    }

    /** Pele's `arrow_point` marker: its tip at ([x], [y]), pointing along ([dx], [dy]). */
    private fun arrow(x: Double, y: Double, dx: Double, dy: Double): DrawOp {
        val nx = -dy
        val bx = x - dx * ARROW
        val by = y - dy * ARROW
        val half = ARROW * 0.42
        val pen = Pen()
        pen.moveTo(x, y)
        pen.lineTo(bx + nx * half, by + dx * half)
        pen.lineTo(bx - nx * half, by - dx * half)
        pen.close()
        return DrawOp.Path(pen.commands, ColorRef.Token(Tokens.NODE_BORDER), null)
    }

    private fun build(model: TimelineModel, laid: Laid, theme: Theme, report: AdaptationReport, control: Control): Scene {
        val ops = ArrayList<DrawOp>()
        val title = laid.title
        if (title != null) ops.add(SceneText.centered(title.request, title.measured, title.cx, title.cy, ColorRef.Token(Tokens.TITLE_COLOR)))
        val text = ColorRef.Token(Tokens.NODE_BORDER)
        // Reading order: as drawn (each section, then its periods, each followed by its events). The
        // axis is drawn first, in the first item's group, so every top-level op is an element's.
        // Each box casts the shared 4,4 `shadowColor` shadow, as Mermaid's neo look draws its drop shadow.
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val sx = theme.geometry.shadowOffsetX
        val sy = theme.geometry.shadowOffsetY
        val order = HashMap<String, Int>() // lookup only, never iterated
        for (k in laid.items.indices) {
            val item = laid.items[k]
            order[item.elementId] = k
            val group = ArrayList<DrawOp>(item.extra.size + laid.axis.size + 3)
            if (k == 0) group.addAll(laid.axis)
            group.addAll(item.extra)
            group.add(DrawOp.Rect(item.box.x + sx, item.box.y + sy, item.box.width, item.box.height, 0.0, shadow, null))
            val s = Stroke(ColorRef.Token(item.stroke), LINE_WIDTH, emptyList())
            group.add(DrawOp.Rect(item.box.x, item.box.y, item.box.width, item.box.height, 0.0, ColorRef.Token(item.fill), s))
            group.add(SceneText.centered(item.text.request, item.text.measured, item.text.cx, item.text.cy, text))
            ops.add(DrawOp.Group(item.elementId, group))
        }
        // A section's extent: its header and everything in it (its hit shape is the header alone).
        val extent = HashMap<String, Box>() // lookup only, never iterated
        for (item in laid.items) {
            val key = if (item.kind == ElementKind.CLUSTER) item.elementId else item.parent ?: continue
            val b = item.box
            val e = extent[key]
            if (e == null) {
                extent[key] = b
            } else {
                val x0 = min(e.x, b.x)
                val y0 = min(e.y, b.y)
                extent[key] = Box(x0, y0, max(e.x + e.width, b.x + b.width) - x0, max(e.y + e.height, b.y + b.height) - y0)
            }
        }
        // The element table: the periods, each followed by its events, then the sections.
        val byId = HashMap<String, Item>() // lookup only, never iterated
        for (item in laid.items) byId[item.elementId] = item
        val elements = ArrayList<SceneElement>(laid.items.size)
        for (id in TimelineFamily.elementIds(model)) {
            val item = byId[id] ?: continue
            val bounds = if (item.kind == ElementKind.CLUSTER) extent[item.elementId] ?: item.box else item.box
            elements.add(
                SceneElement(
                    item.elementId, item.kind, bounds, HitShape.RoundedRect(item.box, 0.0), null, item.spoken,
                    order[item.elementId] ?: 0, item.parent, item.range,
                ),
            )
        }
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val label = model.accTitle ?: model.title?.let { speakable(it) } ?: model.frontmatterTitle
        return Scene(
            laid.width, laid.height, palette(theme, false, source, control), palette(theme, true, source, control), ops, elements, report,
            label, model.accDescr, source,
        )
    }

    private fun speakable(s: String): String = LabelText.oneLine(display(s))

    private fun min(a: Double, b: Double): Double = if (a < b) a else b

    private fun max(a: Double, b: Double): Double = if (a > b) a else b

    private fun max(a: Int, b: Int): Int = if (a > b) a else b

    private fun floor(a: Double): Double = kotlin.math.floor(a)

    private fun ceil(a: Double): Double = kotlin.math.ceil(a)
}
