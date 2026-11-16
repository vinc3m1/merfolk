# Conformance corpus

The shared, language-neutral test cases that are the contract between the Kotlin and the Swift implementation. Both CI jobs run every fixture here. The plan of record is section 6 of the [native architecture doc](../docs/design/2026-11-16-native-architecture.md); this file is the working spec, and records the choices made where the doc left something open.

- **Date**: 2026-11-16T01:34-08:00 (first version: test measurer fixtures only)
- **Revised**: 2026-11-16T04:10-08:00 (flowchart parser: `diagnostics` and `model` stages, the Mermaid verdict keys, limits; Kotlin first)
- **Revised**: 2026-11-16T02:32-08:00 (flowchart parser ported to Swift; no fixture is pending in either language)

## Running

| Language | Command | Runner |
|---|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:test` (also part of `./gradlew check`) | `kotlin/merfolk-core/src/test/kotlin/com/makeramen/merfolk/core/conformance/` |
| Swift | `swift test` from the repo root | `swift/Tests/MerfolkCoreTests/` (`ConformanceTests.swift`, `Fixtures.swift`, `Json.swift`) |

Each runner prints one summary line, for example `conformance (kotlin): 23 fixtures, 23 passed, 0 pending, 0 failed; largest decimal difference 0.000`. The largest difference is printed even when everything passes, so drift shows before it fails.

The Gradle test task gets the corpus path as the system property `merfolk.conformanceDir`. The Swift runner finds it from its own source path; `MERFOLK_CONFORMANCE_DIR` overrides that.

## Layout

```
conformance/
├── README.md                     # this file
└── fixtures/
    └── <family>/<name>/
        ├── fixture.json          # metadata: stages checked, provenance, licence, pendingIn
        ├── <inputs>              # source.mmd for diagram fixtures; request.json for test-measurer fixtures
        └── <stage>.json          # one expected file per checked stage
