package com.makeramen.merfolk.core

import kotlin.math.floor
import kotlin.math.sqrt

// The Gantt chart's time axis, as Mermaid 12.2.0 draws it with d3: d3-scale's time scale ticks
// (d3-time 3.1 intervals and their `every`, d3-array 3.2's tickStep) and d3-time-format 4.1's
// formatter with the en-US locale, on GanttDates' calendar (UTC as the local zone). Internal. Port
// changes line by line to GanttAxis.swift. Arithmetic, sqrt and floor only (tools/check-float-ops.sh):
// d3's floor of log10 of the step, and its 10 to the k, are worked out with exact powers of ten.
//
// d3 is Copyright 2010-2026 Mike Bostock, ISC licence; after obsidianmd/pele@3a2f075,
// src/diagrams/gantt/axis.ts (Copyright (c) 2026 kepano, MIT). See THIRD_PARTY_NOTICES.md.

internal object GanttAxis {
    const val MILLISECOND = 0
    const val SECOND = 1
    const val MINUTE = 2
    const val HOUR = 3
    const val DAY = 4
    const val WEEK = 5
    const val MONTH = 6
    const val YEAR = 7

    private const val D_SECOND = 1000.0
    private const val D_MINUTE = 60000.0
    private const val D_HOUR = 3600000.0
    private const val D_DAY = 86400000.0
    private const val D_WEEK = 604800000.0
    private const val D_MONTH = 2592000000.0
    private const val D_YEAR = 31536000000.0

    /** The most ticks one axis gets: more is a broken range, and the rest are left out. */
    const val MAX_TICKS = 20000

    /**
     * One d3 time interval, `unit.every(step)`: [unit] one of the constants above, [step] at least 1,
     * [weekStart] the first day of a week (0 Sunday … 6 Saturday).
     */
    class Interval(val unit: Int, val step: Double, val weekStart: Int) {
        // Inside this class `floor` is the interval's own: the maths floor is `kotlin.math.floor`.
        private fun floorBase(t: Double): Double = when (unit) {
            MILLISECOND -> t
            SECOND -> t - GanttDates.milliseconds(t)
            MINUTE -> t - GanttDates.milliseconds(t) - GanttDates.seconds(t) * D_SECOND
            HOUR -> t - GanttDates.milliseconds(t) - GanttDates.seconds(t) * D_SECOND - GanttDates.minutes(t) * D_MINUTE
            DAY -> GanttDates.startOfDay(t)
            WEEK -> GanttDates.startOfDay(GanttDates.setDate(t, (GanttDates.dateOf(t) - (GanttDates.weekday(t) + 7 - weekStart) % 7).toDouble()))
            MONTH -> GanttDates.startOfDay(GanttDates.setDate(t, 1.0))
            else -> GanttDates.startOfDay(GanttDates.setDate(GanttDates.setMonth(t, 0.0), 1.0))
        }

        private fun offsetBase(t: Double, n: Double): Double = when (unit) {
            MILLISECOND -> GanttDates.timeClip(t + n)
            SECOND -> GanttDates.timeClip(t + n * D_SECOND)
            MINUTE -> GanttDates.timeClip(t + n * D_MINUTE)
            HOUR -> GanttDates.timeClip(t + n * D_HOUR)
            DAY -> GanttDates.setDate(t, GanttDates.dateOf(t) + n)
            WEEK -> GanttDates.setDate(t, GanttDates.dateOf(t) + n * 7.0)
            MONTH -> GanttDates.setMonth(t, GanttDates.month(t) + n)
            else -> GanttDates.setFullYear(t, GanttDates.year(t) + n)
        }

        /** d3's `field` (null for weeks and milliseconds), which `every` tests a multiple of the step against. */
        private fun field(t: Double): Double = when (unit) {
            SECOND -> GanttDates.seconds(t).toDouble()
            MINUTE -> GanttDates.minutes(t).toDouble()
            HOUR -> GanttDates.hours(t).toDouble()
            DAY -> (GanttDates.dateOf(t) - 1).toDouble()
            MONTH -> GanttDates.month(t).toDouble()
            else -> GanttDates.year(t).toDouble()
        }

