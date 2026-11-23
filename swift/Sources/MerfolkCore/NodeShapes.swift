// Node shapes after the first five: their size from the measured label, outline, decorations, label
// place and edge spans. Internal tier (`package` access, Kotlin's @MerfolkInternal). Port changes line
// by line to NodeShapes.kt.
//
// Sizes and outlines follow Mermaid 12.2.0's `neo` look shape code
// (rendering-util/rendering-elements/shapes/*.ts), with the label box widened to
// `flowchart.minNodeWidth` as its labelHelper does. Mermaid draws curves as polygons or SVG arcs;
// here every curve is a cubic Bézier, from arithmetic and sqrt only (tools/check-float-ops.sh): a
// circular or elliptical arc is cut into pieces of at most a quarter turn by half-angle formulas,
// and a sine wave into tenths of a cycle with precomputed sines. The spans (how much of a side edges
// may spread along) are Pele's (src/svg/shapes.ts at 3a2f075), on the drawn size.
//
// Each shape is built in Mermaid's own coordinates and then moved so that its outline's bounding box
// is centred on (0, 0), the node's centre in the layout.

/// How a part of a node is painted: a theme token for the fill and for the outline, or nil for none.
package struct ShapePaint: Hashable, Sendable {
    package let fill: String?
    package let stroke: String?
    package let shadow: Bool

    package init(_ fill: String?, _ stroke: String?, _ shadow: Bool) {
        self.fill = fill
        self.stroke = stroke
        self.shadow = shadow
    }
}

/// One drawn part of a node, in coordinates relative to the node's centre.
package enum ShapePart: Hashable, Sendable {
    case path(Path)
    case ellipse(Ellipse)
    case rect(Rect)

    package var paint: ShapePaint {
        switch self {
        case .path(let p): return p.paint
        case .ellipse(let e): return e.paint
        case .rect(let r): return r.paint
        }
    }

    package struct Path: Hashable, Sendable {
        package let commands: [PathCommand]
        package let paint: ShapePaint

        package init(_ commands: [PathCommand], _ paint: ShapePaint) {
            self.commands = commands
            self.paint = paint
        }
    }

    package struct Ellipse: Hashable, Sendable {
        package let centerX: Double
        package let centerY: Double
        package let radiusX: Double
        package let radiusY: Double
        package let paint: ShapePaint

        package init(_ centerX: Double, _ centerY: Double, _ radiusX: Double, _ radiusY: Double, _ paint: ShapePaint) {
            self.centerX = centerX
            self.centerY = centerY
            self.radiusX = radiusX
            self.radiusY = radiusY
            self.paint = paint
        }
    }

    package struct Rect: Hashable, Sendable {
        package let x: Double
        package let y: Double
        package let width: Double
        package let height: Double
        package let cornerRadius: Double
        package let paint: ShapePaint

        package init(_ x: Double, _ y: Double, _ width: Double, _ height: Double, _ cornerRadius: Double, _ paint: ShapePaint) {
            self.x = x
            self.y = y
            self.width = width
            self.height = height
            self.cornerRadius = cornerRadius
            self.paint = paint
        }
    }
}

/// A node's drawing, relative to its centre: its parts in draw order, its outline as a closed polygon
/// (curves cut into `Pen.curvePieces` pieces; edges are clipped to it and taps tested against it), where
/// its label's centre goes, whether the label is drawn, and the spans of its sides for edges.
package struct NodeGeometry: Hashable, Sendable {
    package let parts: [ShapePart]
    package let outline: [Point]
    package let labelX: Double
    package let labelY: Double
    package let showLabel: Bool
    /// How much of the top and bottom edges may spread along (the flow runs down or up).
    package let spanDown: Double
    /// How much of the left and right sides edges may spread along (the flow runs across).
    package let spanAcross: Double
    /// Taps are tested against the box instead of the outline: an outline that crosses itself at the
    /// centre (the hourglass) would leave the centre on its boundary.
    package let hitBox: Bool

    package init(
        _ parts: [ShapePart], _ outline: [Point], _ labelX: Double, _ labelY: Double, _ showLabel: Bool, _ spanDown: Double,
        _ spanAcross: Double, _ hitBox: Bool = false
    ) {
        self.hitBox = hitBox
        self.parts = parts
        self.outline = outline
        self.labelX = labelX
        self.labelY = labelY
        self.showLabel = showLabel
        self.spanDown = spanDown
        self.spanAcross = spanAcross
    }
}

/// Builds a path and, alongside, its flattened points.
final class Pen {
    var commands: [PathCommand] = []
    var points: [Point] = []
    private var x = 0.0
    private var y = 0.0
    private var startX = 0.0
    private var startY = 0.0

    func moveTo(_ px: Double, _ py: Double) {
        commands.append(.moveTo(x: px, y: py))
        points.append(Point(px, py))
        x = px
        y = py
        startX = px
        startY = py
    }

    func lineTo(_ px: Double, _ py: Double) {
        commands.append(.lineTo(x: px, y: py))
        points.append(Point(px, py))
        x = px
        y = py
    }

    func cubicTo(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ px: Double, _ py: Double) {
        commands.append(.cubicTo(x1: x1, y1: y1, x2: x2, y2: y2, x: px, y: py))
        for k in 1...Pen.curvePieces {
            let t = Double(k) / Double(Pen.curvePieces)
            let u = 1.0 - t
            let b0 = u * u * u
            let b1 = 3.0 * u * u * t
            let b2 = 3.0 * u * t * t
            let b3 = t * t * t
            points.append(Point(b0 * x + b1 * x1 + b2 * x2 + b3 * px, b0 * y + b1 * y1 + b2 * y2 + b3 * py))
        }
        x = px
        y = py
    }

    func close() {
        commands.append(.close)
        x = startX
        y = startY
    }

    /// SVG's elliptical arc (`A rx,ry 0 large,sweep px,py`, no rotation) from the current point, as
    /// cubic curves of at most a quarter turn each. Radii too small for the chord are scaled up, as SVG does.
    func arcTo(_ rxIn: Double, _ ryIn: Double, _ large: Bool, _ sweep: Bool, _ px: Double, _ py: Double) {
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if rx == 0.0 || ry == 0.0 || (px == x && py == y) {
            lineTo(px, py)
            return
        }
        let hx = (x - px) / 2.0
        let hy = (y - py) / 2.0
        let lambda = (hx * hx) / (rx * rx) + (hy * hy) / (ry * ry)
        if lambda > 1.0 {
            let s = lambda.squareRoot()
            rx *= s
            ry *= s
        }
        let num = rx * rx * ry * ry - rx * rx * hy * hy - ry * ry * hx * hx
        let den = rx * rx * hy * hy + ry * ry * hx * hx
        var q = den > 0.0 ? num / den : 0.0
        if q < 0.0 { q = 0.0 }
        var coef = q.squareRoot()
        if large == sweep { coef = -coef }
        let cx = coef * rx * hy / ry + (x + px) / 2.0
        let cy = -coef * ry * hx / rx + (y + py) / 2.0
        // On the unit circle: from a to b, turning the sweep's way (positive is clockwise on screen).
        let ax = (x - cx) / rx
        let ay = (y - cy) / ry
        let bx = (px - cx) / rx
        let by = (py - cy) / ry
        let dir = sweep ? 1.0 : -1.0
        var cosD = ax * bx + ay * by
        if cosD > 1.0 { cosD = 1.0 }
        if cosD < -1.0 { cosD = -1.0 }
        let turn = dir * (ax * by - ay * bx) // > 0 when b is less than half a turn away
        // The angle in quarters: up to 1, 2 or 4 pieces, each found by halving.
        let pieces: Int
        var cosPiece: Double
        if turn > 0.0 && cosD >= 0.0 {
            pieces = 1
            cosPiece = cosD
        } else if turn > 0.0 || (turn == 0.0 && cosD < 0.0) {
            pieces = 2
            cosPiece = Pen.halfCos(cosD, true)
        } else {
            pieces = 4
            // More than half a turn: half of it is past a quarter (its cosine is negative), a quarter is not.
            let half = turn == 0.0 ? -1.0 : -Pen.halfCos(cosD, true)
            cosPiece = Pen.halfCos(half, true)
        }
        if cosPiece > 1.0 { cosPiece = 1.0 }
        var sinPiece = 1.0 - cosPiece * cosPiece
        if sinPiece < 0.0 { sinPiece = 0.0 }
        sinPiece = dir * sinPiece.squareRoot()
        // Control length on the unit circle: 4/3 of the tangent of a quarter of the piece.
        let c2 = Pen.halfCos(cosPiece, true)
        var s2 = 1.0 - c2 * c2
        if s2 < 0.0 { s2 = 0.0 }
        let k = 4.0 / 3.0 * s2.squareRoot() / (1.0 + c2)
        var ux = ax
        var uy = ay
        for i in 0..<pieces {
            let vx: Double
            let vy: Double
            if i == pieces - 1 {
                vx = bx
                vy = by
            } else {
                vx = ux * cosPiece - uy * sinPiece
                vy = ux * sinPiece + uy * cosPiece
            }
            // Tangents: the unit vector turned a quarter the sweep's way.
            let c1x = ux - dir * uy * k
            let c1y = uy + dir * ux * k
            let c2x = vx + dir * vy * k
            let c2y = vy - dir * vx * k
            let ex = i == pieces - 1 ? px : cx + rx * vx
            let ey = i == pieces - 1 ? py : cy + ry * vy
            cubicTo(cx + rx * c1x, cy + ry * c1y, cx + rx * c2x, cy + ry * c2y, ex, ey)
            ux = vx
            uy = vy
        }
    }

