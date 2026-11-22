package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// The mermaidDb stage's own rules. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/MermaidOracleTests.swift.
class MermaidOracleTest {
    @Test
    fun lineBreaks() {
        assertEquals("a\nb\nc\nd", MermaidOracle.lineBreaks("a<br>b<BR/>c<br \t/>d"))
        assertEquals("a<br x>b<b>", MermaidOracle.lineBreaks("a<br x>b<b>"))
        assertEquals("plain", MermaidOracle.lineBreaks("plain"))
    }

    private val model = Merfolk().parse("graph LR\nA[x<br>y] -- go --> B((B))\n", ParseMode.STRICT).model as FlowchartModel
    private val vertices =
        """[{"id": "A", "label": "x<br>y", "labelType": "text", "shape": "square"}, {"id": "B", "label": "B", "labelType": "text", "shape": "circle"}]"""
    private val edge =
        """{"end": "B", "id": "L_A_B_0", "label": "go", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "arrow_point"}"""
    private val base = """{"classDefs": [], "diagramType": "flowchart-v2", "direction": "LR", "edges": [$edge], "subgraphs": [], "vertices": $vertices}"""

    private val subgraph = """{"dir": "TD", "id": "s", "labelType": "text", "nodes": ["B", "A", "t"], "title": "x<br>y"}"""

    private fun compare(db: String): MermaidOracle.Comparison {
        val c = MermaidOracle.Comparison()
        MermaidOracle.compareModel(Json.parse(db) as JsonObject, model, c)
        return c
    }

    @Test
    fun comparesTheModelMerfolkHas() {
        assertEquals(emptyList(), compare(base).problems)
        assertEquals(listOf("direction: Mermaid TB, merfolk LR"), compare(base.replace("\"LR\"", "\"TB\"")).problems)
        assertEquals(listOf("vertices[1].shape: Mermaid doublecircle, merfolk circle"), compare(base.replace("\"circle\"", "\"doublecircle\"")).problems)
        assertEquals(listOf("edges[0].type: Mermaid arrow_cross, merfolk head arrow"), compare(base.replace("arrow_point", "arrow_cross")).problems)
        assertEquals(listOf("edges[0].length: Mermaid 2, merfolk 1"), compare(base.replace("\"length\": 1", "\"length\": 2")).problems)
        assertEquals(listOf("edges[0].label: Mermaid none, merfolk \"go\""), compare(base.replace("\"go\"", "\"\"")).problems)
    }

    @Test
    fun anythingElseMermaidRecordedIsADifference() {
        assertEquals(
            listOf("vertices[0].icon: not modelled by merfolk"),
            compare(base.replace("\"shape\": \"square\"", "\"shape\": \"square\", \"icon\": \"fa:fa-car\"")).problems,
        )
        assertEquals(listOf("subgraphs: Mermaid has 1, merfolk models none"), compare(base.replace("\"subgraphs\": []", "\"subgraphs\": [$subgraph]")).problems)
        assertEquals(listOf("title: not modelled by merfolk"), compare(base.replace("{\"classDefs\"", "{\"title\": \"t\", \"classDefs\"")).problems)
    }

