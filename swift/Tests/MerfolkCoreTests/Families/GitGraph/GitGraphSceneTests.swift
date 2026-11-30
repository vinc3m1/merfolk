import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/gitgraph/GitGraphSceneTest.kt.
// The git graph scene's turn across renders (FlipPolicy.swift).
struct GitGraphSceneTests {
    private struct Failure: Error {}

    private let graph = "gitGraph\n  commit id: \"init\"\n  commit id: \"setup\" tag: \"v0.1\"\n  branch develop\n  checkout develop\n"
        + "  commit id: \"feat-a\"\n  commit id: \"feat-b\"\n  checkout main\n  merge develop tag: \"v1.0\"\n  branch hotfix\n"
        + "  commit id: \"fix\"\n  checkout main\n  merge hotfix id: \"release\" tag: \"v1.0.1\"\n  checkout develop\n  commit id: \"feat-c\"\n"

    private func flipped(_ width: Double, _ prior: AdaptationDecision? = nil, streaming: Bool = false) throws -> Bool {
        let merfolk = Merfolk()
        guard let model = merfolk.parse(graph).model else { throw Failure() }
        let viewport = Viewport(WidthClass.of(width), streaming: streaming)
        guard let scene = merfolk.scene(model, TestTextMeasurer(), viewport: viewport, policy: .adaptive, prior: prior).scene else { throw Failure() }
        return scene.report.decision.flipped
    }

    @Test func aGraphTurnedOnAPhoneTurnsBackWhenWidened() throws {
        #expect(try flipped(320.0))
        #expect(!(try flipped(800.0)))
        // It stayed turned when widened, when the narrower of the two was kept.
        #expect(!(try flipped(800.0, .flippedDecision)))
        #expect(try flipped(320.0, AdaptationDecision.none))
        // While streaming the turn holds.
        #expect(try flipped(800.0, .flippedDecision, streaming: true))
    }
}
