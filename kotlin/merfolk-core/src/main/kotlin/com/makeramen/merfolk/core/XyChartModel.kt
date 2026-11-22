package com.makeramen.merfolk.core

// The XY chart model: preview tier. Port changes line by line to XyChartModel.swift.
//
// The fields are what Mermaid 12.2.0's XY chart database (diagrams/xychart/xychartDb.ts) holds after
// a parse: the axes as its `xyChartData` has them (a band axis's categories, a linear axis's range,
// each axis's title), the plots in source order with their data as the database turned them into
// `[x, value]` pairs, the orientation the header gave, and the common title and accessibility texts.
// Texts are trimmed and have Mermaid's entity placeholders turned back into the source's `#name;`, as
// the oracle's projection does.

/** Whether the chart's bars stand up from the x-axis at the bottom or run right from it at the left. */
@MerfolkPreview
public enum class XyChartOrientation { VERTICAL, HORIZONTAL }

/** A band (categories) or a linear (a numeric range) axis. */
@MerfolkPreview
public enum class XyChartAxisKind { BAND, LINEAR }

/**
 * An axis: its [title] (empty for none), and for a [XyChartAxisKind.BAND] axis its [categories] in
 * order (a category written twice is one band, as d3's band scale keeps it), for a
 * [XyChartAxisKind.LINEAR] axis its [min] and [max] as written or as the data set them (`Infinity`
 * and `-Infinity` for a y-axis no data has set yet). [min] and [max] are 0 on a band axis.
 */
@MerfolkPreview
public class XyChartAxis internal constructor(
    public val kind: XyChartAxisKind,
    public val title: String,
    public val categories: List<String>,
    public val min: Double,
    public val max: Double,
) {
    override fun equals(other: Any?): Boolean =
        other is XyChartAxis && kind == other.kind && title == other.title && categories == other.categories &&
            min.toBits() == other.min.toBits() && max.toBits() == other.max.toBits()

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + categories.hashCode()
        result = 31 * result + min.toBits().hashCode()
        result = 31 * result + max.toBits().hashCode()
        return result
    }

    override fun toString(): String =
        if (kind == XyChartAxisKind.BAND) "XyChartAxis(band, \"$title\", $categories)" else "XyChartAxis(linear, \"$title\", $min, $max)"
}

/** A bar or a line series. */
@MerfolkPreview
public enum class XyChartPlotKind { BAR, LINE }

/**
 * One data point as Mermaid's database keeps it: [x], the category or the number on a linear x-axis
 * written as JavaScript writes it (`"1"`, `"2.5"`), and [value], null where a band axis has more
 * categories than the series has values.
 */
@MerfolkPreview
public class XyChartDatum internal constructor(public val x: String, public val value: Double?) {
    override fun equals(other: Any?): Boolean =
        other is XyChartDatum && x == other.x && value?.toBits() == other.value?.toBits()

    override fun hashCode(): Int = 31 * x.hashCode() + (value?.toBits()?.hashCode() ?: 0)

    override fun toString(): String = "[$x, $value]"
}

/**
 * A `bar` or `line` statement: its [elementId] (`plot:` and its index), [kind], [title] (empty for
 * none), [data] as the database turned the values into pairs, a line's [pointLabels] (the quoted text
 * after each value, empty for none; null when the series has none, and always null for bars, whose
 * labels Mermaid reads and drops), and the [range] of the statement.
 */
@MerfolkPreview
public class XyChartPlot internal constructor(
    public val elementId: String,
    public val kind: XyChartPlotKind,
    public val title: String,
    public val data: List<XyChartDatum>,
    public val pointLabels: List<String>?,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is XyChartPlot && elementId == other.elementId && kind == other.kind && title == other.title && data == other.data &&
            pointLabels == other.pointLabels && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + data.hashCode()
        result = 31 * result + (pointLabels?.hashCode() ?: 0)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "XyChartPlot($elementId, $kind, \"$title\", $data)"
}

/**
 * The `xyChart:` settings Mermaid's renderer reads (`config.schema.yaml`, XYChartConfig and
 * XYChartAxisConfig), each null where the source does not set it: the chart's [width] and [height],
 * the title's size and padding, whether to show the title, the legend and the bars' values, the
 * legend's size and padding, the orientation, the plot's reserved share, and each axis's settings.
 */
