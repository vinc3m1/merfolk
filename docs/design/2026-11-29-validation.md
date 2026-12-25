# Validation: what the phone will do with a source, in one call

- **Date**: 2026-11-29T23:17-08:00
- **Status**: implemented in both cores, both command lines and both view modules' rule (accepted by the owner as item 4 of the [decision record on the view API's shape before 1.0](../decisions/0010-api-shape-before-1-0.md)); written before the code
- **Revised**: 2026-11-30T00:30-08:00 (as built: no cascade rule, since lenient mode makes none; the hints' exact words; the Swift command line's targets; exit status 66 for an input that is not UTF-8 too; conformance/cli/)
- **Revised**: 2026-11-30T00:34-08:00 (severity says what Mermaid thinks: an `MF1xxx`, `MF2005` or strict mode's error is an error in `validate`, though lenient mode reports a warning; the verdict line names the errors)
- **Revised**: 2026-11-30T00:59-08:00 (a hint for a `;` in a sequence message's or note's text, which ends the statement in Mermaid: write `#59;`)
- **Revised**: 2026-12-01T17:10-08:00 (render limits: `Validation.workUsed` and `MF5003` past a quarter of the budget; with the views' deadline gone, `validate`'s verdict is the phone's on every device)
- **Revised**: 2026-12-09T04:17-08:00 (the plain-text form's first line gives Mermaid's verdict only where merfolk knows it: for a type merfolk does not read, such as Mermaid's beta types and its `error` diagram, syntax it does not support yet, its limits or an internal error, it says merfolk cannot tell; `mermaidAccepts` keeps its meaning, the strict parse's verdict, and no public API changes)
- **Revised**: 2026-12-09T04:35-08:00 (the first line knows two of Mermaid's types merfolk has no family for: a source that still starts with `---` once frontmatter is read, which Mermaid always rejects, and Mermaid's `error` diagram, which it accepts; the known cases where strict mode rejects a source Mermaid accepts, and the line still says Mermaid rejects it, are named)
- **Revised**: 2026-12-24T19:35-08:00 (`MF2009`: a sequence participant's icon, and no longer a mindmap or kanban icon, which Mermaid does not draw either)
- **Evidence**: section 5 of the [API review by use case](../research/2026-11-29-api-use-case-review.md) (what exists, what web Mermaid does, the eight model mistakes)

## The problem

An agent that writes Mermaid, or a server that passes a model's diagram on to a phone, wants to know before it sends it what the phone will do with it, and wants feedback a model can act on. Today it can call `Merfolk(limits).parse(source, ParseMode.STRICT)`, but:

- the decision whether a source draws lives in the view modules (`RenderPipeline.quick` in `MermaidRenderer.kt` and `MermaidRendering.swift`), and some failures only show when laying out (a Gantt chart Mermaid cannot schedule, a Sankey loop, a diagram too large, the work budget);
- diagnostics have no machine-readable form, no hint and no link to their documentation;
- some things lenient mode leaves out say nothing (icons), and some model mistakes draw something nobody meant (a closing code fence drawn as a node);
- there is nothing to run from a shell.

## The API

Both cores get the same call, ported line by line (Kotlin `api/Validation.kt`, Swift `Api/Validation.swift`). Everything below is stable tier except `DrawStep`, which is internal.

| | Kotlin (`com.makeramen.merfolk.core`) | Swift (`MerfolkCore`) |
|---|---|---|
| The call | `Merfolk(limits).validate(source): Validation` | `Merfolk(limits:).validate(_ source:) -> Validation` |
| The Mermaid version merfolk follows | `Merfolk.MERMAID_VERSION` (`"12.2.0"`) | `Merfolk.mermaidVersion` |
| The result | `class Validation` | `struct Validation` |
| The phone's verdict | `validation.verdict: Verdict` | `validation.verdict: Verdict` |
| The values | `Verdict.DRAWS`, `DRAWS_WITH_WARNINGS`, `FAILS` | `.draws`, `.drawsWithWarnings`, `.fails` |
| Whether the strict parse accepts it | `validation.mermaidAccepts: Boolean` | `validation.mermaidAccepts: Bool` |
| Mermaid's diagram type id | `validation.mermaidDiagramType: String?` | `validation.mermaidDiagramType: String?` |
| The diagnostics | `validation.diagnostics: List<ValidationDiagnostic>` | `validation.diagnostics: [ValidationDiagnostic]` |
| The work units the render used (added 2026-12-01) | `validation.workUsed: Long` | `validation.workUsed: Int` |
| One diagnostic | `code`, `severity`, `message`, `range`, `phase`, `hint: String?` | the same names |
| The phase | `DiagnosticPhase.PARSE`, `LAYOUT`, `LIMIT` | `.parse`, `.layout`, `.limit` |
| The source checked | `validation.source` | `validation.source` |
| The JSON form | `validation.toJson(): String` | `validation.toJson() -> String` |
| The plain-text form, for a model | `validation.toPromptText(): String` | `validation.toPromptText() -> String` |
| The views' rule (internal tier) | `@MerfolkInternal enum class DrawStep { PLACEHOLDER, FAIL, LAY_OUT }`, `StreamRequest.drawStep` | `package enum DrawStep { case placeholder, fail, layOut }`, `StreamRequest.drawStep` |

`validate` never throws (Swift: never traps on input), like `parse`. It uses the `Merfolk` instance's limits.

`mermaidDiagramType` is what Mermaid's `detectType` returns for the source, the same id `mermaid.parse` puts in its result: `flowchart-v2` for `graph` and `flowchart`, `sequence`, `stateDiagram`, `classDiagram`, `er`, `pie`, `gantt`, … (the detector table in `DiagramFamily.kt` and `tools/oracle/families.mjs`). It is given for a source Mermaid detects but then rejects (`---`, a source that still starts with `---` once frontmatter is read), and also for types merfolk does not draw (Mermaid's beta types such as `venn`, its `error` diagram). It is null when no detector matches (Mermaid's `UnknownDiagramError`) and for a source past `Limits.maxSourceLength`, which is not read.

`MERMAID_VERSION` is written in both cores, and each core's tests check it against `tools/oracle/provenance.json`, the one place the version is pinned; `upgrade.mjs` already lists every line that names the old version when it changes. Generating it would need a build step in SwiftPM, which the package has none of.

## What `validate` runs

1. **The strict parse**, for `mermaidAccepts`: true when it has no error. On the 4,863 sources harvested from Mermaid's repository, strict mode and `mermaid.parse` 12.2.0 disagree on 6, all of them sources merfolk rejects and Mermaid accepts; no recorded source is accepted by strict mode and rejected by Mermaid. So a gate on `mermaidAccepts` never lets through a diagram web Mermaid 12.2.0 rejects, as far as the corpus shows. It also turns away the few things merfolk cannot draw, and sources over merfolk's limits. So `mermaidAccepts` false is not always Mermaid's verdict, though the name reads that way; it keeps its meaning, the strict parse's verdict, which is what a gate needs. What strict mode's first error says of Mermaid is kept inside `Validation` (internal, not public) for the plain-text form's first line:

   | Strict mode's first error | What merfolk can say |
   |---|---|
   | none | Mermaid accepts it |
   | `MF1001` for Mermaid's `error` diagram, whose parse reads nothing (strict mode reads the frontmatter and directives first, so a problem there comes before it) | Mermaid accepts it |
   | `MF1001` for `---`, which Mermaid registers only to reject the source ("Diagrams beginning with --- are not valid") | Mermaid rejects it |
   | `MF1001` for any other type Mermaid detects and merfolk has no family for: Mermaid's beta types (`venn-beta`, …) | merfolk does not read the type, which Mermaid draws, so it cannot tell |
   | an `MF2xxx` other than `MF2005`: what merfolk does not support yet | merfolk cannot tell |
   | an `MF3xxx`: one of merfolk's limits, which Mermaid does not have | merfolk cannot tell |
   | `MF9001`: an internal error | merfolk cannot tell |
   | anything else | Mermaid rejects it |

   The last row is not always true. Where strict mode rejects a source that Mermaid accepts, the line says Mermaid rejects it. The cases known today are in [the differences page](../differences-from-mermaid.md#where-strict-mode-does-not-give-mermaids-verdict): a theme colour that is not a colour, in the types Mermaid draws in its older `default` theme when the source names no theme (`MF4001`); a quoted class name at the end of a requirement diagram's `class` line (`MF1003`); and a git graph `merge` whose id is one of merfolk's made-up ids (`MF1581`). Each is a bug or a deliberate choice of strict mode's, and the line follows strict mode there rather than guess.
2. **The lenient parse**, as the views run it, charged to a `Control` with the views' default work budget, `Control.DEFAULT_WORK_BUDGET` (50,000,000 units; Swift `Control.defaultWorkBudget`).
3. **The views' rule** (`StreamRequest.drawStep`) on the lenient parse of the complete source. It is the code that was in `RenderPipeline.quick`, moved into the core, and both views now call it, so the views and `validate` cannot disagree:
   - `PLACEHOLDER`: a blank source (white space only, as JavaScript's `\s`), or a model with nothing in it and no diagnostic (a header alone). The view shows its empty placeholder.
   - `FAIL`: a complete source whose parse has an error (not a diagram, a limit), or a model with nothing in it and some diagnostic (every statement skipped). The view shows its failure.
   - `LAY_OUT`: anything else. The view lays it out.
4. **The layout**, for `LAY_OUT`: `Merfolk.scene` with the deterministic `TestTextMeasurer`, the `NEO_LITE` theme, the same `Control` (so the parse and the layout share the budget, as in a view's render), the adaptive policy at the 360-point width class readable at 11 points (where most phones fall, and what the views do by default), and no clock (`now` null). No scene is a failure.
5. **The lints** below, on the lenient model and the source.

The verdict:

| Verdict | When |
|---|---|
| `FAILS` | the rule says `PLACEHOLDER` or `FAIL`, or the layout gives no scene |
| `DRAWS_WITH_WARNINGS` | there is a scene, and some diagnostic is a warning or an error (a statement Mermaid rejects, which the phone skips or patches) |
| `DRAWS` | there is a scene, and every diagnostic is information (`MF2008`) or there is none |

`FAILS` means the phone draws nothing: a view shows its failure, or for a blank or header-only source its empty placeholder. A header alone (`flowchart TD`) is accepted by Mermaid, which draws an empty picture; `validate` says `FAILS` with an `MF5002` error, because the phone shows nothing.

Hints never change the verdict. Warnings from the lints do (they say the phone draws something other than what was probably meant).

### The diagnostics, merged

- **Lenient's complete list** comes first, as the views would report it: every problem, in source order.
- **Strict's error**, when it starts where no lenient diagnostic does, is added (the phone skips the statement; Mermaid rejects the source): an error, or a warning for an `MF2xxx` (`MF2001` to `MF2004`, what merfolk does not support yet), as below. Strict mode stops at its first error, which nearly always has a lenient twin at the same character (an `MF1003` of either; lenient's `MF2005` where strict says `MF1004`); the twin is kept and the strict one dropped. So `mermaidAccepts` false always comes with at least one warning or error in the list.
- **The layout's diagnostics**: an `MF3006` or `MF3004` with no scene, or a warning with the scene (`MF2521`, `MF2681`). The views drop the second kind today; `validate` keeps it.
- **The lints' warnings**.
- **One mistake, one diagnostic.** Lenient mode skips one statement per problem, and a probe of the eight mistakes and a dozen more (unclosed strings, labels, blocks, class bodies, stray `end`, `else` outside `alt`) found no cascade to collapse. The same mistake on several lines (`A -> B` three times) stays several diagnostics, each with its own place to fix; the only twins are strict mode's and lenient mode's at the same character, merged above.
- Then sorted by where they start (stable, so equal starts keep the order above).

### Severity

A diagnostic's severity says what Mermaid thinks of the source, not what lenient mode did with the statement: an agent loop or an editor reading the JSON treats a warning as optional, and a statement Mermaid rejects is not. Lenient mode reports such a statement as a warning, because the phone skips it (or patches it) and draws the rest; `validate` reports it as an error, and the verdict stays the phone's.

| Severity | Which diagnostics |
|---|---|
| error | every `MF1xxx` (the codes for what Mermaid's parse or database rejects), `MF2005` (text Mermaid's lexer rejects, which lenient mode keeps), and a warning that is strict mode's error too, the same code at the same start (an `MF4001` on a theme value Mermaid's theme derivation throws on). Errors stay errors: `MF1001`, the `MF3xxx` limits, `MF5002`, `MF9001` |
| warning | what merfolk leaves out, changes or does not support and Mermaid accepts: every other `MF2xxx`, `MF2001` to `MF2004` too, though strict mode stops there (merfolk cannot read the statement; Mermaid usually accepts it); `MF2009`; the layout's `MF2521` and `MF2681`; `MF3011`; `MF4002` and the other `MF4001`; `MF5001` |
| information | stays information (`MF2008`, `MF2102`) |

Strict mode stops at its first error, so only the first theme value Mermaid throws on is known to be one; any other `MF4001` stays a warning. The verdicts and `mermaidAccepts` do not change: `DRAWS_WITH_WARNINGS` and `FAILS` are about the phone, and an error that the phone skips past still draws.

### The phase

| Phase | Which diagnostics |
|---|---|
| `LIMIT` | every `MF3xxx`: the source length, node, edge and subgraph limits, the label length, the work budget, cancellation, too large to lay out |
| `LAYOUT` | the other diagnostics of the layout (`MF2521`, `MF2681`, an internal error there), and `MF2009` (not drawn) |
| `PARSE` | everything else: the parses' diagnostics and the other lints |

### New codes (conformance/diagnostics.md)

- `MF2009` `NOT_DRAWN` (Swift `notDrawn`), a warning: part of the source merfolk reads and Mermaid draws, but merfolk does not. For now icons and images: a flowchart node's shape data `icon` or `img` (drawn as a box with a cross), a sequence participant's `properties` `icon` where Mermaid draws it (left out; a mindmap or kanban icon is not reported, since Mermaid draws none either), an architecture service or group icon other than Mermaid's five built-in ones (drawn as a square with its name). One per element, over its range. In `MF2xxx` because it is a difference from Mermaid.
- `MF5xxx` is new: **the lints**, what only `validate` reports, never `parse` or `scene`. They are about a source both Mermaid and merfolk read, which is probably not what its author meant.
  - `MF5001` `CODE_FENCE` (Swift `codeFence`), a warning: a line that is a Markdown code fence (three or more backticks or tildes, and perhaps a word such as `mermaid`) that the lenient parse took in without a diagnostic: in a flowchart it is a node labelled ```` ``` ````. Over the line.
  - `MF5002` `NOTHING_TO_DRAW` (Swift `nothingToDraw`), an error: the source has a header and nothing to draw, so the phone shows an empty placeholder. Over the header.

The lints are not in the parse, so the views neither report nor pay for them; moving `MF2009` into the parse, where the views would see it too, is a later choice (it changes about 150 fixtures' expected diagnostics).

## Hints

A hint is one English sentence on a diagnostic, for a model or a person, saying how to fix the source; often with the fixed text. Each diagnostic gets at most one, from the first rule that matches, in this order:

| Mistake | When | Hint |
|---|---|---|
| Smart quotes used as label quotes | an error or warning on a line with `“` or `”` (single smart quotes are apostrophes in text, and harmless) | `Use straight double quotes (") around the label; “ and ” are text to Mermaid, not quotes: A["foo (bar)"] --> B`, the line with the quotes straightened |
| A fence or prose before the header | an `MF1001` whose first line is a code fence, or with a later line that starts with a header merfolk draws | `Remove the Markdown code fence line '```mermaid' and the closing '```'; the source starts with the diagram type, here 'flowchart TD'`, or `Remove the text before 'flowchart TD'; the source starts with the diagram type` |
| A misspelt diagram type | an `MF1001` with no Mermaid type detected (or a flowchart header that is not one, `graphs TD`) whose first word is near a header merfolk draws: the same in any case, else an edit distance of at most 2 (a swap of neighbours counted once) and at most a third of the word, else a prefix of four or more letters (`sequence`, `class`, `state`) | `Did you mean 'flowchart'? Write the first line as 'flowchart TD'` |
| `end` as an id | an `MF1003` in a flowchart over the text `end` with something before it on its line (a stray `end` alone has no subgraph to close, which its message says) | `'end' is a keyword: write the id as 'End' or 'END', or give the node a label, such as endNode[end]` |
| A label with `()[]{}|` not in quotes | an `MF1003` or `MF1004` in a flowchart at one of those characters inside a node's shape (`A[`, `B((`, `C{`) on its line, when the label has no `"` | `Put the label in double quotes: A["foo (bar)"]`, the line's own node with its label quoted |
| A `;` in a sequence message's or note's text | an `MF1003` or `MF1004` in a sequence diagram whose statement before it (the last one lenient mode did not skip) is a message or a note on the same line, ended by a `;` after its colon (not the `;` of an entity code such as `#35;`). In Mermaid a `;` ends a statement, so `Alice->>Bob: hi; there` makes `there` a statement of its own, and merfolk's message, `Expected an arrow such as '->>'; found the end of the line`, points at the end of the line | `A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text: Alice->>Bob: hi#59; there` (`the note's text` for a note), with the line from the statement on rewritten, each `;` after the colon that more text follows written `#59;`, when it is at most 200 units long, else without it. Mermaid 12.2.0 turns `#59;` into a semicolon when it draws the text (its `encodeEntities` and `decodeEntities`; the oracle draws `hi; there`) |
| A flowchart-style pipe label in a sequence message | an `MF1003` or `MF1004` in a sequence diagram on a line with `|` | `A sequence message's text goes after a colon: Alice->>Bob: hello (|text| is flowchart syntax)`, from the line itself when it has that shape, else in general |
| `MF2009` | always | `Leave the icon out: merfolk has no icon fonts or icon packs`; for an image `Leave the image out: merfolk does not fetch images`; in an architecture diagram `Use one of the built-in icons (cloud, database, disk, internet, server), or leave the icon out` |
| `MF5001` | always | `Remove the code fence line: it is Markdown, not part of the diagram` |
| `MF5002` | always | `Add the diagram's statements after the header, such as 'A --> B'`, each type's own example (flowchart, sequence, class, state, ER, pie and Gantt), else without one |

Hints are English and may be improved; like messages they are the same in both languages, which the fixtures check.

Flowcharts need no `;` hint: Mermaid 12.2.0 keeps a `;` inside a node's label (`A[one; two]`, `(…)`, `{…}`, `>…]`, `[[…]]`), an edge's label (`-- one; two -->`, `|one; two|`) and a bracketed subgraph title as text, and splits only between statements (`A --> B; C`) and after an unbracketed subgraph title (`subgraph one; two`), both of which it accepts (the oracle, and `validate/label-semicolon`).

## The JSON form

`toJson()` gives one line of JSON, no white space, keys in this order, so it is byte-identical in both languages (the fixtures compare bytes):

```json
{"verdict":"fails","mermaidAccepts":false,"diagramType":"flowchart-v2","mermaidVersion":"12.2.0","diagnostics":[{"range":{"start":{"line":1,"character":8},"end":{"line":1,"character":9}},"severity":1,"code":"MF1003","codeDescription":{"href":"https://github.com/vinc3m1/merfolk/blob/main/conformance/diagnostics.md#mf1003"},"source":"merfolk","message":"Expected ']', found '('","data":{"phase":"parse","hint":"Put the label in double quotes: A[\"foo (bar)\"]","line":2,"column":9,"endLine":2,"endColumn":10,"offset":21,"endOffset":22}}]}
```

- `verdict`: `"draws"`, `"drawsWithWarnings"` or `"fails"`. `mermaidAccepts`, `diagramType` (`null` when none), `mermaidVersion`.
- Each diagnostic is a Language Server Protocol `Diagnostic`: `range` with 0-based `line` and UTF-16 `character` (merfolk's line and column minus one; lines end at `\n`, `\r\n` or `\r`, as in the protocol), `severity` 1 error, 2 warning, 3 information (4, a hint, is not used: hints are a field), `code`, `codeDescription.href` (the code's row in conformance/diagnostics.md on GitHub, which gets an anchor per code), `source` `"merfolk"`, `message`, and `data`: `phase` (`"parse"`, `"layout"`, `"limit"`), `hint` (`null` when none), merfolk's own 1-based `line`, `column`, `endLine`, `endColumn` for display, and the UTF-16 `offset` and `endOffset`.
- Strings: `"` and `\` escaped, `\b \f \n \r \t`, any other character below U+0020 and U+2028, U+2029 as `\u` with four lower-case hex digits, everything else as UTF-8; a lone surrogate (Kotlin strings can hold one) as U+FFFD, as Swift holds it.

No JSON library: both cores depend on the standard library only, so each has a small writer.

## The plain-text form

`toPromptText()` is for feeding back to a model: deterministic, ending with a line break.

```
fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)

error MF1003 (parse) at line 2, column 9: Expected ']', found '('
  2 |   A[foo (bar)] --> B
    |         ^
  hint: Put the label in double quotes: A["foo (bar)"]
```

- The first line is the verdict (`draws: the phone draws it`, `draws with warnings: the phone draws it, with the warnings below`, or `errors below` or `errors and warnings below` as the list holds, `fails: the phone draws nothing`), then what merfolk can say of Mermaid's verdict ([the table above](#what-validate-runs)), then the diagram type in parentheses (`no diagram type detected` when none, `diagram type not read` for a source past the length limit or an internal error). Mermaid's verdict is `Mermaid 12.2.0 accepts it` or `rejects it`; where merfolk cannot tell, the line says so and why:
  - `merfolk does not read this type, which Mermaid 12.2.0 draws, so it cannot say whether Mermaid accepts it (venn)`
  - `merfolk does not read part of it yet, so it cannot say whether Mermaid 12.2.0 accepts it`
  - `it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it`
  - `merfolk failed with an internal error, so it cannot say whether Mermaid 12.2.0 accepts it`
- Each diagnostic follows a blank line: severity, code, phase, where, message; the source line with its number; a caret under the range (one `^` per UTF-16 unit, on the first line of the range, at least one; tabs in the line are copied into the caret line so the caret lines up); the hint. A diagnostic over `0..0` (the work budget, an internal error, an empty source) has no source line. A line longer than 120 units is shown as a window of 120 around the range's start, with `…` where it is cut.

## The command line: `merfolk check`

```
merfolk check [--json] [--strict] [file ...]
```

- Files, or standard input when there is none or the file is `-` (shown as `<stdin>`), read as UTF-8, a byte order mark kept (a file that is not UTF-8 is an error, the same in both languages).
- Text: for each input, its name, `: ` and the plain-text form. `--json`: one line per input, the JSON form with a first key `"file"`.
- `--strict` also fails a source the strict parse rejects (`mermaidAccepts` false): one Mermaid 12.2.0 rejects, or one merfolk cannot check against it. It is a gate in front of web clients as well as phones.
- Exit codes, the worst over the inputs: 0 every input draws; 1 some input draws with warnings; 2 some input fails (with `--strict`, or the strict parse rejects it); 64 a usage error (`EX_USAGE`); 66 an input that cannot be read or is not UTF-8 (`EX_NOINPUT`, which is not a verdict on the diagram, so it is not 2). Usage errors and unreadable inputs are reported on standard error.
- Kotlin: the Gradle module `kotlin/merfolk-cli` (package `com.makeramen.merfolk.cli`); `./gradlew :merfolk-cli:cliJar` builds `merfolk-cli/build/libs/merfolk-cli.jar`, self-contained (the core and the Kotlin standard library inside, with merfolk's licences and THIRD_PARTY_NOTICES.md in `META-INF/`), run as `java -jar merfolk-cli.jar check …`. Not published to Maven.
- Swift: the executable target `MerfolkCLI` (`swift/CLI/MerfolkCLI`, which reads the files) and the library target `MerfolkCheck` (`swift/CLI/MerfolkCheck`, everything else, which `MerfolkCLITests` runs without a process), with no product, like the bench and the fuzzer, so what apps get from the package does not change; `swift run MerfolkCLI check …`, or `swift build -c release --product MerfolkCLI`. It builds and passes its tests on macOS and on Linux (`swift:6.3.3-noble`, CI's image).
- Both run the same cases in `conformance/cli/` (its README: the arguments, standard input, the expected standard output and error, and the exit status), which the Kotlin tests write and the Swift tests must match, so the two print the same bytes.

## What validation cannot see

- **The device's speed.** Nothing to see since 2026-12-01: the work budget is the one limit that fails a diagram in a view too, so the verdict is the phone's on every device ([render limits](2026-12-01-render-limits.md)). A view on a slow phone shows that it is still drawing; its 30-second backstop (`MF3014`) stops only work the budget did not count, a bug.
- **Real fonts.** The test measurer is not the phone's text; a label wraps differently on a device, but that changes the picture, not whether it draws (a label is cut at 2,000 units either way).
- **The host's settings**: limits other than the `Merfolk` instance's, another work budget, the width (the layout here is at 360 points), the clock (a Gantt chart's today line).
- **Streaming.** A source still arriving is drawn up to its last complete statement; `validate` judges a complete source.
- **Mermaid newer than 12.2.0**, which accepts more.

## History

- 2026-11-29T23:17-08:00 — Written, before the code.
- 2026-11-30T00:30-08:00 — Revised as built: no cascade rule (lenient mode makes no cascades), the hints' exact words, the Swift command line's two targets, exit status 66 for an input that is not UTF-8 too, and conformance/cli/.
- 2026-11-30T00:34-08:00 — Severity says what Mermaid thinks, not what lenient mode did. A source Mermaid rejects came back `fails` or `drawsWithWarnings` with `mermaidAccepts` false, but the `MF1xxx` that made Mermaid reject it was a warning (lenient mode's view: the statement is skipped), so an agent loop or an editor reading the JSON took it as optional. Now every `MF1xxx`, `MF2005` and strict mode's own error is an error; what merfolk does not support or draw and Mermaid accepts (`MF2xxx`, `MF2009`, the layout's warnings) stays a warning, and information stays information. Verdicts, `mermaidAccepts` and the command line's exit statuses are unchanged; the text form's verdict line says `with the errors below` (or `errors and warnings`) when the list holds errors. The `validate` fixtures changed in severity only.
- 2026-12-01T17:10-08:00 — Render limits ([the design](2026-12-01-render-limits.md)): the views' 2-second deadline is gone, so the work budget, which `validate` uses, is the one limit that fails a diagram anywhere, and the caveat that a diagram drawing here could time out on a slow phone is dropped. `Validation.workUsed` (and `"workUsed"` in the JSON form) is the units the render used, and `MF5003` (`NEAR_WORK_BUDGET`, a warning in the `limit` phase) says a drawn render used more than a quarter of the budget; `MF5003` and `MF3004` hint to make the diagram smaller. Both view modules' tests check that `validate`'s verdict and `MF3004` are the views' for every conformance fixture.
- 2026-11-30T00:59-08:00 — A hint for a `;` in a sequence message's or note's text, one of the commonest model mistakes: Mermaid ends the statement there, and the error points at the end of the line. The hint says so and gives the line with `#59;`, which Mermaid draws as a semicolon. Flowcharts keep a `;` in a label as text, so they need none.
- 2026-12-09T04:17-08:00 — The plain-text form's first line said `Mermaid 12.2.0 rejects it (venn)` for a beta type merfolk does not build, and for Mermaid's `error` diagram, both of which Mermaid accepts: it reported `mermaidAccepts`, strict mode's verdict, as Mermaid's. Strict mode also stops at syntax merfolk does not support yet and at merfolk's limits, where Mermaid's verdict is not known either. Now the line gives Mermaid's verdict only where merfolk knows it, and otherwise says merfolk cannot tell, and why. `mermaidAccepts` keeps its meaning (the field's name reads as Mermaid's verdict, but a gate needs strict mode's, and renaming a stable field is not worth it); its documentation says where it is not Mermaid's verdict. What strict mode's first error says is internal to `Validation`, so the public API (the Kotlin and Swift API dumps) and the JSON form do not change. `merfolk check --strict`'s help says it also fails what merfolk cannot check, and `conformance/cli/` has a beta type and the `error` diagram.
- 2026-12-09T04:35-08:00 — Two of Mermaid's types without a merfolk family have a known verdict, and the first line now gives it. A source that still starts with `---` once frontmatter is read (frontmatter not closed, or not at the start, a common model mistake) said merfolk could not tell; Mermaid registers `---` only to reject it, so the line says Mermaid rejects it, and `MF1001`'s message says the source is not valid, where it said "not supported yet". Mermaid's `error` diagram said merfolk could not tell; its parse reads nothing, so once the frontmatter and directives are accepted, which strict mode checks before its `MF1001`, Mermaid accepts it, and the line says so. `mermaidAccepts` stays false for it. The cases where strict mode rejects what Mermaid accepts, and the line follows it, are named under the table in [What `validate` runs](#what-validate-runs). `conformance/fixtures/validate/unclosed-frontmatter` is the `---` case.
