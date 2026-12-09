# Timelines: what merfolk supports

Every feature of Mermaid's timelines, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:51-08:00
- **Revised**: 2026-12-09T03:19-08:00 (review fixes: periods that start with a keyword, no white space after a `:`, the `disableMultiColor` spelling, `%%` after a period, theme colours that are not colours, which `timeline:` settings Mermaid reads, and when the views draw nothing)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)

| | |
|---|---|
| What it is | Time periods in order from left to right (or top to bottom), each with the events that happened in it, optionally grouped in sections. |
| Starts with | `timeline`, `timeline LR`, `timeline TD` |
| Mermaid 12.2.0 calls it | stable. Mermaid's page still calls the timeline experimental, but says its syntax is stable except for icons, which its grammar does not have yet. |
| Reads the same as Mermaid | [44 of 44](../../conformance/fixtures/mermaid-timeline/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (all 44 are accepted), and reads the same diagram: the same direction, title, accessibility text, sections in order, and time periods with their section and events, as Mermaid's database holds them. No settings are compared: Mermaid's timeline database holds none, so a source's `disableMulticolor` or theme is not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images, not against Mermaid (see [the index](README.md#what-reads-the-same-as-mermaid-means)); the one-off side-by-side audit did not include timelines. |
| Layout | **Positions come from merfolk's own layout, a port of Pele's timeline layout, not from Mermaid's renderer**, so they differ from Mermaid's on every row below, Supported rows included: the arrangement is Mermaid's (sections over their periods, each period's box above the axis and its events stacked below it), but columns are 176 wide and 20 apart where Mermaid's are 190 wide and 10 apart, each period meets the axis at a dot, and the dashed line below a period stops at its last event where Mermaid's runs on to an arrowhead. The look is neo-lite, where Mermaid 12.2.0 draws timelines in its older `default` theme and `classic` look ([below](#default-theme-and-look)). Also: the title is centred and smaller; `<br/>`, `<br />` and `<BR>` break lines where Mermaid draws them as text; periods before the first section are drawn, and two sections of one name are kept apart ([below](#grouping-of-time-periods-in-sectionsages)); a word too long for its column widens the column; entity codes are drawn as written; and in a view of fixed width a timeline that runs across may be turned to run down ([below](#at-a-phones-width)). |
| Drawn differently | Positions (Pele's timeline layout, not Mermaid's renderer); the look (merfolk's colours, not Mermaid's older default theme); `title`; periods before the first section, and two sections with the same name; a word too long for its column; `<br/>`, `<br />`, `<BR>` and `<br>` in the title (drawn as written), and entity codes; a timeline with only a title; and the timeline turned to run down, or its columns fitted, at a phone's width. |
| Data only | None. |
| Ignored | `cScale0` to `cScale11`, `cScaleLabel0` to `cScaleLabel11`, `borderColorArray` in the source, another theme or look, and the `timeline:` settings `leftMargin`, `padding`, `useMaxWidth`, `diagramMarginX`, `diagramMarginY`, the margins and settings shared with sequence diagrams, `taskFontSize`, `taskFontFamily`, `taskMargin`, `textPlacement`, the list settings, `theme` and `look`. |
| Not supported | Settings from the web page (`mermaid.initialize`); a `mainBkg`, `background`, `primaryColor` or another colour Mermaid computes from that is not a colour (strict mode rejects it, Mermaid does not); more than 2,000 periods and events or 1,000 sections (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/timeline.html) · [merfolk's mindmaps and timelines design](../design/2026-11-22-mindmaps-and-timelines.md) · [Differences from Mermaid](../differences-from-mermaid.md#timelines) · [diagnostic codes](../../conformance/diagnostics.md#timelines) |

The tables follow the headings of Mermaid 12.2.0's timeline page, then list [every timeline setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement. If nothing is left to draw (say, `timeline` and then only `accTitle:`), the views draw nothing and `merfolk check` says the diagram fails, as for a timeline with only its header ([common features](common.md#reading-a-source)).

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12.2.0's default appearance for timelines (its `default` theme, `classic` look) | `timeline` | Drawn differently | Mermaid draws each box with rounded top corners and a coloured line under it, filled from `cScale0`, `cScale1`, … (purple, yellow, green, …), its text in `cScaleLabel0`, …, and a black axis 4 wide. merfolk draws its one look, neo-lite: each section, period and event box filled and outlined from the `redux-color` palette (`borderColorArray`), square corners, the neo look's shadow, text in `nodeBorder` at weight 600, the axis and lines 2 wide in `nodeBorder`; events a little brighter than their period. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Mermaid's `redux-color` theme in the `neo` look, set in the source | `config:` `theme: redux-color`, `look: neo` | Supported | Info `MF2008` for each key, since merfolk reads neither, but this is the look merfolk draws anyway: its colours are Mermaid's `redux-color` timeline in the `neo` look ([design](../design/2026-11-22-mindmaps-and-timelines.md), choice 10). Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |

## An example of a timeline

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `timeline` | Supported | The header must be written in lower case: Mermaid rejects `TIMELINE` and `Timeline`, and so does merfolk (`MF1001`, with a hint). |
| `title` | `title History of Social Media Platform` | Drawn differently | merfolk centres the title above the diagram at the app's text size, bold (weight 700). Mermaid draws it at `4ex` (about twice the text size), bold, starting left of the middle (at half the diagram's width less `leftMargin`). |
| A time period and its event | `2002 : LinkedIn` | Supported | The period's box above the axis, its event's box below. |
| An event on a line of its own | `2004 : Facebook` then `: Google` on the next line | Supported | Added to the period before it, under the event before it. |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| `{time period} : {event}` | `2002 : LinkedIn` | Supported | |
| Several events on one line | `2004 : Facebook : Google` | Supported | Stacked from top to bottom in the order written. |
| Several events on lines of their own | `2023 Q1 : a` then `: b` then `: c` | Supported | |
| Periods and events as any text | `Bronze Age : People arrive` | Supported | Not limited to numbers or dates; merfolk, like Mermaid, never sorts them. The first period is drawn on the left, the last on the right. |
| A time period with no events | `2002` | Supported | Its box is drawn and joined to the axis. Mermaid draws the dashed line below it anyway; merfolk stops it at the axis. |
| A `:` inside an event | `2002 : at 12:00 lunch` | Supported | An event runs to the end of the line or to a `:` followed by white space, so `12:00` stays in the text, as in Mermaid. |
| A `:` inside a time period | `12:00 : lunch` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`, "an event needs white space after ':'"): a period runs only to the first `:`. Write `12.00` or `noon`. |
| No white space after the `:` | `2002:LinkedIn`, `2002 :LinkedIn`, `2004 :` as the last line | Supported | Rejected, as in Mermaid. An event starts at a `:` followed by white space (a space, a tab or a line break) and at least one more character. Without that, Mermaid rejects the source, and so does merfolk (`MF1004`, "an event needs white space after ':'"). Write `2002 : LinkedIn`. |
| An event before any time period | `: orphan` as the first statement | Supported | Mermaid rejects it (its database fails), and so does merfolk (`MF1561`). |

## Grouping of time periods in sections/ages

| Feature | Example | Status | Details |
|---|---|---|---|
| `section` | `section 17th-20th century` | Supported | A header box over the periods that follow it, until the next `section`, in the order written. Its periods and events take its colour. |
| No sections | periods only | Supported | Each period and its events take a colour of their own, in order ([styling](#styling-of-time-periods-and-events)). |
| A section's colour | `section A` … `section B` … | Supported | The first section takes palette slot 0, the next slot 1, and so on. |
| More than 12 sections | 14 `section` lines | Supported | The colours start again after 12, as in Mermaid. |
| A section with no periods | `section A` then `section B` | Supported | Its header is drawn one column wide with nothing under it, as Mermaid draws it. |
| Time periods before the first section | `2000 : early` then `section A` … | Drawn differently | merfolk draws them first, in neutral colours (`mainBkg` and `nodeBorder`) and with no header. Mermaid draws none of them once the timeline has a section. Why: deliberate ([timelines](../differences-from-mermaid.md#timelines); [design](../design/2026-11-22-mindmaps-and-timelines.md), choice 9). |
| Two sections with the same name | `section A` … `section B` … `section A` … | Drawn differently | merfolk draws each period once, under the section it was written in. Mermaid groups periods by section name, so each `A` section draws every period of both. Same reason as above. |
| A section header that spans several lines | `section` at the end of a line, the name on the next | Supported | Read as Mermaid reads it: the name runs on over the line break up to the next `:`. So `section` alone, followed by `2002 : a`, is a section named `2002` and then an event `a` with no period of its own: it joins the last period written before it, or, if there is none, Mermaid rejects the source, and so does merfolk (`MF1561`). |
| A `:` in a section name | `section A: B` | Supported | A section name runs up to the first `:`, so `: B` is an event with no period of its own. As in Mermaid, it joins the last period written before it (in the section before, not in `A`); if there is none, Mermaid rejects the source, and so does merfolk (`MF1561`). |

## Wrapping of text for long time-periods or events

| Feature | Example | Status | Details |
|---|---|---|---|
| Long text wraps | `2002 : a fairly long event text that has to wrap` | Supported | Wrapped at white space to the column's width (152, as text in the app's font measures on the device; Mermaid wraps at 150). Runs of white space are drawn as one space, as in Mermaid. |
| A word too long for its column | `Supercalifragilisticexpialidocious : x` | Drawn differently | merfolk widens the columns so the word fits whole (every column takes the widest one's width). Mermaid keeps the column 150 wide and lets the word run out of its box, where the next box covers it. Why: deliberate ([design](../design/2026-11-22-mindmaps-and-timelines.md), choice 9). |
| `<br>` in a period, event or section | `Industry 1.0 : Steam <br>power` | Supported | Breaks the line. |
| `<br/>`, `<br />` and `<br>` in capitals | `Two<br/>lines : a<br />b`, `A<BR>b` | Drawn differently | merfolk breaks the line, as it does in every type ([common features](common.md#labels-and-text)). Mermaid's timeline breaks only at `<br>` written exactly so, and draws the others as text: `Two<br/>lines`. Why: not decided yet; no decision records it. |
| `<br>` in the `title` | `title One<br>two` | Drawn differently | merfolk breaks the line. Mermaid draws the title on one line with `<br>` as text. |

## Direction

| Feature | Example | Status | Details |
|---|---|---|---|
| Left to right (the default) | `timeline`, `timeline LR` | Supported | |
| Top down | `timeline TD` | Supported | Periods in a column on the left, the axis running down to their right, each period's events in a column to the right of the axis, section headers across the whole width, as Mermaid's top-down renderer arranges them. merfolk joins each period's events on a short spine; Mermaid draws a dashed line to each event. |
| The direction in any case | `timeline td`, `timeline Lr` | Supported | |
| Another word after `timeline` | `timeline RL`, or `TD` on the next line | Supported | Read as Mermaid reads it: only `LR` and `TD`, on the header's line, set the direction. Anything else is a time period named `RL` (or `TD`), and the timeline runs left to right. |

## Styling of time periods and events

| Feature | Example | Status | Details |
|---|---|---|---|
| Each period its own colour (the default without sections) | `2002 : LinkedIn` … `2006 : Twitter` | Supported | Period `k` and its events take palette slot `k`, starting again after 12. |
| `disableMulticolor` | `config:` `timeline:` `disableMulticolor: true` | Supported | Every period and event in the first slot's colour, in frontmatter or a directive (`%%{init: {"timeline": {"disableMulticolor": true}}}%%`). Any value JavaScript counts as true turns it on, as in Mermaid, so the text `"no"` turns it on too. |
| `disableMultiColor`, with a capital C | `timeline:` `disableMultiColor: true` | Supported | Info `MF2008` ("Mermaid does not know it"), and the colours do not change. Mermaid's page spells the option this way in its prose, but setting names are case-sensitive and Mermaid reads only `disableMulticolor`, so this spelling changes nothing in Mermaid either. Write `disableMulticolor`. |
| `disableMulticolor` with sections | `disableMulticolor: true` and `section` lines | Supported | No effect, as in Mermaid: sections keep their colours. |
| Setting it from the web page (`mermaid.initialize`) | `mermaid.initialize({ timeline: { disableMulticolor: true } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle`. Why: not decided yet; no decision records it. |

### Customizing Color scheme

| Feature | Example | Status | Details |
|---|---|---|---|
| `cScale0` to `cScale11` | `themeVariables:` `cScale0: '#ff0000'` | Ignored | No note, and the colours do not change. Mermaid's `default` theme fills the boxes from these; merfolk's colours follow Mermaid's `redux-color` timeline, which fills them from the `borderColorArray` palette instead. An app can recolour the slots with `MermaidToken.borderColor(slot)` (Swift `.borderColor(slot:)`; [theming guide](../theming.md#which-token-paints-what)). Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `cScaleLabel0` to `cScaleLabel11` | `themeVariables:` `cScaleLabel0: '#ffffff'` | Ignored | No note. Text is in `nodeBorder`, as in Mermaid's `redux-color` timeline. |
| `borderColorArray` in the source | `themeVariables:` `borderColorArray: ['#ff0000']` | Ignored | Info `MF2008` ("Mermaid does not know it"); the colours do not change. Only the app can set the slots (above). |
| The other colours | `themeVariables:` `nodeBorder: '#0000ff'`, `titleColor: '#123456'` | Supported | merfolk reads `nodeBorder` (text, axis, lines, and the outline of periods before the first section), `mainBkg` (those periods' fill, and every box's fill in dark), `titleColor`, `background` and the shadow's colour. |
| A value that is not a colour, for `nodeBorder`, `titleColor`, `textColor` or `primaryBorderColor` | `themeVariables:` `nodeBorder: notacolor` | Supported | Warning `MF4001`; merfolk keeps its default for that colour. Mermaid accepts the source too. |
| A value that is not a colour, for `mainBkg`, `background`, `primaryColor`, `secondaryColor`, `tertiaryColor`, `lineColor`, `primaryTextColor` and the like | `themeVariables:` `mainBkg: notacolor` | Not supported | merfolk gives error `MF4001` and keeps its default for that colour: strict mode (`merfolk check --strict`) rejects the source, and `merfolk check` says Mermaid 12.2.0 rejects it. But Mermaid accepts it on a timeline. These are colours Mermaid computes other colours from, and merfolk's check assumes Mermaid does so for every diagram, as it does for some types (a sequence diagram rejects `primaryColor: notacolor`, a flowchart `mainBkg: notacolor`); for a timeline it does only when the source also sets a `theme`, and even then rejects only `primaryColor` and `secondaryColor` of these. The views draw the timeline with merfolk's default colour. Why: not yet; a mismatch in merfolk's check, not a decision. |

## Themes

| Feature | Example | Status | Details |
|---|---|---|---|
| Another theme: `redux-dark-color`, `redux`, `redux-dark`, `default`, `neutral`, `dark`, `forest`, `neo`, `neo-dark` or `base` | `config:` `theme: forest` | Ignored | Info `MF2008`. merfolk draws one look, Mermaid's `redux-color` ([above](#default-theme-and-look)); light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| A look | `config:` `look: handDrawn` | Ignored | Info `MF2008`. Same reason. |

## Integrating with your library/website

Mermaid's page here is about loading Mermaid's JavaScript on a web page. Nothing in it applies to merfolk, which is a native library: a timeline needs nothing more than any other diagram.

## Settings

Every key of the `timeline:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `timeline:` …) or a directive (`%%{init: {"timeline": {…}}}%%`). Of these, Mermaid 12.2.0's timeline reads `disableMulticolor`, `leftMargin`, `padding` and `useMaxWidth`, and `theme` and `look`, which set the theme and look for timelines alone, in place of the top-level `theme` and `look` (Mermaid lets every diagram type set these two, and `layout`, for itself). `layout` is read too, but a timeline has no layout to choose. The rest of the section is shared with the sequence diagram's or the user journey's settings and changes nothing in a Mermaid timeline either.

| Feature | Example | Status | Details |
|---|---|---|---|
| `disableMulticolor` | `disableMulticolor: true` | Supported | [Above](#styling-of-time-periods-and-events). |
| `leftMargin` | `leftMargin: 10` | Ignored | Info `MF2008`. In Mermaid it sets the space left of the first period and where the axis starts, and moves the title the other way; merfolk's layout has its own margins. |
| `padding` | `padding: 10` | Ignored | Info `MF2008`. In Mermaid it is the space around the picture (50); merfolk's views have their own. |
| `useMaxWidth` | `useMaxWidth: true` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `width`, `height` | `width: 100` | Supported | Info `MF2008`. Mermaid's timeline does not read them either: its boxes are 150 wide around the text. |
| `diagramMarginX`, `diagramMarginY` | `diagramMarginX: 20` | Ignored | Info `MF2008`. Mermaid's timeline does not read them. |
| `boxMargin`, `boxTextMargin`, `noteMargin`, `messageMargin`, `messageAlign`, `bottomMarginAdj`, `rightAngles`, `activationWidth` | `messageAlign: left` | Ignored | Info `MF2008` for each. Keys the schema shares with sequence diagrams; Mermaid's timeline does not read them. |
| `taskFontSize`, `taskFontFamily` | `taskFontSize: 20` | Ignored | Info `MF2008`. Mermaid's timeline does not read them; in merfolk the app sets the font ([fonts](../differences-from-mermaid.md#fonts)). |
| `taskMargin`, `textPlacement` | `textPlacement: tspan` | Ignored | Info `MF2008`. Mermaid's timeline does not read them. |
| `actorColours`, `sectionFills`, `sectionColours` | `sectionFills: ['#fff']` | Ignored | Info `MF2008` ("Mermaid does not know it"): although Mermaid's schema lists them, they are not among the keys Mermaid lets a diagram set, and its timeline does not read them. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. In Mermaid it sets the theme of timelines alone, as the top-level `theme` does for every diagram. merfolk draws one look; light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look of timelines alone (`neo` moves the title and adds the gradient). Same reason. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid reads it, but its timeline has no layout to choose, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its timeline page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` and `accDescr` | `accTitle: Social media` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Without `accTitle`, the `title` is the label, else the frontmatter title. Each section, period and event is its own screen-reader element, read in the order drawn. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| An `accTitle:` or `accDescr:` with nothing after it at the very end | `accTitle:` as the last line, with no line break | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| An `accDescr {` never closed | `accDescr {` then text to the end | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| A frontmatter title | `---` `title: History` `---` | Supported | Not drawn, as in Mermaid; used as the accessibility label when there is no `accTitle` or `title`. |
| `title:` with a colon | `title: History` | Supported | Not a title: Mermaid reads a time period named `title` with the event `History`, and so does merfolk, so both draw a period called "title". Write `title History`. |
| `%%` comments | `%% a comment` | Supported | |
| `%%` after a time period or an event | `2002 %% note : x`, `2002 %% note`, `2002 : a %% note` | Supported | Part of the period's or the event's text, drawn as written, as in Mermaid: these draw a period `2002 %% note` and an event `a %% note`. Put a comment on a line of its own. |
| A `%` that starts a statement | `%complete : x` | Supported | A comment to the end of the line, as Mermaid's compiled grammar reads it, so nothing is drawn for that line. |
| `#` comments | `# a comment` | Supported | |
| `#` in a time period | `C# 1.0 : released` | Supported | A period runs only to a `#`, and the rest of the line is a comment: this reads a period `C` with no events, as in Mermaid. In an event, `#` is text: `2002 : issue #12 fixed`. |
| Keywords in any case | `TITLE Big`, `SECTION One`, `ACCTITLE: T` | Supported | Every keyword after the header, as in Mermaid's grammar. |
| A time period that starts with `title`, `section` or `timeline` | `Title IX passed : 1972`, `Section 8 housing : 1974`, `Timeline of events : 2000` | Supported | Not a time period, in Mermaid or in merfolk: keywords are read in any case and before periods. `title` and a space take the rest of the line as the diagram's title, so the first example is a title `IX passed : 1972` and no period. `section` and a space take the text up to the `:` as a section, so the second is a section `8 housing` and an event `1974` with no period of its own: it joins the last period written before it, or, if there is none, Mermaid rejects the source, and so does merfolk (`MF1561`); `Section 8` alone is a section named `8`. `timeline` is a second header, which Mermaid rejects, and so does merfolk (`MF1003`). A word that only starts with one, such as `Titles` or `Sections`, starts a period as usual. Reword the period so it starts with another word. |
| A keyword or `:` at the end of a line | `title` alone on its line, `2002 :` | Supported | Read as Mermaid reads it: the next line becomes the title or the event. |
| `;` between statements | `2002 : a; 2004 : b` | Supported | `;` is text in a timeline, not a separator: this is one period with the events `a; 2004` and `b`, in Mermaid and in merfolk. Put each period on its own line. |
| A second header | `timeline` again, later on | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A header with more letters | `timelineX` | Supported | Mermaid's detector takes it as a timeline and its grammar rejects it, and so does merfolk (`MF1003`). |
| `click`, `style`, `classDef`, links | `click 2002 href "https://…"` | Supported | Timelines have none of these. Mermaid reads that line as a time period and rejects it at the `:` of the URL, and so does merfolk (`MF1004`). |
| HTML other than `<br>` | `2002 : <b>bold</b>` | Supported | Drawn as written, tags and all, as Mermaid's timeline draws it. |
| Markdown | ``2002 : `**bold**` `` | Supported | Drawn as written, as in Mermaid: timeline text is not Markdown. |
| Math | `2002 : $$x^2$$` | Supported | Drawn as written, as in Mermaid's timeline. |
| Icons | `2002 : ::icon(fa fa-book) LinkedIn` | Supported | Mermaid 12.2.0's timeline grammar has no icon syntax: this is text, drawn as written by both. |
| Entity codes | `2002 : Fish #amp; chips #9829;` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |
| A timeline with only a title | `timeline` then `title Only` | Drawn differently | merfolk draws the title alone. Mermaid draws the title and an empty axis. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the timeline as written. `MermaidAdaptation.TRANSCRIPT` draws a timeline as `ADAPTIVE` does. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [design](../design/2026-11-22-mindmaps-and-timelines.md), choice 11).

| Feature | Example | Status | Details |
|---|---|---|---|
| A timeline turned to run down | a timeline of many periods, in a narrow view | Drawn differently | When a timeline that runs across does not fit the view at a readable size, merfolk draws it as `timeline TD` draws it, if that is narrower; the scene reports `flipDirection`. A `timeline TD` is never turned. Once turned, it turns back only when the view is clearly wider (15% to spare), and it stays as it is while the source is still streaming in. |
| Columns fitted to the width | a timeline running down, in a narrow view | Drawn differently | Running down in a view of fixed width (a `timeline TD` too), the period column and the event column share the view's width, each narrowed to its widest label (at least 72), and labels wrap to their column. |

## Limits

Mermaid has no size limits on a timeline. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 time periods and events | 2,001 period lines, or one period with 2,000 events | Not supported | Error `MF3002`. Periods and events count together. |
| More than 1,000 sections | 1,001 `section` lines | Not supported | Error `MF3008`. |
