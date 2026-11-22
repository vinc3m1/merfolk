# 0007 — Default layout engine and adaptive layout policy

- **Status**: Accepted for the default engine (a Pele port), 2026-11-16T01:05-08:00. The adaptive planner details stay Proposed until the full-flowchart milestone builds them.
- **Date**: 2026-11-01T19:20-08:00
- **Design doc**: [docs/design/2026-11-01-layout-strategy.md](../design/2026-11-01-layout-strategy.md)
- **Supersedes**: [ADR 0005](0005-layout-engine-strategy-and-elk-licensing.md) (layout engine strategy and ELK licensing). Its ELK reasoning is carried forward below.
- **Depends on**: [ADR 0009](0009-two-native-implementations.md) (two native implementations: Kotlin for Android, Swift for iOS)
- **Sources**: citation tags ([LE], [PELE], [MTL], [BAKE], [REV], …) are defined in the design doc.

## Context

- **merfolk is two native implementations, Kotlin and Swift, with no Rust** [ADR 0009]. Any layout engine must exist in both languages.
- **Mermaid 12 defaults to ELK.** ELK is EPL-2.0 and large, and is deferred [ADR 0005].
- **Every dagre implementation fails on cluster-heavy graphs.** dugong, merman's Rust dagre port, returns `Err` on every c500 seed (500 nodes, 25 clusters) [BAKE].
- **Phones need layouts that turn width into height.** At fit-to-width, an 8-node LR chain renders at about 4 pt [MTL §1.4].
- **Pele's layout core passed the bake-off on 4 of 5 gating criteria** [BAKE]. It is ~3.9k lines of MIT TypeScript. It was robust on 1,291 inputs, deterministic across processes, and fast. It fails one: on c500b, where clusters are stacked as bands, it draws 1.79× the crossings of elkjs (the JavaScript build of ELK), over the 1.2× bound. On c500 and c500c it matches or beats elkjs (0.97×, 0.70×).
- **Pele does not validate input.** It hangs on NaN sizes and throws on out-of-range edge ends [BAKE].
- **The adaptive layer cannot wrap the layout engine**, because it must re-measure text after wrapping labels, and sequence and gantt never call a layout engine [REV §3.1].

## Decision

- **Default graph engine: `merfolk-layered`, a port of Pele's layout core into Kotlin, then Swift,** at a pinned commit (MIT, notice and per-file provenance kept).
  - Each port is checked against Pele with the differential harness in `tools/layout-bakeoff/`. Pele and pele-rs (a Rust port that matches Pele bit for bit) are reference implementations for tests, not dependencies.
  - **Input is validated before layout:** sizes finite and non-negative, edge endpoints in range. Bad input gets a diagnostic, never a hang or crash.
  - It is merfolk-owned and forked from day one, with a read-only upstream watch (manual cherry-picks, no sync obligation).
  - It evolves into the width-aware engine: internal phases, width-bounded layering, orthogonal routing and chain folding [MTL §7.4].
