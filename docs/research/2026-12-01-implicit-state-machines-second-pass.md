# Implicit state machines: the second pass

- **Date**: 2026-12-01T01:24-08:00
- **Reviewed**: main at `171c7a3fe`. Covered:
  - the Compose module, which the [first inventory](2026-11-29-implicit-state-machines.md) skipped;
  - view code added or rewritten since `e960128d9` on both platforms, including the new viewers;
  - `MermaidMarkdown`, validation and both command-line tools;
  - whether each new type from the first round really closed its states;
  - the code the first pass only skimmed: Pele's internals and the scene and layout code of 18 families.
- **Status** (2026-12-01T05:30-08:00): every reachable bug in section 1 is fixed on main, with section 2's types where they helped:
  - Android `Gesture` gained `TapWaiting` and `Platform`, and the View's waiting zoom is one `Deferred`;
  - Compose's touch detectors aren't keyed on the diagram, one content rule (`ContentLineage`) drives its viewport state, and a diagram kept behind an error stays composed;
  - the viewers share one value for the layout as authored, and the iOS viewer's ways out feed one once-latch;
  - the Markdown splitter's open block is one `Leaf` and its containers one record;
  - ER works out each entity's direction once; Timeline measures again at the final width;
  - Gantt finds a far week's tick as d3 does; Block sizes rows and columns to blocks as drawn.

  Also fixed:
  - the Journey diagnostic offset;
  - the CI timing test, now in CPU time against a calibrated bound;
  - a SwiftUI viewport state that could keep a viewport for content that had gone, found through a flaky test;
  - four more Block phone-fit bugs: labels re-wrapped past their row, blocks wider than their cells, cylinder creep, and a label wrapped by a rounding error.

  Still open:
  - section 3 (guarded, untidy, or risky only if edited later);
  - an iOS viewer hidden under another pushed screen when its presented stack is dismissed gets no UIKit callback, so `onClose` can't run there (closed 2026-12-01T20:24-08:00: it runs as the viewer is let go, as for one moved while hidden into a container thrown away);
  - Android doesn't re-render the viewer on a font-scale change (an activity normally restarts then).
- **Third pass** (2026-12-01T12:30-08:00): a review of the code the fixes above added, and three permanent checks built from the probes that found these bugs. Thirteen more bugs were found and fixed:
  - Compose: four in viewport and taps, then five more found by the new random gesture test;
  - SwiftUI: three in requests asked with new content, which now follow the representable's update rather than the view's layout; and a viewer stuck rendering;
  - Markdown: a setext regression under link reference definitions, and lazy lines and tabs in text after a list diagram;
  - Block: nested spans, groups shorter than their label, and empty groups;
  - Flowchart: Pele's settle leaving a subgraph's links off its side;
  - Sequence: the phone fit now wraps a note whose text is wider than its note. Mermaid draws that note narrow too, so output as authored is unchanged.

  The permanent checks are:
  - phone-fit geometry invariants for every family;
  - the Markdown splitter's streaming properties, with Kotlin/Swift pinned;
  - seeded random touch and content sequences for the Android View and Compose.

  Each check fails when an earlier fix is reverted. Two older, as-authored findings at nightly scale are not fixed yet: a block edge ending 1.13 points off a circle's outline (block #441, offset 7), and a sequence message off the canvas (sequence #241, offset 11).
- **Method**: five read-only audits. Reachable bugs were confirmed in four ways:
  - throwaway Robolectric tests outside the repo (Compose and the Android View);
  - a differential fuzz of the Markdown splitter: 700,000 inputs through both ports, and against commonmark.js 0.31;
  - `tools/xfuzz` replays through both ports (scenes);
  - Mermaid 12.2.0 SVGs (Gantt).

  The iOS items are from line-by-line reading. The coordinator re-read the code behind each bug.

## Verdict

- **The first round's types hold.** Five of the seven areas are fully closed: the render loops, `FlipPolicy`, the streaming held flag, the parsers and lexers, and layout. The remaining gaps sit in older code next to the new types.
- **The ports agree.** No Kotlin/Swift divergence was found that can be reached today. Two Swift value copies could make the ports diverge if the code is later edited (section 3).
- **Fifteen reachable bugs:** eight in the views and viewers, three in the Markdown splitter and four in scenes.

## 1. Reachable bugs

### Views

