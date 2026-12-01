// The block diagram's shapes: internal. Port changes line by line to BlockShapes.kt. Arithmetic
// and sqrt only (tools/check-float-ops.sh).
//
// Each block type is drawn by the Mermaid 12.2.0 shape its renderer picks (diagrams/block/
// renderHelpers.ts, getNodeFromBlock), under the neo look, with the block's padding (`block.padding`,
// 8) as the node's: rendering-util/rendering-elements/shapes/squareRect.ts and drawRect.ts (`na`,
// `square`, `round` with corners of 5), composite.ts, question.ts (the diamond), hexagon.ts,
// blockArrow.ts, rectLeftInvArrow.ts, leanRight.ts, leanLeft.ts, trapezoid.ts, invertedTrapezoid.ts,
// circle.ts, doubleCircle.ts, stadium.ts, subroutine.ts and cylinder.ts, with the intersect
// functions of rendering-elements/intersect/ (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md). A shape is drawn twice in Mermaid: once from its label alone, whose
// bounding box (shape and label) is the block's size for the layout (`natural`), and once at the
// size the layout gave it (`geometry`: most shapes stretch to it, the circles, the diamond and the
// stadium keep their own size). Curves are cubic Béziers; the stadium's caps are true half circles
// where Mermaid samples 50 points (its width for the layout is the sampled one, using
// the cosine of π / 98 as a constant), and every outline is a polygon for hits and edge clipping.

/// How an edge is clipped at a block: Mermaid's intersect for its shape.
struct BlockIntersect {
    let kind: Int
    /// RECT and CYLINDER: the bounding box; POLYGON: the polygon's box, as updateNodeBounds measures it.
    let width: Double
    let height: Double
    /// CIRCLE: the radius; CYLINDER: the ellipse's radii.
    let rx: Double
    let ry: Double
    /// POLYGON: Mermaid's points, placed by their box's top-left corner at the node's.
    let points: [Point]

    static let rect = 0
    static let polygon = 1
    static let circle = 2
    static let cylinder = 3
}

/// A block's drawing relative to its centre: the `parts` in draw order (their paints: the body with
/// shadow, outlines only, a body without shadow), the `outline` for hits, the shape's own bounding box
/// (`minX` … `maxY`, what updateNodeBounds measures), where the label's centre is (`labelX`,
/// `labelY`) and how edges are clipped (`intersect`).
struct BlockGeometry {
    let parts: [ShapePart]
    let outline: [Point]
    let minX: Double
    let minY: Double
    let maxX: Double
    let maxY: Double
    let labelX: Double
    let labelY: Double
    let intersect: BlockIntersect
}

enum BlockShapes {
    static let body = ShapePaint(Tokens.mainBkg, Tokens.nodeBorder, true)
    static let line = ShapePaint(nil, Tokens.nodeBorder, false)
    static let plain = ShapePaint(Tokens.mainBkg, Tokens.nodeBorder, false)

    /// The cosine of π / 98: stadium.ts samples its half circles at 50 points, 49 gaps of π / 49, the far end between two of them.
    static let stadiumCos = 0.9994862162006879

    /// The width at which `type`'s label wraps when drawn at the layout's `width` and `height` (0 for
    /// none: Mermaid's `node.width || node.wrappingWidth`, with the wrapping width infinite while the
    /// block is being sized). The hexagon and the cylinder take room for their sides off first.
    static func wrapWidth(_ type: BlockType?, _ width: Double, _ height: Double) -> Double {
        if width == 0.0 { return Double.infinity }
        switch type {
        case .hexagon:
            let reduced = width - 2.0 * (height / 3.5) - 32.0
            return reduced > 0.0 ? reduced : Double.infinity
        case .cylinder:
            let reduced = width - 24.0
            return reduced < 8.0 ? 8.0 : reduced
        default:
            return width
        }
    }

