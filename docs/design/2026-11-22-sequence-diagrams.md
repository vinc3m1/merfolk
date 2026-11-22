# Sequence diagrams

Milestone 4 of the [native architecture doc](2026-11-16-native-architecture.md): Mermaid 12.2.0's sequence diagrams parsed, laid out and drawn in both cores, a participant row the views keep in sight on a phone, and a transcript a host can ask for instead. Built on [the diagram families plumbing](2026-11-22-diagram-families.md).

- **Date**: 2026-11-22T05:15-08:00
- **Revised**: 2026-11-22T06:15-08:00 (review fixes: JSON nested past 64 levels is `MF2103`; `JsObject` sets keys in O(1); message labels one em lower, as Mermaid's `dy`; autonumbers written as JavaScript writes them; `else`, `and` and `option` are elements; the views derive the participant and activation fills again from host colours)
- **Revised**: 2026-11-22T08:45-08:00 (visual audit against Mermaid 12.2.0: wrapped labels follow wrapLabel, a word too wide broken with hyphens and a label with its own line break left unwrapped; participant and note text 16 points; outlines and lifelines 2 wide; actor, boundary and control circles in the background colour; autonumber circles radius 12; the phone fit never splits a word and wraps block labels at least a participant wide; see docs/research/2026-11-22-visual-audit.md)
- **Status**: built in both cores and all four views (Kotlin first, then Swift line by line); every sequence fixture passes in both languages with no pending markers.

## Parser and model

`SequenceLexer` is the lexer jison compiles from `sequenceDiagram.jison`. The first rule that matches wins. Keywords match case-insensitively and need `\b` after them. Start conditions form a stack, and popping never removes `INITIAL`. At the end of the text `$` gives one `NEWLINE`, then end-of-file. The `ACTOR` pattern is matched greedily in linear time, not by backtracking. Mermaid first turns `#name;` entities into placeholders. The lexer reads a view of the text of the same length with those placeholders in place (`ﬂ` for `#`, `ß` for `;`), so ranges stay true to the source. `SequenceParser` is the grammar, plus the rules of `sequenceDb.ts`:

- `addActor` and its redeclaration rules;
- the participant before and after each one;
- box membership (`MF1104`);
- activation counts (`MF1101`);
- the checks `create` and `destroy` make on the next message (`MF1102`, `MF1103`);
- `link`, `links` and `properties`, read as `JSON.parse` reads them, keys in JavaScript's order (array-index keys first);
- box colours, read with the `CSS.supports` check that jsdom makes;
- the three ways to turn wrapping on: `%%{wrap}%%`, a top-level `wrap`, `sequence.wrap`.

Participant data (`A@{ "type": "database", "alias": "DB" }`) goes through the shape data YAML reader. Everything Mermaid accepts is in the model:

- every participant type;
- aliases;
- boxes;
- every arrow, the half arrows included;
- activations;
- notes;
- `loop`, `alt`/`else`, `opt`, `par`/`and`, `par_over`, `critical`/`option`, `break` and `rect`;
- `autonumber` with its start, step and `off`;
- links and link menus, kept as data and never opened;
- `title`, `accTitle` and `accDescr`.

The model is the event list Mermaid's database keeps: messages, notes, block starts and ends, activations and autonumber changes, in source order.

Strict mode accepts and rejects what Mermaid does on all 400 sources of the oracle corpus, and on 4,500 generated ones run once against Mermaid in Node, with no disagreement. Lenient mode skips a statement Mermaid's database throws on, with the family's diagnostics (conformance/diagnostics.md, "Sequence diagrams").

## Layout

`SequenceLayout` ports the arithmetic of `sequenceRenderer.ts` under the `neo` look, in the order Mermaid's code runs it, with merfolk's text measurement in place of the browser's. The ported parts:

- the `bounds` model (`updateBounds`, `insert`);
- participant margins from the widest message between neighbours;
- the neo participant row: a 44-unit glyph band, 6-unit gaps and the label;
- loop widths, and labels drawn in brackets;
- `boundMessage` for messages and self-messages;
- notes and activations;
- the corrections for created and destroyed participants;
- the footer row (`mirrorActors`) and boxes;
- the final view box, with the title and the neo look's extra space.

Floats follow tools/check-float-ops.sh. The Kotlin and Swift layouts give the same bits on every fixture.

Where Mermaid's maths breaks, merfolk draws what it can:

- An empty block has no bounds (Mermaid gets NaN) and moves nothing.
- A lifeline ends at the diagram's bottom. Mermaid leaves it at y 2000, cut by the view box.
- A participant type merfolk does not know is drawn as a box.
- The title is centred over the diagram.
- `#name;` entity codes are drawn as written. Mermaid's browser decodes them.

## Scene

`SequenceScene` draws what `svgDraw.js` draws, in merfolk's draw ops:

- participant boxes, and the glyphs of the seven other participant types (actor, boundary, control, entity, database, collections, queue);
- lifelines;
- message lines with the sequence heads from `SceneMarkers`;
- autonumber circles, the number written as JavaScript's `String()` writes it (`JsNumber`: shortest round-trip digits, worked out in both cores, since Kotlin and Swift write `12345678.5` and large numbers otherwise);
- notes;
- block frames with their label tabs and section dividers;
- activations;
- boxes, and `rect` backgrounds (nested ones drawn in reverse order of their ends, so the inner one is on top).

Colours are Mermaid's own theme names, so host and source overrides apply. Per-participant slots (`actorFill[k]`, `activationFill[k]`) follow the redux palette by participant index. A sequence scene carries its own palettes, light and dark. The views resolve host colours onto the scene's token list instead of the flowchart's, so the 158 flowchart `scene.json` files did not change. The slots and `rect`'s fill are derived from other colours (`actorBkg`, `mainBkg`, the palette slots), so a view derives them again from the colours it resolved (`ResolvedColors.scenePalette`): a host's `actorBkg` reaches the participants, and a host that ignores the source's `themeVariables` drops them from the fills too.

Element ids are `participant:<id>`, `message:<i>`, `note:<i>`, `block:<i>` and `box:<i>`; a block's `else`, `and` and `option` are `block:<i>` elements too (their section, read as "else: bad"), so a screen reader hears each branch's condition. The element table lists participants, notes, messages, blocks and boxes. The reading order is the participants, then everything else in source order. A message reads "Alice to Bob: Hello". Link menus are in the model; tap events do not carry them yet.

## Phone fit

For a bounded width, the adaptive policy climbs a short ladder. Each rung is kept only when it makes the diagram narrower:

1. `hideFooter`: the bottom row of participants is left out. The view keeps the top row in sight instead.
2. `wrapLabels`: messages, notes and participant names wrap at Mermaid's participant width, as `wrap` does, but a word is never split (a line is as wide as its widest word). Block labels wrap at least a participant wide, and at the block's widest message less the label box, taken off once (Mermaid takes it off again at every message, which wraps a busy block's label narrower than any of its messages).
3. `compactSpacing`: participants 100 wide and 20 apart (Mermaid's defaults are 150 and 50).

Rungs 2 and 3 run only while the diagram is still wider than the width allows at 11 points. This is the layout strategy doc's section 4.4 for sequences.

## The pinned participant row

A sequence scene has a `stickyHeader`: the top and bottom of the participant row, and the ops that draw it. When the row scrolls above the top of the visible area, each view draws those ops again at the visible top, over the diagram:

- `MermaidView` uses `getLocalVisibleRect` and a scroll listener on the view tree.
- Compose `Mermaid()` uses its bounds in the window.
- `MermaidUIView` watches the scroll offset of the nearest enclosing `UIScrollView`, plus its own zoomed viewport.
- SwiftUI `MermaidView` gets this through `MermaidUIView`.

The row stops at the diagram's bottom edge. A custom view draws it with `SceneRenderer.drawStickyHeader`. `MermaidDiagram.hasStickyHeader` says when there is one.

## Transcript

`LayoutPolicy.TRANSCRIPT` (`MermaidAdaptation.Transcript` on Android, `.transcript` on iOS) asks for the diagram as a list, wrapped to the view's width:

- the participants as chips;
- one row per message, such as `Alice → Bob: Hello`;
- notes on their own patch;
- blocks as indented sections under their keyword and label.

It is an ordinary scene with the same element ids, so taps, TalkBack and VoiceOver work as on the diagram. Other families ignore the policy and draw adapted. The policy name is new public API.

## Streaming

The streaming session cuts at complete statements as for flowcharts. A block is drawn from its opening line on: the cut text's open blocks are closed at its end, as lenient mode closes them, and their `MF1005` is held back until the source is complete. Ids only grow. The `sequence-stream` fixture checks every prefix of a diagram.

## Oracle agreement

| Corpus | Fixtures | Mermaid accepts | Mermaid rejects | Kotlin agree | Swift agree |
|---|---|---|---|---|---|
| `mermaid-sequence` | 400 | 391 | 9 | 400 | 400 |

All 400 are in the category `agree` in both languages. Strict mode rejects the 9 that Mermaid rejects. On the 391 that both accept, the strict model matches Mermaid's database: actors, boxes, every message line type, created and destroyed actors, and links.

## Not done

- `properties` values with `&` or HTML: Mermaid sends them through DOMPurify, which merfolk does not port.
- `details` reads its menu from the web page, so merfolk ignores it (`MF2102`).
- A `links` or `properties` value nested more than 64 levels deep is ignored (`MF2103`). Mermaid keeps it, but freeing or comparing such a value walks its nesting, which ran out of stack on an iOS render thread.
- Mermaid's popup menus for links are not drawn, and the links are not in tap events yet: only in the model.
- Entity codes are drawn raw, as above.
- An Android `MermaidView` hosted in Compose through `AndroidView` (as the Android demo's View variant is) does not pin its participant row: Compose's scroll and clip are invisible to `getLocalVisibleRect` and fire no scroll listener. In a View hierarchy (`ScrollView`, `NestedScrollView`, `RecyclerView`) it pins; Compose apps use `Mermaid()`, which pins.

## Checked on devices

2026-11-22, on an iPhone 17 simulator (iOS 27.0) and a Pixel 9 emulator (Android 37) created for this work and deleted after: the demo's sequence sample draws in UIKit, SwiftUI, Android Views and Compose, light and dark; the participant row stays pinned while the page scrolls in UIKit, SwiftUI, Compose and a `MermaidView` in a `ScrollView` (with `clipToPadding`); the transcript draws as a list. The demos' UI test that every sample reaches ready passes with both sequence samples. The first simulator run found the iOS views drawing a sequence diagram with neo-lite's palette (no text, lines or notes); fixed, with a test.
