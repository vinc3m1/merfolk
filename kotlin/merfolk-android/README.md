# merfolk-android

The Android View layer: `StaticLayoutTextMeasurer`, the `android.graphics.Canvas` renderer, and
`MermaidView`. The Compose `Mermaid()` in `merfolk-compose` draws through the same measurer and
renderer and follows every rule below. Plan of record: `docs/design/2026-11-16-native-architecture.md`,
sections 8 and 9.

## Laid out for the width

By default both views lay the diagram out for their width (`adaptation = MermaidAdaptation.Adaptive`;
`Mermaid(adaptation = …)`): when it would not be readable at that width, the core's planner tightens
the spacing, wraps long labels narrower and turns a left-to-right flowchart to run down, only as far
as needed. `MermaidView` reads its content width in `onMeasure`, `Mermaid()` the width inside its
`modifier`; both plan per width class, so a small resize only rescales, and a diagram seen before
draws from the cache in the same layout pass. `MermaidAdaptation.AsAuthored` lays it out as the
source asks; `MermaidDiagram.adaptations` says what changed. The rules are in
[docs/design/2026-11-21-phone-fit-planner-tier-1.md](../../docs/design/2026-11-21-phone-fit-planner-tier-1.md).
Pan and zoom below apply to whatever layout results.

## Pan and zoom

Decided 2026-11-21. Written for both Android views, and as the spec for the iOS views
(`MermaidUIView`, SwiftUI `MermaidView`), which behave the same. The iOS names, how iOS builds these
rules and the few places it differs on purpose are in
[docs/design/2026-11-21-pan-and-zoom.md](../../docs/design/2026-11-21-pan-and-zoom.md). The maths is in
`DiagramViewport` and `DiagramFit` (plain Kotlin, unit-tested in `DiagramViewportTest`).

**Zoom and pan are a view transform.** They never re-measure the text, re-lay out the diagram or
rebuild the scene, and the view keeps its size while the user zooms. Tests check this with
`MermaidDebug.sceneBuilds`, the view's render count and its height.

### Options: `MermaidZoom`

| Option | Default | Meaning |
|---|---|---|
| `fit` | `Readable` | The initial fit. `Width`: scaled down to fit the width (and a bounded height), never up past 1x. `Readable`: the same, but never below `minTextSize`. |
| `minTextSize` | 11 sp | The smallest body text (`MermaidStyle.fontSize`) the readable fit allows. 11 sp is Material's smallest type size. |
| `maxZoom` | 4 | The most a pinch or double tap enlarges, relative to the natural size (1 = one diagram point per dp). |
| `gestures` | true | Pinch, double tap, drag, fling and the zoom actions. Off: the initial fit is fixed and taps fire at once. |

`MermaidZoom.Fixed` is fit width with no gestures, for thumbnails.

Why readable by default: fitting the width shrinks a wide left-to-right chart to about 6 sp on a
phone, too small to read. With the readable fit the view is never wider than its parent offers;
the diagram pans sideways inside it, and the view grows taller instead of shrinking the text. In a
list that only makes the row taller, so it composes with `RecyclerView` and `LazyColumn` without a
scroll fight. A diagram that fits at its natural size looks exactly as before.

### Levels

All zooms are relative to the natural size. With `w`, `h` the view's content box and `W`, `H` the
diagram's natural size in pixels:

- **fit** = min(1, w / W, h / H): the whole diagram.
- **readable** = max(fit, min(1, `minTextSize` / `fontSize`)).
- **base** (the initial zoom) = readable for `Readable`, fit for `Width`.
- Pinch stays within [min(fit, base), max(`maxZoom`, base)]. With gestures off, both bounds are base.

**Sizing** (`wrap_content` height, or Compose with no height constraint): width = min(offered
width, W); height = H × max(width / W, `initialFloor`), rounded up, where `initialFloor` is readable
for `Readable` and 0 for `Width`. So the view's height follows the base zoom, and nothing overflows
vertically at the base zoom.

