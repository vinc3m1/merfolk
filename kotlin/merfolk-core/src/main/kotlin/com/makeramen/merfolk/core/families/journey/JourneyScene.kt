package com.makeramen.merfolk.core

// The user journey's layout and scene: internal. Port changes line by line to JourneyScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// As authored, the geometry is Mermaid 12.2.0's journey renderer (diagrams/user-journey/
// journeyRenderer.ts and svgDraw.js, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md) with its default `journey` settings: the actor legend at the left (names
// wrapped at 360 as its drawActorLegend wraps them, the left margin grown for a name wider than 75),
// each task a 150 × 50 box every 200 from the left margin at y 110, each run of tasks of one section
// under one section box at y 50, a dashed line down each task to 450 with a face on it at
// 300 + (5 − score) × 30, the people as dots along the box's top edge, the title at the left margin
// (baseline 25), the timeline arrow at y 200; everything 25 lower, as Mermaid's viewBox starts at −25.
// The `journey:` settings (JourneySettings, JourneyConfig.kt) change those numbers as the renderer
// reads them: the margins, the legend's wrapping width and text indent, the task boxes' size and
// spacing, the title's size and colour, and where the names go (`textPlacement`). The faces, the task
// lines' ends and the section boxes' top are the renderer's own numbers, which no setting changes.
// Colours are the redux themes' as Mermaid's styles apply them: `fillType<n>` for the boxes (n the run
// of sections, mod 7), `textColor` for texts, lines and the arrow; the actor colours, the face's
// cream and greys, and the box outlines are Mermaid's literal ones in both schemes.
//
// Adaptive, for a bounded width the authored layout does not fit at readable size: the tasks stacked
// as cards down the width (after obsidianmd/pele@3a2f075's verticalJourney, src/diagrams/journey/
// render.ts, MIT, Copyright (c) 2026 kepano), each with its face and score at the right and its people
// listed under it, a section's run under a section bar (Adaptations.STACK_TASKS).
//
// Faces: d3's arc for the mouth is an annular half ring; its half circles are drawn as two cubic
// Bézier quarter arcs each with the fixed constant 0.5522847498307936 (4/3 × (√2 − 1)), the same in
// both languages, where Mermaid's path has SVG arcs.

internal object JourneyScene {
    private const val SECTION_FILLS = 7

    /** Mermaid's viewBox starts 25 above its y 0: the scene's y is Mermaid's plus this. */
    private const val TOP = 25.0

    /** merfolk's canvas ends this far past the lowest and rightmost things drawn. */
    private const val CANVAS_PAD = 10.0
    private const val FACE_RADIUS = 15.0
    private const val KAPPA = 0.5522847498307936

    /** The size guess's average advance, in ems: a legend name's, and the bold title's. */
    private const val NAME_ADVANCE = 0.55
    private const val TITLE_ADVANCE = 0.6

    // The vertical (stacked) layout.
    private const val PAD = 8.0
    private const val CARD_PAD_X = 10.0
    private const val CARD_PAD_Y = 8.0
    private const val FACE_COLUMN = 44.0
    private const val CARD_GAP = 16.0
    private const val SMALL = 12.0
    private const val STACK_TITLE_SIZE = 20.0

    /** The theme tokens a journey scene adds to the palettes. */
    const val TEXT_COLOR = "textColor"

    fun fillType(n: Int): String = "fillType$n"

    private val ACTOR_COLOURS = arrayOf(
        Rgba(0x8f, 0xbc, 0x8f, 0xff), Rgba(0x7c, 0xfc, 0x00, 0xff), Rgba(0x00, 0xff, 0xff, 0xff),
        Rgba(0x20, 0xb2, 0xaa, 0xff), Rgba(0xb0, 0xe0, 0xe6, 0xff), Rgba(0xff, 0xff, 0xe0, 0xff),
    )
    private val GREY = ColorRef.Literal(Rgba(0x66, 0x66, 0x66, 0xff))
    private val FACE_FILL = ColorRef.Literal(Rgba(0xff, 0xf8, 0xdc, 0xff))
    private val FACE_STROKE = ColorRef.Literal(Rgba(0x99, 0x99, 0x99, 0xff))
    private val BLACK = ColorRef.Literal(Rgba(0x00, 0x00, 0x00, 0xff))

    /** [theme]'s palette for [dark] with the journey tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 1 + SECTION_FILLS)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT_COLOR, resolved.color(TEXT_COLOR) ?: Rgba(0, 0, 0, 0xff)))
        for (n in 0 until SECTION_FILLS) entries.add(PaletteEntry(fillType(n), resolved.color(fillType(n)) ?: Rgba(0xcc, 0xcc, 0xcc, 0xff)))
        return Palette(entries)
    }

    private class MeasurerFailed : RuntimeException()

    /** Measures one request at a time, or a batch, with [measurer]; throws [MeasurerFailed] when it fails. */
    private class Measure(private val measurer: TextMeasurer, private val control: Control) {
        fun all(requests: List<TextRequest>): List<TextMeasurement> {
            control.charge(requests.size.toLong())
            return Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        }

