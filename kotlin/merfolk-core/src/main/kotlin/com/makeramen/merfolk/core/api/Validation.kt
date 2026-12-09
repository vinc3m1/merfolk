package com.makeramen.merfolk.core

// Validation, what the phone will do with a source in one call (docs/design/2026-11-29-validation.md):
// stable tier, except DrawStep and StreamRequest.drawStep (internal: the views' rule). Port changes line
// by line to Validation.swift.

/** What the phone will do with a source: [Merfolk.validate]'s first answer. */
public enum class Verdict {
    /** The phone draws it, and every diagnostic is information (or there is none). */
    DRAWS,

    /**
     * The phone draws it, and some warning or error says what is left out or changed (an error: Mermaid
     * rejects the source), or probably not meant.
     */
    DRAWS_WITH_WARNINGS,

    /**
     * The phone draws nothing: a view shows its failure, or for a blank or header-only source its empty
     * placeholder.
     */
    FAILS,
}

/** Where a [ValidationDiagnostic] came from. */
public enum class DiagnosticPhase {
    /** The parse, strict or lenient, or one of [Merfolk.validate]'s own checks of the source (`MF5001`, `MF5002`). */
    PARSE,

    /** The layout ([Merfolk.scene]), and what merfolk does not draw (`MF2009`). */
    LAYOUT,

    /** A limit or a host stop: every `MF3xxx`, from the parse or the layout, and `MF5003` (near the work budget). */
    LIMIT,
}

/**
 * One problem [Merfolk.validate] found: a [Diagnostic]'s [code], [severity], [message] and [range],
 * with the [phase] it came from and a [hint] on how to fix the source, for the common mistakes.
 */
