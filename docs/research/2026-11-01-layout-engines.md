# Graph layout engines for merfolk

Date: 2026-11-01T18:05-08:00
Author: merfolk research notes
Scope: which layout algorithms each Mermaid diagram type needs, which libraries could supply them, and what merfolk should port, write, or bind.

## TL;DR

- **Mermaid's default changed in v12.** Mermaid 12.0.0 (2026-09-10; latest is 12.2.0, 2026-10-13) bundles elkjs 0.12 and makes **ELK layered** the default for flowchart, state, class, ER, requirement, use case and agentflow. dagre (`dagre-d3-es` 7.0.14) is now opt-in via `layout: dagre`, and it is the fallback in the "tiny" build. "Parity with mermaid.js" therefore means ELK layered, as configured by Mermaid's ~3,000-line ELK adapter. It does not mean dagre any more.
- **Layout families.** About 40 diagram types fall into 7 families:
  1. Layered graph (the hard one).
  2. Hand-written column/timeline layouts (sequence, gantt, timeline, gitGraph, journey).
  3. Trees (mindmap, treeView, ishikawa).
  4. Force/constraint layouts (architecture via fCoSE; mindmap via cose-bilkent).
  5. Grid/packing layouts (block, kanban, packet, treemap).
  6. Charts with axes (pie, xy, quadrant, radar, sankey, wardley, venn).
  7. Bespoke layouts (C4, railroad, swimlanes, eventmodeling).
  Only families 1 and 4 need a real graph layout engine. The rest is arithmetic over text sizes.
