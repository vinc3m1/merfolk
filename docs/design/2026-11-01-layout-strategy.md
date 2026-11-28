# Layout strategy: default engine, adaptive policy and the Pele port

> **Revised 2026-11-16T01:00-08:00.** Three things changed since 2026-11-01. (1) merfolk is now two native implementations, Kotlin for Android and Swift for iOS, with no Rust ([ADR 0009](../decisions/0009-two-native-implementations.md)). So Pele's layout core is ported to Kotlin and to Swift, and dugong (a Rust port of dagre) can no longer be an opt-in "parity" engine. (2) The compound-graph bake-off has run ([BAKE]): Pele passes 4 of its 5 gating criteria. (3) Adaptive layout is no longer a wrapper around the layout engine; it is a planner above text measurement, as the [design review](../archive/design/2026-11-10-design-review.md) asked. History is at the end.

- Date: 2026-11-01T19:20-08:00, revised 2026-11-16T01:00-08:00
- Status: Engine choice accepted (a Pele port, with the amended bake-off criterion in §5), 2026-11-16T01:05-08:00. The adaptive planner stays Proposed; its tier 1 rungs 1 to 3 (spacing, label wrap, direction by fit) are built, 2026-11-21T21:47-08:00 ([phone fit, tier 1](2026-11-21-phone-fit-planner-tier-1.md)).
- Authors: coordinator + writing subagents
- Decision record: [0007 — Default layout engine and adaptive layout policy](../decisions/0007-default-layout-engine-and-adaptive-policy.md)
- Supersedes: [Architecture](../archive/design/2026-11-01-architecture.md) §8.2 (engines and their order), and the layout-engine decision record [0005](../decisions/0005-layout-engine-strategy-and-elk-licensing.md)
- Builds on: [ARCH] §8, [THEME], [REV], the owner scope decisions of 2026-11-15 ([ADR 0008](../decisions/0008-owner-scope-decisions-2026-11-15.md)) and the two-native decision ([ADR 0009](../decisions/0009-two-native-implementations.md))

**Sources.** Every number is tagged with where it comes from. Research notes are in `docs/research/`:

| Tag | Source |
|---|---|
| [LE] | `2026-11-01-layout-engines.md` |
| [PELE] | `2026-11-01-pele-deep-dive.md` |
| [MTL] | `2026-11-01-mobile-tuned-layout.md` |
| [MDD] | `2026-11-01-merman-deep-dive.md` |
| [MI] | `2026-11-01-mermaid-internals.md` |
| [BAKE] | `2026-11-15-layout-bake-off.md` |
| [ARCH] | `docs/archive/design/2026-11-01-architecture.md` |
| [THEME] | `docs/design/2026-11-01-theming-and-look.md` |
| [REV] | `docs/archive/design/2026-11-10-design-review.md` |
| [NA] | `docs/design/2026-11-16-native-architecture.md` (milestone table in §12) |

"(proposed)" marks a number this doc introduces, which the owner can tune. "(est.)" marks an estimate. Only the bake-off figures in §5 were measured.

## TL;DR

- **Default engine: `merfolk-layered`**, merfolk's own layered engine, **ported from Pele's layout core** (~3.9k lines of MIT TypeScript [PELE TL;DR]) into **Kotlin first, then Swift**, at a pinned commit. Each port is checked against Pele with the differential harness in `tools/layout-bakeoff/`. pele-rs (a Rust port that matches Pele bit for bit [BAKE]) is a second reference, not a dependency. The engine is forked from day one, with attribution and a read-only upstream watch. It then grows the width-aware phases Pele lacks [MTL §7.4].
- **Why Pele:** the bake-off showed it robust, deterministic and fast on compound graphs, with no edge through a foreign cluster on the gating graphs. It fails only the crossing bound on one synthetic graph shape, c500b, where 25 clusters are stacked as bands (1.79× the crossings of elkjs, the JavaScript build of ELK) [BAKE].
- **Input validation is required.** Pele hangs on NaN sizes and throws on out-of-range edge ends [BAKE]. merfolk checks sizes and endpoints before layout.
- **Adaptive layout is a planner** in the pipeline, above text measurement. It can re-measure text, then calls a plain layout function zero or more times. It serves every family, sequence and gantt included. Two policies: `adaptive` (default for native views) and `unadapted` (no adaptations; editors, export, conformance). Every adaptation is reported.
- **No parity engine for now.** dugong is Rust, which [ADR 0009](../decisions/0009-two-native-implementations.md) rules out. ELK stays deferred. No merfolk mode reproduces Mermaid's graph geometry, dagre or ELK.
- **Conformance contract:** Mermaid *language* conformance for all families; *geometry* conformance only where Mermaid's maths is ported (sequence, gantt, pie and the other arithmetic families); for graph families, merfolk's geometry is judged by quality metrics.

