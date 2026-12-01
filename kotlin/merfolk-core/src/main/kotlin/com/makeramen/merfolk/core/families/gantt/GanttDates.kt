package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.floor

// Dates for Gantt charts, without a platform calendar: internal. Port changes line by line to
// GanttDates.swift.
//
// A time is a Double, milliseconds since 1970-01-01T00:00 on the wall clock, as JavaScript's Date
// holds it; NaN is JavaScript's Invalid Date. There is no time zone: merfolk reads every date as
// Mermaid does in a browser whose zone is UTC (no daylight saving, so a day is always 24 hours),
// which is how the oracle records Mermaid (tools/oracle, `TZ=UTC`). The arithmetic is ECMAScript's
// (MakeDay, MakeTime, MakeDate, TimeClip and the setters), in whole numbers held in doubles, with
// floor only (tools/check-float-ops.sh), so Kotlin and Swift give the same bits.
//
// On it: the parts of dayjs 1.11 that Mermaid's gantt code uses, with the plugins it loads (custom
// parse format, advanced format, ISO week) and the English locale: strict parsing against a format,
// formatting, and `add`; and V8's `Date.parse` (Mermaid's fallback for a start date that does not
// fit the format). After obsidianmd/pele@3a2f075, src/diagrams/gantt/dates.ts (Copyright (c) 2026
// kepano, MIT), which ports dayjs (Copyright (c) 2018-present iamkun, MIT); V8's
// src/date/dateparser-inl.h and dateparser.cc (Copyright 2011 the V8 project authors, BSD-3-Clause).
// See THIRD_PARTY_NOTICES.md.

/** Where dayjs throws a TypeError inside Mermaid's scheduling (a week or zone name format token). */
internal class GanttDateError(message: String) : RuntimeException(message)

internal object GanttDates {
    const val MS_PER_DAY = 86400000.0
    const val MS_PER_HOUR = 3600000.0
    const val MS_PER_MINUTE = 60000.0
    const val MS_PER_SECOND = 1000.0

    /** JavaScript's largest time value, 8.64e15 ms. */
    const val MAX_TIME = 8.64e15

    val MONTHS = arrayOf(
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November",
        "December",
    )
    val WEEKDAYS = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    // ---- ECMAScript's date arithmetic ----

    /** ToIntegerOrInfinity on a finite double: truncation toward zero. */
    fun trunc(x: Double): Double = if (x < 0.0) -floor(-x) else floor(x)

    /** TimeClip: NaN outside ±8.64e15, else the time truncated (never -0). */
    fun timeClip(t: Double): Double {
        if (t.isNaN() || t.isInfinite()) return Double.NaN
        if (abs(t) > MAX_TIME) return Double.NaN
        return trunc(t) + 0.0
    }

    /** Days from 1970-01-01 to [y]-[m]-[d] (proleptic Gregorian, [m] 1 to 12), Howard Hinnant's days_from_civil. */
    fun daysFromCivil(y0: Long, m: Long, d: Long): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (m + 9) % 12
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** MakeDay, as V8 does it: NaN for a year outside ±1,000,000 or a month outside ±10,000,000. */
    fun makeDay(year: Double, month: Double, date: Double): Double {
        if (year.isNaN() || year.isInfinite() || month.isNaN() || month.isInfinite() || date.isNaN() || date.isInfinite()) return Double.NaN
        val y = trunc(year)
        val m = trunc(month)
        val dt = trunc(date)
        if (y < -1000000.0 || y > 1000000.0 || m < -10000000.0 || m > 10000000.0) return Double.NaN
        val mi = m.toLong()
        var ym = y.toLong() + mi / 12
        var mn = mi % 12
        if (mn < 0) {
            mn += 12
            ym -= 1
        }
        return daysFromCivil(ym, mn + 1, 1).toDouble() + dt - 1.0
    }

    /** MakeTime: `((h * 3600000 + m * 60000) + s * 1000) + ms`, each truncated first. */
    fun makeTime(h: Double, m: Double, s: Double, ms: Double): Double {
        if (h.isNaN() || h.isInfinite() || m.isNaN() || m.isInfinite() || s.isNaN() || s.isInfinite() || ms.isNaN() || ms.isInfinite()) return Double.NaN
        return trunc(h) * MS_PER_HOUR + trunc(m) * MS_PER_MINUTE + trunc(s) * MS_PER_SECOND + trunc(ms)
    }

    /** MakeDate. */
    fun makeDate(day: Double, time: Double): Double {
        if (day.isNaN() || day.isInfinite() || time.isNaN() || time.isInfinite()) return Double.NaN
        val tv = day * MS_PER_DAY + time
        if (tv.isNaN() || tv.isInfinite()) return Double.NaN
        return tv
    }

    /** `new Date(y, M, d, h, m, s, ms)` (and `Date.UTC`, the same here): a year from 0 to 99 is 1900 plus it. */
    fun date(y: Double, mo: Double, d: Double, h: Double, mi: Double, s: Double, ms: Double): Double {
        var yr = y
        if (!y.isNaN()) {
            val yi = if (y.isInfinite()) y else trunc(y)
            if (yi >= 0.0 && yi <= 99.0) yr = 1900.0 + yi
        }
        return timeClip(makeDate(makeDay(yr, mo, d), makeTime(h, mi, s, ms)))
    }

    /** The day number of [t] (finite). */
    fun dayOf(t: Double): Double = floor(t / MS_PER_DAY)

    private fun timeInDay(t: Double): Double = t - dayOf(t) * MS_PER_DAY

    /** [year, month 0-11, date 1-31] of the day [day]: Howard Hinnant's civil_from_days. */
    fun civil(day: Long): LongArray {
        val z = day + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        return longArrayOf(if (m <= 2) y + 1 else y, m - 1, d)
    }

    fun year(t: Double): Int = civil(dayOf(t).toLong())[0].toInt()

    fun month(t: Double): Int = civil(dayOf(t).toLong())[1].toInt()

    fun dateOf(t: Double): Int = civil(dayOf(t).toLong())[2].toInt()

    /** 0 for Sunday to 6 for Saturday. */
    fun weekday(t: Double): Int {
        val w = (dayOf(t).toLong() + 4) % 7
        return (if (w < 0) w + 7 else w).toInt()
    }

    fun hours(t: Double): Int = floor(timeInDay(t) / MS_PER_HOUR).toInt()

    fun minutes(t: Double): Int = (floor(timeInDay(t) / MS_PER_MINUTE).toLong() % 60).toInt()

    fun seconds(t: Double): Int = (floor(timeInDay(t) / MS_PER_SECOND).toLong() % 60).toInt()

    fun milliseconds(t: Double): Int = (timeInDay(t).toLong() % 1000).toInt()

