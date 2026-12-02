# Pan and zoom on iOS

- **Status**: Accepted (owner decisions below)
- **Date**: 2026-11-21T19:19-08:00, aligned with Android 2026-11-21T19:52-08:00
- **Revised**: 2026-11-21T20:14-08:00 (owner decisions: the largest zoom is 4, a zoomed diagram pans vertically, a chart opens on its first node; integrated with Android's pan and zoom)
- **Revised**: 2026-11-21T21:39-08:00 (zoom from code: SwiftUI's `MermaidViewportState`, UIKit snapshots; the shared rules are in "Zoom from code" in the Android README)
- **Revised**: 2026-11-21T22:04-08:00 (review fixes: a snapshot with a NaN or non-positive scale or a non-finite centre is dropped; a new fit and turning zoom off now clear the transform on Android too; the snapshot API is provisional until Android has its counterparts, see "Known gap" in the Android README)
- **Revised**: 2026-11-30T00:03-08:00 (Android View: content that changes or goes while a finger is down ends that gesture, so a stretched edge springs back and the next diagram does not jump; the rule is "New content under a finger" in the Android README's Gestures. The iOS views are unchanged: their gestures are UIKit's and SwiftUI's own)
- **Revised**: 2026-11-30T01:00-08:00 (the values a view gives back have Android's names and live in `MerfolkCore`: `MermaidViewport`'s `visibleRect`, `minimumScale` and `maximumScale` are `visibleBounds`, `minScale` and `maxScale`, `Double`s; `MermaidViewportSnapshot`'s `center` is `centerX` and `centerY`, and its `Codable` keys are `scale`, `centerX`, `centerY`; see the view API design)
- **Revised**: 2026-11-30T04:06-08:00 (the snapshot API is no longer provisional: Android's `MermaidView` and Compose state take and give the same snapshot, with the same rules; see step 5 of the view API design)
- **Revised**: 2026-11-30T04:15-08:00 (one gesture value: `MermaidUIView.fit`, `minimumTextSize`, `isZoomEnabled` and `maximumScale` are `MermaidUIView.zoom`, a `MermaidZoom`, and SwiftUI's two modifiers are `.mermaidZoom(_:)`; new `gestures` (`.pan` keeps the pan with no zoom, `.none` turns scrolling off) and `doubleTap`; see the view API design, section 2)
- **Revised**: 2026-11-30T06:31-08:00 (the two-finger pan: `zoom.pan = .twoFingers` makes the scroll view's pan recognizer need two touches, so one finger always scrolls the list; see the view API design, section 2, and "Two fingers" in docs/ios.md)
- **Revised**: 2026-11-30T11:48-08:00 (what waits for a diagram follows one rule on all four views and in both states, attached or not: a restore replaces whatever waits; a zoom replaces a waiting zoom, and a waiting restore takes its scale and keeps its centre, which is what the same calls give on screen. It replaces "the later of the two asks wins", which UIKit and Compose kept while the SwiftUI state and the Android View applied both, so `MermaidViewportState(restoring:)` and a zoom from `.onAppear` lost the saved centre once a view was attached. The SwiftUI state also carries a zoom still waiting in a view that goes to the next view of that content. The snapshot of what waits is the restore at that zoom. The SwiftUI state's `viewport` is nil while no diagram is on screen, and new content's first settle is reported even where it rests as the last did. See "Zoom from code" in the Android README, and the iOS item in the [implicit state machines review](../research/2026-11-29-implicit-state-machines.md))
- **Revised**: 2026-11-30T12:08-08:00 (the iOS views follow Android's "New content under a finger": UIKit's own pan went on over a new diagram, which only went back to its initial fit; new content, a diagram gone, or a new fit, `gestures`, `pan` or `doubleTap` now turn the touched recognizers off and on again, which cancels them, and they take none of the touches already down)
- **Revised**: 2026-12-01T01:45-08:00 (Android View: a tap whose finger lifted but which still waits out the double-tap timeout goes with its content, as a gesture still down does. It lived in `GestureDetector` alone, so new content in that window got the tap; it is now a case of the View's `Gesture`, and new content cancels it. See "New content under a finger" in the Android README)
- **Revised**: 2026-12-01T01:58-08:00 (Android View: a touch that begins with no diagram stays the plain `View`'s to its end, even when the diagram lands under the finger; the rest of it took the diagram's path, so the platform never saw the finger lift and a long-clickable row's long press fired mid-scroll. See "Taps, long presses and the row around the view" in the Android README)
- **Revised**: 2026-12-01T02:10-08:00 (Android View: `resetZoom()` before the diagram is laid out drops a waiting restore too, as iOS and Compose do; it dropped only a waiting zoom, so a viewer handed a row's zoom and reset before its first layout still opened zoomed. What waits is now one value, `Deferred` in `MermaidView`, like Compose's `Deferred` and iOS's `DeferredViewport`)
- **Revised**: 2026-12-01T02:25-08:00 (iOS: new content always turns the tap and double-tap recognizers off and on again, so a tap whose finger lifted, waiting for the double tap to fail, never fires on the new content. It already did not, as UIKit still counts the lifted touch, but the rule no longer relies on that; a demo UI test, `-swapOnTap`, checks it)
- **Revised**: 2026-12-01T02:45-08:00 (a zoom or a restore asked on the Compose state while no `Mermaid()` shows it is for whatever content comes next, as the SwiftUI state already kept what it was asked with no view; the zoom kept for the content that left still goes with it. See "Zoom from code" in the Android README)
- **Revised**: 2026-12-01T03:20-08:00 (a zoom or a restore asked on the Compose state in the same handler as new content is for that content, as `setSource` then `restoreViewport` is on the View: the state takes what it was asked at the composition that shows the new source)
- **Revised**: 2026-12-01T04:10-08:00 (the same for the SwiftUI state: a zoom or a restore asked in the same action as a new source reached the view before the update that set the source, which reset it; the state now gives the view what it was asked since the last update again when that update brings new content, until the view's next layout pass)
- **Revised**: 2026-12-01T05:15-08:00 (the SwiftUI state's calls end at the representable's next update, not at the view's next layout pass: each call brings that update, as each call on the Compose state brings a composition. In a `List` row the hosting view's layout pass came before the cell's update, so a restore asked with a new source ended there and the reused view opened the new diagram at its fit)
- **Revised**: 2026-12-01T05:25-08:00 (a zoom or a restore asked on the SwiftUI state while its view is out of a window is for the content the view shows: SwiftUI updates such a view only once it is back, perhaps with other content much later, and the state gave the call to that content)
- **Revised**: 2026-12-01T05:40-08:00 (the same for a SwiftUI view made for the new source, `.id(source)`: SwiftUI updates the old view, with its old source, for the call, then makes the new view, which the state takes before the old one is dismantled. The state now lets the old view go when another attaches, so it no longer reports into the state, and gives the new view what the old one was asked in that update pass)
- **Revised**: 2026-12-01T19:59-08:00 (a given diagram of the stream the view shows, with the same content id, is the same content on iOS, as a source that grows is: `setDiagram` and SwiftUI's `MermaidView(diagram:)` keep the zoom and a gesture under way, where any other diagram object reset them. The rule is the render loop's, `MermaidRenderLoop.continues`, which the SwiftUI viewport state reads too; a headless render's diagrams have no stream and are each new content. See "Keeping the transform" in the Android README)
- **Revised**: 2026-12-01T20:14-08:00 (iOS: a restore and a zoom that wait for the diagram are applied as those two calls on the laid-out view, the zoom about the centre the restore left once an edge clamped it, and so at each new size until the first gesture; `DeferredViewport` put the restore's own centre back at the zoom's scale, which ended elsewhere when an edge had clamped it. A zoom, a restore and a reset from code, and new content, stop a fling where it is, as on Android, where a scroll still moving went on over them)
- **Revised**: 2026-12-01T20:36-08:00 (the SwiftUI state with no view: `viewport` is nil from the turn after its view goes, where it kept the last view's for good, and with no diagram on screen `isTransformed`, `scale` and `snapshot` say what the state holds for the next one, so a fresh `MermaidViewportState(restoring:)` is transformed and a state reset with no view is not; each call asked with no view is published. The state's attached and detached phases are one value, `Phase`)
- **Builds on**: [native architecture](2026-11-16-native-architecture.md), section 8 (host view API, "Sizing") and section 9 (zoom is a view transform, never a re-layout)

**The rules are in one place:** the "Pan and zoom" section of [`kotlin/merfolk-android/README.md`](../../kotlin/merfolk-android/README.md#pan-and-zoom), written for the Android and iOS views alike (it lands with the Android pan and zoom work). This doc covers only the iOS names, how iOS builds those rules, and the few places where iOS differs on purpose.

## Names on iOS

Both platforms take one `MermaidZoom` (in merfolk-core and `MerfolkCore`): `MermaidView.zoom` and Compose's `zoom` on Android, `MermaidUIView.zoom` and SwiftUI's `.mermaidZoom(_:)` on iOS, where an inner modifier replaces an outer one whole.

| Field (Android) | iOS (`MermaidUIView.zoom`, `.mermaidZoom(_:)`) | Default |
|---|---|---|
| `fit` (`READABLE`, `WIDTH`, `CONTAIN`) | `fit` (`.readable`, `.width`, `.contain`) | readable |
| `minTextSize` (sp) | `minTextSize` (pt) | 11 |
| `gestures` (`PAN_AND_ZOOM`, `PAN`, `NONE`) | `gestures` (`.panAndZoom`, `.pan`, `.none`) | pan and zoom |
| `pan` (`ONE_FINGER`, `TWO_FINGERS`) | `pan` (`.oneFinger`, `.twoFingers`) | one finger |
| `doubleTap` | `doubleTap` | on |
| `maxScale` | `maxScale` | 4 |

Before the gesture value, iOS had `MermaidUIView.fit`, `minimumTextSize`, `isZoomEnabled` (now `zoom.gestures = .pan`) and `maximumScale` (`MermaidUIView.defaultMaximumScale` is `MermaidZoom.defaultMaxScale`), and SwiftUI `.mermaidFit(_:minimumTextSize:)` and `.mermaidZoom(_:maximumScale:)`.

How iOS builds the gestures: `.pan` and `.none` give the scroll view equal zoom bounds (the rest scale) and turn its pinch recognizer off, since equal bounds alone could leave it able to claim a two-finger touch; `.none` also turns `isScrollEnabled` off, which sends every drag to the enclosing list, while VoiceOver's scrolling and focus still move the content offset. With no double-tap zoom the double-tap recognizer is off and the single tap no longer requires it to fail, so taps fire at once.

What the views give back has the same names on both platforms (`MermaidViewport` and `MermaidViewportSnapshot` in `MerfolkCore`, merfolk-core on Android):

| Android and iOS | Before, on iOS | CoreGraphics form (MerfolkUIKit) |
|---|---|---|
| `MermaidViewport.scale: Double` | `scale: CGFloat` | the view's `scale` stays a `CGFloat` |
| `visibleBounds: MermaidBounds` | `visibleRect: CGRect` | `visibleRect` |
| `minScale`, `maxScale` | `minimumScale`, `maximumScale` | — |
| `MermaidViewportSnapshot.centerX`, `centerY` | `center: CGPoint` | `center`, `init(scale:center:)` |

- 11 pt is the smallest size Apple's interface guidelines use for body text, as 11 sp is Material's. It scales with Dynamic Type like the labels, so the readable floor is `11 / 14 = 0.786` of the natural size with the default 14 pt labels.
- `onViewportChange` (SwiftUI: `.onMermaidViewportChange`) reports the scale and the visible part of the diagram after it settles. It is delivered on the next turn of the main run loop, never from inside layout or a SwiftUI view update, so a host may change state in it. Several settles in one turn report once, with the latest viewport.
- `setZoomScale(_:animated:)` and `resetZoom(animated:)` zoom from code; before a diagram is on screen, `setZoomScale` waits for one. `isTransformed` says whether a gesture or a call moved it. `viewportSnapshot` and `restoreViewport(_:)` keep the zoom across a scene restore (the scale and the diagram point at the centre, `Codable`); a snapshot whose scale is not above 0 or whose centre is not finite is dropped, as is a NaN zoom. Android's views have the same since 2026-11-30 (`MermaidView.viewportSnapshot` and `restoreViewport`, Compose's `snapshot`, `restore` and `MermaidViewportState(restoring)`), so a snapshot hands the zoom from one view to another on both platforms. The double-tap step (1.2), the zoom action step (1.5) and the default largest zoom (4) are constants on `MermaidZoomLevels`, the same numbers as on Android.

- **SwiftUI** has `MermaidViewportState`, an `ObservableObject` (iOS 16 has no `@Observable`) passed as `MermaidView(source, viewport:)`, the counterpart of Compose's `rememberMermaidViewportState()`. It publishes `viewport` (with `scale` and `isTransformed` read from it) each time the diagram settles (with no diagram on screen through it, `viewport` is nil and the two say what it holds for the next one), and has `resetZoom(animated:)`, `zoom(to:animated:)`, `snapshot`, `init(restoring:)` and `restore(_:)`. It is a class rather than a binding to a struct (as `ScrollPosition` is) because the view, not the host, moves the zoom on every gesture: a binding would write back into the host's state from inside gestures and view updates. SwiftUI keeps a view across rotation, so there is nothing to save there; for a scene restored after the app was killed, save `snapshot` in `@SceneStorage`.

```swift
@StateObject private var viewport = MermaidViewportState()
@SceneStorage("diagram.zoom") private var savedZoom: Data?

MermaidView(source, viewport: viewport)
    .onAppear { if let data = savedZoom, let s = try? JSONDecoder().decode(MermaidViewportSnapshot.self, from: data) { viewport.restore(s) } }
    .onMermaidViewportChange { _ in savedZoom = try? JSONEncoder().encode(viewport.snapshot) }
Button("Reset zoom") { viewport.resetZoom(animated: true) }.disabled(!viewport.isTransformed)
```

## How iOS builds the rules

- `MermaidUIView` holds a `UIScrollView` that scrolls and zooms a view drawing the scene in diagram points. That is the native way to get deceleration, rubber-banding, zoom bounce, scroll indicators and the system's accessibility scrolling, as Photos does. Hand-written gesture recognisers would have to copy all of that and would still feel slightly off.
- **Who takes a drag.** The scroll view's pan refuses to begin when the diagram should not move: a mostly sideways drag when it does not overflow sideways, and a mostly vertical drag when it cannot move that way (always at the rest scale; at the top or bottom edge when zoomed). That sends the drag to an enclosing `UITableView`, `UICollectionView`, SwiftUI `List` or `ScrollView`, the way a horizontal carousel in a vertical list works. 1 pt of slack covers pixel rounding.
- **Opening position.** The initial fit centres on the first node in reading order, clamped, so a right-to-left chart opens at its right edge. This does not depend on the system language.
- `scrollsToTop` is off, so a status-bar tap still scrolls the enclosing list.
- **Drawing.** The zoomed view is drawn at the zoom scale times the screen scale once a gesture ends, within a budget of 2048 x 2048 pixels (16 MB). Past that it is drawn coarser, and a second view draws just the visible part at full resolution once the view settles. During a pinch the existing bitmap is stretched until the gesture ends.
- **Accessibility.** One element per diagram element. Its frame is worked out when asked, so it follows zoom and scroll. VoiceOver focus on an element off screen scrolls it into view. A three-finger swipe pans by 80% of the view and returns false at the edge so the list scrolls; both pan whatever the gestures. With `.panAndZoom`, every element has the **Zoom in** and **Zoom out** actions (VoiceOver rotor, "Actions"), by 1.5 about the centre; the focused element is then scrolled back into view.

## Where iOS differs on purpose

- **No hand-off in the middle of a drag.** On Android a vertical drag on a zoomed diagram pans to its edge and then scrolls the list with the rest of the same drag. On iOS the decision is made when the drag begins: a drag the diagram takes stays its own and rubber-bands at the edge; the next drag from the edge scrolls the list. This is how nested `UIScrollView`s behave everywhere on iOS, and UIKit has no supported way to move a touch from one pan gesture to another mid-gesture.
- **No double-tap-and-drag zoom.** Android's View has it (quick scale); its Compose view does not, and `UIScrollView` does not either. iOS has pinch and double-tap.
- **The escape gesture** (VoiceOver two-finger scrub) returns a zoomed or scrolled diagram to its initial fit; at the initial fit it is left for the screen to handle. Android has no such gesture.
- **Off-screen elements** keep their real (off-screen) frames rather than Android's 1 px sliver. VoiceOver moves through the container's elements in reading order, and focusing one scrolls it into view.

## Owner decisions (2026-11-21)

- The readable fit is the default on both platforms.
- A zoomed diagram taller than its view pans vertically, as in Photos and Maps; at its edge (and always at the rest scale) a vertical drag goes to the list. This settles the earlier open question.
- A new source that does not continue the old one resets the zoom; streaming growth keeps it; `resetZoom(animated:)` resets from code.
- Right-to-left diagrams open at their right edge.
- The largest zoom is 4.
- Accessibility strings ("Zoom in", "Zoom out", the scroll announcement) stay English for now: a known limit, listed in the shared spec.
