# Event modeling diagrams: what merfolk supports

Every feature of Mermaid's event modeling diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:44-08:00
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)
- **Revised**: 2026-12-09T04:36-08:00 (review against Mermaid 12.2.0's grammar, configuration and renderer: `theme`, `look` and `layout` in the `eventmodeling:` section each in a row of its own, `look` and `layout` Supported, since Mermaid's renderer reads neither; a lane is at least 130 tall; a data type Mermaid does not know; a frame with both a block and inline data, inline data before the block, two blocks of one name; sources of a kind the method does not expect; a `title` at a line's start is rejected indented too)
- **Revised**: 2026-12-09T04:50-08:00 (the global `fontSize` in a row of its own, Supported, since Mermaid's event modeling renderer measures its text at a fixed 16 whatever the source sets)

| | |
|---|---|
| What it is | How information changes in a system over time: a timeline of frames (screens, processors, commands, read models and events), each a box in a swimlane for its kind, with arrows between them. |
| Starts with | `eventmodeling` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [34 of 34](../../conformance/fixtures/mermaid-eventmodeling/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (32 accepted, 2 rejected), and on the 32 it reads the same diagram as Mermaid's tree and database hold: the same frames with their types, names, sources, data references and inline values, the same data blocks, notes, entities and given-when-then lists, the same title and accessibility texts and the `padding` setting. For this type the corpus also compares the swimlanes, which lane each box goes in, and the arrows, with what Mermaid's layout makes of them; it does not compare positions or sizes. This checks reading only. Drawing is checked against merfolk's own renderer cases (`conformance/render/eventmodeling/`), not against Mermaid's pictures; event modeling diagrams were not part of the side-by-side visual audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | The layout is Mermaid's arithmetic: the same lanes, box order, 70-point overlap between lanes, minimum and maximum box sizes and arrows. The differences: boxes are sized from the text merfolk draws, not Mermaid's markup, so they are narrower; a box is never placed over an earlier box of its own lane; data is shown as written, line by line; long lane labels wrap; text is in `textColor` and the app's font; in dark mode merfolk takes Mermaid's dark theme's colours; entity codes and HTML are drawn as written; a diagram with no frames shows the empty placeholder; in a narrow view the timeline runs down ([below](#at-a-phones-width)). |
| Drawn differently | Data in braces or quotes and a frame that refers to a block (shown as written, line by line); long lane labels (wrapped); colours in dark mode and the text colour; box sizes (from the text merfolk draws); a box over an earlier box of its own lane (moved off it); the font; the header with nothing after it (an empty placeholder); HTML and entity codes (drawn as written); and the timeline turned to run down at a phone's width. |
| Data only | A data block no frame refers to, `note`, `entity` and given-when-then lists: read into the parsed diagram, not drawn, as in Mermaid's renderer. |
| Ignored | `useMaxWidth` and `theme` in the `eventmodeling:` section. |
| Not supported | Settings from the web page (`mermaid.initialize`); more than 2,000 statements or 500 sources (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/eventmodeling.html) · [merfolk's event modeling design](../design/2026-12-09-event-modeling-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md#event-modeling-a-box-is-moved-off-an-earlier-box-of-its-lane-and-lane-labels-wrap) · [diagnostic codes](../../conformance/diagnostics.md#event-modeling-diagrams) |

The tables follow the headings of Mermaid 12.2.0's event modeling page, then list [every event modeling setting](#settings), [the look](#look), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently, skip the statement with the problem up to the next statement keyword (`tf`, `timeframe`, `rf`, `resetframe`, `data`, `note`, `entity`, `gwt`) and draw the rest.

## Basic Syntax

### Timeline

| Feature | Example | Status | Details |
|---|---|---|---|
| A time frame, compact | `tf 01 ui CartUI` | Supported | One box, in its type's swimlane, after the box before it: 10 right of the last box when it is in the same lane, otherwise starting 70 before the right edge of the box before it, as Mermaid places it. The box's text is the name in bold. |
| A time frame, relaxed | `timeframe 01 ui CartUI` | Supported | The same as `tf`. |
| The frame's number | `01`, `7`, `123` | Supported | One to three digits, as in Mermaid. The order of the numbers does not matter, only that each is used once. A fourth digit (`1234`) starts another token, so Mermaid rejects the frame, and so does merfolk (`MF1003`). |
| A number used twice | `tf 01 ui CartUI` then `tf 01 cmd AddItem` | Supported | Mermaid rejects it ("Duplicate event modeling frame ID"), and so does merfolk (`MF1881`, Mermaid's message). `01` and `1` are two numbers. The views leave the later frame out. |
| The same name in several frames | `tf 02 cmd AddItem` and `tf 04 cmd AddItem` | Supported | Each frame is its own box. |
| An inferred arrow | `tf 01 ui CartUI` then `tf 02 cmd AddItem` | Supported | A frame with no `->>` sources gets one arrow from the last box before it in another lane, as in Mermaid. It runs from two thirds along the source box to one third along the target box, bottom to top, or top to bottom when the source's lane is lower; 1 wide, with a filled arrowhead 10 long. |

### Inline data

| Feature | Example | Status | Details |
|---|---|---|---|
| Data in braces | `tf 02 cmd AddItem { description: string }` | Drawn differently | Read as Mermaid reads it, greedy to the last `}` on the line. merfolk shows the text between the braces under the name, in the platform's monospaced font. Mermaid cuts the value from after its first `{` to before the character before its last `}`, so `{a:1}` shows `a:` there and `a:1` in merfolk; and it sizes the box from the markup with its width divided by 3, where merfolk sizes it from the text drawn. Why: deliberate, to show the data as written ([event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choices 4 and 5). |
| An inline value not closed on its line | `tf 01 cmd AddItem { a: 1` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`, "An inline value is not closed with '}' on its line"). |

### Data block

| Feature | Example | Status | Details |
|---|---|---|---|
| A data block | `data AddItem01 {` … `}` | Supported | Read as Mermaid reads it: `{`, a line break, any lines, then `}` at the start of a line. |
| A frame that refers to a block | `tf 02 cmd AddItem [[AddItem01]]` | Drawn differently | merfolk shows the block's lines between its braces under the name, each on its own line, their common indentation removed. Mermaid's `<code>` joins the lines with spaces and wraps only there. Lines that do not fit the box's maximum height are not drawn, as Mermaid's box clips them. Why: deliberate, to show the data as written ([event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choice 5). |
| A reference to a block that does not exist | `tf 01 ui A [[Missing]]` | Supported | Accepted, and the box shows no data, as in Mermaid: references are never checked. |
| A block defined before the frame that refers to it | `data D {` … `}` then `tf 01 cmd A [[D]]` | Supported | Order does not matter, as in Mermaid. |
| Two blocks of the same name | `data D {` … `}` twice | Supported | Both are read; a frame that refers to `D` shows the first, as in Mermaid. |
| A block and inline data on one frame | `tf 01 cmd A [[D]] { a: 1 }` | Supported | The block is shown, as in Mermaid, which shows the block when it exists and the inline data only when it does not. |
| Inline data before the block reference | `tf 01 cmd A { a: 1 } [[D]]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): the reference comes first. |
| A block no frame refers to | `data Unused {` … `}` | Data only | Read and not drawn, as in Mermaid. The app finds it in the parsed diagram from `Merfolk.parse`: `EventModelingModel.data` (preview API). |
| Comment lines inside a block | `data D {`, `%% kept`, `}` | Supported | Part of the block's text, as in Mermaid, which keeps comment lines when it parses event modeling diagrams. |

### Resetting the flow

| Feature | Example | Status | Details |
|---|---|---|---|
| A reset frame, compact | `rf 04 evt External.InventoryChanged` | Supported | A box with no inferred arrow from the box before it, as in Mermaid. |
| A reset frame, relaxed | `resetframe 04 event External.InventoryChanged` | Supported | The same as `rf`. |
| A reset frame with a source | `rf 03 rmo CartItems ->> 01` | Supported | One arrow from frame `01`. |

### Multiple relations

| Feature | Example | Status | Details |
|---|---|---|---|
| Several sources | `tf 01 rmo CartUI ->> 02 ->> 03 ->> 04` | Supported | One arrow from each named frame that already has a box, in the order written, as in Mermaid. A frame written later in the source has no box yet, so it gets no arrow, in Mermaid and in merfolk. |
| A source that names no frame | `tf 02 cmd AddItem ->> 99` | Supported | Accepted, with no arrow, as in Mermaid. |
| A source of a kind the method does not expect | `tf 01 evt E` then `tf 02 ui U ->> 01` | Supported | Accepted, with the arrow, as in Mermaid. Mermaid's grammar package has a check that a command takes its input from a screen or processor, an event from a command and so on, but Mermaid 12.2.0's parser does not run it, so nothing is reported. |

## Event Modeling patterns

| Feature | Example | Status | Details |
|---|---|---|---|
| State change | `tf 01 ui CartUI`, `tf 02 cmd AddItem`, `tf 03 evt ItemAdded` | Supported | Three boxes in three lanes, an arrow into each of the last two. A renderer case draws it (`conformance/render/eventmodeling/patterns`). |
| State view | `tf 03 evt ItemAdded`, `tf 02 rmo CartItems`, `tf 04 ui CartUI` | Supported | |
| Translation | `tf 03 evt External.InventoryChanged`, `tf 02 pcr InventoryProcessor`, `tf 04 cmd ChangeInventory`, `tf 05 evt Cart.InventoryChanged` | Supported | |

## Details of the Syntax

### Entity types

| Feature | Example | Status | Details |
|---|---|---|---|
| A screen | `ui` | Supported | In the `UI/Automation` lane, filled white, as Mermaid's default theme draws it. |
| A processor | `pcr`, `processor` | Supported | In the `UI/Automation` lane, filled pink. |
| A command | `cmd`, `command` | Supported | In the `Command/Read Model` lane, filled blue. |
| A read model | `rmo`, `readmodel` | Supported | In the `Command/Read Model` lane, filled green. |
| An event | `evt`, `event` | Supported | In the `Events` lane, filled orange. |
| A type Mermaid does not know | `tf 01 xyz CartUI` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a model entity type (ui, pcr, rmo, cmd, evt or their long names) …"). |

### Swimlanes and Namespaces

| Feature | Example | Status | Details |
|---|---|---|---|
| The three lanes | `UI/Automation`, `Command/Read Model`, `Events` | Supported | Drawn top to bottom in that order, each as tall as its tallest box plus 30 (a box is at least 100 tall, so a lane is at least 130), 10 apart, filled light grey, as Mermaid draws them. A lane with no box is not drawn. |
| A namespace | `rf 01 evt Inventory.InventoryChanged` | Supported | A name of exactly two parts opens a new lane after its type's other lanes, labelled `UI/A: Inventory`, `C/RM: Inventory` or `Stream: Inventory`, and the box shows the second part. As in Mermaid, every namespaced frame opens a lane of its own, even when an earlier frame has the same namespace (Mermaid's page says the namespace and type form one lane; its code does not find the earlier one). |
| A name of three parts or more | `tf 01 cmd A.B.C` | Supported | No namespace: the box goes in its type's lane and shows the whole name, as in Mermaid. |
| A long lane label | `rf 01 evt OrderFulfilmentAndExpressShipping.E` | Drawn differently | merfolk wraps the label at 210 points, before the first box at 250; the lane keeps Mermaid's height. Mermaid draws it on one line, running on under the boxes. Why: deliberate ([the pictures](../differences-from-mermaid.md#event-modeling-a-box-is-moved-off-an-earlier-box-of-its-lane-and-lane-labels-wrap); [event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choice 7). |

### Data block data types

| Feature | Example | Status | Details |
|---|---|---|---|
| A data type | `` tf 01 rmo UserAdded `json`{ "name": "foo" } `` | Supported | Read, and the data shown the same whatever the type, as Mermaid's page says of its renderer. The types are `json`, `jsobj`, `figma`, `salt`, `uri`, `md`, `html` and `text`. |
| A data type on a block | ``data UserAdded01 `json`{`` … `}` | Supported | |
| A data type Mermaid does not know | ``tf 01 cmd A `xml`{ a }`` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a data type (json, jsobj, figma, salt, uri, md, html or text) after '`'"). |

## Settings

Every key of the `eventmodeling:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `eventmodeling:` …) or a directive (`%%{init: {"eventmodeling": {…}}}%%`).

| Feature | Example | Status | Details |
|---|---|---|---|
| `padding` | `padding: 60` | Supported | The margin round the lanes (30). merfolk takes 0 to 1,000: outside that, warning `MF2008` and the nearer end ("outside 0 to 1,000; merfolk uses 0"); a value that is not a number, info `MF2008` and the default. Mermaid uses any value as written. |
| `rowHeight` | `rowHeight: 40` | Supported | Info `MF2008`. Mermaid's renderer never reads it either. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: handDrawn` | Supported | Info `MF2008`. Mermaid's event modeling renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's event modeling renderer has one layout too, so it changes nothing there either. |
| The global `fontSize` | `fontSize: 20` | Supported | Info `MF2008` ("the host sets the font"). Mermaid's event modeling renderer measures its text at a fixed 16, and its stylesheet takes the theme's font size, not this setting, so the global `fontSize` changes nothing there either. merfolk sizes the text from the app's font ([common features](common.md#settings)). |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ eventmodeling: { padding: 0 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive. Why: not decided yet; no decision records it. |

## Look

| Feature | Example | Status | Details |
|---|---|---|---|
| The colours in light mode | any event modeling diagram | Supported | Mermaid 12.2.0 draws event modeling diagrams in its older `default` theme, and merfolk uses that theme's colours for the box fills and outlines and the lanes' grey. The arrows are in `lineColor`, black in merfolk's light mode where Mermaid's default theme gives dark grey (`#333333`). A source's `themeVariables` for them (`emUiFill`, `emCommandFill`, `emEventStroke`, `emSwimlaneBackgroundOdd`, `emArrowhead`, `emRelationStroke` and the rest) recolour them, as in Mermaid. |
| The colours in dark mode | any event modeling diagram, with the system or app in dark mode | Drawn differently | merfolk takes Mermaid's `dark` theme's event modeling colours (dark fills, lighter outlines, lanes lightened from the background). Mermaid draws them only for `theme: dark`, which merfolk ignores (light or dark comes from the system or the app). Why: deliberate, so the diagram is readable in dark mode ([event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choice 6). |
| The text colour | any event modeling diagram | Drawn differently | merfolk draws the box text in `textColor`. Mermaid's box text is black in every theme, which is unreadable on its own dark fills. Why: deliberate (choice 6 of the design). |
| Box sizes | `tf 01 cmd AddItem` | Drawn differently | merfolk sizes each box from the text it draws: the name in bold and the data in the monospaced font, between Mermaid's minimum and maximum sizes. Mermaid sizes it from its HTML markup (the `<b></b>` tags count) and divides the width by 3 when there is data. So merfolk's boxes are narrower, and boxes with data as wide as their data. Why: deliberate ([event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choice 4). |
| A box over an earlier box of its own lane | `tf 01 cmd ACommandWithAVeryLongNameThatMakesItsBoxWide`, `tf 02 evt E`, `tf 03 cmd C` | Drawn differently | Mermaid's 70-point overlap can start a box inside a wide earlier box of its own lane, and Mermaid draws it there, over that box's text. merfolk starts a box no further left than 10 past the last box of its own lane, and every later box follows from there, so such a diagram is wider than Mermaid's. Why: deliberate ([the pictures](../differences-from-mermaid.md#event-modeling-a-box-is-moved-off-an-earlier-box-of-its-lane-and-lane-labels-wrap); choice 4 of the design). |
| The font | any event modeling diagram | Drawn differently | The app's font ([fonts](../differences-from-mermaid.md#fonts)), and the platform's monospaced font for data. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its event modeling page does not describe, and what merfolk adds.

| Feature | Example | Status | Details |
|---|---|---|---|
| Statements on one line | `eventmodeling tf 01 ui A tf 02 cmd B` | Supported | Line breaks are white space like any other in Mermaid's grammar, so statements may share a line or run across lines. |
| The header with nothing after it | `eventmodeling` | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `merfolk check` (`Merfolk.validate`) fails it with error `MF5002` ("The diagram has nothing to draw"), in strict and lenient mode alike. Why: deliberate, as for a header alone in every type ([common features](common.md#reading-a-source); [`MF5002`](../../conformance/diagnostics.md#mf5002)). |
| The header or a keyword in another case | `EVENTMODELING`, `TF 01 ui A` | Supported | Mermaid rejects them, and so does merfolk: `EVENTMODELING` is no diagram type (`MF1001`, with a hint), `TF` is a name where a statement should start (`MF1003`). |
| Names outside ASCII | `tf 01 ui Café` | Supported | Rejected, as in Mermaid. Mermaid's names are ASCII letters, digits and `_`, so it rejects the source, and so does merfolk (`MF1004`, "Unrecognized text 'é'"). |
| Spaces in a qualified name | `tf 01 evt Cart . ItemAdded` | Supported | Read as `Cart.ItemAdded`, as in Mermaid. |
| Data in quotes | `tf 01 cmd A "quoted"`, `tf 01 cmd A 'quoted'` | Drawn differently | Read as Mermaid reads it. merfolk shows the text between the quotes; Mermaid shows no data for a value without a `{`. Why: deliberate (choice 5 of the design). |
| `note` | `note 01 {` … `}` | Data only | Read and not drawn, as in Mermaid. In the parsed diagram from `Merfolk.parse`: `EventModelingModel.notes` (preview API). |
| `entity` | `entity Cart` | Data only | Read and not drawn, as in Mermaid. In the parsed diagram: `EventModelingModel.entities`. |
| Given-when-then lists | `gwt 01 given evt ItemAdded then rmo CartItems` | Data only | Read and not drawn, as in Mermaid. In the parsed diagram: `EventModelingModel.gwts`, each entry with its type, which Mermaid's tree drops. |
| `title`, `accTitle` and `accDescr` after a space | `eventmodeling title Cart`, `tf 01 ui A title Cart` | Supported | On the line of the header or of another statement. Read, and not drawn, as in Mermaid. merfolk gives the last `accTitle` and `accDescr` to screen readers as the diagram's title and description; Mermaid does not. A `title` statement is not used for that: the accessibility title is `accTitle`, else the frontmatter title. |
| `title`, `accTitle` and `accDescr` at the start of a line | `eventmodeling` then `title Cart` on the next line, indented or not | Supported | Rejected, as in Mermaid. Mermaid's lexer reads the word there as a name, even after spaces that start the line, and rejects the source; so does merfolk (`MF1003`, "Mermaid's lexer reads 'title' here as a name: it reads a 'title' statement only after a space or tab on a line"). |
| A title in the frontmatter | `---` `title: Cart` `---` | Supported | Not drawn, as in Mermaid. merfolk uses it as the diagram's accessibility title when there is no `accTitle`. |
| Comments | `%% a comment`, `// a comment`, `/* … */` | Supported | All three, as in Mermaid's grammar. |
| HTML in a name or data | `tf 01 cmd A { <b>x</b> }` | Drawn differently | Drawn as written, tags and all. Mermaid draws box text as HTML, so `<b>x</b>` is bold there. Why: deliberate, merfolk draws text, never HTML ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Entity codes | `tf 01 cmd A { #9829; }` | Drawn differently | Drawn as written: merfolk shows `#9829;`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Taps and screen readers | any event modeling diagram | Supported | Not in Mermaid, which draws a picture only. In merfolk each lane is a group read as "Events swimlane, 3 frames", each box an element read as its type, name and frame ("Command AddItem, frame 02", then its data), each arrow read as "CartUI to AddItem". The reading order is the lanes, then each frame in time order followed by the arrows into it. |
| Streaming | a diagram arriving statement by statement | Supported | A statement is drawn once nothing more text could add can change it: the last frame when the next statement starts on a later line, never a frame whose sources or data may still continue ([streaming](common.md#reading-a-source)). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws Mermaid's layout, scaled to fit. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [event modeling design](../design/2026-12-09-event-modeling-diagrams.md), choice 7).

| Feature | Example | Status | Details |
|---|---|---|---|
| A timeline that fits | the state change pattern | Supported | Drawn as Mermaid lays it out, scaled to the width. |
| A timeline turned to run down | a long timeline in a view the width of a phone | Drawn differently | When the timeline is too wide to read at the view's width, merfolk turns it: each lane is a column, side by side in lane order with its label at the top, as wide as the width allows (at least 80); boxes are as wide as their column, their text wrapped there; time runs down. An arrow between columns runs from the source's side facing the target to the target's facing side. The scene reports `flipDirection`. Once turned, the diagram stays turned while it streams in, and turns back only by the shared rule for every turned diagram. A renderer case shows it (`conformance/render/eventmodeling/turned`). |

## Limits

Mermaid has no size limit on an event modeling diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past either, the diagram fails: the views draw nothing, and `merfolk check` says it fails and that "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it", although Mermaid draws it. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 statements | 2,001 frames | Not supported | Error `MF3002` ("More than 2000 event modeling frames and other statements"). Frames, data blocks, notes, entities and given-when-then lists all count. |
| More than 500 sources | 501 `->>` sources in all | Not supported | Error `MF3003`. Only `->>` sources count; inferred arrows do not. |