| # | Bug | Where | Confirmed |
|---|---|---|---|
| V1 | **Compose drops taps and long presses on every streamed update.** The tap and long-press detectors are keyed on the `diagram` object, so each new diagram of a growing stream restarts them mid-touch. A tap is lost, a long press never fires, and the rest of a long-pressed touch is no longer consumed. | `Mermaid.kt` 612–628, 811–845 | Robolectric |
| V2 | **The Android View sends a tap on the old diagram to the new one.** A single tap waiting out the double-tap timeout lives in `GestureDetector`, not in `Gesture`. `loseGesture()` returns early on `Idle`, so new content in that ~300 ms window gets the tap. iOS probably has the same gap: `DiagramViewport.loseGesture` resets only recognizers that are holding touches or are in their began or changed state. | `MermaidView.kt` 1391–1400, 1577–1643 | Robolectric (Android) |
| V3 | **The Android View: a finger down on the placeholder is treated as `Idle`.** When the diagram lands mid-touch, the rest of the touch takes the diagram path, the platform never sees the finger lift, and a long-clickable row's long press fires during a scroll. | `MermaidView.kt` ~1047, ~1123 | reading |
| V4 | **Compose rebuilds the diagram when a good diagram turns into an error.** Ready(d) and Failed(lastGood = d) are two separate call sites, so the switch disposes and recreates the content. That stops a drag and a zoom animation, and resets TalkBack focus. | `Mermaid.kt` 239–248, 429–432 | Robolectric |
| V5 | **Compose loses a restore made in the same handler as a new source.** The viewport state hears of the new content one composition late, so `source = B; viewport.restore(s)` applies to A and is then wiped. SwiftUI probably behaves the same. | `Mermaid.kt` 184, 219, 299–335; `MermaidViewportState.kt` 189–251 | Robolectric (Compose) |
| V6 | **The View's `resetZoom()` keeps a waiting restore.** It clears `pendingScale` only. iOS and Compose drop both. This is reachable through the viewer hand-back on a View that isn't laid out yet. | `MermaidView.kt` 531 | reading |
| V7 | **The iOS viewer, pushed inside a modally presented navigation stack, closes the whole modal.** `close()` reads `presentingViewController != nil` as "presented", and UIKit sets it for a controller pushed inside a presented stack. `onClose` is also missed when the viewer is dismissed as part of a container, or as part of a chain of dismissals. | `MermaidViewerController.swift` 180–202 | reading |
| V8 | **The SwiftUI viewer drops back to the row's layout on each as-authored re-render.** It sets `authored = nil` first, so a text-size change shows the turned layout and resets the zoom twice. Compose keeps the old diagram. The UIKit viewer never re-renders on a style or text-size change, never cancels its render, and shows a failure as if it were still rendering. | `MermaidViewer.swift` 162–173; `MermaidViewerController.swift` 215–257 | reading |

SwiftUI and Compose also disagree about a zoom asked for on the state while no view is attached, followed by new content. Compose drops it, though its own KDoc describes the SwiftUI behaviour.

### Markdown splitter

