# Visual audit: flowchart, sequence, state, class and ER against Mermaid 12.2.0

- **Date**: 2026-11-22T08:50-08:00
- **Scope**: how merfolk draws the five supported families, compared picture by picture with what Mermaid 12.2.0 draws for the same source, and the fixes that came out of it. Starts from one known bug: label wrapping split words in the middle (the sequence guard `[everything in stock]` drew as `[everythin / g in stock]` in the iOS demo at a phone's width).

## Method

1. **Sources.** 42 sources from the harvested oracle corpora (`conformance/fixtures/mermaid-<family>/`), all of which Mermaid accepts and which set no theme or look of their own: 10 flowcharts (shapes, edge ends, styled links, subgraphs, Markdown and wrapped labels), 9 sequence diagrams (every participant type, boxes, blocks, `rect`, notes, activations, autonumber), 8 state diagrams (composites, concurrency, forks and joins, notes, multi-line labels), 8 class diagrams (members, generics, notes, namespaces, relations) and 7 ER diagrams (attributes, styles, subgraphs, every cardinality), plus the demos' sequence sample.
2. **Mermaid.** Each source rendered by `mermaid.render` with Mermaid's defaults (redux-color, neo) in headless Chromium (Playwright, Chrome for Testing), screenshot at 2x, and the SVG kept. Computed styles (fill, stroke, stroke width, dash array, font size) of every drawn element were read in the browser, so stroke widths and dashes are compared as numbers, not by eye.
3. **merfolk.** The Kotlin core's scene for each source, under a measurer built on AWT's Arial (the font Mermaid falls back to in the browser, so font metrics mostly drop out of the comparison), drawn to PNG by a throwaway Java2D renderer in test code, as authored and at 402 points under the adaptive policy. The scene's draw ops were listed with their resolved colours, stroke widths and dashes, the same way as Mermaid's. Neither the harness nor the images are committed.
4. **Devices.** The demos' sequence sample on an iPhone 17 simulator (iOS 27) and an Android emulator (API 36), at phone width, before and after the fixes.
5. Every pair was looked at side by side; each difference a reader would notice is listed below.

## Findings

| # | Family | What a reader sees | Mermaid 12.2.0 | Outcome |
|---|---|---|---|---|
| 1 | all | A word split in the middle when it is wider than the wrap width (`[everythin / g in stock]`), on both platforms: StaticLayout and CoreText break inside any word that does not fit. | HTML labels never split a word: the label's box (a CSS table) grows to the widest word. Sequence's `wrapLabel` breaks an over-long word character by character with a hyphen, keeping a word that reaches the width only at its last character whole. | **Fixed.** `TextRequest.breakWords`: off, every measurer wraps at the widest word when that is wider; on, Mermaid's `breakString` rule with `Line.hyphen`. In the test measurer, `LabelWrap`, both platform measurers and both renderers. |
| 2 | sequence | A wrapped label with a `<br>` of its own was wrapped again. | `wrapLabel` leaves such a label unwrapped. | **Fixed.** |
| 3 | sequence | On a phone, block labels wrapped in 30 to 80 points even when the block spans the diagram (`[unti- / l / deliv- / ered]`). | Mermaid takes the label box (50) off the block's running width at every message, so a busy block's label wraps narrower than any message in it; with the phone fit's compact participants this went down to a few characters. | **Fixed** for the phone fit only: block labels wrap at least a participant wide, the label box taken off once, and the phone fit never splits a word. As authored, Mermaid's arithmetic stands. |
| 4 | sequence | Participant names and notes in 14-point text next to 16-point messages. | 16 for all three: `setConf` copies the top-level `fontSize` onto them. | **Fixed.** |
| 5 | sequence | Autonumber circles radius 6, so numbers from 10 up spilled out of them and were hard to read. | Radius 12: the marker scales with its line's stroke, which `.actor-man circle, line` (meant for the actor figure, but unscoped) makes 2. | **Fixed.** |
| 6 | sequence | Thin (1) participant outlines, lifelines and glyph strokes. | 2 (the theme's `strokeWidth`, and the unscoped `line` rule for lifelines). | **Fixed.** |
| 7 | sequence | Actor, boundary and control circles tinted; the control's arrowhead in the border colour. | Those circles are filled with `actorBkg` (white); the arrowhead with the participant's fill and a 1.2 outline. Entity, database, queue and collections keep the tint. | **Fixed.** |
| 8 | ER | Non-identifying relationships dashed 8, 8. | The neo look draws every dashed or dotted edge 2 on, 2 off (`generateDashArray`), over the stylesheet. | **Fixed.** |
| 9 | class | Dashed relations 3, 3; dotted note links 1, 2. | 2, 2 for both (as row 8). | **Fixed.** |
| 10 | state | A note's line thin, grey, 3, 4. | Drawn as a dashed edge: edge colour, edge width, 2, 2. | **Fixed.** |
| 11 | class | Compartment dividers 1 wide. | As wide as the box's outline (2). | **Fixed.** |
| 12 | ER | Lines between attribute rows and columns 1 wide (a styled entity's 4-wide outline had 1-wide rows). | Each row's rectangle has the entity's stroke. | **Fixed.** |
| 13 | flowchart, state, class, ER | The frontmatter `title` is not drawn. | Drawn centred above the diagram (`flowchartTitleText`, `statediagramTitleText`, `classDiagramTitleText`, `erDiagramTitleText`, 14 px, 25 above). Sequence titles were already drawn. | **Later**: a title band for four families, both cores; the models already hold the title. |
| 14 | class, state | Notes in palette slot 7 (pale yellow, 1-wide `#FACC15` border); class note lines centred. | `noteBkgColor` `#FFF5AD`, a 2-wide border (`#FACC15` in class, the node border in state), text left-aligned. | **Later**: needs `noteBkgColor` and `noteBorderColor` in the shared palettes (the class design doc already defers this to the families together). |
| 15 | state | The end state's ring black, its dot small. | Ring and dot in the node border colour, a larger dot. | **Later** (small). |
| 16 | ER | Where two relationships leave one side of an entity close together, their markers touch (`CUSTOMER` in the docs' order example). | Dagre spreads the ends further. | **Later**: port spacing for marked ends. |
| 17 | sequence | On a phone, a short block's label can reach a few points past the block's right edge. | The same geometry (label centred right of the tab), at Mermaid's widths. | **Later** (small). |
| 18 | flowchart, state, class, ER | Edges are Pele's splines, layouts are Pele's, subgraph titles sit at the left. | Dagre's orthogonal routes with rounded corners, titles centred. | **Deliberate**: the layout is a bit-exact Pele port (layout strategy doc); Pele moves a cluster title along the top so edges do not run through it. |
| 19 | state, class | Edge labels, notes and members in 12-point text. | 14 px. | **Deliberate**: Pele's sizes (0.875 of the font), kept with its line heights (class design doc). |
| 20 | all | Rows, notes and boxes slightly shorter than Mermaid's. | HTML labels have a CSS line height of 1.5. | **Deliberate**: native text uses the platform font's line height. |
| 21 | flowchart | `<diagram-type>` drawn as written. | DOMPurify drops it as an HTML tag. | **Deliberate**: DOMPurify is not ported (parser choices). |
| 22 | ER | A crow's foot on a very short edge drawn whole. | Drawn squashed. | **Deliberate** (merfolk is clearer). |
| 23 | sequence | Message text crosses lifelines; a self-message's number circle overlaps its text. | The same. | **Deliberate**: Mermaid's geometry, kept. |
| 24 | sequence | On a phone the diagram can be wider than the screen and pans. | Not applicable. | **Deliberate**: the readable fit keeps text at 11 points or more rather than shrinking it further. |

Shapes, arrowheads, cross and circle ends, thick and dotted flowchart edges, `classDef` and `linkStyle` colours, cluster palette slots, shadows, activations, block frames and section lines, `rect` backgrounds, boxes, every participant glyph's geometry, ER cardinality markers and class relation markers matched.

## The wrapping rule in one place

`TextRequest.breakWords` is the one switch:

- **Off** (every family's HTML-label text, the planner's narrower wraps): no word is ever split. When the widest word is wider than `maxWidth`, lines are filled at that word's width; `overflowed` is still against `maxWidth`. This is what a Mermaid HTML label does: its box is a CSS table, which grows to its min-content width.
- **On** (sequence messages, notes, participant names, box names and block labels when Mermaid wraps them; the transcript): Mermaid's `wrapLabel`. A word wider than `maxWidth` that starts a line is broken one character (grapheme cluster on the platforms, scalar in the test measurer) at a time, each piece ending after the character that brings it to at least `maxWidth`, with a hyphen drawn after it and counted in its width. A word that reaches the width only at its last character stays whole, which is how `[everything in stock]` now draws at a phone's width. The phone fit turns this off: Mermaid's hyphenation is for the diagram as authored.

Test measurer choice 18 in conformance/README.md is the normative text; the fixtures are `test-measurer/long-word-widens-wrap`, `break-words`, `break-words-fits-at-last-character`, `break-words-combining-mark`, `break-words-word-that-fits`, `sequence-scene/wrap-long-words` and `sequence-phone-fit/checkout-blocks`. Both platform measurers have device tests for the same three cases (`StaticLayoutTextMeasurerTest`, `CoreTextMeasurerTests`).

## Decision log

- 2026-11-22T08:50-08:00 — Audit done; rows 1 to 12 fixed in both cores, both platform measurers and both renderers, with fixtures; rows 13 to 17 left for later; rows 18 to 24 kept on purpose.
