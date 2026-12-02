import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Helpers for the invariant tests: one source run through the pipeline (cached), and the geometry
// the checks share. Ported line by line from kotlin/merfolk-core/src/test/.../invariants/InvariantChecks.kt.

/// One generated source and what the pipeline makes of it, each stage built once on first use.
final class InvariantCase: CustomStringConvertible {
    let family: InvariantFamily
    let index: Int
    let source: String

    init(_ family: InvariantFamily, _ index: Int, _ source: String) {
        self.family = family
        self.index = index
        self.source = source
    }

    lazy var parse: ParseResult = Merfolk().parse(source, mode: .lenient)

    var model: DiagramModel? { parse.model }

    lazy var authoredResult: SceneResult = scene()

    /// The scene as authored; nil (and a failure in the scene check) when there is none.
    var authored: Scene? { authoredResult.scene }

    /// Fitted to a phone: the adaptive planner for a 358-point content width.
    lazy var phoneResult: SceneResult = scene(InvariantCase.phone, .adaptive)

    func scene(
        _ viewport: Viewport = .unbounded,
        _ policy: LayoutPolicy = .asAuthored,
        prior: AdaptationDecision? = nil,
        theme: Theme = .neoLite,
        merfolk: Merfolk = Merfolk()
    ) -> SceneResult {
        guard let m = model else { return SceneResult(nil, parse.diagnostics) }
        return merfolk.scene(m, TestTextMeasurer(), theme, viewport: viewport, policy: policy, prior: prior)
    }

    /// A short name for failure messages: the family, the index and the source.
    func describe() -> String {
        let offset = InvariantSources.offset
        return "\(family.name) #\(index)" + (offset != 0 ? " (MERFOLK_INVARIANT_OFFSET=\(offset))" : "") + ":\n\(source)"
    }

    var description: String { "\(family.name) #\(index)" }

    /// A phone's content width, as the fuzzers and the phone-fit fixtures use.
    static let phone = Viewport(WidthClass.of(358.0))
}

/// Collects failures, so one test reports every broken case at once (up to a cap).
final class Failures {
    let what: String
    private var messages: [String] = []
    private(set) var count = 0

    /// Put before each message: what the case was checked under (the phone-fit invariants' width).
    var context = ""

    init(_ what: String) { self.what = what }

    func add(_ c: InvariantCase, _ message: String) {
        count += 1
        if messages.count < Failures.maxMessages {
            messages.append(context + message + "\n  in " + c.describe().replacingOccurrences(of: "\n", with: "\n    "))
        }
    }

    func check(_ c: InvariantCase, _ ok: Bool, _ message: @autoclosure () -> String) {
        if !ok { add(c, message()) }
    }

    /// How many failures a test lists: 12, or the `MERFOLK_INVARIANT_MESSAGES` environment variable.
    private static let maxMessages: Int = Int(ProcessInfo.processInfo.environment["MERFOLK_INVARIANT_MESSAGES"] ?? "") ?? 12

    func assertNone(sourceLocation: SourceLocation = #_sourceLocation) {
        if count == 0 { return }
        let text = "\(what): \(count) failure(s); the first \(messages.count):\n\n" + messages.joined(separator: "\n\n")
        Issue.record(Comment(rawValue: text), sourceLocation: sourceLocation)
    }
}

enum InvariantChecks {
    static let eps = 1e-6

    /// Every op of the scene, groups opened, the sticky header's and column's too.
    static func allOps(_ scene: Scene) -> [DrawOp] {
        var out: [DrawOp] = []
        func walk(_ op: DrawOp) {
            out.append(op)
            if case .group(let g) = op { for child in g.ops { walk(child) } }
        }
        for op in scene.ops { walk(op) }
        if let h = scene.stickyHeader { for op in h.ops { walk(op) } }
        if let c = scene.stickyColumn {
            for op in c.ops { walk(op) }
            for op in c.corner { walk(op) }
        }
        return out
    }

