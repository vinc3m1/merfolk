# Layout strategy: default engine, adaptive policy and the Pele port

- Date: 2026-11-01T19:20-08:00
- Status: Proposed — awaiting owner review
- Authors: coordinator + writing subagent
- ADR: [0007 — Default layout engine and adaptive layout policy](../decisions/0007-default-layout-engine-and-adaptive-policy.md)
- Supersedes: [Architecture](2026-11-01-architecture.md) §8.2 (engines and their order), and the "dagre-compatible default" bullet of [ADR 0005](../decisions/0005-layout-engine-strategy-and-elk-licensing.md)
- Builds on: [ARCH] §8 and §14, the owner input in its History (2026-11-01T19:00), and [THEME]

**Sources.** Every number is tagged with where it comes from. Research notes are in `docs/research/`:

| Tag | Source |
|---|---|
| [LE] | `2026-11-01-layout-engines.md` |
| [PELE] | `2026-11-01-pele-deep-dive.md` |
| [MTL] | `2026-11-01-mobile-tuned-layout.md` |
| [MDD] | `2026-11-01-merman-deep-dive.md` |
| [MI] | `2026-11-01-mermaid-internals.md` |
| [ARCH] | `docs/design/2026-11-01-architecture.md` |
| [THEME] | `docs/design/2026-11-01-theming-and-look.md` |

"(proposed)" marks a number this doc introduces, which the owner can tune. "(est.)" marks an estimate carried over from the notes. Nothing here was measured for this doc; no external code was run.

## TL;DR

- **Default engine: `merfolk-layered`**, merfolk's own layered engine, **bootstrapped by porting Pele's layout core** (~3.9k lines of MIT TypeScript [PELE TL;DR]) into Rust at a pinned commit. It is forked from day one, with attribution. A **read-only upstream watch** cherry-picks bug fixes manually, with no obligation to stay in sync (coordinator, accepting reviewer note 1). It then grows the width-aware phases Pele lacks: width-bounded layering, chain folding and orthogonal routing [MTL §7.4].
- **Why Pele:** it is the only permissively licensed engine we know of whose compound-graph design (each subgraph laid out on its own, then placed as a box with ports) avoids the failure that breaks every dagre implementation on cluster-heavy graphs [PELE §2.2, LE §2.3]. It is small, deterministic, and already re-renders by width [PELE §2.3, §2.5].
- **`AdaptiveLayout`** wraps any engine. It keeps the unadapted layout whenever that is readable at the current width, and otherwise applies the smallest set of named adaptations and **reports** them, so hosts can offer "Show original" [MTL §6.2, §7.3]. `adaptive` is the default for native views; `parity` is the default for editors and export.
- **dugong** (merman's dagre port, bit-identical to Mermaid's `layout: dagre` [LE §2.1]) becomes an **opt-in, unmodified `parity` engine**. That resolves [ARCH §14.2]. It is not needed at M1 and is not in `lite` by default (~250 KB [LE §2.1]).
- **Tension, stated plainly:** Mermaid 12's default layout is ELK [MI TL;DR]. merfolk matches it in no mode. Parity mode matches `layout: dagre`; the default matches nothing in Mermaid by design.
- **Gate:** a compound-graph bake-off of Pele and pele-rs against dugong on the c500 graphs and the flowchart fixtures (§5). **It needs the owner's approval to run third-party code, which has not been given.** If Pele fails, fall back to a clean-room engine that uses Pele only as a reference.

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

**dagre** is a JavaScript implementation of this pipeline in the style of Graphviz `dot` (network-simplex ranking, sweep ordering, Brandes–Köpf). Mermaid used it as the default through v11 and still ships it as `layout: dagre` (fork `dagre-d3-es` 7.0.14) [LE TL;DR, §2.1]. **ELK** (Eclipse Layout Kernel) is a much larger Java library; its `layered` algorithm adds ports, orthogonal routing and many strategies per phase. elkjs is a transpile of it, and Mermaid 12 made it the default for flowchart, state, class, ER, requirement, use case and agentflow [LE TL;DR, MI TL;DR].

**Why both are desktop-oriented.** Neither knows the width of the screen. dagre takes only spacing values, and the drawing is as wide as the graph makes it. ELK's `aspectRatio` defaults to 1.6, a landscape shape [MTL §2.2]. Mermaid then scales the SVG to its container (`useMaxWidth`) and, since 2014, has treated fitting as the host page's job [MTL §1.3]. On a phone that means either tiny text or two-axis panning (§2).

