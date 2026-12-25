# merfolk

Native [Mermaid](https://mermaid.js.org) diagrams for iOS and Android apps: no WebView, no JavaScript engine, no network. Made for diagrams that arrive inside scrolling, streaming content, such as an LLM chat reply, a note or a document: they draw as their text streams in, fit a phone's width, and scroll with the list around them.

merfolk is written twice, in Kotlin for Android and in Swift for iOS, and a shared test corpus keeps the two byte-for-byte identical. It reads 25 kinds of Mermaid diagram, ported from Mermaid 12.2.0's own grammars, and reads thousands of sources from Mermaid's repository exactly as Mermaid does. How it draws them is a separate question, answered feature by feature in [what merfolk supports](docs/features/README.md).

> **Status: 0.1.0, not yet released.** The first release is being prepared; until it is tagged, build from source (below). The API may still change before 1.0 (see "Stability").

<table>
<tr>
<td><picture><source media="(prefers-color-scheme: dark)" srcset="docs/images/android-flowchart-dark.png"><img src="docs/images/android-flowchart-light.png" width="200" alt="A flowchart with two subgraphs, drawn by merfolk's Compose view on Android"></picture></td>
<td><picture><source media="(prefers-color-scheme: dark)" srcset="docs/images/android-sequence-dark.png"><img src="docs/images/android-sequence-light.png" width="200" alt="A sequence diagram with notes, activations and an alt block, on Android"></picture></td>
<td><picture><source media="(prefers-color-scheme: dark)" srcset="docs/images/ios-xychart-dark.png"><img src="docs/images/ios-xychart-light.png" width="200" alt="An XY chart with bars and a trend line, drawn by merfolk's SwiftUI view on iOS"></picture></td>
<td><img src="docs/images/streaming-android.gif" width="200" alt="A flowchart drawn statement by statement as its text streams in"></td>
</tr>
<tr>
<td><picture><source media="(prefers-color-scheme: dark)" srcset="docs/images/android-gantt-dark.png"><img src="docs/images/android-gantt-light.png" width="200" alt="A Gantt chart with task names pinned on the left, on Android"></picture></td>
<td colspan="2"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/images/ios-quadrant-dark.png"><img src="docs/images/ios-quadrant-light.png" width="200" alt="A quadrant chart on iOS"></picture></td>
<td>Android (Compose) and iOS (SwiftUI) demo apps, in your theme's light or dark. The last one streams.</td>
</tr>
</table>

## Diagrams

merfolk draws every diagram type Mermaid 12.2.0 calls stable, and two types Mermaid still calls beta, radar and architecture.

**[What merfolk supports](docs/features/README.md)** lists every feature of every type, one row each, with what merfolk does with it and why: **Supported**, **Drawn differently**, **Data only**, **Ignored** or **Not supported**. Use it to check whether a diagram you write, or one a model writes, will look on a phone the way it looks in Mermaid. The features every type shares (frontmatter, directives, the settings, labels, links, the look, the limits) are on [one page of their own](docs/features/common.md).

The tables below have two columns of numbers, and they measure different things:

- **Reads the same as Mermaid 12.2.0** counts the sources harvested from Mermaid's own repository (its tests, docs and demos) that merfolk's strict parser reads as Mermaid does: it accepts the source exactly when Mermaid accepts it and, when both accept it, holds the same diagram as Mermaid's database (the same nodes, edges, labels, styles and links). It says almost nothing about drawing: positions, sizes, colours and whether something is drawn at all are never compared, beyond a few numbers for Gantt, event modeling, info, Sankey and treemap diagrams ([which](docs/features/README.md#what-reads-the-same-as-mermaid-means)), and a feature no harvested source uses is not counted. The link opens the corpus.
- **Features** counts the rows of the type's feature page by status. This is where drawing is covered. *Supported* counts the features that work as in Mermaid; *rejected by both* counts the rows about a source Mermaid rejects and merfolk rejects too (a `#` comment where a type has none, say), which are on the pages so that you can look the error up, not features that work. merfolk's drawing is checked against its own approved pictures (golden images), not against Mermaid's; the main differences, with Mermaid's picture and merfolk's side by side, are on [differences from Mermaid](docs/differences-from-mermaid.md).

<!-- families:begin -->
### Stable in Mermaid

Diagram types Mermaid 12.2.0 calls stable. Where Mermaid still takes an old `-beta` keyword too, merfolk reads both.

| Diagram | Starts with | Reads the same as Mermaid 12.2.0 (Kotlin / Swift) | Features: what merfolk does with each | Note |
|---|---|---|---|---|
| Flowchart | `flowchart`, `graph` | [1,558 of 1,558](conformance/fixtures/mermaid-flowchart/) | [161 supported, 18 rejected by both, 28 drawn differently, 7 data only, 16 ignored, 14 not supported](docs/features/flowchart.md) | Positions come from merfolk's own layered layout, not dagre or ELK. |
| Sequence | `sequenceDiagram` | [403 of 403](conformance/fixtures/mermaid-sequence/) | [116 supported, 13 rejected by both, 13 drawn differently, 2 data only, 13 ignored, 7 not supported](docs/features/sequence.md) | |
| State | `stateDiagram`, `stateDiagram-v2` | [306 of 306](conformance/fixtures/mermaid-state/) | [54 supported, 15 rejected by both, 26 drawn differently, 2 data only, 15 ignored, 6 not supported](docs/features/state.md) | Positions come from merfolk's own layered layout, not dagre or ELK. |
| Class | `classDiagram`, `classDiagram-v2` | [604 of 604](conformance/fixtures/mermaid-class/) | [59 supported, 19 rejected by both, 49 drawn differently, 7 data only, 14 ignored, 7 not supported](docs/features/class.md) | Positions come from merfolk's own layered layout, not dagre or ELK. |
| Entity relationship | `erDiagram` | [672 of 672](conformance/fixtures/mermaid-er/) | [101 supported, 17 rejected by both, 14 drawn differently, 13 ignored, 7 not supported](docs/features/er.md) | Positions come from merfolk's own layered layout, not dagre or ELK. |
| Pie | `pie` | [62 of 62](conformance/fixtures/mermaid-pie/) | [50 supported, 15 rejected by both, 11 drawn differently, 1 data only, 2 ignored, 3 not supported](docs/features/pie.md) | |
| Gantt | `gantt` | [129 of 129](conformance/fixtures/mermaid-gantt/) | [101 supported, 10 rejected by both, 22 drawn differently, 4 data only, 6 ignored, 3 not supported](docs/features/gantt.md) | |
| Mindmap | `mindmap` | [84 of 84](conformance/fixtures/mermaid-mindmap/) | [40 supported, 13 rejected by both, 13 drawn differently, 1 data only, 10 ignored, 3 not supported](docs/features/mindmap.md) | Positions come from merfolk's own tree layout, not Mermaid's force layout. |
| Timeline | `timeline` | [44 of 44](conformance/fixtures/mermaid-timeline/) | [52 supported, 6 rejected by both, 11 drawn differently, 15 ignored, 4 not supported](docs/features/timeline.md) | Positions come from Pele's timeline layout, not Mermaid's renderer. |
| Git graph | `gitGraph` | [268 of 268](conformance/fixtures/mermaid-gitgraph/) | [64 supported, 25 rejected by both, 14 drawn differently, 17 ignored, 6 not supported](docs/features/gitgraph.md) | Commits are spaced as Pele spaces them, not at Mermaid's fixed steps. |
| User journey | `journey` | [28 of 28](conformance/fixtures/mermaid-journey/) | [56 supported, 7 rejected by both, 11 drawn differently, 5 ignored, 3 not supported](docs/features/journey.md) | |
| Quadrant chart | `quadrantChart` | [50 of 50](conformance/fixtures/mermaid-quadrant/) | [58 supported, 11 rejected by both, 10 drawn differently, 22 ignored, 3 not supported](docs/features/quadrant.md) | |
| XY chart | `xychart`, `xychart-beta` | [120 of 120](conformance/fixtures/mermaid-xychart/) | [100 supported, 15 rejected by both, 13 drawn differently, 3 ignored, 3 not supported](docs/features/xychart.md) | |
| Sankey | `sankey`, `sankey-beta` | [35 of 35](conformance/fixtures/mermaid-sankey/) | [54 supported, 14 rejected by both, 15 drawn differently, 3 ignored, 6 not supported](docs/features/sankey.md) | |
| Block | `block`, `block-beta` | [118 of 118](conformance/fixtures/mermaid-block/) | [90 supported, 18 rejected by both, 18 drawn differently, 9 ignored, 6 not supported](docs/features/block.md) | |
| Packet | `packet`, `packet-beta` | [32 of 32](conformance/fixtures/mermaid-packet/) | [48 supported, 19 rejected by both, 9 drawn differently, 2 ignored, 4 not supported](docs/features/packet.md) | |
| Kanban | `kanban` | [46 of 46](conformance/fixtures/mermaid-kanban/) | [51 supported, 12 rejected by both, 13 drawn differently, 2 data only, 3 ignored, 2 not supported](docs/features/kanban.md) | |
| Requirement | `requirementDiagram` | [82 of 82](conformance/fixtures/mermaid-requirement/) | [63 supported, 20 rejected by both, 13 drawn differently, 7 ignored, 5 not supported](docs/features/requirement.md) | Positions come from merfolk's own layered layout, not dagre or ELK. |
| C4 | `C4Context`, `C4Container`, `C4Component`, `C4Dynamic`, `C4Deployment` | [196 of 196](conformance/fixtures/mermaid-c4/) | [96 supported, 24 rejected by both, 15 drawn differently, 7 ignored, 4 not supported](docs/features/c4.md) | |
| Info | `info` | [7 of 7](conformance/fixtures/mermaid-info/) | [15 supported, 5 rejected by both, 4 drawn differently, 2 ignored](docs/features/info.md) | |
| Ishikawa (fishbone) | `ishikawa`, `ishikawa-beta` | [16 of 16](conformance/fixtures/mermaid-ishikawa/) | [24 supported, 4 rejected by both, 7 drawn differently, 3 ignored, 4 not supported](docs/features/ishikawa.md) | Mermaid's page warns that the syntax may change in a later Mermaid release. |
| Event modeling | `eventmodeling` | [34 of 34](conformance/fixtures/mermaid-eventmodeling/) | [45 supported, 8 rejected by both, 13 drawn differently, 4 data only, 2 ignored, 3 not supported](docs/features/eventmodeling.md) | |
| Treemap | `treemap`, `treemap-beta` | [50 of 50](conformance/fixtures/mermaid-treemap/) | [53 supported, 13 rejected by both, 10 drawn differently, 5 ignored, 3 not supported](docs/features/treemap.md) | Mermaid's page warns that the syntax may change in a later Mermaid release. |

### Beta in Mermaid

Diagram types Mermaid 12.2.0 still calls beta: it takes them only under a keyword ending in `-beta`. merfolk follows Mermaid's beta grammar, which may change in a later Mermaid release.

| Diagram | Starts with | Reads the same as Mermaid 12.2.0 (Kotlin / Swift) | Features: what merfolk does with each | Note |
|---|---|---|---|---|
| Radar | `radar-beta` | [108 of 108](conformance/fixtures/mermaid-radar/) | [76 supported, 18 rejected by both, 13 drawn differently, 3 ignored, 4 not supported](docs/features/radar.md) | |
| Architecture | `architecture-beta` | [78 of 78](conformance/fixtures/mermaid-architecture/) | [44 supported, 23 rejected by both, 18 drawn differently, 11 ignored, 7 not supported](docs/features/architecture.md) | Positions come from a grid, not Mermaid's force layout. |
<!-- families:end -->

What every type gets (the details, and the exceptions, are on [the common features page](docs/features/common.md)):

- **Lenient parsing.** In merfolk's views, a broken or unsupported statement is skipped with a warning and the rest of the diagram is drawn, so a model's half-right diagram still shows something useful. Strict mode (`Merfolk.validate`) rejects what Mermaid rejects, and on a few sources more, such as YAML merfolk does not read yet or a diagram past its size limits: [every case known today](docs/differences-from-mermaid.md#where-strict-mode-does-not-give-mermaids-verdict).
- **Phone-width layouts.** Where a diagram would be unreadable at a phone's width as written, most types are laid out again to fit; each type's page says how, under "At a phone's width".
- **Light and dark, accessibility, Mermaid's settings.** `accTitle` and `accDescr`, frontmatter, `%%{init}%%` directives and `themeVariables` are read. Which settings each type uses, and which it ignores with an `MF2008` note, is on its page.
- **Labels are text, never HTML.** HTML is drawn as written, never interpreted, which differs from Mermaid in the types Mermaid draws with HTML labels. `<br>` breaks a line where Mermaid breaks it, with the exceptions on [the common features page](docs/features/common.md#labels-and-text).

There is one look, neo-lite, after Mermaid's neo look, in light and dark. A source's `theme`, `look` and `fontFamily` are ignored, with an `MF2008` note. Mermaid 12.2.0 draws most types in its older default theme, so their colours differ from Mermaid's ([the look](docs/features/common.md#look-light-and-dark-fonts)).

Types merfolk does not draw ([the list, and why](docs/features/README.md#types-merfolk-does-not-draw)):

- **The types Mermaid 12.2.0 still calls beta**: Venn, tree view, Cynefin, Wardley, swimlane, railroad, use case and agent flow. merfolk builds them only once Mermaid calls them stable, because a beta grammar may change between Mermaid releases ([decision](docs/decisions/0013-mermaid-beta-diagram-types.md)).
- **ZenUML**, which Mermaid draws only with a separate plugin. Use `sequenceDiagram`.

Each of these fails with `MF1001`, which names the type, and nothing is drawn.

Every warning and error has a code, listed in [conformance/diagnostics.md](conformance/diagnostics.md). Where merfolk keeps Mermaid's quirks, and where it chose differently: [conformance/README.md](conformance/README.md).

## Install

| | Minimum |
|---|---|
| Android | API 24 (Android 7.0). `compileSdk` 35, Android Gradle plugin 8.13.2, Kotlin 2.3; Compose 1.11.4 (BOM 2026.06.01) for Compose apps. |
| iOS | iOS 16, Swift tools 6.0, Xcode 26.6. Swift 5 or Swift 6 language mode. `MerfolkCore` also builds for macOS 13 and Linux. |

**Android** (Gradle). Until 0.1.0 is on Maven Central, run `./gradlew publishToMavenLocal` in `kotlin/`, add `mavenLocal()`, and use `0.1.0-SNAPSHOT`.

```kotlin
dependencies {
    implementation("com.makeramen:merfolk-android:0.1.0") // MermaidView (Android Views)
    implementation("com.makeramen:merfolk-compose:0.1.0") // Mermaid() (Jetpack Compose)
}
```

No R8 or ProGuard rules are needed, and merfolk's Baseline Profile joins your app's by itself. CI builds an app at exactly these floors, with R8 on, on every change. Details: [Android guide](docs/android.md#install).

**iOS** (Swift Package Manager), from Xcode (File > Add Package Dependencies) or in `Package.swift`. Until 0.1.0 is tagged, use `branch: "main"`.

```swift
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// in your target:
.product(name: "MerfolkSwiftUI", package: "merfolk"), // MermaidView (SwiftUI)
.product(name: "MerfolkUIKit", package: "merfolk"),   // MermaidUIView (UIKit)
```

**Size.** About +0.9 MB to an Android release APK, and about +5 MB to an iOS app's arm64 executable (measured 2026-11-28). Every diagram family is linked in. CI size gates keep these from growing unnoticed ([docs/testing.md](docs/testing.md), "Size gate").

## Quick start

### Jetpack Compose

```kotlin
import com.makeramen.merfolk.compose.Mermaid

Mermaid(
    """
    flowchart TD
        A[Start] --> B{Is it working?}
        B -->|Yes| C([Ship it])
        B -->|No| D(Fix it)
    """.trimIndent(),
    modifier = Modifier.fillMaxWidth(),
    onTap = { event -> Log.d("diagram", "tapped ${event.id}") },
)
```

### Android Views

```xml
<com.makeramen.merfolk.android.MermaidView
    android:id="@+id/diagram"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

```kotlin
val view = findViewById<MermaidView>(R.id.diagram)
view.onTap = { event -> Log.d("diagram", "tapped ${event.id}") }
view.setSource("sequenceDiagram\n  Alice->>Bob: Hello")
```

### SwiftUI

```swift
import MerfolkSwiftUI

MermaidView("""
pie title Pets adopted
    "Dogs" : 386
    "Cats" : 85
""")
.onMermaidTap { event in print("tapped", event.id) }
```

### UIKit

```swift
import MerfolkUIKit

let view = MermaidUIView()
view.onTap = { event in print("tapped", event.id) }
view.setSource("flowchart LR\n  A --> B")
```

The view sizes itself to the diagram, scaled down to fit its width but never below readable text. A diagram too wide to read pans sideways instead. Pinch zooms, double tap steps through zoom levels, and a vertical drag scrolls the list around it. Parsing and layout run off the main thread.

## Streaming, and diagrams in a chat

For text that arrives in pieces, such as an LLM reply, pass the whole text so far each time with `isComplete` false, then once more with true. Only complete statements are drawn, so the diagram never flickers through half-typed states. Errors wait until the end, and the last good diagram stays on screen meanwhile.

In a list, also pass the message's id as the content id. Rows get recycled, and without an id a reused row could briefly show the previous message's diagram, or keep it behind an error.

```kotlin
Mermaid(message.text, isComplete = message.done, contentId = message.id)   // Compose
view.setSource(message.text, message.done, contentId = message.id)        // MermaidView
```

```swift
MermaidView(message.text, isComplete: message.done, contentID: message.id)     // SwiftUI
view.setSource(message.text, isComplete: message.done, contentID: message.id)  // MermaidUIView
```

From its first frame, the view reserves a height guessed from the source, so a list of many diagrams lays out without rows jumping.

**Markdown messages.** `MermaidMarkdown.split(text, isComplete)` cuts a streamed Markdown message into text parts and ```` ```mermaid ```` fences, the way CommonMark reads them, holding back a half-typed fence. The [recipes](docs/recipes/) wire it up with Markwon, multiplatform-markdown-renderer, MarkdownUI, Textual and Down.

## Links in diagrams: open them yourself, carefully

Mermaid's `click` statements can attach a URL or a callback name to any node. merfolk never opens a link or calls a callback. It hands them to your tap handler as data (`event.link`, `linkTarget`, `tooltip`, `callback`).

That's on purpose. A diagram's text comes from wherever the diagram came from: a model, a user, a web page. Opening its links blindly lets that text launch any URL scheme your device handles, such as `tel:`, `sms:` or another app's deep link. **Open only the schemes you mean to** (for example `https` and `mailto`), and drop the rest.

Ready-to-copy handlers: [Android](docs/android.md#opening-a-tapped-link-safely), [iOS](docs/ios.md#opening-a-tapped-link-safely).

## What else it does

Each item links to the details. The platform guides, [Android](docs/android.md) and [iOS](docs/ios.md), cover the full API.

- **Zoom and gestures.** Choose which touches move a diagram: pan and zoom (the default), pan only, two-finger pan so one finger always scrolls the list, or a fixed picture. Zoom from code, and hand the zoom between views. [Android](docs/android.md#pan-and-zoom) · [iOS](docs/ios.md#swiftui)
- **Taps and long presses.** Tap events carry the element (id, kind, label, bounds) and where it sits on screen, ready to anchor a popup. Taps on empty space and long presses come separately: use them to open a diagram full screen or offer copy and share. [Android](docs/android.md#taps-and-links) · [iOS](docs/ios.md#taps-and-links)
- **Full-screen viewer.** A ready-made viewer for each UI toolkit, with close, copy-source and share buttons. It shows the row's diagram without rendering again, and hands its zoom back when it closes. [Android](docs/android.md#full-screen) · [iOS](docs/ios.md#full-screen)
- **Long lists.** Prefetch diagrams about to scroll into view, so they show on their first frame. Optionally make each diagram one screen-reader stop instead of dozens. [Android](docs/android.md#long-lists) · [iOS](docs/ios.md#long-lists)
- **Images without a view.** Render a diagram to a bitmap or image for a share sheet, notification or PDF, with the same caches and limits as the views. [Android](docs/android.md#images-and-drawing-without-a-view) · [iOS](docs/ios.md#images-and-drawing-without-a-view)
- **Limits.** One work budget decides whether a diagram is too big to draw. It is counted in units of work, not time, so a diagram fails the same way on every device. [Android](docs/android.md#settings) · [iOS](docs/ios.md#settings)

## Theming

One look, neo-lite, in light and dark, set with `MermaidStyle`:

```kotlin
Mermaid(source, style = MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0))
```

```swift
MermaidView(source).mermaidStyle(MermaidStyle(colorScheme: .dark, fontSize: 16))
```

You can recolour with Mermaid's own `themeVariables` names, or use one-line palettes: Material 3 on Compose, UIKit's semantic colours on iOS.

**If your diagrams come from a model, limit what the source can restyle.** Mermaid lets a diagram set its own colours and font sizes. That's fine for diagrams you wrote. A model's diagram, though, can clash with your app, or set white text on a white fill or a 1px font. `sourceStyles` keeps the colours yours. A minimum font size and a contrast floor keep every label readable whatever the source says:

```kotlin
MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST, contrast = MermaidContrast.HIGH, minFontSize = 11.0)
```

```swift
MermaidStyle(sourceStyles: .colorsFromHost, contrast: .high, minFontSize: 11)
```

Tokens by family, fonts and the full rules: [docs/theming.md](docs/theming.md).

## Accessibility

- Every node, edge, participant and slice is a TalkBack and VoiceOver element, in reading order, and follows pan and zoom.
- A diagram is announced by its `accTitle` and `accDescr`, or else a summary such as "Pie chart, 3 slices".
- Text scales with the user's text size, and the fit never shrinks body text below 11 points.
- In a long chat, each diagram can be a single stop that opens a full-screen viewer, so a screen-reader user isn't walked through every node of every message.
- All spoken words are English by default and replaceable.

The full behaviour, per platform: [docs/accessibility.md](docs/accessibility.md).

## Checking a diagram before it reaches the phone

Models get Mermaid wrong often: an unquoted parenthesis, a stray code fence, `End` as a node id. `validate` tells you, on a server, in CI or inside an agent's loop, exactly what the phone will do with a source and why. It needs only the core (plain JVM, or `MerfolkCore` on Linux).

```kotlin
val v = Merfolk().validate(source)   // never throws
v.verdict              // DRAWS, DRAWS_WITH_WARNINGS or FAILS: what the views would show
v.mermaidAccepts       // whether the strict parse accepts it, as Mermaid 12.2.0 would
v.toPromptText()       // the diagnostics as plain text, for a model to read and fix
```

Hand `toPromptText()` back to the model and let it try again. Each diagnostic points at the line and, for the common mistakes, says how to fix it:

```
fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)

error MF1003 (parse) at line 2, column 9: Expected ']', found '('
  2 |   A[foo (bar)] --> B
    |         ^
  hint: Put the label in double quotes: A["foo (bar)"]
```

There's a command line too, `merfolk check`, for shells, CI and MCP tools. The JSON output, exit codes and how to build it: [docs/validation.md](docs/validation.md).

## Stability

merfolk follows [Semantic Versioning](https://semver.org). Before 1.0, a minor release (0.2, 0.3) may break the API; a patch release never does. Every break is listed in the [CHANGELOG](CHANGELOG.md).

The API has three tiers, in both languages:

| Tier | Kotlin | Swift | Promise |
|---|---|---|---|
| Stable | no marker | `public` | breaks only in a minor (0.x) or major release, listed in the CHANGELOG |
| Preview | `@MerfolkPreview` (opt-in) | `@_spi(Preview) import MerfolkCore` | may change in any minor release; each family's model types, among others |
| Internal | `@MerfolkInternal` | `package` access | merfolk's own modules only |

CI checks every module's public API against a recorded copy (`kotlin/*/api/`, `swift/api/`), so no API change slips through review.

How a given source *looks* is not part of the API: a release may improve layout and colours, and says so in the CHANGELOG. Diagnostic codes stay the same.

## Licences

merfolk is licensed under either the [Apache License, Version 2.0](LICENSE-APACHE) or the [MIT license](LICENSE-MIT), at your option.

merfolk ports code from Mermaid, Pele, khroma, marked, js-yaml, dayjs, d3, d3-sankey, V8 and js-sequence-diagrams, under the MIT, BSD and ISC licences in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Those licences require their notices to travel with every copy. So **an app that ships merfolk should show merfolk's licence and THIRD_PARTY_NOTICES.md on its open-source licences screen**:

- **Android**: every jar and AAR carries the licences and notices under `META-INF/merfolk/`. Tools that build licence screens from POM metadata list merfolk as MIT or Apache-2.0, but you need to add the third-party notices yourself.
- **iOS**: Swift packages carry no licence files into an app. Add merfolk's licence and `THIRD_PARTY_NOTICES.md` to your acknowledgements, by hand or with a tool that collects Swift package licences.

merfolk is not affiliated with, or endorsed by, the Mermaid project. "Mermaid" names the diagram language merfolk reads.

## Contributing

| | Command |
|---|---|
| Kotlin tests, lint, API check | `cd kotlin && ./gradlew check` |
| Swift tests (macOS or Linux) | `swift test` |
| iOS Simulator build | `xcodebuild build -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator'` |
| Demo apps | `kotlin/demo`, `swift/Demo/MerfolkDemo.xcodeproj` |

- [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), [CHANGELOG.md](CHANGELOG.md), [releasing and API docs](docs/RELEASING.md)
- [How the two implementations are kept identical](docs/testing.md), and every check that runs
- [Native architecture](docs/design/2026-11-16-native-architecture.md): parse, model, layout, scene, renderer. One design document per family in [docs/design/](docs/design/), decisions in [docs/decisions/](docs/decisions/), research in [docs/research/](docs/research/).

Unless you explicitly state otherwise, any contribution intentionally submitted for inclusion in the work by you, as defined in the Apache-2.0 license, shall be dual licensed as above, without any additional terms or conditions.