    /** `Date.prototype.setDate`. */
    fun setDate(t: Double, dt: Double): Double {
        if (t.isNaN()) return Double.NaN
        return timeClip(makeDate(makeDay(year(t).toDouble(), month(t).toDouble(), dt), timeInDay(t)))
    }

    /** `Date.prototype.setMonth`. */
    fun setMonth(t: Double, mo: Double): Double {
        if (t.isNaN()) return Double.NaN
        return timeClip(makeDate(makeDay(year(t).toDouble(), mo, dateOf(t).toDouble()), timeInDay(t)))
    }

    /** `Date.prototype.setFullYear` (an invalid date counts as +0). */
    fun setFullYear(t0: Double, y: Double): Double {
        val t = if (t0.isNaN()) 0.0 else t0
        return timeClip(makeDate(makeDay(y, month(t).toDouble(), dateOf(t).toDouble()), timeInDay(t)))
    }

    /** dayjs's `daysInMonth()`: `new Date(y, M + 1, 0)`'s date (a year from 0 to 99 is taken as 1900 plus it). */
    private fun daysInMonth(t: Double): Double {
        if (t.isNaN()) return Double.NaN
        val last = date(year(t).toDouble(), month(t) + 1.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        if (last.isNaN()) return Double.NaN
        return dateOf(last).toDouble()
    }

    /** JavaScript's round, which takes halves up (towards +Infinity). */
    fun jsRound(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val r = floor(x)
        return if (x - r >= 0.5) r + 1.0 else r
    }

    /**
     * dayjs's `add(amount, unit)` for Mermaid's duration units (`ms`, `s`, `m`, `h`, `d`, `w`, `M`,
     * `y`): days and weeks by the calendar (rounded to whole days), months and years by setting the
     * field (keeping the day of the month unless the new month is shorter), the rest in milliseconds.
     */
    fun add(t: Double, amount: Double, unit: String): Double {
        when (unit) {
            "M", "y" -> {
                if (t.isNaN()) return Double.NaN
                val firstOf = setDate(t, 1.0)
                val moved = if (unit == "M") setMonth(firstOf, month(t) + amount) else setFullYear(firstOf, year(t) + amount)
                val keep = dateOf(t).toDouble()
                val days = daysInMonth(moved)
                val day = if (days.isNaN()) Double.NaN else if (keep < days) keep else days
                return setDate(moved, day)
            }
            "d" -> return if (t.isNaN()) Double.NaN else setDate(t, dateOf(t) + jsRound(amount))
            "w" -> return if (t.isNaN()) Double.NaN else setDate(t, dateOf(t) + jsRound(7.0 * amount))
        }
        val step = when (unit) {
            "m" -> MS_PER_MINUTE
            "h" -> MS_PER_HOUR
            "s" -> MS_PER_SECOND
            else -> 1.0
        }
        return timeClip(t + amount * step)
    }

    /** `dayjs(t).startOf('day')`. */
    fun startOfDay(t: Double): Double = if (t.isNaN()) Double.NaN else dayOf(t) * MS_PER_DAY

    /** `dayjs(t).endOf('day')`: 23:59:59.999 that day. */
    fun endOfDay(t: Double): Double = if (t.isNaN()) Double.NaN else dayOf(t) * MS_PER_DAY + (MS_PER_DAY - 1.0)

    // ---- dayjs's format, with the advanced format and ISO week plugins ----

    /** `String(v).padStart(n, '0')`, as dayjs's `padStart`. */
    private fun pad(v: Int, n: Int): String {
        val s = v.toString()
        if (s.length >= n) return s
        val b = StringBuilder()
        for (i in s.length until n) b.append('0')
        return b.append(s).toString()
    }

    private fun ordinal(n: Int): String {
        val s = arrayOf("th", "st", "nd", "rd")
        val v = n % 100
        val a = (v - 20) % 10
        val suffix = if (a in 0..3) s[a] else if (v in 0..3) s[v] else s[0]
        return n.toString() + suffix
    }

    /** ISO weekday: 1 for Monday to 7 for Sunday. */
    fun isoWeekday(t: Double): Int {
        val w = weekday(t)
        return if (w == 0) 7 else w
    }

    private fun isoWeekThursday(t: Double): Double = add(t, (4 - isoWeekday(t)).toDouble(), "d")

    /** dayjs's `isoWeek()`, counted from the first Thursday of the ISO year (as `new Date(year, 0, 1)` reads the year). */
    private fun isoWeek(t: Double): Int {
        val thursday = isoWeekThursday(t)
        val yearStart = date(year(thursday).toDouble(), 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        var addDays = 4 - isoWeekday(yearStart)
        if (isoWeekday(yearStart) > 4) addDays += 7
        val first = add(yearStart, addDays.toDouble(), "d")
        val weeks = (thursday - first) / (7.0 * MS_PER_DAY)
        return trunc(weeks).toInt() + 1
    }

    /** The longest `[…]` at [i] whose inside has no `[` (`\[[^[]*\]`), or -1. */
    private fun bracketEnd(s: String, i: Int): Int {
        if (i >= s.length || s[i] != '[') return -1
        var last = -1
        var k = i + 1
        while (k < s.length && s[k] != '[') {
            if (s[k] == ']') last = k
            k++
        }
        return if (last < 0) -1 else last + 1
    }

    /** For each index of [s] (and its length), where the first `]` at or after it is ([s]'s length for none): one pass, so no bracket is scanned for twice. */
    private fun closes(s: String): IntArray {
        val out = IntArray(s.length + 1)
        out[s.length] = s.length
        var i = s.length - 1
        while (i >= 0) {
            out[i] = if (s[i] == ']') i else out[i + 1]
            i--
        }
        return out
    }

    /** `\[([^\]]+)]` at [i]: the end, or -1. [close] is [closes] of [s]. */
    private fun formatBracketEnd(s: String, i: Int, close: IntArray): Int {
        if (i >= s.length || s[i] != '[') return -1
        val k = close[i + 1]
        if (k >= s.length || k == i + 1) return -1
        return k + 1
    }

    private fun run(s: String, i: Int, c: Char, most: Int): Int {
        var k = i
        while (k < s.length && k - i < most && s[k] == c) k++
        return k - i
    }

    private fun startsAt(s: String, i: Int, w: String): Boolean = s.regionMatches(i, w, 0, w.length)

    /**
     * `dayjs(t).format(template)`: "Invalid Date" for NaN. Throws [GanttDateError] where dayjs does,
     * for a week or zone name token (`w`, `ww`, `wo`, `gggg`, `z`, `zzz`), whose plugins Mermaid does
     * not load. The zone is always `+00:00`. [Format] holds a template worked out for many times.
     */
    fun format(t: Double, template: String): String {
        if (t.isNaN()) return "Invalid Date"
        return Format(template).format(t)
    }

    /**
     * dayjs's `format(template)` worked out once, to format many times with it (the excluded-day walk
     * formats every day it walks): the advanced pass's text and fields, and, when that text does not
     * depend on the time (no `Q`, `W`, `GGGG`, `Do`, `X`, `x` or `k` outside brackets), the core
     * pass's too. Which part of the template each pass reads as a token or a bracket depends only on
     * the template, so the parts are the same for every time.
     */
    class Format(template: String) {
        /** A piece of the output: [text] as it is, or [field] written [count] wide. */
        private class Part(val text: String?, val field: Char, val count: Int)

        /** What dayjs throws for every time but NaN (a week or zone name token), or null. */
        val error: String?

        /** The advanced pass's parts, when one is a field; null when its text is the same for every time. */
        private val advanced: List<Part>?

        /** The core pass's parts over the advanced pass's text, when that is the same for every time. */
        private val core: List<Part>?

        /** The fewest UTF-16 units [format] writes for a time (0 when not worked out). */
        val minLength: Int

        init {
            val str = if (template.isEmpty()) "YYYY-MM-DDTHH:mm:ssZ" else template
            // The advanced format pass: /\[([^\]]+)]|Q|wo|ww|w|WW|W|zzz|z|gggg|GGGG|Do|X|x|k{1,2}|S/g.
            val parts = ArrayList<Part>()
            val lit = StringBuilder()
            var thrown: String? = null
            var fields = false
            val close = closes(str)
            var i = 0
            while (i < str.length) {
                val b = formatBracketEnd(str, i, close)
                if (b >= 0) {
                    lit.append(str, i, b)
                    i = b
                    continue
                }
                val c = str[i]
                var field = ' '
                var count = 1
                when {
                    c == 'Q' -> field = 'Q'
                    startsAt(str, i, "wo") || c == 'w' || startsAt(str, i, "zzz") || c == 'z' || startsAt(str, i, "gggg") -> {
                        thrown = "dayjs cannot format '$c' without its week or time zone plugin"
                        break
                    }
                    startsAt(str, i, "WW") -> { field = 'W'; count = 2 }
                    c == 'W' -> field = 'W'
                    startsAt(str, i, "GGGG") -> { field = 'G'; count = 4 }
                    startsAt(str, i, "Do") -> { field = 'O'; count = 2 }
                    c == 'X' -> field = 'X'
                    c == 'x' -> field = 'x'
                    c == 'k' -> { field = 'k'; count = run(str, i, 'k', 2) }
                    else -> lit.append(c)
                }
                if (field == ' ') {
                    i++
                    continue
                }
                if (lit.isNotEmpty()) parts.add(Part(lit.toString(), ' ', 0))
                lit.setLength(0)
                parts.add(Part(null, field, count))
                fields = true
                // `WW`, `GGGG` and `Do` take their letters; `k` its run; the rest one.
                i += if (field == 'W' || field == 'k') count else if (field == 'G') 4 else if (field == 'O') 2 else 1
            }
            if (lit.isNotEmpty()) parts.add(Part(lit.toString(), ' ', 0))
            error = thrown
            if (thrown != null || fields) {
                advanced = if (thrown != null) null else parts
                core = null
                minLength = 0
            } else {
                advanced = null
                val constant = if (parts.isEmpty()) "" else parts[0].text ?: ""
                val c = corePass(constant)
                core = c
                var least = 0
                for (p in c) least += p.text?.length ?: 1
                minLength = least
            }
        }

        /** `dayjs(t).format(template)`: "Invalid Date" for NaN; throws [GanttDateError] where dayjs does. */
        fun format(t: Double): String {
            if (t.isNaN()) return "Invalid Date"
            error?.let { throw GanttDateError(it) }
            core?.let { return write(it, t) }
            val a = StringBuilder()
            for (p in advanced.orEmpty()) {
                val text = p.text
                if (text != null) {
                    a.append(text)
                    continue
                }
                when (p.field) {
                    'Q' -> a.append((month(t) + 3) / 3)
                    'W' -> if (p.count == 2) a.append(pad(isoWeek(t), 2)) else a.append(isoWeek(t))
                    'G' -> a.append(year(isoWeekThursday(t)))
                    'O' -> a.append('[').append(ordinal(dateOf(t))).append(']')
                    'X' -> a.append(JsNumber.string(floor(t / 1000.0)))
                    'x' -> a.append(JsNumber.string(t))
                    else -> {
                        val h = hours(t)
                        a.append(pad(if (h == 0) 24 else h, p.count))
                    }
                }
            }
            return write(corePass(a.toString()), t)
        }

        private companion object {
            /** The core pass's parts over [s]: /\[([^\]]+)]|YYYY|YY|M{1,4}|D{1,2}|d{1,4}|H{1,2}|h{1,2}|a|A|m{1,2}|s{1,2}|Z{1,2}|SSS/g. */
            fun corePass(s: String): List<Part> {
                val parts = ArrayList<Part>()
                val lit = StringBuilder()
                val close = closes(s)
                var i = 0
                while (i < s.length) {
                    val b = formatBracketEnd(s, i, close)
                    if (b >= 0) {
                        lit.append(s, i + 1, b - 1)
                        i = b
                        continue
                    }
                    val c = s[i]
                    val count = when (c) {
                        'Y' -> if (startsAt(s, i, "YYYY")) 4 else if (startsAt(s, i, "YY")) 2 else 0
                        'M' -> run(s, i, 'M', 4)
                        'D', 'H', 'h', 'm', 's', 'Z' -> run(s, i, c, 2)
                        'd' -> run(s, i, 'd', 4)
                        'a', 'A' -> 1
                        'S' -> if (startsAt(s, i, "SSS")) 3 else 0
                        else -> 0
                    }
                    if (count == 0) {
                        lit.append(c)
                        i++
                        continue
                    }
                    if (lit.isNotEmpty()) parts.add(Part(lit.toString(), ' ', 0))
                    lit.setLength(0)
                    parts.add(Part(null, c, count))
                    i += count
                }
                if (lit.isNotEmpty()) parts.add(Part(lit.toString(), ' ', 0))
                return parts
            }

            /** The core pass's [parts] written for [t]. */
            fun write(parts: List<Part>, t: Double): String {
                if (parts.size == 1) parts[0].text?.let { return it }
                val out = StringBuilder()
                val y = year(t)
                val mo = month(t)
                val d = dateOf(t)
                val w = weekday(t)
                val h = hours(t)
                val mi = minutes(t)
                val se = seconds(t)
                val ms = milliseconds(t)
                for (p in parts) {
                    val text = p.text
                    if (text != null) {
                        out.append(text)
                        continue
                    }
                    val n = p.count
                    when (p.field) {
                        'Y' -> if (n == 4) out.append(pad(y, 4)) else {
                            val ys = y.toString()
                            out.append(if (ys.length > 2) ys.substring(ys.length - 2) else ys)
                        }
                        'M' -> out.append(
                            when (n) {
                                1 -> (mo + 1).toString()
                                2 -> pad(mo + 1, 2)
                                3 -> MONTHS[mo].substring(0, 3)
                                else -> MONTHS[mo]
                            },
                        )
                        'D' -> out.append(if (n == 1) d.toString() else pad(d, 2))
                        'd' -> out.append(
                            when (n) {
                                1 -> w.toString()
                                2 -> WEEKDAYS[w].substring(0, 2)
                                3 -> WEEKDAYS[w].substring(0, 3)
                                else -> WEEKDAYS[w]
                            },
                        )
                        'H' -> out.append(if (n == 1) h.toString() else pad(h, 2))
                        'h' -> {
                            val h12 = if (h % 12 == 0) 12 else h % 12
                            out.append(if (n == 1) h12.toString() else pad(h12, 2))
                        }
                        'a' -> out.append(if (h < 12) "am" else "pm")
                        'A' -> out.append(if (h < 12) "AM" else "PM")
                        'm' -> out.append(if (n == 1) mi.toString() else pad(mi, 2))
                        's' -> out.append(if (n == 1) se.toString() else pad(se, 2))
                        'Z' -> out.append(if (n == 1) "+00:00" else "+0000")
                        else -> out.append(pad(ms, 3))
                    }
                }
                return out.toString()
            }
        }
    }

    /** `dayjs(t).format('YYYY-MM-DD')`. */
    fun isoDate(t: Double): String = if (t.isNaN()) "Invalid Date" else pad(year(t), 4) + "-" + pad(month(t) + 1, 2) + "-" + pad(dateOf(t), 2)

    // ---- dayjs's custom parse format ----

    private const val R_DIGIT1 = 0
    private const val R_DIGIT2 = 1
    private const val R_DIGIT3 = 2
    private const val R_DIGIT4 = 3
    private const val R_DIGIT1TO2 = 4
    private const val R_SIGNED = 5
    private const val R_OFFSET = 6
    private const val R_WORD = 7

    /** One parse step: a literal, or a token with its pattern. */
    private class Step(val literal: String?, val token: String, val pattern: Int)

    private fun tokenPattern(token: String): Int = when (token) {
        "A", "a", "Do", "MMM", "MMMM" -> R_WORD
        "Q", "S" -> R_DIGIT1
        "SS", "DD", "ww", "MM", "YY" -> R_DIGIT2
        "SSS" -> R_DIGIT3
        "YYYY" -> R_DIGIT4
        "s", "ss", "m", "mm", "H", "h", "HH", "hh", "D", "w", "M" -> R_DIGIT1TO2
        "Y" -> R_SIGNED
        "Z", "ZZ" -> R_OFFSET
        else -> -1
    }

    private fun isSeparator(c: Char): Boolean = c == '-' || c == '_' || c == ':' || c == '/' || c == '.' || c == ',' || c == '(' || c == ')' || CharClasses.isJsSpace(c)

    /**
     * The format's tokens, as `format.match(formattingTokens)` gives them, or null when dayjs fails on
     * it: no token at all, or a localized token (`L`, `l`) outside brackets, which the English locale
     * cannot expand.
     */
    private fun compile(template: String): List<Step>? {
        // The localized format expansion (`u`) fails on `LTS?|l{1,4}|L{1,4}` outside `[…]`.
        val close = closes(template)
        var i = 0
        while (i < template.length) {
            if (template[i] == '[') {
                val k = close[i + 1]
                if (k < template.length && k > i + 1) {
                    i = k + 1
                    continue
                }
            }
            if (template[i] == 'L' || template[i] == 'l') return null
            i++
        }
        val steps = ArrayList<Step>()
        i = 0
        val n = template.length
        while (i < n) {
            val b = bracketEnd(template, i)
            if (b >= 0) {
                var lit = template.substring(i, b)
                if (lit.startsWith("[")) lit = lit.substring(1)
                if (lit.endsWith("]")) lit = lit.substring(0, lit.length - 1)
                steps.add(Step(lit, "", -1))
                i = b
                continue
            }
            if (isSeparator(template[i])) {
                var k = i
                while (k < n && isSeparator(template[k])) k++
                steps.add(Step(template.substring(i, k), "", -1))
                i = k
                continue
            }
            val token = tokenAt(template, i)
            if (token == null) {
                i++
                continue
            }
            val p = tokenPattern(token)
            if (p < 0) steps.add(Step(token, "", -1)) else steps.add(Step(null, token, p))
            i += token.length
        }
        return if (steps.isEmpty()) null else steps
    }

    /** The token of `A|a|Q|YYYY|YY?|ww?|MM?M?M?|Do|DD?|hh?|HH?|mm?|ss?|S{1,3}|z|ZZ?` at [i], or null. */
    private fun tokenAt(s: String, i: Int): String? {
        val c = s[i]
        return when (c) {
            'A', 'a', 'Q', 'z' -> c.toString()
            'Y' -> if (startsAt(s, i, "YYYY")) "YYYY" else if (startsAt(s, i, "YY")) "YY" else "Y"
            'w' -> if (startsAt(s, i, "ww")) "ww" else "w"
            'M' -> "M".repeat(run(s, i, 'M', 4))
            'D' -> if (startsAt(s, i, "Do")) "Do" else if (startsAt(s, i, "DD")) "DD" else "D"
            'h' -> "h".repeat(run(s, i, 'h', 2))
            'H' -> "H".repeat(run(s, i, 'H', 2))
            'm' -> "m".repeat(run(s, i, 'm', 2))
            's' -> "s".repeat(run(s, i, 's', 2))
            'S' -> "S".repeat(run(s, i, 'S', 3))
            'Z' -> "Z".repeat(run(s, i, 'Z', 2))
            else -> null
        }
    }

    private fun isAsciiDigit(c: Char): Boolean = c in '0'..'9'

    /** The first match of [pattern] in [s], as [start, end], or null (JavaScript's unanchored `exec`). */
    private fun find(s: String, pattern: Int): IntArray? {
        val n = s.length
        var i = 0
        while (i < n) {
            val e = matchAt(s, i, pattern)
            if (e >= 0) return intArrayOf(i, e)
            if (pattern == R_WORD) {
                // Every offset in the digit run from here fails as this one did (the run ends at the same
                // place): go past it, so a long run is read once.
                var k = i
                while (k < n && isAsciiDigit(s[k])) k++
                i = if (k > i) k else i + 1
            } else {
                i++
            }
        }
        return null
    }

    private fun matchAt(s: String, i: Int, pattern: Int): Int {
        val n = s.length
        fun digits(count: Int): Int {
            for (k in 0 until count) if (i + k >= n || !isAsciiDigit(s[i + k])) return -1
            return i + count
        }
        return when (pattern) {
            R_DIGIT1 -> digits(1)
            R_DIGIT2 -> digits(2)
            R_DIGIT3 -> digits(3)
            R_DIGIT4 -> digits(4)
            R_DIGIT1TO2 -> if (digits(1) < 0) -1 else if (i + 1 < n && isAsciiDigit(s[i + 1])) i + 2 else i + 1
            R_SIGNED -> {
                var k = i
                if (k < n && (s[k] == '+' || s[k] == '-') && k + 1 < n && isAsciiDigit(s[k + 1])) k++
                if (k >= n || !isAsciiDigit(s[k])) return -1
                while (k < n && isAsciiDigit(s[k])) k++
                k
            }
            R_OFFSET -> {
                if ((s[i] == '+' || s[i] == '-') && i + 2 < n && isAsciiDigit(s[i + 1]) && isAsciiDigit(s[i + 2])) {
                    var k = i + 3
                    if (k < n && s[k] == ':') k++
                    if (k + 1 < n && isAsciiDigit(s[k]) && isAsciiDigit(s[k + 1])) k += 2
                    k
                } else if (s[i] == 'Z') {
                    i + 1
                } else {
                    -1
                }
            }
            else -> {
                // \d*[^-_:/,()\s\d]+
                var k = i
                while (k < n && isAsciiDigit(s[k])) k++
                if (k >= n || isWordStop(s[k])) return -1
                while (k < n && !isWordStop(s[k])) k++
                k
            }
        }
    }

    private fun isWordStop(c: Char): Boolean =
        c == '-' || c == '_' || c == ':' || c == '/' || c == ',' || c == '(' || c == ')' || CharClasses.isJsSpace(c) || isAsciiDigit(c)

    private fun digitsValue(s: String): Double {
        var v = 0.0
        for (c in s) v = v * 10.0 + (c - '0')
        return v
    }

    /** dayjs's `+input` for a matched string: the signed decimal digits it holds. */
    private fun numberOf(s: String): Double {
        if (s.startsWith("+")) return digitsValue(s.substring(1))
        if (s.startsWith("-")) return -digitsValue(s.substring(1))
        return digitsValue(s)
    }

    /**
     * `dayjs(input, template, true)`: the time, or NaN when dayjs's strict parse fails. [now] fills
     * the fields the format leaves out (today's date, this year), as dayjs reads the clock. Throws
     * [GanttDateError] where dayjs throws. [Parser] holds a template worked out for many inputs.
     */
    fun parseStrict(input: String, template: String, now: Double): Double = Parser(template).parseStrict(input, now)

    /**
     * The first index of [v] in [s], or -1: `indexOf`, but linear in [s] for a long [v] (Knuth, Morris
     * and Pratt), where a plain search can take |s| × |v|.
     */
    private fun firstIndexOf(s: String, v: String): Int {
        val m = v.length
        if (m <= 16) return s.indexOf(v)
        val fail = IntArray(m)
        var k = 0
        for (q in 1 until m) {
            while (k > 0 && v[q] != v[k]) k = fail[k - 1]
            if (v[q] == v[k]) k++
            fail[q] = k
        }
        k = 0
        for (i in s.indices) {
            while (k > 0 && s[i] != v[k]) k = fail[k - 1]
            if (s[i] == v[k]) k++
            if (k == m) return i - m + 1
        }
        return -1
    }

    /**
     * dayjs's strict parse with one template, worked out once to parse many dates with it (a schedule
     * parses each task's dates in each of up to eleven passes): its steps and its [Format]. Each parse
     * charges [work] as it goes: a unit, the input's text, a sixteenth of a unit a step and the text left
     * at each token (dayjs copies and searches it), and the strict check's format and compare. A parse
     * cut short once [work] says stop gives NaN.
     */
    class Parser(private val template: String, private val work: GanttWork = GanttWork(null)) {
        private val timestamp = template == "x" || template == "X"
        private val steps = if (timestamp) null else compile(template)
        private val format = Format(template)

        /** [GanttDates.parseStrict] with this template. */
        fun parseStrict(input: String, now: Double): Double {
            val t = parseLoose(input, now)
            if (t.isNaN()) return Double.NaN
            if (!work.charge(0L, template.length.toLong() + input.length.toLong())) return Double.NaN
            return if (format.format(t) == input) t else Double.NaN
        }

        private fun parseLoose(input: String, now: Double): Double {
            if (!work.charge(1L, input.length.toLong())) return Double.NaN
            if (timestamp) {
                val n = jsToNumber(input)
                return timeClip((if (template == "X") 1000.0 else 1.0) * n)
            }
            val compiled = steps ?: return Double.NaN
            var rest = input
            var start = 0
            var year = Double.NaN
            var month = Double.NaN
            var day = Double.NaN
            var dayGiven = false
            var hours = Double.NaN
            var minutes = Double.NaN
            var seconds = Double.NaN
            var millis = Double.NaN
            var offset = Double.NaN
            var week = Double.NaN
            var afternoon = 0 // 0 unset, 1 am, 2 pm
            for (step in compiled) {
                val lit = step.literal
                if (!work.charge(0L, 1L + (if (lit == null) rest.length.toLong() else 0L))) return Double.NaN
                if (lit != null) {
                    start += lit.length
                    continue
                }
                val part = if (start <= rest.length) rest.substring(start) else ""
                val m = find(part, step.pattern) ?: return Double.NaN
                val value = part.substring(m[0], m[1])
                when (step.token) {
                    "A" -> afternoon = if (value == "PM") 2 else 1
                    "a" -> afternoon = if (value == "pm") 2 else 1
                    "Q" -> month = (numberOf(value) - 1.0) * 3.0 + 1.0
                    "S" -> millis = numberOf(value) * 100.0
                    "SS" -> millis = numberOf(value) * 10.0
                    "SSS" -> millis = numberOf(value)
                    "s", "ss" -> seconds = numberOf(value)
                    "m", "mm" -> minutes = numberOf(value)
                    "H", "h", "HH", "hh" -> hours = numberOf(value)
                    "D", "DD" -> day = numberOf(value)
                    "Do" -> {
                        var k = 0
                        while (k < value.length && !isAsciiDigit(value[k])) k++
                        if (k >= value.length) return Double.NaN
                        var e = k
                        while (e < value.length && isAsciiDigit(value[e])) e++
                        // dayjs keeps the digits as text here, so even "0" counts as a day given.
                        day = digitsValue(value.substring(k, e))
                        dayGiven = true
                        for (o in 1..31) if (ordinal(o) == value) day = o.toDouble()
                    }
                    "w", "ww" -> week = numberOf(value)
                    "M", "MM" -> month = numberOf(value)
                    "MMM", "MMMM" -> {
                        var index = 0
                        for (k in MONTHS.indices) {
                            val name = if (step.token == "MMM") MONTHS[k].substring(0, 3) else MONTHS[k]
                            if (name == value) {
                                index = k + 1
                                break
                            }
                        }
                        if (index < 1) return Double.NaN
                        month = (if (index % 12 == 0) index else index % 12).toDouble()
                    }
                    "Y", "YYYY" -> year = numberOf(value)
                    "YY" -> {
                        val v = numberOf(value)
                        year = v + (if (v > 68.0) 1900.0 else 2000.0)
                    }
                    "Z", "ZZ" -> offset = offsetOf(value)
                }
                // dayjs drops the first occurrence of the matched text, wherever it is, and does not move `start`.
                val at = firstIndexOf(rest, value)
                if (at >= 0) rest = rest.substring(0, at) + rest.substring(at + value.length)
            }
            if (afternoon != 0 && !hours.isNaN()) {
                if (afternoon == 2) {
                    if (hours < 12.0) hours += 12.0
                } else if (hours == 12.0) {
                    hours = 0.0
                }
            }
            val truthyYear = !year.isNaN() && year != 0.0
            val truthyMonth = !month.isNaN() && month != 0.0
            val d = if (dayGiven || (!day.isNaN() && day != 0.0)) day else if (!truthyYear && !truthyMonth) dateOf(now).toDouble() else 1.0
            val y = if (truthyYear) year else year(now).toDouble()
            var mo = 0.0
            if (!(truthyYear && !truthyMonth)) mo = if (!month.isNaN() && month > 0.0) month - 1.0 else month(now).toDouble()
            val h = if (hours.isNaN()) 0.0 else hours
            val mi = if (minutes.isNaN()) 0.0 else minutes
            val s = if (seconds.isNaN()) 0.0 else seconds
            val ms = if (millis.isNaN()) 0.0 else millis
            if (!offset.isNaN()) return date(y, mo, d, h, mi, s, ms + offset * 60.0 * 1000.0)
            // Applying a week number needs a plugin Mermaid does not load: dayjs gives Invalid Date.
            if (!week.isNaN() && week != 0.0) return Double.NaN
            return date(y, mo, d, h, mi, s, ms)
        }
    }

    /** dayjs's `offsetFromString`: minutes to add to reach UTC (`input.match(/([+-]|\d\d)/g)`). */
    private fun offsetOf(s: String): Double {
        if (s == "Z") return 0.0
        val parts = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            if (s[i] == '+' || s[i] == '-') {
                parts.add(s.substring(i, i + 1))
                i++
            } else if (i + 1 < s.length && isAsciiDigit(s[i]) && isAsciiDigit(s[i + 1])) {
                parts.add(s.substring(i, i + 2))
                i += 2
            } else {
                i++
            }
        }
        val hh = if (parts.size > 1) digitsValue(parts[1]) else 0.0
        val mm = if (parts.size > 2) digitsValue(parts[2]) else 0.0
        val minutes = hh * 60.0 + mm
        if (minutes == 0.0) return 0.0
        return if (parts[0] == "+") -minutes else minutes
    }

    // ---- JavaScript's ToNumber on a string ----

    /** `Number(s)`: white space trimmed, empty is 0, decimal literals, `Infinity`, and `0x`, `0o`, `0b` integers. */
    fun jsToNumber(s0: String): Double {
        var a = 0
        var b = s0.length
        while (a < b && CharClasses.isJsSpace(s0[a])) a++
        while (b > a && CharClasses.isJsSpace(s0[b - 1])) b--
        if (a == b) return 0.0
        val s = s0.substring(a, b)
        if (s.length > 2 && s[0] == '0') {
            val radix = when (s[1]) {
                'x', 'X' -> 16
                'o', 'O' -> 8
                'b', 'B' -> 2
                else -> 0
            }
            if (radix != 0) {
                var v = 0.0
                for (k in 2 until s.length) {
                    val d = digitIn(s[k], radix)
                    if (d < 0) return Double.NaN
                    v = v * radix + d
                }
                return v
            }
        }
        var k = 0
        var negative = false
        if (s[k] == '+' || s[k] == '-') {
            negative = s[k] == '-'
            k++
        }
        if (s.regionMatches(k, "Infinity", 0, 8) && k + 8 == s.length) return if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        val intStart = k
        while (k < s.length && isAsciiDigit(s[k])) k++
        val intPart = s.substring(intStart, k)
        var fracPart = ""
        if (k < s.length && s[k] == '.') {
            k++
            val f = k
            while (k < s.length && isAsciiDigit(s[k])) k++
            fracPart = s.substring(f, k)
        }
        if (intPart.isEmpty() && fracPart.isEmpty()) return Double.NaN
        var exponent = ""
        if (k < s.length && (s[k] == 'e' || s[k] == 'E')) {
            var j = k + 1
            if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
            val expDigits = j
            while (j < s.length && isAsciiDigit(s[j])) j++
            if (j == expDigits) return Double.NaN
            exponent = "e" + s.substring(k + 1, j)
            k = j
        }
        if (k != s.length) return Double.NaN
        // A canonical decimal literal, which both platforms' correctly rounded parsers read the same.
        val v = ((if (intPart.isEmpty()) "0" else intPart) + "." + (if (fracPart.isEmpty()) "0" else fracPart) + exponent).toDouble()
        return if (negative) -v else v
    }

    private fun digitIn(c: Char, radix: Int): Int {
        val d = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'z' -> c - 'a' + 10
            in 'A'..'Z' -> c - 'A' + 10
            else -> -1
        }
        return if (d in 0 until radix) d else -1
    }

