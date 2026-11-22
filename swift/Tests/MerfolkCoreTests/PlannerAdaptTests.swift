import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../PlannerAdaptTest.kt.
// The adaptive planner's tier 1 (PlannerAdapt.swift) and its inputs (PlannerViewport.swift).
struct PlannerAdaptTests {
    private struct Failure: Error {}

    private let wide = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n"
        + "  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]\n"
        + "  C -->|no| G(Fix the comments) --> B\n  F --> H((Done))\n"
    private let fanOut = "flowchart TD\n  A[Collect the requirements] --> B[Design the database schema]\n"
        + "  A --> C[Sketch the user interface]\n  A --> D[Plan the deployment pipeline]\n"
    private let phone = Viewport(WidthClass.of(358.0))

    private func model(_ source: String) throws -> FlowchartModel {
        guard case .flowchart(let m) = Merfolk().parse(source).model else { throw Failure() }
        return m
    }

    private func plan(
        _ source: String, _ measurer: any TextMeasurer = TestTextMeasurer(), viewport: Viewport? = nil, prior: AdaptationDecision? = nil,
        control: Control = Control()
    ) throws -> PlanOutcome {
        Planner(Theme.neoLite).run(try model(source), measurer, control, viewport: viewport ?? phone, policy: .adaptive, prior: prior)
    }

    private func planned(
        _ source: String, _ measurer: any TextMeasurer = TestTextMeasurer(), viewport: Viewport? = nil, prior: AdaptationDecision? = nil
    ) throws -> PlannedLayout {
        guard let p = try plan(source, measurer, viewport: viewport, prior: prior).planned else { throw Failure() }
        return p
    }

    /// Counts calls and requests, and can fail the `failOn`th call (a Swift measurer fails by
    /// answering with the wrong count).
    private final class CountingMeasurer: TextMeasurer, @unchecked Sendable {
        private let failOn: Int
        var calls = 0
        var sizes: [Int] = []
        var fingerprint: String { "counting" }

