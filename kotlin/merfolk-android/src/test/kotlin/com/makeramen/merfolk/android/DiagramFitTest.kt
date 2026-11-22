package com.makeramen.merfolk.android

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagramFitTest {
    @Test
    fun naturalSizeWhenThereIsRoom() {
        val size = DiagramFit.desiredSize(100.0, 50.0, 2f, 1000)
        assertEquals(200, size[0])
        assertEquals(100, size[1])
        val fit = DiagramFit.of(100.0, 50.0, 2f, 200, 100)
        assertEquals(2f, fit.scale)
        assertEquals(1f, fit.zoom)
        assertEquals(0f, fit.offsetX)
    }

    @Test
    fun scalesDownToTheWidthAndTheHeightFollows() {
        val size = DiagramFit.desiredSize(400.0, 200.0, 2f, 400)
        assertEquals(400, size[0])
        assertEquals(200, size[1])
        val fit = DiagramFit.of(400.0, 200.0, 2f, 400, 200)
        assertEquals(0.5f, fit.zoom)
        assertEquals(1f, fit.scale)
    }

    @Test
    fun neverScalesUpAndCentresInAWiderBox() {
        val fit = DiagramFit.of(100.0, 50.0, 1f, 300, 50)
        assertEquals(1f, fit.zoom)
        assertEquals(100f, fit.offsetX)
        assertEquals(0f, fit.offsetY)
    }

    @Test
    fun fitsAShortBoxToo() {
        val fit = DiagramFit.of(100.0, 100.0, 1f, 100, 50)
        assertEquals(0.5f, fit.zoom)
        assertEquals(25f, fit.offsetX)
    }

    @Test
    fun unboundedWidthKeepsTheNaturalSize() {
        val size = DiagramFit.desiredSize(120.5, 30.0, 3f, null)
        assertEquals(362, size[0])
        assertEquals(90, size[1])
    }

    @Test
    fun aStickyBandPinsOnceItsPlaceScrollsOutOfSight() {
        // In sight: no shift. Scrolled 30 px past at scale 2: 15 points. Never past the scene's end.
        assertEquals(0f, StickyPin.shift(0.0, 100.0, 1000.0, 0f, 2f, 0f))
        assertEquals(15f, StickyPin.shift(0.0, 100.0, 1000.0, -30f, 2f, 0f))
        assertEquals(15f, StickyPin.shift(0.0, 100.0, 1000.0, 0f, 2f, 30f))
        assertEquals(900f, StickyPin.shift(0.0, 100.0, 1000.0, -5000f, 2f, 0f))
        assertEquals(0f, StickyPin.shift(0.0, 100.0, 1000.0, -30f, 0f, 0f))
    }

    @Test
    fun pointConversionsRoundTrip() {
        val fit = DiagramFit.of(400.0, 200.0, 2f, 400, 300)
        val x = fit.toViewX(123.0)
        val y = fit.toViewY(45.0)
        assertEquals(123.0, fit.toDiagramX(x), 1e-4)
        assertEquals(45.0, fit.toDiagramY(y), 1e-4)
    }
}