    // ---- V8's Date.parse ----

    private const val NONE = Int.MAX_VALUE

    private const val T_END = 0
    private const val T_NUMBER = 1
    private const val T_SYMBOL = 2
    private const val T_WHITE = 3
    private const val T_KEYWORD = 4
    private const val T_UNKNOWN = 5
    private const val T_INVALID = 6

    private const val K_INVALID = 0
    private const val K_MONTH = 1
    private const val K_AM_PM = 2
    private const val K_ZONE = 3
    private const val K_TIME_SEPARATOR = 4

    private class Token(val tag: Int, val value: Int, val length: Int, val keyword: Int = K_INVALID) {
        fun isNumber(length: Int = -1): Boolean = tag == T_NUMBER && (length < 0 || this.length == length)

        fun isSymbol(c: Char): Boolean = tag == T_SYMBOL && value == c.code

        fun isSign(): Boolean = tag == T_SYMBOL && (value == '+'.code || value == '-'.code)

        fun isKeywordZ(): Boolean = tag == T_KEYWORD && keyword == K_ZONE && length == 1 && value == 0
    }

    private val KEYWORDS = arrayOf(
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
        "am\u0000", "pm\u0000", "ut\u0000", "utc", "z\u0000\u0000", "gmt", "cdt", "cst", "edt", "est", "mdt", "mst", "pdt", "pst",
        "t\u0000\u0000",
    )
    private val KEYWORD_TYPES = intArrayOf(
        K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH, K_MONTH,
        K_AM_PM, K_AM_PM, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE, K_ZONE,
        K_TIME_SEPARATOR,
    )
    private val KEYWORD_VALUES = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 0, 12, 0, 0, 0, 0, -5, -6, -4, -5, -6, -7, -7, -8, 0)

    /** V8's DateStringTokenizer, with one token of lookahead. */
    private class Scanner(val s: String) {
        var pos = 0
        var next: Token = scan()

        private fun ch(): Int = if (pos < s.length) s[pos].code else 0

        fun take(): Token {
            val t = next
            next = scan()
            return t
        }

        fun skipSymbol(c: Char): Boolean {
            if (next.isSymbol(c)) {
                take()
                return true
            }
            return false
        }

        private fun scan(): Token {
            val pre = pos
            if (pos >= s.length) return Token(T_END, 0, 0)
            val c = s[pos]
            if (c in '0'..'9') {
                var n = 0
                var i = 0
                while (pos < s.length && s[pos] == '0') pos++
                while (pos < s.length && s[pos] in '0'..'9') {
                    if (i < 9) n = n * 10 + (s[pos] - '0')
                    i++
                    pos++
                }
                return Token(T_NUMBER, n, pos - pre)
            }
            if (c == ':' || c == '-' || c == '+' || c == '.' || c == ')') {
                pos++
                return Token(T_SYMBOL, c.code, 1)
            }
            if (c.code >= 'A'.code && !CharClasses.isJsSpace(c)) {
                val prefix = IntArray(3)
                var len = 0
                while (pos < s.length && s[pos].code >= 'A'.code && !CharClasses.isJsSpace(s[pos])) {
                    if (len < 3) prefix[len] = s[pos].code or 0x20
                    len++
                    pos++
                }
                var index = 0
                while (index < KEYWORDS.size) {
                    val k = KEYWORDS[index]
                    if (prefix[0] == k[0].code && prefix[1] == k[1].code && prefix[2] == k[2].code &&
                        (len <= 3 || KEYWORD_TYPES[index] == K_MONTH)
                    ) {
                        break
                    }
                    index++
                }
                if (index == KEYWORDS.size) return Token(T_KEYWORD, 0, len, K_INVALID)
                return Token(T_KEYWORD, KEYWORD_VALUES[index], len, KEYWORD_TYPES[index])
            }
            if (CharClasses.isJsSpace(c)) {
                while (pos < s.length && CharClasses.isJsSpace(s[pos])) pos++
                return Token(T_WHITE, 0, pos - pre)
            }
            if (c == '(') {
                var balance = 0
                do {
                    if (ch() == ')'.code) balance-- else if (ch() == '('.code) balance++
                    pos++
                } while (balance > 0 && ch() != 0)
                return Token(T_UNKNOWN, 0, pos - pre)
            }
            pos++
            return Token(T_UNKNOWN, 0, 1)
        }
    }

    private fun between(x: Int, lo: Int, hi: Int): Boolean = x in lo..hi

    private class DayParts {
        val comp = IntArray(3)
        var index = 0
        var namedMonth = NONE
        var iso = false

        fun add(n: Int): Boolean {
            if (index < 3) {
                comp[index++] = n
                return true
            }
            return false
        }
    }

    private class TimeParts {
        val comp = IntArray(4)
        var index = 0
        var hourOffset = NONE

        fun isEmpty(): Boolean = index == 0

        fun isExpecting(n: Int): Boolean =
            (index == 1 && n in 0..59) || (index == 2 && n in 0..59) || (index == 3 && n in 0..999)

        fun add(n: Int): Boolean {
            if (index < 4) {
                comp[index++] = n
                return true
            }
            return false
        }

        fun addFinal(n: Int): Boolean {
            if (!add(n)) return false
            while (index < 4) comp[index++] = 0
            return true
        }
    }

    private class ZoneParts {
        var sign = NONE
        var hour = NONE
        var minute = NONE

        fun set(offsetHours: Int) {
            sign = if (offsetHours < 0) -1 else 1
            hour = offsetHours * sign
            minute = 0
        }

        fun isExpecting(n: Int): Boolean = hour != NONE && minute == NONE && n in 0..59

        fun isUtc(): Boolean = hour == 0 && minute == 0

        fun isEmpty(): Boolean = hour == NONE
    }

    private fun readMilliseconds(t: Token): Int {
        var number = t.value
        var length = t.length
        if (length == 1) {
            number *= 100
        } else if (length == 2) {
            number *= 10
        } else if (length > 3) {
            if (length > 9) length = 9
            var factor = 1
            do {
                factor *= 10
                length--
            } while (length > 3)
            number /= factor
        }
        return number
    }

    /** V8's ParseES5DateTime: the first token it leaves to the legacy parser, or an end token. */
    private fun parseEs5(sc: Scanner, day: DayParts, time: TimeParts, tz: ZoneParts): Token {
        if (sc.next.isSign()) {
            val signToken = sc.take()
            if (!sc.next.isNumber(6)) return signToken
            val sign = if (signToken.value == '-'.code) -1 else 1
            val year = sc.take().value
            if (sign < 0 && year == 0) return signToken
            day.add(sign * year)
        } else if (sc.next.isNumber(4)) {
            day.add(sc.take().value)
        } else {
            return sc.take()
        }
        if (sc.skipSymbol('-')) {
            if (!sc.next.isNumber(2) || !between(sc.next.value, 1, 12)) return sc.take()
            day.add(sc.take().value)
            if (sc.skipSymbol('-')) {
                if (!sc.next.isNumber(2) || !between(sc.next.value, 1, 31)) return sc.take()
                day.add(sc.take().value)
            }
        }
        if (!(sc.next.tag == T_KEYWORD && sc.next.keyword == K_TIME_SEPARATOR)) {
            if (sc.next.tag != T_END) return sc.take()
        } else {
            sc.take()
            if (!sc.next.isNumber(2) || !between(sc.next.value, 0, 24)) return Token(T_INVALID, 0, 0)
            val hourIs24 = sc.next.value == 24
            time.add(sc.take().value)
            if (!sc.skipSymbol(':')) return Token(T_INVALID, 0, 0)
            if (!sc.next.isNumber(2) || !between(sc.next.value, 0, 59) || (hourIs24 && sc.next.value > 0)) return Token(T_INVALID, 0, 0)
            time.add(sc.take().value)
            if (sc.skipSymbol(':')) {
                if (!sc.next.isNumber(2) || !between(sc.next.value, 0, 59) || (hourIs24 && sc.next.value > 0)) return Token(T_INVALID, 0, 0)
                time.add(sc.take().value)
                if (sc.skipSymbol('.')) {
                    if (!sc.next.isNumber() || (hourIs24 && sc.next.value > 0)) return Token(T_INVALID, 0, 0)
                    time.add(readMilliseconds(sc.take()))
                }
            }
            if (sc.next.isKeywordZ()) {
                sc.take()
                tz.set(0)
            } else if (sc.next.isSign()) {
                tz.sign = if (sc.take().value == '+'.code) 1 else -1
                if (sc.next.isNumber(4)) {
                    val hourMin = sc.take().value
                    val hour = hourMin / 100
                    val min = hourMin % 100
                    if (!between(hour, 0, 23) || !between(min, 0, 59)) return Token(T_INVALID, 0, 0)
                    tz.hour = hour
                    tz.minute = min
                } else {
                    if (!sc.next.isNumber(2) || !between(sc.next.value, 0, 23)) return Token(T_INVALID, 0, 0)
                    tz.hour = sc.take().value
                    if (!sc.skipSymbol(':')) return Token(T_INVALID, 0, 0)
                    if (!sc.next.isNumber(2) || !between(sc.next.value, 0, 59)) return Token(T_INVALID, 0, 0)
                    tz.minute = sc.take().value
                }
            }
            if (sc.next.tag != T_END) return Token(T_INVALID, 0, 0)
        }
        if (tz.isEmpty() && time.isEmpty()) tz.set(0)
        day.iso = true
        return Token(T_END, 0, 0)
    }

    /** `new Date(s).getTime()` in V8 with the zone at UTC: NaN when V8 cannot read it. */
    fun jsDateParse(s: String): Double {
        val sc = Scanner(s)
        val day = DayParts()
        val time = TimeParts()
        val tz = ZoneParts()
        var token = parseEs5(sc, day, time, tz)
        if (token.tag == T_INVALID) return Double.NaN
        var hasReadNumber = day.index != 0
        while (token.tag != T_END) {
            if (token.tag == T_NUMBER) {
                hasReadNumber = true
                val n = token.value
                if (sc.skipSymbol(':')) {
                    if (sc.skipSymbol(':')) {
                        if (!time.isEmpty()) return Double.NaN
                        time.add(n)
                        time.add(0)
                    } else {
                        if (!time.add(n)) return Double.NaN
                        if (sc.next.isSymbol('.')) sc.take()
                    }
                } else if (sc.skipSymbol('.') && time.isExpecting(n)) {
                    time.add(n)
                    if (!sc.next.isNumber()) return Double.NaN
                    val value = readMilliseconds(sc.take())
                    if (value < 0) return Double.NaN
                    time.addFinal(value)
                } else if (tz.isExpecting(n)) {
                    tz.minute = n
                } else if (time.isExpecting(n)) {
                    time.addFinal(n)
                    val peek = sc.next
                    if (peek.tag != T_END && peek.tag != T_WHITE && !peek.isKeywordZ() && !peek.isSign()) return Double.NaN
                } else {
                    if (!day.add(n)) return Double.NaN
                    sc.skipSymbol('-')
                }
            } else if (token.tag == T_KEYWORD) {
                if (token.keyword == K_AM_PM && !time.isEmpty()) {
                    time.hourOffset = token.value
                } else if (token.keyword == K_MONTH) {
                    day.namedMonth = token.value
                    sc.skipSymbol('-')
                } else if (token.keyword == K_ZONE && hasReadNumber) {
                    tz.set(token.value)
                } else {
                    if (hasReadNumber) return Double.NaN
                    if (sc.next.isNumber()) return Double.NaN
                }
            } else if (token.isSign() && (tz.isUtc() || !time.isEmpty())) {
                tz.sign = if (token.value == '-'.code) -1 else 1
                var n = 0
                var length = 0
                if (sc.next.isNumber()) {
                    val t = sc.take()
                    length = t.length
                    n = t.value
                }
                hasReadNumber = true
                if (sc.next.isSymbol(':')) {
                    tz.hour = n
                    tz.minute = NONE
                } else if (length == 2 || length == 1) {
                    tz.hour = n
                    tz.minute = 0
                } else if (length == 4 || length == 3) {
                    tz.hour = n / 100
                    tz.minute = n % 100
                } else {
                    return Double.NaN
                }
            } else if ((token.isSign() || token.isSymbol(')')) && hasReadNumber) {
                return Double.NaN
            }
            token = sc.take()
        }
        // DayComposer::Write.
        if (day.index < 1) return Double.NaN
        while (day.index < 3) day.comp[day.index++] = 1
        var year = 0
        val month: Int
        val dayOfMonth: Int
        if (day.namedMonth == NONE) {
            if (day.iso || !between(day.comp[0], 1, 31)) {
                year = day.comp[0]
                month = day.comp[1]
                dayOfMonth = day.comp[2]
            } else {
                month = day.comp[0]
                dayOfMonth = day.comp[1]
                year = day.comp[2]
            }
        } else {
            month = day.namedMonth
            if (!between(day.comp[0], 1, 31)) {
                year = day.comp[0]
                dayOfMonth = day.comp[1]
            } else {
                dayOfMonth = day.comp[0]
                year = day.comp[1]
            }
        }
        if (!day.iso) {
            if (between(year, 0, 49)) year += 2000 else if (between(year, 50, 99)) year += 1900
        }
        if (!between(month, 1, 12) || !between(dayOfMonth, 1, 31)) return Double.NaN
        // TimeComposer::Write.
        while (time.index < 4) time.comp[time.index++] = 0
        var hour = time.comp[0]
        val minute = time.comp[1]
        val second = time.comp[2]
        val milli = time.comp[3]
        if (time.hourOffset != NONE) {
            if (!between(hour, 0, 12)) return Double.NaN
            hour %= 12
            hour += time.hourOffset
        }
        if (!between(hour, 0, 23) || !between(minute, 0, 59) || !between(second, 0, 59) || !between(milli, 0, 999)) {
            if (hour != 24 || minute != 0 || second != 0 || milli != 0) return Double.NaN
        }
        // TimeZoneComposer::Write.
        var offsetSeconds = Double.NaN
        if (tz.sign != NONE) {
            val h = if (tz.hour == NONE) 0L else tz.hour.toLong()
            val m = if (tz.minute == NONE) 0L else tz.minute.toLong()
            val total = h * 3600L + m * 60L
            if (total > 1073741823L || total < 0L) return Double.NaN
            offsetSeconds = (if (tz.sign < 0) -total else total).toDouble()
        }
        val dayNumber = makeDay(year.toDouble(), (month - 1).toDouble(), dayOfMonth.toDouble())
        val timeOfDay = makeTime(hour.toDouble(), minute.toDouble(), second.toDouble(), milli.toDouble())
        var date = makeDate(dayNumber, timeOfDay)
        if (offsetSeconds.isNaN()) {
            if (!(date < MAX_TIME + 864000000.0)) return Double.NaN
        } else {
            date -= offsetSeconds * 1000.0
        }
        return timeClip(date)
    }
}
