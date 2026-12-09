package com.makeramen.merfolk.core

// The user journey model: preview tier. Port changes line by line to JourneyModel.swift.
//
// The fields are Mermaid 12.2.0's journey database (diagrams/user-journey/journeyDb.js): the sections
// in order, the tasks in order with the section in force, the score and the people, and the actors
// (getActors: everyone named on a task, once each, sorted). Texts are as written, with Mermaid's
// entity placeholders turned back into the source's `#name;` (as the oracle's projection does).

/**
 * One task, `name: score: people`: its [elementId] (`task:` + its index), [name] as written (Mermaid
 * keeps white space before the colon), the [section] in force (empty before the first `section`),
 * the [score] (JavaScript's `Number()` of what was written: any number, or NaN), the [people] (split
 * at commas and trimmed; empty when there is no second colon, and `T: 5:` names one person with an
 * empty name, as in Mermaid), and the [range] of the statement.
 */
@MerfolkPreview
public class JourneyTask internal constructor(
    public val elementId: String,
    public val name: String,
    public val section: String,
    public val score: Double,
    public val people: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is JourneyTask && elementId == other.elementId && name == other.name && section == other.section &&
            score.toBits() == other.score.toBits() && people == other.people && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + section.hashCode()
        result = 31 * result + score.toBits().hashCode()
        result = 31 * result + people.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "JourneyTask($elementId, \"$name\", section=\"$section\", score=$score, people=$people, $range)"
}

/**
 * The `journey:` settings merfolk draws with, Mermaid 12.2.0's defaults unless the source's
 * configuration sets them: the margins ([diagramMarginX], the gap a section box spans between its
 * tasks and the timeline's run past the last; [diagramMarginY], below the section boxes), the legend's
 * [leftMargin] (grown for a wide name), the width it wraps a name at ([maxLabelWidth]) and its text's
 * indent ([boxTextMargin], twice over), a task box's [width] and [height] and the gap between tasks
 * ([taskMargin]), how task and section names are placed ([textPlacement]: `fo`, wrapped in the box;
 * `tspan`, a line for each `<br>` at [taskFontSize]; `old`, one line) and the title's
 * [titleFontSize] and colour (Mermaid's `titleColor`; none for the text colour).
 */
@MerfolkPreview
public class JourneySettings internal constructor(
    public val diagramMarginX: Double = 50.0,
    public val diagramMarginY: Double = 10.0,
    public val leftMargin: Double = 150.0,
    public val maxLabelWidth: Double = 360.0,
    public val width: Double = 150.0,
    public val height: Double = 50.0,
    public val boxTextMargin: Double = 5.0,
    public val taskMargin: Double = 50.0,
    public val taskFontSize: Double = 14.0,
    public val textPlacement: String = FO,
    public val titleFontSize: Double = 28.0,
    internal val titleColor: Rgba? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is JourneySettings && diagramMarginX == other.diagramMarginX && diagramMarginY == other.diagramMarginY &&
            leftMargin == other.leftMargin && maxLabelWidth == other.maxLabelWidth && width == other.width && height == other.height &&
            boxTextMargin == other.boxTextMargin && taskMargin == other.taskMargin && taskFontSize == other.taskFontSize &&
            textPlacement == other.textPlacement && titleFontSize == other.titleFontSize && titleColor == other.titleColor

    override fun hashCode(): Int {
        var result = diagramMarginX.hashCode()
        result = 31 * result + diagramMarginY.hashCode()
        result = 31 * result + leftMargin.hashCode()
        result = 31 * result + maxLabelWidth.hashCode()
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + boxTextMargin.hashCode()
        result = 31 * result + taskMargin.hashCode()
        result = 31 * result + taskFontSize.hashCode()
        result = 31 * result + textPlacement.hashCode()
        result = 31 * result + titleFontSize.hashCode()
        result = 31 * result + (titleColor?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "JourneySettings(width=$width, height=$height, textPlacement=$textPlacement)"

    internal companion object {
        /** [textPlacement]: Mermaid's default, an HTML label wrapped in the box. */
        const val FO = "fo"

        /** [textPlacement]: a line for each `<br>`, at [taskFontSize], not wrapped. */
        const val TSPAN = "tspan"

        /** [textPlacement]: the name on one line, its baseline 5 below the box's middle. */
        const val OLD = "old"

        val DEFAULT = JourneySettings()
    }
}

/**
 * A user journey (`journey`): its `title` statement ([title]), [sections] and [tasks] as Mermaid's
 * database holds them, `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no
 * `title` statement, as Mermaid's renderer does), the source's `themeVariables` and the `journey:`
 * [settings].
 */
@MerfolkPreview
public class JourneyModel internal constructor(
    public val title: String?,
    public val sections: List<String>,
    public val tasks: List<JourneyTask>,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val settings: JourneySettings = JourneySettings.DEFAULT,
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = tasks.isEmpty() && title == null && frontmatterTitle == null

    /**
     * Everyone named on a task, once each, in UTF-16 order (Mermaid's getActors). Mermaid sorts the
     * names as its database holds them, with entities encoded (`#amp;` is `ﬂ°amp¶ß`), so they sort so.
     */
    public val actors: List<String>
        get() {
            val seen = HashSet<String>() // lookup only, never iterated
            val names = ArrayList<String>()
            val keys = ArrayList<String>()
            for (t in tasks) {
                for (p in t.people) {
                    if (!seen.add(p)) continue
                    names.add(p)
                    keys.add(ClassEntityText(p).text)
                }
            }
            val order = ArrayList<Int>(names.size)
            for (i in names.indices) order.add(i)
            order.sortWith { a, b -> keys[a].compareTo(keys[b]) }
            val out = ArrayList<String>(names.size)
            for (i in order) out.add(names[i])
            return out
        }

    /** The title drawn: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is JourneyModel && title == other.title && sections == other.sections && tasks == other.tasks &&
            accTitle == other.accTitle && accDescr == other.accDescr && frontmatterTitle == other.frontmatterTitle &&
            themeVariables == other.themeVariables && settings == other.settings

    override fun hashCode(): Int {
        var result = (title?.hashCode() ?: 0)
        result = 31 * result + sections.hashCode()
        result = 31 * result + tasks.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + settings.hashCode()
        return result
    }

    override fun toString(): String = "JourneyModel(title=$title, sections=$sections, tasks=$tasks)"
}
