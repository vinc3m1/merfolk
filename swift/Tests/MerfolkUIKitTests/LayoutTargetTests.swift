// Views' width classes, the adaptation and the prior decision in the render step. Mirrors
// merfolk-android's LayoutTargetTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

struct LayoutTargetTests {
    let measurer = TestTextMeasurer()
    let style = MermaidStyle()
    let wide = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n"
        + "  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]\n"
        + "  C -->|no| G(Fix the comments) --> B\n  F --> H((Done))\n"
    let phone = MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive)

    private struct Failure: Error {}

    func ready(_ result: RenderResult) throws -> MermaidDiagram {
        guard case .ready(let d) = result else { throw Failure() }
        return d
    }

    @Test func targetsAreEqualWithinAWidthClass() {
        #expect(MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive) == MermaidLayoutTarget.of(width: 340.0, adaptation: .adaptive))
        #expect(MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive) != MermaidLayoutTarget.of(width: 360.0, adaptation: .adaptive))
        #expect(phone.widthClassName == "w320")
        // Nothing to adapt is as authored, whatever the width.
        #expect(MermaidLayoutTarget.of(width: 358.0, adaptation: .asAuthored) == .asAuthored)
        #expect(MermaidLayoutTarget.of(width: .infinity, adaptation: .adaptive) == .asAuthored)
        #expect(MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive, minimumTextSize: 0.0) == .asAuthored)
        #expect(phone != MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive, minimumTextSize: 13.0))
    }

    @Test func theWideSampleRunsDownOnAPhoneAndIsReadable() throws {
        let cache = SceneCache(capacity: 4)
        let adapted = try ready(RenderPipeline.renderComplete(wide, measurer, style, cache: cache, target: phone))
        let authored = try ready(RenderPipeline.renderComplete(wide, measurer, style, cache: cache))
        #expect(adapted.adaptations == ["compactSpacing", "flipDirection"])
        #expect(authored.adaptations.isEmpty)
        // Readable at 358 points without panning: the readable fit's scale is at least 11 / 14.
        #expect(adapted.width <= 358.0 * 14.0 / 11.0)
        #expect(authored.width > 358.0 * 14.0 / 11.0)
        #expect(authored.elements.map(\.id).sorted() == adapted.elements.map(\.id).sorted())
    }

    @Test func theTargetIsPartOfTheCacheKey() throws {
        let request = try #require(MermaidStream().update(wide, isComplete: true)).core
        let authored = MermaidRendering.key(request, measurer, style)
        #expect(authored == MermaidRendering.key(request, measurer, style, .asAuthored))
        #expect(authored != MermaidRendering.key(request, measurer, style, phone))
        #expect(MermaidRendering.key(request, measurer, style, phone) == MermaidRendering.key(request, measurer, style, .of(width: 330.0, adaptation: .adaptive)))
    }

    @Test func thePriorComesOnlyFromTheSameStream() throws {
        let cache = SceneCache(capacity: 4)
        let stream = MermaidStream()
        let first = try #require(stream.update(wide, isComplete: true))
        let shown = MermaidState.ready(
            try ready(RenderPipeline.render(first.core, MermaidRendering.key(first.core, measurer, style, phone), measurer, style.theme(), Control(), cache: cache, stream: first.stream))
        )
        let decision = try #require(shown.diagram?.decision)
        #expect(decision.flipped)
        // A resize re-renders the same request: the decision is its prior.
        #expect(MermaidRendering.prior(first, shown) == decision)
        // A new source in the same view is a new stream: no prior.
        let next = try #require(stream.update(wide + "  H --> I\n", isComplete: true))
        #expect(first.stream != next.stream)
        #expect(MermaidRendering.prior(next, shown) == nil)
        // Nor does another view's stream inherit it, even for the same text.
        let other = try #require(MermaidStream().update(wide, isComplete: true))
        #expect(MermaidRendering.prior(other, shown) == nil)
    }

    @Test func aStreamKeepsItsNumberUntilItIsComplete() throws {
        let stream = MermaidStream()
        let a = try #require(stream.update("flowchart LR\n  A --> B\n", isComplete: false))
        let b = try #require(stream.update("flowchart LR\n  A --> B\n  B --> C\n", isComplete: false))
        let c = try #require(stream.update("flowchart LR\n  A --> B\n  B --> C\n", isComplete: true))
        #expect(a.stream == b.stream)
        #expect(a.stream == c.stream)
        let d = try #require(stream.update("flowchart LR\n  X --> Y\n", isComplete: true))
        #expect(c.stream != d.stream)
    }

    @Test func aFlipHoldsWhileStreamingWithThePrior() throws {
        let cache = SceneCache(capacity: 8)
        let stream = MermaidStream()
        let partial = try #require(stream.update(wide, isComplete: false))
        // The cut text (complete statements) renders flipped on a phone.
        let key = MermaidRendering.key(partial.core, measurer, style, phone)
        let shown = MermaidState.ready(try ready(RenderPipeline.render(partial.core, key, measurer, style.theme(), Control(), cache: cache, stream: partial.stream)))
        #expect(shown.diagram?.decision.flipped == true)
        // At a width where it would fit as authored, the stream keeps the flip until it is complete.
        let roomy = MermaidLayoutTarget.of(width: 2048.0, adaptation: .adaptive)
        let held = MermaidRendering.key(partial.core, measurer, style, roomy, MermaidRendering.prior(partial, shown))
        #expect(held.priorFlipped && held.hold)
        #expect(try ready(RenderPipeline.render(partial.core, held, measurer, style.theme(), Control(), cache: cache, stream: partial.stream)).decision.flipped)
        let complete = try #require(stream.update(wide, isComplete: true))
        let settled = MermaidRendering.key(complete.core, measurer, style, roomy, MermaidRendering.prior(complete, shown))
        #expect(settled.priorFlipped)
        #expect(!settled.hold)
        #expect(!(try ready(RenderPipeline.render(complete.core, settled, measurer, style.theme(), Control(), cache: cache, stream: complete.stream)).decision.flipped))
    }
}
#endif
