# Pele layout port to Kotlin: decisions and differential results

Date: 2026-11-21T19:04-08:00
Author: merfolk porting notes
Scope: milestone 2, step 2 in the [native architecture doc](../design/2026-11-16-native-architecture.md) (§12): Pele's layout core in Kotlin, checked against Pele itself (§6.5). The Swift port follows from this code. The owner approved cloning Pele and pele-rs at pinned commits into a scratch directory; neither is vendored.

Tags: **[M]** measured in this run. **[S]** read in source code. **[I]** inference.

## Result

- **Bit-identical to Pele 3a2f075 on all 1,276 bake-off inputs** (1,270 real flowcharts, plus c500, c500b, c500c, dag50, dag500 and dag5000), with ε = 0 [M]. Node boxes, every route coordinate, label positions and the drawn curves (`routePath`, flattened) all match.
- **It is also identical on 6,465 more inputs** [M]:
  - the 15 extra c500 seeds;
  - 6,450 variants (`tools/layout-bakeoff/variants.mjs`) that use what the bake-off leaves out: edge labels, edge lengths of 2 and 3, per-group directions, and the `tracks` and `straight` styles.
- **No difference needed explaining.** Pele uses no JavaScript-specific number behaviour that the port could not reproduce exactly (see "Maths functions").
- **pele-rs cross-check** [M]:
  - The Kotlin port equals pele-rs on dag50, dag500, dag5000 and 1,266 of 1,270 fixtures. It differs on c500/b/c, on all 15 seeds, and on 4 fixtures, which is the set the bake-off traced to Pele commit `44d7112`.
  - With that commit's one line taken out of the Kotlin `rank()`, the port equals pele-rs on all 1,291 inputs. pele-rs ports Pele `36e584d`, and `44d7112` is the only layout change between `36e584d` and `3a2f075`.
- **Quality metrics are the bake-off's, to the unit** (harness `metrics.ts`) [M]:

| Input | Crossings | Edge length (Mpx) | Foreign-cluster edges | Invariant breaks |
|---|---|---|---|---|
| c500 | 32,867 | 14.34 | 0 | 0 |
| c500b | 16,858 | 6.34 | 0 | 0 |
| c500c | 2,844 | 2.50 | 0 | 0 |
| dag50 | 85 | 0.035 | – | 0 |
| dag500 | 4,614 | 1.80 | – | 0 |
| dag5000 | 286,907 | 94.5 | – | 0 |
| c500c seed 5 | 3,084 | 2.20 | 1 (the 8 px corner clip) | 0 |
| 1,270 fixtures | 62 in total | 0.498 in total | on 1 fixture (`…title_margins_extreme_nested_030`) | 0 |

No failures, no non-finite values, no child outside its parent, no sibling overlap, and every leaf-to-leaf edge ends on its nodes' borders [M].

## Timings

Median ms per layout on an Apple M5 Pro, one process per engine [M].
- **Pele 1.13.0**: Node 24.21, 7 timed runs per input.
- **pele-rs**: release build, 7 timed runs.
- **Kotlin**: JDK 25 (Temurin) through `./gradlew :merfolk-core:peleDiff`, 30 timed runs after one warm-up. The JIT warms up over the first inputs: the first timed c500 run took 36.6 ms.

| Input | Pele (TS) | pele-rs | Kotlin (JVM) |
|---|---|---|---|
| dag50 | 0.17 | 0.11 | 0.22 |
| dag500 | 4.12 | 2.46 | 3.36 |
| dag5000 | 50.9 | 30.8 | 35.3 |
| c500 | 16.9 | 8.07 | 14.8 |
| c500b | 9.30 | 6.16 | 10.0 |
| c500c | 6.20 | 3.27 | 7.61 |

Kotlin is between Pele and pele-rs. Desktop JVM times say little about ART on a phone; the milestone records device times separately [I].

## What was ported

| Pele file (3a2f075) | TS lines | Kotlin file | Lines |
|---|---|---|---|
| `src/layout/layered.ts` | 2,227 | `PeleLayered.kt` | 2,706 |
| `src/layout/compound.ts` | 944 | `PeleCompound.kt` | 1,124 |
| `src/svg/edges.ts`: `sideReach`, `routePath`, `markerTrim`, `written` | ~210 of 549 | `PeleEdges.kt` | 281 |
| (JavaScript behaviour) | – | `PeleJs.kt` | 217 |
| (merfolk: validation, work, entry point) | – | `PeleLayout.kt` | 97 |

