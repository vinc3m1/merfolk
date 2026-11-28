# IR and interchange formats for merfolk's layer boundaries

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

- Date: 2026-11-01T17:42-08:00
- Author: merfolk research notes
- Status: research input. Not a decision; feeds a future ADR.

## TL;DR

- **No single standard covers all of merfolk's boundaries.** Generic graph formats (JGF, GraphML, GEXF, Cytoscape JSON) model *topology plus metadata bags*. They have no Mermaid semantics, no measured sizes and no routed edges. Canvas/scene formats (Excalidraw, tldraw, draw.io) model *editable drawings*, not render output.
- **Semantic model: no standard exists, and none can.** Flowchart, sequence, gantt and pie have nothing in common structurally. Mermaid's own per-diagram "DBs" are the de-facto semantics. They are JS-internal, unversioned and partly CSS-string-typed. merfolk has to define a typed model per diagram family and share only common atoms (labels, spans, class refs, links, accessibility text).
- **Laid-out geometry: ELK JSON is the closest thing to a de-facto standard.** It is one schema for both unlaid and laid-out graphs, with compound nodes, ports, labels, edge sections, junction points and selectable coordinate modes (`shapeCoords`/`edgeCoords` = `ROOT` gives absolute coordinates). Mermaid itself ships an ELK layout. **Recommendation: define merfolk's Layout Graph as a documented subset/profile of ELK JSON**, with a lossless adapter, rather than inventing a new format.
- **The generic graph layer only applies to graph-shaped families** (flowchart, class, state, ER, requirement, architecture, block, mindmap-ish). Sequence, gantt, pie, xychart, timeline and similar families have bespoke layouts. **The universal positioned format is the Scene (display list), not the layout graph.**
- **Text measurement and "metric" styling must come *before* layout.** Font, padding, shape and wrap width determine node sizes, so the "theme" layer cannot sit entirely after layout. Split style into *metric style* (used for measuring and layout) and *paint style* (used in the scene).
- **Parser: one lossless, error-tolerant CST with spans (rowan-style), plus typed AST views. Keep the CST/AST internal or unstable.** Make the *semantic model with source spans* the stable public parse output. This matches merman's ADR-0010, which keeps "Grammar ASTs internal".
- **Editor highlighting is already solved.** Merman's `tree-sitter-mermaid` 0.3.1 (MIT, 37 families, Mermaid 11.16/12.x syntax, crates.io + npm) is the most complete grammar. monaqa's grammar is stale (last push 2024-04). Reuse rather than build.
- **Schema strategy: Rust types are the source of truth, constrained to a serde subset.** Generate JSON Schema with `schemars` and publish it. Generate TS/Swift/Kotlin with `typeshare` or `specta`, or `quicktype` from the schema. Use UniFFI for in-process APIs. Envelope every document with `format` + `version` (semver per format, independent of crate version). Readers must ignore unknown fields. Ship `upgrade()` migrations in the library, like Excalidraw `restore` or tldraw migration sequences.
- **Important prior art: [merman](https://github.com/Latias94/merman)** (Rust, Apache-2.0/MIT, ~650 stars, used by Zed, already has UniFFI/Android-JNI/Apple/Flutter bindings). It solved several of these boundary questions; see §1.12. The coordinator should weigh it as a possible dependency or competitor, not just as a reference.

---

## 1. Survey of existing formats

Legend: **S** = semantic (meaning, no geometry), **G** = geometric (positions/sizes), **R** = render (paint ops).

| Format | Kind | Compound / clusters | Labels and styling | Ports | Extensibility | Versioning | Adoption |
|---|---|---|---|---|---|---|---|
| JGF v2 | S (topology) | none (no nesting) | `label` + free `metadata` | no | `metadata` bag | schema v1/v2 | low, niche (BEL, bio) |
| ELK JSON | S→G (same doc in and out) | yes (`children`, hierarchy-crossing edges) | `labels[]` with sizes, `layoutOptions` | yes | `layoutOptions` keys | none explicit | high in diagramming (elkjs, Sprotty, Mermaid ELK) |
| Graphviz DOT | S + attrs | subgraph / `cluster_*` | attrs (label, shape, color…) | record/HTML ports | attrs are open | language is stable | very high |
| Graphviz `-Tjson` / xdot | G + R | subgraphs indexed via `_gvid` | `_draw_`/`_ldraw_` xdot ops | n/a | n/a | `xdotversion` (1.7) | high (Graphviz output) |
| GraphML | S (+ yEd G ext) | nested `<graph>` in node | `<key>/<data>` | yes | key/data, namespaces | XSD | medium (yEd, Gephi, NetworkX) |
| GEXF 1.2/1.3 | S + viz module | hierarchy (nested nodes / `pid`) | `viz:` color/size/position/shape | no | attributes | XSD per version | medium (Gephi) |
| Cytoscape.js JSON | S + G | `data.parent` | `classes`, stylesheet | no | `data` bag | tied to lib version | high in web graph viz |
| React Flow / xyflow | G (editor) | `parentId`, `extent:'parent'` | `data`, `style`, `className` | `handles` | `data` bag | tied to lib major | very high in web editors |
| Excalidraw scene | G + R (sketch) | groups (`groupIds`), frames | per-element stroke/fill/roughness | bindings | `customData` | `type`+integer `version`, `restore()` | high |
| tldraw snapshot | G + R (editor store) | `parentId` (frames/groups) | shape `props` | bindings | custom shapes | per-record migration sequences | high (SDK) |
| draw.io mxGraph XML | G + R | `parent` cells, containers | `style="k=v;…"` string | constraints | style keys | implicit | very high |
| D2 `d2target.Diagram` | G + R (positioned and styled) | via ids/levels | rich style fields | n/a | n/a | tied to d2 version | D2 ecosystem only |
| Mermaid `LayoutData` | S + metric + G (mutable) | `isGroup`, `parentId` | CSS strings, `look`, `shape` | `spreadPorts` | `[key:string]:any` | none, internal | Mermaid layouts only |
| `@mermaid-js/parser` (Langium) AST | syntax/AST | per grammar | n/a | n/a | n/a | package semver | only ~a dozen newer diagram families |

### 1.1 JSON Graph Format (JGF)
- v2 (Jan 2020): `graph`/`graphs`, `nodes` as an **object keyed by id** (v1 used an array), `edges[]` with `source/target/relation/directed/metadata`. `hyperedges` were added in 2021. Media type `application/vnd.jgf+json`. JSON Schema validated.
- **No compound nodes, no geometry, no ports.** Everything diagram-specific goes into untyped `metadata`. ~480 stars. The listed adopters are mostly from around 2014.
- Verdict: too thin. Using it would just mean "our schema inside `metadata`".

### 1.2 ELK JSON (elkjs input/output)
- Elements: **nodes, ports, labels, edges, edge sections**. Nodes, ports and labels share `x, y, width, height`. Nodes have `children`, `ports`, `edges`, `labels`. Labels have `text`, and the docs say to supply sizes yourself because "layout algorithms generally don't estimate text size". Any element can carry `layoutOptions`.
- The graph is just a root node, which gives true hierarchy. **Edges may be declared under any node**, so hierarchy-crossing edges are supported.
- Extended edges: `sources[]`/`targets[]` (hyperedges possible), `sections[]` with `startPoint`, `endPoint`, `bendPoints`, `incomingShape`/`outgoingShape`, `incoming/outgoingSections`, and `junctionPoints`. Primitive edges are legacy, and output always uses extended edges.
- Coordinates: by default, shapes are relative to the parent and edge points are relative to the edge's *container* (ELK adds a `container` property after layout). `org.eclipse.elk.json.shapeCoords` and `edgeCoords` can be set to `ROOT` for **global coordinates**. That makes an absolute-coordinate profile legal ELK.
- No explicit format version. Semantics are tied to ELK releases (elkjs latest 0.12.1).
- Verdict: **best fit for the generic Layout Graph / Positioned Layout boundary.** It is a single schema whose *output is the input with geometry filled in*. That gives merfolk a "bring your own layout" story for free (elkjs on web, ELK Java on JVM).

### 1.3 Graphviz DOT, `-Tjson`, xdot
- DOT is a *language*, not a JSON IR. It is semantic plus attributes, with clusters via subgraphs named `cluster*`.
- `-Tjson0` corresponds to `-Tdot` with layout attributes, and `-Tjson` to `-Txdot`. `dot_json`/`xdot_json` skip layout. There is a published "Graphviz JSON" JSON Schema. `objects[]` lists subgraphs first, then nodes, indexed by `_gvid`. Edges reference those indices.
- xdot draw ops (`_draw_`, `_ldraw_`, `_hdraw_`, `_tdraw_`…) are a **tiny display-list language**: `c/C` pen and fill color, `e/E` ellipse, `p/P` polygon, `L` polyline, `b/B` B-spline, `T` text (with alignment and width), `F` font, `S` style. `xdotversion` is 1.7.
- Verdict: xdot is good **prior art for the Scene layer**. It shows a renderer-agnostic, minimal op set with text pre-measured. It is too lossy as a public format: no semantic ids per op group, and no rich text.

### 1.4 GraphML / GEXF
- GraphML: XML with extensible `<key>`/`<data>`, nested graphs inside nodes (compound), ports and hyperedges. Geometry exists only through vendor extensions (yEd `y:ShapeNode`).
- GEXF (Gephi): XML with hierarchy, dynamics and a `viz` namespace for position, size, color and shape. The site example shows 1.2. A 1.3 revision exists (exact date uncertain).
- Verdict: worth having as **export targets** for analysis tools. Not suitable as an internal IR (XML, analysis-oriented, weak edge geometry).

### 1.5 Cytoscape.js JSON
- `{group, data:{id, parent, source, target, …}, position, classes, …}`. Compound parents are inferred and have no independent geometry. Styling is a separate stylesheet.
- Verdict: a cheap export adapter for web graph tooling. Not an IR. It has no edge routes, and compound node geometry is implicit.

### 1.6 React Flow / xyflow
- Node: `id, type, position, data, parentId, extent, measured{width,height}, handles[], style/className, ariaLabel, ariaRole…`. Width and height are measured by the library (read-only). Edges are `id, source, target, sourceHandle, targetHandle, type, label, markerEnd…`.
- An editor state format, with no edge geometry (edges are drawn by component types at runtime).
- Verdict: an **export adapter** ("open this Mermaid in a React Flow editor") is valuable. Not an IR.

### 1.7 Excalidraw, tldraw, draw.io
- **Excalidraw**: `{type:"excalidraw", version:<int>, source, elements[], appState, files}`. Elements are flat with `x, y, width, height, groupIds, boundElements`, sketch style fields and `customData`. Versioning is a single integer plus a `restore()` normalizer that fills defaults on load. Mermaid→Excalidraw conversion already exists (`@excalidraw/mermaid-to-excalidraw`).
- **tldraw**: store snapshot `{document, session}`. Records (shapes with `x, y, rotation, parentId, index, props`) have **per-record-type migration sequences** (`up`/`down`) and are auto-migrated on load. This is a good model for evolving per-family schemas.
- **draw.io mxGraph XML**: `mxGraphModel/root/mxCell(id, value, style, vertex|edge, parent, source, target)` with `mxGeometry`. Style is a `k=v;` string, and older files are deflate+base64 compressed.
- Verdict: all three are **downstream export targets** ("edit in Excalidraw/draw.io"), built from merfolk's Positioned Layout plus Semantic Model. None is an IR candidate.

### 1.8 D2
- Internally `d2graph.Graph` (objects + edges + attributes). Layout engines (dagre, ELK, TALA) mutate positions in place. The output `d2target.Diagram` has `shapes[]` and `connections[]` with positions, sizes, labels, full style and `route` points, plus nested `layers/scenarios/steps`.
- `d2target` is effectively a **"styled positioned scene" JSON**: the layer merfolk calls Scene, but at shape granularity rather than path granularity. Its version is tied to the d2 release, and there is no published spec.
- Lesson: D2 renders SVG from `d2target`. Keeping shapes as *typed shapes* (not flattened paths) at the scene level helps restyling and hit-testing. It costs every renderer an implementation for each shape.

### 1.9 Mermaid's own `LayoutData` (v11/v12, `rendering-util/types.ts`, develop branch as of 2026-11)
- `LayoutData = { nodes: Node[]; edges: Edge[]; config: MermaidConfig; diagramId?; [key:string]: any }`.
- `Node` is `ClusterNode | NonClusterNode`, discriminated by `isGroup`. It has `id, label, parentId, shape, cssStyles: string[], cssClasses, labelStyle, look, padding, width, height, x, y, icon, img, link, tooltip, …`. `Edge` has `id, start/end, source/target, label, arrowTypeStart/End, thickness, curve, points[], isLayoutOnly, labelNodeId, …`.
- Contract (Layout Maker's Guide): the renderer **measures leaf nodes in the DOM (`getBBox`) before layout**. The layout writes `node.x/y` (**centers**), group sizes, and `edge.points` (polyline from boundary to boundary). y points down, there is no origin requirement, and the renderer fits the viewBox. Hooks are `prepareLayout → measureLayout → runLayoutCore → paintLayout → afterPaint`. Layouts are registered via `registerLayoutLoaders` (dagre is the default; ELK is in the `@mermaid-js/layout-elk` package).
- Verdict: this is the **de-facto Mermaid "layout IR"**. It confirms the measure-then-layout ordering and that a generic node/edge graph serves the graph-family diagrams. It is **not a stable public format**: no version, CSS strings, `any` index signature, and fields marked for removal. merfolk should offer a *best-effort compat adapter*, not adopt it. Mermaid latest is 12.2.0 (v12.0.0 published 2026-09-10).

### 1.10 Mermaid AST projects
- **`@mermaid-js/parser`** (2.0.1): Langium grammars for architecture, gitGraph, info, packet, pie, radar, treemap, treeView, wardley, cynefin, eventmodeling and railroad variants (from the `packages/parser/src/language` listing). Langium ASTs carry `$type` and `$cstNode` with offsets. Mermaid's contributor docs say new diagrams must use Langium and that JISON is deprecated. Flowchart, sequence, class and state still appear to be JISON-based (**uncertain**: not verified per-family for v12).
- **`mermaid-ast`** (neongreen, TS, MIT, ~22 stars): parses mermaid's diagram types into an AST and renders back to text ("round-trip"). Small project.
- **merman-core** (Rust): "semantic JSON" that mirrors Mermaid's DB output, plus typed render models (see §1.12).
- Verdict: there is **no cross-family "Mermaid AST" standard**. The closest thing to canonical semantics is "whatever Mermaid's DB produces", which merman reproduces as compat JSON.

### 1.11 Display-list prior art (for the Scene layer)
- Graphviz xdot (above). Flutter `DisplayList`, Skia `SkPicture`, Vello `Scene` and `usvg`'s simplified tree (resvg) are all "resolved paint ops" models. `usvg` is especially relevant: it is SVG reduced to groups, paths, images and text, with all styles and CSS resolved, so every backend only implements a handful of primitives. Lottie is a separate example of a **governed JSON render format** with a JSON Schema (Lottie Animation Community, a Linux Foundation JDF project, spec v1.0 on 2024-09-17, with a 1.1 roadmap).

### 1.12 merman: the most relevant prior art
- A "headless Rust implementation of Mermaid". crates.io `merman` is 0.9.3. ~650 stars, created 2026-02, very active, used by Zed. It has crates for core/model/render/ELK/LSP/UniFFI/Android-JNI/WASM/FFI, plus Apple and Flutter packages (`flutter_mermaid_native` uses it). It renders to SVG/PNG/PDF and ASCII.
- Boundary decisions worth copying or critiquing:
  - ADR-0010: each family owns *one* semantic construction. Compat JSON, typed render model and editor facts are **projections** of it. **Grammar ASTs are internal and not the public integration surface.** Spans and recovery are semantic-projection requirements.
  - ADR-0011: semantic model stability is **guaranteed only per pinned upstream Mermaid baseline**. The model may break on baseline upgrades.
  - Two parsers with different contracts: a tolerant tree-sitter CST for highlighting and folding, and a strict semantic parser as the authority.
  - Layout: a Rust dagre port (`dugong`), an ELK-layered port, Cytoscape-compatible layouts, and vendored font metrics for deterministic headless parity (ADR-0049/0051).
  - Versioned "theme recipe" JSON (alpha).
- Its output is SVG-centric, with a parity-with-Mermaid-DOM focus. As far as I can tell it has no public, renderer-neutral display list for native canvases (**uncertain**: not exhaustively checked). That gap is where merfolk's native-view focus would differentiate.

## 2. Is there a de-facto standard?

**(a) Semantic diagram model: no.** Each family's semantics are unique. A sequence diagram has participants, ordered messages, activations, fragments (loop/alt/par) and notes. A gantt has sections, tasks, a date algebra and dependencies. A flowchart has vertices with shapes, edges with arrow types and subgraphs. Generic graph formats can encode flowchart topology only by pushing everything into untyped metadata. Mermaid's DBs are the semantic reference but are not a format. **Conclusion: merfolk must define its own per-family typed models.** To ease adoption, offer a Mermaid-compat projection (as merman does) where cheap.

**(b) Laid-out geometry: partially. ELK JSON is the de-facto interchange for compound graph layout** (in and out, ports, labels, sections, hierarchy), and Mermaid already speaks it internally via `layout-elk`. Graphviz JSON is the other widely produced positioned format but is index-based and draw-op oriented. For *non-graph* families there is no standard positioned format. **Conclusion: adopt an ELK JSON profile for graph geometry. Define merfolk's own Scene format for universal positioned and styled output.**

## 3. Parser layer: CST/AST design

### 3.1 Options
- **Lossless CST, red-green trees (Roslyn → rust-analyzer `rowan`).** An immutable, deduplicated "green" tree stores kinds, widths and tokens, *including trivia and error nodes*. A lazily built "red" layer adds parent pointers and absolute offsets. Typed AST "views" are zero-cost wrappers over CST nodes (rust-analyzer generates them from an `ungrammar`). Strengths: exact source fidelity (formatter, refactors, round-trip), robust partial trees, cheap spans. Costs: more machinery, and an untyped core.
- **tree-sitter.** A GLR-ish generated C parser with incremental reparse on edit, an error-tolerant CST (whitespace is not nodes, but byte ranges are exact) and a query language for highlighting and folding. Bindings exist everywhere (C, Rust, Swift, Kotlin/JNI, WASM). The hard part for Mermaid is context-sensitive lexing (free text inside `[...]`, markdown strings, per-diagram keywords), which needs external scanners. It is great for editors but awkward as a semantic authority. merman made the same split.
- **Plain AST with spans (hand-written recursive descent).** Simplest, fast and easy to evolve. Error recovery is manual, and trivia is lost unless kept separately.

### 3.2 Recommendation
- Use a **hand-written lexer (with modes per diagram family) and a recursive-descent parser that build a rowan-style lossless CST**, with `ERROR` nodes and "missing" tokens for recovery and typed AST views on top. Mermaid documents are small (typically <10 KB), so **full reparse on each edit is fine** (expected well under 1 ms; *estimate, benchmark it*). Incremental reparse is not a core requirement. tree-sitter covers the incremental editor case.
- **Spans**: store `[start, end)` **UTF-8 byte offsets** everywhere. Provide a `LineIndex` utility (rust-analyzer's `line-index` crate is the model) that converts to line/column and to **UTF-16** offsets for LSP, JS, Swift `NSString` and Kotlin `String`. Put spans on semantic entities too (node definition site plus all reference sites, edge, label, subgraph). That enables go-to-node, hover, error squiggles, and "tap a node in the native view → jump to source" on mobile.
- **Error recovery**: produce a semantic model *plus* `diagnostics[]` (LSP-shaped: `span`, `severity`, `code`, `message`, `related[]`). Allow rendering of partial models (skip broken statements) so live previews on mobile do not flash to an error state. Mermaid's renderer fails the whole diagram, so this is a differentiator. It must be opt-in (`lenient` mode) to preserve strict-validity semantics.
- **Public surface**: the CST/AST is **exposed in the Rust API but marked unstable**. It is *not* a versioned JSON format. The stable parse output is the Semantic Model with spans. This mirrors merman ADR-0010 and keeps grammar refactors free.
- **tree-sitter grammar**: do not build one. Options:
  1. Merman's `tree-sitter-mermaid` 0.3.1: MIT, 37 families, crates.io + `@mermanjs/tree-sitter-mermaid` on npm, its own version line. **Most complete.**
  2. `monaqa/tree-sitter-mermaid`: MIT, 48 stars, last push 2024-04-22, warns of incomplete grammars. Used by nvim-treesitter.
  3. `pappasam/tree-sitter-mermaid`: "tolerant", created 2026-05, 1 star.

  Highlighting is a genuinely adoptable standalone layer. Point users at option 1 and contribute upstream rather than fork.

## 4. Schema and serialization

### 4.1 Serialization formats
| Option | Pros | Cons | Use for |
|---|---|---|---|
| JSON + JSON Schema | universal, debuggable, schema tooling (quicktype, typify, validators), web-friendly | verbose, parse cost, numbers as f64 | **canonical interchange for all public formats** |
| TypeScript types | great DX for web | not a language-neutral contract | generated artifact |
| Protobuf | evolution via field numbers, codegen everywhere | no unions beyond `oneof`, poor fit for recursive tree ergonomics, codegen weight on mobile | maybe never |
| FlatBuffers / Cap'n Proto | zero-copy reads, mmap, cheap FFI hand-off | schema-first tooling, awkward evolution of unions, larger binaries | **candidate binary encoding for the Scene hot path** (benchmark first) |
| postcard/bincode | tiny and fast in Rust | Rust-only, no evolution | internal caches only |
| Kiwi (Figma) | compact; Figma embeds the schema in each file so old files stay self-describing | niche | design inspiration only |

### 4.2 Versioning lessons
- **Lottie**: a governed spec with a JSON Schema. Implementations "MAY store additional data", which in practice means must-ignore-unknown.
- **Excalidraw**: `type` + integer `version` plus a `restore()` normalizer that fills defaults and repairs old data on load.
- **tldraw**: per-record-type migration sequences with `up`/`down`, and the snapshot records which migrations are applied. This is the best model for **per-family** evolution.
- **Figma**: the file embeds its own Kiwi schema, so readers can decode files written by newer writers.
- **Protobuf**: never reuse field numbers, and new fields are optional.
- **merman**: stability is guaranteed per upstream Mermaid baseline.

### 4.3 Recommended policy
1. Every document has an envelope: `{"format": "merfolk.<layer>[.<family>]", "version": "MAJOR.MINOR", ...}`. Each format has its own semver, decoupled from crate versions and from the Mermaid baseline. Optionally include `"$schema": "https://…/merfolk.flowchart.v0.schema.json"`.
2. **Minor** = additive only (new optional fields, new enum variants). **Major** = breaking, and the library ships `upgrade(doc) -> doc` migrations for at least N−1 majors.
3. **Readers must ignore unknown fields.** Enums are **open**: unknown variants decode to an `Unknown(String)` fallback. This matters for Swift/Kotlin codegen, where exhaustive enums crash on new values. Pick generators or hand-tune for this.
4. Extensions go under a namespaced `ext` object (`"ext": {"com.acme.tooltip": …}`) on any entity. Never add top-level vendor keys.
5. Ids: strings. User ids are kept verbatim (`"A"`). Generated ids are deterministic (`"e0"`, `"A->B#0"`), so the same source gives the same ids. That enables diffing, animation and stable accessibility focus.
6. Units: logical px (CSS px, 1/96 in), y-down, origin top-left. Colors at the Scene level are fully resolved `#RRGGBBAA` sRGB, so no CSS parsing is needed in renderers.

### 4.4 One source of truth, many languages
Assuming a Rust core (**to be confirmed by the language-choice research**):
- **Source of truth = Rust structs/enums with serde**, restricted to a portable subset: internally tagged enums (`#[serde(tag = "kind")]`), no `flatten`, no `untagged`, no maps with non-string keys, explicit `rename_all = "camelCase"`.
- **`schemars` 1.x** (v1.2.3, 2026-10) → JSON Schema (2020-12 by default; draft-07 can be targeted for older tools). Publish schemas in-repo (`schemas/*.json`) and validate golden fixtures against them in CI.
- **TS/Swift/Kotlin types**:
  - `typeshare` (1Password, v1.13.4, ~3k stars): Swift, Kotlin, TS, Scala; Go and Python are marked as limited.
  - `specta` (v2.0.0-rc.27): TS and Swift stable, Kotlin and OpenAPI experimental.
  - **`quicktype`** (v26, ~14k stars): from JSON Schema to almost any language. Best for *third parties* consuming the JSON without the Rust lib.
  - Reverse direction (schema-first → Rust) is `typify` (Oxide). Only relevant if merfolk chooses schema-first.
- **UniFFI** (v0.32.x): for the in-process API surface on iOS/Android (records, enums, objects, callbacks). Caution: marshalling a large tree (semantic model, scene with thousands of ops) as UniFFI records means per-field copying and many JNI allocations. For the **Scene hot path**, pass a single byte buffer (FlatBuffers or a custom compact encoding) and decode or iterate it natively, or draw directly via a thin native shim. *Benchmark before deciding.*
- **Recommendation**: code-first (Rust + serde + schemars) because merfolk is the primary producer. JSON Schema is the published contract. Generated Swift/Kotlin/TS model types are optional convenience packages. UniFFI is for the API, and a binary blob is the Scene transport.

## 5. Proposed merfolk layer boundaries and formats

### 5.1 Critique of the naive pipeline
The prompt's pipeline was: Source → CST/AST → Semantic Model → Layout Graph → Positioned Layout → Styled Scene → platform draw. Adjustments:

1. **CST/AST is one stage, not two public ones.** Lossless CST plus typed views, internal/unstable.
2. **Semantic Model is per family and is the main stable public parse output.** It includes spans, classDefs, `style` statements, `click`/links, accTitle/accDescr, and frontmatter config, all as *unresolved* references.
3. **Theme resolution splits.**
   - Theme + config + classDefs → `ResolvedStyle` per element.
   - Its *metric subset* (font family/size/weight, padding, shape, wrap width, min sizes) feeds **text measurement and layout**.
   - Its *paint subset* (fill, stroke, dash, colors, shadows) feeds the **Scene**.
   - The "styled model" is an internal step and is not worth serializing. The *Theme* itself is a public input format (Mermaid `themeVariables`-compatible plus merfolk tokens).
4. **Text measurement is a pluggable service, not a layer.** `TextMeasurer` takes a string, font and max width and returns lines, sizes and baselines. Platform implementations are CoreText, Android `StaticLayout`/Skia Paragraph, and browser canvas. A **deterministic bundled-metrics** implementation serves golden tests and server rendering (merman did the same: ADR-0049). The measured lines are carried forward, so the renderer **does not re-wrap text**.
5. **The Layout Graph is a reusable service for graph families only.** Each family has a *layouter*: Semantic + ResolvedStyle + Measurer → Scene. Graph families (flowchart, class, state, ER, requirement, block, architecture, C4) build a **Layout Graph (ELK profile)** and call the graph engine (dagre-port / ELK-layered / external). Sequence, gantt, pie, xychart, timeline, quadrant and sankey compute geometry directly.
6. **Positioned Layout = the same ELK-profile document with geometry filled in.** It is public, enabling:
   - (a) "use merfolk's layout only";
   - (b) "bring your own positions": feed a positioned graph to merfolk's scene builder and renderer;
   - (c) export to Excalidraw, draw.io and React Flow.
7. **Scene (display list) is the universal, last portable format.** It is theme-resolved, with text already broken into lines and arrowheads already expanded into paths. Groups carry **semantic ids and spans** for hit-testing, selection, accessibility and source navigation.
8. **Platform draw is code, not a format.** CoreGraphics/SwiftUI Canvas, Android Canvas/Compose, Skia, and an SVG writer are all Scene consumers. SVG export is just another backend.

### 5.2 Stability tiers
| Boundary | Format | Tier |
|---|---|---|
| Source | Mermaid text (+ frontmatter) | external standard (pinned Mermaid baseline) |
| CST / AST | Rust API (rowan-style), debug dump | **unstable/internal** |
| Diagnostics | LSP-shaped JSON | stable early (small, well-understood) |
| Semantic Model | `merfolk.<family>` JSON + schema, per family | **public, stable per family once a family reaches 1.0** |
| Theme | `merfolk.theme` JSON (Mermaid themeVariables compat + tokens) | public |
| Layout Graph / Positioned Layout | `merfolk.layout` = ELK JSON profile | **public, stable** (small, generic, ELK-compatible) |
| Scene | `merfolk.scene` JSON + binary encoding | **public, stable** (JSON); binary encoding versioned separately |
| Compat projections | Mermaid `LayoutData`, Excalidraw, draw.io, React Flow, Cytoscape, GraphML | adapters, best-effort |

### 5.3 Worked example: a tiny flowchart at each stage

**Stage 0: Source** (71 bytes)
```mermaid
flowchart LR
  A[Start] -->|go| B(End)
  subgraph G[Group]
    B
  end
```

**Stage 1: CST (internal, debug dump; byte ranges)**
```text
FLOWCHART@0..71
  HEADER@0..13        KW_FLOWCHART@0..9 WS DIRECTION("LR")@10..12 NEWLINE
  EDGE_STMT@15..38
    NODE_REF@15..23   IDENT("A")@15..16 SHAPE_RECT@16..23 { L_BRACK TEXT("Start")@17..22 R_BRACK }
    WS
    LINK@24..30       ARROW("-->")@24..27 PIPE LABEL_TEXT("go")@28..30 PIPE
    WS
    NODE_REF@32..38   IDENT("B")@32..33 SHAPE_ROUND@33..38 { L_PAREN TEXT("End")@34..37 R_PAREN }
  SUBGRAPH@41..70
    KW_SUBGRAPH@41..49 WS IDENT("G")@50..51 SUBGRAPH_TITLE@51..58
    NODE_REF@63..64   IDENT("B")
    KW_END@67..70
```

**Stage 2: Semantic Model** (`merfolk.flowchart`, public)
```json
{
  "format": "merfolk.flowchart",
  "version": "0.1",
  "direction": "LR",
  "nodes": [
    { "id": "A", "shape": "rect",  "label": { "kind": "text", "text": "Start" },
      "defSpan": [15, 23], "refSpans": [[15, 23]] },
    { "id": "B", "shape": "round", "label": { "kind": "text", "text": "End" },
      "parent": "G", "defSpan": [32, 38], "refSpans": [[32, 38], [63, 64]] }
  ],
  "edges": [
    { "id": "A->B#0", "source": "A", "target": "B",
      "stroke": "normal", "start": "none", "end": "arrow",
      "label": { "kind": "text", "text": "go" }, "span": [15, 38] }
  ],
  "subgraphs": [
    { "id": "G", "title": { "kind": "text", "text": "Group" }, "direction": null,
      "span": [41, 70] }
  ],
  "classDefs": {}, "classAssignments": [], "styles": [], "links": [],
  "accessibility": { "title": null, "description": null },
  "diagnostics": []
}
```

**Stage 3: Layout Graph** (`merfolk.layout`, ELK JSON profile, sizes measured, no positions)
```json
{
  "format": "merfolk.layout", "version": "0.1",
  "id": "root",
  "layoutOptions": { "elk.direction": "RIGHT", "elk.json.shapeCoords": "ROOT", "elk.json.edgeCoords": "ROOT" },
  "children": [
    { "id": "A", "width": 70, "height": 40,
      "labels": [{ "text": "Start", "width": 34, "height": 17 }],
      "ext": { "merfolk": { "semantic": "node:A", "shape": "rect" } } },
    { "id": "G", "ext": { "merfolk": { "semantic": "subgraph:G", "titleBand": 22 } },
      "labels": [{ "text": "Group", "width": 40, "height": 17 }],
      "layoutOptions": { "elk.padding": "[top=30,left=20,bottom=18,right=20]" },
      "children": [
        { "id": "B", "width": 60, "height": 40,
          "labels": [{ "text": "End", "width": 26, "height": 17 }],
          "ext": { "merfolk": { "semantic": "node:B", "shape": "round" } } }
      ] }
  ],
  "edges": [
    { "id": "A->B#0", "sources": ["A"], "targets": ["B"],
      "labels": [{ "text": "go", "width": 16, "height": 17 }],
      "ext": { "merfolk": { "semantic": "edge:A->B#0", "curve": "basis" } } }
  ]
}
```
Note: `ext` is a merfolk extension key. Whether elkjs preserves unknown keys through layout is **unverified**. If it does not, the adapter keeps a side table keyed by id.

**Stage 4: Positioned Layout** (same schema, geometry filled, absolute coords)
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
          "labels": [{ "text": "End", "x": 167, "y": 57.5, "width": 26, "height": 17 }] }
      ] }
  ],
  "edges": [
    { "id": "A->B#0", "sources": ["A"], "targets": ["B"],
      "sections": [{ "id": "s0", "startPoint": { "x": 78, "y": 66 }, "endPoint": { "x": 150, "y": 66 },
                     "bendPoints": [], "incomingShape": "A", "outgoingShape": "B" }],
      "labels": [{ "text": "go", "x": 106, "y": 57.5, "width": 16, "height": 17 }] }
  ]
}
```

**Stage 5: Scene / display list** (`merfolk.scene`, public; theme-resolved, text pre-broken, markers expanded)
```json
{
  "format": "merfolk.scene", "version": "0.1",
  "size": { "w": 238, "h": 112 }, "background": "#FFFFFFFF",
  "fonts": [{ "id": "f0", "family": ["trebuchet ms", "verdana", "arial", "sans-serif"], "size": 14, "weight": 400 }],
  "items": [
    { "op": "group", "id": "subgraph:G", "span": [41, 70], "role": "group", "label": "Group", "children": [
      { "op": "rect", "x": 130, "y": 8, "w": 100, "h": 96, "r": 0,
        "fill": "#FFFFDEFF", "stroke": { "color": "#AAAA33FF", "width": 1 } },
      { "op": "text", "font": "f0", "color": "#333333FF", "align": "center",
        "lines": [{ "text": "Group", "x": 180, "baseline": 24 }] } ] },
    { "op": "group", "id": "edge:A->B#0", "span": [15, 38], "role": "edge", "children": [
      { "op": "path", "d": [["M", 78, 66], ["L", 140, 66]],
        "stroke": { "color": "#333333FF", "width": 2, "cap": "butt" } },
      { "op": "path", "d": [["M", 150, 66], ["L", 140, 61], ["L", 140, 71], ["Z"]], "fill": "#333333FF" },
      { "op": "rect", "x": 106, "y": 57.5, "w": 16, "h": 17, "fill": "#E8E8E8CC" },
      { "op": "text", "font": "f0", "color": "#333333FF", "align": "center",
        "lines": [{ "text": "go", "x": 114, "baseline": 70 }] } ] },
    { "op": "group", "id": "node:A", "span": [15, 23], "role": "node", "label": "Start", "children": [
      { "op": "rect", "x": 8, "y": 46, "w": 70, "h": 40, "r": 0,
        "fill": "#ECECFFFF", "stroke": { "color": "#9370DBFF", "width": 1 } },
      { "op": "text", "font": "f0", "color": "#333333FF", "align": "center",
        "lines": [{ "text": "Start", "x": 43, "baseline": 70 }] } ] },
    { "op": "group", "id": "node:B", "span": [32, 38], "role": "node", "label": "End", "children": [
      { "op": "rect", "x": 150, "y": 46, "w": 60, "h": 40, "r": 5,
        "fill": "#ECECFFFF", "stroke": { "color": "#9370DBFF", "width": 1 } },
      { "op": "text", "font": "f0", "color": "#333333FF", "align": "center",
        "lines": [{ "text": "End", "x": 180, "baseline": 70 }] } ] }
  ]
}
```
The theme colors shown approximate Mermaid's default theme and are illustrative only.

Scene primitive set (proposal, keep it tiny like xdot/usvg):
- `group`: `id`, `span`, `role`, `label`, optional `transform`/`opacity`/`clip`.
- `path`: M/L/C/Q/Z in absolute coordinates.
- `rect`: with corner radius.
- `ellipse`.
- `text`: font ref, color, alignment, pre-broken `lines[]` with baselines, optional rich runs (bold/italic/code/link) for markdown labels.
- `image`: asset ref.

Paint is `fill` + `stroke` (width, dash array, cap, join). Gradients and shadows are deferred. Hand-drawn `look` (rough.js style) is resolved to paths at scene-build time, so renderers stay dumb.

## 6. Open questions / uncertain items
- Whether elkjs round-trips unknown properties (`ext`) on nodes and edges (**unverified**). This affects whether the adapter needs a side table.
- Exact JISON vs Langium status per Mermaid v12 family (**unverified**).
- Whether merman exposes any renderer-neutral display list (**not exhaustively checked**). If it does, merfolk could consume or contribute instead of duplicating.
- The Scene binary encoding (FlatBuffers vs custom) and the UniFFI marshalling cost need benchmarks on mid-range Android devices.
- Typed shapes vs flattened paths in the Scene. Paths keep renderers trivial. Typed shapes (as in D2) enable restyling without re-layout. Possible compromise: paths plus a `shape` hint on the group.
- GEXF 1.3 release date not confirmed.

## Implications for merfolk
1. **Do not wait for or adopt a generic standard for the semantic model.** Define `merfolk.<family>` typed models, starting with flowchart and sequence. Share common atoms: `Label` (text/markdown), `Span`, `ClassRef`, `Link`, `Accessibility`, and `Diagnostic`.
2. **Adopt an ELK JSON profile (absolute coordinates) for the Layout Graph / Positioned Layout.** This gives interop with elkjs and ELK for free and a clean "bring your own layout/positions" story. Write the profile spec as a short doc plus a JSON Schema.
3. **Make the Scene the universal positioned output and the native-view contract.** It should be tiny, theme-resolved, text pre-broken, with semantic ids and spans for hit-testing, accessibility and source navigation. This is merfolk's main differentiator relative to SVG-centric projects.
4. **Make text measurement an injected service**, with platform implementations plus a deterministic bundled-metrics implementation for tests. Split style into metric and paint subsets.
5. **Keep the CST/AST unstable.** Make the semantic model with spans and LSP-shaped diagnostics the stable parse output. Support lenient partial rendering.
6. **Do not write a tree-sitter grammar.** Recommend or contribute to merman's `tree-sitter-mermaid`.
7. **Source of truth**: Rust + serde (portable subset) → schemars JSON Schema (published) → quicktype/typeshare/specta for other languages. Use UniFFI for APIs and a binary buffer for Scene transport. Envelope every format with `format` + `version`, ignore unknown fields, use open enums, put extensions in an `ext` namespace, and ship migrations.
8. **Evaluate merman seriously before building parser/layout from scratch.** It already has per-family Rust semantic models, dagre and ELK ports, a tree-sitter grammar and mobile bindings (Apache-2.0/MIT). Possible postures:
   - (a) depend on `merman-core`/`merman-model` for parsing and focus merfolk on the layout-graph/scene/native-view layers;
   - (b) contribute a scene/display-list layer upstream;
   - (c) differentiate deliberately (mobile-first perf, renderer-neutral scene, stable public IRs).

   This is a strategic decision for the maintainers.
9. **Offer compat adapters early**: Mermaid `LayoutData` in and out (lets merfolk layouts plug into mermaid.js via `registerLayoutLoaders`, and lets mermaid.js-parsed diagrams render natively), ELK, Excalidraw, draw.io and React Flow exports.

## Sources
- ELK JSON format: https://eclipse.dev/elk/documentation/tooldevelopers/graphdatastructure/jsonformat.html
- ELK coordinate system: https://eclipse.dev/elk/documentation/tooldevelopers/graphdatastructure/coordinatesystem.html
- elkjs: https://github.com/kieler/elkjs
- JSON Graph Format: https://jsongraphformat.info/ and https://github.com/jsongraph/json-graph-specification
- Graphviz JSON output: https://graphviz.org/docs/outputs/json/
- Graphviz xdot: https://graphviz.org/docs/outputs/canon/#xdot
- GraphML: http://graphml.graphdrawing.org/
- GEXF: https://gexf.net/
- Cytoscape.js elements JSON: https://js.cytoscape.org/#notation/elements-json
- React Flow Node type: https://reactflow.dev/api-reference/types/node
- Excalidraw JSON schema: https://docs.excalidraw.com/docs/codebase/json-schema
- mermaid-to-excalidraw: https://github.com/excalidraw/mermaid-to-excalidraw
- tldraw persistence: https://tldraw.dev/docs/persistence
- draw.io file format (mxGraph): https://www.drawio.com/doc/faq/save-file-formats
- D2 d2target: https://pkg.go.dev/oss.terrastruct.com/d2/d2target and https://github.com/terrastruct/d2/blob/v0.6.5/d2target/d2target.go
- Mermaid rendering-util types: https://github.com/mermaid-js/mermaid/blob/develop/packages/mermaid/src/rendering-util/types.ts
- Mermaid Layout Maker's Guide: https://mermaid.js.org/community/layout-makers-guide.html
- Mermaid render.d.ts (registerLayoutLoaders): https://unpkg.com/mermaid@11.2.0/dist/rendering-util/render.d.ts
- @mermaid-js/parser: https://www.npmjs.com/package/@mermaid-js/parser and https://github.com/mermaid-js/mermaid/tree/develop/packages/parser
- mermaid npm registry (versions): https://registry.npmjs.org/mermaid
- mermaid-ast: https://github.com/neongreen/mermaid-ast
- merman: https://github.com/Latias94/merman (ADR-0010 https://github.com/Latias94/merman/blob/main/docs/adr/0010-semantic-model-boundary.md, ADR-0011 https://github.com/Latias94/merman/blob/main/docs/adr/0011-semantic-model-versioning.md)
- merman-core docs: https://docs.rs/crate/merman-core/0.7.0
- merman tree-sitter-mermaid: https://github.com/Latias94/merman/tree/main/distribution/tree-sitter-mermaid
- flutter_mermaid_native: https://github.com/rutvik110/flutter_mermaid_native
- monaqa/tree-sitter-mermaid: https://github.com/monaqa/tree-sitter-mermaid
- pappasam/tree-sitter-mermaid: https://github.com/pappasam/tree-sitter-mermaid
- tree-sitter: https://github.com/tree-sitter/tree-sitter
- rowan: https://github.com/rust-analyzer/rowan ; rust-analyzer syntax docs: https://github.com/rust-lang/rust-analyzer/blob/master/docs/book/src/contributing/syntax.md
- Roslyn red-green trees (Eric Lippert): https://ericlippert.com/2012/06/08/red-green-trees/
- Lottie spec: https://lottie.github.io/lottie-spec/latest/ ; v1.0 announcement: https://www.linuxfoundation.org/press/lottie-animation-community-announces-lottie-v1.0-specification
- Figma Kiwi / .fig notes: https://github.com/evanw/kiwi and https://grida.co/docs/wg/feat-fig/glossary/fig.kiwi
- typeshare: https://github.com/1Password/typeshare
- specta: https://github.com/specta-rs/specta
- schemars: https://github.com/GREsau/schemars
- quicktype: https://github.com/glideapps/quicktype
- typify: https://github.com/oxidecomputer/typify
- UniFFI: https://github.com/mozilla/uniffi-rs
- FlatBuffers: https://github.com/google/flatbuffers
- usvg/resvg: https://github.com/linebender/resvg
