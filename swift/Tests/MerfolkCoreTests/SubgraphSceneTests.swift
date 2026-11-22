import Testing
@_spi(Preview) @testable import MerfolkCore

// Until the milestone 2 layout draws clusters, Merfolk.scene draws a model with clusters as its nodes
// and the edges between nodes, with an MF2007 note. Same cases as kotlin/merfolk-core/src/test/.../SubgraphSceneTest.kt.
//
// Kotlin's assertSame on the model becomes an equality check, since FlowchartModel is a value type here.
struct SubgraphSceneTests {
    private struct NoModel: Error {}

    private func flowchart(_ result: ParseResult) throws -> FlowchartModel {
        guard case .flowchart(let m) = result.model else { throw NoModel() }
        return m
    }

    @Test func clustersAndTheirEdgesAreLeftOutWithANote() throws {
        let merfolk = Merfolk()
        let model = try flowchart(merfolk.parse("flowchart LR\nsubgraph A\na1\nend\nsubgraph B\nb1\nend\nstart --> A\nA --> B\na1 --> b1"))
        let result = merfolk.scene(.flowchart(model), TestTextMeasurer())
        let scene = try #require(result.scene)
        #expect(scene.elements.map(\.id) == ["node:a1", "node:b1", "node:start", "edge:a1->b1#0"])
        #expect(result.diagnostics.count == 1)
        let note = try #require(result.diagnostics.first)
        #expect(note.code == .subgraphsNotDrawn)
        #expect(note.severity == .info)
        #expect(note.message == "Subgraphs are not drawn yet; left out: 2 subgraphs, 2 edges to or from them")
        #expect(note.range == model.clusters[0].range)
    }

    @Test func aModelWithoutClustersIsDrawnAsBefore() throws {
        let merfolk = Merfolk()
        let model = try flowchart(merfolk.parse("flowchart TD\na --> b"))
        #expect(Merfolk.withoutClusters(model) == model)
        #expect(merfolk.scene(.flowchart(model), TestTextMeasurer()).diagnostics == [])
    }
}
