# Pele deep dive: can merfolk reuse its layout engine?

Date: 2026-11-01T19:09-08:00
Author: merfolk research notes
Scope: obsidianmd/pele at `3a2f075` (HEAD of `main`, 2026-10-30, released as 1.13.0 on 2026-10-31). I read it from a shallow clone with grep, find, wc and cat. **Nothing was installed, built or run.** Every performance or quality claim below therefore comes from Pele's own docs, its tests, its issues or a third party (ferrigura). None of it was measured here. Markers: [V] verified in source or on the web; [I] my inference; [?] uncertain.

## TL;DR

- **The layout core is small, pure and separable.** `src/layout/` is 3,872 lines of TypeScript: `layered.ts` 2,227, `compound.ts` 944, `lanes.ts` 629 and `components.ts` 72. It imports nothing outside its own directory. It uses no DOM, no randomness and no clock. It works on flat arrays of plain numeric records (`CNode`/`CEdge`) and returns geometry. SVG emission happens elsewhere, in per-family `render.ts` string builders [V].
- **The algorithms are classic Sugiyama, heavily tuned:**
  - cycle breaking by DFS in declaration order;
  - **longest-path ranking plus a balancing pass** (no network simplex);
  - DFS initial order, then ≤24 barycenter sweeps plus transpose, with group contiguity;
  - **Brandes–Köpf** coordinates;
  - then several post-passes of its own (`alignLabels`, `settle`, `snap`, `straighten`, `assignTracks`) that serve an explicit, ranked list of eight drawing aims;
  - edge labels become label dummies in a doubled rank grid;
  - edges are S-curves by default, with orthogonal "tracks" for `curve: step` and straight lines for `linear` [V].
- **Compound graphs are laid out recursively with border ports** (each group laid out alone, in its own direction, then placed in its parent as one box), plus a flat whole-graph pass to coordinate orders and a best-of-N choice by counted crossings. That design is structurally immune to the dagre "cross-cluster edges" failure. It has **not** been checked on our c500/c500b/c500c graphs [V design; ? quality].
- **"Responsive" is discrete re-rendering, not width-bounded layering.** The host passes `maxWidth`. Families then try alternatives and keep the narrower result [V]:
  - flip `LR`/`RL` → `TB` below a 640 px breakpoint;
  - a "tight" variant (nodeSep ×0.5, rankSep ×0.75);
  - wrap disconnected components into rows;
  - shrink chart plots;
  - wrap titles to the width.
- **The look is its own:** neutral greys, a 4 px radius, S-curves, label patches and edge "casings". It is themed by about 20 CSS variables (`--pele-bg/fg/muted/line/surface/surface-alt/border/accent/critical`, `series-1..8`, weights, radius, fonts). These map almost 1:1 onto a token-based scene. Mermaid themes and `themeVariables` are ignored, except for series palettes [V].
- **A Rust port already exists:** `hexuria/pele-rs` (MIT). It claims byte-identical SVG to Pele, with all 33 types, and its layout is 5,079 lines of Rust. It was written in one day, co-authored by Claude, is unpublished and has 0★. It skips `maxWidth`, i.e. the responsive path. Treat it as a reference and a cost data point, not as a dependency [V].
- **Project health: one person, very fast, unstable internals.**
  - 424 commits in 26 days, 384 of them (91%) by kepano.
  - 22 releases (1.0.1 → 1.13.0); the layout changes weekly.
  - The layout types are **not exported**, so there is no API to align with.
  - Outside PRs are usually re-implemented by kepano rather than merged.
  - Bus factor is 1 [V].
- **Reusable beyond layout:**
  - the test method: Mermaid's parser specs ported per family, with `SKIPPED.md`; Jison/Langium oracles; a seeded mutation fuzzer;
  - the 522-example docs corpus;
  - the responsive strategy table;
  - the token set;
  - the limits.

  The parsers themselves (about 23k lines, strict, no CST or spans) do not match merfolk's lossless-CST design, so they are a reference only [V].
- **Recommendation: (a), scoped and gated.** Port Pele's layout core (layered + compound + lanes + components, plus the route-to-curve and shape-clipping helpers) at a pinned commit into a merfolk-owned `merfolk-layout-layered` crate. Make it the default for graph families, behind the `LayoutEngine` trait, and own it from then on. Add the responsive strategies in the facade, and extend `merfolk.layout` with the few fields it needs (that is the useful part of (c)). Keep dugong as an opt-in "dagre-compat" engine. **Gate:** first run a bake-off on c500/c500b/c500c and the corpus; fall back to (b) if the gate fails.

---

## 1. Architecture

### 1.1 Module structure

`src/` is 52,973 lines of TS; `tests/` is 67,851; `scripts/` 1,696; `website/` 5,091 (code files only).

| Area | Files | Lines | Role |
|---|---|---|---|
| Entry / core | `core.ts` 195, `index.ts`, `lazy.ts` 92, `detect.ts` 92, `preprocess.ts` 247, `errors.ts` 108, `types.ts` 87, `models.ts` 106 (generated) | ~1,000 | registry, detection, front matter / directives, limits, errors |
| Browser host | `mount.ts` 438, `zoom.ts` 495, `window.ts` | ~950 | the only DOM-touching code: measures the container, re-renders on resize/font load, pan/zoom |
| Layout | `layout/{layered,compound,lanes,components}.ts` | **3,872** | generic graph layout |
| SVG helpers | `svg/{builder,edges,shapes,cluster,ink,palette,theme,root,title}.ts` | 2,003 | string building, route→path, markers, shapes, colour/contrast |
| Text | `text/{label,measurer,metrics,entities,icons,math}.ts` | 768 | label wrapping and measurement |
| Families | `diagrams/<33 types>/` | ~45k | per family: `lexer`/`parser`/`db`/`types` (~23.3k lines in total) and `render.ts` (~12.0k), plus family-specific `layout.ts`/`route.ts` |

