# Architecture: layers, public formats, layout and conformance

- Date: 2026-11-01T18:12-08:00
- Status: Proposed — awaiting owner review
- Authors: coordinator + writing subagent
- ADRs: [0004 — Layered architecture and public formats](../decisions/0004-layered-architecture-and-public-formats.md) · [0005 — Layout engine strategy and ELK licensing](../decisions/0005-layout-engine-strategy-and-elk-licensing.md) · [0006 — Mermaid compatibility target and conformance](../decisions/0006-mermaid-compatibility-target-and-conformance.md)
- Builds on: [0003 — Core language and platform strategy](../decisions/0003-core-language-and-platform-strategy.md) (Proposed) and its [design doc](2026-11-01-platform-strategy.md)

**Sources.** Every number is tagged with where it comes from. Research notes are in `docs/research/`:

| Tag | Source |
|---|---|
| [MI] | `2026-11-01-mermaid-internals.md` |
| [PA] | `2026-11-01-prior-art.md` |
| [LE] | `2026-11-01-layout-engines.md` |
| [CLB] | `2026-11-01-core-language-and-bindings.md` |
| [RTV] | `2026-11-01-rendering-text-and-views.md` |
| [IR] | `2026-11-01-ir-and-interchange-formats.md` |
| [MDD] | `2026-11-01-merman-deep-dive.md` |
| [PS] | `docs/design/2026-11-01-platform-strategy.md` |

"(proposed threshold)" marks a pass/fail number this doc introduces, which the owner can tune. "(est.)" marks an estimate from the notes.

---

## 1. Summary

merfolk is a pipeline of six stages. Each stage's output is a documented format, so a host can adopt any prefix of the pipeline: just the parser, parser plus layout, or everything through a native view [PS §2, IR §5.1].

```
Mermaid source ─► Syntax (CST) ─► Semantic Model ─► Layout input ─► Positioned Layout ─► Scene ─► Native view
                  internal         public            graph families:   public (graph        public,   SwiftUI/UIKit,
                                   per family        ELK-JSON profile  families only)       renderer  Compose/View,
                                                     others: family                         contract  later CMP/TS/Flutter
                                                     code
                           ▲ metric style + text metrics (two-phase batch)        ▲ paint tokens resolved at draw time
```

The rest of this doc covers:

- the formats and their versioning (§3–§4);
- a tiny flowchart traced through every public stage (§5);
- the theme split (§6), text measurement (§7) and layout engines (§8);
- the compatibility target and the conformance harness (§9);
- the crate and package structure (§10–§11), resource limits (§12) and milestones (§13).

These sections assume ADR 0003, a Rust core with native views. The formats themselves are language-neutral. They would survive a fall back to option (f) [PS §3.5].

## 2. Constraints that shape the architecture

- **Native iOS and Android apps come first.** KMP/CMP hosts are a planned second wave. Web, Flutter and RN come later. The Kotlin API and the scene must not assume Android-only Kotlin [PS §11a].
- **Size.** The `lite` flavour (flowchart, sequence, class, state, ER) is ≤ 1.2 MB arm64 `.so` and iOS delta. `full` is ≤ 2.5 MB. WASM is ≤ 350 / 800 KB gzip [PS §7].
- **The FFI is chunky.** About 3–5 synchronous entry points, no JVM callbacks, and text measurement as a resumable batch [PS §5.2].
- **Untrusted input.** Sources come from users and LLMs, and they may be streamed token by token [PS §2, RTV §3.3].
- **The wedge is the view layer.** That means per-element accessibility, hit-testing and streaming-safe rendering. No existing mobile library exposes these [PA §5, PS §3.4].

## 3. Layers and formats

| # | Stage | Format id | Tier | Encoding | Produced by → consumed by |
|---|---|---|---|---|---|
| 1 | Syntax (CST) | — | **internal / unstable** | Rust API, debug dump | `merfolk-syntax` → family lowering |
| 2 | Semantic Model | `merfolk.<family>` | **public, versioned per family** | JSON + JSON Schema; UniFFI records | family crate → layouters, tools, linters, editors |
| 2a | Diagnostics | `merfolk.diagnostics` | public | LSP-shaped JSON | every stage |
| 2b | Mermaid-DB projection | `merfolk.compat.mermaid-db` | adapter, best-effort | JSON | semantic model → conformance diffing |
| 3 | Layout Graph (graph families) | `merfolk.layout` | **public** | ELK JSON profile | family layouter → `LayoutEngine` |
| 4 | Positioned Layout (graph families) | `merfolk.layout` | **public** | same profile, with geometry | `LayoutEngine` → scene builder, exporters |
| 5 | Scene | `merfolk.scene` | **public, versioned; renderer conformance contract** | FlatBuffers (hot path) + JSON mirror | scene builder → native renderers, SVG export |
| — | Measurement protocol | `merfolk.measure` | public (hosts implement it) | FlatBuffers/struct-of-arrays + JSON mirror | core ⇄ host measurer |
| — | Theme | `merfolk.theme` | public input | JSON (Mermaid `themeVariables`-compatible + tokens) | host/source → `merfolk-theme` |
| 6 | Native view | — | code, not a format | Swift / Kotlin | scene → pixels, a11y, hit-testing |

### 3.1 Syntax (CST): internal

- A hand-written lexer with modes per family feeds a recursive-descent parser. The parser builds a rowan-style lossless CST with `ERROR` nodes and missing tokens, and typed AST views sit on top [IR §3.2].
- Spans are `[start, end)` UTF-8 byte offsets. A `LineIndex` converts them to line/column and UTF-16 for LSP, Swift and Kotlin [IR §3.2].
- Mermaid documents are typically < 10 KB. Full reparse per edit is expected to take well under 1 ms (est., to be benchmarked), so incremental reparse is not a core requirement [IR §3.2].
- The CST is exposed in Rust but marked unstable and never serialized as a versioned format. merman's ADR-0010 made the same call: "Grammar ASTs internal" [IR §1.12].
- We do not write a tree-sitter grammar. We point editors at merman's `tree-sitter-mermaid` 0.3.1 (MIT, 37 families) [IR §3.2].
- The preprocess stage is ported exactly: CRLF, the frontmatter scanner, `%%{init}%%` directives, `%%` comments, `#entity;` encoding and attribute-quote rewriting [MI §2, "Implications" §3].

### 3.2 Semantic Model: public, per family

