# Mobile-tuned layout: what it should mean and how to build it

Date: 2026-11-01T19:13-08:00
Author: merfolk research notes
Scope: what a layout engine "tuned for phones" should do for Mermaid diagrams, which algorithms and interaction techniques get there, how to stay "the same diagram", and a concrete proposal for merfolk's `LayoutEngine` (architecture §8). Pele, which another worker is researching, comes up only in passing.

## TL;DR

- **Most Mermaid diagrams cannot be read at fit-to-width on a phone.** The content column is about 358 pt on a 390 pt phone. At Mermaid's 16 px font, anything wider than about **440 px** natively drops below a comfortable 13 pt, and anything wider than about **520 px** drops below Apple's 11 pt minimum (my arithmetic, §1).
  - An 8-node LR chain is about 1,430 px wide and renders at about **4 pt**.
  - A 6-participant sequence diagram (about 1,250 px) renders at about **4.6 pt**.
  - At Mermaid's defaults, only **2-participant** sequence diagrams are comfortably readable at fit-to-width.
  - Gantt fits its width, but crushes a 90-day plan into about **208 px, roughly 2.3 pt per day**.
- **Define "mobile-tuned" by measurable targets, not by style.** For typical diagrams:
  - text is at least 13 pt at the initial zoom, and never below 11 pt;
  - the page scrolls on one axis only (vertical) when the diagram is inline in a feed;
  - tappable elements are at least 44 pt (Apple) or 48 dp (Material);
  - Dynamic Type works up to accessibility sizes without truncation;
  - nothing is lost, so anything hidden can still be reached;
  - widths and streamed sources produce small, explainable changes.
- **The cheapest wins are changes to the engine's input.** They work with a dagre-compatible core unchanged:
  - compact the spacing (50 to about 24–32 pt);
  - wrap labels to a width derived from the viewport;
  - switch direction (LR↔TB, or pick whichever orientation fits).
  Together these fix most chain-shaped and fan-out flowcharts. Pele already switches LR to vertical below 640 px.
- **Bounding the width needs access to the layering phase.** Coffman–Graham is optimal for W = 2 and within (2 − 2/W)·OPT otherwise, ignoring dummies. MinWidth and Promote are polynomial heuristics. Min-width layering is NP-hard once dummy nodes count.
- **Folding long chains.** ELK's wrapping (Rüegg & von Hanxleden 2018) and the *Chunky Chains* preprint (2026) are the best references for folding long chains into a scrollable column. Use **typewriter** wrapping, where every row keeps the declared direction. **Boustrophedon** (snake) shortens the wrap edges but reverses every other row.
- **Some families need view-level answers, not layout.** Layout alone cannot fix sequence, gantt or very large graphs:
  - sequence: sticky participant headers;
  - gantt: a pinned task column with a horizontally scrolling time axis;
  - semantic-zoom LOD, collapsible subgraphs and a transient minimap;
  - a first-class **outline/list mode** that shares the accessibility tree.
  Asana, ClickUp and monday.com drop Gantt on mobile entirely, so a good mobile Gantt is a gap in the market.
- **Stability.** Flip direction by **transposing the same ranks and orders**, which keeps crossings and the mental map, and re-running only coordinate assignment and routing. Use hysteresis on breakpoints, animate by stable id with simple staging, and use a monotone policy while a source streams in. User studies find mental-map preservation helps comfort more than accuracy (Archambault & Purchase), so the goal is less churn, not perfection.
- **Fidelity: an `adaptive` policy that changes only what it must.** Keep the parity layout whenever it passes the readability test at the current width, and escalate through a ladder of named adaptations otherwise. Report every adaptation so hosts can show "Adapted for width · Show original". Keep `parity` for editors and side-by-side previews. Invariants define "same diagram": nodes, edges, labels, styles, containment, precedence and model order.
- **Proposal.** Add a `ViewportHint` and a `LayoutPolicy` to `LayoutOptions`, and implement `AdaptiveLayout` as a decorator over any `LayoutEngine`.
  - The input-level adaptations (P0, about 4–5 engineer-weeks, est.) work over dugong.
  - Width-bounded layering, orthogonal routing and chain folding (P1/P2) need a phased engine. That argues for a clean-room `merfolk-layered` engine, with dugong kept only as the `layout: dagre` parity engine.

---

## 1. The problem, quantified

### 1.1 Viewports

| Device class | Logical width | Content width after 16 pt gutters (est.) |
|---|---|---|
| iPhone SE / mini | 375 pt | 343 pt |
| iPhone 15/16/17 | 393 pt | ~361 pt |
| iPhone Pro Max | 430–440 pt | ~400 pt |
| Typical Android | 360–412 dp | 328–380 dp |
| iPad Slide Over / narrow split | ~320 pt | ~288 pt |
| Foldable inner screen, unfolded | ~600–700 dp (unverified) | ~570–670 dp |
| Chat bubble or markdown column in ChatGPT/Claude mobile | ≈ content width (est.) | ~330–360 pt |

Android's window size classes put **compact width below 600 dp**, medium at 600–840 dp and expanded at 840 dp or more. These are the natural breakpoint vocabulary on Android ([window size classes](https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes)). Every phone in portrait is compact. The examples below use **W = 358 pt**.

### 1.2 How small text can get