        init(failOn: Int = 0) {
            self.failOn = failOn
        }

        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            calls += 1
            sizes.append(batch.count)
            if calls == failOn { return [] }
            return TestTextMeasurer().measure(batch)
        }
    }

    @Test func widthClassesAreBandsNamedByTheirFloor() {
        #expect(WidthClass.of(358.0).name == "w320")
        #expect(WidthClass.of(358.0).floor == 320.0)
        #expect(WidthClass.of(360.0).name == "w360")
        #expect(WidthClass.of(10.0).name == "w160")
        #expect(WidthClass.of(-5.0).name == "w160")
        #expect(WidthClass.of(5000.0).name == "w2048")
        #expect(WidthClass.of(Double.infinity) == WidthClass.unbounded)
        #expect(WidthClass.of(Double.nan) == WidthClass.unbounded)
        #expect(WidthClass.unbounded.name == "unbounded")
        // A small resize stays in its class: the same cache key.
        #expect(WidthClass.of(390.0) == WidthClass.of(399.5))
        let all = WidthClass.all()
        for i in 1..<all.count { #expect(all[i].floor > all[i - 1].floor) }
        for c in all { #expect(c == WidthClass.of(c.floor)) }
    }

    @Test func theBudgetIsTheFloorOverTheReadableZoom() {
        #expect(abs(phone.budget(14.0) - 320.0 * 14.0 / 11.0) < 1e-9)
        #expect(Viewport(WidthClass.of(358.0), minTextSize: 20.0).budget(14.0) == 320.0)
        #expect(Viewport(WidthClass.of(358.0), minTextSize: 0.0).budget(14.0) == Double.infinity)
        #expect(Viewport.unbounded.budget(14.0) == Double.infinity)
    }

    @Test func lineArithmeticMatchesTheTestMeasurer() throws {
        let texts = [
            "A node label that is long enough to wrap onto more lines",
            "Short",
            "one-two-three four  five",
            "First line\nsecond line that is longer\n\nfourth",
            "日本語のラベルを折り返す",
            "Supercalifragilistic expialidocious words",
        ]
        let measurer = TestTextMeasurer()
        for text in texts {
            let natural = measurer.measure(TextRequest(text, size: 14.0, maxWidth: 120.0, reportBreaks: true))
            let breaks = try #require(natural.breaks)
            var width = 30.0
            while width <= 400.0 {
                let real = measurer.measure(TextRequest(text, size: 14.0, maxWidth: width))
                let lines = LabelWrap.lines(breaks, width)
                #expect(real.lines.count == lines.count, "\(text) at \(width)")
                #expect(abs(real.width - lines.width) < 1e-9, "\(text) at \(width)")
                #expect(real.overflowed == lines.overflowed, "\(text) at \(width)")
                width += 7.5
            }
        }
    }

    @Test func balancedLinesKeepTheCountAndNarrowTheWidest() throws {
        let text = "A node label that is long enough to wrap onto more lines"
        let m = TestTextMeasurer().measure(TextRequest(text, size: 14.0, maxWidth: 120.0, reportBreaks: true))
        let breaks = try #require(m.breaks)
        let greedy = LabelWrap.lines(breaks, 100.0)
        let at = LabelWrap.balanced(breaks, 100.0)
        let balanced = LabelWrap.lines(breaks, at)
        #expect(at <= 100.0)
        #expect(greedy.count == balanced.count)
        #expect(balanced.width <= greedy.width)
    }

    @Test func aDiagramThatFitsIsLeftAsAuthored() throws {
        let measurer = CountingMeasurer()
        let p = try planned("flowchart LR\n  A --> B\n", measurer)
        #expect(p.report.adaptations.isEmpty)
        #expect(measurer.calls == 1)
        #expect(p.report.layouts == 1)
        #expect(p.report.fits)
        #expect(p.report.policy == .adaptive)
    }

    @Test func flippingNeedsNoSecondMeasureRound() throws {
        let measurer = CountingMeasurer()
        let p = try planned(wide, measurer)
        #expect(p.report.adaptations == [Adaptations.compactSpacing, Adaptations.flipDirection])
        #expect(p.direction == .tb)
        #expect(p.model.direction == .lr) // the model is never changed
        #expect(measurer.calls == 1)
        #expect(p.report.decision.flipped)
        #expect(p.layout.width <= phone.budget(14.0))
    }

    @Test func wrappedLabelsAreMeasuredOnceMoreOnlyThemselves() throws {
        let measurer = CountingMeasurer()
        let p = try planned(fanOut, measurer)
        #expect(p.report.adaptations.contains(Adaptations.wrapLabels))
        #expect(measurer.calls == 2)
        #expect(measurer.sizes.count == 2 && measurer.sizes[1] == p.report.wrappedLabels)
        #expect(p.report.measureRounds == 2)
        // The drawn labels are the measurer's, at the new wrap widths.
        for i in p.model.nodes.indices {
            let request = p.labels.requests[p.labels.nodeRequest[i]]
            #expect(TestTextMeasurer().measure(request).width == p.nodeLabels[i].width)
        }
        #expect(p.layout.width <= phone.budget(14.0))
    }

    @Test func aFailedSecondRoundMeasuresEverythingWithTheTestMeasurer() throws {
        let p = try planned(fanOut, CountingMeasurer(failOn: 2))
        #expect(p.report.measurerFallback)
        #expect(p.report.adaptations.contains(Adaptations.wrapLabels))
    }

    @Test func aTopDownDiagramIsNeverFlipped() throws {
        let p = try planned(fanOut, viewport: Viewport(WidthClass.of(160.0)))
        #expect(!p.report.adaptations.contains(Adaptations.flipDirection))
        #expect(!p.report.fits)
        #expect(p.direction == .tb)
    }

    @Test func theFlipHoldsWithThePriorAndWhileStreaming() throws {
        let roomy = Viewport(WidthClass.of(1000.0))
        #expect(!(try planned(wide, viewport: roomy).report.decision.flipped))
        #expect(try planned(wide, viewport: roomy, prior: .flippedDecision).report.decision.flipped)
        let huge = Viewport(WidthClass.of(4000.0), streaming: true)
        let held = try planned(wide, viewport: huge, prior: .flippedDecision)
        #expect(held.report.decision.flipped)
        #expect(held.report.layouts == 1)
        // Complete: it settles once, back as authored.
        let settled = try planned(wide, viewport: Viewport(WidthClass.of(4000.0)), prior: .flippedDecision)
        #expect(settled.report.adaptations.isEmpty)
    }

    @Test func theReadingOrderFollowsTheDrawnFlow() throws {
        let source = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C[Merge to main] --> D[Build the release] --> E[Ship it]\n"
        let scene = try #require(Merfolk().scene(.flowchart(try model(source)), TestTextMeasurer(), viewport: phone, policy: .adaptive).scene)
        #expect(scene.report.decision.flipped)
        #expect(scene.accessibilityOrder().prefix(5).map { $0.id } == ["node:A", "node:B", "node:C", "node:D", "node:E"])
    }

    /// A counter a `@Sendable` cancellation check can bump.
    private final class Counter: @unchecked Sendable {
        var value = 0
    }

    @Test func cancellingStopsTheAdaptivePlan() throws {
        let checks = Counter()
        let outcome = try plan(wide, control: Control(isCancelled: {
            checks.value += 1
            return checks.value > 3
        }))
        #expect(outcome.planned == nil)
        #expect(outcome.error == "stopped")
    }

    @Test func asAuthoredIgnoresTheViewport() throws {
        let m = try model(wide)
        let authored = try #require(Planner(Theme.neoLite).run(m, TestTextMeasurer(), viewport: phone).planned)
        let unbounded = try #require(Planner(Theme.neoLite).run(m, TestTextMeasurer()).planned)
        #expect(authored.report.adaptations.isEmpty)
        #expect(unbounded.layout.width == authored.layout.width)
        #expect(!authored.report.fits)
        #expect(unbounded.report.fits)
        // No break widths are asked for when nothing can adapt.
        #expect(authored.labels.requests.allSatisfy { !$0.reportBreaks })
    }
}
