# Research: Mermaid 12's neo look, the redux themes, and the cost of effects on mobile

- **Date:** 2026-11-01T19:08-08:00
- **Author:** merfolk design notes
- **Scope:** what the v12 `neo` look and the `neo*` / `redux*` themes actually do; how much gradients and shadows cost, and whether they are supported, on each merfolk renderer; the system accessibility settings that bear on theming; and what a "platform-native" look could be.
- **Source snapshot:** `mermaid-js/mermaid` `develop` @ `370c4af` (2026-10-31), `mermaid` 12.2.0. Shallow-cloned and read as data, never built or run. This is the same commit as [MI].
- **Confidence:** **(uncertain)** marks claims not confirmed against a primary source. **(est.)** marks an estimate.

## TL;DR

- **The v12 default (`redux-color` + `neo`) needs no blur and no gradient.**
  - Its shadow is an SVG `feDropShadow` with `dx=4 dy=4 stdDeviation=0 flood-opacity=0.06`: a **hard offset copy of the silhouette** at 6% black (6% white on dark themes).
  - `useGradient` is `false` in all four redux themes.
  - So the most-used look can be reproduced exactly with one extra translucent fill per shape. That is cheap on every platform and every API level.
- **The blur and the gradient belong to *other* themes paired with `look: neo`.**
  - `neo` and `neo-dark` use a CSS `drop-shadow(0 1px 2px …)` with a real 2 px blur, and a horizontal **blue `#0042eb` → red `#eb0042` gradient on node strokes**.
  - `base`, `default`, `dark`, `forest` and `neutral` also set `useGradient: true`, plus a 2 px-blur `drop-shadow`. These take effect only under `look: neo`, because every rule is scoped by `[data-look="neo"]`.
  - Gradients are **stroke** paints (borders), never fills, except mindmap and git labels and icon fills.
- **`neo` changes metrics, not only paint.**
  - About 40 shape files branch on `node.look === 'neo'` for label padding. The rect is 16×12 instead of `padding*2`×`padding`, and cylinders and cards are 24.
  - The sequence diagram uses a different actor "band" height model and adds 30 px to the viewBox. Edges are shortened by 3 px and dash arrays are recomputed for arrowhead margins.
  - The themes also change metrics. redux is 14 px `"Recursive Variable", arial` at weight 600 in places, radius 12, stroke 2. neo is 14 px arial, radius 3, stroke 2. default is 16 px trebuchet, radius 5, stroke 1.
  - So `look` and theme family are **layout inputs**. Only light↔dark *within* a pair is repaint-only. One exception: `neo`/`neo-dark` differ in `strokeWidth` (2 vs 1).
- **The redux-color colour comes from per-item palettes.**
  - There are 12 `borderColorArray`/`bkgColorArray` slots (Tailwind 400/50 hues), stamped as `data-color-id="color-N"`.
  - They apply to subgraph containers, class boxes, ER entities, composite states, requirement boxes, swimlanes, sequence actors, and use-case and agentflow kinds.
  - In flowcharts, nodes stay uniform white with a `#28253D` 2 px border. The colour lives on containers.
- **Platform cost, in short:**
  - A **hard offset shadow** is a free extra fill everywhere.
  - **Linear gradients** are cheap GPU shaders everywhere (Android `LinearGradient` has no HW gate). The exception is CoreGraphics *stroke* gradients, which need stroke-to-path plus clip, and `CAGradientLayer` + mask, which forces an offscreen pass.
  - **Blurred shadows** are expensive or gated. Android HW Canvas never supports `setMaskFilter` (blur), and supports non-text `setShadowLayer` only from API 28. Compose 1.9's `dropShadow` sidesteps this by **pre-rasterising a blurred Alpha8 bitmap once and caching it**. iOS `CALayer` shadows are cheap only with `shadowPath`. Canvas2D `shadowBlur` is "avoid whenever possible" per MDN.
