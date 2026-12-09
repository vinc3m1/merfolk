# Radar charts: what merfolk supports

Every feature of Mermaid's radar charts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:58-08:00
- **Revised**: 2026-12-09T03:25-08:00 (review fixes: theme colours that are not colours, HTML in the title, settings out of range, `min` above or equal to `max`, curves with the same name, an unclosed quote, why a header alone fails, and what the drawing check is)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:06-08:00 (radar and architecture: merfolk draws them today, and whether it keeps them while Mermaid calls them beta is not decided yet, said plainly)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 108 sources, 99 accepted and 9 rejected)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)

| | |
|---|---|
| What it is | Values for a few named measures, one curve per thing compared, drawn on axes that spread out from a centre like the spokes of a wheel. Also called a spider chart or star chart. |
| Starts with | `radar-beta` |
| Mermaid 12.2.0 calls it | beta: Mermaid takes only `radar-beta`, and a source starting `radar` is not a diagram to it. merfolk builds only the types Mermaid calls stable, but drew radar charts before that rule was made. It draws them today; whether it keeps drawing them while Mermaid calls them beta is not decided yet. The decision record proposes keeping them, since dropping them would break apps that draw them ([the decision on Mermaid's beta diagram types](../decisions/0013-mermaid-beta-diagram-types.md), point 4). merfolk follows Mermaid's beta syntax as it is in 12.2.0. |
| Reads the same as Mermaid | [108 of 108](../../conformance/fixtures/mermaid-radar/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (99 accepted, 9 rejected), and on the 99 it reads the same diagram: the same axes (names and labels), curves (names, labels and values, in the axes' order), options (`showLegend`, `ticks`, `max`, `min`, `graticule`), title and accessibility text as Mermaid's database holds (Mermaid cleans the title and the accessibility texts with DOMPurify, which merfolk does not port, so these are compared as DOMPurify would write merfolk's; no harvested source has HTML in them). No settings are compared: Mermaid's radar database holds none, so a source's `radar:` settings and theme variables are not part of the check. This checks reading only. Drawing is checked against merfolk's own golden images (`basic`, `many-curves`, `polygon`), which are merfolk's approved pictures, not Mermaid's. Against Mermaid, drawing was compared once, by eye: the demo app's one radar sample beside Mermaid 12.2.0's render of it in Mermaid's `redux-color` and `redux-dark-color` themes, on 2026-11-22 ([the radar design](../design/2026-11-22-xy-and-radar-charts.md#checked-by); the screenshots are not kept). See [the index](README.md#what-reads-the-same-as-mermaid-means). |
| Layout | Positions follow Mermaid's own radar renderer, ported number for number (rings, axes, labels, curves, legend, title), so they match Mermaid's given the same text sizes; text is in the app's font. The colours are merfolk's one look, not the older theme Mermaid draws radar charts in, and the title is 14 points, not 16. Dark, the axes are drawn light so they can be seen. Curves past the twelfth go round the twelve colours again. Labels, the legend and rings that would fall outside Mermaid's picture widen merfolk's. In a narrow view the chart is fitted to the width with its legend below ([below](#at-a-phones-width)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme), dark mode, and curves past the twelfth; a chart with only its header (an empty placeholder); a colour that is not a colour; a font size written with `px`, and a number outside merfolk's range; `\n` in a quoted label, and HTML, `<`, `>`, `&` and entity codes (drawn as written); and the chart fitted to the width, its legend below it, and labels, legend and rings kept inside the picture. |
| Data only | None. |
| Ignored | Another theme or look, and `useMaxWidth` and `theme` in the `radar:` section. |
| Not supported | Settings from the web page (`mermaid.initialize`); a curve colour or `primaryColor` that is not a colour, with no theme named (strict mode rejects it, Mermaid does not); more than 2,000 axes or curves (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/radar.html) · [merfolk's XY and radar chart design](../design/2026-11-22-xy-and-radar-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#radar-charts) |

The tables follow the headings of Mermaid 12.2.0's radar page, then list [every radar setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the chart without the broken statement.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's default appearance for radar charts (the older `default` theme, `classic` look) | `radar-beta` | Drawn differently | Mermaid 12.2.0 draws radar charts in its `default` theme. merfolk draws them in its one look, neo-lite: the curves take the `redux-color` palette (`cScale0` to `cScale11`) and the title is 14 points, `redux-color`'s size, where Mermaid's `default` theme gives other curve colours and a 16-point title. The rings (`#DEDEDE` at 0.3), the axes (`#333333`, 2 wide), the curve fill (0.5) and the 12-point axis labels and legend are Mermaid's. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Another theme or look | `config:` `theme: forest`, `look: handDrawn` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([why](../differences-from-mermaid.md#one-look)). |
| Dark | the system or the app in dark mode | Drawn differently | Where the source sets no `radar.axisColor`, merfolk draws the axes in the dark theme's line colour (`#CCCCCC`). Mermaid's dark counterpart of the look merfolk draws, `redux-dark-color`, keeps the axes `#333333`, the colour of its own background, so they cannot be seen (its older `dark` theme draws them light). Why: deliberate, Mermaid's result is unreadable ([the radar design](../design/2026-11-22-xy-and-radar-charts.md#where-merfolk-draws-differently-from-mermaid)). |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `radar-beta` | Supported | |
| The header without `-beta` | `radar` | Supported | Mermaid rejects it (no diagram type), and so does merfolk: error `MF1001`, with the hint to write `radar-beta`. Nothing is drawn. |
| The header in another case | `RADAR-BETA`, `Radar-beta` | Supported | Mermaid rejects it, and so does merfolk (`MF1001`, with the same hint). |
| A chart with only a title, or only options | `radar-beta` then `title Skills`, or `ticks 3` | Supported | Mermaid draws the rings and the title, and so does merfolk. |
| A chart with only its header | `radar-beta` | Drawn differently | Mermaid accepts it and draws empty rings. merfolk's views show their empty placeholder, and `Merfolk.validate` (and `merfolk check`) fails it with `MF5002`, since the phone shows nothing. merfolk's strict parse itself accepts it, as Mermaid does. Why: deliberate, so an app can tell that the source has nothing to draw ([the validation design](../design/2026-11-29-validation.md#what-validate-runs); [common features](common.md#reading-a-source)). |

## Examples

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's first example: a frontmatter title, six axes in two `axis` lines, `max` and `min` | `---` `title: "Grades"` `---` `radar-beta` `axis m["Math"], …` | Supported | The frontmatter title is drawn at the top, as Mermaid draws it, when there is no `title` statement. |
| The page's second example: a `title` statement, four curves, polygon rings | `title Restaurant Comparison` … `graticule polygon` `max 5` | Supported | |

## Title

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title Title of the Radar Diagram` | Supported | Centred above the chart, at the top of Mermaid's canvas. |
| `title` with no text | `title` | Supported | No title is drawn, as in Mermaid. |

## Axis

Axes are drawn clockwise from twelve o'clock in the order written, each label anchored away from the centre, as Mermaid places them.

| Feature | Example | Status | Details |
|---|---|---|---|
| An axis with a name only | `axis A, B, C` | Supported | The name is drawn as the label. |
| An axis with a label | `axis id1["Label1"]` | Supported | |
| A label in single quotes | `axis m['Math']` | Supported | |
| Several axes on a line, and several `axis` lines | `axis id2["Label2"], id3["Label3"]` | Supported | |
| Names with digits, `_` and `-` | `axis my-axis, _x, x_, a1` | Supported | Letters, digits and `_`, with `-` inside the name, as Mermaid's grammar takes them. |
| A name ending in `-`, or with letters outside A to Z | `axis a-`, `axis é` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). A label in quotes can hold any text: `axis e["Été"]`. |
| A name starting with a digit | `axis 1a` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): the digit is read as a number. |
| A keyword as a name, or a name starting with `true`, `false`, `circle` or `polygon` | `axis max`, `axis title`, `axis true1`, `axis circles` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected an axis name"). Names that only start with another keyword are fine: `axis maximum, curves`. |
| A label without a name, or without quotes | `axis "Label"`, `axis a[Label]` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A label whose quote is not closed | `axis a["Lab` | Supported | Mermaid rejects it, and so does merfolk: error `MF1005`, "A quoted text is not closed". The views skip that statement and draw the rest. A curve's label is the same. |
| Two axes with the same name | `axis a, a` | Supported | Two axes are drawn, as in Mermaid. |

## Curve

| Feature | Example | Status | Details |
|---|---|---|---|
| Values in the axes' order | `curve c1{1, 2, 3}` | Supported | Each value is placed along its axis at `radius × (value − min) / (max − min)`. |
| A curve with a label | `curve id1["Label1"]{1, 2, 3}` | Supported | The label is the curve's name in the legend. |
| Several curves on a line | `curve id2["Label2"]{4, 5, 6}, id3{7, 8, 9}` | Supported | |
| Values by axis name | `curve id4{ axis3: 30, axis1: 20, axis2: 10 }` | Supported | Put in the axes' order, as Mermaid puts them. |
| An axis with no value, in a curve written by axis names | `axis a, b` then `curve x{a: 1}` | Supported | Mermaid rejects it ("Missing entry for axis b"), and so does merfolk (`MF1661`). The views leave the curve out. |
| Values by axis name when there are no axes | `curve x{a: 1}` and no `axis` | Supported | Mermaid rejects it, and so does merfolk (`MF1662`). The views leave the curve out. |
| A name that is not an axis | `curve x{a: 1, b: 2, z: 3}` | Supported | The value for `z` is left out, as in Mermaid. |
| The same axis named twice | `curve x{a: 1, a: 5, b: 2}` | Supported | The first value is used, as in Mermaid. |
| Numbers and axis names mixed | `curve x{1, b: 2}` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Fewer or more values than axes | `curve x{1, 2}` with three axes | Supported | The curve is not drawn and its legend row is, as in Mermaid. A curve with values when there are no axes is the same. |
| Decimal values | `curve x{1.5, 2.25}` | Supported | |
| Negative numbers, and numbers written `.5`, `1.`, `01` or `1e3` | `curve x{-1, 2}` | Supported | Mermaid rejects it, and so does merfolk (`MF1004` for `-`, `.5` and `1.`; `MF1003` for `01` and `1e3`). Values cannot be below 0 in Mermaid's syntax. |
| An empty curve, a comma before `}`, or no values at all | `curve x{}`, `curve x{1, 2,}`, `curve x` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Values above `max` or below `min` | `curve x{120}` with `max 100` | Supported | Drawn at the full radius or at the centre, as Mermaid clips them. |
| Two curves with the same name | `curve x{1, 2}` then `curve x{2, 1}` | Supported | Both are drawn, each with its own colour and legend row, as Mermaid keeps both. |

## Options

| Feature | Example | Status | Details |
|---|---|---|---|
| `showLegend` | `showLegend false` | Supported | The legend (a coloured box and the curve's label, one row per curve) is drawn by default, at the top right of the chart, as Mermaid places it. |
| `max` | `max 100` | Supported | Without it, the largest value of any curve, as in Mermaid. |
| `min` | `min 0` | Supported | 0 without it. |
| `min` above `max` | `min 5` then `max 2` | Supported | Every value is drawn at the full radius, as in Mermaid: its clipping raises a value to `min`, then lowers it to `max`, and `max` is the far end. |
| `max` equal to `min` | `min 2` then `max 2`; or no `max` and every value 0 | Supported | No curve is drawn, but each keeps its legend row, as in Mermaid, where every point of a curve comes out as `NaN` and the browser draws no path. The rings and axes are drawn. |
| `graticule circle` | `graticule circle` | Supported | The default: circular rings, and each curve a closed rounded curve through its values (Mermaid's Catmull-Rom curve, bent by [`curveTension`](#settings)). |
| `graticule polygon` | `graticule polygon` | Supported | Rings as polygons through the axes, and each curve a polygon. |
| `ticks` | `ticks 5` | Supported | The number of rings, 5 by default. |
| More than 32 ticks | `ticks 40` | Supported | 32 rings are drawn, as Mermaid limits them. Mermaid logs a warning in the browser's console; merfolk gives no note. |
| A fraction of a tick | `ticks 2.5` | Supported | Three rings, the last past the end of the axes, as in Mermaid. merfolk widens its picture to hold that ring ([below](#at-a-phones-width)). |
| No ticks | `ticks 0` | Supported | No rings. |
| Several options on a line | `max 10, min 1, graticule polygon` | Supported | |
| An option given twice | `max 5` then `max 10` | Supported | The last one is used, as in Mermaid. |
| A value the option does not take | `graticule square`, `showLegend yes`, `showLegend True` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected circle or polygon", "Expected true or false"). |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| The `radar:` settings in a diagram | `config:` `radar:` `width: 400` | Supported | Each key is a row of [the settings](#settings) below. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ radar: { width: 400 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Theme Variables

### Global Theme Variables

| Feature | Example | Status | Details |
|---|---|---|---|
| The title's size | `themeVariables:` `fontSize: 20px` | Supported | The title is drawn at that size; the axis labels and the legend keep their own sizes, as in Mermaid. merfolk reads `20` and `20px` alike; Mermaid needs the `px`. |
| The title's colour | `themeVariables:` `titleColor: '#ff0000'` | Supported | Read with no note. Mermaid's radar stylesheet sets it as a CSS `color`, which does not colour SVG text, so it changes nothing in Mermaid, and nothing in merfolk. The title, like every radar text, is drawn in `textColor` ([below](#not-in-mermaids-docs)). |
| Curve colours | `themeVariables:` `cScale0: '#FF0000'` | Supported | Curve 1 takes `cScale0`, curve 2 `cScale1`, up to curve 12 and `cScale11`: its outline, its fill at `radar.curveOpacity`, and its legend box. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| A curve colour, or `primaryColor`, that is not a colour, with no theme named | `themeVariables:` `cScale0: notacolor` | Not supported | Mermaid 12.2.0 draws radar charts in its `default` theme and computes no colour from the source's values, so it accepts the source. For `cScale0` it writes the value into its stylesheet, where the browser drops it, so that curve is filled black at the curve opacity with no outline; `primaryColor` changes nothing in a radar chart. merfolk gives error `MF4001`: the views draw the chart with the default colour, but strict mode (`Merfolk.validate`, `merfolk check`) rejects the source, and `merfolk check` says Mermaid rejects it. Why: not yet; merfolk checks every type's theme colours as Mermaid checks them in a flowchart, where Mermaid does reject the source ([common features](common.md#settings)). |
| The same, in a source that names a theme | `theme: default` and `cScale0: notacolor` | Supported | Rejected, as in Mermaid. Mermaid then computes its theme from the source's colours and rejects the source ("Unsupported color format"), and so does merfolk: error `MF4001`; the views draw the chart with the default colour. |
| Another colour that is not a colour | `textColor: notacolor`, `radar:` `axisColor: notacolor` | Drawn differently | Warning `MF4001`, and merfolk keeps its default colour. Mermaid accepts the source and writes the value into its stylesheet, where the browser drops it, so that part is drawn with SVG's defaults: text black, rings filled black, axis lines not drawn. Why: deliberate, a default colour keeps the chart readable; no decision records it. |
| Curves past the twelfth | 13 or more `curve` statements | Drawn differently | merfolk takes the twelve colours round again (curve 13 is `cScale0`). Mermaid styles only twelve, so it fills the rest black. Why: deliberate, Mermaid's result hides the curves under it ([the radar design](../design/2026-11-22-xy-and-radar-charts.md#where-merfolk-draws-differently-from-mermaid)). |
| Colours past `cScale11` | `themeVariables:` `cScale12: '#0000FF'` | Supported | Info `MF2008` ("Mermaid does not know it"). Mermaid's radar stylesheet does not read it either. |

### Radar Style Options

Set under `themeVariables:` `radar:`. Mermaid's page lists defaults that are not the ones Mermaid 12.2.0 draws with; the rows give the ones it does, which merfolk uses too.

| Feature | Example | Status | Details |
|---|---|---|---|
| `axisColor` | `radar:` `axisColor: '#FF0000'` | Supported | The axis lines. `#333333` by default (Mermaid's page says black). Mermaid's stylesheet also sets it as the labels' CSS `color`, which does not colour SVG text, so the labels stay `textColor` in both. A value that is not a colour: [above](#global-theme-variables). |
| `axisStrokeWidth` | `radar:` `axisStrokeWidth: 3` | Supported | 2 by default (Mermaid's page says 1). |
| `axisLabelFontSize` | `radar:` `axisLabelFontSize: 14` | Supported | 12 by default. |
| `curveOpacity` | `radar:` `curveOpacity: 0` | Supported | The curves' fill and the legend boxes. 0.5 by default (Mermaid's page says 0.7). 0 draws outlines only. |
| `curveStrokeWidth` | `radar:` `curveStrokeWidth: 4` | Supported | 2 by default. |
| `graticuleColor` | `radar:` `graticuleColor: '#00ff00'` | Supported | The rings' outline and fill. `#DEDEDE` by default (Mermaid's page says black). |
| `graticuleOpacity` | `radar:` `graticuleOpacity: 0.1` | Supported | The rings' fill. 0.3 by default (Mermaid's page says 0.5). |
| `graticuleStrokeWidth` | `radar:` `graticuleStrokeWidth: 2` | Supported | 1 by default. |
| `legendBoxSize` | `radar:` `legendBoxSize: 20` | Supported | Read with no note. Mermaid 12.2.0's radar renderer draws its legend boxes 12 wide whatever it says, so it changes nothing in either. |
| `legendFontSize` | `radar:` `legendFontSize: 16` | Supported | 12 by default (Mermaid's page says 14). |
| A font size written with `px` | `radar:` `axisLabelFontSize: 14px`, `legendFontSize: 16px` | Drawn differently | merfolk draws the text at 14 (or 16). Mermaid adds its own `px`, writes `14pxpx`, which the browser drops, and draws the text at the diagram's font size (16) instead. Mermaid's page shows the defaults this way (`12px`), so a source copied from it can hit this. Why: not decided yet; merfolk reads the number as written, and no decision records it. |

## Example on config and theme

| Feature | Example | Status | Details |
|---|---|---|---|
| The page's example: short axes, gentle curves, three curve colours, no fill | `radar:` `axisScaleFactor: 0.25`, `curveTension: 0.1`; `theme: base`; `cScale0` to `cScale2`; `radar:` `curveOpacity: 0` | Supported | Each setting as its row says. `theme: base` is ignored with info `MF2008`; the curves take the three colours given, as in Mermaid. |

## Settings

Every key of the `radar:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `radar:` …) or a directive (`%%{init: {"radar": {…}}}%%`). merfolk takes each number in a range, given in its row: the lower ends are the minimums of Mermaid's settings schema, the upper ends merfolk's own. Mermaid 12.2.0 does not enforce its schema when it draws, so a number outside the range is [drawn differently](#a-number-outside-merfolks-range). A value of the wrong kind (text where a number goes) is ignored with info `MF2008`.

| Feature | Example | Status | Details |
|---|---|---|---|
| `width` | `width: 400` | Supported | The chart's width, 600 by default; the radius is half the smaller of `width` and `height`. 1 to 10,000. |
| `height` | `height: 400` | Supported | As `width`. |
| `marginTop`, `marginRight`, `marginBottom`, `marginLeft` | `marginTop: 30` | Supported | 50 each by default. 0 to 1,000. The title stands at the top of the top margin, and the legend three quarters of the way from the centre to the top-right corner, as in Mermaid. |
| `axisScaleFactor` | `axisScaleFactor: 0.25` | Supported | How far the axes reach, as a share of the radius; 1 by default. 0 to 10. |
| `axisLabelFactor` | `axisLabelFactor: 1.2` | Supported | Where the labels stand, as a share of the radius (plus 4 points); 1.05 by default. 0 to 10. |
| `curveTension` | `curveTension: 0.1` | Supported | How round the curves are with circle rings; 0.17 by default. 0 to 1 (Mermaid's schema gives the same range). |
| <a id="a-number-outside-merfolks-range"></a>A number outside merfolk's range | `curveTension: 2`, `width: 0`, `marginTop: 2000` | Drawn differently | merfolk uses the nearer end of the range, with warning `MF2008` (`width: 0` is drawn as 1, `curveTension: 2` as 1). Mermaid draws the number as given: a tension of 2 bends the curves twice as far, and `width: 0` draws the chart with no radius. Why: deliberate, so no setting can make a size the layout cannot take ([common features](common.md#settings)). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Supported | Info `MF2008`. Mermaid's radar renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's radar renderer has one layout too, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its radar page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| The header with a colon | `radar-beta:`, `radar-beta :` | Supported | |
| A statement on the header's line | `radar-beta axis a, b`, `radar-beta: title Hi` | Supported | |
| Statements without line breaks | `axis a, b curve x{1, 2} max 5` | Supported | Read as three statements, as in Mermaid. |
| `;` between statements | `axis a; axis b` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`): radar charts have no `;`. |
| Values by axis name without the colon | `curve c1{ A 1, B 2 }` | Supported | |
| Values over several lines | `curve c{` / `1,` / `2, 3` / `}` | Supported | While a diagram streams in, merfolk waits for the closing `}`. |
| Axes written after the curves that name them | `curve x{b: 2, a: 1}` then `axis a, b` | Supported | Mermaid reads every axis before any curve, and so does merfolk. |
| Spaces around a label | `axis a [ "Label" ]` | Supported | |
| Backslash escapes in a quoted label | `axis a["Say \"hi\""]` | Supported | `\"`, `\'`, `\t` and the like are read as Mermaid's parser reads them. |
| `\n` in a quoted label | `axis b["one\ntwo"]` | Drawn differently | Read as a line break, as Mermaid reads it. merfolk draws two lines; Mermaid's SVG text shows a space and keeps one line. Why: not decided yet; no decision records it. |
| `accTitle` and `accDescr` | `accTitle: Skills` | Supported | The screen reader's label and description for the chart ([common features](common.md#accessibility)). Each axis and each curve is its own screen-reader element ("Alice: Math 85, Science 90, …"). |
| A description over several lines | `accDescr {` … `}` | Supported | The description runs to the first `}` after it, as in Mermaid, even one that closes a curve's values. An `accDescr {` with no `}` anywhere after it is rejected by Mermaid, and by merfolk (`MF1003`). |
| `%%` comments, also at the end of a line | `axis a %% the first axis` | Supported | |
| `#` comments | `# a comment` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`): only `%%` starts a comment here. |
| Keywords in another case | `AXIS a`, `Title X` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`): radar keywords are lower case only. |
| `title:` with a colon | `title: Skills` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Write `title Skills`. |
| A frontmatter title | `---` `title: Skills` `---` | Supported | Drawn at the top when there is no `title` statement, as in Mermaid; a `title` statement wins. |
| Text colour | `themeVariables:` `textColor: '#ff0000'` | Supported | The title, the axis labels and the legend, as in Mermaid. |
| HTML in axis and curve labels | `axis a["<b>Math</b>"]`, `curve c["A<br>B"]{1, 2}` | Supported | Drawn as written, tags and all, as Mermaid's radar renderer draws it: neither cleans these labels, and `<br>` does not break a line in either. |
| HTML, `<`, `>` or `&` in the title or the accessibility texts | `title 5 > 3 & <b>bold</b>`, `title a<b`, `accTitle: <script>x</script>Skills` | Drawn differently | Mermaid cleans `title`, `accTitle` and `accDescr` with DOMPurify before it stores them, and draws the title it keeps as text: `a<b` becomes `a`, `<script>x</script>` is removed, `<img src=x onerror=…>` loses its `onerror`, and `5 > 3 & <b>bold</b>` is drawn as `5 &gt; 3 &amp; <b>bold</b>`. merfolk keeps these texts as written and draws the title so (`5 > 3 & <b>bold</b>`), and gives the screen reader the accessibility texts as written. Nothing runs either way: merfolk never reads HTML. Why: deliberate, merfolk does not port DOMPurify ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| Markdown | ``axis a["`**Math**`"]`` | Supported | Drawn as written, as in Mermaid: radar text is not Markdown. |
| Math | `title $$x^2$$` | Supported | Drawn as written, as in Mermaid, which draws math only in flowcharts and sequence diagrams. |
| Entity codes | `axis a["Fish #amp; chips"]` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#amp;` where Mermaid shows `&`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the chart as written. The scene reports the steps it took (`fitChart`, `legendBelow`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| The chart fitted to the width | the page's first example, in a view 360 points wide | Drawn differently | `fitChart`, taken when Mermaid's canvas (700 points with the default settings) would be too small to read at the view's width. The chart is as wide as the view's width class, and the radius as large as the side labels, at their sizes, leave room for; the title stands above the rings. When that radius would be under 60 points (very long side labels), the step is not taken, and the chart is drawn as Mermaid lays it out, for the view to scale. |
| The legend below the chart | the same, with curves | Drawn differently | `legendBelow`, taken with `fitChart` when there is a legend: its rows stand under the chart at the left, not at the top right. |
| Labels, legend and rings outside Mermaid's canvas | `axis b["A very long label on the right side"]`, `ticks 2.5` | Drawn differently | With any width, merfolk widens its picture to hold what Mermaid draws past its 700-point canvas, where Mermaid's picture cuts it off. |

## Limits

Mermaid has no size limits on a radar chart. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the chart fails: the views draw nothing, and `merfolk check` says it fails and that "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it", though Mermaid 12.2.0 accepts the source. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 axes | 2,001 names after `axis` | Not supported | Error `MF3002`. |
| More than 2,000 curves | 2,001 `curve` lines | Not supported | Error `MF3002`. |
