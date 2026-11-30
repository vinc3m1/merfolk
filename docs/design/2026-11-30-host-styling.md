# Host styling: untrusted sources, contrast and text floors, one-line palettes

- **Date**: 2026-11-30T07:35-08:00
- **Status**: accepted; written before the code
- **Evidence**: section 4 of the [API review by use case](../research/2026-11-29-api-use-case-review.md) (what a host can and cannot set, the `primaryColor` trap, untrusted sources, the proposal in 4.3), and section 6 of [theming and look](2026-11-01-theming-and-look.md) (accessibility)
- **Owner's direction (2026-11-30)**: keep today's default, where a source's own colours and element styles apply as in Mermaid, and add opt-ins. No geometry settings (corner radius, stroke width) now.

## The problem

A chat app draws diagrams a language model wrote. Today:

- **The source wins.** Precedence, lowest first, is merfolk's defaults, the host's colours, the source's `themeVariables`, then element styles (`classDef`, `style`, `linkStyle` and their kin). `MermaidSourceTheme.IGNORE` drops only the third level, so `style A fill:#fff,color:#fff` still draws white on white, and `font-size:1px` draws 1-point text: the readable floor applies only to the host's base size.
- **Nothing checks contrast**, except C4 boundary text.
- **The README's theming example does nothing to nodes.** Setting `primaryColor` never recolours them in Mermaid's default theme, which fixes `mainBkg` and `nodeBorder` in its constructor; the derived `edgeLabelBackground` even ends up at 2.1:1 behind dark text. A misspelt token name is dropped silently.
- **No one-line palette** from the platform: an iOS app must map `UIColor.systemBackground` and friends by hand, a Compose app its Material 3 `ColorScheme`.
- **Compose follows the system's dark theme**, not the app's own dark flag, and has no way to set one style for a whole screen.
- **Increase Contrast and Bold Text are ignored**, though the theming doc designed for them.

## Decisions in one table

| | Kotlin (`com.makeramen.merfolk.core` unless named) | Swift (`MerfolkCore` unless named) | Re-renders |
|---|---|---|---|
| What a source may change | `MermaidStyle.sourceStyles: MermaidSourceStyles` (`ALL`, `THEME_FROM_HOST`, `COLORS_FROM_HOST`, `NONE`), `withSourceStyles` | `MermaidStyle.sourceStyles: MermaidSourceStyles` (`.all`, `.themeFromHost`, `.colorsFromHost`, `.none`) | layout |
| Smallest element text | `MermaidStyle.minFontSize: Double` (0, off), `withMinFontSize` | `MermaidStyle.minFontSize: Double` (0) | layout |
| Contrast floor | `MermaidStyle.contrast: MermaidContrast` (`AUTOMATIC`, `STANDARD`, `HIGH`), `withContrast` | `MermaidStyle.contrast: MermaidContrast` (`.automatic`, `.standard`, `.high`) | paint |
| High-contrast colours | `MermaidColor(light, dark, lightHighContrast, darkHighContrast)` | `MermaidColor(lightARGB:darkARGB:lightHighContrastARGB:darkHighContrastARGB:)`; `UIColor` initialisers resolve all four | paint |
| Per-family tokens | `MermaidToken.pie(n)`, `ACTOR_BKG`, `NOTE_BKG_COLOR`, `TASK_BKG_COLOR`, `gitBranch(slot)`, … | `.pie(_:)`, `.actorBkg`, `.noteBkgColor`, `.taskBkgColor`, `.gitBranch(_:)`, … | — |
| Unknown token warning | a log line in debuggable apps (`Log.w`, tag `Merfolk`) | a log line in debug builds (`os.Logger`, subsystem `merfolk`) | — |
| iOS system palette | — | `MermaidStyle.system`, `MermaidStyle.system(accent:base:)` (MerfolkUIKit) | — |
| Material 3 palette | a recipe, `MermaidStyle.Companion.fromMaterial3(light, dark)`, in `docs/recipes/android-material3.md`, compiled by the demo | — | — |
| One style for a screen | `LocalMermaidStyle`, `LocalMermaidDarkTheme` (merfolk-compose) | `.mermaidStyle(_:)` (exists) | — |
| Fonts | `MermaidFont.of(name, typeface)` (merfolk-android), `rememberMermaidFont(name, fontFamily)` (merfolk-compose) | `MermaidFont(_ font: UIFont)` (MerfolkUIKit) | layout |
| Increase Contrast | `AUTOMATIC` reads `UiModeManager.getContrast() >= 0.5` (API 34+) or high-contrast text (API 36+) | `AUTOMATIC` reads `traitCollection.accessibilityContrast == .high` | paint |
| Bold Text | the measurer adds `Configuration.fontWeightAdjustment` (API 31+) to every weight | the measurer steps every weight up when `legibilityWeight == .bold` | layout |

