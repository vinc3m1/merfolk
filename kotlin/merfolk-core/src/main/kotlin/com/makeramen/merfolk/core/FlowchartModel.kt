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
 * A `click` on a node: where it links to, or the callback it names. merfolk never follows a link or calls
 * a callback; views hand them to the host with the tap.
 *
 * @property link the `href` (or bare string) after Mermaid's URL sanitising (`javascript:` and the like
 *   become `about:blank`); null for a callback.
 * @property target the link target as written (`_self`, `_blank`, `_parent`, `_top`), or null.
 * @property callback the callback's name (`click A callback` or `click A call callback(…)`), or null for a link.
 * @property callbackArgs the callback's arguments as Mermaid passes them: split at commas outside double
 *   quotes, trimmed, outer quotes removed; the node id when there are none.
 */
@MerfolkPreview
public class FlowClick(
    public val link: String?,
    public val target: String?,
    public val callback: String?,
    public val callbackArgs: List<String>,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowClick && link == other.link && target == other.target && callback == other.callback &&
            callbackArgs == other.callbackArgs

    override fun hashCode(): Int {
        var result = link?.hashCode() ?: 0
        result = 31 * result + (target?.hashCode() ?: 0)
        result = 31 * result + (callback?.hashCode() ?: 0)
        result = 31 * result + callbackArgs.hashCode()
        return result
    }

    override fun toString(): String =
        if (callback != null) "FlowClick(callback=$callback$callbackArgs)" else "FlowClick(link=$link, target=$target)"
}

/**
 * A node.
 *
 * @property id the id as written in the source, such as `A`.
 * @property elementId the stable element id, `node:` + [id].
 * @property label the last label given in the source, trimmed, with `<br>` turned into `\n`; the id if
 *   none. A Markdown label is the text as drawn: its `**` and `_` are gone, and [labelSpans] style it.
 * @property shape the last shape given; [NodeShape.RECTANGLE] if none.
 * @property range the occurrence that last gave the node a label and shape, or its first mention if none did.
 * @property parent the id of the innermost cluster the node is in, or null when it is in none.
 * @property classes the classes given to the node (`class`, `:::`, and `clickable` from `click`), in order,
 *   as Mermaid's `FlowDB` holds them; the `classDef`s they name are in [FlowchartModel.classDefs].
 * @property styles the declarations of the `style` statements that name the node, in order, as written
 *   (such as `fill:#f9f` or ` stroke:#333`).
 * @property labelMarkdown the label's Markdown source (trimmed) when it is a Markdown string, else null.
 * @property labelSpans bold and italic runs of a Markdown label, offsets into [label]; empty for plain text.
 * @property click the node's `click` link or callback, or null.
 * @property tooltip the tooltip of a `click` statement, or null.
 */
