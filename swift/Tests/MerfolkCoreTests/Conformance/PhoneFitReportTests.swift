import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

/// The planner's tier 1 on the Mermaid oracle corpus (`conformance/fixtures/mermaid-flowchart/`), at a
/// phone's 358-point content width (layout strategy doc, section 8, "Checks on adaptive output"):
/// how many flowcharts are readable (body text at least 11 points when the whole diagram fits the
/// width) as authored and adapted, and the invariants every adapted plan must keep.
///
/// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/PhoneFitReportTest.kt.
struct PhoneFitReportTests {
    private static func conformanceDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_DIR"] {
            return URL(fileURLWithPath: override)
        }
        return URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // Conformance
            .deletingLastPathComponent() // MerfolkCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("conformance")
    }

    @Test func oracleCorpusAt358() throws {
        let conformanceDir = Self.conformanceDir()
        let names = Fixtures.discover(conformanceDir).filter { $0.hasPrefix("mermaid-flowchart/") }
        try #require(!names.isEmpty, "no mermaid-flowchart fixtures")
        let report = try PhoneFit.run(conformanceDir, names)
        print(report.summary(Fixtures.language))
        let failures = report.failures.joined(separator: "\n")
        #expect(report.failures.isEmpty, "\(report.failures.count) phone-fit invariant(s) failed:\n\(failures)")
    }
}

/// Counts and checks for ``PhoneFitReportTests``.
enum PhoneFit {
    static let width = 358.0
    static let minText = 11.0

    struct Counts {
        var flowcharts = 0
        var authored = 0
        var adapted = 0
        var compact = 0
        var wrapped = 0
        var narrowed = 0
        var flipped = 0
    }

    struct Report {
        let all: Counts
        let agreeing: Counts
        let failures: [String]

        func summary(_ language: String) -> String {
            "phone fit at 358 pt (\(language)): \(all.flowcharts) flowcharts, readable as authored \(all.authored), adapted \(all.adapted) "
                + "(compact spacing \(all.compact), wrapped labels \(all.wrapped), narrowed nodes \(all.narrowed), flipped \(all.flipped)); "
                + "of the \(agreeing.flowcharts) agreeing with Mermaid: as authored \(agreeing.authored), adapted \(agreeing.adapted)"
        }
    }

    static func run(_ conformanceDir: URL, _ names: [String]) throws -> Report {
        var all = Counts()
        var agreeing = Counts()
        var failures: [String] = []
        let viewport = Viewport(WidthClass.of(width), minTextSize: minText)
        let readable = width * 14.0 / minText
        for name in names {
            let fixture = try Fixtures.load(conformanceDir, name)
            if fixture.mermaid != "accept" { continue }
            let source = try Fixtures.readText(fixture.dir.appendingPathComponent("source.mmd"))
            let merfolk = Merfolk(limits: fixture.limits)
            guard case .flowchart(let model) = merfolk.parse(source, mode: .lenient).model else { continue }
            if model.nodes.isEmpty { continue }
            let agrees = (try? MermaidOracle.evaluate(fixture).category) == MermaidOracle.agree
            guard let authored = merfolk.scene(.flowchart(model), TestTextMeasurer()).scene else { continue }
            guard let adapted = merfolk.scene(.flowchart(model), TestTextMeasurer(), viewport: viewport, policy: .adaptive).scene else {
                failures.append("\(name): no adapted scene")
                continue
            }
            check(name, model, authored, adapted, viewport, merfolk, &failures)
            func count(_ counts: inout Counts) {
                counts.flowcharts += 1
                if authored.width <= readable { counts.authored += 1 }
                if adapted.width <= readable { counts.adapted += 1 }
                if adapted.report.adaptations.contains(Adaptations.compactSpacing) { counts.compact += 1 }
                if adapted.report.adaptations.contains(Adaptations.wrapLabels) { counts.wrapped += 1 }
                if adapted.report.adaptations.contains(Adaptations.narrowNodes) { counts.narrowed += 1 }
                if adapted.report.adaptations.contains(Adaptations.flipDirection) { counts.flipped += 1 }
            }
            count(&all)
            if agrees { count(&agreeing) }
        }
        return Report(all: all, agreeing: agreeing, failures: failures)
    }

