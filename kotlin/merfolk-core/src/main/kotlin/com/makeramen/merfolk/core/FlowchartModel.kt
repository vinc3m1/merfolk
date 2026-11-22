package com.makeramen.merfolk.core

// The semantic model: preview tier. Port changes line by line to FlowchartModel.swift.

/** A parsed diagram of any family. Only flowcharts exist so far. */
@MerfolkPreview
public sealed interface DiagramModel

/** Layout direction from the header. `TD` is stored as [TB], as Mermaid does. */
@MerfolkPreview
public enum class FlowDirection { TB, BT, LR, RL }

@MerfolkPreview
public enum class NodeShape {
    /** `A[text]`, and a node that never got a shape. */
    RECTANGLE,

    /** `A(text)`: rounded corners. */
    ROUND,

    /** `A([text])`: pill. */
    STADIUM,

    /** `A{text}`. */
    DIAMOND,

    /** `A((text))`. */
    CIRCLE,
}

@MerfolkPreview
public enum class EdgeStroke {
    /** `--`. */
    SOLID,

    /** `-.-`. */
    DOTTED,

    /** `==`. */
    THICK,

    /** `~~~`: laid out like any other edge, but neither the line nor its ends are drawn (its label is). */
    INVISIBLE,
}

/** The mark at one end of an edge. */
@MerfolkPreview
public enum class EdgeHead {
    /** `---`, `-.-`, `===`, `~~~`. */
    NONE,

    /** `-->`, `-.->`, `==>`; at the start too in `<-->`. */
    ARROW,

    /** `--x`; at the start too in `x--x`. */
    CROSS,

    /** `--o`; at the start too in `o--o`. */
    CIRCLE,
}

/**
 * A node.
 *
 * @property id the id as written in the source, such as `A`.
 * @property elementId the stable element id, `node:` + [id].
 * @property label the last label given in the source, trimmed, with `<br>` turned into `\n`; the id if none.
 * @property shape the last shape given; [NodeShape.RECTANGLE] if none.
 * @property range the occurrence that last gave the node a label and shape, or its first mention if none did.
 * @property parent the id of the innermost cluster the node is in, or null when it is in none.
 */
@MerfolkPreview
public class FlowNode(
    public val id: String,
    public val elementId: String,
    public val label: String,
    public val shape: NodeShape,
    public val range: SourceRange,
    public val parent: String? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowNode && id == other.id && elementId == other.elementId && label == other.label &&
            shape == other.shape && range == other.range && parent == other.parent

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + range.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "FlowNode($elementId, \"$label\", $shape, $range" + (if (parent == null) "" else ", parent=$parent") + ")"
}

/**
 * An edge.
 *
 * @property elementId `edge:` + from + `->` + to + `#n`, where n counts earlier edges from the same
 *   node to the same node, in source order. `B --> A` does not count towards `A --> B`.
 * @property length Mermaid's link length: 1 for `-->`, 2 for `--->` or `-..->`, at most 10.
 * @property from the id of the node the edge starts at, or of a cluster: an id that names a cluster
 *   always means the cluster (Mermaid draws a cluster in place of a node with the same id).
 * @property to the id of the node or cluster the edge ends at, as [from].
 * @property label the trimmed label, `<br>` turned into `\n`; null when there is none or it is empty.
 * @property range from the start of the source node to the end of the target node. An edge that a
 *   node list made (`A & B --> C`) runs from its own source node to its own target node.
 * @property head the mark at the [to] end.
 * @property startHead the mark at the [from] end: [EdgeHead.NONE] except for links with a mark at
 *   both ends (`<-->`, `x--x`, `o--o`, and their dotted and thick forms), where it is the same as [head].
 * @property mermaidId Mermaid's id for the edge, which edge data (`L_A_B_0@{ … }`) and Mermaid's other
 *   per-edge statements name it by: the source's ([userId]) when it has one, else `L_` + [from] + `_` +
 *   [to] + `_` + a counter, 0 for the first edge between the two and then 2, 3, … (Mermaid skips 1).
 * @property userId the id the source gave the edge (`A e1@--> B`), or null. As in Mermaid, an edge gets the
 *   id only if no earlier edge has it, and in a node list only the edge from the last source node to
 *   the first target node gets it.
 * @property animate Mermaid's `animate` edge data (`e1@{ animate: true }`) was truthy. Recorded only:
 *   merfolk does not animate edges yet.
 * @property animation Mermaid's `animation` edge data (`fast`, `slow`), or null. Recorded only. The
 *   name is passed through as written, not checked against the names Mermaid's styles know.
 * @property curve Mermaid's `curve` edge data (`linear`, `step`, `basis`, …), or null for the default.
 *   The name is passed through as written; the scene draws the names it knows and Pele's curve for any
 *   other.
 */
