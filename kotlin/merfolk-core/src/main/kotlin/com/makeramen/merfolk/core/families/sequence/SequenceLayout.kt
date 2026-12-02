package com.makeramen.merfolk.core

// The sequence diagram layout: Mermaid 12.2.0's sequenceRenderer.ts arithmetic under the `neo` look
// (its `bounds` model, getMaxMessageWidthPerActor, calculateActorMargins, addActorRenderingData,
// calculateLoopBounds, buildMessageModel, buildNoteModel, boundMessage, drawNote's bounds, the
// activations, adjustCreatedDestroyedData, the footer row, the boxes and the final view box), with
// merfolk's text measurement in place of the browser's. Internal. Port changes line by line to
// SequenceLayout.swift. Arithmetic, floor and the allowed functions only (tools/check-float-ops.sh),
// in the same order as Mermaid's code.
//
// Mermaid's sequenceRenderer.ts and svgDraw.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence;
// see THIRD_PARTY_NOTICES.md.
//
// Where Mermaid's maths gives NaN or crashes (an empty block, an activation on a participant no
// statement declared), merfolk draws what it can: the conformance README's sequence choices.

/** Measures one text: the layout's only use of the host measurer. */
internal fun interface SequenceMeasure {
    fun measure(request: TextRequest): TextMeasurement
}

/** One participant's place: the header box (and the footer, when mirrored) and its lifeline. */
internal class SeqActorGeo(val index: Int) {
    var x = 0.0
    var width = 0.0
    var height = 0.0
    var margin: Double? = null
    var starty = 0.0
    var stopy: Double? = null
    var labelRequest: TextRequest? = null
    var label: TextMeasurement? = null
    var shown = true
    var lifelineEnd = 0.0
    var footerY: Double? = null
}

internal class SeqBoxGeo(val index: Int) {
    var x = 0.0
    var y = 0.0
    var width = 0.0
    var height = 0.0
    var margin = 0.0
    var startx = 0.0
    var starty = 0.0
    var stopx = 0.0
    var stopy = 0.0
    var nameRequest: TextRequest? = null
    var name: TextMeasurement? = null
    var textMaxHeight = 0.0
}

/** A message: its line (or self-message loop), its text and its number. */
internal class SeqMessageGeo(val event: Int) {
    var startx = 0.0
    var stopx = 0.0
    var starty = 0.0
    var stopy = 0.0
    var height = 0.0
    var width = 0.0
    var lineStartY = 0.0
    var fromBounds = 0.0
    var toBounds = 0.0
    var textRequest: TextRequest? = null
    var text: TextMeasurement? = null
    var sequenceIndex = 0.0
    var sequenceVisible = false
}

internal class SeqNoteGeo(val event: Int) {
    var startx = 0.0
    var starty = 0.0
    var stopx = 0.0
    var stopy = 0.0
    var width = 0.0
    var height = 0.0
    var textRequest: TextRequest? = null
    var text: TextMeasurement? = null
}

/** A block (`loop`, `alt`, …, `rect`): Mermaid's loop model, with its sections. */
internal class SeqLoopGeo(val event: Int, val kind: SequenceEventKind) {
    var startx: Double? = null
    var starty: Double? = null
    var stopx: Double? = null
    var stopy: Double? = null
    var titleRequest: TextRequest? = null
    var title: TextMeasurement? = null
    var fill: String? = null
    val sectionY = ArrayList<Double>()
    val sectionEvents = ArrayList<Int>()
    val sectionRequests = ArrayList<TextRequest?>()
    val sectionTitles = ArrayList<TextMeasurement?>()
    var endEvent = -1
}

internal class SeqActivationGeo(val actor: Int) {
    var startx = 0.0
    var starty: Double? = null
    var stopx = 0.0
    var endY = 0.0
    var drawn = false
    var depth = 0

    /** The least [startx] and the greatest [stopx] of this activation and those under it on its actor. */
    var lowest = 0.0
    var highest = 0.0

    /** The first bounds update ([SequenceLayout]'s log of them) not yet in [starty]. */
    var since = 0
}

/** Everything the scene draws, in Mermaid's diagram coordinates; [originX], [originY] are the view box's corner. */
internal class SequenceGeometry(
    val actors: List<SeqActorGeo>,
    val boxes: List<SeqBoxGeo>,
    val messages: List<SeqMessageGeo>,
    val notes: List<SeqNoteGeo>,
    val loops: List<SeqLoopGeo>,
    val activations: List<SeqActivationGeo>,
    val originX: Double,
    val originY: Double,
    val width: Double,
    val height: Double,
    val titleRequest: TextRequest?,
    val title: TextMeasurement?,
    val titleY: Double,
    val boundsStartX: Double,
    val boundsStopX: Double,
    val conf: SequenceConfig,
    val rowHeight: Double,
    val messageFontSize: Double,
    /** Block keywords (`loop`, `alt`, …) and autonumber labels, measured for the label tabs and number circles. */
    val keywords: Map<String, TextMeasurement>,
    val numbers: Map<String, TextMeasurement>,
)