`AGENTS.md` states the invariants. Rendering must be "synchronous, without DOM access", and "Identical inputs and text measurer must produce identical SVG" [V].

### 1.2 Pipeline and intermediate representations

The public contract per family is `Diagram<Model>` (`src/types.ts`):

```ts
export interface Diagram<Model> {
  type: DiagramType;
  parse(source: string, config: Config, title: string | undefined, lineOffset: number, limits: ParseLimits): Model;
  render(model: Model, config: Config, options: RenderOptions): Rendered;   // Rendered = { svg, width, height, links }
}
```

So the **public** pipeline has only two stages: `parse → model` and `render(model) → SVG string`. Layout lives inside `render`. For flowchart, the internal stages are:

1. **Lexer → recursive-descent parser → `FlowDb`.** The lexer is hand-written with Jison-style start states (`S.INITIAL`, `S.string`, `S.md_string`…). The parser calls into a Db class mirroring Mermaid's `FlowDB` [V `flowchart/lexer.ts`, `parser.ts`, `db.ts`].
2. **Parsed model** (`flowchart/types.ts`, trimmed):
   ```ts
   export interface FlowchartModel {
     type: 'flowchart'; direction: string | undefined;
     nodes: Map<string, FlowNode>; edges: FlowEdge[]; subgraphs: FlowSubgraph[];
     classes: Map<string, FlowClassDef>; tooltips: Map<string, string>;
     defaultEdgeStyle?: string[]; defaultInterpolate?: string; title?: string; accTitle?: string; accDescr?: string;
   }
   export interface FlowNode { id: string; text?: string; labelType: LabelType; type?: string; styles: string[]; classes: string[]; dir?: string; link?: string; icon?: string; img?: string; /* … */ }
   export interface FlowEdge { start: string; end: string; type?: string; text: string; labelType: LabelType; stroke?: string; length?: number; style?: string[]; classes: string[]; id?: string; interpolate?: string; /* … */ }
   export interface FlowSubgraph { id: string; nodes: string[]; title: string; classes: string[]; dir?: string; labelType: LabelType; metadata?: Record<string, YamlValue> }
   ```
   This is effectively Mermaid's DB shape. There are no source spans on entities; positions are used only for error messages.
3. **Resolved draw graph** (`flowchart/graph.ts`, `buildFlowGraph`). It resolves group membership, collapsed subgraphs, compiled class styles and arrow types into `GraphNode` (shape, `parentId`, `isGroup`, `cssCompiledStyles`, …) and `GraphEdge` (`arrowTypeStart/End`, `minlen`, `curve`, …). This mirrors the `{nodes, edges}` that Mermaid hands its layout algorithms.
4. **Layout input/output: `CNode`/`CEdge`** (`layout/compound.ts`). This is the real geometry IR:
   ```ts
   export interface CNode {
     w: number; h: number; parent: number; isGroup: boolean; dir: Dir | undefined;
     padX: number; padTop: number; padBottom: number; minW: number;
     seq: number;   // declaration order; a group takes the smallest value among its members
     span: number;  // how much of a side edges may spread along; 0 keeps them at its middle
     x: number; y: number;                      // output: centre
   }
   export interface CEdge {
     src: number; dst: number; minlen: number; labelW: number; labelH: number;
     route: number[];   // output: x, y, axis triples; axis 0 = enters the point vertically, 1 = horizontally
     labelX: number; labelY: number;            // output
   }
   export function compoundLayout(nodes: CNode[], edges: CEdge[], rootDir: Dir, opt: LayeredOptions): CompoundResult; // {width, height}
   ```
   The flat engine underneath uses `LNode {w,h,kind,pin,hint,key,span,x,y,rank}` and `LEdge {tail,head,minlen,labelW,labelH,tailDx,headDx,tailFixed,headFixed,reversed,points,labelX,labelY}`. Here `Kind` is one of `Node | Dummy | Label | StartPort | EndPort` [V `layered.ts` 29–122].
5. **SVG emission.** `render.ts` turns `route` into a `d` string with `routePath()` (`svg/edges.ts`), clips to shapes (`svg/shapes.ts` `insetRoute`/`endSide`) and concatenates strings. The paints are `var(--_s)` aliases.

**Is layout separable from SVG?** Yes, at the `compoundLayout`/`laneLayout`/`wrapComponents` boundary. `layout/*` imports only from `layout/*`, and the outputs are plain numbers [V `grep ^import src/layout`]. There are two couplings to be aware of:

- **Route → curve geometry lives in `svg/edges.ts`** (`routePath`, ~475 code lines) and produces SVG path strings. Meanwhile `compound.ts` `routeCrossings` re-models the same curves (`HANDLE = 0.62`, `ease()`, `CURVE_PIECES`) to count crossings. A port must keep the two consistent [V].
- **The per-family "glue"** (sizing nodes from measured labels, self-loop box growth, `span` from shape, padding) is interleaved with SVG building in `render.ts`. It is not a reusable module [V `flowchart/render.ts` 66–190].

**Non-graph families have no shared geometry IR.** Each `render.ts` computes positions and emits SVG directly. Some families have their own `layout.ts` (§2.7).

## 2. Layout engine internals

