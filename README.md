# merfolk

Native [Mermaid](https://mermaid.js.org) diagrams for iOS and Android apps: no WebView, no JavaScript engine. Written twice, in Kotlin and in Swift, kept identical by a shared test corpus.

> **Status: pre-release.** Nothing is published yet and the API may change. Flowcharts only, a subset of the syntax (below). Use it from source or a local build.

## Requirements

| | Minimum |
|---|---|
| Android | API 24 (Android 7.0). Apps compile with `compileSdk` 35 or newer and Android Gradle plugin 8.6 or newer (what androidx.core 1.16 and Compose 1.11, which merfolk uses, ask for), and Kotlin 2.1 or newer (merfolk is built with 2.4 at language and API version 2.1). Compose apps get Compose 1.11.4 (BOM 2026.06.01) or newer. An app at exactly these floors (AGP 8.6.0, Kotlin 2.1.0, `compileSdk` 35, R8 on) has been built and run on API 24 and API 36. |
| iOS | iOS 16. The package's tools version is Swift 6.0; the oldest Xcode it is checked with is the one CI's macOS image has (Xcode 26.6 in November 2026), so Xcode 16 may work but is untested. Apps in either Swift 5 or Swift 6 language mode can use it. |

## Android

```kotlin
// build.gradle.kts. Not on Maven Central yet: run `./gradlew publishToMavenLocal` in kotlin/ and add mavenLocal().
dependencies {
    implementation("com.makeramen:merfolk-android:0.1.0-SNAPSHOT") // MermaidView
    implementation("com.makeramen:merfolk-compose:0.1.0-SNAPSHOT") // Mermaid() composable
}
```

`merfolk-core` (plain JVM, no dependencies beyond the Kotlin standard library) comes with them. No R8 or ProGuard rules are needed.

**Jetpack Compose**

```kotlin
import com.makeramen.merfolk.compose.Mermaid

Mermaid(
    """
    flowchart TD
        A[Start] --> B{Is it working?}
        B -->|Yes| C([Ship it])
        B -->|No| D(Fix it)
    """.trimIndent(),
    Modifier.fillMaxWidth(),
    onTap = { event -> Log.d("diagram", "tapped ${event.id}") },
)
```

**Views**

```xml
<com.makeramen.merfolk.android.MermaidView
    android:id="@+id/diagram"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

```kotlin
val view = findViewById<MermaidView>(R.id.diagram)
view.onTap = { event -> Log.d("diagram", "tapped ${event.id}") }
view.setSource("flowchart LR\n  A --> B")
```

The source is set from code; there are no XML attributes yet. With `wrap_content` the view takes the diagram's size, scaled down to fit the width (never up) but not below readable text (see Pan and zoom).

## iOS

Swift Package Manager, from Xcode (File > Add Package Dependencies) or in `Package.swift`:

```swift
// No release tag yet, so follow main.
.package(url: "https://github.com/vinc3m1/merfolk", branch: "main"),
// in your target:
.product(name: "MerfolkSwiftUI", package: "merfolk"), // MermaidView (SwiftUI)
.product(name: "MerfolkUIKit", package: "merfolk"),   // MermaidUIView (UIKit)
```

`MerfolkCore` (the parser, layout and scene, no UI) is a product too, and also builds for macOS 13.

**SwiftUI**

```swift
import MerfolkSwiftUI

MermaidView("""
flowchart TD
    A[Start] --> B{Is it working?}
    B -->|Yes| C([Ship it])
    B -->|No| D(Fix it)
""")
.onMermaidTap { event in print("tapped", event.id) }
```

**UIKit**

```swift
import MerfolkUIKit

let view = MermaidUIView()
view.onTap = { event in print("tapped", event.id) }
view.setSource("flowchart LR\n  A --> B")
```

The view's intrinsic size is the diagram's size, scaled down to fit the width it gets but not below readable text (see Pan and zoom).

## Pan and zoom

By default a diagram is scaled down to fit the width, but never so far that body text drops below 11 sp (11 pt on iOS): a wide diagram pans sideways inside the view and the view grows taller instead. Pinch zooms (up to 4x), double tap steps through the whole diagram, readable and zoomed, and a zoomed diagram pans both ways; a vertical drag at its edge, or at the initial zoom, scrolls the list around it. A new source resets the zoom and streamed text that grows keeps it. Options: `MermaidZoom` (`fit`, `minTextSize`, `maxScale`, `isEnabled`) on Android; `fit`, `minimumTextSize`, `maximumScale` and `isZoomEnabled` on `MermaidUIView`, `.mermaidFit(_:minimumTextSize:)` and `.mermaidZoom(_:maximumScale:)` in SwiftUI. The full rules: [kotlin/merfolk-android/README.md](kotlin/merfolk-android/README.md#pan-and-zoom); iOS notes: [docs/design/2026-11-21-pan-and-zoom.md](docs/design/2026-11-21-pan-and-zoom.md). What screen readers hear is English by default and replaceable (`MermaidConfiguration.strings`, below).

To read or set the zoom from code, hoist a viewport state (Compose's also survives rotation):

```kotlin
val viewport = rememberMermaidViewportState()
Mermaid(source, viewportState = viewport)
TextButton(onClick = { viewport.resetZoom() }, enabled = viewport.isTransformed) { Text("Reset zoom") }
// viewport.zoomTo(2f), scope.launch { viewport.animateZoomTo(2f) }, viewport.scale, viewport.offset
```

```swift
@StateObject private var viewport = MermaidViewportState()

MermaidView(source, viewport: viewport)
Button("Reset zoom") { viewport.resetZoom(animated: true) }.disabled(!viewport.isTransformed)
// viewport.zoom(to: 2, animated: true), viewport.scale, viewport.snapshot (Codable, for @SceneStorage)
```

`MermaidView.zoomTo(scale, animated)`, `resetZoom(animated)`, `isTransformed` and `onViewportChange` (Android Views), and `MermaidUIView.zoom(to:animated:)`, `resetZoom(animated:)`, `isTransformed` and `onViewportChange` (UIKit) do the same on the views. With no state passed, the views keep their own. The rules: [Zoom from code](kotlin/merfolk-android/README.md#zoom-from-code).

## Streaming

For text that arrives in pieces (an LLM reply, say), pass the whole text so far each time with `isComplete` false, then true once it is all there. Only complete statements are drawn, the drawing changes only when a statement completes, and errors wait until the end, with the last good diagram kept on screen.

```kotlin
Mermaid(textSoFar, isComplete = done)          // Compose
view.setSource(textSoFar, isComplete = done)   // MermaidView
```

```swift
MermaidView(textSoFar, isComplete: done)        // SwiftUI
view.setSource(textSoFar, isComplete: done)     // MermaidUIView
```

Parsing and rendering run off the main thread, one render at a time; a newer text replaces any that is waiting, and a render that takes more than 2 seconds fails (`MF3012`) rather than leaving the view waiting. Before the first diagram the view reserves an estimated height. `onStateChange` (Android), `onMermaidStateChange` (SwiftUI) and `onStateChange` (UIKit) report the state: placeholder, ready, or failed with diagnostics.

In a list, give each row's view its message's id, so a recycled row never shows the previous message's diagram, even for a moment or behind an error; without one, a text that does not continue the previous one counts as a new diagram. The last good diagram is kept behind an error only for the same content.

```kotlin
Mermaid(message.text, isComplete = message.done, contentId = message.id)   // Compose
view.setSource(message.text, message.done, contentId = message.id)        // MermaidView
```

```swift
MermaidView(message.text, isComplete: message.done, contentID: message.id)  // SwiftUI
view.setSource(message.text, isComplete: message.done, contentID: message.id)  // MermaidUIView
```

## Taps, images and settings

A tap (or a screen reader's activation) gives a `MermaidTapEvent`: the `element` (its id, kind, family role such as `slice` or `message`, label, and `click` link or callback, which merfolk never opens or runs) and where it is in the view, `x`/`y` and `viewBounds` on Android, `location` and `viewFrame` on iOS, under the current zoom, ready to anchor a popup. Elements are clickable for screen readers only while there is a tap handler.

To draw a diagram with no view (a share sheet, a notification, a PDF), render it on a background thread, then draw it:

```kotlin
val diagram = MermaidDiagram.render(context, source, widthDp = 360.0)  // throws MermaidRenderException
val bitmap = diagram.toBitmap(context)                                    // or diagram.draw(canvas, context)
```

```swift
let diagram = try MermaidDiagram.render(source, width: 360)  // throws MermaidFailure
let image = diagram.image()                                   // or diagram.draw(in: cgContext)
```

`MermaidConfiguration` is the one place for process-wide settings: the core's `limits`, the scene cache's `cacheSize` and `clearCache()`, the `workBudget` of each render (50,000,000 units by default; each render also has a 2-second deadline), and `strings`, the words screen readers hear (`MermaidStrings`: the summary, such as "Pie chart, 3 slices", the failure text and the zoom actions), English by default. `MermaidOptions` carries what a view lays a diagram out for: the adaptation and the clock a Gantt chart's today line marks (`MermaidView.options`, `Mermaid(options = …)`, `MermaidUIView.options`, `.mermaidOptions(_:)`).

## Theming

One look for now (neo-lite, after Mermaid 12.2.0's neo look, in light and dark), set through `MermaidStyle`:

```kotlin
Mermaid(source, style = MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0))
view.style = MermaidStyle(drawBackground = false)
```

```swift
MermaidView(source).mermaidStyle(MermaidStyle(colorScheme: .dark, fontSize: 16))
view.style = MermaidStyle(font: .named("Avenir Next"))
```

`colorScheme` is automatic (follows the system), light or dark; switching it only repaints. `font` (system or a named font) and `fontSize` (scaled by the user's text size) change the layout. `drawBackground` fills the view with the theme's background colour.

Host colours go in `colors`, keyed by Mermaid's `themeVariables` names, with a colour for light and one for dark. They seed Mermaid's own theme derivation (a port of Mermaid 12.2.0 and its colour library, khroma), so setting `primaryColor` changes the colours derived from it as it would in Mermaid; changing them only repaints. A value that is not a colour is dropped with an `MF4001` warning and the default stays.

```kotlin
MermaidStyle(colors = mapOf(MermaidToken.PRIMARY_COLOR to MermaidColor(light = 0xFFE3F2FD.toInt(), dark = 0xFF0D47A1.toInt())))
```

```swift
MermaidStyle(colors: [.primaryColor: MermaidColor(light: .systemBlue, dark: .systemIndigo)])
```

Subgraphs take their outline and fill from Mermaid's 12-colour palette (`MermaidToken.borderColor(slot)` and `clusterFill(slot)`; in dark, `clusterBkg`). Mermaid's `themeVariables` in the source, `classDef` and `style` are not supported yet.

## Supported syntax

Flowcharts:

- Header: `flowchart` or `graph`, direction `TD`/`TB`, `BT`, `LR`, `RL`.
- Nodes: `A`, `A[rectangle]`, `A(round)`, `A([stadium])`, `A{diamond}`, `A((circle))`; quoted labels; `<br>` for a line break.
- Links: `-->`, `---`, `-.->`, `-.-`, `==>`, `===`, longer forms (`---->`), and labels as `-->|text|` or `-- text -->`.
- Chains (`A --> B --> C`), `;` or newlines between statements, `%%` comments.
- Subgraphs (`subgraph` … `end`, with titles, nesting, `direction` and edges to a subgraph).

Anything else, such as `classDef`, `style`, other shapes, `&`, or other diagram types, is reported with a diagnostic code. By default views parse leniently: an unsupported or broken statement is skipped with a warning and the rest is drawn. Codes and their meanings: [conformance/diagnostics.md](conformance/diagnostics.md). Exact behaviour, including where merfolk follows Mermaid 12.2.0's quirks: [conformance/README.md](conformance/README.md).

## Building from source

| | Command |
|---|---|
| Kotlin tests, lint, API check | `cd kotlin && ./gradlew check` |
| Kotlin to `~/.m2` | `cd kotlin && ./gradlew publishToMavenLocal` |
| Swift tests (macOS) | `swift test` |
| iOS Simulator build | `xcodebuild build -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator'` |
| Demo apps | `kotlin/demo` (Gradle module `:demo`), `swift/Demo/MerfolkDemo.xcodeproj` |

