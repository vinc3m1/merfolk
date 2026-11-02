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

- `docs/decisions/` — architecture decision records (ADRs), timestamped
- `docs/research/` — background research notes