        fun one(request: TextRequest): TextMeasurement = all(listOf(request))[0]
    }

    fun scene(model: JourneyModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var fallback = false
        var built: Scene?
        try {
            built = build(model, Measure(measurer, control), theme, control, viewport, policy, false)
        } catch (e: MeasurerFailed) {
            fallback = true
            built = null
        }
        if (fallback && control.stopReason == null) {
            built = try {
                build(model, Measure(TestTextMeasurer(), control), theme, control, viewport, policy, true)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || built == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(built, emptyList())
    }

    private fun build(
        model: JourneyModel,
        measure: Measure,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        fallback: Boolean,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        val budget = viewport.budget(fontSize)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        // The authored layout first; stacked when it is wider than the width allows at readable size.
        val authored = authored(model, measure, fontSize, control) ?: return null
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        if (adaptive && authored.width > budget) {
            val stacked = stacked(model, measure, fontSize, viewport.widthClass.floor, control) ?: return null
            val fitScale = if (stacked.width > viewport.widthClass.floor) viewport.widthClass.floor / stacked.width else 1.0
            val report = AdaptationReport(
                listOf(Adaptations.STACK_TASKS), fallback, policy, widthClass, null, null, 0, stacked.width <= budget,
                fontSize * fitScale, 1, 2, AdaptationDecision.NONE,
            )
            return Scene(stacked.width, stacked.height, light, dark, stacked.ops, stacked.elements, report, accTitle(model), model.accDescr, source)
        }
        val fits = !viewport.widthClass.isBounded || authored.width <= budget
        val fitScale = if (viewport.widthClass.isBounded && authored.width > viewport.widthClass.floor) viewport.widthClass.floor / authored.width else 1.0
        val report = AdaptationReport(
            emptyList(), fallback, policy, widthClass, null, null, 0, fits, fontSize * fitScale, 1, 1, AdaptationDecision.NONE,
        )
        return Scene(authored.width, authored.height, light, dark, authored.ops, authored.elements, report, accTitle(model), model.accDescr, source)
    }

    private fun accTitle(model: JourneyModel): String? = model.accTitle ?: model.drawnTitle

    /**
     * The title as SVG text shows it: each run of spaces, tabs and line breaks one space, none at
     * either end; null when nothing is left. The model keeps the source's text.
     */
    private fun shownTitle(model: JourneyModel): String? {
        val title = model.drawnTitle ?: return null
        val b = StringBuilder(title.length)
        var space = false
        for (c in title) {
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                space = b.isNotEmpty()
                continue
            }
            if (space) b.append(' ')
            space = false
            b.append(c)
        }
        return if (b.isEmpty()) null else b.toString()
    }

    private class Built(val width: Double, val height: Double, val ops: List<DrawOp>, val elements: List<SceneElement>)

    /**
     * One run of consecutive tasks of one section, as Mermaid draws a section box over them. The tasks
     * are read after their section but have no `parent`: they hang below it, not inside it.
     */
    private class Run(val first: Int, val count: Int, val section: String, val number: Int)

    /** Mermaid's runs: a new one wherever a task's section differs from the one before's (the first compared with ""). */
    private fun runs(model: JourneyModel): List<Run> {
        val out = ArrayList<Run>()
        var last = ""
        var number = 0
        var i = 0
        val tasks = model.tasks
        while (i < tasks.size) {
            var end = i + 1
            while (end < tasks.size && tasks[end].section == tasks[i].section) end++
            if (tasks[i].section != last) {
                out.add(Run(i, end - i, tasks[i].section, number))
                number++
                last = tasks[i].section
            } else {
                // Tasks before the first section: no box, drawn with the first fill.
                out.add(Run(i, end - i, "", -1))
            }
            i = end
        }
        return out
    }

    /** The text drawn for [s]: Mermaid's legend replaces `<br>` with a space. */
    private fun legendText(s: String): String = LabelText.oneLine(MermaidLexing.breakLines(s))

    /**
     * drawActorLegend's lines for [person]: whole when it fits [maxWidth] (`maxLabelWidth`, 360), else
     * wrapped at spaces, long words cut with `-`.
     */
    private fun legendLines(person: String, measure: Measure, size: Double, maxWidth: Double): List<String> {
        if (measure.one(TextRequest(person, size)).width <= maxWidth) return listOf(person)
        val lines = ArrayList<String>()
        var current = ""
        for (word in person.split(' ')) {
            val test = if (current.isEmpty()) word else "$current $word"
            if (measure.one(TextRequest(test, size)).width > maxWidth) {
                if (current.isNotEmpty()) lines.add(current)
                current = word
                if (measure.one(TextRequest(word, size)).width > maxWidth) current = breakWord(word, measure, size, maxWidth, lines)
            } else {
                current = test
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    /**
     * drawActorLegend's cut of a [word] wider than [maxWidth], a character (scalar) at a time: a line
     * ends before the character that makes it, with `-` after it, wider than [maxWidth], and the next
     * starts with that character. Adds the full lines to [lines] and returns the last, unfinished one.
     *
     * Mermaid measures each longer prefix in turn, which is quadratic in a line of zero-width marks;
     * here each line's end is found by doubling the prefix until it is too wide, then halving the
     * step, so a line of n characters takes about 2 log2 n measurements. The same lines, since a
     * longer prefix is never narrower.
     */
    private fun breakWord(word: String, measure: Measure, size: Double, maxWidth: Double, lines: MutableList<String>): String {
        // The UTF-16 offset where each character starts, and the end.
        val bounds = IntArray(word.length + 1)
        var n = 0
        var k = 0
        while (k < word.length) {
            bounds[n++] = k
            k += if (Character.isHighSurrogate(word[k]) && k + 1 < word.length && Character.isLowSurrogate(word[k + 1])) 2 else 1
        }
        bounds[n] = word.length
        // Whether characters [start, end] with `-` after them are wider than maxWidth.
        fun over(start: Int, end: Int): Boolean = measure.one(TextRequest(word.substring(bounds[start], bounds[end + 1]) + "-", size)).width > maxWidth
        var start = 0
        // Mermaid tries the first character on its own; after a cut, the line already holds one.
        var from = 0
        while (true) {
            // The first end at or after [from] that is too wide, or n for none.
            var cut = n
            var fits = from - 1
            var step = 1
            var end = from
            while (end < n) {
                if (over(start, end)) {
                    cut = end
                    break
                }
                fits = end
                end = if (end + step < n) end + step else if (end < n - 1) n - 1 else n
                step *= 2
            }
            while (cut - fits > 1) {
                val mid = fits + (cut - fits) / 2
                if (over(start, mid)) cut = mid else fits = mid
            }
            if (cut == n) break
            lines.add(word.substring(bounds[start], bounds[cut]) + "-")
            start = cut
            from = cut + 1
        }
        return word.substring(bounds[start], bounds[n])
    }

    private fun authored(model: JourneyModel, measure: Measure, fontSize: Double, control: Control): Built? {
        val s = model.settings
        val ops = ArrayList<DrawOp>()
        val text = ColorRef.Token(TEXT_COLOR)
        val actors = model.actors
        val slots = actorSlots(actors)
        val nodeElements = ArrayList<SceneElement>()
        val actorBoxes = ArrayList<Box>()
        val clusterElements = ArrayList<SceneElement>()
        var right = 0.0
        var bottom = 0.0

        // The actor legend: a circle and the name (wrapped), each 20 lower, the name's text at 40 and
        // twice `boxTextMargin`; the left margin grows for a wide name.
        var maxWidth = 0.0
        var yPos = 60.0
        val legendGroups = ArrayList<DrawOp>()
        val order = legendOrder(actors)
        val nameX = 40.0 + s.boxTextMargin * 2.0
        for (a in order) {
            if (!control.charge(1)) return null
            val person = actors[a]
            val lines = legendLines(person, measure, fontSize, s.maxLabelWidth)
            val groupOps = ArrayList<DrawOp>()
            val cy = yPos + TOP
            groupOps.add(DrawOp.Ellipse(20.0, cy, 7.0, 7.0, ColorRef.Literal(ACTOR_COLOURS[a % ACTOR_COLOURS.size]), Stroke(BLACK, 1.0, emptyList())))
            val left = 13.0
            var top = cy - 7.0
            var r = 27.0
            var b = cy + 7.0
            for (k in lines.indices) {
                val req = TextRequest(legendText(lines[k]), fontSize)
                val m = measure.one(req)
                val baseline = yPos + 7.0 + k * 20.0 + TOP
                val firstBaseline = if (m.lines.isEmpty()) m.height else m.lines[0].baseline
                val op = SceneText.placed(req, m, nameX, baseline - firstBaseline, m.width, TextAlign.LEFT, text)
                groupOps.add(op)
                if (m.width > maxWidth && m.width > s.leftMargin - m.width) maxWidth = m.width
                if (op.box.x + op.box.width > r) r = op.box.x + op.box.width
                if (op.box.y < top) top = op.box.y
                if (op.box.y + op.box.height > b) b = op.box.y + op.box.height
            }
            actorBoxes.add(Box(left, top, r - left, b - top))
            legendGroups.add(DrawOp.Group("actor:$person", groupOps))
            if (r > right) right = r
            if (b > bottom) bottom = b
            yPos += if (lines.size * 20.0 > 20.0) lines.size * 20.0 else 20.0
        }
        ops.addAll(legendGroups)
        val leftMargin = s.leftMargin + maxWidth

        // The tasks, with each run's section box before its first task.
        val tasks = model.tasks
        val runs = runs(model)
        val taskY = s.height * 2.0 + s.diagramMarginY
        val lineBottom = 300.0 + 5.0 * 30.0
        // Each task's and section's name, as `textPlacement` places it: its requests, from labelAt[k] to
        // labelAt[k + 1] (the tasks in order, then each run with a section box).
        val labelRequests = ArrayList<TextRequest>()
        val labelAt = ArrayList<Int>(tasks.size + runs.size + 1)
        for (t in tasks) {
            labelAt.add(labelRequests.size)
            labelRequests.addAll(nameRequests(MermaidLexing.jsTrim(t.name), s.width, fontSize, s))
        }
        for (run in runs) {
            if (run.number < 0) continue
            labelAt.add(labelRequests.size)
            labelRequests.addAll(nameRequests(run.section, s.width * run.count + s.diagramMarginX * (run.count - 1), fontSize, s))
        }
        labelAt.add(labelRequests.size)
        val measured = measure.all(labelRequests)
        var readingOrder = 0
        var sectionAt = tasks.size
        for (run in runs) {
            if (!control.charge(run.count.toLong())) return null
            val num = if (run.number < 0) 0 else run.number % SECTION_FILLS
            val fill = ColorRef.Token(fillType(num))
            if (run.number >= 0) {
                val x = run.first * (s.taskMargin + s.width) + leftMargin
                // svgDraw's drawSection: the tasks' widths and `diagramMarginX` (not `taskMargin`) between them.
                val w = s.width * run.count + s.diagramMarginX * (run.count - 1)
                val box = Box(x, 50.0 + TOP, w, s.height)
                val id = "section:${run.number}"
                val groupOps = ArrayList<DrawOp>()
                groupOps.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(GREY, 1.0, emptyList())))
                groupOps.addAll(labelOps(labelRequests, measured, labelAt[sectionAt], labelAt[sectionAt + 1], box, s, text))
                sectionAt++
                ops.add(DrawOp.Group(id, groupOps))
                clusterElements.add(
                    SceneElement(id, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 3.0), null, "Section: ${run.section}", readingOrder++, null, tasks[run.first].range),
                )
                if (box.x + box.width > right) right = box.x + box.width
                if (box.y + box.height > bottom) bottom = box.y + box.height
            }
            for (i in run.first until run.first + run.count) {
                val t = tasks[i]
                val x = i * (s.taskMargin + s.width) + leftMargin
                val center = x + s.width / 2.0
                val groupOps = ArrayList<DrawOp>()
                groupOps.add(
                    DrawOp.Path(
                        listOf(PathCommand.MoveTo(center, taskY + TOP), PathCommand.LineTo(center, lineBottom + TOP)),
                        null, Stroke(text, 1.0, listOf(4.0, 2.0)),
                    ),
                )
                val face = face(center, faceY(t.score) + TOP, t.score, FACE_RADIUS, text)
                groupOps.addAll(face)
                val box = Box(x, taskY + TOP, s.width, s.height)
                groupOps.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(GREY, 1.0, emptyList())))
                var dotX = x + 14.0
                for (p in t.people) {
                    val a = slots[p] ?: 0
                    groupOps.add(DrawOp.Ellipse(dotX, box.y, 7.0, 7.0, ColorRef.Literal(ACTOR_COLOURS[a % ACTOR_COLOURS.size]), Stroke(BLACK, 1.0, emptyList())))
                    dotX += 10.0
                }
                groupOps.addAll(labelOps(labelRequests, measured, labelAt[i], labelAt[i + 1], box, s, text))
                ops.add(DrawOp.Group(t.elementId, groupOps))
                var b = lineBottom + TOP
                if (!t.score.isNaN()) {
                    val fy = faceY(t.score) + TOP + FACE_RADIUS + 1.0
                    if (fy > b) b = fy
                }
                if (box.y + box.height > b) b = box.y + box.height
                val top = box.y - 8.0
                val bounds = Box(x, top, s.width, b - top)
                nodeElements.add(SceneElement(t.elementId, ElementKind.NODE, bounds, HitShape.RoundedRect(box, 3.0), null, spoken(t), readingOrder++, null, t.range))
                if (b > bottom) bottom = b
                if (x + s.width > right) right = x + s.width
            }
        }
        // The legend is read after the tasks, in its own order.
        val actorElements = ArrayList<SceneElement>(actors.size)
        val ranges = actorRanges(model)
        for (slot in order.indices) {
            val a = order[slot]
            val box = actorBoxes[slot]
            actorElements.add(
                SceneElement("actor:${actors[a]}", ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, "Actor: ${actors[a]}", readingOrder++, null, ranges[actors[a]] ?: model.tasks[0].range),
            )
        }