    /// Every number an op draws with, named for the message.
    static func numbers(_ op: DrawOp, _ out: (Double, String) -> Void) {
        func stroke(_ s: Stroke?) {
            guard let s else { return }
            out(s.width, "stroke width")
            for d in s.dash { out(d, "dash") }
            guard let g = s.gradient else { return }
            out(g.x1, "gradient"); out(g.y1, "gradient"); out(g.x2, "gradient"); out(g.y2, "gradient")
        }
        switch op {
        case .group:
            break
        case .path(let p):
            for c in p.commands {
                switch c {
                case .moveTo(let x, let y): out(x, "path x"); out(y, "path y")
                case .lineTo(let x, let y): out(x, "path x"); out(y, "path y")
                case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                    out(x1, "path x"); out(y1, "path y"); out(x2, "path x"); out(y2, "path y"); out(x, "path x"); out(y, "path y")
                case .close: break
                }
            }
            stroke(p.stroke)
        case .rect(let r):
            out(r.x, "rect x"); out(r.y, "rect y"); out(r.width, "rect width"); out(r.height, "rect height"); out(r.cornerRadius, "rect radius")
            stroke(r.stroke)
        case .ellipse(let e):
            out(e.centerX, "ellipse x"); out(e.centerY, "ellipse y"); out(e.radiusX, "ellipse rx"); out(e.radiusY, "ellipse ry")
            stroke(e.stroke)
        case .text(let t):
            out(t.size, "text size")
            box(t.box, "text box", out)
            for line in t.lines { out(line.x, "line x"); out(line.baseline, "line baseline"); out(line.width, "line width") }
            if let r = t.rotation { out(r.degrees, "rotation"); out(r.pivotX, "pivot x"); out(r.pivotY, "pivot y") }
        }
    }

    static func box(_ b: Box, _ what: String, _ out: (Double, String) -> Void) {
        out(b.x, "\(what) x"); out(b.y, "\(what) y"); out(b.width, "\(what) width"); out(b.height, "\(what) height")
    }

    static func hitShapeNumbers(_ h: HitShape, _ out: (Double, String) -> Void) {
        switch h {
        case .roundedRect(let r): box(r.box, "hit box", out); out(r.cornerRadius, "hit radius")
        case .ellipse(let e): out(e.centerX, "hit x"); out(e.centerY, "hit y"); out(e.radiusX, "hit rx"); out(e.radiusY, "hit ry")
        case .polygon(let p): for q in p.points { out(q.x, "hit x"); out(q.y, "hit y") }
        case .polyline(let l):
            for q in l.points { out(q.x, "hit x"); out(q.y, "hit y") }
            out(l.halfWidth, "hit half width")
        }
    }

    /// The colour references of an op.
    static func colors(_ op: DrawOp) -> [ColorRef] {
        var out: [ColorRef] = []
        func stroke(_ s: Stroke?) {
            guard let s else { return }
            out.append(s.color)
            if let g = s.gradient { out.append(g.from); out.append(g.to) }
        }
        switch op {
        case .group: break
        case .path(let p): if let f = p.fill { out.append(f) }; stroke(p.stroke)
        case .rect(let r): if let f = r.fill { out.append(f) }; stroke(r.stroke)
        case .ellipse(let e): if let f = e.fill { out.append(f) }; stroke(e.stroke)
        case .text(let t): out.append(t.color)
        }
        return out
    }

    /// The scene's JSON without its palettes: what a theme's colours must not change.
    static func geometryJson(_ scene: Scene) throws -> String {
        guard case .object(var members) = try SceneJson.scene(scene) else { return "" }
        members["palettes"] = nil
        return Json.write(.object(members))
    }

    static func sceneJson(_ scene: Scene) throws -> String { Json.write(try SceneJson.scene(scene)) }

