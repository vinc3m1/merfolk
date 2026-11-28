// The render step and the state rule with the core's deterministic measurer. Mirrors
// merfolk-android's RenderPipelineTest.kt and DiagramFitTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

struct RenderPipelineTests {
    let measurer = TestTextMeasurer()

    func render(_ source: String) -> RenderResult { TestSupport.render(source, measurer) }

    /// The core request for `source`, from a new stream.
    func request(_ source: String, isComplete: Bool = true) throws -> MermaidRequest {
        try #require(MermaidStream().update(source, isComplete: isComplete))
    }

    func ready(_ source: String) -> MermaidDiagram? {
        if case .ready(let d) = render(source) { return d }
        return nil
    }

    @Test func clicksAndAccessibilityReachTheDiagram() throws {
        let source = "flowchart TD\n  accTitle: Pipeline\n  accDescr: Build then ship\n  A[Build] --> B[Ship] --> C\n"
            + "  click A href \"https://Example.com\" \"Docs\" _blank\n  click B call ship(B, 2)\n"
        let d = try #require(ready(source))
        #expect(d.accessibilityTitle == "Pipeline")
        #expect(d.accessibilityDescription == "Build then ship")
        #expect(d.accessibilityLabel == "Pipeline")
        let a = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:A" }), location: .zero, viewFrame: .zero)
        #expect(a.link == "https://example.com/")
        #expect(a.linkTarget == "_blank")
        #expect(a.tooltip == "Docs")
        #expect(a.callback == nil)
        let b = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:B" }), location: .zero, viewFrame: .zero)
        #expect(b.callback == "ship")
        #expect(b.callbackArguments == ["B", "2"])
        #expect(b.link == nil)
        let c = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:C" }), location: .zero, viewFrame: .zero)
        #expect(c.link == nil && c.callback == nil)
        // Without accTitle the summary is the label.
        let plain = try #require(ready("flowchart TD\n  A --> B\n"))
        #expect(plain.accessibilityLabel == plain.summary.text)
    }

