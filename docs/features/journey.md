# User journeys: what merfolk supports

Every feature of Mermaid's user journey diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:53-08:00
- **Revised**: 2026-12-09T03:21-08:00 (review fixes: a journey with no tasks, task names that start with a keyword, `%%` after text, `click` and `style` in a journey, `primaryColor` and the section fills, when the cards are used, and the summary split by status)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)

| | |
|---|---|
| What it is | The steps people take to do something, grouped into sections, each step scored from 1 to 5 by how it feels, with the people who take part. |
| Starts with | `journey` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [28 of 28](../../conformance/fixtures/mermaid-journey/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (all 28 are accepted; none of them is a source Mermaid rejects), and reads the same diagram: the same title, sections, tasks (name, section, score and people), actors and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's journey database holds none, so a source's `journey:` settings or theme are not part of the check. A one-off run of 8,000 generated journey sources agreed with Mermaid too ([the design](../design/2026-11-22-journeys-and-quadrant-charts.md#checked-by)). This checks reading only. Drawing is checked against merfolk's own golden images (three journeys) and not in the one-off side-by-side audit, which did not cover journeys (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Where it is drawn differently | Positions follow Mermaid's own journey renderer, ported number for number, with the `journey:` settings it reads; text is in the app's font, so sizes differ a little. The colours are merfolk's one look, not the older theme Mermaid draws journeys in. In a view narrower than 440 points, which is any phone held upright, a journey of two or more tasks is stacked as cards ([below](#at-a-phones-width)). |
| Not supported | Three things, none of them journey syntax: more than 2,000 tasks (the whole diagram fails, error `MF3002`; [limits](#limits)), Mermaid's CSS classes and stylesheets, and settings set for every diagram from the web page (`mermaid.initialize`). Everything a journey source says is read as Mermaid reads it. |
| Drawn differently | A journey with no task and no title (the views show their empty placeholder), the section colours (merfolk's look; `primaryColor` and `secondaryColor` do not recolour them), scores above 5, below 0 or not a number, entity codes such as `#9829;`, the picture's edges, numbers outside the range a setting takes, `tspan` lines with a `taskFontSize` that has a unit, the name colours of the `tspan` and `old` text placements, and the cards at a phone's width. |
| Ignored | The font settings, `faceColor` and the actor colours, the list settings (`actorColours`, `sectionFills`, `sectionColours`), the sequence diagram's settings the schema shares, `useMaxWidth`, `theme`, `look`, `layout`, sizes written as text and font sizes in other CSS units: each with info `MF2008`. |
| More | [Mermaid's page](https://mermaid.js.org/syntax/userJourney.html) · [merfolk's journey design](../design/2026-11-22-journeys-and-quadrant-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#user-journeys) |

Mermaid 12.2.0's user journey page has one heading, an example and three short paragraphs: on sections, on the task syntax and on the score. The first tables follow what that page describes, then come [the look and colours](#look-and-colours), [every journey setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement, skipping it through the end of its line.

## User Journey Diagram

### The diagram and its title

| Feature | Example | Status | Details |
|---|---|---|---|
| A user journey | `journey` | Supported | Drawn as Mermaid lays it out: the people at the left, the tasks in one row from left to right with their section boxes above them, a timeline arrow under the row, and each task's face further down on a dashed line from its box. |
| `title` | `title My working day` | Supported | Bold, at the top, starting where the first task starts, at 28 points (Mermaid's `4ex`; [`titleFontSize`](#settings) changes it). Runs of spaces are shown as one, as Mermaid's SVG shows them. |
| `#` in a title | `title My #1 day` | Supported | `#` starts a comment, in Mermaid and in merfolk, so the title is "My". |
| The title on the header's line | `journey title My day` | Supported | |
| A journey with no tasks | `journey` alone; `journey` then `section Morning` | Drawn differently | merfolk draws a journey that has a task or a title (a `title` statement or a frontmatter title; a title alone is drawn over an empty journey). With neither, whether the source is the header alone, sections with no tasks, or only `accTitle` and `accDescr`, Mermaid accepts it and draws a picture with no tasks in it; merfolk's views show their empty placeholder, and `merfolk check` (`Merfolk.validate`) fails it with error `MF5002` ("The diagram has nothing to draw"), in strict and lenient mode alike. Why: deliberate, as for a header alone in every type ([common features](common.md#reading-a-source); [the validation design](../design/2026-11-29-validation.md)). |

### Sections

"Each user journey is split into sections."

| Feature | Example | Status | Details |
|---|---|---|---|
| `section` | `section Go to work` | Supported | A box over the section's tasks, with the name centred in it, in its fill: `fillType0` for the first section, `fillType1` for the next, and so on through `fillType6`, then round again, as Mermaid colours them ([colours](#look-and-colours)). |
| Tasks before the first section | `Wake up: 3: Me` before any `section` | Supported | No section box; the tasks take the first fill, as in Mermaid. |
| A section with no tasks | `section Empty` then `section Morning` | Supported | Nothing is drawn for it and it takes no fill, as in Mermaid, which draws a section box only over tasks. When no section has a task and there is no title, the whole journey has nothing to draw ([a journey with no tasks](#the-diagram-and-its-title)). |
| A section name used again | `section A` … `section B` … `section A` | Supported | A new box each time, with the next fill, as Mermaid draws it. |
| A colon in a section name | `section Morning: early` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Tasks

"Tasks syntax is `Task name: <score>: <comma separated list of actors>`."

| Feature | Example | Status | Details |
|---|---|---|---|
| A task | `Make tea: 5: Me` | Supported | A box with the name in it, a dashed line from the box down to the task's face, and a dot on the box's top edge for each person. |
| A task with no people | `Make tea: 5` | Supported | No dots. |
| A long task name | `Walk to the station and catch the train: 3: Me` | Supported | Wrapped at the box's width (150, or [`width`](#settings)) and centred, as Mermaid's HTML label wraps it. |
| A task without `:` | `Make tea` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected ':' and a score after the task"). |
| A `:` with no score after it | `Make tea:` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a score after 'Make tea:'"). |
| `#` in a task name | `Make tea #1: 5: Me` | Supported | Rejected, as in Mermaid. `#` starts a comment, so the task has no `:` left. Mermaid rejects it, and so does merfolk (`MF1003`). |
| A third `:` | `Make tea: 5: Me: extra` | Supported | Everything from the third `:` on is ignored, as in Mermaid. |

### Scores

"Score is a number between 1 and 5, inclusive." Mermaid does not check this: any score is accepted, and so merfolk accepts it too.

| Feature | Example | Status | Details |
|---|---|---|---|
| A score from 1 to 5 | `Make tea: 5: Me`, `Do work: 1: Me` | Supported | The face sits on the task's dashed line, higher for a higher score (Mermaid's `300 + (5 − score) × 30`), with a smile above 3, a straight mouth at 3 and a frown below 3. |
| Decimals and other ways to write a number | `4.5`, ` 5 `, `1e0`, `0x5` | Supported | Read with JavaScript's `Number()`, as Mermaid reads them: `0x5` is 5. A decimal score places the face between the whole ones. |
| A score of 0, or none between the colons | `Make tea: 0: Me`, `Make tea: : Me` | Supported | Both are 0 (`Number(" ")` is 0): the face at the bottom end of the line, frowning, as Mermaid draws it. |
| A score above 5 or below 0 | `7`, `-1`, `0x1F` (31), `1e400` | Drawn differently | merfolk draws the face at 5 or at 0, on the line; its mouth still follows the score. Mermaid puts it where its formula does: above the score-5 place for a score over 5, up into the task boxes and off the top of its picture for large scores, and below the end of the line for a score under 0. Why: deliberate, so a face stays on its line ([the design](../design/2026-11-22-journeys-and-quadrant-charts.md#where-merfolk-draws-differently-from-mermaid)). |
| A score that is not a number | `Make tea: abc: Me`, `Make tea: 5 4: Me` | Drawn differently | No face is drawn, and the screen reader says "no score". Mermaid's face has no position, and lands at its picture's top edge. Why: deliberate, as the row above. |

### Actors

The people after the second `:`, which Mermaid's page calls actors.

| Feature | Example | Status | Details |
|---|---|---|---|
| People on a task | `Do work: 1: Me, Cat` | Supported | Split at commas, with spaces trimmed. A dot for each, in the order written, 10 apart, in the person's colour. |
| The people at the left | any task with people | Supported | Everyone named on any task, once each, sorted as Mermaid sorts them (by character code, so capitals come before small letters), each with a dot in its colour and the name. The colours are Mermaid's six actor colours, given in sorted order and then round again; a person's dots on the tasks have the same colour. |
| A long name at the left | `Make tea: 5: The night shift team leader` | Supported | Kept on one line up to `maxLabelWidth` (360), then wrapped at spaces, a longer word cut with a hyphen, as Mermaid's legend wraps it; the row of tasks moves right to make room for a wide name. |
| A person named twice on one task | `Make tea: 5: Me, Me` | Supported | Two dots on the task and one name at the left, as in Mermaid. |
| An empty name | `Make tea: 5:`, `Make tea: 5: Me,` | Supported | Read as a person with an empty name, as Mermaid reads it: a dot on the task, and a dot with no name at the left. |
| Names that are whole numbers | `Make tea: 5: Zed, 10, 2` | Supported | Mermaid lists them first at the left, smallest first (`2`, `10`, then `Zed`), but colours everyone in sorted order (`10`, `2`, `Zed`); merfolk does the same. |
| A person named `__proto__` | `Make tea: 5: __proto__, Me` | Supported | Not listed at the left, as in Mermaid (the name is special to JavaScript); its dots on the tasks keep their colour. |

## Look and colours

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's look for journeys (`default` theme, `classic` look) | `journey` | Drawn differently | Mermaid 12.2.0 draws user journeys in its older `default` theme. merfolk draws every type in its one look, neo-lite, so the section and task boxes have other fills; sizes and positions are Mermaid's. The faces (cream with grey features) and the six actor colours are Mermaid's fixed colours in both. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| `primaryColor` and `secondaryColor` for the section fills | `themeVariables:` `primaryColor: '#ff0000'` | Drawn differently | In Mermaid's `default` theme, the one it draws journeys in, the section fills come from these two: `fillType0` is `primaryColor`, `fillType1` is `secondaryColor`, and `fillType2` to `fillType7` are the two turned round the colour wheel. merfolk's section fills come from its own look's palette and do not follow them, so `primaryColor` recolours the sections in Mermaid and not in merfolk, with no note. To recolour sections in both, set `fillType0` to `fillType6` (next row). Why: deliberate, one look for every type ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Section and task fills through `themeVariables` | `themeVariables:` `fillType0: '#ffd8a8'` | Supported | `fillType0` to `fillType6`, one for each section in turn, as in Mermaid. `fillType7` is accepted and, as in Mermaid, never used: the fills go round after seven. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| The text colour through `themeVariables` | `themeVariables:` `textColor: '#123456'` | Supported | The names, the title (unless `titleColor` is set), the people at the left, the dashed lines and the timeline arrow. A value that is not a colour is ignored with warning `MF4001`. |
| `faceColor` and `actor0` to `actor5` | `themeVariables:` `faceColor: '#ffff00'` | Supported | Info `MF2008` ("Mermaid does not know it"). Mermaid's journey stylesheet has rules for them, but no Mermaid theme defines them, so Mermaid's own check drops them from a diagram's settings and they change nothing in Mermaid either. |
| CSS classes and a stylesheet: `task`, `task-type-0` to `task-type-7`, `journey-section`, `section-type-0` to `section-type-7`, `actor-0` to `actor-5`, `face`, `mouth`, `task-line`, `legend`, `label` | `.task-type-0 { fill: red; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `themeVariables`, above, or from the app ([theming guide](../theming.md)). |
| The picture's edges | any journey | Drawn differently | merfolk's picture ends 10 points past what is drawn, at the right and at the bottom. Mermaid's runs on to the right by the width of the people column again, is 70 taller when there is a title, and cuts off the bottom of the dashed lines when there is none. Why: deliberate, so nothing is cut and no space is wasted on a phone ([the design](../design/2026-11-22-journeys-and-quadrant-charts.md#where-merfolk-draws-differently-from-mermaid)). |

## Settings

Every key of the `journey:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `journey:` …) or a directive (`%%{init: {"journey": {…}}}%%`; a directive's top-level `config` is the `journey:` section too, as in Mermaid). A number outside the range merfolk takes (a task's `width` 1 to 10,000; `leftMargin`, `maxLabelWidth` and `height` 0 to 10,000; the other margins and gaps 0 to 1,000; font sizes 1 to 200) is moved to the nearer end, with warning `MF2008`; a value of the wrong kind is ignored with info `MF2008`. merfolk's journey design lists what each one changes ([choice 9](../design/2026-11-22-journeys-and-quadrant-charts.md#choices)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ journey: { width: 200 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |
| `diagramMarginX` | `diagramMarginX: 60` | Supported | The space a section box spans between two of its tasks (Mermaid's section box uses it there, not `taskMargin`), and it moves where the timeline arrow ends. |
| `diagramMarginY` | `diagramMarginY: 20` | Supported | The space between the section boxes and the tasks. |
| `leftMargin` | `leftMargin: 200` | Supported | The room at the left for the people, before the first task; a name wider than half of it makes it wider. |
| `maxLabelWidth` | `maxLabelWidth: 100` | Supported | Where a name at the left wraps. |
| `width` | `width: 120` | Supported | The width of every task and section box. |
| `height` | `height: 60` | Supported | The height of every task and section box. The tasks start two heights and `diagramMarginY` down, and the timeline is at four heights. The faces, the ends of the dashed lines and the top of the section boxes are Mermaid's own numbers, which no setting changes, so a large `height` puts the boxes below the faces, as in Mermaid. |
| `boxTextMargin` | `boxTextMargin: 8` | Supported | How far a name at the left is indented: it starts at 40 and twice this. |
| `taskMargin` | `taskMargin: 30` | Supported | The space between tasks. |
| `textPlacement` | `textPlacement: tspan` | Supported | How task and section names are drawn: `fo` (the default) wraps the name in its box; `tspan` draws a line for each `<br>`, not wrapped, at `taskFontSize`; `old` draws the name on one line, `<br>` as written. Any other value, of any kind, is `tspan`, as in Mermaid. |
| `taskFontSize` | `taskFontSize: 16` | Supported | The size of task and section names with `textPlacement: tspan`, the only placement that uses it, in Mermaid too. A number, or a size in `px`, `em` or `ex`. |
| `titleFontSize` | `titleFontSize: 20px` | Supported | The title's size: a number, or a size in `px`, `em` or `ex`, where merfolk counts an `em` as 14 and an `ex` as 7 (so the default `4ex` is 28). In the stacked cards ([below](#at-a-phones-width)) the title keeps its own size, 20. |
| `titleColor` | `titleColor: '#ff0000'` | Supported | The title's colour, in the stacked cards too. Empty (the default), or a colour merfolk cannot read (info `MF2008`), leaves it the text colour, as Mermaid's picture does with a colour it cannot read. |
| A size or margin written as text | `width: "200"`, `leftMargin: "200"` | Ignored | Info `MF2008` ("it is not a number"); merfolk uses the default. Mermaid draws `width` and `height` written as text as that number, and joins the margins written as text to its sums as text (`150` and `"200"` make `"150200"`), which breaks its picture. Why: deliberate, one rule for every size ([differences](../differences-from-mermaid.md#entity-relationship-and-user-journey-settings)). |
| A font size in another CSS unit, or not a size | `titleFontSize: 2rem`, `titleFontSize: big` | Ignored | Info `MF2008` ("it is not a font size from 1 to 200 in px, em or ex"); merfolk uses the default. Mermaid writes the value into its picture as given, so the browser applies `2rem` and ignores `big`. Why: not yet; no decision records it. |
| A number outside the range merfolk takes | `height: 100000`, `leftMargin: -5` | Drawn differently | merfolk uses the nearer end of its range, with warning `MF2008`; Mermaid uses any number. Why: deliberate, so no setting can make a size the layout cannot take. |
| `tspan` names with a `taskFontSize` that has a unit | `textPlacement: tspan`, `taskFontSize: 20px`, `Make<br>tea: 5: Me` | Drawn differently | merfolk keeps the lines `taskFontSize` apart. Mermaid's arithmetic on `"20px"` gives no number, so it draws every line of the name at the same height, one over the other. Why: deliberate, so the lines can be read ([the design](../design/2026-11-22-journeys-and-quadrant-charts.md#where-merfolk-draws-differently-from-mermaid)). |
| Name colours with `tspan` or `old` | `textPlacement: old` | Drawn differently | merfolk draws every name in the text colour. Mermaid paints a section's name in its own box's fill, so it cannot be seen, and with `tspan` a task's name white. Why: deliberate, so the names can be read ([differences](../differences-from-mermaid.md#entity-relationship-and-user-journey-settings)). |
| `taskFontFamily`, `titleFontFamily` | `titleFontFamily: serif` | Ignored | Info `MF2008` ("the host sets the font"). Why: deliberate, the app sets fonts ([fonts](../differences-from-mermaid.md#fonts)). |
| `actorColours`, `sectionFills`, `sectionColours` | `actorColours: ['#ff0000']` | Supported | Info `MF2008` ("Mermaid does not know it"). They are in Mermaid's configuration schema, but Mermaid's own check drops every setting that is a list before its renderer sees it, so Mermaid always uses its default six actor colours, which merfolk draws too. Recolour sections with `fillType0` to `fillType6` ([above](#look-and-colours)). |
| `boxMargin`, `noteMargin`, `messageMargin`, `messageAlign`, `bottomMarginAdj`, `rightAngles`, `activationWidth`, `useWidth` | `rightAngles: true` | Supported | Info `MF2008` ("Mermaid 12.2.0 does not use it in a journey either"). The schema shares these with sequence diagrams; Mermaid's journey renderer does not read them, so they change nothing in either. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008` ("the views fit the diagram to their width"). In Mermaid it only changes how the web page sizes the picture. |
| `theme` | `theme: dark` | Ignored | Info `MF2008` ("merfolk draws one look, in light or dark"). Light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: handDrawn` | Supported | Info `MF2008`, as `theme`. Mermaid's journey renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008` ("merfolk does not use it"). Mermaid's journey renderer has one layout too. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its user journey page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` and `accDescr` | `accTitle: Morning routine` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). With no `accTitle`, the title is the label. Each task (read as "Make tea, score 5, Me and Cat"), section and person at the left is its own screen-reader element. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A description never closed | `accDescr {` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The rest of the source is taken into the description, so the views draw nothing. |
| `accTitle:` with nothing after it, at the end | `accTitle:` as the last line | Supported | Mermaid rejects it (its accessibility rule takes the last line break, so its grammar never sees the end of the source), and so does merfolk (`MF1003`). |
| A frontmatter title | `---` `title: My day` `---` | Supported | Drawn as `title` is when the diagram has no `title` statement, as Mermaid draws it. |
| `%%` comments | `%% a comment` | Supported | A comment only where a statement starts: at the start of a line, after any spaces. After text on the same line, `%%` and what follows are part of that text, as in Mermaid: `title My day %% note` is the title "My day %% note", `section Morning %% note` is the section "Morning %% note", `Make tea %% x: 5: Me` is the task "Make tea %% x", and `Make tea: 5: Me %% note` names the person "Me %% note". For a comment after text, use `#` (next row). |
| `#` comments | `Make tea: 5: Me # first thing` | Supported | In a journey `#` starts a comment anywhere on a line, as in Mermaid, so it cuts off what follows: a task name with a `#` in it is rejected ([tasks](#tasks)). |
| Keywords in any case | `TITLE My day`, `SECTION Morning`, `ACCTITLE: Day` | Supported | Every keyword after the header, as in Mermaid's grammar. The header itself must be written `journey`: Mermaid rejects `JOURNEY`, and so does merfolk (`MF1001`, with a hint). |
| A task name that starts with a keyword | `Journey home: 3: Me`, `Section review: 3: Me`, `Title page: 3: Me` | Supported | Mermaid reads `journey`, `title` and `section` in any case, ahead of a task, and so does merfolk, so none of these is a task. `Journey home` is the header again: Mermaid rejects it, and so does merfolk (`MF1003`, "'journey' may only start the diagram"). `Section review` is a section named "review" followed by `: 3: Me`: rejected (`MF1003`). `Title page: 3: Me` is accepted with no error or warning as the diagram's title, "page: 3: Me", and no task is drawn for it. Only the whole word counts: `Journeys end: 3: Me` and `Titles: 3: Me` are tasks. Reword such a name, for example `Home journey: 3: Me`. |
| `click`, `style`, `classDef` and `class` | `click Make href "x"`, `style x fill:red` | Supported | Not journey syntax, in Mermaid or in merfolk: a journey has no links, callbacks, tooltips or styles of its own, so [the common page's `click` rows](common.md#links-callbacks-and-tooltips) do not apply. Each line is read as a task, as Mermaid reads it. `click Make href "x"`, `classDef foo fill:#f00` and `class x foo` have no score: Mermaid rejects them, and so does merfolk (`MF1003`, "Expected ':' and a score after the task …", or for `classDef foo fill:#f00`, whose `#` starts a comment, "Expected a score after 'classDef foo fill:'"). `style x fill:red` is accepted as a task named "style x fill" whose score, `red`, is not a number, so its box is drawn with no face ([scores](#scores)). |
| `title` or `section` alone on its line | `title` then `My day` on the next line | Supported | The next line becomes the title or the section's name, as in Mermaid. |
| `;` | `Make tea: 5: Me; Go: 3: Me` | Supported | Rejected, as in Mermaid. A journey has no statement separator. Mermaid rejects `;` anywhere outside a comment or an accessibility text, and so does merfolk (`MF1004`, "Unrecognized text ';'"). |
| The word `journey` again | `journey` on a later line | Supported | Mermaid reads it as the header again and rejects it, and so does merfolk (`MF1003`, "'journey' may only start the diagram"). |
| A longer first word | `journeyX` | Supported | Mermaid takes it for a journey and then rejects it, and so does merfolk (`MF1003`). |
| Line breaks | `Make<br>tea: 5: Me` | Supported | With the default `textPlacement` (`fo`), `<br>` is drawn as written, as Mermaid draws it; with `tspan` each `<br>` starts a new line ([settings](#settings)). At the left, a `<br>` in a person's name is drawn as a space, as in Mermaid. |
| HTML | `<b>Make</b> tea: 5: Me` | Supported | Drawn as written, tags and all, as Mermaid's journey renderer draws it. |
| Markdown | `` `**Make** tea`: 5: Me `` | Supported | Drawn as written, as in Mermaid: journey text is not Markdown. |
| Math | `$$x^2$$: 5: Me` | Supported | Drawn as written, as in Mermaid, which draws no math in journeys. |
| Entity codes | `Fish #amp; chips: 5: Me` | Drawn differently | Read as Mermaid reads them (the `#` does not start a comment), and drawn as written: merfolk shows `#amp;` where Mermaid shows `&`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as Mermaid lays it out. `MermaidAdaptation.TRANSCRIPT` is for sequence diagrams; a journey draws as with `ADAPTIVE`. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Tasks stacked as cards | a journey of two tasks, in a view 390 points wide | Drawn differently | `stackTasks`, taken when Mermaid's layout would be too small to read at the view's width: wider than 14/11 (the default text size over the smallest the views allow) of the view's width rounded down to merfolk's width steps (360 points for a 390-point view, 400 for a 430-point one, 440 for 440 to 479). With the default sizes Mermaid's layout is 360 points wide for one task and 200 more for each task after it, so one task is never stacked, two tasks are stacked in any view narrower than 440 points, which is any phone held upright, and three in any view narrower than 600; wide names at the left make the layout wider still. The tasks become cards down the view, in order: each with its name, its face and score at the right, and its people listed under the name with their dots; a bar over each section's run of cards, in the section's fill; a short line from card to card. The people column at the left is not drawn, since each card names its people, and the `journey:` sizes and margins do not apply to the cards. The title is 20 points and bold, in `titleColor` when set. |

## Limits

Mermaid has no size limit on a user journey. merfolk has this default, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past it, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 tasks | 2,001 `Make tea: 5: Me` lines | Not supported | Error `MF3002` ("More than 2000 tasks"). Sections and people have no limit of their own. |
