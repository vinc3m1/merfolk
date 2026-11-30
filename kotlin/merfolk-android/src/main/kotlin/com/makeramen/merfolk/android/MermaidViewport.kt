package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MermaidBounds
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidViewport

/** Scales within 1% are the same stop, as on iOS. */
private const val SAME_SCALE = 1.01

/** Where [v] has [diagram] in a [width] x [height] px content box: merfolk-core's [MermaidViewport] for `MermaidView`. */
internal fun viewportOf(v: DiagramViewport, diagram: MermaidDiagram, width: Int, height: Int): MermaidViewport {
    val fit = v.fit()
    val left = fit.toDiagramX(0f).coerceIn(0.0, diagram.width)
    val top = fit.toDiagramY(0f).coerceIn(0.0, diagram.height)
    val right = fit.toDiagramX(width.toFloat()).coerceIn(0.0, diagram.width)
    val bottom = fit.toDiagramY(height.toFloat()).coerceIn(0.0, diagram.height)
    val rest = v.baseZoom
    return MermaidViewport(
        v.zoom, MermaidBounds(left, top, right - left, bottom - top), v.minZoom, v.maxZoom, v.isUserTransformed,
        v.zoom <= rest * SAME_SCALE && v.zoom * SAME_SCALE >= rest,
    )
}