@MerfolkPreview
public class FlowNode(
    public val id: String,
    public val elementId: String,
    public val label: String,
    public val shape: NodeShape,
    public val range: SourceRange,
    public val parent: String? = null,
    public val classes: List<String> = emptyList(),
    public val styles: List<String> = emptyList(),
    public val labelMarkdown: String? = null,
    public val labelSpans: List<TextSpan> = emptyList(),
    public val click: FlowClick? = null,
    public val tooltip: String? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowNode && id == other.id && elementId == other.elementId && label == other.label &&
            shape == other.shape && range == other.range && parent == other.parent && classes == other.classes &&
            styles == other.styles && labelMarkdown == other.labelMarkdown && labelSpans == other.labelSpans &&
            click == other.click && tooltip == other.tooltip

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + range.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + (labelMarkdown?.hashCode() ?: 0)
        result = 31 * result + labelSpans.hashCode()
        result = 31 * result + (click?.hashCode() ?: 0)
        result = 31 * result + (tooltip?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "FlowNode($elementId, \"$label\", $shape, $range" + (if (parent == null) "" else ", parent=$parent") +
            (if (classes.isEmpty()) "" else ", classes=$classes") + (if (styles.isEmpty()) "" else ", styles=$styles") +
            (if (labelMarkdown == null) "" else ", markdown") + (if (click == null) "" else ", $click") + ")"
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
 *   A Markdown label is the text as drawn, styled by [labelSpans].
 * @property range from the start of the source node to the end of the target node.
 * @property classes the classes given to the edge by `class` (by Mermaid's edge id, `L_A_B_0`), in order.
 * @property styles the declarations of the last `linkStyle` that names the edge's index, as written, with
 *   Mermaid's `fill:none` added when they set no fill; the `linkStyle default` ones are
 *   [FlowchartModel.defaultEdgeStyles].
 * @property interpolate the curve from `linkStyle … interpolate`, or the default one when the edge came
 *   after `linkStyle default interpolate`, as Mermaid holds it; null for none.
 * @property labelMarkdown the label's Markdown source when it is a Markdown string, else null.
 * @property labelSpans bold and italic runs of a Markdown label, offsets into [label].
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
    public val classes: List<String> = emptyList(),
    public val styles: List<String> = emptyList(),
    public val interpolate: String? = null,
    public val labelMarkdown: String? = null,
    public val labelSpans: List<TextSpan> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is FlowEdge && elementId == other.elementId && from == other.from && to == other.to &&
            stroke == other.stroke && head == other.head && length == other.length && label == other.label &&
            range == other.range && classes == other.classes && styles == other.styles &&
            interpolate == other.interpolate && labelMarkdown == other.labelMarkdown && labelSpans == other.labelSpans

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + from.hashCode()
        result = 31 * result + to.hashCode()
        result = 31 * result + stroke.hashCode()
        result = 31 * result + head.hashCode()
        result = 31 * result + length
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + (interpolate?.hashCode() ?: 0)
        result = 31 * result + (labelMarkdown?.hashCode() ?: 0)
        result = 31 * result + labelSpans.hashCode()
        return result
    }

    override fun toString(): String =
        "FlowEdge($elementId, $stroke, $head, length=$length, label=$label, $range" +
            (if (styles.isEmpty()) "" else ", styles=$styles") + (if (interpolate == null) "" else ", interpolate=$interpolate") + ")"
}

/**
 * A cluster: Mermaid's `subgraph`. A cluster and a node never share an id; when the source has both,
 * the cluster wins and the node is not in the model (Mermaid draws only the cluster).
 *
 * @property id the id as written (`subgraph id`), or `subGraph` + n, Mermaid's id for a subgraph with
 *   only a title: n counts the subgraphs closed before this one, so inner ones count first.
 * @property elementId the stable element id, `cluster:` + [id].
 * @property title the title, trimmed, with `<br>` turned into `\n`: the text in brackets, or the id as
 *   written. A Markdown title is the text as drawn, styled by [titleSpans].
 * @property parent the id of the cluster this one is in, or null at the top level.
 * @property direction the last `direction` statement directly inside the subgraph, or null if none
 *   (the layout then uses the diagram's). `TD` is stored as [FlowDirection.TB]. With
 *   `flowchart.inheritDir`, a subgraph without one has the diagram's, as in Mermaid.
 * @property children the element ids (`node:` or `cluster:`) of the nodes and clusters directly inside,
 *   in order of first mention there; a nested subgraph counts as a mention at its `subgraph` line.
 * @property range from `subgraph` to the end of `end`, of the first block with this id.
 * @property classes the classes Mermaid draws the subgraph with: those given to its id while it was also
 *   a node's id (`style`, an edge or `:::` named it), else those given to the subgraph.
 * @property styles the declarations of the `style` statements that name the subgraph's id, as written.
 * @property titleMarkdown the title's Markdown source when it is a Markdown string, else null.
 * @property titleSpans bold and italic runs of a Markdown title, offsets into [title].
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
    public val classes: List<String> = emptyList(),
    public val styles: List<String> = emptyList(),
    public val titleMarkdown: String? = null,
    public val titleSpans: List<TextSpan> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is FlowCluster && id == other.id && elementId == other.elementId && title == other.title &&
            parent == other.parent && direction == other.direction && children == other.children && range == other.range &&
            classes == other.classes && styles == other.styles && titleMarkdown == other.titleMarkdown &&
            titleSpans == other.titleSpans

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + (direction?.hashCode() ?: 0)
        result = 31 * result + children.hashCode()
        result = 31 * result + range.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + (titleMarkdown?.hashCode() ?: 0)
        result = 31 * result + titleSpans.hashCode()
        return result
    }

    override fun toString(): String =
        "FlowCluster($elementId, \"$title\", parent=$parent, direction=$direction, children=$children, $range" +
            (if (styles.isEmpty()) "" else ", styles=$styles") + ")"
}

/**
 * A `classDef`: a class's style declarations, as Mermaid's `FlowDB.addClass` holds them.
 *
 * @property id the class name; `default` styles every node.
 * @property styles the declarations as written, split at commas (`\,` keeps a comma).
 * @property textStyles the declarations that mention `color`, with `fill` turned into `bgFill`.
 */
@MerfolkPreview
public class FlowClassDef(public val id: String, public val styles: List<String>, public val textStyles: List<String>) {
    override fun equals(other: Any?): Boolean =
        other is FlowClassDef && id == other.id && styles == other.styles && textStyles == other.textStyles

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + textStyles.hashCode()
        return result
    }

    override fun toString(): String = "FlowClassDef($id, $styles)"
}

