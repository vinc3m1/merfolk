// The scene ops the diagram families draw with (SceneMarkers, SceneText) with CoreGraphics: filled
// and open markers over their lines, a dashed line, state start and end circles, text on a patch.
// Drawn at 4 px per point and sampled at diagram points, the same cases and points as
// kotlin/merfolk-android/src/androidTest/.../SceneMarkersRenderTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

@MainActor
struct SceneMarkersRenderTests {
    private let ink = Rgba(0x20, 0x20, 0x20, 0xff)
    private let red = Rgba(0xff, 0x00, 0x00, 0xff)

    private func scene() -> Scene {
        let line = ColorRef.literal(ink)
        let bg = ColorRef.token(Tokens.background)
        var ops: [DrawOp] = []
        var bounds: [Point] = []
        let thin = Stroke(line, 1, [])
        // A filled diamond, an open diamond and an open triangle, each at the end of a line going right.
        ops += SceneMarkers.line([Point(10, 20), Point(110, 20)], thin, start: nil, end: .composition, background: bg, bounds: &bounds)
        ops += SceneMarkers.line([Point(10, 50), Point(110, 50)], thin, start: nil, end: .aggregation, background: bg, bounds: &bounds)
        ops += SceneMarkers.line([Point(10, 80), Point(110, 80)], thin, start: nil, end: .extension, background: bg, bounds: &bounds)
        // A dashed line, 6 on and 6 off from its start.
        ops += SceneMarkers.line([Point(10, 110), Point(110, 110)], Stroke(line, 2, [6, 6]), start: nil, end: nil, background: bg, bounds: &bounds)
        // A crow's foot with an open circle: the line runs under the circle, which hides it.
        ops += SceneMarkers.line([Point(10, 150), Point(110, 150)], thin, start: nil, end: .erZeroOrMore, background: bg, bounds: &bounds)
        ops.append(SceneMarkers.stateStart(20, 190, fill: line))
        ops += SceneMarkers.stateEnd(60, 190, ring: line, dot: line, inside: bg)
        let request = TextRequest("Hi", size: 14)
        let measured = TestSupport.measurer.measure([request])[0]
        let text = SceneText.placed(request, measured, left: 20, top: 220, width: measured.width, align: .center, color: line)
        ops += SceneText.withBackground(text, fill: .literal(red), paddingX: 6, paddingY: 6)
        return Scene(
            130, 260, Theme.neoLite.light, Theme.neoLite.dark, [.group(DrawOp.Group("edge:markers", ops))], [], AdaptationReport([], false)
        )
    }

    private func at(_ pixels: Pixels, _ x: Double, _ y: Double) -> (Int, Int, Int) { pixels.at(Int(x * 4), Int(y * 4)) }

    private func check(_ expected: Rgba?, _ actual: (Int, Int, Int), _ tolerance: Int, _ what: String) {
        #expect(near(rgb(expected), actual, tolerance), "\(what): expected \(rgb(expected)), got \(actual)")
    }

    @Test func markersLinesAndPatchesDrawAsTheirOpsSay() throws {
        let d = MermaidDiagram(scene(), [])
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false, scale: 4)))
        let background = Theme.neoLite.light.color(Tokens.background)
        // The filled diamond (92.75 to 109.75 across, ±6 high): its middle is the line colour.
        check(ink, at(pixels, 101.25, 20), 40, "filled diamond")
        // The open diamond: the background inside, the line colour on its outline, the line up to it.
        check(background, at(pixels, 101.25, 50), 12, "open diamond inside")
        check(ink, at(pixels, 96.9, 46.95), 90, "open diamond outline")
        check(ink, at(pixels, 80, 50), 60, "line before the open diamond")
        // The open triangle: the background inside, where the line would be if it ran on.
        check(background, at(pixels, 97, 80), 12, "open triangle inside")
        check(ink, at(pixels, 80, 80), 60, "line before the triangle")
        // The dashed line: on at 13, off at 19.
        check(ink, at(pixels, 13, 110), 40, "dash")
        check(background, at(pixels, 19, 110), 12, "gap")
        // The crow's foot's open circle (centre 80, radius 6) hides the line through it.
        check(background, at(pixels, 80, 150), 12, "open circle inside")
        check(ink, at(pixels, 80, 144), 90, "open circle outline")
        check(ink, at(pixels, 60, 150), 60, "line before the circle")
        // The start state is a filled circle; the end state a dot in a ring with the background between.
        check(ink, at(pixels, 20, 190), 40, "start state")
        check(ink, at(pixels, 60, 190), 40, "end state dot")
        check(background, at(pixels, 65, 190), 20, "end state between dot and ring")
        check(ink, at(pixels, 67, 190), 90, "end state ring")
        // The text's patch, 6 points round its box, away from the glyphs.
        check(red, at(pixels, 16, 216), 12, "text patch")
    }
}
#endif