**Compound graphs** are graphs with subgraphs (clusters) that can nest, and edges that cross cluster borders. They are hard because each cluster must stay one unbroken rectangle in every row it touches. That constrains both ranking and ordering (Forster 2002), and the constraints can become contradictory. dagre models clusters with border dummy nodes, and **every dagre implementation tested breaks** on graphs with many cross-cluster edges: dugong returns `Err`, dagre-d3-es throws, and one Rust crate silently returns NaN [LE TL;DR, §2.3]. Mermaid works around it only for clusters with *no* external edges, by laying them out separately [LE §2.2]. Pele instead lays out *every* group separately and places it in its parent as a single box with ports where edges cross [PELE §2.2].

**Other families are arithmetic.** Of about 40 diagram types in 7 layout families, only the layered-graph family and the force/constraint family need a real graph engine. Sequence, gantt, timeline, gitGraph, pie, charts, grids and trees are arithmetic over measured text sizes [LE TL;DR, §1]. This doc is about the layered family, plus the view-level answers for sequence and gantt (§4.5).

## 2. The mobile problem, quantified

All figures are [MTL]'s arithmetic over Mermaid 12.2 defaults (16 px font, 50 px spacing), not measurements [MTL §1.4, "Uncertain items"].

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
- **The neo look shifts these numbers.** merfolk's proposed default, neo-lite, uses a 14 pt system font and 16 × 12 label padding instead of classic's 16 px and 30 × 15 [THEME §1, §7]. By the same formula the comfortable limit becomes about 385 px (358 × 14 / 13, our arithmetic), but nodes also get smaller. The conclusion holds; the figures must be re-measured with the oracle recorder.

**"Mobile-tuned", defined as acceptance criteria** [MTL TL;DR, "Implications" §1, §7.3]. Measured on the conformance corpus at W = 358 pt:

- effective text ≥ 13 pt at the initial zoom, and never below 11 pt with labels drawn;
- vertical-only scroll for inline diagrams up to about 30 nodes;
- tap targets ≥ 44 pt (iOS) / 48 dp (Android) at the initial zoom;
- Dynamic Type up to AX5 without truncation;
- nothing dropped: anything hidden stays reachable;
- bounded churn across widths and while streaming;
- corpus target (proposed in [MTL §7.3]): ≥ 90% of flowchart, state and ER fixtures up to 30 nodes reach 13 pt with vertical-only scroll.

## 3. Options

| Criterion | (A) dugong default | (B) ELK | (C) Pele port | (D) clean-room `merfolk-layered` | (E) Pele-bootstrapped `merfolk-layered` (recommended) |
|---|---|---|---|---|---|
| **Mermaid fidelity** | **Best available:** bit-identical to `dagre-d3-es` 7.0.14, i.e. Mermaid's `layout: dagre` [LE §2.1]. Not the v12 default. | Best vs the **v12 default**, but only with Mermaid's 3,035-line adapter also ported [LE §2.2]. elk-rs's compound output did not match elkjs [LE §2.1]. | Own geometry: "Mermaid semantics, Pele geometry". S-curve edges by default [PELE §2.1, §4]. | Own geometry. No oracle [LE §5]. | Own geometry by default; dagre parity via opt-in dugong. |
| **Mobile quality** | Input-level fixes only (spacing, wrap, direction flip by a second run). Width-bounded layering needs a forked ranker, which breaks bit-identity; folding and orthogonal routing need phase hooks dagre lacks [MTL §7.4]. | Has chain wrapping, a Coffman–Graham layer bound and orthogonal routing [MTL §2.1–2.2], but tuned for landscape (aspect 1.6). | Re-renders at `maxWidth`: LR→TB below 640 px, a tight spacing variant, components in rows [PELE §2.3]. **No width-bounded layering**; the layout never sees the width [PELE §2.3]. | Designed for it: pluggable layering, folding, pins, orthogonal routing [MTL §7.4]. Starts from zero. | (C)'s responsive set on day one, (D)'s phases over time. |
| **Compound robustness** | **Fails:** `Err` on c500 and c500b [LE §2.3]. | Handles them: elkjs 1,097 / 341 / 393 ms on c500 / b / c [LE §2.3]. | **Immune by design** (recursive per-group layout with ports); **unverified on c500** [PELE §2.2, §3]. Ranks are not aligned across sibling clusters [PELE §2.2]. | Unknown until built. Known approach: Forster-style constrained ordering [LE §3]. Long tail (mmdr) [LE TL;DR]. | As (C), gated by §5. |
| **Size** | ~250 KB [LE §2.1]. | ~2.15 MB (elk-rs, all algorithms) vs the 1.2 MB `lite` budget [LE §2.1, ARCH §2]. | ~100–200 KB (uncertain) [PELE §5]. | Likely similar to (C); unmeasured. | (C)'s size, plus 250 KB only in builds that add dugong. |
| **License** | MIT/Apache [MDD §1]. | EPL-2.0; conflicts with ADR 0002; deferred [ADR 0005 History]. | MIT; keep the notice and per-file provenance headers [PELE §5]. | Ours. | MIT-derived plus ours. |
| **Effort** | Lowest for the engine, plus the Mermaid wrapper port (cluster extraction, spacing, re-anchoring, self-loops) [ARCH §8.2]. | Highest: a 55k-line port or dependency plus the adapter [LE §2.1–2.2]. | 3–5 engineer-weeks for a faithful port, then 2–3 weeks of merfolk integration (est.) [PELE §5]. | 3–5k lines for a dagre-class engine; ELK-level quality on compound graphs is "far more work" [LE TL;DR, §3]. | (C)'s 5–8 weeks, then [MTL]'s P1/P2 items as needed (§7). |
| **Maintenance / bus factor** | merman: bus factor 1, 8 upgrade guides in 8 months; the crates are "implementation dependencies", not a stable API [MDD TL;DR, LE "Implications" §1]. Pinning unmodified limits exposure. | ELK itself is mature; the Rust ports are weeks old (elk-rs 9★) [LE §2.1]. | Upstream bus factor 1 (91% of commits by kepano), weekly layout churn, no exported layout API [PELE §7]. Tracking would cost 0.5–1 day/month [PELE §5]. | Ours entirely. | Ours after the fork. Upstream churn stops mattering, but so do upstream fixes. |
| **Extensibility to width-aware layering** | Poor: the ranker is pluggable only in a fork [MTL §2.1]. | Good, but not ours to change. | Moderate: the phases exist in code (`rank()`, `reduceCrossings()`, `position()`) but expose no hooks [PELE §2.1]. | **Best:** built for it. | Good, once (C) is refactored into exposed phases. That refactor is real work. |

