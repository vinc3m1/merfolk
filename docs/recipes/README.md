# Recipes

How to draw the ```` ```mermaid ```` fences of a Markdown message with merfolk, in apps that already draw Markdown with another library. Each recipe is a small file to copy into your app and adapt; none of these libraries is a dependency of merfolk.

| Platform | Markdown library | Recipe | How |
|---|---|---|---|
| Android Views | [Markwon](https://github.com/noties/Markwon) | [android-markwon.md](android-markwon.md) | split the message at its mermaid fences; Markwon draws the text, `MermaidView` the diagrams |
| Jetpack Compose | [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) (mikepenz) | [android-compose-markdown.md](android-compose-markdown.md) | replace its code fence component for `mermaid` fences |
| SwiftUI | [MarkdownUI](https://github.com/gonzalezreal/swift-markdown-ui) | [ios-markdownui.md](ios-markdownui.md) | a code block style that draws `mermaid` blocks |
| SwiftUI | [Textual](https://github.com/gonzalezreal/textual) | [ios-textual.md](ios-textual.md) | split the message; Textual draws the text, `MermaidView` the diagrams |
| UIKit | [Down](https://github.com/johnxnguyen/Down) | [ios-down.md](ios-down.md) | split the message; Down draws the text, `MermaidUIView` the diagrams |

Checked to compile on 2026-11-27, against merfolk at that day's main, in throwaway apps outside this repository: Markwon 4.6.2 and multiplatform-markdown-renderer 0.46.0 (Android Gradle plugin 9.5.1), MarkdownUI 2.4.1, Textual 0.5.0 and Down 0.11.0 (Xcode 27.2, iOS Simulator). The splitters below were also run on a handful of cases (a complete message, an open fence while streaming, a half-typed fence, a longer tilde fence, another language's fence).

## Streaming

Every recipe takes the whole message so far and whether it is complete, as merfolk's views do. A diagram is drawn statement by statement while its text arrives and errors are held until the end, so pass `isComplete` faithfully: false until the last token, then true once.

Where a recipe splits the message itself (Markwon, Textual, Down), it also knows when one fence has closed, and finishes that diagram before the message ends. Where the Markdown library owns the parsing (compose-markdown, MarkdownUI), every diagram in the message stays incomplete until the message is: the drawing is the same, only errors wait longer.

Keep the diagram's view alive between updates (the recipes reuse views by position, or let Compose and SwiftUI keep them by structure), so each update continues the same stream instead of starting a new one. In a recycled list row, start from fresh views when the row is bound to a different message (the recipes take a message id for that).

## Taps and links

A tapped element's `click` link is data; see the README, "Opening a tapped link safely", for a scheme allow-list. The recipes call `openDiagramLink` (Kotlin) or `DiagramLinks.allowedURL` (Swift) from there.

## Full screen

A tap on a diagram's empty space can open it full screen with the viewers in merfolk's UI modules (`MermaidViewer` in Compose and SwiftUI, `MermaidViewerController`, `MermaidViewerDialog`); the README's "Full screen" shows the few lines, and every recipe's diagram view takes the same `onBackgroundTap`.

## Splitting a message at its mermaid fences

The splitter the Markwon, Textual and Down recipes share. It finds top-level fences only (a fence inside a list or a block quote stays in the text), and holds back a last line that may still become a fence, so a half-typed ```` ```merm ```` never flashes as text.

**Kotlin**

```kotlin
package com.example.chat

/** A piece of a Markdown message: Markdown text, or the source inside a ```mermaid fence. */
sealed interface MarkdownPart {
    class Text(val markdown: String) : MarkdownPart

    /** [isComplete] is false while the fence is still open in a message that is still arriving. */
    class Diagram(val source: String, val isComplete: Boolean) : MarkdownPart
}

private val fenceOpen = Regex("""^ {0,3}(`{3,}|~{3,})[ \t]*mermaid([ \t].*)?$""")

/**
 * Splits [markdown] at its top-level ```mermaid (or ~~~mermaid) fences. Pass the whole message so
 * far each time, with [messageIsComplete] false while it is still arriving: a fence that is still
 * open is then an incomplete diagram, and a last line that may still become a fence is held back.
 * Fences inside lists or block quotes stay in the text.
 */
