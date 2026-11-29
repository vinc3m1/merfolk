# The views' render loop: never block the UI, never show the wrong diagram

- **Date**: 2026-11-27T21:55-08:00
- **Status**: implemented in all four views (Android View, Compose, UIKit, SwiftUI), Kotlin first, then Swift; revised 2026-11-27T23:10-08:00 after the branch's review (see History)
- **Fixes**: the design review's findings 2, 3, 4 and 9 ([2026-11-27-fable-design-review.md](../research/2026-11-27-fable-design-review.md)), the owner's review's actions 1 and 6 ([2026-11-27-merfolk-astra-review.md](../research/2026-11-27-merfolk-astra-review.md)), and the robustness review's minor view items

## What was wrong

- The streaming session's parse ran on the main thread on every `setSource` that might complete a statement, and the whole prefix was parsed again for each one; the final, complete update parsed the same text the last streamed update had just parsed.
- No render had a deadline or a work budget: a slow input left a placeholder and a busy thread for as long as it took. On iOS the work ran on Swift's shared cooperative pool.
- A view kept its last good diagram behind any failure, whatever source drew it, so a recycled list row bound to another message could show (and read out, and take taps on) the previous message's diagram, indefinitely if the new one failed.
- A very tall diagram got backing stores as big as the view on iOS (the view's own `draw(_:)`, the pinned overlay, the sharp detail view), about 70 MB each at 5,000 points; on Compose its semantics boxes could ask for more than `Constraints` can hold, and crashed.
- Paths and CoreText lines were built on the main thread at first draw, by the view's current measurer (so a diagram laid out before a text-size change was drawn with the new sizes until the new layout arrived), and every op was drawn whatever the clip.
- A tap on a pinned sequence header or Gantt column hit what the band covers, not the label drawn there.

## The loop

One render loop per view: `MermaidRenderLoop` (Kotlin, internal tier, shared by `MermaidView` and the Compose `Mermaid()`; Swift, internal, inside `MermaidUIView`, which the SwiftUI view wraps). Main thread only.

- `setSource` records the newest source. If it is complete and its parse is in the parse cache, the loop fetches that parse and hands it to the stream (`MermaidStream.take`), which takes it on the spot with no parse, and if its scene is cached too the diagram is shown on that frame: a list row scrolled back draws at once, as before. The main thread only ever tries the stream's lock: when a render's parse still holds it (a cancelled one runs to its next check), the source waits for the next render instead, so the main thread never parses and never waits. Reading `MermaidStream.current` never waits either (a volatile read on Android, a lock of its own on iOS).
- Otherwise the next render takes it. One render is in flight at a time; it runs the stream's update (the parse) off the main thread, comes back to the main thread to show the placeholder's estimate, then runs measure, layout, scene and the renderer's preparation off the main thread. Only the newest source is parsed. A complete source that is skipped (a newer one came first) ends its stream, as processing it would have.
- A render cancelled before its work finished puts the source it took back, so the next render parses it; one cancelled after the stream took the source finds the stream's newest request instead.
- Android renders on `Dispatchers.Default`. iOS renders on a serial queue of its own (`RenderQueue`), so long synchronous work never holds a thread of the cooperative pool.

## The parse cache

The process-wide parse cache (64 sources, 100,000 code units) holds complete sources' parses only. A stream keeps its own newest two parses (a streamed update parses the text so far and, when they differ, its streaming cut), looks there first, and puts a complete source's parse in the shared cache when its final update comes, so the final text of a streamed reply is parsed once. Before, every streamed prefix went into the shared cache: one long reply (57 prefixes of about 2,000 code units) pushed every list row's parse out while their scenes stayed, and a row scrolled back showed a 0 x 0 placeholder and rendered again instead of drawing on its first frame. A source longer than the cache holds (more than 100,000 code units, so far past the core's 50,000-unit limit) is never looked up or kept: hashing it would read all of it, on the main thread for a cached first frame, where the core rejects it reading no more than its limit.

## Deadline and work budget

