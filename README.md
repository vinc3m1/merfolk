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
| Android | API 24 (Android 7.0). Apps compile with `compileSdk` 35 or newer, Android Gradle plugin 8.6 or newer and Kotlin 2.1 or newer; Compose apps with Compose 1.11.4 (BOM 2026.06.01) or newer. An app at exactly these floors, R8 on, was built and run on API 24 and API 36, and CI builds one with R8 on every change ([`tools/floor-app`](tools/floor-app/check.sh)). No R8 or ProGuard rules are needed, and merfolk's Baseline Profile joins the app's by itself ([Compiled ahead of time](kotlin/merfolk-android/README.md#compiled-ahead-of-time)). |
| iOS | iOS 16. Swift tools 6.0; built and tested with Xcode 26.6 (CI) and 27.2. Apps in Swift 5 or Swift 6 language mode. `MerfolkCore` also builds for macOS 13 and Linux. |

**Android** (Gradle). Until 0.1.0 is on Maven Central, run `./gradlew publishToMavenLocal` in `kotlin/`, add `mavenLocal()`, and use version `0.1.0-SNAPSHOT` (what `kotlin/gradle.properties` sets) in place of `0.1.0` below.

```kotlin
dependencies {
    implementation("com.makeramen:merfolk-android:0.1.0") // MermaidView (Android Views)
    implementation("com.makeramen:merfolk-compose:0.1.0") // Mermaid() (Jetpack Compose)
}
```

`merfolk-core` (plain JVM: the parser, layout and scene, no dependencies beyond the Kotlin standard library) comes with them; `merfolk-android` also brings `androidx.core`, and at runtime only `androidx.profileinstaller`, which installs merfolk's Baseline Profile outside Google Play.

**iOS** (Swift Package Manager), from Xcode (File > Add Package Dependencies) or in `Package.swift`. Until 0.1.0 is tagged, use `branch: "main"`.

```swift
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),
// in your target:
.product(name: "MerfolkSwiftUI", package: "merfolk"), // MermaidView (SwiftUI)
.product(name: "MerfolkUIKit", package: "merfolk"),   // MermaidUIView (UIKit)
```

`MerfolkCore` (the parser, layout and scene, no UI) is a product too.

**What it adds to an app**, measured on 2026-11-28: about **+0.88 MB** to an Android release APK (R8 and resource shrinking on; a Compose app using `Mermaid()` and `MermaidView` against the same app without them: 1,580,826 against 699,193 bytes), and about **+5.0 MB** to an iOS app's stripped arm64 executable with `MerfolkCore`, 5.5 MB with `MerfolkUIKit` and 5.6 MB with `MerfolkSwiftUI` (`tools/size/ios-size.sh`). Every family is linked in; the size gates in CI keep these from growing unnoticed ([docs/testing.md](docs/testing.md), "Size gate").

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

In a `RecyclerView`, pass each message's id as the content id when you bind it, `view.setSource(message.text, message.done, contentId = message.id)`: a recycled row then never shows the previous message's diagram, not for a frame and not behind an error ("Streaming" below).

### SwiftUI

```swift
import MerfolkSwiftUI // brings MerfolkUIKit and MerfolkCore: MermaidStyle, MermaidTapEvent and the other shared types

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

In a table or collection view, pass each message's id as the content id when you configure the cell, `view.setSource(message.text, isComplete: message.done, contentID: message.id)`, as [docs/ios.md](docs/ios.md) does: a reused cell then never shows the previous message's diagram, not for a frame and not behind an error ("Streaming" below).

A view takes the diagram's size, scaled down to fit its width (never up) but not below readable text: a diagram too wide to read at the width pans sideways inside the view, and the view grows taller instead. Pinch zooms, double tap steps through the zoom levels, and a vertical drag scrolls the list around it. Which touches move the diagram is the zoom value's `gestures`: `MermaidGestures.PAN` keeps a wide diagram panning sideways with no zoom, and `MermaidZoom.FIXED` is a picture that never moves (Android: `zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.PAN)`; iOS: `view.zoom.gestures = .pan`, or `.mermaidZoom(MermaidZoom(gestures: .pan))` in SwiftUI); with `doubleTap` off, taps fire at once. For a diagram in a list that should always scroll with one finger, the zoom value's `pan` makes two fingers pan it and leaves every one-finger drag to the list (Android: `MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS)`; iOS: `view.zoom.pan = .twoFingers`, or `.mermaidZoom(MermaidZoom(pan: .twoFingers))` in SwiftUI). For a diagram on a screen of its own, the contain fit (`MermaidZoom.VIEWER`, `.viewer` on iOS: `view.zoom = .viewer`, `.mermaidZoom(.viewer)`) fills the view and draws a small diagram up to twice its size. Parsing and rendering run off the main thread. Only the work budget fails a diagram (`MF3004`, the same on every device, as `validate` says): a render that has not come back after a second shows a progress indicator and "Drawing…" in the placeholder (`MermaidState.Placeholder.isDrawing`, Swift `.placeholder(estimate:isDrawing:)`, and the views' `isDrawing`), and a backstop stops one after 30 seconds of its thread's CPU time (`MF3014`), work the budget did not count and a bug to report; `onStateChange` (Android, UIKit) and `onMermaidStateChange` (SwiftUI) report placeholder, ready, or failed with diagnostics. To zoom from code: `zoomTo(scale, animated)`, `resetZoom(animated)`, `isTransformed` and `onViewportChange` on `MermaidView`; `zoom(to:animated:)`, `resetZoom(animated:)`, `isTransformed` and `onViewportChange` on `MermaidUIView`; a hoisted `rememberMermaidViewportState()` (Compose) or `MermaidViewportState` (SwiftUI). To hand the zoom to another view (a row to a full-screen viewer and back), read a `MermaidViewportSnapshot` (the scale and the diagram point at the centre) and restore it there: `viewportSnapshot` and `restoreViewport` on `MermaidView` and `MermaidUIView`, `snapshot`, `restore` and `MermaidViewportState(restoring:)` on the Compose and SwiftUI states; on Android `snapshot.toBundle()` keeps one in saved state. To show a diagram you already have (the row's, in that viewer) with no render: `MermaidView.setDiagram(diagram)` on Android, Compose's `Mermaid(MermaidState.Ready(diagram))`, `MermaidUIView.setDiagram(_:contentID:)` and SwiftUI's `MermaidView(diagram:)`; it is ready on the frame it is set and draws exactly what the row drew.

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

From its first frame the view reserves a height: guessed from the source's text (its diagram type and how many statements it has, without parsing), then the parse's estimate, then the diagram's own. So a list opened on many diagrams lays out, and renders, only the rows that fit, and a row jumps less. One render runs at a time; a newer text replaces any that is waiting.

In a list, give each row's view its message's id, so a recycled row never shows the previous message's diagram, even for a moment or behind an error; without one, a text that does not continue the previous one counts as a new diagram. The last good diagram is kept behind an error only for the same content, so pass an id too where one document's text changes in the middle (an editor).

```kotlin
Mermaid(message.text, isComplete = message.done, contentId = message.id)   // Compose
view.setSource(message.text, message.done, contentId = message.id)        // MermaidView
```

```swift
MermaidView(message.text, isComplete: message.done, contentID: message.id)     // SwiftUI
view.setSource(message.text, isComplete: message.done, contentID: message.id)  // MermaidUIView
```

To draw the ```` ```mermaid ```` fences of a streamed Markdown message, split it with `MermaidMarkdown.split(text, isComplete)` in the core: Markdown text for your Markdown library, and for each fence its source, whether it has closed (its own `isComplete`), and an `index` that, with the message's id, is the view's content id. It reads fences as CommonMark does, in list items and block quotes too, and holds back a half-typed fence line ([design](docs/design/2026-11-30-markdown-fences.md)). The [recipes](docs/recipes/) show it with Markwon, mikepenz's multiplatform-markdown-renderer, MarkdownUI, Textual and Down.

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

