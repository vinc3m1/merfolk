package com.makeramen.merfolk.compose

import androidx.compose.ui.geometry.Rect
import com.makeramen.merfolk.core.MermaidBounds

// The Compose parts of merfolk-core's values: what needs a Compose geometry type. merfolk-android's
// MermaidValues.kt has the Android View's (`toRectF`).

/**
 * These bounds as a Compose [Rect] (`left`, `top`, `right`, `bottom`): a tap event's `viewBounds` is
 * in the composable's own pixels, so it places a popup or a highlight over the element as it is
 * drawn.
 */
public fun MermaidBounds.toRect(): Rect = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
