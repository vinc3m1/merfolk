# merfolk

Native [Mermaid](https://mermaid.js.org) diagrams for iOS and Android apps: no WebView, no JavaScript engine, no network. Made for diagrams that arrive inside scrolling, streaming content, such as an LLM chat reply, a note or a document: they draw as their text streams in, fit a phone's width, and scroll with the list around them.

merfolk is written twice, in Kotlin for Android and in Swift for iOS, and a shared test corpus keeps the two byte-for-byte identical. It reads 21 kinds of Mermaid diagram, ported from Mermaid 12.2.0's own grammars and checked against Mermaid on thousands of sources from Mermaid's repository.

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

Every family Mermaid 12.2.0 draws except the newest experimental ones. "Agrees" counts the sources harvested from Mermaid's own repository (tests, docs, demos) on which merfolk's strict parser accepts or rejects as Mermaid does and, when both accept, reads the same diagram; the link opens the corpus. Drawing follows Mermaid's renderers (sizes, colours, markers, the neo look) and is checked by golden images, not compared with Mermaid pixel by pixel.

<!-- families:begin -->
| Diagram | Starts with | Agrees with Mermaid 12.2.0 (Kotlin / Swift) | Notes and known gaps |
|---|---|---|---|
| Flowchart | `flowchart`, `graph` | [1,489 of 1,500](conformance/fixtures/mermaid-flowchart/) | Every node shape, edge kind, subgraphs, `classDef`/`style`/`linkStyle`, `click` (as data), Markdown labels. Laid out with Pele's layered layout, not dagre, so positions differ from Mermaid's. Not yet: `flowchart-elk` and the ELK layout; icons and images are drawn as placeholder boxes. |
| Sequence | `sequenceDiagram` | [400 of 400](conformance/fixtures/mermaid-sequence/) | The whole syntax: participant types, boxes, every arrow, activations, notes, every block, `autonumber`, `create`/`destroy`. On a phone the participant row stays pinned. Link menus are kept as data. |
| State | `stateDiagram`, `stateDiagram-v2` | [299 of 305](conformance/fixtures/mermaid-state/) | Composite states, regions, fork/join/choice, notes. One harvested source's model differs from Mermaid's. |
| Class | `classDiagram`, `classDiagram-v2` | [599 of 602](conformance/fixtures/mermaid-class/) | Members, generics, every relation, lollipops, namespaces, notes. |
| Entity relationship | `erDiagram` | [671 of 671](conformance/fixtures/mermaid-er/) | Attributes, keys, every cardinality, subgraphs, styles. `er:` settings are not used yet. |
| Pie | `pie` | [62 of 62](conformance/fixtures/mermaid-pie/) | `showData`, donut, legend position, highlighted slice. |
| Gantt | `gantt` | [128 of 129](conformance/fixtures/mermaid-gantt/) | Every setting Mermaid reads, `after`/`until`, excludes. The today line only when the app passes the time. Frontmatter with multi-line quoted values is not read yet. |
| Mindmap | `mindmap` | [79 of 84](conformance/fixtures/mermaid-mindmap/) | Every node shape, Markdown labels. `::icon()` is kept as data, not drawn. |
| Timeline | `timeline` | [44 of 44](conformance/fixtures/mermaid-timeline/) | Sections, periods with many events, left to right or down. |
| Git graph | `gitGraph` | [250 of 250](conformance/fixtures/mermaid-gitgraph/) | Commits, branches, merges, cherry-picks, tags, `LR`/`TB`/`BT`. |
| User journey | `journey` | [28 of 28](conformance/fixtures/mermaid-journey/) | Sections, scores, people; on a phone the tasks stack as cards. `journey:` settings are not used yet. |
| Quadrant chart | `quadrantChart` | [50 of 50](conformance/fixtures/mermaid-quadrant/) | Axes, quadrants, styled points. |
| XY chart | `xychart`, `xychart-beta` | [120 of 120](conformance/fixtures/mermaid-xychart/) | Bars, lines, horizontal charts, Mermaid's axes and ticks. |
| Radar | `radar-beta` | [103 of 103](conformance/fixtures/mermaid-radar/) | Curves, axes, graticules, legend. |
| Sankey | `sankey`, `sankey-beta` | [35 of 35](conformance/fixtures/mermaid-sankey/) | d3-sankey's layout, every link colour mode. A link that would close a loop is left out (Mermaid fails). |
| Block | `block`, `block-beta` | [118 of 118](conformance/fixtures/mermaid-block/) | Columns, spans, nested blocks, every block shape and arrow. |
| Packet | `packet`, `packet-beta` | [29 of 29](conformance/fixtures/mermaid-packet/) | Fields by range or `+bits`, Mermaid's row packing. |
| Architecture | `architecture-beta` | [78 of 78](conformance/fixtures/mermaid-architecture/) | Groups, services, junctions, edges between named sides. A deterministic grid in place of Mermaid's force layout; Mermaid's built-in icons only (others are labelled placeholders, never fetched). |
| Kanban | `kanban` | [46 of 46](conformance/fixtures/mermaid-kanban/) | Columns, cards with ticket, assignee and priority; a card's tap carries its ticket link. |
| Requirement | `requirementDiagram` | [81 of 81](conformance/fixtures/mermaid-requirement/) | Every requirement kind, elements, the seven relationships, styles. |
| C4 | `C4Context`, `C4Container`, `C4Component`, `C4Dynamic`, `C4Deployment` | [196 of 196](conformance/fixtures/mermaid-c4/) | Every element, boundary and relationship, Mermaid's C4 grid and shapes. |
<!-- families:end -->

For every family: lenient parsing by default (a broken or unsupported statement is skipped with a warning and the rest is drawn), streaming, light and dark, `accTitle`/`accDescr`, frontmatter and `%%{init}%%` directives, and a layout adapted to a phone's width where the diagram would not be readable as written. Labels are text: `<br>` breaks a line and Markdown labels are styled, but other HTML is drawn as written, never interpreted. One look, neo-lite (after Mermaid's neo look); a source's `theme`, `look` and `fontFamily` settings are ignored with an `MF2008` note, while `themeVariables` are applied. Not supported: `info`, and Mermaid's newest diagram types (treemap, Venn, Ishikawa, railroad, Wardley, Cynefin, use case, swimlane, event modeling, tree view, agent flow); they fail with `MF1001` naming the type.

