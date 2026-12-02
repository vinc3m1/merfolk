package com.makeramen.merfolk.core

// Cancellation and work budgets: stable tier. Port changes line by line to Control.swift.
//
// The core never reads a clock (native architecture doc, section 5). The host enforces time by
// cancelling; a budget caps work in deterministic units, so a budget cut falls at the same place in
// Kotlin and Swift. Parse, layout and scene charge units at loop level:
//
//  - parse: one unit per token lexed plus one per statement loop step, charged once per statement
//    (and, for the tokens, at each link of a flowchart chain, which may run over many lines);
//    one unit per 8 UTF-16 units of the text, a line at a time as a statement step first reaches it
//    (ParseContext's TextCharge, every family), so a long statement is paid for before it is read;
//    inside one statement of thousands of items (a flowchart node list, a radar curve, a sequence
//    `links` or `properties` list), a check every 64 tokens or items; the configuration (frontmatter and
//    directives, SourceConfig): its text the same way, and one unit per item read, per theme
//    variable kept, per derivation of each and per diagnostic a derivation gives, a check every 64;
//    and one unit per UTF-16 unit of a Markdown label's inline lexing where a parser reads it
//    (flowchart Markdown strings, every mindmap and kanban label), charged before lexing; and where
//    one statement's items expand (an id list that is one token, ids × declarations or class names
//    stored), one unit per id and per item stored (a requirement's declarations copied onto its
//    elements and a class or state's class text added: one per 4 entries, StoreCharge, which follows
//    their memory), and one per 16 UTF-16 units of class text searched, charged before the work (a
//    statement past the budget stops before it stores any), and a check per id as it stores them;
//  - plan: one unit per measure request, before measuring; a cancellation check after measuring;
//    when adapting, one unit per first-batch request before each label re-wrap, and the second
//    round's requests before measuring them, with a check after;
//  - measured text, in every family: one unit per 8 UTF-16 units of each request's text, charged as
//    the batch reaches the host's measurer (ChargedMeasurer), a piece of at most 64 requests and
//    4,096 UTF-16 units at a time, each piece a check;
//  - layout: nodes + edges for cycle breaking and ranking, the layer graph's size and routing, one
//    unit each; a sequence's activations moved as one ends before later ones, one unit per 32;
//    every other loop of Pele's layout by its steps, each weighed by what it costs, so a
//    unit takes about the corpus's median time per unit (PeleLayout.kt, `Weight`);
//  - scene: one unit per element; and one per class an element names and per declaration its style
//    reads (a class diagram's class text: one per 16 UTF-16 units; a requirement diagram's
//    declarations: one per 32, and one per declaration unlike the one before it in each distinct list
//    resolved), charged before they are read and
//    checked every 4,096 as they are (StyleChecks); one per 16 UTF-16 units of a spoken label that
//    repeats a long text on every element (CutText), as it is built. Work charged in one step before
//    a loop of thousands (a packet's rows, an axis's ticks, a state's descriptions, a C4 diagram's
//    elements) checks inside the loop.
//
// Optional work (docs/design/2026-12-01-render-limits.md): layout work a diagram can be drawn
// without, only less tidily (Pele's crossing-reduction sweeps and swaps, the phone-fit planner's
// layouts after the first). It gets a share of what is left of the budget, half, and stops at the
// end of it with the best layout so far instead of failing the render; the scene then carries an
// `MF3013` note. The share is a unit count, so Kotlin and Swift stop at the same place, and with no
// budget there is no share to run out of.

/** Why work stopped early. */
public enum class StopReason {
    /** [Control.cancel] was called, or the host's cancellation check returned true. */
    CANCELLED,

    /** More than [Control.workBudget] units were charged. */
    WORK_BUDGET,
}

/**
 * Lets a host stop one render: parse, then measure, layout and scene. Make one per render; it is not
 * reusable once stopped. A result cut short is never cached.
 *
 * [cancel] may be called from any thread. [isCancelled] is called on the render thread at every
 * check, so it must be cheap (for example a coroutine's `isActive` or Swift's `Task.isCancelled`).
 *
 * @property workBudget most work units the render may use; [UNLIMITED] for no cap. Units are
 *   deterministic: the same source and inputs use the same units in Kotlin and Swift.
 * @throws IllegalArgumentException if [workBudget] is negative.
 */