- **Accessibility:**
  - Several redux-color palette borders measure 1.5–2.7:1 against their own fills (§4), below the 3:1 non-text minimum, so Increase Contrast needs real token changes.
  - iOS exposes Increase Contrast (`colorSchemeContrast`, `isDarkerSystemColorsEnabled`) and Reduce Transparency.
  - Android exposes a contrast level (`UiModeManager.getContrast()`, API 34, range −1…1) and high-contrast text (`AccessibilityManager.isHighContrastTextEnabled()`, **API 36** only). Android 14+ font scaling is nonlinear up to 200%.
  - WCAG 2.2 requires 4.5:1 for text and 3:1 for non-text graphical objects (1.4.11). Diagram borders and edges count.
- **No popular mobile app ships native Mermaid rendering that we could find.**
  - GitHub Mobile shows no rendering. Users have asked for it.
  - Obsidian mobile uses mermaid.js in a webview, and its dark mode is a common complaint. Several plugins exist only to restyle it.
  - That leaves the "native look" space open.

---

## 1. Where neo and redux live in mermaid's code

| Piece | File | What it does |
|---|---|---|
| Theme registry | `src/themes/index.js` | 11 themes: `base default dark forest neutral neo neo-dark redux redux-dark redux-color redux-dark-color` |
| Theme variables | `src/themes/theme-*.js` | Constructor sets seeds; `updateColors()` derives ~220 vars with khroma; `calculate(overrides)` = copy overrides → derive → re-apply overrides (so a user can override a *derived* var) |
| Per-diagram defaults | `src/schemas/config.schema.yaml` | `theme: redux-color`, `look: neo` for flowchart, swimlane, class, ER, requirement, sequence, state, use case, venn, agentflow; global `theme: default`, `look: classic` |
| SVG `<defs>` | `src/rendering-util/insertLookDefs.ts` | Two `feDropShadow` filters (`-drop-shadow` 4 px, `-drop-shadow-small` 2 px) and, if `useGradient`, one `<linearGradient>` |
| Look CSS | `src/styles.ts` lines 116–160 | `[data-look="neo"]` rules: `stroke: url(#svgId-gradient)` or `nodeBorder`; `filter:` the theme's `dropShadow` |
| Per-family look CSS | `diagrams/{sequence,state,er,class,mindmap,timeline,git,requirement}/styles.*` | Family-specific neo rules (below) |
| Palette gate | `diagrams/common/colorThemeGate.ts` | `COLOR_THEMES = {redux-color, redux-dark-color}`; `stampColorSlot` writes `data-color-id` |
| Metric branches | `rendering-util/rendering-elements/shapes/*.ts` (~40 files), `edges.js`, `clusters.js`, `diagrams/sequence/{svgDraw.js,sequenceRenderer.ts}` | `node.look === 'neo' ? 16 : nodePadding`-style branches |

Precedence, per `docs/config/theming.md`, highest first:

1. The diagram's frontmatter or `%%{init}%%`.
2. `mermaid.initialize()`.
3. The per-diagram-type default.
4. The global default.

Within 1 and 2, a value scoped to one family (`flowchart: {look: …}`) beats the global value.

*Discrepancy:* the same doc says the global `layout` default is `dagre`. The schema says `elk`, and [MI] reports elk. Treat the schema as authoritative.

## 2. Effects, exactly

### 2.1 Shadows

There are two different mechanisms, chosen by the theme's `dropShadow` string:

| Theme(s) | `dropShadow` value | Rendered as | Blur |
|---|---|---|---|
| `redux`, `redux-color` | `url(#drop-shadow)` → rewritten to `url(#<svgId>-drop-shadow)` | `feDropShadow dx=4 dy=4 stdDeviation=0 flood-opacity=0.06 flood-color=#000` | **none (hard)** |
| `redux-dark`, `redux-dark-color` | same | same, `flood-color=#FFFFFF` (chosen by `theme.includes('dark')`) | none |
| `neo` | `drop-shadow(0px 1px 2px rgba(0,0,0,0.25))` (CSS filter function) | CSS filter | 2 px |
| `neo-dark` | `drop-shadow(1px 2px 2px rgba(185,185,185,0.2))` | CSS filter | 2 px |
| `default`, `base`, `dark`, `neutral` | `drop-shadow(1px 2px 2px rgba(185,185,185,1))` | CSS filter, only under `look: neo` | 2 px |
| `forest` | same, alpha 0.5 | CSS filter, only under `look: neo` | 2 px |