        /** For weeks: `interval.count(0, d)`, whole weeks from the one 1970-01-01 is in. */
        private fun weeksFromEpoch(t: Double): Double = kotlin.math.floor((floorBase(t) - floorBase(0.0)) / D_WEEK)

        private fun test(t: Double): Boolean {
            if (unit == WEEK) return weeksFromEpoch(t) % step == 0.0
            return field(t) % step == 0.0
        }

        /** [work], when given, is charged a unit for each step of the walk to a time the step's test passes. */
        fun floor(t0: Double, work: GanttWork? = null): Double {
            var t = t0
            if (t.isNaN()) return t
            if (step <= 1.0) return floorBase(t)
            when (unit) {
                MILLISECOND -> return kotlin.math.floor(t / step) * step
                YEAR -> {
                    t = GanttDates.setFullYear(t, kotlin.math.floor(GanttDates.year(t) / step) * step)
                    return GanttDates.startOfDay(GanttDates.setDate(GanttDates.setMonth(t, 0.0), 1.0))
                }
                // interval.filter's walk back a week at a time, in one step: weeks are not bounded by a
                // field, so the passing week can be any number of weeks back.
                WEEK -> {
                    t = floorBase(t)
                    if (t.isNaN()) return t
                    return offsetBase(t, -weeksPastMultiple(t))
                }
            }
            // interval.filter: floor, then back a millisecond until the test passes. A field comes round
            // within a year, so the guard never gives up; if it did, there is no tick (d3 has no guard).
            var guard = 0
            while (true) {
                t = floorBase(t)
                if (t.isNaN() || test(t)) return t
                if (guard >= 100000) return Double.NaN
                work?.charge(1L)
                t -= 1.0
                guard++
            }
        }

        /** For weeks: how many weeks [t]'s week is past the last one whose count is a multiple of the step. */
        private fun weeksPastMultiple(t: Double): Double {
            val r = weeksFromEpoch(t) % step
            return if (r < 0.0) r + step else r
        }

        fun offset(t0: Double, n: Int, work: GanttWork? = null): Double {
            var t = t0
            if (t.isNaN()) return t
            if (step <= 1.0) return offsetBase(t, n.toDouble())
            when (unit) {
                MILLISECOND -> return GanttDates.timeClip(t + n * step)
                YEAR -> return GanttDates.setFullYear(t, GanttDates.year(t) + n * step)
                // interval.filter's walk on a week at a time, in one step per tick.
                WEEK -> {
                    for (k in 0 until n) {
                        if (t.isNaN()) return t
                        t = offsetBase(t, step - weeksPastMultiple(t))
                    }
                    return t
                }
            }
            for (k in 0 until n) {
                var guard = 0
                do {
                    t = offsetBase(t, 1.0)
                    work?.charge(1L)
                    guard++
                } while (!t.isNaN() && !test(t) && guard < 100000)
                if (!t.isNaN() && !test(t)) return Double.NaN
            }
            return t
        }

        /** `interval.ceil`: d3 floors `new Date(t - 1)`, which is no date a millisecond before the first one there is, so that has no ceiling (and a range from it no ticks). */
        fun ceil(t: Double, work: GanttWork? = null): Double = floor(offset(floor(GanttDates.timeClip(t - 1.0), work), 1, work), work)

