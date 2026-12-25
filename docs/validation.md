# Checking a diagram before it reaches the phone

This guide is for checking a diagram before any phone sees it. One call, `validate`, tells you what the phone will do with a source, and why.

You would use it when a language model writes the diagrams. Check them on a server, in a CI step, or inside the agent's own loop, and the user never sees a broken one.

## Why check first

Three places it pays off:

- **A server gate.** Pass a diagram on to the phone only when it will draw.
- **CI.** Fail a build when a diagram in your docs or fixtures stops drawing.
- **An agent loop.** Give the model the problems in words it can act on, and let it try again.

`validate` runs on the cores alone. On the JVM that is merfolk-core, which needs only the Kotlin standard library. In Swift it is `MerfolkCore`, which builds on Linux. No phone, emulator or UI toolkit is needed.

## The `validate` API

`validate` never throws.

```kotlin
val v = Merfolk().validate(source)
v.verdict              // DRAWS, DRAWS_WITH_WARNINGS or FAILS: what the views would show
v.mermaidAccepts       // the strict parse
v.mermaidDiagramType   // Mermaid's id, as mermaid.parse gives it: "flowchart-v2", "sequence", …
v.diagnostics          // each with its code, severity, range, phase and a fix hint
v.workUsed             // the work units the render used
v.toJson()             // one line of JSON
v.toPromptText()       // the same as plain text, for a model to read
```

```swift
let v = Merfolk().validate(source)
if v.verdict == .fails || !v.mermaidAccepts { reply(v.toPromptText()) }
```

What each part means:

| Part | Meaning |
|---|---|
| `verdict` | What the views would show. `DRAWS`, `DRAWS_WITH_WARNINGS` or `FAILS` (Swift `.draws`, `.drawsWithWarnings`, `.fails`). `FAILS` means the phone draws nothing. |
| `mermaidAccepts` | Whether the strict parse accepts it. On Mermaid's own corpus, it is never true where Mermaid 12.2.0 rejects the source. False is not always Mermaid's verdict: it is false for Mermaid's own `error` diagram, which Mermaid accepts, and where merfolk cannot tell, for a diagram type merfolk does not read (Mermaid's beta types, such as `venn-beta`), syntax merfolk does not support yet, and past merfolk's limits. The first line of `toPromptText()` says which. |
| `mermaidDiagramType` | Mermaid's id for the type, as `mermaid.parse` gives it: `"flowchart-v2"`, `"sequence"`, … Null when no type is detected. |
| `diagnostics` | Each has a code, a severity, a range, a phase and a fix hint. The severity is an error where Mermaid rejects the source. |
| `workUsed` | The work units the render used (JSON `"workUsed"`). |
| `toJson()` | One line of JSON. The diagnostics are shaped like the Language Server Protocol's. |
| `toPromptText()` | The same as plain text, for a model to read. |

### Warnings only `validate` gives

Some problems don't stop a diagram drawing, but it may not draw what was meant. `validate` warns about these:

| Code | Warns of |
|---|---|
| `MF5003` | The render used more than a quarter of the work budget (250,000 of the default 1,000,000 units). A larger diagram like it may be too complex to draw. |
| `MF2009` | Something Mermaid draws and merfolk does not, such as a flowchart icon. |
| `MF5001` | A stray Markdown code fence, drawn as a node. |

Every code has an entry in [the diagnostic codes registry](../conformance/diagnostics.md).

### How close it is to the phone

`validate` lays the diagram out with a deterministic test measurer and the views' work budget. The work budget is the one limit that fails a diagram in a view. So its verdict is the phone's, on every device.

The test measurer is not the phone's fonts, though. Real fonts wrap labels a little differently. That changes the picture, not whether it draws.

## Recipe: a server gate

Pass a diagram on when `verdict` is not `FAILS`.

If web clients on Mermaid 12.2.0 will show it too, also require `mermaidAccepts`. Strict acceptance turns away a few things Mermaid accepts: merfolk's limits, and diagram types it does not draw. On the harvested corpus it never does the reverse, accepting what Mermaid rejects.

## Recipe: an agent loop

Give the model `toPromptText()` and let it try again.

Each diagnostic shows the line, with a caret under the problem. For the mistakes models make most, it adds a hint with the fix:

- quote a label that contains `(` or `[`
- write `End` for an id spelled `end`
- remove a code fence, or the prose before the header
- did you mean `flowchart`?
- straight quotes in place of smart ones
- in a sequence message, a colon in place of a flowchart-style `|label|`
- `#59;` for a semicolon in a message's text

Here is what the model reads for a label with brackets in it:

```
fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)

error MF1003 (parse) at line 2, column 9: Expected ']', found '('
  2 |   A[foo (bar)] --> B
    |         ^
  hint: Put the label in double quotes: A["foo (bar)"]
```

The first line gives Mermaid's verdict only where merfolk knows it. Where it cannot tell, it says so, and why. For a diagram type merfolk does not read, which Mermaid draws:

```
fails: the phone draws nothing; merfolk does not read this type, which Mermaid 12.2.0 draws, so it cannot say whether Mermaid accepts it (venn)
```

It says the same kind of thing for syntax merfolk does not support yet, and for a diagram past merfolk's limits.

A few sources are rejected by merfolk's strict parser though Mermaid accepts them, and there the first line still says Mermaid rejects it. One is a theme colour that is not a colour in a pie chart, git graph or another type Mermaid draws in its `default` theme. [Differences from Mermaid](differences-from-mermaid.md#where-strict-mode-does-not-give-mermaids-verdict) lists every case known today.

## The command line: `merfolk check`

`merfolk check` is the same check for a shell, a CI step or an MCP tool.

```
merfolk check [--json] [--strict] [file ...]
```

It reads the files you name, or standard input when there are none.

| Flag | Effect |
|---|---|
| `--json` | Prints one line of JSON per input. |
| `--strict` | Also fails a source Mermaid rejects, or one merfolk cannot check against Mermaid (`mermaidAccepts` false). |

The exit status is the worst over all the inputs:

| Status | Meaning |
|---|---|
| 0 | draws |
| 1 | draws with warnings |
| 2 | fails |
| 64 | a usage error |
| 66 | an input that cannot be read |

### Running it

There is a Kotlin build and a Swift build. Both print the same bytes.

The Kotlin build is one self-contained jar:

```sh
cd kotlin && ./gradlew :merfolk-cli:cliJar
java -jar merfolk-cli/build/libs/merfolk-cli.jar check diagram.mmd
```

The Swift build runs on macOS and Linux:

```sh
swift run MerfolkCLI check diagram.mmd
```

## More

- [The diagnostic codes registry](../conformance/diagnostics.md): every code's entry.
- [The validation design](design/2026-11-29-validation.md): what `validate` runs, the JSON form, and every hint's exact rule.
