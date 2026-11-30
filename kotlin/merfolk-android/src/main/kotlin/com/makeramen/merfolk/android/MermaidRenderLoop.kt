package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext

/**
 * The render loop of one view, shared by [MermaidView] and the Compose `Mermaid()` (MerfolkUIKit's
 * `MermaidUIView` has the same loop): which source to show, its content identity, and one render in
 * flight at a time. Main thread only; the parse and the layout run on [kotlinx.coroutines.Dispatchers.Default].
 *
 * - [setSource] is cheap. A complete source whose parse is cached (seen before: a list row scrolled
 *   back) is taken on the spot, and a cached diagram for it is shown on the same frame. Anything else
 *   is parsed by the next render, off the main thread; only the newest source is parsed, and a
 *   complete one skipped ends its stream.
 * - One render: the parse, then the placeholder's estimate on the main thread, then the layout, under
 *   one deadline (2 seconds) and work budget ([RenderLimits]). Past either, a complete source fails
 *   (`MF3012`, `MF3004`); a streaming one waits for more text, keeping what is on screen. The deadline
 *   counts the parse's and the layout's own time, not the waits for a thread or between them; a
 *   source that ran out of time is tried again on the next restart or attach.
 * - New content (a new content id, or with none a source that does not continue the last) starts a
 *   new [MermaidStream]: the render in flight is dropped and the state is a placeholder at once, so
 *   nothing of the previous content is shown, read out or tapped, even if the new source fails.
 */
@MerfolkInternal
public class MermaidRenderLoop(private val host: Host) {
    /** What the loop needs from its view. */
    @MerfolkInternal
    public interface Host {
        /** The measurer for new renders. */
        public val measurer: StaticLayoutTextMeasurer

        /** The style for new renders (its font size is in the scene cache key). */
        public val style: MermaidStyle

        /** What the view's width asks of the layout now, or null while it waits for a width. */
        public fun target(): MermaidLayoutTarget?

        /** Starts [block] on the main thread in the view's scope; null when there is none yet (the loop renders on [MermaidRenderLoop.attach]). */
        public fun launch(block: suspend () -> Unit): Job?

        /** [MermaidRenderLoop.state] changed from [old]. */
        public fun stateChanged(old: MermaidState)

        /** New content started: the view goes back to its initial fit. */
        public fun contentChanged()
    }

    /** What the view shows now. */
    public var state: MermaidState = MermaidState.Placeholder()
        private set

    /** The source passed to [setSource]. */
    public var source: String = ""
        private set

    /** False while the source is still streaming in. */
    public var isComplete: Boolean = true
        private set

    /** The content id passed to [setSource]. */
    public var contentId: Any? = null
        private set

    /** Background renders started (a source shown from the caches starts none). For tests. */
    public var renderCount: Int = 0
        private set

    /** The render's deadline and work budget: [RenderLimits.DEFAULT] (the host's [MermaidConfiguration.workBudget], read at each render) unless a test sets its own. */
    internal var limits: RenderLimits? = null

    /** The current content's stream: a new one for each new content ([startContent]). */
    private var stream = MermaidStream()

    /** A source given to [setSource] that the stream has not taken yet: the next render parses it. */
    private var update: MermaidRendering.SourceUpdate? = null

    /** The update the render in flight took, put back if that render is cancelled before it is done. */
    private var inFlight: MermaidRendering.SourceUpdate? = null

    /** A complete source whose parse ran out of time: tried again on the next restart or attach. */
    private var stalled: MermaidRendering.SourceUpdate? = null

    /** The request on screen failed because its layout ran out of time: laid out again on the next restart or attach. */
    private var layoutStalled = false

    /** The newest request, and the sequence number and layout target of the one whose result is on screen. */
    private var request: MermaidRequest? = null
    private var appliedSequence = 0L
    private var appliedTarget: MermaidLayoutTarget? = null

    /** The one render in flight, if any. */
    private var job: Job? = null