    /// The width at which `type`'s label wraps in a cell `width` wide of the phone reflow (merfolk's;
    /// Mermaid wraps at `wrapWidth`): the cell's width less the shape's sides, so the shape drawn around
    /// the label keeps to its cell. Sides that grow with the shape's height (a lean's, a trapezoid's, the
    /// notch's, a hexagon's) are taken at the height the shape has from its label `lh` as measured, not
    /// at its row's (a label wrapped narrower for a taller row would make the row taller still); sides
    /// that grow with the label (a circle's, a diamond's, a stadium's, a block arrow's) at their least.
    /// The reflow widens the cell for what is left, as for a word wider than its wrap width. `p` is the
    /// block padding. At least 8, as the cylinder's.
    static func fitWidth(_ type: BlockType?, _ width: Double, _ lh: Double, _ p: Double) -> Double {
        if width == 0.0 { return Double.infinity }
        let reduced: Double
        switch type {
        case .composite:
            return width
        case .hexagon:
            reduced = width - 2.0 * ((lh + 70.0) / 3.5) - 32.0
        case .cylinder:
            reduced = width - 24.0
        case .leanRight, .leanLeft, .trapezoid:
            reduced = width - (lh + p) - 2.0 * p
        case .invTrapezoid:
            reduced = width - (lh + 2.0 * p) - 4.0 * p
        case .odd:
            reduced = width - (lh + 24.0) / 4.0 - 42.0
        case .subroutine:
            reduced = width - 44.0
        case .doubleCircle:
            reduced = width - 56.0
        case .diamond:
            reduced = width - 2.0 * p
        case .blockArrow:
            reduced = width - 3.0 * p
        case .stadium:
            reduced = width - 46.0
        default:
            reduced = width - 32.0
        }
        return reduced < 8.0 ? 8.0 : reduced
    }

    /// Mermaid's size for `type` from its label alone (`lw` × `lh`): the bounding box of the shape and
    /// its label, as calculateBlockSize measures it with getBBox. `p` is the block padding.
    static func natural(_ type: BlockType?, _ lw: Double, _ lh: Double, _ p: Double, _ directions: [String]?, _ span: Double) -> (Double, Double) {
        let g = geometry(type, lw, lh, 0.0, 0.0, p, directions, span, false, false)
        var minX = g.minX
        var minY = g.minY
        var maxX = g.maxX
        var maxY = g.maxY
        if type == .stadium {
            // Mermaid's 50-point caps miss the half circles' far ends by h (1 − stadiumCos) in all.
            let h = maxY - minY
            let trim = (h - h * stadiumCos) / 2.0
            minX += trim
            maxX -= trim
        }
        let l = g.labelX - lw / 2.0
        let t = g.labelY - lh / 2.0
        if lw > 0.0 || lh > 0.0 {
            if l < minX { minX = l }
            if t < minY { minY = t }
            if l + lw > maxX { maxX = l + lw }
            if t + lh > maxY { maxY = t + lh }
        }
        return (maxX - minX, maxY - minY)
    }

