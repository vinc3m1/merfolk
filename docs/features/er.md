# Entity relationship diagrams: what merfolk supports

Every feature of Mermaid's entity relationship (ER) diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:36-08:00
- **Revised**: 2026-12-09T03:13-08:00 (review fixes: dark mode's entity fills and a subgraph's own direction are drawn differently; `themeCSS` is ignored; every theme variable by what it does; the keywords a label cannot be; names in quotes with `%` or `\`; labels cut at 2,000 characters and the layout's share of the work budget)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 672 sources, 636 accepted and 36 rejected)
- **Revised**: 2026-12-09T04:25-08:00 (subgraphs nested more than 64 deep by listing each other: error `MF3007`, which was an internal error)
- **Revised**: 2026-12-09T04:44-08:00 (a ring of more than about 30 subgraphs that list each other gets `MF3007` too, though Mermaid accepts it)

| | |
|---|---|
| What it is | Entities (the things a system keeps data about), their attributes, and the relationships between them, with crow's foot ends that say how many of each side there can be. |
| Starts with | `erDiagram` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [672 of 672](../../conformance/fixtures/mermaid-er/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (636 accepted, 36 rejected), and on the 636 it reads the same diagram: the same direction, entities (names, aliases, attributes with their types, names, keys and comments, classes and styles), relationships (both ends, label, both cardinalities, identifying or not), subgraphs (ids, titles, directions, members, classes and styles), class definitions and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's ER database holds none, so a source's `er:` settings or theme are not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images and a one-off side-by-side audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | merfolk lays the diagram out itself, with its port of Pele's layered layout, not ELK (Mermaid's default for ER) or dagre, so entities sit in other places and relationship lines bend differently; subgraph titles start at the left of the top edge, moved clear of the lines, where Mermaid centres them ([visual audit](../research/2026-11-22-visual-audit.md), row 18). Entity boxes, attribute tables, crow's foot ends and colours are measured and drawn as Mermaid's ER renderer draws them, except that in dark mode entities are filled with another colour ([below](#default-theme-look-and-layout)); text is in the app's font. A subgraph's own `direction` is dropped when a relationship crosses its edge, where Mermaid's default layout keeps it ([below](#direction-in-subgraphs)). A crow's foot on a very short line is drawn whole, where Mermaid squashes it. At a phone's width the diagram is not laid out again: it is scaled, then pans ([below](#at-a-phones-width)). |
| Drawn differently | Dark mode; positions (merfolk's layered layout, not ELK) and a subgraph's own direction; a long name on an entity without attributes; `nodeSpacing` and `rankSpacing`; the frontmatter title (not drawn); an entity named as a subgraph's id before the subgraph; HTML other than `<br>`, entity codes and math (drawn as written); a text longer than 2,000 characters (cut); a diagram wider than the view; and the layout's tidying in a dense diagram. |
| Data only | None. |
| Ignored | The previous appearance (`theme`, `look`), a font size in a unit other than `px`, `font-style` and other CSS properties, `layout: dagre` or `layout: elk`, `useMaxWidth`, `titleTopMargin`, `theme`, `look` and `layout` in the `er:` section, a key the section does not have, CSS classes and a stylesheet, and the attribute rows' colours. |
| Not supported | Settings from the web page (`mermaid.initialize`); the diagram as a list; more than 2,000 entities, 500 relationships, 10,000 attributes or 1,000 subgraphs, or subgraphs nested 64 deep, or a ring of more than about 30 that list each other (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/entityRelationshipDiagram.html) · [merfolk's ER design](../design/2026-11-22-er-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#entity-relationship-diagrams) |

The tables follow the headings of Mermaid 12.2.0's entity relationship diagram page, then list [every ER setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement (skipping to the end of the attribute block it is in, else to the end of its line).

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `erDiagram` | Supported | merfolk's one look, neo-lite, is this appearance: each entity takes its fill and outline from the `redux-color` palette by its position (the thirteenth entity takes the first one's colours), with the `neo` look's strokes and shadows; subgraphs are filled with `clusterBkg` and outlined in `nodeBorder`; relationship labels sit on `erEdgeLabelBackground` (white in light mode). Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |
| The same appearance in dark mode (`redux-dark-color`) | `erDiagram`, with the device in dark mode | Drawn differently | Entities are filled with `clusterBkg`, where Mermaid's dark theme, which has no palette of entity fills, falls back to `mainBkg`: a small difference in shade. Why: not yet; the [ER design](../design/2026-11-22-er-diagrams.md), choice 7, records the difference. |
| Mermaid's default layout, ELK | `erDiagram` | Drawn differently | merfolk lays every ER diagram out with its own layered layout (a port of Pele's), so positions and the bends of the lines differ from Mermaid's. ELK is not shipped: its licence and size keep it out. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark, with one layout ([why](../differences-from-mermaid.md#one-look)). |

## Entities and Relationships

| Feature | Example | Status | Details |
|---|---|---|---|
| A relationship between two entities | `CUSTOMER \|\|--o{ ORDER : places` | Supported | Both entities are drawn as boxes, joined by a line with a crow's foot end at each box and the label on a white box over the line. |
| An entity on its own | `CUSTOMER` | Supported | A box with its name, at least `minEntityWidth` (100) wide. |
| A long name on an entity without attributes | `"A very long entity name that goes on and on"` | Drawn differently | The name wraps at 120 between words, as in Mermaid. Once it wraps, Mermaid's box is the full 120 wide plus its padding; merfolk's is its widest line plus the padding, as merfolk sizes a wrapped flowchart label ([visual audit](../research/2026-11-22-visual-audit.md), row 27). A name over attributes never wraps, in either. |
| A name in quotes, with spaces | `"name with space" \|\|--\|\| B : x` | Supported | The quotes are not drawn. |
| A name in quotes with `%` or `\` | `"50% off" \|\|--\|\| B : x` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected an entity, a relationship or a statement"): Mermaid's grammar takes a quoted name only without `%`, `\` or a line break; other quoted text can only be a label. As a label it is fine: `A \|\|--\|\| B : "50% off"`. |
| Names with dashes, dots or digits | `LINE-ITEM`, `Person.CUSTOMER`, `2.5 \|\|--o{ 300 : y` | Supported | |
| A label of one word | `A \|\|--o{ B : places` | Supported | |
| A label in quotes | `A \|\|--o{ B : "appears in"` | Supported | |
| A label of several words, not in quotes | `A \|\|--o{ B : places an order` | Supported | As in Mermaid, only `places` is the label; `an` and `order` become two more entities. Put a label of several words in quotes. |
| A label that is a keyword | `A \|\|--o{ B : one`, `A \|\|--o{ B : end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a relationship label after ':'"): a cardinality on its own (`one`, `many`, `1`, `1+`, `0+`, `many(0)`, `only one`, `zero or more` and the others), `to`, `optionally to`, and `end`, `class`, `classDef`, `style`, `subgraph` and `erDiagram`, in any case, cannot be a label. `only`, `zero`, `more` and `optionally` alone can. In quotes every one is fine: `"one"`, `"end"`. |
| An empty label | `A \|\|--o{ B : ""` | Supported | The line is drawn with no label box. |
| A relationship without a label | `A \|\|--o{ B` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected ':' and a label after the relationship"). Every part is needed once a relationship is written. |
| Several relationships between the same two entities | `A \|\|--o{ B : first` and `A \|\|--\|\| B : second` | Supported | Each drawn as its own line. |
| A relationship of an entity with itself | `A \|\|--o{ A : parent` | Supported | A loop out of the entity's right side (its bottom when the diagram runs left to right), several stacked along the side, as Pele draws them. |

### Unicode text

| Feature | Example | Status | Details |
|---|---|---|---|
| Unicode in names, labels and attributes | `"This ❤ Unicode"`, `Ünïcode \|\|--\|\| B : x` | Supported | |

### Markdown formatting

| Feature | Example | Status | Details |
|---|---|---|---|
| Bold and italic | `"This **is** _Markdown_"` | Supported | Mermaid reads every ER text as Markdown, without the backticks other types need, and so does merfolk: entity names, aliases, attribute cells, relationship labels and subgraph titles. `**strong**` and `__strong__` are bold, `*em*` and `_em_` italic; other Markdown is shown as its text, as Mermaid shows it ([Markdown labels](common.md#labels-and-text)). |

## Relationship Syntax

Each end of a relationship is a cardinality: how many of the entity at that end there can be. Each is drawn with Mermaid's crow's foot marker for it, as wide as the line, at the end the source puts it.

| Feature | Example | Status | Details |
|---|---|---|---|
| Zero or one | `A \|o--o\| B : x` | Supported | A circle and a bar. |
| Exactly one | `A \|\|--\|\| B : x` | Supported | Two bars. |
| Zero or more | `A }o--o{ B : x` | Supported | A circle and a crow's foot. |
| One or more | `A }\|--\|{ B : x` | Supported | A bar and a crow's foot. |
| Different cardinalities at the two ends | `A }\|--o\| B : x`, `A o{--\|\| B : x` | Supported | Any marker on either side, written facing either way. |
| Zero or one, in words | `A one or zero to zero or one B : x` | Supported | `one or zero` and `zero or one`. |
| One or more, in words | `A one or more to 1+ B : x` | Supported | `one or more`, `one or many`, `many(1)` and `1+`. |
| Zero or more, in words | `A zero or more to many(0) B : x` | Supported | `zero or more`, `zero or many`, `many(0)` and `0+`. |
| Exactly one, in words | `A only one to 1 B : x` | Supported | `only one` and `1`. |

## Identification

| Feature | Example | Status | Details |
|---|---|---|---|
| Identifying: a solid line | `CAR \|\|--o{ NAMED-DRIVER : allows` | Supported | |
| Non-identifying: a dashed line | `PERSON }o..o{ NAMED-DRIVER : is` | Supported | Dashed 2 on, 2 off, as Mermaid's `neo` look draws it. |
| `to` for identifying | `CAR 1 to zero or more NAMED-DRIVER : allows` | Supported | |
| `optionally to` for non-identifying | `PERSON many(0) optionally to 0+ NAMED-DRIVER : is` | Supported | |

## Attributes

| Feature | Example | Status | Details |
|---|---|---|---|
| An attribute block of `type name` pairs | `CAR {` `string registrationNumber` `int age` `}` | Supported | Drawn as Mermaid's `erBox` draws it: the name as a header, then one row per attribute, with a column for the types and one for the names, each as wide as its widest cell, and lines between the rows and the columns. |
| Types with digits, hyphens, underscores, parentheses and brackets | `string(99) firstName`, `string[] parts`, `my-type_1 x` | Supported | |
| A type that starts with a digit | `9string x` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A name that starts with `*` | `string *id` | Supported | Mermaid's page offers it to mark a primary key; the `*` is drawn as written. |
| An attribute with no name | `CAR {` `reg` `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected an attribute name after the type"). |
| An empty block | `CAR { }` | Supported | Drawn as an entity without attributes. |
| A second block for the same entity | `CAR { string a }`, later `CAR { string b }` | Supported | The rows of both, in order. |
| A block not closed | `CAR {` `string a` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |

### Optional attribute types

| Feature | Example | Status | Details |
|---|---|---|---|
| A type ending in `?` | `string? middleName` | Supported | Drawn as written, `?` included. |

## Entity Name Aliases

| Feature | Example | Status | Details |
|---|---|---|---|
| An alias in brackets | `p[Person] {` … `}` | Supported | `p` in the source, "Person" drawn. |
| An alias in quotes, with spaces | `a["Customer Account"]` | Supported | |
| An alias without an attribute block | `p[Person]` | Supported | |
| A second alias for the same entity | `p[Person]` then `p[Other]` | Supported | The later alias is ignored, as in Mermaid: "Person" is drawn. |
| An alias written inside a relationship | `p[Person] \|\|--o\| a : has` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Give the alias on a line of its own, then use the name. |

### Attribute Keys and Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| Keys `PK`, `FK` and `UK` | `string registrationNumber PK` | Supported | Drawn in a keys column, added when some row has a key. |
| Several keys | `string carRegistrationNumber PK, FK` | Supported | Drawn joined with `,`. |
| Keys in lower case | `string id pk` | Supported | Read as a key and drawn as written, as in Mermaid. |
| A comment | `string driversLicense PK "The license #"` | Supported | Drawn in a comment column, added when some row has a comment, on one line. |
| A `"` inside a comment | `string reg "a "b" c"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Direction

| Feature | Example | Status | Details |
|---|---|---|---|
| Top to bottom | `direction TB` | Supported | The default. |
| Bottom to top | `direction BT` | Supported | |
| Left to right | `direction LR` | Supported | |
| Right to left | `direction RL` | Supported | |
| In lower case | `direction lr` | Supported | |

## Subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| A subgraph | `subgraph title1` … `end` | Supported | A box around its entities, filled with `clusterBkg`, outlined in `nodeBorder`, its title along the top. |
| A quoted id with spaces | `subgraph "Customer Domain"` … `end` | Supported | The id is also the title. |
| An id and a title | `subgraph id1 [title 1]` … `end` | Supported | `title 1` drawn; relationships name it `id1`. |
| Nested subgraphs | a `subgraph` inside a `subgraph` | Supported | |
| An empty subgraph | `subgraph S` then `end` | Supported | |
| Relationships inside a subgraph | `subgraph title2` `CAR \|\|--o{ NAMED-DRIVER : allows` `end` | Supported | Both entities belong to the subgraph. |
| A subgraph not closed | `subgraph S` with no `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views draw its statements without the subgraph. |
| An `end` that closes nothing | `A` then `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'end' closes no subgraph"). |

### Relationships involving subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| A relationship to or from a subgraph | `title1 \|\|--\|\| title2 : links` | Supported | The line ends on the subgraph's box. |
| A subgraph id in quotes | `"Customer Domain" \|\|--o{ ORDER : contains` | Supported | |

### Direction in subgraphs

| Feature | Example | Status | Details |
|---|---|---|---|
| A subgraph's own direction | `subgraph B1` `direction RL` … `end` | Drawn differently | When no relationship crosses the subgraph's edge, its entities are laid out in that direction. When one does (`B \|\|--\|\| C : y` with `B` inside and `C` outside), merfolk drops the subgraph's direction and lays it out in the diagram's, as Mermaid does with `layout: dagre`. Mermaid's default layout for ER diagrams, ELK, keeps the subgraph's own direction whatever crosses its edge. Why: deliberate, merfolk has one layout, not ELK ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |

## Styling a node

| Feature | Example | Status | Details |
|---|---|---|---|
| `style` with fill, outline, outline width and text colour | `style id1 fill:#f9f,stroke:#333,stroke-width:4px,color:#fff` | Supported | An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| Dashed outline | `style id2 stroke-dasharray:5` | Supported | |
| Spaces inside a value | `stroke-dasharray: 5 5` | Supported | Mermaid's style reader drops the spaces, so this is `stroke-dasharray:55`, and merfolk reads it the same way: long dashes, not the short ones Mermaid's page means. A `,` starts a new declaration, so there is no way to write two dash lengths. |
| Font weight and size | `style A font-weight:bold,font-size:20px` | Supported | For the name and every attribute cell. |
| A font size in a unit other than `px` | `classDef c font-size:12pt` | Ignored | Warning `MF4002`; the other declarations apply. Mermaid applies it as CSS. Why: not decided yet; merfolk draws sizes in points from `px` only, up to 200, and no decision records it. |
| `font-style` | `style A font-style:italic` | Ignored | No note. Mermaid draws the entity's text in italics; merfolk's ER diagrams do not read it. Why: not yet; no decision records it. |
| Other CSS properties | `style A opacity:1,font-family:serif` | Ignored | No note, as for flowcharts ([style properties](../differences-from-mermaid.md#smaller-differences)). Mermaid applies them as CSS. |
| `rgb()` and other colour functions | `style A fill:rgb(1,2,3)` | Supported | Mermaid rejects it (its ER style reader has no rule for `(`), and so does merfolk (`MF1004`). Use `#hex` or a colour name. |
| A decimal number | `style A opacity:0.5` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A list of entities | `style nodeId1,nodeId2 fill:#f9f` | Supported | |
| A style for a subgraph | `style S stroke:#00f` | Supported | Its fill, outline and title colour. |
| `style` before the entity is named | `style A fill:#f00`, then `A` | Supported | No effect, in Mermaid and in merfolk: write the style after the entity's first mention. |
| White space at the end of a `style` or `classDef` line | `style A fill:#f00␠` then a new line | Supported | As in Mermaid, the line break is taken with the white space, and the next line joins the styles (`fill:#f00` and a next line `B` make the one declaration `fill:#f00B`). When the joined line makes Mermaid reject the source, merfolk says why, over the white space (`MF1004` or `MF1003`, "White space at the end of a 'style' line joins the next line to it"). |
| A value merfolk cannot use | `style A stroke-width:abc` | Supported | Warning `MF4002`; the declaration is ignored, as the browser ignores it in Mermaid. |

### Classes

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` and `class` | `classDef someclass fill:#f9f` and `class A someclass` | Supported | |
| Several classes defined at once | `classDef firstClassName,secondClassName font-weight:bold` | Supported | |
| A class for several entities, or several classes | `class nodeId1,nodeId2 className1,className2` | Supported | |
| `:::` on an entity | `HOUSE:::someclass` | Supported | Also with an attribute block (`CAR:::someclass {` … `}`) and after an alias (`p[Person]:::foo`). |
| `:::` in a relationship | `PERSON:::foo \|\|--\|\| CAR : owns`, `PERSON o{--\|\| HOUSE:::bar : has` | Supported | On either end, or both. |
| Several classes with `:::` | `nodeId:::className1,className2` | Supported | |
| A class with text colour | `classDef t color:#f00` | Supported | |
| A class that is never defined | `A:::nope` | Supported | No effect, as in Mermaid. |
| `class` before the entity is named | `class A foo`, then `A` | Supported | No effect, in Mermaid and in merfolk. A `classDef` may come before or after the `class` that uses it. |
| A `;` at the end of a `classDef` | `classDef default fill:#f9f;` | Supported | |

## Default class

| Feature | Example | Status | Details |
|---|---|---|---|
| The `default` class | `classDef default fill:#f9f,stroke-width:4px` | Supported | Applied to every entity; its own classes and `style` statements win over it, as Mermaid's note says. |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| `layout: dagre` or `layout: elk` | `config:` `layout: dagre` | Ignored | Info `MF2008` ("merfolk lays out every flowchart itself"; the same layout draws ER diagrams). Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ layout: 'dagre', er: { theme: 'default' } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive ([settings](#settings)); the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Settings

Every key of the `er:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `er:` …) or a directive (`%%{init: {"er": {…}}}%%`; a directive's top-level `config` stands for `er` here, as in Mermaid). A number outside the range merfolk takes is moved to the nearer end, with warning `MF2008`; a value of the wrong kind is ignored with info `MF2008`. Mermaid 12.2.0's ER renderer reads the paddings, the minimum width, the spacing, `titleTopMargin` and `useMaxWidth`, and `theme` and `look` choose its appearance for ER diagrams alone; `layoutDirection`, `minEntityHeight`, `stroke`, `fill`, `fontSize` and `useWidth` were read only by its older renderer, which 12.2.0 no longer uses.

| Feature | Example | Status | Details |
|---|---|---|---|
| `diagramPadding` | `diagramPadding: 30` | Supported | The padding beside the text in an entity's box (default 20): in a box with attributes, each column is its widest cell plus 1.25 times it, as Mermaid's `erBox` draws it. 0 to 1,000. Text that is a number (`"30"`) and `true` or `false` are read as JavaScript's `Number()` reads them, as Mermaid's arithmetic does. |
| `entityPadding` | `entityPadding: 20` | Supported | The padding above and below the text (default 15): the header and each row are their text plus 1.25 times it. 0 to 1,000. Read as `diagramPadding`. |
| `minEntityWidth` | `minEntityWidth: 150` | Supported | The least width of a box without attributes (default 100); Mermaid does not apply it to a box with attributes, nor does merfolk. 0 to 10,000. Read as `diagramPadding`. |
| `nodeSpacing` | `nodeSpacing: 100` | Drawn differently | The space between entities in a rank, 0 to 2,000 (0 is unset, as in Mermaid). merfolk always uses it; Mermaid 12.2.0 uses it only with `layout: dagre`, and its default layout, ELK, ignores it. merfolk's default is 48 (Pele's), not Mermaid's 140. Why: deliberate, merfolk has one layout ([ER settings](../differences-from-mermaid.md#entity-relationship-and-user-journey-settings)). |
| `rankSpacing` | `rankSpacing: 100` | Drawn differently | The space between ranks (default 80), as `nodeSpacing`. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `titleTopMargin` | `titleTopMargin: 30` | Ignored | Info `MF2008`. merfolk does not draw an ER diagram's title ([below](#not-in-mermaids-docs)). |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: dagre` | Ignored | Info `MF2008`. In Mermaid it chooses the layout for this type alone, as the global `layout` does for every type. |
| `layoutDirection` | `layoutDirection: LR` | Supported | Info `MF2008` ("Mermaid 12.2.0 does not use it either"). Use the `direction` statement. |
| `minEntityHeight` | `minEntityHeight: 100` | Supported | Info `MF2008`; Mermaid 12.2.0 does not use it either. |
| `stroke` | `stroke: red` | Supported | Info `MF2008`; Mermaid 12.2.0 does not use it either. Recolour with `style`, `classDef` or `themeVariables`. |
| `fill` | `fill: blue` | Supported | Info `MF2008`; Mermaid 12.2.0 does not use it either. |
| `fontSize` | `fontSize: 20` | Supported | Info `MF2008`; Mermaid 12.2.0 does not use it either. The app sets the size (`MermaidStyle.fontSize`). |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`; Mermaid 12.2.0 does not use it either. |
| A key the section does not have | `foo: 1` | Ignored | Info `MF2008` ("Mermaid does not know it"), as Mermaid's own check drops it. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its ER page does not describe, and how its other parts reach ER diagrams.

| Feature | Example | Status | Details |
|---|---|---|---|
| `u`, Mermaid's parent cardinality | `A u--\|\| B : x` | Supported | Read as Mermaid reads it. No marker is drawn at that end, as in Mermaid 12.2.0 (only its old renderer drew one). `u` followed by a space is an entity name: `u \|\|--\|\| B : x`. |
| `many` and `one` alone | `A many to one B : x` | Supported | Zero or more, and exactly one. |
| `.-` and `-.` for non-identifying | `A \|\|.-\|\| B : x` | Supported | Dashed, as `..`. |
| Keywords in any case | `A ONLY ONE TO ZERO OR MORE B : x`, `STYLE`, `CLASSDEF`, `SUBGRAPH` … `END` | Supported | Every keyword after the header, as in Mermaid's grammar. The header itself must be written `erDiagram`: Mermaid rejects `ERDIAGRAM` and `erdiagram`, and so does merfolk (`MF1001`). |
| A keyword as an entity name | `one`, `A \|\|--\|\| end : x` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'one' is a keyword and cannot be an entity name"). In quotes it is a name: `"one" \|\|--\|\| "end" : x`. |
| Statements without a line break | `A B C`, `erDiagram A \|\|--\|\| B : x` | Supported | Three entities in the first; a statement on the header line in the second. |
| `;` between statements | `A \|\|--o{ B : x; C` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`): in an ER diagram `;` only ends a `classDef` or `style` line. |
| `title` | `title Orders` | Supported | Not a title: Mermaid's grammar has a `title` rule but no word for it, so this is two entities, `title` and `Orders`, in Mermaid and in merfolk. `title: Orders` is rejected by both (`MF1003`). |
| A frontmatter title | `---` `title: Order example` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle`. Mermaid draws it above the diagram. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `accTitle` and `accDescr` | `accTitle: Orders`, `accDescr: How orders work` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Each entity is read with its attributes ("CUSTOMER: string id (PK), string name"), each relationship with both ends, both cardinalities in words and its label. |
| A description over several lines | `accDescr {` … `}` | Supported | Not closed, Mermaid rejects it, and so does merfolk (`MF1005`). |
| `%%` comments | `%% a comment` | Supported | On a line of their own. |
| `%%` after a statement | `A \|\|--o{ B : x %% note` | Supported | Mermaid rejects it (it removes only whole comment lines), and so does merfolk (`MF1004`). |
| `#` comments | `# a comment` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `direction` with another word | `direction TD` | Supported | Not a direction: `direction` and `TD` are two entities, in Mermaid and in merfolk. Use `TB`. |
| `direction` inside other text | `A \|\|--o{ B : "direction LR"` | Supported | Mermaid takes any line holding `direction` and `TB`, `BT`, `RL` or `LR` as a direction statement, so this line sets the direction and adds nothing else. merfolk reads it the same way. |
| Generic types | `List~int~ ids` | Supported | Drawn `List<int>`, as Mermaid draws it, in attribute cells and in the name of an entity with attributes. |
| Attribute names in backticks | `` string `first name` `` | Supported | A name with spaces; the backticks are not drawn. |
| An entity named as a subgraph's id, before the subgraph | `X \|\|--\|\| S : before`, then `subgraph S` … `end` | Drawn differently | Mermaid drops the entity `S` and draws the relationship to nothing; merfolk draws it to the subgraph's box, as Pele does ([ER design](../design/2026-11-22-er-diagrams.md), choice 11). |
| A subgraph id used twice | `subgraph S` … `end`, then `subgraph S [Second]` … `end` | Supported | Drawn once, with its last definition, as Mermaid looks it up. |
| `click` | `click A href "https://example.com"` | Supported | Not an ER statement: Mermaid reads `click`, `href` and `https://example.com` as three more entities, and so does merfolk. ER diagrams have no links. |
| `linkStyle` | `linkStyle 0 stroke:#f00` | Supported | Rejected, as in Mermaid. Not an ER statement: Mermaid rejects it, and so does merfolk (`MF1003`). Relationships cannot be styled. |
| Line breaks | `A \|\|--\|\| B : "one<br>two"`, `"One<br>two"` | Supported | `<br>`, `<br/>` and `<br />`, in names, labels and attribute cells. |
| HTML other than `<br>` | `"<b>Bold</b>" \|\|--\|\| B : "<i>it</i>"` | Drawn differently | Drawn as written, tags and all. Mermaid draws ER labels as HTML and shows the formatting. Use Markdown, which both draw. Why: deliberate ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Entity codes | `"Fish #amp; chips" \|\|--\|\| B : "I #9829; it"` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Math | `A \|\|--\|\| B : "$$x^2$$"` | Drawn differently | Drawn as the source text. Mermaid's HTML labels, which ER diagrams use, draw `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| CSS classes and a stylesheet | `themeCSS: '.relationshipLine { stroke: red }'` | Ignored | Info `MF2008` ("merfolk draws without CSS"); the rest of the diagram is drawn. Mermaid applies the stylesheet. Why: deliberate, merfolk draws natively ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `style` and `classDef`, with `themeVariables` (next rows), or from the app ([theming guide](../theming.md)). |
| Theme variables ER diagrams draw with | `themeVariables:` `lineColor: '#ff00ff'` | Supported | `lineColor` (lines and markers), `mainBkg` (the inside of the markers' circles), `clusterBkg`, `nodeBorder` and `titleColor` (subgraphs). A name these are derived from works too, as Mermaid derives them: `background` (the lines, through `lineColor`), `primaryTextColor` (entity and relationship label text, through `nodeTextColor`) and, in light mode, `tertiaryColor` (subgraph titles, through `titleColor`). No note. |
| Theme variables a source cannot set | `themeVariables:` `nodeTextColor: '#f00'`, `erEdgeLabelBackground`, `bkgColorArray`, `borderColorArray` | Supported | Info `MF2008` ("Mermaid does not know it"): Mermaid's own check drops these names from a source, so its drawing does not change either. They are the entities' text colour, the label background and the entities' palette of fills and outlines. An app can set every one of them ([theming guide](../theming.md)). |
| Attribute row colours | `themeVariables:` `rowOdd: '#f00'`, `rowEven: '#0f0'` | Ignored | No note. merfolk draws the attribute rows on the entity's fill. Mermaid's entity box fills the rows with these two; in light mode its entity palette's fill is painted over them, so they show only in dark mode, whose theme has no palette of entity fills. Why: not yet; no decision records it. |
| Theme variables an ER diagram does not use | `themeVariables:` `clusterBorder: '#00f'`, `edgeLabelBackground`, `textColor`, `primaryColor` | Supported | No note: they are names Mermaid knows, which other diagram types draw with. Mermaid's default look does not show them in an ER diagram either: its `neo` look outlines subgraphs in `nodeBorder`, not `clusterBorder`; its colour themes put relationship labels on `erEdgeLabelBackground`, not `edgeLabelBackground`; text takes `nodeTextColor` and `titleColor` before `textColor`; and in these themes `mainBkg` and the entity palette do not follow `primaryColor`. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's ER diagrams are not laid out again for a narrow view yet: they are drawn as written at every width ([ER design](../design/2026-11-22-er-diagrams.md), choice 12).

| Feature | Example | Status | Details |
|---|---|---|---|
| A diagram wider than the view | `direction LR` with many entities, on a phone | Drawn differently | The view scales the diagram down to fit its width, but never below readable text (11 points by default); past that, it keeps the text readable and pans sideways. Mermaid scales its picture down to the page's width, however small the text gets. Why: deliberate for the readable size ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)); a layout for a phone's width (turning the direction, as flowcharts do) is not built yet. |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Not supported | Drawn as with `MermaidAdaptation.ADAPTIVE`: only sequence diagrams have a list form. Why: not decided yet. |

## Limits

Mermaid has no size limits on an ER diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one of the first five, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The last two do not fail the diagram; they draw it with less. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 entities | 2,001 entity lines | Not supported | Error `MF3002`. |
| More than 500 relationships | 501 relationship lines | Not supported | Error `MF3003`. |
| More than 10,000 attributes in all | an entity with 10,001 attribute rows | Not supported | Error `MF3010`. |
| Subgraphs nested more than 64 deep | 65 `subgraph` lines, then their `end`s; or 65 subgraphs, each listing the one before | Not supported | Error `MF3007`. A subgraph that lists another one's id holds it, so a chain of them nests as deep as subgraphs written inside each other. Mermaid has no such limit. A ring of subgraphs that list each other, the last listing the first, is counted as if it went round further than it does, so a ring of more than about 30 subgraphs (34 on its own, fewer when its subgraphs hold others) can get `MF3007` too, though it would nest only as deep as the ring and Mermaid accepts it: strict mode rejects it, and lenient mode leaves out the `end` that closes the ring and draws the rest. Mermaid cannot nest a ring as written either. Why: deliberate, counting a ring exactly is not worth the work for a source no one draws on purpose. |
| More than 1,000 subgraphs | 1,001 `subgraph` … `end` blocks | Not supported | Error `MF3008`. |
| A text longer than 2,000 characters | an entity name, alias, relationship label, attribute cell or subgraph title of 2,001 characters | Drawn differently | Drawn as its first 1,999 characters and `…`, with warning `MF3011`, one for each entity, relationship or subgraph with such a text. Mermaid draws it whole. Why: deliberate, to bound the work ([`MF3011`](../../conformance/diagnostics.md#mf3011)). |
| The layout's tidying in a dense diagram | many entities with many crossing relationships | Drawn differently | ER diagrams use the layered layout, whose tidying (Pele's crossing-reduction sweeps) may use half of what is left of the work budget; past that it stops, and the diagram is drawn with the best layout found by then, with information `MF3013`. Mermaid has no such limit, so its layout of the same source may be tidier. Why: deliberate, so a dense diagram is drawn rather than failed ([`MF3013`](../../conformance/diagnostics.md#mf3013)). |
