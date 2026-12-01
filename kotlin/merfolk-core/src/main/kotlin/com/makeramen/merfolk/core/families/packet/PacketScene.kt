package com.makeramen.merfolk.core

// The packet diagram's layout and scene: internal. Port changes line by line to PacketScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's packet renderer (diagrams/packet/renderer.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the `packet:` settings: rows
// `rowHeight` tall and `paddingY` apart (10 more with `showBits`, as PacketDB's getConfig adds), each
// bit `bitWidth` wide, a block `bits × bitWidth − paddingX` wide from `column × bitWidth + 1` (the row
// mirrored with `bitOrder: descending`), its label centred, its first and last bit numbers 2 above
// the row (one centred number for a single bit), the title centred below the last row, the canvas
// `bitWidth × bitsPerRow + 2` wide. Colours are merfolk's packet tokens: Mermaid's packet styles
// (black text and outlines on #efefef) in light mode, which no redux theme changes; in dark mode
// Mermaid's dark theme's choice (the text colour and the background); a source's `themeVariables`
// `packet.*` colours win, as in Mermaid.
//
// Adaptive, for a bounded width the rows do not fit at readable size: the fields are packed again into
// rows of fewer bits, the largest whole fraction of `bitsPerRow` that fits (Adaptations.SPLIT_ROWS),
// by Mermaid's own packing, so a field may split at the new row ends; bit numbers and sizes are kept.
// The narrower rows draw at most MAX_SPLIT_LINES label lines (twice Mermaid's row cap; a piece draws
// its field's whole label): past it, the narrowest whole fraction within it, rows wider than the
// width that are scaled down to it.

internal object PacketScene {
    private const val LABEL_SIZE = 12.0
    private const val BYTE_SIZE = 10.0
    private const val TITLE_SIZE = 14.0
    private const val BIT_NUMBER_GAP = 2.0
    private const val SHOW_BITS_PADDING = 10.0
    private const val MAX_STROKE = 100.0

    const val BLOCK_FILL = "packetBlockFill"
    const val BLOCK_STROKE = "packetBlockStroke"
    const val LABEL = "packetLabel"
    const val START_BYTE = "packetStartByte"
    const val END_BYTE = "packetEndByte"
    const val TITLE = "packetTitle"

    /** Each token, the `themeVariables.packet` key that sets it, and Mermaid's light default. */
    private val TOKENS = arrayOf(BLOCK_FILL, BLOCK_STROKE, LABEL, START_BYTE, END_BYTE, TITLE)
    private val KEYS = arrayOf("blockFillColor", "blockStrokeColor", "labelColor", "startByteColor", "endByteColor", "titleColor")
    private val BLACK = Rgba(0, 0, 0, 0xff)
    private val LIGHT_FILL = Rgba(0xef, 0xef, 0xef, 0xff)

    /** [theme]'s palette for [dark] with the packet tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    /**
     * The packet tokens, from [resolved]: `themeVariables.packet`'s colour where the source (or host)
     * sets one; else Mermaid's styles' defaults in light mode, and in dark mode Mermaid's dark theme's
     * (`primaryTextColor` for text and outlines, `background` for the blocks).
     * [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val text = if (dark) resolved.color("primaryTextColor") ?: BLACK else BLACK
        val fill = if (dark) resolved.color("background") ?: LIGHT_FILL else LIGHT_FILL
        val entries = ArrayList<PaletteEntry>(TOKENS.size)
        for (k in TOKENS.indices) {
            val set = resolved.color("packet." + KEYS[k])
            entries.add(PaletteEntry(TOKENS[k], set ?: if (k == 0) fill else text))
        }
        return entries
    }

    private class MeasurerFailed : RuntimeException()

    /** The text sizes and block outline width: Mermaid's, or `themeVariables.packet`'s. */
    private class Style(val label: Double, val byte: Double, val title: Double, val stroke: Double)

