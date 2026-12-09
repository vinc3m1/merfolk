package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// DiagramType, ElementRole and DiagramSummary: one source of each family. DiagramTypeTests.swift
// pins the same sources to the same answers.
class DiagramTypeTest {
    private fun model(source: String): DiagramModel = Merfolk().parse(source, ParseMode.LENIENT).model ?: fail("no model: $source")

    private fun scene(model: DiagramModel): Scene = Merfolk().scene(model, TestTextMeasurer()).scene ?: fail("no scene")

    @Test
    fun everyFamilyHasItsTypeRolesAndSummary() {
        val failures = ArrayList<String>()
        for (case in SummaryCases.CASES) {
            val m = model(case.source)
            val type = m.diagramType
            if (type.name != case.type) failures.add("${case.type}: type ${type.name}")
            val s = scene(m)
            val roles = s.accessibilityOrder().map { ElementRole.of(type, it.kind, it.id).name }.distinct().joinToString(" ")
            if (roles != case.roles) failures.add("${case.type}: roles '$roles'")
            val summary = DiagramSummary.of(type, s).text
            if (summary != case.summary) failures.add("${case.type}: summary '$summary'")
        }
        assertEquals(emptyList(), failures)
        // One case for each family of the registry.
        assertEquals(Families.ALL.map { it.diagramType.name }.sorted(), SummaryCases.CASES.map { it.type }.distinct().sorted())
    }

    @Test
    fun unknownNamesStayOpen() {
        val t = DiagramType("not-a-family")
        assertEquals("Diagram", t.displayName)
        assertEquals(DiagramType("not-a-family"), t)
        assertEquals(ElementRole("circle"), ElementRole.of(t, ElementKind.NODE, "circle:a"))
        assertEquals(ElementRole.NODE, ElementRole.of(t, ElementKind.NODE, "node:a"))
        assertEquals(ElementRole.SUBGRAPH, ElementRole.of(t, ElementKind.CLUSTER, "cluster:a"))
        // An id with no colon is all prefix.
        assertEquals(ElementRole("plain"), ElementRole.of(t, ElementKind.NODE, "plain"))
        assertEquals("circle", ElementRole("circle").displayName)
        assertEquals(
            listOf("connection", "group", "composite state", "relationship", "slice"),
            listOf(ElementRole.EDGE, ElementRole.SUBGRAPH, ElementRole.COMPOSITE_STATE, ElementRole.REL, ElementRole.SLICE).map { it.displayName },
        )
    }

    @Test
    fun countsUseSingularAndPluralAndSkipZeros() {
        val s = scene(model("flowchart TD\n  A\n"))
        val summary = DiagramSummary.of(DiagramType.FLOWCHART, s)
        assertEquals("Flowchart, 1 node", summary.text)
        assertEquals(listOf(ElementRole.NODE), summary.counts.map { it.role })
        assertEquals(1, summary.counts[0].count)
    }
}

/** One source of each family and what it gives: its type, its roles in reading order, its summary. */
internal object SummaryCases {
    class Case(val type: String, val source: String, val roles: String, val summary: String)

