# Native architecture: Kotlin for Android, Swift for iOS

- **Status**: Proposed
- **Date**: 2026-11-16T00:58-08:00
- **Revised**: 2026-11-30T00:46-08:00 (section 7: the session answers text without parsing only after a parse that holds no statement more text may complete)
- **Revised**: 2026-11-28T04:00-08:00 (section 2: both cores in the same folders, one per family and seven for shared code)
- **Revised**: 2026-11-27T23:45-08:00 (section 10: the label length limit as built, the source length check, and the bounds on work that no input may exceed)
- **Revised**: 2026-11-27T23:25-08:00 (section 10: a Markdown label's drawn text and its accessibility label are cut, not kept whole; only the source text is)
- **Decisions this builds on**: [two native implementations (ADR 0009)](../decisions/0009-two-native-implementations.md), [owner scope decisions (ADR 0008)](../decisions/0008-owner-scope-decisions-2026-11-15.md)
- **Evidence**: [design review](../archive/design/2026-11-10-design-review.md), [layout bake-off](../research/2026-11-15-layout-bake-off.md)
- **Replaces**: the Rust-specific parts of the [2026-11-01 architecture](../archive/design/2026-11-01-architecture.md) and [platform strategy](../archive/design/2026-11-01-platform-strategy.md) docs (the C interface, JNI, FlatBuffers scene bytes, the resumable measurement job, crate layout, `.so` size budgets). Those docs will be edited separately.

"(est.)" marks an estimate. "(unverified)" marks a claim nobody has tested yet. An ADR is a short decision record in `docs/decisions/`.

## 1. Summary

- merfolk is written twice: once in Kotlin for Android, once in Swift for iOS. Neither calls the other.
- Each language has the same pipeline, the same stage names and the same public shapes, so a fix can be ported line by line.
- A shared folder of test cases, the **conformance corpus**, is the contract between them. Both CI pipelines run all of it.
- Text is measured and drawn by the platform (CoreText on iOS, `StaticLayout` on Android). The core only does arithmetic on the sizes it gets back.
- Layout starts as a simple layered pass (milestone 1) and becomes a port of Pele's layout core (milestone 2). Pele is Obsidian's MIT-licensed Mermaid layout engine.

## 2. Repo and package layout

```
merfolk/
├── Package.swift                 # SwiftPM needs the manifest at the repo root to be added by URL; sources live in swift/
├── swift/
│   ├── Sources/MerfolkCore/      # pure Swift: parser, model, measure interface, layout, theme, scene. No UIKit.
│   │                             # Families/<Family>/ per family; Api, Parsing, Layout, Scene, Theme, Text, Runtime shared
│   ├── Sources/MerfolkUIKit/     # CoreText measurer, CoreGraphics scene renderer, MermaidUIView
│   ├── Sources/MerfolkSwiftUI/   # MermaidView (wraps MerfolkUIKit)
│   ├── Tests/                    # unit tests + conformance runner (reads ../conformance)
│   └── Demo/                     # sample iOS app
├── kotlin/
│   ├── settings.gradle.kts
│   ├── merfolk-core/             # pure Kotlin, JVM, no android.* imports. Same contents as MerfolkCore,
│   │                             # in the same folders (families/<family>/, api, parsing, …; one package)
│   ├── merfolk-android/          # StaticLayout measurer, android.graphics.Canvas renderer, MermaidView : View
│   ├── merfolk-compose/          # Mermaid() composable (uses merfolk-android's measurer and renderer)
│   └── demo/                     # sample Android app
├── conformance/                  # shared, language-neutral fixtures and specs (§6)
└── tools/
    ├── layout-bakeoff/           # existing harness, reused for Pele differential tests (§6.5)
    └── oracle/                   # later: records pinned mermaid@12.2.0 output for comparison
```

| Package | Depends on | Runtime dependencies |
|---|---|---|
| `merfolk-core` / `MerfolkCore` | nothing | Kotlin stdlib / Swift stdlib only. JSON writing for fixtures lives in test code. |
| `merfolk-android` / `MerfolkUIKit` | core | androidx.core, androidx.customview (for `ExploreByTouchHelper`) / UIKit, CoreText |
| `merfolk-compose` / `MerfolkSwiftUI` | the module above | Compose UI and foundation / SwiftUI |

**Minimum versions (proposal):**

| | Proposal | Why |
|---|---|---|
| iOS | 16 | `UIViewRepresentable.sizeThatFits` for SwiftUI sizing; Swift concurrency |
| Swift | 6.0 tools, Swift 6 language mode | `Sendable` checking keeps the scene safe to pass between threads |
| `MerfolkCore` hosts | also macOS 13, so the corpus runs with plain `swift test` | |
| Android | minSdk 24 (Android 7.0) | `StaticLayout.Builder` needs 23; current Jetpack libraries ask 23 or more (unverified) |
| Kotlin | current stable (2.4.x), JVM bytecode 11 | |

The hard offset shadow is a second, solid copy of the shape drawn at an offset, so it needs no blur API and sets no OS floor.

## 3. Pipeline

The same seven stages in each language. One render runs stages 2–6 on one background thread.

```
source ─► parse ─► semantic model ─► plan + measure text ─► layout ─► scene ─► draw (view)
          diagnostics                 adaptive planner,       plain     immutable   main thread
          lenient mode                may re-measure (§5)     function  object
```

| Stage | Kotlin type | Swift type | Tier |
|---|---|---|---|
| Entry point | `Merfolk` (holds limits and the scene cache) | `Merfolk` | stable |
| Parse result | `ParseResult(model, diagnostics)` | `ParseResult` | stable |
| Diagnostics | `Diagnostic(code, severity, message, range)` | `Diagnostic` | stable |
| Semantic model | `sealed interface DiagramModel`, `FlowchartModel` | `enum DiagramModel`, `FlowchartModel` | preview |
| Text measurement | `TextMeasurer`, `TextRequest`, `TextMeasurement` | same names | preview, stable at 1.0 |
| Layout graph, layout engine, planner | `LayoutGraph`, `LayeredLayout`, `Planner` | same | internal |
| Scene | `Scene`, `SceneElement`, `ElementId` | same | `ElementId` stable; `Scene` internal |
| Views | `MermaidView`, `Mermaid()`, `MermaidStyle`, `MermaidTapEvent` | `MermaidUIView`, `MermaidView`, `MermaidStyle`, `MermaidTapEvent` | stable |

**Tiers.** *Stable*: changes follow semantic versioning from 1.0, checked by Kotlin's binary-compatibility validator and Swift's API digester. *Preview*: public but may change in a minor release. Kotlin marks it with a `@RequiresOptIn` annotation (`@MerfolkPreview`); Swift documents it and puts it under `@_spi(Preview)` (an underscored but widely used Swift feature). *Internal*: Kotlin `@MerfolkInternal` opt-in at error level, so the Android modules can use it but apps get a compile error; Swift `package` access, which other modules in the same package can see and apps cannot.

**Parse.** A hand-written lexer and parser with an explicit stack, not recursion on input depth. Two modes: *strict* matches Mermaid's accept or reject; *lenient* (the default in views) returns a partial model plus diagnostics. Diagnostic ranges are **UTF-16 code-unit offsets**, plus 1-based line and column in UTF-16 units. Both `TextView` on Android and `NSRange` on iOS use UTF-16, so the host can highlight the source directly. Swift also exposes a `Range<String.Index>` helper.

**Element ids** are strings: `node:A`, `edge:A->B#0`, `cluster:S`. The `#n` counts earlier edges with the same two ends in source order. If the source gives the edge an id (Mermaid's `A e1@--> B`), that id wins.

**Scene.** An immutable, `Sendable` in-memory object, not bytes. It holds:
- a list of draw operations grouped by element (`group`, `path`, `rect`, `ellipse`, `text`), with arrowheads already expanded into paths;
- colours as theme tokens, looked up in the light or dark palette at draw time, or as literal colours from element styles such as `classDef` (the theming doc sets the rules), so a scheme switch is a repaint;
- text runs with the measured lines, so renderers never re-wrap;
- the **element table**: id, kind, bounds, hit shape, accessibility label and order, parent, click action (data, never executed) and source range;
- the adaptation report (what the planner changed) and the diagram size.

Geometry is `Double` in the core in both languages. Android's `Float` appears only inside the renderer.

## 4. Text measurement

An ordinary in-process interface. The core calls it once per diagram with every label in one batch, deduplicated, on the render thread. The planner may call it again (§5), at most three calls per render.

```kotlin
interface TextMeasurer {                       // must be callable from any background thread
    val fingerprint: String                    // font set, OS version, text-size setting, locale
    fun measure(batch: List<TextRequest>): List<TextMeasurement>   // same order as batch
}
class TextRequest(val text: String, val size: Double /* design points, before font scaling */,
                  val maxWidth: Double /* +∞ = no wrap */, val weight: Int = 400,
                  val spans: List<TextSpan> = emptyList(), val direction: TextDirection /* AUTO, LTR, RTL */,
                  val reportBreaks: Boolean = false)
class TextSpan(val start: Int, val end: Int /* UTF-16 range of text */, val style: TextStyle)  // bold, italic, code
class TextStyle(val weight: Int, val italic: Boolean, val role: FontRole /* BODY, MONOSPACE */)
class TextMeasurement(val width: Double, val height: Double, val lines: List<Line>,
                      val overflowed: Boolean, val breaks: List<Break>? /* when asked for */)
class Line(val start: Int, val end: Int /* UTF-16 */, val width: Double, val ascent: Double,
           val descent: Double, val baseline: Double, val rtl: Boolean)
class Break(val offset: Int, val widthBefore: Double, val trailingSpace: Double, val forced: Boolean)
// Not built yet: TextRequest.align, and TextMeasurement.handle (a layout object the renderer may reuse).
```

```swift
public protocol TextMeasurer: Sendable {
    var fingerprint: String { get }
    func measure(_ batch: [TextRequest]) -> [TextMeasurement]
}
// TextRequest, TextSpan, TextStyle, TextMeasurement, Line, Break: structs with the same fields.
```

- **Font scaling belongs to the measurer.** Requests carry design sizes (14 pt). The measurer applies Dynamic Type (`UIFontMetrics`) or Android's non-linear `sp` scale (`TypedValue.applyDimension`), and returns sizes in points or dp. The text-size setting is therefore part of the fingerprint, and a change re-measures.
- **Break widths** (`Break`) let the planner re-wrap a label to a narrower width by arithmetic. The final width is then measured for real, so drawn lines always come from the platform.
- **All or nothing.** If the platform measurer throws or returns the wrong count, the whole render fails over to the test measurer and reports a warning. Two metric systems are never mixed in one layout.

**Threading.**

| Platform | Measurer | Thread rule |
|---|---|---|
| iOS | CoreText: `CTTypesetter` / `CTFramesetter` per request | CoreText functions are thread-safe; layout objects stay on the thread that made them. Measure on the render task. Drawing builds its own `CTLine`s from the stored line ranges unless `handle` can be reused safely (unverified). |
| Android View and Compose | `StaticLayout.Builder` with a `TextPaint` per style | Safe off the main thread. Measure on `Dispatchers.Default`. |
| Compose | not `TextMeasurer` | Compose's `TextMeasurer` is treated as UI-thread-only (unverified either way). Compose reuses the `StaticLayout` measurer and the `Canvas` renderer, so Android View and Compose produce identical diagrams. |

### 4.1 The test measurer (normative, both languages)

Used by the corpus and by host snapshot tests. It must give **bit-identical** numbers in Kotlin and Swift, so it uses integers until one final multiply and divide.

1. Iterate **Unicode scalar values**, not UTF-16 units (Kotlin `codePoints()`, Swift `unicodeScalars`). Offsets in results are still UTF-16.
2. Advance per scalar in units of 1/1000 em, an integer:
   - U+0020 space: 300;
   - U+0300–U+036F (combining marks), U+200B–U+200D, U+FE0F: 0;
   - U+1100–U+115F, U+2E80–U+A4CF, U+AC00–U+D7A3, U+F900–U+FAFF, U+FF00–U+FF60, U+1F300–U+1FAFF: 1000;
   - everything else: 600.
   - If `weight >= 600`, each scalar's units are multiplied by 11, then divided by 10 with integer division. Italic changes nothing. `Monospace` uses 600 for every scalar that is not 0 above.
3. Width of a piece of text = `Double(sum) * size / 1000.0`, one multiply then one divide, where `sum` is the integer total of its scalars.
4. **Breaks** come after each run of spaces, after `-`, and before and after every 1000-unit scalar. `\n` forces a break (the parser has already turned `<br>` into `\n`). Greedy fill: take whole segments while the width, without trailing spaces, is ≤ `maxWidth`. A segment wider than `maxWidth` gets its own line and sets `overflowed`.
5. Per line: `ascent = 0.8 * size`, `descent = 0.2 * size`, line height `1.25 * size`, `baseline = lineIndex * 1.25 * size + 0.8 * size`. Height = `lines * 1.25 * size`.
6. `rtl` is per paragraph: the request's direction, or for `Auto` true when the first strong character is right to left (U+0590–U+08FF and the few more ranges in `conformance/README.md`, which also lists the neutral characters skipped); nothing is reordered.
7. Fingerprint: `merfolk-test-1`.

## 5. Adaptive layout placement

The phone-width adaptation planner sits **above measurement**, as the review asked. The layout engine stays a plain function.

```kotlin
// internal
fun layered(graph: LayoutGraph, options: LayoutOptions, control: Control): PositionedLayout   // pure
class Planner(policy: Policy, viewport: Viewport, prior: PriorDecision?) {
    fun run(model: DiagramModel, measurer: TextMeasurer, control: Control): PlannedLayout  // calls measurer ≤ 3 times
}
```

- The planner measures at natural width, tries layouts (`layered` may run several times), re-wraps labels from the break widths, and measures the chosen wrap width once more.
- Non-graph families (sequence, gantt) get the same `Viewport`, `Policy` and adaptation report, and compute geometry in family code.
- **Hysteresis** (not flipping back and forth near a threshold) lives in the view. The view passes its previous decision as `prior`, which is part of the cache key. Layout itself is deterministic.
- **Work budgets, not wall-clock deadlines.** `Control` holds a cancellation check and iteration caps. The host enforces time by cancelling. A result cut short by a budget is never cached.
- Milestone 1 ships the planner slot with one rule: fit to width by scaling, and wrap labels at a fixed maximum width. The tier-1 rungs (tighter spacing, wrap to column, direction by fit, zoom policy) come in milestone 3. Spacing, wrap and direction by fit are built (2026-11-21, [phone fit, tier 1](2026-11-21-phone-fit-planner-tier-1.md)): the planner measures once, and a second time only for labels it re-wrapped.

## 6. Conformance corpus

### 6.1 Layout

```
conformance/
├── README.md                    # how to run, how to add a fixture
├── test-measurer.md             # §4.1, the normative copy
├── serialisation.md             # number format and key order (§6.3)
├── schemas/                     # JSON Schema for every fixture file
└── fixtures/
    └── flowchart/
        └── edge-labels-003/
            ├── source.mmd
            ├── fixture.json      # viewport, policy, mode, stages checked, provenance and licence, pendingIn
            ├── diagnostics.json  # expected codes, severities, UTF-16 ranges
            ├── model.json        # expected semantic model
            ├── layout.json       # expected positioned layout under the test measurer
            ├── scene.json        # expected scene: ops, palettes, element table
            ├── hits.json         # optional: points and the element each should hit
            └── stream.json       # optional: a list of update(source, isComplete) steps and the ids after each
```

A fixture may stop at any stage. A parser-only fixture has `diagnostics.json` and `model.json` and nothing else. Mermaid's MIT end-to-end fixtures are the main source; each fixture records where it came from.

### 6.2 Comparison rules

| File | Rule |
|---|---|
| diagnostics, model, ids, element order | exact |
| layout, scene geometry | every number within **0.002** (two steps of the rounding below). CI also prints the largest difference seen, so drift shows before it fails. Since 2026-11-27: exact (the measured difference was 0.000; see the corpus README's comparison rules). |
| hits, stream | exact |

### 6.3 Avoiding float drift between Kotlin and Swift

Both languages use IEEE 754 `Double`. `+ − × ÷` and `sqrt` are correctly rounded, so the same operations in the same order give the same bits. The risks are elsewhere:

- **No transcendental functions** (`sin`, `cos`, `atan2`, `exp`, `pow`, `log`) in layout or scene code. Their results differ between the JVM and Apple's maths library. Arrowheads rotate by a unit vector (`dx / len`); circles use Bézier arcs with a fixed constant. A CI grep enforces the ban.
- **Port expressions literally.** Same order of operations; no algebra done in one language only. No fused multiply-add. (Swift does not fuse by default; unverified for every optimisation level.)
- **No hash-ordered iteration.** Swift `Dictionary` and `Set` order changes from process to process. Use insertion-ordered maps or sort by declaration index.
- **Every sort has a total order** with the declaration index as the last tie-breaker. Swift does not document `sort` as stable.
- **Fixed rounding at serialisation.** `r = sign(x) * floor(abs(x) * 1000 + 0.5)`, written by hand as an integer with three decimals, `-0` written as `0`, no locale formatter. Keys sorted, two-space indent. Each language has its own small writer in test code.

### 6.4 CI and the porting workflow

- **Kotlin job** (Linux): `./gradlew check` runs `merfolk-core`'s conformance tests on the JVM, then builds the Android modules.
- **Swift job** (macOS): `swift test` runs `MerfolkCore`'s conformance tests, then `xcodebuild` builds the UIKit and SwiftUI targets for the simulator.
- Both jobs run on every change to `kotlin/`, `swift/` or `conformance/`, and both are required.
- **A feature lands in both languages in the same milestone.** Either language may go first. It adds or changes fixtures and marks them `"pendingIn": ["swift"]` (or `"kotlin"`). The other language's commit removes the marker. A pending fixture that starts passing fails the build, so markers cannot go stale. A milestone is not done while any marker remains.
- Expected files are regenerated by a tool in either language (`./gradlew :merfolk-core:regenFixtures`, `swift run regen-fixtures`). The diff is reviewed like code.

### 6.5 Differential tests against Pele

`tools/layout-bakeoff/` already feeds one graph JSON with fixed node sizes to Pele, pele-rs, dugong and elkjs, and compares the boxes and routes they return coordinate by coordinate.

- Add two runners: a JVM command-line entry in `merfolk-core`'s test sources, and `swift run pele-diff`. Each reads the same graph JSON and writes the same output JSON.
- Target: **bit-identical** (ε = 0) to Pele at a pinned commit on all 1,276 bake-off inputs. pele-rs reached that against Pele, and JavaScript numbers are also IEEE `Double`, so it is plausible here (unverified).
- Also run the bake-off's quality metrics (crossings, edges through foreign clusters, nesting, overlaps), so a deliberate change, such as the stacked-cluster fix, shows its effect.
- Pele is downloaded at a pinned commit for these tests and is never vendored or shipped. Runs on layout changes and nightly.

## 7. Streaming session

Chat apps receive Mermaid text a few tokens at a time. The view redraws as statements complete, per the owner's decision.

```kotlin
class StreamingSession {                                     // preview; views own one internally
    fun update(source: String, isComplete: Boolean): StreamStep // Unchanged | Render(request)
}
```
```swift
public struct StreamingSession { public mutating func update(_ source: String, isComplete: Bool) -> StreamStep }
```

- **Statement boundary.** A statement ends at a newline or `;` that is not inside quotes, brackets (`[ ( {`) or an edge label `|…|`.
- **While `isComplete` is false**, everything after the last boundary is ignored. The incomplete last statement is dropped, not guessed at. If the text up to the last boundary has not changed, nothing re-renders.
- **Parse only when a statement may complete (revised 2026-11-30).** Text appended with no separator (a line break, `;`, `}`, `{`, `#`, or a character after `end`) is answered as unchanged without parsing, but only after a parse that holds nothing. The parse says when more text on its last line may still complete a statement (`ParseResult.held`, internal): a held word (`direction`, `accTitle`), an unclosed block, a statement the next token on its line completes (block-beta's blocks, a state, a timeline's period), or a source ending on a blank line, a `{` or a `%` line, where the next line's first token decides. The session also parses again while no statement is complete, the header's line has no separator yet, or the parse has no model or an error. The first version kept its own list of characters that can complete a statement, and on 1,330 of 6,103 conformance sources it drew a statement one separator late (docs/research/2026-11-29-implicit-state-machines.md, bug 4). `StreamingShortcutSweepTest` and its Swift twin stream conformance sources with and without the shortcut and require the same steps.
- **One render in flight.** When it finishes, the newest pending text is rendered; anything in between is skipped.
- **Errors are held back** until `isComplete` is true. Until then the view keeps the last good render. With only the header line so far, it shows the placeholder.
- **Ids stay stable as nodes appear.** Ids come from the source, and `#n` only counts earlier edges, so appending never renumbers.
- **Colours stay stable.** v1 colours come from tokens by element kind and class, never by position. Later families that colour by order (pie) assign by first appearance.
- **Layout settles monotonically.** Declaration order breaks ties, so new nodes tend to land below or to the right. Once the planner flips direction during a stream, it keeps it until `isFinal`, then settles once. With milestone 1's simple layout, existing nodes may still shift; soft pins on earlier positions come with the Pele port (est.).

## 8. Host view API

All four views take the same inputs and report the same states and events. They hit-test and build accessibility from the scene's element table using pure helpers in the core: `scene.hitTest(point, tolerance)` (priority node, edge label, edge, cluster; tolerance in view points divided by zoom) and `scene.accessibilityOrder()`. Neither needs extra state.

**SwiftUI**
```swift
MermaidView(source, isComplete: !streaming)
    .mermaidStyle(.automatic)                    // follows colorScheme; .light / .dark
    .onMermaidTap { event in                     // event.id, .kind, .label, .clickAction (.href / .callback), .sourceRange
        if case let .href(url, _) = event.clickAction { openURL(url) }
    }

MermaidView(source) { phase in                   // custom placeholder and error UI
    switch phase {
    case .placeholder(let estimated): Color.clear.frame(height: estimated.height)
    case .ready(let diagram):         diagram        // diagram.isPartial while streaming
    case .failed(let error, let lastGood): MermaidErrorView(error, lastGood)
    }
}
```

**UIKit**
```swift
let view = MermaidUIView()
view.style = .automatic
view.setSource(text, isComplete: false)          // cheap; renders off the main thread
view.onTap = { event in … }
view.onStateChange = { state in … }              // .placeholder / .ready / .failed
view.intrinsicContentSize                        // estimate first, real size once ready
```

**Compose**
```kotlin
Mermaid(
    source = text, isComplete = !streaming,
    modifier = Modifier.fillMaxWidth(),
    style = MermaidStyle.Automatic,              // follows isSystemInDarkTheme()
    onTap = { event -> /* event.id, event.clickAction */ },
    placeholder = { estimated -> Spacer(Modifier.height(estimated.height)) },
    error = { err, lastGood -> MermaidError(err, lastGood) },
)
val state = rememberMermaidState(text)           // hoistable: Placeholder / Ready / Failed
```

**Android View**
```kotlin
val view = MermaidView(context)
view.setSource(text, isComplete = false)
view.style = MermaidStyle.Automatic
view.onTap = { event -> … }
view.onStateChange = { state -> … }
```

| Concern | Rule |
|---|---|
| Style (v1) | `MermaidStyle`: colour scheme (automatic, light, dark), font family (system by default), base font size. Source `theme:` and `look:` give an info diagnostic and are ignored in v1; source `themeVariables` and element styles (`classDef`, `style`) are honoured as the theming doc sets out. |
| Sizing | The diagram's own size, scaled down to fit the width, never up past 1×, and by default never below 11 sp body text (the readable fit): a wider diagram pans sideways and the view grows taller. Pinch, double tap, drag and fling zoom and pan. Scaling, zoom and pan are a view transform, not a re-layout. Height follows from width. Rules: `kotlin/merfolk-android/README.md`, "Pan and zoom". |
| Before layout | A **sync cache peek** draws a cached diagram on the first frame. Otherwise the view reports `merfolk.estimatedSize(source, width)` (a cheap guess from statement count) so list rows do not jump. The real size is applied once, without animation unless the host asks. |
| States | placeholder (no source, header only, or first render pending), ready (maybe partial), failed (with the last good diagram, if any). Never blank and never a crash. The default error UI shows the source with the error line marked. |
| Taps | `MermaidTapEvent` with element id, kind, label, click action and source range. Click actions are data. merfolk never opens a URL. |
| Accessibility | iOS: a `UIAccessibilityElement` per element in reading order; SwiftUI inherits it through the UIKit view. Android View: `ExploreByTouchHelper` virtual nodes. Compose: invisible semantics children in a traversal group. `accTitle` and `accDescr` go on the container. |
| Async and cancellation | Swift: `.task(id:)` in SwiftUI, and a `Task` held by the UIKit view, cancelled on new source or removal from the window. Kotlin: `LaunchedEffect` in Compose, and a scope tied to attach and detach in the View, on `Dispatchers.Default`. The core checks `Control` between stages and inside loops. |
| Drawing | One renderer per platform, shared by both of its views: CoreGraphics in `MerfolkUIKit`, `android.graphics.Canvas` in `merfolk-android` (Compose draws through `drawIntoCanvas { it.nativeCanvas }`). |

## 9. Caching and invalidation

Each stage caches its output under a key made of its own inputs plus the key of the stage before it. Keys are value objects compared by equality (they include the source text), not bare hashes, so a collision cannot show the wrong diagram.

| Input that changed | Re-runs from | Not re-run |
|---|---|---|
| Source text (after the streaming cut), parse mode, limits | parse | – |
| Width class, font scale (measurer fingerprint), metric tokens (font size, padding, spacing), policy, prior decision | measure + plan + layout | parse |
| Geometry tokens (stroke width, corner radius, shadow offset, arrow size) | scene build | parse, measure, layout |
| Colour scheme, paint tokens (colours) | repaint only: the scene already holds both palettes | everything |
| Zoom, scale-to-fit, scroll | view transform only | everything |

- **Width class**: bands of view widths 10 to 25% apart (floors 160, 200, … 2048 points), planned for at their floor; a phone's 358-point content width is in `w320` ([phone fit, tier 1](2026-11-21-phone-fit-planner-tier-1.md)). Inside one class, a width change is only a scale. The first proposal here (compact < 400 pt, regular 400–700 pt, wide > 700 pt) was too coarse to plan against.
- The scene cache is an LRU inside `Merfolk`, shared by all views using that instance (default: a process-wide shared instance). Size limit by count (proposal: 64 scenes).
- Cancelled, failed and budget-truncated results are never cached.

## 10. Limits and safety

| Limit (host-configurable) | Default (proposal) |
|---|---|
| Source length | 50,000 UTF-16 units (Mermaid's `maxTextSize`) |
| Edges | 500 (Mermaid's `maxEdges`) |
| Nodes | 2,000 |
| Subgraph nesting | 64 |
| Label length | 2,000 UTF-16 units, fixed (not a `Limits` value); a longer label is drawn as its first 1,999 units and `…`, with an `MF3011` warning; the model keeps the source text whole, and a plain label's accessibility label, ids and links with it; a Markdown label's drawn text, and the accessibility label built from it, are cut (decided 2026-11-27, below) |
| Layout iteration caps | fixed per phase, deterministic |
| Render time | host's choice, enforced by cancellation (view default proposal: 2 s, then the error state) |

- **The label length limit, as built (2026-11-27).** The cut is made where text is drawn: every
  `TextRequest` cuts its text, and a Markdown label is cut before it is lexed, so no label costs the
  lexer, the measurer or the layout more than the limit, in any family, and a name that is also an id
  (a participant, an actor, a class) keeps its identity. The model keeps the source text whole; for a
  plain label that is also the text accessibility labels are built from. A Markdown label is lexed
  where it is parsed, so the model's drawn text for it (a flowchart's Markdown string as `label`, beside
  the whole `labelMarkdown`; a mindmap node's or a kanban item's `text`, beside the whole `label`) is the
  cut one, and so are the accessibility labels built from it, there and in a state diagram (corrected
  2026-11-27 after review: this said accessibility labels kept the whole text everywhere). The parse warns of each element
  with a text past the limit (`MF3011`, conformance/diagnostics.md), from one list of every family's
  drawn texts. Rejecting the label instead was the other choice: it would drop a whole element, and a
  pasted log or a generated description is better drawn short than not at all. The limit is fixed, as
  the layout's iteration caps are: raising it would only let a host buy back work the lexer and the
  measurer would then do on the UI thread.
- **Bounded work on any input under the limits (2026-11-27).** A review found inputs well under 50,000
  units that took seconds: marked's inline rules scanning the rest of a Markdown label from every
  delimiter that never closes, a `classDef` of thousands of declarations resolved for each of thousands
  of nodes, journeys with thousands of actors looked up one by one, thousands of open sequence
  activations walked at every message. Each is now near-linear (indexes, per-class caches, maps, stacks)
  with the same output, and the Markdown lexer charges the work budget a unit per unit of text. Two
  bounds change output only for text no one writes: emphasis nested more than 32 deep is lexed as text,
  and a URL's trailing punctuation is dropped in at most 64 passes. `AdversarialInputTest` (Kotlin) and
  `AdversarialInputTests` (Swift) time every such input.
- **Reject an oversized source cheaply.** The length check reads no more of the source than the limit
  and a character (Swift checks the UTF-8 length the string knows first and copies nothing before the
  check), and `MF3001` covers the first character past the limit. A streaming session answers an
  oversized text without parsing, keeping or comparing more of it than its last request's text.
- **Too large is not a bug.** A label, a size or a spacing past 10⁶ points is a diagram too large to lay
  out (`MF3006`) in every family, the test measurer's fallback included; only NaN, infinite or negative
  sizes are internal errors (`MF9001`).
- **Validate before layout.** Every size is finite, ≥ 0 and ≤ 10⁶; every edge end is in range; the parent chain has no cycle and is no deeper than the cap. The bake-off found Pele hangs on NaN sizes and pele-rs panics on an out-of-range edge end. Invalid input becomes a diagnostic, never a layout call.
- **No recursion on untrusted depth.** The parser uses an explicit stack. Layout recursion over the subgraph tree is bounded by the validated nesting cap. Background threads have small stacks (512 KB on iOS secondary threads).
- **Never crash the host app.**
  - Kotlin: every public entry point catches `Exception` and `StackOverflowError` and returns an internal-error diagnostic.
  - Swift cannot catch traps (out-of-range index, integer overflow, force unwrap). So the Swift core bans `!` and `try!` by lint, uses checked access on any index that came from input, and does geometry in `Double`. Fuzzing has to carry more weight on iOS.
  - Both are fuzzed from the corpus: Jazzer on the JVM, libFuzzer through SwiftPM (unverified on macOS; Linux is known to work).
- `click`, `href` and callbacks are only ever handed to the host as data.

## 11. Diagram families and order

Follows the compatibility decision record (ADR 0006, Proposed), which pins Mermaid 12.2.0:

1. **Flowchart.** By far the most used.
2. **Sequence.** Second most used; geometry is arithmetic in family code; needs a sticky participant header on phones.
3. **State, class, ER.** Graph families that reuse the Pele layout and the planner.
4. Later: pie, gantt, mindmap, timeline, gitGraph.

## 12. Milestones

All efforts are rough estimates for one experienced engineer, both languages together.

| Milestone | Scope | Exit criteria | Effort (est.) |
|---|---|---|---|
| **1. Walking skeleton** | Flowchart subset: `flowchart`/`graph` header with TD, TB, LR, BT, RL; nodes with rectangle, round, stadium, diamond and circle shapes; `-->`, `---`, `-.->`, `==>` and edge labels; chains; `;` and comments. Strict and lenient parse with diagnostics. A simple layered layout (longest-path ranks, a few barycentre sweeps, straight edges), no subgraphs. Planner slot (§5). Scene. Minimal theme: one look, light and dark, solid colours, hard offset shadow. All four views. Progressive streaming. Test measurer. Corpus of about 40 fixtures running in both CIs. | One streamed flowchart drawn on the **iOS Simulator and the Android emulator** through CoreText and `StaticLayout`, in all four views (owner, 2026-11-19; the real-device check moves to milestone 3). Every fixture passes in Kotlin and Swift with no pending markers. Light to dark switch causes zero re-layouts (cache counters). Taps return element ids. VoiceOver and TalkBack read every node in order. 30 minutes of fuzzing per language with no crash. Render time on the emulator and simulator recorded, not gated. | 10–12 engineer-weeks |
| **2. Pele layout port** | Pele's layout core in Kotlin and in Swift, ported from the pinned TypeScript source with pele-rs as a second reference. Subgraphs in the parser. Input validation (§10). Differential tests (§6.5). | Bit-identical to Pele on all bake-off inputs in both languages, or every difference explained. Bake-off robustness invariants hold. Corpus updated and passing. | 6–9 engineer-weeks |
| **3. Full flowchart + phone fit** | `classDef`, `style`, `linkStyle`, `click`, remaining shapes, markdown labels. Planner tier 1. Mermaid oracle comparison on the 400 flowchart fixtures. | Accept and reject agree with Mermaid 12.2.0 on all flowchart fixtures except listed exceptions. Planner keeps text ≥ 11 pt at 358 pt width on the fixture set or reports why. | 10–14 engineer-weeks |
| **4. Sequence** | Parser, geometry, sticky header, transcript mode. | Family fixtures pass in both languages. | 5–7 engineer-weeks |
| **5. State, class, ER** | Three graph families on the shared layout. | As above. | 9–12 engineer-weeks |

## 13. Open questions for the owner

1. ~~Minimum OS versions~~ **Answered 2026-11-16: yes**, iOS 16 and Android 7.0 (API 24).
2. ~~Lag between languages~~ **Answered 2026-11-16: markers allowed**, as in §6.4; a milestone still needs zero markers.
3. ~~Pele in CI~~ **Answered 2026-11-16: yes**, test-only, pinned, never vendored or shipped.
4. ~~Port source for Pele~~ **Decided 2026-11-16:** the TypeScript original at a pinned commit, with pele-rs as a cross-check.
5. ~~Maven group id~~ **Answered 2026-11-16:** `com.makeramen` (owner's domain); Kotlin packages are `com.makeramen.merfolk.*`.

## History

- 2026-11-16T00:58-08:00 — Proposed. Written after the owner chose two native implementations.
- 2026-11-16T01:12-08:00 — Scene colours and source theme handling aligned with the theming doc (tokens or literals; `themeVariables` honoured, `theme:` and `look:` ignored).
- 2026-11-16T01:13-08:00 — Owner answered the open questions: iOS 16 and API 24; pending markers allowed; Pele allowed in CI for tests; Maven group `com.makeramen`. Pele is ported from its TypeScript source. Kotlin set to current stable.
- 2026-11-16T03:58-08:00 — Streaming, cancellation and the size estimate settled in Kotlin (Swift next), details in `conformance/README.md`: the session's `StreamRequest` carries the cut text's parse, so the view does not parse again; a link that swallows the newline before it makes the session hold its last render rather than draw less; a trailing `\r` is not a boundary yet; while streaming every diagnostic of the cut is held back; the direction of a stream's first render holds until the final update (in milestone 1 only a rewritten header can change it). `Control` is stable tier: a cancellation check plus a work budget in deterministic units charged at loop level in parse, plan, layout and scene; a stop is a new `MF3004` (budget) or `MF3005` (cancelled) error and is never cached. `estimatedSize` uses node and edge counts and the direction only, fitted to a width like a diagram. The corpus stage is `stream.json` with its inputs in `steps.json`, plus `estimate.json`.
- 2026-11-16T04:28-08:00 — Streaming, cancellation and the size estimate ported to Swift; all 15 streaming fixtures pass in both languages, and work units and estimates match Kotlin to the bit on every corpus source. `Control(isCancelled:)` takes a `@Sendable` closure (views pass `{ Task.isCancelled }`). The iOS views follow the Android ones: `setSource(_:isComplete:)` and the SwiftUI `MermaidView(source, isComplete:)` go through a `MermaidStream`, one render in flight with the newest request next, a scene cache keyed by cut source, drawn direction, measurer and font size, placeholders from `estimatedSize`, and `isPartial` on the diagram. Edge label boxes are `labelFrame` on `MermaidElement` and `MermaidTapEvent` (Android: `labelBounds`), next to the existing `frame`.
- 2026-11-19T23:36-08:00 — Owner: milestone 1 may finish on the iOS Simulator and Android emulator. The real-device check (GPU drawing, mid-range Android timing, VoiceOver and TalkBack by ear) moves to milestone 3.
- 2026-11-21T19:06-08:00 — Text measurement gains what milestone 1 skipped, in both cores and both platform measurers: spans as UTF-16 ranges over the request's text (weight, italic, body or monospace), a base weight, a base direction with an `rtl` flag per line, and break widths on request (`reportBreaks`, with a `forced` break ending each paragraph). The size stays on the request and alignment is left out. Scene text ops carry the spans, the direction and each line's `rtl`. Label spans come from `LabelStyles` until Markdown labels are parsed. Details and the strong-character tables in `conformance/README.md`.
- 2026-11-21T19:17-08:00 — Pele's layout core is ported to Kotlin and to Swift (milestone 2, step 2), line by line from Pele `3a2f075`, bit-identical to it on all 1,276 bake-off inputs, 15 seeds and 6,450 variants in both languages, with the same work units. Not yet used by the planner. Notes: [Kotlin](../research/2026-11-21-pele-kotlin-port.md), [Swift](../research/2026-11-21-pele-swift-port.md).
- 2026-11-21T19:39-08:00 — Known gap for the engine switch: the Pele ports give a self-loop no route, and Pele's `loopPath` (which draws it) is not ported yet. Port it in both languages with the switch, or self-loops disappear. Also identical to Pele on 1,290 inputs with self-loops.
- 2026-11-21T19:45-08:00 — Pan and zoom on Android (`MermaidZoom`, `DiagramViewport`): the readable fit is the default, so a wide chart keeps 11 sp text and pans; pinch, double tap, drag, fling, and vertical drags handed to a scrolling parent. The rules, written for the iOS views too, are in `kotlin/merfolk-android/README.md`.
- 2026-11-21T21:47-08:00 — Sections 5 and 9: the planner's tier 1 (spacing, wrap, direction by fit) is built, and the width classes are bands 10 to 25% apart instead of three.
- 2026-11-22T03:50-08:00 — Diagram families plumbing, before milestones 4 and 5: `Merfolk.parse` runs Mermaid 12.2.0's detectType and hands the source to its family; `DiagramModel` has a case per family (sequence, state, class and ER are stubs that report `MF1001` naming the type until each lands); parse, scene, size guess and the streaming direction hold dispatch by family; shared parser infrastructure (`ParseContext`, per-family config sections, the lexer rules every grammar shares, `maxMessages` and `maxMembers`); per-family conformance hooks and Mermaid oracle corpora; Mermaid's edge markers and aligned text as scene helpers, with no new op kind. The extension points are in [the families design](2026-11-22-diagram-families.md).
- 2026-11-22T05:15-08:00 — Milestone 4, sequence diagrams, in both cores and all four views: Mermaid 12.2.0's sequence lexer, grammar and database rules; its sequenceRenderer layout under the neo look with merfolk's measurement; the scene in the redux palettes. On a phone the views keep the participant row in sight while the diagram scrolls (`Scene.stickyHeader`), and the adaptive policy drops the footer row, wraps and packs closer. A host can ask for the transcript, the messages as a list (`LayoutPolicy.TRANSCRIPT`, `MermaidAdaptation.Transcript` / `.transcript`). All 400 Mermaid sequence sources agree in both languages. Details in [the sequence design](2026-11-22-sequence-diagrams.md).