### Long lists

Two settings for a long chat ([design](docs/design/2026-11-30-list-defaults.md)):

- **One screen-reader stop per diagram.** By default every element is a TalkBack or VoiceOver stop of its own. With `MermaidAccessibility.SUMMARY` (Swift `.summary`) the diagram is one stop, read as its summary, with "Open" (your `onBackgroundTap`, which can open the full-screen viewer, where the elements are), the long press and the zoom actions: `MermaidView.accessibility`, `Mermaid(accessibility = …)`, `MermaidUIView.accessibility`, `.mermaidAccessibility(.summary)`.
- **Prefetch.** `MermaidPrefetch.start(…)` lays out a diagram that is about to scroll into view, into the views' caches, so its row shows it on its first frame with no render. Give it the settings the rows' views have; it runs below the renders of the rows on screen and returns a handle to `cancel()`.

```kotlin
val prefetched = HashSet<String>()                      // message ids
recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
        val last = (rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        for (m in messages.subList(minOf(last + 1, messages.size), minOf(last + 5, messages.size))) {
            val source = m.diagram ?: continue
            if (prefetched.add(m.id)) MermaidPrefetch.start(rv.context, source, rowWidthDp, rowStyle, rowZoom)
        }
    }
})
```

```swift
// UICollectionViewDataSourcePrefetching
func collectionView(_ cv: UICollectionView, prefetchItemsAt indexPaths: [IndexPath]) {
    for ip in indexPaths {
        guard let source = messages[ip.item].diagram else { continue }
        prefetches[ip] = MermaidPrefetch.start(source, width: rowWidth, contentSizeCategory: cv.traitCollection.preferredContentSizeCategory, style: rowStyle)
    }
}
func collectionView(_ cv: UICollectionView, cancelPrefetchingForItemsAt indexPaths: [IndexPath]) {
    for ip in indexPaths { prefetches.removeValue(forKey: ip)?.cancel() }
}
```

