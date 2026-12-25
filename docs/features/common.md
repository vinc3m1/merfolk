# Features every diagram type shares

What merfolk does with the parts of Mermaid that are not tied to one diagram type: frontmatter, directives, the global settings, labels, links, the look, and the limits. The statuses are explained in [the index](README.md#statuses). Each diagram type's own page covers its syntax and its section of the settings.

- **Date**: 2026-12-09T02:08-08:00
- **Revised**: 2026-12-09T02:24-08:00 (review fixes: a theme value Mermaid rejects, the theme variables that are not colours, which types draw HTML labels and which the older look, icons type by type, Markdown code fences, layout cut short)
- **Revised**: 2026-12-09T02:44-08:00 (info and Ishikawa diagrams are drawn: the example of a type merfolk does not draw is `treemap`, and two stable types are still to come)
- **Revised**: 2026-12-09T02:44-08:00 (Mermaid draws math in state diagrams too; a directive's `config` key does nothing in state and class diagrams)
- **Revised**: 2026-12-09T02:47-08:00 (math: Mermaid draws KaTeX in class diagrams too)
- **Revised**: 2026-12-09T02:52-08:00 (the older look's row: mindmaps, timelines and architecture diagrams are laid out by merfolk, so their sizes and positions are not Mermaid's)
- **Revised**: 2026-12-09T02:59-08:00 (git graphs do not keep Mermaid's sizes and positions)
- **Revised**: 2026-12-09T03:07-08:00 (a number outside merfolk's range: Sankey, packet, block and architecture diagrams keep the default rather than the nearer end)
- **Revised**: 2026-12-09T03:10-08:00 (fixes: an architecture icon's square shows the icon's name, not the service's; architecture diagrams draw `<br>` as written)
- **Revised**: 2026-12-09T03:12-08:00 (kanban boards: Mermaid draws their text as HTML and draws no icon on them, checked against its renderer and an SVG it drew)
- **Revised**: 2026-12-09T03:16-08:00 (`markdownAutoWrap` has no effect in mindmaps)
- **Revised**: 2026-12-09T03:17-08:00 (which `click` forms each type takes; the limits a diagram can still meet past the defaults: the layout's ceiling and the views' 30-second stop, and the codes for a cancelled render and an internal error)
- **Revised**: 2026-12-09T03:21-08:00 (a theme colour that is not a colour: Mermaid rejects it only in the types it draws in `redux-color`, or when the source names a theme; the layout of git graphs)
- **Revised**: 2026-12-09T03:22-08:00 (a diagram with only its header: the types where Mermaid rejects it or draws something, and a diagram whose statements make nothing)
- **Revised**: 2026-12-09T03:24-08:00 (HTML in labels: Mermaid draws an architecture service's text in place of an icon as HTML)
- **Revised**: 2026-12-09T03:27-08:00 (math: Mermaid draws it in more types than the two its docs name, kanban boards among them)
- **Revised**: 2026-12-09T03:31-08:00 (event modeling diagrams are drawn: treemap is the one stable type still to come)
- **Revised**: 2026-12-09T03:46-08:00 (Mermaid draws info, Ishikawa and event modeling diagrams in its older look too)
- **Revised**: 2026-12-09T03:48-08:00 (`<br>`: the types where it breaks a line, the types where Mermaid and merfolk both draw it as written, and the two exceptions)
- **Revised**: 2026-12-09T03:59-08:00 (treemaps are drawn: the example of a type merfolk does not draw is a beta type; treemaps among the types Mermaid draws in its older look, and among those that draw `<br>` as written)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-24T19:35-08:00 (`markdownAutoWrap` in mindmaps, and the types it does not reach; `MF2009` only for icons Mermaid draws, a sequence participant's among them; the `layout` note; the web page's own settings are marked Supported, as their rows say)

These rows were checked against `merfolk check` (strict and lenient) and Mermaid 12.2.0 itself on the examples shown, mostly with a sequence diagram or a flowchart after the frontmatter or directive.

## Reading a source

| Feature | Example | Status | Details |
|---|---|---|---|
| The diagram type, from the first word | `sequenceDiagram` | Supported | Read as Mermaid's detectors read it, after comments, frontmatter and directives. |
| A diagram type merfolk does not draw | `venn-beta`, `cynefin-beta` | Not supported | Error `MF1001`, which names the type; nothing is drawn. Why: deliberate, Mermaid's beta types ([the index](README.md#types-merfolk-does-not-draw)). |
| A Markdown code fence around the source | ` ```mermaid ` on the first line, ` ``` ` on the last | Supported | Mermaid rejects the source (no diagram type), and so does merfolk: error `MF1001`, with the hint to remove both fence lines, and nothing is drawn. An app that takes diagrams from a model's Markdown should strip the fence before handing the source over. |
| A closing code fence left at the end | ` ``` ` as the last line | Supported | Read as Mermaid reads it. A flowchart takes it as a node named ` ``` ` and draws it, as Mermaid does, and `Merfolk.validate` (and `merfolk check`) warns with `MF5001`. In a type where it is not a statement, such as a sequence diagram, Mermaid rejects the source, and so does merfolk (`MF1003`). |
| Comments | `%% a comment` | Supported | A line starting with `%%`, before the header too. Some types take more comment forms; their pages say. |
| Strict parsing | `Merfolk.validate(source)`, `merfolk check` | Supported | Accepts and rejects what Mermaid 12.2.0 accepts and rejects, and stops at the first error, as Mermaid does. Where it does not, the row on the type's page says so. |
| Lenient parsing (the views) | `A[Start] --> B[End (done)]` | Drawn differently | Where Mermaid fails the whole diagram and draws its error picture, merfolk's views skip the statement they cannot read, draw the rest, and report each problem with a code. Why: deliberate, so a model's half-right diagram still shows something ([a broken statement is skipped](../differences-from-mermaid.md#a-broken-statement-is-skipped-not-the-whole-diagram)). |
| A diagram with only its header | `sequenceDiagram` | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002`. The same holds for a diagram whose statements make nothing, such as a class diagram holding only a class name on its own line (`Animal`). Not every type is like this: Mermaid rejects a class, sankey, block or C4 diagram with only its header, and so does merfolk (`MF1003`); and a `gitGraph` or `info` with only its header has something to draw, which merfolk draws. |
| A source that is still arriving (streaming) | the text so far, with `isComplete` false | Drawn differently | Mermaid reads only whole sources; a cut-off one is an error. merfolk draws the complete statements so far and holds errors back until the source is complete ([README](../../README.md#streaming-and-diagrams-in-a-chat)). |

## Frontmatter

The `---` block before the diagram, read as js-yaml 4 reads it with its JSON schema, as Mermaid does.

| Feature | Example | Status | Details |
|---|---|---|---|
| Frontmatter at the start | `---` `config:` … `---` | Supported | A blank line before it makes it not frontmatter, and Mermaid and merfolk both reject the source (`MF1003`). |
| `config:` | `config:` `theme: dark` | Supported | Each key is read as the [settings](#settings) below say. |
| `title:` | `title: Checkout` | Drawn differently | Read on every type, and used as the diagram's accessibility label when there is no `accTitle`. Mermaid 12.2.0 draws it above flowchart, sequence, class, state, ER, requirement and Gantt diagrams; merfolk does not. The other types draw it where Mermaid does. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `displayMode:` | `displayMode: compact` | Supported | Read by Gantt charts, as in Mermaid. |
| Any other top-level key | `foo: bar` | Supported | No note. Mermaid reads only `title`, `displayMode` and `config` too. |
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
| A directive's `config` key | `%%{init: {"config": {"mirrorActors": false}}}%%` | Supported | With one `init` directive, it stands for the diagram type's own section, as in Mermaid; with two or more Mermaid drops it, and so does merfolk (info `MF2008`). In state and class diagrams Mermaid moves it to `stateDiagram` or `classDiagram`, which are not settings sections, so it changes nothing there; merfolk drops it with info `MF2008`. |
| A directive that is not JSON | `%%{init: {theme: dark}}%%` | Supported | Mermaid then drops every `init` directive in the source, and so does merfolk (info `MF2008`). |
| `%%{wrap}%%` | `%%{wrap}%%` | Supported | Read by sequence and C4 diagrams, which wrap their text. Other types: info `MF2008`. |
| Any other directive | `%%{foo}%%` | Supported | Info `MF2008`. Mermaid accepts it and does nothing with it either. |

## Settings

Every top-level key of Mermaid 12.2.0's configuration, set in the frontmatter's `config:` or a directive. Keys Mermaid does not know are dropped, as Mermaid's own check drops them (info `MF2008`, "Mermaid does not know it"). Keys Mermaid keeps for the web page alone (its `secure` list: `secure`, `securityLevel`, `startOnLoad`, `maxTextSize`, `maxEdges`, `suppressErrorRendering`) are ignored by Mermaid in a diagram too, so merfolk behaves as Mermaid does there, and they are marked Supported.

| Feature | Example | Status | Details |
|---|---|---|---|
| `theme` | `theme: dark` | Ignored | Info `MF2008` ("merfolk draws one look, in light or dark"). In Mermaid it picks another of its themes, which recolours the whole diagram. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `themeVariables` colours | `themeVariables:` `primaryColor: '#ffcc00'` | Supported | Every colour name Mermaid's themes use, applied over merfolk's look, with Mermaid's own derivation of the colours that follow from others. A name Mermaid does not know: info `MF2008`. An app can limit what a source may recolour ([`sourceStyles`](../theming.md#sourcestyles)). Which names each type reads: its page, and the [theming guide](../theming.md#which-token-paints-what). |
| A theme colour that is not a colour, in flowchart, class, ER, requirement, sequence and state diagrams, or in a source that names a theme | `primaryColor: notacolor`, `actorBkg: 'url(x)'` | Supported | merfolk keeps its default for that colour and says why with `MF4001`. For a colour Mermaid computes other colours from (`primaryColor`, `secondaryColor`, `background` and the like), Mermaid rejects the whole diagram ("Unsupported color format"), and so does merfolk: error `MF4001`, and strict mode rejects the source; the views draw it with the default colour. For any other colour, or a value Mermaid's check empties (characters other than letters, digits, spaces and `#%(),.;`), Mermaid accepts the source and draws without it, and merfolk gives warning `MF4001`. Of the types merfolk draws, Mermaid computes its theme from the source's colours only for these six, which it draws in `redux-color`, and for a source that names a theme (any `theme:`, even `default`). |
| A theme colour that is not a colour, in the other types, with no theme named | `primaryColor: notacolor` in a pie chart or git graph | Not supported | Mermaid draws these types in its `default` theme and computes no colour from the source's values unless the source names a theme, so it accepts the source. merfolk's strict mode rejects it anyway, for the same colours as in the row above (error `MF4001`), and `merfolk check` says Mermaid rejects it, which is wrong here; the views draw it with merfolk's colour. Why: not yet; merfolk checks every type's theme colours as Mermaid checks them in `redux-color`. |
| `themeVariables.fontFamily` | `themeVariables:` `fontFamily: serif` | Ignored | No note. The host sets the font. In Mermaid it sets the font of the text. Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| `themeVariables.fontSize` | `themeVariables:` `fontSize: 30px` | Ignored | No note, except in a radar chart, whose title is drawn at that size as in Mermaid. Elsewhere the app sets the size (`MermaidStyle.fontSize`). Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| `themeVariables.darkMode` | `themeVariables:` `darkMode: true` | Ignored | No note. In Mermaid it makes the derived colours dark; in merfolk light or dark comes from the system or the app, and the derived colours follow that. |
| Other theme variables that are not colours | `themeVariables:` `strokeWidth: 3`, `dropShadow: none`, `nodeShadow`, `useGradient`, `fontWeight`, `THEME_COLOR_LIMIT` | Ignored | No note. merfolk draws its own line widths, shadows and palette size. Some types read their own size variables (pie's `pieStrokeWidth`, radar's `radar.*`, packet's `packet.*`, architecture's `archEdgeWidth`); their pages say. In Mermaid they change line widths, shadows, gradients and the like. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `themeCSS` | `themeCSS: '.actor {fill: red}'` | Ignored | Info `MF2008` ("merfolk draws without CSS"). In Mermaid it adds the CSS to the diagram's stylesheet. Why: deliberate; merfolk draws natively. |
| `look` | `look: handDrawn` | Ignored | Info `MF2008`. merfolk always draws neo-lite, after Mermaid's `neo` look; `classic` and `handDrawn` are not drawn. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `handDrawnSeed` | `handDrawnSeed: 1` | Ignored | Info `MF2008`. In Mermaid it fixes the random strokes of the hand-drawn look, which merfolk does not draw (`look`, above). |
| `darkMode` | `darkMode: true` | Ignored | Info `MF2008` ("the colour scheme comes from the system or the host"). |
| `fontFamily` | `fontFamily: serif` | Ignored | Info `MF2008` ("the host sets the font"). In Mermaid it sets the font of the text. Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| `altFontFamily` | `altFontFamily: serif` | Supported | Info `MF2008`. Mermaid's own check drops it. |
| `fontSize` | `fontSize: 20` | Ignored | Info `MF2008` ("the host sets the font"). The app sets the base size with `MermaidStyle.fontSize`. |
| `layout` | `layout: elk` | Ignored | Info `MF2008` ("merfolk lays out every diagram itself"). In Mermaid it chooses the layout engine (`dagre`, `elk`, …) for the types that have more than one. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `elk` | `elk: {}` | Ignored | Info `MF2008`. In Mermaid it tunes the ELK layout, which merfolk does not run (`layout`, above). |
| `htmlLabels` | `htmlLabels: false` | Ignored | Info `MF2008` ("merfolk draws its own labels"). merfolk's labels are text either way ([HTML in labels](#labels-and-text)). In Mermaid `false` draws labels as SVG text instead of HTML. |
| `markdownAutoWrap` | `markdownAutoWrap: false` | Supported | `false` keeps Markdown labels on the lines they are written on, in flowcharts, state diagrams and mindmaps. The other types merfolk reads Markdown in (ER, kanban and requirement diagrams) wrap their labels whatever it says, with no note. |
| `wrap` | `wrap: true` | Supported | Read by sequence and C4 diagrams. Other types: info `MF2008` ("merfolk does not use it"). |
| `securityLevel` | `securityLevel: loose` | Supported | Info `MF2008` ("only the host may set it"). merfolk never opens a link or runs a callback, whatever the level ([links](#links-callbacks-and-tooltips)). Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `secure` | `secure: [theme]` | Supported | Info `MF2008`. Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `startOnLoad` | `startOnLoad: false` | Supported | Info `MF2008`. Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `maxTextSize` | `maxTextSize: 10` | Supported | Info `MF2008`. The app sets merfolk's source length limit ([limits](#limits)). Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `maxEdges` | `maxEdges: 1` | Supported | Info `MF2008`. The app sets merfolk's edge limit ([limits](#limits)). Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `suppressErrorRendering` | `suppressErrorRendering: true` | Supported | Info `MF2008`. Mermaid drops it from a diagram's own settings too (frontmatter and directives): only the web page may set it, with `mermaid.initialize`. |
| `dompurifyConfig` | `dompurifyConfig: {}` | Supported | Info `MF2008`. Mermaid's own check drops it, and merfolk does not use DOMPurify. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `deterministicIds`, `deterministicIDSeed` | `deterministicIds: true` | Ignored | Info `MF2008`. merfolk's element ids always come from the source. In Mermaid it makes the ids in the SVG the same on every render; nothing drawn changes. |
| `logLevel` | `logLevel: 1` | Ignored | Info `MF2008`. In Mermaid it sets how much the page logs; nothing drawn changes. |
| `legacyMathML`, `forceLegacyMathML` | `legacyMathML: true` | Ignored | Info `MF2008`. merfolk draws no math ([labels](#labels-and-text)). In Mermaid it chooses how math is drawn. |
| Each diagram type's section | `sequence:`, `flowchart:`, `gantt:` … | Supported | Read by its own type; each type's page lists every key. In a diagram of another type it is ignored with no note, as in Mermaid. The sections of types merfolk does not draw (`venn`, `treeView`, `swimlane`, …) are likewise ignored. |
| A number outside the range merfolk takes | `sequence:` `width: 100000` | Drawn differently | merfolk uses the nearer end of its range, with warning `MF2008`; Sankey, packet, block and architecture diagrams keep the default instead, with info `MF2008`. Mermaid uses any number. The ranges are in [the `MF2008` entry](../../conformance/diagnostics.md#mf2008). Why: deliberate, so no setting can make a size the layout cannot take. |
| Settings for every diagram from the web page (`mermaid.initialize`) | `mermaid.initialize({ theme: 'dark' })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own source; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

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
| Line breaks with `<br>` | `A[One<br>two]` | Supported | Where Mermaid breaks a line at `<br>`, `<br/>` and `<br />`, merfolk does too: in flowchart, sequence, state, class (not in members), ER, requirement, mindmap, block, kanban, C4 and Ishikawa labels, and Gantt section names. Where Mermaid draws `<br>` as written, so does merfolk: in pie, quadrant, XY, radar, Sankey and packet charts, treemaps, Gantt task names, and user journeys unless `textPlacement` is `tspan`. The exceptions: architecture diagrams, where merfolk draws it as written and Mermaid breaks the line ([architecture](architecture.md#not-in-mermaids-docs)); timelines, where merfolk also breaks at `<br/>`, `<br />`, `<BR>` and in the title, which Mermaid's timeline draws as written ([timeline](timeline.md)); and a C4 title, which merfolk breaks and Mermaid does not ([C4](c4.md)). Each type's page has its own row. |
| Markdown labels | ``A["`**bold** and _italic_`"]`` | Supported | Bold and italic, as Mermaid's Markdown reader reads them; code spans, links and other Markdown shown as their text, as Mermaid shows them. merfolk reads them in flowchart, state, ER, mindmap, kanban and requirement diagrams; each type's page says what Mermaid does. |
| HTML in labels | `A["<b>Bold</b>"]` | Drawn differently | merfolk draws every label as the text written, tags and all, in every type. Mermaid 12.2.0 draws labels as HTML (its default `htmlLabels: true`) in flowchart, state, class, ER, requirement, mindmap, block and kanban diagrams, and shows the formatting; those are the types where this row's status holds. In sequence diagrams Mermaid draws the tags as text too, so there merfolk is the same (Supported on [the sequence page](sequence.md#not-in-mermaids-docs)); Mermaid draws architecture diagrams' titles and edge labels with its HTML labels turned off; but it draws an architecture service's text in place of an icon as HTML, so there this row's status holds too. The other types' pages say what Mermaid does. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Entity codes | `A["Fish #amp; chips #9829;"]` | Drawn differently | Read as Mermaid reads them, drawn as written: `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |
| Math | `$$x^2$$` | Drawn differently | Drawn as the source text. Mermaid draws it with KaTeX: its docs name flowcharts and sequence diagrams, but its renderer also draws math in other types whose labels go through the same HTML text code, state diagrams, class diagrams and kanban boards among them; each type's page says. Why: not yet; no decision records it. |
| A label longer than 2,000 characters | | Drawn differently | Drawn as its first 1,999 characters and `…`, with warning `MF3011`. Mermaid draws it whole. Why: deliberate, to bound the work ([`MF3011`](../../conformance/diagnostics.md#mf3011)). |

## Icons and images

| Feature | Example | Status | Details |
|---|---|---|---|
| Icons and images in flowchart shapes | `A@{ icon: "fa:user" }`, `A@{ img: "https://…" }` | Drawn differently | Read as Mermaid reads them, and drawn as a placeholder: a box with a cross where the icon or image would be, at the size and in the frame Mermaid gives it. `Merfolk.validate` (and `merfolk check`) warns with `MF2009`; the views draw without a word. merfolk has no icon packs and never fetches an image. Why: not decided yet ([icons and images](../differences-from-mermaid.md#icons-and-images)). See [the flowchart page](flowchart.md#expanded-node-shapes). |
| Mindmap icons | `::icon(fa fa-book)` | Supported | Kept in the parsed diagram and not drawn, as in Mermaid 12.2.0, none of whose mindmap shapes draws an icon. See [the mindmap page](mindmap.md#icons). |
| Kanban icons | `::icon(fa fa-book)`, `c1[Card]@{ icon: "fa:user" }` | Supported | Kept in the parsed board and not drawn, as in Mermaid, whose kanban renderer draws no icon. See [the kanban page](kanban.md#not-in-mermaids-docs). |
| Mermaid's built-in architecture icons | `service db(database)[DB]` | Supported | `cloud`, `database`, `disk`, `internet` and `server`. |
| Other architecture icons | `service b(blank)[B]`, `service u(unknown)[U]`, `service a(logos:aws)[A]` | Drawn differently | Read as Mermaid reads them, and drawn as a placeholder: a square with the icon's name in it, after its pack prefix (`logos:aws` shows `aws`), or a plain square for a group. Mermaid draws `blank` as an empty icon, `unknown` as its question-mark icon, and an icon pack's icon when the page has loaded that pack (else the question mark). `MF2009` from `Merfolk.validate`, as above. Why: not decided yet ([architecture icons](../differences-from-mermaid.md#architecture-icons)). See [the architecture page](architecture.md#icons). |
| A sequence participant's `properties` icon | `properties Alice: {"icon": "https://…/i.png"}` | Ignored | `Merfolk.validate` (and `merfolk check`) warns with `MF2009`; the views draw without a word. Mermaid draws the image in the participant's corner. See [the sequence page](sequence.md#not-in-mermaids-docs). |

## Links, callbacks and tooltips

Which `click` forms a source can use depends on the type, as in Mermaid. Flowcharts take every form below. Class diagrams take `href` with a tooltip and a link target, and callbacks written `click A call cb()` or `callback A "cb"` (not `click A callback`). Gantt charts take `click t href "…"` and `click t call cb()`, with no tooltip or link target. State diagrams take only `click A "url" "tooltip"` and `click A href "url"` ([state diagrams](state.md#not-in-mermaids-docs)). Mermaid rejects the other forms in each type, and so does merfolk (`MF1003`).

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
| The look of the other types | any pie chart | Drawn differently | Mermaid 12.2.0 draws pie, Gantt, mindmap, timeline, git graph, user journey, quadrant, XY chart, radar, Sankey, block, packet, architecture, kanban, C4, info, Ishikawa and event modeling diagrams and treemaps in its older `default` theme and `classic` look; merfolk draws them in neo-lite too (but an event modeling diagram's boxes and lanes keep the default theme's colours in light mode, and its boxes are sized from the text merfolk draws: [its page](eventmodeling.md#look)), with the same sizes and positions except in the types it lays out itself: architecture diagrams and mindmaps (below), timelines ([the timeline page](timeline.md)) and git graphs, which merfolk spaces as Pele does ([git graph layout](gitgraph.md#layout)). Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Dark | `theme: dark` | Drawn differently | Light or dark comes from the system or the app (`MermaidStyle.colorScheme`), never from the source, whose `theme` and `darkMode` are ignored (above). |
| Fonts and line height | any label | Drawn differently | Text is in the app's font (the system font unless the app names another) at the app's size, measured on the device, so a long label wraps where it fits there. Lines are a little closer together than Mermaid's, which uses a CSS line height of 1.5. Why: deliberate ([fonts](../differences-from-mermaid.md#fonts); [visual audit](../research/2026-11-22-visual-audit.md), row 20). |
| A phone's width | a wide diagram in a narrow view | Drawn differently | Where a diagram would be too small to read, merfolk lays it out again to fit (each type's page says how); Mermaid scales its one picture. `MermaidAdaptation.AS_AUTHORED` turns this off. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)). |
| Layout of graphs | flowchart, state, class, ER, requirement | Drawn differently | Laid out by merfolk's own layered layout (a port of Pele's), not dagre or ELK, so positions differ from Mermaid's. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| Layout of architecture diagrams | `architecture-beta` | Drawn differently | Placed on a grid by the sides each edge names, not by Mermaid's force-directed layout, so positions differ. Why: deliberate ([architecture layout](../differences-from-mermaid.md#architecture-a-grid-not-a-force-layout)). |
| Layout of git graphs | `gitGraph` | Drawn differently | Commits and branches in Mermaid's order, spaced as Pele (another Mermaid renderer) spaces them: by what hangs off each, at least 44 apart and roomier than Mermaid's fixed steps, so positions differ. Why: deliberate ([git graph layout](gitgraph.md#layout)). |
| Layout of mindmaps | `mindmap` | Drawn differently | A tree, the root's branches split to its left and right, not Mermaid's force-directed layout. Why: deliberate ([mindmap layout](../differences-from-mermaid.md#mindmap-layout)). |

## Limits

merfolk's defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`, and `MermaidConfiguration.workBudget`). Past a limit the diagram fails: the views draw nothing, and `merfolk check` says it fails. The one exception is the last row, where the diagram is still drawn. Why: deliberate, so a diagram fails the same way on every device and no source can hold a phone's CPU ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Source length | more than 50,000 characters | Supported | Error `MF3001`. Mermaid's `maxTextSize` is also 50,000, and past it Mermaid draws an error message instead of the diagram. |
| Flowchart edges | more than 500 edges | Supported | Error `MF3003`. Mermaid's `maxEdges` is also 500. |
| Edges in other types, nodes, messages, members, nesting | more than 2,000 nodes | Not supported | Mermaid has no such limits. merfolk fails past 500 edges, links or relations in the other types that have them (`MF3003`), 2,000 nodes, participants or other elements (`MF3002`), 5,000 sequence messages and notes (`MF3009`), 10,000 class or ER members (`MF3010`), subgraphs or blocks nested 64 deep (`MF3007`) or 1,000 of them (`MF3008`). |
| Work | a very large or very dense diagram | Not supported | Each render may do 1,000,000 units of work, counted the same on every device; past that it fails with `MF3004`. `Merfolk.validate` warns past a quarter of it (`MF5003`). Mermaid has no such limit. |
| A diagram too large to lay out | more than 100,000 nodes, subgraphs and edges together | Not supported | Error `MF3006` when the scene is made: the most merfolk's layout takes. The default limits above stop a diagram long before this, so it is met only when an app raises them. The same code is given for a label or a size that would measure more than 1,000,000 points. Mermaid has no such limit. |
| A render that runs too long on the device | a render still working after 30 seconds | Not supported | The views stop a render after 30 seconds of its thread's CPU time, whatever the work budget, with error `MF3014`, and draw nothing; the next attach tries again. It means work the budget did not count, which is a bug in merfolk; `Merfolk.validate` and `merfolk check` never give it, since the core reads no clock ([`MF3014`](../../conformance/diagnostics.md#mf3014)). Mermaid has no such limit. |
| Optional layout work in a dense diagram | a large flowchart with many crossing edges | Drawn differently | The layout's tidying (Pele's crossing-reduction sweeps, and the phone fit's layouts after the first) may use half of what is left of the work budget; past that it stops, and the diagram is drawn with the best layout found by then, with information `MF3013`. Mermaid has no such limit, so its layout of the same source may be tidier. Why: deliberate, so a dense diagram is drawn rather than failed ([`MF3013`](../../conformance/diagnostics.md#mf3013)). |

Two more codes end a render with nothing drawn, for any type: `MF3005` when the app cancels the render (its `Control`'s `cancel()`), and `MF9001`, an internal error in merfolk, which is a bug (the entry point catches it, so it never reaches the app). See [the diagnostic codes](../../conformance/diagnostics.md#mf3005).
