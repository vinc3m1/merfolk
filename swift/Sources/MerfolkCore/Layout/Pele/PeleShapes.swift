// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/svg/shapes.ts: `endSide` only. Copyright (c)
// 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. Pele's shape table (sizes, insets, spans) is not ported: merfolk sizes its own shapes
// and moves route ends onto its own outlines (LayoutFlowchart.swift, Outline.inset). Port changes
// line by line to PeleShapes.kt.

// The side of a node's layout box that a route end lies on: 0 top, 1 right, 2 bottom, 3 left, or -1 for none.
package func endSide(_ route: [Double], _ at: Int, _ c: CNode) -> Int {
    let dx = route[at] - c.x
    let dy = route[at + 1] - c.y
    if abs(abs(dy) - c.h / 2) < 0.5 { return dy < 0 ? 0 : 2 }
    if abs(abs(dx) - c.w / 2) < 0.5 { return dx < 0 ? 3 : 1 }
    return -1
}
