# 0004 — Layered architecture, public formats, theme split and text measurement

- **Status**: Proposed
- **Date**: 2026-11-01T18:12-08:00
- **Design doc**: [docs/design/2026-11-01-architecture.md](../design/2026-11-01-architecture.md) §3–§7
- **Sources**: citation tags ([MI], [LE], [IR], …) are defined in the design doc.

## Context

Hosts must be able to adopt merfolk one layer at a time, whether that is just the parser, the parser plus layout, or a full native view [PS §2]. No existing standard covers every boundary. Each Mermaid family needs its own semantic model. ELK JSON is the closest de-facto format for compound-graph geometry. The display list is the only positioned output that every family shares [IR TL;DR]. Text sizes must be known before layout, so theme cannot sit entirely after layout [IR §5.1]. A dark/light switch should not relayout [RTV TL;DR]. ADR 0003 (Proposed) fixes a Rust core and a chunky FFI with no callbacks.

## Decision

- **Pipeline:** Source → Syntax (CST) → Semantic Model → Layout input → Positioned Layout → Scene → native view. Each stage's output is a documented format.
  - **Syntax:** a rowan-style CST that is lossless, error-tolerant and spanned. **Internal and unstable.**
  - **Semantic Model** (`merfolk.<family>`): typed, per family, with source spans and LSP-style diagnostics. **Public and versioned.** It has an optional Mermaid-DB-compatible JSON projection where that is cheap.
  - **Layout input:**
    - Graph families (flowchart, class, state, ER, requirement, architecture, mindmap) build a **Layout Graph** (`merfolk.layout`) that is a documented **ELK JSON profile**: compound nodes, ports, measured label sizes and absolute coordinates.
    - Other families use family-specific layout code.
  - **Positioned Layout:** the same profile with geometry filled in. **Public** for graph families.
  - **Scene** (`merfolk.scene`): the universal positioned output, and the **renderer conformance contract**. **Public and versioned.** It is a flat op stream plus side tables: paths, strokes, paint *tokens*, text runs with line boxes, and a semantic element table (id, kind, bounds, hit shape, a11y label and order, click action, source span). FlatBuffers is the hot path, with a JSON mirror for debug and export.
  - **Native views:** SwiftUI/UIKit (CoreGraphics + CoreText) and Compose/View (Canvas). Later: CMP, TS Canvas/SVG and a Flutter painter.
- **Versioning:**
  - Every format has a `format` + `version` envelope. Readers ignore unknown fields, and enums are open. The library ships `upgrade()` migrations.
  - Rust types are the source of truth, and JSON Schema is generated with schemars.
- **Theme split:**
  - *Metric style* (font, padding, spacing, wrap width, shape, `look`) feeds measurement and layout, and is part of the cache key.
  - *Paint style* (colours, dash, opacity) is resolved from tokens at draw time, so a dark/light switch is a repaint.
  - Port Mermaid's built-in themes and khroma's derivation exactly.
  - `classDef`, `style` and `linkStyle` become token overrides.
- **Text measurement** is a pluggable service that runs as a **resumable two-phase batch**: deduplicated requests → host measures → core resumes, with further rounds when needed (sequence notes). The protocol is `merfolk.measure`.
  - There are three providers: platform (CoreText, `StaticLayout`/`TextMeasurer`), deterministic and font-agnostic (golden tests and fallback), and an embedded shaper (Parley/skrifa/HarfRust) behind `text-embedded`.
  - Measured lines are carried into the scene, so renderers never re-wrap.
  - We borrow merman's operation taxonomy and the ADR-0086 lesson (no vendored font tables), but not its synchronous callback.

## Consequences

- Every prefix of the pipeline is usable on its own. The ELK profile gives "bring your own layout/positions" and Excalidraw, draw.io and React Flow exports [IR §5.1].
- There are three public format families to keep stable: semantic, layout and scene, plus measure and theme. Each needs schemas, migrations and fixtures.
- Renderers stay small (≈1–2k LOC each, est. [RTV §2.1]) and do not need CSS. Per-element a11y and hit-testing come from the element table.
- A measurer fingerprint goes into every cache key and snapshot. Platform measurement makes golden output device-dependent, so CI uses the deterministic measurer.
- Grammar refactors stay free because the CST is unstable.

## Alternatives considered

- **Adopting Mermaid `LayoutData`** as the IR. It is unversioned, CSS-stringly and has an `any` index, so we keep it as a compat adapter only [IR §1.9].
- **A public CST/AST.** It would freeze the grammar internals. merman's ADR-0010 rejected it for the same reason [IR §1.12].
- **Resolved colours in the scene** [IR §4.3]. Every theme switch would then mean a rebuild. Tokens plus a core-resolved palette keep renderers CSS-free.
- **A synchronous per-label callback** (merman). It needs re-entrant FFI, causes `BUSY` on concurrency and costs one crossing per label [MDD §2].
- **JSON or UniFFI records for the scene hot path.** Both are the costliest options to marshal [PS §6].

## History

- 2026-11-01T18:12-08:00 — Proposed.
