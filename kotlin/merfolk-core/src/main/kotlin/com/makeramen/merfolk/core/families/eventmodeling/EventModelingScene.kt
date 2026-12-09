package com.makeramen.merfolk.core

import kotlin.math.floor

// The event modeling diagram's scene: internal. Port changes line by line to EventModelingScene.swift.
// Arithmetic and floor only (tools/check-float-ops.sh).
//
// The drawing is Mermaid 12.2.0's event modeling renderer (diagrams/eventmodeling/renderer.ts, with the
// sizes of db.ts's calculateTextProps and evolveFramePositioned; MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) on EventModelingLayout's placement:
// - Lanes are rectangles with corners of 3, filled `emSwimlaneBackgroundOdd` and outlined 1 wide in
//   `emSwimlaneBackgroundStroke`, their label in bold with its baseline 30 in and 30 down (wrapped
//   before the first box, at 210).
// - A box is its text plus 20 each way, between 80 and 450 wide and 80 and 750 tall, plus 10 each side;
//   corners of 3, filled and outlined 1 wide in its kind's colours. Its text is centred in the box less
//   10 each side: the name in bold, wrapped at 430, and below a blank line the frame's data, its lines
//   as written in the monospaced font, the block on the left of the text; data lines past the box's
//   height are not drawn (Mermaid's foreignObject clips them).
// - A relation is a line 1 wide in `emRelationStroke` between EventModelingLayout's anchors, with a
//   filled `emArrowhead` arrowhead 10 long and 7 wide, its tip on the line's end.
// - The canvas is the lanes with `eventmodeling.padding` (30) around them.
// Colours are tokens named after Mermaid's theme variables, so `themeVariables` set them: light, the
// default theme's (the renderer's fallbacks); dark, Mermaid's dark theme's, on merfolk's background.
// Text is `textColor`.
//
// Adaptive, for a bounded width where Mermaid's layout is not readable: the timeline is turned to run
// down (Adaptations.FLIP_DIRECTION, by FlipPolicy's rule): EventModelingLayout.turned, each lane a
// column as wide as the width class allows (at least 80), its label at the top, the text wrapped at
// the box, the margins 8.

internal object EventModelingScene {
    const val UI_FILL = "emUiFill"
    const val UI_STROKE = "emUiStroke"
    const val PROCESSOR_FILL = "emProcessorFill"
    const val PROCESSOR_STROKE = "emProcessorStroke"
    const val READ_MODEL_FILL = "emReadModelFill"
    const val READ_MODEL_STROKE = "emReadModelStroke"
    const val COMMAND_FILL = "emCommandFill"
    const val COMMAND_STROKE = "emCommandStroke"
    const val EVENT_FILL = "emEventFill"
    const val EVENT_STROKE = "emEventStroke"
    const val SWIMLANE_FILL = "emSwimlaneBackgroundOdd"
    const val SWIMLANE_STROKE = "emSwimlaneBackgroundStroke"
    const val ARROWHEAD = "emArrowhead"
    const val RELATION = "emRelationStroke"
    const val TEXT_COLOR = "textColor"

    private val TOKENS = arrayOf(
        UI_FILL, UI_STROKE, PROCESSOR_FILL, PROCESSOR_STROKE, READ_MODEL_FILL, READ_MODEL_STROKE, COMMAND_FILL, COMMAND_STROKE,
        EVENT_FILL, EVENT_STROKE, SWIMLANE_FILL, SWIMLANE_STROKE, ARROWHEAD, RELATION,
    )

    /** The default theme's values (theme-default.js), which are also the renderer's fallbacks; the last two are `lineColor`'s. */
    private val LIGHT = arrayOf(
        Rgba(0xff, 0xff, 0xff, 0xff), Rgba(0xdb, 0xda, 0xda, 0xff), Rgba(0xed, 0xb3, 0xf6, 0xff), Rgba(0xb8, 0x8c, 0xbf, 0xff),
        Rgba(0xd3, 0xf1, 0xa2, 0xff), Rgba(0xa3, 0xb7, 0x32, 0xff), Rgba(0xbc, 0xd6, 0xfe, 0xff), Rgba(0x67, 0x9a, 0xc3, 0xff),
        Rgba(0xff, 0xb7, 0x78, 0xff), Rgba(0xc1, 0x9a, 0x0f, 0xff), Rgba(0xfa, 0xfa, 0xfa, 0xff), Rgba(0xf0, 0xf0, 0xf0, 0xff),
    )