---

## 1. Primer for newcomers

**Layered (Sugiyama) layout** draws a directed graph so that most edges point the same way (down for `TD`, right for `LR`). It runs in four main phases [LE §3]. Take this source:

```
flowchart TD
  A --> B
  A --> C
  B --> D
  C --> D
  D --> A
```

1. **Break cycles.** `D --> A` closes a loop, so no top-to-bottom order exists. The engine temporarily reverses one edge (here `D --> A`) and later draws it as a back edge. Which edge it picks is very visible to users [LE §3].
2. **Assign layers (ranks).** Every node gets a row: A on rank 0, B and C on rank 1, D on rank 2. An edge that skips a row gets an invisible "dummy" node in each row it crosses, so later phases can route it.
3. **Order each layer to reduce crossings.** Within rank 1, should B sit left of C or right? The engine sweeps up and down, sorting each row by the average position of its neighbours, and keeps the order with the fewest crossings. This is NP-hard in general and is usually the most expensive phase [LE §3].
4. **Assign coordinates.** Turn rows and orders into x/y positions, keeping edges straight and nodes compact (usually Brandes–Köpf). Then **route** the edges (polylines, curves or right angles) and clip them to node outlines [LE §3].

```
rank 0        [A] ◄──┐
             /   \   │
rank 1     [B]   [C] │  back edge D → A
             \   /   │
rank 2        [D] ───┘
```

**dagre** is a JavaScript implementation of this pipeline in the style of Graphviz `dot`. Mermaid used it as the default through v11 and still ships it as `layout: dagre` [LE TL;DR, §2.1]. **ELK** (Eclipse Layout Kernel) is a much larger Java library; its `layered` algorithm adds ports, orthogonal routing and many strategies per phase. Mermaid 12 made it the default for flowchart, state, class, ER, requirement, use case and agentflow [LE TL;DR, MI TL;DR].

**Why both are desktop-oriented.** Neither knows the width of the screen. dagre takes only spacing values, and the drawing is as wide as the graph makes it. ELK's `aspectRatio` defaults to 1.6, a landscape shape [MTL §2.2]. Mermaid then scales the SVG to its container and treats fitting as the host page's job [MTL §1.3]. On a phone that means either tiny text or two-axis panning (§2).

**Compound graphs** are graphs with subgraphs (clusters) that can nest, and edges that cross cluster borders. They are hard because each cluster must stay one unbroken rectangle in every row it touches (Forster 2002). dagre models clusters with border dummy nodes, and **every dagre implementation tested breaks** on graphs with many cross-cluster edges [LE TL;DR, §2.3]. Pele instead lays out *every* group separately and places it in its parent as a single box with ports where edges cross [PELE §2.2].

**Other families are arithmetic.** Of about 40 diagram types, only the layered-graph family and the force/constraint family need a real graph engine. Sequence, gantt, timeline, gitGraph, pie, charts, grids and trees are arithmetic over measured text sizes [LE TL;DR, §1]. merfolk ports Mermaid's maths for these.

## 2. The mobile problem, quantified

All figures are [MTL]'s arithmetic over Mermaid 12.2 defaults (16 px font, 50 px spacing), not measurements [MTL §1.4].

- **The usable width is about 358 pt** on a 390 pt phone [MTL TL;DR]. Every phone in portrait is in Android's "compact" class (< 600 dp) [MTL §1.1].
- **Text thresholds:** 13 pt is comfortable, 11 pt is Apple's minimum, and below ~7 pt a label is unreadable and should be hidden [MTL §1.2].
- **Fit-to-width breaks fast.** Effective text is `(W / diagram width) × font size`. A flowchart wider than **441 px** drops below 13 pt, and one wider than **521 px** drops below 11 pt [MTL §1.3].

| Diagram at Mermaid defaults | Native width | Effective text at fit [MTL §1.4] |
|---|---|---|
| `flowchart LR`, 8-node chain | ~1,430 px | **4.0 pt** |
| same graph as `TB` | ~170 px | 16 pt (fine) |
| `flowchart TB`, 5-way fan-out | ~890 px | 6.4 pt |
| sequence, 2 / 4 / 6 participants | ~450 / 850 / 1,250 px | 12.7 / 6.7 / **4.6 pt** |
| gantt, 20 tasks over 90 days | fits | 11 pt, but the axis is ~2.3 pt per day |