Each render (the parse, then measure, layout and scene) has a deadline of **2 seconds** of wall time and a **work budget of 50,000,000 units** (the core's `Control` units). The largest any of the 4,945 inputs of the performance gate uses is 573,861 units, so the budget is about 90 times that; the deadline is what a user would wait before taking the render for stuck. The deadline counts only the time the work takes: each phase (the parse, then measure, layout and scene; one `withContext(Dispatchers.Default)` block on Android, one block on the render queue on iOS) adds its own time, and the hop back to the main thread between them, and any wait for a thread or behind another view's render, count for nothing. (The first version started the clock with the parse and let it run through the hop and the queue, so on iOS, where every view shares the one render queue, the later rows of a list appearing at once failed normal diagrams with `MF3012`.)

Past either, the core stops at its next check. A complete source fails: `MF3012` (new, "Stopped after the render deadline of 2000 ms") or the core's `MF3004`. A streaming source keeps what is on screen and tries again with the next text, as errors are held back while streaming. A stopped result (parse or scene) is never cached, and a parse stopped mid-way resets the stream's session, so the next update parses everything again. A complete source whose parse or layout ran out of time is tried again on the next restart (a font change) or when the view is back in a window: time is the device's, not the diagram's. A source over the work budget is not: the same source would stop again.

The work budget is the host's `MermaidConfiguration.workBudget` (the public API work of the same day; 50,000,000 units unless the host sets another, null or nil for none), read at each render; the deadline is an internal constant (`RenderLimits`). `MermaidConfiguration.clearCache()` and new `limits` empty the parse cache as well as the scene cache.

The core checks its `Control` once per statement while parsing, so a single slow statement used to run to its end before the deadline could stop it (the quadratic Markdown emphasis lexing of finding 1), holding the render thread, and on iOS the shared render queue. Since the core's robustness work (merged with this loop on 2026-11-27) that no longer happens: a label is cut at 2,000 UTF-16 units before it is lexed, the lexer is near-linear, and a Markdown label's lexing is charged to the `Control`, whose every charge also checks the deadline. The deadline's code is `MF3012`; on the loop's own branch it was `MF3011`, which the label cap's `LABEL_TOO_LONG` took first.

## Content identity

A view's content is what one `MermaidStream` shows (its lineage). New content starts a new stream:

- **with a content id** (`setSource(source, isComplete, contentId)` on Android, `setSource(_:isComplete:contentID:)` on UIKit, `Mermaid(source, contentId = …)` in Compose, `MermaidView(source, contentID: …)` in SwiftUI): when the id changes;
- **without one**: when the source does not continue the previous one (does not start with it). Streaming text that grows is the same content; a different message, or an edit anywhere but the end, is new content.

On new content the render in flight is dropped, and the state is a placeholder on that frame: the previous diagram, its accessibility nodes and its tap targets are gone before anything renders, and stay gone if the new source fails. The zoom and pan go back to the initial fit by the same rule. `clear()` does all of this and forgets the source, for a list row being recycled.

Within one content nothing changes: a failed render keeps the last good diagram, as it always did (an editor's broken intermediate text keeps the diagram on screen). The rule lives in `MermaidRendering.next` and `pending` too, not only in the views: a diagram carries its stream's lineage, and it is kept behind an error, or shown while the next render runs, only for a request of the same lineage. So a host driving `MermaidRendering` itself gets the same guarantee.

Without an id, an edit in the middle of the text (an editor) is new content: the diagram goes while the edit renders, and a broken edit shows the error alone. Hosts that edit in place pass an id (the document's) to keep the last good diagram across such edits.

## Drawing

- **Prepared with the scene.** The renderer's paths (Android `Path`, iOS `CGPath`) and text (Android `StaticLayout`s for styled lines, iOS `CTLine`s) are built off the main thread right after the scene, by the measurer that measured it, and kept with the scene in the scene cache (`PreparedScene`). A diagram draws with its own preparation, so a diagram laid out before a measurer change keeps its own text sizes until its replacement arrives. A diagram that came without one (a custom host's) is prepared on its first draw, as before.
- **Culled.** Each prepared op has the box it can paint in (its outline grown by the stroke and a miter, its text box grown by a font size, a turned label's whole turning circle); ops outside the canvas's or context's clip are skipped. A zoomed-in diagram draws what shows.
- **No full-size backing stores (iOS).** `MermaidUIView` no longer draws: its background is a layer colour, the default error is a small view of its own (at most 160 points, the message cut to a few lines), and its content mode is no longer `.redraw` (which gave the layer a backing store on every bounds change). The pinned overlay is as big as what shows of the view. The zoomed diagram is rasterised within the existing pixel budget (2048 x 2048 px), and the sharp detail view covers only what shows of the view inside its scrolling parent and window, grown toward the same budget so a little scrolling needs no new drawing.
- **Compose constraints.** The semantics boxes are cut to 2^15 px a side, the layout to 2^24 px and the placeholder to what a fixed `Constraints` height can hold; a 260,000 px tall diagram used to crash with `Can't represent a width of 384 and height of 317775 in Constraints`.

## Taps on pinned bands

`DiagramFit.hitTest(diagram, x, y, tolerance, visibleLeft, visibleTop)` (both platforms; internal tier since the public API cleanup, as `DiagramFit` is) maps a tap through the pin transform first: inside the pinned header it hits the header's element at the unshifted position, inside the pinned column the column's, and the corner where they meet hits nothing; what a band covers is never hit through it.

## Smaller items

- Android: running out of memory in a render fails that render (`MF9001`, "out of memory") and empties the caches instead of crashing the app; a `CoroutineExceptionHandler` catches what escapes the render's own guard, in `MermaidView`'s scope and in Compose's (its renders run under a supervisor job of their own, a child of the composition's, so a failure goes to the handler and never up to the composition).
- Android: `MermaidView` saves its zoom and pan in instance state with a fingerprint of the content (the source's length and 64-bit FNV-1a hash, or the content id's hash when there is one; never the text, which could be 100 KB in a `Parcel`), and puts it back only when the source it is applied to is that content (the same id, or the saved source or more of it), whenever the host sets the source: before the restore or after it.
- Android: the caches are emptied on `onLowMemory`, `TRIM_MEMORY_RUNNING_CRITICAL` and `TRIM_MEMORY_BACKGROUND` and above: when memory is critically low while the app runs, or the app is in the background list, where its size decides how soon it is killed. Not on `TRIM_MEMORY_UI_HIDDEN` (the first version cleared from `TRIM_MEMORY_RUNNING_LOW` up, so every trip to the background emptied them). iOS empties them on a memory warning only.
- iOS 16 follows the view's own text-size and appearance traits (`traitCollectionDidChange`), not the app-wide notification, so a parent's trait override reaches it; iOS 17 already registered for the two traits. The iOS 16 rule is a function of its own (`traitsChanged(from:)`) so that tests on the iOS 26 simulator run it.
- iOS: the palette's background is a colour on a sublayer of the view's own, under its subviews; the view never sets its own `backgroundColor`, which is the host's (the first version set it on every state change, so a host's colour was lost at the first `setSource`).
- iOS: a `Date` that is not a finite time is no clock, and describing a target never traps (`Int64(now)` saturates as Kotlin's `toLong()` does).
- The scene cache weighs text by its length (one unit per 16 code units), so scenes with long labels count for what they hold; the parse cache holds 64 sources and at most 100,000 code units.
- A scroll-view callback that UIKit makes while `MermaidUIView` is being deallocated no longer reads its owner.
- A named font's key in the measurer fingerprint carries the name's length (`named:5:Inter`): spliced in as it was, a name with `;fontScale=…` in it could read as more of the fingerprint and share another measurer's cache entries.
- The first source a fresh view is given is not new content for a zoom restored or set before it, as before.

## A row sized while its cell is hidden (iOS)

Added 2026-11-28T17:40-08:00. On CI's slow macOS runner the demo's SwiftUI list showed rows shorter than their diagrams, each diagram drawn over the next row's title. A `List` keeps cells hidden in the window for rows it prefetched or may show again (a row the rows above pushed off screen as their diagrams arrived). When a row's diagram, or its placeholder's estimate, reached SwiftUI while its cell was hidden, SwiftUI applied it to the row (`updateUIView`) but did not measure the row; shown again, the row's content was laid out at the new size and the cell kept its old height. Logs of the demo under a slowed main thread showed it every run: a row measured hidden at its 365-point estimate, its 597-point diagram applied while still hidden with no measure, then shown in a 420-point cell. A cell hidden by hand, or one a scroll steps past, does not show it: it takes real touches on a slow machine.

`MermaidUIView` now remembers a size change made while it is in a window but hidden (its own state change, or a change of what the SwiftUI view sizes it by: the diagram's size or the estimate), and the first time it shows again (laid out, asked its size, its scrolling parent scrolled, or moved into a window) it asks the enclosing `UICollectionViewCell` or `UITableViewCell` for its size again (`invalidateIntrinsicContentSize`, on the next turn of the main queue), once. With self-sizing invalidation (the default since iOS 16) the list measures the cell again and SwiftUI answers with the row's real height. A view on screen changes nothing (the host hears of the change as before), nor does one out of a window (it renders only in one, and is measured when put in one). The other ways tried did not size the row: a SwiftUI state bumped once the row showed (SwiftUI's measure of the row did not change, so the list did nothing), and the representable's size already followed the view's state.

Android has no such gap, and tests guard it (`RowHeightTest`, `LazyRowHeightTest`): a detached `MermaidView`'s `requestLayout` keeps its force-layout flag, which RecyclerView checks; a view back from the view cache or the pool is added again, which requests its layout; renders land only while attached; and Compose measures a lazy item again when its observed state changed, prefetched or not.

## What did not change

The streaming contract, the state model, the scene cache key, the core's arithmetic: every conformance fixture, scene digest, renderer golden and view golden is unchanged, on both platforms.

## Tests

- Android, Robolectric (`MermaidViewContentTest`): the review's regression (a good diagram, then an unrelated broken source: the diagram, its accessibility nodes and its tap target are gone on that frame and after the failure; then an incomplete edit of the same text keeps it), a content id across a mid-text edit, the parse off the main thread and a cached first frame, a list row's first frame after a long streamed reply in another view, the deadline, a layout out of time laid out again on reattach (a test clock), out of memory in the parse, the layout and the loop (a test fault hook, `RenderFaults`), `onTrimMemory` and `onLowMemory`, a tap on the pinned participant row over a message, taps on a Gantt chart's pinned column, pinned axis and corner, the saved zoom (before and after the source), culling, the bounded error. Compose (`MermaidContentTest`): the regression, an edit, a content id, a diagram taller than `Constraints` can hold (it crashed before), a tap on the pinned participant row, out of memory outside the render's guards. `RenderPipelineTest`: lineage, the parse cache, the deadline and budget, waiting between the phases, only the phases' time (a test clock), a stopped parse, a skipped complete update, the main thread's peek with the stream busy, a measurer out of memory, the trim levels, text weight.
- iOS Simulator (`ContentIdentityTests`): the same cases through `MermaidUIView` and the SwiftUI view, plus no full-size backing store for a 5,000-point diagram, a trait override of the text size, the iOS 16 trait rule, and the host's `backgroundColor` kept with `drawBackground` on and off; `RenderPipelineTests` as on Android (the render queue held longer than the deadline between the phases), plus the clock guard; `ParseCacheTests` (serialized: a memory warning empties what the others read): a source seen before, a long streamed reply, a posted memory warning emptying both caches.

- iOS Simulator (`RowHeightTests`): a diagram that arrives in a hidden cell sizes the cell again once it shows (laid out, or scrolled into view), once; one that arrives on screen leaves the cell alone; the SwiftUI view in a hidden cell; `LazyVStack` and `List` rows end at their diagrams' height. The demo's `testListRowsAreAsTallAsTheirDiagramsOnASlowMachine` shows SwiftUI's own part (failed every run before the change).

## History

- 2026-11-27T21:55-08:00 — Written with the change.
- 2026-11-27T23:10-08:00 — After the branch's review: the deadline counts each phase's own time, not the waits between (and a layout out of time is tried again); streamed prefixes stay out of the shared parse cache; the cached first frame hands the parse in and never waits for the stream's lock; iOS paints its background on a sublayer, never the host's `backgroundColor`; the saved zoom keeps a fingerprint and checks it when applied; Compose has the out-of-memory handler; the caches are no longer emptied on `TRIM_MEMORY_UI_HIDDEN`; tests for pinned Gantt taps, out of memory, low memory, memory warnings and the iOS 16 trait rule.
- 2026-11-27T23:41-08:00 — Merged with the core's robustness work: the deadline is `MF3012` (the label cap took `MF3011`), and a slow single statement no longer outruns the deadline.
- 2026-11-28T00:16-08:00 — Merged with the public API cleanup: `MermaidStream`, `MermaidRenderLoop`, `MermaidRendering` and `DiagramFit` (its pinned-band `hitTest` with them) are internal tier; the work budget is `MermaidConfiguration.workBudget`, 50,000,000 by default; clearing the cache or setting new limits empties the parse cache too.
- 2026-11-28T17:40-08:00 — A row whose size changed while its list cell was hidden sizes the cell again once it shows (iOS); Android checked and guarded by tests.
