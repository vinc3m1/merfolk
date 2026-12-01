package com.makeramen.merfolk.compose

import com.makeramen.merfolk.android.MermaidRenderLoop
import com.makeramen.merfolk.core.MermaidDiagram

/**
 * Which content a `Mermaid()` shows, by the render loop's rule, the one rule for new content in this
 * module: a source with its content id continues the last source unless
 * [MermaidRenderLoop.isNewContent] says otherwise (a new id, or with none a source that does not
 * start with the last), and a given diagram continues the last given one when it is the same object
 * or comes from the same stream (its lineage, the render loop's content identity, which a streamed
 * source's diagrams share as it grows). A source and a given diagram never continue each other, as
 * on `MermaidView`.
 */
internal sealed class ContentKey {
    /** True when this is the same content as [last]: what was kept for [last] (the zoom) is kept. */
    abstract fun continues(last: ContentKey): Boolean

    class Source(val source: String, val id: Any?) : ContentKey() {
        override fun continues(last: ContentKey): Boolean =
            last is Source && !MermaidRenderLoop.isNewContent(last.source, last.id, source, id)
    }

    class Given(val diagram: MermaidDiagram) : ContentKey() {
        override fun continues(last: ContentKey): Boolean {
            if (last !is Given) return false
            val before = last.diagram
            // A headless render's diagrams have no stream (lineage 0): each is its own content.
            return before === diagram || (diagram.lineage != 0L && diagram.lineage == before.lineage)
        }
    }
}

/**
 * Numbers the contents shown, by [ContentKey.continues]: a new number for each new content. The
 * composable's render state ([rememberMermaidState]: a new render loop for new content) and the
 * viewport state ([MermaidViewportState.content]: the zoom reset, a touch on the last content ended)
 * each keep one, fed the same keys.
 */
internal class ContentLineage {
    private var last: ContentKey? = null

    /** The number of the content [last] belongs to. */
    var generation: Int = 0
        private set

    /** Records [key] as the content shown; true when it is new content (never for the first). */
    fun show(key: ContentKey): Boolean {
        val before = last
        last = key
        if (before == null || key.continues(before)) return false
        generation++
        return true
    }
}
