package com.makeramen.merfolk.core

// The treemap model: preview tier. Port changes line by line to TreemapModel.swift.
//
// The nodes are what Mermaid 12.2.0's TreeMapDB holds after its parser's populate (diagrams/treemap/
// parser.ts and utils.ts' buildHierarchy): every item in source order, each a section (a name, which
// may hold items) or a leaf (a name and a value), placed under the last section before it that is
// indented less; the `classDef`s, the common title and accessibility texts, and the `treemap:`
// settings the renderer reads.

/**
 * One item of a treemap, a section or a leaf: its [name] (the text between the quotes), [isLeaf],
 * [value] (a leaf's number as Mermaid's value converter reads it, `parseFloat` without the commas:
 * NaN for `.`; null for a section), [classSelector] (`:::name`, or null), [styles] (the declarations
 * of that `classDef`, Mermaid's `cssCompiledStyles`; empty for none), its [parent] (an index into
 * [TreemapModel.nodes], -1 at the top), [children] (indices, in source order; a section with none is
 * drawn as a leaf, as d3 counts it), [depth] (0 at the top), [indent] (the indentation as Mermaid reads
 * it, in characters), [elementId] (`section:` or `leaf:` and its index) and the [range] of its row.
 */
@MerfolkPreview
public class TreemapNode internal constructor(
    public val name: String,
    public val isLeaf: Boolean,
    public val value: Double?,
    public val classSelector: String?,
    public val styles: List<String>,
    public val parent: Int,
    public val children: List<Int>,
    public val depth: Int,
    public val indent: Int,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is TreemapNode && name == other.name && isLeaf == other.isLeaf && sameValue(value, other.value) &&
            classSelector == other.classSelector && styles == other.styles && parent == other.parent && children == other.children &&
            depth == other.depth && indent == other.indent && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + isLeaf.hashCode()
        result = 31 * result + (value?.toRawBits()?.hashCode() ?: 0)
        result = 31 * result + (classSelector?.hashCode() ?: 0)
        result = 31 * result + styles.hashCode()
        result = 31 * result + parent
        result = 31 * result + children.hashCode()
        result = 31 * result + depth
        result = 31 * result + indent
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "TreemapNode($elementId, \"$name\"" + (if (value == null) "" else ", " + JsNumber.string(value)) + ")"

    private fun sameValue(a: Double?, b: Double?): Boolean = if (a == null || b == null) a == b else a.toRawBits() == b.toRawBits()
}

/** A `classDef`: its [id] and its [styles], the declarations as Mermaid's addClass splits them (at `;` and at `,` not after `\`). */
@MerfolkPreview
public class TreemapClassDef internal constructor(
    public val id: String,
    public val styles: List<String>,
) {
    override fun equals(other: Any?): Boolean = other is TreemapClassDef && id == other.id && styles == other.styles

    override fun hashCode(): Int = 31 * id.hashCode() + styles.hashCode()

    override fun toString(): String = "TreemapClassDef($id, $styles)"
}

/**
 * A treemap (`treemap`, `treemap-beta`): its [nodes] in source order (each section before the items
 * under it), the [roots] (the top-level nodes, Mermaid's outer nodes), the [classDefs] in the order
 * first defined, the [title] of a `title` statement (the last one; null for none or an empty one),
 * `accTitle`, `accDescr`, the frontmatter title ([frontmatterTitle], which Mermaid's render draws when no
 * `title` statement gives one), the `treemap:` settings and the source's `themeVariables`.
 */
@MerfolkPreview
public class TreemapModel internal constructor(
    public val nodes: List<TreemapNode>,
    public val roots: List<Int>,
    public val classDefs: List<TreemapClassDef> = emptyList(),
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val settings: TreemapSettings = TreemapSettings.DEFAULT,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Treemaps have no direction. */
    override val direction: FlowDirection? get() = null

    /** True with no node and no title: nothing to draw. */
    override val isEmpty: Boolean
        get() = nodes.isEmpty() && title == null && frontmatterTitle == null

    /** The title the diagram draws (above the tiles, as Mermaid's renderer puts it): the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is TreemapModel && nodes == other.nodes && roots == other.roots && classDefs == other.classDefs && title == other.title &&
            accTitle == other.accTitle && accDescr == other.accDescr && frontmatterTitle == other.frontmatterTitle &&
            settings == other.settings && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = nodes.hashCode()
        result = 31 * result + roots.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + settings.hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "TreemapModel(nodes=$nodes" + (if (title == null) "" else ", title=$title") + ")"
}

/**
 * The `treemap:` settings Mermaid's renderer reads, as set (Mermaid's defaults otherwise): [padding]
 * between tiles (10), [diagramPadding] around the drawing (8), [showValues] (true), [nodeWidth] and
 * [nodeHeight] (100 and 40; the drawing is ten times each wide and tall, or 960 and 500 for 0) and
 * [valueFormat] (d3-format's specifier for the values, `,`).
 */
@MerfolkPreview
public class TreemapSettings internal constructor(
    public val padding: Double = 10.0,
    public val diagramPadding: Double = 8.0,
    public val showValues: Boolean = true,
    public val nodeWidth: Double = 100.0,
    public val nodeHeight: Double = 40.0,
    public val valueFormat: String = ",",
) {
    /** The drawing's width before Mermaid's view box trims it: `nodeWidth × 10`, or 960 for 0. */
    public val width: Double get() = if (nodeWidth != 0.0) nodeWidth * 10.0 else 960.0

    /** The drawing's height below the title: `nodeHeight × 10`, or 500 for 0. */
    public val height: Double get() = if (nodeHeight != 0.0) nodeHeight * 10.0 else 500.0

    override fun equals(other: Any?): Boolean =
        other is TreemapSettings && padding.toRawBits() == other.padding.toRawBits() &&
            diagramPadding.toRawBits() == other.diagramPadding.toRawBits() && showValues == other.showValues &&
            nodeWidth.toRawBits() == other.nodeWidth.toRawBits() && nodeHeight.toRawBits() == other.nodeHeight.toRawBits() &&
            valueFormat == other.valueFormat

    override fun hashCode(): Int {
        var result = padding.toRawBits().hashCode()
        result = 31 * result + diagramPadding.toRawBits().hashCode()
        result = 31 * result + showValues.hashCode()
        result = 31 * result + nodeWidth.toRawBits().hashCode()
        result = 31 * result + nodeHeight.toRawBits().hashCode()
        result = 31 * result + valueFormat.hashCode()
        return result
    }

    internal companion object {
        val DEFAULT: TreemapSettings = TreemapSettings()
    }
}
