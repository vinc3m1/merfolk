package com.makeramen.merfolk.core

// The radar chart model: preview tier. Port changes line by line to RadarModel.swift.
//
// The fields are what Mermaid 12.2.0's radar database (diagrams/radar/db.ts) holds after a parse: the
// axes and curves in source order (a curve written with axis names has its entries in the axes'
// order), the options as setOptions resolves them, and the common title and accessibility texts.
// Texts have Mermaid's entity placeholders turned back into the source's `#name;`, as the oracle's
// projection does.

/** A radar chart's rings: circles, or polygons through the axes. */
@MerfolkPreview
public enum class RadarGraticule { CIRCLE, POLYGON }

/** An `axis` entry: its [elementId] (`axis:` and its index), [name], [label] (the name when none is written) and statement [range]. */
@MerfolkPreview
public class RadarAxis internal constructor(
    public val elementId: String,
    public val name: String,
    public val label: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is RadarAxis && elementId == other.elementId && name == other.name && label == other.label && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "RadarAxis($elementId, $name, \"$label\")"
}

/**
 * A `curve` entry: its [elementId] (`curve:` and its index), [name], [label] (the name when none is
 * written), [entries] (in the axes' order when written with axis names) and statement [range].
 */
@MerfolkPreview
public class RadarCurve internal constructor(
    public val elementId: String,
    public val name: String,
    public val label: String,
    public val entries: List<Double>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is RadarCurve && elementId == other.elementId && name == other.name && label == other.label &&
            entries.map { it.toBits() } == other.entries.map { it.toBits() } && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + label.hashCode()
        for (e in entries) result = 31 * result + e.toBits().hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "RadarCurve($elementId, $name, \"$label\", $entries)"
}

/**
 * The `radar:` settings Mermaid's renderer reads (`config.schema.yaml`, RadarDiagramConfig), each null
 * where the source does not set it: the chart's [width] and [height], its four margins, how far the
 * axes ([axisScaleFactor]) and their labels ([axisLabelFactor]) reach as a share of the radius, and the
 * round curves' [curveTension].
 */
@MerfolkPreview
public class RadarSettings internal constructor(
    public val width: Double? = null,
    public val height: Double? = null,
    public val marginTop: Double? = null,
    public val marginRight: Double? = null,
    public val marginBottom: Double? = null,
    public val marginLeft: Double? = null,
    public val axisScaleFactor: Double? = null,
    public val axisLabelFactor: Double? = null,
    public val curveTension: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is RadarSettings && width == other.width && height == other.height && marginTop == other.marginTop &&
            marginRight == other.marginRight && marginBottom == other.marginBottom && marginLeft == other.marginLeft &&
            axisScaleFactor == other.axisScaleFactor && axisLabelFactor == other.axisLabelFactor && curveTension == other.curveTension

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + marginTop.hashCode()
        result = 31 * result + marginRight.hashCode()
        result = 31 * result + marginBottom.hashCode()
        result = 31 * result + marginLeft.hashCode()
        result = 31 * result + axisScaleFactor.hashCode()
        result = 31 * result + axisLabelFactor.hashCode()
        result = 31 * result + curveTension.hashCode()
        return result
    }

    override fun toString(): String = "RadarSettings(width=$width, height=$height, curveTension=$curveTension)"
}

/**
 * A radar chart (`radar-beta`): its `title` statement ([title]), [axes], [curves], the options
 * ([showLegend], [ticks] (at most 32), [max] (null: the largest entry), [min], [graticule]),
 * `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no `title` statement), the
 * `radar:` [settings] and the source's `themeVariables`.
 */
@MerfolkPreview
public class RadarModel internal constructor(
    public val title: String?,
    public val axes: List<RadarAxis>,
    public val curves: List<RadarCurve>,
    public val showLegend: Boolean = true,
    public val ticks: Double = 5.0,
    public val max: Double? = null,
    public val min: Double = 0.0,
    public val graticule: RadarGraticule = RadarGraticule.CIRCLE,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val settings: RadarSettings = RadarSettings(),
    public val themeVariables: List<ThemeVariable> = emptyList(),
    /** Whether the source has an option statement (`showLegend`, `ticks`, `max`, `min`, `graticule`). */
    internal val hasOptions: Boolean = false,
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    /**
     * True when there is nothing to draw yet: no axes, no curves, no title and no options. Mermaid draws
     * the rings and the title of a chart with a title or an option and nothing else, and so does merfolk.
     */
    override val isEmpty: Boolean
        get() = axes.isEmpty() && curves.isEmpty() && title == null && frontmatterTitle == null && !hasOptions

    /** The title drawn: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is RadarModel && title == other.title && axes == other.axes && curves == other.curves && showLegend == other.showLegend &&
            ticks.toBits() == other.ticks.toBits() && max?.toBits() == other.max?.toBits() && min.toBits() == other.min.toBits() &&
            graticule == other.graticule && accTitle == other.accTitle && accDescr == other.accDescr &&
            frontmatterTitle == other.frontmatterTitle && settings == other.settings && themeVariables == other.themeVariables &&
            hasOptions == other.hasOptions

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + axes.hashCode()
        result = 31 * result + curves.hashCode()
        result = 31 * result + showLegend.hashCode()
        result = 31 * result + ticks.toBits().hashCode()
        result = 31 * result + (max?.toBits()?.hashCode() ?: 0)
        result = 31 * result + min.toBits().hashCode()
        result = 31 * result + graticule.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + settings.hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "RadarModel(title=$title, axes=$axes, curves=$curves)"
}
