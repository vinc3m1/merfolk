# multiplatform-markdown-renderer (Jetpack Compose)

mikepenz's [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) draws Markdown with `Markdown()`. The message is split with merfolk's `MermaidMarkdown.split` ([how](README.md#splitting-a-message-at-its-mermaid-fences)); `Markdown()` draws each text part and merfolk's `Mermaid()` each diagram, in a `Column`.

```kotlin
dependencies {
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.46.0")
    implementation("com.makeramen:merfolk-compose:0.1.0")
}
```

Version 0.46.0 brings Compose 1.12, which needs `compileSdk` 37; older versions of the library work the same way with older Compose.

```kotlin
package com.example.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.core.MarkdownPart
import com.makeramen.merfolk.core.MermaidMarkdown
import com.makeramen.merfolk.core.MermaidStyle
import com.mikepenz.markdown.m3.Markdown

/**
 * A chat message drawn by mikepenz's multiplatform-markdown-renderer, with ```mermaid fences drawn
 * by merfolk. Pass the whole text so far, with [isComplete] false while it streams: each diagram draws
 * the statements that have arrived, and finishes once its fence closes.
 */
@Composable
fun MarkdownMessage(
    messageId: String,
    markdown: String,
    isComplete: Boolean,
    modifier: Modifier = Modifier,
    style: MermaidStyle = MermaidStyle(),
) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (part in MermaidMarkdown.split(markdown, isComplete)) {
            // Keyed by where the part starts in the message, which does not change as the message grows.
            key(part.range.start) {
                when (part) {
                    is MarkdownPart.Text -> Markdown(content = part.markdown)
                    is MarkdownPart.Diagram -> Mermaid(
                        part.source,
                        modifier = Modifier.fillMaxWidth(),
                        isComplete = part.isComplete,
                        contentId = "$messageId-${part.index}",
                        style = style,
                        onTap = { event -> openDiagramLink(context, event) },
                    )
                }
            }
        }
    }
}
```

`openDiagramLink` is the README's ("Opening a tapped link safely"). Each `Mermaid()` keeps its stream across recompositions by its key, so a diagram that grows token by token continues it; its content id is the message's id and its place in the message. The library's own `codeFence` component could draw the fences instead, but every diagram would then stay incomplete until the whole message is, and have no content id.

Checked to compile on 2026-11-27 with multiplatform-markdown-renderer 0.46.0, before the move to `MermaidMarkdown.split` (see [the recipes' README](README.md)).
