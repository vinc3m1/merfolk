# 0005 — Layout engine strategy and ELK licensing

- **Status**: Proposed — default-engine choice **reopened** (see History 2026-11-01T19:00); ELK module **deferred**
- **Date**: 2026-11-01T18:12-08:00
- **Design doc**: [docs/design/2026-11-01-architecture.md](../design/2026-11-01-architecture.md) §8
- **Sources**: citation tags ([MI], [LE], [IR], …) are defined in the design doc.

## Context

**What Mermaid does now.** Mermaid 12 made ELK layered the default for flowchart, state, class, ER, requirement, use case and agentflow. dagre (`dagre-d3-es` 7.0.14) is now opt-in [LE TL;DR].

**Existing Rust ports** [LE TL;DR, §2.1, §2.3]:
- merman's `dugong` is MIT/Apache and **bit-identical to dagre-d3-es**. It is about 30× faster: 0.57 / 13 / 1,363 ms at 50 / 500 / 5,000 nodes. It adds about 250 KB.
- elk-rs adds about 2.2 MB with every ELK algorithm linked.
- `merman-elk-layered` is a 55k-line port.
- Both ELK ports are EPL-2.0.

**Known weak spots** [LE TL;DR, §2.3, §5]:
- Every dagre implementation tested breaks on compound graphs with many cross-cluster edges.
- Pixel parity with mermaid.js is unreachable with native fonts.

**Fixed constraints.** `lite` has a 1.2 MB budget [PS §7], and ADR 0002 licenses all code as MIT OR Apache-2.0.

The layout note recommended shipping ELK first [LE TL;DR]. This ADR deliberately reverses that order, for size and licensing reasons.

## Decision

- **A `LayoutEngine` trait** over the `merfolk.layout` ELK-JSON profile, with cancellation and budgets. Family crates receive an engine and never depend on a concrete one.
- **The default engine in permissive builds is a dagre-compatible layered engine** (`merfolk-layout-dagre`).
  - Evaluate depending on, or vendoring, `dugong`/`dugong-graphlib`, and port Mermaid's dagre wrapper (cluster extraction, spacing, re-anchoring, self-loops).
  - **We must improve compound and cross-cluster handling** beyond what dagre does.
- **ELK layered is an optional, separately packaged EPL-2.0 module** (`merfolk-layout-elk`), selectable as the Mermaid-12-parity engine.
  - It is not in `lite`: about 2.2 MB would break the 1.2 MB budget, and EPL-2.0 needs licensing clarity first (an isolated crate, a source offer and shipped notices).
  - The source's `layout: elk` is honoured when the module is present. Otherwise layout falls back to dagre with a warning diagnostic.
- **The goal is geometry-level / structural parity**: the same algorithm, options and topology, not pixels.
- **Arithmetic families are written natively** by porting Mermaid's renderers (sequence, gantt, pie, timeline, gitGraph, xychart, …). Mermaid is MIT, so we keep its attribution.
- **Later:** tidy-tree, then fCoSE and cose-bilkent, all seeded and deterministic.
- **Stability under edits** comes from model-order (declaration-order) tie-breaking now. Animated transitions in the view come later.
- **Hard limits:** node and edge caps, iteration budgets, a deadline and cooperative cancellation.

## Consequences

- `lite` stays permissive and within budget, and layout is sub-millisecond to about 13 ms on desktop for typical sizes [LE §2.3].
- **Out-of-the-box output follows Mermaid's `layout: dagre` path, not v12's ELK default.** Conformance for the default build compares against 12.2.0 run with `layout: dagre` (ADR 0006).
- **Improving compound handling departs from bit-identity** with dagre-d3-es. That needs a compat path, and probably a fallback on failure (design doc §14.2).
- **Vendoring dugong** means owning about 22k src lines [MDD §1]. **Depending on it** means pinning exact versions of crates that their own READMEs say are not a stable API [LE "Implications" §1].
- **The ELK module conflicts with ADR 0002** ("all code" is MIT OR Apache-2.0) and with megazord packaging (ADR 0003). It needs either an ADR 0002 amendment or a separate repository, and it would ship as an extra prebuilt flavour (design doc §14.4).

## Alternatives considered

- **ELK first, as the default** [LE "Implications" §3]. That gives v12 parity, but it costs about 2.2 MB and makes EPL-2.0 the default licence.
- **A clean-room layered engine.** A dagre-class engine is 3–5k lines. Matching ELK quality is a long tail (mmdr) [LE TL;DR, §3].
- **Graphviz or OGDF.** Graphviz has a different look and global state; OGDF is GPL [LE §2.2].
- **Depending on merman's full layout stack.** It is coupled to SVG emission, and the `.so` is 15.6 MB [MDD TL;DR, §1].

## History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-01T19:00-08:00 — Owner input:
  - **The ELK module is deferred, possibly indefinitely.** There is no `merfolk-layout-elk` in M0–M5, and no EPL-2.0 code is planned, so ADR 0002 stands unamended. A source that asks for `layout: elk` gets the default engine plus an info diagnostic.
  - **The default-engine choice is reopened.** The owner leans toward a **mobile-tuned engine**, and wants to know whether Pele's (obsidianmd/pele, MIT) layout or intermediates can be reused.
  - Pending a dedicated layout-strategy design doc with a dagre / ELK / own-engine / Pele-port comparison and a newcomer explainer, the "dagre-compatible default" decision above is **not** settled.
- 2026-11-01T19:23-08:00 — The "dagre-compatible default" decision is **superseded by [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md)** (Proposed): the default becomes `merfolk-layered`, bootstrapped from a Pele port and gated on a compound-graph bake-off, with dugong as an opt-in parity engine. The rest of this ADR stands.
