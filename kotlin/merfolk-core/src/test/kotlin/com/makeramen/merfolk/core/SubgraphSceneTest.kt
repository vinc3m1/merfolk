package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

// Until the milestone 2 layout draws clusters, Merfolk.scene draws a model with clusters as its nodes
// and the edges between nodes, with an MF2007 note. Same cases as swift/Tests/MerfolkCoreTests/SubgraphSceneTests.swift.
class SubgraphSceneTest {
    @Test
    fun clustersAndTheirEdgesAreLeftOutWithANote() {
        val merfolk = Merfolk()
        val model = merfolk.parse("flowchart LR\nsubgraph A\na1\nend\nsubgraph B\nb1\nend\nstart --> A\nA --> B\na1 --> b1").model as FlowchartModel
        val result = merfolk.scene(model, TestTextMeasurer())
        val scene = assertNotNull(result.scene)
        assertEquals(listOf("node:a1", "node:b1", "node:start", "edge:a1->b1#0"), scene.elements.map { it.id })
        assertEquals(1, result.diagnostics.size)
        val note = result.diagnostics[0]
        assertEquals(DiagnosticCode.SUBGRAPHS_NOT_DRAWN, note.code)
        assertEquals(Severity.INFO, note.severity)
        assertEquals("Subgraphs are not drawn yet; left out: 2 subgraphs, 2 edges to or from them", note.message)
        assertEquals(model.clusters[0].range, note.range)
    }

    @Test
    fun aModelWithoutClustersIsDrawnAsBefore() {
        val merfolk = Merfolk()
        val model = merfolk.parse("flowchart TD\na --> b").model as FlowchartModel
        assertSame(model, Merfolk.withoutClusters(model))
        assertEquals(emptyList(), merfolk.scene(model, TestTextMeasurer()).diagnostics)
    }
}
