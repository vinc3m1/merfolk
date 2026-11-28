package com.makeramen.merfolk.android.golden

import android.graphics.Bitmap
import android.view.View
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File

/**
 * Where golden images live and how they are compared (docs/testing.md, "Golden images"). The Gradle
 * build (build-logic's merfolk.goldens) passes the directories and Roborazzi's mode as system
 * properties: verify, or with -Pmerfolk.recordGoldens compare and rewrite the goldens that changed.
 *
 * A pixel differs when its colour is further than [MAX_DISTANCE] from the golden's (Roborazzi's
 * perceptual distance, 0 to 1); an image fails when more than [CHANGED_PIXELS] of its pixels differ,
 * or its size changed. Robolectric's native canvas draws almost the same pixels on macOS arm64 and
 * Linux x86-64: when the goldens were recorded on a Mac, Linux differed in at most 0.012% of an image's
 * pixels (edge pixels of gradients and anti-aliased curves). The budget, 0.03%, absorbs that and no
 * more: a moved line, a changed colour or a missing marker changes far more pixels.
 */
internal object Goldens {
    const val MAX_DISTANCE = 0.007f
    const val CHANGED_PIXELS = 0.0003f

    val renderDir: File by lazy { dir("merfolk.renderDir") }
    val goldenDir: File by lazy { dir("merfolk.goldenDir") }

    // Made on first use, inside Robolectric's sandbox (Roborazzi reads its configuration).
    private val options by lazy {
        RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(
                imageComparator = SimpleImageComparator(maxDistance = MAX_DISTANCE),
                resultValidator = ThresholdValidator(CHANGED_PIXELS),
            ),
            recordOptions = RoborazziOptions.RecordOptions(resizeScale = 1.0),
        )
    }

    /**
     * Checks [bitmap] against the golden at [path] (relative to the golden directory). On a difference
     * the test fails and `<name>_compare.png` (golden, difference, actual side by side) and
     * `<name>_actual.png` are written to build/outputs/goldens/<task>/.
     */
    fun check(bitmap: Bitmap, path: String) {
        bitmap.captureRoboImage(File(goldenDir, path), options)
    }

    /** As [check], for what [view] draws. */
    fun check(view: View, path: String) {
        view.captureRoboImage(File(goldenDir, path), options)
    }

    private fun dir(property: String): File {
        val path = System.getProperty(property) ?: error("$property is not set: run the golden tests through Gradle")
        return File(path)
    }
}
