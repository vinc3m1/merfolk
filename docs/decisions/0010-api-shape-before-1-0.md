# 0010 — The view API's shape before 1.0: gestures, full screen, shared types, validation

- **Status**: Accepted
- **Date**: 2026-11-29T06:40-08:00
- **Source**: the owner's answers to the decision list in the [API review by use case](../research/2026-11-29-api-use-case-review.md), section 9.

## Context

The API review of 2026-11-29 read the four views and both cores against the uses a chat app has: a diagram in a scrolling list, gestures inside that list, opening it full screen, matching the app's style, and checking a model's diagram before it reaches the phone. It found four things that are cheap to change before 1.0 and expensive after. It asked the owner to choose on each.

## Decision

1. **One gesture value on every view.** `MermaidZoom` is the one place a host says how a diagram responds to touch, with the same fields and the same meaning on Android and iOS:
   - the fit: width, readable, or the new contain fit, both axes, which may scale up to a cap;
   - the gestures: none, pan, or pan and zoom;
   - the pan: one finger, or two fingers so one finger always scrolls the list;
   - double tap on or off;
   - the maximum scale and the minimum text size.

   Three presets cover the common screens: `INLINE` (today's default, for list rows), `FIXED` (a picture; the list always scrolls) and `VIEWER` (full screen).
   - iOS's separate `fit`, `minimumTextSize`, `isZoomEnabled` and `maximumScale` properties are replaced by one property, `zoom`, and SwiftUI's `.mermaidFit` and `.mermaidZoom` by one `.mermaidZoom(_:)` modifier.
   - Today's default behaviour does not change.
2. **A full-screen viewer ships in each UI module.**
   - The viewer is a view the host presents in its own navigation: Compose `MermaidViewer`, SwiftUI `MermaidViewer`, UIKit `MermaidViewerController`, Android `MermaidViewerDialog`.
   - It uses the `VIEWER` zoom. It shows the row's diagram without rendering it again, and can lay it out as written instead.
   - It has slots for close, share and copy source.
   - It starts from the row's zoom and gives its zoom back on close.
   - The building blocks are public too: a tap on empty diagram space, a long press, showing a given diagram, and a viewport snapshot on Kotlin as on iOS.
3. **The platform-neutral value types move into the cores before 1.0.**
   - These are the style, options, zoom, fit, adaptation, colour scheme, colour tokens, colours, state, tap event, element and viewport, now in `merfolk-android` and `MerfolkUIKit`.
   - They move into `merfolk-core` and `MerfolkCore`, so a later Compose Multiplatform or macOS view can use them without breaking the API.
   - What holds a platform type stays in the UI modules, or becomes an extension there: a `Typeface`, drawing into a `Canvas` or `CGContext`, a `UIColor` initialiser.
4. **Validation: an API, JSON and a command-line check.**
   - Both cores get `validate()`. Its first answer is what the phone will do with a source: draw it, draw it with warnings, or fail.
   - It also says:
     - whether Mermaid 12.2.0 accepts it (the strict verdict);
     - the Mermaid diagram type id;
     - the diagnostics, each with the stage it came from (parse, layout or a limit) and a fix hint for the common mistakes a model makes.
   - Diagnostics get a JSON form shaped like the Language Server Protocol's, and a plain-text form to feed back to a model.
   - A `merfolk check` command (a self-contained jar, and a Swift executable for Linux) wraps it, for a server gate, a CI step or an MCP tool.
   - Hints never change the verdict.

The review's fifth question, whether a source's colours should keep beating the app's, was not asked. The review's recommendation stands as a proposal: keep Mermaid's precedence and add an opt-in policy and contrast floor.

## Consequences

- Breaking changes before 0.1.0 or in a 0.x minor release, listed in the CHANGELOG:
  - imports change for the moved types;
  - iOS's zoom properties and SwiftUI's fit modifier are replaced;
  - Android's `MermaidZoom.isEnabled` becomes the gestures field, so "zoom off" keeps sideways panning, as on iOS.
- Each change is designed once, in a dated design doc with the exact names for both languages, then ported line by line, as the rest of merfolk is.
- The full-screen viewer needs the moved types and the new zoom value first, so it comes after them. Validation does not depend on either and can go in parallel.
- `merfolk-core` should be on Maven Central with 0.1.0 so a server can depend on it.

## Alternatives considered

- **Fix only Android's pan and keep iOS's properties.** This would leave two vocabularies, and no two-finger pan or viewer preset.
- **Ship only the building blocks and a recipe for full screen.** This would mean a smaller API, but every chat app writes the same viewer.
- **Leave the types where they are until a multiplatform view is built.** Moving them then is a breaking change after 1.0.
- **Validation as an API and JSON only, or with automatic repair.** Repair can come later, without changing the verdict or the format.

## History

- 2026-11-29T06:40-08:00 — Accepted (owner answers recorded).
