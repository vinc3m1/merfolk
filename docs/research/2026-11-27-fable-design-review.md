# Fable design review: merfolk before 1.0

- **Date**: 2026-11-27T15:58-08:00
- **Reviewed**: main at `28df1250` (21 diagram families, Kotlin + Swift).
- **Method**: four independent reviewers on the Fable model, each with one lens — public API and host integration; architecture and the cost of two implementations; correctness, robustness, security and performance (121 hostile inputs, a 90-second fuzz run, JVM probes); release readiness and product fit (scratch consumer apps on both platforms, measured app-size delta). Merged with the owner's separate review, [2026-11-27-merfolk-astra-review.md](2026-11-27-merfolk-astra-review.md). Nothing was run on a physical device.

## Verdict

The design holds. Two native implementations are still right: Kotlin and Swift agree on every one of ~6,100 shared fixtures, the ports stay line-by-line, and the layering (parse → model → layout → scene → renderer) is clean. No crash, trap or escaped exception was found in either core. What stands between this and a credible 1.0 is: unbounded work on the UI thread for some inputs, a stale-diagram bug in reused list rows, a public API that exposes too much and still speaks "flowchart", gaps in the parity net, and release packaging.

## Fix before 1.0, ranked

| # | Finding | Where | Fix |
|---|---|---|---|
| 1 | **Some inputs under the 50k limit take 2–44 s**, one of them on the main thread: quadratic markdown emphasis lexing (a faithful port of marked), Gantt excluded-day walks (a 117-char input takes 2.4 s), cubic Gantt section lookup, large `classDef`, journeys with many actors. | `MarkedInline` `rDelimAt`/`emStrong`; `GanttSchedule`; `GanttScene` | Implement the 2,000-char label cap the architecture doc promises; charge the lexer to `Control`; index maps/sets in those loops; lower the walk bound. Add each input to the worst-case tests. |
| 2 | **No render deadline or work budget in any view** — a slow input leaves a placeholder and a busy thread forever. Parsing runs on the main thread and re-parses the whole prefix on every streamed statement. Oversized input is copied and converted before the limit check. | `MermaidRendering`, `MermaidRenderer`, `StreamingSession` | Default deadline + work budget → failed state; move `session.update` into the render task; cache parses; reject oversized input early. |
| 3 | **A reused list row can show the previous message's diagram** (Android confirmed; iOS and SwiftUI by code): the last good diagram is kept across unrelated sources. | `MermaidRenderer.kt:316–321,383–394`; `MermaidRendering.swift:448–455` | Content identity / reset-for-reuse on all four views; keep last-good only within one identity. |
| 4 | **Very tall diagrams**: full-size bitmaps per layer on iOS (~70 MB per layer at 5,000 pt); likely a Compose constraints crash past ~2^18 px. | `MermaidUIView`, `DiagramViewport`, `Mermaid.kt` | Tile or cap to the visible rect; clamp semantics boxes. |
| 5 | **Everything is described as a flowchart**: screen readers announce a pie chart as "Flowchart, 2 nodes"; element kinds are only node/edge/cluster; no public diagram type; error MF1001 is named `NOT_A_FLOWCHART`; empty/unknown input says "Expected a flowchart header". | `MermaidDiagram.summary`, `MermaidElementKind`, diagnostics | Per-family summary from the core; public open `type` and element `role`; rename MF1001's symbol and fix the message. |
| 6 | **The public API is too wide**: gesture and render internals, measurers, debug counters and test hooks are stable API on both platforms; closed enums and Kotlin `data class`es will break hosts when they grow; naming differs across modules and platforms. | API dumps under `kotlin/*/api`, `swift/api` | Tier the view modules (hide/preview), open string-backed values instead of growing enums, plain classes instead of `data class`, one naming scheme. |
| 7 | **Missing host hooks**: no configurable limits or cache, no one-call render to image, tap geometry unusable in SwiftUI/Compose, Android View lacks the viewport API the others have, accessibility strings English-only and not overridable. | view modules | One configuration point; `render(source, width, style)` → image; tap events carry the element and view-space geometry; localisable strings. |
| 8 | **Parity net has holes**: geometry is compared across languages on only ~359 scene fixtures (the ~4,900 Mermaid-harvested ones check parsing only); comparison tolerance 0.002 where the real difference is 0.000; `check-float-ops.sh` silently stopped scanning 5 families; drift classes (Swift canonical string equality on ids, sort stability, `Int(Double)` traps) guarded by convention only. | `conformance`, `tools/check-float-ops.sh` | Being built now (safety-net work): scene digests over all harvested corpora, exact comparison, whole-directory float scan, parity lint, Kotlin-vs-Swift differential fuzzing. |
| 9 | **Taps pass through pinned labels**: the pinned sequence header and Gantt column are drawn shifted, but hit-testing uses the unshifted scene. | `MermaidUIView`, `MermaidView` | Map taps to the pinned element first. |
| 10 | **Release blockers**: README still says "flowcharts only"; jars/AARs ship no licence or third-party notices (required by the MIT/BSD/ISC code we ported); nothing installable from outside (private, no tag, unsigned); changelog unreadable as release notes. | README, publishing, CHANGELOG | Rewrite README with a family table, screenshots and measured sizes; package `LICENSE-*` + `THIRD_PARTY_NOTICES.md` into every artifact; a human 0.1.0 changelog; tag-triggered signed release. |

## Worth doing, not blocking

- **Size**: about +0.8 MB on Android (R8) and +4.8 MB on iOS (arm64, stripped); every family links in. Consider splitting rare families into separate modules/products after 0.1.0.
- **Day-one recipes**: Markdown-renderer integrations (Markwon, compose-markdown, MarkdownUI/Textual), an example of opening `event.link` safely, a fullscreen affordance.
- **Architecture**: a single family descriptor/registry instead of ~12 shared lists per language; shared numeric/string helpers; per-family subdirectories; generated data tables and a Mermaid-upgrade script with a provenance manifest.
- **Hygiene for going public**: SECURITY.md, CONTRIBUTING.md, archive superseded docs, a non-affiliation line for Mermaid, check the "merfolk" name on registries.
- **Docs**: Dokka and DocC hosting; an iOS usage page.

## What is good and should not change

Streaming contract (whole text so far + `isComplete`, identical on four platforms); the placeholder/ready/failed state model that never throws; links and callbacks as data only (no URL opening, no WebView); the shared corpus with the `pendingIn` rule and the Mermaid oracle; line-by-line ports with arithmetic-only geometry; complete cache keys; no clock, locale or randomness in the core; the small stable core API.

## Security

No code-execution path: no WebView or JavaScript engine, no network fetch, memory-safe languages, no native code, links never opened by the library. The real risk is denial of service from untrusted input (findings 1, 2, 4), which the fixes above address.

## History

- 2026-11-27T15:58-08:00 — Written from four Fable reviews and the owner's review of the same day.
- 2026-11-27T23:45-08:00 — The core's part of findings 1 and 2 and Astra's action 5 done: the 2,000-character label cap (`MF3011`), Markdown lexing near-linear and charged to the work budget, `classDef`, journey and sequence-activation loops linear, too-large sizes as `MF3006`, over-limit sources rejected reading only the limit and streamed without copies. The Gantt parts and the views' deadline and parse-off-the-main-thread are separate.