    /// The sine wave `midY + amplitude * sine of 2π (tenths / 10) (x - x0) / (x1 - x0)`, as Mermaid's
    /// generateFullSineWavePoints, from the current point at its `x0` end to `x1` (from `x1` to `x0`
    /// when `reverse`), for a whole number of tenths of a cycle; each tenth is one cubic curve.
    func wave(_ x0: Double, _ x1: Double, _ midY: Double, _ amplitude: Double, _ tenths: Int, _ reverse: Bool) {
        let step = (x1 - x0) / Double(tenths)
        for n in 0..<tenths {
            let i = reverse ? tenths - 1 - n : n
            let a = i % 10
            let b = (i + 1) % 10
            let xa = x0 + step * Double(i)
            let xb = x0 + step * Double(i + 1)
            let ya = midY + amplitude * Pen.sinTenths[a]
            let yb = midY + amplitude * Pen.sinTenths[b]
            // The rise over a third of a tenth: amplitude * cos * (2π / 10) / 3.
            let da = amplitude * Pen.cosTenths[a] * Pen.waveTangent
            let db = amplitude * Pen.cosTenths[b] * Pen.waveTangent
            if reverse {
                cubicTo(xb - step / 3.0, yb - db, xa + step / 3.0, ya + da, xa, ya)
            } else {
                cubicTo(xa + step / 3.0, ya + da, xb - step / 3.0, yb - db, xb, yb)
            }
        }
    }

    /// How many straight pieces each curve becomes in the outline.
    static let curvePieces = 8

    // sin and cos of k * 36°, k = 0 to 9.
    static let sinTenths: [Double] = [
        0.0, 0.5877852522924731, 0.9510565162951535, 0.9510565162951536, 0.5877852522924732,
        0.0, -0.587785252292473, -0.9510565162951535, -0.9510565162951536, -0.5877852522924734,
    ]
    static let cosTenths: [Double] = [
        1.0, 0.8090169943749475, 0.30901699437494745, -0.30901699437494734, -0.8090169943749473,
        -1.0, -0.8090169943749475, -0.30901699437494756, 0.30901699437494723, 0.8090169943749473,
    ]

    /// (2π / 10) / 3.
    static let waveTangent = 0.20943951023931953

    /// 4/3 (√2 − 1): a quarter circle's control length.
    static let kappa = 0.5522847498307936

    /// The cosine of 45°.
    static let cos45 = 0.7071067811865476

    /// The cosine of half an angle in 0..180° from the angle's cosine.
    static func halfCos(_ c: Double, _ positive: Bool) -> Double {
        var s = (1.0 + c) / 2.0
        if s < 0.0 { s = 0.0 }
        let r = s.squareRoot()
        return positive ? r : -r
    }
}

/// Collects a shape's parts and its outline in Mermaid's coordinates, then centres them.
final class ShapeBuilder {
    private var parts: [ShapePart] = []
    private var outlinePoints: [Point] = []

    func path(_ pen: Pen, _ paint: ShapePaint) {
        parts.append(.path(ShapePart.Path(pen.commands, paint)))
    }

    func ellipse(_ cx: Double, _ cy: Double, _ rx: Double, _ ry: Double, _ paint: ShapePaint) {
        parts.append(.ellipse(ShapePart.Ellipse(cx, cy, rx, ry, paint)))
    }

    func rect(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ r: Double, _ paint: ShapePaint) {
        parts.append(.rect(ShapePart.Rect(x, y, w, h, r, paint)))
    }

    func outline(_ points: [Point]) {
        outlinePoints = points
    }

    func outlineRect(_ x: Double, _ y: Double, _ w: Double, _ h: Double) {
        outlinePoints = [Point(x, y), Point(x + w, y), Point(x + w, y + h), Point(x, y + h)]
    }

    func outlineEllipse(_ cx: Double, _ cy: Double, _ rx: Double, _ ry: Double) {
        let pen = Pen()
        NodeShapes.ellipsePath(pen, cx, cy, rx, ry)
        outlinePoints = pen.points
    }

    /// The geometry, moved so that the outline's bounding box is centred on (0, 0). `labelX` and
    /// `labelY` are the label's centre in the same coordinates as the parts.
    func finish(_ labelX: Double, _ labelY: Double, _ showLabel: Bool, _ spanDown: Double, _ spanAcross: Double, _ hitBox: Bool = false) -> ShapeResult {
        var minX = 0.0
        var minY = 0.0
        var maxX = 0.0
        var maxY = 0.0
        for k in 0..<outlinePoints.count {
            let p = outlinePoints[k]
            if k == 0 || p.x < minX { minX = p.x }
            if k == 0 || p.y < minY { minY = p.y }
            if k == 0 || p.x > maxX { maxX = p.x }
            if k == 0 || p.y > maxY { maxY = p.y }
        }
        let dx = -(minX + maxX) / 2.0
        let dy = -(minY + maxY) / 2.0
        var moved: [ShapePart] = []
        moved.reserveCapacity(parts.count)
        for part in parts { moved.append(NodeShapes.shift(part, dx, dy)) }
        var points: [Point] = []
        points.reserveCapacity(outlinePoints.count)
        for p in outlinePoints { points.append(Point(p.x + dx, p.y + dy)) }
        let w = maxX - minX
        let h = maxY - minY
        return ShapeResult(
            width: w, height: h,
            geometry: NodeGeometry(moved, points, labelX + dx, labelY + dy, showLabel, nonNegative(spanDown), nonNegative(spanAcross), hitBox))
    }

    private func nonNegative(_ v: Double) -> Double { v > 0.0 ? v : 0.0 }
}

struct ShapeResult {
    let width: Double
    let height: Double
    let geometry: NodeGeometry
}

