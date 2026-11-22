# Diagnostic codes

The stable registry of parser diagnostic codes. A code never changes meaning once released; new codes may be added. Messages are English for developers and may be improved, but the Kotlin and Swift messages must stay identical, because `diagnostics.json` compares them exactly. Hosts that show their own text should key it by code.

- **Date**: 2026-11-16T04:10-08:00 (first version: flowchart parser, milestone 1)
- **Revised**: 2026-11-16T03:42-08:00 (`MF3004` and `MF3005` for work budgets and cancellation; Kotlin first, then Swift)
- **Revised**: 2026-11-16T05:32-08:00 (`MF3006` for a diagram too large to lay out, which was an `MF9001` internal error; Kotlin first, then Swift)
- **Revised**: 2026-11-16T05:55-08:00 (`MF2005`: lenient mode keeps a `.` in a dotted edge label and an `=` in a thick one, which Mermaid rejects; Kotlin first, then Swift)
- **Revised**: 2026-11-21T18:52-08:00 (subgraphs: `MF1005` also covers a `subgraph` with no `end`; `MF2001` no longer covers `subgraph`, `end` or `direction`; new `MF2006`, `MF2007`, `MF3007`, `MF3008`; Kotlin first, then Swift)
- **Revised**: 2026-11-21T19:09-08:00 (`MF4001` for a theme colour override that is not a colour; Kotlin first, then Swift)
- **Revised**: 2026-11-21T19:43-08:00 (the Pele layout: `MF2007` retired, since clusters are drawn; `MF3006` now counts nodes, subgraphs and edges; Kotlin first, then Swift)
- **Revised**: 2026-11-21T20:05-08:00 (`MF4001`: CSS names khroma lacks are kept where only CSS reads them; a second message where Mermaid computes with such a value; Kotlin first, then Swift)
- **Revised**: 2026-11-21T22:20-08:00 (every node shape: new `MF1006` and `MF1007` for shape data Mermaid rejects; `MF2002` no longer reported; `MF2004` now covers only the shape data merfolk does not read; Kotlin first, then Swift)
- Kotlin: `DiagnosticCode` in `kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/Diagnostics.kt`. Swift: `DiagnosticCode` in `swift/Sources/MerfolkCore/Diagnostics.swift`, with the same constants in lower camel case (`NOT_A_FLOWCHART` is `.notAFlowchart`).

## Severity by mode