- The small variant (`dx=dy=2`) exists in `insertLookDefs` but none of the read rules referenced it **(uncertain: grep found no consumer)**.
- **What gets a shadow:**
  - Under neo, `rect`, `polygon` and `circle` of `.node` and `.cluster`, plus `.outer-path`. Not `.neo-line` dividers, and not swimlane clusters.
  - Sequence: actors, notes, `rect` blocks, activations, database and actor-man groups (filter set as an attribute, then overridden by the CSS filter). Mindmap: whole nodes. Timeline: sections. Git: tag labels on neo-colour themes.
- **Edges never get shadows.**
- **Quirk:**
  - Sequence's `insertDropShadow` picks `flood-color` by `theme === 'redux' || theme === 'redux-color' ? black : white`. So it would be *white* for `redux-color`'s siblings and for `neo` itself.
  - For `neo` the CSS `filter:` wins over the attribute, so it isn't visible.
  - Note it for conformance: merfolk should match the *visible* result.

### 2.2 Gradients

- **One gradient per SVG.** `linearGradient gradientUnits=objectBoundingBox x1=0 y1=0 x2=100% y2=0`, two stops `gradientStart` → `gradientStop`, opacity 1. That is a **horizontal 2-stop gradient across each shape's own bbox**.
- **It is used as a `stroke`** on neo node rect/polygon/path/circle, state composites, mindmap sections (redux themes excluded), timeline sections (`neutral` excluded) and git branch labels. It is used as a `fill` only for `.icon-shape .icon`.
- **Stops by theme:**
  - `neo`/`neo-dark`: `#0042eb` → `#eb0042`.
  - `base`/`default`/`dark`/`forest`/`neutral`: `primaryBorderColor` → `secondaryBorderColor`.
- **`useGradient` is `false` for all four redux themes.** `base` turns it off automatically when the user overrides `nodeBorder` (`theme-base.js` ~l.488).
- **Classic-look fallback.** Without the gradient, the stroke is `nodeBorder`. Mermaid's own "no gradient" path is therefore *the theme's border token*, not a mean colour.
- **Zero-height paths.** An `objectBoundingBox` gradient on a path with a zero-height bbox (a straight horizontal line) does not render (SVG spec). That is presumably why class dividers get `.neo-line`, which strokes plain `nodeBorder`, when `useGradient` is off.
- **Radial gradients:** none in neo.

### 2.3 Geometry, stroke and font by theme

| Theme | font | size | radius (rounded nodes) | strokeWidth | nodeBorder | notes |
|---|---|---|---|---|---|---|
| `default` | "trebuchet ms", verdana, arial | 16px | 5 | 1 | derived | classic |
| `neo` | arial, sans-serif | 14px | 3 | 2 | `#000` | gradient on |
| `neo-dark` | arial, sans-serif | 14px | 3 | **1** | derived | gradient on |
| `redux` / `redux-color` | "Recursive Variable", arial | 14px | 12 | 2 | `#28253D` | `fontWeight 600` (git, timeline, sequence notes via `noteFontWeight`) |
| `redux-dark` / `redux-dark-color` | same | 14px | 12 | 2 | `#FFFFFF` | `mainBkg #111113`, `clusterBkg #1E1A2E` |

- **`radius`** is read only by `roundedRect.ts` (`themeVariables.radius ?? 5`). State shapes hard-code rx 3 (neo) / 5. Sequence notes use rx 6 (neo) / 3.
- **Stroke widths:**
  - Flowchart node strokes and `.edgePaths .path` use `strokeWidth`. Redux edges are therefore 2 px too.
  - ER and requirement use `strokeWidth` only under neo, else 1 px.
- **Recursive** is OFL-1.1 and is *not bundled* by mermaid. The docs recommend loading `@fontsource-variable/recursive`. Without it, browsers fall back to arial.
  - The latin `wght`-axis woff2 subset is 55.9 KB. The npm package unpacked is 1.8 MB.
  - Native platforms would need TTF/OTF, not woff2 **(uncertain: whether CoreText/Android load woff2 directly)**.

