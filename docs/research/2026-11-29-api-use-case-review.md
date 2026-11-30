# API review by use case: lists, gestures, full screen, styling, validation

- **Date**: 2026-11-29T04:58-08:00
- **Reviewed**: main at `751a61e6c` (21 diagram families; Compose `Mermaid()`, Android `MermaidView`, SwiftUI `MermaidView`, UIKit `MermaidUIView`, and both cores).
- **Method**: five independent read-only reviews, one per question:
  - diagrams in scrolling lists, gestures and full screen;
  - styling;
  - validation inside the repo, with throwaway JVM probes and Mermaid 12.2.0 run through `tools/oracle`;
  - how web Mermaid and its tools validate (npm packages downloaded and run in a scratch directory);
  - an inventory of common use cases against the API.

  Two hands-on checks of the untested hosting setups followed, on the iOS Simulator and an Android emulator (section 1.2). File and line references are to `751a61e6c`.
- **Builds on**: the [design review of 2026-11-27](2026-11-27-fable-design-review.md). Its API items (too wide, flowchart-only words, missing hooks, stale rows) are fixed and not repeated here; its "full-screen affordance" recipe is still open and is covered in section 3.

## Verdict

The basics are right and tested for the main case, a diagram in a list row on any of the four views:
- rows are as tall as their diagrams, also when a diagram arrives off screen;
- a reused row never shows the previous message's diagram;
- the list and the diagram share gestures sensibly;
- streaming, dark mode and text size work;
- every failure is a coded diagnostic.

What is missing is mostly what a chat app builds **around** the diagram:
- a way to open it full screen;
- long press for copy and share;
- a gesture setting with the same meaning on both platforms;
- styling that follows the app's theme without knowing Mermaid's theme quirks;
- a validation call that tells a server or an agent what the phone will do, in a form a program can read.

Three things are cheaper now than after 1.0:
- **The gesture settings** mean different things on Android and iOS (section 2).
- **The shared value types** (`MermaidStyle`, `MermaidOptions`, `MermaidZoom`, the tap event, the state) live in the Android and UIKit modules. A later Compose Multiplatform or macOS view would need them moved, which breaks the API (section 7).
- **Diagnostics** have no machine-readable form yet. Choosing an interoperable shape now (section 5) avoids a second format later.

## 1. Diagrams in a scrolling chat list

### 1.1 What is covered

| Setup | Row height | Reused row | Gestures against the list | Zoom after scrolling away |
|---|---|---|---|---|
| Compose `Mermaid()` in `LazyColumn` | tested (`LazyRowHeightTest`) | fresh state per item key; not tested in a list | tested (`ListScrollTest.lazyColumn*`); at the diagram's edge the drag passes to the list by nested scroll | kept (`rememberSaveable`), untested in a list |
| `MermaidView` in `RecyclerView` | tested (`RowHeightTest`) | tested (`ContentIdentityTest`) | tested (`ListScrollTest.recyclerView*`) | reset by a new content id; no public way to restore it |
| SwiftUI `MermaidView` in `List` / `LazyVStack` | tested (`RowHeightTests`, demo UI test) | tested (`ContentIdentityTests`) | tested (demo UI test); pinch in a `List` untested | lost unless the host keeps a `MermaidViewportState` per message |
| `MermaidUIView` in `UICollectionView` | tested (demo) | tested | tested (demo UI test) | host can keep `viewportSnapshot` per message |
| `MermaidUIView` in `UITableView` | only the recipe in `docs/ios.md`; **checked by hand: wide rows go blank, the recipe makes the table jump** (section 1.2) | checked by hand: pass | checked by hand: sideways pan fails | as above |
| Compose `Mermaid()` in a `ComposeView` row of a `RecyclerView` (old hosts new) | tested (`ComposeViewInRecyclerViewTest`, 2026-11-30): pass | tested: pass | tested; **a zoomed vertical drag went to the list**, fixed 2026-11-30 (section 1.2) | untested |
| SwiftUI `MermaidView` in `UIHostingConfiguration` cells (old hosts new) | **checked by hand: pass** (section 1.2) | checked by hand: pass | checked by hand: pass | **lost, even with a state per message** |
| Android `MermaidView` via `AndroidView` in `LazyColumn` (new hosts old) | **checked by hand: 53 of 242 rows wrong**, left at the placeholder's height; fixed and tested (`AndroidViewInLazyColumnTest`) 2026-11-30 (section 1.2) | tested: pass with `onReset = { it.clear() }`, now in kotlin/merfolk-android/README.md | tested: pass | reset |

The fourth hybrid, `MermaidUIView` in a SwiftUI `List` through `UIViewRepresentable`, is what SwiftUI `MermaidView` already is.

### 1.2 Hands-on checks of the untested setups

**iOS** (iPhone 17 Pro Simulator, iOS 27.0; real touches in the demo app, plus package tests). Three hosts:
- **A**: SwiftUI `MermaidView` in `UIHostingConfiguration` cells of a collection view list.
- **B**: `MermaidUIView` in a `UITableView`, following `docs/ios.md`.
- **C**: SwiftUI `MermaidView` in a `UIHostingController` inside a table cell.

| Check | A | B | C |
|---|---|---|---|
| Row height, including diagrams drawn while hidden | pass (worst 0.2 pt over 394 rows) | pass, but UIKit asserts "cell already prefetched" about 25 times a run and the table jumps (a scroll to the top landed at 5,487 pt) | pass |
| Row grows as a streamed diagram grows | pass (146 → 412 pt, gap constant) | pass | pass |
| Reused cell never shows the previous diagram | pass, 0 stale over two sweeps | pass | not reached |
| Vertical swipe scrolls the list | pass | pass, jumpy | pass |
| Sideways swipe pans a wide diagram | pass | **fail: the wide row is blank** | **fail: blank** |
| Pinch zooms, list still | pass (0.79 → 2.45) | row stays blank | as B |
| Zoomed in: vertical pan, then the list at the edge | pass | pass | pass |
| Tap on empty diagram space reaches the host's handler | **no** | **no** | **no** |
| Long-press context menu | works | works | works |
| Zoom kept after reuse | reset by default; **lost** even with a `MermaidViewportState` per message | kept with a snapshot saved per message | not measured |

Four bugs, all confirmed in the code:

