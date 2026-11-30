# Material 3 colours

A Compose app with a Material 3 theme can draw its diagrams in the theme's colours with one function, `MermaidStyle.fromMaterial3`. It is a recipe to copy, not a library: merfolk-compose has no Material dependency and keeps none, and Material's colour roles change between versions, so the function is yours to keep and tune ([the design](../design/2026-11-30-host-styling.md), section 5). The demo app compiles this file (`kotlin/demo/src/main/kotlin/com/makeramen/merfolk/demo/MermaidMaterial3.kt`, used by its Compose list with the `material3` extra), and `RecipeSnippetTest` checks that the copy below is the same, so it keeps building against the Compose BOM in `kotlin/gradle/libs.versions.toml`.

## Use it

Once for a screen, in your theme function, with the same schemes you give `MaterialTheme`:

```kotlin
val light = lightColorScheme()  // or dynamicLightColorScheme(context)
val dark = darkColorScheme()    // or dynamicDarkColorScheme(context)
MaterialTheme(colorScheme = if (darkTheme) dark else light) {
    CompositionLocalProvider(
        LocalMermaidStyle provides MermaidStyle.fromMaterial3(light, dark),
        LocalMermaidDarkTheme provides darkTheme,  // your app's own dark setting, not only the system's
    ) { content() }
}
```

Or for one diagram: `Mermaid(source, style = MermaidStyle.fromMaterial3(light, dark))`. `LocalMermaidDarkTheme` matters when your app has a dark-mode setting of its own: `MermaidColorScheme.AUTOMATIC` then follows it, where it would otherwise follow the system.

To keep the rest of a style (a font, a source policy), pass it as `base`: `MermaidStyle.fromMaterial3(light, dark, base = MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST))`. If you have high-contrast schemes (Material's theme builder makes them), pass them as `lightHighContrast` and `darkHighContrast`: merfolk draws with them when the user turns on increased contrast (`MermaidContrast.AUTOMATIC`), with the contrast floor on top.

## The function

```kotlin
// Material 3 colours for merfolk: the recipe in docs/recipes/android-material3.md, compiled here so CI
// keeps it building. merfolk-compose has no Material dependency; copy this file into your app.
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidToken

/**
 * [base] in a Material 3 app's colours: [light] and [dark] are its colour schemes (dynamic ones work
 * too), and [lightHighContrast] and [darkHighContrast] the schemes drawn with increased contrast.
 * Nodes take the primary container, edges the variant text colour, subgraphs a container surface and
 * notes the tertiary container; the colourful subgraph outlines and git branches stay Mermaid's.
 */
fun MermaidStyle.Companion.fromMaterial3(
    light: ColorScheme,
    dark: ColorScheme,
    lightHighContrast: ColorScheme = light,
    darkHighContrast: ColorScheme = dark,
    base: MermaidStyle = MermaidStyle(),
): MermaidStyle {
    fun role(of: ColorScheme.() -> Color) =
        MermaidColor(light.of().toArgb(), dark.of().toArgb(), lightHighContrast.of().toArgb(), darkHighContrast.of().toArgb())
    val colors = LinkedHashMap<MermaidToken, MermaidColor>()
    colors[MermaidToken.BACKGROUND] = role { surface }
    colors[MermaidToken.EDGE_LABEL_BACKGROUND] = role { surface }
    colors[MermaidToken.MAIN_BKG] = role { primaryContainer }
    colors[MermaidToken.PRIMARY_COLOR] = role { primaryContainer }
    colors[MermaidToken.NODE_BORDER] = role { primary }
    colors[MermaidToken.PRIMARY_BORDER_COLOR] = role { primary }
    colors[MermaidToken.NODE_TEXT_COLOR] = role { onPrimaryContainer }
    colors[MermaidToken.PRIMARY_TEXT_COLOR] = role { onPrimaryContainer }
    colors[MermaidToken.SECONDARY_COLOR] = role { secondaryContainer }
    colors[MermaidToken.TERTIARY_COLOR] = role { tertiaryContainer }
    colors[MermaidToken.LINE_COLOR] = role { onSurfaceVariant }
    colors[MermaidToken.TEXT_COLOR] = role { onSurface }
    colors[MermaidToken.TITLE_COLOR] = role { onSurface }
    colors[MermaidToken.CLUSTER_BKG] = role { surfaceContainerLow }
    for (slot in 0 until 12) colors[MermaidToken.clusterFill(slot)] = role { surfaceContainerLow }
    colors[MermaidToken.NOTE_BKG_COLOR] = role { tertiaryContainer }
    colors[MermaidToken.NOTE_TEXT_COLOR] = role { onTertiaryContainer }
    colors[MermaidToken.NOTE_BORDER_COLOR] = role { tertiary }
    return base.withColors(colors)
}
```

## What paints what

| merfolk token | Material 3 role | What it colours |
|---|---|---|
| `BACKGROUND`, `EDGE_LABEL_BACKGROUND` | `surface` | behind the diagram, behind edge labels |
| `MAIN_BKG`, `PRIMARY_COLOR` | `primaryContainer` | flowchart, state and class nodes; the seed for pie slices and sections |
| `NODE_BORDER`, `PRIMARY_BORDER_COLOR` | `primary` | node outlines |
| `NODE_TEXT_COLOR`, `PRIMARY_TEXT_COLOR` | `onPrimaryContainer` | node labels |
| `SECONDARY_COLOR`, `TERTIARY_COLOR` | `secondaryContainer`, `tertiaryContainer` | the colours derived from them (pie slices, journey sections) |
| `LINE_COLOR` | `onSurfaceVariant` | edges and arrowheads |
| `TEXT_COLOR`, `TITLE_COLOR` | `onSurface` | text outside shapes, subgraph titles |
| `CLUSTER_BKG`, `clusterFill(0..11)` | `surfaceContainerLow` | subgraph fills, light and dark |
| `NOTE_BKG_COLOR`, `NOTE_TEXT_COLOR`, `NOTE_BORDER_COLOR` | `tertiaryContainer`, `onTertiaryContainer`, `tertiary` | sequence diagram notes |

The subgraph outlines and the branches of a git graph keep Mermaid's twelve colours (`borderColor(slot)`), which tell neighbouring groups and branches apart; set them too if you want them in your palette.