    @Test
    fun comparesStylesClicksAndAccessibility() {
        // The model has none of them, so each one Mermaid recorded is a difference.
        assertEquals(
            listOf("vertices[0].classes: Mermaid [\"c\"], merfolk []"),
            compare(base.replace("\"shape\": \"square\"", "\"shape\": \"square\", \"classes\": [\"c\"]")).problems,
        )
        assertEquals(
            listOf("vertices[0].link: Mermaid \"x.html\", merfolk none"),
            compare(base.replace("\"shape\": \"square\"", "\"shape\": \"square\", \"link\": \"x.html\"")).problems,
        )
        assertEquals(
            listOf("edges[0].style: Mermaid [\"stroke:red\", \"fill:none\"], merfolk []"),
            compare(base.replace("\"type\": \"arrow_point\"", "\"type\": \"arrow_point\", \"style\": [\"stroke:red\", \"fill:none\"]")).problems,
        )
        assertEquals(listOf("accTitle: Mermaid \"t\", merfolk none"), compare(base.replace("{\"classDefs\"", "{\"accTitle\": \"t\", \"classDefs\"")).problems)
        assertEquals(
            listOf("classDefs: Mermaid has 1, merfolk 0"),
            compare(base.replace("\"classDefs\": []", "\"classDefs\": [{\"id\": \"c\", \"styles\": [\"fill:red\"], \"textStyles\": []}]")).problems,
        )
        assertEquals(
            listOf("vertices[0].label: Mermaid has a Markdown string, merfolk plain text"),
            compare(base.replace("\"labelType\": \"text\", \"shape\": \"square\"", "\"labelType\": \"markdown\", \"shape\": \"square\"")).problems,
        )
        // And a model that has them matches.
        val styled = Merfolk().parse(
            "graph LR\nA:::c --> B\nclassDef c fill:red\nstyle B stroke:blue\nlinkStyle 0 stroke:red\nclick A \"x.html\" \"tip\"\naccTitle: t\n",
            ParseMode.STRICT,
        ).model as FlowchartModel
        val db = """{"accTitle": "t", "classDefs": [{"id": "c", "styles": ["fill:red"], "textStyles": []}], "diagramType": "flowchart-v2",
            "direction": "LR", "edges": [{"end": "B", "id": "L_A_B_0", "label": "", "labelType": "text", "length": 1, "start": "A",
            "stroke": "normal", "style": ["stroke:red", "fill:none"], "type": "arrow_point"}], "subgraphs": [],
            "vertices": [{"classes": ["c", "clickable"], "id": "A", "label": "A", "labelType": "text", "link": "x.html", "shape": null,
            "tooltip": "tip"}, {"id": "B", "label": "B", "labelType": "text", "shape": null, "styles": ["stroke:blue"]}]}"""
        val c = MermaidOracle.Comparison()
        MermaidOracle.compareModel(Json.parse(db) as JsonObject, styled, c)
        assertEquals(emptyList(), c.problems)
    }

    private val cluster = MermaidOracle.Cluster("s", "x\ny", "TB", listOf("node:A", "node:B", "cluster:t"))

    private fun subgraphs(json: String, clusters: List<MermaidOracle.Cluster>): List<String> {
        val c = MermaidOracle.Comparison()
        MermaidOracle.compareSubgraphs((Json.parse(json) as JsonArray).items, clusters, c)
        return c.problems
    }

    @Test
    fun comparesSubgraphsWithClusters() {
        val one = "[$subgraph]"
        assertEquals(emptyList(), subgraphs(one, listOf(cluster)))
        assertEquals(emptyList(), subgraphs("[]", emptyList()))
        assertEquals(listOf("subgraphs: Mermaid has 1, merfolk models none"), subgraphs(one, emptyList()))
        assertEquals(listOf("subgraphs: Mermaid has 1, merfolk 2"), subgraphs(one, listOf(cluster, cluster)))
        assertEquals(listOf("subgraphs[0].id: Mermaid \"r\", merfolk \"s\""), subgraphs(one.replace("\"s\"", "\"r\""), listOf(cluster)))
        assertEquals(listOf("subgraphs[0].title: Mermaid \"z\", merfolk \"x\\ny\""), subgraphs(one.replace("x<br>y", "z"), listOf(cluster)))
        assertEquals(listOf("subgraphs[0].dir: Mermaid LR, merfolk TB"), subgraphs(one.replace("\"TD\"", "\"LR\""), listOf(cluster)))
        assertEquals(listOf("subgraphs[0].dir: Mermaid null, merfolk TB"), subgraphs(one.replace("\"TD\"", "null"), listOf(cluster)))
        assertEquals(
            listOf("subgraphs[0].nodes: Mermaid [\"B\", \"A\", \"u\"], merfolk [\"A\", \"B\", \"t\"]"),
            subgraphs(one.replace("\"t\"]", "\"u\"]"), listOf(cluster)),
        )
        assertEquals(listOf("subgraphs[0].classes: Mermaid [\"c\"], merfolk []"), subgraphs(one.replace("{\"dir\"", "{\"classes\": [\"c\"], \"dir\""), listOf(cluster)))
        assertEquals(
            listOf("subgraphs[0].title: Mermaid has a Markdown string, merfolk plain text"),
            subgraphs(one.replace("\"text\"", "\"markdown\""), listOf(cluster)),
        )
    }

