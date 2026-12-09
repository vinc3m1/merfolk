// MermaidConfiguration, MermaidStrings and MermaidFailure. Mirrors merfolk-android's
// MermaidConfigurationTest.kt, without changing the process-wide settings: Swift Testing runs suites
// in parallel, and other suites render through the shared pipeline meanwhile. What the settings do
// to a render is checked through the pipeline's parts (a Control's budget, a cache of its own).
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

struct ConfigurationTests {
    let measurer = TestTextMeasurer()

    @Test func theDefaultsChangeNothing() {
        #expect(MermaidConfiguration.limits == Limits())
        #expect(MermaidConfiguration.cacheSize == 64)
        #expect(MermaidConfiguration.workBudget == 1_000_000)
        #expect(RenderLimits.standard.workBudget == 1_000_000)
        #expect(MermaidConfiguration.workBudget == Control.defaultWorkBudget)
        let strings = MermaidConfiguration.strings
        #expect(strings.zoomIn == "Zoom in")
        #expect(strings.zoomOut == "Zoom out")
        #expect(strings.scrolledAcross(40) == "Showing the diagram up to 40% across")
        #expect(strings.failure(MermaidFailure(diagnostics: [])) == "Diagram error. Could not draw the diagram")
    }

    @Test func aSmallerCacheEvictsAtOnce() throws {
        let cache = SceneCache(capacity: 4)
        let scene = try #require(TestSupport.diagram("flowchart TD\n  cfgA --> cfgB\n", measurer)).scene
        let keys = (0..<3).map { RenderKey(source: "k\($0)", direction: nil, fingerprint: "f", fontSize: 14) }
        for key in keys { cache[key] = scene }
        cache.capacity = 1
        #expect(cache.capacity == 1)
        #expect(cache[keys[0]] == nil && cache[keys[1]] == nil)
        #expect(cache[keys[2]] != nil)
        cache.capacity = 0
        #expect(cache[keys[2]] == nil)
    }

    @Test func aRenderOverItsWorkBudgetFailsWithMF3004() throws {
        guard case .render(let request) = StreamingSession(merfolk: RenderPipeline.merfolk).update("flowchart TD\n  budgetA --> budgetB\n", isComplete: true) else {
            Issue.record("no request")
            return
        }
        let style = MermaidStyle()
        let key = MermaidRendering.key(request, measurer, style)
        let result = RenderPipeline.render(request, key, measurer, style.theme(), Control(workBudget: 1), cache: SceneCache(capacity: 4))
        guard case .failed(let diagnostics) = result else {
            Issue.record("expected a failure, got \(result)")
            return
        }
        #expect(diagnostics.last?.code == .workBudgetExceeded)
    }

    @Test func theWordsCanBeReplaced() throws {
        var strings = MermaidStrings()
        strings.summary = { "Kuchendiagramm, \($0.counts.first?.count ?? 0) Stücke" }
        strings.zoomIn = "Vergrößern"
        let d = try #require(TestSupport.diagram("pie\n  \"a\" : 1\n  \"b\" : 2\n", measurer))
        #expect(d.summary.text == "Pie chart, 2 slices")
        #expect(strings.summary(d.summary) == "Kuchendiagramm, 2 Stücke")
        #expect(strings.zoomIn == "Vergrößern")
        #expect(strings.zoomOut == "Zoom out")
    }

    @Test func aFailureSaysWhy() {
        let state = TestSupport.render("venn-beta\n  set A", measurer)
        guard case .failed(let diagnostics) = state else {
            Issue.record("expected a failure")
            return
        }
        let failure = MermaidFailure(diagnostics: diagnostics)
        #expect(failure.message.hasPrefix("MF1001"))
        let shown = MermaidState.failed(diagnostics: diagnostics, lastGood: nil)
        #expect(shown.failure == failure)
        #expect(shown.message == failure.message)
        #expect(MermaidState.placeholder(estimate: .zero).failure == nil)
    }
}
#endif