### 2.4 Metrics changed by `look: neo`

From `rendering-util/rendering-elements/shapes/*.ts`:

| Shape(s) | classic labelPadding X×Y | neo X×Y |
|---|---|---|
| `squareRect` (default `[ ]`) | `2p × p` (p = flowchart.padding, default 15 → 30×15) | **16 × 12** |
| waveRect, waveEdged, linedWaveEdged, multiWave, curvedTrapezoid, slopedRect, trapezoidalPentagon, multiRect, halfRounded, shadedProcess | `p × p` | 16 × 12 (waveRect Y 20) |
| cylinder / linedCylinder | `p × p` | 24×24 / 16×24 |
| subroutine, card | `p` | 28 × 12 / 28 × 24 |
| curlyBraces, rectLeftInvArrow | `p` | 18×12 / 21×12 (doubled) |
| triangle, flippedTriangle, trapezoid, invTrapezoid, leanLeft/Right | `p` | `2p` horizontally |
| multiRect offset | 5 | 10 |
| wave amplitude | h/8 | h/4 |
| circle | `labelRadius + padding` | `labelRadius + labelPadding` (trimmed in 12.2) |
| state rx | 5 | 3 |

- **Edges:**
  - Neo writes an inline `stroke-dasharray` computed from path length, so solid edges stop short of their markers (`0 offS len-offS-offE offE`). Dotted and dashed edges get a generated pattern. It also uses `-margin` marker variants.
  - In merfolk the core should shorten the path geometry instead. That is equivalent and easier to render.
- **Sequence:**
  - Actor height uses a "band model": `actorStackHeight(textHeight)`.
  - The viewBox gets +30 px for neo actors.
  - Message ends are inset 3 px unless the type is `SOLID_OPEN`.
  - Note rx is 6.
- **Mindmap:** section stroke width becomes `max(10 − 2(i−1), 2)` instead of `17 − 3i`.

### 2.5 Colour model in redux-color

- **Seeds:**
  - `background #fff`, `mainBkg #fff`, `primaryColor #ccc`, `nodeBorder #28253D`, `primaryTextColor #28253D`.
  - `clusterBkg #F9F9FB`, `clusterBorder #BDBCCC`, `noteBkgColor #fff5ad`, `noteBorderColor #FACC15`.
- **Derived vars** follow the usual khroma rules (`lineColor = invert(background)`, `secondaryColor = adjust(primary, h −120)`, …).
- **Palettes:**
  - `borderColorArray` = Tailwind 400s (fuchsia, teal, orange, cyan, green, violet, red, yellow, indigo, lime, sky, rose).
  - `bkgColorArray` = the matching 50s.
  - `cScale0..11` = the 300s.
  - `redux-dark-color` ships border colours but **an empty background palette**, so items are outlined, not filled.
- **Stamping:** `data-color-id="color-(i mod len)"` goes on containers and "participant" shapes. Flowchart *nodes* stay uniform: "a flowchart node is a step in a flow rather than a distinct participant".
- **Cycle order is declaration order.** Inserting an element shifts the colours after it. Use case offers `colorScheme: role` to avoid this.
- **Precedence:** `classDef`/`style` win over the palette (inline style beats the attribute rule).

## 3. Cost and support of each effect, per platform

"Cost" is the per-frame GPU or CPU work while a diagram is on screen and scrolling. "Bake" is the one-time cost when it is first drawn or re-rastered (zoom, theme change).

### 3.1 iOS (CoreGraphics, Core Animation, SwiftUI)