/**
 * A flowchart: nodes in order of first mention, edges in source order, clusters in the order their
 * `end` closes them (Mermaid's `getSubGraphs` order: inner before outer).
 *
 * @property classDefs the `classDef`s, in order of first definition (a later one with the same id adds to it).
 * @property defaultEdgeStyles `linkStyle default`'s declarations, drawn under each edge's own.
 * @property defaultInterpolate `linkStyle default interpolate`'s curve, or null.
 * @property accTitle `accTitle:`, trimmed, or null: the diagram's accessibility label.
 * @property accDescr `accDescr:` or `accDescr { … }` (each line trimmed), or null: its accessibility description.
 * @property title the frontmatter `title`, or null.
 * @property config what merfolk reads from the frontmatter `config:` and `%%{init}%%` directives.
 */
@MerfolkPreview
public class FlowchartModel(
    public val direction: FlowDirection,
    public val nodes: List<FlowNode>,
    public val edges: List<FlowEdge>,
    public val clusters: List<FlowCluster> = emptyList(),
    public val classDefs: List<FlowClassDef> = emptyList(),
    public val defaultEdgeStyles: List<String> = emptyList(),
    public val defaultInterpolate: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val title: String? = null,
    public val config: FlowConfig = FlowConfig.DEFAULT,
) : DiagramModel {
    override fun equals(other: Any?): Boolean =
        other is FlowchartModel && direction == other.direction && nodes == other.nodes && edges == other.edges &&
            clusters == other.clusters && classDefs == other.classDefs && defaultEdgeStyles == other.defaultEdgeStyles &&
            defaultInterpolate == other.defaultInterpolate && accTitle == other.accTitle && accDescr == other.accDescr &&
            title == other.title && config == other.config

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + nodes.hashCode()
        result = 31 * result + edges.hashCode()
        result = 31 * result + clusters.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + defaultEdgeStyles.hashCode()
        result = 31 * result + (defaultInterpolate?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + config.hashCode()
        return result
    }

    override fun toString(): String =
        "FlowchartModel($direction, nodes=$nodes, edges=$edges, clusters=$clusters" +
            (if (classDefs.isEmpty()) "" else ", classDefs=$classDefs") +
            (if (accTitle == null) "" else ", accTitle=$accTitle") + (if (accDescr == null) "" else ", accDescr=$accDescr") + ")"
}
