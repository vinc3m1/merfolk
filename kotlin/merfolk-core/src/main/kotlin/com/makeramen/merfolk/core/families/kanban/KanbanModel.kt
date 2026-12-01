package com.makeramen.merfolk.core

// The kanban board model: preview tier. Port changes line by line to KanbanModel.swift.
//
// The model keeps what Mermaid 12.2.0's kanban database holds after a parse (diagrams/kanban/kanbanDb.ts):
// the columns (its sections: the nodes as indented as the first one) in source order, each with the
// cards (every other node) added after it, and each node's metadata from its shape data
// (`@{ ticket: …, assigned: …, priority: … }`) and decorations. Element ids come from the source
// (node ids), which a line appended later never changes.

/**
 * One column or card of a kanban board.
 *
 * @property id the id as written (`id1` in `id1[Todo]`; the text itself for `[Todo]` or a bare id,
 *   white space after it included, as Mermaid keeps it).
 * @property elementId the scene element's id: `column:` or `card:` + [id], with `#2`, `#3`, … for a
 *   later node of the same id.
 * @property label the text as written (Mermaid's `descr`, or the shape data's `label`), which Mermaid
 *   reads as Markdown.
 * @property text what is drawn: [label] read as Markdown, with [spans] for its bold and italic runs.
 * @property level the node's indentation, in UTF-16 units (a tab counts one), as Mermaid keeps it.
 * @property ticket the shape data's `ticket`, as JavaScript's `String()` writes it, or null.
 * @property priority the shape data's `priority`, as written (`Very High`, `High`, `Low`, `Very Low`
 *   mark a card; others, `Medium` among them, do not), or null.
 * @property assigned the shape data's `assigned`, or null.
 * @property icon the `::icon(…)` decoration or the shape data's `icon`, as written (merfolk draws no icon fonts).
 * @property cssClass the `:::` decoration, as written (CSS classes; merfolk keeps them as data).
 */