They live in `kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/layout/pele/`, all `internal`.

Not ported, on purpose:
- `lanes.ts` (swimlane, a Pele-only family) and `components.ts` (`wrapComponents`, used by class diagrams). Neither is on merfolk's family list before milestone 5, and the bake-off cannot test them.
- Shape clipping (`svg/shapes.ts` `insetRoute`/`endSide`): it is per-shape SVG geometry, and merfolk has its own outlines (`Outline.clip`). The integration step decides how the two meet.
- Label wrapping (`text/label.ts`): merfolk measures and wraps labels itself (planner, test measurer).

## Decisions

- **A line-by-line port, upstream structure kept.** Same functions, in the same order, with the same names and comments, so an upstream diff can be applied by hand in both languages. Each file has a header with its source path, the commit and the MIT notice. `THIRD_PARTY_NOTICES.md` has Pele's licence.
- **Plain data, no Kotlin-only idioms.**
  - Typed arrays became `IntArray`/`DoubleArray`, and JavaScript `number[]` became small `IntList`/`DoubleList` classes.
  - Closures became local functions.
  - Functions that return a pair either return their values one at a time or write them into an out array.
  - A `Map` or `Set` that is only looked up became a `HashMap` or a flag array. The one map whose iteration order is visible, `assignTracks`' `byRank`, is an array plus an insertion-order list.
  - No hash-ordered iteration is left.
- **Sorting.** JavaScript's sort is stable, and every comparator Pele passes is a consistent order once NaN counts as 0 (checked one by one). So `StableSort`, a hand-written merge sort that takes from the right only when strictly less, gives V8's order. It is written out so the Swift twin (whose `sort` is not documented as stable) can be the same code. Pele's own insertion and merge sorts (`sortRange`, `sortByBary`) are ported as they are.
- **The traps pele-rs noted** [S, M]:
  - `position()` sorts the successor and predecessor lists in place, and later passes read them in that order. The port shares the arrays the same way.
  - The compound layout caches layered results and returns the cached objects. Ported as is, with `Object.is` for the cache key (`Js.same`).
  - A snapshot keeps the route arrays themselves. That is safe because a route is replaced, never changed in place, inside the layout.
  - A level's `items` is the same list as its group's `children`, as upstream shares one array. The Swift twin needs a reference type or care there.
- **One upstream detail adjusted.** Pele shares two curve-sampling buffers (`LINE_A`, `LINE_B`) across all layouts. The port gives each `assignTracks` call its own, so layouts on different threads cannot meet. The values are the same.
- **Input validation before layout** (`PeleLayout.validate`, native architecture doc §10):
  - spacing, and every size, finite, ≥ 0 and ≤ 1e6 (`LayoutValidation.MAX_SIZE`); a side `span` may also be +∞, which Pele uses for groups;
  - `seq` finite;
  - every parent −1 or a node index;
  - parent chains at most 64 deep, with no cycle (Pele itself survives cycles by lifting groups out, and a test shows it);
  - edge ends in range, and `minlen` 1 to 10 (the existing `LayoutValidation` range);
  - nodes plus edges ≤ 100,000.

  An invalid graph gets a message and never reaches the layout. The 40-node graph with NaN sizes that hangs Pele is rejected.
- **Work budget and cancellation.**
  - `Work(control).charge(units)` calls `Control.charge` and throws an internal `Stopped` when it returns false. `PeleLayout.layout` catches it and returns "stopped". The Swift twin uses `throws`.
  - Units are deterministic and charged at loop level, so a budget cut falls at the same place in both languages. Each pass over the layer graph costs its size: a crossing count, a sweep, a coordinate variant, a settle pass, the final routing. The pairwise loops (transpose, track assignment, the crossing bands in `routeCrossings`) cost the pairs they compare. The exact spots are the `work.charge` calls.
  - Tests check that units are the same every run, that a budget one unit short stops the layout and an exact one does not, and that cancellation stops it.
  - Since 2026-12-01 a loop's steps are weighed by their measured cost (`Weight` in `PeleLayout.kt`, 256ths of a unit, the remainder carried), and crossing reduction is optional work that stops at its share of the budget with the best order so far ([render limits](../design/2026-12-01-render-limits.md), "Pele's units and optional work"). Without a budget, as the differential runs, the port is still Pele's bit for bit (939 inputs on 2026-12-01); under a budget whose share runs out, its layout differs from Pele's by design.
