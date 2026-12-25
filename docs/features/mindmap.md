# Mindmaps: what merfolk supports

Every feature of Mermaid's mindmaps, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:46-08:00
- **Revised**: 2026-12-09T03:16-08:00 (review fixes: an icon or class on the node's own line, a comment after a node's brackets, which nodes Mermaid's `padding` changes, square, rounded and hexagon labels wrap at `flowchart.wrappingWidth`)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-24T19:35-08:00 (`markdownAutoWrap: false` keeps labels on their lines; no `MF2009` for an icon Mermaid does not draw either; the `layout` note speaks of every diagram)

| | |
|---|---|
| What it is | A tree of ideas around one central idea, written as an indented outline: each line is a node, and its indentation says which node it hangs from. |
| Starts with | `mindmap` |
| Mermaid 12.2.0 calls it | stable: Mermaid takes it under `mindmap`, with no `-beta`. Its page still calls the diagram experimental, because of the icon syntax. |
| Reads the same as Mermaid | [84 of 84](../../conformance/fixtures/mermaid-mindmap/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (82 accepted, 2 rejected), and on the 82 it reads the same diagram: node by node, the same id, text, shape, indentation level, parent, colour section, icon and class as Mermaid's database holds. No setting is compared as such; the colour sections are, so `colorBy` is checked through them, but a source's `maxNodeWidth`, `padding` or theme is not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (a map, its shapes, Markdown labels); the 2026-11-22 side-by-side audit did not cover mindmaps (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | merfolk lays the tree out itself: the root in the middle, its branches split to its left and right, each subtree in a band of its own. Mermaid places nodes with a force-directed layout, so positions differ. Mermaid 12.2.0 draws mindmaps in its older `default` theme and `classic` look; merfolk draws them in its one look, after Mermaid's `redux-color` theme and `neo` look: other colours, a white root, every link in one dark colour. A node without brackets is a rounded box. Node sizes are merfolk's own, not Mermaid's `padding`, and square, rounded and hexagon labels wrap at `maxNodeWidth` (200), where Mermaid wraps them at `flowchart.wrappingWidth` (120 by default). At a phone's width a map too wide to read is drawn as an outline ([below](#at-a-phones-width)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme), the default shape, links in their child's colour; where the nodes are placed (merfolk's own tree, not Mermaid's force layout); long labels and `maxNodeWidth`; the header with nothing after it (an empty placeholder); HTML, entity codes, math and Font Awesome codes (drawn as written); a word longer than the wrapping width; and the map as an outline at a phone's width. |
| Data only | `:::` classes: read into the parsed diagram, not drawn. |
| Ignored | A theme or look set in the source, the root's colours from `git0`, `gitBranchLabel0` or `cScaleLabel0`, the gradient fill, where square, rounded and hexagon labels wrap, the tidy-tree layout, `padding`, and `useMaxWidth`, `theme`, `look` and `layout` in the `mindmap:` section. |
| Not supported | The diagram as a list; more than 2,000 nodes or 500 links (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/mindmap.html) · [merfolk's mindmaps and timelines design](../design/2026-11-22-mindmaps-and-timelines.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#mindmaps) |

The tables follow the headings of Mermaid 12.2.0's mindmap page, then list [every mindmap setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken line.

## An example of a mindmap

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12.2.0's look for mindmaps (`default` theme, `classic` look) | `mindmap` | Drawn differently | merfolk draws every type in its one look, neo-lite, so a mindmap is drawn as Mermaid's `redux-color` theme draws it in the `neo` look: the root filled with `mainBkg` (white), outlined in `cScale0`, its text in `nodeBorder`; each branch filled and outlined in its colour (`cScale1`, `cScale2`, …), its text in `cScaleLabel1`, `cScaleLabel2`, …; a shadow under every node; every link in `nodeBorder`, 8 wide from the root and thinner further out, as the `neo` look draws them. Mermaid's default for mindmaps fills the root with `git0` (blue), draws each link in its branch's colour, and draws no shadows. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Where the nodes are placed | any mindmap | Drawn differently | merfolk's own tree: the root in the middle, its first branches to its right and the rest to its left, split where the two sides are closest in height; each subtree in a band of its own, children one column further out, joined by curves. The same source gives the same picture every time. Mermaid places nodes with cose-bilkent, a force-directed layout, with straight links; where a branch goes can change with any edit. Why: deliberate ([mindmap layout](../differences-from-mermaid.md#mindmap-layout)). |
| A theme or look set in the source | `config:` `theme: forest`, `look: handDrawn` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([one look](../differences-from-mermaid.md#one-look)). |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| Nodes by indentation | `mindmap` / `    Root` / `        A` / `            B` | Supported | A node hangs from the last node before it that is indented less. Indentation is counted in characters, a tab as one, as Mermaid counts it, so tabs and spaces can be mixed only with care. |
| The root | the first node, at any indentation | Supported | The first node is the root; every other node's level is its indentation less the root's. |
| A second root | `  root` … `  other`, or a node indented less than the root | Supported | Mermaid rejects it ("There can be only one root"), and so does merfolk (`MF1541`). The views leave that node out, and the lines after it hang from the nodes before it. |
| Text without brackets | `Long history` | Supported | The rest of the line, spaces included (trailing ones too), is both the node's id and its text, as in Mermaid. Drawn as a [default node](#different-shapes). |
| Line break with `<br/>` | `On effectiveness<br/>and features` | Supported | `<br>`, `<br/>` and `<br />`, in any case. |

## Different shapes

The shapes are drawn as Mermaid draws them, at merfolk's own sizes: 18 across and 12 up and down around the label, a circle as wide as its label's diagonal plus 16. The cloud and the bang are Mermaid's own outlines. The golden images show every shape.

| Feature | Example | Status | Details |
|---|---|---|---|
| Square | `id[I am a square]` | Supported | Square corners. |
| Rounded square | `id(I am a rounded square)` | Supported | |
| Circle | `id((I am a circle))` | Supported | At least 44 across. |
| Bang | `id))I am a bang((` | Supported | |
| Cloud | `id)I am a cloud(` | Supported | |
| Hexagon | `id{{I am a hexagon}}` | Supported | |
| Default | `I am the default shape` | Drawn differently | A rounded box filled and outlined in its branch's colour, as Mermaid's `redux` themes draw it. Mermaid 12.2.0's default look draws it with no outline, rounded at the top, and a line in another colour along its bottom. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| A shape without an id | `[I am a square]`, `(Rounded)` | Supported | The text is the id too, as in Mermaid. |

## Coloring by depth (v12.2.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| Colour by branch (the default) | `mindmap` | Supported | Each child of the root starts a colour and its descendants share it, as Mermaid's colour sections do. There are eleven colours: the root's twelfth child takes the first one again. |
| Colour by depth | `config:` `mindmap:` `colorBy: depth` | Supported | Every node at the same depth shares a colour, whatever its branch. Depth counts steps from the root, not spaces, so uneven indentation does not change it. Depths past 11 repeat the eleven colours. Also through a directive: `%%{init: {"mindmap": {"colorBy": "depth"}}}%%`. |
| Choosing each level's colours | `themeVariables:` `cScale1: '#bfdbfe'`, `cScaleLabel1: '#172554'` | Supported | Section `n` (the first branch, or depth 1, is section 1) is filled and outlined with `cScale<n>` and written in `cScaleLabel<n>`, for `n` from 1 to 11; the root is outlined with `cScale0`. merfolk needs no `theme: base` for these to apply. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| The root's colours from `git0`, `gitBranchLabel0` or `cScaleLabel0` | `themeVariables:` `git0: '#374151'`, `gitBranchLabel0: '#ffffff'` | Ignored | No note. merfolk fills the root with `mainBkg` and writes it in `nodeBorder`, as Mermaid's `redux` themes do in the `neo` look; set those to recolour the root. Mermaid's `classic` look reads `git0` and `gitBranchLabel0`, and its `neo` look `cScaleLabel0` in the other themes. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| Links in their child's colour | any mindmap | Drawn differently | merfolk draws every link in `nodeBorder`, as Mermaid's `neo` look does in its `redux` themes. Mermaid's default `classic` look draws each link in its child's colour (`cScale<n>`). Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| No gradient fill | `themeVariables:` `useGradient: false` | Ignored | No note. merfolk never fills a node with a gradient, so the depth colours always show; Mermaid's page needs `useGradient: false` in its `neo` look for the same. |

## Icons

| Feature | Example | Status | Details |
|---|---|---|---|
| `::icon()` | `B(B)` then `::icon(mdi mdi-skull-outline)` | Supported | Read as Mermaid reads it, and not drawn, as in Mermaid 12.2.0: Mermaid keeps the icon in its database, but none of its mindmap shapes draws one, so the two pictures match ([mindmap icons](../differences-from-mermaid.md#mindmap-icon)). No warning, since nothing is missing from the picture. The icon is in the parsed diagram as written, `MindmapNode.icon`, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). Should Mermaid start drawing it, merfolk has no icon fonts or icon packs to draw it with ([icons and images](../differences-from-mermaid.md#icons-and-images)). |
| An icon or class decorates the node written last | `A` / `  A1` / `::icon(fa fa-book)` | Supported | The icon goes to `A1`, wherever it is in the tree, and a later icon replaces an earlier one, as in Mermaid. |
| An icon on the node's own line | `A ::icon(fa fa-book)`, `A[x] ::icon(fa)` | Supported | Read as Mermaid reads it, which is not as an icon: an icon goes on a line of its own, under its node. After text without brackets the rest of the line is part of the node, so `A ::icon(fa fa-book)` is a rounded node with id `A ::icon` and text `fa fa-book`, and no icon, in both. After brackets, Mermaid rejects it, and so does merfolk (`MF1003`). |
| An icon before any node | `mindmap` / `::icon(fa fa-book)` / `root` | Supported | Mermaid rejects it (a TypeError in its code), and so does merfolk (`MF1542`). |
| An icon not closed | `::icon(fa fa-book` at the end | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |

## Classes

| Feature | Example | Status | Details |
|---|---|---|---|
| `:::` classes | `A[A]` then `:::urgent large` | Data only | Not drawn, and no note. Mermaid adds them to the node as CSS classes, which change it only when the web page's stylesheet defines them ("supplied by the site administrator"); merfolk draws without CSS. They are in the parsed diagram as written, `MindmapNode.cssClass` (preview API, as icons). Why: deliberate, merfolk draws natively ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `themeVariables` or from the app ([theming guide](../theming.md)). |
| A class on the node's own line | `A :::urgent`, `A[x]:::urgent` | Supported | Read as Mermaid reads it, which is not as a class: a class goes on a line of its own, under its node. After text without brackets it is part of the text, so `A :::urgent` is one node with text `A :::urgent`, and no class, in both. After brackets, Mermaid rejects it, and so does merfolk (`MF1003`). |
| A class before any node | `mindmap` / `:::urgent` / `root` | Supported | Mermaid rejects it, and so does merfolk (`MF1542`). |

## Unclear indentation

| Feature | Example | Status | Details |
|---|---|---|---|
| A line indented between two levels | `    A` / `        B` / `      C` | Supported | `C` hangs from `A`, beside `B`: the last node before it that is indented less. |

## Markdown Strings

| Feature | Example | Status | Details |
|---|---|---|---|
| Bold and italic | ``id1["`**Root** with *style*`"]`` | Supported | `**` bold, `*` or `_` italic. Other Markdown is shown as its text, as Mermaid shows it ([common features](common.md#labels-and-text)). |
| A new line in a Markdown string | ``id1["`**Root** with`` / ``a second line`"]`` | Supported | Unicode and emoji too. |
| Markdown in every label | `A[**bold** text]`, `A["plain **bold**"]` | Supported | Mermaid reads every mindmap label as Markdown, with or without the backticks, and so does merfolk. Backticks outside quotes are text: `` `**C**` `` is drawn as written, in both. |
| Long labels wrap | ``id2["`The dog in **the** hog... a *very long text* that wraps to a new line`"]`` | Drawn differently | merfolk wraps every label at `maxNodeWidth` (200 by default), never splitting a word. Mermaid wraps default, circle, cloud and bang labels at `maxNodeWidth`, but square, rounded and hexagon labels at `flowchart.wrappingWidth` (120 by default), so with the defaults those wrap wider in merfolk. Why: not yet; no decision records it. |
| Where square, rounded and hexagon labels wrap | `config:` `flowchart:` `wrappingWidth: 400` | Ignored | No note. merfolk wraps them at `maxNodeWidth` whatever this says; Mermaid wraps them at this width in a mindmap too, so there a square root runs about 400 wide. Why: not yet; no decision records it. |
| Labels kept on the lines written | `config:` `markdownAutoWrap: false` | Supported | No label wraps: each line stays whole and the node widens, as in Mermaid. The same on a phone, where the map may stay too wide to read without panning. |
| A lone backtick inside a Markdown string | ``root["`a ` b`"]`` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |

## Integrating with your library/website.

| Feature | Example | Status | Details |
|---|---|---|---|
| Loading the mindmap diagram (`registerExternalDiagrams`, lazy loading) | `await mermaid.registerExternalDiagrams([mindmap])` | Supported | Nothing to load: every merfolk view draws mindmaps, on Android and iOS. |

## Layouts

| Feature | Example | Status | Details |
|---|---|---|---|
| Tidy tree layout | `config:` `layout: tidy-tree` | Ignored | Info `MF2008` ("merfolk lays out every diagram itself"). merfolk always lays a mindmap out as its own tree ([above](#an-example-of-a-mindmap)). Mermaid draws a tidy tree only when the web page has registered that layout, and otherwise its force-directed layout. Why: deliberate ([mindmap layout](../differences-from-mermaid.md#mindmap-layout)). |

## Settings

Every key of the `mindmap:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `mindmap:` …) or a directive (`%%{init: {"mindmap": {…}}}%%`).

| Feature | Example | Status | Details |
|---|---|---|---|
| `colorBy` | `colorBy: depth` | Supported | `branch` (the default) or `depth` ([above](#coloring-by-depth-v1220)). Another value colours by branch, as in Mermaid, with no note. |
| `maxNodeWidth` | `maxNodeWidth: 120` | Drawn differently | Where every label wraps. Mermaid applies it to default, circle, cloud and bang nodes only, and wraps square, rounded and hexagon labels at `flowchart.wrappingWidth` ([long labels](#markdown-strings)). A number over 2,000 is taken as 2,000, with warning `MF2008`; 0 or less, or not a number, is ignored with info `MF2008`. |
| `padding` | `padding: 40` | Ignored | Info `MF2008`. Mermaid adds it inside default, circle, cloud and bang nodes, twice inside hexagons, and around the diagram; square and rounded nodes keep Mermaid's fixed padding (10 and 15) whatever it says; merfolk sizes nodes as its layout does ([shapes](#different-shapes)). Why: deliberate ([the mindmaps and timelines design](../design/2026-11-22-mindmaps-and-timelines.md), choice 8). |
| `layoutAlgorithm` | `layoutAlgorithm: tidy-tree` | Supported | Info `MF2008`. Mermaid 12.2.0 does not read it either: its layout comes from the top-level `layout`. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: tidy-tree` | Ignored | Info `MF2008`. In Mermaid it chooses the layout for this type alone, as the global `layout` does for every type. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its mindmap page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment lines | `%% a comment` | Supported | On a line of their own, before the header too. |
| A comment on the header's line | `mindmap %% the map` | Supported | It ends the header, so the root can follow on the next line. |
| A comment after a node's brackets | `a(x) %% a comment` | Supported | The comment ends the line, as in Mermaid: the node is `a`, with text `x`. |
| `%%` after text without brackets | `A %% not a comment` | Supported | Part of the node's text, as in Mermaid: after text without brackets the rest of the line belongs to the node, so the node's text is `A %% not a comment`. |
| `#` is text | `# Heading` | Supported | A node with that text, as in Mermaid. |
| `;` is text | `A; B` | Supported | One node, `A; B`, as in Mermaid. |
| Blank lines between nodes | `A`, a blank line, `B` | Supported | |
| A blank line right after `mindmap` | `mindmap`, a blank line, `root` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Mermaid does not allow a blank line right after 'mindmap'"). |
| The header alone, without a line break | `mindmap` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| The header and a line break, nothing else | `mindmap` and a line break | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002`. |
| The root on the header's line | `mindmap root` | Supported | |
| The header in another case | `MINDMAP` | Supported | Mermaid rejects it, and so does merfolk (`MF1001`, with a hint). |
| A node that starts with the word `mindmap` | `mindmap ideas` | Supported | Mermaid rejects it (the word is a keyword, in any case, wherever a node starts: `Mindmap ideas` too), and so does merfolk (`MF1003`). `mindmapper` and `My mindmap` are fine. |
| Text in quotes | `q("a quoted (text)")` | Supported | Brackets inside the quotes are text. |
| Brackets that do not match | `a(x((`, `b(-y-)`, `c-)z(-` | Supported | Read as Mermaid reads them: a cloud with text `x`; a default node with text `y-`; a cloud with id `c-` and text `z`. |
| Empty brackets | `a()` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Text after a node's brackets | `a(x) more` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). A `%%` comment there is fine (the comment rows above), and so is a class or icon on the next line ([icons](#icons), [classes](#classes)). |
| Brackets not closed | `a(never closed` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| A lone `{` or `}` | `a}b` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| The same id twice | `A` and `A` again | Supported | Two nodes, as in Mermaid. |
| `accTitle` and `accDescr` | `accTitle: Plans` | Supported | The mindmap grammar has no accessibility statements: Mermaid reads the line as a node with that text, and so does merfolk. |
| A frontmatter title | `---` `title: Plans` `---` | Supported | Not drawn, as Mermaid draws none for mindmaps ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). merfolk uses it as the screen reader's label for the diagram; each node is read with its text and each link as "Origins to Long history" ([accessibility](common.md#accessibility)). |
| HTML in labels | `root[<b>Bold</b> and <i>italic</i>]`, `B[a &lt; b]` | Drawn differently | Drawn as written, tags and all, and `&lt;` as typed. Mermaid draws mindmap labels as HTML: bold, italics, `<`. Why: deliberate ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). Use Markdown, which both draw. |
| Entity codes | `root[Fish #amp; chips #9829;]` | Drawn differently | Read as Mermaid reads them, drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |
| Math | `root[$$x^2$$]` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX in a mindmap too. Why: not yet; no decision records it. |
| Font Awesome codes in a label | `root[fa:fa-book Read]` | Drawn differently | merfolk draws `fa:fa-book` as written. Mermaid puts the Font Awesome icon in its place, which shows only when the web page has loaded Font Awesome or registered that icon pack (otherwise nothing shows). Why: not decided yet ([icons and images](../differences-from-mermaid.md#icons-and-images)). |
| A word longer than the wrapping width | `root[https://example.com/a/very/long/path/that/goes/on]` | Drawn differently | Mermaid never breaks it and widens the node; on a device merfolk breaks it where the platform's line breaker allows (after the slashes of a URL). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the map as written. The scene reports the step it took (`flipDirection`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The map as an outline | a map of more than one node, too wide for the view | Drawn differently | `flipDirection`, taken only when the map is too wide to read at the view's width, and kept only when the outline is narrower: the root at the top, each level set in 28 under its parent, links dropping from under the parent and turning in, labels wrapped to the room left (at least 72 wide). A circle, cloud, bang or hexagon root is drawn as a pill. Once turned, the map turns back only when it fits with room to spare, and stays turned while the source streams. |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Not supported | merfolk's own option, not Mermaid's: only sequence diagrams have a list form. A mindmap is drawn as with `ADAPTIVE`. Why: not decided yet; no decision records it. |

## Limits

Mermaid has no size limits on a mindmap. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 links (502 nodes or more) | a root and 501 children | Not supported | Error `MF3003`. Every node but the root has one link, to its parent, and links count against the edge limit. |
| More than 2,000 nodes | 2,001 nodes, with the edge limit raised | Not supported | Error `MF3002`. With the default limits the edge limit is reached first. |