| # | Bug | Where | Confirmed |
|---|---|---|---|
| M1 | **A setext heading leaves the paragraph open, so a diagram can be lost.** After `Title\n===`, an empty list item or a list item numbered other than 1 is refused as "can't interrupt a paragraph". A fence indented 4 spaces under it is then read as text. Example: `Title\n===\n10. Step:\n    ```mermaid …`. The fuzz found 74 cases. The design doc's claim that setext underlines change nothing is wrong. | `MermaidMarkdown.kt` 157–347 / `.swift` 158–354 | commonmark.js, both ports |
| M2 | **Text after a diagram inside an ordered list swallows the following items.** In `1. step, diagram, "This shows X.", 2. …, 3. …`, the text part starts without its list context. Steps 2 and 3 then render as one paragraph. | `stripDepth`, `appendText` (Kotlin 182, 380; Swift 183, 387) | commonmark.js render |
| M3 | **A lone `\r` followed by a blank line merges two lines of a diagram's source.** Offsets stay right, but source lines no longer match message lines one to one. | `addBodyLine` (Kotlin 416; Swift 423) | probe |

### Scenes

| # | Bug | Where | Confirmed |
|---|---|---|---|
| S1 | **ER: the side a self-relationship loops out of is decided twice, by different rules.** The box is sized from the subgraph's declared direction. The layout drops that direction when a relationship crosses the subgraph's border, so the loops go out the other side and overlap. `LayoutFlowchart.ownDirectionFollowsTop` already has the right rule. | `SceneEr.kt` 425–438, 471, 626 / `.swift` 436–449, 488, 644 | xfuzz replay |
| S2 | **Gantt: the tick filter's 100,000-step guard returns a failing date as if it passed.** It draws one tick labelled 1969-12-28 at x ≈ −6.9 million, for example with `tickInterval 200000week`. Mermaid draws none. The guard is merfolk's own addition. | `GanttAxis.kt` 82–138 / `.swift` 87–144 | Mermaid 12.2.0 SVG |
| S3 | **Block: the phone reflow grows the wrong block.** Size arrays are indexed by database block before layout and by hierarchy block after it. With `class a, b foo` (note the space) the two differ, so the tall block's row never grows and blocks overlap. | `BlockScene.kt` 341–367, `BlockLayout.kt` 95–103 / Swift twins | xfuzz replay |
| S4 | **Timeline: the column widens after the last measurement.** Labels keep the narrower line breaks: a 277-wide label wraps onto two lines in a 440-wide chip. Only the as-authored layout is affected. | `TimelineScene.kt` 302–344 / `.swift` 298–345 | xfuzz replay |

### Older bugs found along the way

- **Journey points at the wrong offset.** After an unclosed `accDescr {` with a body containing `{`, the diagnostic starts at that inner brace (`journey\naccDescr{ a { b` reports offset 11, not 8).
- **CI fails on a timing test.** `RowHeightTests.theGuessFromTheTextIsCheapOnTheMainThread` times calls against a fixed 2 ms wall-clock limit and fails on GitHub's macOS runners.

## 2. Worth making explicit

1. **One touch session tied to the content's identity, on all four views.** It fixes V1–V3: the waiting tap and "the platform owns this touch" become states of `Gesture`, and Compose drops `diagram` from its detector keys.
2. **One rule for what counts as new content, owned by the render loop, on every view.** Compose has three copies of the check today: in the viewport state, in `ContentLineage` and in the loop. That fixes V5, and branching once on `state.diagram` fixes V4.
3. **The as-authored layout in both viewers as one value:** Off, Rendering(previous), Ready or Failed. It fixes V8 and the Android `MermaidViewerView` mismatch between Share and what's on screen.
4. **The Markdown splitter's open block as one `Leaf` enum,** with the diagram fields only in the Mermaid-fence state. It fixes M1, and containers become one record instead of parallel arrays.
5. **Each entity's direction worked out once in ER, before layout,** for both the box and the loops (S1).
6. **Measurements carrying the width they were taken at,** in Timeline (S4).
7. **The View's waiting zoom as a type,** like the other three views. That fixes V6.

## 3. Guarded, untidy, or risky only if edited later

- **Ports that could diverge if the code is edited later:**
  - PeleLayered's `Graph` arrays change meaning by phase, and Swift helpers read value snapshots where Kotlin reads live aliases. Correct only while no helper writes an array it has snapshotted.
  - Sankey's relaxation holds a stale `column` copy in Swift. A tidy-up would compile and quietly diverge from Kotlin.
  - Sankey's `columns` before `run()`: Kotlin throws, Swift returns an empty list.
- **Guarded by call order:**
  - ClassScene changes routes in place across five phases.
  - Architecture's fit ladder restores four fields by hand, and its estimate copies the ladder without `FlipPolicy`.
  - Architecture's placement relies on a parent always having a smaller index.
  - The XY axis is only correct because it is built fresh for each layout.
  - Quadrant mixes measurements from two passes.
  - PeleCompound's `place()` phases.
  - The render loop's `Parsing` and the running job are tied together only by call order.
  - Kotlin's dropped render calls `submit()` at its end, where Swift checks first.
- **Views:**
  - `DiagramViewport`'s setup and placement are five fields that encode two state machines (made explicit 2026-12-01T20:28-08:00: `Setup`, no diagram, no room or live, and `Placement`, the initial fit, calls applied again at each size, or moved; the waiting calls stay one `DeferredViewport`, empty while live).
  - `MermaidViewportState`'s attached and detached states are spread over four fields (made explicit 2026-12-01T20:36-08:00: one `Phase`, detached with what the last view held and what was asked since, or attached with the view, its content and what it was asked since its update; the values it publishes with no view now say what it holds).
  - The SwiftUI representable must detach the old state before setting new content and attach the new state after.
  - The Compose viewport state's `laidOut` latch.
  - Width planning.
  - The zoom kept across a new layout of the same content, which is a product question.
- **Faithful to Mermaid:** C4's row count carries over from one sibling boundary to the next. Packet's packing loop exists in two copies that have drifted apart.
- **Untidy:**
  - Flattened unions, out-parameters in one-element arrays, parallel lists and sentinel values across the scenes.
  - Kotlin `!!` where Swift falls back, unreachable today.
  - The int states in `EstimatedSize.ofText` and `SourceFilter.level`.
  - The command-line tools' argument latches.
  - gitGraph doesn't call `holdFrom`, which is harmless.
