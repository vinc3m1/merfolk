package com.makeramen.merfolk.core

// Where an event modeling diagram's frames go: internal. Port changes line by line to
// EventModelingLayout.swift. Arithmetic and floor only (tools/check-float-ops.sh).
//
// The arithmetic is Mermaid 12.2.0's db.getState() (diagrams/eventmodeling/db.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): its swimlanes (calculateSwimlaneProps,
// findNextAvailableIndex), its box positions (evolveFramePositioned, calculateX, calculateMaxRight)
// and its relations (decidePositionRelation, findBoxByLineIndex), and the anchors its renderer draws
// them between (renderer.ts). [structure] needs no sizes; [authored] places boxes of given sizes as
// Mermaid does; [turned] is merfolk's timeline running down, for a phone.

internal object EventModelingLayout {
    // Mermaid's diagramProps.
    const val SWIMLANE_MIN_HEIGHT = 70.0
    const val SWIMLANE_PADDING = 15.0
    const val SWIMLANE_GAP = 10.0
    const val BOX_PADDING = 10.0
    const val BOX_OVERLAP = 90.0
    const val BOX_MIN_WIDTH = 80.0
    const val BOX_MAX_WIDTH = 450.0
    const val BOX_MIN_HEIGHT = 80.0
    const val BOX_MAX_HEIGHT = 750.0
    const val CONTENT_START_X = 250.0
    const val TEXT_MAX_WIDTH = 430.0
    const val BOX_TEXT_PADDING = 10.0

    // The model entity kinds, by the type keyword.
    const val UI = 0
    const val PROCESSOR = 1
    const val READ_MODEL = 2
    const val COMMAND = 3
    const val EVENT = 4

    /** The kind of a type keyword as written (`ui`, `pcr`, `processor`, …); an unknown one is an event, as Mermaid's `default` branch. */
    fun kind(entityType: String): Int = when (entityType) {
        "ui" -> UI
        "pcr", "processor" -> PROCESSOR
        "rmo", "readmodel" -> READ_MODEL
        "cmd", "command" -> COMMAND
        else -> EVENT
    }

    /** The namespace of a qualified name: its first part when it has exactly two (Mermaid's extractNamespace). */
    fun namespace(identifier: String): String? {
        val dot = identifier.indexOf('.')
        if (dot < 0 || identifier.indexOf('.', dot + 1) >= 0) return null
        return identifier.substring(0, dot)
    }

    /** The name a box shows: the second part of a two-part name, else the whole name (Mermaid's extractName). */
    fun displayName(identifier: String): String {
        val dot = identifier.indexOf('.')
        if (dot < 0 || identifier.indexOf('.', dot + 1) >= 0) return identifier
        return identifier.substring(dot + 1)
    }

    /**
     * What getState decides without sizes: the swimlanes in drawing order ([laneIndex], Mermaid's index:
     * 0 `UI/Automation`, 100 `Command/Read Model`, 200 `Events`, and 1, 101, 201, … for namespaces;
     * [laneLabel]), each frame's lane ([laneOf], a position in those lists), and the relations in drawing
     * order (frame indices [source] and [target]).
     */
    class Structure(
        val laneIndex: IntArray,
        val laneLabel: List<String>,
        val laneOf: IntArray,
        val source: IntArray,
        val target: IntArray,
    ) {
        val lanes: Int get() = laneIndex.size
        val relations: Int get() = source.size
    }