    /**
     * Shows [source] (see [MermaidView.setSource] for [isComplete] and [contentId]). True when it is
     * new content.
     */
    public fun setSource(source: String, isComplete: Boolean, contentId: Any?): Boolean {
        val newContent = isNewContent(this.source, this.contentId, source, contentId)
        if (newContent) {
            startContent()
        } else if (source == this.source && isComplete == this.isComplete && (update != null || request != null || inFlight != null)) {
            return false // nothing new: a host that sets the same source on every bind
        }
        this.contentId = contentId
        this.source = source
        this.isComplete = isComplete
        // Only the newest source is parsed; one skipped that was complete ends its stream.
        val skipped = update
        update = MermaidRendering.SourceUpdate(source, isComplete, skipped != null && (skipped.isComplete || skipped.afterComplete))
        submit()
        return newContent
    }

    /** Nothing to show, as a new view: no source, no content id, no diagram, no render in flight. */
    public fun clear() {
        startContent()
        source = ""
        isComplete = true
        contentId = null
    }

    /** New content: a new stream, nothing of the old one on screen. */
    private fun startContent() {
        job?.cancel()
        job = null
        stream = MermaidStream()
        update = null
        inFlight = null
        stalled = null
        layoutStalled = false
        request = null
        appliedSequence = 0L
        appliedTarget = null
        host.contentChanged()
        val s = state
        if (s !is MermaidState.Placeholder || s.estimate != EstimatedSize.ZERO) show(MermaidState.Placeholder())
    }

    /**
     * Shows the newest source for the current width class: at once when nothing needs parsing or
     * laying out (a source seen before), else by a render after the one in flight.
     */
    public fun submit() {
        if (job != null) return // one in flight; it submits again when it is done
        // A complete source whose parse is cached: the stream takes it here, with that parse and no
        // wait (unless a cancelled render still holds the stream), so a diagram seen before draws on
        // this frame. Anything else is the render's, off the main thread.
        val u = update
        val parsed = if (u != null && u.isComplete) RenderPipeline.cachedParse(u.source) else null
        if (u != null && parsed != null) {
            val step = stream.take(u.source, parsed, u.afterComplete)
            if (step != null) {
                update = null
                (step as? MermaidStream.Step.Render)?.let { request = it.request }
            }
        }
        if (update == null && !showKnown()) return
        val str = stream
        val launched = host.launch { render(str) } ?: return // rendered on attach
        renderCount++
        // A render that finished at once has already cleared itself.
        if (launched.isActive) job = launched
    }

    /** The measurer, font size or adaptation changed: stop the render in flight and render the newest source again. */
    public fun restart() {
        cancel()
        layoutStalled = false
        appliedSequence = 0L
        appliedTarget = null
        submit()
    }

    /** The view is in a window (or composed) again: renders what is waiting. */
    public fun attach() {
        val back = stalled
        if (back != null && update == null) {
            stalled = null
            update = back
        }
        if (layoutStalled) {
            // The layout that ran out of time is on screen as a failure: it is laid out again.
            layoutStalled = false
            appliedSequence = 0L
            appliedTarget = null
        }
        submit()
    }

    /**
     * Stops the render in flight (inside the core, at its next check), when the view leaves its window.
     * A source it had taken and not finished goes back to wait for the next render, as does a source
     * whose parse ran out of time.
     */
    public fun cancel() {
        job?.cancel()
        job = null
        val back = inFlight ?: stalled
        inFlight = null
        stalled = null
        if (back != null) {
            val waiting = update
            update = if (waiting == null) back else MermaidRendering.SourceUpdate(waiting.source, waiting.isComplete, waiting.afterComplete || back.isComplete)
        }
    }

    /** A render ran out of memory outside the render's own checks: it fails, and the loop goes on. */
    public fun renderFailed() {
        job = null
        RenderPipeline.clearCache()
        if (isComplete) show(MermaidRendering.stopped(listOf(MermaidRendering.outOfMemory()), state, stream.lineage))
    }

