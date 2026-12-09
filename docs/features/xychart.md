# XY charts: what merfolk supports

Every feature of Mermaid's XY charts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:58-08:00
- **Revised**: 2026-12-09T03:25-08:00 (review fixes: what the views do after a character no word may hold or an unclosed quote, the label length limit, a line written before the categories and a value too large for a number, a palette entry that is not a colour, HTML Mermaid's sanitizer removes, and which demo charts were compared with Mermaid's render)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)

| | |
|---|---|
| What it is | Bar and line series over two axes: a category or number axis along the bottom (or the left, turned sideways) and a number axis up the side. |
| Starts with | `xychart`, or the older `xychart-beta`, optionally followed by `vertical` or `horizontal` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [120 of 120](../../conformance/fixtures/mermaid-xychart/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (101 accepted, 19 rejected), and on the 101 it reads the same diagram: the same axes (categories, or range, and title), series (bar or line, title, the `[x, value]` pairs Mermaid's database makes, point labels), title, accessibility text and orientation as Mermaid's database holds. The orientation, from the header or the `chartOrientation` setting, is the one setting compared; the other `xyChart:` settings and the theme variables are not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (three XY charts) and a one-off comparison of the two demo XY charts (`xychart` and `xychart-horizontal`) with Mermaid's own render, recorded in [the design](../design/2026-11-22-xy-and-radar-charts.md#checked-by); the 2026-11-22 visual audit did not cover XY charts (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions and sizes follow Mermaid's own chart builder, ported number for number, so they match Mermaid's given the same text sizes; text is in the app's font, so sizes differ a little. Colours are neo-lite's, not the older theme Mermaid draws XY charts in. In a view of fixed width the chart is laid out at the view's width, its bottom labels turned when they would run into each other ([below](#at-a-phones-width)). Bar values are left out where Mermaid draws them at its base size or fails. Labels are not run through Mermaid's HTML sanitizer, so a tag it removes, such as `<script>`, is drawn as written ([below](#not-in-mermaids-docs)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme), and the other theme colours and entries that are not colours; a value too large for a number; the header alone or with a title only (an empty placeholder); a bar too short to hold its value; a first series shorter than a bar series; HTML Mermaid's sanitiser changes, and entity codes (drawn as written); texts longer than 2,000 characters (cut); and the chart laid out at the view's width, with the bottom labels turned, at a phone's width. |
| Data only | None. |
| Ignored | Choosing another theme or look, and `useMaxWidth` and `theme` in the `xyChart:` section. |
| Not supported | Settings from the web page (`mermaid.initialize`); more than 2,000 categories or data points (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/xyChart.html) · [merfolk's XY and radar chart design](../design/2026-11-22-xy-and-radar-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#xy-charts) |

The tables follow the headings of Mermaid 12.2.0's XY chart page, then list [every XY chart setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given. merfolk's views parse leniently and draw what they can, which depends on the code:

- `MF1003` (a statement that does not fit the grammar): the broken statement is skipped and the rest of the chart is drawn.
- `MF1004` (a character no word may hold, outside quotes: a letter outside ASCII, `(`, `{`, `!`, a backtick, an entity code): reading stops at that character. What comes before it is kept, the statement it is in too when that part is whole (`title a(b` gives the title `a`), and nothing after it is read, so every later statement is lost. A chart left with no series draws nothing: `xychart`, `title a(b`, `bar [1, 2]` fails.
- `MF1005` (a quote never closed): the rest of the source becomes that quoted text, so every later statement is lost in the same way.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12.2.0's appearance for XY charts (its `default` theme) | `xychart` | Drawn differently | Mermaid draws XY charts in its older `default` theme: series in `#ECECFF`, `#8493A6`, `#FFC3A0` and on, text `#131300`, on a white background. merfolk draws them in its one look, neo-lite: series in Mermaid's `redux-color` palette (`#FFF4DD`, `#FFD8B1`, `#FFA07A`, `#ECEFF1`, `#D6DBDF`, `#C3E0A8`, `#FFB6A4`, `#FFD74D`, `#738FA7`, `#FFFFF0`), text in neo-lite's text colour, light or dark, and no background unless the source sets one, so the view's own shows. Sizes and positions are Mermaid's. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Choosing another theme or look | `config:` `theme: forest`, `look: handDrawn` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([why](../differences-from-mermaid.md#one-look)). |

## Example

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's example chart | `xychart` `title "Sales Revenue"` `x-axis [jan, …, dec]` `y-axis "Revenue (in $)" 4000 --> 11000` `bar […]` `line […]` | Supported | Twelve bars with a line over them, as Mermaid draws it, in neo-lite's colours (above). A chart like it, with named series, is one of the golden images. |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| A one-word text without quotes | `title Sales` | Supported | Letters, digits and `& + = * . # - _` make up a word (`Q-1`, `R&D`, `2024`). |
| A text with spaces, in quotes | `title "Sales Revenue"` | Supported | Anything but `"` may go inside the quotes, `;` and letters outside ASCII included. |
| Several words without quotes | `title Sales Revenue` | Supported | Read as Mermaid reads it: the words are joined with no space, so the title is drawn `SalesRevenue`. Quote a text with spaces, as Mermaid's page says. |
| A character outside a word, without quotes | `title a:b`, `x-axis [é, b]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003` for `:`, `MF1004` for a letter outside ASCII, `(`, `{` or `!`). With `MF1004` the views read nothing after the character, as the list before the first table says. Quote the text. |
| A quote never closed | `title "Sales` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`: `A quoted text is not closed with '"'`). The views take the rest of the source as the quoted text, so nothing after it is drawn as a statement, and a chart with no series before it draws nothing. |

## Orientations

| Feature | Example | Status | Details |
|---|---|---|---|
| Vertical, the default | `xychart` or `xychart vertical` | Supported | Categories along the bottom, values up the left. |
| Horizontal | `xychart horizontal` | Supported | Categories down the left, values along the top, bars running to the right. It is one of the golden images. |
| The orientation on a line of its own | `xychart` then `horizontal` on the next line | Supported | Mermaid rejects it, and so does merfolk (`MF1003`: the orientation may only follow the header). |
| Two orientations | `xychart horizontal vertical` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Title

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title "This is a simple example"` | Supported | Drawn at the top, centred over the plot, 20 points (`titleFontSize`). |
| An empty title | `title ""` | Supported | Mermaid rejects it (`""` is no text), and so does merfolk (`MF1003`). |

## x-axis

| Feature | Example | Status | Details |
|---|---|---|---|
| A number range, with a title | `x-axis Month 1 --> 12` | Supported | Ticks as Mermaid places them (d3's), the series' values spread evenly from the first number to the last. |
| A number range, without a title | `x-axis 1 --> 12` | Supported | |
| Categories, with a title | `x-axis "Month" [jan, "feb 2", mar]` | Supported | One band per category, the series' values in order. |
| Categories, without a title | `x-axis [jan, feb, mar]` | Supported | |
| Categories that are numbers | `x-axis [2021, 2022]` | Supported | Categories, not a range. |
| A category written twice | `x-axis [a, a, b]` | Supported | One band for both, as d3's band scale makes it, so their bars are drawn on top of each other, as in Mermaid. |
| A title only | `x-axis "Month"` | Supported | The range comes from the first series: 1 to its number of values. |
| A number before the categories | `x-axis 2024 [a, b]` | Supported | Mermaid rejects it (a number starts a range), and so does merfolk (`MF1003`). Quote it: `x-axis "2024" [a, b]`. |
| `x-axis` given twice | `x-axis [a, b]` then `x-axis [c, d]` | Supported | The last one wins, as in Mermaid. |

## y-axis

| Feature | Example | Status | Details |
|---|---|---|---|
| A range, with a title | `y-axis "Revenue (in $)" 4000 --> 11000` | Supported | |
| A range, without a title | `y-axis 0 --> 100` | Supported | |
| A title only | `y-axis "Revenue"` | Supported | The range runs from the smallest value of every series to the largest, as Mermaid makes it. |
| Negative numbers | `y-axis -10 --> 10` | Supported | |
| A range written high to low | `y-axis 10 --> 0` | Supported | The axis runs from 10 at the bottom to 0 at the top, as Mermaid draws it. |
| Categories | `y-axis [a, b]` | Supported | Mermaid rejects it (the y-axis takes numbers only), and so does merfolk (`MF1003`). |
| `y-axis` given twice | `y-axis 0 --> 10` then `y-axis "Units"` | Supported | Each one sets what it gives: here the range from the first and the title from the second, as in Mermaid. |
| No axes at all | `xychart` then `line [1, 2, 3]` | Supported | Mermaid's page says both axes are optional: the x-axis runs from 1 to the number of values, the y-axis over the values. |

## Line chart

| Feature | Example | Status | Details |
|---|---|---|---|
| A line | `line [2.3, 45, .98, -3.4]` | Supported | Drawn 2 points wide through its points, in the next colour of the palette. |
| A named line, in the legend | `line "series name" [2.3, 45, .98, -3.4]` | Supported | See [Legend](#legend). |
| Numbers with a sign, or without a leading 0 | `line [+1.3, .6, -.34]` | Supported | |
| Numbers with an exponent | `line [1e3, 2]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| No values | `line []` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| More values than categories | `x-axis [a, b]` then `line [1, 2, 3, 4]` | Supported | Cut to the categories, as Mermaid's database cuts it; the y-axis range comes from the values kept. |
| Fewer values than categories | `x-axis [a, b, c, d]` then `line [1, 2]` | Supported | The line stops at its last value, as a browser stops drawing Mermaid's path at its first missing point. |
| A value too large for a number | `y-axis 0 --> 10` then `line [1 "p", 1000…0 "q", 3 "r"]`, the middle value 310 digits or more | Drawn differently | Read as Mermaid reads it (the value is infinite). Both stop the line at that point. Mermaid then draws that point's label in the chart's top-left corner and the labels after it at their points; merfolk draws no point label from that point on. Why: not yet; a browser draws Mermaid's label whose position is not a number at the corner, and merfolk draws nothing it cannot place ([the design](../design/2026-11-22-xy-and-radar-charts.md#where-merfolk-draws-differently-from-mermaid)). |

## Bar chart

| Feature | Example | Status | Details |
|---|---|---|---|
| Bars | `bar [2.3, 45, .98, -3.4]` | Supported | As wide as Mermaid draws them, standing on the plot's bottom (not on 0), as Mermaid draws them. |
| Named bars, in the legend | `bar "series name" [2.3, 45, .98, -3.4]` | Supported | See [Legend](#legend). |
| Several bar series | `bar [3, 5]` then `bar [4, 2]` | Supported | Drawn on top of each other at each category, the later series in front, as Mermaid draws them (not side by side). |
| A bar with no value | `x-axis [a, b, c, d]` then `bar [1, 2]` | Supported | Not drawn, as Mermaid's bar is not; a screen reader reads it as "no value". |
| A bar below the y-axis's minimum | `y-axis 5 --> 10` then `bar [1, 8]` | Supported | Not drawn (its height would be below 0), as in Mermaid. |
| A series written before the x-axis's categories | `bar [1, 2, 3]` then `x-axis [a, b]`; `line [1 "p", 2 "q", 3]` then `x-axis [a, b]` | Supported | The series' points keep the numbers 1, 2, 3, which are not categories, so every point is placed at the first category, as Mermaid places them: the bars on top of each other there, a line straight up through its points, with its point labels at them. Write the axis first. |

## Legend

| Feature | Example | Status | Details |
|---|---|---|---|
| A legend for named series | `line "avg" […]`, `line "p95" […]` | Supported | Drawn at the right of the plot when it fits: for each series a square (a bar series) or a short line (a line series) in its colour, then its name, 14 points (`legendFontSize`). |
| Unnamed series | `line […]` | Supported | Left out of the legend. An empty name, `bar "" […]`, counts as none. |
| Turning the legend off | `xyChart:` `showLegend: false` | Supported | |

### Simplest example

| Feature | Example | Status | Details |
|---|---|---|---|
| The header and one series | `xychart` then `line [+1.3, .6, 2.4, -.34]` | Supported | |
| The header alone, or with a title only | `xychart` then `title "Sales"` | Drawn differently | Mermaid accepts the source, then its renderer fails ("No Plot to render") and draws its error picture. merfolk's views show their empty placeholder, and `Merfolk.validate` fails it with `MF5002`. |

## Chart Configurations

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings in the frontmatter | `config:` `xyChart:` `width: 900` | Supported | Every key is listed under [Settings](#settings). |
| Settings in a directive | `%%{init: {"xyChart": {"showDataLabel": true}}}%%` | Supported | |
| A directive's `config` key | `%%{init: {"config": {"width": 900}}}%%` | Supported | Mermaid moves it to `xychart`, which is not a settings key, so it changes nothing, and merfolk does the same (info `MF2008`). Use `xyChart`. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ xyChart: { width: 900 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Chart Theme Variables

Set under `themeVariables:` `xyChart:`. A value that is not a colour is ignored with warning `MF4001`, and the default is kept. An app can drop a source's colours ([`sourceStyles`](../theming.md#sourcestyles)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `backgroundColor` | `backgroundColor: '#f5f5f4'` | Supported | Fills the whole chart. Unset, merfolk draws no background and the view's own shows ([above](#default-theme-and-look)). |
| `titleColor` | `titleColor: '#ff0000'` | Supported | |
| `dataLabelColor` | `dataLabelColor: '#00ff00'` | Supported | The bars' values ([below](#displaying-individual-values-on-a-bar-chart)). Unset, `#131300` in light and dark, as Mermaid's themes leave it. |
| `legendTextColor` | `legendTextColor: '#0000ff'` | Supported | |
| `xAxisLabelColor`, `xAxisTitleColor`, `xAxisTickColor`, `xAxisLineColor` | `xAxisLineColor: '#16a34a'` | Supported | |
| `yAxisLabelColor`, `yAxisTitleColor`, `yAxisTickColor`, `yAxisLineColor` | `yAxisTickColor: '#777777'` | Supported | |
| `plotColorPalette` | `plotColorPalette: '#e11d48, #0ea5e9'` | Supported | See the next section. |
| Other theme colours | `themeVariables:` `primaryTextColor: '#ff0000'` | Drawn differently | merfolk colours the XY chart's title, legend and axes from `primaryTextColor`, as its look derives the `xyChart` colours. Mermaid 12.2.0's XY chart reads only the `xyChart` colours a source sets, so there the text stays `#131300`. Set `xyChart.titleColor` and the others to colour both alike. Why: not decided yet; no decision records it. |

### Setting Colors for Lines and Bars

| Feature | Example | Status | Details |
|---|---|---|---|
| One colour per series, in order | `plotColorPalette: '#000000, #0000FF, #00FF00, #FF0000'` | Supported | The first series takes the first colour, and so on, bars and lines alike. |
| More series than colours | eleven series with the default palette | Supported | The colours are taken round again, as in Mermaid. |
| An entry that is not a colour | `plotColorPalette: 'red, nope'` | Drawn differently | merfolk draws that series black, bars and lines alike, with no note. Mermaid writes the entry into its picture as it is; a browser ignores the colour, so its bars take the chart's text fill, `#333`, and its line is not drawn at all (a line has no other stroke to take). Why: not decided yet; no decision records it. Write a colour. |

## Displaying individual values on a bar chart

| Feature | Example | Status | Details |
|---|---|---|---|
| Values inside the bars | `xyChart:` `showDataLabel: true` | Supported | Each bar's value near its top end, at one size for the series: the largest whole size at which every value fits its bar, as Mermaid's renderer works it out (except as the next rows say). |
| Values outside the bars | `showDataLabel: true`, `showDataLabelOutsideBar: true` | Supported | Above each bar, or past its end in a horizontal chart. |
| The values of the first series on every bar series | `line [1, 2]` then `bar [5, 6]`, with `showDataLabel` | Supported | Mermaid's renderer labels every bar series with the first series' values, whatever that series is; merfolk does the same. |
| A bar too short to hold its value | `bar [12, 2]` with no `y-axis` range, with `showDataLabel` | Drawn differently | The smallest value's bar stands only a few points tall when the y-axis starts at that value, as it does when the source gives no range. Mermaid's arithmetic then gives a size below zero, which the browser ignores, so Mermaid draws every value at its base size (16 px). merfolk draws no values at all. Give the y-axis a range that starts below the smallest value (`y-axis 0 --> 15`) and both draw them alike. Why: not yet; merfolk takes a size below zero as Mermaid's `0px`, which draws nothing ([the design](../design/2026-11-22-xy-and-radar-charts.md#choices), choice 5). |
| A first series shorter than a bar series | `x-axis [a, b, c]`, `line [1]`, `bar [1, 2, 3]`, with `showDataLabel` | Drawn differently | Mermaid's renderer fails and draws its error picture. merfolk draws the chart and leaves out the values it has none for. Why: deliberate ([diagrams Mermaid fails to draw](../differences-from-mermaid.md#sankey-links-that-close-a-loop)). |

## Per-point text labels for line charts

| Feature | Example | Status | Details |
|---|---|---|---|
| A label on each point | `line [540 "PaLM", 65 "LLaMA-65B"]` | Supported | 12 points, in the line's colour, 10 above the point; 10 to its right in a horizontal chart. |
| Some points labelled | `line [25 "Launch", 45, 72, 90 "Target Hit"]` | Supported | |
| A label with no space before it | `line [25"A", 3]` | Supported | Read as Mermaid reads it. |
| Labels on bars | `bar [25 "Launch", 45]` | Supported | Accepted and not drawn, as Mermaid's page says. |

## Example on config and theme

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings and theme variables together | `config:` `xyChart:` `width: 900`, `height: 600`, `showDataLabel: true`, `themeVariables:` `xyChart:` `titleColor: "#ff0000"` | Supported | Drawn 900 by 600 as written; in a phone's view, laid out again at its width ([below](#at-a-phones-width)). |

## Settings

Every key of the `xyChart:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `xyChart:` …) or a directive (`%%{init: {"xyChart": {…}}}%%`). The axis keys are set under `xAxis:` and `yAxis:`, each axis on its own. A number outside the range merfolk takes is moved to the nearer end, with warning `MF2008`: `width` and `height` 1 to 10,000, the font sizes 1 to 200, the paddings and `tickLength` 0 to 1,000, `tickWidth` and `axisLineWidth` 0 to 100, `plotReservedSpacePercent` 0 to 100. A value of the wrong kind (`showDataLabel: "yes"`) is ignored with info `MF2008`. Text is drawn at the sizes these keys give, in the app's font ([fonts](../differences-from-mermaid.md#fonts)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `width` | `width: 900` | Supported | The chart's width (700). In a phone's view merfolk may lay it out narrower ([below](#at-a-phones-width)). |
| `height` | `height: 600` | Supported | The chart's height (500). |
| `titleFontSize` | `titleFontSize: 24` | Supported | |
| `titlePadding` | `titlePadding: 12` | Supported | |
| `showTitle` | `showTitle: false` | Supported | |
| `showLegend` | `showLegend: false` | Supported | |
| `legendFontSize` | `legendFontSize: 16` | Supported | |
| `legendPadding` | `legendPadding: 12` | Supported | |
| `showDataLabel` | `showDataLabel: true` | Supported | See [the values on bars](#displaying-individual-values-on-a-bar-chart), whose last rows say where the values differ. |
| `showDataLabelOutsideBar` | `showDataLabelOutsideBar: true` | Supported | |
| `chartOrientation` | `chartOrientation: horizontal` | Supported | `vertical` or `horizontal`; another value is ignored with info `MF2008`. An orientation after the header wins over it, as in Mermaid. |
| `plotReservedSpacePercent` | `plotReservedSpacePercent: 60` | Supported | The share of the chart the plot takes before the title, axes and legend. Mermaid's schema asks for 30 or more; merfolk takes 0 to 100, as the note above says. |
| `xAxis`, `yAxis` | `xAxis:` `showTick: false` | Supported | Each takes the keys below. |
| `showLabel` | `xAxis:` `showLabel: false` | Supported | The tick values or categories. |
| `labelFontSize` | `yAxis:` `labelFontSize: 10` | Supported | |
| `labelPadding` | `xAxis:` `labelPadding: 3` | Supported | |
| `showTitle` (of an axis) | `yAxis:` `showTitle: false` | Supported | |
| `titleFontSize` (of an axis) | `xAxis:` `titleFontSize: 12` | Supported | |
| `titlePadding` (of an axis) | `xAxis:` `titlePadding: 3` | Supported | |
| `showTick` | `xAxis:` `showTick: false` | Supported | |
| `tickLength` | `xAxis:` `tickLength: 8` | Supported | |
| `tickWidth` | `xAxis:` `tickWidth: 3` | Supported | |
| `showAxisLine` | `yAxis:` `showAxisLine: false` | Supported | |
| `axisLineWidth` | `yAxis:` `axisLineWidth: 3` | Supported | |
| `labelRotation` | `xAxis:` `labelRotation: 45` | Supported | Turns the labels of the axis along the bottom about their tops, the axis growing to hold them (at 45°, one of the golden images). Only the bottom axis turns, as in Mermaid: the y-axis, and either axis of a horizontal chart, keep theirs level. Outside -90 to 90 it is taken as 0, as in Mermaid. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the chart to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Supported | Info `MF2008`. Mermaid's XY chart renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's XY chart renderer has one layout too, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its XY chart page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| The `xychart-beta` header | `xychart-beta` | Supported | The older spelling; read as `xychart`. |
| The header written twice | `xychart` then `xychart-beta horizontal` | Supported | Read as one header, the orientation kept, as in Mermaid. |
| Another word after `xychart` | `xychartfoo`, `xychart-gamma` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| The header in capitals | `XYCHART` | Supported | Mermaid rejects it (no diagram type), and so does merfolk (`MF1001`, with a hint). |
| Keywords in any case after the header | `TITLE "T"`, `X-AXIS [a, b]`, `BAR [1, 2]` | Supported | As in Mermaid's grammar. |
| A frontmatter title | `---` `title: Sales` `---` | Supported | Drawn as the title when there is no `title` statement, as Mermaid draws it. |
| `accTitle` and `accDescr` | `accTitle: Sales`, `accDescr: Monthly sales` | Supported | The screen reader's label and description for the chart ([common features](common.md#accessibility)). Beyond Mermaid, each axis, bar and line is its own screen-reader element ("x-axis: jan to dec", "Sales, jan: 5000", "Trend: jan 5000, feb 6000, …"); with no `accTitle` the chart is announced by its title, if it has one. |
| A description over several lines | `accDescr {` … `}` | Supported | Also on one line: `accDescr { Monthly sales }`. |
| An `accDescr {` never closed | `accDescr {` at the end | Supported | Accepted with no description, as in Mermaid. |
| `accTitle` without `:` | `accTitle Sales` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Statements without line breaks | `xychart title "T" x-axis [a, b] bar [1, 2]` | Supported | Three statements, as in Mermaid. |
| `;` between statements | `xychart; title "T"; bar [1, 2]` | Supported | A `;` in an unquoted text ends the statement, so `title a;b` is rejected by Mermaid and by merfolk (`MF1003`); in quotes it is text. |
| A line ending in a space | `bar [1, 2, ` and `3]` on the next line | Supported | The space takes the line break with it, so the statement goes on to the next line, as in Mermaid. |
| `%%` comments | `%% a comment`, `bar [1, 2] %% values` | Supported | On their own line or after a statement. |
| `%%` straight after a character | `x-axis [a, b]%% x` | Supported | Rejected, as in Mermaid. Mermaid's comment rule takes the character before `%%` too (here the `]`), so Mermaid rejects it, and so does merfolk (`MF1003`). Leave a space before `%%`. |
| `#` comments | `# a comment` | Supported | Rejected, as in Mermaid. Not a comment in an XY chart: Mermaid rejects it, and so does merfolk (`MF1003`). |
| A keyword inside an unquoted text | `title sales bar chart`, `x-axis [line, bar]`, `title horizontally` | Supported | `bar`, `line`, `title`, `x-axis` and `y-axis` as whole words, and `vertical` or `horizontal` at the start of a word, are keywords there too, as in Mermaid. Mostly the source is then rejected, by Mermaid and by merfolk (`MF1003`); `title my title here` is accepted by both as two `title` statements, and the title drawn is `here`. A word that only contains one, such as `barchart` or `titles`, is fine. Quote the text: `x-axis ["line", "bar"]`. |
| Markdown | ``title "`**bold**`"`` | Supported | Drawn as written, backticks and stars, as Mermaid's XY chart draws it: its text is not Markdown. A backtick outside quotes is rejected by both (`MF1004`). |
| HTML and `<br>` | `title "one<br>two"`, `title "<b>bold</b>"` | Supported | Drawn as written, tags and all, on one line, as Mermaid's XY chart draws it. This holds for HTML that Mermaid's sanitizer keeps as written, as it keeps these two; the next row has the rest. |
| HTML Mermaid's sanitizer changes | `title "<script>x</script>T"`, `title "a<img src=x onerror=y>b"`, `title "a<br/>b"`, `title "a < b"` | Drawn differently | Mermaid runs each text through its HTML sanitizer (DOMPurify) before it keeps it, then draws what is left as written: `T`, `a<img src="x">b`, `a<br>b`, `a &lt; b`. merfolk keeps and draws the text as the source has it. Both accept these sources, and the corpus check compares such labels as the sanitizer would write merfolk's, so it does not catch this. Why: deliberate ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| Entity codes | `title "I #9829; charts"` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |
| Entity codes outside quotes | `title Fish#amp;chips` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| `wrap` and `%%{wrap}%%` | `config:` `wrap: true` | Supported | Info `MF2008`. Mermaid's XY chart does not wrap its text either. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the chart as written. The scene reports the step it took (`fitChart`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The chart laid out at the view's width | any chart 700 wide, in a phone's view | Drawn differently | `fitChart`, taken when the chart as written would have to be scaled below readable text to fit (in a view 358 points wide, at the default text size, any chart wider than about 400). The chart is laid out again by Mermaid's arithmetic at the narrowest width of the view's width class (320 points for that view), its text sizes and height kept. |
| The bottom labels turned | twelve month names, in a phone's view | Drawn differently | Part of `fitChart`: when the labels along the bottom would then run into each other, they are turned upright (-90°, as `xAxis.labelRotation: -90` turns them) and the axis grows to hold them. Not when the source sets `labelRotation` itself. |
| The chart laid out wider, for the view to scale down | a horizontal chart's values along the top, in a phone's view | Drawn differently | Part of `fitChart`: when labels still meet (the values along the top of a horizontal chart less than 4 points apart, or turned labels taller than their step), the chart is laid out at the narrowest whole width, up to the authored one, at which they stand apart (the demo's horizontal chart: 420 points), and the view scales it down. When only the authored width does, the chart is as written. |

## Limits

Mermaid has no size limits on an XY chart. merfolk has the limits below. The first two are defaults an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`); past either, the chart fails: the views draw nothing, and `merfolk check` says it fails. The label length limit in the last row is fixed, and the chart is still drawn. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 categories | `x-axis [c0, c1, …, c2000]` | Not supported | Error `MF3002` ("More than 2000 categories"). |
| More than 2,000 data points | `bar […]` with 1,001 values and `line […]` with 1,000 | Not supported | Error `MF3002` ("More than 2000 data points"), counted over every series together. |
| A text longer than 2,000 characters | a `title`, axis title, category or series name of 2,100 characters | Drawn differently | The chart is drawn, the text cut to its first 1,999 characters and `…`, with warning `MF3011` ([the label length limit](../../conformance/diagnostics.md#mf3011)). A point label that long is cut the same way, without the warning. Mermaid draws the text whole. Why: deliberate, to bound the work. |