    /// `type`'s drawing at the layout's `width` and `height` (0 for none, as Mermaid passes `undefined`
    /// for a zero size) when `positioned`, or from the label alone. `lw` × `lh` is the label as
    /// measured for it, `p` the block padding, `directions` a block arrow's, `span` its width in columns;
    /// `reflowed` in a grid the phone reflow laid out, where a shape keeps to its cell (merfolk's).
    static func geometry(
        _ type: BlockType?, _ lw: Double, _ lh: Double, _ width: Double, _ height: Double, _ p: Double, _ directions: [String]?,
        _ span: Double, _ positioned: Bool, _ reflowed: Bool
    ) -> BlockGeometry {
        switch type {
        case .composite:
            let w = positioned ? width : lw
            let h = positioned ? height : lh
            return rect(-w / 2.0, -h / 2.0, w, h, 0.0)
        case .round:
            return rect(-max(lw + 32.0, width) / 2.0, -max(lh + 24.0, height) / 2.0, max(lw + 32.0, width), max(lh + 24.0, height), 5.0)
        case .diamond:
            let s = lw + p + (lh + p)
            // question.ts: the points, moved by (−s / 2 + 0.5, s / 2).
            return polygon([Point(s / 2.0, 0.0), Point(s, -s / 2.0), Point(s / 2.0, -s), Point(0.0, -s / 2.0)], -s / 2.0 + 0.5, s / 2.0, 0.0, 0.0)
        case .hexagon:
            let f = 3.5
            var nw = 0.0
            var nh = 0.0
            if width != 0.0 || height != 0.0 {
                let m0 = height / f
                nw = width - 2.0 * m0 - 32.0
                nh = height - 70.0
            }
            let h = (nh != 0.0 ? nh : lh) + 70.0
            let m = h / f
            let w = (nw != 0.0 ? nw : lw) + 2.0 * m + 32.0
            return polygon(
                [Point(m, 0.0), Point(w - m, 0.0), Point(w, -h / 2.0), Point(w - m, -h), Point(m, -h), Point(0.0, -h / 2.0)],
                -w / 2.0, h / 2.0, 0.0, 0.0
            )
        case .blockArrow:
            let h = lh + 2.0 * p
            let mid = h / 2.0
            let natural = lw + 2.0 * mid + p
            let spanning = positioned && span > 1.0 && width > natural
            let w = spanning ? width : natural
            return polygon(arrowPoints(directions ?? [], lh, p, w), -w / 2.0, h / 2.0, 0.0, 0.0)
        case .odd:
            var h = max(lh + 24.0, height)
            // The notch is a quarter of the height across: reflowed, the shape stretches to its row only as
            // far as its cell's width leaves room for, so its width never grows with its row (merfolk's).
            if reflowed && width != 0.0 { h = stretched(lh + 24.0, h, 4.0 * (width - (lw + 42.0))) }
            let notchWidth = h / 4.0
            let w = max(lw + 42.0, width - notchWidth)
            let x = -w / 2.0
            let y = -h / 2.0
            let notch = y / 2.0
            return polygon(
                [Point(x + notch, y), Point(x, 0.0), Point(x + notch, -y), Point(-x, -y), Point(-x, y)], -notch / 2.0, 0.0, -notch / 2.0, 0.0
            )
        case .leanRight, .leanLeft, .trapezoid, .invTrapezoid:
            let inv = type == .invTrapezoid
            var h = max(lh + (inv ? 2.0 * p : p), height)
            // The slanted sides take half the height across each: as the notch, reflowed.
            if reflowed && width != 0.0 { h = stretched(lh + (inv ? 2.0 * p : p), h, width - (lw + (inv ? 4.0 * p : 2.0 * p))) }
            let w = max(lw + (inv ? 4.0 * p : 2.0 * p), width - h)
            let s = (3.0 * h) / 6.0
            let points: [Point]
            switch type {
            case .leanRight: points = [Point(-s, 0.0), Point(w, 0.0), Point(w + s, -h), Point(0.0, -h)]
            case .leanLeft: points = [Point(0.0, 0.0), Point(w + s, 0.0), Point(w, -h), Point(-s, -h)]
            case .trapezoid: points = [Point(-s, 0.0), Point(w + s, 0.0), Point(w, -h), Point(0.0, -h)]
            default: points = [Point(0.0, 0.0), Point(w, 0.0), Point(w + s, -h), Point(-s, -h)]
            }
            return polygon(points, -w / 2.0, h / 2.0, 0.0, 0.0)
        case .circle:
            let r = (lw * lw + lh * lh).squareRoot() / 2.0 + 16.0
            return circles(r, -1.0)
        case .doubleCircle:
            let labelRadius = (lw * lw + lh * lh).squareRoot() / 2.0
            // Mermaid's inner ring is half the layout's width and 16 more, so its outer ring is 56 wider than
            // its cell; reflowed, it keeps its own size, as the circle does.
            let inner = (width != 0.0 && !reflowed ? width / 2.0 : labelRadius) + 16.0
            return circles(inner + 12.0, inner)
        case .stadium:
            return stadium(lw, lh)
        case .subroutine:
            let totalW = max(lw + 2.0 * 8.0 + 28.0, width)
            let h = max(lh + 12.0, height)
            let w = totalW - 16.0
            var b: [ShapePart] = []
            b.append(.rect(ShapePart.Rect(-totalW / 2.0, -h / 2.0, totalW, h, 0.0, body)))
            let pen = Pen()
            pen.moveTo(-w / 2.0, -h / 2.0)
            pen.lineTo(-w / 2.0, h / 2.0)
            pen.moveTo(w / 2.0, -h / 2.0)
            pen.lineTo(w / 2.0, h / 2.0)
            b.append(.path(ShapePart.Path(pen.commands, line)))
            let points = [
                Point(0.0, 0.0), Point(w, 0.0), Point(w, -h), Point(0.0, -h), Point(0.0, 0.0),
                Point(-8.0, 0.0), Point(w + 8.0, 0.0), Point(w + 8.0, -h), Point(-8.0, -h), Point(-8.0, 0.0),
            ]
            let outline = [Point(-totalW / 2.0, -h / 2.0), Point(totalW / 2.0, -h / 2.0), Point(totalW / 2.0, h / 2.0), Point(-totalW / 2.0, h / 2.0)]
            return built(
                b, outline, -totalW / 2.0, -h / 2.0, totalW / 2.0, h / 2.0, 0.0, 0.0,
                BlockIntersect(kind: BlockIntersect.polygon, width: totalW, height: h, rx: 0.0, ry: 0.0, points: points)
            )
        case .cylinder:
            return cylinder(lw, lh, width, height, p, reflowed)
        default:
            // drawRect: the label padded 16 across and 12 down (neo), at least the layout's size.
            let w = max(lw + 32.0, width)
            let h = max(lh + 24.0, height)
            return rect(-w / 2.0, -h / 2.0, w, h, 0.0)
        }
    }

