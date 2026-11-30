package com.makeramen.merfolk.core

// What a view lays a diagram out for besides its width and style: stable tier. The clock is plain
// values (milliseconds and a zone id), so the value holds no platform type; the UI modules read the
// zone. Port changes line by line to MermaidOptions.swift.

/**
 * What a view lays a diagram out for besides its width and [MermaidStyle]: whether it adapts the
 * layout to the width ([adaptation]), and the host's clock for a Gantt chart's today line ([now]).
 * One value for `MermaidView.options`, `Mermaid(options = …)` and `MermaidDiagram.render`.
 *
 * Immutable. A plain class, so a later version can add options without breaking hosts: change one
 * with the `with…` functions (`options.withAdaptation(MermaidAdaptation.AS_AUTHORED)`).
 *
 * @property adaptation laid out for the view's width ([MermaidAdaptation.ADAPTIVE], the default), as
 *   the source asks ([MermaidAdaptation.AS_AUTHORED], for a host's "Show as authored"), or a sequence
 *   diagram as a transcript ([MermaidAdaptation.TRANSCRIPT]).
 * @property now the time a Gantt chart's today line marks, in milliseconds since 1970-01-01 UTC (as
 *   `System.currentTimeMillis()` gives it); null, the default, for no today line, with 1970-01-01
 *   for what Mermaid takes from today. merfolk never reads the clock itself: pass a new value to
 *   move the line. Other diagrams ignore it.
 * @property timeZoneId the IANA zone [now] is read in, such as `Europe/Berlin`; null, the default,
 *   for the device's zone when the view renders. An id the platform does not know reads as UTC.
 */
public class MermaidOptions @JvmOverloads constructor(
    public val adaptation: MermaidAdaptation = MermaidAdaptation.ADAPTIVE,
    public val now: Long? = null,
    public val timeZoneId: String? = null,
) {
    /** These options with [adaptation]. */
    public fun withAdaptation(adaptation: MermaidAdaptation): MermaidOptions = MermaidOptions(adaptation, now, timeZoneId)

    /** These options with the clock at [now] (null for none), read in [timeZoneId] (null for the device's zone). */
    @JvmOverloads
    public fun withNow(now: Long?, timeZoneId: String? = this.timeZoneId): MermaidOptions = MermaidOptions(adaptation, now, timeZoneId)

    override fun equals(other: Any?): Boolean =
        other is MermaidOptions && adaptation == other.adaptation && now == other.now && timeZoneId == other.timeZoneId

    override fun hashCode(): Int {
        var result = adaptation.hashCode()
        result = 31 * result + now.hashCode()
        result = 31 * result + timeZoneId.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidOptions(adaptation=$adaptation" + (if (now == null) "" else ", now=$now, timeZoneId=$timeZoneId") + ")"
}
