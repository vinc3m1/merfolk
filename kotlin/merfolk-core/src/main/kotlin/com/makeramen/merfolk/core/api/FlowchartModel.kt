package com.makeramen.merfolk.core

// The semantic model: preview tier. Port changes line by line to FlowchartModel.swift.

/**
 * A parsed diagram of any family: [FlowchartModel], [SequenceModel], [StateModel], [ClassModel],
 * [ErModel], [PieModel], [GanttModel], [MindmapModel], [TimelineModel], [GitGraphModel], [JourneyModel],
 * [QuadrantModel], [XyChartModel], [RadarModel], [SankeyModel], [BlockModel], [PacketModel],
 * [ArchitectureModel], [KanbanModel], [RequirementModel], [C4Model], [InfoModel], [IshikawaModel],
 * [EventModelingModel] or [TreemapModel].
 */
@MerfolkPreview
public sealed interface DiagramModel {
    /**
     * The direction the diagram is drawn in (its header's or `direction` statement's), or null for a
     * family that has none (sequence diagrams, user journeys, quadrant charts, Sankey, block, packet and
     * architecture diagrams, kanban boards, C4, info, Ishikawa and event modeling diagrams, and
     * treemaps). Views key their scene cache on it, and the streaming session holds the first one until
     * the final update.
     */
    public val direction: FlowDirection?

    /** True when there is nothing to draw yet (a flowchart with no nodes): views show their placeholder. */
    public val isEmpty: Boolean
}

/** Layout direction from the header. `TD` is stored as [TB], as Mermaid does. */
@MerfolkPreview
public enum class FlowDirection { TB, BT, LR, RL }

/**
 * A node's shape: one per shape Mermaid 12.2.0 draws (`rendering-elements/shapes.ts`), named after
 * what it looks like. The bracket syntax gives the first fifteen; shape data (`A@{ shape: name }`)
 * gives any of them by one of Mermaid's names ([forName]). In `model.json` a shape is its name in
 * lower case with `-` for `_` (`LEAN_RIGHT` is `lean-right`).
 */
@MerfolkPreview
public enum class NodeShape {
    /** `A[text]`, `A[|field:value|text]`, `rect`, and a node that never got a shape. */
    RECTANGLE,

    /** `A(text)`, `rounded`: rounded corners. */
    ROUND,

    /** `A([text])`, `stadium`: pill. */
    STADIUM,

    /** `A{text}`, `diam`. */
    DIAMOND,

    /** `A((text))`, `circle`. */
    CIRCLE,

    /** `A[[text]]`, `fr-rect`: a rectangle with a frame line down each side. */
    SUBROUTINE,

    /** `A[(text)]`, `cyl`: a database. */
    CYLINDER,

    /** `A(((text)))`, `dbl-circ`. */
    DOUBLE_CIRCLE,

    /** `A>text]`, `odd`: a rectangle with a notch on the left. */
    ODD,

    /** `A{{text}}`, `hex`. */
    HEXAGON,

    /** `A[/text/]`, `lean-r`: a parallelogram leaning right. */
    LEAN_RIGHT,

    /** `A[\text\]`, `lean-l`: a parallelogram leaning left. */
    LEAN_LEFT,

    /** `A[/text\]`, `trap-b`: wider at the bottom. */
    TRAPEZOID,

    /** `A[\text/]`, `trap-t`: wider at the top. */
    INV_TRAPEZOID,

    /** `A(-text-)`: an ellipse. Mermaid 12.2.0 parses it but cannot draw it (its issue 5976). */
    ELLIPSE,

    /** `datastore`: a box open at the sides. */
    DATASTORE,

    /** `folder`. */
    FOLDER,

    /** `bucket`. */
    BUCKET,

    /** `console`: a terminal window. */
    CONSOLE,

    /** `browser`: a browser window. */
    BROWSER,

    /** `person`: a head above a rounded body. */
    PERSON,

    /** `bang`: a spiky burst. */
    BANG,

    /** `cloud`. */
    CLOUD,