    private static func max(_ a: Double, _ b: Double) -> Double { a > b ? a : b }

    /// A height `h` stretched to its row, kept to the `room` its cell's width leaves, but at least its `own`.
    private static func stretched(_ own: Double, _ h: Double, _ room: Double) -> Double { h > room ? max(own, room) : h }

    private static func rect(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ r: Double) -> BlockGeometry {
        let b: [ShapePart] = [.rect(ShapePart.Rect(x, y, w, h, r, body))]
        let outline = [Point(x, y), Point(x + w, y), Point(x + w, y + h), Point(x, y + h)]
        return built(b, outline, x, y, x + w, y + h, 0.0, 0.0, BlockIntersect(kind: BlockIntersect.rect, width: w, height: h, rx: 0.0, ry: 0.0, points: []))
    }

    /// insertPolygonShape: `points` moved by (`dx`, `dy`); the label's centre at (`lx`, `ly`).
    private static func polygon(_ points: [Point], _ dx: Double, _ dy: Double, _ lx: Double, _ ly: Double) -> BlockGeometry {
        var moved: [Point] = []
        moved.reserveCapacity(points.count)
        for q in points { moved.append(Point(q.x + dx, q.y + dy)) }
        let pen = Pen()
        for (k, q) in moved.enumerated() {
            if k == 0 { pen.moveTo(q.x, q.y) } else { pen.lineTo(q.x, q.y) }
        }
        pen.close()
        let b: [ShapePart] = [.path(ShapePart.Path(pen.commands, body))]
        var minX = 0.0
        var minY = 0.0
        var maxX = 0.0
        var maxY = 0.0
        for (k, q) in moved.enumerated() {
            if k == 0 || q.x < minX { minX = q.x }
            if k == 0 || q.y < minY { minY = q.y }
            if k == 0 || q.x > maxX { maxX = q.x }
            if k == 0 || q.y > maxY { maxY = q.y }
        }
        return built(
            b, moved, minX, minY, maxX, maxY, lx, ly,
            BlockIntersect(kind: BlockIntersect.polygon, width: maxX - minX, height: maxY - minY, rx: 0.0, ry: 0.0, points: points)
        )
    }

    /// One circle of radius `r`, or two (doubleCircle.ts) with an `inner` one 12 inside; edges stop at the outer.
    private static func circles(_ r: Double, _ inner: Double) -> BlockGeometry {
        var b: [ShapePart] = [.ellipse(ShapePart.Ellipse(0.0, 0.0, r, r, body))]
        if inner > 0.0 { b.append(.ellipse(ShapePart.Ellipse(0.0, 0.0, inner, inner, plain))) }
        let pen = Pen()
        NodeShapes.ellipsePath(pen, 0.0, 0.0, r, r)
        return built(
            b, pen.points, -r, -r, r, r, 0.0, 0.0, BlockIntersect(kind: BlockIntersect.circle, width: 2.0 * r, height: 2.0 * r, rx: r, ry: r, points: [])
        )
    }

