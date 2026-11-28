# multiplatform-markdown-renderer (Jetpack Compose)

mikepenz's [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) lets an app replace the composable it draws for a code fence. The recipe draws `mermaid` fences with merfolk's `Mermaid()` and leaves every other fence to the library.

```kotlin
dependencies {
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.46.0")
    implementation("com.makeramen:merfolk-compose:0.1.0")
}
```

Version 0.46.0 brings Compose 1.12, which needs `compileSdk` 37; older versions of the library work the same way with older Compose.

```kotlin
package com.example.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.makeramen.merfolk.compose.Mermaid
import com.mikepenz.markdown.compose.components.CurrentComponentsBridge
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode

/**
 * A chat message drawn by mikepenz's multiplatform-markdown-renderer, with ```mermaid fences drawn
 * by merfolk. [isComplete] is the message's: while it is false, a diagram draws the statements that
 * have arrived and holds back errors.
 */
@Composable
fun MarkdownMessage(markdown: String, isComplete: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Markdown(
        content = markdown,
        modifier = modifier,
        components = markdownComponents(
            codeFence = { model ->
                val language = model.node.findChildOfType(MarkdownTokenTypes.FENCE_LANG)
                    ?.getTextInNode(model.content)?.toString()?.trim()
                if (language == "mermaid") {
                    MarkdownCodeFence(model.content, model.node) { code, _, _ ->
                        Mermaid(
                            code,
                            isComplete = isComplete,
                            modifier = Modifier.fillMaxWidth(),
                            onTap = { event -> openDiagramLink(context, event) },
                        )
                    }
                } else {
                    CurrentComponentsBridge.codeFence(model)
                }
            },
        ),
    )
}
```

`openDiagramLink` is the README's ("Opening a tapped link safely"). Compose keeps each `Mermaid()` across recompositions by its place in the message, so a diagram that grows token by token continues its stream. `isComplete` is the message's (see [Streaming](README.md#streaming)).

Checked to compile on 2026-11-27 with multiplatform-markdown-renderer 0.46.0.
