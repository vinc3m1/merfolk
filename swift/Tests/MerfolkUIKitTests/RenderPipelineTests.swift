// The render step and the state rule with the core's deterministic measurer. Mirrors
// merfolk-android's RenderPipelineTest.kt and DiagramFitTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

struct RenderPipelineTests {
    let measurer = TestTextMeasurer()

    func render(_ source: String) -> RenderResult? { TestSupport.render(source, measurer) }

    func ready(_ source: String) -> MermaidDiagram? {
        if case .ready(let d) = render(source) { return d }
        return nil
    }

    @Test func aFlowchartIsReadyWithItsElementsInReadingOrder() throws {
        let d = try #require(ready("flowchart LR\n  A[One] -->|go| B(Two)\n"))
        #expect(d.width > 0.0 && d.height > 0.0)
        #expect(d.elements.map(\.id) == ["node:A", "node:B", "edge:A->B#0"])
        #expect(d.elements.map(\.order) == [0, 1, 2])
        #expect(d.elements[2].kind == .edge)
        #expect(d.summary == "Flowchart, 2 nodes, 1 connection")
        // The edge's label box is inside its frame; nodes have none.
        let edge = d.elements[2]
        let label = try #require(edge.labelFrame)
        #expect(label.minX >= edge.frame.minX && label.maxX <= edge.frame.maxX + 1e-9)
        #expect(label.width > 0.0 && label.height > 0.0)
        #expect(d.elements[0].labelFrame == nil)
        let tap = MermaidTapEvent(edge)
        #expect(tap.labelFrame == label)
        #expect(tap.frame == edge.frame)
    }

    @Test func hitTestingFindsTheNodeAtItsCentre() throws {
        let d = try #require(ready("flowchart TD\n  A --> B\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        #expect(d.hitTest(x: a.frame.midX, y: a.frame.midY, tolerance: 0.0)?.id == "node:A")
        #expect(d.hitTest(x: -100.0, y: -100.0, tolerance: 1.0) == nil)
    }

    @Test func aSecondRenderOfTheSameInputsIsACacheHitWithNoLayout() throws {
        let source = "flowchart TD\n  cacheA --> cacheB\n"
        let first = try #require(ready(source))
        let builds = MermaidDebug.sceneBuilds
        let second = try #require(ready(source))
        #expect(first === second)
        #expect(MermaidDebug.sceneBuilds == builds)
        #expect(RenderPipeline.peek(MermaidRendering.key(source, measurer, MermaidStyle())) === first)
    }

    @Test func blankAndHeaderOnlySourcesAreEmpty() {
        for source in ["", "   \n", "flowchart TD\n"] {
            guard case .empty = render(source) else {
                Issue.record("\(source.debugDescription) is not empty")
                continue
            }
        }
    }

    @Test func everyStatementSkippedFailsWithTheWarnings() {
        guard case .failed(let diagnostics) = render("flowchart TD\n  A[open label\n") else {
            Issue.record("not failed")
            return
        }
        #expect(diagnostics.first?.code == .unterminated)
    }

    @Test func anErrorFails() {
        guard case .failed(let diagnostics) = render("pie title Pets\n") else {
            Issue.record("not failed")
            return
        }
        #expect(diagnostics.first?.code == .notAFlowchart)
    }

    @Test func aFailureKeepsTheLastGoodDiagram() throws {
        let good = try #require(ready("flowchart TD\n  A --> B\n"))
        let readyState = MermaidRendering.next(.ready(good), isComplete: true, current: .placeholder(estimatedHeight: 0))
        let broken = try #require(render("pie\n"))
        let failed = MermaidRendering.next(broken, isComplete: true, current: readyState)
        guard case .failed(_, let lastGood) = failed else {
            Issue.record("not failed")
            return
        }
        #expect(lastGood === good)
        #expect(failed.message?.hasPrefix("MF1001") == true)
        // Failing again keeps the same last good diagram.
        let again = MermaidRendering.next(broken, isComplete: true, current: failed)
        #expect(again.diagram === good)
    }

    @Test func errorsAreHeldBackWhileStreaming() throws {
        let good = try #require(ready("flowchart TD\n  A --> B\n"))
        let readyState = MermaidState.ready(good)
        let broken = try #require(render("pie\n"))
        #expect(MermaidRendering.next(broken, isComplete: false, current: readyState) == readyState)
    }

    @Test func theEstimateGrowsWithStatementsAndIsCapped() {
        #expect(RenderPipeline.estimatedHeight("") == 0.0)
        #expect(RenderPipeline.estimatedHeight("flowchart TD\n") == 0.0)
        let one = RenderPipeline.estimatedHeight("flowchart TD\n  A --> B\n")
        let three = RenderPipeline.estimatedHeight("flowchart TD\n  A --> B\n  B --> C\n  %% note\n  C --> D\n")
        #expect(three > one && one > 0.0)
        #expect(RenderPipeline.estimatedHeight("flowchart TD\n" + String(repeating: "  A --> B\n", count: 40)) == 480.0)
    }