    /**
     * The dark theme's values (theme-dark.js), the fills to be lightened by 10 where [DARK_LIGHTEN] says;
     * the lanes are its background lightened by 5 and 12, the arrows `lineColor`.
     */
    private val DARK = arrayOf(
        Rgba(0x2d, 0x2d, 0x2d, 0xff), Rgba(0x55, 0x55, 0x55, 0xff), Rgba(0x5a, 0x3d, 0x5c, 0xff), Rgba(0x8a, 0x6d, 0x8c, 0xff),
        Rgba(0x3d, 0x5a, 0x2d, 0xff), Rgba(0x6d, 0x8c, 0x5c, 0xff), Rgba(0x2d, 0x3d, 0x5a, 0xff), Rgba(0x5c, 0x6d, 0x8c, 0xff),
        Rgba(0x5a, 0x45, 0x2d, 0xff), Rgba(0x8c, 0x75, 0x5c, 0xff),
    )
    private val DARK_LIGHTEN = booleanArrayOf(false, false, true, false, true, false, true, false, true, false)
    private val BLACK = Rgba(0, 0, 0, 0xff)
    private val DARK_BACKGROUND = Rgba(0x33, 0x33, 0x33, 0xff)

    private const val CORNER = 3.0
    private const val LABEL_X = 30.0
    private const val LABEL_BASELINE = 30.0
    private const val LABEL_WIDTH = EventModelingLayout.CONTENT_START_X - LABEL_X - 10.0
    private const val ARROW_LENGTH = 10.0
    private const val ARROW_HALF_WIDTH = 3.5

    // The turned layout's own sizes.
    private const val TURNED_MARGIN = 8.0
    private const val TURNED_TEXT_PADDING = 6.0
    private const val TURNED_HEADER_PADDING = 8.0
    private const val TURNED_MIN_HEIGHT = 40.0
    private const val MIN_COLUMN = 80.0
    private const val MAX_COLUMN = EventModelingLayout.BOX_MAX_WIDTH + 2.0 * EventModelingLayout.BOX_PADDING + 2.0 * EventModelingLayout.TURNED_COLUMN_PADDING

    private fun lighten(c: Rgba, amount: Double): Rgba =
        ThemeColor.lighten(ThemeColor.rgba(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble(), c.alpha / 255.0), amount).toRgba()

    /**
     * The event modeling tokens, from [resolved]: a theme variable's colour where the source (or host)
     * sets one; else, light, the default theme's values and `lineColor` for the arrows; dark, the dark
     * theme's, its lanes lightened from `background`. [ResolvedColors.scenePalette] derives them again
     * when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val line = resolved.color(Tokens.LINE_COLOR) ?: BLACK
        val background = resolved.color(Tokens.BACKGROUND) ?: DARK_BACKGROUND
        val out = ArrayList<PaletteEntry>(TOKENS.size)
        for (k in TOKENS.indices) {
            val set = resolved.color(TOKENS[k])
            val fallback = when {
                k >= 12 -> line
                !dark -> LIGHT[k]
                k == 10 -> lighten(background, 5.0)
                k == 11 -> lighten(background, 12.0)
                DARK_LIGHTEN[k] -> lighten(DARK[k], 10.0)
                else -> DARK[k]
            }
            out.add(PaletteEntry(TOKENS[k], set ?: fallback))
        }
        return out
    }

    /** [theme]'s palette for [dark] with the text colour and the event modeling tokens added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 1)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT_COLOR, resolved.color(TEXT_COLOR) ?: BLACK))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    private fun fillToken(kind: Int): String = when (kind) {
        EventModelingLayout.UI -> UI_FILL
        EventModelingLayout.PROCESSOR -> PROCESSOR_FILL
        EventModelingLayout.READ_MODEL -> READ_MODEL_FILL
        EventModelingLayout.COMMAND -> COMMAND_FILL
        else -> EVENT_FILL
    }

    private fun strokeToken(kind: Int): String = when (kind) {
        EventModelingLayout.UI -> UI_STROKE
        EventModelingLayout.PROCESSOR -> PROCESSOR_STROKE
        EventModelingLayout.READ_MODEL -> READ_MODEL_STROKE
        EventModelingLayout.COMMAND -> COMMAND_STROKE
        else -> EVENT_STROKE
    }

    /** What a kind is read as. */
    private fun kindWord(kind: Int): String = when (kind) {
        EventModelingLayout.UI -> "UI"
        EventModelingLayout.PROCESSOR -> "Processor"
        EventModelingLayout.READ_MODEL -> "Read model"
        EventModelingLayout.COMMAND -> "Command"
        else -> "Event"
    }