- **The alternative, readable zoom, needs two-axis panning**, which fights page scroll and the iOS back-swipe in a chat or feed [MTL §1.3]. **Height is cheap on a phone and width is expensive**, so mobile-tuned layout is mostly about turning width into height [MTL §1.4].
- **Dynamic Type makes it worse.** At accessibility sizes (×2.35 and up) only one node column fits in portrait [MTL §1.5].
- **The figures use Mermaid's classic metrics.** merfolk's look uses a 14 pt system font and smaller padding [THEME §1, §7]. The conclusion holds; the numbers must be re-measured before they become exit criteria.

**"Mobile-tuned", defined as acceptance criteria** [MTL §7.3]. Measured on the conformance corpus at W = 358 pt:

- effective text ≥ 13 pt at the initial zoom, and never below 11 pt with labels drawn;
- vertical-only scroll for inline diagrams up to about 30 nodes;
- tap targets ≥ 44 pt (iOS) / 48 dp (Android) at the initial zoom;
- Dynamic Type up to AX5 without truncation;
- nothing dropped: anything hidden stays reachable (§8);
- bounded churn across widths and while streaming;
- corpus target (proposed in [MTL §7.3]): ≥ 90% of flowchart, state and ER fixtures up to 30 nodes reach 13 pt with vertical-only scroll.

## 3. Options

This comparison was made on 2026-11-01, when the core was to be Rust. Under the two-native decision every option means code in both Kotlin and Swift, so depending on dugong or on elk-rs (both Rust) is no longer possible; (A) and (B) would each need two ports of their own.

| Criterion | (A) dagre default | (B) ELK | (C) Pele port, tracked upstream | (D) clean-room `merfolk-layered` | (E) Pele-bootstrapped `merfolk-layered` (recommended) |
|---|---|---|---|---|---|
| **Mermaid fidelity** | Best available for `layout: dagre` [LE §2.1]. Not the v12 default. | Best vs the **v12 default**, but only with Mermaid's 3,035-line adapter also ported [LE §2.2]. | Own geometry: "Mermaid semantics, Pele geometry". S-curve edges by default [PELE §2.1, §4]. | Own geometry. No oracle [LE §5]. | Own geometry. |
| **Mobile quality** | Input-level fixes only. Width-bounded layering, folding and orthogonal routing need phase hooks dagre lacks [MTL §7.4]. | Has chain wrapping, a layer bound and orthogonal routing [MTL §2.1–2.2], but tuned for landscape. | Re-renders at `maxWidth`: LR→TB below 640 px, a tight spacing variant [PELE §2.3]. **No width-bounded layering** [PELE §2.3]. | Designed for it [MTL §7.4]. Starts from zero. | (C)'s responsive set on day one, (D)'s phases over time. |
| **Compound robustness** | **Fails:** dugong returns `Err` on every c500 seed, and elsewhere runs edges through foreign clusters [BAKE]. | Handles them [LE §2.3, BAKE]. | **Verified:** no failure on 1,291 inputs; crossings 0.97× / **1.79×** / 0.70× elkjs on c500 / c500b / c500c [BAKE]. | Unknown until built. Long tail [LE TL;DR]. | As (C). |
| **License** | MIT [MDD §1]. | EPL-2.0; conflicts with the dual MIT/Apache licence decision; deferred [ADR 0005]. | MIT; keep the notice and per-file provenance [PELE §5]. | Ours. | MIT-derived plus ours. |
| **Effort** | A dagre port plus Mermaid's wrapper, twice. | Highest: a 55k-line engine plus the adapter [LE §2.1–2.2]. | A port per language, plus tracking upstream. | 3–5k lines for a dagre-class engine; ELK-level compound quality is "far more work" [LE TL;DR, §3]. | A port per language, then [MTL]'s items as needed (§7). |
| **Maintenance** | Own both ports. | Not ours to change. | Upstream bus factor 1, weekly layout churn, no exported layout API [PELE §7]. | Ours entirely. | Ours after the fork. Upstream churn stops mattering, but so do upstream fixes. |
| **Extensibility to width-aware layering** | Poor [MTL §2.1]. | Good, but not ours. | Moderate: phases exist in code but expose no hooks [PELE §2.1]. | **Best.** | Good, once refactored into exposed phases. That refactor is real work. |