| Effect | API | Support | Cost notes |
|---|---|---|---|
| Hard offset shadow | extra `fillPath` with alpha colour | all | 1 extra fill; baked into the layer's backing store |
| Blurred shadow (CG) | `CGContext.setShadow(offset:blur:color:)` | all | CPU blur at draw time, baked into the backing store, so it is free while scrolling and paid again on every re-raster (zoom tiles, trait change). It does not trigger CA offscreen passes **(uncertain)** |
| Blurred shadow (CA) | `CALayer.shadow*` + **`shadowPath`** | all | Apple: "Specifying an explicit path usually improves rendering performance". Without a path, CA derives the shadow from the composited alpha every frame (offscreen pass). Omni's iPad test shows path-less shadows slow in every scenario. Needs one layer per shadowed element. |
| Linear/radial gradient fill | `CGContext.drawLinearGradient` / `drawRadialGradient` with `CGGradient` after `clip` | all | cheap, CPU, baked |
| Gradient stroke | `replacePathWithStrokedPath()` → `clip()` → `drawLinearGradient` | all | modest CPU; baked |
| Gradient via CA | `CAGradientLayer` + `mask` | all | **mask forces an offscreen pass**; avoid in lists |
| SwiftUI Canvas | `GraphicsContext.fill/stroke(_, with: .linearGradient(…))`; `addFilter(.shadow(…))` | iOS 15+ | gradients fine. The filter likely renders a transparency layer per draw **(uncertain)** |
| Continuous ("squircle") corners | `CALayer.cornerCurve = .continuous`, `UIBezierPath(roundedRect:cornerRadius:)` | iOS 13+ | free; for scene paths, generate in core |

- **Inline diagrams.** The recommended `MermaidUIView` draws once into a layer's backing store [RTV §6.2]. After that, scrolling composites a texture, and effect cost is a *bake* cost.
- **Zoom.** CATiledLayer zoom re-rasters tiles, which re-pays every blur.

### 3.2 Android (View Canvas, RenderNode, Compose)

| Effect | API | Support (HW-accelerated) | Cost notes |
|---|---|---|---|
| Hard offset shadow | extra `drawPath` with alpha `Paint` | all | 1 extra fill; replayed each frame (cheap) |
| `Paint.setShadowLayer` (non-text) | | **API 28+** (HW table) | Below 28 it is ignored on HW, which would need `LAYER_TYPE_SOFTWARE`. On 28+ it is believed to use an offscreen blur per draw **(uncertain)** |
| `BlurMaskFilter` | `Paint.setMaskFilter` | **never on HW** | Works only on a software canvas (Bitmap) |
| Elevation shadow | `RenderNode.setElevation` + `Outline` (`setPath` API 30, non-convex) | API 21+ (`RenderNode` public 29) | GPU analytic ambient+spot light; no offset/colour control (spot colour API 28); needs one RenderNode per element |
| `RenderEffect.createBlurEffect` | `RenderNode/View.setRenderEffect` | **API 31+** | Offscreen pass of the node's content; heavy per frame |
| Linear/radial gradient | `LinearGradient`/`RadialGradient` shader | all | GPU shader; cheap. Nested `ComposeShader` only from API 28 |
| Dashes on lines | `setPathEffect` | API 28+ for lines | (from [RTV §2.2]) |
| Compose `Modifier.dropShadow`/`innerShadow` | `Shadow(radius, spread, offset, color, brush, alpha)` | Compose 1.9 (BOM 2025.08), all API levels | **Implementation:** `DropShadowRenderer` draws the path into an **`ImageBitmap(Alpha8)` with `BlurMaskFilter`** (software), cached via `ShadowContext`. Per frame it is one textured draw. Offset is applied at draw time, so painters are reused |
| Compose `Brush.linearGradient` | | all | shader; cheap |

- **Key difference from iOS: replay happens every frame.** Android's HW renderer replays the display list on every frame the window draws, scrolling included, unless the view has a hardware layer. Blur-in-display-list therefore costs *per frame*.
- **The Compose pattern is the one to copy for blurred shadows on Android:** bake a blurred Alpha8 mask once per (shape, radius, spread), cache it, and blit it.
- **Hardware layers** "consume video memory". Use them only for the duration of an animation.
- **Alpha on a view** renders offscreen and "doubles the required fill-rate".

### 3.3 Compose Multiplatform (Skia via Skiko), Canvas2D, Flutter

