import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/requirement/RequirementSceneTest.kt.
// The requirement scene's turn across renders (FlipPolicy.swift).
struct RequirementSceneTests {
    private struct Failure: Error {}

    private let across = "requirementDiagram\ndirection LR\nrequirement upload {\nid: \"REQ-1\"\n"
        + "text: \"A signed-in user can upload a photo of up to twenty megabytes from the camera roll\"\n}\n"
        + "functionalRequirement resize {\nid: \"REQ-2\"\ntext: \"Uploaded photos are resized to three widths before they are stored\"\n}\n"
        + "element uploader {\ntype: \"iOS and Android module\"\n}\nelement pipeline {\ntype: service\n}\n"
        + "uploader - satisfies -> upload\npipeline - satisfies -> resize\nupload - derives -> resize\n"

    private func flipped(_ width: Double, _ prior: AdaptationDecision? = nil, streaming: Bool = false) throws -> Bool {
        let merfolk = Merfolk()
        guard let model = merfolk.parse(across).model else { throw Failure() }
        let viewport = Viewport(WidthClass.of(width), streaming: streaming)
        guard let scene = merfolk.scene(model, TestTextMeasurer(), viewport: viewport, policy: .adaptive, prior: prior).scene else { throw Failure() }
        return scene.report.decision.flipped
    }

    @Test func aDiagramTurnedOnAPhoneTurnsBackWhenWidened() throws {
        #expect(try flipped(360.0))
        #expect(!(try flipped(2048.0)))
        // It was laid out turned whatever the width once it had turned.
        #expect(!(try flipped(2048.0, .flippedDecision)))
        #expect(try flipped(360.0, AdaptationDecision.none))
        // While streaming the turn holds.
        #expect(try flipped(2048.0, .flippedDecision, streaming: true))
    }
}
