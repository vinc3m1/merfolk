# merman deep dive: build on it, contribute, fork, or borrow?

Date: 2026-11-01T17:53-08:00
Author: merfolk research notes
## TL;DR

- **merman is real, very large and very active.** It has 34 workspace crates, about 1.35M lines of Rust (tests included), 37 Mermaid families in its "primary SVG matrix", and about 14,000 `#[test]` functions. The fixture corpus is 202 MB: 4,056 `.mmd` inputs and 3,737 pinned upstream SVGs. It is the most complete headless Mermaid implementation we know of.
- **The output is SVG-first.** Main ships SVG (three pipelines), PNG/JPEG/PDF made from that SVG, ASCII, and JSON (semantic, layout and partial edge geometry). There is **no renderer-neutral display list on `main`**. A `DrawingList` design exists only on the unmerged branch `refactor/renderer-neutral-drawing-list`, which is 402 commits ahead of and 2,612 behind `main`, with its last commit on 2026-09-09. Issue #114, which asks for it, is still open.
- **The mobile bindings do not draw anything.** The Swift binding (UniFFI) and the Kotlin binding (JNI) return SVG strings, JSON or bytes. The default mobile artifacts leave out PNG/JPEG/PDF. Neither UIKit nor the Android framework can render general SVG at runtime, so the host still needs an SVG renderer of its own (AndroidSVG, resvg, or a WebView). "No WebView" applies to generating the SVG, not to displaying it.
- **The binaries are large for mobile.** In the v0.9.2 AAR, `libmerman_android_jni.so` (arm64) is 15.6 MB uncompressed and 7.6 MB deflated, and that build has no math. The v0.9.3 XCFramework zip is 300.9 MB (static slices; the size after linking is not documented). Brotli-compressed Web WASM is about 4.3–4.8 MB.
- **Text measurement is pluggable, and that is a strength.** There is a `TextMeasurer` trait plus a synchronous host callback with 19 protocol operations across C, UniFFI and JNI. The built-in fallback is a font-agnostic heuristic, because ADR-0086 deleted the bundled Chrome font tables. merman bundles no fonts apart from KaTeX fonts for math.
- **Bus factor is 1, and most of the code is clearly AI-generated.** One maintainer has 8,233 of about 8,290 commits. The next human contributor has 8. The project runs at 134–474 commits a week. The repo has `.agents/skills/*`, plans that say "Codex goal session owns implementation", and 294 AI session or verification logs under `docs/knowledge/`. There are 1,635 Markdown files (about 249k lines) of process documentation.
- **It responds quickly to outsiders but churns heavily.** Issues usually close within a day, and all 16 external PRs except one were merged within 1–2 days. There is no CLA. On the other hand, it went from 0.1.0 to 0.9.3 in 8 months across about 30 releases with 8 upgrade guides. ABI 2 was retired for ABI 3, the UniFFI API is at v7, and the Options JSON schema is at v3.
- **Desktop speed is good.** On an M4 Pro, `flowchart_medium` takes about 1.7 ms, `flowchart_large` about 11.5 ms, `sequence_medium` about 0.42 ms and `pie_medium` about 53 µs. Tiny diagrams have about 40–80 µs of fixed cost. **There are no mobile-device benchmarks**, and I found no headline allocation numbers.
- **Licensing:** merman's own code is MIT OR Apache-2.0, which is compatible with ours. **The default features pull in `merman-elk-layered`, which is EPL-2.0**, and math adds OFL-1.1 KaTeX fonts.
- **Recommendation: (d), build independently and borrow ideas.** In particular, use merman's fixture corpus and SVG output as a differential test oracle. If merfolk chooses a Rust core, evaluate depending on the small MIT/Apache leaf crates `dugong-graphlib`/`dugong` (dagre port) and possibly `manatee` (COSE/FCoSE). Revisit (b) if DrawingList lands on `main`.

---

## Method

- Shallow clone of `main` at `e94362754` (2026-11-01 15:21 UTC) into a scratch folder. I only read it, with `grep`/`find`/`wc`/`sed`, and never built or ran it.
- `gh api` for repo metadata, contributors, releases, issues, PRs, branches, the DrawingList branch comparison and weekly participation stats.
- One release asset, `merman-android-v0.9.2.aar`, was downloaded and inspected with `unzip -lv` only, to read the `.so` sizes.
- Line counts are raw `wc -l` over `*.rs` and include comments and blank lines. "src" excludes `tests/` and `generated/` directories, but inline `#[cfg(test)]` modules are counted as src, so these numbers are approximate.

