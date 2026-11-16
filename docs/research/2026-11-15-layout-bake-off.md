# Layout bake-off: Pele and pele-rs vs dugong and elkjs on compound graphs

Date: 2026-11-15T23:43-08:00
Author: research subagent
Scope: the gate in [design §5](../design/2026-11-01-layout-strategy.md#5-gate-the-compound-graph-bake-off), which [ADR 0007](../decisions/0007-default-layout-engine-and-adaptive-policy.md) depends on. The owner approved downloading, building and running Pele, pele-rs, merman (dugong) and elkjs for this run. Everything ran in a scratch sandbox on one machine. Nothing was committed or pushed.

Tags: **[M]** measured in this run. **[I]** my inference. **[S]** read in source code.

## Verdict

1. Pele's layout core (and pele-rs, which matches it bit for bit) is robust, deterministic and very fast on compound graphs. Across 1,291 inputs it produced no crash, no NaN and no broken nesting or overlap [M].
2. **It does not pass the gate as written.** On c500b (clusters stacked as horizontal bands) it draws 1.79× elkjs's crossings, over the 1.2× bound. On 4 of 6 extra seeds of the same graph it is also over the bound (1.13–1.84×) [M].
3. On c500 and c500c it matches or beats elkjs on crossings (0.97× and 0.70×). On those graphs it never runs an edge through a cluster it doesn't belong to [M].
4. dugong is not the safer base for compound graphs. It returns `Err` on every c500 seed, and where it succeeds it runs 160–334 edges through foreign clusters [M].
5. Recommendation: start `merfolk-layered` from Pele, using pele-rs as the starting Rust code. Treat c500b as a known weakness to fix. The owner should decide whether to amend criterion 2 instead of falling back to a clean-room engine [I].

## Results

### Synthetic graphs (seed 42)

Crossings and length are measured on the edges **as drawn**: Pele's S-curves via its own `routePath`, dugong's points through `curveBasis` (as Mermaid draws them), and elkjs's polylines as-is. Time is the median of up to 7 runs in one process, after one warm-up run [M].

| Input | Engine | Time (ms) | Crossings | × elkjs | Edge length (Mpx) | Edges through a foreign cluster | Edges through a non-end node |
|---|---|---|---|---|---|---|---|
| c500 | Pele 1.13.0 (TS) | 15.3 | 32,867 | 0.97 | 14.34 | 0 | 0 |
| | pele-rs | 7.9 | 32,456 | 0.96 | 15.34 | 0 | 0 |
| | dugong 0.10.0 | **Err** | – | – | – | – | – |
| | elkjs 0.12.1 | 794 | 33,872 | 1.00 | 13.76 | 0 | 0 |
| c500b | Pele 1.13.0 | 13.0 | 16,858 | **1.79** | 6.34 | 0 | 0 |
| | pele-rs | 6.0 | 16,811 | **1.78** | 6.58 | 0 | 0 |
| | dugong | 72.9 | 7,958 | 0.84 | 8.03 | **334** | 450 |
| | elkjs | 410 | 9,423 | 1.00 | 8.27 | 0 | 0 |
| c500c | Pele 1.13.0 | 7.6 | 2,844 | 0.70 | 2.50 | 0 | 0 |
| | pele-rs | 3.2 | 2,777 | 0.69 | 2.33 | 0 | 0 |
| | dugong | 30.3 | 3,443 | 0.85 | 2.41 | **160** | 242 |
| | elkjs | 431 | 4,054 | 1.00 | 2.08 | 0 | 0 |
| dag50 | Pele | 0.86 | 85 | 0.76 | 0.035 | – | 0 |
| | pele-rs | **0.10** | 85 | 0.76 | 0.035 | – | 0 |
| | dugong | 0.55 | 111 | 0.99 | 0.026 | – | 14 |
| | elkjs | 18.2 | 112 | 1.00 | 0.032 | – | 0 |
| dag500 | Pele | 8.9 | 4,614 | 1.25 | 1.80 | – | 0 |
| | pele-rs | **2.5** | 4,614 | 1.25 | 1.80 | – | 0 |
| | dugong | 12.8 | 3,394 | 0.92 | 1.96 | – | 360 |
| | elkjs | 174 | 3,695 | 1.00 | 2.30 | – | 0 |
| dag5000 | Pele | 60 | 286,907 | 2.05 | 94.5 | – | not run |
| | pele-rs | **30** | 286,907 | 2.05 | 94.5 | – | not run |
| | dugong | 10,361 (1 run) | 104,524 | 0.75 | 151.8 | – | not run |
| | elkjs | 5,465 | 140,174 | 1.00 | 164.8 | – | not run |

Every engine that succeeded had zero non-finite values, zero children outside their parent, zero overlapping siblings, and every leaf-to-leaf edge starting and ending on its nodes' borders [M].

### The same compound graphs with 5 more seeds

The crossing ratio against elkjs. "f" is the number of edges through a foreign cluster, shown only where it is not zero [M].

| Family | Pele 1.13.0 | pele-rs | dugong |
|---|---|---|---|
| c500 (seeds 42, 1–5) | 0.97, 1.00, 0.93, 0.98, 0.97, 1.01 | 0.96, 1.00, 0.92, 0.98, 0.97, 1.02 | Err ×6 |
| c500b | **1.79, 1.13, 1.84, 1.39, 1.34, 1.16** | 1.78, 1.14, 1.83, 1.38, 1.33, 1.15 | 0.57–0.84, f 234–334 on every seed |
| c500c | 0.70, 0.68, 0.84, 0.87, 0.80, 0.76 (f1 on seed 5) | 0.69, 0.73, 0.84, 0.90, 0.81, 0.81 | Err on seed 1; 0.85–0.89, f 154–178 on the rest |

The one Pele pass-through (c500c seed 5, 1.13.0 only) clips the cluster's corner by 8 px. dugong's pass-throughs go through the middle of clusters, up to 237 px deep [M].

### Real flowcharts

There are 1,270 flowcharts. 280 of them have subgraphs, and 218 of those come from Mermaid's own docs, tests and demos. They are small: the ones with subgraphs have a median of 5 nodes (max 27) and 2 edges (max 23). The full set goes up to 122 nodes [M].

| Engine | Failures | Invariant breaks | Fixtures with an edge through a foreign cluster (of 280) | Median time per diagram (ms) | p90 (ms) |
|---|---|---|---|---|---|
| Pele 1.13.0 | 0 | 0 | 1 | 0.006 | 0.025 |
| pele-rs | 0 | 0 | 1 | 0.003 | 0.010 |
| dugong | 0 | 0 | **24** | 0.031 | 0.097 |
| elkjs | 0 | 0 | 0 | 3.2 | 4.5 |

Pele against dugong, on all 1,270 (dugong succeeded on all of them) [M]:
- **Crossings:** the median is 0 for both. Pele has more crossings on 5 diagrams and fewer on 50. Its pooled total is 0.30× dugong's.
- **Edge length:** the per-diagram median ratio is 1.00 and the p90 is 1.19. The pooled total is 1.01× dugong's. On the 280 with subgraphs the pooled ratio is 0.96 and the p90 is 1.30.

Pele's one real-fixture pass-through is `stress_flowchart_subgraph_title_margins_extreme_nested_030`, a merman stress fixture, not a Mermaid example. Its edge `c --> Outer` goes from a node to the group that contains it. Pele draws it as a straight line from centre to centre, through the sibling subgraph `Inner` and through node `b` [M]. No Mermaid-sourced fixture showed a Pele violation [M].

### Determinism and pele-rs parity

- **Determinism:** each engine ran every input twice, in separate processes. All four gave byte-identical geometry on all 1,276 inputs [M].
- **pele-rs vs Pele:** pele-rs ports Pele at `36e584d` (1.12.0-8), not at `3a2f075` (1.13.0) [S]. Against Pele built at `36e584d`, pele-rs was **bit-identical** on all 1,276 inputs: node boxes and every route coordinate, with ε = 0 [M].
- **1.13.0 vs 1.12.0-8:** they differ on c500/b/c and on 4 of 1,270 fixtures [M]. The only layout change between them is the two-line commit `44d7112` ("Don't let an edge into a subgraph push its target down a rank") [S]. Neither version is clearly better: on c500 pele-rs has 1% fewer crossings and 7% more length [M].

### Malformed input (pele-rs and Pele)

15 hand-made bad inputs went straight into `compound_layout` / `compoundLayout` [M]:

| Input | pele-rs | Pele (TS) |
|---|---|---|
| A NaN width, an infinite width | Returns. NaN/∞ spreads into 1–11 outputs | Same |
| 14 NaN sizes in a 40-node graph | Returns in 0.6 ms with 17 non-finite outputs | **Hangs** (killed after 20 s; an earlier attempt ran over 10 min) |
| Edge endpoint index out of range | **Panics** (index out of bounds) | Throws `TypeError` |
| Parent cycle, parent that isn't a group, empty group with edges, edge from a group to its own child, zero sizes, self-loop, 300 parallel edges, 200-deep nesting, no nodes, 1e300 sizes | OK, finite | OK, finite |

So pele-rs matches Pele only on valid input. Neither validates its input. merfolk must check sizes are finite and edge endpoints are in range before layout [I].

## Pass/fail against design §5

| # | Criterion | Result | Evidence |
|---|---|---|---|
| 1 | **Robust:** no crash, NaN or timeout on c500/b/c and every fixture; children inside parents, no sibling overlap, endpoints on borders | **Pass** (Pele and pele-rs) | 0 of 1,291 inputs failed; 0 invariant breaks [M]. Bad-input gaps above are outside the criterion. |
| 2 | **Compound quality:** crossings ≤ ~1.2× elkjs on c500/b/c, and no edge through a foreign cluster | **Fail** | c500 0.97, c500b **1.79**, c500c 0.70. No foreign-cluster edges on the three gating graphs, but 1 shallow one on an extra seed and 1 on a stress fixture [M]. |
| 3 | **No regression where dagre works:** median crossings ≤ dugong's; total edge length ≤ 1.15× dugong's | **Pass on fixtures, mixed on random DAGs** | Fixtures: median crossings 0 vs 0; pooled length 1.01× [M]. Random DAGs are not fixtures, but there Pele has 1.36× dugong's crossings at 500 nodes and 2.74× at 5,000; edge length is 1.36× at 50 nodes [M]. |
| 4 | **Speed:** pele-rs within 2× of dugong at 50/500 nodes; at 5,000 it finishes or stops cleanly | **Pass** | pele-rs 0.10 vs 0.55 ms and 2.5 vs 12.8 ms; 30 ms at 5,000 [M]. It finishes because Pele draws its longest edges as single curves past 20,000 dummy nodes (`MAX_DUMMIES`) [S]: 774 of 6,500 edges were drawn that way [M]. There is no deadline or cancellation to test [S]. |
| 5 | **Deterministic** across runs and processes | **Pass** | Byte-identical on all inputs [M]. |
| 6 | *Informational:* owner review of ~30 side-by-sides; corpus target under responsive strategies | **Not done** | Out of time-box. |

**Overall: 4 pass, 1 fail.** The fail is a real quality gap on one graph shape, not a robustness problem [M].

## What the results mean

- **Why c500b hurts Pele** [I]. In c500b each cluster holds one band of ranks, so almost every edge goes from one cluster to the next one down. Pele lays each cluster out on its own and then places it as a box, and it does not line up ranks across clusters [PELE §2.2]. elkjs (`INCLUDE_CHILDREN`) ranks the whole graph at once, so its edges between bands line up better. dugong has fewer crossings still, but only by routing hundreds of edges through other clusters. A fix would coordinate ranks or orders across sibling clusters for this pattern (Forster-style constrained ordering [LE §3]).
- **Why falling back to a clean-room engine is a poor trade** [I]. The gate's fallback (option D) starts from nothing. Pele already passes robustness, speed and determinism, beats elkjs on two of the three compound shapes, and has fewer crossings than elkjs on the real flowcharts overall (pooled 0.75×; more on 6 diagrams, fewer on 30) [M]. Also, pele-rs is already a bit-exact Rust port. Fixing one weak pattern in owned code is less work than building and tuning a new engine to this level.
- **Why "dugong first" is not safer for the default** [M]. It still fails on c500 (now on every seed), and when it succeeds it draws edges through clusters on 24 of 280 real diagrams with subgraphs. It remains right as the opt-in `parity` engine, which is what ADR 0007 already says.
- **Large graphs** [M + I]. At 5,000 nodes Pele stays fast by giving up on routing its longest edges, which roughly doubles crossings against elkjs. That is acceptable for a "finishes" criterion, but merfolk should add the planned deadline and cancellation checks [design §4.1] instead of relying on the cap.

## Recommendation

- **Start `merfolk-layered` from pele-rs** at `9af923e`, re-based by hand onto Pele 1.13.0's `44d7112` if wanted [I]. It saves the 3–5 week port [PELE §5]: the differential harness from this run already shows bit-exact parity. Review it before adopting it:
  - add input checks (finite sizes, endpoints in range);
  - replace the 8 `unwrap()`s and the unchecked indexing (155 `as usize` casts) where input can reach them [S];
  - add `Control` checks.
- **Ask the owner to amend criterion 2** to "≤ 1.2× elkjs on c500 and c500c; c500b tracked as a known issue with a target", or else accept the strict reading and fall back to (D) [I].
- **Track two quality items in the port:**
  - c500b-type stacked clusters (cross-cluster rank alignment);
  - edges from a node to its own enclosing group, which Pele draws through siblings.
- **Keep elkjs as the quality reference** in CI, using this harness's metrics [I].

## Versions

| Item | Version |
|---|---|
| Pele | obsidianmd/pele `3a2f075ee0c3d914f0fad3545fc0f193693975ac` (1.13.0, still HEAD on 2026-11-15), plus a worktree at `36e584d59152181927e0d8bf70fddcd2a5f33d6c` (1.12.0-8) for the parity check |
| pele-rs | hexuria/pele-rs `9af923e41c031b8c7644940685afc201df4f340f` (crate `pele` 0.1.0, pins Pele `36e584d`) |
| dugong | Latias94/merman `cfa2fabe30c860c3186dda1de7c6152c4b1ece0a`; `dugong` and `dugong-graphlib` 0.10.0 (earlier timings in [LE §2.3] were 0.9.3) |
| elkjs | 0.12.1 from npm (`lib/elk.bundled.js`) |
| Fixtures | merman `fixtures/flowchart/*.mmd` (1,168) and Pele `tests/corpus/flowchart-docs.json` (114), at the SHAs above |
| Tools | Node 24.21.0, rustc/cargo 1.99.1, esbuild 0.28.2 (from Pele's devDependencies, used only to bundle TS), Apple M5 Pro, macOS |
| Install | `npm ci --ignore-scripts` (Pele) and `npm install --ignore-scripts elkjs`. No install scripts were needed. Rust built with `cargo build --release` (the crates have no `build.rs`). |

## Method

- **Inputs.**
  - Synthetic graphs were rebuilt from [LE §2.3] (mulberry32, seed 42): L = round(√N) levels, nodes 80–160 × 40, 1.3N edges, 97% forward 1–3 levels and 3% back. There are no self-loops or duplicate pairs.
  - All compound graphs have 500 nodes and 25 clusters, one level deep, with every node in a cluster:
    - c500: random membership;
    - c500b: nodes sorted by level and cut into 25 runs of 20;
    - c500c: 25 random seeds grown breadth-first over the undirected graph.
  - My intra-cluster edge counts are 27 / 31 / 443, against the original's 23 / 26 / 381. The original harness is gone, so these are close copies, not the same graphs. The extra seeds (1–5) check that the conclusions don't hang on one draw.
- **Real fixtures.** I parsed each source with Pele's own flowchart parser (`preprocess` → `FlowDb` → `buildFlowGraph`) into one engine-neutral graph. 1,280 of 1,282 parsed; 10 were empty, leaving 1,270.
  - Every engine got identical fixed node sizes: about 7.5 px per character of label + 30, from 60 to 220 px wide, and 40 px tall (more for wrapped labels).
  - Edge labels, self-loops (dropped) and per-subgraph `direction` (ignored) were left out of the input for all engines alike. Empty subgraphs became plain nodes.
- **Common settings.** Node spacing 50, rank spacing 50, cluster padding 20 on every side, and the source's root direction.
- **Adapters (graph + sizes in, centre boxes + edge points out).**
  - Pele: `compoundLayout` with `CNode`/`CEdge` built as its flowchart renderer does (`seq` = declaration order, `span` = side − 24, groups `span = ∞`, `edgeSep 16`, `portSep 20`, `headRoom 7`).
  - pele-rs: the same values in Rust.
  - dugong: the raw dagre pipeline (`layout`) on a compound multigraph. Groups are parents with no size of their own. An edge to a group is redirected to the group's first leaf, as Mermaid's wrapper does. Mermaid's cluster-extraction wrapper was **not** used.
  - elkjs: `layered`, `INCLUDE_CHILDREN`, `elk.padding`, and absolute coordinates (`elk.json.shapeCoords/edgeCoords = ROOT`). Edges to groups are passed as-is.
- **Measures.** All engines were scored by one script.
  - Crossings: proper intersections between segments of different edges. Overlaps along the same line don't count, and neither do crossings within 24 px of a node both edges touch (Pele's own `FAN` rule).
  - Foreign cluster: the drawn edge enters a cluster's box, shrunk by 2 px, that is neither an end nor an ancestor of an end.
  - Through a node: the edge enters a non-end leaf's box shrunk by 4 px.
  - Containment and sibling overlap use a 1 px tolerance. Border endpoints use 2 px, for leaf-to-leaf edges, in either direction.
  - Raw-point versions of crossings and length were also computed; they don't change any conclusion.
- **Runs.** Each synthetic input ran in its own process with a 180 s timeout. Fixtures ran in one batch per engine, with per-file retries on a 30 s timeout. None hit a timeout.
- **Harness location (scratch, not in the repo):** `/private/tmp/claude-501/-Users-vince-vinc3m1-merfolk/e101cb12-6afb-5452-bc9c-d3f5722d79c3/scratchpad/bakeoff/harness/`. The files are `gen.mjs`, `extract.ts`, `run_pele.ts`, `run_elk.mjs`, `rust/` (pele-rs, dugong and bad-input runners), `metrics.ts`, `compare.mjs`, `summary.mjs`, `seeds.mjs`, `depth.mjs`, `badinput.ts` and `driver.mjs`. It is temporary, like the earlier one; copy it into the repo if it is to be kept.

## Caveats

- **Inputs:**
  - The c500 graphs are rebuilt, not the originals. c500c has more intra-cluster edges than the original (443 vs 381).
  - Real fixtures are small (≤ 27 nodes with subgraphs), so they test correctness more than quality at scale. 101 of the 1,270 are merman's own stress or hardening fixtures, not Mermaid examples.
- **Engine configuration:**
  - dugong ran without Mermaid's dagre wrapper (cluster extraction, edge rewriting). Mermaid's real `layout: dagre` output may handle some of these graphs better. Its clusters also get no title room or padding.
  - Edge labels, node shapes, self-loops, per-subgraph direction and Pele's responsive variants (`tighten`, `turnToFit`) were not exercised. Pele's flowchart glue code was not tested, only the layout core.
- **Metrics:**
  - Crossings are geometric counts of the drawn curves. dugong is scored as Mermaid draws it (`curveBasis`). Its "edges through nodes" partly come from basis curves cutting corners [I].
  - Total edge length depends on each engine's spacing rules, so treat ratios near 1 as "about equal".
- **Timing:** one machine, desktop CPU, Node for JS. dugong at 5,000 nodes took 10.4 s against 1.36 s in [LE §2.3]. dag500 matched (12.8 vs 13.0 ms), so the 5,000-node difference may be my generator or dugong 0.10; I didn't find out which.
- **Code review:** the pele-rs review was a skim (pattern counts plus the bad-input probe), not an audit.
