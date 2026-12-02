// The render loop of MermaidUIView (and so of the SwiftUI MermaidView): which source to show, its
// content identity, and one render in flight at a time. Mirrors merfolk-android's MermaidRenderLoop.kt.
#if canImport(UIKit)
import Foundation
@_spi(Preview) import MerfolkCore

/// What the loop needs from its view.
@MainActor
protocol MermaidRenderLoopHost: AnyObject {
    /// The measurer for new renders.
    var renderMeasurer: CoreTextMeasurer { get }
    /// The style for new renders (its font size is in the scene cache key).
    var renderStyle: MermaidStyle { get }
    /// What the view's width asks of the layout now, or nil while it waits for a width.
    var renderTarget: MermaidLayoutTarget? { get }
    /// Whether a render may start now: the view is in a window (the loop renders on ``MermaidRenderLoop/attach()``).
    var canRender: Bool { get }
    /// ``MermaidRenderLoop/state`` changed from `old`.
    func renderStateChanged(from old: MermaidState)
    /// ``MermaidRenderLoop/isDrawing`` changed while a diagram (or a failure) is shown; for a placeholder,
    /// ``renderStateChanged(from:)`` says so, its state carrying ``MermaidState/isDrawing``.
    func renderDrawingChanged()
    /// New content starts: the view goes back to its initial fit. Called before the loop forgets the old
    /// content, so ``MermaidRenderLoop/source``, ``MermaidRenderLoop/contentID`` and
    /// ``MermaidRenderLoop/givenDiagram`` are still the old content's.
    func renderContentChanged()
}

/// The render loop of one view. Main thread only; the parse and the layout run on the render queue.
///
/// - ``setSource(_:isComplete:contentID:)`` is cheap. A complete source whose parse is cached (seen
///   before: a list row scrolled back) is taken on the spot, and a cached diagram for it is shown on the
///   same frame. Anything else is parsed by the next render, off the main thread; only the newest source
///   is parsed, and a complete one skipped ends its stream.
/// - One render: the parse, then the placeholder's estimate on the main thread, then the layout, under
///   one work budget (``RenderLimits``), the one limit that fails a diagram. Over it, a complete source
///   fails (`MF3004`, remembered with the budget, so not worked on again); a streaming one keeps what is
///   on screen, and the loop stops trying new prefixes until the text is complete or half as long
///   again. The clock only
///   reports: a render not back after a second shows ``isDrawing`` (a placeholder says so in its state),
///   and the backstop stops one after 30 seconds of its threads' CPU time (`MF3014`, a bug), whose source
///   is tried again on the next restart or attach, unless a newer source came first. The same source
///   again is nothing new.
/// - New content (a new content id, or with none a source that does not continue the last) starts a new
///   ``MermaidStream``: the render in flight is dropped and the state is a placeholder at once, so nothing
///   of the previous content is shown, read out or tapped, even if the new source fails.
/// - ``setDiagram(_:contentID:)`` shows a diagram the host already has: new content, ready at once, with
///   no source to parse and nothing to lay out, unless it is of the same stream as the given diagram shown.
///   A later ``setSource(_:isComplete:contentID:)`` or ``clear()`` is new content again.
///
/// Its state is two types: ``Pending``, the sources the stream has not finished with (none given,
/// taken, waiting, parsing, out of time), and `Applied`, what is on screen as far as the layout goes
/// (nothing, a request's result for a width class, a parse failure, or a given diagram). A render goes
/// on after each wait only while it is still the loop's.
@MainActor
final class MermaidRenderLoop {
    /// Weak: a render in flight holds the loop, and must not keep a view that has gone.
    private weak var host: (any MermaidRenderLoopHost)?

