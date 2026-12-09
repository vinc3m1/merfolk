# Block diagrams: what merfolk supports

Every feature of Mermaid's block diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:08-08:00
- **Revised**: 2026-12-09T03:28-08:00 (review fixes: a two-headed link and a link's text are drawn differently; the frontmatter title is not an accessibility label; rows for `~~~`, shapes in a link, the thick and dotted lines with no head, `:::` and `@{ }`; which theme colours a source can set, and what a value that is not a colour does)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)

| | |
|---|---|
| What it is | Blocks the author places on a grid of columns, row by row, with groups of blocks inside blocks, block arrows, empty cells and links between blocks. Unlike a flowchart, nothing is moved by an automatic layout. |
| Starts with | `block`, or the older `block-beta` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [118 of 118](../../conformance/fixtures/mermaid-block/) sources harvested from Mermaid's own repository (its documentation page, demos, end-to-end tests and parser tests), in both Kotlin and Swift. Mermaid 12.2.0 accepts all 118, and so does merfolk's strict parser; on every one it reads the same diagram: the same blocks in the same order, with their ids (ids Mermaid makes up are matched by order), shapes, labels, widths in columns, column counts, block arrow directions, nesting, classes, styles and composite colour slots; the same links, with their ends, arrowheads, thickness, dotted or solid line and labels; and the same `classDef`s. None of the 118 is a source Mermaid rejects; rejections were checked once with 27,000 generated sources run through Mermaid and both of merfolk's parsers, which agreed on every verdict and every database (that run is not in the repository). No settings are compared: Mermaid's block database holds none, so a source's `padding` or theme is not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (three block scenes: every shape, nested composites, styles and classes); the one-off side-by-side audit did not include block diagrams (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions and sizes follow Mermaid's own block layout, ported operation for operation, and each shape is the one Mermaid draws under its `neo` look; text is in the app's font, so sizes differ a little. Mermaid 12.2.0 draws block diagrams in its older `default` theme and `classic` look; merfolk draws them in neo-lite ([below](#default-theme-and-look)). In a view of fixed width, a grid too wide to read is laid out again with fewer columns ([below](#at-a-phones-width)). `columns 0` and a link to or from a diamond, which Mermaid fails to draw, are drawn. A link with heads at both ends has its first head pointing the wrong way ([below](#basic-linking-and-arrow-types)); a link's text sits on a solid background, and every link is drawn before every link's text ([below](#text-on-links)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme); the page's first example; widths and column counts out of range (`columns 0`, more than 1,000 columns, a width of 0 or above 1,000); links to a rhombus, heads at both ends, and text on links; `padding` out of range; a `mainBkg` that is not a colour; HTML and entity codes (drawn as written); and fewer columns, shorter rows and straight links at a phone's width. |
| Data only | None. |
| Ignored | Choosing a theme or look, CSS properties other than the ones merfolk draws, style values merfolk cannot use, `classDef default`, line width, a `nodeBorder` or `edgeLabelBackground` that is not a colour, and `useMaxWidth`, `theme` and `look` in the `block:` section. |
| Not supported | A `lineColor` or `background` that is not a colour (a bug: strict mode rejects it, Mermaid does not); more than 2,000 blocks, 500 links or 1,000 composites, composites nested 64 deep, and deeply nested composites that would take too long to lay out (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/block.html) · [merfolk's block design](../design/2026-11-22-block-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#block-diagrams) |

The tables follow the headings of Mermaid 12.2.0's block diagram page, then list [every block setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's default appearance for block diagrams (`default` theme, `classic` look) | `block` | Drawn differently | Mermaid 12.2.0 draws block diagrams with lavender blocks with thin purple outlines and pale yellow composites. merfolk draws its one look, neo-lite: white blocks with dark outlines 2 wide and a hard shadow, and each composite in the next colour of the `redux-color` palette, as Mermaid draws them with `look: neo` and `theme: redux-color`. The shapes and their sizes are those of Mermaid's `neo` look, a little larger than its classic ones; positions follow Mermaid's layout. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Choosing a theme or look | `config:` `theme: forest`, `look: neo` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark; `look: neo` with `theme: redux-color` is the one Mermaid draws like it ([one look](../differences-from-mermaid.md#one-look)). |

## Introduction to Block Diagrams

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's first example | `db(("DB"))`, `blockArrowId6<["&nbsp;&nbsp;&nbsp;"]>(down)`, `block:ID` … `end`, `space`, `ID --> D`, `style B …` | Drawn differently | Read as Mermaid reads it, and drawn as Mermaid draws it but for the block arrow's label: Mermaid draws `&nbsp;&nbsp;&nbsp;` as three spaces, merfolk as the text `&nbsp;&nbsp;&nbsp;` ([HTML entities](#not-in-mermaids-docs)). Write `<[" "]>` for an arrow with no text, as the page's later examples do. |

## Simple Block Diagrams

| Feature | Example | Status | Details |
|---|---|---|---|
| Blocks named by their ids | `block` then `a b c` | Supported | Drawn left to right in one row, each labelled with its id. |
| A block with a label | `a["A label"]` | Supported | The label must be in double quotes, right against the brackets. |
| Ids with any characters but `( [ - ) { } < > : =` and white space | `a; b`, `café 日本`, `1 2 3` | Supported | As in Mermaid, `a;` is the id `a;` (a `;` does not end anything) and is drawn as `a;`. |
| Statements on one line, or across lines | `block a b c` | Supported | Line breaks count as spaces, as in Mermaid's grammar, so a statement can run on to the next line. |

## Defining the number of columns to use

| Feature | Example | Status | Details |
|---|---|---|---|
| `columns n` | `columns 3` then `a b c d` | Supported | Blocks fill each row left to right and wrap to the next. |
| `columns auto` | `columns auto` | Supported | One row, as with no `columns` at all. |
| `columns` twice in one grid | `columns 2` … `columns 3` | Supported | The last one counts, as in Mermaid. |
| `columns 0` | `columns 0` | Drawn differently | Mermaid's renderer throws ("Columns must be an integer !== 0.") and draws its error picture. merfolk lays the blocks out as with `columns auto`, with warning `MF2701` ([`MF2701`](../../conformance/diagnostics.md#mf2701)). |
| More than 1,000 columns | `columns 5000` | Drawn differently | Counted as 1,000; Mermaid takes the number as written. Why: deliberate, to bound the layout ([block design](../design/2026-11-22-block-diagrams.md#where-merfolk-draws-differently-from-mermaid)). |

## Setting Block Width

| Feature | Example | Status | Details |
|---|---|---|---|
| A block across several columns | `a["A label"] b:2 c:2 d` | Supported | As wide as the columns it spans and the gaps between them. |
| A block wider than its grid | `columns 2` then `a:3 b` | Supported | As in Mermaid, it is three columns wide, runs past the grid's edge, and the next block starts a new row. |
| A width on a block that starts a link | `a:2 --> b` | Supported | Mermaid's grammar drops the width, so `a` is one column wide; merfolk reads it the same. |
| A width of 0 | `a:0 b` | Drawn differently | Counted as 1. Mermaid's sizes become infinite and its picture is a jumble of overlapping text. |
| A width above 1,000 | `a:5000` | Drawn differently | Counted as 1,000; Mermaid takes the number as written. Why: deliberate, to bound the layout. |

## Creating Composite Blocks

| Feature | Example | Status | Details |
|---|---|---|---|
| A composite with no id | `block` … `D` … `end` | Supported | A group drawn around its blocks, with no label. |
| A composite with an id | `block:ID` … `end` | Supported | The id can be linked to (`ID --> D`); it is not drawn. |
| A composite with a label | `block:g["Group label"]` … `end` | Supported | The label is drawn at the group's centre, behind its blocks, as Mermaid draws it. Other brackets (`block:g("…")`) work the same; the group is drawn as a rectangle either way. |
| A composite across columns | `block:group1:2` … `end` | Supported | |
| A label and a width | `block:g["G"]:2` | Supported | In that order. Mermaid rejects `block:g:2["G"]`, and so does merfolk (`MF1003`). |
| Composites inside composites | a `block` inside a `block` | Supported | Each has its own `columns`. |
| Composite colours | two composites | Supported | Each composite takes the next colour slot, counted as Mermaid counts them (an outer composite before the ones inside it); the colours are neo-lite's ([above](#default-theme-and-look)). |
| An empty composite | `block:g` then `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a block before 'end'"). |
| A composite left open | `block:g` and no `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). While a diagram streams in, merfolk draws an open composite as it grows. |
| An `end` that closes nothing | `a` then `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'end' does not close a block"). |
| A link in the `block:` line | `block:a --> b` … `end` | Supported | Mermaid makes a composite with no id and keeps neither `a`, `b` nor the link; merfolk reads it the same. |

## Column Width Dynamics

| Feature | Example | Status | Details |
|---|---|---|---|
| Columns as wide as the widest block | `columns 3`, `a:3`, then composites with `columns 2` and no `columns` | Supported | Every block in a grid is as wide, per column it spans, as the widest block there, and as tall as the tallest, as Mermaid's layout makes them. |
| A composite with no `columns` | `block:group2:3` then `l m n o p q r` | Supported | One row. |
| Blocks stacked in one column | `block` … `columns 1` … `a["A label"] b c d` … `end` | Supported | Each as wide as the widest. |

## Standard and Special Block Shapes

Each shape is drawn as Mermaid draws it with its `neo` look, at the size Mermaid's layout gives it. The golden images show every one.

| Feature | Example | Status | Details |
|---|---|---|---|
| A block with no brackets | `a` | Supported | A rectangle. |
| Square | `id1["text"]` | Supported | |
| Round edges | `id1("text")` | Supported | |
| Stadium | `id1(["text"])` | Supported | merfolk draws the ends as true half circles, where Mermaid draws them with 50 straight sides; the size is Mermaid's. |
| Subroutine | `id1[["text"]]` | Supported | |
| Cylinder | `id1[("Database")]` | Supported | |
| Circle | `id1(("text"))` | Supported | Keeps its own size inside a wider cell, as in Mermaid. |
| Asymmetric | `id1>"text"]` | Supported | |
| Rhombus | `id1{"text"}` | Supported | Drawn. A link to or from it is the next row. |
| A link to or from a rhombus | `a{"x"} space b` then `a --> b` | Drawn differently | Mermaid's renderer throws ("this.calcIntersect is not a function") and draws its error picture. merfolk draws the link, ending at the rhombus's outline, with warning `MF2701`. |
| Hexagon | `id1{{"text"}}` | Supported | |
| Parallelogram | `id1[/"text"/]` | Supported | |
| Parallelogram, leaning the other way | `id2[\"text"\]` | Supported | |
| Trapezoid | `A[/"Christmas"\]` | Supported | |
| Inverted trapezoid | `B[\"Go shopping"/]` | Supported | |
| Double circle | `id1((("text")))` | Supported | |
| Brackets that do not match | `a("x"]`, `c[\|"x"]`, `d(-"x"-)`, `e)"x"(` | Supported | Mermaid's lexer takes them, and draws each as a plain rectangle; so does merfolk. |
| A label without quotes | `a[label]` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A space inside the brackets | `a[ "label" ]` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| An empty label | `a[""]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A label of spaces only | `a[" "]` | Supported | No text, and no room taken for it, as in Mermaid. |

## Block Arrows and Space Blocks

| Feature | Example | Status | Details |
|---|---|---|---|
| Block arrows to the right, left, up and down | `blockArrowId<["Label"]>(right)`, `(left)`, `(up)`, `(down)` | Supported | The label sits in the arrow's body. |
| Block arrows both ways | `(x)`, `(y)` | Supported | |
| Two directions | `blockArrowId7<["Label"]>(x, down)` | Supported | Drawn as Mermaid draws it: Mermaid has no two-direction arrow and draws `x, down` as a trapezoid. Other pairs are drawn as Mermaid draws them too. The comma can be left out (`(right down)`), as in Mermaid. |
| A block arrow across columns | `a<["x"]>(right):3` | Supported | Stretched across the columns, as in Mermaid. |
| A direction Mermaid does not know, or none | `(north)`, `()` | Supported | Mermaid rejects it, and so does merfolk (`MF1004` and `MF1003`). |
| An empty cell | `a space b` | Supported | |
| Several empty cells | `ida space:3 idb idc` | Supported | |
| A link to `space` | `a --> space` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Basic Linking and Arrow Types

| Feature | Example | Status | Details |
|---|---|---|---|
| Arrow | `A-->B`, `A --> B` | Supported | A straight line from block to block, cut at each outline, as Mermaid routes it. |
| Line with no head | `A --- B` | Supported | |
| Thick arrow | `A ==> B` | Supported | 3.5 wide where a normal link is 2. |
| Dotted arrow | `A -.-> B` | Supported | |
| Cross at the end | `A --x B` | Supported | |
| Circle at the end | `A --o B` | Supported | |
| Heads at both ends | `A <--> B`, `A <==> B`, `A <-.-> B` | Drawn differently | Read as Mermaid reads it, but merfolk draws the head at the start pointing the same way as the one at the end, towards `B` (▶—▶), where Mermaid draws it pointing back at `A` (◀—▶). Why: not yet, a bug in merfolk's block drawing, in both Kotlin and Swift; the golden images show it (`block_shapes_light.png`, between Inverted and Odd). |
| Thick line with no head | `A === B` | Supported | 3.5 wide, as the thick arrow. |
| Dotted line with no head | `A -.- B` | Supported | |
| Longer links | `A ----> B`, `A =====> B`, `A -..-> B` | Supported | Drawn as their shorter forms; length changes nothing, as in Mermaid. |
| An invisible link | `a ~~~ b` | Supported | Block diagrams have no invisible link. Mermaid's lexer reads `~~~` as a block id before it tries its link rule, so `a ~~~ b` is three blocks, `a`, `~~~` and `b`, and no link; merfolk reads and draws the same. |
| A shape and label given in a link | `a["A"] --> b("B")`, `a --> b<["x"]>(right)` | Supported | Each end of a link can be a full block, with its shape and label (a block arrow too), as in a flowchart. A block first placed earlier keeps its place and takes this shape and label, as [a block declared again](#not-in-mermaids-docs) does. |
| A cross or circle at the start | `a x--x b`, `a o--o b` | Supported | Mermaid's lexer reads the `x` or `o` as a block named `x` or `o`, so this is a block `x` and a link from it to `b` with a cross at `b`. merfolk reads it the same and draws the same. |
| A link to a composite | `ID --> D` | Supported | Cut at the composite's outline. |
| A link from a block to itself | `a --> a` | Supported | A short arrow from the block's centre, as Mermaid draws it. |
| A chain of links | `a --> b --> c` | Supported | Mermaid's grammar keeps only `c`, an empty block with no id, and a link from nowhere, so neither link is drawn and an empty block appears; merfolk reads and draws the same. Write one link per statement. |
| The same link twice | `a --> b` twice | Supported | Both drawn, one on the other. |

## Text on Links

| Feature | Example | Status | Details |
|---|---|---|---|
| Text on a link | `A-- "X" -->B` | Drawn differently | Halfway along, wrapped at 200 points as Mermaid wraps it. Two differences: merfolk draws the text on a solid rectangle of the `edgeLabelBackground` colour, where Mermaid's background is that colour on the text's own box and can be see-through (its default theme's is 80% opaque, so the line shows faintly through it); and merfolk draws every link before any link's text, so no link crosses a link's text, where Mermaid draws each link's text right after its link, so a later link can cross an earlier one's text. Why: not decided yet; recorded in [the block design](../design/2026-11-22-block-diagrams.md#where-merfolk-draws-differently-from-mermaid). |
| Text on a thick or dotted link | `a == "t" ==> b`, `a -. "t" .-> b` | Drawn differently | As text on a link. |
| Text without quotes | `a -- x --> b` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |

## Individual Block Styling

| Feature | Example | Status | Details |
|---|---|---|---|
| `style` on a block | `style id1 fill:#636,stroke:#333,stroke-width:4px` | Supported | merfolk draws `fill`, `stroke`, `stroke-width`, `stroke-dasharray`, `color`, `font-weight`, `font-style` and `font-size`. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `style` on a composite | `style g fill:#f00` | Supported | |
| Other CSS properties | `style c opacity:0.5`, `style d font-family:serif` | Ignored | No note. Mermaid applies them (a see-through block, a serif label); merfolk draws natively, with no CSS. Why: fonts are the app's (deliberate, [fonts](../differences-from-mermaid.md#fonts)); the other properties are not yet, and no decision records them. |
| A value merfolk cannot use | `style a fill:notacolor`, `style a font-size:300px` | Ignored | No note: block diagrams give no `MF4002`, which flowcharts give for the same declaration. Mermaid's CSS ignores the colour too, but draws the 300-pixel text; merfolk takes sizes up to 200. |
| `style` before the block | `style a fill:#f00` then `a` | Supported | Mermaid rejects it (its database throws), and so does merfolk (`MF1701`). |
| `style` on a list of blocks | `style a,b fill:#f00` | Supported | Rejected, as in Mermaid. Mermaid looks up `a,b` as one id and rejects the source, and so does merfolk (`MF1701`). |

## Class Styling

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` and `class` | `classDef blue fill:#6e6ce6,stroke:#333,stroke-width:4px;` then `class A blue` | Supported | The class's declarations apply, then the block's own `style` on top, as Mermaid merges them. The same CSS properties as `style`. |
| A class on several blocks | `class Backend,Database back` | Supported | |
| A space after the comma | `class a, b x` | Supported | Mermaid looks up `" b"`, and its database ends up with a second, unstyled `b` that is the one drawn; only `a` takes the class. merfolk reads and draws the same. Write `class a,b x`. |
| Two classes on one block | `class a x` then `class a y` | Supported | Both apply, in order. |
| `classDef default` | `classDef default fill:#f00` | Ignored | No note. Mermaid applies it to every block with no class of its own; merfolk applies it to none. Why: not yet, and no decision records it (flowchart and ER diagrams apply it). |
| The `:::` shorthand | `a:::x` | Supported | Rejected, as in Mermaid. Block diagrams have no `:::`: Mermaid rejects it ("Unrecognized text"), and so does merfolk (`MF1004` at the first `:`). Use `class a x`. |
| A `class` before the block | `class a x` then `a` | Supported | Mermaid's database then never places the block, so it is not drawn, in Mermaid or merfolk. A diagram with nothing else draws nothing (`MF5002` from `Merfolk.validate`, as for [an empty diagram](common.md#reading-a-source)). |

## Detailed Examples Illustrating Various Features

| Feature | Example | Status | Details |
|---|---|---|---|
| System architecture | `Frontend blockArrowId6<[" "]>(right) Backend` … `class Backend,Database back` | Supported | |
| Business process flow | `Start(("Start")) space:2` … `style Start fill:#969;` | Supported | The `;` at the end of a `style` line is dropped, as Mermaid drops it, and the style applies. |

## Common Syntax Errors

| Feature | Example | Status | Details |
|---|---|---|---|
| A link with one dash | `A - B` | Supported | Mermaid rejects it, and so does merfolk (`MF1004` at the `-`). |
| A style with no colon | `style A fill#969;` | Supported | Accepted, as in Mermaid, and the declaration changes nothing in either. |

## Comments and Documentation

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment | `%% a comment` | Supported | On a line of its own. |
| `%%` after a block on the same line | `a %% trailing` | Supported | Not a comment in Mermaid's block diagrams: `%%` and `trailing` are blocks, and Mermaid draws three. So does merfolk. |
| `#` | `# note` | Supported | Not a comment either: `#` and each word are blocks, as in Mermaid. |

## Settings

Every key of the `block:` section of Mermaid 12.2.0's configuration (its own `padding`, and the keys every type's section has), set in the frontmatter (`config:` `block:` …) or a directive (`%%{init: {"block": {…}}}%%`). A key Mermaid does not know is dropped with info `MF2008` ([settings](common.md#settings)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `padding` | `padding: 20` | Supported | The gap between blocks and around each composite's grid (default 8). |
| `padding` below 0 or above 1,000 | `padding: -5`, `padding: 5000` | Drawn differently | merfolk uses the default, 8, with info `MF2008`; Mermaid draws with the number as written (blocks overlap below 0). Why: deliberate, to keep sizes the layout can take. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: handDrawn` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's block renderer has its own layout and does not use it either. |
| Colours through `themeVariables` | `themeVariables:` `mainBkg: '#ffe'`, `nodeBorder: '#f00'` | Supported | merfolk reads `mainBkg`, `nodeBorder`, `lineColor`, `edgeLabelBackground` and `background`, and the palette each composite's colour comes from. |
| The blocks' text colour | `themeVariables:` `nodeTextColor: '#f00'` | Supported | Info `MF2008` ("Mermaid does not know it"). Mermaid drops `nodeTextColor` from a source too, so neither draws the text red. |
| A theme colour that is not a colour, for `nodeBorder` or `edgeLabelBackground` | `nodeBorder: notacolor` | Ignored | Warning `MF4001`; merfolk uses its own colour. Mermaid accepts the source too. |
| `mainBkg` that is not a colour | `mainBkg: notacolor` | Drawn differently | Mermaid reads the source, then its renderer throws ("Unsupported color format") and draws nothing. merfolk's views draw the diagram in their own colour, with error `MF4001`; `merfolk check --strict` rejects the source, as Mermaid fails to draw it. |
| `lineColor` or `background` that is not a colour | `lineColor: notacolor` | Not supported | Mermaid accepts and draws the source. merfolk's views draw it in their own colour; `merfolk check` reports error `MF4001` and says Mermaid 12.2.0 rejects the source, which is wrong, and `merfolk check --strict` rejects it. Why: not yet, a bug in merfolk's check. |
| Line width | `themeVariables:` `strokeWidth: 3` | Ignored | No note. Mermaid's block stylesheet reads it for the blocks' outline width; merfolk draws its own widths. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes, or rejects, that its block page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| The older header | `block-beta` | Supported | The same diagram as `block`. |
| `block-beta` opening a composite | `block-beta` … `end` inside a diagram | Supported | Mermaid's lexer reads both words the same, so it opens a composite with no id, as `block` does. |
| A header in another case | `BLOCK` | Supported | Mermaid rejects it, and so does merfolk (`MF1001`). |
| Keywords in another case | `COLUMNS 2` | Supported | Not a keyword: Mermaid's keywords are lower case only, so `COLUMNS` and `2` are blocks, as in merfolk. |
| `title` | `title Hello` | Supported | Block diagrams have no `title` statement: `title` and `Hello` are two blocks, in Mermaid and merfolk. |
| A frontmatter title | `---` `title: Hello` `---` | Supported | Read and not used, as in Mermaid: it is not drawn, and it is not the diagram's accessibility label (Mermaid's block SVG has no title either). A screen reader hears merfolk's summary of the diagram for the whole, then each block, composite and link. |
| `direction` | `direction LR` | Supported | Not a statement: `direction` and `LR` are blocks, as in Mermaid. |
| `accTitle` and `accDescr` | `accTitle: Checkout`, `accDescr: …`, `accDescr { … }` | Supported | Rejected, as in Mermaid. Mermaid's block grammar has no statement for them, so it rejects the source, and so does merfolk (`MF1003`). merfolk's views still give the screen reader each block (its label, or its id), each composite ("Group: label") and each link ("start to end", and its label). |
| An empty description block | `accDescr { }` | Supported | Accepted with no effect, as in Mermaid. |
| `click`, `linkStyle`, `interpolate`, `default` | `click a href "https://…"` | Supported | Rejected, as in Mermaid. Not block statements: Mermaid rejects them, and so does merfolk (`MF1003`). Block diagrams have no links or callbacks. |
| A flowchart link label | `a -->\|x\| b` | Supported | Not a label: Mermaid reads `\|x\|` as a block, linked from `a`, then `b`. merfolk reads and draws the same. |
| `&` between blocks | `a & b` | Supported | A block named `&`, as in Mermaid. |
| Shape data | `a@{ shape: rect }` | Supported | Rejected, as in Mermaid. Block diagrams have no `@{ }`: Mermaid rejects it ("Unrecognized text"), and so does merfolk (`MF1004`). Give the shape with brackets (`a["x"]`). |
| Markdown labels | ``a["`**bold**`"]`` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "found a Markdown text, which block diagrams do not take"). |
| Line breaks | `a["one<br>two"]` | Supported | `<br>`, `<br/>` and `<br />`. Also in link text. |
| HTML in labels | `a["<b>Bold</b> text"]` | Drawn differently | merfolk draws the tags as written; Mermaid draws block labels as HTML and shows **Bold** in bold. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| HTML entities | `a["x&nbsp;&nbsp;y"]`, `<["&nbsp;&nbsp;&nbsp;"]>` | Drawn differently | Drawn as written: merfolk shows `&nbsp;` where Mermaid shows a space, `&amp;` where it shows `&`. Why: as for HTML in labels. Mermaid's own page uses `&nbsp;` for an arrow with no text; write `" "` instead. |
| Mermaid's entity codes | `a["Fish #amp; chips #9829;"]` | Drawn differently | Read as Mermaid reads them, drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |
| Long labels | `a["a long label …"]` | Supported | A block's label is not wrapped, in Mermaid or merfolk: the block grows to fit it. Link text wraps at 200 points. |
| A block declared again | `a b` then `a("again")` | Supported | Keeps its first place and takes the later shape and label, as in Mermaid. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written; `MermaidAdaptation.TRANSCRIPT` draws a block diagram as `ADAPTIVE` does. The scene reports the step it took (`reflowColumns`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Fewer columns | `columns 5`, in a narrow view | Drawn differently | `reflowColumns`, taken only when the diagram as written is wider than the view can show at a readable size: every grid is laid out at most k columns wide (wider blocks cut to k), for the largest k that fits, down to one column. A grid already one column wide is kept. Each block stays in its cell, its label wrapped to the cell's width. |
| Rows as tall as their own blocks | a reflowed grid | Drawn differently | Mermaid makes every block in a grid as tall as the tallest; once reflowed, each row is as tall as its own tallest block, and a row of empty cells alone takes no room. |
| Links straight between the moved blocks | a reflowed grid | Drawn differently | Each link runs straight from one block's outline to the other's, aimed at the other block's centre, its text halfway along. A link from a block to itself keeps Mermaid's route. |

## Limits

Mermaid has no size limits on a block diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 blocks | 2,001 blocks, or `space:2001` | Not supported | Error `MF3002`. Each empty cell of a `space:n` counts. |
| More than 500 links | 501 `a --> b` lines | Not supported | Error `MF3003`. |
| Composites nested more than 64 deep | 65 `block` lines, then their `end`s | Not supported | Error `MF3007`. |
| More than 1,000 composites | 1,001 `block` … `end` | Not supported | Error `MF3008`. |
| Deeply nested composites | a block inside 16 nested `block` … `end` | Not supported | Error `MF3006`. Mermaid's layout sizes a block nested d deep 2^d times, and merfolk keeps its arithmetic, so past 250,000 sizing passes the diagram is too large to lay out; 15 nested composites still draw. |
