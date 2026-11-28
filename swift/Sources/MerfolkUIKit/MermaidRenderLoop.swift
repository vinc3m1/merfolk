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
    /// New content started: the view goes back to its initial fit.
    func renderContentChanged()
}

/// The render loop of one view. Main thread only; the parse and the layout run on the render queue.
///
/// - ``setSource(_:isComplete:contentID:)`` is cheap. A complete source whose parse is cached (seen
///   before: a list row scrolled back) is taken on the spot, and a cached diagram for it is shown on the
///   same frame. Anything else is parsed by the next render, off the main thread; only the newest source
///   is parsed, and a complete one skipped ends its stream.
/// - One render: the parse, then the placeholder's estimate on the main thread, then the layout, under
///   one deadline (2 seconds) and work budget (``RenderLimits``). Past either, a complete source fails
///   (`MF3012`, `MF3004`); a streaming one waits for more text, keeping what is on screen. The deadline
///   counts the parse's and the layout's own time, not the waits for a thread or between them; a
///   source that ran out of time is tried again on the next restart or attach.
/// - New content (a new content id, or with none a source that does not continue the last) starts a new
///   ``MermaidStream``: the render in flight is dropped and the state is a placeholder at once, so nothing
///   of the previous content is shown, read out or tapped, even if the new source fails.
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
    /// The content id passed to ``setSource(_:isComplete:contentID:)``.
    private(set) var contentID: AnyHashable?
    /// Background renders started (a source shown from the caches starts none). For tests.
    private(set) var renderCount = 0
    /// The render's deadline and work budget: ``RenderLimits/standard`` (the host's
    /// ``MermaidConfiguration/workBudget``, read at each render) unless a test sets its own.
    var limits: RenderLimits?

    /// The current content's stream: a new one for each new content (``startContent()``).
    private var stream = MermaidStream()
    /// A source given to ``setSource(_:isComplete:contentID:)`` that the stream has not taken yet.
    private var update: MermaidRendering.SourceUpdate?
    /// The update the render in flight took, put back if that render is cancelled before it is done.
    private var inFlight: MermaidRendering.SourceUpdate?
    /// A complete source whose parse ran out of time: tried again on the next restart or attach.
    private var stalled: MermaidRendering.SourceUpdate?
    /// The request on screen failed because its layout ran out of time: laid out again on the next restart or attach.
    private var layoutStalled = false
    /// The newest request, and the sequence number and layout target of the one whose result is on screen.
    private var request: MermaidRequest?
    private var appliedSequence = 0
    private var appliedTarget: MermaidLayoutTarget?
    /// The one render in flight, if any.
    private var task: Task<Void, Never>?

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
        let newContent = Self.isNewContent(self.source, self.contentID, source, contentID)
        if newContent {
            startContent()
        } else if source.utf16.elementsEqual(self.source.utf16), isComplete == self.isComplete, update != nil || request != nil || inFlight != nil {
            return false  // nothing new: SwiftUI sets the same source on every update
        }
        self.contentID = contentID
        self.source = source
        self.isComplete = isComplete
        // Only the newest source is parsed; one skipped that was complete ends its stream.
        let skipped = update
        update = MermaidRendering.SourceUpdate(
            source: source, isComplete: isComplete, afterComplete: skipped.map { $0.isComplete || $0.afterComplete } ?? false
        )
        submit()
        return newContent
    }

    /// Nothing to show, as a new view: no source, no content id, no diagram, no render in flight.
    func clear() {
        startContent()
        source = ""
        isComplete = true
        contentID = nil
    }

    /// New content: a new stream, nothing of the old one on screen.
    private func startContent() {
        task?.cancel()
        task = nil
        stream = MermaidStream()
        update = nil
        inFlight = nil
        stalled = nil
        layoutStalled = false
        request = nil
        appliedSequence = 0
        appliedTarget = nil
        host?.renderContentChanged()
        if case .placeholder(let estimate) = state, estimate == .zero { return }
        show(.placeholder(estimate: .zero))
    }

    /// Shows the newest source for the current width class: at once when nothing needs parsing or laying
    /// out (a source seen before), else by a render after the one in flight.
    func submit() {
        if task != nil { return }  // one in flight; it submits again when it is done
        // A complete source whose parse is cached: the stream takes it here, with that parse and no wait
        // (unless a cancelled render still holds the stream), so a diagram seen before draws on this
        // frame. Anything else is the render's, off the main thread.
        if let u = update, u.isComplete, let parsed = RenderPipeline.cachedParse(u.source),
            let step = stream.take(u.source, parsed: parsed, afterComplete: u.afterComplete)
        {
            update = nil
            if case .render(let r) = step { request = r }
        }
        if update == nil && !showKnown() { return }
        guard host?.canRender == true else { return }  // rendered when the view is in a window
        renderCount += 1
        let str = stream
        task = Task { [weak self] in await self?.render(str) }
    }

    /// The measurer, font size or adaptation changed: stop the render in flight and render the newest
    /// source again.
    func restart() {
        cancel()
        layoutStalled = false
        appliedSequence = 0
        appliedTarget = nil
        submit()
    }

    /// The view is in a window again: renders what is waiting.
    func attach() {
        if let back = stalled, update == nil {
            stalled = nil
            update = back
        }
        if layoutStalled {
            // The layout that ran out of time is on screen as a failure: it is laid out again.
            layoutStalled = false
            appliedSequence = 0
            appliedTarget = nil
        }
        submit()
    }

    /// Stops the render in flight (inside the core, at its next check), when the view leaves its window.
    /// A source it had taken and not finished goes back to wait for the next render, as does a source
    /// whose parse ran out of time.
    func cancel() {
        task?.cancel()
        task = nil
        let back = inFlight ?? stalled
        inFlight = nil
        stalled = nil
        guard let back else { return }
        if let waiting = update {
            update = MermaidRendering.SourceUpdate(source: waiting.source, isComplete: waiting.isComplete, afterComplete: waiting.afterComplete || back.isComplete)
        } else {
            update = back
        }
    }

    /// Shows what is known for the newest request without a layout: a placeholder, an error or a cached
    /// diagram. True when it still needs a render for the current width class.
    private func showKnown() -> Bool {
        guard let req = request, let host else { return false }
        guard let target = host.renderTarget else {
            // Laid out for a width not known yet: the placeholder until there is one.
            let pending = MermaidRendering.pending(req, current: state)
            if pending != state { show(pending) }
            return false
        }
        if req.sequence <= appliedSequence && target == appliedTarget { return false }
        if let known = MermaidRendering.peek(req, measurer: host.renderMeasurer, style: host.renderStyle, current: state, target: target) {
            apply(req, target, known)
            return false
        }
        let pending = MermaidRendering.pending(req, current: state, target: target)
        if pending != state { show(pending) }
        return true
    }

    /// The render in flight, for `str` (the content it was started for): the parse of the newest source
    /// on the render queue, then the placeholder's estimate, then the layout on the render queue, all
    /// under one deadline and work budget.
    private func render(_ str: MermaidStream) async {
        // A task starts on a later turn of the main queue: one cancelled before it started (a new
        // content, a restart) must not take the source its successor is for.
        guard !Task.isCancelled else { return }
        let rc = RenderControl(limits ?? .standard)
        do {
            if let taken = update {
                update = nil
                inFlight = taken
                let step = try await MermaidRendering.updateStream(str, taken, rc)
                inFlight = nil
                switch step {
                case .render(let r):
                    request = r
                case .unchanged:
                    // A render cancelled after its stream took the source: the stream has the request.
                    if let newest = str.current, newest.sequence > (request?.sequence ?? 0) { request = newest }
                case .stopped:
                    // Past the deadline or the budget: a complete source fails; a streaming one waits for more.
                    if taken.isComplete && rc.expired {
                        stalled = taken
                        request = nil
                        show(MermaidRendering.stopped([rc.deadlineDiagnostic()], current: state, lineage: str.lineage))
                    }
                }
            }
            // With the parse done, the placeholder shows the estimate while the layout runs.
            // The view is not held while the layout runs: it may go away meanwhile.
            if showKnown(), let req = request, let m = host?.renderMeasurer, let st = host?.renderStyle, let target = host?.renderTarget {
                let next = try await MermaidRendering.renderState(req, m, st, state, target, rc)
                // A render for a width class the view has left is dropped; the newest one follows.
                guard let now = host else { return }
                if m.fingerprint == now.renderMeasurer.fingerprint && st.fontSize == now.renderStyle.fontSize && target == now.renderTarget {
                    apply(req, target, next)
                    // Out of time (a busy device, not the diagram): tried again on the next restart or attach.
                    layoutStalled = rc.expired
                }
            }
        } catch {
            // Cancelled: whoever cancelled it has cleared `task` (perhaps for a new one) and decides what is next.
            return
        }
        guard !Task.isCancelled else { return }
        task = nil
        if stream === str { submit() }
    }

    private func apply(_ req: MermaidRequest, _ target: MermaidLayoutTarget, _ newState: MermaidState) {
        // A newer request is on screen already, or this one for this width class.
        if req.sequence < appliedSequence || (req.sequence == appliedSequence && target == appliedTarget) { return }
        appliedSequence = req.sequence
        appliedTarget = target
        if newState != state { show(newState) }
    }

    private func show(_ newState: MermaidState) {
        let old = state
        state = newState
        host?.renderStateChanged(from: old)
    }
}
#endif