    /** `text`: a label with no outline. */
    TEXT,

    /** `notch-rect`: a card, a rectangle with its top left corner cut. */
    CARD,

    /** `lin-rect`: a rectangle with a second line down its left side. */
    LINED_RECTANGLE,

    /** `sm-circ`: a small filled circle, a start point. */
    SMALL_CIRCLE,

    /** `fr-circ`: a small circle in a ring, a stop point. */
    FRAMED_CIRCLE,

    /** `fork`: a filled bar. */
    FORK,

    /** `hourglass`. */
    HOURGLASS,

    /** `brace`: a comment with a curly brace on its left. */
    BRACE_LEFT,

    /** `brace-r`: a curly brace on the right. */
    BRACE_RIGHT,

    /** `braces`: curly braces on both sides. */
    BRACES,

    /** `bolt`: a lightning bolt. */
    BOLT,

    /** `doc`: a document, a rectangle with a wavy bottom. */
    DOCUMENT,

    /** `delay`: a rectangle with a round right end. */
    DELAY,

    /** `h-cyl`: a cylinder on its side. */
    HORIZONTAL_CYLINDER,

    /** `lin-cyl`: a cylinder with a second line under its top. */
    LINED_CYLINDER,

    /** `curv-trap`: a display, pointed on the left and round on the right. */
    CURVED_TRAPEZOID,

    /** `div-rect`: a rectangle with a band across its top. */
    DIVIDED_RECTANGLE,

    /** `tri`: a triangle pointing up. */
    TRIANGLE,

    /** `win-pane`: a rectangle with a line across its top and down its left. */
    WINDOW_PANE,

    /** `f-circ`: a small filled circle, a junction. */
    FILLED_CIRCLE,

    /** `notch-pent`: a loop limit, a rectangle with its top corners cut. */
    NOTCHED_PENTAGON,

    /** `flip-tri`: a triangle pointing down. */
    FLIPPED_TRIANGLE,

    /** `sl-rect`: a rectangle with a sloping top. */
    SLOPED_RECTANGLE,

    /** `docs`: a stack of documents. */
    DOCUMENTS,

    /** `st-rect`: a stack of rectangles. */
    STACKED_RECTANGLE,

    /** `bow-rect`: stored data, round on the left and hollowed on the right. */
    BOW_TIE_RECTANGLE,

    /** `cross-circ`: a circle with an X. */
    CROSSED_CIRCLE,

    /** `tag-doc`: a document with a folded corner. */
    TAGGED_DOCUMENT,

    /** `tag-rect`: a rectangle with a folded corner. */
    TAGGED_RECTANGLE,

    /** `flag`: paper tape, wavy at the top and bottom. */
    FLAG,

    /** `lin-doc`: a document with a second line down its left side. */
    LINED_DOCUMENT,

    /** `state`: a state, a rounded rectangle. */
    STATE,

    /** `choice`: a small diamond with no label. */
    CHOICE,

    /** `note`: a note, a rectangle in the note colours. */
    NOTE,

    /** `composite`: a composite state, a rounded rectangle. */
    COMPOSITE,

    /** `anchor`: a dot with no label. */
    ANCHOR,

    /** `icon`: an icon with its label below. */
    ICON,
    ;

    /** The name `model.json` uses: lower case, `-` for `_`. */
    public val modelName: String get() = name.lowercase().replace('_', '-')