fun splitMermaid(markdown: String, messageIsComplete: Boolean): List<MarkdownPart> {
    val parts = ArrayList<MarkdownPart>()
    val lines = markdown.split('\n')
    val text = StringBuilder()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val open = fenceOpen.matchEntire(line)
        if (open == null) {
            val isLast = i == lines.size - 1
            // A last line such as "``" or "```merm" may still become a fence: hold it back.
            val mayOpen = isLast && !messageIsComplete && line.trimStart().let { it.startsWith("``") || it.startsWith("~~") }
            if (!mayOpen) text.append(line).append(if (isLast) "" else "\n")
            i++
            continue
        }
        val fence = open.groupValues[1]
        val close = Regex("^ {0,3}" + Regex.escape(fence.substring(0, 1)) + "{" + fence.length + ",}[ \t]*$")
        val body = StringBuilder()
        var closed = false
        i++
        while (i < lines.size) {
            val l = lines[i++]
            if (close.matches(l)) {
                closed = true
                break
            }
            // No line break after a last line that is still arriving: merfolk draws a statement
            // only once its line has ended.
            body.append(l)
            if (i < lines.size) body.append('\n')
        }
        if (text.isNotBlank()) parts += MarkdownPart.Text(text.toString())
        text.setLength(0)
        parts += MarkdownPart.Diagram(body.toString(), isComplete = closed || messageIsComplete)
    }
    if (text.isNotBlank()) parts += MarkdownPart.Text(text.toString())
    return parts
}
```

**Swift**

```swift
import Foundation

/// A piece of a Markdown message: Markdown text, or the source inside a ```mermaid fence.
enum MarkdownPart: Equatable {
    case text(String)
    /// `isComplete` is false while the fence is still open in a message that is still arriving.
    case diagram(source: String, isComplete: Bool)
}

/// Splits `markdown` at its top-level ```mermaid (or ~~~mermaid) fences. Pass the whole message so
/// far each time, with `messageIsComplete` false while it is still arriving: a fence that is still
/// open is then an incomplete diagram, and a last line that may still become a fence is held back.
/// Fences inside lists or block quotes stay in the text.
func splitMermaid(_ markdown: String, messageIsComplete: Bool) -> [MarkdownPart] {
    var parts: [MarkdownPart] = []
    let lines = markdown.components(separatedBy: "\n")
    var text = ""
    var i = 0
    while i < lines.count {
        let line = lines[i]
        guard let fence = openingFence(line) else {
            let isLast = i == lines.count - 1
            // A last line such as "``" or "```merm" may still become a fence: hold it back.
            let trimmed = line.drop(while: { $0 == " " })
            let mayOpen = isLast && !messageIsComplete && (trimmed.hasPrefix("``") || trimmed.hasPrefix("~~"))
            if !mayOpen { text += line + (isLast ? "" : "\n") }
            i += 1
            continue
        }
        var body = ""
        var closed = false
        i += 1
        while i < lines.count {
            let l = lines[i]
            i += 1
            if isClosingFence(l, fence) {
                closed = true
                break
            }
            // No line break after a last line that is still arriving: merfolk draws a statement
            // only once its line has ended.
            body += l
            if i < lines.count { body += "\n" }
        }
        if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { parts.append(.text(text)) }
        text = ""
        parts.append(.diagram(source: body, isComplete: closed || messageIsComplete))
    }
    if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { parts.append(.text(text)) }
    return parts
}

/// The fence (```` ``` ```` or `~~~`, three or more) that opens a mermaid block on `line`, or nil.
private func openingFence(_ line: String) -> Substring? {
    var rest = Substring(line)
    let indent = rest.prefix(while: { $0 == " " }).count
    guard indent <= 3 else { return nil }
    rest = rest.dropFirst(indent)
    guard let mark = rest.first, mark == "`" || mark == "~" else { return nil }
    let fence = rest.prefix(while: { $0 == mark })
    guard fence.count >= 3 else { return nil }
    let info = rest.dropFirst(fence.count).trimmingCharacters(in: .whitespaces)
    let word = info.split(separator: " ", maxSplits: 1).first.map(String.init) ?? ""
    return word == "mermaid" ? fence : nil
}

private func isClosingFence(_ line: String, _ fence: Substring) -> Bool {
    var rest = Substring(line)
    let indent = rest.prefix(while: { $0 == " " }).count
    guard indent <= 3, let mark = fence.first else { return false }
    rest = rest.dropFirst(indent)
    let run = rest.prefix(while: { $0 == mark })
    return run.count >= fence.count && rest.dropFirst(run.count).allSatisfy { $0 == " " || $0 == "\t" }
}
```
