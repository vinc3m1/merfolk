# merfolk on iOS

How to use merfolk's Swift package in an iOS app: the SwiftUI `MermaidView`, the UIKit `MermaidUIView`, images drawn without a view, and `MerfolkCore` without a view.

The behaviour (fit, pan and zoom, streaming, adaptation) is the same as on Android. [The Android guide](android.md) has the full rules, and [the pan and zoom design](design/2026-11-21-pan-and-zoom.md) the iOS details. Colours, tokens and what a diagram's source may change are in [docs/theming.md](theming.md).

Every snippet here was compiled against the package on 2026-11-27 (Xcode 27.2, iOS Simulator); the images section's on 2026-11-28. The link snippet in "Taps and links" came from the top-level README on 2026-12-09 and was not compiled with them.

## Install

iOS 16 or newer; Swift tools 6.0 (Xcode 26.6 or newer); apps in Swift 5 or Swift 6 language mode.

```swift
// Package.swift, or File > Add Package Dependencies in Xcode
.package(url: "https://github.com/vinc3m1/merfolk", from: "0.1.0"),

.target(name: "App", dependencies: [
    .product(name: "MerfolkSwiftUI", package: "merfolk"), // MermaidView (SwiftUI); brings MerfolkUIKit
    .product(name: "MerfolkUIKit", package: "merfolk"),   // MermaidUIView, MermaidTapEvent, MermaidState; brings MerfolkCore
]),
```

| Product | What | Adds to an app (arm64, stripped) |
|---|---|---|
| `MerfolkCore` | parser, layout, scene; no UI; also macOS 13 and Linux | about 5.0 MB |
| `MerfolkUIKit` | `MermaidUIView`, CoreText measurement and the CoreGraphics renderer | about 5.5 MB with the core |
| `MerfolkSwiftUI` | `MermaidView` | about 5.6 MB with both |

App Store builds need nothing more: no resources, no entitlements, no network.

One import is enough: `MerfolkSwiftUI` re-exports `MerfolkUIKit`, which re-exports `MerfolkCore`, where the values the views take and give back live (`MermaidStyle`, `MermaidOptions`, `MermaidFit`, `MermaidFailure` and the types they use), so the same values serve a later view on another platform. A module-qualified name is `MerfolkCore.MermaidStyle`.

## SwiftUI

```swift
import MerfolkSwiftUI

MermaidView("flowchart LR\n  A --> B")
```

`MermaidView` takes the diagram's height for the width it is offered. So put it in a `VStack`, `List` or `ScrollView`, and give it the width.

To keep a tall diagram to a height, write `.mermaidMaxHeight(200)`: the view is at most 200 points tall, and the diagram pans inside it. A plain `.frame(height: 200)` does not cap the view, and a tall diagram draws past the frame. SwiftUI gives a frame's height and a stack's or list row's share in the same form, so the view cannot tell them apart, and a list row needs the diagram's whole height. The contain fit (`.mermaidZoom(.viewer)`, below) is the exception: it fills the frame.

The modifiers apply to every `MermaidView` inside them, like other SwiftUI environment values:

```swift
struct ReplyDiagram: View {
    let textSoFar: String
    let done: Bool

    var body: some View {
        MermaidView(textSoFar, isComplete: done) { estimatedHeight in
            RoundedRectangle(cornerRadius: 8)
                .fill(.quaternary)
                .frame(height: estimatedHeight)
        } error: { failure in
            Text(failure.message)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
        .mermaidStyle(MermaidStyle(fontSize: 15))
        .mermaidZoom(MermaidZoom(minTextSize: 12, maxScale: 3))
        .mermaidOptions(MermaidOptions(adaptation: .adaptive))
        .onMermaidStateChange { state in
            if case .ready(let diagram) = state, diagram.isPartial == false {
                print("drawn:", diagram.elements.count, "elements")
            }
        }
    }
}
```