## 1. Architecture

### Crate graph (internal dependencies, from `[dependencies]` in each `Cargo.toml`)

```text
merman-model            (no internal deps)
merman-markup        -> merman-model
merman-core          -> merman-model, merman-markup                 (detect, preprocess, config, parse, sanitize)
merman-render        -> merman-model, merman-markup, merman-theme-contract,
                        dugong(-> dugong-graphlib), manatee, merman-layout-elk(-> merman-elk-layered),
                        roughr, merman-unicode-linebreak            (layout + SVG, per family)
merman-export        -> merman-model, merman-render                 (resvg/krilla PNG/JPEG/PDF)
merman (facade)      -> core, render, export, ascii, analysis, editor-core, theme-contract, ...
merman-bindings-core -> merman, merman-analysis, merman-theme-contract  (JSON operation model)
merman-ffi           -> merman, bindings-core, export   (C ABI 3, only crate with heavy unsafe)
merman-uniffi        -> merman, bindings-core           (Swift/Kotlin/Python)
merman-android-jni   -> bindings-core                   (RegisterNatives JNI; used by the AAR)
merman-wasm / -wasi / -node / -typst-plugin / -lsp / -cli / -rustdoc ...
```

The defaults of the `merman` facade are `all-diagrams`, `svg`, `layout-cytoscape` and `layout-elk` (`crates/merman/Cargo.toml:356`).

### Size by crate (approximate lines of Rust; src / tests dir / generated)

| Crate | src | tests | generated |
|---|---:|---:|---:|
| merman-render | 410,363 | 140,820 | 175 |
| merman-core | 144,579 | 27,326 | 25,986 |
| merman-ascii | 99,731 | 27,714 | 0 |
| xtask (fixture/parity tooling) | 78,405 | 582 | 17 |
| merman-elk-layered (EPL-2.0 ELK port) | 55,299 | 20 | 0 |
| merman-cli | 35,196 | 15,755 | 882 |
| merman-model | 30,518 | 118 | 0 |
| merman-bindings-core | 26,559 | 1,860 | 939 |
| dugong (dagre port) | 17,938 | 9,218 | 0 |
| manatee (COSE/FCoSE port) | 13,768 | 45 | 0 |
| dugong-graphlib | 4,139 | 3,613 | 0 |
| merman-uniffi | 5,400 | 0 | 250 |
| merman-android-jni | 1,500 | 200 | 0 |
| **All crates** | | | **1,350,889 total** |

Inside `merman-render`, about 147k lines sit under `src/svg/` (the per-family "parity" SVG emitters) and about 276k lines are outside it (per-family layout, theme, text and math). **Layout and SVG painting are organised per family and are tightly coupled.** Layout is computed per output operation, and `docs/rendering/HEADLESS_LAYOUT.md` states that layout JSON is "not a JSON-first stage" and intentionally not a reusable input to SVG.

### Layer boundaries (from CONTEXT.md and the ADRs)

- **Family-owned architecture** (ADR-0073). Each Mermaid family owns its semantic construction, typed layout and SVG emission behind one "Headless Render Operation". Public adapters "do not rebuild that flow".
- **Semantic model boundary** (ADR-0010/0011/0099). `Renderer::parse_semantic()` returns a lean typed `SemanticDiagramModel` without theme or presentation data. This part is clean and could in principle be adopted on its own via `merman-core`.
- **Rendering strategy.** ADR-0042 considered embedding Mermaid JS and rejected it in favour of pure Rust (ADR-0043): dagre-compatible `dugong` plus a pluggable `TextMeasurer`. ADR-0043 says explicitly that the layout engine should stay usable by "non-DOM renderers like canvas". In practice, only SVG and things derived from SVG ship.
- **Parity policy** (ADR-0014, AGENTS.md). The goal is "source-backed semantic and structural convergence" with pinned Mermaid; the dev branch targets `@12.2.0`, and 0.9.3 targets 12.1.0. Fixture-specific hacks are banned (ADR-0062). Text measurement, `getBBox`, `foreignObject` and RoughJS are documented "bounded residuals".

