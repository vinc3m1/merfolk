package com.makeramen.merfolk.core

// The architecture diagram model: preview tier. Port changes line by line to ArchitectureModel.swift.
//
// The fields are what Mermaid 12.2.0's ArchitectureDB (diagrams/architecture/architectureDb.ts) holds
// after its parser's populateDb: the groups in order, the services then the junctions (populateDb
// adds every service before any junction), the edges and the `align` hints, each checked as the
// database checks them; the common title and accessibility texts; and the `architecture:` settings
// the renderer reads. Icons are names only: merfolk never fetches an icon pack.

/** A side of a service, junction or group an edge leaves or enters by: `L`, `R`, `T`, `B`. */
@MerfolkPreview
public enum class ArchitectureSide {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
    ;

    /** The letter Mermaid writes: `L`, `R`, `T`, `B`. */
    public val letter: String get() = name.substring(0, 1)
}

/** What a node of an architecture diagram is: a `service` or a `junction`. */
@MerfolkPreview
public enum class ArchitectureNodeKind { SERVICE, JUNCTION }

/**
 * A `group id(icon)[title] in parent`: its [id], [icon] (the name in parentheses, such as `cloud` or
 * `logos:aws`; null for none), [title] (null for none), [parent] (the group it is in, or null),
 * [elementId] (`cluster:` and its id) and the [range] of its statement.
 */
@MerfolkPreview
public class ArchitectureGroup internal constructor(
    public val id: String,
    public val icon: String?,
    public val title: String?,
    public val parent: String?,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ArchitectureGroup && id == other.id && icon == other.icon && title == other.title && parent == other.parent &&
            elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (icon?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ArchitectureGroup($id" + (if (parent == null) "" else " in $parent") + ")"
}

/**
 * A `service id(icon)[title] in parent`, `service id "text"[title]` or `junction id in parent`: its
 * [id], [kind], [icon] (a name, null for none), [iconText] (a service's text in place of an icon,
 * after Langium's string escapes; null for none), [title], [parent] (its group, or null),
 * [elementId] (`node:` and its id) and the [range] of its statement.
 */
@MerfolkPreview
public class ArchitectureNode internal constructor(
    public val id: String,
    public val kind: ArchitectureNodeKind,
    public val icon: String?,
    public val iconText: String?,
    public val title: String?,
    public val parent: String?,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ArchitectureNode && id == other.id && kind == other.kind && icon == other.icon && iconText == other.iconText &&
            title == other.title && parent == other.parent && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + (icon?.hashCode() ?: 0)
        result = 31 * result + (iconText?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ArchitectureNode($kind $id" + (if (parent == null) "" else " in $parent") + ")"
}

/**
 * An edge, `lhs{group}:R <-[title]-> L:rhs{group}`: each end's id, the side it is joined at, whether
 * an arrow points into it ([lhsInto], [rhsInto]) and whether the edge runs to the border of the end's
 * group instead (`{group}`: [lhsGroup], [rhsGroup]); its [title] (null for none), [elementId]
 * (`edge:lhs-rhs`, and `#` with a count for a repeat) and the [range] of its statement.
 */
@MerfolkPreview
public class ArchitectureEdge internal constructor(
    public val lhsId: String,
    public val lhsSide: ArchitectureSide,
    public val lhsInto: Boolean,
    public val lhsGroup: Boolean,
    public val rhsId: String,
    public val rhsSide: ArchitectureSide,
    public val rhsInto: Boolean,
    public val rhsGroup: Boolean,
    public val title: String?,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ArchitectureEdge && lhsId == other.lhsId && lhsSide == other.lhsSide && lhsInto == other.lhsInto &&
            lhsGroup == other.lhsGroup && rhsId == other.rhsId && rhsSide == other.rhsSide && rhsInto == other.rhsInto &&
            rhsGroup == other.rhsGroup && title == other.title && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = lhsId.hashCode()
        result = 31 * result + lhsSide.hashCode()
        result = 31 * result + lhsInto.hashCode()
        result = 31 * result + lhsGroup.hashCode()
        result = 31 * result + rhsId.hashCode()
        result = 31 * result + rhsSide.hashCode()
        result = 31 * result + rhsInto.hashCode()
        result = 31 * result + rhsGroup.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ArchitectureEdge($lhsId:${lhsSide.letter} -- ${rhsSide.letter}:$rhsId)"
}

/** An `align row a b c` or `align column a b` hint: [row] (else a column), its [members] in order, and its [range]. */
@MerfolkPreview
public class ArchitectureAlignment internal constructor(
    public val row: Boolean,
    public val members: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ArchitectureAlignment && row == other.row && members == other.members && range == other.range

    override fun hashCode(): Int {
        var result = row.hashCode()
        result = 31 * result + members.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ArchitectureAlignment(" + (if (row) "row" else "column") + " $members)"
}

/**
 * An architecture diagram (`architecture-beta`): its [groups], [nodes] (the services, then the
 * junctions, as Mermaid's database holds them), [edges] and [alignments]; the [title] of a `title`
 * statement (Mermaid's renderer does not draw it), `accTitle`, `accDescr`, the frontmatter title, the
 * `architecture:` settings ([iconSize], [padding], [fontSize], as written) and the source's
 * `themeVariables`.
 */
@MerfolkPreview
public class ArchitectureModel internal constructor(
    public val groups: List<ArchitectureGroup>,
    public val nodes: List<ArchitectureNode>,
    public val edges: List<ArchitectureEdge>,
    public val alignments: List<ArchitectureAlignment> = emptyList(),
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val iconSize: Double = DEFAULT_ICON_SIZE,
    public val padding: Double = DEFAULT_PADDING,
    public val fontSize: Double = DEFAULT_FONT_SIZE,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Architecture diagrams have no direction: each edge says which sides it joins. */
    override val direction: FlowDirection? get() = null

    /** True with no group and no node: nothing to draw. */
    override val isEmpty: Boolean
        get() = groups.isEmpty() && nodes.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is ArchitectureModel && groups == other.groups && nodes == other.nodes && edges == other.edges &&
            alignments == other.alignments && title == other.title && accTitle == other.accTitle && accDescr == other.accDescr &&
            frontmatterTitle == other.frontmatterTitle && iconSize.toRawBits() == other.iconSize.toRawBits() &&
            padding.toRawBits() == other.padding.toRawBits() && fontSize.toRawBits() == other.fontSize.toRawBits() &&
            themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = groups.hashCode()
        result = 31 * result + nodes.hashCode()
        result = 31 * result + edges.hashCode()
        result = 31 * result + alignments.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + iconSize.toRawBits().hashCode()
        result = 31 * result + padding.toRawBits().hashCode()
        result = 31 * result + fontSize.toRawBits().hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "ArchitectureModel(groups=$groups, nodes=$nodes, edges=$edges)"

    internal companion object {
        const val DEFAULT_ICON_SIZE: Double = 80.0
        const val DEFAULT_PADDING: Double = 40.0
        const val DEFAULT_FONT_SIZE: Double = 16.0
    }
}
