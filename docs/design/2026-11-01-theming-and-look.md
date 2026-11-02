# Theming and look: tokens, looks, effects and graceful degradation

- Date: 2026-11-01T19:08-08:00
- Status: Proposed — awaiting owner review
- Authors: coordinator + design subagent
- Builds on: [Architecture](2026-11-01-architecture.md) §3.5 (scene), §6 (theme split), §14.3 and the owner's §15 note ("neo-first or a mobile-specific look, customizable per client, with defined graceful-degradation paths")

**Sources.** Tags as in the architecture doc, plus one new research note:

| Tag | Source |
|---|---|
| [NLE] | `docs/research/2026-11-01-neo-look-and-effects.md` (this doc's research) |
| [MI] | `docs/research/2026-11-01-mermaid-internals.md` |
| [RTV] | `docs/research/2026-11-01-rendering-text-and-views.md` |
| [ARCH] | `docs/design/2026-11-01-architecture.md` |

"(proposed)" marks a number this doc introduces, which the owner can tune. "(uncertain)" is carried over from the research.

## TL;DR

- **Most of the problem goes away once you look at the code.**
  - Mermaid 12's default, `redux-color` + `neo`, uses **no gradient and no blur**. Its shadow is a *hard* 4 px offset copy of the silhouette at 6% opacity (`feDropShadow stdDeviation=0`), and `useGradient` is false [NLE §2.1–2.2].
  - It can be reproduced exactly, on every platform and API level, with one extra translucent fill per shape.
  - Blur and gradients appear only when a source picks `theme: neo`/`neo-dark`/`base`/`default`/… together with `look: neo`.
- **Model.** What gets drawn is resolved from three axes: **theme** (tokens, a light/dark/high-contrast *family*) × **look** (`classic`, `neo`, later `handDrawn`, plus a merfolk `native` look) × **colour scheme**.
  - It then passes through a **seven-tier cascade**: merfolk defaults → host defaults → source config (frontmatter/`%%{init}%%`) → source element styles (`classDef`/`style`) → host *locks* → system adaptations → renderer effect policy.
  - Effects degrade last, inside the renderer. Degradation never changes colours or metrics.
- **Tokens come in three tiers.**
  - **Metric** tokens (font, size, padding, `look`) are layout inputs.
  - **Geometry** tokens (radius, stroke width, corner style, shadow offset) are scene-build inputs, with no relayout.
  - **Paint** tokens (colours, gradients, shadow colour/opacity, blur) are resolved at draw time.
  - Light↔dark↔high-contrast within a family must share metric and geometry tokens, so a switch is a repaint.
- **Scene additions, each capability-flagged.**
  - Paints: `Paint::LinearGradient`, `Paint::RadialGradient`.
  - Effects: `Effect::DropShadow` on a shape or group, with an explicit shadow shape.
  - Later: `Effect::InnerShadow`.
  - The core precomputes a fallback for each. Renderers declare capabilities, and each effect has a fixed **degradation ladder**:
    - shadow: blur → hard → outline → none;
    - gradient: N-stop → 2-stop → the theme's fallback token.
  - A renderer **policy** (`quality: full | balanced | fast`, plus auto rules for zoom gestures, large diagrams, low power, Reduce Transparency and Increase Contrast) picks the rung.
- **Default: "neo-lite"**, which is Mermaid 12's default with four mobile changes:
  1. the system font (SF Pro / Roboto) instead of the unbundled Recursive;
  2. a dark-mode shadow that does not glow;
  3. contrast-corrected high-contrast variants;
  4. continuous corners on iOS.
  - It is faithful to mermaid.live in geometry, palette and effects. It deviates in font metrics, as mermaid.live does itself on any browser without Recursive installed.
- **Conformance.**
  - Exact token equality against mermaid's own `themeVariables` output for the khroma port.
  - Metric tests against neo padding tables.
  - Golden images per renderer × quality rung × scheme, with a Rust reference rasterizer as the cross-renderer oracle.
  - Contrast audits for every built-in theme.
  - Perf budgets ("0 offscreen passes at `balanced`").

---

## 1. What Mermaid 12 actually does (summary of [NLE])

| | `redux-color` + `neo` (v12 default for 10 families) | `neo` + `neo` | `default` + `classic` (v11 default; still default for the other ~23 families) |
|---|---|---|---|
| Font | `"Recursive Variable", arial` 14 px (not bundled, so arial in practice) | arial 14 px | trebuchet 16 px |
| Node fill / border | white / `#28253D` 2 px | white / gradient 2 px | `#ECECFF` / `#9370DB` 1 px |
| Rounded radius | 12 | 3 | 5 |
| Shadow | **hard** 4,4 offset, 6% black (6% white on dark) | **blurred** 0,1, σ≈2, 25% black | none |
| Gradient | none | horizontal stroke `#0042eb`→`#eb0042` | none |
| Colour | 12-slot palette on containers, class/ER/state/actors | flat | flat |
| Label padding (rect) | 16 × 12 | 16 × 12 | 30 × 15 |

**`look` and theme family are metric inputs.** They feed layout, as [ARCH §6] already says. This doc refines one part of that: geometry tokens are split out so that they do not force a relayout (§3.1).

## 2. Concept model

### 2.1 Axes

```
           ┌── Theme family ──────────────┐   ┌── Look ───────────┐   ┌── Colour scheme ──────┐
resolve(   │ redux-color {light,dark,hc*} │ × │ classic | neo |   │ × │ light | dark          │
           │ default/dark, neo/neo-dark,  │   │ native | handDrawn│   │ × contrast: std | high│
           │ forest, neutral, base, host… │   └───────────────────┘   │ × reduceTransparency  │
           └──────────────────────────────┘                           └───────────────────────┘
        ) ⟶ ResolvedStyle { metric, geometry, paint }  ⟶ (renderer) EffectPolicy ⟶ pixels
```

- **Theme family.** A theme family is a named set of 2–4 *variants* that **must share metric and geometry tokens**:
  - `redux-color` = {`redux-color`, `redux-dark-color`, `redux-color-hc`, `redux-dark-color-hc`}.
  - The `-hc` variants are merfolk additions.
  - Mermaid's existing pairings are kept as families: `default`/`dark`, `neo`/`neo-dark`, `redux`/`redux-dark`.
  - `forest`, `neutral` and `base` are single-variant. merfolk derives a dark variant by running the theme's own `updateColors()` with `darkMode: true` and a dark `background` seed. Treat this as an approximation and mark it as such in the docs.
  - **Exception:** `neo-dark` has `strokeWidth: 1` against `neo`'s 2 [NLE §2.3]. merfolk normalises the family to 2 and records it as a deviation (§9 Q4).
- **Look** sets shape and effect *style*: padding tables, corner style, which elements get shadows, edge/arrow margins and dash handling. Looks are code, not tokens, but each look reads its numbers from geometry and metric tokens where Mermaid does.
  - `classic` and `neo` port Mermaid's.
  - `native` is new (§6.3).
  - `handDrawn` (RoughJS) is out of scope here. It is listed only so the axis is complete.
- **Colour scheme** picks the variant.
  - `light|dark` comes from the system or the host.
  - `contrast: high` comes from iOS Increase Contrast, Android `getContrast() ≥ 0.5` (proposed), or high-contrast text (API 36).
  - `reduceTransparency` is an adaptation flag (§2.3 tier 6), not a variant.

### 2.2 Inputs and who owns them

| Input | Owner | Examples |
|---|---|---|
| merfolk defaults | merfolk | per-family theme family + look (§7) |
| Host defaults | host app, per view or app-wide | brand theme, `look: .native`, font, `quality` |
| Source config | diagram author | frontmatter `config: {theme, look, themeVariables}`, `%%{init}%%`, family-scoped `flowchart: {look}` |
| Source element styles | diagram author | `classDef`, `class`, `style`, `linkStyle`, `@{ … }` shape data |
| Host locks | host app | "always our font", "never honour source `theme`", "max 3 palette colours" |
| System adaptations | OS | dark mode, Increase Contrast, Reduce Transparency, Reduce Motion, font scale, low power |
| Renderer capability | platform/API level | Android < 28, Canvas2D, CMP |

### 2.3 Cascade (precedence, lowest → highest)

The cascade follows Mermaid's own `calculate(overrides)` semantics: *seed overrides → derive → re-apply overrides* [NLE §1]. Host colours therefore flow through khroma derivation just as a Mermaid user's `themeVariables` do.

1. **merfolk defaults.** Per-family theme family and look. This mirrors Mermaid's per-diagram-type defaults, then the global default [NLE §1].
2. **Host defaults**, from `MermaidStyle` in the SwiftUI Environment or Compose CompositionLocal (§4). These *replace* tier 1 field by field.
3. **Source config.** A family-scoped value beats a global one within the source, as in Mermaid.
   - The named `theme` is resolved to its **family**, and the system picks the variant. `theme: dark` in light mode means "the `default` family, dark variant pinned" only if `SourcePolicy.pinScheme` is on (§9 Q2).
   - `themeVariables` are merged as **seed overrides**.
4. **Source element styles.** `classDef`/`style` become scoped literal tokens [ARCH §6], exactly as in Mermaid (they beat the palette).
5. **Host locks.** Any token, the `look`, or the font can be locked, and a lock beats tiers 3–4. `SourcePolicy` is the coarse version: `honorAll | colorsOnly | elementStylesOnly | ignore`.
6. **System adaptations**, applied to the *resolved* tokens, in this order:
   1. variant selection (scheme × contrast);
   2. Reduce Transparency (flatten alpha fills over the background; mark translucent shadows `decorative`);
   3. the optional contrast floor (§5.5), which may adjust even literal `classDef` colours if the host opts in.
7. **Renderer effect policy.** It chooses a degradation rung per effect (§5.3–5.4). It **never** changes metrics or colours. It only swaps an effect for a cheaper rung whose fallback the core already computed.

Derivation runs **once** over the merged seed set of tiers 1–5. Then the explicit overrides of *derived* tokens from tiers 2–5 are re-applied in tier order. This reproduces Mermaid exactly when tiers 2, 5 and 6 are empty.

**Cache keys.** Only tiers 1–5 can change metric or geometry tokens; tier 6 changes paint only. The exception is `contrast: high`, which may bump stroke width (geometry), so it triggers a scene rebuild, not a relayout.

- metric tokens → layout and scene cache key [ARCH §3.5];
- geometry tokens → scene key only;
- paint → neither.

## 3. Token set

### 3.1 Three tiers

| Tier | Examples | Changes trigger | In cache key |
|---|---|---|---|
| **Metric** | `fontFamily`, `fontSize`, `fontWeight`, per-family font sizes (`messageFontSize`, …), `look`, padding tables, `nodeSpacing`/`rankSpacing`, wrap width, font scale | relayout | layout + scene |
| **Geometry** | `radius`, `strokeWidth`, `cornerStyle` (`circular` \| `continuous`), shadow `dx/dy/spread`, arrow margin, dash arrays | scene rebuild from cached Positioned Layout (cheap) | scene |
| **Paint** | every colour (`mainBkg`, `nodeBorder`, `lineColor`, `cScale*`, `borderColorArray[i]`…), gradient stops, shadow colour/opacity/blur radius, opacities | repaint | none |

- **Why geometry is a separate tier.** The 12 vs 3 radius and the 2 vs 1 stroke width don't move nodes [NLE §2.3], so a whole relayout is waste. They do change the paths the core emits, such as rounded-corner cubics and shortened edges, so a pure repaint would need every renderer to rebuild geometry. The middle tier keeps renderers dumb.
- **Blur radius is paint.** It doesn't change any emitted geometry, and the ladder may drop it.

### 3.2 Names

- **Paint tokens.** These are Mermaid's `themeVariables` names (about 220), unchanged, so `themeVariables` in a source or host JSON is a pass-through [ARCH §6].
- **New merfolk tokens:** `shadowColor`, `shadowOpacity`, `shadowBlur`, `shadowDx`, `shadowDy`, `focusRing`, `selectionFill` (for tap highlight), and `hcBorderBoost` (geometry; stroke-width delta under high contrast, default +0.5 pt (proposed)).
- **Gradient tokens.** `useGradient`, `gradientStart` and `gradientStop` are kept. Add an optional `gradientStops: [{offset, color}]` and `gradientAngle` (default 0°, matching Mermaid's horizontal bbox gradient).
- **Palette arrays** stay arrays (`borderColorArray`, `bkgColorArray`, `cScale0..11`), with Mermaid's `colorIndex mod len` stamping.

### 3.3 khroma port

Port `adjust`, `darken`, `lighten`, `invert`, `isDark`, `mix`, `transparentize` and `rgba` from khroma (MIT), plus `mkBorder` from `theme-helpers.js`, as `merfolk-theme::khroma`.

- **Bit-exactness is the bar.** The HSL round-trip and rounding must match, because it is tested against mermaid's own output (§8).
- **Each theme is a Rust struct** with `seed()` and `update_colors()` mirroring the JS class 1:1. That includes known quirks, such as `quadrantPointFill`'s operator-precedence bug, where `a || isDark(x) ? lighten : darken` ignores a user value during derivation (the override is re-applied afterwards) (`theme-redux-color.js`).
- **Fixes need a flag.** Each fix is opt-in under `compat: false`.

### 3.4 Effect tokens → scene

Looks decide *which* elements get effects; tokens decide *what* they look like. The core emits effects into the scene's side tables (§5.1), each with a precomputed fallback. The renderer never re-derives colours.

## 4. Host customisation APIs

### 4.1 Swift

```swift
public struct MermaidStyle: Sendable {
    public var themeFamily: MermaidThemeFamily = .automatic   // .reduxColor, .neo, .classic, .custom(...), .system
    public var look: MermaidLook = .automatic                 // .classic, .neo, .native, .automatic (per family default)
    public var font: MermaidFont = .system                    // .system (SF Pro, Dynamic Type), .named("Inter"), .mermaidCompatible
    public var tokens: MermaidTokens = [:]                    // seed or derived overrides: [.primaryColor: .dynamic(light:, dark:)]
    public var locks: Set<MermaidTokenKey> = []
    public var sourcePolicy: MermaidSourcePolicy = .honorAll
    public var effects: MermaidEffectPolicy = .balanced       // .full, .balanced, .fast, .custom(...)
    public var contrastFloor: MermaidContrastFloor = .off     // .wcagAA, .wcagAAA, .apca(lc:)
}

MermaidView(source)
    .mermaidStyle(.init(themeFamily: .system, look: .native))
    .mermaidToken(.nodeBorder, Color.accentColor)             // convenience; accepts SwiftUI Color, resolved per trait
```

- **Plumbing.**
  - `.mermaidStyle` writes an `EnvironmentValues.mermaidStyle` key.
  - The view reads `colorScheme`, `colorSchemeContrast`, `accessibilityReduceTransparency`, `accessibilityReduceMotion` and `dynamicTypeSize` from the Environment. They are not passed by hand.
  - UIKit `MermaidUIView` has `style: MermaidStyle` and observes `traitCollectionDidChange` / `registerForTraitChanges` (iOS 17).
- **Dynamic colours.** A token may be a `UIColor` dynamic provider. The binding resolves it per variant (`resolvedColor(with:)` for light/dark × contrast) into the 2–4 variant tables *once*, so the core still sees literals [RTV §2.2 on `CGColor` being static].
- **`.system` family on iOS** maps seeds to semantic colours:

| merfolk seed / token | iOS |
|---|---|
| `background` | `.systemBackground` |
| `mainBkg` | `.secondarySystemBackground` |
| `clusterBkg` | `.tertiarySystemBackground` (or `systemGroupedBackground`) |
| `nodeBorder` | `.label` at 85% → flattened, or `.opaqueSeparator` for `native` |
| `clusterBorder` | `.separator` → flattened opaque |
| `lineColor`, `arrowheadColor` | `.secondaryLabel` → flattened |
| `primaryTextColor`, `textColor` | `.label` |
| `noteBkgColor` / `noteBorderColor` | `.systemYellow` tint 15% / `.systemYellow` |
| `borderColorArray` | `systemPink, systemTeal, systemOrange, systemCyan, systemGreen, systemPurple, systemRed, systemYellow, systemIndigo, systemMint, systemBlue, systemBrown` |
| `bkgColorArray` | same hues at 12% over `background`, flattened |
| accent (selection, focus) | `tintColor` |

"Flattened" means alpha-composited over the variant's background at resolve time. This keeps the scene opaque, which Reduce Transparency needs anyway, and avoids per-pixel blending.

### 4.2 Kotlin

```kotlin
data class MermaidStyle(
    val themeFamily: MermaidThemeFamily = MermaidThemeFamily.Automatic,
    val look: MermaidLook = MermaidLook.Automatic,
    val font: MermaidFont = MermaidFont.System,
    val tokens: MermaidTokens = MermaidTokens.Empty,
    val locks: Set<MermaidTokenKey> = emptySet(),
    val sourcePolicy: MermaidSourcePolicy = MermaidSourcePolicy.HonorAll,
    val effects: MermaidEffectPolicy = MermaidEffectPolicy.Balanced,
    val contrastFloor: MermaidContrastFloor = MermaidContrastFloor.Off,
)

val LocalMermaidStyle = compositionLocalOf { MermaidStyle() }

CompositionLocalProvider(LocalMermaidStyle provides MermaidStyle(
    themeFamily = MermaidThemeFamily.fromColorScheme(MaterialTheme.colorScheme, darkScheme = …),
    look = MermaidLook.Native,
)) { Mermaid(src) }
```

- **Plain Android View hosts.** `MermaidView.style` is set from XML attributes or code. The view reads `uiMode`, `UiModeManager.getContrast()` (API 34+, with a listener) and `AccessibilityManager.isHighContrastTextEnabled()` (API 36+, with a listener). Font scale goes through `TypedValue.applyDimension` [NLE §4].
- **`fromColorScheme`.** This works with Material You dynamic colour (API 31+) or any static M3 scheme. It needs **both** light and dark schemes to fill the family. If the host passes only one, merfolk derives the other via khroma, and the result is marked approximate.

| merfolk | Material 3 role |
|---|---|
| `background` | `surface` |
| `mainBkg` | `surfaceContainerLow` |
| `clusterBkg` | `surfaceContainer` |
| `nodeBorder` | `outline` |
| `clusterBorder` | `outlineVariant` (checked against 3:1; bumped to `outline` under high contrast) |
| `lineColor` / `arrowheadColor` | `onSurfaceVariant` |
| `textColor`, `primaryTextColor` | `onSurface` |
| `noteBkgColor` / `noteTextColor` | `tertiaryContainer` / `onTertiaryContainer` |
| `primaryColor` (seed for derivations) | `primaryContainer` |
| `borderColorArray` | 12 fixed hues **harmonised** toward `primary` (`MaterialColors.harmonize`-equivalent, ported to Rust so iOS can use it too) |
| `bkgColorArray` | tone-90 (light) / tone-30 (dark) of those hues |

### 4.3 Shared rules

- **Two kinds of input.** Both bindings accept a raw `themeVariables`-compatible JSON / `merfolk.theme` document [ARCH §6], for parity with web Mermaid, and typed builders.
- **Theme objects are values.** They are immutable and hashable, so a theme switch is a cheap repaint and two views with the same style share cache entries.
- **`MermaidFont`:**
  - `.system` measures and draws with the platform UI font at `fontSize` × Dynamic Type / font scale.
  - `.mermaidCompatible` resolves Mermaid's family list. Arial is almost never on Android, so it measures with "Liberation Sans/Arimo-like" metrics **(uncertain availability)** and exists for golden parity.
  - `.named(...)` uses a host-provided font.

## 5. Scene primitives and degradation

### 5.1 New scene entries ([ARCH §3.5] scene v0 addition)

```
paints[i] =
  | Solid { color: ColorRef }                                   // ColorRef = Token(id) | Literal(rgba)
  | LinearGradient { units: BBox|User, start: (x,y), end: (x,y),
                     stops: [(offset, ColorRef)], spread: Pad|Repeat|Reflect,
                     fallback2: [ColorRef; 2], fallbackSolid: ColorRef }
  | RadialGradient { units, center, radius, focal?, stops, spread,
                     fallback2, fallbackSolid }

effects[i] =
  | DropShadow { shape: SameAsOp | Path(path_id) | RRect{rect, radii},  // explicit = the "shadowPath"
                 dx, dy, spread,                                          // geometry (pt)
                 blur: f32,                                               // paint; sigma in pt (0 = hard)
                 color: ColorRef, opacity: f32,
                 knockout: bool,                                          // true: only draw outside the shape (opaque fills)
                 sliver: Option<path_id>,                                 // core-computed visible region for rect/rrect + hard
                 importance: Decorative | Meaningful,
                 fallbackOutline: Option<ColorRef> }                      // for rung 2
  | InnerShadow { … same fields, drawn clipped inside the shape … }      // v1, capability-flagged

ops:  FillPath{path, paint, effect?}, StrokePath{path, stroke, paint, effect?},
      PushGroup{…, effect?}   // a group effect applies to the union silhouette of the group
```

- **The core always emits an explicit shadow `shape`** whenever it knows the outline, which is always for nodes. It is the cross-platform analogue of `CALayer.shadowPath`, and the thing that makes shadows cheap everywhere [NLE §3.1].
- **`fallback*` values are computed in the core.** Renderers degrade without colour maths, and every renderer degrades to the *same* colour.
  - For gradient **strokes** on node borders, the core sets `fallbackSolid` to the theme's `nodeBorder`. That is Mermaid's own non-gradient value [NLE §2.2], not a mean.
  - For gradient **fills**, `fallbackSolid` is the offset-weighted mean of the stops in sRGB, which matches SVG's default interpolation.
  - `fallback2` is the first and last stop.
- **Group effects** (mindmap nodes, sequence actor groups) use the union silhouette. The core emits it as one path, so renderers never rasterise a group to find its alpha.

### 5.2 Renderer capability declaration

Each renderer publishes `RendererCaps` at runtime. The values can depend on the device: Android API level, Canvas2D browser, CMP target.

```rust
pub struct RendererCaps {
    pub linear_gradient: Support,         // Native | Approx2Stop | None
    pub radial_gradient: Support,
    pub gradient_stroke: Support,
    pub shadow_hard: Support,             // practically always Native
    pub shadow_blur: BlurSupport,         // Native{max_sigma} | Baked{max_sigma, cache_bytes} | None
    pub inner_shadow: Support,
    pub continuous_corners: bool,         // informational; the core emits paths anyway
    pub offscreen_free_blur: bool,        // true if blur does not imply a per-frame offscreen pass
}
```

| Renderer | linear / radial / stroke | shadow_blur | inner_shadow |
|---|---|---|---|
| iOS CoreGraphics player | Native (clip + `drawLinearGradient`; stroke via `replacePathWithStrokedPath`) | Native (`setShadow`, baked into backing store) | Native (clip + inverted-path shadow) |
| Android Canvas player, API ≥ 28 | Native (`LinearGradient`/`RadialGradient`) | **Baked** (Alpha8 bitmap + `BlurMaskFilter` on a software canvas, cached, then drawn as an image tinted with `SRC_IN`), the Compose 1.9 technique [NLE §3.2] | Baked |
| Android Canvas player, API 24–27 | Native | Baked (same; `setShadowLayer` is not used anywhere) | Baked |
| Compose player | Native (`Brush`) | Baked (same cache), or `Modifier.dropShadow`'s `ShadowContext` when a per-node composable is used | Baked |
| CMP / Skia | Native | Native (Skia mask-filter blur) **(uncertain until measured)** | Native |
| Canvas2D (TS) | Native | Baked (offscreen canvas sprite). Never `shadowBlur` per frame | Baked |
| Flutter | Native (`ui.Gradient`) | Native (`MaskFilter.blur`); rrect fast path | Native |
| SVG export | Native (`<linearGradient>`) | Native (`feDropShadow`, Mermaid-identical) | Native |

- **Baked-shadow cache.**
  - Key: `(shape hash, sigma, spread, device scale bucket)`.
  - Rrects bake **one nine-patch** per (radii, sigma) and stretch it, so a flowchart of N same-radius nodes bakes about one sprite.
  - Paths bake per path.
  - Budget: 4 MB per process (proposed); LRU.

### 5.3 Degradation ladders

The renderer starts at the policy's target rung (§5.4) and steps *down* if the effect is unsupported or over budget. It never steps up past the target.

**Drop shadow**

| Rung | Rendering | When |
|---|---|---|
| S0 blurred | full `blur`, offset, colour | `full`, or `balanced` if `offscreen_free_blur` or baked |
| S1 hard | silhouette (or `sliver`) filled at `(dx,dy)` with colour×opacity | blur unsupported/over budget; `balanced` without cheap blur. For redux themes **S1 = S0** (blur 0), so they are always faithful |
| S2 outline | 1 px (hairline × scale) stroke in `fallbackOutline` (shadow colour composited over the background, ≥ 3:1 if `Meaningful`) on the shadowed sides only | `fast`; Reduce Transparency |
| S3 none | nothing | `fast` with `Decorative`; very large diagrams; Increase Contrast |

**Gradient (fill or stroke)**

| Rung | Rendering | When |
|---|---|---|
| G0 native | all stops | `Native` |
| G1 two-stop | `fallback2` | `Approx2Stop` renderers; `balanced` with > 4 stops (proposed) |
| G2 solid | `fallbackSolid` (strokes: `nodeBorder`) | `None`; `fast`; Increase Contrast (always, since gradients make borders harder to read) |

Radial gradients without native support go G0 → G2. Faking radial with linear looks wrong.

**Inner shadow:** I0 native/baked → I1 1 px inner stroke in a darkened fill (khroma `darken(fill, 8)`) → I2 none.

### 5.4 Renderer policy

```
MermaidEffectPolicy {
  quality: Full | Balanced | Fast,               // default Balanced
  auto: {
    duringZoomGesture: Fast,                     // pinch / programmatic zoom animation; restore on end (no fade if Reduce Motion)
    duringFling: None,                           // don't downgrade on list scroll — see below
    largeDiagram: { shadowedElements > 300 → shadows S1, > 1500 → S3 } (proposed),
    lowPower: Balanced→Fast,                     // iOS isLowPowerModeEnabled; Android isPowerSaveMode; thermal ≥ serious
    reduceTransparency: shadows ≤ S2, alpha fills flattened (tier 6),
    increaseContrast: gradients G2, shadows S3, strokes + hcBorderBoost,
  }
}
```

- **No downgrade on list scroll by default.** Swapping effects mid-scroll pops visibly, and with merfolk's draw model it buys nothing:
  - iOS bakes the diagram into a backing store, so scrolling only composites a texture.
  - Android replays the display list, but baked shadows make a blurred shadow cost one image draw.
  - "Downgrade while scrolling" is offered (`duringFling: Fast`) only for hosts with exotic custom renderers.
- **Zoom is different.** Re-rasterising tiles at each scale re-pays blur on iOS, and gesture frames are where hitches show.
- **Budget check.** Each player counts offscreen passes and blur area per frame in debug builds. The target for `balanced` is **zero offscreen passes** (proposed).
- **Policy is per view.** It is part of `MermaidStyle.effects` and never enters the cache key.

### 5.5 Accessibility and system settings

- **Increase Contrast / high contrast.**
  - Switch to the family's `-hc` variant. Its tokens are tuned so that all text is ≥ 7:1, borders and edges are ≥ 4.5:1 against both the fill and the background, and palette borders are ≥ 3:1 against their fills.
  - Today's redux-color palette borders measure 1.5–2.7:1 against their own fills [NLE §4], so this needs new values, not a thicker stroke.
  - Add `hcBorderBoost` (geometry). Gradients go to G2 and shadows to S3.
- **Reduce Transparency.**
  - Flatten every alpha fill (pie 0.7, venn 0.1, gantt section 20% bands, palette tints) over its *actual* backdrop. The core knows the backdrop for containers; otherwise it uses the diagram background.
  - Shadows drop to ≤ S2.
- **Reduce Motion.** Mermaid `animate`/`animation` edges render static (a solid or dashed pattern, no `dashoffset` animation). Zoom-to-fit and quality transitions don't animate.
- **Dark mode.**
  - A variant switch, so it is a repaint.
  - **Deviation:** Mermaid's 6% *white* hard shadow on dark themes reads as a glow or misregistration on OLED. neo-lite uses `shadowColor` black at 24% (proposed) in dark variants. If that fails visual review, S3 is the alternative (§9 Q5).
- **Font scale.** This is a metric input [ARCH §3.5, RTV §4]. Android uses `TypedValue.applyDimension` for nonlinear scales. Padding is *not* scaled with font (Android guidance: "don't use sp for padding").
- **Contrast floor** (opt-in, `MermaidStyle.contrastFloor`).
  - After tier 6, the core audits every text/fill and border/background pair against WCAG 2.2 (4.5:1 text, 3:1 non-text) or an APCA Lc target.
  - It nudges the *foreground* L* in OKLCH until the pair passes, or picks black/white text.
  - This also covers literal `classDef` colours in dark mode [ARCH §14.6].
  - Off by default, because it changes author-chosen colours.
  - `contrast_audit(scene)` is always available for tooling and tests.

## 6. Looks

### 6.1 `classic`

Port Mermaid's: classic padding, no shadows or gradients (selectors are neo-scoped [NLE §2.1]).

### 6.2 `neo`

- **Port Mermaid's metric branches as data.** A per-shape padding table [NLE §2.4] and the sequence band model.
- **Edge margins become geometry.** The core shortens the path at the marker instead of emitting Mermaid's dasharray trick.
- **Shadows** go on the same element classes as Mermaid. Effect parameters come from the theme's shadow tokens:
  - redux themes: `dx=dy=4, blur 0, 6%`;
  - neo themes: `dx=0, dy=1, blur 2, 25%`;
  - classic-family themes: `dx=1, dy=2, blur 2, rgba(185,185,185,…)`.
- **Gradients:** node borders use `Paint::LinearGradient{units: BBox, 0°}` when `useGradient`. Fallback is `nodeBorder`.

### 6.3 `native` (new, merfolk-only)

This is the "even more mobile-specific" option. It uses neo metrics, so its layouts equal neo's and switching `neo` ↔ `native` costs a scene rebuild only. That works if `native` keeps neo's font metrics; when the system font differs from the theme font, it is a relayout anyway.

| | iOS | Android |
|---|---|---|
| Font | SF Pro Text, Dynamic Type `.subheadline` (15 pt) for labels (proposed) | Roboto / Roboto Flex, M3 `bodyMedium` (14 sp) |
| Node shape | continuous corners, radius 10 (proposed) | M3 shape "medium" 12 dp |
| Containers | radius 14, `secondarySystemBackground`-tier fill, no border unless Increase Contrast | `surfaceContainer` fill, `outlineVariant` border |
| Depth | **fill tiers, no shadow** (HIG) | **tonal elevation, no shadow** (M3 surface containers) |
| Strokes | 1 pt `opaqueSeparator`; edges 1.5 pt `secondaryLabel` | 1 dp `outline`; edges 1.5 dp `onSurfaceVariant` |
| Accent | `tintColor` on selection/focus | `primary` |
| Palette | system hues (§4.1) | harmonised hues (§4.2) |

- **Zero effects.** `native` needs no blur and no gradient, so every quality rung renders it identically. It is the cheapest and the most dark-mode-robust look.
- **Platform-specific defaults on purpose.** An iOS and an Android app rendering the same source will differ in font and corners. Hosts wanting cross-platform identity pick `neo`.

## 7. Defaults: what merfolk renders out of the box

**Recommendation: "neo-lite" for the ten families Mermaid 12 defaults to `redux-color` + `neo`.** That is family `redux-color` (light/dark/hc) with look `neo`, plus four changes:

1. **Font.** `MermaidFont.system` (SF Pro / Roboto) at 14 pt/sp, weight regular, and 600 where redux uses 600.
   - The alternative is bundling Recursive (OFL-1.1; ~56 KB latin `wght` woff2, more as TTF (est.)). It would match mermaid.live only where the browser also loads Recursive, which mermaid does not do by default [NLE §2.3].
   - Offer `.mermaidCompatible` and a downloadable Recursive font pack.
2. **Dark-mode shadow:** black 24% instead of white 6% (§5.5).
3. **`-hc` variants** with contrast-corrected palette borders (§5.5).
4. **iOS: continuous corners** at the same radius. The silhouette deviates by < 1 px at r=12 (est.).

**Other families** (pie, gantt, mindmap, timeline, git, …) keep Mermaid's per-family default, `default` + `classic`, with the same font change. Unifying everything under neo-lite is §9 Q1.

**Why neo-lite and not neo-faithful or `native`:**

- **Cost is already settled.** Faithful neo for the default themes is S1 plus no gradients, which is cheap everywhere [TL;DR]. So cost doesn't decide between faithful and lite. Fidelity and mobile ergonomics do.
- **Fidelity.** Every geometry, palette and effect value matches mermaid.live. Authors who tuned diagrams there, and LLM-generated diagrams seen in GitHub/web previews, look the same, modulo font.
- **The four changes target known mobile failures:**
  - unbundled-font metric drift (1);
  - OLED dark mode (2);
  - accessibility (3);
  - platform feel at no layout cost (4).
- **Against `native` as the default.** It reads as "app UI" rather than "diagram". It also makes merfolk's output diverge per platform, which hurts the "same diagram everywhere" story and makes golden tests double. It is one line for a host to opt into.
- **Against neo-faithful as the default.** It needs Recursive bundled and keeps the dark-mode glow. It is available as `MermaidStyle.mermaidFaithful` (family `redux-color`, look `neo`, font `.mermaidCompatible`, all deviations off) for parity testing.

`quality` defaults to `balanced`. With the default themes it renders identically to `full`.

## 8. Conformance

1. **Token equality (khroma port).**
   - The oracle recorder [ARCH §9.1] dumps `getThemeVariables(overrides)` for all 11 themes. Inputs: no overrides, a fuzzed set of seed overrides, and derived overrides.
   - merfolk's `resolve()` must produce **identical strings** after colour normalisation (`#rrggbb[aa]`).
   - This test is cheap and decisive. It runs in Rust CI.
2. **Metric tests.**
   - Node sizes under `look: neo` versus the padding tables, using the deterministic measurer [RTV §1].
   - Sequence band heights.
   - Edge shortening versus the dasharray-implied visible length. Tolerance 0.5 px (proposed).
3. **Scene tests.** Snapshot the scene JSON per (fixture × look × family) to show the right effects and paints are emitted, with fallbacks. This is renderer-independent.
4. **Reference rasterizer.**
   - A Rust `merfolk-raster` (tiny-skia; dev-only; no text, or text via the deterministic font) renders scene JSON at every rung.
   - It is the cross-renderer oracle. Native renderers are compared to it, not to each other.
5. **Golden images per renderer.**
   - Matrix: {iOS CG, Android Canvas, Compose, later CMP/TS/Flutter} × {S0/G0, S1/G1, S2/G2, S3} forced via a test-only `RendererCaps` override × {light, dark, hc} × {neo, classic, native} over a ~60-fixture "look corpus".
   - Pixel diff thresholds follow [ARCH §9.2].
   - **Android must run on real emulators** at API 24, 28, 31 and 35, because the HW gates are the point. Paparazzi/layoutlib renders in software and would hide them. Use Roborazzi or on-device screenshot tests **(uncertain: tool choice)**.
   - iOS uses swift-snapshot-testing at @2x and @3x.
6. **Mermaid visual parity** (informational, not gating). Compare mermaid.live SVG rasterised by resvg with the reference rasterizer for neo-faithful, using perceptual diff (SSIM) and per-node colour sampling. Font differences make pixel equality impossible.
7. **Accessibility audits.**
   - `contrast_audit` over every built-in family × variant × fixture. CI fails if any `-hc` variant pair is below its target.
   - Standard variants report but don't fail, since they are Mermaid-faithful.
8. **Performance budgets.**
   - Scrolling-list benchmark (50 mixed diagrams): XCTest `XCTOSSignpostMetric.scrollingAndDecelerationMetric` hitch ratio, and Android Macrobenchmark `FrameTimingMetric`.
   - Targets: 0 offscreen passes at `balanced` (Instruments "Color Offscreen-Rendered"; Android GPU overdraw ≤ 2× over diagram area) (proposed).
   - Baked-shadow cache hit rate ≥ 95% after first frame (proposed).

## 9. Open questions for the owner

1. **Unify families under neo-lite?** Mermaid 12 still renders ~23 families with `default` + `classic`. Should merfolk default *all* families to `redux-color` + `neo` for a consistent mobile look (a deliberate deviation), or mirror Mermaid per family?
2. **Source `theme:` vs system dark mode.** When a source says `theme: dark` (or `forest`) and the device is in light mode, should merfolk:
   - (a) honour it literally, as Mermaid does;
   - (b) map it to its family and follow the system scheme (proposed default);
   - (c) let the host decide via `SourcePolicy`?
   This matters for chat apps rendering LLM output, where `theme: dark` is common.
3. **Is `native` worth building in M-early,** or should it wait until hosts ask? It's cheap to render but adds a golden-test axis per platform.
4. **The `neo-dark` stroke width** (1 vs `neo`'s 2). Normalise the family to 2 (proposed, a deviation), or keep Mermaid's value and accept that neo↔neo-dark is a scene rebuild rather than a repaint?
5. **Dark-mode shadow deviation.** Black 24% (proposed), none, or Mermaid's white 6%?
6. **Bundle Recursive?** A ~56 KB+ font for parity with mermaid.live sites that load it, versus the system font.
7. **Contrast floor default.** Keep it off (faithful to author colours) or turn it on in `-hc` variants only (proposed)?
8. **Palette stability.** Mermaid assigns palette slots by declaration order, so editing a diagram reshuffles colours. That is visible in streamed LLM output as a fence grows. Should merfolk offer a stable "hash of node id → slot" mode, a deviation that is off by default?
9. **Android `getContrast()` threshold** for switching to `-hc`: 0.5 (proposed) or only 1.0?
10. **InnerShadow in scene v0 or v1?** Nothing in Mermaid 12 uses it. Proposal: reserve the tag in v0 and implement it in v1.

## 10. History

- 2026-11-01T19:08-08:00 — Proposed.
