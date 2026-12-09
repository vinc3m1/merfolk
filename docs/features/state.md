# State diagrams: what merfolk supports

Every feature of Mermaid's state diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:38-08:00
- **Revised**: 2026-12-09T03:17-08:00 (review fixes: the rows a reader would look for (names Mermaid rejects, `direction TD`, chained transitions, `:` in notes, the `click` forms state diagrams do not take, a description on a choice), where Mermaid shows Markdown as typed, state widths, how regions are placed, the colours Mermaid reads, and feature names that say when a source is rejected)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 306 sources, 303 accepted and 3 rejected)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)

| | |
|---|---|
| What it is | States and the transitions between them: start and end states, composite states with states inside, concurrent regions, forks, joins, choices and notes. |
| Starts with | `stateDiagram-v2` or `stateDiagram`. They are the same diagram: Mermaid 12.2.0 reads and draws both alike, though its page still calls `stateDiagram` the older renderer. |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [306 of 306](../../conformance/fixtures/mermaid-state/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (303 accepted, 3 rejected), and on the 303 it reads the same diagram: the same states, labels and descriptions, start and end states, forks, joins and choices, composite states and their regions, which composite each state is in, notes and their sides, transitions and their labels, `classDef`, `class`, `:::` and `style`, `click` links, the direction and the accessibility text, as Mermaid's database hands them to its renderer. No settings are compared (Mermaid's state database holds none), and neither is the frontmatter title (Mermaid's recording of a state diagram does not keep it). This checks reading only. Drawing is checked against merfolk's own golden images (three state diagrams) and a one-off side-by-side audit of eight (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | merfolk places states with its own layered layout, a port of Pele's, not with ELK, Mermaid 12.2.0's default for state diagrams, so positions differ and transitions are curves where ELK draws square bends. States are as wide as their text, where Mermaid gives every state at least 120 for its text. State names are in 14-point text in both; descriptions, transition labels and notes are 12-point in merfolk and 14 in Mermaid. Composite states are tinted all over, regions sit side by side, notes are folded paper beside their state, and loops, fork bars and the end state look a little different; each row below says how. |
| Drawn differently | Positions (merfolk's layered layout, not ELK); the sizes of states, descriptions and transition labels, as Pele draws them; the end state, composite states and their regions, fork and join bars and notes; `titleColor` and `tertiaryTextColor`; a class on a composite state, and `:::` on the start or end state; the frontmatter title (not drawn); Markdown in a composite state's title; HTML other than `<br>`, entity codes and math (drawn as written); and the turned layout and a diagram still too wide at a phone's width. |
| Data only | `click` links and tooltips: handed to the app's tap handler, never opened. |
| Ignored | The previous appearance (`theme`, `look`), CSS properties merfolk does not draw, Mermaid's CSS classes and a stylesheet, `textColor` and the state colour names Mermaid's stylesheet reads, `theme`, `look` and `layout`, `wrappingWidth`, `minNodeWidth`, `nodeSpacing`, `rankSpacing`, `padding`, `titleTopMargin`, `useMaxWidth` and `arrowMarkerAbsolute` in the `state:` section. |
| Not supported | The previous appearance for state diagrams alone, from the web page; the diagram as a list; more than 2,000 states, 500 transitions or 1,000 composite states and regions, or composite states nested 64 deep (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/stateDiagram.html) · [merfolk's state diagram notes](../../conformance/README.md#state-diagrams) (there is no separate design document; the parser, layout and scene choices are listed there) · [the diagram families design](../design/2026-11-22-diagram-families.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#state-diagrams) |

The tables follow the headings of Mermaid 12.2.0's state diagram page, then list [every state setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `stateDiagram-v2` | Supported | merfolk's one look, neo-lite, is this appearance: rounded white states with a soft shadow, composite states in the `redux-color` palette's colours in the order they come, black transitions with Mermaid's barbed arrowhead and labels on a grey patch. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). Where a part is drawn differently, its row below says how. |
| Mermaid 12's default layout, ELK | any state diagram | Drawn differently | merfolk lays every state diagram out with its own layered layout, a port of Pele's, not ELK: the same states, transitions and nesting, in other places, with curved transitions where ELK draws square bends. Why: deliberate; ELK's licence and size ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark, with its own layout ([one look](../differences-from-mermaid.md#one-look)). |
| The previous appearance for state diagrams alone, from the web page | `mermaid.initialize({ layout: 'dagre', state: { theme: 'default', look: 'classic' } })` | Not supported | An app has no merfolk call that sets Mermaid's settings for every diagram; the same keys in a diagram's own `config:` `state:` are ignored with `MF2008` ([settings](#settings)). Why: not decided yet; no decision records it. |

## States

| Feature | Example | Status | Details |
|---|---|---|---|
| A state named by its id | `stateId` | Drawn differently | A box with the id in it. merfolk makes each box as wide as its own text; Mermaid widens every state's text area to at least 120 (its `minNodeWidth`), so states with short names all have one width there. Why: not decided yet; merfolk draws Pele's sizes and does not read `minNodeWidth` ([settings](#settings)), and no decision records this difference. |
| A description with `state … as` | `state "This is a state description" as s2` | Drawn differently | The description is drawn; `s2` names the state in the source. The box is as wide as its text, as for a state named by its id. |
| A description with `id : text` | `s2 : This is a state description` | Drawn differently | The description is drawn instead of the id. The box is as wide as its text, as for a state named by its id. A single `:` in the text is fine (`s2 : wait: 10s`); `::` is not ([below](#not-in-mermaids-docs)). |
| More than one description | `s2 : one` then `s2 : two` | Drawn differently | As in Mermaid, the first is the state's title, above a line, and the others are listed below the line. Three differences: merfolk draws the ones below the line in 12-point text, Mermaid in 14; merfolk centres them, Mermaid puts them at the left edge; and Mermaid shows Markdown in the title and the lines as typed (`**bold**`), where merfolk draws it bold and italic ([Markdown](#not-in-mermaids-docs)). Why: the text size is deliberate, Pele's text sizes ([visual audit](../research/2026-11-22-visual-audit.md), row 19); the alignment and Markdown not yet, and no decision records them. |
| A long name or description | `A : This is a rather long state description that should wrap` | Drawn differently | Wrapped: merfolk wraps at 200 points, Mermaid at 120 (its `wrappingWidth`), so merfolk's lines are longer and its box wider. `markdownAutoWrap: false` keeps the text on the lines written ([common features](common.md#settings)). Why: not decided yet; merfolk draws Pele's width and does not read the `wrappingWidth` setting ([settings](#settings)), and no decision records it. |

## Transitions

| Feature | Example | Status | Details |
|---|---|---|---|
| A transition | `s1 --> s2` | Supported | A state named only by a transition is made by it, as in Mermaid. |
| A transition with text | `s1 --> s2: A transition` | Drawn differently | The text sits on the line on a grey patch, as in Mermaid, but in 12-point text where Mermaid's is 14. Why: deliberate, Pele's text sizes ([visual audit](../research/2026-11-22-visual-audit.md), row 19). |
| Two transitions between the same states | `A --> B: one` and `A --> B: two` | Supported | Each drawn as its own line with its own text. |
| Arrows other than `-->` are an error | `s1 -> s2`, `s1 <-- s2` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1003`). |
| A chain of transitions on one line is an error | `A --> B --> C` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1003`, "Unexpected '-->'"); the views draw `A --> B` and skip the rest of the line. Write each transition on its own line. |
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
| A composite state | `state First {` … `}` | Drawn differently | The states inside are drawn in a rounded box with the name in a title bar, in the next colour of the `redux-color` palette, as in Mermaid. merfolk tints the whole box in the palette's pale colour; Mermaid tints only the title bar and leaves the body white (light grey inside another composite state). Mermaid also shows Markdown in the title as typed, where merfolk draws it bold and italic ([Markdown](#not-in-mermaids-docs)). Why: not decided yet; merfolk draws composite states as Pele does, and no decision records these differences. |
| Its name on a separate line | `NamedComposite: Another Composite` then `state NamedComposite {` … `}` | Supported | The description is the box's title. |
| Composite states inside composite states | `state First {` `state Second {` … `}` `}` | Supported | Each in the next palette colour. |
| Transitions between composite states | `First --> Second` | Supported | Drawn to and from the boxes' edges. |
| A transition between a state and the composite state around it | `state A {` `a` `}` then `A --> a` | Supported | Drawn from the box's edge to the state inside. |
| Transitions between states of different composite states | `a1 --> b1`, with `a1` inside `A` and `b1` inside `B` | Supported | Mermaid's page says this cannot be done, but Mermaid 12.2.0 accepts it and keeps the transition, and merfolk draws it from one box into the other. |
| A state named inside two composite states | `x` inside `state A {` … `}` and again inside `state B {` … `}` | Supported | One state, drawn in the last composite state that names it, as in Mermaid. |
| A composite state name with a space is an error | `state Two Words {` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1201`). Write `state "Two Words" as TW {` instead. |
| `state` with a bare name, then a composite state, is an error | `state Idle` then, on the next line, `state Busy {` | Supported | Rejected, as in Mermaid: Mermaid reads `Idle` and the next line as one name with a space ("State name must be a single word"), and so does merfolk (`MF1201`, at `state Idle`). Blank lines between them do not help; any other statement between them does. Leave out `state Idle` (it declares nothing, [below](#not-in-mermaids-docs)) or name the state in a transition. |
| A composite state with more than one description is an error | `A : one`, `A : two`, then `state A {` … `}` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1202`). The views draw the first description as the title. |
| A composite state that is never closed is an error | `state A {` with no `}` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1005`). The views close it at the end and draw what is inside. |

## Choice

| Feature | Example | Status | Details |
|---|---|---|---|
| `<<choice>>` | `state if_state <<choice>>` | Supported | A small diamond, its transitions out labelled with their conditions. |
| A description on a choice, fork or join | `state "Is it?" as Q <<choice>>` then `A --> Q` | Supported | Not a description, in Mermaid as in merfolk: everything before `<<choice>>` becomes the id, so this makes a choice named `"Is it?" as Q` and, for `A --> Q`, a separate plain state `Q`. A choice, fork or join has no text in either; put the question on the transitions into or out of it. |

## Forks

| Feature | Example | Status | Details |
|---|---|---|---|
| `<<fork>>` and `<<join>>` | `state fork_state <<fork>>`, `state join_state <<join>>` | Drawn differently | A black bar across the flow, as in Mermaid. merfolk's bar is 8 thick and as long as the transitions meeting it need (40 for each, plus 16, between 72 and 320); Mermaid's is 10 thick and 70 long. Why: not decided yet; merfolk draws Pele's sizes, and no decision records this difference. |

## Notes

| Feature | Example | Status | Details |
|---|---|---|---|
| A note over several lines | `note right of State1` … `end note` | Drawn differently | merfolk draws the note on the side it names, joined to its state by a dotted line, as pale yellow paper with a folded corner and a yellow border, in 12-point text. Mermaid draws a yellow box with a dark border and no fold, in 14-point text, and its default layout often puts the note above or below its state rather than beside it. Why: the colours not yet ([visual audit](../research/2026-11-22-visual-audit.md), row 14); the place is merfolk's layout (deliberate). |
| A note on one line | `note left of State2 : This is the note to the left.` | Drawn differently | As above. |
| A note on a composite state | `note left of Inner : inside` | Drawn differently | As above, beside the composite state's box. |
| A note that is never closed is an error | `note right of A` with no `end note` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1005`). The views leave the note out. |
| A `:` in a one-line note is an error | `note left of A : wait: 10s` | Supported | Rejected, as in Mermaid: a one-line note's text cannot hold `:`, and Mermaid rejects the line, as merfolk does (`MF1003`, "Unexpected ': 10s'"). Write the note over several lines (`note left of A`, `wait: 10s`, `end note`), where `:` is fine. |

## Concurrency

| Feature | Example | Status | Details |
|---|---|---|---|
| Regions separated by `--` | `--` between two groups of states inside `state Active {` … `}` | Drawn differently | merfolk's layout places the regions inside the composite state with the rest of the diagram, so they are not always in the order written. Where they end up side by side, or one above another, merfolk draws dashed lines in the composite's colour between them; otherwise it draws a dashed outline round each region. Mermaid 12.2.0 draws each region as a dashed box of its own, arranged in a grid, also not always in the order written. Why: deliberate, merfolk's layout ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `--` outside a composite state is an error | `A --> B` then `--` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1003`). |

## Setting the direction of the diagram

| Feature | Example | Status | Details |
|---|---|---|---|
| The diagram's direction | `direction LR` | Supported | `TB` (the default), `BT`, `LR` and `RL`. At a phone's width a diagram running across may be turned to run down ([below](#at-a-phones-width)). |
| A composite state's own direction | `state B {` `direction LR` … `}` | Supported | The states inside are laid out in that direction. |
| `direction TD` | `direction TD` | Supported | Not a direction in a state diagram, unlike a flowchart: Mermaid reads two states named `direction` and `TD`, and the diagram stays top to bottom; so does merfolk, and draws the two states. Write `direction TB`. |
| A direction on the header line | `stateDiagram-v2 LR` | Supported | Not a direction, unlike a flowchart's `flowchart LR`: Mermaid reads a state named `LR`, and so does merfolk. Write `direction LR` on a line of its own. |
| `direction` inside other text | `A --> B : turn direction LR now`, `C : face direction TB` | Supported | As in Mermaid, any line holding `direction` and then `TB`, `BT`, `LR` or `RL` is read whole as a direction statement: the diagram runs that way, and the transition or description on that line is lost, without a word, in Mermaid as in merfolk. (If that line was the only statement, Mermaid draws an empty picture and merfolk fails with `MF5002`, as for [a diagram with only its header](common.md#reading-a-source).) Reword the text. |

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
| Other CSS properties | `classDef faded opacity:0.5` | Ignored | No note, and no effect. Mermaid applies them as CSS. Why: deliberate, merfolk draws natively, without CSS; which more to draw is not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences)). |
| Mermaid's CSS classes and a stylesheet: `statediagram-state`, `statediagram-cluster`, `statediagram-cluster-alt`, `statediagram-note`, `transition`, `note-edge`, `stateGroup`, `edgeLabel`, `divider` | `themeCSS: '.statediagram-state rect { fill: pink }'` | Ignored | Info `MF2008` for `themeCSS`; no effect. merfolk draws natively, with no CSS. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `classDef`, `style`, `themeVariables` (next row) or from the app ([theming guide](../theming.md)). |
| Colours through `themeVariables` | `themeVariables:` `mainBkg: '#ffcc00'` | Supported | merfolk reads `mainBkg` (the states' fill), `nodeBorder` (their outline), `primaryTextColor` (the text of states and transition labels), `lineColor` (transitions, start and end states, fork and join bars), `edgeLabelBackground` (the transition labels' patch), `background`, and the palette composite states and notes take their colours from. A value that is not a colour: for `mainBkg`, `background`, `primaryTextColor` and `lineColor`, which Mermaid computes other colours from, Mermaid rejects the whole diagram ("Unsupported color format"), and so does merfolk: error `MF4001`, strict mode rejects the source, and the views draw it with the default colour. For `nodeBorder` and `edgeLabelBackground`, Mermaid accepts the source and merfolk keeps its default with warning `MF4001` ([common features](common.md#settings)). |
| `titleColor`, `tertiaryTextColor` | `themeVariables:` `titleColor: '#ff0000'` | Drawn differently | merfolk draws composite states' titles in `titleColor`, which follows `tertiaryTextColor` when not set. Mermaid 12.2.0's default look uses neither in a state diagram: its composite titles keep their colour. A value that is not a colour: warning `MF4001`, as Mermaid accepts it. Why: not yet; no decision records it. |
| `textColor` | `themeVariables:` `textColor: '#ff0000'` | Ignored | No note, and no effect in merfolk, which draws transition labels in the state text colour (`primaryTextColor`). Mermaid 12.2.0 draws transition labels in `textColor`, which follows `primaryTextColor` when not set, so setting `primaryTextColor` recolours them in both. Why: not yet; no decision records it. |
| State diagram colour names Mermaid's stylesheet reads | `themeVariables:` `stateBkg: '#ffcc00'`, `transitionColor: '#0000ff'`, `noteBkgColor: '#ffff00'` | Ignored | No note, and no effect: `stateBkg`, `stateLabelColor`, `transitionColor`, `transitionLabelColor`, `labelBackgroundColor`, `compositeBackground`, `compositeTitleBackground`, `altBackground`, `innerEndBackground`, `specialStateColor`, `noteBkgColor`, `noteBorderColor` and `noteTextColor`. `stateBorder` has no effect either, and gets info `MF2008`, which says Mermaid does not know it; Mermaid's themes do set it, but in the diagrams tried its default look drew state outlines in `nodeBorder`, not `stateBorder`. Set the shared names in the rows above instead. Why: not yet; notes' colours are tied to the same work ([visual audit](../research/2026-11-22-visual-audit.md), row 14). |

### Apply classDef styles to states: the `class` statement

| Feature | Example | Status | Details |
|---|---|---|---|
| `class` on one state | `class Crash badBadEvent` | Supported | |
| `class` on several states | `class Moving, Crash movement` | Supported | |
| Two classes on one state | `class Crash movement` and `class Crash badBadEvent` | Supported | Both apply; where they set the same property, the later class wins. |
| `class` on a composite state | `class Comp red` | Drawn differently | Mermaid's page says a class cannot be applied to a composite state, but Mermaid 12.2.0 applies it: it fills the box's body and leaves the title bar white. merfolk fills the whole box, title bar included. In both, a classed composite state takes no palette colour: its outline is the node border colour. Why: as for [composite states](#composite-states). |
| `class`, `classDef` or `style` inside a composite state | `state C {` `class a red` `}` | Supported | No effect, in Mermaid as in merfolk: they count only at the top level of the diagram. Mermaid's page lists this as a limitation. |
| `class` naming a state that does not exist | `class end badBadEvent` (from Mermaid's own example) | Supported | No effect, in Mermaid as in merfolk: `end` is not the end state. |

### Apply classDef styles to states: the `:::` operator

| Feature | Example | Status | Details |
|---|---|---|---|
| `:::` on a state in a transition | `Still --> Moving:::movement` | Supported | |
| `:::` on a state alone | `Moving:::movement` | Supported | No effect, in Mermaid as in merfolk: `:::` applies only in a transition. |
| `:::` on the start or end state | `[*]:::notMoving --> Still`, `Crash --> [*]:::badBadEvent` | Drawn differently | merfolk fills the start state's circle and the end state's dot with the class's `fill`. Mermaid 12.2.0 leaves the start state as it is and fills both the end state's ring and its dot. (Mermaid's page says classes cannot be applied to start and end states, then that `:::` can.) Why: not decided yet; no decision records it. |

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
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `useWidth`, `dividerMargin`, `sizeUnit`, `textHeight`, `titleShift`, `noteMargin`, `forkWidth`, `forkHeight`, `miniPadding`, `fontSizeFactor`, `fontSize`, `labelHeight`, `edgeLengthFactor`, `compositTitleSize`, `radius` | `fontSize: 20` | Supported | Info `MF2008`. Mermaid 12.2.0 does not read them for state diagrams either: they belong to an older state renderer it no longer uses, so they change nothing in either. Text sizes come from the app ([fonts](../differences-from-mermaid.md#fonts)). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its state diagram page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `[[fork]]` and `[[join]]` | `state f [[fork]]` | Drawn differently | The same as `<<fork>>` and `<<join>>`, bars as [above](#forks). |
| `[[choice]]` | `state c [[choice]]` | Supported | The same as `<<choice>>`. |
| `state` with a bare name | `state Idle` | Supported | Does nothing by itself, in Mermaid as in merfolk: no state is drawn unless another statement names `Idle`. (A source whose only statement is `state Idle` is an empty diagram: Mermaid draws an empty picture and merfolk fails with `MF5002`, as for [a diagram with only its header](common.md#reading-a-source).) Followed by a composite state on the next line, it is an error ([composite states](#composite-states)). |
| Hyphens in state names are an error | `my-state --> B` | Supported | Rejected, as in Mermaid: a name cannot hold `-` (nor spaces, `:` or `{`), and Mermaid rejects the line, as merfolk does (`MF1003`, "Unexpected '-'"). Write `my_state`, or `state "my-state" as my_state` to show the hyphen. |
| Keywords as state names are an error | `default --> B`, `click --> B`, `note --> B` | Supported | Rejected, as in Mermaid: `default`, `click`, `href`, `note`, `class`, `style`, `classDef` and `scale` cannot be state names; Mermaid rejects the line, and so does merfolk (`MF1003`). Other words are fine, `end`, `as`, `hide` and `left` among them. |
| Other characters in state names | `Café --> 状態`, `A.b --> c(1)` | Supported | Letters of any language, digits, `_`, `.`, parentheses and square brackets are part of the name, in Mermaid as in merfolk. |
| A description and more with `state … as` | `state "Long name" as L : and more` | Supported | "Long name" is the title and "and more" is listed below the line, as in Mermaid. |
| A composite state with a description by `state … as` | `state "Checking out" as CO {` … `}` | Supported | The description is the box's title. |
| `style` | `style A fill:#f9f,stroke:#333,stroke-width:4px` | Supported | The same properties as `classDef`; several states at once with `style A,B fill:#f00`. A style wins over the state's classes, and the last `style` naming a state replaces the earlier ones, as in Mermaid. |
| `classDef default` is an error | `classDef default fill:#f9f` | Supported | Rejected, as in Mermaid: Mermaid's state grammar rejects it (unlike a flowchart's), and so does merfolk (`MF1003`). |
| `click` with a URL and a tooltip | `click A "https://example.com" "Go"` | Data only | Never opened. Mermaid makes the state a link that opens in a new tab, with the tooltip on hover. merfolk's tap event carries the URL (`event.link`, with `linkTarget` `_blank`), cleaned as for flowcharts (`javascript:` and other unsafe schemes become `about:blank`), and the tooltip (`tooltip`); nothing shows on hover or press. The links are also in the parsed diagram: `StateModel.links`, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). Why: merfolk never opens a link itself (deliberate; [links](../../README.md#links-in-diagrams-open-them-yourself-carefully)). |
| `click … href` | `click B href "https://example.org"` | Data only | As above, with no tooltip. |
| `click` with a URL and nothing after it is an error | `click A "https://example.com"` | Supported | Rejected, as in Mermaid: Mermaid rejects it, and so does merfolk (`MF1003`). Add a tooltip, or write `click A href "…"`. |
| Other `click` forms are an error: a link target, `href` with a tooltip, callbacks | `click A href "https://example.com" _blank`, `click A href "https://example.com" "tip"`, `click A callback`, `click A call cb()` | Supported | Rejected, as in Mermaid: a state diagram takes only the two forms above (unlike a flowchart), and Mermaid rejects the others, as merfolk does (`MF1003`). |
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
| `::` in a description or transition label is an error | `A --> B : a::b`, `A : a::b` | Supported | Rejected, as in Mermaid: Mermaid rejects the line, and so does merfolk (`MF1003`, "Unexpected '::b'"). A single `:` is fine. |
| `;` in a description or transition label | `A --> B : a; b` | Supported | As in Mermaid, the `;` ends the text, and what follows becomes states: this is a transition labelled `a`, and states named `;` and `b`. Mermaid's way to write the character is `#59;`, which merfolk draws as written ([entity codes](#not-in-mermaids-docs), below). |
| Line breaks with `<br>` | `A : one<br>two`, `A --> B : x<br/>y` | Supported | In names, descriptions, transition labels and notes. |
| Markdown in names, descriptions, transition labels and notes | `A : **bold** and _italic_`, `state "**alias** x" as y` | Supported | Read as Markdown, in Mermaid as in merfolk: bold and italic are drawn, and code spans and other Markdown are shown as written. This holds for a state's name or single description, a `state … as` description, transition labels and notes, but not for the two places in the next row. |
| Markdown in a composite state's title, and in a state with more than one description | `state "**Comp** title" as C {` … `}`, `b : **first** d` then `b : _second_ line` | Drawn differently | Mermaid 12.2.0 shows the Markdown there as typed, asterisks and underscores included (in the title and in the lines below the divider); merfolk draws it bold and italic, as everywhere else. HTML and `<br>` there are drawn by Mermaid, as elsewhere. Why: not yet; no decision records it. |
| HTML other than `<br>` | `A : <b>Bold</b>` | Drawn differently | Drawn as written, tags and all; Mermaid draws state labels as HTML and shows the formatting. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). Use Markdown for bold and italic. |
| Entity codes | `A : Fish #amp; chips #9829;`, `A --> B : a#59; b` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥, and `a#59; b` where Mermaid shows `a; b`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |
| Math | `A : $$x^2$$` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| A directive's `config` key | `%%{init: {"config": {"nodeSpacing": 10}}}%%` | Supported | Info `MF2008`. Mermaid moves it to `stateDiagram`, which is not a settings section, so it changes nothing in Mermaid either. Use `"state"`. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the step it took (`flipDirection`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| A diagram running across, turned to run down | `direction LR` with many states, in a narrow view | Drawn differently | `flipDirection`, taken only when the diagram does not fit the view at readable size and turning it makes it narrower: `LR` becomes `TB`, `RL` becomes `BT`. Composite states keep their own direction. |
| A diagram still too wide | many states side by side, in a narrow view | Drawn differently | Scaled down to fit the view, but never below readable text. State text is not wrapped narrower and states are not moved closer. |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Not supported | Drawn as with `ADAPTIVE`: only sequence diagrams have a list form. Why: not decided yet. |

## Limits

Mermaid has no size limits on a state diagram (its `maxEdges` counts flowchart edges only). merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails and that "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it", though Mermaid accepts the source. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 transitions | 501 `A --> B` lines | Not supported | Error `MF3003`. The dotted line to each note counts as one. |
| More than 2,000 states | 2,001 state names | Not supported | Error `MF3002`. Start and end states, notes (each counts twice: the note and the group it sits in) and regions count, and each `[*]` once each time it is written. |
| Composite states nested more than 64 deep | 65 `state cN {` lines, then their `}` | Not supported | Error `MF3007`. A composite state with regions counts one level more. |
| More than 1,000 composite states and regions | 1,001 `state cN {` … `}` blocks | Not supported | Error `MF3008`. |