public class ValidationDiagnostic internal constructor(
    public val code: DiagnosticCode,
    /**
     * What Mermaid thinks: an error where Mermaid [Merfolk.MERMAID_VERSION] rejects the source (every
     * `MF1xxx`, `MF2005`, strict mode's error), even where the phone skips the statement and draws the
     * rest; a warning for what merfolk leaves out or changes and Mermaid accepts (`MF2xxx`, the layout's
     * warnings, the lints); information for a note. Errors that stop the phone (a limit, `MF5002`) are
     * errors too.
     */
    public val severity: Severity,
    /** The diagnostic's English sentence ([Diagnostic.message]). */
    public val message: String,
    public val range: SourceRange,
    public val phase: DiagnosticPhase,
    /**
     * One English sentence on how to fix the source, often with the fixed text, or null. Hints never
     * change the verdict. Like messages they may be improved, and both languages say the same.
     */
    public val hint: String?,
) {
    override fun equals(other: Any?): Boolean =
        other is ValidationDiagnostic && code == other.code && severity == other.severity && message == other.message &&
            range == other.range && phase == other.phase && hint == other.hint

    override fun hashCode(): Int {
        var result = code.hashCode()
        result = 31 * result + severity.hashCode()
        result = 31 * result + message.hashCode()
        result = 31 * result + range.hashCode()
        result = 31 * result + phase.hashCode()
        result = 31 * result + (hint?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "ValidationDiagnostic($code, $severity, $phase, \"$message\", $range, hint=$hint)"
}

/** The result of [Merfolk.validate]: what the phone will do with [source], and why. */
public class Validation internal constructor(
    /** The source checked. */
    public val source: String,
    /** What the phone will do with it. */
    public val verdict: Verdict,
    /**
     * Whether the strict parse accepts it (no error). On the 4,863 sources harvested from Mermaid's own
     * repository, this is never true where `mermaid.parse` in Mermaid [Merfolk.MERMAID_VERSION]
     * rejects the source. It is not always Mermaid's verdict where it is false: it is false for
     * Mermaid's `error` diagram, which Mermaid accepts, and where merfolk cannot tell, for a diagram
     * type merfolk does not read (Mermaid's beta types), syntax merfolk does not support yet, and past
     * merfolk's limits. [toPromptText]'s first line tells these apart.
     */
    public val mermaidAccepts: Boolean,
    /** What merfolk can say of Mermaid's verdict, for [toPromptText]'s first line. */
    internal val mermaidCheck: MermaidCheck,
    /**
     * What Mermaid's `detectType` says the source is, the `diagramType` of `mermaid.parse`'s result:
     * `flowchart-v2`, `sequence`, `stateDiagram`, `classDiagram`, `er`, `pie`, … Given for a source
     * Mermaid detects and then rejects too; null when no detector matches, and for a source longer
     * than [Limits.maxSourceLength].
     */
    public val mermaidDiagramType: String?,
    /** Every problem, sorted by where it starts. */
    public val diagnostics: List<ValidationDiagnostic>,
    /**
     * The work units the render used, the lenient parse and the layout together, as a view's render
     * charges them ([Control.workUsed]): the same in Kotlin and Swift and on every device. A diagram
     * over [Control.DEFAULT_WORK_BUDGET] fails with `MF3004`; one over a quarter of it draws, with an
     * `MF5003` warning. 0 when nothing was rendered (an internal error).
     */
    public val workUsed: Long = 0L,
) {
    /**
     * This validation as one line of JSON, the same bytes in Kotlin and Swift: `verdict`
     * (`"draws"`, `"drawsWithWarnings"`, `"fails"`), `mermaidAccepts`, `diagramType` (Mermaid's id, or
     * null), `mermaidVersion`, `workUsed` and `diagnostics`, each a Language Server Protocol `Diagnostic`: `range`
     * (0-based `line`, UTF-16 `character`), `severity` (1 error, 2 warning, 3 information), `code`,
     * `codeDescription.href` (the code's row in conformance/diagnostics.md on GitHub), `source`
     * (`"merfolk"`), `message`, and `data` with `phase`, `hint` (or null) and merfolk's own 1-based
     * `line`, `column`, `endLine`, `endColumn` and UTF-16 `offset` and `endOffset`.
     */
    public fun toJson(): String = ValidationForms.json(this)

    /**
     * This validation as plain text for a model to read: the verdict on the first line, then for each
     * diagnostic its severity, code, phase, place and message, the source line with a caret under the
     * range, and the hint. Deterministic, the same in Kotlin and Swift; ends with a line break.
     */
    public fun toPromptText(): String = ValidationForms.promptText(this)

    override fun toString(): String =
        "Validation($verdict, mermaidAccepts=$mermaidAccepts, mermaidDiagramType=$mermaidDiagramType, workUsed=$workUsed, ${diagnostics.size} diagnostics)"
}

/**
 * What merfolk can say of Mermaid's verdict on a source, from strict mode's first error. Strict mode
 * rejects what Mermaid rejects, but it also stops where merfolk cannot read on, and there Mermaid's
 * verdict is not known.
 */
internal enum class MermaidCheck {
    /** The strict parse accepts it, as Mermaid does on the corpus, or it is Mermaid's `error` diagram, which Mermaid accepts. */
    ACCEPTS,

    /** Strict mode's error is one Mermaid gives too. */
    REJECTS,

    /** A diagram type Mermaid draws and merfolk does not read (`MF1001` naming it): Mermaid's beta types. */
    TYPE_NOT_READ,

    /** Strict mode stopped at what merfolk does not support yet (`MF2001` to `MF2004`), which Mermaid usually accepts. */
    PART_NOT_READ,

    /** Strict mode stopped at one of merfolk's limits (an `MF3xxx`), which Mermaid does not have. */
    PAST_LIMITS,

    /** An internal error in merfolk (`MF9001`). */
    INTERNAL_ERROR,
}

/** What a view does with a render request before laying it out: the views' rule, which [Merfolk.validate] shares. */
@MerfolkInternal
public enum class DrawStep {
    /** Nothing to draw yet: a blank source, or a model with nothing in it and nothing to say. The view shows its placeholder. */
    PLACEHOLDER,

    /** The view shows its failure, with the request's diagnostics. */
    FAIL,

    /** The view lays the model out. */
    LAY_OUT,
}

/**
 * What a view does with this request before any layout. A blank source is a placeholder, never an
 * error. A complete source with an error left over (not a diagram, a limit) fails: its model is
 * missing or cut short (while streaming, the session has held errors back already). A model with
 * nothing in it is a placeholder (a header only), or a failure once the source is complete and has
 * diagnostics (every statement skipped). Anything else is laid out.
 */
@MerfolkInternal
public val StreamRequest.drawStep: DrawStep
    get() {
        if (Validator.isBlank(source)) return DrawStep.PLACEHOLDER
        if (isComplete && parse.hasErrors) return DrawStep.FAIL
        val m = model
        if (m == null || m.isEmpty) {
            return if (isComplete && diagnostics.isNotEmpty()) DrawStep.FAIL else DrawStep.PLACEHOLDER
        }
        return DrawStep.LAY_OUT
    }

/** [Merfolk.validate]'s work. */
internal object Validator {
    /** The views' default layout on a phone: adaptive, at the 360-point width class, readable at 11 points. */
    val VIEWPORT: Viewport = Viewport(WidthClass.of(360.0))

    /** True when [source] is white space only, as JavaScript's `\s` reads it. */
    fun isBlank(source: String): Boolean {
        for (c in source) {
            if (!CharClasses.isJsSpace(c)) return false
        }
        return true
    }

    /** One diagnostic found, with where it came from. */
    private class Found(val diagnostic: Diagnostic, val phase: DiagnosticPhase, val index: Int)

    fun validate(merfolk: Merfolk, source: String): Validation {
        val strict = merfolk.parse(source, ParseMode.STRICT)
        val control = Control(Control.DEFAULT_WORK_BUDGET)
        val lenient = merfolk.parse(source, ParseMode.LENIENT, control)
        val found = ArrayList<Found>()
        // Lenient's complete list, as the views would report it.
        for (d in lenient.diagnostics) found.add(Found(d, phaseOf(d.code, false), found.size))
        // Strict mode's error (it stops at its first), added where lenient mode says nothing: Mermaid rejects
        // the source there, so an error, or an `MF2xxx` merfolk does not support yet, so a warning.
        val strictErrors = ArrayList<Diagnostic>()
        for (d in strict.diagnostics) {
            if (d.severity != Severity.ERROR) continue
            strictErrors.add(d)
            if (startsAtAny(lenient.diagnostics, d.range.start)) continue
            val severity = if (d.code.code.startsWith("MF2")) Severity.WARNING else Severity.ERROR
            found.add(Found(Diagnostic(d.code, severity, d.message, d.range), phaseOf(d.code, false), found.size))
        }
        val request = StreamRequest(source, true, lenient, lenient.model, lenient.diagnostics, emptyList(), false)
        var drawn = false
        val model = lenient.model
        when (request.drawStep) {
            DrawStep.PLACEHOLDER -> if (lenient.diagnostics.isEmpty()) found.add(Found(nothingToDraw(lenient), DiagnosticPhase.PARSE, found.size))
            DrawStep.FAIL -> Unit
            DrawStep.LAY_OUT -> if (model != null) {
                val result = merfolk.scene(model, TestTextMeasurer(), Theme.NEO_LITE, control, VIEWPORT, LayoutPolicy.ADAPTIVE)
                for (d in result.diagnostics) found.add(Found(d, phaseOf(d.code, true), found.size))
                drawn = result.scene != null
            }
        }
        // Drawn, with less than three quarters of the budget to spare: a larger one like it may not draw.
        if (drawn && control.workUsed > Control.DEFAULT_WORK_BUDGET / 4) found.add(Found(nearBudget(control.workUsed), DiagnosticPhase.LIMIT, found.size))
        if (model != null) {
            for (d in Families.notDrawn(model)) found.add(Found(d, DiagnosticPhase.LAYOUT, found.size))
            for (d in codeFences(source, model, lenient.diagnostics)) found.add(Found(d, DiagnosticPhase.PARSE, found.size))
        }
        // By where each starts; equal starts keep the order above.
        val sorted = found.sortedWith(compareBy<Found>({ it.diagnostic.range.start }, { it.index }))
        val detected = detect(source, merfolk.limits)
        val type = detected?.mermaidId
        val statements = ValidationHints.Statements(lenient.statements)
        val out = ArrayList<ValidationDiagnostic>(sorted.size)
        var warned = false
        for (f in sorted) {
            val d = f.diagnostic
            if (d.severity != Severity.INFO) warned = true
            val hint = ValidationHints.hint(d, source, type, statements)
            out.add(ValidationDiagnostic(d.code, severityOf(d, strictErrors), d.message, d.range, f.phase, hint))
        }
        val verdict = when {
            !drawn -> Verdict.FAILS
            warned -> Verdict.DRAWS_WITH_WARNINGS
            else -> Verdict.DRAWS
        }
        return Validation(source, verdict, !strict.hasErrors, mermaidCheck(strict, detected), type, out, control.workUsed)
    }

    /**
     * What [strict]'s first error says of Mermaid's verdict. An `MF1001` for a type [detected] merfolk
     * has no family for, a limit, an internal error and an `MF2xxx` merfolk does not support say
     * nothing of it; any other error is Mermaid's too. Two of Mermaid's types without a family are
     * known: `---`, which Mermaid registers only to reject (frontmatter not closed, or not at the
     * start), and its `error` diagram, whose parse reads nothing, so Mermaid accepts it once the
     * frontmatter and directives, which strict mode reads before its `MF1001`, are accepted.
     */
    private fun mermaidCheck(strict: ParseResult, detected: DetectedDiagram?): MermaidCheck {
        var first: Diagnostic? = null
        for (d in strict.diagnostics) {
            if (d.severity == Severity.ERROR) {
                first = d
                break
            }
        }
        val code = first?.code ?: return MermaidCheck.ACCEPTS
        return when {
            code == DiagnosticCode.UNKNOWN_DIAGRAM_TYPE && detected != null && detected.family == null -> when (detected.mermaidId) {
                "---" -> MermaidCheck.REJECTS
                "error" -> MermaidCheck.ACCEPTS
                else -> MermaidCheck.TYPE_NOT_READ
            }
            code == DiagnosticCode.INTERNAL_ERROR -> MermaidCheck.INTERNAL_ERROR
            code.code.startsWith("MF3") -> MermaidCheck.PAST_LIMITS
            code.code.startsWith("MF2") && code != DiagnosticCode.REJECTED_BY_MERMAID -> MermaidCheck.PART_NOT_READ
            else -> MermaidCheck.REJECTS
        }
    }

    /** `MF5003`: the render used [used] units, more than a quarter of the views' budget. Over `0..0`, as `MF3004`. */
    private fun nearBudget(used: Long): Diagnostic = Diagnostic(
        DiagnosticCode.NEAR_WORK_BUDGET, Severity.WARNING,
        "The diagram uses $used work units, more than a quarter of the work budget of ${Control.DEFAULT_WORK_BUDGET}; a larger one like it may be too complex to draw",
        SourceRange(0, 0, 1, 1, 1, 1),
    )

    /** `limit` for every `MF3xxx`; `layout` for the layout's others; `parse` for the rest. */
    private fun phaseOf(code: DiagnosticCode, fromLayout: Boolean): DiagnosticPhase = when {
        code.code.startsWith("MF3") -> DiagnosticPhase.LIMIT
        fromLayout -> DiagnosticPhase.LAYOUT
        else -> DiagnosticPhase.PARSE
    }

    /**
     * [d]'s severity in [Validation.diagnostics], which says what Mermaid thinks of the source, not what
     * lenient mode did with the statement. A warning is an error where Mermaid rejects the source: every
     * `MF1xxx` (what Mermaid's parse or database rejects; lenient mode skips or patches the statement), an
     * `MF2005` (text Mermaid's lexer rejects, which lenient mode keeps), and strict mode's error itself,
     * the same code at the same start in [strictErrors] (an `MF4001` on a theme value Mermaid's theme
     * derivation throws on). Every other `MF2xxx` stays a warning, even where strict mode stops (`MF2001`
     * to `MF2004`: merfolk does not support it yet, and Mermaid accepts it), and so does every other
     * warning. Errors and information stay as they are.
     */
    private fun severityOf(d: Diagnostic, strictErrors: List<Diagnostic>): Severity {
        if (d.severity != Severity.WARNING) return d.severity
        val code = d.code.code
        if (code.startsWith("MF1") || d.code == DiagnosticCode.REJECTED_BY_MERMAID) return Severity.ERROR
        if (code.startsWith("MF2")) return Severity.WARNING
        for (s in strictErrors) {
            if (s.code == d.code && s.range.start == d.range.start) return Severity.ERROR
        }
        return Severity.WARNING
    }

    private fun startsAtAny(diagnostics: List<Diagnostic>, start: Int): Boolean {
        for (d in diagnostics) {
            if (d.range.start == start) return true
        }
        return false
    }

    /** Mermaid's `detectType` for [source], or null (no detector matches, or the source is past the length limit and not read). */
    private fun detect(source: String, limits: Limits): DetectedDiagram? {
        if (source.length > limits.maxSourceLength) return null
        val src = MermaidSource(source)
        return DiagramDetector.detect(src.detectionText, src.text)
    }

    /** `MF5002` over the header (the first statement), or `0..0` when there is none. */
    private fun nothingToDraw(parse: ParseResult): Diagnostic {
        val header = parse.statements.firstOrNull()?.range ?: SourceRange(0, 0, 1, 1, 1, 1)
        return Diagnostic(
            DiagnosticCode.NOTHING_TO_DRAW, Severity.ERROR,
            "The diagram has nothing to draw, so the phone shows an empty placeholder", header,
        )
    }

    /**
     * `MF5001` for each line of [source] that is a Markdown code fence (three or more backticks or tildes
     * after any white space) and that no diagnostic of [lenient] starts in: the parse took it in as
     * part of the diagram. Over the line's text, without the white space around it.
     */
    private fun codeFences(source: String, model: DiagramModel, lenient: List<Diagnostic>): List<Diagnostic> {
        val out = ArrayList<Diagnostic>()
        // Sorted, so each fence line is one search, not a walk over every diagnostic and node.
        val starts = IntArray(lenient.size) { lenient[it].range.start }
        starts.sort()
        val nodes = nodeStarts(model)
        var lineStart = 0
        var line = 1
        while (lineStart <= source.length) {
            var lineEnd = lineStart
            while (lineEnd < source.length && source[lineEnd] != '\n' && source[lineEnd] != '\r') lineEnd++
            var s = lineStart
            while (s < lineEnd && CharClasses.isJsSpace(source[s])) s++
            var e = lineEnd
            while (e > s && CharClasses.isJsSpace(source[e - 1])) e--
            if (isFence(source, s, e) && !startsWithin(starts, lineStart, lineEnd)) {
                val text = source.substring(s, e)
                val range = SourceRange(s, e, line, s - lineStart + 1, line, e - lineStart + 1)
                val node = nodeOnLine(model, nodes, lineStart, lineEnd)
                val message = if (node != null) {
                    "The Markdown code fence '$text' is drawn as a node labelled '$node'"
                } else {
                    "The Markdown code fence '$text' is read as part of the diagram"
                }
                out.add(Diagnostic(DiagnosticCode.CODE_FENCE, Severity.WARNING, message, range))
            }
            if (lineEnd >= source.length) break
            lineStart = if (source[lineEnd] == '\r' && lineEnd + 1 < source.length && source[lineEnd + 1] == '\n') lineEnd + 2 else lineEnd + 1
            line++
        }
        return out
    }

    /** Three or more of the same fence character, a backtick or a tilde, at [s]. */
    private fun isFence(source: String, s: Int, e: Int): Boolean {
        if (e - s < 3) return false
        val c = source[s]
        if (c != '`' && c != '~') return false
        return source[s + 1] == c && source[s + 2] == c
    }

    /** Whether one of [starts] (sorted) is in [start] to [end], both included. */
    private fun startsWithin(starts: IntArray, start: Int, end: Int): Boolean {
        val i = firstAtOrAfter(starts.size, { starts[it] }, start)
        return i < starts.size && starts[i] <= end
    }

    /** The first index below [size] whose value ([at], ascending) is [value] or more. */
    private fun firstAtOrAfter(size: Int, at: (Int) -> Int, value: Int): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (at(mid) < value) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** A flowchart's node indices by where each node starts (model order for equal starts); empty for another family. */
    private fun nodeStarts(model: DiagramModel): IntArray {
        if (model !is FlowchartModel) return IntArray(0)
        val nodes = model.nodes
        return nodes.indices.sortedWith(compareBy<Int>({ nodes[it].range.start }, { it })).toIntArray()
    }

    /** The label of the flowchart node that starts first on the line [start] to [end], or null. */
    private fun nodeOnLine(model: DiagramModel, order: IntArray, start: Int, end: Int): String? {
        if (model !is FlowchartModel) return null
        val nodes = model.nodes
        val i = firstAtOrAfter(order.size, { nodes[order[it]].range.start }, start)
        if (i < order.size && nodes[order[i]].range.start < end) return nodes[order[i]].label
        return null
    }
}