        /**
         * `interval.range(start, stop)`: every tick from the first at or after [start] to before [stop].
         * [work], when given, is charged a unit a tick and the walks' steps, and ends the ticks once it
         * says stop.
         */
        fun range(start0: Double, stop: Double, limit: Int, work: GanttWork? = null): DoubleArray {
            val out = ArrayList<Double>()
            var start = ceil(start0, work)
            if (!(start < stop)) return DoubleArray(0)
            while (true) {
                if (out.size >= limit) break
                if (work != null && !work.charge(1L)) break
                val previous = start
                out.add(previous)
                start = floor(offset(start, 1, work), work)
                if (!(previous < start && start < stop)) break
            }
            val a = DoubleArray(out.size)
            for (i in out.indices) a[i] = out[i]
            return a
        }
    }

    /** `unit.every(step)`, or null where d3 gives null (a step that is not a whole number above 0 after flooring). */
    fun every(unit: Int, step0: Double, weekStart: Int): Interval? {
        val step = floor(step0)
        if (step.isNaN() || step.isInfinite() || !(step > 0.0)) return null
        return Interval(unit, step, weekStart)
    }

    private val AUTO_UNITS = intArrayOf(SECOND, SECOND, SECOND, SECOND, MINUTE, MINUTE, MINUTE, MINUTE, HOUR, HOUR, HOUR, HOUR, DAY, DAY, WEEK, MONTH, MONTH, YEAR)
    private val AUTO_STEPS = doubleArrayOf(1.0, 5.0, 15.0, 30.0, 1.0, 5.0, 15.0, 30.0, 1.0, 3.0, 6.0, 12.0, 1.0, 2.0, 1.0, 1.0, 3.0, 1.0)
    private val AUTO_DURATIONS = doubleArrayOf(
        D_SECOND, 5 * D_SECOND, 15 * D_SECOND, 30 * D_SECOND, D_MINUTE, 5 * D_MINUTE, 15 * D_MINUTE, 30 * D_MINUTE,
        D_HOUR, 3 * D_HOUR, 6 * D_HOUR, 12 * D_HOUR, D_DAY, 2 * D_DAY, D_WEEK, D_MONTH, 3 * D_MONTH, D_YEAR,
    )

    /** 10 to the [k], exactly while it is representable (|k| up to 22), as repeated products. */
    private fun pow10(k: Int): Double {
        var r = 1.0
        if (k >= 0) {
            for (i in 0 until k) r *= 10.0
            return r
        }
        for (i in 0 until -k) r *= 10.0
        return 1.0 / r
    }

    /** The floor of log10 of a finite positive [x], by exact powers of ten. */
    private fun floorLog10(x: Double): Int {
        var k = 0
        if (x >= 1.0) {
            while (k < 400 && pow10(k + 1) <= x) k++
            return k
        }
        while (k > -400 && pow10(k) > x) k--
        return k
    }

    /**
     * d3-array's tickStep for an increasing range: tickSpec's increment, which tickSpec works out again
     * with twice the count when no tick of the first fits in the range and the count is from 0.5 to 2.
     */
    private fun tickStep(start: Double, stop: Double, count0: Double): Double {
        var count = count0
        while (true) {
            val step = (stop - start) / (if (count > 0.0) count else 0.0)
            // An empty range: d3's log10 of 0 is -Infinity, which ends in a step of 0.
            if (step == 0.0) return 0.0
            if (!(step > 0.0) || step.isInfinite()) return Double.NaN
            val power = floorLog10(step)
            val error = step / pow10(power)
            val factor = if (error >= sqrt(50.0)) 10.0 else if (error >= sqrt(10.0)) 5.0 else if (error >= sqrt(2.0)) 2.0 else 1.0
            val inc: Double
            var i1: Double
            var i2: Double
            if (power < 0) {
                inc = pow10(-power) / factor
                i1 = GanttDates.jsRound(start * inc)
                i2 = GanttDates.jsRound(stop * inc)
                if (i1 / inc < start) ++i1
                if (i2 / inc > stop) --i2
            } else {
                inc = pow10(power) * factor
                i1 = GanttDates.jsRound(start / inc)
                i2 = GanttDates.jsRound(stop / inc)
                if (i1 * inc < start) ++i1
                if (i2 * inc > stop) --i2
            }
            if (i2 < i1 && 0.5 <= count && count < 2.0) {
                count *= 2.0
                continue
            }
            return if (power < 0) 1.0 / inc else inc
        }
    }