A `LazyColumn` composes the items it prefetches itself, which renders them; for more ahead, start prefetches from the list's state (kotlin/merfolk-android/README.md shows how). The width is the row view's content width; any width in the same width class matches. The scene cache keeps 64 diagrams, so prefetch what is about to show, not a whole history.

### Taps, images and settings

A tap (or a screen reader's activation) gives a `MermaidTapEvent`: the `element` (its id, kind, family role such as `slice` or `message`, label, its `bounds` in the diagram, and `click` link or callback) and where it is in the view, `x`/`y` and `viewBounds`, under the current zoom, ready to anchor a popup: `viewBounds.toRectF()` for a `RectF` on Android, `toRect()` in Compose, and `event.viewFrame` (a `CGRect`) and `event.location` (a `CGPoint`) on iOS. Elements are clickable for screen readers only while there is a tap handler.

A tap that hits no element goes to `onBackgroundTap`, and a long press, on an element or on empty space, to `onLongPress` (properties of `MermaidView` and `MermaidUIView`, `Mermaid()` parameters, and SwiftUI's `.onMermaidBackgroundTap` and `.onMermaidLongPress`). Each gives a `MermaidPressEvent`: the `diagram` on screen, the `element` pressed (null, or nil, on empty space) and `x`, `y` and `viewBounds` as above. merfolk does nothing with them itself; they are how an app opens a diagram full screen when it is tapped, or offers to copy or share it when it is held:

```kotlin
// Compose: a tap opens the diagram full screen (the next section); a hold opens your menu.
Mermaid(source, onBackgroundTap = { open = it.diagram }, onLongPress = { menuOpen = true })
// Views: view.onBackgroundTap = { MermaidViewerDialog(context, it.diagram, source).show() }; view.onLongPress = { PopupMenu(context, view).apply { menu.add("Copy source"); menu.add("Share") }.show() }
```

```swift
// SwiftUI: a tap opens the diagram full screen (the next section); with no .onMermaidLongPress, the hold is .contextMenu's.
MermaidView(source)
    .onMermaidBackgroundTap { opened = Opened(diagram: $0.diagram) }
    .contextMenu { Button("Copy source") { UIPasteboard.general.string = source }; ShareLink(item: source) }
```

A tap on empty space waits for the double-tap timeout exactly when an element tap does (not with `doubleTap` off). A long press is detected only while something listens (`onLongPress`, or a long-clickable `MermaidView`), so with nothing listening a long hold stays a tap, and on iOS a cell's `UIContextMenuInteraction` or SwiftUI's `.contextMenu` keeps working; once one fires, the rest of that touch neither taps, pans nor scrolls the list. Neither fires on a placeholder or an error. On Android `MermaidView` calls `performClick()` after every tap and `performLongClick(x, y)` after a long press, so its click and long-click listeners, and a context menu registered on the view or its `RecyclerView`, work; a list row's own listeners do not hear touches on the diagram, which the view takes to hold the list back while it pans, so forward them: `view.onBackgroundTap = { row.performClick() }` ([kotlin/merfolk-android/README.md](kotlin/merfolk-android/README.md), "Taps, long presses and the row around the view").

To draw a diagram with no view (a share sheet, a notification, a PDF), render it, then draw it. `render` suspends (Kotlin) or is `async` (Swift) and is safe to call from the main thread: the work runs where the views render, with their caches (a diagram a view already shows, at the same width, style and text size, comes back at once) and their limits (`MermaidConfiguration.workBudget` and the 30-second backstop), and cancelling the coroutine or task stops it with nothing cached:

```kotlin
import com.makeramen.merfolk.android.*   // render, bitmap and draw are extensions there
import com.makeramen.merfolk.core.MermaidDiagram

// In a coroutine (lifecycleScope.launch { … }):
val diagram = MermaidDiagram.render(context, source, widthDp = 360.0)  // throws MermaidRenderException
val bitmap = diagram.bitmap(context)                                      // drawn off the main thread
// or diagram.draw(canvas, context) into a canvas of your own
```

```swift
// In a task (Task { … }, .task { … }):
let diagram = try await MermaidDiagram.render(source, width: 360)  // throws MermaidFailure
let image = await diagram.image()                                   // drawn off the main thread
// or diagram.draw(in: cgContext) into a context of your own
```

A cancelled render throws `CancellationException` on Android and a `MermaidFailure` whose `isCancelled` is true (`MF3005`) on iOS. On a background thread of your own, `MermaidDiagram.renderBlocking(…)` and `diagram.bitmapBlocking(…)` (Android; from Java, `MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)` and `MermaidDiagrams.bitmapBlocking(diagram, context)`) or `MermaidDiagram.renderSync(…)` and `diagram.imageSync(…)` (iOS) do the same work on that thread; never call them on the main thread (debug builds warn when you do).

`MermaidConfiguration` is the one place for process-wide settings: the core's `limits`, the scene cache's `cacheSize` and `clearCache()`, the `workBudget` of each render (`Control.DEFAULT_WORK_BUDGET`, 1,000,000 units by default, the one limit that fails a diagram: about 6 to 8 seconds of work on an A53-class Android phone and 1.5 on an iPhone 8, at least twenty times what the largest Mermaid-harvested or chat-sized diagram uses; raise it for larger diagrams on faster devices), and `strings`, the words screen readers hear (`MermaidStrings`: the summary, such as "Pie chart, 3 slices", the failure text, the zoom actions, the action that taps the diagram, "Open", and the full-screen viewer's buttons), English by default. `MermaidOptions` carries what a view lays a diagram out for: the adaptation and the clock a Gantt chart's today line marks (`MermaidView.options`, `Mermaid(options = …)`, `MermaidUIView.options`, `.mermaidOptions(_:)`).

### Full screen

Each UI module has a full-screen viewer: `MermaidViewer` in Compose and SwiftUI, `MermaidViewerController` in UIKit, and `MermaidViewerDialog` for Android Views (with `MermaidViewerView` for a screen or `DialogFragment` of your own). It shows the row's diagram as it is, with no new render, as large as fits up to twice its size (`MermaidZoom.VIEWER`), under a bar in the diagram's own colours: close, copy source (when you pass the source) and share (when you give it a share action). It starts from the row's zoom and hands its own back when it closes, however it was closed. With `asAuthored` and the source it lays the diagram out again as written, for a diagram the row adapted to its width; it then starts at its fit and hands nothing back. It is a view, not a screen: you present it.

```kotlin
val row = rememberMermaidViewportState()
var open by remember { mutableStateOf<MermaidDiagram?>(null) }
Mermaid(message.text, isComplete = message.done, contentId = message.id, viewportState = row, onBackgroundTap = { open = it.diagram })
open?.let { diagram ->
    val viewer = remember(diagram) { MermaidViewportState(restoring = row.snapshot) }
    val close = { viewer.snapshot?.let(row::restore) ?: row.resetZoom(); open = null }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MermaidViewer(diagram, onClose = close, source = message.text, viewportState = viewer)
    }
}
```

```swift
struct Opened: Identifiable { let id = UUID(); let diagram: MermaidDiagram }
@StateObject private var row = MermaidViewportState()
@State private var opened: Opened?
@State private var viewer = MermaidViewportState()

MermaidView(message.text, contentID: message.id, viewport: row)
    .onMermaidBackgroundTap { viewer = MermaidViewportState(restoring: row.snapshot); opened = Opened(diagram: $0.diagram) }
    .fullScreenCover(item: $opened, onDismiss: { if let s = viewer.snapshot { row.restore(s) } else { row.resetZoom() } }) { opened in
        MermaidViewer(opened.diagram, source: message.text, viewport: viewer) { _ in ShareLink(item: message.text) }
    }
```

The Android Views and UIKit spellings, and how the Android dialog survives a rotation, are in [kotlin/merfolk-android/README.md](kotlin/merfolk-android/README.md) and [docs/ios.md](docs/ios.md), "Full screen". The buttons' labels are `MermaidStrings.close`, `copySource` and `share`.

## Theming

One look, neo-lite, in light and dark, set through `MermaidStyle`:

```kotlin
Mermaid(source, style = MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0))
view.style = MermaidStyle(drawBackground = false)
```

```swift
MermaidView(source).mermaidStyle(MermaidStyle(colorScheme: .dark, fontSize: 16))
view.style = MermaidStyle(font: .named("Avenir Next"))
```

`colorScheme` is automatic (follows the system), light or dark; switching it only repaints. `font` (the system font or a named one) and `fontSize` (scaled by the user's text size) change the layout. `drawBackground` fills the view with the theme's background colour.

The style, options and zoom values hold no platform type, so they live in the cores: on iOS in `MerfolkCore`, which `MerfolkUIKit` and `MerfolkSwiftUI` re-export, so `import MerfolkSwiftUI` or `import MerfolkUIKit` is still the one import; on Android, `import com.makeramen.merfolk.core.MermaidStyle` (and `MermaidColorScheme`, `MermaidToken`, `MermaidColor`, `MermaidFont`, `MermaidOptions`, `MermaidZoom`, and what the views give back: `MermaidState`, `MermaidDiagram`, `MermaidElement`, `MermaidTapEvent`, `MermaidViewport` and the rest of that family; merfolk-android brings merfolk-core in). What needs an Android type stays in merfolk-android as extensions, which `import com.makeramen.merfolk.android.*` brings in: drawing and rendering a diagram, `style.isDark(configuration)`, `bounds.toRectF()`. A font is a name on both platforms. iOS finds `.named(_:)` among the app's and the system's fonts; on Android, register the typeface once at app start and name it in the style:

```kotlin
MermaidConfiguration.registerFont("Inter", ResourcesCompat.getFont(context, R.font.inter)!!)
Mermaid(source, style = MermaidStyle(font = MermaidFont.Named("Inter")))
```

Host colours go in `colors`, keyed by Mermaid's `themeVariables` names, with a colour for light and one for dark (and, optionally, for each with increased contrast). They seed a port of Mermaid's own theme derivation, so a derived colour follows the ones it comes from as it would in Mermaid; changing them only repaints. To recolour flowchart nodes, set `mainBkg` and `nodeBorder`: setting `primaryColor` alone does not, in Mermaid either, because Mermaid's default theme sets those two itself (`primaryColor` still seeds the colours Mermaid derives from it, such as `secondaryColor`, `tertiaryColor` and `primaryBorderColor`). A value that is not a colour is dropped with an `MF4001` warning, and a debug build logs a token no diagram family reads (a misspelt name, or one such as `git0` that the default theme does not use).

```kotlin
val brand = MermaidColor(light = 0xFFE3F2FD.toInt(), dark = 0xFF0D47A1.toInt())
val outline = MermaidColor(light = 0xFF1565C0.toInt(), dark = 0xFF90CAF9.toInt())
MermaidStyle(colors = mapOf(MermaidToken.MAIN_BKG to brand, MermaidToken.NODE_BORDER to outline))
```

```swift
MermaidStyle(colors: [.mainBkg: MermaidColor(light: .systemBlue.withAlphaComponent(0.12), dark: .systemIndigo), .nodeBorder: MermaidColor(.systemBlue)])
```

Which token paints what, by family (Kotlin constant, Swift `.camelCase` of it; any other `themeVariables` name works as `MermaidToken("name")`):

| Family | Tokens |
|---|---|
| Every family | `BACKGROUND` (behind the diagram), `LINE_COLOR` (edges, arrows), `TEXT_COLOR` (text outside shapes), `TITLE_COLOR`, `SHADOW_COLOR` (transparent turns the shadow off) |
| Flowchart, state, class, ER, block, requirement | `MAIN_BKG` (node fill), `NODE_BORDER`, `NODE_TEXT_COLOR`, `EDGE_LABEL_BACKGROUND`; subgraphs `clusterFill(slot)` (light) and `CLUSTER_BKG` (dark), outlines `borderColor(slot)` |
| Sequence | `ACTOR_BKG` (dark; light participants take `clusterFill(slot)`), `ACTOR_BORDER`, `ACTOR_TEXT_COLOR`, `ACTOR_LINE_COLOR`, `SIGNAL_COLOR`, `SIGNAL_TEXT_COLOR`, `NOTE_BKG_COLOR`, `NOTE_BORDER_COLOR`, `NOTE_TEXT_COLOR`, `LABEL_BOX_BKG_COLOR`, `LOOP_TEXT_COLOR`, `SEQUENCE_NUMBER_COLOR` |
| Pie | `pie(1)` to `pie(12)` (the slices), `PIE_STROKE_COLOR`, `PIE_OUTER_STROKE_COLOR`, `PIE_TITLE_TEXT_COLOR`, `PIE_SECTION_TEXT_COLOR`, `PIE_LEGEND_TEXT_COLOR` |
| Gantt | `TASK_BKG_COLOR`, `TASK_BORDER_COLOR`, `TASK_TEXT_COLOR`, `ACTIVE_TASK_BKG_COLOR`, `DONE_TASK_BKG_COLOR`, `CRIT_BKG_COLOR`, `CRIT_BORDER_COLOR`, `SECTION_BKG_COLOR`, `TODAY_LINE_COLOR` |
| Git graph | `gitBranch(slot)` (the same token as `borderColor(slot)`: Mermaid's default theme colours branches from that palette, so the classic `git0` to `git7` change nothing) |
| Mindmap, timeline, others | Mermaid's own names (`cScale0`…, `quadrant1Fill`…, `xyChart.titleColor`…), as `MermaidToken("name")` |

**One-line palettes.** iOS: `.mermaidStyle(.system)` (or `MermaidStyle.system(accent: brandColor)`) draws with UIKit's semantic colours, light, dark and with Increase Contrast. Compose: copy the [Material 3 recipe](docs/recipes/android-material3.md), then `CompositionLocalProvider(LocalMermaidStyle provides MermaidStyle.fromMaterial3(lightScheme, darkScheme))` styles every diagram on the screen; `LocalMermaidDarkTheme provides darkTheme` makes the automatic scheme follow an app's own dark setting. Fonts: `MermaidFont(uiFont)` on iOS, `rememberMermaidFont("Inter", fontFamily)` in Compose, `MermaidFont.of("Inter", typeface)` with Android Views.

**What a diagram's source may change.** A diagram's own `themeVariables`, `classDef`, `style` and `linkStyle` draw over the theme, as in Mermaid. For text a model wrote, `sourceStyles` limits that (a layout input; [design](docs/design/2026-11-30-host-styling.md)):

| `sourceStyles` | The source's `themeVariables` | Its element styles' colours (`fill`, `stroke`, `color`; C4, quadrant, sequence `rect` colours) | Its other styles (`font-size`, `font-weight`, dashes, widths) |
|---|---|---|---|
| `ALL` (default) | yes | yes | yes |
| `THEME_FROM_HOST` | sizes only, no colours | yes | yes |
| `COLORS_FROM_HOST` | sizes only, no colours | no | yes |
| `NONE` | no | no | no |

Two floors keep a hostile or careless source readable. `minFontSize` (0, off) is the smallest text size a source may set: with `minFontSize = 11.0`, `style A font-size:1px` draws at 11 points. `contrast` (`AUTOMATIC`, `STANDARD`, `HIGH`) turns on the contrast floor: text is drawn at least 4.5:1 against what is behind it, and outlines and lines at least 3:1, a colour that falls short moved toward black or white, so `style A fill:#fff,color:#fff` draws grey text on white. `AUTOMATIC`, the default, turns it on with the system's Increase Contrast (iOS) or high-contrast setting (Android 14 and later), with the high-contrast variants of your colours. A repaint.

```kotlin
// A chat app showing a model's diagrams: its own colours, readable text.
MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST, contrast = MermaidContrast.HIGH, minFontSize = 11.0)
```

```swift
MermaidStyle(sourceStyles: .colorsFromHost, contrast: .high, minFontSize: 11)
```

## Accessibility

- Every element (node, edge, participant, slice, bar…) is an accessibility element with its label, in reading order, for TalkBack and VoiceOver, with bounds that follow pan and zoom; focusing one pans it into view (Android Views, UIKit and SwiftUI).
- For list rows, `MermaidAccessibility.SUMMARY` (`.summary`) makes each diagram one stop instead: its summary, with "Open" (`onBackgroundTap`), the long press and the zoom actions, and no element children; the viewer it opens has the elements ("Long lists" above).
- A diagram that overflows its view is scrollable by the screen reader's scroll actions whatever its gestures, and has **Zoom in** and **Zoom out** actions while its gestures zoom (`PAN_AND_ZOOM`, the default).
- Taps on empty space and long presses reach screen readers too, only while something listens: on Android the diagram itself is clickable ("Open", `MermaidStrings.backgroundTapAction`) with `onBackgroundTap`, and the diagram and every element are long-clickable with `onLongPress`; TalkBack still stops on each element and reads the summary once. On iOS every element has an "Open" action with `onBackgroundTap` (there is no empty space for VoiceOver to activate), and double-tap-and-hold on an element is a long press there.
- `fontSize` scales with the user's text size, and the readable fit keeps body text at 11 sp or pt or more.
- The whole diagram is announced by its `accTitle` (or frontmatter `title`), else a summary, with its `accDescr` as the description.
- Without an `accTitle`, the summary is the family's own ("Pie chart, 3 slices", "Sequence diagram, 2 participants, 2 messages, 1 note"), and TalkBack hears each element's role (`slice`, `message`, `transition`; `link` for an element with a `click` link). Compose, which has no role description, puts the role after the label ("Dogs, slice"). iOS has no role descriptions: VoiceOver hears the label, and the button or link trait while there is a tap handler.
- Every word is English by default and replaceable: `MermaidConfiguration.strings` (`MermaidStrings`) has the summary, the role descriptions (Android), the failure text, the zoom actions, the action that taps the diagram ("Open") and the page-scroll announcement (iOS).
- VoiceOver keeps its place across updates: an element still there after a render (a streamed diagram, a resize) keeps its accessibility element and its focus.

## Checking a diagram before it reaches the phone

A model's diagram can be checked on a server, in a CI step or inside an agent's loop before any phone sees it. `validate` answers in one call what the phone will do with a source, and why, from the cores alone (plain JVM with the Kotlin standard library, or `MerfolkCore`, which builds on Linux):

```kotlin
val v = Merfolk().validate(source)   // never throws
v.verdict              // DRAWS, DRAWS_WITH_WARNINGS or FAILS: what the views would show
v.mermaidAccepts       // the strict parse: on Mermaid's own corpus, never true where Mermaid 12.2.0 rejects it
v.mermaidDiagramType   // Mermaid's id, as mermaid.parse gives it: "flowchart-v2", "sequence", …
v.diagnostics          // each with its code, severity (an error where Mermaid rejects it), range, phase and a fix hint
v.toJson()             // one line of JSON, diagnostics shaped like the Language Server Protocol's
v.toPromptText()       // the same as plain text, for a model to read
```

```swift
let v = Merfolk().validate(source)
if v.verdict == .fails || !v.mermaidAccepts { reply(v.toPromptText()) }
```

- **A server gate**: pass a diagram on when `verdict` is not `FAILS`; add `mermaidAccepts` when web clients on Mermaid 12.2.0 will show it too. Strict acceptance turns away a few things Mermaid accepts (merfolk's limits, diagram types it does not draw), never the other way round on the harvested corpus.
- **An agent loop**: give the model `toPromptText()` and let it try again. Each diagnostic shows the line, a caret under the problem and, for the mistakes models make most, a hint with the fix: quote a label with `(` or `[`, `End` for an `end` id, remove a code fence or the prose before the header, did you mean `flowchart`, straight quotes for smart ones, a colon for a flowchart-style label in a sequence message, `#59;` for a semicolon in a message's text.

  ```
  fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)

  error MF1003 (parse) at line 2, column 9: Expected ']', found '('
    2 |   A[foo (bar)] --> B
      |         ^
    hint: Put the label in double quotes: A["foo (bar)"]
  ```

- **The command line**, for a shell, CI or an MCP tool: `merfolk check [--json] [--strict] [file ...]` reads files or standard input. `--json` prints one line per input; `--strict` also fails what Mermaid rejects. The exit status is the worst over the inputs: 0 draws, 1 draws with warnings, 2 fails, 64 a usage error, 66 an input that cannot be read. The Kotlin build is one self-contained jar (`cd kotlin && ./gradlew :merfolk-cli:cliJar`, then `java -jar merfolk-cli/build/libs/merfolk-cli.jar check diagram.mmd`); the Swift one runs on macOS and Linux (`swift run MerfolkCLI check diagram.mmd`). Both print the same bytes.

`validate` lays the diagram out with a deterministic test measurer and the views' work budget, the one limit that fails a diagram in a view, so its verdict is the phone's on every device (real fonts wrap labels a little differently). `workUsed` (JSON `"workUsed"`) is the units the render used, and past a quarter of the budget (250,000 units by default) `MF5003` warns that a larger diagram like it may be too complex to draw. It also warns of what merfolk reads but does not draw, such as icons (`MF2009`), and of a stray code fence drawn as a node (`MF5001`). Each code's entry is in [conformance/diagnostics.md](conformance/diagnostics.md); the design is in [docs/design/2026-11-29-validation.md](docs/design/2026-11-29-validation.md).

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
