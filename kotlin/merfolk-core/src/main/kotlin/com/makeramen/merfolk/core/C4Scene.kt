package com.makeramen.merfolk.core

internal object C4Scene {
    fun scene(model: C4Model, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult =
        Families.notDrawnYet("C4 diagrams")

    fun estimate(model: C4Model, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = EstimatedSize.ZERO

    fun elementIds(model: C4Model): List<String> = emptyList()
}
