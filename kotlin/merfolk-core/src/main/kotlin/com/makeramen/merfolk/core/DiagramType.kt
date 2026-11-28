package com.makeramen.merfolk.core

// What a diagram is and what its elements are, for hosts and screen readers: stable tier. Open
// values, so a new family or a new kind of element is a new constant, never a breaking change. Port
// changes line by line to DiagramType.swift.

/**
 * The type of a diagram, such as [FLOWCHART] or [PIE]: the model's `type` in the conformance
 * fixtures' `model.json`. An open value: merfolk adds types as it adds families, so compare with the
 * constants and keep a default branch for names this version does not know.
 */
public class DiagramType(
    /** The type's name, as in `model.json`: `flowchart`, `sequence`, `pie`, … */
    public val name: String,
) {
    /** What the type is called in English, capitalised (`Pie chart`); `Diagram` for a name merfolk does not know. */
    public val displayName: String
        get() = when (name) {
            "flowchart" -> "Flowchart"
            "sequence" -> "Sequence diagram"
            "state" -> "State diagram"
            "class" -> "Class diagram"
            "er" -> "Entity relationship diagram"
            "pie" -> "Pie chart"
            "gantt" -> "Gantt chart"
            "mindmap" -> "Mindmap"
            "timeline" -> "Timeline"
            "gitGraph" -> "Git graph"
            "journey" -> "User journey"
            "quadrant" -> "Quadrant chart"
            "xychart" -> "XY chart"
            "radar" -> "Radar chart"
            "sankey" -> "Sankey diagram"
            "block" -> "Block diagram"
            "packet" -> "Packet diagram"
            "architecture" -> "Architecture diagram"
            "kanban" -> "Kanban board"
            "requirement" -> "Requirement diagram"
            "c4" -> "C4 diagram"
            else -> "Diagram"
        }

    override fun equals(other: Any?): Boolean = other is DiagramType && name == other.name

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        @JvmField public val FLOWCHART: DiagramType = DiagramType("flowchart")
        @JvmField public val SEQUENCE: DiagramType = DiagramType("sequence")
        @JvmField public val STATE: DiagramType = DiagramType("state")
        @JvmField public val CLASS: DiagramType = DiagramType("class")
        @JvmField public val ER: DiagramType = DiagramType("er")
        @JvmField public val PIE: DiagramType = DiagramType("pie")
        @JvmField public val GANTT: DiagramType = DiagramType("gantt")
        @JvmField public val MINDMAP: DiagramType = DiagramType("mindmap")
        @JvmField public val TIMELINE: DiagramType = DiagramType("timeline")
        @JvmField public val GIT_GRAPH: DiagramType = DiagramType("gitGraph")
        @JvmField public val JOURNEY: DiagramType = DiagramType("journey")
        @JvmField public val QUADRANT: DiagramType = DiagramType("quadrant")
        @JvmField public val XY_CHART: DiagramType = DiagramType("xychart")
        @JvmField public val RADAR: DiagramType = DiagramType("radar")
        @JvmField public val SANKEY: DiagramType = DiagramType("sankey")
        @JvmField public val BLOCK: DiagramType = DiagramType("block")
        @JvmField public val PACKET: DiagramType = DiagramType("packet")
        @JvmField public val ARCHITECTURE: DiagramType = DiagramType("architecture")
        @JvmField public val KANBAN: DiagramType = DiagramType("kanban")
        @JvmField public val REQUIREMENT: DiagramType = DiagramType("requirement")
        @JvmField public val C4: DiagramType = DiagramType("c4")
    }
}

/** The type of this diagram. */
public val DiagramModel.diagramType: DiagramType
    get() = when (this) {
        is FlowchartModel -> DiagramType.FLOWCHART
        is SequenceModel -> DiagramType.SEQUENCE
        is StateModel -> DiagramType.STATE
        is ClassModel -> DiagramType.CLASS
        is ErModel -> DiagramType.ER
        is PieModel -> DiagramType.PIE
        is GanttModel -> DiagramType.GANTT
        is MindmapModel -> DiagramType.MINDMAP
        is TimelineModel -> DiagramType.TIMELINE
        is GitGraphModel -> DiagramType.GIT_GRAPH
        is JourneyModel -> DiagramType.JOURNEY
        is QuadrantModel -> DiagramType.QUADRANT
        is XyChartModel -> DiagramType.XY_CHART
        is RadarModel -> DiagramType.RADAR
        is SankeyModel -> DiagramType.SANKEY
        is BlockModel -> DiagramType.BLOCK
        is PacketModel -> DiagramType.PACKET
        is ArchitectureModel -> DiagramType.ARCHITECTURE
        is KanbanModel -> DiagramType.KANBAN
        is RequirementModel -> DiagramType.REQUIREMENT
        is C4Model -> DiagramType.C4
    }

