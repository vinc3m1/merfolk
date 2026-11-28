# Pele layout in the Swift core: the twin of the Kotlin integration

Date: 2026-11-21T20:20-08:00
Author: merfolk integration notes
Scope: milestone 2. This is the Swift twin of the [Kotlin integration](2026-11-21-pele-kotlin-integration.md). `Merfolk.scene` in Swift now lays out every flowchart with the Swift Pele port and draws subgraphs. MerfolkUIKit and the iOS demo show them too. That doc holds the decisions; this one records only what the Swift port added or checked.

Tags: **[M]** measured in this run. **[S]** read in source code. **[I]** inference.

## What was ported

The code follows the Kotlin files line by line, under the same names and in the same order:

- the Pele glue: `PeleCluster.swift`, `PeleShapes.swift` and `loopPath`;
- `LayoutFlowchart.swift`, and the changes to `LayoutGraph`, `Planner`, `Scene`, `SceneBuilder`, `Theme`, `HitTest`, `EstimatedSize` and `Merfolk`;
- the conformance writer (`SceneJson.swift`) and the fuzz scene checks;
- the tests: `LayoutTests` (from `LayoutTest.kt`), plus the new cases in the AccessibilityOrder, EstimatedSize, HitTest and PeleLayout tests.

Removed:

- `LayeredLayout.swift` and its test;
- the Swift-only entry in `tools/check-float-ops.sh`;
- the subgraph branch's `MF2007` fallback, which was dropped in the merge.

## Swift-specific choices

- **Ids are keyed by UTF-16 code units.** This applies to every id map in the layout, the scene and the tests (`[[UInt16]: Int]`), as in the parser.
- **Sorts go through `StableSort`.** Kotlin's `sortedWith` is stable. Every comparator here breaks ties by index, so any correct sort would agree anyway.
- **Two-argument min uses `Js.min`.** This covers `clusterTitleX` and `loopPath`. Rounding up (`ceil`) is `.rounded(.up)`.
- **A local name is qualified once.** The local `endSide` hides the function of the same name in its own initial value, so the call is written `MerfolkCore.endSide`.
- **There is no recursion.** The ancestor walks use the same hop caps as Kotlin. The reading order uses an explicit stack.
- **Some reads have extra guards, with no change to the output.** The scene builder checks that a route's axes match its points. Its path-command reader checks bounds before it reads arguments. Kotlin would throw in those cases; the layout never produces them.

## Results

- **Conformance [M].** 144 fixtures: 144 passed, 0 pending, 0 failed. The largest decimal difference is 0.000. No expected file was edited. `MERFOLK_REGEN_FIXTURES=1` leaves the tree clean. Kotlin and Swift disagreed nowhere.
- **Byte identity [M].** A throwaway test in each language dumped the layout and scene JSON for the 418 `LayoutTest` sources, writing every double as its bit pattern rather than rounded to three decimals. The two dumps were identical, file for file.
- **Pinned generators [M].** `LayoutTests` reproduces Kotlin's random sources through `KotlinRandom`. Their totals are 35,280 and 27,426 UTF-16 units.
- **Fuzz [M].** A 5-minute release `structured` run covered 6,117,689 inputs and found nothing.
- **iOS [M].** The MerfolkUIKit tests and the demo UI tests pass on an iPhone 17 simulator (iOS 27.0). The subgraph sample renders as the Android demo does: the same layout, palette slots and title placement.
