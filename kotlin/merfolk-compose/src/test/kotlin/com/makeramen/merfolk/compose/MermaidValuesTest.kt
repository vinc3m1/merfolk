package com.makeramen.merfolk.compose

import androidx.compose.ui.geometry.Rect
import com.makeramen.merfolk.core.MermaidBounds
import org.junit.Assert.assertEquals
import org.junit.Test

/** merfolk-core's bounds as a Compose [Rect]: a tap event's `viewBounds` placed over the element. */
class MermaidValuesTest {
    @Test
    fun boundsAreARect() {
        val rect = MermaidBounds(10.0, 20.0, 30.5, 40.25).toRect()
        assertEquals(Rect(10f, 20f, 40.5f, 60.25f), rect)
        assertEquals(30.5f, rect.width, 0f)
        assertEquals(40.25f, rect.height, 0f)
    }
}