    /** d3's time scale `ticks(count)` from [start] to [stop] (increasing), with its choice of interval; [work] as [Interval.range]. */
    fun autoTicks(start: Double, stop: Double, count: Double, work: GanttWork? = null): DoubleArray {
        if (start.isNaN() || stop.isNaN()) return DoubleArray(0)
        val target = (stop - start) / count
        // bisector.right on the durations.
        var i = 0
        if (target.isNaN()) i = AUTO_DURATIONS.size else while (i < AUTO_DURATIONS.size && AUTO_DURATIONS[i] <= target) i++
        val interval = when {
            i == AUTO_DURATIONS.size -> every(YEAR, tickStep(start / D_YEAR, stop / D_YEAR, count), 0)
            i == 0 -> {
                val s = tickStep(start, stop, count)
                every(MILLISECOND, if (s.isNaN()) s else if (s > 1.0) s else 1.0, 0)
            }
            else -> {
                val k = if (target / AUTO_DURATIONS[i - 1] < AUTO_DURATIONS[i] / target) i - 1 else i
                every(AUTO_UNITS[k], AUTO_STEPS[k], 0)
            }
        } ?: return DoubleArray(0)
        return interval.range(start, stop + 1.0, MAX_TICKS, work)
    }

    /** The ticks of `interval.range(start, stop + 1)`, for Mermaid's `tickInterval`; [work] as [Interval.range]. */
    fun ticks(interval: Interval, start: Double, stop: Double, work: GanttWork? = null): DoubleArray {
        if (start.isNaN() || stop.isNaN()) return DoubleArray(0)
        return interval.range(start, stop + 1.0, MAX_TICKS, work)
    }

    /** dayjs's duration of [every] [unit]s in milliseconds (a month is a twelfth of 365 days), for Mermaid's tick count guard. */
    fun durationMs(unit: Int, every: Double): Double = every * when (unit) {
        MILLISECOND -> 1.0
        SECOND -> D_SECOND
        MINUTE -> D_MINUTE
        HOUR -> D_HOUR
        DAY -> D_DAY
        WEEK -> D_WEEK
        else -> 2628000000.0
    }

    // ---- d3-time-format, en-US ----

    private val SHORT_WEEKDAYS = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    private val SHORT_MONTHS = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** d3's `pad(value, fill, width)`. */
    private fun pad(value: Int, fill: String, width: Int): String {
        val sign = if (value < 0) "-" else ""
        val digits = (if (value < 0) -value.toLong() else value.toLong()).toString()
        if (digits.length >= width) return sign + digits
        val b = StringBuilder(sign)
        for (i in digits.length until width) b.append(fill)
        return b.append(digits).toString()
    }

    private val SUNDAY = Interval(WEEK, 1.0, 0)
    private val MONDAY = Interval(WEEK, 1.0, 1)
    private val THURSDAY = Interval(WEEK, 1.0, 4)
    private val DAYS = Interval(DAY, 1.0, 0)
    private val YEARS = Interval(YEAR, 1.0, 0)

    /** `interval.count(start, end)`: whole intervals between the two after flooring both. */
    private fun count(interval: Interval, start: Double, end: Double, length: Double): Int =
        floor((interval.floor(end) - interval.floor(start)) / length).toInt()

    /** d3's dISO: the Thursday of the ISO week. */
    private fun isoThursday(t: Double): Double {
        val day = GanttDates.weekday(t)
        return if (day >= 4 || day == 0) THURSDAY.floor(t) else THURSDAY.ceil(t)
    }

