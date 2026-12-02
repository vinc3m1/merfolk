package com.makeramen.merfolk.core

import kotlin.math.sqrt

// Hit testing over the element table: a pure function, internal tier. Port changes line by line to
// HitTest.swift. Arithmetic and sqrt only (tools/check-float-ops.sh).

@MerfolkInternal
public object HitTest {
    /**
     * The id of the element at ([x], [y]) in diagram points, or null. [tolerance] is how far outside
     * an element still counts, in diagram points (a view passes its touch slop divided by its zoom).
     *
     * Priority: a node, then an edge label, then an edge line, then a cluster. Within the first
     * three the nearest wins (inside counts as nearer than on the outline). A node's own label box
     * (only a pie section's legend row has one, drawn over the slices) is part of the node and comes
     * first: a point inside one hits that node before any node shape. Among clusters, one the
     * point is inside wins over one it is only near, and of those inside, the smallest (the innermost,
     * since clusters nest and do not overlap otherwise); of those only near, the nearest. Ties go to
     * the earlier element in the table.
     */
    public fun hitTest(elements: List<SceneElement>, x: Double, y: Double, tolerance: Double): String? {
        val t = if (tolerance > 0.0) tolerance else 0.0
        var bestNode = -1
        var bestNodeDistance = 0.0
        for (i in elements.indices) {
            val element = elements[i]
            if (element.kind != ElementKind.NODE) continue
            val box = element.labelBounds ?: continue
            val d = boxDistance(box, 0.0, x, y)
            if (d <= 0.0 && (bestNode < 0 || d < bestNodeDistance)) {
                bestNode = i
                bestNodeDistance = d
            }
        }
        if (bestNode >= 0) return elements[bestNode].id
        for (i in elements.indices) {
            val element = elements[i]
            if (element.kind != ElementKind.NODE) continue
            var d = distance(element.hitShape, x, y)
            val box = element.labelBounds
            if (box != null) {
                val e = boxDistance(box, 0.0, x, y)
                if (e < d) d = e
            }
            if (d <= t && (bestNode < 0 || d < bestNodeDistance)) {
                bestNode = i
                bestNodeDistance = d
            }
        }
        if (bestNode >= 0) return elements[bestNode].id
        var bestLabel = -1
        var bestLabelDistance = 0.0
        for (i in elements.indices) {
            val box = elements[i].labelBounds ?: continue
            val d = boxDistance(box, 0.0, x, y)
            if (d <= t && (bestLabel < 0 || d < bestLabelDistance)) {
                bestLabel = i
                bestLabelDistance = d
            }
        }
        if (bestLabel >= 0) return elements[bestLabel].id
        var bestEdge = -1
        var bestEdgeDistance = 0.0
        for (i in elements.indices) {
            val element = elements[i]
            if (element.kind != ElementKind.EDGE) continue
            val d = distance(element.hitShape, x, y)
            if (d <= t && (bestEdge < 0 || d < bestEdgeDistance)) {
                bestEdge = i
                bestEdgeDistance = d
            }
        }
        if (bestEdge >= 0) return elements[bestEdge].id
        var bestCluster = -1
        var bestInside = false
        var bestClusterScore = 0.0
        for (i in elements.indices) {
            val element = elements[i]
            if (element.kind != ElementKind.CLUSTER) continue
            val d = distance(element.hitShape, x, y)
            if (!(d <= t)) continue
            val inside = d <= 0.0
            // Inside: the smaller area wins. Near: the smaller distance wins.
            val score = if (inside) element.bounds.width * element.bounds.height else d
            if (bestCluster < 0 || (inside && !bestInside) || (inside == bestInside && score < bestClusterScore)) {
                bestCluster = i
                bestInside = inside
                bestClusterScore = score
            }
        }
        if (bestCluster >= 0) return elements[bestCluster].id
        return null
    }

