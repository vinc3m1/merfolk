# Sequence diagrams: what merfolk supports

Every feature of Mermaid's sequence diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:02-08:00
- **Revised**: 2026-12-09T02:24-08:00 (review fixes: what happens at a phone's width, the arrows the golden images show, the word `end` in quotes or brackets, keywords in any case, stray block keywords, names with spaces, the activation colours, the CSS classes by name)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 403 sources, 395 accepted and 8 rejected)
- **Revised**: 2026-12-24T19:35-08:00 (`MF2009` for a participant's icon)

| | |
|---|---|
| What it is | Messages passed between participants, in time order from top to bottom. |
| Starts with | `sequenceDiagram` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [403 of 403](../../conformance/fixtures/mermaid-sequence/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (395 accepted, 8 rejected), and on the 395 it reads the same diagram: the same participants, types, aliases, boxes, messages, arrows, notes, blocks, activations, numbering, created and destroyed participants, links, titles and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's sequence database holds none, so a source's `mirrorActors`, `wrap` or theme is not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images and a one-off side-by-side audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions follow Mermaid's own sequence layout, ported number for number, so they match Mermaid's given the same text sizes; text is in the app's font, so sizes differ a little. In a view of fixed width merfolk leaves out the bottom row of participants, and wraps labels and moves participants closer when the diagram is too wide ([below](#at-a-phones-width)). |
| Drawn differently | Character codes and `#59;` (drawn as written); `title`, `title:` and the frontmatter title; a participant type Mermaid does not know; math (drawn as written); a word longer than the wrapping width; and at a phone's width the bottom row of participants left out, the participant row pinned, labels wrapped, participants closer together, and the diagram as a list. |
| Data only | `link` and `links`: read into the parsed diagram; the link menus are not drawn, and tap events do not carry them yet. |
| Ignored | The previous appearance (`theme`, `look`), line width and shadow, the actor, note and message font settings, `forceMenus`, `arrowMarkerAbsolute`, `useMaxWidth`, `theme` and `look` in the `sequence:` section, and a participant's `properties` and `details`. |
| Not supported | Participant data with YAML anchors, aliases or tags (strict mode rejects it, Mermaid does not); CSS classes and a stylesheet; settings from the web page (`mermaid.sequenceConfig`, `mermaid.initialize`); more than 5,000 messages and notes, 2,000 participants or 1,000 blocks and boxes, or blocks nested 64 deep (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/sequenceDiagram.html) · [merfolk's sequence design](../design/2026-11-22-sequence-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#sequence-diagrams) |

The tables follow the headings of Mermaid 12.2.0's sequence diagram page, then list [every sequence setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `sequenceDiagram` | Supported | merfolk's one look, neo-lite, is this appearance: each participant takes its colour from the `redux-color` palette by its position, with the `neo` look's shapes, strokes and shadows. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |
| The previous appearance | `config:` `theme: default`, `look: classic` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([why](../differences-from-mermaid.md#one-look)). |

## Participants

| Feature | Example | Status | Details |
|---|---|---|---|
| Participants named by messages | `Alice->>Bob: Hi` | Supported | Drawn left to right in order of first mention. |
| Declared participants, to set the order | `participant Bob` | Supported | |
| The word `end` as a participant | `end->>B: x` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). The word is fine inside message text. |
| `end` in quotes or brackets | `A->>"end": x`, `A->>{end}: x`, `participant [end]` | Supported | Mermaid's page suggests this to use the word as a name. The quotes or brackets are part of the name, in Mermaid and in merfolk, so `"end"` is what is drawn. Mermaid's page also suggests `(end)`, but Mermaid rejects `A->>(end): x`, and so does merfolk (`MF1003`). |

## Participant types

Mermaid's page has a heading for each of these.

| Feature | Example | Status | Details |
|---|---|---|---|
| Actor (stick figure) | `actor Alice` | Supported | |
| Actor, by participant data | `participant A@{ "type": "actor" }` | Supported | |
| Boundary | `participant A@{ "type": "boundary" }` | Supported | |
| Control | `participant A@{ "type": "control" }` | Supported | Its arrowhead is drawn at Mermaid's size and angle. |
| Entity | `participant A@{ "type": "entity" }` | Supported | |
| Database | `participant A@{ "type": "database" }` | Supported | |
| Collections | `participant A@{ "type": "collections" }` | Supported | |
| Queue | `participant A@{ "type": "queue" }` | Supported | |
| Participant data without quotes (YAML) | `participant D@{ type: database }` | Supported | Read with the same YAML reader as flowchart shape data. |
| Participant data with YAML anchors, aliases or tags | `participant D@{ type: &a database }` | Not supported | Warning `MF2004`: the views skip the declaration (the participant is still drawn, as a plain box, if a message names it), and strict mode rejects the source although Mermaid accepts it. Why: not yet ([YAML merfolk does not read](../differences-from-mermaid.md#yaml-merfolk-does-not-read)). |
| Participant data Mermaid cannot read | `participant A@{ "type": "x", "type": "y" }` | Supported | Mermaid rejects it, and so does merfolk (`MF1105`). |

## Aliases

| Feature | Example | Status | Details |
|---|---|---|---|
| Alias with `as` | `participant A as Alice` | Supported | `A` in the source, "Alice" drawn. |
| Alias with a participant type | `participant API@{ "type": "boundary" } as Public API` | Supported | Also with `actor`. |
| Alias inside participant data | `participant API@{ "alias": "Public API" }` | Supported | |
| Both aliases: `as` wins | `participant A@{ "alias": "Inner" } as Outer` | Supported | "Outer" is drawn, as in Mermaid. |

## Actor creation and destruction

| Feature | Example | Status | Details |
|---|---|---|---|
| Create a participant with a message | `create participant Carl` then `Alice->>Carl: Hi` | Supported | The participant is drawn where the message creates it. |
| Create an actor, with an alias | `create actor D as Donald` | Supported | |
| Destroy a participant | `destroy Carl` then `Alice-xCarl: bye` | Supported | Its lifeline ends with a cross at the message. |
| Creating a participant that already exists | `create participant Bob` after `Alice->>Bob` | Supported | Mermaid rejects it, and so does merfolk (`MF1102`). |
| A `create` or `destroy` not followed by its message | `create participant Carl` then `Alice->>Bob: Hi` | Supported | Mermaid rejects it, and so does merfolk (`MF1103`). |

## Grouping / Box

| Feature | Example | Status | Details |
|---|---|---|---|
| Box with a colour name and a label | `box Purple Alice & John` … `end` | Supported | Drawn behind its participants, with the label at the top. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| Box with a label only | `box Another Group` … `end` | Supported | No fill, as in Mermaid. |
| Box colour as `rgb()`, `rgba()`, `hsl()` or `hsla()` | `box rgb(33,66,99) Team` | Supported | A colour is recognised as CSS recognises it, as Mermaid checks it. |
| Transparent box whose label is a colour name | `box transparent Aqua` | Supported | |
| Box colour as `#hex` | `box #ff0000 Red` | Supported | As in Mermaid, `#` starts a comment here, so the box has no colour and no label. Mermaid's page warns about this. |
| A participant in two boxes | `box One` … `participant A` … `end`, then again in `box Two` | Supported | Mermaid rejects it, and so does merfolk (`MF1104`). |
| A message inside a box | `box One` … `A->>B: x` … `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`: only participants can be declared inside a box). |

## Messages

| Feature | Example | Status | Details |
|---|---|---|---|
| A message | `Alice->>Bob: Hello` | Supported | |
| A message with empty text | `Alice->>Bob:` | Supported | |
| A message without `:` | `Alice->>Bob` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A message to oneself | `Bob->>Bob: think` | Supported | Drawn as Mermaid's loop back to the same lifeline. |
| Participant names with spaces or dashes | `Web App->>my-db: x` | Supported | The name runs up to the arrow, spaces and dashes included, as in Mermaid: this message is between `Web App` and `my-db`. |

### Arrow types

Mermaid's page lists ten standard arrows and sixteen half arrows. Each is drawn with Mermaid's line and head. The golden images show the ten standard arrows and the eight solid half arrows; the eight dotted half arrows draw the same heads on a dotted line, and no golden image shows them yet.

| Feature | Example | Status | Details |
|---|---|---|---|
| Solid line, no head | `A->B: x` | Supported | |
| Dotted line, no head | `A-->B: x` | Supported | |
| Solid line, arrowhead | `A->>B: x` | Supported | |
| Dotted line, arrowhead | `A-->>B: x` | Supported | |
| Solid line, heads at both ends | `A<<->>B: x` | Supported | |
| Dotted line, heads at both ends | `A<<-->>B: x` | Supported | |
| Solid line, cross | `A-xB: x` | Supported | |
| Dotted line, cross | `A--xB: x` | Supported | |
| Solid line, open arrow (async) | `A-)B: x` | Supported | |
| Dotted line, open arrow (async) | `A--)B: x` | Supported | |
| Top half arrowhead, solid and dotted | `A-\|\B: x`, `A--\|\B: x` | Supported | |
| Bottom half arrowhead, solid and dotted | `A-\|/B: x`, `A--\|/B: x` | Supported | |
| Reverse top half arrowhead, solid and dotted | `A/\|-B: x`, `A/\|--B: x` | Supported | |
| Reverse bottom half arrowhead, solid and dotted | `A\\|-B: x`, `A\\|--B: x` | Supported | Mermaid's page lists this pair as `\\-` and `\\--` by mistake; those are the stick heads below. |
| Top stick half arrowhead, solid and dotted | `A-\\B: x`, `A--\\B: x` | Supported | |
| Bottom stick half arrowhead, solid and dotted | `A-//B: x`, `A--//B: x` | Supported | |
| Reverse top stick half arrowhead, solid and dotted | `A//-B: x`, `A//--B: x` | Supported | |
| Reverse bottom stick half arrowhead, solid and dotted | `A\\-B: x`, `A\\--B: x` | Supported | |

## Central connections

| Feature | Example | Status | Details |
|---|---|---|---|
| Connection to the middle of the receiver's lifeline | `Alice->>()John: Hello` | Supported | Drawn with Mermaid's small circle. |
| Connection from the middle of the sender's lifeline | `Alice()->>John: Hello` | Supported | |
| Both ends central | `John()->>()Alice: Great!` | Supported | |

## Activations

| Feature | Example | Status | Details |
|---|---|---|---|
| `activate` and `deactivate` | `activate John` … `deactivate John` | Supported | |
| Shorthand on a message | `Alice->>+John: Hi`, `John-->>-Alice: Hi` | Supported | |
| Stacked activations | two `->>+` to the same participant | Supported | Each one drawn offset from the last, in the participant's colour. |
| Deactivating a participant that is not active | `deactivate John` with no activation open | Supported | Mermaid rejects it, and so does merfolk (`MF1101`). |

## Notes

| Feature | Example | Status | Details |
|---|---|---|---|
| Note to the right | `Note right of John: Text` | Supported | |
| Note to the left | `Note left of John: Text` | Supported | |
| Note over one participant | `Note over John: Text` | Supported | |
| Note over two participants | `Note over Alice,John: Text` | Supported | Named right to left (`Note over John,Alice` with Alice drawn first), Mermaid makes no room for the text and lets it run out of the note; merfolk draws the same as written, and wraps it to fit at a phone's width. |

## Line breaks

| Feature | Example | Status | Details |
|---|---|---|---|
| Line break in a message | `Alice->John: Hello,<br/>how are you?` | Supported | `<br>`, `<br/>` and `<br />`, in any case. |
| Line break in a note | `Note over Alice,John: One<br/>two` | Supported | |
| Line break in a participant's name, through an alias | `participant A as Alice<br/>Johnson` | Supported | |

## Loops

| Feature | Example | Status | Details |
|---|---|---|---|
| `loop` | `loop Every minute` … `end` | Supported | Framed, with the label in brackets, as Mermaid draws it. |
| A block left open at the end | `loop forever` with no `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). While a diagram streams in, merfolk draws an open block as if closed. |
| An empty block | `loop` then `end` | Supported | Mermaid's layout gives an empty block no size (its arithmetic makes NaN); merfolk draws nothing for it. |
| An `end` that closes nothing | `A->>B: x` then `end` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'end' does not close a block or a box"). |

## Alt

| Feature | Example | Status | Details |
|---|---|---|---|
| `alt` with `else` | `alt is sick` … `else is well` … `end` | Supported | Each branch is its own screen-reader element, read with its condition. |
| `opt` | `opt Extra response` … `end` | Supported | |
| `else` outside an `alt` | `else nope` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Parallel

| Feature | Example | Status | Details |
|---|---|---|---|
| `par` with `and` | `par Alice to Bob` … `and Alice to John` … `end` | Supported | |
| Nested `par` | a `par` inside an `and` | Supported | |
| `and` outside a `par` | `and y` with no `par` open, or inside an `alt` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'and' only belongs in a 'par' block"). |

## Critical region

| Feature | Example | Status | Details |
|---|---|---|---|
| `critical` with `option` | `critical Connect` … `option Timeout` … `end` | Supported | |
| `critical` without options | `critical Connect` … `end` | Supported | |
| `option` outside a `critical` | `option y` with no `critical` open, or inside a `loop` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'option' only belongs in a 'critical' block"). |

## Break

| Feature | Example | Status | Details |
|---|---|---|---|
| `break` | `break when it fails` … `end` | Supported | |

## Background highlighting

| Feature | Example | Status | Details |
|---|---|---|---|
| `rect` with `rgb()` | `rect rgb(191, 223, 255)` … `end` | Supported | Drawn behind the messages it holds. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `rect` with `rgba()` | `rect rgba(0, 0, 255, .1)` … `end` | Supported | |
| Nested `rect` | a `rect` inside a `rect` | Supported | The inner one on top. |
| `rect` with a colour name | `rect pink` … `end` | Supported | |
| `rect` with no colour, or with `#hex` | `rect` … `end`, `rect #ff0000` … `end` | Supported | `#` starts a comment, so neither has a colour; both are filled with `rectBkgColor` (else `actorBkg`), as Mermaid fills them. |

## Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment | `%% this is a comment` | Supported | |

## Entity codes to escape characters

| Feature | Example | Status | Details |
|---|---|---|---|
| Character codes by number or name | `A->>B: I #9829; you #infin; times` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| `#59;` for a semicolon in text | `A->>B: a#59; b` | Drawn differently | Read as one message, as in Mermaid (a bare `;` ends the statement), but drawn as `a#59; b`. Same reason as above. |

## sequenceNumbers

| Feature | Example | Status | Details |
|---|---|---|---|
| `autonumber` | `autonumber` | Supported | Each message gets its number in a circle, as Mermaid draws it. |
| Numbering from the settings | `config:` `sequence:` `showSequenceNumbers: true` | Supported | |
| A start value | `autonumber 10` | Supported | |
| A start value and a step | `autonumber 1.5 0.25` | Supported | Decimals are written as JavaScript writes them. |

## Actor menus

| Feature | Example | Status | Details |
|---|---|---|---|
| `link` | `link Alice: Dashboard @ https://dashboard.example.com/alice` | Data only | No popup menu is drawn, and a tap on the participant does not carry the links yet. The links are in the parsed diagram, in order: `SequenceModel.participants[i].links`, name and URL, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). URLs are kept as Mermaid's database keeps them, a `javascript:` one too, so open only the schemes you mean to ([README](../../README.md#links-in-diagrams-open-them-yourself-carefully)). Why: merfolk never opens a link itself (deliberate); tap events carrying them: not yet ([links and link menus](../differences-from-mermaid.md#links-click-and-link-menus)). |
| `links` with JSON | `links Alice: {"Dashboard": "https://…", "Wiki": "https://…"}` | Data only | As `link`. Values that are not text are kept for comparison with Mermaid but not handed to the app. A value nested more than 64 levels deep is ignored with warning `MF2103` (Mermaid keeps it). |

## Styling

| Feature | Example | Status | Details |
|---|---|---|---|
| CSS classes and a stylesheet: `actor`, `actor-top`, `actor-bottom`, `text.actor`, `text.actor-box`, `text.actor-man`, `actor-line`, `messageLine0`, `messageLine1`, `messageText`, `labelBox`, `labelText`, `loopText`, `loopLine`, `note`, `noteText` | `.actor { fill: #ececff; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `themeVariables`, below, or from the app ([theming guide](../theming.md)). |
| Colours through `themeVariables` | `themeVariables:` `actorBkg: '#ffcc00'` | Supported | merfolk reads `actorBkg`, `actorBorder`, `actorTextColor`, `actorLineColor`, `signalColor`, `signalTextColor`, `noteBkgColor`, `noteBorderColor`, `noteTextColor`, `labelBoxBkgColor`, `labelBoxBorderColor`, `labelTextColor`, `loopTextColor`, `sequenceNumberColor` and `rectBkgColor`, and the palette each participant's colour comes from. A value that is not a colour is ignored with warning `MF4001`. |
| Activation colours | `themeVariables:` `activationBkgColor: '#ff0000'` | Supported | No note. `activationBkgColor` and `activationBorderColor` are accepted and change nothing: an activation takes its fill and border from its participant's palette colour. Mermaid 12.2.0's default theme (`redux-color`) does the same and ignores them too; they take effect in Mermaid only under its other themes (`redux`, `default`, `dark` and the rest), which merfolk does not draw ([one look](../differences-from-mermaid.md#one-look)). |
| Line width and shadow | `themeVariables:` `strokeWidth: 3`, `dropShadow: none` | Ignored | No note. Mermaid's sequence stylesheet reads them for the participant boxes' border width and the `neo` look's shadow; merfolk draws its own widths and shadow. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings from the web page (`mermaid.sequenceConfig`, `mermaid.initialize`) | `mermaid.initialize({ sequence: { mirrorActors: false } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive ([settings](#settings)); the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Settings

Every key of the `sequence:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `sequence:` …) or a directive (`%%{init: {"sequence": {…}}}%%`). A number outside the range merfolk takes (widths and heights 0 to 10,000; margins and gaps 0 to 1,000) is moved to the nearer end, with warning `MF2008`; a value of the wrong kind is ignored with info `MF2008`.

| Feature | Example | Status | Details |
|---|---|---|---|
| `mirrorActors` | `mirrorActors: false` | Supported | `false` drops the row of participants at the bottom. merfolk's views drop it anyway, whatever the setting, in every view of fixed width; `true` keeps it only with `MermaidAdaptation.AS_AUTHORED` or in a view that can grow sideways ([below](#at-a-phones-width)). |
| `showSequenceNumbers` | `showSequenceNumbers: true` | Supported | As `autonumber`. |
| `rightAngles` | `rightAngles: true` | Supported | Messages to oneself drawn with square corners. |
| `hideUnusedParticipants` | `hideUnusedParticipants: true` | Supported | Participants no message, note or activation names are left out. |
| `wrap` | `wrap: true` | Supported | Messages, notes and participant names wrap at the participant width. Only `true` turns it on, as in Mermaid. The top-level `wrap` and `%%{wrap}%%` do the same ([below](#not-in-mermaids-docs)). |
| `wrapPadding` | `wrapPadding: 20` | Supported | |
| `width` | `width: 200` | Supported | A participant's width. |
| `height` | `height: 80` | Supported | A participant's height. |
| `actorMargin` | `actorMargin: 80` | Supported | |
| `activationWidth` | `activationWidth: 20` | Supported | |
| `diagramMarginX` | `diagramMarginX: 20` | Supported | |
| `diagramMarginY` | `diagramMarginY: 20` | Supported | |
| `boxMargin` | `boxMargin: 20` | Supported | |
| `boxTextMargin` | `boxTextMargin: 8` | Supported | |
| `noteMargin` | `noteMargin: 20` | Supported | |
| `messageMargin` | `messageMargin: 50` | Supported | Read with no note. Mermaid 12.2.0's sequence renderer does not use it, so it changes nothing in either. |
| `bottomMarginAdj` | `bottomMarginAdj: 5` | Supported | |
| `labelBoxWidth` | `labelBoxWidth: 80` | Supported | The width of a block's label tab. |
| `labelBoxHeight` | `labelBoxHeight: 30` | Supported | |
| `messageAlign` | `messageAlign: left` | Supported | `left`, `center` or `right`; another value is ignored with info `MF2008`. |
| `noteAlign` | `noteAlign: left` | Supported | As `messageAlign`. |
| `actorFontSize`, `actorFontFamily`, `actorFontWeight` | `actorFontSize: 20` | Ignored | Info `MF2008` ("the host sets the font"). Participant, note and message text are all at the app's base size, as Mermaid draws all three at its top-level `fontSize` (16). Why: deliberate, the app sets fonts ([fonts](../differences-from-mermaid.md#fonts)). |
| `noteFontSize`, `noteFontFamily`, `noteFontWeight` | `noteFontSize: 20` | Ignored | As the actor font keys. |
| `messageFontSize`, `messageFontFamily`, `messageFontWeight` | `messageFontSize: 20` | Ignored | As the actor font keys. |
| `actorFont`, `noteFont`, `messageFont` | `messageFont: {}` | Ignored | Info `MF2008`. In Mermaid these are functions it builds from the font keys, not settings a diagram sets. |
| `forceMenus` | `forceMenus: true` | Ignored | Info `MF2008`. Mermaid then shows link menus open; merfolk draws no menus ([actor menus](#actor-menus)). |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's sequence renderer has one layout too, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its sequence page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title Ordering` | Drawn differently | merfolk centres the title over the diagram; Mermaid starts it at half the diagram's width less twice `diagramMarginX`, left of centre. |
| `title:` (the older form) | `title: Ordering` | Drawn differently | As `title`. |
| A frontmatter title | `---` `title: Ordering` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle` or `title`. Mermaid draws it as it draws `title`. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `accTitle` and `accDescr` | `accTitle: Checkout` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). |
| A description over several lines | `accDescr {` … `}` | Supported | |
| `#` comments | `# a comment` | Supported | In a sequence diagram `#` starts a comment, as in Mermaid. |
| Keywords in any case | `PARTICIPANT A`, `NOTE RIGHT OF A: hi`, `LOOP x` … `END` | Supported | Every keyword after the header, as in Mermaid's grammar. The header itself must be written `sequenceDiagram`: Mermaid rejects `SEQUENCEDIAGRAM`, and so does merfolk (`MF1001`, with a hint). |
| `;` between statements | `A->>B: one; B->>A: two` | Supported | Also right after the header: `sequenceDiagram; A->>B: x`. |
| `par_over` | `par_over Together` … `and` … `end` | Supported | Drawn as a `par` block, as Mermaid draws it. |
| `autonumber off` | `autonumber off` | Supported | Messages after it are not numbered. |
| `wrap:` and `nowrap:` before a text | `A->>B: wrap: a long message` | Supported | Turn wrapping on or off for that one message, note, block label or box label. |
| `%%{wrap}%%` and a top-level `wrap` | `%%{wrap}%%` | Supported | Turn wrapping on for every message, note and participant, as in Mermaid. |
| `properties` | `properties Alice: {"class": "svc", "icon": "https://…/i.png"}` | Ignored | `Merfolk.validate` (and `merfolk check`) warns with `MF2009` for the icon, where Mermaid draws one (a box, a stack or a queue; not a stick figure or the other drawn types); the views draw without a word. No note for the class. Read as Mermaid reads it, but merfolk does nothing with it: Mermaid draws the `icon` image in the participant's corner and gives it the `class` as a CSS class; merfolk draws no images and has no CSS. Why: not yet for icons ([icons and images](common.md#icons-and-images)); CSS is deliberate. |
| `details` | `details Alice: menu-id` | Ignored | Info `MF2102`. Mermaid reads that menu from an element of the web page it draws in; there is no web page. |
| A participant type Mermaid does not know | `participant D@{ "type": "printer" }` | Drawn differently | merfolk draws an ordinary participant box. Mermaid draws nothing for it: no box and no lifeline. |
| A stray `<`, `>` or `)` at a statement's start | `< A->>B: x` | Supported | Mermaid skips the character; merfolk does too, with warning `MF2101`. |
| HTML other than `<br>` | `A->>B: <b>bold</b>` | Supported | Drawn as written, tags and all, as Mermaid's sequence renderer draws it. |
| Markdown | ``A->>B: `**bold**` `` | Supported | Drawn as written, as in Mermaid: sequence text is not Markdown. |
| Math | `A->>B: $$x^2$$` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| A word longer than the wrapping width | `A->>B: wrap: https://example.com/a/very/long/path` | Drawn differently | Mermaid breaks it with hyphens; on a device merfolk breaks it where the platform's line breaker allows (after the slashes of a URL), without hyphens. Why: deliberate ([visual audit](../research/2026-11-22-visual-audit.md), row 28). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the steps it took (`hideFooter`, `wrapLabels`, `compactSpacing`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The bottom row of participants is left out | any diagram, in a view of fixed width | Drawn differently | `hideFooter`. Taken in every such view, whatever the diagram's width, even when it already fits, as if the source set `mirrorActors: false`. The view keeps the top row in sight instead (next row). |
| The participant row stays pinned | a long diagram in a scrolling list | Drawn differently | Not one of the steps: every sequence diagram has it, with `AS_AUTHORED` too. When the participant row scrolls out of sight, the view draws it again at the top of what is visible. An Android `MermaidView` hosted inside Compose does not pin it; `Mermaid()` does. |
| Labels wrap | long messages, in a narrow view | Drawn differently | `wrapLabels`, taken only when the diagram is too wide to read at the view's width, or a note's text runs out of its note; kept when it makes the diagram narrower, and always when a note's text ran out: messages, notes and names wrap at the participant width, never splitting a word, and block labels wrap at least a participant wide. |
| Participants closer together | many participants, in a narrow view | Drawn differently | `compactSpacing`, taken only when the diagram is still too wide after `wrapLabels`, and kept only when it makes the diagram narrower: participants 100 wide and 20 apart (Mermaid's defaults are 150 and 50). |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Drawn differently | Only when the app asks: participants as chips, one row per message (`Alice → Bob: Hello`), notes and blocks as indented rows. |

## Limits

Mermaid has no size limits on a sequence diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 5,000 messages and notes | 5,001 `A->B: x` lines | Not supported | Error `MF3009`. |
| More than 2,000 participants | 2,001 `participant` lines | Not supported | Error `MF3002`. |
| Blocks nested more than 64 deep | 65 `loop` lines, then their `end`s | Not supported | Error `MF3007`. |
| More than 1,000 blocks and boxes | 1,001 `loop` … `end` blocks | Not supported | Error `MF3008`. |
