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
        get() = Families.of(this)?.displayName ?: "Diagram"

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
        @JvmField public val INFO: DiagramType = DiagramType("info")
        @JvmField public val ISHIKAWA: DiagramType = DiagramType("ishikawa")
        @JvmField public val EVENT_MODELING: DiagramType = DiagramType("eventmodeling")
        @JvmField public val TREEMAP: DiagramType = DiagramType("treemap")
    }
}

/** The type of this diagram. */
public val DiagramModel.diagramType: DiagramType
    // Never the empty name: every model is a family's.
    get() = Families.of(this)?.diagramType ?: DiagramType("")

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

        // Ishikawa diagrams.
        @JvmField public val EFFECT: ElementRole = ElementRole("effect")
        @JvmField public val CAUSE: ElementRole = ElementRole("cause")

        // Event modeling diagrams.
        @JvmField public val FRAME: ElementRole = ElementRole("frame")
        @JvmField public val SWIMLANE: ElementRole = ElementRole("swimlane")

        /**
         * The role of the element [id] of [kind] in a diagram of [type]: the id's first part, or the
         * family's name for a generic `node`, `edge` or `cluster` id. For the views.
         */
        @MerfolkInternal
        public fun of(type: DiagramType, kind: ElementKind, id: String): ElementRole {
            val colon = id.indexOf(':')
            val prefix = if (colon < 0) id else id.substring(0, colon)
            return when (prefix) {
                "node" -> Families.of(type)?.nodeRole ?: NODE
                "edge" -> Families.of(type)?.edgeRole ?: EDGE
                "cluster" -> Families.of(type)?.clusterRole ?: SUBGRAPH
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

        /** The roles a summary counts for [type], in order, with their English words: a flowchart's for a type merfolk does not know. */
        private fun nouns(type: DiagramType): List<SummaryNoun> = Families.of(type)?.summaryNouns ?: FlowchartFamily.summaryNouns
    }
}

/** One of the roles a [DiagramSummary] counts ([DiagramFamily.summaryNouns]), with its English words. */
internal class SummaryNoun(val role: ElementRole, val singular: String, val plural: String)
