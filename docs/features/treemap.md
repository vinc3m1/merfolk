# Treemaps: what merfolk supports

Every feature of Mermaid's treemaps, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:57-08:00
- **Revised**: 2026-12-09T04:06-08:00 (the reason in the index's three words)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:36-08:00 (review against Mermaid 12.2.0's page, defaults, grammar and renderer: Mermaid's dollar forms with a comma write two significant digits, `$` alone; `useWidth`, and `theme`, `look` and `layout` in the `treemap:` section; the global `fontSize` is Supported, Mermaid's renderer giving every text its own size; the title's colour and size under `themeVariables.treemap`; the grammar's rejections (a space before `:::`, a `-` in a class name, a `;` inside a `classDef`, a number in exponent form, a second header); one item or several at the top)
- **Revised**: 2026-12-09T04:50-08:00 (the other keys under `themeVariables.treemap`: which get which note, and the seven Mermaid drops before its stylesheet sees them)

| | |
|---|---|
| What it is | Values in a hierarchy, drawn as nested rectangles: each section a rectangle with its name and total in a header, tiled with the rectangles of what it holds, each leaf's area in proportion to its value. |
| Starts with | `treemap`, or `treemap-beta` |
| Mermaid 12.2.0 calls it | stable, though Mermaid's page warns that its syntax may change: "This is a new diagram type in Mermaid. Its syntax may evolve in future versions." Mermaid takes the plain `treemap`, and its own test of its beta policy lists treemap among the diagrams that graduated, so by merfolk's test it is not beta; but a later Mermaid release may change the syntax, as it may a beta type's ([the decision on Mermaid's beta types](../decisions/0013-mermaid-beta-diagram-types.md)). |
| Reads the same as Mermaid | [50 of 50](../../conformance/fixtures/mermaid-treemap/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (48 accepted, 2 rejected), and reads the same diagram: the same sections and leaves in the same order, each with the same name, value, class and parent, the same `classDef`s, and the treemap settings Mermaid's renderer reads (`padding`, `diagramPadding`, `showValues`, `nodeWidth`, `nodeHeight`, `valueFormat`). Beyond reading, the corpus also compares merfolk's layout with what Mermaid's renderer drew: every rectangle's place and size, its colour slot and its value text (see [the index](README.md#what-reads-the-same-as-mermaid-means)). Text sizes and the drawing itself are checked against merfolk's own golden images (`conformance/render/treemap/`), not against Mermaid's pictures; treemaps were not part of the side-by-side visual audit. |
| Layout | The tiles are d3's squarified treemap and the values d3-format's, both ported, so every rectangle and value is Mermaid's. The differences: the colours are merfolk's one look, not Mermaid's older default theme; text is in the app's font; a label on a tile with no fill is in the canvas's text colour; a leaf's value shows a little less often; a section too short for its header draws no name or value over the tiles below; entity codes such as `#9829;` are drawn as written; in a narrow view the tiles are laid out narrower and taller ([below](#at-a-phones-width)). |
| Drawn differently | A `valueFormat` dollar form d3 cannot read; a width over 1,000; the colours and the font; a label on a tile with no fill; when a leaf's value shows; a section too short for its header; entity codes (drawn as written); a header and a line break, nothing else (an empty placeholder); and the tiles laid out narrower and taller at a phone's width. |
| Data only | None. |
| Ignored | Style properties merfolk does not draw, the `theme` setting (at the top level and in the `treemap:` section), the title's colour and size under `themeVariables.treemap`, and `useMaxWidth`. |
| Not supported | Settings from the web page (`mermaid.initialize`); more than 2,000 items, or sections nested more than 64 deep (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/treemap.html) · [merfolk's treemap design](../design/2026-12-09-treemaps.md) · [Differences from Mermaid](../differences-from-mermaid.md#treemaps) · [diagnostic codes](../../conformance/diagnostics.md#treemaps) |

The tables follow the headings of Mermaid 12.2.0's treemap page (Syntax, Styling and Configuration, Configuration Options, Value Formatting), then list [the look](#look), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently, skip the statement with the problem (to the end of its line) and draw the rest of the diagram.

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| Sections | `"Section 1"` | Supported | A quoted name alone is a section: a rectangle filled in its colour slot, its name in bold at the header's left (cut with `...` to leave room for the total) and the sum of its leaves in italic at the right. |
| Leaves with a value | `"Leaf 1.1": 12` | Supported | A quoted name, a colon and a number is a leaf, its tile's area in proportion to its value. Its name is centred in the tile, as large as fits (38 points down to 8; 16 down to 4 with more than 20 leaves), its value below it at 0.6 of that size; both hidden in a tile too small for them, as in Mermaid. |
| A comma before the value | `"Leaf 1.1", 12` | Supported | The same as a colon, as in Mermaid's grammar. |
| The hierarchy, by indentation | `"Section 1.2"` then `      "Leaf 1.2.1": 12` | Supported | As in Mermaid: an item goes under the last section before it that is indented less, or at the top when there is none. Indentation only needs to be deeper than its section's; it need not be consistent. |
| Several items at the top | `"Section 1"` … `"Section 2"` … | Supported | Each is a top-level tile. A top-level leaf sits in no section, on the canvas, as in Mermaid. Mermaid's grammar package has a check that allows only one item at the top, but Mermaid 12.2.0's parser does not run it, and its own examples have several. |
| Tabs for indentation | `"A"` then `⇥"x": 1` | Supported | A tab counts as one character of indentation, as in Mermaid. |
| `:::class` on an item | `"Section 1.2":::class1`, `"Leaf 2.1": 20:::class1` | Supported | The item takes the class's styles ([below](#styling-and-configuration)), whether the `classDef` comes before or after it. A class that is never defined changes nothing, in Mermaid and in merfolk. |
| A space before `:::` | `"Section 1.2" :::class1`, `"Leaf": 20 :::class1` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a quoted name or 'classDef' after the indentation, found ':::'"). Write `:::` right after the name or value. |
| A class name with a `-` | `"A":::big-one` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`, "Unrecognized text '-'"): a class name is letters, digits and `_`. |
| Mermaid's examples | the basic, hierarchical and styled examples | Supported | Drawn with d3's tiles as Mermaid draws them; a golden image shows the documentation's first example (`conformance/render/treemap/docs-example`). |

## Styling and Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` | `classDef class1 fill:red,color:blue,stroke:#FFD600;` | Supported | Its declarations split as Mermaid splits them (a `,` is a `;` unless written `\,`). A section's or leaf's rectangle takes `fill`, `stroke`, `stroke-width` and `stroke-dasharray`; its texts take `color`, `font-weight` and `font-style`, and a section's name and total take `font-size` too. A leaf's texts are still shrunk to fit, as Mermaid's are. A golden image shows them (`conformance/render/treemap/class-styles`). |
| A class defined twice | `classDef big fill:red` then `classDef big stroke:blue` | Supported | The second adds its declarations to the first's, as in Mermaid. |
| A `;` inside a `classDef` | `classDef big fill:red;stroke:blue` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "… found 'stroke'"): a `;` ends the `classDef`, so what follows is read as a new row. Separate the declarations with `,`. |
| A class name of one character | `classDef a fill:red` | Supported | Rejected, as in Mermaid. Mermaid's grammar takes a class name of two or more characters only, so this is no `classDef` and Mermaid rejects the source; so does merfolk (`MF1003`, "… found 'classDef'"). |
| Other style properties | `classDef big opacity:0.5` | Ignored | No note. Mermaid applies them as CSS ([smaller differences](../differences-from-mermaid.md#smaller-differences)). |
| A style value merfolk cannot read | `classDef big fill:notacolour` | Supported | Warning `MF4002` ("The fill value 'notacolour' is not a colour; it is ignored"); the tile keeps its slot's colour, as a browser ignores the value in Mermaid. |
| The `theme` setting | `theme: 'forest'` | Ignored | Info `MF2008` ("The config key 'theme' is ignored: merfolk draws one look, in light or dark"). merfolk draws one look; light or dark comes from the system or the app. |
| The title's colour and size under `themeVariables.treemap` | `themeVariables:` `treemap:` `titleColor: '#ff0000'`, `titleFontSize: '30px'` | Ignored | No note for `titleColor`; warning `MF4001` for `titleFontSize`, which merfolk reads as a colour. Mermaid's treemap stylesheet colours and sizes the title with them. merfolk draws the title in the top-level `titleColor` at 14. Why: not decided yet; no decision records it. |
| Other keys under `themeVariables.treemap` | `themeVariables:` `treemap:` `labelColor: '#00ff00'`, `labelFontSize: '20px'`, `sectionFillColor: '#00ff00'` and the like | Supported | No note for `labelColor`. Warning `MF4001` for `labelFontSize` and `valueFontSize`, which merfolk reads as colours, as it does `titleFontSize`. Info `MF2008` ("Mermaid does not know it") for `valueColor`, `sectionFillColor`, `sectionStrokeColor`, `sectionStrokeWidth`, `leafFillColor`, `leafStrokeColor` and `leafStrokeWidth`: Mermaid drops these seven from a frontmatter or directive before its stylesheet sees them, because no setting in its configuration has their names. Mermaid's stylesheet does set the label's colour and the label's and value's sizes, but its renderer gives every tile and text its own fill, outline, colour and size, which win, so none of these keys changes anything in Mermaid either. |
| Theme variables | `themeVariables:` `cScale0: "#0f766e"` | Supported | `cScale0` to `cScale11` (the fills), `cScalePeer0` to `cScalePeer11` (the section outlines), `cScaleLabel0` to `cScaleLabel11` (the texts) and `titleColor` recolour it, as in Mermaid. merfolk takes the fills' and outlines' opacities from them as Mermaid does (a section's fill at 0.6, its outline at 0.4, a leaf's fill at 0.3). |
| `diagramPadding` | `diagramPadding: 200` | Supported | The margin round the drawing (8). merfolk takes 0 to 1,000: outside that, warning `MF2008` and the nearer end ("outside 0 to 1,000; merfolk uses 1,000"). |

## Configuration Options

Every key of the `treemap:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `treemap:` …) or a directive (`%%{init: {"treemap": {…}}}%%`). Mermaid's configuration schema has no treemap section; these are the keys of its defaults and its page, and the ones every type's section takes. A value of the wrong kind (`padding: "5"`, which JavaScript would read as 5) is ignored with info `MF2008` ("it is not a number"), and the default used.

| Feature | Example | Status | Details |
|---|---|---|---|
| `padding` | `padding: 4` | Supported | The gap between tiles (10). merfolk takes 0 to 100: outside that, warning `MF2008` and the nearer end. |
| `nodeWidth`, `nodeHeight` | `nodeWidth: 50` | Supported | The tiles are laid out in a box ten times these (100 and 40: 1,000 by 400), as in Mermaid, which uses 960 by 500 when either is 0. merfolk takes 0 to 1,000. |
| `showValues` | `showValues: false` | Supported | No values are drawn, in sections or leaves. A leaf's name still keeps room for a value below it, as Mermaid's does. |
| `valueFormat` | `valueFormat: '$0,0'` | Supported | [Below](#value-formatting). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `borderWidth` | `borderWidth: 3` | Supported | Info `MF2008`. Mermaid's page lists it, but its renderer never reads it: outlines are 2 wide for sections and 3 for leaves in both. |
| `labelFontSize`, `valueFontSize` | `labelFontSize: 20` | Supported | Info `MF2008`. Mermaid's page lists them, but its renderer never reads them: the sizes are the ones under [Syntax](#syntax), in both. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: handDrawn` | Supported | Info `MF2008`. Mermaid's treemap renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's treemap is always d3's squarified treemap, so it changes nothing there either. |
| The global `fontSize` | `fontSize: 20` | Supported | Info `MF2008` ("the host sets the font"). Mermaid's treemap renderer gives every text a size of its own (the sizes under [Syntax](#syntax), 12 and 10 for a section's name and total, 14 for the title), so the global `fontSize` changes nothing there either. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ treemap: { padding: 4 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive. Why: not decided yet; no decision records it. |

## Value Formatting

merfolk ports d3-format 3.1.3, so a value is written with the same digits as Mermaid's ([treemap design](../design/2026-12-09-treemaps.md), choice 6).

| Feature | Example | Status | Details |
|---|---|---|---|
| The default, a thousands separator | `700000` drawn as `700,000` | Supported | `valueFormat` is `,` by default, as in Mermaid. |
| d3's format specifiers | `.1f`, `.1%`, `,.2f`, `e`, `x`, `~s` | Supported | Every part of d3's specifier: fill, align, sign, symbol, zero, width, comma, precision, trim and type. |
| `$` alone | `valueFormat: '$'` | Supported | `$` then the value in d3's default form, with no thousands separator: `$700000`, `$1234.5`, as in Mermaid. |
| Mermaid's dollar forms | `$0,0`, `$.2f`, `$.1%` | Supported | Read as Mermaid reads them: `$0,0` is `$` and thousands separators (`$700,000`); another `$` form with no `,` is `$` then the rest as d3 reads it (`$.1%` writes 0.35 as `$35.0%`). |
| A dollar form with a `,` | `$,.2f` | Supported | Mermaid's page says this writes two decimal places, but its renderer keeps only the `,` and the first `.` and digits, dropping the type, and d3 reads what is left as two significant digits: Mermaid writes 2145678.75 as `$2.1e+6` and 700000 as `$7e+5`. merfolk writes the same; the corpus compares these texts. For two decimal places, write `$.2f` (no thousands separators) or `,.2f` (no `$`). |
| A specifier d3 cannot read | `valueFormat: "zz"` | Supported | Mermaid writes the values with `,`, and so does merfolk, with info `MF2008` ("d3 cannot read 'zz' as a format, so Mermaid formats the values with ','"). |
| A dollar form d3 cannot read | `valueFormat: "$zz"` | Drawn differently | Mermaid's render fails as it writes the first value. merfolk writes the values with `,`, with info `MF2008` saying so. |
| A width over 1,000 | `valueFormat: "1001d"` | Drawn differently | merfolk writes the values with `,`, with info `MF2008`; d3 would pad each value to that width. |
| A value of 0 | `"A": 0` | Supported | Its tile has no area and is not drawn, and no value is written, as in Mermaid. |

## Look

| Feature | Example | Status | Details |
|---|---|---|---|
| The colours | any treemap | Drawn differently | Mermaid 12.2.0 draws treemaps in its older `default` theme. merfolk draws its one look, neo-lite: the `redux-color` theme's `cScale`, `cScalePeer` and `cScaleLabel` colours (`redux-dark-color`'s in dark mode), in the same colour slots as Mermaid's (the outer sections from slot 0 on, a leaf in its section's slot), which the corpus compares. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| A label on a tile with no fill | a top-level leaf in dark mode | Drawn differently | A top-level leaf, and a section whose name the colour scale cycles back to the root's transparent slot, have no fill and sit on the canvas. Mermaid keeps their labels in their slot's label colour, dark ink on a dark canvas in the dark theme; merfolk draws them in the title's colour. A class's `color` still wins. Why: deliberate ([treemaps](../differences-from-mermaid.md#treemaps); [treemap design](../design/2026-12-09-treemaps.md), choice 12). |
| The font | any treemap | Drawn differently | The app's font ([fonts](../differences-from-mermaid.md#fonts)). merfolk measures a leaf's label once and shrinks it in proportion, where Mermaid measures again at each size; with the same font the size is the same, but a platform's hinting can move it by a point. |
| A leaf's value | a small leaf | Drawn differently | Drawn when its line fits inside the tile below the name; Mermaid checks its font size, a little smaller than the line, so merfolk hides a value a little more often. |
| A section too short for its header | a section with a tiny value among large ones | Drawn differently | d3 leaves it no room below its 25-point header. Mermaid draws its name and total anyway, over the tiles below; merfolk draws neither. |
| A long section name | `"A section name far too long for its header"` | Supported | Cut with `...` to fit beside the total, as Mermaid cuts it. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its treemap page does not describe, and what merfolk adds.

| Feature | Example | Status | Details |
|---|---|---|---|
| The plain `treemap` header | `treemap` | Supported | Mermaid's page writes every example with `treemap-beta`; Mermaid 12.2.0 takes both, and so does merfolk. |
| The header's case | `TREEMAP` | Supported | Mermaid's detector takes only lower case, and so does merfolk: `TREEMAP` is no diagram type (`MF1001`). |
| A word glued to the header | `treemapX` | Supported | Mermaid reads `treemap` and then rejects the `X`; so does merfolk (`MF1003`, "… found 'X'"). |
| An item on the header's line | `treemap "A": 1` | Supported | Read as the first item, as in Mermaid. |
| Several items on one line | `"A" "B": 1 "C": 2` | Supported | As in Mermaid, the space before each item is its indentation: `B` goes under `A`, and `C` under `A` too. |
| White space at a line's end before a row at the line's start | `"A"␠␠` then `"B": 1` | Supported | Mermaid reads the white space as the next row's indentation, so `B` goes under `A`; so does merfolk. |
| White space at a line's end before an indented row | `"A"␠␠` then `␠␠"x": 1` | Supported | Rejected, as in Mermaid. Mermaid reads two indentations in a row and rejects the source; so does merfolk (`MF1841`, "White space at the end of a line before an indented row"). The lenient views drop the white space. |
| White space at the end of the source | `"A": 1␠␠` with nothing after it | Supported | Mermaid rejects it, and so does merfolk (`MF1841`, "White space at the end of the source: Mermaid rejects it"). |
| `%%` comments | `%% a comment` on its own line, or `"A": 1%% after` | Supported | Left out, as in Mermaid. A space before a `%%` at the end of the source is white space at the end of the source (above): `"A": 1 %% after` as the last line is rejected, in Mermaid and in merfolk. |
| Numbers | `1,000.5`, `1_000`, `12.5.3`, `.` | Supported | Read as Mermaid reads them: commas are dropped, then the number is read up to what cannot continue it: 1000.5, 1, 12.5, and no number at all for `.`. |
| Spaces around the `:` | `"A" : 1` | Supported | As `"A": 1`, as in Mermaid. |
| A number in exponent form | `"A": 1e3` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "… found 'e3'"). |
| A negative value | `"A": -1` | Supported | Rejected, as in Mermaid. Mermaid's lexer has no rule for `-`, and Mermaid rejects the source; so does merfolk (`MF1004`, "Unrecognized text '-'"). |
| A missing value | `"A":` at the end | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a number after the ':'"). |
| Single quotes | `'A': 1` | Supported | A name in single quotes, as in Mermaid. Neither quote can be escaped inside a name. |
| A name that is not quoted | `foo: 1` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected an item such as \"name\": 10, …"). |
| A name whose quote never closes | `"A: 1` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`, "A quoted text is not closed with '\"'"). |
| A leaf followed by a deeper row | `"A": 1` then `  "B": 2` | Supported | A leaf holds nothing, so `B` goes to the section before `A`, or to the top, as in Mermaid. |
| A section with nothing in it | `"A"` then `"B": 1` | Supported | Kept, with no area, so not drawn, as in Mermaid. |
| `classDef` with nothing after its name | `classDef big` then `"B": 2` | Supported | Mermaid's pattern runs over the line break, so the next line becomes the class's styles and its item is not drawn; merfolk reads it the same, with warning `MF2841`. |
| A `class` statement | `class A big` | Supported | Rejected, as in Mermaid. Mermaid's treemap grammar has none, and rejects the source; so does merfolk (`MF1003`, "… found 'class'"). Use `:::big` on the item. |
| `title` | `title Budget` | Supported | Drawn above the tiles, centred, in `titleColor`, as in Mermaid. An empty `title` draws none. |
| A title in the frontmatter | `---` `title: Budget` `---` | Supported | Drawn as a `title` statement is, when there is none, as in Mermaid. |
| `accTitle` and `accDescr` | `accTitle: Budget`, `accDescr { … }` | Supported | Not drawn, as in Mermaid. merfolk gives them to screen readers: the title, else the drawn title, and the description. |
| `<br>` in a name | `"A<br>b": 1` | Supported | Drawn as written, as Mermaid draws it: treemap names are plain text in Mermaid. |
| HTML and Markdown in a name | `"<b>A</b>": 1`, `"**A**": 1` | Supported | Drawn as written, as Mermaid draws them. |
| Entity codes | `"I #9829; you": 1` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| A second header | `treemap` on a later line | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'treemap' only belongs at the start"). |
| The header alone | `treemap`, with or without a line break | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `merfolk check` fails it with error `MF5002` ("The diagram has nothing to draw"). Why: deliberate, as for a header alone in every type ([common features](common.md#reading-a-source)). |
| Taps and screen readers | any treemap | Supported | Not in Mermaid, which draws a picture only. In merfolk each item is an element in source order, also the reading order, read as its name and its value as drawn ("Dogs, 6"; a section's total); a tap on a leaf reports the leaf, elsewhere in a section the section. Without an `accTitle` or title, a screen reader reads the summary ("Treemap, 1 section, 2 leaves"). |
| Streaming | a treemap arriving line by line | Supported | An item is drawn once what follows shows it is complete (a section may still become a leaf, a number may still grow); a title or `classDef` at its line's end ([streaming](common.md#reading-a-source)). |

## At a phone's width

Mermaid draws the tiles 1,000 wide and the page scales the picture. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws Mermaid's layout, scaled to fit. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [treemap design](../design/2026-12-09-treemaps.md), "Phone fit").

| Feature | Example | Status | Details |
|---|---|---|---|
| A treemap that fits | a small `nodeWidth`, a few tiles | Supported | Drawn as Mermaid lays it out, scaled to the width. |
| Narrower and taller | Mermaid's documentation example in a view the width of a phone | Drawn differently | When the tiles would be too small to read scaled to the view's width, merfolk lays them out again as wide as the view and as much taller as keeps their area (at least Mermaid's height, at most four times as tall as wide), so names and values keep their sizes; d3's squarify picks new rows for the new shape. The scene reports `fitChart`. A golden image shows it (`conformance/render/treemap/phone-fit`). |

## Limits

Mermaid has no size limit on a treemap. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past either, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 items | 2,001 leaves | Not supported | Error `MF3002` ("More than 2000 treemap items"): sections and leaves count against `maxNodes`. |
| Sections nested more than 64 deep | 65 levels of sections | Not supported | Error `MF3007` ("More than 64 levels of nested sections"): each level of sections counts against `maxSubgraphDepth`. |