```

A fixture is any directory under `fixtures/` that holds a `fixture.json`. Its name is its path relative to `fixtures/`, such as `test-measurer/cjk-wrap`. Runners visit fixtures sorted by name (UTF-16 code-unit order). Use lowercase ASCII and hyphens in names.

### `fixture.json`

```json
{
  "description": "Breaks fall before and after each wide (1000-unit) scalar.",
  "licence": "MIT OR Apache-2.0",
  "pendingIn": [],
  "provenance": "hand-written for merfolk",
  "stages": [
    "measure"
  ]
}
```

| Key | Required | Meaning |
|---|---|---|
| `stages` | yes | Non-empty list of stages to check. Each stage `s` needs an expected file `s.json`. |
| `pendingIn` | no (default `[]`) | Languages (`"kotlin"`, `"swift"`) that do not pass this fixture yet. See below. |
| `description` | yes | One sentence: what the fixture pins down. |
| `provenance` | yes | Where it came from: `hand-written for merfolk`, or the Mermaid end-to-end test file and case it was taken from. |
| `licence` | yes | The licence of the source text, for example `MIT` for fixtures taken from Mermaid. |
| `mermaid` | with a `diagnostics` stage | `"accept"` or `"reject"`: what `mermaid.parse` in Mermaid 12.2.0 does with `source.mmd` (see [the Mermaid verdict](#the-mermaid-verdict)). |
| `mermaidException` | no | Why strict mode disagrees with `mermaid` on purpose, in one phrase. |
| `limits` | no | Parser limits for this fixture: any of `maxSourceLength`, `maxNodes`, `maxEdges` (integers); the rest keep their defaults. |

Later fixtures add keys for the viewport and the planner policy (section 6.1 of the doc); runners ignore keys they do not use. There is no parse-mode key: every source is parsed in both modes.

### Stages

| Stage file | Input | Checked by | Status |
|---|---|---|---|
| `measure.json` | `request.json` | the test measurer (below) | supported in both languages |
| `diagnostics.json` | `source.mmd` | diagnostics in strict and in lenient mode | supported in both languages |
| `model.json` | `source.mmd` | the lenient-mode model and the statement spans | supported in both languages |
| `layout.json` | `source.mmd` | positioned layout under the test measurer | not yet |
| `scene.json` | `source.mmd` | draw ops, palettes, element table | not yet |
| `hits.json` | `source.mmd` | points and the element each should hit (optional) | not yet |
| `stream.json` | `source.mmd` | `update(source, isFinal)` steps and the ids after each (optional) | not yet |

A fixture may stop at any stage. A runner that meets a stage it does not support fails that fixture, so a language that is behind marks it with `pendingIn`.

#### `request.json` and `measure.json`

```json
{
  "maxWidth": 80,
  "size": 14,
  "text": "Start the process"
}
```

`maxWidth` is `null` for no wrapping (+∞). The expected `measure.json` is a `TextMeasurement`: `width`, `height`, `overflowed`, and `lines`, each line with `start` and `end` (UTF-16 offsets, integers), `width`, `ascent`, `descent` and `baseline`.

#### `source.mmd`, `diagnostics.json` and `model.json`

`source.mmd` is the Mermaid text, read as UTF-8 with its bytes kept exactly (`.gitattributes` turns off line-ending conversion, so a CRLF fixture stays CRLF). It may be empty.

The runner parses it twice, with `Merfolk(limits).parse(source, mode)` in strict and in lenient mode.

`diagnostics.json` is `{"strict": [...], "lenient": [...]}`. Each diagnostic is `code` (such as `"MF1003"`, see [diagnostics.md](diagnostics.md)), `severity` (`"error"`, `"warning"`, `"info"`), `message` (compared exactly, so both languages must produce the same English) and `range`.

A `range` is `start` and `end` (UTF-16 offsets into the original source, end exclusive) and `startLine`, `startColumn`, `endLine`, `endColumn` (1-based; columns in UTF-16 units; `\n`, `\r\n` and a lone `\r` each end a line).

`model.json` is `{"model": ..., "statements": [...]}` for the lenient parse:

- `model` is `null`, or `{"type": "flowchart", "direction", "nodes", "edges"}`. `direction` is `TB`, `BT`, `LR` or `RL` (`TD` is stored as `TB`, as Mermaid does).
- Each node: `id` (as written), `elementId` (`node:` + id), `label`, `shape` (`rectangle`, `round`, `stadium`, `diamond`, `circle`) and `range`. Nodes are in order of first mention.
- Each edge: `elementId` (`edge:A->B#n`), `from`, `to`, `stroke` (`solid`, `dotted`, `thick`), `head` (`arrow`, `none`), `length` (Mermaid's link length, 1 to 10), `label` (a string or `null`) and `range`.
- Each statement: `kind` (`header`, `graph`, `skipped`), `complete` and `range`. Blank lines, extra `;` and comments are not statements.

The runner also checks one rule that is not in the files: strict mode has no model after an error, and otherwise exactly the lenient model.

## The Mermaid verdict

Strict mode is meant to accept and reject exactly what Mermaid 12.2.0 does. Every fixture with a `diagnostics` stage records Mermaid's verdict in `mermaid`, and the runner fails the fixture when strict mode (no error diagnostics means accept) disagrees, unless `mermaidException` says why. A `mermaidException` on a fixture where the two agree also fails, so exceptions cannot go stale.

How the verdicts were recorded (2026-11-16): `npm install --ignore-scripts mermaid@12.2.0 jsdom@25.0.1` in a scratch directory outside the repo; then, for each fixture, `mermaid.initialize({maxEdges})` with the fixture's `maxEdges` (default 500) and `await mermaid.parse(source)` in Node with a jsdom `window` (DOMPurify needs one). A thrown error is `reject`. Mermaid's flowchart database (`getVertices()`, `getEdges()`, `getDirection()`) was also compared with `model.json` by hand-run script for every accepted fixture without an exception: ids, order, shapes, labels (after `<br>` → `\n`), edge ends, heads, strokes, lengths and labels all matched. Mermaid is not vendored; a script under `tools/oracle/` will automate this later (section 9.1 of the 2026-11-01 architecture doc).

Current exceptions, all in the `flowchart-parse` family:

| Fixture | Mermaid | Strict mode | Why |
|---|---|---|---|
| `not-a-flowchart` | accept | reject | a valid sequence diagram; merfolk parses only flowcharts so far |
| `unsupported-statements`, `unsupported-shapes`, `unsupported-edges`, `unsupported-node-syntax`, `unsupported-frontmatter-directive` | accept | reject | syntax merfolk does not support yet (`MF2xxx`) |
| `limit-nodes` | accept | reject | Mermaid has no node limit |
| `limit-source-length` | accept | reject | `mermaid.parse` does not check `maxTextSize`; only `render` does |

## Comparison rules

| File | Rule |
|---|---|
| `diagnostics`, `model`, ids, element order | exact |
| `measure`, `layout`, `scene` geometry | every decimal within **0.002** (two steps of the three-decimal rounding); everything else exact |
| `hits`, `stream` | exact |

How the runners apply this:

- Both sides are compared as parsed JSON trees. The runner writes its actual result with the canonical writer below and parses it back, so both sides are in the same form.
- Objects must have the same keys; arrays the same length; strings, booleans and `null` must be equal.
- A number written **without** a `.` or exponent is an integer (an offset, a count, an index) and must match exactly. An integer never matches a decimal: `3` and `3.000` differ.
- A decimal must have one to three decimal places and no exponent. Decimals are compared as whole thousandths, so the tolerance check is exact integer arithmetic: `|expected - actual| ≤ 2` thousandths for geometry stages, `0` for exact stages.

## `pendingIn`

A feature lands in both languages in the same milestone, but either may go first (section 6.4 of the doc).

- The language that goes first adds or changes fixtures and marks them `"pendingIn": ["swift"]` (or `["kotlin"]`).
- A runner treats a fixture pending in its own language as expected to fail: if it fails, it is counted as pending and the build passes.
- **A pending fixture that passes fails the build** ("passes in swift but is marked pendingIn swift; remove the marker"), so markers cannot go stale. The other language's commit removes the marker.
- A fixture pending in the *other* language is run normally and must pass.
- Unknown language names in `pendingIn` fail the build.
- A milestone is not done while any marker remains.

## Serialisation

Every expected file is written in one canonical form, so a regenerated file only changes where a value changed. Each language has its own small writer in test code (`Json.kt`, `Json.swift`); both produce byte-identical files.

- **Decimals.** `r = sign(x) * floor(abs(x) * 1000 + 0.5)`, evaluated in `Double` and converted to a 64-bit integer, then written by hand (no locale formatter) as the integer part, `.`, and exactly three digits: `71.400`, `-0.063`, `27.675`. `-` appears only when `r < 0`, so `-0` and tiny negatives are written `0.000`. Halves round away from zero. Non-finite values and values with `abs(x) ≥ 1e15` cannot be written; the writer throws.
- **Integers** (offsets, counts) are written as plain integers: `17`.
- **Infinity** in inputs is written `null` where the schema allows it (`maxWidth`).
- **Objects.** Keys sorted by UTF-16 code units. Two-space indent, one member per line, `": "` after the key, no trailing commas. `{}` and `[]` when empty.
- **Strings.** UTF-8, non-ASCII written as is. Escaped: `\"`, `\\`, `\n`, `\r`, `\t`, `\b`, `\f`, and other control characters below U+0020 as `\u00xx` (lowercase hex). Lone surrogates are not allowed in fixtures (Swift strings cannot hold them).
- The file ends with one newline.

Input files (`fixture.json`, `request.json`) are ordinary JSON and need not be canonical, but keeping them sorted and two-space indented keeps diffs small.

## Regenerating expected files

