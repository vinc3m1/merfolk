import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/state/StateSceneTest.kt.
// The state scene's turn across renders (FlipPolicy.swift).
struct StateSceneTests {
    private struct Failure: Error {}

    private let chain = "stateDiagram-v2\n  direction LR\n  [*] --> Draft\n  Draft --> Review\n  Review --> Approved\n"
        + "  Approved --> Published\n  Published --> Archived\n  Archived --> [*]\n"

    private func flipped(_ width: Double, _ prior: AdaptationDecision? = nil, streaming: Bool = false) throws -> Bool {
        let merfolk = Merfolk()
        guard let model = merfolk.parse(chain).model else { throw Failure() }
        let viewport = Viewport(WidthClass.of(width), streaming: streaming)
        guard let scene = merfolk.scene(model, TestTextMeasurer(), viewport: viewport, policy: .adaptive, prior: prior).scene else { throw Failure() }
        return scene.report.decision.flipped
    }

    @Test func aChainTurnedOnAPhoneTurnsBackWhenWidened() throws {
        #expect(try flipped(320.0))
        #expect(!(try flipped(800.0)))
        // It stayed turned at 800, where it fits across, when the narrower of the two was kept.
        #expect(!(try flipped(800.0, .flippedDecision)))
        #expect(try flipped(320.0, AdaptationDecision.none))
        // While streaming the turn holds.
        #expect(try flipped(800.0, .flippedDecision, streaming: true))
    }
}
