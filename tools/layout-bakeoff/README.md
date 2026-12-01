# Layout bake-off harness

Scripts used for the [2026-11-15 layout bake-off](../../docs/research/2026-11-15-layout-bake-off.md). They lay the same graphs out with Pele, pele-rs, dugong and elkjs, then score crossings, edge length, nesting, overlaps, edges through foreign clusters, speed and determinism. Keep them for differential tests of the Kotlin and Swift Pele ports.

None of the third-party code is vendored here. The scripts expect this folder copied to `<work>/harness/`, next to the sources cloned into `<work>/src/`.

## Sources (pinned)

| Directory under `<work>/src/` | Repository | Commit |
|---|---|---|
| `pele` | https://github.com/obsidianmd/pele | `3a2f075` (1.13.0); also built at `36e584d` (1.12.0-8) |
| `pele-rs` | https://github.com/hexuria/pele-rs | `9af923e` |
| `merman` | https://github.com/Latias94/merman | `cfa2fabe` (dugong 0.10.0) |
| `elkjs` | npm `elkjs` | 0.12.1 |

Tools used: Node 24.21, rustc 1.99.1, esbuild 0.28.2 from Pele's dev dependencies (install with `npm ci --ignore-scripts`).

## Files

- `gen.mjs`, `seeds.mjs`, `depth.mjs`: generate the synthetic inputs (c500, c500b, c500c with mulberry32 seed 42 and seeds 1 to 5; random DAGs of 50, 500 and 5,000 nodes).
- `extract.ts`: extracts real flowcharts from the Mermaid and Pele sources into graph JSON with fixed node sizes.
- `run_pele.ts`, `run_elk.mjs`, `rust/`: one runner per engine (`rust/` holds the pele-rs, dugong and bad-input runners). The Kotlin port's runner is `PeleDiff` in `merfolk-core`'s test sources (`./gradlew :merfolk-core:peleDiff`); the Swift port's is the `MerfolkPeleDiff` executable target (`swift run -c release MerfolkPeleDiff`).
- `variants.mjs`: derives inputs with labels, edge lengths, group directions and styles, for the differential test.
- `loops.mjs`: derives inputs with self-loops (which the bake-off drops), for the differential test.
- `components.mjs`: unions of bake-off inputs with a `wrap` width and Pele's class option `apart`, for the differential test of `wrapComponents` (Pele's `src/layout/components.ts`, which class diagrams use).
- `metrics.ts`, `compare.mjs`, `summary.mjs`: score the results and compare engines; `compare.mjs` also checks pele-rs against Pele coordinate by coordinate.
- `badinput.ts`, `probe.mjs`: the bad-input probe.
- `driver.mjs`: runs every engine over every input twice, in separate processes, with timeouts. Usage: `node driver.mjs <work> [engine ...]`.

The `.ts` files are bundled with esbuild, with the import alias `PELE` pointing at `<work>/src/pele/src`, into `<work>/build/`. The research note's Method section describes the inputs and scoring rules.

## Differential test of the ports

The Kotlin and Swift ports of Pele (`kotlin/merfolk-core/.../layout/pele/`, `swift/Sources/MerfolkCore/Layout/Pele/`) are checked against Pele `3a2f075` with ε = 0. The [2026-11-21 port note](../../docs/research/2026-11-21-pele-kotlin-port.md) has the Kotlin result: bit-identical on all 1,276 bake-off inputs, the 15 seeds and 6,450 variants. The Swift port gives the same on all of them. To rerun, with `<work>` set up as above:

```sh
cd <work>
node harness/gen.mjs out/inputs/syn
for s in 1 2 3 4 5; do node harness/gen.mjs out/inputs/seeds $s; done
node build/extract.mjs out/inputs/real src/merman/fixtures/flowchart src/pele/tests/corpus/flowchart-docs.json
node harness/variants.mjs out/inputs/var out/inputs/syn out/inputs/real out/inputs/seeds
node harness/loops.mjs out/inputs/loop out/inputs/syn out/inputs/seeds out/inputs/real
for s in syn seeds real var loop; do node build/run_pele_3a2f075.mjs out/res/pele/$s 0 out/inputs/$s/*.json; done
# from the repo's kotlin/ directory, for each set:
./gradlew :merfolk-core:peleDiff -Ppele.args="<work>/out/res/kotlin/syn 0 <work>/out/inputs/syn"
# back in <work>:
node harness/compare.mjs out/res/pele/syn out/res/kotlin/syn syn --strict
node build/metrics.mjs out/inputs/syn out/res/kotlin/syn kotlin out/metrics/kotlin_syn.json
# Swift: from the repo root, build once, then for each set:
swift build -c release --product MerfolkPeleDiff
.build/release/MerfolkPeleDiff <work>/out/res/swift/syn 0 <work>/out/inputs/syn
# back in <work>:
node harness/compare.mjs out/res/pele/syn out/res/swift/syn syn --strict
```

- `components.mjs` makes 1,500 inputs of two to six disconnected parts (`node harness/components.mjs out/inputs/comp 1500 out/inputs/syn out/inputs/real out/inputs/var`); the runners then call `wrapComponents` with each input's `wrap` and write `wrapped` ([width, height], or null when Pele leaves the parts where they are), which `compare.mjs` compares with the rest. On 2026-11-22 the Kotlin and Swift ports were bit-identical to Pele `3a2f075` on all 1,500 (851 wrapped).
- `variants.mjs` derives inputs with edge labels, edge lengths, per-group directions and the `tracks` and `straight` styles, which the bake-off inputs leave out. `run_pele.ts` and the Kotlin runner read those optional fields; on the bake-off inputs they behave as before.
- `compare.mjs` also compares label positions and drawn curves (`routePath`, flattened as `common.ts` does) when both results have them.
- A self-loop gets an empty route from Pele's layout (Pele's SVG step draws it with `loopPath`, which is not ported yet). `run_pele.ts` still passes it to `routePath`, which writes `MNaN,NaN`, so its drawn curve is one `[null,null]` point. Both port runners write the same. On the 1,290 `loop` inputs (2,331 self-loops) both ports are bit-identical to Pele.
- Run the bundle of the current `run_pele.ts`: an older one that ignores `style` makes the `__trk`, `__str` and `loop` inputs look different.
- `--strict` exits 1 on any difference.
- On 2026-12-01, after the ports' work charges were weighed by cost and their crossing reduction made optional work under a budget, both were again identical to Pele `3a2f075` on 939 inputs: `syn`, `seeds`, the 114 flowcharts of Pele's own documentation as `real` (without merman's fixtures), their 670 variants and 134 `loop` inputs. The runners lay out with no budget; under one whose share runs out, a port's layout differs from Pele's by design ([render limits](../../docs/design/2026-12-01-render-limits.md), "Pele's units and optional work").
- To time the port, pass more reps (for example 30); the first runs include JIT warm-up.
- The pele-rs runner needs only `pele` and `serde_json`. Drop `dugong` from `rust/Cargo.toml` if merman is not cloned.
