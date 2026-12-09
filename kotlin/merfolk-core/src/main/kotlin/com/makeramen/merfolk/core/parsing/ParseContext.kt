package com.makeramen.merfolk.core

// Shared parser infrastructure for every diagram family: internal. Port changes line by line to
// ParseContext.swift.

/**
 * Where a parser reports problems. [problemAt] is the mode-dependent kind: in strict mode an error
 * that stops the parse and drops the model, in lenient mode a warning. [report] adds a diagnostic
 * as it is. [isStopped] is true once the parse has ended.
 */
internal interface ProblemSink {
    fun problemAt(code: DiagnosticCode, message: String, at: SourceRange)

    fun report(diagnostic: Diagnostic)

    val isStopped: Boolean

    /** Charges [units] to the parse's Control; false, the parse stopped with its `MF3004` or `MF3005`, when it says stop. */
    fun charge(units: Long): Boolean
}

/**
 * The source's frontmatter and `%%{init}%%` directives, read for one family, with every problem
 * reported as the flowchart parser always has: errors (`MF1008`, `MF2004`) through
 * [ProblemSink.problemAt], so strict mode stops; infos (`MF2008`) as they are; then the source theme
 * colours checked as the views will resolve them (`MF4001`: an error where Mermaid's own parse throws
 * on the value, otherwise a warning).
 */
internal object SourceConfig {
    private val BOTH_SCHEMES = booleanArrayOf(false, true)

    /** A derivation's diagnostics handled between two checks. */
    private const val CHECK_DIAGNOSTICS = 64

    /**
     * Reads [src]'s configuration for [section]. Returns the reader (its `title`, `themeVariables`
     * and `markdownAutoWrap`, and [section] filled in), or null when the source has neither
     * frontmatter nor directives. Check [ProblemSink.isStopped] after.
     */
    fun read(source: String, src: MermaidSource, section: ConfigSection, sink: ProblemSink): ConfigReader? {
        if (src.frontmatter == null && src.directives.isEmpty()) return null
        // Mermaid reads them after cleanupText, as [MermaidSource.quotedSource] holds the source.
        val reader = ConfigReader(src.quotedSource, src, section, ConfigCharge(sink::charge))
        reader.read()
        if (sink.isStopped) return reader
        for (p in reader.problems) {
            val r = src.originalRange(minOf(p.start, source.length), minOf(maxOf(p.start, p.end), source.length))
            if (p.severity == Severity.ERROR) {
                sink.problemAt(p.code, p.message, r)
                if (sink.isStopped) return reader
            } else {
                sink.report(Diagnostic(p.code, p.severity, p.message, r))
            }
        }
        val variables = reader.themeVariables()
        if (variables.isEmpty()) return reader
        val overrides = ArrayList<ThemeOverride>(variables.size)
        for (v in variables) overrides.add(ThemeOverride(v.name, v.value, v.range))
        // Each variable is derived three times below (Mermaid's probe, then each scheme): a unit each
        // time, charged before each derivation (a list of thousands is thousands of overrides; each
        // scheme's derivation charges its own, and checks as it goes); and each diagnostic a derivation
        // gives a unit, a check every 64.
        if (!sink.charge(overrides.size.toLong())) return reader
        // Where Mermaid's parse throws on a value, strict mode rejects the source; otherwise a warning.
        val rejected = HashSet<SourceRange>() // lookup only, never iterated
        for (i in ThemeResolver.rejectedByMermaid(overrides)) rejected.add(overrides[i].range)
        val seen = HashSet<Diagnostic>() // lookup only, never iterated
        for (dark in BOTH_SCHEMES) {
            val resolved = ThemeResolver.resolve(dark, emptyList(), overrides, sink::charge) ?: return reader
            val diagnostics = resolved.diagnostics
            for (k in diagnostics.indices) {
                if (k % CHECK_DIAGNOSTICS == CHECK_DIAGNOSTICS - 1 && !sink.charge(CHECK_DIAGNOSTICS.toLong())) return reader
                val d = diagnostics[k]
                if (!seen.add(d)) continue
                if (d.range in rejected) {
                    sink.problemAt(d.code, d.message, d.range)
                    if (sink.isStopped) return reader
                } else {
                    sink.report(d)
                }
            }
        }
        return reader
    }
}