    val CASES: List<Case> = listOf(
        Case("flowchart", "flowchart TD\n  A --> B\n  subgraph S\n    C\n  end\n", "node subgraph edge", "Flowchart, 3 nodes, 1 connection, 1 group"),
        Case("sequence", "sequenceDiagram\n  Alice->>Bob: Hi\n  Bob-->>Alice: Hello\n  Note over Alice: thinks\n", "participant message note", "Sequence diagram, 2 participants, 2 messages, 1 note"),
        Case("state", "stateDiagram-v2\n  [*] --> Idle\n  Idle --> Busy\n  state Busy {\n    Work\n  }\n", "state transition compositeState", "State diagram, 3 states, 2 transitions, 1 composite state"),
        Case("class", "classDiagram\n  Animal <|-- Dog\n  class Dog\n  note for Dog \"loyal\"\n", "class note link relation", "Class diagram, 2 classes, 1 relation, 1 note"),
        Case("er", "erDiagram\n  CUSTOMER ||--o{ ORDER : places\n", "entity relationship", "Entity relationship diagram, 2 entities, 1 relationship"),
        Case("pie", "pie\n  \"Dogs\" : 3\n  \"Cats\" : 2\n  \"Fish\" : 1\n", "slice", "Pie chart, 3 slices"),
        Case("gantt", "gantt\n  dateFormat YYYY-MM-DD\n  section One\n  A : a, 2024-01-01, 2d\n  B : b, after a, 1d\n", "section task", "Gantt chart, 2 tasks, 1 section"),
        Case("mindmap", "mindmap\n  root\n    a\n    b\n", "node edge", "Mindmap, 3 nodes"),
        Case("timeline", "timeline\n  section S\n  2020 : one : two\n  2021 : three\n", "section period event", "Timeline, 2 periods, 3 events, 1 section"),
        Case("gitGraph", "gitGraph\n  commit\n  branch dev\n  commit\n  checkout main\n  merge dev\n", "branch commit edge", "Git graph, 3 commits, 2 branches"),
        Case("journey", "journey\n  section Morning\n    Wake up: 3: Me\n    Coffee: 5: Me, Cat\n", "section task actor", "User journey, 2 tasks, 1 section"),
        Case("quadrant", "quadrantChart\n  x-axis Low --> High\n  y-axis Low --> High\n  A: [0.3, 0.6]\n  B: [0.7, 0.2]\n", "axis quadrant point", "Quadrant chart, 2 points"),
        Case("xychart", "xychart\n  x-axis [a, b, c]\n  bar [1, 2, 3]\n  line [3, 2, 1]\n", "axis value line", "XY chart, 3 values, 1 line"),
        Case("radar", "radar-beta\n  axis a, b, c\n  curve one{1, 2, 3}\n", "axis curve", "Radar chart, 3 axes, 1 curve"),
        Case("sankey", "sankey\n\nA,B,10\nA,C,5\n", "node link", "Sankey diagram, 3 nodes, 2 flows"),
        Case("block", "block\n  a b\n  a --> b\n", "block edge", "Block diagram, 2 blocks, 1 connection"),
        Case("packet", "packet\n  0-15: \"Source\"\n  16-31: \"Destination\"\n", "field", "Packet diagram, 2 fields"),
        Case("architecture", "architecture-beta\n  group api(cloud)[API]\n  service db(database)[DB] in api\n  service web(server)[Web] in api\n  db:L -- R:web\n", "group service edge", "Architecture diagram, 2 services, 1 connection, 1 group"),
        Case("kanban", "kanban\n  todo[To do]\n    t1[Write]\n  done[Done]\n    t2[Read]\n", "column card", "Kanban board, 2 columns, 2 cards"),
        Case("requirement", "requirementDiagram\n  requirement r1 {\n    id: 1\n    text: works\n  }\n  element e1 {\n    type: code\n  }\n  e1 - satisfies -> r1\n", "element requirement relationship", "Requirement diagram, 1 requirement, 1 element, 1 relationship"),
        Case("c4", "C4Context\n  Person(u, \"User\")\n  System_Boundary(b, \"Shop\") {\n    System(s, \"Store\")\n  }\n  Rel(u, s, \"Uses\")\n", "element boundary rel", "C4 diagram, 2 elements, 1 relationship, 1 boundary"),
        Case("info", "info\n  showInfo\n", "node", "Info diagram"),
        Case("ishikawa", "ishikawa\n  Late\n  People\n    Overslept\n  Traffic\n", "effect cause", "Ishikawa diagram, 3 causes"),
        Case(
            "eventmodeling", "eventmodeling\n  tf 01 ui CartScreen\n  tf 02 cmd AddItem\n  tf 03 evt ItemAdded\n", "swimlane frame relation",
            "Event modeling diagram, 3 frames, 3 swimlanes, 2 relations",
        ),
        Case("treemap", "treemap\n  \"Pets\"\n    \"Dogs\": 3\n    \"Cats\": 2\n", "section leaf", "Treemap, 1 section, 2 leaves"),
    )
}
