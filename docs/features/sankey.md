# Sankey diagrams: what merfolk supports

Every feature of Mermaid's Sankey diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:01-08:00
- **Revised**: 2026-12-09T03:24-08:00 (review fixes: spaces around a quoted field, a quote inside a field without quotes, negative values alone, the link count that passes the work budget, and exactly what the corpus compares of the drawing)
- **Revised**: 2026-12-09T04:01-08:00 (the corpus compares a few numbers of the drawing for four types, not Sankey alone)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:06-08:00 (treemaps compare layout numbers too)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)

| | |
|---|---|
| What it is | Flows from one set of things to another, left to right: each link a band as wide as its value, between nodes as tall as the flow through them. |
| Starts with | `sankey`, or the older `sankey-beta` |
| Mermaid 12.2.0 calls it | stable. Mermaid's page still carries an old "experimental" note, but Mermaid takes the plain `sankey`, so merfolk counts it stable ([the decision on Mermaid's beta diagram types](../decisions/0013-mermaid-beta-diagram-types.md)). |
| Reads the same as Mermaid | [35 of 35](../../conformance/fixtures/mermaid-sankey/) sources harvested from Mermaid's own repository (its end-to-end tests, documentation, demo page and parser tests), in both Kotlin and Swift. Mermaid 12.2.0 accepts all 35, and so does merfolk's strict parser; on every one merfolk reads the same diagram: the same nodes in the same order, the same links and values, and the same `sankey:` settings as Mermaid's database and renderer hold. For this type the corpus also compares numbers with Mermaid's drawing (as it does for treemaps, and in smaller ways for Gantt, event modeling and info diagrams: [the index](README.md#what-reads-the-same-as-mermaid-means)), but not merfolk's drawing: it runs merfolk's layout (the diagram as written, not fitted to a phone) and compares every node's box and every link's path and width, number for number, with what Mermaid's renderer drew. Label positions, sides and text, node fills and link colours are compared too, but as the test itself works them out from merfolk's rules, not as merfolk's drawing code places and colours them; so a mistake in that drawing code would not show here (the [golden images](../testing.md#golden-images) check it against merfolk's own approved pictures). Where Mermaid's drawing holds positions that are not numbers (every value 0 or less, a value that is not a number), the drawing is not compared at all, and colours are not compared on the 2 of 35 sources with a node named `__proto__` ([below](#not-in-mermaids-docs)). It never checks the font, the look, how the outlined labels' outline is drawn, or how crossing links blend (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions follow Mermaid's own layout (d3-sankey, ported number for number), so they match Mermaid's. Text is in the app's font. Where links cross, the later one lies over the earlier instead of the two colours multiplying; an outlined label's outline is a box behind the text. A link that would close a loop is left out, where Mermaid draws its error picture instead of the diagram. At a phone's width, labels wrap and the chart narrows ([below](#at-a-phones-width)). |
| Drawn differently | Values that are not numbers, too large, or all 0 or less; `outlined` labels; `width`, `height`, `nodeWidth` and `nodePadding` out of range, and a `prefix` or `suffix` that is not text; a `<` or `>` that is not a tag; a link that closes a loop (left out, where Mermaid fails); a node named after a JavaScript object property; the look and dark mode; where links cross; and the chart fitted to the width, and too many columns to fit, at a phone's width. |
| Data only | None. |
| Ignored | `useMaxWidth` and `theme` in the `sankey:` section, and a key Mermaid does not have. |
| Not supported | Settings from the web page (`mermaid.initialize`); HTML that Mermaid's sanitiser removes from a name (Mermaid can join two nodes that merfolk keeps apart); CSS classes and a stylesheet; more than 2,000 nodes or 500 links, and a node with very many links (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/sankey.html) · [merfolk's Sankey design](../design/2026-11-22-sankey-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#sankey-diagrams) |

The tables follow the headings of Mermaid 12.2.0's Sankey diagram page, then list [every Sankey setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), [colours and look](#colours-and-look), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken record (nothing, when it was the only one).

## Example

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's energy example | `sankey` then `Agricultural 'waste',Bio-conversion,124.729` … (68 links, eight columns) | Supported | Laid out as Mermaid lays it out, number for number (the example is in the corpus). At a phone's width it has too many columns to fit, so the view keeps it as written and lets it pan ([below](#at-a-phones-width)). |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header `sankey`, then the records on the lines below | `sankey` | Supported | |
| The older header `sankey-beta` | `sankey-beta` | Supported | Read exactly as `sankey`. |
| The header in another case | `SANKEY`, `Sankey` | Supported | Mermaid rejects it (it finds no diagram type), and so does merfolk (`MF1001`, with a hint to write `sankey`). After a lower-case `sankey`, the rest of the word may be in any case: `sankey-BETA` is read by both. |
| Spaces before the header | `   sankey` | Supported | |
| Anything after the header on its line | `sankey A,B,10` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): the records start on the next line. |
| A header with no records | `sankey` alone, or with only `%%` comments | Supported | Mermaid rejects it (its grammar needs at least one record), and so does merfolk (`MF1003`). |
| Line endings `\r\n` | a file saved on Windows | Supported | |

### Basic

| Feature | Example | Status | Details |
|---|---|---|---|
| A record: source, target, value | `Electricity grid,H2 conversion,27.14` | Supported | Nodes are made in the order records first name them, source before target. Each node is as tall as the larger of the flow into it and the flow out of it; each link a band as wide as its value. |
| A comment line | `%% source,target,value` | Supported | Dropped, as in Mermaid. |
| `%%` inside a record | `A,B,10 %% note`, `A %% x,B,10` | Supported | Not a comment: part of the field, as in Mermaid. The first link's value is 10 (the value is read as JavaScript's `parseFloat` reads it, below); the second names a node `A %% x`. |
| The same two nodes linked twice | `A,B,10` then `A,B,5` | Supported | Two links, two bands, as in Mermaid. |
| White space around a field | `A , B , 10` | Supported | Trimmed in a field without quotes, so `A ,B,1` and `A,B,1` name the same nodes. Not around a quoted field: there a space is an error ([below](#commas)). |
| Fewer than three fields | `A,B` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| More than three fields | `A,B,10,note` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| An empty field | `,B,10`, `"",B,10` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A value with text after the number | `A,B,12abc`, `A,B,"1,5"` | Supported | Read as JavaScript's `parseFloat` reads it, as Mermaid reads it: 12 and 1. |
| A negative value, with other values above 0 | `A,B,10` then `B,C,-5` | Supported | Laid out and drawn as Mermaid does, which is not a useful picture: the link is 1 wide, the target node has no height, and its label shows 0. When no value is above 0, see the last row. |
| A value that is not a number, or too large to be one | `A,B,abc`, `A,B,1e400` | Drawn differently | Read as Mermaid reads it (not a number, or infinity). Mermaid's layout then computes positions that are not numbers for the nodes, links and labels it touches, so it draws nothing useful there; merfolk lays the value out as 0: those nodes have no height, the links are 1 wide, and the labels show 0. Why: deliberate, to draw what can be drawn ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), choice 5). |
| Every value 0 or less | `A,B,0` and `B,C,0`; `A,B,-5` | Drawn differently | As the row above: Mermaid's layout has no positions for anything, so it draws nothing useful; merfolk draws no nodes (none has any height), the labels with 0 and 1-wide links. Same reason. |

### Empty Lines

| Feature | Example | Status | Details |
|---|---|---|---|
| Blank lines between records | `A,B,10`, a blank line, `A,C,5` | Supported | |
| A line of spaces between records | `A,B,10`, a line of three spaces, `B,C,5` | Supported | Mermaid rejects it (the spaces read as a field with no comma after it), and so does merfolk (`MF1003`). Spaces after the last record are fine in both. |

### Commas

| Feature | Example | Status | Details |
|---|---|---|---|
| A comma inside double quotes | `Pumped heat,"Heating and cooling, homes",193.026` | Supported | The quotes are not part of the name. A quoted field may be any field, the value too: `"1,5"` is read as 1, above. |
| A quote that is never closed | `"A,B,10` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| A space before or after a quoted field | `A, "B",1`, `"A" ,B,1`, a line starting ` "A"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): a quoted field must start right after the comma (or at the start of the line) and end right before the next comma or the line break. Write `A,"B",1`. |

### Double Quotes

| Feature | Example | Status | Details |
|---|---|---|---|
| `""` for a quote inside a quoted field | `Pumped heat,"Heating and cooling, ""homes""",193.026` | Supported | Read as one `"`, as in Mermaid. |
| A quote inside a field without quotes | `12" pipe,B,10`, `A"b,C,1` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): a `"` always starts a quoted field. Quote the field and double the quote: `"12"" pipe",B,10` names the node `12" pipe`. |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings in the diagram | `config:` `sankey:` `linkColor: source` in the frontmatter, or `%%{init: {"sankey": {"linkColor": "source"}}}%%` | Supported | Every key is in [Settings](#settings). A directive may also sit between records, as in Mermaid. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ sankey: { width: 800 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

### Links Coloring

| Feature | Example | Status | Details |
|---|---|---|---|
| `gradient` (the default) | `linkColor: gradient` | Supported | Each link fades from its source's colour at the source to its target's colour at the target, at half opacity. |
| `source` | `linkColor: source` | Supported | Each link in its source node's colour, at half opacity. |
| `target` | `linkColor: target` | Supported | Each link in its target node's colour, at half opacity. |
| A hex colour | `linkColor: "#a1a1a1"` | Supported | Every link in that colour, at half opacity. In YAML the `#` needs quotes, in Mermaid too. An app's [`sourceStyles`](../theming.md#sourcestyles) that drops a source's colours does not drop this one (it drops `nodeColors`). |
| Any other CSS colour | `linkColor: tomato`, `linkColor: "rgb(161,161,161)"` | Supported | Colour names, `rgb()`, `rgba()`, `hsl()` and `hsla()`, as a browser reads them (`steelblue`, `tomato` and `cyan` too). |
| Text that is not a colour | `linkColor: nothing` | Supported | Info `MF2008`. Kept as Mermaid keeps it, so the links have no stroke and are not seen, as in Mermaid in a browser. |

### Node Alignment

| Feature | Example | Status | Details |
|---|---|---|---|
| `justify` (the default) | `nodeAlignment: justify` | Supported | Each node in the column of its longest run of links from the left, and every node no link leaves in the last column. |
| `left`, `right` and `center` | `nodeAlignment: left` | Supported | d3-sankey's alignments, as Mermaid uses them: `left` keeps every node at its depth, `right` moves each as far right as the links after it allow, `center` moves a node no link enters to the column just before the nearest node it links to. |
| Another value | `nodeAlignment: middle` | Drawn differently | Mermaid's renderer fails and draws its error picture. merfolk gives info `MF2008` and lays the diagram out with `justify`. Why: deliberate, settings merfolk cannot draw with keep their default ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), choice 12). |

### Label Style (v11.15.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| `legacy` (the default) | `labelStyle: legacy` | Supported | 14-point text 6 points beside its node: to the right of a node in the left half of the chart, else to the left. With values shown, the value follows the name on the same line (`Coal 75.57`), as Mermaid's SVG shows it. Links are drawn over the labels, as Mermaid draws them. |
| `outlined` | `labelStyle: outlined` | Drawn differently | Placed as Mermaid places it: left of a node in a column before the one holding the node with the most flow, else right. Mermaid draws a 4-point outline in the background colour (`mainBkg`) around the letters; merfolk draws a `mainBkg` box behind the text, 2 points wider on each side, with rounded corners. Why: deliberate, merfolk draws text without an outline ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), choice 11). |
| Another value | `labelStyle: default` | Supported | Info `MF2008`. Drawn as `legacy`, as Mermaid draws it (Mermaid's own demo page writes `default`). |

### Node Width and Padding (v11.15.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| `nodeWidth` | `nodeWidth: 15` | Supported | |
| `nodePadding` | `nodePadding: 20` | Supported | The gap between the nodes of a column; 15 more when values are shown, as in Mermaid. |

### Custom Node Colors (v11.15.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| A node's colour | `nodeColors:` `Electricity grid: "#4e79a7"` | Supported | The node in that colour, and the links from and to it, by the link colour mode. Nodes not listed take Mermaid's ten colours in node order; a listed node takes none of them, as in Mermaid. An app's [`sourceStyles`](../theming.md#sourcestyles) can drop these colours. |
| Colours as `rgb()`, `hsl()` or a name | `Industry: "rgb(225,87,89)"`, `Losses: steelblue` | Supported | As for `linkColor`. |
| `nodeColors` in both the frontmatter and a directive | `A` in the frontmatter, `B` in a directive | Supported | Merged name by name, as Mermaid merges them. |
| Text that is not a colour | `A: nothing` | Supported | Info `MF2008`. Kept as Mermaid keeps it: the node takes none of the ten colours and is drawn in the text colour, as a browser falls back for Mermaid; a gradient towards it ends in black. |
| A value that is not text | `A: 5` | Supported | Info `MF2008`. Mermaid drops it too, so the node takes the next of the ten colours in both. |

## Settings

Every key of the `sankey:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `sankey:` …) or a directive (`%%{init: {"sankey": {…}}}%%`). A value of the wrong kind or out of range is ignored with info `MF2008`, and the default is used.

| Feature | Example | Status | Details |
|---|---|---|---|
| `width` | `width: 800` | Supported | The width the nodes are laid out in (600 by default); labels may reach past it. |
| `height` | `height: 300` | Supported | The height the nodes are laid out in (400 by default). |
| `width` or `height` out of range, or written as text | `width: 0`, `width: 20000`, `width: "300"` | Drawn differently | merfolk takes 1 to 10,000, as a number; otherwise info `MF2008`, and 600 by 400 is used. Mermaid uses the value: `"300"` as 300, and 0 piles every column on the left. Why: deliberate, to bound the drawing ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), choice 12). |
| `linkColor` | `linkColor: target` | Supported | See [Links Coloring](#links-coloring). |
| `nodeAlignment` | `nodeAlignment: center` | Supported | See [Node Alignment](#node-alignment). |
| `showValues` | `showValues: false` | Supported | `true` (the default) shows each node's value after its name, rounded to two decimals, as JavaScript writes it. A value that is not `true` or `false` is ignored with info `MF2008` and values are shown; Mermaid shows them too (`"no"` is not false to JavaScript). |
| `prefix` | `prefix: "$"` | Supported | Written before each value: `Budget $5200`. |
| `suffix` | `suffix: " kWh"` | Supported | Written after each value. |
| `prefix` or `suffix` that is not text | `prefix: 5` | Drawn differently | Info `MF2008`, and no prefix. Mermaid writes the number: `A 515` for a value of 15. Why: as `width` above. |
| `nodeWidth` | `nodeWidth: 15` | Supported | 10 by default. |
| `nodePadding` | `nodePadding: 20` | Supported | 12 by default. |
| `nodeWidth` or `nodePadding` out of range | `nodePadding: -5`, `nodeWidth: 2000` | Drawn differently | merfolk takes 0 to 1,000; otherwise info `MF2008`, and the default is used. Mermaid uses the value, so a negative padding makes nodes overlap. Why: as `width` above. |
| `labelStyle` | `labelStyle: outlined` | Supported | See [Label Style](#label-style-v11150). |
| `nodeColors` | `nodeColors:` `A: "#ff0000"` | Supported | See [Custom Node Colors](#custom-node-colors-v11150). |
| `useMaxWidth` | `useMaxWidth: true` | Ignored | Info `MF2008` ("the views fit the diagram to their width"). merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 500` | Supported | Info `MF2008`. Mermaid's Sankey renderer does not read it either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: handDrawn` | Supported | Info `MF2008`. Mermaid's Sankey renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's Sankey renderer always uses d3-sankey too. |
| A key Mermaid does not have | `foo: 1` | Ignored | Info `MF2008` ("Mermaid does not know it"). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes, or turns away, that its Sankey page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` and `accDescr` | `accTitle: Energy` | Supported | Rejected, as in Mermaid. Mermaid's Sankey grammar has no accessibility statements: the line is read as a record without commas, and Mermaid rejects it. So does merfolk (`MF1003`). For the screen reader's label, use a frontmatter title (next row). |
| `title` | `title Energy` | Supported | Rejected, as in Mermaid. The same: Mermaid rejects it, and so does merfolk (`MF1003`). |
| A frontmatter title | `---` `title: Energy` `---` | Supported | Not drawn, in Mermaid or merfolk. merfolk reads it out as the diagram's accessibility label. Beyond Mermaid, each node and each link is its own screen-reader element, read column by column, each node followed by the links leaving it: "Coal, 75.57", "Coal to Solid, 75.57" ([accessibility guide](../accessibility.md)). |
| A quoted name over several lines | `"Line` on one line, `one",B,10` on the next | Supported | The name holds the line break, as in Mermaid, and is drawn on one line, `Line one`, as Mermaid's SVG shows it. Several line breaks in a row inside quotes are read as one, as Mermaid reads them. |
| Characters outside printable ASCII | `Café,B,10`, a tab, `北京`, an emoji | Supported | Rejected, as in Mermaid. Mermaid's Sankey grammar takes only printable ASCII, even between quotes, so Mermaid rejects these, and so does merfolk (`MF1004`, "a Sankey field holds printable ASCII only"). This is Mermaid's limit, not merfolk's: a Sankey diagram cannot name a node `Café` in either. |
| Entity codes | `Fish #amp; chips,B,10` | Supported | Rejected, as in Mermaid. Mermaid turns the code into characters its grammar does not take, and rejects the diagram; so does merfolk (`MF1004`). Write the character itself: `Fish & chips` works in both. |
| `;` | `A,B,10;` | Supported | Ordinary text, not a statement separator: this value reads as 10, and `A,B,10; B,C,5` is a fourth field, which Mermaid rejects, and so does merfolk (`MF1003`). |
| HTML that Mermaid keeps | `A,<b>B</b>,10`, `A,One<br>two,10` | Supported | Drawn as written, tags and all, on one line, as Mermaid's Sankey renderer draws it: neither reads HTML in a Sankey label, `<br>` included. |
| A `<` or `>` that is not a tag | `A,x < y,10` | Drawn differently | merfolk draws `x < y`. Mermaid's sanitiser stores the name as `x &lt; y`, and its renderer shows those characters: `x &lt; y`. Why: deliberate, Mermaid's sanitiser (DOMPurify) is not ported ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| HTML that Mermaid's sanitiser removes | `A,<script>x</script>B,10`, `A,a<b,10` | Not supported | Mermaid removes it before naming the node: the first name is `B`, the second `a`. merfolk keeps the name as written and draws it as text. So when another record names `B`, Mermaid has one node `B` where merfolk has two. The corpus treats these names as read the same (it compares names as the sanitiser would write merfolk's), so it does not catch this. Why: deliberate, as above. |
| Markdown | ``A,`**B**`,10`` | Supported | Drawn as written, as in Mermaid: Sankey labels are not Markdown. |
| A link that closes a loop, or links a node to itself | `Plant,Grid,8` then `Grid,Plant,2`; `A,A,10` | Drawn differently | Mermaid reads it, then its layout (d3-sankey) fails and it draws its error picture instead of the diagram. merfolk leaves out each link that would close a loop, in record order, and draws the rest, with warning `MF2681` from `Merfolk.validate` and `merfolk check` naming the link; the views do not pass that warning on to the app yet. Why: deliberate ([Sankey links that close a loop](../differences-from-mermaid.md#sankey-links-that-close-a-loop)). |
| A node named after a JavaScript object property | `constructor,B,10` | Drawn differently | merfolk gives `constructor` the next of the ten colours. Mermaid looks the colour up in a plain JavaScript object and finds `Object`'s own `constructor`, which a browser cannot paint, so that node takes no colour and every node after it takes the colour of the one before. Also `toString`, `__proto__`, `hasOwnProperty` and the other names every JavaScript object has. Why: deliberate, merfolk does not copy the bug ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), "Where merfolk draws differently from Mermaid"). |

## Colours and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Node colours | any diagram | Supported | Mermaid colours nodes with d3's ten Tableau colours in every theme, each node without a `nodeColors` colour taking the next. merfolk uses the same ten, in the same order, in light and in dark. An app can change them with `MermaidStyle`'s `colors`, under the names `sankeyNode0` to `sankeyNode9` ([your own colours](../theming.md#your-own-colours)); a source cannot (`themeVariables:` `sankeyNode0` is not a Mermaid variable, so it is ignored with info `MF2008`). |
| Label and outline colours through `themeVariables` | `themeVariables:` `textColor: '#ff0000'`, `mainBkg: '#ffffff'` | Supported | `textColor` colours the labels (and a node whose `nodeColors` text is not a colour); `mainBkg` the outlined labels' outline. These are the two Mermaid's Sankey stylesheet reads. An app can drop them ([`sourceStyles`](../theming.md#sourcestyles)). |
| Mermaid's look for Sankey diagrams | any diagram | Drawn differently | Mermaid 12.2.0 draws Sankey diagrams in its older `default` theme: labels in `#333` and Trebuchet MS, the outlined labels' outline lavender (`#ECECFF`). merfolk draws them in its one look, neo-lite: labels in `#28253D` and the app's font, outlines white. Nodes and links have the same colours in both. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Dark | `theme: dark` | Drawn differently | Light or dark comes from the system or the app, never the source ([common features](common.md#look-light-and-dark-fonts)). In dark, nodes keep the same ten colours and the labels take the dark palette's text colour. |
| Where links cross | two links whose bands overlap | Drawn differently | Mermaid multiplies the colours where links overlap (`mix-blend-mode: multiply`), so overlaps are darker. merfolk lays the later link over the earlier one at half opacity. Why: deliberate, merfolk's renderers draw without blend modes ([the Sankey design](../design/2026-11-22-sankey-diagrams.md), choice 9). |
| CSS classes and a stylesheet: `node`, `link`, `label`, `node-labels`, `sankey-label-bg`, `sankey-label-fg` | `themeCSS: ".link { stroke-opacity: 1 }"` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `nodeColors`, `linkColor` and `themeVariables`, above, or from the app ([theming guide](../theming.md)). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the step it took (`fitChart`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The chart fitted to the width | a three-column budget (`Salary,Budget,4000` …) in a 360-point view | Drawn differently | `fitChart`, taken only when the chart as written would be too small to read at the view's width (14-point labels shown at less than the readable size, 11 points by default). The chart is laid out again as wide as the view: every label right of its node, wrapped to fit before the next column (the last column's labels past the chart, which narrows to make room), the gap between nodes as tall as the tallest label, and the chart tall enough that the gaps take at most half of its most crowded column. |
| Too many columns to fit | Mermaid's energy example, eight columns, in a 360-point view | Drawn differently | When a column would leave its labels less than 40 points, or a word is wider than its room, the chart is kept as written, at readable size, and the view pans sideways; Mermaid scales its picture down instead. |

## Limits

Mermaid has no size limits on a Sankey diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`, and `MermaidConfiguration.workBudget`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the long-label limit on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 links | 501 records | Not supported | Error `MF3003`. `merfolk check` then also says "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it"; Mermaid draws it. |
| More than 2,000 nodes | | Not supported | Error `MF3002`. With the default link limit no diagram reaches it (500 links name at most 1,000 nodes); only an app that raises the link limit can. |
| A node with many links | one node linked to 250 others | Not supported | Error `MF3004`: the layout's sorting grows with the square of a node's links, and passes the work budget (1,000,000 units) at 234 links on one node when the diagram holds nothing else (fewer when the rest of the diagram uses some of the budget); 233 draws. 200 links on one node draws, with warning `MF5003` from `Merfolk.validate` (more than a quarter of the budget). |
