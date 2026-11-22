@_spi(Preview) @testable import MerfolkCore
import Testing

// The family scene helpers: markers placed as Mermaid places them, lines shortened for them, text
// placement. Same cases, in the same order, as kotlin/merfolk-core/src/test/.../SceneMarkersTest.kt.
struct SceneMarkersTests {
    private let line = ColorRef.token(Tokens.lineColor)
    private let bg = ColorRef.token(Tokens.background)

    private func point(_ op: DrawOp, _ i: Int) -> Point {
        guard case .path(let p) = op, i < p.commands.count else { return Point(.nan, .nan) }
        switch p.commands[i] {
        case .moveTo(let x, let y), .lineTo(let x, let y): return Point(x, y)
        case .cubicTo(_, _, _, _, let x, let y): return Point(x, y)
        case .close: return Point(.nan, .nan)
        }
    }

    private func near(_ expected: Double, _ actual: Double) -> Bool { abs(expected - actual) < 1e-9 }

    private func path(_ op: DrawOp) -> DrawOp.Path? {
        if case .path(let p) = op { return p }
        return nil
    }

    private func ellipse(_ op: DrawOp) -> DrawOp.Ellipse? {
        if case .ellipse(let e) = op { return e }
        return nil
    }

    @Test func extensionTouchesTheTargetAndTheLineStopsAtItsBase() throws {
        // Going right into (100, 50): Mermaid shortens the line 17.25, and the open triangle's tip
        // lands 0.25 short of the end.
        let m = SceneMarkers.place(.extension, 100, 50, 1, 0, line: line, background: bg)
        #expect(near(82.75, m.lineEnd.x))
        #expect(near(50, m.lineEnd.y))
        #expect(m.ops.count == 1)
        let p = try #require(path(m.ops[0]))
        #expect(p.fill == bg)
        #expect(p.stroke?.color == line)
        #expect(near(82.75, point(m.ops[0], 0).x))
        #expect(near(44, point(m.ops[0], 0).y))
        #expect(near(99.75, point(m.ops[0], 2).x))
        #expect(near(50, point(m.ops[0], 2).y))
    }

    @Test func pointIsScaledByItsViewBoxAndRotatedWithTheLine() throws {
        // Going down into (10, 20): offset 4, scale 0.8; the tip is on the end point.
        let m = SceneMarkers.place(.point, 10, 20, 0, 1, line: line, background: bg)
        #expect(near(10, m.lineEnd.x))
        #expect(near(16, m.lineEnd.y))
        #expect(m.ops.count == 1)
        #expect(near(14, point(m.ops[0], 0).x))
        #expect(near(12, point(m.ops[0], 0).y))
        #expect(near(10, point(m.ops[0], 1).x))
        #expect(near(20, point(m.ops[0], 1).y))
        #expect(try #require(path(m.ops[0])).fill == line)
    }

    @Test func crowsFeetAreCubicsAndCirclesAreOpen() throws {
        let m = SceneMarkers.place(.erZeroOrMore, 0, 0, 1, 0, line: line, background: bg)
        #expect(m.ops.count == 2)
        let circle = try #require(ellipse(m.ops[0]))
        // circle (9, 18) r 6 with ref (39, 18): its centre 30 back from the end.
        #expect(near(-30, circle.centerX))
        #expect(near(0, circle.centerY))
        #expect(near(6, circle.radiusX))
        #expect(circle.fill == bg)
        let foot = try #require(path(m.ops[1]))
        if case .cubicTo = foot.commands[1] {} else { Issue.record("expected a cubic") }
        #expect(foot.fill == nil)
        // The foot's toes meet at (57, 18) − (39, 18): 18 past the end, where the lines spread.
        #expect(near(18, point(m.ops[1], 1).x))
    }

    @Test func strokeWidthMarkersScaleWithTheLine() {
        let thin = SceneMarkers.place(.sequenceAsync, 0, 0, 1, 0, line: line, background: bg, lineWidth: 1)
        let thick = SceneMarkers.place(.sequenceAsync, 0, 0, 1, 0, line: line, background: bg, lineWidth: 2)
        #expect(near(2 * point(thin.ops[0], 1).y, point(thick.ops[0], 1).y))
        // A marker in user units does not.
        let a = SceneMarkers.place(.sequenceArrow, 0, 0, 1, 0, line: line, background: bg, lineWidth: 2)
        let b = SceneMarkers.place(.sequenceArrow, 0, 0, 1, 0, line: line, background: bg, lineWidth: 1)
        #expect(near(point(b.ops[0], 1).y, point(a.ops[0], 1).y))
    }

    @Test func everyKindDrawsSomething() {
        for kind in MarkerKind.allCases {
            let m = SceneMarkers.place(kind, 50, 50, 0, -1, line: line, background: bg)
            #expect(!m.ops.isEmpty, "\(kind)")
            #expect(!m.points.isEmpty, "\(kind)")
            for pt in m.points { #expect(pt.x.isFinite && pt.y.isFinite, "\(kind)") }
        }
    }

    @Test func linesAreShortenedForTheirMarkersAndKeepTheirDash() throws {
        var bounds: [Point] = []
        let dashed = Stroke(line, 1, [3, 3])
        let ops = SceneMarkers.line(
            [Point(0, 0), Point(100, 0)], dashed, start: .composition, end: .extension, background: bg, bounds: &bounds
        )
        #expect(ops.count == 3)
        let p = try #require(path(ops[0]))
        #expect(p.stroke?.dash == [3, 3])
        #expect(near(17.25, point(ops[0], 0).x))
        #expect(near(82.75, point(ops[0], 1).x))
        // The markers are solid.
        #expect(try #require(path(ops[1])).stroke?.dash == [])
        #expect(try #require(path(ops[2])).stroke?.dash == [])
        // The start diamond touches (0, 0): its far point is at 0.25.
        #expect(near(0.25, point(ops[1], 0).x))
        #expect(bounds.count > 4)
    }

    @Test func stateStartAndEnd() throws {
        let start = try #require(ellipse(SceneMarkers.stateStart(10, 10, fill: line)))
        #expect(near(7, start.radiusX))
        let end = SceneMarkers.stateEnd(10, 10, ring: line, dot: line, inside: bg)
        #expect(near(7, try #require(ellipse(end[0])).radiusX))
        #expect(near(2.5, try #require(ellipse(end[1])).radiusX))
    }

    @Test func textIsPlacedByAlignmentAndSitsOnItsPatch() throws {
        let request = TextRequest("ab\nabcd", size: 14)
        let measured = try #require(TestTextMeasurer().measure([request]).first)
        let left = SceneText.placed(request, measured, left: 10, top: 20, width: 100, align: .left, color: line)
        #expect(near(10, left.lines[0].x))
        #expect(near(10, left.lines[1].x))
        #expect(near(100, left.box.width))
        let right = SceneText.placed(request, measured, left: 10, top: 20, width: 100, align: .right, color: line)
        #expect(near(110 - measured.lines[0].width, right.lines[0].x))
        let centered = SceneText.centered(request, measured, centerX: 50, centerY: 50, color: line)
        #expect(near(50 - measured.width / 2, centered.box.x))
        let patched = SceneText.withBackground(centered, fill: bg, paddingX: 4, paddingY: 2)
        guard case .rect(let rect) = patched[0] else {
            Issue.record("expected a patch")
            return
        }
        #expect(near(centered.box.x - 4, rect.x))
        #expect(near(centered.box.height + 4, rect.height))
        #expect(SceneText.withBackground(centered, fill: nil, paddingX: 4, paddingY: 2).count == 1)
    }
}