**In one line each:**
- **(A)** is the parity choice and the wrong default: it fails on cluster-heavy graphs and cannot grow width-aware phases without losing parity.
- **(B)** is the closest to mermaid.live, and is out for size and licence.
- **(C)** means porting fast-moving code twice and keeping both in step with upstream.
- **(D)** gives full control but starts from nothing, on a problem known to have a long tail. It is the fallback if the gate is not amended (§5).
- **(E)** takes Pele's proven code and (D)'s ownership. Its main risk is that refactoring Pele into phases disturbs the tuning that makes Pele good (§10 note 2).

## 4. Recommendation

### 4.1 Default engine: `merfolk-layered`, ported from Pele — option (E)

- **Port Pele's layout core** at a pinned commit (the bake-off tested `3a2f075`, Pele 1.13.0 [BAKE]): `layout/{layered,compound,lanes,components}.ts` plus the route-to-curve geometry, shape clipping and label wrapping helpers, about 5.8k lines of TypeScript [PELE §5].
  - **Kotlin first, then Swift.** The Kotlin core has no Android dependencies [ADR 0009], so the port and its tests run on the plain JVM.
  - **Check each port against Pele** with `tools/layout-bakeoff/`: node boxes and edge routes within ε, on the bake-off inputs and the flowchart fixtures. pele-rs is a second reference: it is typed code that matches Pele 1.12.0-8 bit for bit [BAKE]. The Swift port is also checked against the Kotlin port through the shared corpus [ADR 0009].
  - **Port traps:** in-place sorts that later passes depend on, and aliasing in the compound cache [PELE §5]. Swift arrays are values, not references, so the aliasing needs care there.
  - **Attribution:** keep the MIT notice in `THIRD_PARTY_NOTICES`, and give each ported file a header such as "Ported from obsidianmd/pele@<sha> src/layout/layered.ts" [PELE §5].
- **Validate input before layout:** every size finite and non-negative, every edge endpoint in range. Reject bad input with a diagnostic, not a hang or crash [BAKE].
- **Owned and forked from day one.** A read-only upstream watch reviews Pele's `Layout:` commits and cherry-picks fixes by hand into both ports, with no obligation to merge [PELE §5, §7]. The engine's cache fingerprint includes the pinned Pele sha.
- **Integrate:** cancellation and deadline checks in the sweeps (Pele currently finishes large graphs only because it gives up routing long edges past a dummy-node cap [BAKE]), node and edge caps, and the per-group direction, paddings and side spans Pele needs [PELE §8].
- **Known quality items** from the bake-off [BAKE]:
  - stacked clusters (the c500b shape): align ranks or orders across sibling clusters;
  - an edge from a node to its own enclosing group is drawn through siblings.
- **Then evolve it into the width-aware engine**, in this order [MTL §7.2]:
  1. refactor into internal phases (`rank / order / position / route`) the planner can call;
  2. width-bounded layering (Coffman–Graham) [MTL §2.1];
  3. orthogonal routing with rounded corners, building on Pele's `tracks` mode [PELE §2.1, MTL §2.6];
  4. typewriter chain folding, for when the direction is locked [MTL §2.2];
  5. soft pins for streaming [MTL §4.3].

### 4.2 Adaptive layout: a planner above text measurement

- **Where it sits.** The planner is a pipeline stage between the semantic model and the scene. It owns the adaptation ladder. It can ask the text measurer for new sizes (for example after wrapping labels to a narrower width), then calls the layout function, or a family's geometry function, zero or more times. Text measurement is an ordinary in-process call in both languages [ADR 0009], so this needs no protocol. The layout function stays plain: graph and options in, geometry out [REV §3.1, figure 5].
- **What it does:** lay out as the source asks. If that passes the readability test at the current width, return it unchanged. Otherwise climb the ladder, stop at the first rung that reaches the targets, and report what was applied [MTL §6.2, §7.3]. At most 4–6 layouts, under 10 ms at 50 nodes on a mid-range phone (est.) [MTL §7.3].
- **All families.** Graph families, sequence and gantt all take the same viewport, policy and prior decision, and return the same report.
- **Policies:** `adaptive` for native views; `unadapted` for editor previews, export and conformance, because the reader's screen is unknown [MTL §6.2]. Other policies (an always-mobile preset, outline only) wait for working code (§9).
- **Reporting:** every adaptation is listed in the positioned layout and the scene. Views can show a dismissible "Adapted for width · Show unadapted" chip, which re-runs with `unadapted` [MTL §6.2].
- **Pure, with hysteresis owned by the view.** The planner and the layout function are pure: the same inputs give the same output. Hysteresis (not flipping back and forth near a threshold) needs memory, so the view keeps the previous decision and passes it in as an explicit input. That input is part of the cache key. A result cut short by a deadline is never cached [REV §3.6 e].