**In one line each:**
- **(A)** is the safe parity choice and the wrong default: it is the engine that fails on cluster-heavy graphs, and it cannot grow width-aware phases without giving up the parity that is its only advantage.
- **(B)** is the closest to mermaid.live, and it is out for size and licence. It stays deferred, possibly indefinitely [ADR 0005 History].
- **(C)** gives the strongest permissive starting point for compound graphs and mobile, at the cost of owning someone else's fast-moving code. Its quality on c500-type graphs is unproven.
- **(D)** gives full control but starts from nothing, on a problem known to have a long tail.
- **(E)** takes (C)'s proven code and (D)'s ownership and phase plan. Its main risk is that refactoring Pele into phases disturbs the tuning that makes Pele good (Reviewer note 2).

## 4. Recommendation

This is the coordinator's editorial call, written up as given. The writing subagent's disagreements are in §10.

### 4.1 Default engine: `merfolk-layered`, bootstrapped from Pele — option (E)

- **Port Pele's layout core** at a pinned commit (`3a2f075` was the one read [PELE scope]) into a new crate. That is `layout/{layered,compound,lanes,components}.ts` plus the route-to-curve geometry, shape clipping and label wrapping helpers: about 5.8k lines of TypeScript, about 7–7.5k lines of Rust (est.) [PELE §5].
  - **Attribution:** keep the MIT notice in `THIRD_PARTY_NOTICES`, and give each ported file a header such as "Ported from obsidianmd/pele@<sha> src/layout/layered.ts" [PELE §5].
  - **Port method:** a geometry-level differential harness against Pele at the pinned sha (node x/y/w/h and edge routes within ε), not SVG bytes. pele-rs is a cross-check, not a dependency: it was written in one day, is unpublished, and skips the responsive path [PELE TL;DR, §8].
  - **Port traps to keep:** in-place sorts that later passes depend on, and aliasing in the compound cache [PELE §5].
