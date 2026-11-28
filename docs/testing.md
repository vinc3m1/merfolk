# Testing

What checks merfolk, where each check runs, and how to run and update it.

- **Date**: 2026-11-27T16:32-08:00 (CI: stage-aware selection, the Swift core on Linux, device tests on every change, the nightly workflow)

## CI and stage-aware selection

Two workflows: `.github/workflows/ci.yml` (every pull request, every push to main, a nightly full run at 09:00 UTC, and on demand) and `.github/workflows/nightly.yml` (the slow checks, at 10:00 UTC and on demand).

### The CI jobs

| Job (check name) | What it guards | Runner | Runs when (pull requests) |
|---|---|---|---|
| Stage map (what this change runs) | Picks the jobs below; the float-ops check (`tools/check-float-ops.sh`); the stage map's guards | Linux | always |
| Kotlin core (unit tests, conformance, ABI) | `:merfolk-core:check` (unit tests, the conformance corpus, the ABI dump, the bench compiled), the Jazzer harness compiled, the Kotlin regenerator leaves the corpus unchanged | Linux | core code, core tests, fixtures, the Kotlin ABI dump |
| Swift core on Linux (unit tests, conformance, API) | `swift build --build-tests`, `swift test` (MerfolkCore's unit tests and the corpus), MerfolkCore's API dump (normalised), the Swift regenerator leaves the corpus unchanged, `swift build -c release` | Linux (`swift:6.3.3-noble`) | core code, core tests, fixtures, the Swift API dump |
| Android modules (lint, unit tests, ABI, publishing) | `:merfolk-android:check :merfolk-compose:check :demo:check` and the publishing dry run | Linux | Android library or demo code, the Kotlin ABI dump |
| Android instrumented tests (API 34 emulator) | `connectedDebugAndroidTest` of merfolk-android and of the demo | Linux (KVM) | Android library code (both), demo code (the demo's) |
| iOS (Simulator builds, UIKit tests, API dump, demo) | Debug and Release Simulator builds, MerfolkUIKitTests on a simulator, the three-module API dump, the demo build and its UI tests | macOS | UIKit/SwiftUI code (all), the demo (its build and UI tests), the Swift API dump |
| Mermaid oracle (re-verify every recorded verdict) | `tools/ci/oracle-verify.sh` (below) | Linux | `tools/oracle/**` |
| Fuzz smoke (Kotlin, Jazzer) | both targets for 15 s, findings triaged (below) | Linux | the fuzzers |
| Fuzz smoke (Swift, MerfolkFuzz) | the harness self-test, both targets for 30 s, findings triaged | Linux (`swift:6.3.3-noble`) | the fuzzers |

Pushes to main, the nightly run and manual runs run every job. The golden-image jobs read the `golden_android` and `golden_ios` flags of the stage map the same way.

### How a pull request's jobs are chosen

The `changes` job runs `ruby tools/ci/affected.rb --base origin/<base>`, which takes `git diff --name-only origin/<base>...HEAD` and maps each file with [`tools/ci/stages.yml`](../tools/ci/stages.yml): the first rule whose globs match wins, and the union of the matched rules' jobs runs. The run summary has a table of every job, whether it ran, and why (which rule, for which family); a skipped job shows as skipped, which branch protection counts as passing.

| A change to | Runs |
|---|---|
| shared core code (`Theme`, `Scene`, the Pele layout, `FlowConfig`, …; `shared_stems` in the map) | both core jobs on every family, both regenerators, Android golden images |
| one family's core code, in either language (`Pie*.kt`, `PieScene.swift`, `PieConformance.kt`, …) | both core jobs on that family and the families that use its code (`uses:`), both regenerators, Android golden images |
| `conformance/fixtures/<family folder>/**` | both core jobs on that family |
| `conformance/fixtures/{test-measurer,theme,diagram-family,fuzz-regressions}/**` | both core jobs on the shared fixtures only |
| `kotlin/merfolk-android/**`, `kotlin/merfolk-compose/**` | Android modules, both instrumented suites, Android golden images; not the core corpus |
| `swift/Sources/MerfolkUIKit/**`, `MerfolkSwiftUI/**`, `swift/Tests/MerfolkUIKitTests/**` | the iOS job with its demo, iOS golden images; not the core corpus |
| `kotlin/demo/**`, `swift/Demo/**` | that platform's demo tests |
| `tools/oracle/**` | the oracle check |
| `tools/fuzz/**`, `swift/Fuzz/**`, `kotlin/merfolk-core/src/fuzz/**` | both fuzz smokes |
| `docs/**`, any `*.md` (except `conformance/diagnostics.md`, which the tests read) | nothing but the stage map |
| `.github/**`, build files, `Package.swift`, `tools/ci/**` (the map itself), or any path no rule matches | everything |

**Families.** A family rule adds its family to `MERFOLK_FAMILIES` (for example `pie,gantt`), which both conformance runners read: they run that family's fixtures (folders `mermaid-<family>`, `<family>-*`, `class-diagram` for class) plus the shared fixtures, and the `pendingIn` rule still holds for every fixture that runs, so a pending marker that would flip still fails. `all` or unset runs every fixture; `none` runs the shared ones only. An unknown name fails the run. Locally: `MERFOLK_FAMILIES=pie swift test`, `cd kotlin && MERFOLK_FAMILIES=pie ./gradlew :merfolk-core:test`. Only the corpus is scoped; the unit tests always run in full.

**Guards** (`ruby tools/ci/affected.rb --lint`; the `changes` job runs them every time):

- every core source file must belong to a family (by its name: `families:` in the map) or be named in `shared_stems`. One that is not is a warning, and a change to it runs everything;
- a family's file (sources and tests) must not use a type, top-level function or property that only another family declares, unless the map's `uses:` says so; that is an error. With `uses: {radar: [pie, xychart]}`, a change to pie or xychart also runs radar's fixtures. On 2026-11-27 the guard found sixteen such uses (helpers such as `FlowParser.jsTrim`, `PieParser.attributeQuotes`, `PieTrig`, `SequenceLexer.encodedView`, the mindmap lexer's tokens, `LayoutFlowchart`), recorded in the map; moving those helpers to shared files would let changes to flowchart, pie and others run fewer families.

**Forcing a full run on a pull request**: add the `full-ci` label (that starts a full run at once), or put `[full-ci]` in the pull request title or the head commit's message (it applies from the next push), or run the CI workflow from the Actions tab on the branch ("Run workflow"). Adding any other label re-runs the same selection (the `labeled` event cannot be filtered by name without risking a skipped run that hides an earlier failure).

**New jobs** (the golden images, for one): gate them with `needs: changes` and `if: needs.changes.outputs.<flag> == 'true'`, add the flag under `jobs:` in the map if it is new, and add the paths that should run it.

**Trying the map**: `ruby tools/ci/affected.rb --files kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/PieScene.kt` prints the table for those paths; `--base origin/main` for your branch.

**Changing the map**: a new family adds its name and file patterns under `families:` (and its fixture folders follow the naming rule); a new shared file adds its name to `shared_stems`; when the guard reports a cross-family use, either move the helper to shared code or add the `uses:` entry. Run `--lint` after.

### The Swift core on Linux

MerfolkCore imports no Foundation (only Synchronization), so its unit and conformance tests run in the official `swift:6.3.3-noble` container, Swift 6.3.3 being the compiler of the macOS image's Xcode (26.6) and so the oldest the package is built with. macOS runs only what needs the iOS SDK. The fuzzer builds on Linux too (`swift/Fuzz/MerfolkFuzz`, now portable), and the nightly workflow runs MerfolkCore's tests on macOS once a night as a cross-check. Locally:

```sh
docker run --rm -v "$PWD":/src:ro swift:6.3.3-noble bash -c \
  'cp -r /src /work && cd /work && rm -rf .build && swift build --build-tests && swift test --skip-build'
```

### The Swift API dump on CI

`swift/api/` is made with the Xcode in `swift/api/TOOLCHAIN` (27.2); CI's image has 26.6, and the check used to skip there. `tools/swift-api-dump.sh --check` now compares a normalised form when the recorded Xcode is not installed: import lines dropped, module-qualified names in one spelling (Swift 6.4 writes `Swift::String`, 6.3 `Swift.String`), no `@objc` on `deinit`. MerfolkCore built on Linux with Swift 6.3.3 and 6.4.2 matches the committed iOS interface in that form, so the Linux core job checks MerfolkCore's API on every core change. The iOS job checks all three modules with `--base <merge base or previous commit>`: if the normalised forms still differ, the script builds the base revision with the same Xcode; the same interface there means the difference is the toolchain's (a warning), a different one means the API changed, and the check passes only if `swift/api/` shows the same declarations added and removed. To update: `tools/swift-api-dump.sh --write` with Xcode 27.2, and commit `swift/api/`.

### The regenerators leave the corpus unchanged

`tools/ci/regen-clean.sh kotlin` and `tools/ci/regen-clean.sh swift` run each regenerator (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`) and fail with the diff if anything under `conformance/` changed. The runners compare decimals with a tolerance and the regenerators write byte for byte and keep the oracle's `pendingIn` markers in step, so this catches drift the tests let through. Each core job runs its language's (20 s and 50 s locally). To fix a failure, run the regenerator, review the diff, and commit it.

### Android instrumented tests

`reactivecircus/android-emulator-runner` on Linux with KVM: API 34, the `aosp_atd` (Automated Test Device) x86_64 image, made for headless CI (no Play apps or background services), with the SwiftShader GPU and animations off. minSdk is 24, but ATD images start at API 30, and one API level keeps the job short. API 24 to 33 behaviour is not on CI: run the instrumented tests on an API 24 emulator before a release. The booted AVD's snapshot is cached (`actions/cache`), so later runs boot from it; bump the key's last number to rebuild it. The APKs are built before the emulator starts. `RenderPerfTest` (render timings to logcat, not a check) is left out on CI with `notClass`. On 2026-11-27 the 86 tests (30 in merfolk-android, 56 in the demo, the two `ZoomScreenshots` skipped unless asked for) passed on a local API 34 ATD emulator, headless with SwiftShader, in 1 min 47 s with a warm Gradle cache. Locally, on your own emulator:

```sh
cd kotlin && ANDROID_SERIAL=emulator-5600 ./gradlew :merfolk-android:connectedDebugAndroidTest :demo:connectedDebugAndroidTest
```

### iOS tests

The iOS job runs MerfolkUIKitTests (`xcodebuild test -scheme Merfolk-Package -only-testing:MerfolkUIKitTests`, 48 s locally) and the demo's UI tests (`xcodebuild test -project swift/Demo/MerfolkDemo.xcodeproj -scheme MerfolkDemo`, 12 tests, about 10 minutes locally, more than half of it `testAListOfDiagramsScrollsAndRowsPanWithoutFights`) on the image's first iPhone simulator. Result bundles are uploaded when a step fails.

### Fuzz triage

A fuzzer that fails on known slow inputs is noise, so `tools/ci/fuzz-kotlin.sh` and `tools/ci/fuzz-swift.sh` check every finding again before failing:

- Kotlin (Jazzer makes the core about ten times slower): each finding goes through `fuzzRepro` without instrumentation, three rounds. It passes: instrumentation-only. Over the 2 s bound in some rounds only: at the bound (the known Gantt chart with `excludes not a date` and an 8,000,005-day task, 2.0 to 2.2 s here). Neither fails the job; anything else does.
- Swift: a crash always fails. A failed check or a hang is run with `--repro` of the plain release build up to three times (Address Sanitizer's timings are several times slower); one that passes once is at the bound or was the machine (the same Gantt chart: 2.0 to 2.2 s on Linux). Under `--coverage` on Linux, LeakSanitizer is off (`ASAN_OPTIONS=detect_leaks=0`, as macOS has it): otherwise every child that exits reports a leak as a crash.

The run summary lists every finding and its class, and the findings are uploaded as artifacts either way.

### Nightly

| Job | What | Time |
|---|---|---|
| Fuzz (Kotlin, Jazzer) | `tools/ci/fuzz-kotlin.sh 600`: raw and structured, 10 minutes each, the corpus restored from and saved to the Actions cache every night | ~25 min Linux |
| Fuzz (Swift, MerfolkFuzz) | `tools/ci/fuzz-swift.sh 1200 --coverage --self-test`: Address Sanitizer and edge coverage, so the cached corpus grows | ~30 min Linux |
| Mermaid oracle | `tools/ci/oracle-verify.sh`: `npm ci --ignore-scripts` of mermaid@12.2.0 and jsdom from `tools/oracle`'s lockfile outside the repo, then `verify.mjs` re-records all 5,889 fixtures with a verdict and fails on any verdict or `mermaid-db.json` change (5 min locally; Node needs `--stack-size=3900`, which the script sets) | ~10 min Linux |
| Benchmark (Kotlin, Swift) | the bench's `time`, `cold` and `memory` modes (docs/research/2026-11-22-performance.md), TSVs and logs uploaded as artifacts; Swift on Linux | ~10 min Linux each |
| Swift core on macOS | `swift test` and the fuzz harness build with Apple's toolchain | ~5 min macOS |

Run it on demand from the Actions tab ("Nightly", "Run workflow"), with the fuzz minutes as an input.

### What CI costs

Estimates from local timings and the runners' usual speed; the first real runs will tell. macOS minutes bill at 10x.

| Run | Linux min | macOS min |
|---|---|---|
| A docs-only pull request | 0.5 | 0 |
| A pull request on one family's core code | ~12 (both core jobs, that family's fixtures) | 0 |
| A pull request on shared core code | ~15 | 0 |
| A pull request on the Android renderer | ~18 | 0 |
| A pull request on the iOS renderer or views | ~1 | ~25 (builds ~6, UIKit tests ~2, API dump ~3 to 6, demo UI tests ~10) |
| A full run: every push to main, the nightly CI run, `full-ci` | ~60 | ~25 |
| The nightly workflow | ~85 | ~5 |

Before this change a code push ran ~10 Linux minutes and ~15 macOS minutes (the Swift core tests on macOS, no device tests). Every push to main now runs the full suite, docs-only pushes included, and the nightly pair is about 145 Linux and 30 macOS minutes a night.

### Protecting main once the repository is public

Make these CI checks required (Settings, Branches, the rule for `main`, "Require status checks to pass"); a check its job skipped counts as passing:

- `Stage map (what this change runs)` (required above all: if it fails, the jobs after it are skipped, and skipped would pass)
- `Kotlin core (unit tests, conformance, ABI)`
- `Swift core on Linux (unit tests, conformance, API)`
- `Android modules (lint, unit tests, ABI, publishing)`
- `Android instrumented tests (API 34 emulator)`
- `iOS (Simulator builds, UIKit tests, API dump, demo)`
- `Mermaid oracle (re-verify every recorded verdict)`
- `Fuzz smoke (Kotlin, Jazzer)`
- `Fuzz smoke (Swift, MerfolkFuzz)`

Plus the golden-image checks when they land. Also require branches to be up to date before merging (the stage map compares with the base branch), and do not require the nightly workflow's jobs: they run on main, not on pull requests. Renaming a job renames its check: update the rule with it.

## Golden images

**What it guards.** The last mile, scene to pixels, on both platforms, as two stages:

- **The renderer alone.** Each case in `conformance/render/` (its README) is a committed `scene.json`,
  read back into a `Scene` by a scene.json reader in the tests' support code and drawn by the
  platform's `SceneRenderer`: Android's on Robolectric's native canvas (the real Skia, on the JVM),
  iOS's with CoreGraphics on the iOS Simulator. The parser, measurer and layout never run. 74 cases:
  three per family (21 families) in light and dark, and edge cases (right-to-left text and styled
  spans, CJK, emoji, hyphenated words, every flowchart shape, every sequence arrow, edge strokes, icon
  placeholders, a 4x zoomed drawing, a pinned header and a pinned column). 139 images per platform.
- **End to end, a small set.** The 4 cases in `conformance/render/views/` are sources set on the real
  views: `MermaidView` (Android) and `MermaidUIView` (iOS), plus the Compose `Mermaid()` and the SwiftUI
  `MermaidView` for one case. 7 images per platform. They cross every stage, so a core change can move
  them; that is their point.

The scenes in `conformance/render/` are frozen copies of corpus fixtures' scenes, never regenerated
with the corpus. So **a core change shows up only in the corpus's `scene.json` diffs, and a renderer
change only in the renderer goldens.** The scene.json reader is checked by a round trip in both
languages (`SceneJsonReaderTest`): every `scene.json` in the corpus and in `conformance/render/` reads
into a Scene that the corpus writer writes back to the same bytes.

**Running.**

| What | Android (from `kotlin/`) | iOS (from the repo root) |
|---|---|---|
| Renderer goldens only | `./gradlew :merfolk-android:rendererGoldens` | `xcodebuild test -scheme Merfolk-Package -destination 'platform=iOS Simulator,name=iPhone 17,OS=26.2' -only-testing:MerfolkGoldenTests/RendererGoldenTests` |
| View goldens | `./gradlew :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest` (with the other unit tests) | `... -only-testing:MerfolkGoldenTests/ViewGoldenTests` |
| All of them | `./gradlew check` | `... -only-testing:MerfolkGoldenTests` |

For stage-aware CI: a renderer-only change needs `:merfolk-android:rendererGoldens` and the iOS
`MerfolkGoldenTests/RendererGoldenTests` filter plus the platform tests (which include the view
goldens); a core-only change needs the corpus, the platform tests and the view goldens, not the
renderer goldens.

**The iOS version is pinned.** CoreGraphics and the system font draw some pixels differently from one
major iOS version to the next (iOS 27 moves glyph and dash pixels; 26.0 and 26.2 agree), so the iOS
goldens hold for the version in `swift/Goldens/RUNTIME` (26.2, on both GitHub macOS images), and every
golden test fails with instructions on another major version. `xcodebuild -downloadPlatform iOS
-buildVersion 26.2` installs the runtime. Android needs no pin: Robolectric bundles its fonts and draws
the same images on macOS and Linux (to within the tolerance below).

**Tolerance.** Text is drawn with the platform's font (Robolectric's Roboto, iOS's SF Pro) at the
positions the test measurer gave, so glyphs need not fill the measured widths; the goldens pin that as
drawn. Android (Roborazzi): a pixel differs beyond a perceptual distance of 0.007, and at most 0.03% of
an image's pixels may (Linux x86-64 differs from macOS arm64 in up to 0.012%, at gradient and curve
edges). iOS (an in-repo helper, `swift/TestSupport/MerfolkGoldenSupport/GoldenImages.swift`, so the
package that apps add gains no dependency): a pixel differs when a channel is more than 8 of 255 away,
and at most 0.01% may. A size change always fails. Checked against deliberate breaks: text drawn one
pixel lower failed 137 of 139 Android renderer images; rounded corners 25% smaller failed 56 iOS ones.

**When an image differs.** The test fails, naming the image, and writes `<name>_compare.png` (golden,
difference, actual side by side) and `<name>_actual.png`: Android to
`kotlin/<module>/build/outputs/goldens/<task>/`, iOS to `.build/goldens/`. CI uploads them as the
`android-golden-differences` and `ios-golden-differences` artifacts. Review them like code.

**Updating expectations.** Recording rewrites only the images that differ beyond the tolerance (and
writes missing ones), so the diff shows exactly what changed:

- Android: `./gradlew :merfolk-android:rendererGoldens :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest -Pmerfolk.recordGoldens` (goldens in
  `kotlin/merfolk-android/src/test/goldens/` and `kotlin/merfolk-compose/src/test/goldens/`).
- iOS: `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1 xcodebuild test ... -only-testing:MerfolkGoldenTests` on
  an iOS 26.2 simulator (goldens in `swift/Goldens/`). To move to a new iOS version, write it to
  `swift/Goldens/RUNTIME` and record everything again.
- A new renderer case: `tools/render-cases.sh add CASE FIXTURE "DESCRIPTION"`, then record on both
  platforms. After a core change, `tools/render-cases.sh status` lists the cases whose fixture's scene
  changed; they keep drawing their frozen scene until `tools/render-cases.sh refresh CASE...` (then
  record again).

**CI cost.** Per push, in the existing jobs. Kotlin (Linux): the goldens run inside `./gradlew check`;
locally about 35 s for the renderer goldens and 90 s for the view and Compose ones, so a few minutes
of Linux time on a runner, plus a cached 210 MB Robolectric jar. Swift (macOS): the golden target
builds and runs beside the UIKit tests on the same simulator, about 50 s of tests locally, an estimated
2 to 3 runner minutes (20 to 30 billed minutes at macOS's 10x).

## Kotlin and Swift agree: the differential, scene digests, exact geometry, parity lint

The two cores must give byte-identical results (conformance/README.md). Four checks hold them to it beyond the hand-written fixtures.

| Check | Guards | Where it runs | Cost |
|---|---|---|---|
| Exact geometry | every decimal of `measure`, `layout`, `scene`, `adapt` and `estimate` fixtures equal to the thousandth (it was ±0.002, which hid drift; the measured difference was 0.000) | `./gradlew check`, `swift test`, both CI jobs | none |
| Scene digests | the scenes of all ~4,900 harvested Mermaid diagrams (`mermaid-<family>/scene-digests.json`), at a phone's width class and unbounded, in both languages: real-diagram geometry for every family, where those fixtures checked only the parse | `./gradlew check`, `swift test`, both CI jobs | about 4 s in Kotlin; 8 to 16 s in Swift debug (10-core Mac), perhaps 30 to 40 s on the 3-core macOS runner |
| Differential smoke | seed 1's 1,000 generated diagrams of every family through every stage in both languages, every stage's digest equal | per push: the `xfuzz-inputs` job (Linux) makes the inputs and Kotlin digests, the Swift job compares after `swift test` | Linux: about 3 to 4 minutes (setup and compiling the core, its tests and the fuzz source set; the run is about 10 s). macOS: 20 to 40 s. The Swift job starts when `xfuzz-inputs` ends, so it starts 3 to 4 minutes later than before |
| Differential nightly | 15 minutes (tens of thousands of inputs, a seed from the date) | `.github/workflows/xfuzz-nightly.yml`, schedule and dispatch (minutes, seed, families) | macOS, about 25 minutes a night (250 billed minutes at the 10x rate) |
| Parity lint | Swift constructs that have made the cores disagree (String-keyed maps, unstable sorts, `Int(Double)`, Character-based prefixes, case mapping), each fixed or annotated `// parity: <why>` | `python3 tools/check-parity.py`, Kotlin CI job | under a second |
| Float ops | no transcendental maths or fused multiply-add in either core: every source file, with an opt-out list (none today) | `tools/check-float-ops.sh`, Kotlin CI job | under a second |

Run them locally:

```sh
cd kotlin && ./gradlew :merfolk-core:test        # exact geometry and scene digests (Kotlin)
swift test                                       # the same (Swift)
python3 tools/xfuzz/xfuzz.py run --minutes 30    # the differential (Java and Swift on one machine)
python3 tools/check-parity.py
tools/check-float-ops.sh
```

`MERFOLK_FAMILIES=flowchart,pie` limits the scene digests (both runners, both regenerators) and the differential's inputs to those families, for stage-aware CI selection; unset is every family.

Updating expectations:

- Scene digests change with any scene of a harvested diagram. The regenerators (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`) rewrite them; both in turn must leave the tree unchanged. A digest says only that a scene changed: `python3 tools/xfuzz/xfuzz.py replay conformance/fixtures/<name>` shows both languages' full scenes of that fixture, and the review tooling's fixture diff shows the scene.
- The differential has no expectations: Kotlin and Swift must simply agree. A divergence is kept with both languages' JSON and the differing paths; `xfuzz.py minimise` shrinks it, and it becomes a conformance fixture and a fix in the wrong language (tools/xfuzz/README.md, which also lists what it has found).
- A parity-lint hit is fixed with the UTF-16 helpers (`utf16HasPrefix`, `utf16Split`, `[[UInt16]: ...]` keys, `Planner.RequestKey`, `StableSort`, `ganttInt`), or annotated with the reason it is safe.

## Invariant tests

- **Date**: 2026-11-27T16:25-08:00

Rules that must hold for every diagram, checked on seeded random diagrams of all 21 families in both languages. Where the conformance corpus pins exact output for hand-picked sources, these tests pin properties for thousands of sources nobody wrote by hand, so a refactor that breaks a property anywhere fails even when no fixture covers that case.

### What it guards

Every family gets the same thirteen checks (`UniversalInvariantsTest.kt`, `UniversalInvariantsTests.swift`):

1. The source parses without errors, to a model of its family.
2. The scene is drawn, with no error.
3. Element ids are unique, and they are the model's element ids in the model's order.
4. Every element has an accessibility label that is not blank, and the reading order is a permutation.
5. Every number drawn is finite, and every element's bounds are on the canvas.
6. An element's parent is a cluster that holds it.
7. Every element is drawn by a draw group, and every draw group belongs to an element.
8. Hit testing a point inside each element (and inside its label box) finds that element, or one that hit testing's documented priority puts first (a node before a label, a label before a line, a line before a cluster; among equals the nearer, among clusters the smaller).
9. Two runs give byte-identical scenes and models; so do two phone fits.
10. Light and dark palettes have the same tokens, every token painted has a colour in both, and swapping the theme's palettes changes nothing but the palettes.
11. The size estimate is finite, at most the width asked for, and not zero for a diagram with elements.
12. Fitting to a phone (358 points, adaptive), to a narrow streaming view with the turn held, and (sequence diagrams) the transcript keeps every element; the phone report says it fits exactly when its text stays readable, and a diagram readable as authored is not adapted.
13. Streaming the source one character at a time never loses an id or changes an element's kind, and the final update draws the authored scene. Every other source streams with the session's fast path off, so every prefix is parsed, as when a token brings a line break into a statement that is still open; that is where the session must hold its last render rather than draw less. The flowchart generator breaks some edges across lines (`A\n--> B`, `A -->\nB`) with nodes first named there, ends some statements with `;`, and writes some flowchart and state sources with CRLF line ends.

Each family also has its own checks (`FamilyInvariantsTest.kt`, `FamilyInvariantsTests.swift`):

| Family | Checks |
|---|---|
| Flowchart, state, ER, mindmap | Nodes do not overlap; each edge ends on its two ends' outlines (within 0.5) |
| Class, requirement | Boxes do not overlap; each relation (and a class note's link) ends on its two ends' outlines (within 0.5) |
| Block | Siblings do not overlap; edges end on their blocks' outlines (within 1) |
| Architecture | Services do not overlap; each edge leaves and enters at the side it names |
| C4 | Elements do not overlap; each relationship ends on its two shapes' outlines (within 0.5): the box's, or one the shape paints (a person's head or body, a database's or a queue's curved end) |
| Git graph | Commit dots do not overlap; commits run in order along the flow; each branch keeps one lane |
| Sequence | Participants left to right; messages top to bottom, each between its lifelines; activations on their lifeline; notes left of, right of or over what they say; block frames hold their messages |
| Pie | Slices of at least 1% sweep angles in proportion to their values and add up to the full turn; smaller ones have no slice; legend rows in order |
| Gantt | Rows top to bottom; bars map time to x by one straight line (within d3's rounding) and stay on the axis; a task `after` another starts where that one ends |
| XY chart | Bar lengths and line points follow their values by one straight line; points in category order |
| Radar | Curve points' distances from the centre follow their values by one line |
| Quadrant | Each point's dot sits exactly where its x and y put it |
| Sankey | Node heights and link widths are proportional to the flow; links run from the source's right side to the target's left side |
| Packet | Pieces do not overlap, follow bit order and are as wide as their bits |
| Timeline, journey, kanban | Periods, tasks and columns left to right; events and cards below in order, inside their column; journey faces higher for higher scores; reading order follows |
| Mindmap, packet | Reading order follows the model (depth first, bit order) |

Where a family keeps a universal check its own way, `InvariantExceptions` (both languages) says so in one place: an empty sequence block is not drawn (as in Mermaid); a sequence `else`/`and`/`option` section is drawn by its block's frame; a Gantt task label placed left of its bar may run past the canvas's left edge (as Mermaid's view box cuts it). Two exceptions are open questions: on a phone a user journey's stacked cards drop the actor legend's `actor:` elements, and the sequence transcript drops `box:` elements.

The sources come from one seeded generator per family (`InvariantSources.kt`, `InvariantSources.swift`). Both draw from Kotlin's `Random` (`KotlinRandom` in Swift), so the two languages test the same sources; `InvariantSourcesTest` pins each family's total source length and an FNV-1a hash of its sources in both, so a generator that drifts in one language fails, even by a change that keeps the length (two words of one length swapped, a list reordered).

### Running

| Language | Command |
|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:test --tests 'com.makeramen.merfolk.core.invariants.*'` (also part of `./gradlew check`) |
| Swift | `swift test --filter 'InvariantSourcesTests\|UniversalInvariantsTests\|FamilyInvariantsTests'` (also part of `swift test`) |

Each family writes 50 sources by default. `MERFOLK_INVARIANT_COUNT=2000` runs more (the first 50 stay the same); `MERFOLK_INVARIANT_OFFSET=17` adds 17 to every generator's seed, for sources no pinned run tests (the scheduled runs set it to the run number); `MERFOLK_INVARIANT_MESSAGES=100` lists more failures than the default 12. A failure prints the family, the source's index, the offset when it is not 0 and the source itself, ready to paste into a fixture.

### When a check fails

There are no recorded expectations to regenerate. A failure is either a bug (fix it in both languages and add the source, reduced, as a conformance fixture) or an intended change to a property (change the check, or add the case to `InvariantExceptions` with its reason, in both languages). Changing a generator changes its pin (length and hash): the Kotlin failure prints every family's new pin, ready to paste into both `InvariantSourcesTest.kt` and `InvariantSourcesTests.swift`.

### Cost in CI

- **Per push** (inside the existing `./gradlew check` and `swift test` steps): about 7 to 14 seconds of the Kotlin job, and about 95 CPU-seconds of the Swift job (about 16 seconds on an 18-core Mac, perhaps 35 seconds on GitHub's 3-core macOS runner). Streaming every other source with the fast path off is most of the rise from the first version's 50 CPU-seconds.
- **Nightly** (`.github/workflows/invariants.yml`): 2,000 sources a family in Kotlin on Linux, about 4 minutes of tests (about 7 with setup), each night from new seeds (the offset is the run number, so the run is never a build-cache hit).
- **Weekly (Sunday) or by hand**: 500 a family in Swift on macOS, about 8 minutes (billed at 10x); the Sunday schedule runs only the Swift job. A run by hand takes a `count` (empty: 2,000 in Kotlin, 500 in Swift; a count given applies to both), an `offset` (empty: the pinned seeds) and whether to run Swift. The conformance corpus checks that the two languages agree byte for byte on its fixtures, not on these random sources, so the weekly Swift run is what finds a bug only Swift has on them.

### Found so far

The first runs found one bug, fixed in both languages with three fixtures (`flowchart-layout/self-loop-label-past-the-top`, `flowchart-layout/self-loop-label-past-the-left`, `flowchart-subgraph/cluster-edge-label-past-the-left`): a self-loop's label, or the label of an edge between a subgraph and its own member, could reach past the diagram's left or top edge and be cut off.

The streaming check with the fast path off found a second, fixed in both languages with the fixture `state-stream/direction-across-lines`: while a state diagram's text ended in `direction L` or `accTitle`, the parser called a state named `direction` or `accTitle` complete, so a streaming view drew it and then lost it when the next text made the line a direction or a title. The state parser now holds such a line, as the ER and requirement parsers already did.

## Reviewing behaviour changes (fixture-diff)

**What it guards.** The conformance corpus (`conformance/fixtures/`) pins what both languages draw, and its regenerators rewrite the expected files when behaviour changes on purpose. A refactor that moves three flowchart nodes shows up as hundreds of lines of `scene.json`, which nobody can review by reading. `tools/fixture-diff` turns that diff into pictures: every fixture whose files changed, its `scene.json`, `layout.json` and `adapt.json` drawn before and after, and what changed element by element ("node:B moved by (0, 12)", "edge:A->B#0 rerouted", "palette: dark radar.axisColor #333333ff → #ccccccff"). It does not pass or fail anything: it makes an intended change easy to confirm and an unintended one hard to miss.

**How the pictures are made.** A small SVG writer (`tools/fixture-diff/scene-svg.mjs`, no dependencies) draws the scene ops following the Canvas and CoreGraphics renderers op for op, by hand rather than by calling them (see "What it does not show"): fill before stroke, alpha-0 and missing paints skipped, dashes, Sankey gradient strokes, rounded rects, ellipses, the light or dark palette, and text line by line at the measured baselines with spans, right-to-left lines, hyphens and turned labels. Markers, shadows and sticky bands are ordinary ops in the scene, so they are drawn too (the sticky header and column also get a dotted outline). The fixtures were measured with the test measurer (0.6 em a character), not a real font, so each text line is stretched or squeezed to its measured width: the boxes are exact, the glyph shapes are the browser's. A `layout.json` is drawn as a schematic (node boxes, cluster boxes, edge routes, label patches, ids). It never uses the platform renderers. The writer lists the scene format it knows (`SCENE_FORMAT` in `scene-svg.mjs`: op kinds, path commands and every field of ops, strokes, gradients, colours, text lines, spans and rotations); anything outside it is never dropped quietly: the picture gets a magenta dashed frame naming what was left out, and the change table and the pull request summary say "not drawn by fixture-diff: …".

**What it does not show.** fixture-diff sees only the conformance files, so a change to the platform renderers alone (`kotlin/merfolk-android` `SceneRenderer.kt`, `swift/Sources/MerfolkUIKit`) never changes a fixture and never appears in the report: those need the platform screenshot tests or a look on a device. Its pictures come from its own SVG writer and the test measurer, not from Canvas or CoreGraphics, and nothing compares the writer with the real renderers pixel by pixel; what keeps it in step with the scene format is the allow-list test below, which fails the moment a fixture uses an op, command or field the writer does not know. For flowcharts, `adapt.json` holds only the layout, so phone-width flowchart cases are drawn as layout schematics, not scenes.

### Running it locally

```sh
# Every fixture changed between the merge-base with main and the working tree (untracked files included):
node tools/fixture-diff/fixture-diff.mjs --open

# Between two revisions:
node tools/fixture-diff/fixture-diff.mjs --base main --head my-branch --open
```

The report is one self-contained HTML file (default `build/fixture-diff/fixture-diff.html`, ignored by git), grouped by family. Open a fixture to see its pictures. Each picture has three views. **Side by side** marks the changed elements: red for removed, green for added, amber for moved, resized or redrawn. **Pixel overlay** draws both pictures in one frame: red is only in the old picture, green only in the new one, amber is in both but different. It counts pixels that differ visibly apart from those that differ only slightly (a colour nudged by a step), and draws the slight ones amber too, so "0 visibly, 12,340 slightly" still shows where the change is. **Onion skin** puts the new picture over the old one with a slider. The scheme menu switches every picture between light, dark and both; a picture whose palette changed only in the scheme not chosen (a dark-only token, say) is drawn in both, with a line saying so. In `adapt.json` the cases are paired by viewport (width class, minimum text size, streaming, policy and prior), not by position, so adding one case to `viewports.json` shows that case as added and leaves the others alone. Below the pictures are the source and each changed file's diff, collapsed. `--summary FILE` writes the Markdown list the CI comment uses; `--json FILE` writes the list as JSON; `--max-pictures N` (default 5000, far above the corpus's roughly 400 drawable fixtures) and `--max-diff-lines N` (default 800) bound the page; when the picture limit leaves fixtures out, the report header and the summary say how many. All the changes since the corpus began (6,100 fixtures) make a 34 MB page in 5 seconds. `--help` lists everything.

The usual loop after a change to the core: run both regenerators, run fixture-diff, look at every family it lists, and commit the regenerated files only when each picture shows what you meant to change.

### The scene viewer

```sh
# Fixtures as they are now: one fixture, a family, or any directory of fixtures, in light and dark.
node tools/fixture-diff/fixture-diff.mjs view flowchart-layout/chain-long --open
node tools/fixture-diff/fixture-diff.mjs view sequence-scene --open

# Any Mermaid source, drawn by the Kotlin core as the conformance runner draws a fixture
# (lenient model, test measurer, neo-lite), unbounded or at a phone width:
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --open
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --width 320 --open
echo 'pie title Pets
  "Dogs" : 3
  "Cats" : 2' | node tools/fixture-diff/fixture-diff.mjs view --source - --open

# One picture as a standalone SVG:
node tools/fixture-diff/fixture-diff.mjs svg conformance/fixtures/radar-phone-fit/fit-chart/adapt.json --case 2 --dark > radar.svg
```

The viewer lists each fixture's elements (hover a row to find the element in the picture; hovering the picture names the element under the pointer) and the source's diagnostics. `--source` runs `./gradlew :merfolk-core:sceneDump` (a test-source entry point, `SceneDump.kt`, never published), so its first run pays for a Gradle start. With `--width` the source is planned for a viewport of that width as `adapt.json` does, adaptive unless `--policy asAuthored` or `--policy transcript` says otherwise; `--now MS` sets a Gantt chart's clock.

### On pull requests

`.github/workflows/fixture-diff.yml` runs on every pull request. Its first step checks whether the merge touches `conformance/fixtures/`, `tools/fixture-diff/` or the workflow; when it does, the job runs the tool's tests, builds the report for the pull request's merge commit against the base branch's tip (named after the pull request's head commit, with `--head-label`), and uploads `fixture-diff.html`, `summary.md` and `fixtures.json` as the **fixture-diff-report** artifact, kept 30 days. The run summary lists the changed fixtures. One comment on the pull request does the same, with the families, each fixture and a link to the run, and each push edits it, including a push that takes the last fixture change out, which turns it into "no expected output changed" (the workflow has no `paths` filter for this reason: GitHub would match the filter against the whole pull request and stop running it). No comment is posted while no fixture has ever changed, and none on a pull request from a fork, whose token cannot comment. To review, download the artifact from the run, unzip it and open `fixture-diff.html`.

### Updating expectations

There are none: fixture-diff only shows what the regenerators wrote (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`). Its own tests (`node --test tools/fixture-diff/test/fixture-diff.test.mjs`, about a second) check the SVG writer on every op kind, draw every scene, layout and adapt file in the corpus in both schemes, check that every op kind, path command and field in the corpus is in `SCENE_FORMAT`, pair adapt cases across inserted, removed and reordered viewports, and build a report in a scratch git repository. When `scene.json` gains an op, command or field, the corpus test fails (and the pull request workflow runs it, since fixtures changed): teach `scene-svg.mjs` to draw it, add it to `SCENE_FORMAT`, and add it to the first test's sample scene, which must use every listed entry.

### CI cost

About 30 seconds of Ubuntu time on a pull request that changes the corpus or the tool, and about 10 (a checkout and a one-second summary) on any other pull request: Node is on the runner image, and there is no Gradle, Android SDK or Xcode. It never runs on pushes to main and never on macOS.