- There is one typed model per family. Families share only common atoms: `Label` (text/markdown runs), `Span`, `ClassRef`, `Link`/`ClickAction`, `Accessibility` and `Diagnostic` [IR "Implications" §1].
- The model holds `classDef`, `style`, `linkStyle`, `click`, `accTitle`/`accDescr` and frontmatter config as *unresolved* references. Theme resolution happens later (§6) [IR §5.1].
- Spans sit on every entity: the definition site plus all reference sites. They enable "tap a node → jump to source" [IR §3.2].
- **Lenient mode** renders a partial model plus `diagnostics[]` (`span`, `severity`, `code`, `message`, `related[]`). It is opt-in, so strict accept/reject still matches Mermaid. This serves streaming chat [IR §3.2, RTV §3.3].
- There is a best-effort **Mermaid-DB projection** where it is cheap. It mirrors `FlowDB`'s vertices, edges, classes and subgraphs [MI §4], and lets the harness diff against `diagram.db` dumps (§9). merman does the same as "compat JSON" [IR §1.10].
- Stability is per family, from that family's 1.0. As in merman's ADR-0011, a Mermaid-baseline upgrade may force a major version [IR §1.12].

### 3.3 Layout input

- **Graph-shaped families** build a generic **Layout Graph** that is a documented profile of **ELK JSON**. The families are flowchart, class, state, ER, requirement, architecture and mindmap.
  - The profile covers compound nodes (`children`), ports, labels with *measured* sizes, extended edges with `sections`, and `shapeCoords`/`edgeCoords` = `ROOT` for absolute coordinates [IR §1.2, §5.3].
  - It gives "bring your own layout" for free: elkjs on the web, ELK Java on the JVM [IR §1.2].
  - merfolk metadata lives in `ext.merfolk`. Whether elkjs preserves unknown keys is unverified, so the adapter keeps an id-keyed side table as a fallback [IR §5.3, §6].
- **Other families** compute geometry directly in family code: sequence, gantt, timeline, gitGraph, pie, xychart, quadrant, kanban, packet and so on. This is "arithmetic over text sizes" [LE TL;DR, §1]. These families have no public intermediate layout format. The Scene is their positioned output [IR TL;DR].

### 3.4 Positioned Layout: public for graph families

- This is the same `merfolk.layout` document with `x`, `y`, `width` and `height` filled in on nodes, labels and clusters, and `sections` (start, end, bend points) on edges [IR §5.1 item 6].
- It enables three uses:
  - layout-only use;
  - "bring your own positions" into merfolk's scene builder;
  - exports to Excalidraw, draw.io and React Flow [IR §5.1].

### 3.5 Scene: public, the renderer contract

The scene is the universal positioned output for every family [IR §5.1 item 7]. It is a **flat op stream plus side tables**, not an SVG DOM [RTV TL;DR, "Implications" §4]:

- **Ops:** `PushGroup{element, transform, opacity, clip}` / `PopGroup`, `FillPath`, `StrokePath`, `Rect{radii}`, `Ellipse`, `Text{run}` and `Image`.
- **Side tables:**
  - shared `paths` (absolute M/L/Q/C/Z);
  - `strokes` (width, cap, join, dash, phase, hairline);
  - `paints`: theme **tokens**, not colours (§6);
  - `texts`: styled spans, line boxes with baselines, alignment;
  - `images`;
  - the **semantic element table**: id, kind, bounds, hit shape, a11y label and order, parent, click action, tooltip, source span and op range.
- **The core expands** markers and arrowheads, RoughJS strokes and arcs into plain paths, as usvg does [RTV §5.1]. Text stays text. It is never outlined into glyphs, which keeps it selectable and accessible [PA "Avoid"].
- **Encoding:**
  - FlatBuffers is the hot path: zero-copy as a DirectByteBuffer on Android, `UnsafeRawBufferPointer` on Swift, and a `Uint8Array` on web [PS §6].
  - A JSON mirror serves debug and export.
  - Ops are encoded as a tagged table, not FlatBuffers unions, because unions are awkward to evolve [IR §4.1].
- **Core services over the scene:** `hit_test(point) -> ElementId` (R-tree via `rstar`, a ~22 pt edge tolerance, priority node > edge label > edge > cluster), `visible_elements(rect)`, `accessibility_tree()` (rank order, outline text) and `estimated_size(source)` [RTV §3.2, "Implications" §5].
- **The scene is immutable and `Send + Sync`.** It is cached by `hash(source, metric style, font scale, measurer fingerprint, engine fingerprint, width bucket)`, with a synchronous peek so cached diagrams draw on the first frame [RTV §3.3, PS §6]. The engine fingerprint is this doc's addition.
- **`click` is data.** It is never executed. The host gets `onElementTap(element, clickAction?)` [RTV §3.2].

## 4. Versioning policy (all public formats)

From [IR §4.3–4.4]:

1. **Envelope:** `{"format": "merfolk.<layer>[.<family>]", "version": "MAJOR.MINOR", ...}`. Each format has its own semver, decoupled from crate versions. The Semantic Model also records `"baseline": "mermaid@12.2.0"`. The FlatBuffers scene carries a file identifier plus `format_major`/`format_minor` fields in its root table.
2. **Minor** releases are additive only. **Major** releases ship `upgrade(doc) -> doc` migrations for at least N−1 majors, with per-family migration sequences in the style of tldraw [IR §4.2].
3. **Readers ignore unknown fields.** Enums are open: unknown variants decode to `Unknown(String)`, so Swift and Kotlin exhaustive enums do not crash.
4. **Extensions** go under a namespaced `ext` key on any entity. Vendors never add top-level keys.
5. **Ids** are strings. User ids are kept verbatim, and generated ids are deterministic (`"A->B#0"`). That makes diffing, animation and stable a11y focus possible.
6. **Units** are logical px, y-down, with the origin at the top left.
7. **Rust types are the source of truth**, restricted to a portable serde subset: internally tagged enums, no `flatten` or `untagged`, and `camelCase`. JSON Schema is generated with **schemars** 1.x into `spec/schemas/`, and CI validates the golden fixtures against it [IR §4.4]. TS, Swift and Kotlin model types are optional generated packages (typeshare/specta/quicktype). UniFFI is used for the API, and a byte buffer carries the scene [IR §4.4].

## 5. Worked example: a tiny flowchart at each public stage

