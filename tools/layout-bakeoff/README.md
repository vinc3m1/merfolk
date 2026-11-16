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
- `run_pele.ts`, `run_elk.mjs`, `rust/`: one runner per engine (`rust/` holds the pele-rs, dugong and bad-input runners).
- `metrics.ts`, `compare.mjs`, `summary.mjs`: score the results and compare engines; `compare.mjs` also checks pele-rs against Pele coordinate by coordinate.
- `badinput.ts`, `probe.mjs`: the bad-input probe.
- `driver.mjs`: runs every engine over every input twice, in separate processes, with timeouts. Usage: `node driver.mjs <work> [engine ...]`.

The `.ts` files are bundled with esbuild, with the import alias `PELE` pointing at `<work>/src/pele/src`, into `<work>/build/`. The research note's Method section describes the inputs and scoring rules.
