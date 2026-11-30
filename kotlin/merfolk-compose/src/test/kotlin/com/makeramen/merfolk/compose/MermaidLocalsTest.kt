package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidContrast
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidSourceStyles
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/**
 * The Compose styling idioms (docs/design/2026-11-30-host-styling.md, section 5): a style for a whole
 * screen through [LocalMermaidStyle], the app's own dark theme through [LocalMermaidDarkTheme], the
 * system's contrast setting, and a FontFamily as a MermaidFont.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidLocalsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theAppsDarkThemeDrivesAutomatic() {
        val seen = ArrayList<Boolean>()
        compose.setContent {
            seen.add(isDark(MermaidStyle()))
            CompositionLocalProvider(LocalMermaidDarkTheme provides true) {
                seen.add(isDark(MermaidStyle()))
                seen.add(isDark(MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)))
            }
            CompositionLocalProvider(LocalMermaidDarkTheme provides false) { seen.add(isDark(MermaidStyle(colorScheme = MermaidColorScheme.DARK))) }
        }
        compose.waitForIdle()
        // The system is light here; the app's flag wins for AUTOMATIC, never over a fixed scheme.
        assertEquals(listOf(false, true, false, true), seen.take(4))
    }

    @Test
    fun aScreensStyleReachesEveryDiagram() {
        val source = "flowchart TD\n  A[Hidden] --> B[Plain]\n  style A fill:#fff,color:#fff\n%% ${UUID.randomUUID()}\n"
        val states = ArrayList<MermaidState>()
        compose.setContent {
            CompositionLocalProvider(LocalMermaidStyle provides MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST)) {
                Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { states.add(it) })
            }
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        val scene = (states.last() as MermaidState.Ready).diagram.scene
        var literals = 0
        val stack = ArrayList<DrawOp>(scene.ops)
        while (stack.isNotEmpty()) {
            when (val op = stack.removeAt(stack.size - 1)) {
                is DrawOp.Group -> stack.addAll(op.ops)
                is DrawOp.Rect -> if (op.fill is ColorRef.Literal) literals++
                is DrawOp.Path -> if (op.fill is ColorRef.Literal) literals++
                is DrawOp.Text -> if (op.color is ColorRef.Literal) literals++
                is DrawOp.Ellipse -> if (op.fill is ColorRef.Literal) literals++
            }
        }
        assertEquals(0, literals)
    }

    @Test
    fun contrastFollowsTheStyleOrTheSystem() {
        val seen = ArrayList<Boolean>()
        compose.setContent {
            seen.add(rememberHighContrast(MermaidStyle()))
            seen.add(rememberHighContrast(MermaidStyle(contrast = MermaidContrast.HIGH)))
            seen.add(rememberHighContrast(MermaidStyle(contrast = MermaidContrast.STANDARD)))
        }
        compose.waitForIdle()
        assertFalse(seen[0]) // no system setting on Robolectric
        assertTrue(seen[1])
        assertFalse(seen[2])
    }

    @Test
    fun aFontFamilyBecomesANamedFont() {
        var font: MermaidFont? = null
        compose.setContent { font = rememberMermaidFont("MermaidLocalsTestSerif", FontFamily.Serif) }
        compose.waitForIdle()
        assertEquals(MermaidFont.Named("MermaidLocalsTestSerif"), font)
    }
}
