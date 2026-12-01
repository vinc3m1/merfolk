package com.makeramen.merfolk.core

// The sequence diagram as a transcript (layout strategy doc, section 4.2, outline mode; mobile-tuned
// layout research, section 3.4): the participants as chips, then one row per message, `Alice → Bob:
// Hello`, notes in place on their own patch, and blocks as indented sections under their keyword and
// label, all wrapped to the viewport's width (a word too wide for it broken with hyphens, as a
// sequence diagram breaks one). It is an ordinary scene, so views draw, hit-test and
// read it as they do the diagram. Internal. Port changes line by line to SequenceTranscript.swift.
// Arithmetic only (tools/check-float-ops.sh).

internal object SequenceTranscript {
    private const val PAD = 12.0
    private const val INDENT = 16.0
    private const val ROW_GAP = 8.0
    private const val CHIP_PAD_X = 10.0
    private const val CHIP_PAD_Y = 6.0
    private const val CHIP_GAP = 8.0
    private const val NOTE_PAD = 8.0
    private const val BOLD = 600

    /** The width a transcript is laid out for when the viewport has none. */
    const val UNBOUNDED_WIDTH = 360.0

    private fun tok(name: String): ColorRef = ColorRef.Token(name)

    /** An open block: its event, where it starts, and its element's index in the table so far ([element]). */
    private class OpenBlock(val event: Int, val top: Double, val depth: Int, val guideX: Double, val guideTop: Double, val element: Int)

    fun build(model: SequenceModel, measure: SequenceMeasure, theme: Theme, viewport: Viewport, fallback: Boolean, control: Control): Scene? {
        val size = theme.metrics.fontSize
        val width = if (viewport.widthClass.isBounded) viewport.widthClass.floor else UNBOUNDED_WIDTH
        val inner = width - 2.0 * PAD
        val ops = ArrayList<DrawOp>()
        val elements = ArrayList<SceneElement>()
        val ids = SequenceIds(model)
        var order = 0
        var y = PAD

        val title = model.title
        if (!title.isNullOrEmpty()) {
            val r = TextRequest(MermaidLexing.breakLines(title), size * 8.0 / 7.0, max(inner, 1.0), BOLD, breakWords = true)
            val m = measure.measure(r)
            ops.add(SceneText.placed(r, m, PAD, y, inner, TextAlign.LEFT, tok(Tokens.TITLE_COLOR)))
            y += m.height + ROW_GAP
        }

        // The participants, as chips that wrap onto more rows.
        var x = PAD
        var rowHeight = 0.0
        for (i in model.participants.indices) {
            if (!control.charge(1)) return null
            val p = model.participants[i]
            val k = i % Tokens.CLUSTER_SLOTS
            val r = TextRequest(MermaidLexing.breakLines(p.label), size, max(inner - 2.0 * CHIP_PAD_X, 1.0), BOLD, breakWords = true)
            val m = measure.measure(r)
            val w = m.width + 2.0 * CHIP_PAD_X
            val h = m.height + 2.0 * CHIP_PAD_Y
            if (x > PAD && x + w > PAD + inner) {
                x = PAD
                y += rowHeight + CHIP_GAP
                rowHeight = 0.0
            }
            val box = Box(x, y, w, h)
            val chip = ArrayList<DrawOp>()
            chip.add(DrawOp.Rect(box.x, box.y, box.width, box.height, h / 2.0, tok(SequenceScene.actorFill(k)), Stroke(tok(Tokens.clusterBorder(k)), 1.0, emptyList())))
            chip.add(SceneText.placed(r, m, x + CHIP_PAD_X, y + CHIP_PAD_Y, m.width, TextAlign.LEFT, tok(SequenceScene.ACTOR_TEXT)))
            ops.add(DrawOp.Group(p.elementId, chip))
            elements.add(SceneElement(p.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, h / 2.0), null, speakable(p.label), order++, null, p.range))
            x += w + CHIP_GAP
            rowHeight = max(rowHeight, h)
        }
        if (model.participants.isNotEmpty()) y += rowHeight + 2.0 * ROW_GAP

