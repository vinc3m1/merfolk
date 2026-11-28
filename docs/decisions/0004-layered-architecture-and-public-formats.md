# 0004 — Layered pipeline, stability tiers, theme split and text measurement

- **Status**: Proposed
- **Date**: 2026-11-01T18:12-08:00
- **Design docs**: [native architecture](../design/2026-11-16-native-architecture.md) §3, §4, §9 · [theming and look](../design/2026-11-01-theming-and-look.md) §3 · [architecture](../archive/design/2026-11-01-architecture.md) §3
- **Depends on**: [ADR 0009](0009-two-native-implementations.md) (two native implementations, Kotlin and Swift)

## Context

Hosts must be able to stop at any stage, for example parse only for a linter, or go all the way to a native view. Each Mermaid family needs its own semantic model. Text sizes must be known before layout, so theme cannot sit entirely after layout. A dark/light switch should not relayout.

merfolk is written twice, in Kotlin and in Swift, with no shared binary [ADR 0009]. Stages talk through in-process types, not bytes across a native boundary. The first-party views ship in the same package as the core, so there is no outside consumer of the inner stages to protect [design review §4].

## Decision

- **Pipeline:** source → parse (diagnostics; strict and lenient modes) → semantic model → plan and measure text → layout → scene → native view. Kotlin and Swift use the same stages, names and shapes, so fixes port line by line.
  - **Graph families** (flowchart, class, state, ER, …) build an internal layout graph for the shared layout engine. **Other families** compute geometry in family code.
  - **Scene:** an immutable in-memory object holding draw operations grouped by element, colours, text runs with measured lines, and an element table (id, kind, bounds, hit shape, accessibility label and order, click action, source range).
- **Stability tiers** instead of versioned public formats:
  - *Stable* (semantic versioning from 1.0): the views, the entry API, diagnostics and element ids.
  - *Preview* (public, may change in a minor release): the semantic model and the text-measurer interface.
  - *Internal:* the layout graph, the layout engine, the planner and the scene.
  - **JSON forms** of diagnostics, model, layout and scene are written by test code for the shared conformance corpus, with fixed rounding and key order. They are a test format, not an interchange format: no envelopes, migrations or generated schemas.
- **Theme split: three tiers**, as defined in the theming doc §3.
  - *Metric* tokens (font, padding, spacing, wrap width) feed measurement and layout.
  - *Geometry* tokens (radius, stroke width, shadow offset, arrowhead margins and **dash patterns**) rebuild the scene from the cached layout. Dash is geometry because the scene builder lays the pattern along the shortened edge.
  - *Paint* tokens (colours, opacity) only repaint, so a dark/light switch never relayouts.
  - Precedence, the Mermaid theme ports and `classDef` handling are in the theming doc.
- **Text measurement** is an in-process interface. The core sends one deduplicated batch per render; the adaptive planner may re-measure.
  - Two measurers: the platform one (CoreText, `StaticLayout`) and a deterministic test measurer with identical numbers in Kotlin and Swift.
  - Font scaling belongs to the measurer, and its fingerprint is part of the cache key.
  - Measured lines are carried into the scene, so renderers never re-wrap.

## Consequences

- Each stage can be tested on its own through the corpus.
- Only the stable tier has to stay compatible. Everything below the model can change without a migration.
- Exports that want positioned geometry (Excalidraw, draw.io, React Flow) need an adapter later; there is no public layout format to hand out.
- Renderers stay small (≈1–2k LOC each, est.) and do not need CSS. Per-element accessibility and hit-testing come from the element table.
- Platform measurement makes output device-dependent, so CI uses the test measurer. Kotlin and Swift output is identical only under it.

## Alternatives considered

- **Public, versioned formats for every stage** (this record's 2026-11-01 text): format envelopes, `upgrade()` migrations, generated JSON Schema, an ELK-JSON layout profile and a FlatBuffers scene. Dropped: no outside consumer needs them yet, and they were costly to keep stable [design review §4].
- **Adopting Mermaid `LayoutData`** as the internal model. It is unversioned, CSS-stringly and has an `any` index.
- **A public syntax tree.** It would freeze the grammar internals. merman's ADR-0010 rejected it for the same reason.
- **One resolved palette in the scene.** Every theme switch would then mean a rebuild.

## History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-16T01:05-08:00 — Revised after [ADR 0009](0009-two-native-implementations.md); still Proposed. Title changed from "Layered architecture, public formats, theme split and text measurement".
  - The layered pipeline holds. Public formats with versions and migrations, the ELK-JSON layout profile, the FlatBuffers scene, the `merfolk.measure` protocol, the Rust-type source of truth and the embedded Rust text shaper are dropped. They are replaced by the stability tiers of the native architecture doc.
  - The two-tier theme split becomes three tiers. Dash moves from paint to geometry, matching the theming doc.
  - Text measurement is an in-process batch call, not a resumable two-phase job.
  - The alternatives about the native boundary (per-label callbacks, JSON or UniFFI records for the scene) no longer apply and were removed.