/**
 * What a parse charges for a store whose entries each cost far less time than the corpus's median
 * unit: a reference to a declaration copied onto an element, a UTF-16 unit of class text a statement
 * adds (docs/design/2026-12-01-render-limits.md, "Sizing the budget"). One unit per [ENTRIES] entries,
 * or part of [ENTRIES], charged before the store grows, so a store's units follow the memory it holds:
 * at most about 64 bytes a unit in Swift (a `String` value is 16 bytes) and 32 on Android's runtime
 * (UTF-16 text in a growing builder), so 64 MB and 32 MB at a budget of 1,000,000. Its time
 * is a tenth to a hundredth of the median's a unit even so (a copy of references, an append).
 */
internal object StoreCharge {
    /** Entries stored a unit. */
    const val ENTRIES: Long = 4L

    /** The units for storing [entries] entries. */
    fun units(entries: Long): Long = (entries + ENTRIES - 1L) / ENTRIES
}

/**
 * Charges a parse for the text it reads (docs/design/2026-12-01-render-limits.md, "Parsing charged by
 * the text read"): one unit per [UNITS] UTF-16 units of [text], a line at a time, as a statement loop
 * step reaches the line, so a statement of thousands of units is paid for by its length, before it is
 * read, in every family. On top of the units a family charges for its tokens and statements.
 *
 * Why 8: reading a long statement, as the hostile set's single statements of 40,000 to 50,000 UTF-16
 * units do (a plain label, a Markdown label, a list, a string never closed), takes 20 to 100 ns a
 * UTF-16 unit on the reference JVM (whole parse stages, so upper bounds), and Gantt's list of dates
 * about 400; the corpus's median unit takes about 470 ns there, so 8 units of text cost a third to
 * two thirds of a median unit, and up to seven for the dates. The same divisor as measured text
 * ([ChargedMeasurer]); a smaller one errs toward charging reading too much.
 */
internal class TextCharge(private val text: String) {
    /** [text] before here has been charged: always a line's start, or [text]'s end. */
    private var charged = 0

    /**
     * The units for the text from where the last charge ended through the end of [at]'s line, its line
     * break included; 0 when that line has been charged. Each UTF-16 unit is read here at most once,
     * and the units of a parse add up to `end / UNITS` for the text charged through `end`, however
     * its steps fall.
     */
    fun through(at: Int): Long {
        if (at < charged) return 0
        var end = minOf(at, text.length)
        while (end < text.length && text[end] != '\n') end++
        if (end < text.length) end++
        val units = end / UNITS - charged / UNITS
        charged = end
        return units.toLong()
    }

    companion object {
        /** UTF-16 units of text a unit. */
        const val UNITS = 8
    }
}

/**
 * One parse of one source, shared by the family parsers (the flowchart parser predates it and keeps
 * its own copy of the same rules): the preprocessed text ([src], Mermaid's preprocessing for every
 * family), the diagnostics and statement spans so far, the strict and lenient rules for problems, the
 * [Limits] errors, the [Control] checks, and the result.
 *
 * Rules every family follows (conformance/README.md):
 * - Offsets are into [text] (the cleaned text); [range] maps them back to the original source.
 * - [problem] is the usual way to report: in strict mode the first one is an error that stops the
 *   parse and drops the model (Mermaid rejects the source); in lenient mode it is a warning and the
 *   parser skips the statement ([StatementKind.SKIPPED]) and goes on.
 * - A [Limits] value is never exceeded: the statement that would go over it is not applied, and
 *   [overLimit] reports the typed `MF3xxx` error, which stops the parse in both modes (strict mode
 *   also drops the model).
 * - Charge [control] once per statement loop step ([step], at the step's place in [text], which also
 *   charges the text read); when it says stop, return [result].
 * - Each statement gets one [addStatement] span, from its first token through its separator, so the
 *   streaming session can cut at statement boundaries.
 */
