# 0011 — Registering only the diagram families an app uses, in one library

- **Status**: Proposed
- **Date**: 2026-12-01T05:16-08:00
- **Research**: [what an app saves by linking only the families it uses](../research/2026-12-01-per-family-binary-size.md)
- **Depends on**: [ADR 0004](0004-layered-architecture-and-public-formats.md) (stability tiers), [ADR 0009](0009-two-native-implementations.md) (two native implementations)

## Context

Mermaid's v13 alpha splits Mermaid into a shared engine, one package per diagram type and optional plugins, and lets an app register only the diagrams it wants. On the web this cuts download size. merfolk is native, so the question is binary size.

Measured on 2026-12-01 (research note, sections 3 and 4):

- **iOS**: `MerfolkCore` adds 5.4 MB to an app. The 20 families other than the flowchart are 58% of it.
- **Android**: merfolk adds 1.56 MB of dex to a release app that shows a `MermaidView`.
- **If only the flowchart family is reachable** (the family list cut, nothing else changed):
  - Android's dex drops 58% (63% for parsing only). R8 removes all 20 families, with nothing left over.
  - iOS drops 44% (−2.4 MB). About 0.9 MB more stays, because public Swift types, `DiagramModel`'s per-family cases and Swift's runtime records cannot be stripped. Deleting the other families' code entirely would take 61% off.

merfolk's main users are chat apps that render whatever diagram a model writes, and they need every family. The saving is for apps that know their diagram types: a documentation reader, or an app that only draws flowcharts or Gantt charts.

## Decision

1. **No package per diagram family.** merfolk stays one core library per platform (`merfolk-core`, `MerfolkCore`) plus its UI modules.
   - Per-family packages would mean about 44 more build and publishing units across the two languages, with size, conformance and registry checks for each.
   - Family code uses the layout engine, the planner and the scene, which ADR 0004 keeps internal. Kotlin has no clean way to share internal code between Gradle modules, so splitting would make those internals public API.
   - Lazy loading, the other reason v13 splits, gives a native app nothing.
2. **An app may register only the families it uses**, in the same library. Registration is the whole saving on Android and most of it on iOS.
   - The default stays every family. An app that registers nothing behaves exactly as it does today.
   - A diagram of a type that isn't registered gets the existing "unsupported diagram type" diagnostic, which names the type. Detection still knows every type, so the message is the same as for a type merfolk has no family for.
   - The full list is reached only from the default entry points, never from the slim ones. The research note's section 6 lists the traps: Compose default arguments, and Android Views inflated from XML.
   - The static lookups that reach every family today (`DiagramType`'s roles and summaries, the theme's derived colours, diagnostic codes) go through the registry, or move into string tables that hold no family code.
   - The exact names for both languages are designed once, in a dated design doc, then ported line by line.
   - The size gate gains a flowchart-only probe on each platform, so that a later change cannot silently make the families unstrippable again.
3. **Optional add-ons stay possible.** If merfolk ever adds something heavy and optional (math, icon packs, a large layout engine), that is where a separate module pays, as v13's plugins do.
4. **The conformance baseline stays on Mermaid 12.2.0** (ADR 0006) while v13 is an alpha whose output and defaults change between builds. When v13 is stable, its SVG-text labels and new layered layout will change the reference output, and the pin is reviewed then.

## Open for the owner

- **When**: before 0.1.0, or after it? Adding a families parameter is additive, so this can come after 0.1.0. The research note's section 5 work is internal.
- **`DiagramModel` on iOS**: keep it as a closed list, with one case per family, and accept the 44% iOS saving? Or make it open before 1.0, with one case holding any family's model and the family models out of the public API? An open model could later reach about −3.3 MB, but only if each family were also its own SwiftPM target. The semantic model is in the preview tier (ADR 0004), so the change is allowed in a minor release. It is still cheaper before 1.0.

## Consequences

- Apps that know their diagram types can save about half of merfolk's size on both platforms, with no change for every other app.
- The family registry becomes something an app fills, not only a list in the source. The registry checks (docs/testing.md) still check the full list.
- The size gate measures one more probe per platform.

## Alternatives considered

- **One package per family, like v13.** It gives the full iOS saving (61% instead of 44%) and no more on Android, at the cost of decision 1's modules and exposed internals.
- **Do nothing.** It is simplest, and the main audience needs every family anyway. But a flowchart-only app carries over 3 MB on iOS that it never runs.
- **Compiler and linker flags** (`-internalize-at-link`, conditional runtime records, no reflection metadata). These are unsafe flags that SwiftPM refuses in a dependency package, and even with all of them on, about 445 KB of unused families stayed.

## History

- 2026-12-01T05:16-08:00 — Proposed, after the size measurements in the research note.
