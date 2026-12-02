package com.makeramen.merfolk.core

import kotlin.math.ceil

// The architecture diagram's geometry and scene: internal. Port changes line by line to
// ArchitectureScene.swift. Arithmetic only (tools/check-float-ops.sh).
//
// The cells come from ArchitectureLayout (Pele's grid placement); the geometry around them is Pele's
// renderer (obsidianmd/pele@3a2f075, src/diagrams/architecture/render.ts, MIT; see
// THIRD_PARTY_NOTICES.md): grid lines in use ranked so empty ones take no room, each column as wide as
// its widest box and each row as tall as its tallest, gaps widened for an edge label, every group's
// insets kept on the rows and columns at its edges (a group that shares an edge with a group inside it
// stands further out), ports on a box's sides (on its group's border for `{group}`, at the centre of a
// junction), and orthogonal routes from port to port, each leaving along its side's normal. The sizes
// and the look are Mermaid 12.2.0's architecture renderer's (diagrams/architecture/svgDraw.ts and
// architectureStyles.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist): `iconSize` squares 1.5
// `iconSize` apart (Mermaid's ideal edge length), the service label below its icon wrapped at 1.5
// `iconSize`, groups `padding` and 2.5 around what they hold (measured from Mermaid's renders), drawn
// dashed (8) with `archGroupBorderColor` at `archGroupBorderWidth`, the group's icon `padding × 0.75`
// at its top-left corner and its title after it, edges `archEdgeWidth` wide in `archEdgeColor` with
// square corners, Mermaid's triangle arrows `iconSize / 6` long whose tips reach 2 into what they
// point at, a service without an icon as Mermaid's dashed outline with rounded top corners, and the
// canvas `padding` around everything.
//
// Where merfolk differs: the layout (Mermaid's force-directed one cannot be reproduced; see
// ArchitectureLayout.kt), an edge from a service's bottom leaves below its label (Mermaid's starts at
// the icon and crosses the label), an edge label on an upright run is drawn level on a patch over the
// line (Mermaid turns it −90°; on a bend's run, ±45°), an icon from a pack Mermaid would fetch is a
// placeholder square labelled with its name (Mermaid shows `?`), and a junction draws nothing but its
// edges meeting, as in Mermaid.
//
// Adaptive, for a bounded width the diagram is too wide for at readable size: Pele's tight spacing
// (gaps of 24, groups padded 12, labels wrapped at the icon's width, the canvas padded 8:
// Adaptations.COMPACT_SPACING), and if it is still too wide and has more columns than rows, the grid
// turned across its diagonal, so a row runs down (Adaptations.TURN_GRID): every edge keeps the sides it
// joins, turned with the grid (left and top, right and bottom swap). Once turned, it stays turned or
// turns back by FlipPolicy's rule, as a flowchart does: the authored and tight layouts must fit
// 15% under the budget to turn back, and it stays turned while the source streams in.

internal object ArchitectureScene {
    private const val STUB = 12.0
    private const val GROUP_EXTRA = 2.5
    private const val IDEAL = 1.5
    private const val TITLE_TOP = 4.0
    private const val TITLE_WRAP = 320.0
    private const val ICON_TEXT_INSET = 4.0
    private const val ARROW_REACH = 2.0
    private const val MAX_WIDTH = 100.0

    const val EDGE = "archEdgeColor"
    const val ARROW = "archEdgeArrowColor"
    const val GROUP = "archGroupBorderColor"
    const val TEXT = "textColor"

    private val TOKENS = arrayOf(EDGE, ARROW, GROUP, TEXT)
    private val DX = doubleArrayOf(-1.0, 1.0, 0.0, 0.0)
    private val DY = doubleArrayOf(0.0, 0.0, -1.0, 1.0)

    /** [theme]'s palette for [dark] with the architecture tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) {
            if (base.color(t) != null) continue
            entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        }
        return Palette(entries)
    }

    /** The spacing a layout uses: Mermaid's as authored, or Pele's tight one fitted to a phone. */
    private class Settings(
        val icon: Double,
        val gap: Double,
        val groupPad: Double,
        val canvasPad: Double,
        val wrap: Double,
        val groupIcon: Double,
        val compact: Boolean,
        val transposed: Boolean,
    )

    private fun settings(model: ArchitectureModel, compact: Boolean, transposed: Boolean): Settings {
        val i = model.iconSize
        val groupIcon = model.padding * 0.75
        if (!compact) return Settings(i, IDEAL * i, model.padding + GROUP_EXTRA, model.padding, IDEAL * i, groupIcon, false, transposed)
        val tight = 2.0 * STUB
        val pad = if (model.padding + GROUP_EXTRA < STUB) model.padding + GROUP_EXTRA else STUB
        val wrap = if (i > 64.0) i else 64.0
        return Settings(i, if (tight > 24.0) tight else 24.0, pad, 8.0, wrap, if (groupIcon < 20.0) groupIcon else 20.0, true, transposed)
    }

    /** Each text's size, as the geometry needs it: node labels, edge labels, group titles. */
    private class Sizes(
        val nodeW: DoubleArray,
        val nodeH: DoubleArray,
        val nodeLead: DoubleArray,
        val edgeW: DoubleArray,
        val edgeH: DoubleArray,
        val groupW: DoubleArray,
        val groupH: DoubleArray,
    )

    /** One port: where a route starts or ends, the normal it leaves along, and the box it must keep out of. */
    private class Port(
        var x: Double,
        var y: Double,
        val dx: Double,
        val dy: Double,
        var x0: Double,
        var y0: Double,
        var x1: Double,
        var y1: Double,
        /** A junction reached through its group's border: the line carries on to the junction. */
        var wire: Boolean,
    )

    /** Everything placed: boxes, group rectangles, routes and label centres, before the canvas offset. */
    private class Geometry(
        val nodeX: DoubleArray,
        val nodeY: DoubleArray,
        val boxW: DoubleArray,
        val boxH: DoubleArray,
        val groupX: DoubleArray,
        val groupY: DoubleArray,
        val groupW: DoubleArray,
        val groupH: DoubleArray,
        val routes: Array<DoubleArray?>,
        val starts: Array<Port?>,
        val ends: Array<Port?>,
        val labelX: DoubleArray,
        val labelY: DoubleArray,
        val labelUpright: BooleanArray,
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double,
    )

