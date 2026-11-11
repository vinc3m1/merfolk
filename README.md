# merfolk

A cross-platform [Mermaid](https://mermaid.js.org) diagram rendering framework, built for **mobile UI** and **performance**.

> Status: research & design phase (started 2026-11-01). Nothing usable yet.

## Goals

- Render Mermaid diagrams natively on iOS, Android, and other platforms — no WebView, no JS engine required.
- Fast: low startup cost, low memory, smooth pan/zoom, incremental re-render.
- Modular and **incrementally adoptable**: use just the parser, just the layout, or the full native view.

## Layers (draft — see `docs/architecture.md`)

1. **Parser** — Mermaid text → typed AST / diagram model
2. **Model (IR)** — structured, serializable diagram representation
3. **Layout** — model + text metrics → positioned geometry
4. **Theme / style** — resolved visual styling
5. **Render** — geometry → draw commands / SVG / platform canvas
6. **View** — native iOS / Android / web components

## Docs

**Design docs** (all *Proposed*, awaiting owner review):

- [Platform strategy](docs/design/2026-11-01-platform-strategy.md): Rust core + native views; alternatives KMP, Swift core, dual native
- [Architecture](docs/design/2026-11-01-architecture.md): pipeline, public formats, text measurement, crates, milestones
- [Layout strategy](docs/design/2026-11-01-layout-strategy.md): layout primer, engine options, adaptive mobile layout
- [Theming and look](docs/design/2026-11-01-theming-and-look.md): tokens, looks, effects, graceful degradation

**Review** (advisory, 2026-11-10): [Design review](docs/design/2026-11-10-design-review.md): soundness verdict, defects to fix before code, critical API surfaces, system diagrams

**Decisions:** [`docs/decisions/`](docs/decisions/) (ADRs 0001–0007, timestamped)

**Research:** [`docs/research/`](docs/research/) (dated notes: mermaid internals, prior art, layout engines, core language, rendering/text, IR formats, merman, Pele, mobile layout, neo look)

## License

Licensed under either of

- Apache License, Version 2.0 ([LICENSE-APACHE](LICENSE-APACHE) or <https://www.apache.org/licenses/LICENSE-2.0>)
- MIT license ([LICENSE-MIT](LICENSE-MIT) or <https://opensource.org/licenses/MIT>)

at your option.

### Contribution

Unless you explicitly state otherwise, any contribution intentionally submitted for inclusion in the work by you, as defined in the Apache-2.0 license, shall be dual licensed as above, without any additional terms or conditions.