    public companion object {
        // Every name Mermaid 12.2.0's shape data accepts (its `shapes` map: the short names, aliases and
        // internal aliases of `shapesDefs`, and the undocumented shapes, less those its check turns away
        // for upper case or `_`), and the shape it draws. Looked up only, never iterated for output.
        private val NAMES: HashMap<String, NodeShape> = HashMap<String, NodeShape>().also { m ->
            fun put(shape: NodeShape, vararg names: String) {
                for (n in names) m[n] = shape
            }
            put(RECTANGLE, "rect", "proc", "process", "rectangle")
            put(ROUND, "rounded", "event")
            put(STADIUM, "stadium", "terminal", "pill")
            put(SUBROUTINE, "fr-rect", "subprocess", "subproc", "framed-rectangle", "subroutine")
            put(CYLINDER, "cyl", "db", "database", "cylinder")
            put(DATASTORE, "datastore", "data-store")
            put(FOLDER, "folder", "directory")
            put(BUCKET, "bucket")
            put(CONSOLE, "console")
            put(BROWSER, "browser")
            put(PERSON, "person")
            put(CIRCLE, "circle", "circ")
            put(BANG, "bang")
            put(CLOUD, "cloud")
            put(DIAMOND, "diam", "decision", "diamond", "question")
            put(HEXAGON, "hex", "hexagon", "prepare")
            put(LEAN_RIGHT, "lean-r", "lean-right", "in-out")
            put(LEAN_LEFT, "lean-l", "lean-left", "out-in")
            put(TRAPEZOID, "trap-b", "priority", "trapezoid-bottom", "trapezoid")
            put(INV_TRAPEZOID, "trap-t", "manual", "trapezoid-top", "inv-trapezoid")
            put(DOUBLE_CIRCLE, "dbl-circ", "double-circle", "doublecircle")
            put(TEXT, "text")
            put(CARD, "notch-rect", "card", "notched-rectangle")
            put(LINED_RECTANGLE, "lin-rect", "lined-rectangle", "lined-process", "lin-proc", "shaded-process")
            put(SMALL_CIRCLE, "sm-circ", "start", "small-circle")
            put(FRAMED_CIRCLE, "fr-circ", "stop", "framed-circle")
            put(FORK, "fork", "join")
            put(HOURGLASS, "hourglass", "collate")
            put(BRACE_LEFT, "brace", "comment", "brace-l")
            put(BRACE_RIGHT, "brace-r")
            put(BRACES, "braces")
            put(BOLT, "bolt", "com-link", "lightning-bolt")
            put(DOCUMENT, "doc", "document")
            put(DELAY, "delay", "half-rounded-rectangle")
            put(HORIZONTAL_CYLINDER, "h-cyl", "das", "horizontal-cylinder")
            put(LINED_CYLINDER, "lin-cyl", "disk", "lined-cylinder")
            put(CURVED_TRAPEZOID, "curv-trap", "curved-trapezoid", "display")
            put(DIVIDED_RECTANGLE, "div-rect", "div-proc", "divided-rectangle", "divided-process")
            put(TRIANGLE, "tri", "extract", "triangle")
            put(WINDOW_PANE, "win-pane", "internal-storage", "window-pane")
            put(FILLED_CIRCLE, "f-circ", "junction", "filled-circle")
            put(NOTCHED_PENTAGON, "notch-pent", "loop-limit", "notched-pentagon")
            put(FLIPPED_TRIANGLE, "flip-tri", "manual-file", "flipped-triangle")
            put(SLOPED_RECTANGLE, "sl-rect", "manual-input", "sloped-rectangle")
            put(DOCUMENTS, "docs", "documents", "st-doc", "stacked-document")
            put(STACKED_RECTANGLE, "st-rect", "procs", "processes", "stacked-rectangle")
            put(BOW_TIE_RECTANGLE, "bow-rect", "stored-data", "bow-tie-rectangle")
            put(CROSSED_CIRCLE, "cross-circ", "summary", "crossed-circle")
            put(TAGGED_DOCUMENT, "tag-doc", "tagged-document")
            put(TAGGED_RECTANGLE, "tag-rect", "tagged-rectangle", "tag-proc", "tagged-process")
            put(FLAG, "flag", "paper-tape")
            put(ODD, "odd")
            put(LINED_DOCUMENT, "lin-doc", "lined-document")
            put(STATE, "state")
            put(CHOICE, "choice")
            put(NOTE, "note")
            put(COMPOSITE, "composite")
            put(ANCHOR, "anchor")
            put(ICON, "icon")
        }

        // The vertex types Mermaid's bracket syntax sets (flow.jison), for reading its database.
        private val BRACKET_TYPES: HashMap<String, NodeShape> = HashMap<String, NodeShape>().also { m ->
            m["square"] = RECTANGLE
            m["round"] = ROUND
            m["ellipse"] = ELLIPSE
            m["inv_trapezoid"] = INV_TRAPEZOID
            m["lean_right"] = LEAN_RIGHT
            m["lean_left"] = LEAN_LEFT
        }

        /** The shape shape data's `shape: [name]` gives, or null when Mermaid 12.2.0 has no such name. */
        public fun forName(name: String): NodeShape? = NAMES[name]

        /**
         * The shape for a vertex type as Mermaid's database holds it: a bracket type such as `square`
         * or `lean_right`, a shape data name, or null for a node with no shape.
         */
        public fun forMermaidType(type: String?): NodeShape? {
            if (type == null) return RECTANGLE
            return BRACKET_TYPES[type] ?: NAMES[type]
        }
    }
}

