# Pan and zoom on iOS

- **Status**: Proposed
- **Date**: 2026-11-21T19:19-08:00, aligned with Android 2026-11-21T19:52-08:00
- **Builds on**: [native architecture](2026-11-16-native-architecture.md), section 8 (host view API, "Sizing") and section 9 (zoom is a view transform, never a re-layout)

**The rules are in one place:** the "Pan and zoom" section of [`kotlin/merfolk-android/README.md`](../../kotlin/merfolk-android/README.md#pan-and-zoom), written for the Android and iOS views alike (it lands with the Android pan and zoom work). This doc covers only the iOS names, how iOS builds those rules, and the few places where iOS differs on purpose.

## Names on iOS

| Android (`MermaidZoom`) | iOS (`MermaidUIView`) | SwiftUI | Default |
|---|---|---|---|
| `fit` | `fit: MermaidFit` (`.readable`, `.width`) | `.mermaidFit(_:minimumTextSize:)` | readable |
| `minTextSize` (sp) | `minimumTextSize` (pt) | same modifier | 11 |
| `maxZoom` | `maximumZoom` | `.mermaidZoom(_:maximumScale:)` | 3 |
| `gestures` | `isZoomEnabled` | `.mermaidZoom(false)` | on |

- 11 pt is the smallest size Apple's interface guidelines use for body text, as 11 sp is Material's. It scales with Dynamic Type like the labels, so the readable floor is `11 / 14 = 0.786` of the natural size with the default 14 pt labels.
- `onViewportChange` (SwiftUI: `.onMermaidViewportChange`) reports the scale and the visible part of the diagram after it settles. It is delivered on the next turn of the main run loop, never from inside layout or a SwiftUI view update, so a host may change state in it. Several settles in one turn report once, with the latest viewport.
- `setZoomScale(_:animated:)` and `resetZoom(animated:)` zoom from code. The double-tap step (1.2), the zoom action step (1.5) and the default largest zoom (3) are constants on `MermaidZoomLevels`, the same numbers as on Android.

## How iOS builds the rules

- `MermaidUIView` holds a `UIScrollView` that scrolls and zooms a view drawing the scene in diagram points. That is the native way to get deceleration, rubber-banding, zoom bounce, scroll indicators and the system's accessibility scrolling, as Photos does. Hand-written gesture recognisers would have to copy all of that and would still feel slightly off.
- **Who takes a drag.** The scroll view's pan refuses to begin when the diagram should not move: a mostly sideways drag when it does not overflow sideways, and a mostly vertical drag when it cannot move that way (always at the rest scale; at the top or bottom edge when zoomed). That sends the drag to an enclosing `UITableView`, `UICollectionView`, SwiftUI `List` or `ScrollView`, the way a horizontal carousel in a vertical list works. 1 pt of slack covers pixel rounding.
- **Opening position.** The initial fit centres on the first element in reading order, clamped, so a right-to-left chart opens at its right end. This does not depend on the system language.
- `scrollsToTop` is off, so a status-bar tap still scrolls the enclosing list.
- **Drawing.** The zoomed view is drawn at the zoom scale times the screen scale once a gesture ends, within a budget of 2048 x 2048 pixels (16 MB). Past that it is drawn coarser, and a second view draws just the visible part at full resolution once the view settles. During a pinch the existing bitmap is stretched until the gesture ends.
- **Accessibility.** One element per diagram element. Its frame is worked out when asked, so it follows zoom and scroll. VoiceOver focus on an element off screen scrolls it into view. A three-finger swipe pans by 80% of the view and returns false at the edge so the list scrolls. Every element has the **Zoom in** and **Zoom out** actions (VoiceOver rotor, "Actions"), by 1.5 about the centre; the focused element is then scrolled back into view.

## Where iOS differs on purpose

- **No hand-off in the middle of a drag.** On Android a vertical drag on a zoomed diagram pans to its edge and then scrolls the list with the rest of the same drag. On iOS the decision is made when the drag begins: a drag the diagram takes stays its own and rubber-bands at the edge; the next drag from the edge scrolls the list. This is how nested `UIScrollView`s behave everywhere on iOS, and UIKit has no supported way to move a touch from one pan gesture to another mid-gesture.
- **No double-tap-and-drag zoom.** Android's View has it (quick scale); its Compose view does not, and `UIScrollView` does not either. iOS has pinch and double-tap.
- **The escape gesture** (VoiceOver two-finger scrub) returns a zoomed or scrolled diagram to its initial fit; at the initial fit it is left for the screen to handle. Android has no such gesture.
- **Off-screen elements** keep their real (off-screen) frames rather than Android's 1 px sliver. VoiceOver moves through the container's elements in reading order, and focusing one scrolls it into view.

## Open question for the owner

- Should a vertical drag on a zoomed diagram always scroll the list instead, so the bottom of a zoomed diagram is reached only by zooming out? Both platforms pan the diagram today.
