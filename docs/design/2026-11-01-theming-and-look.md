# Theming and look

> **Rewritten 2026-11-16 to the v1 scope.** The owner cut theming v1 to one look, light and dark, solid colours and Mermaid 12's hard offset shadow (scope decisions, 2026-11-15), and chose separate Kotlin and Swift implementations with no Rust core (2026-11-16). The body is the v1 design; the rest of the 2026-11-01 proposal is summarised in the appendix "After v1".

- Date: 2026-11-01T19:08-08:00 (first proposal); rewritten 2026-11-16T00:59-08:00
- Status: Proposed. The scope follows the owner's accepted decisions; the details still need owner review.
- Authors: the merfolk maintainers
- Decided elsewhere: [owner scope decisions](../decisions/0008-owner-scope-decisions-2026-11-15.md) (item 3, minimal theming), [two native implementations](../decisions/0009-two-native-implementations.md), and the [design review](../archive/design/2026-11-10-design-review.md) §3.6 (a), §4 and §5, which found this doc's tiers and precedence at odds with the architecture doc.

**Sources.** [NLE] `docs/research/2026-11-01-neo-look-and-effects.md` (Mermaid 12's neo look and the cost of effects); [RTV] `docs/research/2026-11-01-rendering-text-and-views.md`; [ARCH] `docs/archive/design/2026-11-01-architecture.md`. "(proposed)" marks a number this doc introduces; "(uncertain)" is carried over from the research.

**Terms.** A *token* is one named style value, such as `nodeBorder` or `fontSize`; merfolk uses Mermaid's `themeVariables` names. A *look* is the shape style: padding, corner radius, which elements get a shadow. The *scene* is the draw list handed to the platform drawing code, the *player*. *khroma* is the small MIT colour library Mermaid uses to derive about 220 colours from a few seeds.

## TL;DR

- **One look, "neo-lite":** Mermaid 12's default (`redux-color` palette, `neo` look) with the system font, a dark-mode shadow that does not glow, and continuous corners on iOS. Every diagram family uses it.
- **Light and dark only.** They share every size, so switching is a repaint.
- **Solid colours and one hard shadow**, drawn as an extra translucent fill under each shape. No gradients, blur or capability checks.
- **Three token tiers:** metric tokens cause a relayout, geometry tokens (including dash patterns) a scene rebuild, colours a repaint.
- **One precedence order:** merfolk default → host style → source `themeVariables` → source element styles. A host can switch off the source `themeVariables` level.
- **Resolved in-process** in Kotlin and in Swift, each with an exact khroma port checked against recorded Mermaid output.
- **Accessibility, cheap part only:** Increase Contrast picks a strong-border palette; font scale is a layout input.
- **Tests:** token equality, size tests, and golden images for one renderer per platform × light and dark × about 60 fixtures.

## 1. What Mermaid 12 does

From Mermaid 12.2.0's source [NLE].

- **Defaults.** Ten families (flowchart, swimlane, class, ER, requirement, sequence, state, use case, venn, agentflow) default to theme `redux-color` with look `neo`. The other ~23 default to `default` with `classic`.
- **No blur, no gradient in the default.** The `redux` shadow is `feDropShadow dx=4 dy=4 stdDeviation=0 flood-opacity=0.06`: a copy of the outline moved 4 px right and down, black on light themes, white on dark. `useGradient` is false in all four `redux` themes. Blur and gradients appear only with other themes (`neo`, `default`, `forest`, …) plus `look: neo`.
- **What gets a shadow** under `neo`: node and cluster shapes, sequence actors, notes, blocks and activations, mindmap nodes, timeline sections. Never edges, divider lines or swimlane clusters. Sequence diagrams pick the shadow colour by theme name, wrongly for some themes, but the CSS filter wins; merfolk matches what is visible.
- **`redux` sizes:** 14 px `"Recursive Variable", arial` (not bundled, so usually arial), weight 600 in places, rounded-node radius 12, stroke width 2 for nodes and edges. Light: node `#fff` / `#28253D`, cluster `#F9F9FB` / `#BDBCCC`. Dark (`redux-dark-color`): node `#111113` / `#FFFFFF`, cluster fill `#1E1A2E`.
- **`neo` changes sizes, not only colours.** About 40 shape files branch on `look === 'neo'`: a rect is padded 16 × 12 instead of 30 × 15, a cylinder 24 × 24, a card 28 × 24. Sequence actors use a "band" height model and the view is 30 px taller. Edges stop short of their arrowheads through a computed `stroke-dasharray`; merfolk shortens the path instead.
- **The 12-colour palette.** `borderColorArray` holds Tailwind 400 hues, `bkgColorArray` the 50s. Colours go to containers and participants (subgraphs, class boxes, ER entities, composite states, sequence actors, …); flowchart nodes stay white with a `#28253D` border. Slots follow declaration order, `index mod 12`. The dark palette has no fills, so items are outlined.
- **`classDef` and `style` beat the palette**, and their literal colours do not adapt to dark mode [RTV §5.2].
- **Precedence**, highest first: frontmatter or `%%{init}%%`, then `mermaid.initialize()`, then the per-family default, then the global default. A value scoped to one family beats a global one.
- **Derivation.** `calculate(overrides)` copies overrides into the seeds, derives the rest with khroma, then re-applies the overrides, so users can override derived values too.

## 2. The v1 look: neo-lite

neo-lite is Mermaid 12's default: `redux-color` in light mode, `redux-dark-color` in dark mode, `neo` padding tables and sequence band model, radius 12, stroke 2, shadow offset 4,4. It changes four things:

1. **System font:** SF Pro or Roboto, 14 pt/sp, weight 600 where `redux` uses 600. mermaid.live itself usually falls back to arial, so only font metrics differ.
2. **Dark-mode shadow: black at 24% (proposed)** instead of white at 6%, which reads as a glow on OLED screens.
3. **Continuous corners on iOS** at the same radius; the outline moves under 1 px (est.). Android keeps circular corners.
4. **Every family uses it**, including the ~23 that Mermaid draws `classic`. A deliberate deviation that follows from having one look.

Source `theme:`, `look:` and `darkMode` are ignored with an info diagnostic; the scheme comes from the system or the host.

**Why.** Faithful `neo` is already cheap, so cost does not decide. neo-lite keeps mermaid.live's palette and geometry, so diagrams tuned there, or previewed on GitHub, look the same apart from the font.

## 3. Token tiers

Each token has one tier. The tier says which stage a change re-enters (design review, figure 4); earlier stages come from cache.

| Tier | Tokens and inputs | A change re-runs |
|---|---|---|
| **Metric** | font family, size, weight; per-family font sizes; font scale; padding tables; node and rank spacing; wrap width; `font-size`/`font-weight` in `classDef`/`style` | layout, scene, paint |
| **Geometry** | `radius`; `strokeWidth` and `stroke-width`; corner style; shadow offset; arrowhead margins; **dash patterns** (dotted and thick edges, `stroke-dasharray`) | scene from cached layout, paint |
| **Paint** | every colour, including palette slots and `classDef` `fill`/`stroke`/`color`; `shadowColor`; `opacity`; colour scheme; contrast setting | paint only |

- **Dash is geometry.** The architecture doc §6 and the pipeline-and-formats decision (decision record 0004) call it paint, and should follow this table. The pattern is laid along the shortened edge and aligned to the arrowhead margins, so the scene builder computes it; it never moves a node.
- **Geometry is its own tier** because radius, stroke and offsets change scene paths but not node positions. A relayout would be waste; a repaint would make every player rebuild paths.
- **Light and dark share all metric and geometry values**, host overrides are colours only, and source values apply to both schemes. So a scheme switch is always a repaint.

**Scene colours.** A paint is `solid(ColorRef)`, with `ColorRef` = `token(name)` or `literal(rgba)`. Theme colours stay tokens, looked up when drawing, so scheme and contrast changes need no rebuild; palette slots are indexed tokens such as `borderColorArray[3]`. `classDef fill:#f96` becomes a literal on that element. This settles the clash between the architecture doc's "tokens, not colours" and literal colours. The scene is internal to each implementation, so gradient paints can be added later without migration.

**merfolk-only tokens:** `shadowColor` (colour with alpha; light black 6%, dark black 24%) and `shadowOffset` (geometry, 4,4). All others are Mermaid names, so a Mermaid `themeVariables` map passes through unchanged.

## 4. Precedence

One order, lowest to highest:

1. **merfolk default:** the neo-lite palette and sizes.
2. **Host style:** colours and font from `MermaidStyle` (§8).
3. **Source config:** `themeVariables` in frontmatter `config:` or `%%{init}%%`. A family-scoped value beats a global one.
4. **Source element styles:** `classDef` with `class`, `style`, `linkStyle`, on single elements.

- **Host below source, as in Mermaid**, where `mermaid.initialize()` loses to the diagram's config. An author who sets colours expects to see them.
- **A host that must win sets `sourceTheme = .ignore`**, which drops level 3. Per-token locks are after v1.
- **Level 4 always applies**, because element styles usually carry meaning. Their literals have one value for both schemes, so `fill:#fff` stays white in dark mode.
- **Scheme and contrast are not levels.** The scheme picks which value each level supplies; the contrast rule (§6) runs last, on theme tokens only.

**Derivation**, as in Mermaid: merge the seeds from levels 1–3; run the current scheme's derivation once; re-apply explicit overrides of derived tokens, level 2 then 3; apply level 4 per element when building the scene. With no host style this equals Mermaid's output, which the token tests check.

## 5. Resolution and the hard shadow

**In-process, in each language.** The Kotlin core (no Android dependencies) and the Swift package each hold:

- **a khroma port:** `adjust`, `darken`, `lighten`, `invert`, `isDark`, `mix`, `transparentize`, `rgba`, plus `mkBorder` from `theme-helpers.js`. Output must be bit-exact, including the HSL round trip and rounding;
- **ports of `theme-redux-color.js` and `theme-redux-dark-color.js`**, one to one, bugs included (for example, operator precedence in `quadrantPointFill` ignores a user value during derivation; the re-applied override fixes it). Fixes are opt-in under `compat: false`;
- **a resolver:** `resolve(hostStyle, sourceConfig, scheme, contrast) → ResolvedTheme`, an immutable, hashable value holding every token's colour plus the metric and geometry values. Views with equal inputs share one cached result.

The view converts platform colours (a dynamic `UIColor`, SwiftUI or Compose `Color`) to one sRGB value per scheme before calling the resolver; `CGColor` is static, so iOS must re-resolve per trait anyway [RTV §2.2].

**The hard shadow is an ordinary fill.** For each element Mermaid shadows, the scene builder emits, just before the element's own fill, a `fillPath` of its outline moved by `shadowOffset` and painted with `token(shadowColor)`. No filter, blur or offscreen pass, so it draws the same on every OS version. Multi-part shapes (a cylinder and its lid, a sequence actor figure) get one covering outline, so overlaps don't darken. Turning the shadow off sets `shadowColor` to transparent; players skip zero-alpha fills, so it is a repaint.

## 6. Accessibility and system settings

- **Dark mode** follows the system unless the host pins `colorScheme`. Repaint.
- **Increase Contrast** (iOS `colorSchemeContrast == .increased`; Android `UiModeManager.getContrast() ≥ 0.5`, API 34+, range −1 to 1, threshold proposed) switches to a strong-border palette: `clusterBorder` and all 12 palette borders take the resolved `nodeBorder`, fills keep their hues, and the shadow turns off. Element-style literals are untouched. Reason: palette borders measure 1.5–2.7:1 against their fills and the cluster border 1.78:1, below WCAG 2.2's 3:1 for non-text graphics; `nodeBorder` is 14.8:1 on white [NLE §4]. No new colour values needed.
- **Reduce Transparency** (iOS) turns the shadow off. Android has no direct equivalent **(uncertain)**.
- **Font scale** is metric, so a relayout. Android uses `TypedValue.applyDimension` because Android 14+ scales nonlinearly up to 200%. Padding does not scale with the font.
- **Reduce Motion:** v1 draws no animation; Mermaid's animated edges are static.

## 7. Tests

- **Token equality.** The oracle recorder [ARCH §9.1] dumps Mermaid's `getThemeVariables(overrides)` for both `redux` colour themes, with no overrides, fuzzed seed overrides and derived overrides. Both resolvers must produce identical `#rrggbb[aa]` strings. The dumps live in the shared conformance corpus.
- **Size tests.** Node sizes against the neo padding tables, sequence band heights and edge shortening, under the deterministic test text measurer. Tolerance 0.5 px (proposed).
- **Scene tests.** With the deterministic measurer and circular corners, Kotlin and Swift must emit the same scene per fixture, shadows and token references included. This catches drift between the two implementations without images.
- **Golden images:** one renderer per platform (the CoreGraphics player on iOS with swift-snapshot-testing at @3x; the Canvas player on Android with Roborazzi or an on-device test **(uncertain: tool choice)**) × light and dark × about 60 shared fixtures covering every shape, palette-coloured clusters, `classDef` literals, dotted and thick edges, long labels and a large font scale. Plus about 5 with Increase Contrast (proposed). Roughly 125 images per platform. Fonts differ by platform, so images are compared within a platform only; thresholds follow [ARCH §9.2]. Nothing in v1 depends on the GPU or API level, so one Android API level suffices.

## 8. Host style API

The host sets a style value. The view reads the scheme, contrast, transparency and font scale itself.

```swift
public struct MermaidStyle: Sendable, Hashable {
    public var font: MermaidFont = .system                  // .system, .named("Inter")
    public var colorScheme: MermaidColorScheme = .automatic // .automatic, .light, .dark
    public var colors: [MermaidToken: MermaidColor] = [:]   // precedence level 2
    public var sourceTheme: MermaidSourceTheme = .honor     // .honor, .ignore (drops level 3)
}
public struct MermaidToken: Hashable, Sendable, RawRepresentable { // any themeVariables name
    public static let mainBkg, nodeBorder, lineColor /* … */: MermaidToken
    public static func borderColor(slot: Int) -> MermaidToken
}
public struct MermaidColor: Hashable, Sendable {
    public init(_ color: Color)                 // dynamic colours resolved per scheme
    public init(light: Color, dark: Color)
}

MermaidView(source).mermaidStyle(MermaidStyle(colors: [.nodeBorder: MermaidColor(.accentColor)]))
```

```kotlin
data class MermaidStyle(
    val font: MermaidFont = MermaidFont.System,                          // System, Named("Inter")
    val colorScheme: MermaidColorScheme = MermaidColorScheme.Automatic,  // Automatic, Light, Dark
    val colors: Map<MermaidToken, MermaidColor> = emptyMap(),            // precedence level 2
    val sourceTheme: MermaidSourceTheme = MermaidSourceTheme.Honor,      // Honor, Ignore
)
@JvmInline value class MermaidToken(val name: String)   // NodeBorder, borderColor(slot), any name
data class MermaidColor(val light: Int, val dark: Int)  // ARGB; Compose helper takes Color

val LocalMermaidStyle = staticCompositionLocalOf { MermaidStyle() }
CompositionLocalProvider(LocalMermaidStyle provides MermaidStyle(
    colors = mapOf(MermaidToken.NodeBorder to MermaidColor(brand, brandDark)),
)) { Mermaid(source) }
```

- iOS: `.mermaidStyle` sets a SwiftUI Environment value; the view reads `colorScheme`, `colorSchemeContrast`, `accessibilityReduceTransparency` and `dynamicTypeSize`. UIKit `MermaidUIView` has `var style` and re-resolves on trait changes.
- Android: plain Views set `MermaidView.style`; the view reads `uiMode`, `UiModeManager.getContrast()` with its listener (API 34+) and the font scale.

## 9. Open questions for the owner

1. **Dark-mode shadow:** black at 24% (proposed), none, or Mermaid's white at 6%?
2. **Host below source:** is Mermaid's order, with `sourceTheme = .ignore` as the escape, right for chat-app hosts?
3. **Increase Contrast:** is "all borders take `nodeBorder`, no shadow" enough, or should v1 ship a tuned palette?
4. **Android contrast threshold:** `getContrast() ≥ 0.5` (proposed) or only 1.0?

## Appendix: After v1

Designed in the 2026-11-01 proposal; the full text is in this file's git history.

- **Gradients.** Mermaid uses one horizontal two-stop gradient across each shape's box, on borders only: `neo` themes `#0042eb` → `#eb0042`, `default`-family themes `primaryBorderColor` → `secondaryBorderColor`. Fallback is `nodeBorder`, Mermaid's own no-gradient value. Needs `linear`/`radial` paints with precomputed fallbacks. CoreGraphics stroke gradients need stroke-to-path plus clip.
- **Blurred shadows.** `neo`: 0,1 offset, 2 px blur, black 25%; `default` family: 1,2, 2 px, `rgba(185,185,185,1)`. Android hardware Canvas has no blur filter; Compose 1.9 bakes a blurred Alpha8 bitmap once and caches it. iOS needs `shadowPath`. Plan: bake per (shape, blur, scale), one nine-patch per rounded-rect radius, 4 MB LRU (proposed).
- **Inner shadow.** Unused by Mermaid 12.
- **Capability probing and degradation ladders.** Players declare support; shadows step blurred → hard → outline → none, gradients all stops → two → solid. Fallbacks are precomputed so every player degrades to the same colours.
- **Effect quality policy.** `full | balanced | fast`; `fast` during zoom, no downgrade while scrolling, fewer shadows above 300 and 1500 elements (proposed), step down in low power. Budget: no offscreen passes at `balanced`.
- **Other Mermaid themes and source `theme:`.** Port the other nine themes as light/dark families sharing sizes; decide whether `theme: dark` is honoured literally or follows the system; `neo-dark`'s stroke width (1 against `neo`'s 2) breaks a repaint-only switch.
- **`classic` look.** Mermaid's padding (rect 2p × p, p = 15), no effects; optionally Mermaid's per-family default.
- **Mermaid-faithful preset.** Mermaid's fonts and its white dark shadow, for parity tests. Needs a Recursive font pack (OFL-1.1, 55.9 KB latin woff2; native loading of woff2 uncertain).
- **`native` look.** neo sizes, platform styling, no effects: iOS SF Pro 15 pt, continuous radius 10, fill tiers instead of shadows; Android Roboto 14 sp, Material 3 medium shape 12 dp, tonal surfaces.
- **`handDrawn` look.** Mermaid's RoughJS strokes, expanded to plain paths.
- **System colour families.** iOS semantic colours (`systemBackground`, `secondarySystemBackground`, `label`, system hues for the palette) and Material 3 roles (`surface`, `surfaceContainerLow`, `outline`, `onSurface`, `primaryContainer`; needs both schemes) mapped to theme seeds.
- **Palette harmonisation** toward the host's Material `primary`.
- **Tuned high-contrast palettes:** text ≥ 7:1, borders ≥ 4.5:1, palette borders ≥ 3:1 on their fills, +0.5 pt stroke (proposed); Android high-contrast text (API 36).
- **Contrast floor and audit.** Opt-in WCAG or APCA target that nudges foreground lightness, `classDef` literals included; an audit tool for CI.
- **Full Reduce Transparency:** composite every translucent fill (pie, venn, gantt bands) over its backdrop.
- **Locks and finer source policies** ("colours only", "element styles only").
- **Interaction tokens:** `focusRing`, `selectionFill`.
- **Stable palette slots** from a hash of the element id, so streamed diagrams don't reshuffle colours.
- **Theme document input:** a `merfolk.theme` JSON file.
- **Large test matrix.** Renderers × degradation levels × three schemes × looks (~2,160 images per renderer); Android emulators at API 24, 28, 31, 35 once effects depend on hardware; a cross-renderer reference rasterizer (the earlier Rust plan no longer fits); visual parity with mermaid.live; scroll and offscreen performance budgets.
- **Other renderers** (Compose Multiplatform, Canvas2D, Flutter, SVG export): each needs capability entries; Canvas2D must bake shadows.