- **Owned and forked from day one.** A read-only upstream watch: review Pele's `Layout:` commits periodically and cherry-pick fixes by hand, with no obligation to merge [PELE §5, §7]. The engine id is `"layered"`, and its fingerprint includes the pinned Pele sha [PELE §8].
- **Integrate:** map onto the `merfolk.layout` profile, add `Control` checks (cancellation, budgets) in the sweep, track and port loops, fit the two-phase measurement batch, and add the `ext.merfolk` fields Pele needs (per-group direction, paddings, `seq`, side `span`, route axis flags) [PELE §8, "Implications"].
- **Then evolve it into the width-aware engine**, in this order [MTL §7.2]:
  1. refactor into exposed phases (`rank / order / position / route`) with hooks;
  2. width-bounded layering (Coffman–Graham; MinWidth + Promote) [MTL §2.1];
  3. orthogonal routing with rounded corners, building on Pele's existing `tracks` mode [PELE §2.1, MTL §2.6];
  4. typewriter chain folding, for when the direction is locked [MTL §2.2];
  5. soft pins for streaming [MTL §4.3].
  Also fix known Pele issues on our side, such as declaration-order-dependent crossings (#110), and consider network-simplex ranking as an option [PELE §3, §8].

### 4.2 `AdaptiveLayout`: a policy wrapper over any engine

- **What it does:** run the layout as the source asks. If it passes the readability test at the current width, return it unchanged. Otherwise climb a ladder of named adaptations, stop at the first that reaches the targets, and report what was applied [MTL §6.2 option D, §7.3]. At most 4–6 layouts, under 10 ms at 50 nodes on mid-range Android (est.) [MTL §7.3].
- **Defaults:** `adaptive` for the native views (SwiftUI, Compose); `parity` for editor previews and export, because the reader's screen is unknown [MTL §6.2]. The export default is open (§9).
- **Reporting:** every adaptation is listed in the positioned layout and the scene (§6). Views can show a dismissible "Adapted for width · Show original" chip [MTL §6.2].
- **Engine-independent.** Input-level adaptations rewrite the graph and options, so they work over dugong unchanged. Phase-level adaptations need `merfolk-layered`; over dugong they are unavailable, and the report says so [MTL §7.1].

**What "the same diagram" means** [MTL §6.1]:

| Always holds (every policy) | May change in `adaptive` | Never |
|---|---|---|
| Node and edge sets; label text; shapes; `classDef`/`style`/`linkStyle`; subgraph membership and nesting; edge direction (arrowheads); precedence (if A→B on a non-back edge, A reads before B); model order among siblings; click actions; accessibility | Direction (LR↔TB, RL↔BT); absolute positions; spacing; label line breaks; layer assignment (within precedence); routing style; chain folding; family chrome (sticky header, pinned column, legend position) | Dropping elements; merging nodes; truncating text without a reachable full version; collapsing silently (collapse is shown and reversible) |

**Tier-1 adaptations** (M1; [MTL]'s P0, about 4.5–5 engineer-weeks of core work plus about 1.5 per platform (est.) [MTL §7.2]):

1. **Tighter spacing:** a phone preset of 24–32 pt node and rank spacing, keeping at least 8 pt between tappable elements [MTL §2.5].
2. **Label wrap to width:** a wrap width derived from the column budget, with balanced line breaking. Explicit `<br/>` is kept and text is never truncated [MTL §2.4].
3. **Direction by fit:** compare both orientations and choose by fit, not by a fixed breakpoint, with hysteresis. Over `merfolk-layered`, flip by transposing the same ranks and orders, so crossings and relative order survive [MTL §2.3, §4.2].
4. **Zoom/LOD policy:** show at scale 1 when text reaches 13 pt. Otherwise fit to width, hide labels below ~7 pt, and offer a full-screen viewer at readable zoom. Never auto-scale below 11 pt with labels drawn [MTL §3.2].
5. **Outline/list mode,** built from the existing accessibility tree: nodes in rank order with their outgoing edges, and a transcript for sequence. It is the default at accessibility text sizes when no 2D layout reaches the floor [MTL §3.4].

Later tiers: width-bounded layering, orthogonal routing (P1); collapsible subgraphs, chain folding, streaming pins, animated transitions (P2) [MTL §7.2].

### 4.3 dugong: an opt-in `parity` engine

- **Role:** "looks like Mermaid's `layout: dagre`". The crate is `merfolk-layout-dagre`, engine id `"dagre"`, depending on pinned, **unmodified** `dugong` and `dugong-graphlib`, plus a port of Mermaid's dagre wrapper [ARCH §8.2].
- **This resolves [ARCH §14.2].** The default no longer promises dagre bit-identity, so improving compound handling and staying bit-identical no longer pull against each other. dugong stays exact; compound robustness belongs to `merfolk-layered` [MTL "Implications" §5, PELE "Implications"].
- **Packaging:** ~250 KB [LE §2.1], so it is **not in `lite`** unless the measured `lite` build leaves room in its 1.2 MB budget [ARCH §2].
- **When:** not needed at M1. The M1 hosts are native views, whose default is `adaptive` on `merfolk-layered`. Land it when an editor or export host needs dagre parity, and no later than the milestone that adds export (M4) (proposed). The 12.2.0 `layout: dagre` oracle is recorded from M0 anyway [ADR 0006], so it can be validated whenever it lands.
- **Source `layout: dagre`** selects dugong where it is built in. Without it, the default engine runs and an info diagnostic says so.

### 4.4 Mermaid 12's ELK default stays unmatched

Mermaid 12 lays out flowchart, state, class, ER, requirement, use case and agentflow with ELK by default [MI TL;DR]. With ELK deferred [ADR 0005 History]:

- **No merfolk mode reproduces mermaid.live's default flowchart geometry.** Parity mode matches `layout: dagre`, which v12 keeps as an opt-in and the "tiny"-build fallback and may maintain less [LE TL;DR, ARCH §14.1].
- **A source that asks for `layout: elk`,** or that relies on the v12 default, gets the default engine plus an info diagnostic [ADR 0005 History].
- **In look, `merfolk-layered` may sit closer to v12 than dagre does** once orthogonal routing is the adaptive default: v12 renders ELK's orthogonal routes with rounded corners, while dagre's polylines are drawn as `basis` curves [MTL §2.6, LE §3]. This is an inference, not a measurement.
- **Users will file "looks different from GitHub" bugs** [LE §5]. The answer is the adaptation report, the documented "Mermaid semantics, merfolk geometry" stance [PELE "Implications"], and dugong for hosts that need it.

### 4.5 Sequence and gantt: view-level answers

Both are arithmetic layouts, so the fix is in the view, driven by additive scene metadata (`sticky` regions, per-element `min_scale`, outline) [MTL §7.1].

- **Sequence:** measured actor widths and wrapped messages, which fit about 3 participants at scale 1 [MTL §3.5]. A **sticky participant header** while lifelines scroll vertically, with no mirrored bottom row on mobile. Beyond ~4 participants, horizontal pan with the header in sync, or **transcript mode** (one row per message, `loop`/`alt` as indented sections) [MTL §3.4–3.5]. About 2 engineer-weeks (est.) [MTL §7.2].
- **Gantt:** a **pinned task-name column** (~120 pt) with a **horizontally scrolling timeline** at a readable 12 pt per day, a sticky time axis and scale-adapted tick formats [MTL §3.5]. Asana, ClickUp and monday.com offer no Gantt on mobile, so this is a differentiator [MTL TL;DR]. About 2 engineer-weeks (est.) [MTL §7.2].

### 4.6 Streaming stability

[MTL §4] and [ARCH §8.4]:

- **Now:**
  - **model-order tie-breaking** in every phase, so new nodes append below or to the right;
  - **keep the last good render** until the fence closes;
  - re-layout only at statement boundaries, debounced ~100–200 ms (est.);
  - a **monotone policy** while streaming: once flipped, folded or collapsed, stay that way until the fence closes, then settle once.
- **Later:** soft pins on previous ranks and orders (needs `merfolk-layered` phases), and **animated transitions** keyed by stable id in two stages, crossfading under Reduce Motion.
- Sequence and gantt are naturally append-stable: column widths may grow during a stream but never shrink [MTL §4.3].

## 5. Gate: the compound-graph bake-off

> **Running external code needs explicit owner approval, which has not been given.** Nothing below has been run. The bake-off would execute Pele (JS, in Node), pele-rs (Rust), dugong, and optionally elkjs as a quality reference, in a sandbox, at pinned versions.

**Inputs:**
- the c500, c500b and c500c graphs: 500 nodes, 25 clusters, with 23, 26 and 381 of 650 edges inside a cluster [LE §2.3]. The original harness was temporary, so the generators must be rebuilt from [LE §2.3]'s description (mulberry32 seed 42);
- the 400 Mermaid flowchart fixtures [MI §7] and Pele's 522 docs examples [PELE §6];
- the 50 / 500 / 5,000-node random DAGs [LE §2.3].

**Measure** [PELE §8]: failures, NaN and timeouts; crossings and total edge length; edges passing through a cluster they don't belong to (a new check — Pele's tests don't assert this [PELE §3]); time; determinism across two processes.

**Pass** (all proposed, except the crossing bound, which is [PELE §8]'s):

1. **Robust:** zero crashes, NaN, non-finite coordinates or timeouts on c500 / b / c and on every fixture, and Pele's own invariants hold (children inside parents, no sibling overlap, endpoints on borders) [PELE §3].
2. **Compound quality:** crossings on c500 / b / c at most about 1.2× elkjs's [PELE §8], and no edge through a foreign cluster.
3. **No regression where dagre works:** on fixtures where dugong succeeds, median crossings no higher than dugong's, and total edge length at most 1.15× dugong's. Pele's longest-path ranking can lengthen edges [PELE §3].
4. **Speed:** pele-rs within 2× of dugong at 50 and 500 nodes (dugong: 0.57 / 13 ms [LE §2.3]), and at 5,000 nodes it finishes or stops cleanly at the deadline.
5. **Deterministic:** identical geometry across runs and processes [PELE §2.5].
6. **Informational, not gating:** a side-by-side owner review of about 30 fixtures, and the §2 corpus target under Pele's responsive strategies against dugong with tier-1 adaptations.

**If Pele fails:** fall back to (D), a clean-room `merfolk-layered` that uses Pele only as a reference for its compound and port strategy. That is option (b) in [PELE §8]. The cost is losing the tuned interplay of Pele's post-passes [PELE §8]. If Pele passes but pele-rs diverges from it, port from the TypeScript and use pele-rs only as a cross-check.

**Effort:** about 1 week [PELE §8] (est.), after approval.

## 6. API sketch

This extends [ARCH §8.1] and follows [MTL §7.1]. **The `LayoutEngine` trait is unchanged.**

```rust
pub struct LayoutOptions {
    pub metrics: MetricOptions,            // spacing, padding, wrap width… from metric tokens [THEME §3.1]
    pub viewport: Option<ViewportHint>,    // None ⇒ behave as Parity
    pub policy: LayoutPolicy,
}

pub struct ViewportHint {
    pub width: f32,                        // logical pt available to the diagram
    pub height: Option<f32>,               // bounded height (full-screen viewer)
    pub font_scale: f32,                   // effective Dynamic Type / Android fontScale
    pub accessibility_text: bool,          // iOS isAccessibilitySize / Android fontScale ≥ ~1.5
    pub scroll: ScrollAxes,                // Vertical (feed) | Both (viewer) | None (thumbnail)
    pub text_comfort_pt: f32,              // default 13.0
    pub text_floor_pt: f32,                // default 11.0
    pub streaming: bool,                   // source still open ⇒ monotone policy
    pub previous: Option<LayoutHandle>,    // for stability
}

#[non_exhaustive]
pub enum LayoutPolicy {
    Parity,                                          // no adaptations; editors, export, conformance
    Adaptive { allow: Adaptations, lock_direction: bool }, // default for native views
    Mobile   { allow: Adaptations },                 // always apply the phone preset (open question §9)
    Linear,                                          // outline/list only
}

pub struct AdaptiveLayout<E: LayoutEngine> {
    base: E,
    phased: Option<Arc<dyn PhasedLayered>>,  // Some for merfolk-layered; None over dugong
}
impl<E: LayoutEngine> LayoutEngine for AdaptiveLayout<E> { /* ladder of §4.2 */ }

pub trait PhasedLayered: Send + Sync {         // implemented by merfolk-layered only
    fn rank(&self, g: &LayoutGraph, p: &RankParams, ctl: &Control) -> Result<Ranks, LayoutError>;  // e.g. width bound
    fn order(&self, g: &LayoutGraph, r: &Ranks, pins: Option<&Pins>, ctl: &Control) -> Result<Orders, LayoutError>;
    fn position(&self, g: &LayoutGraph, o: &Orders, dir: Direction, ctl: &Control) -> Result<Coords, LayoutError>;
    fn route(&self, g: &LayoutGraph, c: &Coords, style: RouteStyle, ctl: &Control) -> Result<PositionedLayout, LayoutError>;
}

#[non_exhaustive]
pub enum Adaptation {
    CompactSpacing { node_sep: f32, rank_sep: f32 },
    WrapLabels { width: f32 },
    FlipDirection { from: Direction, to: Direction },
    BoundWidth { columns: u32 },
    Orthogonal,
    FoldChains { rows: u32 },
    CollapseClusters { ids: Vec<ElementId> },
    FamilyChrome(ChromeKind),              // sticky header, pinned column, legend below
    Lod,
    Outline,
}

pub struct AdaptationReport {
    pub applied: Vec<Adaptation>,          // empty ⇒ the layout is the unadapted one
    pub unavailable: Adaptations,          // wanted but the engine has no phases for them
    pub fit_scale: f32,
    pub effective_text_pt: f32,
    pub needs_pan: Axes,
    pub reason: &'static str,
}
```

- **Where the report lives:** in the positioned layout, as an `ext.merfolk.adaptations` field of the `merfolk.layout` profile, and in the scene header. Both are additive fields under the minor-version rules [ARCH §4, MTL §7.1].
- **Cache keys:** the engine fingerprint of an `AdaptiveLayout` includes the policy, the allowed flags and a width bucket derived from the adaptation *outcome*, so small width changes still hit the cache [MTL §7.1, §4.2]. The scene cache key already has a width bucket [ARCH §3.5].
- **Engine selection** stays in the facade: `Default` (= `merfolk-layered`) or `Dagre` where built in, with the source's `layout:` as input. Family crates still receive `&dyn LayoutEngine` [ARCH §8.1].
- **"Show original"** re-runs the same engine with `Parity` and is drawn panned at readable zoom [MTL §6.2].

## 7. Effort and milestone mapping

All figures are estimates in engineer-weeks from the notes.

| Milestone [ARCH §13] | Layout work | Estimate |
|---|---|---|
| **M0** | Bake-off, after owner approval, with rebuilt c500 generators (§5). Pin the Pele sha and start the port of `layered.ts` + `compound.ts` behind the geometry differential harness. Add `ViewportHint`, `LayoutPolicy` and `AdaptationReport` types to `merfolk-layout`. Record the 12.2.0 `layout: dagre` (and default ELK) oracles. **Replaces** "dugong depend-vs-vendor evaluation" with "dugong as pinned, unmodified parity engine". **Exit:** ADR 0007 decided; bake-off result in its History. | Gate ~1 [PELE §8]; port begins |
| **M1** | Flowchart end to end on `merfolk-layered` + `AdaptiveLayout` tier 1 (§4.2), on iOS and Android. Port finished, integrated (`Control`, measurement batch, `ext.merfolk` fields, flowchart glue). **Exit** changes: the layout check becomes the §8 invariant suite plus the §2 corpus target, instead of the dagre structure check; 100-node layout < 5 ms on a mid-range phone stays [ARCH §13]. | Port 3–5 + integration 2–3 [PELE §5]; tier 1 4.5–5 core + ~1.5 per platform [MTL §7.2] |
| **M2** | Class, state and ER on `merfolk-layered` (compound-heavy, so they lean on the bake-off). Phases exposed; width-bounded layering. Sequence sticky header and transcript. | Bounded layering 2–3; sequence 2 [MTL §7.2]; phase refactor unestimated |
| **M3–M4** | Orthogonal routing as the adaptive default; collapsible subgraphs and class/ER compartments; streaming pins and settle; animated transitions. dugong parity engine for editor and export hosts, by M4 at the latest (proposed). | Orthogonal 3–4 (may be less, given Pele's tracks); collapse 2 + view; streaming 2–3; transitions 1 per platform [MTL §7.2] |
| **M5** | Gantt pinned column and timeline (with Tier-2 families); chain folding; minimap. | Gantt 2; folding 2–3; minimap 0.5–1 per platform [MTL §7.2] |

**Total to M1** (est.): about 9.5–13 engineer-weeks of core layout work (port 3–5, integration 2–3, tier 1 4.5–5) plus about 3 weeks of platform work, and the ~1-week gate. Some of tier 1 overlaps with Pele's existing turn-to-fit and tight variants [PELE §2.3], so the real figure may be lower.

## 8. Conformance impact

This refines [ARCH §9.2] and ADR 0006's engine pairing.

- **Parity mode on dugong** is compared against the 12.2.0 `layout: dagre` oracle with replayed sizes: ranks, order, edge topology and coordinates within ε [ADR 0006]. This is unchanged from ADR 0006, but it now applies only to the opt-in engine.
- **`merfolk-layered` at `Parity`** has no Mermaid oracle. It gets:
  - during the port: geometry diffs against Pele at the pinned sha;
  - after deliberate divergence: frozen merfolk goldens, reviewed on change;
  - a non-gating quality trend against the recorded 12.2.0 dagre and ELK layouts: crossings, total edge length, bends, area (proposed);
  - Pele-style invariant fuzzing: finite coordinates, children inside parents, no sibling overlap, endpoints on borders [PELE §3].
- **`Adaptive` mode is checked with invariants, not oracle diffs**, measured at W = 358 pt and at other phone widths:
  - **no dropped elements:** the scene's element ids equal the semantic model's nodes, edges, labels and clusters; the outline lists all of them;
  - **the "always holds" column of §4.2:** membership, precedence on non-back edges, model order among siblings;
  - **minimum text size:** ≥ 11 pt effective at the initial zoom whenever labels are drawn [MTL §1.2];
  - **no horizontal scroll** with `scroll: Vertical` for fixtures up to 30 nodes, or `needs_pan` is reported;
  - **determinism:** the same input, measurer and options give byte-identical positioned layouts across processes;
  - **bounded change on resize:** median node movement under 20% of the viewport width between adjacent width buckets, and no flip-flop between w and w × 1.15 [MTL §4.2, §7.3];
  - **honest reports:** any difference from the `Parity` run (direction, folding, collapse) appears in `applied`;
  - **corpus target:** the §2 figure, ≥ 90% of fixtures up to 30 nodes at 13 pt (proposed in [MTL §7.3]).
- **Parse and semantic conformance are unaffected** [ADR 0006].

## 9. Open questions for the owner

1. **Export default.** `parity` (the reader's screen is unknown) or "as shown" when the host passes the current width [MTL §6.2]?
2. **Per-diagram source override.** Accept `config: { merfolk: { layout: parity } }` in frontmatter? Whether mermaid.js tolerates unknown config keys without warnings is unverified [MTL §6.2].
3. **An always-mobile policy.** Should `Mobile` (apply the phone preset even when parity fits) exist beside `Adaptive` [MTL "Implications" §8]?
4. **Is a dugong parity engine needed at all early on?** This doc proposes "no later than M4". It could also wait for a host to ask, or be dropped if `merfolk-layered` at `Parity` is good enough for editors.
5. **Announce or coordinate the Pele port with kepano?** MIT needs no permission, and kepano pointed Rust users at existing ports [PELE §7]. A courtesy note, plus bug reports with repros upstream (the style he accepts best [PELE §7]), costs little.
6. **Approve the bake-off** (§5): running Pele, pele-rs, dugong and optionally elkjs in a sandbox.
7. **Default edge style for `merfolk-layered`.** Pele's S-curves divide users (#100) [PELE §3]; orthogonal with rounded corners is closer to v12 and recommended for phones [MTL §2.6]. Which ships first, given neo-lite [THEME §7]?

## 10. Reviewer notes

These are the writing subagent's flags against the coordinator's editorial calls. The calls are written up as given above.

1. **"No upstream tracking" drops fixes we may want.** Upstream landed 28 `Layout:` commits between 10-17 and 10-30 [PELE §7], and [PELE §5] budgets only 0.5–1 day/month to review them. A read-only watch for bug fixes, with no obligation to merge, would be cheap insurance while upstream moves this fast.
2. **Refactoring Pele into phases risks the thing we're buying.** [PELE §8] says Pele's value is the tuned interplay of `alignLabels`/`settle`/`snap`/`assignTracks` with Brandes–Köpf and 28+ rounds of fixes. Exposing phases and inserting Coffman–Graham ranking changes the inputs those passes were tuned on. Keep the Pele-equivalent path as a regression baseline for every phase change.
3. **The whole recommendation rests on an unrun gate.** Pele's compound design is sound on paper, but its quality on c500-type graphs is unverified [PELE §3], and the gate needs approval that hasn't been given. Until then, (E) and (D) should be treated as equally likely.
4. **M1 loses its only objective layout oracle.** Without dugong at M1, the "structure check ≥ 90%" exit criterion in [ARCH §13] no longer applies to the default engine. §7 replaces it with invariants and a corpus target. That is weaker evidence of "correct", and [ARCH §13] needs an edit.
5. **"Show original" is ambiguous.** Users will read it as "what Mermaid draws", but without dugong it shows `merfolk-layered` unadapted. The chip text should say "Show unadapted", or the host docs should say what it means.
6. **The readability numbers use classic metrics.** [MTL] used a 16 px font and 50 px spacing; neo-lite uses 14 pt and smaller padding [THEME §1, §7]. The thresholds and the corpus target should be re-measured with the default look before they become exit criteria.
7. **Size is uncertain.** The port's ~100–200 KB is a guess [PELE §5]. With dugong too, ~350–450 KB of layout would be a large share of `lite`'s 1.2 MB [ARCH §2]; measure in S1.
8. **The orthogonal-routing estimate may be high.** [MTL §7.2]'s 3–4 weeks assumes no router, but Pele already has orthogonal `tracks` for `curve: step` [PELE §2.1].
9. **The bake-off's crossing bound uses ELK as the yardstick.** Running elkjs is itself external code. The same numbers can come from the 12.2.0 ELK oracle recordings [ADR 0006], which also need approval to record.
10. **Licensing paperwork.** ADR 0002 should name Pele as a third-party-derived component, and the repo needs a `THIRD_PARTY_NOTICES` entry [PELE §5].
11. **Naming.** [MTL] says `merfolk-layered`, and [PELE] says `merfolk-layout-layered`. This doc uses `merfolk-layered` for the engine and leaves the crate name (suggested: `merfolk-layout-layered`, beside `merfolk-layout-dagre`) to the §10 workspace revision of [ARCH].

## 11. History

- 2026-11-01T19:25-08:00 — Coordinator review. Accepted reviewer note 1: "no upstream tracking" becomes a read-only upstream watch with manual cherry-picks. Note 10 (a THIRD_PARTY_NOTICES entry for Pele) will be done when the port lands. The other notes are left for the owner.

- 2026-11-01T19:20-08:00 — Proposed.