Adapted from [IR §5.3]. Sizes and colours are illustrative.

**Source** (71 bytes)
```mermaid
flowchart LR
  A[Start] -->|go| B(End)
  subgraph G[Group]
    B
  end
```

**Semantic Model** (`merfolk.flowchart`)
```json
{
  "format": "merfolk.flowchart", "version": "0.1", "baseline": "mermaid@12.2.0",
  "direction": "LR",
  "nodes": [
    { "id": "A", "shape": "rect",  "label": { "kind": "text", "text": "Start" },
      "defSpan": [15, 23], "refSpans": [[15, 23]] },
    { "id": "B", "shape": "round", "label": { "kind": "text", "text": "End" },
      "parent": "G", "defSpan": [32, 38], "refSpans": [[32, 38], [63, 64]] }
  ],
  "edges": [
    { "id": "A->B#0", "source": "A", "target": "B", "stroke": "normal", "start": "none", "end": "arrow",
      "label": { "kind": "text", "text": "go" }, "span": [15, 38] }
  ],
  "subgraphs": [ { "id": "G", "title": { "kind": "text", "text": "Group" }, "direction": null, "span": [41, 70] } ],
  "classDefs": {}, "classAssignments": [], "styles": [], "links": [],
  "accessibility": { "title": null, "description": null },
  "diagnostics": []
}
```

**Measurement round** (`merfolk.measure`). There are four deduplicated requests. The host answers all of them in one crossing:
```json
{ "format": "merfolk.measure", "version": "0.1", "round": 0,
  "styles":   [{ "id": 0, "family": ["trebuchet ms", "verdana", "arial", "sans-serif"], "size": 14, "weight": 400 }],
  "requests": [{ "id": 0, "text": "Start", "style": 0, "maxWidth": 200, "wrap": "word", "op": "nodeLabel" },
               { "id": 1, "text": "End",   "style": 0, "maxWidth": 200, "wrap": "word", "op": "nodeLabel" },
               { "id": 2, "text": "go",    "style": 0, "maxWidth": 200, "wrap": "word", "op": "edgeLabel" },
               { "id": 3, "text": "Group", "style": 0, "maxWidth": null, "wrap": "none", "op": "clusterTitle" }] }
```
```json
{ "format": "merfolk.measure", "version": "0.1", "round": 0, "measurer": "ios.coretext/1#9f3a",
  "results": [{ "id": 0, "w": 34, "h": 17, "ascent": 13, "descent": 4, "lines": [{ "range": [0, 5], "w": 34 }] },
              { "id": 1, "w": 26, "h": 17, "ascent": 13, "descent": 4, "lines": [{ "range": [0, 3], "w": 26 }] },
              { "id": 2, "w": 16, "h": 17, "ascent": 13, "descent": 4, "lines": [{ "range": [0, 2], "w": 16 }] },
              { "id": 3, "w": 40, "h": 17, "ascent": 13, "descent": 4, "lines": [{ "range": [0, 5], "w": 40 }] }] }
```

**Layout Graph** (`merfolk.layout`, ELK JSON profile; sizes measured, no positions)
```json
{
  "format": "merfolk.layout", "version": "0.1", "id": "root",
  "layoutOptions": { "elk.direction": "RIGHT", "elk.json.shapeCoords": "ROOT", "elk.json.edgeCoords": "ROOT" },
  "children": [
    { "id": "A", "width": 70, "height": 40, "labels": [{ "text": "Start", "width": 34, "height": 17 }],
      "ext": { "merfolk": { "semantic": "node:A", "shape": "rect", "order": 0 } } },
    { "id": "G", "labels": [{ "text": "Group", "width": 40, "height": 17 }],
      "layoutOptions": { "elk.padding": "[top=30,left=20,bottom=18,right=20]" },
      "ext": { "merfolk": { "semantic": "subgraph:G", "titleBand": 22, "order": 2 } },
      "children": [
        { "id": "B", "width": 60, "height": 40, "labels": [{ "text": "End", "width": 26, "height": 17 }],
          "ext": { "merfolk": { "semantic": "node:B", "shape": "round", "order": 1 } } } ] }
  ],
  "edges": [
    { "id": "A->B#0", "sources": ["A"], "targets": ["B"], "labels": [{ "text": "go", "width": 16, "height": 17 }],
      "ext": { "merfolk": { "semantic": "edge:A->B#0", "curve": "basis", "order": 0 } } }
  ]
}
```
`order` is the model-order tie-breaker (§8.4).

**Positioned Layout** (same schema, geometry filled in, absolute coordinates)
```json
{
  "format": "merfolk.layout", "version": "0.1", "id": "root", "width": 238, "height": 112,
  "children": [
    { "id": "A", "x": 8, "y": 46, "width": 70, "height": 40,
      "labels": [{ "text": "Start", "x": 26, "y": 57.5, "width": 34, "height": 17 }] },
    { "id": "G", "x": 130, "y": 8, "width": 100, "height": 96,
      "labels": [{ "text": "Group", "x": 160, "y": 11, "width": 40, "height": 17 }],
      "children": [
        { "id": "B", "x": 150, "y": 46, "width": 60, "height": 40,
          "labels": [{ "text": "End", "x": 167, "y": 57.5, "width": 26, "height": 17 }] } ] }
  ],
  "edges": [
    { "id": "A->B#0", "sources": ["A"], "targets": ["B"],
      "sections": [{ "id": "s0", "startPoint": { "x": 78, "y": 66 }, "endPoint": { "x": 150, "y": 66 },
                     "bendPoints": [], "incomingShape": "A", "outgoingShape": "B" }],
      "labels": [{ "text": "go", "x": 106, "y": 57.5, "width": 16, "height": 17 }] }
  ]
}
```

**Scene** (`merfolk.scene`, JSON mirror of the FlatBuffers encoding)

This differs from [IR §5.3] in three ways:
- the ops are a flat stream, not nested;
- paints are tokens, not resolved colours;
- there is an element table.

