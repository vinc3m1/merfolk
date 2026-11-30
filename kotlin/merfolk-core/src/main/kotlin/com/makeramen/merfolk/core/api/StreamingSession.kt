package com.makeramen.merfolk.core

// The streaming session: preview tier. Port changes line by line to StreamingSession.swift.
//
// Native architecture doc, section 7. Chat apps get Mermaid text a few tokens at a time; the view
// redraws as statements complete. The session decides what to draw for each new text; the view runs
// the render (one in flight, newest request wins).

/** What [StreamingSession.update] says to do. */
@MerfolkPreview
public sealed interface StreamStep {
    /** Keep what is on screen: nothing it shows would change. Free to ignore. */
    public object Unchanged : StreamStep {
        override fun toString(): String = "Unchanged"
    }

    /** Render [request] (it may be a cache hit). */
    public class Render(public val request: StreamRequest) : StreamStep {
        override fun toString(): String = "Render($request)"
    }
}

/**
 * One render the session asks for.
 *
 * @property source the text to draw: the whole source when [isComplete], otherwise the source up to the
 *   end of the last statement before the first incomplete one (the streaming cut). Empty when no
 *   statement is complete yet.
 * @property parse the lenient parse of [source]. For an empty cut it is empty: no model, no
 *   diagnostics, no statements.
 * @property model what to draw: the parse's model, with the held direction while streaming. Null, or
 *   a flowchart with no nodes, means there is nothing to draw yet (the view shows its placeholder),
 *   unless [isComplete] and [diagnostics] has errors (the view shows the error).
 * @property diagnostics what the view may show: every diagnostic of the parse when [isComplete], none
 *   while streaming.
 * @property heldBack the parse's diagnostics while streaming (errors and warnings in the complete
 *   statements, held back until the final update); empty when [isComplete].
 * @property directionHeld true when [model]'s direction is the one this stream started with, not the
 *   source's (a direction flip while streaming holds until the final update).
 */
@MerfolkPreview
public class StreamRequest internal constructor(
    public val source: String,
    public val isComplete: Boolean,
    public val parse: ParseResult,
    public val model: DiagramModel?,
    public val diagnostics: List<Diagnostic>,
    public val heldBack: List<Diagnostic>,
    public val directionHeld: Boolean,
) {
    override fun toString(): String =
        "StreamRequest(${source.length} chars, isComplete=$isComplete, ${parse.statements.size} statements, " +
            "heldBack=${heldBack.size}, directionHeld=$directionHeld)"
}

/**
 * Turns successive texts of one diagram into render requests (native architecture doc, section 7).
 * Views own one each. Not thread-safe: call it from one thread (views use the main thread; it parses,
 * which is linear in the source and only happens when a statement may have completed).
 *
 * Rules:
 * - **Streaming cut.** While `isComplete` is false, only the text up to the end of the last statement
 *   before the first incomplete one is drawn (`StatementSpan.complete`). The incomplete tail is dropped,
 *   not guessed at, and so are its diagnostics.
 * - **Nothing changed.** If the cut text equals the last request's, the step is [StreamStep.Unchanged].
 *   Text appended with no separator ([mayComplete]) is answered without parsing when the last parse
 *   was not held ([isHeld]): then no statement can complete before the next separator, so the parse
 *   would give the same answer.
 * - **Subgraphs.** A `subgraph` line and the statements inside are drawn as they complete; the cluster
 *   is drawn once its `end` is complete (until then the cut text has an unclosed subgraph, whose
 *   warning is held back). Made-up `subGraph<n>` ids are numbered in closing order, which a stream
 *   never changes, so no id is renumbered. One case does change: a node whose id a later subgraph
 *   takes is drawn as that node until the subgraph's `end`, and then as the cluster.
 * - **Swallowed boundaries hold.** Mermaid lets a link take the newlines around it, so `A` and then a
 *   line `--> B` are one statement and the cut can move back. While the text only grows, the session
 *   keeps the last request instead of drawing less; ids never change, so nothing is renumbered.
 * - **Errors are held back** until the final update: requests carry them in `heldBack`, not
 *   `diagnostics`, and a cut text without a model leaves the last request in place.
 * - **Direction holds.** The first request of a stream fixes the direction until the final update.
 * - A trailing `\r` is not a boundary until the next unit arrives (it may start a CRLF).
 * - A statement that would go over a [Limits] value is never in the cut (the parser stops before it),
 *   so its error shows only with the final update. A text past [Limits.maxSourceLength] parses to
 *   nothing, so while it streams the session keeps the last request (or asks for an empty one) without
 *   parsing, keeping or comparing more of the text than that request's.
 * - A stream ends at an update with `isComplete` true; the next update starts a new one.
 *
 * [parse], when given, parses in place of [merfolk]'s lenient parse: views pass one that caches
 * parses by source and charges their render's [Control]. It must return what `merfolk.parse(source)`
 * would, or a result cut short by a [Control] (no model, an `MF3004` or `MF3005` error).
 */
