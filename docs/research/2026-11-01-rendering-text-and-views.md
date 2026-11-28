# Research: Rendering, Text Measurement, and the Native View Layer on Mobile

- **Date:** 2026-11-01T17:48-08:00
- **Author:** merfolk research notes
- **Scope:** text measurement and shaping, rendering backends, large diagrams and interaction, accessibility, display-list format design, and view-layer APIs for merfolk.
- **Confidence:** items marked **(uncertain)** were not confirmed against a primary source and should be checked before anyone relies on them.

## TL;DR

- **The engine that measures text should also draw it.** Layout needs label sizes before it can place anything. If the platform measures and the platform draws, wrapping and widths always agree. If the Rust core measures with an embedded shaper, the renderer must draw the core's shaped glyph runs, not re-shape the strings, or labels will drift out of their boxes.
- **Text measurement: platform measurement first, through a batched two-phase protocol.** The core collects every label as a `(text, style, max_width)` request, deduplicates them, and hands them to the host in one batch (iOS CoreText, Android `StaticLayout`/`Paint`, Flutter `TextPainter`, Canvas2D on the web). The host returns metrics and line breaks. A resumable "needs-measurement" state machine works better than a synchronous FFI callback for Swift async, Kotlin coroutines, wasm and UniFFI. Keep two other measurers alongside it: an embedded one (Parley + fontique + HarfRust + skrifa) behind a feature flag for headless/SVG/PDF export, and a deterministic font-agnostic one for golden tests. This is close to what merman converged on (ADR-0086: host callback is authoritative, deterministic fallback, no vendored font tables).
- **Rendering: draw natively from a Rust display list, and treat embedded renderers as optional.** Native CoreGraphics/Core Animation and android.graphics.Canvas/Compose add about 0 MB, use the system text stack (Dynamic Type, emoji, CJK/RTL, platform fallback), are GPU-composited and allow real accessibility. Skia adds 4–6 MB (react-native-skia measured +4 MB Android, +6 MB iOS). Vello is still pre-1.0 with no stated mobile support. tiny-skia (~200 KB) has no text. Going through SVG is fragile on mobile: iOS has no runtime SVG, and flutter_svg crashes on some merman ER-diagram output.
- **Keep paint separate from geometry in the display list.** Paints reference theme tokens (`node.fill`, `edge.stroke`, `label.text`…) resolved at draw time, so dark/light switches are a repaint with no relayout. Split the theme in two. Paint tokens repaint only. Metric tokens (font family/size/weight, padding, spacing) require relayout and belong in the layout cache key.
- **The display list should be a flat op stream plus side tables, not an SVG DOM.** Ops: group push/pop (transform, opacity, clip), fill/stroke path, rect with corner radii, ellipse, text run, image/icon. Side tables: shared paths, stroke styles (width, cap, join, dash), paints, text runs with line boxes, and a **semantic element table** (id, kind, bounds, hit shape, label, click action, a11y order). Markers/arrowheads, rough/hand-drawn strokes and arcs are expanded into plain paths in the core, as usvg does. Good templates: usvg normalization, Vello `Encoding` streams, Flutter DisplayList's op set, PDF marked content for semantic IDs.
- **Large diagrams and interaction:** apply GPU transforms during the gesture and re-rasterize the vectors at the true scale when it settles (the CATiledLayer / UIScrollView-redraw / Telephoto pattern). Use per-element bounds plus an R-tree (rstar) for culling and hit testing, and a level of detail that drops labels when they are tiny. Map Mermaid `click` directives to a typed host callback, disabled by default like Mermaid's `strict` securityLevel.
- **Lists and chat apps:** layout runs off the main thread and is cached by `hash(source, metric-theme, font scale, measurer fingerprint)`. Expose a synchronous cache peek so cached diagrams draw on the first frame (Coil's empty-first-frame is the cautionary example). Reserve placeholder height, start work in prefetch hooks, and keep the last good render while markdown is still streaming in.
- **Accessibility can set merfolk apart:** none of the existing native Mermaid ports found (merman, CMP Mermaid, swift-mermaid) expose per-node accessibility. Map `accTitle`/`accDescr` to the container's label and hint. Expose nodes as elements in rank order (iOS `UIAccessibilityElement` + `accessibilityPath` + custom rotors; SwiftUI `.accessibilityChildren`; Android `ExploreByTouchHelper`; Compose semantics overlays inside an `isTraversalGroup`), and offer a text outline as the long description.
- **View API:** a one-liner `MermaidView("graph TD; A-->B")` / `Mermaid(source)` for the common case, a phase-based variant (`loading(estimatedSize) / success / failure(ParseError)`) modelled on `AsyncImage` and Lottie, and an explicit shared `MermaidEngine` with a cache. Size to the diagram's intrinsic size, with `fitWidth`, `contain` and `fill` modes. Theme comes from SwiftUI Environment / Compose CompositionLocal and follows the color scheme automatically.

---

## 1. Text measurement and shaping

### 1.1 Why it matters for Mermaid specifically

Mermaid.js measures every label in the browser. It appends SVG or HTML to the DOM and reads `getBBox()`, `getComputedTextLength()` or `foreignObject` sizes, then feeds those sizes into dagre/ELK layout and into the final `viewBox`. merman's ADRs describe this in detail: operations differ per diagram family (raw bbox, tspan bbox, middle/hanging baseline offsets, HTML line height and so on). In the end they collapsed 19–23 browser-shaped operations into a versioned host protocol ([merman ADR-0057](https://github.com/Latias94/merman/blob/main/docs/adr/0057-headless-svg-text-bbox.md), [text-measurement ABI header](https://github.com/Latias94/merman/blob/main/crates/merman-ffi/include/merman_text_measurement_abi.h)).

What that means for merfolk:

- Label sizes drive node sizes, which drive rank spacing and edge routing. A text-measurement change is therefore a layout change. The measurer has to be part of the layout cache key and part of test determinism.
- Mermaid labels are not plain strings:
  - "markdown strings" (`**bold**`, `*italic*`), with automatic wrapping;
  - HTML-ish labels (`<br>`, `<b>`);
  - Font Awesome icons (`fa:fa-car`);
  - KaTeX math (`$$…$$`).
  - Each label is therefore a sequence of styled spans plus inline objects.
- Flowchart markdown labels wrap at a configured width (`flowchart.wrappingWidth`, default 200px). **(uncertain: verify the default value against the current Mermaid 12 config schema.)** The sequence-diagram `wrap` directive and notes wrap to widths that depend on layout. Measurement may therefore need more than one round, because some max widths are only known after a first pass.
- Pixel parity with mermaid.js is impossible with native fonts. merman tried hard to get it and gave up on vendored Chrome font tables because "matching the table did not prove that the eventual display surface selected the same fonts" ([ADR-0086](https://github.com/Latias94/merman/blob/main/docs/adr/0086-deterministic-text-measurement-without-vendored-font-tables.md)). merfolk should aim for *structural* parity (same topology, ranks and routing logic) with *native* typography.

### 1.2 Option (a): platform callback from the core

The core calls into the host for each label, or for each batch.

**How existing frameworks do it:**
- **React Native / Yoga:** the canonical example. "Yoga cannot measure text by itself"; measure functions sit on leaf nodes and use the node's context pointer to reach platform code. On Android, the Fabric C++ `TextLayoutManager::measure` calls the Java `FabricUIManager.measure` over JNI with min/max constraints. Calling `YGNodeMarkDirty` forces a re-measure ([Fabric TextLayoutManager.cpp mirror](https://cdn.jsdelivr.net/npm/react-native-coocaatv@0.63.5/ReactCommon/fabric/textlayoutmanager/platform/android/TextLayoutManager.cpp), [SWM: New Architecture tricky parts](https://swmansion.com/blog/react-natives-new-architecture-the-tricky-parts-3-4-c4638c65927c)).
- **Compose:** `TextMeasurer` / `rememberTextMeasurer(cacheSize)` returns a `TextLayoutResult` and keeps an LRU cache. The Compose docs call drawing text "an expensive operation" and recommend measuring inside `drawWithCache` ([Compose graphics overview](https://developer.android.com/develop/ui/compose/graphics/draw/overview)). **(uncertain: TextMeasurer's thread-safety; treat it as UI-thread-confined.)**
- **tldraw (web):** measures in a hidden, always-present DOM element using "the browser's native text layout algorithm rather than implementing its own wrapping logic". It batches font loading and warns that measuring before fonts load gives "incorrect dimensions and layout shifts". It rounds line height to whole pixels so measure, render and export agree ([tldraw text measurement](https://tldraw.dev/sdk-features/text-measurement)).
- **Excalidraw:** canvas `measureText` with a pluggable `setCustomTextMetricsProvider` for non-canvas environments. Baselines are computed from font metrics on every render ([Excalidraw textMeasurements types](https://cdn.jsdelivr.net/npm/@zsviczian/excalidraw@0.18.0-88/types/element/src/textMeasurements.d.ts), [PR #7693 mirror](https://gitea.maison43.duckdns.org/gilles/excalidraw/commit/7e471b55ebd45663c7708f3c2e29eebe43fe6d97)).
- **merman (Rust Mermaid port):** keeps an operation-aware `TextMeasurer` seam. Android exposes it as a Kotlin `fun interface MermanTextMeasurer { fun measure(request): MermanTextMeasureResult? }`. A successful host result is authoritative, and null or failure falls back to the deterministic measurer for that request ([merman Android](https://github.com/Latias94/merman/tree/main/platforms/android), [ADR-0086](https://github.com/Latias94/merman/blob/main/docs/adr/0086-deterministic-text-measurement-without-vendored-font-tables.md)).

**Pros:**
- Exactly matches what the native renderer will draw.
- Free system font fallback, emoji (Apple Color Emoji, Noto Color Emoji), CJK, RTL/bidi, platform line breaking (UAX #14, hyphenation, CJK kinsoku) and locale-specific shaping.
- Dynamic Type and Android font scaling. Android 14 applies a *nonlinear* scale up to 200%, so sizes must go through `TypedValue.applyDimension` and not `fontScale × size` ([Android 14 features](https://developer.android.com/about/versions/14/features), [FontScaleConverter](https://developer.android.com/reference/android/content/res/FontScaleConverter)).
- Zero binary size.

**Cons:**
- FFI call overhead if done one label at a time.
- Threading constraints:
  - Core Text: "all individual functions are thread-safe", but layout objects (`CTLine`, `CTFramesetter`) must stay confined to one queue ([Core Text docs](https://developer.apple.com/documentation/coretext), [SO discussion](https://kaweah.freedombox.rocks/kiwix/stackoverflow.com_en_all_2023-11/questions/5642721/coretext-crashes-when-run-in-multiple-threads)).
  - Android `StaticLayout` and `PrecomputedText` are designed to be built off the main thread **(uncertain: confirm the PrecomputedText wording)** ([PrecomputedText](https://developer.android.com/reference/android/text/PrecomputedText)).
- Results differ across OS versions and devices, so they are not deterministic for golden tests.
- Synchronous callbacks across FFI are awkward in UniFFI, wasm and Kotlin/Swift async code.

### 1.3 Option (b): embedded shaping in the core

**State of the Rust text stack (late 2026):**
- **HarfRust** has replaced rustybuzz, which is archived and recommends switching. It is a shaping-only port of HarfBuzz on top of `read-fonts`. v0.7.x matches HarfBuzz 13.0.0, is "less than 25% slower than HarfBuzz on most common fonts", and has no CoreText/FreeType font-loading integration ([harfrust](https://docs.rs/crate/harfrust/0.7.1/source/README.md), [rustybuzz](https://docs.rs/crate/rustybuzz/latest)).
- **skrifa / fontations:** the Google Fonts Rust font readers (metrics, outlines, COLR). HarfRust and Parley use them.
- **Parley:** Linebender's rich-text layout (shaping via HarfRust, ICU4X for bidi/segmentation/emoji, fontique for font enumeration and fallback). v0.7 shipped in Nov 2025, and NLnet grants fund 2026 work on bidi and layout features ([Linebender Nov 2025](https://linebender.org/blog/tmil-23/), [NLnet Parley](https://nlnet.nl/project/Parley/), [parley repo](https://github.com/linebender/parley)).
- **fontique:** system font discovery with CoreText (Apple), Android, DirectWrite and fontconfig backends ([fontique backend source](https://docs.rs/crate/fontique/0.9.0/source/src/backend/mod.rs)). It can read the platform's installed fonts on device, which side-steps font licensing: SF Pro may not be bundled outside Apple platforms ([Apple forums](https://developer.apple.com/forums/thread/733267)), but on iOS it can be *used* from the system.
- **Android NDK font APIs:** `AFontMatcher` / `ASystemFontIterator` (API 29+) are not thread-safe, and Skia notes the matcher is "broken from its introduction until at least API 33" ([NDK font](https://developer.android.com/ndk/reference/group/font), [SkFontMgr_android_ndk](https://skia.googlesource.com/skia/+/refs/heads/main/src/ports/SkFontMgr_android_ndk.cpp)). Embedded system-font matching on Android is therefore a minefield.
- **cosmic-text:** a more batteries-included stack (HarfRust shaping, swash rasterization, editing). It is proven in COSMIC and iced ([cosmic-text](https://docs.rs/crate/cosmic-text/latest)).
- **Glifo** (formerly `parley_draw`) now lives in the Vello repo, for drawing glyphs in Vello ([Linebender Q1 2026](https://linebender.org/blog/tmil-25/)).
- **Flutter** is the "embedded" precedent at scale. Its text uses Skia's SkParagraph (HarfBuzz + ICU), with system fonts reached through SkFontMgr, so Flutter ships its own shaper and ICU data and does not use CoreText/StaticLayout for layout ([engine PR #45041](https://github.com/flutter/engine/pull/45041.diff)).

**Pros:**
- Deterministic given the same fonts, which is good for tests and for server, CLI and SVG export.
- One code path for all platforms, plus measure-once-draw-anywhere with glyph runs.
- The only option when there is no host: CLI, server, wasm without DOM, Typst-like environments.

**Cons:**
- Binary size. ICU4X data can be large: one third-party estimate puts compiled data at 5–15 MB depending on modules **(uncertain)**, though segmenter data can be trimmed or loaded at runtime ([ICU4X](https://github.com/Manishearth/icu4x), [oxitext-icu notes](https://docs.rs/crate/oxitext-icu/latest/source/src/lib.rs)).
- It will not exactly match native text if the platform draws it. The view must then draw core-shaped glyphs (CTFontDrawGlyphs / `Canvas.drawGlyphs`, API 31+) and give up native text niceties.
- System-font fallback quality varies across platforms.
- Dynamic Type still has to be fed in as a scale factor.

### 1.4 Option (c): two-phase / batched measurement (recommended shape for (a))

The two-phase design ("core requests measurements in batch, platform answers") is the right *transport* for option (a), and it also works for (b):

1. Parse, then build the model, then **collect** every measurable text item: label spans, max width, wrap mode, and style key (font family stack, size, weight, italic, letter spacing, line height). Deduplicate by `(text, style, max_width)`. Diagrams often repeat labels such as "Yes"/"No", and edge labels repeat.
2. Return a `NeedsMeasurement { requests }` state to the host. The host measures in one go, possibly in parallel on its own thread or queue, and calls `provide(results)`.
3. The core lays out. If layout produces new width-dependent requests (wrapping notes to lifeline gaps, for example), it yields a second round.
4. Finish with `Scene`.

Why this beats a synchronous callback:
- It needs no re-entrant FFI. It maps cleanly to `async` in Swift and Kotlin, to wasm, and to Dart isolates.
- It gives one FFI crossing per round, not one per label.
- The host can use its preferred threading model: a serial Core Text queue, `PrecomputedText` on a background executor, or main-thread-only APIs if forced.
- Requests are pure data, so they can be logged, snapshotted and replayed in tests. A recorded response file becomes a deterministic fixture.
- The same protocol works with an in-core measurer: the core simply answers its own requests.

### 1.5 Recommendation summary for text

| Context | Measurer | Draws text with |
|---|---|---|
| iOS / Android / Flutter / RN app (default) | Platform (two-phase batch) | Platform text APIs, same font objects as measurement |
| Desktop / wasm with Canvas2D or DOM | Platform (Canvas `measureText` / DOM) | Same platform |
| CLI, server, SVG/PDF/PNG export, wasm headless | Embedded (Parley + fontique + HarfRust + skrifa), optional bundled font | Glyph runs (paths/glyph ids) from the embedded shaper |
| Unit / golden tests | Deterministic (font-agnostic advance table, or one bundled OFL font through the embedded shaper) | Any; geometry asserted, not pixels |

**Principle: make the measurer fingerprint part of every cache key and every snapshot.**

---

## 2. Rendering backends

### 2.1 Options compared

| Backend | Added binary | Text | GPU / battery | A11y / semantics | Dark-mode switch | Notes |
|---|---|---|---|---|---|---|
| **Native, from display list** (CoreGraphics/CA/SwiftUI Canvas; android.graphics.Canvas/RenderNode/Compose DrawScope) | ~0 (only the player code) | System shaper and fonts, Dynamic Type, emoji | Platform-composited. Android HW-accelerated display lists re-record only invalidated views, and alpha/transform changes don't redraw ([HW accel](https://developer.android.com/develop/ui/views/graphics/hardware-accel)) | Full: elements attached per node | Repaint with resolved tokens | Two players to write and maintain (Swift and Kotlin), roughly 1–2k LOC each **(estimate)** |
| **Skia** (embedded) | 3–8 MiB; react-native-skia +4 MB Android / +6 MB iOS ([RN Skia bundle size](https://shopify.github.io/react-native-skia/docs/getting-started/bundle-size), [tiny-skia README](https://github.com/linebender/tiny-skia)) | SkParagraph (own shaper) | GPU (Ganesh/Graphite) | Pixels only, so a parallel semantics tree is needed | Re-record or re-draw | Heavy build (GN/ninja); a poor fit for "small and incrementally adoptable" |
| **Vello** (wgpu compute / `vello_gpu` hybrid / `vello_cpu`) | wgpu: multi-MB **(uncertain; no clean measurement found)** | Parley + Glifo (in development) | Compute renderer "experimental"; hybrid "roughly beta" (Q1 2026) ([vello](https://github.com/linebender/vello), [Linebender Q1 2026](https://linebender.org/blog/tmil-25/)) | Pixels only | Re-encode the scene (cheap) | No stated iOS/Android support; mobile Vulkan compute drivers are a risk |
| **tiny-skia** (CPU) | ~200 KiB | **None** | CPU; 100–300% slower than Skia on ARM ([tiny-skia](https://github.com/linebender/tiny-skia)) | Pixels only | Re-raster | Good for thumbnails, server PNG and tests |
| **resvg/usvg** | CLI < 5 MB | Own layout (outlines text) | CPU via tiny-skia | `id`s retained in the tree | Re-raster | Great SVG→PNG for export and golden tests ([resvg](https://github.com/linebender/resvg)) |
| **ThorVG** | ~170–200 KB core | TTF/OTF text | SW/GL/WebGPU | Pixels only | Re-raster | Used by Godot, Tizen, LVGL and dotLottie ([thorvg](https://github.com/thorvg/thorvg)) |
| **Rive renderer** | ~2.4 MB Android download, ~1.9 MiB minimal iOS ([Rive sizes](https://rive.app/docs/runtimes/runtime-sizes.md)) | Own | Metal/Vulkan/GLES | — | — | Designed for animation runtimes; overkill here |
| **SVG intermediate + native SVG lib** | AndroidSVG (pure Java) / SVGKit / flutter_svg | Library-dependent | CPU parse each time | Structure lost | Re-parse or recolor | iOS has no runtime SVG (`UIImage(data:)` fails on SVG; [Apple forums](https://developer.apple.com/forums/thread/676031)). VectorDrawable has no text and no dashes. flutter_svg throws `RangeError` on merman ER diagrams ([flutter_mermaid_native](https://github.com/rutvik110/flutter_mermaid_native)) |

### 2.2 Platform specifics worth knowing

- **SwiftUI `Canvas`:**
  - Apple: Canvas "doesn't offer interactivity or accessibility for individual elements… However, it might provide better performance for a complex drawing" ([Canvas](https://developer.apple.com/documentation/swiftui/canvas)).
  - It can draw resolved `Text` and has `rendersAsynchronously`.
  - `GraphicsContext.withCGContext` lets a shared CoreGraphics player run inside Canvas **(uncertain: verify the exact API name)**.
  - `.accessibilityChildren { … }` restores per-element accessibility ([accessibilityChildren](https://developer.apple.com/documentation/swiftui/view/accessibilitychildren(children:))).
- **CAShapeLayer:**
  - Animatable path, fill, stroke and `lineDashPattern`.
  - Apple warns "shape rasterization may favor speed over accuracy" ([CAShapeLayer](https://developer.apple.com/documentation/quartzcore/cashapelayer)).
  - A layer per node is attractive for animation and hit-testing. For hundreds of nodes, a single `draw(in:)` is simpler and cheaper.
  - `CGColor` is static, so a trait change means re-resolving colors ([Jesse Squires](https://www.jessesquires.com/blog/2020/03/23/implementing-dark-mode-with-cgcolor/)).
- **Android hardware-accelerated Canvas: API-level gates matter for minSdk.**
  - `clipPath` needs API 18+.
  - Dashed lines via `setPathEffect` and non-text `setShadowLayer` need API 28+.
  - `setMaskFilter` (blur) is never supported.
  - Each new or changed path creates a new mask texture, so cache `Path` objects ([HW accel](https://developer.android.com/develop/ui/views/graphics/hardware-accel)).
  - `RenderNode` (API 29+) exposes record-once/replay.
- **Compose:** `drawWithCache` caches objects until size changes. `TextMeasurer` + `drawText` is the text path. Transforms apply only in the draw phase ([Compose draw](https://developer.android.com/develop/ui/compose/graphics/draw/overview)).

### 2.3 The less obvious comparison axes

- **Text selection:** no drawn-text backend gives selectable text. Options:
  - copy-label or copy-source via long-press/context menu (recommended);
  - overlay invisible native text views on demand (costly; only for "select mode").
- **Dark mode without relayout:** works with any backend if paints are tokens (see §5). The cost on switching is one repaint. Do not bake colors into the cached `Scene`.
- **Fidelity:**
  - Arrowheads/markers: expand into paths in the core so every backend agrees.
  - Dashes: native everywhere (Android needs API 28+ for HW path effects on lines).
  - Shadows: Mermaid themes use few. Avoid blur filters in v1, since Android HW has no `MaskFilter`.
  - Gradients: rare in Mermaid output. Support linear gradients as an optional paint **(uncertain: check whether Mermaid 12 "looks" use gradients or filters)**.

---

## 3. Large diagrams and interaction

### 3.1 Pan and zoom at 60/120 Hz

- **Never relayout per frame.** Layout runs once per (source, metric-theme, font scale). Gestures only change a transform.
- **iOS ProMotion:** iPhone needs `CADisableMinimumFrameDurationOnPhone=true` before frame-rate hints above 60 Hz are honored. Low Power Mode or "Limit Frame Rate" caps it at 60 ([Apple ProMotion](https://developer.apple.com/documentation/quartzcore/optimizing-iphone-and-ipad-apps-to-support-promotion-displays)). This is an app-level Info.plist decision, so document it rather than set it.
- **Android:** `Surface.setFrameRate` is only a hint ([frame rate](https://developer.android.com/media/optimize/performance/frame-rate)).
- **Scaled bitmap vs. vector re-raster:**
  - UIScrollView zoom scales the existing bitmap. To sharpen, redraw at `zoomScale × screenScale` when zoom ends ([UIScrollView zooming](https://developer.apple.com/library/archive/documentation/WindowsViews/Conceptual/UIScrollView_pg/ZoomZoom/ZoomZoom.html)). Apple's ZoomingPDFViewer swaps in a freshly drawn view at the new scale ([sample](https://developer.apple.com/library/archive/samplecode/ZoomingPDFViewer/Listings/ZoomingPDFViewerSwift_ZoomingPDFViewer_TiledPDFScrollView_swift.html)).
  - **CATiledLayer** calls `draw(in:)` on background threads per tile and LOD (`levelsOfDetail`, `levelsOfDetailBias`, `tileSize`; override `fadeDuration` to 0) ([CATiledLayer](https://developer.apple.com/documentation/quartzcore/catiledlayer)). This requires the `Scene` and player to be immutable and thread-safe, and the player must draw a clip rect at a scale.
  - **Compose:** `graphicsLayer` scale changes only layer properties, with no recomposition or relayout. Content cached as a bitmap (VectorPainter, an offscreen `CompositingStrategy`, `colorFilter`, a non-default `blendMode`) blurs under scale ([graphicsLayer](https://composables.com/jetpack-compose/androidx.compose.ui/ui-graphics/classes/GraphicsLayer.md), [kotlinlang thread](https://slack-chats.kotlinlang.org/t/18845026/i-am-using-modifier-scale-on-an-image-that-has-an-imagevecto)). A plain display-list RenderNode may re-rasterize crisply. **(uncertain: test on device.)**
  - **Telephoto** `Modifier.zoomable()` works on any composable. `autoApplyTransformations=false` with `contentTransformation` lets merfolk apply the transform itself and re-render at the true scale ([Telephoto](https://saket.github.io/telephoto/zoomable)).
  - The pattern matches Mozilla APZ: scale immediately, re-render on settle ([APZ](https://wiki.mozilla.org/Platform/GFX/APZC)).
- **Culling and LOD:**
  - Group ops per semantic element with precomputed bounds, and query visible elements through an R-tree (`rstar`, [docs](https://docs.rs/rstar/latest/rstar/)). Flutter DisplayList does the same with an optional RTree and `GetCulledIndices(cull_rect)` ([display_list.h](https://github.com/flutter/flutter/blob/master/engine/src/flutter/display_list/display_list.h)).
  - LOD: below about 4–6 pt on screen, draw label placeholders (bars) or nothing. Thin strokes keep a hairline minimum width.
- **Tiling** is only needed for very large diagrams (thousands of nodes), or for drawing into bitmaps beyond texture limits (around 4096–16384 px). For typical diagrams, a single redraw-on-settle is enough.

### 3.2 Hit testing and `click`

- Build the hit index in the core from the element table: node shapes as paths, and edges as polylines/Béziers inflated by a touch tolerance (about 22 pt, half of the 44 pt target).
- Query the R-tree, then do exact tests: kurbo `Shape::contains`/`winding` for fills, point-to-segment distance for edges.
- Priority: node, then edge label, then edge, then subgraph/cluster.
- Expose it in the core API as `hit_test(scene, point_in_diagram_space) -> Option<ElementId>`, so every platform behaves the same.
- **Mermaid `click`:**
  - Syntax: `click id callback`, `click id call fn(args)`, `click id href "url" "tooltip" _blank` ([flowchart syntax](https://mermaid.js.org/syntax/flowchart.html)).
  - In mermaid.js, click handling is off under the default `securityLevel: strict` and on under `loose`/`antiscript` ([usage](https://mermaid.js.org/config/usage.html)).
  - Native mapping: parse into `ClickAction { element, kind: Callback{name, args} | Href{url, target}, tooltip }`. Never execute or open anything automatically. The host gets `onElementTap(element, clickAction?)` and decides. Taps on nodes without `click` are still delivered (useful for "explain this node" UX in chat apps).

### 3.3 Diagrams inline in scrolling lists (chat and markdown)

- **Async off the main thread:** parse, measure and layout run on a worker. Rust layout is fast: mmdr reports about 1.5 ms per flowchart as a library and about 47 ms for 200 nodes as a CLI ([mmdr](https://github.com/1jehuang/mermaid-rs-renderer)). Platform text measurement adds cost, which batching and deduplication reduce.
- **Caching:**
  - Layout cache key: `hash(source, metric-theme, font scale, measurer fingerprint, width bucket if width-dependent)`. Paint tokens are excluded so dark mode reuses layout.
  - Keep a memory LRU of `Scene`s, plus an optional on-disk cache of serialized scenes.
  - Provide a **synchronous cache peek** so a cached diagram draws on its first frame. Coil's `rememberAsyncImagePainter` always reports Empty on the first composition even on a memory hit, which is the flash to avoid ([Coil compose](https://coil-kt.github.io/coil/compose/)).
- **Placeholder sizing:** expose `estimatedSize(source)` (cheap heuristic: node count × rank) and `cachedSize`. Reserve height so rows don't jump. Animate size changes only if the host opts in.
- **Prefetch:**
  - UIKit: start layout in `prefetchItemsAt` and cancel in `cancelPrefetchingForItemsAt` ([UICollectionViewDataSourcePrefetching](https://developer.apple.com/documentation/uikit/uicollectionviewdatasourceprefetching)).
  - Compose: `LazyLayoutCacheWindow` prefetches ahead in the scroll direction ([LazyListDefaults](https://developer.android.com/reference/kotlin/androidx/compose/foundation/lazy/LazyListDefaults)).
  - Work must be cancellable (a cancellation token checked between phases).
- **Streaming markdown (LLM chat):** a fence's source grows token by token. Debounce, keep the **last good render** visible, and show parse errors only once the fence is closed. Streamdown ships Mermaid as a plugin with incomplete-markdown repair ([assistant-ui Streamdown](https://www.assistant-ui.com/docs/guides/streamdown)).
- **Integration points:**
  - mikepenz multiplatform-markdown-renderer: custom `codeFence` component, async parsing by default ([repo](https://github.com/mikepenz/multiplatform-markdown-renderer)).
  - Textual (successor to MarkdownUI): async block attachments, like its math blocks ([textual](https://github.com/gonzalezreal/textual)).
  - Markwon: `AsyncDrawable` with placeholder bounds ([Markwon images](https://noties.github.io/Markwon/docs/v4/image/)).
  - merfolk should ship small adapters for these, or at least documented recipes.
- **Many diagrams on screen:** avoid one GPU surface per diagram. This is another point against embedded GPU renderers in lists. react-native-skia notes that many Canvases are heavy ([SWM](https://swmansion.com/blog/you-might-not-need-react-native-svg-b5c65646d01f)). Native drawing into ordinary views/layers has no such issue.

---

## 4. Accessibility

- **Mermaid's model:**
  - `accTitle: …` emits `<title>`. `accDescr: …` or `accDescr { … }` emits `<desc>`.
  - They are wired via `aria-labelledby`/`aria-describedby`, and `aria-roledescription` is set to the diagram type ([Mermaid accessibility](https://mermaid.js.org/config/accessibility.html)).
  - mermaid.js does nothing per node.
- **W3C complex images guidance** (flowcharts listed explicitly): a short description plus a structured long description ([WAI complex images](https://www.w3.org/WAI/tutorials/images/complex/)). Flowchart guidance says to describe the start, the progression and the end, not to narrate every shape ([NHS Scotland](https://www.turasdesignsystem.nhs.scot/accessibility/flowchart-text-alternatives/)).
- **Proposed native mapping:**
  - **Container:**
    - Label = `accTitle`, or an auto summary ("Flowchart, 7 nodes, 8 connections").
    - Hint/value = `accDescr`.
    - Role description = diagram type. Android: `AccessibilityNodeInfoCompat.setRoleDescription` **(uncertain)**.
    - Custom action "Read as outline" speaks or presents a generated nested-list text alternative.
  - **Children (opt-out flag for decorative diagrams):** one element per node, in **rank order** (layout rank, then cross-axis position). Subgraphs become groups.
    - Each node: label + shape role ("decision") + "2 outgoing: Yes → B, No → C".
    - Edges are better as custom actions or rotors on nodes ("Go to next: B") than as separate elements, which would double the swipe count. Data Navigator models graph navigation this way ([data-navigator](https://github.com/cmudig/data-navigator), [paper](https://arxiv.org/pdf/2308.08475)).
  - **iOS:**
    - `UIAccessibilityElement` with `accessibilityFrameInContainerSpace`, which tracks scroll/zoom automatically ([doc](https://developer.apple.com/documentation/uikit/uiaccessibilityelement/accessibilityframeincontainerspace)).
    - `accessibilityPath` for diamonds and edges ([doc](https://developer.apple.com/documentation/uikit/uiaccessibilityelement/accessibilitypath)).
    - `UIAccessibilityCustomRotor` for "Nodes / Decisions / Links" ([doc](https://developer.apple.com/documentation/uikit/uiaccessibilitycustomrotor)).
    - SwiftUI: `.accessibilityChildren { ForEach(elements) { … } }` on the Canvas.
  - **Android Views:** `ExploreByTouchHelper` virtual views (`getVirtualViewAt`, `getVisibleVirtualViews`, `onPopulateNodeForVirtualView`, `onPerformActionForVirtualView`) ([doc](https://developer.android.com/reference/androidx/customview/widget/ExploreByTouchHelper)).
  - **Compose:** invisible `Box(Modifier.offset/size.semantics{…})` overlays inside an `isTraversalGroup` parent, with `traversalIndex` for order ([Compose traversal](https://developer.android.com/develop/ui/compose/accessibility/traversal)). Overlays must follow the zoom transform.
- **The core supplies all of this:** the element table (§5) carries label text, kind, bounds, hit path, order index, parent group and adjacency. The platform layer only translates it.
- **Dynamic Type:** a larger font scale changes the layout (relayout, new cache entry). Very large scales may make diagrams wider than the screen. That is acceptable with pan/zoom, so do not cap the font scale silently.
- **Reduce Motion / Increase Contrast:** expose high-contrast theme tokens. Respect Reduce Motion for any zoom animations.

---

## 5. Display-list format design

### 5.1 Prior art and what to borrow

- **usvg:** the best normalization template. Every shape becomes a path of absolute M/L/Q/C/Z (arcs converted), `use` is inlined, units are resolved, **markers are converted into regular elements**, and CSS is fully resolved. Nodes are Group / Path / Image / Text. Groups carry `id`, transform, opacity, clip and mask. Text can be `flattened()` to paths or `layouted()` to positioned glyphs ([usvg README](https://raw.githubusercontent.com/linebender/resvg/main/crates/usvg/README.md), [Group](https://docs.rs/usvg/latest/usvg/struct.Group.html), [Text](https://docs.rs/usvg/latest/usvg/struct.Text.html)).
- **Vello `Encoding`:** parallel streams (path tags, path data, draw tags, draw data, transforms, styles, late-bound resources such as gradient ramps and glyphs). `append(other, transform)` composes sub-encodings. `Scene::push_layer(blend, alpha, transform, clip)` unifies clip and opacity ([vello_encoding](https://docs.rs/vello_encoding/latest/vello_encoding/struct.Encoding.html), [Scene](https://docs.rs/vello/latest/vello/struct.Scene.html)). Borrow the stream/side-table layout and the unified layer op.
- **Flutter DisplayList:** attribute ops kept separate from draw ops (SetColor/SetStrokeWidth…), Save/SaveLayer/Restore, clips (rect, rrect, path), draws (line, *dashed line*, rect, rrect, oval, path, text, shadow, nested display list), an RTree for culling, and group-opacity folding ([display_list.h](https://github.com/flutter/flutter/blob/master/engine/src/flutter/display_list/display_list.h)).
- **Skia SkPicture / Android RenderNode:** record once, replay, cull rect, with compositing properties outside the recording ([SkPicture](https://api.skia.org/classSkPicture.html)).
- **PDF:** marked content (`BDC … EMC` with an MCID) links paint ops to a structure tree. This is the best precedent for semantic IDs on a flat op stream. Optional content groups are a precedent for toggleable layers ([PDF 32000](https://opensource.adobe.com/dc-acrobat-sdk-docs/pdfstandards/PDF32000_2008.pdf)).
- **Lottie:** fill and stroke are sibling items applied to the geometry in their group (style separated from geometry). Dashes are `d` arrays ([Lottie shapes](https://lottiefiles.github.io/lottie-docs/shapes/)).
- **Rive `.riv`:** a header with a table of contents giving each property's backing type, so unknown properties can be skipped. That makes old runtimes forward-compatible within a major version ([Rive format](https://rive.app/docs/runtimes/advanced-topic/format)). Borrow it if `Scene` is ever serialized across versions (disk cache, server-rendered scenes).
- **Hit testing:** none of these display lists do it. Flutter, Skia and RenderNode only cull. Hit testing and accessibility live in a separate tree, which supports a separate **element table** in merfolk.
- **Theme tokens:** none of the formats use them. A token-indexed paint table is merfolk's own addition, and it is what makes theme switches free.

### 5.2 Primitives Mermaid actually needs

Surveying diagram families (flowchart, sequence, class, state, ER, gantt, pie, mindmap, timeline, gitgraph, quadrant, xychart, sankey, block, architecture, C4, kanban, packet, radar, treemap):

| Need | Primitive |
|---|---|
| Node shapes (rect, rounded, stadium, circle, diamond, hexagon, cylinder, cloud, parallelogram…) | `Rect{radii}`, `Ellipse`, generic `Path` |
| Edges (polyline, basis/curved splines) | `Path` stroke |
| Arrowheads, circles, crosses, ER crow's feet, class diamonds | Pre-expanded `Path`s (marker expansion in core) |
| Dashed and dotted edges, sequence async messages, activation boxes | `StrokeStyle{dash, phase, cap, join, width}` |
| Pie and radar slices, sankey ribbons | `Path` (arcs → cubics), fill with alpha |
| Gantt bars, xychart bars, axes, grid lines | `Rect`, `Path`, hairline strokes |
| Text: labels, edge labels with background boxes, titles, axis ticks | `TextRun` (styled spans, line boxes, alignment, optional glyph run) |
| Icons (Font Awesome, architecture icons, `@{ icon: … }`) | `Image/Icon{asset_id}`, or vector paths from an icon pack |
| Clusters and subgraphs, nested groups | `PushGroup/PopGroup` with id, transform, opacity, optional clip |
| Hand-drawn look (RoughJS) | Just more `Path`s (generated deterministically in core with a seeded RNG) |
| Gradients, shadows | Optional: `LinearGradient` paint and a simple `DropShadow` on groups, behind capability flags |
| `classDef` / `style` overrides (`fill:#f9f`) | `Paint::Literal(rgba)`. Mermaid's own behavior is that literal colors do not adapt to the theme |
| Math (KaTeX) | Out of scope for v1, or `Embedded{kind: math}` rendered via a host hook **(uncertain)** |

---

## 6. View-layer API ergonomics

### 6.1 Prior art

- **SwiftUI `AsyncImage(url:) { phase in }`** with `.empty / .success / .failure` phases ([AsyncImagePhase](https://developer.apple.com/documentation/swiftui/asyncimagephase)).
- **Lottie:**
  - Compose: `rememberLottieComposition` returns a result state (`isLoading`, `isFailure`, `await()`), and `LottieAnimation(composition, progress)` keeps the model separate from the view. "Composition is stateless and can be cached/reused freely" ([lottie compose](https://raw.githubusercontent.com/airbnb/lottie/master/android-compose.md)).
  - lottie-ios: SwiftUI `LottieView` with an async loader and `placeholder:` ([PR 2289](https://github.com/airbnb/lottie-ios/pull/2289)).
  - Runtime theming via dynamic properties.
- **Rive:**
  - `RiveViewModel(fit:alignment:)` with fit modes fill/contain/cover/fitWidth/fitHeight/scaleDown/noFit ([Rive layouts](https://rive.app/docs/runtimes/apple/layouts.md)).
  - On Android, an explicit shared `rememberRiveWorker` thread ([Rive Android](https://rive.app/docs/runtimes/android/)).
- **Coil:** `AsyncImage` with placeholder/error/fallback. Coil discourages `SubcomposeAsyncImage` in lazy lists ([Coil](https://coil-kt.github.io/coil/compose/)).
- **Vico:** a model producer in the ViewModel, a suspending `runTransaction` off-main ([Vico](https://patrykandpatrick.com/vico/guide/stable/core/cartesian-charts/cartesian-chart-model-producer)).
- **flutter_svg / vector_graphics:** `placeholderBuilder`, `errorBuilder`, `fit` (default contain), offline precompilation ([vector_graphics](https://pub.dev/documentation/vector_graphics/latest/vector_graphics/VectorGraphic-class.html)).
- **RN Fabric:** intrinsic sizing needs a custom C++ ShadowNode `measureContent` ([SWM](https://swmansion.com/blog/react-natives-new-architecture-the-tricky-parts-3-4-c4638c65927c)). merfolk's core is C-ABI, so a Fabric ShadowNode can call it *synchronously in C++* to get the intrinsic size. That is a real advantage over JS-based renderers. **(Idea, unverified.)**
- **Existing native Mermaid views:**
  - CMP Mermaid: `MermaidDiagram(source, modifier, theme, contentDescription)`, Compose Multiplatform Canvas, explicit UnsupportedFeature errors, but only a single content description ([cmp-mermaid](https://github.com/swithun-liu/cmp-mermaid)).
  - merman: renders to SVG/PNG via C ABI, AAR and SwiftPM, with no native view or interactivity found ([merman](https://docs.rs/crate/merman/latest)).
  - flutter_mermaid_native: merman output drawn with flutter_svg, which has fidelity failures.
  - swift-mermaid: pure Swift, flowchart only ([swift-mermaid](https://swiftpackageindex.com/Australware/swift-mermaid)).

### 6.2 Recommended API shape

Sketches only, to anchor the discussion.

**SwiftUI:**
```swift
// 1. One-liner
MermaidView("graph TD; A-->B")

// 2. Configured
MermaidView(source)
    .mermaidTheme(.automatic)            // follows colorScheme + contrast; or .dark/.forest/custom tokens
    .mermaidSizing(.fitWidth(maxScale: 1)) // .intrinsic | .fitWidth | .contain | .fill
    .mermaidInteraction(.zoomable)       // .none | .tappable | .zoomable
    .onMermaidTap { event in             // event.elementID, event.clickAction (Callback/Href), event.label
        if case .href(let url, _) = event.clickAction { openURL(url) }
    }

// 3. Phase-based (custom loading/error UI)
MermaidView(source) { phase in
    switch phase {
    case .loading(let estimatedSize): ProgressView().frame(height: estimatedSize?.height)
    case .success(let diagram):       diagram          // a View
    case .failure(let error):         MermaidErrorView(error) // shows source with line/col highlight
    }
}

// 4. Explicit engine/cache (lists, prefetch)
let engine = MermaidEngine.shared         // owns worker pool + LRU of Scenes
let diagram = try await engine.render(source, environment: .init(theme:, fontScale:, measurer: .platform))
MermaidDiagramView(diagram)                // synchronous, no loading state
engine.cachedDiagram(for: source, environment:) // sync peek for first-frame draws
```
The view is built on UIKit (`MermaidUIView`: CALayer drawing, accessibility container, optional CATiledLayer, UIScrollView zoom) and wrapped with `UIViewRepresentable`, with `sizeThatFits` reporting intrinsic size. A pure-SwiftUI `Canvas` path suits small inline diagrams. Both call the same CoreGraphics player.

**Compose:**
```kotlin
Mermaid("graph TD; A-->B")

Mermaid(
    source = src,
    modifier = Modifier.fillMaxWidth(),
    theme = MermaidTheme.automatic(),        // reads isSystemInDarkTheme / LocalMermaidTheme
    sizing = MermaidSizing.FitWidth(maxScale = 1f),
    onTap = { event -> /* event.elementId, event.clickAction */ },
    loading = { estimated -> Placeholder(estimated) },
    error = { err -> MermaidError(err) },
)

val state = rememberMermaidState(src)        // Loading / Ready(diagram) / Failed(error); hoistable to ViewModel
MermaidDiagram(state.diagram, Modifier.zoomable(rememberZoomableState()))
```
It is drawn in `drawWithCache` via `drawIntoCanvas { it.nativeCanvas }` with the shared Android Canvas player, with text from `StaticLayout`/`Paint` built for measurement. Semantics come from overlays. A plain Android `MermaidView : View` uses the same player plus `ExploreByTouchHelper`.

**Other platforms:**
- React Native: a Fabric native component wrapping the two native views, with a C++ ShadowNode for intrinsic size.
- Flutter: `dart:ffi` to the core, `TextPainter` as the measurer, a `CustomPainter` player, `Semantics` widgets for elements.
- Web: wasm core, Canvas2D or DOM measurer, SVG or Canvas output, `<merfolk-diagram>` custom element.

**Cross-cutting rules:**
- **Sizing:**
  - Default: intrinsic diagram size in pt/dp, scaled down to fit the width, never up past 1× unless asked. Mermaid's `useMaxWidth` maps to this.
  - Scaling-to-fit is a transform, not a relayout.
  - Width-dependent families (gantt, xychart, timeline) take a `layoutWidth` hint, which becomes part of the cache key.
- **Errors:**
  - A typed `MermaidError` with kind (parse/unsupported/limit), message, line and column.
  - Default UI: the source as a monospace code block with the error line marked, plus a "copy source" action.
  - Never crash and never render a blank view.
- **Theming:**
  - Environment/CompositionLocal tokens, defaulting to the Mermaid theme that matches the color scheme (default/dark).
  - `%%{init: {theme: …}}%%` in the source wins unless the host overrides it.
  - Expose `themeVariables`-compatible token names.
- **Limits:** host-configurable caps on source size, node count and edge count, and a time budget. Untrusted LLM output can be pathological.

---

## Implications for merfolk

1. **Adopt "measure with what you draw with" as an architectural invariant.** Record it in an ADR.
2. **Text-measurement interface: a two-phase batch protocol in the core,** with three built-in providers: `platform` (host answers), `embedded` (feature `text-embedded`: Parley + fontique + HarfRust + skrifa, produces glyph runs) and `deterministic` (tests). A sketch:

   ```rust
   pub struct TextStyleKey { family: FontStackId, size: f32, weight: u16, italic: bool,
                             letter_spacing: f32, line_height: LineHeight }
   pub struct MeasureRequest<'a> {
       pub id: MeasureId,               // dedup key (text, style, max_width, wrap)
       pub spans: &'a [StyledSpan<'a>], // text + per-span style (bold/italic/code), inline icon placeholders
       pub max_width: Option<f32>,      // None = single line
       pub wrap: WrapMode,              // Word | Anywhere | None
       pub max_lines: Option<u16>,
   }
   pub struct MeasureResult {
       pub width: f32, pub height: f32, pub ascent: f32, pub descent: f32,
       pub lines: SmallVec<[LineBox; 2]>, // byte range, width, baseline offset
       pub flags: MeasureFlags,           // FALLBACK_FONT_USED, TRUNCATED, ...
   }

   pub enum LayoutStep { NeedsMeasurement(Vec<MeasureRequest>), Done(Scene) }
   impl LayoutJob {
       pub fn step(&mut self) -> LayoutStep;
       pub fn provide(&mut self, results: &[MeasureResult]);
       pub fn cancel(&self);
   }
   pub trait TextMeasurer: Send + Sync {         // convenience for in-process providers
       fn fingerprint(&self) -> u64;             // font set + scale + engine version → cache key
       fn measure_batch(&self, reqs: &[MeasureRequest], out: &mut Vec<MeasureResult>);
   }
   ```

   The C ABI passes struct-of-arrays buffers, so one crossing covers each round. Font scale (Dynamic Type, Android nonlinear sp) is resolved by the host into concrete point sizes before the request, so the core never knows about OS scaling curves.
3. **Rendering: a portable `Scene` plus thin native players.** Write a CoreGraphics player (used by UIKit, SwiftUI Canvas and CATiledLayer tiles) and an android.graphics.Canvas player (used by View and Compose). Add an SVG emitter in the core for web and export, and an optional tiny-skia/resvg raster path for thumbnails and golden tests. Defer Vello and Skia, and reconsider Vello once its hybrid renderer states mobile support.
4. **Display-list primitive set (v1)**, a flat op stream plus side tables:

   ```rust
   pub struct Scene {
       pub version: u16,
       pub size: Size,                       // intrinsic, layout units (pt/dp)
       pub ops: Vec<Op>,
       pub paths: Vec<PathData>,             // absolute M/L/Q/C/Z, shared by index
       pub strokes: Vec<StrokeStyle>,        // width, cap, join, miter, dash[], dash_phase, hairline
       pub paints: Vec<Paint>,               // Token(ThemeToken) | Literal(Rgba) | Linear(GradientId)
       pub texts: Vec<TextRun>,              // spans, style keys, line boxes, align, paint, optional glyphs
       pub images: Vec<ImageRef>,            // icon pack ids / embedded bytes
       pub elements: Vec<Element>,           // semantic table (below)
       pub measurer_fingerprint: u64,
   }
   pub enum Op {
       PushGroup { element: Option<ElementId>, transform: Option<Affine>, opacity: f32, clip: Option<PathId> },
       PopGroup,
       FillPath   { path: PathId, paint: PaintId, rule: FillRule },
       StrokePath { path: PathId, paint: PaintId, stroke: StrokeId },
       Rect    { rect: Rect, radii: [f32; 4], fill: Option<PaintId>, stroke: Option<(PaintId, StrokeId)> },
       Ellipse { rect: Rect,                   fill: Option<PaintId>, stroke: Option<(PaintId, StrokeId)> },
       Text  { run: TextRunId },
       Image { image: ImageId, rect: Rect, tint: Option<PaintId> },
       // capability-flagged, optional: DropShadow { group-level }, gradients via Paint
   }
   pub struct Element {
       pub id: ElementId, pub source_id: StrRef,      // Mermaid node/edge id
       pub kind: ElementKind,                         // Node{shape} | Edge{from,to} | EdgeLabel | Cluster | Title | Legend…
       pub bounds: Rect, pub hit: HitShape,           // path or inflated polyline
       pub op_range: Range<u32>,                      // ops for culling/highlight
       pub label: StrRef, pub a11y_order: u32, pub parent: Option<ElementId>,
       pub click: Option<ClickAction>, pub tooltip: Option<StrRef>,
   }
   ```

   - Markers, RoughJS strokes and arcs are expanded in the core.
   - Theme tokens resolve at draw time, so dark/light is a repaint with no relayout.
   - Metric-affecting theme fields go in the layout cache key.
   - `Scene` is immutable and `Send + Sync`, and is serializable (with a versioned, skippable-field encoding à la Rive) for disk caches and server-rendered scenes.
5. **Core-provided services:** `hit_test(point) -> ElementId`, `visible_elements(rect) -> iter` (R-tree), `accessibility_tree() -> ordered elements + summary + outline text`, and `estimated_size(source)`. Platforms only translate these.
6. **Interaction defaults:**
   - Scale during the gesture, redraw at the true scale on settle.
   - LOD hides sub-legible labels.
   - `click` is delivered to the host as data and is never auto-executed.
   - Taps on any element are reported.
7. **Lists:**
   - A shared `MermaidEngine` with a worker pool, an LRU cache and a synchronous peek.
   - Cancellable jobs.
   - Placeholder sizes.
   - Keep-last-good for streaming sources.
   - Ship recipes for MarkdownUI/Textual, mikepenz markdown and Markwon.
8. **Accessibility is a v1 feature, not a follow-up:**
   - `accTitle`/`accDescr` mapped to the container.
   - Per-node elements in rank order, with adjacency actions and rotors.
   - An outline text alternative.
   - Few or none of the competing native ports do this.
9. **Open questions and spikes:**
   - (a) Measure FFI round-trip cost for 200 labels on mid-range Android: is JNI `StaticLayout` batching under 5 ms?
   - (b) Verify Compose `graphicsLayer` scale crispness for nativeCanvas-drawn content on device.
   - (c) Measure binary size of the `text-embedded` feature, with ICU4X segmenter data trimmed.
   - (d) Decide minSdk. API 28+ simplifies dashes and shadows under hardware acceleration.
   - (e) Decide whether rich labels (markdown/HTML spans, icons, math) are v1.

---

## Sources

**Text measurement and shaping**
- merman ADR-0049, vendored font metrics (superseded): https://github.com/Latias94/merman/blob/main/docs/adr/0049-vendored-font-metrics-for-headless-parity.md
- merman ADR-0051: https://github.com/Latias94/merman/blob/main/docs/adr/0051-baseline-derived-font-metrics.md
- merman ADR-0057: https://github.com/Latias94/merman/blob/main/docs/adr/0057-headless-svg-text-bbox.md
- merman ADR-0086: https://github.com/Latias94/merman/blob/main/docs/adr/0086-deterministic-text-measurement-without-vendored-font-tables.md
- merman text-measurement ABI: https://github.com/Latias94/merman/blob/main/crates/merman-ffi/include/merman_text_measurement_abi.h
- merman Android: https://github.com/Latias94/merman/tree/main/platforms/android
- merman docs.rs: https://docs.rs/crate/merman/0.8.0-alpha.5
- mmdr (mermaid-rs-renderer): https://github.com/1jehuang/mermaid-rs-renderer
- HarfRust: https://docs.rs/crate/harfrust/0.7.1/source/README.md
- rustybuzz (archived): https://docs.rs/crate/rustybuzz/latest
- Parley: https://github.com/linebender/parley
- Linebender, November 2025: https://linebender.org/blog/tmil-23/
- NLnet Parley: https://nlnet.nl/project/Parley/
- Linebender, Q1 2026: https://linebender.org/blog/tmil-25/
- fontique backends: https://docs.rs/crate/fontique/0.9.0/source/src/backend/mod.rs
- fontique CoreText backend: https://docs.rs/crate/fontique/0.9.0/source/src/backend/coretext.rs
- cosmic-text: https://docs.rs/crate/cosmic-text/latest
- ICU4X: https://github.com/Manishearth/icu4x
- oxitext-icu size note: https://docs.rs/crate/oxitext-icu/latest/source/src/lib.rs
- Android NDK font API: https://developer.android.com/ndk/reference/group/font
- Skia SkFontMgr_android_ndk: https://skia.googlesource.com/skia/+/refs/heads/main/src/ports/SkFontMgr_android_ndk.cpp
- Apple SF font licensing discussion: https://developer.apple.com/forums/thread/733267
- Flutter SkParagraph PR: https://github.com/flutter/engine/pull/45041.diff
- Flutter Impeller text issue: https://github.com/flutter/flutter/issues/138670
- RN Fabric TextLayoutManager (mirror): https://cdn.jsdelivr.net/npm/react-native-coocaatv@0.63.5/ReactCommon/fabric/textlayoutmanager/platform/android/TextLayoutManager.cpp
- SWM, New Architecture tricky parts: https://swmansion.com/blog/react-natives-new-architecture-the-tricky-parts-3-4-c4638c65927c
- RN new-architecture discussion #121: https://github.com/reactwg/react-native-new-architecture/discussions/121
- tldraw text measurement: https://tldraw.dev/sdk-features/text-measurement
- Excalidraw textMeasurements: https://cdn.jsdelivr.net/npm/@zsviczian/excalidraw@0.18.0-88/types/element/src/textMeasurements.d.ts
- Excalidraw PR #7693 (mirror): https://gitea.maison43.duckdns.org/gilles/excalidraw/commit/7e471b55ebd45663c7708f3c2e29eebe43fe6d97
- Core Text: https://developer.apple.com/documentation/coretext
- Core Text threading (Stack Overflow mirror): https://kaweah.freedombox.rocks/kiwix/stackoverflow.com_en_all_2023-11/questions/5642721/coretext-crashes-when-run-in-multiple-threads
- PrecomputedText: https://developer.android.com/reference/android/text/PrecomputedText
- Android 14 nonlinear font scaling: https://developer.android.com/about/versions/14/features
- FontScaleConverter: https://developer.android.com/reference/android/content/res/FontScaleConverter
- Compose drawing and text: https://developer.android.com/develop/ui/compose/graphics/draw/overview

**Rendering backends and display-list formats**
- SwiftUI Canvas: https://developer.apple.com/documentation/swiftui/canvas
- GraphicsContext: https://developer.apple.com/documentation/swiftui/graphicscontext
- CAShapeLayer: https://developer.apple.com/documentation/quartzcore/cashapelayer
- CGColor and dark mode: https://www.jessesquires.com/blog/2020/03/23/implementing-dark-mode-with-cgcolor/
- Android hardware acceleration: https://developer.android.com/develop/ui/views/graphics/hardware-accel
- RenderNode: https://developer.android.com/reference/android/graphics/RenderNode
- react-native-skia bundle size: https://shopify.github.io/react-native-skia/docs/getting-started/bundle-size
- Flutter engine size (MLGO): https://flutter.googlesource.com/mirrors/flutter/+/8ff57091bca9c20c8dfdc1a5e96744d3fff671c3/docs/engine/Reduce-Flutter-engine-size-with-MLGO.md
- Impeller: https://docs.flutter.dev/perf/impeller
- Skia Graphite: https://blog.google/chromium/introducing-skia-graphite-chromes/
- tiny-skia: https://github.com/linebender/tiny-skia
- resvg: https://github.com/linebender/resvg
- usvg README: https://raw.githubusercontent.com/linebender/resvg/main/crates/usvg/README.md
- usvg Group: https://docs.rs/usvg/latest/usvg/struct.Group.html
- usvg Text: https://docs.rs/usvg/latest/usvg/struct.Text.html
- Vello: https://github.com/linebender/vello
- vello_hybrid: https://lib.rs/crates/vello_hybrid
- vello_encoding: https://docs.rs/vello_encoding/latest/vello_encoding/struct.Encoding.html
- Vello Scene: https://docs.rs/vello/latest/vello/struct.Scene.html
- kurbo BezPath: https://docs.rs/kurbo/latest/kurbo/struct.BezPath.html
- peniko: https://docs.rs/peniko/latest/peniko/
- react-native-webgpu (wgpu size hint): https://github.com/seanhenry/react-native-webgpu/releases/tag/v0.1.2
- ThorVG: https://github.com/thorvg/thorvg
- Rive runtime sizes: https://rive.app/docs/runtimes/runtime-sizes.md
- Rive renderers: https://rive.app/docs/runtimes/cpp/renderers.md
- Rive file format: https://rive.app/docs/runtimes/advanced-topic/format
- Flutter DisplayList: https://github.com/flutter/flutter/blob/master/engine/src/flutter/display_list/display_list.h
- SkPicture: https://api.skia.org/classSkPicture.html
- Lottie shapes: https://lottiefiles.github.io/lottie-docs/shapes/
- PDF 32000-1: https://opensource.adobe.com/dc-acrobat-sdk-docs/pdfstandards/PDF32000_2008.pdf
- AndroidSVG: https://bigbadaboom.github.io/androidsvg/
- VectorDrawable limits (Relay): https://developer.android.com/jetpack/compose/tooling/relay/vector-graphics
- iOS runtime SVG (Apple forums): https://developer.apple.com/forums/thread/676031
- SVG in asset catalogs: https://bjango.com/articles/svgassetcatalogs/
- vector_graphics_compiler: https://pub.dev/documentation/vector_graphics_compiler
- flutter_mermaid_native: https://github.com/rutvik110/flutter_mermaid_native

**Interaction, lists and accessibility**
- ProMotion: https://developer.apple.com/documentation/quartzcore/optimizing-iphone-and-ipad-apps-to-support-promotion-displays
- Android frame rate: https://developer.android.com/media/optimize/performance/frame-rate
- CATiledLayer: https://developer.apple.com/documentation/quartzcore/catiledlayer
- UIScrollView zooming: https://developer.apple.com/library/archive/documentation/WindowsViews/Conceptual/UIScrollView_pg/ZoomZoom/ZoomZoom.html
- ZoomingPDFViewer sample: https://developer.apple.com/library/archive/samplecode/ZoomingPDFViewer/Listings/ZoomingPDFViewerSwift_ZoomingPDFViewer_TiledPDFScrollView_swift.html
- Compose multi-touch: https://developer.android.com/develop/ui/compose/touch-input/pointer-input/multi-touch
- Compose GraphicsLayer: https://composables.com/jetpack-compose/androidx.compose.ui/ui-graphics/classes/GraphicsLayer.md
- Compose scale blur (kotlinlang): https://slack-chats.kotlinlang.org/t/18845026/i-am-using-modifier-scale-on-an-image-that-has-an-imagevecto
- Telephoto: https://saket.github.io/telephoto/zoomable
- Mozilla APZ: https://wiki.mozilla.org/Platform/GFX/APZC
- rstar: https://docs.rs/rstar/latest/rstar/
- Mermaid flowchart syntax: https://mermaid.js.org/syntax/flowchart.html
- Mermaid usage and securityLevel: https://mermaid.js.org/config/usage.html
- Mermaid accessibility: https://mermaid.js.org/config/accessibility.html
- LazyListDefaults: https://developer.android.com/reference/kotlin/androidx/compose/foundation/lazy/LazyListDefaults
- UICollectionViewDataSourcePrefetching: https://developer.apple.com/documentation/uikit/uicollectionviewdatasourceprefetching
- mikepenz markdown renderer: https://github.com/mikepenz/multiplatform-markdown-renderer
- Textual: https://github.com/gonzalezreal/textual
- Markwon images: https://noties.github.io/Markwon/docs/v4/image/
- Streamdown: https://www.assistant-ui.com/docs/guides/streamdown
- accessibilityFrameInContainerSpace: https://developer.apple.com/documentation/uikit/uiaccessibilityelement/accessibilityframeincontainerspace
- accessibilityPath: https://developer.apple.com/documentation/uikit/uiaccessibilityelement/accessibilitypath
- UIAccessibilityCustomRotor: https://developer.apple.com/documentation/uikit/uiaccessibilitycustomrotor
- accessibilityChildren: https://developer.apple.com/documentation/swiftui/view/accessibilitychildren(children:)
- AXChartDescriptor: https://developer.apple.com/documentation/accessibility/axchartdescriptor
- ExploreByTouchHelper: https://developer.android.com/reference/androidx/customview/widget/ExploreByTouchHelper
- Compose traversal: https://developer.android.com/develop/ui/compose/accessibility/traversal
- WAI complex images: https://www.w3.org/WAI/tutorials/images/complex/
- NHS Scotland flowchart alternatives: https://www.turasdesignsystem.nhs.scot/accessibility/flowchart-text-alternatives/
- Data Navigator: https://github.com/cmudig/data-navigator
- Data Navigator paper: https://arxiv.org/pdf/2308.08475

**View APIs and prior-art libraries**
- AsyncImagePhase: https://developer.apple.com/documentation/swiftui/asyncimagephase
- Coil Compose: https://coil-kt.github.io/coil/compose/
- Lottie Compose: https://raw.githubusercontent.com/airbnb/lottie/master/android-compose.md
- lottie-ios PR 2289: https://github.com/airbnb/lottie-ios/pull/2289
- Rive Apple layouts: https://rive.app/docs/runtimes/apple/layouts.md
- Rive Android: https://rive.app/docs/runtimes/android/
- Vico model producer: https://patrykandpatrick.com/vico/guide/stable/core/cartesian-charts/cartesian-chart-model-producer
- VectorGraphic: https://pub.dev/documentation/vector_graphics/latest/vector_graphics/VectorGraphic-class.html
- flutter_svg and vector_graphics: https://github.com/dnfield/flutter_svg/blob/master/vector_graphics.md
- Expo native views: https://docs.expo.dev/modules/native-view-tutorial/
- RN Skia textures: https://shopify.github.io/react-native-skia/docs/animations/textures
- SWM, "You might not need react-native-svg": https://swmansion.com/blog/you-might-not-need-react-native-svg-b5c65646d01f
- CMP Mermaid: https://github.com/swithun-liu/cmp-mermaid
- swift-mermaid: https://swiftpackageindex.com/Australware/swift-mermaid
- mermaid-rust-kmp: https://github.com/storytellerF/mermaid-rust-kmp/wiki
