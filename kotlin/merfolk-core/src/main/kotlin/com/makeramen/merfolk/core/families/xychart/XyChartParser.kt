package com.makeramen.merfolk.core

// The XY chart parser: internal. Port changes line by line to XyChartParser.swift.
//
// After Mermaid 12.2.0's xychart.jison grammar and xychartDb.ts (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist), walked by hand as obsidianmd/pele@3a2f075's parser does (src/diagrams/xychart/parser.ts
// and db.ts, MIT, Copyright (c) 2026 kepano). See THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's
// diagnostics, statement spans, limits and lenient mode, and each statement applied to the database
// only once it has parsed.
//
// Grammar quirks kept, because Mermaid has them:
// - Statements need no separator (`xychart-beta title "T" x-axis [a, b]` is three); line breaks and
//   `;` may follow any statement and come before the first. Any number of `xychart-beta` or `xychart`
//   headers may open the chart, each with `vertical` or `horizontal` straight after it; none after the
//   first statement.
// - A text is a quoted string or a run of word tokens joined without the white space between them
//   (`title Sales Revenue` is `SalesRevenue`); `title`, `bar`, `line`, `x-axis`, `y-axis`,
//   `vertical` and `horizontal` inside one are keywords.
// - A text written `""` is no token, so `bar "" [1]` is a bar without a title and `title ""` fails.
// - An `accDescr {` that is never closed takes the rest of the input, and Jison's last try gives an
//   empty description after it: the chart is accepted with no description.
//
// The database (xychartDb.ts): the first series sets a linear x-axis from 1 to its length when no
// x-axis did; a series longer than a band axis's categories is cut to them; the y-axis's range grows
// to hold each series until a y-axis range is written; each series' values become `[x, value]`
// pairs, a band axis's categories or the linear axis's evenly spaced numbers written as JavaScript
// writes them.

