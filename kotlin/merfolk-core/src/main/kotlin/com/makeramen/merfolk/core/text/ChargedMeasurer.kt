package com.makeramen.merfolk.core

// Measured text charged to the work budget: internal. Port changes line by line to ChargedMeasurer.swift.

/**
 * The host's [measurer] with the text it is asked to measure charged to a render's [control]: one
 * unit for every [TEXT_PER_UNIT] UTF-16 units of each request's text (as cut to the label length
 * limit), charged before the batch reaches the host, on top of the unit a family charges for each
 * request it makes. The platform's measuring takes time in proportion to the text, which a unit per
 * request does not see (docs/design/2026-12-01-render-limits.md, "Text measured").
 *
 * The one place measured text is charged: [Families.scene] hands every family this measurer. As with
 * every charge, a render over its budget stops at the family's next check; this batch is measured.
 */
internal class ChargedMeasurer(private val measurer: TextMeasurer, private val control: Control) : TextMeasurer {
    override val fingerprint: String get() = measurer.fingerprint

    override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
        control.charge(textUnits(batch))
        return measurer.measure(batch)
    }

    companion object {
        /**
         * UTF-16 units of measured text per work unit. On the JVM the test measurer takes 20 to 60 ns a
         * unit of text (plain to wrapped), so eight cost about what the corpus's median work unit does
         * (334 ns); the render-limits design doc has the measurements.
         */
        const val TEXT_PER_UNIT: Int = 8

        /** What measuring [batch]'s text costs, in work units. */
        fun textUnits(batch: List<TextRequest>): Long {
            var units = 0L
            for (r in batch) units += (r.text.length / TEXT_PER_UNIT).toLong()
            return units
        }
    }
}