/**
 * What shape data (`A@{ … }`) says about a node's icon or image: Mermaid's `icon`, `img`, `form`,
 * `pos`, `constraint`, `w` and `h`, each null when not given. merfolk does not fetch icons or images;
 * the scene draws a placeholder box where they go (conformance/README.md, layout choice 12).
 *
 * @property icon the icon name, such as `fa:bell`.
 * @property image the image URL.
 * @property form the icon's frame: `square`, `circle`, `rounded`, or anything else for none.
 * @property pos where the label goes: `t` above, anything else below.
 * @property constraint `on` to keep the image's aspect ratio.
 * @property width the asset width (`w`), when given, finite and not 0, as written; the scene draws
 *   it clamped to 0 through 10,000.
 * @property height the asset height (`h`), when given, finite and not 0, as written; the scene draws
 *   it clamped to 0 through 10,000.
 */
@MerfolkPreview
public class NodeAsset(
    public val icon: String? = null,
    public val image: String? = null,
    public val form: String? = null,
    public val pos: String? = null,
    public val constraint: String? = null,
    public val width: Double? = null,
    public val height: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is NodeAsset && icon == other.icon && image == other.image && form == other.form && pos == other.pos &&
            constraint == other.constraint && width == other.width && height == other.height

    override fun hashCode(): Int {
        var result = icon?.hashCode() ?: 0
        result = 31 * result + (image?.hashCode() ?: 0)
        result = 31 * result + (form?.hashCode() ?: 0)
        result = 31 * result + (pos?.hashCode() ?: 0)
        result = 31 * result + (constraint?.hashCode() ?: 0)
        result = 31 * result + (width?.hashCode() ?: 0)
        result = 31 * result + (height?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "NodeAsset(icon=$icon, image=$image, form=$form, pos=$pos, constraint=$constraint, width=$width, height=$height)"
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
 * @property labelMarkdown the label's Markdown source when Mermaid reads the label as Markdown, else null:
 *   a Markdown string (trimmed), or a label given in shape data (`A@{ label: "…" }`) without
 *   `labelType: text` or `string` (as written, not trimmed).
 * @property labelSpans bold and italic runs of a Markdown label, offsets into [label]; empty for plain text.
 * @property click the node's `click` link or callback, or null.
 * @property tooltip the tooltip of a `click` statement, or null.
 * @property asset the icon or image shape data gives the node, or null.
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
    public val asset: NodeAsset? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowNode && id == other.id && elementId == other.elementId && label == other.label &&
            shape == other.shape && range == other.range && parent == other.parent && classes == other.classes &&
            styles == other.styles && labelMarkdown == other.labelMarkdown && labelSpans == other.labelSpans &&
            click == other.click && tooltip == other.tooltip && asset == other.asset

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
        result = 31 * result + (asset?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "FlowNode($elementId, \"$label\", $shape, $range" + (if (parent == null) "" else ", parent=$parent") +
            (if (classes.isEmpty()) "" else ", classes=$classes") + (if (styles.isEmpty()) "" else ", styles=$styles") +
            (if (labelMarkdown == null) "" else ", markdown") + (if (click == null) "" else ", $click") +
            (if (asset == null) "" else ", $asset") + ")"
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
 * @property range from the start of the source node to the end of the target node. An edge that a
 *   node list made (`A & B --> C`) runs from its own source node to its own target node.
 * @property head the mark at the [to] end.
 * @property startHead the mark at the [from] end: [EdgeHead.NONE] except for links with a mark at
 *   both ends (`<-->`, `x--x`, `o--o`, and their dotted and thick forms), where it is the same as [head].
 * @property mermaidId Mermaid's id for the edge, which edge data (`L_A_B_0@{ … }`) and `class` name it
 *   by: the source's ([userId]) when it has one, else `L_` + [from] + `_` + [to] + `_` + a counter, 0 for
 *   the first edge between the two and then 2, 3, … (Mermaid skips 1).
 * @property userId the id the source gave the edge (`A e1@--> B`), or null. As in Mermaid, an edge gets the
 *   id only if no earlier edge has it, and in a node list only the edge from the last source node to
 *   the first target node gets it.
 * @property animate Mermaid's `animate` edge data (`e1@{ animate: true }`) was truthy. Recorded only:
 *   merfolk does not animate edges yet.
 * @property animation Mermaid's `animation` edge data (`fast`, `slow`), or null. Recorded only. The
 *   name is passed through as written, not checked against the names Mermaid's styles know.
 * @property classes the classes given to the edge by `class` (by Mermaid's edge id, [mermaidId]), in order.
 * @property styles the declarations of the last `linkStyle` that names the edge's index, as written, with
 *   Mermaid's `fill:none` added when they set no fill; the `linkStyle default` ones are
 *   [FlowchartModel.defaultEdgeStyles].
 * @property interpolate the edge's curve as Mermaid's `FlowDB` holds it (its `interpolate`), or null for
 *   none: from `linkStyle … interpolate`, the default one when the edge came after `linkStyle default
 *   interpolate`, or edge data's `curve` (`e1@{ curve: linear }`, its text when truthy), whichever came
 *   last. The name is passed through as written; the scene draws the names it knows and Pele's curve for
 *   any other.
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
    public val mermaidId: String,
    public val startHead: EdgeHead = EdgeHead.NONE,
    public val userId: String? = null,
    public val animate: Boolean = false,
    public val animation: String? = null,
    public val classes: List<String> = emptyList(),
    public val styles: List<String> = emptyList(),
    public val interpolate: String? = null,
    public val labelMarkdown: String? = null,
    public val labelSpans: List<TextSpan> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is FlowEdge && elementId == other.elementId && from == other.from && to == other.to &&
            stroke == other.stroke && head == other.head && length == other.length && label == other.label &&
            range == other.range && mermaidId == other.mermaidId && startHead == other.startHead && userId == other.userId &&
            animate == other.animate && animation == other.animation && classes == other.classes && styles == other.styles &&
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
        result = 31 * result + mermaidId.hashCode()
        result = 31 * result + startHead.hashCode()
        result = 31 * result + (userId?.hashCode() ?: 0)
        result = 31 * result + animate.hashCode()
        result = 31 * result + (animation?.hashCode() ?: 0)
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + (interpolate?.hashCode() ?: 0)
        result = 31 * result + (labelMarkdown?.hashCode() ?: 0)
        result = 31 * result + labelSpans.hashCode()
        return result
    }

    override fun toString(): String {
        val extra = StringBuilder()
        if (startHead != EdgeHead.NONE) extra.append(", startHead=").append(startHead)
        if (userId != null) extra.append(", userId=").append(userId)
        if (animate) extra.append(", animate")
        if (animation != null) extra.append(", animation=").append(animation)
        if (styles.isNotEmpty()) extra.append(", styles=").append(styles)
        if (interpolate != null) extra.append(", interpolate=").append(interpolate)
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
    override val direction: FlowDirection,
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
    override val isEmpty: Boolean
        get() = nodes.isEmpty()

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
