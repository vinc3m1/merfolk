# 0006 — Mermaid compatibility target and conformance harness

- **Status**: Proposed
- **Date**: 2026-11-01T18:12-08:00
- **Design docs**: [architecture](../archive/design/2026-11-01-architecture.md) §9 · [native architecture](../design/2026-11-16-native-architecture.md) §6 · [layout strategy](../design/2026-11-01-layout-strategy.md) §8
- **Sources**: citation tags ([MI], [LE], [IR], …) are defined in the architecture design doc.

## Context

Mermaid changed its default layout, theme and look between v11 and v12. Output from the two versions will not match, so merfolk has to pin a version [MI TL;DR]. Mermaid has no AST/JSON spec. Its real spec is "grammar + db code + preprocess", and its parser `*.spec.js` files are the de facto grammar tests [MI §2, §8].

Mermaid ships about 2,150 MIT e2e `.mmd` fixtures. Their expected outputs are not in the repo, so we have to generate them [MI §7]. merman has 4,056 `.mmd` fixtures and 3,737 pinned SVGs, but per-file provenance has not been checked [MDD §4].

Popularity: flowchart ≫ sequence ≫ class ≈ ER ≈ state [MI §1].

## Decision

- **Pin Mermaid 12.2.0** (2026-10-13). Every golden file and Semantic Model records `baseline: mermaid@12.2.0`.
- **Family order:**
  1. flowchart;
  2. sequence;
  3. class, state and ER.

  Defer `-beta` diagrams, ZenUML and KaTeX.
- **Conformance harness** (`conformance/`):
  - **Recording.** Pinned mermaid 12.2.0 runs in headless Chromium with pinned fonts, `deterministicIds` and a fixed `handDrawnSeed`. For each fixture it records these oracles:
    1. accept/reject and config;
    2. **parse DB JSON** (`diagram.db`, `getData()`);
    3. **layout coordinates**, plus the browser-measured sizes;
    4. **SVG** and PNG.
  - **Comparison**, following the conformance contract in [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md):
    - **Language conformance, all families:** accept/reject, diagnostics, and the semantic model through its Mermaid-DB projection.
    - **Geometry conformance, only for families whose Mermaid maths is ported** (sequence, gantt, pie and the other arithmetic families): the layout is fed the recorded sizes and run without phone adaptations, and coordinates must match within ε.
    - **Graph families** (flowchart, class, state, ER, …) use merfolk's own layout. They are judged by quality metrics (crossings, bends, edge length, area, effective text size) and invariants, not by geometry diffs against Mermaid.
    - SVG/raster is only a loose final gate.
  - **Kotlin and Swift must agree.** Every fixture runs in both CI pipelines under the deterministic test text measurer.
- **Corpus.** Mermaid's ~2,150 MIT fixtures plus its parser specs are the **primary** corpus. merman's corpus is **secondary**, pending a provenance/licence check.
- **Fuzzing.** Per family in each language (Jazzer on the JVM, libFuzzer through SwiftPM), plus **differential accept/reject testing** against pinned mermaid in CI. Accept/reject must agree. Error text need not match.

## Consequences

- **Conformance is objective and per stage.** Replaying recorded sizes separates layout bugs from font differences [MI "Implications" §5].
- **The corpus also catches drift between the Kotlin and Swift implementations.** It does not prevent it.
- **Bumping the baseline is a deliberate project.** It means re-recording the oracles, and it may bring semantic-model majors (merman ADR-0011 [IR §1.12]).
- **The harness needs Node, Playwright and Chromium in CI**, but not in the shipped artifacts.
- **Graph layouts will not match mermaid.live.** No merfolk mode reproduces Mermaid's dagre or ELK geometry; the stance is "Mermaid semantics, merfolk geometry" [ADR 0007]. The v1 look follows Mermaid 12's default palette and sizes (the [theming doc](../design/2026-11-01-theming-and-look.md)).
- **Some mermaid behaviour stays undocumented.** The residuals (HTML labels, `themeCSS`, KaTeX) must be listed per family, with no fixture-specific hacks. That follows merman's ADR-0062 policy [MDD §1].

## Alternatives considered

- **Track mermaid `latest` continuously.** It is a moving target: the defaults, presets and BK alignment all changed across 12.0 → 12.2 [LE §5].
- **Target v11 semantics.** Most content in the wild was written for v10/v11, but v12 is what current hosts ship [MI "Implications" §1]. A `compat: v11` mode can come later.
- **Pixel or SVG diffing as the primary check.** Native fonts make it unreachable [RTV §1.1].
- **merman's corpus as primary.** It is larger, but its provenance has not been checked yet [MDD "Recommendation"].

## History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-16T01:05-08:00 — Revised; still Proposed. The engine pairing (the dagre engine against `layout: dagre`, the ELK module against the 12.2.0 default) is replaced by the conformance contract in [ADR 0007](0007-default-layout-engine-and-adaptive-policy.md): language conformance for all families, geometry conformance only where Mermaid's maths is ported, quality metrics for graph families. Added the Kotlin-against-Swift check. `cargo fuzz` becomes Jazzer and libFuzzer after [ADR 0009](0009-two-native-implementations.md). Dropped the `lite` build flavour from the family order.
