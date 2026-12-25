package com.makeramen.merfolk.core

// The Gantt chart's geometry: Mermaid 12.2.0's ganttRenderer.js maths (`draw`, `makeGantt`,
// `drawRects`, `drawExcludeDays`, `makeGrid`, `vertLabels`, `drawToday`, `getMaxIntersections`) with
// d3's time scale (GanttAxis), in the order Mermaid's code runs it; and, for a phone, the same chart
// with a pinned task-name column and a timeline that scrolls sideways (layout strategy doc, section
// 4.4). Internal. Port changes line by line to GanttLayout.swift. Arithmetic, sqrt, floor and min/max
// only (tools/check-float-ops.sh).
//
// ganttRenderer.js is (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.
//
// merfolk's choices, where Mermaid's renderer reads the browser: the chart is `useWidth` wide, else
// 1200 (the renderer's own fallback) as authored, else the width class's floor; text sizes follow
// the host's font (the task and section text at its size, the axis two points smaller, the title
// four larger) where Mermaid's CSS has 11, 10 and 18 pixels, and the bars are 20 × size / 11 high
// with gaps of 4 × size / 11 (Mermaid's 20 and 4 at 11 pixels) unless the source sets them; d3's
// half-pixel tick offset is left out, as d3 does on high-density screens.

/** One drawn text: the request, its measurement, where its box's left edge and baseline are. */
internal class GanttText(val request: TextRequest, val measured: TextMeasurement, val left: Double, val baseline: Double) {
    val top: Double get() = baseline - (if (measured.lines.isEmpty()) 0.0 else measured.lines[0].baseline)

    val box: Box get() = Box(left, top, measured.width, measured.height)
}

/** One task's bar (rect or milestone diamond, or a `vert` marker's line), or none when it is not scheduled. */
internal class GanttBar(
    val task: Int,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val milestone: Boolean,
    val vert: Boolean,
    val label: GanttText?,
    /** Where the label sits: 0 inside, 1 outside right, 2 outside left (Mermaid's taskText classes). */
    val labelPlace: Int,
    /** The row's box, for the element's hit area in the pinned layout (null in Mermaid's layout). */
    val row: Box?,
)

/** A section's band rows and its title. */
internal class GanttSectionBand(val index: Int, val styleIndex: Int, val y: Double, val height: Double, val x: Double, val width: Double)

internal class GanttTick(val x: Double, val label: GanttText?)

/**
 * Everything the scene draws, in diagram points. [column] is the pinned column's right edge (0 in
 * Mermaid's layout); [header] the axis band a view keeps in sight ([headerTop] to [headerBottom]),
 * or none when [headerBottom] is not above [headerTop]. [chartHeight] is Mermaid's `h`, which the
 * grid follows; [height] may be more, to take in the `vert` markers' labels.
 */
internal class GanttGeometry(
    val width: Double,
    val height: Double,
    val chartHeight: Double,
    val bands: List<GanttSectionBand>,
    val excludes: List<Box>,
    val gridTop: Double,
    val gridBottom: Double,
    val ticks: List<GanttTick>,
    val topTicks: List<GanttTick>,
    val bars: List<GanttBar>,
    val sectionLabels: List<GanttText?>,
    val sectionRows: List<Box>,
    val today: DoubleArray?,
    val title: GanttText?,
    val column: Double,
    val headerTop: Double,
    val headerBottom: Double,
    val pinned: Boolean,
    val wrappedLabels: Int,
    val fallback: Boolean,
)

/** The text sizes and Mermaid's spacings for one chart. */
internal class GanttMetrics(model: GanttModel, fontSize: Double) {
    private val s = model.settings
    val font = fontSize
    val axisFont = if (fontSize > 4.0) fontSize - 2.0 else fontSize
    val titleFont = fontSize + 4.0
    /** Mermaid's `.vertText`, 15 px beside its 11 px task text. */
    val vertFont = 15.0 * fontSize / 11.0
    val barHeight = s.barHeight ?: GanttDates.jsRound(20.0 * fontSize / 11.0)
    val barGap = s.barGap ?: GanttDates.jsRound(4.0 * fontSize / 11.0)
    val topPadding = s.topPadding ?: 50.0
    val leftPadding = s.leftPadding ?: 75.0
    val rightPadding = s.rightPadding ?: 75.0
    val gridLineStartPadding = s.gridLineStartPadding ?: 35.0
    val titleTopMargin = s.titleTopMargin ?: 25.0
    val sectionStyles = (s.numberSectionStyles ?: 4.0).let { if (it < 1.0) 1.0 else it }
    val compact = s.displayMode == "compact"
    val topAxis = s.topAxis || model.topAxisStatement
}

/**
 * Text measuring for one layout: the host's measurer, checked, or the test measurer after it failed.
 * [work] is the layout's: the texts are measured in batches of at most [BATCH_TEXT] UTF-16 units (or
 * one text), each charged a unit a text before it is measured (the host's measurer, a
 * [ChargedMeasurer], charges their text and checks), and measuring fails with [Failed] once [work]
 * says stop, which the scene reports as the stop.
 */
internal class GanttMeasure(private val measurer: TextMeasurer, val fallback: Boolean, val work: GanttWork = GanttWork(null)) {
    class Failed : RuntimeException()

    fun measure(requests: List<TextRequest>): List<TextMeasurement> {
        // Stopped: the texts asked for may be cut short (the axis's labels end where the work stopped).
        if (work.stopped) throw Failed()
        if (requests.isEmpty()) return emptyList()
        var from = 0
        var out: ArrayList<TextMeasurement>? = null
        while (from < requests.size) {
            var to = from
            var text = 0L
            while (to < requests.size && (to == from || (to - from < BATCH_COUNT && text + requests[to].text.length <= BATCH_TEXT))) {
                text += requests[to].text.length
                to++
            }
            if (!work.charge((to - from).toLong())) throw Failed()
            if (from == 0 && to == requests.size) return batch(requests)
            if (out == null) out = ArrayList(requests.size)
            out.addAll(batch(ArrayList(requests.subList(from, to))))
            from = to
        }
        return out ?: emptyList()
    }

