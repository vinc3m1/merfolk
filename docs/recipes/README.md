# Recipes

How to draw the ```` ```mermaid ```` fences of a Markdown message with merfolk, in apps that already draw Markdown with another library. Each recipe is a small file to copy into your app and adapt; none of these libraries is a dependency of merfolk.

| Platform | Markdown library | Recipe | How |
|---|---|---|---|
| Android Views | [Markwon](https://github.com/noties/Markwon) | [android-markwon.md](android-markwon.md) | Markwon draws the text parts, `MermaidView` the diagrams, in a `LinearLayout` |
| Jetpack Compose | [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) (mikepenz) | [android-compose-markdown.md](android-compose-markdown.md) | `Markdown()` draws the text parts, `Mermaid()` the diagrams, in a `Column` |
| SwiftUI | [MarkdownUI](https://github.com/gonzalezreal/swift-markdown-ui) | [ios-markdownui.md](ios-markdownui.md) | `Markdown` draws the text parts, `MermaidView` the diagrams, in a `VStack` |
| SwiftUI | [Textual](https://github.com/gonzalezreal/textual) | [ios-textual.md](ios-textual.md) | `StructuredText` draws the text parts, `MermaidView` the diagrams, in a `VStack` |
| UIKit | [Down](https://github.com/johnxnguyen/Down) | [ios-down.md](ios-down.md) | Down draws the text parts into `UITextView`s, `MermaidUIView` the diagrams, in a `UIStackView` |

One more recipe is about colours, not Markdown: [android-material3.md](android-material3.md), `MermaidStyle.fromMaterial3(light, dark)`, which draws diagrams in a Compose app's Material 3 colours (merfolk-compose has no Material dependency). The demo app compiles it, and `RecipeSnippetTest` checks the copy in the recipe.

Every recipe splits the message with merfolk's `MermaidMarkdown.split` (below). The recipes were checked to compile on 2026-11-27, in throwaway apps outside this repository, against Markwon 4.6.2 and multiplatform-markdown-renderer 0.46.0 (Android Gradle plugin 9.5.1), MarkdownUI 2.4.1, Textual 0.5.0 and Down 0.11.0 (Xcode 27.2, iOS Simulator), with the copy-paste splitter they had then. On 2026-11-30 they moved to `MermaidMarkdown.split` and gained content ids and a style. That day the Markwon, Compose, MarkdownUI and Down recipes were compiled once more with the Markdown library's view swapped for a plain one (`TextView`, `BasicText`, `Text`, `NSAttributedString`), in a debug build of merfolk's Android modules and an iOS Simulator build of its Swift package, but not against the libraries themselves. CI builds none of the recipes; the loop over the parts and the diagnostic mapping below are compiled and run by the core tests (`RecipeSnippetTest` in Kotlin, `RecipeSnippetTests` in Swift).

## Splitting a message at its mermaid fences

`MermaidMarkdown.split`, in merfolk's core, cuts a message into Markdown text and mermaid fences as CommonMark reads them ([design](../design/2026-11-30-markdown-fences.md)):

- backtick and tilde fences; `mermaid` in any case, perhaps with more words after it;
- a longer outer fence holds shorter ones, so a ```` ```mermaid ```` example inside a ```` ````markdown ```` fence stays text;
- fences in list items and block quotes, with the item's indentation and the `>` taken off the diagram's source;
- `\n`, `\r\n` or `\r` line endings.

```kotlin
import com.makeramen.merfolk.core.MarkdownPart
import com.makeramen.merfolk.core.MermaidMarkdown

for (part in MermaidMarkdown.split(message.text, isComplete = message.isDone)) {
    when (part) {
        is MarkdownPart.Text -> showMarkdown(part.markdown)
        is MarkdownPart.Diagram -> showDiagram(part.source, part.isComplete, contentId = "${message.id}-${part.index}")
    }
}
```

```swift
import MerfolkCore

for part in MermaidMarkdown.split(message.text, isComplete: message.isDone) {
    switch part {
    case .text(let text): showMarkdown(text.markdown)
    case .diagram(let diagram): showDiagram(diagram.source, diagram.isComplete, contentID: "\(message.id)-\(diagram.index)")
    }
}
```

- A diagram's `isComplete` is its own: true once its fence has closed, so it finishes, and shows its errors, before the message does.
- `index` is the diagram's place among the message's diagrams, 0 for the first, and does not change as the message grows. With the message's id it is the view's content id: a recycled row never shows another message's diagram, and a diagram's zoom stays with it.
- Text that is only white space is left out. After a diagram in a list item, the item's next lines lose its indentation, so a paragraph indented four columns is not drawn as code.

### Errors in the message

A part's `range` is where it is in the message. A diagram's `messageRange` maps a diagnostic's range in its source (from `Merfolk().validate(diagram.source)`, or a view's failure) to the same place in the message, line and column included, through the list indentation and `>` the source lost:

```kotlin
for (d in Merfolk().validate(diagram.source).diagnostics) {
    val at = diagram.messageRange(d.range)
    println("${d.code} at line ${at.startLine}, column ${at.startColumn}: ${d.message}")
}
```

## Streaming

Every recipe takes the whole message so far and whether it is complete, as merfolk's views do. A diagram is drawn statement by statement while its text arrives and errors are held until the end, so pass `isComplete` faithfully: false until the last token, then true once.

While the message streams, `split` gives an unclosed fence as a diagram that is not complete, and holds back a last line that is still being typed and could open or close a fence (```` ``` ````, ```` ```mer ````), so a half-typed fence never flashes as text or code. A diagram appears when its opening line ends, keeps its index, and only grows.

Keep each diagram's view alive between updates. The recipes reuse views by position (Markwon, Down) or key them by the part (Compose, SwiftUI), so each update continues the same stream instead of starting a new one. In a recycled list row, start from fresh views when the row is bound to a different message (the recipes take a message id for that).

## Taps and links

A tapped element's `click` link is data; see the README, "Opening a tapped link safely", for a scheme allow-list. The recipes call `openDiagramLink` (Kotlin) or `DiagramLinks.allowedURL` (Swift) from there.

## Full screen

A tap on a diagram's empty space can open it full screen with the viewers in merfolk's UI modules (`MermaidViewer` in Compose and SwiftUI, `MermaidViewerController`, `MermaidViewerDialog`); the README's "Full screen" shows the few lines, and every recipe's diagram view takes the same `onBackgroundTap`.
