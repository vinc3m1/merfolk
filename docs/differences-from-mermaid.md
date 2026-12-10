# Differences from Mermaid

Everything merfolk does not do the way Mermaid 12.2.0 does: what differs, why, whether it will change, and what it looks like. Each entry has a small source and, where the difference shows, two pictures of it: Mermaid 12.2.0 on the left, merfolk on the right.

- **Date**: 2026-12-09T01:27-08:00 (first version)
- **Revised**: 2026-12-09T01:50-08:00 (review fixes, brought up to date with main: labels are compared as DOMPurify writes them and the attribute-quote rewrite is ported, so every harvested source agrees; the beta types' decision record is number 0013, with the header test and treemap's and Ishikawa's warnings; the intro says where strict parsing still differs; new entries for entity codes, the frontmatter title in seven families (with a sequence pair), more YAML, the icon frame and label background, more sources Mermaid fails to draw, limits, curves, style properties and mismatched edge ends; fcose and cose-bilkent are seeded; where `MF2681` appears)
- **Revised**: 2026-12-09T02:11-08:00 (the `er:` and `journey:` settings are used: the entry says which differences remain)
- **Revised**: 2026-12-09T02:15-08:00 (info diagrams are drawn: 22 families, info leaves "Being added", a new entry "Info diagrams" with a picture pair (its canvas, its accessibility texts, its half canvas on a phone), and info among the types whose frontmatter title neither draws)
- **Revised**: 2026-12-09T02:29-08:00 (Ishikawa diagrams are supported, 23 families, with Mermaid's warning that their syntax may change; their one change to Mermaid's drawing, a short cause's box moved off the head, under "Each family")
- **Revised**: 2026-12-09T02:36-08:00 (treemaps are drawn: 23 families, treemap leaves "Being added", a new entry "Treemaps" with its deliberate differences, treemaps among the types that draw the frontmatter title; Mermaid's beta-policy test cited as evidence for treemap and Ishikawa)
- **Revised**: 2026-12-09T02:40-08:00 ("Settings merfolk does not use" no longer calls the `er:` and `journey:` settings planned: they are used, as the entry on them says)
- **Revised**: 2026-12-09T03:07-08:00 (settings merfolk does not use: Sankey, packet, block and architecture diagrams keep the default for a number out of range, rather than clamping it)
- **Revised**: 2026-12-09T03:20-08:00 (event modeling diagrams are supported, 24 families, and leave "Being added"; a new entry under "Each family" with a picture pair: a box moved off an earlier box of its lane, lane labels wrapped; event modeling among the types whose frontmatter title neither draws)
- **Revised**: 2026-12-09T03:42-08:00 (treemaps merged after event modeling: 25 families, "Being added" is gone, since every type Mermaid 12.2.0 calls stable is drawn; Ishikawa and treemap share the paragraph on close calls under "Supported")
- **Revised**: 2026-12-09T03:50-08:00 (the intro says the corpus checks reading only, and links the feature pages, which list every feature with its status; DOMPurify can change Mermaid's picture, and in a Sankey diagram which nodes it draws)
- **Revised**: 2026-12-09T04:00-08:00 (icons follow one rule: Drawn differently where merfolk draws a placeholder (flowchart icons and images, architecture icons other than the five built-in ones), Supported where Mermaid draws no icon either (mindmaps, kanban boards); why: not decided yet)
- **Revised**: 2026-12-09T04:01-08:00 (the corpus compares a few numbers of the drawing for four types, not Sankey alone)
- **Revised**: 2026-12-09T04:04-08:00 (the status words are the feature pages' (deliberate, not yet, not decided yet) in place of planned and open question; settings merfolk does not use point at their rows instead of marks the README does not have)
- **Revised**: 2026-12-09T04:05-08:00 (where strict mode does not give Mermaid's verdict: every case known today, in one place, linked from the intro and the README)
- **Revised**: 2026-12-09T04:06-08:00 (treemaps compare layout numbers too)
- **Revised**: 2026-12-09T04:06-08:00 (radar and architecture: merfolk draws them today, and whether it keeps them while Mermaid calls them beta is not decided yet, said plainly)
- **Revised**: 2026-12-09T23:11-08:00 (radar and architecture stay, listed as beta: the owner's decision)
- **Revised**: 2026-12-09T04:08-08:00 (a completeness check against Mermaid 12.2.0: "The rest of Mermaid's registry" accounts for its four entries that are no diagram type (`flowchart-elk`, `flowchart-v2`, `error`, `---`) and its two layout packages; mindmap layout says `layout: tidy-tree` is ignored; math drawn as text joins the smaller differences)
- **Revised**: 2026-12-09T04:09-08:00 (where strict mode does not give Mermaid's verdict: the diagram types merfolk does not draw, and what `merfolk check` says of them)
- **Revised**: 2026-12-09T04:17-08:00 (`merfolk check`'s first line no longer says Mermaid rejects a diagram type merfolk does not draw: it says merfolk cannot tell, so that part of the entry is done)
- **Revised**: 2026-12-09T04:35-08:00 (`merfolk check`'s first line says Mermaid accepts its `error` diagram and rejects a source that still starts with `---`; past a limit it says merfolk cannot tell; the cases where it still says Mermaid rejects a source Mermaid accepts are named, and a git graph `merge` with one of merfolk's made-up ids joins them)

merfolk's strict parser (`Merfolk.validate`, and strict mode) reads Mermaid's language as Mermaid does: it accepts and rejects the same sources, and reads the same diagram from them. The [conformance corpus](../conformance/README.md) checks this on thousands of sources from Mermaid's own repository: on every one, merfolk gives the same verdict and, where both accept, the same parsed diagram. The corpus checks reading: apart from a few numbers for five types ([which](features/README.md#what-reads-the-same-as-mermaid-means)), it never compares what is drawn, which is what this page is about. Two kinds of exception are listed below: the sources where strict mode does not give Mermaid's verdict, such as [YAML merfolk does not read](#yaml-merfolk-does-not-read), a theme colour in a pie chart that is not a colour, or a diagram past merfolk's size limits ([every case known today](#where-strict-mode-does-not-give-mermaids-verdict)), and merfolk's views, which parse leniently and draw what they can of a source Mermaid rejects ([Errors](#errors)). The other differences are in what is drawn, and in the few things merfolk reads but does not act on.

This page shows the differences that matter most, with pictures. For every feature of every diagram type, one row each, with its status (Supported, Drawn differently, Data only, Ignored or Not supported) and why, see [what merfolk supports](features/README.md); its rows link back to the entries here.

**How the pictures were made.** Both sides are real renders of the same source. Mermaid's: `mermaid@12.2.0` in headless Chromium, default configuration, at twice the page's pixel density. merfolk's: Android's renderer drawing what the core makes of the source, through `MermaidDiagram.render`, on the JVM (Robolectric), at two pixels a point, laid out as written unless the entry says otherwise. Text is in each side's own font: the fonts Mermaid's themes name, as Chromium finds them, and Roboto on Android. The generator is in [tools/differences/](../tools/differences/README.md), so the pictures can be drawn again after any change.

**Status** says what to expect, in the words the [feature pages](features/README.md#why) use for why:

- *deliberate*: merfolk chose this and means to keep it;
- *not yet*: merfolk means to close the gap, and has not yet;
- *not decided yet*: whether merfolk will close the gap is not decided.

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

> **The rule, since 2026-12-09.** merfolk builds and ships only the diagram types that are stable in Mermaid 12.2.0. The types Mermaid still marks beta are deliberately not built until Mermaid graduates them; this is checked again on each Mermaid upgrade. Radar and architecture are beta types merfolk built before the rule. They stay supported, listed as beta in Mermaid: the owner decided this on 2026-12-09, since dropping them would break apps that draw them. The reasoning is in [the decision record on Mermaid's beta diagram types](decisions/0013-mermaid-beta-diagram-types.md).

The test is the header: a type is beta when Mermaid 12.2.0 takes it only under a header ending in `-beta`. Once Mermaid also takes the plain word, the type counts as stable.

**This section is the one place to update** when a type is added, or when Mermaid graduates one.

### Supported

The 25 families in the [README's table](../README.md#diagrams). Two of them are still beta in Mermaid 12.2.0, and merfolk supports them as Mermaid has them:

| Type | Header | Why it counts as beta |
|---|---|---|
| Radar | `radar-beta` | Mermaid's detector and grammar take only `radar-beta`. |
| Architecture | `architecture-beta` | Mermaid's grammar takes only `architecture-beta` (its detector would also match `architecture`, which the grammar then rejects). |

`xychart-beta`, `sankey-beta`, `block-beta` and `packet-beta` are older spellings of headers Mermaid has since made stable (`xychart`, `sankey`, `block`, `packet`); merfolk reads both.

Ishikawa (fishbone) diagrams (`ishikawa`, `ishikawa-beta`) and treemaps (`treemap`, `treemap-beta`) count as stable by the header test, but they are close calls. Mermaid 12.2.0 takes their plain headers, and Mermaid's own test of its beta policy (`packages/mermaid/src/diagram-api/diagram-beta-policy.spec.ts`) lists both among the diagrams that graduated, with Sankey, packet, XY chart and block. (The same list names architecture, whose detector takes the plain header but whose grammar still takes only `architecture-beta`, so the list speaks for the detectors.) But Mermaid's own pages for both write every example with `ishikawa-beta` and `treemap-beta`, and carry the warning the Venn and swimlane pages do: "This is a new diagram type in Mermaid. Its syntax may evolve in future versions." Mermaid's changelog never announced either graduation, as it did XY chart's, block's and Sankey's. So their syntax may change in a later Mermaid release, as a beta type's may, and merfolk would follow on that upgrade; what differs is that a source written with the plain header works in Mermaid today. [The decision record](decisions/0013-mermaid-beta-diagram-types.md#treemap-and-ishikawa-stable-by-the-keyword-but-mermaids-pages-warn) has the evidence. merfolk draws both today, but whether it keeps counting them as stable is not settled for good: they could still move to the types not built, as beta types are.

### Not built while Mermaid calls them beta

*Deliberate.* Each of these is a beta in Mermaid 12.2.0: Mermaid takes it only under a header ending in `-beta`, and may still change its syntax. merfolk fails each with `MF1001`, which names the type, so an app can show the source as text instead. No pictures: merfolk draws none of them.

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

### The rest of Mermaid's registry

The lists above, with the 25 families, cover every diagram type Mermaid 12.2.0 registers. Its registry has four other entries, none of them a diagram type of its own:

| Entry | What it is | merfolk |
|---|---|---|
| `flowchart-elk` | A flowchart header that asks for the ELK layout. | Read as a flowchart, laid out with Pele's layout, with an `MF2008` note ([layout](#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| `flowchart-v2` | The id of `graph` and `flowchart`. | The flowchart family. |
| `error` | A source that is the word `error` alone, in any case: Mermaid's own error diagram, which it accepts and draws as its error picture. | Fails with `MF1001`, and nothing is drawn; `merfolk check` says Mermaid accepts it. *Deliberate*: it is how Mermaid shows its own failures, not something to write. |
| `---` | A source that still starts with `---` once frontmatter is read: a frontmatter block that is not closed or not at the start. | Both reject it: Mermaid with "Diagrams beginning with --- are not valid", merfolk with `MF1001`, and `merfolk check` says Mermaid rejects it. |

Mermaid's two layout packages, `@mermaid-js/layout-elk` and `@mermaid-js/layout-tidy-tree`, are not diagram types either: `layout: elk` is under [layout](#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre), and `layout: tidy-tree` under [mindmap layout](#mindmap-layout).

## Icons and images

merfolk never fetches anything from the network, and bundles no icon packs or icon fonts. So it cannot draw an icon or image that Mermaid would load from an icon pack, a font or a URL.

**What it would take:** an API through which the app supplies icons and images (a name or URL in, a picture out), drawn where the placeholder is now. *Not decided yet:* whether to offer one, and in what shape.

### Flowchart icon and image shapes

*Not decided yet: drawing them waits on the icon question above.* A node with `icon:` or `img:` shape data is drawn as a placeholder: a box with a cross, at the size and in the frame (`form`) Mermaid gives it, with its label where Mermaid puts it. Mermaid draws its `?` icon for an icon pack it has not been given (here, Font Awesome), and fetches the image.

Two more things differ in the pictures. Mermaid draws the `circle` frame too, but in the node's fill colour (white here, so it does not show on white); merfolk outlines the frame in the node border's colour, so the placeholder reads as a node. And Mermaid puts a grey background behind an icon's or image's label; merfolk draws the label on nothing.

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

*No difference in what is drawn today.* Whether merfolk would draw it, should Mermaid start to, is not decided yet, as above. merfolk keeps a mindmap node's `::icon(…)` in its model and does not draw it. Mermaid 12.2.0 does not draw it either: it keeps the icon in its database and hands it to its renderer, but none of its mindmap node shapes draws one (seen in the render below, and in its source). The pictures differ only in layout (see [Mindmap layout](#mindmap-layout)).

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

*No difference for Mermaid's five built-in icons, which are drawn as Mermaid draws them; not decided yet for the rest, drawn as a placeholder.* merfolk draws Mermaid's built-in icons (`cloud`, `database`, `disk`, `internet`, `server`) as Mermaid does. Any other name belongs to an icon pack, which Mermaid also needs the page to register: without it Mermaid draws `?`, and merfolk draws the blue square labelled with the icon's name after its pack prefix.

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

*Deliberate.* Mermaid places architecture services with cytoscape's fcose, a force-directed solver. Mermaid 12.2.0 seeds its random numbers (`architecture.seed`, 1 by default), so the same source always gives the same layout; but the layout moves around when the source is edited, since nothing ties a service to the side of its neighbour the edge names. merfolk ports Pele's grid placement: each edge's named sides decide where the next service goes, `align` hints are followed, and parts no edge joins wrap into rows. Every side an edge names is kept; the distances, and where unconnected services go, differ.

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

*Deliberate.* Mermaid lays a mindmap out with cose-bilkent, another force-directed layout. Its starting positions come from a fixed sequence of numbers that starts again on each page load, so a page drawing one mindmap gets the same picture every time, but where each branch goes can change with any edit to the source, and with what else the page laid out before it. merfolk ports Pele's mindmap tree: the root's branches split to its left and right, each subtree in a band of its own, so a mindmap reads outwards from the middle instead of radiating in every direction.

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

A mindmap's `layout: tidy-tree` is ignored, with an `MF2008` note: Mermaid draws a tidy tree only when the page has also registered its separate `@mermaid-js/layout-tidy-tree` package, and merfolk always draws its own tree ([mindmap features](features/mindmap.md)).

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

### DOMPurify is not ported

*Deliberate.* Before Mermaid stores most labels it runs them through DOMPurify, which rewrites HTML: `<` that does not start a tag becomes `&lt;`, `<br/>` becomes `<br>`, attributes get double quotes, unknown tags are dropped. merfolk keeps the label as written. merfolk draws the text either way (above), but where Mermaid draws the sanitised text the two pictures can differ: an XY chart title `a<br/>b` is drawn `a<br>b` by Mermaid ([XY chart](features/xychart.md#not-in-mermaids-docs)), and in a Sankey diagram a name the sanitiser changes (`<script>x</script>B` becomes `B`) can make Mermaid join two nodes that merfolk keeps apart ([Sankey](features/sankey.md#not-in-mermaids-docs)). The conformance corpus compares labels as DOMPurify would write merfolk's ("[Labels Mermaid sanitised](../conformance/README.md#labels-mermaid-sanitised)"), so such a label counts as read the same, which is why the corpus does not catch the Sankey case; since 2026-12-09 merfolk reads every harvested source of every family as Mermaid does (same verdict, same parsed diagram).

Mermaid's other rewrite of HTML is ported: its preprocessing changes the quotes of attributes inside a tag, which can change an id or make a source legal, and merfolk does the same ([flowchart parser choice 2](../conformance/README.md#the-flowchart-parser)).

### Entity codes are drawn as written

*Not decided yet.* Mermaid's documentation teaches `#quot;`, `#amp;`, `#9829;` and the like as the way to put a quote, an ampersand or a symbol in a label, and Mermaid draws the character. merfolk reads them as Mermaid does (so `A#quot;B` is one name, as in Mermaid) and keeps them in its model as written, and its scene draws the code, not the character. Every family does the same.

```text
flowchart LR
    A["Fish #amp; chips"] --> B["#quot;Fresh#quot; #9829;"]
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/entity-codes-mermaid.png" width="392" alt="Mermaid: Fish &amp; chips, and &quot;Fresh&quot; with a heart"></td>
<td valign="top"><img src="images/differences/entity-codes-merfolk.png" width="400" alt="merfolk: Fish #amp; chips, and #quot;Fresh#quot; #9829; as written, over two lines"></td>
</tr>
</table>

Where the syntax allows, write the character itself: both draw `"Fish & chips"` and `♥` alike. A `"` inside a quoted label has no other spelling than `#quot;`. Why: [flowchart parser choice 2](../conformance/README.md#the-flowchart-parser) ("Entity codes inside labels stay as written") and each family's design (for example [the sequence diagrams design](design/2026-11-22-sequence-diagrams.md)).

## Configuration and frontmatter

### YAML merfolk does not read

*Not yet.* merfolk reads frontmatter with js-yaml's rules, but not all of YAML. Not read yet: anchors and aliases, tags, block scalars (`|`, `>`), plain scalars over several lines, text after a quoted scalar over several lines on its closing line, complex keys (`? `), flow collections as keys, and nested sequences on one line. Such frontmatter is ignored as a whole, with an `MF2004` warning, and the diagram is drawn with the defaults. Mermaid reads all of it.

The same reader reads shape and edge data (`@{ … }`) and kanban card metadata, with the same gaps and more: a collection, an anchor or a tag as a value, hex numbers (`0x10`), exponents (`1e3`), and in one-line data a key without a value (`@{ hello }`). Mermaid reads `0x10` as 16 and `1e3` as 1000. merfolk gives `MF2004` and, in its lenient views, leaves out the statement, so the node, edge or card is not drawn.

In strict mode each of these is an error, so here `Merfolk.validate` rejects a source Mermaid accepts.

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

Why: [flowchart parser choice 6](../conformance/README.md#styles-classes-click-configuration-accessibility-and-markdown), [the kanban design](design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid) and [conformance/diagnostics.md, `MF2004`](../conformance/diagnostics.md#mf2004).

### A frontmatter title is not drawn in seven families

*Not decided yet.* Mermaid 12.2.0 draws a frontmatter `title:` above a flowchart, sequence, class, state, ER, requirement or Gantt diagram. merfolk does not draw it in any of these. It keeps it as the diagram's accessibility label when there is no `accTitle` (a sequence or Gantt diagram's own `title` statement comes first), and draws only a `title` statement where the family has one.

Pie, XY, radar, quadrant, journey, git graph and packet diagrams and treemaps draw the frontmatter title when there is no `title` statement, as Mermaid does. Mermaid draws none for block, kanban, Sankey, timeline, mindmap, architecture, C4, info and event modeling diagrams, and neither does merfolk.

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

A sequence diagram, which has a `title` statement of its own:

```text
---
title: Checkout
---
sequenceDiagram
    Customer->>Shop: Pay
    Shop-->>Customer: Receipt
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/frontmatter-title-sequence-mermaid.png" width="400" alt="Mermaid: Checkout written above the two participants"></td>
<td valign="top"><img src="images/differences/frontmatter-title-sequence-merfolk.png" width="400" alt="merfolk: the two participants and their messages, no title"></td>
</tr>
</table>

### Settings merfolk does not use

*Deliberate for the look (`theme`, `look`, `fontFamily`) and for the settings of layouts merfolk does not run; for every other setting, its row on [the feature pages](features/README.md) says whether it is deliberate, not yet or not decided yet.* merfolk uses the configuration keys that change what it draws (each family's design lists them) and reports every other key with `MF2008`, an information note: the diagram is drawn, the setting is not applied. Among them: `theme`, `look` and `fontFamily` (above), `layout`, `securityLevel`, `htmlLabels`, and the `er:` and `journey:` keys merfolk does not draw with ([below](#entity-relationship-and-user-journey-settings)). A number outside the range merfolk accepts is clamped, with an `MF2008` warning; in Sankey, packet, block and architecture diagrams the default is kept instead, with an `MF2008` information.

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

### Where strict mode does not give Mermaid's verdict

Strict mode rejects what Mermaid 12.2.0 rejects, and on every source harvested from Mermaid's repository it gives Mermaid's verdict. But it does not always reject only what Mermaid rejects. These are all the cases known today where `Merfolk.validate`, `merfolk check` or strict mode gives another verdict than Mermaid's, or reads another diagram; a check in CI can fail on the first group although Mermaid draws the source. Each has a row on [the feature pages](features/README.md) with the details.

`merfolk check`'s first line gives Mermaid's verdict only where merfolk knows it: in the first group, for a diagram type merfolk does not read, YAML or syntax it does not support yet and its size limits, it says merfolk cannot tell whether Mermaid accepts the source. For the rows marked "the line says Mermaid rejects it" it does not know that strict mode is wrong, so it still says Mermaid 12.2.0 rejects the source.

Rejected by merfolk, accepted by Mermaid:

| What | Code | Why |
|---|---|---|
| A diagram type merfolk does not draw: the types Mermaid 12.2.0 calls beta ([above](#not-built-while-mermaid-calls-them-beta)), and Mermaid's `error` diagram ([its registry](#the-rest-of-mermaids-registry)). `mermaidAccepts` is false, since it is strict mode's verdict; `merfolk check`'s first line says merfolk does not read the type, which Mermaid draws, so it cannot say whether Mermaid accepts the source, and for the `error` diagram that Mermaid accepts it | error `MF1001` | deliberate |
| YAML merfolk does not read ([above](#yaml-merfolk-does-not-read)), in frontmatter, flowchart shape and edge data, sequence participant data and kanban metadata; and in flowchart shape data, a `label`, `icon`, `img`, `form`, `pos` or `constraint` that is not text, such as `label: 2024` | warning `MF2004` | not yet |
| Flowchart direction `BR` | warning `MF2004` | not yet |
| Flowchart edges whose two ends do not match (`x-- a -->`) | warning `MF2003` | not yet |
| A flowchart link to an edge's id (`C --> e1@{ animate: true }` where `e1` is an edge): Mermaid keeps a link with nothing at its end, which its layout cannot draw | warning `MF2003` | not decided yet |
| A theme colour that is not a colour, in the types Mermaid draws in its older `default` theme (pie charts, git graphs, timelines, radar charts and the others on [the common features page](features/common.md#settings)), when the source names no theme; the line says Mermaid rejects it | error `MF4001` | not yet |
| A quoted class name at the end of a requirement diagram's `class` line (`class a "hot"`); the line says Mermaid rejects it | error `MF1003` | not yet: a bug |
| A git graph `merge` whose `id:` is one of merfolk's made-up ids, such as `0-9e3779b` ([git graph](features/gitgraph.md#adding-custom-commit-id)); the line says Mermaid rejects it | error `MF1581` | deliberate: ids that never change |
| More than merfolk's size limits, where Mermaid has none: 2,000 nodes or other elements (`MF3002`), 500 edges, links or relations outside flowcharts (`MF3003`), 5,000 sequence messages and notes (`MF3009`), 10,000 class or ER members (`MF3010`), subgraphs or blocks nested 64 deep (`MF3007`) or 1,000 of them (`MF3008`), and the work budget (`MF3004`); an app can raise each ([limits](features/common.md#limits)) | error | deliberate |
| A diagram with nothing to draw, such as a header alone: strict mode accepts it, as Mermaid does, but `Merfolk.validate` and `merfolk check` fail it, since the phone shows an empty placeholder where Mermaid draws an empty picture | error `MF5002` | deliberate ([`MF5002`](../conformance/diagnostics.md#mf5002)) |

Accepted by merfolk, rejected by Mermaid:

| What | Code | Why |
|---|---|---|
| A packet diagram's `bitsPerRow` that is not a whole number, with a field ending on the bit a row's end falls inside (`bitsPerRow: 7.5` and `0-7: "a"`): merfolk uses rows of 32 bits, Mermaid fails ([packet](features/packet.md#a-bitsperrow-that-is-not-a-whole-number)) | info `MF2008` | not yet |

Accepted by both, read differently:

| What | Code | Why |
|---|---|---|
| A setting outside the range merfolk takes, in the types whose settings the corpus compares (Sankey, packet, kanban, architecture, event modeling and treemap diagrams): merfolk keeps its default or uses the nearer end, where Mermaid keeps the value as written. No harvested source has such a value. | `MF2008` | deliberate, so no setting can make a size merfolk's layout cannot take |

### Sankey links that close a loop

*Deliberate.* Mermaid's parser accepts a Sankey diagram with a loop, then d3-sankey throws `circular link` and Mermaid draws its error picture (it says "Syntax error in text", though the source parsed). merfolk leaves out each link that would close a loop and draws the rest. `Merfolk.validate` and `Merfolk.scene` give an `MF2681` warning naming each link left out; the views do not pass this warning on to the app yet (*not yet*): the diagnostics of `MermaidDiagram` hold the parser's warnings only, not the scene's.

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

Why: [the Sankey design](design/2026-11-22-sankey-diagrams.md), choice 6.

merfolk draws other sources Mermaid parses but then fails to draw:

- **Flowchart subgraphs that contain each other** (`MF2006`): Mermaid's layout throws; merfolk leaves out the link that would close the loop.
- **Gantt charts Mermaid cannot schedule** (`MF2521`, for example a first task with no start): Mermaid draws nothing; merfolk draws the tasks it can place.
- **Block diagrams with `columns 0` or a link to a diamond** (`MF2701`): Mermaid's renderer throws; merfolk lays out `columns 0` as `columns auto` and clips the link at the diamond.
- **XY bar values Mermaid's renderer throws on** (`showDataLabel` with a first series shorter than a bar series): merfolk draws the chart and leaves out those values.
- **Requirement relationships to a missing name, and C4 elements Mermaid's renderer fails on**: merfolk leaves that part out and draws the rest.

The codes are in [conformance/diagnostics.md](../conformance/diagnostics.md); `MF2006` and `MF2701` come from the parser and reach the views, while `MF2521`, like `MF2681`, comes from `Merfolk.scene` and does not reach them yet. The Gantt and XY cases are in [the Gantt design](design/2026-11-22-gantt-charts.md) and [the XY and radar design](design/2026-11-22-xy-and-radar-charts.md).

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

*Deliberate.* Mermaid opens a `click` link or calls a `click` callback in the page, and shows a sequence participant's `link`/`links` menu as a popup. merfolk never opens a link or calls anything: it hands the URL, target, tooltip and callback name to the app's tap handler as data ([the README](../README.md#links-in-diagrams-open-them-yourself-carefully) says why, and how to open them safely). A sequence diagram's link menus are in the model; tap events do not carry them yet (*not yet*). No pictures: both draw the same diagram, and the difference is what a tap does.

### Entity relationship and user journey settings

*Deliberate.* merfolk uses the `er:` and `journey:` settings Mermaid 12.2.0's renderers read (each design lists them; the rest are `MF2008` notes with the reason), with these differences:

- ER `nodeSpacing` and `rankSpacing` space merfolk's layout, as `flowchart.nodeSpacing` does for flowcharts. Mermaid 12.2.0 lays ER diagrams out with ELK by default, which ignores them ([the ER design](design/2026-11-22-er-diagrams.md), choice 13).
- With the journey's `textPlacement` set to `tspan` or `old`, Mermaid paints a section's name in its box's own fill, so it cannot be read, and a task's name white; merfolk keeps every name in the text colour. With `tspan` and a `taskFontSize` that has a unit (`"20px"`), Mermaid draws every line of a name at the same height; merfolk keeps the lines apart.
- A journey size or margin written as text (`width: "200"`) is ignored, with an `MF2008` note. Mermaid draws `width` and `height` written as text that is a number as that number, and joins the margins as text, which breaks its drawing ([the journey design](design/2026-11-22-journeys-and-quadrant-charts.md), "Where merfolk draws differently from Mermaid").

### Timelines

*Deliberate.* Mermaid groups a timeline's periods by section name, so two sections with the same name each draw every period of that name, and it draws no period declared before the first section. merfolk keeps each period under the section it was declared in, and draws periods before the first section in neutral colours, as Pele does. Why: [the mindmaps and timelines design](design/2026-11-22-mindmaps-and-timelines.md), choice 9.

### Ishikawa: a short cause's box is moved off the head

*Deliberate.* In the first pair of causes, next to the head, a cause with no causes of its own gets a short bone: a fifth of its side's length. When the other side of the diagram is much larger, that is about 15 points, and Mermaid draws the cause's box over the effect's head. merfolk moves the box out along its bone until it clears the head, and draws the bone to it. Every other overlap Mermaid's arithmetic makes is kept as written. Why: [the Ishikawa design](design/2026-12-09-ishikawa.md), choice 6.

```text
ishikawa
  Late delivery
  Weather
  Supplier
    Slow invoices
    Wrong parts
    Missing stock
    Late trucks
    Short staff
    Strikes
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/ishikawa-first-pair-mermaid.png" width="320" alt="Mermaid: the Weather box sits on top of the Late delivery head, its bone a short stub"></td>
<td valign="top"><img src="images/differences/ishikawa-first-pair-merfolk.png" width="312" alt="merfolk: the Weather box is above and to the left of the head, clear of it, on a longer bone"></td>
</tr>
</table>

### Event modeling: a box is moved off an earlier box of its lane, and lane labels wrap

*Deliberate.* Mermaid places each box from the one before it, overlapping it by 70, whatever lane that box is in. After a wide box, a short box in another lane and then one back in the first lane, the third box can start inside the first, and Mermaid draws it there, over the first box's text. merfolk starts a box no further left than 10 past the last box of its own lane, and every later box follows from there, so such a diagram is wider than Mermaid's. Every other placement rule is Mermaid's.

Mermaid draws each lane's label on one line, so a long one (a namespaced stream's, `Stream: <namespace>`) runs on under the boxes of its lane. merfolk wraps it at 210 points, before the first box at 250; the lanes keep Mermaid's heights.

Boxes are also narrower in merfolk: Mermaid sizes a box from its markup (the `<b></b>` around the name counts), merfolk from the text it draws.

```text
eventmodeling
  tf 01 cmd ACommandWithAVeryLongNameThatMakesItsBoxWide
  tf 02 evt OrderFulfilmentAndExpressShipping.E
  tf 03 cmd C
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/eventmodeling-boxes-mermaid.png" width="400" alt="Mermaid: the C box sits on top of the right end of the long command box, covering its last letters; the stream label is on one line"></td>
<td valign="top"><img src="images/differences/eventmodeling-boxes-merfolk.png" width="377" alt="merfolk: the C box starts just past the long command box, both names whole; the stream label wraps onto three lines"></td>
</tr>
</table>

Why: [the event modeling design](design/2026-12-09-event-modeling-diagrams.md), choices 4 and 7.

### Kanban, requirement and C4

Small drawing differences, each where Mermaid's own picture is broken or unreadable: a kanban ticket and assignee too wide for one row are stacked instead of drawn over each other, the eleventh column on gets a colour instead of black, a requirement label taller than one line is stacked instead of overlapping, a C4 person's edge follows its exact outline. Listed in [the kanban and requirement design](design/2026-11-22-kanban-boards-and-requirement-diagrams.md#where-merfolk-differs-from-mermaid) and [the C4 design](design/2026-11-22-c4-diagrams.md).

### Info diagrams

*Deliberate.* An info diagram draws the version of Mermaid that drew it: `v12.2.0`, in 32-point text centred on x 100. merfolk draws the version of Mermaid it follows, so with Mermaid 12.2.0 the text is the same. What differs:

- **The canvas is 400 by 100**, the size Mermaid's renderer asks for. Mermaid's SVG has no height and no view box, so a browser shows it 400 by 150 (the height it gives an SVG with none), with 50 more points empty below the text. In a 360-point row on a phone, merfolk's picture is 90 points tall instead of 135.
- **The title and accessibility texts reach the screen reader.** Mermaid reads `title`, `accTitle` and `accDescr` and drops them: its SVG has none of them. Neither draws them, but merfolk uses `accTitle`, else the `title` statement, else the frontmatter title, as the diagram's accessibility title, and `accDescr` as its description.
- **On a phone with a large minimum text size**, merfolk keeps only the left half of the canvas, 200 points wide, which holds the whole text, so the text is drawn larger. Mermaid always draws the whole canvas.

```text
info
```

<table>
<tr><th>Mermaid 12.2.0</th><th>merfolk</th></tr>
<tr>
<td valign="top"><img src="images/differences/info-canvas-mermaid.png" width="400" alt="Mermaid: v12.2.0 near the top left of a canvas 400 wide and 150 tall, empty below the text"></td>
<td valign="top"><img src="images/differences/info-canvas-merfolk.png" width="400" alt="merfolk: the same v12.2.0 at the same place, on a canvas 400 wide and 100 tall"></td>
</tr>
</table>

Why: [the info design](design/2026-12-09-info.md), choices 2, 3 and 5, and its section on phone width.

### Treemaps

*Deliberate.* merfolk lays treemaps out with d3's squarified treemap and writes their values with d3-format, both ported, so every tile and every value is Mermaid's: the conformance corpus compares each rectangle, colour slot and value text of all 50 harvested sources with what Mermaid drew. What differs:

- **A label on a tile with no fill is in the canvas's text colour.** A top-level leaf, and a section whose name Mermaid's colour scale cycles back to its transparent slot, are drawn with no fill, on the canvas. Mermaid keeps their labels in their slot's label colour, which in the dark theme is dark ink on a dark canvas; merfolk draws them in the title's colour. A class's `color` still wins.
- **A leaf's value shows a little less often.** merfolk checks that the value's line box fits inside the tile, where Mermaid checks its font size, which is a little smaller than the line.
- **No header over the tiles below.** A section too short for its 25-point header (one d3 left no room in) draws no name and no value. Mermaid draws its header anyway, over the tiles below it.
- **Limits.** Items past `maxNodes` (`MF3002`) and sections nested past `maxSubgraphDepth` (`MF3007`); Mermaid has neither.
- **Text is measured once.** A leaf's label is shrunk from its first measurement in proportion, and a section's name is cut by halving, where Mermaid measures again at each size and each character. With text whose width scales with its size the result is the same; a platform's hinting can move it by a point.

No pictures: the first shows only in the dark theme, which the pictures here do not use, and the others only on rare sources. Why: [the treemap design](design/2026-12-09-treemaps.md), choices 7, 11 and 12.

## Smaller differences

| What | merfolk | Status |
|---|---|---|
| Limits | Each render has a work budget, the same on every device (`MF3004`), and the parser has limits on source length (`MF3001`), nodes (`MF3002`), edges (`MF3003`), subgraph nesting and count (`MF3007`, `MF3008`), sequence messages (`MF3009`) and class or ER members (`MF3010`), which the app can change. Mermaid has `maxTextSize` and `maxEdges`. | deliberate ([render limits](design/2026-12-01-render-limits.md)) |
| Long labels | A label longer than 2,000 characters (UTF-16 units) is drawn as its first 1,999 and `…`, with an `MF3011` warning; Mermaid draws it whole. | deliberate ([`MF3011`](../conformance/diagnostics.md#mf3011)) |
| Curves | A `flowchart.curve` other than `basis`, `linear`, `step`, `stepBefore` and `stepAfter` (`cardinal`, `monotoneX`, `natural`, …) is drawn as merfolk's default curve, with an `MF2008` note; a `linkStyle … interpolate` curve the same, with no note. | not decided yet |
| Style properties | `style`, `classDef` and `linkStyle` properties other than `fill`, `stroke`, `color`, `stroke-width`, `stroke-dasharray`, `font-weight`, `font-style` and `font-size` (`opacity`, `rx`, …) are ignored, with no note. Mermaid applies them as CSS. | not decided yet |
| Edges whose two ends do not match | `x-- a -->` and `<-- a ---` are `MF2003`: strict mode rejects the source, and the lenient views leave the edge out. Mermaid accepts it and draws a plain arrow (by accident of its code). | not yet ([`MF2003`](../conformance/diagnostics.md#mf2003)) |
| Math | `$$x^2$$` in a label is drawn as the text it is, with no note. Mermaid draws it with KaTeX: its docs name flowcharts and sequence diagrams, and its renderer also draws math in state and class diagrams and kanban boards, whose labels go through the same HTML text code. | not yet ([labels and text](features/common.md#labels-and-text)) |
| Tooltips | Handed to the tap handler; nothing shows on hover. | deliberate |
| Animation | Edge `animate` and `animation` shape data is read and kept in the model; edges are drawn still. | not decided yet |
| Accessibility | Every node, edge, participant and slice is a screen-reader element, announced by `accTitle`/`accDescr` or a summary. Mermaid adds the title and description to the SVG only. | deliberate ([accessibility](accessibility.md)) |
| Where Mermaid's drawing has bugs | merfolk ports Mermaid's renderers with their sizes and positions, quirks included, except where the result is broken (overlapping labels, unreadable colours); each family's design lists those. | deliberate |

The full record of every choice, family by family, is in [conformance/README.md](../conformance/README.md) ("Choices made where the docs were open") and the [design documents](design/).