    private fun batch(requests: List<TextRequest>): List<TextMeasurement> {
        if (fallback) return measurer.measure(requests)
        val out = try {
            measurer.measure(requests)
        } catch (e: Exception) {
            throw Failed()
        }
        if (out.size != requests.size) throw Failed()
        for (m in out) if (!(m.width >= 0.0) || !(m.height >= 0.0) || m.width.isInfinite() || m.height.isInfinite()) throw Failed()
        return out
    }

    private companion object {
        /** Most UTF-16 units of text in one batch, unless it is one text: under a millisecond of measuring here. */
        const val BATCH_TEXT = 8_192L

        /** Most texts in one batch. */
        const val BATCH_COUNT = 256
    }
}

internal object GanttLayout {
    /** Mermaid's renderer's width when the page gives none. */
    const val DEFAULT_WIDTH = 1200.0

    /** A day in the pinned layout's timeline, at most: 12 points (layout strategy doc, section 4.4). */
    const val POINTS_PER_DAY = 12.0

    /** The pinned layout's timeline is never wider than this. */
    const val MAX_TIMELINE = 3000.0

    /**
     * Ticks laid out or drawn between two checks: their labels were measured and charged, and an axis
     * may have tens of thousands of them, each up to the label limit.
     */
    const val TICKS_PER_CHECK = 256

    private const val PAD = 8.0

    /**
     * The title as Mermaid's SVG text shows it: each run of white space one space, none at either end
     * (`title    Plan` is drawn as `Plan`); null when nothing is left. The model keeps the source's text.
     */
    fun shownTitle(model: GanttModel): String? = model.diagramTitle?.let { LabelText.displayText(it) }?.ifEmpty { null }

    /** The sections of the tasks that take rows, first appearance first ([names]), and each task's among them ([of]; -1 for a `vert` marker). */
    class Categories(val names: List<String>, val of: IntArray)

    fun categories(tasks: List<GanttTask>): Categories {
        val names = ArrayList<String>()
        val of = IntArray(tasks.size) { -1 }
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (k in tasks.indices) {
            if (tasks[k].vert) continue
            val section = tasks[k].section
            var c = index[section]
            if (c == null) {
                c = names.size
                names.add(section)
                index[section] = c
            }
            of[k] = c
        }
        return Categories(names, of)
    }

    /** JavaScript's `Object.keys` order: array-index keys (canonical integers below 2^32 - 1) ascending, then the rest in insertion order. */
    fun objectKeyOrder(keys: List<String>): List<Int> {
        val index = ArrayList<Int>()
        val other = ArrayList<Int>()
        for (k in keys.indices) if (isArrayIndex(keys[k])) index.add(k) else other.add(k)
        val sorted = index.sortedWith(Comparator { a, b -> keys[a].toLong().compareTo(keys[b].toLong()) })
        return sorted + other
    }

    private fun isArrayIndex(s: String): Boolean {
        if (s.isEmpty() || s.length > 10) return false
        if (s.length > 1 && s[0] == '0') return false
        for (c in s) if (c !in '0'..'9') return false
        return s.toLong() < 4294967295L
    }

    /** d3.min of the valid times: NaN when there is none. */
    private fun minTime(values: DoubleArray): Double {
        var m = Double.NaN
        for (v in values) if (v != GanttSchedule.UNSET && !v.isNaN() && (m.isNaN() || v < m)) m = v
        return m
    }

    private fun maxTime(values: DoubleArray): Double {
        var m = Double.NaN
        for (v in values) if (v != GanttSchedule.UNSET && !v.isNaN() && (m.isNaN() || v > m)) m = v
        return m
    }

    /** d3's time scale with `rangeRound([0, range])`: NaN outside the domain's reach (unset or invalid times). */
    class Scale(private val d0: Double, private val d1: Double, private val range: Double) {
        fun at(t: Double): Double {
            if (t == GanttSchedule.UNSET || t.isNaN() || d0.isNaN() || d1.isNaN()) return Double.NaN
            val span = d1 - d0
            val u = if (span != 0.0) (t - d0) / span else 0.5
            return GanttDates.jsRound(0.0 * (1.0 - u) + range * u)
        }
    }

    /** The tick values: `tickInterval` when it is one Mermaid reads and gives at most 10,000 ticks, else d3's ten; charged to [work]. */
    private fun tickValues(model: GanttModel, start: Double, stop: Double, count: Double, work: GanttWork): DoubleArray {
        val text = model.tickInterval?.ifEmpty { null } ?: model.settings.tickInterval?.ifEmpty { null }
        if (text != null) {
            val parsed = parseTickInterval(text)
            if (parsed != null && !start.isNaN() && !stop.isNaN()) {
                val every = parsed.first
                val unit = parsed.second
                val estimated = if (every <= 0.0 || start > stop) Double.POSITIVE_INFINITY else ceilDiv(stop - start, GanttAxis.durationMs(unit, every))
                if (estimated <= 10000.0) {
                    val weekStart = when (model.weekday) {
                        "monday" -> 1
                        "tuesday" -> 2
                        "wednesday" -> 3
                        "thursday" -> 4
                        "friday" -> 5
                        "saturday" -> 6
                        else -> 0
                    }
                    val interval = GanttAxis.every(unit, every, weekStart)
                    if (interval != null) return GanttAxis.ticks(interval, start, stop, work)
                }
            }
        }
        return GanttAxis.autoTicks(start, stop, count, work)
    }

    /**
     * Each tick's label as Mermaid's axis writes it with [format] (at most a label's length of it: the
     * rest is cut), each charged to [work] as it is written; fewer once [work] says stop.
     */
    private fun tickLabels(ticks: DoubleArray, format: String, size: Double, work: GanttWork): List<TextRequest> {
        val out = ArrayList<TextRequest>(ticks.size)
        for (t in ticks) {
            val label = GanttAxis.format(format, t, LabelLength.MAX_LENGTH, work)
            if (!work.charge(1L, label.length.toLong())) break
            out.add(TextRequest(label, size))
        }
        // What is pending, charged and checked: an axis may have just written thousands of labels.
        work.flush()
        return out
    }

    private fun ceilDiv(a: Double, b: Double): Double = kotlin.math.ceil(a / b)

