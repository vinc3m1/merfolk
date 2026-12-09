package com.makeramen.merfolk.core

// The Ishikawa (fishbone) diagram model: preview tier. Port changes line by line to IshikawaModel.swift.
//
// The model keeps what Mermaid 12.2.0's IshikawaDB holds after a parse (diagrams/ishikawa/ishikawaDb.ts):
// the tree from the effect (its root) down, node by node in source order, which is the tree's preorder,
// each with its parent and the level the database gave it. Element ids come from the source order
// (`effect`, then `cause:1`, `cause:2`, …), which a line appended later never changes.

/**
 * One node of an Ishikawa diagram: the effect (the problem, [index] 0) or a cause.
 *
 * @property index the node's place in source order: 0 for the effect.
 * @property elementId the scene element's id: `effect` for the effect, `cause:` + [index] for a cause.
 * @property label the line's text, trimmed, as written (Mermaid's `text` before its sanitizeText).
 * @property level 0 for the effect; for a cause, IshikawaDB's level: its indentation less the first
 *   cause's, plus 1, and at least 1.
 * @property parent the [index] of the node it hangs from, or null for the effect.
 */
@MerfolkPreview
public class IshikawaNode internal constructor(
    public val index: Int,
    public val elementId: String,
    public val label: String,
    public val level: Int,
    public val parent: Int?,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is IshikawaNode && index == other.index && elementId == other.elementId && label == other.label &&
            level == other.level && parent == other.parent && range == other.range

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + level
        result = 31 * result + (parent ?: -1)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "IshikawaNode($elementId, \"$label\", level=$level, parent=$parent)"
}

/**
 * An Ishikawa diagram (`ishikawa`, `ishikawa-beta`): [nodes] in source order (the effect first, then
 * its causes in preorder), the frontmatter `title`, the source's `themeVariables`, and the
 * `ishikawa:` setting merfolk draws with, [diagramPadding] (the margin round the diagram, Mermaid's
 * `ishikawa.diagramPadding`, 20 by default). Mermaid's grammar has no `accTitle` or `accDescr`; an
 * Ishikawa diagram has no direction.
 */
@MerfolkPreview
public class IshikawaModel internal constructor(
    public val nodes: List<IshikawaNode>,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val diagramPadding: Double = DEFAULT_PADDING,
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = nodes.isEmpty()

    /** The effect: the first node, or null for a diagram with none yet. */
    public val effect: IshikawaNode?
        get() = if (nodes.isEmpty()) null else nodes[0]

    override fun equals(other: Any?): Boolean =
        other is IshikawaModel && nodes == other.nodes && title == other.title && themeVariables == other.themeVariables &&
            diagramPadding == other.diagramPadding

    override fun hashCode(): Int {
        var result = nodes.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + diagramPadding.hashCode()
        return result
    }

    override fun toString(): String = "IshikawaModel(nodes=$nodes)"

    internal companion object {
        const val DEFAULT_PADDING: Double = 20.0
    }
}