1. **A `MermaidUIView` sized to zero and back goes blank and stops panning.** Tables size cells to zero for a moment. The zero-size branch of `DiagramViewport.update()` clears the scroll content size but keeps the content view's size (`DiagramViewport.swift:203-212`). When the real size comes back, the "has the size changed" check at line 228 skips restoring it.
2. **The table recipe in `docs/ios.md` causes the asserts and jumps.** It calls `performBatchUpdates` from `onStateChange`, which fires synchronously inside `setSource`, so inside `cellForRowAt`. `tableView.selfSizingInvalidation = .enabledIncludingConstraints` (iOS 16) streams correctly with no jumps.
3. **SwiftUI drops a per-row viewport state on reuse.** `updateUIView` sets the new source before detaching the old state (`MerfolkSwiftUI.swift:400-403`). New content resets the zoom, so the outgoing message's state saves nothing. Adding `.id(message.id)` works around it.
4. **`.frame(height: 200)` does not cap SwiftUI `MermaidView`.** It stays 856 pt tall, spills 328 pt over its neighbours above and below, and cannot pan inside the box (`MerfolkSwiftUI.swift:423-429`). `MermaidUIView` with a 200 pt height constraint works: it clips, fits to 0.79 and pans inside.

Bugs 1 to 3 are fixed on main (`2dcd46219`, `20b8cdb39`, `682c0cc98`), each with a regression test that failed before its fix. The fix for bug 1 also covers a second case: a cleared or reused view given a diagram of the same size as its last one lost its content size too. Kotlin had neither bug 1 nor bug 3. Bug 4 changes what a bounded height means for SwiftUI, so it is part of plan item 5.

Taps: merfolk's single-tap recognizer always begins and cancels the touch (`DiagramViewport.swift:551-554`), and a tap on no element is dropped (`MermaidUIView.swift:810`). A host's `.onTapGesture`, `didSelectItemAt` or cell recognizer never hears a tap on the diagram; a tap in the cell margin does. This is what section 3's `onBackgroundTap` is for.

What a host writes, as verified:
- **A**: `cell.contentConfiguration = UIHostingConfiguration { MermaidView(text, isComplete: done, contentID: id) }`, with `reconfigureItems` for each update.
- **C**: `host.sizingOptions = .intrinsicContentSize`, the hosting view pinned to the content view, `selfSizingInvalidation = .enabledIncludingConstraints`, and `reconfigureRows` for updates; and `host.view.invalidateIntrinsicContentSize()` each time `rootView` is set (added 2026-11-30, see History).

**Android** (Pixel 10 Pro emulator; real touches injected). The emulator went down partway through, so only one of the two hosts was measured:
- **A**: Android `MermaidView` in `AndroidView` items of a `LazyColumn`, with `onReset = { it.clear() }`. Measured.
- **B**: Compose `Mermaid()` in a `ComposeView` row of a `RecyclerView`. Its run never laid out a row, so the result is not evidence; it is still to be run.

| Check | A |
|---|---|
| Row height, including diagrams drawn while off screen | **fail**: 53 of 242 row checks wrong, worst by 2,724 px, and a wrong row stays wrong while on screen |
| Row grows as a streamed diagram grows | pass (435 → 1,761 px, each equal to its diagram) |
| Reused row never shows the previous diagram | pass: 296 frames, 0 wrong; 30 views served 87 resets |
| Vertical swipe scrolls the list | pass (591 of 600 px) |
| Sideways swipe pans the wide diagram | pass (570 px; list 0) |
| Pinch zooms, list still | pass (1.00 → 1.98; list 0) |
| Zoomed in: vertical pan, then the list | not measured (the test crashed; fixed, not rerun) |
| Tap on empty diagram space reaches an outer `Modifier.clickable` | **no** |
| `MermaidView.setOnClickListener` | fires only on an element, **together with** `onTap` |
| `MermaidView.setOnLongClickListener` | **never fires**; a long press ends as a tap |
| Zoom after scrolling far away and back | reset, as documented |

**The wrong heights equal the placeholder's estimate.** The likely cause, not yet confirmed:
1. `LazyColumn`'s prefetch measures an item's `AndroidView` without laying it out.
2. When the render lands, `MermaidView.kt:524` calls `requestLayout()`. Android stops that request at a parent whose own layout is already pending.
3. Compose re-measures an `AndroidView` only when the request reaches its container.

The row keeps the estimate. The fix is likely in `MermaidView`, for example also invalidating the parent when the size changes. It needs a device to confirm, which is next once an emulator is up.

The tap and long-press results have the same cause as on iOS. Once a diagram is shown, `MermaidView.onTouchEvent` returns true without calling `super` (`MermaidView.kt:770`). `performClick()` runs only after an element is hit (`:1156-1158`), and long press is switched off (`:214`).

From the code, setup B is predicted:
- a zoomed vertical drag may go to the `RecyclerView`, because `Mermaid()` never asks its parent to hold back at touch-down as `MermaidView` does (`MermaidView.kt:778`);
- a tap on empty space will not reach the row's click listener;
- zoom resets on a new content id.

All three are unconfirmed.

