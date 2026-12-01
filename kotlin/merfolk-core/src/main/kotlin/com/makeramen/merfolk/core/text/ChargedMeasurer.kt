package com.makeramen.merfolk.core

// Measured text charged to the work budget: internal. Port changes line by line to ChargedMeasurer.swift.

/**
 * The host's [measurer] with the text it is asked to measure charged to a render's [control]: one
 * unit for every [TEXT_PER_UNIT] UTF-16 units of each request's text (as cut to the label length
 * limit), on top of the unit a family charges for each request it makes. The platform's measuring
 * takes time in proportion to the text, which a unit per request does not see
 * (docs/design/2026-12-01-render-limits.md, "Text measured").
 *
 * A batch reaches the host in pieces of at most [PIECE_REQUESTS] requests and [PIECE_TEXT] UTF-16
 * units of text, each charged, and so checked, before it is measured: a batch of thousands of
 * requests never runs long without a check. Once the render has stopped, the rest of the batch is
 * measured as empty text: a stopped render has no scene, so what the family makes of it is never
 * drawn, and the host does not spend its time on it.
 *
 * The one place measured text is charged: [Families.scene] hands every family this measurer.
 */
internal class ChargedMeasurer(private val measurer: TextMeasurer, private val control: Control) : TextMeasurer {
    override val fingerprint: String get() = measurer.fingerprint

    override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
        val result = ArrayList<TextMeasurement>(batch.size)
        var start = 0
        while (start < batch.size) {
            var end = start
            var text = 0
            var units = 0L
            while (end < batch.size && end - start < PIECE_REQUESTS) {
                val n = batch[end].text.length
                if (end > start && text + n > PIECE_TEXT) break
                text += n
                units += (n / TEXT_PER_UNIT).toLong()
                end++
            }
            control.charge(units)
            val stopped = control.stopReason != null
            if (!stopped && start == 0 && end == batch.size) return measurer.measure(batch)
            if (stopped) end = batch.size
            val piece = if (stopped) blanks(batch, start) else batch.subList(start, end)
            val measured = measurer.measure(piece)
            // A host that answers a piece with the wrong count fails the batch, as it would have whole.
            if (measured.size != piece.size) return emptyList()
            result.addAll(measured)
            start = end
        }
        return result
    }

    companion object {
        /**
         * UTF-16 units of measured text per work unit. On the JVM the test measurer takes 20 to 60 ns a
         * unit of text (plain to wrapped), so eight cost about what the corpus's median work unit does
         * (334 ns); the render-limits design doc has the measurements.
         */
        const val TEXT_PER_UNIT: Int = 8

        /** Most requests a piece of a batch holds: each costs the host a little, whatever its text. */
        const val PIECE_REQUESTS: Int = 64

        /**
         * Most UTF-16 units of text a piece of a batch holds, 512 work units (a request longer than
         * this is a piece of its own; the label limit keeps it to 2,000).
         */
        const val PIECE_TEXT: Int = 4_096

        /** What measuring [batch]'s text costs, in work units. */
        fun textUnits(batch: List<TextRequest>): Long {
            var units = 0L
            for (r in batch) units += (r.text.length / TEXT_PER_UNIT).toLong()
            return units
        }

        /** The requests of [batch] from [start] on as empty text, in their own size, width and weight. */
        private fun blanks(batch: List<TextRequest>, start: Int): List<TextRequest> {
            val out = ArrayList<TextRequest>(batch.size - start)
            for (k in start until batch.size) {
                val r = batch[k]
                out.add(TextRequest("", r.size, r.maxWidth, r.weight))
            }
            return out
        }
    }
}
