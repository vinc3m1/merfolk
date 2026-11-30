package com.makeramen.merfolk.android

import android.graphics.RectF
import android.os.Bundle
import com.makeramen.merfolk.core.MermaidBounds
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Android forms of merfolk-core's geometry: a [MermaidBounds] as a [RectF], and a
 * [MermaidViewportSnapshot] in a [Bundle] and back. The iOS forms are MermaidValuesTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MermaidValuesTest {
    @Test
    fun boundsAreARectF() {
        val rect = MermaidBounds(10.0, 20.0, 30.5, 40.25).toRectF()
        assertEquals(RectF(10f, 20f, 40.5f, 60.25f), rect)
        assertEquals(30.5f, rect.width(), 0f)
        assertEquals(40.25f, rect.height(), 0f)
    }

    @Test
    fun aSnapshotRoundTripsThroughABundle() {
        val snapshot = MermaidViewportSnapshot(2.5, 120.25, -3.0)
        val bundle = snapshot.toBundle()
        assertEquals(setOf("scale", "centerX", "centerY"), bundle.keySet())
        assertEquals(snapshot, MermaidViewportSnapshot.fromBundle(bundle))
        // Inside a host's own saved state, as onSaveInstanceState keeps it.
        val outer = Bundle().apply { putBundle("viewport", bundle) }
        assertEquals(snapshot, MermaidViewportSnapshot.fromBundle(outer.getBundle("viewport")))
    }

    @Test
    fun aMissingOrInvalidBundleIsNoSnapshot() {
        assertNull(MermaidViewportSnapshot.fromBundle(null))
        assertNull(MermaidViewportSnapshot.fromBundle(Bundle()))
        val noCentreY = MermaidViewportSnapshot(2.0, 1.0, 1.0).toBundle().apply { remove("centerY") }
        assertNull(MermaidViewportSnapshot.fromBundle(noCentreY))
        for (invalid in listOf(MermaidViewportSnapshot(0.0, 1.0, 1.0), MermaidViewportSnapshot(-2.0, 1.0, 1.0),
            MermaidViewportSnapshot(Double.NaN, 1.0, 1.0), MermaidViewportSnapshot(2.0, Double.POSITIVE_INFINITY, 1.0),
            MermaidViewportSnapshot(2.0, 1.0, Double.NaN))) {
            assertNull("$invalid", MermaidViewportSnapshot.fromBundle(invalid.toBundle()))
        }
        // A value of another type under a key is not a snapshot either.
        val wrongType = Bundle().apply {
            putString("scale", "2")
            putDouble("centerX", 1.0)
            putDouble("centerY", 1.0)
        }
        assertNull(MermaidViewportSnapshot.fromBundle(wrongType))
    }
}