**What "the same diagram" means** [MTL §6.1]:

| Always holds (every policy) | May change in `adaptive` | Never |
|---|---|---|
| Node and edge sets; label text; shapes; `classDef`/`style`/`linkStyle`; subgraph membership and nesting; edge direction; precedence (if A→B on a non-back edge, A reads before B); model order among siblings; click actions; accessibility | Direction (LR↔TB, RL↔BT); positions; spacing; label line breaks; layer assignment (within precedence); routing style; chain folding; family chrome (sticky header, pinned column) | Dropping elements; merging nodes; truncating text without a reachable full version; collapsing without a collapse record |

**Tier-1 adaptations** (milestone 3, full flowchart and phone fit [NA §12]; [MTL]'s P0):

1. **Tighter spacing:** a phone preset of 24–32 pt node and rank spacing, keeping at least 8 pt between tappable elements [MTL §2.5].
2. **Label wrap to width:** a wrap width derived from the column budget, with balanced line breaking and re-measured sizes. Explicit `<br/>` is kept and text is never truncated [MTL §2.4].
3. **Direction by fit:** compare both orientations and choose by fit, with hysteresis from the prior decision. Flip by transposing the same ranks and orders, so crossings and relative order survive [MTL §2.3, §4.2].
4. **Zoom and level of detail:** show at scale 1 when text reaches 13 pt. Otherwise fit to width, hide labels below ~7 pt, and offer a full-screen viewer at readable zoom. Never auto-scale below 11 pt with labels drawn [MTL §3.2].
5. **Outline mode,** built from the accessibility tree: nodes in rank order with their outgoing edges, and a transcript for sequence. It is the default at accessibility text sizes when no 2D layout reaches the floor [MTL §3.4].

Later tiers: width-bounded layering, orthogonal routing; collapsible subgraphs, chain folding, streaming pins, animated transitions [MTL §7.2].

**Built, 2026-11-21:** rungs 1 to 3 in both cores and all four views, as the [phone fit, tier 1](2026-11-21-phone-fit-planner-tier-1.md) design note describes: width classes 10 to 25% apart, planned at their floor; Pele's tight spacing; labels re-wrapped from the first measurement's break widths and measured once more only if kept; LR to TB and RL to BT only when that makes the diagram fit, never a subgraph's own direction; hysteresis of 15% from the prior decision, and a flip held while streaming. The policy names in code are `ADAPTIVE` and `AS_AUTHORED` (this doc's `unadapted`). At 358 points, 700 of the 776 accepted Mermaid corpus flowcharts are readable adapted, against 565 as authored. Rungs 4 and 5 (zoom and level of detail, outline) are not built yet.

### 4.3 No parity engine; Mermaid's graph geometry is not matched

- **dugong is out.** It is Rust, and the two-native decision rules out Rust [ADR 0009]. Porting dagre and Mermaid's wrapper into Kotlin and Swift is possible later, if a host asks for dagre-like output.
- **ELK stays deferred**, for size and licence [ADR 0005].
- **So no merfolk mode reproduces mermaid.live's graph geometry**, for either `layout: dagre` or the v12 ELK default. A source that asks for `layout: dagre` or `layout: elk` gets the default engine plus an info diagnostic.
- **Users will file "looks different from GitHub" bugs** [LE §5]. The answer is the documented "Mermaid semantics, merfolk geometry" stance, the quality metrics in §8, and the adaptation report.

### 4.4 Sequence and gantt

Both are arithmetic layouts, ported from Mermaid. The planner adapts them through view-level answers, driven by scene metadata (sticky regions, per-element minimum scale, outline) [MTL §7.1].

- **Sequence:** measured actor widths and wrapped messages fit about 3 participants at scale 1 [MTL §3.5]. A **sticky participant header** while lifelines scroll vertically. Beyond ~4 participants, horizontal pan with the header in sync, or **transcript mode** [MTL §3.4–3.5].
- **Gantt:** a **pinned task-name column** (~120 pt) with a **horizontally scrolling timeline** at a readable 12 pt per day, and a sticky time axis [MTL §3.5]. Built 2026-11-22T09:50-08:00 ([Gantt charts](2026-11-22-gantt-charts.md)): below a 600-point width class, the column is as wide as the names, at most 40% of the class's floor and at least 96 points; the timeline is at most 3,000 points; the scene names the column and the axis (`stickyColumn`, `stickyHeader`) and the views keep both in sight.

