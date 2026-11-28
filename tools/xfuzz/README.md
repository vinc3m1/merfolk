# Cross-language differential

Kotlin and Swift must give byte-identical results for every input, not only for the conformance corpus. This runs generated diagrams of every family through both cores, every stage the conformance runner has, and compares the canonical JSON.

- **Date**: 2026-11-27T16:30-08:00
- **Revised**: 2026-11-27T17:50-08:00 (the 35-minute run: 255,000 inputs, one more divergence, the test-measurer fallback; the Kotlin dump given 4 GB)

## How it works

1. **Generate, once, in Kotlin.** `XfuzzGenerate` (merfolk-core's `fuzz` source set) writes `<dir>/inputs/<seed>-<n>/` for a seed: `source.mmd`, `steps.json` (a few cuts or every prefix, then the whole source as final), `viewports.json` (358 points, and one or two of: streaming with a prior flip, the transcript policy, 200 and 160 points with other text sizes, 600 and 1000 points, unbounded as authored) and `input.json` (family, origin, and a clock for half of them). Both languages read the same bytes, so there is no second generator to keep in step. Sources come from:
   - `FlowchartGenerator` (the structured fuzzer's) steered by a seeded random number generator instead of fuzzer bytes: three in ten;
   - a conformance `source.mmd` of a family, mutated zero to seven times: lines dropped, repeated, swapped, joined, split, re-indented, taken from another source of the family (one time in six of any family), blocks repeated with renumbered words, numbers and words replaced (`1e400`, `NaN`, `Å` and `Å`, `K` and the Kelvin sign, `ß`, `ǅ`, RTL text), a word written as two ids that differ only by Unicode normalisation, cuts, single-character inserts, crossovers. Every family about equally.
   Lone surrogates become U+FFFD (fixtures cannot hold them); sources over 24,000 UTF-16 units are drawn again.
2. **Dump, in both.** `DifferentialDump.kt` (`./gradlew :merfolk-core:xfuzzDump`) and `DifferentialTests.swift` (`MERFOLK_XFUZZ_DIR=<dir> swift test --filter DifferentialTests/dump`) run each input through the conformance runner's own code (`Fixtures.produce`): `diagnostics` (strict and lenient), `model`, `estimate`, `stream`, and with a model `sceneDiagnostics`, `layout` (flowcharts), `scene`, `adapt` (each viewport), plus `hits` (the hit test at every element's bounds centre, exactly and within 8 points, and on a 6 by 6 grid). Each writes `<dir>/<language>.tsv`, one line per input and stage with the first 16 hex digits of the SHA-256 of that stage's canonical JSON. A stage that throws is `{"error": "<stage> failed"}` in both (the message goes to `<language>/<id>.errors.txt`).
3. **Compare.** `xfuzz.py` compares the two files. For each input that differs it runs both dumps again in full (`--full`, `MERFOLK_XFUZZ_FULL=1`) and keeps `<out>/divergences/<id>/`: the input, `kotlin.json`, `swift.json`, and `diff.txt` (the JSON paths that differ, with both values). A Swift trap is caught too: the inputs still marked `<id>.running` are set aside as `trap-<id>` and the dump goes again.

## Running it

Needs Java (Gradle) and Swift on one machine; Python 3 standard library only.

| Command | What |
|---|---|
| `python3 tools/xfuzz/xfuzz.py run --minutes 30` | rounds of 2,000 inputs (`--count`), seeds 1, 2, 3, … (`--seed`), until the time is up; `--rounds N` instead of `--minutes` |
| `python3 tools/xfuzz/xfuzz.py run --families kanban,mindmap` | only those families (`MERFOLK_FAMILIES=kanban,mindmap` does the same) |
| `python3 tools/xfuzz/xfuzz.py replay a.mmd b/ ...` | inputs (a `.mmd`, given 358 points and unbounded as authored, or a directory with `source.mmd` and its JSON files, such as a divergence or a fixture) through both in full; prints what differs; full outputs in `build/xfuzz/replay/{kotlin,swift}` |
| `python3 tools/xfuzz/xfuzz.py minimise build/xfuzz/divergences/<id>` | delta debugging on lines then characters while the first differing stage (`--stage`) still differs; writes `minimised.mmd` beside it |
| `python3 tools/xfuzz/xfuzz.py check-swift DIR` | CI's Swift half: `DIR/inputs` and `DIR/kotlin.tsv` made elsewhere |

`--swift-config debug` uses the debug build (CI's smoke); the default is release with `-enable-testing`, about 30 times faster for the dumps. `--skip-swift-build` when it is built. `--out DIR` (default `build/xfuzz`). `XFUZZ_GRADLE_ARGS=--offline` passes arguments to every Gradle call.

Speed on a 10-core Mac: a round of 5,000 inputs takes 25 to 60 s, most of it Gradle starting; the dumps themselves are about 7 s in Kotlin and 4 s in Swift release (36 s in Swift debug for 3,000).

## Turning a divergence into a fixture

1. `xfuzz.py minimise <divergence>`, then tidy the source by hand.
2. Which language is wrong? Mermaid's behaviour decides where it applies (record it with `tools/oracle/record.mjs`); otherwise Kotlin's UTF-16 semantics, which are JavaScript's.
3. Add a conformance fixture with the stages that differed (`conformance/README.md`, adding a fixture), regenerate in the right language, check it fails in the other, fix that one.
4. Add a row below. If the bug is a kind of Swift construct, consider a rule in `tools/check-parity.py`.

## Findings

| Date | Family | Divergence | Fix | Fixture |
|---|---|---|---|---|
| 2026-11-27 | flowchart (test writers) | A shape's `w: 1e29` in the model: Kotlin's writer threw, Swift's wrote `null` | Kotlin's writers write `null` (`Json.decimalOrNull`) in the ten places Swift does | none (no corpus file holds such a number) |
| 2026-11-27 | requirement, block | `Unrecognized text '…'` quoted a lone surrogate in Kotlin (the lexer's one-unit error token at an emoji), U+FFFD in Swift | Kotlin's `Diagnostic` keeps its message well-formed | `requirement-parse/emoji-unrecognized-text`, `block-parse/emoji-unrecognized-text` |
| 2026-11-27 | sequence | A participant id starting with a combining mark: `participant:` + U+0301 lacks Swift's `hasPrefix("participant:")`, so it sorted after the messages | Swift's UTF-16 `utf16HasPrefix` and friends everywhere | `sequence-phone-fit/combining-mark-participant` |
| 2026-11-27 | gantt | A `todayMarker` comma followed by a combining mark: Swift's `split` did not split there | `utf16Split` | `gantt-scene/today-marker-combining-comma` |
| 2026-11-27 | sequence | Two participants `é` and `e` + U+0301: the layout's measure cache keyed by `TextRequest` (canonical `String ==`) measured the second as the first | keyed by `Planner.RequestKey` (UTF-16) | `sequence-scene/canonically-equivalent-names` |
| 2026-11-27 | kanban, mindmap | Two ids `é` and `e` + U+0301: Swift's String-keyed counter made the second `card:é#2` / `node:é#2` | `[[UInt16]: Int]`, `Set<[UInt16]>` | `kanban-parse/canonically-equivalent-ids`, `mindmap-parse/canonically-equivalent-ids` |
| 2026-11-27 | C4 | Two boundaries `é` and `e` + U+0301: Swift's String-keyed bounds grew the wrong one | `[[UInt16]: Box]` | `c4-scene/canonically-equivalent-boundaries` |
| 2026-11-27 | XY chart (and, by the same code, kanban, Sankey, quadrant, architecture, packet, radar, journey, C4, block, Gantt, sequence) | `titleFontSize: 1e9`: the test measurer's fallback failed too (measures past the 1,000,000-point cap); Kotlin's exception reached the catch-all (`MF9001` naming the exception class), Swift's `try?` said "Cancelled by the host" (`MF3005`) | both say "Internal error in merfolk: the test measurer failed", as Swift's Gantt and sequence code did; since 2026-11-27 (the first CI run's fuzz smokes found it as an internal error) config numbers are clamped to sane ranges, so this source draws with a 200-point title and an `MF2008` warning | `fuzz-regressions/xychart-title-a-billion-points-tall` (was `xychart-scene/test-measurer-fails`) |

The normalisation-pair rows were found by probing each family with such a pair after the first finding of the kind; the generator's `normalisationPair` mutation now makes them.

## Runs

| Date | Inputs | Time | Result |
|---|---|---|---|
| 2026-11-27 | 10,000 (2 rounds) | 1 minute | the first nine divergences (the writer, message and sequence ordering rows above) |
| 2026-11-27 | 255,000 (51 rounds of 5,000, seeds 100 to 150, every family about 9,000, flowcharts 73,000) | 35 minutes | one divergence (the test-measurer row) and one Kotlin dump out of memory (two inputs in flight looked divergent; their full outputs agree) |
| 2026-11-27, after the fixes | 180,000 (36 rounds, seeds 200 to 235, every family about 6,300, flowcharts 52,000) | 12 minutes | none |

## Not covered

- Lone surrogates: Swift strings cannot hold them, so the inputs never have them (the fuzzers' Kotlin side does).
- The platform measurers (CoreText, StaticLayout): only the test measurer.
- `theme` and `measure` stages: their inputs are not diagrams; the corpus pins them.
- Streams that rewrite text (`{"text": ...}` steps): the conformance runner's "ids only grow" check would fail them; steps are prefixes. About 0.3 % of inputs still fail that check (a word that was a node id becomes a keyword as its line grows, `node:direction`), in both languages alike, so their `stream` stage compares as an error.