**Public API.** The public API is recorded in `kotlin/*/api/*.api` and `swift/api/*.swiftinterface`, and CI fails when the code no longer matches them, so every API change shows in review. After an intended change, run `cd kotlin && ./gradlew updateKotlinAbi` or `tools/swift-api-dump.sh --write` and commit the result. The Swift dump depends on the Xcode that made it (recorded in `swift/api/TOOLCHAIN`); the check skips with a warning under another Xcode.

Releasing: [docs/RELEASING.md](docs/RELEASING.md). Changes: [CHANGELOG.md](CHANGELOG.md).

## Design docs

- [Native architecture](docs/design/2026-11-16-native-architecture.md) (plan of record): Kotlin for Android and Swift for iOS; pipeline, text measurement, conformance corpus, host view API, caching, milestones
- [Architecture](docs/design/2026-11-01-architecture.md), [Layout strategy](docs/design/2026-11-01-layout-strategy.md), [Theming and look](docs/design/2026-11-01-theming-and-look.md), [Platform strategy](docs/design/2026-11-01-platform-strategy.md) (superseded), [Design review](docs/design/2026-11-10-design-review.md)
- Decisions: [`docs/decisions/`](docs/decisions/). Research notes: [`docs/research/`](docs/research/).

## License

Licensed under either of

- Apache License, Version 2.0 ([LICENSE-APACHE](LICENSE-APACHE) or <https://www.apache.org/licenses/LICENSE-2.0>)
- MIT license ([LICENSE-MIT](LICENSE-MIT) or <https://opensource.org/licenses/MIT>)

at your option.

### Contribution

Unless you explicitly state otherwise, any contribution intentionally submitted for inclusion in the work by you, as defined in the Apache-2.0 license, shall be dual licensed as above, without any additional terms or conditions.
