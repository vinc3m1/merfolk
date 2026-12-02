package com.makeramen.merfolk.core

// Diagnostics: stable tier. The code registry is conformance/diagnostics.md.
// Port changes line by line to Diagnostics.swift.

/** How serious a diagnostic is. */
public enum class Severity {
    /** The source was rejected (strict mode), or nothing could be drawn. */
    ERROR,

    /** Lenient mode skipped or changed something; the rest was still parsed. */
    WARNING,

    /** Nothing was lost; the host may show it or not. */
    INFO,
}

/**
 * A stable diagnostic code such as `MF1003`. Codes never change meaning; new ones may be added.
 * `MF1xxx` are syntax errors, `MF2xxx` where merfolk and Mermaid differ (syntax merfolk does not
 * support yet, and syntax lenient mode keeps that Mermaid rejects), `MF3xxx` limits and
 * host stops (work budget, cancellation), `MF4xxx` theme and style values, `MF5xxx` what only
 * [Merfolk.validate] reports (lints: a source Mermaid and merfolk both read that is probably not what
 * was meant), and `MF9xxx` internal errors. The codes below are shared by every diagram family; each family's own codes are in a range of its
 * own (`MF11xx`, `MF21xx`, … for sequence diagrams; conformance/diagnostics.md) and in [ALL] too.
 */