    /// stadium.ts under neo: the label padded 40 across and 24 down, half circles at the ends.
    private static func stadium(_ lw: Double, _ lh: Double) -> BlockGeometry {
        let h = lh + 24.0
        let inscribed = h * stadiumCos
        var cap = inscribed * inscribed - lh * lh
        cap = (cap > 0.0 ? cap : 0.0).squareRoot()
        var w = lw + h / 4.0 + 40.0
        let second = 1.5 * h + (h - inscribed)
        if second > w { w = second }
        let third = lw + 40.0 + h - cap
        if third > w { w = third }
        let r = h / 2.0
        let pen = Pen()
        pen.moveTo(-w / 2.0 + r, -h / 2.0)
        pen.lineTo(w / 2.0 - r, -h / 2.0)
        pen.arcTo(r, r, false, true, w / 2.0 - r, h / 2.0)
        pen.lineTo(-w / 2.0 + r, h / 2.0)
        pen.arcTo(r, r, false, true, -w / 2.0 + r, -h / 2.0)
        pen.close()
        let b: [ShapePart] = [.path(ShapePart.Path(pen.commands, body))]
        let outline = pen.points
        return built(
            b, outline, -w / 2.0, -h / 2.0, w / 2.0, h / 2.0, 0.0, 0.0,
            BlockIntersect(kind: BlockIntersect.polygon, width: w, height: h, rx: 0.0, ry: 0.0, points: outline)
        )
    }

    /// cylinder.ts under neo: 24 more each way, an ellipse of rx = w / 2, ry = rx / (2.5 + w / 50) at each end.
    /// Mermaid takes the ends off the layout's height at their depth for the layout's width; `reflowed`,
    /// at their depth for the width drawn, so a cylinder wider than its cell (a word wider than its wrap
    /// width) is drawn as tall as its cell, and the reflow's row grows to a height that holds it.
    private static func cylinder(
        _ lw: Double, _ lh: Double, _ width: Double, _ height: Double, _ p: Double, _ reflowed: Bool
    ) -> BlockGeometry {
        var nw = 0.0
        var nh = 0.0
        if width != 0.0 {
            nw = width - 24.0
            if nw < 8.0 { nw = 8.0 }
        }
        if height != 0.0 {
            let ends = reflowed ? max(nw, lw) + 24.0 : width
            let rx0 = ends / 2.0
            let ry0 = rx0 / (2.5 + ends / 50.0)
            nh = height - 24.0 - ry0 * 3.0
            if nh < 8.0 { nh = 8.0 }
        }
        let w = max(nw, lw) + 24.0
        let rx = w / 2.0
        let ry = rx / (2.5 + w / 50.0)
        let h = max(nh, lh) + 24.0 + ry
        let top = -h / 2.0
        let bottom = h / 2.0
        let bodyPen = Pen()
        bodyPen.moveTo(-rx, top)
        bodyPen.arcTo(rx, ry, false, true, rx, top)
        bodyPen.lineTo(rx, bottom)
        bodyPen.arcTo(rx, ry, false, true, -rx, bottom)
        bodyPen.close()
        let rim = Pen()
        rim.moveTo(-rx, top)
        rim.arcTo(rx, ry, false, false, rx, top)
        let b: [ShapePart] = [.path(ShapePart.Path(bodyPen.commands, body)), .path(ShapePart.Path(rim.commands, line))]
        return built(
            b, bodyPen.points, -w / 2.0, top - ry, w / 2.0, bottom + ry, 0.0, p / 1.5,
            BlockIntersect(kind: BlockIntersect.cylinder, width: w, height: h + 2.0 * ry, rx: rx, ry: ry, points: [])
        )
    }

    private static func built(
        _ b: [ShapePart], _ outline: [Point], _ minX: Double, _ minY: Double, _ maxX: Double, _ maxY: Double, _ lx: Double, _ ly: Double,
        _ intersect: BlockIntersect
    ) -> BlockGeometry {
        BlockGeometry(parts: b, outline: outline, minX: minX, minY: minY, maxX: maxX, maxY: maxY, labelX: lx, labelY: ly, intersect: intersect)
    }

    // MARK: Block arrows

