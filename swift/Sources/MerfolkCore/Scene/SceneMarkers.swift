// The edge-end markers every family draws, as scene ops: internal tier (`package` access). Port
// changes line by line to SceneMarkers.kt. Arithmetic and squareRoot only (tools/check-float-ops.sh).
//
// The marker shapes, reference points and line offsets are Mermaid 12.2.0's (MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist): rendering-util/rendering-elements/markers.js (class, state, ER and
// flowchart markers), diagrams/sequence/svgDraw.js (the sequence diagram's arrowheads) and
// utils/lineWithOffset.ts (markerOffsets). See THIRD_PARTY_NOTICES.md.

/// A marker at the end of a line, by the Mermaid marker it draws. Each is drawn pointing along the
/// line into what it touches; a start marker is the same marker placed at the line's start, pointing
/// back. Paint roles: filled ones in the line colour; open ones outlined in the line colour on the
/// background colour, so the line does not show through.
package enum MarkerKind: CaseIterable, Sendable {
    /// markers.js `pointEnd`: a filled triangle (flowchart-style arrow). Line offset 4.
    case point
    /// markers.js `circleEnd`: a filled circle.
    case circle
    /// markers.js `crossEnd`: an X, stroked 2 wide.
    case cross
    /// markers.js `barbEnd`: the state diagram's barbed arrow, filled. Line offset 0 (the line runs under it).
    case barb
    /// markers.js `extensionEnd`: the class diagram's inheritance triangle, open. Line offset 17.25.
    case `extension`
    /// markers.js `compositionEnd`: a filled diamond. Line offset 17.25.
    case composition
    /// markers.js `aggregationEnd`: an open diamond. Line offset 17.25.
    case aggregation
    /// markers.js `dependencyEnd`: the class diagram's dependency arrow, filled. Line offset 6.
    case dependency
    /// markers.js `lollipopEnd`: an open circle (a provided interface). Line offset 13.5.
    case lollipop
    /// markers.js `onlyOneEnd`: ER exactly one, two bars.
    case erOnlyOne
    /// markers.js `zeroOrOneEnd`: ER zero or one, a bar and an open circle.
    case erZeroOrOne
    /// markers.js `oneOrMoreEnd`: ER one or more, a bar and a crow's foot.
    case erOneOrMore
    /// markers.js `zeroOrMoreEnd`: ER zero or more, an open circle and a crow's foot.
    case erZeroOrMore
    /// svgDraw.js `arrowhead`: the sequence diagram's filled arrowhead (`->>`, `-->>`).
    case sequenceArrow
    /// svgDraw.js `filled-head`: the sequence diagram's async arrowhead (`-)`), in stroke-width units.
    case sequenceAsync
    /// svgDraw.js `crosshead`: the sequence diagram's cross (`-x`), in stroke-width units.
    case sequenceCross
    /// svgDraw.js `solidTopArrowHead`: the upper half of an arrowhead (`-|\`).
    case sequenceHalfTop
    /// svgDraw.js `solidBottomArrowHead`: the lower half of an arrowhead (`-|/`).
    case sequenceHalfBottom
    /// svgDraw.js `stickTopArrowHead`: one stroke of an open arrowhead, above the line (`-\\`).
    case sequenceStickTop
    /// svgDraw.js `stickBottomArrowHead`: one stroke below the line (`-//`).
    case sequenceStickBottom
    /// markers.js `requirement_contains_neo`: a circle with a cross, 20 long, its reference point on the
    /// line's start. Mermaid orients it along the line, away from the node it touches: placed with the
    /// line's direction there, not pointing into the node.
    case requirementContains
    /// markers.js `requirement_arrow_neo`: an open arrowhead, its 25 × 20 viewBox drawn 20 wide (scale 0.8).
    case requirementArrow
}

/// A placed marker: its `ops` (in draw order, after the line), the `points` its extent covers (for
/// bounds and hit shapes), and `lineEnd`, where the line should stop: the kind's offset back from the
/// end point along the line.
package struct PlacedMarker: Sendable {
    package let ops: [DrawOp]
    package let points: [Point]
    package let lineEnd: Point
}

