# Testing

How merfolk checks itself, one section per part of the safety net.

## Performance, size, coverage and mutation gates

- **Date**: 2026-11-27T17:30-08:00
- **Revised**: 2026-11-27T19:10-08:00 (the gates in `.github/workflows/gates.yml` instead of steps in ci.yml's jobs; the Swift performance gate on Linux; coverage and the iOS size gate nightly; the first mutation runs' results)
- **Author**: validation subagent (performance, size, coverage and mutation track)

Four checks that the conformance corpus cannot make: that a change did not make merfolk slower or bigger, which code no test reaches, and whether the tests that do reach it would notice a bug there.

| Gate | Guards | Runs | Fails when | Baseline |
|---|---|---|---|---|
| Performance | algorithmic work and wall time of parse, scene and phone-fit scene | every change (Linux, both languages) | work units differ at all; a family's wall time over 3x, or everything over 2x | `tools/perf/` |
| Size | the published jar and AARs; how much an iOS app grows | Android every change (Linux); iOS nightly (macOS) | an artifact grows more than 5% | `tools/size/` |
| Coverage | which families and files the tests reach | nightly and on demand (report only) | never; read the table | none |
| Mutation | whether the tests notice small bugs in a family | monthly and on demand | never; read the score and the survivors | none |

### Performance gate

What it measures, for every `source.mmd` of the Mermaid oracle corpora (`conformance/fixtures/mermaid-*`, 4,931 sources) plus 14 generated inputs a few times larger than the corpus's (`scale/*`: flowchart, sequence, class, state, ER, Gantt and mindmap at 40 and 160 elements):

- **Work units**: what a `Control` is charged for parse, the as-authored scene and the adaptive scene at 390 points (the units in `Control.kt`: tokens, statements, measure requests, layout passes, crossing counts, elements). They are deterministic and the same in Kotlin and Swift, so the check is exact and noise-free. The baseline, `tools/perf/work-units.tsv`, is one file for both languages, one line per input: any difference fails, the way the API dumps do, and the failure lists the inputs that moved (`input parse/scene/adaptive before -> after`). Growth over 10% for a family or 50% for one input is named a regression in the message. Because both languages compare with the same file, a change to one language's work fails the other's gate until it does the same work: this is also a Kotlin-versus-Swift check. On 2026-11-27 both languages produce the same 5,591,412 units over all 4,945 inputs.
- **Wall time**: the fastest of 5 rounds (after 5 warm-up rounds) of parse + scene + adaptive scene per input, summed per family, against `tools/perf/time-kotlin.tsv` and `time-swift.tsv`. CI machines differ from the machine that made the baseline and are noisy, so each round also times a fixed calibration workload (string building, hashing, sorting, double maths) and the baseline is scaled by the ratio. It fails only when a family takes more than 3x its scaled baseline (and at least 2 ms more), or all inputs more than 2x; over 1.5x it prints a note. On a loaded M5 Pro run-to-run noise was up to 1.4x.

Run it:

```sh
cd kotlin && ./gradlew :merfolk-core:perfGate               # Kotlin
swift run -c release MerfolkBench gate tools/perf          # Swift, from the repo root
# Swift on Linux, as CI runs it:
docker run --rm -v "$PWD":/src:ro swift:6.3.3-noble bash -c \
  'cd /src && swift build -c release --product MerfolkBench --scratch-path /tmp/b && /tmp/b/release/MerfolkBench gate tools/perf'
```

Update the baselines when a change to the work or the speed is intended, and commit `tools/perf/` with the change, so the diff shows which inputs moved:

```sh
cd kotlin && ./gradlew :merfolk-core:perfGate -Pperf.update
swift run -c release MerfolkBench gate tools/perf update
```