- **Pure-Rust ports already exist, and they are fast.** I benchmarked them on an Apple M5 Pro:
  - **dugong** (merman's dagre port) produces coordinates **bit-identical to dagre-d3-es** and is about 30× faster: 0.6 ms at 50 nodes, 13 ms at 500, 1.4 s at 5,000. It adds about 250 KB to a binary.
  - **elk-rs** (`elk-layout`, an ELK port) matches elkjs on flat graphs and is about 7× faster: 1.7 ms / 24 ms / 0.97 s. It adds about 2.2 MB with every ELK algorithm linked in. Its compound-graph output did *not* match elkjs.
  - **merman** (Rust, MIT/Apache, used by Zed) contains `dugong`, `manatee` (cose-bilkent + fCoSE ports) and `merman-elk-layered` (a 55k-line EPL-2.0 ELK layered port that already follows Mermaid 12.2). It also ships Android/Apple bindings.
- **Every dagre implementation breaks on compound graphs with many cross-cluster edges.** That includes dagre.js 3.1.3, dagre-d3-es, dugong and the Actrium `dagre` crate (which silently returns NaN coordinates). ELK and Graphviz handled the same graphs. dagre's cluster model is fragile. Mermaid works around it by extracting clusters that have no external edges and laying them out recursively.
- **Good layered layout is a long-tail problem.** mmdr shows why: it wrote its own layered engine plus an A* orthogonal router and is still running a "layout overhaul" with metric feedback loops. A clean-room Sugiyama with network simplex, barycenter/median sweeps and Brandes–Köpf is about 3–5k lines. Getting it to look as good as ELK on compound graphs with edge labels and ports is far more work.
- **Text measurement must be injectable.** Every engine takes precomputed node and label sizes. None measures text itself. Mermaid measures with DOM `getBBox()` before layout. merfolk needs a `TextMeasurer` trait in the core, implemented by the platform (CoreText / Android `Paint`/`StaticLayout`) or by a bundled-font shaper for deterministic headless output.
- **Stable layout for live editing is weak everywhere.**
  - dagre has nothing for it.
  - ELK has `considerModelOrder`, `INTERACTIVE` cycle-breaking/layering/crossing-minimization strategies and `semiInteractive`, which can seed from previous positions.
  - The practical lever is "model order": keep declaration order stable and use it to break ties. On top of that, add animated transitions in the view layer.
- **Recommendation:** use a pluggable `LayoutEngine` trait. Ship ELK layered first (parity with the Mermaid 12 default). Ship a dagre-compatible engine for `layout: dagre` and for a small, permissively licensed build. Write families 2/3/5/6 natively, ported from Mermaid's renderers. Port fCoSE/cose-bilkent and tidy-tree. Decide **build-on-merman vs. own ports** before writing any layered code, because merman already has most of this layer.

## 1. Layout needs per Mermaid diagram type

Source of truth: `packages/mermaid/src/diagrams/*` and `rendering-util/layout-algorithms/*` on mermaid `develop` (shallow clone, 2026-11-01), `package.json` dependencies, and the 12.0.0 release notes.

Mermaid's `rendering-util/layout-algorithms/` directory contains `dagre`, `elk`, `cose-bilkent`, `swimlanes`, `grid` (new; an orthogonal corridor + sparse-visibility A* router, apparently unreleased or WIP on develop, *uncertain*), `ddlt` (a layout-fixture test harness) and `layout-utils`. Tidy-tree ships as `@mermaid-js/layout-tidy-tree`, which wraps `non-layered-tidy-tree-layout`.

| Family | Diagram types | What Mermaid uses today | What merfolk needs |
|---|---|---|---|
| **A. Layered graph (Sugiyama) with compound nodes** | flowchart, state, class, ER, requirement, use case, agentflow (and C4-like custom diagrams) | **ELK layered** by default since v12 (elkjs 0.12). `layout: dagre` uses dagre-d3-es 7.0.14 plus Mermaid's cluster-extraction wrapper. Other ELK algorithms (`elk.mrtree`, `stress`, `force`, `radial`, `box`, `rectpacking`, `sporeOverlap`) can be chosen per diagram or per subgraph (`@{ algorithm: … }`). | Layered layout with: cycle removal, ranks, crossing minimization, x-coordinates, compound clusters (padding + title strip), edge-label dummies, self-loops, multi-edges, 4 directions, per-subgraph direction, ports/anchor sides, and orthogonal or polyline routing that can be smoothed into curves. |
| **B. Column/timeline layouts (hand-written)** | sequence, gantt, timeline, gitGraph, user journey, eventmodeling, (zenuml) | Custom code in each renderer. Sequence uses actor columns sized by text, a vertical message cursor, and nested boxes for loops/alt/par. Gantt uses a d3 time scale and rows. gitGraph uses lanes per branch with commits along the axis. | Pure arithmetic over measured text. No graph engine. Port each renderer's math. |
| **C. Trees** | mindmap (`layout: tidy-tree`), treeView, ishikawa (fishbone) | `non-layered-tidy-tree-layout` (van der Ploeg 2014) for mindmap tidy-tree, run as two half-trees (left and right of the root). Bespoke code for treeView and ishikawa. | A non-layered tidy-tree (linear time), plus Reingold–Tilford/Walker/Buchheim for layered trees. Small: a few hundred lines. |
| **D. Force / constraint** | mindmap (default **cose-bilkent**), architecture (**fCoSE** with alignment/relative-placement constraints derived from `L/R/T/B` edge sides), ELK `force`/`stress` on request | cytoscape.js 3.34 + cytoscape-cose-bilkent 4.1.0 + cytoscape-fcose 2.2.0 (all MIT). | A deterministic, seeded port of CoSE/fCoSE (merman's `manatee` already does this). fCoSE's spectral step needs a small dense linear algebra kernel (power iteration / eigenvectors). |
| **E. Grid / packing** | block (custom column grid, with `dagre-d3-es` graphlib used only as a container), kanban (columns), packet (bit rows), treemap (d3 squarified treemap) | Custom code; d3-hierarchy. | Simple. Port the arithmetic. Squarified treemap is about 150 lines. |
| **F. Charts / coordinate spaces** | pie, xychart, quadrant, radar, sankey (d3-sankey), wardley, cynefin, venn (`@upsetjs/venn.js`) | d3 scales/shapes, d3-sankey, venn.js (circle-area optimisation). | Scales and ticks (port of d3-scale "nice" ticks), arc geometry, a Sankey relaxation (d3-sankey is about 400 lines), and a venn circle solver (the most algorithmic of this family). |
| **G. Bespoke graph-ish** | C4 (row-based shape packing), railroad, swimlanes (Mermaid's own lane-aware Sugiyama: longest-path layering, crossing counts, multitree ordering, coordinate phase) | Custom code. | Port case by case. Swimlanes is effectively a second, simpler layered engine. |

Notes:
- **ELK subgraph direction.** In Mermaid's ELK adapter, a subgraph with `direction X` is switched to `SEPARATE_CHILDREN` with its own `elk.direction`. That setting is cleared again when edges cross the subgraph boundary (render.ts ~L489 and ~L1287). This is the ELK counterpart of dagre's long-standing quirk that "subgraph direction is ignored if the subgraph has external edges".
- **Architecture.** Mermaid first runs cytoscape's `grid` layout as a seed, then fCoSE with alignment constraints derived from the edge-side syntax (`architectureRenderer.ts`).

## 2. Libraries

### 2.1 Comparison table

Timings are my benchmarks (section 2.3) unless marked otherwise. "Compound" means nested clusters/subgraphs. "Det." means deterministic across runs and processes in my test.

| Library | Lang | License | Maturity / activity | Compound | Edge labels | Routing | Det. | 50 / 500 / 5000 nodes (ms) | Size cost | Portability to iOS/Android without JS |
|---|---|---|---|---|---|---|---|---|---|---|
| **dagre** `@dagrejs/dagre` 3.1.3 | JS | MIT | Revived; 5.8k★; 3.x released 2026 | Yes (fragile: threw on 2 of 3 compound tests) | Yes (label dummy nodes) | Polyline points (render applies curves) | Yes | 6.1 / 369 / >120 s | ~60 KB min JS | Needs port |
| **dagre-d3-es** 7.0.14 (Mermaid's fork) | JS | MIT | Maintenance only (last release 2025-12) | Same, plus a TypeError on 2 of 3 compound tests | Yes | Polyline | Yes | 7.9 / 436 / >120 s | — | Needs port. Network-simplex tie-breaking differs from dagre 3.x (g500: 499/500 nodes differ) |
| **dugong** 0.9.3 (merman) | Rust | MIT/Apache-2.0 | Active; part of merman (647★, used by Zed) | Yes (same dagre failure, returned as a typed `Err`) | Yes, plus self-loops | Polyline | Yes | **0.57 / 13 / 1,363** | ~250 KB | Native. Output bit-identical to dagre-d3-es (g500) and to @dagrejs (c500c) |
| `dagre` crate 0.1.2 (kookyleo → Actrium/supramark) | Rust | Apache-2.0 | Young; original repo archived | Yes, but **silent NaN coordinates** on hard compound cases | Yes | Polyline | Yes | 7.6 / 412 / >120 s | ~217 KB | Native, but slow (about JS speed) |
| `dagre-dgl-rs`, `mermaid-dagre`, `dagre_rust` | Rust | MIT/Apache | Very young or stale; low downloads | Claimed | Claimed | Polyline | ? | not tested | ? | Not evaluated, *uncertain quality* |
| **elkjs** 0.12.1 | JS (GWT-transpiled Java) | EPL-2.0 OR GPL-3.0+ | Active; 2.9k★ | **Yes** (INCLUDE_CHILDREN: real cross-hierarchy layout) | Yes (inline/center/head/tail) | Orthogonal (default), polyline, splines | Yes | 13.6 / 161 / 8,918 | ~1.5 MB min JS (Mermaid: +~500 KB gz IIFE) | Only via a JS engine (not allowed) |
| **ELK Java** 0.12 | Java | EPL-2.0 | Reference implementation | Yes | Yes | All | Yes | not tested | Multi-MB jars + EMF/Guava (*uncertain* exact footprint) | Android/JVM only, heavy. No iOS. |
| **elk-rs** (`elk-layout` 0.12.1) | Rust | EPL-2.0 OR GPL-3.0+ | Very new (crates.io 2026-10-19; 523 commits; 9★); phase-trace parity audit vs Java | Yes, but **output differed from elkjs on every compound test** (cause not investigated) | Yes | All ELK routers (+ libavoid port) | Yes | **1.7 / 24 / 969** | ~2.15 MB (all ELK algorithms linked) | Native; also WASM/NAPI |
| **merman-elk-layered** (merman) | Rust | EPL-2.0 (isolated crate) | Active; follows Mermaid 12.2's ELK adapter; ~55k LOC + 7k LOC adapter | Yes | Yes | ELK orthogonal | Yes (explicit seed authority) | not benchmarked standalone | not measured | Native; merman ships Android JNI, UniFFI, SwiftPM |
| **ElkSwift** (lukilabs) | Swift | EPL-2.0 | 1.0; transpiled from Java, then hand-fixed; powers beautiful-mermaid-swift | Yes | Yes | ELK | ? | not tested | ? | iOS/macOS only |
| elk-go (d2lang) | Go | EPL-2.0 | Pinned to ELK.js 0.12.0, D2 profile only | Yes | Yes | ELK | ? | — | — | Shows that ELK porting is now a common route |
| **Graphviz dot** 16.1 | C | **EPL-2.0** (LICENSE now says v2.0) | Very mature | Yes (`cluster_*`, good) | Yes | Splines (best curve quality), ortho (weak) | Yes | 1.3 / 81 / >120 s *(WASM build via @hpcc-js; native is faster)* | ~1–2 MB native libs (*estimate*) | C builds for iOS/Android, but a large, old, global-state codebase. Different layout style from Mermaid. |
| **layout-rs** 0.1.3 | Rust | MIT | 740★, 866k downloads, little activity since 2025-04 | **No clusters** | Yes | Splines-ish | Yes | 3.3 / 2,280 / >120 s *(includes SVG render)* | ~67 KB | Native, but scales poorly and has no compound support |
| **rust-sugiyama** 0.4.0 | Rust | MIT | Small (28★), petgraph-based | No | No | None (vertex coordinates only) | Yes | 0.40 / 29 / 11,602 | ~84 KB | Native, but too limited (one spacing value, no node sizes per axis, no labels) |
| ascii-dag 0.11 | Rust | MIT/Apache | Active, text output | Clusters | — | Character grid | — | — | tiny | Terminal rendering only |
| **OGDF** | C++ | GPL-2/3 + linking exception | Academic, mature | Yes (cluster planarity etc.) | Limited | Orthogonal/polyline | — | — | Large | License and size are poor fits |
| **MSAGL** (+ msagljs) | C# / TS | MIT | Microsoft Research; active (2026-10) | Yes | Yes | Splines + rectilinear routing | — | — | .NET or JS | Would need a port. Good MIT reference for spline routing. |
| **libavoid / Adaptagrams** | C++ | LGPL-2.1 | Mature, slow-moving | n/a (router) | n/a | Orthogonal / polyline, obstacle-avoiding, incremental | — | — | — | LGPL static linking on iOS is awkward. elk-rs contains a libavoid port. |
| **cytoscape fCoSE / cose-bilkent** | JS | MIT | fCoSE 2.2.0 (2023); cose-bilkent 4.1.0 (2019) | Yes | n/a | Straight | Seeded | — | — | Port needed (`manatee` in merman exists) |
| non-layered-tidy-tree-layout | JS | MIT | 2.0.2 (2019), small | n/a | n/a | n/a | Yes | — | tiny | Trivial to port |

### 2.2 Notes per engine

**dagre (and what visual parity with Mermaid's `layout: dagre` would require).** A faithful port needs:
1. **The exact upstream version.** dagre-d3-es 7.0.14 behaves like the 0.8.5-era network-simplex tie-breaking. @dagrejs 3.x changed it, and in my test 499 of 500 nodes moved. The Actrium crate exposes `tie_keep_first` for this. dugong reproduces dagre-d3-es exactly.
2. **Mermaid's wrapper.** These live in `layout-algorithms/dagre/index.js` and `mermaid-graphlib.js`, not in dagre itself:
   - Clusters with no external connections are *extracted* and laid out recursively as a separate graph. The default direction flips TB↔LR unless the subgraph sets `dir`.
   - Spacing is `nodesep 50, ranksep 50, marginx 8` (configurable), with `ranksep + 25` inside extracted subgraphs.
   - Edges that target a cluster are re-anchored to a non-cluster child (`findNonClusterChild`).
   - Self-loops get side heuristics per rankdir.
   - Edge labels become dagre's mid-rank label dummies.
3. **Post-layout rendering.** Edge paths are clipped at the node outline. Points are smoothed with a d3 curve (`basis` in the classic look; v12's `neo` look changes this). Cluster bounds are taken from dagre's border nodes.
4. **Text sizes.** Labels are measured with browser `getBBox()` (or `foreignObject` HTML labels), wrapped at `wrappingWidth` 200 px.

dagre is fast enough on mobile at typical sizes (< 200 nodes) when compiled natively. Its weaknesses are compound graphs (crashes; ugly long edges into clusters) and crossings in dense graphs.

**ELK layered (what parity with Mermaid's v12 default requires).** Mermaid's ELK adapter is `rendering-util/layout-algorithms/elk/render.ts` (3,035 lines) plus `elkOptionCatalogue.ts`.
- **Root options:**
  - `elk.hierarchyHandling: INCLUDE_CHILDREN`, `elk.direction` from the diagram, `spacing.baseValue: 40`.
  - `elk.layered.unnecessaryBendpoints: true`, `mergeHierarchyEdges: true`, `edgeRouting.selfLoopDistribution: EQUALLY`.
  - `wrapping.multiEdge.improveCuts/improveWrappedEdges: true`.
  - `elk.spacing.portsSurrounding` = 12 px on all sides.
  - Optional `considerModelOrder`, `forceNodeModelOrder`, `mergeEdges`, `coffmanGraham.layerBound`.
- **Container options:**
  - `elk.layered.spacing.edgeNodeBetweenLayers: 30`, `elk.spacing.edgeEdge: 20`, `spacing.nodeNode: 50`.
  - `elk.padding` = 24 on all sides, `nodeLabels.placement: [H_CENTER V_TOP, INSIDE]`.
  - `networkSimplex.nodeFlexibility: PORT_POSITION`.
  - Containers repeat the cycle-breaking and placement options.
- **Presets (`elk.preset`):**

  | Preset | Layering | Placement (root / containers) | BK alignment | Cycle breaking |
  |---|---|---|---|---|
  | `default` | NETWORK_SIMPLEX | BRANDES_KOEPF / BRANDES_KOEPF | **BALANCED** | **DEPTH_FIRST** |
  | `legacy` (≤ v11 output) | NETWORK_SIMPLEX | BRANDES_KOEPF / BRANDES_KOEPF | NONE | GREEDY |
  | `modelOrder` | NETWORK_SIMPLEX | NETWORK_SIMPLEX / BRANDES_KOEPF | NONE | GREEDY_MODEL_ORDER |
  | `depthFirst` | NETWORK_SIMPLEX | NETWORK_SIMPLEX / BRANDES_KOEPF | NONE | DEPTH_FIRST |

- **Edge labels** use `edgeLabels.inline: true`, `placement: CENTER`, with HEAD/TAIL for end labels.
- **Routing:** ELK's default is orthogonal. Mermaid then post-processes the result: clipping to shapes, line hops (`lineHops.ts`), subgraph feedback-edge handling, and `rounded`/`linear` curve interpolation.
- **12.1.0** added `elk.orientFeedbackEdges` (on by default).

Matching this means porting ELK layered faithfully, *including* its `java.util.Random`-seeded steps and Java collection iteration order, *and* porting Mermaid's adapter post-processing. merman did exactly this (55k + 7k lines of Rust).

elk-rs suggests the core is portable to Rust with near-exact parity: flat graphs matched elkjs to float rounding on all 5,000 nodes. Compound graphs are where the risk is. elk-rs matched elkjs on none of my compound graphs, which may be an options-mapping difference rather than an algorithm bug (*uncertain*).

ELK is **EPL-2.0**, a weak copyleft at file level. Shipping it in an iOS/Android app is fine: modified EPL files must be offered as source and the license text must ship. merman keeps it in a separate crate for exactly this reason. merfolk should do the same: keep EPL code in its own crate or module behind a feature flag, so that a permissive-only build (dagre-compatible) remains possible.

**Graphviz dot.** It has the best spline routing and mature clusters. But its layout style differs from both Mermaid engines, the C codebase is large and uses global state, and it struggles at 5,000 nodes even natively in practice (WASM build: 81 ms at 500 nodes, timed out at 5,000). It is not a parity path. It could serve as a reference for spline routing (Dobkin et al.).

**OGDF / MSAGL / libavoid.** These are useful as *references* (OGDF's crossing minimization variety, MSAGL's MIT spline routing, libavoid's incremental orthogonal connector routing). None is a good dependency: GPL, .NET, or LGPL static-link friction.

**Other Rust Mermaid renderers (prior art; see also `2026-11-01-merman-deep-dive.md` and `2026-11-01-prior-art.md`):**
- **merman** 0.9.3: parity-first. It has dugong (dagre), manatee (cose-bilkent, fCoSE), merman-elk-layered, a `TextMeasurer` trait, deterministic seeds, and cancellation and resource budgets.
- **mmdr** (`mermaid-rs-renderer` 0.3.1, MIT, 1.8k★): "same semantics, own layout". It uses a custom layered engine (median ordering, BK-inspired placement), a grid A* orthogonal router with occupancy costs, and fontdb text metrics. merman measured mmdr faster on small or simple diagrams, but merman faster overall (geometric mean 0.30× merman/mmdr). mmdr's flowchart quality is still under active overhaul.
- **ariel-rs** 0.4 (MIT): uses `dagre-dgl-rs` and claims 100-diagram pixel tests. Very young.
- **beautiful-mermaid-swift** (lukilabs): native Swift with ElkSwift and 6 diagram types. The upstream JS beautiful-mermaid moved from dagre to ELK in its v1.0.

### 2.3 Benchmark method

- **Machine and timing:** Apple M5 Pro, Node 24.21, Rust 1.99 release builds. Each engine and graph ran in its own process, with warm-up. Times are medians over 3–15 runs.
- **Graphs:** synthetic random DAG (mulberry32 seed 42):
  - L = round(√N) levels; nodes are 80–160 × 40.
  - 1.3N edges: 97% go forward 1–3 levels, 3% are back edges (cycles).
- **Compound variants:** 500 nodes, 25 clusters, one level of nesting.
  - c500: random membership; only 23 of 650 edges stay inside a cluster.
  - c500b: clusters banded by level; 26 intra-cluster edges.
  - c500c: BFS-grown clusters; 381 intra-cluster edges.
- **Settings:**
  - dagre: TB, nodesep and ranksep 50.
  - ELK: layered, DOWN, INCLUDE_CHILDREN.
  - Graphviz: `dot -Tplain`.
- **Binary sizes:** added size over a 286 KB hello-world, with `opt-level="z"`, LTO, strip and `panic=abort`.
- **Harness:** a scratch folder outside the repository (temporary). Rerun this harness on real phones before relying on mobile numbers.

| Engine | 50 | 500 | 5000 | c500 / c500b / c500c |
|---|---|---|---|---|
| @dagrejs/dagre 3.1.3 | 6.1 | 369 | timeout | throws / throws / 974 |
| dagre-d3-es 7.0.14 | 7.9 | 436 | timeout | TypeError / TypeError / 1,169 |
| elkjs 0.12.1 | 13.6 | 161 | 8,918 | 1,097 / 341 / 393 |
| Graphviz 16.1 (WASM) | 1.3 | 81 | timeout | 23 / 40 / 24 |
| dugong 0.9.3 | 0.57 | 13.0 | 1,363 | Err / Err / 28.6 |
| dagre crate 0.1.2 | 7.6 | 412 | timeout | NaN / NaN / 1,042 |
| rust-sugiyama 0.4.0 | 0.40 | 29.1 | 11,602 | n/a |
| elk-layout (elk-rs) 0.12.1 | 1.7 | 24.1 | 969 | 119 / 49 / 49 |
| layout-rs 0.1.3 (incl. SVG render) | 3.3 | 2,280 | timeout | n/a |

How to read this for mobile:
- Real Mermaid diagrams are mostly 5–150 nodes.
- Recent iPhones are within about 1.5× of M-series single-core speed. Mid-range Android is about 3–5× slower (*estimate, not measured*).
- So native dugong or ELK layout of a typical diagram costs about 1–10 ms on a phone, which fits a live-preview budget. Text measurement and rendering will probably cost more than layout.
- The "timeout" and 1–9 s results at 5,000 nodes show that huge diagrams need cancellation and time budgets (merman has both), not a faster algorithm.

## 3. Algorithm components (if we write or port our own)

Pipeline (Sugiyama et al. 1981; Gansner et al. 1993 for `dot`; ELK's phases follow the same skeleton):

| Phase | Options | Complexity / cost | Notes |
|---|---|---|---|
| 0. Preprocess | Self-loop removal, multi-edge merge, edge-label dummies (dagre doubles `minlen` and halves `ranksep`), compound nesting graph (Sander 1996; dagre "border nodes"; ELK hierarchical ports) | Linear | Most of the quirks live here. |
| 1. Cycle removal | Greedy (Eades–Lin–Smyth 1993), DFS, model-order variants (ELK `GREEDY_MODEL_ORDER`, `DEPTH_FIRST`), interactive | O(V+E) | Choice decides which edges "go backwards", which is very visible. Mermaid 12's default is DEPTH_FIRST. |
| 2. Layer assignment | Longest path (O(V+E), wide), **network simplex** (Gansner et al. 1993; minimises total edge span; no proven polynomial bound but fast in practice), Coffman–Graham (width-bounded), MinWidth, interactive | NS is about O(V·E) worst-case in practice; dominant cost in dagre for mid-size graphs | dugong benchmarks NS separately. A feasible-tree tie-break order changes outputs. |
| 3. Crossing minimisation | Layer sweep with **barycenter** or **median** (Eades–Wormald), plus transpose / greedy switch; random restarts (ELK `thoroughness`) | NP-hard even for 2 layers. Each sweep is O(E log V) with Barth–Jünger–Mutzel bilayer cross counting. Usually **the most expensive phase**; cost scales with dummy nodes (long edges). | Compound graphs need constrained ordering (Forster 2002) so clusters stay contiguous. This is where dagre is fragile. |
| 4. Coordinate assignment | **Brandes–Köpf** (2001, linear; four alignments, then BALANCED averages or NONE picks the smallest; note the 2020 erratum by Brandes, Walter & Zink fixing a bug in the original), network simplex on an auxiliary graph (dot; best quality, slower), linear segments | BK O(V+E) with dummies | Mermaid 12 switched BK alignment to BALANCED. |
| 5. Edge routing | Polyline through dummy points (dagre), **orthogonal** with hyperedge segment ordering (ELK default; Sander 2004 "orthogonal hyperedges"), **splines** (dot; Dobkin et al. 1997 "general-purpose edge router"; ELK splines), obstacle-avoiding orthogonal (libavoid; Wybrow et al. 2009), A* grid (mmdr, Mermaid's new `grid` router) | Orthogonal routing is roughly O(E log E) per layer gap. Visibility-graph routers grow superlinearly. | Mermaid renders ELK orthogonal routes with rounded corners and draws dagre polylines as basis curves. Routing is mostly a style choice. |
| 6. Post-process | Clip edges to node shapes, place labels, compute cluster bounds, line hops, recentre into a viewport | Linear | Mermaid's ELK adapter spends most of its 3k lines here. |

**Incremental / stable layout (live editing on mobile).**
- **dagre:** no support. Small edits can reshuffle everything, because network-simplex tie-breaks and sweep order cascade.
- **ELK:** supports `considerModelOrder` (NODES_AND_EDGES / PREFER_EDGES / PREFER_NODES), `forceNodeModelOrder`, `crossingMinimization.semiInteractive`, and `INTERACTIVE` strategies for cycle breaking, layering and crossing minimisation. The interactive strategies read existing node positions as constraints. Feeding back the previous layout's positions gives a "mental map" layout at some quality cost.
- **Literature:** North's DynaDAG (1995) and the follow-up work on dynamic layered drawing show that full stability needs a different objective (penalise movement), not just seeding.
- **Practical plan for merfolk:**
  - (a) Use declaration order as the deterministic tie-breaker everywhere (model order).
  - (b) Key nodes by stable IDs and animate between layouts in the view layer.
  - (c) Optionally use ELK interactive/semi-interactive modes with the previous positions for an "edit mode".
  - (d) Debounce, and run layout off the main thread with cancellation.
  - (e) Cache per-subgraph layouts. This is possible when a subgraph is laid out separately (SEPARATE_CHILDREN / dagre extraction).

**Expected size if writing our own layered engine:** about 3–5k lines for a dagre-class engine (dugong is 17k lines including tests and compatibility code). An ELK-class engine is 50k+ lines (merman-elk-layered is 55k).

## 4. Tree and force layouts

- **Tidy trees.**
  - Reingold–Tilford (1981) for binary trees.
  - Walker (1990) generalises to n-ary trees.
  - Buchheim, Jünger & Leipert (2002) make Walker linear-time. This is what d3-hierarchy `tree()` implements.
  - Mermaid's `tidy-tree` mindmap uses **van der Ploeg (2014) "Drawing non-layered tidy trees in linear time"** (`non-layered-tidy-tree-layout`), which handles variable node sizes without fixed layers. It runs as two half-trees mirrored around the root.
  - All of these are small (200–500 lines), deterministic, and cheap to make stable under edits.
- **cose-bilkent** (Dogrusoz et al., *Information Sciences* 2009, "A layout algorithm for undirected compound graphs"): a spring embedder with compound-node gravity, multi-level coarsening and incremental mode. It is iterative (about 2,500 iterations max), with O(V²) repulsion unless grid-accelerated (CoSE uses a grid). It is randomised, so a port must thread an explicit seed (merman's `manatee` does). It is Mermaid's default mindmap layout, and that makes mindmap parity depend on reproducing cytoscape's RNG and float order. For merfolk, offering tidy-tree as the better-looking, stable default for mindmaps is attractive.
- **fCoSE** (Balci & Dogrusoz, IEEE TVCG 28(12), 2022): spectral draft layout (fast; classical-MDS-like over sampled shortest paths), then constraint enforcement (fixed, alignment, relative placement), then a CoSE polish. It is up to about 2× faster than CoSE. Mermaid's architecture diagram relies on its alignment and relative-placement constraints. A port needs BFS distances, power iteration for the top-2 eigenvectors, and the CoSE force loop. MIT licensed.
- **Alternatives for "better than Mermaid" architecture diagrams:** stress majorization (Gansner, Koren & North 2004), or ELK `stress`/`force`. A grid or orthogonal router like Mermaid's new `grid` router fits architecture diagrams well, since they want orthogonal edges.

## 5. Fidelity: pixel parity vs. same semantics, better layout

| | Pixel/geometry parity with mermaid.js | Same semantics, own layout |
|---|---|---|
| **Pros** | Diagrams look "right" to users who know Mermaid. Golden tests against mermaid-cli give an objective oracle. Lower risk of surprise layouts. Existing Rust ports (dugong, merman-elk-layered, elk-rs) prove it is achievable. | Freedom to optimise for small screens (portrait aspect ratio, readable text, fewer crossings), stable incremental layout, smaller binaries, no EPL code. Can avoid known Mermaid pathologies (dagre cluster crashes, edges entering clusters badly). |
| **Cons** | A moving target: Mermaid changed the default engine, presets, BK alignment and cycle breaking within the last 2 months (12.0 → 12.1 → 12.2). Parity also depends on text metrics (browser `getBBox`, fonts), which native code can only approximate, so true *pixel* parity is unreachable. Merman explicitly disclaims it. Porting ELK means EPL-2.0 and about 55k lines to maintain or depend on. | High quality is a long tail: mmdr shows a year of tuning. No oracle, so you need your own quality metrics (crossings, bends, area, aspect ratio). Users will file "looks different from GitHub" bugs. |

**Recommended stance:** use **geometry-level parity as the default for families A and D**. That means the same algorithm, the same options and the same topology; small offsets from text metrics are expected, and pixel parity is not a goal. Treat it as a selectable *engine*, not as the whole architecture:
- `layout: elk` (default, Mermaid 12 parity)
- `layout: dagre` (Mermaid ≤11 parity, permissive license)
- later `layout: merfolk-*` engines tuned for mobile, for example a portrait-friendly layered variant with model-order stability

For families B, C, E and F the "layout" is deterministic arithmetic. Port Mermaid's formulas so the output matches closely, then improve readability on small screens through theme/config knobs rather than different algorithms.

## 6. Text measurement dependency

- **Every engine takes sizes as inputs.**
  - dagre: `width`/`height` on nodes and labelled edges.
  - ELK: `width`/`height` on nodes and labels; it also sizes containers from children plus padding and label size.
  - Graphviz: computes sizes itself from its own font metrics, which is a parity hazard.
  - fCoSE: node dimensions.
  - None of them calls back into a text system during layout. Sizes are precomputed in a pass before layout.
- **Mermaid's approach:** it renders each label (SVG `<text>` or HTML `foreignObject`, with wrapping at `wrappingWidth`, markdown, KaTeX) into the hidden DOM, calls `getBBox()`, computes the shape size from the label size and padding, *then* runs layout. Several measurements happen per label (wrap modes, edge labels, cluster titles measured unwrapped in v12). Diagram-specific code (sequence, gantt, C4) measures text directly as it lays out.
- **What merfolk needs:**
  - A `TextMeasurer` trait (`measure(text, style, max_width) -> {width, height, lines, baseline}`) in the core. Implement it with platform shaping on device (CoreText/TextKit; Android `StaticLayout`/`Paint`) so measured and drawn text agree. merman's trait shows the API surface this grows into: HTML vs. SVG text, bbox-x overhang, computed-length probes.
  - A deterministic fallback measurer (bundled font + `rustybuzz`/`swash`, or calibrated advance tables) for headless tests and golden files.
  - Memoisation keyed by `(text, style, wrap width)`. Layout asks repeatedly.
  - A two-phase API (`measure → layout → render`) so the native view layer can run measurement on the UI thread when the platform requires it, and layout on a worker.
- Shape geometry (diamond, hexagon and other node shapes grow non-linearly with label size) also belongs to the pre-layout sizing step and must match Mermaid's shape formulas for parity.

## Implications for merfolk

1. **Before writing layout code, decide whether to build on merman.** merman already has a dagre port that is bit-exact and fast, cose-bilkent/fCoSE ports, a Mermaid-12 ELK layered port, a text-measurer trait, determinism, cancellation, and Android/Apple bindings. Options:
   - (a) Depend on merman's layout crates (dugong / manatee / merman-elk-layered). Their READMEs say these are "implementation dependencies", not a supported API surface, so expect churn. Consider pinning or forking, or asking upstream for a stable layout API.
   - (b) Contribute to merman.
   - (c) Write our own.
   Doing (c) for family A alone is many person-months of work for parity.
2. **Core abstraction (write it ourselves, in week 1).**
   - The layout input: a layout IR of nodes with measured sizes and shape, edges with label sizes and end-label sizes, a cluster tree with title sizes, direction, per-cluster direction, model order, and options.
   - The layout output: node positions, cluster rects, edge polylines or bezier control points, and label positions.
   - A `LayoutEngine` trait with cancellation and budgets, plus a `TextMeasurer` trait.
   - Keep it independent of any one engine's data model.
3. **Order of work:**
   1. **Families B/E/F (sequence, gantt, timeline, gitGraph, pie, xy, quadrant, kanban, packet, block, treemap).** Port Mermaid's arithmetic. This yields broad coverage cheaply and exercises the text-measurement pipeline end to end.
   2. **Layered engine.** Ship `layout: dagre` first: port or depend on dugong-equivalent dagre-d3-es 7.0.14 behaviour plus Mermaid's cluster-extraction wrapper. It is MIT, about 250 KB, and sub-millisecond for typical diagrams. Then ship **ELK layered** as the parity default, either `merman-elk-layered` or elk-rs (verify its compound behaviour first), kept in an **isolated EPL-2.0 crate behind a feature flag**. Port Mermaid's ELK adapter options and presets from section 2.2 and its post-processing (clipping, line hops, feedback-edge handling). Add golden tests against mermaid-cli 12.x: compare topology, ranks, order and coordinates with tolerance, not pixels.
   3. **Trees:** non-layered tidy tree (mindmap `tidy-tree`), Buchheim/Walker (treeView). Small effort.
   4. **Force/constraint:** cose-bilkent (mindmap default) and fCoSE with constraints (architecture). Seeded and deterministic. Port, or depend on `manatee`.
   5. **Mobile-first improvements:** model-order stability, layout caching and animation for live editing, ELK semi-interactive mode for edit sessions, portrait-aware options (for example auto-switching LR→TB when the aspect ratio is bad), plus an optional orthogonal grid router (like Mermaid's `grid` or libavoid concepts) for architecture.
4. **Avoid as dependencies:** Graphviz (different look, C global state), OGDF (GPL), MSAGL (.NET), layout-rs and rust-sugiyama (no clusters, poor scaling), the Actrium `dagre` crate (silent NaNs).
5. **Licensing:** a permissive-only build (MIT dagre + own code) must stay possible. ELK (EPL-2.0) is acceptable for app distribution but must be isolated, with notices shipped. libavoid (LGPL) is best avoided on iOS.
6. **Performance targets:** under 5 ms layout for 100-node flowcharts on a mid-range phone. Hard cancellation and budgets for diagrams over 1,000 nodes. Layout off the main thread. Rerun the benchmark harness (section 2.3) on real devices once bindings exist.

## Open questions / uncertain items

- Why elk-rs compound output differs from elkjs: options mapping, a hierarchy-handling bug, or randomness? This needs investigation before choosing elk-rs over merman-elk-layered.
- Mermaid's `grid` layout (an orthogonal router on develop): which diagram uses it in a release (architecture?) and when it ships.
- How much merman's layout crates can be used standalone (API stability, license notices, binary size of merman-elk-layered alone).
- Footprint of Java ELK on Android (EMF/Guava). Not measured.
- Mobile CPU timings are extrapolated, not measured.

## Sources

- Mermaid layouts docs: https://mermaid.js.org/config/layouts.html
- Mermaid 12.0.0 release notes: https://github.com/mermaid-js/mermaid/releases/tag/mermaid@12.0.0
- @mermaid-js/layout-elk 1.0.0 release (presets): https://github.com/mermaid-js/mermaid/releases/tag/@mermaid-js%2Flayout-elk@1.0.0
- @mermaid-js/tiny 12.1.0 (orientFeedbackEdges): https://github.com/mermaid-js/mermaid/releases/tag/@mermaid-js%2Ftiny@12.1.0
- Mermaid source (ELK adapter, dagre wrapper, cose-bilkent, swimlanes, grid router): https://github.com/mermaid-js/mermaid/tree/develop/packages/mermaid/src/rendering-util/layout-algorithms
- npm registry metadata (mermaid, @dagrejs/dagre, dagre-d3-es, elkjs, cytoscape-fcose, cytoscape-cose-bilkent, non-layered-tidy-tree-layout, @hpcc-js/wasm-graphviz): https://registry.npmjs.org/
- dagre: https://github.com/dagrejs/dagre
- dugong / manatee / merman-elk-layered (merman): https://github.com/Latias94/merman , https://crates.io/crates/dugong , https://crates.io/crates/manatee
- merman alignment dashboard: https://github.com/Latias94/merman/blob/main/docs/alignment/STATUS.md
- Rust dagre port (kookyleo/Actrium): https://github.com/kookyleo/dagre-rs , https://crates.io/crates/dagre
- TangleGuard dagre-rs: https://github.com/TangleGuard/dagre-rs
- dagre-dgl-rs / ariel-rs: https://github.com/rinfimate/dagre-dgl-rs , https://docs.rs/crate/ariel-rs/latest/source/README.md
- mermaid-dagre / mermaid-rs (cmwright): https://github.com/cmwright/mermaid-rs
- elk-rs: https://github.com/openedges/elk-rs , https://crates.io/crates/elk-layout
- elkrs (Gitee, byte-exact ELK 0.11 port, not evaluated): https://gitee.com/daoos_admin/elkrs
- ElkSwift: https://swiftpackageregistry.com/lukilabs/elk-swift
- beautiful-mermaid-swift: https://swiftpackageregistry.com/lukilabs/beautiful-mermaid-swift ; beautiful-mermaid v1.0.0: https://newreleases.io/project/github/lukilabs/beautiful-mermaid/release/v1.0.0
- elk-go (D2): https://pkg.go.dev/github.com/d2lang/elk-go
- elkjs: https://github.com/kieler/elkjs ; ELK layered reference: https://eclipse.dev/elk/reference/algorithms/org-eclipse-elk-layered.html
- mmdr (mermaid-rs-renderer): https://github.com/1jehuang/mermaid-rs-renderer
- layout-rs: https://github.com/nadavrot/layout
- rust-sugiyama: https://github.com/paddison/rust-sugiyama
- ascii-dag: https://github.com/AshutoshMahala/ascii-dag
- Graphviz license (EPL-2.0): https://gitlab.com/graphviz/graphviz/-/blob/main/LICENSE
- OGDF license: https://github.com/ogdf/ogdf
- MSAGL: https://github.com/microsoft/automatic-graph-layout
- Adaptagrams / libavoid (LGPL-2.1): https://github.com/mjwybrow/adaptagrams
- fCoSE paper: https://repository.bilkent.edu.tr/items/55a78447-18b6-48b7-ab69-7518f6af7ef7 ; cytoscape-fcose: https://github.com/iVis-at-Bilkent/cytoscape.js-fcose
- cose-bilkent: https://github.com/cytoscape/cytoscape.js-cose-bilkent
- non-layered-tidy-tree-layout: https://github.com/stetrevor/non-layered-tidy-tree-layout
- Classic papers (from background knowledge; not re-fetched): Sugiyama, Tagawa & Toda 1981 "Methods for visual understanding of hierarchical system structures"; Gansner, Koutsofios, North & Vo 1993 "A technique for drawing directed graphs" (IEEE TSE); Eades, Lin & Smyth 1993 (greedy FAS); Eades & Wormald 1994 (median heuristic); Barth, Jünger & Mutzel 2002/2004 (bilayer cross counting); Brandes & Köpf 2001 "Fast and simple horizontal coordinate assignment" (GD) and Brandes, Walter & Zink 2020 erratum (arXiv:2008.01252); Sander 1996 (compound directed graphs); Forster 2002 (crossing reduction in compound layered graphs); Dobkin, Gansner, Koutsofios & North 1997 (spline edge router); Wybrow, Marriott & Stuckey 2009 "Orthogonal connector routing"; North 1995 "Incremental layout in DynaDAG"; Reingold & Tilford 1981; Walker 1990; Buchheim, Jünger & Leipert 2002; van der Ploeg 2014 "Drawing non-layered tidy trees in linear time"; Dogrusoz et al. 2009 (CoSE); Gansner, Koren & North 2004 (stress majorization).