### 4.5 Streaming stability

Streaming draws progressively: the diagram re-renders at statement boundaries while text arrives [ADR 0008].

- **Now:** declaration-order tie-breaking in every phase, so new nodes append below or to the right; re-layout debounced ~100–200 ms (est.); and a **monotone policy** while streaming: once flipped, folded or collapsed, stay that way until the source is final, then settle once.
- **Later:** soft pins on previous ranks and orders, and **animated transitions** keyed by stable id, crossfading under Reduce Motion [MTL §4].
- Sequence and gantt are naturally append-stable: column widths may grow during a stream but never shrink [MTL §4.3].

## 5. Gate: the compound-graph bake-off

**It ran on 2026-11-15** ([BAKE]). Pele, pele-rs, dugong and elkjs laid out the c500, c500b and c500c graphs (500 nodes, 25 clusters), random graphs of 50 to 5,000 nodes, and 1,270 real flowcharts.

| # | Criterion | Result |
|---|---|---|
| 1 | **Robust:** no crash, NaN or timeout; children inside parents, no sibling overlap, endpoints on borders | **Pass.** 0 failures on 1,291 inputs. |
| 2 | **Compound quality:** crossings ≤ ~1.2× elkjs's on c500 / b / c, and no edge through a foreign cluster | **Fail** on c500b (1.79×). c500 0.97×, c500c 0.70×. No foreign-cluster edges on the three gating graphs. |
| 3 | **No regression where dagre works:** median crossings ≤ dugong's, total edge length ≤ 1.15× | **Pass** on real flowcharts (length 1.01×). Mixed on random graphs. |
| 4 | **Speed:** within 2× of dugong at 50 and 500 nodes; finishes at 5,000 | **Pass.** pele-rs 0.10 / 2.5 / 30 ms. |
| 5 | **Deterministic** across runs and processes | **Pass.** Byte-identical. |
| 6 | *Not gating:* owner side-by-side review, corpus target | Not done. |

**Amendment, confirmed by the owner 2026-11-16:** criterion 2 passes on c500 and c500c. c500b-style stacked clusters are tracked as a known weakness with a target (§4.1). With the amendment, Pele passes and (E) stands. Without it, the strict reading would have sent merfolk to the clean-room fallback (D), which [BAKE] argues is a poor trade.

Malformed input is outside the criteria but matters: Pele hangs on NaN sizes, which is why §4.1 requires validation [BAKE].

## 6. API sketch

Short signatures, to fix the shape. Names are provisional.

**Kotlin**

```kotlin
// The layout function: plain, synchronous, no viewport, no policy.
fun layoutLayered(graph: LayoutGraph, options: LayeredOptions, control: Control): PositionedLayout

class LayoutPlanner(private val measurer: TextMeasurer) {
    fun plan(model: DiagramModel, viewport: Viewport, policy: LayoutPolicy,
             prior: AdaptationDecision?): PlannedLayout
}

enum class LayoutPolicy { UNADAPTED, ADAPTIVE }
data class PlannedLayout(val layout: PositionedLayout, val report: AdaptationReport)
```

**Swift**

```swift
func layoutLayered(_ graph: LayoutGraph, options: LayeredOptions, control: Control) throws -> PositionedLayout

struct LayoutPlanner {
    let measurer: TextMeasurer
    func plan(_ model: DiagramModel, viewport: Viewport, policy: LayoutPolicy,
              prior: AdaptationDecision?) throws -> PlannedLayout
}

enum LayoutPolicy { case unadapted, adaptive }
```

- **`Viewport`** is a plain value: available width, optional height, font scale, whether accessibility text sizes are on, which axes may scroll (vertical in a feed, both in a viewer, none in a thumbnail), the comfortable and minimum text sizes (13 and 11 pt by default), and whether the source is still streaming. It holds no handles to earlier layouts.
- **`AdaptationReport`** lists the adaptations applied (empty means unadapted), the fit scale, the effective text size, which axes need panning, and a reason code. It also carries the `AdaptationDecision` the view passes back next time.
- **Adaptations** at tier 1: compact spacing, wrap labels, flip direction, level of detail, outline, and family chrome. Later ones (bounded width, orthogonal routing, chain folding, collapsed clusters) are added when built.
- **Cache key:** built only from inputs: source, theme, measurer, policy, a viewport width bucket and the prior decision. It never depends on the result [REV §3.1].
- **Phases** stay internal to the layout module. The planner calls them for transposed flips; they are not public API.

