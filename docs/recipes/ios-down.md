# Down (UIKit)

[Down](https://github.com/johnxnguyen/Down) renders Markdown to an `NSAttributedString`, which cannot hold a view. So the message is split at its mermaid fences ([the splitter](README.md#splitting-a-message-at-its-mermaid-fences)), Down draws each text part into a `UITextView`, and each diagram is a `MermaidUIView`, in a vertical `UIStackView`.

```swift
.package(url: "https://github.com/johnxnguyen/Down", from: "0.11.0"),
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// target: .product(name: "Down", package: "Down"), .product(name: "MerfolkUIKit", package: "merfolk")
```

```swift
import Down
import MerfolkUIKit
import UIKit

/// One chat message for UIKit: Markdown drawn by Down into a `UITextView`, with each ```mermaid fence
/// drawn by a `MermaidUIView`. Call `setMessage` with the whole text so far on every token, and once
/// more with `isComplete: true`. Views are reused by position, so a growing diagram keeps its view
/// (and its streaming state); a different `messageID` (a reused cell) starts from fresh views.
final class DownMessageView: UIStackView {
    private var messageID: AnyHashable?
    /// Called when a diagram element is tapped; see "Opening a tapped link safely" in the README.
    var onDiagramTap: ((MermaidTapEvent) -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        axis = .vertical
        spacing = 12
    }

    required init(coder: NSCoder) {
        fatalError("init(coder:) is not used")
    }

    func setMessage(id: AnyHashable, markdown: String, isComplete: Bool) {
        if id != messageID {
            arrangedSubviews.forEach { $0.removeFromSuperview() }
            messageID = id
        }
        let parts = splitMermaid(markdown, messageIsComplete: isComplete)
        for (index, part) in parts.enumerated() {
            switch part {
            case .text(let text):
                let view = arranged(at: index) { () -> UITextView in
                    let textView = UITextView()
                    textView.isScrollEnabled = false
                    textView.isEditable = false
                    textView.backgroundColor = .clear
                    return textView
                }
                // Down renders through WebKit's HTML import: on the main thread, as here.
                view.attributedText = (try? Down(markdownString: text).toAttributedString()) ?? NSAttributedString(string: text)
            case .diagram(let source, let complete):
                let view = arranged(at: index) { () -> MermaidUIView in
                    let diagram = MermaidUIView()
                    diagram.onTap = { [weak self] event in self?.onDiagramTap?(event) }
                    return diagram
                }
                view.setSource(source, isComplete: complete)
            }
        }
        while arrangedSubviews.count > parts.count {
            arrangedSubviews.last?.removeFromSuperview()
        }
    }

    /// The arranged view at `index` if it is a `T`, or a new one from `make` in its place.
    private func arranged<T: UIView>(at index: Int, _ make: () -> T) -> T {
        if index < arrangedSubviews.count {
            if let view = arrangedSubviews[index] as? T { return view }
            arrangedSubviews[index].removeFromSuperview()
        }
        let view = make()
        insertArrangedSubview(view, at: index)
        return view
    }
}
```

Use it as a chat cell's content:

```swift
let message = DownMessageView()
message.onDiagramTap = { event in
    if let url = DiagramLinks.allowedURL(event) { UIApplication.shared.open(url) }
}
// On every token, and once more when the reply is complete:
message.setMessage(id: reply.id, markdown: reply.textSoFar, isComplete: reply.isDone)
```

Down and MarkdownUI each bring their own copy of the cmark parser and cannot be built into the same target.

Checked to compile on 2026-11-27 with Down 0.11.0.