    @Test func aDifferentFontSizeIsADifferentKey() {
        let a = MermaidRendering.key("x", measurer, MermaidStyle())
        let b = MermaidRendering.key("x", measurer, MermaidStyle(fontSize: 18.0))
        let c = MermaidRendering.key("x", measurer, MermaidStyle(colorScheme: .dark, drawBackground: false))
        #expect(a != b)
        #expect(a == c)
    }

    @Test func keysCompareSourcesByCodeUnits() {
        // "é" precomposed and decomposed are equal Swift strings but different sources.
        let a = MermaidRendering.key("flowchart TD\n  A[\u{e9}]", measurer, MermaidStyle())
        let b = MermaidRendering.key("flowchart TD\n  A[e\u{301}]", measurer, MermaidStyle())
        #expect(a != b)
    }

    @Test func theCacheEvictsTheLeastRecentlyUsed() throws {
        let cache = SceneCache(capacity: 2)
        let d = try #require(ready("flowchart TD\n  A --> B\n"))
        let k1 = MermaidRendering.key("1", measurer, MermaidStyle())
        let k2 = MermaidRendering.key("2", measurer, MermaidStyle())
        let k3 = MermaidRendering.key("3", measurer, MermaidStyle())
        cache[k1] = d
        cache[k2] = d
        _ = cache[k1]
        cache[k3] = d
        #expect(cache[k1] != nil)
        #expect(cache[k2] == nil)
        #expect(cache[k3] != nil)
    }

    @Test func aRenderOffTheMainThreadReturnsTheNextState() async throws {
        let state = try await MermaidRendering.render(
            "flowchart TD\n  asyncA --> asyncB\n", isComplete: true, measurer: TestSupport.measurer, style: MermaidStyle(),
            current: .placeholder(estimatedHeight: 0)
        )
        #expect(state.diagram?.elements.count == 3)
    }

    @Test func aCancelledRenderThrows() async {
        let task = Task {
            try await MermaidRendering.render(
                "flowchart TD\n  cancelA --> cancelB\n", isComplete: true, measurer: TestSupport.measurer, style: MermaidStyle(),
                current: .placeholder(estimatedHeight: 0)
            )
        }
        task.cancel()
        let result = await task.result
        if case .success = result { Issue.record("a cancelled render returned a state") }
    }

    // DiagramFit

    @Test func aWideDiagramIsScaledDownAndCentred() {
        let fit = DiagramFit.of(width: 400, height: 100, in: CGSize(width: 200, height: 50))
        #expect(fit.scale == 0.5)
        #expect(fit.offsetX == 0 && fit.offsetY == 0)
        let small = DiagramFit.of(width: 100, height: 50, in: CGSize(width: 300, height: 50))
        #expect(small.scale == 1)
        #expect(small.offsetX == 100)
        #expect(small.toDiagram(CGPoint(x: 150, y: 25)) == CGPoint(x: 50, y: 25))
    }

    @Test func theDesiredSizeFollowsTheWidthAndNeverScalesUp() {
        #expect(DiagramFit.desiredSize(width: 400, height: 100, maxWidth: 200) == CGSize(width: 200, height: 50))
        #expect(DiagramFit.desiredSize(width: 100, height: 50, maxWidth: 300) == CGSize(width: 100, height: 50))
        #expect(DiagramFit.desiredSize(width: 100, height: 50, maxWidth: nil) == CGSize(width: 100, height: 50))
    }

    // Timing: the demo's diagrams through CoreText on this device, with the cache bypassed.

    @Test func renderTimesForTheDemoDiagrams() throws {
        var report: [String] = []
        // Two passes: the first includes loading fonts and warming CoreText's caches.
        for pass in ["cold", "warm"] {
            for sample in TestSupport.samples {
                // A fresh measurer fingerprint per run would also bypass the cache; clearing it is simpler.
                RenderPipeline.cache.removeAll()
                let started = DispatchTime.now().uptimeNanoseconds
                let d = try #require(TestSupport.diagram(sample.source))
                let elapsed = Double(DispatchTime.now().uptimeNanoseconds - started) / 1e6
                // Then the first draw (prepare paths and lines) at @3x.
                let drawStarted = DispatchTime.now().uptimeNanoseconds
                _ = TestSupport.draw(d, dark: false, scale: 3)
                let drawElapsed = Double(DispatchTime.now().uptimeNanoseconds - drawStarted) / 1e6
                report.append(
                    "\(pass) \(sample.id): render \(String(format: "%.2f", elapsed)) ms, first draw \(String(format: "%.2f", drawElapsed)) ms"
                )
            }
        }
        print("MERFOLK_TIMING " + report.joined(separator: "; "))
    }
}
#endif