    // ---- The text a box shows ----

    /**
     * The data a frame shows, or null: the referenced data block's lines (the first block of that name),
     * else its inline value's text, as Mermaid prefers the reference when the block exists.
     */
    fun dataText(model: EventModelingModel, frame: EventModelingFrame): String? {
        val ref = frame.dataReference
        if (ref != null) {
            for (d in model.data) {
                if (d.name == ref) return nonEmpty(blockText(d.block))
            }
        }
        val inline = frame.dataInline ?: return null
        return nonEmpty(inlineText(inline))
    }

    private fun nonEmpty(s: String): String? = if (s.isEmpty()) null else s

    /** An inline value's text: what is between its delimiters (`{…}`, `"…"`, `'…'`), trimmed. */
    fun inlineText(value: String): String {
        if (value.length < 2) return ""
        return MermaidLexing.jsTrim(value.substring(1, value.length - 1))
    }

    /**
     * A block's text: its lines between the opening line and the closing `}`, without their common
     * indentation (spaces and tabs) and without blank lines at either end.
     */
    fun blockText(block: String): String {
        val open = block.indexOf('\n')
        val close = block.lastIndexOf("\n}")
        if (open < 0 || close <= open) return ""
        val lines = block.substring(open + 1, close).split('\n')
        var first = 0
        while (first < lines.size && isBlank(lines[first])) first++
        var last = lines.size - 1
        while (last >= first && isBlank(lines[last])) last--
        if (first > last) return ""
        var indent = Int.MAX_VALUE
        for (k in first..last) {
            val line = lines[k]
            if (isBlank(line)) continue
            var i = 0
            while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
            if (i < indent) indent = i
        }
        val b = StringBuilder()
        for (k in first..last) {
            if (k > first) b.append('\n')
            val line = lines[k]
            b.append(if (line.length >= indent) line.substring(indent) else "")
        }
        return b.toString()
    }

    private fun isBlank(s: String): Boolean {
        for (c in s) if (c != ' ' && c != '\t') return false
        return true
    }

    // ---- Scene ----

    private class MeasurerFailed : RuntimeException()

    /** One layout's measured texts: per lane its label, per frame its name and its data (-1 for none). */
    private class Texts(val requests: List<TextRequest>, val measured: List<TextMeasurement>, val label: IntArray, val name: IntArray, val data: IntArray)

    /** A laid-out diagram: its texts, placement, box text inset and margin, and whether it is turned. */
    private class Drawn(val texts: Texts, val placement: EventModelingLayout.Placement, val inset: Double, val margin: Double, val turned: Boolean, val gap: Double)

