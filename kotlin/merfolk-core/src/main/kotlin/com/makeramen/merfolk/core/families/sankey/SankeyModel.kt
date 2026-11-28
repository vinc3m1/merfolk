package com.makeramen.merfolk.core

// The Sankey diagram model: preview tier. Port changes line by line to SankeyModel.swift.
//
// The fields are what Mermaid 12.2.0's sankey database (diagrams/sankey/sankeyDB.ts) holds after a
// parse: the nodes in the order a record first names them, the links in record order with
// `parseFloat` of their value, and the `sankey:` settings its renderer reads (sankeyRenderer.ts).

/** How the layout puts a node in a column: d3-sankey's `sankeyJustify`, `sankeyLeft`, `sankeyRight`, `sankeyCenter`. */
@MerfolkPreview
public enum class SankeyAlignment {
    /** Mermaid's default: as left, but a node with no outgoing link goes to the last column. */
    JUSTIFY,

    /** Each node at its depth: the longest run of links from a node with none coming in. */
    LEFT,

    /** Each node as far right as the longest run of links after it allows. */
    RIGHT,

    /** As left, but a node with no incoming link moves next to the nearest node it links to. */
    CENTER,
}

/** How node labels are drawn: Mermaid's `labelStyle`. */
@MerfolkPreview
public enum class SankeyLabelStyle {
    /** Plain text beside the node, on the side towards the middle of the chart. */
    LEGACY,

    /** Text with an outline of the background colour, on the side away from the node with the most flow. */
    OUTLINED,
}

/** One `sankey.nodeColors` entry: the node [id] and the [color] written for it. */
@MerfolkPreview
public class SankeyNodeColor internal constructor(public val id: String, public val color: String) {
    override fun equals(other: Any?): Boolean = other is SankeyNodeColor && id == other.id && color == other.color

    override fun hashCode(): Int = 31 * id.hashCode() + color.hashCode()

    override fun toString(): String = "SankeyNodeColor($id, $color)"
}

/**
 * The `sankey:` settings Mermaid's renderer reads, with its defaults: the chart's [width] and
 * [height] (the extent d3-sankey lays the nodes out in; labels may reach past it), [nodeWidth],
 * [nodePadding] (the gap between the nodes of a column, 15 more with [showValues]), [alignment],
 * [showValues] (a node's label adds its value, rounded to two decimals, between [prefix] and
 * [suffix]), [labelStyle], [linkColor] as written (`gradient`, `source`, `target`, a colour, or other
 * text, which leaves the links unstroked as SVG does), and [nodeColors] (each id once, the last text
 * given for it; a node whose text is not a colour is drawn in the text colour, as SVG falls back).
 */
@MerfolkPreview
public class SankeySettings internal constructor(
    public val width: Double = 600.0,
    public val height: Double = 400.0,
    public val nodeWidth: Double = 10.0,
    public val nodePadding: Double = 12.0,
    public val alignment: SankeyAlignment = SankeyAlignment.JUSTIFY,
    public val showValues: Boolean = true,
    public val prefix: String = "",
    public val suffix: String = "",
    public val labelStyle: SankeyLabelStyle = SankeyLabelStyle.LEGACY,
    public val linkColor: String = "gradient",
    public val nodeColors: List<SankeyNodeColor> = emptyList(),
) {
    /** The colour written for node [id] in [nodeColors], or null. */
    public fun colorOf(id: String): String? {
        for (c in nodeColors) if (c.id == id) return c.color
        return null
    }

    override fun equals(other: Any?): Boolean =
        other is SankeySettings && width == other.width && height == other.height && nodeWidth == other.nodeWidth &&
            nodePadding == other.nodePadding && alignment == other.alignment && showValues == other.showValues &&
            prefix == other.prefix && suffix == other.suffix && labelStyle == other.labelStyle && linkColor == other.linkColor &&
            nodeColors == other.nodeColors

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + nodeWidth.hashCode()
        result = 31 * result + nodePadding.hashCode()
        result = 31 * result + alignment.hashCode()
        result = 31 * result + showValues.hashCode()
        result = 31 * result + prefix.hashCode()
        result = 31 * result + suffix.hashCode()
        result = 31 * result + labelStyle.hashCode()
        result = 31 * result + linkColor.hashCode()
        result = 31 * result + nodeColors.hashCode()
        return result
    }

    override fun toString(): String =
        "SankeySettings(width=$width, height=$height, nodeWidth=$nodeWidth, nodePadding=$nodePadding, alignment=$alignment, " +
            "showValues=$showValues, prefix=$prefix, suffix=$suffix, labelStyle=$labelStyle, linkColor=$linkColor, nodeColors=$nodeColors)"

    internal companion object {
        val DEFAULT = SankeySettings()
    }
}

/**
 * A node: its [id] (the field as Mermaid keeps it: trimmed, `""` read as `"`), its [elementId]
 * (`node:` + id) and the [range] of the field that first names it.
 */
@MerfolkPreview
public class SankeyNode internal constructor(public val id: String, public val elementId: String, public val range: SourceRange) {
    override fun equals(other: Any?): Boolean = other is SankeyNode && id == other.id && elementId == other.elementId && range == other.range

    override fun hashCode(): Int = 31 * (31 * id.hashCode() + elementId.hashCode()) + range.hashCode()

    override fun toString(): String = "SankeyNode($id)"
}

/**
 * A link, one record `source,target,value`: its [elementId] (`link:` + its index), the indices of its
 * [source] and [target] in [SankeyModel.nodes], its [value] (JavaScript's `parseFloat` of the third
 * field: `12abc` is 12, `abc` is NaN) and the [range] of the record.
 */
@MerfolkPreview
public class SankeyLink internal constructor(
    public val elementId: String,
    public val source: Int,
    public val target: Int,
    public val value: Double,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is SankeyLink && elementId == other.elementId && source == other.source && target == other.target &&
            value.toBits() == other.value.toBits() && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + source
        result = 31 * result + target
        result = 31 * result + value.toBits().hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "SankeyLink($elementId, $source -> $target, $value)"
}

/**
 * A Sankey diagram (`sankey` or `sankey-beta`): its [nodes] in first-mention order, its [links] in
 * record order, the [settings], the frontmatter `title` (Mermaid's renderer does not draw it; merfolk
 * reads it out as the diagram's accessibility title) and the source's `themeVariables`.
 */
@MerfolkPreview
public class SankeyModel internal constructor(
    public val nodes: List<SankeyNode>,
    public val links: List<SankeyLink>,
    public val settings: SankeySettings = SankeySettings.DEFAULT,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = nodes.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is SankeyModel && nodes == other.nodes && links == other.links && settings == other.settings &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = nodes.hashCode()
        result = 31 * result + links.hashCode()
        result = 31 * result + settings.hashCode()
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "SankeyModel(nodes=$nodes, links=$links)"
}
