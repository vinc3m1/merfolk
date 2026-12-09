# Flowcharts: what merfolk supports

Every feature of Mermaid's flowcharts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:36-08:00
- **Revised**: 2026-12-09T03:14-08:00 (review fixes: shape and edge data merfolk or Mermaid cannot read, a label that is a number, header directions Mermaid does not know, emoji in ids, the icon and image shapes parameter by parameter, how the steps are drawn, which labels wrap and where a long word breaks, nested subgraphs, the subgraph theme colours, theme colours Mermaid rejects, and what is drawn differently versus not supported)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:05-08:00 (a link to an edge's id: strict mode rejects a source Mermaid accepts, and why)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 1,558 sources, 1,530 accepted and 28 rejected)

| | |
|---|---|
| What it is | Nodes (boxes and some fifty other shapes) joined by edges (arrows and lines), which can be grouped in subgraphs. |
| Starts with | `flowchart` or `graph`, then a direction or none; `flowchart-elk` is read as `flowchart` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [1,558 of 1,558](../../conformance/fixtures/mermaid-flowchart/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (1,530 accepted, 28 rejected), and on the 1,530 it reads the same diagram: the same direction, nodes, labels and their kind (plain or Markdown), shapes, icon and image fields, edges with their ends, lines, marks, lengths, labels, ids and animation fields, subgraphs with their titles, members and directions, `classDef`s, classes and styles, `linkStyle`s and curves, links, link targets and tooltips, and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's flowchart database holds none, so a source's `curve`, `nodeSpacing` or theme is not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images and a one-off side-by-side audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Laid out by merfolk's own layered layout (a port of Pele's), not ELK or dagre, so where nodes sit, how edges bend and where subgraph titles go differ from Mermaid's ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). Node sizes follow Mermaid's own shape code; text is in the app's font, so sizes differ a little. In a view of fixed width merfolk tightens the spacing, wraps labels and turns a left-to-right diagram top to bottom when it would be too small to read ([below](#at-a-phones-width)). |
| Drawn differently | Positions (merfolk's layered layout, not ELK); the three curly-brace comment shapes; icons and images (a placeholder box), an icon's `form: circle` and `label`, an image's `constraint`; animation through a class; character codes (drawn as written); the frontmatter title (not drawn); where a long word breaks; the curves other than `basis` and `linear`; Font Awesome and custom icons in labels (drawn as text); the ellipse and `state` shapes; an `icon` shape with no icon; subgraphs that list each other; HTML and math (drawn as written); and the closer, narrower and turned layouts at a phone's width. |
| Data only | Animation (`animate`, `animation`), callbacks with and without arguments, links, link targets and tooltips: handed to the app, never run or opened. |
| Ignored | The previous appearance (`theme`, `look`), a collapsed subgraph (drawn open), sizes in units other than `px`, CSS properties merfolk does not draw, the layout engine, `minNodeWidth`, `padding`, `diagramPadding`, `subGraphTitleMargin`, `titleTopMargin`, `htmlLabels`, `arrowMarkerAbsolute`, and `useMaxWidth`, `theme`, `look` and `layout` in the `flowchart:` section. |
| Not supported | Shape data and edge data merfolk's YAML reader does not read, and a shape-data `label` that is a number; direction `BR`; edges whose two ends do not match; a link to an edge's id; `swimlane-beta`; a page's own CSS; settings from the web page (`mermaid.flowchartConfig`, a theme for flowcharts only); more than 2,000 nodes or 1,000 subgraphs, subgraphs nested 64 deep, or more than 100,000 parts to lay out (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/flowchart.html) · merfolk's flowchart design: [parser](../../conformance/README.md#the-flowchart-parser), [layout and drawing](../../conformance/README.md#layout-theme-and-scene), [phone fit](../design/2026-11-21-phone-fit-planner-tier-1.md), [layout strategy](../design/2026-11-01-layout-strategy.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#codes) |

The tables follow the headings of Mermaid 12.2.0's flowchart page, then list [every flowchart setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## A node (default)

| Feature | Example | Status | Details |
|---|---|---|---|
| A node named by its id | `id` | Supported | The id is drawn in a rectangle. |
| `graph` instead of `flowchart` | `graph LR` | Supported | The same diagram. |
| The word `end` in lower case as a node | `end --> B` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'end' has no subgraph to close"). `End`, `END` and `end` inside a label are fine, in both. |
| A node whose id starts with `o` or `x` after a link | `A---oB`, `A---xB` | Supported | Read as Mermaid reads it: a circle or cross end on an edge to `B`, not an edge to `oB`. Write `A--- oB` or `A---OB` for a node `oB`, as Mermaid's page says. |

## A node with text

| Feature | Example | Status | Details |
|---|---|---|---|
| Text in the box | `id1[This is the text in the box]` | Supported | |
| Text set again later | `A[first] --> B` then `A[second]` | Supported | The last text wins; a bare mention of the id keeps it, as in Mermaid. |

### Unicode text

| Feature | Example | Status | Details |
|---|---|---|---|
| Unicode in quotes | `id["This ❤ Unicode"]` | Supported | |

### Markdown formatting

| Feature | Example | Status | Details |
|---|---|---|---|
| A Markdown label | ``markdown["`This **is** _Markdown_`"]`` | Supported | Bold and italic, read as Mermaid's Markdown reader (marked) reads them; code spans, links and other Markdown shown as their text, as Mermaid shows them. Mermaid's page sets `htmlLabels: false` for this example; merfolk draws the same either way (that key is ignored with info `MF2008`, [settings](common.md#settings)). |
| Line breaks in a Markdown label | ``newLines["`Line1`` / ``Line 2`"]`` | Supported | Each source line is a line; leading indentation is dropped. |

## Direction

| Feature | Example | Status | Details |
|---|---|---|---|
| Top to bottom | `flowchart TB`, `flowchart TD` | Supported | `TD` is the same as `TB`. |
| Bottom to top | `flowchart BT` | Supported | |
| Right to left | `flowchart RL` | Supported | |
| Left to right | `flowchart LR` | Supported | Turned top to bottom in a narrow view when it would be too small to read ([below](#at-a-phones-width)). |

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `flowchart LR` | Supported | merfolk's one look, neo-lite, is this appearance: Mermaid's node colours, outlines, shadows and arrowheads, and each subgraph coloured from the `redux-color` palette by its place in the diagram, as Mermaid colours it. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |
| The ELK layout (Mermaid 12's default) | `flowchart LR` | Drawn differently | merfolk lays every flowchart out with its port of Pele's layered layout: the same nodes, edges, labels and subgraphs, in different places. Why: deliberate; ELK's licence does not fit merfolk's ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre), [the decision on layout engines and ELK's licence](../decisions/0005-layout-engine-strategy-and-elk-licensing.md)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark, and one layout ([one look](../differences-from-mermaid.md#one-look)). |
| Theme and look for flowcharts only, from the web page | `mermaid.initialize({ flowchart: { theme: 'default', look: 'classic' } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram; the same keys in a diagram's own `flowchart:` settings are ignored ([settings](#settings)). The app sets colours with `MermaidStyle` ([theming guide](../theming.md)). Why: merfolk draws one look (deliberate); a call for Mermaid's settings is not built, and no decision records it. |

## Node shapes

Each bracket form gives the shape Mermaid's page names. Node sizes follow Mermaid 12.2.0's `neo` shape code, with a label area at least 120 wide (`minNodeWidth`) except in circles; on 2026-11-21 every shape was drawn by both and the sizes and label places agreed to within 0.1 point, except where a row says otherwise.

| Feature | Example | Status | Details |
|---|---|---|---|
| Rectangle | `id1[text]` | Supported | |
| Round edges | `id1(text)` | Supported | |
| Stadium | `id1([text])` | Supported | |
| Subroutine | `id1[[text]]` | Supported | |
| Cylinder | `id1[(Database)]` | Supported | The label sits a little low, as in Mermaid. |
| Circle | `id1((text))` | Supported | |
| Asymmetric | `id1>text]` | Supported | In a node over twice as tall as it is wide, merfolk keeps the notch to half the width; Mermaid's goes deeper, past the node's middle once it is over four times as tall as wide. |
| Rhombus (decision) | `id1{text}` | Supported | |
| Hexagon | `id1{{text}}` | Supported | |
| Parallelogram | `id1[/text/]` | Supported | |
| Parallelogram alt | `id1[\text\]` | Supported | |
| Trapezoid | `A[/Christmas\]` | Supported | |
| Trapezoid alt | `B[\Go shopping/]` | Supported | |
| Double circle | `id1(((text)))` | Supported | |
| A bracket inside an unquoted label | `id1[This is the (text) in the box]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, with the hint to quote the label). |

## Expanded node shapes

Shape data names a shape: `A@{ shape: name, label: "text" }`. Every name Mermaid 12.2.0 takes is read, and each row lists them all; the first is Mermaid's short name. The rows follow the headings of Mermaid's page, then the seven shapes its table of shapes lists without a heading of their own. Sizes and label places are Mermaid's, as for the bracket shapes. The shapes Mermaid draws without a label (the small, framed, filled and crossed circles, the fork, the hourglass and the bolt) are drawn without one by merfolk too.

| Feature | Example | Status | Details |
|---|---|---|---|
| Process (rectangle) | `A@{ shape: rect }` | Supported | Also `proc`, `process`, `rectangle`. |
| Event (rounded rectangle) | `A@{ shape: rounded }` | Supported | Also `event`. |
| Terminal point (stadium) | `A@{ shape: stadium }` | Supported | Also `terminal`, `pill`. |
| Subprocess (framed rectangle) | `A@{ shape: fr-rect }` | Supported | Also `subprocess`, `subproc`, `framed-rectangle`, `subroutine`. |
| Database (cylinder) | `A@{ shape: cyl }` | Supported | Also `db`, `database`, `cylinder`. |
| Start (circle) | `A@{ shape: circle }` | Supported | Also `circ`. |
| Odd | `A@{ shape: odd }` | Supported | The same shape as `id1>text]`. |
| Decision (diamond) | `A@{ shape: diam }` | Supported | Also `decision`, `diamond`, `question`. |
| Prepare conditional (hexagon) | `A@{ shape: hex }` | Supported | Also `hexagon`, `prepare`. |
| Data input/output (lean right) | `A@{ shape: lean-r }` | Supported | Also `lean-right`, `in-out`. |
| Data input/output (lean left) | `A@{ shape: lean-l }` | Supported | Also `lean-left`, `out-in`. |
| Data store (open at the sides) | `A@{ shape: datastore }` | Supported | Also `data-store`. |
| Priority action (trapezoid, base at the bottom) | `A@{ shape: trap-b }` | Supported | Also `priority`, `trapezoid-bottom`, `trapezoid`. |
| Manual operation (trapezoid, base at the top) | `A@{ shape: trap-t }` | Supported | Also `manual`, `trapezoid-top`, `inv-trapezoid`. |
| Stop (double circle) | `A@{ shape: dbl-circ }` | Supported | Also `double-circle`, `doublecircle`. |
| Text block | `A@{ shape: text }` | Supported | The label alone, with no outline, fill or shadow. |
| Card (notched rectangle) | `A@{ shape: notch-rect }` | Supported | Also `card`, `notched-rectangle`. |
| Lined/shaded process | `A@{ shape: lin-rect }` | Supported | Also `lined-rectangle`, `lined-process`, `lin-proc`, `shaded-process`. |
| Start (small circle) | `A@{ shape: sm-circ }` | Supported | Also `start`, `small-circle`. Filled with the line colour; no label. |
| Stop (framed circle) | `A@{ shape: fr-circ }` | Supported | Also `stop`, `framed-circle`. No label. |
| Fork/join (long rectangle) | `A@{ shape: fork }` | Supported | Also `join`. A filled bar, standing upright when the diagram runs across, as Mermaid draws it; no label. |
| Collate (hourglass) | `A@{ shape: hourglass }` | Supported | Also `collate`. No label. |
| Comment (curly brace on the left) | `A@{ shape: brace }` | Drawn differently | Also `comment`, `brace-l`. The node's box is Mermaid's; merfolk draws the brace's curves as quarter circles, a little rounder than Mermaid's. No fill and no shadow, as in Mermaid. Why: deliberate, merfolk draws curves from arithmetic alone ([layout and drawing, choice 2](../../conformance/README.md#layout-theme-and-scene)). |
| Comment right (curly brace on the right) | `A@{ shape: brace-r }` | Drawn differently | As `brace`. |
| Comment with braces on both sides | `A@{ shape: braces }` | Drawn differently | As `brace`. |
| Com link (lightning bolt) | `A@{ shape: bolt }` | Supported | Also `com-link`, `lightning-bolt`. No label. |
| Document | `A@{ shape: doc }` | Supported | Also `document`. |
| Delay (half-rounded rectangle) | `A@{ shape: delay }` | Supported | Also `half-rounded-rectangle`. |
| Direct access storage (horizontal cylinder) | `A@{ shape: h-cyl }` | Supported | Also `das`, `horizontal-cylinder`. |
| Disk storage (lined cylinder) | `A@{ shape: lin-cyl }` | Supported | Also `disk`, `lined-cylinder`. |
| Display (curved trapezoid) | `A@{ shape: curv-trap }` | Supported | Also `curved-trapezoid`, `display`. |
| Divided process (divided rectangle) | `A@{ shape: div-rect }` | Supported | Also `div-proc`, `divided-rectangle`, `divided-process`. |
| Extract (small triangle) | `A@{ shape: tri }` | Supported | Also `extract`, `triangle`. The label near the base, as in Mermaid. |
| Internal storage (window pane) | `A@{ shape: win-pane }` | Supported | Also `internal-storage`, `window-pane`. |
| Junction (filled circle) | `A@{ shape: f-circ }` | Supported | Also `junction`, `filled-circle`. No label. |
| Lined document | `A@{ shape: lin-doc }` | Supported | Also `lined-document`. |
| Loop limit (notched pentagon) | `A@{ shape: notch-pent }` | Supported | Also `loop-limit`, `notched-pentagon`. |
| Manual file (flipped triangle) | `A@{ shape: flip-tri }` | Supported | Also `manual-file`, `flipped-triangle`. |
| Manual input (sloped rectangle) | `A@{ shape: sl-rect }` | Supported | Also `manual-input`, `sloped-rectangle`. |
| Multi-document (stacked document) | `A@{ shape: docs }` | Supported | Also `documents`, `st-doc`, `stacked-document`. |
| Multi-process (stacked rectangle) | `A@{ shape: st-rect }` | Supported | Also `procs`, `processes`, `stacked-rectangle`. |
| Paper tape (flag) | `A@{ shape: flag }` | Supported | Also `paper-tape`. |
| Stored data (bow tie rectangle) | `A@{ shape: bow-rect }` | Supported | Also `stored-data`, `bow-tie-rectangle`. |
| Summary (crossed circle) | `A@{ shape: cross-circ }` | Supported | Also `summary`, `crossed-circle`. No label. |
| Tagged document | `A@{ shape: tag-doc }` | Supported | Also `tagged-document`. |
| Tagged process (tagged rectangle) | `A@{ shape: tag-rect }` | Supported | Also `tagged-rectangle`, `tag-proc`, `tagged-process`. |
| Folder | `A@{ shape: folder }` | Supported | Also `directory`. |
| Bucket | `A@{ shape: bucket }` | Supported | |
| Console (terminal window) | `A@{ shape: console }` | Supported | With its `>_` prompt. |
| Browser window | `A@{ shape: browser }` | Supported | |
| Person | `A@{ shape: person }` | Supported | |
| Bang (spiky burst) | `A@{ shape: bang }` | Supported | |
| Cloud | `A@{ shape: cloud }` | Supported | |
| A shape name Mermaid does not have | `A@{ shape: nosuch }` | Supported | Mermaid rejects it, and so does merfolk (`MF1006`, "No such shape"). Mermaid's own internal names written with capitals or `_` (`squareRect`, `lean_right`, `labelRect`) are rejected the same way, as Mermaid rejects them. |
| A label in shape data | `A@{ shape: rect, label: "This is a process" }` | Supported | Read as a Markdown label, as in Mermaid, unless `labelType: text`. The label must be text: for a number or `true`, see the next row. |
| A label that is a number or `true`/`false` | `A@{ shape: circle, label: 2024 }`, `A@{ label: true }` | Not supported | Mermaid takes it as the text `2024`. merfolk gives warning `MF2004` ("Shape data with a 'label' that merfolk cannot read is not supported yet"): the views leave out the whole statement, an edge on the same line included, so `A@{ shape: circle, label: 2024 } --> B` draws neither the edge nor `B` (and a diagram with nothing else fails); strict mode rejects the source. Quote it: `label: "2024"`. Why: not yet ([`MF2004`](../../conformance/diagnostics.md#mf2004)). |
| Shape data Mermaid's YAML reader rejects | `A@{ shape: rect, shape: circle }`, `A@{ label: "a\qb" }` | Supported | Rejected, as in Mermaid. A key given twice, an unknown escape in a double-quoted string, or a control character. Mermaid rejects the source, and so does merfolk (`MF1007`, "Mermaid cannot read this shape data: the key 'shape' is given twice"); the views skip the statement. |

## Special shapes

| Feature | Example | Status | Details |
|---|---|---|---|
| Icon shape: the icon | `A@{ icon: "fa:user" }` | Drawn differently | The icon is not drawn: a box with a cross stands in its place. `Merfolk.validate` (and `merfolk check`) warns with `MF2009`; the views draw without a word. The icon's name is in the parsed diagram (`FlowNode.asset.icon`). Why: not decided yet; merfolk has no icon packs and never fetches anything ([icon and image shapes](../differences-from-mermaid.md#flowchart-icon-and-image-shapes)). |
| Icon shape: `form: square` or `rounded`, or none | `A@{ icon: "fa:user", form: "rounded" }` | Supported | The frame around the icon's place, as Mermaid frames it. |
| Icon shape: `form: circle` | `A@{ icon: "fa:user", form: "circle" }` | Drawn differently | A circle around the icon's place, outlined in the border colour, where Mermaid fills it with the node colour. |
| Icon shape: `label` | `A@{ icon: "fa:user", label: "User Icon" }` | Drawn differently | Drawn as text below (or above) the icon's place, with no background; Mermaid puts a grey background behind it. |
| Icon shape: `pos` | `A@{ icon: "fa:user", label: "User", pos: "t" }` | Supported | `t` puts the label above, `b` (the default) below, as in Mermaid. |
| Icon shape: `h` | `A@{ icon: "fa:user", h: 60 }` | Supported | The size of the icon's place (48 square when not set), as Mermaid sizes the icon. |
| Image shape: the image | `A@{ img: "https://example.com/image.png" }` | Drawn differently | The image is not fetched: a box with a cross stands in its place, 48 square when `w` and `h` are not set (Mermaid uses the image's own size). `MF2009` from `Merfolk.validate`, as for icons; the URL is in the parsed diagram (`FlowNode.asset.image`). Why: not decided yet ([icon and image shapes](../differences-from-mermaid.md#flowchart-icon-and-image-shapes)). |
| Image shape: `label` and `pos` | `A@{ img: "https://example.com/image.png", label: "Image Label", pos: "t" }` | Supported | The label below the image's place, or above with `pos: "t"`. |
| Image shape: `w` and `h` | `A@{ img: "https://example.com/image.png", w: 60, h: 60 }` | Supported | The place is `w` by `h`, `w` at least 120 with a label, as in Mermaid. Each is drawn within 0 to 10,000 (Mermaid takes any number; a negative one puts its label outside the node). |
| Image shape: `constraint` | `A@{ img: "https://example.com/image.png", h: 60, constraint: "on" }` | Drawn differently | With `on`, Mermaid keeps the image's own proportions at height `h`; merfolk does not know them, so the place is `h` square. `off` (the default) is as Mermaid draws it. |

## Links between nodes

| Feature | Example | Status | Details |
|---|---|---|---|
| A link with an arrowhead | `A-->B` | Supported | Mermaid's `neo` arrowhead, its tip on the node's outline. |
| An open link | `A --- B` | Supported | |
| Text on a link | `A-- This is the text! ---B`, `A---\|This is the text\|B` | Supported | On a patch of the edge label colour, as Mermaid draws it. Text quoted after `--` or between the bars can hold `--` and `\|`. |
| A link with an arrowhead and text | `A-->\|text\|B`, `A-- text -->B` | Supported | |
| Dotted link | `A-.->B` | Supported | |
| Dotted link with text | `A-. text .-> B` | Supported | |
| A `.` in unquoted dotted link text | `A-. v1.2 .-> B` | Supported | Mermaid rejects it (its compiled lexer never matches a `.` there), and so does merfolk's strict parser (`MF1004`). The views draw the link with its label and give error `MF2005`. Quote the text: `A-. "v1.2" .-> B`. |
| Thick link | `A ==> B` | Supported | |
| Thick link with text | `A == text ==> B` | Supported | An unquoted `=` in the text is like the `.` above: Mermaid rejects it, the views draw it with `MF2005`. |
| An invisible link | `A ~~~ B` | Supported | Laid out like any edge, nothing drawn; a label on it is drawn, as in Mermaid. |
| Chaining of links | `A -- text --> B -- text2 --> C` | Supported | |
| Several nodes on one side | `a --> b & c--> d`, `A & B--> C & D` | Supported | Every node before the link to every node after it, in Mermaid's order. `&` needs a space on both sides: Mermaid rejects `A &B`, and so does merfolk (`MF1003`); `A&B` is one id, in both. |
| An id on an edge | `A e1@--> B` | Supported | `class` and edge data (`e1@{ … }`) can name the edge by it, as in Mermaid. |
| Turning an animation on | `e1@{ animate: true }` | Data only | The edge is drawn still. The flag is in the parsed diagram: `FlowEdge.animate`, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). Why: not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences), "Animation"). |
| Choosing the animation's speed | `e1@{ animation: fast }` | Data only | As `animate`: `FlowEdge.animation` holds the speed as written (`fast` or `slow`), and the edge is drawn still. |
| Animation through a class | `classDef animate stroke-dasharray: 9\,5,stroke-dashoffset: 900,animation: dash 25s linear infinite;` then `class e1 animate` | Drawn differently | The dashes are drawn; `stroke-dashoffset` and `animation` are ignored with no note, so the edge does not move. Mermaid animates it with CSS. Why: merfolk draws without CSS (deliberate), and animation is not decided yet. |

## New arrow types

| Feature | Example | Status | Details |
|---|---|---|---|
| Circle end | `A --o B` | Supported | Mermaid's `neo` circle, where Mermaid places it. |
| Cross end | `A --x B` | Supported | Mermaid's `neo` cross, where Mermaid places it. |

## Multi directional arrows

| Feature | Example | Status | Details |
|---|---|---|---|
| The same mark at both ends | `A o--o B`, `B <--> C`, `C x--x D` | Supported | Also dotted and thick (`<-.->`, `<==>`, `x==x`, `o-.-o`) and with text (`A <-- text --> B`). Where many edges leave one short side, two start marks can overlap a little ([layout and drawing, choice 10](../../conformance/README.md#layout-theme-and-scene)). |

### Minimum length of a link

| Feature | Example | Status | Details |
|---|---|---|---|
| Extra dashes for a longer link | `B ---->\|No\| E[End]`, `B -- No ----> E` | Supported | The link spans at least that many more ranks in merfolk's layout, as Mermaid asks of its own. |
| Extra dots or equals signs | `A -...-> B`, `A ====> B` | Supported | The lengths in Mermaid's table, up to 10. |

## Special characters that break syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| Text in quotes | `id1["This is the (text) in the box"]` | Supported | |

### Entity codes to escape characters

| Feature | Example | Status | Details |
|---|---|---|---|
| Character codes by number or name | `A["A double quote:#quot;"] --> B["A dec char:#9829;"]` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can; a `"` inside a quoted label has no other spelling. |

## Subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| A subgraph | `subgraph one` … `end` | Supported | Drawn as a box behind its nodes, coloured from Mermaid's palette by its place in the diagram. Membership, nesting and ids follow Mermaid's rules exactly ([subgraphs](../../conformance/README.md#subgraphs)). |
| An id and a title | `subgraph ide1 [one]` … `end` | Supported | |
| Nested subgraphs | `subgraph TOP` `subgraph B1` … `end` `subgraph B2` … `end` `end` | Supported | Each drawn as a box inside its parent, coloured by its place in the diagram. merfolk takes nesting up to 64 deep, which an app can change; deeper, the diagram fails ([limits](#limits)). |
| A title with spaces | `subgraph "One two"` … `end` | Supported | Mermaid makes the id up (`subGraph0` and so on), and so does merfolk. |
| Where the title is drawn | any subgraph | Drawn differently | At the subgraph's top left, or moved along the top to stay clear of edges coming in there; Mermaid centres it. Why: deliberate, merfolk's layout places titles away from edges ([visual audit](../research/2026-11-22-visual-audit.md), row 18). |

### Flowcharts

| Feature | Example | Status | Details |
|---|---|---|---|
| Edges to and from subgraphs | `one --> two`, `two --> c2` | Supported | The edge meets the subgraph's box. |

### Direction in subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| `direction` inside a subgraph | `subgraph B1` `direction RL` … `end` | Supported | `TB`, `TD`, `BT`, `RL` and `LR`. The last one directly inside the subgraph counts. |
| A subgraph whose nodes are linked from outside | `outside ---> top2` with `top2` inside | Supported | The subgraph loses its own direction and takes its parent's, as Mermaid's page says under "Limitation". A link to the subgraph itself keeps it. |

### Collapsible subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| A collapsed subgraph | `one@{ view: collapsed }` | Ignored | No note. The subgraph is drawn open, with its nodes and edges inside. Mermaid draws it as one node carrying the subgraph's title, with the edges that cross its border redirected to that node and those inside it dropped. Why: not decided yet; no decision records it. |
| An expanded subgraph | `one@{ view: expanded }` | Supported | The default, in both. |

## Markdown Strings

| Feature | Example | Status | Details |
|---|---|---|---|
| Markdown in node labels | ``a("`The **cat** in the hat`")`` | Supported | As [above](#markdown-formatting). |
| Markdown in edge labels | ``c -- "`Bold **edge label**`" --> d`` | Supported | |
| Markdown in subgraph titles | ``subgraph "`**Two**`"`` | Supported | |
| Wrapped automatically | a long Markdown label | Supported | At `wrappingWidth` (120) for nodes and 200 for edges, never splitting a word. |
| Plain labels wrapped automatically | `A[a long label that does not fit on one line]` | Supported | Labels that are not Markdown wrap too, at the same widths: 120 for nodes and 200 for edges, as in Mermaid. Subgraph titles do not wrap. |
| Where a long word or a URL breaks | `A["https://example.com/a/long/path/to/a/page"]` | Drawn differently | A word or URL wider than the label is not split inside a word. On a device, a "word" ends wherever the platform allows a line break: after a `/` or a hyphen, so a URL breaks after its slashes. Mermaid splits only at spaces, so its box grows to hold the URL whole. Text is also measured in the app's font, so lines break in other places than in a browser. Why: deliberate, these breaks read better and match the platform's other text ([the text measurer, choice 18](../../conformance/README.md#the-test-measurer); [fonts](../differences-from-mermaid.md#fonts)). |
| Wrapping turned off | `config:` `markdownAutoWrap: false` | Supported | Markdown labels keep the lines they are written on. |

## Interaction

merfolk never opens a link or calls anything. A tap on the node gives the app a `MermaidTapEvent` that carries what the `click` statement says, for the app to act on ([links](../../README.md#links-in-diagrams-open-them-yourself-carefully)). `securityLevel` changes nothing ([settings](common.md#settings)).

| Feature | Example | Status | Details |
|---|---|---|---|
| A callback | `click A callback` | Data only | Never called. The tap event's `callback` holds the name and `callbackArguments` the node id, as Mermaid would pass it. Why: deliberate ([links](../differences-from-mermaid.md#links-click-and-link-menus)). |
| A callback with arguments | `click C call callback("x", 2)` | Data only | `callbackArguments` holds them, split at commas outside quotes as Mermaid splits them. |
| A link | `click B "https://www.github.com"`, `click D href "https://www.github.com"` | Data only | Never opened. The tap event's `link` holds it, cleaned as Mermaid cleans it (`javascript:` and other unsafe schemes become `about:blank`). |
| A link target | `click A "https://www.github.com" _blank` | Data only | `_self`, `_blank`, `_parent` or `_top`, in the tap event's `linkTarget`. |
| A tooltip | `click A callback "Tooltip for a callback"` | Data only | Nothing shows on hover or press; the tap event's `tooltip` holds it. |

All of these are also in the parsed diagram: `FlowNode.click` and `FlowNode.tooltip` (preview API).

### Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| A comment on its own line | `%% this is a comment A -- text --> B{node}` | Supported | |
| A comment after a statement | `A --> B %% note` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): comments must be on their own line, as Mermaid's page says. |

## Styling and classes

### Styling links

| Feature | Example | Status | Details |
|---|---|---|---|
| `linkStyle` by number | `linkStyle 3 stroke:#ff3,stroke-width:4px,color:red;` | Supported | `stroke`, `stroke-width`, `stroke-dasharray` and `color` (the label's text) are drawn; the arrowhead takes the line's colour. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| Several links at once | `linkStyle 1,2,7 color:blue;` | Supported | |
| A number past the last link | `linkStyle 5 stroke:red` with one link | Supported | Mermaid rejects it, and so does merfolk (`MF1009`). A number written with a leading zero (`00`) is rejected the same way, in both. |

### Styling line curves

merfolk draws the curves Pele's layout draws: its smooth curve, straight lines and steps. In both, a curve set on an edge wins over the diagram's.

| Feature | Example | Status | Details |
|---|---|---|---|
| `basis` (the default) | `config:` `flowchart:` `curve: basis` | Supported | merfolk's smooth curve, through the bends its own layout chose. |
| `linear` | `curve: linear` | Supported | Straight lines between the bends. |
| `step`, `stepBefore`, `stepAfter` | `curve: stepBefore` | Drawn differently | Right-angled steps, in every direction, with two differences from Mermaid's (d3's) steps. Each corner is rounded, by up to 12 points; Mermaid's are sharp. And merfolk steps in the flow's direction: `step` turns midway, `stepBefore` near the first node and `stepAfter` near the last, but the turn next to the node is kept as far from it as that end's arrowhead or other mark reaches, plus 12, so every edge leaves and meets its nodes head on. Mermaid steps along the screen's axes and turns right at the node, so a leg can run along a node's side, and in a top-to-bottom diagram some arrowheads lie along a node's side. Why: deliberate ([layout and drawing, choice 10](../../conformance/README.md#layout-theme-and-scene)). |
| `bumpX`, `bumpY`, `cardinal`, `catmullRom`, `monotoneX`, `monotoneY`, `natural`, `rounded` | `curve: natural` | Drawn differently | Drawn as merfolk's smooth curve, with info `MF2008` ("The curve 'natural' is drawn as merfolk's default curve"). Why: not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences), "Curves"). |
| A curve on one edge, by its id | `e1@{ curve: linear }` | Supported | As the rows above for the curve named; a curve merfolk does not draw gets no note here. |
| A curve on one edge, by its number | `linkStyle 0 interpolate cardinal` | Supported | As the rows above; a curve merfolk does not draw gets no note here either. `linkStyle default interpolate …` sets every edge's. |

### Styling a node

| Feature | Example | Status | Details |
|---|---|---|---|
| `style` | `style id1 fill:#f9f,stroke:#333,stroke-width:4px` | Supported | merfolk draws `fill`, `stroke`, `stroke-width`, `stroke-dasharray`, `color`, `font-weight`, `font-style` and `font-size` (in px, up to 200). Colours drawn as written, the same in light and dark. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| Dashed outline and text colour | `style id2 color:#fff,stroke-dasharray: 5 5` | Supported | |
| A style value merfolk cannot read | `style A fill:notacolor` | Supported | The fill keeps the theme's colour, as a browser drops the bad CSS for Mermaid; merfolk also warns with `MF4002`. |
| A size in another unit | `classDef c font-size:12pt` | Ignored | Warning `MF4002` ("not a size in px up to 200"); the text keeps its size. Mermaid applies it as CSS (12pt is 16px). Why: not yet. |
| Other CSS properties | `style A opacity:0.5,rx:10,font-family:serif` | Ignored | No note. Mermaid applies them as CSS. Why: not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences), "Style properties"). |

#### Classes

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` | `classDef className fill:#f9f,stroke:#333,stroke-width:4px;` | Supported | The same properties as `style`. |
| Several classes in one statement | `classDef firstClassName,secondClassName stroke:#f00;` | Supported | |
| `class` on nodes | `class nodeId1,nodeId2 className;` | Supported | Also on edges by their id and on subgraphs, as in Mermaid. |
| The `:::` shorthand | `A:::someclass --> B` | Supported | Also in a node list: `A:::foo & B:::bar --> C:::foobar`. |

### CSS classes

| Feature | Example | Status | Details |
|---|---|---|---|
| A page's own CSS | `.cssClass > rect { fill: red; }` | Not supported | merfolk draws natively, with no CSS; a source's `themeCSS` is ignored with info `MF2008`. Mermaid's page warns that this does not work reliably there either. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Use `classDef`, as Mermaid's page recommends. |

### Default class

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef default` | `classDef default fill:#f9f,stroke:#333,stroke-width:4px;` | Supported | Applies to every node, before its own classes and styles, as in Mermaid. |

### Theme colours

Not a heading of Mermaid's page, but how its themes colour a flowchart.

| Feature | Example | Status | Details |
|---|---|---|---|
| Colours through `themeVariables` | `themeVariables:` `mainBkg: '#ffcc00'` | Supported | merfolk reads `mainBkg` (node fill), `nodeBorder` (node outline), `nodeTextColor`, `lineColor` (edges and their arrowheads, circles and crosses), `edgeLabelBackground`, `titleColor` (subgraph titles), and the colours Mermaid derives these from (`primaryColor`, `primaryBorderColor`, `primaryTextColor` and the rest). An app can limit what a source may recolour ([`sourceStyles`](../theming.md#sourcestyles)); which name paints what: [the theming guide](../theming.md#which-token-paints-what). |
| Subgraph colours | `themeVariables:` `clusterBkg: '#eeeeee'`, `clusterBorder: '#999999'` | Supported | Mermaid 12's default theme colours each subgraph from its palette by its place in the diagram, and so does merfolk. So `clusterBkg` colours subgraph fills only in dark mode (the dark theme has no palette of fills), and `clusterBorder` changes nothing, in both. To recolour one subgraph, use `style` or `class` on its id ([below](#not-in-mermaids-docs)). |
| `arrowheadColor` and `defaultLinkColor` | `themeVariables:` `arrowheadColor: red` | Supported | No effect, in both: Mermaid 12's flowchart arrowheads take `lineColor`, as merfolk's do. No note. |
| A theme colour that is not a colour | `lineColor: notacolor`, `titleColor: notacolor` | Supported | merfolk keeps its default for that colour. For a colour Mermaid computes other colours from or reads itself (`lineColor`, `primaryColor`, `secondaryColor` and the like), Mermaid rejects the whole diagram ("Unsupported color format"), and so does merfolk: error `MF4001`, and strict mode rejects the source; the views draw it with the default colour. For the others (`titleColor`, `nodeBorder`, `clusterBkg`, `edgeLabelBackground`), Mermaid accepts the source and merfolk gives warning `MF4001` ([common features](common.md#settings)). |

## Basic support for fontawesome

| Feature | Example | Status | Details |
|---|---|---|---|
| Font Awesome icons in a label | `B["fa:fa-twitter for peace"]`, `C[fa:fa-ban forbidden]` | Drawn differently | Not drawn: the label shows the text written (`fa:fa-twitter for peace`), with no note. Mermaid draws the icon when the page has registered the icon pack or loaded Font Awesome's stylesheet (`fa`, `fab`, `fas`, `far`, `fal`, `fad`), and nothing in its place otherwise. Why: not decided yet; merfolk has no icon fonts or packs ([icons and images](../differences-from-mermaid.md#icons-and-images)). |
| Custom icons | `E(fak:fa-custom-icon-name)` | Drawn differently | As above: the label shows the text written. |

## Graph declarations with spaces between vertices and link and without semicolon

| Feature | Example | Status | Details |
|---|---|---|---|
| Spaces around links | `A[Hard edge] -->\|Link text\| B(Round edge)` | Supported | |
| `;` to end statements | `A --> B; B --> C;` | Supported | Optional, in both. |
| A space between a node and its shape | `A [text]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Configuration

### Renderer

| Feature | Example | Status | Details |
|---|---|---|---|
| The layout engine | `config:` `layout: dagre` | Ignored | Info `MF2008` ("merfolk lays out every flowchart itself"). Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `flowchart-elk` | `flowchart-elk TD` | Supported | Mermaid 12.2.0 draws it as a flowchart laid out by ELK, its default anyway. merfolk reads it as `flowchart` and gives info `MF2008`, since it lays out every flowchart itself. |
| `defaultRenderer` | `flowchart:` `defaultRenderer: elk` | Supported | Mermaid 12 removed it, and its check drops it; merfolk drops it too, with info `MF2008` ("Mermaid does not know it"). |

### Width

| Feature | Example | Status | Details |
|---|---|---|---|
| `mermaid.flowchartConfig` | `mermaid.flowchartConfig = { width: '100%' }` | Not supported | merfolk has no such call, and Mermaid 12.2.0 no longer reads it either. A merfolk view fits the diagram to its own width ([below](#at-a-phones-width)). |

## Settings

Every key of the `flowchart:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `flowchart:` …) or a directive (`%%{init: {"flowchart": {…}}}%%`). A number outside the range merfolk takes is moved to the nearer end, with warning `MF2008`.

| Feature | Example | Status | Details |
|---|---|---|---|
| `curve` | `curve: linear` | Supported | The diagram's edge curve; which curves merfolk draws is [above](#styling-line-curves). |
| `nodeSpacing` | `nodeSpacing: 80` | Supported | The space between nodes in a rank, in merfolk's layout; 0 to 2,000. When it is not set merfolk uses its layout's own 40, not Mermaid's 50. |
| `rankSpacing` | `rankSpacing: 80` | Supported | The space between ranks; 0 to 2,000. When it is not set merfolk uses 48, not Mermaid's 50. |
| `wrappingWidth` | `wrappingWidth: 200` | Supported | Where node labels wrap (120 when not set, as in Mermaid); 0 to 10,000. |
| `inheritDir` | `inheritDir: true` | Supported | A subgraph without its own `direction` takes the diagram's. |
| `minNodeWidth` | `minNodeWidth: 50` | Ignored | Info `MF2008`. A node's label area stays at least 120 wide, Mermaid's default. At a phone's width merfolk may make nodes narrower ([below](#at-a-phones-width)). |
| `padding` | `padding: 20` | Ignored | Info `MF2008`. The space between a label and its shape stays 15, Mermaid's default. |
| `diagramPadding` | `diagramPadding: 20` | Ignored | Info `MF2008`. The diagram keeps 8 around it, Mermaid's default. |
| `subGraphTitleMargin` | `subGraphTitleMargin: {top: 5, bottom: 5}` | Ignored | Info `MF2008`. Subgraph titles sit where merfolk's layout puts them ([above](#subgraphs)). |
| `titleTopMargin` | `titleTopMargin: 30` | Ignored | Info `MF2008`. merfolk does not draw a flowchart's title ([below](#not-in-mermaids-docs)). |
| `htmlLabels` | `htmlLabels: false` | Ignored | Info `MF2008`. Deprecated in Mermaid for the top-level `htmlLabels`, which merfolk ignores too: its labels are text either way ([HTML in labels](common.md#labels-and-text)). |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: elk` | Ignored | Info `MF2008`. In Mermaid it chooses the layout for this type alone, as the global `layout` does for every type. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its flowchart page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| No direction | `graph` alone on the first line | Supported | Top to bottom, as in Mermaid. |
| Directions as arrows | `graph <`, `graph >`, `graph ^`, `graph v` | Supported | Right to left, left to right, bottom to top and top to bottom, as Mermaid reads them. |
| Direction `BR` | `flowchart BR` | Not supported | Mermaid accepts it and lays it out top to bottom (its layout does not know `BR`). merfolk's views draw it top to bottom too, with warning `MF2004` ("Direction BR is not supported yet; using TB"), and strict mode rejects the source although Mermaid accepts it. Why: not yet. |
| A direction Mermaid does not know | `flowchart td`, `graph lr`, `graph ;` | Supported | Rejected, as in Mermaid. Directions are upper case only. Mermaid rejects these, and so does merfolk (`MF1002`, "Unknown direction 'td'; use TB, TD, BT, LR or RL"). The views draw the diagram top to bottom, with that error. |
| The header in capitals | `FLOWCHART LR` | Supported | Mermaid rejects it, and so does merfolk (`MF1001`, with a hint). |
| `swimlane-beta` | `swimlane-beta TD` | Not supported | Mermaid's flowchart grammar takes it as a header, but it is a separate diagram type, beta in Mermaid. Error `MF1001`; nothing is drawn. Why: deliberate ([the index](README.md#types-merfolk-does-not-draw)). |
| A frontmatter title | `---` `title: Node` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle`. Mermaid draws it above the diagram. Flowcharts have no `title` statement. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `accTitle` and `accDescr` | `accTitle: Checkout` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Each node, edge and subgraph is a screen-reader element of its own, read in the order of the drawing. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A node with a property | `A[\|borders:lt\|text]` | Supported | A rectangle, in both: Mermaid keeps the property and no longer draws it. |
| Ellipse | `A(-text-)` | Drawn differently | Mermaid 12.2.0 reads it but cannot draw it (its issue 5976); merfolk draws an ellipse. |
| `state` shape | `A@{ shape: state }` | Drawn differently | merfolk draws a rounded rectangle padded as a rectangle. In a flowchart Mermaid's is broken (its width is not a number). |
| `choice`, `note`, `composite` and `anchor` shapes | `A@{ shape: choice }` | Supported | Shapes Mermaid keeps for other diagram types. `choice` is a small diamond and `anchor` a dot, both without a label; `note` is drawn in the node colours, since merfolk's palette has no note colours. |
| `icon` shape with no icon | `A@{ shape: icon }` | Drawn differently | merfolk draws its placeholder box with a cross, with no note; Mermaid leaves the icon's place empty. |
| Shape data over several lines | `A@{` `shape: rect` `label: \|` … `}` | Supported | Block mappings, and literal and folded text (`\|`, `>`), read as js-yaml reads them. |
| Shape data merfolk's YAML reader does not read | `A@{ shape: &s rect }`, `A@{ shape: rect, h: 1e3 }`, `A@{ hello }` | Not supported | Anchors, aliases, tags and collections as values, hex numbers and exponents, a key with no value, a `label`, `icon`, `img`, `form`, `pos` or `constraint` that is not text ([above](#expanded-node-shapes)), and a `w` or `h` that is not a number. Warning `MF2004`: the views leave out the whole statement, an edge on the same line included, and strict mode rejects the source although Mermaid accepts it. Mermaid reads `0x10` as 16 and `1e3` as 1,000. Why: not yet ([YAML merfolk does not read](../differences-from-mermaid.md#yaml-merfolk-does-not-read)). |
| Edge data merfolk's YAML reader does not read | `e1@{ curve: [basis] }`, `e1@{ animate: 0x10 }` | Not supported | What the row above lists, and an `animate`, `animation` or `curve` that is a collection, or a number merfolk cannot write back as JavaScript does (more than 15 significant digits, hex, `.inf`). Mermaid accepts the source. merfolk gives warning `MF2004` ("Edge data with a value that is not plain text or a string is not supported yet"): the views skip the statement and draw the edge without its data, and strict mode rejects the source. Why: not yet ([`MF2004`](../../conformance/diagnostics.md#mf2004)). |
| Edge data Mermaid's YAML reader rejects | `e1@{ curve: linear, curve: basis }` | Supported | Rejected, as in Mermaid. A key given twice, a bad escape or a control character, as for shape data. Mermaid rejects the source, and so does merfolk (`MF1007`, "Mermaid cannot read this edge data"); the views skip the statement. |
| A space before shape data | `A @{ shape: rect }` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Keys Mermaid does not use | `A@{ shape: rect, foo: 1 }`, `e1@{ foo: 1 }` | Supported | Ignored with no note, in both. |
| Edges whose two ends do not match | `A x-- a --> B`, `A <-- a --- B` | Not supported | Mermaid accepts the source and draws a plain arrow, by accident of its code. merfolk warns with `MF2003`: the views leave the statement out, and strict mode rejects the source. Why: not yet ([`MF2003`](../../conformance/diagnostics.md#mf2003)). |
| A mark at the start only | `A x--> B`, `A <--- B` | Supported | Read as Mermaid reads it: a link with no start mark (here an arrow, and an open link), the start mark counted as one more dash (`A ---> B`, `A ---- B`). Only the same mark at both ends changes a link. |
| A link to an edge's id | `C --> e1@{ animate: true }` where `e1` is an edge | Not supported | Mermaid applies the data and keeps a link with no node at its end, which its layout cannot draw. merfolk warns with `MF2003` and leaves the link out; strict mode rejects the source although Mermaid accepts it. Why: not decided yet; no decision records it. |
| Subgraphs that list each other | `subgraph A` … `B` … `end`, `subgraph B` … `A` … `end` | Drawn differently | Mermaid accepts the source but cannot lay it out: with its default ELK layout the subgraphs and nodes get no positions (`NaN`), and with dagre the render fails. merfolk leaves out the nesting that would close the loop, warns with `MF2006`, and draws the rest. |
| Two subgraphs with the same id | `subgraph A` … `end` twice | Supported | One subgraph holding both blocks' nodes, as in Mermaid. |
| A node and a subgraph with the same id | `subgraph S` … `end` then `S[label]` | Supported | The subgraph, as in Mermaid: edges to `S` go to it. |
| `style` and `class` on a subgraph | `style S fill:#f9f`, `class S red` | Supported | Its box takes the fill and outline. |
| A subgraph left open | `subgraph one` with no `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views draw its nodes, without the box. |
| An `end` that closes nothing | `a` then `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `subgraph` with no title | `subgraph` alone | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `direction` outside any subgraph | `direction LR` after `flowchart TD` | Supported | No effect, in both. |
| `direction` anywhere on a line | `A[set direction LR] --> B` | Supported | Mermaid's lexer takes the whole line as a `direction` statement, and so does merfolk: the node and edge are not made. |
| `linkStyle default` | `linkStyle default stroke:red` | Supported | Every edge, those made later too, under each edge's own `linkStyle`. |
| Ids Mermaid's grammar allows | `default --> v`, `1 --> 2`, `café --> 東京` | Supported | Keywords such as `style`, `graph` and `subgraph` cannot be ids, in both: Mermaid rejects `style --> b`, and so does merfolk (`MF1003`). |
| An emoji in an id | `🙂 --> B` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`, "Unrecognized text '🙂'"). Put the emoji in a label: `A[🙂 hi] --> B` works in both. |
| An empty label | `A[] --> B` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| HTML in labels | `A["<b>Bold</b> and <i>italic</i>"]` | Drawn differently | Drawn as written, tags and all; `<br>` still breaks the line. Mermaid draws flowchart labels as HTML and shows the formatting. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). Use a Markdown label for bold and italic. |
| Math | `A["$$x^2$$"]` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| A self-loop | `A --> A` | Supported | Drawn as a loop beside the node, its label beyond it. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. Each step is taken only when the diagram as written would be too wide to read at the view's width (body text under the minimum size, 11 points by default), and the first step that makes it fit is kept. The scene reports the steps it took. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width), [the phone-fit design](../design/2026-11-21-phone-fit-planner-tier-1.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Nodes and ranks closer together | a wide diagram, in a narrow view | Drawn differently | `compactSpacing`: half the space between nodes, three quarters of the space between ranks, subgraphs padded less. |
| Labels wrap narrower | long labels, in a narrow view | Drawn differently | `wrapLabels`: a narrower wrap width is worked out from the widest row, and every node and edge label wider than that, wherever it is in the diagram, is wrapped to it; twice at most, never below about 5 ems (70 points), never splitting a word; line breaks you wrote stay, and nothing is cut. Subgraph titles never wrap. |
| Narrower nodes | short labels, in a narrow view | Drawn differently | `narrowNodes`: nodes may be narrower than Mermaid's 120-point minimum, down to the wrap width. |
| Left to right turned top to bottom | `flowchart LR` with many nodes in a row | Drawn differently | `flipDirection`: only a top-level `LR` (drawn `TB`) or `RL` (drawn `BT`), and only when that makes it fit. A `TB` or `BT` diagram is never turned; it scrolls down. A subgraph's own `direction` is never changed. While a diagram streams in, a turn once made is kept until the source is complete. |

## Limits

merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 edges | 501 `a --> b` lines | Supported | Rejected, as in Mermaid. Error `MF3003`. Mermaid's `maxEdges` is also 500, and Mermaid rejects the source too. |
| More than 2,000 nodes | 2,001 node lines | Not supported | Error `MF3002`. Mermaid has no such limit. |
| Subgraphs nested more than 64 deep | 65 `subgraph` lines, then their `end`s | Not supported | Error `MF3007`. Mermaid has no such limit. |
| More than 1,000 subgraphs | 1,001 `subgraph` … `end` blocks | Not supported | Error `MF3008`. Mermaid has no such limit. |
| More than 100,000 nodes, subgraphs and edges together | only with the limits above raised | Not supported | Error `MF3006` from the layout. Mermaid has no such limit. |