### Diagram coverage and fidelity (`docs/alignment/STATUS.md`)

- 37 families are in the primary SVG matrix: flowchart, sequence, class, state, er, gantt, pie, journey, timeline, gitgraph, mindmap, kanban, c4, block, packet, radar, requirement, architecture, quadrantchart, sankey, treemap, xychart, treeView, ishikawa, eventmodeling, error, info, venn, swimlane, railroad (and its EBNF/ABNF/PEG variants), wardley, cynefin, usecase and agentflow. ZenUML has a separate external comparison lane.
- "Admission" means semantic, layout and SVG coverage plus an executable compare command. The default DOM compare mode is `parity` for most families and `structure` (looser) for state, sequence, pie, packet, timeline, kanban, gantt and block. **The project itself says this is not pixel identity with Chromium.**
- Fixture counts per family: flowchart 1,160, sequence 323, state 286, class 251, er 101. There are 3,737 upstream SVG baselines under `fixtures/upstream-svgs/`.

## 2. Output model and text measurement

### Outputs on `main`

Operation IDs come from `crates/merman-uniffi/src/lib.rs:748-947` and `docs/bindings/FFI_PROTOCOL.md`:

- `svg`, with three pipelines (`docs/rendering/SVG_OUTPUT_PIPELINE.md`):
  - default Mermaid-parity, which may contain `<foreignObject>` HTML labels;
  - `readable`, which adds `<text>` overlays;
  - `resvg-safe`, which strips `foreignObject` and removes resvg hazards.