internal open class ParseContext(
    val source: String,
    val mode: ParseMode,
    val limits: Limits,
    val control: Control,
    val src: MermaidSource,
    val detected: DetectedDiagram,
) : ProblemSink {
    /** The cleaned text, ending with the appended `\n` at [virtualNewline]. */
    val text: String = src.text
    val virtualNewline: Int = src.virtualNewline

    val diagnostics = ArrayList<Diagnostic>()
    val statements = ArrayList<StatementSpan>()

    /** Parsing has ended: a strict-mode error, a limit, or a fatal error. */
    var stopped = false
        private set

    /** The model is null: a strict-mode error or a fatal error. */
    var rejected = false
        private set

    override val isStopped: Boolean
        get() = stopped

    /**
     * More text on the last line, with no separator, may complete a statement ([ParseResult.held]):
     * set by [heldWordEnd], [holdFrom], [holdIfLast] and by the families whose statements a later
     * token on the same line completes. [result] adds the cases of [endsHeld].
     */
    var held = false

    /** [text] indices `[start, end)` as an original source range. */
    fun range(start: Int, end: Int): SourceRange = src.range(start, end)

    override fun problemAt(code: DiagnosticCode, message: String, at: SourceRange) {
        if (mode == ParseMode.STRICT) {
            diagnostics.add(Diagnostic(code, Severity.ERROR, message, at))
            stopped = true
            rejected = true
        } else {
            diagnostics.add(Diagnostic(code, Severity.WARNING, message, at))
        }
    }

    override fun report(diagnostic: Diagnostic) {
        diagnostics.add(diagnostic)
    }

    /** A problem whose severity depends on the mode (see the class). */
    fun problem(code: DiagnosticCode, message: String, start: Int, end: Int) {
        problemAt(code, message, range(start, end))
    }

    /** A warning in both modes: something merfolk changed or left out that Mermaid also accepts. */
    fun warning(code: DiagnosticCode, message: String, start: Int, end: Int) {
        diagnostics.add(Diagnostic(code, Severity.WARNING, message, range(start, end)))
    }

    /** Information in both modes, such as `MF2008` for configuration merfolk ignores. */
    fun info(code: DiagnosticCode, message: String, start: Int, end: Int) {
        diagnostics.add(Diagnostic(code, Severity.INFO, message, range(start, end)))
    }

    /** An error in either mode that ends parsing. [reject] also drops the model. */
    fun fatal(code: DiagnosticCode, message: String, start: Int, end: Int, reject: Boolean) {
        diagnostics.add(Diagnostic(code, Severity.ERROR, message, range(start, end)))
        stopped = true
        if (reject) rejected = true
    }

    /**
     * True when one more item would go over [limit] ([count] items so far): then the typed limit error
     * [code] ("More than [limit] [noun]") is reported over `[start, end)` and parsing stops, dropping
     * the model in strict mode, as the flowchart parser does for nodes and edges.
     */
    fun overLimit(count: Int, limit: Int, code: DiagnosticCode, noun: String, start: Int, end: Int): Boolean {
        if (count < limit) return false
        fatal(code, "More than $limit $noun", start, end, mode == ParseMode.STRICT)
        return true
    }

    /** Charges [units] to [control]; false (and an `MF3004` or `MF3005` error, no model) when it says stop. */
    override fun charge(units: Long): Boolean {
        if (control.charge(units)) return true
        diagnostics.add(Merfolk.stopDiagnostic(control))
        stopped = true
        rejected = true
        return false
    }

    private val textCharge = TextCharge(text)

    /**
     * One statement loop step at [at], an index in [text]: [charge]s [units] (one for the step, and the
     * tokens lexed since the last step where a family counts them) and the text from where the last
     * step's charge ended through the end of [at]'s line ([TextCharge]), so a long line is paid for
     * before it is read.
     */
    fun step(at: Int, units: Long = 1): Boolean = charge(units + textCharge.through(at))

    /** A statement span: [start] to [end] in [text], [complete] when the source holds its separator. */
    fun addStatement(start: Int, end: Int, kind: StatementKind, complete: Boolean) {
        statements.add(StatementSpan(range(start, end), kind, complete))
    }

    /**
     * [MermaidLexing.heldWordEnd] at the end of [text]; when there is one, the parse is [held] (the
     * next character decides what the word joins).
     */
    fun heldWordEnd(): Int {
        val end = MermaidLexing.heldWordEnd(text, virtualNewline)
        if (end >= 0) held = true
        return end
    }

    /**
     * Marks the parse [held] when only white space follows [end] before the end of the input: for a
     * statement complete without a separator, which the next token on the line may follow as another.
     */
    fun holdIfLast(end: Int) {
        var i = end
        while (i < virtualNewline && CharClasses.isJsSpace(text[i])) i++
        if (i >= virtualNewline) held = true
    }

    /** Marks the parse [held] when [from] (a family's held word or unclosed block start) is not -1. Returns [from]. */
    fun holdFrom(from: Int): Int {
        if (from >= 0) held = true
        return from
    }

    /** Reads the frontmatter and directives for [section] ([SourceConfig.read]); null when there are none. */
    fun readConfig(section: ConfigSection): ConfigReader? = SourceConfig.read(source, src, section, this)

    /**
     * The result: [model] unless the parse was rejected. A parse that ran to its end is charged for
     * the text no [step] reached first (a family that reads a block or its last lines in one step).
     */
    fun result(model: DiagramModel?): ParseResult {
        if (!stopped) charge(textCharge.through(text.length))
        return ParseResult(if (rejected) null else model, diagnostics, statements, held || endsHeld(source))
    }

    /**
     * `MF1001` for a family merfolk does not draw yet, naming it, over the first line: an error in
     * both modes, after the configuration's own problems, and no model. The four families stubbed in
     * [Families] return this until they land.
     */
    fun unsupportedFamily(section: ConfigSection): ParseResult {
        readConfig(section)
        if (stopped) return result(null)
        var end = 0
        while (end < virtualNewline && text[end] != '\n') end++
        val name = detected.displayName
        // Mermaid's `---` type is there only to reject the source: frontmatter not closed, or not first.
        val what = if (detected.mermaidId == "---") {
            " are not valid: frontmatter starts the source and ends with a line '---'"
        } else {
            " are not supported yet"
        }
        val message = name.substring(0, 1).uppercase() + name.substring(1) + what +
            " (Mermaid diagram type '" + detected.mermaidId + "')"
        fatal(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, message, 0, end, true)
        return result(null)
    }

    /** [s] cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages. */
    fun quote(s: String): String {
        if (s.length <= 24) return s
        var end = 24
        if (Character.isHighSurrogate(s[end - 1]) && Character.isLowSurrogate(s[end])) end--
        return s.substring(0, end) + "…"
    }

    internal companion object {
        /**
         * Whether [source] ends where the next token may complete a statement before it, for every
         * family but flowcharts (whose statements are complete once their separator is in the
         * source): after its last statement separator ([CharClasses.isStatementSeparator]) there is
         * only white space (a statement may wait for the next line's first token: a class diagram's
         * header, a sequence diagram's `autonumber`, a character no rule reads, which is a statement
         * of its own); the last character that is not white space is `{` (the block it opens is
         * complete once the next token arrives: C4's boundaries, a class diagram's `namespace x{`); or
         * the last line starts with `%` (a comment or directive whose end some families read ahead for:
         * `%%` then a space in a class diagram).
         */
        fun endsHeld(source: String): Boolean {
            var i = source.length - 1
            var blank = true
            var lineStart = ' '
            while (i >= 0) {
                val c = source[i]
                if (CharClasses.isStatementSeparator(c)) break
                if (!CharClasses.isJsSpace(c)) {
                    if (blank && c == '{') return true
                    blank = false
                    lineStart = c
                }
                i--
            }
            return blank || lineStart == '%'
        }

        /**
         * `MF3001` when [source] is longer than [limits] allow, with no model: checked before anything
         * else, for every family. Null when it fits.
         */
        fun sourceTooLong(source: String, limits: Limits): ParseResult? {
            if (source.length <= limits.maxSourceLength) return null
            return ParseResult(null, listOf(sourceTooLongDiagnostic(source, limits.maxSourceLength)), emptyList())
        }

        /**
         * `MF3001` for [source], longer than [limit]: over the first character past the limit. Its line
         * and column are found reading no further than that character, so rejecting a source costs no
         * more than the limit, however long the source (Swift does not even count it).
         */
        fun sourceTooLongDiagnostic(source: String, limit: Int): Diagnostic {
            var end = limit + 1
            if (end < source.length && Character.isHighSurrogate(source[limit]) && Character.isLowSurrogate(source[end])) end++
            val range = plainRange(source, limit, end)
            return Diagnostic(DiagnosticCode.SOURCE_TOO_LONG, Severity.ERROR, "The source is longer than the limit of $limit characters", range)
        }

        /** A range of original offsets without building a [MermaidSource], for sources over the length limit. */
        private fun plainRange(source: String, start: Int, end: Int): SourceRange {
            var line = 1
            var lineStart = 0
            var startLine = 1
            var startColumn = 1
            var i = 0
            while (true) {
                if (i == start) {
                    startLine = line
                    startColumn = i - lineStart + 1
                }
                if (i == end || i >= source.length) break
                val c = source[i]
                if (c == '\n' || (c == '\r' && !(i + 1 < source.length && source[i + 1] == '\n'))) {
                    line++
                    lineStart = i + 1
                }
                i++
            }
            return SourceRange(start, end, startLine, startColumn, line, end - lineStart + 1)
        }
    }
}