    fun scene(
        model: EventModelingModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        var scene: Scene?
        try {
            scene = build(model, measurer, false, theme, control, viewport, policy, prior)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, TestTextMeasurer(), true, theme, control, viewport, policy, prior)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /**
     * The text requests for [model] wrapped at [textWidth] (lane labels at [labelWidth]), measured. A
     * text wider than its width all the same (a word longer than it) is measured again with its words
     * broken as Mermaid's wrapLabel breaks them, a font size narrower: a broken word ends past the wrap
     * width by up to a character and a hyphen, and so stays within the width.
     */
    private fun measure(model: EventModelingModel, s: EventModelingLayout.Structure, measurer: TextMeasurer, fontSize: Double, labelWidth: Double, textWidth: Double): Texts {
        val requests = ArrayList<TextRequest>(s.lanes + model.frames.size * 2)
        val label = IntArray(s.lanes)
        for (k in 0 until s.lanes) {
            label[k] = requests.size
            requests.add(TextRequest(s.laneLabel[k], fontSize, labelWidth, 700))
        }
        val name = IntArray(model.frames.size)
        val data = IntArray(model.frames.size)
        for (i in model.frames.indices) {
            val f = model.frames[i]
            name[i] = requests.size
            requests.add(TextRequest(EventModelingLayout.displayName(f.identifier), fontSize, textWidth, 700))
            val d = dataText(model, f)
            if (d == null) {
                data[i] = -1
                continue
            }
            val cut = LabelLength.cut(d)
            data[i] = requests.size
            requests.add(TextRequest(cut, fontSize, textWidth, 400, monospace(cut)))
        }
        val measured = ArrayList(Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed())
        val again = ArrayList<Int>()
        for (k in requests.indices) if (measured[k].width > requests[k].maxWidth) again.add(k)
        if (again.isNotEmpty()) {
            val broken = ArrayList<TextRequest>(again.size)
            for (k in again) {
                val r = requests[k]
                broken.add(TextRequest(r.text, r.size, r.maxWidth - fontSize, r.weight, r.spans, breakWords = true))
            }
            val remeasured = Planner.measureOnce(measurer, broken) ?: throw MeasurerFailed()
            for (j in again.indices) {
                requests[again[j]] = broken[j]
                measured[again[j]] = remeasured[j]
            }
        }
        return Texts(requests, measured, label, name, data)
    }

    /** One span of the monospaced font over [text]. */
    private fun monospace(text: String): List<TextSpan> = listOf(TextSpan(0, text.length, TextStyle(400, false, FontRole.MONOSPACE)))

    /** A frame's text block: its width and height (name, then a blank line and its data). */
    private fun contentWidth(t: Texts, i: Int): Double {
        val nameWidth = t.measured[t.name[i]].width
        if (t.data[i] < 0) return nameWidth
        val dataWidth = t.measured[t.data[i]].width
        return if (dataWidth > nameWidth) dataWidth else nameWidth
    }

    private fun contentHeight(t: Texts, i: Int, gap: Double): Double {
        val nameHeight = t.measured[t.name[i]].height
        if (t.data[i] < 0) return nameHeight
        return nameHeight + gap + t.measured[t.data[i]].height
    }

    private fun clamp(v: Double, min: Double, max: Double): Double = if (v < min) min else if (v > max) max else v

    /** Mermaid's layout: boxes sized from their text as Mermaid sizes them. */
    private fun authored(model: EventModelingModel, s: EventModelingLayout.Structure, measurer: TextMeasurer, fontSize: Double): Drawn {
        val t = measure(model, s, measurer, fontSize, LABEL_WIDTH, EventModelingLayout.TEXT_MAX_WIDTH)
        val n = model.frames.size
        val w = DoubleArray(n)
        val h = DoubleArray(n)
        val pad = EventModelingLayout.BOX_TEXT_PADDING
        val box = EventModelingLayout.BOX_PADDING
        for (i in 0 until n) {
            w[i] = clamp(contentWidth(t, i) + 2.0 * pad, EventModelingLayout.BOX_MIN_WIDTH, EventModelingLayout.BOX_MAX_WIDTH) + 2.0 * box
            h[i] = clamp(contentHeight(t, i, fontSize) + 2.0 * pad, EventModelingLayout.BOX_MIN_HEIGHT, EventModelingLayout.BOX_MAX_HEIGHT) + 2.0 * box
        }
        return Drawn(t, EventModelingLayout.authored(s, w, h), box, model.padding, false, fontSize)
    }

    /** The column width of the turned layout for [lanes] lanes at [floor]: what the width allows, from 80 to Mermaid's widest box. */
    private fun columnWidth(lanes: Int, floorWidth: Double): Double {
        val n = if (lanes < 1) 1 else lanes
        val room = floorWidth - 2.0 * TURNED_MARGIN - (n - 1).toDouble() * EventModelingLayout.TURNED_GAP
        return clamp(floor(room / n.toDouble()), MIN_COLUMN, MAX_COLUMN)
    }

    /** merfolk's timeline running down, for [floorWidth]. */
    private fun turned(model: EventModelingModel, s: EventModelingLayout.Structure, measurer: TextMeasurer, fontSize: Double, floorWidth: Double): Drawn {
        val column = columnWidth(s.lanes, floorWidth)
        val boxWidth = column - 2.0 * EventModelingLayout.TURNED_COLUMN_PADDING
        val t = measure(model, s, measurer, fontSize, boxWidth, boxWidth - 2.0 * TURNED_TEXT_PADDING)
        var header = 0.0
        for (k in 0 until s.lanes) {
            val lh = t.measured[t.label[k]].height + 2.0 * TURNED_HEADER_PADDING
            if (lh > header) header = lh
        }
        val n = model.frames.size
        val h = DoubleArray(n)
        val maxHeight = EventModelingLayout.BOX_MAX_HEIGHT + 2.0 * EventModelingLayout.BOX_PADDING
        for (i in 0 until n) h[i] = clamp(contentHeight(t, i, fontSize) + 2.0 * TURNED_TEXT_PADDING, TURNED_MIN_HEIGHT, maxHeight)
        return Drawn(t, EventModelingLayout.turned(s, column, header, h), TURNED_TEXT_PADDING, TURNED_MARGIN, true, fontSize)
    }

    private fun build(
        model: EventModelingModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        val s = EventModelingLayout.structure(model)
        if (!control.charge(model.frames.size.toLong() * 2 + s.relations.toLong() + s.lanes.toLong() + 1)) return null
        val budget = viewport.budget(fontSize)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val flip = FlipPolicy.of(adaptive && EventModelingFamily.canFlip(model), budget, viewport.streaming, prior)
        var layouts = 1
        var d: Drawn
        if (flip.holds) {
            d = turned(model, s, measurer, fontSize, viewport.widthClass.floor)
        } else {
            d = authored(model, s, measurer, fontSize)
            if (flip.tries(width(d))) {
                val other = turned(model, s, measurer, fontSize, viewport.widthClass.floor)
                layouts++
                if (flip.narrower(width(other), width(d))) d = other
            }
        }
        if (!control.charge(0)) return null
        val p = d.placement
        val t = d.texts
        val ox = d.margin
        val oy = d.margin
        val textColor = ColorRef.Token(TEXT_COLOR)

        // Lanes.
        val laneOps = ArrayList<DrawOp>(s.lanes)
        val laneElements = ArrayList<SceneElement>(s.lanes)
        val laneFrames = IntArray(s.lanes)
        val laneFirst = IntArray(s.lanes) { -1 }
        for (i in model.frames.indices) {
            val k = s.laneOf[i]
            laneFrames[k]++
            if (laneFirst[k] < 0) laneFirst[k] = i
        }
        val laneStroke = Stroke(ColorRef.Token(SWIMLANE_STROKE), 1.0, emptyList())
        for (k in 0 until s.lanes) {
            val box = Box(ox + p.laneX[k], oy + p.laneY[k], p.laneWidth[k], p.laneHeight[k])
            val m = t.measured[t.label[k]]
            val label = if (d.turned) {
                SceneText.placed(t.requests[t.label[k]], m, box.x + box.width / 2.0 - m.width / 2.0, box.y + TURNED_HEADER_PADDING, m.width, TextAlign.CENTER, textColor)
            } else {
                SceneText.placed(t.requests[t.label[k]], m, box.x + LABEL_X, box.y + LABEL_BASELINE - firstBaseline(m), m.width, TextAlign.LEFT, textColor)
            }
            val id = laneId(s, k)
            laneOps.add(DrawOp.Group(id, listOf(DrawOp.Rect(box.x, box.y, box.width, box.height, CORNER, ColorRef.Token(SWIMLANE_FILL), laneStroke), label)))
            val count = laneFrames[k]
            val spoken = s.laneLabel[k] + " swimlane, " + count + (if (count == 1) " frame" else " frames")
            // A lane is read where its first frame is written.
            laneElements.add(SceneElement(id, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, CORNER), null, spoken, 0, null, model.frames[laneFirst[k]].range))
        }

        // Boxes.
        val frameOps = ArrayList<DrawOp>(model.frames.size)
        val frameElements = ArrayList<SceneElement>(model.frames.size)
        for (i in model.frames.indices) {
            if (!control.charge(1)) return null
            val f = model.frames[i]
            val kind = EventModelingLayout.kind(f.entityType)
            val box = Box(ox + p.x[i], oy + p.y[i], p.width[i], p.height[i])
            val ops = ArrayList<DrawOp>(3)
            ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, CORNER, ColorRef.Token(fillToken(kind)), Stroke(ColorRef.Token(strokeToken(kind)), 1.0, emptyList())))
            val areaTop = box.y + d.inset
            val areaBottom = box.y + box.height - d.inset
            val contentH = contentHeight(t, i, d.gap)
            val room = areaBottom - areaTop
            val top = if (contentH < room) areaTop + (room - contentH) / 2.0 else areaTop
            val cx = box.x + box.width / 2.0
            val nameM = t.measured[t.name[i]]
            ops.add(SceneText.placed(t.requests[t.name[i]], nameM, cx - nameM.width / 2.0, top, nameM.width, TextAlign.CENTER, textColor))
            var data: String? = null
            if (t.data[i] >= 0) {
                val dataM = t.measured[t.data[i]]
                val dataTop = top + nameM.height + d.gap
                val kept = clipped(dataM, areaBottom - dataTop)
                if (kept != null) {
                    val left = cx - contentWidth(t, i) / 2.0
                    ops.add(SceneText.placed(t.requests[t.data[i]], kept, left, dataTop, kept.width, TextAlign.LEFT, textColor))
                }
                data = t.requests[t.data[i]].text
            }
            frameOps.add(DrawOp.Group(f.elementId, ops))
            val spoken = CutText().add(kindWord(kind)).add(" ").add(EventModelingLayout.displayName(f.identifier))
                .add(if (f.reset) ", reset frame " else ", frame ").add(f.name)
            if (data != null) spoken.add(", data: ").add(LabelText.oneLine(data))
            if (!spoken.charge(control)) return null
            frameElements.add(SceneElement(f.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, CORNER), null, spoken.text(), 0, laneId(s, s.laneOf[i]), f.range))
        }

        // Relations.
        val relationOps = ArrayList<DrawOp>(s.relations)
        val relationElements = ArrayList<SceneElement>(s.relations)
        val lineStroke = Stroke(ColorRef.Token(RELATION), 1.0, emptyList())
        for (r in 0 until s.relations) {
            if (!control.charge(1)) return null
            val a = s.source[r]
            val b = s.target[r]
            val from = Point(ox + p.fromX[r], oy + p.fromY[r])
            val to = Point(ox + p.toX[r], oy + p.toY[r])
            val ops = ArrayList<DrawOp>(2)
            ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(from.x, from.y), PathCommand.LineTo(to.x, to.y)), null, lineStroke))
            val points = arrayListOf(from, to)
            val dx = to.x - from.x
            val dy = to.y - from.y
            if (dx != 0.0 || dy != 0.0) {
                val u = SceneMarkers.unit(dx, dy)
                val bx = to.x - u.x * ARROW_LENGTH
                val by = to.y - u.y * ARROW_LENGTH
                val left = Point(bx - u.y * ARROW_HALF_WIDTH, by + u.x * ARROW_HALF_WIDTH)
                val right = Point(bx + u.y * ARROW_HALF_WIDTH, by - u.x * ARROW_HALF_WIDTH)
                ops.add(
                    DrawOp.Path(
                        listOf(PathCommand.MoveTo(left.x, left.y), PathCommand.LineTo(to.x, to.y), PathCommand.LineTo(right.x, right.y), PathCommand.Close),
                        ColorRef.Token(ARROWHEAD), null,
                    ),
                )
                points.add(left)
                points.add(right)
            }
            val id = "relation:$r"
            relationOps.add(DrawOp.Group(id, ops))
            val spoken = CutText().add(EventModelingLayout.displayName(model.frames[a].identifier)).add(" to ").add(EventModelingLayout.displayName(model.frames[b].identifier))
            if (!spoken.charge(control)) return null
            relationElements.add(
                SceneElement(id, ElementKind.EDGE, Boxes.boundsOf(points), HitShape.Polyline(listOf(from, to), 0.5), null, spoken.text(), 0, null, model.frames[b].range),
            )
        }

        // Reading order: the lanes, then each frame followed by the relations into it.
        val order = ReadingOrder(s.lanes, model.frames.size, s.relations)
        var next = 0
        for (k in 0 until s.lanes) order.lane[k] = next++
        val into = ArrayList<ArrayList<Int>>(model.frames.size)
        for (i in model.frames.indices) into.add(ArrayList())
        for (r in 0 until s.relations) into[s.target[r]].add(r)
        for (i in model.frames.indices) {
            order.frame[i] = next++
            for (r in into[i]) order.relation[r] = next++
        }
        val elements = ArrayList<SceneElement>(frameElements.size + relationElements.size + laneElements.size)
        for (i in frameElements.indices) elements.add(reordered(frameElements[i], order.frame[i]))
        for (r in relationElements.indices) elements.add(reordered(relationElements[r], order.relation[r]))
        for (k in laneElements.indices) elements.add(reordered(laneElements[k], order.lane[k]))
        val ops = ArrayList<DrawOp>(laneOps.size + frameOps.size + relationOps.size)
        ops.addAll(laneOps)
        ops.addAll(frameOps)
        ops.addAll(relationOps)

        val width = p.totalWidth + 2.0 * d.margin
        val height = p.totalHeight + 2.0 * d.margin
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || width <= budget
        val fitScale = if (viewport.widthClass.isBounded && width > viewport.widthClass.floor) viewport.widthClass.floor / width else 1.0
        val report = AdaptationReport(
            if (d.turned) listOf(Adaptations.FLIP_DIRECTION) else emptyList(), fallback, policy, widthClass, if (d.turned) FlowDirection.TB else null,
            null, 0, fits, fontSize * fitScale, layouts, layouts, AdaptationDecision(d.turned),
        )
        return Scene(width, height, light, dark, ops, elements, report, model.accTitle ?: model.frontmatterTitle, model.accDescr, source)
    }

    /** The drawing's width with its margins. */
    private fun width(d: Drawn): Double = d.placement.totalWidth + 2.0 * d.margin

    private class ReadingOrder(lanes: Int, frames: Int, relations: Int) {
        val lane = IntArray(lanes)
        val frame = IntArray(frames)
        val relation = IntArray(relations)
    }

    private fun reordered(e: SceneElement, order: Int): SceneElement =
        SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, e.click, e.tooltip)

    /** A lane's element id: `swimlane:` and Mermaid's index. */
    fun laneId(s: EventModelingLayout.Structure, k: Int): String = "swimlane:" + s.laneIndex[k]

    /** The distance from a text box's top to its first baseline (none for no lines). */
    private fun firstBaseline(m: TextMeasurement): Double = if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline

    /** [m] with only the lines that end within [room] of its top; null when none does. */
    private fun clipped(m: TextMeasurement, room: Double): TextMeasurement? {
        if (m.height <= room) return m
        val kept = ArrayList<Line>(m.lines.size)
        var width = 0.0
        var height = 0.0
        for (line in m.lines) {
            val bottom = line.baseline + line.descent
            if (bottom > room) break
            kept.add(line)
            if (line.width > width) width = line.width
            height = bottom
        }
        if (kept.isEmpty()) return null
        return TextMeasurement(width, height, kept, m.overflowed)
    }

    /**
     * [EstimatedSize.of] for [model], counting only: each box sized from its text's length (a name's
     * characters at 0.6 of the font size, a data block's lines and longest line), Mermaid's layout; or,
     * adaptive at a bounded width it does not fit, the timeline turned.
     */
    fun estimate(model: EventModelingModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val fontSize = Theme.NEO_LITE.metrics.fontSize
        val s = EventModelingLayout.structure(model)
        val n = model.frames.size
        val char = fontSize * 0.6
        val line = fontSize * 1.25
        val nameWidth = DoubleArray(n)
        val dataLines = IntArray(n)
        val dataWidth = DoubleArray(n)
        for (i in 0 until n) {
            val f = model.frames[i]
            nameWidth[i] = EventModelingLayout.displayName(f.identifier).length.toDouble() * char
            val d = dataText(model, f) ?: continue
            var lines = 1
            var longest = 0
            var run = 0
            val cut = if (d.length > LabelLength.MAX_LENGTH) LabelLength.MAX_LENGTH else d.length
            for (k in 0 until cut) {
                if (d[k] == '\n') {
                    lines++
                    run = 0
                } else {
                    run++
                    if (run > longest) longest = run
                }
            }
            dataLines[i] = lines
            dataWidth[i] = longest.toDouble() * char
        }
        val pad = EventModelingLayout.BOX_TEXT_PADDING
        val box = EventModelingLayout.BOX_PADDING
        val w = DoubleArray(n)
        val h = DoubleArray(n)
        for (i in 0 until n) {
            var cw = if (dataWidth[i] > nameWidth[i]) dataWidth[i] else nameWidth[i]
            if (cw > EventModelingLayout.TEXT_MAX_WIDTH) cw = EventModelingLayout.TEXT_MAX_WIDTH
            val ch = line + if (dataLines[i] > 0) fontSize + dataLines[i].toDouble() * line else 0.0
            w[i] = clamp(cw + 2.0 * pad, EventModelingLayout.BOX_MIN_WIDTH, EventModelingLayout.BOX_MAX_WIDTH) + 2.0 * box
            h[i] = clamp(ch + 2.0 * pad, EventModelingLayout.BOX_MIN_HEIGHT, EventModelingLayout.BOX_MAX_HEIGHT) + 2.0 * box
        }
        val authored = EventModelingLayout.authored(s, w, h)
        val authoredWidth = authored.totalWidth + 2.0 * model.padding
        val budget = viewport.budget(fontSize)
        if (policy != LayoutPolicy.ADAPTIVE || budget == Double.POSITIVE_INFINITY || !(authoredWidth > budget) || !EventModelingFamily.canFlip(model)) {
            return EstimatedSize(authoredWidth, authored.totalHeight + 2.0 * model.padding)
        }
        val column = columnWidth(s.lanes, viewport.widthClass.floor)
        val inner = column - 2.0 * EventModelingLayout.TURNED_COLUMN_PADDING - 2.0 * TURNED_TEXT_PADDING
        val th = DoubleArray(n)
        for (i in 0 until n) {
            val nameLines = 1.0 + floor(nameWidth[i] / inner)
            val wraps = if (dataLines[i] > 0) dataLines[i].toDouble() + floor(dataWidth[i] / inner) else 0.0
            val ch = nameLines * line + if (dataLines[i] > 0) fontSize + wraps * line else 0.0
            th[i] = clamp(ch + 2.0 * TURNED_TEXT_PADDING, TURNED_MIN_HEIGHT, EventModelingLayout.BOX_MAX_HEIGHT + 2.0 * box)
        }
        val turned = EventModelingLayout.turned(s, column, line + 2.0 * TURNED_HEADER_PADDING, th)
        return EstimatedSize(turned.totalWidth + 2.0 * TURNED_MARGIN, turned.totalHeight + 2.0 * TURNED_MARGIN)
    }
}