@MerfolkPreview
public class StreamingSession @JvmOverloads constructor(
    public val merfolk: Merfolk = Merfolk(),
    private val parse: ((String) -> ParseResult)? = null,
) {
    private var lastSource: String? = null
    private var lastFinal = true
    private var heldDirection: FlowDirection? = null

    /**
     * True when [lastSource] was parsed, or answered without parsing from a text that was, and that
     * parse was not held ([isHeld]) and drew nothing past [current]'s text: then text appended without
     * a separator gets [StreamStep.Unchanged] without parsing.
     */
    private var settled = false

    /** The last request returned, or null before the first. */
    public var current: StreamRequest? = null
        private set

    /** Turns off the no-parse answer for appended text without separators. For tests. */
    internal var fastPath: Boolean = true

    /** The step for [source]. Never throws. */
    public fun update(source: String, isComplete: Boolean): StreamStep {
        try {
            return step(source, isComplete)
        } catch (e: Exception) {
            return failed(source, isComplete, Merfolk.internalErrorDiagnostic(e.toString()))
        } catch (e: StackOverflowError) {
            return failed(source, isComplete, Merfolk.internalErrorDiagnostic("stack overflow"))
        }
    }

    /** Forgets everything, as a new session. */
    public fun reset() {
        lastSource = null
        lastFinal = true
        heldDirection = null
        current = null
        settled = false
    }

    private fun step(source: String, isComplete: Boolean): StreamStep {
        // The length the general step would parse: a trailing CR is left out of it (below).
        val visibleLength = source.length - (if (source.endsWith('\r')) 1 else 0)
        if (!isComplete && visibleLength > merfolk.limits.maxSourceLength) return overLimit(source)
        val previous = lastSource
        if (previous != null && source == previous && isComplete == lastFinal && current != null) return StreamStep.Unchanged
        val newStream = lastFinal
        lastSource = source
        lastFinal = isComplete
        if (newStream) heldDirection = null

        if (!isComplete && !newStream && fastPath && settled && previous != null && source.length > previous.length &&
            !previous.endsWith('\r') && source.startsWith(previous) && !mayComplete(source, previous.length)
        ) {
            return StreamStep.Unchanged
        }
        settled = false

        if (isComplete) {
            val full = parse(source)
            heldDirection = null
            return emit(StreamRequest(source, true, full, full.model, full.diagnostics, emptyList(), false))
        }

        // A trailing CR may be the first half of a CRLF: it is not a boundary until the next unit
        // arrives, so "A\r" and then "A\r\n" do not render the same statement twice.
        val visible = if (source.endsWith('\r')) source.substring(0, source.length - 1) else source
        val full = parse(visible)
        val cut = cutEnd(full.statements)
        // Whether text appended without a separator may be answered without parsing, once the
        // request for this text is what [current] shows (or more, for a swallowed boundary).
        val settles = !source.endsWith('\r') && !isHeld(full, visible, cut)
        val text = if (cut == source.length) source else source.substring(0, cut)
        val cur = current
        if (!newStream && cur != null && !cur.isComplete) {
            if (text == cur.source) {
                settled = settles
                return StreamStep.Unchanged
            }
            // A boundary was swallowed (or the source outgrew a limit): hold rather than draw less.
            if (text.length < cur.source.length && source.startsWith(cur.source)) {
                settled = settles
                return StreamStep.Unchanged
            }
        }
        if (cut == 0) {
            return emit(StreamRequest("", false, ParseResult(null, emptyList(), emptyList()), null, emptyList(), emptyList(), false))
        }

        val parsed = if (cut == visible.length) full else parse(text)
        val model = parsed.model ?: return StreamStep.Unchanged
        settled = settles
        var shown: DiagramModel = model
        var held = false
        val direction = model.direction
        if (direction != null) {
            val d = heldDirection
            if (d == null) {
                heldDirection = direction
            } else if (d != direction) {
                shown = Families.withDirection(model, d)
                held = true
            }
        }
        return emit(StreamRequest(text, false, parsed, shown, emptyList(), parsed.diagnostics, held))
    }

    /**
     * The step for a streaming [source] past the source length limit: what the general step gives
     * (its parse has no statements, so its cut is empty), but with no parse, and reading no more of
     * [source] than the last request's text. The text is not kept: an oversized stream would otherwise
     * cost its whole length at every update.
     */
    private fun overLimit(source: String): StreamStep {
        val newStream = lastFinal
        lastSource = null
        lastFinal = false
        settled = false
        if (newStream) heldDirection = null
        val cur = current
        if (!newStream && cur != null && !cur.isComplete && source.startsWith(cur.source)) return StreamStep.Unchanged
        return emit(StreamRequest("", false, ParseResult(null, emptyList(), emptyList()), null, emptyList(), emptyList(), false))
    }

    private fun parse(source: String): ParseResult = parse?.invoke(source) ?: merfolk.parse(source)

    private fun emit(request: StreamRequest): StreamStep {
        current = request
        return StreamStep.Render(request)
    }

    private fun failed(source: String, isComplete: Boolean, d: Diagnostic): StreamStep {
        if (!isComplete) return StreamStep.Unchanged
        return emit(StreamRequest(source, true, ParseResult(null, listOf(d), emptyList()), null, listOf(d), emptyList(), false))
    }

    internal companion object {
        /** The original offset where the streaming cut ends: after the last statement before the first incomplete one. */
        fun cutEnd(statements: List<StatementSpan>): Int {
            var end = 0
            for (s in statements) {
                if (!s.complete) break
                end = s.range.end
            }
            return end
        }

        /**
         * True if [source] has a separator at or after [from]: a statement separator
         * ([CharClasses.isStatementSeparator]: a line break, `;`, or a `}`, which closes a class body,
         * a composite state or an entity's attributes); a `{` (the block it opens is complete once the
         * next token arrives); a `#` (it ends a sequence diagram's line text); or a character that is
         * not a word character right after `end` (an `end` statement, in flowcharts, sequence diagrams
         * and block diagrams, needs no separator: it is complete once the character after it is in the
         * source).
         */
        fun mayComplete(source: String, from: Int): Boolean {
            for (i in from until source.length) {
                val c = source[i]
                if (CharClasses.isStatementSeparator(c) || c == '{' || c == '#') return true
                if (i >= 3 && !CharClasses.isWord(c) && source[i - 3] == 'e' && source[i - 2] == 'n' && source[i - 1] == 'd') return true
            }
            return false
        }

        /**
         * True when text appended to [text] without a separator ([mayComplete]) may still complete a
         * statement, so the session parses again. [parse] is [text]'s parse, cut at [cut]. Held: the
         * parse says so ([ParseResult.held]: a held word, a statement that waits for the next token, a
         * blank last line); no statement is complete yet, or [text] has no separator after the
         * header's start (a header waits for its next token: `graph TD A`, `pie showData t`,
         * `gitGraph: commit`); or the parse has no model or an error (a limit, a family not detected
         * yet, a parse a [Control] stopped).
         */
        fun isHeld(parse: ParseResult, text: String, cut: Int): Boolean {
            if (parse.held || cut == 0 || parse.model == null || parse.hasErrors) return true
            val first = parse.statements.firstOrNull() ?: return true
            var i = text.length - 1
            while (i >= first.range.start) {
                if (CharClasses.isStatementSeparator(text[i])) return false
                i--
            }
            return true
        }
    }
}
