# Textual (SwiftUI)

[Textual](https://github.com/gonzalezreal/textual) (iOS 18 or newer) draws Markdown with `StructuredText`. Its code block style does not expose a block's text, so the message is split at its mermaid fences first ([the splitter](README.md#splitting-a-message-at-its-mermaid-fences)), and each part is drawn by `StructuredText` or merfolk's `MermaidView`.

```swift
.package(url: "https://github.com/gonzalezreal/textual", from: "0.5.0"),
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// target: .product(name: "Textual", package: "textual"), .product(name: "MerfolkSwiftUI", package: "merfolk")
```

```swift
import MerfolkSwiftUI
import SwiftUI
import Textual

/// A chat message drawn by Textual, with ```mermaid fences drawn by merfolk. Textual's code block
/// style does not expose a block's text, so the message is split at its mermaid fences first
/// (`splitMermaid`) and each piece drawn by the view that suits it.
struct TextualMessage: View {
    let markdown: String
    let isComplete: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ForEach(Array(splitMermaid(markdown, messageIsComplete: isComplete).enumerated()), id: \.offset) { _, part in
                switch part {
                case .text(let text):
                    StructuredText(markdown: text)
                case .diagram(let source, let complete):
                    MermaidView(source, isComplete: complete)
                }
            }
        }
    }
}
```

The parts are identified by position, so a diagram keeps its view while the message grows. Add `.onMermaidTap` to open links (README, "Opening a tapped link safely").

Checked to compile on 2026-11-27 with Textual 0.5.0.