    private fun style(variables: List<ThemeVariable>): Style {
        var label = LABEL_SIZE
        var byte = BYTE_SIZE
        var title = TITLE_SIZE
        var stroke = 1.0
        for (v in variables) {
            when (v.name) {
                "packet.labelFontSize" -> cssLength(v.value)?.let { if (it > 0.0) label = it }
                "packet.byteFontSize" -> cssLength(v.value)?.let { if (it > 0.0) byte = it }
                "packet.titleFontSize" -> cssLength(v.value)?.let { if (it > 0.0) title = it }
                "packet.blockStrokeWidth" -> cssLength(v.value)?.let { stroke = if (it > MAX_STROKE) MAX_STROKE else it }
            }
        }
        return Style(label, byte, title, stroke)
    }

    fun scene(model: PacketModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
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

    /** The canvas width for rows of [bits] bits. */
    private fun width(model: PacketModel, bits: Int): Double = model.bitWidth * bits.toDouble() + 2.0

    /**
     * The bits a row holds as drawn: `bitsPerRow`, or adaptive at a bounded width those rows are too
     * wide to read, the largest whole fraction of it (`bitsPerRow / k`) whose rows fit, at least 1;
     * but never a fraction whose pieces draw more than [MAX_SPLIT_LINES] label lines: then the
     * narrowest fraction within it, or `bitsPerRow` itself.
     */
    private fun rowBits(model: PacketModel, viewport: Viewport, policy: LayoutPolicy, size: Double): Int {
        val budget = viewport.budget(size)
        val authored = model.bitsPerRow
        if (policy != LayoutPolicy.ADAPTIVE || budget == Double.POSITIVE_INFINITY || width(model, authored) <= budget) return authored
        var k = 2
        while (k <= authored) {
            if (authored % k == 0 && width(model, authored / k) <= budget) break
            k++
        }
        // None fits: rows of one bit.
        if (k > authored) k = authored
        val lines = LongArray(model.fields.size) { labelLines(model.fields[it].label) }
        while (k > 1 && (authored % k != 0 || drawnLines(model, lines, authored / k) > MAX_SPLIT_LINES)) k--
        return authored / k
    }

    /** The lines a field's [label] is drawn on: one more than its line breaks, as cut to the label limit. */
    private fun labelLines(label: String): Long {
        val n = if (label.length < LabelLength.MAX_LENGTH) label.length else LabelLength.MAX_LENGTH
        var lines = 1L
        for (i in 0 until n) if (label[i] == '\n') lines++
        return lines
    }

    /**
     * The label lines [pack]'s pieces of [model]'s fields draw in rows of [bitsPerRow] bits, without
     * making them: the fields run on from bit 0, so a field has a piece in each row it reaches, up to
     * the scaled row cap (the bits of `MAX_ROWS` authored rows), and each piece draws its field's
     * [lines]. Counted up to just past [MAX_SPLIT_LINES].
     */
    private fun drawnLines(model: PacketModel, lines: LongArray, bitsPerRow: Int): Long {
        val per = bitsPerRow.toLong()
        val limit = MAX_ROWS.toLong() * model.bitsPerRow.toLong()
        var n = 0L
        for (k in model.fields.indices) {
            val f = model.fields[k]
            val start = f.start.toLong()
            if (start >= limit) break
            val end = if (f.end.toLong() < limit) f.end.toLong() else limit - 1
            n += (end / per - start / per + 1) * lines[k]
            if (n > MAX_SPLIT_LINES) return n
        }
        return n
    }

    /**
     * Mermaid's populate packing of [model]'s fields into rows of [bitsPerRow] bits (the model's own
     * rows when unchanged). [bitsPerRow] is a whole fraction of the authored rows' bits, so each
     * authored row becomes `model.bitsPerRow / bitsPerRow` rows: Mermaid's 10,000-row cap, which the
     * model's rows already obey, is scaled by that, and the narrower rows reach the same bits.
     */
    private fun pack(model: PacketModel, bitsPerRow: Int, control: Control): List<List<PacketBlock>>? {
        if (bitsPerRow == model.bitsPerRow) return model.rows
        val per = bitsPerRow.toDouble()
        val maxRows = MAX_ROWS.toDouble() * (model.bitsPerRow / bitsPerRow).toDouble()
        val rows = ArrayList<List<PacketBlock>>()
        var word = ArrayList<PacketBlock>()
        var row = 1.0
        for (k in model.fields.indices) {
            val f = model.fields[k]
            var start = f.start
            val end = f.end
            var bits = end - start + 1.0
            while (word.size.toDouble() <= per + 1.0 && rows.size.toDouble() < maxRows) {
                if (!control.charge(1)) return null
                if (end + 1.0 <= row * per) {
                    word.add(PacketBlock(start, end, bits, f.label, k))
                    if (end + 1.0 == row * per) {
                        rows.add(word)
                        word = ArrayList()
                        row += 1.0
                    }
                    break
                }
                val rowEnd = row * per - 1.0
                word.add(PacketBlock(start, rowEnd, rowEnd - start, f.label, k))
                rows.add(word)
                word = ArrayList()
                start = row * per
                bits = end - start
                row += 1.0
            }
        }
        if (word.isNotEmpty()) rows.add(word)
        return rows
    }

    private fun build(
        model: PacketModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        val st = style(theme.sources.variables(model.themeVariables))
        val bitsPerRow = rowBits(model, viewport, policy, st.label)
        val adapted = bitsPerRow != model.bitsPerRow
        val rows = pack(model, bitsPerRow, control) ?: return null
        // A unit per piece and per line of its label past the first: each piece draws its field's label.
        var pieces = 0
        var drawn = 0L
        val lines = LongArray(model.fields.size) { -1L }
        for (r in rows) {
            pieces += r.size
            for (b in r) {
                if (lines[b.field] < 0) lines[b.field] = labelLines(b.label)
                drawn += lines[b.field]
            }
        }
        if (!control.charge(drawn + 4)) return null

        val rowHeight = model.rowHeight
        val paddingX = model.paddingX
        val paddingY = model.paddingY + if (model.showBits) SHOW_BITS_PADDING else 0.0
        val bitWidth = model.bitWidth
        val per = bitsPerRow.toDouble()
        val title = model.drawnTitle ?: ""
        val totalRowHeight = rowHeight + paddingY
        val sceneHeight = totalRowHeight * (rows.size.toDouble() + 1.0) - (if (title.isEmpty()) rowHeight else 0.0)
        val sceneWidth = bitWidth * per + 2.0

        // The texts, measured in one batch: each field's label once (each of its pieces shows it), each
        // piece's bit numbers, then the title. [at] holds, in drawing order, the request each text is.
        val requests = ArrayList<TextRequest>(pieces * 2 + 1)
        val at = IntArray(pieces * 3 + 1)
        val labelAt = IntArray(model.fields.size) { -1 }
        var n = 0
        for (r in rows) {
            // A check a row, here and as they are drawn: their pieces and label lines were charged above.
            if (!control.charge(0)) return null
            for (b in r) {
                if (labelAt[b.field] < 0) {
                    labelAt[b.field] = requests.size
                    requests.add(TextRequest(b.label, st.label))
                }
                at[n++] = labelAt[b.field]
                if (model.showBits) {
                    val single = b.end - b.start + 1.0 == 1.0
                    val leading = if (model.descending) b.end else b.start
                    val trailing = if (model.descending) b.start else b.end
                    at[n++] = requests.size
                    requests.add(TextRequest(JsNumber.string(leading), st.byte))
                    if (!single) {
                        at[n++] = requests.size
                        requests.add(TextRequest(JsNumber.string(trailing), st.byte))
                    }
                }
            }
        }
        val titleAt = requests.size
        requests.add(TextRequest(title, st.title))
        if (!control.charge(requests.size.toLong())) return null
        val measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()

        // Each field's pieces' boxes, in order, for its group and its hit shape.
        val fieldOps = arrayOfNulls<ArrayList<DrawOp>>(model.fields.size)
        val fieldBoxes = arrayOfNulls<ArrayList<Box>>(model.fields.size)
        val outline = Stroke(ColorRef.Token(BLOCK_STROKE), st.stroke, emptyList())
        var q = 0
        for (ri in rows.indices) {
            if (!control.charge(0)) return null
            val wordY = ri.toDouble() * (rowHeight + paddingY) + paddingY
            for (b in rows[ri]) {
                val bits = b.end - b.start + 1.0
                // JavaScript's `%`: the exact remainder, as Kotlin's and Swift's are.
                val firstColumn = b.start % per
                val column = if (model.descending) per - firstColumn - bits else firstColumn
                val blockX = column * bitWidth + 1.0
                val w = bits * bitWidth - paddingX
                val ops = fieldOps[b.field] ?: ArrayList<DrawOp>().also { fieldOps[b.field] = it }
                val boxes = fieldBoxes[b.field] ?: ArrayList<Box>().also { fieldBoxes[b.field] = it }
                ops.add(DrawOp.Rect(blockX, wordY, w, rowHeight, 0.0, ColorRef.Token(BLOCK_FILL), outline))
                boxes.add(Box(blockX, wordY, w, rowHeight))
                ops.add(SceneText.centered(requests[at[q]], measured[at[q]], blockX + w / 2.0, wordY + rowHeight / 2.0, ColorRef.Token(LABEL)))
                q++
                if (model.showBits) {
                    val single = bits == 1.0
                    val baseline = wordY - BIT_NUMBER_GAP
                    val lead = measured[at[q]]
                    val leadLeft = if (single) blockX + w / 2.0 - lead.width / 2.0 else blockX
                    ops.add(SceneText.placed(requests[at[q]], lead, leadLeft, baseline - firstBaseline(lead), lead.width, TextAlign.LEFT, ColorRef.Token(START_BYTE)))
                    q++
                    if (!single) {
                        val trail = measured[at[q]]
                        ops.add(
                            SceneText.placed(
                                requests[at[q]], trail, blockX + w - trail.width, baseline - firstBaseline(trail), trail.width, TextAlign.LEFT,
                                ColorRef.Token(END_BYTE),
                            ),
                        )
                        q++
                    }
                }
            }
        }

        val ops = ArrayList<DrawOp>()
        val elements = ArrayList<SceneElement>()
        for (k in model.fields.indices) {
            if (!control.charge(0)) return null
            val f = model.fields[k]
            val groupOps = fieldOps[k] ?: continue
            val boxes = fieldBoxes[k] ?: continue
            ops.add(DrawOp.Group(f.elementId, groupOps))
            var x0 = boxes[0].x
            var y0 = boxes[0].y
            var x1 = boxes[0].x + boxes[0].width
            var y1 = boxes[0].y + boxes[0].height
            for (b in boxes) {
                if (b.x < x0) x0 = b.x
                if (b.y < y0) y0 = b.y
                if (b.x + b.width > x1) x1 = b.x + b.width
                if (b.y + b.height > y1) y1 = b.y + b.height
            }
            val bounds = Box(x0, y0, x1 - x0, y1 - y0)
            val spoken = f.label + if (f.start == f.end) ", bit " + JsNumber.string(f.start) else
                ", bits " + JsNumber.string(f.start) + " to " + JsNumber.string(f.end)
            elements.add(SceneElement(f.elementId, ElementKind.NODE, bounds, hitShape(boxes, model.descending), null, spoken, k, null, f.range))
        }
        if (title.isNotEmpty()) {
            val m = measured[titleAt]
            ops.add(SceneText.centered(requests[titleAt], m, sceneWidth / 2.0, sceneHeight - totalRowHeight / 2.0, ColorRef.Token(TITLE)))
        }

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val budget = viewport.budget(st.label)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        val fitScale = if (viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor) viewport.widthClass.floor / sceneWidth else 1.0
        val report = AdaptationReport(
            if (adapted) listOf(Adaptations.SPLIT_ROWS) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            st.label * fitScale, 1, 1, AdaptationDecision.NONE,
        )
        return Scene(sceneWidth, sceneHeight, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /** The distance from a text box's top to its first baseline (none for no lines). */
    private fun firstBaseline(m: TextMeasurement): Double = if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline

    /**
     * A field's hit shape: its block, or for a field split across rows the outline of its pieces with
     * the gaps between their rows filled: the first piece runs to its row's end, the rows between are
     * whole, the last starts at its row's start (mirrored with `bitOrder: descending`).
     */
    private fun hitShape(boxes: List<Box>, descending: Boolean): HitShape {
        val first = boxes[0]
        if (boxes.size == 1) return HitShape.RoundedRect(first, 0.0)
        val last = boxes[boxes.size - 1]
        val top = first.y
        val firstBottom = first.y + first.height
        val lastTop = last.y
        val bottom = last.y + last.height
        // Ascending: the first piece's outer edge is its right, the last's its left.
        val firstInner = if (descending) first.x + first.width else first.x
        val firstOuter = if (descending) first.x else first.x + first.width
        val lastInner = if (descending) last.x else last.x + last.width
        val lastOuter = if (descending) last.x + last.width else last.x
        val points = listOf(
            Point(firstInner, top), Point(firstOuter, top), Point(firstOuter, lastTop), Point(lastInner, lastTop),
            Point(lastInner, bottom), Point(lastOuter, bottom), Point(lastOuter, firstBottom), Point(firstInner, firstBottom),
        )
        return HitShape.Polygon(points)
    }

    /** A CSS length as Mermaid's packet styles take one: a number with `px` or none, up to 200; else null. */
    private fun cssLength(value: String): Double? {
        val s = MermaidLexing.jsTrim(value)
        val body = if (s.endsWith("px")) s.substring(0, s.length - 2) else s
        if (body.isEmpty()) return null
        var dot = false
        var digits = 0
        for (c in body) {
            if (c == '.' && !dot) dot = true else if (c in '0'..'9') digits++ else return null
        }
        if (digits == 0) return null
        val d = body.toDoubleOrNull() ?: return null
        return if (d < 0.0 || d > 200.0) null else d
    }

    /** Mermaid's maxPacketSize. */
    private const val MAX_ROWS = 10_000

    /**
     * The most label lines the pieces of the adaptive layout's narrower rows draw, a piece of a one-line
     * label one: twice Mermaid's row cap, so a packet drawn for a phone is at most about 60,000 draw
     * operations (a block, its label and bit numbers each); the corpus's largest split has 15,360
     * pieces (`packet-phone-fit/past-row-cap`).
     */
    private const val MAX_SPLIT_LINES = 2L * MAX_ROWS

    /**
     * [EstimatedSize.of] for [model]: the canvas for its rows as authored, or packed again into the
     * narrower rows the adaptive layout draws at a bounded width.
     */
    fun estimate(model: PacketModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val st = style(model.themeVariables)
        val bits = rowBits(model, viewport, policy, st.label)
        val rows = pack(model, bits, Control()) ?: model.rows
        val paddingY = model.paddingY + if (model.showBits) SHOW_BITS_PADDING else 0.0
        val total = model.rowHeight + paddingY
        val height = total * (rows.size.toDouble() + 1.0) - (if (model.drawnTitle == null) model.rowHeight else 0.0)
        return EstimatedSize(width(model, bits), height)
    }
}
