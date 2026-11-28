# Architecture: pipeline, semantic model and conformance

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

- Date: 2026-11-01T18:12-08:00, revised 2026-11-16T01:05-08:00
- Status: Proposed. Partly replaced; see the note below.
- Authors: coordinator + writing subagent
- ADRs: [0004 — Layered pipeline and stability tiers](../../decisions/0004-layered-architecture-and-public-formats.md) · [0006 — Mermaid compatibility target and conformance](../../decisions/0006-mermaid-compatibility-target-and-conformance.md) · [0007 — Default layout engine and adaptive policy](../../decisions/0007-default-layout-engine-and-adaptive-policy.md) (replaces 0005)
- Builds on: [0009 — Two native implementations, Kotlin and Swift](../../decisions/0009-two-native-implementations.md), which supersedes 0003 (Rust core)

> **Partly replaced (2026-11-16).** merfolk is now two native implementations, Kotlin for Android and Swift for iOS, with no Rust ([ADR 0009](../../decisions/0009-two-native-implementations.md)).
>
> - **Still holds here:** the pipeline stages (§1, §3), the semantic model (§3.2), the diagnostics shape, element ids (§4), the diagram families and their order (§9), the conformance approach (§9) and the limits (§12).
> - **Replaced by the [native architecture doc](../../design/2026-11-16-native-architecture.md):** the Rust core and crates (§10), the native boundary (FFI) and `.so` size budgets (§2), the FlatBuffers scene bytes (§3.5), versioned public formats (§4), the resumable measurement job (§7), the platform packages (§11) and the milestones (§13). Its caching table (§9 there) is the one cache-key definition.
> - **Replaced by the [layout-strategy doc](../../design/2026-11-01-layout-strategy.md):** layout engines (§8).
> - **Theme (§6):** the [theming doc](../../design/2026-11-01-theming-and-look.md) is authoritative.
>
> The replaced sections keep their headings, so older links still land, but their bodies are now pointers. The earlier text is in git history (commit `3dc70b4` and before).

**Sources.** Every number is tagged with where it comes from. Research notes are in `docs/research/`:

| Tag | Source |
|---|---|
| [MI] | `2026-11-01-mermaid-internals.md` |
| [PA] | `2026-11-01-prior-art.md` |
| [LE] | `2026-11-01-layout-engines.md` |
| [RTV] | `2026-11-01-rendering-text-and-views.md` |
| [IR] | `2026-11-01-ir-and-interchange-formats.md` |
| [MDD] | `2026-11-01-merman-deep-dive.md` |
| [NA] | `docs/design/2026-11-16-native-architecture.md` |

"(proposed threshold)" marks a pass/fail number this doc introduces, which the owner can tune. "(est.)" marks an estimate from the notes.

---

## 1. Summary

merfolk is a pipeline of stages: source → parse (with diagnostics) → semantic model → plan and measure text → layout → scene → native view. Kotlin and Swift run the same stages under the same names. The stage types, and which are stable, preview or internal, are listed in [NA §3].

A host can stop early: parse only, for linters and editors, or go all the way to a native view. The stages between the model and the view are internal, so they can change without breaking hosts.

This doc covers the semantic model (§3.2), ids (§4), a worked example (§5), the compatibility target and the conformance harness (§9), and limits (§12).

## 2. Constraints that shape the architecture

- **Native iOS and Android apps come first.** KMP/CMP hosts are a possible second wave; web, Flutter and React Native later. The Kotlin core has no Android dependencies, so it does not assume Android-only Kotlin [ADR 0009].
- **Untrusted input.** Sources come from users and LLMs, and they may be streamed token by token [RTV §3.3].
- **The wedge is the view layer.** That means per-element accessibility, hit-testing and streaming-safe rendering. No existing mobile library exposes these [PA §5].

The size budgets and the native-boundary constraints that used to be here were specific to a Rust core. They no longer apply.

## 3. Layers

The stage table, with types and stability tiers, is [NA §3]. The notes below add what that table does not say.

### 3.1 Syntax: internal

- A hand-written lexer with modes per family feeds a hand-written parser with an **explicit stack, not recursion on input depth** [NA §3, §10].
- Source ranges are UTF-16 code-unit offsets, plus 1-based line and column [NA §3].
- Mermaid documents are typically < 10 KB. Full reparse per edit is expected to take well under 1 ms (est., to be benchmarked), so incremental reparse is not a core requirement [IR §3.2].
- The syntax tree is internal and never a public format.
- We do not write a tree-sitter grammar. We point editors at merman's `tree-sitter-mermaid` 0.3.1 (MIT, 37 families) [IR §3.2].
- The preprocess stage is ported exactly: CRLF, the frontmatter scanner, `%%{init}%%` directives, `%%` comments, `#entity;` encoding and attribute-quote rewriting [MI §2, "Implications" §3].