internal class XyChartParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private lateinit var tokens: XyChartTokens

    /** The index of the last line break or `;` token in the source itself (not the virtual line break), or -1. */
    private var lastSourceEol = -1

    // The database, as xychartDb.ts keeps it.
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private var orientation: XyChartOrientation? = null
    private var xTitle = ""
    private var xData: XAxisData = XAxisData.Unset
    private var yTitle = ""
    private var yRange: YRange = YRange.Unset
    private val plots = ArrayList<XyChartPlot>()
    private var dataPoints = 0

    fun parse(): ParseResult {
        val section = XyChartConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = XyChartLexer(t).tokenize()
        for (k in 0 until tokens.size) {
            val ty = tokens.types[k]
            if ((ty == XyChartTok.NEWLINE || ty == XyChartTok.SEMI) && start(k) < ctx.virtualNewline) lastSourceEol = k
        }
        var i = header()
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            val ty = type(i)
            if (ty == XyChartTok.END) break
            if (XyChartTok.isEol(ty)) {
                i++
                continue
            }
            val after = statementAt(i)
            if (after < 0) {
                if (ctx.stopped) break
                i = skip(i, -after - 1)
                continue
            }
            i = after
        }
        if (ctx.rejected) return ctx.result(null)
        val xAxis = when (val x = xData) {
            XAxisData.Unset -> XyChartAxis(XyChartAxisKind.BAND, xTitle, emptyList(), 0.0, 0.0)
            is XAxisData.Band -> XyChartAxis(XyChartAxisKind.BAND, xTitle, x.categories, 0.0, 0.0)
            is XAxisData.Linear -> XyChartAxis(XyChartAxisKind.LINEAR, xTitle, emptyList(), x.min, x.max)
        }
        val yAxis = when (val y = yRange) {
            YRange.Unset -> XyChartAxis(XyChartAxisKind.LINEAR, yTitle, emptyList(), Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            is YRange.Grown -> XyChartAxis(XyChartAxisKind.LINEAR, yTitle, emptyList(), y.min, y.max)
            is YRange.Pinned -> XyChartAxis(XyChartAxisKind.LINEAR, yTitle, emptyList(), y.min, y.max)
        }
        val fmTitle = reader?.title
        return ctx.result(
            XyChartModel(
                title, orientation, xAxis, yAxis, ArrayList(plots), accTitle, accDescr, if (fmTitle.isNullOrEmpty()) null else fmTitle,
                section.settings(), reader?.themeVariables() ?: emptyList(),
            ),
        )
    }

    /** `start: eol start | XYCHART chartConfig start | XYCHART start | document`: the token after the headers. */
    private fun header(): Int {
        var i = 0
        var seen = false
        while (true) {
            val ty = type(i)
            if (XyChartTok.isEol(ty)) {
                i++
                continue
            }
            if (ty != XyChartTok.XYCHART) break
            val first = i
            seen = true
            i++
            if (type(i) == XyChartTok.CHART_ORIENTATION) {
                orientation = if (raw(i).lowercase() == "horizontal") XyChartOrientation.HORIZONTAL else XyChartOrientation.VERTICAL
                i++
            }
            span(first, i, StatementKind.HEADER)
        }
        if (!seen) {
            problem(i, "Expected 'xychart-beta' or 'xychart', found ${describe(i)}")
            if (ctx.stopped) return i
            return skip(i, i)
        }
        return i
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else XyChartTok.END

    private fun start(i: Int): Int = if (i < tokens.size) enc.start(tokens.starts[i]) else ctx.text.length

    private fun end(i: Int): Int = if (i < tokens.size) enc.end(tokens.starts[i], tokens.ends[i]) else ctx.text.length

    /** Token [i]'s text as Mermaid's database sees it (placeholders and all). */
    private fun raw(i: Int): String = t.substring(tokens.starts[i], tokens.ends[i])

    private fun describe(i: Int): String = when (type(i)) {
        XyChartTok.NEWLINE -> "a line break"
        XyChartTok.EOF, XyChartTok.END -> "the end of the input"
        XyChartTok.ERROR -> "'" + unrecognized(i) + "'"
        XyChartTok.STR -> "'\"" + ctx.quote(ClassEntityText.decode(raw(i))) + "\"'"
        else -> "'" + ctx.quote(ClassEntityText.decode(raw(i))) + "'"
    }

    /** The character no rule reads at error token [i] (a surrogate pair whole). */
    private fun unrecognized(i: Int): String {
        val s = start(i)
        val text = ctx.text
        if (s >= text.length) return ""
        val e = if (Character.isHighSurrogate(text[s]) && s + 1 < text.length && Character.isLowSurrogate(text[s + 1])) s + 2 else s + 1
        return text.substring(s, e)
    }

    // ---- Problems ----

    /** Reports what is wrong at token [i]: a lexical error, an unclosed quote at the end, or [message]. */
    private fun problem(i: Int, message: String) {
        val ty = type(i)
        if (ty == XyChartTok.ERROR) {
            val s = start(i)
            ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '${unrecognized(i)}'", s, s + unrecognized(i).length)
            return
        }
        // A string the input ended in ([XyChartTokens.endState]): the lexer ran it to the end, and Jison gave
        // one more empty STR there, the last token before the END.
        if (tokens.endState == XyChartLexer.STRING && i == tokens.size - 2 && type(i - 1) == XyChartTok.STR) {
            ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", openQuote(start(i - 1)), ctx.virtualNewline)
            return
        }
        if (ty == XyChartTok.END) {
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), maxOf(start(i), minOf(end(i), ctx.virtualNewline)))
    }

    /** The `"` before a string's text starting at [s]. */
    private fun openQuote(s: Int): Int {
        var k = s - 1
        while (k > 0 && ctx.text[k] != '"') k--
        return maxOf(0, k)
    }

    private fun fail(at: Int, message: String): Int {
        problem(at, message)
        return -(at + 1)
    }

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at token [first]:
     * through the next line break or `;` (or to the end). Records the statement as skipped.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = maxOf(at, first)
        while (!XyChartTok.isEol(type(k)) && type(k) != XyChartTok.END && type(k) != XyChartTok.ERROR) k++
        if (type(k) == XyChartTok.ERROR) {
            // The lexer stopped: nothing after it can be read.
            ctx.addStatement(start(first), maxOf(start(first), ctx.virtualNewline), StatementKind.SKIPPED, false)
            return tokens.size
        }
        span(first, k, StatementKind.SKIPPED)
        return if (type(k) == XyChartTok.END) k else k + 1
    }

    /**
     * A statement span from token [first] to token [after], the one after it: through [after] when it is
     * a line break or `;`. It is complete once a line break or `;` of the source comes at or after
     * [after]: the text up to there can no longer change.
     */
    private fun span(first: Int, after: Int, kind: StatementKind) {
        val s = start(first)
        val sep = type(after) == XyChartTok.NEWLINE || type(after) == XyChartTok.SEMI
        val e = if (sep && start(after) < ctx.virtualNewline) start(after) + 1 else if (after > first) end(after - 1) else s
        ctx.addStatement(s, maxOf(s, minOf(e, ctx.virtualNewline)), kind, after <= lastSourceEol)
    }

    // ---- Statements ----

    /** The statement at token [i]: the token after it, or `-(k + 1)` for the token [k] it failed at. */
    private fun statementAt(i: Int): Int = when (type(i)) {
        XyChartTok.TITLE -> {
            val label = StringBuilder()
            val k = text(i + 1, label)
            if (k >= 0) {
                title = clean(label)
                span(i, k, StatementKind.TITLE)
            }
            k
        }
        XyChartTok.X_AXIS, XyChartTok.Y_AXIS -> axis(i)
        XyChartTok.LINE, XyChartTok.BAR -> plot(i)
        XyChartTok.ACC_TITLE, XyChartTok.ACC_DESCR -> {
            // The lexer always follows the keyword with its value.
            val value = ClassEntityText.decode(MermaidLexing.jsTrim(raw(i + 1)))
            if (type(i) == XyChartTok.ACC_TITLE) accTitle = MermaidLexing.accTitle(value) else accDescr = MermaidLexing.accDescription(value)
            span(i, i + 2, StatementKind.ACCESSIBILITY)
            i + 2
        }
        XyChartTok.ACC_DESCR_MULTILINE_VALUE -> {
            accDescr = MermaidLexing.accDescription(ClassEntityText.decode(MermaidLexing.jsTrim(raw(i))))
            span(i, i + 1, StatementKind.ACCESSIBILITY)
            i + 1
        }
        XyChartTok.XYCHART -> fail(i, "'${ClassEntityText.decode(raw(i))}' may only start the chart")
        XyChartTok.CHART_ORIENTATION -> fail(i, "'${ClassEntityText.decode(raw(i))}' may only follow the 'xychart-beta' header")
        else -> fail(i, "Expected a title, an axis, a bar or line series or an accessibility statement, found ${describe(i)}")
    }

    /** `X_AXIS parseXAxis` or `Y_AXIS parseYAxis` at token [i]. */
    private fun axis(i: Int): Int {
        val x = type(i) == XyChartTok.X_AXIS
        var k = i + 1
        var axisTitle: String? = null
        if (XyChartTok.isText(type(k))) {
            val label = StringBuilder()
            k = text(k, label)
            if (k < 0) return k
            axisTitle = clean(label)
        }
        var categories: List<String>? = null
        var lo = 0.0
        var hi = 0.0
        var range = false
        if (x && type(k) == XyChartTok.SQUARE_BRACES_START) {
            val list = ArrayList<String>()
            k++
            while (true) {
                val label = StringBuilder()
                k = text(k, label)
                if (k < 0) return k
                list.add(clean(label))
                if (type(k) != XyChartTok.COMMA) break
                k++
            }
            if (type(k) != XyChartTok.SQUARE_BRACES_END) return fail(k, "Expected ',' or ']' after a category, found ${describe(k)}")
            k++
            if (ctx.overLimit(list.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "categories", start(i), end(k - 1))) return -(k)
            categories = list
        } else if (type(k) == XyChartTok.NUMBER || axisTitle == null) {
            if (type(k) != XyChartTok.NUMBER) {
                val what = if (x) "a title, categories such as [a, b] or a range such as 0 --> 10" else "a title or a range such as 0 --> 10"
                return fail(k, "Expected $what, found ${describe(k)}")
            }
            lo = JsNumber.parse(raw(k++))
            if (type(k) != XyChartTok.ARROW_DELIMITER) return fail(k, "Expected '-->' after the range's first number, found ${describe(k)}")
            k++
            if (type(k) != XyChartTok.NUMBER) return fail(k, "Expected a number after '-->', found ${describe(k)}")
            hi = JsNumber.parse(raw(k++))
            range = true
        }
        // The axis data's action runs first, then the title's (an x-axis without one gets "").
        if (x) {
            if (categories != null) {
                xData = XAxisData.Band(categories)
            } else if (range) {
                xData = XAxisData.Linear(lo, hi)
            }
            if (axisTitle != null || categories != null || range) xTitle = axisTitle ?: ""
        } else {
            if (range) yRange = YRange.Pinned(lo, hi)
            yTitle = axisTitle ?: ""
        }
        span(i, k, StatementKind.SETTING)
        return k
    }

    /** `LINE text? plotData` or `BAR text? plotData` at token [i]. */
    private fun plot(i: Int): Int {
        val line = type(i) == XyChartTok.LINE
        var k = i + 1
        var plotTitle = ""
        if (XyChartTok.isText(type(k))) {
            val label = StringBuilder()
            k = text(k, label)
            if (k < 0) return k
            plotTitle = clean(label)
        }
        if (type(k) != XyChartTok.SQUARE_BRACES_START) return fail(k, "Expected '[' and the values, found ${describe(k)}")
        k++
        val values = ArrayList<Double>()
        val labels = ArrayList<String>()
        while (true) {
            if (type(k) != XyChartTok.NUMBER) return fail(k, "Expected a number, found ${describe(k)}")
            values.add(JsNumber.parse(raw(k++)))
            labels.add(if (type(k) == XyChartTok.STR) clean(StringBuilder(raw(k++))) else "")
            if (type(k) != XyChartTok.COMMA) break
            k++
        }
        if (type(k) != XyChartTok.SQUARE_BRACES_END) return fail(k, "Expected ',' or ']' after a value, found ${describe(k)}")
        k++
        if (ctx.overLimit(dataPoints + values.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "data points", start(i), end(k - 1))) {
            return -k
        }
        dataPoints += values.size
        val data = transform(values)
        var hasLabel = false
        for (l in labels) if (l.isNotEmpty()) hasLabel = true
        val s = start(i)
        plots.add(
            XyChartPlot(
                "plot:" + plots.size, if (line) XyChartPlotKind.LINE else XyChartPlotKind.BAR, plotTitle, data,
                if (line && hasLabel) labels else null, ctx.range(s, maxOf(s, minOf(end(k - 1), ctx.virtualNewline))),
            ),
        )
        span(i, k, StatementKind.DECLARATION)
        return k
    }

    /** `text` at token [i] into [out] (a string, or Mermaid's joined word tokens): the token after it, or a failure. */
    private fun text(i: Int, out: StringBuilder): Int {
        if (!XyChartTok.isText(type(i))) return fail(i, "Expected a text, found ${describe(i)}")
        if (type(i) == XyChartTok.STR) {
            out.append(raw(i))
            return i + 1
        }
        var k = i
        while (XyChartTok.isWord(type(k))) out.append(raw(k++))
        return k
    }

    /** A text as the database keeps it: trimmed, with the entity placeholders turned back. */
    private fun clean(s: StringBuilder): String = ClassEntityText.decode(MermaidLexing.jsTrim(s.toString()))

    // ---- The database ----

    /**
     * `xyChartData.xAxis` with `hasSetXAxis`: Mermaid's default until an x-axis statement or the first
     * series sets it, then a band axis's categories or a linear axis's range.
     */
    private sealed interface XAxisData {
        /** Nothing has set it: Mermaid's default, a band axis with no categories. */
        object Unset : XAxisData

        class Band(val categories: List<String>) : XAxisData

        class Linear(val min: Double, val max: Double) : XAxisData
    }

    /** `xyChartData.yAxis`'s range with `hasSetYAxis` (the y-axis is always linear). */
    private sealed interface YRange {
        /** No series and no range yet: Mermaid's default, from +Infinity to -Infinity. */
        object Unset : YRange

        /** Grown to hold each series so far: the next one grows it further. */
        class Grown(val min: Double, val max: Double) : YRange

        /** Written by a y-axis statement: series no longer change it. */
        class Pinned(val min: Double, val max: Double) : YRange
    }

    /** transformDataWithoutCategory: the series' `[x, value]` pairs, setting the axes as Mermaid does. */
    private fun transform(input: List<Double>): List<XyChartDatum> {
        var data = input
        // The default band axis has no range, so Mermaid's min(Infinity, 1) and max(-Infinity, length)
        // make the first series' linear axis run from 1 to its length.
        if (xData is XAxisData.Unset) xData = XAxisData.Linear(1.0, data.size.toDouble())
        val x = xData
        if (x is XAxisData.Band && data.size > x.categories.size) data = data.subList(0, x.categories.size)
        val y = yRange
        if (y !is YRange.Pinned) {
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (v in data) {
                lo = Js.min(lo, v)
                hi = Js.max(hi, v)
            }
            yRange = if (y is YRange.Grown) YRange.Grown(Js.min(y.min, lo), Js.max(y.max, hi)) else YRange.Grown(lo, hi)
        }
        val out = ArrayList<XyChartDatum>()
        when (x) {
            is XAxisData.Band -> for (c in x.categories.indices) out.add(XyChartDatum(x.categories[c], if (c < data.size) data[c] else null))
            is XAxisData.Linear -> if (data.size == 1) {
                out.add(XyChartDatum(JsNumber.string(x.min), data[0]))
            } else {
                val step = (x.max - x.min) / (data.size - 1).toDouble()
                for (index in data.indices) out.add(XyChartDatum(JsNumber.string(x.min + index.toDouble() * step), data[index]))
            }
            XAxisData.Unset -> {}
        }
        return out
    }
}

