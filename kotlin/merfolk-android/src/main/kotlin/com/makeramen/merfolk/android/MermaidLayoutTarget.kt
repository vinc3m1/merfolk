package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.MerfolkPreview
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidZoom
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.util.TimeZone

/**
 * What a view's width asks of the layout: its width class, the adaptation and the readable fit's
 * smallest text size; and the host's clock, for a Gantt chart ([withClock]). Values for widths in one
 * class are equal, so a small resize renders nothing new (native architecture doc, section 9). Views
 * make one per render; hosts that hoist the Compose state pass one to `rememberMermaidState`.
 *
 * Preview tier (`@MerfolkPreview`): for hosts that hoist the Compose state; it may change in a minor release.
 */
@MerfolkPreview
public class MermaidLayoutTarget private constructor(
    internal val widthClass: WidthClass,
    internal val adaptive: Boolean,
    internal val minTextSize: Double,
    internal val transcript: Boolean = false,
    /** The core's clock: local wall-clock milliseconds since 1970-01-01T00:00, or null for none. */
    internal val now: Double? = null,
) {
    /** The width class planned for, such as `w320`, or `unbounded` (as authored). */
    public val widthClassName: String get() = widthClass.name

    /** The core's policy. */
    internal val policy: LayoutPolicy
        get() = when {
            transcript -> LayoutPolicy.TRANSCRIPT
            adaptive -> LayoutPolicy.ADAPTIVE
            else -> LayoutPolicy.AS_AUTHORED
        }

    /** The core's viewport; [streaming] holds a flip until the source is complete. */
    internal fun viewport(streaming: Boolean): Viewport = Viewport(widthClass, minTextSize, streaming)

    /**
     * This target with the host's clock, for a Gantt chart: the today line at [epochMillis] (as
     * `System.currentTimeMillis()` gives it) read in [zone], and that day for what Mermaid takes from
     * today (a task after an id that does not exist, date fields the `dateFormat` leaves out). Null,
     * the default, draws no today line and takes 1970-01-01. merfolk never reads the clock itself, so a
     * chart draws the same until the host passes a new time. Other diagrams ignore it.
     */
    @JvmOverloads
    public fun withClock(epochMillis: Long?, zone: TimeZone = TimeZone.getDefault()): MermaidLayoutTarget {
        val local = epochMillis?.let { (it + zone.getOffset(it)).toDouble() }
        return if (local == now) this else MermaidLayoutTarget(widthClass, adaptive, minTextSize, transcript, local)
    }

    /** This target without the clock: the key for a diagram that does not read it. */
    internal fun withoutClock(): MermaidLayoutTarget = if (now == null) this else MermaidLayoutTarget(widthClass, adaptive, minTextSize, transcript)

    override fun equals(other: Any?): Boolean =
        other is MermaidLayoutTarget && widthClass == other.widthClass && adaptive == other.adaptive && minTextSize == other.minTextSize &&
            transcript == other.transcript && now == other.now

    override fun hashCode(): Int {
        var result = widthClass.hashCode()
        result = 31 * result + adaptive.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + transcript.hashCode()
        result = 31 * result + now.hashCode()
        return result
    }

    override fun toString(): String {
        val base = when {
            transcript -> "transcript, $widthClassName"
            adaptive -> "$widthClassName, minTextSize=$minTextSize"
            else -> "asAuthored"
        }
        return if (now == null) "MermaidLayoutTarget($base)" else "MermaidLayoutTarget($base, now=${now.toLong()})"
    }

    public companion object {
        /** No width to fit: the layout the source asks for. */
        @JvmField
        public val AS_AUTHORED: MermaidLayoutTarget = MermaidLayoutTarget(WidthClass.UNBOUNDED, false, 0.0)

        /**
         * For a view whose content is [widthDp] dp wide (infinite when it can grow sideways), laid out
         * per [adaptation], readable when body text is at least [minTextSize] (`MermaidZoom.minTextSize`).
         * [AS_AUTHORED] when nothing could adapt: the adaptation is off, the width unbounded, or any
         * text size is readable. A transcript is laid out for the width class, or for a phone's width
         * when the width is unbounded.
         */
        @JvmStatic
        @JvmOverloads
        public fun of(widthDp: Double, adaptation: MermaidAdaptation, minTextSize: Double = Viewport.DEFAULT_MIN_TEXT_SIZE): MermaidLayoutTarget {
            if (adaptation == MermaidAdaptation.AS_AUTHORED) return AS_AUTHORED
            val widthClass = WidthClass.of(widthDp)
            if (adaptation == MermaidAdaptation.TRANSCRIPT) {
                val readable = if (minTextSize > 0.0) minTextSize else Viewport.DEFAULT_MIN_TEXT_SIZE
                return MermaidLayoutTarget(widthClass, widthClass.isBounded, readable, true)
            }
            if (!widthClass.isBounded || !(minTextSize > 0.0)) return AS_AUTHORED
            return MermaidLayoutTarget(widthClass, true, minTextSize)
        }
    }
}