### 3.2 Semantic Model: per family, preview tier

- There is one typed model per family. Families share only common atoms: `Label` (text/markdown runs), source range, `ClassRef`, `Link`/`ClickAction`, `Accessibility` and `Diagnostic` [IR "Implications" §1].
- The model holds `classDef`, `style`, `linkStyle`, `click`, `accTitle`/`accDescr` and frontmatter config as *unresolved* references. Theme resolution happens later [IR §5.1].
- Source ranges sit on every entity: the definition site plus all reference sites. They enable "tap a node → jump to source" [IR §3.2].
- **Two parse modes.** *Strict* matches Mermaid's accept or reject. *Lenient*, the default in views, returns a partial model plus diagnostics. Each diagnostic has a code, a severity, a message and a source range [NA §3].
- There is a best-effort **Mermaid-DB projection** where it is cheap. It mirrors `FlowDB`'s vertices, edges, classes and subgraphs [MI §4], and lets the harness diff against `diagram.db` dumps (§9).
- The model is a *preview* API: public, but it may change in a minor release [NA §3]. It becomes stable per family. A Mermaid baseline upgrade may force a breaking change, as in merman's ADR-0011 [IR §1.12].

### 3.3 Layout input: internal

- **Graph families** (flowchart, class, state, ER, and later requirement, architecture and mindmap) build an internal layout graph for the shared layout engine. The engine is in the [layout-strategy doc](../../design/2026-11-01-layout-strategy.md).
- **Other families** compute geometry directly in family code: sequence, gantt, timeline, gitGraph, pie, xychart, quadrant, kanban, packet and so on. This is "arithmetic over text sizes" [LE TL;DR, §1].
- ELK JSON is not the engine's data model. It may come back later as an import and export adapter.

### 3.4 Positioned Layout: internal

The layout result is internal. The conformance corpus writes it as `layout.json` for comparison [NA §6.1]. Exports such as Excalidraw, draw.io or React Flow would be later adapters [IR §5.1].

### 3.5 Scene: internal

The scene is the one positioned output for every family. It is an immutable in-memory object, described in [NA §3]. The colour model (theme tokens, `classDef` literals) is in the [theming doc §3](../../design/2026-11-01-theming-and-look.md). What it caches under is in [NA §9].

- **The core expands** markers and arrowheads into plain paths [RTV §5.1]. Text stays text. It is never outlined into glyphs, which keeps it selectable and accessible [PA "Avoid"].
- **Core helpers over the scene:** hit-testing with priority node > edge label > edge > cluster, and accessibility order [NA §8].
- **`click` is data.** It is never executed. The host gets a tap event with the click action [NA §8].

## 4. Ids and units

- **Ids** are strings. User ids are kept verbatim, and generated ids are deterministic. The format (`node:A`, `edge:A->B#0`, `cluster:S`) is in [NA §3]. Stable ids make diffing, animation and stable accessibility focus possible.
- **Units** are logical points, y-down, with the origin at the top left.

The versioned public formats that used to be here (envelopes, migrations, generated schemas) were dropped; see [ADR 0004](../../decisions/0004-layered-architecture-and-public-formats.md).

## 5. Worked example: a tiny flowchart

Adapted from [IR §5.3]. Offsets are UTF-16 units (here equal to bytes, since the source is ASCII).

**Source** (71 bytes)
```mermaid
flowchart LR
  A[Start] -->|go| B(End)
  subgraph G[Group]
    B
  end
```