public class DiagnosticCode private constructor(
    /** The code as written in docs and fixtures, for example `MF1003`. */
    public val code: String,
) {
    override fun equals(other: Any?): Boolean = other is DiagnosticCode && code == other.code

    override fun hashCode(): Int = code.hashCode()

    override fun toString(): String = code

    public companion object {
        /**
         * The source is not a diagram merfolk draws: an empty source, no Mermaid diagram type at all
         * (`Unknown diagram type; …; found 'foo'`), a malformed flowchart header (`graphs TD`), or the
         * header of a diagram type merfolk does not support yet, which the message names (`Info
         * diagrams are not supported yet (Mermaid diagram type 'info')`).
         */
        public val UNKNOWN_DIAGRAM_TYPE: DiagnosticCode = DiagnosticCode("MF1001")

        /** The header's direction is not one Mermaid knows. */
        public val INVALID_DIRECTION: DiagnosticCode = DiagnosticCode("MF1002")

        /** A token appeared where the grammar does not allow it. */
        public val UNEXPECTED_TOKEN: DiagnosticCode = DiagnosticCode("MF1003")

        /** Text no lexer rule matches, such as a stray `)` or an emoji in a node id. */
        public val UNRECOGNIZED_TEXT: DiagnosticCode = DiagnosticCode("MF1004")

        /** The input ended inside a label, string, edge label or subgraph (a `subgraph` with no `end`). */
        public val UNTERMINATED: DiagnosticCode = DiagnosticCode("MF1005")

        /** Shape data names a shape Mermaid does not have, such as `A@{ shape: nope }`. */
        public val UNKNOWN_SHAPE: DiagnosticCode = DiagnosticCode("MF1006")

        /** Shape data Mermaid's YAML reader rejects, such as a key given twice. */
        public val INVALID_SHAPE_DATA: DiagnosticCode = DiagnosticCode("MF1007")

        /** The frontmatter is not YAML that Mermaid reads (js-yaml rejects it, so Mermaid rejects the source). */
        public val INVALID_FRONTMATTER: DiagnosticCode = DiagnosticCode("MF1008")

        /** `linkStyle` names an edge index the diagram does not have (yet). Mermaid rejects the source. */
        public val LINK_STYLE_OUT_OF_RANGE: DiagnosticCode = DiagnosticCode("MF1009")

        /** A statement merfolk does not support yet. None is left in flowcharts; kept for other diagram types. */
        public val UNSUPPORTED_STATEMENT: DiagnosticCode = DiagnosticCode("MF2001")

        /** Was a node shape merfolk did not support. No longer reported: every Mermaid 12.2.0 shape is drawn. */
        public val UNSUPPORTED_SHAPE: DiagnosticCode = DiagnosticCode("MF2002")

        /** An edge merfolk does not support yet: an edge label whose ends do not match (`x-- a -->`), or an edge to an id only an edge has. */
        public val UNSUPPORTED_EDGE: DiagnosticCode = DiagnosticCode("MF2003")

        /** Other syntax merfolk does not support yet, such as shape data YAML merfolk does not read or frontmatter YAML anchors. */
        public val UNSUPPORTED_SYNTAX: DiagnosticCode = DiagnosticCode("MF2004")

        /**
         * Syntax Mermaid 12.2.0 rejects but lenient mode keeps: a `.` in an unquoted dotted edge label,
         * an `=` in a thick one. A lenient warning only; strict mode reports [UNRECOGNIZED_TEXT], as Mermaid does.
         */
        public val REJECTED_BY_MERMAID: DiagnosticCode = DiagnosticCode("MF2005")

        /**
         * Two subgraphs list each other (by id), so each would be inside the other. Mermaid 12.2.0 parses
         * this but cannot draw it; merfolk leaves the link that closes the loop out. A warning in both modes.
         */
        public val SUBGRAPH_CYCLE: DiagnosticCode = DiagnosticCode("MF2006")

        /**
         * Configuration merfolk does not use: a frontmatter or `%%{init}%%` key such as `theme` or `look`, a
         * curve it draws as its default one, a directive other than `init`. Information only, in both modes.
         */
        public val IGNORED_CONFIG: DiagnosticCode = DiagnosticCode("MF2008")

        /**
         * Part of the source merfolk reads and Mermaid draws but merfolk does not: an icon or an image
         * (shape data `icon` and `img`, `::icon(…)`, an architecture icon other than the built-in ones).
         * A warning from [Merfolk.validate] only, over the element.
         */
        public val NOT_DRAWN: DiagnosticCode = DiagnosticCode("MF2009")

        /** The source is longer than [Limits.maxSourceLength]. */
        public val SOURCE_TOO_LONG: DiagnosticCode = DiagnosticCode("MF3001")

        /** The diagram has more nodes than [Limits.maxNodes]. */
        public val TOO_MANY_NODES: DiagnosticCode = DiagnosticCode("MF3002")

        /** The diagram has more edges than [Limits.maxEdges]. */
        public val TOO_MANY_EDGES: DiagnosticCode = DiagnosticCode("MF3003")

        /**
         * The render used more than its [Control.workBudget]: the diagram is too complex to draw, on any
         * device. Nothing is drawn; the views remember the failure for that budget, so the same source
         * is not worked on again.
         */
        public val WORK_BUDGET_EXCEEDED: DiagnosticCode = DiagnosticCode("MF3004")

        /** The host cancelled the render through its [Control]. Nothing is drawn and nothing is cached. */
        public val CANCELLED: DiagnosticCode = DiagnosticCode("MF3005")

        /**
         * The diagram has more nodes, subgraphs and edges together than the layout takes (100,000),
         * which only raised [Limits] allow. Comes from `Merfolk.scene`; nothing is drawn and nothing
         * is cached.
         */
        public val TOO_LARGE_TO_LAY_OUT: DiagnosticCode = DiagnosticCode("MF3006")

        /**
         * A label is longer than the label length limit (2,000 UTF-16 units); it is drawn cut to its
         * first 1,999 and `…`. A warning, in both modes; the model keeps the whole text.
         */
        public val LABEL_TOO_LONG: DiagnosticCode = DiagnosticCode("MF3011")

        /** A cluster would be nested deeper than [Limits.maxSubgraphDepth]. */
        public val SUBGRAPHS_TOO_DEEP: DiagnosticCode = DiagnosticCode("MF3007")

        /** The diagram has more clusters than [Limits.maxSubgraphs]. */
        public val TOO_MANY_SUBGRAPHS: DiagnosticCode = DiagnosticCode("MF3008")

        /** A sequence diagram has more messages and notes than [Limits.maxMessages]. */
        public val TOO_MANY_MESSAGES: DiagnosticCode = DiagnosticCode("MF3009")

        /** A class or entity relationship diagram has more attributes and methods than [Limits.maxMembers]. */
        public val TOO_MANY_MEMBERS: DiagnosticCode = DiagnosticCode("MF3010")

        /**
         * A view stopped a render after 30 seconds of its thread's CPU time: work the [Control.workBudget]
         * did not see, a bug in merfolk (the core never reads a clock; the views make this code). Nothing
         * is drawn and nothing is cached; the next attach or restart tries again.
         */
        public val TOOK_TOO_LONG: DiagnosticCode = DiagnosticCode("MF3014")

        /**
         * Optional layout work (crossing reduction, the phone fit's later layouts) stopped at its share
         * of the [Control.workBudget], and the diagram is drawn with the best layout found by then.
         * Information, from `Merfolk.scene`, with the scene.
         */
        public val LAYOUT_CUT_SHORT: DiagnosticCode = DiagnosticCode("MF3013")

        /** A theme colour override (host or source `themeVariables`) that is not a colour. It is ignored. */
        public val INVALID_THEME_COLOR: DiagnosticCode = DiagnosticCode("MF4001")

        /** A `style`, `classDef` or `linkStyle` value merfolk cannot draw, such as `fill:notacolor`. It is ignored. */
        public val INVALID_STYLE_VALUE: DiagnosticCode = DiagnosticCode("MF4002")

        /**
         * A line that is a Markdown code fence (```` ``` ````, ```` ```mermaid ````) which the parse took in
         * without a diagnostic: in a flowchart it is a node labelled ```` ``` ````. A warning from
         * [Merfolk.validate] only.
         */
        public val CODE_FENCE: DiagnosticCode = DiagnosticCode("MF5001")

        /**
         * The source has a header and nothing to draw, so the phone shows an empty placeholder (Mermaid
         * draws an empty picture). An error from [Merfolk.validate] only, over the header.
         */
        public val NOTHING_TO_DRAW: DiagnosticCode = DiagnosticCode("MF5002")

        /**
         * The render used more than a quarter of [Control.DEFAULT_WORK_BUDGET], the views' budget: it
         * draws, but a larger diagram like it may not. A warning from [Merfolk.validate] only.
         */
        public val NEAR_WORK_BUDGET: DiagnosticCode = DiagnosticCode("MF5003")

        /** A bug in merfolk. The source may be fine. */
        public val INTERNAL_ERROR: DiagnosticCode = DiagnosticCode("MF9001")

        /**
         * Every code: the shared ones in registry order, then each family's own. Built on first use, so
         * a family's codes (made with [family] while its own object initialises) are in it.
         */
        public val ALL: List<DiagnosticCode> by lazy {
            listOf(
                UNKNOWN_DIAGRAM_TYPE, INVALID_DIRECTION, UNEXPECTED_TOKEN, UNRECOGNIZED_TEXT, UNTERMINATED,
                UNKNOWN_SHAPE, INVALID_SHAPE_DATA, INVALID_FRONTMATTER, LINK_STYLE_OUT_OF_RANGE,
                UNSUPPORTED_STATEMENT, UNSUPPORTED_SHAPE, UNSUPPORTED_EDGE, UNSUPPORTED_SYNTAX, REJECTED_BY_MERMAID,
                SUBGRAPH_CYCLE, IGNORED_CONFIG, NOT_DRAWN, SOURCE_TOO_LONG, TOO_MANY_NODES, TOO_MANY_EDGES, WORK_BUDGET_EXCEEDED,
                CANCELLED, TOO_LARGE_TO_LAY_OUT, SUBGRAPHS_TOO_DEEP, TOO_MANY_SUBGRAPHS, TOO_MANY_MESSAGES, TOO_MANY_MEMBERS, LABEL_TOO_LONG,
                LAYOUT_CUT_SHORT, TOOK_TOO_LONG,
                INVALID_THEME_COLOR, INVALID_STYLE_VALUE, CODE_FENCE, NOTHING_TO_DRAW, NEAR_WORK_BUDGET, INTERNAL_ERROR,
            ) + Families.familyCodes
        }

        /**
         * A family's own code, such as `MF1101`, for the `CODES` list in its `<Family>Family.kt` (and a
         * public constant, as an extension property on [DiagnosticCode.Companion] in the family's
         * file, when hosts may test for it). It must be in the family's range in conformance/diagnostics.md.
         */
        internal fun family(code: String): DiagnosticCode = DiagnosticCode(code)
    }
}

