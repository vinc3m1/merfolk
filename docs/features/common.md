# Features every diagram type shares

What merfolk does with the parts of Mermaid that are not tied to one diagram type: frontmatter, directives, the global settings, labels, links, the look, and the limits. The statuses are explained in [the index](README.md#statuses). Each diagram type's own page covers its syntax and its section of the settings.

- **Date**: 2026-12-09T02:08-08:00

These rows were checked against `merfolk check` (strict and lenient) and Mermaid 12.2.0 itself on the examples shown, mostly with a sequence diagram or a flowchart after the frontmatter or directive.

## Reading a source

| Feature | Example | Status | Details |
|---|---|---|---|
| The diagram type, from the first word | `sequenceDiagram` | Supported | Read as Mermaid's detectors read it, after comments, frontmatter and directives. |
| A diagram type merfolk does not draw | `venn-beta`, `info` | Not supported | Error `MF1001`, which names the type; nothing is drawn. Why: Mermaid's beta types are deliberate, the four stable ones are not yet ([the index](README.md#types-merfolk-does-not-draw)). |
| Comments | `%% a comment` | Supported | A line starting with `%%`, before the header too. Some types take more comment forms; their pages say. |
| Strict parsing | `Merfolk.validate(source)`, `merfolk check` | Supported | Accepts and rejects what Mermaid 12.2.0 accepts and rejects, and stops at the first error, as Mermaid does. Where it does not, the row on the type's page says so. |
| Lenient parsing (the views) | `A[Start] --> B[End (done)]` | Drawn differently | Where Mermaid fails the whole diagram and draws its error picture, merfolk's views skip the statement they cannot read, draw the rest, and report each problem with a code. Why: deliberate, so a model's half-right diagram still shows something ([a broken statement is skipped](../differences-from-mermaid.md#a-broken-statement-is-skipped-not-the-whole-diagram)). |
| A diagram with only its header | `sequenceDiagram` | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002`. |
| A source that is still arriving (streaming) | the text so far, with `isComplete` false | Drawn differently | Mermaid reads only whole sources; a cut-off one is an error. merfolk draws the complete statements so far and holds errors back until the source is complete ([README](../../README.md#streaming-and-diagrams-in-a-chat)). |

## Frontmatter

The `---` block before the diagram, read as js-yaml 4 reads it with its JSON schema, as Mermaid does.

| Feature | Example | Status | Details |
|---|---|---|---|
| Frontmatter at the start | `---` `config:` … `---` | Supported | A blank line before it makes it not frontmatter, and Mermaid and merfolk both reject the source (`MF1003`). |
| `config:` | `config:` `theme: dark` | Supported | Each key is read as the [settings](#settings) below say. |
| `title:` | `title: Checkout` | Drawn differently | Read on every type, and used as the diagram's accessibility label when there is no `accTitle`. Mermaid 12.2.0 draws it above flowchart, sequence, class, state, ER, requirement and Gantt diagrams; merfolk does not. The other types draw it where Mermaid does. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `displayMode:` | `displayMode: compact` | Supported | Read by Gantt charts, as in Mermaid. |
| Any other top-level key | `foo: bar` | Ignored | No note. Mermaid reads only `title`, `displayMode` and `config` too. |
| Mappings, flow collections, quoted and plain text, comments | `config: {sequence: {mirrorActors: false}}` | Supported | |
| Quoted text over several lines | `title: "one` / `  two"` | Supported | Folded as js-yaml folds it. |
| YAML Mermaid rejects | `title: a: b` | Supported | Mermaid rejects the source, and so does merfolk (`MF1008`, with js-yaml's reason). The views ignore the frontmatter and every directive, and draw the diagram. |
| Anchors, aliases and tags | `config: &c` | Not supported | Warning `MF2004`: the views ignore the whole frontmatter and draw with the defaults; strict mode rejects the source although Mermaid accepts it. Why: not yet ([YAML merfolk does not read](../differences-from-mermaid.md#yaml-merfolk-does-not-read)). |
| Block scalars | `title: \|` | Not supported | As anchors. |
| Plain text over several lines | `title: one` / `  two` | Not supported | As anchors. |
| Complex keys, flow collections as keys, nested sequences on one line, text after a quoted scalar on its closing line | `? key` | Not supported | As anchors. |

## Directives

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%{init: …}%%` and `%%{initialize: …}%%` | `%%{init: {"theme": "dark"}}%%` | Supported | Read with `JSON.parse` after every `'` becomes `"`, wherever the directive starts, as Mermaid reads it. Applied after the frontmatter; later ones win. |
| A directive's `config` key | `%%{init: {"config": {"mirrorActors": false}}}%%` | Supported | With one `init` directive, it stands for the diagram type's own section, as in Mermaid; with two or more Mermaid drops it, and so does merfolk (info `MF2008`). |
| A directive that is not JSON | `%%{init: {theme: dark}}%%` | Supported | Mermaid then drops every `init` directive in the source, and so does merfolk (info `MF2008`). |
| `%%{wrap}%%` | `%%{wrap}%%` | Supported | Read by sequence and C4 diagrams, which wrap their text. Other types: info `MF2008`. |
| Any other directive | `%%{foo}%%` | Ignored | Info `MF2008`. |

## Settings

Every top-level key of Mermaid 12.2.0's configuration, set in the frontmatter's `config:` or a directive. Keys Mermaid does not know are dropped, as Mermaid's own check drops them (info `MF2008`, "Mermaid does not know it"). Keys Mermaid keeps for the web page alone (its `secure` list: `secure`, `securityLevel`, `startOnLoad`, `maxTextSize`, `maxEdges`, `suppressErrorRendering`) are ignored by Mermaid in a diagram too, so merfolk behaves as Mermaid does there; they are marked Ignored because the setting has no effect.

| Feature | Example | Status | Details |
|---|---|---|---|
| `theme` | `theme: dark` | Ignored | Info `MF2008` ("merfolk draws one look, in light or dark"). Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `themeVariables` | `themeVariables:` `primaryColor: '#ffcc00'` | Supported | Every name Mermaid's themes use, applied over merfolk's look, with Mermaid's own derivation of the colours that follow from others. A name Mermaid does not know: info `MF2008`. A value that is not a colour, or that Mermaid's check empties (characters other than letters, digits, spaces and `#%(),.;`): warning `MF4001`, and the default stays. An app can limit what a source may recolour ([`sourceStyles`](../theming.md#sourcestyles)). Which names each type reads: its page, and the [theming guide](../theming.md#which-token-paints-what). |
| `themeCSS` | `themeCSS: '.actor {fill: red}'` | Ignored | Info `MF2008` ("merfolk draws without CSS"). Why: deliberate; merfolk draws natively. |
| `look` | `look: handDrawn` | Ignored | Info `MF2008`. merfolk always draws neo-lite, after Mermaid's `neo` look; `classic` and `handDrawn` are not drawn. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `handDrawnSeed` | `handDrawnSeed: 1` | Ignored | Info `MF2008`. |
| `darkMode` | `darkMode: true` | Ignored | Info `MF2008` ("the colour scheme comes from the system or the host"). |
| `fontFamily` | `fontFamily: serif` | Ignored | Info `MF2008` ("the host sets the font"). Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| `altFontFamily` | `altFontFamily: serif` | Ignored | Info `MF2008`. Mermaid's own check drops it. |
| `fontSize` | `fontSize: 20` | Ignored | Info `MF2008` ("the host sets the font"). The app sets the base size with `MermaidStyle.fontSize`. |
| `layout` | `layout: elk` | Ignored | Info `MF2008` ("merfolk lays out every flowchart itself"). Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `elk` | `elk: {}` | Ignored | Info `MF2008`. |
| `htmlLabels` | `htmlLabels: false` | Ignored | Info `MF2008` ("merfolk draws its own labels"). merfolk's labels are text either way ([HTML in labels](#labels-and-text)). |
| `markdownAutoWrap` | `markdownAutoWrap: false` | Supported | `false` keeps Markdown labels on the lines they are written on. |
| `wrap` | `wrap: true` | Supported | Read by sequence and C4 diagrams. Other types: info `MF2008` ("merfolk does not use it"). |
| `securityLevel` | `securityLevel: loose` | Ignored | Info `MF2008` ("only the host may set it"). merfolk never opens a link or runs a callback, whatever the level ([links](#links-callbacks-and-tooltips)). |
| `secure` | `secure: [theme]` | Ignored | Info `MF2008`. |
| `startOnLoad` | `startOnLoad: false` | Ignored | Info `MF2008`. |
| `maxTextSize` | `maxTextSize: 10` | Ignored | Info `MF2008`. The app sets merfolk's source length limit ([limits](#limits)). |
| `maxEdges` | `maxEdges: 1` | Ignored | Info `MF2008`. The app sets merfolk's edge limit ([limits](#limits)). |
| `suppressErrorRendering` | `suppressErrorRendering: true` | Ignored | Info `MF2008`. |
| `dompurifyConfig` | `dompurifyConfig: {}` | Ignored | Info `MF2008`. Mermaid's own check drops it, and merfolk does not use DOMPurify. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `deterministicIds`, `deterministicIDSeed` | `deterministicIds: true` | Ignored | Info `MF2008`. merfolk's element ids always come from the source. |
| `logLevel` | `logLevel: 1` | Ignored | Info `MF2008`. |
| `legacyMathML`, `forceLegacyMathML` | `legacyMathML: true` | Ignored | Info `MF2008`. merfolk draws no math ([labels](#labels-and-text)). |
| Each diagram type's section | `sequence:`, `flowchart:`, `gantt:` … | Supported | Read by its own type; each type's page lists every key. In a diagram of another type it is ignored with no note, as in Mermaid. The sections of types merfolk does not draw (`venn`, `treeView`, `swimlane`, …) are likewise ignored. |
| A number outside the range merfolk takes | `sequence:` `width: 100000` | Drawn differently | merfolk uses the nearer end of its range, with warning `MF2008`; Mermaid uses any number. The ranges are in [the `MF2008` entry](../../conformance/diagnostics.md#mf2008). Why: deliberate, so no setting can make a size the layout cannot take. |
| Settings for every diagram from the web page (`mermaid.initialize`) | `mermaid.initialize({ theme: 'dark' })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own source; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not built; no decision records it. |

## Accessibility

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` | `accTitle: Checkout` | Supported | The diagram's accessibility label for TalkBack and VoiceOver. Mermaid writes it into the SVG. |
| `accDescr` on one line | `accDescr: How a checkout goes` | Supported | The diagram's accessibility description. |
| `accDescr` over several lines | `accDescr {` … `}` | Supported | |

Beyond Mermaid, every node, edge, participant and slice is its own screen-reader element; a diagram with no `accTitle` is announced by a summary such as "Pie chart, 3 slices" ([accessibility guide](../accessibility.md)).

## Labels and text

| Feature | Example | Status | Details |
|---|---|---|---|
| Line breaks with `<br>` | `A[One<br>two]` | Supported | `<br>`, `<br/>` and `<br />`, in any case. |
| Markdown labels | ``A["`**bold** and _italic_`"]`` | Supported | Bold and italic, as Mermaid's Markdown reader reads them; code spans, links and other Markdown shown as their text, as Mermaid shows them. merfolk reads them in flowchart, state, ER, mindmap, kanban and requirement diagrams; each type's page says what Mermaid does. |
| HTML in labels | `A["<b>Bold</b>"]` | Drawn differently | Drawn as the text written, tags and all. Where Mermaid draws HTML labels (flowcharts, for example), it shows the formatting. Some types' Mermaid renderers draw the tags as text too (sequence diagrams do), and there merfolk is the same; each page says. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Entity codes | `A["Fish #amp; chips #9829;"]` | Drawn differently | Read as Mermaid reads them, drawn as written: `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |
| Math | `$$x^2$$` | Drawn differently | Drawn as the source text. Mermaid draws it with KaTeX in flowcharts and sequence diagrams. Why: not yet; no decision records it. |
| A label longer than 2,000 characters | | Drawn differently | Drawn as its first 1,999 characters and `…`, with warning `MF3011`. Mermaid draws it whole. Why: deliberate, to bound the work ([`MF3011`](../../conformance/diagnostics.md#mf3011)). |

## Icons and images

| Feature | Example | Status | Details |
|---|---|---|---|
| Icons and images in shapes | `A@{ icon: "fa:user" }`, `A@{ img: "https://…" }` | Not supported | Not drawn. A flowchart draws a box with a cross in their place; mindmaps and kanban boards draw the node without its icon; a sequence participant's `properties` icon is left out. `Merfolk.validate` warns with `MF2009`; the views draw without a word. merfolk has no icon packs and never fetches an image. Why: not yet ([icons and images](../differences-from-mermaid.md#icons-and-images)). |
| Mermaid's built-in architecture icons | `service db(database)[DB]` | Supported | `cloud`, `database`, `disk`, `internet` and `server`. Other icons are drawn as a labelled square. |

## Links, callbacks and tooltips

| Feature | Example | Status | Details |
|---|---|---|---|
| `click` with a URL | `click A href "https://example.com" _blank` | Data only | Never opened. The tap event carries it (`event.link`, `linkTarget`), cleaned as Mermaid cleans it (`javascript:` and other unsafe schemes become `about:blank`). Why: deliberate ([links](../../README.md#links-in-diagrams-open-them-yourself-carefully)). |
| `click` with a callback | `click A callback` | Data only | Never called. The tap event carries the name and arguments (`callback`, `callbackArguments`). |
| Tooltips | `click A href "https://…" "Tip"` | Data only | Nothing shows on hover or press; the tap event carries it (`tooltip`). |
| A sequence participant's link menu | `link Alice: Wiki @ https://…` | Data only | In the parsed diagram only; see [sequence diagrams](sequence.md#actor-menus). |

## Look, light and dark, fonts

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default look (`redux-color` theme, `neo` look) | any diagram | Supported | merfolk's one look, neo-lite, is Mermaid's default for flowchart, class, ER, requirement, sequence and state diagrams. Sizes and positions follow each type's Mermaid renderer. |
| The look of the other types | `pie` … | Drawn differently | Mermaid 12.2.0 draws the other types in its older `default` theme and `classic` look; merfolk draws them in neo-lite too, with the same sizes and positions. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Dark | `theme: dark` | Drawn differently | Light or dark comes from the system or the app (`MermaidStyle.colorScheme`), never from the source, whose `theme` and `darkMode` are ignored (above). |
| Fonts and line height | any label | Drawn differently | Text is in the app's font (the system font unless the app names another) at the app's size, measured on the device, so a long label wraps where it fits there. Lines are a little closer together than Mermaid's, which uses a CSS line height of 1.5. Why: deliberate ([fonts](../differences-from-mermaid.md#fonts); [visual audit](../research/2026-11-22-visual-audit.md), row 20). |
| A phone's width | a wide diagram in a narrow view | Drawn differently | Where a diagram would be too small to read, merfolk lays it out again to fit (each type's page says how); Mermaid scales its one picture. `MermaidAdaptation.AS_AUTHORED` turns this off. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)). |
| Layout of graphs | flowchart, state, class, ER, requirement | Drawn differently | Laid out by merfolk's own layered layout (a port of Pele's), not dagre or ELK, so positions differ from Mermaid's. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |

## Limits

merfolk's defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`, and `MermaidConfiguration.workBudget`). Past a limit the diagram fails: the views draw nothing, and `merfolk check` says it fails. Why: deliberate, so a diagram fails the same way on every device and no source can hold a phone's CPU ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Source length | more than 50,000 characters | Supported | Error `MF3001`. Mermaid's `maxTextSize` is also 50,000, and past it Mermaid draws an error message instead of the diagram. |
| Flowchart edges | more than 500 edges | Supported | Error `MF3003`. Mermaid's `maxEdges` is also 500. |
| Edges in other types, nodes, messages, members, nesting | more than 2,000 nodes | Not supported | Mermaid has no such limits. merfolk fails past 500 edges, links or relations in the other types that have them (`MF3003`), 2,000 nodes, participants or other elements (`MF3002`), 5,000 sequence messages and notes (`MF3009`), 10,000 class or ER members (`MF3010`), subgraphs or blocks nested 64 deep (`MF3007`) or 1,000 of them (`MF3008`). |
| Work | a very large or very dense diagram | Not supported | Each render may do 1,000,000 units of work, counted the same on every device; past that it fails with `MF3004`. `Merfolk.validate` warns past a quarter of it (`MF5003`). Mermaid has no such limit. |