    /// A point inside `shape` (on the line, for a polyline): a box's or an ellipse's centre, a polygon's
    /// vertex centroid or the centroid of a triangle of its fan that is inside, a polyline's longest
    /// segment's middle. Nil when none of those is inside (a degenerate shape).
    static func interiorPoint(_ shape: HitShape) -> Point? {
        switch shape {
        case .roundedRect(let r):
            return Point(r.box.x + r.box.width / 2.0, r.box.y + r.box.height / 2.0)
        case .ellipse(let e):
            return Point(e.centerX, e.centerY)
        case .polygon(let p):
            let pts = p.points
            if pts.count < 3 { return nil }
            var sx = 0.0
            var sy = 0.0
            for q in pts { sx += q.x; sy += q.y }
            let c = Point(sx / Double(pts.count), sy / Double(pts.count))
            if HitTest.distance(shape, c.x, c.y) < 0.0 { return c }
            for i in 1..<(pts.count - 1) {
                let t = Point((pts[0].x + pts[i].x + pts[i + 1].x) / 3.0, (pts[0].y + pts[i].y + pts[i + 1].y) / 3.0)
                if HitTest.distance(shape, t.x, t.y) < 0.0 { return t }
            }
            return nil
        case .polyline(let l):
            let pts = l.points
            if pts.isEmpty { return nil }
            if pts.count == 1 { return pts[0] }
            var best = 0
            var bestLength = -1.0
            for i in 1..<pts.count {
                let dx = pts[i].x - pts[i - 1].x
                let dy = pts[i].y - pts[i - 1].y
                let len = dx * dx + dy * dy
                if len > bestLength {
                    bestLength = len
                    best = i
                }
            }
            return Point((pts[best - 1].x + pts[best].x) / 2.0, (pts[best - 1].y + pts[best].y) / 2.0)
        }
    }