Every diagnostic has a code: [conformance/diagnostics.md](conformance/diagnostics.md). Where merfolk keeps Mermaid's quirks and where it chose differently: [conformance/README.md](conformance/README.md).

## Install

| | Minimum, as tested |
|---|---|
| Android | API 24 (Android 7.0). Apps compile with `compileSdk` 35 or newer, Android Gradle plugin 8.6 or newer and Kotlin 2.1 or newer; Compose apps with Compose 1.11.4 (BOM 2026.06.01) or newer. An app at exactly these floors, R8 on, was built and run on API 24 and API 36. No R8 or ProGuard rules are needed. |
| iOS | iOS 16. Swift tools 6.0; built and tested with Xcode 26.6 (CI) and 27.2. Apps in Swift 5 or Swift 6 language mode. `MerfolkCore` also builds for macOS 13 and Linux. |

**Android** (Gradle). Until 0.1.0 is on Maven Central, run `./gradlew publishToMavenLocal` in `kotlin/`, add `mavenLocal()`, and use version `0.1.0-SNAPSHOT` (what `kotlin/gradle.properties` sets) in place of `0.1.0` below.

```kotlin
dependencies {
    implementation("com.makeramen:merfolk-android:0.1.0") // MermaidView (Android Views)
    implementation("com.makeramen:merfolk-compose:0.1.0") // Mermaid() (Jetpack Compose)
}
```

`merfolk-core` (plain JVM: the parser, layout and scene, no dependencies beyond the Kotlin standard library) comes with them.

**iOS** (Swift Package Manager), from Xcode (File > Add Package Dependencies) or in `Package.swift`. Until 0.1.0 is tagged, use `branch: "main"`.

