package com.makeramen.merfolk.core

// The sequence diagram scene: [SequenceGeometry] drawn as Mermaid 12.2.0's svgDraw.js draws it under
// the `neo` look and the redux themes (participant boxes and glyphs filled from the palette slots by
// participant index, the message lines and heads, notes, block frames with their label tabs,
// activations, boxes and `rect` backgrounds), in merfolk's draw ops. Internal. Port changes line by
// line to SequenceScene.swift. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// svgDraw.js and styles.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.

internal object SequenceScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    const val ACTOR_BORDER = "actorBorder"
    const val ACTOR_TEXT = "actorTextColor"
    const val ACTOR_LINE = "actorLineColor"
    const val SIGNAL = "signalColor"
    const val SIGNAL_TEXT = "signalTextColor"
    const val LABEL_BOX_BKG = "labelBoxBkgColor"
    const val LABEL_BOX_BORDER = "labelBoxBorderColor"
    const val LABEL_TEXT = "labelTextColor"
    const val LOOP_TEXT = "loopTextColor"
    const val NOTE_BKG = "noteBkgColor"
    const val NOTE_BORDER = "noteBorderColor"
    const val NOTE_TEXT = "noteTextColor"
    const val SEQUENCE_NUMBER = "sequenceNumberColor"
    const val RECT_BKG = "rectBkgColor"

    /** A participant's fill: `bkgColorArray[k]` in light; `redux-dark-color` has none, so the stylesheet's `actorBkg`. */
    fun actorFill(slot: Int): String = "actorFill[$slot]"

    /** An activation's fill: `bkgColorArray[k]`, or `mainBkg` where the theme has none. */
    fun activationFill(slot: Int): String = "activationFill[$slot]"

    private val TOKENS = arrayOf(
        ACTOR_BORDER, ACTOR_TEXT, ACTOR_LINE, SIGNAL, SIGNAL_TEXT, LABEL_BOX_BKG, LABEL_BOX_BORDER, LABEL_TEXT, LOOP_TEXT,
        NOTE_BKG, NOTE_BORDER, NOTE_TEXT, SEQUENCE_NUMBER,
    )

    /** [theme]'s palette for [dark] with the sequence tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 3 * Tokens.CLUSTER_SLOTS)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    /**
     * The tokens a sequence scene derives from other colours, from [resolved] for [dark]: `rect`'s
     * default fill and each slot's participant and activation fills. [ResolvedColors.scenePalette]
     * derives them again when a view resolves host colours onto the scene's palette.
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val entries = ArrayList<PaletteEntry>(1 + 2 * Tokens.CLUSTER_SLOTS)
        // rect's default fill: Mermaid's `rectBkgColor || actorBkg || rgba(128, 128, 128, 0.5)`.
        entries.add(PaletteEntry(RECT_BKG, resolved.color(RECT_BKG) ?: resolved.color("actorBkg") ?: Rgba(128, 128, 128, 128)))
        val actorBkg = resolved.color("actorBkg") ?: Rgba(0xff, 0xff, 0xff, 0xff)
        val mainBkg = resolved.color(Tokens.MAIN_BKG) ?: actorBkg
        for (k in 0 until Tokens.CLUSTER_SLOTS) {
            val slot = resolved.color(Tokens.clusterFill(k))
            entries.add(PaletteEntry(actorFill(k), if (dark) actorBkg else slot ?: actorBkg))
            entries.add(PaletteEntry(activationFill(k), if (dark) mainBkg else slot ?: mainBkg))
        }
        return entries
    }

    private fun tok(name: String): ColorRef = ColorRef.Token(name)

    private class Ops {
        val back = ArrayList<DrawOp>()
        val middle = ArrayList<DrawOp>()
        val front = ArrayList<DrawOp>()
    }

    fun build(
        model: SequenceModel,
        g: SequenceGeometry,
        theme: Theme,
        report: AdaptationReport,
        control: Control,
    ): Scene? {
        val conf = g.conf
        val ox = g.originX
        val oy = g.originY
        val ids = SequenceIds(model)
        fun sx(x: Double): Double = x - ox
        fun sy(y: Double): Double = y - oy
        val shadow = tok(Tokens.SHADOW_COLOR)
        val layers = Ops()
        val elements = ArrayList<SceneElement>()
        val orderKeys = ArrayList<Int>()
        val header = ArrayList<DrawOp>()

        // The participants' colour slots: their position among the drawn participants.
        val slot = IntArray(g.actors.size)
        var shownCount = 0
        for (a in g.actors) {
            if (!a.shown) continue
            slot[a.index] = shownCount % Tokens.CLUSTER_SLOTS
            shownCount++
        }

        // Boxes, behind everything.
        for (b in g.boxes) {
            if (b.width == 0.0 && b.height == 0.0) continue
            val box = model.boxes[b.index]
            val fill = if (box.fill == "transparent") null else literalColor(box.fill, theme.sources)
            val r = Box(sx(b.startx), sy(b.starty), b.stopx - b.startx, b.stopy - b.starty)
            val ops = ArrayList<DrawOp>()
            ops.add(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, fill, Stroke(ColorRef.Literal(Rgba(0, 0, 0, 128)), 1.0, emptyList())))
            val nr = b.nameRequest
            val nm = b.name
            if (nr != null && nm != null) {
                ops.add(SceneText.centered(nr, nm, sx(b.x + b.width / 2.0), sy(b.y + conf.boxTextMargin + b.textMaxHeight / 2.0), tok(LABEL_TEXT)))
            }
            layers.back.add(DrawOp.Group("box:${b.index}", ops))
            elements.add(SceneElement("box:${b.index}", ElementKind.CLUSTER, r, HitShape.RoundedRect(r, 0.0), null, box.name?.let { speakable(it) } ?: "Box", 0, null, box.range))
            orderKeys.add(Int.MAX_VALUE)
        }
        // `rect` backgrounds, behind the participants. Mermaid lowers each behind the last, so the
        // one that ends last (the outer one) is at the back.
        for (li in g.loops.indices.reversed()) {
            val loop = g.loops[li]
            if (loop.kind != SequenceEventKind.RECT_START) continue
            val x0 = loop.startx ?: continue
            val y0 = loop.starty ?: continue
            val x1 = loop.stopx ?: continue
            val y1 = loop.stopy ?: continue
            val e = model.events[loop.event]
            val fill = if (loop.fill.isNullOrEmpty()) tok(RECT_BKG) else literalColor(loop.fill ?: "", theme.sources) ?: tok(RECT_BKG)
            val r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            layers.back.add(DrawOp.Group(e.elementId ?: "", listOf(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, fill, null))))
        }

        // Participants: lifeline, header, footer.
        val actorOps = ArrayList<DrawOp>()
        for (a in g.actors) {
            if (!a.shown) continue
            if (!control.charge(1)) return null
            val p = model.participants[a.index]
            val k = slot[a.index]
            val ops = ArrayList<DrawOp>()
            val center = sx(a.x + a.width / 2.0)
            val lifeTop = sy(a.starty + a.height)
            val lifeBottom = sy(a.lifelineEnd)
            if (lifeBottom > lifeTop) {
                ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(center, lifeTop), PathCommand.LineTo(center, lifeBottom)), null, Stroke(tok(ACTOR_LINE), 2.0, emptyList())))
            }
            val top = participant(p, a, g, sx(a.x), sy(a.starty), false, k, shadow)
            ops.addAll(top)
            if (p.createdAt == null) header.addAll(top)
            val fy = a.footerY
            if (conf.mirrorActors && fy != null) ops.addAll(participant(p, a, g, sx(a.x), sy(fy), true, k, shadow))
            actorOps.add(DrawOp.Group(p.elementId, ops))
            val r = Box(sx(a.x), sy(a.starty), a.width, a.height)
            elements.add(SceneElement(p.elementId, ElementKind.NODE, r, HitShape.RoundedRect(r, 6.0), null, speakable(p.label), 0, null, p.range))
            orderKeys.add(-1_000_000 + a.index)
        }
        layers.back.addAll(actorOps)

        // Notes, activations and block frames, in Mermaid's append order.
        class Item(val at: Int, val ops: DrawOp)
        val items = ArrayList<Item>()
        for (n in g.notes) {
            val e = model.events[n.event]
            val ops = ArrayList<DrawOp>()
            val r = Box(sx(n.startx), sy(n.starty), n.width, n.stopy - n.starty)
            // No offset shadow: Mermaid's `rect.note[data-look="neo"]` filter is the theme's unscoped
            // `url(#drop-shadow)`, which names no filter in the diagram's SVG, so no shadow is drawn.
            ops.add(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, tok(NOTE_BKG), Stroke(tok(NOTE_BORDER), 1.0, emptyList())))
            val req = n.textRequest
            val m = n.text
            if (req != null && m != null) {
                val align = alignOf(conf.noteAlign)
                ops.add(SceneText.placed(req, m, r.x + conf.noteMargin, r.y + conf.noteMargin, r.width - 2.0 * conf.noteMargin, align, tok(NOTE_TEXT)))
            }
            items.add(Item(n.event, DrawOp.Group(e.elementId ?: "", ops)))
            elements.add(SceneElement(e.elementId ?: "", ElementKind.NODE, r, HitShape.RoundedRect(r, 0.0), null, noteLabel(ids, e), 0, null, e.range))
            orderKeys.add(n.event)
        }
        for (act in g.activations) {
            val p = model.participants[act.actor]
            val y0 = act.starty ?: continue
            val r = Box(sx(act.startx), sy(y0), act.stopx - act.startx, act.endY - y0)
            val k = slot[act.actor]
            items.add(
                Item(
                    -1,
                    DrawOp.Group(
                        p.elementId,
                        listOf(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, tok(activationFill(k)), Stroke(tok(Tokens.clusterBorder(k)), 1.0, emptyList()))),
                    ),
                ),
            )
        }
        for (loop in g.loops) {
            if (loop.kind == SequenceEventKind.RECT_START) continue
            val x0 = loop.startx ?: continue
            val y0 = loop.starty ?: continue
            val x1 = loop.stopx ?: continue
            val y1 = loop.stopy ?: continue
            val e = model.events[loop.event]
            val ops = ArrayList<DrawOp>()
            val r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            val frame = Stroke(tok(LABEL_BOX_BORDER), 2.0, listOf(2.0, 2.0))
            ops.add(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, null, frame))
            for (i in loop.sectionY.indices) {
                val y = sy(loop.sectionY[i])
                ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(r.x, y), PathCommand.LineTo(r.x + r.width, y)), null, Stroke(tok(LABEL_BOX_BORDER), 2.0, listOf(3.0, 3.0))))
            }
            // The label tab: Mermaid's drawLabel polygon, cut 7 at its bottom right.
            val tabW = max(conf.labelBoxWidth, 50.0)
            val tabH = conf.labelBoxHeight + 15.0
            val cut = 7.0
            ops.add(
                DrawOp.Path(
                    listOf(
                        PathCommand.MoveTo(r.x, r.y), PathCommand.LineTo(r.x + tabW, r.y), PathCommand.LineTo(r.x + tabW, r.y + tabH - cut),
                        PathCommand.LineTo(r.x + tabW - cut * 1.2, r.y + tabH), PathCommand.LineTo(r.x, r.y + tabH), PathCommand.Close,
                    ),
                    tok(LABEL_BOX_BKG), Stroke(tok(LABEL_BOX_BORDER), 1.0, emptyList()),
                ),
            )
            val kw = keyword(loop.kind)
            val kr = TextRequest(kw, g.messageFontSize)
            val km = g.keywords[kw]
            if (km != null) ops.add(SceneText.centered(kr, km, r.x + tabW / 2.0, r.y + tabH / 2.0, tok(LABEL_TEXT)))
            val tr = loop.titleRequest
            val tm = loop.title
            if (tr != null && tm != null) {
                val cx = sx(x0 + conf.labelBoxWidth / 2.0 + (x1 - x0) / 2.0)
                ops.add(SceneText.placed(tr, tm, cx - tm.width / 2.0, sy(y0 + conf.boxMargin), tm.width, TextAlign.CENTER, tok(LOOP_TEXT)))
            }
            for (i in loop.sectionY.indices) {
                val sr = loop.sectionRequests[i] ?: continue
                val sm = loop.sectionTitles[i] ?: continue
                val cx = sx(x0 + (x1 - x0) / 2.0)
                ops.add(SceneText.placed(sr, sm, cx - sm.width / 2.0, sy(loop.sectionY[i] + conf.boxMargin), sm.width, TextAlign.CENTER, tok(LOOP_TEXT)))
            }
            val at = if (loop.endEvent >= 0) loop.endEvent else model.events.size
            items.add(Item(at, DrawOp.Group(e.elementId ?: "", ops)))
            elements.add(SceneElement(e.elementId ?: "", ElementKind.CLUSTER, r, HitShape.RoundedRect(r, 0.0), null, blockLabel(e), 0, null, e.range))
            orderKeys.add(loop.event)
            // Each `else`, `and` and `option` is an element too, its section, so its condition is read.
            for (i in loop.sectionEvents.indices) {
                val d = model.events.getOrNull(loop.sectionEvents[i]) ?: continue
                val top = sy(loop.sectionY[i])
                val bottom = if (i + 1 < loop.sectionY.size) sy(loop.sectionY[i + 1]) else r.y + r.height
                // An empty last section ends above its divider, as Mermaid draws it: no height, then.
                val dr = Box(r.x, top, r.width, max(0.0, bottom - top))
                elements.add(SceneElement(d.elementId ?: "", ElementKind.CLUSTER, dr, HitShape.RoundedRect(dr, 0.0), null, blockLabel(d), 0, null, d.range))
                orderKeys.add(d.index)
            }
        }
        // Notes at their event, activations after what they span, frames at their end.
        val sortedItems = items.sortedWith(Comparator { a, b -> a.at.compareTo(b.at) })
        for (it in sortedItems) layers.middle.add(it.ops)
        // `rect` blocks are elements too (after the frames), though only their fill is drawn.
        for (loop in g.loops) {
            if (loop.kind != SequenceEventKind.RECT_START) continue
            val x0 = loop.startx ?: continue
            val y0 = loop.starty ?: continue
            val x1 = loop.stopx ?: continue
            val y1 = loop.stopy ?: continue
            val e = model.events[loop.event]
            val r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            elements.add(SceneElement(e.elementId ?: "", ElementKind.CLUSTER, r, HitShape.RoundedRect(r, 0.0), null, blockLabel(e), 0, null, e.range))
            orderKeys.add(loop.event)
        }

        // Messages, on top.
        for (m in g.messages) {
            if (!control.charge(1)) return null
            val e = model.events[m.event]
            val ops = ArrayList<DrawOp>()
            val points = ArrayList<Point>()
            val labelBox = message(ids, e, m, g, ::sx, ::sy, ops, points)
            val bounds = boundsOf(points, labelBox)
            elements.add(SceneElement(e.elementId ?: "", ElementKind.EDGE, bounds, HitShape.Polyline(points, 6.0), labelBox, messageLabel(model, ids, e, m), 0, null, e.range))
            orderKeys.add(m.event)
            layers.front.add(DrawOp.Group(e.elementId ?: "", ops))
        }

        // The title (Mermaid's `title`), centred over the diagram.
        val tr = g.titleRequest
        val tm = g.title
        if (tr != null && tm != null) {
            val cx = sx((g.boundsStartX + g.boundsStopX) / 2.0)
            layers.front.add(SceneText.placed(tr, tm, cx - tm.width / 2.0, sy(g.titleY) - tm.height, tm.width, TextAlign.CENTER, tok(Tokens.TITLE_COLOR)))
        }

        // Elements in the table's order (participants, notes, messages, blocks, boxes), with reading order.
        val ordered = orderElements(elements, orderKeys)
        val ops = ArrayList<DrawOp>(layers.back.size + layers.middle.size + layers.front.size)
        ops.addAll(layers.back)
        ops.addAll(layers.middle)
        ops.addAll(layers.front)
        val source = theme.sources.overrides(model.sourceTheme)
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        var stickyBottom = 0.0
        for (a in g.actors) if (a.shown && model.participants[a.index].createdAt == null) stickyBottom = max(stickyBottom, sy(a.starty + a.height))
        val sticky = if (header.isEmpty()) null else StickyHeader(0.0, min(stickyBottom + conf.boxMargin, g.height), header)
        val title = model.accTitle ?: model.title ?: model.frontmatterTitle
        return Scene(g.width, g.height, light, dark, ops, ordered, report, title, model.accDescr, source, sticky)
    }

    /** The element table: participants, notes, messages, blocks, boxes; reading order participants, then source order. */
    private fun orderElements(elements: List<SceneElement>, keys: List<Int>): List<SceneElement> {
        val idx = ArrayList<Int>(elements.size)
        for (i in elements.indices) idx.add(i)
        val byReading = idx.sortedWith(Comparator { a, b -> if (keys[a] != keys[b]) keys[a].compareTo(keys[b]) else a.compareTo(b) })
        val reading = IntArray(elements.size)
        for (r in byReading.indices) reading[byReading[r]] = r
        fun rank(e: SceneElement): Int = when {
            e.id.startsWith("participant:") -> 0
            e.id.startsWith("note:") -> 1
            e.id.startsWith("message:") -> 2
            e.id.startsWith("block:") -> 3
            else -> 4
        }
        val table = idx.sortedWith(Comparator { a, b ->
            val ra = rank(elements[a])
            val rb = rank(elements[b])
            if (ra != rb) ra.compareTo(rb) else a.compareTo(b)
        })
        val out = ArrayList<SceneElement>(elements.size)
        for (i in table) {
            val e = elements[i]
            out.add(SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, reading[i], e.parent, e.sourceRange, e.click, e.tooltip))
        }
        // Blocks were added in end order; the table lists them by their start.
        val blocks = out.filter { it.id.startsWith("block:") }.sortedWith(Comparator { a, b -> blockIndex(a.id).compareTo(blockIndex(b.id)) })
        val result = ArrayList<SceneElement>(out.size)
        for (e in out) if (!e.id.startsWith("block:") && !e.id.startsWith("box:")) result.add(e)
        result.addAll(blocks)
        for (e in out) if (e.id.startsWith("box:")) result.add(e)
        return result
    }

    private fun blockIndex(id: String): Int = id.substring(6).toIntOrNull() ?: 0

    // ---- participants ----

    private const val GLYPH_BAND = 44.0
    private const val GAP = 6.0

    /** cos 172.5 degrees and sin 172.5 degrees (the control marker's orient), as -cos 7.5 and sin 7.5. */
    private const val CONTROL_COS = -0.9914448613738104
    private const val CONTROL_SIN = 0.13052619222005157

    /** One participant's header or footer (svgDraw.js drawActorType…), at ([x], [y]) in scene points. */
    private fun participant(
        p: SequenceParticipant,
        a: SeqActorGeo,
        g: SequenceGeometry,
        x: Double,
        y: Double,
        footer: Boolean,
        k: Int,
        shadow: ColorRef,
    ): List<DrawOp> {
        val ops = ArrayList<DrawOp>()
        val w = a.width
        val h = a.height
        val fill = tok(actorFill(k))
        // Mermaid's `.actor` outline is the theme's strokeWidth (2 in redux-color).
        val stroke = Stroke(tok(Tokens.clusterBorder(k)), 2.0, emptyList())
        // The `.actor-man circle, line` rule fills the actor, boundary and control circles with actorBkg.
        val manFill = tok(Tokens.MAIN_BKG)
        val center = x + w / 2.0
        val textH = a.label?.height ?: 0.0
        // The band model (actorBands.ts): header bands from the row's datum, footer bands down from its top.
        val glyphBottom: Double
        val labelCenter: Double
        if (footer) {
            glyphBottom = y + GAP + GLYPH_BAND
            labelCenter = glyphBottom + GAP + textH / 2.0
        } else {
            val datum = y + h
            labelCenter = datum - GAP - textH / 2.0
            glyphBottom = datum - GAP - textH - GAP
        }
        var boxLabel = true
        val sx = 4.0
        when (p.type) {
            "actor" -> {
                boxLabel = false
                val scale = GLYPH_BAND / 65.0
                fun gy(off: Double): Double = glyphBottom - (60.0 - off) * scale
                fun gx(off: Double): Double = center + off * scale
                val s = Stroke(tok(Tokens.clusterBorder(k)), 2.0, emptyList())
                ops.add(line(center, gy(25.0), center, gy(45.0), s))
                ops.add(line(gx(-18.0), gy(33.0), gx(18.0), gy(33.0), s))
                ops.add(line(gx(-18.0), gy(60.0), center, gy(45.0), s))
                ops.add(line(center, gy(45.0), gx(16.0), gy(60.0), s))
                val r = 15.0 * scale
                ops.add(DrawOp.Ellipse(center, gy(10.0), r, r, manFill, s))
            }
            "boundary" -> {
                boxLabel = false
                val r = 22.0
                val cy = glyphBottom - r
                ops.add(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, null))
                ops.add(line(center - r * 2.5, cy, center - 15.0, cy, stroke))
                ops.add(line(center - r * 2.5, cy - 10.0, center - r * 2.5, cy + 10.0, stroke))
                ops.add(DrawOp.Ellipse(center, cy, r, r, manFill, stroke))
            }
            "control" -> {
                boxLabel = false
                val r = 22.0
                val cy = glyphBottom - r
                ops.add(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, null))
                ops.add(DrawOp.Ellipse(center, cy, r, r, manFill, stroke))
                // The arrowhead on the circle's top: Mermaid's `filled-head-control` marker on a zero-length
                // line at (center, cy - r). The line's stroke-width is 2 (the unscoped `line` rule), so the
                // marker (markerUnits strokeWidth) is scaled by 2, outline 1.2 -> 2.4, turned 172.5 degrees.
                val hx = center
                val hy = cy - r
                ops.add(
                    DrawOp.Path(
                        listOf(
                            PathCommand.MoveTo(hx + controlHeadX(14.4, 5.6), hy + controlHeadY(14.4, 5.6)),
                            PathCommand.LineTo(hx + controlHeadX(7.2, 10.4), hy + controlHeadY(7.2, 10.4)),
                            PathCommand.LineTo(hx + controlHeadX(8.8, 5.6), hy + controlHeadY(8.8, 5.6)),
                            PathCommand.LineTo(hx + controlHeadX(7.2, 0.8), hy + controlHeadY(7.2, 0.8)),
                            PathCommand.Close,
                        ),
                        fill, Stroke(tok(Tokens.clusterBorder(k)), 2.4, emptyList()),
                    ),
                )
            }
            "entity" -> {
                boxLabel = false
                val r = 22.0
                val cy = glyphBottom - r
                ops.add(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, null))
                ops.add(DrawOp.Ellipse(center, cy, r, r, fill, stroke))
                ops.add(line(center - r, cy + r, center + r, cy + r, stroke))
            }
            "database" -> {
                boxLabel = false
                val cw = w / 3.0
                val rx = cw / 2.0
                val ry = rx / (2.5 + cw / 50.0)
                val left = x + cw
                val top = glyphBottom - GLYPH_BAND
                ops.add(cylinder(left + sx, top + sx, cw, GLYPH_BAND, rx, ry, shadow, null, false))
                ops.add(cylinder(left, top, cw, GLYPH_BAND, rx, ry, fill, stroke, false))
                ops.add(ellipse(left + rx, top + ry, rx, ry, null, stroke))
            }
            "collections" -> {
                val offset = 6.0
                ops.add(DrawOp.Rect(x + sx, y + sx, w, h - offset, 0.0, shadow, null))
                ops.add(DrawOp.Rect(x, y, w, h - offset, 0.0, fill, stroke))
                ops.add(DrawOp.Rect(x - offset, y + offset, w, h - offset, 0.0, fill, stroke))
                label(a, x - offset, y + offset, w, h - offset, ops)
                return ops
            }
            "queue" -> {
                val ry = h / 2.0
                val rx = ry / (2.5 + h / 50.0)
                ops.add(cylinder(x + sx, y + sx, w, h, rx, ry, shadow, null, true))
                ops.add(cylinder(x, y, w, h, rx, ry, fill, stroke, true))
                ops.add(ellipse(x + w - rx, y + ry, rx, ry, null, stroke))
            }
            else -> {
                ops.add(DrawOp.Rect(x + sx, y + sx, w, h, 6.0, shadow, null))
                ops.add(DrawOp.Rect(x, y, w, h, 6.0, fill, stroke))
            }
        }
        if (boxLabel) {
            label(a, x, y, w, h, ops)
        } else {
            val req = a.labelRequest
            val m = a.label
            if (req != null && m != null) ops.add(SceneText.centered(req, m, center, labelCenter, tok(ACTOR_TEXT)))
        }
        return ops
    }

    private fun label(a: SeqActorGeo, x: Double, y: Double, w: Double, h: Double, ops: MutableList<DrawOp>) {
        val req = a.labelRequest ?: return
        val m = a.label ?: return
        ops.add(SceneText.centered(req, m, x + w / 2.0, y + h / 2.0, tok(ACTOR_TEXT)))
    }

    /**
     * A point of Mermaid's control marker path (marker coordinates) as an offset from the marker's anchor:
     * minus the reference point (11, 5.8), scaled by the line's stroke-width 2, rotated by orient 172.5 degrees.
     * The rotation uses precomputed constants (cos 172.5 = -cos 7.5, sin 172.5 = sin 7.5), no trigonometry.
     */
    private fun controlHeadX(px: Double, py: Double): Double = CONTROL_COS * (2.0 * (px - 11.0)) - CONTROL_SIN * (2.0 * (py - 5.8))

    private fun controlHeadY(px: Double, py: Double): Double = CONTROL_SIN * (2.0 * (px - 11.0)) + CONTROL_COS * (2.0 * (py - 5.8))

    private fun line(x1: Double, y1: Double, x2: Double, y2: Double, s: Stroke): DrawOp =
        DrawOp.Path(listOf(PathCommand.MoveTo(x1, y1), PathCommand.LineTo(x2, y2)), null, s)

    /** The quarter-ellipse cubic's control distance. */
    private const val KAPPA = 0.5522847498307936

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, fill: ColorRef?, stroke: Stroke?): DrawOp =
        DrawOp.Ellipse(cx, cy, rx, ry, fill, stroke)

    /**
     * A cylinder: [horizontal] lies on its side (queue: elliptical caps left and right, [rx] across
     * and [ry] high), otherwise stands up (database: caps on top and bottom, [rx] wide, [ry] high).
     */
    private fun cylinder(x: Double, y: Double, w: Double, h: Double, rx: Double, ry: Double, fill: ColorRef?, stroke: Stroke?, horizontal: Boolean): DrawOp {
        val c = ArrayList<PathCommand>()
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        if (horizontal) {
            val cy = y + h / 2.0
            val l = x + rx
            val r = x + w - rx
            c.add(PathCommand.MoveTo(l, y))
            c.add(PathCommand.LineTo(r, y))
            c.add(PathCommand.CubicTo(r + kx, y, r + rx, cy - ky, r + rx, cy))
            c.add(PathCommand.CubicTo(r + rx, cy + ky, r + kx, y + h, r, y + h))
            c.add(PathCommand.LineTo(l, y + h))
            c.add(PathCommand.CubicTo(l - kx, y + h, l - rx, cy + ky, l - rx, cy))
            c.add(PathCommand.CubicTo(l - rx, cy - ky, l - kx, y, l, y))
            c.add(PathCommand.Close)
        } else {
            val cx = x + w / 2.0
            val t = y + ry
            val b = y + h - ry
            c.add(PathCommand.MoveTo(x, t))
            c.add(PathCommand.CubicTo(x, t - ky, cx - kx, y, cx, y))
            c.add(PathCommand.CubicTo(cx + kx, y, x + w, t - ky, x + w, t))
            c.add(PathCommand.LineTo(x + w, b))
            c.add(PathCommand.CubicTo(x + w, b + ky, cx + kx, y + h, cx, y + h))
            c.add(PathCommand.CubicTo(cx - kx, y + h, x, b + ky, x, b))
            c.add(PathCommand.Close)
        }
        return DrawOp.Path(c, fill, stroke)
    }

    // ---- messages ----

    /** Draws one message into [ops] (line, heads, circles, number, text); returns its text box. */
    private fun message(
        ids: SequenceIds,
        e: SequenceEvent,
        m: SeqMessageGeo,
        g: SequenceGeometry,
        sx: (Double) -> Double,
        sy: (Double) -> Double,
        ops: MutableList<DrawOp>,
        points: MutableList<Point>,
    ): Box? {
        val conf = g.conf
        val kind = e.kind
        val dash = if (SequenceKinds.isDotted(kind)) listOf(3.0, 3.0) else emptyList()
        val stroke = Stroke(tok(SIGNAL), 1.5, dash)
        val signal = tok(SIGNAL)
        val bg = tok(Tokens.BACKGROUND)
        val y = sy(m.lineStartY)
        val numbered = m.sequenceVisible || conf.showSequenceNumbers
        val reverse = SequenceKinds.isReverse(kind)
        val bidirectional = SequenceKinds.isBidirectional(kind)
        val endHead = endMarker(kind)
        val startHead = startMarker(kind)
        val textWidth = m.text?.width ?: 0.0
        if (m.startx == m.stopx) {
            val startx = sx(m.startx)
            val lineStartX = startx + if (numbered && (reverse || bidirectional)) 10.0 else 0.0
            val commands = ArrayList<PathCommand>()
            commands.add(PathCommand.MoveTo(lineStartX, y))
            var dx: Double
            var dy: Double
            val endX = startx
            val endY: Double
            if (conf.rightAngles) {
                val far = startx + max(conf.width / 2.0, textWidth / 2.0)
                commands.add(PathCommand.LineTo(far, y))
                commands.add(PathCommand.LineTo(far, y + 25.0))
                commands.add(PathCommand.LineTo(startx, y + 25.0))
                points.add(Point(lineStartX, y))
                points.add(Point(far, y))
                points.add(Point(far, y + 25.0))
                points.add(Point(startx, y + 25.0))
                endY = y + 25.0
                dx = -1.0
                dy = 0.0
            } else {
                commands.add(PathCommand.CubicTo(lineStartX + 60.0, y - 10.0, startx + 60.0, y + 30.0, startx, y + 20.0))
                points.add(Point(lineStartX, y))
                points.add(Point(lineStartX + 45.0, y + 2.0))
                points.add(Point(startx + 45.0, y + 18.0))
                points.add(Point(startx, y + 20.0))
                endY = y + 20.0
                val l = sqrt(60.0 * 60.0 + 10.0 * 10.0)
                dx = -60.0 / l
                dy = -10.0 / l
            }
            ops.add(DrawOp.Path(commands, null, stroke))
            if (endHead != null) ops.addAll(SceneMarkers.place(endHead, endX, endY, dx, dy, signal, bg, 1.5).ops)
            if (startHead != null) {
                // The head at the start points back along the first segment.
                ops.addAll(SceneMarkers.place(startHead, lineStartX, y, -1.0, 0.0, signal, bg, 1.5).ops)
            }
            centralCircles(ids, e, m, g, sx, y, numbered, ops)
        } else {
            var x1 = sx(m.startx)
            var x2 = sx(m.stopx)
            if (numbered) {
                // drawMessage's autonumber offsets: the line starts after the number's circle.
                val radius = 6.0
                val central = e.centralConnection != null
                val dualOrReverse = e.centralConnection == SequenceEventKind.CENTRAL_CONNECTION_DUAL ||
                    e.centralConnection == SequenceEventKind.CENTRAL_CONNECTION_REVERSE
                if (bidirectional) {
                    x1 = if (m.startx < m.stopx) {
                        sx(m.startx + radius * 2.0)
                    } else {
                        sx(m.startx - radius + (if (central) -5.0 else 0.0) + (if (dualOrReverse) -7.5 else 0.0))
                    }
                } else if (reverse) {
                    var stop = if (m.stopx > m.startx) m.stopx - 2.0 * radius else m.stopx - radius
                    var start = m.startx
                    if (m.stopx <= m.startx && dualOrReverse) start += -7.5
                    stop += if (central) 15.0 else 0.0
                    x2 = sx(stop)
                    x1 = sx(start)
                } else {
                    x1 = sx(m.startx + radius)
                }
            }
            val line = listOf(Point(x1, y), Point(x2, y))
            points.addAll(line)
            ops.addAll(lineWithHeads(line, stroke, startHead, endHead, signal, bg))
            centralCircles(ids, e, m, g, sx, y, numbered, ops)
        }
        if (numbered) {
            val isSelf = m.startx == m.stopx
            val toRight = m.startx <= m.stopx
            val ax = when {
                isSelf -> m.fromBounds + 1.0
                reverse -> if (toRight) m.toBounds - 1.0 else m.fromBounds + 1.0
                else -> if (toRight) m.fromBounds + 1.0 else m.toBounds - 1.0
            }
            val label = JsNumber.string(m.sequenceIndex)
            val size = numberSize(label)
            // The marker's circle (radius 6) scales with the line's stroke, 2 by the `.actor-man circle, line` rule.
            ops.add(DrawOp.Ellipse(sx(ax), y, 12.0, 12.0, signal, null))
            val nm = g.numbers[label]
            if (nm != null) ops.add(SceneText.centered(TextRequest(label, size), nm, sx(ax), y, tok(SEQUENCE_NUMBER)))
        }
        // The text above the line: drawText puts its first line 15 below the message's top, and
        // drawMessage's dy of 1em moves it down one font size more (dominant-baseline middle).
        val req = m.textRequest ?: return null
        val tm = m.text ?: return null
        val lines = if (tm.lines.isEmpty()) 1 else tm.lines.size
        val lineHeight = tm.height / lines
        val left = sx(min(m.startx, m.stopx))
        val width = abs(m.stopx - m.startx)
        val top = sy(m.starty + 15.0 + g.messageFontSize) - lineHeight / 2.0
        val align = alignOf(conf.messageAlign)
        val text = when (align) {
            TextAlign.CENTER -> SceneText.placed(req, tm, left + width / 2.0 - tm.width / 2.0, top, tm.width, TextAlign.CENTER, tok(SIGNAL_TEXT))
            TextAlign.LEFT -> SceneText.placed(req, tm, left + conf.wrapPadding, top, tm.width, TextAlign.LEFT, tok(SIGNAL_TEXT))
            TextAlign.RIGHT -> SceneText.placed(req, tm, left + width - conf.wrapPadding - tm.width, top, tm.width, TextAlign.RIGHT, tok(SIGNAL_TEXT))
        }
        ops.add(text)
        return text.box
    }

    /** A straight message line with its heads; a head at the start points back along the line. */
    private fun lineWithHeads(points: List<Point>, stroke: Stroke, start: MarkerKind?, end: MarkerKind?, line: ColorRef, bg: ColorRef): List<DrawOp> {
        val a = points[0]
        val b = points[points.size - 1]
        val ops = ArrayList<DrawOp>()
        ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(a.x, a.y), PathCommand.LineTo(b.x, b.y)), null, stroke))
        val dx = if (b.x >= a.x) 1.0 else -1.0
        if (end != null) ops.addAll(SceneMarkers.place(end, b.x, b.y, dx, 0.0, line, bg, 1.5).ops)
        if (start != null) ops.addAll(SceneMarkers.place(start, a.x, a.y, -dx, 0.0, line, bg, 1.5).ops)
        return ops
    }

    /** drawCentralConnection: the circles at a central connection's ends. */
    private fun centralCircles(
        ids: SequenceIds,
        e: SequenceEvent,
        m: SeqMessageGeo,
        g: SequenceGeometry,
        sx: (Double) -> Double,
        y: Double,
        numbered: Boolean,
        ops: MutableList<DrawOp>,
    ) {
        val cc = e.centralConnection ?: return
        val from = g.actors.getOrNull(ids.indexOf(e.from)) ?: return
        val to = g.actors.getOrNull(ids.indexOf(e.to)) ?: return
        var fromCenter = from.x + from.width / 2.0
        var toCenter = to.x + to.width / 2.0
        val toRight = fromCenter <= toCenter
        val reverse = SequenceKinds.isReverse(e.kind)
        fun offset(right: Boolean, rev: Boolean): Double {
            val base = if (right) 16.5 else -16.5
            return if (rev) -base else base
        }
        if (numbered) {
            when (cc) {
                SequenceEventKind.CENTRAL_CONNECTION -> if (reverse) toCenter += offset(toRight, true)
                SequenceEventKind.CENTRAL_CONNECTION_REVERSE -> if (!reverse) fromCenter += offset(toRight, false)
                else -> if (reverse) toCenter += offset(toRight, true) else fromCenter += offset(toRight, false)
            }
        }
        val stroke = Stroke(tok(SIGNAL), 1.5, emptyList())
        val bg = tok(Tokens.BACKGROUND)
        if (cc != SequenceEventKind.CENTRAL_CONNECTION_REVERSE) ops.add(DrawOp.Ellipse(sx(toCenter), y, 5.0, 5.0, bg, stroke))
        if (cc != SequenceEventKind.CENTRAL_CONNECTION) ops.add(DrawOp.Ellipse(sx(fromCenter), y, 5.0, 5.0, bg, stroke))
    }

    private fun endMarker(k: SequenceEventKind): MarkerKind? = when (k) {
        SequenceEventKind.SOLID, SequenceEventKind.DOTTED, SequenceEventKind.BIDIRECTIONAL_SOLID, SequenceEventKind.BIDIRECTIONAL_DOTTED ->
            MarkerKind.SEQUENCE_ARROW
        SequenceEventKind.SOLID_POINT, SequenceEventKind.DOTTED_POINT -> MarkerKind.SEQUENCE_ASYNC
        SequenceEventKind.SOLID_CROSS, SequenceEventKind.DOTTED_CROSS -> MarkerKind.SEQUENCE_CROSS
        SequenceEventKind.SOLID_TOP, SequenceEventKind.SOLID_TOP_DOTTED -> MarkerKind.SEQUENCE_HALF_TOP
        SequenceEventKind.SOLID_BOTTOM, SequenceEventKind.SOLID_BOTTOM_DOTTED -> MarkerKind.SEQUENCE_HALF_BOTTOM
        SequenceEventKind.STICK_TOP, SequenceEventKind.STICK_TOP_DOTTED -> MarkerKind.SEQUENCE_STICK_TOP
        SequenceEventKind.STICK_BOTTOM, SequenceEventKind.STICK_BOTTOM_DOTTED -> MarkerKind.SEQUENCE_STICK_BOTTOM
        else -> null
    }

    private fun startMarker(k: SequenceEventKind): MarkerKind? = when (k) {
        SequenceEventKind.BIDIRECTIONAL_SOLID, SequenceEventKind.BIDIRECTIONAL_DOTTED -> MarkerKind.SEQUENCE_ARROW
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED -> MarkerKind.SEQUENCE_HALF_BOTTOM
        SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED -> MarkerKind.SEQUENCE_HALF_TOP
        SequenceEventKind.STICK_ARROW_TOP_REVERSE, SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED -> MarkerKind.SEQUENCE_STICK_BOTTOM
        SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED -> MarkerKind.SEQUENCE_STICK_TOP
        else -> null
    }

    // ---- text helpers ----

    /** The size Mermaid draws an autonumber in: 12, or smaller for a long one. */
    fun numberSize(label: String): Double = if (label.length > 5) 7.0 else if (label.length > 3) 9.0 else 12.0

    fun keyword(kind: SequenceEventKind): String = when (kind) {
        SequenceEventKind.LOOP_START -> "loop"
        SequenceEventKind.ALT_START -> "alt"
        SequenceEventKind.OPT_START -> "opt"
        SequenceEventKind.PAR_START, SequenceEventKind.PAR_OVER_START -> "par"
        SequenceEventKind.CRITICAL_START -> "critical"
        SequenceEventKind.BREAK_START -> "break"
        SequenceEventKind.ALT_ELSE -> "else"
        SequenceEventKind.PAR_AND -> "and"
        SequenceEventKind.CRITICAL_OPTION -> "option"
        else -> "rect"
    }

    private fun alignOf(s: String): TextAlign = when (s) {
        "left" -> TextAlign.LEFT
        "right" -> TextAlign.RIGHT
        else -> TextAlign.CENTER
    }

    /** A `box` or `rect` colour as written, or null when it is none or [sources] drop the source's colours. */
    private fun literalColor(css: String, sources: SourceFilter): ColorRef? {
        val c = ThemeColor.parse(css) ?: return null
        return ColorRef.Literal(sources.color(c.toRgba()) ?: return null)
    }

    private fun boundsOf(points: List<Point>, label: Box?): Box {
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        for (p in points) {
            x0 = min(x0, p.x)
            y0 = min(y0, p.y)
            x1 = max(x1, p.x)
            y1 = max(y1, p.y)
        }
        if (label != null) {
            x0 = min(x0, label.x)
            y0 = min(y0, label.y)
            x1 = max(x1, label.x + label.width)
            y1 = max(y1, label.y + label.height)
        }
        if (x0 > x1) return Box(0.0, 0.0, 0.0, 0.0)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    // ---- accessibility ----

    fun speakable(s: String): String = LabelText.oneLine(MermaidLexing.breakLines(s))

    /** "Alice to Bob: Hello", with its number when numbered. */
    fun messageLabel(model: SequenceModel, ids: SequenceIds, e: SequenceEvent, m: SeqMessageGeo?): String {
        val text = speakable(e.text ?: "")
        val base = ids.name(e.from) + " to " + ids.name(e.to)
        val numbered = m != null && (m.sequenceVisible || model.config.showSequenceNumbers)
        val prefix = if (numbered && m != null) JsNumber.string(m.sequenceIndex) + ". " else ""
        return prefix + if (text.isEmpty()) base else "$base: $text"
    }

    /** "Note over Alice and Bob: text". */
    fun noteLabel(ids: SequenceIds, e: SequenceEvent): String {
        val where = when (e.placement) {
            SequenceNotePlacement.LEFT_OF -> "left of"
            SequenceNotePlacement.RIGHT_OF -> "right of"
            else -> "over"
        }
        val who = if (e.from != e.to) ids.name(e.from) + " and " + ids.name(e.to) else ids.name(e.from)
        val text = speakable(e.text ?: "")
        return "Note $where $who" + if (text.isEmpty()) "" else ": $text"
    }

    /** "loop: Every minute", "else: bad". */
    fun blockLabel(e: SequenceEvent): String {
        val text = speakable(e.text ?: "")
        val kw = keyword(e.kind)
        return if (text.isEmpty() || e.kind == SequenceEventKind.RECT_START) kw else "$kw: $text"
    }

    private fun min(a: Double, b: Double): Double = kotlin.math.min(a, b)

    private fun max(a: Double, b: Double): Double = kotlin.math.max(a, b)

    private fun abs(a: Double): Double = kotlin.math.abs(a)


    private fun sqrt(a: Double): Double = kotlin.math.sqrt(a)
}

/**
 * A sequence diagram's participants by id, made once per scene: every message and note names its
 * participants, and a scan of them for each was quadratic in a diagram with thousands of both.
 */
internal class SequenceIds(private val model: SequenceModel) {
    private val index = HashMap<String, Int>() // lookup only, never iterated
    private val spoken = arrayOfNulls<String>(model.participants.size)

    init {
        for (i in model.participants.indices) {
            val id = model.participants[i].id
            if (!index.containsKey(id)) index[id] = i
        }
    }

    /** The index of the first participant with [id] ([SequenceModel.participant]'s), or -1. */
    fun indexOf(id: String?): Int = if (id == null) -1 else index[id] ?: -1

    /** [id] as a screen reader hears it: its participant's label on one line, else [id] itself; "" for none. */
    fun name(id: String?): String {
        if (id == null) return ""
        val i = index[id] ?: return id
        return spoken[i] ?: SequenceScene.speakable(model.participants[i].label).also { spoken[i] = it }
    }
}