    /** Maps the grid lines in use to consecutive indexes, so empty rows and columns take no room. */
    private fun rank(values: IntArray, count: Int): HashMap<Int, Int> {
        val sorted = values.copyOf(count)
        sorted.sort()
        val out = HashMap<Int, Int>() // lookup only, never iterated
        for (v in sorted) if (!out.containsKey(v)) out[v] = out.size
        return out
    }

    private fun geometry(model: ArchitectureModel, grid: ArchitectureGrid, s: Settings, sizes: Sizes): Geometry {
        val nCount = model.nodes.size
        val gCount = model.groups.size
        val icon = s.icon
        val half = icon / 2.0
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (i in 0 until nCount) index[model.nodes[i].id] = i

        // A service is its icon square with the title beneath; a junction takes the same room.
        val boxW = DoubleArray(nCount)
        val boxH = DoubleArray(nCount)
        for (i in 0 until nCount) {
            val w = 2.0 * ceil(sizes.nodeW[i] / 2.0)
            boxW[i] = if (w > icon) w else icon
            boxH[i] = icon + if (sizes.nodeH[i] > 0.0) sizes.nodeLead[i] + sizes.nodeH[i] else 0.0
        }

        val colValues = IntArray(nCount + gCount)
        val rowValues = IntArray(nCount + gCount)
        var used = 0
        for (i in 0 until nCount) {
            colValues[used] = grid.col[i]
            rowValues[used] = grid.row[i]
            used++
        }
        for (g in 0 until gCount) {
            if (!grid.groupEmpty[g]) continue
            colValues[used] = grid.groupCol[g]
            rowValues[used] = grid.groupRow[g]
            used++
        }
        val colOf = rank(colValues, used)
        val rowOf = rank(rowValues, used)
        val cCount = colOf.size
        val rCount = rowOf.size
        val colW = DoubleArray(cCount)
        val rowH = DoubleArray(rCount)
        val gapX = DoubleArray(cCount) { s.gap }
        val gapY = DoubleArray(rCount) { s.gap }
        val nodeCol = IntArray(nCount)
        val nodeRow = IntArray(nCount)
        for (i in 0 until nCount) {
            val c = colOf[grid.col[i]] ?: 0
            val r = rowOf[grid.row[i]] ?: 0
            nodeCol[i] = c
            nodeRow[i] = r
            if (boxW[i] > colW[c]) colW[c] = boxW[i]
            if (boxH[i] > rowH[r]) rowH[r] = boxH[i]
        }
        for (g in 0 until gCount) {
            if (!grid.groupEmpty[g]) continue
            val c = colOf[grid.groupCol[g]] ?: 0
            val r = rowOf[grid.groupRow[g]] ?: 0
            if (icon > colW[c]) colW[c] = icon
            if (half > rowH[r]) rowH[r] = half
        }

        // Mermaid spaces the icons, not their labels: a row's gap below it is what its labels leave of
        // the ideal edge length, at least the room for a route's turn.
        for (r in 0 until rCount) {
            val left = s.gap - (rowH[r] - icon)
            gapY[r] = if (left > 2.0 * STUB) left else 2.0 * STUB
        }

        // An edge label needs the gap its edge crosses to be wide enough to hold it.
        val eCount = model.edges.size
        val ends = IntArray(eCount * 2)
        for (k in 0 until eCount) {
            val edge = model.edges[k]
            val a = index[edge.lhsId] ?: -1
            val b = index[edge.rhsId] ?: -1
            ends[k * 2] = a
            ends[k * 2 + 1] = b
            val lw = sizes.edgeW[k]
            if (lw == 0.0 || a < 0 || b < 0) continue
            if (nodeCol[a] != nodeCol[b]) {
                val c = if (nodeCol[a] < nodeCol[b]) nodeCol[a] else nodeCol[b]
                val need = ceil(lw) + 28.0
                if (need > gapX[c]) gapX[c] = need
            } else {
                val need = 2.0 * ceil(lw / 2.0) + 8.0
                if (need > colW[nodeCol[a]]) colW[nodeCol[a]] = need
                if (nodeRow[a] != nodeRow[b]) {
                    val r = if (nodeRow[a] < nodeRow[b]) nodeRow[a] else nodeRow[b]
                    val needY = ceil(sizes.edgeH[k]) + 24.0
                    if (needY > gapY[r]) gapY[r] = needY
                }
            }
        }

        // Room around each group, kept on the rows and columns at its edges. A group that shares an
        // edge with a group inside it stands that much further out. Children come after their parents,
        // so walking backwards settles every group before the one that holds it.
        val c0 = IntArray(gCount)
        val c1 = IntArray(gCount)
        val r0 = IntArray(gCount)
        val r1 = IntArray(gCount)
        val insL = DoubleArray(gCount)
        val insR = DoubleArray(gCount)
        val insT = DoubleArray(gCount)
        val insB = DoubleArray(gCount)
        val headW = DoubleArray(gCount)
        val headH = DoubleArray(gCount)
        val colL = DoubleArray(cCount)
        val colR = DoubleArray(cCount)
        val rowT = DoubleArray(rCount)
        val rowB = DoubleArray(rCount)
        for (g in 0 until gCount) {
            c0[g] = colOf[grid.groupCol[g]] ?: 0
            c1[g] = colOf[grid.groupCol[g] + grid.groupCols[g] - 1] ?: 0
            r0[g] = rowOf[grid.groupRow[g]] ?: 0
            r1[g] = rowOf[grid.groupRow[g] + grid.groupRows[g] - 1] ?: 0
            val iconW = if (model.groups[g].icon != null) s.groupIcon + 1.0 else 0.0
            val tw = sizes.groupW[g]
            headW[g] = if (tw > 0.0 || iconW > 0.0) TITLE_TOP + iconW + tw else 0.0
            val th = if (tw > 0.0) TITLE_TOP + sizes.groupH[g] else 0.0
            headH[g] = if (iconW + 1.0 > th) (if (iconW > 0.0) iconW + 1.0 else th) else th
        }
        for (g in gCount - 1 downTo 0) {
            val left = s.groupPad + insL[g]
            var right = s.groupPad + insR[g]
            val headRoom = headH[g] + 8.0
            val top = (if (headH[g] > 0.0 && headRoom > s.groupPad) headRoom else s.groupPad) + insT[g]
            val bottom = s.groupPad + insB[g]
            if (headW[g] > 0.0) {
                var inner = left + right
                for (c in c0[g]..c1[g]) inner += colW[c] + (if (c < c1[g]) colR[c] + gapX[c] + colL[c + 1] else 0.0)
                if (headW[g] + 20.0 > inner) right += ceil(headW[g] + 20.0 - inner)
            }
            insL[g] = left
            insR[g] = right
            insT[g] = top
            insB[g] = bottom
            if (left > colL[c0[g]]) colL[c0[g]] = left
            if (right > colR[c1[g]]) colR[c1[g]] = right
            if (top > rowT[r0[g]]) rowT[r0[g]] = top
            if (bottom > rowB[r1[g]]) rowB[r1[g]] = bottom
            val p = grid.groupParent[g]
            if (p < 0) continue
            if (c0[p] == c0[g] && left > insL[p]) insL[p] = left
            if (c1[p] == c1[g] && right > insR[p]) insR[p] = right
            if (r0[p] == r0[g] && top > insT[p]) insT[p] = top
            if (r1[p] == r1[g] && bottom > insB[p]) insB[p] = bottom
        }

        val colX = DoubleArray(cCount)
        val rowY = DoubleArray(rCount)
        var innerW = 0.0
        for (c in 0 until cCount) {
            colX[c] = innerW + colL[c]
            innerW = colX[c] + colW[c] + colR[c] + (if (c < cCount - 1) gapX[c] else 0.0)
        }
        var innerH = 0.0
        for (r in 0 until rCount) {
            rowY[r] = innerH + rowT[r]
            innerH = rowY[r] + rowH[r] + rowB[r] + (if (r < rCount - 1) gapY[r] else 0.0)
        }
        var minX = 0.0
        var minY = 0.0
        var maxX = innerW
        var maxY = innerH

        val groupX = DoubleArray(gCount)
        val groupY = DoubleArray(gCount)
        val groupW = DoubleArray(gCount)
        val groupH = DoubleArray(gCount)
        for (g in 0 until gCount) {
            groupX[g] = colX[c0[g]] - insL[g]
            groupY[g] = rowY[r0[g]] - insT[g]
            groupW[g] = colX[c1[g]] + colW[c1[g]] + insR[g] - groupX[g]
            groupH[g] = rowY[r1[g]] + rowH[r1[g]] + insB[g] - groupY[g]
        }
        val nodeX = DoubleArray(nCount)
        val nodeY = DoubleArray(nCount)
        for (i in 0 until nCount) {
            nodeX[i] = colX[nodeCol[i]] + colW[nodeCol[i]] / 2.0
            nodeY[i] = rowY[nodeRow[i]]
        }

        fun port(i: Int, side: Int, viaGroup: Boolean): Port {
            val dx = DX[side]
            val dy = DY[side]
            val cx = nodeX[i]
            val y = nodeY[i]
            val p = Port(cx, y + half, dx, dy, cx - boxW[i] / 2.0, y, cx + boxW[i] / 2.0, y + boxH[i], false)
            if (model.nodes[i].kind == ArchitectureNodeKind.JUNCTION) {
                p.x0 = cx
                p.x1 = cx
                p.y0 = p.y
                p.y1 = p.y
            } else if (dx != 0.0) {
                p.x = cx + dx * half
            } else {
                p.y = if (dy < 0.0) y else y + boxH[i] + (if (sizes.nodeH[i] > 0.0) 2.0 else 0.0)
            }
            val g = if (viaGroup) grid.nodeParent[i] else -1
            if (g >= 0) {
                p.x0 = groupX[g]
                p.x1 = groupX[g] + groupW[g]
                p.y0 = groupY[g]
                p.y1 = groupY[g] + groupH[g]
                p.wire = model.nodes[i].kind == ArchitectureNodeKind.JUNCTION
                if (dx != 0.0) p.x = if (dx < 0.0) p.x0 else p.x1 else p.y = if (dy < 0.0) p.y0 else p.y1
            }
            return p
        }

        val routes = arrayOfNulls<DoubleArray>(eCount)
        val starts = arrayOfNulls<Port>(eCount)
        val endPorts = arrayOfNulls<Port>(eCount)
        val labelX = DoubleArray(eCount)
        val labelY = DoubleArray(eCount)
        val labelUpright = BooleanArray(eCount)
        for (k in 0 until eCount) {
            val edge = model.edges[k]
            val a = ends[k * 2]
            val b = ends[k * 2 + 1]
            if (a < 0 || b < 0) continue
            val sp = port(a, ArchitectureLayout.turn(ArchitectureLayout.sideIndex(edge.lhsSide), s.transposed), edge.lhsGroup)
            val ep = port(b, ArchitectureLayout.turn(ArchitectureLayout.sideIndex(edge.rhsSide), s.transposed), edge.rhsGroup)
            if (sp.x == ep.x && sp.y == ep.y && sp.dx == ep.dx) {
                // An edge from a side back to the same side: part the two ends so it shows as a loop.
                sp.x -= 8.0 * abs(sp.dy)
                sp.y -= 8.0 * abs(sp.dx)
                ep.x += 8.0 * abs(sp.dy)
                ep.y += 8.0 * abs(sp.dx)
            }
            var routed = route(sp, ep)
            if (sp.wire) routed = doubleArrayOf(nodeX[a], nodeY[a] + half) + routed
            if (ep.wire) routed = routed + doubleArrayOf(nodeX[b], nodeY[b] + half)
            val points = simplify(routed)
            if (points.size < 4) continue
            routes[k] = points
            starts[k] = sp
            endPorts[k] = ep
            var i = 0
            while (i < points.size) {
                if (points[i] - 4.0 < minX) minX = points[i] - 4.0
                if (points[i] + 4.0 > maxX) maxX = points[i] + 4.0
                if (points[i + 1] - 4.0 < minY) minY = points[i + 1] - 4.0
                if (points[i + 1] + 4.0 > maxY) maxY = points[i + 1] + 4.0
                i += 2
            }
            val lw = sizes.edgeW[k]
            val lh = sizes.edgeH[k]
            if (lw <= 0.0) continue
            // The longest level run that holds the label, else the longest run.
            var best = -1
            var bestLength = -1.0
            var flat = -1
            var flatLength = -1.0
            i = 0
            while (i + 3 < points.size) {
                val level = abs(points[i + 1] - points[i + 3]) < 0.01
                val length = abs(points[i] - points[i + 2]) + abs(points[i + 1] - points[i + 3])
                if (length > bestLength) {
                    best = i
                    bestLength = length
                }
                if (level && length > flatLength) {
                    flat = i
                    flatLength = length
                }
                i += 2
            }
            val at = if (flatLength >= lw + 8.0) flat else best
            if (at < 0 || at + 3 >= points.size) continue
            var x = (points[at] + points[at + 2]) / 2.0
            var y = (points[at + 1] + points[at + 3]) / 2.0
            val upright = abs(points[at] - points[at + 2]) < 0.01
            val w = lw + 8.0
            if (!upright) {
                // Mermaid's place for a level edge's label: just below the line (its first line's middle 1 em below).
                y += lh / 2.0 + 4.0
            }
            // On a short run next to a node the label would land on the node, so it moves off to the side.
            for (p in arrayOf(sp, ep)) {
                if (x + w / 2.0 <= p.x0 || x - w / 2.0 >= p.x1 || y + lh / 2.0 <= p.y0 || y - lh / 2.0 >= p.y1) continue
                if (upright) {
                    x = if (x >= (p.x0 + p.x1) / 2.0) p.x1 + w / 2.0 + 4.0 else p.x0 - w / 2.0 - 4.0
                } else {
                    y = if (y >= (p.y0 + p.y1) / 2.0) p.y1 + lh / 2.0 + 4.0 else p.y0 - lh / 2.0 - 4.0
                }
            }
            labelX[k] = x
            labelY[k] = y
            labelUpright[k] = upright
            if (x - w / 2.0 < minX) minX = x - w / 2.0
            if (x + w / 2.0 > maxX) maxX = x + w / 2.0
            if (y - lh / 2.0 < minY) minY = y - lh / 2.0
            if (y + lh / 2.0 > maxY) maxY = y + lh / 2.0
        }
        return Geometry(
            nodeX, nodeY, boxW, boxH, groupX, groupY, groupW, groupH, routes, starts, endPorts, labelX, labelY, labelUpright,
            minX, minY, maxX, maxY,
        )
    }