**Measured and fixed (2026-11-30).** Both hosts are now demo tests on the Pixel 10 Pro emulator, `AndroidViewInLazyColumnTest` (A) and `ComposeViewInRecyclerViewTest` (B), with the checks above but the taps (they wait for section 3's `onBackgroundTap` and `onLongPress`) and the zoom after reuse. Run B's first attempt never laid out a row because the test polled the main thread alone: the compose rule drives every composition's frame clock, the `ComposeView` rows' too, and it moves only while the test waits through the rule. Results, before and after the two fixes below:

| Check | A: `MermaidView` in `AndroidView` items of a `LazyColumn` | B: `Mermaid()` in `ComposeView` rows of a `RecyclerView` |
|---|---|---|
| Row height, including diagrams drawn while off screen | **fail**: 52 of 242 row checks wrong (8 rows), worst by 2,724 px; **fixed**: 253 checks, 0 wrong, 16 rows drawn off screen and checked on screen | pass: 308 checks, 0 wrong (2 rows drawn off screen; the rule's clock lets few renders land while the test is not waiting) |
| Row grows as a streamed diagram grows | pass (435 → 699 → 1,230 → 1,761 px, each equal to its diagram) | pass (the same) |
| Reused row never shows the previous diagram | pass: 300 frames, 0 wrong; 30 views, 87 resets | pass: 217 samples of every row's semantics (1,190 elements), 0 wrong; 31 holders, 120 binds |
| Vertical swipe scrolls the list | pass (591 of 600 px; diagram still) | pass (591 px; 540 px on the wide diagram) |
| Sideways swipe pans the wide diagram | pass (570 px; list 0) | pass (591 px; list 0) |
| Pinch zooms, list still | pass (1.00 → 1.98; list 0) | pass (1.00 → 1.96; list 0) |
| Zoomed in: vertical pan, then the list | pass: the diagram pans to its edge (601 px), the list takes 1,184 px of the same swipe | **fail**: the diagram stays (592 of 1,183 px), the list scrolls 1,181 px; **fixed**: the diagram pans to its edge (592 → 1,184 of 1,184 px), the list takes 547 px of the same swipe and 540 px of the next |

A's cause is confirmed as predicted, logged at the moment each diagram lands: the AndroidView (`ViewFactoryHolder`) had been measured at the estimate (978 px) but not laid out (still 435 px, from its last item) and had a layout pending; its container (`AndroidViewsHandler`) had none, because it clears its own flag. `MermaidView.requestLayout()` stopped at the holder, nothing measured the item again, and the next event was a layout at 978 px. The fix (`fc8f2e13e`): when the size `MermaidView` asks for changes and the ancestors with a pending layout end below a view with none, the request is sent on from the top of them; in a plain view tree they reach the window and nothing more is sent. A Robolectric test with a container that keeps no flag, as `AndroidViewsHandler` does, fails without it (`RowHeightTest`).

B's prediction is confirmed: a View list takes a drag at the touch slop, before Compose sees that move, and Compose holds its View parents back only after it has used a move. The fix (`73b1a69da`): `Mermaid()` holds them back from touch down while the diagram can pan, and lets go when the drag is the list's or a vertical one reaches the diagram's edge, as `MermaidView` does; the release is posted, because Compose holds them back again after each move it uses. kotlin/merfolk-android/README.md now shows what a host writes for A and B.

### 1.3 Other list problems found

- **A fresh chat history starts every render at once.** The default placeholder is 0 tall until the parse finishes (`MermaidDiagram.kt:476`, `MermaidRenderLoop.kt:139`), so the first frame lays out every row and starts every render. The list tests work around this with a 160 dp placeholder (`LazyRowHeightTest.kt:128-131`). The estimated height exists and should be used from the first frame.
- **Rows jump as a streamed diagram grows**, once per completed statement, with no animation. That is fine as a default; an opt-in animated height change would help chat apps.
- **Every element of every diagram is its own screen reader stop.** In a long chat that is a lot of swiping. There is no summary-only mode for list rows, and UIKit resets `isAccessibilityElement` on every state change (`MermaidUIView.swift:847-860`), so a host cannot collapse it itself.
- **No prefetch.** `MermaidDiagram.render(…)` at the row's width warms the views' cache (`ios.md:185`), but this is not documented as prefetch. It must match the view's width class, style, text size and options exactly. On iOS it shares the render pool with visible rows, first come first served, with no priority. Since `c58f5f280`, which landed during this review, the pool has two lanes, not one queue.

The first, third and fourth are built (plan item 9, 2026-11-30: section 8).

## 2. Gestures: defaults and what a host can change

### 2.1 Today's defaults (all four views)

- **Pinch** zooms, always.
- **Double tap** steps through fit, readable, then twice readable.
- **One-finger sideways drag** pans, but only when the diagram is wider than the view.
- **Vertical drag** goes to the list, unless the diagram is zoomed in and can move that way. At the diagram's edge the drag passes to the list: mid-gesture on Android, and on the next drag on iOS (by design).
- **Diagonal drags** are decided at 45°, and a tie goes to the diagram.

So **yes, pinch-to-zoom and panning work inside a scrolling list by default**, and the list still scrolls. This is tested on all four views.

### 2.2 What a host can set, and what it cannot

| A host wants | Android View and Compose | UIKit and SwiftUI |
|---|---|---|
| No gestures; the list always scrolls | `MermaidZoom.FIXED` | `.width` fit plus zoom off; no named constant |
| Sideways pan, no zoom | **not possible**: `isEnabled = false` turns off panning too (`MermaidView.kt:799`; `Mermaid.kt:469,473`). With the default readable fit, a wide diagram is then cut off and unreachable, even by screen reader scrolling. | `isZoomEnabled = false` keeps panning (tested). `docs/ios.md:70` wrongly says `.mermaidZoom` covers panning. |
| Full pan and zoom in a list | the default | the default |
| One finger always scrolls the list; two fingers pan | no | no |
| Pinch without double tap, so element taps fire at once | no; every element tap waits 300 ms while zoom is on (`MermaidView.kt:1105`) | no (`DiagramViewport.swift:545-549`) |
| A capped height with panning inside | should work (the fit reads a bounded height, `DiagramViewport.kt:161`); untested | UIKit should work; **SwiftUI cannot**: `sizeThatFits` ignores the proposed height (`MerfolkSwiftUI.swift:423-430`) |
| Reset zoom when the row scrolls away | no | no |
| Restore zoom in a recycled row | Compose by default; **Android View: no** (no public snapshot, `zoomTo(scale)` takes no centre) | with a snapshot or state kept per message |

The names also differ, on top of the meanings:
- `maxScale` / `maximumScale`, `minTextSize` / `minimumTextSize`, `isEnabled` / `isZoomEnabled`;
- `tapToleranceDp` (Float) against `tapTolerance` (Dp in Compose, CGFloat on iOS);
- `MermaidViewport.visibleBounds` / `minScale` against `visibleRect` / `minimumScale`;
- in the tap event, `x`, `y`, `viewBounds` against `location`, `viewFrame`.

SwiftUI's `.mermaidZoom(false)` resets an outer `maximumScale`, and `.mermaidFit` resets `minimumTextSize` (`MerfolkSwiftUI.swift:191-205`). Compose has no `onViewportChange`.

### 2.3 Proposal: one gesture value, the same on both platforms

Replace the four iOS properties and two SwiftUI modifiers with the value type Kotlin already has. Give it one more field for pan and zoom, and named presets for the two common screens:

```kotlin
MermaidZoom(
    fit = MermaidFit.READABLE,             // WIDTH, READABLE, CONTAIN (new: both axes, may scale up to a cap)
    gestures = MermaidGestures.PAN_AND_ZOOM, // NONE, PAN, PAN_AND_ZOOM
    pan = MermaidPan.ONE_FINGER,           // ONE_FINGER (today), TWO_FINGERS (one finger always scrolls the list)
    doubleTap = true,                      // false: element taps fire at once
    maxScale = 4.0, minTextSize = 11.0,
)
MermaidZoom.INLINE   // today's default, for list rows
MermaidZoom.FIXED    // NONE, WIDTH: a picture; the list always scrolls
MermaidZoom.VIEWER   // CONTAIN, free pan in both axes, scale up to the cap: a full-screen viewer
```

```swift
MermaidView(text).mermaidZoom(.inline)        // one modifier, one value
view.zoom = .viewer                           // UIKit: one property
```

This answers "sane defaults but very configurable". The default stays as it is, which the list tests already hold. Each thing a host might want is one field, and both platforms mean the same thing by it. It also fixes the unreachable wide diagram on Android, because `PAN` is a state of its own.

## 3. Inline in a list, tap to open full screen

Nothing is built in, and today a host cannot easily build it:

- **A tap on empty diagram space reaches nobody.** `onTap` fires only on an element (`MermaidView.kt:1153-1159`, `MermaidUIView.swift:809-812`, `Mermaid.kt:503-507`). Android `MermaidView` never calls `super.onTouchEvent` once a diagram shows (`:770`), so the view's click and long-click listeners never fire. It also turns long press off (`:214`).
- **Only Compose can show a diagram it already has** (`Mermaid(MermaidState.Ready(diagram))`, preview tier). The other three must set the source again. That is a cache hit only at the same width class, style and text size. A landscape or tablet viewer is a different width class, so the diagram is laid out again.
- **No fit fills the screen.** `WIDTH` already fits both axes when the height is bounded, but it never scales up past 1×. SwiftUI cannot take a height at all.
- **Zoom cannot be handed over on Android.** iOS has a tested `MermaidViewportSnapshot`. Android View has only `onSaveInstanceState`. Compose has no snapshot, and one viewport state belongs to one `Mermaid()` at a time.

**Proposal.** Ship a viewer in each UI module, built from small pieces that are useful on their own:

1. **`onBackgroundTap`** (a tap on no element) and **`onLongPress(element?)`** on all four views. Stop swallowing long press on Android View. These also serve copy/share menus.
2. **Show a given diagram**: `MermaidView.setDiagram(diagram)`, `MermaidUIView.setDiagram(_:)`, `MermaidView(diagram:)` in SwiftUI, and Compose's `Mermaid(state)` promoted to stable.
3. **The `CONTAIN` fit** and the `VIEWER` preset (section 2.3). SwiftUI gets an opt-in to fill the proposed height.
4. **A viewport snapshot on Kotlin**, Parcelable, on `MermaidView` and `MermaidViewportState`, matching iOS.
5. **The viewer** is a view, not navigation. The host presents it with its own `Dialog`, `fullScreenCover` or `present`:
   - Compose `MermaidViewer(diagram, onDismiss)`;
   - SwiftUI `MermaidViewer(diagram:)`;
   - UIKit `MermaidViewerController`;
   - Android `MermaidViewerDialog`.

   It has the `VIEWER` zoom and slots for close, share and copy source. It starts from the row's snapshot, and the row gets the viewer's zoom back on close.

One design choice inside the viewer:
- **Show the row's diagram as it is**: instant, and the same shape the reader just saw.
- **Lay it out again for the screen**: with free pan in both axes, the phone-width adaptations (direction flips, stacking) are not needed, so `AS_AUTHORED` may read better.

Recommendation: show the row's diagram by default, plus a "lay out as written" option.

## 4. Styling

### 4.1 What a host can set

| Setting | Effect | Notes |
|---|---|---|
| `colorScheme` automatic / light / dark | repaint | Compose's automatic follows `isSystemInDarkTheme()`, not the app's own dark toggle (`Mermaid.kt:346`); SwiftUI follows the environment |
| `font` system or named | layout again | Kotlin takes a `Typeface`; Swift takes a name only |
| `fontSize`, default 14 | layout again | scaled by the user's text size |
| `drawBackground`, default true | repaint | paints the theme background (`#333` in dark), which rarely matches a chat bubble |
| `colors` by Mermaid `themeVariables` name, light and dark | repaint | 15 named constants, about 220 names work as strings (`pie1`, `actorBkg`, `taskBkgColor`, …); an unknown name is dropped **silently** |
| `borderColor(slot)` / `clusterFill(slot)` | repaint | the per-subgraph arrays; the border slots also colour git branches |
| `sourceTheme` honor / ignore | repaint | `ignore` drops only the source's `themeVariables` colours; `classDef`, `style`, `linkStyle` and layout settings still apply |

The source's `theme`, `look`, `darkMode`, `fontFamily`, `fontSize` and `themeCSS` are ignored with the `MF2008` note. `themeVariables.fontFamily` and `fontSize` are skipped with no note, so the README slightly overstates it.

**The README's headline example does not do what it suggests.** Setting `primaryColor` never recolours nodes, as in Mermaid itself: Mermaid's default theme fixes `mainBkg`, `nodeBorder` and `clusterBkg` in its constructor, and the fixture `theme/light-primary-color` records "mainBkg stays white". With `#ff6600`, the derived `edgeLabelBackground` comes out `#6600ff` behind dark text, about 2.1:1 contrast. A host matching its brand colour has to know to set `mainBkg` and `nodeBorder` instead.

### 4.2 What a host cannot set, and why

| Not settable | Reason given | Sound? | How much chat apps want it |
|---|---|---|---|
| Another look (`handDrawn`, `classic`) or a source `theme:` | one look, the owner's scope decision of 2026-11-15; keeps a scheme switch repaint-only | yes, for 1.0 | low |
| Stroke width, corner radius, shadow, arrow size | "host overrides are colours only, so a scheme switch is always a repaint" | weak: one value for both schemes keeps the switch a repaint. The real reason is scope, and the internal geometry type is already parameterised. | medium for radius and shadow |
| Spacing, padding, label width | none | inconsistent: the source can set them, the host cannot. The phone fit covers most of the need. | low |
| A Material 3 or iOS system palette in one line | after 1.0 | scope only | **high** |
| Stopping an untrusted source's colours and sizes | after 1.0 | half: nothing protects against model output | **high** |
| Increase Contrast, Reduce Transparency, Bold Text | designed in the theming doc, section 6, not built | the design is sound | medium |

**Untrusted sources.** Precedence, lowest first: merfolk's defaults, host colours, the source's `themeVariables`, then element styles. With the default `honor`, the model's colours beat the app's. `ignore` cannot stop element styles:
- `style A fill:#fff,color:#fff` draws white on white;
- `font-size:1px` draws 1-point text, because the readable floor applies only to the base size (`ElementStyles.kt:30`, `SceneBuilder.kt:784`).

There is no contrast check outside C4 boundary text.

### 4.3 Proposal

1. **One-line platform palettes**, without widening the style API:
   - `MermaidStyle.material3(lightScheme, darkScheme)` in Compose;
   - `MermaidStyle.system` on iOS, from `UIColor` system colours with high-contrast variants resolved.

   Fix the README's `primaryColor` example to set `mainBkg` and `nodeBorder`. Warn in debug builds about an unknown token name.
2. **An untrusted-source policy**: `MermaidStyle(sourceStyles = ALL | LAYOUT_ONLY | NONE)`. Add an opt-in contrast floor (text 4.5:1, borders 3:1) applied at paint time, and a floor on element font sizes. This needs the same arithmetic in both cores, ported line by line like the rest.
3. **Platform idioms**:
   - Compose `LocalMermaidStyle`, and a dark flag the host can pass;
   - `FontFamily` → `MermaidFont`, and `UIFont` on Swift;
   - Kotlin presets `MermaidStyle.LIGHT` / `DARK`;
   - a Java-callable `MermaidToken.of(String)`. Today `MermaidToken` is a value class, so Java cannot set colours at all.
4. **Build the designed accessibility handling**: Increase Contrast and Bold Text.
5. **Later, if asked for**: corner radius, shadow on/off and stroke width, as values shared by light and dark. This widens the screenshot test matrix, and corner radius also feeds the layout, so it is not repaint-only.

## 5. Validation, and feedback for the agent that wrote the diagram

### 5.1 What exists

- **`Merfolk(limits).parse(source, ParseMode.STRICT)`** in `merfolk-core`, plain JVM with only the Kotlin standard library, and the same in `MerfolkCore`, which builds and is tested on Linux. It runs on a server today.
- **Strict mode stops at the first error**, as Mermaid does. Lenient mode, which the views use, lists every problem at once and skips the bad statements.
- **Each diagnostic has a code** (`MFxxxx`), a severity, a message and a `SourceRange`: 1-based line and column, UTF-16 offsets, exclusive end. Some messages are already "Expected X, found Y".

### 5.2 Does it match web Mermaid?

**On accept or reject, yes, in the safe direction.** On the 4,863 sources harvested from Mermaid's own repository, strict mode and `mermaid.parse` 12.2.0 disagree on 6 sources:
- 4 `flowchart-elk`;
- 1 `<img>` in a label;
- 1 Gantt chart with multi-line frontmatter.

All 6 are sources merfolk rejects and Mermaid accepts. No source is recorded that strict mode accepts and Mermaid rejects. The validation probe ran 29 more hand-written sources through both, and they agreed on every one. The other deliberate differences go the same way: merfolk's limits, and diagram types it does not draw.

So **a server that gates on merfolk's strict parse never lets through a diagram that web Mermaid 12.2.0 rejects.** The cost: it also turns away the few constructs merfolk cannot draw, which the phone could not draw either.

Three caveats:
- **Mermaid is now at 12.4.0** (released 2026-11-27). A web client on a newer Mermaid accepts more than 12.2.0 did; that skew is fine for a gate.
- **Strict acceptance does not guarantee the phone draws it.** Some failures appear only when laying out:
  - `MF2521`, a Gantt chart Mermaid cannot schedule;
  - `MF2681`, a Sankey loop;
  - `MF3006`, too large;
  - a subgraph cycle that leaves an empty model;
  - the 2-second deadline.

  Mermaid's own `parse` also passes the first two, and its render then fails.
- **Lenient warnings in the `MF1xxx` range are sources the web rejects.** A server that checks only "does it render on the phone" lets through diagrams a web client will show as errors.

**On positions and messages, deliberately not.** Mermaid's older (jison) parsers count lines from the end of the frontmatter, count columns from 0, and point at the last good token. Its newer (Langium) parsers count from 1. merfolk's positions are better and should stay; agreement should be on the verdict, not the text.

### 5.3 What an agent gets today

The validation probe ran eight realistic model mistakes through both modes:

| Mistake | merfolk says | Can a model fix it from that? |
|---|---|---|
| `A[foo (bar)]` | `MF1003` 2:9 "Expected ']', found '('" | partly: where, not "quote the label" |
| `end` as a node id | `MF1003` "'end' is a keyword and cannot be a node id" | yes |
| a subgraph with no `end` | `MF1005` "Subgraph 'S' is not closed with 'end'…" | yes |
| a sequence message with no `:` | `MF1003` "Expected ':' and the message…" | yes |
| a ```` ```mermaid ```` fence left in the text | `MF1001` "Unknown diagram type; found '```mermaid'" | mostly. **A closing fence alone is accepted, by Mermaid too, and draws a node labelled ```** |
| `flowchar TD` | `MF1001` "…found 'flowchar TD'" | mostly; no "did you mean `flowchart`" |
| invalid JSON in `%%{init}%%` | accepted, as by Mermaid; `MF2008` note | yes, if the model reads notes |
| smart quotes `A[“foo (bar)”]` | `MF1003` "Expected ']', found '('" | **no**: the model thinks it already quoted the label |

Problems that would stop an agent or a server from using these today:
- **No machine-readable form.** Diagnostics have only a `toString`; the JSON format exists only in the tests.
- **No hints or links.** There is no hint field and no link to a code's documentation.
- **No single "what will the phone do" call.** That decision lives in the view modules (`RenderPipeline.quick`, `MermaidRenderer.kt:444-457`, `MermaidRendering.swift:669-677`). The scene stage is internal on Kotlin and package-only on Swift.
- **Nothing to run.** There is no CLI, and `merfolk-core` is not on Maven Central yet.
- **Silent drops.** Icons are dropped without any diagnostic.

### 5.4 What the web ecosystem does

- **Mermaid's own `parse`** returns `{diagramType, config}`, or `false` with `suppressErrors`.
  - In bare Node a valid flowchart fails (`DOMPurify.addHook is not a function`), so servers run it under jsdom.
  - `mermaid-cli` needs a headless Chromium.
- **mermaid-validator** is the closest thing to a shared known-good web check:
  - it pins the official Mermaid plus jsdom as "the canonical syntax authority";
  - it emits JSON with spans, `help` and `fixes`;
  - it has a language server.
- **maid**, from probelabs, has good codes for model mistakes (`FL-LABEL-PARENS-UNQUOTED`, `SE-MSG-COLON-MISSING`) and an MCP tool with autofix. It uses its own grammar for five types, so its verdicts can differ from Mermaid's.
- **Pele**, Obsidian's renderer, which replaced Mermaid in Obsidian 1.15, throws `{code: unsupported-diagram | syntax | semantic | limit, line, column, snippet}` and publishes its limits.
- **The common rule**: lints and fixes never change the verdict. Repair loops that feed the parse error back to the model work "in most cases" (GenAIScript).
- **Interop shape**: the LSP `Diagnostic` (0-based UTF-16 positions, `code`, `codeDescription.href`, `source`, `data`), which editors and mermaid-validator already read.

### 5.5 Proposal

1. **`validate()` in both cores, giving the phone's verdict in one call**:

   ```kotlin
   val report = Merfolk().validate(source)       // never throws; runs strict + lenient + layout
   report.verdict          // DRAWS, DRAWS_WITH_WARNINGS, FAILS: what the phone will show
   report.mermaidAccepts   // the strict verdict: on the harvested corpus, never true where mermaid.parse 12.2.0 rejects
   report.diagramType      // Mermaid's detectType ids: "flowchart-v2", "sequence", …
   report.diagnostics      // code, severity, phase (parse / layout / limit), range, message, hint, fixes
   report.toJson()         // LSP-shaped diagnostics, plus merfolk's 1-based line and column for display
   report.toPromptText()   // the source line, a caret, the message and the hint, for the model
   Merfolk.MERMAID_VERSION // "12.2.0", so a server can report what it checked against
   ```

   It moves the views' "will it draw" decision into the core. It lays out with the deterministic `TestTextMeasurer` and the deterministic 50,000,000-unit work budget, which stands in for the 2-second deadline. Make the Swift scene reachable for it.
2. **Hints for the common model mistakes**, which never change the verdict:
   - quote a label that has `()[]{}|`;
   - `end` → `End`;
   - remove the fence or the prose before the header;
   - "did you mean" for a misspelt diagram type;
   - smart quotes → straight quotes;
   - a pipe label in a sequence diagram is flowchart syntax.

   Collapse the cascade of warnings that one mistake causes in lenient mode.
3. **Opt-in repair** at a server gate: `Merfolk().repair(source)` returns the fixed text plus a list of each fix, for the safe cases above. Plus a warning for each thing lenient mode will drop (statements, icons, HTML), so silent drops stop.
4. **A `merfolk check` CLI**: a self-contained jar, plus a Swift executable for Linux. It takes `--json` and has exit codes, so an MCP tool or a CI step can wrap it. Publish `merfolk-core` to Maven Central with the 0.1.0 release.
5. **A short prompt guide** for agents: the subset that draws the same everywhere (strict-valid, no HTML but `<br>`, within merfolk's limits, none of the newest diagram types). Plus a server recipe that runs both gates, merfolk strict for the phone and web, and optionally mermaid-validator for a newer web Mermaid.

For streaming, a text that is not yet complete stays "incomplete", not an error, as the views already do. A "can this prefix still become valid" check would let a harness stop a generation early, but it is hard and can wait.

## 6. Other common use cases

| Use case | Covered? | Gap |
|---|---|---|
| Markdown renderers: Markwon, mikepenz's multiplatform renderer, MarkdownUI, Textual, Down | yes, as recipes | The recipes pass no content id or style and are not compiled in CI. No recipe for compose-richtext, jeziellago's compose-markdown, swift-markdown or `AttributedString(markdown:)`. |
| Splitting a message at its mermaid fences | copy-paste helper in the recipes | **Bug**: a mermaid fence inside a ```` ````markdown ```` fence is split out. Capital `Mermaid` is not matched. Fences in list items stay code (models nest them there often). Belongs in the library, tested, with a stable key per part (to use as the content id) and its offset in the message (to map diagnostics). |
| Live editor preview | yes (`contentId`, last good diagram kept, ranges) | no element highlight for the cursor; ranges are relative to the fence body |
| Image export, share, notification, widget | yes (`render` + `bitmap` / `image`) | no share or copy helpers, no `Transferable`; vector PDF only by drawing into a PDF context, undocumented |
| SVG export, rendering on a server | no | the scene is internal, and there is no headless renderer |
| Long press, context menu | iOS only, by hand | Android View turns long press off; nothing in Compose or SwiftUI (section 3) |
| Select, highlight or scroll to an element from code | no | `reveal` exists only on the internal viewport |
| One dark diagram in a light chat | yes | Compose's automatic follows the system, not the app |
| Host UI and snapshot tests | partly | Android and Compose elements have no test id; no idle signal; `TestTextMeasurer` is preview tier |
| macOS, Catalyst, visionOS, watchOS | no | The UI modules compile empty on macOS. watchOS likely fails to compile (`canImport(UIKit)` is true there) (unverified). The renderer is nearly pure CoreGraphics, so a macOS image path is cheap. |
| ChromeOS and iPad pointer | partly | iOS gets trackpad pan and pinch from `UIScrollView`; Android has no mouse wheel or ctrl-scroll zoom |
| Compose Multiplatform, Flutter, React Native | no | see section 7 |

## 7. API shape

- **Shared value types live in the platform modules.** `MermaidStyle`, `MermaidOptions`, `MermaidZoom`, `MermaidFit`, `MermaidAdaptation`, `MermaidColorScheme`, `MermaidToken`, `MermaidColor`, `MermaidState`, `MermaidTapEvent`, `MermaidElement` and `MermaidViewport` are in `com.makeramen.merfolk.android` and `MerfolkUIKit`. Compose's `Mermaid()` signature uses the Android ones.
  - A Compose Multiplatform view, or an AppKit view on macOS, would need them in the cores.
  - Moving them after 1.0 is a breaking change.
  - The Kotlin core is close to multiplatform-ready: no `Regex`, one `IdentityHashMap`, about 22 `Character.*` calls.

  Recommendation: before 1.0, move the platform-neutral types into the cores. Keep only those that hold a platform type (`MermaidFont` with a `Typeface`; `MermaidDiagram` with its drawing) in the UI modules.
- **One vocabulary** across platforms:
  - Kotlin `maxScale` / `minTextSize` against Swift `maximumScale` / `minimumTextSize`: pick one pair;
  - pick Float or Double for scale on Kotlin; it is both today;
  - put `contentId` right after `isComplete` in Compose, as on the other three;
  - give View and UIKit the placeholder and error hooks Compose and SwiftUI have.
- **Internals in the API dumps.** The nine Android plumbing types (`DiagramFit`, `DiagramViewport`, `MermaidRenderLoop`, `MermaidRendering`, `MermaidRequest`, `MermaidStream`, `SceneRenderer`, `StaticLayoutTextMeasurer`, `MermaidDebug`) are all `@MerfolkInternal` with an error-level opt-in. No app needs them. They still appear in `merfolk-android.api`, which makes the dump read wider than it is. Java callers are not stopped by Kotlin's opt-in.
- **Stale docs**:
  - `kotlin/merfolk-android/README.md:109,145,202` say `MermaidView` keeps no zoom across recreation; it does, and it is tested;
  - `docs/design/2026-11-21-pan-and-zoom.md:18,23` use old names;
  - `docs/ios.md:70` says `.mermaidZoom` covers panning.

## 8. Plan, ranked

**Where it stands (2026-11-30T08:32-08:00).**

Built and on main: plan items 1 to 5 and 10, as designed in [the view API before 1.0](../design/2026-11-29-view-api-before-1-0.md) and [validation](../design/2026-11-29-validation.md).
- **Validation**:
  - `validate()`, JSON and text forms, and hints, in both cores (`a239465a4` to `6128f2746`);
  - errors where Mermaid rejects (`dab6030a8`), and the `;` hint (`79b087e5a`);
  - `merfolk check` as a jar and as a Swift executable.
- **The shared values in the cores**: steps 1 and 2, `dd703f445` to `5452dab4c`.
- **The gesture value**:
  - one value with `gestures` and `doubleTap` (`5f9f5de6b`, `3272c2d39`);
  - two-finger pan (`8b4271fbc`, `024fa4fdb`);
  - the contain fit and `VIEWER` (`4bc179914`, `a1ba09860`).
- **SwiftUI's `.mermaidMaxHeight`** (`689d3fc87`). It is opt-in, not a default: section 3.4 of the design says why.
- **Showing a given diagram and viewport snapshots on Kotlin**: `c9d6936c0`, `d3430090f`.
- **Taps on empty space and long press**: `685270faa`, `06ce6548a`.
- **The full-screen viewers** in all four UI modules, and "tap to open full screen" in both demos: `5ba0d8a81` to `fc48acdee`.
- **The hosting setups**:
  - kept as device and UI tests (`29a18d07a`, `b68b3198d`, `7bc920781`);
  - `MermaidView` in a `LazyColumn` fixed (`fc8f2e13e`);
  - `Mermaid()` in a `RecyclerView` fixed (`73b1a69da`);
  - the hosting-controller row recipe (`ddd2c5c42`).
- **Bugs found while building**:
  - Compose's taps ignored the touch slop, so a swipe was a tap and two swipes a double-tap zoom (with `8b4271fbc`);
  - the Android render loop wrote Compose state off the main thread under the unconfined test rule (`6e39f5b04`);
  - three tests passed only in a given order.
- **Stale docs**: fixed along the way.
- **The fence splitter** (item 6), added 2026-11-30T07:24-08:00: `MermaidMarkdown.split` in both cores, as [its design](../design/2026-11-30-markdown-fences.md) says, with 24 conformance fixtures (`8d5896ec1`, `9871e5df8`); every recipe calls it, with content ids and a style (`acd51c8fc`). The recipes' calls into merfolk are compiled by the core tests; the recipes themselves are still not built in CI.

- **List defaults** (item 9), added 2026-11-30T08:06-08:00, as [its design](../design/2026-11-30-list-defaults.md) says, each part Kotlin then Swift:
  - a new diagram's placeholder has a height from the first frame, guessed from the source text (`607f4ced9`, `bce13e5df`): a fresh history of 50 diagrams binds 3 `RecyclerView` rows and composes 4 `LazyColumn` items (was 50 each), and asks a `UICollectionView` for 5 cells (was 50) and a SwiftUI `List` for 5 rows (was 16);
  - `MermaidAccessibility.SUMMARY` makes a diagram one screen-reader stop, and UIKit no longer resets `isAccessibilityElement` on every state change (`2e9b4a382`, `4a4018ffa`);
  - `MermaidPrefetch` lays a row's diagram out ahead under the view's own key, below the visible renders (`7e7f8adaf`, `844dc2841`).

- **Styling** (item 7), added 2026-11-30T08:32-08:00, as [its design](../design/2026-11-30-host-styling.md) says, each part Kotlin then Swift:
  - what a source may change, `MermaidSourceStyles` (`ALL`, `THEME_FROM_HOST`, `COLORS_FROM_HOST`, `NONE`), replacing `MermaidSourceTheme`, and the text floor `minFontSize`, both applied when the scene is built (`6953786bb`, `e9d503520`);
  - the contrast floor, `MermaidContrast` and `ContrastFloor`: text 4.5:1 and strokes 3:1 against what is behind them, the same arithmetic in both cores, with high-contrast `MermaidColor` variants (`6953786bb`, `e9d503520`, `4d0af6dbd`); ten `host-style` fixtures pin the scene under each policy and the floor's colours, which both regenerators write byte for byte;
  - the `primaryColor` trap: the README's example sets `mainBkg` and `nodeBorder`, named tokens for pie, sequence, Gantt and git, a table of which token paints what, and a debug-build log line for a token no family reads (`ThemeTokens`);
  - one-line palettes: iOS `MermaidStyle.system` and `system(accent:base:)`; Android's Material 3 palette is a recipe the demo compiles, not an artifact; Compose's `LocalMermaidStyle` and `LocalMermaidDarkTheme`; `rememberMermaidFont`, `MermaidFont.of(name, typeface)`, `MermaidFont(UIFont)` (`5d6d122e6`, `7f794c003`);
  - Increase Contrast turns the floor on, and Bold Text is measured and drawn bold, on all four views (`5d6d122e6`, `7f794c003`, `e30d875a3` for the prefetch).

  The white-on-white node, under the four policies: `ALL` and `THEME_FROM_HOST` keep the white text, which the floor draws `#737373` (4.7:1) on its white fill; `COLORS_FROM_HOST` and `NONE` draw it in the theme's node colours. `font-size:1px` draws at 1 point with `ALL`, at 11 with `minFontSize` 11, and at the base 14 with `NONE`. A source `primaryTextColor` and `nodeTextColor` equal to the background are kept only by `ALL`, where the floor lifts the labels. The Android AARs grew past the size gate's 5% with list defaults and this work together; the baseline was updated with a per-class account (`168fafccc`).

Not started: item 8's `repair()`, the prompt guide and publishing to Maven Central. Not checked by hand: Increase Contrast and Bold Text on a device or simulator setting (the tests set the traits and the configuration), and Android's contrast listeners on an Android 14 or 16 device. The manual iPhone and iPad check of two-finger pan, and TalkBack and VoiceOver runs of the new actions and of the summary mode, are still to do.

**Bugs found by this review, fixed now (not API changes)**

- iOS: a `MermaidUIView` sized to zero and back goes blank and stops panning. This hits every `UITableView`. Fixed in `2dcd46219`.
- iOS: the table recipe in `docs/ios.md` makes UIKit assert and the table jump. Fixed in `682c0cc98`.
- SwiftUI: a per-row viewport state is lost on reuse. Fixed in `20b8cdb39`.
- Android: `MermaidView` in an `AndroidView` in a `LazyColumn` keeps the placeholder's height. Confirmed on a device and fixed in `fc8f2e13e`.
- The recipes' fence splitter splits out a mermaid fence nested inside another fence. Fixed by the library's splitter, `MermaidMarkdown.split` (`9871e5df8`).
- Stale docs (section 7).

**Before 1.0 (breaking, or cheap now and expensive later)**

| # | Change | Size |
|---|---|---|
| 1 | One gesture value on both platforms: `gestures` (none / pan / pan and zoom), `pan` (one finger / two fingers), `doubleTap`, the `CONTAIN` fit, and the `INLINE` / `FIXED` / `VIEWER` presets (section 2.3). Fixes the unreachable wide diagram on Android. | medium |
| 2 | Move the platform-neutral value types into the cores; one naming pass (section 7). | medium |
| 3 | `validate()` with the phone's verdict, LSP-shaped JSON diagnostics with a phase and a hint, and `MERMAID_VERSION` (section 5.5, items 1 and 2). | medium |
| 4 | `onBackgroundTap` and `onLongPress` on all four views; stop swallowing long press on Android. | small |

**Soon after (additive)**

| # | Change | Size |
|---|---|---|
| 5 | Full-screen viewer in each UI module, with `setDiagram`, a Kotlin viewport snapshot, and SwiftUI filling the proposed height (section 3). | medium |
| 6 | The fence splitter in the library, fixed and tested; recipes refreshed and compiled in CI. | small–medium |
| 7 | Untrusted-source style policy and contrast floor; Material 3 and iOS system palettes; fix the `primaryColor` example (section 4.3). | medium |
| 8 | `merfolk check` CLI, `repair()`, the prompt guide and the server recipe; publish `merfolk-core` to Maven Central. | medium |
| 9 | List defaults: the estimated height from the first frame, a summary-only accessibility mode for list rows, documented prefetch at a lower priority. | small–medium |
| 10 | Device tests for the hybrid hosting setups (section 1.2), kept from the probes; finish the `ComposeView`-in-`RecyclerView` run. | small–medium |

**Later**: SVG export and server-side rendering, a macOS view, element highlight and reveal from code, geometry style settings, mouse and trackpad on ChromeOS.

## 9. Decisions for the owner

The owner chose the recommended answer to questions 1 to 4 on 2026-11-29, recorded in [decision record 0010, the view API's shape before 1.0](../decisions/0010-api-shape-before-1-0.md). Question 5 was not asked and stays a proposal.

1. **Gesture value.** Adopt the one-value gesture model in section 2.3, renaming iOS's separate properties to match Kotlin's `MermaidZoom`? Recommended: yes.
2. **Full screen.** Ship a viewer view in each UI module, or only the pieces plus a recipe? Recommended: ship it. Every chat app needs one, and it is where free pan and zoom pay off.
3. **Shared types.** Move the platform-neutral value types into the cores before 1.0, for Compose Multiplatform and macOS later? Recommended: yes, now, while breaking is free.
4. **Validation target.** Make "the phone's verdict" the primary answer of `validate()`, with "Mermaid 12.2.0 accepts it" as a second field? Recommended: yes. And keep the Mermaid target at 12.2.0 for 0.1.0, moving to 12.4 after.
5. **Untrusted sources.** Keep the default `honor`, the model's colours over the app's, or default to ignoring source colours in chat? Recommended: keep `honor` (it matches Mermaid), and add the opt-in policy and contrast floor.

## History

- 2026-11-29T04:58-08:00: written.
- 2026-11-29T06:40-08:00: the three iOS fixes landed; the owner's decisions recorded in decision record 0010.
- 2026-11-30T00:30-08:00: the iOS hosting checks of section 1.2 (row heights, streaming, reuse, scrolling, panning and pinching in hosts A, B and C) are now demo UI tests, `MerfolkDemoHostUITests`; table host B follows docs/ios.md's current recipe.
- 2026-11-30T02:25-08:00: host C also needs `host.view.invalidateIntrinsicContentSize()` each time `rootView` is set. The hosting view reports the new content's size at once but tells Auto Layout only at its next layout, after the table has measured the cell, so a reused cell was measured at the previous row's height and sized again on screen; in about one run in three, the UI test's flings to the bottom then came to rest short of the last row. Now in docs/ios.md.
- 2026-11-30T04:20-08:00: the Android hosting checks of section 1.2 are demo tests for both hosts, `AndroidViewInLazyColumnTest` (A) and `ComposeViewInRecyclerViewTest` (B), measured on the Pixel 10 Pro emulator. A's wrong row heights: the cause confirmed (the request stopped at an AndroidView measured but not laid out) and fixed in `MermaidView`, 0 of 253 row checks wrong. B: everything passes but the predicted one, a zoomed vertical drag scrolled the `RecyclerView`; fixed in `Mermaid()`. What a host writes for each is in kotlin/merfolk-android/README.md.
- 2026-11-30T06:51-08:00: section 8 says where the plan stands: items 1 to 5 and 10 built, with the bugs found while building; items 6, 7, 9 and part of 8 not started.
- 2026-11-30T08:06-08:00: item 9, list defaults, built: a placeholder height from the first frame, a summary-only screen-reader mode, and prefetch below the visible renders, with the first-frame counts in section 8.
- 2026-11-30T08:32-08:00: item 7, styling, built: the source policy and the text and contrast floors in both cores, the `primaryColor` fix and named tokens, the iOS system palette and the Material 3 recipe, Compose's style and dark-theme locals, font helpers, and Increase Contrast and Bold Text on all four views (section 8).