    /** Signed distance from the point to the shape: negative inside, 0 on the outline. */
    public fun distance(shape: HitShape, x: Double, y: Double): Double = when (shape) {
        is HitShape.RoundedRect -> boxDistance(shape.box, shape.cornerRadius, x, y)
        is HitShape.Ellipse -> ellipseDistance(shape, x, y)
        is HitShape.Polygon -> polygonDistance(shape.points, x, y)
        is HitShape.Polyline -> polylineDistance(shape.points, x, y) - shape.halfWidth
    }

    private fun boxDistance(box: Box, cornerRadius: Double, x: Double, y: Double): Double {
        val hw = box.width / 2.0
        val hh = box.height / 2.0
        val r = Outline.clampRadius(cornerRadius, hw, hh)
        // How far past the box inset by r (between its corners' centres) the point is across and down: the
        // centre's |x − cx| − (hw − r), from the sides themselves, so a point on a side is on it to the bit
        // (from the centre, rounding put a point on a label's left side 2e-14 outside).
        val left = box.x + r
        val right = box.x + box.width - r
        val top = box.y + r
        val bottom = box.y + box.height - r
        val qx = if (left - x > x - right) left - x else x - right
        val qy = if (top - y > y - bottom) top - y else y - bottom
        val ox = if (qx > 0.0) qx else 0.0
        val oy = if (qy > 0.0) qy else 0.0
        val outside = sqrt(ox * ox + oy * oy)
        var inside = if (qx > qy) qx else qy
        if (inside > 0.0) inside = 0.0
        return outside + inside - r
    }

    /** Exact for circles; for other ellipses, a scaled estimate that is exact on the outline. */
    private fun ellipseDistance(shape: HitShape.Ellipse, x: Double, y: Double): Double {
        val dx = x - shape.centerX
        val dy = y - shape.centerY
        if (shape.radiusX == shape.radiusY) return sqrt(dx * dx + dy * dy) - shape.radiusX
        if (shape.radiusX <= 0.0 || shape.radiusY <= 0.0) return sqrt(dx * dx + dy * dy)
        val a = dx / shape.radiusX
        val b = dy / shape.radiusY
        val k = sqrt(a * a + b * b)
        val minRadius = if (shape.radiusX < shape.radiusY) shape.radiusX else shape.radiusY
        return (k - 1.0) * minRadius
    }

    private fun polygonDistance(points: List<Point>, x: Double, y: Double): Double {
        if (points.isEmpty()) return Double.POSITIVE_INFINITY
        var inside = false
        var nearest = Double.POSITIVE_INFINITY
        var j = points.size - 1
        for (i in points.indices) {
            val a = points[j]
            val b = points[i]
            if ((b.y > y) != (a.y > y)) {
                val crossX = b.x + (y - b.y) * (a.x - b.x) / (a.y - b.y)
                if (x < crossX) inside = !inside
            }
            val d = segmentDistance(a, b, x, y)
            if (d < nearest) nearest = d
            j = i
        }
        return if (inside) -nearest else nearest
    }

    private fun polylineDistance(points: List<Point>, x: Double, y: Double): Double {
        if (points.isEmpty()) return Double.POSITIVE_INFINITY
        if (points.size == 1) {
            val dx = x - points[0].x
            val dy = y - points[0].y
            return sqrt(dx * dx + dy * dy)
        }
        var nearest = Double.POSITIVE_INFINITY
        for (i in 1 until points.size) {
            val d = segmentDistance(points[i - 1], points[i], x, y)
            if (d < nearest) nearest = d
        }
        return nearest
    }

    private fun segmentDistance(a: Point, b: Point, x: Double, y: Double): Double {
        val vx = b.x - a.x
        val vy = b.y - a.y
        val lengthSquared = vx * vx + vy * vy
        var t = 0.0
        if (lengthSquared > 0.0) {
            t = ((x - a.x) * vx + (y - a.y) * vy) / lengthSquared
            if (t < 0.0) t = 0.0
            if (t > 1.0) t = 1.0
        }
        val px = a.x + vx * t - x
        val py = a.y + vy * t - y
        return sqrt(px * px + py * py)
    }
}