@MerfolkPreview
public class FlowEdge(
    public val elementId: String,
    public val from: String,
    public val to: String,
    public val stroke: EdgeStroke,
    public val head: EdgeHead,
    public val length: Int,
    public val label: String?,
    public val range: SourceRange,
    public val mermaidId: String,
    public val startHead: EdgeHead = EdgeHead.NONE,
    public val userId: String? = null,
    public val animate: Boolean = false,
    public val animation: String? = null,
    public val curve: String? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowEdge && elementId == other.elementId && from == other.from && to == other.to &&
            stroke == other.stroke && head == other.head && length == other.length && label == other.label &&
            range == other.range && mermaidId == other.mermaidId && startHead == other.startHead && userId == other.userId &&
            animate == other.animate &&
            animation == other.animation && curve == other.curve

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + from.hashCode()
        result = 31 * result + to.hashCode()
        result = 31 * result + stroke.hashCode()
        result = 31 * result + head.hashCode()
        result = 31 * result + length
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        result = 31 * result + mermaidId.hashCode()
        result = 31 * result + startHead.hashCode()
        result = 31 * result + (userId?.hashCode() ?: 0)
        result = 31 * result + animate.hashCode()
        result = 31 * result + (animation?.hashCode() ?: 0)
        result = 31 * result + (curve?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        val extra = StringBuilder()
        if (startHead != EdgeHead.NONE) extra.append(", startHead=").append(startHead)
        if (userId != null) extra.append(", userId=").append(userId)
        if (animate) extra.append(", animate")
        if (animation != null) extra.append(", animation=").append(animation)
        if (curve != null) extra.append(", curve=").append(curve)
        return "FlowEdge($elementId, $mermaidId, $stroke, $head, length=$length, label=$label, $range$extra)"
    }
}

/**
 * A cluster: Mermaid's `subgraph`. A cluster and a node never share an id; when the source has both,
 * the cluster wins and the node is not in the model (Mermaid draws only the cluster).
 *
 * @property id the id as written (`subgraph id`), or `subGraph` + n, Mermaid's id for a subgraph with
 *   only a title: n counts the subgraphs closed before this one, so inner ones count first.
 * @property elementId the stable element id, `cluster:` + [id].
 * @property title the title, trimmed, with `<br>` turned into `\n`: the text in brackets, or the id as written.
 * @property parent the id of the cluster this one is in, or null at the top level.
 * @property direction the last `direction` statement directly inside the subgraph, or null if none
 *   (the layout then uses the diagram's). `TD` is stored as [FlowDirection.TB].
 * @property children the element ids (`node:` or `cluster:`) of the nodes and clusters directly inside,
 *   in order of first mention there; a nested subgraph counts as a mention at its `subgraph` line.
 * @property range from `subgraph` to the end of `end`, of the first block with this id.
 */
@MerfolkPreview
public class FlowCluster(
    public val id: String,
    public val elementId: String,
    public val title: String,
    public val parent: String?,
    public val direction: FlowDirection?,
    public val children: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowCluster && id == other.id && elementId == other.elementId && title == other.title &&
            parent == other.parent && direction == other.direction && children == other.children && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + (direction?.hashCode() ?: 0)
        result = 31 * result + children.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String =
        "FlowCluster($elementId, \"$title\", parent=$parent, direction=$direction, children=$children, $range)"
}

/**
 * A flowchart: nodes in order of first mention, edges in source order, clusters in the order their
 * `end` closes them (Mermaid's `getSubGraphs` order: inner before outer).
 */
@MerfolkPreview
public class FlowchartModel(
    public val direction: FlowDirection,
    public val nodes: List<FlowNode>,
    public val edges: List<FlowEdge>,
    public val clusters: List<FlowCluster> = emptyList(),
) : DiagramModel {
    override fun equals(other: Any?): Boolean =
        other is FlowchartModel && direction == other.direction && nodes == other.nodes && edges == other.edges &&
            clusters == other.clusters

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + nodes.hashCode()
        result = 31 * result + edges.hashCode()
        result = 31 * result + clusters.hashCode()
        return result
    }

    override fun toString(): String = "FlowchartModel($direction, nodes=$nodes, edges=$edges, clusters=$clusters)"
}
