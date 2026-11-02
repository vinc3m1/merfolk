# 0007 — Default layout engine and adaptive layout policy

- **Status**: Proposed — gated on the compound-graph bake-off (design doc §5), which awaits owner approval to run third-party code
- **Date**: 2026-11-01T19:20-08:00
- **Design doc**: [docs/design/2026-11-01-layout-strategy.md](../design/2026-11-01-layout-strategy.md)
- **Supersedes**: the "dagre-compatible default" bullet of [ADR 0005](0005-layout-engine-strategy-and-elk-licensing.md). The rest of 0005 stands.
- **Sources**: citation tags ([LE], [PELE], [MTL], …) are defined in the design doc.

## Context

- **Mermaid 12 defaults to ELK**, which is deferred, possibly indefinitely [ADR 0005 History].
- **Every dagre implementation fails on cluster-heavy graphs.** dugong returns `Err` on c500 and c500b [LE §2.3].
- **Phones need layouts that turn width into height.** At fit-to-width, an 8-node LR chain renders at about 4 pt [MTL §1.4].
- **The owner leans toward a mobile-tuned engine** and asked whether Pele can be reused.
- **Pele's layout core is a good starting point.** It is ~3.9k lines of MIT TypeScript, deterministic, and lays out each subgraph on its own with ports. That avoids dagre's failure by design, but it is unverified on c500 [PELE TL;DR, §2.2].

## Decision

- **Default graph engine: `merfolk-layered`.** Bootstrap it by porting Pele's layout core into Rust at a pinned commit (MIT, notice and per-file provenance kept).
  - It is merfolk-owned and forked from day one, with a read-only upstream watch (manual cherry-picks of fixes, no sync obligation).
  - It evolves into the width-aware engine: exposed phases, width-bounded layering, orthogonal routing and chain folding [MTL §7.4].
- **`AdaptiveLayout<E: LayoutEngine>`**, a policy wrapper over any engine.
  - `adaptive` is the default for native views; `parity` for editors and export.
  - Every adaptation is reported in the positioned layout and the scene, so hosts can offer "Show original".
  - Tier 1 at M1: tighter spacing, label wrap to width, direction by fit, a zoom/LOD policy, and outline/list mode [MTL §7.2].
  - `LayoutOptions` gains `viewport` and `policy`; the `LayoutEngine` trait is unchanged.
- **dugong becomes an opt-in, unmodified `parity` engine** (`"dagre"`) for "looks like Mermaid's `layout: dagre`".
  - It is not in `lite` unless the budget allows (~250 KB [LE §2.1]), and it is not required at M1.
- **Sequence and gantt get view-level answers:** sticky participant headers plus transcript mode; a pinned task column plus a horizontally scrolling timeline [MTL §3.5].
- **Gate.** Run the bake-off of Pele and pele-rs against dugong on c500/b/c and the flowchart fixtures. If Pele fails its pass criteria, build `merfolk-layered` clean-room, using Pele only as a reference ([PELE §8] option (b)).

## Consequences

- **[ARCH §14.2] goes away.** dugong stays bit-identical, and compound robustness moves to `merfolk-layered`.
- **No mode matches Mermaid 12's default ELK geometry.** Parity mode targets the 12.2.0 `layout: dagre` oracle. The default is "Mermaid semantics, merfolk geometry".
- **Adaptive output is verified by invariants, not oracle diffs:** no dropped elements, a minimum text size, no horizontal scroll, determinism, and bounded change on resize.
- **M1's exit criteria in [ARCH §13] must change**, because the dagre structure check no longer covers the default engine.
- **merfolk owns ~7–7.5k lines of ported Rust** (est.) [PELE §5] and loses upstream fixes. Upstream's bus factor of 1 and weekly churn stop mattering [PELE §7].
- **Effort to M1 is about 9.5–13 engineer-weeks of core layout work, plus ~3 of platform work (est.)** [PELE §5, MTL §7.2].

## Alternatives considered

- **(A) dugong as the default.** It gives exact `layout: dagre` parity, but it fails on compound graphs and cannot grow width-aware phases without losing that parity [LE §2.3, MTL §7.4].
- **(B) ELK.** It is the closest to v12, but it is ~2.15 MB and EPL-2.0. It stays deferred [LE §2.1, ADR 0005].
- **(C) A Pele port tracked upstream.** There is no exported layout API and the code churns weekly [PELE §7].
- **(D) A clean-room engine from the start.** It means the same ownership with no proven compound handling. It is the fallback if the gate fails.

## History

- 2026-11-01T19:20-08:00 — Proposed.
