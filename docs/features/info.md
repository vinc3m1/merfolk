# Info diagrams: what merfolk supports

Every feature of Mermaid's info diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:40-08:00
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:36-08:00 (review against Mermaid 12.2.0's grammar and renderer: `theme`, `look`, `fontFamily` and `fontSize` each in a row of its own, `look` and `fontSize` Supported, since Mermaid's info renderer does nothing with them either)

| | |
|---|---|
| What it is | A picture of the Mermaid version that drew it: `info` alone draws `v12.2.0`. Used to check which Mermaid a page has. |
| Starts with | `info` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [7 of 7](../../conformance/fixtures/mermaid-info/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does, and on those both accept it reads the same diagram: the version, and the `title`, `accTitle` and `accDescr` Mermaid's parser reads (and its database then drops). For this type the corpus also compares the one text Mermaid draws (its words, place and size) with merfolk's. Mermaid has no info settings, so none are compared. This checks reading, and the one text's numbers; the colours and the canvas are checked against merfolk's own golden images (`conformance/render/info/`), not against Mermaid's pictures (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | The text is in the app's font and merfolk's colours, not Mermaid's older default theme's; the canvas is 100 tall where a browser shows Mermaid's 150; on a phone with a large minimum text size merfolk keeps only the half of the canvas that holds the text. |
| Drawn differently | The canvas's height, the colours and the font; and, with a large minimum text size, only the half of the canvas that holds the text. |
| Data only | None. |
| Ignored | `theme` and `fontFamily`. |
| Not supported | None. |
| More | Mermaid has no documentation page for info diagrams · [merfolk's info design](../design/2026-12-09-info.md) · [Differences from Mermaid](../differences-from-mermaid.md#info-diagrams) · [diagnostic codes](../../conformance/diagnostics.md#info-diagrams) |

Mermaid 12.2.0 has no documentation page for info diagrams, so this page follows its grammar (`info.langium`) instead: [the syntax](#syntax), then [the settings](#settings), [the look](#look), what happens [at a phone's width](#at-a-phones-width) and [the limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently, skip the statement with the problem and always draw the version.

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `info` | Supported | Draws `v12.2.0` in 32-point text, centred on x 100 with its baseline at y 40, on a 400-wide canvas, as Mermaid's renderer draws it. The version is the Mermaid version merfolk follows, not merfolk's own version: with Mermaid 12.2.0 the two pictures say the same thing. A screen reader reads it as "Version 12.2.0". |
| The canvas's height | `info` | Drawn differently | merfolk's canvas is 400 by 100, the size Mermaid's renderer asks for. Mermaid's SVG has no height, so a browser shows it 150 tall, with 50 empty points below the text. Why: deliberate, so the picture is not taller than its text ([info design](../design/2026-12-09-info.md), choice 3; [the pictures](../differences-from-mermaid.md#info-diagrams)). |
| `showInfo` | `info showInfo`, or `showInfo` on its own line after `info` | Supported | Read, and changes nothing, as in Mermaid. |
| `showInfo` after a title, or twice | `info` then `title Hi` then `showInfo` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'showInfo' only belongs once, right after 'info' and before any title or accessibility statement"). |
| A title | `title Hello`, or `info title Hello` on the header's line | Supported | Read and not drawn, as in Mermaid. merfolk gives it to screen readers as the diagram's title when there is no `accTitle`; Mermaid drops it. With several, the last is kept; `title` with no text leaves none. |
| `accTitle` and `accDescr` | `accTitle: The version` | Supported | Not drawn, as in Mermaid. merfolk gives them to screen readers as the diagram's title and description ([common features](common.md#accessibility)); Mermaid reads and drops them. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A description block left open | `accDescr {` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| A statement after a description block on its line | `accDescr { x } title y` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a line break after the accessibility description"). |
| A second header | `info` again on a later line | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'info' only belongs at the start"). |
| Any other word or text | `info` then `foo`, or `"quoted"` | Supported | Mermaid's info grammar has no names, numbers or quoted text, so it rejects these, and so does merfolk (`MF1004`, "Unrecognized text 'foo'"). |
| The header run into other text | `infox`, `info;` | Supported | Mermaid takes the source as an info diagram (its detector looks only at the start) and then rejects it, and so does merfolk (`MF1004`). |
| Keywords in another case | `INFO`, `showinfo` | Supported | Mermaid rejects them, and so does merfolk: `INFO` is no diagram type (`MF1001`, with a hint), `showinfo` is text no rule reads (`MF1004`). |
| `%%` comments | `info %% the version` | Supported | On their own line or after a statement. |
| A title in the frontmatter | `---` `title: Versions` `---` | Supported | Not drawn, as in Mermaid. merfolk uses it as the diagram's accessibility title when there is neither an `accTitle` nor a `title` statement. |

## Settings

Mermaid 12.2.0's configuration has no `info:` section, and its info renderer reads no settings.

| Feature | Example | Status | Details |
|---|---|---|---|
| Any key under `info:` | `config:` `info:` `foo: 1` | Supported | Info `MF2008` ("The config key 'info' is ignored: Mermaid does not know it"). Mermaid's own configuration check drops the section too. |
| The text colour | `themeVariables:` `textColor: '#ff0000'` | Supported | Colours the version text, as in Mermaid, in light and dark mode. An app can drop a source's colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `theme` | `%%{init: {"theme": "dark"}}%%` | Ignored | Info `MF2008`, as for every type ([common features](common.md#settings)). In Mermaid it recolours the text, which takes its theme's `textColor`. merfolk draws one look; light or dark comes from the system or the app. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `%%{init: {"look": "handDrawn"}}%%` | Supported | Info `MF2008`, as for every type. Mermaid's info renderer draws the same text in every look, so it changes nothing there either. |
| `fontFamily` | `%%{init: {"fontFamily": "serif"}}%%` | Ignored | Info `MF2008` ("the host sets the font"). In Mermaid it sets the text's font. Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| `fontSize` | `%%{init: {"fontSize": 20}}%%` | Supported | Info `MF2008` ("the host sets the font"). Mermaid's renderer writes 32 into the text itself, so `fontSize` does not change it in Mermaid either; merfolk draws it at 32 too. |

## Look

| Feature | Example | Status | Details |
|---|---|---|---|
| The colours | any info diagram | Drawn differently | Mermaid 12.2.0 draws info diagrams in its older `default` theme, its text dark grey (`#333`). merfolk draws its one look, neo-lite, in the `redux-color` theme's text colour (`#28253D` in light mode, `#CCCCCC` in dark mode). Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| The font | any info diagram | Drawn differently | The app's font, as in every type ([fonts](../differences-from-mermaid.md#fonts)); Mermaid's default theme names Trebuchet MS. |

## At a phone's width

| Feature | Example | Status | Details |
|---|---|---|---|
| A phone of usual text size | `info` in a 360-point row | Supported | The 400 by 100 picture scaled to the width, as Mermaid's page scales it: 90 points tall in a 360-point row. |
| A large minimum text size | `info`, with the app's minimum text size at 16 in a 160-point view | Drawn differently | When the scaled text would fall below the minimum, merfolk's adaptive layout keeps only the left half of the canvas, 200 points, which holds the whole text where Mermaid draws it, so the text can be drawn larger (`fitChart` in the scene's report). `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`) keeps the whole canvas. Why: deliberate ([info design](../design/2026-12-09-info.md), "Phone width"; [at a phone's width](../differences-from-mermaid.md#at-a-phones-width)). |

## Limits

An info diagram has nothing to count, so only the source-length limit on [the common features page](common.md#limits) applies.

| Feature | Example | Status | Details |
|---|---|---|---|
| Source length | more than 50,000 characters | Supported | Error `MF3001`, as on [the common features page](common.md#limits). |