```json
{
  "format": "merfolk.scene", "version": "0.1", "size": { "w": 238, "h": 112 },
  "measurer": "ios.coretext/1#9f3a",
  "fonts":   [{ "family": ["trebuchet ms", "verdana", "arial", "sans-serif"], "size": 14, "weight": 400 }],
  "paints":  [{ "token": "clusterBkg" }, { "token": "clusterBorder" }, { "token": "titleColor" },
              { "token": "lineColor" }, { "token": "edgeLabelBackground" },
              { "token": "mainBkg" }, { "token": "nodeBorder" }, { "token": "nodeTextColor" }],
  "strokes": [{ "width": 1 }, { "width": 2, "cap": "butt" }],
  "paths":   [[["M", 78, 66], ["L", 140, 66]],
              [["M", 150, 66], ["L", 140, 61], ["L", 140, 71], ["Z"]]],
  "texts":   [{ "text": "Group", "font": 0, "paint": 2, "align": "center", "lines": [{ "range": [0, 5], "x": 180, "baseline": 24, "w": 40 }] },
              { "text": "go",    "font": 0, "paint": 7, "align": "center", "lines": [{ "range": [0, 2], "x": 114, "baseline": 70, "w": 16 }] },
              { "text": "Start", "font": 0, "paint": 7, "align": "center", "lines": [{ "range": [0, 5], "x": 43,  "baseline": 70, "w": 34 }] },
              { "text": "End",   "font": 0, "paint": 7, "align": "center", "lines": [{ "range": [0, 3], "x": 180, "baseline": 70, "w": 26 }] }],
  "ops": [
    { "op": "push", "el": 0 },
    { "op": "rect", "x": 130, "y": 8, "w": 100, "h": 96, "r": 0, "fill": 0, "stroke": [1, 0] },
    { "op": "text", "run": 0 },
    { "op": "pop" },
    { "op": "push", "el": 1 },
    { "op": "strokePath", "path": 0, "paint": 3, "stroke": 1 },
    { "op": "fillPath", "path": 1, "paint": 3 },
    { "op": "rect", "x": 106, "y": 57.5, "w": 16, "h": 17, "fill": 4 },
    { "op": "text", "run": 1 },
    { "op": "pop" },
    { "op": "push", "el": 2 },
    { "op": "rect", "x": 8, "y": 46, "w": 70, "h": 40, "r": 0, "fill": 5, "stroke": [6, 0] },
    { "op": "text", "run": 2 },
    { "op": "pop" },
    { "op": "push", "el": 3 },
    { "op": "rect", "x": 150, "y": 46, "w": 60, "h": 40, "r": 5, "fill": 5, "stroke": [6, 0] },
    { "op": "text", "run": 3 },
    { "op": "pop" }
  ],
  "elements": [
    { "id": 0, "key": "subgraph:G", "kind": "cluster", "bounds": [130, 8, 100, 96], "hit": { "rect": [130, 8, 100, 96] },
      "ops": [0, 4], "label": "Group", "a11yOrder": 2, "span": [41, 70] },
    { "id": 1, "key": "edge:A->B#0", "kind": "edge", "from": 2, "to": 3, "bounds": [78, 57.5, 72, 17],
      "hit": { "polyline": [[78, 66], [150, 66]], "tolerance": 22 }, "ops": [4, 10], "label": "go", "span": [15, 38] },
    { "id": 2, "key": "node:A", "kind": "node", "shape": "rect", "bounds": [8, 46, 70, 40], "hit": { "rect": [8, 46, 70, 40] },
      "ops": [10, 14], "label": "Start", "a11yOrder": 0, "span": [15, 23], "click": null },
    { "id": 3, "key": "node:B", "kind": "node", "shape": "round", "parent": 0, "bounds": [150, 46, 60, 40],
      "hit": { "rect": [150, 46, 60, 40] }, "ops": [14, 18], "label": "End", "a11yOrder": 1, "span": [32, 38], "click": null }
  ]
}
```

At draw time the renderer asks the core for a **resolved palette**, for example `default` → `mainBkg #ECECFFFF`, `nodeBorder #9370DBFF`, `clusterBkg #FFFFDEFF`, `clusterBorder #AAAA33FF`, `lineColor #333333FF`, `edgeLabelBackground #E8E8E8CC`. Switching to `dark` swaps the palette and repaints. The scene and the layout are untouched. Renderers never parse CSS. That keeps the intent of [IR §4.3 item 6], with the colours moved into the palette.

## 6. Theme: metric style vs paint style

[IR §5.1 item 3, RTV TL;DR]

| | Metric style | Paint style |
|---|---|---|
| Fields | font family/size/weight/italic, line height, padding, spacing, wrap width, min sizes, shape, `look` (neo and classic differ in padding and radii [MI §5]) | fill, stroke colour, stroke dash, opacity, text colour |
| Consumed by | text measurement and layout | renderer, at draw time |
| Cache | **part of the layout/scene cache key** | excluded from the key; a change is a **repaint** |

- **Built-in themes.** Port Mermaid's 11 built-in themes and each theme's `updateColors()` derivation. About 220 `themeVariables` are derived from a few seeds [MI §5].
- **khroma.** Port its HSL math (`adjust`, `darken`, `lighten`, `invert`, `isDark`) exactly, so colours match. khroma is MIT [MI §5, "Implications" §7].
- **Token names** are Mermaid's `themeVariables` names (`mainBkg`, `nodeBorder`, `lineColor`, …) plus merfolk-only tokens such as high-contrast variants [IR §5.1, RTV §6.2].
- **Repaint-only theme switching** works for theme pairs that share metric style, for example `default`/`dark` and `neo`/`neo-dark`. Switching `look` is a relayout.
- **`classDef` / `style` / `linkStyle`** become **token overrides** on the affected elements. A value like `fill:#f96` defines a scoped token whose value is a literal. As in Mermaid, it does not adapt to dark mode by default [RTV §5.2]. Metric properties in those statements (`font-size`, `font-weight`) go into metric style.
- **The cascade** supports `fill`, `stroke`, `stroke-width`, `stroke-dasharray`, `color`, `font-*` and `opacity`. `themeCSS`, arbitrary selectors and `@keyframes` produce warnings and are not applied [MI "Implications" §7].
- **The Theme input format** is `merfolk.theme`: Mermaid `themeVariables`-compatible JSON plus tokens [IR §5.2]. Precedence: a host override, then source frontmatter or `%%{init}%%`, then the platform default that matches the colour scheme [RTV §6.2].

## 7. Text measurement

**Principle: measure with what you draw with** [RTV TL;DR]. Text measurement is a pluggable service, not a layer [IR §5.1 item 4].

### 7.1 Protocol: a resumable two-phase batch

[RTV §1.4, PS §5.2]

