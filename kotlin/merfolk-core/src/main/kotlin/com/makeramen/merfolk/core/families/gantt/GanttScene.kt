package com.makeramen.merfolk.core

// The Gantt chart scene: [GanttGeometry] drawn as Mermaid 12.2.0's ganttRenderer.js and gantt
// styles.js draw it under the redux themes (section bands at 20% opacity, task bars by state, labels
// inside or beside them, the time axis, excluded days, `vert` markers, the today line), in merfolk's
// draw ops, and the element table. Internal. Port changes line by line to GanttScene.swift.
// Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// ganttRenderer.js and styles.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.

internal object GanttScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    private const val EXCLUDE = "excludeBkgColor"
    private const val SECTION_BKG = "sectionBkgColor"
    private const val ALT_SECTION_BKG = "altSectionBkgColor"
    private const val SECTION_BKG_2 = "sectionBkgColor2"
    private const val TEXT = "textColor"
    private const val TODAY = "todayLineColor"
    private const val TASK_BKG = "taskBkgColor"
    private const val TASK_BORDER = "taskBorderColor"
    private const val TASK_TEXT = "taskTextColor"
    private const val TASK_TEXT_OUTSIDE = "taskTextOutsideColor"
    private const val TASK_TEXT_DARK = "taskTextDarkColor"
    private const val TASK_TEXT_CLICKABLE = "taskTextClickableColor"
    private const val ACTIVE_BKG = "activeTaskBkgColor"
    private const val ACTIVE_BORDER = "activeTaskBorderColor"
    private const val DONE_BKG = "doneTaskBkgColor"
    private const val DONE_BORDER = "doneTaskBorderColor"
    private const val CRIT_BKG = "critBkgColor"
    private const val CRIT_BORDER = "critBorderColor"
    private const val VERT = "vertLineColor"

    /** A section band's fill, slot 0 to 3: `.section0` to `.section3` at Mermaid's 20% opacity. */
    fun bandFill(slot: Int): String = "ganttSection[$slot]"

    /**
     * The grid lines and the axis text: `.grid .tick` at Mermaid's 80% opacity. d3 draws the lines in
     * `currentColor` (the page's text colour), which the `gridColor` of the tick's group does not reach,
     * so both are the theme's `textColor`.
     */
    const val GRID_LINE = "ganttGridLine"
    const val AXIS_TEXT = "ganttAxisText"

    private val TOKENS = arrayOf(
        EXCLUDE, SECTION_BKG, ALT_SECTION_BKG, SECTION_BKG_2, TEXT, TODAY, TASK_BKG, TASK_BORDER, TASK_TEXT, TASK_TEXT_OUTSIDE,
        TASK_TEXT_DARK, TASK_TEXT_CLICKABLE, ACTIVE_BKG, ACTIVE_BORDER, DONE_BKG, DONE_BORDER, CRIT_BKG, CRIT_BORDER, VERT,
    )

    /**
     * A chart Mermaid cannot draw, because its `getTasks()` throws (an invalid date, a first task with
     * no start, a task with more than three fields, excluded days without end): merfolk draws the
     * tasks it can place. A warning from [Merfolk.scene], with the scene.
     */
    val CANNOT_SCHEDULE: DiagnosticCode = DiagnosticCode.family("MF2521")

    val CODES: List<DiagnosticCode> get() = listOf(CANNOT_SCHEDULE)

    /** [theme]'s palette for [dark] with the Gantt tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 6)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        entries.addAll(derived(resolved))
        return Palette(entries)
    }

    private fun alpha(c: Rgba?, fraction: Double): Rgba {
        val base = c ?: Rgba(0, 0, 0, 0xff)
        val a = kotlin.math.floor(base.alpha * fraction + 0.5).toInt()
        return Rgba(base.red, base.green, base.blue, a)
    }

    /**
     * The tokens a Gantt scene derives from others in [resolved]: the section bands' fills and the
     * grid's colours, at Mermaid's opacities. [ResolvedColors.scenePalette] derives them again when a
     * view resolves host colours onto the scene's palette.
     */
    fun derived(resolved: ResolvedColors): List<PaletteEntry> {
        val out = ArrayList<PaletteEntry>(6)
        out.add(PaletteEntry(bandFill(0), alpha(resolved.color(SECTION_BKG), 0.2)))
        out.add(PaletteEntry(bandFill(1), alpha(resolved.color(ALT_SECTION_BKG), 0.2)))
        out.add(PaletteEntry(bandFill(2), alpha(resolved.color(SECTION_BKG_2), 0.2)))
        out.add(PaletteEntry(bandFill(3), alpha(resolved.color(ALT_SECTION_BKG), 0.2)))
        out.add(PaletteEntry(GRID_LINE, alpha(resolved.color(TEXT), 0.8)))
        out.add(PaletteEntry(AXIS_TEXT, alpha(resolved.color(TEXT), 0.8)))
        return out
    }

    private fun tok(name: String): ColorRef = ColorRef.Token(name)

    /** The clock when the host gives none: 1970-01-01T00:00 (no today line is drawn then). */
    private const val NO_CLOCK = 0.0

    /** [Merfolk.scene] for [model]. */
    fun scene(
        model: GanttModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        now: Double?,
    ): SceneResult {
        if (!control.charge(model.tasks.size.toLong() + 1)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val clock = now ?: NO_CLOCK
        // The schedule, its walks, the axis and the measuring are charged as they go (GanttWork).
        val work = GanttWork(control)
        val strict = GanttSchedule.schedule(model, clock, false, work)
        if (!work.flush()) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val schedule = if (strict.error == null) strict else GanttSchedule.schedule(model, clock, true, work)
        if (!work.flush()) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val diagnostics = ArrayList<Diagnostic>()
        if (strict.error != null) {
            val why = if (strict.error == GanttSchedule.TOO_MUCH_WORK) strict.error else "Mermaid cannot draw this Gantt chart (${strict.error})"
            diagnostics.add(
                Diagnostic(
                    CANNOT_SCHEDULE, Severity.WARNING,
                    "$why; merfolk draws the tasks it can place",
                    chartRange(model),
                ),
            )
        }
        val metrics = GanttMetrics(model, theme.metrics.fontSize)
        val pinned = policy == LayoutPolicy.ADAPTIVE && viewport.widthClass.isBounded && viewport.widthClass.floor < PINNED_BELOW
        val width = when {
            model.settings.useWidth != null -> model.settings.useWidth
            policy == LayoutPolicy.ADAPTIVE && viewport.widthClass.isBounded -> viewport.widthClass.floor
            else -> GanttLayout.DEFAULT_WIDTH
        }
        var geometry: GanttGeometry
        try {
            geometry = layout(model, schedule, GanttMeasure(measurer, false, work), metrics, pinned, width, viewport, now)
        } catch (e: GanttMeasure.Failed) {
            if (work.stopped) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            geometry = try {
                layout(model, schedule, GanttMeasure(TestTextMeasurer(), true, work), metrics, pinned, width, viewport, now)
            } catch (e: GanttMeasure.Failed) {
                if (work.stopped) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (!work.flush() || control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val budget = viewport.budget(theme.metrics.fontSize)
        val fits = !viewport.widthClass.isBounded || geometry.width <= budget
        val floor = viewport.widthClass.floor
        val fitScale = if (viewport.widthClass.isBounded && geometry.width > floor) floor / geometry.width else 1.0
        val report = AdaptationReport(
            if (geometry.pinned) listOf(Adaptations.PINNED_COLUMN) else emptyList(), geometry.fallback, policy,
            if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED, null, null, geometry.wrappedLabels, fits,
            theme.metrics.fontSize * fitScale, 1, 1, AdaptationDecision.NONE,
        )
        val scene = build(model, schedule, geometry, metrics, theme, report, control) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        if (!control.charge(model.tasks.size.toLong())) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, diagnostics)
    }

    /** Width classes below this get the pinned column (a phone, or a narrow pane). */
    const val PINNED_BELOW = 600.0

    private fun layout(
        model: GanttModel,
        schedule: GanttScheduleResult,
        measure: GanttMeasure,
        metrics: GanttMetrics,
        pinned: Boolean,
        width: Double,
        viewport: Viewport,
        now: Double?,
    ): GanttGeometry = if (pinned) {
        GanttLayout.pinned(model, schedule, measure, metrics, viewport.widthClass.floor, now)
    } else {
        GanttLayout.mermaid(model, schedule, measure, metrics, width, now)
    }

    /** The whole chart's range, for a diagnostic about all of it: from the first task to the last. */
    private fun chartRange(model: GanttModel): SourceRange {
        val first = model.tasks.firstOrNull()?.range ?: return SourceRange(0, 0, 1, 1, 1, 1)
        val last = model.tasks.last().range
        return SourceRange(first.start, last.end, first.startLine, first.startColumn, last.endLine, last.endColumn)
    }

    private fun text(t: GanttText, color: ColorRef): DrawOp.Text =
        SceneText.placed(t.request, t.measured, t.left, t.top, t.measured.width, TextAlign.LEFT, color)

    /** A label as Mermaid's classes paint it: bold when clickable, italic for a milestone. */
    private fun styled(t: GanttText, bold: Boolean, italic: Boolean): GanttText {
        if (!bold && !italic) return t
        val r = t.request
        val spans = if (italic) listOf(TextSpan(0, r.text.length, TextStyle(if (bold) 700 else r.weight, true))) else emptyList()
        return GanttText(TextRequest(r.text, r.size, r.maxWidth, if (bold) 700 else r.weight, spans, r.direction), t.measured, t.left, t.baseline)
    }

    /** Fill and stroke of a task, as styles.js's classes give them (`task0`, `active0`, `crit0`, `doneCrit0`, …). */
    private fun paint(task: GanttTask, slot: Int): Pair<ColorRef?, Stroke?> {
        if (slot >= 4) return ColorRef.Literal(Rgba(0, 0, 0, 0xff)) to null
        val fill: String
        var stroke: String
        if (task.active) {
            fill = ACTIVE_BKG
            stroke = if (task.crit) CRIT_BORDER else ACTIVE_BORDER
        } else if (task.done) {
            fill = DONE_BKG
            stroke = if (task.crit) CRIT_BORDER else DONE_BORDER
        } else if (task.crit) {
            fill = CRIT_BKG
            stroke = CRIT_BORDER
        } else {
            fill = TASK_BKG
            stroke = TASK_BORDER
        }
        if (task.vert) stroke = VERT
        return tok(fill) to Stroke(tok(stroke), 2.0, emptyList())
    }

    /** A label's colour by where it is (inside the bar or beside it) and the task's classes. */
    private fun labelColor(task: GanttTask, place: Int): String {
        val clickable = task.classes.contains("clickable")
        val outside = place != 0
        return when {
            clickable -> if (outside && task.done) TASK_TEXT_OUTSIDE else TASK_TEXT_CLICKABLE
            task.vert -> VERT
            !outside -> if (task.active || task.done) TASK_TEXT_DARK else TASK_TEXT
            else -> if (task.active) TASK_TEXT_DARK else TASK_TEXT_OUTSIDE
        }
    }

    /** The today line's stroke: Mermaid's `todayLineColor`, 2 wide, with the `todayMarker` style over it. */
    private fun todayStroke(marker: String, sources: SourceFilter): Stroke {
        var color: ColorRef = tok(TODAY)
        var width = 2.0
        var dash: List<Double> = emptyList()
        if (marker.isNotEmpty()) {
            val declarations = marker.split(',')
            val style = sources.style(ElementStyles.resolve(declarations))
            style.stroke?.let { color = ColorRef.Literal(it) }
            style.strokeWidth?.let { width = it }
            style.strokeDash?.let { dash = it }
            var opacity = 1.0
            // An opacity is paint: kept only with the source's colours.
            for (d in if (sources.keepsElementColors) declarations else emptyList()) {
                val at = d.indexOf(':')
                if (at <= 0) continue
                val property = MermaidLexing.jsTrim(d.substring(0, at)).asciiLower()
                if (property != "opacity" && property != "stroke-opacity") continue
                val v = GanttDates.jsToNumber(MermaidLexing.jsTrim(d.substring(at + 1)))
                if (!v.isNaN()) opacity *= if (v < 0.0) 0.0 else if (v > 1.0) 1.0 else v
            }
            if (opacity < 1.0) {
                val c = color
                color = if (c is ColorRef.Literal) ColorRef.Literal(alpha(c.color, opacity)) else ColorRef.Literal(Rgba(0xff, 0, 0, kotlin.math.floor(255.0 * opacity + 0.5).toInt()))
            }
        }
        return Stroke(color, width, dash)
    }

    /** Whether [t] is a midnight. */
    private fun midnight(t: Double): Boolean = t - GanttDates.dayOf(t) * GanttDates.MS_PER_DAY == 0.0

    /**
     * `YYYY-MM-DD`, with `HH:mm` (and seconds, milliseconds) when the time is not midnight, or when
     * [withTime]: how a date is read out.
     */
    private fun spoken(t: Double, withTime: Boolean = false): String {
        if (t == GanttSchedule.UNSET || t.isNaN()) return "?"
        if (midnight(t) && !withTime) return GanttDates.isoDate(t)
        val withSeconds = GanttDates.seconds(t) != 0 || GanttDates.milliseconds(t) != 0
        return GanttDates.isoDate(t) + " " + GanttDates.format(t, if (withSeconds) "HH:mm:ss" else "HH:mm")
    }

    private fun taskLabel(task: GanttTask, s: GanttScheduled?): String {
        val name = MermaidLexing.jsTrim(task.label)
        val parts = ArrayList<String>()
        if (task.milestone) parts.add("milestone")
        if (task.vert) parts.add("marker")
        if (task.active) parts.add("active")
        if (task.done) parts.add("done")
        if (task.crit) parts.add("critical")
        val start = s?.start ?: GanttSchedule.UNSET
        val end = if (s == null) GanttSchedule.UNSET else if (!s.renderEnd.isNaN()) s.renderEnd else s.end
        val scheduled = start != GanttSchedule.UNSET && !start.isNaN() && end != GanttSchedule.UNSET && !end.isNaN()
        val dates = when {
            !scheduled -> "not scheduled"
            task.milestone || task.vert -> spoken(start)
            // Mermaid's end is exclusive: a task of whole days is read out to its last day, not the day after.
            midnight(start) && midnight(end) && end > start -> {
                val last = end - GanttDates.MS_PER_DAY
                if (last == start) spoken(start) else spoken(start) + " to " + spoken(last)
            }
            else -> spoken(start) + " to " + spoken(end, !midnight(start))
        }
        val tags = if (parts.isEmpty()) "" else ", " + parts.joinToString(", ")
        return "$name$tags, $dates"
    }

    private fun union(a: Box, b: Box?): Box {
        if (b == null) return a
        val x0 = minOf(a.x, b.x)
        val y0 = minOf(a.y, b.y)
        val x1 = maxOf(a.x + a.width, b.x + b.width)
        val y1 = maxOf(a.y + a.height, b.y + b.height)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private fun finite(b: Box): Boolean = !b.x.isNaN() && !b.y.isNaN() && !b.width.isNaN() && !b.height.isNaN()

    private fun build(
        model: GanttModel,
        schedule: GanttScheduleResult,
        g: GanttGeometry,
        metrics: GanttMetrics,
        theme: Theme,
        report: AdaptationReport,
        control: Control,
    ): Scene? {
        val tasks = model.tasks
        val ops = ArrayList<DrawOp>()
        val columnOps = ArrayList<DrawOp>()
        val headerOps = ArrayList<DrawOp>()
        val sorted = GanttLayout.categories(tasks)
        val categories = sorted.names
        val categoryOf = sorted.of
        val sectionIds = ArrayList<String>(categories.size)
        for (c in categories.indices) sectionIds.add(sectionElementId(categories[c]))
        val slot = metrics.sectionStyles.toInt()

        // Section bands (Mermaid draws them after the excluded days and the grid; pinned, under everything).
        val bandOps = ArrayList<DrawOp>()
        val bandsBySection = Array(categories.size) { ArrayList<DrawOp>() }
        for (b in g.bands) {
            val fill: ColorRef = if (b.styleIndex < 4) tok(bandFill(b.styleIndex)) else ColorRef.Literal(Rgba(0, 0, 0, 51))
            val rect = DrawOp.Rect(b.x, b.y, b.width, b.height, 0.0, fill, null)
            bandsBySection[b.index].add(rect)
            if (g.pinned) columnOps.add(DrawOp.Rect(b.x, b.y, g.column, b.height, 0.0, fill, null))
        }
        for (c in categories.indices) {
            if (bandsBySection[c].isEmpty()) continue
            // Tasks before any `section` are in Mermaid's section '', which is no element: its bands are plain ops.
            if (categories[c].isEmpty()) bandOps.addAll(bandsBySection[c]) else bandOps.add(DrawOp.Group(sectionIds[c], bandsBySection[c]))
        }

        val excludeOps = ArrayList<DrawOp>()
        for (e in g.excludes) if (finite(e) && e.width > 0.0) excludeOps.add(DrawOp.Rect(e.x, e.y, e.width, e.height, 0.0, tok(EXCLUDE), null))

        val gridOps = ArrayList<DrawOp>()
        val gridStroke = Stroke(tok(GRID_LINE), 1.0, emptyList())
        for (t in g.ticks) {
            if (t.x.isNaN()) continue
            gridOps.add(DrawOp.Path(listOf(PathCommand.MoveTo(t.x, g.gridBottom), PathCommand.LineTo(t.x, g.gridTop)), null, gridStroke))
        }
        if (!g.pinned && metrics.topAxis) {
            for (t in g.topTicks) {
                if (t.x.isNaN()) continue
                gridOps.add(DrawOp.Path(listOf(PathCommand.MoveTo(t.x, metrics.topPadding), PathCommand.LineTo(t.x, g.chartHeight - metrics.gridLineStartPadding)), null, gridStroke))
            }
        }
        // The tick labels were measured and charged with the axis, each up to the label limit, and
        // there may be thousands: a check every [GanttLayout.TICKS_PER_CHECK] of them.
        val axisOps = ArrayList<DrawOp>()
        for ((i, t) in g.ticks.withIndex()) {
            if (i % GanttLayout.TICKS_PER_CHECK == GanttLayout.TICKS_PER_CHECK - 1 && !control.charge(0)) return null
            t.label?.let { if (!it.left.isNaN()) axisOps.add(text(it, tok(AXIS_TEXT))) }
        }
        for ((i, t) in g.topTicks.withIndex()) {
            if (i % GanttLayout.TICKS_PER_CHECK == GanttLayout.TICKS_PER_CHECK - 1 && !control.charge(0)) return null
            t.label?.let { if (!it.left.isNaN()) axisOps.add(text(it, tok(AXIS_TEXT))) }
        }
        if (g.pinned) {
            headerOps.add(DrawOp.Rect(0.0, g.headerTop, g.width, g.headerBottom - g.headerTop, 0.0, tok(Tokens.BACKGROUND), null))
            headerOps.addAll(axisOps)
            headerOps.add(DrawOp.Path(listOf(PathCommand.MoveTo(0.0, g.headerBottom), PathCommand.LineTo(g.width, g.headerBottom)), null, gridStroke))
        }

        // Bars, then their labels (Mermaid appends every rect, then every text).
        val barOps = Array(tasks.size) { ArrayList<DrawOp>() }
        val labelOps = Array(tasks.size) { ArrayList<DrawOp>() }
        val barBox = arrayOfNulls<Box>(tasks.size)
        val labelBox = arrayOfNulls<Box>(tasks.size)
        val drawOrder = ArrayList<Int>()
        for (bar in g.bars) {
            val k = bar.task
            val t = tasks[k]
            drawOrder.add(k)
            val category = if (t.vert) 0 else categoryOf[k]
            val (fill, stroke) = paint(t, if (category < 0) 0 else category % slot)
            if (!bar.x.isNaN() && !bar.width.isNaN()) {
                if (bar.vert) {
                    barOps[k].add(DrawOp.Rect(bar.x, bar.y, bar.width, bar.height, 0.0, fill, stroke))
                    barBox[k] = Box(bar.x, bar.y, bar.width, bar.height)
                } else if (bar.milestone) {
                    // `.milestone { transform: rotate(45deg) scale(0.8, 0.8) }` about the square's centre.
                    val cx = bar.x + bar.width / 2.0
                    val cy = bar.y + bar.height / 2.0
                    val r = 0.8 * bar.height * sqrt(0.5)
                    barOps[k].add(
                        DrawOp.Path(
                            listOf(
                                PathCommand.MoveTo(cx, cy - r), PathCommand.LineTo(cx + r, cy), PathCommand.LineTo(cx, cy + r),
                                PathCommand.LineTo(cx - r, cy), PathCommand.Close,
                            ),
                            fill, stroke,
                        ),
                    )
                    barBox[k] = Box(cx - r, cy - r, 2.0 * r, 2.0 * r)
                } else {
                    val w = if (bar.width < 0.0) 0.0 else bar.width
                    barOps[k].add(DrawOp.Rect(bar.x, bar.y, w, bar.height, 3.0, fill, stroke))
                    barBox[k] = Box(bar.x, bar.y, w, bar.height)
                }
            }
            val label = bar.label
            if (label != null && !label.left.isNaN()) {
                val clickable = t.classes.contains("clickable")
                val styledLabel = styled(label, clickable, t.milestone)
                val op = text(styledLabel, tok(if (g.pinned && !t.vert) TEXT else labelColor(t, bar.labelPlace)))
                labelOps[k].add(op)
                labelBox[k] = label.box
                if (g.pinned && !t.vert) columnOps.add(op)
            }
        }

        val sectionOps = ArrayList<DrawOp>()
        for (c in categories.indices) {
            val label = g.sectionLabels[c] ?: continue
            val op = text(label, tok(Tokens.TITLE_COLOR))
            if (categories[c].isEmpty()) continue
            sectionOps.add(DrawOp.Group(sectionIds[c], listOf(op)))
            if (g.pinned) columnOps.add(op)
        }

        val todayOps = ArrayList<DrawOp>()
        val today = g.today
        if (today != null) {
            todayOps.add(DrawOp.Path(listOf(PathCommand.MoveTo(today[0], today[1]), PathCommand.LineTo(today[2], today[3])), null, todayStroke(model.todayMarker, theme.sources)))
        }
        val titleOps = ArrayList<DrawOp>()
        g.title?.let { titleOps.add(text(it, tok(Tokens.TITLE_COLOR))) }

        if (g.pinned) {
            ops.addAll(bandOps)
            ops.addAll(excludeOps)
            ops.addAll(gridOps)
            for (k in drawOrder) if (barOps[k].isNotEmpty()) ops.add(DrawOp.Group(tasks[k].elementId, barOps[k]))
            ops.addAll(todayOps)
            for (k in drawOrder) if (labelOps[k].isNotEmpty()) ops.add(DrawOp.Group(tasks[k].elementId, labelOps[k]))
            ops.addAll(sectionOps)
            ops.addAll(headerOps)
            ops.addAll(titleOps)
            columnOps.add(DrawOp.Path(listOf(PathCommand.MoveTo(g.column, g.headerBottom), PathCommand.LineTo(g.column, g.gridBottom)), null, gridStroke))
            ops.add(columnOps[columnOps.size - 1])
        } else {
            ops.addAll(excludeOps)
            ops.addAll(gridOps)
            ops.addAll(axisOps)
            ops.addAll(bandOps)
            for (k in drawOrder) if (barOps[k].isNotEmpty()) ops.add(DrawOp.Group(tasks[k].elementId, barOps[k]))
            for (k in drawOrder) if (labelOps[k].isNotEmpty()) ops.add(DrawOp.Group(tasks[k].elementId, labelOps[k]))
            ops.addAll(sectionOps)
            ops.addAll(todayOps)
            ops.addAll(titleOps)
        }
        // The ops are put together from up to 20,000 tick labels and grid lines: a check once they are, and
        // another before the scene is made, so neither copying them nor freeing what they were made from
        // runs on for milliseconds without one; the tick labels' and grid lines' own lists, copied into the
        // ops, are let go between two checks (Swift frees them there).
        if (!control.charge(0)) return null
        gridOps.clear()
        axisOps.clear()
        if (!control.charge(0)) return null

        // The element table: tasks in model order, then sections; reading order by section, then markers.
        val elements = ArrayList<SceneElement>(tasks.size + categories.size)
        val readingKeys = ArrayList<Int>()
        val rowOf = HashMap<Int, Box>() // lookup only, never iterated
        for (bar in g.bars) bar.row?.let { rowOf[bar.task] = it }
        val firstTaskOfSection = IntArray(categories.size) { -1 }
        for (k in tasks.indices) {
            val t = tasks[k]
            if (!t.vert) {
                val c = categoryOf[k]
                if (firstTaskOfSection[c] < 0) firstTaskOfSection[c] = k
            }
        }
        for (k in tasks.indices) {
            val t = tasks[k]
            val s = schedule.tasks.getOrNull(k)
            val row = rowOf[k]
            var bounds = union(barBox[k] ?: labelBox[k] ?: Box(0.0, 0.0, 0.0, 0.0), labelBox[k])
            if (row != null) bounds = union(row, barBox[k])
            val click = t.click?.let { FlowClick(it.link, null, it.callback, it.callbackArgs) }
            val label = taskLabel(t, s)
            if (t.vert) {
                val b = barBox[k]
                val cx = if (b != null) b.x + b.width / 2.0 else bounds.x
                val hit = if (b != null) {
                    HitShape.Polyline(listOf(Point(cx, b.y), Point(cx, b.y + b.height)), 4.0)
                } else {
                    HitShape.RoundedRect(bounds, 0.0)
                }
                elements.add(SceneElement(t.elementId, ElementKind.EDGE, bounds, hit, labelBox[k], label, 0, null, t.range, click))
                readingKeys.add(2 * tasks.size + k)
            } else {
                val c = categoryOf[k]
                elements.add(
                    SceneElement(
                        t.elementId, ElementKind.NODE, bounds, HitShape.RoundedRect(bounds, if (row != null) 0.0 else 3.0), null, label, 0,
                        if (categories[c].isEmpty()) null else sectionIds[c], t.range, click,
                    ),
                )
                readingKeys.add(2 * k + 1)
            }
        }
        // Each section's bounds: its row, then its tasks' in task order.
        val sectionBounds = Array(categories.size) { g.sectionRows[it] }
        for (k in tasks.indices) {
            val c = categoryOf[k]
            if (c >= 0) sectionBounds[c] = union(sectionBounds[c], elements[k].bounds)
        }
        val firstSection = HashMap<String, Int>() // lookup only, never iterated
        for (i in model.sections.indices) if (!firstSection.containsKey(model.sections[i])) firstSection[model.sections[i]] = i
        for (c in categories.indices) {
            if (categories[c].isEmpty()) continue
            // Tapped on its own row; its bounds take in its tasks, which Mermaid can place away from that
            // row (bars go by task order, section bands by JavaScript's key order) and whose labels can
            // stand outside the band.
            val row = g.sectionRows[c]
            val b = sectionBounds[c]
            val name = MermaidLexing.jsTrim(LabelText.oneLine(MermaidLexing.breakLines(categories[c])))
            val index = firstSection[categories[c]] ?: -1
            val range = if (index >= 0) model.sectionRanges[index] else tasks[maxOf(firstTaskOfSection[c], 0)].range
            elements.add(
                SceneElement(
                    sectionIds[c], ElementKind.CLUSTER, b, HitShape.RoundedRect(row, 0.0), null, "Section $name", 0,
                    null, range,
                ),
            )
            readingKeys.add(2 * maxOf(firstTaskOfSection[c], 0))
        }
        val ordered = ordered(elements, readingKeys)

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val sticky = if (g.pinned && g.headerBottom > g.headerTop) StickyHeader(g.headerTop, g.headerBottom, headerOps) else null
        val corner = ArrayList<DrawOp>()
        if (sticky != null) {
            corner.add(DrawOp.Rect(0.0, g.headerTop, g.column, g.headerBottom - g.headerTop, 0.0, tok(Tokens.BACKGROUND), null))
            corner.add(DrawOp.Path(listOf(PathCommand.MoveTo(0.0, g.headerBottom), PathCommand.LineTo(g.column, g.headerBottom)), null, gridStroke))
        }
        val column = if (g.pinned) StickyColumn(0.0, g.column, columnOps, corner) else null
        val accTitle = model.accTitle?.ifEmpty { null } ?: model.diagramTitle?.let { MermaidLexing.jsTrim(it) }?.ifEmpty { null } ?: model.title
        if (!control.charge(0)) return null
        return Scene(g.width, g.height, light, dark, ops, ordered, report, accTitle, model.accDescr?.ifEmpty { null }, source, sticky, column)
    }

    /** The section's element id: `section:` and its name (Mermaid draws one title per name). */
    fun sectionElementId(name: String): String = "section:$name"

    /** The elements with their reading positions set from [keys] (ties in table order). */
    private fun ordered(elements: List<SceneElement>, keys: List<Int>): List<SceneElement> {
        val idx = ArrayList<Int>(elements.size)
        for (i in elements.indices) idx.add(i)
        val byReading = idx.sortedWith(Comparator { a, b -> if (keys[a] != keys[b]) keys[a].compareTo(keys[b]) else a.compareTo(b) })
        val reading = IntArray(elements.size)
        for (r in byReading.indices) reading[byReading[r]] = r
        val out = ArrayList<SceneElement>(elements.size)
        for (i in elements.indices) {
            val e = elements[i]
            out.add(SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, reading[i], e.parent, e.sourceRange, e.click, e.tooltip))
        }
        return out
    }

    /**
     * [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured.
     * Mermaid's rows (a bar and a gap each) and paddings, 1200 wide as authored; the pinned layout's
     * rows and a section row each for a bounded width below 600.
     */
    fun estimate(model: GanttModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val m = GanttMetrics(model, Theme.NEO_LITE.metrics.fontSize)
        var rows = 0
        for (t in model.tasks) if (!t.vert) rows++
        val sections = GanttLayout.categories(model.tasks).names
        val gap = m.barHeight + m.barGap
        val bounded = viewport.widthClass.isBounded
        if (policy == LayoutPolicy.ADAPTIVE && bounded && viewport.widthClass.floor < PINNED_BELOW) {
            var sectionRows = 0
            for (s in sections) if (s.isNotEmpty()) sectionRows++
            val title = if (GanttLayout.shownTitle(model) == null) 0.0 else m.titleFont * 1.25 + 8.0
            return EstimatedSize(viewport.widthClass.floor, 8.0 + title + m.axisFont * 1.25 + 8.0 + (rows + sectionRows) * gap + 8.0)
        }
        val width = model.settings.useWidth ?: if (policy == LayoutPolicy.ADAPTIVE && bounded) viewport.widthClass.floor else GanttLayout.DEFAULT_WIDTH
        var height = 2.0 * m.topPadding + rows * gap
        // A `vert` marker's label under its line, about a line's descent below its baseline.
        if (model.tasks.any { it.vert }) height = maxOf(height, m.gridLineStartPadding + rows * gap + m.barHeight * 2.0 + 20.0 * m.font / 11.0 + 0.25 * m.vertFont + 4.0)
        return EstimatedSize(width, height)
    }

    /** The element ids in the table's order: the tasks (`vert` markers too), then the sections (not Mermaid's section '' before any). */
    fun elementIds(model: GanttModel): List<String> {
        val ids = ArrayList<String>()
        for (t in model.tasks) ids.add(t.elementId)
        for (section in GanttLayout.categories(model.tasks).names) if (section.isNotEmpty()) ids.add(sectionElementId(section))
        return ids
    }

    private fun sqrt(x: Double): Double = kotlin.math.sqrt(x)
}
