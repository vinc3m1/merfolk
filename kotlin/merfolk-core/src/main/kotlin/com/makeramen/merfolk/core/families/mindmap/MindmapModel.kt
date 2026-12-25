package com.makeramen.merfolk.core

// The mindmap model: preview tier. Port changes line by line to MindmapModel.swift.
//
// The model keeps what Mermaid 12.2.0's MindmapDB holds after a parse (diagrams/mindmap/mindmapDb.ts):
// the nodes in source order, which is the tree's preorder, each with its parent, its shape (Mermaid's
// node type), its level (its indentation less the root's) and its decorations, and the colour section
// MindmapDB's getData() assigns. Element ids come from the source (node ids), which a line appended
// later never changes.

/**
 * A node's shape: Mermaid's node type, by the brackets around its text. `DEFAULT` is a node written
 * without brackets, which Mermaid's redux themes draw as a rounded box.
 */
@MerfolkPreview
public enum class MindmapShape {
    /** `id` alone (Mermaid's `DEFAULT`, `NO_BORDER`). */
    DEFAULT,

    /** `id(text)`. */
    ROUNDED_RECT,

    /** `id[text]`. */
    RECT,

    /** `id((text))`. */
    CIRCLE,

    /** `id)text(`, and `(` opened with a closer other than `)`. */
    CLOUD,

    /** `id))text((`. */
    BANG,

    /** `id{{text}}`. */
    HEXAGON,
}

/**
 * One mindmap node.
 *
 * @property index Mermaid's id for the node: its place in source order, 0 for the root.
 * @property id the id as written (`root` in `root((text))`; the text itself for a node without one).
 * @property elementId the scene element's id: `node:` + [id], with `#2`, `#3`, … for a later node of the same id.
 * @property label the text as written (Mermaid's `descr`), which Mermaid reads as Markdown.
 * @property text what is drawn: [label] read as Markdown, with [spans] for its bold and italic runs.
 * @property shape the node's shape.
 * @property level the node's indentation less the root's, in UTF-16 units (a tab counts one).
 * @property parent the [index] of the node it hangs from, or null for the root.
 * @property section the colour section: the index of the root's child it is under, mod 11 (or its
 *   depth less one, mod 11, with `mindmap.colorBy: depth`); null for the root.
 * @property icon the `::icon(…)` decoration, as written (merfolk draws no icon fonts).
 * @property cssClass the `:::` decoration, as written (CSS classes; merfolk keeps them as data).
 */
@MerfolkPreview
public class MindmapNode internal constructor(
    public val index: Int,
    public val id: String,
    public val elementId: String,
    public val label: String,
    public val text: String,
    public val spans: List<TextSpan>,
    public val shape: MindmapShape,
    public val level: Int,
    public val parent: Int?,
    public val section: Int?,
    public val icon: String?,
    public val cssClass: String?,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is MindmapNode && index == other.index && id == other.id && elementId == other.elementId &&
            label == other.label && text == other.text && spans == other.spans && shape == other.shape &&
            level == other.level && parent == other.parent && section == other.section && icon == other.icon &&
            cssClass == other.cssClass && range == other.range

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + spans.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + level
        result = 31 * result + (parent ?: -1)
        result = 31 * result + (section ?: -1)
        result = 31 * result + (icon?.hashCode() ?: 0)
        result = 31 * result + (cssClass?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "MindmapNode($elementId, \"$label\", $shape, level=$level, parent=$parent)"

    /** This node with [section] for its colour section. */
    internal fun withSection(section: Int?): MindmapNode =
        MindmapNode(index, id, elementId, label, text, spans, shape, level, parent, section, icon, cssClass, range)

    /** This node with its decorations set. */
    internal fun decorated(icon: String?, cssClass: String?): MindmapNode =
        MindmapNode(index, id, elementId, label, text, spans, shape, level, parent, section, icon, cssClass, range)
}

/**
 * A mindmap (`mindmap`): [nodes] in source order (the root first, then the tree in preorder), the
 * frontmatter `title`, the source's `themeVariables`, and the `mindmap:` settings merfolk draws with:
 * [maxNodeWidth] (where labels wrap, Mermaid's `mindmap.maxNodeWidth`, 200 by default) and
 * [colorByDepth] (`mindmap.colorBy: depth`), and [markdownAutoWrap] (`markdownAutoWrap`: false keeps
 * labels on the lines they are written on). Mermaid's mindmap grammar has no `accTitle` or
 * `accDescr`; a mindmap has no direction.
 */
@MerfolkPreview
public class MindmapModel internal constructor(
    public val nodes: List<MindmapNode>,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val maxNodeWidth: Double = DEFAULT_MAX_NODE_WIDTH,
    public val colorByDepth: Boolean = false,
    public val markdownAutoWrap: Boolean = true,
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = nodes.isEmpty()

    /** The edges: one from each node but the root to its parent, as Mermaid's generateEdges makes them, in preorder. */
    public val edges: List<MindmapEdge>
        get() {
            val out = ArrayList<MindmapEdge>(if (nodes.isEmpty()) 0 else nodes.size - 1)
            for (n in nodes) {
                val p = n.parent ?: continue
                if (p < 0 || p >= nodes.size) continue
                out.add(MindmapEdge(nodes[p], n))
            }
            return out
        }

    override fun equals(other: Any?): Boolean =
        other is MindmapModel && nodes == other.nodes && title == other.title && themeVariables == other.themeVariables &&
            maxNodeWidth == other.maxNodeWidth && colorByDepth == other.colorByDepth &&
            markdownAutoWrap == other.markdownAutoWrap

    override fun hashCode(): Int {
        var result = nodes.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + maxNodeWidth.hashCode()
        result = 31 * result + colorByDepth.hashCode()
        result = 31 * result + markdownAutoWrap.hashCode()
        return result
    }

    override fun toString(): String = "MindmapModel(nodes=$nodes)"

    internal companion object {
        const val DEFAULT_MAX_NODE_WIDTH: Double = 200.0
    }
}

/**
 * The line from [from] (the parent) to [to] (the child): Mermaid's `edge_<parent>_<child>`.
 * [elementId] is `edge:` + the child's element id without `node:`: each node but the root has one
 * link, to its parent, and node element ids are unique, so link ids are too (two ids joined by `->`
 * were not, since an id may hold `->`).
 */
@MerfolkPreview
public class MindmapEdge internal constructor(public val from: MindmapNode, public val to: MindmapNode) {
    public val elementId: String
        get() = "edge:" + to.elementId.substring(5)

    override fun equals(other: Any?): Boolean = other is MindmapEdge && from == other.from && to == other.to

    override fun hashCode(): Int = 31 * from.hashCode() + to.hashCode()
}