    private static func check(
        _ name: String, _ model: FlowchartModel, _ authored: Scene, _ adapted: Scene, _ viewport: Viewport, _ merfolk: Merfolk,
        _ failures: inout [String]
    ) {
        let r = adapted.report
        // Every element accounted for, in the same order.
        if authored.elements.map({ $0.id }) != adapted.elements.map({ $0.id }) { failures.append("\(name): the adapted scene's elements differ") }
        // At most two measure rounds, and six layouts plus the re-check.
        if r.measureRounds > 2 || r.layouts > 7 { failures.append("\(name): \(r.measureRounds) measure rounds, \(r.layouts) layouts") }
        if r.adaptations.contains(Adaptations.wrapLabels) != (r.wrappedLabels > 0) {
            failures.append("\(name): adaptations \(r.adaptations) with \(r.wrappedLabels) labels wrapped")
        }
        let narrowed = r.adaptations.contains(Adaptations.narrowNodes)
        if narrowed && !(r.wrapWidth.map { $0 < 120.0 } ?? false) { failures.append("\(name): narrowNodes with wrap width \(String(describing: r.wrapWidth))") }
        if (r.wrapWidth != nil) != (narrowed || r.wrappedLabels > 0) {
            failures.append("\(name): wrap width \(String(describing: r.wrapWidth)) with adaptations \(r.adaptations)")
        }
        checkOwnDirections(name, model, viewport, &failures)
        let budget = viewport.budget(14.0)
        if r.fits != (adapted.width <= budget) { failures.append("\(name): report says fits=\(r.fits) at width \(adapted.width)") }
        if authored.width <= budget && !r.adaptations.isEmpty { failures.append("\(name): fits as authored but adapted \(r.adaptations)") }
        // Never wider than as authored by more than the re-measure can move it.
        if adapted.width > authored.width + 1.0 { failures.append("\(name): adapted \(adapted.width) wider than authored \(authored.width)") }
        let flips = r.adaptations.contains(Adaptations.flipDirection)
        if flips && !(model.direction == .lr || model.direction == .rl) { failures.append("\(name): flipped a \(model.direction) diagram") }
        if flips && !r.fits { failures.append("\(name): flipped but does not fit") }
        if r.decision.flipped != flips { failures.append("\(name): decision \(r.decision) but adaptations \(r.adaptations)") }
        // Deterministic.
        let again = merfolk.scene(.flowchart(model), TestTextMeasurer(), viewport: viewport, policy: .adaptive).scene
        if again == nil || again?.width != adapted.width || again?.height != adapted.height { failures.append("\(name): not deterministic") }
        // No flip-flop between w and w × 1.15 with the prior decision passed: after going there and
        // back once, the decision stays put.
        let wider = Viewport(WidthClass.of(viewport.widthClass.floor * 1.15), minTextSize: viewport.minTextSize)
        var decision = r.decision
        var seen: [AdaptationDecision] = []
        for step in 0..<4 {
            let v = step % 2 == 0 ? wider : viewport
            guard let s = merfolk.scene(.flowchart(model), TestTextMeasurer(), viewport: v, policy: .adaptive, prior: decision).scene else { break }
            decision = s.report.decision
            seen.append(decision)
        }
        if seen.count == 4 && (seen[1] != seen[2] || seen[2] != seen[3]) {
            failures.append("\(name): flip-flops between \(viewport.widthClass) and \(wider.widthClass): \(seen)")
        }
        // While streaming, a flip holds (on a diagram that may turn: none of its clusters' own
        // directions is drawn as the top level).
        if (model.direction == .lr || model.direction == .rl) && !LayoutFlowchart.ownDirectionFollowsTop(model) {
            let streaming = Viewport(WidthClass.of(2048.0), minTextSize: viewport.minTextSize, streaming: true)
            let held = merfolk.scene(.flowchart(model), TestTextMeasurer(), viewport: streaming, policy: .adaptive, prior: .flippedDecision).scene
            if held == nil || !(held?.report.decision.flipped ?? false) { failures.append("\(name): a flip did not hold while streaming") }
        }
    }

    /// Every cluster with its own `direction` is drawn in the same direction adapted as authored.
    private static func checkOwnDirections(_ name: String, _ model: FlowchartModel, _ viewport: Viewport, _ failures: inout [String]) {
        if !model.clusters.contains(where: { $0.direction != nil }) { return }
        let planner = Planner(Theme.neoLite)
        guard let authored = planner.run(model, TestTextMeasurer()).planned else { return }
        guard let adapted = planner.run(model, TestTextMeasurer(), viewport: viewport, policy: .adaptive).planned else { return }
        for j in model.clusters.indices where model.clusters[j].direction != nil {
            let a = authored.layout.clusters[j].direction
            let b = adapted.layout.clusters[j].direction
            if a != b { failures.append("\(name): cluster \(model.clusters[j].id) drawn \(a) as authored but \(b) adapted") }
        }
    }
}