```swift
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// in your target:
.product(name: "MerfolkSwiftUI", package: "merfolk"), // MermaidView (SwiftUI)
.product(name: "MerfolkUIKit", package: "merfolk"),   // MermaidUIView (UIKit)
```

`MerfolkCore` (the parser, layout and scene, no UI) is a product too.

**What it adds to an app**, measured on 2026-11-27: about **+0.85 MB** to an Android release APK (R8 and resource shrinking on; a Compose app using `Mermaid()` and `MermaidView` against the same app without them: 1,607,357 against 758,536 bytes), and about **+4.9 MB** to an iOS app's stripped arm64 executable with `MerfolkCore`, 5.2 MB with `MerfolkUIKit` and 5.3 MB with `MerfolkSwiftUI` (`tools/size/ios-size.sh`). Every family is linked in; the size gates in CI keep these from growing unnoticed ([docs/testing.md](docs/testing.md), "Size gate").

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

In a `RecyclerView`, give each message its own `MermaidView`: a view reused for a different message can show the previous message's diagram until the new one is ready, and keep showing it if the new one fails (see "Known gaps before 1.0" below).

### SwiftUI

```swift
import MerfolkSwiftUI
import MerfolkUIKit // MermaidStyle, MermaidTapEvent and the other shared types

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

In a table or collection view, give each message its own `MermaidUIView` (replace it when the cell shows a different message, as [docs/ios.md](docs/ios.md) does): a view reused for a different message can show the previous message's diagram until the new one is ready, and keep showing it if the new one fails (see "Known gaps before 1.0" below).

A view takes the diagram's size, scaled down to fit its width (never up) but not below readable text: a diagram too wide to read at the width pans sideways inside the view, and the view grows taller instead. Pinch zooms, double tap steps through the zoom levels, and a vertical drag scrolls the list around it. Rendering runs off the main thread; `onStateChange` (Android, UIKit) and `onMermaidStateChange` (SwiftUI) report placeholder, ready, or failed with diagnostics.

More: [iOS usage](docs/ios.md), [Android views, pan and zoom](kotlin/merfolk-android/README.md), [recipes for Markdown renderers](docs/recipes/).

### Streaming

For text that arrives in pieces, such as an LLM reply, pass the whole text so far each time with `isComplete` false, then once more with true when it is all there. Only complete statements are drawn, the drawing changes only when a statement completes, and errors wait until the end, with the last good diagram kept on screen.

```kotlin
Mermaid(textSoFar, isComplete = done)          // Compose
view.setSource(textSoFar, isComplete = done)   // MermaidView
```

```swift
MermaidView(textSoFar, isComplete: done)        // SwiftUI
view.setSource(textSoFar, isComplete: done)     // MermaidUIView
```

Before the first diagram the view reserves an estimated height, so a list row jumps less. One render runs at a time; a newer text replaces any that is waiting.

To draw the ```` ```mermaid ```` fences of a Markdown message, see the [recipes](docs/recipes/) for Markwon, compose-markdown, MarkdownUI, Textual and Down.

### Opening a tapped link safely

A diagram's `click` statements become data on the tap event (`link`, `linkTarget`, `tooltip`, `callback`); merfolk never opens a link or calls a callback itself. The text came from wherever the diagram came from (a model, a user, a web page), so open only the schemes you mean to:

```kotlin
private val allowedSchemes = setOf("https", "http", "mailto")

fun openDiagramLink(context: Context, event: MermaidTapEvent) {
    val uri = event.link?.let(Uri::parse) ?: return
    if (uri.scheme?.lowercase() !in allowedSchemes) return
    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No app handles it.
    }
}

// Compose: Mermaid(source, onTap = { openDiagramLink(context, it) }); Views: view.onTap = { openDiagramLink(context, it) }
```

