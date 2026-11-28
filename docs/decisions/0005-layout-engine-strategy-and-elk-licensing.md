# 0005 — Layout engine strategy and ELK licensing

- **Status**: Superseded by [0007](0007-default-layout-engine-and-adaptive-policy.md) (default layout engine and adaptive policy). The ELK reasoning below still explains why ELK is deferred.
- **Date**: 2026-11-01T18:12-08:00
- **Design doc**: [docs/archive/design/2026-11-01-architecture.md](../archive/design/2026-11-01-architecture.md) §8
- **Sources**: citation tags ([MI], [LE], [IR], …) are defined in the design doc.

## Context

**What Mermaid does now.** Mermaid 12 made ELK layered the default for flowchart, state, class, ER, requirement, use case and agentflow. dagre (`dagre-d3-es` 7.0.14) is now opt-in [LE TL;DR].

**Existing ports** [LE TL;DR, §2.1, §2.3]:
- merman's `dugong` is a Rust dagre port, MIT/Apache, bit-identical to dagre-d3-es and about 30× faster.
- elk-rs adds about 2.2 MB with every ELK algorithm linked. `merman-elk-layered` is a 55k-line port.
- Both ELK ports are EPL-2.0.

**Known weak spots** [LE TL;DR, §2.3, §5]:
- Every dagre implementation tested breaks on compound graphs with many cross-cluster edges.
- Pixel parity with mermaid.js is unreachable with native fonts.

**Fixed constraints at the time.** A 1.2 MB size budget for the smallest build [PS §7], and the licence decision record ([ADR 0002](0002-dual-license-mit-apache.md)) licenses all code as MIT OR Apache-2.0.

## Decision

**ELK is deferred, possibly indefinitely.** No EPL-2.0 code is planned, so the MIT OR Apache-2.0 licence stands unamended. A source that asks for `layout: elk` gets the default engine plus an info diagnostic.

The reasons:
- **Licence.** ELK and both Rust ports are EPL-2.0. Shipping one conflicts with "all code is MIT OR Apache-2.0". It would need either an amendment to that decision or a separate repository, plus an isolated module, a source offer and shipped notices.
- **Size.** About 2.2 MB, against a 1.2 MB budget for the smallest build.
- **Fidelity is limited anyway.** Matching Mermaid 12's ELK output also needs Mermaid's 3,035-line ELK adapter [LE §2.2], and pixel parity is out of reach with native fonts.

Everything else this record decided is superseded by [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md); see History.

## Consequences

- Out-of-the-box output does not follow Mermaid 12's ELK default, and users will see different graph geometry from mermaid.live.
- ELK can be revisited only together with the licence question.

## Alternatives considered

- **ELK first, as the default** [LE "Implications" §3]. That gives v12 parity, but it costs about 2.2 MB and makes EPL-2.0 the default licence.
- **A clean-room layered engine.** A dagre-class engine is 3–5k lines. Matching ELK quality is a long tail [LE TL;DR, §3].
- **Graphviz or OGDF.** Graphviz has a different look and global state; OGDF is GPL [LE §2.2].
- **Depending on merman's full layout stack.** It is coupled to SVG emission, and the `.so` is 15.6 MB [MDD TL;DR, §1].

## History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-01T19:00-08:00 — Owner input:
  - **The ELK module is deferred, possibly indefinitely.** There is no `merfolk-layout-elk` in M0–M5, and no EPL-2.0 code is planned, so ADR 0002 stands unamended. A source that asks for `layout: elk` gets the default engine plus an info diagnostic.
  - **The default-engine choice is reopened.** The owner leans toward a **mobile-tuned engine**, and wants to know whether Pele's (obsidianmd/pele, MIT) layout or intermediates can be reused.
  - Pending a dedicated layout-strategy design doc with a dagre / ELK / own-engine / Pele-port comparison and a newcomer explainer, the "dagre-compatible default" decision above is **not** settled.
- 2026-11-01T19:23-08:00 — The "dagre-compatible default" decision is **superseded by [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md)** (Proposed): the default becomes `merfolk-layered`, bootstrapped from a Pele port and gated on a compound-graph bake-off, with dugong as an opt-in parity engine. The rest of this ADR stands.
- 2026-11-16T01:00-08:00 — **Superseded in full by [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md).** After the two-native decision ([ADR 0009](0009-two-native-implementations.md): Kotlin and Swift, no Rust), dugong cannot be used even as a parity engine. The body was trimmed so it no longer contradicts this History. The removed decision text said:
  - a `LayoutEngine` trait over the `merfolk.layout` ELK-JSON profile, with cancellation and budgets (replaced by 0007's plain layout function and planner);
  - a dagre-compatible default engine, `merfolk-layout-dagre`, built on dugong plus a port of Mermaid's dagre wrapper, with improved compound handling (replaced by the Pele port in 0007);
  - an optional EPL-2.0 ELK module, `merfolk-layout-elk`, with `layout: elk` falling back to dagre with a warning (replaced by the deferral of 19:00);
  - geometry-level parity with Mermaid as the goal (replaced by 0007's conformance contract);
  - arithmetic families ported from Mermaid's renderers; tidy-tree and force layouts later; declaration-order tie-breaking; hard limits (all carried into 0007).
  - The removed consequences were about the dagre default (bit-identity versus improved compound handling, vendoring dugong's ~22k lines) and about packaging the ELK module.