        // The events.
        val open = ArrayList<OpenBlock>()
        var sequenceIndex = 1.0
        var sequenceStep = 1.0
        var numbered = false
        val conf = model.config
        for (e in model.events) {
            if (!control.charge(1)) return null
            val depth = open.size
            val left = PAD + depth * INDENT
            val avail = max(inner - depth * INDENT, 40.0)
            when {
                e.kind == SequenceEventKind.AUTONUMBER -> {
                    val start = e.autonumberStart
                    val step = e.autonumberStep
                    if (start != null && start != 0.0) sequenceIndex = start
                    if (step != null && step != 0.0) sequenceStep = step
                    numbered = e.autonumberVisible
                }
                e.kind.isMessage -> {
                    val prefix = if (numbered || conf.showSequenceNumbers) JsNumber.string(sequenceIndex) + ". " else ""
                    val head = prefix + ids.name(e.from) + " " + arrow(e.kind) + " " + ids.name(e.to)
                    val body = MermaidLexing.breakLines(e.text ?: "")
                    val text = if (body.isEmpty()) head else "$head: $body"
                    val r = TextRequest(text, size, avail, 400, listOf(TextSpan(0, head.length, TextStyle(BOLD))), breakWords = true)
                    val m = measure.measure(r)
                    val op = SceneText.placed(r, m, left, y, avail, TextAlign.LEFT, tok(SequenceScene.SIGNAL_TEXT))
                    val id = e.elementId ?: ""
                    ops.add(DrawOp.Group(id, listOf(op)))
                    val box = Box(left, y, avail, m.height)
                    val mid = y + m.height / 2.0
                    elements.add(
                        SceneElement(
                            id, ElementKind.EDGE, box, HitShape.Polyline(listOf(Point(left, mid), Point(left + avail, mid)), m.height / 2.0),
                            box, (if (prefix.isEmpty()) "" else prefix) + SequenceScene.messageLabel(model, ids, e, null), order++, null, e.range,
                        ),
                    )
                    y += m.height + ROW_GAP
                }
                e.kind == SequenceEventKind.NOTE -> {
                    val label = SequenceScene.noteLabel(ids, e)
                    val head = label.substringBefore(": ")
                    val r = TextRequest(
                        MermaidLexing.breakLines(label), size, max(avail - 2.0 * NOTE_PAD, 1.0), 400,
                        listOf(TextSpan(0, head.length, TextStyle(BOLD))),
                        breakWords = true,
                    )
                    val m = measure.measure(r)
                    val box = Box(left, y, avail, m.height + 2.0 * NOTE_PAD)
                    val id = e.elementId ?: ""
                    ops.add(
                        DrawOp.Group(
                            id,
                            listOf(
                                DrawOp.Rect(box.x, box.y, box.width, box.height, 6.0, tok(SequenceScene.NOTE_BKG), Stroke(tok(SequenceScene.NOTE_BORDER), 1.0, emptyList())),
                                SceneText.placed(r, m, left + NOTE_PAD, y + NOTE_PAD, avail - 2.0 * NOTE_PAD, TextAlign.LEFT, tok(SequenceScene.NOTE_TEXT)),
                            ),
                        ),
                    )
                    elements.add(SceneElement(id, ElementKind.NODE, box, HitShape.RoundedRect(box, 6.0), null, label, order++, null, e.range))
                    y += box.height + ROW_GAP
                }
                SequenceKinds.isBlockStart(e.kind) -> {
                    val r = header(e, size, avail)
                    val m = measure.measure(r)
                    val id = e.elementId ?: ""
                    ops.add(DrawOp.Group(id, listOf(SceneText.placed(r, m, left, y, avail, TextAlign.LEFT, tok(SequenceScene.LOOP_TEXT)))))
                    open.add(OpenBlock(e.index, y, depth, left + 4.0, y + m.height + 2.0, elements.size))
                    elements.add(SceneElement(id, ElementKind.CLUSTER, Box(left, y, avail, m.height), HitShape.RoundedRect(Box(left, y, avail, m.height), 0.0), null, SequenceScene.blockLabel(e), order++, null, e.range))
                    y += m.height + ROW_GAP
                }
                SequenceKinds.isDivider(e.kind) && open.isNotEmpty() -> {
                    val b = open[open.size - 1]
                    val dl = PAD + b.depth * INDENT
                    val dw = max(inner - b.depth * INDENT, 40.0)
                    val r = header(e, size, dw)
                    val m = measure.measure(r)
                    val id = e.elementId ?: ""
                    ops.add(DrawOp.Group(id, listOf(SceneText.placed(r, m, dl, y, dw, TextAlign.LEFT, tok(SequenceScene.LOOP_TEXT)))))
                    val box = Box(dl, y, dw, m.height)
                    elements.add(SceneElement(id, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null, SequenceScene.blockLabel(e), order++, null, e.range))
                    y += m.height + ROW_GAP
                }
                SequenceKinds.isBlockEnd(e.kind) && open.isNotEmpty() -> {
                    val b = open.removeAt(open.size - 1)
                    val bottom = y - ROW_GAP / 2.0
                    // A guide down the section's left edge.
                    ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(b.guideX, b.guideTop), PathCommand.LineTo(b.guideX, bottom)), null, Stroke(tok(SequenceScene.LABEL_BOX_BORDER), 2.0, emptyList())))
                    val bl = PAD + b.depth * INDENT
                    val box = Box(bl, b.top, max(inner - b.depth * INDENT, 40.0), bottom - b.top)
                    // Its element is where the block started (a scan of every element for it, at every
                    // block's end, was quadratic in their number).
                    val el = elements[b.element]
                    if (el.id == "block:${b.event}") {
                        elements[b.element] = SceneElement(el.id, el.kind, box, HitShape.RoundedRect(box, 0.0), null, el.accessibilityLabel, el.accessibilityOrder, null, el.sourceRange)
                    }
                }
            }
            if (e.kind.isMessage) sequenceIndex = floor((sequenceIndex + sequenceStep) * 100.0 + 0.5) / 100.0
        }
        val height = y - ROW_GAP + PAD
        val report = AdaptationReport(emptyList(), fallback, LayoutPolicy.TRANSCRIPT, viewport.widthClass, null, null, 0, true, size, 1, 1, AdaptationDecision.NONE)
        val source = theme.sources.overrides(model.sourceTheme)
        val light = SequenceScene.palette(theme, false, source, control)
        val dark = SequenceScene.palette(theme, true, source, control)
        // The element table in the diagram's order: participants, notes, messages, blocks.
        val table = ArrayList<SceneElement>(elements.size)
        for (prefix in arrayOf("participant:", "note:", "message:", "block:")) {
            for (el in elements) if (el.id.startsWith(prefix)) table.add(el)
        }
        val accTitle = model.accTitle ?: model.title ?: model.frontmatterTitle
        return Scene(width, max(height, 2.0 * PAD), light, dark, ops, table, report, accTitle, model.accDescr, source, null)
    }

    /** A block's or divider's row: the keyword in bold, then the label. */
    private fun header(e: SequenceEvent, size: Double, avail: Double): TextRequest {
        val kw = SequenceScene.keyword(e.kind)
        val label = if (e.kind == SequenceEventKind.RECT_START) "" else MermaidLexing.breakLines(e.text ?: "")
        val text = if (label.isEmpty()) kw else "$kw $label"
        return TextRequest(text, size, avail, 400, listOf(TextSpan(0, kw.length, TextStyle(BOLD))), breakWords = true)
    }

    /** The arrow a row shows: dashed kinds `⇢`, the rest `→`; both ways `↔`. */
    private fun arrow(k: SequenceEventKind): String = when {
        SequenceKinds.isBidirectional(k) -> "\u2194"
        SequenceKinds.isDotted(k) -> "\u21E2"
        else -> "\u2192"
    }

    private fun speakable(s: String): String = LabelText.oneLine(MermaidLexing.breakLines(s))

    private fun max(a: Double, b: Double): Double = kotlin.math.max(a, b)

    private fun floor(a: Double): Double = kotlin.math.floor(a)
}