public class Control(
    public val workBudget: Long = UNLIMITED,
    private val isCancelled: (() -> Boolean)? = null,
) {
    init {
        require(workBudget >= 0) { "workBudget must not be negative, was $workBudget" }
    }

    @Volatile
    private var cancelRequested = false

    /** Units charged so far. May be read from any thread. */
    @Volatile
    public var workUsed: Long = 0
        private set

    /** Why work stopped, or null while it may go on. Set by the first check that fails. May be read from any thread. */
    @Volatile
    public var stopReason: StopReason? = null
        private set

    // The end of the optional work running now ([openShare]): a charge past it returns false without
    // stopping the render. UNLIMITED outside optional work.
    private var ceiling: Long = UNLIMITED

    /** Whether optional work stopped at the end of its share: the scene notes it (`MF3013`). */
    internal var optionalCut: Boolean = false
        private set

    /** Asks the render to stop at its next check. */
    public fun cancel() {
        cancelRequested = true
    }

    /**
     * Charges [units] and checks for cancellation. Returns false, and sets [stopReason], when work
     * must stop: cancelled, or over the budget; once it has, always false. Inside optional work
     * ([openShare]) it also returns false past the share's end, without setting [stopReason]: that
     * optional work ends, and the render goes on.
     */
    @MerfolkInternal
    public fun charge(units: Long): Boolean {
        if (stopReason != null) return false
        workUsed = if (units > UNLIMITED - workUsed) UNLIMITED else workUsed + units
        val check = isCancelled
        if (cancelRequested || (check != null && check())) {
            stopReason = StopReason.CANCELLED
            return false
        }
        if (workUsed > workBudget) {
            stopReason = StopReason.WORK_BUDGET
            return false
        }
        if (workUsed > ceiling) {
            optionalCut = true
            return false
        }
        return true
    }

    /**
     * Where optional work that starts now must end: halfway from [workUsed] to the budget, or to the
     * end of the optional work it is part of; [UNLIMITED] when there is no budget. Half, so that the
     * work that must follow it (positions and routes, the scene) has at least as much left as the
     * optional work had, whatever the diagram.
     */
    internal fun shareEnd(): Long {
        val top = if (ceiling < workBudget) ceiling else workBudget
        if (top == UNLIMITED) return UNLIMITED
        return workUsed + (top - workUsed) / 2
    }

    /**
     * Starts optional work that ends at [end] (a [shareEnd] taken earlier): until [closeShare], [charge]
     * returns false once more than [end] units are used. Returns what to pass to [closeShare].
     */
    internal fun openShare(end: Long): Long {
        val previous = ceiling
        ceiling = end
        return previous
    }

    /** Ends the optional work [openShare] started; [previous] is what it returned. */
    internal fun closeShare(previous: Long) {
        ceiling = previous
    }

    /** Notes that optional work stopped at the end of its share without passing it. */
    internal fun noteCut() {
        optionalCut = true
    }

    override fun toString(): String = "Control(workBudget=$workBudget, workUsed=$workUsed, stopReason=$stopReason)"

    public companion object {
        /** No work cap. */
        public const val UNLIMITED: Long = Long.MAX_VALUE

        /**
         * The work budget of one render in merfolk's views, unless the host sets another
         * (`MermaidConfiguration.workBudget`), and of [Merfolk.validate]: the one limit that decides
         * whether a diagram fails (`MF3004`), the same on every device. 1,000,000 units: about 6 to 8
         * seconds of work on an A53-class Android phone at API 24 and 1.5 on an iPhone 8, at least twenty
         * times the largest Mermaid-harvested or chat-sized diagram and three times merfolk's largest
         * fixture (docs/design/2026-12-01-render-limits.md, "Sizing the budget").
         */
        public const val DEFAULT_WORK_BUDGET: Long = 1_000_000L
    }
}
