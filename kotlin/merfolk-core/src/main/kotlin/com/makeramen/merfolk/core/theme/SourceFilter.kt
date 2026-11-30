package com.makeramen.merfolk.core

// What a scene takes from the source's own styling (docs/design/2026-11-30-host-styling.md, sections
// 1 and 2): the host's MermaidSourceStyles and its smallest element text, read where each family
// reads the source's `themeVariables`, element styles and colour statements. Internal tier. Port
// changes line by line to SourceFilter.swift.

/**
 * The source styling a scene is built with ([Theme.sources]). [ALL] keeps everything as written, so
 * the default scene is exactly what it was before the filter existed.
 *
 * Each level trusts the source less than the one before: 0 every style; 1 no `themeVariables`
 * colours; 2 no colours at all; 3 no styles (layout settings always apply). [minFontSize] above 0
 * raises every size the source writes for text to at least it.
 */
@MerfolkInternal
public class SourceFilter private constructor(private val level: Int, public val minFontSize: Double) {
    /** True when the scene takes every source style as written: the default. */
    public val isAll: Boolean get() = level == 0 && !(minFontSize > 0.0)

    /** Whether colours a source sets on elements (element styles, family statements) are drawn. */
    public val keepsElementColors: Boolean get() = level <= 1

    /** Whether the source's non-colour element styles (sizes, weights, dashes, a point's radius) apply. */
    public val keepsStyles: Boolean get() = level <= 2

    /** [list] as kept: colours dropped below level 0, everything at level 3, text sizes raised to [minFontSize]. */
    public fun variables(list: List<ThemeVariable>): List<ThemeVariable> {
        if (isAll || list.isEmpty()) return list
        val out = ArrayList<ThemeVariable>(list.size)
        for (v in list) {
            val value = value(v.name, v.value) ?: continue
            out.add(if (value == v.value) v else ThemeVariable(v.name, value, v.range))
        }
        return out
    }

    /** [list] as kept, as [variables] keeps the variables they came from. */
    public fun overrides(list: List<ThemeOverride>): List<ThemeOverride> {
        if (isAll || list.isEmpty()) return list
        val out = ArrayList<ThemeOverride>(list.size)
        for (o in list) {
            val value = value(o.name, o.value) ?: continue
            out.add(if (value == o.value) o else ThemeOverride(o.name, value, o.range))
        }
        return out
    }

    /** An element's style as kept: without its colours below level 1, nothing at level 3, its text size raised to [minFontSize]. */
    public fun style(style: ResolvedStyle): ResolvedStyle {
        if (isAll || style.isEmpty) return style
        if (level >= 3) return ResolvedStyle.NONE
        val colors = level <= 1
        var size = style.fontSize
        if (size != null && size < minFontSize) size = minFontSize
        if (colors && size == style.fontSize) return style
        val out = ResolvedStyle(
            if (colors) style.fill else null, if (colors) style.stroke else null, style.strokeWidth, style.strokeDash,
            if (colors) style.color else null, style.fontWeight, style.italic, size,
        )
        return if (out.isEmpty) ResolvedStyle.NONE else out
    }

    /** A colour a family's own statement set (C4's styles, a quadrant point's, a sequence `rect`'s), or null when dropped. */
    public fun color(color: Rgba?): Rgba? = if (level <= 1) color else null

    /** The value of the variable [name] as kept, or null when dropped. */
    private fun value(name: String, value: String): String? {
        if (level >= 3) return null
        val size = name in ThemeResolver.NON_COLOR_NAMES && name !in PAINT_NAMES
        if (!size) return if (level >= 1) null else value
        if (minFontSize > 0.0 && name in TEXT_SIZE_NAMES) {
            val v = JsNumber.parseFloat(value)
            if (v < minFontSize) return JsNumber.string(minFontSize) + "px"
        }
        return value
    }

    override fun equals(other: Any?): Boolean = other is SourceFilter && level == other.level && minFontSize == other.minFontSize

    override fun hashCode(): Int = 31 * level + minFontSize.hashCode()

    override fun toString(): String = "SourceFilter(level=$level, minFontSize=$minFontSize)"

    public companion object {
        /** Every source style as written, no text floor. */
        @JvmField
        public val ALL: SourceFilter = SourceFilter(0, 0.0)

        /** The filter for [styles] with the text floor [minFontSize] (0 or less: none). */
        @JvmStatic
        public fun of(styles: MermaidSourceStyles, minFontSize: Double): SourceFilter {
            val floor = if (minFontSize > 0.0) minFontSize else 0.0
            if (styles.level == 0 && floor == 0.0) return ALL
            return SourceFilter(styles.level, floor)
        }

        /**
         * `themeVariables` that [ThemeResolver.NON_COLOR_NAMES] lists but that paint: a colour list and
         * opacities. Dropped with the colours.
         */
        private val PAINT_NAMES: List<String> = listOf("xyChart.plotColorPalette", "pieOpacity", "radar.curveOpacity", "radar.graticuleOpacity")

        /** `themeVariables` that size text, raised to the floor. */
        private val TEXT_SIZE_NAMES: List<String> = listOf(
            "fontSize", "pieTitleTextSize", "pieSectionTextSize", "pieLegendTextSize", "tagLabelFontSize", "commitLabelFontSize",
            "radar.axisLabelFontSize", "radar.legendFontSize", "packet.byteFontSize", "packet.labelFontSize", "packet.titleFontSize",
        )
    }
}