Either command rewrites `work-units.tsv` (the other language must then agree with it) and its own `time-*.tsv`. The wall-time baselines were taken on a developer Mac; each CI run uploads what it measured (artifacts `perf-kotlin` and `perf-swift`, also written wherever `MERFOLK_PERF_OUT` points), so a baseline can be taken from a CI machine instead by copying its `time-*.tsv` into `tools/perf/`.

CI cost: see [Where they run](#where-they-run). The Swift gate builds and runs on Linux (the `swift:6.3.3-noble` container) as well as on macOS: work units are the same on both, and on 2026-11-27 Linux wall time was within 1.1x of the Mac baseline once calibrated.

### Size gate

- **Android** (`tools/size/android-size.py`): the `merfolk-core` jar and the `merfolk-android` and `merfolk-compose` release AARs as built for publishing, each as a file and as the uncompressed bytes of its classes (what R8 starts from in an app), against `tools/size/android.tsv`.
- **iOS** (`tools/size/ios-size.sh`): how much an app's executable grows with each module, in a Release build for iOS devices (arm64). Four small probe programs in `tools/size/probe/` are linked the way Xcode links an app's Release build (optimised, whole module, dead code stripped, local symbols stripped) against the package's Release objects: one that uses only UIKit and SwiftUI, one that parses with `MerfolkCore`, one that shows a `MermaidUIView`, one that shows a SwiftUI `MermaidView`. Each size is the probe's stripped executable minus the first's, against `tools/size/ios.tsv`.

Either fails when a size is more than 5% over its baseline, and reports one more than 5% under it so the baseline can be lowered. The sizes depend on the compiler, so each baseline records it (Kotlin and the Android Gradle plugin; the Xcode); with another compiler the margin is 15% and the run warns.

On 2026-11-27:

| Artifact | Bytes |
|---|---|
| `merfolk-core` jar | 2,512,443 (5,280,176 of classes) |
| `merfolk-android` AAR | 166,075 (374,769 of classes) |
| `merfolk-compose` AAR | 72,051 (198,082 of classes) |
| iOS app growth with `MerfolkCore` (Xcode 27.2) | 4,838,712 |
| with `MerfolkUIKit` (and the core) | 5,230,936 |
| with `MerfolkSwiftUI` (and both) | 5,323,672 |

Run and update:

```sh
tools/size/android-size.py --check     # builds the jar and AARs first; --no-build uses what is built
tools/size/android-size.py --update
tools/size/ios-size.sh --check         # builds the package for iOS devices first; --products DIR uses a build
tools/size/ios-size.sh --update
```

`xcodebuild build` of the package's scheme instruments it for code coverage unless told not to (about 1.9 MB more in `MerfolkCore.o`), which no app's own build does: the script and CI build with `CLANG_COVERAGE_MAPPING=NO`, and the script refuses objects with coverage counters in them.

CI cost: see [Where they run](#where-they-run). The Android check builds the jar and AARs (a minute or two on Linux, per change); the iOS check makes its own Release build for devices (about 1.5 minutes on an M5 Pro, nightly).

### Code coverage

- **Kotlin**: Kover (0.9.11) instruments `merfolk-core`'s tests and the Android modules' unit tests. `cd kotlin && ./gradlew koverXmlReport koverHtmlReport` writes the merged reports to `kotlin/build/reports/kover/` (`report.xml`, `html/`), reusing tests that already ran. The bench and fuzz source sets are left out. Android coverage here is the JVM unit tests' only: the instrumented tests on a device are not measured, so `merfolk-android` shows 33% and `merfolk-compose` 0%.
- **Swift**: `tools/coverage/swift-coverage.sh [--run] [--xcresult <bundle>] <out dir>` reads `swift test --enable-code-coverage` (MerfolkCore on macOS; `--run` runs it) and, given the result bundle of an iOS Simulator run with `-enableCodeCoverage YES`, the view layers' coverage (they compile empty on macOS). It writes llvm-cov's export and HTML report, xccov's report and the table.
- **The table**: `tools/coverage/coverage-table.py --kotlin <report.xml> --swift <export.json> --xccov <report.json>` prints line coverage per diagram family and layer, for either language or both, then the least-covered files. A file belongs to a family by its name (`FlowParser`, `SequenceLayout`); files no family claims are "shared" (the planner, the scene builder, the theme, Markdown labels, link sanitising, text measurement).

The nightly run writes the table into the run summary and uploads the reports (`coverage-kotlin`, `coverage-swift`). Nothing fails on a number: the table is for finding whole features no test diagram reaches.

Line coverage on 2026-11-27, after the fixtures below:

| Family or layer | Kotlin lines | Kotlin covered | Swift lines | Swift covered |
|---|---|---|---|---|
| architecture | 1722 | 93.0% | 2498 | 93.4% |
| block | 1984 | 92.3% | 2851 | 92.7% |
| c4 | 2083 | 91.9% | 2913 | 92.3% |
| class | 2361 | 92.8% | 3329 | 94.5% |
| er | 1715 | 94.8% | 2501 | 96.7% |
| flowchart | 5418 | 93.5% | 8207 | 93.6% |
| gantt | 2855 | 92.4% | 4451 | 93.9% |
| gitgraph | 1385 | 92.6% | 2146 | 93.8% |
| journey | 740 | 94.6% | 1155 | 96.0% |
| kanban | 620 | 89.4% | 898 | 92.0% |
| mindmap | 901 | 92.7% | 1332 | 94.5% |
| packet | 616 | 89.4% | 937 | 91.7% |
| pie | 997 | 93.4% | 1551 | 94.3% |
| quadrant | 900 | 89.7% | 1500 | 92.1% |
| radar | 1056 | 89.0% | 1583 | 91.1% |
| requirement | 1100 | 91.8% | 1648 | 95.3% |
| sankey | 999 | 91.3% | 1448 | 93.8% |
| sequence | 3071 | 90.6% | 4339 | 92.0% |
| state | 2107 | 92.0% | 3015 | 93.9% |
| timeline | 765 | 93.7% | 1149 | 96.1% |
| xychart | 1402 | 92.7% | 2049 | 94.9% |
| android | 1645 | 32.8% | - | - |
| compose | 352 | 0.0% | - | - |
| pele layout | 3141 | 99.4% | 5783 | 99.3% |
| shared | 5928 | 93.5% | 8676 | 92.4% |
| swiftui | - | - | 308 | 76.0% |
| uikit | - | - | 2480 | 88.1% |
| **all** | 45863 | **90.1%** | 68747 | **93.7%** |

Least-covered Kotlin files (at least 50 lines), by uncovered lines:

| File | Lines | Covered | Uncovered |
|---|---|---|---|
| MermaidView.kt | 573 | 0.7% | 569 |
| Mermaid.kt | 246 | 0.0% | 246 |
| SceneRenderer.kt | 239 | 1.3% | 236 |
| StaticLayoutTextMeasurer.kt | 229 | 0.0% | 229 |
| MarkedInline.kt | 612 | 76.0% | 147 |
| FlowConfig.kt | 1016 | 85.8% | 144 |
| MermaidViewportState.kt | 106 | 0.0% | 106 |
| SequenceModel.kt | 247 | 68.8% | 77 |
| FlowchartModel.kt | 332 | 76.8% | 77 |
| RadarParser.kt | 555 | 87.2% | 71 |
| ClassScene.kt | 1023 | 93.6% | 65 |
| ElementStyles.kt | 482 | 87.1% | 62 |
| XyChartModel.kt | 138 | 57.2% | 59 |
| GanttAxis.kt | 194 | 71.6% | 55 |
| GanttDates.kt | 739 | 93.1% | 51 |

Least-covered Swift files (at least 50 lines), by uncovered lines:

| File | Lines | Covered | Uncovered |
|---|---|---|---|
| MarkedInline.swift | 1154 | 75.5% | 283 |
| FlowConfig.swift | 1779 | 87.6% | 221 |
| ElementStyles.swift | 808 | 85.3% | 119 |
| RadarParser.swift | 876 | 89.3% | 94 |
| ClassScene.swift | 1534 | 93.9% | 94 |
| MermaidUIView.swift | 622 | 85.2% | 92 |
| FlowchartModel.swift | 269 | 68.0% | 86 |
| GanttDates.swift | 1252 | 93.2% | 85 |
| BlockParser.swift | 800 | 89.8% | 82 |
| FlowParser.swift | 2299 | 96.6% | 79 |
| SceneRenderer.swift | 334 | 76.6% | 78 |
| ArchitectureScene.swift | 989 | 92.1% | 78 |
| MerfolkSwiftUI.swift | 308 | 76.0% | 74 |
| SequenceScene.swift | 774 | 90.4% | 74 |
| DiagramViewport.swift | 425 | 83.5% | 70 |

The Android modules' numbers are their JVM unit tests' only (the instrumented and golden image tests are not measured); `compose` has no JVM unit tests. The model files (`SequenceModel`, `FlowchartModel`, `XyChartModel`) are mostly `equals`, `hashCode` and `toString`.

The gaps closed here, each with conformance fixtures checked against Mermaid 12.2.0 by the oracle wherever Mermaid's database holds the answer (both languages agree on every one):

| Gap | Fixtures |
|---|---|
| Markdown labels: marked's inline HTML (comments, closing tags, attributes, processing instructions, CDATA, declarations) and links (titles, escapes, nested parentheses, unclosed links, emphasis a link cuts); the least-covered file in both languages | `flowchart-style/markdown-marked-html` (verdict only: Mermaid's DOMPurify changes HTML labels, which merfolk keeps), `flowchart-style/markdown-marked-links` |
| Link sanitising (`@braintree/sanitize-url`): character references, `&newline;` and `&tab;`, backslash and percent-encoded white space, percent-encoded schemes, broken UTF-8, `data:` and `vbscript:` | `flowchart-style/click-url-sanitize`, `class-diagram/link-entities`, `gantt-parse/click-entities`, `state-parse/click-entities`, `kanban-parse/link-entities` |
| Sequence box colours (`CSS.supports`): `rgb()`, `rgba()`, `hsl()`, `hsla()` in comma and space syntax, exponents, angles, `none`, slash alpha, malformed calls | `sequence-parse/box-colour-functions` |
| Gantt date formats: one-digit day and month, weekday names, bracketed literals, ISO week, the 1-to-24 hour, am/pm, short names, milliseconds, durations in other number forms | `gantt-dates/format-short-tokens`, `format-weekday-name`, `format-advanced-tokens`, `format-fraction-of-second`, `duration-number-forms` |
| Pie theme sizes and percentages (from the mutation run below) | `pie-scene/theme-variable-edges`, `pie-scene/theme-variable-malformed`, `pie-parse/reject-number-forms`, `pie-parse/values-and-comments`, `pie-parse/html-attribute-quotes`, `pie-parse/accessibility-block` |
| The config readers (`FlowConfig`, both languages' second least-covered file): every JSON string escape, exponents, negative zero and null in an init directive; each way a directive's JSON is broken; js-yaml's double-quoted escapes, quoting, comments, nulls and number forms in frontmatter (checked against Mermaid's resolved `getConfig()`); Swift's `FlowConfig.swift` went from 82.6% to 87.6% | `flowchart-style/config-json-escapes`, `config-json-bad`, `frontmatter-yaml-scalars` |
| Pie scenes past Mermaid's view box, gantt settings no fixture set (from the mutation runs below) | `pie-scene/outer-stroke-past-view-box`, `slice-stroke-past-view-box`, `labels-past-view-box`, `gantt-scene/config-every-setting` |

The link fixtures found a bug in both languages, fixed in both: Mermaid runs `encodeEntities` over the whole source before any parser, so sanitize-url never sees a `#name;` character reference (it sees a placeholder), while merfolk decoded them. `&#106;avascript:x` stayed a harmless relative link in Mermaid and became `about:blank` in merfolk; `https://example.com/?q=a&#35;b` became `https://example.com/?q=a#b`, a different link. `LinkUrl.sanitize` now encodes first and turns the placeholders back after, as the oracle does; no existing fixture changed.

The config fixtures found a second, fixed in both languages: js-yaml's JSON schema reads `0x1F`, `0o17` and `0b11` (lower-case prefix, optional sign) as integers, so Mermaid spaces nodes 31 apart for frontmatter `nodeSpacing: 0x1F`, while merfolk read the value as text and drew its default. The frontmatter reader now reads them as numbers, written as JavaScript writes them (`31`). `.inf` and `.nan` stay text, as no setting merfolk reads takes a value that is not finite. No existing fixture changed.

### Mutation testing

PIT (1.30.2, with its JUnit 5 plugin) changes one thing at a time in a family's compiled classes (a `<` to `<=`, a `+` to `-`, a condition to `false`, a return value to a default) and runs the tests that cover that line. A mutant no test fails on "survived": either the tests miss that behaviour, or the change makes no observable difference (an equivalent mutant, common in bounding-box arithmetic). Each family's mutants run every unit test that covers them and only that family's own conformance fixtures (`merfolk.conformanceOnly`, below), not the whole corpus, so a small family takes minutes rather than hours.

```sh
cd kotlin && ./gradlew :merfolk-core:pitest -Ppit.family=pie     # any family name; reports in merfolk-core/build/reports/pitest/<family>/
python3 tools/mutation/pit-summary.py kotlin/merfolk-core/build/reports/pitest/pie/mutations.xml
```

The family table (class name prefixes and fixture folders) is `pitFamilies` in `kotlin/merfolk-core/build.gradle.kts`. Mutants that loop forever end in PIT's timeout (twice the normal time plus 4 seconds) and count as killed. Kotlin-generated null checks are not mutated (`avoidCallsTo`). Swift has no comparable tool; the Kotlin results stand for both, as the conformance corpus holds both languages to the same behaviour.

`.github/workflows/mutation.yml` runs it on the 1st of each month over a third of the families in turn (all 21 every three months), four at a time on Linux runners, and on demand for any families (`workflow_dispatch`, input `families`, or `all`). It writes the score and the methods with the most survivors to the run summary and uploads the HTML and XML reports. It never fails on a score. Cost: Linux minutes only; a small family takes 15 to 30 minutes on a hosted runner, a large one (flowchart, sequence, class) can take hours, within the job's 5-hour limit.

First runs, 2026-11-27, on an M5 Pro, before and after the fixtures they led to:

| Family | Mutants | Score before | Score after the new fixtures | Run time (8 threads) |
|---|---|---|---|---|
| pie | 1,320 | 59% (783 killed) | 65% (857) | 6 to 11 minutes |
| timeline | 808 | 74% (599) | 75% (606) | 3 to 5 minutes |
| gantt | 3,649 | 60% (2,199) | 62% (2,280) | 20 to 41 minutes |

"Killed" counts timeouts (a mutant that loops). The survivors fall into a few kinds:

- **Code no fixture reached**: the useful ones. Each became fixtures (table above): pie number forms Mermaid's `NUMBER_PIE` turns away, attribute quotes, a two-line `accDescr`, theme sizes, size estimates for every legend position, a scene past Mermaid's view box on every side; Gantt's JavaScript `Date` fallback forms and the five-year limit on drawn excluded days, every gantt setting and a directive's nulls; a timeline running down with words wider than its columns. `PieScene.kt` went from 64% to 70%.
- **Boundary and tie mutants** (`<` to `<=`, a `max` that equals its other argument): equivalent wherever the two sides cannot be equal, the most common survivor in the bounding box and column-width code (`PieScene.build`, `TimelineScene.layout`, `GanttLayout.pinned`).
- **Kotlin's compiled `when` over strings** (`GanttConfigSection.read`, 14 survivors): a hash switch followed by `equals`; replacing one `equals` with false leaves another branch that decides the same.
- **Model `equals`, `hashCode` and `toString`** (most of the "no coverage" ones: 36 in `PieModel`, 49 in `TimelineModel`, 63 in `GanttModel`): not behaviour a diagram shows.
- **The Gantt date reader** (`GanttDates.parseLoose`, `jsDateParse`, `parseEs5`, `matchAt`: about 140): a port of V8's `Date.parse` fallback and Moment-style format matching whose rarer branches (two-digit years in odd positions, time zone names, legacy separators) each need a date form of their own. Left for a later round: each needs Mermaid's verdict on a hand-made date, and the reader's main paths are already held by `gantt-dates` and the oracle corpus.

`.github/workflows/mutation.yml` and `./gradlew :merfolk-core:pitest -Ppit.family=<family>` give the current lists; `tools/mutation/pit-summary.py` prints the methods with the most survivors.

### Running only some conformance fixtures

Both runners take name prefixes, separated by commas or semicolons, and run only the fixtures whose names start with one of them. Mutation testing uses it; it is also a quicker loop while working on one family:

```sh
cd kotlin && ./gradlew :merfolk-core:test -Pconformance.only=pie-,mermaid-pie/
MERFOLK_CONFORMANCE_ONLY=pie-,mermaid-pie/ swift test --filter ConformanceTests
```

### Where they run

`.github/workflows/gates.yml`, a workflow of its own beside ci.yml (neither needs the other):

| Job | What | Runs | Cost |
|---|---|---|---|
| `kotlin` | Kotlin performance gate, Android size gate (builds the jar and AARs) | push to main and pull requests that change `kotlin/**`, `swift/Sources/**`, `swift/Bench/**`, `Package.swift`, `conformance/fixtures/mermaid-*/**` (the gate's inputs), `tools/perf/**`, `tools/size/**`, `tools/coverage/**` or the workflow; nightly; on demand | about 5 Linux minutes |
| `swift-perf` | Swift performance gate, `swift:6.3.3-noble` container | the same | about 4 Linux minutes (release build of MerfolkCore and the bench: 2.5 minutes on 4 cores here) |
| `coverage-kotlin` | Kover reports and table | nightly (07:41 UTC), on demand | about 8 Linux minutes (the whole Kotlin test suite again) |
| `apple` | Swift coverage (`swift test --enable-code-coverage`, the UIKit tests on a simulator), iOS size gate (its own Release build for devices) | nightly, on demand | about 10 to 15 macOS minutes (4.5 on an M5 Pro: tests with coverage 65 s, simulator tests 70 s, the device build and probes 90 s) |
| `mutation.yml` | PIT, a third of the families | the 1st of each month, on demand | a few hours of Linux minutes a month |

So a change costs about 9 Linux minutes and no macOS minutes, the two jobs side by side (about 5 minutes of wall time); a night about 17 Linux and 10 to 15 macOS minutes.

With the stage-aware ci.yml (`tools/ci/stages.yml`), the same split maps onto its flags: `kotlin` is what `core_kotlin` or `android` gates, `swift-perf` what `core_swift` gates, and the nightly jobs are the nightly run's. The path filters above are this workflow's own, so it needs nothing from the stage map; if the two are merged, `tools/size/ios-size.sh --check --products <Release-iphoneos dir>` can also run after ci.yml's iOS job's release build, if that build is for `generic/platform=iOS` with `CLANG_COVERAGE_MAPPING=NO`, which makes the iOS size gate per change for about 10 seconds.
