package com.makeramen.merfolk.android

import android.os.Handler
import android.os.Looper
import com.makeramen.merfolk.android.MermaidRendering.SourceUpdate
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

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
 *   one work budget ([RenderLimits]), the one limit that fails a diagram. Over it, a complete source
 *   fails (`MF3004`, remembered with the budget, so not worked on again); a streaming one keeps what
 *   is on screen, and the loop stops trying new prefixes until the text is complete or half as long
 *   again. The clock only reports: a render not back after a second shows [isDrawing] (a placeholder
 *   says so in its state), and the backstop stops one after 30 seconds of its threads' CPU time
 *   (`MF3014`, a bug), whose source is tried again on the next restart or attach, unless a newer
 *   source came first. The same source again is nothing new.
 * - New content (a new content id, or with none a source that does not continue the last) starts a
 *   new [MermaidStream]: the render in flight is dropped and the state is a placeholder at once, so
 *   nothing of the previous content is shown, read out or tapped, even if the new source fails.
 * - [setDiagram] shows a diagram the host already has, ready at once, with no source to parse and
 *   nothing to lay out: new content unless it continues the given diagram shown ([isNewDiagram]: the
 *   same object, or a diagram of the same stream, with the same content id). A later [setSource] or
 *   [clear] is new content again.
 *
 * Its state is two types: [Pending], the sources the stream has not finished with (none given,
 * taken, waiting, parsing, out of time), and [Applied], what is on screen as far as the layout goes
 * (nothing, a request's result for a width class, a parse failure, or a given diagram). A render goes
 * on after each wait only while it is still the loop's.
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

        /**
         * [MermaidRenderLoop.isDrawing] changed while a diagram (or a failure) is shown; for a
         * placeholder, [stateChanged] says so, its state carrying [MermaidState.Placeholder.isDrawing].
         */
        public fun drawingChanged()

        /**
         * New content starts: the view goes back to its initial fit. Called before the loop forgets the
         * old content, so [source], [contentId] and [givenDiagram] are still the old content's.
         */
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

    /** The content id passed to [setSource] or [setDiagram]. */
    public var contentId: Any? = null
        private set

    /** The diagram passed to [setDiagram] while it is shown, else null. */
    public val givenDiagram: MermaidDiagram? get() = (applied as? Applied.Given)?.diagram

    /** Background renders started (a source shown from the caches starts none). For tests. */
    public var renderCount: Int = 0
        private set

    /** True while a render is in flight. For tests. */
    internal val isRendering: Boolean get() = job != null

    /**
     * True while a render this view asked for has not come back after [RenderLimits.DRAWING_AFTER_MS]
     * (wall time, waits for a thread included): what is shown stays, and the view shows it is still
     * drawing. A placeholder's state says so too ([MermaidState.Placeholder.isDrawing]).
     */
    public var isDrawing: Boolean = false
        private set

    /** The render's work budget and backstop: [RenderLimits.DEFAULT] (the host's [MermaidConfiguration.workBudget], read at each render) unless a test sets its own. */
    internal var limits: RenderLimits? = null

    /** The work budget renders and cache lookups use now. */
    private val budget: Long get() = (limits ?: RenderLimits.DEFAULT).workBudget

    /**
     * A streamed prefix ran out of the work budget in a text this long (0: none): a newer streaming
     * source waits, keeping what is on screen, until it is complete or half as long again.
     */
    private var overBudgetAt = 0

    /** Shows [isDrawing] once a render has been out [RenderLimits.DRAWING_AFTER_MS]; on the main looper, whose clock tests move. */
    private val drawingTimer = Runnable { drawingNow() }
    private var mainHandler: Handler? = null

    /** The current content's stream: a new one for each new content ([startContent]). */
    private var stream = MermaidStream()

    /** The sources given to [setSource] that the stream has not finished with. */
    private var pending: Pending = Pending.Empty

    /** The stream's newest request: laid out next, unless [applied] says it is on screen. */
    private var request: MermaidRequest? = null

    /** What is on screen of the current content, as far as the layout goes. */
    private var applied: Applied = Applied.None

    /** The one render in flight, if any. It checks that it still is after each wait ([isCurrent]). */
    private var job: Job? = null

    /**
     * Shows [source] (see [MermaidView.setSource] for [isComplete] and [contentId]). True when it is
     * new content.
     */
    public fun setSource(source: String, isComplete: Boolean, contentId: Any?): Boolean {
        // A given diagram has no source for this one to continue: anything after it is new content.
        val newContent = applied is Applied.Given || isNewContent(this.source, this.contentId, source, contentId)
        if (!newContent && pending !is Pending.Empty && source == this.source && isComplete == this.isComplete) {
            // Nothing new: a host that sets the same source on every bind. One that failed is not
            // parsed again; one that ran out of time is tried again on the next restart or attach.
            return false
        }
        if (newContent) dropContent()
        this.contentId = contentId
        this.source = source
        this.isComplete = isComplete
        pending = pending.given(source, isComplete)
        val str = stream
        // A source seen before is taken from the parse cache here, and its diagram shown if cached.
        submit()
        // Not parsed yet: the placeholder's height is guessed from the text (no parse, a bounded
        // read), so a list row has a height on its first frame and a list lays out only the rows that
        // fit. The parse's estimate replaces it, then the diagram. New content starts from that
        // placeholder, on this frame: nothing of the old content stays on screen. (Unless the host
        // set other content from a state change meanwhile, which showed its own.)
        if (request == null && stream === str) {
            val guess = EstimatedSize.ofText(this.source)
            val s = state
            val shown = s is MermaidState.Placeholder && s.estimate == guess && s.isDrawing == isDrawing
            if (!shown && (newContent || s is MermaidState.Placeholder)) show(MermaidState.Placeholder(guess))
        }
        return newContent
    }

    /**
     * Shows [diagram] as it was laid out (see [MermaidView.setDiagram]): ready at once, with no parse,
     * no render and no placeholder; [source] is "" and [isComplete] true. It is new content unless it
     * continues the given diagram shown ([isNewDiagram]: the same object, or the same stream's, with
     * an equal [contentId]), as a source that grows continues its stream: new content drops the
     * render in flight, and none starts until a [setSource]. True when it is new content.
     */
    public fun setDiagram(diagram: MermaidDiagram, contentId: Any?): Boolean {
        val shown = applied
        if (shown is Applied.Given && !isNewDiagram(shown.diagram, this.contentId, diagram, contentId)) {
            if (shown.diagram === diagram) return false
            // The same stream's next diagram (a host that shows a stream's diagrams itself): the same
            // content, so the zoom, a gesture in progress and a waiting tap are kept.
            applied = Applied.Given(diagram)
            show(MermaidState.Ready(diagram))
            return false
        }
        dropContent()
        // Recorded before the host hears of it, since it may set other content from there.
        applied = Applied.Given(diagram)
        this.contentId = contentId
        source = ""
        isComplete = true
        show(MermaidState.Ready(diagram))
        return true
    }

    /** Nothing to show, as a new view: no source, no content id, no diagram, no render in flight. */
    public fun clear() {
        startContent(EstimatedSize.ZERO)
        source = ""
        isComplete = true
        contentId = null
    }

    /** New content: a new stream, nothing of the old one on screen; a placeholder with [estimate]. */
    private fun startContent(estimate: EstimatedSize) {
        dropContent()
        val s = state
        if (s !is MermaidState.Placeholder || s.estimate != estimate || s.isDrawing) show(MermaidState.Placeholder(estimate))
    }

    /**
     * Drops the current content: the render in flight, the stream and what is on screen. The host
     * hears of it first, while [source], [contentId] and [givenDiagram] are still the old content's.
     */
    private fun dropContent() {
        job?.cancel()
        job = null
        stopDrawing(notify = false)
        host.contentChanged()
        stream = MermaidStream()
        pending = Pending.Empty
        request = null
        applied = Applied.None
        overBudgetAt = 0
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
        val u = (pending as? Pending.Waiting)?.update
        val parsed = if (u != null && u.isComplete) RenderPipeline.cachedParse(u.source, budget) else null
        if (u != null && parsed != null) {
            val step = stream.take(u.source, parsed, u.afterComplete)
            if (step != null) {
                pending = Pending.Taken
                taken(step, stream)
            }
        }
        if (!parses() && !showKnown()) return
        val str = stream
        val launched = host.launch { render(str) } ?: return // rendered on attach
        renderCount++
        // A render that finished at once has already cleared itself.
        if (launched.isActive) {
            job = launched
            startDrawing()
        }
    }

    /** True when the next render parses a source: one waits, and it is not a streamed prefix held back over the budget. */
    private fun parses(): Boolean {
        val w = pending as? Pending.Waiting ?: return false
        return !heldOverBudget(w.update)
    }

    /** [u] is a streaming source within half again the length of the text whose prefix ran out of the work budget. */
    private fun heldOverBudget(u: SourceUpdate): Boolean =
        !u.isComplete && overBudgetAt > 0 && u.source.length.toLong() * 2 < overBudgetAt.toLong() * 3

    /** A render is out: [isDrawing] in [RenderLimits.DRAWING_AFTER_MS] unless it comes back first. */
    private fun startDrawing() {
        if (isDrawing) return
        val handler = mainHandler ?: Handler(Looper.getMainLooper()).also { mainHandler = it }
        handler.removeCallbacks(drawingTimer)
        handler.postDelayed(drawingTimer, RenderLimits.DRAWING_AFTER_MS)
    }

    /** The drawing timer: the render is still out, so the view says it is drawing. */
    private fun drawingNow() {
        if (job == null || isDrawing) return
        isDrawing = true
        val s = state
        if (s is MermaidState.Placeholder) show(MermaidState.Placeholder(s.estimate, true)) else host.drawingChanged()
    }

    /**
     * No render is out: [isDrawing] off, and the timer stopped. [notify]: the host hears of it (not
     * for new content, which shows a placeholder of its own).
     */
    private fun stopDrawing(notify: Boolean = true) {
        mainHandler?.removeCallbacks(drawingTimer)
        if (!isDrawing) return
        isDrawing = false
        if (!notify) return
        val s = state
        if (s is MermaidState.Placeholder) {
            if (s.isDrawing) show(MermaidState.Placeholder(s.estimate, false))
        } else {
            host.drawingChanged()
        }
    }

    /** The measurer, font size or adaptation changed: stop the render in flight and render the newest source again. */
    public fun restart() {
        cancel()
        if (applied is Applied.Result) applied = Applied.None
        submit()
    }

    /** The view is in a window (or composed) again: renders what is waiting, and what ran out of time. */
    public fun attach() {
        pending = pending.retried()
        val shown = applied
        // The layout that ran out of time is on screen as a failure: it is laid out again.
        if (shown is Applied.Result && shown.timedOut) applied = Applied.None
        submit()
    }

    /**
     * Stops the render in flight (inside the core, at its next check), when the view leaves its window.
     * A source it had taken and not finished goes back to wait for the next render, as does a source
     * whose parse the backstop stopped.
     */
    public fun cancel() {
        job?.cancel()
        job = null
        stopDrawing()
        pending = pending.dropped()
    }

    /**
     * A render ran out of memory outside the render's own checks: it fails, and the loop goes on. Its
     * failure stays on screen as a parse that ran out of memory does: a restart or an attach does not
     * lay out an older request over it, and a newer source replaces it.
     */
    public fun renderFailed() {
        job = null
        stopDrawing()
        pending = pending.failed()
        RenderPipeline.clearCache()
        // A given diagram has no render of its own: one dropped for it does not fail it.
        if (isComplete && applied !is Applied.Given) {
            // Recorded before the host hears of it, since it may set another source from there.
            applied = Applied.ParseFailure
            show(MermaidRendering.stopped(listOf(MermaidRendering.outOfMemory()), state, stream.lineage))
        }
    }

    /**
     * [str] took a source and gave [step]: its request, or for [MermaidStream.Step.Unchanged] the
     * stream's newest one when the loop has not seen it. A render cancelled after its stream took the
     * source (a detach while its parse was done but not yet back on the main thread, which a busy
     * main thread makes likely) left the request in the stream alone; the same source taken again,
     * by the next render or from the parse cache on attach, is then unchanged. Without this the
     * loop had no request, rendered nothing and kept its placeholder for good.
     */
    private fun taken(step: MermaidStream.Step, str: MermaidStream) {
        when (step) {
            is MermaidStream.Step.Render -> newRequest(step.request)
            MermaidStream.Step.Unchanged -> {
                val newest = str.current
                if (newest != null && newest.sequence > (request?.sequence ?: 0L)) newRequest(newest)
            }
            MermaidStream.Step.Stopped, is MermaidStream.Step.Failed -> {}
        }
    }

    /** The stream gave [r], newer than [request]: a parse failure on screen no longer stops its layout. */
    private fun newRequest(r: MermaidRequest) {
        request = r
        if (applied === Applied.ParseFailure) applied = Applied.None
    }

    /**
     * Shows what is known for the newest request without a layout: a placeholder, an error or a
     * cached diagram. True when it still needs a render for the current width class.
     */
    private fun showKnown(): Boolean {
        val req = request ?: return false
        val shown = applied
        if (shown === Applied.ParseFailure) return false // the newest source's failure is on screen
        val target = host.target()
        if (target == null) {
            // Laid out for a width not known yet: the placeholder until there is one.
            val pending = MermaidRendering.pending(req, state)
            if (pending !== state) show(pending)
            return false
        }
        if (shown is Applied.Result && req.sequence <= shown.sequence && target == shown.target) return false
        val known = MermaidRendering.peek(req, host.measurer, host.style, state, target, budget)
        if (known != null) {
            apply(req, target, known, timedOut = false)
            return false
        }
        val pending = MermaidRendering.pending(req, state, target)
        if (pending !== state) show(pending)
        return true
    }

    /**
     * True while the render [self], started for [str], is still the loop's: new content, a restart and
     * a detach drop it. One dropped changes nothing more; whoever dropped it decides what is next.
     */
    private fun isCurrent(self: Job?, str: MermaidStream): Boolean = self != null && job === self && self.isActive && stream === str

    /**
     * The render in flight, for [str] (the content it was started for): the parse of the newest
     * source off the main thread, then the placeholder's estimate, then the layout off the main
     * thread, all under one work budget and backstop. After each wait, and after each state change
     * the host hears of (it may set another source from there), it goes on only while it is current.
     */
    private suspend fun render(str: MermaidStream) {
        val self = currentCoroutineContext()[Job]
        if (job == null) job = self
        val rc = RenderControl(limits ?: RenderLimits.DEFAULT) { self != null && !self.isActive }
        // Whether it is still the loop's at its end: only then does it go on to the next (MerfolkUIKit's
        // `guard isCurrent`). One dropped changes nothing more: whoever dropped it decides what is next.
        var current = false
        try {
            val waiting = pending
            if (waiting is Pending.Waiting && !heldOverBudget(waiting.update)) {
                val taken = waiting.update
                pending = Pending.Parsing(taken, null)
                val step = backOnMain { MermaidRendering.updateStream(str, taken, rc) }
                if (!isCurrent(self, str)) return
                // Stopped by the backstop: a complete source fails; a streaming one waits for more. Over
                // the budget, a complete source fails (its request says so); a streaming prefix holds
                // the next ones back until the text has grown by half.
                val timedOut = step === MermaidStream.Step.Stopped && taken.isComplete && rc.backstopped
                if (step === MermaidStream.Step.Stopped && !taken.isComplete && rc.control.stopReason == StopReason.WORK_BUDGET) {
                    overBudgetAt = taken.source.length
                }
                var failure: Diagnostic? = if (timedOut) rc.backstopDiagnostic(taken.source) else null
                if (step is MermaidStream.Step.Failed) {
                    if (taken.isComplete) failure = step.diagnostic
                } else {
                    taken(step, str)
                }
                // Stopped by the backstop (the device's time, not the diagram): tried again on the next
                // restart or attach, unless a newer source came meanwhile.
                pending = pending.parsed(timedOut)
                if (failure != null) {
                    applied = Applied.ParseFailure
                    show(MermaidRendering.stopped(listOf(failure), state, str.lineage))
                    if (!isCurrent(self, str)) return
                }
            }
            RenderFaults.at(RenderFaults.LOOP)
            // With the parse done, the placeholder shows the estimate while the layout runs.
            if (showKnown() && isCurrent(self, str)) {
                val req = request
                val target = host.target()
                if (req != null && target != null) {
                    val m = host.measurer
                    val st = host.style
                    val next = backOnMain { MermaidRendering.renderState(req, m, st, state, target, rc) }
                    if (!isCurrent(self, str)) return
                    // A streamed prefix over the budget holds the next ones back; one within it lets them go.
                    if (!req.isComplete) {
                        when (rc.control.stopReason) {
                            StopReason.WORK_BUDGET -> overBudgetAt = req.source.length
                            null -> overBudgetAt = 0
                            else -> Unit
                        }
                    }
                    // A render for a width class the view has left is dropped; the newest one follows.
                    if (next != null && m === host.measurer && !host.style.changesLayout(st) && target == host.target()) {
                        // Stopped by the backstop (the device's time, not the diagram): laid out again on the next restart or attach.
                        apply(req, target, next, timedOut = rc.backstopped)
                    }
                }
            }
            current = isCurrent(self, str)
        } finally {
            if (job === self) {
                job = null
                stopDrawing()
            }
        }
        if (current) submit()
    }

    /**
     * [work], a wait for the parse or the layout on [Dispatchers.Default], then back on the main
     * thread, however it ends. The host's dispatcher brings a render back there itself in an app
     * (`MermaidView`'s main one, a composition's); an unconfined one (the v1 Compose test rule's) went
     * on on the worker that finished the work, writing the loop's fields and the view's state there.
     */
    private suspend inline fun <T> backOnMain(work: () -> T): T = try {
        work()
    } finally {
        if (!Looper.getMainLooper().isCurrentThread) withContext(NonCancellable + Dispatchers.Main) {}
    }

    /** Shows [newState], the result of [req] for [target], unless a newer one is on screen. */
    private fun apply(req: MermaidRequest, target: MermaidLayoutTarget, newState: MermaidState, timedOut: Boolean) {
        val shown = applied
        // A newer request is on screen already, or this one for this width class.
        if (shown is Applied.Result && (req.sequence < shown.sequence || (req.sequence == shown.sequence && target == shown.target))) return
        // Recorded before the host hears of it, since it may set another source from there.
        applied = Applied.Result(req.sequence, target, timedOut)
        if (newState !== state) show(newState)
    }

    /** Shows [newState]; a placeholder while [isDrawing] says so. */
    private fun show(newState: MermaidState) {
        val old = state
        state = if (isDrawing && newState is MermaidState.Placeholder && !newState.isDrawing) MermaidState.Placeholder(newState.estimate, true) else newState
        host.stateChanged(old)
    }

    /**
     * The sources given to [setSource] that the stream has not finished with: one render at a time
     * parses the newest, and a newer source replaces one that only waits or ran out of time. Each
     * transition is a function, so that the loop and its tests read the same rules.
     */
    internal sealed class Pending {
        /** No source given to this content yet. */
        object Empty : Pending()

        /** The stream has taken every source given. */
        object Taken : Pending()

        /** [update] waits for the next render, which parses it. */
        class Waiting(val update: SourceUpdate) : Pending()

        /** The render in flight took [update] and is parsing it; [next], given meanwhile, waits for the render after it. */
        class Parsing(val update: SourceUpdate, val next: SourceUpdate?) : Pending()

        /** The complete [update]'s parse ran out of time and its failure is on screen: tried again on the next restart or attach. */
        class TimedOut(val update: SourceUpdate) : Pending()

        /**
         * [source] given: it waits for a render. Only the newest is parsed: one it replaces that the
         * stream never took ends its stream if it was complete. One that ran out of time is obsolete.
         */
        fun given(source: String, isComplete: Boolean): Pending {
            val update = SourceUpdate(source, isComplete, false)
            return when (this) {
                is Waiting -> Waiting(update.after(this.update))
                is Parsing -> Parsing(this.update, next?.let { update.after(it) } ?: update)
                Empty, Taken, is TimedOut -> Waiting(update)
            }
        }

        /** The parse of the source in flight is done; [timedOut]: it ran out of time. */
        fun parsed(timedOut: Boolean): Pending = when {
            this !is Parsing -> this
            next != null -> Waiting(next)
            timedOut -> TimedOut(update)
            else -> Taken
        }

        /**
         * The render in flight is dropped before it is done (a detach, a restart): its source waits
         * again, unless a newer one came, which then ends the stream if the dropped one would have. A
         * source that ran out of time waits again too.
         */
        fun dropped(): Pending = when (this) {
            is Parsing -> Waiting(next?.after(update) ?: update)
            is TimedOut -> Waiting(update)
            else -> this
        }

        /** The view is back: a source that ran out of time is tried again. */
        fun retried(): Pending = if (this is TimedOut) Waiting(update) else this

        /** The render in flight failed (out of memory): its source is not tried again; one given meanwhile waits. */
        fun failed(): Pending = if (this is Parsing) next?.let { Waiting(it.after(update)) } ?: Taken else this
    }

    /** What is on screen of the current content, as far as the layout goes. */
    private sealed class Applied {
        /** No layout of the newest request is on screen: new content, a restart, or one to lay out again. */
        object None : Applied()

        /**
         * The result of request [sequence], laid out for [target]. [timedOut]: the layout ran out of
         * time and its failure is on screen: laid out again on the next restart or attach.
         */
        class Result(val sequence: Long, val target: MermaidLayoutTarget, val timedOut: Boolean) : Applied()

        /**
         * The newest source failed before its layout (its parse out of time or memory, or a render out
         * of memory, [renderFailed]), and its failure is on screen: nothing is laid out until a newer request.
         */
        object ParseFailure : Applied()

        /** [diagram], given by [setDiagram], is on screen: no source, no request, nothing to lay out. */
        class Given(val diagram: MermaidDiagram) : Applied()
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

        /**
         * True when [diagram] with [contentId], given to a view, is other content than the given
         * [last] with [lastId]: a different id, or another diagram object of another stream. A
         * streamed source's diagrams share their stream's lineage as it grows, so a host that shows
         * them one by one keeps the zoom, as a view showing the source itself does; a headless
         * render's diagrams have none (lineage 0), so each is its own content.
         */
        @JvmStatic
        public fun isNewDiagram(last: MermaidDiagram, lastId: Any?, diagram: MermaidDiagram, contentId: Any?): Boolean =
            contentId != lastId || (diagram !== last && (diagram.lineage == 0L || diagram.lineage != last.lineage))
    }
}

/** This source, given after [skipped], which the stream never took: one that was complete, or came after one that was, ends its stream. */
private fun SourceUpdate.after(skipped: SourceUpdate): SourceUpdate =
    SourceUpdate(source, isComplete, afterComplete || skipped.isComplete || skipped.afterComplete)
