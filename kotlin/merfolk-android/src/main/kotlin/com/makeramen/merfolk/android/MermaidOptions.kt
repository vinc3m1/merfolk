package com.makeramen.merfolk.android

import java.util.TimeZone

/**
 * What a view lays a diagram out for besides its width and [MermaidStyle]: whether it adapts the
 * layout to the width ([adaptation]), and the host's clock for a Gantt chart's today line ([now]).
 * One value for `MermaidView.options`, `Mermaid(options = …)` and `MermaidDiagram.render`.
 * Mirrored by MerfolkUIKit's `MermaidOptions`.
 *
 * Immutable. A plain class, so a later version can add options without breaking hosts: change one
 * with the `with…` functions (`options.withAdaptation(MermaidAdaptation.AS_AUTHORED)`).
 *
 * @property adaptation laid out for the view's width ([MermaidAdaptation.ADAPTIVE], the default), as
 *   the source asks ([MermaidAdaptation.AS_AUTHORED], for a host's "Show as authored"), or a sequence
 *   diagram as a transcript ([MermaidAdaptation.TRANSCRIPT]).
 * @property now the time a Gantt chart's today line marks, in milliseconds since the epoch (as
 *   `System.currentTimeMillis()` gives it); null, the default, for no today line, with 1970-01-01
 *   for what Mermaid takes from today. merfolk never reads the clock itself: pass a new value to
 *   move the line. Other diagrams ignore it.
 * @property timeZone the zone [now] is read in: the device's by default.
 */
public class MermaidOptions @JvmOverloads constructor(
    public val adaptation: MermaidAdaptation = MermaidAdaptation.ADAPTIVE,
    public val now: Long? = null,
    public val timeZone: TimeZone = TimeZone.getDefault(),
) {
    /** These options with [adaptation]. */
    public fun withAdaptation(adaptation: MermaidAdaptation): MermaidOptions = MermaidOptions(adaptation, now, timeZone)

    /** These options with the clock at [now] (null for none), read in [timeZone]. */
    @JvmOverloads
    public fun withNow(now: Long?, timeZone: TimeZone = this.timeZone): MermaidOptions = MermaidOptions(adaptation, now, timeZone)

    /** The layout target for content [widthDp] dp wide, readable at [minTextSize]: the planner's input. */
    internal fun target(widthDp: Double, minTextSize: Double): MermaidLayoutTarget =
        MermaidLayoutTarget.of(widthDp, adaptation, minTextSize).withClock(now, timeZone)

    override fun equals(other: Any?): Boolean =
        other is MermaidOptions && adaptation == other.adaptation && now == other.now && timeZone == other.timeZone

    override fun hashCode(): Int {
        var result = adaptation.hashCode()
        result = 31 * result + now.hashCode()
        result = 31 * result + timeZone.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidOptions(adaptation=$adaptation" + (if (now == null) "" else ", now=$now, timeZone=${timeZone.id}") + ")"
}
