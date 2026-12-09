# Architecture diagrams: what merfolk supports

Every feature of Mermaid's architecture diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:07-08:00
- **Revised**: 2026-12-09T03:24-08:00 (review fixes: the header lists only what is not supported, and what is ignored on a line of its own; positions are said once, in the header, not in a row as well; HTML in the text in place of an icon, which Mermaid draws as HTML; an unclosed quoted text; what `MF1003` says for an id starting with `L`, `R`, `T` or `B`)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:06-08:00 (radar and architecture: merfolk draws them today, and whether it keeps them while Mermaid calls them beta is not decided yet, said plainly)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 78 sources, 59 accepted and 19 rejected)

| | |
|---|---|
| What it is | Services (cloud resources, servers, databases) joined by edges, each edge naming the side of each service it leaves from, with related services boxed in groups. |
| Starts with | `architecture-beta` |
| Mermaid 12.2.0 calls it | beta: Mermaid's grammar takes only `architecture-beta`. merfolk builds only the types Mermaid calls stable, but it drew architecture diagrams before that rule was made. It draws them today; whether it keeps drawing them while Mermaid calls them beta is not decided yet. The decision record proposes keeping them, since dropping them would break apps that draw them ([the decision on Mermaid's beta diagram types](../decisions/0013-mermaid-beta-diagram-types.md)). |
| Reads the same as Mermaid | [78 of 78](../../conformance/fixtures/mermaid-architecture/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (59 accepted, 19 rejected), and on the 59 it reads the same diagram: the same groups, services, junctions, icons, titles, parents, edges (their sides, arrows, `{group}` ends and labels), `align` hints, title and accessibility text as Mermaid's database holds, and the three settings that database keeps (`iconSize`, `padding`, `fontSize`). No other setting is compared, and no theme. This checks reading only. Drawing is checked against merfolk's own golden images and pictures beside Mermaid's (see [the index](README.md#what-reads-the-same-as-mermaid-means)); the 2026-11-22 visual audit did not cover this type. |
| Layout | merfolk places services on a grid by the sides each edge names, not with Mermaid's force-directed layout, so positions and distances differ from Mermaid's (every side an edge names is kept). Edges are drawn with right angles; Mermaid draws a straight line or one bend, slanted when the services do not line up. An edge label on an upright run is drawn level. Colours are merfolk's one look, not Mermaid's older default theme. `<br>`, Markdown and entity codes in titles and labels, and HTML in the text in place of an icon, are drawn as written. |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme); edges between services that do not line up, from the bottom of a service, with both ends on one side, and with `{group}` ends; services without `align`, and an `align` against an edge; icons from icon packs and Mermaid's `blank` and `unknown` icons (a placeholder square); HTML, `<br>`, Markdown and entity codes (drawn as written); an edge label on an upright run; a diagram with only its header (an empty placeholder); and the tighter, turned grid at a phone's width. |
| Data only | None. |
| Ignored | The force-directed layout's settings (`randomize`, `nodeSeparation`, `idealEdgeLengthMultiplier`, `edgeElasticity`, `numIter`, `seed`), `fontSize`, `useMaxWidth` and `theme` in the `architecture:` section. |
| Not supported | Registering an icon pack; settings from the web page (`mermaid.initialize`); CSS classes and a stylesheet; more than 2,000 services and junctions, 500 edges, 1,000 groups or groups nested 64 deep (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/architecture.html) · [merfolk's architecture design](../design/2026-11-22-architecture-and-packet-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#architecture-diagrams) |

The tables follow the headings of Mermaid 12.2.0's architecture diagram page, then list [every architecture setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's appearance for architecture diagrams | `architecture-beta` | Drawn differently | Mermaid 12.2.0 draws this type in its older `default` theme and `classic` look: group outlines lavender. merfolk draws it in its one look, neo-lite, with the same sizes: group outlines and edges in its own colours. The icons are Mermaid's own blue squares in both. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |

## Example

| Feature | Example | Status | Details |
|---|---|---|---|
| The example at the top of Mermaid's page | `group api(cloud)[API]`, four services `in api`, `db:L -- R:server` … | Supported | The same picture as Mermaid's: the four services in a square inside the dashed API group. The `architecture-scene/docs` fixture checks merfolk's scene of it. merfolk's golden images show icons, junctions and nested groups. |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `architecture-beta` | Supported | |
| `architecture` alone | `architecture` | Supported | Rejected, as in Mermaid. Mermaid's detector takes it but its grammar does not, so Mermaid rejects it, and so does merfolk (`MF1003`, "Expected 'architecture-beta'"). The views draw what follows anyway. |
| The header in another case | `ARCHITECTURE-BETA` | Supported | Mermaid finds no diagram type, and neither does merfolk (`MF1001`, with the hint to write `architecture-beta`); nothing is drawn. |
| Statements in any order | an edge written before the services it joins | Supported | Mermaid adds every group, then every service, then every junction, then the edges and `align` hints, whatever order they are written in, and merfolk does the same. So an edge or a service may name something written after it; only a group's parent must come before the group (next table). |
| A diagram with only its header | `architecture-beta` | Drawn differently | Mermaid draws an empty picture; merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002` ([common features](common.md#reading-a-source)). |

## Groups

| Feature | Example | Status | Details |
|---|---|---|---|
| Group with an icon and a title | `group public_api(cloud)[Public API]` | Supported | A dashed rectangle around what it holds, `padding` from it, with the icon (`padding` × 0.75 wide) at the top-left corner and the title after it. |
| Group with a title only, or neither | `group g[Title]`, `group g` | Supported | |
| Group inside a group | `group private_api(cloud)[Private API] in public_api` | Supported | The inner group is placed in its parent as one block. |
| A group whose parent is written after it | `group c[C] in p` then `group p[P]` | Supported | Mermaid rejects it, and so does merfolk (`MF1721`, "The group [c]'s parent does not exist"). The views draw the group at the top level. |
| A group inside itself, or inside a service | `group g[G] in g` | Supported | Mermaid rejects it, and so does merfolk (`MF1721`). |
| An id used twice | `group a` and `service a` | Supported | Mermaid rejects it, and so does merfolk (`MF1721`, "… is already in use by another …"). The views leave the second statement out. |
| A group's icon | `group g(database)[G]` | Supported | For Mermaid's five built-in icons. Any other icon is a plain blue square in the group's corner: see [Icons](#icons). |

## Services

| Feature | Example | Status | Details |
|---|---|---|---|
| Service with an icon and a title | `service database1(database)[My Database]` | Supported | The icon, `iconSize` square, with the title below it, wrapped at 1.5 × `iconSize`. |
| Service in a group | `service database1(database)[My Database] in private_api` | Supported | The group may be written before or after the service. |
| Service without an icon | `service s[Server]` | Supported | Mermaid's dashed outline with rounded top corners, the title below. |
| Service without a title | `service s(server)` | Supported | The icon alone. |
| A service whose parent is a service | `service b(server)[B] in a` | Supported | Mermaid rejects it, and so does merfolk (`MF1721`, "The service [b]'s parent is not a group"). The views draw the service at the top level. |

## Edges

| Feature | Example | Status | Details |
|---|---|---|---|
| An edge between two services | `db:R -- L:server` | Supported | |
| An edge naming a service that does not exist | `a:R -- L:ghost` | Supported | Mermaid rejects it, and so does merfolk (`MF1722`, "The right-hand id [ghost] does not yet exist"). The views leave the edge out. |
| An edge to a group's id | `a:R -- L:api` | Supported | Rejected, as in Mermaid. Mermaid's page says group ids cannot be used in edges: Mermaid fails with an error reading the group's parent, and merfolk rejects it too (`MF1722`, which says so). Use `{group}`, below. The views leave the edge out. |
| An edge between services that do not line up | `a:R -- L:b` where the layout puts `b` lower | Drawn differently | merfolk draws every edge with right angles, from the side named at one end to the side named at the other, routed around what is in the way; edges into one side of a service from several others meet in a shared line. Mermaid draws a straight line, or one bend, from side to side, slanted when the two do not line up. Why: deliberate, part of merfolk's grid layout ([the architecture design](../design/2026-11-22-architecture-and-packet-diagrams.md), choices 1 and 2). |
| An edge from the bottom of a service | `a:B -- T:b` | Drawn differently | merfolk starts it below the service's title; Mermaid starts it at the icon and draws it through the title. Why: deliberate, so the title stays readable ([the architecture design](../design/2026-11-22-architecture-and-packet-diagrams.md#where-merfolk-draws-differently-from-mermaid)). |
| Missing `:` or side | `a R -- L b`, `a:X -- L:b` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Edge Direction

| Feature | Example | Status | Details |
|---|---|---|---|
| Opposite sides: a straight edge | `db:R -- L:server`, `a:B -- T:b` | Supported | `server` is placed right of `db` (below `a` for `B`/`T`), and the edge is straight. |
| Sides at right angles: a 90° edge | `db:T -- L:server` | Supported | One bend, as on Mermaid's page. |
| Both ends on the same side, and an edge from a service to itself | `a:R -- R:b`, `a:R -- L:a` | Drawn differently | Mermaid accepts both, and so does merfolk. merfolk routes the edge out of each named side and around; Mermaid draws a slanted line through the services, or for an edge to itself a small triangle beside it. |

### Arrows

| Feature | Example | Status | Details |
|---|---|---|---|
| Arrow into the right-hand end | `subnet:R --> L:gateway` | Supported | Mermaid's triangle, `iconSize` / 6 long, its tip just inside the service. |
| Arrow into the left-hand end | `subnet:R <-- L:gateway` | Supported | |
| Arrows into both ends | `subnet:R <--> L:gateway` | Supported | |
| Any other line | `a:R --- L:b`, `a:R - L:b` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). A single `-` starts a label (`-[label]-`, [below](#not-in-mermaids-docs)). |

### Edges out of Groups

| Feature | Example | Status | Details |
|---|---|---|---|
| `{group}` on an end | `server{group}:B --> T:subnet{group}` | Drawn differently | The edge runs from the border of `server`'s group to the border of `subnet`'s group. merfolk always starts it on the border, in line with the service; Mermaid starts it a fixed `padding` + 4 past the service, which lands on the border only when the service is at the group's edge, and otherwise inside or outside the group. |
| `{group}` on an edge inside one group | `a{group}:R --> L:c` with `a` and `c` both `in g1` | Supported | Mermaid rejects it, and so does merfolk (`MF1722`, "… is modified to traverse the group boundary, but the edge does not pass through two groups."). The views leave the edge out. |
| `{group}` on a service that is in no group | `d{group}:R --> L:a` | Drawn differently | Mermaid accepts it, and so does merfolk. merfolk draws the edge from `d`'s side as if `{group}` were not there; Mermaid starts it `padding` + 4 away from `d`, in empty space. |

## Aligning siblings

| Feature | Example | Status | Details |
|---|---|---|---|
| `align row` | `align row src1 src2 src3` | Supported | The services share a row, in the order written. Applied before any edge places them. |
| `align column` | `align column db1 db2 db3` | Supported | The services share a column, in the order written. |
| A junction in an `align` | `align row a j` | Supported | |
| Services with the same edges, without `align` | three `dbN:R --> L:mcp` | Drawn differently | Mermaid's layout can draw them on top of one another (its page says so); merfolk stacks services that leave from the same side across that side, so they never overlap, `align` or not. |
| An `align` whose order goes against an edge | `a:L --> R:b` then `align row a b` | Drawn differently | Mermaid's page warns that its layout then fails; Mermaid 12.2.0 drew `a:L --> R:b`, `b:L --> R:c`, `align row a b c` with the edges running straight through the services and an arrowhead off in space. merfolk keeps the row in the order written and routes each edge around to the sides it names. |
| `align` with one member | `align row a` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): at least two are needed. |
| `align` naming a group, or something not declared | `align row a g`, `align row a x` | Supported | Mermaid rejects it, and so does merfolk (`MF1723`, "… which is not a service or junction"). The views leave the hint out. |
| `align` naming a member twice | `align row a a` | Supported | Mermaid rejects it, and so does merfolk (`MF1723`, "… more than once"). |
| A direction other than `row` or `column` | `align diagonal a b` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Grid layouts (combining `row` and `column`)

| Feature | Example | Status | Details |
|---|---|---|---|
| `align row` and `align column` together | three `align row` lines and three `align column` lines over nine services | Supported | The services form the grid the hints describe, columns aligned across rows and groups. The gap between aligned services is 1.5 × `iconSize`, Mermaid's default; merfolk ignores `idealEdgeLengthMultiplier` ([Settings](#settings)). |

## Junctions

| Feature | Example | Status | Details |
|---|---|---|---|
| A junction | `junction junctionCenter` then `left_disk:R -- L:junctionCenter` | Supported | Nothing is drawn for it but the edges meeting at its centre, as in Mermaid. Mermaid's junction example draws the same picture in both. |
| A junction in a group | `junction j in g` | Supported | |
| A junction with an icon or title | `junction j[J]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Configuration

Mermaid's page has two headings here, `randomize` and "Layout tuning". Each key is in [Settings](#settings).

| Feature | Example | Status | Details |
|---|---|---|---|
| `randomize` | `randomize: true` | Ignored | Info `MF2008`. It changes where Mermaid's force-directed layout starts; merfolk's grid layout has no random start. Why: deliberate ([architecture layout](../differences-from-mermaid.md#architecture-a-grid-not-a-force-layout)). |
| Layout tuning: `nodeSeparation`, `idealEdgeLengthMultiplier`, `edgeElasticity`, `numIter`, `seed` | `idealEdgeLengthMultiplier: 3` | Ignored | Info `MF2008` for each. They tune Mermaid's force-directed solver (fcose), which merfolk does not run. merfolk's gaps are 1.5 × `iconSize` (Mermaid's default edge length), widened for an edge label. Why: deliberate, as above. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ architecture: { randomize: true } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Icons

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's built-in icons: `cloud`, `database`, `disk`, `internet`, `server` | `service db(database)[DB]` | Supported | Drawn from Mermaid's own icon data, white on Mermaid's blue square, scaled to `iconSize`. On services and on groups. |
| Icons from an icon pack | `service db(logos:aws-aurora)[Database]` | Drawn differently | Read as Mermaid reads it, and drawn as a placeholder: merfolk has no icon packs and never fetches one, so a service gets the blue square with the icon's name after its pack prefix (`aws-aurora`); a group gets a plain blue square. Mermaid draws the pack's icon when the page has registered the pack, else a question mark. `Merfolk.validate` (and `merfolk check`) warns with `MF2009`; the views draw without a word. Why: not decided yet ([architecture icons](../differences-from-mermaid.md#architecture-icons)). |
| Registering an icon pack | `mermaid.registerIconPacks([…])` | Not supported | merfolk has no call for it. Why: not decided yet, as above. |
| Mermaid's `blank` and `unknown` icons, and a name with no pack | `service a(blank)[A]`, `service b(unknown)[B]`, `service c(foo)[C]` | Drawn differently | Drawn as a placeholder: the blue square with the name in it (`blank`, `unknown`, `foo`), with `MF2009` from `Merfolk.validate`. Mermaid draws `blank` as an empty blue square and the other two as its question mark. Why: not decided yet, as above. |

## Settings

Every key of the `architecture:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `architecture:` …) or a directive (`%%{init: {"architecture": {…}}}%%`). A number outside the range merfolk takes is not moved to the nearer end, as in most types: the default is kept, with info `MF2008` ("merfolk does not use it"), and so is a value of the wrong kind, such as the text `'60'`. Mermaid uses any number, so there merfolk's parsed diagram differs from Mermaid's database; no harvested source has such a value.

| Feature | Example | Status | Details |
|---|---|---|---|
| `iconSize` | `iconSize: 60` | Supported | The icon's size, from 16 to 400. Also sets the arrows (`iconSize` / 6), the title's wrapping width and the gaps (1.5 × `iconSize`). |
| `padding` | `padding: 20` | Supported | Around what a group holds (plus 2.5, as measured from Mermaid's pictures) and around the diagram, from 0 to 400; a group's icon is 0.75 × `padding`. |
| `fontSize` | `fontSize: 20` | Ignored | No note (from 4 to 100; outside, info `MF2008`). Read, and compared by the corpus, but it changes nothing: all text is at the app's size (`MermaidStyle.fontSize`). In Mermaid it does not set the text size either; it only moves a group's title down by half its value when the group has an icon. Why: deliberate, the app sets fonts ([fonts](../differences-from-mermaid.md#fonts)). |
| `randomize` | `randomize: true` | Ignored | Info `MF2008`. See [Configuration](#configuration). |
| `nodeSeparation` | `nodeSeparation: 100` | Ignored | Info `MF2008`. |
| `idealEdgeLengthMultiplier` | `idealEdgeLengthMultiplier: 3` | Ignored | Info `MF2008`. In Mermaid it also sets the gap between `align`ed services; merfolk's is 1.5 × `iconSize`. |
| `edgeElasticity` | `edgeElasticity: 0.2` | Ignored | Info `MF2008`. |
| `numIter` | `numIter: 5000` | Ignored | Info `MF2008`. |
| `seed` | `seed: 2` | Ignored | Info `MF2008`. merfolk's layout is the same on every render without one. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Supported | Info `MF2008`. Mermaid's architecture renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's architecture renderer has one layout too, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes, and theme variables its renderer reads, that its architecture page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| Edge labels | `a:R -[requests]-> L:b` | Supported | On a level run the label is drawn just below the line, as in Mermaid, wrapped at 1.5 × `iconSize` (Mermaid wraps at the run's length); the gap is widened to fit it. |
| An edge label on an upright run or a bend | `b:B -[reads]-> T:c`, `a:B -[x]-> L:c` | Drawn differently | merfolk draws it level, on a patch of the background over an upright line, and below a bend's level run. Mermaid turns it −90° on an upright run and ±45° at a bend. Why: deliberate, so it reads without turning the phone ([the architecture design](../design/2026-11-22-architecture-and-packet-diagrams.md#where-merfolk-draws-differently-from-mermaid)). |
| Text in place of an icon | `service a "Some text"[Title]` | Supported | Drawn white on the blue square, wrapped and cut to the lines that fit, as Mermaid clamps it. Tags in it are not: see the next row. |
| HTML in the text in place of an icon | `service a "<b>bold</b> x<br>y"[T]` | Drawn differently | Mermaid draws this text as HTML: **bold** in bold, and a new line at `<br>`. merfolk draws it as written, tags and all. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| A quoted text the source ends inside | `service a "abc` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`, `A quoted text is not closed with '"'`); the views draw nothing, not even in lenient mode. A quote inside a title's brackets with no partner, `["abc]`, is not this: both read the title `"abc`. |
| Quoted titles and labels | `["A [b] \"q\""]`, `['it\'s']` | Supported | The quotes are taken off and `\"`, `\'` become quotes, as in Mermaid. Brackets are allowed inside quotes. |
| `title` | `title My system` | Supported | Not drawn, as Mermaid does not draw it; it is the diagram's accessibility label when there is no `accTitle`. |
| A frontmatter title | `---` `title: My system` `---` | Supported | Not drawn, as in Mermaid; used as the accessibility label when there is no `accTitle` or `title`. |
| `title` run into a word | `titles` | Supported | Mermaid reads `title` then `s`, and rejects it; so does merfolk (`MF1003`). |
| `accTitle` and `accDescr` | `accTitle: Checkout` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). |
| A description over several lines | `accDescr {` … `}` | Supported | Without its `}`, Mermaid rejects it, and so does merfolk (`MF1004` at the `{`). |
| `%%` comments | `%% a comment`, `service a(server)[A] %% note` | Supported | On their own line or after a statement. |
| `#` comments | `# a comment` | Supported | Rejected, as in Mermaid. Not a comment in this type: Mermaid rejects it, and so does merfolk (`MF1004`). |
| `;` between statements | `a:R -- L:b; b:B -- T:a` | Supported | Rejected, as in Mermaid. Not a separator in this type: Mermaid rejects it, and so does merfolk (`MF1004`). One statement to a line. |
| Ids: letters, digits, `_` and `-` | `service my-svc_1(server)`, `service 2b(server)` | Supported | An id may not end with `-`. |
| An id starting with `L`, `R`, `T` or `B` | `service Router(server)[R]` | Supported | Rejected, as in Mermaid. Mermaid reads the letter as a side, and rejects the source; so does merfolk (`MF1003`). After `service`, `group` or `junction` the message is only "Expected an id after 'service', found 'R'"; where such an id starts a line, as in the edge `Router:R -- L:a`, it adds "(an id may not start with L, R, T or B, which Mermaid reads as a side)". Use a lower-case id, such as `router`. |
| A keyword as an id | `service in(server)`, `service row(server)` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A letter outside ASCII in an id | `service café(server)` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). Any letter is fine in a title. |
| An icon name with spaces | `service a( server )` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). An icon name is letters, digits, `_`, `-` and `:`. |
| `<br>` in a title or label | `service a(server)[One<br>two]` | Drawn differently | merfolk draws `One<br>two` as written, in service titles, group titles, edge labels and the text in place of an icon. Mermaid breaks the line. Why: not yet; no decision records it. Long titles wrap by themselves in both. |
| Markdown in a title or label | `service a(server)[**fast** _cache_]` | Drawn differently | merfolk draws it as written, stars and underscores included. Mermaid draws **fast** in bold and *cache* in italic: its architecture labels are read as Markdown. A title written as a Markdown string, ``["`**x**`"]``, Mermaid draws empty; merfolk draws it as written, backticks included. Why: not yet; no decision records it. |
| HTML other than `<br>` in a title or label | `service a(server)[<b>bold</b>]` | Supported | In service titles, group titles and edge labels: drawn as written, tags and all, as Mermaid's architecture renderer draws it (Mermaid puts a space after `<b>` and before `</b>`). The text in place of an icon is different: Mermaid draws it as HTML ([above](#not-in-mermaids-docs)). |
| Entity codes | `service a(server)[I #9829; you]` | Drawn differently | merfolk draws `I #9829; you`; Mermaid draws `I &#9829; you`. Neither draws ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |
| Edge and arrow colours | `themeVariables:` `archEdgeColor: '#ff0000'`, `archEdgeArrowColor: '#0000ff'` | Supported | |
| Edge width | `themeVariables:` `archEdgeWidth: '5'` | Supported | A number, `px` allowed, up to 100; anything else keeps the default, 3, with no note. |
| Group outline colour and width | `themeVariables:` `archGroupBorderColor: '#008000'`, `archGroupBorderWidth: 4px` | Supported | The width as `archEdgeWidth`, default 2. The dashed outline of a service without an icon takes the same colour and width. |
| Text colour | `themeVariables:` `textColor: '#333333'` | Supported | Titles and labels. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| CSS classes and a stylesheet | `.edge { stroke: red; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with the theme variables above. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view wide enough, draws the diagram as written. `MermaidAdaptation.TRANSCRIPT` draws an architecture diagram as `ADAPTIVE` does: there is no list form. The scene reports the steps it took (`compactSpacing`, `turnGrid`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Tighter spacing | a wide diagram, in a narrow view | Drawn differently | `compactSpacing`, taken when the diagram is too wide to read: gaps of 24, groups padded 12 at most, titles wrapped at the icon's width (at least 64), the diagram padded 8, a group's icon 20 at most. |
| The grid turned | a long row of services, in a narrow view | Drawn differently | `turnGrid`, taken when the diagram is still too wide after `compactSpacing` and the grid has more columns than rows: the grid is turned across its diagonal, every side with it, so a row runs down. Once turned it stays turned while it still fits nearly as well, and while the source streams in. |

## Limits

Mermaid has no size limits on an architecture diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 services and junctions | 2,001 `service` lines | Not supported | Error `MF3002`. |
| More than 500 edges | 501 edge lines | Not supported | Error `MF3003`. |
| Groups nested more than 64 deep | 65 groups, each `in` the one before | Not supported | Error `MF3007`. |
| More than 1,000 groups | 1,001 `group` lines | Not supported | Error `MF3008`. |
