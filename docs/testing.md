# Testing

What checks merfolk, where each check runs, how to run it and how to update its expectations. The goal is a net strong enough to refactor either language freely: every layer below fails loudly when a feature breaks.

- **Date**: 2026-11-27T16:32-08:00 (CI: stage-aware selection, the Swift core on Linux, device tests on every change, the nightly workflow)
- **Revised**: 2026-11-27T17:30-08:00 (the performance, size, coverage and mutation gates, written beside the rest)
- **Revised**: 2026-11-27T19:00-08:00 (one document for the whole safety net: the overview table; golden images, the Kotlin-against-Swift differential, invariant tests for every family and fixture-diff folded into the stage-aware CI and the nightly workflow)
- **Revised**: 2026-11-27T19:10-08:00 (the gates in `.github/workflows/gates.yml` instead of steps in ci.yml's jobs; the Swift performance gate on Linux; coverage and the iOS size gate nightly; the first mutation runs' results)
- **Revised**: 2026-11-27T19:40-08:00 (the gates folded into this document: their rows in the overview table and the CI costs, the stage map's rule for their tools, the four workflows; `MERFOLK_CONFORMANCE_ONLY` beside `MERFOLK_FAMILIES`; the scheduled full CI run is weekly)
- **Revised**: 2026-11-27T21:15-08:00 (after the first CI run: the iOS golden with Han characters checked only where the simulator draws them; the Gantt fuzz finding fixed, so fuzz triage no longer names it)
- **Revised**: 2026-11-27T23:45-08:00 (the worst-case timing tests' row: the design review's slow inputs in `AdversarialInputTest` and `AdversarialInputTests`, and as fuzz seeds in `fuzz-regressions`)
- **Revised**: 2026-11-27T23:40-08:00 (worst-case timing tests: a section of their own, per-case bounds, the best of three runs, the lexer timed alone past the label limit, and the gap from the release and debug target)
- **Revised**: 2026-11-27T21:55-08:00 (the views' render loop: content identity, deadline and backing-store tests on Robolectric and the iOS Simulator)
- **Revised**: 2026-11-27T22:30-08:00 (release readiness: the README family table check in the stage-map job, the staging repository check in the Android job, the release workflow, the Android size baseline with the notices)
- **Revised**: 2026-11-28T03:15-08:00 (the family registry: the README family table check reads `Families.ALL`, and `FamilyRegistryTest`/`FamilyRegistryTests`, in the core jobs, check the hooks, the invariant generators, tools/oracle/families.mjs, conformance/diagnostics.md's table of families and the stage map's families against it)
- **Revised**: 2026-11-28T03:20-08:00 (the stage map after the shared helpers moved out of family files: two `uses:` entries left; the config reader's file is `ConfigReader`; the parity lint's conversion helper is `kotlinInt`)
- **Revised**: 2026-11-28T03:46-08:00 (the render without a view, async and cancellable: its tests beside the render loop's)
- **Revised**: 2026-11-28T04:00-08:00 (the cores in folders: a family is its folders in the stage map (`families/<family>/` in Kotlin, `Families/<Family>/` in Swift, for code, unit tests and conformance hooks), shared code is the shared folders (`shared_dirs`), and `shared_stems` is gone; the provenance manifest's check in the stage-map job)
- **Revised**: 2026-11-28T04:36-08:00 (the family registry checks also hold `pitFamilies` in kotlin/merfolk-core/build.gradle.kts and tools/coverage/coverage-table.py's families to `Families.ALL`; the provenance manifest's check needs an entry for every core subfolder but layout's pele)
- **Revised**: 2026-11-28T09:00-08:00 (after the first CI run on the public repository: the iOS view tests' waits as long as the serial render queue needs, the headless cancellation bounds from the render's own pace, the worst-case bounds of both cores scaled by a machine calibration, the Compose tests on the v2 test rule, the demo UI tests' dark switch and stream restart waiting as long as a slow machine needs, and the Android size baseline with the async render without a view)
- **Revised**: 2026-11-28T15:50-08:00 (the demo's list test drags below the speed a list flings from and reads every row from one snapshot: about 3 minutes, from 4.5; the demo UI tests about 7 minutes locally)
- **Revised**: 2026-11-28T17:40-08:00 (list rows as tall as their diagrams: `RowHeightTests` on iOS, `RowHeightTest` and `LazyRowHeightTest` on Android, the demo's list tests checking every row against the next and a slow-machine list test with `-slowMainMs`: 13 demo UI tests, about 8.5 minutes locally; the cache tests try again when other suites evict their entry)
- **Revised**: 2026-11-29T05:53-08:00 (the iOS render pool of two lanes: `RenderPoolTests` on the simulator, `ConcurrentRenderTests` in the core, and how to run both under Thread Sanitizer)
- **Revised**: 2026-11-29T06:40-08:00 (a `MermaidUIView` sized to zero and back, cleared and given a diagram of the same size, and in a table scrolled down and back keeps its content size, zoom and scroll position: `ZoomViewTests`)
- **Revised**: 2026-11-29T06:45-08:00 (a SwiftUI `MermaidView` reused for another message keeps each message's zoom in its own `MermaidViewportState`: `ViewportStateTests`)
- **Revised**: 2026-11-29T23:10-08:00 (an iOS image drawn off the main thread never draws a cached diagram's CoreText lines, read from a count of draws, and draws the same pixels: `SceneRendererTests`)
- **Revised**: 2026-11-29T23:45-08:00 (the Android View's default error message redrawn in a new colour scheme or night mode and wrapped at a new width or padding, with no new render: `DefaultErrorTest`)
- **Revised**: 2026-11-30T00:06-08:00 (the render loop's states: `MermaidRenderLoopTest` on Robolectric and `RenderLoopTests` on the iOS Simulator, with a hook that holds an iOS render where it hops back to the main actor)
- **Revised**: 2026-11-30T00:07-08:00 (content that changes or goes under a finger on the Android View: no stretch left, no jump or zoom on the next diagram, a growing stream keeps the drag: `GestureContentTest`, with the platform's stretch put back on Robolectric)
- **Revised**: 2026-11-30T00:20-08:00 (validation: the `merfolk check` cases both command lines run, the corpus's `validate` stage and its shared `validate` folder)
- **Revised**: 2026-11-30T00:46-08:00 (the streaming shortcut sweep: `StreamingShortcutSweepTest` and `StreamingShortcutSweepTests` stream every 32nd conformance source with and without the session's no-parse answer in the core jobs, and every source in the nightly invariant jobs)
- **Revised**: 2026-11-30T01:05-08:00 (the iOS view tests that read a diagram back from the caches give their views caches of their own: the shared ones lost the source's parse to the other suites in about half the full runs, and the retry, which gave up whenever another suite built a scene meanwhile, failed now and then)
- **Revised**: 2026-11-30T01:30-08:00 (SwiftUI's height cap: `MaxHeightTests` on the iOS Simulator)
- **Revised**: 2026-11-30T02:25-08:00 (the demo's `UIHostingController` list host tells Auto Layout of a reused row's new size, so its UI test's flings no longer stop short of the last row in about one run in three)
- **Revised**: 2026-11-30T04:05-08:00 (a given diagram and the zoom handed between views on Android: `setDiagram` and `Mermaid(MermaidState.Ready(d))` in `MermaidViewContentTest` and `MermaidContentTest`, `ViewportSnapshotTest` on Robolectric, the demo's `MermaidViewportStateTest`)
- **Revised**: 2026-11-30T04:22-08:00 (a given diagram and the zoom handed between views on iOS: `ContentIdentityTests`, `RenderLoopTests` and `ViewportStateTests`)
- **Revised**: 2026-11-30T04:20-08:00 (each Android view in the other toolkit's list, on a device: `AndroidViewInLazyColumnTest` and `ComposeViewInRecyclerViewTest` in the demo, with a Robolectric row-height test for a parent like Compose's AndroidView container)
- **Revised**: 2026-11-30T04:25-08:00 (the gesture value: pan only, no gestures and double tap off, tested on all four views; the paragraph after the list hosts)
- **Revised**: 2026-11-30T05:00-08:00 (the render loop back on the main thread after its parse and layout whatever the composition's dispatcher: `RenderThreadTest` with the v1 rule's unconfined one)
- **Revised**: 2026-11-30T06:38-08:00 (the full-screen viewers: their unit tests and goldens on each platform, the demos' tap-to-open tests on a device and the simulator, and the demo's hosted tests, `MerfolkDemoTests`, for presenting and dismissing on iOS)
- **Revised**: 2026-11-30T06:56-08:00 (the Android and iOS size baselines after the full-screen viewers and the two-finger pan: where each size's growth since 2026-11-27 came from, in the size gate's table)
- **Revised**: 2026-11-30T07:15-08:00 (the viewers' 16 dp and 16-point margin around the diagram, checked by each platform's viewer tests; the viewer goldens' small diagram rests at the 2x cap, centred, so they are unchanged)
- **Revised**: 2026-11-30T08:06-08:00 (list defaults: the first frame of a 50-message history in each list, the text guess's cost on the main thread, the screen-reader summary mode on all four views, and prefetch's key and order)
- **Revised**: 2026-11-30T07:16-08:00 (Markdown fences: the corpus's `markdown` stage and its shared `markdown` folder, `MermaidMarkdownTest` with a hostile message's bound, and `RecipeSnippetTest`, which compiles the recipes' calls into merfolk)
- **Revised**: 2026-11-30T08:26-08:00 (host styling: the corpus's `styled` stage and its shared `host-style` folder, which pins the scene under each source policy and the contrast floor's colours, the same in both cores; `HostStylingTest` in each core and each UI module; the `host-style` renderer cases, drawn with `"contrast": "high"`; `RecipeSnippetTest` also checks the Material 3 recipe against the file the demo compiles)
- **Revised**: 2026-11-30T11:41-08:00 (a diagram drawn on four threads at once with two host styles: every draw gets its own style's palette, in merfolk-android's `HostStylingTest`, a race run for up to a second that failed in every run before the diagram's palette cache was one reference)
- **Revised**: 2026-11-30T12:03-08:00 (content that changes under a finger on Compose, as on the View: a diagram from the caches ready on the same frame and a given diagram from other content take nothing of the drag or pinch, a new double-tap setting ends the drag, a growing stream keeps it: merfolk-compose's `GestureContentTest`)
- **Revised**: 2026-11-30T12:08-08:00 (content that changes under a finger on iOS: the demo's `testTheRestOfADragDoesNotPanNewContent` drags the UIKit wide sample, which gets other content 0.3 s in (`-swapOnDrag`), and the new diagram stays at its initial fit; 20 demo UI tests)
- **Revised**: 2026-12-01T01:50-08:00 (the iOS two-finger pan with real two-finger touches: the demo's `MerfolkDemoTwoFingerUITests`, through XCTest's private event synthesis in the UI-test target only, and an iPad simulator test of trackpad scrolling; 25 demo UI tests; the iOS job's timeout from 45 to 60 minutes)
- **Revised**: 2026-12-01T01:45-08:00 (a tap still waiting out the double-tap timeout when new content comes is dropped on the Android View: merfolk-android's `GestureContentTest`)
- **Revised**: 2026-12-01T01:58-08:00 (a touch that began on the placeholder stays the platform's on the Android View when the diagram lands under it: merfolk-android's `GestureContentTest`)
- **Revised**: 2026-12-01T02:10-08:00 (a reset on an Android View not yet laid out drops a waiting restore as well as a zoom: `ViewportSnapshotTest`)
- **Revised**: 2026-12-01T02:25-08:00 (a tap still waiting for the double tap when new content comes is dropped on iOS: the demo's `testATapWaitingForADoubleTapGoesWithItsContent` (`-swapOnTap`); 26 demo UI tests)
- **Revised**: 2026-12-01T01:53-08:00 (a growing stream keeps a Compose tap waiting for the double-tap timeout and a long press held down, and new content ends both: merfolk-compose's `GestureContentTest`)
- **Revised**: 2026-12-01T02:10-08:00 (a Compose diagram kept behind an error stays composed, a zoom animation running on to its end: `MermaidContentTest`)
- **Revised**: 2026-12-01T02:20-08:00 (the viewers' layout as authored and the iOS viewer's ways out, from the second pass over implicit state machines: a new font, and on iOS a new text size, lays the source out again with the last layout kept on screen and in share, a failure shows the given diagram, and the iOS render stops when the viewer goes, in each platform's viewer tests; four new hosted tests in `MerfolkDemoTests` for the UIKit viewer pushed inside a presented stack, in a presented tab bar controller, covered and dismissed from below, and popped past while hidden)
- **Revised**: 2026-12-01T02:21-08:00 (the guess from the text on the iOS main thread timed in CPU time against a bound scaled by the core's calibration workload, as the worst-case tests are, after GitHub's macOS runners took 2.6 ms a call on a fixed 2 ms; and its cost under twice a scan's at six times the scan)
- **Revised**: 2026-12-01T02:25-08:00 (one rule for new content in Compose, the render loop's: a viewport state that showed a source and then a given diagram starts at the fit, `MermaidContentTest`)
- **Revised**: 2026-12-01T02:45-08:00 (a zoom or a restore asked on a Compose viewport state while no `Mermaid()` shows it is for the next content, as with the SwiftUI state: `MermaidContentTest` and the demo's `MermaidViewportStateTest`)
- **Revised**: 2026-12-01T03:20-08:00 (a restore or a zoom asked on a Compose viewport state in the same handler as new content, given or from a source, is for that content, and one a composition has seen is not: `MermaidContentTest`)
- **Revised**: 2026-12-01T03:40-08:00 (a zoom asked while a Compose diagram is measured to no height waits for a size and goes about the centre, as on the View: `MermaidContentTest`)
- **Revised**: 2026-12-01T04:10-08:00 (a restore asked on the SwiftUI viewport state in the same action as a new source is for that source, and a zoom a layout has seen is not: `ViewportStateTests`)
- **Revised**: 2026-12-01T02:49-08:00 (the Android size baseline after the touch and content work on both views and the viewers' layout as authored: where each size's growth came from, in the size gate's table)
- **Revised**: 2026-12-01T02:55-08:00 (the SwiftUI viewport state hears only its view's reports: `ViewportStateTests` holds a diagram that comes and goes before the view reports, which left the state with a viewport in about one full run of the UIKit tests in ten, and waits for a reused row at its diagram's height)
- **Revised**: 2026-12-01T04:15-08:00 (the render-limits audit's packet, journey, sequence and theme regressions: worst-case cases bounded in work units as well as CPU time, and the performance gate's `regression` inputs)
- **Revised**: 2026-12-01T03:30-08:00 (the render-limits audit's flowchart, class, state, ER, requirement and quadrant parser regressions: worst-case cases bounded in work units as well as CPU time, and the performance gate's `regression` inputs)
- **Revised**: 2026-12-01T03:40-08:00 (the render-limits audit's Gantt inputs: worst-case cases bounded in work units as well as CPU time, its two axis inputs at full size stopping at a budget (`ganttAxisWorkStopsAtTheBudget`), and the performance gate's `regression` inputs)
- **Revised**: 2026-12-01T03:34-08:00 (worst-case timing tests: fourteen more of the render-limits audit's inputs, each with its work units asserted, the same in both cores, and the performance gate's `regression` inputs with them)
- **Revised**: 2026-12-01T03:57-08:00 (a zoom or a restore asked while an iOS view is still being sized ends where the same call asked at the final size does, on `MermaidUIView` and through the SwiftUI viewport state in a hosting controller that grows after the call, until the first gesture: `ViewportStateTests`; the demo's list hosts zoom row 7 without waiting for its height)
- **Revised**: 2026-12-01T04:35-08:00 (docs/ios.md's table recipe gives rows its diagrams' height to a pixel at 2x and 3x, the window's display scale overridden so any simulator runs both: `RowHeightTests`; the demo's row check holds a view to its diagram's height to a pixel, and the iPad trackpad test checks the rows too)
- **Revised**: 2026-12-01T05:05-08:00 (a restore asked on a Compose viewport state with new content shown from a placeholder, or while the placeholder shows, is for the diagram that comes, as on the View: merfolk-compose's `ViewportRestoreTest`)
- **Revised**: 2026-12-01T05:15-08:00 (a restored Compose diagram measured to nothing and back is restored again, as on the View: `ViewportRestoreTest`)
- **Revised**: 2026-12-01T05:15-08:00 (a restore asked on the SwiftUI viewport state with a new source in a `List` row is for that source: `ViewportStateTests`)
- **Revised**: 2026-12-01T05:20-08:00 (a zoom asked on a Compose viewport state while a restored diagram is measured to nothing ends the restore once applied, so the next size keeps it, as on the View: `ViewportRestoreTest`)
- **Revised**: 2026-12-01T05:25-08:00 (a zoom asked on the SwiftUI viewport state while its view is out of a window stays with the content it shows: `ViewportStateTests`)
- **Revised**: 2026-12-01T05:30-08:00 (a Compose press on new content that came within the double-tap timeout of a tap on the last is a first press, a tap or a long press, as on the View and iOS: merfolk-compose's `PressAfterNewContentTest`)
- **Revised**: 2026-12-01T05:30-08:00 (the render-limits test plan: the performance gate's budget coverage check, its work units for every conformance fixture and the hostile set with each stage's checks, measure requests and measured text, the budget's headroom computed from them, and the worst-case tests' CPU-time bounds turned into exact work units)
- **Revised**: 2026-12-01T05:40-08:00 (a restore asked on the SwiftUI viewport state with a new source whose view is made again (`.id(source)`) is for that source, and the old view no longer reports: `ViewportStateTests`)
- **Revised**: 2026-12-01T05:55-08:00 (the SwiftUI viewer lays out as authored when a cancelled render ends after its task started again for the same request: `ViewerTests`)
- **Revised**: 2026-12-01T09:10-08:00 (the UIKit viewer renders as authored only while it is open, not when its view is loaded before it is shown nor for a style set after it went: `ViewerTests`)
- **Revised**: 2026-12-01T09:20-08:00 (a hidden UIKit viewer moved from one container to another in the same turn is not closed: `ViewerTests`)
- **Revised**: 2026-12-01T09:35-08:00 (phone-fit invariants for every family: `PhoneFitInvariantsTest` and `PhoneFitInvariantsTests` fit each family's invariant sources, and a generator of block grids, to 240, 320, 358 and 390 points and check the scene's geometry there, which the invariant tests checked only as authored; they fail with the Block reflow fix `964a4b39d` reverted; three open bugs they found are listed in "Phone fit" and left out until fixed)
- **Revised**: 2026-12-01T09:46-08:00 (the Markdown splitter on random messages: `MarkdownSplitPropertyTest` and `MarkdownSplitPropertyTests` split 300 generated messages on every change and 20,000 and 2,000 a night, check the streaming promises on every prefix and that the complete split finds the generator's diagrams and cuts text where a list item ends, and pin both splits of each, the same numbers in both languages; they fail with each of the three splitter fixes of 2026-12-01 reverted)
- **Revised**: 2026-12-01T10:30-08:00 (phone fit: a flowchart link from a subgraph stays on its outline beside links from its members, and the flowchart check of link ends at subgraphs runs on narrowed nodes again)
- **Revised**: 2026-12-01T10:32-08:00 (the phone-fit invariants check a reflowed block or group spanning more columns than its group again: the Block reflow keeps it inside, so `spanMayOverflowWhenReflowed` is gone)
- **Revised**: 2026-12-01T10:45-08:00 (the gesture rules under random use: merfolk-android's and merfolk-compose's `GestureSequenceTest`, 500 seeded sequences of touches, content changes and zoom calls each, about 10 to 15 s, more with `MERFOLK_GESTURE_SEQUENCES` and `MERFOLK_GESTURE_SEED`; the five Compose bugs it found fixed and no longer left out)
- **Revised**: 2026-12-01T10:45-08:00 (phone fit: a sequence note whose text is wider than the note, as Mermaid draws one over two participants named right to left, is wrapped, and every note's text is checked to be inside it)
- **Revised**: 2026-12-01T12:00-08:00 (a zoom or a restore asked while `MermaidView` is still being sized ends where the same call asked at the final size does, until the first gesture, as on iOS: `ViewportSnapshotTest` and the demo's `MermaidViewZoomTest`)

## Overview

Where it runs: **PR** is a pull request whose changed files need it (for ci.yml the stage map, below; for the gates the gates workflow's own path filters); **main** is every push to main, the weekly full CI run and any `full-ci` run, which run everything in ci.yml; **nightly** is `.github/workflows/nightly.yml` and the gates workflow's nightly run; **monthly** is `.github/workflows/mutation.yml`; **on demand** is by hand. Minutes are per run on GitHub's hosted runners, estimated from local timings (the first real runs will tell); macOS minutes are billed at 10 times the Linux rate.

| Layer | What it guards | Where it runs | CI minutes (Linux / macOS) | Updating expectations |
|---|---|---|---|---|
| Unit tests, both cores | each component's own rules | PR (core code), main | inside the core jobs | edit the test |
| `merfolk check`, both command lines | the same output and exit status for the same input: the cases in `conformance/cli/` (its README), run by `kotlin/merfolk-cli`'s `CheckTest` and the Swift `MerfolkCLITests`; `validate`'s JSON and text forms are the corpus's `validate` stage | PR (the command line, core code), main | inside the core jobs | `./gradlew :merfolk-cli:test -Pmerfolk.regenCli`, then Swift must match |
| Worst-case inputs, both cores | inputs under the limits that once took seconds charge exactly the work units they did, the same in Kotlin and Swift, and are inputs of the performance gate's budget coverage check, which bounds their time per unit on any machine: `FlowParserTest`, `SubgraphParserTest`, `GanttSceneTest`, `SequenceInputTest`, `StreamingSessionTest` and `AdversarialInputTest` (Markdown labels that never close, and the lexer alone on them past the label length limit, the limit itself, `classDef` on thousands of elements, one `linkStyle` on hundreds of edges, journeys with thousands of actors, thousands of sequence activations, statements whose items expand (an id named thousands of times, ids × items stored), the render-limits audit's inputs (and its two Gantt axis inputs at full size, stopped at a budget), and `validate` on sources with thousands of diagnostics), each with its Swift twin ([below](#worst-case-inputs)); the same shapes, small, are `conformance/fixtures/fuzz-regressions` fixtures, so both fuzzers start from them | PR (core code), main | inside the core jobs | none: a slow input is a bug; add each one found |
| Streaming shortcut sweep, both cores | the streaming session's no-parse answer (text appended without a separator, after a parse that holds nothing) never changes a step: conformance sources, their first 1,500 units, streamed as every prefix and in chunks of one to seven units, with and without it (`StreamingShortcutSweepTest`, `StreamingShortcutSweepTests`) | PR (core code), main (every 32nd source, about 5 seconds in Kotlin and 25 CPU-seconds in Swift); nightly (every source, `MERFOLK_STREAM_SWEEP=all`, in the invariant jobs) | inside the core jobs; nightly a few minutes | none: a difference is a bug in what a parse reports as held |
| Conformance corpus (~6,180 fixtures) | parse, model, layout, scene, streaming, phone fit and estimate output of both cores, byte for byte the same files, geometry exact | PR (scoped to the changed families), main | Kotlin core job ~8, Swift core job ~13 (with everything below marked "core jobs") | both regenerators, review the diff (fixture-diff) |
| Regenerators leave git clean | the committed corpus is exactly what each language writes | PR (core code, fixtures), main | in the core jobs | run the regenerator, commit |
| Scene digests (~4,900 harvested Mermaid diagrams) | real-diagram scenes of every family, phone width and unbounded | PR, main (core jobs) | in the core jobs | the regenerators rewrite `scene-digests.json` |
| Mermaid oracle | every recorded verdict still what Mermaid 12.2.0 says | PR (`tools/oracle/**`), main, nightly | ~10 / 0 | `tools/oracle` (its README) |
| Float-ops check and parity lint | no transcendental maths or FMA in either core; no Swift construct known to make the cores disagree | every run (stage-map job) | <0.5 / 0 | fix the code or annotate why it is safe |
| README family table | README.md's table of diagram families lists exactly the family registry's families (`Families.ALL`, Kotlin and Swift alike) with each Mermaid corpus's current agreement counts | every run (stage-map job) | <0.1 / 0 | `python3 tools/readme-families.py --write` (the words of each row are in the script) |
| Provenance manifest | `tools/oracle/provenance.json` lists every folder of both cores (and every family of the oracle), and the oracle's `package.json` and lockfile pin the versions it names | every run (stage-map job) | <0.1 / 0 | edit the manifest (tools/oracle/README.md, "Provenance") |
| ABI and API dumps | the public API of every module, Kotlin and Swift | PR (core, Android, iOS code), main | in the core, Android and iOS jobs | `./gradlew updateKotlinAbi`, `tools/swift-api-dump.sh --write` |
| Invariant tests (21 families) | properties of every diagram on seeded random sources: no overlap, edges on outlines, ids, accessibility, hit testing, determinism, streaming, phone fit, themes | PR and main (50 sources a family, in the core jobs); nightly (2,000 Kotlin, 500 Swift, new seeds) | per change in the core jobs; nightly ~7 + ~10 / 0 | none recorded; a failure is a bug or a changed rule |
| Phone-fit invariants (21 families) | the scene a phone gets: each family's invariant sources and 50 block grids fitted to 240, 320, 358 and 390 points, finite and on the canvas, parents holding children, nodes apart, labels and text inside their shapes, a reflowed block grid's groups and rows holding their blocks, and the family's own checks where the adaptation keeps its layout ([below](#phone-fit)) | PR and main (50 sources a family, in the core jobs); nightly (2,000 Kotlin, 500 Swift, in the invariant jobs) | about 3 s of the Kotlin job and 11 CPU-seconds of the Swift job; nightly about 0.5 + 2 / 0 | none recorded; a failure is a bug, or a layout Mermaid draws that way (an exception with its reason) |
| Markdown splitter properties, both cores | `MermaidMarkdown.split` on generated messages (setext headings, lists with diagrams and text after them, nested lists and quotes, open fences, CR, CRLF and LF, tabs): the parts' rules and the streaming promises on every prefix, the generator's diagrams line for line, a part starting where a line leaves a list item that held one, and both languages' splits pinned alike ([below](#markdown-splitter-properties)) | PR and main (300 messages, in the core jobs); nightly (20,000 Kotlin, 2,000 Swift, new seeds, in the invariant jobs) | about 1 s of the Kotlin job and 10 s of the Swift job; nightly about 1 + 2 / 0 | the pin: the failure prints both numbers; a broken promise is a bug |
| Kotlin-against-Swift differential | both cores agree on generated diagrams, every stage | PR and main (smoke: 1,000 inputs, the changed families); nightly (15 minutes, a new seed) | smoke ~3 plus ~0.5 in the Swift core job; nightly ~25 / 0 | none: they must agree; a divergence becomes a fixture and a fix |
| Fuzzers (Jazzer, MerfolkFuzz) | no crash, hang or failed check on hostile input | PR (smoke, the fuzzers), main; nightly (20 minutes each, corpus kept) | smoke ~4 + ~5; nightly ~25 + ~30 / 0 | a finding becomes a `fuzz-regressions` fixture |
| Golden images, Android | the renderer (frozen scenes in `conformance/render/`) and the views, scene to pixels | PR (renderer, views, core, the goldens), main | ~6 alone, ~3 inside the Android job / 0 | `-Pmerfolk.recordGoldens` |
| Golden images, iOS | the same on iOS 26.2 | PR (renderer, views, the goldens), main | 0 / ~3 inside the iOS job | `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1` |
| Android modules | lint, JVM unit tests, publishing dry run and the staging repository check (`tools/release/check-bundle.py`: POMs, archives, checksums, the licences and notices in every jar and AAR) | PR (Android code, Kotlin ABI, `tools/release/`), main | ~13 / 0 | edit the test |
| Android instrumented tests | the views and the demo on an API 34 emulator | PR (Android code), main | ~6 / 0 | edit the test |
| iOS tests | Simulator builds (debug, release), MerfolkUIKitTests, the demo's UI tests | PR (iOS code), main | 0 / ~28 | edit the test |
| fixture-diff report | nothing fails: before and after pictures of every changed fixture, for review | every pull request (report only when fixtures changed) | ~0.5 / 0 | none |
| Benchmark | speed and memory, recorded as artifacts | nightly | ~10 + ~10 / 0 | none (docs/research/2026-11-22-performance.md) |
| Swift core on macOS | Apple's toolchain and Foundation agree with Linux | nightly | 0 / ~5 | none |
| Performance gate | work units (exact, one baseline for both languages) and calibrated wall time of parse, scene and phone-fit scene for every harvested Mermaid diagram and 14 larger generated ones | PR and main (gates.yml: Kotlin, core Swift, `mermaid-*` fixtures, `tools/perf`), nightly; Linux, both languages | ~5 Kotlin (with the Android size gate) + ~4 Swift / 0 | `./gradlew :merfolk-core:perfGate -Pperf.update`, `swift run -c release MerfolkBench gate tools/perf update`; commit `tools/perf/` |
| Size gate, Android | the published jar and AARs, within 5% | as the Kotlin performance gate, in its job | in that job | `tools/size/android-size.py --update` |
| Size gate, iOS | how much an app's Release executable grows with each module, within 5% | nightly (gates.yml), on demand | 0 / in the Apple coverage job | `tools/size/ios-size.sh --update` |
| Code coverage (Kover, llvm-cov) | which families and files the tests reach; a report, never a failure | nightly (gates.yml), on demand | ~8 / ~10 to 15 (with the iOS size gate) | none |
| Mutation testing (PIT, Kotlin) | whether the tests notice small bugs planted in a family's code; a score, never a failure | monthly (a third of the families each month), on demand | a few hours a month / 0 | none |

Totals, estimated: a typical pull request on one family's core code is about 31 Linux and 0 macOS minutes; one on the iOS renderer about 1 Linux and 28 macOS; a full run (every push to main, the weekly CI run on Mondays, `full-ci`) about 69 Linux and 29 macOS; the nightly workflow about 130 Linux and 5 macOS. The gates workflow adds about 9 Linux minutes to a change its filters match and about 17 Linux and 10 to 15 macOS a night; mutation testing a few hours of Linux minutes a month. The section "What CI costs" has the breakdown.

## CI and stage-aware selection

Four workflows check the code (the fifth, `.github/workflows/release.yml`, releases: on a pushed version tag, or by hand as a dry run; docs/RELEASING.md): `.github/workflows/ci.yml` (every pull request, every push to main, a weekly full run on Mondays at 09:00 UTC, and on demand), `.github/workflows/nightly.yml` (the slow checks, at 10:00 UTC and on demand), `.github/workflows/gates.yml` (the performance, size and coverage gates: pushes and pull requests its own path filters match, nightly at 07:41 UTC, on demand) and `.github/workflows/mutation.yml` (mutation testing, on the 1st of each month and on demand). The stage map below chooses ci.yml's jobs only; the gates have their own section, "Performance, size, coverage and mutation gates".

### The CI jobs

| Job (check name) | What it guards | Runner | Runs when (pull requests) |
|---|---|---|---|
| Stage map (what this change runs) | Picks the jobs below; the float-ops check (`tools/check-float-ops.sh`), the parity lint (`tools/check-parity.py`), the README family table (`tools/readme-families.py --check`), the provenance manifest (`node tools/oracle/upgrade.mjs --check-manifest`); the stage map's guards | Linux | always |
| Kotlin core (unit tests, conformance, ABI) | `:merfolk-core:check` (unit tests, invariant tests, the conformance corpus, the scene digests, the ABI dump, the bench compiled), the Jazzer harness compiled, the Kotlin regenerator leaves the corpus unchanged | Linux | core code, core tests, fixtures, the Kotlin ABI dump, the renderer's test set |
| Differential smoke inputs (Kotlin) | 1,000 generated inputs of the changed families (seed 1) and their Kotlin digests, for the Swift core job | Linux | core code, core tests, the differential's tools, Kotlin's fuzz source set |
| Swift core on Linux (unit tests, conformance, API, differential smoke) | `swift build --build-tests`, `swift test` (MerfolkCore's unit and invariant tests, the corpus, the scene digests), MerfolkCore's API dump (normalised), the Swift regenerator leaves the corpus unchanged, the differential smoke's Swift half, `swift build -c release` | Linux (`swift:6.3.3-noble`) | as the Kotlin core job, plus the Swift API dump |
| Android modules (lint, unit tests, golden images, ABI, publishing) | `:merfolk-android:check :merfolk-compose:check :demo:check` (the golden images among them), the publishing dry run and `tools/release/check-bundle.py` on its output; with only `golden_android` set, just the golden-image tests | Linux | Android library or demo code, the Kotlin ABI dump; core code, the Android goldens or the renderer's test set (goldens only) |
| Android instrumented tests (API 34 emulator) | `connectedDebugAndroidTest` of merfolk-android and of the demo | Linux (KVM) | Android library code (both), demo code (the demo's) |
| iOS (Simulator builds, UIKit tests, golden images, API dump, demo) | Debug and Release Simulator builds, MerfolkUIKitTests and MerfolkGoldenTests on an iOS 26.2 simulator, the three-module API dump, the demo build and its UI tests | macOS | UIKit/SwiftUI code (all), the demo (its build and UI tests), the Swift API dump; the iOS goldens or the renderer's test set (goldens only) |
| Mermaid oracle (re-verify every recorded verdict) | `tools/ci/oracle-verify.sh` (below) | Linux | `tools/oracle/**` |
| Fuzz smoke (Kotlin, Jazzer) | both targets for 15 s, findings triaged (below) | Linux | the fuzzers |
| Fuzz smoke (Swift, MerfolkFuzz) | the harness self-test, both targets for 30 s, findings triaged | Linux (`swift:6.3.3-noble`) | the fuzzers |
| Fixture diff report | the before-and-after report of changed fixtures and its pull request comment (section "Reviewing behaviour changes") | Linux | every pull request; the tool's tests and the upload only when fixtures or the tool changed |

Pushes to main, the weekly run and manual runs run every job (the fixture diff report only runs on pull requests).

### How a pull request's jobs are chosen

The `changes` job runs `ruby tools/ci/affected.rb --base origin/<base>`, which takes `git diff --name-only origin/<base>...HEAD` and maps each file with [`tools/ci/stages.yml`](../tools/ci/stages.yml): the first rule whose globs match wins, and the union of the matched rules' jobs runs. The run summary has a table of every job flag, whether it ran, and why (which rule, for which family); a skipped job shows as skipped, which branch protection counts as passing.

| A change to | Runs |
|---|---|
| shared core code: the registry at the top of the families folder and the shared folders, `api`, `parsing`, `layout` (with the Pele port), `scene`, `theme`, `text` and `runtime` (Swift: `Api`, `Parsing`, …; `shared_dirs` in the map) | both core jobs on every family, both regenerators, the differential smoke on every family, the Android golden images |
| one family's core code, unit tests or conformance hooks, in either language: anything below its folders (`…/core/families/pie/`, `…/core/conformance/families/pie/`, `swift/Sources/MerfolkCore/Families/Pie/`, `swift/Tests/MerfolkCoreTests/Families/Pie/`, `swift/Tests/MerfolkCoreTests/Conformance/Families/Pie/`) | both core jobs on that family and the families that use its code (`uses:`), both regenerators, the differential smoke on those families, the Android golden images |
| the other core tests and test support (`kotlin/merfolk-core/src/test/**`, `swift/Tests/MerfolkCoreTests/**`) | both core jobs on every family, both regenerators, the differential smoke |
| `conformance/fixtures/<family folder>/**` | both core jobs on that family (and its users), the fixture-diff report |
| `conformance/fixtures/{test-measurer,theme,diagram-family,fuzz-regressions,validate,markdown,host-style}/**` | both core jobs on the shared fixtures only, the fixture-diff report |
| `conformance/render/**`, `kotlin/merfolk-core/src/testFixtures/**`, `swift/TestSupport/**` (the renderer's test set and the scene.json readers) | both core jobs (the readers' round trip, shared fixtures only), the golden images on both platforms |
| `kotlin/merfolk-android/src/test/goldens/**`, `kotlin/merfolk-compose/src/test/goldens/**` | the Android golden images |
| `swift/Goldens/**`, `swift/Tests/MerfolkGoldenTests/**` | the iOS golden images |
| `kotlin/merfolk-android/**`, `kotlin/merfolk-compose/**` | Android modules, both instrumented suites, Android golden images; not the core corpus |
| `swift/Sources/MerfolkUIKit/**`, `MerfolkSwiftUI/**`, `swift/Tests/MerfolkUIKitTests/**` | the iOS job with its demo and golden images; not the core corpus |
| `kotlin/demo/**`, `swift/Demo/**` | that platform's demo tests |
| `tools/oracle/**` | the oracle check |
| `tools/fuzz/**`, `swift/Fuzz/**` | both fuzz smokes |
| `kotlin/merfolk-core/src/fuzz/**` (Jazzer's harness and the differential's generator) | both fuzz smokes, the differential smoke |
| `tools/xfuzz/**` | the differential smoke (and the Swift core job that runs its Swift half) |
| `tools/fixture-diff/**` | the fixture-diff tests and report |
| `tools/perf/**`, `tools/size/**`, `tools/coverage/**`, `tools/mutation/**` (the gates' baselines and scripts) | nothing in ci.yml: gates.yml and mutation.yml run them on their own triggers |
| `docs/**`, any `*.md` (except `conformance/diagnostics.md`, which the tests read), `tools/layout-bakeoff/**`, `tools/render-cases.sh` | nothing but the stage map (and the fixture diff report's comment) |
| `.github/**`, build files, `Package.swift`, `tools/ci/**` (the map itself), or any path no rule matches | everything |

**Families.** A family rule adds its family to `MERFOLK_FAMILIES` (for example `pie,gantt`), which both conformance runners, both scene-digest suites and the differential's generator read: they run that family's fixtures (folders `mermaid-<family>`, `<family>-*`, `class-diagram` for class) plus the shared fixtures, and the `pendingIn` rule still holds for every fixture that runs, so a pending marker that would flip still fails. `all` or unset runs every fixture; `none` runs the shared ones only (the differential smoke then generates every family). An unknown name fails the run. Locally: `MERFOLK_FAMILIES=pie swift test`, `cd kotlin && MERFOLK_FAMILIES=pie ./gradlew :merfolk-core:test`. Only the corpus, the digests and the smoke's inputs are scoped; the unit and invariant tests always run in full. `MERFOLK_CONFORMANCE_ONLY` (fixture name prefixes; section "Running only some conformance fixtures") narrows the corpus further, after the family scoping; CI does not set it.

**Guards** (`ruby tools/ci/affected.rb --lint`; the `changes` job runs them every time):

- every core source file must be in a family's folder (`families:` and `family_dirs:` in the map) or a shared one (`shared_dirs:`). One that is not (a file left at the top of the core) is a warning, and a change to it runs everything;
- a family's file (sources and tests) must not use a type, top-level function or property that only another family declares, unless the map's `uses:` says so; that is an error. With `uses: {requirement: [er, flowchart]}`, a change to er or flowchart also runs requirement's fixtures. On 2026-11-27 the guard found such uses in seventeen families, nearly all helpers that lived in one family's files (`FlowParser.jsTrim`, `PieParser.attributeQuotes`, `PieScene.displayText`, `PieTrig`, `SequenceLexer.encodedView`, `ErParser.heldWordEnd`, the mindmap lexer's tokens); on 2026-11-28 those moved to shared files (`MermaidLexing`, `LangiumTerminals`, `LabelText`, `Trig`, `OutlineLexer`, `Js`, `Boxes`), and the map keeps two entries: the ER scene's layout with `LayoutFlowchart`, and the requirement scene's with that and the ER scene's drawing. During this integration it caught two new ones (the Gantt title fix's use of pie's `displayText`, the state streaming fix's use of the ER parser);
- `job_requires:` names job flags that only work with another: every rule with `xfuzz` must also have `core_swift`, since the Swift core job runs the smoke's Swift half. A rule that breaks it is a map error.

**Forcing a full run on a pull request**: add the `full-ci` label (that starts a full run at once), or put `[full-ci]` in the pull request title or the head commit's message (it applies from the next push), or run the CI workflow from the Actions tab on the branch ("Run workflow"). Adding any other label re-runs the same selection (the `labeled` event cannot be filtered by name without risking a skipped run that hides an earlier failure).

**New jobs**: gate them with `needs: changes` and `if: needs.changes.outputs.<flag> == 'true'`, add the flag under `jobs:` in the map (and to the `changes` job's `outputs:`) if it is new, and add the paths that should run it. A job that must report on every pull request (as the fixture diff does) runs on `!cancelled() && needs.changes.result == 'success'` and gates its steps on the flag instead.

**Trying the map**: `ruby tools/ci/affected.rb --files kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/families/pie/PieScene.kt` prints the table for those paths; `--base origin/main` for your branch.

**Changing the map**: a new family adds its name and its two folder names (Kotlin's, the family's name, and Swift's) under `families:`, at its place in the cores' family registry, which the registry tests check (and its fixture folders follow the naming rule; conformance/README.md, "Adding a diagram family", has the rest); a new shared file goes in one of the shared folders, and a new shared folder in `shared_dirs:`; when the guard reports a cross-family use, either move the helper to shared code or add the `uses:` entry. Run `--lint` after.

### The Swift core on Linux

MerfolkCore imports no Foundation (only Synchronization), so its unit and conformance tests run in the official `swift:6.3.3-noble` container, Swift 6.3.3 being the compiler of the macOS image's Xcode (26.6) and so the oldest the package is built with. macOS runs only what needs the iOS SDK. The tests may use Foundation (swift-corelibs-foundation on Linux) but not Apple-only frameworks: the differential's digests use a SHA-256 in the test target (`Sha256.swift`, checked against FIPS 180-4's examples) because CryptoKit is not on Linux. The fuzzer builds on Linux too (`swift/Fuzz/MerfolkFuzz`), and the nightly workflow runs MerfolkCore's tests on macOS once a night as a cross-check. The image has no Python; the jobs that run `tools/xfuzz/xfuzz.py` there install it with apt. Locally:

```sh
docker run --rm -v "$PWD":/src:ro swift:6.3.3-noble bash -c \
  'cp -r /src /work && cd /work && rm -rf .build && swift build --build-tests && swift test --skip-build'
```

### The Swift API dump on CI

`swift/api/` is made with the Xcode in `swift/api/TOOLCHAIN` (27.2); CI's image has 26.6, and the check used to skip there. `tools/swift-api-dump.sh --check` now compares a normalised form when the recorded Xcode is not installed: import lines dropped, module-qualified names in one spelling (Swift 6.4 writes `Swift::String`, 6.3 `Swift.String`), no `@objc` on `deinit`. MerfolkCore built on Linux with Swift 6.3.3 and 6.4.2 matches the committed iOS interface in that form, so the Linux core job checks MerfolkCore's API on every core change. The iOS job checks all three modules with `--base <merge base or previous commit>`: if the normalised forms still differ, the script builds the base revision with the same Xcode; the same interface there means the difference is the toolchain's (a warning), a different one means the API changed, and the check passes only if `swift/api/` shows the same declarations added and removed. To update: `tools/swift-api-dump.sh --write` with Xcode 27.2, and commit `swift/api/`.

### The regenerators leave the corpus unchanged

`tools/ci/regen-clean.sh kotlin` and `tools/ci/regen-clean.sh swift` run each regenerator (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`; both rewrite the scene digests too) and fail with the diff if anything under `conformance/` changed. The regenerators write byte for byte and keep the oracle's `pendingIn` markers in step, so this catches drift the runners might let through. Each core job runs its language's (20 s and 50 s locally). To fix a failure, run the regenerator, review the diff (fixture-diff), and commit it.

### Android instrumented tests

`reactivecircus/android-emulator-runner` on Linux with KVM: API 34, the `aosp_atd` (Automated Test Device) x86_64 image, made for headless CI (no Play apps or background services), with the SwiftShader GPU, animations off, a Pixel 6 screen (1080x2400 at 420 dpi, as on the local emulators; without a profile the AVD is 320x640 at 160 dpi and the gesture tests' touches miss the app's window) and a 3 GB data partition. minSdk is 24, but ATD images start at API 30, and one API level keeps the job short. API 24 to 33 behaviour is not on CI: run the instrumented tests on an API 24 emulator before a release. The job first deletes toolchains it never uses (.NET, GHC, Swift, CodeQL, PowerShell, Chromium, the Azure CLI: about 16 GB): the runner image leaves about 14 GB free, and after a cold Gradle build only 2.7 GB were left, too little for the emulator's data partition, so it never started. The emulator cold-boots every run (30 to 45 s, `-no-snapshot`): a cached snapshot is refused because the action rewrites the AVD's `config.ini` at each launch ("different AVD configuration"), so a cache would only add a 1.2 GB upload. The APKs are built before the emulator starts. `RenderPerfTest` (render timings to logcat, not a check) is left out on CI with `notClass`. On 2026-11-27 the 86 tests (30 in merfolk-android, 56 in the demo, the two `ZoomScreenshots` skipped unless asked for) passed on a local API 34 ATD emulator, headless with SwiftShader, in 1 min 47 s with a warm Gradle cache; they passed again on the integrated branch. On 2026-11-28 they passed on CI (ubuntu-latest, 2 cores): 85 tests, 30 and 55 without `RenderPerfTest`, in a 5 min 42 s job with a warm Gradle cache (the emulator step 4 min: SDK and AVD set-up, a 42 s boot, the tests 1 min 58 s); a cold Gradle cache adds about 5 min to the build. Locally, on your own emulator:

```sh
cd kotlin && ANDROID_SERIAL=emulator-5600 ./gradlew :merfolk-android:connectedDebugAndroidTest :demo:connectedDebugAndroidTest
```

### iOS tests

The views' render loop ([2026-11-27-view-render-loop.md](design/2026-11-27-view-render-loop.md)) is tested the same way on each platform: content identity (the design review's regression: a good diagram, then an unrelated broken source on the same view, leaves nothing of the first on screen, in accessibility or under a tap; an incomplete edit keeps it), the parse off the main thread with a cached first frame (also after a long streamed reply elsewhere), the deadline and work budget (only the work's own time counts, and a render out of time is tried again), taps on pinned bands (a sequence diagram's participant row, a Gantt chart's task names, axis and corner), out of memory and low memory, culling, the bounded error and, on iOS, no backing store as big as a tall view, the host's background colour and the iOS 16 trait rule. Android: `MermaidViewContentTest`, `MermaidRenderLoopTest` and `RenderPipelineTest` (merfolk-android, Robolectric), `MermaidContentTest` (merfolk-compose, Robolectric, with a diagram taller than `Constraints` can hold, and a diagram kept behind an error that stays composed, so a zoom animation runs on); iOS: `ContentIdentityTests`, `RenderLoopTests`, `RenderPipelineTests` and `ParseCacheTests` (MerfolkUIKitTests; the last is serialized, since its memory warning empties the caches the others in it read). The loop's own states (a source out of time never back over a newer one, not parsed again for the same text until a restart or attach, a layout out of time marked on its own content only, the pending transitions) are `MermaidRenderLoopTest` and `RenderLoopTests`; on iOS the latter also holds a render where it hops back to the main actor (`MermaidRenderLoop.heldAtHop`, awaited after each phase's wait and before the render checks it is still current) and reuses the cell there, which a busy main queue does in a list. The caches are the process's and the other suites render meanwhile: their parses push a test's out of the parse cache (64 sources) and `ParseCacheTests` empties both caches, at any moment, even between a view's parse and its diagram on screen. So the iOS view tests that read a diagram back from the caches (the cached first frame in `ContentIdentityTests`, `MermaidUIViewTests` and `RenderLoopTests`) give their views a pair of caches of their own (`MermaidUIView.renderCaches`, `TestSupport.ownCaches()`), and are checked once; the headless ones, which read the shared parse cache, render again and check again, up to three times, when it was evicted in between. A wide row keeps its scroll view's content size, so it draws and pans, when a table sizes its cell to zero and back, when a cleared or reused view gets a diagram the size of its last one, and in a self-sizing table scrolled down and back, with and without cells that measure their row again from `onStateChange`; a zoomed view keeps its zoom and scroll position (`ZoomViewTests`, MerfolkUIKitTests). A SwiftUI `MermaidView` that a list reuses for another message, each message with its own `MermaidViewportState`, gives each state its message's zoom back (`ViewportStateTests`). A given diagram (`MermaidView.setDiagram`, Compose's `Mermaid(MermaidState.Ready(d))`) is ready on the frame it is set with no render, draws the pixels the row drew, is replaced by a later source and never by a render still in flight for an older one (held at its parse or its layout with `RenderFaults`), and another diagram or content id resets the zoom (`MermaidViewContentTest`, `MermaidContentTest`; on iOS `ContentIdentityTests`, with the SwiftUI `MermaidView(diagram:)` sized on its first layout pass, and `RenderLoopTests`, the render held where it hops back with `heldAtHop`). A viewport snapshot taken from one view and restored on another, through a `Bundle` too, gives the same scale and centre; a restore waits for a diagram, is clamped, is put back again at a new size until the next move, and is dropped when invalid, with gestures off and by new content, except one asked on a Compose or SwiftUI state with no view showing it, or on a Compose or SwiftUI state in the same handler as the new content (a SwiftUI `VStack`, a `List` row whose view is reused, and a view made again for the new source, the old one then silent), which is for the next content, though not one asked while the SwiftUI view is out of a window (`ViewportSnapshotTest`, merfolk-android; for Compose `MermaidContentTest` and the demo's `MermaidViewportStateTest`, on a device; on iOS `ViewportStateTests`, also from the SwiftUI state into a `MermaidView(diagram:viewport:)`). A zoom, a restore, or a restore and then a zoom asked while the view is still being sized (here a view 390 points wide that grows to show the whole diagram at rest, a `MermaidUIView` and the SwiftUI state's view in a hosting controller) end where the same calls asked at the final size end, the zoom about the diagram's centre, until the first gesture, after which a new size keeps the reader's zoom and scroll position (`ViewportStateTests`). The same on `MermaidView` (`ViewportSnapshotTest`, merfolk-android, Robolectric): a zoom, a restore, and a restore then a zoom asked before the diagram (which comes at the placeholder's height), right after `setDiagram` on a view sized for another diagram, and before the view grows to show the whole diagram at rest, each against the same calls asked at the final size; a drag, a zoom from code after it and a TalkBack zoom step each end it, and after a reset each new size places the initial fit. On a device, the demo's `MermaidViewZoomTest` asks a zoom before a rendered diagram, right after `setDiagram` (the case the emulator gets wrong without the rule: centred on y 51.7 of the wide sample, not 131.5), a restore then a zoom before the diagram, and a zoom before the view grows, and drags with a real touch to end it. A restore and then a zoom asked before the diagram end where the same calls end on screen, the restored centre at the new zoom, with the snapshot saying so, a restore replaces a waiting zoom, and a reset before the diagram drops a waiting restore with the zoom (`ViewportSnapshotTest`, `MermaidContentTest` for Compose, `ViewportStateTests` for UIKit and for the SwiftUI state attached to a view with no diagram yet); a zoom waiting in a SwiftUI view that goes comes back with the next view of the same content, and not another's; and new content's first settle is reported even where it rests as the last did, with the SwiftUI state nil while there is no diagram (`ViewportSnapshotTest`, `ViewportStateTests`). The SwiftUI state hears the viewport only from its view's reports, so a diagram that comes and goes before the view reports leaves it nil (`ViewportStateTests`, which queues the new content between attaching and the report: the state used to read the view itself once after attaching, and kept that viewport); the reused-row test waits until SwiftUI has laid the row out at its diagram's height, since a viewport reported at the placeholder's height comes first when the diagram is rendered rather than cached. A SwiftUI `MermaidView` under `.mermaidMaxHeight(200)` is 200 points tall, between its neighbours, and a taller diagram pans inside it, in a `VStack`, a `ScrollView` and `List` rows; a shorter diagram keeps its own height, nil removes the cap, an inner cap overrides an outer one, a cap changed later resizes the view, the placeholder is given the capped height, the contain fit fills a frame only up to the cap with the diagram whole inside, and a plain `.frame(height:)` leaves the view at its diagram's height (`MaxHeightTests`). List rows as tall as their diagrams, when a diagram arrives while the list keeps its row hidden (prefetched, or pushed off screen): `RowHeightTests` (MerfolkUIKitTests: the view sizes the cell around it again once it shows; `LazyVStack` and `List` rows; and docs/ios.md's table cell gives each row its diagram's height to a pixel at 2x and 3x, the window's display scale overridden, where a plain table's separator point used to stretch the view), `RowHeightTest` (merfolk-android, a RecyclerView: view cache, prefetch, pool, rows pushed off screen) and `LazyRowHeightTest` (merfolk-compose, a LazyColumn with a prefetch strategy of its own, since Compose's default scheduler does nothing under Robolectric). They are JVM and simulator unit tests, so they run in the Android modules job and the iOS job. `RowHeightTest` also holds a `MermaidView` under a parent that keeps no layout request of its own, as Compose's AndroidView container does: a diagram that lands while the view's own parent waits for a layout must still reach it. Each Android view in the other toolkit's list runs on a device, in the demo: `AndroidViewInLazyColumnTest` (`MermaidView` in `AndroidView` items of a `LazyColumn`, with `onReset = { it.clear() }`) and `ComposeViewInRecyclerViewTest` (`Mermaid()` in `ComposeView` rows of a `RecyclerView`), thirty messages each: row heights (diagrams drawn off screen too), a streamed diagram growing its row, reused rows never showing another message's diagram, and real touches (a vertical swipe scrolls the list, a sideways one pans a wide diagram, a pinch zooms with the list still, a zoomed vertical swipe pans to the edge, then the list). Each logs its numbers under the logcat tag `HostListTest`. The Compose rule drives the rows' frame clock too, so `ComposeViewInRecyclerViewTest` waits through the rule, never by polling the main thread alone. Every iOS view renders on the one render pool (two lanes) while Swift Testing runs the suite's tests at once, so a view test's render waits behind the others' (views are ready about 4 s into the suite on an M5 Pro, 8 to 11 s on GitHub's macOS runners): the view tests wait for a state up to `TestSupport.patience` (60 s), which costs a passing test nothing. The Compose tests use the v2 `createComposeRule`, whose effects run on the main thread as an app's do. The v1 rule's unconfined dispatcher (still the demo's device tests' rule, and many hosts') went on with the render loop on the worker thread that finished its parse or layout, where it wrote the loop's fields and the composable's state and the rule then recomposed and asked for a layout (`CalledFromWrongThreadException`, once in the demo's `MermaidComposeZoomTest`); the loop now comes back to the main thread after each, and `RenderThreadTest` (merfolk-compose, Robolectric, with an unconfined effect dispatcher) checks that a render writes no Compose state off it. The Android View's default error message follows what it is drawn with while the failure stays: a new colour scheme, night mode, a new width and new padding redraw it in the new colour at the new width, with no new render (`DefaultErrorTest`, merfolk-android; the Compose error is a `BasicText` and the iOS one an `ErrorMessageView` drawn afresh, so neither keeps a layout). Content that changes or goes while a finger is down ends that gesture on the Android View (`GestureContentTest`, merfolk-android): a stretched edge springs back when the diagram goes under a drag, the rest of a drag or a pinch neither pans nor zooms the next diagram, a new drag then moves it by just its own distance, a tap whose finger lifted but which still waits out the double-tap timeout is dropped by another given diagram or a source ready from the caches in that window (the click listener hears only the next tap, on the new diagram), a touch that began on the placeholder stays the platform's when the diagram lands under it (a long-clickable view is not long-clicked after the touch is cancelled, nor left pressed), and a stream of the same content that grows keeps the drag; on iOS the demo's `testATapWaitingForADoubleTapGoesWithItsContent` taps node A of the UIKit wide sample, which gets new content drawn the same (its own diagram under another content id) as the finger lifts (`-swapOnTap`), and no tap is reported until the next one. Compose's `Mermaid()` does the same (`GestureContentTest`, merfolk-compose), and a growing stream there also keeps a tap waiting for the double-tap timeout and a long press held down, both of which new content ends (the tap fires on nothing, the press is no long press). Robolectric turns edge effects off (its `EdgeEffect` shadow answers as if animations were off), so the test puts the stretch back with a shadow of its own and draws its frames into a `RenderNode`, as a hardware window does: drawn into a software canvas, a stretch ends at once.

The gesture rules under random use: `GestureSequenceTest` (merfolk-android for `MermaidView`, merfolk-compose for `Mermaid()` with a hoisted `MermaidViewportState`, Robolectric, real touches) generates seeded sequences of 20 to 40 steps: drags, pinches, taps, double taps, long presses, cancelled touches and idle time inside and past the double-tap timeout, interleaved with content changes (a stream that grows, a new content id, a given diagram, a failure that keeps the last good diagram, a placeholder whose render is held until it lands, `clear()` on the View; on Compose also a given placeholder, a source in no cache and no `Mermaid()` for a while, so the diagram composable goes and comes back under a finger, and the other call site) and zoom calls (`zoomTo`, a restore, `resetZoom`) asked before, with or after new content, or while no diagram shows. After every step it checks the README's rules ("Gestures", above all "New content under a finger", and "Zoom from code"): no tap or long press for a touch on content since replaced or one that began with no diagram, no tap where a touch that had a second finger lifted (Compose), the first press on new content a first press, every still tap heard once and every long hold heard as one long press, new content at its initial fit (or at the zoom or restore asked with or for it) until the next finger down, also while a fling from the last drag would still run, and a stream that grows keeping a tap or a long press; the View's also checks a stretched edge springs back (Compose's overscroll is not visible to a test there). A failure prints its seed, its steps and the fewest of them that still fail. 500 sequences a run, about 10 to 15 s each; `MERFOLK_GESTURE_SEQUENCES` runs more and `MERFOLK_GESTURE_SEED` starts elsewhere, for example `MERFOLK_GESTURE_SEQUENCES=10000 ./gradlew :merfolk-compose:testDebugUnitTest --tests '*GestureSequenceTest*' --rerun` (`--rerun`, since Gradle does not see the variables as an input). The Compose one found five bugs where `Mermaid()` broke the rules the View kept, each fixed on 2026-12-01 with a focused test (`GestureContentTest`, `MermaidPressTest`) and no longer left out of it; with the fix for a touch that began without the composable, a tap waiting on a second press, a touch that had a second finger or a fling reverted, it fails within 2,000 sequences (seeds 18, 29, 3 and 563); 10,000 sequences pass in about 65 s.

The iOS render pool (two lanes fed in order from one waiting list, so a slow render does not hold up the others; the render loop design's "The render pool (iOS)"): `RenderPoolTests` (MerfolkUIKitTests), each test on a pool of its own so what it holds and counts is its own. At most two pieces of work at once, also in a burst; work starts in the order it was given; work cancelled while it waits returns at once and never runs; a slow render, held part way through its layout by `SlowMeasurer`, does not hold up a fast render queued after it (on one lane the test fails, after `TestSupport.patience`, rather than hanging); a caller waiting for an identical render stops waiting when cancelled; and a stress test, many different diagrams of many families twice each through the views' pool at once, measured with CoreText and drawn into images, against the same diagrams one at a time. None reads a clock: work is held and let go with semaphores. In the core, `ConcurrentRenderTests` (MerfolkCoreTests, so on Linux too) renders the first four fixtures of every harvested corpus three times over on as many threads as Dispatch gives, against their scenes one at a time. Thread Sanitizer runs by hand, not in CI: `swift test --sanitize=thread --scratch-path .build/tsan` for the core on macOS (all its tests, about 5 minutes on an M5 Pro), and `xcodebuild test -scheme Merfolk-Package -destination 'id=<simulator>' -only-testing:MerfolkUIKitTests -enableThreadSanitizer YES -derivedDataPath .build/xcode-tsan` for the views on the simulator; run both after a change to what renders share.

The render without a view (`MermaidDiagram.render`, suspend on Android and `async` on iOS, and its blocking spellings) runs the same path and has tests of its own: `HeadlessRenderTest` (JVM), `MermaidDiagramRenderTest` (Robolectric) and `HeadlessRenderDeviceTest` (instrumented) in merfolk-android, `HeadlessRenderTests` in MerfolkUIKitTests (the one that reads the shared parse cache runs with `ParseCacheTests`, which empties it). A slow render is a sequence diagram drawn as a transcript with a measurer that works a few milliseconds a message: the transcript checks the render's control before each message, and the measurer holds the render at its tenth measure until the test has cancelled it (so a test run late on a busy machine still finds it part way through), so cancelling (the coroutine, the task, an interrupt) must stop it with no measure after the one held, sooner than the measures left would take on any machine (their own work alone, over a second), with nothing cached; iOS's task must even return while the measure is still held. They also check a diagram rendered before (or shown by a view) coming back with no parse, layout or measure, identical requests at once rendering once, a render cancelled while it waits for iOS's queue returning while another render still holds the queue, the deadline (`MF3012`) and budget (`MF3004`), and the blocking calls' main-thread warning. The headless golden tests draw the image off the main thread and compare it with `draw` on it. CoreText's lines are for one thread at a time, and a misuse across threads shows neither a Thread Sanitizer report nor wrong pixels, so `SceneRendererTests` reads it from a count of draws a diagram's preparation keeps: `image()` on the image queue and `imageSync` on a thread of its own leave a cached diagram's lines (the views', drawn on the main thread) undrawn and draw lines of their own, with the same pixels as a draw on the main thread.

Three more list hosts, with real touches, in the demo's UI tests (`MerfolkDemoHostUITests`, the demo's `-screen hosts`, about 55 s each, 2.8 minutes of the suite; added 2026-11-30T00:10-08:00 from the hands-on checks in [the API review by use case](research/2026-11-29-api-use-case-review.md), section 1.2): SwiftUI `MermaidView` in `UIHostingConfiguration` cells of a collection view list, `MermaidUIView` in the self-sizing table cell [docs/ios.md](ios.md) shows, and SwiftUI `MermaidView` in a `UIHostingController` in a table cell. Each has 30 rows, small, wide and tall in turn, some failing. In each, a streamed row grows with its diagram; vertical drags that start on diagrams scroll the list; a sideways drag pans a wide row and a pinch zooms it, and neither moves the list; zoomed in, a vertical drag pans the diagram and, once it is at its edge, the next one scrolls the list; flings to the bottom and back reuse cells, and rows get their diagrams while hidden. Every time the list holds still, the app checks its own cells (the demo's `HostRowCheck`, which the test reads through a label): every row on screen is as tall as its diagram (the Mermaid view's intrinsic height at its width) and inside its cell, and no cell has ever shown another row's diagram or content id. The frames the test drags by come from the app too: XCUITest's snapshots list the cells a table keeps but does not show, at stale frames. With the fix for a view sized to zero and back (`2dcd46219`) reverted, the table test fails: its wide row no longer pans. The `controller` host calls `host.view.invalidateIntrinsicContentSize()` each time it sets a row's `rootView` ([docs/ios.md](ios.md)): without it the table measured a reused cell at the height of the row it showed last and sized it again once on screen, and in about one run in three the flings to the bottom all came to rest short of the last row (120 pt, a wide row measured at a small row's height and grown after), from the commit that added the test on.

The gesture value (`MermaidZoom.gestures`, `pan` and `doubleTap`; the view API design, section 2.5). Android: `DiagramViewportTest` (the pinch range for each choice, and narrower gestures returning to the fit while wider ones keep the transform); `MermaidViewContentTest` (with double tap off an element tap fires on release, before the double-tap timeout, and the scale detector's quick scale is off; with pan only a drag pans a wide diagram and a pinch, `zoomTo` and the zoom actions do nothing; screen-reader scrolling pans an overflowing diagram with every choice); `MermaidSemanticsTest` (Compose's zoom actions only with pan and zoom, its scroll ranges and `scrollBy` with every choice); and on the device the demo's `ListScrollTest`: with pan only a mostly sideways drag pans a wide row and the `RecyclerView` or `LazyColumn` stays still, the regression test for the wide diagram that zoom off left out of reach, and with no gestures the same drag scrolls the list. The two-finger pan (`MermaidZoom.pan`), Android: `MermaidViewContentTest` (a zoomed wide diagram in a `ScrollView`: a one-finger drag sideways moves nothing and one up scrolls the `ScrollView`, two fingers pan both ways and a pinch zooms, with pan only two fingers pan and never zoom, and `canScrollHorizontally` and `canScrollVertically` are false); `MermaidPressTest` (a swipe that nothing takes is no tap, and two are no double tap); and on the device `ListScrollTest` (in the `RecyclerView` and the `LazyColumn`, on a zoomed wide row: one-finger drags up, down, sideways and diagonally leave the diagram still and scroll the list by their vertical part, two-finger drags pan it every way with the list still, a pinch zooms; and the second finger landing 0, 50 and 100 ms after the first, the first still or already moving, up and sideways, each outcome logged and checked against the table in the Android README's "Two fingers"), `MermaidComposeZoomTest` (one-finger swipes every way do not pan; two fingers do, at each timing; a pinch zooms; the screen reader still scrolls; with pan only, no zoom) and `ComposeViewInRecyclerViewTest` (one finger scrolls the `RecyclerView`, two pan the row). iOS: `ZoomTests` (the range for each choice, the recognizers and the range as the gestures narrow and widen, VoiceOver panning with no gestures), `MermaidUIViewTests` (no gestures: `isScrollEnabled` false and the pinch recognizer off, also one the zoom range made before; double tap off: the tap does not require the double tap's failure and the double-tap recognizer is off; an inner `.mermaidZoom` replaces an outer one whole; the two-finger pan: the scroll view's pan recognizer needs two touches, a two-touch pan begins whichever way it goes and a one-touch or touchless one (a trackpad) follows the one-finger rules, two fingers pinch with pan and zoom and only pan with pan only, VoiceOver still scrolls, `.none` turns it off, and a new `pan` keeps the zoom, and an enclosing list's pan does not begin while two or more touches are down, all on the diagram) and `ViewportStateTests` (a snapshot does nothing with no gestures and comes back at the rest scale with pan only); and on the simulator the demo's `MerfolkDemoTwoFingerUITests` (added 2026-12-01, the demo's `-screen hosts -pan twoFingers`, about 4.3 minutes): real two-finger drags, which XCUITest has no gesture for, from XCTest's private event synthesis (`XCSynthesizedEventRecord` with an `XCPointerEventPath` per finger, played by `XCUIDevice.shared`'s event synthesizer, as Appium's WebDriverAgent sends multi-finger actions), in one file of the demo's UI-test target, `SynthesizedTouches.swift`, reached at run time so that an Xcode without it skips these tests instead of failing to build. XCTest plays each finger a display frame at a time along the straight line between the points it is given; points closer together than a frame are not played as given (10 ms apart, a whole drag arrived at once), so a gesture gives only its corners. In the table, on a wide row zoomed to 2x: one-finger drags up, down, sideways and diagonally leave the diagram still and scroll the list by their vertical part, two-finger drags pan it every way by the drag less the 10 pt slop with the list still, and a pinch zooms; in the table and the SwiftUI collection view list, the second finger landing 0, 50 and 100 ms after the first, the first still or already moving, up and sideways, each outcome logged and checked against the table in [docs/ios.md](ios.md)'s "Two fingers" (the regression test for the table's pan taking two-finger drags up, fixed 2026-12-01); with one finger (the default) a sideways drag pans the row and an up drag pans it zoomed, two fingers pan it sideways and up, and an up drag at rest scrolls the list. On an iPad simulator, `testIPadTrackpadScrollingFollowsTheOneFingerRules` (skipped on an iPhone, so not on CI; about 7.5 minutes) sends trackpad scrolls (`XCUICoordinate.scroll(byDeltaX:deltaY:)`) in the two-finger mode: a sideways one pans the row, an up or down one pans it zoomed and at rest is the list's, never both.

Taps on empty space and long presses (`onBackgroundTap`, `onLongPress`; the view API design, section 3.1). Android: `MermaidViewContentTest` (a tap on empty space calls `onBackgroundTap` and the click listener, not `onTap`, after the double-tap timeout, and at once with double tap off or no gestures; a long press calls `onLongPress` with the element, then the long-click listener, and the drag after it neither pans the diagram nor scrolls the `ScrollView` around it, which the same drag without the hold does; with nothing listening a long hold is a tap, and a long-click listener or a context menu on the view makes it a long press; nothing fires on an error with no diagram; the view's own accessibility node offers a click labelled "Open" and a long click only while something listens, and they reach the handlers and the listeners; with the view clickable every element node is still focusable on its own and only the view's node carries the summary, as TalkBack's rule for what it stops on needs); `MermaidPressTest` (Compose, Robolectric, with real touches: the same taps, timings and long presses, a second finger before the timeout is no long press, and a long press then a drag neither pans nor scrolls a scrolling `Column`); `MermaidSemanticsTest` (the diagram's `onClick`, labelled, and `onLongClick` and the elements' `onLongClick` only with the handlers, and `longClick()`); and on the device the demo's `ListScrollTest`: a long press then a drag leaves the `RecyclerView` and the `LazyColumn` still and the wide row unpanned, and a context menu registered on the `RecyclerView` opens on a long press of a row whose diagram is long-clickable. TalkBack itself is not run: the tests check the nodes it reads. iOS: `MermaidUIViewTests` (a tap on empty space calls `onBackgroundTap`, not `onTap`, and only once there is a diagram; with double tap off the tap no longer waits for the double tap; the long-press recognizer is on the scroll view only with an `onLongPress`, the tap requires its failure, and it gives the element and its frame; VoiceOver's "Open" action is on every element only with an `onBackgroundTap`; SwiftUI's two modifiers reach the view, and with none the view has no long press of its own), and the demo's `MerfolkDemoHostUITests` with real touches (`-presses`): a table cell's `UIContextMenuInteraction` and a SwiftUI `.contextMenu` open on a hold of a diagram with no `onLongPress`, and with one a long press then a drag neither pans the wide row nor scrolls the table or the collection view, which the same drag without the hold pans.

The full-screen viewers (the view API design, section 3.5). Android: `MermaidViewerTest` (merfolk-android, Robolectric: `MermaidViewerView` shows the given diagram with no render, filling what the bar leaves inside a 16 dp margin, at the contain zoom of the box inside it; `MermaidViewerDialog` starts from a row's snapshot and hands its own back through the dismiss listener after its close button, which dismisses, and after back, which cancels, and nothing once reset to the fit; copy puts the source on the clipboard and hides with no source or `showsCopySource` off; share shows only with `onShare` and gets the diagram on screen; as authored renders the source again, shows it at the fit and hands nothing back, and keeps the given diagram when the source fails; a new font lays it out again with the last layout on screen and given to share meanwhile, the new layout held at its layout stage by `RenderFaults` so that can be read, colours alone start no render, and a new font that runs out of the work budget shows the given diagram, on screen and in share, at the viewer's own fit, handing nothing back; the buttons are 48 dp `Button`s labelled by `MermaidConfiguration.strings`; the bar takes the palette's background and line colours) and `MermaidViewerTest` (merfolk-compose, Robolectric: the same, back through the host's `Dialog`, with no scene build or parse for the given diagram; a new font never brings the row's diagram back into the share slot, and one that fails gives it the given diagram. A style change's render runs only once the rule has run the recomposition that starts it, so these tests idle the composition between looks rather than use `waitUntil`); goldens `views/viewer-bar_light.png` and `_dark` (the View, with its three buttons) and `views/compose_viewer_light.png` and `_dark`. On the device, the demo's `ViewerTest`: a real tap on a row's empty space (a point at least 24 dp from every element) opens the viewer, a pinch zooms it, a tap on its close button closes it, and the row then has the viewer's zoom, in the `RecyclerView` (`MermaidViewerDialog`) and the `LazyColumn` (`MermaidViewer` in a Compose `Dialog`). iOS: `ViewerTests` (MerfolkUIKitTests: the same rules for `MermaidViewerController` and SwiftUI's `MermaidViewer`, the viewers as their window's root, since these tests have no app, no `UIApplication`, so nothing can be presented and a button's `sendActions` reaches no target: the actions are called directly and the buttons checked to be wired to them. As authored, a new text size (a trait override) and a new font lay the source out again with the last layout on screen and in share, and one new fit, colours alone do not, popping the viewer from a navigation stack, which works with no app, cancels its render with nothing landing, the controller starts no render when its view is loaded before it is shown nor for a new font once it went, and a hidden controller taken out of its navigation stack and pushed onto another in the same turn is not closed, while one left out is, at the end of the turn, and a renderer that fails, a package seam on the controller and in SwiftUI's environment, shows the given diagram at the fit, hands nothing back, and lays out again from the failure; the SwiftUI viewer, watched with `Task.yield()` between layouts, never shows the row's diagram while a new text size is laid out, and lays out when a render task it cancelled ends after the task for the same request started again, after a text size and back and after leaving its window and coming back mid-render, with a renderer that holds each render and sees its cancellation only when let go); goldens `views/viewer-bar_light.png` and `_dark` (`MermaidViewerController`) and `views/swiftui_viewer-bar_light.png` and `_dark`, with the simulator's safe area taken away so they hold on any iPhone. The demo has a hosted test target, `MerfolkDemoTests`, for what needs the app: `MermaidViewerController` presented and dismissed from code, by its close button and by VoiceOver's escape at its fit, each calling `onClose` once with its zoom; pushed inside a presented navigation stack, its close button and the escape going back with the stack still presented; dismissed with a presented tab bar controller it is in, covered full screen and dismissed from below, and popped past while another screen hides it, each calling `onClose` once; and SwiftUI's `MermaidViewer` in a full-screen cover dismissed from code, its state handing the zoom back. `MerfolkDemoViewerUITests` drives both demo lists with real touches as `ViewerTest` does on Android: a tap on a row's empty space, a pinch, the close button (for SwiftUI, the environment's `dismiss`), and the row's zoom read back from the demo's labels.

List defaults ([the design](design/2026-11-30-list-defaults.md)). The first frame of a chat opened on 50 new diagrams lays out only the rows that fit, each with a height guessed from its text: `RowHeightTest.aFreshHistoryBindsOnlyTheRowsThatFitOnItsFirstFrame` (a `RecyclerView`, rows bound and renders started), `LazyRowHeightTest.aFreshHistoryComposesOnlyTheItemsThatFitOnItsFirstFrame` (a `LazyColumn`, items composed inside its first measure), and on iOS `RowHeightTests` (a self-sizing `UICollectionView`'s cells and a SwiftUI `List`'s rows); each prints its counts and holds them to 10 or fewer (all 50 before; 16 for the SwiftUI `List`, whose rows have a minimum height). `LazyRowHeightTest` uses the default placeholder (it had a 160 dp floor to avoid this). The guess itself (`EstimatedSize.ofText`) has the same unit tests in both cores (`EstimatedSizeTest`, `EstimatedSizeTests`), with a non-ASCII source whose scan ends inside a surrogate pair, and its cost on the main thread is counted in the units it reads (`EstimatedSizeTest`, `EstimatedSizeTests`, `RowHeightTests.theGuessFromTheTextReadsAtMostTheScan`) and timed by `TextEstimateDeviceTest` (merfolk-android, on a device, logged under `TextEstimate`; [Worst-case inputs](#worst-case-inputs)). The screen-reader summary mode: `MermaidViewContentTest` (the View's node tree: no virtual views, its own node focusable, labelled "Open", its actions, kept through new content and a reused row), `MermaidSemanticsTest` (Compose's unmerged tree: one merged node, no element children) and `MermaidUIViewTests` (UIKit's element, actions and activation through every state change, and SwiftUI's modifier). Prefetch: `PrefetchTest` (Robolectric, with the real threads) and `PrefetchTests` (the simulator, with caches and a pool of their own): a prefetched diagram is ready on a view's first frame with no render (and a `RecyclerView`'s and a `LazyColumn`'s rows'), another `minTextSize`, font size or width class is another key, a cancelled one never runs, and a view's render given after 20 prefetches runs before them; on iOS also with the other lane busy, and prefetches never on two lanes at once.

The iOS job runs MerfolkUIKitTests and MerfolkGoldenTests (`xcodebuild test -scheme Merfolk-Package -only-testing:MerfolkUIKitTests -only-testing:MerfolkGoldenTests`, about 90 s locally) and the demo's UI tests and hosted tests (`xcodebuild test -project swift/Demo/MerfolkDemo.xcodeproj -scheme MerfolkDemo`, 26 UI tests, one of them for an iPad and skipped on the iPhone, and 8 hosted ones, about 15 minutes locally and 26.3 on GitHub's runners (2026-12-01, Xcode 26.6; 20.5 before the two-finger tests), about 3 of them `testAListOfDiagramsScrollsAndRowsPanWithoutFights`; its drags move at 300 pt/s, below the 500 pt/s a list flings on from, so each one moves the list as far as the finger moves, less the touch slop; every snapshot of the list checks that no row's diagram reaches into the next row's title. `testListRowsAreAsTallAsTheirDiagramsOnASlowMachine`, about 75 s, scrolls the SwiftUI list with `-slowMainMs 30`, a demo launch argument that keeps the main thread busy two thirds of the time: a slow runner kept list rows at the height they had while hidden, which a fast Mac shows only that way) on an iPhone simulator of the iOS version in `swift/Goldens/RUNTIME` (26.2); without goldens to check, any iPhone simulator will do. Result bundles and golden differences are uploaded when a step fails.

### Fuzz triage

A fuzzer that fails on known slow inputs is noise, so `tools/ci/fuzz-kotlin.sh` and `tools/ci/fuzz-swift.sh` check every finding again before failing:

- Kotlin (Jazzer makes the core about ten times slower): each finding goes through `fuzzRepro` without instrumentation, three rounds. It passes: instrumentation-only. Over the 2 s bound in some rounds only: at the bound. Neither fails the job; anything else does.
- Swift: a crash always fails. A failed check or a hang is run with `--repro` of the plain release build up to three times (Address Sanitizer's timings are several times slower); one that passes once is at the bound or was the machine. (The Gantt chart with `excludes not a date` and an 8,000,005-day task, once 2.0 to 2.4 s and the first CI run's finding, now takes milliseconds.) Under `--coverage` on Linux, LeakSanitizer is off (`ASAN_OPTIONS=detect_leaks=0`, as macOS has it): otherwise every child that exits reports a leak as a crash.

The run summary lists every finding and its class, and the findings are uploaded as artifacts either way.

### Nightly

| Job | What | Time |
|---|---|---|
| Fuzz (Kotlin, Jazzer) | `tools/ci/fuzz-kotlin.sh 600`: raw and structured, 10 minutes each, the corpus restored from and saved to the Actions cache every night | ~25 min Linux |
| Fuzz (Swift, MerfolkFuzz) | `tools/ci/fuzz-swift.sh 1200 --coverage --self-test`: Address Sanitizer and edge coverage, so the cached corpus grows | ~30 min Linux |
| Differential (Kotlin against Swift, Linux) | `tools/xfuzz/xfuzz.py run --minutes 15`: rounds of 5,000 generated inputs, both cores in the Swift container with a JDK (the Gradle build configures without an Android SDK), a seed from the date | ~25 min Linux |
| Invariants (Kotlin, deep) | 2,000 sources a family, the seeds moved by the run number, the phone-fit invariants with them; then the streaming shortcut sweep over every conformance source (`MERFOLK_STREAM_SWEEP=all`); then the Markdown splitter on 20,000 messages | ~9 min Linux |
| Invariants (Swift, deep, Linux) | 500 sources a family, the same seeds as Kotlin's, the phone-fit invariants with them; then the streaming shortcut sweep over every conformance source; then the Markdown splitter on 2,000 messages | ~20 min Linux |
| Mermaid oracle | `tools/ci/oracle-verify.sh`: `npm ci --ignore-scripts` of mermaid@12.2.0 and jsdom from `tools/oracle`'s lockfile outside the repo, then `verify.mjs` re-records all 5,889 fixtures with a verdict and fails on any verdict or `mermaid-db.json` change (5 min locally; Node needs `--stack-size=3900`, which the script sets) | ~10 min Linux |
| Benchmark (Kotlin, Swift) | the bench's `time`, `cold` and `memory` modes (docs/research/2026-11-22-performance.md), TSVs and logs uploaded as artifacts; Swift on Linux | ~10 min Linux each |
| Swift core on macOS | `swift test` and the fuzz harness build with Apple's toolchain | ~5 min macOS |

Run it on demand from the Actions tab ("Nightly", "Run workflow"), with the fuzz minutes, the differential's minutes, seed and families, and the invariant tests' count and seed offset as inputs.

### What CI costs

Estimates from local timings and the runners' usual speed; the first real runs will tell. macOS minutes bill at 10x.

| Run | Linux min | macOS min |
|---|---|---|
| A docs-only pull request | ~1 (the stage map, the fixture diff comment) | 0 |
| A pull request on one family's core code (the typical one) | ~31: Kotlin core ~8, Swift core with the smoke's Swift half ~13, smoke inputs ~3, Android golden images ~6, the rest ~1 | 0 |
| A pull request on shared core code | ~35 | 0 |
| A pull request on fixtures only | ~22 (both core jobs, the fixture diff report) | 0 |
| A pull request on the Android renderer | ~20 (Android modules with goldens ~13, instrumented tests ~6) | 0 |
| A pull request on the iOS renderer or views | ~1 | ~45 (43.5 on 2026-12-01: builds ~7, UIKit and golden tests ~7, API dump ~1.5, the demo's build ~1.5 and UI tests ~26, of which the two-finger tests ~5.5) |
| A full run: every push to main, the weekly CI run (Mondays), `full-ci` | ~63 | ~29 |
| The nightly workflow | ~130 | ~5 |
| The gates workflow on a change its filters match (Kotlin, core Swift, `mermaid-*` fixtures, the gates' tools), beside ci.yml's jobs | ~9 (Kotlin performance and Android size ~5, Swift performance ~4, side by side) | 0 |
| The gates workflow's nightly run | ~17 (the above, Kotlin coverage ~8) | ~10 to 15 (Swift coverage, iOS size gate) |
| Mutation testing, the 1st of each month (a third of the families) | a few hours | 0 |

The differential's nightly run and the deep Swift invariants run on Linux: on macOS they would have cost about 250 and 80 billed minutes a week more. A night is about 147 Linux and 15 to 20 macOS minutes (nightly.yml and the gates); the weekly full CI run adds about 69 Linux and 29 macOS, nearly all of those its iOS job.

### Protecting main once the repository is public

(The other going-public setting, private vulnerability reporting, is in [RELEASING.md](RELEASING.md), "Going public".)

Make these CI checks required (Settings, Branches, the rule for `main`, "Require status checks to pass"); a check its job skipped counts as passing:

- `Stage map (what this change runs)` (required above all: if it fails, the jobs after it are skipped, and skipped would pass)
- `Kotlin core (unit tests, conformance, ABI)`
- `Differential smoke inputs (Kotlin)`
- `Swift core on Linux (unit tests, conformance, API, differential smoke)`
- `Android modules (lint, unit tests, golden images, ABI, publishing)`
- `Android instrumented tests (API 34 emulator)`
- `iOS (Simulator builds, UIKit tests, golden images, API dump, demo)`
- `Mermaid oracle (re-verify every recorded verdict)`
- `Fuzz smoke (Kotlin, Jazzer)`
- `Fuzz smoke (Swift, MerfolkFuzz)`

Not the `Fixture diff report` (it reports, it does not judge), and none of the gates workflow's checks: its path filters skip the whole workflow on other pull requests, and a required check that never starts blocks the merge. Also require branches to be up to date before merging (the stage map compares with the base branch), and do not require the nightly workflow's jobs: they run on main, not on pull requests. Renaming a job renames its check: update the rule with it.

## Worst-case inputs

Inputs under the limits that once took seconds (the 2026-11-27 design review, the render-limits audit, fuzzing) are checked in two halves, neither of which reads a clock ([the render-limits design](design/2026-12-01-render-limits.md), test plan):

- **Their work units, exactly, in the core tests.** Each case is parsed in both modes and drawn as authored and fitted to a phone, must report no error (so a case that stops parsing, and so stops reaching the code it is named for, fails instead of passing quickly), and must charge the units it did, stage by stage, the same numbers in Kotlin and Swift: `AdversarialInputTest.adversarialInputsChargeTheirUnits` (its `UNITS`, the lenient parse, the scene as authored and the adaptive scene at 390 points, as the performance gate runs them), `workTheBudgetDidNotSeeIsCharged` (the render-limits audit's inputs), `ganttAxisWorkStopsAtTheBudget` (the audit's two Gantt axis inputs at full size, each scene stopped at a budget of 200,000), `FlowParserTest.worstCaseInputsChargeTheirUnits` and `SubgraphParserTest.deepNestingIsBoundedAndChargesItsUnits` (the lenient and the strict parse), `GanttSceneTest.worstCaseInputsChargeTheirUnits`, `SequenceInputTest.oneStatementWithManyKeys`, and their Swift twins. Work that is not a render is counted where the code can count it: the Markdown lexer alone on each 40,000- to 48,000-unit text uncut (`theLexerStaysNearLinearOnTextPastTheLimit`) charges a unit per UTF-16 unit of it; `validate` on thousands of diagnostics (`validateFindsThousandsOfDiagnosticsAndWritesThem`) finds the same diagnostics and writes texts of the same length in both languages; a megabyte streamed past the source limit (`StreamingSessionTest.anOversizedStreamCostsTheLimitNotItsLength`) parses once, its first update, and charges that parse's units.
- **Their time per unit, in the performance gate.** Every one of these inputs is in the gate's bundle (`tools/perf/budget/inputs.py --gate`: the hostile set, the same strings, and the coverage entries `lexer`, `validate` and `markdown` for the lexer alone, `validate` and its two texts, and the Markdown splitter, `MermaidMarkdownTest.aHostileMessageIsOneText`'s message), whose budget coverage check fails a stage that spends far more time per unit than the corpus does, in calibrated CPU time on Linux, so the units track the time ([Performance gate](#performance-gate)). Work that grows too fast for its input either charges more units, which fails the test on any machine, or takes more time per unit, which fails the gate.

Change a case's units only for a change to the work that is meant, in both languages, with `tools/perf/work-units.tsv` (the gate's update): a failing assertion prints the units each case now charges, ready to paste.

One CPU-time bound is left, a smoke timing: `anOversizedSourceIsRejectedReadingOnlyTheLimit` (a 20,000,000-unit source rejected having read only the limit, which no unit counts), at a generous 100 ms in Kotlin and 200 ms in Swift times how much slower than an M5 Pro the machine runs the core (`cpuBound`, `cpuTime` in `CpuTime.kt` and `CpuTime.swift`: a calibration workload, an ordinary flowchart parsed and drawn as the cases are, timed once per test process). It takes 0 to 2 ms. The guess from the text a row's first frame shows (`EstimatedSize.ofText`, list defaults) is counted too: `EstimatedSizeTest.theGuessReadsAtMostTheScanWhateverTheSource`, its Swift twin and `RowHeightTests.theGuessFromTheTextReadsAtMostTheScan` (iOS) assert the UTF-16 units (UTF-8 bytes in Swift) it reads of a chat-sized source, one at the scan's 8,192-unit limit and two of 50,000 units, the same for the longest as for one at the limit (`EstimatedSize.textReads`). Android's `TextEstimateDeviceTest` keeps its timing on a device as the other smoke timing, against a generous 2 ms a call (about 90 µs on the CI emulator).

On 2026-11-27, on an M5 Pro, a Swift release build takes 3 to 130 ms a case: over 100 ms are the 4,900-message sequence diagrams (nested activations about 126 ms, activations and deactivations about 117), which cost their messages, not their activations (the same diagram without activations takes about as long). To time the cases in a release build, run the gate's probe on them: `python3 tools/perf/budget/inputs.py /tmp/b.tsv --no-corpus` and `swift run -c release MerfolkBench budget /tmp/b.tsv -` (docs/design/2026-12-01-render-limits.md, "Rerunning the measurements").

## Golden images

**What it guards.** The last mile, scene to pixels, on both platforms, as two stages:

- **The renderer alone.** Each case in `conformance/render/` (its README) is a committed `scene.json`,
  read back into a `Scene` by a scene.json reader in the tests' support code and drawn by the
  platform's `SceneRenderer`: Android's on Robolectric's native canvas (the real Skia, on the JVM),
  iOS's with CoreGraphics on the iOS Simulator. The parser, measurer and layout never run. 77 cases:
  three per family (21 families) in light and dark, edge cases (right-to-left text and styled
  spans, CJK, emoji, hyphenated words, every flowchart shape, every sequence arrow, edge strokes, icon
  placeholders, a 4x zoomed drawing, a pinned header and a pinned column), and three `host-style`
  cases (the contrast floor on white-on-white text and on a black sequence `rect`, and a source's
  colours dropped). 143 images per platform.
- **End to end, a small set.** The 4 cases in `conformance/render/views/` are sources set on the real
  views: `MermaidView` (Android) and `MermaidUIView` (iOS), plus the Compose `Mermaid()` and the SwiftUI
  `MermaidView` for one case. 7 images per platform. They cross every stage, so a core change can move
  them; that is their point. Beside them, a two-node flowchart in a phone-sized view (390 x 844) under
  the viewer preset, which the contain fit draws at twice its size (`ViewerGoldenTest` on Android,
  `ViewGoldenTests.aSmallDiagramFillsAPhoneScreenAtTwiceItsSize` on iOS, `views/viewer-small_light.png`
  on each).

The scenes in `conformance/render/` are frozen copies of corpus fixtures' scenes, never regenerated
with the corpus. So **a core change shows up only in the corpus's `scene.json` diffs, and a renderer
change only in the renderer goldens.** The scene.json reader is checked by a round trip in both
languages (`SceneJsonReaderTest`): every `scene.json` in the corpus and in `conformance/render/` reads
into a Scene that the corpus writer writes back to the same bytes.

**Running.**

| What | Android (from `kotlin/`) | iOS (from the repo root) |
|---|---|---|
| Renderer goldens only | `./gradlew :merfolk-android:rendererGoldens` | `xcodebuild test -scheme Merfolk-Package -destination 'platform=iOS Simulator,name=iPhone 17,OS=26.2' -only-testing:MerfolkGoldenTests/RendererGoldenTests` |
| View goldens | `./gradlew :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest` (with the other unit tests) | `... -only-testing:MerfolkGoldenTests/ViewGoldenTests` |
| All of them | `./gradlew check` | `... -only-testing:MerfolkGoldenTests` |

**In CI** the stage map's `golden_android` and `golden_ios` flags run them: a renderer or view change,
a golden image, the renderer's test set or the scene.json readers set both platforms' flags (the
renderer's own platform only, for a renderer change); a core change sets `golden_android`, since the
view goldens cross the core (Android's run on Linux; iOS's would cost macOS minutes for what the
corpus already pins byte for byte in both languages). With only the flag set, the Android modules job
runs just `:merfolk-android:rendererGoldens` and the two modules' `golden` test packages, and the iOS
job just `MerfolkGoldenTests`.

**The iOS version is pinned.** CoreGraphics and the system font draw some pixels differently from one
major iOS version to the next (iOS 27 moves glyph and dash pixels; 26.0 and 26.2 agree), so the iOS
goldens hold for the version in `swift/Goldens/RUNTIME` (26.2, on both GitHub macOS images), and every
golden test fails with instructions on another major version. `xcodebuild -downloadPlatform iOS
-buildVersion 26.2` installs the runtime. Android needs no pin: Robolectric bundles its fonts and draws
the same images on macOS and Linux (to within the tolerance below).

**Han characters on iOS depend on the host.** The system font's fallback for Chinese and kanji is
PingFang, which the iOS 26.2 simulator loads on GitHub's macOS image but not on a macOS 27 host, where
it draws them as missing-glyph boxes (Korean and kana come from fonts it loads everywhere). The one case
with Han characters (`edge-cases/cjk`) is therefore its own test, `matchesGoldenWithHan`, enabled only
where a CoreText check finds glyphs for them, and skipped with that reason elsewhere; its golden is the
first CI run's image. Android draws Han on Robolectric and checks the case everywhere.

**Tolerance.** Text is drawn with the platform's font (Robolectric's Roboto, iOS's SF Pro) at the
positions the test measurer gave, so glyphs need not fill the measured widths; the goldens pin that as
drawn. Android (Roborazzi): a pixel differs beyond a perceptual distance of 0.007, and at most 0.03% of
an image's pixels may (Linux x86-64 differs from macOS arm64 in up to 0.012%, at gradient and curve
edges). iOS (an in-repo helper, `swift/TestSupport/MerfolkGoldenSupport/GoldenImages.swift`, so the
package that apps add gains no dependency): a pixel differs when a channel is more than 8 of 255 away,
and at most 0.01% may. A size change always fails. Checked against deliberate breaks: text drawn one
pixel lower failed 137 of 139 Android renderer images; rounded corners 25% smaller failed 56 iOS ones.

**When an image differs.** The test fails, naming the image, and writes `<name>_compare.png` (golden,
difference, actual side by side) and `<name>_actual.png`: Android to
`kotlin/<module>/build/outputs/goldens/<task>/`, iOS to `.build/goldens/`. CI uploads them as the
`android-golden-differences` and `ios-golden-differences` artifacts. Review them like code.

**Updating expectations.** Recording rewrites only the images that differ beyond the tolerance (and
writes missing ones), so the diff shows exactly what changed:

- Android: `./gradlew :merfolk-android:rendererGoldens :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest -Pmerfolk.recordGoldens` (goldens in
  `kotlin/merfolk-android/src/test/goldens/` and `kotlin/merfolk-compose/src/test/goldens/`).
- iOS: `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1 xcodebuild test ... -only-testing:MerfolkGoldenTests` on
  an iOS 26.2 simulator (goldens in `swift/Goldens/`). To move to a new iOS version, write it to
  `swift/Goldens/RUNTIME` and record everything again.
- A new renderer case: `tools/render-cases.sh add CASE FIXTURE "DESCRIPTION"`, then record on both
  platforms. After a core change, `tools/render-cases.sh status` lists the cases whose fixture's scene
  changed; they keep drawing their frozen scene until `tools/render-cases.sh refresh CASE...` (then
  record again).

**CI cost.** Inside the Android modules job (Linux): locally about 35 s for the renderer goldens and
90 s for the view and Compose ones, so about 3 runner minutes, plus a cached 210 MB Robolectric jar;
about 6 minutes when the job runs the goldens alone (setup and compiling included). Inside the iOS job
(macOS): the golden target builds and runs beside the UIKit tests on the same simulator, about 50 s of
tests locally, an estimated 2 to 3 runner minutes (20 to 30 billed minutes at macOS's 10x), only when
the iOS job runs.

## Kotlin and Swift agree: the differential, scene digests, exact geometry, parity lint

The two cores must give byte-identical results (conformance/README.md). Four checks hold them to it beyond the hand-written fixtures.

| Check | Guards | Where it runs | Cost |
|---|---|---|---|
| Exact geometry | every decimal of `measure`, `layout`, `scene`, `adapt` and `estimate` fixtures equal to the thousandth (it was ±0.002, which hid drift; the measured difference was 0.000) | `./gradlew check`, `swift test`, both core jobs | none |
| Scene digests | the scenes of all ~4,900 harvested Mermaid diagrams (`mermaid-<family>/scene-digests.json`), at a phone's width class and unbounded, in both languages: real-diagram geometry for every family, where those fixtures checked only the parse | `./gradlew check`, `swift test`, both core jobs (scoped by `MERFOLK_FAMILIES`) | about 4 s in Kotlin; 8 to 16 s in Swift debug (10-core Mac), perhaps 30 s on the Linux runner |
| Differential smoke | seed 1's 1,000 generated diagrams of the changed families (every family for shared code) through every stage in both languages, every stage's digest equal | pull requests and main: the `xfuzz-inputs` job (Linux) makes the inputs and Kotlin digests, the Linux Swift core job compares them after its tests with the debug build it already has | Linux: about 3 minutes for `xfuzz-inputs` (setup and compiling the core, its tests and the fuzz source set; the run is about 10 s), under a minute in the Swift core job (installing Python, 8 s of dumps). The Swift core job waits for `xfuzz-inputs` to start (it finishes well before the other long jobs); the macOS job waits for nothing |
| Differential nightly | 15 minutes (tens of thousands of inputs, a seed from the date) | `nightly.yml`'s `differential` job, Linux (the Swift container with a JDK); dispatch inputs `xfuzz_minutes`, `xfuzz_seed`, `xfuzz_families` | about 25 Linux minutes a night |
| Parity lint | Swift constructs that have made the cores disagree (String-keyed maps, unstable sorts, `Int(Double)`, Character-based prefixes, case mapping), each fixed or annotated `// parity: <why>` | `python3 tools/check-parity.py`, the stage-map job (every run) | under a second |
| Float ops | no transcendental maths or fused multiply-add in either core: every source file, with an opt-out list (none today) | `tools/check-float-ops.sh`, the stage-map job (every run) | under a second |

Run them locally:

```sh
cd kotlin && ./gradlew :merfolk-core:test        # exact geometry and scene digests (Kotlin)
swift test                                       # the same (Swift)
python3 tools/xfuzz/xfuzz.py run --minutes 30    # the differential (Java and Swift on one machine)
python3 tools/check-parity.py
tools/check-float-ops.sh
```

`MERFOLK_FAMILIES=flowchart,pie` limits the scene digests (both runners, both regenerators) and the differential's inputs to those families, for stage-aware CI selection; `all` or unset is every family, and `none` no digests (the generator then refuses: CI's smoke turns `none` into `all`).

Updating expectations:

- Scene digests change with any scene of a harvested diagram. The regenerators (`./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`) rewrite them; both in turn must leave the tree unchanged. A digest says only that a scene changed: `python3 tools/xfuzz/xfuzz.py replay conformance/fixtures/<name>` shows both languages' full scenes of that fixture, and the review tooling's fixture diff shows the scene.
- The differential has no expectations: Kotlin and Swift must simply agree. A divergence is kept with both languages' JSON and the differing paths; `xfuzz.py minimise` shrinks it, and it becomes a conformance fixture and a fix in the wrong language (tools/xfuzz/README.md, which also lists what it has found).
- A parity-lint hit is fixed with the UTF-16 helpers (`utf16HasPrefix`, `utf16Split`, `[[UInt16]: ...]` keys, `Planner.RequestKey`, `StableSort`, `kotlinInt`), or annotated with the reason it is safe.

## Invariant tests

Rules that must hold for every diagram, checked on seeded random diagrams of all 21 families in both languages. Where the conformance corpus pins exact output for hand-picked sources, these tests pin properties for thousands of sources nobody wrote by hand, so a refactor that breaks a property anywhere fails even when no fixture covers that case.

### What it guards

Every family gets the same thirteen checks (`UniversalInvariantsTest.kt`, `UniversalInvariantsTests.swift`):

1. The source parses without errors, to a model of its family.
2. The scene is drawn, with no error.
3. Element ids are unique, and they are the model's element ids in the model's order.
4. Every element has an accessibility label that is not blank, and the reading order is a permutation.
5. Every number drawn is finite, and every element's bounds are on the canvas.
6. An element's parent is a cluster that holds it.
7. Every element is drawn by a draw group, and every draw group belongs to an element.
8. Hit testing a point inside each element (and inside its label box) finds that element, or one that hit testing's documented priority puts first (a node before a label, a label before a line, a line before a cluster; among equals the nearer, among clusters the smaller).
9. Two runs give byte-identical scenes and models; so do two phone fits.
10. Light and dark palettes have the same tokens, every token painted has a colour in both, and swapping the theme's palettes changes nothing but the palettes.
11. The size estimate is finite, at most the width asked for, and not zero for a diagram with elements.
12. Fitting to a phone (358 points, adaptive), to a narrow streaming view with the turn held, and (sequence diagrams) the transcript keeps every element; the phone report says it fits exactly when its text stays readable, and a diagram readable as authored is not adapted.
13. Streaming the source one character at a time never loses an id or changes an element's kind, and the final update draws the authored scene. Every other source streams with the session's fast path off, so every prefix is parsed, as when a token brings a line break into a statement that is still open; that is where the session must hold its last render rather than draw less. The flowchart generator breaks some edges across lines (`A\n--> B`, `A -->\nB`) with nodes first named there, ends some statements with `;`, and writes some flowchart and state sources with CRLF line ends.

Each family also has its own checks (`FamilyInvariantsTest.kt`, `FamilyInvariantsTests.swift`):

| Family | Checks |
|---|---|
| Flowchart, state, ER, mindmap | Nodes do not overlap; each edge ends on its two ends' outlines (within 0.5) |
| Class, requirement | Boxes do not overlap; each relation (and a class note's link) ends on its two ends' outlines (within 0.5) |
| Block | Siblings do not overlap; edges end on their blocks' outlines (within 1) |
| Architecture | Services do not overlap; each edge leaves and enters at the side it names |
| C4 | Elements do not overlap; each relationship ends on its two shapes' outlines (within 0.5): the box's, or one the shape paints (a person's head or body, a database's or a queue's curved end) |
| Git graph | Commit dots do not overlap; commits run in order along the flow; each branch keeps one lane |
| Sequence | Participants left to right; messages top to bottom, each between its lifelines; activations on their lifeline; notes left of, right of or over what they say; block frames hold their messages |
| Pie | Slices of at least 1% sweep angles in proportion to their values and add up to the full turn; smaller ones have no slice; legend rows in order |
| Gantt | Rows top to bottom; bars map time to x by one straight line (within d3's rounding) and stay on the axis; a task `after` another starts where that one ends |
| XY chart | Bar lengths and line points follow their values by one straight line; points in category order |
| Radar | Curve points' distances from the centre follow their values by one line |
| Quadrant | Each point's dot sits exactly where its x and y put it |
| Sankey | Node heights and link widths are proportional to the flow; links run from the source's right side to the target's left side |
| Packet | Pieces do not overlap, follow bit order and are as wide as their bits |
| Timeline, journey, kanban | Periods, tasks and columns left to right; events and cards below in order, inside their column; journey faces higher for higher scores; reading order follows |
| Mindmap, packet | Reading order follows the model (depth first, bit order) |

Where a family keeps a universal check its own way, `InvariantExceptions` (both languages) says so in one place: an empty sequence block is not drawn (as in Mermaid); a sequence `else`/`and`/`option` section is drawn by its block's frame; a Gantt task label placed left of its bar may run past the canvas's left edge (as Mermaid's view box cuts it). Two exceptions are open questions: on a phone a user journey's stacked cards drop the actor legend's `actor:` elements, and the sequence transcript drops `box:` elements.

The sources come from one seeded generator per family (`InvariantSources.kt`, `InvariantSources.swift`). Both draw from Kotlin's `Random` (`KotlinRandom` in Swift), so the two languages test the same sources; `InvariantSourcesTest` pins each family's total source length and an FNV-1a hash of its sources in both, so a generator that drifts in one language fails, even by a change that keeps the length (two words of one length swapped, a list reordered).

### Phone fit

The checks above run on the scene as authored; a phone gets the adaptive planner's scene, which reflows, wraps, stacks and turns it. The Block reflow once drew hundreds of overlapping blocks in 20,000 random sources while every invariant passed: none fitted a diagram to a phone and then looked at its geometry (check 12 compares only the ids), the block generator wrote none of the shapes, spans, nested groups, block arrows or `class a, b foo` lists that the reflow got wrong, and a block pushed out of its group has no scene parent (the scene sets one only where the block lies inside), so "parents hold their children" could not see it. `PhoneFitInvariantsTest.kt` and `PhoneFitInvariantsTests.swift` fit every family's sources, and 50 block grids from a generator of their own (`InvariantSources.phoneFitFamilies`, pinned with the others; as authored those grids draw as Mermaid's arithmetic does, overlaps and all, so the authored checks do not run on them), to content widths of 240, 320, 358 and 390 points, and check each scene:

1. Its geometry is finite and its elements are on the canvas.
2. An element's parent is a cluster that holds it.
3. No two nodes with the same parent overlap (the boxes of their hit shapes).
4. A node's label box, and the text its draw groups draw (its lines across, its box down, unless turned), are inside its bounds.
5. A reflowed block grid holds its blocks: each block inside the group the model puts it in, no two blocks of a group overlapping, and blocks in different rows apart in height, so none reaches into the row below.
6. The family's own checks (the table above), on a scene the planner adapted, where the adaptation keeps the layout they describe.

`InvariantExceptions` says where a check does not apply, each with its reason: nodes Mermaid draws over each other (pie slices, quadrant points, XY chart bars, radar curves, a packet field on several rows, a journey's actor legend rows) and a block grid not reflowed; text Mermaid draws outside its node (pie and radar legends, packet bit numbers, XY axis labels); and the family checks under an adaptation that lays the diagram out another way (a timeline's, a mindmap's and a git graph's turn, stacked journey tasks and kanban columns, packet rows split, an architecture grid turned). With the Block reflow fix `964a4b39d` (every reflowed block keeps to its cell) and the one after it reverted, check 5 fails 16 times in both languages, on block grid #16 (a right block arrow spanning six columns over the hexagon below it).

Open, found by these checks on 2026-12-01: none now; `InvariantExceptions` holds only what is so by design.

Fixed since: fitted with narrowed nodes, a flowchart link from a subgraph left it 10.4 points above its corner rather than on its outline. A link from a subgraph's member leaves the subgraph's side at the member's place, held there; the subgraph's own links that come before it on that side did not fit in the room beside it, and Pele centred them on that room, past the end of the side. They are squeezed into the room now (`PeleLayered`'s `settle`; fixture `flowchart-phone-fit/subgraph-links-beside-links-through-it`), and the flowchart's own check holds at every width. And a sequence note over two participants named right to left was half as wide as its one line of text, as authored and at 390 points. Mermaid 12.2.0 draws it so (a 250-wide note; named left to right, it moves the participants apart for the note), so as authored it stays; the diagram fitted 390 points, so the phone fit wrapped nothing. The phone fit now also wraps labels when a note's text is wider than its note (fixture `sequence-phone-fit/note-over-participants-named-right-to-left`). With both fixed, 2,000 sources a family at offsets 0, 7, 11, 42, 300 and 1,000 (Kotlin) and 1,300 at offsets 7 and 300 (Swift) found no other flowchart or sequence failure. And reflowed, a block or group spanning more columns than its group has reached past that group by its padding (8 points at 390 points); the reflow now spreads a width over its columns less the gaps between them, so it stays inside (the check runs again: `spanMayOverflowWhenReflowed` is gone).

### Running

| Language | Command |
|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:test --tests 'com.makeramen.merfolk.core.invariants.*'` (also part of `./gradlew check`) |
| Swift | `swift test --filter 'InvariantSourcesTests\|UniversalInvariantsTests\|FamilyInvariantsTests\|PhoneFitInvariantsTests'` (also part of `swift test`) |

Each family (and the phone-fit block grids) writes 50 sources by default. `MERFOLK_INVARIANT_COUNT=2000` runs more (the first 50 stay the same); `MERFOLK_INVARIANT_OFFSET=17` adds 17 to every generator's seed, for sources no pinned run tests (the scheduled runs set it to the run number); `MERFOLK_INVARIANT_MESSAGES=100` lists more failures than the default 12. A failure prints the family, the source's index, the offset when it is not 0 and the source itself, ready to paste into a fixture.

### When a check fails

There are no recorded expectations to regenerate. A failure is either a bug (fix it in both languages and add the source, reduced, as a conformance fixture) or an intended change to a property (change the check, or add the case to `InvariantExceptions` with its reason, in both languages). Changing a generator changes its pin (length and hash): the Kotlin failure prints every family's new pin, ready to paste into both `InvariantSourcesTest.kt` and `InvariantSourcesTests.swift`.

### Cost in CI

- **Per change** (inside the core jobs' `./gradlew check` and `swift test` steps, never scoped by family): about 7 to 14 seconds of the Kotlin job, and about 95 CPU-seconds of the Swift job (about 16 seconds on an 18-core Mac, perhaps 30 seconds on the 4-core Linux runner). Streaming every other source with the fast path off is most of the rise from the first version's 50 CPU-seconds. The phone-fit invariants add about 3 seconds in Kotlin and 11 CPU-seconds in Swift (1.5 s on the Mac) for 22 generators of 50 sources at four widths.
- **Nightly** (`nightly.yml`'s `invariants-kotlin` and `invariants-swift` jobs, both Linux): 2,000 sources a family in Kotlin, about 4 minutes of tests (about 7 with setup), and 500 a family in Swift in the Swift container, about 10 minutes with the build; each night from new seeds (the offset is the run number, so the run is never a build-cache hit). The phone-fit invariants run with them: about 20 to 30 seconds at 2,000 a generator in Kotlin, and 15 seconds of wall time at 500 in Swift on the Mac. The conformance corpus checks that the two languages agree byte for byte on its fixtures, not on these random sources, so the Swift run is what finds a bug only Swift has on them. A run by hand takes `invariant_count` (empty: 2,000 in Kotlin, 500 in Swift; a count given applies to both) and `invariant_offset` (empty: the pinned seeds).

### Found so far

The first runs found one bug, fixed in both languages with three fixtures (`flowchart-layout/self-loop-label-past-the-top`, `flowchart-layout/self-loop-label-past-the-left`, `flowchart-subgraph/cluster-edge-label-past-the-left`): a self-loop's label, or the label of an edge between a subgraph and its own member, could reach past the diagram's left or top edge and be cut off.

The streaming check with the fast path off found a second, fixed in both languages with the fixture `state-stream/direction-across-lines`: while a state diagram's text ended in `direction L` or `accTitle`, the parser called a state named `direction` or `accTitle` complete, so a streaming view drew it and then lost it when the next text made the line a direction or a title. The state parser now holds such a line, as the ER and requirement parsers already did.

Open: with 300 sources a family and `MERFOLK_INVARIANT_OFFSET=11`, sequence source #241 fails "geometry is finite and on the canvas": a long message label from the third participant back to the first (inside an `opt` and a `rect`, the participants in a `box`, `autonumber` on) reaches past the canvas's right edge (`message:3` ends at 839.3 on a 794.2-wide canvas). Not yet triaged against Mermaid's own sizing; the nightly run will hit such sources.

## Markdown splitter properties

The corpus's `markdown` stage pins `MermaidMarkdown.split` on hand-written messages and checks the streaming promises on every prefix of each (docs/design/2026-11-30-markdown-fences.md). Three bugs got past it, each found by a throwaway fuzz against commonmark.js and fixed on 2026-12-01: a setext heading left its paragraph open, so an item numbered 10 or an empty item under it, and the fence in it, were read as text; the text after a diagram in a list ran on over the items after it; and a lone `\r` before a blank line made two body lines one. `MarkdownSplitPropertyTest.kt` and `MarkdownSplitPropertyTests.swift` keep that fuzz without commonmark.js (which `tools/oracle` does not pin): a seeded generator (`MarkdownMessages`, ported line by line, drawing from Kotlin's `Random` in both) writes messages whose reading is plain enough that it knows what CommonMark finds in them (a blank line after every paragraph, quote and list, so no line is lazy), from paragraphs, setext and ATX headings with the next block straight under them, mermaid fences of every kind (backticks and tildes, indented, `Mermaid`, more words, left open at the end of the message, of a list item or of a quote), other fences and indented code around mermaid fences, lists (bullets and ordered from 1, 2 or 10, empty items, a tab after the marker, nested lists) holding fences, text and quotes, and quotes holding paragraphs and fences, every line ended by LF, CRLF or a lone `\r`. For each message:

1. both splits keep the parts' rules, and every prefix the streaming promises, as the conformance runner checks them (`MarkdownStage.checkParts` and `checkPrefixes`);
2. the complete split finds exactly the generator's diagrams, each source's lines the body's lines, all complete, and the streaming split as many;
3. a part starts at each line that leaves a list item that held a diagram (not one in a quote in the item).

`bothLanguagesSplitTheMessagesAlike` pins the first 300 messages (their UTF-16 length and an FNV-1a hash) and both splits of each as the corpus writes them, the same numbers in Kotlin and Swift, so the two languages agree on every generated message on every change; the differential (`tools/xfuzz`) generates diagrams only and cannot take a message. With the setext fix (`b6dc9bc82`), the list-item fix (`0b5d48828`) and the lone `\r` fix (`d8e02d66f`) reverted, 62 of the 300 messages fail in each language: one diagram lost under a setext heading (message #156), 52 messages with no part at a line that leaves a list item, and 9 whose source lines no longer map onto the message's; with the lone `\r` fix alone reverted, those 9.

Run it with `cd kotlin && ./gradlew :merfolk-core:test --tests 'com.makeramen.merfolk.core.MarkdownSplitPropertyTest'` or `swift test --filter MarkdownSplitPropertyTests`; `MERFOLK_MARKDOWN_MESSAGES=20000` checks more messages and `MERFOLK_MARKDOWN_OFFSET=17` moves the seed (the nightly run sets the run number). A failure prints the message's number and the message as a JSON string, ready for a `conformance/fixtures/markdown/` fixture. A change to the generator or to what the splitter writes changes the pin: the Kotlin failure prints the new numbers, for both files.

## Reviewing behaviour changes (fixture-diff)

**What it guards.** The conformance corpus (`conformance/fixtures/`) pins what both languages draw, and its regenerators rewrite the expected files when behaviour changes on purpose. A refactor that moves three flowchart nodes shows up as hundreds of lines of `scene.json`, which nobody can review by reading. `tools/fixture-diff` turns that diff into pictures: every fixture whose files changed, its `scene.json`, `layout.json` and `adapt.json` drawn before and after, and what changed element by element ("node:B moved by (0, 12)", "edge:A->B#0 rerouted", "palette: dark radar.axisColor #333333ff → #ccccccff"). It does not pass or fail anything: it makes an intended change easy to confirm and an unintended one hard to miss.

**How the pictures are made.** A small SVG writer (`tools/fixture-diff/scene-svg.mjs`, no dependencies) draws the scene ops following the Canvas and CoreGraphics renderers op for op, by hand rather than by calling them (see "What it does not show"): fill before stroke, alpha-0 and missing paints skipped, dashes, Sankey gradient strokes, rounded rects, ellipses, the light or dark palette, and text line by line at the measured baselines with spans, right-to-left lines, hyphens and turned labels. Markers, shadows and sticky bands are ordinary ops in the scene, so they are drawn too (the sticky header and column also get a dotted outline). The fixtures were measured with the test measurer (0.6 em a character), not a real font, so each text line is stretched or squeezed to its measured width: the boxes are exact, the glyph shapes are the browser's. A `layout.json` is drawn as a schematic (node boxes, cluster boxes, edge routes, label patches, ids). It never uses the platform renderers. The writer lists the scene format it knows (`SCENE_FORMAT` in `scene-svg.mjs`: op kinds, path commands and every field of ops, strokes, gradients, colours, text lines, spans and rotations); anything outside it is never dropped quietly: the picture gets a magenta dashed frame naming what was left out, and the change table and the pull request summary say "not drawn by fixture-diff: …".

**What it does not show.** fixture-diff sees only the conformance files, so a change to the platform renderers alone (`kotlin/merfolk-android` `SceneRenderer.kt`, `swift/Sources/MerfolkUIKit`) never changes a fixture and never appears in the report: the golden images (above) catch those, and their differences are uploaded as images. Its pictures come from its own SVG writer and the test measurer, not from Canvas or CoreGraphics, and nothing compares the writer with the real renderers pixel by pixel; what keeps it in step with the scene format is the allow-list test below, which fails the moment a fixture uses an op, command or field the writer does not know. For flowcharts, `adapt.json` holds only the layout, so phone-width flowchart cases are drawn as layout schematics, not scenes.

### Running it locally

```sh
# Every fixture changed between the merge-base with main and the working tree (untracked files included):
node tools/fixture-diff/fixture-diff.mjs --open

# Between two revisions:
node tools/fixture-diff/fixture-diff.mjs --base main --head my-branch --open
```

The report is one self-contained HTML file (default `build/fixture-diff/fixture-diff.html`, ignored by git), grouped by family. Open a fixture to see its pictures. Each picture has three views. **Side by side** marks the changed elements: red for removed, green for added, amber for moved, resized or redrawn. **Pixel overlay** draws both pictures in one frame: red is only in the old picture, green only in the new one, amber is in both but different. It counts pixels that differ visibly apart from those that differ only slightly (a colour nudged by a step), and draws the slight ones amber too, so "0 visibly, 12,340 slightly" still shows where the change is. **Onion skin** puts the new picture over the old one with a slider. The scheme menu switches every picture between light, dark and both; a picture whose palette changed only in the scheme not chosen (a dark-only token, say) is drawn in both, with a line saying so. In `adapt.json` the cases are paired by viewport (width class, minimum text size, streaming, policy and prior), not by position, so adding one case to `viewports.json` shows that case as added and leaves the others alone. Below the pictures are the source and each changed file's diff, collapsed. `--summary FILE` writes the Markdown list the CI comment uses; `--json FILE` writes the list as JSON; `--max-pictures N` (default 5000, far above the corpus's roughly 400 drawable fixtures) and `--max-diff-lines N` (default 800) bound the page; when the picture limit leaves fixtures out, the report header and the summary say how many. All the changes since the corpus began (6,100 fixtures) make a 34 MB page in 5 seconds. `--help` lists everything.

The usual loop after a change to the core: run both regenerators, run fixture-diff, look at every family it lists, and commit the regenerated files only when each picture shows what you meant to change.

### The scene viewer

```sh
# Fixtures as they are now: one fixture, a family, or any directory of fixtures, in light and dark.
node tools/fixture-diff/fixture-diff.mjs view flowchart-layout/chain-long --open
node tools/fixture-diff/fixture-diff.mjs view sequence-scene --open

# Any Mermaid source, drawn by the Kotlin core as the conformance runner draws a fixture
# (lenient model, test measurer, neo-lite), unbounded or at a phone width:
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --open
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --width 320 --open
echo 'pie title Pets
  "Dogs" : 3
  "Cats" : 2' | node tools/fixture-diff/fixture-diff.mjs view --source - --open

# One picture as a standalone SVG:
node tools/fixture-diff/fixture-diff.mjs svg conformance/fixtures/radar-phone-fit/fit-chart/adapt.json --case 2 --dark > radar.svg
```

The viewer lists each fixture's elements (hover a row to find the element in the picture; hovering the picture names the element under the pointer) and the source's diagnostics. `--source` runs `./gradlew :merfolk-core:sceneDump` (a test-source entry point, `SceneDump.kt`, never published), so its first run pays for a Gradle start. With `--width` the source is planned for a viewport of that width as `adapt.json` does, adaptive unless `--policy asAuthored` or `--policy transcript` says otherwise; `--now MS` sets a Gantt chart's clock.

### On pull requests

CI's `fixture-diff` job (`.github/workflows/ci.yml`) runs on every pull request, after the stage map. When the stage map's `fixture_diff` flag is set (the pull request touches `conformance/fixtures/` or `tools/fixture-diff/`, or it is a full run), the job runs the tool's tests, builds the report for the pull request's merge commit against the base branch's tip (named after the pull request's head commit, with `--head-label`), and uploads `fixture-diff.html`, `summary.md` and `fixtures.json` as the **fixture-diff-report** artifact, kept 30 days. The run summary lists the changed fixtures. One comment on the pull request does the same, with the families, each fixture and a link to the run, and each push edits it, including a push that takes the last fixture change out, which turns it into "no expected output changed" (the job runs whatever the stage map says for this reason: a skipped job would leave the comment saying fixtures changed). No comment is posted while no fixture has ever changed, and none on a pull request from a fork, whose token cannot comment. To review, download the artifact from the run, unzip it and open `fixture-diff.html`.

### Updating expectations

There are none: fixture-diff only shows what the regenerators wrote (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`). Its own tests (`node --test tools/fixture-diff/test/fixture-diff.test.mjs`, about a second) check the SVG writer on every op kind, draw every scene, layout and adapt file in the corpus in both schemes, check that every op kind, path command and field in the corpus is in `SCENE_FORMAT`, pair adapt cases across inserted, removed and reordered viewports, and build a report in a scratch git repository. When `scene.json` gains an op, command or field, the corpus test fails (and the pull request job runs it, since fixtures changed): teach `scene-svg.mjs` to draw it, add it to `SCENE_FORMAT`, and add it to the first test's sample scene, which must use every listed entry.

### CI cost

About 30 seconds of Ubuntu time on a pull request that changes the corpus or the tool, and about 10 (a checkout and a one-second summary) on any other pull request: Node is on the runner image, and there is no Gradle, Android SDK or Xcode. It never runs on pushes to main and never on macOS.

## Performance, size, coverage and mutation gates

Four checks that the conformance corpus cannot make: that a change did not make merfolk slower or bigger, which code no test reaches, and whether the tests that do reach it would notice a bug there.

| Gate | Guards | Runs | Fails when | Baseline |
|---|---|---|---|---|
| Performance | algorithmic work, budget coverage and wall time of parse, scene and phone-fit scene | every change (Linux, both languages) | work units, checks or measured text differ at all; a stage's time per unit over 50 times the corpus's, or 10 ms without a check, on an input not listed as known; a family's wall time over 3x, or everything over 2x | `tools/perf/` |
| Size | the published jar and AARs; how much an iOS app grows | Android every change (Linux); iOS nightly (macOS) | an artifact grows more than 5% | `tools/size/` |
| Coverage | which families and files the tests reach | nightly and on demand (report only) | never; read the table | none |
| Mutation | whether the tests notice small bugs in a family | monthly and on demand | never; read the score and the survivors | none |

### Performance gate

Its inputs are the bundle `tools/perf/budget/inputs.py --gate` writes (the gate runs it with `python3`, or reads the file `MERFOLK_PERF_BUNDLE` names): every `source.mmd` under `conformance/fixtures/` (6,181 on 2026-12-01: the Mermaid oracle corpora, merfolk's own fixtures and the fuzz regressions), the hostile set (152: the worst-case tests' inputs, `validate`'s many-diagnostics sources and shapes at the documented limits, as `hostile/<name>`), the render-limits audit's 40 inputs (`audit/*`, `tools/perf/budget/uncharged/`), and three kinds of work that is not a render (`lexer/*`, `validate/*`, `markdown/*`, [above](#worst-case-inputs)); plus 14 generated inputs a few times larger than the corpus's (`scale/*`: flowchart, sequence, class, state, ER, Gantt and mindmap at 40 and 160 elements) and 41 of the audit's inputs, some smaller (`regression/*`). The gate measures:

- **Work units**: what a `Control` at the views' budget is charged for the lenient parse, the as-authored scene and the adaptive scene at 390 points (the units in `Control.kt`: tokens, statements, measure requests and their text, layout passes, crossing counts, elements), and beside them each stage's checks (the `Control`'s, where a view reads its deadline), measure requests and UTF-16 units of measured text. They are deterministic and the same in Kotlin and Swift, so the check is exact and noise-free. The baseline, `tools/perf/work-units.tsv`, is one file for both languages, one line per render input (6,428 on 2026-12-01; the checks, requests and measured text as `parse/scene/adaptive`): any difference fails, the way the API dumps do, and the failure lists the inputs that moved (`input before -> after`). Growth over 10% for a family or 50% for one input is named a regression in the message. Because both languages compare with the same file, a change to one language's work fails the other's gate until it does the same work: this is also a Kotlin-versus-Swift check, on every input. `RenderPipelineTest` (Android) and `RenderPipelineTests` (iOS) read the same file for the budget's headroom: the largest legitimate render (a parse and its larger scene, over the corpus less its fuzz regressions and the scale inputs) must use at most a twentieth of the views' budget; on 2026-12-01, `gantt-dates/excludes-many-long-tasks` uses 311,783 units of 50,000,000 (since Pele's units were weighed by cost; before, `flowchart/platform-knsv-4442-005`, 575,187).
- **Budget coverage** (`Coverage.kt`, `Coverage.swift`; [the render-limits design](design/2026-12-01-render-limits.md), test plan item 1): whether the units track time. Each stage's thread CPU time (the fastest of up to five runs, after an untimed pass) and its longest stretch of CPU time between two checks, or between its start or end and its nearest check (the shorter of two instrumented runs). A stage of at least 1 ms must spend at most **K = 50** times the corpus's median time per unit (the median over the conformance corpus's stages, less the fuzz regressions, of at least 0.1 ms), and no render stage may go **G = 10 ms** without a check. The absolute times are on the reference machine: divided by the calibration workload's CPU time on the runner and multiplied by its time on an M5 Pro, so the runner's speed and load cancel out; K is a ratio of two times taken on the same machine. Why these numbers, from the data of 2026-12-01 (both languages, every input, several runs each): the stages that charge their work spend at most 15 to 27 times the corpus's median a unit, and those that do not at least 60 (a kanban ticket's parse, near 1 ms) and mostly hundreds to thousands, so K = 50 sits in the gap, about twice the highest charged stage (20, the design's first guess, is within noise of charged Swift stages); the stretches without a check run from 2 to 20 ms in Swift on hostile inputs at the limits with no gap between them, so G = 10 ms (about 0.25 s on an A53-class phone, 40 ms on an iPhone 8); the longest stretch of an input not listed below is 5.5 ms (Kotlin) and 7 ms (Swift). A failure names the input, the stage and its numbers. Inputs whose work is known not to be charged or checked yet are listed in `tools/perf/coverage-exceptions.tsv`, each with its worst stage in both languages and why: every input over two thirds of K or G in four runs of each language on 2026-12-01, 90 of them (single statements of thousands of UTF-16 units charged a few units, config lists read as one statement, batches of measure requests and spoken labels without a check, ids × items charged in one step, a few of Swift's string loops); the gate prints their stages and does not fail on them. Each run writes every stage's numbers to `coverage-<language>.tsv` where `MERFOLK_PERF_OUT` points (uploaded by CI).
- **Wall time**: the fastest of 5 rounds (after 5 warm-up rounds) of parse + scene + adaptive scene per input, summed per family, against `tools/perf/time-kotlin.tsv` and `time-swift.tsv`. CI machines differ from the machine that made the baseline and are noisy, so each round also times a fixed calibration workload (string building, hashing, sorting, double maths) and the baseline is scaled by the ratio. It fails only when a family takes more than 3x its scaled baseline (and at least 2 ms more), or all inputs more than 2x; over 1.5x it prints a note. On a loaded M5 Pro run-to-run noise was up to 1.4x.

Run it:

```sh
cd kotlin && ./gradlew :merfolk-core:perfGate               # Kotlin
swift run -c release MerfolkBench gate tools/perf          # Swift, from the repo root
# Swift on Linux, as CI runs it:
docker run --rm -v "$PWD":/src:ro swift:6.3.3-noble bash -c \
  'cd /src && swift build -c release --product MerfolkBench --scratch-path /tmp/b && /tmp/b/release/MerfolkBench gate tools/perf'
```

Update the baselines when a change to the work or the speed is intended, and commit `tools/perf/` with the change, so the diff shows which inputs moved:

```sh
cd kotlin && ./gradlew :merfolk-core:perfGate -Pperf.update
swift run -c release MerfolkBench gate tools/perf update
```

Either command rewrites `work-units.tsv` (the other language must then agree with it) and its own `time-*.tsv`; the coverage check has no baseline, only K, G and `coverage-exceptions.tsv`. The wall-time baselines were taken on a developer Mac; each CI run uploads what it measured (artifacts `perf-kotlin` and `perf-swift`, also written wherever `MERFOLK_PERF_OUT` points), so a baseline can be taken from a CI machine instead by copying its `time-*.tsv` into `tools/perf/`.

CI cost: see [Where they run](#where-they-run). The Swift gate builds and runs on Linux (the `swift:6.3.3-noble` container) as well as on macOS: work units are the same on both, and on 2026-11-27 Linux wall time was within 1.1x of the Mac baseline once calibrated.

### Size gate

- **Android** (`tools/size/android-size.py`): the `merfolk-core` jar and the `merfolk-android` and `merfolk-compose` release AARs as built for publishing, each as a file and as the uncompressed bytes of its classes (what R8 starts from in an app), against `tools/size/android.tsv`.
- **iOS** (`tools/size/ios-size.sh`): how much an app's executable grows with each module, in a Release build for iOS devices (arm64). Four small probe programs in `tools/size/probe/` are linked the way Xcode links an app's Release build (optimised, whole module, dead code stripped, local symbols stripped) against the package's Release objects: one that uses only UIKit and SwiftUI, one that parses with `MerfolkCore`, one that shows a `MermaidUIView`, one that shows a SwiftUI `MermaidView`. Each size is the probe's stripped executable minus the first's, against `tools/size/ios.tsv`.

Either fails when a size is more than 5% over its baseline, and reports one more than 5% under it so the baseline can be lowered. The sizes depend on the compiler, so each baseline records it (Kotlin and the Android Gradle plugin; the Xcode); with another compiler the margin is 15% and the run warns.

On 2026-11-27 (the jar and AARs since they carry the licences and notices, about 13 KB each; the iOS sizes measured again at 22:00 were 0.3% larger, within the margin):

| Artifact | Bytes |
|---|---|
| `merfolk-core` jar | 2,846,224 (6,036,689 of classes; the parser, lexer and layout fixes of 2026-11-30 and 12-01, 56,943 bytes of classes, within the 5% margin, recorded 2026-12-01T02:49; before: 2,810,926 and 5,979,746, the Markdown fence splitter, list defaults' text estimate and summary mode, and host styling (`ContrastFloor` 17 KB with its colour cache and backdrops, `ThemeTokens` 10 KB, `SourceFilter` 11 KB, `MermaidSourceStyles`, `MermaidContrast`, the new tokens) 2026-11-30T08:40, 104,825 bytes of classes in all, within the 5% margin; before: the label cap, the diagram types, roles and summaries added 2026-11-28, the family registry and the per-family folders 2026-11-28T16:40 (2,630,343); the view API's values up to the full-screen viewers 2026-11-30T05:58 (2,757,158); `MermaidPan` and `MermaidZoom.pan` 2026-11-30T06:19, 4,403 bytes of classes; the file includes the licences and notices) |
| `merfolk-android` AAR | 306,626 (678,124 of classes; 2026-12-01T02:49, 24,209 bytes of classes, within the 5% margin: the viewer's layout as authored as one value (`AuthoredLayout`, its four states, its companion and `DefaultImpls`) 12,515 and `MermaidViewerView` 1,000, a waiting restore and zoom as one value (`MermaidView.Deferred` and its companion) 5,228, a tap waiting out the double tap and a touch left to the platform as gesture states 3,839, `MermaidView` 1,627; before: 295,340 and 653,915, `MermaidPrefetch` 15,365 bytes of classes and the source policy in the render keys 2,427, 2026-11-30T08:06; host styling's views 2026-11-30T08:40: `SystemContrast` 6,212 (the two contrast settings and their listeners), the contrast floor's per-scene cache and draw paths in `SceneRenderer` 8,585, the debug token warning 3,550, `isHighContrast`, `MermaidFont.of`, `high` on draw and bitmap and Bold Text in the measurer 4,656; before: 278,948, and the views' render loop, prepared scenes and caches added 2026-11-27T22:30, the public API work (configuration, options, viewport, rendering without a view) 2026-11-28, the async render without a view (`MermaidHeadless.kt`, `MermaidDiagram.render` and `bitmap`; 49,722 bytes of classes) 2026-11-28T16:40 (270,282); the view API's gestures and presses, then the full-screen viewer (`MermaidViewerView`, `MermaidViewerDialog`, `ViewerChrome`: 53 KB of classes) 2026-11-30T05:58 (278,787); the two-finger pan 2026-11-30T06:19, 388 bytes of classes) |
| `merfolk-compose` AAR | 162,217 (414,270 of classes; 2026-12-01T02:49, 27,378 bytes of classes: new content under a finger ends the touch, 13,212 (`loseTouchOnNewContent`'s pointer input, its suspend lambda 7,747 and the lambda that holds it 2,723; the modifier, the zoom read and `PressState.ended` 2,742); a streamed diagram keeps a tap or a long press, 6,025 (density, tolerance and the view read through `rememberUpdatedState` at each use, and the content checks in the tap and long-press detectors); one rule for new content, 5,072 (`ContentKey`, `Source` and `Given` 5,565, less what the viewport state no longer keeps); a waiting restore and zoom as one value, 1,042 (`Deferred` and its companion 4,578 for `Pending`'s three classes, 3,717); the viewer's layout as authored 1,034; a restore or zoom with new content, with no `Mermaid()` and while there is no size 1,179; a diagram kept behind an error -186. Most of it is the constant pools, debug tables and coroutine and Kotlin metadata of the suspend lambdas and small classes, which R8 shrinks in an app; before: 152,886 and 386,892, list defaults' summary mode 3,382 bytes of classes, 2026-11-30T08:06; host styling 2026-11-30T08:40: `MermaidLocals.kt` 16,218 (`LocalMermaidStyle`, `LocalMermaidDarkTheme`, `rememberMermaidFont`, the contrast setting's watch), the token warning's effect 3,806 and high contrast in the draw block 2,258; before: 143,691 and 361,282; 90,750 and 213,573 on 2026-11-27; the gesture value, the presses and `Mermaid(state)`, then `MermaidViewer` (59 KB of classes, most of it `Column`, `Row` and `Box` inlined by the Compose compiler) 2026-11-30T05:58 (133,029); the two-finger pan and `Mermaid()`'s own tap detector, which drops a press past the touch slop, 2026-11-30T06:19: 27,638 bytes of classes, under 1 KB of them the two-finger pan and the rest the detector, whose three suspend lambdas and two suspend functions are 1.7 KB of bytecode and 25 KB of constant pools, debug tables and coroutine and Kotlin metadata, most of which R8 drops in an app) |
| iOS app growth with `MerfolkCore` (Xcode 27.2) | 5,263,560 (5,030,824 on 2026-11-27, 4,838,712 before the robustness, render loop and API work of 2026-11-27 and 28; 5,260,232 with the view API's work up to the taps and long presses, 2026-11-30T05:34; the viewers' strings 952 bytes, 2026-11-30T06:16, and `MermaidPan` 2,376, 2026-11-30T06:44) |
| with `MerfolkUIKit` (and the core) | 5,815,216 (5,532,800 on 2026-11-27, 5,230,936 before; 5,764,312 on 2026-11-30T05:34; `MermaidViewerController` and the bar's chrome 47,584 bytes, 2026-11-30T06:16; the two-finger pan nothing measurable) |
| with `MerfolkSwiftUI` (and both) | 5,955,800 (5,625,328 on 2026-11-27, 5,323,672 before; 5,857,952 on 2026-11-30T05:34; SwiftUI's `MermaidViewer` 46,936 bytes, 2026-11-30T06:16) |

Run and update:

```sh
tools/size/android-size.py --check     # builds the jar and AARs first; --no-build uses what is built
tools/size/android-size.py --update
tools/size/ios-size.sh --check         # builds the package for iOS devices first; --products DIR uses a build
tools/size/ios-size.sh --update
```

`xcodebuild build` of the package's scheme instruments it for code coverage unless told not to (about 1.9 MB more in `MerfolkCore.o`), which no app's own build does: the script and CI build with `CLANG_COVERAGE_MAPPING=NO`, and the script refuses objects with coverage counters in them.

CI cost: see [Where they run](#where-they-run). The Android check builds the jar and AARs (a minute or two on Linux, per change); the iOS check makes its own Release build for devices (about 1.5 minutes on an M5 Pro, nightly).

### Code coverage

- **Kotlin**: Kover (0.9.11) instruments `merfolk-core`'s tests and the Android modules' unit tests. `cd kotlin && ./gradlew koverXmlReport koverHtmlReport` writes the merged reports to `kotlin/build/reports/kover/` (`report.xml`, `html/`), reusing tests that already ran. The bench and fuzz source sets are left out. Android coverage here is the JVM unit tests' only: the instrumented tests on a device are not measured, so `merfolk-android` showed 33% and `merfolk-compose` 0% in the table below, taken before the golden-image tests (JVM unit tests on Robolectric) joined them.
- **Swift**: `tools/coverage/swift-coverage.sh [--run] [--xcresult <bundle>] <out dir>` reads `swift test --enable-code-coverage` (MerfolkCore on macOS; `--run` runs it) and, given the result bundle of an iOS Simulator run with `-enableCodeCoverage YES`, the view layers' coverage (they compile empty on macOS). It writes llvm-cov's export and HTML report, xccov's report and the table.
- **The table**: `tools/coverage/coverage-table.py --kotlin <report.xml> --swift <export.json> --xccov <report.json>` prints line coverage per diagram family and layer, for either language or both, then the least-covered files. A file belongs to a family by its name (`FlowParser`, `SequenceLayout`); files no family claims are "shared" (the planner, the scene builder, the theme, Markdown labels, link sanitising, text measurement).

The nightly run writes the table into the run summary and uploads the reports (`coverage-kotlin`, `coverage-swift`). Nothing fails on a number: the table is for finding whole features no test diagram reaches.

Line coverage on 2026-11-27, after the fixtures below:

| Family or layer | Kotlin lines | Kotlin covered | Swift lines | Swift covered |
|---|---|---|---|---|
| architecture | 1722 | 93.0% | 2498 | 93.4% |
| block | 1984 | 92.3% | 2851 | 92.7% |
| c4 | 2083 | 91.9% | 2913 | 92.3% |
| class | 2361 | 92.8% | 3329 | 94.5% |
| er | 1715 | 94.8% | 2501 | 96.7% |
| flowchart | 5418 | 93.5% | 8207 | 93.6% |
| gantt | 2855 | 92.4% | 4451 | 93.9% |
| gitgraph | 1385 | 92.6% | 2146 | 93.8% |
| journey | 740 | 94.6% | 1155 | 96.0% |
| kanban | 620 | 89.4% | 898 | 92.0% |
| mindmap | 901 | 92.7% | 1332 | 94.5% |
| packet | 616 | 89.4% | 937 | 91.7% |
| pie | 997 | 93.4% | 1551 | 94.3% |
| quadrant | 900 | 89.7% | 1500 | 92.1% |
| radar | 1056 | 89.0% | 1583 | 91.1% |
| requirement | 1100 | 91.8% | 1648 | 95.3% |
| sankey | 999 | 91.3% | 1448 | 93.8% |
| sequence | 3071 | 90.6% | 4339 | 92.0% |
| state | 2107 | 92.0% | 3015 | 93.9% |
| timeline | 765 | 93.7% | 1149 | 96.1% |
| xychart | 1402 | 92.7% | 2049 | 94.9% |
| android | 1645 | 32.8% | - | - |
| compose | 352 | 0.0% | - | - |
| pele layout | 3141 | 99.4% | 5783 | 99.3% |
| shared | 5928 | 93.5% | 8676 | 92.4% |
| swiftui | - | - | 308 | 76.0% |
| uikit | - | - | 2480 | 88.1% |
| **all** | 45863 | **90.1%** | 68747 | **93.7%** |

Least-covered Kotlin files (at least 50 lines), by uncovered lines:

| File | Lines | Covered | Uncovered |
|---|---|---|---|
| MermaidView.kt | 573 | 0.7% | 569 |
| Mermaid.kt | 246 | 0.0% | 246 |
| SceneRenderer.kt | 239 | 1.3% | 236 |
| StaticLayoutTextMeasurer.kt | 229 | 0.0% | 229 |
| MarkedInline.kt | 612 | 76.0% | 147 |
| FlowConfig.kt | 1016 | 85.8% | 144 |
| MermaidViewportState.kt | 106 | 0.0% | 106 |
| SequenceModel.kt | 247 | 68.8% | 77 |
| FlowchartModel.kt | 332 | 76.8% | 77 |
| RadarParser.kt | 555 | 87.2% | 71 |
| ClassScene.kt | 1023 | 93.6% | 65 |
| ElementStyles.kt | 482 | 87.1% | 62 |
| XyChartModel.kt | 138 | 57.2% | 59 |
| GanttAxis.kt | 194 | 71.6% | 55 |
| GanttDates.kt | 739 | 93.1% | 51 |

Least-covered Swift files (at least 50 lines), by uncovered lines:

| File | Lines | Covered | Uncovered |
|---|---|---|---|
| MarkedInline.swift | 1154 | 75.5% | 283 |
| FlowConfig.swift | 1779 | 87.6% | 221 |
| ElementStyles.swift | 808 | 85.3% | 119 |
| RadarParser.swift | 876 | 89.3% | 94 |
| ClassScene.swift | 1534 | 93.9% | 94 |
| MermaidUIView.swift | 622 | 85.2% | 92 |
| FlowchartModel.swift | 269 | 68.0% | 86 |
| GanttDates.swift | 1252 | 93.2% | 85 |
| BlockParser.swift | 800 | 89.8% | 82 |
| FlowParser.swift | 2299 | 96.6% | 79 |
| SceneRenderer.swift | 334 | 76.6% | 78 |
| ArchitectureScene.swift | 989 | 92.1% | 78 |
| MerfolkSwiftUI.swift | 308 | 76.0% | 74 |
| SequenceScene.swift | 774 | 90.4% | 74 |
| DiagramViewport.swift | 425 | 83.5% | 70 |

The Android modules' numbers are their JVM unit tests' only, from before the golden-image tests were merged (`compose` had no JVM unit tests then); the view goldens are JVM unit tests, so the next nightly table counts them. The instrumented tests are never measured. The model files (`SequenceModel`, `FlowchartModel`, `XyChartModel`) are mostly `equals`, `hashCode` and `toString`.

The gaps closed here, each with conformance fixtures checked against Mermaid 12.2.0 by the oracle wherever Mermaid's database holds the answer (both languages agree on every one):

| Gap | Fixtures |
|---|---|
| Markdown labels: marked's inline HTML (comments, closing tags, attributes, processing instructions, CDATA, declarations) and links (titles, escapes, nested parentheses, unclosed links, emphasis a link cuts); the least-covered file in both languages | `flowchart-style/markdown-marked-html` (verdict only: Mermaid's DOMPurify changes HTML labels, which merfolk keeps), `flowchart-style/markdown-marked-links` |
| Link sanitising (`@braintree/sanitize-url`): character references, `&newline;` and `&tab;`, backslash and percent-encoded white space, percent-encoded schemes, broken UTF-8, `data:` and `vbscript:` | `flowchart-style/click-url-sanitize`, `class-diagram/link-entities`, `gantt-parse/click-entities`, `state-parse/click-entities`, `kanban-parse/link-entities` |
| Sequence box colours (`CSS.supports`): `rgb()`, `rgba()`, `hsl()`, `hsla()` in comma and space syntax, exponents, angles, `none`, slash alpha, malformed calls | `sequence-parse/box-colour-functions` |
| Gantt date formats: one-digit day and month, weekday names, bracketed literals, ISO week, the 1-to-24 hour, am/pm, short names, milliseconds, durations in other number forms | `gantt-dates/format-short-tokens`, `format-weekday-name`, `format-advanced-tokens`, `format-fraction-of-second`, `duration-number-forms` |
| Pie theme sizes and percentages (from the mutation run below) | `pie-scene/theme-variable-edges`, `pie-scene/theme-variable-malformed`, `pie-parse/reject-number-forms`, `pie-parse/values-and-comments`, `pie-parse/html-attribute-quotes`, `pie-parse/accessibility-block` |
| The config readers (`FlowConfig`, both languages' second least-covered file): every JSON string escape, exponents, negative zero and null in an init directive; each way a directive's JSON is broken; js-yaml's double-quoted escapes, quoting, comments, nulls and number forms in frontmatter (checked against Mermaid's resolved `getConfig()`); Swift's `FlowConfig.swift` went from 82.6% to 87.6% | `flowchart-style/config-json-escapes`, `config-json-bad`, `frontmatter-yaml-scalars` |
| Pie scenes past Mermaid's view box, gantt settings no fixture set (from the mutation runs below) | `pie-scene/outer-stroke-past-view-box`, `slice-stroke-past-view-box`, `labels-past-view-box`, `gantt-scene/config-every-setting` |

The link fixtures found a bug in both languages, fixed in both: Mermaid runs `encodeEntities` over the whole source before any parser, so sanitize-url never sees a `#name;` character reference (it sees a placeholder), while merfolk decoded them. `&#106;avascript:x` stayed a harmless relative link in Mermaid and became `about:blank` in merfolk; `https://example.com/?q=a&#35;b` became `https://example.com/?q=a#b`, a different link. `LinkUrl.sanitize` now encodes first and turns the placeholders back after, as the oracle does; no existing fixture changed.

The config fixtures found a second, fixed in both languages: js-yaml's JSON schema reads `0x1F`, `0o17` and `0b11` (lower-case prefix, optional sign) as integers, so Mermaid spaces nodes 31 apart for frontmatter `nodeSpacing: 0x1F`, while merfolk read the value as text and drew its default. The frontmatter reader now reads them as numbers, written as JavaScript writes them (`31`). `.inf` and `.nan` stay text, as no setting merfolk reads takes a value that is not finite. No existing fixture changed.

### Mutation testing

PIT (1.30.2, with its JUnit 5 plugin) changes one thing at a time in a family's compiled classes (a `<` to `<=`, a `+` to `-`, a condition to `false`, a return value to a default) and runs the tests that cover that line. A mutant no test fails on "survived": either the tests miss that behaviour, or the change makes no observable difference (an equivalent mutant, common in bounding-box arithmetic). Each family's mutants run every unit test that covers them and only that family's own conformance fixtures (`merfolk.conformanceOnly`, below) and scene digests (`merfolk.families`, as a scoped CI run), not the whole corpus, so a small family takes minutes rather than hours.

```sh
cd kotlin && ./gradlew :merfolk-core:pitest -Ppit.family=pie     # any family name; reports in merfolk-core/build/reports/pitest/<family>/
python3 tools/mutation/pit-summary.py kotlin/merfolk-core/build/reports/pitest/pie/mutations.xml
```

The family table (class name prefixes and fixture folders) is `pitFamilies` in `kotlin/merfolk-core/build.gradle.kts`. Mutants that loop forever end in PIT's timeout (twice the normal time plus 4 seconds) and count as killed. Kotlin-generated null checks are not mutated (`avoidCallsTo`). Swift has no comparable tool; the Kotlin results stand for both, as the conformance corpus holds both languages to the same behaviour.

`.github/workflows/mutation.yml` runs it on the 1st of each month over a third of the families in turn (all 21 every three months), four at a time on Linux runners, and on demand for any families (`workflow_dispatch`, input `families`, or `all`). It writes the score and the methods with the most survivors to the run summary and uploads the HTML and XML reports. It never fails on a score. Cost: Linux minutes only; a small family takes 15 to 30 minutes on a hosted runner, a large one (flowchart, sequence, class) can take hours, within the job's 5-hour limit.

First runs, 2026-11-27, on an M5 Pro, before and after the fixtures they led to:

| Family | Mutants | Score before | Score after the new fixtures | Run time (8 threads) |
|---|---|---|---|---|
| pie | 1,320 | 59% (783 killed) | 65% (857) | 6 to 11 minutes |
| timeline | 808 | 74% (599) | 75% (606) | 3 to 5 minutes |
| gantt | 3,649 | 60% (2,199) | 62% (2,280) | 20 to 41 minutes |

"Killed" counts timeouts (a mutant that loops). The survivors fall into a few kinds:

- **Code no fixture reached**: the useful ones. Each became fixtures (table above): pie number forms Mermaid's `NUMBER_PIE` turns away, attribute quotes, a two-line `accDescr`, theme sizes, size estimates for every legend position, a scene past Mermaid's view box on every side; Gantt's JavaScript `Date` fallback forms and the five-year limit on drawn excluded days, every gantt setting and a directive's nulls; a timeline running down with words wider than its columns. `PieScene.kt` went from 64% to 70%.
- **Boundary and tie mutants** (`<` to `<=`, a `max` that equals its other argument): equivalent wherever the two sides cannot be equal, the most common survivor in the bounding box and column-width code (`PieScene.build`, `TimelineScene.layout`, `GanttLayout.pinned`).
- **Kotlin's compiled `when` over strings** (`GanttConfigSection.read`, 14 survivors): a hash switch followed by `equals`; replacing one `equals` with false leaves another branch that decides the same.
- **Model `equals`, `hashCode` and `toString`** (most of the "no coverage" ones: 36 in `PieModel`, 49 in `TimelineModel`, 63 in `GanttModel`): not behaviour a diagram shows.
- **The Gantt date reader** (`GanttDates.parseLoose`, `jsDateParse`, `parseEs5`, `matchAt`: about 140): a port of V8's `Date.parse` fallback and Moment-style format matching whose rarer branches (two-digit years in odd positions, time zone names, legacy separators) each need a date form of their own. Left for a later round: each needs Mermaid's verdict on a hand-made date, and the reader's main paths are already held by `gantt-dates` and the oracle corpus.

`.github/workflows/mutation.yml` and `./gradlew :merfolk-core:pitest -Ppit.family=<family>` give the current lists; `tools/mutation/pit-summary.py` prints the methods with the most survivors.

### Running only some conformance fixtures

Both runners take name prefixes, separated by commas or semicolons, and run only the fixtures whose names start with one of them. Mutation testing uses it; it is also a quicker loop while working on one family. It narrows whatever `MERFOLK_FAMILIES` selected (the two combine), and the `pendingIn` rule holds for every fixture that runs:

```sh
cd kotlin && ./gradlew :merfolk-core:test -Pconformance.only=pie-,mermaid-pie/
MERFOLK_CONFORMANCE_ONLY=pie-,mermaid-pie/ swift test --filter ConformanceTests
```

### Where they run

`.github/workflows/gates.yml`, a workflow of its own beside ci.yml (neither needs the other):

| Job | What | Runs | Cost |
|---|---|---|---|
| `kotlin` | Kotlin performance gate, Android size gate (builds the jar and AARs) | push to main and pull requests that change `kotlin/**`, `swift/Sources/**`, `swift/Bench/**`, `Package.swift`, `conformance/fixtures/mermaid-*/**` (the gate's inputs), `tools/perf/**`, `tools/size/**`, `tools/coverage/**` or the workflow; nightly; on demand | about 5 Linux minutes |
| `swift-perf` | Swift performance gate, `swift:6.3.3-noble` container | the same | about 4 Linux minutes (release build of MerfolkCore and the bench: 2.5 minutes on 4 cores here) |
| `coverage-kotlin` | Kover reports and table | nightly (07:41 UTC), on demand | about 8 Linux minutes (the whole Kotlin test suite again) |
| `apple` | Swift coverage (`swift test --enable-code-coverage`, the UIKit tests on a simulator), iOS size gate (its own Release build for devices) | nightly, on demand | about 10 to 15 macOS minutes (4.5 on an M5 Pro: tests with coverage 65 s, simulator tests 70 s, the device build and probes 90 s) |
| `mutation.yml` | PIT, a third of the families | the 1st of each month, on demand | a few hours of Linux minutes a month |

So a change costs about 9 Linux minutes and no macOS minutes, the two jobs side by side (about 5 minutes of wall time); a night about 17 Linux and 10 to 15 macOS minutes.

gates.yml keeps its own path filters rather than following the stage map (`tools/ci/stages.yml`), so it needs nothing from ci.yml; the map sends `tools/perf/**`, `tools/size/**`, `tools/coverage/**` and `tools/mutation/**` to no ci.yml job, so a change to them alone runs only the gates. The split matches the map's flags: `kotlin` covers what `core_kotlin` or `android` gates, `swift-perf` what `core_swift` gates. If the two workflows are ever merged, `tools/size/ios-size.sh --check --products <Release-iphoneos dir>` can also run after ci.yml's iOS job's release build, if that build is for `generic/platform=iOS` with `CLANG_COVERAGE_MAPPING=NO`, which makes the iOS size gate per change for about 10 seconds.