## 7. Effort and milestone mapping

All figures are engineer-week estimates (est.). The Kotlin figures reuse [PELE §5] and [MTL §7.2]. The Swift figures assume a second port of code already ported once, with the harness and corpus in place (proposed).

| Work, to the end of milestone 3 | Kotlin | Swift |
|---|---|---|
| Pele layout core port, checked against Pele | 3–5 | 2–4 |
| Integration: validation, cancellation, caps, flowchart glue | 2–3 | 1.5–2.5 |
| Planner and tier-1 adaptations | 4.5–5 | 3–4 |
| View work for tier 1 | ~1.5 | ~1.5 |

**Total to the end of milestone 3** (est.): about 16–23.5 weeks of core layout work plus about 3 of view work, against 9.5–13 plus 3 for the single Rust core planned before. Some of tier 1 overlaps Pele's existing turn-to-fit and tight variants [PELE §2.3]. Each Pele fix cherry-picked later also costs twice.

| Milestone [NA §12] | Layout work |
|---|---|
| **1. Walking skeleton** [ADR 0008] | One simple flowchart through the real text-measurement path on both phones, with a simple layered layout. The Pele port starts in milestone 2. |
| **2. Pele layout port**, **3. Full flowchart and phone fit** | Both ports finished and integrated (2); planner with tier 1 (3). **Exit:** the §8 invariants and quality metrics replace the dagre structure check of the old architecture milestone table. |
| **4. Sequence**, **5. State, class, ER** | Sequence sticky header and transcript (4). Class, state and ER (compound-heavy); internal phases; width-bounded layering (5). |
| **After milestone 5** | Orthogonal routing; collapsible subgraphs; streaming pins; animated transitions. The c500b fix. |
| **Later still** | Gantt pinned column and timeline (built 2026-11-22); chain folding; minimap. |

## 8. Conformance

This replaces the engine pairing in the compatibility decision record ([ADR 0006](../decisions/0006-mermaid-compatibility-target-and-conformance.md)) for graph families.

**The contract, stated plainly:**

- **Language conformance for all families:** merfolk accepts and rejects the same Mermaid source as Mermaid 12.2.0, with the same diagnostics and semantic model.
- **Geometry conformance only where Mermaid's maths is ported:** sequence, gantt, pie and the other arithmetic families, at `unadapted`, compared against recorded Mermaid output within ε.
- **Graph families get merfolk geometry, judged by quality metrics:** crossings, bends, edge length, area, aspect ratio and effective text size at 358 pt, with elkjs and recorded Mermaid output as references, scored with `tools/layout-bakeoff/` (thresholds proposed later from the corpus).

**Checks on `merfolk-layered`:**

- during the port: differential tests against Pele at the pinned sha, and Kotlin against Swift;
- after deliberate divergence: frozen merfolk goldens, reviewed on change;
- invariant fuzzing: finite coordinates, children inside parents, no sibling overlap, endpoints on borders, and bad input rejected cleanly [PELE §3, BAKE].

**Checks on `adaptive` output**, at W = 358 pt and other phone widths:

- **every element accounted for:** each node, edge, label and cluster of the semantic model is in the scene, or is covered by a named, reversible collapse record that lists the hidden ids and how to expand them;
- **the "always holds" column of §4.2:** membership, precedence on non-back edges, model order among siblings;
- **minimum text size:** ≥ 11 pt effective at the initial zoom whenever labels are drawn [MTL §1.2];
- **no horizontal scroll** with vertical-only scrolling for fixtures up to 30 nodes, or the report says panning is needed;
- **determinism:** the same inputs, prior decision included, give the same layout across processes;
- **bounded change on resize:** median node movement under 20% of the viewport width between adjacent width buckets, and no flip-flop between w and w × 1.15 when the prior decision is passed [MTL §4.2, §7.3];
- **honest reports:** any difference from the `unadapted` run appears in the report;
- **corpus target:** the §2 figure (proposed in [MTL §7.3]).

## 9. Open questions for the owner

