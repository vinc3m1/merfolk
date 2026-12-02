// The architecture diagram's geometry and scene: internal. Port changes line by line to
// ArchitectureScene.kt. Arithmetic only (tools/check-float-ops.sh).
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
// ArchitectureLayout.swift), an edge from a service's bottom leaves below its label (Mermaid's starts at
// the icon and crosses the label), an edge label on an upright run is drawn level on a patch over the
// line (Mermaid turns it −90°; on a bend's run, ±45°), an icon from a pack Mermaid would fetch is a
// placeholder square labelled with its name (Mermaid shows `?`), and a junction draws nothing but its
// edges meeting, as in Mermaid.
//
// Adaptive, for a bounded width the diagram is too wide for at readable size: Pele's tight spacing
// (gaps of 24, groups padded 12, labels wrapped at the icon's width, the canvas padded 8:
// Adaptations.compactSpacing), and if it is still too wide and has more columns than rows, the grid
// turned across its diagonal, so a row runs down (Adaptations.turnGrid): every edge keeps the sides it
// joins, turned with the grid (left and top, right and bottom swap). Once turned, it stays turned or
// turns back by FlipPolicy's rule, as a flowchart does: the authored and tight layouts must fit
// 15% under the budget to turn back, and it stays turned while the source streams in.

enum ArchitectureScene {
    private static let stub = 12.0
    private static let groupExtra = 2.5
    private static let ideal = 1.5
    private static let titleTop = 4.0
    private static let titleWrap = 320.0
    private static let iconTextInset = 4.0
    private static let arrowReach = 2.0
    private static let maxWidth = 100.0

    static let edgeToken = "archEdgeColor"
    static let arrowToken = "archEdgeArrowColor"
    static let groupToken = "archGroupBorderColor"
    static let textToken = "textColor"

    private static let tokens = [edgeToken, arrowToken, groupToken, textToken]
    private static let dxs = [-1.0, 1.0, 0.0, 0.0]
    private static let dys = [0.0, 0.0, -1.0, 1.0]