| Platform | Gradient | Blurred shadow | Notes |
|---|---|---|---|
| CMP (iOS/desktop) | `Brush.*Gradient` → Skia shader | `Modifier.dropShadow` exists in common `ui-graphics`; on Skiko `BlurFilter` should map to an Skia blur mask filter **(uncertain)**. Skia's `SkShadowUtils` gives analytic rrect shadows | Skia supports mask-filter blur on GPU, so no API gate. Fill-rate still costs. |
| Canvas2D (web) | `createLinearGradient` / `createRadialGradient` | `shadowBlur`: MDN says "avoid the shadowBlur property whenever possible"; pre-render to an offscreen canvas instead | `ctx.filter` support varies by browser **(uncertain for Safari)** |
| Flutter | `ui.Gradient.linear/radial` shaders | `Canvas.drawShadow` (elevation-style); `MaskFilter.blur` | Impeller iOS scroll jank traced to "rrect blur + linear gradient", roughly split evenly. The gradient was fixed and the remaining cost is "in the rrect blur" (flutter#148496) |

### 3.4 Summary matrix (support / relative cost)

| Effect | iOS CG | iOS CA | Android View HW | Compose | CMP/Skia | Canvas2D | Flutter |
|---|---|---|---|---|---|---|---|
| hard offset shadow | ✓ / ~0 | ✓ / ~0 | ✓ / ~0 | ✓ / ~0 | ✓ / ~0 | ✓ / ~0 | ✓ / ~0 |
| blurred shadow | ✓ / bake | ✓ with path / low | baked sprite ✓ / low; `setShadowLayer` 28+ / med; `MaskFilter` ✗ | ✓ (baked) / low | ✓ / med | `shadowBlur` / high; sprite / low | ✓ / med–high |
| linear gradient fill | ✓ / low | ✓ (layer) / med | ✓ / low | ✓ / low | ✓ / low | ✓ / low | ✓ / low–med |
| gradient stroke | ✓ / low–med | mask / high | ✓ / low | ✓ / low | ✓ / low | ✓ / low | ✓ / low |
| radial gradient | ✓ / low | ✓ (`.radial` iOS 12+) | ✓ / low | ✓ / low | ✓ / low | ✓ / low | ✓ / low |
| inner shadow | clip + inverted shadow / med | — | baked / med | `innerShadow` ✓ | ✓ / med | clip + shadow / high | ✓ / med |

Relative cost is qualitative **(est.)**. Measure before setting budgets.

### 3.5 Overdraw and battery

- **Hard shadows.** A hard shadow under an opaque shape draws the full silhouette, but only a 4 px sliver shows. That is about one extra overdraw layer per shadowed node. For rects and rrects the core can emit just the visible L-shaped sliver, which gives zero overdraw. For general paths the full silhouette is acceptable.
- **Blur cost** scales with blurred area × kernel. Offscreen passes cost memory bandwidth and are the main battery cost **(est.)**.
- **Throttling signals:**
  - iOS `ProcessInfo.isLowPowerModeEnabled` and `thermalState`.
  - Android `PowerManager.isPowerSaveMode` and `getCurrentThermalStatus` (API 29).

## 4. Accessibility and system settings

| Setting | iOS | Android | Theming implication |
|---|---|---|---|
| Dark mode | `UITraitCollection.userInterfaceStyle`, SwiftUI `colorScheme` | `Configuration.uiMode`, `isSystemInDarkTheme()` | choose the dark member of the theme pair; repaint only |
| Increase Contrast | `UIAccessibility.isDarkerSystemColorsEnabled`; SwiftUI `colorSchemeContrast == .increased`; trait `accessibilityContrast` | `UiModeManager.getContrast()` API 34, float −1…1 (0 = default), with change listener | high-contrast token variants; drop decorative effects |
| High-contrast text | (covered by Increase Contrast) | `AccessibilityManager.isHighContrastTextEnabled()` + listener, **API 36** only. The .NET docs note "query this only if your application is doing its own rendering", which merfolk does | force text to black/white against its fill; outline text |
| Reduce Transparency | `UIAccessibility.isReduceTransparencyEnabled`; SwiftUI `accessibilityReduceTransparency` ("backgrounds should not be semi-transparent; they should be opaque") | none direct (Android 12+ has "Reduce transparency"? **(uncertain)**) | flatten alpha fills over the background; remove translucent shadows |
| Reduce Motion | `isReduceMotionEnabled` | `Settings.Global.ANIMATOR_DURATION_SCALE == 0` / `ValueAnimator.areAnimatorsEnabled()` | Mermaid `animate` edges → static; no quality crossfades |
| Font scale | Dynamic Type (`UIFontMetrics`) | Android 14+ nonlinear scaling to 200%: use `TypedValue.applyDimension`; "4sp + 20sp might not equal 24sp" | metric → relayout (cache key) |
| Dynamic colour | (tint colour only) | Material You `dynamicLight/DarkColorScheme` API 31+ | host maps scheme roles → theme seeds |

- **WCAG 2.2:**
  - 1.4.3: 4.5:1 for text (3:1 at ≥ 18.66 px bold / 24 px).
  - 1.4.6 (AAA): 7:1.
  - 1.4.11: **3:1 for graphical objects required to understand content.** Node borders against the background, edges, and arrowheads all count.
- **APCA** (WCAG 3 draft candidate, not normative): roughly Lc 75 for body text, Lc 60 for large text, and Lc 45–30 for non-text. Third-party sources disagree on the non-text floor **(uncertain)**.
- **Spot check on redux-color** (WCAG 2 relative-luminance ratios, computed):
  - `nodeBorder #28253D` on `#fff`: 14.8:1. Fine.
  - `clusterBorder #BDBCCC` on `clusterBkg #F9F9FB`: 1.78:1 (1.87:1 on white). This **fails 1.4.11** if the container outline carries meaning.
  - Palette borders on their own fills: yellow-400 on yellow-50 1.48:1, teal 1.78:1, fuchsia 2.29:1, indigo 2.67:1. All are below 3:1.
  - The hard shadow (6% black over white = `#F0F0F0`) is 1.14:1. It is decorative only, which is fine, but it must never be the only cue.
  - So "Increase Contrast" needs real token changes, not just thicker strokes.

## 5. Mobile-native look ideas

- **iOS (HIG):**
  - SF Pro Text/Display through `UIFont.preferredFont` (Dynamic Type).
  - Continuous corner curves.
  - Semantic colours: `systemBackground`, `secondarySystemBackground`/`tertiary…` for containers, `label`/`secondaryLabel`, `separator`/`opaqueSeparator` for borders, `tintColor` as accent, `systemBlue…systemTeal` as a categorical palette.
  - Depth by fill tiers rather than shadows. iOS 26 "Liquid Glass" materials are translucency-based, so they are expensive and conflict with Reduce Transparency. They are not a fit for diagram nodes.
- **Android (Material 3):**
  - Roboto / Roboto Flex (or the app's type scale).
  - Shape scale: extra-small 4, small 8, medium 12, large 16, extra-large 28 dp **(from memory; verify on m3.material.io)**.
  - Colour roles: `surface`, `surfaceContainerLow…Highest`, `primaryContainer`/`onPrimaryContainer`, `outline`/`outlineVariant`, `tertiaryContainer`.
  - Depth is primarily **tonal**: elevation levels 0/1/3/6/8/12 dp map to surface-container tones, and shadows are secondary. Dynamic colour comes from the wallpaper.
- **Popular apps:**
  - GitHub Mobile does not render Mermaid. A community request asks for it.
  - Obsidian mobile uses mermaid.js in a webview. Dark-mode readability complaints are common, and plugins ("Slick/Best/Auto Beautiful Mermaid") exist specifically to recolour diagrams from the app's CSS variables.
  - The demand signal is "follow my app's theme and dark mode", not "add more effects".
- **A "native" look maps naturally to:**
  - neo metrics;
  - M3/HIG radii;
  - tonal fills instead of shadows;
  - system font;
  - host colour roles.
  It needs **no blur and no gradient**, so it is the cheapest look to render.

## Sources

- mermaid repo @ `370c4af` (read as data): `packages/mermaid/src/themes/{index.js,theme-*.js,theme-helpers.js}`, `src/styles.ts`, `src/rendering-util/{insertLookDefs.ts,render.ts}`, `src/rendering-util/rendering-elements/{edges.js,clusters.js,edgeMarker.ts,shapes/*.ts}`, `src/diagrams/common/colorThemeGate.ts`, `src/diagrams/{flowchart,sequence,state,er,class,mindmap,timeline,git,requirement}/styles.*`, `src/diagrams/sequence/{svgDraw.js,sequenceRenderer.ts}`, `src/schemas/config.schema.yaml`, `src/docs/config/{theming.md,usage.md}`, `packages/mermaid/CHANGELOG.md` (#8148, #8147, #8191, #8192, #8088, #8079, #7526) — https://github.com/mermaid-js/mermaid
- Recursive font: https://www.npmjs.com/package/@fontsource-variable/recursive (OFL-1.1; latin wght woff2 55,860 B via jsDelivr)
- Android HW acceleration table: https://developer.android.com/develop/ui/views/graphics/hardware-accel
- Compose shadows guide: https://developer.android.com/develop/ui/compose/graphics/draw/shadows ; Compose Aug '25 (1.9) release: https://android-developers.googleblog.com/2025/08/whats-new-in-jetpack-compose-august-25-release.html ; `ShadowContext`: https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/shadow/ShadowContext
- androidx source (`androidx-main`): `compose/ui/ui-graphics/src/commonMain/kotlin/androidx/compose/ui/graphics/shadow/DropShadowPainter.kt`, `…/androidMain/…/shadow/Blur.android.kt` — https://github.com/androidx/androidx
- Apple: `CALayer.shadowPath` https://developer.apple.com/documentation/quartzcore/calayer/shadowpath ; `isReduceTransparencyEnabled` https://developer.apple.com/documentation/uikit/uiaccessibility/isreducetransparencyenabled ; `isDarkerSystemColorsEnabled` https://developer.apple.com/documentation/uikit/uiaccessibility/isdarkersystemcolorsenabled ; `colorSchemeContrast` https://developer.apple.com/documentation/swiftui/environmentvalues/colorschemecontrast ; `accessibilityReduceTransparency` https://developer.apple.com/documentation/swiftui/environmentvalues/accessibilityreducetransparency ; `CGContext.setShadow` https://developer.apple.com/documentation/coregraphics/cgcontext/setshadow(offset:blur:color:)
- Omni Group shadow performance test: https://www.omnigroup.com/blog/ipad_drop_shadow_performance_test ; WWDC11 "Understanding UIKit Rendering" notes: https://wwdcnotes.com/documentation/wwdc11-121-understanding-uikit-rendering/
- Android `UiModeManager.getContrast` (API 34): https://developer.android.com/reference/android/app/UiModeManager ; .NET binding notes: https://learn.microsoft.com/en-us/dotnet/api/android.app.uimodemanager.contrast
- Android `HighContrastTextStateChangeListener` (API 36): https://developer.android.com/reference/android/view/accessibility/AccessibilityManager.HighContrastTextStateChangeListener ; API 36 diff: https://developer.android.com/sdk/api_diff/36/changes/android.view.accessibility.AccessibilityManager
- Android 14 nonlinear font scaling: https://developer.android.com/about/versions/14/features
- MDN Optimizing canvas: https://developer.mozilla.org/en-US/docs/Web/API/Canvas_API/Tutorial/Optimizing_canvas
- Flutter Impeller blur/gradient jank: https://github.com/flutter/flutter/issues/148496
- APCA overview: https://github.com/Myndex/apca-introduction (thresholds per third-party summaries; uncertain)
- Material 3 elevation (secondary, via library docs): https://pub.dev/documentation/expressive_m3/0.2.0/expressive_m3/ExpressiveElevation-class.html ; primary: https://m3.material.io/styles/elevation , https://m3.material.io/styles/shape
- GitHub Mobile Mermaid request: https://github.com/orgs/community/discussions/210630 ; Obsidian dark-mode complaints: https://forum.obsidian.md/t/mermaid-rendering-in-dark-mode-is-virtually-unreadable/117141 ; Slick Mermaid: https://community.obsidian.md/plugins/slick-mermaid
- Prior merfolk notes: [MI] `2026-11-01-mermaid-internals.md` §5; [RTV] `2026-11-01-rendering-text-and-views.md` §2, §5