/**
 * What an element is in its diagram, such as [SLICE] in a pie chart or [MESSAGE] in a sequence
 * diagram: mostly the first part of its id (`message:3` is a message), named for the family where the
 * id says only `node`, `edge` or `cluster` (a pie chart's `node:Dogs` is a slice). An open value:
 * merfolk adds roles as it adds families and elements, so keep a default branch.
 */
public class ElementRole(
    /** The role's name: `node`, `slice`, `message`, … */
    public val name: String,
) {
    /**
     * What one element of this role is called in English, for a screen reader's role description:
     * `connection` for an edge, `group` for a subgraph, `composite state`, `relationship` for a C4
     * `rel`; the [name] itself for a role merfolk does not know.
     */
    public val displayName: String
        get() = when (name) {
            "edge" -> "connection"
            "subgraph" -> "group"
            "compositeState" -> "composite state"
            "rel" -> "relationship"
            else -> name
        }

    override fun equals(other: Any?): Boolean = other is ElementRole && name == other.name

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        // Flowcharts, and the generic ones.
        @JvmField public val NODE: ElementRole = ElementRole("node")
        @JvmField public val EDGE: ElementRole = ElementRole("edge")
        @JvmField public val SUBGRAPH: ElementRole = ElementRole("subgraph")

        // Sequence diagrams.
        @JvmField public val PARTICIPANT: ElementRole = ElementRole("participant")
        @JvmField public val MESSAGE: ElementRole = ElementRole("message")
        @JvmField public val NOTE: ElementRole = ElementRole("note")
        @JvmField public val BLOCK: ElementRole = ElementRole("block")
        @JvmField public val BOX: ElementRole = ElementRole("box")

        // State diagrams.
        @JvmField public val STATE: ElementRole = ElementRole("state")
        @JvmField public val TRANSITION: ElementRole = ElementRole("transition")
        @JvmField public val COMPOSITE_STATE: ElementRole = ElementRole("compositeState")

        // Class diagrams (with NOTE).
        @JvmField public val CLASS: ElementRole = ElementRole("class")
        @JvmField public val INTERFACE: ElementRole = ElementRole("interface")
        @JvmField public val RELATION: ElementRole = ElementRole("relation")
        @JvmField public val NAMESPACE: ElementRole = ElementRole("namespace")
        @JvmField public val LINK: ElementRole = ElementRole("link")

        // Entity relationship, requirement and C4 diagrams.
        @JvmField public val ENTITY: ElementRole = ElementRole("entity")
        @JvmField public val RELATIONSHIP: ElementRole = ElementRole("relationship")
        @JvmField public val REQUIREMENT: ElementRole = ElementRole("requirement")
        @JvmField public val ELEMENT: ElementRole = ElementRole("element")
        @JvmField public val BOUNDARY: ElementRole = ElementRole("boundary")
        @JvmField public val REL: ElementRole = ElementRole("rel")

        // Charts.
        @JvmField public val SLICE: ElementRole = ElementRole("slice")
        @JvmField public val TASK: ElementRole = ElementRole("task")
        @JvmField public val SECTION: ElementRole = ElementRole("section")
        @JvmField public val PERIOD: ElementRole = ElementRole("period")
        @JvmField public val EVENT: ElementRole = ElementRole("event")
        @JvmField public val ACTOR: ElementRole = ElementRole("actor")
        @JvmField public val QUADRANT: ElementRole = ElementRole("quadrant")
        @JvmField public val POINT: ElementRole = ElementRole("point")
        @JvmField public val AXIS: ElementRole = ElementRole("axis")
        @JvmField public val VALUE: ElementRole = ElementRole("value")
        @JvmField public val LINE: ElementRole = ElementRole("line")
        @JvmField public val CURVE: ElementRole = ElementRole("curve")
        @JvmField public val FIELD: ElementRole = ElementRole("field")

        // Git graphs, architecture diagrams, kanban boards.
        @JvmField public val COMMIT: ElementRole = ElementRole("commit")
        @JvmField public val BRANCH: ElementRole = ElementRole("branch")
        @JvmField public val SERVICE: ElementRole = ElementRole("service")
        @JvmField public val GROUP: ElementRole = ElementRole("group")
        @JvmField public val COLUMN: ElementRole = ElementRole("column")
        @JvmField public val CARD: ElementRole = ElementRole("card")

        /**
         * The role of the element [id] of [kind] in a diagram of [type]: the id's first part, or the
         * family's name for a generic `node`, `edge` or `cluster` id. For the views.
         */
        @MerfolkInternal
        public fun of(type: DiagramType, kind: ElementKind, id: String): ElementRole {
            val colon = id.indexOf(':')
            val prefix = if (colon < 0) id else id.substring(0, colon)
            return when (prefix) {
                "node" -> when (type.name) {
                    "state" -> STATE
                    "er" -> ENTITY
                    "pie" -> SLICE
                    "gitGraph" -> COMMIT
                    "architecture" -> SERVICE
                    else -> NODE
                }
                "edge" -> when (type.name) {
                    "state" -> TRANSITION
                    "class" -> RELATION
                    "er" -> RELATIONSHIP
                    else -> EDGE
                }
                "cluster" -> when (type.name) {
                    "state" -> COMPOSITE_STATE
                    "class" -> NAMESPACE
                    "gitGraph" -> BRANCH
                    "architecture" -> GROUP
                    else -> SUBGRAPH
                }
                // An XY chart's bars and line points are its values; a line series is drawn as one path.
                "plot" -> if (kind == ElementKind.EDGE) LINE else VALUE
                else -> ElementRole(prefix)
            }
        }
    }
}

