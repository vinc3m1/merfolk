# Testing

What checks merfolk, where each check runs, how to run it and how to update its expectations. The goal is a net strong enough to refactor either language freely: every layer below fails loudly when a feature breaks.

- **Date**: 2026-11-27T16:32-08:00 (CI: stage-aware selection, the Swift core on Linux, device tests on every change, the nightly workflow)
- **Revised**: 2026-11-27T19:00-08:00 (one document for the whole safety net: the overview table; golden images, the Kotlin-against-Swift differential, invariant tests for every family and fixture-diff folded into the stage-aware CI and the nightly workflow)

## Overview

Where it runs: **PR** is a pull request whose changed files need it (the stage map, below); **main** is every push to main, the nightly full CI run and any `full-ci` run, which run everything; **nightly** is `.github/workflows/nightly.yml`; **on demand** is by hand. Nothing runs monthly yet. Minutes are per run on GitHub's hosted runners, estimated from local timings (the first real runs will tell); macOS minutes are billed at 10 times the Linux rate.

| Layer | What it guards | Where it runs | CI minutes (Linux / macOS) | Updating expectations |
|---|---|---|---|---|
| Unit tests, both cores | each component's own rules | PR (core code), main | inside the core jobs | edit the test |
| Conformance corpus (~6,150 fixtures) | parse, model, layout, scene, streaming, phone fit and estimate output of both cores, byte for byte the same files, geometry exact | PR (scoped to the changed families), main | Kotlin core job ~8, Swift core job ~13 (with everything below marked "core jobs") | both regenerators, review the diff (fixture-diff) |
| Regenerators leave git clean | the committed corpus is exactly what each language writes | PR (core code, fixtures), main | in the core jobs | run the regenerator, commit |
| Scene digests (~4,900 harvested Mermaid diagrams) | real-diagram scenes of every family, phone width and unbounded | PR, main (core jobs) | in the core jobs | the regenerators rewrite `scene-digests.json` |
| Mermaid oracle | every recorded verdict still what Mermaid 12.2.0 says | PR (`tools/oracle/**`), main, nightly | ~10 / 0 | `tools/oracle` (its README) |
| Float-ops check and parity lint | no transcendental maths or FMA in either core; no Swift construct known to make the cores disagree | every run (stage-map job) | <0.5 / 0 | fix the code or annotate why it is safe |
| ABI and API dumps | the public API of every module, Kotlin and Swift | PR (core, Android, iOS code), main | in the core, Android and iOS jobs | `./gradlew updateKotlinAbi`, `tools/swift-api-dump.sh --write` |
| Invariant tests (21 families) | properties of every diagram on seeded random sources: no overlap, edges on outlines, ids, accessibility, hit testing, determinism, streaming, phone fit, themes | PR and main (50 sources a family, in the core jobs); nightly (2,000 Kotlin, 500 Swift, new seeds) | per change in the core jobs; nightly ~7 + ~10 / 0 | none recorded; a failure is a bug or a changed rule |
| Kotlin-against-Swift differential | both cores agree on generated diagrams, every stage | PR and main (smoke: 1,000 inputs, the changed families); nightly (15 minutes, a new seed) | smoke ~3 plus ~0.5 in the Swift core job; nightly ~25 / 0 | none: they must agree; a divergence becomes a fixture and a fix |
| Fuzzers (Jazzer, MerfolkFuzz) | no crash, hang or failed check on hostile input | PR (smoke, the fuzzers), main; nightly (20 minutes each, corpus kept) | smoke ~4 + ~5; nightly ~25 + ~30 / 0 | a finding becomes a `fuzz-regressions` fixture |
| Golden images, Android | the renderer (frozen scenes in `conformance/render/`) and the views, scene to pixels | PR (renderer, views, core, the goldens), main | ~6 alone, ~3 inside the Android job / 0 | `-Pmerfolk.recordGoldens` |
| Golden images, iOS | the same on iOS 26.2 | PR (renderer, views, the goldens), main | 0 / ~3 inside the iOS job | `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1` |
| Android modules | lint, JVM unit tests, publishing dry run | PR (Android code, Kotlin ABI), main | ~13 / 0 | edit the test |
| Android instrumented tests | the views and the demo on an API 34 emulator | PR (Android code), main | ~6 / 0 | edit the test |
| iOS tests | Simulator builds (debug, release), MerfolkUIKitTests, the demo's UI tests | PR (iOS code), main | 0 / ~25 | edit the test |
| fixture-diff report | nothing fails: before and after pictures of every changed fixture, for review | every pull request (report only when fixtures changed) | ~0.5 / 0 | none |
| Benchmark | speed and memory, recorded as artifacts | nightly | ~10 + ~10 / 0 | none (docs/research/2026-11-22-performance.md) |
| Swift core on macOS | Apple's toolchain and Foundation agree with Linux | nightly | 0 / ~5 | none |