- **Bake-off gate, amended (owner-confirmed 2026-11-16):** the crossing criterion passes on c500 and c500c. c500b-style stacked clusters (boxes stacked in horizontal bands) are tracked as a known weakness with a target.
- **No parity engine for now.** dugong is Rust and cannot be used. ELK stays deferred. A source asking for `layout: dagre` or `layout: elk` gets the default engine plus an info diagnostic.
- **Adaptive layout is a planner in the pipeline, above text measurement.**
  - It can re-measure text, and calls a plain layout function (or a family's geometry function) zero or more times.
  - It serves every family, sequence and gantt included, with one viewport input and one adaptation report.
  - Two policies: `adaptive`, the default for native views, and `unadapted` (no adaptations) for editors, export and conformance.
  - Every adaptation is reported in the positioned layout and the scene, so hosts can offer "Show unadapted".
  - Tier 1 at milestone 3 (full flowchart and phone fit, in the native architecture doc's milestone table): tighter spacing, label wrap to width, direction by fit, a zoom and level-of-detail policy, and outline mode [MTL §7.2].
- **Invariants.**
  - Every model element is in the scene, or is covered by a named, reversible collapse record.
  - Layout and planning are pure functions. Hysteresis is an explicit input: the view owns its previous decision and passes it in, and it is part of the cache key.
- **Conformance contract.** Mermaid language conformance (accept/reject, diagnostics, semantic model) for all families. Geometry conformance only where Mermaid's maths is ported: sequence, gantt, pie and the other arithmetic families. For graph families, merfolk geometry is judged by quality metrics (crossings, bends, edge length, area, effective text size), with elkjs as a reference.
- **Carried over from ADR 0005:** arithmetic families port Mermaid's renderers (MIT, attribution kept); hard limits (node and edge caps, a deadline, cooperative cancellation); declaration-order tie-breaking for stability; tidy-tree and force layouts later, seeded and deterministic.

## Consequences

- **The engine is ported twice.** merfolk owns two ports of about 5.8k lines of TypeScript (layout core plus routing, clipping and wrapping helpers) [PELE §5]. Every upstream fix is cherry-picked twice. Upstream's bus factor of 1 and weekly churn stop mattering [PELE §7].
- **No mode matches Mermaid's graph geometry**, dagre or ELK. The stance is "Mermaid semantics, merfolk geometry" for graph families.
- **Adaptive output is verified by invariants and quality metrics, not oracle diffs:** every element accounted for, a minimum text size, no horizontal scroll, determinism, and bounded change on resize.
- **The compatibility decision record's engine pairing ([ADR 0006](0006-mermaid-compatibility-target-and-conformance.md)) is out of date** for graph families and needs the contract above.
- **Effort to the end of milestone 3 is about 16–23.5 engineer-weeks of core layout work (Kotlin port first, then Swift), plus ~3 of view work (est.)**, against 9.5–13 plus 3 for the earlier single Rust core [design doc §7].

## Alternatives considered

- **(A) dagre as the default.** Exact `layout: dagre` parity, but it fails on compound graphs [BAKE] and cannot grow width-aware phases without losing parity [MTL §7.4]. dugong is Rust, so this now means porting dagre and Mermaid's wrapper twice.
- **(B) ELK.** The closest to v12, but large and EPL-2.0. Deferred [ADR 0005].
- **(C) A Pele port tracked upstream.** There is no exported layout API and the code churns weekly [PELE §7].
- **(D) A clean-room engine.** The same ownership with no proven compound handling. The fallback if the amended gate is not accepted.
- **(F) pele-rs as a shared Rust dependency.** Ready and bit-exact, but ruled out by the two-native decision [ADR 0009].

## History

- 2026-11-21T21:47-08:00 — The planner's tier 1 rungs (tighter spacing, label wrap to width, direction by fit) are built in both cores and all four views ([phone fit, tier 1](../design/2026-11-21-phone-fit-planner-tier-1.md)); the policies are named `ADAPTIVE` and `AS_AUTHORED` in code. The adaptive planner stays Proposed until the rest of tier 1 (zoom and level of detail, outline) is built.
- 2026-11-16T01:12-08:00 — Milestone references aligned with the native architecture doc's milestone table; the note about changing the old milestone-1 exit criteria is removed because that table is replaced.
- 2026-11-16T01:05-08:00 — Owner confirmed Pele as the starting point and the amended crossing criterion. The default-engine decision is Accepted; the adaptive planner stays Proposed.
- 2026-11-16T01:00-08:00 — Revised; still Proposed.
  - The bake-off ran on 2026-11-15 [BAKE]: 4 of 5 gating criteria pass; the crossing bound fails on c500b (1.79×). An amended criterion is proposed, pending owner confirmation. The Status line no longer says the gate awaits approval to run.
  - After [ADR 0009](0009-two-native-implementations.md), the Pele port targets Kotlin and Swift instead of Rust. Input validation is added.
  - dugong is removed as the opt-in `parity` engine; there is no parity engine for now.
  - `AdaptiveLayout<E: LayoutEngine>`, a wrapper over the engine, is replaced by a planner above text measurement that serves all families, following the design review [REV §3.1]. The `parity` policy is renamed `unadapted`. The "sequence and gantt get view-level answers" bullet is folded into the planner.
  - The invariants and the conformance contract are added [REV §3.6 e–f].
  - The effort estimate now covers two languages.
  - This record now supersedes all of ADR 0005, not only its "dagre-compatible default" bullet. The parts of 0005 that still hold are carried into the Decision.
- 2026-11-01T19:20-08:00 — Proposed.