/**
 * What a screen reader says for a whole diagram when its source has no `accTitle` or `title`: its
 * [type] and how many of its main elements it has, such as `Pie chart, 3 slices` or `Sequence
 * diagram, 2 participants, 4 messages`. [text] is the English; a host that shows its own words
 * builds them from [type] and [counts].
 */
public class DiagramSummary(
    public val type: DiagramType,
    /** The family's main roles in a fixed order, each with how many there are; none with a count of 0. */
    public val counts: List<Count>,
) {
    /** How many elements of [role] the diagram has, never 0, with the English words for it. */
    public class Count(public val role: ElementRole, public val count: Int, public val singular: String, public val plural: String) {
        /** `1 slice`, `3 slices`. */
        public val text: String get() = "$count " + if (count == 1) singular else plural

        override fun equals(other: Any?): Boolean = other is Count && role == other.role && count == other.count

        override fun hashCode(): Int = 31 * role.hashCode() + count

        override fun toString(): String = text
    }

    /** `Pie chart, 3 slices`: the type's [DiagramType.displayName], then each count. */
    public val text: String
        get() {
            val out = StringBuilder(type.displayName)
            for (c in counts) out.append(", ").append(c.text)
            return out.toString()
        }

    override fun equals(other: Any?): Boolean = other is DiagramSummary && type == other.type && counts == other.counts

    override fun hashCode(): Int = 31 * type.hashCode() + counts.hashCode()

    override fun toString(): String = text

    public companion object {
        /**
         * The summary of [scene], a diagram of [type]: the elements of each of the family's main roles
         * counted. For the views.
         */
        @MerfolkInternal
        public fun of(type: DiagramType, scene: Scene): DiagramSummary {
            val nouns = nouns(type)
            val tally = IntArray(nouns.size)
            for (e in scene.elements) {
                val role = ElementRole.of(type, e.kind, e.id)
                for (i in nouns.indices) {
                    if (nouns[i].role == role) {
                        tally[i]++
                        break
                    }
                }
            }
            val counts = ArrayList<Count>()
            for (i in nouns.indices) {
                if (tally[i] > 0) counts.add(Count(nouns[i].role, tally[i], nouns[i].singular, nouns[i].plural))
            }
            return DiagramSummary(type, counts)
        }

        private class Noun(val role: ElementRole, val singular: String, val plural: String)

        /** The roles a summary counts for [type], in order, with their English words. */
        private fun nouns(type: DiagramType): List<Noun> = when (type.name) {
            "flowchart" -> listOf(Noun(ElementRole.NODE, "node", "nodes"), Noun(ElementRole.EDGE, "connection", "connections"), Noun(ElementRole.SUBGRAPH, "group", "groups"))
            "sequence" -> listOf(
                Noun(ElementRole.PARTICIPANT, "participant", "participants"), Noun(ElementRole.MESSAGE, "message", "messages"),
                Noun(ElementRole.NOTE, "note", "notes"),
            )
            "state" -> listOf(
                Noun(ElementRole.STATE, "state", "states"), Noun(ElementRole.TRANSITION, "transition", "transitions"),
                Noun(ElementRole.COMPOSITE_STATE, "composite state", "composite states"),
            )
            "class" -> listOf(
                Noun(ElementRole.CLASS, "class", "classes"), Noun(ElementRole.INTERFACE, "interface", "interfaces"),
                Noun(ElementRole.RELATION, "relation", "relations"), Noun(ElementRole.NAMESPACE, "namespace", "namespaces"),
                Noun(ElementRole.NOTE, "note", "notes"),
            )
            "er" -> listOf(Noun(ElementRole.ENTITY, "entity", "entities"), Noun(ElementRole.RELATIONSHIP, "relationship", "relationships"))
            "pie" -> listOf(Noun(ElementRole.SLICE, "slice", "slices"))
            "gantt" -> listOf(Noun(ElementRole.TASK, "task", "tasks"), Noun(ElementRole.SECTION, "section", "sections"))
            "mindmap" -> listOf(Noun(ElementRole.NODE, "node", "nodes"))
            "timeline" -> listOf(Noun(ElementRole.PERIOD, "period", "periods"), Noun(ElementRole.EVENT, "event", "events"), Noun(ElementRole.SECTION, "section", "sections"))
            "gitGraph" -> listOf(Noun(ElementRole.COMMIT, "commit", "commits"), Noun(ElementRole.BRANCH, "branch", "branches"))
            "journey" -> listOf(Noun(ElementRole.TASK, "task", "tasks"), Noun(ElementRole.SECTION, "section", "sections"))
            "quadrant" -> listOf(Noun(ElementRole.POINT, "point", "points"))
            "xychart" -> listOf(Noun(ElementRole.VALUE, "value", "values"), Noun(ElementRole.LINE, "line", "lines"))
            "radar" -> listOf(Noun(ElementRole.AXIS, "axis", "axes"), Noun(ElementRole.CURVE, "curve", "curves"))
            "sankey" -> listOf(Noun(ElementRole.NODE, "node", "nodes"), Noun(ElementRole.LINK, "flow", "flows"))
            "block" -> listOf(Noun(ElementRole.BLOCK, "block", "blocks"), Noun(ElementRole.EDGE, "connection", "connections"))
            "packet" -> listOf(Noun(ElementRole.FIELD, "field", "fields"))
            "architecture" -> listOf(
                Noun(ElementRole.SERVICE, "service", "services"), Noun(ElementRole.EDGE, "connection", "connections"),
                Noun(ElementRole.GROUP, "group", "groups"),
            )
            "kanban" -> listOf(Noun(ElementRole.COLUMN, "column", "columns"), Noun(ElementRole.CARD, "card", "cards"))
            "requirement" -> listOf(
                Noun(ElementRole.REQUIREMENT, "requirement", "requirements"), Noun(ElementRole.ELEMENT, "element", "elements"),
                Noun(ElementRole.RELATIONSHIP, "relationship", "relationships"),
            )
            "c4" -> listOf(
                Noun(ElementRole.ELEMENT, "element", "elements"), Noun(ElementRole.REL, "relationship", "relationships"),
                Noun(ElementRole.BOUNDARY, "boundary", "boundaries"),
            )
            else -> listOf(Noun(ElementRole.NODE, "node", "nodes"), Noun(ElementRole.EDGE, "connection", "connections"), Noun(ElementRole.SUBGRAPH, "group", "groups"))
        }
    }
}