`MermaidSourceTheme` and `MermaidStyle.sourceTheme` are gone: `HONOR` is `MermaidSourceStyles.ALL` and `IGNORE` is `THEME_FROM_HOST`. That is the one break, listed in CHANGELOG.md under the view API's shape (0.1.0 is not released, and the [view API design](2026-11-29-view-api-before-1-0.md), open question 2, left this type for this decision).

## 1. What a source may change: `MermaidSourceStyles`

An open value, as `MermaidFit` and `MermaidGestures` are (a class or struct with a private constructor and named constants, `id` its name), so a later value breaks no `when` or `switch`. Four values, each trusting the source less than the one before:

| Source input | `ALL` (default) | `THEME_FROM_HOST` | `COLORS_FROM_HOST` | `NONE` |
|---|---|---|---|---|
| `themeVariables` colours (frontmatter, `%%{init}%%`), and the colour lists and opacities among them (`xyChart.plotColorPalette`, `pieOpacity`, `radar.curveOpacity`, `radar.graticuleOpacity`) | yes | no | no | no |
| `themeVariables` sizes (`pieSectionTextSize`, `commitLabelFontSize`, `pieStrokeWidth`, …) | yes | yes | yes | no |
| Colours in element styles: `fill`, `stroke`, `color` of `classDef`, `class`, `:::`, `style`, `linkStyle`, `cssClass`; Gantt's `todayMarker` | yes | yes | no | no |
| Colours a family's own statements set: C4's `UpdateElementStyle`, `UpdateRelStyle` and boundary colours; quadrant points' `color` and `stroke-color`; sequence `box` and `rect` colours; Sankey's `nodeColors` | yes | yes | no | no |
| The rest of element styles: `font-size`, `font-weight`, `font-style`, `stroke-width`, `stroke-dasharray`; quadrant points' `radius` and `stroke-width` | yes | yes | yes | no |
| Layout settings: direction, `flowchart.nodeSpacing`, `curve`, `sequence.mirrorActors`, Gantt's `dateFormat`, … | yes | yes | yes | yes |

- **Why four, and why these.** `THEME_FROM_HOST` is today's `IGNORE`, kept because it is the right setting for an app with a brand theme that still wants a model's highlights (`style err fill:#fdd`), and the contrast floor (section 3) is what makes those highlights safe. `COLORS_FROM_HOST` is for a source the host does not trust with colour at all: no white on white, but a `font-weight:bold` or a dashed `linkStyle` still carries its meaning. `NONE` draws the diagram as if it had no styling, which is also the predictable choice for a gallery or a test. Layout settings are never dropped: they are what the diagram says (a sequence diagram's numbering, a Gantt chart's dates), not how it looks.
- **What takes a dropped colour's place**: the theme token the element would have had without the style (a node's `mainBkg`, `nodeBorder`, `nodeTextColor`; a quadrant point's `quadrantPointFill`). A sequence `rect` with its colour dropped takes `rectBkgColor`, as a `rect` written without one does, and a `box` is drawn with no fill; a Sankey node with a dropped `nodeColors` colour takes the next palette slot, as a node without one does.
- **Why a layout input, not a repaint.** Element styles' `font-size`, `font-weight` and `font-style` are measured, and family statements decide shapes, so `NONE` changes the layout. One stage for the whole policy is simpler than splitting colours (repaint) from the rest (layout), and a host sets the policy once, not per frame. So the scene is built under the policy: its palettes, its literals and `Scene.sourceTheme` hold only what the policy keeps, and a view resolves the scene's palettes above its host colours as before, with no policy logic at paint time. A change of policy re-renders, as a change of `fontSize` does.
- **Diagnostics do not change.** The parse and `validate()` report what the source says (an invalid colour is still `MF4001`); the policy decides only what is drawn.

## 2. The smallest element text: `minFontSize`

