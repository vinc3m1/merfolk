# Render limits: bound the work, not the clock

- **Date**: 2026-12-01T01:24-08:00
- **Status**: Accepted (2026-12-01T02:35-08:00): the owner chose the recommendation. The work budget alone decides whether a diagram fails, and the clock only reports ("still drawing" after a second, a 30-second backstop for missed work). The budget is sized for an A53-class Android phone at API 24 and an iPhone 8 on iOS 16. Optional layout work stops early and still draws. Budget failures are cached, a stream stops retrying over-budget prefixes, and `validate` reports the work used. Questions 2, 3, 8 and 9 below are settled on their recommendations. The views keep the 2-second deadline until the budget's charges and size have landed (question 9's order).
- **Builds on**: [the views' render loop](2026-11-27-view-render-loop.md) (section "Deadline and work budget"), [validation](2026-11-29-validation.md) (`validate` uses the budget where the views use the deadline), [the native architecture](2026-11-16-native-architecture.md) (section 10, limits and safety), [the 2026-11-27 design review](../research/2026-11-27-fable-design-review.md) (findings 1 and 2, why the deadline and the budget were added)
- **Evidence**: the measurements below, made with the probe in `tools/perf/budget/` (committed with this document); an audit of the Kotlin core for loops the budget does not see (its 40 inputs are `tools/perf/budget/uncharged/`); public CPU benchmarks and how other systems bound work (cited inline)
- **Prompted by**: commit 573862c10, where a small flowchart that renders in about 160 ms cold took 3.1 seconds on a loaded test runner and failed with `MF3012`

## In brief

A render is bounded twice today: by a work budget counted in units (deterministic, the same in Kotlin and Swift) and by a 2-second deadline counted in wall-clock time (the device's speed and load). Measured on every conformance fixture and on every hostile input we know:

- **The units are the same everywhere.** Kotlin on the JVM and on Android's runtime, Swift on macOS and in the iOS Simulator charge the same units, make the same checks and measure the same text, on every stage of every input (18,740 stages of 6,258 inputs), and on the 31 audit inputs both languages finished. A verdict made from units is the same on a server and on a phone.
- **The clock is not.** On a loaded machine a stage's wall time was a median 8 and up to 70 times its CPU time; interpreted code on Android's runtime took a median 70 (25 to 470) times as long as compiled code; a low-end Android phone is 20 to 30 times slower than the machine these numbers come from (public benchmarks). The largest real diagram renders in 4 ms here; on a low-end phone running merfolk's code before it is compiled it could take 2 to 3.5 seconds (an estimate), so today's deadline can fail it.
- **The units do not yet track time.** One unit costs from 0.1 nanoseconds (Pele's crossing counts) to milliseconds (a whole parse charged as one statement), and the audit found inputs within every documented limit that take 2 to 14 seconds of CPU time on the JVM here (up to 55 s in Swift, and seven over 150 s) while charging 4 to 164 units, almost none of them at a check (22 of its 40 inputs take over a second; one takes 18 s for 819,412 units, measuring 822 million characters for them; two run out of a 2 GB heap): neither the budget nor the deadline can stop them. A valid 480-edge flowchart hits the budget in 9 ms and fails, on every device.

**Recommendation**: make the work budget the only limit that decides whether a diagram fails, and make it trustworthy first: charge every loop in proportion to its time (and measured text by its length), check often, let optional layout work (crossing minimisation) stop early instead of failing, and size the budget from the slowest device merfolk supports. The wall clock becomes two things that never decide a verdict: a second after a render is asked for, the placeholder says the diagram is still drawing, and after 30 seconds of the render thread's CPU time a backstop stops work the budget missed, with its own diagnostic, never cached, tried again later, and reported as a bug. Tests then check units, which are exact, and a coverage gate checks that time per unit stays within a factor across the corpus, so new uncharged work fails CI instead of failing a phone.

## The problem

The deadline counts the wall-clock time a render's own work takes (the parse, then measure, layout and scene, each on its thread or lane; waiting for a lane does not count). Wall-clock time depends on everything about the device: its CPU, its thermal state, whether the code is compiled yet, and what else runs. On the test runner of commit 573862c10, `check` ran beside lint, Dokka and other Robolectric tests on 4 virtual CPUs, and a flowchart whose render takes 3 ms warm took 3.1 s; the row showed `MF3012` until it was attached again. The fix gave that test a 60-second deadline, as `HeadlessRenderTest` already had. A phone can be in the same state: an A53-class phone at API 24, a busy app, a hot device, merfolk's code not compiled yet. The user sees an error for a valid diagram, and not reproducibly. And `validate`, which a server uses to predict what the phone will do, cannot see the deadline, so its verdict and the phone's can differ.

## What the bound is for

| # | Need | Met today? |
|---|---|---|
| 1 | A hostile or huge input stops in bounded time and battery, and frees its render slot (the iOS render pool has two lanes; Android renders on `Dispatchers.Default`) | Partly. The budget and the deadline are both read only at the core's checks. Where a loop runs without one, neither can stop it: the audit found inputs that take 2 to 14 s of CPU time on this machine with almost no check (table "Work the budget does not see"), which on a low-end phone is minutes. |
| 2 | A valid diagram within the documented limits never fails because of the device's speed or load | No. The deadline is wall time: load alone multiplied a stage's wall time by a median 8 and up to 70 here, the interpreter by 25 to 470. |
| 3 | The verdict is deterministic: the same source fails or draws everywhere, so `validate` on a server predicts the phone | For the budget, yes (identical units, measured). For the deadline, no. Also: a few scene stages branch on measured widths, so the phone's measurer may charge a little differently from `validate`'s test measurer (not measured yet; test plan item 8). |
| 4 | The user never waits forever on a placeholder | Only where checks are frequent (as need 1). |
| 5 | Streaming re-renders, one per completed statement, do not multiply the cost | Mostly. One render is in flight per view and the text between is skipped, so a stream keeps at most one core busy while it streams. But each render re-parses the whole prefix and has a fresh budget and deadline, so a stream of a heavy diagram burns a core for the whole stream, and a stream whose prefixes are over the budget keeps trying each new statement. |
| 6 | A stop is prompt: once a limit is passed, work ends within a short time | Only where checks are frequent. The longest stretch without a check in a legitimate fixture is 14 to 43 ms (a Gantt chart's schedule, depending on the target); in hostile inputs, seconds. |
| 7 | A failure caused by the device is tried again; a failure caused by the source is not redone | Yes for the deadline (tried again on reattach or restart) and the budget (not retried). But a budget failure is not cached, so every new view of the same source (a list row scrolled back) spends the whole budget again. |
| 8 | Enforcement is cheap | Yes: a check reads the wall clock (9 to 34 ns) and, in Swift, takes two locks; a render makes up to about 15,000 checks a stage. |
| 9 | Hosts can choose: `MermaidConfiguration.workBudget` (null or nil for none), cancellation | Yes. |
| 10 | Tests do not depend on the speed of the machine they run on | No: the worst-case timing tests bound CPU time (scaled by a calibration workload), and every view test that renders a real diagram runs under the real 2-second deadline. |
| 11 | What the user and the host see says what happened: "too complex" is the source's fault, "took too long here" is the device's | Partly: `MF3004` and `MF3012` are different codes, but `MF3012` blames the deadline for what is mostly load, and `MF3004`'s message counts units a user cannot act on. |

## How it was measured

The probe (`tools/perf/budget/`) runs each input's three stages as the performance gate does: the lenient parse, the scene as authored, and the adaptive scene at a 390-point phone width, each with its own `Control` at the views' budget and the test measurer. For every stage it records:

- the units charged, the number of checks (each check is where a view reads its deadline), and the text measured (requests, and UTF-16 units of text in them);
- wall time and the thread's CPU time, the fastest of three runs after a warm-up pass over every input;
- from two instrumented runs (the one with the shorter result is kept, so a garbage collection is not taken for uncharged work): the longest stretch of time between two checks, with the units charged at the checks on either side, and the time after the last check.

The inputs (`tools/perf/budget/inputs.py`) are every `conformance/fixtures/*/*/source.mmd` (6,168: the Mermaid oracle corpora, merfolk's own fixtures, and 31 fuzz regressions, which count as hostile here), the cases of the worst-case timing tests (`AdversarialInputTest` and its Swift twin, the same strings), `validate`'s many-diagnostics cases (33 and 6), 37 shapes at the documented limits (2,000 nodes, 500 edges, nesting 64, 2,000-unit labels, 4,900 sequence messages, Gantt charts that walk excluded days, every family at its node limit), and the 14 generated scale inputs of the performance gate. The 40 audit inputs (`tools/perf/budget/uncharged/gen.py`) were run one process each (`each.py`), since some run for seconds and two run out of a 2 GB heap.

| Target | How | Inputs |
|---|---|---|
| JVM | HotSpot 25, one performance core of an M5 Pro, `./gradlew :merfolk-core:bench -Pbench.args="budget …"` | 6,258 |
| Swift, macOS | release build, M5 Pro, `MerfolkBench budget` | 6,258 |
| iOS Simulator | iOS 26.0 (iPhone 16e), the core and the probe compiled `-O` for the simulator, `simctl spawn` (`ios-sim.sh`) | 6,244 (no scale inputs there) |
| Android, API 24 emulator, compiled | `merfolk_hard_api24` (arm64, 4 virtual CPUs on the M5 Pro), the core dexed and run with `app_process` as an app's process runs (interpreter, then JIT), after the warm-up pass (`android.sh … jit`) | 6,258 |
| Android, API 24 emulator, interpreted | `dalvikvm -Xint`: every method interpreted, the worst a first render can be before merfolk's code is compiled (`android.sh … interpret`) | 707 (every 10th fixture, all hostile and scale inputs) |
| Slow-core stand-ins | the JVM, and the API 24 emulator's process, at background priority (`taskpolicy -b`), which macOS keeps on the efficiency cores at a low clock | 707 |
| Loaded machine | the JVM at background priority beside 16 busy loops at normal priority (the reproduction in commit 573862c10) | 214 (every 50th fixture, all hostile) |

The runs on the performance cores were made at a load average of about 8 from other work; the later ones (the efficiency-core runs and the audit inputs) at load averages of 300 to 950, so their wall times carry that load and their CPU times are the better guide.

No physical phone was used. A low-end phone is estimated from the emulator by the ratio of single-core benchmark scores (Geekbench 6 single core, all from public listings): the M5 Pro scores about 4,300 ([Notebookcheck](https://www.notebookcheck.net/Apple-M5-Pro-18-Core-Processor-Benchmarks-and-Specs.1242671.0.html)); Cortex-A53-class phones that run API 24 to today's cheapest (Helio A22 189, Snapdragon 450 166, Snapdragon 425 144, Unisoc SC9863A 196) are **20 to 30 times slower**; the Unisoc T606, Helio G85 and Pixel 3a class about **11 times**; the A11 of the iPhone 8 and X, the oldest iPhones on iOS 16, about **3.9 times** (1,100) and the A12 about 3.2 times. Sustained load costs phones 10 to 30% more ([Notebookcheck](https://www.notebookcheck.net/Top-smartphone-throttles-to-70-performance-in-test-and-it-seems-to-make-absolutely-no-difference.1240291.0.html), [Beebom](https://gadgets.beebom.com/guides/mediatek-dimensity-6300-benchmark-specs)). These are estimates; the emulator runs on the M5 Pro's cores, so it shows what Android's runtime costs, not what a phone's CPU costs.

## Results

### Kotlin and Swift charge the same units

`report.py --parity` over every pair of runs: on all 18,740 stages (6,258 inputs, up to three stages each), the units, the number of checks, the measure requests, the measured text and the stop reason are identical in Kotlin on the JVM, Kotlin on Android's runtime (compiled and interpreted), Swift on macOS and Swift in the iOS Simulator. The same holds for the 31 of the 40 audit inputs that both languages finished (Kotlin on the JVM, Swift on macOS). The line-by-line port makes the units a portable, deterministic measure; the performance gate already checks this for 4,945 inputs (`tools/perf/work-units.tsv`), and the test plan below extends it to all of them.

### How much a legitimate diagram uses

| | Units (parse + scene + adaptive scene) | One view render (parse + adaptive scene) | Share of the 50,000,000 budget |
|---|---:|---:|---:|
| Largest legitimate input: `mermaid-flowchart/platform-knsv-4442-005` (4,134 source units) | 716,097 | 575,140 | 1.15% (87 times headroom) |
| Next: two Mermaid layout tests and a dagre test | 481,785 to 537,652 | | about 1% |
| Generated `scale/flowchart-160` (160 nodes, 213 edges) | 472,445 | | about 0.8% |
| Valid inputs at the documented limits (hostile set): 490 edges between 40 subgraphs; 250 ranks with long edges over them; 480 edges between three ranks of 16 | 16.7 M; 43.2 M; 79.3 M (stopped) | | 33%; 86%; **over: `MF3004`** |

Almost all units of large diagrams are Pele's: the crossing counts are charged the square of each rank pair's segment count. The third shape at the limits, 48 nodes and 480 edges, is a valid diagram that Mermaid draws; merfolk stops it at the budget after 9 ms on the JVM (its parse and adaptive scene), on every device, and shows `MF3004`.

### Time per unit

Stages of at least 1 ms, fastest of three runs:

| Target | ns per unit: lowest / median / highest | Pele (`long edges over a 250-rank chain`, 43.2 M units) | Largest legitimate (716,097 units) | Slowest legitimate: `gantt-dates/excludes-many-long-tasks` (1,369 units) |
|---|---|---:|---:|---:|
| JVM | 0.1 / 334 / 2,148,917 | 31 ms (0.7 ns/unit) | 5.6 ms (7.8 ns/unit) | 26 ms (19,000 ns/unit) |
| Swift, macOS | 0.2 / 958 / 2,403,333 | 57 ms (1.3) | 5.3 ms (7.4) | 38 ms (28,000) |
| iOS Simulator | 0.2 / 1,305 / 3,109,792 | 56 ms (1.3) | 5.9 ms (8.3) | 39 ms (29,000) |
| Android API 24 emulator, compiled | 0.3 / 931 / 2,868,375 | 59 ms (1.4) | 5.0 ms (7.0) | 87 ms (64,000) |
| Android API 24 emulator, interpreted | 36 / 61,863 / 299,783,625 | 4,348 ms (101) | 140 ms (196) | not in the subset |
| JVM, efficiency cores | 0.3 / 1,340 / 11,532,833 | 117 ms (2.7) | 34 ms (48) | not in the subset |
| API 24 emulator, efficiency cores (load 300 to 900) | 1.6 / 19,269 / 24,278,900 | 539 ms (12.5) | 443 ms (619) | not in the subset |

One unit costs anything from a tenth of a nanosecond to milliseconds: seven orders of magnitude on every target. The lowest are Pele's crossing counts. The highest are stages that charge almost nothing for real work: an XY chart's parse charges 1 unit for 2 to 3 ms of data arrays; a state description or requirement text of 48,000 characters is one statement; a Gantt chart's scene charges one unit per task while its schedule, date walks, axis ticks and text are uncharged (the slowest legitimate fixture spends 64 µs per unit on the emulator). Between platforms the ratios are steadier (`report.py --ratio`, the same stages, those of at least 1 ms): Swift on macOS takes a median 1.9 times the JVM's time (0.6 to 9.2; its sequence parses are the slowest), the iOS Simulator 1.24 times Swift on macOS (0.9 to 4.6), Android's runtime compiled 2.4 times the JVM's (0.5 to 5), and interpreted a median 70 times compiled (25 to 470).

Reference inputs on every target (wall ms for the three stages; the units are the same everywhere):

| Input (units) | JVM | Swift macOS | iOS Sim | API 24 compiled | JVM efficiency cores | API 24 efficiency cores | API 24 interpreted |
|---|---:|---:|---:|---:|---:|---:|---:|
| largest legitimate (716,097) | 5.6 | 5.3 | 5.9 | 5.0 | 34 | 443 | 140 |
| Gantt, 1,500 chained four-year tasks without weekends (13,519) | 46 | 71 | 80 | 139 | 121 | 827 | 6,353 |
| sequence, 4,900 nested activations (34,310) | 15 | 81 | 89 | 39 | 47 | 338 | 5,743 |
| 250 ranks with long edges (43,188,957) | 31 | 57 | 56 | 59 | 117 | 539 | 4,348 |
| 480 edges between three ranks (79,298,544, stopped at the budget) | 13 | 19 | 21 | 30 | 30 | 154 | 3,251 |
| packet, 2,000 fields (12,010) | 5.8 | 8.0 | 9.9 | 14 | 34 | 56 | 5,613 |

**Estimates for slow devices.** One view render is the parse and one scene (the adaptive one here). Multiplying the API 24 emulator's times by 20 to 30 for an A53-class phone, and the iOS Simulator's by 3.9 for an iPhone 8:

| One view render (parse + adaptive scene) | JVM | API 24 emulator, compiled / interpreted | iOS Simulator | A53-class phone, compiled (est.) | A53-class phone, interpreted (est.) | iPhone 8 (est.) |
|---|---:|---:|---:|---:|---:|---:|
| Largest legitimate diagram (575,140 units) | 4.3 ms | 4.1 / 114 ms | 4.7 ms | 0.08 to 0.12 s | 2.3 to 3.4 s | 18 ms |
| Slowest legitimate fixture, a Gantt chart with excluded days (1,068 units) | 13 ms | 47 ms / not in the subset | 20 ms | 0.9 to 1.4 s | several seconds | 80 ms |
| A render that reaches the 50 M budget on Pele's units (the 480-edge diagram) | 9.1 ms | 21.5 / 2,536 ms | 15 ms | 0.4 to 0.65 s | 50 to 75 s | 60 ms |

The interpreted column is a worst case: Android interprets an app's code until it is compiled (a Baseline Profile compiles merfolk's at install, from Play or after `ProfileInstaller` runs), and the JIT compiles a hot loop part way through a long render, so a real first render falls between the two columns. The performance research (2026-11-22) measured a small diagram's first render on the API 24 emulator at 44.7 ms interpreted against 18.9 ms with the profile compiled.

### Work the budget does not see

The audit read every family's parser, layout and scene for loops whose cost is not charged in proportion, and wrote an input for each (`tools/perf/budget/uncharged/`). Its 40 inputs, each run in a process of its own: the CPU time of one cold run (no warm-up, as a first render), on this machine while it ran at a load average of 300 to 900 from other work, so the times are rough; the units are exact and the same in both languages wherever both finished. "Over 150 s": the two runs (one instrumented, one timed) did not finish within the 300-second limit. "Out of memory": the JVM's 2 GB heap; Swift has no such cap and finished.

| Input | What it drives | Units (all stages) | JVM, CPU time | Swift, CPU time | Text measured (UTF-16 units) |
|---|---|---:|---:|---:|---:|
| `packet-resplit-long-label` | packet, adaptive: millions of re-split pieces, each measuring the field's whole label for 1 unit (821 M units of text) (`PacketScene`) | 819,412 | 17.79 s | 11.35 s | 821,747,633 |
| `kanban-ticket-dollar-expand` | kanban: each `$` in a ticket template re-inserts the URL prefix, so the link grows quadratically (`KanbanModel`) | 164 | 13.90 s | 19.11 s | 45,684 |
| `gantt-axis-format-expansion` | Gantt: up to 20,000 axis ticks, each formatted with a long `axisFormat`, measured and drawn, uncharged | 32 | 13.75 s | over 150 s | 40,000,005 |
| `source-style-colons-pie-title` | a pie title `style classDef:::…;`: from every `:` a scan to the line's last `;`, before parsing, in every family (`MermaidSource.matchEnd`) | 14 | 9.03 s | 3.86 s | 4,010 |
| `source-style-colons-no-hash` | the same scan on a flowchart `style` line | 16,658 | 8.82 s | 3.72 s | 2 |
| `requirement-class-scan` | requirement `class` statements scanning ids × classes (`RequirementParser`) | 16 | 5.64 s | over 150 s | 24 |
| `gantt-includes-walk-bracket-format` | Gantt: the same through `includes` (`GanttLayout.excludeRanges`, up to 2,200 days) | 28 | 5.47 s | over 150 s | 405 |
| `flowchart-click-repeated-ids-long-link` | flowchart `click` naming one id thousands of times with a long link: the link is sanitised (up to 33 decode rounds) once per id (`FlowParser`, `LinkUrl`) | 21 | 5.21 s | 6.85 s | 2 |
| `gantt-word-token-long-digits` | Gantt: a digit run scanned from every offset, and the tolerant schedule re-parses every task in 11 passes | 24 | 5.19 s | 6.89 s | 5 |
| `journey-legend-charbreak` | journey legend broken character by character, measuring each prefix (`JourneyScene`) | 99,928 | 4.85 s | 15.92 s | 195,649,987 |
| `gantt-excludes-walk-bracket-format` | Gantt: a quadratic date format run once per excluded day walked (`GanttDates.format`, `GanttSchedule.checkTaskDates`) | 28 | 4.58 s | 17.53 s | 755 |
| `er-class-ids-x-names` | ER `class` ids × names (`ErParser`, `SceneEr`) | 14 | 4.15 s | 42.33 s | 2 |
| `class-cssclass-concat` | class diagram `cssClass` concatenating per id (`ClassParser`) | 15 | 3.91 s | 5.85 s | 2 |
| `kanban-ticket-sanitize-per-card` | kanban: the ticket link sanitised again for every card | 7,932 | 3.74 s | 4.16 s | 7,928 |
| `state-style-ids-x-styles` | state `style` naming ids × style items in one statement (`StateParser`) | 4 | 3.27 s | 55.36 s | 0 |
| `gantt-axis-20000-long-ticks` | Gantt: 20,002 axis ticks of long text, measured (38.7 M units of text) and drawn, uncharged | 32 | 3.23 s | 6.35 s | 77,329,649 |
| `flowchart-classdef-repeated-ids` | flowchart `classDef a,a,…` × thousands of declarations: ids × declarations kept and resolved (`FlowParser`, `ElementStyles`) | 36,020 | 3.14 s | over 150 s | 2 |
| `state-lexer-state-rescan` | state lexer rescanning a line from each position (`StateLexer`) | 12,402 | 2.88 s | over 150 s | 0 |
| `gantt-week-tick-interval-walk` | Gantt (5 lines): week ticks found by walking one week per step, up to 100,000 steps a tick | 28 | 2.50 s | 4.98 s | 2,845 |
| `gantt-dateformat-unclosed-brackets` | Gantt `dateFormat [[[…`: a scan to `]` from every `[`, at every date parse (`GanttDates.compile`) | 24 | 2.26 s | 2.31 s | 145 |
| `class-classdef-scan` | class diagram `classDef` scanning (`ClassParser`) | 28,005 | 1.84 s | over 150 s | 7,780 |
| `state-class-join` | state `class` joining class lists per id (`StateParser`) | 12,015 | 1.82 s | over 150 s | 2 |
| `config-theme-variable-probes` | front matter `themeVariables` list items: one whole theme derivation each (`ThemeResolver`) | 13 | 0.37 s | 1.41 s | 10 |
| `sequence-participant-lookup` | sequence: participants looked up by scanning | 32,916 | 0.18 s | 2.82 s | 23,928 |
| `packet-resplit-newline-label-oom` | packet: the same, with a line break in the label | 49,176 | out of memory | 1.45 s | 49,275,822 |
| `packet-resplit-full-oom` | packet, 88 characters: the same re-split | 16,388,012 | out of memory | 14.36 s | 64,454,344 |

Under a second in both languages, though still far more time than their units: `sankey-prefix-suffix-per-node`, `architecture-group-slide`, `gitgraph-lexer-unclosed-string`, `config-yaml-flow-map-keys`, `gantt-click-callback-repeated-ids`, `state-descriptions-copy`, `radar-named-entry-indexof`, `radar-spoken-axis-label`, `mindmap-spaceline-hascomment`, `xychart-spoken-category`, `sequence-transcript-block-scan`, `flowchart-reportbreaks-one-letter-words`, `quadrant-classdef-indexof`, `sequence-activation-settle`. Swift is much slower than the JVM on some (`state-style-ids-x-styles` 55 s against 3.3 s, `er-class-ids-x-names` 42 s against 4.2 s, and seven that did not finish), where its string handling or copying differs; the units do not see that either.

Patterns: one statement whose items expand (repeated ids, list items, `$` expansions), scans to a closing character that never comes (quadratic in the length of a line, before the label cut), measuring charged per request rather than per character, and a family's own internal limits (Gantt's 400,000,000 "steps" and 400,000 walked days) that are never charged to the `Control`. Every one of these is a bug to fix on its own (each a fuzz regression fixture, as for the design review's findings); together they show that today the budget is not a bound on time.

**Fixed on 2026-12-01** (the same inputs, one process each, CPU time of one cold run on this machine at a load average of about 100; the units after include measured text's charge, above, and are the same in both languages; each input is now a worst-case test bounded in units and CPU time, and a `regression` row of `tools/perf/work-units.tsv`):

| Input | Units before → after | JVM before → after | Swift before → after | The fix |
|---|---:|---:|---:|---|
| `packet-resplit-long-label` | 819,412 → 52,116 | 17.2 s → 33 ms | 10.5 s → 16 ms | a field's label is measured once for all its pieces, and the pieces' requests are charged; the narrower rows draw at most 20,000 label lines (a piece counts its label's lines; twice Mermaid's row cap, the corpus's largest split draws 15,360), else the narrowest whole fraction within that is drawn, wider than the phone and scaled down, every field kept: 12,800 pieces of 32 bits here, not 409,600 of one |
| `packet-resplit-newline-label-oom` | 49,176 → 18,588 | out of memory → 7 ms | 1.34 s → 0.3 ms | the same: each piece draws the label's 1,001 lines, so 12 pieces of 2,048 bits |
| `packet-resplit-full-oom` | 16,388,012 → 72,016 | out of memory → 36 ms | 15.7 s → 23 ms | the same: 16,000 pieces of 512 bits, not 8,192,000 of one |
| `journey-legend-charbreak` | 99,928 → 5,944 | 4.39 s → 21 ms | 15.0 s → 11 ms | a legend line's end is found by doubling the prefix until it is too wide, then halving the step (about 2 log2 n measurements a line, not n), the same lines since a longer prefix is never narrower |
| `sequence-participant-lookup` | 32,916 → 32,916 | 0.17 s → 0.07 s | 2.54 s → 0.08 s | a scene looks participants up by id, made once (`SequenceIds`), not by a scan per message and note |
| `config-theme-variable-probes` | 13 → 13 | 0.40 s → 0.05 s | 1.45 s → 0.08 s | the names the light derivation reads are derived once (`ThemeDerivation.LIGHT_NAMES`): an override of any other name is never read, so it needs no probe derivation; the config reader finds a theme variable by name in a table, not a scan |
| `flowchart-click-repeated-ids-long-link` | 21 → 12,021 | 5.21 s → 26 ms | 6.40 s → 6 ms | the link is sanitised and the callback arguments split once per statement, not once per id; one unit per id |
| `flowchart-classdef-repeated-ids` | 36,020 → 108,042,020 | 3.14 s → 1.11 s | 39.8 s → 5.6 s | still 36 million declarations, as Mermaid's model has them: the text styles are made once and each id's declarations added in one step, charged per declaration stored (the parse) and resolved (each scene), and a long declaration list reads each distinct declaration once (Swift copied each to arrays five times); a view's render of it (the parse and a scene on one `Control`) now stops at the budget |
| `class-cssclass-concat` | 15 → 36,017,024 | 3.91 s → 35 ms | 5.86 s → 0.49 s | a class's cssClasses appended to in place (in Swift `a = a + b` copied), one unit per UTF-16 unit appended; the scene charges the class text it splits |
| `class-classdef-scan` | 28,005 → 9,555,014 | 1.84 s → 42 ms | over 120 s → 0.19 s | an id's classes are found once per distinct id, not once per repetition (Swift copied each cssClasses to an array for each search), one unit per 16 UTF-16 units searched |
| `state-style-ids-x-styles` | 4 → 49,812 | 3.27 s → 20 ms | 55.7 s → 12 ms | one cleaned style list shared by all the ids, not a copy each |
| `state-lexer-state-rescan` | 12,402 → 24,804 | 2.88 s → 40 ms | over 120 s → 22 ms | rules 37 to 42 and 52 (and 2, to a `"`) keep their scan of a line for the next position on it |
| `state-class-join` | 12,015 → 3,048,023 | 1.82 s → 31 ms | over 120 s → 56 ms | a state's classes joined once, not at every visit; one unit per UTF-16 unit of the class text |
| `state-descriptions-copy` | 48,011 → 84,015 | under 1 s → 110 ms | 0.34 s → 0.10 s | a node keeps its draft and how many descriptions it had, copied once (in Swift the label shared the draft's array, so each append copied it); the spoken label built in place |
| `er-class-ids-x-names` | 14 → 50,008,175 | 4.15 s → 0.11 s | 36.2 s → 0.17 s | ids × names (144 million, Mermaid's model) charged as they are stored, before: the parse stops at the budget |
| `requirement-class-scan` | 16 → 16,020,831 | 5.64 s → 0.26 s | over 120 s → 0.98 s | a node's classes are also a set, and a repeated classDef id finds its nodes once (Swift copied every name to an array to compare it); the names stored charged |
| `quadrant-classdef-indexof` | 2,289 → 2,289 | under 1 s → 20 ms | 96 ms → 12 ms | classDefs found by name in a map, not a scan (Swift copied each name to an array) |
| `source-style-colons-pie-title` | 14 → 514 | 2.39 s → 14 ms | 3.62 s → 2 ms | Mermaid's `style`/`classDef` preprocessing (`MermaidSource.matchEnd`, every family) reads a line once, remembering whether a `:` came since the last white space, not a scan from every `:` |
| `source-style-colons-no-hash` | 16,658 → 16,658 | 8.80 s → 16 ms | 3.68 s → 4 ms | the same |
| `kanban-ticket-dollar-expand` | 164 → 105,864 | 12.0 s → 29 ms | 18.2 s → 6 ms | a ticket link is built only as far as 50,000 UTF-16 units, the default source length limit (Mermaid writes all of it, here 7.2 million), never ending inside a surrogate pair; each ticket's link is made and sanitised once and charged a unit a unit of it |
| `kanban-ticket-sanitize-per-card` | 7,932 → 48,278 | 3.54 s → 46 ms | 3.88 s → 18 ms | the same: 1,980 cards share one link |
| `sankey-prefix-suffix-per-node` | 75,552 → 825,552 | 0.36 s → 0.21 s | 0.48 s → 0.21 s | a node's drawn label reads its `prefix` and `suffix` (white space runs joined once a scene) only until its request would cut it, and a node's and link's accessibility labels are cut as labels are (`CutDisplayText`, `CutText`); what is left is measuring 6 million units of text, now charged |
| `architecture-group-slide` | 28,881 → 197,865 | 258 ms → 41 ms | 162 ms → 19 ms | a group of more than 64 cells finds where its slide ends in one sorted pass over the spans its path crosses, charged a unit an item, not a check of every item at every jump |
| `gitgraph-lexer-unclosed-string` | 8 → 8 | 184 ms → 24 ms | 358 ms → 5 ms | a string scan that reaches an index another scan with the same quote reached ends as that one did |
| `config-yaml-flow-map-keys` | 13 → 13 | 126 ms → 31 ms | 437 ms → 26 ms | js-yaml's duplicated-key check is a set lookup, not a comparison with every earlier key; with the theme variables' single derivation above |
| `radar-named-entry-indexof` | 12,041 → 25,530 | 95 ms → 51 ms | 30 ms → 14 ms | a curve's entries by axis name are found in one pass, charged a unit an entry and an axis |
| `radar-spoken-axis-label` | 4,051 → 4,551 | 72 ms → 37 ms | 29 ms → 48 ms | a curve's accessibility label, which names every axis, is cut as a label is (2,000 units): the scene keeps 4 million units of it, not 76 million (Swift copied the whole texts faster than it now cuts them) |
| `mindmap-spaceline-hascomment` | 9,098 → 9,098 | 52 ms → 17 ms | 588 ms → 6 ms | a blank line's `%%` and line break are looked for within it, not to the end of the text |
| `xychart-spoken-category` | 7,999 → 8,499 | 45 ms → 32 ms | 499 ms → 59 ms | a datum finds its category's place by index (Swift hashed the 33,500-unit text for every bar), and a bar's and a line's accessibility labels are cut as labels are |
| `sequence-transcript-block-scan` | 10,198 → 10,199 (the transcript) | 614 ms → 24 ms | 319 ms → 11 ms | the transcript (not one of the probe's stages: timed with it as the third) finds a block's element by index at the block's end, not by a search of every element |
| `sequence-activation-settle` | 13,062 → 9,456,262 | 125 ms → 107 ms | 237 ms → 167 ms | ending an early activation still moves every later one, which an exact `starty` needs; each move is now charged, and the width pre-pass no longer settles. The audit's input declared no participants and so opened no activation (it drove only the parse); it does now, and these numbers are for it |

The theme list still charges its parse one unit per statement (13 units for 50 ms on the JVM, now linear): charging the parse per token, recommendation 2, is separate work.

For the parser inputs (the rows from `flowchart-click-repeated-ids-long-link` on), the JVM's before is the audit's above and Swift's before was measured with the rest (over 120 s: neither of its two runs finished in 240 s). The class, state, ER and requirement parsers now charge one unit per token, as the flowchart's did; a statement that stores ids × items charges one unit per item stored and one per UTF-16 unit of class text it appends, before storing them, and the scenes charge the classes and declarations element styles read. Four of the eleven are inherently large: Mermaid's own model holds ids × items, so they are charged in proportion rather than made small (`flowchart-classdef-repeated-ids`, `er-class-ids-x-names`, `requirement-class-scan`, `class-cssclass-concat`). `flowchart-reportbreaks-one-letter-words` is the platform measurers' and unchanged.

Where the probe saw the same thing on its own inputs:

| Input | Stage | Longest stretch without a check | Units charged around it |
|---|---|---:|---:|
| Gantt, 2,000 chained tasks (Swift) | adaptive | 36.7 ms | 3,555 (charged at the start, for the tasks) |
| Gantt, 150 four-year tasks without weekends (Swift) | scene | 20.0 ms | 301 |
| `gantt-dates/excludes-many-long-tasks` (legitimate; API 24 compiled) | adaptive | 41.9 ms | 301 |
| `packet-phone-fit/past-row-cap` (legitimate fixture, JVM) | adaptive | 23.9 ms after the last check (46,081 measure requests in it) | 15,364 |
| journey, one task with 7,000 actors (Swift) | scene | 3.6 ms | 1 |
| timeline, 1,500 events (Swift) | adaptive | 3.3 ms | 0 |

### Text measured

Each measure request is charged one unit, whatever its length (up to 2,000 UTF-16 units after the cut). The probe counts the text: a sequence of 24 messages of 2,000 units measures 143,284 units of text for 52 work units in its adaptive stage (2,755 per unit); a sequence with 800 notes measures 240,895 in 5,238 requests; the packet fixture `past-row-cap` 197,502 in 46,081 requests. The audit's Gantt axis input measures 38.7 million units of text in 20,002 requests, and its packet input 821 million. The core never sees the platform measurer's time (CoreText on iOS, `StaticLayout` on Android), which grows with the text; on a device it is about a millisecond for a small diagram (performance research, 2026-11-22). Measurement must be charged by length.

**Charged by length since 2026-12-01T02:40.** Every request's text now costs one unit per 8 UTF-16 units (as cut to the label limit), charged as the batch reaches the host's measurer, on top of the unit a family charges for the request: `Families.scene` hands every family the host's measurer wrapped in `ChargedMeasurer` (Kotlin and Swift), the one place measured text is charged, and a render that a charge stopped has no scene, whichever check saw it. Why 8: on the JVM the test measurer takes about 21 ns a UTF-16 unit on long unwrapped labels (the audit's packet labels, 821.5 M units of text in 17.2 s of CPU time, everything else in the stage included) and 33 to 63 ns on 2,000-unit labels and messages it wraps (the hostile set's `sequence of 2000-unit wrapped messages` and `24 labels of 2000 units`, whole stages, so upper bounds); 8 units of text then cost 170 to 500 ns, a half to one and a half of the corpus's median unit (334 ns), where 16 would cost one to three. The platform measurers take longer per character than the test measurer, so the smaller divisor errs toward charging measuring too much. Over the performance gate's 4,945 inputs the units grew 1.4% (5,619,732 to 5,698,780); the largest legitimate input from 716,097 to 716,171 (its view render, parse and adaptive scene, 575,187: 87 times headroom in the budget).

### Parsing charged by the text read

**Since 2026-12-01T14:17.** The parsers charged per statement and token, so one statement of thousands of UTF-16 units (a label read as Markdown, a link title, a list, a string never closed, a Gantt date or format) cost a few units: the coverage check measured 300 to 15,000 times the corpus's median time per unit on 40 such parse stages. Now every family's statement loop steps through `ParseContext.step` (the flowchart parser keeps its own `TextCharge`): one unit for the step and, the first time a step reaches a line, the text from where the last charge ended through that line's end, one unit per 8 UTF-16 units, before the line is read; the parse's result charges any text no step reached. A statement of thousands of items also checks inside it: a flowchart node list every 64 tokens (a chain at each link), a radar curve and a sequence `links` or `properties` list every 64 entries. A config's frontmatter and directives are charged by their text the same way and by their items (a JSON value, a YAML line or flow entry, a theme variable kept: a unit each, a check every 64), and the parse's three theme derivations a unit per override and per diagnostic. Where ids × items expand in one statement (ER, requirement and state `class`, state `style`), the statement's items are charged before any is stored, so one past the budget stops before it builds anything, and each id is a check as it stores them.

Why 8: reading a long statement takes 19 to 24 ns a UTF-16 unit on the reference JVM for plain text and Markdown, 58 to 88 ns for lists of numbers (whole parse stages of the hostile set's 20,000- to 50,000-unit statements, so upper bounds), and 26 to 38 and 59 to 255 ns in Swift; the corpus's median unit took about 470 ns on the reference JVM before (CI's run of 2026-12-01) and 190 to 290 ns after, the parse stages being cheaper per unit once charged. Eight units of text then cost a half to one median unit, and at most about three for lists; 16 would double that, and 8 is measured text's divisor. Over the gate's 6,435 render inputs every parse grew by its text over 8 (the largest legitimate render, `gantt-dates/excludes-many-long-tasks`, 311,783 → 312,608 units), the same in Kotlin and Swift; no fixture's output changed. Those 40 parse stages now spend at most 4 times the median per unit in either language, and their longest stretch without a check is under 5 ms.

### The budget bounds memory too

**Since 2026-12-01T15:50.** Work that stores what it is charged for is bounded in memory by the budget as well as in time, and a store grows only as far as the budget allows, checked as it grows: a statement of ids × items is charged before it stores anything, each list it fills is made its final size before the first entry (so it grows in one allocation the charge paid for, not in copies of millions between two checks), and a check comes every 4,096 entries stored (a flowchart `classDef`) or every id (a requirement `class`). `flowchart-classdef-repeated-ids` (36 million declarations of one class) went from 31 to 91 ms (Kotlin) and 63 to 87 ms (Swift) of its parse without a check here, and up to 495 ms on CI's runners, to 1.7 and 3.6 ms (its declarations are also read with a check every 64, as a node list's tokens); `requirement-class-scan` (16 million names on one element) from 7 to 39 ms (Kotlin) here and up to 50 ms on CI's runners to 1.0 and 1.3 ms. Roughly how many bytes a unit can hold, for sizing the budget (test plan item 3): an ids × items store keeps 16 bytes a unit in Swift (one `String` value; the text is shared, so the 36 million declarations peak at 577 MB above an empty run, and the 16 million names at 256 MB) and 4 on the JVM and Android's runtime (one compressed reference; up to 1.5 times that while an `ArrayList` grew, and twice in Swift's doubling, before the lists were sized first). Over a render as a whole, the Swift probe's peak footprint above an empty run's, on hostile inputs at the limits: about 10 bytes a unit (a Sankey diagram's prefixes and suffixes, 300 C4 elements, a flowchart parse of 100,000 units), 50 to 80 (250 ranks of long edges, 2,000 chained Gantt tasks), 170 to 290 (6,000 descriptions of one state, 2,000 packet fields), and 0.9 KB at most (4,900 nested activations, whose scene draws hundreds of bytes for each unit it charges). So 50,000,000 units could hold 800 MB in an ids × items store and more in a scene that size; a budget sized for an A53-class phone's time should be checked against its memory too, at up to about 1 KB a unit.

### Pele's units and optional work

**Weighed by cost since 2026-12-01T05:10.** The units the probe put at 0.1 ns, which this document took for Pele's crossing counts, were mostly the track assignment's test of whether two curves pass too near (`assignTracks`, `near`): it charged 256 units (`SAMPLES` squared) for every pair of pieces it looked at, and compared the curves of about one pair in a hundred. Over the corpus and the hostile set it was 434 million of Pele's 460 million units. Timing each of Pele's charged loops on the JVM (every input of the probe's bundle, its three stages, three rounds after a warm-up; a loop's time over its units):

| Loop (where it charges) | ns per unit before | Weight now, 256ths of a unit | About ns per unit now |
|---|---:|---:|---:|
| near-pair test (`assignTracks`): per pair looked at, then per pair whose curves are compared | 0.02 (256 a pair) | 2 per index of a pair (4 a pair); 640 per comparison | 270 to 320 |
| nodes out of order (`outOfOrder`), per pair of places in a rank | 0.7 | 1 | 190 |
| swaps tried (`transpose`), per unit of the pair's degrees | 2.7 | 2 | 350 |
| pieces that could meet (`nearPairs`) | 3.6 | 3 | 310 |
| crossing count (`count`), per node and segment | 9.2 | 7 | 340 |
| ordering sweep (`sweep`), per node and segment | 9.5 | 7 | 350 |
| tracks laid (`lay`) | 12 (3 to 19) | 9 | 340 |
| coordinate passes (`position`), per node and segment | 18 | 14 | 330 |
| bends snapped (`snap`) | 18.5 | 14 | 340 |
| crossings between routes (`routeCrossings`) | 51 | 40 | 330 |
| ends settled (`settle`) | 63 | 49 | 330 |
| everything else of the layout, at its whole-unit charges (ranking, the layer graph, placing groups) | 324 | 256 (a whole unit, as before) | 324 |

A weighed charge is steps times the weight, in 256ths of a unit, added to a remainder the layout's `Work` carries, and the whole units of it charged to the `Control` (`Weight` and `Work` in `PeleLayout.kt` and `.swift`): integer arithmetic, the same in Kotlin and Swift, so a budget still stops both at the same place, and every charge is still a check. The weights are the JVM's; the targets differ by less than the factor the coverage gate allows. The near-pair test now charges each comparison of two curves before making it, not 256 units a pair in advance.

The probe again, before and after, on the same machine within minutes (JVM, thread CPU time, the fastest of three runs; all 6,264 inputs, so the stages of at least 1 ms):

| | Before | After |
|---|---:|---:|
| ns per unit, all stages of at least 1 ms: lowest / median / highest | 0.2 / 255 / 2,244,000 | 2.8 / 302 / 2,414,000 |
| ns per unit, scenes of the families Pele lays out: 10th percentile / median / 90th | 5.0 / 118 / 510 | 65 / 285 / 500 |
| 480 edges between three ranks, adaptive scene | 59,647,178 units (stopped at the budget), 11.8 ms, 0.2 ns/unit | 45,586 units, 13.4 ms, 295 ns/unit |
| the same, scene as authored | 19,648,962 units, 4.5 ms (0.2) | 15,177 units, 4.9 ms (324) |
| 250 ranks with long edges over them, adaptive | 32,389,276 units, 31 ms (1.0) | 263,192 units, 33 ms (127) |
| 490 edges between 40 subgraphs, adaptive | 13,757,757, 19 ms (1.3) | 130,598, 19 ms (145) |
| fuzz regression `long-links-to-one-node`, adaptive | 8,166,523, 19 ms (2.3) | 229,157, 21 ms (90) |
| largest legitimate (`platform-knsv-4442-005`), adaptive | 573,908, 2.9 ms (5.0) | 15,857, 5.0 ms (312) |
| `scale/flowchart-160`, adaptive | 352,603, 5.4 ms (15) | 44,042, 5.2 ms (117) |

The stages still far under the median are not Pele's (a requirement `classDef` of thousands of ids at 3 ns a unit, out-of-order sequence activations at 9, a Sankey diagram's links at 14). The 480-edge flowchart now draws: a view's render of it (the parse and the adaptive scene on one `Control`) uses 47,990 units of the 50,000,000, the same layout every time and in both cores. Over the performance gate's 4,986 inputs the units fell from 23,853,043 to 19,082,789 (2,107 inputs changed, every one a flowchart, state, class, ER or requirement diagram, or a scale or audit input of those); the largest legitimate view render, `platform-knsv-4442-005`'s, from 575,187 to 17,136, and the most any harvested diagram now uses is a Gantt chart's 20,238 (`spec-ganttdb-021`, its adaptive scene). Kotlin and Swift charge the same units, checks, requests and measured text on all 18,758 stages of the bundle (`report.py --parity`). No fixture's output changes, and the Pele differential is unchanged (below).

**Optional work stops early since 2026-12-01T05:10.** Work a diagram can be drawn without, only less tidily, is optional: Pele's crossing reduction (the sweeps with the count after each, the swaps of neighbours, the second run from the other end, the tie-breaks between equally crossed orders and the mirror image) and the phone-fit planner's layouts after its first (compact spacing, wrapped labels, the flip). Ranking, the first order, positions, routes, the first layout of a planner and the scene are not. Optional work that starts gets a share of what is left of the budget, half of it (`Control.shareEnd`; in a share, half of what is left of that share), and stops at its end, a unit count, so Kotlin and Swift stop at the same place:

- `reduceCrossings` makes each sweep and its count only if their units fit before the share's end, and keeps the best order found by then; swaps are charged a rank at a time and stop after the rank that passes it, and swaps not counted are not kept. With no budget, or a share the work never reaches, it is Pele's code path, step for step.
- The planner opens its refits' share once the first layout is made (`Control.openShare`): a charge past its end returns false without stopping the render, which ends that refit; a refit is not started when the share has less room than the first layout cost; the rungs made by then are chosen from by the ladder's own rules, so the diagram is drawn, at worst as authored.
- A scene drawn after optional work stopped notes it with `MF3013` (`DiagnosticCode.LAYOUT_CUT_SHORT`), information, never an error: the user sees the diagram, and `validate` and a host can see that it was tidied less.

Why half. With a share s of what is left, R, optional work O is cut when O > sR, and the work that must follow it, F, then has (1 − s)R. A render that would fit whole (O + F ≤ R) is cut needlessly only when O > sR, which with half means O > F: only where the optional work is the larger part, where stopping it saves the most. A render that would not fit whole (O + F > R) is saved when its optional work is cut and F ≤ (1 − s)R, which with half needs F ≤ R/2 < O: again only where the optional work is the larger part. A smaller share saves more renders but cuts more that would have fitted; a larger one the reverse. Measured, Pele's crossing reduction is 3.5% of the layout's time over the corpus and 3 to 13% on the hostile set's layered inputs, smaller than what follows it, so at half it is almost never cut, and then only when the budget is all but spent; the planner's refits are up to five more layouts with only the scene after them, and there the share decides. At the views' 50,000,000 units a share is at least 12,500,000 units, far past the 20,238 of the largest harvested diagram and the 353,922 of the largest layered hostile input, so nothing reaches it today; it matters for the smaller budget of test plan item 3 and for hosts that set their own. Two fixtures cut at a set budget (`workBudget` in `fixture.json`): `flowchart-layout/optional-work-share` (two ranks of 60 nodes and 480 edges at 10,000 units: the sweeps stop and the drawing differs from the uncapped one) and `flowchart-phone-fit/refits-share` (a left-to-right flowchart at 350 units: one refit of the four, compact spacing kept). Both cores give the same files.

**Pele differential.** With no budget the ports are Pele's, bit for bit: on 2026-12-01 both were identical to Pele 3a2f075 (`compare.mjs --strict`) on 939 inputs, the synthetic c500, c500b, c500c and random DAGs of 50, 500 and 5,000 nodes, the 15 seeds, the 114 flowcharts of Pele's own documentation, 670 variants and 134 inputs with self-loops (`tools/layout-bakeoff`). Under a budget whose share runs out, a layout differs from Pele's by design: Pele runs its sweeps to their caps.

### What load does to wall time and to CPU time

The JVM at background priority (the efficiency cores), alone and beside 16 busy loops at normal priority:

| Input, stage | CPU time alone | CPU time beside the loops | Wall time alone | Wall time beside the loops |
|---|---:|---:|---:|---:|
| `lr-outlines` (a 1,208-unit flowchart), adaptive | 1.19 ms | 1.17 ms | 1.16 ms | 28.8 ms |
| timeline, 1,500 events, adaptive | 9.5 ms | 14.5 ms | 9.6 ms | 564 ms |
| sequence, 4,900 nested activations, parse | 8.1 ms | 9.4 ms | 16.5 ms | 152 ms |
| All 184 stages of at least 1 ms | | median 1.25 times alone | | **median 8.5, 90th percentile 21, highest 70 times its CPU time** |
| Commit 573862c10's flowchart (Robolectric, from its message) | | | about 163 ms cold | 3,100 ms |

Wall time is the fastest of three runs here; a view gets one run. CPU time moves little with load. It moves with the core: the efficiency cores alone took a median 1.7 and up to 3.4 times the performance cores' CPU time. And it moves with the interpreter (25 to 470 times). Inside an emulator, the guest's CPU time also grows when the host is busy, since the guest does not see the host preempting it: on the loaded host at background priority, the largest legitimate diagram's parse took 31 ms of the guest's CPU time, against 0.7 ms on an idle performance core.

### What reading a clock costs

| Runtime | Wall clock | Thread CPU time | `Control.charge` without a host check |
|---|---:|---:|---:|
| JVM (HotSpot 25, macOS) | 9 to 11 ns (`System.nanoTime`) | 530 ns (`ThreadMXBean`) | 1.5 ns |
| Swift, macOS and iOS Simulator | 8.8 ns (`DispatchTime.now`) | 103 to 104 ns (`clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)`) | 9 to 10 ns (two lock round trips) |
| Swift on Linux (the performance gate's `swift:6.3.3-noble` container, in Docker on the same Mac) | 17.9 ns | 257 ns (`clock_gettime`) | 10.2 ns |
| Android's runtime, API 24 emulator, compiled | 31 to 34 ns | 185 to 203 ns (`Debug.threadCpuTimeNanos`, through reflection) | 2.7 to 2.9 ns |
| Android's runtime, interpreted | 43 ns | 450 to 900 ns | 76 to 77 ns |

A thread's CPU time is a system call on Linux and Android (the vDSO serves only the wall clocks; [Linux](https://github.com/torvalds/linux/blob/master/include/vdso/datapage.h)) and a kernel call on Darwin; `SystemClock.currentThreadTimeMillis()` has millisecond resolution. A stage makes up to about 15,000 checks (the packet fixture), so reading CPU time at every check would cost up to 3 ms (8 on the JVM); read every 64th check it costs nothing measurable. Systems that bound untrusted work do the same: they count deterministically and look at a clock now and then (tree-sitter every 100 operations, QuickJS every 10,000 checks; JavaScriptCore's watchdog measures thread CPU time when a wall-clock timer fires) ([tree-sitter](https://github.com/tree-sitter/tree-sitter/blob/master/lib/src/parser.c), [QuickJS](https://github.com/bellard/quickjs/blob/master/quickjs.c), [JavaScriptCore](https://github.com/WebKit/WebKit/blob/main/Source/JavaScriptCore/runtime/Watchdog.cpp)).

## How others bound work

| System | Bound | Deterministic | When it is hit |
|---|---|---|---|
| Mermaid 12.2.0 | `maxTextSize` 50,000 and `maxEdges` 500; no render timeout ([schema](https://github.com/mermaid-js/mermaid/blob/develop/packages/mermaid/src/schemas/config.schema.yaml), [flowDb](https://github.com/mermaid-js/mermaid/blob/develop/packages/mermaid/src/diagrams/flowchart/flowDb.ts)) | yes | an error diagram; past that, the browser's own hang dialog (Chrome: 5 s on Android, 15 s on desktop; Firefox 10 s) |
| Pele, and merfolk's port of it | fixed iteration caps per layout phase (native architecture, section 10); the port also charges the `Control` | yes | the caps make the layout worse; the budget fails it |
| Graphviz dot, dagre, ELK | iteration caps on the optional phases: `nslimit`, `mclimit`, `searchsize`; dagre stops crossing reduction after 4 passes without gain; ELK's `thoroughness` ([Graphviz](https://graphviz.org/docs/attrs/mclimit/), [dagre](https://github.com/dagrejs/dagre/blob/master/lib/order/index.ts)) | yes | a worse layout, never a failure |
| wasmtime | "fuel" (operations, 15 to 40% overhead) or "epochs" (a wall-clock tick, about 10%) ([wasmtime](https://docs.wasmtime.dev/examples-interrupting-wasm.html)) | fuel yes, epochs no | the program traps |
| Ethereum | gas per operation; mispriced operations were a denial-of-service route until repriced ([EIP-150](https://eips.ethereum.org/EIPS/eip-150)) | yes | the transaction reverts |
| SQLite | a progress callback every N virtual-machine instructions ([SQLite](https://www.sqlite.org/c3ref/progress_handler.html)) | the counting is | the host's callback decides |
| RE2, Rust's regex | linear-time matching plus memory caps ([RE2](https://github.com/google/re2/blob/main/re2/re2.h)) | yes | compile fails or falls back |
| .NET regex | a match timeout, infinite by default ([.NET](https://learn.microsoft.com/en-us/dotnet/api/system.text.regularexpressions.regex.matchtimeout)) | no | an exception |
| Android, iOS | the main thread: an ANR after 5 s of blocked input; iOS's watchdog ([Android](https://developer.android.com/topic/performance/vitals/anr), [Apple](https://developer.apple.com/documentation/xcode/addressing-watchdog-terminations)) | no | the app is killed |

Two lessons. Bounds that decide an outcome are counted, not timed; clocks are backstops. And layout engines bound their optional phases with caps that make the layout worse rather than fail it; Ethereum's repricing is the cautionary tale for a count whose weights do not match the cost.

## The options

| | (A) Budget only | (B) Budget decides, long backstop | (C) Thread CPU time for the deadline | (D) Soft deadline, then budget | (E) Deadline scaled by device speed | (F) B + D + calibrated units (recommended) |
|---|---|---|---|---|---|---|
| 1. Hostile input stops, slot freed | only once every loop is charged and checked; a missed loop or a bug holds a lane forever | yes: the backstop catches what the budget misses, at checks | yes, at checks | yes with a hard stop | yes, at checks | yes |
| 2. Valid diagram never fails for speed or load | yes | yes, unless a device is so slow it reaches the backstop (30 s of CPU) | load no longer counts; a slow, hot or interpreting CPU still does (up to 3.4 times on efficiency cores, 25 to 470 interpreted) | yes | no: load and warm-up change between calibration and render | yes |
| 3. Deterministic, `validate` predicts the phone | yes | yes; the backstop is a device event, not a verdict | no | yes | no | yes |
| 4. Never waits forever | not if a loop is uncharged | yes, at most the backstop | yes | yes, with a visible "still drawing" | yes | yes |
| 5. Streaming does not multiply cost | as today | as today | as today | a slow render shows progress instead of an error | as today | plus: stop trying prefixes once one is over the budget |
| 6. Stops promptly | needs frequent checks | needs frequent checks | needs frequent checks | needs frequent checks | needs frequent checks | gap bound in CI |
| 8. Cost | none | a wall or CPU read every N checks | 100 to 530 ns a read; amortise | a timer and a view state | a calibration run at start (battery) | as B and D, plus calibrating the charges |
| 10. Tests need no clock | yes | yes, but for the backstop's own (fake clock) | no | the soft deadline's own (fake clock) | no | yes |
| Failure modes | an uncharged loop or an infinite loop is a stuck lane and a hot phone | a mis-sized backstop; a backstop hit means a bug, so it must be reported | flakes on slow and interpreting devices and in emulators, where the guest's CPU time grows with the host's load | a lane held longer by a slow render | as C, plus wrong calibration | as B |
| Effort | small (remove) | small | small | medium (a state on four views) | medium | medium to large: the charges, then B and D |

**(A) Budget only.** Deterministic and simple, but it trusts every loop to be charged; the audit shows that today they are not, and an unbounded loop with no clock behind it would hold one of iOS's two render lanes until the view goes away (cancellation still works at checks). Not without a backstop.

**(B) Budget decides; a long backstop.** The budget is the verdict (`MF3004`, the same as `validate`). A backstop far past any calibrated render (proposed: 30 s of the render thread's CPU time) catches work the budget misses and reports it with a code of its own ("this diagram took too long to draw on this device"), which is not cached and is tried again on the next attach or restart, as `MF3012` is today. The backstop should never fire on a supported device; when it does, it points at a loop to charge. CPU time, read every 64th check, keeps load out of it (wall time would also work at 30 s; CPU time is chosen so a starved test runner cannot reach it).

**(C) Thread CPU time instead of wall time.** Removes waiting and preemption, which is what failed on the test runner. It does not remove the device's speed: the efficiency cores alone took up to 3.4 times the CPU time, the interpreter 25 to 470 times, and an A53-class phone is 20 to 30 times slower than this machine. A 2-second CPU deadline still fails valid diagrams on slow phones, still is not deterministic, and in an emulator the guest's CPU time includes the host's load. Useful as the backstop's clock (B), not as the verdict.

**(D) Soft deadline, then the budget.** A second after the render is asked for, the placeholder says "still drawing" (and a screen reader hears it) instead of failing; the render goes on within the budget. The user sees progress, never an error caused by speed. Needs a hard stop behind it (the budget, and B's backstop), and a host-visible state (an additive property on the placeholder state, not a new case of the public state type). A slow render holds its lane longer; on iOS, with two lanes, two such renders delay the rest, which is what the lanes already accept for a render that runs to its deadline.

**(E) A deadline scaled by measured device speed.** A calibration run at start, as the performance gate does on CI machines, cannot see load or thermal state at render time or the difference between interpreted and compiled code (which changes during the first renders), costs battery, and is still not deterministic. Rejected.

**(F) What is better: B and D on calibrated units.** Everything above depends on the budget meaning time. Today it does not (seven orders of magnitude per unit). So: charge in proportion (every loop the audit and the probe found, measured text by length), check at least every few milliseconds of work, give optional layout work a share of the budget that stops it early with the best result so far instead of failing (as dagre, Graphviz and ELK do), and size the budget from the slowest supported device. Then the budget is a real bound on time and battery on every device, and the clock only reports.

## What the user sees, what is cached, streaming, and `validate`

| Event | User sees | Host sees | Cached | Tried again | While streaming |
|---|---|---|---|---|---|
| Render not back 1 s after it was asked for (proposed) | the placeholder, with "Drawing…" and a progress indicator; a screen reader announces it once | the placeholder state, with `isDrawing` (name to choose) | nothing yet | | the last good diagram stays, with the same indicator |
| Over the work budget (`MF3004`) | the failure view: "This diagram is too complex to draw" (the message names the budget for developers) | `Failed` with `MF3004` | **yes (proposed)**: a negative entry keyed as the scene is, plus the budget, so a list row scrolled back does not spend the budget again | no: the same source stops again | errors wait for `isComplete`; the last good diagram stays; once a prefix is over the budget, the view stops trying new prefixes until the text is complete or has grown by half (proposed) |
| Backstop (proposed new code, after 30 s of CPU) | the failure view: "This diagram took too long to draw" | `Failed` with the new code; a debug log names the source's hash, as a bug report | no | on the next attach or restart, as `MF3012` today | the last good diagram stays |
| Cancelled (`MF3005`) | nothing changes | | no | when needed | |

`validate` then says what the phone will do, without the caveat it has today ("a diagram that draws here could still run out of time on a slow phone"): its budget is the phone's. It should also report the units the render used and the share of the budget (an additive `workUsed` on `Validation`, and a warning past a quarter of the budget), so a server can tell a model to simplify before the phone has to. One difference remains: the phone measures with its fonts. Where a scene's work depends on measured widths (the planner's second round of re-wraps, packet re-splits), the phone's units can differ from the test measurer's; the test plan measures how much, and the headroom must cover it.

## Recommendation

1. **The work budget is the only limit that fails a diagram.** Remove the 2-second failure (`MF3012`).
2. **Make units track time before relying on them**, in this order:
   - fix the loops the audit found as bugs (each a fuzz regression fixture and a near-linear rewrite, as the design review's were), and charge Gantt's schedule, walks and axis to the `Control` instead of its own counters;
   - charge every measure request by its text (for example 1 unit plus 1 per 16 UTF-16 units), so platform measuring is paid for (done 2026-12-01: 1 per 8, section "Text measured");
   - charge parsing per token, not per statement, in the families that charge per statement (done 2026-12-01: by the text read, one unit per 8 UTF-16 units, in every family, section "Parsing charged by the text read");
   - re-weight Pele's crossing counts to their cost and give the optional phases (ordering sweeps, the planner's refits) a share of the budget after which they stop early with the best layout so far; the 480-edge diagram then draws (done 2026-12-01: every loop of Pele's weighed by its time, crossing reduction and the planner's refits optional with half of what is left, section "Pele's units and optional work");
   - check at least every few milliseconds of work (the coverage gate's gap bound).
3. **Size the budget from the slowest supported device.** Proposed device floor: an A53-class Android phone at API 24 with merfolk's code compiled, and an iPhone 8 on iOS 16. After calibration, set the budget so that it takes about 5 seconds there (about 0.2 s on this machine), and require that the largest legitimate diagram use at most a twentieth of it. Until the calibration lands, keep 50,000,000.
4. **The clock only reports.** One second after a view asked for a render that has not come back (wall time, waits for a lane included, since this is what the user waits through), the placeholder shows that it is still drawing. After 30 seconds of the render thread's CPU time, read every 64th check, a backstop stops it with a new code of its own, never cached, tried again on attach or restart, and logged as a bug. The backstop holds even when the host sets no budget (`workBudget` null or nil), so no setting lets a render hold a lane for ever.
5. **Cache budget failures** like scenes, and stop re-rendering a stream's prefixes once one is over the budget.
6. **`validate` reports units** and drops the caveat about slow phones.

This meets needs 1 to 11: the budget bounds time and battery on every supported device once the coverage gate holds, the verdict is the same on a server and a phone, the user sees progress instead of an error, and no test depends on the speed of the machine but the backstop's and the soft deadline's own, which use a test clock as `RenderPipelineTest` already does.

## Test plan

What to add (both cores unless named):

1. **Budget coverage gate** (in the performance gate, Linux, both languages, every change to the core): the probe over every conformance fixture, the hostile set and the audit inputs once fixed. Each stage of at least 1 ms must spend at most K times the corpus's median time per unit (K = 20 to start), and the longest stretch between checks must be at most G (a few milliseconds), both measured in thread CPU time and divided by the gate's calibration workload, so a machine's speed and load cancel out. Today it fails on the inputs in the tables above; that is its purpose. New uncharged work then fails CI, with the stage and input named.
2. **Units are the same in both languages for every input**: extend `tools/perf/work-units.tsv` (today the 4,945 Mermaid corpus and scale inputs) to every conformance fixture and the hostile set, with the checks, measure requests and measured text beside the units. Today: identical on all 6,258 inputs.
3. **Headroom**: the largest legitimate render (corpus and scale inputs) uses at most a twentieth of the budget; replace `RenderPipelineTest`'s `WORK_BUDGET >= 50 * 573_861` with this, computed from the corpus.
4. **Hostile inputs stop within the budget**: every hostile input either draws or stops with `MF3004`, and its units times the slowest target's measured time per unit is within the floor's time; a nightly instrumented run on an API 24 emulator reports the times (and fails only past the backstop).
5. **The budget's charges**: a measure request costs more for longer text; parse units grow with tokens; the optional phases stop at their share and still draw.
6. **The clocks' own tests**, with test clocks as today: the soft deadline shows the drawing state and keeps the last good diagram; the backstop stops, is not cached, and is tried again on attach.
7. **`validate` agrees with the views**: for every fixture, the verdict and `MF3004` of `validate` equal the view's with the test measurer (the views and `validate` already share the draw rule).
8. **Platform measurers' units**: the corpus through `CoreTextMeasurer` on the iOS Simulator and `StaticLayoutTextMeasurer` on an emulator, against the test measurer's units: the ratio, which the headroom must cover.

What checks the wrong thing today, and what it should become:

| Test | Checks | Problem | Becomes |
|---|---|---|---|
| `AdversarialInputTest.adversarialInputsStayFast`, `AdversarialInputTests` (Swift) | CPU time under per-case bounds scaled by a calibration workload | depends on the machine: Swift cases take 2 to 3.5 times longer beside the suite; the macOS runner with coverage took 2,028 ms on a 2,000 ms bound | a bound on each case's units (exact, deterministic), with the coverage gate (item 1) checking that the units track time |
| `theLexerStaysNearLinearOnTextPastTheLimit`, `validateStaysFastOnThousandsOfDiagnostics`, the timing bounds in `FlowParserTest`, `SubgraphParserTest`, `GanttSceneTest`, `StreamingSessionTest`, `MermaidMarkdownTest` and their Swift twins | CPU time | the same | inputs of the coverage gate; for work that is not a render (the lexer alone, `validate`'s text), a count of steps where the code can count them, else a coverage entry of their own |
| Every view test that renders a real diagram under `RenderLimits.DEFAULT` (`MermaidViewContentTest`, `MermaidRenderLoopTest`, `PrefetchTest`, `MermaidDiagramRenderTest`, the Compose tests, `ContentIdentityTests` and the other iOS view tests) | the views' behaviour | each also races the 2-second wall-clock deadline on a loaded runner, as `RowHeightTest` did | unchanged; once the deadline only reports, they cannot fail on it, and `RowHeightTest`'s and `HeadlessRenderTest`'s 60-second overrides go |
| `RenderPipelineTest`: `assertEquals(2_000_000_000L, RenderLimits.DEFAULT.deadlineNanos)` | the constant | | the soft deadline's and the backstop's constants |
| The performance gate's wall-time check | speed regressions, calibrated, 3 times margin | not a limit; fine as it is | unchanged |

The `waitFor` helpers' 10- and 20-second timeouts in the view tests are liveness bounds, not claims about speed, and stay.

## Open questions for the owner

1. **Should a slow device ever fail a valid diagram?** Recommended: no. Only the budget fails a diagram; the clock shows progress and, far past any supported device's time, stops work the budget missed as a bug.
2. **The backstop: how long, and which clock?** Recommended: 30 seconds of the render thread's CPU time, read every 64th check. Wall time at 30 s would also do; CPU time keeps a starved test runner from ever reaching it.
3. **The "still drawing" state: when, and how a host sees it.** Recommended: 1 second after the view asked for the render (wall time, waits included), as an additive property of the placeholder state (`isDrawing` or similar) so hosts that draw their own placeholder can show it, with a screen-reader announcement; no new case in the public state type.
4. **The device floor the budget is sized for.** Recommended: an A53-class Android phone at API 24 with merfolk's code compiled, and an iPhone 8 on iOS 16; about 5 seconds of work there at most.
5. **Optional layout work that stops early instead of failing.** Recommended: yes, for crossing minimisation and the planner's refits, so every diagram within the documented limits draws; the budget then fails only what the audit calls bugs.
6. **`validate` reports units used and warns past a quarter of the budget.** Recommended: yes (additive API: `Validation.workUsed`, a new `MF5xxx` warning).
7. **Budget failures cached; a stream stops trying prefixes over the budget.** Recommended: yes to both.
8. **Phones whose units differ from the test measurer's.** Recommended: measure first (test plan item 8); accept differences under 2 times, which the twentyfold headroom covers; if larger, make the width-dependent charges independent of the measurement.
9. **Order of work.** Recommended: the coverage gate and the unit tests first (they fail today, which is the point), the audit's bugs next, then the charges and the budget's size, and only then the views' switch from the deadline to the soft deadline and backstop.

## Rerunning the measurements

```sh
python3 tools/perf/budget/inputs.py /tmp/b/bundle.tsv                 # corpus + hostile set (--every N for a subset)
cd kotlin && ./gradlew :merfolk-core:bench -Pbench.args="budget /tmp/b/bundle.tsv /tmp/b/jvm.tsv 3"
swift run -c release MerfolkBench budget /tmp/b/bundle.tsv /tmp/b/swift.tsv 3
tools/perf/budget/ios-sim.sh <booted simulator udid> /tmp/b/bundle.tsv /tmp/b/ios.tsv 3
tools/perf/budget/android.sh emulator-5554 /tmp/b/bundle.tsv /tmp/b/android.tsv 3 jit        # or interpret
tools/perf/budget/jvm.sh /tmp/b/bundle.tsv /tmp/b/ecore.tsv 3 "label" --background [--busy 16]
python3 tools/perf/budget/uncharged/gen.py /tmp/b/uncharged
python3 tools/perf/budget/inputs.py /tmp/b/audit.tsv --no-corpus --no-hostile --extra /tmp/b/uncharged
MERFOLK_BUDGET_NO_BUILD=1 python3 tools/perf/budget/each.py /tmp/b/audit.tsv /tmp/b/audit-jvm.tsv --timeout 240 -- tools/perf/budget/jvm.sh {bundle} {out} 1
python3 tools/perf/budget/each.py /tmp/b/audit.tsv /tmp/b/audit-swift-1.tsv --timeout 300 --shard 1/4 -- .build/release/MerfolkBench budget {bundle} {out} 1   # and 2/4, 3/4, 4/4 at once
python3 tools/perf/budget/report.py /tmp/b/jvm.tsv                  # per run; --summary across runs
python3 tools/perf/budget/report.py --parity /tmp/b/jvm.tsv /tmp/b/swift.tsv
python3 tools/perf/budget/report.py --ratio /tmp/b/jvm.tsv /tmp/b/android.tsv   # --ratio-of cpu_ns wall_ns for one run's wall over CPU
```

`clocks` instead of `budget` (and `android.sh <serial> - - 1 clocks`, `ios-sim.sh <udid> clocks`) measures what reading each clock costs.

## History

- 2026-12-01T01:24-08:00 — Written, with the measurements, before any change to the library.
- 2026-12-01T02:35-08:00: accepted. The owner answered questions 1, 4, 5, 6 and 7 with the recommendations; the rest follow their recommendations.
- 2026-12-01T02:40-08:00 — Measured text charged by its length, one unit per 8 UTF-16 units (`ChargedMeasurer`), with why 8 and what it did to the corpus's units (section "Text measured").
- 2026-12-01T04:20-08:00 — Six of the audit's inputs fixed (packet rows split again for a phone, a journey legend cut a character at a time, sequence participants looked up by scanning, theme variable probes): before and after, under "Work the budget does not see".
- 2026-12-01T03:29-08:00 — Eleven of the audit's parser inputs fixed (flowchart, class diagram, state, ER, requirement and quadrant statements whose items expand, the state lexer's rescans): before and after, under "Work the budget does not see"; the class, state, ER and requirement parsers charge one unit per token.
- 2026-12-01T03:40-08:00 — Gantt's uncharged work fixed (the audit's eight Gantt inputs and the probe's Gantt findings). Near-linear: a date format is worked out once (its brackets found in one pass, its parse steps and its format kept for every date and every day walked), a word token reads a digit run once, the text a parsed token takes out is found in linear time, a day is formatted only when its text could match an `excludes` or `includes` entry, a `click`'s callback arguments are split once, and an axis label is written only to its cut (week ticks in one step came in de232baee). Charged as it goes to the `Control` (`GanttWork`, a check every 256 units): the schedule (a unit a task compiled and a date parsed, and one per 16 UTF-16 units of text read), each excluded day walked, each tick found and each label directive written, a unit per text measured, a unit per `click` id, in place of the schedule's 400,000,000 steps and 400,000 walked days (the 20,000-day walk of one task stays; a chart past the old ones now schedules as Mermaid does, or stops with `MF3004`). CPU time of one cold run, JVM / Swift, before → after: `gantt-axis-format-expansion` 15.7 s / 50.8 s → 1.1 s / 3.1 s (32 → 25.8 M units, drawn within the budget); `gantt-includes-walk-bracket-format` 4.9 s / 18.1 s → 8 / 1 ms; `gantt-word-token-long-digits` 4.5 s / 6.3 s → 10 / 5 ms; `gantt-excludes-walk-bracket-format` 4.2 s / 17.2 s → 7 / 2 ms; `gantt-axis-20000-long-ticks` 3.5 s / 6.0 s → 2.1 s / 5.6 s (32 → 52.2 M units, 26 M a scene: the work is real, 20,002 labels of 2,000 units, and now counted); `gantt-week-tick-interval-walk` 2.4 s / 4.8 s → 2 / 1 ms; `gantt-dateformat-unclosed-brackets` 2.2 s / 2.2 s → 15 / 8 ms; `gantt-click-callback-repeated-ids` 142 / 766 → 11 / 4 ms; the probe's 2,000 chained tasks 57 / 93 → 37 / 47 ms (16,008 → 207,696 units) and 150 four-year tasks 39 / 53 → 27 / 40 ms (1,369 → 622,276). The longest stretch without a check in `gantt-dates/excludes-many-long-tasks` is now 0.44 ms on the JVM (was 14 to 43 ms; in Swift 1 to 8 ms of wall time at a load average of 90, one batch of 256 units apart); in the audit's inputs, a batch of measured text (8,192 UTF-16 units) or one parse step over a 48,000-unit text at most. Units are the same in both languages on all of them (`report.py --parity`, and the performance gate's `regression` inputs, the axis inputs there at 200 ticks); no fixture's output changes.
- 2026-12-01T05:10-08:00 — Pele's units weighed by their cost and optional layout work stopped at its share (section "Pele's units and optional work"): the units this document took for Pele's crossing counts were the track assignment's near-pair test, charged 256 units a pair; every loop of Pele's now charges its steps weighed by their measured time, about 330 ns a unit like the corpus's median; crossing reduction and the planner's refits get half of what is left of the budget and stop there with the best layout so far, noted `MF3013`. The 480-edge flowchart draws in 47,990 units; the corpus's units fell 20%, its outputs and the Pele differential are unchanged.
- 2026-12-01T03:34-08:00 — Fourteen more of the audit's inputs fixed (Mermaid's `style` preprocessing, kanban ticket links, texts repeated on every element, an XY chart's categories, radar entries by name, git graph strings, YAML's duplicate keys, mindmap blank lines, the sequence transcript's blocks, an architecture group's slide) and out-of-order sequence activations charged: before and after under "Work the budget does not see", with every fixture's output unchanged; each is a worst-case test with its units asserted and a `regression` row of `tools/perf/work-units.tsv`.
- 2026-12-01T05:40-08:00 — The test plan's checks built (items 1 to 3, and the table "What checks the wrong thing today"). The performance gate (Linux, both languages, every change to the core) now runs every conformance fixture, the hostile set (with every worst-case test's input) and the audit's inputs, and compares each stage's work units, checks, measure requests and measured text for all 6,428 render inputs (`tools/perf/work-units.tsv`: identical in Kotlin and Swift). Its budget coverage check holds each stage of 1 ms or more to K = 50 times the corpus's median time per unit, and every render stage to G = 10 ms without a check, in thread CPU time over the gate's calibration workload. From the data (several runs a language): stages that charge their work spend at most 15 to 27 times the median, those that do not at least 60 (a kanban ticket's parse near 1 ms) and mostly hundreds to thousands, so K = 50 sits in the gap (20 was within noise of charged Swift stages); Swift's stretches without a check run from 2 to 20 ms on hostile inputs at the limits with no gap, so G = 10 ms, about 0.25 s on an A53-class phone. The 90 inputs over two thirds of K or G are listed, with their numbers, in `tools/perf/coverage-exceptions.tsv`, reported and not failed: single statements of thousands of units charged a few units (38: per-statement parse charges, recommendation 2's third step), ids × items charged in one step before the work (14; worst `flowchart-classdef-repeated-ids`, 0.5 s in Kotlin and 2.4 s in Swift without a check), batches of measure requests without a check (11; `sankey-prefix-suffix-per-node` 80 ms, the legitimate `packet-phone-fit/past-row-cap` 11 to 16 ms), config lists read as one statement (6; a `themeVariables` list of 12,000 items, 9 to 38 ms for 3 units), spoken labels (6), node links (3) and loops only Swift makes long (12). The headroom test (`RenderPipelineTest` and its Swift twin) reads the work units: the largest legitimate render, `gantt-dates/excludes-many-long-tasks`, uses 311,783 units, 1/160 of the budget, since Pele's units were weighed by cost. The worst-case tests assert exact units instead of CPU time (the lexer alone, `validate`'s texts and the Markdown splitter are coverage entries of their own; the text guess counts its reads); the smoke timings left are a 20,000,000-unit source's rejection and Android's on-device text guess.
- 2026-12-01T13:12-08:00 — The layout and scene work the budget did not see, checked: 31 inputs leave `coverage-exceptions.tsv` (11 batches of measure requests, 6 spoken labels, 7 ids × items, 4 of Swift's scene loops, the 3 node links) and two keep only their parse stage (`flowchart-classdef-repeated-ids`, `class-classdef-scan`), and one comes back for a parse stretch only the JVM makes long in some runs (`regression/xychart-spoken-category`, 10.6 ms in one of three): 15 left, with the parsers' fixes the same day. Measured text reaches the host in pieces of at most 64 requests and 4,096 UTF-16 units, each charged and checked before it is measured (`ChargedMeasurer`; once the render has stopped, the rest of the batch is measured as empty text), and the loops after a big batch check as they go: a packet's rows and fields, a Gantt axis's ticks every 256 and after its labels are written, a Sankey node's label and request. A spoken label that repeats a long text on every element (a radar curve naming every axis, an XY chart's bar its category, a Sankey node and link their prefix and suffix) is charged as it is built, a unit per 16 UTF-16 units kept (`CutText.charge`). The declarations an element's style reads, charged before, are checked every 4,096 as they are read (`StyleChecks`): a flowchart class's declarations are resolved where they are, not copied (`classDef a,a,…`, 36 million), a declaration that repeats the one before it is not read again, a class diagram's CSS class text is read a name at a time, a requirement's copied lists and a `linkStyle` on many edges as they are looked up. Swift's own costs: a key for each of 36 million declarations (an array of its code units) and for each long class name, now `CodeUnitKey` (the string itself, compared by code units); `jsTrim` decides on two ASCII ends without decoding; an XY chart's text table spelled every key out as numbers (a 200,000-character key for its 33,500-unit category at every lookup). Checked as Swift needed: a C4 diagram's boundaries, elements and relationships as they are drawn, a state's descriptions (every 256, as its label's lines and in its spoken text), and the sequence layout's width pre-pass charges the activations an out-of-order end walks past (`sequence-activation-settle`, 2,365,154 → 4,725,954 units in its scene). Longest stretch without a check, reference ms, Kotlin / Swift, before → after: `flowchart-classdef-repeated-ids` scene 868 / 2,438 → 0.09 / 0.12 (Swift's stage 2.4 s → 0.38 s); `class-cssclass-concat` 9 / 226 → 0.04 / 0.17 (Swift's stage 64 ms); `sankey-prefix-suffix-per-node` 83 / 41 → 0.5 / 0.9; `packet-phone-fit/past-row-cap` 22 / 16 → 1.6 / 1.6 (now the longest in a legitimate fixture); `radar-spoken-axis-label` and `xychart-spoken-category` 22 / 24 → under 1 / 3; `gantt-axis-20000-long-ticks` - / 10.9 → 0.3 / 5.0 (Swift freeing its 40,000 axis texts after the scene's last check); `C4 300 elements`, `state-descriptions-copy`, `sequence-activation-settle` 9 to 12 → under 1 (Swift). Units are the same in Kotlin and Swift on all 6,435 inputs (388,107,543 in all, from 360,616,845: the spoken labels and the activations' pre-pass); 871 inputs' checks moved; no fixture's output changes; the largest legitimate render is unchanged at 312,608 units.
- 2026-12-01T14:02-08:00 — CI's Kotlin gate (its Linux runner) found three parse stages over G that this machine does not (`flowchart-click-repeated-ids-long-link` 11.7 ms, `state-descriptions-copy` 11.3 ms, `journey-legend-charbreak` 11.6 ms; about 1 ms here, the last with a stage of 1.9 ms, a cold or compiling instrumented run): the first two had been listed for their scenes, the third failed the commit before too. Listed for their parse, 18 left.
- 2026-12-01T14:17-08:00 — The parse stage's uncharged work charged and checked (section "Parsing charged by the text read"): every family's parse charged one unit per 8 UTF-16 units of the text it reads, a line at a time before it is read, with checks inside statements of thousands of items; a config's frontmatter and directives by their text and by each item read and derived (a `themeVariables` list of 12,000 items: 4 → 89,943 units, its longest stretch 12 / 34 ms → 3 / 4 ms in Kotlin / Swift); Swift's string loops that copied a keyword at every position (the state lexer 21 → 6 ms, its stretch 11 → 1.7 ms) and searched or split millions of units of class text through UTF-16 copies; and an ids × items statement charged before it stores anything (`er-class-ids-x-names` now stops at once: 50,002,176 → 144,006,010 units, its stretch 50 ms → under 5) and checked per id or per 64 classes searched. 49 parse-stage inputs left `tools/perf/coverage-exceptions.tsv`, 17 remain with the layout and scene fixes: five theme lists whose scenes derive the theme again for a few units, `flowchart-classdef-repeated-ids`'s parse (36 million declarations in one growing array), and eleven parse stretches only the JVM makes long in some runs (the git graph string's and the XY chart's regression twins, seven audit inputs cold on CI's runner, under 2 ms here, and the state lexer's when cold, and the 16 million names of `requirement-class-scan` in one growing array).