    /**
     * Shows what is known for the newest request without a layout: a placeholder, an error or a
     * cached diagram. True when it still needs a render for the current width class.
     */
    private fun showKnown(): Boolean {
        val req = request ?: return false
        val target = host.target()
        if (target == null) {
            // Laid out for a width not known yet: the placeholder until there is one.
            val pending = MermaidRendering.pending(req, state)
            if (pending !== state) show(pending)
            return false
        }
        if (req.sequence <= appliedSequence && target == appliedTarget) return false
        val known = MermaidRendering.peek(req, host.measurer, host.style, state, target)
        if (known != null) {
            apply(req, target, known)
            return false
        }
        val pending = MermaidRendering.pending(req, state, target)
        if (pending !== state) show(pending)
        return true
    }

    /**
     * The render in flight, for [str] (the content it was started for): the parse of the newest
     * source off the main thread, then the placeholder's estimate, then the layout off the main
     * thread, all under one deadline and work budget.
     */
    private suspend fun render(str: MermaidStream) {
        val self = currentCoroutineContext()[Job]
        if (job == null) job = self
        val rc = RenderControl(limits ?: RenderLimits.DEFAULT) { self != null && !self.isActive }
        try {
            val taken = update
            if (taken != null) {
                update = null
                inFlight = taken
                val step = MermaidRendering.updateStream(str, taken, rc)
                inFlight = null
                when (step) {
                    is MermaidStream.Step.Render -> request = step.request
                    MermaidStream.Step.Unchanged -> {
                        // A render cancelled after its stream took the source: the stream has the request.
                        val newest = str.current
                        if (newest != null && newest.sequence > (request?.sequence ?: 0L)) request = newest
                    }
                    MermaidStream.Step.Stopped -> {
                        // Past the deadline or the budget: a complete source fails; a streaming one waits for more.
                        if (taken.isComplete && rc.expired) {
                            stalled = taken
                            request = null
                            show(MermaidRendering.stopped(listOf(rc.deadlineDiagnostic()), state, str.lineage))
                        }
                    }
                    is MermaidStream.Step.Failed -> if (taken.isComplete) {
                        request = null
                        show(MermaidRendering.stopped(listOf(step.diagnostic), state, str.lineage))
                    }
                }
            }
            RenderFaults.at(RenderFaults.LOOP)
            // With the parse done, the placeholder shows the estimate while the layout runs.
            if (showKnown()) {
                val req = request
                val target = host.target()
                if (req != null && target != null) {
                    val m = host.measurer
                    val st = host.style
                    val next = MermaidRendering.renderState(req, m, st, state, target, rc)
                    // A render for a width class the view has left is dropped; the newest one follows.
                    if (next != null && m === host.measurer && st.fontSize == host.style.fontSize && target == host.target()) {
                        apply(req, target, next)
                        // Out of time (a busy device, not the diagram): tried again on the next restart or attach.
                        layoutStalled = rc.expired
                    }
                }
            }
        } finally {
            if (job === self) job = null
        }
        if (stream === str) submit()
    }

    private fun apply(req: MermaidRequest, target: MermaidLayoutTarget, newState: MermaidState) {
        // A newer request is on screen already, or this one for this width class.
        if (req.sequence < appliedSequence || (req.sequence == appliedSequence && target == appliedTarget)) return
        appliedSequence = req.sequence
        appliedTarget = target
        if (newState !== state) show(newState)
    }

    private fun show(newState: MermaidState) {
        val old = state
        state = newState
        host.stateChanged(old)
    }

    @MerfolkInternal
    public companion object {
        /**
         * True when [source] with [contentId] is other content than [lastSource] with [lastId]: a
         * different id, or with no id a source that does not start with the last one.
         */
        @JvmStatic
        public fun isNewContent(lastSource: String, lastId: Any?, source: String, contentId: Any?): Boolean =
            contentId != lastId || (contentId == null && !source.startsWith(lastSource))
    }
}
