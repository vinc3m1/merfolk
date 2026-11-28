# Testing

How merfolk is kept from breaking, layer by layer. Each section is one layer: what it guards, how to run it, how to update its expectations, and what it costs in CI.

- **Date**: 2026-11-27T18:45-08:00 (the cross-language differential section)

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