    /**
     * `d3.timeFormat(specifier)(t)`, or, once it is longer than [limit] UTF-16 units, the part of it
     * written so far (a label is cut to its limit, so the rest is never drawn or measured). [work],
     * when given, is charged a unit a directive, those of `%c`, `%x` and `%X` included.
     */
    fun format(specifier: String, t: Double, limit: Int = Int.MAX_VALUE, work: GanttWork? = null): String {
        val out = StringBuilder()
        var j = 0
        var i = 0
        val n = specifier.length
        while (i < n) {
            if (specifier[i] == '%') {
                out.append(specifier, j, i)
                i++
                var c = if (i < n) specifier[i] else '\u0000'
                var pad: String? = when (c) {
                    '-' -> ""
                    '_' -> " "
                    '0' -> "0"
                    else -> null
                }
                if (pad != null) {
                    i++
                    c = if (i < n) specifier[i] else '\u0000'
                } else {
                    pad = if (c == 'e') " " else "0"
                }
                if (c != '\u0000') out.append(directive(c, t, pad, work) ?: c.toString())
                j = i + 1
                work?.charge(1L)
                if (out.length > limit) return out.toString()
            }
            i++
        }
        if (j < n) out.append(specifier, j, n)
        return out.toString()
    }

    private fun directive(c: Char, t: Double, p: String, work: GanttWork?): String? = when (c) {
        'a' -> SHORT_WEEKDAYS[GanttDates.weekday(t)]
        'A' -> GanttDates.WEEKDAYS[GanttDates.weekday(t)]
        'b' -> SHORT_MONTHS[GanttDates.month(t)]
        'B' -> GanttDates.MONTHS[GanttDates.month(t)]
        'c' -> format("%x, %X", t, Int.MAX_VALUE, work)
        'd', 'e' -> pad(GanttDates.dateOf(t), p, 2)
        'f' -> pad(GanttDates.milliseconds(t), p, 3) + "000"
        'g' -> pad(GanttDates.year(isoThursday(t)) % 100, p, 2)
        'G' -> pad(GanttDates.year(isoThursday(t)) % 10000, p, 4)
        'H' -> pad(GanttDates.hours(t), p, 2)
        'I' -> pad(if (GanttDates.hours(t) % 12 == 0) 12 else GanttDates.hours(t) % 12, p, 2)
        'j' -> pad(1 + count(DAYS, YEARS.floor(t), t, D_DAY), p, 3)
        'L' -> pad(GanttDates.milliseconds(t), p, 3)
        'm' -> pad(GanttDates.month(t) + 1, p, 2)
        'M' -> pad(GanttDates.minutes(t), p, 2)
        'p' -> if (GanttDates.hours(t) >= 12) "PM" else "AM"
        'q' -> (1 + GanttDates.month(t) / 3).toString()
        'Q' -> JsNumber.string(t)
        's' -> JsNumber.string(floor(t / 1000.0))
        'S' -> pad(GanttDates.seconds(t), p, 2)
        'u' -> (if (GanttDates.weekday(t) == 0) 7 else GanttDates.weekday(t)).toString()
        'U' -> pad(count(SUNDAY, YEARS.floor(t) - 1.0, t, D_WEEK), p, 2)
        'V' -> {
            val d = isoThursday(t)
            val yearStart = YEARS.floor(d)
            pad(count(THURSDAY, yearStart, d, D_WEEK) + (if (GanttDates.weekday(yearStart) == 4) 1 else 0), p, 2)
        }
        'w' -> GanttDates.weekday(t).toString()
        'W' -> pad(count(MONDAY, YEARS.floor(t) - 1.0, t, D_WEEK), p, 2)
        'x' -> format("%-m/%-d/%Y", t, Int.MAX_VALUE, work)
        'X' -> format("%-I:%M:%S %p", t, Int.MAX_VALUE, work)
        'y' -> pad(GanttDates.year(t) % 100, p, 2)
        'Y' -> pad(GanttDates.year(t) % 10000, p, 4)
        'Z' -> "+0000"
        '%' -> "%"
        else -> null
    }
}
