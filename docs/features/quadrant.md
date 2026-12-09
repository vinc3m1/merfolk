# Quadrant charts: what merfolk supports

Every feature of Mermaid's quadrant charts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:57-08:00
- **Revised**: 2026-12-09T03:20-08:00 (review fixes: the HTML Mermaid's label cleaner changes, `<br/>` and `<br />`, an axis with only its second label or none, the characters a class name takes, `click` on its own row, what the corpus figure checks)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)

| | |
|---|---|
| What it is | Points plotted on a square split into four quadrants, with a label for each axis and each quadrant. |
| Starts with | `quadrantChart` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [50 of 50](../../conformance/fixtures/mermaid-quadrant/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (49 accepted, 1 rejected), and on the 49 it reads the same diagram: the same title, axis labels, quadrant labels, points (label, class, coordinates and styles), class definitions and accessibility text as Mermaid's database holds. No settings are compared: Mermaid's quadrant database holds none, so a source's `quadrantChart:` settings or theme colours are not part of the check. This checks the parser only. One of the 49, a bare `quadrantChart` with nothing else, then fails `Merfolk.validate` and `merfolk check` (error `MF5002`), because merfolk has nothing to draw where Mermaid draws four empty quadrants ([a chart with nothing to plot](#syntax)). This checks reading only. Drawing is checked against merfolk's own golden images (three quadrant charts: the basic chart, point styles, theme colours); the 2026-11-22 side-by-side audit did not include quadrant charts (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Sizes and positions are Mermaid's own quadrant renderer arithmetic, ported number for number, with its default settings; text is in the app's font at Mermaid's sizes. The colours are neo-lite's, not those of the older theme Mermaid draws quadrant charts in. In a view of fixed width too narrow for Mermaid's 500-point chart, merfolk draws the chart as wide as the view and wraps its labels ([below](#at-a-phones-width)). |
| Drawn differently | A chart with nothing to plot (an empty placeholder); coordinates Mermaid reads as outside 0 to 1; the colours (merfolk's, not Mermaid's own for quadrant charts); a radius or outline wider than 1,000; `<br/>`, `<br />` and `<BR>`, HTML Mermaid's cleaner changes, and entity codes (drawn as written); and the chart as wide as the view, with labels wrapped, at a phone's width. |
| Data only | None. |
| Ignored | Every `quadrantChart:` size, padding, font size and position setting (`chartWidth`, `chartHeight`, `titlePadding`, `titleFontSize`, `quadrantPadding`, `quadrantTextTopPadding`, `quadrantLabelFontSize`, the two border widths, the axis label paddings, font sizes and positions, `pointTextPadding`, `pointLabelFontSize`, `pointRadius`), `useMaxWidth` and `theme`. |
| Not supported | Settings from the web page (`mermaid.initialize`); CSS classes and a stylesheet; more than 2,000 points (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/quadrantChart.html) · [merfolk's quadrant chart design](../design/2026-11-22-journeys-and-quadrant-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#quadrant-charts) |

The tables follow the headings of Mermaid 12.2.0's quadrant chart page, then list [every quadrant setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check --strict`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the chart without the broken statement.

## Example

| Feature | Example | Status | Details |
|---|---|---|---|
| The example on Mermaid's page | `title Reach and engagement of campaigns`, `x-axis Low Reach --> High Reach`, `quadrant-1 We should expand`, `Campaign A: [0.3, 0.6]` … | Supported | The title, both axes, the four quadrant labels and the six points, each where Mermaid puts it, in neo-lite's colours ([below](#chart-theme-variables)). |

## Syntax

The two notes at the top of Mermaid's syntax section.

| Feature | Example | Status | Details |
|---|---|---|---|
| Labels when there are no points | `quadrant-1 Plan`, `x-axis Low --> High`, no points | Supported | Each quadrant's label in the middle of its quadrant, and the x-axis labels above the chart, as Mermaid draws them. |
| Labels once there are points | the same, and `A: [0.3, 0.6]` | Supported | The quadrant labels move to the top of their quadrants (5 below the edge) and the x-axis labels below the chart, as in Mermaid. |
| Coordinates from 0 to 1 | `A: [0, 1]` | Supported | 0 is the left or bottom edge, 1 the right or top. Other ways of writing a coordinate are [under Points](#points). |
| A chart with nothing to plot | `quadrantChart` alone, or with only `accTitle` or `classDef` | Drawn differently | Mermaid accepts it and draws the four empty quadrants and their borders. merfolk's views show their empty placeholder, and `Merfolk.validate` (and `merfolk check`) fails it with `MF5002`, as for every type ([common features](common.md#reading-a-source)). A title, an axis label, a quadrant label or a point is enough for merfolk to draw the whole chart. |

### Title

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title Reach and engagement` | Supported | Centred over the chart, 10 from the top, at 20 points, in `quadrantTitleFill`. It does not wrap, as in Mermaid, so a long title runs past the chart's edges in both; only a chart fitted to a phone's width wraps it ([below](#at-a-phones-width)). |
| Everything after `title` is the title | `title Top #1 ideas (2024); <b>new</b>` | Supported | The rest of the line, `;`, `#`, brackets and tags included, drawn as written, as Mermaid draws it. |
| `title` with nothing after it | `title` | Supported | No title, and no room kept for one, as in Mermaid. |

### x-axis

| Feature | Example | Status | Details |
|---|---|---|---|
| Left and right labels | `x-axis Low Reach --> High Reach` | Supported | Each centred on its half of the chart, at 16 points in `quadrantXAxisTextFill`. |
| The left label only | `x-axis Low Reach` | Supported | Starts at the chart's left edge, as Mermaid places it. |
| An arrow with nothing after it | `x-axis Low -->` | Supported | Mermaid adds ` ⟶` to the left label, and so does merfolk: `Low ⟶` is drawn. |
| A longer arrow | `x-axis Low ----> High` | Supported | Two or more dashes, then `>`. |
| The right label only | `x-axis --> High` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a text, found '-->'"): the left label must come first. A quoted space for the left label, `x-axis " " --> High`, is accepted by both and leaves the left half unlabelled (an empty `""` is rejected by both). |
| `x-axis` with nothing after it | `x-axis` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a text, found a line break"). |

### y-axis

| Feature | Example | Status | Details |
|---|---|---|---|
| Bottom and top labels | `y-axis Low Engagement --> High Engagement` | Supported | Turned to read upward, left of the chart, each centred on its half, at 16 points in `quadrantYAxisTextFill`. |
| The bottom label only | `y-axis Low Engagement` | Supported | Starts at the bottom of the chart and reads upward, as Mermaid places it. |
| An arrow with nothing after it | `y-axis Low -->` | Supported | `Low ⟶`, as for the x-axis. |
| The top label only | `y-axis --> High` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): the bottom label must come first, or a quoted space, `y-axis " " --> High`, as for the x-axis. |
| `y-axis` with nothing after it | `y-axis` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Quadrants text

| Feature | Example | Status | Details |
|---|---|---|---|
| `quadrant-1` to `quadrant-4` | `quadrant-1 We should expand` | Supported | 1 is top right, 2 top left, 3 bottom left, 4 bottom right; at 16 points in `quadrant1TextFill` to `quadrant4TextFill`. They do not wrap, as in Mermaid; only a chart fitted to a phone's width wraps them ([below](#at-a-phones-width)). |
| Any other number | `quadrant-5 Other` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Points

| Feature | Example | Status | Details |
|---|---|---|---|
| A point | `Point 1: [0.75, 0.80]` | Supported | A circle of radius 5 where its coordinates put it, in the text colour ([`quadrantPointFill`](#chart-theme-variables)), its label at 12 points centred 5 below it. |
| Spaces around the coordinates, or none | `P : [ 0.5 , 0.5 ]`, `P:[0.5,0.5]` | Supported | |
| Many points | several point lines | Supported | The first point is drawn on top of the later ones, as Mermaid draws them (its database holds the newest first). |
| Coordinates written another way | `[1.0, 0.5]`, `[.5, 0.5]`, `[-0.1, 0.5]`, `[1.5, 0.5]` | Supported | Mermaid's point rule takes only `0`, `1`, or `0`, one more character and digits; it rejects these, and so does merfolk (`MF1004`, at the character). |
| Coordinates Mermaid reads as outside 0 to 1 | `[0x5, 0.5]`, `[0b11, 0.5]`, `[015, 0.5]`, `[0,5, 0.5]` | Drawn differently | Accepted, as Mermaid accepts them, and read as JavaScript reads numbers: 5, 3, 15, and not a number for `0,5`. Mermaid draws such a point past the plot, off its canvas (or, for `0,5`, half cut off at the canvas's edge, its label in the top-left corner). merfolk leaves it out of the drawing, the reading order and the tap targets, with no note; the parsed diagram keeps it (`QuadrantModel.points`). Why: deliberate, rather than draw a point where its data does not put it ([quadrant design](../design/2026-11-22-journeys-and-quadrant-charts.md#where-merfolk-draws-differently-from-mermaid)). |

## Chart Configurations

| Feature | Example | Status | Details |
|---|---|---|---|
| The settings in the table on Mermaid's page | `config:` `quadrantChart:` `chartWidth: 400` | Ignored | Info `MF2008` for each key ("merfolk does not use it"); the chart is drawn with Mermaid's defaults. Every key, with what Mermaid does with it, is under [Settings](#settings). Why: not yet. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ quadrantChart: { chartWidth: 400 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Chart Theme Variables

Set in the frontmatter (`config:` `themeVariables:` …) or a directive. An app can drop the colours a source sets ([`sourceStyles`](../theming.md#sourcestyles)). A value that is not a colour is ignored with warning `MF4001` ([common features](common.md#settings)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's own colours for quadrant charts | any quadrant chart | Drawn differently | Mermaid 12.2.0 draws quadrant charts in its older `default` theme. merfolk draws them in neo-lite, deriving the quadrant colours from neo-lite's `primaryColor`, `primaryTextColor` and `primaryBorderColor` as Mermaid derives them from its theme's. Sizes and positions are Mermaid's. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| `quadrant1Fill`, `quadrant2Fill`, `quadrant3Fill`, `quadrant4Fill` | `quadrant1Fill: '#e8f5e9'` | Supported | Each quadrant's fill. Unset, quadrant 1 is `primaryColor` and quadrants 2, 3 and 4 are 5, 10 and 15 lighter in each of red, green and blue, as in Mermaid. |
| `quadrant1TextFill`, `quadrant2TextFill`, `quadrant3TextFill`, `quadrant4TextFill` | `quadrant1TextFill: '#ff0000'` | Supported | Each quadrant label's colour. Unset, `primaryTextColor`, then 5, 10 and 15 darker. |
| `quadrantPointFill` | `quadrantPointFill: '#0066cc'` | Supported | The fill of every point without a `color` of its own, and the outline of a point with a `stroke-width` but no `stroke-color`. Unset, points are in the text colour and have no outline: Mermaid's theme computes no colour for it (a slip in its code gives `hsl(…, NaN%)`), so its points take the drawing's text colour, and merfolk does the same. |
| `quadrantPointTextFill` | `quadrantPointTextFill: '#333333'` | Supported | Point labels. |
| `quadrantXAxisTextFill`, `quadrantYAxisTextFill` | `quadrantXAxisTextFill: '#666666'` | Supported | The axis labels. |
| `quadrantInternalBorderStrokeFill`, `quadrantExternalBorderStrokeFill` | `quadrantExternalBorderStrokeFill: '#000000'` | Supported | The two lines between the quadrants, and the chart's outer border. |
| `quadrantTitleFill` | `quadrantTitleFill: '#000000'` | Supported | The title. |
| CSS classes and a stylesheet: `quadrants`, `quadrant`, `border`, `data-points`, `data-point`, `labels`, `label`, `title` | `themeCSS: '.data-point circle { fill: red; }'` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with the theme variables above, the point styles below, or from the app ([theming guide](../theming.md)). |

## Example on config and theme

| Feature | Example | Status | Details |
|---|---|---|---|
| The chart size in Mermaid's example | `quadrantChart:` `chartWidth: 400`, `chartHeight: 400` | Ignored | Info `MF2008` for each. Mermaid draws this chart 400 by 400; merfolk draws it 500 by 500 ([settings](#settings)). Why: not yet. |
| A theme colour without `#`, as in Mermaid's example | `quadrant1TextFill: "ff0000"` | Supported | Not a colour: merfolk keeps its own colour for quadrant 1's label, with warning `MF4001`. Mermaid accepts it and writes it into its SVG, which cannot read it either, so Mermaid's label is not red. Write `"#ff0000"`. |
| A quoted label with a symbol | `y-axis Not Important --> "Important ❤"` | Supported | |

### Point styling

Styles follow a point's coordinates, separated by commas, or are shared through a class. Mermaid checks each style as it reads the source and rejects the diagram on one it cannot take; merfolk rejects the same ones, with `MF1601` and Mermaid's own message, and the lenient views skip that point or `classDef`.

| Feature | Example | Status | Details |
|---|---|---|---|
| `color` | `Point B: [0.8, 0.1] color: #ff3300` | Supported | The point's fill: `#` and three or six hex digits. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `color` without `#` | `color: ff3300` | Supported | Mermaid's check takes it (`#` is optional there), and then its SVG cannot read it, so the point keeps the default colour; merfolk draws the default colour too. |
| `color` that is not hex | `color: red`, `color: #12345` | Supported | Mermaid rejects it ("value for color red is invalid, please use a valid hex code"), and so does merfolk (`MF1601`). |
| `radius` | `Point A: [0.9, 0.0] radius: 12` | Supported | Digits only. `radius: 2.5` Mermaid rejects, and so does merfolk (`MF1003`, at the `.`). An app that drops source styles ([`sourceStyles`](../theming.md#sourcestyles)) keeps the default radius, 5. |
| `stroke-width` | `stroke-width: 5px` | Supported | The outline's width: digits and `px`. `stroke-width: 5` Mermaid rejects, and so does merfolk (`MF1601`). Dropped with the radius when an app drops source styles. |
| `stroke-color` | `stroke-color: #10f0f0` | Supported | The outline's colour, as `color` takes it. Drawn only with a `stroke-width`, as Mermaid's page says: alone it shows nothing, in both. |
| A style Mermaid does not have | `fill: #ffffff`, `RADIUS: 5` | Supported | Mermaid rejects it ("style named fill is not supported."), and so does merfolk (`MF1601`). Style names are lower case. |
| A style given twice | `radius: 10, radius: 20` | Supported | The last one wins. |
| Spaces around a style's `:` | `radius : 10` | Supported | |
| A radius or outline wider than 1,000 | `radius: 5000` | Drawn differently | Drawn at 1,000, with no note; Mermaid draws any size. Why: deliberate, so no source can ask the views for a shape of any size ([quadrant design](../design/2026-11-22-journeys-and-quadrant-charts.md#where-merfolk-draws-differently-from-mermaid)). |
| A class on a point, with `classDef` | `Point A:::class1: [0.9, 0.0]` and `classDef class1 color: #109060` | Supported | The `classDef` can come before or after the points that use it, as in Mermaid. It takes the same four styles. |
| Order of preference | `Campaign F:::class3: [0.4, 0.5] color: #0000ff` with `classDef class3 color: #f00fff, radius : 10` | Supported | The point's own styles, then its class's, then the theme's, as Mermaid's page says: this point is blue, with radius 10. |
| A class that is not defined | `A:::nope: [0.5, 0.5]` | Supported | The point is drawn with the default styles, with no note, as in Mermaid. |
| White space in `classDef` | `classDef  class1 color: #109060` | Supported | Mermaid takes exactly one space before and after the class name and rejects any other, and so does merfolk (`MF1003`). |
| Class names | `classDef my-class …`, `classDef c&d#*é …`, `A:::my_class: …` | Supported | A `classDef` name takes ASCII letters, digits, letters and symbols outside ASCII (`é`, `中`, `❤`), `-`, `&`, `#`, `*`, `,` and `:`; any other character (`_`, `.`, `+`, `$` …) Mermaid rejects, and so does merfolk (`MF1003`). `:::` takes only ASCII letters, digits and `_`: `A:::my-class` and `A:::é` are rejected (`MF1003`, `MF1004`). So only a name of ASCII letters and digits can be both defined and used; a `classDef` with any other name is accepted but no point can take it, in Mermaid as in merfolk. |

## Example on styling

| Feature | Example | Status | Details |
|---|---|---|---|
| The styling example on Mermaid's page | `Campaign C: [0.7, 0.2] radius: 25, color: #00ff33, stroke-color: #10f0f0` … three `classDef`s | Supported | Every point with its own size, fill and outline, as Mermaid draws them. |

## Settings

Every key of the `quadrantChart:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `quadrantChart:` …) or a directive (`%%{init: {"quadrantChart": {…}}}%%`). merfolk reads none of them yet: each gives info `MF2008` ("merfolk does not use it"), and the chart is drawn with Mermaid's default, given in each row. A key Mermaid does not know gives info `MF2008` too ("Mermaid does not know it"). Why: not yet. [The quadrant chart design](../design/2026-11-22-journeys-and-quadrant-charts.md) (choice 9) lists them as `MF2008` notes, and no decision makes ignoring them deliberate.

| Feature | Example | Status | Details |
|---|---|---|---|
| `chartWidth` | `chartWidth: 400` | Ignored | Info `MF2008`. In Mermaid the chart's width; merfolk's is always 500, as authored. |
| `chartHeight` | `chartHeight: 400` | Ignored | Info `MF2008`. In Mermaid the chart's height; merfolk's is always 500, as authored. |
| `titlePadding` | `titlePadding: 20` | Ignored | Info `MF2008`. merfolk keeps 10 above and below the title. |
| `titleFontSize` | `titleFontSize: 30` | Ignored | Info `MF2008`. merfolk draws the title at 20, in the app's font. |
| `quadrantPadding` | `quadrantPadding: 10` | Ignored | Info `MF2008`. merfolk keeps 5 around the quadrants. |
| `quadrantTextTopPadding` | `quadrantTextTopPadding: 10` | Ignored | Info `MF2008`. merfolk keeps 5 above a quadrant label at the top of its quadrant. |
| `quadrantLabelFontSize` | `quadrantLabelFontSize: 20` | Ignored | Info `MF2008`. merfolk draws quadrant labels at 16. |
| `quadrantInternalBorderStrokeWidth` | `quadrantInternalBorderStrokeWidth: 2` | Ignored | Info `MF2008`. merfolk draws the lines between the quadrants 1 wide. |
| `quadrantExternalBorderStrokeWidth` | `quadrantExternalBorderStrokeWidth: 4` | Ignored | Info `MF2008`. merfolk draws the outer border 2 wide. |
| `xAxisLabelPadding` | `xAxisLabelPadding: 10` | Ignored | Info `MF2008`. merfolk keeps 5 above and below the x-axis labels. |
| `xAxisLabelFontSize` | `xAxisLabelFontSize: 20` | Ignored | Info `MF2008`. merfolk draws the x-axis labels at 16. |
| `xAxisPosition` | `xAxisPosition: bottom` | Ignored | Info `MF2008`. In Mermaid, `bottom` puts the x-axis labels below a chart with no points (with points they are below whatever it says); merfolk keeps Mermaid's default, `top`, so they are above a chart with no points. |
| `yAxisLabelPadding` | `yAxisLabelPadding: 10` | Ignored | Info `MF2008`. merfolk keeps 5 either side of the y-axis labels. |
| `yAxisLabelFontSize` | `yAxisLabelFontSize: 20` | Ignored | Info `MF2008`. merfolk draws the y-axis labels at 16. |
| `yAxisPosition` | `yAxisPosition: right` | Ignored | Info `MF2008`. In Mermaid, `right` puts the y-axis labels right of the chart; merfolk keeps them on the left. |
| `pointTextPadding` | `pointTextPadding: 10` | Ignored | Info `MF2008`. merfolk draws a point's label 5 below it. |
| `pointLabelFontSize` | `pointLabelFontSize: 16` | Ignored | Info `MF2008`. merfolk draws point labels at 12. |
| `pointRadius` | `pointRadius: 10` | Ignored | Info `MF2008`. merfolk draws points of radius 5, unless a point's own `radius` style says otherwise ([point styling](#point-styling)). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the chart to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid's quadrant renderer does not use it either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. In Mermaid it sets the theme for quadrant charts alone; merfolk draws one look, and light or dark comes from the system or the app ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: handDrawn` | Supported | Info `MF2008`. Mermaid's quadrant renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's quadrant renderer does not use it either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its quadrant chart page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `accTitle` and `accDescr` | `accTitle: Campaign map` | Supported | The screen reader's label and description for the chart ([common features](common.md#accessibility)). Beyond Mermaid, each point is its own screen-reader element ("Campaign A, x 0.3, y 0.6"), as are the axes and the four quadrants, read axes first, then each quadrant followed by its points. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A frontmatter title | `---` `title: Campaigns` `---` | Supported | Drawn as `title` is, when there is no `title` statement, as Mermaid draws it; a `title` statement wins. |
| `%%` comments | `%% a comment`, `A: [0.5, 0.5] %% note` | Supported | On their own line or after a statement, as in Mermaid. |
| `#` is not a comment | `Point #1: [0.5, 0.5]` | Supported | Part of the label, as in Mermaid. |
| `;` between statements | `x-axis Low --> High; A: [0.5, 0.5]` | Supported | Also right after the header: `quadrantChart; A: [0.5, 0.5]`. After `title`, `accTitle:` and `accDescr:` the rest of the line is the text, `;` and all, as in Mermaid. |
| Keywords in any case | `TITLE Reach`, `X-AXIS Low --> High`, `QUADRANT-1 Plan`, `CLASSDEF c radius: 5` | Supported | As in Mermaid's grammar. The header itself must be written `quadrantChart`: Mermaid rejects `QUADRANTCHART`, and so does merfolk (`MF1001`, with a hint). Style names must be lower case (`MF1601`). |
| Labels in quotes | `"Point: A (beta)": [0.5, 0.5]`, `x-axis "Low: 0%" --> "High: 100%"` | Supported | A quoted label may hold any character but `"`, drawn as written (but see the HTML rows below for `<`). For points, axes and quadrants. |
| Characters a plain label cannot hold | `A (beta): [0.5, 0.5]`, `a:b: [0.5, 0.5]`, `me@home: [0.5, 0.5]` | Supported | Mermaid rejects `(`, `)`, `[`, `]`, `{`, `}`, `<`, `>`, `@`, `^`, `\|`, `~` and `:` in an unquoted label, and a label starting with `-`, and so does merfolk (`MF1004` at the character, or `MF1003`). Quote the label. Letters in any script, digits, spaces, `!`, `#`, `$`, `%`, `&`, `'`, `*`, `+`, `,`, `-`, `.`, `/`, `=`, `?`, `\`, `_` and `` ` `` are fine; a `"` starts a quoted label (an unclosed one is `MF1005`). |
| Keywords inside a plain label | `my x-axis point: [0.5, 0.5]` | Supported | Rejected, as in Mermaid. `x-axis`, `y-axis`, `-->`, `quadrant-1` to `quadrant-4`, `title` and `classDef` are read as keywords even inside a label, so Mermaid rejects this, and so does merfolk (`MF1003`). Quote the label. |
| A point with no label | `: [0.5, 0.5]`, `"": [0.5, 0.5]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A point over two lines | `A :` then `[0.5, 0.5]` on the next line | Supported | Mermaid's point rule takes the line break after the `:`, and so does merfolk. Without a `:` on the first line (`A` then `: [0.5, 0.5]`), both reject it (`MF1003`). |
| A statement written again | `x-axis a --> b` then `x-axis c` | Supported | Each part keeps its last value: here the left label is `c` and the right one stays `b`, as in Mermaid. The same for `title`, the y-axis and each quadrant. |
| Markdown text | ``quadrant-1 "`**Plan**`"`` | Supported | Drawn as written, `**Plan**`, as Mermaid draws it: quadrant chart text is not Markdown. |
| `<br>` | `"A<br>B": [0.5, 0.5]` | Supported | Drawn as written, `A<br>B` on one line, as Mermaid's quadrant renderer draws it: quadrant chart text never breaks at `<br>`, unlike the types on [the common features page](common.md#labels-and-text). Unquoted (`A<br>B: [0.5, 0.5]`), Mermaid rejects it, and so does merfolk (`MF1004`). |
| `<br/>`, `<br />`, `<BR>` | `"A<br/>B": [0.5, 0.5]` | Drawn differently | None of them breaks the line, in either. Mermaid's label cleaner rewrites each of these to `<br>`, so Mermaid draws `A<br>B`; merfolk draws the label as written, `A<br/>B`. Why: deliberate, merfolk does not port Mermaid's cleaner, DOMPurify ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| HTML tags Mermaid's cleaner keeps | `"<b>A</b>": [0.5, 0.5]`, `title <b>Big</b> ideas` | Supported | Drawn as written, tags and all, as Mermaid's quadrant renderer draws it, when the label has no `&`, `<` or `>` outside its tags and every tag and attribute is one the cleaner keeps unchanged (the next row). |
| HTML Mermaid's cleaner changes | `"<script>x</script>Plan"`, `"<b onclick=x>C</b>"`, `"5 < 6 & <b>x</b>"`, `"a < b"` | Drawn differently | Mermaid passes every quadrant label (title, axis labels, quadrant labels, points) through its HTML cleaner, DOMPurify, and then draws the result as plain text. The cleaner removes `<script>` and `<style>` with what they hold (Mermaid draws `Plan`), removes attributes such as `onclick` (`<b>C</b>`), adds quotes to the attributes it keeps (`<img src=x>` becomes `<img src="x">`), and in a label holding a `<` writes the label's other `&`, `<` and `>` as `&amp;`, `&lt;` and `&gt;`, which Mermaid then draws literally: `5 &lt; 6 &amp; <b>x</b>`, `a &lt; b`. merfolk draws every label as written: `<script>x</script>Plan`, `<b onclick=x>C</b>`, `5 < 6 & <b>x</b>`, `a < b`. A label with no `<` is not changed by either (`a & b`, `a > b`). The parsed diagram (`QuadrantModel`) holds the source's text too. Why: deliberate, merfolk never interprets HTML, so nothing in a label can run, and does not port DOMPurify ([HTML in labels is drawn as text](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text), [DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| Entity codes | `Fish #amp; chips #9829;: [0.5, 0.5]` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#amp;` and `#9829;` where Mermaid shows & and ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Math | `"$$x^2$$": [0.5, 0.5]` | Supported | Drawn as the source text, as Mermaid's quadrant renderer draws it (no KaTeX). Unquoted, Mermaid rejects the `^`, and so does merfolk (`MF1004`). |
| `click` (links, callbacks and tooltips on points) | `click A href "https://example.com"` | Supported | Rejected, as in Mermaid. Quadrant charts have no `click` statement: Mermaid rejects it, and so does merfolk (`MF1003`), so a point cannot carry a link, a callback or a tooltip. The `click` row on [the common features page](common.md#links-callbacks-and-tooltips) is for the types that have one. |

## At a phone's width

Mermaid draws one 500-point chart and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws Mermaid's chart as written. The scene reports the step it took (`fitChart`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [quadrant design](../design/2026-11-22-journeys-and-quadrant-charts.md), choice 7).

| Feature | Example | Status | Details |
|---|---|---|---|
| The chart as wide as the view | any quadrant chart, in a view too narrow for 500 points at a readable size | Drawn differently | `fitChart`. The chart is drawn as wide as the view's width class, its text at the same sizes. The plot is square, or taller when the y-axis labels or a wrapped quadrant label need the room, so no label crosses another, its quadrant or the chart's edge. Points keep their places within the plot. |
| Labels wrap | a long title, quadrant label or axis label, in a narrow view | Drawn differently | With `fitChart`, the title, quadrant and axis labels wrap, never splitting a word, at the room the plot leaves them, and their bands grow to hold them. Point labels do not wrap. |
| A chart that cannot be fitted | a label with a word wider than its room, in a narrow view | Drawn differently | When the plot would be under 120 points a side, or a word does not fit its room, merfolk keeps Mermaid's 500-point chart as authored, for the view to pan. |

## Limits

Mermaid has no size limits on a quadrant chart. merfolk has this default, which an app can change (`Limits.maxNodes`, set for the views with `MermaidConfiguration.limits`). Past it, the chart fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit, the label-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 points | 2,001 point lines | Not supported | Error `MF3002` ("More than 2000 points"). |
