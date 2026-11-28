# MarkdownUI (SwiftUI)

[MarkdownUI](https://github.com/gonzalezreal/swift-markdown-ui) gives a code block style its language and text, so a style can draw `mermaid` blocks with merfolk's `MermaidView` and every other block as before.

```swift
.package(url: "https://github.com/gonzalezreal/swift-markdown-ui", from: "2.4.1"),
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// target: .product(name: "MarkdownUI", package: "swift-markdown-ui"), .product(name: "MerfolkSwiftUI", package: "merfolk")
```

```swift
import MarkdownUI
import MerfolkSwiftUI
import SwiftUI

/// A chat message drawn by MarkdownUI, with ```mermaid fences drawn by merfolk. `isComplete` is the
/// message's: while it is false, a diagram draws the statements that have arrived and holds back errors.
struct MarkdownUIMessage: View {
    let markdown: String
    let isComplete: Bool

    var body: some View {
        Markdown(markdown)
            .markdownBlockStyle(\.codeBlock) { configuration in
                if configuration.language == "mermaid" {
                    MermaidView(configuration.content, isComplete: isComplete)
                        .onMermaidTap { event in
                            if let url = DiagramLinks.allowedURL(event) { UIApplication.shared.open(url) }
                        }
                } else {
                    configuration.label
                        .padding()
                        .background(Color.secondary.opacity(0.1))
                }
            }
    }
}
```

`DiagramLinks` is the README's ("Opening a tapped link safely"); in a view, `@Environment(\.openURL)` is the SwiftUI way to open it. `isComplete` is the message's (see [Streaming](README.md#streaming)).

MarkdownUI is in maintenance mode; its author's successor is [Textual](ios-textual.md). MarkdownUI and Down each bring their own copy of the cmark parser and cannot be built into the same target.

Checked to compile on 2026-11-27 with MarkdownUI 2.4.1.
