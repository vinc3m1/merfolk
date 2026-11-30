# Renderer test set

The inputs of the golden-image tests (docs/testing.md, "Golden images"). Two kinds of case:

- **Scene cases** (`<group>/<name>/`, 77 of them): a committed `scene.json` that each platform's
  `SceneRenderer` draws, with no parser, measurer or layout involved. They test the renderer as a
  stage of its own.
- **View cases** (`views/<name>/`, 4 of them): a `source.mmd` that each platform's real view draws, end
  to end. They are the small integration set.

## Scene cases

```
<group>/<name>/
├── case.json    # what the case shows and how to draw it
└── scene.json   # the scene, in the corpus's scene.json format (conformance/README.md)
```

`case.json`:

| Key | Required | Meaning |
|---|---|---|
| `description` | yes | One sentence: what the image shows. |
| `from` | no | The conformance fixture the scene was copied from (`flowchart-layout/edge-marks`). Without it the case is hand-made. |
| `fromAdapt` | no | With `from`: the scene is the one in the fixture's `adapt.json`, viewport case N (0 first), rather than its `scene.json`. |
| `schemes` | no | `["light", "dark"]` (the default) or one of them: an image per scheme. |
| `scale` | no | Pixels per diagram point, 2 by default; 1 for scenes 700 points wide or more, 4 for the zoomed case. |
| `scrollX`, `scrollY` | no | Diagram points: draw what a view shows scrolled that far, with the pinned header and column drawn over it. |
| `contrast` | no | `"standard"` (the default) or `"high"`: draw with high contrast, the contrast floor of docs/design/2026-11-30-host-styling.md, section 3. |

**The scene is a frozen copy.** It is not regenerated with the corpus, so a change to the core moves
only the corpus's own `scene.json` files and a change to the renderer moves only the golden images.
`tools/render-cases.sh status` lists the cases whose fixture has changed since the copy; that is
expected after a core change and fails nothing. To draw the new scene instead, `tools/render-cases.sh
refresh CASE...` copies it again, and then the goldens are recorded again on both platforms. `tools/render-cases.sh
add CASE FIXTURE "DESCRIPTION" [ADAPT_INDEX]` makes a new case. The scene.json reader round trip
(`SceneJsonReaderTest` in both languages) also reads every scene here, so a hand-edited scene that the
reader would misread fails there.

The groups: three cases for each of the 21 families, chosen for the renderer features they draw
(markers, dashes, gradients, turned text, styled spans, literal colours, clusters, every shape), and
`edge-cases/` (right-to-left text and spans, CJK, emoji, hyphenated words, every flowchart shape, every
sequence arrow, edge strokes, icon placeholders, a zoomed drawing, a pinned header and a pinned column), and
`host-style/` (hand-made from the host-style fixtures' `styled.json`: the contrast floor on white-on-white
text and links, light and dark, and on a message over a black sequence `rect`; and a source's colours
dropped by `colorsFromHost`).

## View cases

```
views/<name>/
├── view.json    # description, width (points), schemes
└── source.mmd
```

The view tests set the source on `MermaidView` (Android), `MermaidUIView` (iOS) and, for
`flowchart-subgraphs`, the Compose `Mermaid()` and the SwiftUI `MermaidView`, `width` points wide, and
compare what the view draws once its render is ready. These go through every stage, so a core change
can move them too; keep the set small.
