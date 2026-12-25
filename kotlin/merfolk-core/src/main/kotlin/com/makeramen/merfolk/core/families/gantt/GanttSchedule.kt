package com.makeramen.merfolk.core

// The scheduling half of Mermaid 12.2.0's ganttDb.js: `getTasks()` (compileTasks, up to eleven
// passes), getStartDate, getEndDate, parseDuration, checkTaskDates, fixTaskDates and isInvalidDate,
// on GanttDates' arithmetic. Internal. Port changes line by line to GanttSchedule.swift.
//
// After obsidianmd/pele@3a2f075, src/diagrams/gantt/db.ts (Copyright (c) 2026 kepano, MIT; Mermaid's
// database is (c) 2015 Knut Sveidqvist, MIT); see THIRD_PARTY_NOTICES.md. merfolk's changes:
// Mermaid's failures kept where Pele chose others (the first task with no start, a task with more
// than three fields, a week token in the date format), invalid dates kept apart from unset ones, the
// work charged to the render's Control ([GanttWork]), and the clock as an input.
//
// A time here is milliseconds ([GanttDates]); NaN is JavaScript's Invalid Date (a Date object, so
// still truthy), and [GanttSchedule.UNSET] is `undefined` (a task not scheduled yet).

/** One task as `getTasks()` leaves it: [start] and [end] may be [GanttSchedule.UNSET] or NaN; [renderEnd] is NaN for none. */
internal class GanttScheduled(
    val start: Double,
    val end: Double,
    val renderEnd: Double,
    val processed: Boolean,
    val manualEndTime: Boolean,
)

/**
 * The tasks scheduled, in source order; or [error], what `getTasks()` throws (Mermaid draws nothing
 * then): `Invalid date:…`, the ten-thousand-day `excludes` failure, or a TypeError ([typeError]) for
 * a first task with no start, a task with more than three fields or a week token in the format.
 */
internal class GanttScheduleResult(val tasks: List<GanttScheduled>, val error: String?, val typeError: Boolean)

/**
 * Charges a [Control] for a Gantt chart's work that no other stage counts (scheduling, the excluded-day
 * walks, the axis, measuring), in proportion to its time: a unit for each step (a task compiled, a date
 * parsed, a day walked, a tick, a text measured) and one for every [TEXT_UNIT] UTF-16 units of text read
 * or written. The units are charged [BATCH] or more at a time, each charge a check, so a work budget or a
 * cancellation stops the work part way; [stopped] once the control says stop, and the loops that charge
 * then end. Without a control (the conformance hooks) nothing stops. Units are deterministic: the same in
 * Kotlin and Swift.
 */
internal class GanttWork(private val control: Control?) {
    private var pending = 0L
    private var text = 0L

    /** True once the control has said stop. */
    var stopped = false
        private set

    /** Adds [units] and [textUnits] UTF-16 units of text; charges once [BATCH] are pending. False once stopped. */
    fun charge(units: Long, textUnits: Long = 0L): Boolean {
        text += textUnits
        pending += units + text / TEXT_UNIT
        text %= TEXT_UNIT
        if (pending >= BATCH) return flush()
        return !stopped
    }

    /** Charges what is pending (a check even when nothing is); false once stopped. */
    fun flush(): Boolean {
        if (stopped) return false
        val units = pending
        pending = 0L
        val c = control
        if (c != null && !c.charge(units)) stopped = true
        return !stopped
    }

    companion object {
        /** Units charged at once, at least: a check every few tens of microseconds of work. */
        const val BATCH = 256L

        /** UTF-16 units of text read or written for one unit. */
        const val TEXT_UNIT = 16L
    }
}

