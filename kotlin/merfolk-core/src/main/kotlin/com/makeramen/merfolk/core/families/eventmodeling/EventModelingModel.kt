package com.makeramen.merfolk.core

// The event modeling diagram model: preview tier. Port changes line by line to EventModelingModel.swift.
//
// The model keeps what Mermaid 12.2.0's Langium tree holds after a parse (packages/parser/src/language/
// eventmodeling/event-modeling.langium, which diagrams/eventmodeling/db.ts keeps whole): the frames, data
// blocks, notes, entities and given-when-then specifications in source order, each reference as written
// (Mermaid never resolves them), each value as its whole token. Where the frames go (swimlanes, boxes,
// relations) is the scene's work (EventModelingLayout.kt), as it is Mermaid's db.getState().

/**
 * One frame: `tf` or `timeframe` (a time frame), `rf` or `resetframe` ([reset]).
 *
 * @property name the frame's name, one to three digits as written (`01` and `1` are two names).
 * @property entityType the model entity type as written: `ui`, `pcr`, `processor`, `rmo`, `readmodel`,
 *   `cmd`, `command`, `evt` or `event`.
 * @property identifier the qualified name, its parts joined with `.` (white space and comments between
 *   them dropped, as Langium joins them).
 * @property sources the frame names after `->>`, as written, in order.
 * @property dataReference the data block named in `[[…]]`, or null.
 * @property dataType the data type in backticks before the inline value (`json`, `jsobj`, …), or null.
 * @property dataInline the inline value's whole token, delimiters and all (`{ a: 1 }`, `"x"`), or null.
 * @property elementId `frame:` and [name].
 */
@MerfolkPreview
public class EventModelingFrame internal constructor(
    public val name: String,
    public val reset: Boolean,
    public val entityType: String,
    public val identifier: String,
    public val sources: List<String>,
    public val dataReference: String?,
    public val dataType: String?,
    public val dataInline: String?,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is EventModelingFrame && name == other.name && reset == other.reset && entityType == other.entityType &&
            identifier == other.identifier && sources == other.sources && dataReference == other.dataReference &&
            dataType == other.dataType && dataInline == other.dataInline && elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + reset.hashCode()
        result = 31 * result + entityType.hashCode()
        result = 31 * result + identifier.hashCode()
        result = 31 * result + sources.hashCode()
        result = 31 * result + (dataReference?.hashCode() ?: 0)
        result = 31 * result + (dataType?.hashCode() ?: 0)
        result = 31 * result + (dataInline?.hashCode() ?: 0)
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "EventModelingFrame(${if (reset) "rf" else "tf"} $name $entityType $identifier)"
}

/**
 * A data block, `data <name> {…}`: [block] is the whole token, from `{` through the line break after
 * the closing `}` (Mermaid's `dataBlockValue`).
 */
@MerfolkPreview
public class EventModelingData internal constructor(
    public val name: String,
    public val dataType: String?,
    public val block: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is EventModelingData && name == other.name && dataType == other.dataType && block == other.block && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + (dataType?.hashCode() ?: 0)
        result = 31 * result + block.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "EventModelingData($name)"
}

/** A note on a frame, `note <frame> {…}`: [frame] as written, [block] as for [EventModelingData]. Mermaid draws none. */
@MerfolkPreview
public class EventModelingNote internal constructor(
    public val frame: String,
    public val dataType: String?,
    public val block: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is EventModelingNote && frame == other.frame && dataType == other.dataType && block == other.block && range == other.range

    override fun hashCode(): Int {
        var result = frame.hashCode()
        result = 31 * result + (dataType?.hashCode() ?: 0)
        result = 31 * result + block.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "EventModelingNote($frame)"
}

/** An entity, `entity <qualified name>`: its [name] as [EventModelingFrame.identifier] joins it. Mermaid draws none. */
@MerfolkPreview
public class EventModelingEntity internal constructor(public val name: String, public val range: SourceRange) {
    override fun equals(other: Any?): Boolean = other is EventModelingEntity && name == other.name && range == other.range

    override fun hashCode(): Int = 31 * name.hashCode() + range.hashCode()

    override fun toString(): String = "EventModelingEntity($name)"
}

/** One entry of a given-when-then list: a model entity type and an entity's name, as written. */
@MerfolkPreview
public class EventModelingGwtEntry internal constructor(public val entityType: String, public val entity: String) {
    override fun equals(other: Any?): Boolean = other is EventModelingGwtEntry && entityType == other.entityType && entity == other.entity

    override fun hashCode(): Int = 31 * entityType.hashCode() + entity.hashCode()

    override fun toString(): String = "$entityType $entity"
}

/**
 * A given-when-then specification on a frame, `gwt <frame> given … [when …] then …`: [frame] as
 * written and its three lists ([whenEntries] empty when there is no `when`). Mermaid draws none.
 */
@MerfolkPreview
public class EventModelingGwt internal constructor(
    public val frame: String,
    public val givenEntries: List<EventModelingGwtEntry>,
    public val whenEntries: List<EventModelingGwtEntry>,
    public val thenEntries: List<EventModelingGwtEntry>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is EventModelingGwt && frame == other.frame && givenEntries == other.givenEntries && whenEntries == other.whenEntries &&
            thenEntries == other.thenEntries && range == other.range

    override fun hashCode(): Int {
        var result = frame.hashCode()
        result = 31 * result + givenEntries.hashCode()
        result = 31 * result + whenEntries.hashCode()
        result = 31 * result + thenEntries.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "EventModelingGwt($frame)"
}

/**
 * An event modeling diagram (`eventmodeling`): its [frames] (each name once: Mermaid rejects a name
 * given twice), [data] blocks, [notes], [entities] and given-when-then specifications ([gwts]) in
 * source order; the last `title`, `accTitle` and `accDescr` (read only after a space or tab on a line,
 * each the whole token as Langium keeps it, keyword and all, through commonDb's setter: [title] as
 * written, [accTitle] without its leading white space, [accDescr] without the white space after each
 * line break; Mermaid draws none of them); the `eventmodeling:` [padding] around the drawing, the
 * frontmatter title and the source's `themeVariables`.
 */
@MerfolkPreview
public class EventModelingModel internal constructor(
    public val frames: List<EventModelingFrame>,
    public val data: List<EventModelingData> = emptyList(),
    public val notes: List<EventModelingNote> = emptyList(),
    public val entities: List<EventModelingEntity> = emptyList(),
    public val gwts: List<EventModelingGwt> = emptyList(),
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val padding: Double = DEFAULT_PADDING,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Event modeling diagrams have no direction statement: the timeline runs left to right. */
    override val direction: FlowDirection? get() = null

    /** True with no frame: notes, entities and specifications are not drawn. */
    override val isEmpty: Boolean get() = frames.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is EventModelingModel && frames == other.frames && data == other.data && notes == other.notes &&
            entities == other.entities && gwts == other.gwts && title == other.title && accTitle == other.accTitle &&
            accDescr == other.accDescr && padding.toRawBits() == other.padding.toRawBits() &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = frames.hashCode()
        result = 31 * result + data.hashCode()
        result = 31 * result + notes.hashCode()
        result = 31 * result + entities.hashCode()
        result = 31 * result + gwts.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + padding.toRawBits().hashCode()
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "EventModelingModel(frames=$frames)"

    internal companion object {
        /** Mermaid's `eventmodeling.padding`. */
        const val DEFAULT_PADDING: Double = 30.0
    }
}