| Codes | Strict mode | Lenient mode (default in views) |
|---|---|---|
| `MF1001` | error, no model | error, no model |
| other `MF1xxx`, `MF2001` to `MF2004` | error; parsing stops, no model | warning; the statement is skipped and parsing goes on |
| `MF2005` | never: strict mode reports `MF1004` at the same character, as Mermaid does | warning; the statement is kept |
| `MF2006` | warning; the model is kept (Mermaid's parse accepts the source) | warning |
| `MF3001` | error, no model | error, no model |
| `MF3002`, `MF3003`, `MF3007`, `MF3008` | error; parsing stops, no model | error; parsing stops, the model holds the statements before |
| `MF3004`, `MF3005` | error, no model | error, no model |
| `MF3006` | error from `Merfolk.scene`, no scene | error from `Merfolk.scene`, no scene |
| `MF4001` | warning from the theme resolver; the override is ignored | the same |
| `MF9001` | error, no model | error, no model |

Strict mode reports only the first error, as Mermaid stops at the first. Lenient mode reports every problem.

## Codes

`MF1xxx` are syntax errors: Mermaid 12.2.0 rejects the source too. `MF2xxx` are where merfolk and Mermaid differ: syntax merfolk does not support yet, which Mermaid usually accepts (`MF2001` to `MF2004`), and syntax lenient mode keeps although Mermaid rejects it (`MF2005`). `MF3xxx` are host-configurable limits and host stops. `MF4xxx` are theme and style values merfolk cannot use. `MF9xxx` are bugs in merfolk.

| Code | Kotlin constant | Meaning | Range |
|---|---|---|---|
| `MF1001` | `NOT_A_FLOWCHART` | The source does not start with a `flowchart` or `graph` header (after comments, frontmatter and directives are removed). Includes the empty source and other diagram types. | the first line |
| `MF1002` | `INVALID_DIRECTION` | The header's direction is not one Mermaid knows, such as `graph td` or `graph ;`. Lenient mode uses TB and skips the rest of the header line. | the direction |
| `MF1003` | `UNEXPECTED_TOKEN` | A token where the grammar does not allow it: an empty label `A[]`, a space before a shape `A [x]`, a keyword as an id (`end`, `style`, `graph`), a missing separator after the header, text after a statement. | the token |
| `MF1004` | `UNRECOGNIZED_TEXT` | Text no lexer rule matches: a stray `)`, an emoji in an id, an entity code such as `#quot;` outside a label. | the text |
| `MF1005` | `UNTERMINATED` | The input ended inside a label, a string or an edge label, or inside a subgraph (a `subgraph` with no `end`). Lenient mode keeps the statements inside an unclosed subgraph but draws no cluster for it; one warning per unclosed subgraph, outermost first. Message for a subgraph: `Subgraph '<id>' is not closed with 'end' before the end of the input` (the title when it has no id). | from the opening bracket, quote, link or `subgraph` to the end |
| `MF1006` | `UNKNOWN_SHAPE` | Shape data names a shape Mermaid 12.2.0 does not have (`A@{ shape: nope }`): not one of the names in its `shapes` map (`NodeShape.forName`), or a name with an upper-case letter or `_`, which its check turns away, or a `shape` that is a number or `true`. Bracket types such as `square` or `lean_right` are not shape names. Message: `No such shape: <name>.`, with ` Shape names should be lowercase.` after it for upper case or `_`, or `No such shape: a shape name must be text`. Mermaid's check (`shape in shapes`) also lets `constructor` through, from `Object.prototype`, and its renderer then fails; merfolk rejects it (fixture `flowchart-shapes/constructor-shape`, a `mermaidException`). Shape data on a subgraph that is already closed is not checked, as in Mermaid. | the shape data, `@{` to `}` |
| `MF1007` | `INVALID_SHAPE_DATA` | Shape data that Mermaid's YAML reader (js-yaml, JSON schema) surely rejects: a key given twice, an unknown escape or a bad `\x`, `\u` or `\U` escape in a double-quoted string, or a character YAML does not allow (C0 and C1 controls other than tab and line feed, U+FFFE, U+FFFF, a lone surrogate). Message: `Mermaid cannot read this shape data: <what>`. | the shape data |
| `MF2001` | `UNSUPPORTED_STATEMENT` | `classDef`, `class`, `style`, `linkStyle`, `click`, `accTitle`, `accDescr`. | the keyword |
| `MF2002` | `UNSUPPORTED_SHAPE` | No longer reported (2026-11-21): every Mermaid 12.2.0 node shape is drawn, the bracket ones and those shape data names. Was: node shapes other than `[ ]`, `( )`, `([ ])`, `{ }`, `(( ))`. The constant stays; the number is not reused. | – |
| `MF2003` | `UNSUPPORTED_EDGE` | Cross (`--x`) and circle (`--o`) heads, arrows at both ends (`<-->`), invisible links (`~~~`), edge ids (`e1@-->`), and an edge label whose two ends do not match (`x-- a -->`). | the link |
| `MF2004` | `UNSUPPORTED_SYNTAX` | Node lists (`A & B`), class shorthand (`A:::c`), shape data merfolk does not read (YAML outside the subset of the README's parser choice 16, such as a collection, an anchor or a tag as a value, or a `label`, `icon`, `img`, `form`, `pos` or `constraint` that is not text, or a `w` or `h` that is not a number; message `Shape data with <what> is not supported yet`), markdown strings (`` "`…`" ``), frontmatter, `%%{ }%%` directives, the `flowchart-elk` header, direction `BR`. | the construct |
| `MF2005` | `REJECTED_BY_MERMAID` | Lenient mode only: a `.` in an unquoted dotted edge label (`A -. v1.2 .-> B`) or an `=` in an unquoted thick one (`A == x = y ==> B`). Mermaid 12.2.0's lexer never takes these as label text (its rules compile to `\.(?!)` and `=(?!)`), so Mermaid rejects the source and strict mode reports `MF1004 Unrecognized text`; lenient mode keeps the edge and its label. One per label. Message: `Mermaid rejects '.' in an unquoted dotted edge label; put the label in quotes` (or `'='` and `thick`). | the first such character |
| `MF2006` | `SUBGRAPH_CYCLE` | Two subgraphs list each other by id (`subgraph A` … `B` … `end` and `subgraph B` … `A` … `end`, or a subgraph that names its own parent inside it), so each would be inside the other. Mermaid 12.2.0's parse accepts this, but its layout throws ("would create a cycle"). merfolk leaves out the link that would close the loop (links are made at each `end`: first the subgraphs it lists, in order, then the subgraph itself into the one that listed its id earlier) and draws the rest. Message: `Subgraph '<parent>' lists '<child>', which contains it; '<child>' is not put inside '<parent>'`. | the `subgraph` line of the block whose `end` made the link |
| `MF2007` | (retired) | Was `SUBGRAPHS_NOT_DRAWN`: the milestone 1 layout drew a model with clusters without them. The Pele layout draws clusters, so nothing reports it any more and the constant is gone; the number is not reused. | – |
| `MF3001` | `SOURCE_TOO_LONG` | The source is longer than `Limits.maxSourceLength` (default 50,000 UTF-16 units). Nothing is parsed. | the part past the limit |
| `MF3002` | `TOO_MANY_NODES` | A statement would add a node past `Limits.maxNodes` (default 2,000). The statement is not applied. | the node |
| `MF3003` | `TOO_MANY_EDGES` | A statement would add an edge past `Limits.maxEdges` (default 500, Mermaid's `maxEdges`). The statement is not applied. | the edge |
| `MF3004` | `WORK_BUDGET_EXCEEDED` | The render charged more than its `Control.workBudget` units (see `Control.kt` for what a unit is). Comes from `Merfolk.parse` or `Merfolk.scene`; nothing is drawn and nothing is cached. Message: `Stopped after using the work budget of <n> units`. | `0..0` |
| `MF3005` | `CANCELLED` | The host cancelled the render through its `Control` (`cancel()` or its cancellation check). Nothing is drawn and nothing is cached. Message: `Cancelled by the host`. | `0..0` |
| `MF3006` | `TOO_LARGE_TO_LAY_OUT` | The diagram parses within the limits but has more than 100,000 nodes, subgraphs and edges together, more than the layout takes (`PeleLayout.MAX_ITEMS`); only raised `Limits` allow that. Comes from `Merfolk.scene`, checked before anything is measured; nothing is drawn and nothing is cached. Message: `The diagram has <n> nodes, subgraphs and edges to lay out; the limit is <limit>`. (The milestone 1 layout counted nodes plus bend points instead; Pele needs no such cap, since it draws the longest edges straight past 20,000 bend points.) | the whole diagram: from the start of the earliest node, edge or cluster range to the end of the latest |
| `MF3007` | `SUBGRAPHS_TOO_DEEP` | A cluster would be nested deeper than `Limits.maxSubgraphDepth` (default 64; a top-level cluster is at depth 1). Either a `subgraph` line opens a block deeper than that (parsing stops before it), or an `end` would put a cluster that deep by id (a subgraph can list another subgraph's id, which moves that subgraph inside it; the `end` is not applied and parsing stops). Message: `Subgraph '<id>' would be nested more than <limit> deep`. | the `subgraph` line |
| `MF3008` | `TOO_MANY_SUBGRAPHS` | An `end` would close a cluster past `Limits.maxSubgraphs` (default 1,000) distinct clusters. A block with the id of an existing cluster adds to it and does not count. The `end` is not applied and parsing stops. Message: `More than <limit> subgraphs`. | the `subgraph` line |
| `MF4001` | `INVALID_THEME_COLOR` | A theme colour override (a host colour given as text, or later a source `themeVariables` value) that merfolk cannot use; it is ignored and the default stays. Two cases, from `ThemeResolver.resolve`. (1) A value that is neither in khroma 2.1.0's syntax (khroma is Mermaid's colour library) nor one of the CSS names khroma lacks (`cyan`, `steelblue`, `tomato`), such as `notacolor`, `#12345` or `rgb(1, 2)`; one per override in input order. Message: `The value of theme colour <name> is not a colour; it is ignored`. (2) One of those CSS names where Mermaid computes with the value: the theme derivation reads it (`primaryColor: tomato`), or the flowchart's styles do (`edgeLabelBackground`). Mermaid throws there; where only CSS reads the value (`nodeBorder: tomato`) it is drawn and there is no diagnostic. After the first case, in the order Mermaid would hit them. Message: `Mermaid computes with theme colour <name>, and its colour library cannot read the value; it is ignored`. | where the override was written; `0..0` for host overrides |
| `MF9001` | `INTERNAL_ERROR` | An exception inside merfolk. The entry point catches it, so it never reaches the host. | `0..0` |

All ranges are UTF-16 offsets into the original source, with 1-based lines and columns (see the README).