    fun structure(model: EventModelingModel): Structure {
        val frames = model.frames
        // Mermaid's swimlanes, by index, in the order they were made.
        val made = ArrayList<Int>()
        val labels = ArrayList<String>()
        val indexOf = IntArray(frames.size)
        for (i in frames.indices) {
            val f = frames[i]
            val ns = namespace(f.identifier)
            val k = kind(f.entityType)
            val base = when (k) {
                UI, PROCESSOR -> 0
                READ_MODEL, COMMAND -> 100
                else -> 200
            }
            var index = base
            var label = when (k) {
                UI, PROCESSOR -> "UI/Automation"
                READ_MODEL, COMMAND -> "Command/Read Model"
                else -> "Events"
            }
            // Mermaid looks for a lane of the namespace, but its lanes never record one: every namespaced
            // frame takes the next free index after the type's others.
            if (ns != null) {
                var top = base
                for (m in made) if (m > base && m < base + 100 && m > top) top = m
                index = top + 1
                label = when (k) {
                    UI, PROCESSOR -> "UI/A: "
                    READ_MODEL, COMMAND -> "C/RM: "
                    else -> "Stream: "
                } + ns
            }
            if (index !in made) {
                made.add(index)
                labels.add(label)
            }
            indexOf[i] = index
        }
        // Drawn in index order.
        val order = made.indices.sortedBy { made[it] }
        val laneIndex = IntArray(order.size) { made[order[it]] }
        val laneLabel = ArrayList<String>(order.size)
        for (o in order) laneLabel.add(labels[o])
        val laneOf = IntArray(frames.size)
        for (i in frames.indices) {
            var p = 0
            while (laneIndex[p] != indexOf[i]) p++
            laneOf[i] = p
        }
        // Relations: from each named source frame that has a box already (in frame order), else from
        // the last box before in another lane (none for the first frame and for a reset frame).
        val source = ArrayList<Int>()
        val target = ArrayList<Int>()
        for (i in frames.indices) {
            val f = frames[i]
            if (f.sources.isNotEmpty()) {
                val named = HashSet<String>(f.sources) // lookup only, never iterated
                for (j in 0..i) {
                    if (frames[j].name in named) {
                        source.add(j)
                        target.add(i)
                    }
                }
                continue
            }
            if (i == 0 || f.reset) continue
            var k = i - 1
            while (k >= 0 && laneOf[k] == laneOf[i]) k--
            if (k >= 0) {
                source.add(k)
                target.add(i)
            }
        }
        return Structure(laneIndex, laneLabel, laneOf, source.toIntArray(), target.toIntArray())
    }

    /**
     * Boxes placed: each frame's [x], [y], [width] and [height]; each lane's rectangle ([laneX], [laneY],
     * [laneWidth], [laneHeight]); each relation's ends ([fromX], [fromY], [toX], [toY]); and the whole
     * drawing's [width] and [height] (without the canvas padding).
     */
    class Placement(
        val x: DoubleArray,
        val y: DoubleArray,
        val width: DoubleArray,
        val height: DoubleArray,
        val laneX: DoubleArray,
        val laneY: DoubleArray,
        val laneWidth: DoubleArray,
        val laneHeight: DoubleArray,
        val fromX: DoubleArray,
        val fromY: DoubleArray,
        val toX: DoubleArray,
        val toY: DoubleArray,
        val totalWidth: Double,
        val totalHeight: Double,
    )

    /**
     * Mermaid's layout of boxes [w] wide and [h] tall (already between Mermaid's bounds): the first at
     * 250; one in the lane of the box before it 10 right of that lane's last box; any other 70 left of
     * the right edge of the box before it, but never left of 10 past the last box of its own lane
     * (Mermaid draws such a box over that one, hiding its text). Lanes are `max(70, tallest box) + 30`
     * tall, 10 apart, as wide as Mermaid's `maxR` plus 15.
     */
    fun authored(s: Structure, w: DoubleArray, h: DoubleArray): Placement {
        val n = w.size
        val lanes = s.lanes
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        val laneR = DoubleArray(lanes)
        val laneMade = BooleanArray(lanes)
        val tallest = DoubleArray(lanes) { SWIMLANE_MIN_HEIGHT }
        var maxR = 0.0
        for (i in 0 until n) {
            val lane = s.laneOf[i]
            x[i] = if (i == 0) {
                CONTENT_START_X
            } else if (s.laneOf[i - 1] == lane && laneR[lane] != 0.0) {
                laneR[lane] + BOX_PADDING
            } else {
                (x[i - 1] + w[i - 1] + BOX_PADDING) - BOX_OVERLAP + BOX_PADDING
            }
            if (laneMade[lane] && x[i] < laneR[lane] + BOX_PADDING) x[i] = laneR[lane] + BOX_PADDING
            val r = x[i] + w[i] + BOX_PADDING
            var m = r
            for (k in 0 until lanes) if (laneMade[k] && laneR[k] > m) m = laneR[k]
            maxR = m
            laneR[lane] = x[i] + w[i]
            laneMade[lane] = true
            if (h[i] > tallest[lane]) tallest[lane] = h[i]
        }
        val laneY = DoubleArray(lanes)
        val laneHeight = DoubleArray(lanes)
        var top = 0.0
        for (k in 0 until lanes) {
            laneY[k] = top
            laneHeight[k] = tallest[k] + 2.0 * SWIMLANE_PADDING
            top = top + laneHeight[k] + SWIMLANE_GAP
        }
        for (i in 0 until n) y[i] = laneY[s.laneOf[i]] + SWIMLANE_PADDING
        val laneWidth = maxR + SWIMLANE_PADDING
        val m = s.relations
        val fromX = DoubleArray(m)
        val fromY = DoubleArray(m)
        val toX = DoubleArray(m)
        val toY = DoubleArray(m)
        for (r in 0 until m) {
            val a = s.source[r]
            val b = s.target[r]
            fromX[r] = x[a] + (w[a] * 2.0) / 3.0
            toX[r] = x[b] + w[b] / 3.0
            // Upwards when the source's lane is lower: from its top to the target's bottom.
            if (y[a] > y[b]) {
                fromY[r] = y[a]
                toY[r] = y[b] + h[b]
            } else {
                fromY[r] = y[a] + h[a]
                toY[r] = y[b]
            }
        }
        val bottom = if (lanes == 0) 0.0 else laneY[lanes - 1] + laneHeight[lanes - 1]
        return Placement(
            x, y, w, h, DoubleArray(lanes), laneY, DoubleArray(lanes) { laneWidth }, laneHeight, fromX, fromY, toX, toY, laneWidth, bottom,
        )
    }

