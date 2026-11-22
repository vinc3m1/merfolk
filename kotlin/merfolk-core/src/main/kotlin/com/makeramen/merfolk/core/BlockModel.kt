package com.makeramen.merfolk.core

// The block diagram model: preview tier. Port changes line by line to BlockModel.swift.
//
// The fields are what Mermaid 12.2.0's block database (diagrams/block/blockDB.ts) holds after a parse:
// its map of blocks in insertion order (getBlocksFlat), the hierarchy of blocks under the root
// (getBlocks and each composite's children), the edges and the style classes. Texts are as written,
// with Mermaid's entity placeholders turned back into the source's `#name;` (as the oracle's
// projection does). Mermaid's quirks are kept, because its renderer draws from the same database: a
// block in a chain of links after the first link, and a composite whose header is a link, have no id
// (null here, `undefined` in Mermaid); a block that a `class` statement names before it is declared
// is in the map but never in the hierarchy.

/** A block's type: Mermaid's `BlockType` for a block, by its [mermaidName]. */
@MerfolkPreview
public enum class BlockType(public val mermaidName: String) {
    /** A bare id, or brackets that do not pair (`a("x"]`): drawn as a rectangle. */
    NA("na"),

    /** `a["x"]`. */
    SQUARE("square"),

    /** `a("x")`: a rectangle with corners of radius 5. */
    ROUND("round"),

    /** `a(("x"))`. */
    CIRCLE("circle"),

    /** `a>"x"]`: a rectangle with a notch on the left. */
    ODD("rect_left_inv_arrow"),

    /** `a{"x"}`. */
    DIAMOND("diamond"),

    /** `a{{"x"}}`. */
    HEXAGON("hexagon"),

    /** `a(["x"])`. */
    STADIUM("stadium"),

    /** `a[["x"]]`. */
    SUBROUTINE("subroutine"),

    /** `a[("x")]`. */
    CYLINDER("cylinder"),

    /** `a((("x")))`. */
    DOUBLE_CIRCLE("doublecircle"),

    /** `a[/"x"/]`. */
    LEAN_RIGHT("lean_right"),

    /** `a[\"x"\]`. */
    LEAN_LEFT("lean_left"),

    /** `a[/"x"\]`. */
    TRAPEZOID("trapezoid"),

    /** `a[\"x"/]`. */
    INV_TRAPEZOID("inv_trapezoid"),

    /** `a<["x"]>(right)`. */
    BLOCK_ARROW("block_arrow"),

    /** `space` or `space:n`: an empty cell. */
    SPACE("space"),

    /** `block:id` … `end` or `block` … `end`, and the root. */
    COMPOSITE("composite"),
    ;

    internal companion object {
        /** blockDB's typeStr2Type: the type an opening and a closing bracket make. */
        fun ofBrackets(typeStr: String): BlockType = when (typeStr) {
            "[]" -> SQUARE
            "()" -> ROUND
            "(())" -> CIRCLE
            ">]" -> ODD
            "{}" -> DIAMOND
            "{{}}" -> HEXAGON
            "([])" -> STADIUM
            "[[]]" -> SUBROUTINE
            "[()]" -> CYLINDER
            "((()))" -> DOUBLE_CIRCLE
            "[//]" -> LEAN_RIGHT
            "[\\\\]" -> LEAN_LEFT
            "[/\\]" -> TRAPEZOID
            "[\\/]" -> INV_TRAPEZOID
            "<[]>" -> BLOCK_ARROW
            else -> NA
        }
    }
}

/**
 * One block as Mermaid's database holds it: its [id] (null for a block Mermaid gives no id), [type]
 * (null where Mermaid's is undefined), [label] (null where undefined; a composite's is empty unless its
 * header gives one), [widthInColumns] (`a:3`; 1 for a lone block, null for one written in a link),
 * [columns] (a composite's `columns n`, -1 for `columns auto` or none at the root; null where
 * unset), [spaceCount] (`space:n`), the block arrow's [directions] as lexed (`right`, ` down`, `x `),
 * [classes] and [styles] (from `class` and `style` statements), [colorIndex] (a composite's palette
 * slot, in declaration order), the blocks the hierarchy holds under it ([children], indices into
 * [BlockModel.nodes]), whether Mermaid
 * made the id up ([generated]: a space block, its copies and a composite without an id), its
 * [elementId] in scenes and the [range] of the statement that made it.
 */
@MerfolkPreview
public class BlockNode internal constructor(
    public val id: String?,
    public val type: BlockType?,
    public val label: String?,
    public val widthInColumns: Double?,
    public val columns: Double?,
    public val spaceCount: Double?,
    public val directions: List<String>?,
    public val classes: List<String>?,
    public val styles: List<String>?,
    public val colorIndex: Int?,
    public val children: List<Int>,
    public val generated: Boolean,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is BlockNode && id == other.id && type == other.type && label == other.label && widthInColumns == other.widthInColumns &&
            columns == other.columns && spaceCount == other.spaceCount && directions == other.directions && classes == other.classes &&
            styles == other.styles && colorIndex == other.colorIndex && children == other.children && generated == other.generated &&
            elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = id?.hashCode() ?: 0
        result = 31 * result + (type?.hashCode() ?: 0)
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + (widthInColumns?.hashCode() ?: 0)
        result = 31 * result + (columns?.hashCode() ?: 0)
        result = 31 * result + (spaceCount?.hashCode() ?: 0)
        result = 31 * result + (directions?.hashCode() ?: 0)
        result = 31 * result + (classes?.hashCode() ?: 0)
        result = 31 * result + (styles?.hashCode() ?: 0)
        result = 31 * result + (colorIndex ?: 0)
        result = 31 * result + children.hashCode()
        result = 31 * result + generated.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "BlockNode($id, ${type?.mermaidName}, \"$label\", ${children.size} children)"
}