@MerfolkPreview
public class KanbanItem internal constructor(
    public val id: String,
    public val elementId: String,
    public val label: String,
    public val text: String,
    public val spans: List<TextSpan>,
    public val level: Int,
    public val ticket: String?,
    public val priority: String?,
    public val assigned: String?,
    public val icon: String?,
    public val cssClass: String?,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is KanbanItem && id == other.id && elementId == other.elementId && label == other.label &&
            text == other.text && spans == other.spans && level == other.level && ticket == other.ticket &&
            priority == other.priority && assigned == other.assigned && icon == other.icon && cssClass == other.cssClass &&
            range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + spans.hashCode()
        result = 31 * result + level
        result = 31 * result + (ticket?.hashCode() ?: 0)
        result = 31 * result + (priority?.hashCode() ?: 0)
        result = 31 * result + (assigned?.hashCode() ?: 0)
        result = 31 * result + (icon?.hashCode() ?: 0)
        result = 31 * result + (cssClass?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "KanbanItem($elementId, \"$label\")"

    /** This node with its decorations set. */
    internal fun decorated(icon: String?, cssClass: String?): KanbanItem =
        KanbanItem(id, elementId, label, text, spans, level, ticket, priority, assigned, icon, cssClass, range)
}

/** A column: its own [item] (its title and metadata) and its [cards], in source order. */
@MerfolkPreview
public class KanbanColumn internal constructor(public val item: KanbanItem, public val cards: List<KanbanItem>) {
    override fun equals(other: Any?): Boolean = other is KanbanColumn && item == other.item && cards == other.cards

    override fun hashCode(): Int = 31 * item.hashCode() + cards.hashCode()

    override fun toString(): String = "KanbanColumn(${item.elementId}, cards=$cards)"
}

/**
 * A kanban board (`kanban`): [columns] in source order, the frontmatter `title` (Mermaid draws none),
 * the source's `themeVariables`, and the `kanban:` settings merfolk draws with: [sectionWidth] (a
 * column's width, Mermaid's `kanban.sectionWidth`, 200 by default) and [ticketBaseUrl] (a card's
 * ticket link, `#TICKET#` replaced by the ticket). Mermaid's kanban grammar has no `accTitle`,
 * `accDescr` or `title` statement; a board has no direction.
 */
@MerfolkPreview
public class KanbanModel internal constructor(
    public val columns: List<KanbanColumn>,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val sectionWidth: Double = DEFAULT_SECTION_WIDTH,
    public val ticketBaseUrl: String = "",
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = columns.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is KanbanModel && columns == other.columns && title == other.title && themeVariables == other.themeVariables &&
            sectionWidth == other.sectionWidth && ticketBaseUrl == other.ticketBaseUrl

    override fun hashCode(): Int {
        var result = columns.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + sectionWidth.hashCode()
        result = 31 * result + ticketBaseUrl.hashCode()
        return result
    }

    override fun toString(): String = "KanbanModel(columns=$columns)"

    /**
     * The link of [card]'s ticket: [ticketBaseUrl] with its first `#TICKET#` replaced by the ticket as
     * JavaScript's `String.replace` does it (`$&`, `$$`, `` $` `` and `$'` in the ticket are patterns),
     * or null when there is no ticket or no base URL. This is the raw link Mermaid writes as the anchor's
     * href, not sanitised: the card's tap ([SceneElement.click]) carries it after Mermaid's URL sanitising,
     * so a `javascript:` base URL reaches the host as `about:blank`.
     *
     * Each `` $` `` and `$'` repeats part of the base URL, so a ticket of them can make a link as long as
     * the square of the source: Mermaid writes all of it; merfolk keeps its first 50,000 UTF-16 units (the
     * default source length limit, [Limits.maxSourceLength]), never ending inside a surrogate pair, and
     * builds no more than that.
     */
    public fun ticketLink(card: KanbanItem): String? {
        val ticket = card.ticket ?: return null
        if (ticket.isEmpty() || ticketBaseUrl.isEmpty()) return null
        val at = ticketBaseUrl.indexOf(MARK)
        if (at < 0) return ticketBaseUrl
        val after = at + MARK.length
        // The whole link's length, then as much of it as is kept.
        var length = at.toLong() + (ticketBaseUrl.length - after)
        var i = 0
        while (i < ticket.length) {
            if (ticket[i] == '$' && i + 1 < ticket.length) {
                val expanded = when (ticket[i + 1]) {
                    '$' -> 1
                    '&' -> MARK.length
                    '`' -> at
                    '\'' -> ticketBaseUrl.length - after
                    else -> -1
                }
                if (expanded >= 0) {
                    length += expanded
                    i += 2
                    continue
                }
            }
            length++
            i++
        }
        val b = StringBuilder(if (length < MAX_LINK_LENGTH) length.toInt() else MAX_LINK_LENGTH)
        fun put(s: String, from: Int, to: Int) {
            val room = MAX_LINK_LENGTH - b.length
            if (room > 0) b.append(s, from, if (to - from < room) to else from + room)
        }
        put(ticketBaseUrl, 0, at)
        i = 0
        while (i < ticket.length && b.length < MAX_LINK_LENGTH) {
            val c = ticket[i]
            if (c == '$' && i + 1 < ticket.length) {
                when (ticket[i + 1]) {
                    '$' -> {
                        b.append('$')
                        i += 2
                        continue
                    }
                    '&' -> {
                        put(MARK, 0, MARK.length)
                        i += 2
                        continue
                    }
                    '`' -> {
                        put(ticketBaseUrl, 0, at)
                        i += 2
                        continue
                    }
                    '\'' -> {
                        put(ticketBaseUrl, after, ticketBaseUrl.length)
                        i += 2
                        continue
                    }
                }
            }
            b.append(c)
            i++
        }
        put(ticketBaseUrl, after, ticketBaseUrl.length)
        if (length > MAX_LINK_LENGTH && Character.isHighSurrogate(b[b.length - 1])) b.setLength(b.length - 1)
        return b.toString()
    }

    internal companion object {
        const val DEFAULT_SECTION_WIDTH: Double = 200.0
        const val MARK: String = "#TICKET#"

        /** The most of a ticket link kept: the default source length limit. */
        const val MAX_LINK_LENGTH: Int = 50_000
    }
}
