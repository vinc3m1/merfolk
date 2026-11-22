# Changelog

All notable changes to merfolk. Versions follow [Semantic Versioning](https://semver.org); before 1.0, a minor version may break the API.

## Unreleased

First milestone (walking skeleton): one streamed flowchart drawn end to end in all four views, identical in Kotlin and Swift. Then the start of the second: subgraphs and the Pele layout.

### Added

- **Flowchart parser** (Kotlin and Swift), a port of Mermaid 12.2.0's grammar for a subset: `flowchart`/`graph` with any direction; rectangle, round, stadium, diamond and circle nodes; solid, dotted and thick links with or without an arrowhead and with labels; chains; `;` and comments. Strict mode accepts and rejects what Mermaid does; lenient mode (the views' default) skips a bad statement with a warning. Stable diagnostic codes `MF1001` to `MF9001` ([conformance/diagnostics.md](conformance/diagnostics.md)) and limits on source length, nodes and edges.
- **Every node shape** of Mermaid 12.2.0: the bracket shapes `[[ ]]`, `[( )]`, `((( )))`, `> ]`, `{{ }}`, `[/ /]`, `[\ \]`, `[/ \]`, `[\ /]`, `(- -)` and `[| ]`, and shape data (`A@{ shape: cyl, label: "…" }`) with every shape name and alias Mermaid accepts, sized as Mermaid's neo look sizes them, drawn with cubic curves, with edges clipped to each outline and taps tested against it. Icons and images (`icon`, `img`) are kept in the model and drawn as a placeholder box. Shape data Mermaid rejects is `MF1006` (no such shape) or `MF1007` (YAML it cannot read); YAML merfolk does not read yet is `MF2004`. `MF2002` is no longer reported.
- **Subgraphs**: `subgraph` … `end` with titles, nesting, `direction` and edges to a subgraph, drawn as clusters in Mermaid's palette colours; limits on nesting depth and count (`MF3007`, `MF3008`).
- **Layout and scene**: flowcharts laid out by a port of Pele's layered and compound layout (in both cores, replacing the milestone 1 layout), the neo-lite theme in light and dark, hit testing, an element table for accessibility, and size estimates for placeholders.
- **Streaming**: a streaming session that draws complete statements only and holds errors back until the text is complete; cancellation and work budgets through `Control`.
- **Views**: `MermaidView` (Android Views) and `Mermaid()` (Jetpack Compose) drawing through `StaticLayout`; `MermaidUIView` (UIKit) and `MermaidView` (SwiftUI) drawing through CoreText. Taps, TalkBack and VoiceOver, light and dark without a new layout, a shared scene cache.
- **Pan and zoom**: pinch, double tap, drag and fling in all four views, as a view transform with no new layout; the readable fit by default (body text never below 11 sp or pt, wide diagrams pan); list-friendly drags; up to 4x; `MermaidZoom` options and `MermaidView.resetZoom()` on Android, `MermaidUIView` zoom properties, `resetZoom(animated:)` and SwiftUI's `mermaidFit` and `mermaidZoom` on iOS; TalkBack and VoiceOver zoom and scroll actions.
- **Theme colours**: host colour overrides (`MermaidStyle.colors`) run through a port of Mermaid 12.2.0's `redux-color` and `redux-dark-color` derivation and of khroma, its colour library, so derived colours follow as in Mermaid, subgraph palette slots included; an invalid colour is dropped with `MF4001` (the new `MF4xxx` range is for theme and style values); a colour change is a repaint.
- **Text measurement**: requests carry styled spans (weight, italic, monospace), a weight, a paragraph direction and optional break widths; `StaticLayout` and CoreText measure and draw them, right-to-left and mixed-direction lines included, at the measured positions. The parser makes no spans yet (Markdown labels come later).
- **Conformance corpus** in `conformance/`, run by both test suites; fuzzers for both cores (`tools/fuzz/`).
- **Packaging**: Maven publishing setup for `com.makeramen:merfolk-core`, `merfolk-android` and `merfolk-compose`; Swift package products `MerfolkCore`, `MerfolkUIKit` and `MerfolkSwiftUI`; public API dumps checked in CI; Dokka API docs for `merfolk-core`. Apps need Kotlin 2.1, `compileSdk` 35 and Android Gradle plugin 8.6 or newer. Nothing is published yet ([docs/RELEASING.md](docs/RELEASING.md)).