internal class GanttSchedule private constructor(
    private val model: GanttModel,
    private val now: Double,
    private val tolerant: Boolean,
    private val work: GanttWork,
) {
    private val n = model.tasks.size
    private val start = DoubleArray(n) { UNSET }
    private val end = DoubleArray(n) { UNSET }
    private val renderEnd = DoubleArray(n) { Double.NaN }
    private val processed = BooleanArray(n)
    private val manual = BooleanArray(n)
    private val index = HashMap<String, Int>() // lookup only, never iterated
    private val template = MermaidLexing.jsTrim(model.dateFormat)
    private val dayTest = GanttDayTest(model, template)
    private val parser = GanttDates.Parser(template, work)
    private val endParser = GanttDates.Parser("YYYY-MM-DD", work)
    private var walked = 0L

    /** Thrown by the scheduling, as getTasks throws. */
    private class Failure(val text: String, val typeError: Boolean) : RuntimeException(text)

    init {
        for (k in 0 until n) {
            val key = model.tasks[k].id ?: GanttParser.UNDEFINED
            if (key != "__proto__") index[key] = k
        }
    }

    private fun run(): GanttScheduleResult {
        try {
            // Working the date format out: its parse steps, its format, the day test.
            spend(1, template.length.toLong())
            var all = compileTasks()
            var pass = 0
            while (!all && pass < 10) {
                all = compileTasks()
                pass++
            }
        } catch (f: Failure) {
            if (!tolerant) return GanttScheduleResult(emptyList(), f.text, f.typeError)
        } catch (e: GanttDateError) {
            if (!tolerant) return GanttScheduleResult(emptyList(), e.message ?: "TypeError", true)
        }
        val out = ArrayList<GanttScheduled>(n)
        for (k in 0 until n) out.add(GanttScheduled(start[k], end[k], renderEnd[k], processed[k], manual[k]))
        return GanttScheduleResult(out, null, false)
    }

    /** Charges [units] and [textUnits] UTF-16 units of text; stops the schedule once the control says stop. */
    private fun spend(units: Long, textUnits: Long = 0L) {
        if (!work.charge(units, textUnits)) throw Failure(STOPPED, false)
    }

    /** Today at midnight, by the clock given: Mermaid's `new Date()` with `setHours(0, 0, 0, 0)`. */
    private fun today(): Double = GanttDates.startOfDay(now)

    private fun find(id: String): Int = index[id] ?: -1

    private fun compileTasks(): Boolean {
        var all = true
        for (k in 0 until n) {
            compileTask(k)
            all = all && processed[k]
        }
        return all
    }

    private fun compileTask(k: Int) {
        val task = model.tasks[k]
        spend(1, (task.start?.length ?: 0).toLong() + (task.end?.length ?: 0).toLong())
        // `rawTasks[pos].raw.startTime.type` on a task with more than three fields, which has none.
        if (task.fieldCount > 3) {
            if (tolerant) return
            throw Failure("Cannot read properties of undefined (reading 'type')", true)
        }
        val startData = task.start
        if (startData == null) {
            val prev = find(task.previousKey)
            if (prev < 0) {
                // Tolerant: the first task starts today, as Pele has it.
                if (!tolerant) throw Failure("Cannot read properties of undefined (reading 'endTime')", true)
                start[k] = today()
            } else {
                start[k] = end[prev]
            }
        } else {
            val s = getStartDate(startData)
            if (s != UNSET) start[k] = s
        }
        if (start[k] == UNSET) return
        val e = getEndDate(start[k], task.end ?: "")
        end[k] = e
        if (e == UNSET) return
        processed[k] = true
        manual[k] = !endParser.parseStrict(task.end ?: "", now).isNaN()
        if (work.stopped) throw Failure(STOPPED, false)
        checkTaskDates(k)
    }

    /** [str] read with the chart's format, NaN when it is not a date in it; the parser charges its work as it goes. */
    private fun parse(str: String): Double {
        val t = if (!tolerant) {
            parser.parseStrict(str, now)
        } else {
            try {
                parser.parseStrict(str, now)
            } catch (e: GanttDateError) {
                Double.NaN
            }
        }
        if (work.stopped) throw Failure(STOPPED, false)
        return t
    }

    /** `a > b` for JavaScript's Date and undefined: false when either is unset or invalid. */
    private fun after(a: Double, b: Double): Boolean = a != UNSET && b != UNSET && a > b

    /** getStartDate: a timestamp, `after ids`, a date in the format, else JavaScript's date parser. */
    private fun getStartDate(raw: String): Double {
        val str = MermaidLexing.jsTrim(raw)
        if ((template == "x" || template == "X") && str.isNotEmpty() && allDigits(str)) {
            return GanttDates.timeClip(GanttDates.jsToNumber(str))
        }
        val ids = referenceIds(str, "after")
        if (ids != null) {
            var latest = -1
            for (id in ids) {
                val t = find(id)
                if (t < 0) continue
                if (latest < 0 || after(end[t], end[latest])) latest = t
            }
            if (latest >= 0) return end[latest]
            return today()
        }
        val parsed = parse(str)
        if (!parsed.isNaN()) return parsed
        spend(1, str.length.toLong())
        val d = GanttDates.jsDateParse(str)
        val bad = d.isNaN() || GanttDates.year(d) < -10000 || GanttDates.year(d) > 10000
        if (bad) {
            // Tolerant: the task is left unscheduled.
            if (tolerant) return UNSET
            throw Failure("Invalid date:$str", false)
        }
        return d
    }

    /**
     * `/^keyword\s+(?<ids>[\d\w- ]+)/`: the ids (the group split at single spaces, empty ones
     * dropped), or null when [str] does not start so.
     */
    private fun referenceIds(str: String, keyword: String): List<String>? {
        if (!str.startsWith(keyword)) return null
        var k = keyword.length
        if (k >= str.length || !CharClasses.isJsSpace(str[k])) return null
        while (k < str.length && CharClasses.isJsSpace(str[k])) k++
        var groupStart = k
        if (k >= str.length || !isIdChar(str[k])) {
            // `\s+` gives a space back to the group when it took more than one character and its last is a space.
            if (k - 1 > keyword.length && str[k - 1] == ' ') groupStart = k - 1 else return null
        }
        var e = groupStart
        while (e < str.length && isIdChar(str[e])) e++
        val out = ArrayList<String>()
        for (part in str.substring(groupStart, e).split(' ')) if (part.isNotEmpty()) out.add(part)
        return out
    }

    private fun isIdChar(c: Char): Boolean = CharClasses.isWord(c) || c == '-' || c == ' '

    private fun allDigits(s: String): Boolean {
        for (c in s) if (c !in '0'..'9') return false
        return true
    }

    /** parseDuration: `/^(\d+(?:\.\d+)?)([Mdhmswy]|ms)$/` on the trimmed text, or null. */
    private fun duration(str: String): Pair<Double, String>? {
        var k = 0
        while (k < str.length && str[k] in '0'..'9') k++
        if (k == 0) return null
        if (k < str.length && str[k] == '.') {
            val f = k + 1
            var j = f
            while (j < str.length && str[j] in '0'..'9') j++
            if (j > f) k = j
        }
        val unit = str.substring(k)
        if (unit != "ms" && !(unit.length == 1 && "Mdhmswy".indexOf(unit[0]) >= 0)) return null
        return GanttDates.jsToNumber(str.substring(0, k)) to unit
    }

    /** getEndDate: `until ids`, a date in the format (a day later with `inclusiveEndDates`), else a duration from [prevTime]. */
    private fun getEndDate(prevTime: Double, raw: String): Double {
        val str = MermaidLexing.jsTrim(raw)
        val ids = referenceIds(str, "until")
        if (ids != null) {
            var earliest = -1
            for (id in ids) {
                val t = find(id)
                if (t < 0) continue
                if (earliest < 0 || after(start[earliest], start[t])) earliest = t
            }
            if (earliest >= 0) return start[earliest]
            return today()
        }
        val parsed = parse(str)
        if (!parsed.isNaN()) return if (model.inclusiveEndDates) GanttDates.add(parsed, 1.0, "d") else parsed
        // `dayjs(prevTime)`: an unset start cannot get here; an invalid one stays invalid.
        val d = duration(str) ?: return prevTime
        val next = GanttDates.add(prevTime, d.first, d.second)
        return if (next.isNaN()) prevTime else next
    }

    /** checkTaskDates and fixTaskDates: the end moved out by a day for each excluded day the task covers. */
    private fun checkTaskDates(k: Int) {
        if (model.excludes.isEmpty() || manual[k]) return
        var cursor = GanttDates.add(start[k], 1.0, "d")
        var endTime = end[k]
        val maxEnd = GanttDates.add(endTime, 10000.0, "d")
        var invalid = false
        var render = Double.NaN
        var days = 0L
        while (cursor <= endTime) {
            // Mermaid's walk is bounded only by the task's span and its 10,000 days past the end.
            if (days >= TASK_WALK_DAYS || (tolerant && walked >= TOLERANT_WALK_DAYS)) {
                if (tolerant) break
                throw Failure(TOO_MUCH_WORK, false)
            }
            spend(1, dayTest.textPerDay)
            days++
            walked++
            if (!invalid) render = endTime
            invalid = if (tolerant) isInvalidDateTolerant(cursor) else dayTest.isInvalid(cursor)
            if (invalid) {
                endTime = GanttDates.add(endTime, 1.0, "d")
                if (endTime > maxEnd) {
                    if (tolerant) break
                    throw Failure("Failed to find a valid date that was not excluded by `excludes` after 10,000 iterations.", false)
                }
            }
            cursor = GanttDates.add(cursor, 1.0, "d")
        }
        end[k] = endTime
        renderEnd[k] = render
    }

    private fun isInvalidDateTolerant(date: Double): Boolean = try {
        dayTest.isInvalid(date)
    } catch (e: GanttDateError) {
        false
    }

    companion object {
        /** JavaScript's `undefined` for a time: a task not scheduled (yet). Never a real time, which is finite or NaN. */
        const val UNSET = Double.NEGATIVE_INFINITY

        /**
         * The excluded-day walk's bound for one task: 20,000 days, about 55 years. Mermaid's own walk is
         * bounded only by the task's span and its 10,000 days past the end, so a task of millennia takes
         * it seconds. The whole chart's walk is bounded by the work budget instead: each day is charged.
         */
        private const val TASK_WALK_DAYS = 20_000L

        /**
         * The bound when drawing a chart Mermaid cannot schedule (tolerant): the tasks after it are drawn
         * without the days the walk would add.
         */
        private const val TOLERANT_WALK_DAYS = 50_000L

        /** merfolk's own bound was reached ([TASK_WALK_DAYS]): Mermaid may schedule the chart. */
        const val TOO_MUCH_WORK = "The Gantt chart takes too much work to schedule"

        /** Why a schedule ended when its work was stopped (the scene reports the stop instead). */
        private const val STOPPED = "The Gantt chart's schedule was stopped"

        /**
         * `getTasks()` for [model] with the clock at [now] (wall-clock milliseconds). [tolerant] goes on
         * where Mermaid fails, for drawing: a first task with no start starts today, and a task Mermaid
         * cannot schedule (an invalid date, more than three fields) is left unscheduled. The work is
         * charged to [work]; once it says stop, the result is cut short and the caller reports the stop.
         */
        fun schedule(model: GanttModel, now: Double, tolerant: Boolean = false, work: GanttWork = GanttWork(null)): GanttScheduleResult =
            GanttSchedule(model, now, tolerant, work).run()

        /** Mermaid's `isInvalidDate(date, dateFormat, excludes, includes)`, with the chart's weekend; [template] is the trimmed format. */
        fun isInvalidDate(model: GanttModel, template: String, date: Double): Boolean {
            val formatted = GanttDates.format(date, template)
            val dateOnly = GanttDates.isoDate(date)
            if (model.includes.contains(formatted) || model.includes.contains(dateOnly)) return false
            val weekendStart = if (model.weekend == "friday") 5 else 6
            val iso = GanttDates.isoWeekday(date)
            if (model.excludes.contains("weekends") && (iso == weekendStart || iso == weekendStart + 1)) return true
            if (model.excludes.contains(GanttDates.WEEKDAYS[GanttDates.weekday(date)].lowercase())) return true
            return model.excludes.contains(formatted) || model.excludes.contains(dateOnly)
        }
    }
}