    /** `/^([1-9]\d*)(millisecond|second|minute|hour|day|week|month)$/`: the count and the unit. */
    fun parseTickInterval(s: String): Pair<Double, Int>? {
        var k = 0
        if (k >= s.length || s[k] !in '1'..'9') return null
        while (k < s.length && s[k] in '0'..'9') k++
        val unit = when (s.substring(k)) {
            "millisecond" -> GanttAxis.MILLISECOND
            "second" -> GanttAxis.SECOND
            "minute" -> GanttAxis.MINUTE
            "hour" -> GanttAxis.HOUR
            "day" -> GanttAxis.DAY
            "week" -> GanttAxis.WEEK
            "month" -> GanttAxis.MONTH
            else -> return null
        }
        // parseInt of the digits: exact for any count that matters (past 2^53 the interval floors anyway).
        return GanttDates.jsToNumber(s.substring(0, k)) to unit
    }

    /** The axis format: the chart's, else `%d` for `dateFormat D`, else `gantt.axisFormat`, else `%Y-%m-%d`. */
    fun axisFormat(model: GanttModel): String {
        if (model.axisFormat.isNotEmpty()) return model.axisFormat
        if (model.dateFormat == "D") return "%d"
        return model.settings.axisFormat ?: "%Y-%m-%d"
    }

    /** `<br>`, `<br/>`, `<br />` (any case): common.lineBreakRegex, which section titles split at. */
    fun splitBreaks(s: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        var i = 0
        while (i < s.length) {
            if (s[i] == '<' && i + 3 <= s.length && s.regionMatches(i + 1, "br", 0, 2, ignoreCase = true)) {
                var k = i + 3
                while (k < s.length && CharClasses.isJsSpace(s[k])) k++
                if (k < s.length && s[k] == '/') k++
                if (k < s.length && s[k] == '>') {
                    out.add(s.substring(from, i))
                    from = k + 1
                    i = k + 1
                    continue
                }
            }
            i++
        }
        out.add(s.substring(from))
        return out
    }