**Placement.** On an axis where the scaled diagram fits, it is centred. On an axis where it
overflows, the pan is clamped so no empty space shows past an edge. The initial pan centres the
viewport on the centre of the first node in reading order (the first element if there is no node;
subgraphs are passed over, since one can span the whole diagram), clamped, so a chart opens where it
starts: a left-to-right chart at its left edge, a right-to-left one at its right edge, a wide
top-down tree at its root.

**Keeping the transform.** Until the first gesture, any change (a streamed diagram that grows, a new
view size, rotation) re-places the initial fit. After a gesture, the zoom and pan are kept, clamped
to the new bounds. A source that does not start with the previous source (a recycled list row, a
different chart) resets to the initial fit; streaming text that only grows does not. The Compose
`Mermaid(state)` overload has no source: wrap it in `key()` to reset.
`MermaidView.resetZoom()` returns to the initial fit at any time. Compose has no such call: hoist
`rememberMermaidState()` and change a `key()` around `Mermaid(state)`, which resets the transform
without a new render.

### Gestures

- **Drag** (one finger). Ownership is decided once the finger passes the touch slop and kept to the
  end of the gesture:
  - Mostly sideways, and the diagram overflows horizontally: the view pans. At the ends it shows
    the platform's overscroll (glow, or stretch on Android 12 and later).
  - Mostly up or down, and the zoomed diagram can move that way: the view pans until its edge, then
    hands the rest of the drag to the scrolling parent (View: it stops disallowing the parent's
    intercept; Compose: nested scrolling passes the unconsumed delta to the `LazyColumn`).
  - Anything else, including every vertical drag at the base zoom: the parent list scrolls.
  - A list intercepts once a drag passes the same touch slop, so while the diagram can pan at all
    the View asks its parent not to intercept on touch down, and lets go as soon as the drag turns
    out to be the parent's (the list then starts one move later). Compose needs nothing extra.
- **Fling** after a drag the view owned, within the pan bounds; an edge hit absorbs into the edge effect.
- **Pinch** (two fingers): zooms about the point between the fingers, and pans as they move together.
  Zooming starts with the first move, however close the fingers are (the View measures the span
  itself rather than waiting for `ScaleGestureDetector`'s ~27 mm minimum). Once a second finger is
  down, the gesture is a pinch to its end: there is no drag to decide, so the parent never takes it,
  and the finger left after it keeps panning.
- **Double tap**: zooms about the tapped point to the first of fit, readable and 2 × readable (at
  most `maxZoom`) that is at least 1.2 × the current zoom, or else back to fit. So it steps fit,
  readable, zoomed, and from any pinched-in zoom it returns to the whole diagram. Animated over 250 ms. A double tap and drag (quick scale) zooms continuously, on the View.
- **Tap**: hit-tested in diagram coordinates under the current transform. The tolerance
  (`tapToleranceDp`, 12 dp) is on screen, so it is divided by the zoom. With gestures on, a tap
  fires once the double-tap timeout (300 ms) has passed; with gestures off, at once. A finger that
  stops a fling is not a tap.

### Accessibility

- Element nodes (View: `ExploreByTouchHelper` virtual views; Compose: semantics children) take their
  bounds from the current transform, at least 12 dp on screen each way, clipped to the view
  (`DiagramFit.accessibilityBox`; unclipped, a long edge at 4x can pass 32767 px, past what Compose
  constraints hold). An element panned fully out of the view keeps a 1 px sliver at the nearest
  edge, so swiping through the elements still reaches it. On the View, screen-reader or keyboard focus on an element pans it into view.
- The container is scrollable while the diagram overflows: scroll forward and backward (and left,
  right, up, down on the View) pan by 80 % of the view. Compose exposes the same through `scrollBy`
  and the horizontal and vertical scroll axis ranges.
- Two custom actions, **Zoom in** and **Zoom out**, zoom by 1.5 about the centre of the view, within
  the pinch bounds. They are absent when gestures are off.

### Known differences and limits

- Compose has no hook for screen-reader focus, so focusing a sliver element does not pan it into
  view there; the scroll actions do.
- Quick scale (double tap and drag) is View-only; Compose's `detectTapGestures` has no equivalent.
- The transform is not saved across activity recreation.
- The accessibility strings (the Zoom in and Zoom out action names, element descriptions and the
  summary) are English only for now, in both views and on iOS.