1. ~~**Confirm the amended bake-off criterion** (§5).~~ **Confirmed by the owner 2026-11-16.**
2. **Export default.** `unadapted` (the reader's screen is unknown) or "as shown" when the host passes the current width [MTL §6.2]?
3. **Per-diagram source override.** Accept `config: { merfolk: { layout: unadapted } }` in frontmatter? Whether mermaid.js tolerates unknown config keys without warnings is unverified [MTL §6.2].
4. **An always-mobile policy** that applies the phone preset even when the unadapted layout fits [MTL "Implications" §8]?
5. **Tell kepano about the Pele ports?** MIT needs no permission. A courtesy note, plus upstream bug reports with repros (such as the NaN hang), costs little [PELE §7].
6. **Default edge style.** Pele's S-curves divide users (#100) [PELE §3]; orthogonal with rounded corners is closer to v12 and recommended for phones [MTL §2.6]. Which ships first?

## 10. Reviewer notes

The writing subagent's flags from 2026-11-01, with their status.

1. **Upstream fixes.** Resolved: a read-only upstream watch (§4.1).
2. **Refactoring Pele into phases risks the tuning we're buying** [PELE §8]. Open. Keep the Pele-equivalent path as a regression baseline for every phase change.
3. **The recommendation rested on an unrun gate.** Resolved: the bake-off ran (§5).
4. **The full-flowchart milestone (3) has no Mermaid oracle for graph layout.** Still true. §8 uses quality metrics and invariants instead, which is weaker evidence than an oracle. Resolved for the milestone table: the old architecture table is replaced by [NA §12].
5. **"Show original" was ambiguous.** Resolved: the chip says "Show unadapted".
6. **The readability numbers use classic metrics.** Open; see §2.
7. **Licensing paperwork.** Open: the licence decision record should name Pele as a third-party-derived component, and the repo needs a `THIRD_PARTY_NOTICES` entry [PELE §5].

## 11. History

- 2026-11-21T21:47-08:00 — Tier 1 rungs 1 to 3 built (§4.2, "Built"); the `unadapted` policy is `AS_AUTHORED` in code.
- 2026-11-16T01:12-08:00 — Milestone 1 row: a simple layered layout; the Pele port starts in milestone 2, matching the native architecture doc.
- 2026-11-16T01:05-08:00 — Owner confirmed Pele as the starting point and the amended crossing criterion (§5). The engine choice is accepted; the adaptive planner stays Proposed. Open question 1 is answered. Milestone names and numbers now follow the native architecture doc's table ([NA §12]): the old "M0" is milestone 1, the old "M1" spans milestones 2 (Pele port) and 3 (full flowchart and phone fit).
- 2026-11-16T01:00-08:00 — Revised after the two-native decision ([ADR 0009](../decisions/0009-two-native-implementations.md)), the owner scope decisions ([ADR 0008](../decisions/0008-owner-scope-decisions-2026-11-15.md)), the bake-off ([BAKE]) and the design review ([REV] §3.1, §3.4, §3.6 e–f, §5).
  - The Pele port targets Kotlin and Swift, not Rust; pele-rs becomes a test reference. Input validation is required.
  - §5's "not run, needs approval" is replaced by the results and a proposed amendment to criterion 2, pending owner confirmation.
  - dugong is removed as the opt-in parity engine; there is no parity engine for now. ELK stays deferred.
  - `AdaptiveLayout<E: LayoutEngine>` is replaced by a planner above text measurement that serves all families. The `Parity` policy is renamed `unadapted`; `Mobile` and `Linear` are dropped for now.
  - The element invariant allows named, reversible collapse records. Hysteresis is an explicit input owned by the view.
  - The conformance contract is stated in §8. The Rust API sketch is replaced by Kotlin and Swift signatures. The effort estimate covers two languages.
  - "Keep the last good render until the fence closes" is replaced by progressive drawing [ADR 0008].
  - Removed: the size rows and the `lite` budget (Rust-specific), the dugong section, the reviewer notes on dugong size, bake-off approval, elkjs approval and crate naming.
- 2026-11-22T09:50-08:00 — §4.4: the Gantt pinned column and timeline are built ([Gantt charts](2026-11-22-gantt-charts.md)).
- 2026-11-01T19:25-08:00 — Coordinator review. Accepted reviewer note 1: "no upstream tracking" becomes a read-only upstream watch with manual cherry-picks. Note 10 (a `THIRD_PARTY_NOTICES` entry for Pele) will be done when the port lands. The other notes are left for the owner.
- 2026-11-01T19:20-08:00 — Proposed.