    /// blockArrow.ts's getArrowPoints: the directions (`x` both ways across, `y` both ways down) as Mermaid keys them.
    static func arrowPoints(_ directions: [String], _ lh: Double, _ p: Double, _ width: Double) -> [Point] {
        var right = false
        var left = false
        var up = false
        var down = false
        for d in directions {
            switch d {
            case "x":
                right = true
                left = true
            case "y":
                up = true
                down = true
            case "right": right = true
            case "left": left = true
            case "up": up = true
            case "down": down = true
            default: break
            }
        }
        let pad = p / 2.0
        let height = lh + 4.0 * pad
        let mid = height / 2.0
        let w = width
        func pt(_ x: Double, _ y: Double) -> Point { Point(x, y) }
        if right && left && up && down {
            return [
                pt(0.0, 0.0), pt(mid, 0.0), pt(w / 2.0, 2.0 * pad), pt(w - mid, 0.0), pt(w, 0.0), pt(w, -height / 3.0),
                pt(w + 2.0 * pad, -height / 2.0), pt(w, (-2.0 * height) / 3.0), pt(w, -height), pt(w - mid, -height),
                pt(w / 2.0, -height - 2.0 * pad), pt(mid, -height), pt(0.0, -height), pt(0.0, (-2.0 * height) / 3.0),
                pt(-2.0 * pad, -height / 2.0), pt(0.0, -height / 3.0),
            ]
        }
        if right && left && up {
            return [pt(mid, 0.0), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height), pt(mid, -height), pt(0.0, -height / 2.0)]
        }
        if right && left && down { return [pt(0.0, 0.0), pt(mid, -height), pt(w - mid, -height), pt(w, 0.0)] }
        if right && up && down { return [pt(0.0, 0.0), pt(w, -mid), pt(w, -height + mid), pt(0.0, -height)] }
        if left && up && down { return [pt(w, 0.0), pt(0.0, -mid), pt(0.0, -height + mid), pt(w, -height)] }
        if right && left {
            return [
                pt(mid, 0.0), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height),
                pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height), pt(0.0, -height / 2.0),
            ]
        }
        if up && down {
            return [
                pt(w / 2.0, 0.0), pt(0.0, -pad), pt(mid, -pad), pt(mid, -height + pad), pt(0.0, -height + pad), pt(w / 2.0, -height),
                pt(w, -height + pad), pt(w - mid, -height + pad), pt(w - mid, -pad), pt(w, -pad),
            ]
        }
        if right && up { return [pt(0.0, 0.0), pt(w, -mid), pt(0.0, -height)] }
        if right && down { return [pt(0.0, 0.0), pt(w, 0.0), pt(0.0, -height)] }
        if left && up { return [pt(w, 0.0), pt(0.0, -mid), pt(w, -height)] }
        if left && down { return [pt(w, 0.0), pt(0.0, 0.0), pt(w, -height)] }
        if right {
            return [
                pt(mid, -pad), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height),
                pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height + pad),
            ]
        }
        if left {
            return [
                pt(mid, 0.0), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height),
                pt(0.0, -height / 2.0),
            ]
        }
        if up {
            return [
                pt(mid, -pad), pt(mid, -height + pad), pt(0.0, -height + pad), pt(w / 2.0, -height), pt(w, -height + pad),
                pt(w - mid, -height + pad), pt(w - mid, -pad),
            ]
        }
        if down {
            return [
                pt(w / 2.0, 0.0), pt(0.0, -pad), pt(mid, -pad), pt(mid, -height + pad), pt(w - mid, -height + pad),
                pt(w - mid, -pad), pt(w, -pad),
            ]
        }
        return [pt(0.0, 0.0)]
    }

    // MARK: Edge clipping

    /// Where the line from the centre (`cx`, `cy`) towards `toward` leaves the shape, as Mermaid's
    /// intersect functions compute it (intersect-rect, intersect-polygon with intersect-line,
    /// intersect-circle, and cylinder.ts's own).
    static func intersect(_ i: BlockIntersect, _ cx: Double, _ cy: Double, _ toward: Point) -> Point {
        switch i.kind {
        case BlockIntersect.rect:
            return rectIntersect(cx, cy, i.width, i.height, toward)
        case BlockIntersect.circle:
            return ellipseIntersect(cx, cy, i.rx, i.ry, toward)
        case BlockIntersect.cylinder:
            let pos = rectIntersect(cx, cy, i.width, i.height, toward)
            let x = pos.x - cx
            var py = pos.y
            if i.rx != 0.0 && (abs(x) < i.width / 2.0 || (abs(x) == i.width / 2.0 && abs(pos.y - cy) > i.height / 2.0 - i.ry)) {
                var y = i.ry * i.ry * (1.0 - (x * x) / (i.rx * i.rx))
                if y > 0.0 { y = y.squareRoot() }
                y = i.ry - y
                if toward.y - cy > 0.0 { y = -y }
                py += y
            }
            return Point(pos.x, py)
        default:
            return polygonIntersect(cx, cy, i.width, i.height, i.points, toward)
        }
    }

    private static func rectIntersect(_ x: Double, _ y: Double, _ width: Double, _ height: Double, _ point: Point) -> Point {
        let dx = point.x - x
        let dy = point.y - y
        var w = width / 2.0
        var h = height / 2.0
        let sx: Double
        let sy: Double
        if abs(dy) * w > abs(dx) * h {
            if dy < 0.0 { h = -h }
            sx = dy == 0.0 ? 0.0 : (h * dx) / dy
            sy = h
        } else {
            if dx < 0.0 { w = -w }
            sx = w
            sy = dx == 0.0 ? 0.0 : (w * dy) / dx
        }
        return Point(x + sx, y + sy)
    }

    private static func ellipseIntersect(_ cx: Double, _ cy: Double, _ rx: Double, _ ry: Double, _ point: Point) -> Point {
        let px = cx - point.x
        let py = cy - point.y
        let det = (rx * rx * py * py + ry * ry * px * px).squareRoot()
        // Towards the centre itself (a link from a circle to itself) Mermaid's answer is NaN: the right side here.
        if det == 0.0 { return Point(cx + rx, cy) }
        var dx = abs((rx * ry * px) / det)
        if point.x < cx { dx = -dx }
        var dy = abs((rx * ry * py) / det)
        if point.y < cy { dy = -dy }
        return Point(cx + dx, cy + dy)
    }

    private static func polygonIntersect(_ x1: Double, _ y1: Double, _ width: Double, _ height: Double, _ poly: [Point], _ point: Point) -> Point {
        var minX = Double.infinity
        var minY = Double.infinity
        for e in poly {
            if e.x < minX { minX = e.x }
            if e.y < minY { minY = e.y }
        }
        let left = x1 - width / 2.0 - minX
        let top = y1 - height / 2.0 - minY
        var best: Point?
        var bestDistance = 0.0
        for i in poly.indices {
            let p1 = poly[i]
            let p2 = poly[i < poly.count - 1 ? i + 1 : 0]
            guard let hit = lineIntersect(x1, y1, point.x, point.y, left + p1.x, top + p1.y, left + p2.x, top + p2.y) else { continue }
            let dx = hit.x - point.x
            let dy = hit.y - point.y
            let d = (dx * dx + dy * dy).squareRoot()
            // The sort is stable and keeps the first of equals.
            if best == nil || d < bestDistance {
                best = hit
                bestDistance = d
            }
        }
        return best ?? Point(x1, y1)
    }

    /// intersect-line.js: where the line p1–p2 meets the segment q1–q2, or nil.
    private static func lineIntersect(
        _ p1x: Double, _ p1y: Double, _ p2x: Double, _ p2y: Double, _ q1x: Double, _ q1y: Double, _ q2x: Double, _ q2y: Double
    ) -> Point? {
        let a1 = p2y - p1y
        let b1 = p1x - p2x
        let c1 = p2x * p1y - p1x * p2y
        let r3 = a1 * q1x + b1 * q1y + c1
        let r4 = a1 * q2x + b1 * q2y + c1
        if r3 != 0.0 && r4 != 0.0 && r3 * r4 > 0.0 { return nil }
        let a2 = q2y - q1y
        let b2 = q1x - q2x
        let c2 = q2x * q1y - q1x * q2y
        let r1 = a2 * p1x + b2 * p1y + c2
        let r2 = a2 * p2x + b2 * p2y + c2
        if abs(r1) < 1e-6 && abs(r2) < 1e-6 && r1 * r2 > 0.0 { return nil }
        let denom = a1 * b2 - a2 * b1
        if denom == 0.0 { return nil }
        return Point((b1 * c2 - b2 * c1) / denom, (a2 * c1 - a1 * c2) / denom)
    }
}
