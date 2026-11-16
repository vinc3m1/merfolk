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
}

@MerfolkPreview
public enum class EdgeHead {
    /** `---`, `-.-`, `===`. */
    NONE,

    /** `-->`, `-.->`, `==>`. */
    ARROW,
}

/**
 * A node.
 *
 * @property id the id as written in the source, such as `A`.
 * @property elementId the stable element id, `node:` + [id].
 * @property label the last label given in the source, trimmed, with `<br>` turned into `\n`; the id if none.
 * @property shape the last shape given; [NodeShape.RECTANGLE] if none.
 * @property range the occurrence that last gave the node a label and shape, or its first mention if none did.
 */
@MerfolkPreview
public class FlowNode(
    public val id: String,
    public val elementId: String,
    public val label: String,
    public val shape: NodeShape,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowNode && id == other.id && elementId == other.elementId && label == other.label &&
            shape == other.shape && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "FlowNode($elementId, \"$label\", $shape, $range)"
}

/**
 * An edge.
 *
 * @property elementId `edge:` + from + `->` + to + `#n`, where n counts earlier edges from the same
 *   node to the same node, in source order. `B --> A` does not count towards `A --> B`.
 * @property length Mermaid's link length: 1 for `-->`, 2 for `--->` or `-..->`, at most 10.
 * @property label the trimmed label, `<br>` turned into `\n`; null when there is none or it is empty.
 * @property range from the start of the source node to the end of the target node.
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
) {
    override fun equals(other: Any?): Boolean =
        other is FlowEdge && elementId == other.elementId && from == other.from && to == other.to &&
            stroke == other.stroke && head == other.head && length == other.length && label == other.label &&
            range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + from.hashCode()
        result = 31 * result + to.hashCode()
        result = 31 * result + stroke.hashCode()
        result = 31 * result + head.hashCode()
        result = 31 * result + length
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "FlowEdge($elementId, $stroke, $head, length=$length, label=$label, $range)"
}

/** A flowchart: nodes in order of first mention, edges in source order. */
@MerfolkPreview
public class FlowchartModel(
    public val direction: FlowDirection,
    public val nodes: List<FlowNode>,
    public val edges: List<FlowEdge>,
) : DiagramModel {
    override fun equals(other: Any?): Boolean =
        other is FlowchartModel && direction == other.direction && nodes == other.nodes && edges == other.edges

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + nodes.hashCode()
        result = 31 * result + edges.hashCode()
        return result
    }

    override fun toString(): String = "FlowchartModel($direction, nodes=$nodes, edges=$edges)"
}