The header of `layered.ts` (lines 1–27) lists eight ranked aims. The first is that lines can be told apart (no touching or running alongside, none through nodes or labels). After that come: few crossings; shortest and simplest route (straight, else one curve, else a curve with a level run); ends at the middle of a side; balance; square ends and arrowheads; source order; compactness. Each aim names the function that implements it. ferrigura's comparison calls this "a clear statement of what a good layered drawing is" [V].

### 2.1 Phases

| Phase | Pele | Evidence |
|---|---|---|
| Cycle breaking | Iterative **DFS in declaration order**; back edges get `reversed = true`. Edges into start ports / out of end ports are pre-reversed. | `orient()` L805 |
| Layering | **Longest path** (Kahn topological order), then ≤8 passes that move each node toward the side with more edges ("Longest-path ranking leaves loosely attached nodes far from their neighbours"). **No network simplex.** `step = 2` (a doubled rank grid) when any edge has a label or there are parallel edges, so labels get a middle rank of their own. | `rank()` L845–945, L254–268 |
| Long edges | One dummy per skipped rank. Past `MAX_DUMMIES = 20000`, the longest edges are drawn "as one direct curve" instead. | L125–127, L278–289 |
| Crossing minimisation | Initial order: "depth-first from the top so that subtrees start out contiguous". Then barycenter sweeps (`MAX_SWEEPS = 24`), with a custom sort to avoid comparator overhead. Then **adjacent swaps (transpose)**. Groups are kept contiguous ("ordering each by its mean key"). Sweeps run down-first and up-first; the run that keeps more source order wins, and mirror images are compared too. Crossings are counted with an accumulator tree (Barth–Jünger–Mutzel style) per gap. | L443, `reduceCrossings()` L1683–2026 |
| Coordinates | **Brandes–Köpf**, "four aligned layouts, balanced", with block offsets so aligned edges meet at their attachment points. | `position()` L2031 |
| Post-passes | `spread` (ends share a side by destination order, `PORT_PITCH 16`); `alignLabels` (a multi-rank edge runs in line with one end and turns once); `settle` (slide ends along sides to straighten); `snap` (move nodes ≤12 px / bends ≤24 px into line); `straighten`; `alignPorts`. | L983–1320 |
| Edge routing | Default: each rank gap is crossed by one S-curve. When a curve runs far across (`LEVEL_WIDE = 2`) or passes too near another, it turns onto a **level** of its own (`assignTracks`, L1344). Gaps where curves mostly cross get plain S-curves and a taller gap (`CROSSED_SLOPE`). `curve: step*` gives **orthogonal tracks** (`tracks: true`) with rounded corners; `linear` gives straight segments. Splines are cubic Béziers built in `routePath` from x/y/axis triples. | L139–163, `svg/edges.ts` L46–198 |
| Edge labels | `Kind.Label` dummies in the middle rank, at `labelW+12 × labelH+4`. `headRoom` shifts a label rank half an arrowhead toward the tails, so the label sits midway along the visible line. Labels sit on a background "patch". | L364, L83–86 |
| Self-loops | Drawn beside the node, across the flow; the node's box grows to hold the loop and its label. | `flowchart/render.ts` L159–163 |
| Compound / clusters | See §2.2. | `compound.ts` |
| Lanes (swimlane) | Ranks shared across all lanes; each node kept inside its lane band; dedicated hand-off routing along lane margins. | `lanes.ts` header |

