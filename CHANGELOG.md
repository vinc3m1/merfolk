# Changelog

All notable changes to merfolk. Versions follow [Semantic Versioning](https://semver.org); before 1.0, a minor version may break the API.

## Unreleased

First milestone (walking skeleton): one streamed flowchart drawn end to end in all four views, identical in Kotlin and Swift.

### Added

- **Flowchart parser** (Kotlin and Swift), a port of Mermaid 12.2.0's grammar for a subset: `flowchart`/`graph` with any direction; rectangle, round, stadium, diamond and circle nodes; solid, dotted and thick links with or without an arrowhead and with labels; chains; `;` and comments. Strict mode accepts and rejects what Mermaid does; lenient mode (the views' default) skips a bad statement with a warning. Stable diagnostic codes `MF1001` to `MF9001` ([conformance/diagnostics.md](conformance/diagnostics.md)) and limits on source length, nodes and edges.
- **Layout and scene**: a simple layered layout, the neo-lite theme in light and dark, hit testing, an element table for accessibility, and size estimates for placeholders.
- **Streaming**: a streaming session that draws complete statements only and holds errors back until the text is complete; cancellation and work budgets through `Control`.
- **Views**: `MermaidView` (Android Views) and `Mermaid()` (Jetpack Compose) drawing through `StaticLayout`; `MermaidUIView` (UIKit) and `MermaidView` (SwiftUI) drawing through CoreText. Taps, TalkBack and VoiceOver, light and dark without a new layout, a shared scene cache.
- **Conformance corpus** in `conformance/`, run by both test suites; fuzzers for both cores (`tools/fuzz/`).
- **Packaging**: Maven publishing setup for `com.makeramen:merfolk-core`, `merfolk-android` and `merfolk-compose`; Swift package products `MerfolkCore`, `MerfolkUIKit` and `MerfolkSwiftUI`; public API dumps checked in CI. Nothing is published yet ([docs/RELEASING.md](docs/RELEASING.md)).
