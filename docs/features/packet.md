# Packet diagrams: what merfolk supports

Every feature of Mermaid's packet diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T03:07-08:00

| | |
|---|---|
| What it is | The fields of a network packet or a hardware register, drawn as rows of bits, each field a box as wide as its bits. |
| Starts with | `packet`, or the older `packet-beta` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [29 of 29](../../conformance/fixtures/mermaid-packet/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (22 accepted, 7 rejected), and on the 22 it reads the same diagram: the same fields, packed into the same rows (a field that crosses a row's end split where Mermaid splits it), the same title and accessibility text, and the same `packet:` settings (`bitsPerRow`, `bitWidth`, `rowHeight`, `paddingX`, `paddingY`, `showBits`, `bitOrder`) as Mermaid's database holds. `themeVariables` are not compared. This checks reading only. Drawing is checked against merfolk's own golden images (a TCP header, descending bit order and theme colours, in `conformance/render/packet/`), not against Mermaid's pictures; packet diagrams were not part of the side-by-side visual audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Where it is drawn differently | Positions and sizes follow Mermaid's own packet renderer, ported number for number; text is in the app's font, so text widths differ a little. In dark mode merfolk draws light text and outlines on dark boxes, where Mermaid keeps its light grey boxes. A line break inside a label is drawn as a line break. In a narrow view merfolk packs the fields into narrower rows ([below](#at-a-phones-width)). |
| Not supported or not drawn | More than 2,000 fields and pieces of fields fail (`MF3002`), where Mermaid draws up to 10,000 rows; settings from the web page (`mermaid.initialize`); setting values outside merfolk's ranges are ignored; entity codes such as `#9829;` are drawn as written; `useMaxWidth`, `useWidth` and the section's `theme`, `look` and `layout` have no effect; the theme variables Mermaid itself drops have no effect in merfolk either. |
| More | [Mermaid's page](https://mermaid.js.org/syntax/packet.html) · [merfolk's packet design](../design/2026-11-22-architecture-and-packet-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#packet-diagrams) |

The tables follow the headings of Mermaid 12.2.0's packet diagram page, then list [every packet setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| A field over a range of bits | `0-15: "Source Port"` | Supported | A box `bitWidth` wide for each bit (32 by default), less `paddingX`, with the label centred in it and the first and last bit numbers above its ends. Each field is one element for screen readers ("Source Port, bits 0 to 15") and taps. |
| A single-bit field | `106: "URG"` | Supported | One bit number, centred above the box. Read as "URG, bit 106". |
| A range whose start and end are the same | `8-8: "Flag"` | Supported | The same as `8: "Flag"`. |
| A comment after a field | `0-15: "Source Port" %% 16 bits` | Supported | As Mermaid's page writes its syntax. |
| A field that crosses a row's end | `0-39: "Big"` | Supported | Split at the row's end into pieces, each drawn as its own box with the field's whole label and its own bit numbers, as Mermaid draws it. A screen reader reads the field once, and a tap on any of its pieces is a tap on the field. |
| The first field not starting at bit 0 | `5-7: "a"` as the first field | Supported | Mermaid rejects it, and so does merfolk (`MF1741`, "Packet block 5 - 7 is not contiguous. It should start from 0."). |
| Fields that leave a gap | `0-7: "a"` then `9-15: "b"` | Supported | Mermaid rejects it, and so does merfolk (`MF1741`, "… It should start from 8."). The views leave the field out and draw the rest; each later field must then follow the last field kept. |
| Fields that overlap or repeat | `0-7: "a"` then `5-15: "b"` | Supported | As a gap: Mermaid rejects it, and so does merfolk (`MF1741`). |

## Bits Syntax

Mermaid's page marks this v11.7.0 and later.

| Feature | Example | Status | Details |
|---|---|---|---|
| A field by its number of bits | `+16: "Source Port"` | Supported | Starts right after the previous field, or at bit 0. |
| A one-bit field by count | `+1: "Flag"` | Supported | |
| Counts and ranges mixed | `+8: "a"`, then `8-15: "b"`, then `+16: "c"` | Supported | |
| A count of zero | `+0: "a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1741`, "Packet block 0 is invalid. Cannot have a zero bit field."). |
| A count with a range | `+8-15: "a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

## Examples

| Feature | Example | Status | Details |
|---|---|---|---|
| A title in the frontmatter | `---` `title: "TCP Packet"` `---` | Supported | Drawn centred below the last row, as Mermaid draws it, when there is no `title` statement. It is also the diagram's accessibility label when there is no `accTitle`. |
| A `title` statement | `title UDP Packet` | Supported | Drawn centred below the last row, in place of a frontmatter title. With several, the last one is drawn, as in Mermaid. |

## Details of Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| Bit numbers | `0-15`, `106` | Supported | Whole numbers as Mermaid's grammar writes them: `0`, or digits that do not start with `0`. |
| A bit number with a leading zero | `01-7: "a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A bit number with a decimal point | `0-7.5: "a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A negative bit number | `-1: "a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A range written highest bit first | `15-8: "b"` | Supported | Mermaid rejects it, and so does merfolk (`MF1741`, "… End must be greater than start."). Mermaid's page says fields are declared lowest bit first, even with `bitOrder: descending`. |
| Spaces inside a field | `0 - 15 : "a"`, `+ 8 : "b"` | Supported | |
| The description in double quotes | `0-15: "Source Port"` | Supported | |
| The description in single quotes | `0-15: 'Source Port'` | Supported | Mermaid's grammar takes both. |
| Escapes in a description | `0-7: "a \"quoted\" b"` | Supported | `\"`, `\'`, `\\`, `\t` and the rest, read as Mermaid's grammar reads them. |
| An empty description | `0-7: ""` | Supported | The box is drawn with no label. |
| A description without quotes | `0-7: Data` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A field without `:` | `0-7 "Data"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A quote left open | `0-7: "Data` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). |
| Two fields on one line | `0-7: "a" 8-15: "b"`, `0-7: "a"; 8-15: "b"` | Supported | Mermaid rejects both, and so does merfolk (`MF1003`; `MF1004` for the `;`). One field per line. |
| A semicolon in a description | `0-7: "a;b"` | Supported | Part of the label, as in Mermaid. |
| A label wider than its box | `0-7: "Acknowledgment Number"` | Supported | Centred and running past the box's edges, as Mermaid draws it; not wrapped or cut. |
| A line break in a description | `0-7: "a\nb"`, or a quoted description that runs onto the next line | Drawn differently | Read as Mermaid reads it, the line break kept. merfolk draws the label on two lines; Mermaid writes it into one line of SVG text, where the break shows as a space. Why: not yet; no decision records it. |
| HTML and `<br>` | `0-7: "one<br>two"`, `0-7: "<b>Flags</b>"` | Supported | Drawn as written, tags and all, as Mermaid's packet renderer draws them (it writes labels as plain text). `<br>` is not a line break here. |
| Markdown | ``0-7: "`**bold**`"`` | Supported | Drawn as written, as in Mermaid: packet labels are not Markdown. |
| Math | `0-7: "$$x^2$$"` | Supported | Drawn as written, as in Mermaid. |
| Entity codes | `0-7: "I #9829; you"` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |

### Bit Numbering Order

Mermaid's page marks this v12.0.0 and later.

| Feature | Example | Status | Details |
|---|---|---|---|
| Rows numbered from their lowest bit on the left | `bitOrder: ascending` (the default) | Supported | |
| Rows mirrored, highest bit on the left | `config:` `packet:` `bitOrder: descending` | Supported | Each row is mirrored on its own, so the second row of 32 runs from bit 63 down to bit 32; a row not filled is padded on the left, its lowest bit against the right edge, as Mermaid draws it. A golden image shows it. |

## Configuration

Mermaid's page sends the reader to its configuration reference; the keys are in [Settings](#settings).

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings in the frontmatter | `config:` `packet:` `bitsPerRow: 16` | Supported | |
| Settings in a directive | `%%{init: {"packet": {"bitsPerRow": 8}}}%%` | Supported | A directive's `config` key stands for the `packet:` section too, as in Mermaid ([directives](common.md#directives)). |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ packet: { showBits: false } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not built; no decision records it. |

## Theme Variables

Mermaid's page has this section, and an example under "Example on config and theme", only inside an HTML comment, so neither shows on the published page; the comment says the variables do not work. In Mermaid 12.2.0 a source's `themeVariables.packet` keys do reach the packet styles, but only the four whose names Mermaid's configuration check knows: it drops the other six from every frontmatter and directive. merfolk keeps and drops the same ones.

| Feature | Example | Status | Details |
|---|---|---|---|
| The colours with no theme variables, in light mode | any packet | Supported | Mermaid's packet colours: black labels, bit numbers and outlines on light grey (`#efefef`) boxes. No Mermaid theme but `dark` and `forest` changes them. |
| The colours in dark mode | any packet, with the system or app in dark mode | Drawn differently | merfolk takes Mermaid's `dark` theme's packet colours: labels, bit numbers and outlines in `primaryTextColor`, boxes in the `background` colour. Mermaid draws dark only for `theme: dark`, which merfolk ignores (light or dark comes from the system or the app); its default keeps black on light grey on any page. Why: deliberate, so the diagram is readable in dark mode ([packet design](../design/2026-11-22-architecture-and-packet-diagrams.md), choice 5). |
| `labelColor`, `titleColor` | `themeVariables:` `packet:` `labelColor: '#008000'` | Supported | Colour the labels and the title, in light and dark mode. A value that is not a colour is ignored with warning `MF4001`. An app can drop a source's colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `labelFontSize`, `titleFontSize` | `themeVariables:` `packet:` `labelFontSize: 14px` | Supported | A number above 0 and up to 200, with `px` or none; any other value keeps the default (12 for labels, 14 for the title) with no note. |
| `startByteColor`, `endByteColor`, `blockFillColor`, `blockStrokeColor` | `themeVariables:` `packet:` `blockFillColor: '#ffffcc'` | Ignored | Info `MF2008` ("Mermaid does not know it"). Mermaid 12.2.0 drops these from a source too, so they change nothing there either. An app can set the same colours as host colours, `MermaidToken("packet.blockFillColor")` and so on ([your own colours](../theming.md#your-own-colours)). |
| `byteFontSize`, `blockStrokeWidth` | `themeVariables:` `packet:` `byteFontSize: 12px` | Ignored | Info `MF2008`, as above: Mermaid drops them too. Bit numbers stay 10 and outlines 1 wide; host colours carry colours only, so an app cannot set these either. |

## Settings

Every key of the `packet:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `packet:` …) or a directive (`%%{init: {"packet": {…}}}%%`). merfolk takes `bitsPerRow` as a whole number from 1 to 4,096, `bitWidth` and `rowHeight` from 1 to 1,000, and `paddingX` and `paddingY` from 0 to 1,000. A value outside its range, or of the wrong kind, is ignored with info `MF2008` and the default used: unlike most types, merfolk does not move it to the nearer end of the range.

| Feature | Example | Status | Details |
|---|---|---|---|
| `bitsPerRow` | `bitsPerRow: 16` | Supported | Bits in each row (32 by default). Fields are packed into rows of this many bits, as Mermaid packs them. |
| `bitWidth` | `bitWidth: 20` | Supported | The width of one bit (32). |
| `rowHeight` | `rowHeight: 40` | Supported | The height of a row (32). |
| `paddingX` | `paddingX: 2` | Supported | The gap between boxes in a row (5). |
| `paddingY` | `paddingY: 8` | Supported | The gap between rows (5), 10 more when bit numbers are shown, as Mermaid adds it. |
| `showBits` | `showBits: false` | Supported | `false` leaves out the bit numbers and the room above each row for them. |
| `bitOrder` | `bitOrder: descending` | Supported | `ascending` or `descending` ([above](#bit-numbering-order)). |
| A value outside merfolk's range, or of the wrong kind | `bitsPerRow: 5000`, `bitWidth: 2000`, `paddingX: -1`, `showBits: "yes"` | Drawn differently | Info `MF2008`; merfolk draws with the default where Mermaid uses the value as written. Why: deliberate, so no setting can make a size the layout cannot take ([`MF2008`](../../conformance/diagnostics.md#mf2008)). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. |
| `useWidth` | `useWidth: 600` | Ignored | Info `MF2008`. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. |
| `look` | `look: classic` | Ignored | Info `MF2008`. |
| `layout` | `layout: elk` | Ignored | Info `MF2008`. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its packet page does not describe, and what merfolk adds.

| Feature | Example | Status | Details |
|---|---|---|---|
| `packet-beta` | `packet-beta` | Supported | The header before Mermaid made packet diagrams stable. |
| `packet-beta` with no space after it | `packet-beta0-7: "a"` | Supported | Mermaid's grammar reads a field straight after it, and so does merfolk. |
| A statement on the header's line | `packet 0-7: "a"`, `packet title UDP` | Supported | |
| The header in another case | `Packet`, `PACKET` | Supported | Mermaid rejects it (no diagram type), and so does merfolk (`MF1001`, with a hint). |
| The header run into another word | `packetfoo` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`). |
| A second header | `packet` again after the fields | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "'packet' only belongs at the start"). |
| `title` with no text | `title` | Supported | No title, as in Mermaid. |
| `title:` with a colon | `title: UDP` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Write `title UDP`. |
| Keywords in another case | `TITLE UDP` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`): packet keywords are lower case only. |
| A diagram with only a title | `packet` then `title Draft` | Supported | Only the title is drawn, as in Mermaid. |
| `accTitle` and `accDescr` | `accTitle: TCP header` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). |
| A description over several lines | `accDescr {` … `}` | Supported | |
| `%%` comments | `%% a comment` | Supported | On their own line or after a statement. |
| `#` comments | `# a comment` | Supported | Not a comment in a packet diagram: Mermaid rejects it, and so does merfolk (`MF1004`). |
| More than 10,000 rows | `0-399999: "Payload"` | Supported | Mermaid packs at most 10,000 rows and silently leaves out every bit after them; merfolk does the same. At merfolk's default limits such a packet fails first ([limits](#limits)). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws Mermaid's rows. The scene reports the step it took (`splitRows`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [packet design](../design/2026-11-22-architecture-and-packet-diagrams.md), choice 6).

| Feature | Example | Status | Details |
|---|---|---|---|
| Narrower rows | a TCP header in a view the width of a phone | Drawn differently | `splitRows`, taken only when the rows as written are too wide to read at the view's width (12-point labels). The fields are packed again, as Mermaid packs them, into rows of the largest whole fraction of `bitsPerRow` that fits: 32-bit rows become rows of 16, 8 or fewer bits (8 on a phone for the TCP header). A field may then split at the new row ends; each piece draws the field's whole label, and the bit numbers are kept. |
| Narrower rows with very many pieces | a packet of hundreds of rows in a phone-width view | Drawn differently | Where the narrower rows would draw more than 20,000 label lines, merfolk takes the narrowest whole fraction within that, wider than the view, and scales it down as it scales any wide diagram. Every field is kept. |

## Limits

Mermaid has no size limit on a packet diagram but its 10,000 rows ([above](#not-in-mermaids-docs)). merfolk has this default, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past it, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 fields and pieces of fields | 2,001 `+1: "a"` lines, or one field `0-99999: "Payload"` (3,125 pieces) | Not supported | Error `MF3002` ("More than 2000 packet fields and pieces"). Each piece of a field split across rows counts. `merfolk check` then says "Mermaid 12.2.0 rejects it", although Mermaid draws it: the source fails merfolk's strict parse. |
