# Phone fit: the adaptive planner's first tier

- **Status**: Built (Kotlin and Swift cores, all four views). The choices below are the implementer's where the plan left them open; none needs the owner before it can ship, but the width-class table and the hysteresis margin are tunable.
- **Date**: 2026-11-21T21:47-08:00
- **Revised**: 2026-11-22T01:53-08:00 (iOS: a view laid out with no width draws as authored)
- **Revised**: 2026-11-22T02:01-08:00 (placeholders guessed for the width class)
- **Revised**: 2026-11-30T01:00-08:00 (one flip rule for every family that turns a diagram, `FlipPolicy`, and the views ask it which diagrams may turn: "Hysteresis and streaming", "Cache key")
- **Builds on**: the layout strategy doc, section 4.2 ([2026-11-01-layout-strategy.md](2026-11-01-layout-strategy.md), "Adaptive layout: a planner above text measurement"); decision record 0007 (default layout engine and adaptive policy); the native architecture doc, sections 5 (adaptive layout placement) and 9 (caching); the mobile-tuned layout research ([MTL], [../research/2026-11-01-mobile-tuned-layout.md](../research/2026-11-01-mobile-tuned-layout.md))
- **Code**: `PlannerViewport.kt` / `.swift` (inputs), `FlipPolicy.kt` / `.swift` (the flip across renders, every family's), `PlannerAdapt.kt` / `.swift` (the ladder), `LayoutFlowchart` (spacing and direction as layout inputs); `MermaidAdaptation.kt` and `MermaidRendering.swift` (views); the conformance rules are in `conformance/README.md`, "Phone fit".

## What it does

A flowchart that is too wide to read on a phone is laid out again for the width, as far as needed and no further: Pele's tighter spacing, then long labels wrapped narrower, then a top-level left-to-right flowchart turned to run down. The views do this by default. `MermaidAdaptation.AsAuthored` (Android) and `.asAuthored` (iOS) turn it off.

What never changes, in any rung: the node, edge and subgraph sets, labels, shapes, membership and nesting, a direction a subgraph sets itself, edge direction, element ids and the element table's order. The model is not touched; the drawn direction is `PlannedLayout.direction`, and reading order follows it.

## Inputs

| Input | What it is |
|---|---|
| Width class | A band of view widths; the planner plans for its floor. 22 bands with floors 160, 200, 240, 280, 320, 360, 400, 440, 480, 540, 600, 660, 720, 800, 900, 1000, 1120, 1280, 1440, 1600, 1800, 2048 points; infinite is `unbounded` (nothing to adapt). A phone's 358-point content width is `w320`. |
| Minimum text size | The readable fit's floor, 11 by default (`MermaidZoom.minTextSize`, `MermaidUIView.minimumTextSize`). |
| Budget | `floor × fontSize / minTextSize`: the widest layout that, scaled to the floor, keeps body text at the minimum. Height is free. |
| Policy | `ADAPTIVE` or `AS_AUTHORED` (core); the views' option maps onto it. |
| Prior decision | `AdaptationDecision(flipped)`, the last report's decision, passed back by the view. |
| Streaming | The source is still arriving. |

Why bands rather than the native architecture doc's three classes (compact, regular, wide): the planner needs a width to plan against, and planning a whole class (320 to 400 points) at its floor over-adapts most phones. Bands 10 to 25% apart keep a small resize a cache hit while planning close to the real width.

## The ladder

1. As authored.
2. Pele's tight spacing (its own `tight` flowchart variant): node spacing × 0.5, rank spacing × 0.75, cluster padding 12 (20 above the contents of a cluster without a title, as Pele keeps).
3. Tight spacing with labels wrapped narrower; a second, narrower wrap if the first does not fit.
4. Only for a top-level `LR` (to `TB`) or `RL` (to `BT`): flipped, tight spacing, labels as measured.
5. Flipped and wrapped.

The report names what the kept rung changed: `compactSpacing`, `wrapLabels` (a label was re-wrapped), `narrowNodes` (a node is narrower than Mermaid's 120-point minimum because the wrap width is below it) and `flipDirection`.

The first rung that fits is kept. If none fits, the narrowest of rungs 1 to 3 is kept: a flip happens only when it makes the diagram fit. `TB` and `BT` diagrams never flip; they scroll. Nor does a diagram with a subgraph whose own `direction` an edge crossing it drops (Mermaid's rule): that subgraph is drawn as the top level, so turning the top level would turn it. A flip is a second layout, not a transposition of the first one's ranks: Pele has no phase hooks yet.

**Wrap width.** From the layout that did not fit, the horizontal line through the most label width (node label boxes, at least the minimum node width, and edge labels) is the widest row. Its widest boxes are cut down to a common width until they shrink by the overflow plus 2 points (water levels); at least 5 ems (70 points at 14). Node labels and edge labels wrap at that width, and nodes may be narrower than Mermaid's 120-point minimum, down to it. Cluster titles never wrap.

**No extra measure round when possible.** The first batch asks for break widths when the policy is adaptive and the width bounded. A label is re-wrapped by filling lines greedily from its breaks, as the measurers do, and balanced: the narrowest width that keeps the line count, plus 1 point of slack. Its size is estimated from the first measurement's line pitch. Only if the wrapped rung is kept are its re-wrapped labels, and only they, measured for real (the second and last round). If the measurer agrees with the arithmetic to the bit, the layout is not run again; the test measurer agrees except, at times, in the last bit of a line that does not start its label. Spacing and flips need no second round. At most 2 measure rounds and 6 layouts plus that re-check.

## Hysteresis and streaming

The planner is pure; the view remembers. After a flip, an unflipped rung must fit the budget / 1.15 to turn back, and a flipped one stays while it fits the budget × 1.15. The wrap widths aim at the plain budget whatever the prior: an early version aimed them at the stricter bar, which made more aggressive wraps that then turned flipped diagrams back, the opposite of hysteresis. The report test checks every corpus diagram at `w320` and one band wider, back and forth with the prior passed, and fails if the decision still moves after one round trip.

While streaming, a flip holds: once the planner has turned a diagram, it stays turned until the source is complete, then settles once (layout strategy doc, section 4.5). This adds to the streaming session's own hold on the source's direction.

Every family that turns a diagram keeps the turn by this rule, through one type, `FlipPolicy` (revised 2026-11-30T01:00-08:00). Each family keeps its own test for a new turn: a flowchart turns only when a turned rung fits the budget; state, class, requirement and gitGraph diagrams, mindmaps and timelines when the turned layout is narrower (Pele's `turnToFit`); an architecture grid when it has more columns than rows and turning it is narrower. After a turn the bars move by 1.15 both ways: a layout not turned must fit the budget / 1.15 to turn back, and a turned one stays while it fits the budget × 1.15 (a flowchart) or is less than 1.15 times as wide as the layout not turned (the others); one that cannot stay turns back. While streaming the turn holds in every family. Before this, each family had a rule of its own: state, gitGraph, mindmap and timeline kept the narrower layout after a turn, so they stayed turned when widened; requirement diagrams never turned back; class diagrams ignored the earlier turn outside streaming; architecture diagrams held the turn only when the authored layout was too wide. A single render with no earlier turn is planned exactly as before. `FlipPolicy.canFlip` says which diagrams may turn, so the views pass the prior back for those (and only those) and set the streaming hold; they checked for an `LR` or `RL` direction, which architecture diagrams and mindmaps do not have.

## Views

- **Width.** `MermaidView` takes its content width in `onMeasure`; `MermaidUIView` its bounds and any finite proposed width (`sizeThatFits`, which the SwiftUI view calls with its proposal); `Mermaid()` reads it in a `BoxWithConstraints` that carries the host's modifier and passes the constraints on unchanged. A new class re-plans at once, inside that measure, so a diagram already in the cache is there for the size being asked. An unbounded width (`MeasureSpec.UNSPECIFIED`, unbounded Compose constraints, an infinite proposed width on iOS such as SwiftUI's `.fixedSize()` or a horizontal `ScrollView`) is laid out as authored; on iOS it waits one turn of the main queue, since SwiftUI also proposes infinity while sizing stacks just before the width it settles on, and a known width is never replaced by infinity. A width of 0 says nothing. Until a view knows its width, an adaptive view shows its placeholder. On iOS a view laid out with no width (a UIKit layout that sizes it from its intrinsic width alone, which the placeholder does not have) takes that as unbounded too, the same turn rule included, so it draws as authored at the diagram's own width; it plans for a narrower width when the layout caps it there, and a bounds width that is the diagram's own, narrower than the width it was planned for, keeps the plan (otherwise each plan would narrow the next; revised 2026-11-22T01:53-08:00). The placeholder shown meanwhile is guessed for the same class from the parse alone, climbing the same ladder with nothing measured: tight spacing, nodes narrowed towards the wrap floor, then running down for a chart the planner may turn, each only when the guess before it is too wide (conformance README, streaming choice 8; revised 2026-11-22T02:01-08:00).
- **Cache key.** `MermaidLayoutTarget` (width class, adaptation, minimum text size) is part of the scene cache key, with the prior flip and the streaming hold as the planner reads them (only for a diagram that adapts and may turn, `FlipPolicy.canFlip`; it was an `LR` or `RL` direction until 2026-11-30T01:00-08:00), so renders that cannot differ share a key.
- **Prior decision.** The diagram on screen carries its stream number; the next render of the same stream (a resize, more streaming text, the final update) passes its decision as the prior. A new source starts a new stream with no prior, so a recycled list row never inherits another diagram's flip.
- **What changed.** `MermaidDiagram.adaptations` lists what was applied as `MermaidAdaptationKind` values (Android and iOS: compact spacing, wrap labels, narrow nodes, flip direction), for a host's "Adapted for width · Show as authored". Each kind's `id` (Android) or raw value (iOS) is the core's name for it.
- **Compose.** The host's modifier is now on the box that reads the width; the diagram's own semantics (summary, scroll ranges, zoom actions) are on its only child. Tests that read those from the tagged node use `onChild()`.
- **SwiftUI.** A view now often changes state twice in one turn (the placeholder, then a cached diagram once the width is known); the SwiftUI view applies the hosted view's latest state, because the two queued tasks need not run in order.

## Results

The phone-fit report (`PhoneFitReportTest` and `PhoneFitReportTests`) runs every `mermaid-flowchart` fixture that Mermaid accepts and merfolk parses to a flowchart with nodes, at 358 points, with the test measurer. Readable means the whole diagram fits at body text of at least 11 points.

| | Flowcharts | Readable as authored | Readable adapted |
|---|---|---|---|
| All | 776 | 565 (72.8%) | 700 (90.2%) |
| Agreeing with Mermaid's database | 508 | 405 (79.7%) | 477 (93.9%) |

Of the 776, 242 use tight spacing, 86 wrapped labels, 166 narrower nodes and 46 a flip. Before the review fixes of 2026-11-21T23:02 it was 702 and 479 readable adapted, with 48 flips: two flowcharts flipped a subgraph whose own direction an edge crosses, which no longer happens. The 164 diagrams then reported as wrapping labels are now 86 that wrap labels and 166 with narrower nodes, many both. Kotlin and Swift give the same counts and the same plans (every `adapt.json` matches to 0.000). The rest are mostly too wide in `TB` (four or more nodes side by side) or have labels that cannot wrap, and pan at readable size as before.

## Not in tier 1 yet

From the layout strategy doc's tier-1 list: the zoom and level-of-detail policy (hiding labels below 7 points) and outline mode. From later tiers: width-bounded layering, which is what most of the remaining `TB` diagrams need; transposed flips that keep ranks and orders; edge-label chips.

## History

- 2026-11-21T21:47-08:00 — First version, with the planner, the views and the phone-fit fixtures.
- 2026-11-21T23:02-08:00 — Review fixes: no flip when a crossed subgraph's own direction follows the top level; `narrowNodes` reported apart from `wrapLabels`; Pele's 20 above an untitled cluster with tight spacing; `MermaidAdaptationKind` on both platforms; unbounded and zero widths on both platforms; host callbacks posted out of `onMeasure`.
