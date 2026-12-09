# Theming and colours

This guide is for making diagrams look like part of your app. It covers the one look merfolk draws, the settings in `MermaidStyle`, your own colours and fonts, and how far a diagram's own source may restyle itself.

That last part matters most when the diagrams come from a language model or from users. The [Android guide](android.md#colours-contrast-and-fonts) and the [iOS guide](ios.md#light-dark-contrast-and-dynamic-type) have each platform's extra details.

## The one look

merfolk draws one look, neo-lite, in light and dark. You adjust it through one value, `MermaidStyle`, and give it to a view.

```kotlin
// Kotlin: Compose, then Android Views
Mermaid(source, style = MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0))
view.style = MermaidStyle(drawBackground = false)
```

```swift
// Swift: SwiftUI, then UIKit
MermaidView(source).mermaidStyle(MermaidStyle(colorScheme: .dark, fontSize: 16))
view.style = MermaidStyle(font: .named("Avenir Next"))
```

## `MermaidStyle`

Four fields set the basics. Some only repaint the diagram; others make the view lay it out again, which costs more. Change a repaint field freely, for example on every theme switch.

| Field | What it does | On change |
|---|---|---|
| `colorScheme` | Automatic (follows the system), light or dark. | repaint |
| `font` | The system font or a named one. | layout |
| `fontSize` | The base text size. It scales with the user's text size. | layout |
| `drawBackground` | Fills the view with the theme's background colour. | repaint |

The rest of the style is covered below: `colors` (a repaint), `sourceStyles` and `minFontSize` (both layout), and `contrast` (a repaint).

## Where the style types live

The style, options and zoom values hold no platform type. So they live in the cores, not the UI modules.

**iOS.** They are in `MerfolkCore`. `MerfolkUIKit` and `MerfolkSwiftUI` re-export it, so `import MerfolkSwiftUI` or `import MerfolkUIKit` is still your one import.

**Android.** They are in merfolk-core, package `com.makeramen.merfolk.core`. merfolk-android brings merfolk-core in, so there is nothing extra to add to your build. You import, for example:

```kotlin
import com.makeramen.merfolk.core.MermaidStyle
```

The same package holds `MermaidColorScheme`, `MermaidToken`, `MermaidColor`, `MermaidFont`, `MermaidOptions` and `MermaidZoom`. It also holds what the views give back: `MermaidState`, `MermaidDiagram`, `MermaidElement`, `MermaidTapEvent`, `MermaidViewport` and the rest of that family.

What needs an Android type stays in merfolk-android, as extensions. `import com.makeramen.merfolk.android.*` brings them in. They include drawing and rendering a diagram, `style.isDark(configuration)` and `bounds.toRectF()`.

## Fonts

A font is a name on both platforms. How the name finds a typeface differs.

**iOS** finds `.named(_:)` among the app's fonts and the system's. `MermaidFont(uiFont)` turns a `UIFont` into one: `.system` for the system font, `.named(uiFont.fontName)` for any other. The size always comes from the style's `fontSize`.

**Android** needs the typeface registered once, at app start. Then name it in the style:

```kotlin
MermaidConfiguration.registerFont("Inter", ResourcesCompat.getFont(context, R.font.inter)!!)
Mermaid(source, style = MermaidStyle(font = MermaidFont.Named("Inter")))
```

Each toolkit can also make a `MermaidFont` straight from its own font type. On Android these register the typeface and name it in one step:

| Toolkit | Font |
|---|---|
| SwiftUI and UIKit | `MermaidFont(uiFont)` |
| Compose | `rememberMermaidFont("Inter", fontFamily)` |
| Android Views | `MermaidFont.of("Inter", typeface)` |

In Compose, `rememberMermaidFont` resolves the `FontFamily` with the composition's font resolver. It registers it again when a downloadable font finishes loading.

## Your own colours

Host colours go in the style's `colors` map. The keys are Mermaid's own `themeVariables` names. Each value is a `MermaidColor` with a colour for light and one for dark, and optionally one for each with increased contrast.

```kotlin
val brand = MermaidColor(light = 0xFFE3F2FD.toInt(), dark = 0xFF0D47A1.toInt())
val outline = MermaidColor(light = 0xFF1565C0.toInt(), dark = 0xFF90CAF9.toInt())
MermaidStyle(colors = mapOf(MermaidToken.MAIN_BKG to brand, MermaidToken.NODE_BORDER to outline))
```

```swift
MermaidStyle(colors: [
    .mainBkg: MermaidColor(light: .systemBlue.withAlphaComponent(0.12), dark: .systemIndigo),
    .nodeBorder: MermaidColor(.systemBlue),
])
```

Your colours seed a port of Mermaid's own theme derivation. So a derived colour follows the ones it comes from, as it would in Mermaid. Changing colours only repaints.

On iOS, a `UIColor` or SwiftUI `Color` is resolved light, dark and for Increase Contrast. A system colour therefore brings its own high-contrast values. In Kotlin, pass all four with `MermaidColor(light, dark, lightHighContrast, darkHighContrast)`.

### The `primaryColor` gotcha

To recolour flowchart nodes, set `mainBkg` and `nodeBorder`.

Setting `primaryColor` alone does not recolour them, in Mermaid either. Mermaid's default theme sets `mainBkg` and `nodeBorder` itself. `primaryColor` still seeds the colours Mermaid derives from it, such as `secondaryColor`, `tertiaryColor` and `primaryBorderColor`.

### Mistakes are reported

A value that is not a colour is dropped, with an `MF4001` warning.

A debug build also logs a token no diagram family reads, once per name. That catches a misspelt name, or one such as `git0` that the default theme does not use.

| Platform | Where the log goes |
|---|---|
| Android (debuggable apps) | `Log.w`, tag `Merfolk` |
| iOS (debug builds) | `os.Logger`, subsystem `com.makeramen.merfolk`, category `style` |

## Which token paints what

Kotlin spells each token as a constant. Swift uses the `.camelCase` of it: `MAIN_BKG` is `.mainBkg`, `pie(1)` is `.pie(1)`. Any other `themeVariables` name works as `MermaidToken("name")`.

| Family | Tokens |
|---|---|
| Every family | `BACKGROUND` (behind the diagram), `LINE_COLOR` (edges, arrows), `TEXT_COLOR` (text outside shapes), `TITLE_COLOR`, `SHADOW_COLOR` (transparent turns the shadow off) |
| Flowchart, state, class, ER, block, requirement | `MAIN_BKG` (node fill), `NODE_BORDER`, `NODE_TEXT_COLOR`, `EDGE_LABEL_BACKGROUND`; subgraphs `clusterFill(slot)` (light) and `CLUSTER_BKG` (dark), outlines `borderColor(slot)` |
| Sequence | `ACTOR_BKG` (dark; light participants take `clusterFill(slot)`), `ACTOR_BORDER`, `ACTOR_TEXT_COLOR`, `ACTOR_LINE_COLOR`, `SIGNAL_COLOR`, `SIGNAL_TEXT_COLOR`, `NOTE_BKG_COLOR`, `NOTE_BORDER_COLOR`, `NOTE_TEXT_COLOR`, `LABEL_BOX_BKG_COLOR`, `LOOP_TEXT_COLOR`, `SEQUENCE_NUMBER_COLOR` |
| Pie | `pie(1)` to `pie(12)` (the slices), `PIE_STROKE_COLOR`, `PIE_OUTER_STROKE_COLOR`, `PIE_TITLE_TEXT_COLOR`, `PIE_SECTION_TEXT_COLOR`, `PIE_LEGEND_TEXT_COLOR` |
| Gantt | `TASK_BKG_COLOR`, `TASK_BORDER_COLOR`, `TASK_TEXT_COLOR`, `ACTIVE_TASK_BKG_COLOR`, `DONE_TASK_BKG_COLOR`, `CRIT_BKG_COLOR`, `CRIT_BORDER_COLOR`, `SECTION_BKG_COLOR`, `TODAY_LINE_COLOR` |
| Git graph | `gitBranch(slot)`. It is the same token as `borderColor(slot)`: Mermaid's default theme colours branches from that palette, so the classic `git0` to `git7` change nothing. |
| Mindmap, timeline, others | Mermaid's own names (`cScale0`…, `quadrant1Fill`…, `xyChart.titleColor`…), as `MermaidToken("name")` |

## One-line palettes

You don't have to pick colours token by token. Each platform has a one-line palette built from the system's own colours.

### iOS: `.system`

`.mermaidStyle(.system)` in SwiftUI, or `view.style = .system` in UIKit, draws with UIKit's semantic colours. Nodes sit on `secondarySystemBackground` with `systemBlue` outlines and `label` text. Edges are `secondaryLabel`, on `systemBackground`. It works in light, dark and with Increase Contrast.

For your brand colour, use `MermaidStyle.system(accent: brandColor)`. It takes your accent for the outlines. Add `base:` to keep the rest of another style. The view's `tintColor` can't be read from outside its hierarchy, so pass the colour itself.

### Compose: Material 3

merfolk-compose has no Material dependency. Instead, copy the [Material 3 recipe](recipes/android-material3.md) into your app. Then provide its result once, and every diagram on the screen uses it:

```kotlin
CompositionLocalProvider(
    LocalMermaidStyle provides MermaidStyle.fromMaterial3(lightScheme, darkScheme),
    LocalMermaidDarkTheme provides darkTheme,
) { content() }
```

`Mermaid()` and `MermaidViewer()` read `LocalMermaidStyle` when you give them no `style`.

`LocalMermaidDarkTheme` makes the automatic colour scheme follow your app's own dark setting. Without it (null, the default), it follows the system. Android Views read night mode from their configuration, which `AppCompatDelegate.setDefaultNightMode` already sets.

## What a diagram's source may change

Diagrams written by a language model, or by your users, can set their own colours and sizes. Those can clash with your app. Worse, they can hide text: white on white, or a 1px font.

This section is about limiting that. You choose how much of a source's styling to trust, and set two floors that keep any source readable.

### `sourceStyles`

By default a diagram's own `themeVariables`, `classDef`, `style` and `linkStyle` draw over the theme, as in Mermaid. `sourceStyles` limits that. It is a layout input, so changing it lays the diagram out again.

| `sourceStyles` | The source's `themeVariables` | Its element styles' colours (`fill`, `stroke`, `color`; C4, quadrant, sequence `rect` colours) | Its other styles (`font-size`, `font-weight`, dashes, widths) |
|---|---|---|---|
| `ALL` (default) | yes | yes | yes |
| `THEME_FROM_HOST` | sizes only, no colours | yes | yes |
| `COLORS_FROM_HOST` | sizes only, no colours | no | yes |
| `NONE` | no | no | no |

Swift spells them `.all`, `.themeFromHost`, `.colorsFromHost` and `.none`.

A dropped colour falls back to the theme's token for that element, as if the source never set it. Layout settings, such as direction or a Gantt chart's date format, are never dropped: they are what the diagram says, not how it looks.

### `minFontSize`

`minFontSize` is the smallest text size a source may set. It is 0, off, by default.

With `minFontSize = 11.0`, `style A font-size:1px` draws at 11 points. 11 is also `MermaidZoom.DEFAULT_MIN_TEXT_SIZE` (Swift `defaultMinTextSize`), the readable floor. Like `sourceStyles`, it changes the layout.

### The contrast floor

`contrast` turns on the contrast floor. Its values are `AUTOMATIC` (the default), `STANDARD` and `HIGH`.

With the floor on, text is drawn at least 4.5:1 against what is behind it. Outlines and lines are at least 3:1. A colour that falls short is moved toward black or white. So `style A fill:#fff,color:#fff` draws grey text on white. Fills are not changed.

`AUTOMATIC` turns the floor on when the system asks for more contrast. It then draws the high-contrast variants of your colours too. `HIGH` always does, and `STANDARD` never does. Any change is a repaint.

| Platform | What `AUTOMATIC` follows |
|---|---|
| iOS | Increase Contrast |
| Android 14 and later | the system contrast setting at 0.5 or more (Settings > Accessibility > Color and motion > Contrast) |
| Android 16 and later | also high-contrast text |

`isHighContrast` on a view says which way it is drawing.

### A recipe for a chat app

A chat app showing a model's diagrams wants its own colours and readable text:

```kotlin
MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST, contrast = MermaidContrast.HIGH, minFontSize = 11.0)
```

```swift
MermaidStyle(sourceStyles: .colorsFromHost, contrast: .high, minFontSize: 11)
```

The reasoning behind all three settings is in the [host styling design](design/2026-11-30-host-styling.md).