    /// Where `el` stands in hit testing's priority at (`x`, `y`), 0 first: a node; an element whose
    /// label box holds the point, as hit testing decides it (at a distance of 0 or less: a point an ulp
    /// outside, as a line's middle can be at a label starting on the line, is not in it); an edge; a cluster.
    static func tier(_ el: SceneElement, _ x: Double, _ y: Double) -> Int {
        if el.kind == .node { return 0 }
        if let label = el.labelBounds, HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), x, y) <= 0.0 { return 1 }
        return el.kind == .edge ? 2 : 3
    }

    /// How far (`x`, `y`) is from `el` as hit testing measures it (negative inside).
    static func hitDistance(_ el: SceneElement, _ x: Double, _ y: Double) -> Double {
        var d = HitTest.distance(el.hitShape, x, y)
        if let label = el.labelBounds, el.kind == .node {
            let e = HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), x, y)
            if e < d { d = e }
        }
        return d
    }

    /// How far (`x`, `y`) is from `el` as hit testing compares elements of `tier`: a node's shape or own label, a label box, an edge's line.
    static func tierDistance(_ el: SceneElement, _ tier: Int, _ x: Double, _ y: Double) -> Double {
        switch tier {
        case 0: return hitDistance(el, x, y)
        case 1:
            guard let label = el.labelBounds else { return .infinity }
            return HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), x, y)
        default: return HitTest.distance(el.hitShape, x, y)
        }
    }

    /// Do the interiors of `a` and `b` overlap (by more than `eps`)?
    static func overlap(_ a: Box, _ b: Box, _ eps: Double = InvariantChecks.eps) -> Bool {
        a.x + a.width > b.x + eps && b.x + b.width > a.x + eps && a.y + a.height > b.y + eps && b.y + b.height > a.y + eps
    }

    static func contains(_ outer: Box, _ inner: Box, _ eps: Double = InvariantChecks.eps) -> Bool {
        inner.x >= outer.x - eps && inner.y >= outer.y - eps &&
            inner.x + inner.width <= outer.x + outer.width + eps && inner.y + inner.height <= outer.y + outer.height + eps
    }

    static func center(_ b: Box) -> Point { Point(b.x + b.width / 2.0, b.y + b.height / 2.0) }

    /// The box around `shape` (around a polyline's points, not its width).
    static func shapeBounds(_ shape: HitShape) -> Box {
        switch shape {
        case .roundedRect(let r): return r.box
        case .ellipse(let e): return Box(e.centerX - e.radiusX, e.centerY - e.radiusY, 2.0 * e.radiusX, 2.0 * e.radiusY)
        case .polygon(let p): return pointsBounds(p.points)
        case .polyline(let l): return pointsBounds(l.points)
        }
    }

    static func pointsBounds(_ points: [Point]) -> Box {
        guard let first = points.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var x0 = first.x
        var y0 = first.y
        var x1 = x0
        var y1 = y0
        for p in points {
            if p.x < x0 { x0 = p.x }
            if p.y < y0 { y0 = p.y }
            if p.x > x1 { x1 = p.x }
            if p.y > y1 { y1 = p.y }
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /// The end points of an edge's hit polyline, or nil when it has fewer than two points.
    static func ends(_ el: SceneElement) -> (Point, Point)? {
        guard case .polyline(let line) = el.hitShape, line.points.count >= 2 else { return nil }
        return (line.points[0], line.points[line.points.count - 1])
    }

    /// How far `p` is from `el`'s outline: its hit shape's, or its bounds' when that is nearer.
    static func outlineDistance(_ el: SceneElement, _ p: Point) -> Double {
        let a = abs(HitTest.distance(el.hitShape, p.x, p.y))
        let b = abs(HitTest.distance(.roundedRect(HitShape.RoundedRect(el.bounds, 0.0)), p.x, p.y))
        return a < b ? a : b
    }

    /// How far `p` is from the nearest outline among `ops`: a rect's, an ellipse's, a path's (its
    /// curves flattened to 16 segments each); infinity when `ops` draw no shape.
    static func drawnOutlineDistance(_ ops: [DrawOp], _ p: Point) -> Double {
        var best = Double.infinity
        for op in ops {
            let d: Double
            switch op {
            case .rect(let r): d = abs(HitTest.distance(.roundedRect(HitShape.RoundedRect(Box(r.x, r.y, r.width, r.height), r.cornerRadius)), p.x, p.y))
            case .ellipse(let e): d = abs(HitTest.distance(.ellipse(HitShape.Ellipse(e.centerX, e.centerY, e.radiusX, e.radiusY)), p.x, p.y))
            case .path(let path): d = pathDistance(path.commands, p)
            default: d = .infinity
            }
            if d < best { best = d }
        }
        return best
    }

    private static func pathDistance(_ commands: [PathCommand], _ p: Point) -> Double {
        var best = Double.infinity
        var line: [Point] = []
        var start: Point? = nil
        func flush() {
            if line.count >= 2 { best = min(best, HitTest.distance(.polyline(HitShape.Polyline(line, 0.0)), p.x, p.y)) }
            line.removeAll()
        }
        for c in commands {
            switch c {
            case .moveTo(let x, let y):
                flush()
                start = Point(x, y)
                line.append(Point(x, y))
            case .lineTo(let x, let y):
                line.append(Point(x, y))
            case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                let a = line.last ?? Point(x1, y1)
                for i in 1...16 {
                    let t = Double(i) / 16.0
                    let u = 1.0 - t
                    let px = u * u * u * a.x + 3.0 * u * u * t * x1 + 3.0 * u * t * t * x2 + t * t * t * x
                    let py = u * u * u * a.y + 3.0 * u * u * t * y1 + 3.0 * u * t * t * y2 + t * t * t * y
                    line.append(Point(px, py))
                }
            case .close:
                if let s = start { line.append(s) }
                flush()
                if let s = start { line.append(s) }
            }
        }
        flush()
        return best
    }

    /// Diagnostics that are errors.
    static func errors(_ result: ParseResult) -> [Diagnostic] { result.diagnostics.filter { $0.severity == .error } }
}