Direction handling: "Ranks run down the y axis; callers rotate the result for other directions" (L1–2). `compound.ts` handles a per-group `dir`. `inheritCrossedDirections` reproduces Mermaid's rule that a subgraph crossed by edges takes its parent's direction (added after #82/#93) [V].

### 2.2 Compound graphs

From the `compoundLayout` doc comment (L416–418): "Each group is laid out on its own, in its own direction, and then placed in its parent as a single box. An edge that crosses a group's border passes through a port on the side facing its other end." The other pieces [V]:

- **Ports:**
  - one per crossed border (`PortEdge {side, hint, px, py}`);
  - `Kind.StartPort`/`EndPort` nodes pinned above or below every rank inside the child layout;
  - budget `MAX_PORTS = 40000`; past that, an edge is drawn "between the groups that hold its ends, at the level they share".
- **A flat whole-graph layout** coordinates node and port order across groups ("Use a flat layout to coordinate node and port order across groups"). The result is compared with independent per-group ordering ("The flat layout ignores group boxes, so independent ordering may yield fewer crossings", tolerance `FLAT_SLACK 1.5`/`FLAT_SPARE 4`). Ports are then re-ordered from routes outside each group.
- **Search:** layouts are snapshotted and restored, and the one with the fewest `routeCrossings` wins. The search is limited to small graphs (`MAX_ORDERED_PORTS 400`, `MAX_ORDERED_EDGES 500`). Unchanged group layouts are reused.
- Groups that contain each other (malformed input) are lifted out, not looped on.

[I] This is the ELK-style "hierarchical layout with ports" family of approaches, not dagre's "nesting graph plus border dummies". A cluster is an opaque node at its parent's level. So an edge can never be routed through a sibling cluster, and there is no shared-rank constraint system to go infeasible, which is what makes dagre implementations throw, `Err` or produce NaN on c500. The cost of the design is that ranks are **not aligned across sibling clusters**, and deep cross-cluster fan-outs pay for many ports.

### 2.3 Responsive re-layout

The API is `RenderOptions.maxWidth?: number` ("The width the host has for the diagram, in pixels. A type that can draw itself narrower does, so that its text is not shrunk with it."), plus `autoDirection` (default on) and `directionBreakpoint` (default 640). `mount()` renders at natural size first. If the container is narrower, it probes with `maxWidth: 1` to learn whether the type adapts at all, then renders with `maxWidth: available` [V `mount.ts` L150–170].

The strategies are combinators in `diagrams/common/fit-width.ts` (66 lines). Each draws variants and keeps the narrowest that fits:

- `turnToFit(draw(down))`: draw across; if it overflows, `available < breakpoint` and *down* is narrower, draw down. Flowchart turns to **`TB`** (L136: `const rootDir = turned ? 'TB' : direction(db.direction)`). It is used by flowchart, class, ER, state, requirement, agentflow, git, mindmap (as an outline), timeline, journey, ishikawa, eventmodeling and packet.
- `tighten(draw(tight))`: nodeSep ×0.5, rankSep ×0.75, group padding 20→12, titles wrapped to `maxWidth − 2·pad`. Used by flowchart, architecture, block, c4, railroad and sequence.
- `wrapComponents()` (`layout/components.ts`): disconnected parts are moved into rows without re-laying them out. Used by class.
- `fitWidth()`/`capWidth()`: charts shrink the plot, with up to 3 refinement rounds and a floor. Used by pie, radar, sankey, gantt, quadrant and treemap.

So **there is no width-bounded layering** (no Coffman–Graham width limit). `layout/*` never sees `maxWidth`. Responsiveness means choosing among a few complete layouts, which costs up to about 4 renders plus a probe per width (flowchart: across/down × loose/tight) [V]. That is cheap at Pele's speed [I].

### 2.4 Text measurement

The interface is injectable and synchronous [V `text/measurer.ts`]:

```ts
export interface TextMeasurer { width(text: string, size: number, style: number): number; } // style: Bold|Italic|Mono|Sub|Sup|Underline bits
```

- In browsers it uses the canvas `measureText`, via `OffscreenCanvas` or `document.createElement('canvas')`. Results are cached, and a width measured under a fallback font is not cached.
- Elsewhere `metricsMeasurer` uses a packed **Arial advance table** for the 95 printable ASCII characters (generated by `scripts/gen-metrics.mjs`), 1000 units for wide CJK, 580 units for other non-ASCII, 0 for combining marks.
- Height is `round(size × 1.5)` per line (1.3 when wrapped).
- Label layout (`text/label.ts`, `Label {lines: Span[][], widths, width, height, size, lineHeight}`) wraps greedily by words. It also handles CJK, ZWSP and soft hyphens, and calls `width()` at 8 sites.

All labels are measured **before** layout. So merfolk's two-phase batch protocol (§7.1) fits, provided phase 1 can return per-word or per-piece widths, and provided each `tight` variant's different wrap widths can trigger another round [I].

### 2.5 Determinism

The layout code has no `Math.random`, no `Date` and no global state apart from reused sample buffers (`LINE_A/LINE_B`). `compound.test.ts` "is deterministic" lays out 40 random seeds twice and compares coordinates. `AGENTS.md` makes byte-identical SVG for the same input and measurer a rule [V]. Declaration order is the tie-breaker throughout (`seq`, DFS order). Issue #110 shows the flip side: the result depends on the order connections are declared (§3) [V].

### 2.6 Performance and limits

Pele's own figures are 0.05–0.3 ms per render. ferrigura measured a 0.05 ms median and 0.15 ms p90 over 215 fixtures in Node, against 7.75 ms for Mermaid in Chromium [V, third party]. The built-in caps are:

- `MAX_SWEEPS 24`, `MAX_DUMMIES 20000`, `MAX_WEIGHED 400` (track weighting);
- `MAX_PORTS 40000`;
- default `maxEdges 5000`, source limit 50,000 characters, output limit 4 MB.

`tests/stress.test.ts` covers chains and stars of 5,000 and 5,000 sibling subgraphs [V].

### 2.7 Non-graph families

| Family | Layout | Source |
|---|---|---|
| flowchart, class, state, ER, requirement, usecase, agentflow | `compoundLayout` (class also uses `wrapComponents`) | imports |
| swimlane | `laneLayout` (80-line family) | `swimlane/index.ts` |
| architecture | **Grid placement**, not force-directed: an edge `a:R -- L:b` puts b in the cell right of a; groups are solid rectangles of cells; laid out innermost-first | `architecture/layout.ts` 379 |
| block | Grid with column spans | `block/layout.ts` 140 |
| C4 | Own box layout plus `route.ts` (566) for relations and labels | `c4/` |
| sankey | Columns by distance from a source, relaxation to cut band crossings | `sankey/layout.ts` 302 |
| treemap | Squarified | `treemap/layout.ts` 136 |
| venn | Circle placement plus a region label point (farthest from outlines) | `venn/layout.ts` 346 |
| mindmap | Two-sided tree; `down` = outline (root at top, indented levels) for narrow widths | `mindmap/render.ts` |
| sequence, gantt, git, timeline, journey, kanban, pie, xychart, quadrant, radar, packet, railroad, treeview, ishikawa, wardley, cynefin, eventmodeling, info | Arithmetic in `render.ts` | per family |

Mermaid's cose-bilkent/fcose (mindmap, architecture) are replaced by deterministic tree and grid layouts [V].

## 3. Quality

**Tests.** `tests/layout/{layered,compound,lanes}.test.ts`; `compound.test.ts` is 713 lines.

- **Invariant fuzzing.** 300 random compound graphs (≤5 nested groups, 3–33 leaves, up to 2× leaves edges, random per-group `dir`, 30% labelled edges) in all four directions. Checks:
  - finite coordinates;
  - inside the bounds;
  - children inside their parent;
  - no sibling overlap;
  - each route ≥2 points;
  - endpoints on source and target borders.
- **Targeted geometry cases**, for example:
  - "orders the nodes of a row of groups as one drawing, so that the edges between them do not cross" (`routeCrossings === 0`);
  - fans into a group;
  - tracks that nest;
  - twins kept apart;
  - "survives groups that contain each other".
- **Render tests** per family, with 6 snapshot files. Thousands of `it` blocks overall: about 3,770 static, and "6,994 tests" according to PR #111.
- **No golden images**, but the website has side-by-side Pele/Mermaid pages per type (`website/src/pages/compare/[type].astro`) [V].

**Cross-cluster edges.** The design handles them structurally (§2.2). The tests check that they are well-formed, but there is **no assertion that an edge never passes through a cluster it does not belong to**, and no published c500-style stress run [V]. Whether Pele produces *good* drawings on 650-edge graphs where only 23 edges stay inside a cluster is **unverified** [?]. I could not run it under the read-only constraint. This is the gate in §8.

**Known weaknesses and issues** (10 open; issues and PRs up to #115) [V]:

- **#110 (open) / PR #111.** An avoidable crossing in a 5-node TD flowchart depends on declaration order. "The existing barycenter sweeps and adjacent swaps cannot escape that initial ordering." The proposed fix adds one more DFS-ordered candidate for small graphs.
- **#100 (closed).** A user found a wave/subgraph-heavy LR flowchart "harder to read in pele than on mermaid" and asked for "more orthogonal lines". The answer was `curve: step`. S-curves are the default look and not everyone likes them.
- **#82 (fixed 1.10.1).** `direction TB` inside subgraphs of an LR chart laid nodes in a row and made cross-subgraph edges unreadable. The fix was Mermaid's "crossed subgraphs inherit the parent direction" rule (`inheritCrossedDirections`).
- **#104 (closed, as designed).** The arrangement of unconnected nodes inside a subgraph differs from Mermaid's; the advice is `a ~~~ b`.
- **Ranking is longest-path plus a heuristic.** [I] On wide DAGs this gives longer edges and more dummies than network simplex. Pele makes up for it with straightening passes, at some cost in compactness.
- **The heuristic measurer.** Outside a browser, widths come from an Arial table, so geometry depends on how well the host's font matches. The fix is to inject a measurer.

## 4. Look

**Pele's style** [V `svg/theme.ts`, `theming.md`]:

- fills: neutral grey nodes (`--pele-surface #f3f3f3`) and subgraphs (`--pele-surface-alt #e6e6e6`, drawn at 0.5 fill-opacity unless styled);
- lines: `#8a8a8a` borders and `#1f1f1f` edges;
- shapes: 4 px radius on rounded shapes;
- text: the host font, measured; bold weights are variables;
- edges: smooth S-curves leaving and arriving square to the node;
- small arrowheads (`ARROW = 8`);
- edge labels on a background patch;
- a page-coloured "casing" under edges where they cross fills or other edges;
- cluster titles kept clear of crossing edges, or drawn on a halo (`struckTitle`).

It is close to Obsidian's flat UI.

**Versus Mermaid.**

- *classic* (`default` theme) uses lavender `#ECECFF` fills with `#9370DB` borders, the trebuchet font, basis curves and dagre geometry.
- *neo* + `redux-color` (the v12 default) uses rounded cards, gradients and drop shadows.

Pele uses neither, and states that "Mermaid themes don't apply, and `themeVariables` colors apply only as series palettes".

**Theming mechanism.**

- The root `<svg>` sets private aliases with fallbacks: `--_bg:var(--pele-bg,#fff);--_fg:…;--_m;--_l;--_s;--_a;--_b;--_c`. Every element then paints with `var(--_x)`, so colours change without re-rendering.
- `classDef`/`style` colours are filtered for safety (`safeColor`; only `var(--pele-*)` is allowed inside `var()`).
- Text on author-set fills picks `--pele-fg-on-light` or `--pele-fg-on-dark` by luminance (`ink.ts`, from #29).
- Mermaid palette variables (`pie1…`, `git0…`, `cScale…`) feed `--pele-series-1..8` (`palette.ts`) [V].

**Mapping to merfolk's token scene (§3.5, §6).** The mapping is direct.

| Pele variable | merfolk paint token (suggested) |
|---|---|
| `bg` | `canvas` |
| `fg` | `text` |
| `muted` | `textSecondary` |
| `line` | `edge` |
| `surface` | `nodeFill` |
| `surface-alt` | `clusterFill` |
| `border` | `nodeStroke` / `clusterStroke` |
| `accent` | `accent` |
| `critical` | `critical` |
| `series-1..8` | `series[0..7]` |
| `fg-on-light` / `fg-on-dark` | contrast inks for literal fills |
| `radius` | metric-style token |
| `title`/`heading`/`bold` weights | text-style tokens |

On iOS and Android these map onto semantic and dynamic colours. Two of Pele's tricks need scene support:

- **casings and label patches**: strokes and fills in the `canvas` token; trivial;
- **cluster fill at 0.5 opacity**: `opacity` on `FillPath` or a paint alpha.

pele-rs shows the reverse mapping: its `Scene` re-parses the SVG into a tree and keeps paints symbolic (`Paint::Var {name, fallback} | Literal | None`) [V]. That validates the token idea, but an SVG tree is not the op-stream scene merfolk wants.

## 5. Portability to Rust

**Size.**

| Part | TS lines (code-only) |
|---|---|
| `layout/layered.ts` | 2,227 (1,890) |
| `layout/compound.ts` | 944 (869) |
| `layout/lanes.ts` | 629 (560) |
| `layout/components.ts` | 72 (67) |
| **layout core** | **3,872** (3,386) |
| route→curve: `svg/edges.ts` (`routePath`, markers, `sideReach`) | 549; the geometry part is ~200 |
| shape clipping and side spans: `svg/shapes.ts` (`insetRoute`, `endSide`, `shapeSpan`, `shapeSize`) | 689 |
| `text/label.ts` (wrapping) | 445 |
| flowchart sizing glue in `render.ts` | ~120 of 371 |

pele-rs's actual Rust port of the four layout files is **5,079 lines** (layered 2,776, compound 1,312, lanes 872, components 119), with 0 `unsafe`: about 1.3× the TS [V].

**Dependencies on JS or the browser.**

- *DOM:* none in `layout/*`. DOM is used only in `mount.ts`, `zoom.ts` and the canvas measurer.
- *JS features to translate:*
  - `const enum` → Rust enums;
  - typed arrays (`Int32Array`, `Float64Array`, `Uint8Array`: on 201 lines across the 4 files) → `Vec<i32>`/`Vec<f64>`/`Vec<u8>`; an easy, near-mechanical translation;
  - NaN sentinels (`hint`, `key`) and `Infinity` spans → keep as f64, or use `Option`;
  - `Map`/`Set` (13 sites) → ordered maps (`indexmap`) where iteration order matters;
  - stable `Array.sort` → Rust's `sort_by` is also stable; keep the comparators' NaN-as-0 behaviour;
  - closures over shared mutable arrays → structs plus methods.
- pele-rs's `PORTING.md` lists the traps it hit [V]:
  - `position()` sorts `succE`/`predE` in place, and later passes depend on that order;
  - `compound.ts` caches layered results and returns the same objects (aliasing);
  - `Math.round` rounds halves up;
  - `num()` rounds to two decimals.

  Only the first two matter for a geometry-level port; the rest matter only for byte parity.

**Effort** [I, rough]:

- *Faithful port of the layout core plus route/clip helpers* (~5.8k TS → ~7–7.5k Rust), with a differential harness against Pele geometry (`CNode` x/y/w/h and `CEdge.route` within ε) at a pinned commit: about **3–5 engineer-weeks**. Agent-assisted it is faster: pele-rs did all 53k lines in one day, but with byte-parity goldens doing the checking.
- *Then the merfolk-specific work, about 2–3 weeks:*
  - mapping onto `merfolk.layout`;
  - `Control` (cancellation and budgets checked in loops);
  - the batch measurement protocol;
  - the responsive strategies in the facade;
  - per-family glue for flowchart, class, state, ER and requirement.
- *Ongoing:* upstream changes layout weekly. Budget roughly 0.5–1 day per month to review and cherry-pick upstream `Layout:` commits (28 in the last 3 weeks) while that rate lasts.
- *Footprint:* the code is small; [?] about 100–200 KB of release binary, against dugong's ~250 KB.

**Licence.**

- Pele is MIT, `Copyright (c) 2026 kepano`. The `LICENSE` file also carries a Lucide ISC notice for the zoom reset icon, which is irrelevant unless we port zoom.
- `tests/compat` specs and the `upstream/*.jison` grammars are from Mermaid (MIT, Knut Sveidqvist).
- GitHub reports `NOASSERTION` only because of the appended ISC text [V].
- **Obligations:**
  - keep the MIT copyright and permission notice in a `NOTICE`/`THIRD_PARTY` file and in the crate's licence files;
  - add a header to each ported file: "Ported from obsidianmd/pele@<sha> src/layout/layered.ts".
- MIT allows sublicensing, so shipping it inside an `MIT OR Apache-2.0` workspace (ADR 0002) with the notice kept is standard practice. ADR 0002 should note it as a third-party-derived component [I].
- Neither EPL nor copyleft is involved.

## 6. Reusable pieces beyond layout

| Piece | What it is | Reuse for merfolk |
|---|---|---|
| **Parser-spec ports** | `tests/compat/<type>/*.spec.js` copied from Mermaid 12.1.0 by `scripts/sync-specs.mjs`, each with a `SKIPPED.md` explaining every skipped case (e.g. DOMPurify `&lt;` serialization, Jison-runtime own-property checks) | **High.** The same approach is planned in §9.3. Their adapters (`adapter.ts`) show how to drive a non-Jison parser through Mermaid's specs. |
| **Differential oracles** | `tests/support/*-oracle.ts` (2,772 lines, 25 oracle test files). They build Mermaid's real parser from the upstream `.jison` (19 grammars copied in `tests/compat/*/upstream/`) or Langium, then compare **tokens, accept/reject and the sequence of Db calls**. | **High, as a design.** "Same Db call sequence" is a precise, cheap equivalence. merfolk's oracle recorder (§9.1) can record the same thing. |
| **Mutation fuzzer** | `tests/support/corpus.ts`: `loadCorpus` (all spec string literals plus docs), `mutator(corpus, FRAGMENTS, seeded rnd)`, `FUZZ=5000` by default, `SEED=7`. Per-family fragment lists (flowchart: ~130 tokens). | **High.** It ports directly to `cargo fuzz` / proptest seeds. |
| **Docs corpus** | `tests/corpus/*-docs.json`: 522 Mermaid docs examples across 34 files | **High.** These are fixtures (MIT/docs). |
| **Parsers** | Hand-written lexers with Jison-style states plus recursive-descent parsers per family (~23.3k lines). Strict; they build Mermaid-shaped Dbs directly. | **Reference only.** merfolk wants a lossless CST with `ERROR` nodes, spans on every entity and lenient mode (§3.1–3.2). Their token edge cases and quirk comments are valuable to read. pele-rs and pele-go are already ports if a strict parser is ever wanted. |
| **IR shapes** | Db models (`FlowchartModel` etc.) and `GraphNode`/`GraphEdge` mirror Mermaid's | Good input for the `merfolk.compat.mermaid-db` projection (§3.2 2b). |
| **Responsive strategy table** | `fit-width.ts` plus the per-family choices (§2.3) | **High.** This is exactly the "portrait phone" feature in PA §5. |
| **Fallback measurer** | Packed Arial advance tables plus CJK/zero-width rules (~160 lines) | Useful as merfolk's deterministic test/CI measurer. |
| **Security limits** | Source 50k, output 4 MB, `maxEdges 5000`, link/image scheme allow-lists, colour filtering | Matches §12; copy the numbers and the rationale. |
| **Website compare pages** | Pele vs Mermaid per type | A visual-review pattern for merfolk's docs. |

## 7. Project health

| Metric | Value [V unless marked] |
|---|---|
| Created | 2026-10-05; last push 2026-10-31 |
| Stars / forks | 4,023 / 120 |
| Commits | 424; kepano 384 (91%); lingengyuan 20; Spenhouet 4; 10 others 1–3 each |
| Cadence | 121 commits on day 1 (2026-10-06); bursts of 65 and 67 commits on 10-24 and 10-26 |
| Releases | 22 tags, 1.0.1 (10-06) → 1.13.0 (10-31) |
| Initial import | "Add flowchart parser with Mermaid spec suite" +11,550 lines in one commit; "Add layout engine and flowchart SVG renderer" +2,739 lines 32 minutes later |
| Issues / PRs | 115 numbers; 10 open. Of 50 closed PRs, 20 were merged. Others were closed with "Added via <sha>" or "Fixed in 1.10.1 via <sha>" after kepano re-implemented them. |
| Production use | Obsidian desktop 1.15.0 (EA, 2026-10-22): "Obsidian no longer includes Mermaid"; `window.mermaid` draws with Pele. Also mermaid-to-excalidraw v3, and many integrations (sphinx, R, Bobril, Astro, DeepSeek Harness…). |
| Ports | **pele-go** (byte-identical to 1.10.0, 249 commits, 1★); **pele-rs** (byte-identical to 1.12.0-8, 47 commits in one day, `Co-Authored-By: Claude`, `publish = false`, 0★, extracted from an app); **pele.mbt** (MoonBit, for Typst) |
| Rust stance | #94 "Any plan to support rust?" got kepano's answer: "No, but there are already ports of Pele to Rust so feel free to use those." |

- **Bus factor: 1.** Kepano is also Obsidian's CEO, and Obsidian depends on Pele, which argues for longevity [I].
- **AI involvement [?].** There are no AI trailers on upstream commits. The signals are consistent with heavy agent assistance, but none of them proves it:
  - the velocity: 53k source plus 68k test lines in 26 days, and 14k lines in the first two commits;
  - an `AGENTS.md`;
  - a uniform plain-English comment voice.

  The `CONTRIBUTING.md` AI policy is neutral ("neither encouraged nor prohibited… will close low-effort AI-generated submissions"). The code quality reads as deliberate: invariants, budgets, named aims. The ports are explicitly AI-made.
- **API stability.** The public API (`render`, `parse`, `mount`, `register`, `RenderOptions`) is semver'd. **Layout internals are not exported** (package `exports`: `.`, `./core`, `./lazy`, `./diagrams/*`) and change constantly: 28 `Layout:` commits from 10-17 to 10-30, among them "Count crossings…" ×7 on 10-20 alone.
- **Roadmap.** None is published. The work follows Mermaid releases (12.1.0) and issue reports. [?] Pele targets 12.1, merfolk pins 12.2.
- **Openness to contributions.** Outside work is welcome, but kepano usually lands the idea in his own commit. That suits upstreaming a bug report with a repro better than a large patch.

## 8. Bottom line

| Option | Pros | Cons |
|---|---|---|
| **(a) Port the layout core as the default engine** | Small (3.9k TS). MIT. Deterministic. Fast (sub-ms in JS). Proven in Obsidian. The only engine we know of built for compound graphs with cross-cluster edges, in a permissive licence. Its routing aims match a polished own-look default. A Rust reference port exists (5.1k lines), so the cost is well bounded. | No upstream API, so we fork and own it. Upstream moves weekly. Bus factor 1. Longest-path ranking. Declaration-order sensitivity (#110). S-curve default divides users (#100). c500 quality not yet verified. |
| **(b) Port selected algorithms/ideas** | Freedom to use network simplex, Forster-style constrained ordering, our own routing. | The value is in the tuned *interaction* of `alignLabels`/`settle`/`snap`/`assignTracks` with the BK output, and in 28+ rounds of fixes. Cherry-picking loses that, and writing our own costs more than porting the whole. |
| **(c) Align `merfolk.layout` with Pele's intermediates** | Cheap. | There is no public Pele layout IR to interoperate with. Alignment only matters as "make `merfolk.layout` able to carry what a Pele-style engine needs". |
| **(d) Inspiration only** | Zero coupling. | Throws away the most relevant permissive prior art for merfolk's stated goal: a mobile-tuned own look with responsive layout. |

**Recommendation: (a), scoped and gated, with the useful part of (c).**

1. **Gate first, about 1 week.** With approval to execute third-party code in a sandbox, run Pele (JS) or `pele-rs` (Rust) layout on the c500/c500b/c500c generators from LE §2.3, our corpus and the 522 docs examples. Measure:
   - no failures, NaN or timeouts;
   - crossings and total edge length against dagre/ELK;
   - edges passing through foreign clusters;
   - time at 50/500/5,000 nodes.

   Pass if it is crash-free and at most about 1.2× ELK's crossings on c500*. Otherwise fall back to (b), reusing the compound/port strategy.
2. **Port `layout/*`** plus the `routePath` geometry, shape clipping and label wrapping into `merfolk-layout-layered` (id `"layered"`, fingerprint including the pinned Pele sha).
   - Use geometry-level differential tests against Pele at that sha, not SVG bytes.
   - pele-rs's layout can be the starting point or a cross-check, but re-review it; don't depend on it.
   - Add `Control` checks in the sweep, track and port loops.
3. **Own the fork.** Fix #110-type issues (e.g. add a declaration-order-independent candidate, as PR #111 does) and consider network-simplex ranking as an option. Review upstream `Layout:` commits monthly.
4. **Extend `merfolk.layout` (c-lite).** Add `ext.merfolk` fields for:
   - per-group `dir` (or ELK `elk.direction` on the child);
   - `padTop`/`padBottom`/`padX`/`minW`;
   - `seq`;
   - side `span`;
   - the route `axis` flag on bend points;
   - one label position per edge.
5. **Put the responsive layer in the facade:** `turnToFit`/`tighten`/`wrapComponents`/`fitWidth` keyed by **width bucket**, which the scene cache key already has (§3.5). Make the breakpoint and auto-direction host options.
6. **Keep dugong** as an opt-in `"dagre"` engine for users who want Mermaid-like geometry. The ELK module stays deferred.

## Implications for merfolk

- **§8.2 rewrite.** The default graph engine becomes `merfolk-layout-layered` (Pele-derived), pending the gate. dugong moves to optional. §14.2 ("improve compound handling" against "bit-identical dagre") goes away, because the default no longer promises dagre parity.
- **§8.3.** Fidelity becomes "Mermaid semantics, merfolk geometry" by default. The geometry-parity claim now applies only to the `dagre` engine. This matches PA's "own look" recommendation and the owner's mobile lean.
- **§3.3/3.4.** The `merfolk.layout` profile needs the extra fields listed in §8 step 4. Note that Pele lays out groups recursively with ports, which ELK JSON can express (hierarchical ports, per-node `elk.direction`), so the ELK JSON profile still works.
- **§7 text measurement.** Pele's measure-all-labels-then-layout order fits the two-phase batch. Plan for per-word widths (greedy wrapping) and extra rounds when a responsive variant changes wrap widths. Adopt the Arial-table measurer as the deterministic CI measurer.
- **§6 theme.** Seed merfolk's token set from Pele's variables (table in §4) plus contrast inks for literal fills. Add opacity on paints for cluster fills. Casings and label patches need only the `canvas` token.
- **§9 conformance.** Copy Pele's methods: ported specs with a `SKIPPED.md` per family, a "same Db call sequence" oracle, and a seeded fragment mutator over a spec plus docs corpus (522 examples).
- **§12 limits.** Pele's 50k / 4 MB / 5,000-edge defaults and dummy/port budgets (20k / 40k) are tested reference points.
- **Licensing.** Add a `THIRD_PARTY_NOTICES` entry for Pele (MIT, kepano) and per-file provenance headers. No EPL.
- **Positioning.** Pele is JS-only and its owner has declined Rust. pele-rs and pele-go chase byte parity with Pele's SVG and skip the responsive path. A native, scene-based, responsive engine for mobile remains open ground.

## Sources

- Pele repository, read at `3a2f075`: https://github.com/obsidianmd/pele
  - `src/layout/layered.ts`, `compound.ts`, `lanes.ts`, `components.ts`
  - `src/types.ts`, `src/core.ts`, `src/mount.ts`
  - `src/diagrams/common/fit-width.ts`
  - `src/diagrams/flowchart/{types,graph,render,parser,lexer,index}.ts`
  - `src/text/{measurer,label}.ts`
  - `src/svg/{theme,root,palette,edges,ink}.ts`
  - `tests/layout/compound.test.ts`, `tests/flowchart/oracle.test.ts`, `tests/support/corpus.ts`, `tests/compat/flowchart/SKIPPED.md`
  - `AGENTS.md`, `CONTRIBUTING.md`, `LICENSE`, `package.json`
  - `website/src/content/docs/{compatibility,theming}.md`
- GitHub API: repository metadata, contributors, 424 commits, releases, issues and PRs #82, #93, #94, #97, #100, #104, #110, #111: https://api.github.com/repos/obsidianmd/pele
- Pele site: https://pele.run (theming, compatibility, compare pages)
- Obsidian desktop 1.15.0 changelog: https://obsidian.md/changelog/2026-10-22-desktop-v1.15.0
- ferrigura comparisons: https://github.com/sebastian-software/ferrigura/blob/main/docs/comparisons/pele.md ; https://github.com/sebastian-software/ferrigura/blob/main/docs/comparisons/README.md
- pele-rs (README, PORTING.md, NOTICE, Cargo.toml, `src/scene.rs`, `src/core.rs`, `src/layout/*.rs` line counts): https://github.com/hexuria/pele-rs
- pele-go: https://github.com/Broderick-Westrope/pele-go
- pele.mbt: https://github.com/Omochice/pele.mbt
- merfolk context: `docs/archive/design/2026-11-01-architecture.md` §3, §7, §8, §14; `docs/research/2026-11-01-layout-engines.md` §2.3 (c500 benchmarks); `docs/research/2026-11-01-prior-art.md`