    /**
     * Mermaid's layout at [width]: the rows, bars and labels where its renderer puts them. [schedule]
     * is the tolerant schedule; [now] the host's clock or null.
     */
    fun mermaid(
        model: GanttModel,
        schedule: GanttScheduleResult,
        measure: GanttMeasure,
        metrics: GanttMetrics,
        width: Double,
        now: Double?,
    ): GanttGeometry {
        val m = metrics
        val tasks = model.tasks
        val n = tasks.size
        // At least as wide as the paddings (a `useWidth` below them would give the plot, the section
        // rows and the bars negative widths; Mermaid draws such a chart inside out).
        val w = maxOf(width, m.leftPadding + m.rightPadding)
        val starts = DoubleArray(n) { schedule.tasks.getOrNull(it)?.start ?: GanttSchedule.UNSET }
        val ends = DoubleArray(n) { schedule.tasks.getOrNull(it)?.end ?: GanttSchedule.UNSET }
        val renderEnds = DoubleArray(n) { schedule.tasks.getOrNull(it)?.renderEnd ?: Double.NaN }
        val orders = IntArray(n) { tasks[it].order }

        // Categories: the sections of the tasks that take rows, first appearance first.
        val sorted = categories(tasks)
        val categories = sorted.names
        val categoryOf = sorted.of
        // The rows the tasks take: one each, or fewer in compact mode.
        var rowCount = 0
        val gap = m.barHeight + m.barGap

        var h = 2.0 * m.topPadding
        val categoryHeights = IntArray(categories.size)
        if (m.compact) {
            var intersections = 0
            val membersOf = Array(categories.size) { ArrayList<Int>() }
            for (k in 0 until n) if (categoryOf[k] >= 0) membersOf[categoryOf[k]].add(k)
            for (c in objectKeyOrder(categories)) {
                val members = membersOf[c]
                val height = shareRows(members, starts, ends, orders, intersections)
                intersections += height
                h += height * gap
                categoryHeights[c] = height
            }
            rowCount = intersections
        } else {
            for (t in tasks) if (!t.vert) rowCount++
            h += rowCount * gap
            for (k in 0 until n) if (!tasks[k].vert) categoryHeights[categoryOf[k]]++
        }

        val domainStart = minTime(starts)
        val domainEnd = maxTime(ends)
        val plot = w - m.leftPadding - m.rightPadding
        val scale = Scale(domainStart, domainEnd, plot)

        // Measure every label at once.
        val format = axisFormat(model)
        val ticks = tickValues(model, domainStart, domainEnd, 10.0, measure.work)
        val requests = ArrayList<TextRequest>()
        val taskRequest = IntArray(n)
        for (k in 0 until n) {
            taskRequest[k] = requests.size
            requests.add(TextRequest(tasks[k].label, if (tasks[k].vert) m.vertFont else m.font))
        }
        val sectionLines = ArrayList<List<String>>()
        val sectionRequest = IntArray(categories.size)
        for (c in categories.indices) {
            sectionRequest[c] = requests.size
            val rows = splitBreaks(categories[c])
            sectionLines.add(rows)
            for (row in rows) requests.add(TextRequest(row, m.font))
        }
        val tickRequest = requests.size
        requests.addAll(tickLabels(ticks, format, m.axisFont, measure.work))
        val titleText = shownTitle(model)
        val titleRequest = requests.size
        if (!titleText.isNullOrEmpty()) requests.add(TextRequest(titleText, m.titleFont))
        val measured = measure.measure(requests)

        // makeGrid: the bottom axis, then the top one.
        val gridTop = m.topPadding + m.gridLineStartPadding - 50.0
        val gridBottom = h - 50.0
        val tickList = ArrayList<GanttTick>()
        val topTickList = ArrayList<GanttTick>()
        for (i in ticks.indices) {
            if (i % TICKS_PER_CHECK == TICKS_PER_CHECK - 1 && !measure.work.flush()) throw GanttMeasure.Failed()
            val x = m.leftPadding + scale.at(ticks[i])
            val r = requests[tickRequest + i]
            val mm = measured[tickRequest + i]
            tickList.add(GanttTick(x, GanttText(r, mm, x - mm.width / 2.0, gridBottom + 3.0 + m.axisFont)))
            if (m.topAxis) topTickList.add(GanttTick(x, GanttText(r, mm, x - mm.width / 2.0, m.topPadding - 3.0)))
        }

        var sceneHeight = h
        // drawRects: in Mermaid's order (sorted by start, `vert` markers last); the element table keeps model order.
        val drawOrder = IntArray(n) { it }
        StableSort.mergeSort(drawOrder) { a, b -> compareStart(starts[a], starts[b]) }
        // drawExcludeDays runs on the tasks sorted by start.
        val excludes = excludeRanges(model, drawOrder, starts, ends, scale, m.leftPadding, m.gridLineStartPadding, h - m.topPadding - m.gridLineStartPadding, measure.work)
        StableSort.mergeSort(drawOrder) { a, b -> (if (tasks[a].vert) 1 else 0) - (if (tasks[b].vert) 1 else 0) }
        val bands = ArrayList<GanttSectionBand>()
        val seenOrders = HashSet<Int>() // lookup only, never iterated
        for (k in drawOrder) {
            if (tasks[k].vert) continue
            if (!seenOrders.add(orders[k])) continue
            val c = categoryOf[k]
            bands.add(GanttSectionBand(c, (c % m.sectionStyles.toInt()), orders[k] * gap + m.topPadding - 2.0, gap, 0.0, w - m.rightPadding / 2.0))
        }
        val bars = ArrayList<GanttBar>(n)
        for (k in drawOrder) {
            val t = tasks[k]
            val s = scale.at(starts[k])
            val e = scale.at(ends[k])
            val re = scale.at(if (renderEnds[k].isNaN()) ends[k] else renderEnds[k])
            val req = requests[taskRequest[k]]
            val mm = measured[taskRequest[k]]
            val textWidth = mm.width
            if (t.vert) {
                val x = s + m.leftPadding
                // Mermaid's 60 is its line's two bar heights and 20 more, at 11 px: kept apart from the line at any size.
                val baseline = m.gridLineStartPadding + rowCount * gap + m.barHeight * 2.0 + 20.0 * m.font / 11.0
                val label = if (x.isNaN()) null else GanttText(req, mm, x - textWidth / 2.0, baseline)
                if (label != null) sceneHeight = maxOf(sceneHeight, baseline - (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline) + mm.height + 4.0)
                bars.add(GanttBar(k, x, m.gridLineStartPadding, 0.08 * m.barHeight, rowCount * gap + m.barHeight * 2.0, false, true, label, 0, null))
                continue
            }
            val y = orders[k] * gap + m.topPadding
            val x = if (t.milestone) s + m.leftPadding + 0.5 * (e - s) - 0.5 * m.barHeight else s + m.leftPadding
            val barWidth = if (t.milestone) m.barHeight else re - s
            var startX = s
            var endX = re
            if (t.milestone) {
                startX += 0.5 * (e - s) - 0.5 * m.barHeight
                endX = startX + m.barHeight
            }
            val baseline = orders[k] * gap + m.barHeight / 2.0 + (m.font / 2.0 - 2.0) + m.topPadding
            // Mermaid works out the label's x and its class (which sets the anchor and colour) apart: the
            // class from the start and the end time (a milestone `barHeight` from its start), the x from
            // the render end and, for a milestone, the diamond's box. They can disagree.
            val anchorX: Double = if (textWidth > endX - startX) {
                if (endX + textWidth + 1.5 * m.leftPadding > w) startX + m.leftPadding - 5.0 else endX + m.leftPadding + 5.0
            } else {
                (endX - startX) / 2.0 + startX + m.leftPadding
            }
            val classEnd = if (t.milestone) s + m.barHeight else e
            val place = if (textWidth > classEnd - s) {
                if (classEnd + textWidth + 1.5 * m.leftPadding > w) 2 else 1
            } else {
                0
            }
            var labelX = when (place) {
                0 -> anchorX - textWidth / 2.0
                1 -> anchorX
                else -> anchorX - textWidth
            }
            if (startX.isNaN() || endX.isNaN() || labelX.isNaN()) {
                // Not scheduled: Mermaid draws nothing; merfolk keeps the label at the plot's left.
                labelX = m.leftPadding + 5.0
            }
            bars.add(GanttBar(k, x, y, barWidth, m.barHeight, t.milestone, false, GanttText(req, mm, labelX, baseline), place, null))
        }

        // vertLabels: section titles, in JavaScript's key order of the category heights.
        val sectionLabels = ArrayList<GanttText?>()
        val sectionRows = ArrayList<Box>()
        for (c in categories.indices) {
            sectionLabels.add(null)
            sectionRows.add(Box(0.0, 0.0, 0.0, 0.0))
        }
        var prevGap = 0
        val keyOrder = objectKeyOrder(categories)
        for (i in keyOrder.indices) {
            val c = keyOrder[i]
            if (i > 0) prevGap += categoryHeights[keyOrder[i - 1]]
            val y = categoryHeights[c] * gap / 2.0 + (if (i > 0) prevGap * gap else 0.0) + m.topPadding
            val rows = sectionLines[c]
            // One text per section, its rows a line each: `dy` of -(rows - 1) / 2 em, then 1 em per row,
            // each row centred on its line (`alignment-baseline: central`).
            val first = measured[sectionRequest[c]]
            val half = if (first.lines.isEmpty()) 0.0 else (first.lines[0].ascent - first.lines[0].descent) / 2.0
            val top = y - (rows.size - 1) / 2.0 * m.font
            val text = if (rows.size == 1) {
                GanttText(requests[sectionRequest[c]], first, 10.0, top + half)
            } else {
                joined(rows, m.font, measured, sectionRequest[c], 10.0, top + half)
            }
            sectionLabels[c] = text
            sectionRows[c] = Box(0.0, y - categoryHeights[c] * gap / 2.0 - 2.0, w - m.rightPadding / 2.0, categoryHeights[c] * gap)
        }

        // drawToday.
        var today: DoubleArray? = null
        if (now != null && model.todayMarker != "off") {
            val x = scale.at(now) + m.leftPadding
            if (!x.isNaN() && x >= 0.0 && x <= w) today = doubleArrayOf(x, m.titleTopMargin, x, h - m.titleTopMargin)
        }

        // The title: centred at w / 2, its baseline at titleTopMargin.
        val title = if (titleText.isNullOrEmpty()) null else {
            val mm = measured[titleRequest]
            GanttText(requests[titleRequest], mm, w / 2.0 - mm.width / 2.0, m.titleTopMargin)
        }
        return GanttGeometry(
            w, sceneHeight, h, bands, excludes, gridTop, gridBottom, tickList, topTickList, bars, sectionLabels, sectionRows, today, title, 0.0,
            0.0, 0.0, false, 0, measure.fallback,
        )
    }

