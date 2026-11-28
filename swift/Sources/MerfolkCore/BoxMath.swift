// Box arithmetic that the scenes share: the bounds of a set of points and of two boxes, and a box
// moved, for the elements' bounds and hit areas. Internal. Port changes line by line to
// BoxMath.kt. Comparisons and arithmetic only (tools/check-float-ops.sh).
//
// The bounds compare with `<` and `>`, keeping the first value on a tie or a NaN, as the scenes that
// share them always have; the scenes that take min and max instead (their results differ for NaN
// and signed zeros) keep their own.

enum BoxMath {
    /// The smallest box around `points`, from the first point on; an empty box at 0, 0 for none.
    static func boundsOf(_ points: [Point]) -> Box {
        guard let first = points.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var minX = first.x
        var minY = first.y
        var maxX = first.x
        var maxY = first.y
        for p in points {
            if p.x < minX { minX = p.x }
            if p.y < minY { minY = p.y }
            if p.x > maxX { maxX = p.x }
            if p.y > maxY { maxY = p.y }
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /// `b` moved by `dx`, `dy`.
    static func moved(_ b: Box, _ dx: Double, _ dy: Double) -> Box { Box(b.x + dx, b.y + dy, b.width, b.height) }

    /// The smallest box around `a` and `b`.
    static func union(_ a: Box, _ b: Box) -> Box {
        let x0 = a.x < b.x ? a.x : b.x
        let y0 = a.y < b.y ? a.y : b.y
        let x1 = a.x + a.width > b.x + b.width ? a.x + a.width : b.x + b.width
        let y1 = a.y + a.height > b.y + b.height ? a.y + a.height : b.y + b.height
        return Box(x0, y0, x1 - x0, y1 - y0)
    }
}
