# Pan and zoom in the host views

- **Status**: Proposed (built on iOS; Android is being built to the same rules)
- **Date**: 2026-11-21T19:19-08:00
- **Builds on**: [native architecture](2026-11-16-native-architecture.md), section 8 (host view API, "Sizing") and section 9 (zoom is a view transform, never a re-layout)

Wide left-to-right diagrams used to be scaled down to fit the width, so their text could end up a few points tall. This doc sets out how all four views size, zoom and pan a diagram so both platforms behave the same.

## Rest scale: `fit`

The scale a diagram rests at, before the user zooms. Scale means view points per diagram point; 1 is the diagram's natural size.

| Fit | Rest scale | Use |
|---|---|---|
| `readable` (default) | `max(fit, minimumTextSize / fontSize)`, at most 1 | Text stays readable; what does not fit pans sideways |
| `width` | `fit`: scaled down to fit the width (and the height, if the host fixes one), at most 1 | The old behaviour: the whole diagram is always visible |

- `minimumTextSize` defaults to **11**, the smallest size Apple's interface guidelines use for body text. It is in points at the default text size and scales with the user's text size like the labels do, so the floor is always `11 / 14 = 0.786` of the natural size with the default 14 pt labels.
- The view's **intrinsic height** is the diagram's height at the rest scale, so a tall or wide diagram makes the view taller, never vertically scrollable. That lets it sit in a list or scroll view with no nested vertical scrolling.
- The view's width is whatever the host gives it. With `readable`, a diagram wider than that at the rest scale is cut off at the view's edge and pans sideways.
- A diagram is never scaled up at rest.

Why `readable` is the default: in a chat or document, a diagram whose text cannot be read is worse than one you have to pan. Diagrams that already fit look exactly as they did with `width`.

## Gestures

| Gesture | Effect |
|---|---|
| Horizontal drag | Pans the diagram, with deceleration, when it is wider than the view |
| Vertical drag | Goes to the enclosing scroll view while the diagram fits the view's height (always true at rest). After a zoom makes it taller than the view, it pans the diagram |
| Pinch | Zooms between `fit` (whole diagram in view) and `maximumZoom` (default 4), with a bounce at the ends |
| Double-tap | Steps through fit, readable, and a close-up (twice readable, at most `maximumZoom`), then back to fit. Stops within 1% of each other are merged. The tapped point stays under the finger |
| Tap | Hits the element under the finger in diagram coordinates, with the tolerance divided by the zoom. With zoom on, a single tap waits for the double-tap to fail (about 0.3 s), as in Photos |

- Zoom and pan are view transforms. They never measure, lay out or rebuild the scene (`MermaidDebug.sceneBuilds` stays the same).
- The view keeps a user's zoom and scroll position while a streamed source grows. New text that does not continue the old text resets to rest, at the top leading corner.
- `isZoomEnabled = false` turns off pinch and double-tap; panning a too-wide diagram still works.

## Accessibility

- One element per diagram element, as before. Its frame is worked out when asked, so it follows zoom and scroll.
- When VoiceOver moves to an element that is off screen, the view scrolls it into view.
- A three-finger swipe pans by most of a screen; at the edge it returns false so the enclosing list scrolls.
- The escape gesture (two-finger scrub) returns a zoomed or scrolled diagram to rest; at rest it is left for the screen to handle.

## iOS implementation

- `MermaidUIView` holds a `UIScrollView` with horizontal and vertical scrolling and zoom, around a view that draws the scene in diagram points. This is the native way to get deceleration, rubber-banding, zoom bounce, scroll indicators and the system's accessibility scrolling, and it is what Photos and Maps-style views use.
- Its pan gesture refuses to begin in a direction it cannot scroll (with 1 pt of slack for pixel rounding). That is what sends vertical drags to an enclosing `UITableView`, `UICollectionView`, SwiftUI `List` or `ScrollView`, the way a horizontal carousel inside a vertical list works.
- `scrollsToTop` is off, so a status-bar tap still scrolls the enclosing list.
- The zoomed view is rasterised at the zoom scale times the screen scale once a gesture ends, within a budget of 2048 x 2048 pixels (16 MB). Past that it is drawn coarser, and a second view draws just the visible part at full resolution once the view settles. During a pinch the existing bitmap is stretched until the gesture ends.
- SwiftUI: `.mermaidFit(_:minimumTextSize:)`, `.mermaidZoom(_:maximumScale:)` and `.onMermaidViewportChange`, all passed to the wrapped `MermaidUIView`.

## Open questions for the owner

- After a pinch makes the diagram taller than its view, vertical drags pan the diagram instead of scrolling the list. The alternative is to always send vertical drags to the list and let the user reach the bottom of a zoomed diagram only by zooming out.
- Should `RL` diagrams start scrolled to their right edge (where they begin) instead of the left?