```swift
struct DiagramMessage: View {
    let text: String
    let isComplete: Bool
    @Environment(\.openURL) private var openURL

    var body: some View {
        MermaidView(text, isComplete: isComplete)
            .onMermaidTap { event in
                guard let url = DiagramLinks.allowedURL(event) else { return }
                openURL(url)
            }
    }
}

enum DiagramLinks {
    static let allowedSchemes: Set<String> = ["https", "http", "mailto"]

    /// The tapped element's `click` link, if it has one with an allowed scheme.
    static func allowedURL(_ event: MermaidTapEvent) -> URL? {
        guard let link = event.link, let url = URL(string: link),
              let scheme = url.scheme?.lowercased(), allowedSchemes.contains(scheme) else { return nil }
        return url
    }
}

// UIKit: view.onTap = { event in if let url = DiagramLinks.allowedURL(event) { UIApplication.shared.open(url) } }
```

### Known gaps before 1.0

Two gaps matter in a chat list, and both are being fixed:

- **A reused view keeps the last good diagram across messages.** A view whose source is switched to a different message's diagram shows the previous diagram until the new one is ready, and keeps showing it if the new one fails, as if it belonged to the new message. Use a fresh view per message: in Android Views and UIKit, a new `MermaidView` or `MermaidUIView` when a recycled row or reused cell shows a different message (the [recipes](docs/recipes/) do this with a message id); in Compose and SwiftUI, key each message (`LazyColumn`'s `key`, `ForEach` over identifiable messages, or `key(id) { … }` and `.id(id)` around a single view whose message changes).
- **No default render deadline.** The views give a render no time limit, so an input that takes seconds to lay out leaves its placeholder up that long. For untrusted diagrams, cap the source length you pass; see [SECURITY.md](SECURITY.md), "Untrusted input".

## Theming

One look, neo-lite, in light and dark, set through `MermaidStyle`:

```kotlin
Mermaid(source, style = MermaidStyle(colorScheme = MermaidColorScheme.Dark, fontSize = 16.0))
view.style = MermaidStyle(drawBackground = false)
```

```swift
MermaidView(source).mermaidStyle(MermaidStyle(colorScheme: .dark, fontSize: 16))
view.style = MermaidStyle(font: .named("Avenir Next"))
```

