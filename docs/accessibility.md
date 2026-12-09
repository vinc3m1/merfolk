# Accessibility

This guide says how merfolk's diagrams behave for people using TalkBack, VoiceOver or larger text. Most of it works with no setup.

Read it to know what your users get, and which few settings are yours to choose. The platform guides have the API details: [Android](android.md#accessibility) and [iOS](ios.md#accessibility).

## Every element is a stop

Every element of a diagram is an accessibility element with its label. That means nodes, edges, participants, slices, bars and the rest. TalkBack and VoiceOver reach them in reading order.

Their bounds follow pan and zoom. Focusing one pans it into view, in Android Views, UIKit and SwiftUI. Compose has no hook for screen-reader focus, so there the scroll actions bring an element into view instead.

## One stop per diagram, for lists

In a long chat, every element of every diagram being its own stop adds up fast. Swiping past a few diagrams could mean hundreds of stops.

So for list rows, `MermaidAccessibility.SUMMARY` makes each diagram one stop instead. That stop reads the diagram's summary. It has "Open" (your `onBackgroundTap`), the long press and the zoom actions, and no element children.

Give `onBackgroundTap` a handler that opens the full-screen viewer. The viewer has the elements, so a screen-reader user can still read them there.

| Toolkit | Setting |
|---|---|
| Compose | `Mermaid(accessibility = MermaidAccessibility.SUMMARY)` |
| Android Views | `MermaidView.accessibility = MermaidAccessibility.SUMMARY` |
| SwiftUI | `.mermaidAccessibility(.summary)` |
| UIKit | `MermaidUIView.accessibility = .summary` |

The default is `ELEMENTS` (Swift `.elements`). The "Long lists" sections of the [Android](android.md#long-lists) and [iOS](ios.md#long-lists) guides say more.

## Scrolling and zooming

A diagram that overflows its view can be scrolled with the screen reader's own scroll actions. That works whatever the view's gestures are, even with gestures off.

| | Android | iOS |
|---|---|---|
| Scroll | scroll forward and backward (and left, right, up, down on the View), 80% of the view at a time | a three-finger swipe, 80% of the view at a time, handing over to the list at the edge |
| Zoom | **Zoom in** and **Zoom out** actions | the same actions, in the rotor |

The zoom actions are there while the view's gestures zoom, which is `PAN_AND_ZOOM`, the default. Each zooms by 1.5 about the centre.

On iOS the escape gesture (a two-finger scrub) returns the diagram to its first fit.

## Taps on empty space and long presses

A sighted user can tap a diagram's empty space or long-press it. Screen-reader users get the same, but only while your app listens for it.

**Android.** With `onBackgroundTap` set, the diagram itself is clickable, labelled "Open" (`MermaidStrings.backgroundTapAction`). With `onLongPress` set, the diagram and every element are long-clickable. TalkBack still stops on each element, and reads the summary once.

**iOS.** There is no empty space for VoiceOver to activate. So with `onBackgroundTap` set, every element has an "Open" action that calls it. Double-tap-and-hold on an element is a long press.

## Text size

`fontSize` scales with the user's text size. A change lays the diagram out again.

The readable fit keeps body text at 11 sp or pt or more on screen. It pans the rest rather than shrink text below that.

Bold Text is followed too. Labels are measured and drawn a weight heavier: iOS's Bold Text, and Android 12's font weight adjustment.

For colour, the contrast floor and the system's increased-contrast setting, see [Theming and colours](theming.md#the-contrast-floor).

## What a screen reader hears

**The whole diagram** is announced by its `accTitle`, or its frontmatter `title`. Without either, it uses a summary. Its `accDescr` is the description (on iOS, the hint).

**The summary** is the family's own, such as "Pie chart, 3 slices" or "Sequence diagram, 2 participants, 2 messages, 1 note".

**Each element** is announced by its label. What comes with it differs by platform:

| Toolkit | After the label |
|---|---|
| Android Views | its role description: `node`, `slice`, `message`, `transition`; `link` for an element with a `click` link |
| Compose | the same role, placed after the label, since Compose has no role description: "Dogs, slice" |
| iOS | no role description; the button or link trait while there is a tap handler |

## Your own words

Every word is English by default, and every one is replaceable. Set `MermaidConfiguration.strings`, a `MermaidStrings`.

It holds:

- the summary
- the role descriptions (Android)
- the failure text
- the zoom actions
- the action that taps the diagram ("Open")
- the page-scroll announcement (iOS)
- the "Drawing…" placeholder, and the full-screen viewer's buttons: `close`, `copySource` and `share`

In Kotlin, subclass `MermaidStrings` and override what you translate. In Swift it is a struct: change its properties and set it back.

## Focus across updates

A streamed diagram renders again and again as it arrives. A resize renders again too.

VoiceOver keeps its place across these updates. An element still there after a render keeps its accessibility element and its focus.
