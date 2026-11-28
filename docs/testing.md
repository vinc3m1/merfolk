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
