import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../layout/FlipPolicyTest.kt.
// The flip rule every family shares (FlipPolicy.swift).
struct FlipPolicyTests {
    private let budget = 500.0
    private let flipped = AdaptationDecision.flippedDecision

    @Test func withNoPriorALayoutThatFitsIsKeptAndOneThatDoesNotTriesTheTurn() {
        for prior in [nil, AdaptationDecision.none] {
            let p = FlipPolicy.of(canFlip: true, budget: budget, streaming: false, prior: prior)
            #expect(!p.priorFlipped)
            #expect(!p.holds)
            #expect(p.keeps(500.0))
            #expect(!p.tries(500.0))
            #expect(!p.keeps(501.0))
            #expect(p.tries(501.0))
            // The family's test: fits the budget, or narrower than the layout not turned.
            #expect(p.fits(500.0))
            #expect(!p.fits(501.0))
            #expect(p.narrower(599.0, 600.0))
            #expect(!p.narrower(600.0, 600.0))
            #expect(!p.turnsBack(400.0))
        }
    }

    @Test func aTurnedDiagramStaysTurnedWhileItFitsWithTheHysteresis() {
        let p = FlipPolicy.of(canFlip: true, budget: budget, streaming: false, prior: flipped)
        #expect(p.priorFlipped)
        #expect(!p.holds)
        #expect(p.turnBar == budget * 1.15)
        // A turned layout up to 15% over the budget stays.
        #expect(p.fits(budget * 1.15))
        #expect(!p.fits(budget * 1.15 + 1.0))
        // Narrower: a turned layout up to 15% wider than the one not turned stays.
        #expect(p.narrower(600.0 * 1.15 - 1.0, 600.0))
        #expect(!p.narrower(600.0 * 1.15, 600.0))
    }

    @Test func theHysteresisBandKeepsTheTurnUntilTheLayoutNotTurnedFitsWithRoomToSpare() {
        let p = FlipPolicy.of(canFlip: true, budget: budget, streaming: false, prior: flipped)
        let stay = budget / 1.15
        #expect(p.stayBar == stay)
        // Fits the budget, but not 15% under it: the turn is tried again.
        #expect(!p.keeps(stay + 1.0))
        #expect(p.tries(stay + 1.0))
        #expect(!p.keeps(budget))
        // With room to spare: turned back.
        #expect(p.keeps(stay))
        #expect(!p.tries(stay))
    }

    @Test func aTurnThatCannotStayTurnsBackWhenTheLayoutNotTurnedFitsAtAll() {
        let p = FlipPolicy.of(canFlip: true, budget: budget, streaming: false, prior: flipped)
        #expect(p.turnsBack(budget))
        #expect(!p.turnsBack(budget + 1.0))
    }

    @Test func aTurnHoldsWhileStreamingWhateverTheWidths() {
        let p = FlipPolicy.of(canFlip: true, budget: budget, streaming: true, prior: flipped)
        #expect(p.holds)
        #expect(!p.keeps(1.0))
        #expect(p.tries(1.0))
        #expect(p.narrower(10_000.0, 1.0))
        // Streaming with no earlier turn holds nothing.
        let fresh = FlipPolicy.of(canFlip: true, budget: budget, streaming: true, prior: nil)
        #expect(!fresh.holds)
        #expect(fresh.keeps(budget))
    }

    @Test func aDiagramThatCannotTurnOrAnUnboundedWidthIgnoresThePrior() {
        let policies = [
            FlipPolicy.of(canFlip: false, budget: budget, streaming: true, prior: flipped),
            FlipPolicy.of(canFlip: true, budget: Double.infinity, streaming: true, prior: flipped),
        ]
        for p in policies {
            #expect(!p.canFlip)
            #expect(!p.priorFlipped)
            #expect(!p.holds)
            #expect(!p.tries(1e9))
            #expect(!p.turnsBack(1.0))
        }
        #expect(FlipPolicy.of(canFlip: false, budget: budget, streaming: false, prior: flipped).stayBar == budget)
    }

    @Test func theFamiliesSayWhichDiagramsMayTurn() throws {
        struct NoModel: Error {}
        func can(_ source: String) throws -> Bool {
            guard let model = Merfolk().parse(source).model else { throw NoModel() }
            return FlipPolicy.canFlip(model)
        }
        #expect(try can("flowchart LR\n  A --> B\n"))
        #expect(try can("flowchart RL\n  A --> B\n"))
        #expect(!(try can("flowchart TD\n  A --> B\n")))
        // A cluster's own direction an edge crosses is drawn as the top level: the top level stays.
        #expect(!(try can("flowchart LR\n  subgraph S\n    direction TB\n    A --> B\n  end\n  B --> C\n")))
        #expect(try can("stateDiagram-v2\n  direction LR\n  A --> B\n"))
        #expect(!(try can("stateDiagram-v2\n  A --> B\n")))
        #expect(try can("classDiagram\n  direction LR\n  A --> B\n"))
        #expect(try can("requirementDiagram\n  direction LR\n  requirement r {\n  id: 1\n  }\n"))
        #expect(try can("gitGraph\n  commit\n"))
        #expect(!(try can("gitGraph TB:\n  commit\n")))
        #expect(try can("timeline\n  2024 : a\n"))
        #expect(try can("architecture-beta\n  service a(server)[A]\n  service b(server)[B]\n"))
        #expect(!(try can("architecture-beta\n  service a(server)[A]\n")))
        #expect(try can("mindmap\n  root\n    child\n"))
        #expect(!(try can("mindmap\n  root\n")))
        #expect(!(try can("pie\n  \"a\" : 1\n")))
        #expect(!(try can("sequenceDiagram\n  A->>B: hi\n")))
    }
}