| Modifier | Default | |
|---|---|---|
| `mermaidStyle(_:)` | neo-lite, following the system's light or dark | colours, font, size, background ([Light, dark, contrast and Dynamic Type](#light-dark-contrast-and-dynamic-type), [docs/theming.md](theming.md)) |
| `mermaidZoom(_:)` | `.inline` | one `MermaidZoom`: the fit, the readable text size, which gestures move the diagram, the double tap and the largest zoom (below); an inner `.mermaidZoom` replaces an outer one whole |
| `mermaidMaxHeight(_:)` | nil, no cap | the most the view's height may be; a taller diagram pans inside (with `.contain`, it fits whole) |
| `mermaidAccessibility(_:)` | `.elements` | how VoiceOver meets the diagram: every element an element of its own, or with `.summary` the diagram one element, with "Open" and the zoom actions (Long lists, below) |
| `mermaidOptions(_:)` | `MermaidOptions()` | `adaptation`: `.adaptive`; `.asAuthored` lays the diagram out as written, `.transcript` lists a sequence diagram's messages. `now`: the time for a Gantt chart's today line, in milliseconds since 1970 (`MermaidOptions(now: Date())` takes a `Date`), nil for none; merfolk never reads the clock. `timeZoneID`: the IANA zone it is read in, nil for the device's when the view renders; an unknown id is UTC |
| `onMermaidTap(_:)` | | a tapped element (id, kind, role, label, and a `click` link or callback as data), the tap's `x` and `y` and the element's `viewBounds` in the view (`location` and `viewFrame` as `CGPoint` and `CGRect`) |
| `onMermaidBackgroundTap(_:)` | | a tap on empty space: a `MermaidPressEvent` with the `diagram` and no element (Taps and long presses, below) |
| `onMermaidLongPress(_:)` | | a long press, on an element (the event's `element`) or on empty space; without it the view has no long press of its own, so a `.contextMenu` works |
| `onMermaidStateChange(_:)` | | placeholder, ready, or failed with diagnostics and the last good diagram |
| `onMermaidViewportChange(_:)` | | where the diagram settled after a pan or zoom |

`MermaidZoom` is the same value as on Android, with presets: `.inline` (the default: the readable fit, pan and zoom, double tap on), `.fixed` (fit width, no gestures, no double tap: a picture, and the list always scrolls) and `.viewer` (the contain fit with pan and zoom, for a full-screen viewer), all three panning with one finger. Its fields:

| Field | Default | |
|---|---|---|
| `fit` | `.readable` | `.width` fits the whole diagram to the width however small; `.readable` stops at `minTextSize` and pans the rest; `.contain`, for a diagram on a screen of its own, fills a finite proposed size (a full-screen cover, `.frame(width:height:)`) with the diagram as large as fits, up to 2x and `maxScale`, and in a list or `ScrollView` takes the height of the diagram contained in the width |
| `minTextSize` | 11 pt | the smallest label size the readable fit rests at, scaled by Dynamic Type with the labels |
| `gestures` | `.panAndZoom` | `.panAndZoom`: pinch, double tap, pan and the VoiceOver zoom actions. `.pan`: a diagram larger than the view pans, and nothing zooms (a list row that should not zoom but must not cut a wide chart off). `.none`: no touch moves the diagram, and every drag goes to the list |
| `pan` | `.oneFinger` | `.oneFinger`: a sideways drag pans a wide diagram, and an up or down drag a zoomed one until its edge; other drags go to the list. `.twoFingers`: every one-finger drag goes to the list, whatever its direction, and two fingers pan (and pinch, with `.panAndZoom`); below. Ignored with `.none` |
| `doubleTap` | true | with `.panAndZoom`, a double tap zooms and a single tap waits for it to fail; false (or other gestures), and taps fire at once |
| `maxScale` | 4 | the largest pinch, double-tap or code zoom, relative to the natural size |

Which zoom to write:

```swift
.mermaidZoom(.inline)                              // the default: pan and zoom, for list rows
.mermaidZoom(MermaidZoom(gestures: .pan))          // a row that pans a wide diagram but never zooms
.mermaidZoom(MermaidZoom(pan: .twoFingers))        // two fingers pan; one finger always scrolls the list
.mermaidZoom(.fixed)                               // a thumbnail: never moves, the list always scrolls
.mermaidZoom(.viewer)                              // a full-screen cover
```

Whatever the gestures, VoiceOver's three-finger scroll and its focus pan a diagram larger than the view. A new fit, or narrower gestures (`.panAndZoom` to `.pan` or `.none`, `.pan` to `.none`), returns to the initial fit.

New content while a finger is down ends that touch's gesture: the rest of it neither pans, zooms nor taps, and the new diagram stays at its initial fit until the next finger down. New content here is a new content id, a source that does not continue the last, a given diagram from other content, or the diagram gone to a placeholder or an error. A new fit, or new `gestures`, `pan` or `doubleTap`, does the same. A stream of the same content that grows keeps the drag. (The rule is "New content under a finger" in [the Android guide's Gestures](android.md#gestures).)

**Two fingers** (`.mermaidZoom(MermaidZoom(pan: .twoFingers))`, `view.zoom.pan = .twoFingers`): the scroll view's pan recognizer needs two touches (`minimumNumberOfTouches = 2`), so one finger always scrolls the list, and a two-finger drag is the diagram's whichever way it goes: while two or more touches are down, all of them on the diagram, the view holds an enclosing scroll view's pan back (in `gestureRecognizerShouldBegin`, as `UISlider` holds a scroll view back from its thumb). Taps, the double tap, long presses and VoiceOver's scrolling are as with one finger. Two things to know:

- **A second finger that lands late.** The list's pan begins once its first finger has moved past UIKit's touch slop (10 pt); the list then keeps the drag when a second finger joins, as a `RecyclerView` does on Android (a Compose `LazyColumn` hands it to the diagram instead: [the Android guide's Gestures](android.md#gestures), "Two fingers"). Fingers that land together, or a first finger that waits for the second, pan the diagram. Measured with real two-finger touches on iPhone 17 Pro and iPad Pro 11-inch simulators, iOS 26.2 (the demo's `MerfolkDemoTwoFingerUITests`: a 150 pt drag over 400 ms, 375 pt/s, slowing to a stop over its last 4 pt, on a wide row zoomed to twice its natural size, the second finger landing 0, 50 and 100 ms after the first), the same in a `UITableView` of `MermaidUIView` and in a collection view list of SwiftUI `MermaidView`, on both:

  | First finger | Second finger | What moves |
  |---|---|---|
  | still until the second lands | 0, 50 or 100 ms later | the diagram, 134 to 140 pt (the drag less the slop, or as far as the diagram's edge); the list stays |
  | moving up | with it (0 ms) | the diagram, 136 to 138 pt; the list stays |
  | moving up | 50 or 100 ms later (19 or 38 pt on) | the list, by the whole touch less the slop: 159 and 178 pt; the diagram does not move |
  | moving sideways | 0, 50 or 100 ms later | the diagram, 122 to 140, 154, and 172 to 178 pt (a pan that begins late counts the first finger's way too); a vertical list never takes a sideways drag |

  One finger never moves the diagram, whatever its direction: a 150 pt drag up or down scrolls the list 140 pt (the drag less the slop), a diagonal one by its vertical part, a sideways one nothing. Two fingers pan by their drag less the slop, every way, and a pinch zooms; the list stays still. (Until 2026-12-01 the drags held still before lifting, which in the simulator does not stop a scroll view's momentum: the collection view's list then went on to 280 and 305 pt, and on an iPad the diagram went on too, and the tests failed there.)
- **On an iPad a two-finger drag is only a pan.** On an iPhone, UIKit's scroll view begins its pinch as well for two fingers moving together, and a pinch ends where the fingers lift; on an iPad it does not, so a quick two-finger drag carries on after the fingers lift, as any one-finger drag in a scroll view does. A pinch zooms on both, but an iPad's begins to zoom only once the fingers have spread some way: on the simulator, fingers 10 pt apart spreading to 34 zoomed 1.1 times, 30 pt apart spreading to 90 zoomed 1.7 times, and XCUITest's `pinch(withScale:velocity:)`, whose fingers start 8 pt apart and end 22 pt apart, zoomed nothing (on an iPhone it zoomed 1.7 times). Fingers on a screen are never that close; the demo's UI tests pinch with fingers 80 pt apart.
- **iPad trackpad and mouse.** Scrolling with a trackpad or a mouse wheel reaches the scroll view's pan recognizer with no touches, and `minimumNumberOfTouches` does not hold it back: the one-finger rules decide, as with `.oneFinger`. A sideways scroll pans a diagram wider than the view, an up or down scroll pans a zoomed one, and at the initial fit an up or down scroll is the list's; never both. Checked on an iPad Pro 11-inch simulator, iOS 26.2, with XCUITest's `scroll(byDeltaX:deltaY:)` in the table and the SwiftUI list (`testIPadTrackpadScrollingFollowsTheOneFingerRules`, run on an iPad simulator only). There about one scroll in three moved nothing at all, and the rest carried on with momentum (a 40 pt scroll moved the list 400 to 950 pt, or the diagram most of the way to its edge), so how far a scroll goes is not checked. Not tried with a real trackpad.

Zoom from code, and the zoom kept across launches through the `Codable` `snapshot`:

```swift
struct ZoomableDiagram: View {
    let source: String
    @StateObject private var viewport = MermaidViewportState()

    var body: some View {
        VStack {
            MermaidView(source, viewport: viewport)
            Button("Reset zoom") { viewport.resetZoom(animated: true) }
                .disabled(!viewport.isTransformed)
        }
    }
}
```

A zoom or a restore asked before the diagram is on screen waits for it, and ends as the same calls on the laid-out view do. A restore and then a zoom put the snapshot back, its centre clamped to the edges at its scale, and zoom about where that left the centre.

One asked while the view is still being sized (a list row shows its diagram at the placeholder's height, then takes its own) is applied again at each new size until the first gesture, a zoom from the initial fit there. So it ends where the same call asked at the final size would: there is no need to wait for the row's height before zooming. The same holds for `MermaidUIView`.

A zoom, a restore or a reset from code (also one that changes nothing, as a zoom to the scale the view is at), and new content, stop a fling where it is, so the diagram ends where they put it.

While no diagram shows through the state (no view shows it, a list row scrolled off, or its view has none yet), `viewport` is nil (from the turn after its view goes) and `isTransformed`, `scale` and `snapshot` say what the state holds for the next diagram: a fresh `MermaidViewportState(restoring:)` is transformed at the snapshot's scale, a zoom or a restore asked with no view shows at once, and a reset holds nothing.

A zoom or a restore asked in the same action as a new source (`source = b` and `viewport.restore(saved[b])`) is for the new diagram, as `setSource` and then `restoreViewport` are on `MermaidUIView`: in a `VStack`, in a `List` row whose view the list reuses, and in a view made again for the new source (`.id(source)`), whose old view then reports nothing more. Each call brings an update of the view, and one that update has seen stays with the content it was asked on, as does one asked while the view is out of a window, where SwiftUI updates it only once it is back.

A diagram you already have (a row's, in a full-screen viewer; one from `MermaidDiagram.render`) is shown with no render by `MermaidView(diagram:contentID:viewport:)`: ready on its first frame, with no placeholder, drawn as it was laid out (the style's colours and background apply; its font, size, the proposed width and the adaptation do not, so give it the style it was rendered with) and from its own CoreText lines, so it draws exactly what the row drew. The row's zoom goes with it through a snapshot, and comes back when the viewer closes: `MermaidViewer` does both ("Full screen", below).

## UIKit

```swift
import MerfolkUIKit

let view = MermaidUIView()
view.setSource("sequenceDiagram\n  Alice->>Bob: Hello")
view.onTap = { event in print("tapped", event.id) }
view.onBackgroundTap = { event in print("tapped the diagram") }
view.onLongPress = { event in print("held", event.element?.id ?? "empty space") }
view.onStateChange = { state in print(state) }
```

`MermaidUIView` sizes itself with `intrinsicContentSize` (the diagram's height for its current width), so it works with Auto Layout and self-sizing table and collection view cells. In a table:

- **Set `selfSizingInvalidation` to `.enabledIncludingConstraints`** (iOS 16). When a diagram's height changes (it finished rendering, or a streamed diagram grew), the table then sizes the row again by itself.
- **Do not call `performBatchUpdates` from `onStateChange`.** It is called inside `setSource`, so inside `cellForRowAt`, where UIKit reports an internal inconsistency and the table jumps.
- **Pin the view's bottom at most to the content view's bottom margin**, not equal to it. A plain table's self-sizing row also holds its separator (1 point on iOS 26.2) below the height the content asks for, and the content view spans the whole row. So a view pinned to the bottom grows by that point, and is taller than its diagram (178 points around a diagram 176.8 tall on a 2x iPad, 177.7 on a 3x iPhone).
- **Pass the message's id as the content id.** A reused cell given a different message drops the previous diagram at once (its accessibility elements and tap targets too) and shows the new one's placeholder. It keeps nothing of it behind an error. The updates of one streaming message keep their diagram.

```swift
tableView.rowHeight = UITableView.automaticDimension
tableView.selfSizingInvalidation = .enabledIncludingConstraints  // a row follows its diagram's height

final class DiagramCell: UITableViewCell {
    private let diagram = MermaidUIView()

    override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
        super.init(style: style, reuseIdentifier: reuseIdentifier)
        install(diagram)
    }

    required init?(coder: NSCoder) { nil }

    /// Call with the whole text so far on every update of message `id`: from `cellForRowAt`, which
    /// `tableView.reconfigureRows(at:)` calls again for a streamed update of a row on screen.
    func show(id: AnyHashable, source: String, isComplete: Bool) {
        // A different id is new content: nothing of the previous message stays on screen.
        diagram.setSource(source, isComplete: isComplete, contentID: id)
    }

    private func install(_ view: MermaidUIView) {
        view.translatesAutoresizingMaskIntoConstraints = false
        contentView.addSubview(view)
        NSLayoutConstraint.activate([
            view.leadingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.leadingAnchor),
            view.trailingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.trailingAnchor),
            view.topAnchor.constraint(equalTo: contentView.layoutMarginsGuide.topAnchor),
            // At most: the row also holds the table's separator, which would stretch the view.
            view.bottomAnchor.constraint(lessThanOrEqualTo: contentView.layoutMarginsGuide.bottomAnchor),
        ])
    }
}
```

SwiftUI's `MermaidView` in UIKit cells: `UIHostingConfiguration` (iOS 16) sizes the cell by itself.

With a `UIHostingController` in the cell instead (`sizingOptions = .intrinsicContentSize`, its view pinned to the content view), call `host.view.invalidateIntrinsicContentSize()` each time you set `rootView`. The hosting view tells Auto Layout of the new size only at its next layout, after the table has measured the cell. Without the call, a reused cell is measured at the height of the row it showed last, then sized again once on screen, moving the rows below it.

The properties match the SwiftUI modifiers:

- to set: `style`, `zoom` (a `MermaidZoom`: `view.zoom = .fixed`, `view.zoom.gestures = .pan`, `view.zoom.pan = .twoFingers`, `view.zoom.maxScale = 3`), `options`, `accessibility`, `tapTolerance`, `showsErrorMessage`, `onTap`, `onBackgroundTap`, `onLongPress`, `onStateChange`, `onViewportChange`;
- to read: `state`, `isDrawing`, `diagram`, `viewport`, `scale`, `isTransformed` and `contentID`.

`clear()` empties the view, as a new one.

**A diagram you already have.** `setDiagram(_:contentID:)` shows it ready at once, with no render. `source` is then "", and a later `setSource` or `clear()` replaces it. A diagram of another stream, or a new id, is new content. The diagrams one source gives as it streams in (read from another view's `diagram` or `onStateChange`) are one content, and keep the zoom, as the growing source does. Each headless `MermaidDiagram.render` is its own.

**Zoom from code** with `zoom(to:animated:)` and `resetZoom(animated:)`. Hand the zoom to another view, or keep it across launches, with `viewportSnapshot` and `restoreViewport(_:)`. A restore waits for a diagram: on a fresh viewer, restore before or after `setDiagram`; on a view already showing other content, after it.

A `MermaidViewport` has Android's names: `scale`, `visibleBounds` (`visibleRect` as a `CGRect`), `minScale`, `maxScale`, `isTransformed` and `isAtRest`. All are `Double`s and `MermaidBounds` but the flags. The view's own `scale` stays a `CGFloat`, as `UIScrollView`'s does. A `MermaidViewportSnapshot` is its `scale`, `centerX` and `centerY`.

## Streaming

Pass the whole text so far each time, with `isComplete` false, then once more with true:

```swift
MermaidView(textSoFar, isComplete: done)        // SwiftUI
view.setSource(textSoFar, isComplete: done)     // UIKit
```

- Only complete statements are drawn.
- The drawing changes only when a statement completes.
- Errors wait until `isComplete` is true, with the last good diagram on screen.

From its first frame the view reserves a height, guessed from the source's text before it is parsed (its diagram type and number of statements), then the parse's estimate. So a list of new diagrams makes only the cells that fit.

### One content id per message

In a list, pass `contentID:` (the message's id), so a reused view never shows the previous message's diagram: not for a frame, and not behind an error.

```swift
MermaidView(message.text, isComplete: message.done, contentID: message.id)     // SwiftUI
view.setSource(message.text, isComplete: message.done, contentID: message.id)  // UIKit
```

Without an id, a text that does not continue the previous one counts as a new diagram. The last good diagram is kept behind an error only for the same content, so pass an id too where one document's text changes in the middle, as in an editor.

### Threads, the work budget and the state

Parsing and rendering run off the main thread, on a render pool of merfolk's own that runs two renders at once, so one slow diagram does not hold up the others. A newer text replaces one that is waiting.

No time limit fails a diagram. The one limit that does is the work budget, with `MF3004`: it fails the same diagrams on every device, as `Merfolk.validate` says ([Settings](#settings) has the numbers). A source whose prefix runs out of the budget is not tried again until its text is complete, or half as long again. A slow device only shows that it is still drawing:

- A render that has not come back after a second shows an activity indicator and "Drawing…" in the placeholder, or as a pill over the last good diagram while the text streams in.
- `view.isDrawing` and `MermaidState.isDrawing` say so; the state is `.placeholder(estimate:isDrawing:)`. SwiftUI's `MermaidView` initializer with `drawingPlaceholder:` hands your placeholder `isDrawing` too.
- A backstop stops a render after 30 seconds of its own CPU time, with `MF3014`. That is work the budget did not count, and a bug to report.

`onStateChange` (UIKit) and `.onMermaidStateChange` (SwiftUI) report each state: placeholder, ready, or failed with diagnostics and the last good diagram.

### Mermaid fences in Markdown

To draw the ```` ```mermaid ```` fences of a streamed Markdown message, split it with `MermaidMarkdown.split(text, isComplete:)` from `MerfolkCore`. You get a list of parts:

- `.text`: Markdown, for your Markdown library;
- `.diagram`: a fence's `source`, whether the fence has closed (its own `isComplete`), and an `index`. The message's id with the `index` makes the view's content id.

It reads fences as CommonMark does, in list items and block quotes too, and holds back a half-typed fence line ([design](design/2026-11-30-markdown-fences.md), [how to use it](recipes/README.md#splitting-a-message-at-its-mermaid-fences)). The recipes show it with [MarkdownUI](recipes/ios-markdownui.md), [Textual](recipes/ios-textual.md) and [Down](recipes/ios-down.md).

## Long lists

Two settings for a long chat ([design](design/2026-11-30-list-defaults.md)).

**One VoiceOver element per diagram.** `view.accessibility = .summary` (SwiftUI `.mermaidAccessibility(.summary)`) makes the diagram one element, read as its summary, instead of one element per node and edge. Double tap and the "Open" action call `onBackgroundTap` (give it one that opens the viewer, where the elements are), and the rotor has the zoom actions; there are no element children, so an element's `onTap` is out of VoiceOver's reach. The mode holds through renders, new content and reuse.

**Prefetch.** `MermaidPrefetch.start(_:width:contentSizeCategory:style:zoom:options:)` lays out a diagram that is about to scroll into view, into the views' caches, under the key a view with the same settings at that width uses, so the row shows it on its first frame with no render. It runs on the views' render pool after every view's render waiting there, on at most one of its two lanes, and returns a handle to `cancel()`. Pass the settings your rows' views have, the row view's width and the list's text size:

```swift
final class Messages: NSObject, UICollectionViewDataSourcePrefetching {
    var prefetches: [IndexPath: MermaidPrefetch] = [:]

    func collectionView(_ cv: UICollectionView, prefetchItemsAt indexPaths: [IndexPath]) {
        for ip in indexPaths {
            guard let source = messages[ip.item].diagram else { continue }
            prefetches[ip] = MermaidPrefetch.start(
                source, width: rowWidth, contentSizeCategory: cv.traitCollection.preferredContentSizeCategory, style: rowStyle)
        }
    }

    func collectionView(_ cv: UICollectionView, cancelPrefetchingForItemsAt indexPaths: [IndexPath]) {
        for ip in indexPaths { prefetches.removeValue(forKey: ip)?.cancel() }
    }
}
```

`UITableView` has the same callbacks (`UITableViewDataSourcePrefetching`). A SwiftUI `List` has none: start the next few from a row's `.onAppear`, with `UIContentSizeCategory(dynamicTypeSize)` for the text size. Any width in the row's width class matches. The scene cache keeps 64 diagrams, so prefetch what is about to show, not a whole history.

## Taps and links

A tap on an element, or VoiceOver's activation of one, gives a `MermaidTapEvent`. It carries:

- the `element`, and its `id`, `kind`, `role`, `label`, `sourceRange`, `bounds` and `labelBounds`, in diagram points;
- for an element with a `click` statement, its `link`, `linkTarget`, `tooltip`, `callback` and `callbackArguments`;
- `x` and `y`, the tap in the view's points, and `viewBounds`, the element's box there, under the current zoom and scroll. For a VoiceOver activation, the tap is the element's centre.

The boxes are `MermaidBounds` (`left`, `top`, `width`, `height`, `right`, `bottom`), the same values Android gives. Each has its CoreGraphics form, for a popover or a highlight:

- `event.location`, a `CGPoint`;
- `event.viewFrame`, `event.frame`, `element.frame` and `bounds.cgRect`, `CGRect`s;
- and `MermaidBounds(rect)` back.

```swift
view.onTap = { [weak self, weak view] event in
    guard let self, let view else { return }
    let menu = ElementMenuController(event.element)  // the host's own
    menu.modalPresentationStyle = .popover
    menu.popoverPresentationController?.sourceView = view
    menu.popoverPresentationController?.sourceRect = event.viewFrame  // the element as it is drawn now
    present(menu, animated: true)
}
```

### Opening a tapped link safely

merfolk never opens a link or calls a callback itself. The link text comes from wherever the diagram came from: a model, a user, a web page. Opened blindly, a `javascript:` link, or a custom scheme that drives another app, could do harm. So open only the schemes you mean to:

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

### Taps on empty space and long presses

A tap that hits no element (empty space, or farther than the tap tolerance from every element) goes to `onBackgroundTap` (`.onMermaidBackgroundTap`). A long press, on an element or on empty space, goes to `onLongPress` (`.onMermaidLongPress`).

Each gives a `MermaidPressEvent`: the `diagram` on screen, the `element` pressed (nil on empty space, and always for a tap), and `x`, `y` and `viewBounds` as for a tap (`location` and `viewFrame` as `CGPoint` and `CGRect?`). merfolk does nothing with them itself:

- A tap on empty space waits for the double tap to fail exactly when a tap on an element does: with `.panAndZoom` and `doubleTap`; otherwise it fires at once.
- A long press is UIKit's (`UILongPressGestureRecognizer`, half a second, a finger that has not moved), not on the second press of a double tap. Once it fires, the rest of that touch is neither a tap nor a pan, and the list does not scroll.
- The view has its long-press recognizer only while `onLongPress` is set. With none, a long hold stays a tap, and a long press of the host's own, a cell's `UIContextMenuInteraction` or SwiftUI's `.contextMenu`, gets the touch.
- Neither fires on a placeholder, or an error with no diagram.
- VoiceOver: double-tap-and-hold on an element is a real long press there. There is no empty space to activate, so while `onBackgroundTap` is set every element has a custom action that calls it, `MermaidStrings.backgroundTapAction` ("Open"), at the view's centre.

A tap that opens the diagram full screen is the next section.

A menu to copy or share the diagram is the host's own. With no `.onMermaidLongPress`, the hold is `.contextMenu`'s, and in UIKit a cell's `UIContextMenuInteraction`'s:

```swift
MermaidView(message.text)
    .contextMenu {
        Button("Copy source") { UIPasteboard.general.string = message.text }
        ShareLink(item: message.text)
    }
```

Use `onLongPress` when the press needs the element: a menu for that node, anchored at `event.viewFrame`.

## Full screen

`MermaidViewerController` (UIKit) and `MermaidViewer` (SwiftUI) show a diagram full screen. They take the row's diagram, from the press event, as it was drawn: there is no new render. The diagram is as large as fits, up to twice its size (`MermaidZoom.viewer`).

A bar sits inside the safe area:

- a close button on the leading side;
- on the trailing side, copy source when you pass `source` (`showsCopySource` turns it off);
- and share, when you give it a share action.

The bar and the space around the diagram take the diagram's `background` colour, and the SF Symbols (`xmark`, `doc.on.doc`, `square.and.arrow.up`) its `lineColor`, for the style's scheme. The buttons are 44 points, labelled with `MermaidStrings.close`, `copySource` and `share`. VoiceOver's escape gesture first returns a zoomed diagram to its fit, then closes the viewer.

Each starts from the row's zoom and hands its own back when it closes, however it was closed, so the row shows what the reader last looked at. A viewer back at its fit hands nothing back, and the row resets.

**Laid out as written.** With `asAuthored` and a `source`, the viewer renders the source again, laid out as authored (through `MermaidDiagram.render` and its caches), and swaps it in when it is ready. Until then, and if that fails, it keeps the given diagram.

A new text size (Dynamic Type), or a style with another font, font size, source styles or minimum font size, lays it out again. The last layout as authored stays on screen until the new one is ready; if that fails, the given diagram shows. Either way its layout differs from the row's, so it then starts at its fit and hands nothing back.

A render still running stops when the viewer goes. The UIKit viewer starts one only while it is shown: loading its view before presenting it renders nothing.

**UIKit.** The controller sets `modalPresentationStyle = .fullScreen`, since a sheet's swipe down would fight the diagram's vertical pan. Its close button dismisses it. Pushed onto a navigation stack instead, its close button and VoiceOver's escape go back to the screen under it, even when the stack itself was presented.

`onClose` runs once each time the viewer goes, however it went, with the viewer's snapshot. The ways out are:

- its button, VoiceOver's escape, or `dismiss` from code;
- a navigation or tab bar controller it is in being dismissed or popped;
- being popped past while another screen hides it. That is seen at the end of the turn, so a hidden viewer the host takes out of one container and puts in another, or presents, in the same turn has moved and is not closed.

Where UIKit says nothing, `onClose` runs as the viewer is let go: hidden under another screen of a presented stack that is dismissed (UIKit tells only the screen on top), or moved while hidden into a container that is thrown away. So keep no strong reference to the viewer in `onClose`, or it is never let go:

```swift
cell.diagram.onBackgroundTap = { [weak self, weak row = cell.diagram] event in
    guard let self, let row else { return }
    let viewer = MermaidViewerController(diagram: event.diagram, source: message.text, style: row.style)
    if let snapshot = row.viewportSnapshot { viewer.restoreViewport(snapshot) }
    viewer.onShare = { [weak viewer] _ in
        viewer?.present(UIActivityViewController(activityItems: [message.text], applicationActivities: nil), animated: true)
    }
    viewer.onClose = { [weak row] snapshot in
        guard let row, row.contentID == AnyHashable(message.id) else { return }  // a reused cell shows another message now
        if let snapshot { row.restoreViewport(snapshot) } else { row.resetZoom(animated: false) }
    }
    self.present(viewer, animated: true)
}
```

`viewer.mermaidView` is the diagram's view, for what the controller does not wrap (`onLongPress`, `onViewportChange`); `onTap` is the controller's own.

**SwiftUI.** Present `MermaidViewer` in a `.fullScreenCover`.

- It takes its style from `.mermaidStyle`, as `MermaidView` does: apply the row's to the cover.
- `.onMermaidTap`, `.onMermaidLongPress` and `.onMermaidViewportChange` reach its diagram. A tap on its empty space opens nothing, even under the `.onMermaidBackgroundTap` that opened it.
- Close calls `onClose`, or with none the environment's `dismiss`.
- The share slot is a view of yours, given the diagram on screen (a `ShareLink`, shown icon only in the bar's colour).

Keep the viewer's `MermaidViewportState` beside the cover, so `onDismiss` can hand its zoom back:

```swift
struct Opened: Identifiable { let id = UUID(); let diagram: MermaidDiagram }
@StateObject private var row = MermaidViewportState()
@State private var opened: Opened?
@State private var viewer = MermaidViewportState()

MermaidView(message.text, contentID: message.id, viewport: row)
    .onMermaidBackgroundTap { event in
        viewer = MermaidViewportState(restoring: row.snapshot)
        opened = Opened(diagram: event.diagram)
    }
    .fullScreenCover(item: $opened, onDismiss: {
        if let snapshot = viewer.snapshot { row.restore(snapshot) } else { row.resetZoom() }
    }) { opened in
        MermaidViewer(opened.diagram, source: message.text, viewport: viewer) { _ in
            ShareLink(item: message.text)
        }
    }
```

In a `List`, keep one `MermaidViewportState` per message in your model (the demo's `DemoModel.rowViewport(_:)`) and the open viewer in the model too. A viewer of your own is a `MermaidView(diagram:viewport:)` under `.mermaidZoom(.viewer)` with chrome of yours.

## Light, dark, contrast and Dynamic Type

With `colorScheme: .automatic` (the default) a view follows its trait collection, and a change of appearance only repaints. `fontSize` scales with the user's preferred content size category, which changes the layout. Host colours take a light and a dark value each (`MermaidColor(light:dark:)`); a `UIColor` or SwiftUI `Color` is resolved light, dark and for Increase Contrast, so a system colour brings its own high-contrast values.

- **The system's colours in one line**: `.mermaidStyle(.system)` (SwiftUI) or `view.style = .system` (UIKit) draws with UIKit's semantic colours: nodes on `secondarySystemBackground` with `systemBlue` outlines and `label` text, edges in `secondaryLabel`, on `systemBackground`. `MermaidStyle.system(accent: .systemPink, base: style)` takes your accent for the outlines and keeps the rest of `style`. The view's `tintColor` cannot be read from outside its hierarchy, so pass the colour itself.
- **Increase Contrast** (`traitCollection.accessibilityContrast == .high`, SwiftUI's `colorSchemeContrast == .increased`): with `contrast: .automatic` (the default) the view draws the high-contrast colours and the contrast floor (text at least 4.5:1 against what is behind it, outlines and lines at least 3:1, a colour that falls short moved toward black or white). A repaint. `contrast: .high` draws that way always (for diagrams from a source you do not trust), `.standard` never. `view.isHighContrast` says which; `diagram.draw(in:style:dark:high:)` and `image(style:dark:scale:high:)` take it too.
- **Bold Text** (`legibilityWeight == .bold`): labels are measured and drawn a weight heavier (regular as semibold, semibold as bold), a new layout, as a new text size is.
- **Fonts**: a font is a name. `.named("Avenir Next")` is found among the app's and the system's fonts: `view.style = MermaidStyle(font: .named("Avenir Next"))`. `MermaidFont(uiFont)` is `.system` for the system font and `.named(uiFont.fontName)` for any other; the size stays the style's `fontSize`.
- **A source you do not trust**: `sourceStyles` limits what a diagram's own `themeVariables`, `classDef` and `style` may change (`.all`, the default, `.themeFromHost`, `.colorsFromHost`, `.none`), and `minFontSize` is the smallest text size a source may set. Both change the layout. [docs/theming.md](theming.md) has the details.

```swift
MermaidView(message.text, isComplete: message.isDone, contentID: message.id)
    .mermaidStyle(MermaidStyle.system(accent: .systemTeal, base: MermaidStyle(sourceStyles: .colorsFromHost, minFontSize: 11)))
```

In a debug build, a colour token no diagram family reads (`MermaidToken("git0")`, a misspelt name) is logged once (subsystem `com.makeramen.merfolk`, category `style`).

## Accessibility

- Every diagram element is a VoiceOver element with its label, in reading order, with frames that follow pan and zoom. Focusing one scrolls it into view.
- An element keeps its VoiceOver element, and the focus, across updates while it is still in the diagram.
- The whole diagram is announced by its `accTitle` (or frontmatter title), else a summary, with its `accDescr` as the hint. Without an `accTitle` the summary is the family's own ("Pie chart, 3 slices").
- With `.summary` ([Long lists](#long-lists)) the diagram is that one element, with no element children.
- A three-finger swipe pans by 80% of the view, and hands over to the list at the edge. The rotor's actions zoom in and out. The escape gesture (two-finger scrub) returns to the initial fit.
- While there is an `onBackgroundTap`, every element has an "Open" action that calls it. Double-tap-and-hold on an element is a long press there.
- The full-screen viewer's buttons are labelled buttons, and the escape gesture closes the viewer once its diagram is at its fit.
- The words are English by default, and replaceable through `MermaidConfiguration.strings` (`MermaidStrings`).

## Images and drawing without a view

`MermaidDiagram.render` turns a complete source into a diagram with no view, for a share sheet, a notification or a PDF; `image()` draws it into a `UIImage` and `draw(in:)` into a `CGContext` of your own, in diagram points:

```swift
import MerfolkUIKit

func shareImage(of source: String) async -> UIImage? {
    do {
        let diagram = try await MermaidDiagram.render(source, width: 360, style: MermaidStyle(colorScheme: .light))
        return await diagram.image(scale: 2)
    } catch {
        // error is a MermaidFailure: its diagnostics, or isCancelled when the task was cancelled.
        if !error.isCancelled { print(error.message) }
        return nil
    }
}
```

- **Where it runs.** `render` is `async` and safe from the main actor: the parse and the layout run on the views' own render pool (two lanes, never a thread of Swift's cooperative pool), in turn with the views' renders, with their parse and scene caches. A diagram already cached, such as one a view shows at the same width class, style and text size, comes back with no parse or layout. Concurrent calls for the same diagram render it once: the later ones wait for the first and find it cached.
- **Limits.** Each render has `MermaidConfiguration.workBudget` (1,000,000 units by default, `Control.defaultWorkBudget`: about 1.5 seconds of work on an iPhone 8, at least twenty times what the largest Mermaid-harvested or chat-sized diagram uses; raise it for larger diagrams. `MF3004`, the one limit that fails a diagram, the same as `Merfolk.validate`; a failure over it is remembered, so the same diagram fails again at once) and the views' backstop, 30 seconds of the render's own CPU time (`MF3014`; waiting for a lane does not count), work the budget did not count and a bug to report.
- **Failures.** It throws a `MermaidFailure`: the source's diagnostics (`MF1001` and the rest), none when there is nothing to draw, or `MF3005` when the calling task was cancelled (`isCancelled`). Cancelling stops the work at the core's next check (or at once while the render waits for a lane, or for an identical render), and nothing of it is cached.
- **Images.** `image(style:dark:scale:)` is `async`: it draws on a queue of merfolk's own, so a tall diagram does not hold up the main thread; `dark` nil takes the main thread's appearance, `scale` 0 the screen's. A cancelled task still gets its image. `draw(in:style:dark:)` is synchronous and any thread (pass `dark` off the main thread); it costs about what a view's first frame does.
- **Blocking spellings.** On a thread of your own (an `OperationQueue`, a `DispatchQueue`), `MermaidDiagram.renderSync(…)` and `diagram.imageSync(…)` do the same work on that thread. `renderSync` is unavailable from `async` code, stops when the task it is called from is cancelled, does not wait for the render queue (so it is not shared with an identical render in progress), and must not be called on the main thread: a debug build logs a warning there.

## Settings

`MermaidConfiguration` (in `MerfolkUIKit`) is the one place for process-wide settings:

| Setting | Default | What it is |
|---|---|---|
| `limits` | the core's | the core's size limits: source length, nodes, edges, … |
| `cacheSize` | 64 | how many diagrams the scene cache keeps; `clearCache()` empties it |
| `workBudget` | 1,000,000 units | the work each render may do (below); nil for no limit |
| `strings` | English | the words VoiceOver hears, a `MermaidStrings` |

`strings` holds the summary (such as "Pie chart, 3 slices"), the failure text, the zoom actions, "Open" (the action that taps the diagram), "Drawing…" and the full-screen viewer's buttons.

**The work budget.** It is 1,000,000 units by default (`Control.defaultWorkBudget`). That is about 1.5 seconds of work on an iPhone 8, and at least twenty times what the largest Mermaid-harvested or chat-sized diagram uses. A render over it fails with `MF3004`, the one limit that fails a diagram, and the failure is remembered. Raise it for larger diagrams on faster devices. The 30-second backstop (`MF3014`) still stops a render.

`MermaidOptions` is what a view lays a diagram out for: the adaptation, and the time a Gantt chart's today line marks. Set it with `.mermaidOptions(_:)` or `MermaidUIView.options` (the modifier table above has the fields).

## The core without a view

`MerfolkCore` parses, lays out and builds the scene with no UI, on iOS, macOS and Linux, for example to check a model's diagram before showing it:

```swift
import MerfolkCore

func diagnosticsOf(_ source: String) -> [String] {
    let result = Merfolk().parse(source, mode: .strict)
    return result.diagnostics.map { "\($0.code): \($0.message)" }
}
```

`Merfolk(limits:)` sets the size limits, `estimatedSize(_:width:)` guesses a diagram's size from the parse alone, and a `Control` passed to `parse` gives the work a budget and a way to cancel it. Each family's model types are preview API: `@_spi(Preview) import MerfolkCore`.

## Documentation

DocC for the three modules: `xcodebuild docbuild -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator'` ([docs/RELEASING.md](RELEASING.md), "API documentation").
