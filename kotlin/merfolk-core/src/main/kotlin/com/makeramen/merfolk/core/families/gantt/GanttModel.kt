package com.makeramen.merfolk.core

// The Gantt chart model: preview tier. Port changes line by line to GanttModel.swift.
//
// The fields are Mermaid 12.2.0's ganttDb (diagrams/gantt/ganttDb.js) after parsing, before
// `getTasks()` schedules anything: each task's tags and its start and end as written. Dates are
// worked out later, for a clock the host gives ([GanttSchedule]), because Mermaid reads the clock
// for tasks that refer to unknown ids, for date fields a format leaves out, and for its today line.

/**
 * A task's `click`: the link (after Mermaid's URL sanitising, as for flowcharts) and the callback.
 * merfolk never opens the link or calls the callback; views hand them to the host with the tap.
 *
 * @property link the `href` after sanitising, or null.
 * @property callback the callback's name (`call name(…)`), or null.
 * @property callbackArgs the callback's arguments as Mermaid passes them (split at commas outside
 *   double quotes, trimmed, outer quotes removed); the task id when there are none.
 */
@MerfolkPreview
public class GanttClick internal constructor(
    public val link: String?,
    public val callback: String?,
    public val callbackArgs: List<String>,
) {
    override fun equals(other: Any?): Boolean =
        other is GanttClick && link == other.link && callback == other.callback && callbackArgs == other.callbackArgs

    override fun hashCode(): Int {
        var result = link?.hashCode() ?: 0
        result = 31 * result + (callback?.hashCode() ?: 0)
        result = 31 * result + callbackArgs.hashCode()
        return result
    }

    override fun toString(): String = "GanttClick(link=$link, callback=$callback$callbackArgs)"
}

/**
 * One task line, `label :tags, id, start, end`, as Mermaid's `addTask` keeps it.
 *
 * @property id the id: the first of three fields as written (trimmed), `task1`, `task2`, … for a
 *   task with one or two fields (Mermaid's counter), or null for a task with more than three fields
 *   (Mermaid keeps no id for it, and cannot schedule it).
 * @property elementId `task:` + id (`#2`, `#3`, … after it for a repeated id; `task:@` + the task's
 *   index for one with no id): unique, and stable as the source grows.
 * @property label the text before the `:` as written, trailing spaces included (Mermaid's `task`).
 * @property section the section it is in (`section` as written, after its first white space; empty before any).
 * @property order its row (Mermaid's `order`): 0, 1, 2, … in source order, -1 for a `vert` marker.
 * @property start the start as written (trimmed): a date, `after id …`, or null for a task with one
 *   field, which starts where the task before it ends.
 * @property end the end as written (trimmed): a date, a duration such as `3d`, or `until id …`.
 * @property classes Mermaid's classes for it: `clickable` once per `click` that names it.
 * @property click its `click` link and callback, or null.
 */