    /** A multi-line text from one measurement per row, one line each, `size` apart: the rows as one text op. */
    private fun joined(rows: List<String>, size: Double, measured: List<TextMeasurement>, first: Int, left: Double, firstBaseline: Double): GanttText {
        val text = StringBuilder()
        val lines = ArrayList<Line>()
        var width = 0.0
        val m0 = measured[first]
        val base0 = if (m0.lines.isEmpty()) 0.0 else m0.lines[0].baseline
        for (r in rows.indices) {
            if (r > 0) text.append('\n')
            val start = text.length
            text.append(rows[r])
            val mm = measured[first + r]
            val l = if (mm.lines.isEmpty()) null else mm.lines[0]
            lines.add(Line(start, text.length, mm.width, l?.ascent ?: 0.0, l?.descent ?: 0.0, base0 + r * size, l?.rtl ?: false))
            width = maxOf(width, mm.width)
        }
        val height = m0.height + (rows.size - 1) * size
        val request = TextRequest(text.toString(), size)
        return GanttText(request, TextMeasurement(width, height, lines, false), left, firstBaseline)
    }

    /** Mermaid's taskCompare on start times: an unset or invalid one compares equal to anything. */
    private fun compareStart(a: Double, b: Double): Int {
        if (a == GanttSchedule.UNSET || b == GanttSchedule.UNSET || a.isNaN() || b.isNaN()) return 0
        return if (a > b) 1 else if (a < b) -1 else 0
    }

    /**
     * getMaxIntersections: compact mode's rows, a task on the first row free when it starts; sets
     * [orders] and returns how many rows the section takes. A task without a start, whose chart Mermaid
     * does not draw, takes a row of its own below them.
     */
    private fun shareRows(members: List<Int>, starts: DoubleArray, ends: DoubleArray, orders: IntArray, offset: Int): Int {
        // Mermaid's timeline starts at -Infinity, which is this code's unset time: [used] tells a row
        // nothing is on yet, which takes any task, from one whose last task has no end, which takes none.
        val timeline = DoubleArray(members.size)
        var used = 0
        val sorted = IntArray(members.size) { members[it] }
        StableSort.mergeSort(sorted) { a, b ->
            val sa = starts[a]
            val sb = starts[b]
            val d = if (sa == GanttSchedule.UNSET || sb == GanttSchedule.UNSET) Double.NaN else sa - sb
            if (d.isNaN() || d == 0.0) orders[a] - orders[b] else if (d < 0.0) -1 else 1
        }
        for (k in sorted) {
            val s = starts[k]
            if (s == GanttSchedule.UNSET || s.isNaN()) continue
            var row = 0
            while (row < used) {
                // `element.startTime >= timeline[j]`: an unset end left there compares false.
                val end = timeline[row]
                if (!end.isNaN() && end != GanttSchedule.UNSET && s >= end) break
                row++
            }
            if (row == used) used++
            timeline[row] = ends[k]
            orders[k] = row + offset
        }
        for (k in members) {
            if (starts[k] != GanttSchedule.UNSET && !starts[k].isNaN()) continue
            orders[k] = used + offset
            used++
        }
        return used
    }

    /**
     * drawExcludeDays: each run of excluded days between the first start and the last end (none when
     * nothing is excluded or included, or the chart spans more than five years), as boxes. Each day is
     * charged to [work]; the runs end where it says stop.
     */
    private fun excludeRanges(
        model: GanttModel,
        order: IntArray,
        starts: DoubleArray,
        ends: DoubleArray,
        scale: Scale,
        left: Double,
        top: Double,
        height: Double,
        work: GanttWork,
    ): List<Box> {
        val out = ArrayList<Box>()
        if (model.excludes.isEmpty() && model.includes.isEmpty()) return out
        // `minTime === undefined || startTime < minTime`, over the tasks in drawing order: an unset
        // time is taken while nothing is, and given up for the next one.
        var minTime = GanttSchedule.UNSET
        var maxTime = GanttSchedule.UNSET
        for (k in order) {
            val s = starts[k]
            val e = ends[k]
            if (minTime == GanttSchedule.UNSET || (s != GanttSchedule.UNSET && s < minTime)) minTime = s
            if (maxTime == GanttSchedule.UNSET || (e != GanttSchedule.UNSET && e > maxTime)) maxTime = e
        }
        if (minTime == GanttSchedule.UNSET || maxTime == GanttSchedule.UNSET) return out
        if (minTime.isNaN() || maxTime.isNaN()) return out
        if (yearsBetween(minTime, maxTime) > 5.0) return out
        val days = GanttDayTest(model, MermaidLexing.jsTrim(model.dateFormat))
        var rangeStart = Double.NaN
        var rangeEnd = Double.NaN
        var d = minTime
        var guard = 0
        while (d <= maxTime && guard < 2200) {
            if (!work.charge(1L, days.textPerDay)) break
            val invalid = try {
                days.isInvalid(d)
            } catch (e: GanttDateError) {
                false
            }
            if (invalid) {
                if (rangeStart.isNaN()) rangeStart = d
                rangeEnd = d
            } else if (!rangeStart.isNaN()) {
                out.add(box(rangeStart, rangeEnd, scale, left, top, height))
                rangeStart = Double.NaN
            }
            d = GanttDates.add(d, 1.0, "d")
            guard++
        }
        return out
    }

    private fun box(start: Double, end: Double, scale: Scale, left: Double, top: Double, height: Double): Box {
        val x0 = scale.at(GanttDates.startOfDay(start))
        val x1 = scale.at(GanttDates.endOfDay(end))
        return Box(x0 + left, top, x1 - x0, height)
    }

    /** dayjs's `diff(…, 'year')`: whole years from [a] to [b], by moment's month difference. */
    private fun yearsBetween(a: Double, b: Double): Double {
        val months = monthDiff(b, a)
        val years = months / 12.0
        return if (years < 0.0) -kotlin.math.floor(-years) + 0.0 else kotlin.math.floor(years)
    }