Totals, estimated: a typical pull request on one family's core code is about 31 Linux and 0 macOS minutes; one on the iOS renderer about 1 Linux and 27 macOS; a full run (every push to main, the weekly CI run on Mondays, `full-ci`) about 69 Linux and 28 macOS; the nightly workflow about 130 Linux and 5 macOS. The section "What CI costs" has the breakdown.

## CI and stage-aware selection

Two workflows: `.github/workflows/ci.yml` (every pull request, every push to main, a nightly full run at 09:00 UTC, and on demand) and `.github/workflows/nightly.yml` (the slow checks, at 10:00 UTC and on demand).

### The CI jobs

| Job (check name) | What it guards | Runner | Runs when (pull requests) |
|---|---|---|---|
| Stage map (what this change runs) | Picks the jobs below; the float-ops check (`tools/check-float-ops.sh`), the parity lint (`tools/check-parity.py`); the stage map's guards | Linux | always |
| Kotlin core (unit tests, conformance, ABI) | `:merfolk-core:check` (unit tests, invariant tests, the conformance corpus, the scene digests, the ABI dump, the bench compiled), the Jazzer harness compiled, the Kotlin regenerator leaves the corpus unchanged | Linux | core code, core tests, fixtures, the Kotlin ABI dump, the renderer's test set |
| Differential smoke inputs (Kotlin) | 1,000 generated inputs of the changed families (seed 1) and their Kotlin digests, for the Swift core job | Linux | core code, core tests, the differential's tools, Kotlin's fuzz source set |
| Swift core on Linux (unit tests, conformance, API, differential smoke) | `swift build --build-tests`, `swift test` (MerfolkCore's unit and invariant tests, the corpus, the scene digests), MerfolkCore's API dump (normalised), the Swift regenerator leaves the corpus unchanged, the differential smoke's Swift half, `swift build -c release` | Linux (`swift:6.3.3-noble`) | as the Kotlin core job, plus the Swift API dump |
| Android modules (lint, unit tests, golden images, ABI, publishing) | `:merfolk-android:check :merfolk-compose:check :demo:check` (the golden images among them) and the publishing dry run; with only `golden_android` set, just the golden-image tests | Linux | Android library or demo code, the Kotlin ABI dump; core code, the Android goldens or the renderer's test set (goldens only) |
| Android instrumented tests (API 34 emulator) | `connectedDebugAndroidTest` of merfolk-android and of the demo | Linux (KVM) | Android library code (both), demo code (the demo's) |
| iOS (Simulator builds, UIKit tests, golden images, API dump, demo) | Debug and Release Simulator builds, MerfolkUIKitTests and MerfolkGoldenTests on an iOS 26.2 simulator, the three-module API dump, the demo build and its UI tests | macOS | UIKit/SwiftUI code (all), the demo (its build and UI tests), the Swift API dump; the iOS goldens or the renderer's test set (goldens only) |
| Mermaid oracle (re-verify every recorded verdict) | `tools/ci/oracle-verify.sh` (below) | Linux | `tools/oracle/**` |
| Fuzz smoke (Kotlin, Jazzer) | both targets for 15 s, findings triaged (below) | Linux | the fuzzers |
| Fuzz smoke (Swift, MerfolkFuzz) | the harness self-test, both targets for 30 s, findings triaged | Linux (`swift:6.3.3-noble`) | the fuzzers |
| Fixture diff report | the before-and-after report of changed fixtures and its pull request comment (section "Reviewing behaviour changes") | Linux | every pull request; the tool's tests and the upload only when fixtures or the tool changed |

Pushes to main, the nightly run and manual runs run every job (the fixture diff report only runs on pull requests).

### How a pull request's jobs are chosen

The `changes` job runs `ruby tools/ci/affected.rb --base origin/<base>`, which takes `git diff --name-only origin/<base>...HEAD` and maps each file with [`tools/ci/stages.yml`](../tools/ci/stages.yml): the first rule whose globs match wins, and the union of the matched rules' jobs runs. The run summary has a table of every job flag, whether it ran, and why (which rule, for which family); a skipped job shows as skipped, which branch protection counts as passing.

| A change to | Runs |
|---|---|
| shared core code (`Theme`, `Scene`, the Pele layout, `FlowConfig`, …; `shared_stems` in the map) | both core jobs on every family, both regenerators, the differential smoke on every family, the Android golden images |
| one family's core code, in either language (`Pie*.kt`, `PieScene.swift`, `PieConformance.kt`, …) | both core jobs on that family and the families that use its code (`uses:`), both regenerators, the differential smoke on those families, the Android golden images |
| core tests and test support (`kotlin/merfolk-core/src/test/**`, `swift/Tests/MerfolkCoreTests/**`) | both core jobs on every family, both regenerators, the differential smoke |
| `conformance/fixtures/<family folder>/**` | both core jobs on that family (and its users), the fixture-diff report |
| `conformance/fixtures/{test-measurer,theme,diagram-family,fuzz-regressions}/**` | both core jobs on the shared fixtures only, the fixture-diff report |
| `conformance/render/**`, `kotlin/merfolk-core/src/testFixtures/**`, `swift/TestSupport/**` (the renderer's test set and the scene.json readers) | both core jobs (the readers' round trip, shared fixtures only), the golden images on both platforms |
| `kotlin/merfolk-android/src/test/goldens/**`, `kotlin/merfolk-compose/src/test/goldens/**` | the Android golden images |
| `swift/Goldens/**`, `swift/Tests/MerfolkGoldenTests/**` | the iOS golden images |
| `kotlin/merfolk-android/**`, `kotlin/merfolk-compose/**` | Android modules, both instrumented suites, Android golden images; not the core corpus |
| `swift/Sources/MerfolkUIKit/**`, `MerfolkSwiftUI/**`, `swift/Tests/MerfolkUIKitTests/**` | the iOS job with its demo and golden images; not the core corpus |
| `kotlin/demo/**`, `swift/Demo/**` | that platform's demo tests |
| `tools/oracle/**` | the oracle check |
| `tools/fuzz/**`, `swift/Fuzz/**` | both fuzz smokes |
| `kotlin/merfolk-core/src/fuzz/**` (Jazzer's harness and the differential's generator) | both fuzz smokes, the differential smoke |
| `tools/xfuzz/**` | the differential smoke (and the Swift core job that runs its Swift half) |
| `tools/fixture-diff/**` | the fixture-diff tests and report |
| `docs/**`, any `*.md` (except `conformance/diagnostics.md`, which the tests read), `tools/layout-bakeoff/**`, `tools/render-cases.sh` | nothing but the stage map (and the fixture diff report's comment) |
| `.github/**`, build files, `Package.swift`, `tools/ci/**` (the map itself), or any path no rule matches | everything |

**Families.** A family rule adds its family to `MERFOLK_FAMILIES` (for example `pie,gantt`), which both conformance runners, both scene-digest suites and the differential's generator read: they run that family's fixtures (folders `mermaid-<family>`, `<family>-*`, `class-diagram` for class) plus the shared fixtures, and the `pendingIn` rule still holds for every fixture that runs, so a pending marker that would flip still fails. `all` or unset runs every fixture; `none` runs the shared ones only (the differential smoke then generates every family). An unknown name fails the run. Locally: `MERFOLK_FAMILIES=pie swift test`, `cd kotlin && MERFOLK_FAMILIES=pie ./gradlew :merfolk-core:test`. Only the corpus, the digests and the smoke's inputs are scoped; the unit and invariant tests always run in full.

**Guards** (`ruby tools/ci/affected.rb --lint`; the `changes` job runs them every time):

- every core source file must belong to a family (by its name: `families:` in the map) or be named in `shared_stems`. One that is not is a warning, and a change to it runs everything;
- a family's file (sources and tests) must not use a type, top-level function or property that only another family declares, unless the map's `uses:` says so; that is an error. With `uses: {radar: [pie, xychart]}`, a change to pie or xychart also runs radar's fixtures. On 2026-11-27 the guard found such uses in seventeen families (helpers such as `FlowParser.jsTrim`, `PieParser.attributeQuotes`, `PieScene.displayText`, `PieTrig`, `SequenceLexer.encodedView`, `ErParser.heldWordEnd`, the mindmap lexer's tokens, `LayoutFlowchart`), recorded in the map; moving those helpers to shared files would let changes to flowchart, pie and others run fewer families. During this integration it caught two new ones (the Gantt title fix's use of pie's `displayText`, the state streaming fix's use of the ER parser);
- `job_requires:` names job flags that only work with another: every rule with `xfuzz` must also have `core_swift`, since the Swift core job runs the smoke's Swift half. A rule that breaks it is a map error.

**Forcing a full run on a pull request**: add the `full-ci` label (that starts a full run at once), or put `[full-ci]` in the pull request title or the head commit's message (it applies from the next push), or run the CI workflow from the Actions tab on the branch ("Run workflow"). Adding any other label re-runs the same selection (the `labeled` event cannot be filtered by name without risking a skipped run that hides an earlier failure).

**New jobs**: gate them with `needs: changes` and `if: needs.changes.outputs.<flag> == 'true'`, add the flag under `jobs:` in the map (and to the `changes` job's `outputs:`) if it is new, and add the paths that should run it. A job that must report on every pull request (as the fixture diff does) runs on `!cancelled() && needs.changes.result == 'success'` and gates its steps on the flag instead.

**Trying the map**: `ruby tools/ci/affected.rb --files kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/PieScene.kt` prints the table for those paths; `--base origin/main` for your branch.

**Changing the map**: a new family adds its name and file patterns under `families:` (and its fixture folders follow the naming rule); a new shared file adds its name to `shared_stems`; when the guard reports a cross-family use, either move the helper to shared code or add the `uses:` entry. Run `--lint` after.

### The Swift core on Linux

MerfolkCore imports no Foundation (only Synchronization), so its unit and conformance tests run in the official `swift:6.3.3-noble` container, Swift 6.3.3 being the compiler of the macOS image's Xcode (26.6) and so the oldest the package is built with. macOS runs only what needs the iOS SDK. The tests may use Foundation (swift-corelibs-foundation on Linux) but not Apple-only frameworks: the differential's digests use a SHA-256 in the test target (`Sha256.swift`, checked against FIPS 180-4's examples) because CryptoKit is not on Linux. The fuzzer builds on Linux too (`swift/Fuzz/MerfolkFuzz`), and the nightly workflow runs MerfolkCore's tests on macOS once a night as a cross-check. The image has no Python; the jobs that run `tools/xfuzz/xfuzz.py` there install it with apt. Locally:

```sh
docker run --rm -v "$PWD":/src:ro swift:6.3.3-noble bash -c \
  'cp -r /src /work && cd /work && rm -rf .build && swift build --build-tests && swift test --skip-build'
```

### The Swift API dump on CI

`swift/api/` is made with the Xcode in `swift/api/TOOLCHAIN` (27.2); CI's image has 26.6, and the check used to skip there. `tools/swift-api-dump.sh --check` now compares a normalised form when the recorded Xcode is not installed: import lines dropped, module-qualified names in one spelling (Swift 6.4 writes `Swift::String`, 6.3 `Swift.String`), no `@objc` on `deinit`. MerfolkCore built on Linux with Swift 6.3.3 and 6.4.2 matches the committed iOS interface in that form, so the Linux core job checks MerfolkCore's API on every core change. The iOS job checks all three modules with `--base <merge base or previous commit>`: if the normalised forms still differ, the script builds the base revision with the same Xcode; the same interface there means the difference is the toolchain's (a warning), a different one means the API changed, and the check passes only if `swift/api/` shows the same declarations added and removed. To update: `tools/swift-api-dump.sh --write` with Xcode 27.2, and commit `swift/api/`.

### The regenerators leave the corpus unchanged

`tools/ci/regen-clean.sh kotlin` and `tools/ci/regen-clean.sh swift` run each regenerator (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`; both rewrite the scene digests too) and fail with the diff if anything under `conformance/` changed. The regenerators write byte for byte and keep the oracle's `pendingIn` markers in step, so this catches drift the runners might let through. Each core job runs its language's (20 s and 50 s locally). To fix a failure, run the regenerator, review the diff (fixture-diff), and commit it.

### Android instrumented tests

`reactivecircus/android-emulator-runner` on Linux with KVM: API 34, the `aosp_atd` (Automated Test Device) x86_64 image, made for headless CI (no Play apps or background services), with the SwiftShader GPU, animations off, a Pixel 6 screen (1080x2400 at 420 dpi, as on the local emulators; without a profile the AVD is 320x640 at 160 dpi and the gesture tests' touches miss the app's window) and a 3 GB data partition. minSdk is 24, but ATD images start at API 30, and one API level keeps the job short. API 24 to 33 behaviour is not on CI: run the instrumented tests on an API 24 emulator before a release. The job first deletes toolchains it never uses (.NET, GHC, Swift, CodeQL, PowerShell, Chromium, the Azure CLI: about 16 GB): the runner image leaves about 14 GB free, and after a cold Gradle build only 2.7 GB were left, too little for the emulator's data partition, so it never started. The emulator cold-boots every run (30 to 45 s, `-no-snapshot`): a cached snapshot is refused because the action rewrites the AVD's `config.ini` at each launch ("different AVD configuration"), so a cache would only add a 1.2 GB upload. The APKs are built before the emulator starts. `RenderPerfTest` (render timings to logcat, not a check) is left out on CI with `notClass`. On 2026-11-27 the 86 tests (30 in merfolk-android, 56 in the demo, the two `ZoomScreenshots` skipped unless asked for) passed on a local API 34 ATD emulator, headless with SwiftShader, in 1 min 47 s with a warm Gradle cache; they passed again on the integrated branch. On 2026-11-28 they passed on CI (ubuntu-latest, 2 cores): 85 tests, 30 and 55 without `RenderPerfTest`, in a 5 min 42 s job with a warm Gradle cache (the emulator step 4 min: SDK and AVD set-up, a 42 s boot, the tests 1 min 58 s); a cold Gradle cache adds about 5 min to the build. Locally, on your own emulator:

```sh
cd kotlin && ANDROID_SERIAL=emulator-5600 ./gradlew :merfolk-android:connectedDebugAndroidTest :demo:connectedDebugAndroidTest
```

### iOS tests

The iOS job runs MerfolkUIKitTests and MerfolkGoldenTests (`xcodebuild test -scheme Merfolk-Package -only-testing:MerfolkUIKitTests -only-testing:MerfolkGoldenTests`, about 90 s locally) and the demo's UI tests (`xcodebuild test -project swift/Demo/MerfolkDemo.xcodeproj -scheme MerfolkDemo`, 12 tests, about 10 minutes locally, more than half of it `testAListOfDiagramsScrollsAndRowsPanWithoutFights`) on an iPhone simulator of the iOS version in `swift/Goldens/RUNTIME` (26.2); without goldens to check, any iPhone simulator will do. Result bundles and golden differences are uploaded when a step fails.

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
| Differential (Kotlin against Swift, Linux) | `tools/xfuzz/xfuzz.py run --minutes 15`: rounds of 5,000 generated inputs, both cores in the Swift container with a JDK (the Gradle build configures without an Android SDK), a seed from the date | ~25 min Linux |
| Invariants (Kotlin, deep) | 2,000 sources a family, the seeds moved by the run number | ~7 min Linux |
| Invariants (Swift, deep, Linux) | 500 sources a family, the same seeds as Kotlin's | ~10 min Linux |
| Mermaid oracle | `tools/ci/oracle-verify.sh`: `npm ci --ignore-scripts` of mermaid@12.2.0 and jsdom from `tools/oracle`'s lockfile outside the repo, then `verify.mjs` re-records all 5,889 fixtures with a verdict and fails on any verdict or `mermaid-db.json` change (5 min locally; Node needs `--stack-size=3900`, which the script sets) | ~10 min Linux |
| Benchmark (Kotlin, Swift) | the bench's `time`, `cold` and `memory` modes (docs/research/2026-11-22-performance.md), TSVs and logs uploaded as artifacts; Swift on Linux | ~10 min Linux each |
| Swift core on macOS | `swift test` and the fuzz harness build with Apple's toolchain | ~5 min macOS |

Run it on demand from the Actions tab ("Nightly", "Run workflow"), with the fuzz minutes, the differential's minutes, seed and families, and the invariant tests' count and seed offset as inputs.

### What CI costs

Estimates from local timings and the runners' usual speed; the first real runs will tell. macOS minutes bill at 10x.

| Run | Linux min | macOS min |
|---|---|---|
| A docs-only pull request | ~1 (the stage map, the fixture diff comment) | 0 |
| A pull request on one family's core code (the typical one) | ~31: Kotlin core ~8, Swift core with the smoke's Swift half ~13, smoke inputs ~3, Android golden images ~6, the rest ~1 | 0 |
| A pull request on shared core code | ~35 | 0 |
| A pull request on fixtures only | ~22 (both core jobs, the fixture diff report) | 0 |
| A pull request on the Android renderer | ~20 (Android modules with goldens ~13, instrumented tests ~6) | 0 |
| A pull request on the iOS renderer or views | ~1 | ~27 (builds ~6, UIKit and golden tests ~4, API dump ~3 to 6, demo UI tests ~10) |
| A full run: every push to main, the weekly CI run (Mondays), `full-ci` | ~63 | ~28 |
| The nightly workflow | ~130 | ~5 |

The differential's nightly run and the deep Swift invariants run on Linux: on macOS they would have cost about 250 and 80 billed minutes a week more. The nightly pair (ci.yml's full run and nightly.yml) is about 200 Linux and 33 macOS minutes a night, the macOS ones nearly all the full CI run's iOS job.

### Protecting main once the repository is public

Make these CI checks required (Settings, Branches, the rule for `main`, "Require status checks to pass"); a check its job skipped counts as passing:

- `Stage map (what this change runs)` (required above all: if it fails, the jobs after it are skipped, and skipped would pass)
- `Kotlin core (unit tests, conformance, ABI)`
- `Differential smoke inputs (Kotlin)`
- `Swift core on Linux (unit tests, conformance, API, differential smoke)`
- `Android modules (lint, unit tests, golden images, ABI, publishing)`
- `Android instrumented tests (API 34 emulator)`
- `iOS (Simulator builds, UIKit tests, golden images, API dump, demo)`
- `Mermaid oracle (re-verify every recorded verdict)`
- `Fuzz smoke (Kotlin, Jazzer)`
- `Fuzz smoke (Swift, MerfolkFuzz)`

Not the `Fixture diff report` (it reports, it does not judge). Also require branches to be up to date before merging (the stage map compares with the base branch), and do not require the nightly workflow's jobs: they run on main, not on pull requests. Renaming a job renames its check: update the rule with it.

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

**In CI** the stage map's `golden_android` and `golden_ios` flags run them: a renderer or view change,
a golden image, the renderer's test set or the scene.json readers set both platforms' flags (the
renderer's own platform only, for a renderer change); a core change sets `golden_android`, since the
view goldens cross the core (Android's run on Linux; iOS's would cost macOS minutes for what the
corpus already pins byte for byte in both languages). With only the flag set, the Android modules job
runs just `:merfolk-android:rendererGoldens` and the two modules' `golden` test packages, and the iOS
job just `MerfolkGoldenTests`.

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

**CI cost.** Inside the Android modules job (Linux): locally about 35 s for the renderer goldens and
90 s for the view and Compose ones, so about 3 runner minutes, plus a cached 210 MB Robolectric jar;
about 6 minutes when the job runs the goldens alone (setup and compiling included). Inside the iOS job
(macOS): the golden target builds and runs beside the UIKit tests on the same simulator, about 50 s of
tests locally, an estimated 2 to 3 runner minutes (20 to 30 billed minutes at macOS's 10x), only when
the iOS job runs.

## Kotlin and Swift agree: the differential, scene digests, exact geometry, parity lint

The two cores must give byte-identical results (conformance/README.md). Four checks hold them to it beyond the hand-written fixtures.

| Check | Guards | Where it runs | Cost |
|---|---|---|---|
| Exact geometry | every decimal of `measure`, `layout`, `scene`, `adapt` and `estimate` fixtures equal to the thousandth (it was ±0.002, which hid drift; the measured difference was 0.000) | `./gradlew check`, `swift test`, both core jobs | none |
| Scene digests | the scenes of all ~4,900 harvested Mermaid diagrams (`mermaid-<family>/scene-digests.json`), at a phone's width class and unbounded, in both languages: real-diagram geometry for every family, where those fixtures checked only the parse | `./gradlew check`, `swift test`, both core jobs (scoped by `MERFOLK_FAMILIES`) | about 4 s in Kotlin; 8 to 16 s in Swift debug (10-core Mac), perhaps 30 s on the Linux runner |
| Differential smoke | seed 1's 1,000 generated diagrams of the changed families (every family for shared code) through every stage in both languages, every stage's digest equal | pull requests and main: the `xfuzz-inputs` job (Linux) makes the inputs and Kotlin digests, the Linux Swift core job compares them after its tests with the debug build it already has | Linux: about 3 minutes for `xfuzz-inputs` (setup and compiling the core, its tests and the fuzz source set; the run is about 10 s), under a minute in the Swift core job (installing Python, 8 s of dumps). The Swift core job waits for `xfuzz-inputs` to start (it finishes well before the other long jobs); the macOS job waits for nothing |
| Differential nightly | 15 minutes (tens of thousands of inputs, a seed from the date) | `nightly.yml`'s `differential` job, Linux (the Swift container with a JDK); dispatch inputs `xfuzz_minutes`, `xfuzz_seed`, `xfuzz_families` | about 25 Linux minutes a night |
| Parity lint | Swift constructs that have made the cores disagree (String-keyed maps, unstable sorts, `Int(Double)`, Character-based prefixes, case mapping), each fixed or annotated `// parity: <why>` | `python3 tools/check-parity.py`, the stage-map job (every run) | under a second |
| Float ops | no transcendental maths or fused multiply-add in either core: every source file, with an opt-out list (none today) | `tools/check-float-ops.sh`, the stage-map job (every run) | under a second |

Run them locally:

```sh
cd kotlin && ./gradlew :merfolk-core:test        # exact geometry and scene digests (Kotlin)
swift test                                       # the same (Swift)
python3 tools/xfuzz/xfuzz.py run --minutes 30    # the differential (Java and Swift on one machine)
python3 tools/check-parity.py
tools/check-float-ops.sh
```

`MERFOLK_FAMILIES=flowchart,pie` limits the scene digests (both runners, both regenerators) and the differential's inputs to those families, for stage-aware CI selection; `all` or unset is every family, and `none` no digests (the generator then refuses: CI's smoke turns `none` into `all`).

Updating expectations:

- Scene digests change with any scene of a harvested diagram. The regenerators (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`) rewrite them; both in turn must leave the tree unchanged. A digest says only that a scene changed: `python3 tools/xfuzz/xfuzz.py replay conformance/fixtures/<name>` shows both languages' full scenes of that fixture, and the review tooling's fixture diff shows the scene.
- The differential has no expectations: Kotlin and Swift must simply agree. A divergence is kept with both languages' JSON and the differing paths; `xfuzz.py minimise` shrinks it, and it becomes a conformance fixture and a fix in the wrong language (tools/xfuzz/README.md, which also lists what it has found).
- A parity-lint hit is fixed with the UTF-16 helpers (`utf16HasPrefix`, `utf16Split`, `[[UInt16]: ...]` keys, `Planner.RequestKey`, `StableSort`, `ganttInt`), or annotated with the reason it is safe.

## Invariant tests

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

- **Per change** (inside the core jobs' `./gradlew check` and `swift test` steps, never scoped by family): about 7 to 14 seconds of the Kotlin job, and about 95 CPU-seconds of the Swift job (about 16 seconds on an 18-core Mac, perhaps 30 seconds on the 4-core Linux runner). Streaming every other source with the fast path off is most of the rise from the first version's 50 CPU-seconds.
- **Nightly** (`nightly.yml`'s `invariants-kotlin` and `invariants-swift` jobs, both Linux): 2,000 sources a family in Kotlin, about 4 minutes of tests (about 7 with setup), and 500 a family in Swift in the Swift container, about 10 minutes with the build; each night from new seeds (the offset is the run number, so the run is never a build-cache hit). The conformance corpus checks that the two languages agree byte for byte on its fixtures, not on these random sources, so the Swift run is what finds a bug only Swift has on them. A run by hand takes `invariant_count` (empty: 2,000 in Kotlin, 500 in Swift; a count given applies to both) and `invariant_offset` (empty: the pinned seeds).

### Found so far

The first runs found one bug, fixed in both languages with three fixtures (`flowchart-layout/self-loop-label-past-the-top`, `flowchart-layout/self-loop-label-past-the-left`, `flowchart-subgraph/cluster-edge-label-past-the-left`): a self-loop's label, or the label of an edge between a subgraph and its own member, could reach past the diagram's left or top edge and be cut off.

The streaming check with the fast path off found a second, fixed in both languages with the fixture `state-stream/direction-across-lines`: while a state diagram's text ended in `direction L` or `accTitle`, the parser called a state named `direction` or `accTitle` complete, so a streaming view drew it and then lost it when the next text made the line a direction or a title. The state parser now holds such a line, as the ER and requirement parsers already did.

Open: with 300 sources a family and `MERFOLK_INVARIANT_OFFSET=11`, sequence source #241 fails "geometry is finite and on the canvas": a long message label from the third participant back to the first (inside an `opt` and a `rect`, the participants in a `box`, `autonumber` on) reaches past the canvas's right edge (`message:3` ends at 839.3 on a 794.2-wide canvas). Not yet triaged against Mermaid's own sizing; the nightly run will hit such sources.

## Reviewing behaviour changes (fixture-diff)

**What it guards.** The conformance corpus (`conformance/fixtures/`) pins what both languages draw, and its regenerators rewrite the expected files when behaviour changes on purpose. A refactor that moves three flowchart nodes shows up as hundreds of lines of `scene.json`, which nobody can review by reading. `tools/fixture-diff` turns that diff into pictures: every fixture whose files changed, its `scene.json`, `layout.json` and `adapt.json` drawn before and after, and what changed element by element ("node:B moved by (0, 12)", "edge:A->B#0 rerouted", "palette: dark radar.axisColor #333333ff → #ccccccff"). It does not pass or fail anything: it makes an intended change easy to confirm and an unintended one hard to miss.

**How the pictures are made.** A small SVG writer (`tools/fixture-diff/scene-svg.mjs`, no dependencies) draws the scene ops following the Canvas and CoreGraphics renderers op for op, by hand rather than by calling them (see "What it does not show"): fill before stroke, alpha-0 and missing paints skipped, dashes, Sankey gradient strokes, rounded rects, ellipses, the light or dark palette, and text line by line at the measured baselines with spans, right-to-left lines, hyphens and turned labels. Markers, shadows and sticky bands are ordinary ops in the scene, so they are drawn too (the sticky header and column also get a dotted outline). The fixtures were measured with the test measurer (0.6 em a character), not a real font, so each text line is stretched or squeezed to its measured width: the boxes are exact, the glyph shapes are the browser's. A `layout.json` is drawn as a schematic (node boxes, cluster boxes, edge routes, label patches, ids). It never uses the platform renderers. The writer lists the scene format it knows (`SCENE_FORMAT` in `scene-svg.mjs`: op kinds, path commands and every field of ops, strokes, gradients, colours, text lines, spans and rotations); anything outside it is never dropped quietly: the picture gets a magenta dashed frame naming what was left out, and the change table and the pull request summary say "not drawn by fixture-diff: …".

**What it does not show.** fixture-diff sees only the conformance files, so a change to the platform renderers alone (`kotlin/merfolk-android` `SceneRenderer.kt`, `swift/Sources/MerfolkUIKit`) never changes a fixture and never appears in the report: the golden images (above) catch those, and their differences are uploaded as images. Its pictures come from its own SVG writer and the test measurer, not from Canvas or CoreGraphics, and nothing compares the writer with the real renderers pixel by pixel; what keeps it in step with the scene format is the allow-list test below, which fails the moment a fixture uses an op, command or field the writer does not know. For flowcharts, `adapt.json` holds only the layout, so phone-width flowchart cases are drawn as layout schematics, not scenes.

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

CI's `fixture-diff` job (`.github/workflows/ci.yml`) runs on every pull request, after the stage map. When the stage map's `fixture_diff` flag is set (the pull request touches `conformance/fixtures/` or `tools/fixture-diff/`, or it is a full run), the job runs the tool's tests, builds the report for the pull request's merge commit against the base branch's tip (named after the pull request's head commit, with `--head-label`), and uploads `fixture-diff.html`, `summary.md` and `fixtures.json` as the **fixture-diff-report** artifact, kept 30 days. The run summary lists the changed fixtures. One comment on the pull request does the same, with the families, each fixture and a link to the run, and each push edits it, including a push that takes the last fixture change out, which turns it into "no expected output changed" (the job runs whatever the stage map says for this reason: a skipped job would leave the comment saying fixtures changed). No comment is posted while no fixture has ever changed, and none on a pull request from a fork, whose token cannot comment. To review, download the artifact from the run, unzip it and open `fixture-diff.html`.

### Updating expectations

There are none: fixture-diff only shows what the regenerators wrote (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`). Its own tests (`node --test tools/fixture-diff/test/fixture-diff.test.mjs`, about a second) check the SVG writer on every op kind, draw every scene, layout and adapt file in the corpus in both schemes, check that every op kind, path command and field in the corpus is in `SCENE_FORMAT`, pair adapt cases across inserted, removed and reordered viewports, and build a report in a scratch git repository. When `scene.json` gains an op, command or field, the corpus test fails (and the pull request job runs it, since fixtures changed): teach `scene-svg.mjs` to draw it, add it to `SCENE_FORMAT`, and add it to the first test's sample scene, which must use every listed entry.

### CI cost

About 30 seconds of Ubuntu time on a pull request that changes the corpus or the tool, and about 10 (a checkout and a one-second summary) on any other pull request: Node is on the runner image, and there is no Gradle, Android SDK or Xcode. It never runs on pushes to main and never on macOS.
