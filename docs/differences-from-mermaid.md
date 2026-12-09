# Differences from Mermaid

Everything merfolk does not do the way Mermaid 12.2.0 does: what differs, why, whether it will change, and what it looks like. Each entry has a small source and, where the difference shows, two pictures of it: Mermaid 12.2.0 on the left, merfolk on the right.

- **Date**: 2026-12-09T01:27-08:00 (first version)

merfolk reads Mermaid's language as Mermaid does: the same sources are accepted and rejected, and the same diagram is read from them (the [conformance corpus](../conformance/README.md) checks this on thousands of sources from Mermaid's own repository). The differences below are in what is drawn, and in the few things merfolk reads but does not act on.

**How the pictures were made.** Both sides are real renders of the same source. Mermaid's: `mermaid@12.2.0` in headless Chromium, default configuration, at twice the page's pixel density. merfolk's: Android's renderer drawing what the core makes of the source, through `MermaidDiagram.render`, on the JVM (Robolectric), at two pixels a point, laid out as written unless the entry says otherwise. Text is in each side's own font: the fonts Mermaid's themes name, as Chromium finds them, and Roboto on Android. The generator is in [tools/differences/](../tools/differences/README.md), so the pictures can be drawn again after any change.

**Status** says what to expect:

- *deliberate*: merfolk chose this and means to keep it;
- *planned*: merfolk means to close the gap;
- *open question*: not decided yet.

Contents:

- [Diagram types](#diagram-types)
- [Icons and images](#icons-and-images)
- [Layout](#layout)
- [Look and theme](#look-and-theme)
- [Labels](#labels)
- [Configuration and frontmatter](#configuration-and-frontmatter)
- [Errors](#errors)
- [Each family](#each-family)
- [Smaller differences](#smaller-differences)

## Diagram types

> **Owner decision, 2026-12-09.** merfolk builds and ships only the diagram types that are stable in Mermaid 12.2.0. The types Mermaid still marks beta are deliberately not built until Mermaid graduates them; this is checked again on each Mermaid upgrade. The reasoning is in [the decision record on Mermaid's beta diagram types](decisions/0012-mermaid-beta-diagram-types.md).

**This section is the one place to update** when a type is added, or when Mermaid graduates one.

### Supported

The 21 families in the [README's table](../README.md#diagrams). Two of them are still beta in Mermaid 12.2.0, and merfolk supports them as Mermaid has them:

| Type | Header | Why it counts as beta |
|---|---|---|
| Radar | `radar-beta` | Mermaid's detector and grammar take only `radar-beta`. |
| Architecture | `architecture-beta` | Mermaid's grammar takes only `architecture-beta` (its detector would also match `architecture`, which the grammar then rejects). |

`xychart-beta`, `sankey-beta`, `block-beta` and `packet-beta` are older spellings of headers Mermaid has since made stable (`xychart`, `sankey`, `block`, `packet`); merfolk reads both.

### Being added

Stable in Mermaid 12.2.0, and being built now. Until each lands, merfolk fails it with `MF1001`, which names the type.

| Type | Header |
|---|---|
| Info | `info` |
| Treemap | `treemap` (also `treemap-beta`) |
| Ishikawa (fishbone) | `ishikawa` (also `ishikawa-beta`) |
| Event modeling | `eventmodeling` |

### Not built while Mermaid calls them beta

*Deliberate.* Each of these is a beta in Mermaid 12.2.0: its header carries `-beta`, and Mermaid may still change its syntax. merfolk fails each with `MF1001`, which names the type, so an app can show the source as text instead. No pictures: merfolk draws none of them.

| Type | Header |
|---|---|
| Venn | `venn-beta` |
| Tree view | `treeView-beta` |
| Cynefin | `cynefin-beta` |
| Wardley map | `wardley-beta` |
| Swimlane | `swimlane-beta` |
| Railroad | `railroad-beta` |
| Railroad, EBNF | `railroad-ebnf-beta` |
| Railroad, ABNF | `railroad-abnf-beta` |
| Railroad, PEG | `railroad-peg-beta` |
| Use case | `usecase-beta` |
| Agent flow | `agentflow-beta` |

<details><summary>A short source of each that Mermaid 12.2.0 accepts</summary>

Venn:

```text
venn-beta
  set Desirable
  set Feasible
  union Desirable,Feasible["Buildable"]
```

Tree view:

```text
treeView-beta
├── src/
│   └── index.ts
└── README.md
```

Cynefin:

```text
cynefin-beta
  complex
    "Run an experiment"
  clear
    "Apply known fix"
```

Wardley map:

```text
wardley-beta
anchor User [0.95, 0.60]
component Tea [0.60, 0.80]
User -> Tea
```

Swimlane:

```text
swimlane-beta LR
  subgraph Customer
    Pay[Pay]
  end
  subgraph Warehouse
    Ship[Ship order]
  end
  Pay --> Ship
```

Railroad:

```text
railroad-beta
sign = choice(terminal("+"), terminal("-"));
```

Railroad, EBNF:

```text
railroad-ebnf-beta
digit = "0" | "1" ;
```

Railroad, ABNF:

```text
railroad-abnf-beta
bit = "0" / "1" ;
```

Railroad, PEG:

```text
railroad-peg-beta
Bit <- "0" / "1" ;
```

Use case:

```text
usecase-beta
actor Customer("Customer")
Checkout("Place order")
Customer --> Checkout
```

Agent flow:

```text
agentflow-beta TB
  draft["Draft the notes"]@{ shape: task }
  ok["Accurate?"]@{ shape: decision }
  draft --> ok
```

</details>

ZenUML is not on either list: it is a separate package (`@mermaid-js/mermaid-zenuml`), not part of Mermaid's core.

## Icons and images

merfolk never fetches anything from the network, and bundles no icon packs or icon fonts. So it cannot draw an icon or image that Mermaid would load from an icon pack, a font or a URL.

**What it would take:** an API through which the app supplies icons and images (a name or URL in, a picture out), drawn where the placeholder is now. *Open question for the owner:* whether to offer one, and in what shape.

### Flowchart icon and image shapes

*Planned, waiting on the icon question above.* A node with `icon:` or `img:` shape data is drawn as a placeholder: a box with a cross, at the size and in the frame (`form`) Mermaid gives it, with its label where Mermaid puts it. Mermaid draws its `?` icon for an icon pack it has not been given (here, Font Awesome), and fetches the image.

```text
flowchart LR
    user@{ icon: "fa:user", form: "circle", label: "Customer", pos: "b" }
    logo@{ img: "https://example.com/logo.png", label: "Shop", pos: "b", w: 60, h: 60, constraint: "on" }
    user --> logo
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/flowchart-icons-mermaid.png" width="244" alt="Mermaid: the Customer node is a blue square with a question mark, the Shop node is the fetched image, a blue square, each with its label below"></td>
<td valign="top"><img src="images/differences/flowchart-icons-merfolk.png" width="251" alt="merfolk: both nodes are placeholder boxes with a cross, the Customer one in a circle, labels below"></td>
</tr>
</table>

(The image here is a plain blue square that the generator serves in place of the URL, so the picture is reproducible.) Why: [scene choice 15](../conformance/README.md#layout-theme-and-scene) and [the validation design](design/2026-11-29-validation.md), which reports each such node as `MF2009`.

### Mindmap `::icon()`

*No difference in what is drawn today; open question, as above, for drawing it.* merfolk keeps a mindmap node's `::icon(…)` in its model and does not draw it. Mermaid 12.2.0 does not draw it either: it keeps the icon in its database and hands it to its renderer, but none of its mindmap node shapes draws one (seen in the render below, and in its source). The pictures differ only in layout (see [Mindmap layout](#mindmap-layout)).

```text
mindmap
  root((Trip))
    Packing
      ::icon(fa fa-suitcase)
      Clothes
    Travel
      ::icon(fa fa-plane)
      Tickets
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/mindmap-icons-mermaid.png" width="109" alt="Mermaid: Trip in the middle, Packing and Clothes above it, Travel and Tickets below, no icons drawn"></td>
<td valign="top"><img src="images/differences/mindmap-icons-merfolk.png" width="400" alt="merfolk: one row, Tickets, Travel, Trip, Packing, Clothes, no icons drawn"></td>
</tr>
</table>

Kanban cards' icons are kept as data the same way; Mermaid's kanban renderer draws none either ([the kanban design](design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid)).

### Architecture icons

*Deliberate for Mermaid's five built-in icons, which are drawn; open question for the rest.* merfolk draws Mermaid's built-in icons (`cloud`, `database`, `disk`, `internet`, `server`) as Mermaid does. Any other name belongs to an icon pack, which Mermaid also needs the page to register: without it Mermaid draws `?`, and merfolk draws the blue square labelled with the icon's name after its pack prefix.

```text
architecture-beta
    service web(internet)[Web]
    service fn(logos:aws-lambda)[Function]
    service db(database)[Database]
    web:R --> L:fn
    fn:R --> L:db
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/architecture-icons-mermaid.png" width="400" alt="Mermaid: Web with a globe, Function with a question mark, Database with a database icon"></td>
<td valign="top"><img src="images/differences/architecture-icons-merfolk.png" width="399" alt="merfolk: Web with a globe, Function as a blue square labelled aws-lambda, Database with a database icon"></td>
</tr>
</table>

Why: [the architecture design](design/2026-11-22-architecture-and-packet-diagrams.md), choice 3.

## Layout

For most families whose drawing is arithmetic (sequence, Gantt, pie, XY, radar, Sankey, packet and C4 among them), merfolk ports Mermaid's own layout maths, and positions follow Mermaid's. The graph families do not: their positions come from a different engine.

### Flowcharts and other graphs: Pele's layered layout, not ELK or dagre

*Deliberate.* Mermaid 12.2.0 lays out flowcharts (and state, class, ER and requirement diagrams) with ELK by default, or dagre when a source asks for it. merfolk lays them all out with its port of Pele's layered layout, in Kotlin and Swift. Nodes, edges, labels and clusters are the same; where they sit, and how edges bend, differ.

- **ELK is not shipped** because of its licence: ELK and its ports are EPL-2.0, and merfolk is MIT or Apache-2.0. It is also large (about 2.2 MB). See [the decision on layout engines and ELK's licence](decisions/0005-layout-engine-strategy-and-elk-licensing.md) and [the decision on the default layout engine](decisions/0007-default-layout-engine-and-adaptive-policy.md).
- **dagre is not shipped** either: its known implementations break on graphs with many clusters, and merfolk needed one engine it could port twice and tune for phones ([the layout strategy](design/2026-11-01-layout-strategy.md)).
- **The `flowchart-elk` header and `layout: elk` or `layout: dagre`** are read, and get Pele's layout with an `MF2008` note.

Mermaid's default, ELK:

```text
flowchart TD
    A[Order placed] --> B{In stock?}
    B -->|Yes| C[Pack]
    B -->|No| D[Back-order]
    D --> E[Notify customer]
    C --> F[Ship]
    E --> F
    subgraph Warehouse
        C
        F
    end
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/flowchart-layout-mermaid.png" width="316" alt="Mermaid with ELK: Order placed, the In stock? diamond, Yes down to Pack in the Warehouse cluster, No to Back-order and Notify customer, both reaching Ship with square bends"></td>
<td valign="top"><img src="images/differences/flowchart-layout-merfolk.png" width="326" alt="merfolk: the same nodes in the same ranks, with curved edges and the Warehouse title at the cluster&#x27;s left"></td>
</tr>
</table>

The same source asking for dagre: Mermaid changes engine, merfolk does not (`MF2008`).

```text
---
config:
  layout: dagre
---
flowchart TD
    A[Order placed] --> B{In stock?}
    B -->|Yes| C[Pack]
    B -->|No| D[Back-order]
    D --> E[Notify customer]
    C --> F[Ship]
    E --> F
    subgraph Warehouse
        C
        F
    end
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/flowchart-dagre-mermaid.png" width="400" alt="Mermaid with dagre: the diamond centred, Back-order and Notify customer to the right, Notify customer&#x27;s edge curving into Ship inside the Warehouse cluster"></td>
<td valign="top"><img src="images/differences/flowchart-dagre-merfolk.png" width="293" alt="merfolk: the same picture as without the setting"></td>
</tr>
</table>

### Architecture: a grid, not a force layout

*Deliberate.* Mermaid places architecture services with cytoscape's fcose, a force-directed solver whose result depends on random numbers and moves when the source is edited. merfolk ports Pele's grid placement: each edge's named sides decide where the next service goes, `align` hints are followed, and parts no edge joins wrap into rows. Every side an edge names is kept; the distances, and where unconnected services go, differ.

```text
architecture-beta
    group api(cloud)[API]
    service gateway(internet)[Gateway] in api
    service app(server)[App] in api
    service db(database)[Database] in api
    service cache(disk)[Cache] in api
    service logs(disk)[Logs]
    service backup(database)[Backup]
    gateway:R --> L:app
    app:B --> T:db
    db:L --> R:cache
    cache:T --> B:gateway
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/architecture-layout-mermaid.png" width="356" alt="Mermaid: the API group with its four services in a square at the bottom right, Backup and Logs scattered above and to the left"></td>
<td valign="top"><img src="images/differences/architecture-layout-merfolk.png" width="400" alt="merfolk: Logs and Backup in a row on the left, the API group with the same square of four services on the right"></td>
</tr>
</table>

The group's border is a different colour too: merfolk draws every family in its one look (see [Look and theme](#look-and-theme)). Why: [the architecture design](design/2026-11-22-architecture-and-packet-diagrams.md), choices 1 and 2.

### Mindmap layout

*Deliberate.* Mermaid lays a mindmap out with cose-bilkent, another force-directed layout started from random positions, so the same source can come out differently. merfolk ports Pele's mindmap tree: the root's branches split to its left and right, each subtree in a band of its own, so a mindmap reads outwards from the middle instead of radiating in every direction.

```text
mindmap
  root((Launch))
    Product
      Pricing
      Docs
    Marketing
      Blog post
      Newsletter
    Support
      FAQ
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/mindmap-layout-mermaid.png" width="400" alt="Mermaid: Launch in the middle, Support above, Marketing to the lower left, Product to the lower right, straight tapering links"></td>
<td valign="top"><img src="images/differences/mindmap-layout-merfolk.png" width="370" alt="merfolk: Launch in the middle, Marketing and Support to the left with their children further left, Product to the right with Pricing and Docs, curved links"></td>
</tr>
</table>

Why: [the mindmaps and timelines design](design/2026-11-22-mindmaps-and-timelines.md), choice 7.

### At a phone's width

*Deliberate.* Mermaid draws a diagram at one size and lets the page scale it. A merfolk view knows how wide it is, and when a diagram as written would be too small to read there, it lays it out again to fit: a flowchart turns from left-to-right to top-to-bottom, labels wrap, a mindmap becomes an outline, a sequence diagram pins its participants, and so on. merfolk reports each change it made, and editors and exports can turn this off (`MermaidAdaptation`). Here merfolk's view is 360 points wide, a common phone width; Mermaid's picture is drawn smaller than the others on this page, so it fits.

```text
flowchart LR
    A[Sign up] --> B[Confirm email] --> C[Choose a plan] --> D[Add payment] --> E[Invite team] --> F[Done]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk, in a view 360 points wide</th></tr>
<tr>
<td valign="top"><img src="images/differences/phone-width-mermaid.png" width="400" alt="Mermaid: six boxes in one row, left to right, too wide for a phone"></td>
<td valign="top"><img src="images/differences/phone-width-merfolk.png" width="190" alt="merfolk at 360 points: the same six boxes in one column, top to bottom"></td>
</tr>
</table>

Why: [the decision on the default layout engine and adaptive layout](decisions/0007-default-layout-engine-and-adaptive-policy.md) and [the phone-fit planner design](design/2026-11-21-phone-fit-planner-tier-1.md).

## Look and theme

### One look

*Deliberate.* merfolk draws one look, neo-lite: Mermaid 12's default for flowcharts (the `redux-color` palette and the `neo` look) with the system font, in light and dark. A source's `theme`, `look` and `fontFamily` are read and ignored, each with an `MF2008` note; light or dark follows the app. Mermaid's `themeVariables` are applied, so a source (or the app) can still recolour any token by Mermaid's own names.

```text
---
config:
  theme: forest
  look: handDrawn
---
flowchart LR
    A[Draft] --> B[Review] --> C[Publish]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/theme-ignored-mermaid.png" width="400" alt="Mermaid: hand-drawn green boxes with hatched fills, as the forest theme and handDrawn look ask"></td>
<td valign="top"><img src="images/differences/theme-ignored-merfolk.png" width="354" alt="merfolk: plain white boxes with dark outlines, the neo-lite look"></td>
</tr>
</table>

Why: [the theming and look design](design/2026-11-01-theming-and-look.md), section 2; [the theming guide](theming.md) says how an app sets colours.

### The same look in every family

*Deliberate.* Mermaid 12.2.0 draws ten families (flowchart, class, ER, requirement, sequence, state and four beta types) in `redux-color` and `neo` by default, and the rest in its older `default` theme and `classic` look. merfolk draws every family in neo-lite, so a pie chart, a Gantt chart or a timeline has the colours a flowchart has.

```text
pie title Pets adopted
    "Dogs" : 386
    "Cats" : 85
    "Rats" : 15
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/classic-look-mermaid.png" width="397" alt="Mermaid: the pie in the default theme, pale lavender, cream and lime slices"></td>
<td valign="top"><img src="images/differences/classic-look-merfolk.png" width="400" alt="merfolk: the same pie in neo-lite, pink, teal and orange slices"></td>
</tr>
</table>

Sizes and positions follow each family's Mermaid renderer; only the colours and the font change. Why: [the theming and look design](design/2026-11-01-theming-and-look.md), section 2, item 4.

### Fonts

*Deliberate.* Mermaid's text is in the font its theme names: Recursive, then Arial, for its redux themes, and Trebuchet MS, then Verdana and Arial, for its default theme. merfolk uses the platform's system font, which the app can change (`MermaidStyle`'s font). Text is measured with that font, so a long label wraps where it fits on the device, not where it would in a browser. Visible in every pair on this page.

## Labels

### HTML in labels is drawn as text

*Deliberate.* Mermaid draws labels as HTML: `<b>`, `<i>`, `<span style=…>` and most other tags are interpreted, after DOMPurify has removed what it considers unsafe. merfolk never interprets HTML. `<br>` (and `<br/>`, `<br />`) breaks a line, Markdown labels (`` "`**bold**`" ``) are styled, and every other tag is drawn as the text it is. A diagram from a model or a user cannot inject markup, and there is no HTML engine to run.

```text
flowchart LR
    A["<b>Bold</b> and <i>italic</i>"] --> B["One line<br>and another"]
    B --> C["<span style='color:red'>Red</span> text"]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/html-labels-mermaid.png" width="376" alt="Mermaid: Bold in bold and italic in italics, a two-line label, Red in red"></td>
<td valign="top"><img src="images/differences/html-labels-merfolk.png" width="400" alt="merfolk: the tags shown as written, the br still breaks the line"></td>
</tr>
</table>

For emphasis that both draw, use a Markdown label: ``A["`**Bold** and *italic*`"]``. Why: [flowchart parser choice 3](../conformance/README.md#the-flowchart-parser) and [the README](../README.md#diagrams).

### DOMPurify and the attribute-quote rewrite are not ported

*Deliberate.* Before Mermaid stores a label it runs it through DOMPurify, which rewrites HTML (`<` becomes `&lt;` in some places, attribute quotes change, unknown tags are dropped), and its preprocessing rewrites quotes inside tags. merfolk keeps the label as written. This changes no picture merfolk draws, since merfolk draws the text either way, but it is why a handful of harvested sources hold a different label in Mermaid's database than in merfolk's: they are the only disagreements in the README's "Agrees" counts (six flowcharts, three class diagrams, five mindmaps and five state diagrams, plus one flowchart and one state diagram that only Mermaid's quote rewriting makes legal or changes). [The oracle's categories](../conformance/README.md#categories) count them as `html-label`.

## Configuration and frontmatter

### YAML merfolk's frontmatter reader does not read

*Planned.* merfolk reads frontmatter with js-yaml's rules, but not all of YAML: anchors and aliases, tags, block scalars, complex keys, and flow collections as keys are not read yet. Such frontmatter is ignored as a whole, with an `MF2004` warning, and the diagram is drawn with the defaults. Mermaid reads all of it.

```text
---
config:
  themeVariables:
    mainBkg: &brand "#ffcc00"
    nodeBorder: *brand
---
flowchart LR
    A[Brand colour] --> B[Same colour]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/frontmatter-anchor-mermaid.png" width="373" alt="Mermaid: both boxes filled yellow, the colour the anchor and alias share"></td>
<td valign="top"><img src="images/differences/frontmatter-anchor-merfolk.png" width="381" alt="merfolk: plain white boxes, the frontmatter ignored"></td>
</tr>
</table>

Why: [flowchart parser choice 6](../conformance/README.md#styles-classes-click-configuration-accessibility-and-markdown) and [conformance/diagnostics.md, `MF2004`](../conformance/diagnostics.md#mf2004).

### A flowchart's frontmatter title is not drawn

*Open question.* Mermaid draws a frontmatter `title:` above a flowchart. merfolk keeps it as the diagram's accessibility label (when there is no `accTitle`) and does not draw it. Families with a `title` statement of their own (pie, Gantt, XY, and others) draw it, as Mermaid does.

```text
---
title: Checkout
---
flowchart LR
    A[Cart] --> B[Pay] --> C[Receipt]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/frontmatter-title-mermaid.png" width="390" alt="Mermaid: Checkout written above the three boxes"></td>
<td valign="top"><img src="images/differences/frontmatter-title-merfolk.png" width="400" alt="merfolk: the three boxes, no title"></td>
</tr>
</table>

### Settings merfolk does not use

*Planned where marked in the README, deliberate otherwise.* merfolk uses the configuration keys that change what it draws (each family's design lists them) and reports every other key with `MF2008`, an information note: the diagram is drawn, the setting is not applied. Among them: `theme`, `look` and `fontFamily` (above), `layout`, `securityLevel`, `htmlLabels`, and the `er:` and `journey:` settings, which are planned. A number outside the range merfolk accepts is clamped, with an `MF2008` warning.

## Errors

### A broken statement is skipped, not the whole diagram

*Deliberate.* Mermaid rejects a source with any syntax error and draws its error picture. merfolk's views parse leniently: a broken or unsupported statement is skipped with a warning, and the rest is drawn, so a model's half-right diagram still shows something useful. `Merfolk.validate` and strict mode reject the source as Mermaid does, and say where and why (here `MF1003` at the `(`, with a hint to quote the label).

```text
flowchart LR
    A[Start] --> B[Middle]
    B --> C[End (done)]
    B --> D[Other end]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/lenient-parsing-mermaid.png" width="341" alt="Mermaid: its error picture, Syntax error in text, with the parse error"></td>
<td valign="top"><img src="images/differences/lenient-parsing-merfolk.png" width="400" alt="merfolk: Start, Middle and Other end, the broken edge to End (done) left out"></td>
</tr>
</table>

Why: [the native architecture](design/2026-11-16-native-architecture.md) and [the validation design](design/2026-11-29-validation.md).

### Sankey links that close a loop

*Deliberate.* Mermaid's parser accepts a Sankey diagram with a loop, then d3-sankey throws `circular link` and Mermaid draws its error picture (it says "Syntax error in text", though the source parsed). merfolk leaves out each link that would close a loop, with an `MF2681` warning naming it, and draws the rest.

```text
sankey
Source,Plant,10
Plant,Grid,8
Grid,Plant,2
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/sankey-loop-mermaid.png" width="324" alt="Mermaid: the error picture, Syntax error in text"></td>
<td valign="top"><img src="images/differences/sankey-loop-merfolk.png" width="400" alt="merfolk: Source to Plant to Grid, the Grid to Plant link left out"></td>
</tr>
</table>

Why: [the Sankey design](design/2026-11-22-sankey-diagrams.md), choice 6. Requirement diagrams do the same with a relationship to a missing name, and C4 diagrams with elements Mermaid's renderer fails on: merfolk leaves that part out and draws the rest.

## Each family

### Gantt: the today line

*Deliberate.* Mermaid draws a red line at today's date, from the browser's clock. merfolk's core never reads a clock: the app passes the time (`MermaidOptions(now = …)`), and only then is there a today line. Without it, what Mermaid takes from today (a task after an id that does not exist, a field the `dateFormat` leaves out) is 1 January 1970. The pictures were made on 2026-12-09, and merfolk was given no time.

```text
gantt
    dateFormat YYYY-MM-DD
    title Release plan
    section Build
        Code     :a, 2026-12-01, 6d
        Test     :b, after a, 5d
    section Ship
        Release  :c, after b, 3d
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/gantt-today-mermaid.png" width="400" alt="Mermaid: the three tasks with a red today line on 9 December"></td>
<td valign="top"><img src="images/differences/gantt-today-merfolk.png" width="302" alt="merfolk: the same three tasks, no today line"></td>
</tr>
</table>

Why: [the Gantt design](design/2026-11-22-gantt-charts.md), choice 3. merfolk also reads every date as Mermaid does in a browser set to UTC, so a chart never shifts by a day with the device's time zone.

### Links, `click` and link menus

*Deliberate.* Mermaid opens a `click` link or calls a `click` callback in the page, and shows a sequence participant's `link`/`links` menu as a popup. merfolk never opens a link or calls anything: it hands the URL, target, tooltip and callback name to the app's tap handler as data ([the README](../README.md#links-in-diagrams-open-them-yourself-carefully) says why, and how to open them safely). A sequence diagram's link menus are in the model; tap events do not carry them yet (*planned*). No pictures: both draw the same diagram, and the difference is what a tap does.

### Entity relationship and user journey settings

*Planned.* The `er:` and `journey:` configuration sections are read and not used yet (`MF2008`); merfolk draws those families with Mermaid's default settings.

### Timelines

*Deliberate.* Mermaid groups a timeline's periods by section name, so two sections with the same name each draw every period of that name, and it draws no period declared before the first section. merfolk keeps each period under the section it was declared in, and draws periods before the first section in neutral colours, as Pele does. Why: [the mindmaps and timelines design](design/2026-11-22-mindmaps-and-timelines.md), choice 9.

### Kanban, requirement and C4

Small drawing differences, each where Mermaid's own picture is broken or unreadable: a kanban ticket and assignee too wide for one row are stacked instead of drawn over each other, the eleventh column on gets a colour instead of black, a requirement label taller than one line is stacked instead of overlapping, a C4 person's edge follows its exact outline. Listed in [the kanban and requirement design](design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid) and [the C4 design](design/2026-11-22-c4-diagrams.md).

## Smaller differences

| What | merfolk | Status |
|---|---|---|
| Limits | Each render has a work budget, the same on every device (`MF3004`), and the parser has limits on source length, nodes, edges and nesting (`MF3001` to `MF3003`), which the app can change. Mermaid has `maxTextSize` and `maxEdges`. | deliberate ([render limits](design/2026-12-01-render-limits.md)) |
| Tooltips | Handed to the tap handler; nothing shows on hover. | deliberate |
| Animation | Edge `animate` and `animation` shape data is read and kept in the model; edges are drawn still. | open question |
| Accessibility | Every node, edge, participant and slice is a screen-reader element, announced by `accTitle`/`accDescr` or a summary. Mermaid adds the title and description to the SVG only. | deliberate ([accessibility](accessibility.md)) |
| Where Mermaid's drawing has bugs | merfolk ports Mermaid's renderers with their sizes and positions, quirks included, except where the result is broken (overlapping labels, unreadable colours); each family's design lists those. | deliberate |

The full record of every choice, family by family, is in [conformance/README.md](../conformance/README.md) ("Choices made where the docs were open") and the [design documents](design/).
