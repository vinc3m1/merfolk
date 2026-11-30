# List defaults: a height on the first frame, one screen-reader stop per diagram, prefetch

- **Date**: 2026-11-30T07:26-08:00
- **Status**: built in both ports on 2026-11-30 (see Results); written before the code
- **Builds**: plan item 9 of [the API review by use case](../research/2026-11-29-api-use-case-review.md) ("List defaults"), from the three problems in its section 1.3
- **Builds on**: [the views' render loop](2026-11-27-view-render-loop.md) (the loop's states, the caches, the render pool) and [the view API before 1.0](2026-11-29-view-api-before-1-0.md) (the value types in the cores, open values, the names)
- **Port rule**: every name below is given in both languages. Kotlin lands first, Swift follows line by line, one commit per part and language.

## The choices in brief

1. **A height on the first frame.** Before a new diagram's first parse, its placeholder takes a height guessed from the source text alone: the diagram type from the header, and the number of statements. The guess reads at most 8,192 UTF-16 code units on the main thread and never parses. The parse's estimate replaces it, as today, and then the diagram.
2. **One screen-reader stop per diagram, if the host asks.** A new open value `MermaidAccessibility`: `ELEMENTS` (today's, the default) or `SUMMARY` (the diagram is one element: its summary, with the actions that open and zoom it). It is a setting of its own on each view, beside `style`, `zoom` and `options`. UIKit no longer resets `isAccessibilityElement` on every state change.
3. **Prefetch.** `MermaidPrefetch.start(…)` lays a source out into the views' caches under exactly the key a view with the same settings will look for, below the visible renders: on iOS a second waiting list in the render pool that the views' renders go ahead of, on at most one lane; on Android a thread of its own at background priority. It returns a handle to cancel.

## 1. A height on the first frame

### What happens today

A view's state is `Placeholder(EstimatedSize.ZERO)` from `setSource` until its first render has parsed the source (`MermaidRenderLoop.kt` and `MermaidRenderLoop.swift`, `showKnown`, which needs a request). The parse runs off the main thread, so the first frame is laid out with every new diagram 0 points tall:
- a `LazyColumn` composes every item, since none takes any room, and each one launches its render;
- a `RecyclerView` binds every row for the same reason (a row's render starts once it is attached, so all of them start);
- a SwiftUI `List` or a self-sizing `UICollectionView` asks for cells until the visible rectangle is filled, and 0-tall cells never fill it.

So a fresh chat history of 50 messages with diagrams starts 50 renders at once, and the list jumps as their estimates and diagrams arrive. The list tests work around it with a placeholder at least 160 dp tall (`LazyRowHeightTest`).

### The guess from the text

A new function in each core, internal tier, next to the parse's estimate:

| Kotlin (`com.makeramen.merfolk.core`, `api/EstimatedSize.kt`) | Swift (`MerfolkCore`, `Api/EstimatedSize.swift`) |
|---|---|
| `@MerfolkInternal @JvmStatic public fun ofText(source: String): EstimatedSize`, in `EstimatedSize`'s companion | `package static func ofText(_ source: String) -> EstimatedSize` |

It reads the source as UTF-16 code units, line by line (a line ends at `\n`; a `\r` before it is a space):
- **At most `TEXT_SCAN_UNITS` = 8,192 code units.** A longer source's statement count is scaled by its length over 8,192, with its length counted up to 100,000 units (twice the core's own limit, as the views' parse cache counts). So the work is bounded whatever the source.
- **The header** is the first line that is not blank, not inside a leading `---` frontmatter block, and does not start with `%%` (a comment or a directive). Its first word (letters, digits and `-`), compared without ASCII case, picks the diagram type: `graph`, `flowchart`, `flowchart-elk`; `sequenceDiagram`; `stateDiagram`, `stateDiagram-v2`; `classDiagram`, `classDiagram-v2`; `erDiagram`; `pie`; `gantt`; `mindmap`; `timeline`; `gitGraph`; `journey`; `quadrantChart`; `xychart`, `xychart-beta`; `radar-beta`; `sankey`, `sankey-beta`; `block`, `block-beta`; `packet`, `packet-beta`; `architecture-beta`; `kanban`; `requirementDiagram`; `C4Context`, `C4Container`, `C4Component`, `C4Dynamic`, `C4Deployment`. Any other word uses a general profile.
- **The statements** are the lines after the header that are not blank and do not start with `%%`, plus one for each `;` inside such a line (`A-->B; B-->C`), plus the `;`-separated statements after the header on its own line (`graph TD; A-->B`).
- **The height** is `base + perStatement × statements` points for the type, from the table below. **No statement, no height**: a header alone is `ZERO`, as the parse makes it (nothing to draw yet).
- **The width** is 320 points, so the views, which fit an estimate to their width (scaled down, never up), keep the height in any phone row and scale it down only in a narrower one.

The table was fitted to the Mermaid corpus the conformance tests carry (the 4,931 `mermaid-*` sources that lay out), each value rounded to a whole point: for each type, the base and slope that make the guess closest, in ratio, to the height the diagram is drawn at in a 360-point row with the default readable fit (laid out adaptively for that width with the test measurer, scaled down to the width but never below the readable floor).

| Type | base | per statement | Type | base | per statement |
|---|---|---|---|---|---|
| flowchart | 128 | 20 | gitGraph | 76 | 16 |
| sequence | 112 | 34 | journey | 0 | 64 |
| state | 64 | 26 | quadrant | 356 | 6 |
| class | 20 | 27 | xychart | 500 | 0 |
| ER | 68 | 26 | radar | 384 | 0 |
| pie | 352 | 11 | sankey | 400 | 0 |
| gantt | 48 | 18 | block | 36 | 14 |
| mindmap | 20 | 41 | packet | 16 | 62 |
| timeline | 0 | 61 | architecture | 108 | 25 |
| kanban | 32 | 38 | requirement | 0 | 21 |
| C4 | 100 | 53 | any other word | 84 | 24 |

How good it is, on the same corpus, against the drawn height:

| | within 2× | median error |
|---|---|---|
| the text guess | 84% | 24% |
| the parse's estimate (`EstimatedSize.of(model, …)`, what the placeholder shows today once the parse is done) | 84% | 6% |
| today's first frame | 0% | 100% (0 points tall) |

The text guess is wider of the mark than the parse's on most diagrams but as often within a factor of two, which is what decides how many rows a list lays out. All arithmetic is integer counts and `+ - * /` on whole numbers, so both cores give the same guess to the bit; core unit tests in both languages check the same values. Swift reads the source's UTF-8 rather than copying out its UTF-16 (a native string holds UTF-8): everything the guess looks at is ASCII, which both encode alike and no other character's code units contain, and it stops after the character that brings the UTF-16 count to 8,192, where Kotlin's scan stops.

### Why not parse short sources on the main thread

The task allowed it: the core's own estimate when the source is short. It is not done:
- A parse costs far more than a scan. Even a short source runs the family's lexer and parser and builds a model, and the first parse of each family in a process loads its classes; on a phone that is milliseconds, on the frame that matters most.
- It would buy little: the render's parse comes a moment later, off the main thread, and the parse cache then has it, so a second parse would only be saved, not avoided.
- The text guess is within 2× as often as the parse's estimate. A list needs the order of magnitude on the first frame, not the pixel.

### Where the views use it

In the render loop (both ports, `MermaidRenderLoop.setSource`): when a source is given and the loop has no request for its content yet (no parse of this content has finished, so `request` is null), and the state is a placeholder, the state becomes `Placeholder(EstimatedSize.ofText(source))` if that differs from the one shown. New content (a new content id, a source that does not continue the last) starts from that placeholder at once, instead of a 0-tall one and then a second change. `clear()` still shows `Placeholder(ZERO)`.

Then nothing else changes: the render's parse gives a request, and the placeholder takes the parse's estimate for the width class (`MermaidRendering.pending`), then the diagram. While a new diagram streams in before its first complete statement is parsed, the guess follows the text (one more line, a little taller), and only when it changes.

What a host sees: `MermaidState.Placeholder.estimate` (Kotlin) and `.placeholder(estimate:)` (Swift) are no longer `ZERO` before the first parse for a source with statements, and a host's own placeholder (`placeholder` in Compose and SwiftUI) gets that height. CHANGELOG, "Changed".

### What is measured

- **Rows laid out on the first frame** of a 50-message history (each message a different diagram, new to the caches), on an 800-point screen, before and after: items composed by a `LazyColumn` (`LazyRowHeightTest`, Robolectric), rows bound by a `RecyclerView` (`RowHeightTest`, Robolectric), cells made by a self-sizing `UICollectionView` list and rows made by a SwiftUI `List` (`RowHeightTests`, iOS Simulator). The tests keep the result as a bound.
- **Main-thread time per row**: the guess for every corpus source and for a 50,000-unit source, on the Android emulator (`TextEstimateDeviceTest`, merfolk-android's device tests) and the iOS Simulator.
- `LazyRowHeightTest` drops its 160 dp floor, and every row-height test stays green.

## 2. One screen-reader stop per diagram

### The value

```kotlin
// merfolk-core, com.makeramen.merfolk.core, api/MermaidAccessibility.kt
public class MermaidAccessibility private constructor(public val id: String) {   // equal by id; toString = id
    public companion object {
        @JvmField public val ELEMENTS: MermaidAccessibility   // "elements": every element its own stop (today's; the default)
        @JvmField public val SUMMARY: MermaidAccessibility    // "summary": the diagram is one stop
    }
}
```
```swift
// MerfolkCore, Api/MermaidAccessibility.swift
public struct MermaidAccessibility: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public static let elements: MermaidAccessibility
    public static let summary: MermaidAccessibility
}
```

An open value, as `MermaidFit`, `MermaidGestures` and `MermaidPan` are (the view API design, section 1.3): a third mode is plausible (say, the elements read as one text), and adding it then breaks no `when` or `switch`.

### Where it goes

| View | Setting |
|---|---|
| Android `MermaidView` | `public var accessibility: MermaidAccessibility = MermaidAccessibility.ELEMENTS` |
| Compose `Mermaid(source, …)` and `Mermaid(state, …)` | `accessibility: MermaidAccessibility = MermaidAccessibility.ELEMENTS`, after `options` (after `zoom` in the `state` overload) |
| UIKit `MermaidUIView` | `public var accessibility: MermaidAccessibility = .elements` |
| SwiftUI `MermaidView` | `func mermaidAccessibility(_ accessibility: MermaidAccessibility) -> some View`, an environment value as `.mermaidZoom` is |

A setting of its own, and not a field of a value the views already take:
- **`MermaidStyle`** is the look, and its font and size are in the scene cache's key. The screen-reader mode changes neither what is drawn nor how it is laid out.
- **`MermaidOptions`** is what the diagram is laid out for, and it is part of the render and prefetch keys (section 3). A field there would make a change of mode look like a layout change, and a prefetch would have to match it for nothing.
- **`MermaidZoom`** is which touches move the diagram, and the viewers take `VIEWER` whatever the row had. A row in `SUMMARY` opens a viewer that must be `ELEMENTS`, since the viewer is where a screen-reader user reads the elements. Folding the mode into the zoom presets would tie the two together.

The property is named after its value without "Mermaid", as `style`, `zoom` and `options` are. Neither `View` nor `UIView` has a member of that name; `MermaidView`'s private `ExploreByTouchHelper`, which was called `accessibility`, is renamed `touchHelper`.

### What `SUMMARY` means, on each view

The diagram is one element, read as the whole diagram is read today: its `accTitle` (or frontmatter title), else the summary (`Pie chart, 3 slices`), and its `accDescr` as the description. It has:
- the action that opens it: the tap on empty space, "Open" (`MermaidStrings.backgroundTapAction`), while there is an `onBackgroundTap`;
- the long press, while there is an `onLongPress` (and on Android also a long-click listener or a context menu);
- **Zoom in** and **Zoom out** while the gestures zoom;
- the screen reader's scroll actions on a diagram larger than its view, as in `ELEMENTS`, so a zoomed or wide diagram can still be moved;
- no element children. An element's `onTap` is out of a screen reader's reach in this mode: the row's "Open" is the way in, to a viewer in `ELEMENTS`.

A placeholder is not an element in either mode; a failure with no diagram is one element with the failure text, in both, as today.

- **Android View.** The `ExploreByTouchHelper` reports no virtual views and finds none under a finger. The view's own node keeps its content description (the summary), its click ("Open"), long click, scroll and zoom actions, and is screen-reader focusable (`setScreenReaderFocusable(true)`), so TalkBack stops on it even with nothing listening for taps.
- **Compose.** The diagram's node merges (`semantics(mergeDescendants = true)`) instead of being a traversal group, and the per-element children are not emitted. Its content description, `onClick` labelled "Open", `onLongClick`, zoom custom actions and scroll ranges stay.
- **UIKit.** `isAccessibilityElement` is true while a diagram is shown; `accessibilityElements` is nil; the view's own `accessibilityCustomActions` are "Open" (with `onBackgroundTap`) and the zoom actions; activating it (a double tap) is "Open" when there is an `onBackgroundTap`, and it then has the button trait. `accessibilityScroll` pans as before. `updateAccessibility()`, which runs on every state change, sets `isAccessibilityElement` from the mode and the state, so the mode holds through renders, new content and reuse (before, it set false on every ready diagram and placeholder, so a host that collapsed the view itself lost it on the next state change).
- **SwiftUI.** The environment value reaches the `MermaidUIView` it wraps.

A change of mode re-reads the tree (`invalidateRoot()` on Android, a semantics change in Compose, `.layoutChanged` on iOS); it never renders.

### Tests

- Android View (`MermaidViewContentTest`, Robolectric): the node tree in each mode (virtual children, the host node's description, actions and screen-reader focus), switching at run time, and the mode kept across a new source and a reused row.
- Compose (`MermaidSemanticsTest`): the unmerged tree in each mode (no element nodes in `SUMMARY`, one merged node with the summary, "Open", the zoom actions).
- UIKit (`MermaidUIViewTests`): `isAccessibilityElement`, `accessibilityElements`, the custom actions and activation in each mode, kept across state changes (it failed before: ready, then new content, then ready again).
- SwiftUI through UIKit (`MermaidUIViewTests`): `.mermaidAccessibility(.summary)` on a hosted `MermaidView`, read on the `MermaidUIView` inside.

## 3. Prefetch

### Why `MermaidDiagram.render` is not it

`MermaidDiagram.render(…)` at a row's width warms the views' caches, but only when every part of the cache key matches what the row's view will use, and it does not quite:
- it plans for the readable floor's default text size (11), where a view plans for its `zoom.minTextSize`;
- on iOS its text size defaults to `.large`, where a view measures with its trait collection's Dynamic Type size;
- it goes into the render pool first come, first served, so 30 rows rendered ahead hold up the row the user scrolls to.

It also hands back a diagram, which a prefetch does not need.

### The call

```kotlin
// merfolk-android, MermaidPrefetch.kt
public class MermaidPrefetch private constructor(/* … */) {
    /** Stops it: one that has not started never runs; one running stops at the core's next check. Nothing of it is cached. Any thread. */
    public fun cancel()

    public companion object {
        @JvmStatic @JvmOverloads
        public fun start(
            context: Context,                       // its density, font scale and locale, as the row's view measures with
            source: String,
            widthDp: Double,                        // the row view's content width (its width less its padding)
            style: MermaidStyle = MermaidStyle(),   // the row's: font and font size are in the key
            zoom: MermaidZoom = MermaidZoom.INLINE, // the row's: minTextSize plans the adaptive layout
            options: MermaidOptions = MermaidOptions(),
        ): MermaidPrefetch
    }
}
```
```swift
// MerfolkUIKit, MermaidPrefetch.swift
public final class MermaidPrefetch: Sendable {
    /// Stops it, as on Android. Any thread.
    public func cancel()

    @discardableResult
    public static func start(
        _ source: String,
        width: Double,                                  // the row view's width, in points
        contentSizeCategory: UIContentSizeCategory,     // the list's: traitCollection.preferredContentSizeCategory, or SwiftUI's UIContentSizeCategory(dynamicTypeSize)
        style: MermaidStyle = MermaidStyle(),
        zoom: MermaidZoom = .inline,
        options: MermaidOptions = MermaidOptions()
    ) -> MermaidPrefetch
}
```

`start` returns at once; any thread. It computes the key a view with these settings uses for the source's first render: the measurer (`StaticLayoutTextMeasurer.create(context, style.font)`; `CoreTextMeasurer(font: style.font, contentSizeCategory:, locale: .current)`, `.unspecified` read as `.large`), `style.fontSize`, and the layout target `options.target(widthDp, zoom.minTextSize)`, the same function the views call, so a Gantt chart's clock and the adaptation count as they do for a view. The work is `MermaidDiagram.render`'s: the parse into the shared parse cache, then measure, layout and scene into the shared scene cache, under the same 2-second deadline for its own work and the same `MermaidConfiguration.workBudget`. A source already cached costs a lookup. A failure, a stopped or a cancelled prefetch caches nothing, and nothing is reported: the row's view renders it as usual.

Then a row's view given that source at that width finds the parse (`MermaidStream.take`) and the scene (`MermaidRendering.peek`) on the main thread and shows the diagram on its first frame, with no render (`renderCount` 0).

A static call with the row's settings, and not a method on a view or on `MermaidConfiguration`:
- A row that is not on screen has no view yet; the call is made from the list's prefetch callback or when the history loads, where there is a source and a width.
- `MermaidConfiguration` holds process-wide settings, not a row's.
- It mirrors `MermaidDiagram.render`, which hosts already know, with the one setting `render` lacks (`zoom`) and the one it guesses (`contentSizeCategory`) made explicit. The doc snippets share the row's settings in one place (`rowStyle`, `rowZoom`) so the two cannot drift apart.

A handle, and not a coroutine or an `async` function, because the lists' own prefetch callbacks are synchronous and come with a cancel callback (`cancelPrefetchingForItemsAt`, Compose's `PrefetchHandle.cancel()`).

### Below the visible renders

- **iOS.** The render pool (`RenderPool`) keeps two waiting lists: the views' renders and `MermaidDiagram.render` in one, prefetches in the other. A free lane takes the oldest render first, and a prefetch only when no render waits and no other prefetch is running, so prefetches use at most one of the two lanes and the other is always there for a row on screen. `RenderQueue.run` and `runUnlessCancelled` keep their contracts; the deadline still counts only the work's own time on a lane, never a wait. Internal: `RenderPool.async(_:priority:)` with `RenderPriority.visible` (the default) and `.prefetch`.
- **Android.** Views render on `Dispatchers.Default` as soon as they ask, never in a queue, so there is nothing for a prefetch to be ahead of. Prefetches run one at a time, in order, on a thread of their own (`merfolk-prefetch`, at `THREAD_PRIORITY_BACKGROUND`, let go after 10 seconds idle), so they never take a thread a view's render would use, and the scheduler favours the views' renders when the CPU is busy.

A visible render therefore never waits behind a prefetch on either platform, beyond, on iOS, a prefetch already running on one lane while the other lane is busy too.

### Not done

- **A view that prefetches itself.** `RecyclerView`'s `GapWorker` already binds the row ahead of the screen, so `MermaidView.setSource` is called early, but the view renders only once attached. It could start a prefetch-priority render while detached, with no host code. Left for later: it changes when a view's render runs, which the row-height tests rely on.
- **A view joining a prefetch in progress** for the same key: the view renders it too. Prefetches are meant for rows ahead of the screen, so this is rare.

### In each list

`RecyclerView` has no prefetch callback of its own that a host fills; a scroll listener does it:
```kotlin
val prefetched = HashSet<String>()                      // message ids
recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
        val last = (rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        for (m in messages.subList(minOf(last + 1, messages.size), minOf(last + 5, messages.size))) {
            val source = m.diagram ?: continue
            if (prefetched.add(m.id)) MermaidPrefetch.start(rv.context, source, rowWidthDp, rowStyle, rowZoom)
        }
    }
})
```
`LazyColumn` composes the items it prefetches itself, which starts their renders; further ahead, from the list's state:
```kotlin
LaunchedEffect(listState) {
    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
        for (m in messages.drop(last + 1).take(4)) m.diagram?.let { MermaidPrefetch.start(context, it, rowWidthDp, rowStyle, rowZoom) }
    }
}
```
`UICollectionView` (and `UITableView`) call a prefetch data source:
```swift
func collectionView(_ cv: UICollectionView, prefetchItemsAt indexPaths: [IndexPath]) {
    for ip in indexPaths {
        guard let source = messages[ip.item].diagram else { continue }
        prefetches[ip] = MermaidPrefetch.start(source, width: rowWidth, contentSizeCategory: cv.traitCollection.preferredContentSizeCategory, style: rowStyle)
    }
}
func collectionView(_ cv: UICollectionView, cancelPrefetchingForItemsAt indexPaths: [IndexPath]) {
    for ip in indexPaths { prefetches.removeValue(forKey: ip)?.cancel() }
}
```
A SwiftUI `List` has none; a row's `.onAppear` can start the next few. A fresh history can prefetch the last screenful of messages when it loads, newest first.

The scene cache holds 64 diagrams, about 12 MB on Android and 20 MB on iOS, least recently used out first. Prefetch what is about to show, not a whole history.

### Tests

- Android (`PrefetchTest`, Robolectric): a prefetched diagram is ready on the first measure of a `MermaidView` at that width (and in a `RecyclerView` row), with `renderCount` 0; one prefetched with another `zoom.minTextSize`, font size or width class is not; a cancelled one caches nothing; 20 prefetches with the first held, then a view's render: the view's diagram is ready while prefetches 2 to 20 have not started. Compose (`LazyRowHeightTest`): a prefetched row's first state is the diagram.
- iOS (`PrefetchTests`, Simulator, with caches of their own): the same for `MermaidUIView`; and on a pool of its own, 20 prefetches behind a held one, then a visible render (`RenderQueue.run`, as the views give theirs): it runs while none of the 20 has started; with both lanes busy, the freed lane takes the visible render before the waiting prefetches; prefetches never run on two lanes at once; `RenderPoolTests` as before.

Besides `cancel()`, `MermaidPrefetch` has `await(millis)` on Android in the internal tier (`@MerfolkInternal`), for merfolk's own tests in other modules (Compose's waits for a prefetch with it).

## Commits

Kotlin then Swift for each part, each with its tests, CHANGELOG lines and API dumps: the first-frame height, the accessibility mode, prefetch. Then the READMEs, docs/ios.md, kotlin/merfolk-android/README.md, the review's section 8 and its History.

## Results

Measured 2026-11-30, with the tests above.

**Rows laid out on the first frame** of 50 new diagrams (flowcharts, sequence, pie, class and state diagrams of a few statements each, in turn):

| List | Before (0-tall placeholders) | After (the text guess) |
|---|---|---|
| `RecyclerView`, 800 dp screen (Robolectric) | 50 rows bound, 50 renders started | 3 rows bound, 3 renders |
| `LazyColumn`, 800 dp screen (Robolectric) | 50 items composed | 4 items composed |
| self-sizing `UICollectionView` list, iPhone 17 Pro Simulator | 50 cells asked for, 50 renders started | 5 cells, 5 renders |
| SwiftUI `List`, iPhone 17 Pro Simulator | 16 rows made, each 0 tall (a `List` row's minimum height kept it from 50) | 5 rows |

**The guess's cost on the main thread**, the best of five runs of 200 calls:

| Source | Android emulator (`emulator-5592`, debug app) | iOS Simulator, release build | iOS Simulator, debug build |
|---|---|---|---|
| a chat-sized flowchart (12 statements) | 4.9 µs | 0.5 µs | 22 µs |
| a sequence diagram at the scan's limit (8,192 units) | 50 µs | 16 µs | 563 µs |
| the core's longest source (50,000 units) | 49 µs | 16 µs | 562 µs |
| the same, not ASCII | 49 µs | 24 µs | 940 µs |

**Prefetch order**: with the first of 20 prefetches held at its layout, a view's render ran to its diagram while none of prefetches 2 to 20 had started (Android, on the real threads under Robolectric); on iOS a visible render given after 20 waiting prefetches ran while none had started, and with both lanes busy the freed lane took the visible render first; no two prefetches ever ran at once.

## History

- 2026-11-30T07:26-08:00: written.
- 2026-11-30T08:06-08:00: built in both ports; the accuracy table uses the rounded constants (84% within 2×, 24% median, was 85% and 21% before rounding); the results above; Swift's guess reads UTF-8 and stops where Kotlin's does; the Android View's mode test is in `MermaidViewContentTest`.
