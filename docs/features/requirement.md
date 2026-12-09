# Requirement diagrams: what merfolk supports

Every feature of Mermaid's requirement diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:15-08:00
- **Revised**: 2026-12-09T03:34-08:00 (text without quotes that starts with a letter outside ASCII; `title` among the keywords; a `}` after text without quotes is part of the text; names with spaces or `-` in `style` and `class`; class names with `-`; a quoted class name at the end of a `class` line, which merfolk wrongly rejects; style values merfolk cannot use; `useMaxWidth` and the views' fit)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 82 sources, 74 accepted and 8 rejected)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)

| | |
|---|---|
| What it is | Requirements, the elements (documents, tests, parts of a system) that satisfy or verify them, and the relationships between them, after the SysML v1.6 modelling language. |
| Starts with | `requirementDiagram` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [82 of 82](../../conformance/fixtures/mermaid-requirement/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (74 accepted, 8 rejected), and on the 74 it reads the same diagram: the same requirements with their kinds, ids, texts, risks and verification methods, the same elements with their types and doc refs, the same relationships, classes, styles, class definitions, direction and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's requirement database holds none, so a source's `requirement:` settings, theme or layout are not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (three requirement diagrams); the one-off side-by-side audit did not include requirement diagrams (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | The boxes are Mermaid's: the same lines, in the same order, at the same text size (14, merfolk's default), the same padding and divider, and the same colours, each box taking the next colour of Mermaid's `redux-color` palette. Positions are not Mermaid's: merfolk lays the diagram out with its own layered layout, not with ELK, Mermaid's default here, so where the boxes sit and how the lines bend differ ([below](#default-theme-look-and-layout)). Text is in the app's font. Also drawn differently: a field taller than one line is stacked where Mermaid draws it over the line above; a relationship to a name that was never declared is left out where Mermaid fails the whole diagram; `font-style` and a `font-size` over 200 in a style are not applied; the frontmatter title is not drawn; HTML, entity codes such as `#9829;`, Font Awesome names and math are drawn as written; a diagram with only its header shows the empty placeholder; and in a view of fixed width a diagram running across may be turned to run down and its text wrapped ([at a phone's width](#at-a-phones-width)). |
| Drawn differently | Positions (merfolk's layered layout, not ELK); a relationship to a name never declared; a `font-size` over 200 and `font-style`; the frontmatter title (not drawn); a diagram with only its header (an empty placeholder); a field taller than one line; HTML, entity codes, Font Awesome names and math (drawn as written); and the turned layout and wrapped names and fields at a phone's width. |
| Data only | None. |
| Ignored | The previous appearance (`theme`, `look`), CSS properties merfolk does not draw, `theme`, `look` and `layout` in the `requirement:` section, `relationColor`, and the `state:` settings in a requirement diagram. |
| Not supported | A quoted class name at the end of a `class` line (a bug: strict mode rejects it, Mermaid does not); settings from the web page (`mermaid.initialize`); CSS classes and a stylesheet; more than 2,000 requirements and elements or 500 relationships (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/requirementDiagram.html) · [merfolk's kanban and requirement design](../design/2026-11-22-kanban-boards-and-requirement-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#requirement-diagrams) |

The tables follow the headings of Mermaid 12.2.0's requirement diagram page, then list [every requirement setting](#settings), [the theme colours](#theme-colours), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement (a bad field: that line only; a requirement or element whose first line is broken: through its `}`). One exception: a `}` after text without quotes is part of the text, so the box stays open and the lines after it are read as its fields ([below](#requirement)).

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `requirementDiagram` | Supported | merfolk's one look, neo-lite, is this appearance. Each requirement, then each element, takes the next slot of the `redux-color` palette (Mermaid's `data-color-id`): a pale fill, an outline 2 wide in the slot's colour, the divider in the same colour, text in `nodeTextColor`. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |
| Mermaid's default layout, ELK | any requirement diagram | Drawn differently | merfolk lays out every requirement diagram with its own layered layout (a port of Pele's), with boxes 40 apart and ranks 56 apart; the boxes, lines, markers and labels are Mermaid's, their positions are not. Why: deliberate, ELK's licence and size ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. Mermaid then draws lavender boxes in its older look, laid out by dagre; merfolk draws one look in light and dark, with its own layout. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). The same keys under `requirement:` are [settings](#settings), ignored the same way. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ layout: 'dagre', requirement: { theme: 'default', look: 'classic' } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `requirementDiagram` | Supported | It needs a line break after it: with a statement on the same line (`requirementDiagram requirement a {`) Mermaid rejects the source, and so does merfolk (`MF1003`). |
| Text with or without quotes | `id: "here is an example"`, `id: here is an example` | Supported | Names, ids, texts, element types and doc refs alike. The quotes are not drawn. |
| Text without quotes that starts with a keyword | `text: test this`, `text: High availability`, `requirement test data {`, `text: title of the doc` | Supported | Mermaid rejects it, as its page warns, and so does merfolk (`MF1003`, "Expected a string, found 'test'"). The keywords are the requirement kinds, the field names, the risk levels, the verification methods, `element`, `type`, `docref`, the relationship types, `style`, `classDef` and `class`, in any case, and `title` followed by a space or the end of the line (Mermaid's lexer has a title word that its grammar never takes, [below](#not-in-mermaids-docs); a `title` at the end of a line takes the next line with it, `}` included). A keyword counts only as the first whole word: `text: the high road` and `element testing {` are fine. Put the text in quotes. |
| Text without quotes holding `,` `:` `{` `<` `>` `-` or `=` | `id: REQ-1`, `text: a, b`, `requirement my-req {` | Supported | Rejected, as in Mermaid. Text without quotes ends at any of these characters, so Mermaid rejects the rest of the line, and so does merfolk (`MF1003`, or `MF1004` for `<`, `>` and `=`). Write `id: "REQ-1"`. A `}` does not end text without quotes: it becomes part of it ([below](#requirement)). |
| Text without quotes that starts with a letter outside ASCII, or an emoji | `requirement über {`, `text: 日本語`, `text: 😀 done` | Supported | Rejected, as in Mermaid. Text without quotes must start with an ASCII letter, digit or `_`, so Mermaid rejects these ("Lexical error", "Unrecognized text"), and so does merfolk (`MF1004`, "Unrecognized text 'ü'"). Only the first character counts: `text: größe` is fine. Put the text in quotes, in any script: `requirement "über" {`, `text: "日本語"`. |

### Requirement

| Feature | Example | Status | Details |
|---|---|---|---|
| The six requirement kinds | `requirement`, `functionalRequirement`, `interfaceRequirement`, `performanceRequirement`, `physicalRequirement`, `designConstraint` | Supported | Drawn at the top of the box as Mermaid names them, `<<Requirement>>`, `<<Functional Requirement>>`, `<<Interface Requirement>>`, `<<Performance Requirement>>`, `<<Physical Requirement>>` or `<<Design Constraint>>`, with the name in bold below. |
| A requirement with no fields | `requirement a {` then `}` | Supported | The kind and the name, with no divider. |
| `id:` | `id: 1.2.1` | Supported | Drawn as `ID: 1.2.1`, under a divider. Every field is optional, and they may come in any order; they are drawn in the order ID, text, risk, verification, as in Mermaid. |
| `text:` | `text: the test text.` | Supported | Drawn as `Text: the test text.` on one line, as Mermaid draws it (it does not wrap; at a phone's width merfolk may wrap it, [below](#at-a-phones-width)). |
| `risk:` | `risk: high` | Supported | `low`, `medium` or `high`, in any case, drawn as `Risk: High`. |
| A risk Mermaid does not know, or one in quotes | `risk: urgent`, `risk: "high"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected 'low', 'medium' or 'high'"). The views draw the requirement without that line. |
| `verifymethod:` | `verifymethod: test`, `verifyMethod: Inspection` | Supported | `analysis`, `inspection`, `test` or `demonstration`, in any case, drawn as `Verification: Test`. A requirement whose only field is its verification method has no divider, as in Mermaid. |
| A verification method Mermaid does not know | `verifymethod: review` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected 'analysis', 'demonstration', 'inspection' or 'test'"). |
| A field on the line of `{` | `requirement a { id: 1` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a line break after '{'"). Each field and the `}` go on their own lines. |
| `}` at the end of a field's line | `id: 1 }`, `id: "1" }` | Supported | After text without quotes, the `}` is part of the text, in both: `id: 1 }` is the id `1 }`, drawn `ID: 1 }`, and the box stays open. If the next line is `}`, that closes it and Mermaid accepts the source, as merfolk does. If another statement comes first, Mermaid rejects the source, and so does merfolk (`MF1003`, "Expected 'id', 'text', 'risk', 'verifymethod' or '}', found 'requirement'"); the views then read the next requirement's fields into the open box and its `}` closes it, so that requirement is lost. If the source ends with the box open, it is `MF1005` ("The requirement 'a' is not closed with '}'"). After quoted text, Mermaid rejects the `}`, and so does merfolk (`MF1003`, "Expected a line break after the field, found '}'"). Put the `}` on a line of its own. |
| An element's field in a requirement | `type: x` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected 'id', 'text', 'risk', 'verifymethod' or '}'"). |

### Element

| Feature | Example | Status | Details |
|---|---|---|---|
| `element` with `type:` and `docref:` | `element test_entity {`, `type: simulation`, `docref: reqs/test_entity`, `}` | Supported | Drawn as `<<Element>>`, the name in bold, then `Type: simulation` and `Doc Ref: reqs/test_entity`. `docRef`, as Mermaid's page writes it, is the same field: field names may be in any case. The divider is drawn when there is a type; an element with only a doc ref has none, as in Mermaid. |
| An element with no fields | `element test_elem {` then `}` | Supported | |
| A requirement's field in an element | `id: 1` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected 'type', 'docref' or '}'"). |

### Markdown formatting

| Feature | Example | Status | Details |
|---|---|---|---|
| Markdown in quoted text | `text: "*italicized text* **bold text**"`, `requirement "__test_req__" {` | Supported | Bold and italic, in names and every field, as Mermaid draws them. A name is bold already. Markdown also works after the first word of text without quotes: `text: a **bold** word`. |
| Markdown at the start of text without quotes | `text: *italic*` | Supported | Rejected, as in Mermaid. Text without quotes cannot start with `*`, so Mermaid rejects it, and so does merfolk (`MF1004`, "Unrecognized text '*'"). Put it in quotes, as Mermaid's page says. |
| Other Markdown | ``docref: "`code`"`` | Supported | Code spans, links and the rest are drawn as written, backticks and all, as Mermaid draws them. |

### Relationship

| Feature | Example | Status | Details |
|---|---|---|---|
| A relationship, source first | `test_entity - satisfies -> test_req` | Supported | Labelled on the line as Mermaid labels it, `<<satisfies>>`, on a plain label background. |
| A relationship, destination first | `test_req <- copies - test_entity2` | Supported | The same as `test_entity2 - copies -> test_req`. |
| `contains` | `test_req - contains -> test_req3` | Supported | A solid line with a circle and cross at the source, the requirement that contains the other, as Mermaid's `neo` look draws it. |
| `copies`, `derives`, `satisfies`, `verifies`, `refines`, `traces` | `test_req4 - derives -> test_req5` | Supported | A dashed line (10 on, 7 off) with an open arrowhead at the destination, as Mermaid draws them. |
| A relationship type Mermaid does not know | `a - implements -> b` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a relationship (contains, copies, derives, satisfies, verifies, refines or traces)"). |
| Names with spaces, or in quotes | `my elem - satisfies -> my req`, `e - satisfies -> "my req"` | Supported | Spaces need no quotes in a relationship, as in Mermaid. |
| A relationship of a requirement with itself | `a - traces -> a` | Supported | Drawn as a loop beside the box. |
| A relationship to a name never declared | `a - satisfies -> ghost` | Drawn differently | Mermaid reads it, and its layout then fails on the line with no end, so the page shows Mermaid's error instead of the diagram. merfolk draws the rest of the diagram without that line, with no note (`merfolk check` says it draws). The relationship stays in the parsed diagram, `RequirementModel.relationships` (preview API). Why: deliberate ([what Mermaid parses but fails to draw](../differences-from-mermaid.md#sankey-links-that-close-a-loop)). |

## Larger example

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's larger example: the six kinds, three elements and seven relationships | `requirementDiagram` with `test_req` to `test_req6`, `test_entity` to `test_entity3` | Supported | Each part as its own row says; the positions are merfolk's layout's ([above](#default-theme-look-and-layout)). |

## Direction

| Feature | Example | Status | Details |
|---|---|---|---|
| `direction TB`, `BT`, `LR` or `RL` | `direction LR` | Supported | Top to bottom unless the source says otherwise. In a view of fixed width, a diagram running across may be turned to run down ([at a phone's width](#at-a-phones-width)). |
| `direction TD` | `direction TD` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): requirement diagrams take `TB`, not the flowchart's `TD`. |

## Styling

### Direct styling

| Feature | Example | Status | Details |
|---|---|---|---|
| `style` with `fill`, `stroke` and `color` | `style test_req fill:#ffa,stroke:#000, color: green` | Supported | The box's fill, its outline and divider, and the colour of every line of its text. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `style` for several names | `style test_req,test_entity fill:#f9f` | Supported | |
| Names with spaces or `-` in `style` and `class` | `style "my req" fill:#f00`, `class "my req" hot`, `"my req":::hot` | Supported | Unlike in a relationship, such a name needs quotes here, in both. Without them, `style my req fill:#f00` styles nothing (the name read is `my`), and `style a-b fill:#f00` gives a requirement `a`, if there is one, the meaningless style `-bfill:#f00`, so nothing changes; neither Mermaid nor merfolk says so. |
| `stroke-width`, `stroke-dasharray`, `font-weight` and `font-size` | `style a stroke-width:4px,font-size:20px` | Supported | The outline and divider's width and dash, and the weight and size of the text. |
| A value that is not CSS | `style a fill:notacolor`, `style a stroke-width:abc` | Supported | Not applied, as a browser does not apply it in Mermaid; the rest of the style applies (`style a fill:notacolor,stroke:#f00` gives the red outline). merfolk gives no note here: flowcharts, state and ER diagrams give warning [`MF4002`](../../conformance/diagnostics.md#mf4002) for the same value, requirement diagrams do not yet. |
| A `font-size` over 200 | `style a font-size:300px` | Drawn differently | merfolk takes sizes above 0 and up to 200, as in every diagram type with styles ([`MF4002`](../../conformance/diagnostics.md#mf4002)), and draws the text at its usual size; Mermaid draws it at 300. No note: requirement diagrams do not report `MF4002` yet. Why: 200 is merfolk's limit for a style's text size in every diagram type, and no decision records it; the missing note is not yet done. |
| `font-style` | `style a font-style:italic` | Drawn differently | Read, and not applied: merfolk draws the text upright, Mermaid in italics. Why: not yet; no decision records it. |
| Other CSS properties | `style a opacity:0` | Ignored | No note. Mermaid applies them as CSS. Why: not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences)). |

### Class definitions

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` | `classDef important fill:#f96,stroke:#333,stroke-width:4px` | Supported | The same properties as `style`. |
| Several classes at once | `classDef c1,c2 fill:#f00` | Supported | |
| Class names with `-` | `classDef my-class fill:#f00`, `class a my-class`, `a:::my-class` | Supported | Without quotes, a class name is ASCII letters, digits and `_`, in both. `class a my-class` and `a:::my-class` Mermaid rejects, and so does merfolk (`MF1003`, "... found '-'"); `requirement a:::my-class {` too, and the views then lose that requirement through its `}`. `classDef my-class fill:#f00` is accepted, but it defines a class named `my` with the meaningless style `-classfill:#f00`, in both. Use `_` (`my_class`), or quote the name: `classDef "my-class" fill:#f00`, `a:::"my-class"` and `requirement a:::"my-class" {` work in both (but see [a quoted class name at the end of a `class` line](#applying-classes)). |

### Default class

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef default` after the requirements and elements | `classDef default fill:#f9f,stroke:#333,stroke-width:4px;` | Supported | Every requirement and element declared before it takes the style, as in Mermaid; the `;` at the end is fine. |
| `classDef default` before them | `classDef default fill:#f00` then `requirement a {` | Supported | No effect, in Mermaid 12.2.0 and in merfolk: Mermaid copies a class's styles only to the requirements and elements that exist when the `classDef` is read, and its requirement renderer writes no stylesheet for classes. Define the default class after the boxes it should reach, then the classes meant to override it. |

### Applying classes

| Feature | Example | Status | Details |
|---|---|---|---|
| `class` | `class test_req,test_entity important` | Supported | Several names and several classes (`class a c1,c2`). |
| `:::` on a declaration | `requirement test_req:::important {` | Supported | Several classes too: `requirement a:::x,y {`. |
| `:::` on its own line | `test_elem:::myClass` | Supported | A name never declared does nothing, as in Mermaid. |
| A class applied before it is defined | `class a hot` then `classDef hot fill:#f00` | Supported | The `classDef` reaches the boxes that already have the class, as in Mermaid. |
| A quoted class name at the end of a `class` line | `class a "hot"`, `class a "my-class"` | Not supported | Mermaid accepts it and applies the class. merfolk's strict parser rejects it (`MF1003`, "Expected a line break after the styles, found a line break"), so `merfolk check` wrongly says Mermaid rejects it. The views apply the class, but lose the next statement: a relationship on the next line, or a requirement or element there through its `}`. Why: not yet, a bug in merfolk's parser, which looks for the line break where the closing quote is. Quoted names are fine elsewhere: `class "my req" hot`, `a:::"my-class"`. |

### Combined example

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's combined example | `requirement test_req:::important {` … `classDef important font-weight:bold` … `style test_entity fill:#f9f,stroke:#333` | Supported | Every line of `test_req` in bold, `test_entity` in pink with a dark outline. |

## Settings

Every key of the `requirement:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `requirement:` …) or a directive (`%%{init: {"requirement": {…}}}%%`). merfolk uses none of them, and says so for each with info `MF2008` ("The config key 'requirement.rect_fill' is ignored: merfolk does not use it"). Mermaid 12.2.0's requirement renderer uses none of them either, except `theme`, `look` and `layout`, which Mermaid applies to this one diagram type: the same diagram looks the same in Mermaid with or without the others.

| Feature | Example | Status | Details |
|---|---|---|---|
| `theme` | `theme: default` | Ignored | Info `MF2008`. In Mermaid it sets the theme of requirement diagrams alone. merfolk draws one look; light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: classic` | Ignored | Info `MF2008`. As `theme`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: dagre` | Ignored | Info `MF2008`. In Mermaid it picks the layout of requirement diagrams alone. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `rect_fill` | `rect_fill: "#ff0000"` | Supported | Info `MF2008`. Mermaid does not use it either. Colour a box with [`style`](#direct-styling) or `classDef`. |
| `text_color` | `text_color: "#00ff00"` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `rect_border_size` | `rect_border_size: 3px` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `rect_border_color` | `rect_border_color: "#0000ff"` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `rect_min_width` | `rect_min_width: 400` | Supported | Info `MF2008`. Mermaid does not use it either: a box is as wide as its widest line plus 20, in both. |
| `rect_min_height` | `rect_min_height: 300` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `fontSize` | `fontSize: 30` | Supported | Info `MF2008`. Mermaid does not use it either: the text is 14 in both (in merfolk, unless the app sets another base size with `MermaidStyle`). |
| `rect_padding` | `rect_padding: 40` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `line_height` | `line_height: 40` | Supported | Info `MF2008`. Mermaid does not use it either. |
| `useMaxWidth` | `useMaxWidth: false` | Supported | Info `MF2008`. Mermaid does not use it either (its requirement renderer reads `state.useMaxWidth` instead, [below](#not-in-mermaids-docs)). merfolk's views size the diagram by the app's fit, `MermaidZoom.fit`: by default, `MermaidFit.READABLE` (Swift `.readable`), to the view's width, scaling down but never so far that the text is unreadable, and panning past that; `MermaidFit.WIDTH` scales down to the width at any size; `MermaidFit.CONTAIN` also enlarges a small diagram, up to twice its size. |
| `useWidth` | `useWidth: 500` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |

## Theme colours

The theme variables, set in the frontmatter (`config:` `themeVariables:` …) or a directive. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)) or set its own ([which token paints what](../theming.md#which-token-paints-what)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `lineColor` | `lineColor: "#884400"` | Supported | The relationship lines and their markers. In Mermaid they take `relationColor`, which follows `lineColor` unless set. |
| `relationColor` | `relationColor: "#ff0000"` | Ignored | No note. Mermaid draws the relationship lines and markers in it; merfolk always draws them in `lineColor`. Why: not yet; no decision records it. |
| The box palette, the label background and the text colour | `bkgColorArray`, `borderColorArray`, `requirementEdgeLabelBackground`, `nodeTextColor` | Supported | Mermaid drops each of these from a source, as names its configuration does not list, and so does merfolk (info `MF2008`, "Mermaid does not know it"), so the boxes keep the palette's colours, in both. An app sets them as tokens: `MermaidToken.clusterFill(slot)`, `MermaidToken.borderColor(slot)` and `MermaidToken("requirementEdgeLabelBackground")`, by Mermaid's names. |
| Mermaid's older requirement colours | `requirementBackground`, `requirementBorderColor`, `requirementBorderSize`, `requirementTextColor`, `relationLabelBackground`, `relationLabelColor` | Supported | No note. With its default HTML labels, Mermaid 12.2.0 does not use them either: its stylesheet gives them to CSS classes (`reqBox`, `reqTitle`, `reqLabelBox`, `relationshipLabel`) that its renderer no longer puts on anything. The one exception: with `htmlLabels: false`, which merfolk ignores ([common features](common.md#settings)), Mermaid draws the relationship labels' text in `relationLabelColor`. |
| CSS classes and a stylesheet: `node`, `relationshipLine`, `divider`, `label`, `labelBkg`, `edgeLabel` | `.relationshipLine { stroke: red; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `style`, `classDef` or the theme variables above, or from the app ([theming guide](../theming.md)). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its requirement diagram page does not describe, and what happens with edge cases the page does not cover.

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` and `accDescr` | `accTitle: Requirements` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). The text runs to the end of the line, a `#` included, as in Mermaid. Each requirement and element is its own screen-reader element too, read as its kind, name and fields ("Requirement test_req: ID: 1, Text: the test text., Risk: High, Verification: Test"), and each relationship as "test_entity satisfies test_req". |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A description with no closing `}` | `accDescr {` then `no end`, and no `}` after | Supported | Mermaid rejects it, and so does merfolk (`MF1005`, "An accessibility description is not closed with '}'"). |
| `accTitle` before the header | `accTitle: Reqs` then `requirementDiagram` | Supported | Rejected, as in Mermaid. Mermaid's grammar allows it, but Mermaid recognises a requirement diagram only by its first word, so it rejects the source ("No diagram type detected"), and so does merfolk (`MF1001`). |
| `title` | `title My requirements` | Supported | Mermaid rejects it (its lexer has a title word that no rule of its grammar takes), and so does merfolk (`MF1003`, "Mermaid's requirement diagrams have no 'title' statement"). |
| A frontmatter title | `---` `title: My requirements` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle`. Mermaid draws it above the diagram. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `requirement` as the header | `requirement` then `requirement a {` | Supported | Rejected, as in Mermaid. Mermaid recognises the diagram by `requirement`, then its grammar asks for `requirementDiagram`, so it rejects the source, and so does merfolk (`MF1003`, "Expected 'requirementDiagram', found 'requirement'"). The views draw the rest. |
| Keywords in any case | `FunctionalRequirement b {`, `REQUIREMENT a {`, `risk: MEDIUM`, `direction lr`, `requirementdiagram` | Supported | As in Mermaid's grammar. The first word must still start with `requirement` in lower case: Mermaid rejects `REQUIREMENTDIAGRAM`, and so does merfolk (`MF1001`). |
| `%%` and `#` comments | `%% a note`, `# a note` | Supported | On their own line. |
| A single `%` | `% a note` | Supported | Also a comment, as Mermaid's lexer reads it. |
| A comment after a style | `style a fill:#f00 %% note` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Put the comment on its own line. |
| `;` after a statement | `};` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). In a `style` or `classDef` line a `;` is part of the style instead ([below](#not-in-mermaids-docs), and the [default class](#default-class)). |
| Two statements on one line | `b - satisfies -> a b - traces -> a` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `direction` with `TB`, `BT`, `LR` or `RL` anywhere in a line | `text: "the direction LR way"` | Supported | Mermaid reads the whole line as a direction statement, even inside quotes, so it rejects this source, and so does merfolk (`MF1003`). A line such as `the direction LR here` on its own sets the direction, in both. |
| A requirement or element declared again | `requirement a {` `id: 1` `}`, then `requirement a {` `id: 2` `}` | Supported | One box, with the first fields (`ID: 1`), as in Mermaid. A `:::` class on the second declaration still applies. |
| A field given twice | `id: 1` then `id: 2` | Supported | The first value is kept (`ID: 1`), as in Mermaid. |
| Spaces in a style | `style a stroke-dasharray:5 5` | Supported | Mermaid joins a style's words without the spaces between them, so this is a dash of 55, in both. |
| `.` or `%` in a style | `style a opacity:0.5`, `style a width:50%` | Supported | Mermaid rejects them, and so does merfolk (`MF1004` for `.`, `MF1003` for `%`). |
| `;` between style properties | `style a fill:#f00;stroke:#00f` | Supported | Mermaid reads the two as one property, which means nothing, so neither colour is applied, in both. Separate properties with `,`. |
| `style` naming something not declared | `style ghost,a fill:#f00` | Supported | Mermaid stops at the first name that is neither a requirement nor an element, so `a` is not styled either, and neither is it in merfolk. |
| A body or quote left open | `requirement a {` with no `}`, `requirement "a {` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`, "The requirement 'a' is not closed with '}'", "A quoted text is not closed with '"'"). |
| The `state:` settings in a requirement diagram | `config:` `state:` `useMaxWidth: false` | Ignored | No note. Mermaid's requirement renderer reads four keys of the state diagram's section: `state.useMaxWidth` (whether the picture scales to the page), `state.titleTopMargin` (where the frontmatter title sits), and `state.nodeSpacing` and `state.rankSpacing`, which it hands to the layout. merfolk reads no other type's section in a requirement diagram ([common features](common.md#settings)). |
| A diagram with only its header | `requirementDiagram` | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002` ([common features](common.md#reading-a-source)). |
| `<br>` in quoted text | `text: "one<br>two"` | Supported | A line break, in both. Without quotes Mermaid rejects the `<`, and so does merfolk (`MF1004`). |
| A field taller than one line | `id: 1`, then `text: "one<br>two<br>three"` | Drawn differently | merfolk stacks the lines one under the other. Mermaid places each field as if the one above were one line high, so a taller field is drawn over the line above it (here `ID: 1` and `Text: one` on top of each other). Why: deliberate, Mermaid's picture is unreadable there ([kanban, requirement and C4](../differences-from-mermaid.md#kanban-requirement-and-c4)). |
| HTML in quoted text | `text: "<b>bold</b> <i>it</i>"` | Drawn differently | merfolk draws the tags as written; Mermaid draws `bold` in bold and `it` in italics. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). For bold and italic in both, use Markdown ([above](#markdown-formatting)). |
| Entity codes | `text: fish #amp; chips #9829;` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#amp;` and `#9829;` where Mermaid shows `&` and ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Font Awesome names | `text: "fa:fa-check done"` | Drawn differently | merfolk draws `fa:fa-check` as written. Mermaid puts an icon in its place, which shows only when the web page has loaded Font Awesome or an icon pack holding it, and nothing otherwise. Why: not decided yet ([icons and images](../differences-from-mermaid.md#icons-and-images)). |
| Math | `text: "$$x^2$$"` | Drawn differently | Drawn as the source text. Mermaid draws it with KaTeX. Why: not yet; no decision records it. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written; `MermaidAdaptation.TRANSCRIPT` draws a requirement diagram as `ADAPTIVE` does. The scene reports the steps it took (`flipDirection`, `wrapLabels`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| A diagram running across is turned to run down | `direction LR`, too wide for the view | Drawn differently | `flipDirection`, taken only for `LR` or `RL`, when the diagram is too wide to read at the view's width (scaled to fit, its text would shrink below the smallest text size the view allows), and only when running down is narrower: `LR` becomes `TB`, `RL` becomes `BT`. Once turned, it turns back only when the view grows wide enough with room to spare, and it stays turned while the source is still arriving. |
| Names and fields wrap | a long `text:`, in a narrow view | Drawn differently | `wrapLabels`, taken only when the diagram is still too wide after any turn, and kept only when it makes the diagram narrower: each name and field wraps at the view's width class less 60 points (300 on a 360-point phone, never under 120), its lines stacked. The kind line (`<<Requirement>>`) and the relationship labels do not wrap. |

## Limits

Mermaid has no size limits on a requirement diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. `merfolk check` then also says "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it"; Mermaid 12.2.0 accepts it. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 requirements and elements | 2,001 `element e1 {` … `}` blocks | Not supported | Error `MF3002` ("More than 2000 requirements and elements"). A name declared again does not count. |
| More than 500 relationships | 501 `a - traces -> b` lines | Not supported | Error `MF3003` ("More than 500 relationships"). |