- **The differential runner** is `PeleDiff` in the test source set, run with `./gradlew :merfolk-core:peleDiff`. It writes the same JSON as the harness's `run_pele.ts`, plus label positions and drawn curves, so `compare.mjs` and `metrics.ts` read both alike. `compare.mjs --strict` fails on any difference.

## Maths functions

Pele's layout core calls these `Math` functions beyond sqrt, abs, floor, ceil, min and max [S]:

| Function | Where | How the port handles it |
|---|---|---|
| `Math.hypot` | `layered.ts` 1508 (`assignTracks` → `reaches`); `compound.ts` 320 (`routeCrossings` → `onRun`); `edges.ts` 98 (`routePath` → `unit`) | `Js.hypotOf(a, b)`, V8's algorithm for two arguments: `max = max(|a|, |b|)`, then `sqrt((|a|/max)² + (|b|/max)²) * max`. V8's Kahan compensation is 0 for the first term, so it never changes a sum of two. Matched V8 on 5 million random pairs [M]. The JVM's and Apple's `hypot` are not guaranteed to agree with it in the last bit. |
| `Math.round` | `compound.ts` 285 (band count, `round(sqrt(count))`); `edges.ts` 284 (`written`) | `Js.round(x)`: `floor(x)`, plus 1 when `x - floor(x) ≥ 0.5`, with −0 kept for −0.5 ≤ x < 0. `x - floor(x)` is exact, so the test is exact. Matched V8 on 5 million random values and the edge cases (±0.5, 0.49999999999999994, 2^52 − 0.5) [M]. Kotlin's `round` rounds halves to even, so it is not used. |
| `Math.sign` | `edges.ts` 95, 164, 165 (`routePath`) | `Js.sign`: comparisons only. |
| `Math.min`/`Math.max` | everywhere | `kotlin.math.min`/`max` already match JavaScript on NaN and signed zeros. Swift's do not, so the Swift twin needs its own. |

There are no transcendental functions (sin, cos, atan2, exp, log, pow) and no `**` in the ported code. `tools/check-float-ops.sh` now covers the `Pele*.kt` files. They are checked in Kotlin only until the Swift twin lands; then `Pele*` moves into the both-languages list.

## What the integration step needs

1. **A mapping from merfolk's model to `CNode`/`CEdge`**, as Pele's flowchart renderer builds them:
   - `seq` in declaration order;
   - `span` = side − 24 for nodes and +∞ for groups;
   - group padding, and a top pad for the title;
   - `minW` for the title width;
   - `headRoom` for the arrowhead;
   - label sizes swapped for LR/RL.

   Also the per-group `dir` from subgraph parsing, with `inheritCrossedDirections` (ported) applied first, as Pele does.
2. **Self-loops.** Pele leaves them out of the layout. Its flowchart renderer grows the node and draws the loop itself (`loopPath`, not ported). Decide whether to port that or keep merfolk's own loop drawing.
3. **Edges to a group, and node-to-own-group edges** ("stray"), are drawn centre to centre by Pele. That is the bake-off's known quality item.
4. **Clipping and markers.** Clip route ends to merfolk's shapes (Pele's `insetRoute`/`endSide`, or `Outline.clip`). Then `routePath` with `markerTrim` and `sideReach` gives the curves. `EdgePath` is already commands plus numbers, ready for the scene.
5. **Diagnostics.** A validation failure from `PeleLayout.layout` should become a diagnostic. "Too many nodes and edges" maps to `MF3006` (too large to lay out). The others are internal errors, since the planner builds the input. A "stopped" result maps to `MF3004`/`MF3005` from `Control.stopReason`.
6. **Corpus.** Switching engines changes every layout in `conformance/`, so the fixtures' expected layouts and scenes are regenerated and reviewed in that step.
7. **The Swift twin** ports these five files line by line and adds `swift run pele-diff`. It should reach the same result: identical on the 1,276 inputs and the variants.

## How to rerun

See `tools/layout-bakeoff/README.md` ("Differential test of the ports").