    /** The gap between two boxes of a lane, and between lanes, in the turned layout. */
    const val TURNED_GAP = 10.0

    /** A box's inset from its column's sides in the turned layout. */
    const val TURNED_COLUMN_PADDING = 4.0

    /**
     * merfolk's timeline running down: each lane a column [columnWidth] wide, [TURNED_GAP] apart, with a
     * header [header] tall; the boxes [h] tall and as wide as their column less [TURNED_COLUMN_PADDING]
     * each side. A box in the lane of the box before it goes [TURNED_GAP] below that lane's last box;
     * any other starts at the middle of the box before it, and never above its own lane's last box.
     * Relations between columns run from the source's side facing the target, two thirds down, to the
     * target's facing side, one third down; within a column, from the source's bottom middle to the
     * target's top middle.
     */
    fun turned(s: Structure, columnWidth: Double, header: Double, h: DoubleArray): Placement {
        val n = h.size
        val lanes = s.lanes
        val boxWidth = columnWidth - 2.0 * TURNED_COLUMN_PADDING
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        val w = DoubleArray(n) { boxWidth }
        val laneBottom = DoubleArray(lanes)
        val laneMade = BooleanArray(lanes)
        val laneX = DoubleArray(lanes) { it.toDouble() * (columnWidth + TURNED_GAP) }
        var bottom = header
        for (i in 0 until n) {
            val lane = s.laneOf[i]
            x[i] = laneX[lane] + TURNED_COLUMN_PADDING
            y[i] = if (i == 0) {
                header
            } else if (s.laneOf[i - 1] == lane) {
                laneBottom[lane] + TURNED_GAP
            } else {
                val middle = y[i - 1] + h[i - 1] / 2.0
                val below = if (laneMade[lane]) laneBottom[lane] + TURNED_GAP else header
                if (middle > below) middle else below
            }
            laneBottom[lane] = y[i] + h[i]
            laneMade[lane] = true
            if (laneBottom[lane] > bottom) bottom = laneBottom[lane]
        }
        val total = bottom + TURNED_COLUMN_PADDING
        val m = s.relations
        val fromX = DoubleArray(m)
        val fromY = DoubleArray(m)
        val toX = DoubleArray(m)
        val toY = DoubleArray(m)
        for (r in 0 until m) {
            val a = s.source[r]
            val b = s.target[r]
            val la = s.laneOf[a]
            val lb = s.laneOf[b]
            if (la == lb) {
                fromX[r] = x[a] + w[a] / 2.0
                fromY[r] = y[a] + h[a]
                toX[r] = x[b] + w[b] / 2.0
                toY[r] = y[b]
                continue
            }
            if (lb > la) {
                fromX[r] = x[a] + w[a]
                toX[r] = x[b]
            } else {
                fromX[r] = x[a]
                toX[r] = x[b] + w[b]
            }
            fromY[r] = y[a] + (h[a] * 2.0) / 3.0
            toY[r] = y[b] + h[b] / 3.0
        }
        val width = if (lanes == 0) 0.0 else lanes.toDouble() * columnWidth + (lanes - 1).toDouble() * TURNED_GAP
        return Placement(
            x, y, w, h, laneX, DoubleArray(lanes), DoubleArray(lanes) { columnWidth }, DoubleArray(lanes) { total }, fromX, fromY, toX, toY, width, total,
        )
    }
}
