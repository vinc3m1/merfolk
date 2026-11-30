package com.makeramen.merfolk.demo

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
