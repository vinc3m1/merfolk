# Pele layout in the Kotlin core: integration decisions

Date: 2026-11-21T19:55-08:00
Author: merfolk integration notes
Scope: milestone 2, the step after the [Kotlin port of Pele](2026-11-21-pele-kotlin-port.md): `Merfolk.scene` lays out every flowchart with the port and draws subgraphs. Kotlin only; the Swift twin follows and should port the same files line by line. The working spec, with every rule, is `conformance/README.md` ("Layout, theme and scene").

Tags: **[M]** measured in this run. **[S]** read in source code (Pele 3a2f075, Mermaid 12.2.0). **[I]** inference.

## What changed

- `LayoutFlowchart.kt` (new) does what Pele's flowchart renderer does around the layout [S]:
  - builds Pele's nodes and edges from merfolk's model;
  - runs `PeleLayout` under the render's `Control`;
  - moves route ends onto merfolk's outlines;
  - places cluster titles and self-loops.
- `Planner.kt` measures cluster titles in the same single batch. It checks the size cap before measuring. It maps a stopped layout to `MF3004`/`MF3005`, and an invalid layout input to `MF9001`.
- `SceneBuilder.kt` draws:
  - edges as Pele's curves (`routePath`, `loopPath`, `sideReach`), with merfolk's arrowheads;
  - cluster boxes and titles;
  - cluster elements, with parents and a new reading order.
- The scene gains a cubic path command (`PathCommand.CubicTo`) and `ElementKind.CLUSTER`. Hit testing tries a node first, then an edge label, then an edge, then a cluster.
- Pele's SVG glue pieces were ported as they are, into the Pele port: `loopPath`, `markCrossings`, `clusterTitleX`, `titleCrossed` and `endSide`.
- Gone:
  - the milestone 1 layout (`LayeredLayout.kt` and its test). Nothing uses it any more; Swift keeps its copy until its twin lands.
  - the `MF2007` fallback. The code is retired and its number is not reused.
- Spacing now uses Pele's flowchart defaults: 40 between nodes in a rank, 48 between ranks, 16 between edges, 20 between edges through a cluster's border. Mermaid's dagre values were 50 and 50. The size estimate follows the new spacing.

## Decisions

- **Match Pele's geometry wherever merfolk's inputs are the same.** Node sizes stay merfolk's (its measurer and neo padding). Everything else follows Pele's renderer [S]:
  - declaration order: clusters last-closed first, then nodes;
  - cluster padding 20, and title room of the title's height + 16;
  - minimum cluster width: the title's width + 28;
  - label room: + 12 across and + 4 along;
  - side spans per shape;
  - Mermaid's rule that a cluster an edge crosses takes its parent's direction;
  - room for the arrowhead.

  Checked by rendering samples with Pele itself: the order and routing of a 12-node random chart matched Pele's own SVG [M].
