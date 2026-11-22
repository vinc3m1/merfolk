package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass

/**
 * Whether a view lays a diagram out for the width it has (the adaptive planner's first tier: layout
 * strategy doc, section 4.2). Mirrored by MerfolkUIKit's `MermaidAdaptation`.
 */
public enum class MermaidAdaptation {
    /**
     * Fits the view's width at readable size, and only as far as needed: Pele's tighter spacing,
     * long labels wrapped narrower, and a left-to-right (or right-to-left) flowchart drawn top to
     * bottom (or bottom to top) when that is what makes it fit. Node and edge sets, labels, shapes,
     * subgraphs and the directions written inside them never change. The default.
     */
    Adaptive,

    /** As the source asks, at any width: a wide diagram pans ([MermaidFit.Readable]) or shrinks ([MermaidFit.Width]). */
    AsAuthored,
}

/**
 * One change the adaptive layout made to fit a view's width, in [MermaidDiagram.adaptations].
 * Mirrored by MerfolkUIKit's `MermaidAdaptationKind`; later tiers add more.
 *
 * @property id the core's name for it, as in the conformance fixtures' adaptation reports.
 */
public enum class MermaidAdaptationKind(public val id: String) {
    /** Pele's tighter spacing: nodes and ranks closer together, subgraphs padded less. */
    CompactSpacing("compactSpacing"),

    /** Long node and edge labels wrapped onto more, narrower lines. */
    WrapLabels("wrapLabels"),

    /** Nodes narrower than Mermaid's 120-point minimum, down to the wrap width. */
    NarrowNodes("narrowNodes"),

    /** A left-to-right flowchart drawn top to bottom, or right-to-left bottom to top. */
    FlipDirection("flipDirection"),
    ;

    public companion object {
        /** The kind named [id], or null for a name this version does not know. */
        @JvmStatic
        public fun of(id: String): MermaidAdaptationKind? = values().firstOrNull { it.id == id }
    }
}

/**
 * What a view's width asks of the layout: its width class, the adaptation and the readable fit's
 * smallest text size. Values for widths in one class are equal, so a small resize renders nothing
 * new (native architecture doc, section 9). Views make one per render; hosts that hoist the
 * Compose state pass one to `rememberMermaidState`.
 */
public class MermaidLayoutTarget private constructor(
    internal val widthClass: WidthClass,
    internal val adaptive: Boolean,
    internal val minTextSize: Double,
) {
    /** The width class planned for, such as `w320`, or `unbounded` (as authored). */
    public val widthClassName: String get() = widthClass.name

    /** The core's policy. */
    internal val policy: LayoutPolicy get() = if (adaptive) LayoutPolicy.ADAPTIVE else LayoutPolicy.AS_AUTHORED

    /** The core's viewport; [streaming] holds a flip until the source is complete. */
    internal fun viewport(streaming: Boolean): Viewport = Viewport(widthClass, minTextSize, streaming)

    override fun equals(other: Any?): Boolean =
        other is MermaidLayoutTarget && widthClass == other.widthClass && adaptive == other.adaptive && minTextSize == other.minTextSize

    override fun hashCode(): Int {
        var result = widthClass.hashCode()
        result = 31 * result + adaptive.hashCode()
        result = 31 * result + minTextSize.hashCode()
        return result
    }

    override fun toString(): String = if (adaptive) "MermaidLayoutTarget($widthClassName, minTextSize=$minTextSize)" else "MermaidLayoutTarget(asAuthored)"

    public companion object {
        /** No width to fit: the layout the source asks for. */
        @JvmField
        public val AsAuthored: MermaidLayoutTarget = MermaidLayoutTarget(WidthClass.UNBOUNDED, false, 0.0)

        /**
         * For a view whose content is [widthDp] dp wide (infinite when it can grow sideways), laid out
         * per [adaptation], readable when body text is at least [minTextSize] (`MermaidZoom.minTextSize`).
         * [AsAuthored] when nothing could adapt: the adaptation is off, the width unbounded, or any
         * text size is readable.
         */
        @JvmStatic
        @JvmOverloads
        public fun of(widthDp: Double, adaptation: MermaidAdaptation, minTextSize: Double = Viewport.DEFAULT_MIN_TEXT_SIZE): MermaidLayoutTarget {
            if (adaptation == MermaidAdaptation.AsAuthored) return AsAuthored
            val widthClass = WidthClass.of(widthDp)
            if (!widthClass.isBounded || !(minTextSize > 0.0)) return AsAuthored
            return MermaidLayoutTarget(widthClass, true, minTextSize)
        }
    }
}