1. `Job.step()` collects every measurable item and returns `NeedsMeasurement(requests)`. Requests are deduplicated by `(text spans, style key, max_width, wrap)`.
2. The host measures the whole batch on its own thread or queue: CoreText, `StaticLayout`/`TextMeasurer`, and later Canvas `measureText` or `TextPainter`.
3. `Job.provide(results)` hands the results back, and the core continues layout.
4. **Sequence notes**, and other widths known only after a first pass, yield further rounds. Each round is one FFI crossing.
5. `Done(scene)` ends the job.

Font scaling (Dynamic Type, Android's nonlinear `sp`) is resolved by the host into concrete point sizes before it answers [RTV "Implications" §2]. Requests and responses are pure data, so a recorded response file is a deterministic fixture [RTV §1.4].

### 7.2 What we borrow from merman, and what we don't

- **Borrowed:**
  - the **operation taxonomy**: request kinds such as node label, edge label and cluster title, plus phase. merman collapsed 19 browser-shaped operations into its v1 protocol [MDD §2, RTV §1.1]. We carry an `op` field and trim the set to the families we ship;
  - the request/result shapes;
  - the **ADR-0086 lesson**: a host result is authoritative, a missing or failed result falls back to the deterministic measurer *for that request*, and **no vendored font tables**, because matching tables "did not prove … the same fonts" [RTV §1.1, §1.2].
- **Not borrowed:** the synchronous per-label callback. It forces `BUSY` on concurrent use, and so one engine per worker thread [MDD §2, PS §5.2].

### 7.3 Implementations

| Measurer | Where | Notes |
|---|---|---|
| Platform | iOS CoreText; Android `StaticLayout`/`TextMeasurer`; later web Canvas and Flutter `TextPainter` | The default in apps. Dynamic Type, emoji, CJK/RTL and fallback come free [RTV §1.2] |
| Deterministic | `merfolk-text`, always built | Font-agnostic advance heuristic for golden tests and CI. Also the fallback when a request goes unanswered [RTV §1.5, MDD §2] |
| Embedded | `merfolk-text`, feature `text-embedded` (Parley + fontique + HarfRust + skrifa) | Headless SVG/PDF/PNG export. Off by default because ICU4X data may cost 5–15 MB (uncertain) [RTV §1.3] |

- **Measured lines go into the scene.** Each `TextRun` carries line byte-ranges, widths and baselines, and renderers draw lines as given. **Renderers never re-wrap** [IR §5.1 item 4].
- **Every measurer has a fingerprint** (engine, font set, scale, version). It is part of every cache key and every snapshot [RTV §1.5].
- **Performance target:** a 200-label measurement round trip in under 5 ms on mid-range Android [RTV "Implications" §9a]. Spike S3 measures it [PS §10].

## 8. Layout engines

### 8.1 The `LayoutEngine` trait

```rust
pub trait LayoutEngine: Send + Sync {
    fn id(&self) -> &'static str;            // "dagre", "elk.layered", later "tidy-tree", "fcose"
    fn fingerprint(&self) -> u64;            // engine + version + options → cache key
    fn layout(&self, g: &LayoutGraph, opts: &LayoutOptions, ctl: &Control)
        -> Result<PositionedLayout, LayoutError>;  // LayoutError: Cancelled | LimitExceeded | Unsupported | Internal
}
pub struct Control { pub cancel: CancelToken, pub budget: Budget } // node/edge caps, iteration caps, deadline
```

- Engines consume and produce the `merfolk.layout` profile (§3.3–3.4) and are independent of any one engine's data model [LE "Implications" §2].
- Family crates receive `&dyn LayoutEngine` from the facade, so they never depend on a concrete engine crate (§10).

### 8.2 Engines and their order

1. **Default in permissive builds: a dagre-compatible layered engine** (`merfolk-layout-dagre`, feature `layout-dagre`).
   - **The candidate is merman's `dugong` + `dugong-graphlib`**, either as a dependency or vendored. They are MIT/Apache with no `unsafe` [MDD §7]. The output is **bit-identical to dagre-d3-es 7.0.14**, about 30× faster: 0.57 / 13 / 1,363 ms at 50 / 500 / 5,000 nodes on an M5 Pro. They add about 250 KB [LE TL;DR, §2.3]. That is about 18k + 4k src lines [MDD §1].
   - Pin exact versions if we depend on them. Their READMEs call them "implementation dependencies", not a stable API [LE "Implications" §1].
   - **Port Mermaid's dagre wrapper too:** cluster extraction, `nodesep`/`ranksep` 50, `+25` inside extracted subgraphs, re-anchoring edges that target clusters, self-loop heuristics, and label dummies. Then the post-layout clipping and curves [LE §2.2].
   - **Compound and cross-cluster handling must be improved.** Every dagre implementation tested fails on compound graphs with many cross-cluster edges [LE TL;DR]:
     - dugong returned `Err` on c500/c500b;
     - dagre-d3-es threw a TypeError;
     - the Actrium crate returned NaN [LE §2.3].
2. **ELK layered: optional, separately packaged, EPL-2.0** (`merfolk-layout-elk`, feature `layout-elk`).
   - This is the **Mermaid-12-parity** engine. v12 made ELK the default for flowchart, state, class, ER, requirement, use case and agentflow [LE TL;DR, MI TL;DR].
   - It is **not in `lite`.** About 2.2 MB (elk-rs with every algorithm linked) would break the 1.2 MB budget [LE §2.1, PS §7]. EPL-2.0 also needs licensing clarity: source offer and notices, in an isolated crate [LE §2.2, MDD §7].
   - Candidates: `merman-elk-layered` (55k lines, follows Mermaid 12.2's adapter) and elk-rs (about 7× faster than elkjs, but compound output did not match elkjs) [LE §2.1, §2.2].
   - Parity also needs a port of Mermaid's ELK adapter options, presets and post-processing: a 3,035-line `render.ts` [LE §2.2].
3. **Arithmetic families are written natively.** They port Mermaid's renderer maths: sequence, gantt, pie, timeline, gitGraph, xychart, quadrant, kanban, packet, block, treemap [LE §1, "Implications" §3]. Mermaid is MIT, so we keep attribution [MI "Implications" §10, ADR 0002].
4. **Later:** tidy-tree (van der Ploeg 2014, a few hundred lines), then fCoSE and cose-bilkent. These are seeded and deterministic, with `manatee` as a reference [LE §4].
5. **Avoid:** Graphviz (a different look, global state), OGDF (GPL), MSAGL (.NET), layout-rs and rust-sugiyama (no clusters), and the Actrium `dagre` crate (silent NaNs) [LE "Implications" §4].

### 8.3 Fidelity goal

**Geometry-level / structural parity, not pixel parity.** That means the same algorithm, options and topology, with small offsets from text metrics expected [LE §5]. Native fonts make pixel parity impossible. merman disclaims it, and ADR-0086 explains why [RTV §1.1]. Later `merfolk-*` engines tuned for portrait phones are a separate, opt-in choice [LE §5].

### 8.4 Stability under edits

- **Now:** declaration (model) order is the deterministic tie-breaker everywhere, carried as `ext.merfolk.order`. Ids are stable [LE §3].
- **Later:**
  - animated transitions between layouts in the view, keyed by element id;
  - ELK semi-interactive mode for edit sessions;
  - per-subgraph layout caching [LE §3].
- **Streaming:** keep the last good render until the fence closes [RTV §3.3].

### 8.5 Limits

Layout gets hard limits on node/edge counts, iteration budgets, a deadline and **cooperative cancellation**, checked between phases and inside loops. This follows merman's `OperationControl` [MDD "Recommendation"].

- At 5,000 nodes, dagre-class engines take 1–9 s or time out [LE §2.3]. That needs budgets, not a faster algorithm.
- The target is under 5 ms of layout for a 100-node flowchart on a mid-range phone [LE "Implications" §6].

## 9. Compatibility target and conformance

- **Pin Mermaid 12.2.0**, released 2026-10-13 [MI §1]. Every golden file records the version.
- **Family order:** flowchart, then sequence. Class, state and ER complete `lite`. These five are mermaid's Tier 1 [MI "Implications" §2]. In the noisy GitHub counts, `flowchart TD` has about 936k hits and `sequenceDiagram` about 717k [MI §1].
- **Defer** `-beta` diagrams, ZenUML, KaTeX and HTML labels beyond a sanitized subset [MI "Implications" §2, §8].

### 9.1 Oracle recorder

`conformance/oracle/` is a Node/Playwright script. It runs pinned `mermaid@12.2.0` in headless Chromium with:
- pinned fonts;
- `deterministicIds: true`;
- a fixed `handDrawnSeed`;
- a pinned clock for gantt [MI §7].

For each fixture it records:

1. the `mermaid.parse` result: accept or reject, diagramType and config;
2. the **parse DB JSON**: `diagram.db` and `db.getData()` where they exist;
3. **layout coordinates**: the post-layout `LayoutData`, plus the **browser-measured node and label sizes**, in the style of mermaid's `*.sizes.json` [MI §7];
4. the **SVG**, plus a PNG.

### 9.2 Comparisons

| Stage | merfolk side | Oracle | Pass rule |
|---|---|---|---|
| Accept/reject | parser, strict mode | (1) | must agree. Error text need not match [MI "Implications" §3] |
| Semantics | Mermaid-DB projection of the semantic model | (2) | normalized JSON equality, with a documented residual list |
| Structure | Positioned Layout, **fed the oracle's recorded sizes** through the replay measurer | (3) | same ranks and in-rank order, same edge-section/bend-point topology, coordinates within ε (proposed: 1 px) |
| Render (loose) | scene → SVG/raster | (4) | SSIM gate only, last and loose [MI "Implications" §9] |

- **Replaying recorded sizes** separates layout bugs from font-metric differences [MI "Implications" §5].
- The engine under test decides the oracle config:
  - `merfolk-layout-dagre` is compared against 12.2.0 run with `layout: dagre`;
  - `merfolk-layout-elk` is compared against the 12.2.0 default (`elk`).

### 9.3 Corpus and fuzzing

- **Primary corpus:** Mermaid's ~2,150 e2e `.mmd` fixtures, all MIT [MI §7]. Per family: flowchart 400, class 285, ER 206, sequence 193, state 103 + 42.
- Also: the parser `*.spec.js` db assertions, which are the de facto grammar spec, and the 45 `*.sizes.json` layout fixtures [MI §2, §7].
- **Secondary:** merman's 4,056 `.mmd` and 3,737 pinned upstream SVGs, **pending a per-file provenance/licence check** in its `fixtures/README.md` [MDD §4, "Recommendation"].
- **Fuzzing:** `cargo fuzz` per family, seeded from the corpus. **Differential accept/reject** testing against pinned mermaid runs in CI [PS §5.5, PA "Reuse"].
- **Renderer conformance:**
  - `spec/conformance/` holds scene fixtures, each with a golden PNG per platform renderer [CLB "Suggested structure"];
  - they are rendered with the deterministic measurer;
  - each renderer must pass to claim a scene version.

## 10. Rust workspace

```
merfolk/
├── core/
│   ├── merfolk-model/           # common atoms (Span, Label, ClassRef, ClickAction, Accessibility, Diagnostic),
│   │                            #   envelope + version + migration framework, ids. serde + schemars.
│   ├── merfolk-syntax/          # preprocess (frontmatter, directives, comments, entities), detect, lexer modes,
│   │                            #   rowan-style green tree, LineIndex. Internal/unstable API.
│   ├── merfolk-text/            # merfolk.measure protocol types, dedup, TextStyleKey, deterministic measurer,
│   │                            #   feature `text-embedded` (Parley/skrifa/HarfRust).
│   ├── merfolk-theme/           # Mermaid themes, khroma port, token set, metric/paint split, cascade, palette resolve.
│   ├── merfolk-layout/          # LayoutEngine trait, Layout Graph (ELK JSON profile) types, Control/Budget/Cancel.
│   ├── merfolk-layout-dagre/    # dagre-compatible engine (dugong dep or vendored) + Mermaid wrapper port.
│   ├── merfolk-layout-elk/      # OPTIONAL, EPL-2.0, isolated. Not in `lite`.
│   ├── merfolk-scene/           # Scene types, builder, FlatBuffers codegen from spec/scene.fbs, JSON mirror,
│   │                            #   hit-test R-tree, a11y tree, (later, feature `svg`) SVG emitter.
│   ├── merfolk-diagrams-flowchart/   # per family: parse → semantic model → layouter → scene builder
│   ├── merfolk-diagrams-sequence/
│   ├── merfolk-diagrams-{class,state,er}/   # complete `lite`; later gantt, pie, mindmap, gitgraph, …
│   ├── merfolk/                 # facade: features per family + engine, `lite`/`full`, Job state machine,
│   │                            #   config resolved once, scene cache, limits.
│   ├── merfolk-ffi/             # the ONLY cdylib/staticlib. UniFFI; catch_unwind; ~3–5 sync entry points.
│   └── merfolk-wasm/            # wasm-bindgen surface (M4).
├── spec/
│   ├── scene.fbs                # renderer contract, versioned
│   ├── schemas/                 # schemars-generated JSON Schemas for every public format
│   └── conformance/             # scene fixtures + per-renderer golden PNGs
├── conformance/
│   ├── oracle/                  # Node/Playwright recorder for pinned mermaid@12.2.0
│   └── runner/                  # Rust test runner: stage-by-stage comparisons (§9.2)
└── platforms/
    ├── apple/                   # SwiftPM
    └── android/                 # Gradle
```

- **Per-family crates, not one crate with feature-gated modules.** This is a choice between the two options offered.
  - Pros: crate boundaries keep families from reaching into each other, they build in parallel, and the `lite`/`full` sets are just facade features [PS §7].
  - Cost: more `Cargo.toml` files.
- **All crates are `#![forbid(unsafe_code)]` except `merfolk-ffi`.** Core crates also deny `unwrap_used`, `expect_used` and `panic` [PS §5.3].
- **No** tokio, `serde_json` or `regex` in the mobile path. `serde_json` is a dev/debug feature only [PS §7].

```mermaid
flowchart BT
  model[merfolk-model]
  syntax[merfolk-syntax] --> model
  text[merfolk-text]
  theme[merfolk-theme] --> model
  theme --> text
  layout[merfolk-layout] --> model
  dagre[merfolk-layout-dagre] --> layout
  elk["merfolk-layout-elk (EPL-2.0, optional)"] --> layout
  scene[merfolk-scene] --> model
  scene --> text
  fam["merfolk-diagrams-* (flowchart, sequence, class, state, er, …)"] --> syntax
  fam --> theme
  fam --> layout
  fam --> scene
  facade[merfolk facade] --> fam
  facade --> dagre
  facade -.feature layout-elk.-> elk
  ffi["merfolk-ffi (cdylib/staticlib, UniFFI)"] --> facade
  wasm[merfolk-wasm] --> facade
  conf[conformance/runner] --> facade
  apple["platforms/apple (SwiftPM)"] --> ffi
  android["platforms/android (AAR)"] --> ffi
```

## 11. Platform packages

[PS §8, RTV §6.2]

**`platforms/apple` (SwiftPM; `binaryTarget(url:checksum:)` for `Merfolk.xcframework`; no CocoaPods):**

| Target | Contents |
|---|---|
| `MerfolkCore` | The UniFFI bindings plus an idiomatic Swift API. A `MermaidEngine` with a worker queue, an LRU and a sync peek. An async Job driver. The CoreText measurer. The **CoreGraphics scene player**. A FlatBuffers reader. |
| `MerfolkUIKit` | `MermaidUIView`: a layer-backed CG player, a `UIAccessibilityElement` per node in rank order with paths and rotors, UIScrollView zoom with redraw on settle, and optional CATiledLayer. |
| `MerfolkSwiftUI` | `MermaidView(source)`, a phase-based initializer, environment theming. Uses `UIViewRepresentable` over `MerfolkUIKit`, or a `Canvas` path with `.accessibilityChildren` for small inline diagrams. |

**`platforms/android` (Maven Central):**

| Module | Contents |
|---|---|
| `merfolk-core` (AAR) | `jniLibs` for arm64-v8a, armeabi-v7a and x86_64. UniFFI Kotlin bindings, consumer R8 rules, the `StaticLayout`/`TextMeasurer` measurer, the **android.graphics.Canvas scene player**, and an engine/cache. The scene reader and model types are written in pure Kotlin, with no `android.*` imports, so `merfolk-kmp` can lift them into `commonMain` later [PS §11a]. |
| `merfolk-view` | `MermaidView : View` with an `ExploreByTouchHelper` for virtual a11y nodes. |
| `merfolk-compose` | The `Mermaid(source)` composable and `rememberMermaidState`. Draws with `drawWithCache` and `nativeCanvas` via the shared player, with semantics overlays in an `isTraversalGroup`. |
| *later* `merfolk-kmp` | A klib. Android reuses the AAR. iOS links the Rust staticlib through cinterop, so there is no second K/N runtime [PS §4]. |
| *later* `merfolk-compose-mp` | A CMP renderer of the same scene. |

Each renderer module stays ≤ 300 KB [PS §7].

## 12. Security and resource limits

- **Defaults, all host-configurable:**
  - source ≤ 50,000 chars and ≤ 500 edges, matching Mermaid's `maxTextSize` and `maxEdges` [MI §2];
  - a node cap (proposed: 2,000);
  - a nesting-depth cap for subgraphs and fragments (proposed: 64);
  - a layout deadline (proposed: 250 ms on device) [RTV §6.2, PA "Avoid"].
- **No recursion on attacker-controlled depth.** Hitting a limit gives a typed `LimitExceeded` error, never a panic [PS §5.3].
- **Never auto-execute or auto-open.** `click`, `href` and callbacks are handed to the host as data [RTV §3.2].

## 13. Milestones

| | Scope | Exit criteria |
|---|---|---|
| **M0** | Spikes S1–S4 [PS §10], conformance harness skeleton, `spec/scene.fbs` v0 and the `merfolk.measure` v0 draft, and the dugong depend-vs-vendor evaluation | S1–S3 meet their [PS §10] pass thresholds (S1: `.so` ≤ 600 KB, iOS ≤ 600 KB, WASM ≤ 175 KB; S3: 200-label round trip < 5 ms, boundary ≤ 1 ms, minified build passes), and ADR 0003 moves to Accepted or is revisited. S4 is recorded. The oracle records stages (1)–(4) for all 400 flowchart fixtures. ADRs 0004–0006 are decided, and the dugong decision is recorded in ADR 0005's History. |
| **M1** | Flowchart end to end on iOS and Android: parse → layout (dagre) → scene → native view, with a11y and hit-testing | **Conformance:** accept/reject agrees on 100% of flowchart fixtures, apart from listed residuals. The semantic projection matches ≥ 95% and the structure check passes ≥ 90% with replayed sizes (proposed thresholds). **Features:** per-node VoiceOver and TalkBack in rank order; `accTitle`/`accDescr` on the container; tap → `onElementTap` with `ClickAction`; dark/light switch with zero relayouts (asserted with cache counters). **Performance:** 100-node layout < 5 ms on a mid-range phone [LE "Implications" §6]. **Release:** flowchart-only build within the `lite` 1.2 MB budget on both platforms; fuzzers in CI; a minified-release R8 sample app runs; 16 KB alignment verified [PS §5.4]. |
| **M2** | Sequence, class, state and ER, completing `lite` | Multi-round measurement works for sequence notes. Each family meets the M1 conformance bar on its fixtures (class 285, ER 206, sequence 193, state 145 [MI §7]). The full `lite` set is ≤ 1.2 MB `.so` and iOS delta [PS §7]. Semantic models for flowchart and sequence are tagged `1.0`. |
| **M3** | `merfolk-kmp` and `merfolk-compose-mp` | A CMP sample on Android and iOS renders the M2 corpus from the same scene, and its scene-renderer conformance goldens pass. It adds no second K/N runtime on iOS [PS §4]. |
| **M4** | Web/WASM: `merfolk-wasm`, `@merfolk/core`, `@merfolk/canvas`, `@merfolk/svg`, a Canvas `measureText` measurer, core SVG export | `lite` WASM ≤ 350 KB gzip [PS §7]. Renderer conformance passes. SVG export goes through resvg in CI [PA "Reuse"]. |
| **M5** | More families (Tier 2: pie, gantt, mindmap, gitGraph, timeline, journey [MI "Implications" §2]), the `merfolk-layout-elk` module, Flutter, then RN | `full` ≤ 2.5 MB [PS §7]. The ELK build passes the structure check against the 12.2.0 ELK default, with EPL notices and source offer shipped. The Flutter `CustomPainter` renderer passes the renderer goldens. |

## 14. Open questions / reviewer notes

These are the writing subagent's flags against the coordinator's editorial calls. The calls are written up as given above.

1. **The default engine diverges from Mermaid 12.2.0's default.** 12.2.0 lays out flowchart, state, class and ER with ELK by default [MI TL;DR]. A dagre default means merfolk's out-of-the-box flowcharts will look different from mermaid.live, and from GitHub if it runs v12. That makes "pin 12.2.0" mean *12.2.0 semantics plus 12.2.0's `layout: dagre` path* for the default build, and §9.2 is written that way. The owner should accept this explicitly. Mermaid itself keeps dagre only as the opt-in and "tiny" fallback, so it may get less upstream attention [LE TL;DR].
2. **"Improve compound handling" and "bit-identical to dagre-d3-es" pull against each other.** One suggestion is to keep a **compat path** that stays bit-identical, and switch to an improved compound strategy (for example, Forster-style constrained ordering [LE §3]) **only when the compat path fails**, as with dugong's `Err` cases, or on a detected cross-cluster pattern. Vendoring makes merfolk the owner of about 22k src lines from a project that went through 8 upgrade guides in 8 months [MDD §1, TL;DR].
3. **Mermaid 12's default look needs gradients and shadows.** `redux-color` + `neo` is the v12 default for flowchart, sequence, class, state and ER, and `neo` uses gradients and drop shadows [MI §5]. The scene in §3.5 has neither. We should either add capability-flagged `LinearGradient` paint and group `DropShadow` to scene v0 [RTV §5.2], or define merfolk's default as `default` theme with the `classic` look and document that as a deviation. Android hardware acceleration has no blur `MaskFilter`, and `setShadowLayer` needs API 28+ [RTV §2.2].
4. **The ELK module conflicts with ADR 0002 and with megazord packaging.**
   - ADR 0002 says *all* code is MIT OR Apache-2.0. An EPL-2.0 crate in this repo needs an ADR 0002 amendment, or a separate repository.
   - Because there is one native binary per platform (ADR 0003, [PS §8]), "separately packaged" in practice means a **third prebuilt flavour** (`full+elk`) with EPL notices, not an add-on that drops in next to `lite`.
   - The 2.2 MB figure is elk-rs with *all* ELK algorithms. Layered-only size, and the size of `merman-elk-layered`, are unmeasured [LE §2.1, "Open questions"]. Choosing between the two ports waits on the elk-rs compound mismatch [LE "Open questions"].
5. **The measurement protocol should be a public, versioned format.** Hosts (and later the Flutter and web renderers) implement `merfolk.measure`, so it is listed in §3 alongside the coordinator's formats.
6. **Literal `classDef` colours ignore dark mode.** That matches Mermaid [RTV §5.2], but it can produce unreadable diagrams in dark mode. An opt-in contrast adjustment could come later.
7. **Positioning.** [PA "Implications"] recommends an "own look" over parity. Geometry parity follows [LE §5]. Portrait-tuned `merfolk-*` engines (§8.3) are where PA's "responsive phone layout" opportunity [PA §5] would land. That is not in M0–M5.
8. **Semantic-model stability is bounded by the baseline.** A Mermaid baseline upgrade can force semantic-model majors, as in merman's ADR-0011 [IR §1.12]. Budget migrations accordingly.
9. **The thresholds in §12 and §13** (node cap, depth, deadline, conformance percentages, ε) are proposals, not research findings.

## 15. History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-01T19:00-08:00 — Owner input on the §14 reviewer notes:
  - **§14.4: the ELK module is deferred, possibly indefinitely.** Drop `merfolk-layout-elk` from §10 and from M5, and ADR 0002 stays unamended.
  - **§14.1: the default engine is reopened.** The owner leans toward a mobile-tuned engine, possibly reusing Pele's work. A layout-strategy design doc will follow.
  - **§14.3: the default look leans neo-first, or a mobile-specific look**, customizable per client, with defined graceful-degradation paths for gradients and shadows. A theming/look design doc will follow.

  §8.2 and §13 will be revised once those docs land.
- 2026-11-01T19:23-08:00 — **§8.2 is superseded** by the [layout-strategy design doc](2026-11-01-layout-strategy.md) and [ADR 0007](../decisions/0007-default-layout-engine-and-adaptive-policy.md) (both Proposed). §8.3, §9.2 and the M0/M1 rows of §13 need matching edits once those are accepted.