`colorScheme` is automatic (follows the system), light or dark; switching it only repaints. `font` (the system font or a named one) and `fontSize` (scaled by the user's text size) change the layout. `drawBackground` fills the view with the theme's background colour.

Host colours go in `colors`, keyed by Mermaid's `themeVariables` names, with a colour for light and one for dark. They seed a port of Mermaid's own theme derivation, so setting `primaryColor` changes the colours derived from it as it would in Mermaid; changing them only repaints. A value that is not a colour is dropped with an `MF4001` warning.

```kotlin
MermaidStyle(colors = mapOf(MermaidToken.PrimaryColor to MermaidColor(light = 0xFFE3F2FD.toInt(), dark = 0xFF0D47A1.toInt())))
```

```swift
MermaidStyle(colors: [.primaryColor: MermaidColor(light: .systemBlue, dark: .systemIndigo)])
```

A diagram's own `themeVariables`, `classDef` and `style` statements draw over the theme.

## Accessibility

- Every element (node, edge, participant, slice, bar…) is an accessibility element with its label, in reading order, for TalkBack and VoiceOver, with bounds that follow pan and zoom; focusing one pans it into view (Android Views, UIKit and SwiftUI).
- A diagram that overflows its view is scrollable by the screen reader's scroll actions, and has **Zoom in** and **Zoom out** actions while gestures are on.
- `fontSize` scales with the user's text size, and the readable fit keeps body text at 11 sp or pt or more.
- The whole diagram is announced by its `accTitle` (or frontmatter `title`), else a summary, with its `accDescr` as the description.
- Known gaps before 1.0: the accessibility strings (action names, element descriptions, the summary) are English only and cannot be replaced yet, and the summary used when a diagram has no `accTitle` describes every family in flowchart terms ("2 nodes"). Both are being fixed.

## Stability

merfolk follows [Semantic Versioning](https://semver.org). Before 1.0, a minor release (0.2, 0.3) may break the API, and every break is listed in [CHANGELOG.md](CHANGELOG.md); a patch release never breaks it. After 1.0, breaking changes wait for a major release.

The API has three tiers, in both languages:

| Tier | Kotlin | Swift | Promise |
|---|---|---|---|
| Stable | no marker | `public` | breaks only in a minor (0.x) or major (1.0 on) release, listed in the CHANGELOG |
| Preview | `@MerfolkPreview` (opt-in required) | `@_spi(Preview) import MerfolkCore` | may change in any minor release: each family's model types, among others |
| Internal | `@MerfolkInternal` (opt-in is a compile error for apps) | `package` access | merfolk's own modules only; changes without notice |

The public API of every module is recorded in `kotlin/*/api/*.api` and `swift/api/*.swiftinterface`, and CI fails when the code no longer matches them, so every API change shows in review.

What drawing a given source looks like is not part of the API: a release may improve layout and colours, and says so in the CHANGELOG. Parse diagnostics keep their codes.

## Licences and acknowledgements

merfolk is licensed under either of the [Apache License, Version 2.0](LICENSE-APACHE) or the [MIT license](LICENSE-MIT), at your option.

merfolk ports code from Mermaid, Pele, khroma, marked, js-yaml, dayjs, d3, d3-sankey, V8 and js-sequence-diagrams, under the MIT, BSD and ISC licences in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Those licences ask that their notices go with every copy, so **an app that ships merfolk should show merfolk's licence and THIRD_PARTY_NOTICES.md in its open-source licences screen**, as it does for its other dependencies:

- **Android**: every merfolk jar and AAR carries `LICENSE-MIT`, `LICENSE-APACHE` and `THIRD_PARTY_NOTICES.md` under `META-INF/merfolk/`, and the core jar's copies end up in your APK (about 13 KB). Licence screens built from POM metadata (AboutLibraries, Google's oss-licenses plugin) list merfolk as MIT or Apache-2.0; add the third-party notices to that screen yourself, for example from the copy in `META-INF/merfolk/`.
- **iOS**: Swift packages carry no licence files into an app. Add merfolk's `LICENSE-MIT` (or `LICENSE-APACHE`) and `THIRD_PARTY_NOTICES.md` to your acknowledgements, by hand or with a tool that collects Swift package licences.

merfolk is not affiliated with, or endorsed by, the Mermaid project or mermaid-js. "Mermaid" names the diagram language merfolk reads.

## Building from source

| | Command |
|---|---|
| Kotlin tests, lint, API check | `cd kotlin && ./gradlew check` |
| Kotlin to `~/.m2` | `cd kotlin && ./gradlew publishToMavenLocal` |
| Swift tests (macOS or Linux) | `swift test` |
| iOS Simulator build | `xcodebuild build -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator'` |
| Demo apps | `kotlin/demo` (Gradle module `:demo`), `swift/Demo/MerfolkDemo.xcodeproj` |
| API docs (Dokka, DocC) | [docs/RELEASING.md](docs/RELEASING.md), "API documentation" |

How the two implementations are kept identical, and every check that runs: [docs/testing.md](docs/testing.md). Contributing: [CONTRIBUTING.md](CONTRIBUTING.md). Security: [SECURITY.md](SECURITY.md). Releasing: [docs/RELEASING.md](docs/RELEASING.md). Changes: [CHANGELOG.md](CHANGELOG.md).

## Design

- [Native architecture](docs/design/2026-11-16-native-architecture.md) (plan of record): the pipeline (parse, model, layout, scene, renderer), text measurement, the conformance corpus, the host view API, caching
- One design document per diagram family in [docs/design/](docs/design/); decisions in [docs/decisions/](docs/decisions/); research notes in [docs/research/](docs/research/); superseded documents in [docs/archive/](docs/archive/)

### Contribution

Unless you explicitly state otherwise, any contribution intentionally submitted for inclusion in the work by you, as defined in the Apache-2.0 license, shall be dual licensed as above, without any additional terms or conditions.
