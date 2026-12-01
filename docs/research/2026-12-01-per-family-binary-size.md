# What an app saves by linking only the diagram families it uses

- **Date**: 2026-12-01T05:16-08:00
- **Measured**: main at `a7f66752a`, in throwaway worktrees (nothing committed). iOS with Xcode 27.2, measured the way `tools/size/ios-size.sh` measures (docs/testing.md, "Size gate"). Android with a throwaway release app module, minify and R8 on, AGP 9.5.1.
- **Why**: Mermaid's v13 alpha (13.0.0-alpha.3, 2026-11-11, <https://mermaid.js.org/intro/v13-alpha>) splits Mermaid into a shared engine, one package per diagram type and optional plugins. An app installs `mermaid/slim` and registers only the diagrams it wants (`createMermaid({ diagrams: [flowchart] })`). This note asks whether merfolk's apps would gain from the same idea. The decision is [ADR 0011](../decisions/0011-registering-only-the-families-an-app-uses.md).

## 1. What v13 changes, and what merfolk already has

v13 is a full rewrite of Mermaid's rendering engine, and its page says not to use it in production. Its stated goals are to render with no DOM, to give the same output every time, to carry no third-party runtime dependencies, to draw labels as SVG text rather than HTML, and to report errors as typed codes with a line and column. merfolk has done all of these from the start (ADR 0004, ADR 0009).

On the web, the package split pays for download size, lazy loading on each page and bundler chunks. A native app has none of these. What it does have is binary size, and this note measures it.

## 2. The experiment

On each platform, three builds:

- **All**: today's tree.
- **A, registered**: `Families.all` / `Families.ALL` cut to the flowchart family, nothing else changed. This is what a registration API in one module can reach.
- **B, deleted** (iOS only): the other 20 families' folders deleted and `DiagramModel` left with only its flowchart case. This is the floor: what one package per family could reach.

## 3. Android (R8, release)

| Probe | Measure | All 21 | Flowchart only | Change |
|---|---|---|---|---|
| A `MermaidView` showing a flowchart | classes*.dex, uncompressed | 1,559,024 | 662,308 | −58% |
| | dex, compressed in the APK | 828,789 | 340,430 | −59% |
| | APK | 934,954 | 445,918 | −52% |
| `Merfolk().parse` only | classes*.dex, uncompressed | 667,624 | 246,712 | −63% |
| | APK | 362,662 | 151,986 | −58% |

- Cutting the list was enough. No other reference kept any of the other 20 families, and R8 removed every one of their classes.
- merfolk ships no consumer ProGuard rules, so nothing keeps families alive by rule.
- The shared core shrinks too once the other families are gone. For example, scene goes from 59 KB to 23 KB and theme from 64 KB to 36 KB.
- What R8 cannot remove is a few percent of what remains. It is string-keyed tables in shared code: every family's config keys in `MermaidTables.CONFIG_KEYS` (about 6 KB), the per-family theme variables in `ThemeDerivation`, and the detector table. The detector table has to stay anyway, because an unregistered type still needs its "unsupported diagram type" error.

Per family, in the view probe before the cut (KB of dex, approximate): Gantt 75, sequence 68, class 65, C4 53, block 50, state 47, architecture 41, XY chart 39, requirement 32, git graph 32, ER 31, journey 25, quadrant 23, timeline 20, Sankey 18, radar 18, mindmap 17, pie 17, kanban 12, packet 10. The flowchart family is about 60 KB.

## 4. iOS (app growth over an empty app, stripped)

| Build | Core only | + UIKit | + SwiftUI |
|---|---|---|---|
| All (today) | 5,425,240 | 6,043,704 | 6,217,520 |
| A, registered | 3,038,384 (−44%) | 3,643,632 | 3,801,048 |
| B, deleted (floor) | 2,130,712 (−61%) | 2,699,544 | 2,857,072 |

