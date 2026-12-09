package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The mermaidDb stage's own rules. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/Conformance/MermaidOracleTests.swift.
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
        assertEquals(listOf("edges[0].type: Mermaid arrow_cross, merfolk heads none and arrow"), compare(base.replace("arrow_point", "arrow_cross")).problems)
        assertEquals(listOf("edges[0].length: Mermaid 2, merfolk 1"), compare(base.replace("\"length\": 1", "\"length\": 2")).problems)
        assertEquals(listOf("edges[0].label: Mermaid none, merfolk \"go\""), compare(base.replace("\"go\"", "\"\"")).problems)
        assertEquals(listOf("edges[0].id: Mermaid \"L_A_B_2\", merfolk \"L_A_B_0\""), compare(base.replace("L_A_B_0", "L_A_B_2")).problems)
        assertEquals(listOf("edges[0].stroke: Mermaid invisible, merfolk solid"), compare(base.replace("normal", "invisible")).problems)
    }

    private val marked = Merfolk().parse(
        "graph LR\nA e1@<-.-> B\nA x--x B\nA --o B\ne1@{ animate: true, curve: linear }\n", ParseMode.STRICT,
    ).model as FlowchartModel
    private val markedDb = """{"classDefs": [], "diagramType": "flowchart-v2", "direction": "LR", "edges": [""" +
        """{"animate": true, "end": "B", "id": "e1", "interpolate": "linear", "isUserDefinedId": true, "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "dotted", "type": "double_arrow_point"}, """ +
        """{"end": "B", "id": "L_A_B_2", "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "double_arrow_cross"}, """ +
        """{"end": "B", "id": "L_A_B_3", "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "arrow_circle"}], """ +
        """"subgraphs": [], "vertices": [{"id": "A", "label": "A", "labelType": "text", "shape": null}, {"id": "B", "label": "B", "labelType": "text", "shape": null}]}"""

    private fun compareMarked(db: String): List<String> {
        val c = MermaidOracle.Comparison()
        MermaidOracle.compareModel(Json.parse(db) as JsonObject, marked, c)
        return c.problems
    }

    @Test
    fun comparesEdgeMarksIdsAndData() {
        assertEquals(emptyList(), compareMarked(markedDb))
        assertEquals(
            listOf("edges[1].type: Mermaid double_arrow_circle, merfolk heads cross and cross"),
            compareMarked(markedDb.replace("double_arrow_cross", "double_arrow_circle")),
        )
        assertEquals(
            listOf("edges[0].isUserDefinedId: Mermaid false, merfolk true"),
            compareMarked(markedDb.replace("\"isUserDefinedId\": true, ", "")),
        )
        assertEquals(listOf("edges[0].animate: Mermaid false, merfolk true"), compareMarked(markedDb.replace("\"animate\": true, ", "")))
        assertEquals(
            listOf("edges[0].interpolate: Mermaid basis, merfolk linear"),
            compareMarked(markedDb.replace("\"linear\"", "\"basis\"")),
        )
        assertEquals(
            listOf("edges[2].animation: Mermaid fast, merfolk null"),
            compareMarked(markedDb.replace("\"id\": \"L_A_B_3\"", "\"animation\": \"fast\", \"id\": \"L_A_B_3\"")),
        )
        // Values as FlowDB holds them: JavaScript's truthiness and String() decide.
        assertEquals(emptyList(), compareMarked(markedDb.replace("\"animate\": true", "\"animate\": \"yes\"")))
        assertEquals(listOf("edges[0].animate: Mermaid false, merfolk true"), compareMarked(markedDb.replace("\"animate\": true", "\"animate\": 0")))
        for (falsy in listOf("0", "false", "\"\"", "null")) {
            assertEquals(emptyList(), compareMarked(markedDb.replace("\"id\": \"L_A_B_3\"", "\"animation\": $falsy, \"id\": \"L_A_B_3\"")))
        }
        assertEquals(
            listOf("edges[2].animation: Mermaid 1e+21, merfolk null"),
            compareMarked(markedDb.replace("\"id\": \"L_A_B_3\"", "\"animation\": 1e+21, \"id\": \"L_A_B_3\"")),
        )
        assertEquals(
            listOf("edges[0].interpolate: Mermaid a,,b, merfolk linear"),
            compareMarked(markedDb.replace("\"linear\"", "[\"a\", null, \"b\"]")),
        )
    }

    @Test
    fun anythingElseMermaidRecordedIsADifference() {
        assertEquals(
            listOf("vertices[0].dir: not modelled by merfolk"),
            compare(base.replace("\"shape\": \"square\"", "\"shape\": \"square\", \"dir\": \"LR\"")).problems,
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
        // merfolk's label holds HTML the DOMPurify model does not reach: `html-label`.
        val html = MermaidOracle.Comparison()
        html.string("label", "a", "<p>a")
        html.strings("labels", listOf("a", "b"), listOf("a", "<table>b"))
        assertEquals(listOf("label", "labels"), html.problems)
        assertTrue(html.htmlOnly)
        // Within the model, a difference DOMPurify does not explain is a real one, HTML or not.
        val escaped = compare(base.replace("x<br>y", "x&lt;br&gt;y"))
        assertEquals(listOf("vertices[0].label: Mermaid \"x&lt;br&gt;y\", merfolk \"x\\ny\""), escaped.problems)
        assertEquals(false, escaped.htmlOnly)
        val other = compare(base.replace("\"label\": \"B\"", "\"label\": \"C\""))
        assertEquals(listOf("vertices[1].label: Mermaid \"C\", merfolk \"B\""), other.problems)
        assertEquals(false, other.htmlOnly)
        val sanitized = MermaidOracle.Comparison()
        sanitized.string("label", "&lt;b", "<a")
        assertEquals(false, sanitized.htmlOnly)
    }

    @Test
    fun labelsAgreeAsDomPurifyWritesThem() {
        val c = MermaidOracle.Comparison()
        c.string("relation title", "&lt; owns", "< owns")
        c.string("node descr", "grand<br>child 6", "grand<br/>child 6")
        c.string("subgraph title", "e2e/diagrams//", "e2e/diagrams/<diagram-type>/")
        c.string("vertex label", "<a href=\"u\">AAA</a>", "<a href='u'>AAA</a>")
        c.strings("sections", listOf("&lt;1", "b"), listOf("<1", "b"))
        // A `<br>` merfolk drew as a line break was a `<` DOMPurify saw: no shortcut.
        c.string("edge label", "a\nb &amp; c", "a\nb & c", sawTag = true)
        assertEquals(emptyList(), c.problems)
        // Without one, DOMPurify returns a string with no `<` as it is.
        val shortcut = MermaidOracle.Comparison()
        shortcut.string("label", "a &amp; b", "a & b")
        assertEquals(listOf("label"), shortcut.problems)
        assertEquals(false, shortcut.htmlOnly)
    }

    @Test
    fun domPurifyModel() {
        for ((input, output) in DOM_PURIFY) assertEquals(output, DomPurify.sanitize(input), input)
        for (input in OUTSIDE_THE_MODEL) assertNull(DomPurify.sanitize(input), input)
        assertEquals("a\nb", DomPurify.sanitize("a\nb", true))
        assertEquals("x &amp; y", DomPurify.sanitize("x & y", true))
        assertTrue(DomPurify.allowedUri("https://x"))
        assertTrue(DomPurify.allowedUri("#x"))
        assertTrue(DomPurify.allowedUri("page.html"))
        assertEquals(false, DomPurify.allowedUri("java\nscript:x"))
        assertEquals(false, DomPurify.allowedUri(""))
        assertTrue(DomPurify.breakout("a</TITLE"))
        assertEquals(false, DomPurify.breakout("a<b>"))
    }

    // Each input and what Mermaid 12.2.0's sanitizeText (DOMPurify 3.5.1 under jsdom 25.0.1, as
    // tools/oracle runs it) returned for it.
    private val DOM_PURIFY = listOf(
        "a && b" to "a && b",
        "a &amp; b" to "a &amp; b",
        "< owns" to "&lt; owns",
        "<" to "&lt;",
        "<11" to "&lt;11",
        "if n < 0" to "if n &lt; 0",
        "5 > 3 && 2 < 4" to "5 &gt; 3 &amp;&amp; 2 &lt; 4",
        "a &amp; b <" to "a &amp; b &lt;",
        "&lt; &gt; &quot; &apos; &nbsp; <" to "&lt; &gt; \" ' &nbsp; &lt;",
        "a b <" to "a&nbsp;b &lt;",
        "e2e/diagrams/<diagram-type>/" to "e2e/diagrams//",
        "<x-y class=\"c\">in</x-y> out" to "in out",
        "<foo:bar>x</foo:bar>" to "x",
        "grand<br/>child 6" to "grand<br>child 6",
        "a<br>b<BR />c</br>d" to "a<br>b<br>c<br>d",
        "<img src='https://mermaid.js.org/mermaid-logo.svg'> more text <img src='x'>" to
            "<img src=\"https://mermaid.js.org/mermaid-logo.svg\"> more text <img src=\"x\">",
        "<a href='javascript#9;t#colon;alert(document.location)'>AAA</a>" to "<a href=\"javascript#9;t#colon;alert(document.location)\">AAA</a>",
        "<a href='javascript:alert(1)'>AAA</a>" to "<a>AAA</a>",
        "<a href=\" java\tscript:x\">t</a>" to "<a>t</a>",
        "<a href=\"mailto:x@y\">m</a>" to "<a href=\"mailto:x@y\">m</a>",
        "<a href=\"HTTPS://x\">h</a>" to "<a href=\"HTTPS://x\">h</a>",
        "<a href=\"foo+bar:x\">f</a>" to "<a>f</a>",
        "<a href=\"data:text/html,x\">d</a>" to "<a>d</a>",
        "<img src=\"data:image/png;base64,xx\">" to "<img src=\"data:image/png;base64,xx\">",
        "<a href=\"#top\">t</a>" to "<a href=\"#top\">t</a>",
        "<a href=\"/p?q=1&amp;r=2\">r</a>" to "<a href=\"/p?q=1&amp;r=2\">r</a>",
        "<a href=\"\">e</a>" to "<a href=\"\">e</a>",
        "<b onclick=\"x\" class=\"c\" data-x=1 aria-label=a title=\"a & b\" style=\"color:red\">t</b>" to
            "<b class=\"c\" data-x=\"1\" aria-label=\"a\" title=\"a &amp; b\" style=\"color:red\">t</b>",
        "<B CLASS=x>T</B>" to "<b class=\"x\">T</b>",
        "<i title=\"a\"onclick=x>t</i>" to "<i title=\"a\">t</i>",
        "<b title=a title=b>t</b>" to "<b title=\"a\">t</b>",
        "<span title=' padded '>t</span>" to "<span title=\"padded\">t</span>",
        "<span title='a\"b'>t</span>" to "<span title=\"a&quot;b\">t</span>",
        "<span title='a<b>c'>t</span>" to "<span title=\"a<b>c\">t</span>",
        "<span title='x-->'>t</span>" to "<span>t</span>",
        "<span title='a/>b'>t</span>" to "<span title=\"a/>b\">t</span>",
        "<span class='a b'>t</span>" to "<span class=\"a&nbsp;b\">t</span>",
        "<img src=x onerror=alert(1)//>" to "<img src=\"x\">",
        "<b hidden>x</b>" to "<b hidden=\"\">x</b>",
        "x<b>y" to "x<b>y</b>",
        "x</b>y" to "xy",
        "x<b>y</i>z</b>" to "x<b>yz</b>",
        "<b><i>x</i></b>" to "<b><i>x</i></b>",
        "<!-- c -->x" to "x",
        "<!-->x" to "x",
        "<!--->x" to "x",
        "a<!-- b --!>c" to "ac",
        "<?x?>y" to "y",
        "</ x>y" to "y",
        "</>y" to "y",
        "a<b" to "a",
        "a<b c=\"d" to "a",
        "</pre" to "",
        "<pre" to "",
        " <b>lead</b>" to " <b>lead</b>",
        "a\r\nb\rc <b>" to "a\nb\nc <b></b>",
        "<div>a\nb</div>" to "<div>a\nb</div>",
        "<u>x</u><s>x</s><sub>x</sub><sup>x</sup><em>x</em><strong>x</strong><code>x</code><font color=red>x</font>" +
            "<small>x</small><mark>x</mark><q>x</q><kbd>x</kbd><wbr><hr>" to
            "<u>x</u><s>x</s><sub>x</sub><sup>x</sup><em>x</em><strong>x</strong><code>x</code><font color=\"red\">x</font>" +
            "<small>x</small><mark>x</mark><q>x</q><kbd>x</kbd><wbr><hr>",
        "<b>x</b> & y" to "<b>x</b> &amp; y",
        "<a><b>x</b></a><a>y</a>" to "<a><b>x</b></a><a>y</a>",
        "<span data-é=1 data-=2 aria-x.y=3>t</span>" to "<span data-é=\"1\">t</span>",
    )

    // Labels with HTML the model leaves out: tree-construction rules (`p`, tables, misnested tags,
    // `<a>` in `<a>`), elements it does not list, named references beyond the six it reads,
    // `<!DOCTYPE`, `id`, `name` and `target`, and a NUL.
    private val OUTSIDE_THE_MODEL = listOf(
        "<p>a<p>b", "<table><td>x</td></table>", "<b><i>x</b></i>", "<a>x<a>y", "<x>y", "<script>x</script>", "<title>t</title>",
        "<svg></svg>", "&copy; <b>", "&amp <b>", "&#60; <b>", "<!DOCTYPE html>x", "<b id=x>t</b>", "<b name=x>t</b>",
        "<a target=_blank>t</a>", "<b xlink:href=x>t</b>", "a\u0000<b>", "<annotation-xml>x</annotation-xml>",
    )

    private fun category(source: String): String = MermaidOracle.rejectCategory(source, Merfolk().parse(source, ParseMode.STRICT).diagnostics)

    @Test
    fun rejectCategories() {
        assertEquals("unsupported-edge", category("graph TD\nA x-- t --> B\n"))
        assertEquals("unsupported-shape-data", category("graph TD\nA@{ label: [x] }\n"))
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