    private fun abs(v: Double): Double = if (v < 0.0) -v else v

    /** An orthogonal route from one port to another, each left along its side's normal. */
    private fun route(s: Port, e: Port): DoubleArray {
        val sx = s.x
        val sy = s.y
        val sdx = s.dx
        val sdy = s.dy
        val ex = e.x
        val ey = e.y
        val edx = e.dx
        val edy = e.dy
        val s1x = sx + sdx * STUB
        val s1y = sy + sdy * STUB
        val e1x = ex + edx * STUB
        val e1y = ey + edy * STUB
        if (sdx * edx + sdy * edy == 0.0) {
            val cx = if (sdx != 0.0) ex else sx
            val cy = if (sdx != 0.0) sy else ey
            if ((cx - sx) * sdx + (cy - sy) * sdy > 0.0 && (cx - ex) * edx + (cy - ey) * edy > 0.0) return doubleArrayOf(sx, sy, cx, cy, ex, ey)
            return if (sdx != 0.0) {
                doubleArrayOf(sx, sy, s1x, s1y, s1x, e1y, e1x, e1y, ex, ey)
            } else {
                doubleArrayOf(sx, sy, s1x, s1y, e1x, s1y, e1x, e1y, ex, ey)
            }
        }
        val sideways = sdx != 0.0
        val offset = if (sideways) ey - sy else ex - sx
        if (sdx == -edx && sdy == -edy) {
            val ahead = (ex - sx) * sdx + (ey - sy) * sdy
            if (ahead > 0.0) {
                if (abs(offset) < 0.5) return doubleArrayOf(sx, sy, ex, ey)
                // Turn midway between the two boxes, which is clear of both titles, when there is such a place.
                if (sideways) {
                    val lo = if (sdx > 0.0) s.x1 else e.x1
                    val hi = if (sdx > 0.0) e.x0 else s.x0
                    val mx = if (lo < hi) (lo + hi) / 2.0 else (sx + ex) / 2.0
                    return doubleArrayOf(sx, sy, mx, sy, mx, ey, ex, ey)
                }
                val lo = if (sdy > 0.0) s.y1 else e.y1
                val hi = if (sdy > 0.0) e.y0 else s.y0
                val my = if (lo < hi) (lo + hi) / 2.0 else (sy + ey) / 2.0
                return doubleArrayOf(sx, sy, sx, my, ex, my, ex, ey)
            }
        } else if (abs(offset) >= 1.0) {
            if (sideways) {
                val x = if (sdx > 0.0) (if (sx > ex) sx else ex) + STUB else (if (sx < ex) sx else ex) - STUB
                return doubleArrayOf(sx, sy, x, sy, x, ey, ex, ey)
            }
            val y = if (sdy > 0.0) (if (sy > ey) sy else ey) + STUB else (if (sy < ey) sy else ey) - STUB
            return doubleArrayOf(sx, sy, sx, y, ex, y, ex, ey)
        }
        // The straight way is blocked by one of the two nodes: go between them, or around both.
        if (sideways) {
            val lane = if (s.y1 + STUB <= e.y0) {
                (s.y1 + e.y0) / 2.0
            } else if (e.y1 + STUB <= s.y0) {
                (e.y1 + s.y0) / 2.0
            } else {
                (if (s.y1 > e.y1) s.y1 else e.y1) + STUB
            }
            return doubleArrayOf(sx, sy, s1x, sy, s1x, lane, e1x, lane, e1x, ey, ex, ey)
        }
        val lane = if (s.x1 + STUB <= e.x0) {
            (s.x1 + e.x0) / 2.0
        } else if (e.x1 + STUB <= s.x0) {
            (e.x1 + s.x0) / 2.0
        } else {
            (if (s.x1 > e.x1) s.x1 else e.x1) + STUB
        }
        return doubleArrayOf(sx, sy, sx, s1y, lane, s1y, lane, e1y, ex, e1y, ex, ey)
    }