/** An edge's end, by Mermaid's arrow type name ([mermaidName]). */
@MerfolkPreview
public enum class BlockArrow(public val mermaidName: String) {
    /** No arrowhead: `---` at the end. */
    NONE(""),

    /** No arrowhead at the start (Mermaid's `arrow_open`). */
    OPEN("arrow_open"),

    /** `>` or `<`. */
    POINT("arrow_point"),

    /** `x`. */
    CROSS("arrow_cross"),

    /** `o`. */
    CIRCLE("arrow_circle"),
}

/**
 * An edge, `a --> b` or `a -- "label" --> b`: its [id] as Mermaid makes it (`<count>-<start>-<end>`),
 * the ids of its [start] and [end] blocks (null where Mermaid's is undefined), its [label] (empty for
 * none), the arrows at each end, [thick] (`==`) and [dotted] (`.-`), the block arrow [directions] of
 * its end block as Mermaid copies them, its [elementId] and the [range] of the statement.
 */
@MerfolkPreview
public class BlockEdge internal constructor(
    public val id: String,
    public val start: String?,
    public val end: String?,
    public val label: String,
    public val arrowStart: BlockArrow,
    public val arrowEnd: BlockArrow,
    public val thick: Boolean,
    public val dotted: Boolean,
    public val directions: List<String>?,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is BlockEdge && id == other.id && start == other.start && end == other.end && label == other.label &&
            arrowStart == other.arrowStart && arrowEnd == other.arrowEnd && thick == other.thick && dotted == other.dotted &&
            directions == other.directions && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (start?.hashCode() ?: 0)
        result = 31 * result + (end?.hashCode() ?: 0)
        result = 31 * result + label.hashCode()
        result = 31 * result + arrowStart.hashCode()
        result = 31 * result + arrowEnd.hashCode()
        result = 31 * result + thick.hashCode()
        result = 31 * result + dotted.hashCode()
        result = 31 * result + (directions?.hashCode() ?: 0)
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "BlockEdge($id, $start -> $end, \"$label\")"
}

/** A `classDef id styles`: its [styles] and the [textStyles] Mermaid derives from those that name a colour. */
@MerfolkPreview
public class BlockClassDef internal constructor(public val id: String, public val styles: List<String>, public val textStyles: List<String>) {
    override fun equals(other: Any?): Boolean = other is BlockClassDef && id == other.id && styles == other.styles && textStyles == other.textStyles

    override fun hashCode(): Int = 31 * (31 * id.hashCode() + styles.hashCode()) + textStyles.hashCode()

    override fun toString(): String = "BlockClassDef($id, $styles)"
}

/**
 * A block diagram (`block-beta` or `block`). [nodes] holds every block object: the root first, then
 * the database's blocks in its order ([database] lists their indices, the root's 0 first, as
 * getBlocksFlat returns them), then any block the hierarchy holds that the database no longer does (a
 * `class a, b` statement replaces `b` in the database with a new block of its own). Each block's
 * [BlockNode.children] index [nodes]; the root's are the diagram's top row. Also the [edges], the
 * style classes ([classDefs]), the `block.padding` setting ([padding], null for Mermaid's 8), the
 * frontmatter `title` (Mermaid does not draw it) and the source's `themeVariables`.
 */
@MerfolkPreview
public class BlockModel internal constructor(
    public val nodes: List<BlockNode>,
    public val database: List<Int>,
    public val edges: List<BlockEdge>,
    public val classDefs: List<BlockClassDef>,
    public val padding: Double? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = root.children.isEmpty()

    /** The root composite. */
    public val root: BlockNode
        get() = nodes[0]

    /** The index in [nodes] of the block the database holds for [id] (Mermaid's getBlock), or -1. */
    public fun indexOf(id: String?): Int {
        for (i in database) if (nodes[i].id == id) return i
        return -1
    }

    /** The class named [id], or null. */
    public fun classDef(id: String): BlockClassDef? {
        for (c in classDefs) if (c.id == id) return c
        return null
    }

    override fun equals(other: Any?): Boolean =
        other is BlockModel && nodes == other.nodes && database == other.database && edges == other.edges && classDefs == other.classDefs &&
            padding == other.padding && frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = nodes.hashCode()
        result = 31 * result + database.hashCode()
        result = 31 * result + edges.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + (padding?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "BlockModel(${nodes.size} blocks, ${edges.size} edges)"
}