    /// What the view shows now.
    private(set) var state: MermaidState = .placeholder(estimate: .zero)
    /// The source passed to ``setSource(_:isComplete:contentID:)``.
    private(set) var source = ""
    /// False while the source is still streaming in.
    private(set) var isComplete = true
    /// The content id passed to ``setSource(_:isComplete:contentID:)`` or ``setDiagram(_:contentID:)``.
    private(set) var contentID: AnyHashable?
    /// The diagram passed to ``setDiagram(_:contentID:)`` while it is shown, else nil.
    var givenDiagram: MermaidDiagram? {
        if case .given(let diagram) = applied { return diagram }
        return nil
    }
    /// Background renders started (a source shown from the caches starts none). For tests.
    private(set) var renderCount = 0
    /// True while a render this view asked for has not come back after
    /// ``RenderLimits/drawingAfterMilliseconds`` (wall time, waits for a lane included): what is shown
    /// stays, and the view shows it is still drawing. A placeholder's state says so too
    /// (``MermaidState/isDrawing``).
    private(set) var isDrawing = false
    /// Runs `work` on the main actor after `nanoseconds`, and returns what cancels it: a task that
    /// sleeps, but in tests, which give the loop a clock of their own and move it.
    var drawingTimer: @MainActor (_ nanoseconds: UInt64, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void = MermaidRenderLoop.sleepingTimer
    /// Cancels the drawing timer running now, if any.
    private var cancelDrawingTimer: (@MainActor () -> Void)?
    /// A streamed prefix ran out of the work budget in a text this long (0: none): a newer streaming
    /// source waits, keeping what is on screen, until it is complete or half as long again.
    private var overBudgetAt = 0
    /// The work budget renders and cache lookups use now.
    private var budget: Int { (limits ?? .standard).workBudget }
    /// True while a render is in flight. For tests.
    var isRendering: Bool { running != nil }
    /// The render's work budget and backstop: ``RenderLimits/standard`` (the host's
    /// ``MermaidConfiguration/workBudget``, read at each render) unless a test sets its own.
    var limits: RenderLimits?
    /// The parse and scene caches: the process's own unless a test gives the loop a pair of its own,
    /// which suites running meanwhile cannot evict. Setting them clears the loop, as a new view.
    var caches = RenderCaches.shared {
        didSet { clear() }
    }

    /// The current content's stream: a new one for each new content (``startContent()``).
    private var stream = MermaidStream()
    /// The sources given to ``setSource(_:isComplete:contentID:)`` that the stream has not finished with.
    private var pending: Pending = .empty
    /// The stream's newest request: laid out next, unless `applied` says it is on screen.
    private var request: MermaidRequest?
    /// What is on screen of the current content, as far as the layout goes.
    private var applied: Applied = .none
    /// The one render in flight, if any: its number (``renderCount`` when it started), which it checks
    /// after each wait (``isCurrent(_:_:)``), and its task.
    private var running: (id: Int, task: Task<Void, Never>)?
    /// Tests: awaited on the main actor as each phase's wait ends, before the render checks that it is
    /// still current, where a busy main queue runs other work first (a cell reused, a restart).
    var heldAtHop: (@MainActor (RenderHop) async -> Void)?

    init(host: any MermaidRenderLoopHost) {
        self.host = host
    }

    /// True when `source` with `contentID` is other content than `lastSource` with `lastID`: a different
    /// id, or with no id a source that does not start with the last one (by UTF-16 code units).
    static func isNewContent(_ lastSource: String, _ lastID: AnyHashable?, _ source: String, _ contentID: AnyHashable?) -> Bool {
        contentID != lastID || (contentID == nil && !source.utf16.starts(with: lastSource.utf16))
    }

    /// Shows `source` (see ``MermaidUIView/setSource(_:isComplete:contentID:)``). True when it is new content.
    @discardableResult
    func setSource(_ source: String, isComplete: Bool, contentID: AnyHashable?) -> Bool {
        // A given diagram has no source for this one to continue: anything after it is new content.
        let newContent = givenDiagram != nil || Self.isNewContent(self.source, self.contentID, source, contentID)
        if !newContent, !pending.isEmpty, source.utf16.elementsEqual(self.source.utf16), isComplete == self.isComplete {
            // Nothing new: SwiftUI sets the same source on every update. One that failed is not parsed
            // again; one that ran out of time is tried again on the next restart or attach.
            return false
        }
        if newContent { dropContent() }
        self.contentID = contentID
        self.source = source
        self.isComplete = isComplete
        pending = pending.given(source, isComplete: isComplete)
        let str = stream
        // A source seen before is taken from the parse cache here, and its diagram shown if cached.
        submit()
        // Not parsed yet: the placeholder's height is guessed from the text (no parse, a bounded read),
        // so a list row has a height on its first frame and a list lays out only the rows that fit. The
        // parse's estimate replaces it, then the diagram. New content starts from that placeholder, on
        // this frame: nothing of the old content stays on screen. (Unless the host set other content
        // from a state change meanwhile, which showed its own.)
        if request == nil && stream === str {
            let guess = EstimatedSize.ofText(self.source)
            var isPlaceholder = false
            var shown = false
            if case .placeholder(let estimate, let drawing) = state {
                isPlaceholder = true
                shown = estimate == guess && drawing == isDrawing
            }
            if !shown && (newContent || isPlaceholder) { show(.placeholder(estimate: guess)) }
        }
        return newContent
    }

    /// True when `diagram`, given after `shown`, is the same content: the same object, or a diagram of
    /// the same stream (its lineage, which the diagrams one source gives as it streams in share, as a
    /// growing source is one content). A headless render's diagrams have no stream (lineage 0): each is
    /// content of its own. As Compose's `ContentKey.Given`.
    static func continues(_ diagram: MermaidDiagram, after shown: MermaidDiagram) -> Bool {
        shown === diagram || (diagram.lineage != 0 && diagram.lineage == shown.lineage)
    }

    /// Shows `diagram` as it was laid out (see ``MermaidUIView/setDiagram(_:contentID:)``): ready at once,
    /// with no parse, no render and no placeholder; ``source`` is "" and ``isComplete`` true. It is new
    /// content unless it continues the given diagram shown (``continues(_:after:)``) with an equal
    /// `contentID`: the render in flight is dropped, and none starts until a
    /// ``setSource(_:isComplete:contentID:)``. The same diagram again changes nothing; another of the same
    /// stream is shown as a source that grows is, keeping the zoom. True when it is new content.
    @discardableResult
    func setDiagram(_ diagram: MermaidDiagram, contentID: AnyHashable?) -> Bool {
        if let shown = givenDiagram, contentID == self.contentID, Self.continues(diagram, after: shown) {
            if shown !== diagram {
                applied = .given(diagram)
                show(.ready(diagram))
            }
            return false
        }
        dropContent()
        // Recorded before the host hears of it, since it may set other content from there.
        applied = .given(diagram)
        self.contentID = contentID
        source = ""
        isComplete = true
        show(.ready(diagram))
        return true
    }

    /// Nothing to show, as a new view: no source, no content id, no diagram, no render in flight.
    func clear() {
        startContent(.zero)
        source = ""
        isComplete = true
        contentID = nil
    }

    /// New content: a new stream, nothing of the old one on screen; a placeholder with `estimate`.
    private func startContent(_ estimate: EstimatedSize) {
        dropContent()
        if case .placeholder(let shown, false) = state, shown == estimate { return }
        show(.placeholder(estimate: estimate))
    }

    /// Drops the current content: the render in flight, the stream and what is on screen. The host hears of
    /// it first, while ``source``, ``contentID`` and ``givenDiagram`` are still the old content's.
    private func dropContent() {
        running?.task.cancel()
        running = nil
        stopDrawing(notify: false)
        host?.renderContentChanged()
        stream = MermaidStream(shared: caches.parses)
        pending = .empty
        request = nil
        applied = .none
        overBudgetAt = 0
    }

    /// Shows the newest source for the current width class: at once when nothing needs parsing or laying
    /// out (a source seen before), else by a render after the one in flight.
    func submit() {
        if running != nil { return }  // one in flight; it submits again when it is done
        // A complete source whose parse is cached: the stream takes it here, with that parse and no wait
        // (unless a cancelled render still holds the stream), so a diagram seen before draws on this
        // frame. Anything else is the render's, off the main thread.
        if let u = pending.waiting, u.isComplete, let parsed = RenderPipeline.cachedParse(u.source, budget: budget, in: caches.parses),
            let step = stream.take(u.source, parsed: parsed, afterComplete: u.afterComplete)
        {
            pending = .taken
            taken(step, str: stream)
        }
        if !parses && !showKnown() { return }
        guard host?.canRender == true else { return }  // rendered when the view is in a window
        renderCount += 1
        let id = renderCount
        let str = stream
        running = (id, Task { [weak self] in await self?.render(str, id) })
        startDrawing()
    }

    /// True when the next render parses a source: one waits, and it is not a streamed prefix held back over the budget.
    private var parses: Bool {
        guard let u = pending.waiting else { return false }
        return !heldOverBudget(u)
    }

    /// `u` is a streaming source within half again the length of the text whose prefix ran out of the work budget.
    private func heldOverBudget(_ u: SourceUpdate) -> Bool {
        !u.isComplete && overBudgetAt > 0 && u.source.utf16.count * 2 < overBudgetAt * 3
    }

    /// A render is out: ``isDrawing`` in ``RenderLimits/drawingAfterMilliseconds`` unless it comes back first.
    private func startDrawing() {
        if isDrawing { return }
        cancelDrawingTimer?()
        cancelDrawingTimer = drawingTimer(RenderLimits.drawingAfterMilliseconds * 1_000_000) { [weak self] in self?.drawingNow() }
    }

    /// The drawing timer: the render is still out, so the view says it is drawing.
    private func drawingNow() {
        cancelDrawingTimer = nil
        if running == nil || isDrawing { return }
        isDrawing = true
        if case .placeholder(let estimate, _) = state { show(.placeholder(estimate: estimate, isDrawing: true)) } else { host?.renderDrawingChanged() }
    }

    /// No render is out: ``isDrawing`` off, and the timer stopped. `notify`: the host hears of it (not for
    /// new content, which shows a placeholder of its own).
    private func stopDrawing(notify: Bool = true) {
        cancelDrawingTimer?()
        cancelDrawingTimer = nil
        if !isDrawing { return }
        isDrawing = false
        if !notify { return }
        if case .placeholder(let estimate, let drawing) = state {
            if drawing { show(.placeholder(estimate: estimate)) }
        } else {
            host?.renderDrawingChanged()
        }
    }

    /// The default drawing timer: a task on the main actor that sleeps, cancelled by cancelling it.
    static func sleepingTimer(_ nanoseconds: UInt64, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void {
        let task = Task { @MainActor in
            try? await Task.sleep(nanoseconds: nanoseconds)
            if !Task.isCancelled { work() }
        }
        return { task.cancel() }
    }

    /// The measurer, font size or adaptation changed: stop the render in flight and render the newest
    /// source again.
    func restart() {
        cancel()
        if case .result = applied { applied = .none }
        submit()
    }

    /// The view is in a window again: renders what is waiting, and what ran out of time.
    func attach() {
        pending = pending.retried()
        // The layout that ran out of time is on screen as a failure: it is laid out again.
        if case .result(_, _, timedOut: true) = applied { applied = .none }
        submit()
    }

    /// Stops the render in flight (inside the core, at its next check), when the view leaves its window.
    /// A source it had taken and not finished goes back to wait for the next render, as does a source
    /// whose parse the backstop stopped.
    func cancel() {
        running?.task.cancel()
        running = nil
        stopDrawing()
        pending = pending.dropped()
    }

    /// `str` took a source and gave `step`: its request, or for `.unchanged` the stream's newest one when
    /// the loop has not seen it. A render cancelled after its stream took the source (a detach while its
    /// parse was done but not yet back on the main actor, which a busy main queue makes likely) left the
    /// request in the stream alone; the same source taken again, by the next render or from the parse
    /// cache in ``submit()`` on attach, is then unchanged. Without this the loop had no request, rendered
    /// nothing and kept its placeholder for good.
    private func taken(_ step: MermaidStream.Step, str: MermaidStream) {
        switch step {
        case .render(let r):
            newRequest(r)
        case .unchanged:
            if let newest = str.current, newest.sequence > (request?.sequence ?? 0) { newRequest(newest) }
        case .stopped:
            break
        }
    }

    /// The stream gave `r`, newer than `request`: a parse failure on screen no longer stops its layout.
    private func newRequest(_ r: MermaidRequest) {
        request = r
        if case .parseFailure = applied { applied = .none }
    }

    /// Shows what is known for the newest request without a layout: a placeholder, an error or a cached
    /// diagram. True when it still needs a render for the current width class.
    private func showKnown() -> Bool {
        guard let req = request, let host else { return false }
        if case .parseFailure = applied { return false }  // the newest source's failure is on screen
        guard let target = host.renderTarget else {
            // Laid out for a width not known yet: the placeholder until there is one.
            let pending = MermaidRendering.pending(req, current: state)
            if pending != state { show(pending) }
            return false
        }
        if case .result(let sequence, let shownTarget, _) = applied, req.sequence <= sequence, target == shownTarget { return false }
        if let known = MermaidRendering.peek(req, measurer: host.renderMeasurer, style: host.renderStyle, current: state, target: target, cache: caches.scenes, budget: budget) {
            apply(req, target, known, timedOut: false)
            return false
        }
        let pending = MermaidRendering.pending(req, current: state, target: target)
        if pending != state { show(pending) }
        return true
    }

    /// True while the render `id`, started for `str`, is still the loop's: new content, a restart and a
    /// detach drop it (and cancel its task). One dropped changes nothing more; whoever dropped it decides
    /// what is next. The core's own cancellation check runs on the render queue, before the hop back to
    /// the main actor, where the loop may have dropped the render meanwhile: so this is checked after
    /// every wait.
    private func isCurrent(_ id: Int, _ str: MermaidStream) -> Bool {
        !Task.isCancelled && running?.id == id && stream === str
    }

    /// The render in flight, number `id`, for `str` (the content it was started for): the parse of the
    /// newest source on the render queue, then the placeholder's estimate, then the layout on the render
    /// queue, all under one work budget and backstop. After each wait, and after each state change the
    /// host hears of (it may set another source from there), it goes on only while it is current.
    private func render(_ str: MermaidStream, _ id: Int) async {
        // A task starts on a later turn of the main queue: one dropped before it started (a new
        // content, a restart) must not take the source its successor is for.
        guard isCurrent(id, str) else { return }
        let rc = RenderControl(limits ?? .standard)
        do {
            if case .waiting(let taken) = pending, !heldOverBudget(taken) {
                pending = .parsing(taken, next: nil)
                let step = try await MermaidRendering.updateStream(str, taken, rc)
                await heldAtHop?(.parse)
                guard isCurrent(id, str) else { return }
                // Stopped by the backstop: a complete source fails; a streaming one waits for more. Over the
                // budget, a complete source fails (its request says so); a streaming prefix holds the next
                // ones back until the text has grown by half.
                var timedOut = false
                if case .stopped = step {
                    timedOut = taken.isComplete && rc.backstopped
                    if !taken.isComplete && rc.control.stopReason == .workBudget { overBudgetAt = taken.source.utf16.count }
                } else {
                    self.taken(step, str: str)
                }
                // Stopped by the backstop (the device's time, not the diagram): tried again on the next
                // restart or attach, unless a newer source came meanwhile.
                pending = pending.parsed(timedOut: timedOut)
                if timedOut {
                    applied = .parseFailure
                    show(MermaidRendering.stopped([rc.backstopDiagnostic(taken.source)], current: state, lineage: str.lineage))
                    guard isCurrent(id, str) else { return }
                }
            }
            // With the parse done, the placeholder shows the estimate while the layout runs.
            // The view is not held while the layout runs: it may go away meanwhile.
            if showKnown(), isCurrent(id, str), let req = request, let m = host?.renderMeasurer, let st = host?.renderStyle,
                let target = host?.renderTarget
            {
                let next = try await MermaidRendering.renderState(req, m, st, state, target, rc, cache: caches.scenes)
                await heldAtHop?(.layout)
                guard isCurrent(id, str), let now = host else { return }
                // A streamed prefix over the budget holds the next ones back; one within it lets them go.
                if !req.isComplete {
                    switch rc.control.stopReason {
                    case .workBudget: overBudgetAt = req.source.utf16.count
                    case nil: overBudgetAt = 0
                    case .cancelled: break
                    }
                }
                // A render for a width class the view has left is dropped; the newest one follows.
                if m.fingerprint == now.renderMeasurer.fingerprint && !now.renderStyle.changesLayout(from: st) && target == now.renderTarget {
                    // Stopped by the backstop (the device's time, not the diagram): laid out again on the next restart or attach.
                    apply(req, target, next, timedOut: rc.backstopped)
                }
            }
        } catch {
            // Cancelled: whoever cancelled it has dropped it (perhaps for a new one) and decides what is next.
            return
        }
        guard isCurrent(id, str) else { return }
        running = nil
        stopDrawing()
        submit()
    }

    /// Shows `newState`, the result of `req` for `target`, unless a newer one is on screen.
    private func apply(_ req: MermaidRequest, _ target: MermaidLayoutTarget, _ newState: MermaidState, timedOut: Bool) {
        // A newer request is on screen already, or this one for this width class.
        if case .result(let sequence, let shownTarget, _) = applied, req.sequence < sequence || (req.sequence == sequence && target == shownTarget) {
            return
        }
        // Recorded before the host hears of it, since it may set another source from there.
        applied = .result(sequence: req.sequence, target: target, timedOut: timedOut)
        if newState != state { show(newState) }
    }

    /// Shows `newState`; a placeholder while ``isDrawing`` says so.
    private func show(_ newState: MermaidState) {
        let old = state
        if isDrawing, case .placeholder(let estimate, false) = newState {
            state = .placeholder(estimate: estimate, isDrawing: true)
        } else {
            state = newState
        }
        host?.renderStateChanged(from: old)
    }

    typealias SourceUpdate = MermaidRendering.SourceUpdate

    /// The sources given to ``MermaidRenderLoop/setSource(_:isComplete:contentID:)`` that the stream has
    /// not finished with: one render at a time parses the newest, and a newer source replaces one that
    /// only waits or ran out of time. Each transition is a function, so that the loop and its tests read
    /// the same rules.
    enum Pending {
        /// No source given to this content yet.
        case empty
        /// The stream has taken every source given.
        case taken
        /// The source waits for the next render, which parses it.
        case waiting(SourceUpdate)
        /// The render in flight took the source and is parsing it; `next`, given meanwhile, waits for the
        /// render after it.
        case parsing(SourceUpdate, next: SourceUpdate?)
        /// The complete source's parse ran out of time and its failure is on screen: tried again on the
        /// next restart or attach.
        case timedOut(SourceUpdate)

        var isEmpty: Bool {
            if case .empty = self { return true }
            return false
        }

        /// The source that waits, if any.
        var waiting: SourceUpdate? {
            if case .waiting(let u) = self { return u }
            return nil
        }

        /// `source` given: it waits for a render. Only the newest is parsed: one it replaces that the
        /// stream never took ends its stream if it was complete. One that ran out of time is obsolete.
        func given(_ source: String, isComplete: Bool) -> Pending {
            let update = SourceUpdate(source: source, isComplete: isComplete, afterComplete: false)
            switch self {
            case .waiting(let skipped): return .waiting(update.after(skipped))
            case .parsing(let taken, let next): return .parsing(taken, next: next.map { update.after($0) } ?? update)
            case .empty, .taken, .timedOut: return .waiting(update)
            }
        }

        /// The parse of the source in flight is done; `timedOut`: it ran out of time.
        func parsed(timedOut: Bool) -> Pending {
            guard case .parsing(let taken, let next) = self else { return self }
            if let next { return .waiting(next) }
            return timedOut ? .timedOut(taken) : .taken
        }

        /// The render in flight is dropped before it is done (a detach, a restart): its source waits
        /// again, unless a newer one came, which then ends the stream if the dropped one would have. A
        /// source that ran out of time waits again too.
        func dropped() -> Pending {
            switch self {
            case .parsing(let taken, let next): return .waiting(next.map { $0.after(taken) } ?? taken)
            case .timedOut(let u): return .waiting(u)
            case .empty, .taken, .waiting: return self
            }
        }

        /// The view is back: a source that ran out of time is tried again.
        func retried() -> Pending {
            if case .timedOut(let u) = self { return .waiting(u) }
            return self
        }
    }

    /// What is on screen of the current content, as far as the layout goes.
    private enum Applied {
        /// No layout of the newest request is on screen: new content, a restart, or one to lay out again.
        case none
        /// The result of request `sequence`, laid out for `target`. `timedOut`: the layout ran out of time
        /// and its failure is on screen: laid out again on the next restart or attach.
        case result(sequence: Int, target: MermaidLayoutTarget, timedOut: Bool)
        /// The newest source's parse failed (out of time), and its failure is on screen: nothing is laid
        /// out until a newer request.
        case parseFailure
        /// The diagram given by ``MermaidRenderLoop/setDiagram(_:contentID:)`` is on screen: no source, no
        /// request, nothing to lay out.
        case given(MermaidDiagram)
    }
}

/// Where a render waits for the main actor (``MermaidRenderLoop/heldAtHop``): after its parse, after its layout.
enum RenderHop: Sendable {
    case parse
    case layout
}

extension MermaidRendering.SourceUpdate {
    /// This source, given after `skipped`, which the stream never took: one that was complete, or came
    /// after one that was, ends its stream.
    fileprivate func after(_ skipped: Self) -> Self {
        Self(source: source, isComplete: isComplete, afterComplete: afterComplete || skipped.isComplete || skipped.afterComplete)
    }
}
#endif