    /** Drops repeated points and joins runs that continue in a straight line. */
    private fun simplify(p: DoubleArray): DoubleArray {
        val out = ArrayList<Double>(p.size)
        out.add(p[0])
        out.add(p[1])
        var i = 2
        while (i < p.size) {
            val x = p[i]
            val y = p[i + 1]
            val n = out.size
            val sameX = abs(x - out[n - 2]) < 0.01
            val sameY = abs(y - out[n - 1]) < 0.01
            i += 2
            if (sameX && sameY) continue
            if (n >= 4 && ((sameX && abs(out[n - 4] - out[n - 2]) < 0.01) || (sameY && abs(out[n - 3] - out[n - 1]) < 0.01))) {
                out[n - 2] = x
                out[n - 1] = y
            } else {
                out.add(x)
                out.add(y)
            }
        }
        val result = DoubleArray(out.size)
        for (k in out.indices) result[k] = out[k]
        return result
    }

    // ---- The scene ----

    private class MeasurerFailed : RuntimeException()

    fun scene(
        model: ArchitectureModel,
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

    /** The name a node is read by: its title, else its id. */
    private fun nameOf(node: ArchitectureNode): String = node.title ?: node.id

    /** The text drawn on an icon square: a service's text, or a pack icon's name (after its pack's prefix). */
    private fun squareText(node: ArchitectureNode): String? {
        node.iconText?.let { return it }
        val icon = node.icon ?: return null
        if (ArchitectureIcons.isBuiltIn(icon)) return null
        val colon = icon.lastIndexOf(':')
        return if (colon >= 0 && colon + 1 < icon.length) icon.substring(colon + 1) else icon
    }

    /** The texts to measure, in order: each node's label and square text, each edge's label, each group's title. */
    private fun requests(model: ArchitectureModel, s: Settings, fontSize: Double): List<TextRequest> {
        val out = ArrayList<TextRequest>(model.nodes.size * 2 + model.edges.size + model.groups.size)
        for (node in model.nodes) {
            out.add(TextRequest(if (node.kind == ArchitectureNodeKind.SERVICE) node.title ?: "" else "", fontSize, s.wrap))
            out.add(TextRequest(squareText(node) ?: "", fontSize, s.icon - 2.0 * ICON_TEXT_INSET))
        }
        for (edge in model.edges) out.add(TextRequest(edge.title ?: "", fontSize, s.wrap))
        for (group in model.groups) out.add(TextRequest(group.title ?: "", fontSize, if (s.compact) s.wrap * 2.0 else TITLE_WRAP))
        return out
    }

    private fun sizes(model: ArchitectureModel, measured: List<TextMeasurement>, fontSize: Double): Sizes {
        val nCount = model.nodes.size
        val nodeW = DoubleArray(nCount)
        val nodeH = DoubleArray(nCount)
        val lead = DoubleArray(nCount)
        for (i in 0 until nCount) {
            val m = measured[i * 2]
            nodeW[i] = m.width
            nodeH[i] = if (m.lines.isEmpty() || m.width <= 0.0) 0.0 else m.height
            // Mermaid's createText puts the first line's middle 1 em below the icon.
            val first = if (m.lines.isEmpty()) 0.0 else m.lines[0].ascent + m.lines[0].descent
            val l = fontSize - first / 2.0
            lead[i] = if (l > 0.0) l else 0.0
        }
        val eCount = model.edges.size
        val edgeW = DoubleArray(eCount)
        val edgeH = DoubleArray(eCount)
        for (k in 0 until eCount) {
            val m = measured[nCount * 2 + k]
            edgeW[k] = m.width
            edgeH[k] = if (m.width > 0.0) m.height else 0.0
        }
        val gCount = model.groups.size
        val groupW = DoubleArray(gCount)
        val groupH = DoubleArray(gCount)
        for (g in 0 until gCount) {
            val m = measured[nCount * 2 + eCount + g]
            groupW[g] = m.width
            groupH[g] = if (m.width > 0.0) m.height else 0.0
        }
        return Sizes(nodeW, nodeH, lead, edgeW, edgeH, groupW, groupH)
    }

    /** The canvas width of [g] with [s]'s padding. */
    private fun width(g: Geometry, s: Settings): Double = g.maxX - g.minX + 2.0 * s.canvasPad

    private fun build(
        model: ArchitectureModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        if (!control.charge(model.nodes.size.toLong() + model.edges.size.toLong() + model.groups.size.toLong() + 4)) return null
        var s = settings(model, false, false)
        var grid = ArchitectureLayout.place(model, false, control) ?: return null
        var requests = requests(model, s, fontSize)
        var measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        var rounds = 1
        var layouts = 1
        var geo = geometry(model, grid, s, sizes(model, measured, fontSize))
        val budget = viewport.budget(fontSize)
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val flip = FlipPolicy.of(policy == LayoutPolicy.ADAPTIVE && ArchitectureFamily.canFlip(model), budget, viewport.streaming, prior)
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && !flip.keeps(width(geo, s))) {
            // As authored, should it turn back after a turn that cannot stay.
            val authored = s
            val authoredRequests = requests
            val authoredMeasured = measured
            val authoredGeo = geo
            s = settings(model, true, false)
            requests = requests(model, s, fontSize)
            measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
            rounds++
            val sizes = sizes(model, measured, fontSize)
            geo = geometry(model, grid, s, sizes)
            layouts++
            adaptations.add(Adaptations.COMPACT_SPACING)
            // A new turn needs a grid with more columns than rows; one already made is kept or not by the rule.
            if (flip.tries(width(geo, s)) && (wide(grid) || flip.priorFlipped)) {
                val turnedSettings = settings(model, true, true)
                val turnedGrid = ArchitectureLayout.place(model, true, control) ?: return null
                val turned = geometry(model, turnedGrid, turnedSettings, sizes)
                layouts++
                if (flip.narrower(width(turned, turnedSettings), width(geo, s))) {
                    s = turnedSettings
                    grid = turnedGrid
                    geo = turned
                    adaptations.add(Adaptations.TURN_GRID)
                    decision = AdaptationDecision.FLIPPED
                }
            }
            if (!decision.flipped && !flip.keeps(width(geo, s)) && flip.turnsBack(width(authoredGeo, authored))) {
                s = authored
                requests = authoredRequests
                measured = authoredMeasured
                geo = authoredGeo
                adaptations.clear()
            }
        }
        if (!control.charge(model.edges.size.toLong() * 4 + 1)) return null

        val ox = s.canvasPad - geo.minX
        val oy = s.canvasPad - geo.minY
        val sceneWidth = geo.maxX - geo.minX + 2.0 * s.canvasPad
        val sceneHeight = geo.maxY - geo.minY + 2.0 * s.canvasPad
        val variables = theme.sources.variables(model.themeVariables)
        val edgeWidth = width(variables, "archEdgeWidth", 3.0)
        val groupWidth = width(variables, "archGroupBorderWidth", 2.0)
        val nCount = model.nodes.size
        val eCount = model.edges.size
        val gCount = model.groups.size
        val textColor = ColorRef.Token(TEXT)

        val clusterOps = ArrayList<DrawOp>()
        val edgeOps = ArrayList<DrawOp>()
        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        val edgeElements = ArrayList<SceneElement>()
        val groupElements = ArrayList<SceneElement>()
        val order = readingOrder(model, grid)

        // Groups: Mermaid's dashed outline, the icon at the top-left corner and the title after it.
        val dashed = Stroke(ColorRef.Token(GROUP), groupWidth, listOf(8.0, 8.0))
        for (g in 0 until gCount) {
            val group = model.groups[g]
            val x = geo.groupX[g] + ox
            val y = geo.groupY[g] + oy
            val box = Box(x, y, geo.groupW[g], geo.groupH[g])
            val ops = ArrayList<DrawOp>()
            ops.add(DrawOp.Rect(x, y, box.width, box.height, 0.0, null, dashed))
            var textLeft = x + TITLE_TOP
            val icon = group.icon
            if (icon != null) {
                val gi = s.groupIcon
                ops.addAll(ArchitectureIcons.ops(icon, x + 1.0, y + 1.0, gi) ?: listOf(DrawOp.Rect(x + 1.0, y + 1.0, gi, gi, 0.0, ColorRef.Literal(ArchitectureIcons.SQUARE), null)))
                textLeft += gi + 1.0
            }
            val q = nCount * 2 + eCount + g
            val m = measured[q]
            if (m.width > 0.0) {
                val top = if (icon != null) y + 1.0 + s.groupIcon / 2.0 - m.height / 2.0 else y + TITLE_TOP
                ops.add(SceneText.placed(requests[q], m, textLeft, top, m.width, TextAlign.LEFT, textColor))
            }
            clusterOps.add(DrawOp.Group(group.elementId, ops))
            val parent = group.parent?.let { "cluster:$it" }
            groupElements.add(
                SceneElement(group.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null, "Group: " + (group.title ?: group.id), order[nCount + g], parent, group.range),
            )
        }

        // Edges: square-cornered lines, Mermaid's triangle arrows, labels below a level run or on an upright one.
        val line = Stroke(ColorRef.Token(EDGE), edgeWidth, emptyList())
        val arrowSize = s.icon / 6.0
        for (k in 0 until eCount) {
            val edge = model.edges[k]
            val points = geo.routes[k] ?: continue
            val sp = geo.starts[k] ?: continue
            val ep = geo.ends[k] ?: continue
            val ops = ArrayList<DrawOp>()
            val commands = ArrayList<PathCommand>()
            val hitPoints = ArrayList<Point>()
            var i = 0
            while (i < points.size) {
                val px = points[i] + ox
                val py = points[i + 1] + oy
                commands.add(if (i == 0) PathCommand.MoveTo(px, py) else PathCommand.LineTo(px, py))
                hitPoints.add(Point(px, py))
                i += 2
            }
            ops.add(DrawOp.Path(commands, null, line))
            if (edge.lhsInto) ops.add(arrow(sp, ox, oy, arrowSize))
            if (edge.rhsInto) ops.add(arrow(ep, ox, oy, arrowSize))
            var labelBox: Box? = null
            val q = nCount * 2 + k
            val m = measured[q]
            if (m.width > 0.0) {
                val cx = geo.labelX[k] + ox
                val cy = geo.labelY[k] + oy
                val text = SceneText.centered(requests[q], m, cx, cy, textColor)
                if (geo.labelUpright[k]) {
                    ops.addAll(SceneText.withBackground(text, ColorRef.Token(Tokens.BACKGROUND), 4.0, 2.0))
                } else {
                    ops.add(text)
                }
                labelBox = text.box
            }
            edgeOps.add(DrawOp.Group(edge.elementId, ops))
            var x0 = hitPoints[0].x
            var y0 = hitPoints[0].y
            var x1 = x0
            var y1 = y0
            for (p in hitPoints) {
                if (p.x < x0) x0 = p.x
                if (p.y < y0) y0 = p.y
                if (p.x > x1) x1 = p.x
                if (p.y > y1) y1 = p.y
            }
            val half = edgeWidth / 2.0
            val bounds = Box(x0 - half, y0 - half, x1 - x0 + edgeWidth, y1 - y0 + edgeWidth)
            edgeElements.add(
                SceneElement(edge.elementId, ElementKind.EDGE, bounds, HitShape.Polyline(hitPoints, half), labelBox, spoken(model, edge), order[nCount + gCount + k], null, edge.range),
            )
        }

        // Services and junctions.
        val outline = Stroke(ColorRef.Token(GROUP), groupWidth, listOf(8.0, 8.0))
        for (i in 0 until nCount) {
            val node = model.nodes[i]
            val cx = geo.nodeX[i] + ox
            val top = geo.nodeY[i] + oy
            val left = cx - s.icon / 2.0
            val ops = ArrayList<DrawOp>()
            val box = Box(cx - geo.boxW[i] / 2.0, top, geo.boxW[i], geo.boxH[i])
            if (node.kind == ArchitectureNodeKind.SERVICE) {
                val icon = node.icon
                val builtIn = if (icon != null) ArchitectureIcons.ops(icon, left, top, s.icon) else null
                if (builtIn != null) {
                    ops.addAll(builtIn)
                } else if (icon != null || node.iconText != null) {
                    ops.add(DrawOp.Rect(left, top, s.icon, s.icon, 0.0, ColorRef.Literal(ArchitectureIcons.SQUARE), null))
                    val q = i * 2 + 1
                    val m = clamped(measured[q], s.icon - 2.0)
                    if (m.width > 0.0) {
                        ops.add(SceneText.centered(requests[q], m, cx, top + s.icon / 2.0, ColorRef.Literal(ArchitectureIcons.GLYPH)))
                    }
                } else {
                    ops.add(DrawOp.Path(blankOutline(left, top, s.icon), null, outline))
                }
                val m = measured[i * 2]
                if (m.width > 0.0) {
                    val labelTop = top + s.icon + (geo.boxH[i] - s.icon - m.height)
                    ops.add(SceneText.placed(requests[i * 2], m, cx - m.width / 2.0, labelTop, m.width, TextAlign.CENTER, textColor))
                }
            }
            nodeOps.add(DrawOp.Group(node.elementId, ops))
            val parent = node.parent?.let { "cluster:$it" }
            val spoken = if (node.kind == ArchitectureNodeKind.JUNCTION) "Junction " + node.id else spokenService(model, node)
            nodeElements.add(SceneElement(node.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, spoken, order[i], parent, node.range))
        }

        val ops = ArrayList<DrawOp>(clusterOps.size + edgeOps.size + nodeOps.size)
        ops.addAll(clusterOps)
        ops.addAll(edgeOps)
        ops.addAll(nodeOps)
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size + groupElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        elements.addAll(groupElements)

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        val fitScale = if (viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor) viewport.widthClass.floor / sceneWidth else 1.0
        val report = AdaptationReport(
            adaptations, fallback, policy, widthClass, null, if (s.compact) s.wrap else null, 0, fits, fontSize * fitScale, rounds, layouts, decision,
        )
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, model.accTitle ?: model.title ?: model.frontmatterTitle, model.accDescr, source,
        )
    }

    /** Whether the grid has more columns than rows: turning it makes it narrower. */
    private fun wide(grid: ArchitectureGrid): Boolean {
        var c0 = Int.MAX_VALUE
        var c1 = Int.MIN_VALUE
        var r0 = Int.MAX_VALUE
        var r1 = Int.MIN_VALUE
        for (i in grid.col.indices) {
            if (grid.col[i] < c0) c0 = grid.col[i]
            if (grid.col[i] > c1) c1 = grid.col[i]
            if (grid.row[i] < r0) r0 = grid.row[i]
            if (grid.row[i] > r1) r1 = grid.row[i]
        }
        return grid.col.isNotEmpty() && c1 - c0 > r1 - r0
    }

    /** Mermaid's arrow at [p]: a triangle [size] long, its tip 2 past the port into what it points at. */
    private fun arrow(p: Port, ox: Double, oy: Double, size: Double): DrawOp {
        val dx = -p.dx
        val dy = -p.dy
        val tipX = p.x + ox + dx * ARROW_REACH
        val tipY = p.y + oy + dy * ARROW_REACH
        val baseX = tipX - dx * size
        val baseY = tipY - dy * size
        val px = -dy * size / 2.0
        val py = dx * size / 2.0
        val commands = listOf(
            PathCommand.MoveTo(tipX, tipY), PathCommand.LineTo(baseX + px, baseY + py), PathCommand.LineTo(baseX - px, baseY - py), PathCommand.Close,
        )
        return DrawOp.Path(commands, ColorRef.Token(ARROW), null)
    }

    /** Mermaid's outline for a service with neither icon nor text: `M0,s V5 Q0,0 5,0 H(s−5) Q s,0 s,5 V s Z`, its curves as cubics. */
    private fun blankOutline(x: Double, y: Double, size: Double): List<PathCommand> {
        val k = 5.0 - 5.0 * 2.0 / 3.0
        return listOf(
            PathCommand.MoveTo(x, y + size),
            PathCommand.LineTo(x, y + 5.0),
            PathCommand.CubicTo(x, y + k, x + k, y, x + 5.0, y),
            PathCommand.LineTo(x + size - 5.0, y),
            PathCommand.CubicTo(x + size - k, y, x + size, y + k, x + size, y + 5.0),
            PathCommand.LineTo(x + size, y + size),
            PathCommand.Close,
        )
    }

    /** A square's text cut to the lines that fit in [room] (Mermaid clamps it to its square too). */
    private fun clamped(m: TextMeasurement, room: Double): TextMeasurement {
        var keep = 0
        while (keep < m.lines.size && m.lines[keep].baseline + m.lines[keep].descent <= room) keep++
        if (keep >= m.lines.size) return m
        if (keep == 0) return TextMeasurement(0.0, 0.0, emptyList(), true)
        val lines = m.lines.subList(0, keep)
        var w = 0.0
        for (l in lines) if (l.width > w) w = l.width
        val last = lines[keep - 1]
        return TextMeasurement(w, last.baseline + last.descent, ArrayList(lines), true)
    }

    /** `archEdgeWidth` or `archGroupBorderWidth` from the source's themeVariables (a number, `px` allowed), else [fallback]. */
    private fun width(variables: List<ThemeVariable>, name: String, fallback: Double): Double {
        var w = fallback
        for (v in variables) {
            if (v.name != name) continue
            val t = MermaidLexing.jsTrim(v.value)
            val body = if (t.endsWith("px")) t.substring(0, t.length - 2) else t
            var ok = body.isNotEmpty()
            var dot = false
            for (c in body) {
                if (c == '.' && !dot) dot = true else if (c !in '0'..'9') ok = false
            }
            val d = if (ok) body.toDoubleOrNull() else null
            if (d != null && d >= 0.0) w = if (d > MAX_WIDTH) MAX_WIDTH else d
        }
        return w
    }

    private fun spokenService(model: ArchitectureModel, node: ArchitectureNode): String {
        val sb = StringBuilder(nameOf(node)).append(", service")
        node.icon?.let { sb.append(", icon ").append(it) }
        node.iconText?.let { sb.append(", ").append(it) }
        node.parent?.let { p -> sb.append(", in ").append(model.groups.firstOrNull { it.id == p }?.title ?: p) }
        return sb.toString()
    }

    private fun spoken(model: ArchitectureModel, edge: ArchitectureEdge): String {
        val l = model.nodes.firstOrNull { it.id == edge.lhsId }?.let { nameOf(it) } ?: edge.lhsId
        val r = model.nodes.firstOrNull { it.id == edge.rhsId }?.let { nameOf(it) } ?: edge.rhsId
        val base = when {
            edge.lhsInto && edge.rhsInto -> "$l and $r, both ways"
            edge.rhsInto -> "$l to $r"
            edge.lhsInto -> "$r to $l"
            else -> "$l and $r"
        }
        return if (edge.title == null) base else base + ": " + edge.title
    }

    /**
     * The reading order: the diagram's top-level groups and nodes by their cells (row by row), each
     * group followed by what it holds in the same way, then the edges in source order. Indexed by
     * node, then group, then edge.
     */
    private fun readingOrder(model: ArchitectureModel, grid: ArchitectureGrid): IntArray {
        val nCount = model.nodes.size
        val gCount = model.groups.size
        val order = IntArray(nCount + gCount + model.edges.size)
        // Children of each container (groups, then the root at gCount), as items: nodes, then N + group.
        val kids = ArrayList<ArrayList<Int>>(gCount + 1)
        for (c in 0..gCount) kids.add(ArrayList())
        for (i in 0 until nCount) kids[if (grid.nodeParent[i] < 0) gCount else grid.nodeParent[i]].add(i)
        for (g in 0 until gCount) kids[if (grid.groupParent[g] < 0) gCount else grid.groupParent[g]].add(nCount + g)
        fun rowOf(item: Int): Int = if (item < nCount) grid.row[item] else grid.groupRow[item - nCount]
        fun colOf(item: Int): Int = if (item < nCount) grid.col[item] else grid.groupCol[item - nCount]
        for (list in kids) {
            list.sortWith { a, b ->
                val r = rowOf(a).compareTo(rowOf(b))
                if (r != 0) r else {
                    val c = colOf(a).compareTo(colOf(b))
                    if (c != 0) c else a.compareTo(b)
                }
            }
        }
        var next = 0
        val stack = ArrayList<Int>()
        for (k in kids[gCount].indices.reversed()) stack.add(kids[gCount][k])
        while (stack.isNotEmpty()) {
            val item = stack.removeAt(stack.size - 1)
            order[item] = next++
            if (item >= nCount) {
                val list = kids[item - nCount]
                for (k in list.indices.reversed()) stack.add(list[k])
            }
        }
        for (k in model.edges.indices) order[nCount + gCount + k] = next++
        return order
    }

    // ---- The size guess ----

    /**
     * [EstimatedSize.of] for [model]: the same grid and geometry, each text guessed at an average 0.6
     * em a character, wrapped at its width; as the scene, adaptive at a bounded width it is drawn with
     * tight spacing, and turned when that is narrower.
     */
    fun estimate(model: ArchitectureModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val fontSize = 14.0
        val control = Control()
        val grid = ArchitectureLayout.place(model, false, control) ?: return EstimatedSize.ZERO
        var s = settings(model, false, false)
        var geo = geometry(model, grid, s, guessed(model, s, fontSize))
        val budget = viewport.budget(fontSize)
        // The scene's ladder and rule, with no earlier decision: a guess is never streamed nor turned before.
        val flip = FlipPolicy.of(policy == LayoutPolicy.ADAPTIVE && ArchitectureFamily.canFlip(model), budget, false, null)
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && !flip.keeps(width(geo, s))) {
            s = settings(model, true, false)
            val sizes = guessed(model, s, fontSize)
            geo = geometry(model, grid, s, sizes)
            if (flip.tries(width(geo, s)) && (wide(grid) || flip.priorFlipped)) {
                val t = settings(model, true, true)
                val turnedGrid = ArchitectureLayout.place(model, true, control) ?: return EstimatedSize.ZERO
                val turned = geometry(model, turnedGrid, t, sizes)
                if (flip.narrower(width(turned, t), width(geo, s))) {
                    s = t
                    geo = turned
                }
            }
        }
        return EstimatedSize(width(geo, s), geo.maxY - geo.minY + 2.0 * s.canvasPad)
    }

    private fun guessed(model: ArchitectureModel, s: Settings, fontSize: Double): Sizes {
        val requests = requests(model, s, fontSize)
        val measured = ArrayList<TextMeasurement>(requests.size)
        for (r in requests) {
            val total = r.text.length.toDouble() * 0.6 * fontSize
            if (total <= 0.0) {
                measured.add(TextMeasurement(0.0, 0.0, emptyList(), false))
                continue
            }
            val w = if (total > r.maxWidth) r.maxWidth else total
            val lines = ceil(total / w)
            val lineHeight = fontSize * 1.2
            val line = Line(0, r.text.length, w, fontSize * 0.9, fontSize * 0.3, fontSize * 0.9)
            measured.add(TextMeasurement(w, lines * lineHeight, listOf(line), false))
        }
        return sizes(model, measured, fontSize)
    }
}
