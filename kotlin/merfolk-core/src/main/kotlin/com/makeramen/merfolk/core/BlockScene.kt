package com.makeramen.merfolk.core

// The block diagram's scene: internal. Port changes line by line to BlockScene.swift.

internal object BlockScene {
    fun scene(model: BlockModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult =
        Families.notDrawnYet("Block diagrams")

    fun estimate(model: BlockModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = EstimatedSize(0.0, 0.0)

    fun elementIds(model: BlockModel): List<String> = emptyList()
}
