package com.makeramen.merfolk.compose.golden

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import com.github.takahirom.roborazzi.captureRoboImage
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.core.scenejson.ViewCases
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * End to end through the Compose `Mermaid()` (docs/testing.md, "Golden images"): the subgraph sample
 * from conformance/render/views/ in a 360 dp wide composable at 2x density, light and night, compared
 * with its golden once the render is ready. The same case as merfolk-android's ViewGoldenTest and
 * swift/Tests/MerfolkGoldenTests/ViewGoldenTests.swift; the comparison is the one in merfolk-android's
 * golden/Goldens.kt.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ComposeGoldenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w360dp-h800dp-notnight-xhdpi")
    fun subgraphSampleLight() = check("light")

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi")
    fun subgraphSampleDark() = check("dark")

    private fun check(scheme: String) {
        val case = ViewCases.load(File(property("merfolk.renderDir"))).single { it.name == "flowchart-subgraphs" }
        assertEquals("the qualifiers above are 360 dp wide", 360.0, case.width, 0.0)
        var ready = false
        compose.setContent {
            Mermaid(case.source, Modifier.fillMaxWidth(), onStateChange = { if (it is MermaidState.Ready) ready = true })
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(property("merfolk.goldenDir"), "views/compose_${case.name}_$scheme.png"), options())
    }

    private fun property(name: String): String = System.getProperty(name) ?: error("$name is not set: run the golden tests through Gradle")

    private fun options() = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(
            imageComparator = SimpleImageComparator(maxDistance = 0.007f),
            resultValidator = ThresholdValidator(0.0003f),
        ),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 1.0),
    )
}