@MerfolkPreview
public class GanttTask internal constructor(
    public val id: String?,
    public val elementId: String,
    public val label: String,
    public val section: String,
    public val active: Boolean,
    public val done: Boolean,
    public val crit: Boolean,
    public val milestone: Boolean,
    public val vert: Boolean,
    public val order: Int,
    public val start: String?,
    public val end: String?,
    public val classes: List<String>,
    public val click: GanttClick?,
    public val range: SourceRange,
    /** The id of the task before it (Mermaid's `prevTaskId`), as Mermaid looks it up: `undefined` for none. */
    internal val previousKey: String,
    /** Mermaid's `raw.data`: the fields after the tags, trimmed; more than three leave the task unscheduled. */
    internal val fieldCount: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is GanttTask && id == other.id && elementId == other.elementId && label == other.label &&
            section == other.section && active == other.active && done == other.done && crit == other.crit &&
            milestone == other.milestone && vert == other.vert && order == other.order && start == other.start &&
            end == other.end && classes == other.classes && click == other.click && range == other.range &&
            previousKey == other.previousKey && fieldCount == other.fieldCount

    override fun hashCode(): Int {
        var result = id?.hashCode() ?: 0
        result = 31 * result + elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + section.hashCode()
        result = 31 * result + order
        result = 31 * result + (start?.hashCode() ?: 0)
        result = 31 * result + (end?.hashCode() ?: 0)
        result = 31 * result + classes.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "GanttTask($elementId, \"$label\", start=$start, end=$end)"
}

/** The `gantt:` settings the layout uses, Mermaid 12.2.0's defaults (`config.schema.yaml`, GanttDiagramConfig) unless the source sets them. */
internal class GanttSettings(
    val barHeight: Double? = null,
    val barGap: Double? = null,
    val topPadding: Double? = null,
    val rightPadding: Double? = null,
    val leftPadding: Double? = null,
    val gridLineStartPadding: Double? = null,
    val fontSize: Double? = null,
    val sectionFontSize: Double? = null,
    val numberSectionStyles: Double? = null,
    val axisFormat: String? = null,
    val tickInterval: String? = null,
    val topAxis: Boolean = false,
    val displayMode: String = "",
    val useWidth: Double? = null,
    val titleTopMargin: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is GanttSettings && barHeight == other.barHeight && barGap == other.barGap && topPadding == other.topPadding &&
            rightPadding == other.rightPadding && leftPadding == other.leftPadding &&
            gridLineStartPadding == other.gridLineStartPadding && fontSize == other.fontSize &&
            sectionFontSize == other.sectionFontSize && numberSectionStyles == other.numberSectionStyles &&
            axisFormat == other.axisFormat && tickInterval == other.tickInterval && topAxis == other.topAxis &&
            displayMode == other.displayMode && useWidth == other.useWidth && titleTopMargin == other.titleTopMargin

    override fun hashCode(): Int = changed().hashCode()

    /** The values set, for `model.json`, as (name, value) pairs in a fixed order. */
    fun changed(): List<Pair<String, Any>> {
        val out = ArrayList<Pair<String, Any>>()
        barHeight?.let { out.add("barHeight" to it) }
        barGap?.let { out.add("barGap" to it) }
        topPadding?.let { out.add("topPadding" to it) }
        rightPadding?.let { out.add("rightPadding" to it) }
        leftPadding?.let { out.add("leftPadding" to it) }
        gridLineStartPadding?.let { out.add("gridLineStartPadding" to it) }
        fontSize?.let { out.add("fontSize" to it) }
        sectionFontSize?.let { out.add("sectionFontSize" to it) }
        numberSectionStyles?.let { out.add("numberSectionStyles" to it) }
        axisFormat?.let { out.add("axisFormat" to it) }
        tickInterval?.let { out.add("tickInterval" to it) }
        if (topAxis) out.add("topAxis" to true)
        if (displayMode.isNotEmpty()) out.add("displayMode" to displayMode)
        useWidth?.let { out.add("useWidth" to it) }
        titleTopMargin?.let { out.add("titleTopMargin" to it) }
        return out
    }

    companion object {
        val DEFAULT = GanttSettings()
    }
}

/**
 * A Gantt chart (`gantt`): its settings, sections and [tasks] as Mermaid 12.2.0's ganttDb holds them
 * after parsing, the diagram `title`, `accTitle`, `accDescr`, the frontmatter `title`, and the
 * source's `themeVariables`. Strings are as written: [dateFormat] keeps the white space after
 * `dateFormat ` (Mermaid trims it where it reads it), [includes] and [excludes] are lower case and
 * split at white space and commas, without repeats.
 *
 * @property weekday the day `tickInterval 1week` ticks start on (`weekday monday`, …; `sunday` by default).
 * @property weekend the first day of the weekend `excludes weekends` drops (`friday` or `saturday`).
 * @property sections every `section`, in order, repeats included.
 * @property links each task id a `click … href` named, with the link, in Mermaid's order.
 */
@MerfolkPreview
public class GanttModel internal constructor(
    public val dateFormat: String,
    public val axisFormat: String,
    public val tickInterval: String?,
    public val todayMarker: String,
    public val includes: List<String>,
    public val excludes: List<String>,
    public val inclusiveEndDates: Boolean,
    public val weekday: String,
    public val weekend: String,
    public val sections: List<String>,
    public val tasks: List<GanttTask>,
    internal val links: List<Pair<String, String>>,
    public val diagramTitle: String?,
    public val accTitle: String?,
    public val accDescr: String?,
    public val title: String?,
    public val themeVariables: List<ThemeVariable>,
    internal val settings: GanttSettings,
    /** `topAxis` written as a statement (lenient mode only: Mermaid's parser fails on it). */
    internal val topAxisStatement: Boolean,
    /** Where each of [sections] is written, in the same order. */
    internal val sectionRanges: List<SourceRange>,
) : DiagramModel {
    /** Gantt charts have no direction. */
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = tasks.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is GanttModel && dateFormat == other.dateFormat && axisFormat == other.axisFormat &&
            tickInterval == other.tickInterval && todayMarker == other.todayMarker && includes == other.includes &&
            excludes == other.excludes && inclusiveEndDates == other.inclusiveEndDates && weekday == other.weekday &&
            weekend == other.weekend && sections == other.sections && tasks == other.tasks && links == other.links &&
            diagramTitle == other.diagramTitle && accTitle == other.accTitle && accDescr == other.accDescr &&
            title == other.title && themeVariables == other.themeVariables && settings == other.settings &&
            topAxisStatement == other.topAxisStatement

    override fun hashCode(): Int {
        var result = dateFormat.hashCode()
        result = 31 * result + tasks.hashCode()
        result = 31 * result + sections.hashCode()
        result = 31 * result + excludes.hashCode()
        result = 31 * result + (diagramTitle?.hashCode() ?: 0)
        result = 31 * result + settings.hashCode()
        return result
    }

    override fun toString(): String = "GanttModel(dateFormat=\"$dateFormat\", tasks=$tasks)"
}
