# State diagrams: what merfolk supports

Every feature of Mermaid's state diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:38-08:00

| | |
|---|---|
| What it is | States and the transitions between them: start and end states, composite states with states inside, concurrent regions, forks, joins, choices and notes. |
| Starts with | `stateDiagram-v2` or `stateDiagram`. They are the same diagram: Mermaid 12.2.0 reads and draws both alike, though its page still calls `stateDiagram` the older renderer. |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [305 of 305](../../conformance/fixtures/mermaid-state/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (301 accepted, 4 rejected), and on the 301 it reads the same diagram: the same states, labels and descriptions, start and end states, forks, joins and choices, composite states and their regions, which composite each state is in, notes and their sides, transitions and their labels, `classDef`, `class`, `:::` and `style`, `click` links, the direction and the accessibility text, as Mermaid's database hands them to its renderer. No settings are compared (Mermaid's state database holds none), and neither is the frontmatter title (Mermaid's recording of a state diagram does not keep it). This checks reading only. Drawing is checked against merfolk's own golden images (three state diagrams) and a one-off side-by-side audit of eight (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Where it is drawn differently | merfolk places states with its own layered layout, a port of Pele's, not with ELK, Mermaid 12.2.0's default for state diagrams, so positions differ and transitions are curves where ELK draws square bends. States are as wide as their text, where Mermaid gives every state at least 120 for its text. State names are in 14-point text in both; descriptions, transition labels and notes are 12-point in merfolk and 14 in Mermaid. Composite states are tinted all over, regions sit side by side, notes are folded paper beside their state, and loops, fork bars and the end state look a little different; each row below says how. |
| Not supported or not drawn | `click` links are not opened (the tap event carries them); none of the `state:` settings is used; the state-specific theme variables (`stateBkg`, `transitionColor`, `noteBkgColor` and the like) change nothing; CSS properties other than the eight merfolk draws, and stylesheets, have no effect; HTML, entity codes and math in labels are drawn as written; the frontmatter title is not drawn. |
| More | [Mermaid's page](https://mermaid.js.org/syntax/stateDiagram.html) · [merfolk's state diagram notes](../../conformance/README.md#state-diagrams) (there is no separate design document; the parser, layout and scene choices are listed there) · [the diagram families design](../design/2026-11-22-diagram-families.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#state-diagrams) |

The tables follow the headings of Mermaid 12.2.0's state diagram page, then list [every state setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `stateDiagram-v2` | Supported | merfolk's one look, neo-lite, is this appearance: rounded white states with a soft shadow, composite states in the `redux-color` palette's colours in the order they come, black transitions with Mermaid's barbed arrowhead and labels on a grey patch. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). Where a part is drawn differently, its row below says how. |
| Mermaid 12's default layout, ELK | any state diagram | Drawn differently | merfolk lays every state diagram out with its own layered layout, a port of Pele's, not ELK: the same states, transitions and nesting, in other places, with curved transitions where ELK draws square bends. Why: deliberate; ELK's licence and size ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark, with its own layout ([one look](../differences-from-mermaid.md#one-look)). |
| The previous appearance for state diagrams alone, from the web page | `mermaid.initialize({ layout: 'dagre', state: { theme: 'default', look: 'classic' } })` | Not supported | An app has no merfolk call that sets Mermaid's settings for every diagram; the same keys in a diagram's own `config:` `state:` are ignored with `MF2008` ([settings](#settings)). Why: not built; no decision records it. |

## States

| Feature | Example | Status | Details |
|---|---|---|---|
| A state named by its id | `stateId` | Supported | A box with the id in it. |
| A description with `state … as` | `state "This is a state description" as s2` | Supported | The description is drawn; `s2` names the state in the source. |
| A description with `id : text` | `s2 : This is a state description` | Supported | |
| More than one description | `s2 : one` then `s2 : two` | Drawn differently | As in Mermaid, the first is the state's title, above a line, and the others are listed below the line. merfolk draws the ones below the line in 12-point text, Mermaid in 14. Why: deliberate, Pele's text sizes ([visual audit](../research/2026-11-22-visual-audit.md), row 19). |
| A long name or description | `A : This is a rather long state description that should wrap` | Drawn differently | Wrapped: merfolk wraps at 200 points, Mermaid at 120 (its `wrappingWidth`), so merfolk's lines are longer and its box wider. `markdownAutoWrap: false` keeps the text on the lines written ([common features](common.md#settings)). Why: Pele's width; the `wrappingWidth` setting is not read ([settings](#settings)). |

## Transitions

| Feature | Example | Status | Details |
|---|---|---|---|
| A transition | `s1 --> s2` | Supported | A state named only by a transition is made by it, as in Mermaid. |
| A transition with text | `s1 --> s2: A transition` | Drawn differently | The text sits on the line on a grey patch, as in Mermaid, but in 12-point text where Mermaid's is 14. Why: deliberate, Pele's text sizes ([visual audit](../research/2026-11-22-visual-audit.md), row 19). |
| Two transitions between the same states | `A --> B: one` and `A --> B: two` | Supported | Each drawn as its own line with its own text. |
| Any arrow other than `-->` | `s1 -> s2`, `s1 <-- s2` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A transition from a state to itself | `A --> A: retry` | Drawn differently | merfolk draws a loop out of the state's side and back, its text beside it. Mermaid 12.2.0's default layout draws a short hook at the state's left edge, its text before it. Why: deliberate, merfolk's layout ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |

## Start and End

| Feature | Example | Status | Details |
|---|---|---|---|
| Start state | `[*] --> s1` | Supported | A filled circle. |
| End state | `s1 --> [*]` | Drawn differently | A ring with a dot in it. merfolk draws the ring and dot in the line colour (black), the ring a radius of 8; Mermaid draws them in the node border colour (a dark blue-grey), the ring a radius of 7. Why: not yet ([visual audit](../research/2026-11-22-visual-audit.md), row 15). |
| Several `[*]` in one place | `[*] --> A` and `[*] --> B` | Supported | One start state with a transition to each, as in Mermaid; the same for end states. |
| Start and end states inside a composite state | `state A {` `[*] --> a` `}` | Supported | Each composite state, and each of its regions, has its own start and end states. |

## Composite states

| Feature | Example | Status | Details |
|---|---|---|---|
| A composite state | `state First {` … `}` | Drawn differently | The states inside are drawn in a rounded box with the name in a title bar, in the next colour of the `redux-color` palette, as in Mermaid. merfolk tints the whole box in the palette's pale colour; Mermaid tints only the title bar and leaves the body white (light grey inside another composite state). Why: merfolk draws composite states as Pele does; no decision records this difference. |
| Its name on a separate line | `NamedComposite: Another Composite` then `state NamedComposite {` … `}` | Supported | The description is the box's title. |
| Composite states inside composite states | `state First {` `state Second {` … `}` `}` | Supported | Each in the next palette colour. |
| Transitions between composite states | `First --> Second` | Supported | Drawn to and from the boxes' edges. |
| A transition between a state and the composite state around it | `state A {` `a` `}` then `A --> a` | Supported | Drawn from the box's edge to the state inside. |
| Transitions between states of different composite states | `a1 --> b1`, with `a1` inside `A` and `b1` inside `B` | Supported | Mermaid's page says this cannot be done, but Mermaid 12.2.0 accepts it and keeps the transition, and merfolk draws it from one box into the other. |
| A state named inside two composite states | `x` inside `state A {` … `}` and again inside `state B {` … `}` | Supported | One state, drawn in the last composite state that names it, as in Mermaid. |
| A composite state name with a space | `state Two Words {` | Supported | Mermaid rejects it, and so does merfolk (`MF1201`). Write `state "Two Words" as TW {` instead. |
| A composite state with more than one description | `A : one`, `A : two`, then `state A {` … `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1202`). The views draw the first description as the title. |
| A composite state that is never closed | `state A {` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views close it at the end and draw what is inside. |

## Choice

| Feature | Example | Status | Details |
|---|---|---|---|
| `<<choice>>` | `state if_state <<choice>>` | Supported | A small diamond, its transitions out labelled with their conditions. |

## Forks

| Feature | Example | Status | Details |
|---|---|---|---|
| `<<fork>>` and `<<join>>` | `state fork_state <<fork>>`, `state join_state <<join>>` | Drawn differently | A black bar across the flow, as in Mermaid. merfolk's bar is 8 thick and as long as the transitions meeting it need (40 for each, plus 16, between 72 and 320); Mermaid's is 10 thick and 70 long. Why: merfolk draws Pele's sizes; no decision records this difference. |

## Notes

| Feature | Example | Status | Details |
|---|---|---|---|
| A note over several lines | `note right of State1` … `end note` | Drawn differently | merfolk draws the note on the side it names, joined to its state by a dotted line, as pale yellow paper with a folded corner and a yellow border, in 12-point text. Mermaid draws a yellow box with a dark border and no fold, in 14-point text, and its default layout often puts the note above or below its state rather than beside it. Why: the colours not yet ([visual audit](../research/2026-11-22-visual-audit.md), row 14); the place is merfolk's layout (deliberate). |
| A note on one line | `note left of State2 : This is the note to the left.` | Drawn differently | As above. |
| A note on a composite state | `note left of Inner : inside` | Drawn differently | As above, beside the composite state's box. |
| A note that is never closed | `note right of A` with no `end note` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views leave the note out. |

## Concurrency

| Feature | Example | Status | Details |
|---|---|---|---|
| Regions separated by `--` | `--` between two groups of states inside `state Active {` … `}` | Drawn differently | merfolk draws the regions next to each other inside the composite state, in the order written, with dashed lines in the composite's colour between them. Mermaid 12.2.0 draws each region as a dashed box of its own, arranged in a grid, not always in the order written. Why: deliberate, merfolk's layout ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `--` outside a composite state | `A --> B` then `--` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Setting the direction of the diagram

| Feature | Example | Status | Details |
|---|---|---|---|
| The diagram's direction | `direction LR` | Supported | `TB` (the default), `BT`, `LR` and `RL`. At a phone's width a diagram running across may be turned to run down ([below](#at-a-phones-width)). |
| A composite state's own direction | `state B {` `direction LR` … `}` | Supported | The states inside are laid out in that direction. |

## Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment on its own line | `%% this is a comment` | Supported | |
| `%%` comment after a statement | `Moving --> Still %% another comment` | Supported | |

## Styling with classDefs

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` | `classDef badBadEvent fill:#f00,color:white,font-weight:bold,stroke-width:2px,stroke:yellow` | Supported | merfolk draws `fill`, `stroke`, `color` (the text), `stroke-width`, `stroke-dasharray`, `font-weight`, `font-style` and `font-size` (up to 200 px). A value it cannot use is ignored, with warning `MF4002`. |
| A `;` at the end of a `classDef` | `classDef movement font-style:italic;` | Supported | Drawn as without the `;`, as Mermaid's own example on its page is. But merfolk wrongly warns `MF4002` that `italic;` is not a font style, for every property but `fill` and `stroke` written so, though it applies the value; `merfolk check` then reports the diagram as drawing with warnings. Leave the `;` out to avoid the warning. |
| Other CSS properties | `classDef faded opacity:0.5` | Not supported | Ignored with no note. Mermaid applies them as CSS. Why: merfolk draws natively, without CSS; which more to draw is an open question ([smaller differences](../differences-from-mermaid.md#smaller-differences)). |
| Mermaid's CSS classes and a stylesheet: `statediagram-state`, `statediagram-cluster`, `statediagram-cluster-alt`, `statediagram-note`, `transition`, `note-edge`, `stateGroup`, `edgeLabel`, `divider` | `themeCSS: '.statediagram-state rect { fill: pink }'` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `classDef`, `style`, `themeVariables` (next row) or from the app ([theming guide](../theming.md)). |
| Colours through `themeVariables` | `themeVariables:` `mainBkg: '#ffcc00'` | Supported | merfolk reads `mainBkg` (the states' fill), `nodeBorder` (their outline), `primaryTextColor` (their text), `lineColor` (transitions, start and end states, fork and join bars), `edgeLabelBackground` (the transition labels' patch), `titleColor` (composite states' titles), `background`, and the palette composite states and notes take their colours from. A value that is not a colour is ignored with warning `MF4001`. |
| State diagram colour names Mermaid's stylesheet reads | `themeVariables:` `stateBkg: '#ffcc00'`, `transitionColor: '#0000ff'`, `noteBkgColor: '#ffff00'` | Ignored | No note, and no effect: `stateBkg`, `stateLabelColor`, `transitionColor`, `transitionLabelColor`, `labelBackgroundColor`, `compositeBackground`, `compositeTitleBackground`, `altBackground`, `innerEndBackground`, `specialStateColor`, `noteBkgColor`, `noteBorderColor` and `noteTextColor`. Set the shared names in the row above instead. Why: not yet; notes' colours are tied to the same work ([visual audit](../research/2026-11-22-visual-audit.md), row 14). |

### Apply classDef styles to states: the `class` statement

| Feature | Example | Status | Details |
|---|---|---|---|
| `class` on one state | `class Crash badBadEvent` | Supported | |
| `class` on several states | `class Moving, Crash movement` | Supported | |
| Two classes on one state | `class Crash movement` and `class Crash badBadEvent` | Supported | Both apply; where they set the same property, the later class wins. |
| `class` on a composite state | `class Comp red` | Drawn differently | Mermaid's page says a class cannot be applied to a composite state, but Mermaid 12.2.0 applies it: it fills the box's body and leaves the title bar white. merfolk fills the whole box, title bar included, and draws its outline in the node border colour instead of the palette's. Why: as for [composite states](#composite-states). |
| `class`, `classDef` or `style` inside a composite state | `state C {` `class a red` `}` | Supported | No effect, in Mermaid as in merfolk: they count only at the top level of the diagram. Mermaid's page lists this as a limitation. |
| `class` naming a state that does not exist | `class end badBadEvent` (from Mermaid's own example) | Supported | No effect, in Mermaid as in merfolk: `end` is not the end state. |

### Apply classDef styles to states: the `:::` operator

| Feature | Example | Status | Details |
|---|---|---|---|
| `:::` on a state in a transition | `Still --> Moving:::movement` | Supported | |
| `:::` on a state alone | `Moving:::movement` | Supported | No effect, in Mermaid as in merfolk: `:::` applies only in a transition. |
| `:::` on the start or end state | `[*]:::notMoving --> Still`, `Crash --> [*]:::badBadEvent` | Drawn differently | merfolk fills the start state's circle and the end state's dot with the class's `fill`. Mermaid 12.2.0 leaves the start state as it is and fills both the end state's ring and its dot. (Mermaid's page says classes cannot be applied to start and end states, then that `:::` can.) Why: not decided; no decision records it. |

## Spaces in state names

| Feature | Example | Status | Details |
|---|---|---|---|
| A name with spaces, through a description | `yswsii: Your state with spaces in it` then `[*] --> yswsii` | Supported | |
| A name with spaces, through `state … as` | `state "Your state" as yswsii` | Supported | |

## Settings

Every key of the `state:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `state:` …) or a directive (`%%{init: {"state": {…}}}%%`). merfolk uses none of them: each is ignored with info `MF2008` ("merfolk does not use it"). Why: not yet for the keys Mermaid's renderer reads; no decision records it ([settings merfolk does not use](../differences-from-mermaid.md#settings-merfolk-does-not-use)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `theme` | `theme: dark` | Ignored | Info `MF2008`. In Mermaid it sets the theme for state diagrams alone. merfolk draws one look; light or dark comes from the system or the app. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for state diagrams alone. |
| `layout` | `layout: dagre` | Ignored | Info `MF2008`. In Mermaid it sets the layout for state diagrams alone (ELK by default). merfolk always uses its own ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `wrappingWidth` | `wrappingWidth: 200` | Ignored | Info `MF2008`. Mermaid wraps state text at this width (120); merfolk wraps state names, descriptions and transition labels at 200 points and notes at 320, whatever the setting. |
| `minNodeWidth` | `minNodeWidth: 50` | Ignored | Info `MF2008`. Mermaid widens every state's text area to at least this (120), so states with short names have one width; merfolk makes each state as wide as its own text. |
| `nodeSpacing`, `rankSpacing` | `nodeSpacing: 80` | Ignored | Info `MF2008`. Mermaid passes them to its layout, but ELK, its default for state diagrams, does not use them; with `layout: dagre` they space its picture. merfolk spaces states 40 apart and rows 44 apart. |
| `padding` | `padding: 4` | Ignored | Info `MF2008`. Mermaid adds half of it to the size of fork and join bars. |
| `titleTopMargin` | `titleTopMargin: 10` | Ignored | Info `MF2008`. In Mermaid, the space above the frontmatter title, which merfolk does not draw ([below](#not-in-mermaids-docs)). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `useWidth`, `dividerMargin`, `sizeUnit`, `textHeight`, `titleShift`, `noteMargin`, `forkWidth`, `forkHeight`, `miniPadding`, `fontSizeFactor`, `fontSize`, `labelHeight`, `edgeLengthFactor`, `compositTitleSize`, `radius` | `fontSize: 20` | Ignored | Info `MF2008`. Mermaid 12.2.0 does not read them for state diagrams either: they belong to an older state renderer it no longer uses, so they change nothing in either. Text sizes come from the app ([fonts](../differences-from-mermaid.md#fonts)). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its state diagram page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `[[fork]]` and `[[join]]` | `state f [[fork]]` | Drawn differently | The same as `<<fork>>` and `<<join>>`, bars as [above](#forks). |
| `[[choice]]` | `state c [[choice]]` | Supported | The same as `<<choice>>`. |
| `state` with a bare name | `state Idle` | Supported | Declares the state, as `Idle` alone does. |
| A description and more with `state … as` | `state "Long name" as L : and more` | Supported | "Long name" is the title and "and more" is listed below the line, as in Mermaid. |
| A composite state with a description by `state … as` | `state "Checking out" as CO {` … `}` | Supported | The description is the box's title. |
| `style` | `style A fill:#f9f,stroke:#333,stroke-width:4px` | Supported | The same properties as `classDef`; several states at once with `style A,B fill:#f00`. A style wins over the state's classes, and the last `style` naming a state replaces the earlier ones, as in Mermaid. |
| `classDef default` | `classDef default fill:#f9f` | Supported | Mermaid's state grammar rejects it (unlike a flowchart's), and so does merfolk (`MF1003`). |
| `click` with a URL and a tooltip | `click A "https://example.com" "Go"` | Data only | Never opened. Mermaid makes the state a link that opens in a new tab, with the tooltip on hover. merfolk's tap event carries the URL (`event.link`, with `linkTarget` `_blank`), cleaned as for flowcharts (`javascript:` and other unsafe schemes become `about:blank`), and the tooltip (`tooltip`); nothing shows on hover or press. The links are also in the parsed diagram: `StateModel.links`, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). Why: merfolk never opens a link itself (deliberate; [links](../../README.md#links-in-diagrams-open-them-yourself-carefully)). |
| `click … href` | `click B href "https://example.org"` | Data only | As above, with no tooltip. |
| `click` with a URL and nothing after it | `click A "https://example.com"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Add a tooltip, or write `click A href "…"`. |
| `click` on a composite state | `click C "https://example.com" "tip"` | Supported | Neither Mermaid nor merfolk makes the box a link: only plain states can be. |
| `hide empty description` | `hide empty description` | Supported | Accepted, and changes nothing, in Mermaid as in merfolk (it comes from PlantUML). |
| `scale … width` | `scale 350 width` | Supported | Accepted, and changes nothing, in Mermaid as in merfolk. Without `width`, Mermaid rejects it, and so does merfolk (`MF1004`). |
| A note with no state | `note "Floating" as N1` | Supported | Accepted, and not drawn, in Mermaid as in merfolk. |
| A frontmatter title | `---` `title: Door states` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle`. Mermaid draws it centred above the diagram. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `title` written as a statement | `title Door states` | Supported | Not a statement in a state diagram: Mermaid reads three states named `title`, `Door` and `states`, and so does merfolk. Use the frontmatter title. |
| `accTitle` and `accDescr` | `accTitle: Door`, `accDescr: How a door opens` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Each state, transition and composite state is its own screen-reader element too ("Still to Moving: push"). |
| A description over several lines | `accDescr {` … `}` | Supported | |
| `#` comments | `A --> B # a comment` | Supported | In a state diagram `#` starts a comment, as in Mermaid. |
| Keywords in any case | `STATE "x" AS A`, `NOTE RIGHT OF A : hi` | Supported | Every keyword after the header, as in Mermaid's grammar. As in Mermaid, a note's side counts as left only when written `left of` in small letters: `NOTE LEFT OF A` puts the note on the right. The header itself must be written `stateDiagram` or `stateDiagram-v2`: Mermaid rejects `STATEDIAGRAM-V2`, and so does merfolk (`MF1001`, with a hint). |
| `;` between statements | `A --> B; B --> C` | Supported | `;` does not end a statement in a state diagram: as in Mermaid, it becomes part of the name, so this makes states `A`, `B;`, `B` and `C`. Put each statement on its own line. |
| `;` in a description or transition label | `A --> B : a; b` | Supported | As in Mermaid, the `;` ends the text, and what follows becomes states: this is a transition labelled `a`, and states named `;` and `b`. Mermaid's way to write the character is `#59;`, which merfolk draws as written ([entity codes](#not-in-mermaids-docs), below). |
| Line breaks with `<br>` | `A : one<br>two`, `A --> B : x<br/>y` | Supported | In names, descriptions, transition labels and notes. |
| Markdown | `A : **bold** and _italic_` | Supported | Every state diagram label is Markdown, in Mermaid as in merfolk: bold and italic are drawn, and code spans and other Markdown are shown as written. |
| HTML other than `<br>` | `A : <b>Bold</b>` | Drawn differently | Drawn as written, tags and all; Mermaid draws state labels as HTML and shows the formatting. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). Use Markdown for bold and italic. |
| Entity codes | `A : Fish #amp; chips #9829;`, `A --> B : a#59; b` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥, and `a#59; b` where Mermaid shows `a; b`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |
| Math | `A : $$x^2$$` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| A directive's `config` key | `%%{init: {"config": {"nodeSpacing": 10}}}%%` | Ignored | Info `MF2008`. Mermaid moves it to `stateDiagram`, which is not a settings section, so it changes nothing in Mermaid either. Use `"state"`. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the step it took (`flipDirection`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| A diagram running across, turned to run down | `direction LR` with many states, in a narrow view | Drawn differently | `flipDirection`, taken only when the diagram does not fit the view at readable size and turning it makes it narrower: `LR` becomes `TB`, `RL` becomes `BT`. Composite states keep their own direction. |
| A diagram still too wide | many states side by side, in a narrow view | Drawn differently | Scaled down to fit the view, but never below readable text. State text is not wrapped narrower and states are not moved closer. |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Not supported | Drawn as with `ADAPTIVE`: only sequence diagrams have a list form. Why: not built. |

## Limits

Mermaid has no size limits on a state diagram (its `maxEdges` counts flowchart edges only). merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. It also says Mermaid rejects the source, which is not so: its answer for Mermaid comes from merfolk's strict parser, which stops at the limit. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 transitions | 501 `A --> B` lines | Not supported | Error `MF3003`. The dotted line to each note counts as one. |
| More than 2,000 states | 2,001 state names | Not supported | Error `MF3002`. Start and end states, notes (each counts twice: the note and the group it sits in) and regions count, and each `[*]` once each time it is written. |
| Composite states nested more than 64 deep | 65 `state cN {` lines, then their `}` | Not supported | Error `MF3007`. A composite state with regions counts one level more. |
| More than 1,000 composite states and regions | 1,001 `state cN {` … `}` blocks | Not supported | Error `MF3008`. |