    @Test func sourceThemeVariablesColourTheDiagramUnlessTheHostIgnoresThem() throws {
        let d = try #require(ready("%%{init: {\"themeVariables\": {\"lineColor\": \"#ff0000\"}}}%%\nflowchart TD\n  A --> B\n"))
        let red = Rgba(0xff, 0, 0, 0xff)
        #expect(MermaidStyle().palette(dark: false, diagram: d).color(Tokens.lineColor) == red)
        #expect(MermaidStyle().palette(dark: true, diagram: d).color(Tokens.lineColor) == red)
        // The source is above the host, as in Mermaid.
        let green = MermaidStyle(colors: [.lineColor: MermaidColor(argb: 0xff00ff00)])
        #expect(green.palette(dark: false, diagram: d).color(Tokens.lineColor) == red)
        // A host that ignores the source theme keeps its own colours.
        var ignoring = green
        ignoring.sourceTheme = .ignore
        #expect(ignoring.palette(dark: false, diagram: d).color(Tokens.lineColor) == Rgba(0, 0xff, 0, 0xff))
        #expect(
            MermaidStyle(sourceTheme: .ignore).palette(dark: false, diagram: d).color(Tokens.lineColor)
                == Theme.neoLite.light.color(Tokens.lineColor)
        )
    }

    @Test func aSequenceDiagramDrawsWithItsOwnPaletteTokens() throws {
        // A sequence scene's palettes name tokens neo-lite has not (signalColor, actorTextColor, …); the
        // renderer must resolve onto them even with no source theme and no host colours.
        let d = try #require(ready("sequenceDiagram\n  Alice->>Bob: Hi\n"))
        let renderer = SceneRenderer(measurer: CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: Locale(identifier: "en_US")))
        for dark in [false, true] {
            let palette = renderer.palette(MermaidStyle(), dark: dark, diagram: d)
            #expect(palette.color("signalColor") != nil)
            #expect(palette.color("signalColor") == (dark ? d.scene.dark : d.scene.light).color("signalColor"))
            let host = MermaidStyle(colors: [.lineColor: MermaidColor(argb: 0xff00ff00)])
            #expect(renderer.palette(host, dark: dark, diagram: d).color("actorTextColor") != nil)
        }
    }

    @Test func aSequenceDiagramsDerivedFillsFollowTheHostAndAnIgnoredSourceTheme() throws {
        let initLine = "%%{init: {\"themeVariables\": {\"actorBkg\": \"#ff0000\", \"signalColor\": \"#00ff00\", \"mainBkg\": \"#0000ff\"}}}%%\n"
        let body = "sequenceDiagram\n  A->>B: hi\n  activate B\n  B->>A: ok\n  deactivate B\n"
        let themed = try #require(ready(initLine + body))
        let plain = try #require(ready(body))
        let actor = "actorFill[0]"
        let activation = "activationFill[0]"
        // Honoured, the source colours the derived fills (dark has no palette slots, so actorBkg and mainBkg show).
        #expect(MermaidStyle().palette(dark: true, diagram: themed).color(actor) == Rgba(0xff, 0, 0, 0xff))
        #expect(MermaidStyle().palette(dark: true, diagram: themed).color(activation) == Rgba(0, 0, 0xff, 0xff))
        // Ignored, the derived fills drop it too, as signalColor does.
        let ignoring = MermaidStyle(sourceTheme: .ignore)
        for dark in [false, true] {
            let want = dark ? plain.scene.dark : plain.scene.light
            let got = ignoring.palette(dark: dark, diagram: themed)
            for name in [actor, activation, "rectBkgColor", "signalColor"] {
                #expect(want.color(name) == got.color(name), "\(name), dark \(dark)")
            }
        }
        // A host actorBkg reaches the participants' fill, a host mainBkg the activations'.
        let host = MermaidStyle(colors: [MermaidToken("actorBkg"): MermaidColor(argb: 0xff123456)])
        #expect(host.palette(dark: true, diagram: plain).color(actor) == Rgba(0x12, 0x34, 0x56, 0xff))
        let main = MermaidStyle(colors: [.mainBkg: MermaidColor(argb: 0xff123456)])
        #expect(main.palette(dark: true, diagram: plain).color(activation) == Rgba(0x12, 0x34, 0x56, 0xff))
    }

    @Test func theSceneCacheEvictsByWeightAndKeepsNoSceneHeavierThanItsCap() throws {
        let scenes = try (0..<4).map { i in
            let source = "flowchart TD\n" + (0..<10).map { k in "  w\(i)x\(k) --> w\(i)y\(k)" }.joined(separator: "\n")
            return try #require(ready(source)).scene
        }
        let w = SceneCache.weight(scenes[0])
        #expect(w > 40)
        // Room for two by weight, ten by count: the third evicts the least recently used.
        let cache = SceneCache(capacity: 10, maxWeight: 2 * w + w / 2)
        let keys = scenes.indices.map { RenderKey(source: "k\($0)", direction: nil, fingerprint: "f", fontSize: 14) }
        cache[keys[0]] = scenes[0]
        cache[keys[1]] = scenes[1]
        #expect(cache[keys[0]] == scenes[0])
        cache[keys[2]] = scenes[2]
        #expect(cache[keys[1]] == nil)
        #expect(cache[keys[0]] == scenes[0])
        #expect(cache[keys[2]] == scenes[2])
        #expect(cache.weight == 2 * w)
        // Replacing a key counts it once.
        cache[keys[2]] = scenes[3]
        #expect(cache.weight == 2 * w)
        // A scene heavier than the whole cap is not kept, and evicts nothing.
        let small = SceneCache(capacity: 10, maxWeight: w - 1)
        small[keys[0]] = scenes[0]
        #expect(small[keys[0]] == nil)
        #expect(small.weight == 0)
        cache.removeAll()
        #expect(cache.weight == 0)
    }

    @Test func aFlowchartIsReadyWithItsElementsInReadingOrder() throws {
        let d = try #require(ready("flowchart LR\n  A[One] -->|go| B(Two)\n"))
        #expect(d.width > 0.0 && d.height > 0.0)
        #expect(d.elements.map(\.id) == ["node:A", "node:B", "edge:A->B#0"])
        #expect(d.elements.map(\.order) == [0, 1, 2])
        #expect(d.elements[2].kind == .edge)
        #expect(d.summary.text == "Flowchart, 2 nodes, 1 connection")
        #expect(!d.isPartial)
        // The edge's label box is inside its frame; nodes have none.
        let edge = d.elements[2]
        let label = try #require(edge.labelFrame)
        #expect(label.minX >= edge.frame.minX && label.maxX <= edge.frame.maxX + 1e-9)
        #expect(label.width > 0.0 && label.height > 0.0)
        #expect(d.elements[0].labelFrame == nil)
        let tap = MermaidTapEvent(edge, location: CGPoint(x: 15, y: 25), viewFrame: CGRect(x: 10, y: 20, width: 20, height: 40))
        #expect(tap.labelFrame == label)
        #expect(tap.frame == edge.frame)
        #expect(tap.element == edge)
        #expect(tap.location == CGPoint(x: 15, y: 25))
        #expect(tap.viewFrame == CGRect(x: 10, y: 20, width: 20, height: 40))
    }

    @Test func aPieChartIsDescribedAsOneWithItsSlices() throws {
        // Not "Flowchart, 3 nodes": the type, the roles and the summary come from the core.
        let d = try #require(ready("pie\n  \"Dogs\" : 3\n  \"Cats\" : 2\n  \"Fish\" : 1\n"))
        #expect(d.type == .pie)
        #expect(Set(d.elements.map(\.role)) == [.slice])
        #expect(d.elements[0].kind == .node)
        #expect(d.summary.text == "Pie chart, 3 slices")
        #expect(d.accessibilityLabel == "Pie chart, 3 slices")
        #expect(d.summary.counts.map(\.count) == [3])
    }

    @Test func openValuesKeepNamesThisVersionDoesNotKnow() {
        #expect(MermaidAdaptationKind(rawValue: "pinnedColumn") == .pinnedColumn)
        let later = MermaidAdaptationKind(rawValue: "collapseClusters")
        #expect(later.rawValue == "collapseClusters")
        #expect(!MermaidAdaptationKind.known.contains(later))
        #expect(MermaidElementKind(rawValue: "label") == MermaidElementKind(rawValue: "label"))
    }

    @Test func anInvisibleLinkWithoutALabelIsNoConnection() throws {
        let d = try #require(ready("flowchart LR\n  A ~~~ B\n  A ~~~|x| C\n  A --> D\n"))
        #expect(d.elements.filter { $0.kind == .edge }.map(\.id) == ["edge:A->C#0", "edge:A->D#0"])
        #expect(d.summary.text == "Flowchart, 4 nodes, 2 connections")
    }

    @Test func hitTestingFindsTheNodeAtItsCentre() throws {
        let d = try #require(ready("flowchart TD\n  A --> B\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        #expect(d.hitTest(x: a.frame.midX, y: a.frame.midY, tolerance: 0.0)?.id == "node:A")
        #expect(d.hitTest(x: -100.0, y: -100.0, tolerance: 1.0) == nil)
    }

    @Test func aSecondRenderOfTheSameInputsIsACacheHitWithNoLayout() throws {
        // A cache of this test's own: other tests render (and the timing test empties its caches) in
        // parallel, and the counters are process-wide, so neither the shared cache nor the counters
        // can show that this render was a hit.
        let cache = SceneCache(capacity: 4)
        let source = "flowchart TD\n  cacheA --> cacheB\n"
        guard case .ready(let first) = RenderPipeline.renderComplete(source, measurer, MermaidStyle(), cache: cache) else {
            Issue.record("not ready")
            return
        }
        let r = try request(source).core
        guard case .ready(let hit) = RenderPipeline.quick(r, MermaidRendering.key(r, measurer, MermaidStyle()), cache: cache) else {
            Issue.record("not a cache hit")
            return
        }
        #expect(hit.scene == first.scene)
        // A render that cannot lay out (its control is cancelled) still answers from the cache.
        let control = Control()
        control.cancel()
        guard case .ready(let second) = RenderPipeline.renderComplete(source, measurer, MermaidStyle(), control, cache: cache) else {
            Issue.record("the second render laid out again")
            return
        }
        #expect(first.scene == second.scene)
    }

    @Test func blankAndHeaderOnlySourcesAreEmpty() throws {
        for source in ["", "   \n", "flowchart TD\n"] {
            guard case .empty = render(source) else {
                Issue.record("\(source.debugDescription) is not empty")
                continue
            }
        }
        // While streaming, an unfinished header is a placeholder, not an error.
        let r = try request("flowch", isComplete: false).core
        guard case .empty = RenderPipeline.quick(r, MermaidRendering.key(r, measurer, MermaidStyle())) else {
            Issue.record("an unfinished header is not empty")
            return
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
        guard case .failed(let diagnostics) = render("info\n") else {
            Issue.record("not failed")
            return
        }
        #expect(diagnostics.first?.code == .unknownDiagramType)
    }

    @Test func aFailureKeepsTheLastGoodDiagram() throws {
        let good = try #require(ready("flowchart TD\n  A --> B\n"))
        let readyState = MermaidRendering.next(.ready(good), isComplete: true, current: .placeholder(estimate: .zero))
        let broken = render("info\n")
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
        let broken = render("info\n")
        #expect(MermaidRendering.next(broken, isComplete: false, current: readyState) == readyState)
    }

    @Test func thePlaceholderCarriesTheCoreEstimate() throws {
        let source = "flowchart TD\n  A --> B\n  B --> C\n"
        let r = try request(source)
        let pending = MermaidRendering.pending(r, current: .placeholder(estimate: .zero))
        guard case .placeholder(let estimate) = pending else {
            Issue.record("not a placeholder")
            return
        }
        #expect(estimate == Merfolk().estimatedSize(source))
        #expect(pending.estimatedHeight(width: 100.0) == Merfolk().estimatedSize(source, width: 100.0).height)
        // Once something is drawn, a pending render keeps it on screen.
        let ready = MermaidState.ready(try #require(self.ready(source)))
        #expect(MermaidRendering.pending(r, current: ready) == ready)
        // For a width class, the estimate is the one for that width: a chain too wide for 284 points
        // is guessed running down, as the planner will draw it.
        let chain = "flowchart LR\n  A --> B --> C\n"
        let lr = try request(chain)
        let adapted = MermaidRendering.pending(lr, current: .placeholder(estimate: .zero), target: .of(width: 284, adaptation: .adaptive))
        #expect(adapted == .placeholder(estimate: Merfolk().estimatedSize(chain, width: 284.0)))
        #expect(adapted == .placeholder(estimate: EstimatedSize(width: 168.0, height: 212.5)))
        let authored = MermaidRendering.pending(lr, current: .placeholder(estimate: .zero), target: .of(width: 284, adaptation: .asAuthored))
        #expect(authored == .placeholder(estimate: Merfolk().estimatedSize(chain)))
    }

    @Test func aDifferentFontSizeOrDirectionIsADifferentKey() throws {
        let r = try request("flowchart TD\n  x\n").core
        let a = MermaidRendering.key(r, measurer, MermaidStyle())
        let b = MermaidRendering.key(r, measurer, MermaidStyle(fontSize: 18.0))
        let c = MermaidRendering.key(r, measurer, MermaidStyle(colorScheme: .dark, drawBackground: false))
        #expect(a != b)
        #expect(a == c)
        let lr = try request("flowchart LR\n  x\n").core
        #expect(MermaidRendering.key(lr, measurer, MermaidStyle()) != a)
    }

    @Test func keysCompareSourcesByCodeUnits() throws {
        // "é" precomposed and decomposed are equal Swift strings but different sources.
        let a = try request("flowchart TD\n  A[\u{e9}]").core
        let b = try request("flowchart TD\n  A[e\u{301}]").core
        #expect(MermaidRendering.key(a, measurer, MermaidStyle()) != MermaidRendering.key(b, measurer, MermaidStyle()))
    }

    @Test func theCacheEvictsTheLeastRecentlyUsed() throws {
        let cache = SceneCache(capacity: 2)
        let scene = try #require(ready("flowchart TD\n  A --> B\n")).scene
        let k1 = MermaidRendering.key(try request("flowchart TD\n  k1\n").core, measurer, MermaidStyle())
        let k2 = MermaidRendering.key(try request("flowchart TD\n  k2\n").core, measurer, MermaidStyle())
        let k3 = MermaidRendering.key(try request("flowchart TD\n  k3\n").core, measurer, MermaidStyle())
        cache[k1] = scene
        cache[k2] = scene
        _ = cache[k1]
        cache[k3] = scene
        #expect(cache[k1] != nil)
        #expect(cache[k2] == nil)
        #expect(cache[k3] != nil)
    }

    @Test func aStreamAsksForRendersOnlyWhenAStatementCompletes() throws {
        let stream = MermaidStream()
        let source = "flowchart TD\n  A --> B\n  B --> C\n"
        let units = Array(source.utf16)
        var requests: [MermaidRequest] = []
        for end in 0...units.count {
            if let r = stream.update(String(decoding: units[0..<end], as: UTF16.self), isComplete: false) { requests.append(r) }
        }
        if let r = stream.update(source, isComplete: true) { requests.append(r) }
        #expect(requests.map { $0.source.utf16.count } == [0, 13, 23, 33, 33])
        #expect(requests.map(\.isComplete) == [false, false, false, false, true])
        #expect(requests.map(\.sequence) == [1, 2, 3, 4, 5])
        #expect(stream.current?.sequence == requests.last?.sequence)
        let partial = requests[2].core
        let result = RenderPipeline.render(partial, MermaidRendering.key(partial, measurer, MermaidStyle()), measurer, MermaidStyle().theme(), Control())
        guard case .ready(let d) = result else {
            Issue.record("the partial request is not ready")
            return
        }
        #expect(d.isPartial)
    }

    @Test func aCancelledRenderIsNeverCached() throws {
        let control = Control()
        control.cancel()
        let r = try request("flowchart TD\n  cancelA --> cancelB\n").core
        let key = MermaidRendering.key(r, measurer, MermaidStyle())
        let cache = SceneCache(capacity: 4)
        let cancelled = MermaidDebug.cancelledRenders
        guard case .cancelled = RenderPipeline.render(r, key, measurer, MermaidStyle().theme(), control, cache: cache) else {
            Issue.record("not cancelled")
            return
        }
        // The counters are process-wide and other tests cancel renders in parallel.
        #expect(MermaidDebug.cancelledRenders >= cancelled + 1)
        #expect(RenderPipeline.quick(r, key, cache: cache) == nil)
        let current = MermaidState.placeholder(estimate: .zero)
        #expect(MermaidRendering.next(.cancelled, isComplete: true, current: current) == current)
    }

    @Test func aDiagramThatCannotBeLaidOutFailsAndIsNeverCached() throws {
        // A label 999,999 wide is a valid measurement, but the node around it is wider than the
        // layout takes (1e6): the scene is an internal error, and a failure is never cached.
        struct Huge: TextMeasurer {
            var fingerprint: String { "huge" }
            func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
                batch.map {
                    TextMeasurement(
                        width: 999_999.0, height: 10.0,
                        lines: [Line(start: 0, end: $0.text.utf16.count, width: 999_999.0, ascent: 8.0, descent: 2.0, baseline: 8.0)],
                        overflowed: false
                    )
                }
            }
        }
        let huge = Huge()
        let source = "flowchart TD\n  huge1 --> huge2\n"
        let cache = SceneCache(capacity: 4)
        guard case .failed(let diagnostics) = RenderPipeline.renderComplete(source, huge, MermaidStyle(), cache: cache) else {
            Issue.record("not failed")
            return
        }
        #expect(diagnostics.map(\.code) == [.internalError])
        // A cache of this test's own: the counters are process-wide and other tests render in parallel.
        let r = try request(source).core
        #expect(RenderPipeline.quick(r, MermaidRendering.key(r, huge, MermaidStyle()), cache: cache) == nil)
        guard case .failed = RenderPipeline.renderComplete(source, huge, MermaidStyle(), cache: cache) else {
            Issue.record("not failed the second time")
            return
        }
    }

    @Test func aSubgraphIsAClusterElementReadBeforeItsNodes() throws {
        let d = try #require(ready("flowchart TD\n  subgraph g [Group]\n    a --> b\n  end\n  c --> g\n"))
        let g = try #require(d.elements.first { $0.id == "cluster:g" })
        #expect(g.kind == .cluster)
        #expect(g.label == "Group")
        let a = try #require(d.elements.first { $0.id == "node:a" })
        #expect(g.order < a.order)
        #expect(d.summary.text == "Flowchart, 3 nodes, 2 connections, 1 group")
        // Inside the cluster, away from its nodes and edges: the cluster.
        #expect(d.hitTest(x: g.frame.minX + 4.0, y: g.frame.maxY - 4.0, tolerance: 0.0)?.id == "cluster:g")
        #expect(d.hitTest(x: a.frame.midX, y: a.frame.midY, tolerance: 0.0)?.id == "node:a")
    }

    @Test func cancellingTheTaskStopsTheCore() async throws {
        let r = try request("flowchart TD\n  coA --> coB\n").core
        // The measurer cancels the task that awaits the render; the core's next check sees it.
        final class Cancelling: TextMeasurer, @unchecked Sendable {
            var task: Task<RenderResult, any Error>?
            var fingerprint: String { "cancelling" }

            func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
                task?.cancel()
                // The cancellation reaches the render's own (detached) task through a cancellation
                // handler, on another thread: wait for it, or the render could finish first.
                var waited = 0
                while !Task.isCancelled && waited < 2_000 {
                    usleep(1_000)
                    waited += 1
                }
                return TestTextMeasurer().measure(batch)
            }
        }
        let cancelling = Cancelling()
        let builds = MermaidDebug.sceneBuilds
        let cancelled = MermaidDebug.cancelledRenders
        // The render starts only once the measurer knows the task.
        let (go, start) = AsyncStream<Void>.makeStream()
        let task = Task { () throws -> RenderResult in
            for await _ in go { break }
            return try await MermaidRendering.renderResult(r, cancelling, MermaidStyle())
        }
        cancelling.task = task
        start.yield()
        start.finish()
        if case .success = await task.result { Issue.record("expected cancellation") }
        #expect(MermaidDebug.sceneBuilds >= builds + 1)
        #expect(MermaidDebug.cancelledRenders >= cancelled + 1)
        #expect(RenderPipeline.quick(r, MermaidRendering.key(r, cancelling, MermaidStyle())) == nil)
    }

    @Test func aRenderOffTheMainThreadReturnsTheNextState() async throws {
        let state = try await MermaidRendering.render(
            try request("flowchart TD\n  asyncA --> asyncB\n"), measurer: TestSupport.measurer, style: MermaidStyle(),
            current: .placeholder(estimate: .zero)
        )
        #expect(state.diagram?.elements.count == 3)
    }

    @Test func aCancelledRenderThrows() async throws {
        let r = try request("flowchart TD\n  cancelA --> cancelB\n")
        let task = Task {
            try await MermaidRendering.render(r, measurer: TestSupport.measurer, style: MermaidStyle(), current: .placeholder(estimate: .zero))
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
                // An empty cache of its own each run: clearing the shared one would race other tests.
                let started = DispatchTime.now().uptimeNanoseconds
                let result = RenderPipeline.renderComplete(sample.source, TestSupport.measurer, MermaidStyle(), cache: SceneCache(capacity: 1))
                guard case .ready(let d) = result else {
                    Issue.record("\(sample.id) is not ready")
                    continue
                }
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