/**
 * A span of the source. Offsets are UTF-16 code units, the same units as Android's `CharSequence`
 * and iOS's `NSRange`; [end] is exclusive. Lines and columns are 1-based, columns in UTF-16 units.
 * `\n`, `\r\n` and a lone `\r` each end a line.
 */
public class SourceRange(
    public val start: Int,
    public val end: Int,
    public val startLine: Int,
    public val startColumn: Int,
    public val endLine: Int,
    public val endColumn: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is SourceRange && start == other.start && end == other.end && startLine == other.startLine &&
            startColumn == other.startColumn && endLine == other.endLine && endColumn == other.endColumn

    override fun hashCode(): Int {
        var result = start
        result = 31 * result + end
        result = 31 * result + startLine
        result = 31 * result + startColumn
        result = 31 * result + endLine
        result = 31 * result + endColumn
        return result
    }

    override fun toString(): String = "SourceRange($start..$end, $startLine:$startColumn-$endLine:$endColumn)"
}

/** One problem found in the source. */
public class Diagnostic(
    public val code: DiagnosticCode,
    public val severity: Severity,
    message: String,
    public val range: SourceRange,
) {
    /**
     * A short English sentence for developers. Hosts may show their own text keyed by [code].
     *
     * A message that quotes the source can cut a surrogate pair (a lexer's one-unit error token at an
     * emoji); each lone surrogate is U+FFFD here, as a Swift string holds it, so both languages say the same.
     */
    public val message: String = wellFormed(message)

    override fun equals(other: Any?): Boolean =
        other is Diagnostic && code == other.code && severity == other.severity && message == other.message &&
            range == other.range

    override fun hashCode(): Int {
        var result = code.hashCode()
        result = 31 * result + severity.hashCode()
        result = 31 * result + message.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "Diagnostic($code, $severity, \"$message\", $range)"
}

/** [s] with each surrogate that is not half of a pair replaced by U+FFFD, as Swift's UTF-16 decoding does. */
internal fun wellFormed(s: String): String {
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
            i += 2
        } else if (Character.isSurrogate(c)) {
            break
        } else {
            i++
        }
    }
    if (i == s.length) return s
    val sb = StringBuilder(s.length)
    var k = 0
    while (k < s.length) {
        val c = s[k]
        if (Character.isHighSurrogate(c) && k + 1 < s.length && Character.isLowSurrogate(s[k + 1])) {
            sb.append(c).append(s[k + 1])
            k += 2
        } else {
            sb.append(if (Character.isSurrogate(c)) REPLACEMENT else c)
            k++
        }
    }
    return sb.toString()
}

private const val REPLACEMENT = 0xFFFD.toChar()