## History

- 2026-11-01T19:08-08:00 — Proposed.
- 2026-11-16T00:59-08:00 — Rewritten to the v1 scope after the owner's scope decisions (2026-11-15) and the choice of separate Kotlin and Swift implementations (2026-11-16): one look, light and dark, solid paints, the hard shadow as an extra fill. Settled the design review's clashes: dash is geometry; one precedence order with the host below source config; scene colours are theme tokens or element-style literals. Removed Rust core and byte-buffer material. Effects, ladders, extra looks, high-contrast variants, locks, harmonisation and the large test matrix moved to "After v1".
- 2026-11-21T19:09-08:00 — Section 5 built in both cores: the khroma port (`ThemeColor`), both redux theme classes (`ThemeDerivation`) and the resolver (`ThemeResolver`), matching Mermaid 12.2.0 on 37 recorded fixtures (`conformance/fixtures/theme/`) and to the bit between Kotlin and Swift. `isDark` computes `x^2.4` with `+ - * /` (Newton), since the float-ops rule bans `pow`; khroma's `contrast` is not ported. Host colours (`MermaidStyle.colors`, section 8) are in both views and are a repaint. Not yet: source `themeVariables` (the parser does not read frontmatter or `%%{init}%%`; `ThemeResolver.resolve` takes them as its `source` list when it does) and `sourceTheme`, which has nothing to drop until then. Details and the differences from khroma are in `conformance/README.md`, "Theme colours".
- 2026-11-21T20:05-08:00 — Tokens are now read as CSS reads Mermaid's strings (hue taken into 0–360, units in any case, `rgb()` percentages of 255), since Mermaid hands each final string to the browser; khroma's reading stays inside the derivation. The CSS names khroma lacks (`cyan`, `steelblue`, `tomato`) are drawn where Mermaid only passes them to CSS, and give `MF4001` where Mermaid computes with them. The theme fixtures were re-recorded from Mermaid 12.2.0 with a flowchart render (its styles read `edgeLabelBackground` with khroma) and a CSS Color 4 conversion; 43 fixtures.
- 2026-11-21T22:55-08:00 — Levels 3 and 4 built in both cores and all four views. Level 3: the parser reads `themeVariables` from frontmatter `config:` and `%%{init}%%` directives; the scene's palettes are resolved with them, and the scene carries them (`Scene.sourceTheme`) so a view resolves them again above its host colours. `sourceTheme` is on `MermaidStyle` (`MermaidSourceTheme.Honor` or `Ignore` on Android, `.honor` or `.ignore` on iOS); `Ignore` drops level 3. A source colour Mermaid's own parse throws on is a strict-mode error, as in Mermaid. Mermaid's `theme` key is ignored with an information diagnostic (one look). Level 4: `classDef`, `class`, `:::`, `style` and `linkStyle` literals (fill, stroke, stroke width, dashes, text colour, weight, italic, size) are applied per element in the scene, the same in light and dark; `none` is not drawn. Not yet: `opacity`, and Mermaid's arrowhead colour (it takes the first `stroke`; merfolk the line colour, as Pele). Details in `conformance/README.md`, "Styles, classes, click, configuration, accessibility and Markdown".
- 2026-11-30T08:32-08:00 — Section 6's Increase Contrast is built differently from what it says: the [host styling design](2026-11-30-host-styling.md) turns on a contrast floor (text 4.5:1 and outlines 3:1 against what is behind them), which lifts the palette borders that fail and also covers element-style colours, instead of a strong-border palette. Bold Text is measured and drawn bold. `sourceTheme` (section 8) is `sourceStyles`, with two more choices.
