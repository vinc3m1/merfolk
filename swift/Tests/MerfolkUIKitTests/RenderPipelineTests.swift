// The render step and the state rule with the core's deterministic measurer. Mirrors
// merfolk-android's RenderPipelineTest.kt and DiagramFitTest.kt.
#if canImport(UIKit)
import Foundation
import os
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

    func ready(_ source: String, style: MermaidStyle = MermaidStyle()) -> MermaidDiagram? {
        if case .ready(let d) = TestSupport.render(source, measurer, style: style) { return d }
        return nil
    }

    @Test func clicksAndAccessibilityReachTheDiagram() throws {
        let source = "flowchart TD\n  accTitle: Pipeline\n  accDescr: Build then ship\n  A[Build] --> B[Ship] --> C\n"
            + "  click A href \"https://Example.com\" \"Docs\" _blank\n  click B call ship(B, 2)\n"
        let d = try #require(ready(source))
        #expect(d.accessibilityTitle == "Pipeline")
        #expect(d.accessibilityDescription == "Build then ship")
        #expect(d.accessibilityLabel == "Pipeline")
        let a = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:A" }), x: 0, y: 0, viewBounds: MermaidBounds(left: 0, top: 0, width: 10, height: 10))
        #expect(a.link == "https://example.com/")
        #expect(a.linkTarget == "_blank")
        #expect(a.tooltip == "Docs")
        #expect(a.callback == nil)
        let b = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:B" }), x: 0, y: 0, viewBounds: MermaidBounds(left: 0, top: 0, width: 10, height: 10))
        #expect(b.callback == "ship")
        #expect(b.callbackArguments == ["B", "2"])
        #expect(b.link == nil)
        let c = MermaidTapEvent(try #require(d.elements.first { $0.id == "node:C" }), x: 0, y: 0, viewBounds: MermaidBounds(left: 0, top: 0, width: 10, height: 10))
        #expect(c.link == nil && c.callback == nil)
        // Without accTitle the summary is the label.
        let plain = try #require(ready("flowchart TD\n  A --> B\n"))
        #expect(plain.accessibilityLabel == plain.summary.text)
    }

    @Test func sourceThemeVariablesColourTheDiagramUnlessTheHostTakesTheTheme() throws {
        let source = "%%{init: {\"themeVariables\": {\"lineColor\": \"#ff0000\"}}}%%\nflowchart TD\n  A --> B\n"
        let d = try #require(ready(source))
        let red = Rgba(0xff, 0, 0, 0xff)
        #expect(MermaidStyle().palette(dark: false, diagram: d).color(Tokens.lineColor) == red)
        #expect(MermaidStyle().palette(dark: true, diagram: d).color(Tokens.lineColor) == red)
        // The source is above the host, as in Mermaid.
        let green = MermaidStyle(colors: [.lineColor: MermaidColor(argb: 0xff00ff00)])
        #expect(green.palette(dark: false, diagram: d).color(Tokens.lineColor) == red)
        // A host that takes the theme keeps its own colours: the scene is built without the source's.
        var ignoring = green
        ignoring.sourceStyles = .themeFromHost
        let ignored = try #require(ready(source, style: ignoring))
        #expect(ignoring.palette(dark: false, diagram: ignored).color(Tokens.lineColor) == Rgba(0, 0xff, 0, 0xff))
        let plainStyle = MermaidStyle(sourceStyles: .themeFromHost)
        let plain = try #require(ready(source, style: plainStyle))
        #expect(plainStyle.palette(dark: false, diagram: plain).color(Tokens.lineColor) == Theme.neoLite.light.color(Tokens.lineColor))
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

    @Test func aSequenceDiagramsDerivedFillsFollowTheHostAndATakenTheme() throws {
        let initLine = "%%{init: {\"themeVariables\": {\"actorBkg\": \"#ff0000\", \"signalColor\": \"#00ff00\", \"mainBkg\": \"#0000ff\"}}}%%\n"
        let body = "sequenceDiagram\n  A->>B: hi\n  activate B\n  B->>A: ok\n  deactivate B\n"
        let themed = try #require(ready(initLine + body))
        let plain = try #require(ready(body))
        let actor = "actorFill[0]"
        let activation = "activationFill[0]"
        // Honoured, the source colours the derived fills (dark has no palette slots, so actorBkg and mainBkg show).
        #expect(MermaidStyle().palette(dark: true, diagram: themed).color(actor) == Rgba(0xff, 0, 0, 0xff))
        #expect(MermaidStyle().palette(dark: true, diagram: themed).color(activation) == Rgba(0, 0, 0xff, 0xff))
        // Taken by the host, the derived fills drop it too, as signalColor does.
        let ignoring = MermaidStyle(sourceStyles: .themeFromHost)
        let ignored = try #require(ready(initLine + body, style: ignoring))
        for dark in [false, true] {
            let want = dark ? plain.scene.dark : plain.scene.light
            let got = ignoring.palette(dark: dark, diagram: ignored)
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
        // The edge's label box is inside its bounds; nodes have none.
        let edge = d.elements[2]
        let label = try #require(edge.labelBounds)
        #expect(label.left >= edge.bounds.left && label.right <= edge.bounds.right + 1e-9)
        #expect(label.width > 0.0 && label.height > 0.0)
        #expect(d.elements[0].labelBounds == nil)
        let onScreen = MermaidBounds(left: 10, top: 20, width: 20, height: 40)
        let tap = MermaidTapEvent(edge, x: 15, y: 25, viewBounds: onScreen)
        #expect(tap.labelBounds == label)
        #expect(tap.bounds == edge.bounds)
        #expect(tap.element == edge)
        #expect(tap.x == 15 && tap.y == 25)
        #expect(tap.viewBounds == onScreen)
        #expect(tap.viewBounds.right == 30 && tap.viewBounds.bottom == 60)
        let click = MermaidTapEvent.centred(edge, viewBounds: onScreen)
        #expect(click.x == 20 && click.y == 40)
        // The CoreGraphics forms MerfolkUIKit adds read the same.
        #expect(tap.location == CGPoint(x: 15, y: 25))
        #expect(tap.viewFrame == CGRect(x: 10, y: 20, width: 20, height: 40))
        #expect(tap.frame == edge.frame && edge.frame == edge.bounds.cgRect)
        #expect(tap.labelFrame == label.cgRect)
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
        guard case .failed(let diagnostics) = render("venn-beta\n") else {
            Issue.record("not failed")
            return
        }
        #expect(diagnostics.first?.code == .unknownDiagramType)
    }

    @Test func aFailureKeepsTheLastGoodDiagram() throws {
        let good = try #require(ready("flowchart TD\n  A --> B\n"))
        let readyState = MermaidRendering.next(.ready(good), isComplete: true, current: .placeholder(estimate: .zero))
        let broken = render("venn-beta\n")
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
        let broken = render("venn-beta\n")
        #expect(MermaidRendering.next(broken, isComplete: false, current: readyState) == readyState)
    }

    @Test func thePlaceholderCarriesTheCoreEstimate() throws {
        let source = "flowchart TD\n  A --> B\n  B --> C\n"
        let r = try request(source)
        let pending = MermaidRendering.pending(r, current: .placeholder(estimate: .zero))
        guard case .placeholder(let estimate, _) = pending else {
            Issue.record("not a placeholder")
            return
        }
        #expect(estimate == Merfolk().estimatedSize(source))
        #expect(pending.estimatedHeight(width: 100.0) == Merfolk().estimatedSize(source, width: 100.0).height)
        // Once something of the same content is drawn, a pending render keeps it on screen; another
        // content's diagram never stays for it.
        let key = MermaidRendering.key(r.core, measurer, MermaidStyle())
        guard case .ready(let mine) = RenderPipeline.render(r.core, key, measurer, MermaidStyle().theme(), Control(), stream: r.stream, lineage: r.lineage) else {
            Issue.record("not ready")
            return
        }
        let ready = MermaidState.ready(mine)
        #expect(MermaidRendering.pending(r, current: ready) == ready)
        let other = MermaidState.ready(try #require(self.ready(source)))
        if case .placeholder = MermaidRendering.pending(r, current: other) {} else { Issue.record("another content's diagram kept") }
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
        // layout takes (1e6): the diagram is too large to lay out, and a failure is never cached.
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
        #expect(diagnostics.map(\.code) == [.tooLargeToLayOut])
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
                // The render runs in `task` (RenderQueue.run's work on a lane of the views' pool), so
                // cancelling it runs the cancellation handler that stops the render's control here, before
                // cancel() returns: the core's next check sees it. (No wait for it: on a lane there is no
                // current task, Task.isCancelled is always false, and a wait for it held one of the two
                // lanes every view renders on for 2,000 sleeps of 1 ms, 3 s on an M5 Pro and 111 s in
                // background policy, while the other suites' views waited behind it.)
                task?.cancel()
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

    @Test func textWeighsByItsLength() throws {
        let short = try #require(ready("flowchart TD\n  A[short]\n")).scene
        let long = try #require(ready("flowchart TD\n  A[" + String(repeating: "word ", count: 400) + "]\n")).scene
        // The same ops; the long label's 2,000 characters weigh about 2,000 / 16 more (and its lines).
        #expect(SceneCache.weight(long) >= SceneCache.weight(short) + 2000 / SceneCache.textUnitsPerWeight)
    }

    // Content identity: a diagram is kept behind an error only for the stream that drew it.

    @Test func anotherContentsDiagramIsNeverKeptBehindAnError() throws {
        let a = MermaidStream()
        let aRequest = try #require(a.update("flowchart TD\n  idA1 --> idA2\n", isComplete: true))
        let key = MermaidRendering.key(aRequest.core, measurer, MermaidStyle())
        guard case .ready(let good) = RenderPipeline.render(aRequest.core, key, measurer, MermaidStyle().theme(), Control(), stream: aRequest.stream, lineage: aRequest.lineage)
        else {
            Issue.record("not ready")
            return
        }
        let shown = MermaidState.ready(good)
        let broken = render("venn-beta\n")
        // The same stream fails: its last good diagram stays.
        #expect(MermaidRendering.next(broken, isComplete: true, current: shown, lineage: aRequest.lineage).diagram === good)
        // Another stream fails: nothing of A stays, not even behind the error.
        let b = MermaidStream()
        #expect(b.lineage != a.lineage)
        let other = MermaidRendering.next(broken, isComplete: true, current: shown, lineage: b.lineage)
        guard case .failed(_, nil) = other else {
            Issue.record("another stream's diagram kept: \(other)")
            return
        }
        // Held back while streaming, but never as A's diagram.
        #expect(MermaidRendering.next(broken, isComplete: false, current: shown, lineage: b.lineage) == .placeholder(estimate: .zero))
        #expect(MermaidRendering.next(broken, isComplete: false, current: shown, lineage: a.lineage) == shown)
        #expect(MermaidRendering.next(.cancelled, isComplete: true, current: shown, lineage: b.lineage) == .placeholder(estimate: .zero))
    }

    // The work budget, the backstop and the clocks (docs/design/2026-12-01-render-limits.md).

    /// A flowchart of `n` links: more checks of its Control than the backstop's one in 64.
    func chain(_ n: Int, _ tag: String) -> String {
        "flowchart TD\n" + (0..<n).map { "  \(tag)\($0) --> \(tag)\($0 + 1)\n" }.joined() + "%% \(UUID().uuidString)\n"
    }

    /// A CPU clock that reads `step` nanoseconds more at each read: every read is past the backstop.
    func jumpingClock(_ step: UInt64 = 31_000_000_000) -> @Sendable () -> UInt64 {
        let now = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        return {
            now.withLock { n in
                defer { n += step }
                return n
            }
        }
    }

    @Test func theBackstopStopsARenderWithMF3014ReportsItAsABugAndCachesNothing() async throws {
        let source = chain(40, "bs")
        let r = try request(source).core
        let limits = RenderLimits(workBudget: Control.defaultWorkBudget, cpuClock: jumpingClock())
        let lines = OSAllocatedUnfairLock<[String]>(initialState: [])
        let old = RenderLog.sink.withLock { $0 }
        RenderLog.sink.withLock { $0 = { line in lines.withLock { $0.append(line) } } }
        defer { RenderLog.sink.withLock { $0 = old } }
        let result = try await MermaidRendering.renderResult(r, measurer, MermaidStyle(), limits: limits)
        guard case .failed(let diagnostics) = result else {
            Issue.record("not failed: \(result)")
            return
        }
        #expect(diagnostics.map(\.code) == [.tookTooLong])
        #expect(diagnostics.first?.message == "This diagram took too long to draw on this device: it was stopped after 30 seconds of work")
        // Reported as a bug, naming the source by its length and hash, never its text. Other tests
        // running meanwhile may report their own, so this one is found by its length.
        let mine = lines.withLock { $0 }.filter { $0.contains("(\(source.utf16.count) UTF-16 units, FNV-1a ") }
        #expect(mine.count == 1)
        #expect(mine.first?.hasPrefix("MF3014: ") == true)
        #expect(mine.first?.contains("This is a bug in merfolk") == true)
        #expect(mine.first?.contains("bs1") == false)
        // Nothing kept: the device's time, not the diagram's. With the real clock the same render draws.
        #expect(RenderPipeline.quick(r, MermaidRendering.key(r, measurer, MermaidStyle())) == nil)
        if case .ready = try await MermaidRendering.renderResult(r, measurer, MermaidStyle()) {} else { Issue.record("not ready") }
    }

    @Test func theBackstopHoldsWithNoWorkBudgetAndReadsTheClockAtOneCheckIn64() {
        let reads = OSAllocatedUnfairLock(initialState: 0)
        let clock = jumpingClock()
        let rc = RenderControl(
            RenderLimits(workBudget: Control.unlimited) {
                reads.withLock { $0 += 1 }
                return clock()
            })
        rc.begin()
        for _ in 1..<RenderLimits.cpuCheckInterval { #expect(rc.control.charge(1)) }
        // The phase's start was the only read so far.
        #expect(reads.withLock { $0 } == 1)
        #expect(!rc.control.charge(1))
        #expect(reads.withLock { $0 } == 2)
        rc.end()
        #expect(rc.backstopped)
        #expect(rc.control.stopReason == .cancelled)
        // The host's cancellation is not the backstop.
        let cancelled = RenderControl(RenderLimits(workBudget: Control.unlimited, cpuClock: jumpingClock())) { true }
        #expect(!cancelled.control.charge(1))
        #expect(!cancelled.backstopped)
    }

    @Test func aRenderOverItsWorkBudgetFailsWithMF3004AndIsRememberedWithTheBudget() async throws {
        let r = try request(chain(30, "wb")).core
        let cache = SceneCache(capacity: 8)
        let small = RenderLimits(workBudget: 50)
        let result = try await MermaidRendering.renderResult(r, measurer, MermaidStyle(), limits: small, cache: cache)
        guard case .failed(let diagnostics) = result else {
            Issue.record("not failed: \(result)")
            return
        }
        #expect(diagnostics.last?.code == .workBudgetExceeded)
        #expect(diagnostics.last?.message == "This diagram is too complex to draw: it needs more than the work budget of 50 units")
        // Kept with its budget, keyed as the scene: the same render fails at once, with no layout; another budget is another render.
        let key = MermaidRendering.key(r, measurer, MermaidStyle())
        guard case .failed(let known) = RenderPipeline.quick(r, key, cache: cache, budget: 50) else {
            Issue.record("not remembered")
            return
        }
        #expect(known == diagnostics)
        #expect(RenderPipeline.quick(r, key, cache: cache, budget: 51) == nil)
        // A budget it fits in draws it, and its scene replaces the failure.
        guard case .ready = try await MermaidRendering.renderResult(r, measurer, MermaidStyle(), limits: RenderLimits(workBudget: Control.defaultWorkBudget), cache: cache)
        else {
            Issue.record("not ready")
            return
        }
        if case .ready = RenderPipeline.quick(r, key, cache: cache, budget: 50) {} else { Issue.record("the failure was not replaced") }
    }

    @Test func aParseOverItsWorkBudgetIsRememberedWithTheBudget() throws {
        let source = chain(30, "pb")
        let parses = ParseCache(capacity: 8, maxUnits: ParseCache.maxUnits)
        let stream = MermaidStream(shared: parses)
        guard case .render(let r) = stream.update(source, isComplete: true, control: RenderControl(RenderLimits(workBudget: 20)).control, afterComplete: false) else {
            Issue.record("no request")
            return
        }
        #expect(r.core.diagnostics.last?.code == .workBudgetExceeded)
        #expect(r.core.drawStep == .fail)
        // For that budget only: a view's first frame takes it with no parse (a cell scrolled back).
        #expect(!parses.contains(SourceKey(source: source)))
        #expect(RenderPipeline.cachedParse(source, budget: 20, in: parses) != nil)
        #expect(RenderPipeline.cachedParse(source, budget: 21, in: parses) == nil)
        let again = MermaidStream(shared: parses)
        guard case .render = again.update(source, isComplete: true, control: RenderControl(RenderLimits(workBudget: 20)).control, afterComplete: false) else {
            Issue.record("no request")
            return
        }
        // A larger budget parses it whole, which then serves every budget.
        _ = MermaidStream(shared: parses).update(source, isComplete: true, control: RenderControl(RenderLimits(workBudget: Control.defaultWorkBudget)).control, afterComplete: false)
        #expect(parses.contains(SourceKey(source: source)))
        #expect(RenderPipeline.cachedParse(source, budget: 20, in: parses)?.model != nil)
    }

    @Test func aParseTheBudgetStoppedIsKeptApartFromTheWholeParses() throws {
        let cache = ParseCache(capacity: 4, maxUnits: 100)
        func key(_ s: String) -> SourceKey { SourceKey(source: s.padding(toLength: 30, withPad: ".", startingAt: 0)) }
        let stopped = Merfolk().parse("flowchart TD\n  sA --> sB\n", control: Control(workBudget: 1))
        #expect(stopped.model == nil)
        cache.set(SourceKey(source: "over"), stopped, stoppedAt: 1)
        // Whole parses, more than the cache holds, of more units than it holds: the stopped one stays.
        let whole = Merfolk().parse("flowchart TD\n  A\n")
        for i in 0..<10 { cache[key("row \(i)")] = whole }
        #expect(cache.get(SourceKey(source: "over"), budget: 1) != nil)
        #expect(cache.get(SourceKey(source: "over"), budget: 2) == nil)
        #expect(!cache.contains(SourceKey(source: "over")))
        // ...and the stopped ones never push the whole ones out.
        for i in 0..<10 { cache.set(key("over \(i)"), stopped, stoppedAt: 1) }
        #expect(cache.contains(key("row 9")))
        #expect(cache.contains(key("row 7")))
        #expect(!cache.contains(key("row 6")))
        // Within their own bounds: four, and 100 units.
        #expect(cache.get(SourceKey(source: "over"), budget: 1) == nil)
        #expect(cache.get(key("over 6"), budget: 1) == nil)
        #expect(cache.get(key("over 7"), budget: 1) != nil)
        // A whole parse serves every budget, and replaces the stopped one.
        cache[key("over 9")] = whole
        #expect(cache.contains(key("over 9")))
        #expect(cache.get(key("over 9"), budget: 1)?.model != nil)
        cache.removeAll()
        #expect(cache.get(key("over 8"), budget: 1) == nil)
    }

    /// The render-limits design's test plan item 7: for every conformance fixture, `Merfolk.validate`'s
    /// verdict and its `MF3004` are the views': a view's render (its parse and the phone's layout at the
    /// 360-point width class, on one Control with the views' budget, with the test measurer) fails or
    /// draws exactly when validate says, and runs out of the budget exactly when validate says so.
    @Test func validateSaysWhatTheViewsDoForEveryFixture() async throws {
        let fixtures = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().appendingPathComponent("conformance/fixtures")
        let fm = FileManager.default
        var sources: [URL] = []
        for group in try fm.contentsOfDirectory(atPath: fixtures.path).sorted() {
            let dir = fixtures.appendingPathComponent(group)
            guard let names = try? fm.contentsOfDirectory(atPath: dir.path) else { continue }
            for name in names.sorted() {
                let file = dir.appendingPathComponent(name).appendingPathComponent("source.mmd")
                if fm.fileExists(atPath: file.path) { sources.append(file) }
            }
        }
        #expect(sources.count > 6_000, "\(sources.count) fixtures in \(fixtures.path)")
        // Over 6,000 parses and layouts, on a thread of their own (TestSupport.onThreadOfItsOwn): 16 s on
        // an M5 Pro with coverage, 118 s on a slow CI runner (run 47375654224), where they held one of the
        // cooperative pool's three threads all that time.
        let measurer = self.measurer
        let files = sources
        let (disagree, drawn) = try await TestSupport.onThreadOfItsOwn { () -> Result<([String], Int), any Error> in
            Result {
                let target = MermaidLayoutTarget.of(width: 360, adaptation: .adaptive)
                let style = MermaidStyle()
                let theme = style.theme()
                let scenes = SceneCache(capacity: 8)
                var disagree: [String] = []
                var drawn = 0
                for file in files {
                    let source = try String(contentsOf: file, encoding: .utf8)
                    let v = Merfolk().validate(source)
                    // The view's render, as a view's loop runs it: the stream's parse and the layout charged to one Control.
                    let control = Control(workBudget: Control.defaultWorkBudget)
                    let merfolk = RenderPipeline.merfolk
                    let session = StreamingSession(merfolk: merfolk, parse: { merfolk.parse($0, control: control) })
                    var result = RenderResult.empty(.zero)
                    if case .render(let r) = session.update(source, isComplete: true) {
                        result = RenderPipeline.render(r, MermaidRendering.key(r, measurer, style, target), measurer, theme, control, cache: scenes)
                    }
                    var viewDraws = false
                    var viewOver = false
                    switch result {
                    case .ready: viewDraws = true
                    case .failed(let diagnostics): viewOver = diagnostics.contains { $0.code == .workBudgetExceeded }
                    default: break
                    }
                    let validateOver = v.diagnostics.contains { $0.code == .workBudgetExceeded }
                    if viewDraws { drawn += 1 }
                    if viewDraws != (v.verdict != .fails) || viewOver != validateOver {
                        disagree.append("\(file.deletingLastPathComponent().path): validate \(v.verdict) (MF3004 \(validateOver)), the view \(result) (MF3004 \(viewOver))")
                    }
                }
                return (disagree, drawn)
            }
        }.get()
        #expect(disagree.isEmpty, "\(disagree.count) of \(sources.count) disagree:\n\(disagree.prefix(20).joined(separator: "\n"))")
        #expect(drawn > sources.count / 2, "\(drawn) of \(sources.count) drawn")
    }

    @Test func theDefaultBudgetCoversTheLargestLegitimateRenders() throws {
        // The render-limits design's headroom (docs/design/2026-12-01-render-limits.md, "Sizing the
        // budget"): the largest render, a view's parse and its larger scene, of the Mermaid-harvested
        // corpus and of the chat set (diagrams of the kind a model writes in a chat reply) uses at most
        // a twentieth of the budget, and of every conformance fixture (less its fuzz regressions) at
        // most a third. tools/perf/work-units.tsv has every input's units; the performance gate keeps
        // it exact in both languages.
        let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent()
        let url = root.appendingPathComponent("tools/perf/work-units.tsv")
        let text = try String(contentsOf: url, encoding: .utf8)
        // The harvested corpus's folders, as the gate names them: `mermaid-flowchart` is `flowchart`.
        let folders = try FileManager.default.contentsOfDirectory(atPath: root.appendingPathComponent("conformance/fixtures").path)
        let harvested = Set(folders.filter { $0.hasPrefix("mermaid-") }.map { String($0.dropFirst("mermaid-".count)) })
        #expect(harvested.count > 20, "\(harvested)")
        // Not conformance fixtures, or not legitimate ones: hostile, the audit's, the regression, scale
        // and chat inputs, and the corpus's fuzz regressions.
        let notFixtures: Set<String> = ["hostile", "audit", "regression", "scale", "chat", "fuzz-regressions"]
        struct Largest {
            let what: String
            let share: Int
            var units = 0
            var key = ""
            var rows = 0

            mutating func add(_ key: String, _ units: Int) {
                rows += 1
                if units > self.units {
                    self.units = units
                    self.key = key
                }
            }
        }
        var corpus = Largest(what: "Mermaid-harvested renders", share: 20)
        var chat = Largest(what: "chat renders", share: 20)
        var every = Largest(what: "fixture renders", share: 3)
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) {
            if line.hasPrefix("#") || line.hasPrefix("input\t") { continue }
            let cols = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard cols.count >= 4, let first = cols[0].split(separator: "/").first else { continue }
            let group = String(first)
            let render = (Int(cols[1]) ?? 0) + max(Int(cols[2]) ?? 0, Int(cols[3]) ?? 0)
            if group == "chat" { chat.add(String(cols[0]), render) }
            if notFixtures.contains(group) { continue }
            every.add(String(cols[0]), render)
            if harvested.contains(group) { corpus.add(String(cols[0]), render) }
        }
        for (largest, atLeast) in [(corpus, 4_500), (chat, 30), (every, 6_000)] {
            #expect(largest.rows >= atLeast, "\(largest.rows) \(largest.what) in \(url.path)")
            #expect(
                largest.units * largest.share <= Control.defaultWorkBudget,
                "\(largest.what): \(largest.key) uses \(largest.units) units, more than 1/\(largest.share) of \(Control.defaultWorkBudget)"
            )
        }
        // The views', the configuration's and validate's budget is one constant; the clock only stops what it missed.
        #expect(RenderLimits.standard.workBudget == Control.defaultWorkBudget)
        #expect(RenderLimits.backstopSeconds == 30)
        #expect(RenderLimits.standard.backstopNanos == 30_000_000_000)
        #expect(RenderLimits.cpuCheckInterval == 64)
    }

    @Test func aParseStoppedByTheBackstopStartsTheStreamAgain() {
        let source = chain(80, "sp")
        let stream = MermaidStream()
        let stopped = RenderControl(RenderLimits(workBudget: Control.defaultWorkBudget, cpuClock: jumpingClock()))
        // A complete source stopped mid-parse: nothing to show, nothing cached.
        guard case .stopped = stream.update(source, isComplete: true, control: stopped.control, afterComplete: false) else {
            Issue.record("not stopped")
            return
        }
        #expect(stopped.backstopped)
        #expect(!RenderPipeline.hasParse(source))
        // The next update parses it all again and draws.
        guard case .render = stream.update(source, isComplete: true, control: Control(), afterComplete: false) else {
            Issue.record("not drawn")
            return
        }
        // Streaming, a stopped parse holds what is shown.
        let partial = RenderControl(RenderLimits(workBudget: Control.defaultWorkBudget, cpuClock: jumpingClock()))
        guard case .stopped = MermaidStream().update(chain(80, "sq"), isComplete: false, control: partial.control, afterComplete: false) else {
            Issue.record("not stopped while streaming")
            return
        }
    }

    @Test func theBackstopCountsTheRenderThreadsCpuTimeNotWaitsForTheRenderQueue() async throws {
        // A backstop of one second of CPU time: other views' renders hold every lane longer than that
        // before the layout's turn, which uses no CPU time of this render's.
        let stream = MermaidStream()
        let rc = RenderControl(RenderLimits(workBudget: Control.defaultWorkBudget, backstopNanos: 1_000_000_000))
        let update = MermaidRendering.SourceUpdate(source: chain(80, "dw"), isComplete: true, afterComplete: false)
        guard case .render(let r) = try await MermaidRendering.updateStream(stream, update, rc) else {
            Issue.record("no request")
            return
        }
        for _ in 0..<RenderQueue.laneCount { RenderQueue.pool.async { Thread.sleep(forTimeInterval: 1.5) } }
        let result = try await MermaidRendering.renderResult(r.core, measurer, MermaidStyle(), rc: rc)
        guard case .ready = result else {
            Issue.record("not ready: \(result)")
            return
        }
        #expect(!rc.backstopped)
    }

    @Test func onlyTheTimeInsideThePhasesCounts() {
        let now = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        let rc = RenderControl(RenderLimits(workBudget: Control.defaultWorkBudget, backstopNanos: 100) { now.withLock { $0 } })
        rc.begin()
        now.withLock { $0 += 60 }
        rc.end()
        now.withLock { $0 += 1_000 }  // between the phases
        rc.begin()
        now.withLock { $0 += 30 }
        for _ in 0..<RenderLimits.cpuCheckInterval { #expect(rc.control.charge(1)) }
        now.withLock { $0 += 20 }
        for _ in 1..<RenderLimits.cpuCheckInterval { #expect(rc.control.charge(1)) }
        #expect(!rc.control.charge(1))
        rc.end()
        #expect(rc.backstopped)
    }

    @Test func theMainThreadNeverWaitsForAStreamThatIsParsing() throws {
        let source = "flowchart TD\n  mt1 --> mt2\n  mt2 --> mt3\n%% \(UUID().uuidString)\n"
        let parsed = Merfolk().parse(source)
        let stream = MermaidStream()
        let inParse = DispatchSemaphore(value: 0)
        let release = DispatchSemaphore(value: 0)
        let signalled = OSAllocatedUnfairLock(initialState: false)
        // A render's parse that holds the stream (a cancelled one, until its next check).
        let holding = Control(workBudget: Control.defaultWorkBudget) {
            let first = signalled.withLock { s in
                defer { s = true }
                return !s
            }
            if first {
                inParse.signal()
                release.wait()
            }
            return false
        }
        defer { release.signal() }  // a parse that reaches its check after a failed wait below does not hang
        let done = DispatchSemaphore(value: 0)
        // The render's update on a thread of its own, as merfolk-android's test does. Not on
        // DispatchQueue.global(): GCD gives its blocks no thread while the other threads of Swift's
        // cooperative pool are busy, and the suite's other tests run on them, one after another. On CI's
        // three-CPU runner the update had not started 20 s on: both waits below ran out, and the main
        // thread's peek, with nothing holding the stream, took the source.
        Thread {
            _ = stream.update("flowchart TD\n  mt0 --> mt1\n%% \(UUID().uuidString)\n", isComplete: true, control: holding, afterComplete: false)
            done.signal()
        }.start()
        try #require(inParse.wait(timeout: .now() + TestSupport.patience) == .success, "the render's parse never reached its first check")
        // The main thread's peek does not wait: it leaves the source to the render; `current` does not wait either.
        #expect(stream.take(source, parsed: parsed, afterComplete: false) == nil)
        #expect(stream.current == nil)
        release.signal()
        try #require(done.wait(timeout: .now() + TestSupport.patience) == .success, "the render's update never ended")
        // Free again: it takes the given parse, with no parse of its own.
        let runs = stream.parsesRun
        guard case .render(let r) = stream.take(source, parsed: parsed, afterComplete: false) else {
            Issue.record("not taken")
            return
        }
        #expect(stream.parsesRun == runs)
        #expect(stream.current?.sequence == r.sequence)
    }

    @Test func aSkippedCompleteUpdateEndsTheStream() throws {
        let stream = MermaidStream()
        let first = try #require(stream.update("flowchart LR\n  s1 --> s2\n", isComplete: false))
        // The complete update in between was skipped (a newer source came first): the next starts a new stream.
        guard case .render(let next) = stream.update("flowchart LR\n  s1 --> s2\n  s2 --> s3\n", isComplete: false, control: nil, afterComplete: true) else {
            Issue.record("no request")
            return
        }
        #expect(next.stream != first.stream)
        #expect(next.lineage == first.lineage)
    }

    @Test func anUpdateCancelledBeforeItGetsTheStreamLeavesItAsTheNewerOneLeftIt() async throws {
        // Two renders run at once: a cancelled render's update can reach the stream after the update
        // of the render that replaced it. Its older source must change nothing.
        let stream = MermaidStream()
        let old = "flowchart TD\n  co1 --> co2\n%% \(UUID().uuidString)\n"
        let newer = "flowchart TD\n  cn1 --> cn2\n%% \(UUID().uuidString)\n"
        // The older source was seen before: its parse is cached, so no check in a parse can stop it.
        #expect(MermaidStream().update(old, isComplete: true) != nil)
        let fresh = RenderControl(.standard)
        let shown = try await MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(source: newer, isComplete: true, afterComplete: false), fresh)
        guard case .render(let r) = shown else {
            Issue.record("no request")
            return
        }
        let cancelled = RenderControl(.standard)
        cancelled.cancel()
        let late = try await MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(source: old, isComplete: true, afterComplete: false), cancelled)
        guard case .stopped = late else {
            Issue.record("the late update was taken: \(late)")
            return
        }
        #expect(stream.current?.sequence == r.sequence)
        #expect(stream.current?.source == newer)
        // The session still has the newer source: the same text again is nothing new.
        #expect(stream.update(newer, isComplete: true) == nil)
        // A late source never seen before (its parse would stop at its first check) leaves it so too.
        let unseen = "flowchart TD\n  cu1 --> cu2\n%% \(UUID().uuidString)\n"
        let lateUnseen = try await MermaidRendering.updateStream(
            stream, MermaidRendering.SourceUpdate(source: unseen, isComplete: true, afterComplete: false), cancelled
        )
        guard case .stopped = lateUnseen else {
            Issue.record("the late unseen update was taken: \(lateUnseen)")
            return
        }
        #expect(stream.current?.sequence == r.sequence)
        #expect(stream.update(newer, isComplete: true) == nil)
    }

    @Test func aClockThatIsNotATimeIsNoClockAndNeverTraps() {
        // A NaN interval is no clock (Android's milliseconds cannot be one); describing any time never traps.
        #expect(MermaidLayoutTarget.asAuthored.withClock(Date(timeIntervalSince1970: .nan)) == .asAuthored)
        let far = MermaidLayoutTarget.asAuthored.withClock(Date(timeIntervalSince1970: 1e300), timeZone: TimeZone(identifier: "UTC") ?? .current)
        #expect(far.description == "MermaidLayoutTarget(asAuthored, now=\(Int64.max))")
        #expect(MermaidLayoutTarget.wholeMilliseconds(.nan) == 0)
        #expect(MermaidLayoutTarget.wholeMilliseconds(-1e300) == Int64.min)
        #expect(MermaidLayoutTarget.wholeMilliseconds(1_795_003_200_000.0) == 1_795_003_200_000)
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
