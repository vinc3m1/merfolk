// Cancellation and work budgets: stable tier. Port changes line by line to Control.kt.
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
//    unit takes about the corpus's median time per unit (PeleLayout.swift, `Weight`);
//  - scene: one unit per element; and one per class an element names and per declaration its style
//    reads (a class diagram's class text: one per 16 UTF-16 units; a requirement diagram's
//    declarations: one per 32, and one per declaration unlike the one before it in each distinct list
//    resolved), charged before they are read and
//    checked every 4,096 as they are (StyleChecks); one per 16 UTF-16 units of a spoken label that
//    repeats a long text on every element (CutText), as it is built. Work charged in one step before
//    a loop of thousands (a packet's rows, an axis's ticks, a state's descriptions, a C4 diagram's
//    elements) checks inside the loop.
//
// Swift notes: Kotlin's `Long` is `Int` here (64-bit on every supported platform). Kotlin's
// `@Volatile` cancel flag is a lock: `cancel()` may come from any thread, and Swift 6 has no
// unsynchronized shared state. The lock also guards the counters, so `workUsed` and `stopReason` may
// be read from any thread.

#if canImport(os)
import os
#elseif canImport(Synchronization)
import Synchronization
#endif

/// Why work stopped early.
public enum StopReason: Hashable, Sendable {
    /// ``Control/cancel()`` was called, or the host's cancellation check returned true.
    case cancelled

    /// More than ``Control/workBudget`` units were charged.
    case workBudget
}

/// Lets a host stop one render: parse, then measure, layout and scene. Make one per render; it is not
/// reusable once stopped. A result cut short is never cached.
///
/// ``cancel()`` may be called from any thread. `isCancelled` is called on the render thread at every
/// check, so it must be cheap (for example `{ Task.isCancelled }`, which reads the cancellation of the
/// task that runs the render).
public final class Control: Sendable, CustomStringConvertible {
    /// No work cap.
    public static let unlimited: Int = Int.max

    /// The work budget of one render in merfolk's views, unless the host sets another
    /// (`MermaidConfiguration.workBudget`), and of ``Merfolk/validate(_:)``: the one limit that decides
    /// whether a diagram fails (`MF3004`), the same on every device. 1,000,000 units: about 6 to 8
    /// seconds of work on an A53-class Android phone at API 24 and 1.5 on an iPhone 8, at least twenty
    /// times the largest Mermaid-harvested or chat-sized diagram and three times merfolk's largest
    /// fixture (docs/design/2026-12-01-render-limits.md, "Sizing the budget").
    public static let defaultWorkBudget: Int = 1_000_000

    /// Most work units the render may use; ``unlimited`` for no cap. Units are deterministic: the same
    /// source and inputs use the same units in Kotlin and Swift.
    public let workBudget: Int

    private let isCancelled: (@Sendable () -> Bool)?

    private struct State {
        var cancelRequested = false
        var workUsed = 0
        var stopReason: StopReason?
        // The end of the optional work running now (`openShare`): a charge past it returns false
        // without stopping the render. `unlimited` outside optional work.
        var ceiling = Control.unlimited
        var optionalCut = false
    }

    #if canImport(os)
    private let state = OSAllocatedUnfairLock(initialState: State())
    #else
    private let state = Mutex(State())
    #endif

    /// - Precondition: `workBudget` is not negative (Kotlin throws `IllegalArgumentException`).
    public init(workBudget: Int = Control.unlimited, isCancelled: (@Sendable () -> Bool)? = nil) {
        precondition(workBudget >= 0, "workBudget must not be negative, was \(workBudget)")
        self.workBudget = workBudget
        self.isCancelled = isCancelled
    }

    /// Units charged so far. May be read from any thread.
    public var workUsed: Int { state.withLock { $0.workUsed } }

    /// Why work stopped, or nil while it may go on. Set by the first check that fails. May be read from any thread.
    public var stopReason: StopReason? { state.withLock { $0.stopReason } }

    /// Asks the render to stop at its next check.
    public func cancel() {
        state.withLock { $0.cancelRequested = true }
    }

    /// Charges `units` and checks for cancellation. Returns false, and sets ``stopReason``, when work
    /// must stop: cancelled, or over the budget; once it has, always false. Inside optional work
    /// (`openShare`) it also returns false past the share's end, without setting ``stopReason``: that
    /// optional work ends, and the render goes on.
    package func charge(_ units: Int) -> Bool {
        // Kotlin's order: stopped, then charge, then `cancelRequested || check()`. The host's check
        // runs outside the lock (it is the host's code), and only when Kotlin would call it.
        let (stopped, requested) = state.withLock { ($0.stopReason != nil, $0.cancelRequested) }
        if stopped { return false }
        let hostCancelled = !requested && (isCancelled?() ?? false)
        let budget = workBudget
        return state.withLock { s in
            if s.stopReason != nil { return false }
            s.workUsed = units > Control.unlimited - s.workUsed ? Control.unlimited : s.workUsed + units
            if s.cancelRequested || hostCancelled {
                s.stopReason = .cancelled
                return false
            }
            if s.workUsed > budget {
                s.stopReason = .workBudget
                return false
            }
            if s.workUsed > s.ceiling {
                s.optionalCut = true
                return false
            }
            return true
        }
    }

    /// Whether optional work stopped at the end of its share: the scene notes it (`MF3013`).
    var optionalCut: Bool { state.withLock { $0.optionalCut } }

    /// Where optional work that starts now must end: halfway from ``workUsed`` to the budget, or to the
    /// end of the optional work it is part of; ``unlimited`` when there is no budget. Half, so that the
    /// work that must follow it (positions and routes, the scene) has at least as much left as the
    /// optional work had, whatever the diagram.
    func shareEnd() -> Int {
        let budget = workBudget
        return state.withLock { s in
            let top = s.ceiling < budget ? s.ceiling : budget
            if top == Control.unlimited { return Control.unlimited }
            return s.workUsed + (top - s.workUsed) / 2
        }
    }

    /// Starts optional work that ends at `end` (a `shareEnd()` taken earlier): until `closeShare`,
    /// ``charge(_:)`` returns false once more than `end` units are used. Returns what to pass to
    /// `closeShare`.
    func openShare(_ end: Int) -> Int {
        state.withLock { s in
            let previous = s.ceiling
            s.ceiling = end
            return previous
        }
    }

    /// Ends the optional work `openShare` started; `previous` is what it returned.
    func closeShare(_ previous: Int) {
        state.withLock { $0.ceiling = previous }
    }

    /// Notes that optional work stopped at the end of its share without passing it.
    func noteCut() {
        state.withLock { $0.optionalCut = true }
    }

    public var description: String {
        let s = state.withLock { $0 }
        let reason = s.stopReason.map { "\($0)" } ?? "nil"
        return "Control(workBudget=\(workBudget), workUsed=\(s.workUsed), stopReason=\(reason))"
    }
}