    /** dayjs's (moment's) `monthDiff(a, b)`: months from [a] to [b], with a fraction. */
    private fun monthDiff(a: Double, b: Double): Double {
        if (GanttDates.dateOf(a) < GanttDates.dateOf(b)) return -monthDiff(b, a)
        val whole = (GanttDates.year(b) - GanttDates.year(a)) * 12.0 + (GanttDates.month(b) - GanttDates.month(a))
        val anchor = GanttDates.add(a, whole, "M")
        val c = b - anchor < 0.0
        val anchor2 = GanttDates.add(a, whole + (if (c) -1.0 else 1.0), "M")
        val r = -(whole + (b - anchor) / (if (c) anchor - anchor2 else anchor2 - anchor))
        return if (r.isNaN() || r == 0.0) 0.0 else r
    }

    /** Rounds of cutting a word for [breakLongWords], at most. */
    private const val BREAK_ROUNDS = 8

    /**
     * [requests] (measured as [measured]) with each word wider than [wrap] cut into pieces that fit, on
     * lines of their own (a forced break between them), and measured again. A word the measurer can
     * break itself (at a hyphen, between CJK characters) is left alone. A piece is cut by its share of
     * the word's width, and cut again while it is too wide; never inside a surrogate pair, before a
     * combining mark or a variation selector, or beside a zero-width joiner.
     */
    private fun breakLongWords(
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        wrap: Double,
        measure: GanttMeasure,
    ): Pair<List<TextRequest>, List<TextMeasurement>> {
        val over = ArrayList<Int>()
        for (i in requests.indices) if (measured[i].width > wrap) over.add(i)
        if (over.isEmpty()) return requests to measured
        // Each word (a run without spaces or line breaks) of those texts, measured at the wrap width.
        val wordOf = ArrayList<IntArray>() // request, start, end
        val wordRequests = ArrayList<TextRequest>()
        for (i in over) {
            val r = requests[i]
            var k = 0
            while (k < r.text.length) {
                if (r.text[k] == ' ' || r.text[k] == '\n') {
                    k++
                    continue
                }
                val start = k
                while (k < r.text.length && r.text[k] != ' ' && r.text[k] != '\n') k++
                wordOf.add(intArrayOf(i, start, k))
                wordRequests.add(TextRequest(r.text.substring(start, k), r.size, wrap, r.weight))
            }
        }
        val wordMeasured = measure.measure(wordRequests)
        // The pieces of each word, and their widths; a word that fits is one piece.
        val pieces = ArrayList<MutableList<String>>()
        val widths = ArrayList<MutableList<Double>>()
        for (w in wordRequests.indices) {
            pieces.add(mutableListOf(wordRequests[w].text))
            widths.add(mutableListOf(wordMeasured[w].width))
        }
        var round = 0
        while (round < BREAK_ROUNDS) {
            round++
            val cutRequests = ArrayList<TextRequest>()
            val cutAt = ArrayList<IntArray>() // word, piece
            for (w in pieces.indices) {
                val list = pieces[w]
                val next = ArrayList<String>()
                val nextWidths = ArrayList<Double>()
                var changed = false
                for (p in list.indices) {
                    val t = list[p]
                    val width = widths[w][p]
                    val cut = if (width > wrap && t.length > 1) cutPieces(t, maxOf(1, kotlin.math.floor(t.length * wrap / width).toInt())) else null
                    if (cut == null || cut.size < 2) {
                        next.add(t)
                        nextWidths.add(width)
                        continue
                    }
                    changed = true
                    for (c in cut) {
                        cutAt.add(intArrayOf(w, next.size))
                        cutRequests.add(TextRequest(c, wordRequests[w].size, wrap, wordRequests[w].weight))
                        next.add(c)
                        nextWidths.add(Double.NaN)
                    }
                }
                if (changed) {
                    pieces[w] = next
                    widths[w] = nextWidths
                }
            }
            if (cutRequests.isEmpty()) break
            val cutMeasured = measure.measure(cutRequests)
            for (j in cutAt.indices) widths[cutAt[j][0]][cutAt[j][1]] = cutMeasured[j].width
        }
        // The texts again, each cut word's pieces joined by forced breaks.
        val out = ArrayList(requests)
        val outMeasured = ArrayList(measured)
        val again = ArrayList<TextRequest>()
        var w = 0
        for (i in over) {
            val r = requests[i]
            val text = StringBuilder()
            var from = 0
            while (w < wordOf.size && wordOf[w][0] == i) {
                text.append(r.text, from, wordOf[w][1])
                text.append(pieces[w].joinToString("\n"))
                from = wordOf[w][2]
                w++
            }
            text.append(r.text, from, r.text.length)
            again.add(TextRequest(text.toString(), r.size, wrap, r.weight))
        }
        val againMeasured = measure.measure(again)
        for (j in over.indices) {
            out[over[j]] = again[j]
            outMeasured[over[j]] = againMeasured[j]
        }
        return out to outMeasured
    }

    /** [t] in pieces of about [per] UTF-16 units, each cut where [cuttable] allows; one piece when none does. */
    private fun cutPieces(t: String, per: Int): List<String> {
        val out = ArrayList<String>()
        var pos = 0
        while (pos < t.length) {
            val end = pos + per
            if (end >= t.length) {
                out.add(t.substring(pos))
                break
            }
            var k = end
            while (k > pos + 1 && !cuttable(t, k)) k--
            if (!cuttable(t, k)) {
                k = end + 1
                while (k < t.length && !cuttable(t, k)) k++
            }
            out.add(t.substring(pos, k))
            pos = k
        }
        return out
    }

    /** Whether [t] may be cut before unit [k] (0 < k < length): not inside a surrogate pair, before a mark or a selector, or beside a joiner. */
    private fun cuttable(t: String, k: Int): Boolean {
        val c = t[k]
        val p = t[k - 1]
        if (c in '\uDC00'..'\uDFFF' || p == '\u200D' || c == '\u200D') return false
        if (c in '\u0300'..'\u036F' || c in '\uFE00'..'\uFE0F' || c in '\u20D0'..'\u20FF') return false
        return true
    }

