package com.makeramen.merfolk.core

// The packet diagram model: preview tier. Port changes line by line to PacketModel.swift.
//
// The fields are what Mermaid 12.2.0's PacketDB (diagrams/packet/db.ts) holds after its parser's
// populate (diagrams/packet/parser.ts): the fields as written and checked, packed into rows of
// `bitsPerRow` bits (a field across a row's end split into pieces, each piece's `bits` one less than
// its width, as Mermaid counts it), the common title and accessibility texts, and the `packet:`
// settings the renderer reads.

/**
 * One field as written, `start-end: "label"`, `start: "label"` or `+bits: "label"`: its bits [start]
 * to [end] (JavaScript numbers, as Langium's INT converts them; integers unless the source wrote
 * digits past 2^53), its [label] (after Langium's string escapes), [elementId] (`field:` and its
 * index) and the [range] of its statement.
 */
@MerfolkPreview
public class PacketField internal constructor(
    public val start: Double,
    public val end: Double,
    public val label: String,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is PacketField && start.toRawBits() == other.start.toRawBits() && end.toRawBits() == other.end.toRawBits() &&
            label == other.label && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = start.toRawBits().hashCode()
        result = 31 * result + end.toRawBits().hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "PacketField($elementId, ${JsNumber.string(start)}-${JsNumber.string(end)}, \"$label\")"
}

/**
 * One piece of a field in one row, as PacketDB holds it: bits [start] to [end], [bits] (the width, or
 * one less for a piece of a field split across rows, as Mermaid's getNextFittingBlock counts it), the
 * [label], and [field], the index of its field in [PacketModel.fields].
 */
@MerfolkPreview
public class PacketBlock internal constructor(
    public val start: Double,
    public val end: Double,
    public val bits: Double,
    public val label: String,
    public val field: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is PacketBlock && start.toRawBits() == other.start.toRawBits() && end.toRawBits() == other.end.toRawBits() &&
            bits.toRawBits() == other.bits.toRawBits() && label == other.label && field == other.field

    override fun hashCode(): Int {
        var result = start.toRawBits().hashCode()
        result = 31 * result + end.toRawBits().hashCode()
        result = 31 * result + bits.toRawBits().hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + field
        return result
    }

    override fun toString(): String = "PacketBlock(${JsNumber.string(start)}-${JsNumber.string(end)}, \"$label\")"
}

/**
 * A packet diagram (`packet`, `packet-beta`): its [fields] in source order, the [rows] PacketDB packs
 * them into, the [title] of a `title` statement (the last one; null for none or an empty one),
 * `accTitle`, `accDescr`, the frontmatter title ([frontmatterTitle], which Mermaid's render draws when
 * no `title` statement gives one), the `packet:` settings as written ([paddingY] without the 10 that
 * Mermaid's getConfig adds for [showBits]) and the source's `themeVariables`.
 */
@MerfolkPreview
public class PacketModel internal constructor(
    public val fields: List<PacketField>,
    public val rows: List<List<PacketBlock>>,
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val bitsPerRow: Int = DEFAULT_BITS_PER_ROW,
    public val bitWidth: Double = DEFAULT_BIT_WIDTH,
    public val rowHeight: Double = DEFAULT_ROW_HEIGHT,
    public val paddingX: Double = DEFAULT_PADDING,
    public val paddingY: Double = DEFAULT_PADDING,
    public val showBits: Boolean = true,
    public val descending: Boolean = false,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Packet diagrams have no direction. */
    override val direction: FlowDirection? get() = null

    /** True with no field and no title: nothing to draw. */
    override val isEmpty: Boolean
        get() = fields.isEmpty() && title == null && frontmatterTitle == null

    /** The title the diagram draws (below its rows, as Mermaid's renderer puts it): the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is PacketModel && fields == other.fields && rows == other.rows && title == other.title && accTitle == other.accTitle &&
            accDescr == other.accDescr && frontmatterTitle == other.frontmatterTitle && bitsPerRow == other.bitsPerRow &&
            bitWidth.toRawBits() == other.bitWidth.toRawBits() && rowHeight.toRawBits() == other.rowHeight.toRawBits() &&
            paddingX.toRawBits() == other.paddingX.toRawBits() && paddingY.toRawBits() == other.paddingY.toRawBits() &&
            showBits == other.showBits && descending == other.descending && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = fields.hashCode()
        result = 31 * result + rows.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + bitsPerRow
        result = 31 * result + bitWidth.toRawBits().hashCode()
        result = 31 * result + rowHeight.toRawBits().hashCode()
        result = 31 * result + paddingX.toRawBits().hashCode()
        result = 31 * result + paddingY.toRawBits().hashCode()
        result = 31 * result + showBits.hashCode()
        result = 31 * result + descending.hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "PacketModel(fields=$fields" + (if (title == null) "" else ", title=$title") + ")"

    internal companion object {
        const val DEFAULT_BITS_PER_ROW: Int = 32
        const val DEFAULT_BIT_WIDTH: Double = 32.0
        const val DEFAULT_ROW_HEIGHT: Double = 32.0
        const val DEFAULT_PADDING: Double = 5.0
    }
}