| Language | Command |
|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:regenFixtures` |
| Swift | `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests` |

Each rewrites `<stage>.json` for every fixture not pending in that language and every stage it supports, including missing expected files of new fixtures. Review the diff like code. Running both regenerators in turn must leave the tree unchanged.

## Adding a fixture

1. Make `fixtures/<family>/<name>/` with `fixture.json` and the inputs.
2. Run a regenerator to write the expected files, and check them by hand.
3. If the other language does not pass yet, add it to `pendingIn`.

## The test measurer

The normative rules are section 4.1 of the native architecture doc: integer advances in 1/1000 em (space 300; combining marks, U+200B–U+200D and U+FE0F 0; the wide ranges 1000; everything else 600), bold ×11÷10, monospace 600, one multiply and one divide per width, breaks after spaces and hyphens and around wide scalars, greedy fill, ascent 0.8, descent 0.2 and line height 1.25 times the size, fingerprint `merfolk-test-1`. The implementations are `TestTextMeasurer.kt` and `TestTextMeasurer.swift`.

### Choices made where section 4.1 was open

1. **Request fields.** For now a request is only `text`, `size` and `maxWidth`, and is measured as regular weight, body font. The bold and monospace advance rules are implemented and unit-tested in the advance function but no request can select them yet; they become reachable when `TextStyle` is added. `rtl`, `Break` widths, spans, direction and alignment are not implemented yet. (`rtl` needs a rule for "first strong character", which needs bidi classes; that is decided when it is added.)
2. **Bold and monospace together.** Monospace replaces the class first, then bold scales: bold monospace is 660 per scalar, bold monospace space 660.
3. **Which scalars are "1000-unit" for breaking.** The wide class by range (U+1100–U+115F and the others), decided before bold or monospace changes the number.
4. **Spaces** means U+0020 only. Tabs, no-break spaces and other spaces are ordinary 600-unit scalars and give no break.
5. **Newlines.** Only U+000A forces a break; U+000D is an ordinary scalar (the parser normalises line endings). The `\n` belongs to no line: the line before ends at it, the next starts after it. Empty text, and the empty text after a final `\n`, each give one empty line, so `""` has one line and `"a\n"` has two.
6. **Segments.** A segment is the text between two consecutive break opportunities. The break after a run of spaces falls after its last space. Breaks before a wide scalar apply even when it follows a combining mark or joiner, and breaks after it apply even when a combining mark follows; there is no special case for clusters.
7. **Greedy fill.** The first segment of a line is always taken. A later segment is taken when the line's width with it, without trailing spaces, is `≤ maxWidth`, compared in `Double` after the multiply and divide. A segment made only of spaces always joins the current line, even one that already overflows, so spaces hang at line ends and never start a line (except leading spaces at the start of a paragraph, which count towards its width).
8. **Line range and width.** `start`/`end` cover the whole line including trailing spaces; `width` excludes trailing spaces.
9. **`overflowed`** is true when any line is wider than `maxWidth`.
10. **Box size.** `width` is the widest line. `height = Double(lineCount) * 1.25 * size` and `baseline = Double(lineIndex) * 1.25 * size + 0.8 * size`, evaluated left to right exactly as written.
11. **Integer width.** Unit sums are 64-bit integers in both languages, so long text cannot overflow differently.
12. **Lone surrogates** (possible only in Kotlin strings) count as one 600-unit scalar of one UTF-16 unit. Fixtures must not contain them.

## The flowchart parser

The parser is a hand-written port of the lexer and grammar in Mermaid 12.2.0's `flow.jison` and `flowDb.ts`, for the milestone 1 subset (header, the five shapes, solid, dotted and thick links with or without a head, edge labels in both forms, chains, `;`, comments). The implementations are `FlowSource.kt`, `FlowLexer.kt` and `FlowParser.kt`, and `FlowSource.swift`, `FlowLexer.swift` and `FlowParser.swift`, which follow them line by line.

### Choices made where the docs were open

1. **Mermaid's quirks are kept.** jison takes the first matching rule, not the longest, so: `x-->y` at a line start is a link (`x` is an arrow marker) and continues the previous line; `)]` inside a rectangle label is a cylinder end; a link takes the white space around it, newlines included, so `A` newline `--> B` is one edge; a solid edge label `-- text` only ends at a solid link, so `-- a ==> b` newline `c --> d` is one edge from `A` to `d`; `end`, `style`, `graph`, `_self` and similar words cannot be ids, but `default` and `v` can; a space before a shape, an empty label, an unquoted bracket in a label and a comment after a statement are all errors. Fixtures pin each of these.
2. **Preprocessing** follows `mermaid.parse`: line endings become `\n`; frontmatter at the start and `%%{ }%%` directives starting a line are cut out (and reported as unsupported); a line whose first non-blank text is `%%` plus at least one more character is a comment and is removed with its newline (so `%%` alone is a node id, as in Mermaid); leading white space is trimmed; one `\n` is appended. Mermaid's attribute-quote rewriting inside `<tags>`, its `}` white-space trim and its entity encoding are not ported, except that an entity code `#name;` outside a label is an error as it is in Mermaid. Entity codes inside labels stay as written.
3. **Labels** are trimmed with JavaScript's `trim`, and `<br>`, `<br/>`, `<br />` (any case) become `\n`, which section 4.1 of the native architecture doc assumes. No other HTML is interpreted; merfolk draws text, never HTML. Mermaid's DOMPurify sanitising is not ported. An edge label that is empty after trimming is `null`.
4. **Node redefinition** follows `FlowDB.addVertex`: a later label and shape replace earlier ones; a bare mention changes nothing; order is first mention. A node's `range` is its last definition with a label, or its first mention.
5. **Edge ids** count earlier edges with the same `from` and the same `to` (ordered), so `B --> A` does not count towards `A --> B`. Mermaid's own ids number 0, 2, 3, … (its counter skips 1); merfolk's are 0, 1, 2.
6. **Link length** is kept in the model (Mermaid's `length`, capped at 10) for the layout's minimum rank span. `x-->` and `<---` are plain links, as in Mermaid, because only a matching marker at both ends changes the type.
7. **Strict mode stops at the first error and has no model.** Lenient mode applies a statement only when all of it parses, so a skipped statement leaves nothing behind. It skips to the next `;` or newline the lexer sees at the top level, but a broken statement never runs past its first line end: if it would (because a newline is inside an unclosed label, string or edge label), it is cut there, marked not complete, and parsing resumes on the next line.
8. **Statement spans** run from the first token to one separator character. `complete` is false for the last statement when the source ends without a separator, and for a statement cut by lenient recovery. A streaming session renders up to the end of the last statement before the first incomplete one, which is the boundary rule in section 7 of the native architecture doc made exact: a newline or `;` inside quotes, brackets, `|…|` or `-- …-->` is not a boundary.
9. **Limits** are checked before a statement is applied, so it is applied whole or not at all. The edge limit matches Mermaid's `maxEdges` (the 501st edge is the error). The node limit is merfolk's own. The source-length limit is checked before preprocessing, on the original UTF-16 length.
10. **Header forms** `graph <`, `>`, `^` and `v` are accepted as RL, LR, BT and TB, as Mermaid's `setDirection` does. `flowchart-elk` and direction `BR` are reported as unsupported (lenient mode reads them as `flowchart` and TB).
11. **Source quoted in a message** is cut at 24 UTF-16 units (with `…` when cut), moved back by one unit when the cut would split a surrogate pair, so a message never holds a lone surrogate.
12. **Ids are compared by UTF-16 code units**, as JavaScript and Kotlin compare strings. Swift's `String ==` treats canonically equivalent strings as equal (U+F900 and U+8C48, or a Hangul syllable and its jamo, are all letters Mermaid accepts in ids), so the Swift parser keys nodes and edges by `[UInt16]`.
13. **No traps in Swift.** Swift cannot catch an out-of-range index, so the Swift lexer and parser read every input-derived index through checked access. An index that would make Kotlin throw sets a fault flag instead, and `Merfolk.parse` reports it as `MF9001`, as Kotlin's entry point does for an exception.

## Not here yet

Section 6.1 of the doc also lists `test-measurer.md` (the normative copy of section 4.1), `serialisation.md` and `schemas/`. For now the rules live in this file; they move out when the corpus grows. The doc names `swift run regen-fixtures` for Swift regeneration; an executable target cannot use test code, so the Swift regenerator is the environment variable above.
