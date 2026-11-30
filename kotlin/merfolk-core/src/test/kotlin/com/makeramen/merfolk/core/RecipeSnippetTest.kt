package com.makeramen.merfolk.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// The part of the Markdown recipes (docs/recipes/) that calls merfolk, compiled and run here: the recipes
// themselves need Markwon, mikepenz's renderer and the other libraries, which are not dependencies, so CI
// does not build them. Public API only, as a host sees it. Port changes line by line to RecipeSnippetTests.swift.
class RecipeSnippetTest {
    private class Message(val id: String, val text: String, val isDone: Boolean)

    @Test
    fun theRecipesLoop() {
        val message = Message("m1", "Intro\n\n```mermaid\nflowchart TD\n  A --> B\n```\n- item\n  ```Mermaid\n  pie\n", isDone = false)
        val shown = ArrayList<String>()
        // docs/recipes/README.md, "Splitting a message": each part to its view, the diagram's content id from
        // the message's id and the part's index.
        for (part in MermaidMarkdown.split(message.text, isComplete = message.isDone)) {
            when (part) {
                is MarkdownPart.Text -> shown += "text: ${part.markdown}"
                is MarkdownPart.Diagram -> shown += "diagram ${message.id}-${part.index}, complete ${part.isComplete}: ${part.source}"
            }
        }
        assertEquals(
            listOf(
                "text: Intro\n\n",
                "diagram m1-0, complete true: flowchart TD\n  A --> B\n",
                "text: - item\n",
                "diagram m1-1, complete false: pie\n",
            ),
            shown,
        )
    }

    @Test
    fun aDiagnosticInTheMessage() {
        val text = "Look:\n\n```mermaid\nflowchart TD\n  A --> end\n```\n"
        val parts = MermaidMarkdown.split(text)
        val diagram = parts[1] as MarkdownPart.Diagram
        // docs/recipes/README.md, "Errors in the message": a diagnostic's range in the diagram, as a place in the message.
        val lines = Merfolk().validate(diagram.source).diagnostics.map { d ->
            val r = diagram.messageRange(d.range)
            "${d.code} at line ${r.startLine}, column ${r.startColumn}: ${text.substring(r.start, r.end)}"
        }
        assertEquals(listOf("MF1003 at line 5, column 9: end"), lines)
    }

    @Test
    fun theMaterial3RecipeIsTheFileTheDemoCompiles() {
        // docs/recipes/android-material3.md shows the function the demo app compiles, without its package line.
        val conformance = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val root = conformance.parentFile
        val source = File(root, "kotlin/demo/src/main/kotlin/com/makeramen/merfolk/demo/MermaidMaterial3.kt").readText()
        val doc = File(root, "docs/recipes/android-material3.md").readText()
        val start = doc.indexOf("## The function\n\n```kotlin\n") + "## The function\n\n```kotlin\n".length
        val block = doc.substring(start, doc.indexOf("```", start))
        assertEquals(source.substring(source.indexOf("\n\n") + 2), block)
    }
}
