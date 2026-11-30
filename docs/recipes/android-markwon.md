# Markwon (Android Views)

[Markwon](https://github.com/noties/Markwon) draws Markdown into a `TextView`, which cannot hold a view. So the message is split with merfolk's `MermaidMarkdown.split` ([how](README.md#splitting-a-message-at-its-mermaid-fences)), Markwon draws each text part into a `TextView`, and each diagram is a `MermaidView`, in a vertical `LinearLayout`.

```kotlin
dependencies {
    implementation("io.noties.markwon:core:4.6.2")
    implementation("com.makeramen:merfolk-android:0.1.0")
}
```

```kotlin
package com.example.chat

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MarkdownPart
import com.makeramen.merfolk.core.MermaidMarkdown
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import io.noties.markwon.Markwon

/**
 * One chat message: Markdown drawn by Markwon, with each ```mermaid fence drawn by a MermaidView.
 * Call [setMessage] with the whole text so far on every token, and once more with
 * `isComplete = true`. Children are reused by position, so a growing diagram keeps its view (and its
 * streaming state); a different [messageId] (a recycled list row) starts from fresh views.
 */
class MarkwonMessageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {
    private val markwon: Markwon = Markwon.create(context)
    private var messageId: Any? = null

    /** Called when a diagram element is tapped; see "Opening a tapped link" in the README. */
    var onDiagramTap: ((MermaidTapEvent) -> Unit)? = null

    /** The diagrams' colours and fonts, such as your theme's (README, "Theming"). */
    var diagramStyle: MermaidStyle = MermaidStyle()

    init {
        orientation = VERTICAL
    }

    fun setMessage(messageId: Any, markdown: String, isComplete: Boolean) {
        if (messageId != this.messageId) {
            removeAllViews()
            this.messageId = messageId
        }
        val parts = MermaidMarkdown.split(markdown, isComplete)
        parts.forEachIndexed { index, part ->
            when (part) {
                is MarkdownPart.Text -> {
                    val view = childAt<TextView>(index) { TextView(context) }
                    markwon.setMarkdown(view, part.markdown)
                }
                is MarkdownPart.Diagram -> {
                    val view = childAt<MermaidView>(index) {
                        MermaidView(context).apply { onTap = { event -> onDiagramTap?.invoke(event) } }
                    }
                    view.style = diagramStyle
                    // The content id: this message's, and the diagram's place in it.
                    view.setSource(part.source, part.isComplete, contentId = "$messageId-${part.index}")
                }
            }
        }
        while (childCount > parts.size) removeViewAt(childCount - 1)
    }

    /** The child at [index] if it is a [T], or a new one from [create] in its place. */
    private inline fun <reified T : android.view.View> childAt(index: Int, create: () -> T): T {
        val existing = getChildAt(index)
        if (existing is T) return existing
        if (existing != null) removeViewAt(index)
        val view = create()
        addView(view, index, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return view
    }
}
```

Use it as a chat row:

```kotlin
val message = MarkwonMessageView(context)
message.onDiagramTap = { event -> openDiagramLink(context, event) }
// On every token, and once more when the reply is complete:
message.setMessage(reply.id, reply.textSoFar, isComplete = reply.isDone)
```

In a `RecyclerView`, call `setMessage` from `onBindViewHolder`: the message id makes a reused row start from fresh views.

Checked to compile on 2026-11-27 with Markwon 4.6.2 (Markwon's last release, 2021), before the move to `MermaidMarkdown.split` (see [the recipes' README](README.md)).