- **Self-loops: Pele's.** A self-loop is left out of the layout. Its node grows across the flow, and `loopPath` draws the loop beside the shape. A self-loop on a cluster is something Pele does not draw sensibly. It uses the cluster's box, and the diagram grows to hold it.
- **Route ends: moved straight in from their side, onto merfolk's outlines.** Pele's `insetRoute` does this, so a curve keeps its direction into the node. The new `Outline.inset` handles rounded corners, the diamond's edges and the ellipse. The one exception is an end on no side. Only an edge between a cluster and its own member has one, because Pele draws those centre to centre. It is clipped along the ray from the centre, and its label goes halfway along the part that shows.
- **Cluster colours: Mermaid's palette slots, not plain `clusterBkg`/`clusterBorder`.** Mermaid 12.2.0 under `redux-color` stamps `data-color-id` on each subgraph [S]:
  - the outline is `borderColorArray[k]` and the fill `bkgColorArray[k]`;
  - k is the declaration index (pre-order) mod 12;
  - this rule outranks `.cluster rect`.

  neo-lite promises mermaid.live's look, so the scene uses those tokens. `redux-dark-color` has no fill palette, so in dark mode clusters keep `clusterBkg`; the dark palette's fill slots hold that value. Outline 1 px, square corners (Mermaid sets no `rx` on clusters), and the node shadow (neo's drop shadow applies to `.cluster rect`).
- **Cluster titles: Pele's placement.** The title sits 8 below the top and 14 in from the left. If an edge comes in through the top there, it moves to the middle or the right instead (`clusterTitleX`). If no spot is clear, it is drawn over the edges on a patch of the cluster's fill. Pele draws a halo around the letters, which a scene text op cannot express. Mermaid centres titles, but merfolk's layout leaves the room that Pele's placement expects.
- **Reading order: each cluster before what it holds, then rows along the flow.** Mermaid's SVG has no reading order of its own; its DOM order is clusters, then edges, then nodes. Pele exposes no ranks, so a row is the set of items whose extents along the flow overlap; for nodes that is a rank. Rows go in the flow's direction, left to right within a row, and edges come after everything else.
- **Size cap (`MF3006`): the item count.** The cap is 100,000 nodes, subgraphs and edges together. Pele has no bend-point blow-up: past 20,000 bend points it draws the longest edges straight. So the old fuzz-regression fixture (a chain of long links) now renders. It is renamed `long-links-to-one-node` and lays out in about 26 ms on the JVM [M]. Only raised parser limits can reach `MF3006` now; a unit test builds such a model directly.
- **An invalid layout input is a bug (`MF9001`).** One case is reachable: a measurer that reports a label 999,999 wide, which makes the node wider than the 1e6 the layout accepts. Tests in core and Android pin this.

## Invariants and what is not checked

`LayoutTest` runs 200 random flowcharts and 200 random flowcharts with subgraphs. Every one passes these checks:

- coordinates finite and inside the diagram;
- no two nodes overlap;
- children inside their clusters, and nothing else overlaps them;
- titles in their room;
- edge labels off nodes, except on edges to a cluster;
- route ends on their outlines;
- the same result every run.

The old check that an edge passes no other node is dropped. Pele routes between ranks as if every node in a rank were as wide as the widest needs. So a long edge leaving a narrow node can cut a wide neighbour's corner. Merfolk's nodes are at least 152 wide, so this shows more often than in Pele, but Pele itself does the same on the case found [M].

## Timings

Measure, layout and scene (`Merfolk.scene` with the test measurer), median of 30 runs after 30 warm-up runs. The JVM is JDK 25 on an Apple M5 Pro, through Gradle's test runner [M].

| Diagram | Nodes, edges, clusters | JVM median |
|---|---|---|
| Fan-out to 6 | 7, 6, 0 | 0.25 ms |
| Two subgraphs with edges to them (TD) | 6, 5, 2 | 0.26 ms |
| Nested subgraphs, inner one TB inside LR | 5, 4, 2 | 0.14 ms |
| Random LR chart with self-loops and labels | 12, 23, 0 | 0.51 ms |
| 64 nested subgraphs | 1, 0, 64 | 0.15 ms |
| Chain of long links, five more to the last node | 50, 294, 0 | 7.2 ms |

On the Android emulator (API 36, the demo's `RenderPerfTest`, median), measure, layout and scene take [M]:

- 1.04 ms for the demo's subgraph sample (16 elements; full render 1.96 ms);
- 1.20 ms for "shapes" (10 elements; full render 2.43 ms).

## Index audit

The Kotlin port was searched for unchecked array reads that JavaScript would silently read as `undefined` (the class of the empty-route bug fixed in 0e7fb81). After validation, nothing else can be reached. Two cases can only happen on inputs merfolk never builds:

- `routePath` with fewer than two points. JavaScript gives a lone `M`; Kotlin would throw. Both callers guarantee two points.
- A NaN band index in `routeCrossings`. It needs non-finite coordinates, which validation rules out.

Both are left as they are and are noted here for the Swift twin.