    @Test
    fun aVertexNamedLikeASubgraphIsTheCluster() {
        val sVertex = """{"id": "s", "label": "s", "labelType": "text", "shape": null}"""
        val db = base.replace("\"subgraphs\": []", "\"subgraphs\": [$subgraph]").replace("\"vertices\": [", "\"vertices\": [$sVertex, ")
        assertEquals(listOf("subgraphs: Mermaid has 1, merfolk models none"), compare(db).problems)
    }

    @Test
    fun labelsThatDifferAroundHtmlAreHtmlLabels() {
        val html = compare(base.replace("x<br>y", "x&lt;br&gt;y"))
        assertEquals(listOf("vertices[0].label: Mermaid \"x&lt;br&gt;y\", merfolk \"x\\ny\""), html.problems)
        assertTrue(html.htmlOnly)
        val other = compare(base.replace("\"label\": \"B\"", "\"label\": \"C\""))
        assertEquals(listOf("vertices[1].label: Mermaid \"C\", merfolk \"B\""), other.problems)
        assertEquals(false, other.htmlOnly)
    }

    private fun category(source: String): String = MermaidOracle.rejectCategory(source, Merfolk().parse(source, ParseMode.STRICT).diagnostics)

    @Test
    fun rejectCategories() {
        assertEquals("unsupported-shape", category("graph TD\nA[[x]]\n"))
        assertEquals("unsupported-edge", category("graph TD\nA --x B\n"))
        assertEquals("unsupported-node-list", category("graph TD\nA & B --> C\n"))
        assertEquals("unsupported-shape-data", category("graph TD\nA@{ shape: rect }\n"))
        assertEquals("unsupported-frontmatter", category("---\ntitle: &t t\n---\ngraph TD\nA\n"))
        assertEquals("bug-rejects-valid", category("graph TD\nA[]\n"))
    }

    private fun fixture(pendingIn: List<String>, pendingReason: Map<String, String>): Fixtures.Fixture =
        Fixtures.Fixture("f", java.io.File("."), listOf(MermaidOracle.STAGE), pendingIn, "accept", null, com.makeramen.merfolk.core.Limits(), pendingReason)

    @Test
    fun aPendingFixtureRecordsItsCategoryPerLanguage() {
        val both = listOf("kotlin", "swift")
        assertEquals(null, MermaidOracle.staleReason(fixture(both, mapOf("kotlin" to "unsupported-edge", "swift" to "unsupported-edge")), "unsupported-edge"))
        assertEquals(null, MermaidOracle.staleReason(fixture(listOf("swift"), mapOf("swift" to "unsupported-edge")), "bug-model-differs"))
        val other = if (Fixtures.LANGUAGE == "kotlin") "swift" else "kotlin"
        val ahead = fixture(both, mapOf(Fixtures.LANGUAGE to "unsupported-subgraph", other to "unsupported-subgraph"))
        assertEquals(
            "pendingReason.${Fixtures.LANGUAGE} is unsupported-subgraph but the category is now bug-model-differs; " +
                "run the ${Fixtures.LANGUAGE} regenerator and review the change",
            MermaidOracle.staleReason(ahead, "bug-model-differs"),
        )
    }
}