package enum NodeShapes {
    // Pele's spans: of a straight side, this much at each end is kept clear for the corner.
    private static let corner = 12.0

    private static let bodyPaint = ShapePaint(Tokens.mainBkg, Tokens.nodeBorder, true)
    private static let linePaint = ShapePaint(nil, Tokens.nodeBorder, false)
    private static let filledPaint = ShapePaint(Tokens.mainBkg, Tokens.nodeBorder, false)
    private static let solidLinePaint = ShapePaint(Tokens.lineColor, Tokens.lineColor, true)
    private static let solidBorderPaint = ShapePaint(Tokens.nodeBorder, Tokens.nodeBorder, false)
    private static let backgroundPaint = ShapePaint(Tokens.mainBkg, nil, true)

    /// The drawn size and outline of `node` from its measured label, or nil for the five shapes
    /// `Planner.nodeInput` sizes. `sideways` is true when the diagram flows across (Mermaid turns a
    /// fork bar upright then).
    package static func input(
        _ node: FlowNode, _ labelWidth: Double, _ labelHeight: Double, _ theme: Theme, _ sideways: Bool, minLabelWidth: Double? = nil
    ) -> LayoutNodeInput? {
        let asset = node.asset
        if let asset, asset.image != nil || asset.icon != nil {
            return assetShape(node, asset, labelWidth, labelHeight, theme)
        }
        let m = theme.metrics
        // Mermaid's labelHelper widens a label to flowchart.minNodeWidth (less when the planner narrows
        // nodes to fit), but not an empty one.
        let minWidth = minLabelWidth ?? m.nodeLabelMinWidth
        let bw = node.label.isEmpty || labelWidth >= minWidth ? labelWidth : minWidth
        let bh = labelHeight
        let p = m.nodePadding
        let b = ShapeBuilder()
        let r: ShapeResult
        switch node.shape {
        case .rectangle, .round, .stadium, .diamond, .circle: return nil
        case .subroutine:
            // subroutine.ts: the label + 28 + an 8 frame each side, + 12 high.
            let w = bw + 28.0
            let h = bh + 12.0
            b.rect(-w / 2.0 - 8.0, -h / 2.0, w + 16.0, h, 0.0, bodyPaint)
            let pen = Pen()
            pen.moveTo(-w / 2.0, -h / 2.0)
            pen.lineTo(-w / 2.0, h / 2.0)
            pen.moveTo(w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0, h / 2.0)
            b.path(pen, linePaint)
            b.outlineRect(-w / 2.0 - 8.0, -h / 2.0, w + 16.0, h)
            r = b.finish(0.0, 0.0, true, flat(w + 16.0), flat(h))
            return box(r, 0.0)
        case .cylinder, .linedCylinder:
            // cylinder.ts / linedCylinder.ts: rx half the width, ry = rx / (2.5 + w / 50).
            let lined = node.shape == .linedCylinder
            let w = lined ? bw + 32.0 : bw + 24.0
            let rx = w / 2.0
            let ry = rx / (2.5 + w / 50.0)
            let h = lined ? bh + ry + 48.0 : bh + 24.0 + ry
            let top = -h / 2.0
            let bottom = h / 2.0
            let body = Pen()
            body.moveTo(-rx, top)
            body.arcTo(rx, ry, false, true, rx, top)
            body.lineTo(rx, bottom)
            body.arcTo(rx, ry, false, true, -rx, bottom)
            body.close()
            b.path(body, bodyPaint)
            let rim = Pen()
            rim.moveTo(-rx, top)
            rim.arcTo(rx, ry, false, false, rx, top)
            if lined {
                let offset = h * 0.1
                rim.moveTo(-rx, top + offset)
                rim.arcTo(rx, ry, false, false, rx, top + offset)
            }
            b.path(rim, linePaint)
            b.outline(body.points)
            // The label sits ry lower (lined) or flowchart.padding / 1.5 lower.
            let labelY = lined ? ry : p / 1.5
            r = b.finish(0.0, labelY, true, w * 0.6, h + 2.0 * ry - 2.0 * corner - (lined ? 20.0 : 12.0))
        case .doubleCircle:
            // doubleCircle.ts: the label's half diagonal + 16, and a ring 12 further out.
            let inner = (labelWidth * labelWidth + labelHeight * labelHeight).squareRoot() / 2.0 + m.circlePadding
            let outer = inner + 12.0
            b.ellipse(0.0, 0.0, outer, outer, bodyPaint)
            b.ellipse(0.0, 0.0, inner, inner, linePaint)
            b.outlineEllipse(0.0, 0.0, outer, outer)
            r = b.finish(0.0, 0.0, true, outer * 2.0 * 0.6, outer * 2.0 * 0.6)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .odd:
            // rectLeftInvArrow.ts: 21 and 12 each side, a notch h / 4 deep on the left. merfolk
            // keeps the notch at most half the width, so a very tall node still holds its centre.
            let w = bw + 42.0
            let h = bh + 24.0
            let x = -w / 2.0
            let y = -h / 2.0
            var depth = h / 4.0
            if depth > w / 2.0 { depth = w / 2.0 }
            let notch = -depth
            let shift = -notch / 2.0
            let pen = Pen()
            pen.moveTo(x + notch + shift, y)
            pen.lineTo(x + shift, 0.0)
            pen.lineTo(x + notch + shift, -y)
            pen.lineTo(-x + shift, -y)
            pen.lineTo(-x + shift, y)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(shift, 0.0, true, w + depth - 2.0 * corner, 0.0)
        case .hexagon:
            // hexagon.ts under neo: 70 more height, the points h / 3.5 out, 32 more width.
            let h = bh + 70.0
            let mm = h / 3.5
            let w = bw + 2.0 * mm + 32.0
            let pen = Pen()
            pen.moveTo(-w / 2.0 + mm, -h / 2.0)
            pen.lineTo(w / 2.0 - mm, -h / 2.0)
            pen.lineTo(w / 2.0, 0.0)
            pen.lineTo(w / 2.0 - mm, h / 2.0)
            pen.lineTo(-w / 2.0 + mm, h / 2.0)
            pen.lineTo(-w / 2.0, 0.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, w - h / 2.0 - corner, h * 0.5)
        case .leanRight, .leanLeft, .trapezoid, .invTrapezoid:
            // leanRight.ts and friends: flowchart.padding (twice for the top-wide trapezoid) high,
            // twice that wide, and a slant of h / 2 across.
            let inv = node.shape == .invTrapezoid
            let h = inv ? bh + 2.0 * p : bh + p
            let w = inv ? bw + 4.0 * p : bw + 2.0 * p
            let s = h / 2.0
            let topLeft: Double
            let topRight: Double
            let bottomLeft: Double
            let bottomRight: Double
            switch node.shape {
            case .leanRight:
                topLeft = -w / 2.0
                topRight = w / 2.0 + s
                bottomLeft = -w / 2.0 - s
                bottomRight = w / 2.0
            case .leanLeft:
                topLeft = -w / 2.0 - s
                topRight = w / 2.0
                bottomLeft = -w / 2.0
                bottomRight = w / 2.0 + s
            case .trapezoid:
                topLeft = -w / 2.0
                topRight = w / 2.0
                bottomLeft = -w / 2.0 - s
                bottomRight = w / 2.0 + s
            default:
                topLeft = -w / 2.0 - s
                topRight = w / 2.0 + s
                bottomLeft = -w / 2.0
                bottomRight = w / 2.0
            }
            let pen = Pen()
            pen.moveTo(topLeft, -h / 2.0)
            pen.lineTo(topRight, -h / 2.0)
            pen.lineTo(bottomRight, h / 2.0)
            pen.lineTo(bottomLeft, h / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            // Pele's flatAcross(h / 4) on the drawn width w + h.
            r = b.finish(0.0, 0.0, true, w + h - 2.0 * (h / 4.0) - 2.0 * corner, 0.0)
        case .ellipse:
            // Mermaid cannot draw it; Pele's ellipse: the label 1.3 wide + 36 and 1.2 high + 24.
            let w = bw * 1.3 + 36.0
            let h = bh * 1.2 + 24.0
            b.ellipse(0.0, 0.0, w / 2.0, h / 2.0, bodyPaint)
            b.outlineEllipse(0.0, 0.0, w / 2.0, h / 2.0)
            r = b.finish(0.0, 0.0, true, w * 0.6, h * 0.6)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .datastore:
            // datastore.ts: a rectangle twice flowchart.padding wider and once higher, with only
            // its top and bottom drawn.
            let w = bw + 4.0 * p
            let h = bh + 2.0 * p
            b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, backgroundPaint)
            let pen = Pen()
            pen.moveTo(-w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0, -h / 2.0)
            pen.moveTo(-w / 2.0, h / 2.0)
            pen.lineTo(w / 2.0, h / 2.0)
            b.path(pen, linePaint)
            b.outlineRect(-w / 2.0, -h / 2.0, w, h)
            r = b.finish(0.0, 0.0, true, flat(w), flat(h))
            return box(r, 0.0)
        case .folder:
            // folder.ts: at least 90 wide, a tab 38% of the width on top.
            var w = bw + 2.0 * p
            if w < 90.0 { w = 90.0 }
            let content = bh + 2.0 * p
            var tab = content * 0.16
            if tab > 14.0 { tab = 14.0 }
            if tab < 8.0 { tab = 8.0 }
            let total = content + tab
            var tabW = w * 0.38
            if tabW < 28.0 { tabW = 28.0 }
            let top = -total / 2.0
            let pen = Pen()
            pen.moveTo(-w / 2.0, top)
            pen.lineTo(-w / 2.0 + tabW, top)
            pen.lineTo(-w / 2.0 + tabW, top + tab)
            pen.lineTo(w / 2.0, top + tab)
            pen.lineTo(w / 2.0, total / 2.0)
            pen.lineTo(-w / 2.0, total / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, top + tab + (total - tab) / 2.0, true, 0.0, 0.0)
        case .bucket:
            // bucket.ts: at least 80 wide, a rim ellipse on top, the bottom 72% as wide.
            var w = bw + 2.0 * p
            if w < 80.0 { w = 80.0 }
            var rim = w * 0.08
            if rim > 12.0 { rim = 12.0 }
            if rim < 5.0 { rim = 5.0 }
            let total = bh + 2.0 * p + rim
            let topY = -total / 2.0 + rim
            let bottomY = total / 2.0
            let bottomW = w * 0.72
            let pen = Pen()
            pen.moveTo(-w / 2.0, topY)
            pen.lineTo(-bottomW / 2.0, bottomY)
            pen.arcTo(bottomW / 2.0, rim, false, false, bottomW / 2.0, bottomY)
            pen.lineTo(w / 2.0, topY)
            pen.arcTo(w / 2.0, rim, false, false, -w / 2.0, topY)
            pen.close()
            b.path(pen, bodyPaint)
            b.ellipse(0.0, topY, w / 2.0, rim, filledPaint)
            b.outline(pen.points)
            r = b.finish(0.0, topY + (bottomY - topY) / 2.0, true, 0.0, 0.0)
        case .console, .browser:
            // console.ts / browser.ts: at least 90 wide, a band of 20 (18) on top, corners 12.
            let console = node.shape == .console
            let band = console ? 20.0 : 18.0
            var w = bw + 2.0 * p
            if w < 90.0 { w = 90.0 }
            let h = bh + 2.0 * p + band
            let top = -h / 2.0
            b.rect(-w / 2.0, top, w, h, 12.0, bodyPaint)
            let pen = Pen()
            if console {
                // The `>_` prompt, drawn as lines.
                let gx = -w / 2.0 + 12.0
                let gy = top + 6.0
                pen.moveTo(gx, gy)
                pen.lineTo(gx + 5.0, gy + 4.0)
                pen.lineTo(gx, gy + 8.0)
                pen.moveTo(gx + 8.0, gy + 9.0)
                pen.lineTo(gx + 15.0, gy + 9.0)
                b.path(pen, linePaint)
            } else {
                pen.moveTo(-w / 2.0, top + band)
                pen.lineTo(w / 2.0, top + band)
                b.path(pen, linePaint)
                for i in 0..<3 { b.ellipse(-w / 2.0 + 12.0 + Double(i) * 9.0, top + band / 2.0, 2.5, 2.5, linePaint) }
                var bar = w - 56.0
                if bar < 10.0 { bar = 10.0 }
                b.rect(-w / 2.0 + 44.0, top + 4.0, bar, band - 8.0, 3.0, linePaint)
            }
            b.outlineRect(-w / 2.0, top, w, h)
            r = b.finish(0.0, top + band + (h - band) / 2.0, true, flat(w), flat(h))
            return box(r, 12.0)
        case .person:
            // person.ts: at least 100 wide, a head above a rounded body, overlapping by 27% of its radius.
            var w = bw + 2.0 * p
            if w < 100.0 { w = 100.0 }
            var head = w * 0.23
            if head < 16.0 { head = 16.0 }
            if head > 56.0 { head = 56.0 }
            let overlap = head * 0.27
            let bodyH = bh + 2.0 * p
            var bodyR = w * 0.177
            if bodyR > bodyH * 0.45 { bodyR = bodyH * 0.45 }
            let total = bodyH + 2.0 * head - overlap
            let top = -total / 2.0
            let bodyTop = top + 2.0 * head - overlap
            let headY = top + head
            b.rect(-w / 2.0, bodyTop, w, bodyH, bodyR, bodyPaint)
            b.ellipse(0.0, headY, head, head, bodyPaint)
            // The outline: over the head, then round the body.
            let dy = bodyTop - headY
            var xs = head * head - dy * dy
            if xs < 0.0 { xs = 0.0 }
            let xi = (xs).squareRoot()
            let pen = Pen()
            pen.moveTo(-xi, bodyTop)
            pen.arcTo(head, head, true, true, xi, bodyTop)
            pen.lineTo(w / 2.0 - bodyR, bodyTop)
            pen.arcTo(bodyR, bodyR, false, true, w / 2.0, bodyTop + bodyR)
            pen.lineTo(w / 2.0, total / 2.0 - bodyR)
            pen.arcTo(bodyR, bodyR, false, true, w / 2.0 - bodyR, total / 2.0)
            pen.lineTo(-w / 2.0 + bodyR, total / 2.0)
            pen.arcTo(bodyR, bodyR, false, true, -w / 2.0, total / 2.0 - bodyR)
            pen.lineTo(-w / 2.0, bodyTop + bodyR)
            pen.arcTo(bodyR, bodyR, false, true, -w / 2.0 + bodyR, bodyTop)
            pen.close()
            b.outline(pen.points)
            r = b.finish(0.0, bodyTop + bodyH / 2.0, true, 0.0, 0.0)
        case .bang:
            // bang.ts: the label + 5 and 4 times flowchart.padding, scalloped arcs of 0.15 w.
            let w = bw + 5.0 * p
            let h = bh + 4.0 * p
            let rr = 0.15 * w
            let ox = -w / 2.0
            let oy = -h / 2.0
            let pen = Pen()
            pen.moveTo(ox, oy)
            let steps: [Double] = [
                0.25, -0.1, 1.0, 0.25, 0.0, 1.0, 0.25, 0.0, 1.0, 0.25, 0.1, 1.0, 0.15, 0.33, 1.0, 0.0, 0.34, 0.8,
                -0.15, 0.33, 1.0, -0.25, 0.15, 1.0, -0.25, 0.0, 1.0, -0.25, 0.0, 1.0, -0.25, -0.15, 1.0,
                -0.1, -0.33, 1.0, 0.0, -0.34, 0.8, 0.1, -0.33, 1.0,
            ]
            relativeArcs(pen, steps, ox, oy, w, h, rr, rr, false)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .cloud:
            // cloud.ts: the label + flowchart.padding, ten arcs bulging out.
            let w = bw + p
            let h = bh + p
            let ox = -w / 2.0
            let oy = -h / 2.0
            let pen = Pen()
            pen.moveTo(ox, oy)
            cloudArcs(pen, ox, oy, w, h)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .text:
            // text.ts: the label + flowchart.padding, nothing drawn.
            let w = bw + p
            let h = bh + p
            b.outlineRect(-w / 2.0, -h / 2.0, w, h)
            r = b.finish(0.0, 0.0, true, flat(w), flat(h))
            return box(r, 0.0)
        case .card:
            // card.ts under neo: 28 and 24 each side, the top left corner cut by 12.
            let w = bw + 56.0
            let h = bh + 48.0
            let pen = Pen()
            pen.moveTo(-w / 2.0 + 12.0, -h / 2.0)
            pen.lineTo(w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0, h / 2.0)
            pen.lineTo(-w / 2.0, h / 2.0)
            pen.lineTo(-w / 2.0, -h / 2.0 + 12.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, flat(w), flat(h))
        case .linedRectangle:
            // shadedProcess.ts under neo: 16 and 12 each side and an 8 frame on the left.
            let w = bw + 40.0
            let h = bh + 24.0
            b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, bodyPaint)
            let pen = Pen()
            pen.moveTo(-w / 2.0 + 8.0, -h / 2.0)
            pen.lineTo(-w / 2.0 + 8.0, h / 2.0)
            b.path(pen, linePaint)
            b.outlineRect(-w / 2.0, -h / 2.0, w, h)
            r = b.finish(4.0, 0.0, true, flat(w), flat(h))
            return box(r, 0.0)
        case .smallCircle, .filledCircle:
            // stateStart.ts / filledCircle.ts: 14 across, filled with the line or border colour.
            let paint = node.shape == .smallCircle ? solidLinePaint : solidBorderPaint
            b.ellipse(0.0, 0.0, 7.0, 7.0, paint)
            b.outlineEllipse(0.0, 0.0, 7.0, 7.0)
            r = b.finish(0.0, 0.0, false, 14.0 * 0.6, 14.0 * 0.6)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .framedCircle:
            // stateEnd.ts: 14 across, a ring in the line colour round a dot of radius 5.
            b.ellipse(0.0, 0.0, 7.0, 7.0, ShapePaint(Tokens.mainBkg, Tokens.lineColor, true))
            b.ellipse(0.0, 0.0, 5.0, 5.0, solidBorderPaint)
            b.outlineEllipse(0.0, 0.0, 7.0, 7.0)
            r = b.finish(0.0, 0.0, false, 14.0 * 0.6, 14.0 * 0.6)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .fork:
            // forkJoin.ts: a 70 by 10 bar, upright when the diagram flows across.
            let w = sideways ? 10.0 : 70.0
            let h = sideways ? 70.0 : 10.0
            b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, solidLinePaint)
            b.outlineRect(-w / 2.0, -h / 2.0, w, h)
            r = b.finish(0.0, 0.0, false, w - 8.0, h - 8.0)
            return box(r, 0.0)
        case .hourglass:
            // hourglass.ts: 30 by 30, two triangles meeting in the middle.
            let pen = Pen()
            pen.moveTo(-15.0, -15.0)
            pen.lineTo(15.0, -15.0)
            pen.lineTo(-15.0, 15.0)
            pen.lineTo(15.0, 15.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            // The triangles meet at the centre, which a tap must still hit: hit the box.
            r = b.finish(0.0, 0.0, false, 0.0, 0.0, true)
        case .braceLeft, .braceRight, .braces:
            // curlyBraceLeft.ts, curlyBraceRight.ts, curlyBraces.ts under neo: 18 and 12 (each
            // side for the right and both), a brace of radius max(5, h / 10) reaching r above
            // and below; the left one's box reaches 10% of the width further left.
            let left = node.shape != .braceRight
            let right = node.shape != .braceLeft
            let single = !(left && right)
            let w = left && single ? bw + 18.0 : bw + 36.0
            let h = left && single ? bh + 12.0 : bh + 24.0
            var rr = h * 0.1
            if rr < 5.0 { rr = 5.0 }
            let out = single ? 0.0 : rr / 4.0
            let pen = Pen()
            if left { brace(pen, -w / 2.0 - out, h + 2.0 * rr, rr, -1.0) }
            if right { brace(pen, w / 2.0 + out, h + 2.0 * rr, rr, 1.0) }
            b.path(pen, linePaint)
            let minX = left && single ? -w / 2.0 - w * 0.1 + rr : -w / 2.0 - rr - out
            let maxX = w / 2.0 + rr + out
            b.outlineRect(minX, -h / 2.0 - rr, maxX - minX, h + 2.0 * rr)
            let labelX = left && single ? -w / 2.0 + rr + bw / 2.0 : -w / 2.0 + p / 2.0 + bw / 2.0
            r = b.finish(labelX, -h / 2.0 + p / 2.0 + bh / 2.0, true, 0.0, 0.0)
            return box(r, 0.0)
        case .bolt:
            // lightningBolt.ts: 35 wide, 70 high.
            let w = 35.0
            let hh = 35.0
            let gap = 7.0
            let ox = -w / 2.0
            let oy = -hh
            let pen = Pen()
            pen.moveTo(ox + w, oy)
            pen.lineTo(ox, oy + hh + gap / 2.0)
            pen.lineTo(ox + w - 2.0 * gap, oy + hh + gap / 2.0)
            pen.lineTo(ox, oy + 2.0 * hh)
            pen.lineTo(ox + w, oy + hh - gap / 2.0)
            pen.lineTo(ox + 2.0 * gap, oy + hh - gap / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, false, 0.0, 0.0)
        default: return inputMore(node, labelWidth, labelHeight, theme, bw, bh, b)
        }
        return LayoutNodeInput(r.width, r.height, .polygon, 0.0, r.geometry)
    }

    /// `input` for the shapes from the documents on, with `input`'s widened label size `bw` by `bh` and
    /// its builder `b`. Split off as in Kotlin, where HotSpot never compiles a method of more than 8,000
    /// bytes of bytecode (performance note, docs/research/2026-11-22-performance.md).
    private static func inputMore(
        _ node: FlowNode, _ labelWidth: Double, _ labelHeight: Double, _ theme: Theme, _ bw: Double, _ bh: Double, _ b: ShapeBuilder
    ) -> LayoutNodeInput? {
        let m = theme.metrics
        let p = m.nodePadding
        let r: ShapeResult
        switch node.shape {
        case .document, .linedDocument:
            // waveEdgedRectangle.ts / linedWaveEdgedRect.ts under neo: 16 and 12 each side, a
            // bottom wave of a quarter of the height over 0.8 of a cycle; the lined one is 10%
            // wider with a line down its left.
            let lined = node.shape == .linedDocument
            let w = bw + 32.0
            let h = bh + 24.0
            let a = h / 4.0
            let fh = h + a
            let half = lined ? w / 2.0 + w / 2.0 * 0.1 : w / 2.0
            let shift = -a / 2.0
            let pen = Pen()
            pen.moveTo(-half, fh / 2.0 + shift)
            pen.wave(-half, half, fh / 2.0 + shift, a, 8, false)
            pen.lineTo(half, -fh / 2.0 + shift)
            pen.lineTo(-half, -fh / 2.0 + shift)
            pen.close()
            b.path(pen, bodyPaint)
            if lined {
                let line = Pen()
                line.moveTo(-w / 2.0, -fh / 2.0 + shift)
                line.lineTo(-w / 2.0, fh / 2.0 * 1.1 + shift)
                b.path(line, linePaint)
            }
            b.outline(pen.points)
            let labelX = lined ? -1.0 + w / 40.0 : -1.0
            r = b.finish(labelX, 3.0 - a, true, 0.0, 0.0)
        case .taggedDocument:
            // taggedWaveEdgedRectangle.ts: flowchart.padding each side, a wave of h / 8, 10% wider,
            // and a folded corner at the bottom right.
            let w = bw + 2.0 * p
            let h = bh + 2.0 * p
            let a = h / 8.0
            let fh = h + a
            let half = w / 2.0 + w / 2.0 * 0.1
            let shift = -a / 2.0
            let pen = Pen()
            pen.moveTo(-half, fh / 2.0 + shift)
            pen.wave(-half, half, fh / 2.0 + shift, a, 8, false)
            pen.lineTo(half, -fh / 2.0 + shift)
            pen.lineTo(-half, -fh / 2.0 + shift)
            pen.close()
            b.path(pen, bodyPaint)
            // The tag, as Mermaid places it: from y + h, y the top less 0.4 of the tag height.
            let tagW = 0.2 * w
            let tagH = 0.2 * h
            let yy = -fh / 2.0 - tagH * 0.4 + h
            let tag = Pen()
            tag.moveTo(half - tagW, yy * 1.3 + shift)
            tag.lineTo(half, yy - tagH + shift)
            tag.lineTo(half, yy * 1.25 + shift)
            tag.close()
            b.path(tag, filledPaint)
            b.outline(pen.points)
            r = b.finish(0.0, -a / 2.0, true, 0.0, 0.0)
        case .delay:
            // halfRoundedRectangle.ts under neo: 16 and 12 each side, a half circle on the right.
            var lh = bh
            if lh < 10.0 { lh = 10.0 }
            let h = lh + 24.0
            let rr = h / 2.0
            var c = rr * rr - (bh / 2.0) * (bh / 2.0)
            if c < 0.0 { c = 0.0 }
            let clearance = rr - (c).squareRoot()
            var lw = bw
            if lw < 15.0 { lw = 15.0 }
            let w = lw + clearance * 2.0 + 32.0
            let pen = Pen()
            pen.moveTo(-w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0 - rr, -h / 2.0)
            pen.arcTo(rr, rr, false, true, w / 2.0 - rr, h / 2.0)
            pen.lineTo(-w / 2.0, h / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .horizontalCylinder:
            // tiltedCylinder.ts under neo: 12 more height and width, caps ry = h / 2, rx = ry / (2.5 + h / 50).
            let h = bh + 12.0
            let ry = h / 2.0
            let rx = ry / (2.5 + h / 50.0)
            let w = bw + rx + 12.0
            let pen = Pen()
            pen.moveTo(-w / 2.0, h / 2.0)
            pen.arcTo(rx, ry, false, true, -w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0, -h / 2.0)
            pen.arcTo(rx, ry, false, true, w / 2.0, h / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            let rim = Pen()
            rim.moveTo(w / 2.0, -h / 2.0)
            rim.arcTo(rx, ry, false, false, w / 2.0, h / 2.0)
            b.path(rim, linePaint)
            b.outline(pen.points)
            r = b.finish(-rx, 0.0, true, 0.0, 0.0)
        case .curvedTrapezoid:
            // curvedTrapezoid.ts under neo: 16 and 12 each side, a point on the left, round on the right.
            var h = bh + 24.0
            if h < 5.0 { h = 5.0 }
            let rr = h / 2.0
            var c = rr * rr - (bh / 2.0) * (bh / 2.0)
            if c < 0.0 { c = 0.0 }
            let cap = rr - (c).squareRoot()
            var side = h / 4.0
            if cap > side { side = cap }
            var w = bw + 32.0 + side * 2.0
            let wide = (bw + 32.0) * 1.25
            if wide > w { w = wide }
            let ox = -w / 2.0
            let oy = -h / 2.0
            let rw = w - rr
            let tw = h / 4.0
            let pen = Pen()
            pen.moveTo(ox + rw, oy)
            pen.lineTo(ox + tw, oy)
            pen.lineTo(ox, oy + h / 2.0)
            pen.lineTo(ox + tw, oy + h)
            pen.lineTo(ox + rw, oy + h)
            pen.arcTo(rr, rr, false, false, ox + rw, oy)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .dividedRectangle:
            // dividedRect.ts under neo: 16 more width and height, a band of h / 5 across the top.
            let w = bw + 16.0
            let h = bh + 16.0
            let band = h * 0.2
            let x = -w / 2.0
            let y = -h / 2.0 - band / 2.0
            b.rect(x, y, w, h + band, 0.0, bodyPaint)
            let pen = Pen()
            pen.moveTo(x, y + band)
            pen.lineTo(-x, y + band)
            b.path(pen, linePaint)
            b.outlineRect(x, y, w, h + band)
            r = b.finish(x + p / 2.0 + bw / 2.0, y + band + p / 2.0 + bh / 2.0, true, flat(w), flat(h + band))
            return box(r, 0.0)
        case .triangle, .flippedTriangle:
            // triangle.ts / flippedTriangle.ts: as wide as high, h = the label + 2 × flowchart.padding + its height.
            let up = node.shape == .triangle
            let w = bw + 2.0 * p
            let h = w + bh
            let pen = Pen()
            if up {
                pen.moveTo(-h / 2.0, h / 2.0)
                pen.lineTo(h / 2.0, h / 2.0)
                pen.lineTo(0.0, -h / 2.0)
            } else {
                pen.moveTo(-h / 2.0, -h / 2.0)
                pen.lineTo(h / 2.0, -h / 2.0)
                pen.lineTo(0.0, h / 2.0)
            }
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            let labelY = up ? h / 2.0 - bh / 2.0 - p / 2.0 : -h / 2.0 + p / 2.0 + bh / 2.0
            r = b.finish(0.0, labelY, true, 0.0, 0.0)
        case .windowPane:
            // windowPane.ts under neo: 16 and 12 each side and a 10 band on the top and left.
            let w = bw + 32.0
            let h = bh + 24.0
            let x = -w / 2.0 - 5.0
            let y = -h / 2.0 - 5.0
            b.rect(x, y, w + 10.0, h + 10.0, 0.0, bodyPaint)
            let pen = Pen()
            pen.moveTo(x, y + 10.0)
            pen.lineTo(x + w + 10.0, y + 10.0)
            pen.moveTo(x + 10.0, y)
            pen.lineTo(x + 10.0, y + h + 10.0)
            b.path(pen, linePaint)
            b.outlineRect(x, y, w + 10.0, h + 10.0)
            r = b.finish(5.0, 5.0, true, flat(w + 10.0), flat(h + 10.0))
            return box(r, 0.0)
        case .notchedPentagon:
            // trapezoidalPentagon.ts under neo: 16 and 12 each side, the top corners cut.
            let w = bw + 32.0
            let h = bh + 24.0
            let pen = Pen()
            pen.moveTo(-w / 2.0 * 0.8, -h / 2.0)
            pen.lineTo(w / 2.0 * 0.8, -h / 2.0)
            pen.lineTo(w / 2.0, -h / 2.0 * 0.6)
            pen.lineTo(w / 2.0, h / 2.0)
            pen.lineTo(-w / 2.0, h / 2.0)
            pen.lineTo(-w / 2.0, -h / 2.0 * 0.6)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, flat(w), flat(h))
        case .slopedRectangle:
            // slopedRect.ts under neo: 16 and 12 each side, the top sloping up by half the height.
            let w = bw + 32.0
            let h = bh + 24.0
            let x = -w / 2.0
            let y = -h / 2.0 + h / 4.0
            let pen = Pen()
            pen.moveTo(x, y)
            pen.lineTo(x, y + h)
            pen.lineTo(x + w, y + h)
            pen.lineTo(x + w, y - h / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(-w / 2.0 + p + bw / 2.0, -h / 4.0 + p + bh / 2.0, true, 0.0, 0.0)
        case .documents:
            // multiWaveEdgedRectangle.ts under neo: 16 each side, 36 more height, two sheets 10
            // behind, a wave of a quarter of the height.
            let w = bw + 32.0
            let h = bh + 36.0
            let a = h / 4.0
            let fh = h + a / 2.0
            let x = -w / 2.0
            let y = -fh / 2.0
            let shift = -a / 2.0
            let waveY = y + fh + 10.0
            let lastY = waveY + a * Pen.sinTenths[8]
            let outer = Pen()
            outer.moveTo(x - 10.0, y + 10.0 + shift)
            outer.lineTo(x - 10.0, waveY + shift)
            outer.wave(x - 10.0, x + w - 10.0, waveY + shift, a, 8, false)
            outer.lineTo(x + w - 10.0, lastY - 10.0 + shift)
            outer.lineTo(x + w, lastY - 10.0 + shift)
            outer.lineTo(x + w, lastY - 20.0 + shift)
            outer.lineTo(x + w + 10.0, lastY - 20.0 + shift)
            outer.lineTo(x + w + 10.0, y - 10.0 + shift)
            outer.lineTo(x + 10.0, y - 10.0 + shift)
            outer.lineTo(x + 10.0, y + shift)
            outer.lineTo(x, y + shift)
            outer.lineTo(x, y + 10.0 + shift)
            outer.close()
            b.path(outer, bodyPaint)
            let inner = Pen()
            inner.moveTo(x, y + 10.0 + shift)
            inner.lineTo(x + w - 10.0, y + 10.0 + shift)
            inner.lineTo(x + w - 10.0, lastY - 10.0 + shift)
            inner.lineTo(x + w, lastY - 10.0 + shift)
            inner.lineTo(x + w, y + shift)
            inner.lineTo(x, y + shift)
            inner.close()
            b.path(inner, filledPaint)
            b.outline(outer.points)
            r = b.finish(-10.0, 10.0 - a, true, 0.0, 0.0)
        case .stackedRectangle:
            // multiRect.ts under neo: 16 and 12 each side, two rectangles 10 behind.
            let w = bw + 32.0
            let h = bh + 24.0
            let x = -w / 2.0
            let y = -h / 2.0
            let o = 10.0
            let outer = Pen()
            outer.moveTo(x - o, y + o)
            outer.lineTo(x - o, y + h + o)
            outer.lineTo(x + w - o, y + h + o)
            outer.lineTo(x + w - o, y + h)
            outer.lineTo(x + w, y + h)
            outer.lineTo(x + w, y + h - o)
            outer.lineTo(x + w + o, y + h - o)
            outer.lineTo(x + w + o, y - o)
            outer.lineTo(x + o, y - o)
            outer.lineTo(x + o, y)
            outer.lineTo(x, y)
            outer.lineTo(x, y + o)
            outer.close()
            b.path(outer, bodyPaint)
            let inner = Pen()
            inner.moveTo(x, y + o)
            inner.lineTo(x + w - o, y + o)
            inner.lineTo(x + w - o, y + h)
            inner.lineTo(x + w, y + h)
            inner.lineTo(x + w, y)
            inner.lineTo(x, y)
            inner.close()
            b.path(inner, filledPaint)
            b.outline(outer.points)
            r = b.finish(-o, o, true, w + 2.0 * o - 2.0 * corner - 8.0, h + 2.0 * o - 2.0 * corner - 8.0)
        case .bowTieRectangle:
            // bowTieRect.ts under neo: 16 each side, 12 more height, half ellipses of
            // ry = h / 2, rx = ry / (2.5 + h / 50) at both ends, bulging left.
            let h = bh + 12.0
            let ry = h / 2.0
            let rx = ry / (2.5 + h / 50.0)
            let w = bw + 32.0
            let s = rx / 2.0
            let pen = Pen()
            pen.moveTo(w / 2.0 + s, -h / 2.0)
            pen.lineTo(-w / 2.0 + s, -h / 2.0)
            pen.arcTo(rx, ry, false, false, -w / 2.0 + s, h / 2.0)
            pen.lineTo(w / 2.0 + s, h / 2.0)
            pen.arcTo(rx, ry, false, true, w / 2.0 + s, -h / 2.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .crossedCircle:
            // crossedCircle.ts: radius 30, crossed at 45°.
            let rr = 30.0
            let k = rr * Pen.cos45
            b.ellipse(0.0, 0.0, rr, rr, bodyPaint)
            let pen = Pen()
            pen.moveTo(-k, k)
            pen.lineTo(k, -k)
            pen.moveTo(k, k)
            pen.lineTo(-k, -k)
            b.path(pen, linePaint)
            b.outlineEllipse(0.0, 0.0, rr, rr)
            r = b.finish(0.0, 0.0, false, rr * 2.0 * 0.6, rr * 2.0 * 0.6)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .taggedRectangle:
            // taggedRect.ts under neo: 16 and 12 each side, a tag a fifth of the height at the bottom right.
            let h = bh + 24.0
            let tag = 0.2 * h
            let w = bw + 32.0
            let x = -w / 2.0
            let y = -h / 2.0
            b.rect(x - tag / 2.0, y, w + tag, h, 0.0, bodyPaint)
            let pen = Pen()
            pen.moveTo(x + w - tag / 2.0, y + h)
            pen.lineTo(x + w + tag / 2.0, y + h)
            pen.lineTo(x + w + tag / 2.0, y + h - tag)
            pen.close()
            b.path(pen, filledPaint)
            b.outlineRect(x - tag / 2.0, y, w + tag, h)
            r = b.finish(0.0, 0.0, true, flat(w + tag), flat(h))
            return box(r, 0.0)
        case .flag:
            // waveRectangle.ts under neo: 16 each side, 20 more height, waves of h / 8 top and bottom.
            let w = bw + 32.0
            let h = bh + 20.0
            let a = h / 8.0
            let fh = h + 2.0 * a
            // Both waves are `± fh / 2 + a` times the sine of `2π (x + w / 2) / w`.
            let pen = Pen()
            pen.moveTo(-w / 2.0, fh / 2.0)
            pen.wave(-w / 2.0, w / 2.0, fh / 2.0, a, 10, false)
            pen.lineTo(w / 2.0, -fh / 2.0)
            pen.wave(-w / 2.0, w / 2.0, -fh / 2.0, a, 10, true)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, true, 0.0, 0.0)
        case .state, .composite, .note:
            // state.ts (a rectangle with corners of 3), composite.ts (the label + flowchart.padding)
            // and note.ts (+ flowchart.padding each side; drawn in the node colours here).
            let w: Double
            let h: Double
            let radius: Double
            switch node.shape {
            case .state:
                w = bw + m.rectPaddingX * 2.0
                h = bh + m.rectPaddingY * 2.0
                radius = 3.0
            case .composite:
                w = bw + p
                h = bh + p
                radius = 0.0
            default:
                w = bw + 2.0 * p
                h = bh + 2.0 * p
                radius = 0.0
            }
            b.rect(-w / 2.0, -h / 2.0, w, h, radius, bodyPaint)
            b.outlineRect(-w / 2.0, -h / 2.0, w, h)
            r = b.finish(0.0, 0.0, true, flat(w), flat(h))
            return box(r, radius)
        case .choice:
            // choice.ts: a 28 diamond with no label.
            let pen = Pen()
            pen.moveTo(0.0, -14.0)
            pen.lineTo(14.0, 0.0)
            pen.lineTo(0.0, 14.0)
            pen.lineTo(-14.0, 0.0)
            pen.close()
            b.path(pen, bodyPaint)
            b.outline(pen.points)
            r = b.finish(0.0, 0.0, false, 28.0 * 0.6, 28.0 * 0.6)
            return LayoutNodeInput(r.width, r.height, .diamond, 0.0, r.geometry)
        case .anchor:
            // anchor.ts: a dot of radius 1 with no label.
            b.ellipse(0.0, 0.0, 1.0, 1.0, solidBorderPaint)
            b.outlineEllipse(0.0, 0.0, 1.0, 1.0)
            r = b.finish(0.0, 0.0, false, 0.0, 0.0)
            return LayoutNodeInput(r.width, r.height, .ellipse, 0.0, r.geometry)
        case .icon: return assetShape(node, NodeAsset(), labelWidth, labelHeight, theme)
        // The shapes before the documents: input's.
        default: return nil
        }
        return LayoutNodeInput(r.width, r.height, .polygon, 0.0, r.geometry)
    }


    /// A shape whose outline is its bounding box (corners of `radius`): edges are clipped exactly.
    private static func box(_ r: ShapeResult, _ radius: Double) -> LayoutNodeInput { LayoutNodeInput(r.width, r.height, .box, radius, r.geometry) }

    /// Pele's span for a straight side.
    private static func flat(_ side: Double) -> Double { side - 2.0 * corner }

    /// An icon or image (icon.ts, iconSquare.ts, iconCircle.ts, iconRounded.ts, imageSquare.ts):
    /// merfolk does not fetch either, so the icon's or image's place is a box with a cross, framed as
    /// `form` says, with the label below it (above with `pos: t`).
    private static func assetShape(_ node: FlowNode, _ asset: NodeAsset, _ labelWidth: Double, _ labelHeight: Double, _ theme: Theme) -> LayoutNodeInput {
        let p = theme.metrics.nodePadding
        let hasLabel = !node.label.isEmpty
        let labelGap = hasLabel ? 8.0 : 0.0
        let bw = hasLabel ? labelWidth : 0.0
        let bh = hasLabel ? labelHeight : 0.0
        let topLabel = asset.pos == "t"
        let assetWidth = assetSize(asset.width)
        let assetHeight = assetSize(asset.height)
        let b = ShapeBuilder()
        let frameW: Double
        let frameH: Double
        let frame: Int // 0 none, 1 square, 2 circle, 3 rounded
        let inner: Double
        if asset.image != nil {
            // imageSquare.ts with an image whose size is unknown (taken as square, 48 when nothing
            // says): w, at least the wrap width with a label, by h; with `constraint: on`, h by h.
            var raw = assetWidth ?? 0.0
            if hasLabel && theme.metrics.nodeLabelMaxWidth > raw { raw = theme.metrics.nodeLabelMaxWidth }
            if raw <= 0.0 { raw = 48.0 }
            let iw = asset.constraint == "on" ? (assetHeight ?? raw) : raw
            let ih = asset.constraint == "on" ? iw : (assetHeight ?? iw)
            frameW = iw
            frameH = ih
            frame = 1
            inner = 0.0
        } else {
            let iconSize = max(assetHeight ?? 48.0, assetWidth ?? 48.0)
            switch asset.form {
            case "square":
                frameW = iconSize + p
                frameH = iconSize + p
                frame = 1
            case "rounded":
                frameW = iconSize + p
                frameH = iconSize + p
                frame = 3
            case "circle":
                // iconCircle.ts: the icon's diagonal + 20 each side.
                let d = iconSize * sqrt2 + 40.0
                frameW = d
                frameH = d
                frame = 2
            default:
                frameW = iconSize
                frameH = iconSize
                frame = 0
            }
            inner = iconSize
        }
        let outerW = bw > frameW ? bw : frameW
        let outerH = frameH + bh + labelGap
        let frameY = topLabel ? bh / 2.0 + labelGap / 2.0 : -bh / 2.0 - labelGap / 2.0
        let labelY = topLabel ? -outerH / 2.0 + bh / 2.0 : outerH / 2.0 - bh / 2.0
        switch frame {
        case 1: b.rect(-frameW / 2.0, frameY - frameH / 2.0, frameW, frameH, 0.0, bodyPaint)
        case 2: b.ellipse(0.0, frameY, frameW / 2.0, frameH / 2.0, bodyPaint)
        case 3: b.rect(-frameW / 2.0, frameY - frameH / 2.0, frameW, frameH, 5.0, bodyPaint)
        default: break
        }
        // The placeholder: a box with a cross where the icon or image would be.
        let pw = inner > 0.0 ? inner : frameW
        let ph = inner > 0.0 ? inner : frameH
        let pen = Pen()
        pen.moveTo(-pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY + ph / 2.0)
        pen.lineTo(-pw / 2.0, frameY + ph / 2.0)
        pen.close()
        pen.moveTo(-pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY + ph / 2.0)
        pen.moveTo(pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(-pw / 2.0, frameY + ph / 2.0)
        b.path(pen, linePaint)
        b.outlineRect(-outerW / 2.0, -outerH / 2.0, outerW, outerH)
        let r = b.finish(0.0, labelY, hasLabel, 0.0, 0.0)
        return LayoutNodeInput(r.width, r.height, .box, 0.0, r.geometry)
    }


    /// √2.
    private static let sqrt2 = 1.4142135623730951

    /// The largest icon or image size (`w`, `h`) merfolk draws: well inside the layout's 1e6 limit.
    private static let maxAssetSize = 10000.0

    /// Shape data's `w` or `h` as drawn: unset when not finite, otherwise clamped to 0 through
    /// `maxAssetSize`. Mermaid takes any number (a negative size draws the label outside the node;
    /// a huge one cannot be laid out), so merfolk draws within these bounds and the model keeps the
    /// number as written.
    private static func assetSize(_ v: Double?) -> Double? {
        guard let v, v.isFinite else { return nil }
        if v < 0.0 { return 0.0 }
        if v > maxAssetSize { return maxAssetSize }
        return v
    }

    /// Relative arcs as bang.ts writes them: each step is (dx in widths, dy in heights, radius factor),
    /// all with the same flags, from the pen's current point.
    private static func relativeArcs(
        _ pen: Pen, _ steps: [Double], _ ox: Double, _ oy: Double, _ w: Double, _ h: Double, _ rx: Double, _ ry: Double, _ sweep: Bool
    ) {
        var x = ox
        var y = oy
        var i = 0
        while i + 2 < steps.count {
            x += steps[i] * w
            y += steps[i + 1] * h
            pen.arcTo(rx * steps[i + 2], ry * steps[i + 2], false, sweep, x, y)
            i += 3
        }
    }

    /// cloud.ts's ten arcs (each relative to the last point, some in widths where Mermaid writes w for h).
    private static func cloudArcs(_ pen: Pen, _ ox: Double, _ oy: Double, _ w: Double, _ h: Double) {
        let r1 = 0.15 * w
        let r2 = 0.25 * w
        let r3 = 0.35 * w
        let r4 = 0.2 * w
        var x = ox
        var y = oy
        x += w * 0.25
        y += -w * 0.1
        pen.arcTo(r1, r1, false, true, x, y)
        x += w * 0.4
        y += -w * 0.1
        pen.arcTo(r3, r3, false, true, x, y)
        x += w * 0.35
        y += w * 0.2
        pen.arcTo(r2, r2, false, true, x, y)
        x += w * 0.15
        y += h * 0.35
        pen.arcTo(r1, r1, false, true, x, y)
        x += -w * 0.15
        y += h * 0.65
        pen.arcTo(r4, r4, false, true, x, y)
        x += -w * 0.25
        y += w * 0.15
        pen.arcTo(r2, r1, false, true, x, y)
        x += -w * 0.5
        pen.arcTo(r3, r3, false, true, x, y)
        x += -w * 0.25
        y += -w * 0.15
        pen.arcTo(r1, r1, false, true, x, y)
        x += -w * 0.1
        y += -h * 0.35
        pen.arcTo(r1, r1, false, true, x, y)
        x += w * 0.1
        y += -h * 0.65
        pen.arcTo(r4, r4, false, true, x, y)
    }

    /// A curly brace down the side at `x`, `h` high: its hooks turn towards the label, its point `r`
    /// away from it (`dir` -1 on the left, 1 on the right).
    private static func brace(_ pen: Pen, _ x: Double, _ h: Double, _ r: Double, _ dir: Double) {
        let top = -h / 2.0
        let bottom = h / 2.0
        let k = r * Pen.kappa
        pen.moveTo(x - dir * r, top)
        pen.cubicTo(x - dir * r + dir * k, top, x, top + r - k, x, top + r)
        pen.lineTo(x, -r)
        pen.cubicTo(x, -r + k, x + dir * r - dir * k, 0.0, x + dir * r, 0.0)
        pen.cubicTo(x + dir * r - dir * k, 0.0, x, r - k, x, r)
        pen.lineTo(x, bottom - r)
        pen.cubicTo(x, bottom - r + k, x - dir * r + dir * k, bottom, x - dir * r, bottom)
    }

    /// A full ellipse as four quarter curves, clockwise from the top.
    static func ellipsePath(_ pen: Pen, _ cx: Double, _ cy: Double, _ rx: Double, _ ry: Double) {
        let kx = rx * Pen.kappa
        let ky = ry * Pen.kappa
        pen.moveTo(cx, cy - ry)
        pen.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
        pen.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
        pen.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
        pen.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
        pen.close()
    }

    /// `part` moved by (`dx`, `dy`).
    static func shift(_ part: ShapePart, _ dx: Double, _ dy: Double) -> ShapePart {
        switch part {
        case .ellipse(let e): return .ellipse(ShapePart.Ellipse(e.centerX + dx, e.centerY + dy, e.radiusX, e.radiusY, e.paint))
        case .rect(let r): return .rect(ShapePart.Rect(r.x + dx, r.y + dy, r.width, r.height, r.cornerRadius, r.paint))
        case .path(let p): return .path(ShapePart.Path(shiftCommands(p.commands, dx, dy), p.paint))
        }
    }

    /// Path commands moved by (`dx`, `dy`).
    package static func shiftCommands(_ commands: [PathCommand], _ dx: Double, _ dy: Double) -> [PathCommand] {
        var out: [PathCommand] = []
        out.reserveCapacity(commands.count)
        for c in commands {
            switch c {
            case .moveTo(let x, let y): out.append(.moveTo(x: x + dx, y: y + dy))
            case .lineTo(let x, let y): out.append(.lineTo(x: x + dx, y: y + dy))
            case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                out.append(.cubicTo(x1: x1 + dx, y1: y1 + dy, x2: x2 + dx, y2: y2 + dy, x: x + dx, y: y + dy))
            case .close: out.append(.close)
            }
        }
        return out
    }
}
