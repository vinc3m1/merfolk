import Testing
import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../RecipeSnippetTest.kt.
// The part of the Markdown recipes (docs/recipes/) that calls merfolk, compiled and run here: the recipes
// themselves need MarkdownUI, Textual and Down, which are not dependencies, so CI does not build them. A plain
// import, so only the public API, as a host sees it.
struct RecipeSnippetTests {
    private struct Message {
        let id: String
        let text: String
        let isDone: Bool
    }

    @Test func theRecipesLoop() {
        let message = Message(id: "m1", text: "Intro\n\n```mermaid\nflowchart TD\n  A --> B\n```\n- item\n  ```Mermaid\n  pie\n", isDone: false)
        var shown: [String] = []
        // docs/recipes/README.md, "Splitting a message": each part to its view, the diagram's content id from
        // the message's id and the part's index.
        for part in MermaidMarkdown.split(message.text, isComplete: message.isDone) {
            switch part {
            case .text(let text):
                shown.append("text: \(text.markdown)")
            case .diagram(let diagram):
                shown.append("diagram \(message.id)-\(diagram.index), complete \(diagram.isComplete): \(diagram.source)")
            }
        }
        #expect(shown == [
            "text: Intro\n\n",
            "diagram m1-0, complete true: flowchart TD\n  A --> B\n",
            "text: - item\n",
            "diagram m1-1, complete false: pie\n",
        ])
    }

    @Test func aDiagnosticInTheMessage() throws {
        let text = "Look:\n\n```mermaid\nflowchart TD\n  A --> end\n```\n"
        let parts = MermaidMarkdown.split(text)
        guard parts.count > 1, case .diagram(let diagram) = parts[1] else {
            Issue.record("expected a diagram after the text")
            return
        }
        // docs/recipes/README.md, "Errors in the message": a diagnostic's range in the diagram, as a place in the message.
        let units = Array(text.utf16)
        let lines = Merfolk().validate(diagram.source).diagnostics.map { d -> String in
            let r = diagram.messageRange(d.range)
            return "\(d.code) at line \(r.startLine), column \(r.startColumn): \(String(decoding: units[r.start..<r.end], as: UTF16.self))"
        }
        #expect(lines == ["MF1003 at line 5, column 9: end"])
    }
}