`MermaidStyle.minFontSize` (default 0, off) is the smallest label size a source may set. A host that draws untrusted text sets it to the readable floor, `MermaidZoom.DEFAULT_MIN_TEXT_SIZE` (11), so `font-size:1px` draws at 11 points.

- It applies to every size a source writes: element styles' `font-size` (raised to the floor), and `themeVariables` sizes (`fontSize`, which a radar chart's title reads, `pieTitleTextSize`, `pieSectionTextSize`, `pieLegendTextSize`, `commitLabelFontSize`, `tagLabelFontSize`, `radar.axisLabelFontSize`, `radar.legendFontSize`, `packet.byteFontSize`, `packet.labelFontSize`, `packet.titleFontSize`), whose value is replaced by the floor (`JsNumber.string(floor) + "px"`) when it reads below it.
- Not the host's own `fontSize`, and not merfolk's own smaller sizes (a git graph's 10-point commit labels, a Gantt chart's axis), which are the design. Not the readable fit either, which already keeps body text at `MermaidZoom.minTextSize` on screen.
- A layout input, for the same reason as the policy. It rides with the policy in the theme the scene is built with (below).

**Where both live in the core.** `MermaidStyle.theme()` gives the `Theme` the scene is built with; it gains a `sources: SourceFilter` (internal tier) holding the policy and the floor. Every place a family reads the source's styling goes through it:

- `SourceFilter.variables(list)` and `overrides(list)`: the `themeVariables` the policy keeps, sizes raised to the floor. Every family's scene reads `model.themeVariables` (the flowchart's `model.config.themeVariables`, the sequence diagram's `model.sourceTheme`) through one of these.
- `SourceFilter.style(resolved)`: a `ResolvedStyle` with colours or everything dropped, and `fontSize` raised to the floor. Applied to every element's final style (flowchart, state, class, ER, block, requirement, Gantt).
- `SourceFilter.color(rgba)`: a colour a family statement set, or null when the policy drops colours (C4, quadrant, sequence, Sankey).

`ALL` with no floor is `SourceFilter.ALL`, whose functions return their argument, so the default builds exactly today's scene. That is what keeps every existing fixture and golden image unchanged.

## 3. The contrast floor: `MermaidContrast`

`MermaidStyle.contrast` is a closed enum, as `MermaidColorScheme` is:

- `AUTOMATIC` (default): `HIGH` while the system asks for more contrast (section 6), else `STANDARD`.
- `STANDARD`: colours as resolved. What every golden image shows.
- `HIGH`: the high-contrast colour variants (below), then the floor.

The floor, applied when painting:

- **Text** is at least 4.5:1 against what is behind it (WCAG 2.2, 1.4.3).
- **Strokes** (outlines, edges, dividers) are at least 3:1 against what is behind them (1.4.11): the background, or a fill under them such as a subgraph's or a sequence `rect`'s, by the same rule as text (below; a shape's own fill does not count for its outline).
- **Fills are not changed.** A fill that matches the background is fine while its outline shows.
- **Not floored**: a stroke or text with no paint (`none`, alpha 0), a gradient stroke (a Sankey link, a translucent band more like a fill), and a stroke 0 wide.

**The arithmetic**, the same in both cores (`ContrastFloor.kt` and `ContrastFloor.swift` in `theme/`, ported line by line):

1. *Luminance* is WCAG's relative luminance, khroma's `luminance` as ported in `ThemeColor` (its `x^2.4` by Newton's method, since the float-ops rule bans `pow`), read from a 256-entry table of channel values built once.
2. *Ratio*: `(L1 + 0.05) / (L2 + 0.05)`, the lighter over the darker.
3. *Compositing*: a translucent colour is measured over what is behind it, channel by channel in integers, `(c * a + b * (255 - a) + 127) / 255`. The diagram's background is the palette's `background` over white (light) or black (dark).
4. *The backdrop of a text or a stroke*: the last fill drawn before it, in its own element's group or another's, whose box holds the centre of its box; else the background. A translucent fill (a node's shadow, a Gantt chart's section band) counts as painted over its own backdrop, found the same way. A node's label sits on its shape, an edge label on its label box, a cluster title on its cluster, a sequence message on a `rect` behind it, and a pie legend on the background. Shapes count by their boxes (a path by the box of its points), a close enough reading for labels, which sit well inside their shapes.
5. *Moving a colour*: if the colour fails, it is mixed toward opaque black or white in steps of 5% (20 steps), channel and alpha alike, `c + (t - c) * k / 20` in integers, and the first step that passes is used. Black first when the colour is darker than its backdrop (by luminance), else white first; when that end cannot pass at all, the other one, which always can (the better of black and white is at least 4.58:1 against any colour).

The result is a list, one entry per drawn op in draw order (groups flattened depth first, as both renderers already flatten them): the fill or text colour and the stroke colour to paint instead, or none where the op's own colour passes. A renderer computes it once per scene and palette and keeps it beside its colour cache, so it is a repaint: a scheme switch or turning `HIGH` on recomputes the list, never the layout. The pinned header, column and corner of a sequence diagram or Gantt chart get their own lists, from their own ops.

**Why mix toward black or white** and not keep the hue: it is one rule, exact in integers, and it never fails to pass. A hue-keeping move (lightness in another colour space) would need `pow` or a cube root, and an extra table per channel, for little gain on what is a safety floor.

### High-contrast colour variants

`MermaidColor` gains two more values, `lightHighContrast` and `darkHighContrast` (each the normal value unless given), so a host's palette can have tuned high-contrast colours, as iOS system colours and Material's high-contrast schemes do. The style's palettes are resolved for each of the four (light or dark, standard or high), at most four derivations per style, cached as the two are today. Kotlin: `MermaidColor(light, dark, lightHighContrast, darkHighContrast)` beside the existing constructors; Swift: `MermaidColor(lightARGB:darkARGB:lightHighContrastARGB:darkHighContrastARGB:)`, and MerfolkUIKit's `MermaidColor(UIColor)` resolves a dynamic colour under all four trait combinations.

The theming doc's section 6 planned a strong-border palette for Increase Contrast (cluster and palette borders take `nodeBorder`, no shadow). The floor replaces it: it lifts exactly the borders that fail (the Tailwind 400 cluster borders, 1.5 to 2.7:1), covers element-style colours too, which that plan left alone, and needs no second palette. The shadow stays; it is a 6% (24% dark) fill that hides nothing.

## 4. The `primaryColor` trap

- **README**: the example sets `mainBkg` and `nodeBorder`, and says why `primaryColor` alone does not recolour nodes.
- **Named tokens for what hosts reach for**, beside the existing 15, each a Mermaid name a family draws with:
  - pie slices `pie(n)` (`pie1` to `pie12`, as Mermaid numbers them), `PIE_STROKE_COLOR`, `PIE_OUTER_STROKE_COLOR`, `PIE_TITLE_TEXT_COLOR`, `PIE_SECTION_TEXT_COLOR`, `PIE_LEGEND_TEXT_COLOR`;
  - sequence `ACTOR_BKG`, `ACTOR_BORDER`, `ACTOR_TEXT_COLOR`, `ACTOR_LINE_COLOR`, `SIGNAL_COLOR`, `SIGNAL_TEXT_COLOR`, `NOTE_BKG_COLOR`, `NOTE_BORDER_COLOR`, `NOTE_TEXT_COLOR`, `LABEL_BOX_BKG_COLOR`, `LOOP_TEXT_COLOR`, `SEQUENCE_NUMBER_COLOR`;
  - Gantt `TASK_BKG_COLOR`, `TASK_BORDER_COLOR`, `TASK_TEXT_COLOR`, `ACTIVE_TASK_BKG_COLOR`, `DONE_TASK_BKG_COLOR`, `CRIT_BKG_COLOR`, `CRIT_BORDER_COLOR`, `SECTION_BKG_COLOR`, `TODAY_LINE_COLOR`;
  - git branches `gitBranch(slot)`, the same token as `borderColor(slot)`: the redux theme colours branches from the 12-slot palette, so Mermaid's classic `git0` to `git7` are not read (and the warning below says so).

  Swift spells them `.pie(_:)`, `.actorBkg`, `.taskBkgColor`, `.gitBranch(_:)` and so on. The README's table says which token paints what in each family.
- **A warning for a token no family reads**, a log line and not a diagnostic (a diagnostic is about the source; this is the host's code). A token is read when some family draws with it (the core's list `ThemeTokens.DRAWN`, the union of every family's palette tokens, checked against the corpus by a test) or when setting it changes a token some family draws with (one derivation per scheme, so `primaryColor` counts: it colours pie slices). Checked once per token name per process, only in debuggable apps (Android `ApplicationInfo.FLAG_DEBUGGABLE`) and debug builds (Swift `#if DEBUG`), when a view first draws with the style. The core gives the answer (`MermaidStyle.unreadTokens()`, internal tier); the views log it.

## 5. One-line palettes and platform idioms

**iOS: `MermaidStyle.system`** (MerfolkUIKit). Built from UIKit's semantic colours, each resolved light, dark and in both contrasts, so Increase Contrast picks Apple's own tuned values:

| Token | UIKit colour |
|---|---|
| `background`, `edgeLabelBackground` | `systemBackground` |
| `mainBkg`, `primaryColor`, `actorBkg`, `clusterBkg`, every `clusterFill(slot)` | `secondarySystemBackground` |
| `nodeBorder`, `primaryBorderColor`, `actorBorder` | the accent (`systemBlue`, or `system(accent:)`'s) |
| `nodeTextColor`, `primaryTextColor`, `textColor`, `titleColor`, `actorTextColor`, `signalTextColor` | `label` |
| `lineColor`, `signalColor`, `actorLineColor` | `secondaryLabel` |
| `noteBkgColor`, `noteBorderColor`, `noteTextColor` | `tertiarySystemBackground`, `separator`, `label` |

The 12 palette border slots (subgraph outlines, git branches) keep Mermaid's hues, which already measure as intended on both backgrounds. A view's `tintColor` is known only inside its hierarchy, and `MermaidColor` resolves a colour once, under bare trait collections, so the accent is a parameter: `.system` uses `systemBlue`, and `system(accent:base:)` takes the app's own colour (a dynamic one is resolved for all four variants) and the rest of the style from `base`.

**Android: Material 3 as a recipe, not an artifact.** merfolk-compose must not depend on Material, so the choice is a separate `merfolk-compose-material3` artifact or a function the host pastes.

- An artifact costs a published module, its API dump, size gate and release steps, and a `material3` version that every host's own then has to agree with. Material's colour roles change between versions (1.2 added the `surfaceContainer` roles), so it would need releases to keep up.
- A recipe is 40 lines the host owns and can tune, called in one line: `Mermaid(source, style = MermaidStyle.fromMaterial3(lightScheme, darkScheme))`, or once for a screen with `LocalMermaidStyle`.
- **Recommended and built: the recipe**, `docs/recipes/android-material3.md`, whose code is a source file the demo app compiles (and uses), so CI keeps it compiling against the Compose BOM in `libs.versions.toml`. If hosts ask for an artifact, it can be cut from that file without changing its signature.

Its mapping, the Material 3 roles a host's own UI already uses: `background` ← `surface`; `mainBkg`, `primaryColor` ← `primaryContainer`; `nodeBorder`, `primaryBorderColor` ← `primary`; `nodeTextColor`, `primaryTextColor` ← `onPrimaryContainer`; `secondaryColor` ← `secondaryContainer`; `tertiaryColor` ← `tertiaryContainer`; `lineColor` ← `onSurfaceVariant`; `textColor`, `titleColor` ← `onSurface`; `edgeLabelBackground` ← `surface`; `clusterBkg` and the 12 `clusterFill` slots ← `surfaceContainerLow`; `noteBkgColor`, `noteTextColor`, `noteBorderColor` ← `tertiaryContainer`, `onTertiaryContainer`, `tertiary`. An optional `lightHighContrast` and `darkHighContrast` pair of schemes fills the high-contrast variants.

**Compose: `LocalMermaidStyle` and `LocalMermaidDarkTheme`.** `Mermaid()` and `MermaidViewer()` take `style: MermaidStyle = LocalMermaidStyle.current`, a `staticCompositionLocalOf { MermaidStyle() }`. `LocalMermaidDarkTheme` is a `staticCompositionLocalOf<Boolean?> { null }`: `AUTOMATIC` follows it when set, `isSystemInDarkTheme()` when null, so an app's own dark toggle reaches every diagram with `CompositionLocalProvider(LocalMermaidDarkTheme provides darkTheme)` in its theme function.

**Fonts.** The font registry is the one path (view API design, question 5); the helpers fill it:

- `MermaidFont.of(name, typeface)` (merfolk-android, `MermaidValues.font(name, typeface)` from Java): `registerFont(name, typeface)`, then `Named(name)`. `MermaidFont` gains an empty companion object for it.
- `rememberMermaidFont(name, fontFamily, weight = FontWeight.Normal)` (merfolk-compose): resolves the `FontFamily` to a `Typeface` with `LocalFontFamilyResolver` (`resolveAsTypeface`, a `State`, so a downloadable font registers again when it loads) and registers it.
- `MermaidFont(_ font: UIFont)` (MerfolkUIKit): `.system` for the system font (its family name starts with `.`), else `.named(font.fontName)`. The size is the style's `fontSize`, not the `UIFont`'s.

## 6. Accessibility settings

- **Increase Contrast** makes `AUTOMATIC` contrast `HIGH`: iOS `traitCollection.accessibilityContrast == .high` (SwiftUI's `colorSchemeContrast == .increased` sets the same trait), watched with the other traits; Android `UiModeManager.getContrast() >= 0.5` on API 34+ (the theming doc's threshold; the range is −1 to 1, and the system's "medium" is 0.5), or `AccessibilityManager.isHighContrastTextEnabled()` on API 36+, each with its change listener. Compose reads both with the same listeners. A repaint.
- **Bold Text** is measured and drawn bold, so it is a layout input in the measurer, as the text size is: Android adds `Configuration.fontWeightAdjustment` (API 31+, 300 when on) to every weight, capped at 1000, as `TextView` does; iOS, when `traitCollection.legibilityWeight == .bold`, draws 400 and 500 as 600 and steps 600 and above up by 100, capped at 900, which is how UIKit's own text responds. The measurer's fingerprint carries it, so the scene cache keys on it, and a change re-measures.
- Reduce Transparency stays as the theming doc left it (nothing translucent hides content).

## 7. What re-renders

| Change | Re-runs |
|---|---|
| `colorScheme`, `colors`, `drawBackground`, `contrast`, Increase Contrast | paint (colours resolved again; the floor's list recomputed) |
| `font`, `fontSize`, `sourceStyles`, `minFontSize`, text size, Bold Text | measure, layout, scene, paint |

Views compare styles with one function, `MermaidStyle.changesLayout(from)` (Kotlin gains it; Swift has it), and the scene cache key carries `sourceStyles` and `minFontSize` beside `fontSize`.

## 8. Keeping Kotlin and Swift byte-identical

- The filter and the floor are core code, ported line by line, using `+ - * /` and integers only (the float-ops lint covers `theme/`), with no dictionaries keyed by `String` in the floor (the parity lint).
- A new conformance stage, `styled`, in a shared folder `fixtures/host-style/` that every scoped run has, as `validate/` is. Input `host.json`, a list of cases `{"sourceStyles", "minFontSize", "colors"}`; output `styled.json`, one entry per case: the scene under that style (in `scene.json`'s form) and, for each scheme, the floor's list for its ops (each entry `{"op", "fill" or "color", "stroke"}`, only ops it changes). Both regenerators must leave it unchanged, as for every stage.
- The fixtures: `style A fill:#fff,color:#fff`; `font-size:1px`; a source `themeVariables` `primaryTextColor` equal to the background; C4 `UpdateElementStyle`, quadrant point and sequence `rect` colours; a pie with `pieSectionTextSize: 1px`; each under all four policies, with and without the font floor.
- Golden images: the existing ones are drawn with `STANDARD` contrast and `ALL`, so none changes. New goldens on each platform: the white-on-white flowchart with `HIGH` contrast, light and dark, and with `COLORS_FROM_HOST`.

## 9. Not in this work

- Geometry settings (corner radius, stroke width, shadow on or off), as the owner directed; the review's section 4.3, item 5.
- Per-token locks, and a contrast audit for CI (theming doc appendix).
- A hue-keeping contrast move (section 3).

## History

- 2026-11-30T07:35-08:00: written, before the code.
- 2026-11-30T08:32-08:00: built as written, with three changes found while building. Strokes are measured against what is behind them, not the background alone (a message arrow over a black sequence `rect` stayed dark on black), and a translucent fill counts as painted over its own backdrop (a node's shadow had read as the backdrop of its outline). The font floor also covers `themeVariables.fontSize`, which a radar chart's title reads. A sequence `rect` with its colour dropped takes `rectBkgColor`. The renderer goldens gained three `host-style` cases, drawn with `"contrast": "high"`.