/**
 * [GanttSchedule.isInvalidDate] for one chart, for walking many days: its `includes` and `excludes`
 * as sets, the entries that are dates (as `YYYY-MM-DD` prints them) as sets of day numbers, and the
 * weekdays it excludes as flags. With the format `YYYY-MM-DD` the formatted date is the date-only one
 * for every time, so no day is formatted; with any other format each day still is, as Mermaid does
 * (an entry may match a format's text in many ways), and a format dayjs cannot print still throws.
 */
internal class GanttDayTest(private val model: GanttModel, private val template: String) {
    private val includes = HashSet(model.includes) // lookup only, never iterated
    private val excludes = HashSet(model.excludes) // lookup only, never iterated
    private val includeDays = days(model.includes)
    private val excludeDays = days(model.excludes)
    private val weekends = excludes.contains("weekends")
    private val weekendStart = if (model.weekend == "friday") 5 else 6
    private val weekdays = BooleanArray(7) { excludes.contains(GanttDates.WEEKDAYS[it].lowercase()) }
    private val format = GanttDates.Format(template)

    /**
     * Whether each day is formatted: not with `YYYY-MM-DD` (its text is the date-only one), nor with a
     * format whose text is always longer than every entry (it matches none), unless the format throws.
     */
    private val formats = template != "YYYY-MM-DD" && (format.error != null || format.minLength <= longest(model.includes, model.excludes))