**Semantic Model** (flowchart)
```json
{
  "baseline": "mermaid@12.2.0",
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

The later stages of this example (measurement, layout and scene) are not repeated here. A conformance fixture holds each of them as a file [NA §6.1].

## 6. Theme

The [theming doc](../../design/2026-11-01-theming-and-look.md) is authoritative for token tiers (metric, geometry, paint: dash patterns are geometry), precedence, the Mermaid theme ports and `classDef` colours. What each tier invalidates is in [NA §9].

## 7. Text measurement

**Principle: measure with what you draw with** [RTV TL;DR].

- **The interface** is an ordinary in-process call: one deduplicated batch per render, with the planner allowed to re-measure [NA §4]. Font scaling belongs to the measurer.
- **Two measurers:** the platform one (CoreText on iOS, `StaticLayout` on Android), and a deterministic test measurer that gives the same numbers in Kotlin and Swift [NA §4.1].
- **Measured lines go into the scene.** Renderers draw lines as given and **never re-wrap** [IR §5.1 item 4].
- **Every measurer has a fingerprint** (font set, OS version, text-size setting, locale). It is part of the cache key [NA §9].
- **All or nothing.** If the platform measurer fails, the whole render uses the test measurer and reports a warning. Two metric systems are never mixed in one layout [NA §4].
- **From merman we keep one lesson** (its ADR-0086): no vendored font tables, because matching tables "did not prove … the same fonts" [RTV §1.1, §1.2].

### 7.1 Protocol

Replaced by [NA §4]. The resumable two-phase job existed to cross a native boundary; there is no such boundary now.

## 8. Layout engines

Replaced by the [layout-strategy doc](../../design/2026-11-01-layout-strategy.md) and [ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md). Their stance is "Mermaid semantics, merfolk geometry": no merfolk mode reproduces Mermaid's graph layout, and the adaptive phone-fit planner is the default in views.

Two points from this section still hold:

- **Stability under edits:** declaration order breaks every tie, and ids are stable [LE §3]. While a chat reply streams in, the view redraws at statement boundaries [NA §7].
- **Bounded work:** layout has node and edge caps, iteration budgets and cooperative cancellation, checked between phases and inside loops [NA §5, §10]. This follows merman's `OperationControl` [MDD "Recommendation"].

## 9. Compatibility target and conformance

- **Pin Mermaid 12.2.0**, released 2026-10-13 [MI §1]. Every golden file records the version.
- **Family order:** flowchart, then sequence, then class, state and ER [NA §11]. These five are Mermaid's Tier 1 [MI "Implications" §2]. In the noisy GitHub counts, `flowchart TD` has about 936k hits and `sequenceDiagram` about 717k [MI §1].
- **Defer** `-beta` diagrams, ZenUML, KaTeX and HTML labels beyond a sanitized subset [MI "Implications" §2, §8].

### 9.1 Oracle recorder

`tools/oracle/` is a Node/Playwright script [NA §2]. It runs pinned `mermaid@12.2.0` in headless Chromium with:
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

The contract is the one in [ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md): language conformance for every family, geometry conformance only where Mermaid's maths is ported.

| Stage | merfolk side | Oracle | Pass rule |
|---|---|---|---|
| Accept/reject | parser, strict mode | (1) | must agree. Error text need not match [MI "Implications" §3] |
| Semantics | Mermaid-DB projection of the semantic model | (2) | normalized JSON equality, with a documented residual list |
| Geometry, arithmetic families only (sequence, gantt, pie, …) | positioned output at the `unadapted` policy, **fed the oracle's recorded sizes** | (3) | coordinates within ε (proposed: 1 px) |
| Geometry, graph families | merfolk's own layout | none | quality metrics and invariants, not geometry diffs ([layout-strategy §8](../../design/2026-11-01-layout-strategy.md)) |
| Render (loose) | scene → image | (4) | loose image gate only, last [MI "Implications" §9] |

- **Replaying recorded sizes** separates layout bugs from font-metric differences [MI "Implications" §5].
- **Kotlin and Swift must agree.** Every fixture runs in both CI pipelines under the test measurer [NA §6]. iOS and Android output is identical only under that measurer; on devices, fonts differ.

### 9.3 Corpus and fuzzing

- **Primary corpus:** Mermaid's ~2,150 e2e `.mmd` fixtures, all MIT [MI §7]. Per family: flowchart 400, class 285, ER 206, sequence 193, state 103 + 42.
- Also: the parser `*.spec.js` db assertions, which are the de facto grammar spec, and the 45 `*.sizes.json` layout fixtures [MI §2, §7].
- **Secondary:** merman's 4,056 `.mmd` and 3,737 pinned upstream SVGs, **pending a per-file provenance/licence check** in its `fixtures/README.md` [MDD §4, "Recommendation"].
- **Fuzzing:** per family, seeded from the corpus: Jazzer on the JVM, libFuzzer through SwiftPM [NA §10]. **Differential accept/reject** testing against pinned Mermaid runs in CI [PA "Reuse"].
- **Scene and image checks:** the corpus compares scenes between Kotlin and Swift; image goldens are per platform ([theming doc §7](../../design/2026-11-01-theming-and-look.md)).

## 10. Rust workspace

Replaced by the repo and package layout in [NA §2].

## 11. Platform packages

Replaced by [NA §2] (packages) and [NA §8] (host view API).

## 12. Security and resource limits

- **Defaults, all host-configurable,** are in [NA §10]: source length and edge count match Mermaid's `maxTextSize` and `maxEdges` [MI §2], plus caps on nodes, subgraph nesting and label length. Render time is the host's choice, enforced by cancellation.
- **Validate before layout.** Bad sizes or edge ends become a diagnostic, never a layout call [NA §10].
- **No recursion on attacker-controlled depth.** The parser uses an explicit stack; layout recursion over subgraphs is bounded by the nesting cap. Hitting a limit gives a diagnostic, never a crash [NA §10].
- **Never auto-execute or auto-open.** `click`, `href` and callbacks are handed to the host as data [RTV §3.2].

## 13. Milestones

Replaced by the milestone table in [NA §12]: (1) walking skeleton, (2) Pele layout port, (3) full flowchart and phone fit, (4) sequence, (5) state, class and ER.

## 14. Open questions / reviewer notes

The writing subagent's flags from 2026-11-01, with their status on 2026-11-16.

1. **Default engine vs Mermaid 12's ELK default.** Settled: merfolk uses its own geometry for graph families and does not claim Mermaid's layout ([ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md)).
2. **A bit-identical dagre path vs better compound handling.** Moot: there is no dagre engine.
3. **Mermaid 12's default look needs gradients and shadows.** Settled by the [theming doc](../../design/2026-11-01-theming-and-look.md): v1 is solid colours plus a hard offset shadow, which needs no blur.
4. **The ELK module and licensing.** Moot: ELK is deferred ([ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md)).
5. **A public measurement format.** Moot: measurement is an in-process interface, preview tier [NA §3, §4].
6. **Literal `classDef` colours ignore dark mode.** Still true, as in Mermaid; see the [theming doc §4](../../design/2026-11-01-theming-and-look.md). An opt-in contrast adjustment could come later.
7. **Positioning.** Settled: phone-fit layout is the default in views ([ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md)).
8. **Semantic-model stability is bounded by the baseline.** Still true (§3.2).
9. **Thresholds** (conformance percentages, ε, limits) are proposals, not research findings. Still true.

## 15. History

- 2026-11-01T18:12-08:00 — Proposed.
- 2026-11-01T19:00-08:00 — Owner input on the §14 reviewer notes:
  - **§14.4: the ELK module is deferred, possibly indefinitely.** Drop `merfolk-layout-elk` from §10 and from M5, and ADR 0002 stays unamended.
  - **§14.1: the default engine is reopened.** The owner leans toward a mobile-tuned engine, possibly reusing Pele's work. A layout-strategy design doc will follow.
  - **§14.3: the default look leans neo-first, or a mobile-specific look**, customizable per client, with defined graceful-degradation paths for gradients and shadows. A theming/look design doc will follow.

  §8.2 and §13 will be revised once those docs land.
- 2026-11-01T19:23-08:00 — **§8.2 is superseded** by the [layout-strategy design doc](../../design/2026-11-01-layout-strategy.md) and [ADR 0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md) (both Proposed). §8.3, §9.2 and the M0/M1 rows of §13 need matching edits once those are accepted.
- 2026-11-16T01:05-08:00 — Brought in line with the two-native decision ([ADR 0009](../../decisions/0009-two-native-implementations.md)), the owner scope decisions ([ADR 0008](../../decisions/0008-owner-scope-decisions-2026-11-15.md)), the [native architecture doc](../../design/2026-11-16-native-architecture.md) and the revised layout strategy. Removes the contradictions listed in the [design review](2026-11-10-design-review.md) §5.
  - Added the note at the top saying which sections hold and which are replaced.
  - Replaced by pointers: the Rust workspace and crates (§10), platform packages (§11), the milestone table (§13), the resumable measurement job (§7.1), layout engines (§8, including the dagre default and the `merfolk-layout-elk` module), the theme split (§6), the scene encoding (§3.5) and the versioned public formats (§4). The worked example (§5) keeps only the source and the semantic model.
  - §3: the layout graph, positioned layout and scene are internal, not public formats. The parser uses an explicit stack, not recursive descent. Ranges are UTF-16. Lenient mode is the default in views.
  - §6: the two-tier theme split, "paints are theme tokens, not colours" and the three-level precedence give way to the theming doc (three tiers, dash is geometry, tokens or `classDef` literals, one four-level order).
  - §3.5, §7: three cache-key definitions give way to the caching table in the native architecture doc. The per-request measurement fallback becomes all or nothing.
  - §8.4: "keep the last good render until the fence closes" is replaced by progressive streaming.
  - §9: the dagre and ELK engine pairing is replaced by the conformance contract in ADR 0007. Kotlin and Swift agreement is checked by the corpus; identical output across iOS and Android is claimed only under the test measurer. The oracle moves to `tools/oracle/`. Fuzzing uses Jazzer and libFuzzer.
  - §12: the 250 ms layout deadline gives way to host-enforced cancellation and work budgets.
  - §14: each reviewer note now has a status.
