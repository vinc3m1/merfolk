# Kanban boards: what merfolk supports

Every feature of Mermaid's kanban boards, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:11-08:00
- **Revised**: 2026-12-09T03:27-08:00 (review fixes: brackets and the word `kanban` in text, `@` and `^`, text left open, `classDef` and the other flowchart statements, a column whose metadata merfolk cannot read, a ticket row too tall for its card, a `sectionWidth` written as text)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-24T19:35-08:00 (no `MF2009` for an icon Mermaid does not draw either)

| | |
|---|---|
| What it is | Tasks moving through the stages of a workflow: columns side by side, each with its cards under it. |
| Starts with | `kanban` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [46 of 46](../../conformance/fixtures/mermaid-kanban/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (45 accepted, 1 rejected), and on the 45 it reads the same board as Mermaid's database holds: the same columns and cards in the same order, with their ids, texts and indentation, each card's ticket, assignee, priority and icon, each column's ticket, icon and `:::` class, and the two settings Mermaid's database keeps, `ticketBaseUrl` and `sectionWidth` (compared when it is from 80 to 2,000). A one-off run of 12,000 generated kanban sources through Mermaid and merfolk's strict parser agreed on all but those with YAML numbers merfolk does not read ([below](#adding-metadata-to-tasks)). This checks reading only. Drawing is checked against merfolk's own golden images (three kanban boards); the side-by-side audit of 2026-11-22 did not include kanban boards (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions and sizes follow Mermaid's kanban renderer, ported number for number; text is in the app's font, so sizes differ a little. The colours are merfolk's one look, not Mermaid's older default theme. A ticket and an assignee too wide for one row are stacked (the card does not grow to hold the second line, so with three lines or more the text crosses its edges, as Mermaid's does for any tall ticket row), a `sectionWidth` written as text (`"300"`) is ignored, column titles take their column's label colour, the eleventh column and later are coloured, two columns with one id do not repeat each other's cards, and HTML, entity codes and math are drawn as written. In a narrow view the columns are folded into rows ([below](#at-a-phones-width)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme), the eleventh column and later, and the column title's colour; two columns with the same id; a ticket and an assignee too wide to share a row (stacked); `sectionWidth` out of range or written as text, and a `ticketBaseUrl` that is not text; HTML, entity codes and math (drawn as written); and the columns folded into rows at a phone's width. |
| Data only | `ticketBaseUrl` and the ticket links it makes: handed to the app's tap handler, never opened. |
| Ignored | `theme` and `look`, and the `mindmap:` settings Mermaid's kanban renderer reads. |
| Not supported | Card metadata written with YAML merfolk does not read (strict mode rejects it, Mermaid does not); more than 2,000 columns and cards (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/kanban.html) · [merfolk's kanban design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md#kanban-requirement-and-c4) · [diagnostic codes](../../conformance/diagnostics.md#kanban-boards) |

The tables follow the headings of Mermaid 12.2.0's kanban page, then list [every kanban setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently, skip the line with the problem and draw the rest of the board.

## Overview

| Feature | Example | Status | Details |
|---|---|---|---|
| A board | `kanban`, then columns, each with its cards indented under it | Supported | Laid out as Mermaid's kanban renderer lays it out: columns `sectionWidth` wide (200) and 5 apart, their tops level; cards 5 apart under the tallest column title; each column as tall as its cards plus 30, at least 50; 10 around the board. merfolk uses no layout engine of its own here. |
| The look | any board | Drawn differently | Mermaid 12.2.0 draws kanban boards in its older `default` theme and `classic` look: columns in the default theme's pale colours, outlined in their own fill colour. merfolk draws its one look, neo-lite: the same sizes and positions, each column filled with the `redux-color` palette's colour lightened as Mermaid's kanban styles lighten it, with a thin `nodeBorder` outline, and cards filled with `background` and outlined in `nodeBorder`, as Mermaid's are. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |

## Defining Columns

| Feature | Example | Status | Details |
|---|---|---|---|
| A column with an id and a title | `id1[Todo]` | Supported | The title centred at the top of the column, wrapped at the column's width. Each column is one screen-reader element, read as "Column: Todo, 2 cards". |
| A column that is one word | `Todo` | Supported | The word is both its id and its title, as in Mermaid's full example. |
| A column or card without brackets that holds a bracket | `Done (2024)` | Supported | Not one name: a `(`, `)` or `[` starts the node's text, as in Mermaid. `Done (2024)` is the column with the id `Done ` (with its space) and the title `2024`, in Mermaid and merfolk. Write `done["Done (2024)"]` to show the whole text. A `{` or `}` there makes Mermaid reject the board, and merfolk too (`MF1004`). |
| A column or card whose text or id starts with the word `kanban` | `Kanban training`, `Kanban[Board]`, `Kanban-board` | Supported | Rejected, as in Mermaid. Mermaid reads `kanban`, in any capitals, as its keyword wherever a node starts with that whole word, and rejects the board; merfolk rejects it too (`MF1003`, "Expected a node, found 'Kanban'"), and the views skip the line. The word is fine later in the text (`Learn kanban`), inside brackets (`[Kanban board]`, `a[Kanban board]`), or as part of a longer word (`kanbanize[Set up board]`). |
| A column without an id | `[In progress]` | Supported | The text is both its id and its title, as in Mermaid. |
| Which lines are columns | `  todo[Todo]` as the first line after `kanban` | Supported | The first node's indentation is the column level, as in Mermaid: every later node indented exactly as much is a column, any other node a card of the column before it. Columns may start at the left edge or be indented; a tab counts as one space. |
| A column with no cards | `done[Done]` with nothing under it | Supported | An empty column 50 high, as Mermaid draws it. |
| Which colour each column takes | ten columns | Supported | Column 1 is filled with `cScale2` made lighter, column 2 with `cScale3`, and so on to column 10 with `cScale11`, as Mermaid's kanban styles fill them; the colours themselves are merfolk's palette (the look row above). A source can set them with `themeVariables` (`cScale2` to `cScale11`, `cScaleLabel2` to `cScaleLabel11` for the titles, `background`, `nodeBorder` and `textColor` for the cards), and an app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| The eleventh column and later | eleven columns | Drawn differently | Mermaid has no colour rule past the tenth column and fills them black; merfolk takes the ten colours round again. Why: deliberate, Mermaid's picture is broken there ([kanban design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid)). |
| The column title's colour | any column | Drawn differently | merfolk draws the title in `cScaleLabel2` to `cScaleLabel11`, the colour Mermaid's styles give a column's text; Mermaid's title is HTML and takes `textColor` instead. Why: deliberate, since `textColor` is unreadable on the pale fill in the dark theme ([kanban design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid)). |
| Two columns with the same id | `col[Todo]` … `col[Again]` | Drawn differently | Read as Mermaid reads it. Mermaid then draws the cards of both columns under each, so every card shows twice; merfolk draws each card once, under the column it was written under. Why: deliberate ([kanban design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md#choices), choice 2). |

## Adding Tasks to Columns

| Feature | Example | Status | Details |
|---|---|---|---|
| A card with an id and a text | `docs[Create Documentation]` | Supported | A rounded box 15 narrower than its column, the text at its top left, wrapped 25 narrower than the column. Each card is one screen-reader element, read with its ticket, assignee and priority ("Create Documentation, ticket MC-1, assigned to knsv, priority High"). |
| A card that is one word or more, or text without an id | `Write docs`, `[Create Documentation]` | Supported | The text is both its id and what is drawn, as in Mermaid. |
| A long text | `id6[Create renderer so that it works in all cases. …]` | Supported | Wrapped at the card's width, and the card grows to hold it. |
| Cards indented more than other cards | `a[One]`, then `b[Deeper]` indented further | Supported | Every node that is not a column is a card of the column before it, however deep: Mermaid has no nesting, and the cards stack in the order written. |
| Two cards with the same id | `id3[…]` in two columns, as in Mermaid's full example | Supported | Both are drawn, each in its own column. |
| A card indented less than the columns, with nodes after it | `    col[Todo]`, then `  b[Shallow]`, then `    c[Next]` | Supported | Mermaid rejects it ("Items without section detected"), and so does merfolk (`MF1761`). The views warn once and draw the whole board, the shallow card in the column before it. |
| A card indented less than the columns, last in the board | `    col[Todo]`, then `  b[Shallow]` at the end | Supported | Mermaid accepts it as a card of the last column, and so does merfolk. |

## Adding Metadata to Tasks

| Feature | Example | Status | Details |
|---|---|---|---|
| Metadata with `@{ … }` | `id3[Update]@{ ticket: MC-2037, assigned: 'knsv', priority: 'High' }` | Supported | Read as YAML with js-yaml's JSON schema, as Mermaid reads it. The keys are below. |
| Metadata over several lines | `a[Card]@{`, `ticket: MC-1`, `assigned: knsv`, `}` on lines of their own | Supported | |
| A quoted value over several lines | `a[Card]@{ label: "two` / `lines" }` | Supported | Each line break, and the spaces after it, becomes a line break, as in Mermaid. |
| Numbers and booleans as values | `@{ ticket: 2038, assigned: true }` | Supported | Written as JavaScript writes them: `2038`, `true`. |
| Keys Mermaid does not use | `@{ color: red }` | Supported | No effect, in Mermaid or merfolk, and no note. |
| Metadata Mermaid cannot read | `@{ ticket: A, ticket: B }`, or `@{` and `}` with nothing between them | Supported | Mermaid rejects it, and so does merfolk (`MF1007`, with js-yaml's reason). |
| Two `@{ … }` blocks after one node | `a[Card]@{ ticket: MC-1 }@{ assigned: knsv }` | Supported | Mermaid joins the two blocks and rejects the result, and so does merfolk (warning `MF2004`, which strict mode treats as a rejection). |
| YAML merfolk does not read | `@{ ticket: &t MC-1 }`, `@{ assigned: [a, b] }`, `@{ ticket: 0x10 }`, `@{ ticket: 1e3 }`, `@{ hello }` | Not supported | Warning `MF2004`, and strict mode rejects the source although Mermaid accepts it (Mermaid writes `MC-1`, `a,b`, `16`, `1000`, and no field for `hello`). The views leave the node out. On a card, only that card is missing. On a column, the column is missing: its cards are drawn under the column before it, and when it is the first column, its first card becomes the first column and sets which lines are columns, so the later columns are read as cards indented less than the columns and the views also report `MF1761` (`col[Todo]@{ ticket: 0x10 }`, then `a[One]`, `done[Done]`, `b[Two]`: the views draw the columns `One`, holding the card `Done`, and `Two`, with the error at `b[Two]`). Why: not yet ([YAML merfolk does not read](../differences-from-mermaid.md#yaml-merfolk-does-not-read)). |

## Supported Metadata Keys

| Feature | Example | Status | Details |
|---|---|---|---|
| `assigned` | `@{ assigned: 'knsv' }` | Supported | Drawn under the text, ending 10 from the card's right edge. |
| `ticket` | `@{ ticket: MC-2038 }` | Supported | Drawn under the text, at the left. Without `ticketBaseUrl` it is plain text, as in Mermaid; with it, see [Configuration Options](#configuration-options). |
| The card's height | any card with a ticket or an assignee | Supported | As Mermaid works it out: the text's height plus 20, plus half the height of the ticket and assignee row. The row is drawn under the text, so the card holds it only while the row is at most 40 high (two lines at the default 14-point size). A taller row, such as a ticket that wraps onto three lines, crosses the card's edges: the card's text starts above its top edge and the row ends below its bottom edge, in Mermaid and merfolk. |
| A ticket and an assignee too wide to share a row | `@{ ticket: PROJECT-2038-BACKEND, assigned: 'Somebody With A Long Name' }` | Drawn differently | Mermaid draws the two over each other; merfolk puts the assignee on the lines under the ticket. The card is not made taller for this (the row above): a one-line ticket over a one-line assignee fits, but with three lines or more between them the text crosses the card's top and bottom edges, as in merfolk's golden image of a long ticket (`kanban_tickets`). merfolk stacks them only when the two together are wider than the card's width less 18, while the room between the card's paddings is its width less 20, so a pair that nearly fills the row stays on one line with little or no gap, up to 2 over each other: in merfolk's iOS golden image of Mermaid's full example (`kanban_basic`), `MC-2038` and `K.Sveidqvist` touch; with Android's font they are a few points apart. Why: stacking is deliberate, Mermaid's picture is unreadable there ([kanban design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid)); the text crossing the edges and the touching pair: not yet fixed. |
| `priority`: `Very High`, `High`, `Low`, `Very Low` | `@{ priority: 'Very High' }` | Supported | A line 4 wide down the card's left edge: red, orange, blue and light blue, as Mermaid draws it. |
| `priority`: `Medium`, or any other value | `@{ priority: 'Medium' }`, `@{ priority: 'high' }` | Supported | No line, as in Mermaid, which compares the value as written, capitals and all. The value is kept and read out to screen readers. |

## Configuration Options

| Feature | Example | Status | Details |
|---|---|---|---|
| `ticketBaseUrl` | `config:` `kanban:` `ticketBaseUrl: 'https://example.atlassian.net/browse/#TICKET#'` | Data only | Each ticket is drawn underlined, as Mermaid draws its link, but merfolk never opens it. A tap on the card hands the link to the app: `event.link`, with `linkTarget` `_blank`, cleaned as Mermaid cleans links (`javascript:` and other unsafe schemes become `about:blank`). The first `#TICKET#` is replaced by the ticket, as JavaScript's `replace` does it, so a second one stays as written; a base URL without `#TICKET#` is the link itself. The parsed board also gives it: `KanbanModel.ticketLink(card)` (preview API). Mermaid's ticket is a link that opens in a new tab. Why: deliberate, merfolk never opens a link itself ([README](../../README.md#links-in-diagrams-open-them-yourself-carefully)). |

## Full Example

| Feature | Example | Status | Details |
|---|---|---|---|
| The full example on Mermaid's page | `kanban`, `Todo`, `[Create Documentation]`, … `id12[Can't reproduce]` | Supported | Read the same as Mermaid reads it (one of the 46 harvested sources), and drawn as above. |
| Blank lines between columns | an empty line before `id12[Can't reproduce]` | Supported | Blank lines are fine anywhere but right after `kanban` ([below](#not-in-mermaids-docs)). |

## Settings

Every key of the `kanban:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `kanban:` …) or a directive (`%%{init: {"kanban": {…}}}%%`).

| Feature | Example | Status | Details |
|---|---|---|---|
| `sectionWidth` | `sectionWidth: 300` | Supported | A column's width; the cards are 15 narrower. |
| `sectionWidth` outside 80 to 2,000 | `sectionWidth: 50`, `sectionWidth: 5000` | Drawn differently | merfolk uses the nearer end, with warning `MF2008`; Mermaid uses any number. Why: deliberate, so no setting can make a size the layout cannot take ([common features](common.md#settings)). |
| `sectionWidth: 0` | `sectionWidth: 0` | Supported | Mermaid takes `0` as "not set" and draws 200 wide; merfolk ignores it with info `MF2008` and draws 200 wide too. |
| `sectionWidth` written as text that is a number | `sectionWidth: "300"` | Drawn differently | merfolk ignores it, with info `MF2008`, and draws 200 wide. Mermaid's arithmetic turns the text into the number, so it draws columns 300 wide (checked in an SVG Mermaid drew). Why: not yet; merfolk reads only a number written as a number here. |
| `sectionWidth` negative or text that is not a number | `sectionWidth: -10`, `sectionWidth: wide` | Drawn differently | merfolk ignores it, with info `MF2008`, and draws 200 wide. Mermaid accepts the board but uses the value as it is, so its columns have a negative width or the width `wide`, which an SVG cannot draw, and the board is not drawn properly. Why: deliberate, so no setting can make a size the layout cannot take ([common features](common.md#settings)). |
| `ticketBaseUrl` | `ticketBaseUrl: 'https://…/#TICKET#'` | Data only | As [above](#configuration-options). |
| `ticketBaseUrl` that is not text | `ticketBaseUrl: 5` | Drawn differently | merfolk ignores it, with info `MF2008`, and draws tickets without a link. Mermaid's renderer fails on it, so a board with any ticket is not drawn at all. |
| `padding` | `padding: 30` | Supported | Info `MF2008`. Mermaid 12.2.0's kanban renderer never reads it (it reads `mindmap.padding` instead, [below](#not-in-mermaids-docs)), so it changes nothing in either. |
| `useMaxWidth` | `useMaxWidth: false` | Supported | Info `MF2008`. Mermaid's kanban renderer reads `mindmap.useMaxWidth` instead, so this changes nothing in either. merfolk's views always fit the board to their width, scaling down but never below readable text. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid's kanban renderer does not read it either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. A kanban board is not laid out by a layout engine, in Mermaid or merfolk. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. In Mermaid it sets the theme for kanban boards alone. merfolk draws one look; light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: handDrawn` | Ignored | Info `MF2008`. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| A key Mermaid does not know | `foo: 1` | Supported | Mermaid drops it, and so does merfolk, with info `MF2008` ("Mermaid does not know it"). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its kanban page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| The mindmap's brackets | `a(round)`, `b((circle))`, `c{{hex}}`, `d)cloud(`, `e))bang((`, `f(-x-)` | Supported | The kanban grammar is the mindmap's, so it takes all its brackets. Mermaid draws every one as an ordinary card or column, and so does merfolk. `f(-x-)` has the text `x-`, in both. |
| Quoted text | `col["Todo (now)"]` | Supported | Lets the text hold brackets, `@` and `^`. |
| Brackets inside a node's brackets | `a[Fix bug (urgent)]`, `a[Fix [a] now]`, `a[Fix {a} now]` | Supported | Rejected, as in Mermaid. A node's text may not hold `(`, `)`, `[`, `]`, `{` or `}` unless it is in quotes: Mermaid rejects the board, and so does merfolk (`MF1003`, "Expected a line break after the node, found 'urgent'", or `MF1005`); the views skip the line. Write `a["Fix bug (urgent)"]`, which both read as `Fix bug (urgent)`. |
| A bracket, string, icon or metadata block left open | `a[Fix bug`, `::icon(fa fa-book`, `a[x]@{ ticket: MC-1` | Supported | Mermaid rejects the board, and so does merfolk, with `MF1005`: "A node's text is not closed with a bracket", "An icon is not closed with ')'", "Shape data is not closed with '}'". |
| `@` or `^` where Mermaid has no rule for it | `mail user@example.com` (a card without brackets), `a[x]@{ ticket: A^B }` | Supported | Rejected, as in Mermaid. Mermaid's lexer fails on an `@` that does not start `@{` outside brackets, and on a `^` in metadata outside quotes, and rejects the board; merfolk rejects it too (`MF1004`, "Unrecognized text '@'"). Inside brackets (`a[mail user@example.com]`), in a metadata value (`assigned: user@example.com`) or in quotes (`ticket: "A^B"`) both are fine. |
| Markdown | `a[**bold** and _italic_]`, ``a["`**bold**`"]`` | Supported | Every column title and card text is Markdown in Mermaid's kanban, with or without the backtick quotes: bold and italic are drawn ([common features](common.md#labels-and-text)). |
| Line breaks with `<br>` | `a[One<br>two]` | Supported | `<br>`, `<br/>` and `<br />`. |
| HTML | `a[Some <b>bold</b> text]` | Drawn differently | Mermaid draws kanban text as HTML, so `<b>` is bold; merfolk draws the tags as written. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Entity codes | `a[Fish #amp; chips #9829;]` | Drawn differently | Read as Mermaid reads them, drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |
| Math | `a[$$x^2$$]` | Drawn differently | Drawn as the source text; Mermaid draws it with KaTeX. Why: not yet; no decision records it. |
| `::icon(…)` | `::icon(fa fa-book)` on the line after a card or column | Supported | Kept in the parsed board (`KanbanItem.icon`) and not drawn, as in Mermaid, whose kanban renderer draws no icon. No warning, since nothing is missing from the picture. |
| `icon` in the metadata | `a[Card]@{ icon: "fa:user" }` | Supported | As `::icon(…)`. |
| `:::` on a line of its own | `:::urgent` on the line after a card or column | Supported | Kept in the parsed board (`KanbanItem.cssClass`), with no effect, as in Mermaid, whose board data leaves the class out of what it draws. |
| `:::` on the node's own line | `a[Card]:::urgent` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `::icon(…)` or `:::` before any node | `kanban`, then `::icon(fa fa-book)` | Supported | Mermaid rejects it, and so does merfolk (`MF1762`). |
| `label` in the metadata | `a[Card]@{ label: 'From data' }` | Supported | Replaces the text, as in Mermaid. |
| `shape` in the metadata | `a[Card]@{ shape: rect }` | Supported | No effect: drawn as a card, in Mermaid and merfolk. |
| A `shape` with capitals or `_` | `a[Card]@{ shape: kanbanItem }` | Supported | Mermaid rejects it ("Shape names should be lowercase"), and so does merfolk (`MF1006`). |
| Metadata on a node without brackets | `a@{ ticket: MC-1 }` | Supported | A card with the text `a`. |
| A column's metadata | `col[Todo]@{ ticket: MC-9, assigned: knsv }` | Supported | Read and kept; only the title is drawn, in Mermaid and merfolk. |
| `%%` comments | `%% a comment`, `a[One] %% after a card` | Supported | On a line of their own or after a node. |
| `#` | `# not a comment` | Supported | Not a comment: a card or column with that text, as in Mermaid. |
| `;` between statements | `col[Todo]; a[One]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). One node a line. |
| A node on the `kanban` line | `kanban col[Todo]` | Supported | The first column, as in Mermaid. |
| A blank line right after `kanban` | `kanban`, an empty line, then the columns | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Mermaid does not allow a blank line right after 'kanban'"). |
| `KANBAN` in capitals | `KANBAN` | Supported | Mermaid finds no diagram type, and merfolk fails it with `MF1001`, with the hint to write `kanban`. |
| `accTitle`, `accDescr` and `title` | `accTitle: Board` | Supported | The kanban grammar has none of these: Mermaid reads the line as a column or card named `accTitle: Board`, and so does merfolk. The block form, `accDescr {` with lines after it and `}`, makes Mermaid reject the board, since a lone `{` has no rule in its lexer, and merfolk rejects it too (`MF1004`, "Unrecognized text '{'"). |
| `classDef`, `class`, `style`, `linkStyle` and `click` | `classDef urgent fill:#f00`, `style a fill:#f00`, `click a "https://example.com"` | Supported | The kanban grammar has none of these either, so they do not style a card or make it tappable: Mermaid reads each line as a column or card with that text (`style a fill:#f00` indented as the columns is a column of that name), and so does merfolk. To style cards, use `themeVariables` ([above](#defining-columns)); for a tappable card, a ticket with `ticketBaseUrl` ([above](#configuration-options)). |
| A frontmatter title | `---` `title: Sprint board` `---` | Supported | Not drawn, as Mermaid draws none on a kanban board; used as the board's accessibility label ([common features](common.md#accessibility)). |
| `mindmap:` settings in a kanban board | `config:` `mindmap:` `padding: 50` | Ignored | No note. Mermaid's kanban renderer reads `mindmap.padding` for the margin around the board and `mindmap.useMaxWidth` for whether the picture scales; merfolk keeps a margin of 10 and fits the board to its view. Why: not decided yet; no decision records it. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the board as written; `MermaidAdaptation.TRANSCRIPT` draws a kanban board as `ADAPTIVE` does. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Columns folded into rows | four columns, in a view 360 points wide | Drawn differently | `stackColumns`, taken only when Mermaid's row of columns is too wide to read at the view's width: the columns go into rows of as many as fit, 10 apart, each column as wide as its row allows (up to twice `sectionWidth`). On a phone that is one full-width column after another. The scene reports it (`MermaidAdaptationKind.STACK_COLUMNS`; Swift `.stackColumns`). |

## Limits

Mermaid has no size limits on a kanban board. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit, the label length and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 columns and cards together | a column with 2,000 cards | Not supported | Error `MF3002`. |
