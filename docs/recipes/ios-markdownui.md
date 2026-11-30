# MarkdownUI (SwiftUI)

[MarkdownUI](https://github.com/gonzalezreal/swift-markdown-ui) draws Markdown with `Markdown`. The message is split with merfolk's `MermaidMarkdown.split` ([how](README.md#splitting-a-message-at-its-mermaid-fences)); `Markdown` draws each text part and merfolk's `MermaidView` each diagram, in a `VStack`.

```swift
.package(url: "https://github.com/gonzalezreal/swift-markdown-ui", from: "2.4.1"),
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// target: .product(name: "MarkdownUI", package: "swift-markdown-ui"), .product(name: "MerfolkSwiftUI", package: "merfolk")
```

```swift
import MarkdownUI
import MerfolkSwiftUI
import SwiftUI

/// A chat message drawn by MarkdownUI, with ```mermaid fences drawn by merfolk. Pass the whole text so
/// far, with `isComplete` false while it streams: each diagram draws the statements that have arrived, and
/// finishes once its fence closes.
struct MarkdownUIMessage: View {
    let messageID: String
    let markdown: String
    let isComplete: Bool
    var style = MermaidStyle()

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            // Each part by where it starts in the message, which does not change as the message grows.
            ForEach(MermaidMarkdown.split(markdown, isComplete: isComplete), id: \.range.start) { part in
                switch part {
                case .text(let text):
                    Markdown(text.markdown)
                case .diagram(let diagram):
                    MermaidView(diagram.source, isComplete: diagram.isComplete, contentID: "\(messageID)-\(diagram.index)")
                }
            }
        }
        .mermaidStyle(style)
        .onMermaidTap { event in
            if let url = DiagramLinks.allowedURL(event) { UIApplication.shared.open(url) }
        }
    }
}
```

`DiagramLinks` is the README's ("Opening a tapped link safely"); in a view, `@Environment(\.openURL)` is the SwiftUI way to open it. Each diagram's content id is the message's id and its place in the message. A code block style (`.markdownBlockStyle(\.codeBlock)`, with `configuration.language`) could draw the fences instead, but every diagram would then stay incomplete until the whole message is, and have no content id.

MarkdownUI is in maintenance mode; its author's successor is [Textual](ios-textual.md). MarkdownUI and Down each bring their own copy of the cmark parser and cannot be built into the same target.

Checked to compile on 2026-11-27 with MarkdownUI 2.4.1, before the move to `MermaidMarkdown.split` (see [the recipes' README](README.md)).