        // The title at the left margin, baseline 25, `titleFontSize` (4ex: 28) and `titleColor`.
        val title = shownTitle(model)
        if (title != null) {
            val req = TextRequest(title, s.titleFontSize, Double.POSITIVE_INFINITY, 700)
            val m = measure.one(req)
            val firstBaseline = if (m.lines.isEmpty()) m.height else m.lines[0].baseline
            val op = SceneText.placed(req, m, leftMargin, 25.0 + TOP - firstBaseline, m.width, TextAlign.LEFT, titleColor(s))
            ops.add(op)
            if (op.box.x + op.box.width > right) right = op.box.x + op.box.width
            if (op.box.y + op.box.height > bottom) bottom = op.box.y + op.box.height
        }

        // The timeline: a 4-wide line at four task heights (200) with Mermaid's arrowhead marker
        // (M0,0 V4 L6,2 Z, its reference point 5, 2) drawn at the stroke's width. Its end is Mermaid's
        // width less the left margin: the last task's bounds (its x, `diagramMarginX` and `taskMargin`)
        // and `diagramMarginX` twice.
        val n = tasks.size
        val stopX = if (n > 0) (n - 1) * (s.taskMargin + s.width) + leftMargin + s.diagramMarginX + s.taskMargin else leftMargin
        val mermaidWidth = leftMargin + stopX + 2.0 * s.diagramMarginX
        val x1 = leftMargin
        val x2 = mermaidWidth - leftMargin - 4.0
        val y = s.height * 4.0 + TOP
        ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(x1, y), PathCommand.LineTo(x2, y)), null, Stroke(text, 4.0, emptyList())))
        ops.add(
            DrawOp.Path(
                listOf(
                    PathCommand.MoveTo(x2 - 20.0, y - 8.0), PathCommand.LineTo(x2 - 20.0, y + 8.0), PathCommand.LineTo(x2 + 4.0, y),
                    PathCommand.Close,
                ),
                text, null,
            ),
        )
        if (x2 + 4.0 > right) right = x2 + 4.0
        if (lineBottom + TOP > bottom) bottom = lineBottom + TOP
        if (y + 8.0 > bottom) bottom = y + 8.0

        val elements = ArrayList<SceneElement>(nodeElements.size + actorElements.size + clusterElements.size)
        elements.addAll(nodeElements)
        elements.addAll(actorElements)
        elements.addAll(clusterElements)
        return Built(right + CANVAS_PAD, bottom + CANVAS_PAD, ops, elements)
    }

    /** The title's colour: `titleColor` when the settings have one Mermaid's SVG reads, else the text colour. */
    private fun titleColor(s: JourneySettings): ColorRef {
        val c = s.titleColor ?: return ColorRef.Token(TEXT_COLOR)
        return ColorRef.Literal(c)
    }

    /**
     * The requests for a task's or section's name [text] in a box [width] wide, as [s]'s
     * `textPlacement` places it: `fo` (svgDraw's byFo, an HTML label) one wrapped at the width; `tspan`
     * (byTspan) one for each line between `<br>`s, at `taskFontSize`, unwrapped; `old` (byText) one
     * line as written, at the text size.
     */
    private fun nameRequests(text: String, width: Double, fontSize: Double, s: JourneySettings): List<TextRequest> {
        if (s.textPlacement == JourneySettings.OLD) return listOf(TextRequest(MermaidLexing.jsTrim(text), fontSize))
        if (s.textPlacement != JourneySettings.TSPAN) return listOf(TextRequest(text, fontSize, width))
        val broken = MermaidLexing.breakLines(text)
        val out = ArrayList<TextRequest>()
        var start = 0
        while (true) {
            val nl = broken.indexOf('\n', start)
            val end = if (nl < 0) broken.length else nl
            out.add(TextRequest(MermaidLexing.jsTrim(broken.substring(start, end)), s.taskFontSize))
            if (nl < 0) break
            start = nl + 1
        }
        return out
    }

    /**
     * The text ops of a name measured as [requests] from [from] to [to] ([nameRequests]) in [box]: `fo`
     * centred in the box ([middle]); `tspan` each line centred across, the lines `taskFontSize` apart
     * about the box's middle (each line's middle there, as `dominant-baseline: central` puts it; an
     * empty line keeps its place but draws nothing); `old` centred across with its baseline 5 below
     * the box's middle.
     */
    private fun labelOps(
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        from: Int,
        to: Int,
        box: Box,
        s: JourneySettings,
        color: ColorRef,
    ): List<DrawOp.Text> {
        val out = ArrayList<DrawOp.Text>(to - from)
        val cx = box.x + box.width / 2.0
        val cy = box.y + box.height / 2.0
        if (s.textPlacement == JourneySettings.TSPAN) {
            val lines = to - from
            for (k in from until to) {
                if (requests[k].text.isEmpty()) continue
                val m = measured[k]
                val mid = cy + (k - from) * s.taskFontSize - s.taskFontSize * (lines - 1) / 2.0
                out.add(SceneText.placed(requests[k], m, cx - m.width / 2.0, mid - m.height / 2.0, m.width, TextAlign.CENTER, color))
            }
        } else if (s.textPlacement == JourneySettings.OLD) {
            val m = measured[from]
            val firstBaseline = if (m.lines.isEmpty()) m.height else m.lines[0].baseline
            out.add(SceneText.placed(requests[from], m, cx - m.width / 2.0, cy + 5.0 - firstBaseline, m.width, TextAlign.CENTER, color))
        } else {
            out.add(middle(requests[from], measured[from], box, color))
        }
        return out
    }

    /** Each person's range: the first task that names them. One pass, so thousands of actors cost no more than their names. */
    private fun actorRanges(model: JourneyModel): HashMap<String, SourceRange> {
        val out = HashMap<String, SourceRange>() // lookup only, never iterated
        for (t in model.tasks) for (p in t.people) if (!out.containsKey(p)) out[p] = t.range
        return out
    }

    /**
     * The legend's order, as indices into the sorted [actors]: Mermaid colours the names in sorted order
     * but draws the legend in `Object.keys` order of an object keyed by them, where names that are
     * array indices (digits without a leading zero, below 2³² − 1) come first, by value, then the
     * others as inserted, sorted; `__proto__` is not among them ([inLegend]).
     */
    private fun legendOrder(actors: List<String>): IntArray {
        val indices = ArrayList<Int>()
        for (k in actors.indices) if (arrayIndex(actors[k]) >= 0L) indices.add(k)
        val byValue = indices.sortedBy { arrayIndex(actors[it]) }
        val out = ArrayList<Int>(actors.size)
        for (k in byValue) out.add(k)
        for (k in actors.indices) if (arrayIndex(actors[k]) < 0L && inLegend(actors[k])) out.add(k)
        return out.toIntArray()
    }

    /**
     * Whether the actor [name] has a row in the legend: all but `__proto__`. Mermaid's `actors[name] = {…}`
     * on a plain object sets the object's prototype for that name rather than a key, so `Object.keys`
     * leaves it out of the legend; its dots on the tasks keep its colour, from its place among the sorted names.
     */
    fun inLegend(name: String): Boolean = name != "__proto__"

    /** [name]'s value when JavaScript holds it as an array index (`0`, `7`, `10`; not `07`, `-1` or 2³² − 1), else −1. */
    private fun arrayIndex(name: String): Long {
        if (name.isEmpty() || name.length > 10 || (name.length > 1 && name[0] == '0')) return -1L
        var v = 0L
        for (c in name) {
            if (c < '0' || c > '9') return -1L
            v = v * 10L + (c - '0')
        }
        return if (v < 4294967295L) v else -1L
    }

    /** Each name's place in the sorted [actors] (distinct names): its colour slot. */
    private fun actorSlots(actors: List<String>): HashMap<String, Int> {
        val out = HashMap<String, Int>() // lookup only, never iterated
        for (k in actors.indices) out[actors[k]] = k
        return out
    }

    /** A face's centre: Mermaid's 300 + (5 − score) × 30, the score kept to 0 to 5 (where the line runs). */
    private fun faceY(score: Double): Double {
        var s = score
        if (s.isNaN()) s = 3.0
        if (s > 5.0) s = 5.0
        if (s < 0.0) s = 0.0
        return 300.0 + (5.0 - s) * 30.0
    }

    /** [measured] centred across [box] and in it from top to bottom (or from its top when taller), as Mermaid's table cell places it. */
    private fun middle(request: TextRequest, measured: TextMeasurement, box: Box, color: ColorRef): DrawOp.Text {
        var top = box.y + (box.height - measured.height) / 2.0
        if (top < box.y) top = box.y
        return SceneText.placed(request, measured, box.x + (box.width - measured.width) / 2.0, top, measured.width, TextAlign.CENTER, color)
    }

    /** How a task is read: its name, its score and its people. */
    private fun spoken(t: JourneyTask): String {
        val score = if (t.score.isNaN()) "no score" else "score " + JsNumber.string(t.score)
        val people = StringBuilder()
        for (p in t.people) {
            if (p.isEmpty()) continue
            people.append(if (people.isEmpty()) ", " else " and ").append(p)
        }
        return MermaidLexing.jsTrim(t.name) + ", " + score + people
    }

    /**
     * Mermaid's face at ([cx], [cy]) for [score], with radius [r] (15 as authored): a cream circle, two
     * eyes, and a smile (above 3), a frown (below 3) or a flat mouth. None for a score that is not a number.
     */
    private fun face(cx: Double, cy: Double, score: Double, r: Double, text: ColorRef): List<DrawOp> {
        if (score.isNaN()) return emptyList()
        val k = r / FACE_RADIUS
        val ops = ArrayList<DrawOp>()
        ops.add(DrawOp.Ellipse(cx, cy, r, r, FACE_FILL, Stroke(FACE_STROKE, 2.0 * k, emptyList())))
        val eye = r / 3.0
        ops.add(DrawOp.Ellipse(cx - eye, cy - eye, 1.5 * k, 1.5 * k, GREY, Stroke(GREY, 2.0 * k, emptyList())))
        ops.add(DrawOp.Ellipse(cx + eye, cy - eye, 1.5 * k, 1.5 * k, GREY, Stroke(GREY, 2.0 * k, emptyList())))
        val outer = r / 2.0
        val inner = r / 2.2
        if (score > 3.0) {
            ops.add(DrawOp.Path(halfRing(cx, cy + 2.0 * k, outer, inner, true), text, Stroke(GREY, k, emptyList())))
        } else if (score < 3.0) {
            ops.add(DrawOp.Path(halfRing(cx, cy + 7.0 * k, outer, inner, false), text, Stroke(GREY, k, emptyList())))
        } else {
            ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(cx - 5.0 * k, cy + 7.0 * k), PathCommand.LineTo(cx + 5.0 * k, cy + 7.0 * k)), null, Stroke(GREY, k, emptyList())))
        }
        return ops
    }

    /**
     * d3's arc from π/2 to 3π/2 ([lower], a smile: right, bottom, left) or from 3π/2 to 5π/2 (a frown:
     * left, top, right) with radii [outer] and [inner], about ([cx], [cy]): the outer half circle,
     * across to the inner one, back along it, closed. Each half circle is two quarter Béziers.
     */
    private fun halfRing(cx: Double, cy: Double, outer: Double, inner: Double, lower: Boolean): List<PathCommand> {
        val s = if (lower) 1.0 else -1.0
        val ko = KAPPA * outer
        val ki = KAPPA * inner
        val out = ArrayList<PathCommand>(8)
        if (lower) {
            out.add(PathCommand.MoveTo(cx + outer, cy))
            out.add(PathCommand.CubicTo(cx + outer, cy + s * ko, cx + ko, cy + s * outer, cx, cy + s * outer))
            out.add(PathCommand.CubicTo(cx - ko, cy + s * outer, cx - outer, cy + s * ko, cx - outer, cy))
            out.add(PathCommand.LineTo(cx - inner, cy))
            out.add(PathCommand.CubicTo(cx - inner, cy + s * ki, cx - ki, cy + s * inner, cx, cy + s * inner))
            out.add(PathCommand.CubicTo(cx + ki, cy + s * inner, cx + inner, cy + s * ki, cx + inner, cy))
        } else {
            out.add(PathCommand.MoveTo(cx - outer, cy))
            out.add(PathCommand.CubicTo(cx - outer, cy + s * ko, cx - ko, cy + s * outer, cx, cy + s * outer))
            out.add(PathCommand.CubicTo(cx + ko, cy + s * outer, cx + outer, cy + s * ko, cx + outer, cy))
            out.add(PathCommand.LineTo(cx + inner, cy))
            out.add(PathCommand.CubicTo(cx + inner, cy + s * ki, cx + ki, cy + s * inner, cx, cy + s * inner))
            out.add(PathCommand.CubicTo(cx - ki, cy + s * inner, cx - inner, cy + s * ki, cx - inner, cy))
        }
        out.add(PathCommand.Close)
        return out
    }

    /** The stacked layout for a narrow width: cards down the width class's [floor]. */
    private fun stacked(model: JourneyModel, measure: Measure, fontSize: Double, floor: Double, control: Control): Built? {
        val text = ColorRef.Token(TEXT_COLOR)
        val room = if (floor - 2.0 * PAD > 140.0) floor - 2.0 * PAD else 140.0
        val ops = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        val clusterElements = ArrayList<SceneElement>()
        var readingOrder = 0
        val slots = actorSlots(model.actors)
        var y = PAD
        val title = shownTitle(model)
        if (title != null) {
            val req = TextRequest(title, STACK_TITLE_SIZE, room, 700)
            val m = measure.one(req)
            ops.add(SceneText.placed(req, m, PAD, y, m.width, TextAlign.LEFT, titleColor(model.settings)))
            y += m.height + 12.0
        }
        val tasks = model.tasks
        val runs = runs(model)
        val scoreReq = ArrayList<TextRequest>()
        for (t in tasks) scoreReq.add(TextRequest(if (t.score.isNaN()) "–" else JsNumber.string(t.score), SMALL))
        val scores = measure.all(scoreReq)
        for (run in runs) {
            if (!control.charge(run.count.toLong())) return null
            val num = if (run.number < 0) 0 else run.number % SECTION_FILLS
            val fill = ColorRef.Token(fillType(num))
            if (run.number >= 0) {
                val req = TextRequest(run.section, fontSize, room - 2.0 * CARD_PAD_X, 700)
                val m = measure.one(req)
                val box = Box(PAD, y, room, m.height + 12.0)
                val id = "section:${run.number}"
                ops.add(DrawOp.Group(id, listOf(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(GREY, 1.0, emptyList())), middle(req, m, box, text))))
                clusterElements.add(SceneElement(id, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 3.0), null, "Section: ${run.section}", readingOrder++, null, tasks[run.first].range))
                y += box.height + 8.0
            }
            for (i in run.first until run.first + run.count) {
                val t = tasks[i]
                val labelReq = TextRequest(MermaidLexing.jsTrim(t.name), fontSize, room - 2.0 * CARD_PAD_X - FACE_COLUMN)
                val label = measure.one(labelReq)
                val names = ArrayList<TextRequest>()
                for (p in t.people) if (p.isNotEmpty()) names.add(TextRequest(p, SMALL, room - 2.0 * CARD_PAD_X - 20.0))
                val people = measure.all(names)
                val score = scores[i]
                val faceBlock = 2.0 * FACE_RADIUS + 4.0 + score.height
                val textH = if (label.height > faceBlock) label.height else faceBlock
                var rowsH = 0.0
                for (m in people) rowsH += (if (m.height > 16.0) m.height else 16.0) + 4.0
                val h = 2.0 * CARD_PAD_Y + textH + rowsH
                val box = Box(PAD, y, room, h)
                val groupOps = ArrayList<DrawOp>()
                groupOps.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(GREY, 1.0, emptyList())))
                groupOps.add(SceneText.placed(labelReq, label, PAD + CARD_PAD_X, y + CARD_PAD_Y, label.width, TextAlign.LEFT, text))
                val cx = PAD + room - CARD_PAD_X - FACE_COLUMN / 2.0
                val cy = y + CARD_PAD_Y + FACE_RADIUS
                groupOps.addAll(face(cx, cy, t.score, FACE_RADIUS, text))
                groupOps.add(SceneText.placed(scoreReq[i], score, cx - score.width / 2.0, cy + FACE_RADIUS + 4.0, score.width, TextAlign.CENTER, text))
                var py = y + CARD_PAD_Y + textH + 4.0
                var k = 0
                for (p in t.people) {
                    if (p.isEmpty()) continue
                    val m = people[k]
                    val ph = if (m.height > 16.0) m.height else 16.0
                    val a = slots[p] ?: 0
                    groupOps.add(DrawOp.Ellipse(PAD + CARD_PAD_X + 7.0, py + ph / 2.0, 7.0, 7.0, ColorRef.Literal(ACTOR_COLOURS[a % ACTOR_COLOURS.size]), Stroke(BLACK, 1.0, emptyList())))
                    groupOps.add(SceneText.placed(names[k], m, PAD + CARD_PAD_X + 20.0, py + (ph - m.height) / 2.0, m.width, TextAlign.LEFT, text))
                    py += ph + 4.0
                    k++
                }
                ops.add(DrawOp.Group(t.elementId, groupOps))
                nodeElements.add(SceneElement(t.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 3.0), null, spoken(t), readingOrder++, null, t.range))
                y += h
                if (i + 1 < tasks.size) {
                    // The timeline, from card to card.
                    ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(PAD + room / 2.0, y), PathCommand.LineTo(PAD + room / 2.0, y + CARD_GAP)), null, Stroke(text, 2.0, emptyList())))
                    y += CARD_GAP
                }
            }
        }
        val elements = ArrayList<SceneElement>(nodeElements.size + clusterElements.size)
        elements.addAll(nodeElements)
        elements.addAll(clusterElements)
        return Built(room + 2.0 * PAD, y + PAD, ops, elements)
    }

    /**
     * [EstimatedSize.of] for [model]: Mermaid's grid across (the left margin, a task's width and gap
     * each; 200 by default) to the end of the task or the timeline, whichever is further, and its
     * fixed height (or the boxes' and the timeline's, when the settings put them lower); the stacked
     * cards for a bounded width the grid does not fit.
     */
    fun estimate(model: JourneyModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val s = model.settings
        val n = model.tasks.size
        // The left margin grows for a legend name wider than half of it, and the title may reach past
        // the tasks: guessed at NAME_ADVANCE and TITLE_ADVANCE ems a UTF-16 unit, a name at most
        // `maxLabelWidth`.
        var maxName = 0.0
        for (a in model.actors) {
            if (!inLegend(a)) continue
            var w = a.length * 14.0 * NAME_ADVANCE
            if (w > s.maxLabelWidth) w = s.maxLabelWidth
            if (w > maxName && w > s.leftMargin - w) maxName = w
        }
        val leftMargin = s.leftMargin + maxName
        val lastEnd = if (s.width > 3.0 * s.diagramMarginX) s.width else 3.0 * s.diagramMarginX
        var width = leftMargin + (if (n > 0) (n - 1) * (s.taskMargin + s.width) + s.taskMargin + lastEnd else 2.0 * s.diagramMarginX) + CANVAS_PAD
        val title = shownTitle(model)
        if (title != null) {
            val reach = leftMargin + title.length * s.titleFontSize * TITLE_ADVANCE + CANVAS_PAD
            if (reach > width) width = reach
        }
        var legend = 0.0
        for (a in model.actors) if (inLegend(a)) legend += 20.0
        var lowest = 465.0
        if (legend + 60.0 > lowest) lowest = legend + 60.0
        if (s.height * 3.0 + s.diagramMarginY > lowest) lowest = s.height * 3.0 + s.diagramMarginY
        if (s.height * 4.0 + 8.0 > lowest) lowest = s.height * 4.0 + 8.0
        val height = TOP + lowest + CANVAS_PAD
        val budget = viewport.budget(14.0)
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && width > budget) {
            var h = 2.0 * PAD + (if (title != null) 36.0 else 0.0)
            var last = ""
            for (t in model.tasks) {
                if (t.section != last) {
                    h += 30.0
                    last = t.section
                }
                h += 2.0 * CARD_PAD_Y + 2.0 * FACE_RADIUS + 20.0 + t.people.size * 20.0 + CARD_GAP
            }
            return EstimatedSize(viewport.widthClass.floor, h)
        }
        return EstimatedSize(width, height)
    }
}