- `png`, `jpeg`, `pdf`. These are rasterised or exported from validated SVG via resvg/tiny-skia/krilla, not drawn from a scene. They are absent from the default mobile artifacts.
- `ascii`/Unicode for supported families.
- `semantic-json`, `layout-json` (node positions, edge polylines), `edge-geometry-json` (clipped on-screen edge geometry, only for Flowchart/Swimlane/Agentflow per ADR-0096 and issue #172), `svg-plan-json` (a capability check, not drawing data), plus analysis and validation JSON.

### Is there a display list?

**Not on `main`.**

- Issue #114 ("Can merman output styled, platform-neutral drawing instructions instead of only SVG?", opened 2026-09-02) is still open. The maintainer replied on 2026-09-03 that a `DrawingList` "will be exposed through our FFI bindings". The requester is building a Compose Multiplatform renderer against a prototype, which is the same target as merfolk.
- Branch `refactor/renderer-neutral-drawing-list` contains a crate called `merman-display-list`. Its command enum includes `Save/Restore`, `SetOpacity`, `SetBlendMode`, `ConcatTransform`, `BeginLayer`, `DrawPath`, `ClipPath`, `DrawImage`, `BeginSemanticGroup`, `DrawText` (text runs) and `DrawRasterSubtree`. It has a JSON wire schema, `drawing-list-v1.json`, and per-family builders under `crates/merman-render/src/drawing_list/`. **The branch is 402 commits ahead and 2,612 behind `main`, and its last commit was 2026-09-09.**
- The 2026-10-24 plans state "exclude the independent DrawingList branch". ADR-0096 (2026-10-20) rejects "a discarded SVG, generic scene graph or production SVG readback" for prepared redraw, and the 2026-10-28 rendering audit says the work "does not introduce a universal text IR, scene graph, or CSS engine".
- **Assessment:** a display list is wanted and was designed, but it is deprioritised and drifting. If it is ever merged, it would cover roughly what merfolk's scene layer needs, but there is no date for it. This is uncertain.

### Text measurement

- The `TextMeasurer` trait is at `crates/merman-render/src/text/measure.rs:33`. There is a fallible `HostTextMeasurer` for callbacks, routed through an operation-owned `RenderEnvironment`. It is documented as the extension point for "editors and other hosts that need layout to match their own font system".
- Across FFI, the UniFFI trait `MermanTextMeasurer` (`with_foreign`) takes a `MermanTextMeasureRequest`: operation, phase, text, font family/size/weight/style, `max_width`, line height, spacing, wrap mode, direction and white-space. It returns width, height, length, line count and optional bbox data. Kotlin mirrors this in `platforms/android/src/main/kotlin/io/merman/MermanTextMeasurer.kt`. The protocol has 19 v1 operations (ADR-0086).
- The built-in provider is `deterministic`, which uses character-class and Unicode-width heuristics with no fonts. ADR-0086 (2026-08-27) **removed** the bundled Chrome-131 font tables because they "made a bounded heuristic look more authoritative than it was". No fonts are bundled, except KaTeX fonts when `math` is enabled.
- Threading constraint (`docs/bindings/HOST_TEXT_MEASUREMENT.md:329-340` and ANDROID_JNI.md): an engine with a callback **rejects concurrent operations with `BUSY`** and rejects re-entry. Rendering many diagrams in parallel in a scrolling list therefore means one engine per worker thread. The callback is synchronous and is called once per label measurement across FFI. I found no published cost for this overhead.

## 3. Mobile story

| Piece | What it actually is |
|---|---|
| `Package.swift` (31 lines) | A SwiftPM manifest with a `binaryTarget` pointing to `platforms/apple/Merman.xcframework`, which you build locally with `scripts/build-apple-xcframework.sh` or download from a release. iOS 14+ and macOS 12+. A remote `.binaryTarget(url:checksum:)` package is "a main-line, unreleased delivery change". |
| `platforms/apple` | A generated UniFFI Swift facade (`Merman.swift`, 5,788 lines; `MermanFFI.h`, 1,352 lines) plus smoke examples. There are **no SwiftUI/UIKit/CoreGraphics views**. The API is `renderSvg`, `renderPng`, `parseJson`, `layoutJson` and so on, which return `String`/`Data`. PNG/JPEG/PDF are "typed absences" in the default artifact. |
| `platforms/ios` | One `build-ios.sh`. |
| `merman-uniffi` | 4,708-line `lib.rs`. It exports `MermanEngine`, `MermanOperationControl` (cancel/timeout), icon registries, the text-measurer callback and many `*_json` methods. |
| `merman-android-jni` + `platforms/android` | A JNI crate (1,418-line `lib.rs`) that uses `RegisterNatives`, plus about 2,900 lines of hand-written Kotlin. More than 1,200 of those lines are catalog validation and binding-contract checks, not drawing code. `Merman.execute("svg", src).data` returns bytes. **There are no Android `View`/`Canvas`/Compose components.** Android API 23+, arm64-v8a and x86_64 only. Maven Central is not published; you get a GitHub Release AAR. |
| `platforms/flutter` | Dart FFI over the C ABI, with native-assets build hooks. Published on pub.dev as `merman 0.9.2`. |

**Do they draw natively? No.** Every mobile surface hands back an SVG string, JSON or encoded bytes. iOS has no public runtime API for rendering general SVG, and Android has none either (VectorDrawable is not SVG), so a host app has to add an SVG renderer or a WebView to display the result. That defeats much of the purpose for merfolk.

### Binary sizes (measured or documented)

| Artifact | Size | Source |
|---|---:|---|
| `merman-android-v0.9.2.aar` | 16,055,179 B | release asset |
| `jni/arm64-v8a/libmerman_android_jni.so` (v0.9.2, no math) | **15,624,264 B uncompressed / 7,595,805 B deflated** | `unzip -lv` of the AAR |
| `jni/x86_64/libmerman_android_jni.so` | 18,394,632 B / 8,239,186 B | same |
| `Merman.xcframework-v0.9.3.zip` (5 static slices) | 300,865,967 B | release asset; `docs/release/PUBLISH_ORDER.md:34` |
| Python wheel (macOS arm64, 0.9.2) | 7,628,030 B | release asset |
| Web `web-full` WASM budget | 17.7 MB raw / 4.82 MB brotli | `docs/release/WASM_SIZE_BUDGETS.json` |
| Web `web-render` WASM budget | 15.6 MB raw / 4.30 MB brotli | same |
| Private macOS arm64 N-API `.node` (July) | 21,223,312 B | `docs/research/2026-07-27-satteri-web-wasm-claim-audit.md:51` |

The size an iOS app would actually pay after linking and stripping is **not documented**. Given the Android `.so`, I would guess 10–16 MB per arch, but that is an estimate. The release profile `native-distribution` uses `opt-level = "s"`, `lto = true` and `strip = "symbols"` (root `Cargo.toml`). Size budgets exist only for the WASM and Typst artifacts, not for mobile.

## 4. Code health

- **Volume:** about 1.35M lines of Rust and about 249k lines of Markdown in 1,635 files. `docs/` alone has 101 ADRs, 58 workstreams, 227 performance notes and 294 `docs/knowledge` session or verification logs.
- **Tests:** 14,003 `#[test]`/`#[rstest]` attributes. There are fuzz targets (`fuzz/` and `fuzz.yml`, with 7 fuzz jobs mentioned in the audits). The 2026-10-28 rendering audit reports 5,471 renderer tests passing.
- **Fixtures:** 15,533 files (202 MB). 4,056 `.mmd` and 3,761 `.svg`, including 3,737 pinned upstream Mermaid SVGs. There is also a `fixtures/zed_issues/` corpus. **This corpus is the most reusable asset for merfolk.**
- **CI:** 30 workflow files with about 12k lines of YAML, covering CI, fuzz, performance, Mermaid admission, security and npm audit, and release pipelines per channel (Android, Apple, Flutter, Node, Python, SDK, crates, web). There is a `zizmor.yml` for workflow security. `CODEOWNERS` covers only `.github/` and `scripts/ci_plan.py`.
- **`unsafe`:** almost all of it is in `merman-ffi`, with about 506 textual matches. The other crates show only a handful, mostly in test strings or FFI shims (`merman-wasi` 12, `merman-uniffi` 6, `merman-android-jni` 6). 23 crates declare `#![forbid(unsafe_code)]`. This is good discipline.
- **Dependencies:** 602 packages in `Cargo.lock`. Notable ones include resvg/usvg/tiny-skia, krilla, rustybuzz, ttf-parser, fontique, html5ever, cssparser, lalrpop, ratex-*, uniffi, tokio (for the LSP) and reqwest (for the CLI). `deny.toml` and `about.toml` exist, and the Edition is 2024 on Rust 1.95.
- **Cadence:** the repo was created 2026-02-10. Over the last 12 weeks it had 384, 225, 158, 199, 324, 474, 168, 134, 222, 199, 311 and 210 commits per week (`stats/participation`). There were 50–84 commits a day around 2026-10-19/20.
- **Bus factor: 1.** `Latias94` has 8,233 commits. Dependabot has 14, and the 15 other humans have 1–8 each (top: `lovasoa` with 8). The maintainer is based in Shenzhen, with no listed company.
- **AI generation (high confidence it is mostly agent-written):**
  - `.agents/skills/{align-mermaid-release,contribute-merman-pr,design-merman-theme,merman-release,optimize-merman-performance}`.
  - `docs/plans/2026-07-04-004-...md:21` says "The current Codex goal session owns implementation, simplification, code review ... commits, and pushing", and line 97 says "Codex subagents share the same checkout".
  - `docs/research/2026-10-27-math-review.md:4` says "Three independent Codex reviewers".
  - The `docs/knowledge/engineering/registry/...codex-headless-sdk-...md` session receipts.
  - About 1.35M lines in under 9 months from one person.
  - Commits carry no AI trailers (0 of the last 1,000).

  The prose is extremely dense and process-heavy (READMEs full of "admission", "receipts", "authority" and "qualification" language), so the code is hard for a human to work through. On the positive side, the parity harness and tests are extensive, so the AI output is heavily checked against upstream.
- **Responsiveness:** 55 issues in total, 4 open (#7, #46, #114, #118). Most bugs close the same or the next day; for example, a batch of 6 bugs filed on 2026-10-20 closed on 2026-10-21. External PRs: 16 of 17 merged, usually within 0–2 days (#28 took 17 days).
- **API stability:**
  - Releases: 0.1.0 (2026-02-23) to 0.9.3 (2026-10-30). That is about 30 tags including 9 alphas, and the CHANGELOG is 971 lines.
  - There are 8 upgrade guides (`docs/release/*UPGRADE_GUIDE.md`) and the docs mention "intentional breaking change" outputs (ADR-0086).
  - Binding contracts carry their own versions: C ABI 3 (ABI 2 "retired rather than retained"), UniFFI binding API 7, Android transport API 2, Options JSON schema 3 (2 in the published version) and text-measurement protocol v1.
  - The project follows 0.x semver, but **the churn is high**, and output geometry can change between minor versions.

## 5. Performance

- Criterion benches (ADR-0060) plus `compare_self.py` for paired A/B runs with statistical gates. There is a native `System`-allocator harness (`parse_memory`, `request_overlay_memory`) for allocation counts and peak live bytes (`docs/performance/BENCHMARKING.md:671+`). I did **not** find a summary of allocation behaviour for full renders; that is uncertain.
- From `docs/performance/library_rendering_expanded_2026-10-05.md` (complete library operation, median, Apple M4 Pro):

| Fixture | Current |
|---|---:|
| `flowchart_tiny` | 432 µs |
| `flowchart_medium` | 1.68 ms |
| `flowchart_large` | 11.46 ms |
| `flowchart_weave` | 6.40 ms |
| `class_nested_namespaces_large` | 30.49 ms |
| `sequence_medium` | 420 µs |
| `er_medium` | 947 µs |
| `pie_medium` | 53 µs |
| `gantt_medium` | 52 µs |

- Against `mermaid-rs-renderer` (mmdr) (`renderer_comparison_2026-07-28_75c9fd156_vs_mmdr.md`), merman was faster on 18 of 30 identical inputs and had a geometric-mean ratio of 0.297×. That lead comes from complex flowcharts (for example, `flowchart_medium` at 3.5 ms against 101 ms for mmdr). merman is slower on tiny inputs, about 40–125 µs worse, which suggests fixed per-operation overhead from config, theme and sanitisation.
- The repo's notes record self-regressions as well (for example, `flowchart_weave` +72% and `flowchart_ports_heavy` +45% compared with v0.7.0), and the team tracks them openly.
- **Implications for mobile:** none of the timings are from a device. A mid-range Android phone could plausibly be 3–6× slower than an M4 Pro, which would put a medium flowchart at about 5–10 ms and large ones at 35–70 ms. That is acceptable off the main thread but over budget for synchronous binding in a list. Layout is recomputed for every output (SVG and layout JSON are separate operations). `prepare_source()` avoids only re-parsing.

## 6. Gaps against merfolk's goals

| merfolk goal | merman today | Gap |
|---|---|---|
| Native views (UIKit/SwiftUI, Android View/Compose) with no WebView | Bindings return SVG, JSON or bytes; no views | **Large.** We would still need a scene or display list plus native renderers. The display list exists only on a stale branch. |
| Renderer-neutral scene layer | Rejected on `main` for now (ADR-0096); DrawingList branch diverged | **Large** |
| Text measured by the platform text stack | Host callback exists and is well specified | **Small.** This is merman's best fit. Watch the per-call FFI overhead and the `BUSY` single-operation-per-engine rule. |
| Accessibility (VoiceOver/TalkBack nodes) | SVG gets `accTitle`/`accDescr` and `aria-*` root chrome (`merman-render/src/svg/pipeline/context.rs` and others) | **Large.** There is no semantic-node tree for platform a11y. `layout-json` gives node ids and boxes that could feed one. |
| Interaction and hit-testing | `layout-json` has node boxes; `edge-geometry-json` has clipped edges for only three families; `click` hrefs are kept in SVG | **Medium to large.** There is no per-element identity tree outside SVG. The DrawingList branch's `BeginSemanticGroup` would help. |
| Dark-mode switch without re-layout | Themes are compiled into SVG CSS and fills at render time, and every output recomputes layout | **Medium.** A theme change means a full re-render. There are no paint tokens resolved late. |
| Incremental re-layout | None. Each operation is fresh; `PreparedSource` reuses only the parse | **Large** (an explicit non-goal in the ADRs) |
| Size budget (for example, under 3 MB per ABI) | 15.6 MB `.so` per arm64 ABI with no math | **Large.** Leaving out ELK, math and ASCII would shrink it, but I found no measured minimal mobile SKU. |
| Smooth scrolling lists | Desktop timings fine; no device data; no async API (sync calls plus a cancel token) | **Medium** |
| Kotlin/Swift ergonomics | Stringly-typed operations (`execute("svg", …)`), options passed as JSON strings, results as `ByteArray`/`Data`, plus runtime-catalog validation. UniFFI gives a typed Swift surface, but the payloads are still JSON | **Medium.** It is usable but not idiomatic: no typed diagram models in Kotlin or Swift, and no coroutines or async/await. |
| Modular adoption (parser, model, layout, …) | `merman-core` and `dugong` are separable in Rust; the binding layer exposes only whole operations | **Medium.** Fine in Rust, not across FFI. |

## 7. Licensing and governance

- **Own code:** `license = "MIT OR Apache-2.0"` (workspace `Cargo.toml`), with `LICENSE-MIT` ("Copyright (c) 2026 merman contributors") and `LICENSE-APACHE`. This matches merfolk's dual licence. The GitHub API reports `Apache-2.0` only because of how it detects licences.
- **Exceptions:**
  - `crates/merman-elk-layered` is **EPL-2.0** (a source translation of Eclipse ELK), and it is in the facade's default features through `layout-elk`. EPL-2.0 is weak, file-level copyleft. Distributing binaries that contain it requires making the EPL'd source available and passing on its notices. The README states this.
  - `roughr` is MIT.
  - The `math` feature embeds OFL-1.1 KaTeX fonts.
  - Third-party provenance is tracked in `THIRD_PARTY_NOTICES.md` and `docs/release/THIRD_PARTY_COMPONENTS.json` (the ports trace back to dagre, graphlib, cytoscape-cose-bilkent, fcose, layout-base, d3-shape, DOMPurify, sanitize-url, roughjs, elkjs and Mermaid itself).
  - The leaf crates `dugong`, `dugong-graphlib` and `manatee` use the workspace licence (MIT OR Apache-2.0).
- **CLA/DCO:** none found. There is no `CONTRIBUTING.md`, and no CLA bot or `Signed-off-by` requirement. Contribution guidance consists of the PR template, AGENTS.md (which explicitly addresses "external contributors") and `.agents/skills/contribute-merman-pr`.
- **Welcoming to outsiders:** yes, in practice (16 of 17 external PRs merged quickly). Governance, however, is a single maintainer driving AI agents at hundreds of commits a week. Any upstream contribution would land in a moving target, and large architectural PRs such as a display list would compete with the maintainer's own diverged branch.

## Recommendation for merfolk

**Pick (d): build independently and borrow ideas, with two narrow, deliberate reuses.**

Reasoning:

1. **Option (a), depending on merman, does not meet merfolk's core goal.** merman's mobile output is an SVG string. Native drawing, accessibility trees, hit-testing and dark-mode switching without relayout all need a scene or display list that does not exist on `main`. Even taking SVG as an interim step costs about 15.6 MB per Android ABI plus a separate SVG renderer.
2. **Option (b), contributing upstream, is risky right now.** The piece we need (DrawingList) is the maintainer's own diverged branch: 402 ahead, 2,612 behind and idle since 2026-09-09. Plans dated 2026-10-24 and ADR-0096 deprioritise it. The project rewrites heavily at agent speed, with 8 upgrade guides in 8 months, and layout is deliberately coupled to SVG emission per family (about 147k lines of SVG emitters). An upstream display list would mean touching every family emitter in a codebase where one person and their agents land 200–400 commits a week. Revisit (b) if `merman-display-list` lands on `main` with a stable schema.
3. **Option (c), forking, is the worst choice.** 1.35M lines of mostly agent-generated Rust with process-heavy documentation would be unmaintainable for a small team, and the fork would fall behind Mermaid-parity work right away.
4. **Option (d) keeps what is valuable without the coupling:**
   - **Use merman as a test oracle.** Its 4,056 `.mmd` fixtures and 3,737 pinned upstream SVGs (mostly derived from Mermaid, which is MIT; check per-file provenance in `fixtures/README.md` before copying) and its layout JSON can drive differential tests of merfolk's parser and layout. This works whatever language merfolk picks, because it runs offline in CI.
   - **Reuse layout leaf crates only if merfolk goes with Rust.** `dugong-graphlib` (about 4k src lines plus 3.6k test lines, deps limited to hashbrown, rustc-hash and serde) and `dugong` (about 18k src lines plus 9k test lines of ported dagre tests) are MIT/Apache, contain no `unsafe`, and do not depend on the rest of merman. `manatee` (COSE/FCoSE) is similar. Pin exact versions, vet them before relying on them, and avoid `merman-elk-layered` (EPL-2.0) unless the licence is acceptable.
   - **Borrow designs:**
     - the host text-measurement protocol (19 operations, the request and result shapes, and the deterministic fallback);
     - the DrawingList command vocabulary from issue #114 and the branch (semantic groups, text runs shaped by the host, resource tables, and an explicit baseline mode);
     - `OperationControl` cooperative cancellation and resource limits;
     - the "residuals are documented, no fixture hacks" parity policy;
     - the `resvg-safe` lessons about which SVG features have no canvas equivalent (`foreignObject`, `mix-blend-mode`, filters, `clipPath`).
   - **Leave the door open for collaboration.** The maintainer replies quickly and says they want a display list, and the #114 requester (darriousliu) is building a Compose Multiplatform renderer. Talking to both about a shared, versioned display-list schema costs little and could later let merman produce merfolk-compatible scenes (a path back to (b)).

**Effect on the KMP vs Rust decision:**

- merman **lowers the cost of a Rust core somewhat.** Reusable MIT/Apache layout crates (dagre, cose/fcose ports) and Rust parsers show that Mermaid in Rust is feasible, and a Rust core could depend on those crates directly. With KMP, merfolk would have to re-port dagre (merman's port is a readable reference, and the original is MIT).
- merman is also **a warning that Rust does not make a binary small.** Its 15.6 MB `.so` comes from scope (37 families, ELK, three layout engines, SVG sanitisation and export, ASCII, analysis), not from the language. Whichever core merfolk picks, it needs its own size budget, opt-in families, and no SVG/HTML/CSS machinery in the mobile path.
- merman's binding layer (JSON-over-FFI with stringly-typed operations and runtime catalog validation) shows the ergonomic cost of keeping a Rust core behind FFI. If merfolk chooses Rust, it should plan for typed UniFFI records for the scene and model rather than JSON blobs. KMP avoids that cost on Android and gives native Kotlin types, at the price of Kotlin/Native interop on iOS.
- On balance this evidence is **mildly in favour of Rust** if merfolk will reuse `dugong`/`manatee` and the fixtures, and **neutral** if it will write layout from scratch anyway. It does not settle the decision.

## Sources

- Repository: https://github.com/Latias94/merman. I read `main` at `e94362754` (2026-11-01).
  - Root files: `README.md`, `CONTEXT.md`, `AGENTS.md`, `Cargo.toml`, `Package.swift`, `CHANGELOG.md`, `THIRD_PARTY_NOTICES.md`, `LICENSE-MIT`, `.github/CODEOWNERS`, `.github/workflows/*`.
  - ADRs: 0042, 0043, 0066, 0080, 0086 and 0096 read in full. 0049, 0051, 0057, 0060, 0073 and 0099 by reference.
  - Docs: `docs/alignment/STATUS.md`; `docs/rendering/HEADLESS_LAYOUT.md` and `SVG_OUTPUT_PIPELINE.md`; `docs/bindings/ANDROID_JNI.md`, `HOST_TEXT_MEASUREMENT.md`, `APPLE_SWIFT.md`; `docs/performance/BENCHMARKING.md`, `library_rendering_expanded_2026-10-05.md`, `renderer_comparison_2026-07-28_75c9fd156_vs_mmdr.md`; `docs/release/WASM_SIZE_BUDGETS.json`, `PUBLISH_ORDER.md`; `docs/research/2026-10-28-rendering-audit.md`; `docs/plans/2026-10-24-0925-feat-headless-sdk-plan.md`, `2026-07-04-004-refactor-pr20-full-review-hardening-plan.md`.
  - Code and platforms: `crates/merman-render/src/text/measure.rs`, `crates/merman-uniffi/src/lib.rs`, `crates/merman-bindings-core/src/svg_plan.rs`, `platforms/apple/README.md`, `platforms/android/README.md`, `platforms/android/src/main/kotlin/io/merman/*`, `.agents/skills/contribute-merman-pr/SKILL.md`.
- DrawingList branch: `refactor/renderer-neutral-drawing-list`. Compare via `gh api repos/Latias94/merman/compare/main...refactor/renderer-neutral-drawing-list`. Read `crates/merman-display-list/src/{lib,commands}.rs` at that ref.
- GitHub metadata via `gh api`: repo (647 stars, 46 forks, created 2026-02-10), contributors, `stats/participation`, releases v0.1.0–v0.9.3 with asset sizes, the issue list (55), the PR list (212), issues #114 and #172, and https://github.com/zed-industries/zed/pull/57644 (merged 2026-05-27, "markdown: Merman").
- Release asset `merman-android-v0.9.2.aar`, contents listed with `unzip -lv` only.
