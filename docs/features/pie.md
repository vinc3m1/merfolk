# Pie charts: what merfolk supports

Every feature of Mermaid's pie charts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:32-08:00
- **Revised**: 2026-12-09T03:09-08:00 (an open quote or `accDescr {` block, `MF1005`; a very large value's result; number settings in quotes and a `textPosition` outside 0 to 10 are drawn differently; the header's summary lists every row that is not Supported)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)

| | |
|---|---|
| What it is | A circle cut into slices, each slice's share of the circle its value's share of the whole, with a legend naming each slice. |
| Starts with | `pie` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [62 of 62](../../conformance/fixtures/mermaid-pie/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (59 accepted, 3 rejected), and on the 59 it reads the same chart: the same slices in the same order, each with the same label and value, and the same `showData`, title and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's pie database holds none, so a source's `donutHole`, `legendPosition`, `textPosition`, `highlightSlice` or theme variables are not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (three pie charts); the one-off side-by-side audit did not include pie charts (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Sizes and positions follow Mermaid's pie renderer, ported number for number: the same 450-point chart, radius, slice angles, percentages and legend places. The differences: the colours are not Mermaid's (Mermaid 12.2.0 draws pie charts in its older `default` theme, and merfolk in neo-lite, the look every merfolk diagram has, [below](#colours-and-styling)); text is in the app's font; a see-through slice's outline shows a little of its fill (`pieOpacity`); a text size or outline width over 200, or in a unit other than `px`, keeps the default; a `textPosition` outside 0 to 10, and a `donutHole` or `textPosition` written in quotes (`donutHole: "0.4"`), are not used as Mermaid uses them ([settings](#settings)); HTML in the title is kept as text where Mermaid's sanitizer removes it, and entity codes such as `#9829;` are drawn as written ([not in Mermaid's docs](#not-in-mermaids-docs)); a chart with only its header shows the empty placeholder; in a view of fixed width a legend beside the pie may move below it ([at a phone's width](#at-a-phones-width)); and where Mermaid's picture cuts off part of a long legend, or half the circle of a chart with no sections, merfolk's picture holds all of it. |
| Drawn differently | A `textPosition` outside 0 to 10; a number setting in quotes; the default colours; text sizes and outline widths over 200 or written another way; see-through slices; HTML and entity codes in the title and accessibility text (drawn as written); a title and no sections, and a chart with only its header (an empty placeholder); a legend too large for the chart; and the legend moved below the pie at a phone's width. |
| Data only | `highlightSlice`: read into the parsed chart, and no slice is highlighted; a tap on a slice gives the app that section, so it can show its own highlight. |
| Ignored | `useMaxWidth` and `theme` in the `pie:` section. |
| Not supported | Settings from the web page (`mermaid.initialize`); CSS classes and a stylesheet; more than 2,000 sections (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/pie.html) · [merfolk's pie chart design](../design/2026-11-22-pie-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#pie-charts) |

The tables follow the headings of Mermaid 12.2.0's pie chart page, then list [every pie setting](#settings), [the colours and styling](#colours-and-styling), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limit](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole chart. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the chart without the broken statement (a section with a bad value is left out).

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `pie` | Supported | Blank lines and spaces before it are fine, as in Mermaid. |
| `showData` | `pie showData` | Supported | The legend shows each value after its label in brackets, `Dogs [386]`, the value written as JavaScript writes it (`42.96`, `5`). |
| A title | `title Pets adopted by volunteers` | Supported | Drawn centred above the pie, at Mermaid's size (25). A title wider than the chart widens the picture, as Mermaid widens its view box. |
| A section | `"Dogs" : 386` | Supported | One slice and one legend row. Slices go clockwise from twelve o'clock in the order written, as Mermaid's page says. |
| The percentage on each slice | `"Dogs" : 386` with `"Cats" : 85` and `"Rats" : 15` | Supported | The value's share of the whole, rounded to a whole number as Mermaid rounds it (`79%`, `17%`, `3%`), so the percentages need not add up to 100. Placed three quarters of the way out unless [`textPosition`](#settings) says otherwise. |
| A value with two decimal places | `"Calcium" : 42.96` | Supported | |
| A value with more decimal places | `"Pi" : 3.14159` | Supported | Mermaid's page says "up to two decimal places", but Mermaid reads any number of them, and so does merfolk. |
| A negative value | `"Dogs" : -3` | Supported | Mermaid rejects it, as its page says, and so does merfolk (`MF1501`, with Mermaid's message). The views draw the chart without that section. `-0` is not negative, in either. |
| A value of zero | `"Dogs" : 0` | Supported | Mermaid's page says values must be greater than zero, but Mermaid accepts 0, and so does merfolk. The section gets a legend row and no slice ([small sections](#not-in-mermaids-docs)). |
| A label without quotes | `Dogs : 3` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A section without `:` or without a value | `"Dogs" 3`, `"Dogs" :` | Supported | Mermaid rejects them, and so does merfolk (`MF1003`). |

## Donut chart diagram

| Feature | Example | Status | Details |
|---|---|---|---|
| A hole in the middle | `config:` `pie:` `donutHole: 0.4` | Supported | The hole's radius is that share of the pie's, from just above 0 up to 0.9, as in Mermaid. |
| A hole outside 0 to 0.9 | `donutHole: 0.95` | Supported | No hole, as Mermaid draws it: Mermaid takes only values above 0 and at most 0.9. |

## Legend Position

| Feature | Example | Status | Details |
|---|---|---|---|
| Legend on the right | `legendPosition: right` | Supported | The default. In a view of fixed width it may move below the pie ([at a phone's width](#at-a-phones-width)). |
| Legend on the left | `legendPosition: left` | Supported | The pie moves right by the legend's width, as in Mermaid. Like `right`, it may move below the pie on a phone. |
| Legend above | `legendPosition: top` | Supported | The pie moves down, as in Mermaid. |
| Legend below | `legendPosition: bottom` | Supported | |
| Legend over the pie | `legendPosition: center` | Supported | The rows are centred over the pie, as Mermaid draws them; a tap on a row picks its section, not the slice under it. |
| A position Mermaid does not know | `legendPosition: middle` | Supported | Drawn on the right, as Mermaid draws any other value. merfolk adds info `MF2008`. |

## Highlight Slice

| Feature | Example | Status | Details |
|---|---|---|---|
| Highlight a slice by its label | `highlightSlice: Potassium` | Supported | That slice is drawn 1.05 times as large and not see-through, as Mermaid draws it. The label must match exactly. |
| Highlight the slice under the pointer | `highlightSlice: hover` | Data only | No slice is highlighted, which is how Mermaid draws the chart until a mouse moves over a slice; on a phone there is no hover. The value is in the parsed chart, `PieModel.highlightSlice`, from `Merfolk().parse(source).model` (preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift), and a tap on a slice or its legend row gives the app that section (`MermaidTapEvent`, `id` `node:` and the label), so an app can show its own highlight. Why: deliberate ([pie chart design](../design/2026-11-22-pie-charts.md), choice 7). |

## Example

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's example: `showData`, a title, `textPosition`, `donutHole`, `highlightSlice` and `pieOuterStrokeWidth` together | `pie showData` with `config:` `pie:` `textPosition: 0.5`, `donutHole: 0.2`, `highlightSlice: Potassium` and `themeVariables:` `pieOuterStrokeWidth: "5px"` | Supported | Each part as its own row says; drawn in merfolk's colours ([colours and styling](#colours-and-styling)). |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| The four settings of Mermaid's page | `textPosition`, `donutHole`, `legendPosition`, `highlightSlice` | Supported | Set in the frontmatter (`config:` `pie:` …) or a directive (`%%{init: {"pie": {…}}}%%`). Each is listed with the rest of the pie settings [below](#settings). |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ pie: { donutHole: 0.4 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each chart takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Settings

Every key of the `pie:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `pie:` …) or a directive (`%%{init: {"pie": {…}}}%%`). A value of the wrong kind (`textPosition: far`, `legendPosition: 3`) is ignored with info `MF2008`, and the default is used. Mermaid checks no kinds; for a number written in quotes that makes a difference ([below](#a-number-setting-in-quotes)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `textPosition` | `textPosition: 0.5` | Supported | Where the percentages sit, from 0 at the centre to 1 at the edge (default 0.75). Mermaid's schema says 0 to 1, but Mermaid uses any number, and merfolk any from 0 to 10: a number above 1 puts the percentages outside the pie, in both. |
| `textPosition` outside 0 to 10 | `textPosition: -1`, `textPosition: 20` | Drawn differently | merfolk uses the nearer end, 0 or 10, with warning `MF2008` ("The value of 'pie.textPosition' is outside 0 to 10; merfolk uses 0"). Mermaid uses the number as written: below 0, each percentage lands on the far side of the centre from its slice (d3's arc centroid at a negative radius), where merfolk puts every percentage at the centre; above 10, Mermaid places them farther out than merfolk, though at 10 they are already far outside the pie (1,850 points from its centre). Why: deliberate, so no setting can make a size the layout cannot take ([settings out of range](common.md#settings)). |
| `donutHole` | `donutHole: 0.4` | Supported | As [above](#donut-chart-diagram). |
| <a id="a-number-setting-in-quotes"></a>A number setting in quotes | `donutHole: "0.4"`, `textPosition: "0.5"`, or `%%{init: {"pie": {"donutHole": "0.4"}}}%%` | Drawn differently | merfolk reads `donutHole` and `textPosition` only as numbers. Text in quotes is a value of the wrong kind: it is ignored with info `MF2008` ("The config key 'pie.donutHole' is ignored: merfolk does not use it"), so merfolk draws no hole and keeps the percentages at 0.75. Mermaid checks no kinds, and JavaScript turns `"0.4"` into 0.4 where Mermaid compares and multiplies it, so Mermaid draws the hole and moves the percentages. Write the number without quotes (`donutHole: 0.4` in YAML, `"donutHole": 0.4` in a directive). Quotes are fine for the theme variables, as in Mermaid's own `pieOuterStrokeWidth: "5px"` ([colours and styling](#colours-and-styling)). Why: deliberate, merfolk reads each setting as the kind Mermaid's configuration schema gives it, and reports the rest ([pie chart design](../design/2026-11-22-pie-charts.md), choice 11). |
| `legendPosition` | `legendPosition: bottom` | Supported | `top`, `bottom`, `left`, `right` or `center`, as [above](#legend-position). |
| `highlightSlice` | `highlightSlice: Dogs` | Supported | A label, as [above](#highlight-slice); `hover` is Data only. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the chart to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: neo` | Supported | Info `MF2008`. Mermaid's pie renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. A pie chart has no layout to choose, in Mermaid either. |

## Colours and styling

The theme variables a pie chart reads, set in the frontmatter (`config:` `themeVariables:` …) or a directive. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)) or set its own ([which token paints what](../theming.md#which-token-paints-what)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The default colours | any pie chart | Drawn differently | Mermaid 12.2.0 draws pie charts in its older `default` theme, with pale lavender, cream and lime slices outlined in black. merfolk draws them in neo-lite, its one look, the slices taking the 12 colours Mermaid's own `redux-color` theme gives them (its `cScale0` to `cScale11`). Sizes and positions are Mermaid's. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Slice colours | `pie1: "#ff0000"` | Supported | `pie1` to `pie12`, one per section in order. With more than 12 sections the colours start again at `pie1`, as in Mermaid. A value that is not a colour is ignored with warning `MF4001`. |
| Text colours | `pieTitleTextColor`, `pieSectionTextColor`, `pieLegendTextColor` | Supported | The title, the percentages and the legend. |
| Outline colours | `pieStrokeColor`, `pieOuterStrokeColor` | Supported | Each slice's outline and the circle around the pie. |
| Text sizes | `pieTitleTextSize: 40px`, `pieSectionTextSize`, `pieLegendTextSize` | Supported | A number, with `px` or without, above 0 and up to 200; the defaults are Mermaid's (title 25, percentages and legend 17). |
| Outline widths | `pieStrokeWidth: 5px`, `pieOuterStrokeWidth: "5px"` | Supported | A number, with `px` or without, from 0 to 200. As in Mermaid, `pieOuterStrokeWidth` also pushes the outer circle out by half its width. |
| A text size or outline width over 200, or written another way | `pieTitleTextSize: 250px`, `pieStrokeWidth: 1em` | Drawn differently | merfolk keeps the default, with no note. Mermaid hands the value to the browser's CSS, which draws a size over 200 as written and may take other CSS units. Why: deliberate, so no source can make a size the layout cannot take (as for [settings out of range](common.md#settings)). |
| See-through slices | `pieOpacity: "0.5"` | Drawn differently | Slices are drawn at that opacity (default 0.7, a number from 0 to 1), as in Mermaid. One small difference: Mermaid fades a slice and its outline together, while merfolk fades each on its own, so where the outline crosses the slice's edge a little of the slice's colour shows through it. A highlighted slice is not see-through, in both. Why: deliberate, merfolk's drawing has no group opacity ([pie chart design](../design/2026-11-22-pie-charts.md), choice 7). |
| CSS classes and a stylesheet: `pieCircle`, `pieOuterCircle`, `pieTitleText`, `slice`, `legend` | `.pieCircle { opacity: 1; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with the theme variables above, or from the app ([theming guide](../theming.md)). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its pie chart page does not describe, and what happens with edge cases the page does not cover.

| Feature | Example | Status | Details |
|---|---|---|---|
| A statement on the header line | `pie title Pets`, `pie showData title Pets`, `pie "Dogs" : 3` | Supported | |
| `showData` anywhere but right after `pie` | `showData` on its own line, `pie showData showData` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'showData' only belongs right after 'pie'"). |
| Labels in single quotes | `'Dogs' : 3` | Supported | |
| Escapes in a label | `"Say \"hi\"" : 3` | Supported | `\"`, `\'`, `\n`, `\t` and the rest, as Mermaid's grammar reads them. |
| A label over two lines | `"Dogs` / `and more" : 3` | Supported | The line break is drawn as one space, as Mermaid's SVG text draws it. |
| An empty label | `"" : 5` | Supported | A slice and a legend row with no text. |
| The same label twice | `"Dogs" : 3` then `"Dogs" : 5` | Supported | The first value is kept and the second line does nothing, as in Mermaid. |
| Number forms Mermaid rejects | `.5`, `5.`, `1e3`, `+5`, `007`, `1.2.3` | Supported | Mermaid rejects them, and so does merfolk (`MF1004`, or `MF1003` for `007`). |
| A very large value | `"Dogs" : 999…9` (300 nines) | Supported | Read as JavaScript reads it, as in Mermaid: 300 nines are `1e+300`, and a value larger than the largest number JavaScript can hold (about 1.8 × 10^308), such as 400 nines, becomes `Infinity`. |
| Keywords in any other case | `PIE`, `TITLE Pets`, `pie SHOWDATA` | Supported | Mermaid rejects them, and so does merfolk: `MF1001` for the header, `MF1004` for the others. Every keyword must be written as shown on Mermaid's page. |
| `title:` with a colon | `title: Pets` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Write `title Pets`. |
| Two titles | `title One` then `title Two` | Supported | The last one is drawn, as in Mermaid. |
| `accTitle` and `accDescr` | `accTitle: Pets` | Supported | The screen reader's label and description for the chart ([common features](common.md#accessibility)). Without `accTitle`, the drawn title is the label. Each slice is its own screen-reader element too, read as its label, percentage and value ("Dogs, 79% (386)"). |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A description block with no closing `}` | `accDescr {` then `no end`, and no `}` after | Supported | Mermaid rejects it, and so does merfolk: error `MF1005` ("An accessibility description is not closed with '}'"), and the lines meant for the description are read as statements (`MF1004` for `no end`). Lenient mode skips those lines and draws the sections that follow. |
| A quote left open on the last line | `"Cats" : 2` then `"Dogs : 3` | Supported | Mermaid rejects it, and so does merfolk: error `MF1005` ("A quoted text is not closed with '"'"). Lenient mode draws the sections before it. |
| A quote left open before more lines | `"Cats" : 2`, `"Dogs : 3`, `"Rats" : 4` | Supported | Rejected, as in Mermaid. The label runs on to the next quote, the one that opens `"Rats"`, so the error is on the next line: `MF1004` ("Unrecognized text 'Rats"'"). Mermaid rejects it, and so does merfolk. Lenient mode draws the sections before the open quote; the sections after it are lost too, since every later quote pairs with the wrong one, and with no section before it the chart fails. |
| `accTitle` without a colon | `accTitle Pets` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A frontmatter title | `---` `title: Pets` `---` | Supported | Drawn as the title when there is no `title` statement, as Mermaid draws it. |
| `%%` comments | `%% a comment`, `"Dogs" : 3 %% after` | Supported | On their own line or after a statement. |
| `#` comments | `# a comment` | Supported | Mermaid rejects them in a pie chart, and so does merfolk (`MF1004`). |
| `;` between statements | `"Dogs" : 3; "Cats" : 2` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). Put each section on its own line. |
| Two sections on one line | `"Dogs" : 3 "Cats" : 2` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| `click`, `style`, `classDef` | `click Dogs "https://…"` | Supported | Rejected, as in Mermaid. Not part of a pie chart: Mermaid rejects them, and so does merfolk (`MF1004`). |
| A `---` block or `%%{ … }%%` after the header | `---` … `---` between sections | Supported | Mermaid's grammar hides everything inside one, and so does merfolk. |
| Quotes inside an HTML tag in a label | `"<b class="big">Big</b>" : 3` | Supported | One label, `<b class='big'>Big</b>`, as Mermaid reads it. |
| HTML in a label | `"<b>Dogs</b>" : 3` | Supported | Drawn as written, tags and all, as Mermaid's pie chart draws it. |
| `<br>` in a label | `"Dogs<br>big" : 3` | Supported | Drawn as written, as Mermaid's pie chart draws it: pie labels have no line breaks. |
| Markdown in a label | ``"`**Dogs**`" : 3`` | Supported | Drawn as written, backticks and all, as in Mermaid: pie labels are not Markdown. |
| HTML in the title or accessibility text | `title a<b`, `title <script>x</script>Pets` | Drawn differently | merfolk draws and reads out the text as written. Mermaid passes the title, `accTitle` and `accDescr` (not the labels) through its HTML sanitizer, DOMPurify, so it draws `a` and `Pets`. Why: deliberate; merfolk draws text, never HTML, so there is nothing to sanitize ([DOMPurify](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| Entity codes | `"I #9829; dogs" : 3` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Sections under 1% of the whole | `"Big" : 1000` and `"Tiny" : 1` | Supported | Left out of the pie, as Mermaid leaves them out, and the other slices fill the circle; the section keeps its legend row, and the other percentages still count its value. |
| Every value zero | `"Dogs" : 0` and `"Cats" : 0` | Supported | The empty circle and the legend, as in Mermaid. |
| A title and no sections | `pie title Pets` | Drawn differently | merfolk draws the whole empty circle and the title. Mermaid works out its picture's width from the widest legend row, and with no rows the picture ends half the title's width right of the pie's centre, so most of the circle's right half is cut off. Why: deliberate, Mermaid's arithmetic breaks here ([pie chart design](../design/2026-11-22-pie-charts.md), choice 8). |
| A chart with only its header | `pie` | Drawn differently | Mermaid accepts it and draws the left half of an empty circle (as in the row above). merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002` ([common features](common.md#reading-a-source)). |
| A legend taller or wider than the chart | 24 sections beside the pie; a long label with the legend below | Drawn differently | Mermaid's picture keeps its fixed size and cuts off what does not fit (a legend of more than 20 rows beside the pie, a row wider than the chart above or below it). merfolk makes the picture big enough to hold all of it. Why: deliberate ([pie chart design](../design/2026-11-22-pie-charts.md), choice 8). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the chart as written; `MermaidAdaptation.TRANSCRIPT` draws a pie chart as `ADAPTIVE` does. The scene reports the step it took (`legendBelow`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The legend moves below the pie | a legend on the right, in a narrow view | Drawn differently | `legendBelow`, taken only for a legend authored on the left or right, when the chart is too wide to read at the view's width (scaled to fit, its legend text, 17 points unless the source sets another size, would shrink below the smallest text size the view allows), and only when the legend below makes the chart narrower. It is then placed as `legendPosition: bottom` places it, and the chart is about as wide as the pie. A legend authored above, below or over the pie is kept. |

## Limits

Mermaid has no limit on the sections of a pie chart. merfolk has this default, which an app can change (`Limits.maxNodes`, set for the views with `MermaidConfiguration.limits`). Past it, the chart fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 sections | 2,001 `"s1" : 1` lines | Not supported | Error `MF3002` ("More than 2000 slices"). A label given again does not count. `merfolk check` then also says "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it"; Mermaid 12.2.0 accepts it. |
