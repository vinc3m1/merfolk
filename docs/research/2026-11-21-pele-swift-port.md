# Pele layout port to Swift: decisions and differential results

Date: 2026-11-21T19:17-08:00
Author: merfolk porting notes
Scope: milestone 2, step 2 in the [native architecture doc](../design/2026-11-16-native-architecture.md) (§12): the Swift twin of the [Kotlin Pele port](2026-11-21-pele-kotlin-port.md), checked against Pele itself (§6.5). The owner approved cloning Pele and pele-rs at pinned commits into a scratch directory; neither is vendored.

Tags: **[M]** measured in this run. **[S]** read in source code. **[I]** inference.

## Result

- **Bit-identical to Pele 3a2f075 on all 1,276 bake-off inputs** (1,270 real flowcharts, plus c500, c500b, c500c, dag50, dag500 and dag5000), with ε = 0 [M]. Node boxes, every route coordinate, label positions and the drawn curves (`routePath`, flattened) all match. `compare.mjs --strict` passes.
- **Also identical on 6,465 more inputs** [M]: the 15 extra c500 seeds and 6,450 variants from `variants.mjs` (labels, edge lengths 2 and 3, per-group directions, `tracks` and `straight`).
- **And on 1,290 inputs with self-loops** [M] (`loops.mjs`, 2,331 loops; added 2026-11-21T19:39-08:00 after review). Before that, both runners wrote no drawn points for a self-loop's empty route where `run_pele.ts` writes one `[null,null]` point, so `--strict` failed on any self-loop; the runners now match.
- **No difference needed explaining**, except one crash that both ports had and Pele does not (next section).
- **Quality metrics equal Pele's field for field** (harness `metrics.ts`, every field but timing, on the six synthetic inputs and the 15 seeds) [M]. They are the bake-off's numbers: c500 32,867 crossings, c500b 16,858, c500c 2,844, dag50 85, dag500 4,614, dag5000 286,907; 62 crossings in total over the 1,270 fixtures; no failures, no non-finite values, no invariant breaks.
- **Work units equal the Kotlin twin's**: every `work.charge` call sits at the Kotlin spot with the same unit expression (checked side by side) [S]. A reviewer measured equal units on 4,291 inputs [M]. Both test suites now assert the same constant (14,796; 610 since Pele's steps were weighed by their cost on 2026-12-01) on one hand-built graph, so a charge changed in one language only fails CI. The unit tests also check that the units are the same every run and that a budget cut stops the layout.

## One bug, in both ports

In a flat (ordered) compound layout, `routeCrossings` reads `r[0]` of every edge's route. An edge from a group to its own member (Pele's "stray" edge) has no route yet at that point; it gets one only at the end of `compoundLayout`. JavaScript reads `undefined` and adds no segment. The Kotlin port threw `IndexOutOfBoundsException` (which `PeleLayout.layout` does not catch) and the Swift port trapped [M]. Smallest case: group G {a, b}, node c, edges c → a, c → b, G → a.

Both ports now skip a route of fewer than 3 values there, which is what JavaScript does in effect. Pele, Kotlin and Swift then agree (250 × 190), and a unit test in each language covers it. The bake-off inputs never hit it: none has a stray edge in a layout that takes the flat path [I].

## Timings

Median ms per layout, Apple M5 Pro, release builds, 7 timed runs after one warm-up (5 for the fixtures), one process per synthetic input [M]. The machine was busy with other agents during the run, so Pele's numbers are higher than in the Kotlin note; compare the columns with each other, not across notes.

| Input | Pele (Node 24.21) | pele-rs | Swift |
|---|---|---|---|
| dag50 | 1.05 | 0.12 | 0.24 |
| dag500 | 9.99 | 2.71 | 4.31 |
| dag5000 | 81.0 | 35.6 | 54.6 |
| c500 | 18.0 | 9.07 | 12.2 |
| c500b | 15.9 | 7.09 | 9.23 |
| c500c | 8.64 | 3.66 | 6.47 |
| fixtures, median / p90 | 0.0073 / 0.030 | 0.0034 / 0.011 | 0.0135 / 0.039 |

Swift sits between Pele and pele-rs on the large graphs. On the tiny fixtures it is slower than both: a few microseconds per layout go to allocating many small arrays and to the `Control` lock, charged a handful of times per layout [I]. Nothing has been tuned yet. Profiling, and fewer `Graph` property accesses in the hot loops of `reduceCrossings` and `position`, are the obvious first steps if phone timings ask for it.

## What was ported

The five Kotlin files, line by line, in `swift/Sources/MerfolkCore/Layout/Pele/`, all `package` access:

| Kotlin | Swift | Lines | From |
|---|---|---|---|
| `PeleLayered.kt` | `PeleLayered.swift` | 2,911 | `src/layout/layered.ts` |
| `PeleCompound.kt` | `PeleCompound.swift` | 1,252 | `src/layout/compound.ts` |
| `PeleEdges.kt` | `PeleEdges.swift` | 307 | `src/svg/edges.ts`: `sideReach`, `routePath`, `markerTrim`, `written` |
| `PeleJs.kt` | `PeleJs.swift` | 155 | JavaScript number behaviour |
| `PeleLayout.kt` | `PeleLayout.swift` | 103 | merfolk: validation, work, entry point |

Not ported, as in Kotlin: `lanes.ts`, `components.ts`, shape clipping, label wrapping. The planner and scene still use the milestone 1 layout; switching engines is the integration step.

## Decisions

- **Ported from the Kotlin, checked against the TypeScript.** The Kotlin port was already bit-identical, so Swift follows it line by line (same names, order, comments and work charges), which keeps the twins easy to diff. The upstream TypeScript stays the reference for the differential test.
- **Swift differences, each marked `Swift:` in the code:**
  - **Shared arrays.** Kotlin arrays are references and Swift arrays are values. The arrays upstream changes in place through the layer graph (order, positions, end offsets, the adjacency lists `position()` sorts) are `var`s of a `final class Graph` and are read and written only through it, never through a stale local copy. `xs` and other changed arrays go `inout`. A level's items and its group's children share one `IntBox`, as upstream shares one array.
  - **Min and max.** `Swift.min`/`max` differ from JavaScript on NaN and on signed zeros; `Js.min`/`Js.max` match it, and every Double min or max uses them. `kotlin.math` already matches, so Kotlin has none.
  - **Sorting.** Swift's `sort` is not documented as stable, so every sort goes through `StableSort`, the same hand-written merge sort as the Kotlin.
  - **Ranges.** `a..<b` traps when `a > b`, where Kotlin's `until` is empty, so such loops use `stride` or `while`.
  - **No force unwraps.** Dictionary lookups that always succeed on valid input (`levelOf`, `portOf`, `routes`, the layout cache) fall back to a spare value instead of `!`. Where Kotlin writes `!!` on an optional array (`EFK`, `ETK`, `empty`, `place`, `GRP`, `groupParent`, `pieces`, `byRank`), Swift uses `?[i]`, `?? 0`, `if let` or `guard let`, with the same result on every path the layout takes. (The first version still had 18 such `!`, each guarded; review found them.)
  - **Typed throws.** `Work.charge` throws `Stopped`; `PeleLayout.layout` catches it and returns "stopped".
  - **No hash-ordered iteration.** The Set in `inheritCrossedDirections` is iterated in Kotlin; its result does not depend on order, and Swift walks an array in parent order instead.
- **Validation** is the Kotlin's, unchanged (finite sizes ≥ 0 and ≤ 10⁶, `span` may be +∞, `seq` finite, parents in range, no cycle, nesting ≤ 64, edge ends in range, `minlen` 1 to 10, at most 100,000 nodes plus edges). Since review, both ports also reject a caller's `groups` or `orderOnly`: only the compound layout sets those, per group, and a caller's could trap (a group index out of range), loop without charging work (a cycle of group parents) or return an empty layout.
- **The differential runner** is the `MerfolkPeleDiff` executable target (like `swift/Fuzz`, not a product). It writes the same JSON as `run_pele.ts` and Kotlin's `PeleDiff`, including label positions and drawn curves.
- **`tools/check-float-ops.sh`** now checks `Pele*` in both languages, and turns globbing off so its name patterns are not expanded against the current directory.

## Maths functions

The same as in the [Kotlin note](2026-11-21-pele-kotlin-port.md#maths-functions): beyond sqrt, abs, floor, ceil, min and max, the ported code uses only `Math.hypot` (`Js.hypotOf`, V8's two-argument algorithm), `Math.round` (`Js.round`, JavaScript's halves-up rounding, unlike Swift's `rounded()`) and `Math.sign` (`Js.sign`). `edges.ts` also calls `Math.atan2`, `Math.cos`, `Math.sin` and `Math.PI` (lines 367–371, in `arc`, which samples paths for the fill checks) and `Math.hypot` in `loopPath` (line 525); neither function is ported.

## Known gaps before integration

- **Self-loops are not drawn.** Pele's layout gives a self-loop (`A --> A`) an empty route; Pele's SVG step draws it with `loopPath` (`src/svg/edges.ts`, which calls `Math.hypot` at line 525). Neither port has `loopPath` yet, so switching the planner to this engine as it stands would drop every self-loop. Port it (with `Js.hypotOf`) in both languages before or with the switch, and draw loops with it in the diff runners.

## How to rerun

See `tools/layout-bakeoff/README.md` ("Differential test of the ports").