@MerfolkPreview
public class XyChartSettings internal constructor(
    public val width: Double? = null,
    public val height: Double? = null,
    public val titleFontSize: Double? = null,
    public val titlePadding: Double? = null,
    public val showTitle: Boolean? = null,
    public val showLegend: Boolean? = null,
    public val legendFontSize: Double? = null,
    public val legendPadding: Double? = null,
    public val showDataLabel: Boolean? = null,
    public val showDataLabelOutsideBar: Boolean? = null,
    public val chartOrientation: XyChartOrientation? = null,
    public val plotReservedSpacePercent: Double? = null,
    public val xAxis: XyChartAxisSettings = XyChartAxisSettings(),
    public val yAxis: XyChartAxisSettings = XyChartAxisSettings(),
) {
    override fun equals(other: Any?): Boolean =
        other is XyChartSettings && width == other.width && height == other.height && titleFontSize == other.titleFontSize &&
            titlePadding == other.titlePadding && showTitle == other.showTitle && showLegend == other.showLegend &&
            legendFontSize == other.legendFontSize && legendPadding == other.legendPadding && showDataLabel == other.showDataLabel &&
            showDataLabelOutsideBar == other.showDataLabelOutsideBar && chartOrientation == other.chartOrientation &&
            plotReservedSpacePercent == other.plotReservedSpacePercent && xAxis == other.xAxis && yAxis == other.yAxis

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + titleFontSize.hashCode()
        result = 31 * result + titlePadding.hashCode()
        result = 31 * result + showTitle.hashCode()
        result = 31 * result + showLegend.hashCode()
        result = 31 * result + legendFontSize.hashCode()
        result = 31 * result + legendPadding.hashCode()
        result = 31 * result + showDataLabel.hashCode()
        result = 31 * result + showDataLabelOutsideBar.hashCode()
        result = 31 * result + chartOrientation.hashCode()
        result = 31 * result + plotReservedSpacePercent.hashCode()
        result = 31 * result + xAxis.hashCode()
        result = 31 * result + yAxis.hashCode()
        return result
    }

    override fun toString(): String = "XyChartSettings(width=$width, height=$height, xAxis=$xAxis, yAxis=$yAxis)"
}

/** One axis's `xyChart.xAxis` or `xyChart.yAxis` settings, each null where the source does not set it. */
@MerfolkPreview
public class XyChartAxisSettings internal constructor(
    public val showLabel: Boolean? = null,
    public val labelFontSize: Double? = null,
    public val labelPadding: Double? = null,
    public val showTitle: Boolean? = null,
    public val titleFontSize: Double? = null,
    public val titlePadding: Double? = null,
    public val showTick: Boolean? = null,
    public val tickLength: Double? = null,
    public val tickWidth: Double? = null,
    public val showAxisLine: Boolean? = null,
    public val axisLineWidth: Double? = null,
    public val labelRotation: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is XyChartAxisSettings && showLabel == other.showLabel && labelFontSize == other.labelFontSize &&
            labelPadding == other.labelPadding && showTitle == other.showTitle && titleFontSize == other.titleFontSize &&
            titlePadding == other.titlePadding && showTick == other.showTick && tickLength == other.tickLength &&
            tickWidth == other.tickWidth && showAxisLine == other.showAxisLine && axisLineWidth == other.axisLineWidth &&
            labelRotation == other.labelRotation

    override fun hashCode(): Int {
        var result = showLabel.hashCode()
        result = 31 * result + labelFontSize.hashCode()
        result = 31 * result + labelPadding.hashCode()
        result = 31 * result + showTitle.hashCode()
        result = 31 * result + titleFontSize.hashCode()
        result = 31 * result + titlePadding.hashCode()
        result = 31 * result + showTick.hashCode()
        result = 31 * result + tickLength.hashCode()
        result = 31 * result + tickWidth.hashCode()
        result = 31 * result + showAxisLine.hashCode()
        result = 31 * result + axisLineWidth.hashCode()
        result = 31 * result + labelRotation.hashCode()
        return result
    }

    override fun toString(): String = "XyChartAxisSettings(showLabel=$showLabel, labelFontSize=$labelFontSize, labelRotation=$labelRotation)"
}

/**
 * An XY chart (`xychart-beta` or `xychart`): its `title` statement ([title]), the [orientation] the
 * header set (null when it set none: the settings' `chartOrientation`, else vertical), the [xAxis]
 * and [yAxis], the [plots] in source order, `accTitle`, `accDescr`, the frontmatter `title` (drawn
 * when there is no `title` statement), the `xyChart:` [settings] and the source's `themeVariables`.
 */
@MerfolkPreview
public class XyChartModel internal constructor(
    public val title: String?,
    public val orientation: XyChartOrientation?,
    public val xAxis: XyChartAxis,
    public val yAxis: XyChartAxis,
    public val plots: List<XyChartPlot>,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val settings: XyChartSettings = XyChartSettings(),
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    /** Mermaid draws nothing without a plot ("No Plot to render"), so neither does merfolk. */
    override val isEmpty: Boolean
        get() = plots.isEmpty()

    /** The title drawn: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    /** The orientation drawn: the header's, else the settings', else vertical. */
    public val drawnOrientation: XyChartOrientation
        get() = orientation ?: settings.chartOrientation ?: XyChartOrientation.VERTICAL

    override fun equals(other: Any?): Boolean =
        other is XyChartModel && title == other.title && orientation == other.orientation && xAxis == other.xAxis &&
            yAxis == other.yAxis && plots == other.plots && accTitle == other.accTitle && accDescr == other.accDescr &&
            frontmatterTitle == other.frontmatterTitle && settings == other.settings && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + (orientation?.hashCode() ?: 0)
        result = 31 * result + xAxis.hashCode()
        result = 31 * result + yAxis.hashCode()
        result = 31 * result + plots.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + settings.hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "XyChartModel(title=$title, xAxis=$xAxis, yAxis=$yAxis, plots=$plots)"
}
