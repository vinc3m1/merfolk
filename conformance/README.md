# Conformance corpus

The shared, language-neutral test cases that are the contract between the Kotlin and the Swift implementation. Both CI jobs run every fixture here. The plan of record is section 6 of the [native architecture doc](../docs/design/2026-11-16-native-architecture.md); this file is the working spec, and records the choices made where the doc left something open.

- **Date**: 2026-11-16T01:34-08:00 (first version: test measurer fixtures only)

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

Later fixtures add keys for the viewport, the planner policy and the parse mode (section 6.1 of the doc); runners ignore keys they do not use.

### Stages

| Stage file | Input | Checked by | Status |
|---|---|---|---|
| `measure.json` | `request.json` | the test measurer (below) | supported in both languages |
| `diagnostics.json` | `source.mmd` | expected codes, severities, UTF-16 ranges | not yet |
| `model.json` | `source.mmd` | expected semantic model | not yet |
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

## Not here yet

Section 6.1 of the doc also lists `test-measurer.md` (the normative copy of section 4.1), `serialisation.md` and `schemas/`. For now the rules live in this file; they move out when the corpus grows. The doc names `swift run regen-fixtures` for Swift regeneration; an executable target cannot use test code, so the Swift regenerator is the environment variable above.