    /**
     * The pinned layout for a phone: a column of task names (with a row for each section's name) at the
     * left that the view keeps in sight while the timeline scrolls sideways, the time axis at the top
     * (kept in sight while the chart scrolls up), the timeline at up to [POINTS_PER_DAY] a day, and the
     * `vert` markers' labels under the rows. [floor] is the width class's floor.
     */
    fun pinned(
        model: GanttModel,
        schedule: GanttScheduleResult,
        measure: GanttMeasure,
        metrics: GanttMetrics,
        floor: Double,
        now: Double?,
    ): GanttGeometry {
        val m = metrics
        val tasks = model.tasks
        val n = tasks.size
        val starts = DoubleArray(n) { schedule.tasks.getOrNull(it)?.start ?: GanttSchedule.UNSET }
        val ends = DoubleArray(n) { schedule.tasks.getOrNull(it)?.end ?: GanttSchedule.UNSET }
        val renderEnds = DoubleArray(n) { schedule.tasks.getOrNull(it)?.renderEnd ?: Double.NaN }

        val sorted = categories(tasks)
        val categories = sorted.names
        val categoryOf = sorted.of
        val showSections = categories.size > 1 || (categories.size == 1 && categories[0].isNotEmpty())

        // The column: as wide as the widest name, but at most 40% of the width, or 96 points when that is less.
        val nameRequests = ArrayList<TextRequest>()
        for (k in 0 until n) if (!tasks[k].vert) nameRequests.add(TextRequest(MermaidLexing.jsTrim(tasks[k].label), m.font))
        val sectionRequests = ArrayList<TextRequest>()
        for (c in categories) sectionRequests.add(TextRequest(MermaidLexing.breakLines(c), m.font, Double.POSITIVE_INFINITY, 700))
        val natural = measure.measure(nameRequests + sectionRequests)
        var widest = 0.0
        for (mm in natural) widest = maxOf(widest, mm.width)
        val most = maxOf(96.0, 0.4 * floor)
        val column = minOf(widest + 2.0 * PAD, most)
        val wrap = column - 2.0 * PAD
        var wrapped = 0
        val names = ArrayList<TextMeasurement>(natural.size)
        val wrapRequests = ArrayList<TextRequest>()
        val wrapIndex = IntArray(natural.size) { -1 }
        for (i in natural.indices) {
            if (natural[i].width > wrap) {
                val r = if (i < nameRequests.size) nameRequests[i] else sectionRequests[i - nameRequests.size]
                wrapIndex[i] = wrapRequests.size
                wrapRequests.add(TextRequest(r.text, r.size, wrap, r.weight))
            }
        }
        // A word wider than the column is broken inside, so that no name runs out of the column over the bars.
        val broken = breakLongWords(wrapRequests, measure.measure(wrapRequests), wrap, measure)
        val rewrapped = broken.second
        for (i in natural.indices) {
            if (wrapIndex[i] >= 0) {
                names.add(rewrapped[wrapIndex[i]])
                if (i < nameRequests.size) wrapped++
            } else {
                names.add(natural[i])
            }
        }
        val allRequests = ArrayList<TextRequest>()
        for (i in natural.indices) {
            val r = if (i < nameRequests.size) nameRequests[i] else sectionRequests[i - nameRequests.size]
            allRequests.add(if (wrapIndex[i] >= 0) broken.first[wrapIndex[i]] else r)
        }

        // The timeline's span.
        val domainStart = minTime(starts)
        val domainEnd = maxTime(ends)
        val days = if (domainStart.isNaN() || domainEnd.isNaN()) 0.0 else (domainEnd - domainStart) / GanttDates.MS_PER_DAY
        val x0 = column + PAD
        val available = maxOf(floor - x0 - PAD, 120.0)
        val timeline = maxOf(available, minOf(days * POINTS_PER_DAY, MAX_TIMELINE))
        val scale = Scale(domainStart, domainEnd, timeline)

        // The axis, at the top: d3's ticks, one per 90 points or so.
        val format = axisFormat(model)
        val count = maxOf(2.0, minOf(kotlin.math.floor(timeline / 90.0), 50.0))
        val ticks = tickValues(model, domainStart, domainEnd, count, measure.work)
        val tickRequests = tickLabels(ticks, format, m.axisFont, measure.work)
        val titleText = shownTitle(model)
        val extra = ArrayList<TextRequest>()
        extra.addAll(tickRequests)
        val titleAt = extra.size
        if (!titleText.isNullOrEmpty()) extra.add(TextRequest(titleText, m.titleFont, maxOf(floor - 2.0 * PAD, 80.0)))
        val vertAt = extra.size
        val vertTasks = ArrayList<Int>()
        for (k in 0 until n) if (tasks[k].vert) {
            vertTasks.add(k)
            extra.add(TextRequest(MermaidLexing.jsTrim(tasks[k].label), m.font))
        }
        val extraMeasured = measure.measure(extra)

        var y = PAD
        val title = if (titleText.isNullOrEmpty()) null else {
            val mm = extraMeasured[titleAt]
            val t = GanttText(extra[titleAt], mm, PAD, y + (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline))
            y += mm.height + PAD
            t
        }
        val headerTop = y
        var axisHeight = 0.0
        for (i in ticks.indices) axisHeight = maxOf(axisHeight, extraMeasured[i].height)
        if (axisHeight == 0.0) axisHeight = m.axisFont * 1.25
        val headerBottom = headerTop + axisHeight + 2.0 * 4.0
        val tickList = ArrayList<GanttTick>()
        var lastRight = Double.NEGATIVE_INFINITY
        var lastLabel = ""
        for (i in ticks.indices) {
            if (i % TICKS_PER_CHECK == TICKS_PER_CHECK - 1 && !measure.work.flush()) throw GanttMeasure.Failed()
            val x = x0 + scale.at(ticks[i])
            val mm = extraMeasured[i]
            // A label that would run into the one before it, or only repeat it, is left out; its grid line stays.
            val text = tickRequests[i].text
            var label: GanttText? = null
            if (!(x - mm.width / 2.0 < lastRight + 6.0) && text != lastLabel && x - mm.width / 2.0 >= x0 - PAD) {
                label = GanttText(tickRequests[i], mm, x - mm.width / 2.0, headerTop + 4.0 + (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline))
                lastRight = x + mm.width / 2.0
                lastLabel = text
            }
            tickList.add(GanttTick(x, label))
        }

        // `vert` markers' labels: under the rows, on as many lines as keep them apart.
        val vertEnds = ArrayList<Double>()
        val vertCenter = DoubleArray(vertTasks.size) { Double.NaN }
        val vertRow = IntArray(vertTasks.size)
        for ((i, k) in vertTasks.withIndex()) {
            val mm = extraMeasured[vertAt + i]
            val vx = x0 + scale.at(starts[k])
            if (vx.isNaN()) continue
            val cx = maxOf(PAD + mm.width / 2.0, vx)
            var line = 0
            while (line < vertEnds.size && cx - mm.width / 2.0 < vertEnds[line] + 8.0) line++
            if (line == vertEnds.size) vertEnds.add(0.0)
            vertEnds[line] = cx + mm.width / 2.0
            vertCenter[i] = cx
            vertRow[i] = line
        }
        var width = x0 + timeline + PAD
        for (e in vertEnds) width = maxOf(width, e + PAD)
        for (t in tickList) t.label?.let { width = maxOf(width, it.left + it.measured.width + PAD) }
        title?.let { width = maxOf(width, it.left + it.measured.width + PAD) }
        // The bars reach this far, and a milestone's diamond half its diagonal past its date.
        for (k in 0 until n) {
            if (tasks[k].vert) continue
            val s = scale.at(starts[k])
            val e = scale.at(ends[k])
            val re = scale.at(if (renderEnds[k].isNaN()) ends[k] else renderEnds[k])
            val right = if (tasks[k].milestone) {
                x0 + s + 0.5 * (e - s) - 0.5 * m.barHeight + m.barHeight / 2.0 + 0.8 * m.barHeight * kotlin.math.sqrt(0.5)
            } else {
                x0 + s + (re - s)
            }
            if (!right.isNaN()) width = maxOf(width, right + PAD)
        }
        val width0 = width

        // The rows: a section's name on a row of its own, then its tasks, in source order.
        val rowsTop = headerBottom
        y = rowsTop
        val bands = ArrayList<GanttSectionBand>()
        val sectionLabels = ArrayList<GanttText?>()
        val sectionRows = ArrayList<Box>()
        for (c in categories.indices) {
            sectionLabels.add(null)
            sectionRows.add(Box(0.0, 0.0, 0.0, 0.0))
        }
        val bars = ArrayList<GanttBar>(n)
        val barOf = arrayOfNulls<GanttBar>(n)
        var nameIndex = 0
        var currentCategory = -1
        val nameOf = IntArray(n) { -1 }
        for (k in 0 until n) if (!tasks[k].vert) nameOf[k] = nameIndex++
        for (k in 0 until n) {
            val t = tasks[k]
            if (t.vert) continue
            val c = categoryOf[k]
            if (c != currentCategory) {
                currentCategory = c
                if (showSections && categories[c].isNotEmpty() && sectionLabels[c] == null) {
                    val mm = names[nameRequests.size + c]
                    val rowH = maxOf(m.barHeight + m.barGap, mm.height + 8.0)
                    sectionLabels[c] = GanttText(allRequests[nameRequests.size + c], mm, PAD, y + (rowH - mm.height) / 2.0 + (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline))
                    sectionRows[c] = Box(0.0, y, width0, rowH)
                    bands.add(GanttSectionBand(c, c % m.sectionStyles.toInt(), y, rowH, 0.0, width0))
                    y += rowH
                }
            }
            val mm = names[nameOf[k]]
            val rowH = maxOf(m.barHeight + m.barGap, mm.height + 6.0)
            bands.add(GanttSectionBand(c, c % m.sectionStyles.toInt(), y, rowH, 0.0, width0))
            val s = scale.at(starts[k])
            val e = scale.at(ends[k])
            val re = scale.at(if (renderEnds[k].isNaN()) ends[k] else renderEnds[k])
            val barY = y + (rowH - m.barHeight) / 2.0
            val x = if (t.milestone) x0 + s + 0.5 * (e - s) - 0.5 * m.barHeight else x0 + s
            val barWidth = if (t.milestone) m.barHeight else re - s
            val label = GanttText(allRequests[nameOf[k]], mm, PAD, y + (rowH - mm.height) / 2.0 + (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline))
            val bar = GanttBar(k, x, barY, barWidth, m.barHeight, t.milestone, false, label, 3, Box(0.0, y, width0, rowH))
            barOf[k] = bar
            y += rowH
        }
        val rowsBottom = if (y > rowsTop) y else rowsTop + m.barHeight + m.barGap

        // `vert` markers: a line across the rows, the label under them.
        val vertLine = m.font * 1.25 + 4.0
        for ((i, k) in vertTasks.withIndex()) {
            val mm = extraMeasured[vertAt + i]
            val vx = x0 + scale.at(starts[k])
            val label = if (vertCenter[i].isNaN()) null else GanttText(
                extra[vertAt + i], mm, vertCenter[i] - mm.width / 2.0,
                rowsBottom + 4.0 + vertRow[i] * vertLine + (if (mm.lines.isEmpty()) 0.0 else mm.lines[0].baseline),
            )
            barOf[k] = GanttBar(k, vx - 0.04 * m.barHeight, rowsTop, 0.08 * m.barHeight, rowsBottom - rowsTop, false, true, label, 0, null)
        }
        for (k in 0 until n) barOf[k]?.let { bars.add(it) }
        val height = rowsBottom + (if (vertEnds.isEmpty()) 0.0 else 4.0 + vertEnds.size * vertLine) + PAD

        val order = IntArray(n) { it }
        StableSort.mergeSort(order) { a, b -> compareStart(starts[a], starts[b]) }
        val excludes = excludeRanges(model, order, starts, ends, scale, x0, rowsTop, rowsBottom - rowsTop, measure.work)
        var today: DoubleArray? = null
        if (now != null && model.todayMarker != "off") {
            val x = scale.at(now) + x0
            if (!x.isNaN() && x >= x0 && x <= x0 + timeline) today = doubleArrayOf(x, headerBottom, x, rowsBottom)
        }
        return GanttGeometry(
            width, height, height, bands, excludes, headerBottom, rowsBottom, tickList, emptyList(), bars, sectionLabels, sectionRows, today, title,
            column, headerTop, headerBottom, true, wrapped, measure.fallback,
        )
    }
}
