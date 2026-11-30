# Textual (SwiftUI)

[Textual](https://github.com/gonzalezreal/textual) (iOS 18 or newer) draws Markdown with `StructuredText`. Its code block style does not expose a block's text, so the message is split with merfolk's `MermaidMarkdown.split` first ([how](README.md#splitting-a-message-at-its-mermaid-fences)), and each part is drawn by `StructuredText` or merfolk's `MermaidView`.

```swift
.package(url: "https://github.com/gonzalezreal/textual", from: "0.5.0"),
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// target: .product(name: "Textual", package: "textual"), .product(name: "MerfolkSwiftUI", package: "merfolk")
```

```swift
import MerfolkSwiftUI
import SwiftUI
import Textual

/// A chat message drawn by Textual, with ```mermaid fences drawn by merfolk. Pass the whole text so far,
/// with `isComplete` false while it streams: each diagram draws the statements that have arrived, and
/// finishes once its fence closes.
struct TextualMessage: View {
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
                    StructuredText(markdown: text.markdown)
                case .diagram(let diagram):
                    MermaidView(diagram.source, isComplete: diagram.isComplete, contentID: "\(messageID)-\(diagram.index)")
                }
            }
        }
        .mermaidStyle(style)
    }
}
```

Each diagram keeps its view while the message grows, and its content id is the message's id and its place in the message. Add `.onMermaidTap` to open links (README, "Opening a tapped link safely").

Checked to compile on 2026-11-27 with Textual 0.5.0, before the move to `MermaidMarkdown.split` (see [the recipes' README](README.md)).
