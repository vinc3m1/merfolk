package com.makeramen.merfolk.core

// The timeline model: preview tier. Port changes line by line to TimelineModel.swift.
//
// The model keeps what Mermaid 12.2.0's timeline DB holds after a parse (diagrams/timeline/timelineDb.js):
// the sections in order, the time periods (Mermaid's tasks) with the section each was declared in and
// its events, the direction from the header, the `title` and the accessibility fields. Element ids
// come from each item's place in the source, which a line appended later never changes.

/**
 * A `section` line.
 *
 * @property name the name as written (Mermaid's `section` text after `section `, its trailing white space kept).
 * @property elementId the scene element's id: `section:` + its index in [TimelineModel.sections].
 */
@MerfolkPreview
public class TimelineSection internal constructor(
    public val name: String,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is TimelineSection && name == other.name && elementId == other.elementId && range == other.range

    override fun hashCode(): Int = 31 * (31 * name.hashCode() + elementId.hashCode()) + range.hashCode()

    override fun toString(): String = "TimelineSection($elementId, \"$name\")"
}

/**
 * One event of a time period (`: text`).
 *
 * @property text the text as written after `: ` (Mermaid keeps the white space before a following `:`).
 * @property elementId `event:` + the period's index, `.`, and the event's index in its period.
 */
@MerfolkPreview
public class TimelineEvent internal constructor(
    public val text: String,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is TimelineEvent && text == other.text && elementId == other.elementId && range == other.range

    override fun hashCode(): Int = 31 * (31 * text.hashCode() + elementId.hashCode()) + range.hashCode()

    override fun toString(): String = "TimelineEvent($elementId, \"$text\")"
}

/**
 * A time period (Mermaid's task): a line of text before its events.
 *
 * @property text the text as written, white space before a `:` kept (`2002 ` in `2002 : LinkedIn`).
 * @property elementId `period:` + its index in [TimelineModel.periods].
 * @property section the index in [TimelineModel.sections] of the section it was declared in, or null
 *   before the first `section`.
 * @property sectionName Mermaid's `section` for it: that section's name, or `""` before the first.
 */
@MerfolkPreview
public class TimelinePeriod internal constructor(
    public val text: String,
    public val elementId: String,
    public val section: Int?,
    public val sectionName: String,
    public val events: List<TimelineEvent>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is TimelinePeriod && text == other.text && elementId == other.elementId && section == other.section &&
            sectionName == other.sectionName && events == other.events && range == other.range

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + (section ?: -1)
        result = 31 * result + sectionName.hashCode()
        result = 31 * result + events.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "TimelinePeriod($elementId, \"$text\", events=$events)"

    /** This period with [event] added. */
    internal fun withEvent(event: TimelineEvent): TimelinePeriod =
        TimelinePeriod(text, elementId, section, sectionName, events + event, range)
}

/**
 * A timeline (`timeline`): [sections] and [periods] in source order, the [direction] (`LR`, or `TB`
 * for `timeline TD`, which Mermaid draws running down), the `title` statement, `accTitle`,
 * `accDescr`, the frontmatter title ([frontmatterTitle], which Mermaid does not draw), the source's
 * `themeVariables`, and `timeline.disableMulticolor` (without sections, every period in one colour).
 */
@MerfolkPreview
public class TimelineModel internal constructor(
    override val direction: FlowDirection,
    public val sections: List<TimelineSection>,
    public val periods: List<TimelinePeriod>,
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val disableMulticolor: Boolean = false,
) : DiagramModel {
    override val isEmpty: Boolean
        get() = periods.isEmpty() && sections.isEmpty() && title == null

    override fun equals(other: Any?): Boolean =
        other is TimelineModel && direction == other.direction && sections == other.sections && periods == other.periods &&
            title == other.title && accTitle == other.accTitle && accDescr == other.accDescr &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables &&
            disableMulticolor == other.disableMulticolor

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + sections.hashCode()
        result = 31 * result + periods.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + disableMulticolor.hashCode()
        return result
    }

    override fun toString(): String = "TimelineModel($direction, sections=$sections, periods=$periods)"
}