The size gate's baselines (5,263,560 / 5,815,216 / 5,955,800) are within its 5% margin of today's numbers.

From the linker map, in the core probe:

- **All**: shared code is 1.76 MB (37%), the flowchart 0.23 MB (5%) and the other 20 families 2.78 MB (58%).
- **A**: 0.59 MB of the other families is still linked in.
- **B**: about 256 KB of shared code turns out to be used only by the other families.

Per family before the cut (KB): sequence 303, class 262, Gantt 256, flowchart 230, state 213, C4 196, block 171, ER 162, architecture 149, git graph 135, XY chart 131, requirement 115, Sankey 95, timeline 93, radar 85, journey 83, quadrant 81, kanban 72, mindmap 69, pie 58, packet 50. The biggest shared parts are layout 458, API 360, scene 216, parsing 192 and theme 144.

### Why registering alone leaves about 0.9 MB on iOS

The linker's `-why_live` traced the remainder to how Swift links, not to merfolk code that still runs:

- **Public symbols are never dead-stripped**, unless the library is built with `-internalize-at-link`, which SwiftPM does not allow for a dependency package. Every family's model types are public (preview tier, ADR 0004), so their getters, `Hashable` and `description` stay.
- **`DiagramModel` has one case per family.** Its `direction` and `isEmpty` switches and its synthesised `Equatable`/`Hashable` reach every model's `==` and `hash` (`DiagramModel.hash` → `PieModel.hash`).
- **Runtime records are always kept**: protocol conformance records, type descriptors, reflection metadata, value witnesses, and class vtables (every `*ConfigSection.read` override, 51 KB).
- **By kind, the remainder is**: Equatable/Hashable 135 KB, metadata and descriptors 109 KB, value witnesses 91 KB, ivars and vtables 78 KB, config reads 51 KB, descriptions 38 KB, reflection 33 KB, and real code only about 46 KB.
- **The compiler's flags don't remove it**: conditional runtime records with reflection metadata off still left about 445 KB, and they are unsafe flags SwiftPM refuses in dependencies.

## 5. Where the full list is reached (the design input)

The same on both platforms; Kotlin paths under `core/`, Swift under `MerfolkCore/`:

- `Families.all` / `Families.ALL` itself and everything that goes through it: parse, scene, estimate, direction, flip, long labels, not-drawn warnings, `familyCodes`.
- The detector's id-to-family lookup (`DiagramFamily` `forMermaidId`).
- `ThemeResolver`'s `derivedColors` loop.
- `DiagramType`: display names, node, edge and cluster roles, summary nouns. These are static and take no `Merfolk` instance.
- `Diagnostics`: `familyCodes` feeds `DiagnosticCode.ALL` / `.all`.
- Swift only: `DiagramModel`'s cases, its switches and its synthesised conformances (`Api/FlowchartModel.swift`).
- Harmless: the UI modules' `is GanttModel` / `case .gantt` checks keep no family code alive; R8 and the linker fold them.

Every other reference to a family is inside its own folder, so the code is already centralised, thanks to the family registry of 2026-11-28.

## 6. Traps for a registration API

- **A default that names the full list keeps it alive.** `Merfolk()` and the views' default constructors may default to every family, but only through a path a slim app never calls.
  - Kotlin default arguments compile into a `$default` method that only callers which omit the argument reach, so they are safe.
  - Swift default arguments are generated at the caller, so they are safe too.
  - Compose is not: the Compose compiler evaluates a composable's default arguments inside the composable itself, so `Mermaid(source, families = All)` would keep every family for every caller. A slim Compose entry needs its own overload, and this must be checked with the probe.
  - Android Views inflated from XML go through the default constructor, so a slim app has to create its views in code or install the registry another way.
- **The static lookups in section 5** need either a registry the app installs once, or the model carrying its own family. Strings (display names, diagnostic codes, the detector's ids) can stay in shared tables, since they cost little and an unregistered type still needs them.