    /// `theme`'s palette for `dark` with the architecture tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens where base.color(t) == nil {
            entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff)))
        }
        return Palette(entries)
    }

    /// The spacing a layout uses: Mermaid's as authored, or Pele's tight one fitted to a phone.
    private struct Settings {
        let icon: Double
        let gap: Double
        let groupPad: Double
        let canvasPad: Double
        let wrap: Double
        let groupIcon: Double
        let compact: Bool
        let transposed: Bool
    }

    private static func settings(_ model: ArchitectureModel, _ compact: Bool, _ transposed: Bool) -> Settings {
        let i = model.iconSize
        let groupIcon = model.padding * 0.75
        if !compact {
            return Settings(
                icon: i, gap: ideal * i, groupPad: model.padding + groupExtra, canvasPad: model.padding, wrap: ideal * i, groupIcon: groupIcon,
                compact: false, transposed: transposed
            )
        }
        let tight = 2.0 * stub
        let pad = model.padding + groupExtra < stub ? model.padding + groupExtra : stub
        let wrap = i > 64.0 ? i : 64.0
        return Settings(
            icon: i, gap: tight > 24.0 ? tight : 24.0, groupPad: pad, canvasPad: 8.0, wrap: wrap, groupIcon: groupIcon < 20.0 ? groupIcon : 20.0,
            compact: true, transposed: transposed
        )
    }

    /// Each text's size, as the geometry needs it: node labels, edge labels, group titles.
    private struct Sizes {
        let nodeW: [Double]
        let nodeH: [Double]
        let nodeLead: [Double]
        let edgeW: [Double]
        let edgeH: [Double]
        let groupW: [Double]
        let groupH: [Double]
    }

    /// One port: where a route starts or ends, the normal it leaves along, and the box it must keep out of.
    private struct Port {
        var x: Double
        var y: Double
        let dx: Double
        let dy: Double
        var x0: Double
        var y0: Double
        var x1: Double
        var y1: Double
        /// A junction reached through its group's border: the line carries on to the junction.
        var wire: Bool
    }

    /// Everything placed: boxes, group rectangles, routes and label centres, before the canvas offset.
    private struct Geometry {
        let nodeX: [Double]
        let nodeY: [Double]
        let boxW: [Double]
        let boxH: [Double]
        let groupX: [Double]
        let groupY: [Double]
        let groupW: [Double]
        let groupH: [Double]
        let routes: [[Double]?]
        let starts: [Port?]
        let ends: [Port?]
        let labelX: [Double]
        let labelY: [Double]
        let labelUpright: [Bool]
        let minX: Double
        let minY: Double
        let maxX: Double
        let maxY: Double
    }

    /// Maps the grid lines in use to consecutive indexes, so empty rows and columns take no room.
    private static func rank(_ values: [Int]) -> [Int: Int] {
        // parity: Ints: equal elements cannot be told apart.
        let sorted = values.sorted()
        var out: [Int: Int] = [:] // lookup only, never iterated
        for v in sorted where out[v] == nil { out[v] = out.count }
        return out
    }

    private static func ceil(_ v: Double) -> Double { v.rounded(.up) }

    private static func abs(_ v: Double) -> Double { v < 0.0 ? -v : v }

    private static func geometry(_ model: ArchitectureModel, _ grid: ArchitectureGrid, _ s: Settings, _ sizes: Sizes) -> Geometry {
        let nCount = model.nodes.count
        let gCount = model.groups.count
        let icon = s.icon
        let half = icon / 2.0
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var index: [String: Int] = [:] // lookup only, never iterated
        for i in 0..<nCount { index[model.nodes[i].id] = i }

        // A service is its icon square with the title beneath; a junction takes the same room.
        var boxW = [Double](repeating: 0.0, count: nCount)
        var boxH = [Double](repeating: 0.0, count: nCount)
        for i in 0..<nCount {
            let w = 2.0 * ceil(sizes.nodeW[i] / 2.0)
            boxW[i] = w > icon ? w : icon
            boxH[i] = icon + (sizes.nodeH[i] > 0.0 ? sizes.nodeLead[i] + sizes.nodeH[i] : 0.0)
        }

        var colValues: [Int] = []
        var rowValues: [Int] = []
        for i in 0..<nCount {
            colValues.append(grid.col[i])
            rowValues.append(grid.row[i])
        }
        for g in 0..<gCount where grid.groupEmpty[g] {
            colValues.append(grid.groupCol[g])
            rowValues.append(grid.groupRow[g])
        }
        let colOf = rank(colValues)
        let rowOf = rank(rowValues)
        let cCount = colOf.count
        let rCount = rowOf.count
        var colW = [Double](repeating: 0.0, count: cCount)
        var rowH = [Double](repeating: 0.0, count: rCount)
        var gapX = [Double](repeating: s.gap, count: cCount)
        var gapY = [Double](repeating: s.gap, count: rCount)
        var nodeCol = [Int](repeating: 0, count: nCount)
        var nodeRow = [Int](repeating: 0, count: nCount)
        for i in 0..<nCount {
            let c = colOf[grid.col[i]] ?? 0
            let r = rowOf[grid.row[i]] ?? 0
            nodeCol[i] = c
            nodeRow[i] = r
            if boxW[i] > colW[c] { colW[c] = boxW[i] }
            if boxH[i] > rowH[r] { rowH[r] = boxH[i] }
        }
        for g in 0..<gCount where grid.groupEmpty[g] {
            let c = colOf[grid.groupCol[g]] ?? 0
            let r = rowOf[grid.groupRow[g]] ?? 0
            if icon > colW[c] { colW[c] = icon }
            if half > rowH[r] { rowH[r] = half }
        }

        // Mermaid spaces the icons, not their labels: a row's gap below it is what its labels leave of
        // the ideal edge length, at least the room for a route's turn.
        for r in 0..<rCount {
            let left = s.gap - (rowH[r] - icon)
            gapY[r] = left > 2.0 * stub ? left : 2.0 * stub
        }

        // An edge label needs the gap its edge crosses to be wide enough to hold it.
        let eCount = model.edges.count
        var ends = [Int](repeating: -1, count: eCount * 2)
        for k in 0..<eCount {
            let edge = model.edges[k]
            let a = index[edge.lhsId] ?? -1
            let b = index[edge.rhsId] ?? -1
            ends[k * 2] = a
            ends[k * 2 + 1] = b
            let lw = sizes.edgeW[k]
            if lw == 0.0 || a < 0 || b < 0 { continue }
            if nodeCol[a] != nodeCol[b] {
                let c = nodeCol[a] < nodeCol[b] ? nodeCol[a] : nodeCol[b]
                let need = ceil(lw) + 28.0
                if need > gapX[c] { gapX[c] = need }
            } else {
                let need = 2.0 * ceil(lw / 2.0) + 8.0
                if need > colW[nodeCol[a]] { colW[nodeCol[a]] = need }
                if nodeRow[a] != nodeRow[b] {
                    let r = nodeRow[a] < nodeRow[b] ? nodeRow[a] : nodeRow[b]
                    let needY = ceil(sizes.edgeH[k]) + 24.0
                    if needY > gapY[r] { gapY[r] = needY }
                }
            }
        }

        // Room around each group, kept on the rows and columns at its edges. A group that shares an
        // edge with a group inside it stands that much further out. Children come after their parents,
        // so walking backwards settles every group before the one that holds it.
        var c0 = [Int](repeating: 0, count: gCount)
        var c1 = [Int](repeating: 0, count: gCount)
        var r0 = [Int](repeating: 0, count: gCount)
        var r1 = [Int](repeating: 0, count: gCount)
        var insL = [Double](repeating: 0.0, count: gCount)
        var insR = [Double](repeating: 0.0, count: gCount)
        var insT = [Double](repeating: 0.0, count: gCount)
        var insB = [Double](repeating: 0.0, count: gCount)
        var headW = [Double](repeating: 0.0, count: gCount)
        var headH = [Double](repeating: 0.0, count: gCount)
        var colL = [Double](repeating: 0.0, count: cCount)
        var colR = [Double](repeating: 0.0, count: cCount)
        var rowT = [Double](repeating: 0.0, count: rCount)
        var rowB = [Double](repeating: 0.0, count: rCount)
        for g in 0..<gCount {
            c0[g] = colOf[grid.groupCol[g]] ?? 0
            c1[g] = colOf[grid.groupCol[g] + grid.groupCols[g] - 1] ?? 0
            r0[g] = rowOf[grid.groupRow[g]] ?? 0
            r1[g] = rowOf[grid.groupRow[g] + grid.groupRows[g] - 1] ?? 0
            let iconW = model.groups[g].icon != nil ? s.groupIcon + 1.0 : 0.0
            let tw = sizes.groupW[g]
            headW[g] = tw > 0.0 || iconW > 0.0 ? titleTop + iconW + tw : 0.0
            let th = tw > 0.0 ? titleTop + sizes.groupH[g] : 0.0
            headH[g] = iconW + 1.0 > th ? (iconW > 0.0 ? iconW + 1.0 : th) : th
        }
        var gi = gCount - 1
        while gi >= 0 {
            let g = gi
            gi -= 1
            let left = s.groupPad + insL[g]
            var right = s.groupPad + insR[g]
            let headRoom = headH[g] + 8.0
            let top = (headH[g] > 0.0 && headRoom > s.groupPad ? headRoom : s.groupPad) + insT[g]
            let bottom = s.groupPad + insB[g]
            if headW[g] > 0.0 {
                var inner = left + right
                var c = c0[g]
                while c <= c1[g] {
                    inner += colW[c] + (c < c1[g] ? colR[c] + gapX[c] + colL[c + 1] : 0.0)
                    c += 1
                }
                if headW[g] + 20.0 > inner { right += ceil(headW[g] + 20.0 - inner) }
            }
            insL[g] = left
            insR[g] = right
            insT[g] = top
            insB[g] = bottom
            if left > colL[c0[g]] { colL[c0[g]] = left }
            if right > colR[c1[g]] { colR[c1[g]] = right }
            if top > rowT[r0[g]] { rowT[r0[g]] = top }
            if bottom > rowB[r1[g]] { rowB[r1[g]] = bottom }
            let p = grid.groupParent[g]
            if p < 0 { continue }
            if c0[p] == c0[g] && left > insL[p] { insL[p] = left }
            if c1[p] == c1[g] && right > insR[p] { insR[p] = right }
            if r0[p] == r0[g] && top > insT[p] { insT[p] = top }
            if r1[p] == r1[g] && bottom > insB[p] { insB[p] = bottom }
        }

        var colX = [Double](repeating: 0.0, count: cCount)
        var rowY = [Double](repeating: 0.0, count: rCount)
        var innerW = 0.0
        for c in 0..<cCount {
            colX[c] = innerW + colL[c]
            innerW = colX[c] + colW[c] + colR[c] + (c < cCount - 1 ? gapX[c] : 0.0)
        }
        var innerH = 0.0
        for r in 0..<rCount {
            rowY[r] = innerH + rowT[r]
            innerH = rowY[r] + rowH[r] + rowB[r] + (r < rCount - 1 ? gapY[r] : 0.0)
        }
        var minX = 0.0
        var minY = 0.0
        var maxX = innerW
        var maxY = innerH

        var groupX = [Double](repeating: 0.0, count: gCount)
        var groupY = [Double](repeating: 0.0, count: gCount)
        var groupW = [Double](repeating: 0.0, count: gCount)
        var groupH = [Double](repeating: 0.0, count: gCount)
        for g in 0..<gCount {
            groupX[g] = colX[c0[g]] - insL[g]
            groupY[g] = rowY[r0[g]] - insT[g]
            groupW[g] = colX[c1[g]] + colW[c1[g]] + insR[g] - groupX[g]
            groupH[g] = rowY[r1[g]] + rowH[r1[g]] + insB[g] - groupY[g]
        }
        var nodeX = [Double](repeating: 0.0, count: nCount)
        var nodeY = [Double](repeating: 0.0, count: nCount)
        for i in 0..<nCount {
            nodeX[i] = colX[nodeCol[i]] + colW[nodeCol[i]] / 2.0
            nodeY[i] = rowY[nodeRow[i]]
        }

        func port(_ i: Int, _ side: Int, _ viaGroup: Bool) -> Port {
            let dx = side >= 0 && side < 4 ? dxs[side] : 0.0
            let dy = side >= 0 && side < 4 ? dys[side] : 0.0
            let cx = nodeX[i]
            let y = nodeY[i]
            var p = Port(x: cx, y: y + half, dx: dx, dy: dy, x0: cx - boxW[i] / 2.0, y0: y, x1: cx + boxW[i] / 2.0, y1: y + boxH[i], wire: false)
            if model.nodes[i].kind == .junction {
                p.x0 = cx
                p.x1 = cx
                p.y0 = p.y
                p.y1 = p.y
            } else if dx != 0.0 {
                p.x = cx + dx * half
            } else {
                p.y = dy < 0.0 ? y : y + boxH[i] + (sizes.nodeH[i] > 0.0 ? 2.0 : 0.0)
            }
            let g = viaGroup ? grid.nodeParent[i] : -1
            if g >= 0 {
                p.x0 = groupX[g]
                p.x1 = groupX[g] + groupW[g]
                p.y0 = groupY[g]
                p.y1 = groupY[g] + groupH[g]
                p.wire = model.nodes[i].kind == .junction
                if dx != 0.0 { p.x = dx < 0.0 ? p.x0 : p.x1 } else { p.y = dy < 0.0 ? p.y0 : p.y1 }
            }
            return p
        }

        var routes = [[Double]?](repeating: nil, count: eCount)
        var starts = [Port?](repeating: nil, count: eCount)
        var endPorts = [Port?](repeating: nil, count: eCount)
        var labelX = [Double](repeating: 0.0, count: eCount)
        var labelY = [Double](repeating: 0.0, count: eCount)
        var labelUpright = [Bool](repeating: false, count: eCount)
        for k in 0..<eCount {
            let edge = model.edges[k]
            let a = ends[k * 2]
            let b = ends[k * 2 + 1]
            if a < 0 || b < 0 { continue }
            var sp = port(a, ArchitectureLayout.turn(ArchitectureLayout.sideIndex(edge.lhsSide), s.transposed), edge.lhsGroup)
            var ep = port(b, ArchitectureLayout.turn(ArchitectureLayout.sideIndex(edge.rhsSide), s.transposed), edge.rhsGroup)
            if sp.x == ep.x && sp.y == ep.y && sp.dx == ep.dx {
                // An edge from a side back to the same side: part the two ends so it shows as a loop.
                let ady = abs(sp.dy)
                let adx = abs(sp.dx)
                sp.x -= 8.0 * ady
                sp.y -= 8.0 * adx
                ep.x += 8.0 * ady
                ep.y += 8.0 * adx
            }
            var routed = route(sp, ep)
            if sp.wire { routed = [nodeX[a], nodeY[a] + half] + routed }
            if ep.wire { routed = routed + [nodeX[b], nodeY[b] + half] }
            let points = simplify(routed)
            if points.count < 4 { continue }
            routes[k] = points
            starts[k] = sp
            endPorts[k] = ep
            var i = 0
            while i + 1 < points.count {
                if points[i] - 4.0 < minX { minX = points[i] - 4.0 }
                if points[i] + 4.0 > maxX { maxX = points[i] + 4.0 }
                if points[i + 1] - 4.0 < minY { minY = points[i + 1] - 4.0 }
                if points[i + 1] + 4.0 > maxY { maxY = points[i + 1] + 4.0 }
                i += 2
            }
            let lw = sizes.edgeW[k]
            let lh = sizes.edgeH[k]
            if lw <= 0.0 { continue }
            // The longest level run that holds the label, else the longest run.
            var best = -1
            var bestLength = -1.0
            var flat = -1
            var flatLength = -1.0
            i = 0
            while i + 3 < points.count {
                let level = abs(points[i + 1] - points[i + 3]) < 0.01
                let length = abs(points[i] - points[i + 2]) + abs(points[i + 1] - points[i + 3])
                if length > bestLength {
                    best = i
                    bestLength = length
                }
                if level && length > flatLength {
                    flat = i
                    flatLength = length
                }
                i += 2
            }
            let at = flatLength >= lw + 8.0 ? flat : best
            if at < 0 || at + 3 >= points.count { continue }
            var x = (points[at] + points[at + 2]) / 2.0
            var y = (points[at + 1] + points[at + 3]) / 2.0
            let upright = abs(points[at] - points[at + 2]) < 0.01
            let w = lw + 8.0
            if !upright {
                // Mermaid's place for a level edge's label: just below the line (its first line's middle 1 em below).
                y += lh / 2.0 + 4.0
            }
            // On a short run next to a node the label would land on the node, so it moves off to the side.
            for p in [sp, ep] {
                if x + w / 2.0 <= p.x0 || x - w / 2.0 >= p.x1 || y + lh / 2.0 <= p.y0 || y - lh / 2.0 >= p.y1 { continue }
                if upright {
                    x = x >= (p.x0 + p.x1) / 2.0 ? p.x1 + w / 2.0 + 4.0 : p.x0 - w / 2.0 - 4.0
                } else {
                    y = y >= (p.y0 + p.y1) / 2.0 ? p.y1 + lh / 2.0 + 4.0 : p.y0 - lh / 2.0 - 4.0
                }
            }
            labelX[k] = x
            labelY[k] = y
            labelUpright[k] = upright
            if x - w / 2.0 < minX { minX = x - w / 2.0 }
            if x + w / 2.0 > maxX { maxX = x + w / 2.0 }
            if y - lh / 2.0 < minY { minY = y - lh / 2.0 }
            if y + lh / 2.0 > maxY { maxY = y + lh / 2.0 }
        }
        return Geometry(
            nodeX: nodeX, nodeY: nodeY, boxW: boxW, boxH: boxH, groupX: groupX, groupY: groupY, groupW: groupW, groupH: groupH, routes: routes,
            starts: starts, ends: endPorts, labelX: labelX, labelY: labelY, labelUpright: labelUpright, minX: minX, minY: minY, maxX: maxX,
            maxY: maxY
        )
    }

    /// An orthogonal route from one port to another, each left along its side's normal.
    private static func route(_ s: Port, _ e: Port) -> [Double] {
        let sx = s.x
        let sy = s.y
        let sdx = s.dx
        let sdy = s.dy
        let ex = e.x
        let ey = e.y
        let edx = e.dx
        let edy = e.dy
        let s1x = sx + sdx * stub
        let s1y = sy + sdy * stub
        let e1x = ex + edx * stub
        let e1y = ey + edy * stub
        if sdx * edx + sdy * edy == 0.0 {
            let cx = sdx != 0.0 ? ex : sx
            let cy = sdx != 0.0 ? sy : ey
            if (cx - sx) * sdx + (cy - sy) * sdy > 0.0 && (cx - ex) * edx + (cy - ey) * edy > 0.0 { return [sx, sy, cx, cy, ex, ey] }
            return sdx != 0.0 ? [sx, sy, s1x, s1y, s1x, e1y, e1x, e1y, ex, ey] : [sx, sy, s1x, s1y, e1x, s1y, e1x, e1y, ex, ey]
        }
        let sideways = sdx != 0.0
        let offset = sideways ? ey - sy : ex - sx
        if sdx == -edx && sdy == -edy {
            let ahead = (ex - sx) * sdx + (ey - sy) * sdy
            if ahead > 0.0 {
                if abs(offset) < 0.5 { return [sx, sy, ex, ey] }
                // Turn midway between the two boxes, which is clear of both titles, when there is such a place.
                if sideways {
                    let lo = sdx > 0.0 ? s.x1 : e.x1
                    let hi = sdx > 0.0 ? e.x0 : s.x0
                    let mx = lo < hi ? (lo + hi) / 2.0 : (sx + ex) / 2.0
                    return [sx, sy, mx, sy, mx, ey, ex, ey]
                }
                let lo = sdy > 0.0 ? s.y1 : e.y1
                let hi = sdy > 0.0 ? e.y0 : s.y0
                let my = lo < hi ? (lo + hi) / 2.0 : (sy + ey) / 2.0
                return [sx, sy, sx, my, ex, my, ex, ey]
            }
        } else if abs(offset) >= 1.0 {
            if sideways {
                let x = sdx > 0.0 ? (sx > ex ? sx : ex) + stub : (sx < ex ? sx : ex) - stub
                return [sx, sy, x, sy, x, ey, ex, ey]
            }
            let y = sdy > 0.0 ? (sy > ey ? sy : ey) + stub : (sy < ey ? sy : ey) - stub
            return [sx, sy, sx, y, ex, y, ex, ey]
        }
        // The straight way is blocked by one of the two nodes: go between them, or around both.
        if sideways {
            let lane: Double
            if s.y1 + stub <= e.y0 {
                lane = (s.y1 + e.y0) / 2.0
            } else if e.y1 + stub <= s.y0 {
                lane = (e.y1 + s.y0) / 2.0
            } else {
                lane = (s.y1 > e.y1 ? s.y1 : e.y1) + stub
            }
            return [sx, sy, s1x, sy, s1x, lane, e1x, lane, e1x, ey, ex, ey]
        }
        let lane: Double
        if s.x1 + stub <= e.x0 {
            lane = (s.x1 + e.x0) / 2.0
        } else if e.x1 + stub <= s.x0 {
            lane = (e.x1 + s.x0) / 2.0
        } else {
            lane = (s.x1 > e.x1 ? s.x1 : e.x1) + stub
        }
        return [sx, sy, sx, s1y, lane, s1y, lane, e1y, ex, e1y, ex, ey]
    }

    /// Drops repeated points and joins runs that continue in a straight line.
    private static func simplify(_ p: [Double]) -> [Double] {
        guard p.count >= 2 else { return p }
        var out: [Double] = [p[0], p[1]]
        var i = 2
        while i + 1 < p.count {
            let x = p[i]
            let y = p[i + 1]
            let n = out.count
            let sameX = abs(x - out[n - 2]) < 0.01
            let sameY = abs(y - out[n - 1]) < 0.01
            i += 2
            if sameX && sameY { continue }
            if n >= 4 && ((sameX && abs(out[n - 4] - out[n - 2]) < 0.01) || (sameY && abs(out[n - 3] - out[n - 1]) < 0.01)) {
                out[n - 2] = x
                out[n - 1] = y
            } else {
                out.append(x)
                out.append(y)
            }
        }
        return out
    }

    // ---- The scene ----

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: ArchitectureModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy, _ prior: AdaptationDecision?
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy, prior)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy, prior)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The name a node is read by: its title, else its id.
    private static func nameOf(_ node: ArchitectureNode) -> String { node.title ?? node.id }

    /// The text drawn on an icon square: a service's text, or a pack icon's name (after its pack's prefix).
    private static func squareText(_ node: ArchitectureNode) -> String? {
        if let t = node.iconText { return t }
        guard let icon = node.icon else { return nil }
        if ArchitectureIcons.isBuiltIn(icon) { return nil }
        let units = Array(icon.utf16)
        var colon = -1
        for k in units.indices where units[k] == ch(":") { colon = k }
        return colon >= 0 && colon + 1 < units.count ? utf16String(units[(colon + 1)...]) : icon
    }

    /// The texts to measure, in order: each node's label and square text, each edge's label, each group's title.
    private static func requests(_ model: ArchitectureModel, _ s: Settings, _ fontSize: Double) -> [TextRequest] {
        var out: [TextRequest] = []
        out.reserveCapacity(model.nodes.count * 2 + model.edges.count + model.groups.count)
        for node in model.nodes {
            out.append(TextRequest(node.kind == .service ? node.title ?? "" : "", size: fontSize, maxWidth: s.wrap))
            out.append(TextRequest(squareText(node) ?? "", size: fontSize, maxWidth: s.icon - 2.0 * iconTextInset))
        }
        for edge in model.edges { out.append(TextRequest(edge.title ?? "", size: fontSize, maxWidth: s.wrap)) }
        for group in model.groups { out.append(TextRequest(group.title ?? "", size: fontSize, maxWidth: s.compact ? s.wrap * 2.0 : titleWrap)) }
        return out
    }

    private static func sizes(_ model: ArchitectureModel, _ measured: [TextMeasurement], _ fontSize: Double) -> Sizes {
        let nCount = model.nodes.count
        let eCount = model.edges.count
        let gCount = model.groups.count
        func m(_ k: Int) -> TextMeasurement {
            k >= 0 && k < measured.count ? measured[k] : TextMeasurement(width: 0.0, height: 0.0, lines: [], overflowed: false)
        }
        var nodeW: [Double] = []
        var nodeH: [Double] = []
        var lead: [Double] = []
        for i in 0..<nCount {
            let t = m(i * 2)
            nodeW.append(t.width)
            nodeH.append(t.lines.isEmpty || t.width <= 0.0 ? 0.0 : t.height)
            // Mermaid's createText puts the first line's middle 1 em below the icon.
            let first = t.lines.first.map { $0.ascent + $0.descent } ?? 0.0
            let l = fontSize - first / 2.0
            lead.append(l > 0.0 ? l : 0.0)
        }
        var edgeW: [Double] = []
        var edgeH: [Double] = []
        for k in 0..<eCount {
            let t = m(nCount * 2 + k)
            edgeW.append(t.width)
            edgeH.append(t.width > 0.0 ? t.height : 0.0)
        }
        var groupW: [Double] = []
        var groupH: [Double] = []
        for g in 0..<gCount {
            let t = m(nCount * 2 + eCount + g)
            groupW.append(t.width)
            groupH.append(t.width > 0.0 ? t.height : 0.0)
        }
        return Sizes(nodeW: nodeW, nodeH: nodeH, nodeLead: lead, edgeW: edgeW, edgeH: edgeH, groupW: groupW, groupH: groupH)
    }

    /// The canvas width of `g` with `s`'s padding.
    private static func width(_ g: Geometry, _ s: Settings) -> Double { g.maxX - g.minX + 2.0 * s.canvasPad }

    private static func build(
        _ model: ArchitectureModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy, _ prior: AdaptationDecision?
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        if !control.charge(model.nodes.count + model.edges.count + model.groups.count + 4) { return nil }
        var s = settings(model, false, false)
        guard var grid = ArchitectureLayout.place(model, false, control) else { return nil }
        var requests = Self.requests(model, s, fontSize)
        guard var measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }
        var rounds = 1
        var layouts = 1
        var geo = geometry(model, grid, s, Self.sizes(model, measured, fontSize))
        let budget = viewport.budget(fontSize)
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let flip = FlipPolicy.of(
            canFlip: policy == .adaptive && ArchitectureFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior
        )
        if policy == .adaptive && budget != Double.infinity && !flip.keeps(width(geo, s)) {
            // As authored, should it turn back after a turn that cannot stay.
            let authored = s
            let authoredRequests = requests
            let authoredMeasured = measured
            let authoredGeo = geo
            s = settings(model, true, false)
            requests = Self.requests(model, s, fontSize)
            guard let again = Planner.measureOnce(measurer, requests), again.count == requests.count else { throw MeasurerFailed() }
            measured = again
            rounds += 1
            let sz = Self.sizes(model, measured, fontSize)
            geo = geometry(model, grid, s, sz)
            layouts += 1
            adaptations.append(Adaptations.compactSpacing)
            // A new turn needs a grid with more columns than rows; one already made is kept or not by the rule.
            if flip.tries(width(geo, s)) && (wide(grid) || flip.priorFlipped) {
                let turnedSettings = settings(model, true, true)
                guard let turnedGrid = ArchitectureLayout.place(model, true, control) else { return nil }
                let turned = geometry(model, turnedGrid, turnedSettings, sz)
                layouts += 1
                if flip.narrower(width(turned, turnedSettings), width(geo, s)) {
                    s = turnedSettings
                    grid = turnedGrid
                    geo = turned
                    adaptations.append(Adaptations.turnGrid)
                    decision = AdaptationDecision.flippedDecision
                }
            }
            if !decision.flipped && !flip.keeps(width(geo, s)) && flip.turnsBack(width(authoredGeo, authored)) {
                s = authored
                requests = authoredRequests
                measured = authoredMeasured
                geo = authoredGeo
                adaptations.removeAll()
            }
        }
        if !control.charge(model.edges.count * 4 + 1) { return nil }

        let ox = s.canvasPad - geo.minX
        let oy = s.canvasPad - geo.minY
        let sceneWidth = geo.maxX - geo.minX + 2.0 * s.canvasPad
        let sceneHeight = geo.maxY - geo.minY + 2.0 * s.canvasPad
        let variables = theme.sources.variables(model.themeVariables)
        let edgeWidth = width(variables, "archEdgeWidth", 3.0)
        let groupWidth = width(variables, "archGroupBorderWidth", 2.0)
        let nCount = model.nodes.count
        let eCount = model.edges.count
        let gCount = model.groups.count
        let textColor = ColorRef.token(textToken)

        var clusterOps: [DrawOp] = []
        var edgeOps: [DrawOp] = []
        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var edgeElements: [SceneElement] = []
        var groupElements: [SceneElement] = []
        let order = readingOrder(model, grid)

        // Groups: Mermaid's dashed outline, the icon at the top-left corner and the title after it.
        let dashed = Stroke(.token(groupToken), groupWidth, [8.0, 8.0])
        for g in 0..<gCount {
            let group = model.groups[g]
            let x = geo.groupX[g] + ox
            let y = geo.groupY[g] + oy
            let box = Box(x, y, geo.groupW[g], geo.groupH[g])
            var ops: [DrawOp] = []
            ops.append(.rect(DrawOp.Rect(x, y, box.width, box.height, 0.0, nil, dashed)))
            var textLeft = x + titleTop
            if let icon = group.icon {
                let gs = s.groupIcon
                ops.append(
                    contentsOf: ArchitectureIcons.ops(icon, x + 1.0, y + 1.0, gs)
                        ?? [.rect(DrawOp.Rect(x + 1.0, y + 1.0, gs, gs, 0.0, .literal(ArchitectureIcons.square), nil))]
                )
                textLeft += gs + 1.0
            }
            let q = nCount * 2 + eCount + g
            let m = measured[q]
            if m.width > 0.0 {
                let top = group.icon != nil ? y + 1.0 + s.groupIcon / 2.0 - m.height / 2.0 : y + titleTop
                ops.append(.text(SceneText.placed(requests[q], m, left: textLeft, top: top, width: m.width, align: .left, color: textColor)))
            }
            clusterOps.append(.group(DrawOp.Group(group.elementId, ops)))
            let parent = group.parent.map { "cluster:" + $0 }
            groupElements.append(
                SceneElement(
                    group.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Group: " + (group.title ?? group.id),
                    order[nCount + g], parent, group.range
                )
            )
        }

        // Edges: square-cornered lines, Mermaid's triangle arrows, labels below a level run or on an upright one.
        let line = Stroke(.token(edgeToken), edgeWidth, [])
        let arrowSize = s.icon / 6.0
        for k in 0..<eCount {
            let edge = model.edges[k]
            guard let points = geo.routes[k], let sp = geo.starts[k], let ep = geo.ends[k] else { continue }
            var ops: [DrawOp] = []
            var commands: [PathCommand] = []
            var hitPoints: [Point] = []
            var i = 0
            while i + 1 < points.count {
                let px = points[i] + ox
                let py = points[i + 1] + oy
                commands.append(i == 0 ? .moveTo(x: px, y: py) : .lineTo(x: px, y: py))
                hitPoints.append(Point(px, py))
                i += 2
            }
            ops.append(.path(DrawOp.Path(commands, nil, line)))
            if edge.lhsInto { ops.append(arrow(sp, ox, oy, arrowSize)) }
            if edge.rhsInto { ops.append(arrow(ep, ox, oy, arrowSize)) }
            var labelBox: Box?
            let q = nCount * 2 + k
            let m = measured[q]
            if m.width > 0.0 {
                let cx = geo.labelX[k] + ox
                let cy = geo.labelY[k] + oy
                let text = SceneText.centered(requests[q], m, centerX: cx, centerY: cy, color: textColor)
                if geo.labelUpright[k] {
                    ops.append(contentsOf: SceneText.withBackground(text, fill: .token(Tokens.background), paddingX: 4.0, paddingY: 2.0))
                } else {
                    ops.append(.text(text))
                }
                labelBox = text.box
            }
            edgeOps.append(.group(DrawOp.Group(edge.elementId, ops)))
            guard let firstPoint = hitPoints.first else { continue }
            var x0 = firstPoint.x
            var y0 = firstPoint.y
            var x1 = x0
            var y1 = y0
            for p in hitPoints {
                if p.x < x0 { x0 = p.x }
                if p.y < y0 { y0 = p.y }
                if p.x > x1 { x1 = p.x }
                if p.y > y1 { y1 = p.y }
            }
            let half = edgeWidth / 2.0
            let bounds = Box(x0 - half, y0 - half, x1 - x0 + edgeWidth, y1 - y0 + edgeWidth)
            edgeElements.append(
                SceneElement(
                    edge.elementId, .edge, bounds, .polyline(HitShape.Polyline(hitPoints, half)), labelBox, spoken(model, edge),
                    order[nCount + gCount + k], nil, edge.range
                )
            )
        }

        // Services and junctions.
        let outline = Stroke(.token(groupToken), groupWidth, [8.0, 8.0])
        for i in 0..<nCount {
            let node = model.nodes[i]
            let cx = geo.nodeX[i] + ox
            let top = geo.nodeY[i] + oy
            let left = cx - s.icon / 2.0
            var ops: [DrawOp] = []
            let box = Box(cx - geo.boxW[i] / 2.0, top, geo.boxW[i], geo.boxH[i])
            if node.kind == .service {
                let builtIn = node.icon.flatMap { ArchitectureIcons.ops($0, left, top, s.icon) }
                if let builtIn {
                    ops.append(contentsOf: builtIn)
                } else if node.icon != nil || node.iconText != nil {
                    ops.append(.rect(DrawOp.Rect(left, top, s.icon, s.icon, 0.0, .literal(ArchitectureIcons.square), nil)))
                    let q = i * 2 + 1
                    let m = clamped(measured[q], s.icon - 2.0)
                    if m.width > 0.0 {
                        ops.append(.text(SceneText.centered(requests[q], m, centerX: cx, centerY: top + s.icon / 2.0, color: .literal(ArchitectureIcons.glyph))))
                    }
                } else {
                    ops.append(.path(DrawOp.Path(blankOutline(left, top, s.icon), nil, outline)))
                }
                let m = measured[i * 2]
                if m.width > 0.0 {
                    let labelTop = top + s.icon + (geo.boxH[i] - s.icon - m.height)
                    ops.append(
                        .text(SceneText.placed(requests[i * 2], m, left: cx - m.width / 2.0, top: labelTop, width: m.width, align: .center, color: textColor))
                    )
                }
            }
            nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
            let parent = node.parent.map { "cluster:" + $0 }
            let spokenText = node.kind == .junction ? "Junction " + node.id : spokenService(model, node)
            nodeElements.append(
                SceneElement(node.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, spokenText, order[i], parent, node.range)
            )
        }

        var ops: [DrawOp] = []
        ops.append(contentsOf: clusterOps)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: nodeOps)
        var elements: [SceneElement] = []
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: edgeElements)
        elements.append(contentsOf: groupElements)

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        let fitScale = viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor ? viewport.widthClass.floor / sceneWidth : 1.0
        let report = AdaptationReport(
            adaptations, fallback, policy, widthClass, nil, s.compact ? s.wrap : nil, 0, fits, fontSize * fitScale, rounds, layouts, decision
        )
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.title ?? model.frontmatterTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// Whether the grid has more columns than rows: turning it makes it narrower.
    private static func wide(_ grid: ArchitectureGrid) -> Bool {
        var c0 = Int.max
        var c1 = Int.min
        var r0 = Int.max
        var r1 = Int.min
        for i in grid.col.indices where i < grid.row.count {
            if grid.col[i] < c0 { c0 = grid.col[i] }
            if grid.col[i] > c1 { c1 = grid.col[i] }
            if grid.row[i] < r0 { r0 = grid.row[i] }
            if grid.row[i] > r1 { r1 = grid.row[i] }
        }
        return !grid.col.isEmpty && c1 - c0 > r1 - r0
    }

    /// Mermaid's arrow at `p`: a triangle `size` long, its tip 2 past the port into what it points at.
    private static func arrow(_ p: Port, _ ox: Double, _ oy: Double, _ size: Double) -> DrawOp {
        let dx = -p.dx
        let dy = -p.dy
        let tipX = p.x + ox + dx * arrowReach
        let tipY = p.y + oy + dy * arrowReach
        let baseX = tipX - dx * size
        let baseY = tipY - dy * size
        let px = -dy * size / 2.0
        let py = dx * size / 2.0
        let commands: [PathCommand] = [
            .moveTo(x: tipX, y: tipY), .lineTo(x: baseX + px, y: baseY + py), .lineTo(x: baseX - px, y: baseY - py), .close,
        ]
        return .path(DrawOp.Path(commands, .token(arrowToken), nil))
    }

    /// Mermaid's outline for a service with neither icon nor text: `M0,s V5 Q0,0 5,0 H(s−5) Q s,0 s,5 V s Z`, its curves as cubics.
    private static func blankOutline(_ x: Double, _ y: Double, _ size: Double) -> [PathCommand] {
        let k = 5.0 - 5.0 * 2.0 / 3.0
        return [
            .moveTo(x: x, y: y + size),
            .lineTo(x: x, y: y + 5.0),
            .cubicTo(x1: x, y1: y + k, x2: x + k, y2: y, x: x + 5.0, y: y),
            .lineTo(x: x + size - 5.0, y: y),
            .cubicTo(x1: x + size - k, y1: y, x2: x + size, y2: y + k, x: x + size, y: y + 5.0),
            .lineTo(x: x + size, y: y + size),
            .close,
        ]
    }

    /// A square's text cut to the lines that fit in `room` (Mermaid clamps it to its square too).
    private static func clamped(_ m: TextMeasurement, _ room: Double) -> TextMeasurement {
        var keep = 0
        while keep < m.lines.count && m.lines[keep].baseline + m.lines[keep].descent <= room { keep += 1 }
        if keep >= m.lines.count { return m }
        if keep == 0 { return TextMeasurement(width: 0.0, height: 0.0, lines: [], overflowed: true) }
        let lines = Array(m.lines[0..<keep])
        var w = 0.0
        for l in lines where l.width > w { w = l.width }
        let last = lines[keep - 1]
        return TextMeasurement(width: w, height: last.baseline + last.descent, lines: lines, overflowed: true)
    }

    /// `archEdgeWidth` or `archGroupBorderWidth` from the source's themeVariables (a number, `px` allowed), else `fallback`.
    private static func width(_ variables: [ThemeVariable], _ name: String, _ fallback: Double) -> Double {
        var w = fallback
        for v in variables where v.name.utf16.elementsEqual(name.utf16) {
            let t = MermaidLexing.jsTrim(v.value)
            let body = t.utf16HasSuffix("px") ? t.utf16DropLast(2) : t
            var ok = !body.isEmpty
            var dot = false
            for c in body.utf16 {
                if c == ch(".") && !dot {
                    dot = true
                } else if c < ch("0") || c > ch("9") {
                    ok = false
                }
            }
            if ok, let d = Double(body), d >= 0.0 { w = d > maxWidth ? maxWidth : d }
        }
        return w
    }

    private static func spokenService(_ model: ArchitectureModel, _ node: ArchitectureNode) -> String {
        var sb = nameOf(node) + ", service"
        if let icon = node.icon { sb += ", icon " + icon }
        if let text = node.iconText { sb += ", " + text }
        if let p = node.parent {
            let title = model.groups.first(where: { $0.id.utf16.elementsEqual(p.utf16) })?.title
            sb += ", in " + (title ?? p)
        }
        return sb
    }

    private static func spoken(_ model: ArchitectureModel, _ edge: ArchitectureEdge) -> String {
        let l = model.nodes.first(where: { $0.id.utf16.elementsEqual(edge.lhsId.utf16) }).map { nameOf($0) } ?? edge.lhsId
        let r = model.nodes.first(where: { $0.id.utf16.elementsEqual(edge.rhsId.utf16) }).map { nameOf($0) } ?? edge.rhsId
        let base: String
        if edge.lhsInto && edge.rhsInto {
            base = l + " and " + r + ", both ways"
        } else if edge.rhsInto {
            base = l + " to " + r
        } else if edge.lhsInto {
            base = r + " to " + l
        } else {
            base = l + " and " + r
        }
        return edge.title.map { base + ": " + $0 } ?? base
    }

    /// The reading order: the diagram's top-level groups and nodes by their cells (row by row), each
    /// group followed by what it holds in the same way, then the edges in source order. Indexed by
    /// node, then group, then edge.
    private static func readingOrder(_ model: ArchitectureModel, _ grid: ArchitectureGrid) -> [Int] {
        let nCount = model.nodes.count
        let gCount = model.groups.count
        var order = [Int](repeating: 0, count: nCount + gCount + model.edges.count)
        // Children of each container (groups, then the root at gCount), as items: nodes, then N + group.
        var kids = [[Int]](repeating: [], count: gCount + 1)
        for i in 0..<nCount { kids[grid.nodeParent[i] < 0 ? gCount : grid.nodeParent[i]].append(i) }
        for g in 0..<gCount { kids[grid.groupParent[g] < 0 ? gCount : grid.groupParent[g]].append(nCount + g) }
        func rowOf(_ item: Int) -> Int { item < nCount ? grid.row[item] : grid.groupRow[item - nCount] }
        func colOf(_ item: Int) -> Int { item < nCount ? grid.col[item] : grid.groupCol[item - nCount] }
        for c in kids.indices {
            // parity: a total order: the index breaks ties.
            kids[c].sort { a, b in
                if rowOf(a) != rowOf(b) { return rowOf(a) < rowOf(b) }
                if colOf(a) != colOf(b) { return colOf(a) < colOf(b) }
                return a < b
            }
        }
        var next = 0
        var stack: [Int] = []
        for item in kids[gCount].reversed() { stack.append(item) }
        while let item = stack.popLast() {
            if item >= 0 && item < order.count { order[item] = next }
            next += 1
            if item >= nCount {
                for child in kids[item - nCount].reversed() { stack.append(child) }
            }
        }
        for k in model.edges.indices { order[nCount + gCount + k] = next + k }
        return order
    }

    // ---- The size guess ----

    /// `EstimatedSize.of` for `model`: the same grid and geometry, each text guessed at an average 0.6
    /// em a character, wrapped at its width; as the scene, adaptive at a bounded width it is drawn with
    /// tight spacing, and turned when that is narrower.
    static func estimate(_ model: ArchitectureModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let fontSize = 14.0
        let control = Control()
        guard let grid = ArchitectureLayout.place(model, false, control) else { return EstimatedSize.zero }
        var s = settings(model, false, false)
        var geo = geometry(model, grid, s, guessed(model, s, fontSize))
        let budget = viewport.budget(fontSize)
        // The scene's ladder and rule, with no earlier decision: a guess is never streamed nor turned before.
        let flip = FlipPolicy.of(canFlip: policy == .adaptive && ArchitectureFamily.canFlip(model), budget: budget, streaming: false, prior: nil)
        if policy == .adaptive && budget != Double.infinity && !flip.keeps(width(geo, s)) {
            s = settings(model, true, false)
            let sz = guessed(model, s, fontSize)
            geo = geometry(model, grid, s, sz)
            if flip.tries(width(geo, s)) && (wide(grid) || flip.priorFlipped) {
                let t = settings(model, true, true)
                guard let turnedGrid = ArchitectureLayout.place(model, true, control) else { return EstimatedSize.zero }
                let turned = geometry(model, turnedGrid, t, sz)
                if flip.narrower(width(turned, t), width(geo, s)) {
                    s = t
                    geo = turned
                }
            }
        }
        return EstimatedSize(width: width(geo, s), height: geo.maxY - geo.minY + 2.0 * s.canvasPad)
    }

    private static func guessed(_ model: ArchitectureModel, _ s: Settings, _ fontSize: Double) -> Sizes {
        let requests = Self.requests(model, s, fontSize)
        var measured: [TextMeasurement] = []
        measured.reserveCapacity(requests.count)
        for r in requests {
            let total = Double(r.text.utf16.count) * 0.6 * fontSize
            if total <= 0.0 {
                measured.append(TextMeasurement(width: 0.0, height: 0.0, lines: [], overflowed: false))
                continue
            }
            let w = total > r.maxWidth ? r.maxWidth : total
            let lines = ceil(total / w)
            let lineHeight = fontSize * 1.2
            let line = Line(start: 0, end: r.text.utf16.count, width: w, ascent: fontSize * 0.9, descent: fontSize * 0.3, baseline: fontSize * 0.9)
            measured.append(TextMeasurement(width: w, height: lines * lineHeight, lines: [line], overflowed: false))
        }
        return sizes(model, measured, fontSize)
    }
}
