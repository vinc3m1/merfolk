package com.makeramen.merfolk.core

// Cancellation and work budgets: stable tier. Port changes line by line to Control.swift.
//
// The core never reads a clock (native architecture doc, section 5). The host enforces time by
// cancelling; a budget caps work in deterministic units, so a budget cut falls at the same place in
// Kotlin and Swift. Parse, layout and scene charge units at loop level:
//
//  - parse: one unit per token lexed plus one per statement loop step, charged once per statement;
//    and one unit per UTF-16 unit of a Markdown label's inline lexing where a parser reads it
//    (flowchart Markdown strings, every mindmap and kanban label), charged before lexing; and where
//    one statement's items expand (an id list that is one token, ids × declarations or class names
//    stored), one unit per id and per item stored, one per UTF-16 unit of class text appended, and
//    one per 16 UTF-16 units of class text searched, charged before the work;
//  - plan: one unit per measure request, before measuring; a cancellation check after measuring;
//    when adapting, one unit per first-batch request before each label re-wrap, and the second
//    round's requests before measuring them, with a check after;
//  - measured text, in every family: one unit per 8 UTF-16 units of each request's text, charged as
//    the batch reaches the host's measurer (ChargedMeasurer);
//  - layout: nodes + edges for cycle breaking and ranking; the layer graph's size; each ordering
//    sweep pair the layer graph's size, and each crossing count the square of each rank pair's
//    segment count; each coordinate pass the layer graph's size; nodes + edges for routing;
//  - scene: one unit per element; and one per class an element names and per declaration its style
//    reads (a class diagram's class text: one per 16 UTF-16 units).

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

    /** Units charged so far. */
    public var workUsed: Long = 0
        private set

    /** Why work stopped, or null while it may go on. Set by the first check that fails. */
    public var stopReason: StopReason? = null
        private set

    /** Asks the render to stop at its next check. */
    public fun cancel() {
        cancelRequested = true
    }

    /**
     * Charges [units] and checks for cancellation. Returns false, and sets [stopReason], when work
     * must stop: cancelled, or over the budget. Once false, always false.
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
        return true
    }

    override fun toString(): String = "Control(workBudget=$workBudget, workUsed=$workUsed, stopReason=$stopReason)"

    public companion object {
        /** No work cap. */
        public const val UNLIMITED: Long = Long.MAX_VALUE
    }
}
