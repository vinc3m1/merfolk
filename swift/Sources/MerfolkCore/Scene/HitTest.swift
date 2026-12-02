// Hit testing over the element table: a pure function, internal tier (`package` access, Kotlin's
// @MerfolkInternal). Port changes line by line to HitTest.kt. Arithmetic and sqrt only
// (tools/check-float-ops.sh).

package enum HitTest {
    /// The id of the element at (`x`, `y`) in diagram points, or nil. `tolerance` is how far outside
    /// an element still counts, in diagram points (a view passes its touch slop divided by its zoom).
    ///
    /// Priority: a node, then an edge label, then an edge line, then a cluster. Within the first
    /// three the nearest wins (inside counts as nearer than on the outline). A node's own label box
    /// (only a pie section's legend row has one, drawn over the slices) is part of the node and comes
    /// first: a point inside one hits that node before any node shape. Among clusters, one the
    /// point is inside wins over one it is only near, and of those inside, the smallest (the innermost,
    /// since clusters nest and do not overlap otherwise); of those only near, the nearest. Ties go to
    /// the earlier element in the table.
    package static func hitTest(_ elements: [SceneElement], _ x: Double, _ y: Double, _ tolerance: Double) -> String? {
        let t = tolerance > 0.0 ? tolerance : 0.0
        var bestNode = -1
        var bestNodeDistance = 0.0
        for i in elements.indices {
            let element = elements[i]
            if element.kind != .node { continue }
            guard let box = element.labelBounds else { continue }
            let d = boxDistance(box, 0.0, x, y)
            if d <= 0.0 && (bestNode < 0 || d < bestNodeDistance) {
                bestNode = i
                bestNodeDistance = d
            }
        }
        if bestNode >= 0 { return elements[bestNode].id }
        for i in elements.indices {
            let element = elements[i]
            if element.kind != .node { continue }
            var d = distance(element.hitShape, x, y)
            if let box = element.labelBounds {
                let e = boxDistance(box, 0.0, x, y)
                if e < d { d = e }
            }
            if d <= t && (bestNode < 0 || d < bestNodeDistance) {
                bestNode = i
                bestNodeDistance = d
            }
        }
        if bestNode >= 0 { return elements[bestNode].id }
        var bestLabel = -1
        var bestLabelDistance = 0.0
        for i in elements.indices {
            guard let box = elements[i].labelBounds else { continue }
            let d = boxDistance(box, 0.0, x, y)
            if d <= t && (bestLabel < 0 || d < bestLabelDistance) {
                bestLabel = i
                bestLabelDistance = d
            }
        }
        if bestLabel >= 0 { return elements[bestLabel].id }
        var bestEdge = -1
        var bestEdgeDistance = 0.0
        for i in elements.indices {
            let element = elements[i]
            if element.kind != .edge { continue }
            let d = distance(element.hitShape, x, y)
            if d <= t && (bestEdge < 0 || d < bestEdgeDistance) {
                bestEdge = i
                bestEdgeDistance = d
            }
        }
        if bestEdge >= 0 { return elements[bestEdge].id }
        var bestCluster = -1
        var bestInside = false
        var bestClusterScore = 0.0
        for i in elements.indices {
            let element = elements[i]
            if element.kind != .cluster { continue }
            let d = distance(element.hitShape, x, y)
            if !(d <= t) { continue }
            let inside = d <= 0.0
            // Inside: the smaller area wins. Near: the smaller distance wins.
            let score = inside ? element.bounds.width * element.bounds.height : d
            if bestCluster < 0 || (inside && !bestInside) || (inside == bestInside && score < bestClusterScore) {
                bestCluster = i
                bestInside = inside
                bestClusterScore = score
            }
        }
        if bestCluster >= 0 { return elements[bestCluster].id }
        return nil
    }

    /// Signed distance from the point to the shape: negative inside, 0 on the outline.
    package static func distance(_ shape: HitShape, _ x: Double, _ y: Double) -> Double {
        switch shape {
        case .roundedRect(let s): boxDistance(s.box, s.cornerRadius, x, y)
        case .ellipse(let s): ellipseDistance(s, x, y)
        case .polygon(let s): polygonDistance(s.points, x, y)
        case .polyline(let s): polylineDistance(s.points, x, y) - s.halfWidth
        }
    }

    private static func boxDistance(_ box: Box, _ cornerRadius: Double, _ x: Double, _ y: Double) -> Double {
        let hw = box.width / 2.0
        let hh = box.height / 2.0
        let r = Outline.clampRadius(cornerRadius, hw, hh)
        // How far past the box inset by r (between its corners' centres) the point is across and down: the
        // centre's |x − cx| − (hw − r), from the sides themselves, so a point on a side is on it to the bit
        // (from the centre, rounding put a point on a label's left side 2e-14 outside).
        let left = box.x + r
        let right = box.x + box.width - r
        let top = box.y + r
        let bottom = box.y + box.height - r
        let qx = left - x > x - right ? left - x : x - right
        let qy = top - y > y - bottom ? top - y : y - bottom
        let ox = qx > 0.0 ? qx : 0.0
        let oy = qy > 0.0 ? qy : 0.0
        let outside = (ox * ox + oy * oy).squareRoot()
        var inside = qx > qy ? qx : qy
        if inside > 0.0 { inside = 0.0 }
        return outside + inside - r
    }

    /// Exact for circles; for other ellipses, a scaled estimate that is exact on the outline.
    private static func ellipseDistance(_ shape: HitShape.Ellipse, _ x: Double, _ y: Double) -> Double {
        let dx = x - shape.centerX
        let dy = y - shape.centerY
        if shape.radiusX == shape.radiusY { return (dx * dx + dy * dy).squareRoot() - shape.radiusX }
        if shape.radiusX <= 0.0 || shape.radiusY <= 0.0 { return (dx * dx + dy * dy).squareRoot() }
        let a = dx / shape.radiusX
        let b = dy / shape.radiusY
        let k = (a * a + b * b).squareRoot()
        let minRadius = shape.radiusX < shape.radiusY ? shape.radiusX : shape.radiusY
        return (k - 1.0) * minRadius
    }

    private static func polygonDistance(_ points: [Point], _ x: Double, _ y: Double) -> Double {
        if points.isEmpty { return Double.infinity }
        var inside = false
        var nearest = Double.infinity
        var j = points.count - 1
        for i in points.indices {
            let a = points[j]
            let b = points[i]
            if (b.y > y) != (a.y > y) {
                let crossX = b.x + (y - b.y) * (a.x - b.x) / (a.y - b.y)
                if x < crossX { inside = !inside }
            }
            let d = segmentDistance(a, b, x, y)
            if d < nearest { nearest = d }
            j = i
        }
        return inside ? -nearest : nearest
    }

    private static func polylineDistance(_ points: [Point], _ x: Double, _ y: Double) -> Double {
        if points.isEmpty { return Double.infinity }
        if points.count == 1 {
            let dx = x - points[0].x
            let dy = y - points[0].y
            return (dx * dx + dy * dy).squareRoot()
        }
        var nearest = Double.infinity
        for i in stride(from: 1, to: points.count, by: 1) {
            let d = segmentDistance(points[i - 1], points[i], x, y)
            if d < nearest { nearest = d }
        }
        return nearest
    }

    private static func segmentDistance(_ a: Point, _ b: Point, _ x: Double, _ y: Double) -> Double {
        let vx = b.x - a.x
        let vy = b.y - a.y
        let lengthSquared = vx * vx + vy * vy
        var t = 0.0
        if lengthSquared > 0.0 {
            t = ((x - a.x) * vx + (y - a.y) * vy) / lengthSquared
            if t < 0.0 { t = 0.0 }
            if t > 1.0 { t = 1.0 }
        }
        let px = a.x + vx * t - x
        let py = a.y + vy * t - y
        return (px * px + py * py).squareRoot()
    }
}