internal class SequenceLayout(
    private val model: SequenceModel,
    private val measurer: SequenceMeasure,
    private val conf0: SequenceConfig,
    baseFontSize: Double,
    /** The phone fit's wrap: every message, note and participant name wraps, as Mermaid's `wrap: true` does. */
    private val forceWrap: Boolean,
    /** Charged for what the layout's own count of events does not cover ([endActivation]). */
    private val control: Control,
) {
    // Mermaid's setConf copies the top-level fontSize (16, here 8/7 of neo-lite's 14) onto the
    // participant, note and message fonts alike.
    private val messageFont = baseFontSize * 8.0 / 7.0
    private val actorFont = messageFont
    private val noteFont = messageFont

    private fun wraps(e: SequenceEvent): Boolean = e.wrap || forceWrap

    private fun wraps(p: SequenceParticipant): Boolean = p.wrap || forceWrap

    private val cache = HashMap<TextRequest, TextMeasurement>() // lookup only, never iterated

    /**
     * A label as Mermaid's `wrapLabel` wraps it to [maxWidth]: a word too wide for a line is broken
     * with hyphens, and a label with a line break of its own is not wrapped at all. The phone fit's
     * wrap never splits a word: a line is as wide as its widest word instead.
     */
    private fun request(text: String, size: Double, maxWidth: Double): TextRequest {
        val lines = MermaidLexing.breakLines(text)
        if (maxWidth == Double.POSITIVE_INFINITY || lines.indexOf('\n') >= 0) return TextRequest(lines, size)
        return TextRequest(lines, size, maxWidth, breakWords = !forceWrap)
    }

    private fun measure(r: TextRequest): TextMeasurement {
        val hit = cache[r]
        if (hit != null) return hit
        val m = measurer.measure(r)
        cache[r] = m
        return m
    }

    /** calculateTextDimensions: nothing for empty text. */
    private fun dims(text: String?, size: Double, maxWidth: Double = Double.POSITIVE_INFINITY): TextMeasurement? {
        if (text.isNullOrEmpty()) return null
        return measure(request(text, size, if (maxWidth > 1.0) maxWidth else 1.0))
    }

    private fun widthOf(m: TextMeasurement?): Double = m?.width ?: 0.0

    private fun heightOf(m: TextMeasurement?): Double = m?.height ?: 0.0

    // ---- Mermaid's `bounds` ----

    private var startx: Double? = null
    private var starty: Double? = null
    private var stopx: Double? = null
    private var stopy: Double? = null
    private var verticalPos = 0.0
    private val sequenceItems = ArrayList<SeqLoopGeo>()
    private val activations = ArrayList<SeqActivationGeo>()

    private fun minOf2(a: Double?, b: Double): Double = if (a == null) b else min(b, a)

    private fun maxOf2(a: Double?, b: Double): Double = if (a == null) b else max(b, a)

    private fun updateBounds(sx: Double, sy: Double, ex: Double, ey: Double) {
        val m = conf0.boxMargin
        var cnt = 0
        for (item in sequenceItems) {
            cnt++
            val n = sequenceItems.size - cnt + 1
            item.starty = minOf2(item.starty, sy - n * m)
            item.stopy = maxOf2(item.stopy, ey + n * m)
            startx = minOf2(startx, sx - n * m)
            stopx = maxOf2(stopx, ex + n * m)
            item.startx = minOf2(item.startx, sx - n * m)
            item.stopx = maxOf2(item.stopx, ex + n * m)
            starty = minOf2(starty, sy - n * m)
            stopy = maxOf2(stopy, ey + n * m)
        }
        // Mermaid updates every open activation too: activation k (from 0) takes sy - n * m into its
        // starty and ey + n * m into its stopy, with n = -k, and the diagram's startx and stopx take
        // sx - n * m and ex + n * m. Done that way, thousands of nested activations cost the square of
        // their number. So: the diagram's extremes are activation 0's (m is 0 to 1,000, so n = -k
        // only moves sx right and ex left); each activation's starty is applied when it is read or
        // its k changes ([settle]), from the least sy logged since, which is exact (adding the same
        // n * m keeps the order); its stopy is never read.
        if (activations.isNotEmpty()) {
            cnt++
            val n = sequenceItems.size - cnt + 1
            startx = minOf2(startx, sx - n * m)
            stopx = maxOf2(stopx, ex + n * m)
            logY(sy)
        }
    }

    // The sy of every bounds update while an activation is open, and the indices of its suffix
    // minima (values rising), so the least sy since any update is a binary search.
    private var yLog = DoubleArray(16)
    private var yCount = 0
    private var minima = IntArray(16)
    private var minimaCount = 0

    private fun logY(sy: Double) {
        if (yCount == yLog.size) yLog = yLog.copyOf(yCount * 2)
        if (minimaCount == minima.size) minima = minima.copyOf(minimaCount * 2)
        yLog[yCount] = sy
        while (minimaCount > 0 && !(yLog[minima[minimaCount - 1]] < sy)) minimaCount--
        minima[minimaCount++] = yCount
        yCount++
    }

    /** The least sy logged at or after update [from], or null when none was. */
    private fun leastY(from: Int): Double? {
        if (from >= yCount) return null
        var lo = 0
        var hi = minimaCount - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (minima[mid] >= from) hi = mid else lo = mid + 1
        }
        return yLog[minima[lo]]
    }

    /** Applies the updates since [act]'s last to its starty, as activation [k] (its place among the open ones). */
    private fun settle(act: SeqActivationGeo, k: Int) {
        val least = leastY(act.since)
        if (least != null) {
            val n = -k
            act.starty = minOf2(act.starty, least - n * conf0.boxMargin)
        }
        act.since = yCount
    }

    private fun insert(sx0: Double, sy0: Double, ex0: Double, ey0: Double) {
        val sx = min(sx0, ex0)
        val ex = max(sx0, ex0)
        val sy = min(sy0, ey0)
        val ey = max(sy0, ey0)
        startx = minOf2(startx, sx)
        starty = minOf2(starty, sy)
        stopx = maxOf2(stopx, ex)
        stopy = maxOf2(stopy, ey)
        updateBounds(sx, sy, ex, ey)
    }

    private fun bump(by: Double) {
        verticalPos += by
        stopy = maxOf2(stopy, verticalPos)
    }

    // ---- the actors ----

    private val actors = ArrayList<SeqActorGeo>()
    private val boxes = ArrayList<SeqBoxGeo>()
    private val byId = HashMap<String, Int>() // lookup only, never iterated
    private var rowHeight = 0.0

    private fun actor(id: String?): SeqActorGeo? {
        if (id == null) return null
        val i = byId[id] ?: return null
        return actors[i]
    }

    private fun participant(i: Int): SequenceParticipant = model.participants[i]

    /** Each actor's open activations, oldest first: Mermaid ends an actor's latest, so each is a stack. */
    private val stacks = ArrayList<ArrayList<SeqActivationGeo>>()

    private fun actorActivations(id: Int): Int = stacks[id].size

    /** Opens [act]: on its actor's stack, with the extremes of the stack so far, and last among the open ones. */
    private fun push(act: SeqActivationGeo) {
        val stack = stacks[act.actor]
        act.lowest = act.startx
        act.highest = act.stopx
        if (stack.isNotEmpty()) {
            val under = stack[stack.size - 1]
            act.lowest = min(under.lowest, act.startx)
            act.highest = max(under.highest, act.stopx)
        }
        act.since = yCount
        stack.add(act)
        activations.add(act)
    }

    /** activationBounds: the lifeline's x and the stacked activations on it. */
    private fun activationBounds(a: SeqActorGeo): DoubleArray {
        var left = a.x + a.width / 2.0 - 1.0
        var right = a.x + a.width / 2.0 + 1.0
        val stack = stacks[a.index]
        if (stack.isNotEmpty()) {
            val top = stack[stack.size - 1]
            left = min(left, top.lowest)
            right = max(right, top.highest)
        }
        return doubleArrayOf(left, right)
    }

    fun run(): SequenceGeometry {
        val conf = conf0
        for (i in model.participants.indices) {
            actors.add(SeqActorGeo(i))
            stacks.add(ArrayList())
            byId[model.participants[i].id] = i
        }
        for (i in model.boxes.indices) boxes.add(SeqBoxGeo(i))

        val events = model.events
        val messageWidths = maxMessageWidthPerActor()
        rowHeight = actorMargins(messageWidths)

        val hasBoxes = boxes.isNotEmpty()
        var hasBoxTitles = false
        for (b in model.boxes) if (!b.name.isNullOrEmpty()) hasBoxTitles = true
        if (hasBoxes) {
            bump(conf.boxMargin)
            if (hasBoxTitles) bump(boxes[0].textMaxHeight)
        }

        // hideUnusedParticipants: only the participants a message, note or activation names.
        val keys = ArrayList<Int>()
        if (conf.hideUnusedParticipants) {
            val used = HashSet<String>() // lookup only, never iterated
            for (e in events) {
                e.from?.let { used.add(it) }
                e.to?.let { used.add(it) }
            }
            for (i in actors.indices) {
                if (participant(i).id in used) keys.add(i) else actors[i].shown = false
            }
        } else {
            for (i in actors.indices) keys.add(i)
        }
        addActorRenderingData(keys)
        val loopWidths = calculateLoopBounds()

        // The events, in order.
        var sequenceIndex = 1.0
        var sequenceStep = 1.0
        // The database's showSequenceNumbers, which `autonumber` turns on and off; the scene also
        // numbers every message when the config's showSequenceNumbers is set.
        var numbersVisible = false
        val messages = ArrayList<SeqMessageGeo>()
        val notes = ArrayList<SeqNoteGeo>()
        val loops = ArrayList<SeqLoopGeo>()
        val drawnActivations = ArrayList<SeqActivationGeo>()
        for (index in events.indices) {
            val e = events[index]
            when {
                e.kind == SequenceEventKind.NOTE -> {
                    val note = noteModels[index]
                    if (note != null) {
                        drawNote(note)
                        notes.add(note)
                    }
                }
                e.kind == SequenceEventKind.ACTIVE_START || e.kind == SequenceEventKind.CENTRAL_CONNECTION ||
                    e.kind == SequenceEventKind.CENTRAL_CONNECTION_REVERSE -> newActivation(e)
                e.kind == SequenceEventKind.ACTIVE_END -> activeEnd(e, verticalPos)?.let { drawnActivations.add(it) }
                e.kind == SequenceEventKind.RECT_START -> {
                    val fill = e.text ?: ""
                    loopStart(loopWidths, e, conf.boxMargin, conf.boxMargin, SeqLoopGeo(index, e.kind).also { it.fill = fill })
                }
                SequenceKinds.isBlockStart(e.kind) -> {
                    loopStart(loopWidths, e, conf.boxMargin, conf.boxMargin + conf.boxTextMargin, SeqLoopGeo(index, e.kind))
                    // PAR_START, PAR_OVER_START: saveVerticalPos, which does nothing (no loop sets `overlap`).
                }
                SequenceKinds.isDivider(e.kind) -> section(loopWidths, e, conf.boxMargin + conf.boxTextMargin, conf.boxMargin)
                SequenceKinds.isBlockEnd(e.kind) -> {
                    val loop = if (sequenceItems.isEmpty()) null else sequenceItems.removeAt(sequenceItems.size - 1)
                    if (loop != null) {
                        loop.endEvent = index
                        loops.add(loop)
                        // An empty block has no bounds (Mermaid's NaN); it moves nothing.
                        val s = loop.stopy
                        if (s != null) bump(s - verticalPos)
                    }
                }
                e.kind == SequenceEventKind.AUTONUMBER -> {
                    val start = e.autonumberStart
                    val step = e.autonumberStep
                    if (start != null && start != 0.0) sequenceIndex = start
                    if (step != null && step != 0.0) sequenceStep = step
                    numbersVisible = e.autonumberVisible
                }
                e.kind.isMessage -> {
                    val m = messageModels[index]
                    if (m != null) {
                        m.starty = verticalPos
                        m.sequenceIndex = sequenceIndex
                        m.sequenceVisible = numbersVisible
                        val lineStartY = boundMessage(m)
                        m.lineStartY = lineStartY
                        adjustCreatedDestroyed(e, m, lineStartY, index)
                        messages.add(m)
                    }
                }
            }
            if (e.kind.isMessage) {
                // Mermaid rounds to two decimals against floating point error (JavaScript's round).
                sequenceIndex = floor((sequenceIndex + sequenceStep) * 100.0 + 0.5) / 100.0
            }
        }
        // Blocks still open (lenient mode closes them in the model, so only on a hand-made model).
        while (sequenceItems.isNotEmpty()) loops.add(sequenceItems.removeAt(sequenceItems.size - 1))

        // The footer row.
        if (conf.mirrorActors) {
            bump(conf.boxMargin * 2.0)
            var maxHeight = 0.0
            for (k in keys) {
                val a = actors[k]
                if (a.stopy == null) a.stopy = verticalPos
                a.footerY = a.stopy
                maxHeight = max(maxHeight, a.height)
            }
            bump(maxHeight + conf.boxMargin)
        }

        // fixLifeLineHeights.
        for (k in keys) {
            val a = actors[k]
            val s = a.stopy
            a.lifelineEnd = when {
                !conf.mirrorActors && s != null -> s + a.height / 2.0
                conf.mirrorActors && s != null -> s
                // Mermaid leaves the line at y 2000, cut by the view box; merfolk ends it at the bottom.
                else -> -1.0
            }
        }

        // The boxes.
        for (b in placedBoxes) {
            b.height = verticalPos - b.y
            insert(b.x, b.y, b.x + b.width, b.height)
            val boxPadding = conf.boxMargin * 2.0
            b.startx = b.x - boxPadding
            b.starty = b.y - boxPadding * 0.25
            b.stopx = b.startx + b.width + 2.0 * boxPadding
            b.stopy = b.starty + b.height + boxPadding * 0.75
        }
        if (hasBoxes) bump(conf.boxMargin)

        val bx = startx ?: 0.0
        val by = starty ?: 0.0
        val ex = stopx ?: 0.0
        val ey = stopy ?: 0.0
        var height = ey - by + 2.0 * conf.diagramMarginY
        if (conf.mirrorActors) height = height - conf.boxMargin + conf.bottomMarginAdj
        val width = ex - bx + 2.0 * conf.diagramMarginX
        val title = model.title
        val titleRequest = if (title.isNullOrEmpty()) null else request(title, messageFont, Double.POSITIVE_INFINITY)
        val titleMeasured = titleRequest?.let { measure(it) }
        val extraForTitle = if (titleRequest != null) 40.0 else 0.0
        val extraForNeoActors = if (model.participants.isNotEmpty()) 30.0 else 0.0
        for (a in actors) if (a.lifelineEnd < 0.0) a.lifelineEnd = ey
        val keywords = HashMap<String, TextMeasurement>() // lookup only, never iterated
        for (loop in loops) {
            val kw = SequenceScene.keyword(loop.kind)
            if (!keywords.containsKey(kw)) keywords[kw] = measure(TextRequest(kw, messageFont))
        }
        val numbers = HashMap<String, TextMeasurement>() // lookup only, never iterated
        for (m in messages) {
            if (!(m.sequenceVisible || conf.showSequenceNumbers)) continue
            val label = JsNumber.string(m.sequenceIndex)
            if (!numbers.containsKey(label)) numbers[label] = measure(TextRequest(label, SequenceScene.numberSize(label)))
        }

        return SequenceGeometry(
            actors, boxes, messages, notes, loops, drawnActivations,
            bx - conf.diagramMarginX, -(conf.diagramMarginY + extraForTitle), width,
            height + extraForTitle + extraForNeoActors, titleRequest, titleMeasured, -25.0, bx, ex, conf, rowHeight,
            messageFont, keywords, numbers,
        )
    }

    // ---- getMaxMessageWidthPerActor ----

    private fun maxMessageWidthPerActor(): HashMap<Int, Double> {
        val conf = conf0
        val widths = HashMap<Int, Double>() // lookup only; each key is read by actorMargins on its own
        fun raise(i: Int?, w: Double) {
            if (i == null) return
            widths[i] = max(widths[i] ?: 0.0, w)
        }
        for (e in model.events) {
            val toIndex = byId[e.to ?: continue] ?: continue
            val fromIndex = byId[e.from ?: continue] ?: continue
            val to = participant(toIndex)
            val isNote = e.placement != null
            if (e.placement == SequenceNotePlacement.LEFT_OF && to.prevActor == null) continue
            if (e.placement == SequenceNotePlacement.RIGHT_OF && to.nextActor == null) continue
            val size = if (isNote) noteFont else messageFont
            val text = e.text ?: ""
            val measured = if (wraps(e)) dims(text, size, conf.width - 2.0 * conf.wrapPadding) else dims(text, size)
            val messageWidth = widthOf(measured) + 2.0 * conf.wrapPadding
            val prev = to.prevActor?.let { byId[it] }
            when {
                !isNote && e.from == to.nextActor -> raise(toIndex, messageWidth)
                !isNote && e.from == to.prevActor -> raise(fromIndex, messageWidth)
                !isNote && e.from == e.to -> {
                    raise(fromIndex, messageWidth / 2.0)
                    raise(toIndex, messageWidth / 2.0)
                }
                e.placement == SequenceNotePlacement.RIGHT_OF -> raise(fromIndex, messageWidth)
                e.placement == SequenceNotePlacement.LEFT_OF -> raise(prev, messageWidth)
                e.placement == SequenceNotePlacement.OVER -> {
                    if (to.prevActor != null) raise(prev, messageWidth / 2.0)
                    if (to.nextActor != null) raise(fromIndex, messageWidth / 2.0)
                }
            }
        }
        return widths
    }

    // ---- calculateActorMargins ----

    private fun actorMargins(messageWidths: HashMap<Int, Double>): Double {
        val conf = conf0
        var maxHeight = 0.0
        for (a in actors) {
            val p = participant(a.index)
            val wrapWidth = if (wraps(p)) conf.width - 2.0 * conf.wrapPadding else Double.POSITIVE_INFINITY
            val r = request(p.label, actorFont, if (wraps(p)) max(wrapWidth, 1.0) else Double.POSITIVE_INFINITY)
            val m = if (p.label.isEmpty()) null else measure(r)
            a.labelRequest = if (p.label.isEmpty()) null else r
            a.label = m
            a.width = if (wraps(p)) conf.width else max(conf.width, widthOf(m) + 2.0 * conf.wrapPadding)
            // The neo band model: glyph band 44, gaps 6 and 6, and the label.
            a.height = max(44.0 + 6.0 + heightOf(m) + 6.0, conf.height)
            maxHeight = max(maxHeight, a.height)
        }
        for (i in actors.indices) {
            val w = messageWidths[i] ?: continue
            val a = actors[i]
            val next = actor(participant(i).nextActor)
            if (next == null) {
                a.margin = max(w + conf.actorMargin - a.width / 2.0, conf.actorMargin)
                continue
            }
            a.margin = max(w + conf.actorMargin - a.width / 2.0 - next.width / 2.0, conf.actorMargin)
        }
        var maxBoxHeight = 0.0
        for (b in boxes) {
            val box = model.boxes[b.index]
            var total = 0.0
            for (key in box.participants) {
                val a = actor(key) ?: continue
                total += a.width + (a.margin ?: 0.0)
            }
            total += conf.boxMargin * 8.0
            total -= 2.0 * conf.boxTextMargin
            val name = box.name
            val m = if (name.isNullOrEmpty()) {
                null
            } else if (box.wrap) {
                dims(name, messageFont, total - 2.0 * conf.wrapPadding)
            } else {
                dims(name, messageFont)
            }
            b.nameRequest = if (m == null || name == null) null else request(name, messageFont, if (box.wrap) max(total - 2.0 * conf.wrapPadding, 1.0) else Double.POSITIVE_INFINITY)
            b.name = m
            maxBoxHeight = max(heightOf(m), maxBoxHeight)
            val minWidth = max(total, widthOf(m) + 2.0 * conf.wrapPadding)
            b.margin = conf.boxTextMargin
            if (total < minWidth) b.margin += (minWidth - total) / 2.0
        }
        for (b in boxes) b.textMaxHeight = maxBoxHeight
        return max(maxHeight, conf.height)
    }

    // ---- addActorRenderingData ----

    private val placedBoxes = ArrayList<SeqBoxGeo>()

    private fun addActorRenderingData(keys: List<Int>) {
        val conf = conf0
        var prevWidth = 0.0
        var prevMargin = 0.0
        var prevBox: Int? = null
        var maxHeight = 0.0
        for (k in keys) {
            val a = actors[k]
            val box = participant(k).box
            if (prevBox != null && prevBox != box) {
                placedBoxes.add(boxes[prevBox])
                prevMargin += conf.boxMargin + boxes[prevBox].margin
            }
            if (box != null && box != prevBox) {
                boxes[box].x = prevWidth + prevMargin
                boxes[box].y = 0.0
                prevMargin += boxes[box].margin
            }
            a.width = max(if (a.width != 0.0) a.width else conf.width, conf.width)
            a.height = max(if (a.height != 0.0) a.height else rowHeight, rowHeight)
            val margin = a.margin
            a.margin = if (margin != null && margin != 0.0) margin else conf.actorMargin
            maxHeight = max(maxHeight, a.height)
            // A participant a message creates gets room for its box to come in (Mermaid tests the
            // index's truthiness, so one created before any message gets none).
            val created = participant(k).createdAt
            if (created != null && created != 0) prevMargin += a.width / 2.0
            a.x = prevWidth + prevMargin
            a.starty = verticalPos
            insert(a.x, 0.0, a.x + a.width, a.height)
            prevWidth += a.width + prevMargin
            if (box != null) boxes[box].width = prevWidth + boxes[box].margin - boxes[box].x
            prevMargin = a.margin ?: conf.actorMargin
            prevBox = box
        }
        if (prevBox != null) placedBoxes.add(boxes[prevBox])
        bump(maxHeight)
    }

    // ---- calculateLoopBounds, buildMessageModel, buildNoteModel ----

    private val messageModels = HashMap<Int, SeqMessageGeo>() // lookup only, never iterated
    private val noteModels = HashMap<Int, SeqNoteGeo>() // lookup only, never iterated

    /** One block's width for wrapping its label (calculateLoopBounds' `loops[id].width`). */
    private class LoopWidth {
        var from = 9007199254740991.0
        var to = -9007199254740991.0
        var width = 0.0
    }

    /**
     * A block's running label width after one more message or note [extent] wide. Mermaid's
     * `max(width, extent) - labelBoxWidth` takes the label box off again at every message, so a
     * block's label wraps narrower the more the block holds; the phone fit's wrap takes it off each
     * extent once.
     */
    private fun loopWidth(width: Double, extent: Double): Double =
        if (forceWrap) max(width, extent - conf0.labelBoxWidth) else max(width, extent) - conf0.labelBoxWidth

    /**
     * The wrap width of a block's label (Mermaid's `loopWidth - 2 * wrapPadding`). The phone fit's
     * wrap gives it at least a participant's width, as it gives every message.
     */
    private fun blockLabelWidth(loopWidth: Double): Double {
        val w = if (forceWrap) max(loopWidth, conf0.width) else loopWidth
        return max(w - 2.0 * conf0.wrapPadding, 1.0)
    }

    private fun calculateLoopBounds(): HashMap<Int, LoopWidth> {
        val conf = conf0
        val loops = HashMap<Int, LoopWidth>() // lookup only, never iterated
        val stack = ArrayList<Pair<Int, LoopWidth>>()
        for (index in model.events.indices) {
            val e = model.events[index]
            when (e.kind) {
                SequenceEventKind.LOOP_START, SequenceEventKind.ALT_START, SequenceEventKind.OPT_START,
                SequenceEventKind.PAR_START, SequenceEventKind.PAR_OVER_START, SequenceEventKind.CRITICAL_START,
                SequenceEventKind.BREAK_START,
                -> stack.add(index to LoopWidth())
                SequenceEventKind.ALT_ELSE, SequenceEventKind.PAR_AND, SequenceEventKind.CRITICAL_OPTION -> {
                    if (!e.text.isNullOrEmpty() && stack.isNotEmpty()) {
                        val current = stack[stack.size - 1]
                        loops[current.first] = current.second
                        loops[index] = current.second
                    }
                }
                SequenceEventKind.LOOP_END, SequenceEventKind.ALT_END, SequenceEventKind.OPT_END, SequenceEventKind.PAR_END,
                SequenceEventKind.CRITICAL_END, SequenceEventKind.BREAK_END,
                -> if (stack.isNotEmpty()) {
                    val current = stack.removeAt(stack.size - 1)
                    loops[current.first] = current.second
                }
                SequenceEventKind.ACTIVE_START -> {
                    val a = actor(e.from)
                    if (a != null) {
                        val stacked = actorActivations(a.index)
                        val x = a.x + a.width / 2.0 + ((stacked - 1) * conf.activationWidth) / 2.0
                        val act = SeqActivationGeo(a.index)
                        act.startx = x
                        act.stopx = x + conf.activationWidth
                        push(act)
                    }
                }
                // These activations are only for widths: no starty is read.
                SequenceEventKind.ACTIVE_END -> endActivation(e.from, false)
                else -> {}
            }
            if (e.placement != null) {
                val note = buildNoteModel(index, e) ?: continue
                noteModels[index] = note
                for ((_, current) in stack) {
                    current.from = min(current.from, note.startx)
                    current.to = max(current.to, note.startx + note.width)
                    current.width = loopWidth(current.width, abs(current.from - current.to))
                }
            } else if (e.kind.isMessage) {
                val m = buildMessageModel(index, e) ?: continue
                messageModels[index] = m
                if (m.startx != 0.0 && m.stopx != 0.0 && stack.isNotEmpty()) {
                    for ((_, current) in stack) {
                        if (m.startx == m.stopx) {
                            val from = actor(e.from) ?: continue
                            val to = actor(e.to) ?: continue
                            current.from = min(min(from.x - m.width / 2.0, from.x - from.width / 2.0), current.from)
                            current.to = max(max(to.x + m.width / 2.0, to.x + from.width / 2.0), current.to)
                            current.width = loopWidth(current.width, abs(current.to - current.from))
                        } else {
                            current.from = min(m.startx, current.from)
                            current.to = max(m.stopx, current.to)
                            current.width = loopWidth(current.width, m.width)
                        }
                    }
                }
            }
        }
        activations.clear()
        for (s in stacks) s.clear()
        return loops
    }

    /**
     * endActivation: the actor's latest activation (Mermaid's `splice(lastIndexOf)`, which takes the last
     * one when there is none); with [settling], the starty of each open one is brought up to date.
     */
    private fun endActivation(id: String?, settling: Boolean = true): SeqActivationGeo? {
        if (activations.isEmpty()) return null
        val a = actor(id)
        // The actor's latest is the top of its stack; the last open one is the top of its actor's.
        var target = activations[activations.size - 1]
        if (a != null && stacks[a.index].isNotEmpty()) target = stacks[a.index][stacks[a.index].size - 1]
        var i = activations.size - 1
        while (activations[i] !== target) i--
        // It and those after it change places: their starty takes the updates at their old ones. Those
        // after it are charged, in the width pre-pass too (finding it walks past them and removing it
        // moves them): activations ended out of order move all those opened after them, the product of
        // their numbers in all, and an exact starty needs each move. A move takes about 10 ns on the
        // API 24 emulator and in the iOS Simulator, a thirtieth of the corpus's median unit: one unit
        // per [MOVES_PER_UNIT] moved, or part of it. Once stopped, the layout is not used, so it does
        // not settle them.
        val moved = activations.size - 1 - i
        val going = moved == 0 || control.charge((moved + MOVES_PER_UNIT - 1L) / MOVES_PER_UNIT)
        if (settling && going) {
            for (k in i until activations.size) settle(activations[k], k)
        }
        val stack = stacks[target.actor]
        stack.removeAt(stack.size - 1)
        return activations.removeAt(i)
    }

    private companion object {
        /** Activations moved a unit, as one ends before those opened after it ([endActivation]). */
        const val MOVES_PER_UNIT: Long = 32L
    }

    private fun buildNoteModel(index: Int, e: SequenceEvent): SeqNoteGeo? {
        val conf = conf0
        val from = actor(e.from) ?: return null
        val to = actor(e.to) ?: return null
        val sx = from.x
        val ex = to.x
        val text = e.text ?: ""
        val shouldWrap = wraps(e) && text.isNotEmpty()
        var dims = if (shouldWrap) dims(text, noteFont, conf.width) else dims(text, noteFont)
        val n = SeqNoteGeo(index)
        n.width = if (shouldWrap) conf.width else max(conf.width, widthOf(dims) + 2.0 * conf.noteMargin)
        n.startx = from.x
        when {
            e.placement == SequenceNotePlacement.RIGHT_OF -> {
                n.width = if (shouldWrap) {
                    max(conf.width, widthOf(dims))
                } else {
                    max(from.width / 2.0 + to.width / 2.0, widthOf(dims) + 2.0 * conf.noteMargin)
                }
                n.startx = sx + (from.width + conf.actorMargin) / 2.0
            }
            e.placement == SequenceNotePlacement.LEFT_OF -> {
                n.width = if (shouldWrap) {
                    max(conf.width, widthOf(dims) + 2.0 * conf.noteMargin)
                } else {
                    max(from.width / 2.0 + to.width / 2.0, widthOf(dims) + 2.0 * conf.noteMargin)
                }
                n.startx = sx - n.width + (from.width - conf.actorMargin) / 2.0
            }
            e.to == e.from -> {
                dims = if (shouldWrap) dims(text, noteFont, max(conf.width, from.width)) else dims(text, noteFont)
                n.width = if (shouldWrap) {
                    max(conf.width, from.width)
                } else {
                    max(max(from.width, conf.width), widthOf(dims) + 2.0 * conf.noteMargin)
                }
                n.startx = sx + (from.width - n.width) / 2.0
            }
            else -> {
                n.width = abs(sx + from.width / 2.0 - (ex + to.width / 2.0)) + conf.actorMargin
                n.startx = if (sx < ex) sx + from.width / 2.0 - conf.actorMargin / 2.0 else ex + to.width / 2.0 - conf.actorMargin / 2.0
            }
        }
        val wrapWidth = if (shouldWrap) n.width - 2.0 * conf.wrapPadding else Double.POSITIVE_INFINITY
        if (text.isNotEmpty()) {
            n.textRequest = request(text, noteFont, if (shouldWrap) max(wrapWidth, 1.0) else Double.POSITIVE_INFINITY)
        }
        return n
    }

    private fun buildMessageModel(index: Int, e: SequenceEvent): SeqMessageGeo? {
        val conf = conf0
        val fromA = actor(e.from) ?: return null
        val toA = actor(e.to) ?: return null
        val fromB = activationBounds(fromA)
        val toB = activationBounds(toA)
        val fromLeft = fromB[0]
        val fromRight = fromB[1]
        val toLeft = toB[0]
        val toRight = toB[1]
        val toRightward = fromLeft <= toLeft
        var sx = if (toRightward) fromRight else fromLeft
        var ex = if (toRightward) toLeft else toRight
        // The neo look's 3-unit offset.
        if (e.kind != SequenceEventKind.SOLID_OPEN) ex += if (toRightward) -3.0 else 3.0
        if (SequenceKinds.isBidirectional(e.kind)) sx += if (toRightward) 3.0 else -3.0
        sx += centralOffset(e, toRightward)
        val toActivation = abs(toLeft - toRight) > 2.0
        val adjust = if (toRightward) -1.0 else 1.0
        if (e.from == e.to) {
            ex = sx
        } else {
            if (e.activate && !toActivation) ex += adjust * (conf.activationWidth / 2.0 - 1.0)
            if (!noHeadOffset(e.kind)) ex += adjust * 3.0
            if (startOffset(e.kind)) sx -= adjust * 3.0
        }
        val bounded = abs(sx - ex)
        val text = e.text ?: ""
        val wrapWidth = max(bounded + 2.0 * conf.wrapPadding, conf.width)
        val m = SeqMessageGeo(index)
        if (text.isNotEmpty()) {
            m.textRequest = request(text, messageFont, if (wraps(e)) wrapWidth else Double.POSITIVE_INFINITY)
        }
        val dims = m.textRequest?.let { measure(it) }
        m.text = dims
        m.width = max(max(if (wraps(e)) 0.0 else widthOf(dims) + 2.0 * conf.wrapPadding, bounded + 2.0 * conf.wrapPadding), conf.width)
        m.startx = sx
        m.stopx = ex
        m.fromBounds = min(min(fromLeft, fromRight), min(toLeft, toRight))
        m.toBounds = max(max(fromLeft, fromRight), max(toLeft, toRight))
        return m
    }

    /** calculateCentralConnectionOffset. */
    private fun centralOffset(e: SequenceEvent, toRightward: Boolean): Double {
        var offset = 0.0
        val reverse = e.centralConnection == SequenceEventKind.CENTRAL_CONNECTION_REVERSE ||
            e.centralConnection == SequenceEventKind.CENTRAL_CONNECTION_DUAL
        if (reverse) offset += 4.0
        if (reverse && SequenceKinds.isBidirectional(e.kind)) offset += if (toRightward) 0.0 else -6.0
        return offset
    }

    /** The kinds whose end Mermaid does not pull back 3 units for an arrowhead. */
    private fun noHeadOffset(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.SOLID_OPEN, SequenceEventKind.DOTTED_OPEN, SequenceEventKind.STICK_TOP, SequenceEventKind.STICK_BOTTOM,
        SequenceEventKind.STICK_TOP_DOTTED, SequenceEventKind.STICK_BOTTOM_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE,
        -> true
        else -> false
    }

    /** The kinds whose start Mermaid moves 3 units in for a head at the sender. */
    private fun startOffset(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.BIDIRECTIONAL_SOLID, SequenceEventKind.BIDIRECTIONAL_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE,
        -> true
        else -> false
    }

    // ---- the render loop's pieces ----

    private fun drawNote(n: SeqNoteGeo) {
        val conf = conf0
        bump(conf.boxMargin)
        n.height = conf.boxMargin
        n.starty = verticalPos
        if (n.width == 0.0) n.width = conf.width
        val measured = n.textRequest?.let { measure(it) }
        n.text = measured
        val textHeight = heightOf(measured)
        n.height += textHeight + 2.0 * conf.noteMargin
        bump(textHeight + 2.0 * conf.noteMargin)
        n.stopy = n.starty + textHeight + 2.0 * conf.noteMargin
        n.stopx = n.startx + n.width
        insert(n.startx, n.starty, n.stopx, n.stopy)
    }

    private fun newActivation(e: SequenceEvent) {
        val a = actor(e.from) ?: return
        val stacked = actorActivations(a.index)
        val x = a.x + a.width / 2.0 + ((stacked - 1) * conf0.activationWidth) / 2.0
        val act = SeqActivationGeo(a.index)
        act.startx = x
        act.starty = verticalPos + 2.0
        act.stopx = x + conf0.activationWidth
        push(act)
    }

    private fun activeEnd(e: SequenceEvent, at: Double): SeqActivationGeo? {
        val act = endActivation(e.from) ?: return null
        var y = at
        val sy = act.starty ?: y
        if (sy + 18.0 > y) {
            act.starty = y - 6.0
            y += 12.0
        }
        act.endY = y
        act.depth = actorActivations(act.actor)
        act.drawn = true
        insert(act.startx, y - 10.0, act.stopx, y)
        return act
    }

    private fun loopStart(widths: HashMap<Int, LoopWidth>, e: SequenceEvent, pre: Double, post: Double, loop: SeqLoopGeo) {
        bump(pre)
        var heightAdjust = post
        val w = widths[e.index]
        val text = e.text ?: ""
        if (text.isNotEmpty() && w != null && loop.kind != SequenceEventKind.RECT_START) {
            // Mermaid wraps the label, in brackets, to the block's width.
            val r = request("[$text]", messageFont, blockLabelWidth(w.width))
            loop.titleRequest = r
            val m = measure(r)
            loop.title = m
            heightAdjust = post + max(m.height, conf0.labelBoxHeight)
        } else if (text.isNotEmpty() && loop.kind != SequenceEventKind.RECT_START) {
            loop.titleRequest = request(text, messageFont, Double.POSITIVE_INFINITY)
            loop.title = measure(loop.titleRequest ?: return)
        }
        loop.starty = verticalPos
        sequenceItems.add(loop)
        bump(heightAdjust)
    }

    private fun section(widths: HashMap<Int, LoopWidth>, e: SequenceEvent, pre: Double, post: Double) {
        bump(pre)
        var heightAdjust = post
        val w = widths[e.index]
        val text = e.text ?: ""
        var r: TextRequest? = null
        var m: TextMeasurement? = null
        if (text.isNotEmpty() && w != null) {
            r = request("[$text]", messageFont, blockLabelWidth(w.width))
            m = measure(r)
            heightAdjust = post + max(m.height, conf0.labelBoxHeight)
        } else if (text.isNotEmpty()) {
            r = request(text, messageFont, Double.POSITIVE_INFINITY)
            m = measure(r)
        }
        val loop = if (sequenceItems.isEmpty()) null else sequenceItems[sequenceItems.size - 1]
        if (loop != null) {
            loop.sectionY.add(verticalPos)
            loop.sectionEvents.add(e.index)
            loop.sectionRequests.add(r)
            loop.sectionTitles.add(m)
        }
        bump(heightAdjust)
    }

    /** boundMessage: the message's rows; returns where its line is. */
    private fun boundMessage(m: SeqMessageGeo): Double {
        val conf = conf0
        bump(10.0)
        val measured = m.text
        val lines = measured?.lines?.size ?: 1
        val textHeight = heightOf(measured)
        val lineHeight = textHeight / (if (lines > 0) lines else 1)
        m.height += lineHeight
        bump(lineHeight)
        var totalOffset = textHeight - 10.0
        val textWidth = widthOf(measured)
        val lineStartY: Double
        if (m.startx == m.stopx) {
            var y = verticalPos + totalOffset
            if (!conf.rightAngles) {
                totalOffset += conf.boxMargin
                y = verticalPos + totalOffset
            }
            lineStartY = y
            totalOffset += 30.0
            val dx = max(textWidth / 2.0, conf.width / 2.0)
            insert(m.startx - dx, verticalPos - 10.0 + totalOffset, m.stopx + dx, verticalPos + 30.0 + totalOffset)
        } else {
            totalOffset += conf.boxMargin
            lineStartY = verticalPos + totalOffset
            insert(m.startx, lineStartY - 10.0, m.stopx, lineStartY)
        }
        bump(totalOffset)
        m.height += totalOffset
        m.stopy = m.starty + m.height
        insert(m.fromBounds, m.starty, m.toBounds, m.stopy)
        return lineStartY
    }

    /** adjustCreatedDestroyedData. */
    private fun adjustCreatedDestroyed(e: SequenceEvent, m: SeqMessageGeo, lineStartY: Double, index: Int) {
        val conf = conf0
        val from = actor(e.from) ?: return
        val to = actor(e.to) ?: return
        fun receiver(a: SeqActorGeo, adjustment: Double) {
            if (a.x < from.x) {
                insert(m.stopx - adjustment, m.starty, m.startx, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.stopx = m.stopx + adjustment
            } else {
                insert(m.startx, m.starty, m.stopx + adjustment, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.stopx = m.stopx - adjustment
            }
        }
        fun sender(a: SeqActorGeo, adjustment: Double) {
            if (a.x < to.x) {
                insert(m.startx - adjustment, m.starty, m.stopx, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.startx = m.startx + adjustment
            } else {
                insert(m.stopx, m.starty, m.startx + adjustment, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.startx = m.startx - adjustment
            }
        }
        fun glyph(a: SeqActorGeo): Boolean {
            val t = participant(a.index).type
            return t == "actor" || t == "control" || t == "entity" || t == "database"
        }
        val toP = participant(to.index)
        val fromP = participant(from.index)
        when {
            toP.createdAt == index -> {
                val adjustment = if (glyph(to)) 36.0 / 2.0 + 3.0 else to.width / 2.0 + 3.0
                receiver(to, adjustment)
                to.starty = lineStartY - to.height / 2.0
                bump(to.height / 2.0)
            }
            fromP.destroyedAt == index -> {
                if (conf.mirrorActors) {
                    val adjustment = if (glyph(from)) 36.0 / 2.0 else from.width / 2.0
                    sender(from, adjustment)
                }
                from.stopy = lineStartY - from.height / 2.0
                bump(from.height / 2.0)
            }
            toP.destroyedAt == index -> {
                if (conf.mirrorActors) {
                    val adjustment = if (glyph(to)) 36.0 / 2.0 + 3.0 else to.width / 2.0 + 3.0
                    receiver(to, adjustment)
                }
                to.stopy = lineStartY - to.height / 2.0
                bump(to.height / 2.0)
            }
        }
    }

    private fun min(a: Double, b: Double): Double = kotlin.math.min(a, b)

    private fun max(a: Double, b: Double): Double = kotlin.math.max(a, b)

    private fun abs(a: Double): Double = kotlin.math.abs(a)

    private fun floor(a: Double): Double = kotlin.math.floor(a)
}