    /** The UTF-16 units of text a day's test reads and writes, to charge with the day. */
    val textPerDay: Long = if (formats) template.length.toLong() else 0L

    /** Whether [date] is excluded; throws [GanttDateError] where the format does. */
    fun isInvalid(date: Double): Boolean {
        if (!date.isFinite()) return GanttSchedule.isInvalidDate(model, template, date)
        val day = GanttDates.dayOf(date).toLong()
        val formatted = if (!formats) null else format.format(date)
        if (includeDays.contains(day) || (formatted != null && includes.contains(formatted))) return false
        val iso = GanttDates.isoWeekday(date)
        if (weekends && (iso == weekendStart || iso == weekendStart + 1)) return true
        if (weekdays[GanttDates.weekday(date)]) return true
        return excludeDays.contains(day) || (formatted != null && excludes.contains(formatted))
    }

    private companion object {
        /** The longest entry of [a] and [b], in UTF-16 units. */
        fun longest(a: List<String>, b: List<String>): Int {
            var most = 0
            for (e in a) most = maxOf(most, e.length)
            for (e in b) most = maxOf(most, e.length)
            return most
        }

        /** The day numbers of the [entries] that `YYYY-MM-DD` prints for some day (only those match a date-only text). */
        fun days(entries: List<String>): HashSet<Long> {
            val out = HashSet<Long>() // lookup only, never iterated
            for (e in entries) isoDay(e)?.let { out.add(it) }
            return out
        }

        /** The day [e] is the `YYYY-MM-DD` text of, or null: its year as `padStart(4, '0')` writes one, then `-MM-DD`. */
        fun isoDay(e: String): Long? {
            if (e.length < 7 || e[e.length - 6] != '-' || e[e.length - 3] != '-') return null
            val month = twoDigits(e, e.length - 5) ?: return null
            val date = twoDigits(e, e.length - 2) ?: return null
            var prefix = e.substring(0, e.length - 6)
            // A negative year shorter than four characters is padded with zeros before its sign: `00-5`.
            var z = 0
            while (z < prefix.length && prefix[z] == '0') z++
            if (z < prefix.length && prefix[z] == '-') prefix = prefix.substring(z)
            val year = prefix.toLongOrNull() ?: return null
            if (year < -300_000L || year > 300_000L) return null
            val day = GanttDates.daysFromCivil(year, month.toLong(), date.toLong())
            return if (GanttDates.isoDate(day * GanttDates.MS_PER_DAY) == e) day else null
        }

        private fun twoDigits(s: String, i: Int): Int? {
            val a = s[i]
            val b = s[i + 1]
            if (a !in '0'..'9' || b !in '0'..'9') return null
            return (a - '0') * 10 + (b - '0')
        }
    }
}
