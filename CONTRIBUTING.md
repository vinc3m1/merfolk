# Contributing to merfolk

Thank you for helping. Bug reports with a diagram source that shows the problem are the most useful thing of all: please include the source, the platform and view, and what Mermaid 12.2.0 draws for it ([mermaid.live](https://mermaid.live) pinned to 12.2.0 is enough). Security problems go through [SECURITY.md](SECURITY.md), not an issue. Everyone taking part follows the [code of conduct](CODE_OF_CONDUCT.md).

## Two implementations, one behaviour

merfolk is written twice: Kotlin (`kotlin/merfolk-core`, `merfolk-android`, `merfolk-compose`) for Android and Swift (`swift/Sources/MerfolkCore`, `MerfolkUIKit`, `MerfolkSwiftUI`) for iOS. The two cores must give byte-identical results, and the shared corpus in `conformance/` is what says so. So a change to behaviour is made in both, the same way:

1. **Kotlin first.** Change the Kotlin core, add or change conformance fixtures for the new behaviour, and regenerate the expected files (below).
2. **Then Swift, line by line.** Every core file names its twin at the top ("Port changes line by line to FlowParser.kt"); make the same change in the same place, so the two files keep reading alike. The Swift core must then pass the same fixtures without regenerating anything: if its regenerator changes a file, the two languages disagree.
3. **Both views.** A change a host can see goes into the Android views (View and Compose) and the iOS views (UIKit and SwiftUI), with tests on each.

Rules that keep the two cores agreeing, checked by CI:

- Layout and scene code uses `+ - * /` and `sqrt` only: no `sin`, `pow`, fused multiply-add or other library maths (`tools/check-float-ops.sh`). Geometry is compared exactly.
- Strings are handled as UTF-16 in both languages. Swift constructs that have made the cores disagree (dictionaries keyed by `String`, unstable sorts, `Int(Double)`, `Character`-based prefixes, case mapping) are flagged by `python3 tools/check-parity.py`; use the UTF-16 helpers it suggests, or annotate a line that is safe with `// parity: <why>`.
- No clock, locale, randomness or platform text API in the cores; the host passes the time and measures text.
- Swift: Swift 6 language mode; no `!`, `try!` or `as!`; checked indexing; no recursion on input (use an explicit stack), so a hostile input cannot overflow the stack. CI builds with Xcode 26.6, so avoid newer-only syntax.
- Kotlin: explicit API mode; the published modules compile at Kotlin 2.1 and depend on the Android floors in `kotlin/gradle/libs.versions.toml`, which are raised only on purpose.

Both cores have the same folders, so a file and its twin sit in the same place: each family in its own (`kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/families/pie/`, `swift/Sources/MerfolkCore/Families/Pie/`; every Kotlin file keeps the package `com.makeramen.merfolk.core`), the family registry at the top of the families folder, and the shared code in `api` (the entry point and what hosts get back), `parsing`, `layout` (with the Pele port in `layout/pele`), `scene`, `theme`, `text` and `runtime` (JavaScript's number and sort behaviour), capitalised in Swift (`Api`, `Parsing`, …). The tests follow: a family's unit tests in `families/<family>/` and its conformance hooks in `conformance/families/<family>/` (Swift: `Families/<Family>/`, `Conformance/Families/<Family>/`). `tools/ci/stages.yml` maps the folders to families so CI runs only what a change needs. When `ruby tools/ci/affected.rb --lint` reports that one family's file uses another family's code, either move the helper to a shared folder or record the use in the map. [tools/oracle/provenance.json](tools/oracle/provenance.json) says which upstream code (Mermaid, Pele and the libraries they use, at their pinned versions) each folder ports.

## The checks

[docs/testing.md](docs/testing.md) describes every check, where it runs and what it costs. In short:

| Check | Run it | When it fails |
|---|---|---|
| Kotlin unit tests, the corpus, invariants, ABI dump, lint | `cd kotlin && ./gradlew check` | fix the code, or update the expectation (below) |
| Swift unit tests, the corpus, invariants | `swift test` | the same |
| The two regenerators leave the corpus unchanged | `tools/ci/regen-clean.sh kotlin`, `tools/ci/regen-clean.sh swift` | regenerate, review, commit |
| Float ops, parity lint, the stage map | `tools/check-float-ops.sh`, `python3 tools/check-parity.py`, `ruby tools/ci/affected.rb --lint` | fix or annotate |
| Swift API dump | `tools/swift-api-dump.sh --check` | `--write` after an intended change |
| iOS build and view tests | `xcodebuild build -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator'`; the iOS tests in docs/testing.md | fix the code |
| Golden images | `./gradlew check` (Android); `MerfolkGoldenTests` on an iOS 26.2 simulator | re-record on purpose (below) |
| Fuzzers and the Kotlin-against-Swift differential | `tools/ci/fuzz-kotlin.sh`, `tools/ci/fuzz-swift.sh`, `python3 tools/xfuzz/xfuzz.py run` | a finding becomes a fixture and a fix |
| Performance and size gates | `./gradlew :merfolk-core:perfGate`, `swift run -c release MerfolkBench gate tools/perf`, `tools/size/android-size.py --check` | update the baseline only with a reason |
| README family table | `python3 tools/readme-families.py --check` | `--write` |
| Provenance manifest | `node tools/oracle/upgrade.mjs --check-manifest` | add a new folder to `tools/oracle/provenance.json` |

A pull request runs the jobs its files need (the stage map); add the `full-ci` label to run everything.

## Updating expectations

Expected outputs are committed, so every behaviour change shows in review. Update them only for a change you meant, and say why in the commit:

- **Conformance corpus**: `cd kotlin && ./gradlew :merfolk-core:regenFixtures`, then `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests` (which must change nothing further). Look at what changed with `node tools/fixture-diff/fixture-diff.mjs --open`, which draws every changed fixture before and after. A new fixture: conformance/README.md, "Adding a fixture".
- **Golden images**: Android `./gradlew :merfolk-android:rendererGoldens :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest -Pmerfolk.recordGoldens`; iOS `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1` on an iOS 26.2 simulator. Name the images and the reason in the commit.
- **Public API**: `cd kotlin && ./gradlew updateKotlinAbi` and `tools/swift-api-dump.sh --write` (with the Xcode in `swift/api/TOOLCHAIN`), and a line in CHANGELOG.md's Unreleased section for every change to the public API.
- **Performance work units**: `./gradlew :merfolk-core:perfGate -Pperf.update` or `swift run -c release MerfolkBench gate tools/perf update`; both languages must then agree on `tools/perf/work-units.tsv`. **Sizes**: `tools/size/android-size.py --update`, `tools/size/ios-size.sh --update`.

## Commits and pull requests

- Small commits, one logical change each, with a message that says what changed and why.
- Behaviour changes in both languages in the same pull request, with fixtures; user-visible changes in CHANGELOG.md.
- Decisions and designs go in `docs/decisions/` and `docs/design/`, with the date and time they were written.

## Licence

Unless you say otherwise, a contribution you submit for inclusion is dual licensed under the MIT and Apache-2.0 licences, as merfolk is (see the README). Code ported from another project needs a licence compatible with both, a header naming its source, and an entry in THIRD_PARTY_NOTICES.md.