/// How a marker part is painted.
private enum MarkerPaint {
    /// Filled with the line colour, no outline.
    case fill
    /// Filled and outlined with the line colour.
    case fillStroke
    /// Outlined in the line colour, filled with the background (hides the line under it).
    case open
    /// Outlined only (strokes such as bars and crosses).
    case stroke
}

/// One marker part: a path, as `M`/`L`/`Q`/`Z` opcodes with absolute coordinates, or a circle.
private enum MarkerPart {
    /// Opcodes: 0 = M x y, 1 = L x y, 2 = Q x1 y1 x y, 3 = Z.
    case shape(MarkerPaint, [Double])
    case circle(MarkerPaint, Double, Double, Double)
}

/// One marker's geometry in Mermaid's marker coordinates (see SceneMarkers.kt's `MarkerSpec`).
private struct MarkerSpec {
    let parts: [MarkerPart]
    let refX: Double
    let refY: Double
    let scale: Double
    let offset: Double
    let strokeWidth: Double
    var strokeUnits = false
}

package enum SceneMarkers {
    private static let m = 0.0
    private static let l = 1.0
    private static let q = 2.0
    private static let z = 3.0

    private static func spec(_ kind: MarkerKind) -> MarkerSpec {
        switch kind {
        case .point:
            // 'M 0 0 L 10 5 L 0 10 z', viewBox 10 × 10 drawn 8 wide: scale 0.8.
            return MarkerSpec(parts: [.shape(.fillStroke, [m, 0, 0, l, 10, 5, l, 0, 10, z])], refX: 5, refY: 5, scale: 0.8, offset: 4, strokeWidth: 1)
        case .circle:
            // circle (5, 5) r 5, viewBox 10 × 10 drawn 11 wide: scale 1.1.
            return MarkerSpec(parts: [.circle(.fillStroke, 5, 5, 5)], refX: 11, refY: 5, scale: 1.1, offset: 0, strokeWidth: 1)
        case .cross:
            // 'M 1,1 l 9,9 M 10,1 l -9,9', viewBox 11 × 11 drawn 11 wide.
            return MarkerSpec(parts: [.shape(.stroke, [m, 1, 1, l, 10, 10, m, 10, 1, l, 1, 10])], refX: 12, refY: 5.2, scale: 1, offset: 0, strokeWidth: 2)
        case .barb:
            return MarkerSpec(parts: [.shape(.fill, [m, 19, 7, l, 9, 13, l, 14, 7, l, 9, 1, z])], refX: 19, refY: 7, scale: 1, offset: 0, strokeWidth: 1)
        case .extension:
            return MarkerSpec(parts: [.shape(.open, [m, 1, 1, l, 1, 13, l, 18, 7, z])], refX: 1, refY: 7, scale: 1, offset: 17.25, strokeWidth: 1)
        case .composition:
            return MarkerSpec(
                parts: [.shape(.fillStroke, [m, 18, 7, l, 9, 13, l, 1, 7, l, 9, 1, z])], refX: 1, refY: 7, scale: 1, offset: 17.25, strokeWidth: 1
            )
        case .aggregation:
            return MarkerSpec(parts: [.shape(.open, [m, 18, 7, l, 9, 13, l, 1, 7, l, 9, 1, z])], refX: 1, refY: 7, scale: 1, offset: 17.25, strokeWidth: 1)
        case .dependency:
            return MarkerSpec(
                parts: [.shape(.fillStroke, [m, 18, 7, l, 9, 13, l, 14, 7, l, 9, 1, z])], refX: 13, refY: 7, scale: 1, offset: 6, strokeWidth: 1
            )
        case .lollipop:
            return MarkerSpec(parts: [.circle(.open, 7, 7, 6)], refX: 1, refY: 7, scale: 1, offset: 13.5, strokeWidth: 1)
        case .erOnlyOne:
            return MarkerSpec(parts: [.shape(.stroke, [m, 3, 0, l, 3, 18, m, 9, 0, l, 9, 18])], refX: 18, refY: 9, scale: 1, offset: 0, strokeWidth: 1)
        case .erZeroOrOne:
            return MarkerSpec(
                parts: [.circle(.open, 9, 9, 6), .shape(.stroke, [m, 21, 0, l, 21, 18])], refX: 30, refY: 9, scale: 1, offset: 0, strokeWidth: 1
            )
        case .erOneOrMore:
            return MarkerSpec(
                parts: [.shape(.stroke, [m, 3, 9, l, 3, 27, m, 9, 18, q, 27, 0, 45, 18, q, 27, 36, 9, 18])],
                refX: 27, refY: 18, scale: 1, offset: 0, strokeWidth: 1
            )
        case .erZeroOrMore:
            return MarkerSpec(
                parts: [.circle(.open, 9, 18, 6), .shape(.stroke, [m, 21, 18, q, 39, 0, 57, 18, q, 39, 36, 21, 18])],
                refX: 39, refY: 18, scale: 1, offset: 0, strokeWidth: 1
            )
        case .sequenceArrow:
            return MarkerSpec(parts: [.shape(.fillStroke, [m, -1, 0, l, 10, 5, l, 0, 10, z])], refX: 7.9, refY: 5, scale: 1, offset: 0, strokeWidth: 1)
        case .sequenceAsync:
            return MarkerSpec(
                parts: [.shape(.fillStroke, [m, 18, 7, l, 9, 13, l, 14, 7, l, 9, 1, z])], refX: 15.5, refY: 7, scale: 1, offset: 0, strokeWidth: 1,
                strokeUnits: true
            )
        case .sequenceCross:
            // 'M 1,2 L 6,7 M 6,2 L 1,7', stroked 1pt (4/3 px).
            return MarkerSpec(
                parts: [.shape(.stroke, [m, 1, 2, l, 6, 7, m, 6, 2, l, 1, 7])], refX: 4, refY: 4.5, scale: 1, offset: 0, strokeWidth: 4.0 / 3.0,
                strokeUnits: true
            )
        case .sequenceHalfTop:
            return MarkerSpec(parts: [.shape(.fillStroke, [m, 0, 0, l, 10, 8, l, 0, 8, z])], refX: 7.9, refY: 7.25, scale: 1, offset: 0, strokeWidth: 1)
        case .sequenceHalfBottom:
            return MarkerSpec(parts: [.shape(.fillStroke, [m, 0, 0, l, 10, 0, l, 0, 8, z])], refX: 7.9, refY: 0.75, scale: 1, offset: 0, strokeWidth: 1)
        case .sequenceStickTop:
            return MarkerSpec(parts: [.shape(.stroke, [m, 0, 0, l, 7, 7])], refX: 7.5, refY: 7, scale: 1, offset: 0, strokeWidth: 1.5)
        case .sequenceStickBottom:
            return MarkerSpec(parts: [.shape(.stroke, [m, 0, 7, l, 7, 0])], refX: 7.5, refY: 0, scale: 1, offset: 0, strokeWidth: 1.5)
        case .requirementContains:
            // circle (10, 10) r 9 unfilled, lines (1, 10)-(19, 10) and (10, 1)-(10, 19); refX 0 refY 10.
            return MarkerSpec(
                parts: [.circle(.stroke, 10, 10, 9), .shape(.stroke, [m, 1, 10, l, 19, 10, m, 10, 1, l, 10, 19])],
                refX: 0, refY: 10, scale: 1, offset: 0, strokeWidth: 1
            )
        case .requirementArrow:
            // 'M0,0 L20,10 M20,10 L0,20', refX 20 refY 10, viewBox 0 0 25 20 in a 20 × 20 marker: scale 0.8.
            return MarkerSpec(parts: [.shape(.stroke, [m, 0, 0, l, 20, 10, m, 20, 10, l, 0, 20])], refX: 20, refY: 10, scale: 0.8, offset: 0, strokeWidth: 1)
        }
    }

    /// How far back from the end point Mermaid stops the line for `kind` (its `markerOffsets`).
    package static func lineOffset(_ kind: MarkerKind) -> Double { spec(kind).offset }

    /// `kind` at the end (`x`, `y`) of a line that arrives there going along (`dx`, `dy`) (a unit
    /// vector, pointing into what the marker touches; for a start marker, from the line's second point
    /// towards its first). As Mermaid places it: its reference point on the line's end after the line
    /// is shortened by `lineOffset`, its x axis along the line. `line` paints filled parts and outlines,
    /// `background` the inside of open ones. `lineWidth` is the line's stroke width: markers that
    /// Mermaid sizes in stroke widths scale by it, and their outlines too. `scale` scales the whole
    /// marker, for a family that draws it larger or smaller than Mermaid.
    package static func place(
        _ kind: MarkerKind, _ x: Double, _ y: Double, _ dx: Double, _ dy: Double, line: ColorRef, background: ColorRef,
        lineWidth: Double = 1.0, scale: Double = 1.0
    ) -> PlacedMarker {
        let spec = spec(kind)
        let units = spec.strokeUnits ? lineWidth : 1.0
        let s = spec.scale * scale * units
        let baseX = x - dx * spec.offset * scale
        let baseY = y - dy * spec.offset * scale
        let strokeWidth = spec.strokeWidth * units
        var ops: [DrawOp] = []
        var points: [Point] = []
        for part in spec.parts {
            let paint: MarkerPaint
            switch part {
            case .shape(let p, _): paint = p
            case .circle(let p, _, _, _): paint = p
            }
            let fill: ColorRef?
            switch paint {
            case .fill, .fillStroke: fill = line
            case .open: fill = background
            case .stroke: fill = nil
            }
            let stroke: Stroke? = paint == .fill ? nil : Stroke(line, strokeWidth, [])
            switch part {
            case .circle(_, let pcx, let pcy, let pr):
                let lx = pcx - spec.refX
                let ly = pcy - spec.refY
                let cx = baseX + s * (lx * dx - ly * dy)
                let cy = baseY + s * (lx * dy + ly * dx)
                let r = pr * s
                ops.append(.ellipse(DrawOp.Ellipse(cx, cy, r, r, fill, stroke)))
                points.append(Point(cx - r, cy - r))
                points.append(Point(cx + r, cy + r))
            case .shape(_, let code):
                var commands: [PathCommand] = []
                var atX = baseX
                var atY = baseY
                var i = 0
                while i < code.count {
                    let op = code[i]
                    if (op == m || op == l) && i + 2 < code.count {
                        let lx = code[i + 1] - spec.refX
                        let ly = code[i + 2] - spec.refY
                        let wx = baseX + s * (lx * dx - ly * dy)
                        let wy = baseY + s * (lx * dy + ly * dx)
                        commands.append(op == m ? .moveTo(x: wx, y: wy) : .lineTo(x: wx, y: wy))
                        points.append(Point(wx, wy))
                        atX = wx
                        atY = wy
                        i += 3
                    } else if op == q && i + 4 < code.count {
                        let qlx = code[i + 1] - spec.refX
                        let qly = code[i + 2] - spec.refY
                        let qx = baseX + s * (qlx * dx - qly * dy)
                        let qy = baseY + s * (qlx * dy + qly * dx)
                        let lx = code[i + 3] - spec.refX
                        let ly = code[i + 4] - spec.refY
                        let wx = baseX + s * (lx * dx - ly * dy)
                        let wy = baseY + s * (lx * dy + ly * dx)
                        // The cubic that draws the same quadratic curve.
                        let c1x = atX + (qx - atX) * 2.0 / 3.0
                        let c1y = atY + (qy - atY) * 2.0 / 3.0
                        let c2x = wx + (qx - wx) * 2.0 / 3.0
                        let c2y = wy + (qy - wy) * 2.0 / 3.0
                        commands.append(.cubicTo(x1: c1x, y1: c1y, x2: c2x, y2: c2y, x: wx, y: wy))
                        points.append(Point(qx, qy))
                        points.append(Point(wx, wy))
                        atX = wx
                        atY = wy
                        i += 5
                    } else {
                        commands.append(.close)
                        i += 1
                    }
                }
                ops.append(.path(DrawOp.Path(commands, fill, stroke)))
            }
        }
        return PlacedMarker(ops: ops, points: points, lineEnd: Point(baseX, baseY))
    }

    /// A line through `points` (at least two) with optional markers at its start and end: the line
    /// shortened at each end by its marker's `lineOffset`, drawn with `stroke` (solid, dashed or dotted:
    /// the markers are always solid), then the markers. `background` fills open markers. The ops go
    /// in one element's group; `bounds` gets every point drawn, for the element's bounds.
    package static func line(
        _ points: [Point], _ stroke: Stroke, start: MarkerKind?, end: MarkerKind?, background: ColorRef,
        bounds: inout [Point], scale: Double = 1.0
    ) -> [DrawOp] {
        let n = points.count
        if n < 2 { return [] }
        let first = points[0]
        let second = points[1]
        let last = points[n - 1]
        let beforeLast = points[n - 2]
        var ops: [DrawOp] = []
        var startPoint = first
        var endPoint = last
        var startMarker: PlacedMarker?
        var endMarker: PlacedMarker?
        if let start {
            let u = unit(second.x - first.x, second.y - first.y)
            // The marker points back along the line, into what the start touches.
            let placed = place(start, first.x, first.y, -u.x, -u.y, line: stroke.color, background: background, lineWidth: stroke.width, scale: scale)
            startPoint = placed.lineEnd
            startMarker = placed
        }
        if let end {
            let u = unit(last.x - beforeLast.x, last.y - beforeLast.y)
            let placed = place(end, last.x, last.y, u.x, u.y, line: stroke.color, background: background, lineWidth: stroke.width, scale: scale)
            endPoint = placed.lineEnd
            endMarker = placed
        }
        var commands: [PathCommand] = [.moveTo(x: startPoint.x, y: startPoint.y)]
        for k in stride(from: 1, to: n - 1, by: 1) { commands.append(.lineTo(x: points[k].x, y: points[k].y)) }
        commands.append(.lineTo(x: endPoint.x, y: endPoint.y))
        ops.append(.path(DrawOp.Path(commands, nil, stroke)))
        bounds.append(startPoint)
        for k in stride(from: 1, to: n - 1, by: 1) { bounds.append(points[k]) }
        bounds.append(endPoint)
        for marker in [startMarker, endMarker] {
            guard let marker else { continue }
            ops.append(contentsOf: marker.ops)
            bounds.append(contentsOf: marker.points)
        }
        return ops
    }

    /// A state diagram's start state (rendering-elements/shapes/stateStart.ts): a filled circle,
    /// `radius` 7 by default (14 across).
    package static func stateStart(_ cx: Double, _ cy: Double, fill: ColorRef, radius: Double = 7.0) -> DrawOp {
        .ellipse(DrawOp.Ellipse(cx, cy, radius, radius, fill, nil))
    }

    /// A state diagram's end state (shapes/stateEnd.ts): a ring `radius` 7 by default, outlined 2 wide
    /// in `ring` on `inside`, and a dot 5/14 of the diameter across, filled and outlined 2 wide in `dot`.
    package static func stateEnd(_ cx: Double, _ cy: Double, ring: ColorRef, dot: ColorRef, inside: ColorRef?, radius: Double = 7.0) -> [DrawOp] {
        let inner = radius * 2.0 * 5.0 / 14.0 / 2.0
        return [
            .ellipse(DrawOp.Ellipse(cx, cy, radius, radius, inside, Stroke(ring, 2.0, []))),
            .ellipse(DrawOp.Ellipse(cx, cy, inner, inner, dot, Stroke(dot, 2.0, []))),
        ]
    }

    /// (`dx`, `dy`) made a unit vector; (1, 0) for a zero vector.
    package static func unit(_ dx: Double, _ dy: Double) -> Point {
        let len = (dx * dx + dy * dy).squareRoot()
        if len == 0.0 { return Point(1.0, 0.0) }
        return Point(dx / len, dy / len)
    }
}
