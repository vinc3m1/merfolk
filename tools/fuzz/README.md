# Fuzzing

Fuzzers for the Kotlin and Swift cores. The core must never throw (Kotlin) or trap (Swift) on any input, never hang, and never recurse on input depth (native architecture doc, section 10). Milestone 1 asks for 30 minutes per language with no crash.

- **Date**: 2026-11-16T04:00-08:00
- **Revised**: 2026-11-16T05:05-08:00 (stack size, seeds from Jazzer's corpus, three performance bugs fixed, one open finding)
- **Revised**: 2026-11-16T06:10-08:00 (the layout-size finding fixed with `MF3006`; CI compiles both harnesses)
- **Revised**: 2026-11-21T19:30-08:00 (subgraphs: the Kotlin generator makes `subgraph` blocks and the checks cover clusters, Swift pending; a 5-minute Kotlin `structured` run after it, 61,580 inputs, found nothing)
- **Revised**: 2026-11-21T19:33-08:00 (subgraphs in Swift: the Swift generator and checks match Kotlin's; a 5-minute Swift release `structured` run after it, 5,410,681 inputs, found nothing)
- **Revised**: 2026-11-21T20:20-08:00 (the Pele layout: clusters are drawn, so the scene checks drop `MF2007` and check the element table, reading positions and children inside their clusters, in both languages; a 5-minute Swift release `structured` run after it, 6,117,689 inputs, found nothing)
- **Revised**: 2026-11-21T22:40-08:00 (phone fit: the default model is also planned adaptively, for a phone and for a narrow width with a flip held while streaming, with the adaptive invariants checked, in both languages; a 3-minute Kotlin `structured` run after it, 10,075 inputs, found one timing finding only under Jazzer's instrumentation and a concurrent simulator run, 212 to 570 ms with `fuzzRepro`; a 3-minute Swift release run, 835,580 inputs, found nothing)
- **Revised**: 2026-11-21T22:55-08:00 (styles and metadata: both generators add frontmatter and directive preludes, good and bad, and `classDef`, `class`, `style`, `linkStyle`, `click`, `accTitle`, `accDescr` and Markdown statements; 3-minute runs after it, Kotlin `structured` 29,135 inputs and Swift release `both` 1,424,098 inputs, found nothing)
- **Revised**: 2026-11-22T00:12-08:00 (review fixes to the styles and metadata track: directives anywhere, sanitizeDirective, js-yaml rules for frontmatter, marked's inline lexer for Markdown labels; 3-minute runs after them, Kotlin `structured` 18,638 inputs and Swift release `both` 1,328,930 inputs, found nothing)
- **Revised**: 2026-11-22T01:05-08:00 (the five tracks merged: 3-minute runs after each merge; after the phone fit merge, a Swift release `both` run found the hourglass missed at its centre, fixed in both languages)
- **Revised**: 2026-11-22T02:30-08:00 (integration fixes: placeholder estimates for the width class, edge data read with the shape data reader and on any vertex; 3-minute runs after them, Kotlin `structured` 7,211 inputs and Swift release `both` 780,292 inputs, found nothing)
- **Revised**: 2026-11-22T04:10-08:00 (diagram families: one structured input in five is a sequence, state, class or ER diagram (or another type's header, or a near miss), from each family's statements, flowchart tokens and garbage; the checks take a model of any family, with the flowchart's own checks kept for flowcharts; the dictionary has the families' headers and tokens; 3-minute runs after it, Kotlin `structured` 32,059 inputs and Swift release `both` 995,648 inputs, found nothing)
- **Revised**: 2026-11-22T05:30-08:00 (sequence diagrams: the generators add a sequence diagram's own statements (every participant type, create and destroy, the half arrows, notes, activations, autonumber, links, properties, details, wrap directives, entity codes) and blocks nested up to 5 deep, and the dictionary its tokens; the scene check lets a text stand alone outside flowcharts (a sequence title), which the first Kotlin run found; 3-minute runs after it, Kotlin `structured` 14,788 inputs and Swift release `both` 504,666 inputs, found nothing)
- **Revised**: 2026-11-22T06:43-08:00 (sequence review fixes: the generators' sequence statements add JSON nested 2,500 and 70 deep, a 4,001-item array and an 8,000-character string in `properties` and `links`; the first Kotlin `structured` run found a block's empty last `else` section with a negative height, fixed in both languages; 3-minute runs after the fix, Kotlin `structured` 12,358 inputs and Swift release `both` 545,630 inputs, found nothing)
- **Revised**: 2026-11-22T05:30-08:00 (state diagrams: both generators gain state statements (composite states with regions, notes, `as x:y`, `scale`, `hide empty description`, Mermaid's rejects); 3-minute runs found element parents that did not follow the layout and a negative side span, both fixed in both languages; 3-minute runs after the fixes, Kotlin `structured` 20,090 inputs and Swift release `both` 734,260 inputs, found nothing)
- **Revised**: 2026-11-22T08:30-08:00 (state diagrams after review: both generators add deep state structures, 8 to 70 composites each used inside the one before or written inside each other, some with regions, a note or a loop innermost; the layout caps nesting instead of failing; the two earlier state findings now have fixtures; 3-minute runs after it, Kotlin `structured` 13,901 and `raw` 38,621 inputs and Swift release `both` 767,492 inputs, found nothing)
- **Revised**: 2026-11-22T04:57-08:00 (class diagrams: more class statements and `classDiagramX` in the structured generators; a 3-minute Kotlin `structured` run, 35,131 inputs, and a 3-minute Swift release run, 880,820 inputs, found nothing)
- **Revised**: 2026-11-22T05:50-08:00 (class review fixes: the Swift checks compare element ids by UTF-16 code units, as Kotlin does, so two canonically equivalent class ids are two elements, not a duplicate; 3-minute runs after the fixes, Kotlin `structured` 21,850 inputs and Swift release `both` 919,112 inputs, found nothing)
- **Revised**: 2026-11-22T05:00-08:00 (entity relationship diagrams: the ER family parses and draws, and both generators make more ER statements: every cardinality word, `u` (MD_PARENT), classes on both ends, an aliased entity with generics, `?` and back-quoted words, subgraph titles, `classDef` with trailing white space, entity codes, `title` words; the dictionary has ER tokens; 3-minute runs after it, Kotlin `structured` 30,900 inputs and Swift release `both` 887,182 inputs, found nothing)
- **Revised**: 2026-11-22T05:40-08:00 (ER review fixes: both generators also make names that begin or end with `-` (relationships whose names join to the same id), lines ending in `direction` or `accTitle` followed by the rest on the next line, and Markdown in names and labels; 3-minute runs after it, Kotlin `structured` 14,517 inputs (beside a Swift run) and Swift release `both` 729,238 inputs, found nothing)
- **Revised**: 2026-11-22T07:55-08:00 (the four families merged one at a time, 3-minute runs after each merge: the structured generators make a sequence block for a sequence header and deep state structures for the other family headers; after the ER merge a Swift release `both` run found a class diagram that never finished parsing in lenient mode, fixed in both languages; after the fix, 5-minute runs, Kotlin `structured` 14,448 inputs and Swift release `both` 708,866 inputs, found nothing new. Each Kotlin run since the class merge reports one timing finding, a 7,337-unit `classDiagramX` source with 70 chained composite states, at 3.4 s while Jazzer replays its corpus before `INITED` (classes still being instrumented); `fuzzRepro` runs it in 63 to 169 ms, so it is not a bug)
- **Revised**: 2026-11-22T09:55-08:00 (mindmap and timeline review fixes: both generators also make mindmap ids whose element ids could collide, a repeat's `#2` beside a literal `a#2`, and ids holding `->`; 3-minute runs after it, Kotlin `structured` 9,808 inputs, Kotlin `raw` 11,952 inputs and Swift release `both` 322,362 inputs, found nothing)

Both fuzzers drive the whole pipeline on each input and check the same things (`PipelineCheck.kt` and `PipelineCheck.swift`, kept line by line):

- parse in strict and lenient mode with the default limits, and in lenient mode with tight limits (400 units, 6 nodes, 4 edges, subgraphs 2 deep and 3 in all);
- for each model: measure with the test measurer, lay out, build the scene, hit test at a grid of points, at each node's centre (which must hit that node) and at NaN and infinite points;
- no internal error (MF9001), a scene for every model unless it is too large to lay out (one MF3006 error, which is not a finding), every range inside the source, strict mode has a model exactly when it has no errors and then the lenient one, edge lengths 1 to 10, node and edge counts within the limits;
- clusters: unique ids, no node with a cluster's id, edge ends that are nodes or clusters, `parent` and `children` agreeing both ways, parent chains no deeper than `maxSubgraphDepth` (so no cycle), no more clusters than `maxSubgraphs`, and no diagnostics with a scene;
- every scene number finite, no negative sizes, element ids unique, one element per node, edge and cluster in that order, reading positions a permutation of the table, every node and cluster inside the cluster it is in, text lines inside their text;
- the default model planned adaptively too (the planner's tier 1), for a phone's 358 points and for 200 points with a flip held while streaming, every scene check above on each; for the phone: `fits` agrees with the width, nothing adapted when the authored layout fits, never wider than as authored (1 point for re-measuring), a flip only on an `LR` or `RL` diagram and only when it fits, at most 2 measure rounds and 7 layouts;
- the whole run done twice gives equal results (determinism), and one run takes under 2 s.

There are two targets in each language:

| Target | Input |
|---|---|
| `raw` | the bytes, read as UTF-8, are the source; mutated with the [flowchart dictionary](flowchart.dict) |
| `structured` | the bytes steer `FlowchartGenerator`, which builds a source from flowchart tokens (one input in five is another diagram family instead: a family header, its statements, flowchart tokens and garbage): ids, shapes (supported, unsupported and unclosed), link kinds, inline and pipe labels, separators, statements merfolk does not support, `subgraph` blocks (good and bad headers, nested up to 4 deep (state diagrams: composites up to 70 deep, and chains of composites each used inside the one before), ids that collide with node ids, `direction` lines, ends of every kind or none), numbered repeats that reach the node, edge, length and subgraph depth and count limits, long labels, a cut at the end as in streaming, and unicode (emoji, ZWJ sequences, flags, combining marks, RTL text and bidi controls, CJK, NUL, and in Kotlin lone surrogates) |

Both are seeded from every `conformance/fixtures/**/source.mmd`.

CI compiles both harnesses (`./gradlew :merfolk-core:compileFuzzKotlin` and `swift build --target MerfolkFuzz`) so they do not rot, but runs neither.

## Kotlin (Jazzer)

Jazzer 0.30.0 lives in `merfolk-core`'s own `fuzz` source set, so it is never on the main or test classpath and never in the published artifact. From `kotlin/`:

| Command | What |
|---|---|
| `./gradlew :merfolk-core:fuzz -Pfuzz.target=raw -Pfuzz.seconds=1800` | one target for a given time (`raw` or `structured`; default `raw`, 1800 s) |
| `./gradlew :merfolk-core:fuzzShort` | both targets for 15 s each, about 30 s in all (for CI; not in CI yet) |
| `./gradlew :merfolk-core:fuzz -Pfuzz.target=structured -Pfuzz.input=FILE -Pfuzz.sourceOut=OUT.mmd` | replay one finding; for `structured`, also write the source it generates |
| `./gradlew :merfolk-core:fuzzRepro -Pfuzz.input=A.mmd,B.mmd` | run sources through the checks without Jazzer's instrumentation, and time them |

The corpus grows in `merfolk-core/build/fuzz/corpus/<target>` and is kept between runs; findings and Jazzer's Java reproducers go to `merfolk-core/build/fuzz/findings/<target>`. A failed check is a finding; `--keep_going=100` lets a run go on after one (Jazzer dedups them by stack trace). libFuzzer's `-timeout=20` catches hangs. The JVM runs with `-Xss512k`, the stack of an iOS secondary thread, so deep recursion on input shows up as an internal error. Paths in `-P` properties are relative to `kotlin/merfolk-core`; absolute paths are safest.

Jazzer's instrumentation makes the core about ten times slower, so the 2 s per run bound is strict there: check a timing finding with `fuzzRepro` before calling it a bug.

## Swift (MerfolkFuzz)

Apple's Swift toolchain cannot build libFuzzer targets for macOS (`swiftc -sanitize=fuzzer` reports "unsupported option ... for target arm64-apple-macosx"), so `MerfolkFuzz` (an executable target in the root `Package.swift`, not a product) is a small fuzzer of its own: seeded, libFuzzer-style byte mutation (bit flips, inserts, deletes, repeated chunks, splices, dictionary tokens, growing length limit) plus the structure-aware generator. From the repo root:

```sh
# Release, exclusivity checks on, no coverage: fastest (about 5,000 inputs a second).
swift build -c release --product MerfolkFuzz -Xswiftc -enforce-exclusivity=checked
.build/release/MerfolkFuzz --seconds 1800

# Release with Address Sanitizer and edge coverage: slower, but coverage-guided.
swift build -c release --product MerfolkFuzz --sanitize=address \
  -Xswiftc -sanitize-coverage=edge,trace-pc-guard -Xswiftc -enforce-exclusivity=checked --build-path .build/fuzz-cov
.build/fuzz-cov/release/MerfolkFuzz --seconds 1800

# Debug with Address Sanitizer (assertions on).
swift build -c debug --product MerfolkFuzz --sanitize=address
.build/debug/MerfolkFuzz --seconds 600
```

Options: `--seconds N` (default 1800), `--seed N` (default 1), `--target both|raw|structured` (default both, in turn), `--out DIR` (default `.build/fuzz`), `--max-len N` (default 65536), `--hang-seconds N` (default 20), `--seeds DIR` (more seeds, repeatable), `--stack-kb N` (default 512: the child fuzzes on a thread with the stack of an iOS secondary thread, so deep recursion on input traps; a stack overflow shows up as a crash with signal 10 or 11). The corpus Jazzer grows is good seed material: `--seeds kotlin/merfolk-core/build/fuzz/corpus/raw` replays all of it through the Swift core first, then mutates it.

Coverage: `swiftc` accepts `-sanitize-coverage` only together with a sanitizer. With it, the compiler calls the trace-pc-guard hooks in `swift/Fuzz/MerfolkFuzzCoverage/coverage.c`, which count hits per edge; an input that reaches a new edge or a new hit-count bucket (libFuzzer's 1, 2, 3, 4-7, 8-15, 16-31, 32-127, 128+) joins the corpus and is saved to `<out>/corpus/<target>`. Without it the fuzzer runs coverage-free and the report says `cov: off`.

A Swift trap ends the process, so `MerfolkFuzz` runs as a parent and a child. The child writes each input to `<out>/current.input` (one tag byte for the target, then the input) before running it. When the child dies on a signal, or the file has not changed for `--hang-seconds`, the parent kills it, saves the input as `<out>/findings/crash-*` or `hang-*` (`.raw` or `.structured` input, `.mmd` source, `.txt` reason), and starts a new child with the next seed. A failed check does not end the child; it is saved as `fail-*` (once per distinct message) and the run goes on. The exit status is 1 if anything was found.

| Command | What |
|---|---|
| `MerfolkFuzz --repro FILE` | run one input (a `.mmd` source, a `.raw` finding, or a `.structured` finding) through the checks, timing each stage |
| `MerfolkFuzz --seconds 30 --self-test crash` (or `hang`) | check the harness: the first child traps (or hangs) after 1,000 inputs and the parent must save it |

## Turning a finding into a regression fixture

1. Get the source: for Kotlin `structured`, replay with `-Pfuzz.sourceOut`; for Swift, the `.mmd` next to the finding.
2. Minimise it by hand or with a script around `fuzzRepro` or `--repro`, keeping what makes the check fail (a performance bug can go in `worstCaseInputsStayFast` in `FlowParserTest.kt` and `FlowParserTests.swift` instead, at full size).
3. Add `conformance/fixtures/fuzz-regressions/<name>/` with `fixture.json` and `source.mmd` (see [the corpus README](../../conformance/README.md)), record Mermaid's verdict, and regenerate the expected files with both regenerators.
4. Fix both languages, in separate commits.

## Findings so far

| Date | Found by | Bug | Fixture |
|---|---|---|---|
| 2026-11-16 | Kotlin `structured` (one run over 2 s under Jazzer) | Lenient recovery rescanned an unclosed edge label up to a quote far ahead from every line: `A-.\n` × 12,000 then `"` took 0.55 s (Kotlin) and 2.7 s (Swift) per lenient parse. Fixed in both lexers by remembering the last text run per state. | `fuzz-regressions/unclosed-edge-label-before-quote`, and a case in `worstCaseInputsStayFast` |
| 2026-11-16 | minimising the finding above | The parser copied and cleaned an inline edge label that ran over many lines to a link far ahead once per line that recovery revisited: `A-.x\n` × 9,900 then `.->` took about 0.95 s per run (Kotlin) and 0.33 s per lenient parse (Swift). Fixed in both parsers by cleaning the label when the statement is applied. | `fuzz-regressions/edge-label-over-lines-to-a-far-link`, and a case in `worstCaseInputsStayFast` |
| 2026-11-16 | Swift coverage build `raw` (one run over 2 s) | A chain runs on over many lines when each link takes its line break; when it failed at its end, lenient recovery parsed it again from every line: `G -->\n` × 8,300 took about 2 s per run (Kotlin) and 22 s per lenient parse (Swift). Fixed in both parsers: a statement that reaches a node of a failed statement (with an empty lexer stack) goes straight to that failure. Parse results unchanged on the corpus and on all fuzz corpora. | `fuzz-regressions/chain-over-lines-fails-at-the-end`, and two cases in `worstCaseInputsStayFast` |
| 2026-11-16 | Swift `structured` (failed check) | A flowchart within the limits can need more than the layout's cap of 100,000 nodes and bend points (`LayoutOptions.maxLayerNodes`), and `Merfolk.scene` reported MF9001 "Internal error in merfolk: too many nodes and bend points to lay out". Example: a chain of 49 links of length 10 (`n0 -----------> n1` ...) plus each node linked five times to the last one: 50 nodes, 294 edges, 4 KB, 123,236 layer nodes. Both languages. Fixed in both: a diagnostic code of its own, `MF3006` "diagram too large to lay out", with a range covering the whole diagram, checked by the planner before measuring (the count depends only on the edges' ends and lengths) and never cached by the views; the fuzz checks accept it. Two-minute runs after the fix (Kotlin `structured`, Swift release `both`) found nothing. A layout that degrades instead is for the Pele port (milestone 2). | `fuzz-regressions/too-large-to-lay-out` |
| 2026-11-22 | Swift release `both` (failed check), after the phone fit merge | Six shapes in a row planned for a phone put an hourglass at x = 498.137…; its centre, worked out from its bounds, was an ulp off the point where its bow-tie outline crosses itself, and a hit test there with no tolerance returned nothing. Both languages. Fixed in both: the hourglass's hit shape is its box (`NodeGeometry.hitBox`); edges still meet the bow tie. | `fuzz-regressions/hourglass-centre-off-the-grid`, and `anHourglassIsHitAtItsCentreWhereverItIs` in `HitTestTest.kt` and `HitTestTests.swift` |
| 2026-11-22 | Swift release `both` (failed checks), state diagrams | A scene element's parent came from Mermaid's parent ids, which can name the state itself or form a ring of composites redeclared inside each other; and a state whose label measures nothing had a negative side span, which the layout refuses. Fixed in both: parents follow the layout, which breaks rings; the span is at least 0. | `fuzz-regressions/state-composites-redeclared-in-a-ring`, `state-composite-inside-itself`, `state-label-that-measures-nothing` |
| 2026-11-22 | review of the state diagrams (the generators nested only 4 deep) | Sources Mermaid accepts nested the layout's groups past 64 and the scene was MF9001: composites each used inside the one before (Mermaid nests a state where it is first used), composites with regions inside each other (the parser counted only the outer region), and a note's unseen group innermost. Fixed in both: the layout puts what is deeper into the deepest group that can hold it; the nesting limit counts every region level. | `fuzz-regressions/state-composites-chained-past-the-nesting-cap`, `state-note-past-the-nesting-cap`, `state-regions-nested-past-the-depth-limit` |
| 2026-11-22 | Swift release `both` (hang), after the families merge | `classDiagram\nnamespace y{class}\nnote for"` never ended in lenient mode: the bad `class}` let the lexer pop the namespace's condition on `}` while the parser kept the namespace open, so recovery could not cut the condition stack back to the namespace's depth, the unclosed string's condition stayed on top, and the same string was read and skipped at the end for ever (Kotlin ran out of memory on the diagnostics). Both languages. Fixed in both: a namespace frame keeps the condition stack it opened with, and recovery puts it back whole. | `fuzz-regressions/class-namespace-closed-by-a-bad-class` |
| 2026-11-22 | Kotlin and Swift `structured` and `raw` (failed checks), mindmaps and timelines | Every timeline scene broke two scene checks: its axis and arrow were top-level ops outside any element's group, and a period's or event's bounds lay outside its section's, which were the header's alone. Fixed in both: the axis is drawn in the first item's group, and a section's bounds take in its periods and events (its hit shape stays the header). Three-minute runs of all four targets after the fix (Kotlin `structured` 9,546 and `raw` 9,135 runs under Jazzer, Swift release `structured` 388,698 and `raw` 196,506 inputs, the generators now writing mindmap trees nested by indentation and timeline statements) found nothing. | `timeline-scene/*` (the scenes' element bounds and groups) |
