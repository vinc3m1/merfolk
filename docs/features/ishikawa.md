# Ishikawa diagrams: what merfolk supports

Every feature of Mermaid's Ishikawa (fishbone) diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:42-08:00
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:35-08:00 (past a limit, `merfolk check` now says merfolk cannot say whether Mermaid accepts the source, no longer that Mermaid rejects it)
- **Revised**: 2026-12-09T04:36-08:00 (review against Mermaid 12.2.0's grammar, configuration and renderer: `theme`, `look` and `layout` in the `ishikawa:` section each in a row of its own, `look` (but hand-drawn) and `layout` Supported, since Mermaid's Ishikawa renderer does nothing with them; the hand-drawn look in the section too; the effect's wrapping follows Mermaid's font size)

| | |
|---|---|
| What it is | The causes of a problem, drawn as a fish skeleton: the problem (the effect) in the head at the right, the causes on bones off the spine, their own causes on smaller bones off theirs. Also called a fishbone, herringbone or cause-and-effect diagram. |
| Starts with | `ishikawa`, or `ishikawa-beta` |
| Mermaid 12.2.0 calls it | stable, though Mermaid's page warns that its syntax may change: "This is a new diagram type in Mermaid. Its syntax may evolve in future versions." Mermaid takes the plain `ishikawa`, so by merfolk's test it is not beta, but a later Mermaid release may change the syntax, as it may a beta type's ([the decision on Mermaid's beta types](../decisions/0013-mermaid-beta-diagram-types.md)). |
| Reads the same as Mermaid | [16 of 16](../../conformance/fixtures/mermaid-ishikawa/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (all 16 are accepted), and reads the same diagram: the same effect and causes in the same order, each with the same text and the same parent, as Mermaid's database holds. No settings are compared: Mermaid's database holds none. This checks reading only. Drawing is checked against merfolk's own golden images (`conformance/render/ishikawa/`), not against Mermaid's pictures; Ishikawa diagrams were not part of the side-by-side visual audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | The geometry is Mermaid's: the same head, bone angles and lengths, pairs of causes, spacing and arrowheads, with merfolk's measured text. The differences: the colours and text sizes are merfolk's one look, not Mermaid's older default theme; text is in the app's font; a short cause's box that Mermaid draws over the head is moved clear of it; entity codes such as `#9829;` are drawn as written; a diagram with no effect shows the empty placeholder; in a narrow view the fishbone becomes an outline running down ([below](#at-a-phones-width)). |
| Drawn differently | The colours and text sizes, and the font; a short cause's box over the head (moved off it); the picture's edges; a header and a line break, nothing else (an empty placeholder); entity codes (drawn as written); and the outline running down at a phone's width. |
| Data only | None. |
| Ignored | `useMaxWidth` and `theme` in the `ishikawa:` section, and the global `fontSize`. |
| Not supported | The hand-drawn look; settings from the web page (`mermaid.initialize`); more than 2,000 nodes or 500 causes (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/ishikawa.html) · [merfolk's Ishikawa design](../design/2026-12-09-ishikawa.md) · [Differences from Mermaid](../differences-from-mermaid.md#ishikawa-a-short-causes-box-is-moved-off-the-head) · [diagnostic codes](../../conformance/diagnostics.md#ishikawa-diagrams) |

The tables follow the one heading of Mermaid 12.2.0's Ishikawa page, Syntax, then list [every Ishikawa setting](#settings), [the look](#look), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently, skip the line with the problem and draw the rest of the diagram.

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The effect | `ishikawa-beta` then `    Blurry Photo` | Supported | The first line after the header is the effect, whatever its indentation, drawn in the head at the right: a box with a flat left side and a rounded right side, its text in bold, wrapped at 11 characters as Mermaid wraps it at its default font size (Mermaid wraps at fewer characters when the source sets a larger `fontSize`, which merfolk ignores: [settings](#settings)). |
| Causes | `    Process` | Supported | Each later line is a cause. Causes go alternately above and below the spine, the first above, in pairs from the head leftwards, each on a bone at Mermaid's 82° with its text in a box at the bone's end. Bone lengths are Mermaid's: each side's share by the number of causes under it. |
| Causes of a cause, by indentation | `        Out of focus` under `    Process` | Supported | A line indented further than the line before it is a cause of that line, as in Mermaid. Smaller causes are spread along their parent's bone, alternately horizontal and slanted, their texts wrapped at 15 characters, as Mermaid draws them. Every bone but the spine ends in an arrowhead at its parent. |
| Nesting several levels deep | `LENS` with `Dirty lens` under it, under `Equipment` | Supported | Any depth. merfolk lays out without recursion, so a tree thousands deep does not run out of stack. |
| How a level is counted | `  Effect`, then `    Deep cause` before any shallower one | Supported | As in Mermaid: the first cause's indentation is the base, and a cause indented at or less than the base is a cause of the effect. Indentation only needs to be deeper than the line it belongs under; it need not be consistent. |
| Tabs for indentation | `ishikawa` then lines indented with tabs | Supported | A tab counts as one character of indentation, as in Mermaid. |
| No indentation | `ishikawa` then `Effect` then `Cause` on their own lines, flush left | Supported | The first line is the effect and every later one a cause of it. |
| The newer `ishikawa` header | `ishikawa` | Supported | Mermaid's page writes every example with `ishikawa-beta`; Mermaid 12.2.0 takes both, and so does merfolk. |

## Settings

Every key of the `ishikawa:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `ishikawa:` …) or a directive (`%%{init: {"ishikawa": {…}}}%%`).

| Feature | Example | Status | Details |
|---|---|---|---|
| `diagramPadding` | `diagramPadding: 50` | Supported | The margin round the drawing (20). merfolk takes 0 to 1,000: outside that, warning `MF2008` and the nearer end ("outside 0 to 1,000; merfolk uses 1,000"); a value that is not a number, info `MF2008` and the default. Mermaid uses any value as written. |
| `useMaxWidth` | `useMaxWidth: true` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page, which it does by default. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). |
| `look` | `look: classic`, `look: neo` | Supported | Info `MF2008`. Mermaid's Ishikawa renderer tells only the hand-drawn look apart (next row), so `classic` and `neo` change nothing there either. |
| The hand-drawn look | `look: handDrawn`, at the top level or in the `ishikawa:` section | Not supported | Info `MF2008`; drawn in merfolk's one look. Mermaid draws the bones and boxes as if by hand (roughjs). Why: deliberate, merfolk draws one look in every type ([one look](../differences-from-mermaid.md#one-look)). |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's Ishikawa renderer has one layout too, so it changes nothing there either. |
| The global `fontSize` | `fontSize: 20` | Ignored | Info `MF2008` ("the host sets the font"). Mermaid lays the fishbone out with it and wraps the effect's text by it; merfolk lays it out with the app's font size ([common features](common.md#settings)). Why: deliberate ([fonts](../differences-from-mermaid.md#fonts)). |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ ishikawa: { diagramPadding: 0 } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive. Why: not decided yet; no decision records it. |

## Look

| Feature | Example | Status | Details |
|---|---|---|---|
| The colours and text sizes | any Ishikawa diagram | Drawn differently | Mermaid 12.2.0 draws Ishikawa diagrams in its older `default` theme: boxes filled light purple (`#ECECFF`), lines and outlines dark grey (`#333333`), text at 16 pixels and the effect's at 14. merfolk draws its one look, neo-lite: the `redux-color` theme's `mainBkg`, `lineColor` and `textColor`, every text at the app's font size (14 by default, the redux themes' size), the effect's at weight 600. The line widths are Mermaid's (the spine and the cause bones 2, the smaller bones 1), and the layout keeps Mermaid's ratio of layout size to text size (16 to 14). A source's `themeVariables` (`mainBkg`, `lineColor`, `textColor`) recolour it in both. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| The font | any Ishikawa diagram | Drawn differently | The app's font ([fonts](../differences-from-mermaid.md#fonts)), so text widths, and the boxes and bone ends that follow them, differ a little from Mermaid's. |
| A short cause's box over the head | `ishikawa` / `  Late delivery` / `  Weather` / `  Supplier` with six causes under it | Drawn differently | When the other side has many more causes, Mermaid gives a cause with none of its own a bone about 15 long and draws its box over the effect's head. merfolk moves the box out along its bone until it clears the head. Every other overlap Mermaid's arithmetic makes is kept. Why: deliberate ([the pictures](../differences-from-mermaid.md#ishikawa-a-short-causes-box-is-moved-off-the-head); [Ishikawa design](../design/2026-12-09-ishikawa.md), choice 6). |
| The picture's edges | any Ishikawa diagram | Drawn differently | merfolk's canvas also holds the bones' strokes and arrowheads, which Mermaid's view box leaves out, so it can be a point or two larger. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its Ishikawa page does not describe, and what merfolk adds.

| Feature | Example | Status | Details |
|---|---|---|---|
| The effect on the header's line | `ishikawa Late delivery` | Supported | Text after the header is the effect, as in Mermaid. So `ishikawa:` makes the effect `:`. |
| The header in any case | `ISHIKAWA-BETA`, `Ishikawa` | Supported | Mermaid's detector and grammar ignore case, and so does merfolk. |
| `ishikawa` with nothing after it | `ishikawa`, with no line break | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected the effect, found the end of the input"). |
| A header and a line break, nothing else | `ishikawa` and a line break | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `merfolk check` (`Merfolk.validate`) fails it with error `MF5002` ("The diagram has nothing to draw"), in strict and lenient mode alike. Why: deliberate, as for a header alone in every type ([common features](common.md#reading-a-source); [`MF5002`](../../conformance/diagnostics.md#mf5002)). |
| A blank line right after the header | `ishikawa`, a blank line, then the effect | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Mermaid does not allow a blank line right after 'ishikawa'"). Blank lines later on are fine. |
| White space at the end of the header's line | `ishikawa␠␠` then the effect | Supported | Mermaid rejects it (its lexer reads the white space and the line break as one token, as it reads a blank line), and so does merfolk (`MF1003`, "Mermaid does not allow white space at the end of the line of 'ishikawa'"). |
| A line that starts with the word `ishikawa` | `  Ishikawa diagram`, `  ishikawa-2` | Supported | Rejected, as in Mermaid. Mermaid reads the word as the diagram's keyword wherever a line starts with it, and rejects the source; so does merfolk (`MF1861`, "A line cannot start with the word 'Ishikawa': Mermaid reads it as the diagram's keyword"). A longer word is fine: `ishikawas` and `ishikawa_x` are text. |
| `%%` comment lines | `  %% a comment` | Supported | Left out, as in Mermaid. |
| `%%` after a line's text | `  Cause %% not a comment` | Supported | Part of the text, as in Mermaid: the cause is `Cause %% not a comment`. |
| `title`, `accTitle` and `accDescr` | `  accTitle: x`, `  title Y` | Supported | Mermaid's Ishikawa grammar has no such statements, so each is a cause with that text, in Mermaid and in merfolk. |
| A title in the frontmatter | `---` `title: Causes` `---` | Supported | Not drawn, as in Mermaid. merfolk uses it as the diagram's accessibility title; without one, a screen reader reads the summary ("Ishikawa diagram, 3 causes"). |
| `<br>` in a text | `  One<br>two` | Supported | A line break, as in Mermaid (`<br>`, `<br/>` and `<br />`). |
| HTML in a text | `  <b>Bold</b>` | Supported | Drawn as written, tags and all, as Mermaid's Ishikawa renderer draws it. merfolk does not port Mermaid's HTML sanitizer: text it would change (a lone `<` that does not start a tag, or tags it drops) is drawn as written ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). |
| Markdown | `  **md**` | Supported | Drawn as written, as in Mermaid: Ishikawa texts are not Markdown. |
| Entity codes | `  I #9829; you` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Taps and screen readers | any Ishikawa diagram | Supported | Not in Mermaid, which draws a picture only. In merfolk each cause is an element in source order, also the reading order, read as "Effect: Blurry Photo, 4 causes" or "Cause of Lens: Dirty lens"; a tap on the head, a cause's box or a smaller cause's text reports that element. |
| Streaming | a diagram arriving line by line | Supported | Each line is drawn once its line break arrives ([streaming](common.md#reading-a-source)). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws Mermaid's fishbone, scaled to fit. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [Ishikawa design](../design/2026-12-09-ishikawa.md), choice 9).

| Feature | Example | Status | Details |
|---|---|---|---|
| A fishbone that fits | a few short causes | Supported | Drawn as Mermaid lays it out, scaled to the width. |
| An outline running down | Mermaid's docs example in a view the width of a phone | Drawn differently | When the fishbone is too wide to read at the view's width and an outline is narrower, merfolk draws an outline: the head at the top left, the spine running down from it, each cause in its box on a bone off the spine (arrowheads at the spine), its own causes under it, each level set in under its parent, texts wrapped to the width left. The scene reports `flipDirection`. Once turned, the outline stays while the diagram streams in, and turns back only by the shared rule for every turned diagram. A golden image shows it (`conformance/render/ishikawa/outline`). |

## Limits

Mermaid has no size limit on an Ishikawa diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past either, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 causes | an effect with 501 causes | Not supported | Error `MF3003` ("More than 500 bones"): each cause has one bone, and the bones count against `maxEdges`. This limit is reached before the node limit below. `merfolk check` then says "it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it", although Mermaid draws it. |
| More than 2,000 nodes | the effect and its causes past `maxNodes` | Not supported | Error `MF3002`. At the default limits the 500-bone limit fails first; this one matters only when an app raises `maxEdges`. |