**Platform guidance:**
- **Apple HIG:** the default body size is 17 pt and the **minimum is 11 pt** on iOS and iPadOS. Controls should be 44×44 pt by default, with **28×28 pt as an absolute minimum**. These figures are from mirrors of the HIG accessibility tables, because the live HIG pages render client-side and could not be fetched ([mirror](https://unpkg.com/apple-hig-mcp@1.1.3/content/accessibility.md); verify against [HIG Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility)).
- **Material/Android:** touch targets of at least **48×48 dp** (about 9 mm), with at least 8 dp between them ([Android accessibility help](https://support.google.com/accessibility/android/answer/7101858)). Compose enforces this through `minimumInteractiveComponentSize()`.
- **WCAG 2.2:** SC 2.5.8 (AA) sets a 24×24 CSS px floor. SC 2.5.5 (AAA) asks for 44×44.

**Vision science:**
- Reading speed stays at its maximum down to a **critical print size of about 0.2° x-height**. The fluent range runs from about 0.2° to 2° ([Legge & Bigelow 2011](https://legge.dl8.umn.edu/sites/legge.psych.umn.edu/files/2020-08/Legge%20Bigelow%202011%20Does%20size%20matter%20for%20reading%3F%20A%20review%20of%20findings%20from%20vision%20science%20and%20typography.pdf)).
- Smartphone users hold the phone at a mean of **32.2 cm when browsing the web** and 36.2 cm for text messages ([Bababekova et al. 2011](https://pubmed.ncbi.nlm.nih.gov/21499163/)).

**What that means in points** (my derivation, uncertain):
- On 3× iPhones, 1 pt is about 0.165 mm (460 ppi / 3).
- An SF-like x-height is about 0.52 em.
- At 32 cm, 0.2° is an x-height of about 1.12 mm, which needs an em of about 2.15 mm, or **about 13 pt**.
- Apple's 11 pt minimum is about 0.17°: just below the critical size, so slower but readable.
- The acuity limit is about a third of the critical size, roughly **4–5 pt**.
- So: **13 pt is "comfortable" and 11 pt is the "floor".**

| Threshold | Effective text size | Use |
|---|---|---|
| Comfortable | ≥ 13 pt | Target at the initial zoom for inline diagrams |
| Floor | ≥ 11 pt (HIG minimum) | Never render primary labels below this without the user zooming out |
| Hide (LOD) | < ~7 pt | Draw shapes only and hide the label (semantic zoom, §3.2) |

### 1.3 Zoom-to-fit vs readable text

- **Mermaid's default:** `useMaxWidth: true` makes the SVG 100% wide and scales it to the container ([base config](https://mermaid.js.org/config/schema-docs/config-defs-base-diagram-config.html)). Native size and readability are then linked by `s = W / w_diagram`, and the effective text size is `s · F`. F is 16 px for flowchart and sequence messages, 14 px for actors, and 11 px for gantt ([flowchart](https://mermaid.js.org/config/schema-docs/config-defs-flowchart-diagram-config.html), [sequence](https://mermaid.js.org/config/schema-docs/config-defs-sequence-diagram-config.html), [gantt](https://mermaid.js.org/config/schema-docs/config-defs-gantt-diagram-config.html)).
- **What that allows:** the widest diagram readable without panning is `W · F / f_min`. For flowchart (F = 16) at W = 358, that is **441 px for comfortable text and 521 px for the floor**.
- **The trade-off:**
  - **Fit-to-width** shows the whole structure but makes text unreadable and tap targets tiny. Mermaid issue [#1134](https://github.com/mermaid-js/mermaid/issues/1134) (2019) reports exactly this: `useMaxWidth` in a 500 px container gave illegible fonts.
  - **Readable zoom** (s = 1) needs **two-axis panning**. Inside a vertically scrolling feed or chat, horizontal panning fights page scroll and the iOS back-swipe. typelets had to disable the parent ScrollView ([PA §5]).
  - Neither is acceptable for content that people *read*.
  - This is why "re-layout to the width" (Pele, Obsidian 1.15) is the actual differentiator, not better zooming. Mermaid has said since [#51](https://github.com/mermaid-js/mermaid/issues/51) (2014) that it is the host page's job.

### 1.4 Worked examples at Mermaid defaults

My arithmetic uses Mermaid 12.2 schema defaults:
- **Flowchart:** nodeSpacing 50, rankSpacing 50, padding 15, diagramPadding 20, and `wrappingWidth` **120** in the current `config.schema.yaml`. Some older docs pages say 200.
- **Sequence:** actor width 150, actorMargin 50, diagramMarginX 50, `mirrorActors` true.
- **Gantt:** leftPadding 75, rightPadding 75, barHeight 20, barGap 4.
- I assume flowchart nodes average 130 × 54 px.

| Diagram | Native size (px) | Fit scale at 358 pt | Effective text | Node height at fit | Verdict |
|---|---|---|---|---|---|
| `flowchart LR`, 8-node chain | ~1,430 × 94 | 0.25 | **4.0 pt** | 13.5 pt (tap target fails) | Unreadable; a 23 pt-tall strip |
| Same graph as `TB` | ~170 × 822 | 1.0 | 16 pt | 54 pt | Fine: about one screen of vertical scroll |
| `flowchart TB`, 5-way fan-out | ~890 wide | 0.40 | 6.4 pt | 22 pt | Unreadable. Flipping helps (the fan-out becomes vertical), and so does width-bounded layering (§2.1) |
| Sequence, 2 participants | ~450 | 0.80 | 12.7 / 11.1 pt (msg/actor) | — | Borderline |
| Sequence, 4 participants | ~850 | 0.42 | 6.7 / 5.9 pt | — | Unreadable |
| Sequence, 6 participants | ~1,250 | 0.29 | 4.6 / 4.0 pt | — | Unreadable. Mermaid users report readability breaks past 5–6 participants even on desktop ([disc. #7761](https://github.com/orgs/mermaid-js/discussions/7761)) |
| Gantt, 20 tasks over 90 days | 358 × ~580 (renders at container width) | 1.0 | 11 pt (already at the floor) | Bars 20 px tall; a 2-day task is ~4.6 pt wide | Time axis crushed to ~208 pt (2.3 pt/day). `%Y-%m-%d` ticks (~60 px each) leave room for ≈3 labels ([#1256](https://github.com/mermaid-js/mermaid/issues/1256), [#3794](https://github.com/mermaid-js/mermaid/issues/3794)) |

**Takeaways:**
- Height is cheap on a phone and width is expensive. Mobile-tuned layout is mostly about **converting width into height**.
- Panning should be the fallback, not the default.

### 1.5 Dynamic Type and font scale

- **iOS Body text style:** 14 (xS) → **17 (Large, default)** → 23 (xxxL) → 28/33/40/47/**53 pt** (AX1–AX5). Caption 2 goes from 11 to 40 pt. These values are from Apple's Dynamic Type table as I remember it; the live page could not be fetched, so verify them.
- **Android 14+:** font scaling goes up to 200% and is **nonlinear**: large text grows less than small text ([Android 14 features](https://developer.android.com/about/versions/14/features)). Sizes must go through `TypedValue.applyDimension` / `FontScaleConverter` [RTV].
- **What this does to layout** (est.):
  - At xxxL (×1.35), a 130 px TB node becomes about 175 pt. It still fits.
  - At AX3 (×2.35) and above, most two-word labels wrap, and nodes are 250–300 pt wide. **Only one column fits in portrait.** Any fan-out needs panning, so a 2D layout no longer wins.
  - So the policy should treat `isAccessibilitySize` (iOS) or fontScale ≥ ~1.5 (Android) as a signal. Prefer width bound W = 1, which effectively linearises the layout, or offer outline mode (§3.4).
  - This mirrors Apple's own advice to switch horizontal stacks to vertical at accessibility sizes (`DynamicTypeSize.isAccessibilitySize`, `AnyLayout`/`ViewThatFits`).
  - Do not cap the font scale silently [RTV §4].

---

## 2. Layout techniques for constrained width and aspect ratio

"Intent" below means what the source states explicitly: direction (`LR`/`TB`), subgraph membership and per-subgraph `direction`, edge order (model order), and styles.

### 2.1 Width-bounded layering

| Method | Cost | Guarantee | Notes |
|---|---|---|---|
| **Coffman–Graham** (1972) | O(n²) as stated. Near-linear given the transitive reduction, which dominates: O(n·e) with bitsets, trivial at ≤ 500 nodes | Optimal for W = 2. At most (2 − 2/W)·OPT layers, and tight (Lam & Sethi 1977) | **Counts only real nodes, not dummies.** Long edges can still widen the drawing. In ELK as `COFFMAN_GRAHAM` + `layerBound` ([ELK layered](https://eclipse.dev/elk/reference/algorithms/org-eclipse-elk-layered.html)) |
| **Min-width layering with dummies** | NP-complete (Branke, Leppert, Middendorf, Eades, IPL 2002) | — | So every practical method is a heuristic or an ILP |
| **MinWidth / StretchWidth** (Tarassov, Nikolov, Branke WEA 2004; JEA 2005) | Polynomial (exact bound unverified) | None | MinWidth counts dummies. Kiel notes StretchWidth is disappointing next to MinWidth. ELK `MIN_WIDTH` has `upperBoundOnWidth` default 4 (experimental) |
| **Promote Layering** (Nikolov & Tarassov, DAM 2006) | Polynomial post-pass | Fewer dummies | Recommended after MinWidth. Kiel re-evaluation (Rüegg et al. 2017) confirms the gains for prescribed drawing areas |
| **ILP / branch-and-cut** (Healy & Nikolov GD 2001/2002); **generalised layering** (Rüegg et al. JGAA 2017; Jabrayilov et al. GD 2016) | Exponential worst case (NP-hard) | Optimal, for the stated objective | Too slow on device. Weights don't map cleanly to a target aspect ratio, which is what motivated wrapping (§2.2) |
| **Prescribed-width coordinate assignment** (Jünger, Mutzel, Spisla GD 2018) | Polynomial (min-cost flow) | Fits a given width | Complements layering. Brandes–Köpf + compaction is the cheap alternative |

- **For merfolk:**
  - Derive the column budget from the viewport: `W_nodes = floor((W − 2·pad + nodesep) / (median_node_w + nodesep))`. That is about 2 at 358 pt with compact spacing.
  - Then run Coffman–Graham, or MinWidth + Promote if dummies matter.
- **Intent:**
  - It **keeps direction, precedence and membership**.
  - It changes which rank a node sits on, so siblings get staggered and edges get longer.
  - Moderate deviation.
- **Engine access:** it needs control of the ranking phase. dagre's `ranker` option (network-simplex / tight-tree / longest-path) is already pluggable in principle, so a dugong *fork* could add a `coffman-graham` ranker.

### 2.2 Folding long chains: wrapping, typewriter vs boustrophedon

- **ELK wrapping** (Rüegg & von Hanxleden, DIAGRAMS 2018; [Kiel report 1803](https://rtsys.informatik.uni-kiel.de/~biblio/downloads/papers/report-1803.pdf)):
  - It splits the layer sequence at "cuts" into chunks placed side by side. Edges "wrap around from the end of one chunk to the start of the other" ([option](https://eclipse.dev/elk/reference/options/org-eclipse-elk-layered-wrapping-strategy.html)).
  - **ARD** picks the number of chunks `z = round(√(a·h/w))` in O(|L|). **MSD** balances cumulative layer extents and also tries z ± 1.
  - **SINGLE_EDGE** allows cuts only where exactly one edge spans the gap. **MULTI_EDGE** adds edge-aware cut improvement, O(|C|·|L|).
  - Results: more than 4× larger scale on control-flow graphs and more than 2× on North graphs at aspect 4.0. There was **no gain below aspect 1.0**, and it sometimes made things worse when the plain layering already fitted.
  - Options: `elk.aspectRatio` default 1.6; `wrapping.cutting.strategy` default MSD; `validify.strategy` default GREEDY, although the paper found LOOKBACK better.
- **Typewriter vs boustrophedon:**
  - ELK's wrapping is *typewriter*: every chunk runs in the declared direction, and wrap edges run back across the gutter. For `LR` on a phone, the chunks become **stacked rows** that each read left to right. That **keeps the declared reading direction**. That it maps this way for direction RIGHT is my reading of the semantics; verify against ELK's output.
  - *Boustrophedon* reverses every other row. Examples are AntV G6 `snake` ([docs](https://g6.antv.antgroup.com/en/manual/layout/snake)) and GoJS SerpentineLayout. It keeps wrap edges short, but **breaks LR intent on alternate rows** and makes arrows harder to follow.
  - **Recommendation:** typewriter only, with clear "continues" connectors in the gutter.
- **Chunky Chains** (Hegemann, Jilg, Sieper, Wolf, [arXiv 2607.06029](https://arxiv.org/html/2607.06029), 2026, preprint):
  - The first academic treatment aimed explicitly at **small screens with vertical scrolling**. It stacks "buckets" of capacity c, which comes from screen and label width, and minimises edges that skip buckets.
  - Hardness: NP-hard, with no constant-factor approximation unless P = NP.
  - It is **O(n·c²) for a fixed vertex order**, so a practical recipe is a good order followed by an optimal partition. Most Rome graphs need no long edges at c = 8.
  - This is a strong candidate for "fold a TB graph that is still too wide", or for a general "vertical feed" layout. Treat it as research-grade.
- **Where folding fits:** it only matters when the user's direction is **kept**, i.e. `LR` locked (§6). Otherwise switching direction (§2.3) is simpler and better.
- **Engine access:** it needs a post-layering, pre-ordering hook (ELK inserts dummies, then re-layers after crossing minimisation). That means a phased engine.

### 2.3 Automatic direction switching (LR → TB when narrow)

- **Prior art:** Pele does this: "Below 640 pixels, supported diagrams may switch to a vertical layout", via `autoDirection` and `directionBreakpoint` = 640 ([Pele API](https://pele.run/api)). Mermaid issue #51 asked for it in 2014.
- **Cost:**
  - A naive version runs a second full layout.
  - **A better version** reuses phases 1–3 (cycle breaking, layering, ordering) and transposes. A layered drawing's ranks and in-layer orders don't depend on direction, so LR → TB keeps **the same crossing count and the same relative order**. Only phase 4 (coordinates, because node aspect differs) and phase 5 (routing) are re-run.
  - This is also the most mental-map-friendly switch (§4).
  - With dugong as a black box, the second run is about 1 ms at 50 nodes [LE §2.3].
- **Choosing direction:** decide by fit, not only by breakpoint. Compute `s_fit` for both orientations (TB height is "free" when only vertical scrolling is allowed) and pick the better one, with a penalty for deviating.
  - Generalise to **TB → LR** for wide-and-shallow TB graphs, such as a 1-to-many fan-out with 2 ranks: in LR the fan-out stacks vertically.
  - This matches constraint-based breakpoints (Schöttler et al., [arXiv 2409.01339](https://arxiv.org/abs/2409.01339)): switch when a legibility constraint fails, not at a fixed pixel width.
- **Intent:**
  - It **changes declared direction**, which users can see. It keeps topology, precedence and order.
  - Map BT ↔ RL consistently: LR becomes TB, RL becomes BT.
  - Per-subgraph `direction` statements rotate with their parent, so their relative orientation is kept.

### 2.4 Label wrapping to a target width

- **Mermaid defaults:** labels wrap at `wrappingWidth` 120 (flowchart), and markdown strings auto-wrap (`markdownAutoWrap` true). Sequence `wrap` is false by default.
- **Adaptive wrap width:** derive it from the column budget: `wrap_w = (W − 2·pad − (W_nodes − 1)·nodesep) / W_nodes − 2·node_padding`. Clamp it to about 8–30 em.
- **Line breaking:** use **balanced** breaking (minimise the raggedness of the last line, as CSS `text-wrap: balance` does) to avoid one-word last lines and tall, thin nodes. That is O(words²) per label, trivial.
- **Measurement:** with merfolk's two-phase protocol, the wrap width becomes `max_width` in the measurement request. Changing it is one extra measurement round, already supported (§7.1).
- **Prior work:** Kiel's label-management work (Schulze, Lasch, von Hanxleden, VL/HCC 2016) argues for wrapping or shortening labels *before* layout. I found no literature on choosing the optimal wrap width.
- **Intent:** preserved. Explicit `<br/>` line breaks are kept, and the source's text is never truncated (no ellipsis without a reachable full label).

### 2.5 Compacting

- **Spacing presets:** a phone preset of nodesep and ranksep about 24–32 pt, node padding about 10 pt and diagram padding about 8 pt.
  - Keep **at least 8 pt between tappable elements** (Material's 8 dp separation) and edge hit tolerance at about 22 pt [RTV].
  - Cost: none (options only). Intent: preserved.
- **Post-layout compaction:** Brandes–Köpf already compacts horizontally (O(V+E)). Scanline 1D compaction of orthogonal drawings (ELK `compaction`) is O(n log n).
- **Edge label dummies:** dagre doubles `minlen` and halves `ranksep` for edge labels [LE §3]. On a phone, place short edge labels as chips on the segment instead of reserving a whole rank. This saves about 25–50% of height in labelled TB flowcharts (est.).

### 2.6 Orthogonal vs spline routing on small screens

- **Evidence:**
  - Crossings dominate readability (Purchase GD 1997).
  - Response time improves as crossing angles approach 90° (Huang, Hong, Eades 2008; JVLC 2014), which favours orthogonal routing.
  - Xu et al. (TVCG 2012) found curved edges did not beat straight ones (summary from the abstract; unverified).
  - No study compares orthogonal and spline routing in layered drawings directly (gap).
- **On phones:**
  - Orthogonal routes with rounded corners stay legible when scaled down.
  - They pack into tight channels and make hit-test polylines simple.
  - **Mermaid 12's ELK default already renders orthogonal routes with rounded corners** [LE §3], so orthogonal is *closer* to current Mermaid than dagre's `basis` curves.
- **Cost:** orthogonal routing in layer gaps with hyperedge ordering (Sander 2004) is about O(E log E) per gap. Obstacle-avoiding routers grow superlinearly.
- **Recommendation:** make orthogonal the adaptive default. Splines remain a theme/`curve` choice.

### 2.7 Responsive and adaptive visualization research

- **Hoffswell, Li & Liu** (CHI 2020): 231 responsive news visualizations. Adaptations are resize, reposition, add, modify and remove. Practitioners design desktop-first, then adapt.
- **Kim, Moritz & Hullman** (EuroVis 2021): 76 patterns. The core trade-off is **information density vs. preserving the message**.
- **Schöttler et al.:** constraint-based breakpoints, with node-link examples. This is the model for merfolk's ladder (§7.3).
- **MobileVisFixer** (TVCG 2021): RL repair for charts, not graphs.
- **Horak et al.:** multivariate networks on phones. Use a viewport-bounded node-link view plus separate attribute and filter views.
- **Gap:** I found no "responsive Sugiyama" paper beyond ELK wrapping and Chunky Chains. **This is open territory.** A short write-up of merfolk's ladder with corpus metrics could be a GD/VIS poster.

---

## 3. Interaction-based techniques

These live mostly in the **view layer**. The scene carries the metadata for them.

### 3.1 Collapsible subgraphs and progressive disclosure

- **What it is:** collapse a subgraph into a single node that shows a badge (child count), and aggregate edges between collapsed groups.
- **Layout cost:** a graph rewrite plus a re-layout per toggle. That is milliseconds, and it works over any engine. It can be precomputed for the top-level clusters.
- **Defaults:** collapse automatically only when no adaptation in §2 reaches the floor. Otherwise collapse only on user action.
- **Class and ER diagrams:** collapse attribute and method compartments to the class name, with tap to expand. This is the biggest width win for class and ER, whose nodes are wide tables.
- **D2's layers, scenarios and steps** are an *authored* form of progressive disclosure ([composition](https://d2lang.com/tour/composition/)). Mermaid has no equivalent, so merfolk's disclosure is automatic.
- **Lesson from the NYT** ("fewer interactives", Malofiej 2016): readers miss content hidden behind interaction. Hidden content needs strong visual cues (badge plus chevron) and must stay in the outline.

### 3.2 Focus+context, fisheye and semantic zoom

- **Fisheye:**
  - Furnas's degree-of-interest model is O(n) per focus change. Sarkar & Brown's graphical fisheye (CHI 1992) distorts geometry.
  - Gutwin & Fedak (GI 2004) found fisheye fastest for navigation on small screens and panning slowest.
  - **Distortion conflicts with fidelity**, so offer it only as an optional long-press **magnifier loupe**, not as the default.
- **Semantic zoom / LOD** (Wiens et al. 2017; ZMLT, De Luca et al. 2019): when the effective size of a label falls below about 7 pt, draw the shape only.
  - Hide in this order: edge labels, then node labels, then markers.
  - **ZMLT's lesson:** keep elements persistent across zoom levels, and avoid meta-nodes that users can't read.
  - Cost: per-element `min_scale` thresholds computed in the core (O(n)), and the view culls them per frame.
- **Initial zoom policy:**
  - When the adapted layout reaches comfortable text, show it at s = 1.
  - Otherwise show it at fit-to-width with LOD, plus an affordance ("tap to explore") that opens a full-screen viewer at readable zoom.
  - **Never** auto-scale below the floor with labels drawn. Unreadable text is worse than no text.

### 3.3 Overview minimap

- **Trade-off:** overview+detail is well understood (Cockburn, Karlson & Bederson, CSUR 2008), but a permanent minimap costs scarce phone space.
- **Recommendation:** a **transient** corner minimap that appears while panning a diagram larger than the viewport and fades about 1 s after the gesture ends, like Maps' scale indicator. Only in the full-screen viewer.
- **Cost:** draw the scene's cached thumbnail plus the viewport rectangle. That is O(1) per frame once rasterised.

### 3.4 A linearized outline/list mode

- **What it is:** a visible "List" mode that shares the accessibility tree the core already produces (`accessibility_tree()`, rank order, outline text [arch §3.5]). Each family has its own natural shape:
  - **Flowchart/state:** nodes in rank order, each followed by its outgoing edges (`→ B "yes"`). Decision nodes become branches, back-edges become "↩ back to A", and subgraphs become nested sections.
  - **Sequence:** a **transcript**, with one row per message (`A → B: text`), participant chips, notes inline, and `loop`/`alt` blocks as indented sections. This is close to the chat UI people already read on phones.
  - **Gantt:** grouped by section, with start–end dates and a mini bar.
  - **Mindmap/tree:** an indented tree.
- **Precedent:**
  - Datawrapper's table "mobile fallback" to cards ([docs](https://www.datawrapper.de/academy/how-to-control-column-widths-in-tables)).
  - Data Navigator (Elavsky, Nadolskis, Moritz, IEEE VIS 2023, [arXiv 2308.08475](https://arxiv.org/pdf/2308.08475)): navigable structures (lists, trees, graphs) over visualizations for screen readers.
- **Cost:** O(n + e) in the core. Each platform renders it as a native list, inheriting Dynamic Type and VoiceOver/TalkBack.
- **When it is the default:** at accessibility font sizes when no 2D layout reaches the floor (§1.5), and in `Linear` policy.

### 3.5 Per-family adaptations

**Sequence:**
- **Measured actor widths:** use the label width plus padding instead of the fixed 150 px. Use a smaller actorMargin, and wrap message labels so each column gap is at most about 0.4·W. Adaptive arithmetic: about 110 pt per participant, so **about 3 participants fit at s = 1 and about 4 at the comfort threshold**.
- **Sticky participant header:** the header band is pinned at the top while the lifelines scroll vertically. Drop `mirrorActors`, the bottom header row, on mobile; the sticky header replaces it.
- **More than ~4 participants:** horizontal pan, with the header moving in sync horizontally and pinned vertically. Alternatively, a **focus-lifeline** view (tap a participant to fade unrelated messages), or transcript mode.
- **Precedent:** Mermaid discussion #7761 proposes multi-row stacked participant headers. That is another option, at a fidelity cost.

**Gantt:**
- Use a **pinned task-name column** (about 120 pt, wrapped names) with a horizontally scrolling timeline at a readable pt/day. At 12 pt/day a 1-day task is 12 pt and a 4-day task is 48 pt (tappable); 90 days is about 1,080 pt.
- Add a **sticky time axis** with tick formats adapted to the scale ("Nov 3", "W45", "Nov"), and sticky section headers.
- The pattern is like spreadsheets' frozen panes. I found no product doc for a pinned-column gantt on mobile; Asana, ClickUp and monday.com simply **don't offer Gantt on mobile** and substitute list or calendar views ([Asana](https://forum.asana.com/t/can-you-view-timeline-on-the-mobile-application/60774), [ClickUp](https://help.clickup.com/hc/en-us/articles/6311486610583-Mobile-app-2-0-overview), [monday](https://community.monday.com/t/using-gantt-charts-on-mobile-phone/123308)).

**Other families:**

| Family | Mobile adaptation | Notes |
|---|---|---|
| Timeline / journey | Rotate to a vertical timeline | The standard responsive pattern |
| gitGraph | Use `TB` orientation, which Mermaid supports | The same idea as direction switching |
| Pie | Put the legend below the pie, not beside it | Datawrapper's mobile pattern; Mermaid PR [#4288](https://github.com/mermaid-js/mermaid/pull/4288) fixed legend clipping on narrow screens |
| xychart | Many-category bar charts switch to horizontal orientation | Long category labels become row labels |
| Mindmap / tree | Use a vertical tidy tree, or an indented tree | Indented trees are close to outline mode |
| Class / ER | Collapsible compartments (§3.1), plus width-bounded layering | Their nodes are wide tables |

---

## 4. Stability: width changes, streaming, transitions

### 4.1 Evidence

- **Misue, Eades, Lai, Sugiyama** (JVLC 1995) define mental-map preservation: keep orthogonal ordering, proximity and topology. Transposing LR ↔ TB keeps all three, up to a rotation.
- **North's DynaDAG** (GD 1995) and Diehl, Görg & Kerren's Foresighted Layout (an offline supergraph): stability needs a different objective (penalise movement), not just seeding.
- **Archambault, Purchase, Pinaud** (TVCG 2011) and Archambault & Purchase (PacificVis 2012): mental-map preservation had **little effect on errors or time**, but participants found stable subgraphs easier to remember. So stability is about comfort and orientation, and its cost in layout quality should be small.
- **Heer & Robertson** (InfoVis 2007): animated transitions help object tracking. Simple staging helps; heavy multi-stage staging hurts. Separate viewport changes from position changes.
- **Domrös & von Hanxleden** (DIAGRAMS 2024, [arXiv 2406.11393](https://arxiv.org/abs/2406.11393)): model order as a tie-breaker or constraint in every Sugiyama phase. This is merfolk's existing plan [arch §8.4].

### 4.2 Width changes: rotation, split view, foldables

1. **Width buckets with hysteresis.** These are already in the cache key [arch §3.5]. Choose buckets by the *adaptation outcome*, not by raw pixels. Switch LR → TB when the fit test fails at width w. Switch back only when it passes at w·1.15 or more. This stops flip-flopping during resize animations and split-view drags.
2. **Direction flips reuse ranks and orders** (§2.3). Only coordinates and routes change.
3. **Animate by stable id** (ids are deterministic [arch §4]):
   - stage 1: re-fit the viewport;
   - stage 2: move nodes and morph edges;
   - each stage takes about 250–400 ms on phones (est.; Heer & Robertson used about 1 s per stage on desktop).
   - With Reduce Motion, crossfade instead.
4. **Anchor the user's focus.** In a full-screen viewer, keep the element nearest the viewport centre (or the focused a11y element) at the same screen position across the change. Foldables double the width in one step, and losing your place is the worst outcome.
5. **Layout runs off the main thread with cancellation** [arch §8.5]. Keep the old scene until the new one is ready, then animate.

### 4.3 Streaming, token by token, in chat

- **The plan of record** is to keep the last good render until the fence closes [arch §8.4]. A mobile-tuned engine can do better in lenient mode.
- **Re-layout at statement boundaries only**, debounced about 100–200 ms (est.).
- **Use a monotone policy during a stream.** Once a diagram has switched to TB, or folded, or collapsed, don't undo it until the fence closes. Direction flapping mid-stream is the worst kind of churn. Diagrams grow, so the decision almost never reverses anyway.
- **Use append-friendly ordering.** Model-order layering (cf. ELK `BF_MODEL_ORDER`) and model-order crossing minimisation put new nodes at the bottom or right of existing ones.
  - Optionally pin previous nodes' rank and order as soft constraints, in the style of ELK `INTERACTIVE` / `semiInteractive`.
  - Penalise movement of existing nodes, DynaDAG-style.
- **Settle once.** When the fence closes, run an unconstrained layout and animate to it once. This mirrors foresighted layout in spirit: quality at the end, stability during the stream.
- **Sequence and gantt are naturally append-stable.** New messages and tasks go at the bottom. Only column widths can change; let them grow and never shrink during a stream.

---

## 5. Prior art in products

| Product | What it does on phones | Re-layout? |
|---|---|---|
| **Pele / Obsidian 1.15** | `mount()` re-renders on width change. It "may wrap labels, reduce spacing, or rearrange"; switches to vertical below 640 px (`autoDirection`, `directionBreakpoint`); auto zoom when shrunk; `maxScale` 3 ([API](https://pele.run/api)). Obsidian: "Diagrams are now responsive to the width of a note, and can be zoomed and panned when they are scaled down" ([1.15](https://obsidian.md/changelog/2026-10-22-desktop-v1.15.0/)) | **Yes**, the only one |
| **D2 / TALA** | `--scale` defaults to fit-to-screen. Dark mode is the only viewer-adaptive feature. TALA has no aspect-ratio control, is seed-based (`--tala-seeds`), and "favors scaling vertically" ([issue](https://www.github.com/terrastruct/TALA/issues/24)). Layers, scenarios and steps give authored disclosure | No |
| **Apple Freeform** | Infinite canvas, connectors, pinch/pan. No auto-layout. The iPhone is "a little too cramped" | No |
| **Miro / Whimsical / Lucid / draw.io / Excalidraw / tldraw** | Canvas pan/zoom, often view-only on phones (Miro opens boards view-only; Whimsical is view and comment only on phones). Excalidraw's 2025 "new mobile layout" changes the UI chrome only ([PR #9996](https://github.com/excalidraw/excalidraw/pull/9996)) | No |
| **Notion** | Mermaid preview limited to the code-block width (mobile behaviour unverified) | No |
| **Joplin / Bear / older Obsidian** | Shrink to fit or crop; users ask for zoom and full-screen ([Joplin](https://discourse.joplinapp.org/t/big-mermaid-diagrams-on-small-screens-zoom-needed/26026), [Obsidian forum](https://forum.obsidian.md/t/feature-optimizing-larger-blocks-for-mobile/54376)) | No |
| **GitHub Mobile** | Raw code. Still "only work on web ui" as of 2026-10 ([#210630](https://github.com/orgs/community/discussions/210630)). The web's pan/zoom controls "get in the way… especially on mobile" ([#178929](https://github.com/orgs/community/discussions/178929)) | No |
| **ChatGPT mobile** | Preview of Mermaid code blocks with full-screen view (2026); actions "vary by device" ([forum](https://community.openai.com/t/rendering-support-for-mermaid-code/1085642)). Android showed only code in 2025. Current parity unverified | No (believed to scale to fit; unverified) |
| **Claude mobile** | Artifacts are viewable and editable in an Artifacts tab on iOS/Android ([support](https://support.claude.com/en/articles/17153992-what-are-artifacts-and-how-do-i-use-them)). Inline Mermaid behaviour on mobile unverified | Unverified |
| **Datawrapper / Flourish** (charts) | **Separate mobile variants** are normal: legends instead of direct labels, annotations as numbered keys, tables as cards, separate mobile aspect ratios and breakpoints | Yes, as authored variants |

**Takeaways:**
- In diagramming, "mobile" means pan/zoom or view-only. In data journalism, mobile variants that differ from desktop are normal and accepted.
- merfolk can bring the second norm to the first.

---

## 6. The fidelity tension

### 6.1 What "the same diagram" means

| Must hold in every policy | May change in `adaptive` | Never |
|---|---|---|
| Node and edge sets; labels (text content); shapes; classDef/style/linkStyle; subgraph membership and nesting; edge direction (arrowheads); **precedence** (if A→B on a non-back edge, A comes before B in reading order); **model order** among siblings; click actions; a11y | Direction (LR↔TB, with RL↔BT); absolute positions; spacing; label line breaks; layer assignment (within precedence); routing style; chain folding; family-specific chrome (sticky header, pinned column, legend position) | Dropping elements; merging nodes; truncating text without a reachable full version; silently collapsing (collapse is shown and reversible) |

### 6.2 Options

| Option | What users see | Who wants it | Risk |
|---|---|---|---|
| **A. Mobile layout opt-in** (`parity` default) | mermaid.live-like output, unreadable on phones | Docs editors, Mermaid power users, conformance tests | Ships the status quo that every host already complains about [PA §5] |
| **B. Mobile layout default, `parity` as an option** | Always phone-tuned, even when parity would fit | Chat and reader apps | "Looks different from GitHub" bugs, even for small diagrams that would have fitted |
| **C. Decide by viewport** (fixed breakpoint, as Pele does at 640 px) | Parity on wide screens, adaptive on narrow | Most hosts | Breakpoints ignore content: a 3-node LR chart fits a phone, and a 40-node TB chart doesn't fit a tablet |
| **D. Recommended: `adaptive` = parity unless it fails the readability test at this width, then the smallest sufficient ladder of adaptations, reported** | Parity whenever parity is readable; named, minimal deviations otherwise | Chat, readers, notes; still predictable for editors | Needs a good fit metric, and hosts must surface the "Show original" toggle |

- **What hosts would expect** (inference from §5 and [PA]):
  - Chat apps and readers want readable output with no configuration, so `adaptive` should be the default for the native view widgets.
  - Editors with a side-by-side preview want `parity`, so the preview matches what will publish on GitHub or Confluence.
  - Exporters (SVG/PNG share sheet) should default to `parity`, because the recipient's screen is unknown. Offer "export as shown" when the host passes the current width. This is an owner decision.
- **Per-diagram override from the source:** Mermaid's frontmatter config could carry `config: { merfolk: { layout: parity } }`. Whether mermaid.js tolerates unknown config keys without warnings is unverified. Check before documenting it.
- **The deviation must be discoverable.** `PositionedLayout` carries an adaptation report, and the views show an optional, dismissible "Adapted for width" chip in the full-screen viewer, with "Show original". The original is panned, at readable zoom.

---

## 7. Proposal for merfolk

### 7.1 API

This extends architecture §8.1. The trait signature is unchanged.

```rust
pub struct LayoutOptions {
    pub metrics: MetricOptions,            // nodesep, ranksep, padding, wrap width… from metric style
    pub viewport: Option<ViewportHint>,    // None ⇒ behave as `Parity`
    pub policy: LayoutPolicy,
}

pub struct ViewportHint {
    pub width: f32,                        // logical pt available to the diagram (after host margins)
    pub height: Option<f32>,               // visible height when bounded (full-screen viewer)
    pub scroll: ScrollAxes,                // Vertical (inline in a feed) | Both (viewer) | None (thumbnail)
    pub text_comfort_pt: f32,              // default 13.0
    pub text_floor_pt: f32,                // default 11.0
    pub accessibility_text: bool,          // iOS isAccessibilitySize / Android fontScale ≥ ~1.5
    pub previous: Option<LayoutHandle>,    // previous positioned layout, for stability (§4)
    pub streaming: bool,                   // source still open ⇒ monotone policy
}

#[non_exhaustive]
pub enum LayoutPolicy {
    Parity,                                // Mermaid-equivalent; the viewport is used only for the report
    Adaptive { allow: Adaptations, lock_direction: bool },  // default for native views
    Mobile   { allow: Adaptations },       // always apply the phone preset, even when parity fits
    Linear,                                // outline/list output only
}

bitflags! { pub struct Adaptations: u32 {
    const COMPACT_SPACING = 1; const WRAP_LABELS = 2; const FLIP_DIRECTION = 4;
    const BOUND_WIDTH = 8;     const ORTHOGONAL = 16; const FOLD_CHAINS = 32;
    const COLLAPSE_CLUSTERS = 64; const FAMILY_CHROME = 128; // sticky headers, pinned columns
}}

pub struct AdaptationReport {              // attached to PositionedLayout and to the Scene
    pub applied: Vec<Applied>,             // e.g. FlipDirection{from: LR, to: TB}, BoundWidth{w: 2}
    pub fit_scale: f32, pub effective_text_pt: f32,
    pub needs_pan: Axes, pub reason: &'static str,
}
```

- **The decorator.** `AdaptiveLayout { base: Arc<dyn LayoutEngine>, phased: Option<Arc<dyn PhasedLayered>> }` implements `LayoutEngine`.
  - Input-level adaptations (spacing, wrap, flip, collapse) rewrite the `LayoutGraph` and options, then call `base`.
  - Phase-level adaptations (bounded width, folding, transposed flips, interactive pins) need a `PhasedLayered` engine exposing `rank / order / position / route` with hooks.
  - When `phased` is `None`, those flags are silently unavailable, and the report says so.
- **The fingerprint** includes policy, flags and the width bucket. Buckets are derived from the adaptation outcome (§4.2), so cache hits survive small width changes.
- **Non-graph families** take the same `ViewportHint` in their family layout functions. They produce **scene metadata** that the views implement:
  - `sticky: Top | Leading` regions (header band, task column);
  - per-element `min_scale` for LOD;
  - `collapsible` groups with child counts;
  - the outline, from the existing `accessibility_tree()`.
  These are additive scene fields, so they fit the minor-version rules [arch §4].

### 7.2 Techniques in priority order

Effort is in engineer-weeks (est.). "Shared" means family-agnostic.

| P | Technique | Scope | Works over dugong? | Effort |
|---|---|---|---|---|
| P0 | Fit metrics, policy plumbing, adaptation report, hysteresis buckets | Shared | Yes | 1 |
| P0 | Phone spacing preset (compaction) | Shared (graph + sequence) | Yes | 0.5 |
| P0 | Viewport-derived, balanced label wrapping | Shared | Yes | 1 |
| P0 | Orientation choice (LR↔TB) by fit, with intent mapping | Graph families | Yes (second run); a transposed reuse needs phased | 0.5 (+1 phased) |
| P0 | View: initial-zoom policy, LOD thresholds, full-screen viewer at readable zoom | Shared | — | 1 per platform |
| P0 | Outline/list mode from the a11y tree (flowchart, state, sequence transcript) | Core shared, per-family shaping | — | 1.5 core + 0.5 per platform |
| P1 | Sequence: measured actor widths, message wrap, sticky header, no mirrored actors on mobile | Sequence | n/a (arithmetic) | 2 |
| P1 | Gantt: pinned task column, sticky axis, readable pt/day, tick-format adaptation | Gantt | n/a | 2 |
| P1 | Width-bounded layering (Coffman–Graham; MinWidth + Promote) | Graph families | Fork only (custom `ranker`) | 2–3 |
| P1 | Orthogonal routing with rounded corners and edge-label chips | Graph families (shareable with the architecture router) | No | 3–4 |
| P2 | Collapsible subgraphs and class/ER compartments | Graph families | Yes (graph rewrite) | 2 + view |
| P2 | Typewriter chain folding (ELK MULTI_EDGE-like, MSD + lookback) | Graph families, `lock_direction` | No | 2–3 |
| P2 | Streaming stability: monotone policy, model-order layering, soft pins, settle animation | Shared policy; graph engine work | Partly (policy yes, pins no) | 2–3 |
| P2 | Animated transitions keyed by id (staged, Reduce Motion aware) | Views | — | 1 per platform |
| P2 | Transient minimap | Views | — | 0.5–1 per platform |
| P3 | Timeline/journey vertical, pie legend below, gitGraph TB, xychart rotation | Per family | n/a | 0.5–1 each |
| P3 | Research: Chunky-Chains bucket layout, fisheye loupe, auto-tuning thresholds on a corpus | — | — | open |

**P0 totals** about 4.5–5 weeks of core work plus about 1.5 weeks per platform. That covers chain-shaped and fan-out flowcharts, the commonest LLM output, and the accessibility outline.

### 7.3 Decision ladder

This is an `adaptive` sketch: deviate only as far as needed.

```
L0 = parity layout                 ; s = W / L0.width (scroll=Vertical ⇒ height ignored)
if s·F ≥ comfort → return L0 (report: none)
for step in [compact+wrap, +orientation, +bound_width(W_nodes), +orthogonal, +fold (if lock_direction), +collapse]:
    L = layout(step) ; score = readability(L) − λ·deviation(step) − μ·churn(L, previous)
    keep best; stop when effective_text ≥ comfort and needs_pan == ∅
if best.effective_text < floor: → render best at readable zoom with pan + minimap; offer outline
if accessibility_text and best.needs_pan: → prefer bound_width(1) or Linear
```

- Deviation weights are tunable, e.g. wrap 1, compact 1, orientation 3, bound 4, orthogonal 2, fold 6, collapse 8.
- **Cost:** at most 4–6 layouts. At 50 nodes that is under 10 ms even on mid-range Android (est. from [LE §2.3]). Reuse ranks between steps where the phased engine allows.
- **Corpus targets** (proposed thresholds), measured on the conformance corpus at W = 358 pt:
  - at least 90% of flowchart, state and ER fixtures up to 30 nodes reach 13 pt effective text with vertical-only scroll;
  - zero elements dropped;
  - median node movement under 20% of the viewport width between adjacent width buckets.

### 7.4 How this composes with the baseline engine

- **With a dagre-compatible core** (dugong, bit-identical to dagre-d3-es):
  - every P0 graph adaptation works over it unchanged, because they are input rewrites;
  - width-bounded layering needs a forked `ranker`, which breaks bit-identity, so it is acceptable only in `adaptive` mode;
  - folding, transposed flips, soft pins and orthogonal routing need phase hooks dagre doesn't have.
  - Keeping dugong pinned and unmodified as the `parity`/`layout: dagre` engine is cheap [LE §2.3; MDD §1].
- **With a clean-room phased engine** (`merfolk-layered`, about 3–5k lines for a dagre-class engine [LE §3]):
  - it exposes phases ELK-style, with pluggable layering (network simplex, Coffman–Graham, MinWidth + Promote, model order), crossing minimisation with model order and pins, Brandes–Köpf with a prescribed width, and orthogonal routing;
  - it is the natural home for everything in P1/P2, and for the improved compound handling the architecture review already wants [arch §14.2].
  - Pele's MIT-licensed layered engine, which already re-lays out by width, is a candidate reference or port; the separate Pele research covers this.
- **Recommendation:** ship P0 over dugong at M1. That gets most of the user-visible win without blocking on a new engine. Build `merfolk-layered` as the `adaptive` default engine from M2/M3, and keep dugong as the parity engine. The clean-room engine does not need dagre bit-identity, only the invariants in §6.1, so it can also fix dagre's compound-graph failures.

---

## Implications for merfolk

1. **Write "mobile-tuned" into the spec as acceptance criteria:**
   - 13 pt comfortable and 11 pt floor for effective text;
   - vertical-only scroll for inline diagrams up to about 30 nodes;
   - 44 pt / 48 dp hit areas at the initial zoom;
   - Dynamic Type to AX5 with no truncation;
   - no information loss;
   - bounded churn.
   Measure them on the conformance corpus at W = 358 pt.
2. **Make `adaptive` the default for the native views and `parity` the default for export and editor previews.** Every adaptation goes in a public `AdaptationReport`, which hosts can show as "Adapted for width · Show original".
3. **Extend `LayoutOptions`** with `ViewportHint` and `LayoutPolicy`, and implement `AdaptiveLayout` as a decorator. The `LayoutEngine` trait does not change. Add the policy, flags and adaptation-derived width bucket to the fingerprint and cache key.
4. **Add additive scene metadata for the views:** `sticky` regions, per-element `min_scale` (LOD), `collapsible` groups, and outline/list mode from the existing accessibility tree. The sequence transcript and gantt pinned-column views depend on it.
5. **Ship P0 over dugong at M1.** The P0 set is compaction, viewport wrap, orientation choice, the zoom/LOD policy and outline mode, about 5 weeks of core work. Plan a clean-room phased `merfolk-layered` engine for width-bounded layering, orthogonal routing, folding and streaming pins. Keep dugong unmodified as the parity engine. This resolves the "improve compound handling vs bit-identical" tension in arch §14.2.
6. **Stability rules:**
   - flip direction by transposing ranks and orders;
   - use hysteresis on buckets;
   - apply a monotone policy while streaming, then settle once at fence close;
   - animate by id in two stages, with Reduce Motion respected;
   - anchor the user's focus across width changes.
7. **Sequence and gantt need view-level solutions.** Use sticky headers and pinned columns, plus transcript and list modes. Competitors don't offer Gantt on phones at all, so these are a differentiator, and they are cheap because both families are arithmetic layouts.
8. **Open owner decisions:**
   - export default (parity vs as shown);
   - whether a source-level `merfolk.layout` override is acceptable given Mermaid config validation;
   - whether `Mobile` (always phone preset) should exist beside `Adaptive`.

## Uncertain items

- The Dynamic Type point sizes and the HIG 11 pt / 44 pt / 28 pt figures come from memory and mirrors. The live HIG pages could not be fetched.
- My conversion of 0.2° into "about 13 pt" assumes 0.165 mm per pt and a 0.52 em x-height at 32 cm.
- The widths in §1.4 are my arithmetic over schema defaults with an assumed average node size. They were not measured with mermaid-cli, because executing downloaded code was out of scope. Re-check them with the oracle recorder.
- Flowchart `wrappingWidth` is 120 in the current develop `config.schema.yaml`. Some docs pages say 200.
- ELK typewriter wrapping for direction RIGHT stacking rows vertically is my reading of the semantics.
- The exact complexity of MinWidth/StretchWidth.
- The Xu et al. curved-edge result (abstract only).
- Chat-app mobile Mermaid behaviour (ChatGPT, Claude).
- Foldable widths.
- All effort estimates.

## Sources

**Platform guidance**
- HIG accessibility mirror: https://unpkg.com/apple-hig-mcp@1.1.3/content/accessibility.md
- HIG Accessibility: https://developer.apple.com/design/human-interface-guidelines/accessibility
- HIG Typography: https://developer.apple.com/design/human-interface-guidelines/typography
- Android touch target size: https://support.google.com/accessibility/android/answer/7101858
- Android window size classes: https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes
- Android 14 features: https://developer.android.com/about/versions/14/features

**Vision science**
- Legge & Bigelow 2011: https://legge.dl8.umn.edu/sites/legge.psych.umn.edu/files/2020-08/Legge%20Bigelow%202011%20Does%20size%20matter%20for%20reading%3F%20A%20review%20of%20findings%20from%20vision%20science%20and%20typography.pdf
- Bababekova et al. 2011: https://pubmed.ncbi.nlm.nih.gov/21499163/

**Mermaid**
- Base diagram config: https://mermaid.js.org/config/schema-docs/config-defs-base-diagram-config.html
- Flowchart config: https://mermaid.js.org/config/schema-docs/config-defs-flowchart-diagram-config.html
- Sequence config: https://mermaid.js.org/config/schema-docs/config-defs-sequence-diagram-config.html
- Gantt config: https://mermaid.js.org/config/schema-docs/config-defs-gantt-diagram-config.html
- Config schema source: https://raw.githubusercontent.com/mermaid-js/mermaid/develop/packages/mermaid/src/schemas/config.schema.yaml
- Gantt renderer: https://raw.githubusercontent.com/mermaid-js/mermaid/develop/packages/mermaid/src/diagrams/gantt/ganttRenderer.js
- Issues and discussions:
  - https://github.com/mermaid-js/mermaid/issues/51
  - https://github.com/mermaid-js/mermaid/issues/1134
  - https://github.com/mermaid-js/mermaid/issues/1256
  - https://github.com/mermaid-js/mermaid/issues/1263
  - https://github.com/mermaid-js/mermaid/issues/3794
  - https://github.com/mermaid-js/mermaid/pull/4288
  - https://github.com/orgs/mermaid-js/discussions/7761

**Layering and wrapping**
- ELK Layered algorithm: https://eclipse.dev/elk/reference/algorithms/org-eclipse-elk-layered.html
- ELK layering strategy: https://eclipse.dev/elk/reference/options/org-eclipse-elk-layered-layering-strategy.html
- ELK wrapping strategy: https://eclipse.dev/elk/reference/options/org-eclipse-elk-layered-wrapping-strategy.html
- ELK cutting strategy: https://eclipse.dev/elk/reference/options/org-eclipse-elk-layered-wrapping-cutting-strategy.html
- ELK aspect ratio: https://eclipse.dev/elk/reference/options/org-eclipse-elk-aspectRatio.html
- ELK model order: https://eclipse.dev/elk/reference/options/org-eclipse-elk-layered-considerModelOrder-strategy.html
- ELK interactive layout: https://eclipse.dev/elk/blog/posts/2023/23-01-09-constraining-the-model.html
- Coffman & Graham 1972: https://dblp.uni-trier.de/rec/journals/acta/CoffmanG72.html
- Coffman–Graham algorithm: https://en.wikipedia.org/wiki/Coffman%E2%80%93Graham_algorithm
- Branke et al. 2002: https://portal.mardi4nfdi.de/wiki/Publication:1603521
- Healy & Nikolov 2001: https://link.springer.com/doi/10.1007/3-540-45848-4_2
- Healy & Nikolov 2002: https://pure.ul.ie/en/publications/a-branch-and-cut-approach-to-the-directed-acyclic-graph-layering-/
- Tarassov, Nikolov & Branke 2004: https://rd.springer.com/chapter/10.1007/978-3-540-24838-5_42
- Nikolov, Tarassov & Branke 2005: https://pure.ul.ie/en/publications/in-search-for-efficient-heuristics-for-minimum-width-graph-layeri/
- Nikolov & Tarassov 2006: https://pure.ul.ie/en/publications/graph-layering-by-promotion-of-nodes/
- Kiel notes on layering: https://rtsys.informatik.uni-kiel.de/confluence/x/boDG
- Rüegg et al. 2017: https://core.ac.uk/works/44984121
- Jabrayilov et al. 2016: https://arxiv.org/abs/1609.01755
- Rüegg et al. JGAA 2017: https://jgaa-v5.cs.brown.edu/index.php/jgaa/article/view/paper441
- Rüegg & von Hanxleden 2018: https://rtsys.informatik.uni-kiel.de/~biblio/downloads/papers/report-1803.pdf
- Jünger, Mutzel & Spisla 2018: https://arxiv.org/abs/1806.06617
- Brandes–Köpf erratum: https://arxiv.org/abs/2008.01252
- Hegemann et al. 2026: https://arxiv.org/html/2607.06029
- AntV G6 snake layout: https://g6.antv.antgroup.com/en/manual/layout/snake
- GoJS SerpentineLayout: https://cdn.jsdelivr.net/npm/gojs@2.3.3/extensionsJSM/SerpentineLayout.ts
- Domrös & von Hanxleden 2024: https://arxiv.org/abs/2406.11393
- ELK overview paper: https://arxiv.org/abs/2311.00533

**Responsive visualization and interaction**
- Hoffswell, Li & Liu 2020: https://research.adobe.com/publication/techniques-for-flexible-responsive-visualization-design
- Kim, Moritz & Hullman 2021: https://arxiv.org/abs/2104.07724
- MobileVisFixer: https://arxiv.org/abs/2008.06678
- Schöttler et al.: https://arxiv.org/abs/2409.01339
- Responsive Matrix Cells: https://arxiv.org/abs/2009.03385
- Horak, Langner & Dachselt 2020: https://mt.inf.tu-dresden.de/cnt/uploads/Horak2020MultivariateNetworksOnMobiles.pdf
- GraphTiles: https://techrep.csc.ncsu.edu/2013/TR-2013-6.pdf
- Gutwin & Fedak 2004: https://graphicsinterface.org/?p=4775
- Sarkar & Brown 1992: https://ftp.mirrorservice.org/sites/www.bitsavers.org/pdf/dec/tech_reports/SRC-RR-84A.pdf
- Cockburn, Karlson & Bederson 2008: https://www.microsoft.com/en-us/research/wp-content/uploads/2008/01/cockburn-ComputingSurveys09.pdf
- Wiens, Lohmann & Auer 2017: https://publica.fraunhofer.de/handle/publica/401362
- ZMLT: https://arxiv.org/abs/1906.05996
- Data Navigator: https://arxiv.org/pdf/2308.08475

**Mental map and animation**
- Misue et al. 1995: https://typeset.io/papers/layout-adjustment-and-the-mental-map-36y8o59qtx
- North 1995: https://link.springer.com/doi/10.1007/BFb0021824
- Diehl, Görg & Kerren: https://www.st.uni-trier.de/diehl/pubs/GD02_LNCS.pdf
- Archambault, Purchase & Pinaud 2011: https://pubmed.ncbi.nlm.nih.gov/20498503/
- Archambault & Purchase 2012: https://eprints.gla.ac.uk/66915
- GraphDiaries: https://hal.archives-ouvertes.fr/hal-00906597
- Heer & Robertson 2007: https://homes.cs.washington.edu/~jheer/files/2007-AnimatedTrans-InfoVis.pdf

**Edge routing and labels**
- Purchase 1997: https://link.springer.com/doi/10.1007/3-540-63938-1_67
- Huang, Hong & Eades 2008: https://figshare.utas.edu.au/articles/conference_contribution/Effects_of_crossing_angles/23092301
- Xu et al. 2012: https://ieeevis.org/year/2012/paper/infovis/user-study-curved-edges-graph-visualization
- Schulze, Lasch & von Hanxleden 2016: https://researchr.org/publication/SchulzeLH16/bibtex

**Products**
- Pele API: https://pele.run/api
- Pele: https://github.com/obsidianmd/pele
- Obsidian desktop 1.15: https://obsidian.md/changelog/2026-10-22-desktop-v1.15.0/
- Obsidian mobile 1.15: https://obsidian.md/changelog/2026-10-22-mobile-v1.15.0/
- D2 man page: https://man.archlinux.org/man/d2.1.en.txt
- D2 composition: https://d2lang.com/tour/composition/
- D2 composition formats: https://d2lang.com/tour/composition-formats/
- D2 TALA: https://d2lang.com/tour/tala/
- TALA issue 24: https://www.github.com/terrastruct/TALA/issues/24
- D2 grid diagrams: https://d2lang.com/tour/grid-diagrams/
- Freeform on iPhone: https://support.apple.com/en-kz/guide/iphone/ipha089f35ce/ios
- Freeform review: https://www.trustedreviews.com/explainer/what-is-freeform-apple-4266157
- Miro mobile: https://help.miro.com/hc/articles/360017572834
- Whimsical mobile: https://help.whimsical.com/faqs/mobile
- draw.io mobile: https://www.drawio.com/doc/faq/mobile-diagram-app
- Excalidraw mobile layout: https://github.com/excalidraw/excalidraw/pull/9996
- Bear Mermaid support: https://blog.bear.app/2026/07/bear-now-supports-mermaid-diagrams/
- Joplin zoom request: https://discourse.joplinapp.org/t/big-mermaid-diagrams-on-small-screens-zoom-needed/26026
- Obsidian forum, larger blocks on mobile: https://forum.obsidian.md/t/feature-optimizing-larger-blocks-for-mobile/54376
- GitHub discussion 108622: https://github.com/orgs/community/discussions/108622
- GitHub discussion 210630: https://github.com/orgs/community/discussions/210630
- GitHub discussion 178929: https://github.com/orgs/community/discussions/178929
- OpenAI forum, Mermaid rendering: https://community.openai.com/t/rendering-support-for-mermaid-code/1085642
- OpenAI forum, Android: https://community.openai.com/t/mermaid-graph-on-chatgpt-android-app-not-showing/1359099
- Claude artifacts: https://support.claude.com/en/articles/17153992-what-are-artifacts-and-how-do-i-use-them
- Datawrapper mobile-first: https://www.datawrapper.de/blog/datawrapper-becomes-mobile-first-charting-tool
- Datawrapper responsive annotations: https://blog.datawrapper.de/better-more-responsive-annotations-in-datawrapper-data-visualizations/
- Datawrapper table column widths: https://www.datawrapper.de/academy/how-to-control-column-widths-in-tables
- Flourish mobile-friendly visualizations: https://helpcenter.flourish.studio/hc/en-us/articles/8761567966351-How-to-create-mobile-friendly-visualizations
- NYT at Malofiej 2016: https://www.niemanlab.org/2016/03/at-the-malofiej-infographics-world-summit-the-best-form-of-storytelling-is-often-static/
- Asana timeline on mobile: https://forum.asana.com/t/can-you-view-timeline-on-the-mobile-application/60774
- ClickUp mobile 2.0: https://help.clickup.com/hc/en-us/articles/6311486610583-Mobile-app-2-0-overview
- monday.com Gantt on mobile: https://community.monday.com/t/using-gantt-charts-on-mobile-phone/123308