/**
 * The `xyChart:` settings Mermaid's renderer reads (`config.schema.yaml`, XYChartConfig and
 * XYChartAxisConfig): numbers, booleans, `chartOrientation` (`vertical` or `horizontal`) and the two
 * axis objects. A value of the wrong kind and any other key (`useMaxWidth` among them: the views fit
 * anyway) is an `MF2008` information. A directive's top-level `config` goes to `xychart`, which is not
 * a config key, so Mermaid drops it.
 */
internal class XyChartConfigSection : ConfigSection() {
    override val key: String get() = "xyChart"
    override val directiveConfigKey: String get() = "xychart"

    private val numbers = HashMap<String, Double>() // lookup only, never iterated
    private val flags = HashMap<String, Boolean>() // lookup only, never iterated
    private var orientation: XyChartOrientation? = null

    override fun clear() {
        numbers.clear()
        flags.clear()
        orientation = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        readObject(map, clearOnNull, reader, "")
    }

    private fun readObject(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader, prefix: String) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            val name = prefix + key
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                numbers.remove(name)
                flags.remove(name)
                if (name == "chartOrientation") orientation = null
                continue
            }
            if (prefix.isEmpty() && (key == "xAxis" || key == "yAxis")) {
                if (v.kind == ConfigValue.MAP) readObject(v, clearOnNull, reader, "$key.") else reader.ignored("xyChart.$key", map.keyStarts[i], map.keyEnds[i])
                continue
            }
            val numberKeys = if (prefix.isEmpty()) NUMBER_KEYS else AXIS_NUMBER_KEYS
            val flagKeys = if (prefix.isEmpty()) FLAG_KEYS else AXIS_FLAG_KEYS
            when {
                key in numberKeys -> {
                    val range = RANGES[key]
                    val d = if (range != null) {
                        reader.clamped("xyChart.$name", v, range[0], range[1])
                    } else {
                        // labelRotation: an angle; the scene keeps only -90 to 90.
                        (if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null)?.takeIf { !it.isNaN() && !it.isInfinite() }
                    }
                    if (d == null) reader.ignored("xyChart.$name", map.keyStarts[i], map.keyEnds[i]) else numbers[name] = d
                }
                key in flagKeys -> {
                    if (v.kind == ConfigValue.BOOL) flags[name] = v.text == "true" else reader.ignored("xyChart.$name", map.keyStarts[i], map.keyEnds[i])
                }
                prefix.isEmpty() && key == "chartOrientation" -> {
                    orientation = when (if (v.kind == ConfigValue.STRING) v.text else "") {
                        "vertical" -> XyChartOrientation.VERTICAL
                        "horizontal" -> XyChartOrientation.HORIZONTAL
                        else -> {
                            reader.ignored("xyChart.$name", map.keyStarts[i], map.keyEnds[i])
                            orientation
                        }
                    }
                }
                else -> reader.ignored("xyChart.$name", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    fun settings(): XyChartSettings = XyChartSettings(
        numbers["width"], numbers["height"], numbers["titleFontSize"], numbers["titlePadding"], flags["showTitle"], flags["showLegend"],
        numbers["legendFontSize"], numbers["legendPadding"], flags["showDataLabel"], flags["showDataLabelOutsideBar"], orientation,
        numbers["plotReservedSpacePercent"], axis("xAxis."), axis("yAxis."),
    )

    private fun axis(p: String): XyChartAxisSettings = XyChartAxisSettings(
        flags[p + "showLabel"], numbers[p + "labelFontSize"], numbers[p + "labelPadding"], flags[p + "showTitle"], numbers[p + "titleFontSize"],
        numbers[p + "titlePadding"], flags[p + "showTick"], numbers[p + "tickLength"], numbers[p + "tickWidth"], flags[p + "showAxisLine"],
        numbers[p + "axisLineWidth"], numbers[p + "labelRotation"],
    )

    private companion object {
        val NUMBER_KEYS = setOf("width", "height", "titleFontSize", "titlePadding", "legendFontSize", "legendPadding", "plotReservedSpacePercent")
        val FLAG_KEYS = setOf("showTitle", "showLegend", "showDataLabel", "showDataLabelOutsideBar")
        val AXIS_NUMBER_KEYS = setOf("labelFontSize", "labelPadding", "titleFontSize", "titlePadding", "tickLength", "tickWidth", "axisLineWidth", "labelRotation")
        val AXIS_FLAG_KEYS = setOf("showLabel", "showTitle", "showTick", "showAxisLine")

        /** The range each number is taken in (the axes' and the chart's keys share names). */
        val RANGES: Map<String, DoubleArray> = mapOf(
            "width" to doubleArrayOf(1.0, ConfigLimits.MAX_EXTENT),
            "height" to doubleArrayOf(1.0, ConfigLimits.MAX_EXTENT),
            "titleFontSize" to doubleArrayOf(ConfigLimits.MIN_FONT, ConfigLimits.MAX_FONT),
            "legendFontSize" to doubleArrayOf(ConfigLimits.MIN_FONT, ConfigLimits.MAX_FONT),
            "labelFontSize" to doubleArrayOf(ConfigLimits.MIN_FONT, ConfigLimits.MAX_FONT),
            "titlePadding" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "legendPadding" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "labelPadding" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "tickLength" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "tickWidth" to doubleArrayOf(0.0, ConfigLimits.MAX_STROKE),
            "axisLineWidth" to doubleArrayOf(0.0, ConfigLimits.MAX_STROKE),
            "plotReservedSpacePercent" to doubleArrayOf(0.0, 100.0),
        )
    }
}
