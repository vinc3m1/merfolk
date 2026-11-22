# Conformance corpus

The shared, language-neutral test cases that are the contract between the Kotlin and the Swift implementation. Both CI jobs run every fixture here. The plan of record is section 6 of the [native architecture doc](../docs/design/2026-11-16-native-architecture.md); this file is the working spec, and records the choices made where the doc left something open.

- **Date**: 2026-11-16T01:34-08:00 (first version: test measurer fixtures only)
- **Revised**: 2026-11-16T02:16-08:00 (flowchart parser: `diagnostics` and `model` stages, the Mermaid verdict keys, limits; Kotlin first)
- **Revised**: 2026-11-16T02:32-08:00 (flowchart parser ported to Swift)
- **Revised**: 2026-11-16T02:41-08:00 (layout and scene: `layout` and `scene` stages, the neo-lite theme, hit testing; Kotlin first, Swift pending)
- **Revised**: 2026-11-16T03:00-08:00 (layout, scene and hit testing ported to Swift)
- **Revised**: 2026-11-16T03:48-08:00 (streaming session and size estimate: `stream` and `estimate` stages; Kotlin first, Swift pending)
- **Revised**: 2026-11-16T04:08-08:00 (streaming session, size estimate and `Control` ported to Swift)
- **Revised**: 2026-11-16T05:32-08:00 (`sceneDiagnostics` stage, for a diagram too large to lay out; Kotlin first, then Swift)
- **Revised**: 2026-11-16T05:55-08:00 (parser choice 14: `.` in dotted and `=` in thick edge labels; Kotlin first, then Swift)
- **Revised**: 2026-11-21T19:04-08:00 (subgraphs: clusters in `model.json`, the `flowchart-subgraph` family, subgraph choices for the parser, the streaming session and the scene; Kotlin first, Swift pending)
- **Revised**: 2026-11-21T19:05-08:00 (the Mermaid oracle: `mermaid-flowchart` family, `mermaidDb` stage, `pendingReason`; both languages)
- **Revised**: 2026-11-21T19:06-08:00 (test measurer: spans, weight, direction and break widths; `styles.json` for layout and scene; both languages)
- **Revised**: 2026-11-21T19:09-08:00 (theme colours: the `theme` stage, khroma and the redux theme derivation ported; Kotlin first, then Swift)
- **Revised**: 2026-11-21T19:26-08:00 (subgraphs ported to Swift: parser and streaming session)
- **Revised**: 2026-11-21T19:30-08:00 (Mermaid oracle: `pendingReason` per language and checked on every run; subgraphs compared with clusters)
- **Revised**: 2026-11-21T19:43-08:00 (the Pele layout and cluster drawing: new `layout.json` and `scene.json` shapes, layout and scene stages on the subgraph fixtures, every layout, scene and estimate expectation regenerated; Kotlin first, Swift pending)
- **Revised**: 2026-11-21T20:05-08:00 (the Pele layout and cluster drawing ported to Swift; nothing in the corpus is pending)
- **Revised**: 2026-11-21T20:05-08:00 (theme colours: tokens converted as CSS reads them, CSS names khroma lacks; theme fixtures re-recorded; Kotlin first, then Swift)
- **Revised**: 2026-11-21T20:25-08:00 (Mermaid oracle merged with both languages' subgraphs: Swift compares clusters too, and both agree with Mermaid on the same 536 `mermaid-flowchart` fixtures)
- **Revised**: 2026-11-21T22:10-08:00 (every Mermaid edge kind: cross and circle ends, marks at both ends, invisible links, edge ids, edge data, node lists; new edge keys in `model.json`, the `mermaidDb` stage compares edge types, ids and data, parser choices 15 to 20, scene choices 10, 12 and 13; Kotlin first, then Swift; both agree with Mermaid on the same 848 `mermaid-flowchart` fixtures)
- **Revised**: 2026-11-21T22:20-08:00 (every node shape: the bracket shapes and shape data, `markdown` and `asset` in `model.json`, the `flowchart-shapes` family, the oracle comparing shapes, label types and icon fields; Kotlin first, then Swift)
- **Revised**: 2026-11-21T22:47-08:00 (shape data: a lone surrogate from an escape becomes U+FFFD in both languages; icon and image sizes drawn clamped to 0 through 10,000, an infinite one unset; four `flowchart-shapes` fixtures)
- **Revised**: 2026-11-22T00:20-08:00 (edges and node shapes merged: shape data on an edge's id is edge data, read with the shape data YAML reader first; parser choices 21 to 23 are the shape ones, scene choices 14 and 15; both languages agree with Mermaid on the same fixtures)

## Running

| Language | Command | Runner |
|---|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:test` (also part of `./gradlew check`) | `kotlin/merfolk-core/src/test/kotlin/com/makeramen/merfolk/core/conformance/` |
| Swift | `swift test` from the repo root | `swift/Tests/MerfolkCoreTests/` (`ConformanceTests.swift`, `Fixtures.swift`, `Json.swift`) |

Each runner prints one summary line, for example `conformance (kotlin): 23 fixtures, 23 passed, 0 pending, 0 failed; largest decimal difference 0.000`. The largest difference is printed even when everything passes, so drift shows before it fails.

The Gradle test task gets the corpus path as the system property `merfolk.conformanceDir`. The Swift runner finds it from its own source path; `MERFOLK_CONFORMANCE_DIR` overrides that.

## Layout

```
conformance/
├── README.md                     # this file
└── fixtures/
    └── <family>/<name>/
        ├── fixture.json          # metadata: stages checked, provenance, licence, pendingIn
        ├── <inputs>              # source.mmd for diagram fixtures (plus steps.json for streams, styles.json for label spans); request.json for test-measurer fixtures; overrides.json for theme fixtures
        └── <stage>.json          # one expected file per checked stage
```

A fixture is any directory under `fixtures/` that holds a `fixture.json`. Its name is its path relative to `fixtures/`, such as `test-measurer/cjk-wrap`. Runners visit fixtures sorted by name (UTF-16 code-unit order). Use lowercase ASCII and hyphens in names.

### `fixture.json`

```json
{
  "description": "Breaks fall before and after each wide (1000-unit) scalar.",
  "licence": "MIT OR Apache-2.0",
  "pendingIn": [],
  "provenance": "hand-written for merfolk",
  "stages": [
    "measure"
  ]
}
```

| Key | Required | Meaning |
|---|---|---|
| `stages` | yes | Non-empty list of stages to check. Each stage `s` needs an expected file `s.json`. |
| `pendingIn` | no (default `[]`) | Languages (`"kotlin"`, `"swift"`) that do not pass this fixture yet. See below. |
| `description` | yes | One sentence: what the fixture pins down. |
| `provenance` | yes | Where it came from: `hand-written for merfolk`, or the Mermaid end-to-end test file and case it was taken from. |
| `licence` | yes | The licence of the source text, for example `MIT` for fixtures taken from Mermaid. |
| `mermaid` | with a `diagnostics` or `mermaidDb` stage | `"accept"` or `"reject"`: what `mermaid.parse` in Mermaid 12.2.0 does with `source.mmd` (see [the Mermaid verdict](#the-mermaid-verdict)). |
| `mermaidException` | no | Why strict mode disagrees with `mermaid` on purpose, in one phrase. |
| `pendingReason` | no | Per language, why a pending fixture fails there: `{"kotlin": "unsupported-edge", "swift": "unsupported-edge"}`, each one of [the oracle categories](#categories). Only for languages in `pendingIn`; a `mermaidDb` fixture needs one for each. |
| `mermaidError`, `alsoFrom` | no | Written by `tools/oracle/`: the first line of Mermaid's error, and the other places the same source was found. Runners ignore them. |
| `limits` | no | Parser limits for this fixture: any of `maxSourceLength`, `maxNodes`, `maxEdges`, `maxSubgraphDepth`, `maxSubgraphs` (integers); the rest keep their defaults. |

Later fixtures add keys for the viewport and the planner policy (section 6.1 of the doc); runners ignore keys they do not use. There is no parse-mode key: every source is parsed in both modes.

### Stages

| Stage file | Input | Checked by | Status |
|---|---|---|---|
| `measure.json` | `request.json` | the test measurer (below) | supported in both languages |
| `diagnostics.json` | `source.mmd` | diagnostics in strict and in lenient mode | both languages |
| `model.json` | `source.mmd` | the lenient-mode model and the statement spans | both languages |
| `layout.json` | `source.mmd` | positioned layout under the test measurer | both languages |
| `scene.json` | `source.mmd` | draw ops, palettes, element table | both languages |
| `sceneDiagnostics.json` | `source.mmd` | whether `Merfolk.scene` gives a scene, and its diagnostics | both languages |
| `hits.json` | `source.mmd` | points and the element each should hit (optional) | not yet |
| `stream.json` | `source.mmd`, `steps.json` | `StreamingSession.update(source, isFinal)` for each step: render or not, the cut, ids, held-back diagnostics | both languages |
| `estimate.json` | `source.mmd` | `Merfolk.estimatedSize(source, width)` at two widths | both languages |
| `mermaidDb` (no `mermaidDb.json`) | `source.mmd`, `mermaid-db.json` | the strict model against Mermaid's recorded database (see [the Mermaid oracle](#the-mermaid-oracle)); never regenerated | both languages |
| `theme.json` | `overrides.json` | `ThemeResolver.resolve(dark, host, source)`: every resolved colour token, and the diagnostics | both languages |

A fixture may stop at any stage. A runner that meets a stage it does not support fails that fixture, so a language that is behind marks it with `pendingIn`.

#### `request.json` and `measure.json`

```json
{
  "maxWidth": 80,
  "size": 14,
  "text": "Start the process"
}
```

`maxWidth` is `null` for no wrapping (+∞). Optional keys, with their defaults: `weight` (400), `spans` (`[]`), `direction` (`"auto"`, `"ltr"` or `"rtl"`) and `breaks` (`false`, ask for break widths). A span is `{"start", "end"}` in UTF-16 units plus optional `weight` (400), `italic` (false) and `role` (`"body"` or `"monospace"`). Other keys fail the fixture.

The expected `measure.json` is a `TextMeasurement`: `width`, `height`, `overflowed`, and `lines`, each line with `start` and `end` (UTF-16 offsets, integers), `width`, `ascent`, `descent` and `baseline`, plus `"rtl": true` on a right-to-left line (left out when false). When the request asked for them, `breaks` lists each `{offset, widthBefore, trailingSpace, forced}`. Leaving out the defaults keeps files from before these existed unchanged.

#### `source.mmd`, `diagnostics.json` and `model.json`

`source.mmd` is the Mermaid text, read as UTF-8 with its bytes kept exactly (`.gitattributes` turns off line-ending conversion, so a CRLF fixture stays CRLF). It may be empty.

The runner parses it twice, with `Merfolk(limits).parse(source, mode)` in strict and in lenient mode.

`diagnostics.json` is `{"strict": [...], "lenient": [...]}`. Each diagnostic is `code` (such as `"MF1003"`, see [diagnostics.md](diagnostics.md)), `severity` (`"error"`, `"warning"`, `"info"`), `message` (compared exactly, so both languages must produce the same English) and `range`.

A `range` is `start` and `end` (UTF-16 offsets into the original source, end exclusive) and `startLine`, `startColumn`, `endLine`, `endColumn` (1-based; columns in UTF-16 units; `\n`, `\r\n` and a lone `\r` each end a line).

`model.json` is `{"model": ..., "statements": [...]}` for the lenient parse:

- `model` is `null`, or `{"type": "flowchart", "direction", "nodes", "edges"}`, plus `"clusters"` when the model has any. `direction` is `TB`, `BT`, `LR` or `RL` (`TD` is stored as `TB`, as Mermaid does).
- Each node: `id` (as written), `elementId` (`node:` + id), `label`, `shape` and `range`; in a model with clusters also `parent` (the id of the innermost cluster it is in, or `null`); `"markdown": true` when Mermaid reads the label as Markdown (a label from shape data, parser choice 22); and `asset` when shape data gave an icon or image: an object with any of `icon`, `image`, `form`, `pos`, `constraint` (strings) and `width`, `height` (decimals). `shape` is the `NodeShape`'s name in lower case with `-` between words: `rectangle`, `round`, `stadium`, `diamond`, `circle`, `subroutine`, `cylinder`, `double-circle`, `odd`, `hexagon`, `lean-right`, `lean-left`, `trapezoid`, `inv-trapezoid`, `ellipse`, and the shape data shapes (`datastore`, `folder`, `bucket`, `console`, `browser`, `person`, `bang`, `cloud`, `text`, `card`, `lined-rectangle`, `small-circle`, `framed-circle`, `fork`, `hourglass`, `brace-left`, `brace-right`, `braces`, `bolt`, `document`, `delay`, `horizontal-cylinder`, `lined-cylinder`, `curved-trapezoid`, `divided-rectangle`, `triangle`, `window-pane`, `filled-circle`, `notched-pentagon`, `flipped-triangle`, `sloped-rectangle`, `documents`, `stacked-rectangle`, `bow-tie-rectangle`, `crossed-circle`, `tagged-document`, `tagged-rectangle`, `flag`, `lined-document`, `state`, `choice`, `note`, `composite`, `anchor`, `icon`). Nodes are in order of first mention. A model without clusters is written exactly as before clusters existed, and the new keys only when set, so older fixtures did not change.
- Each edge: `elementId` (`edge:A->B#n`), `from`, `to`, `stroke` (`solid`, `dotted`, `thick`, `invisible`), `head` (the mark at `to`: `arrow`, `none`, `cross`, `circle`), `length` (Mermaid's link length, 1 to 10), `label` (a string or `null`), `range` and `mermaidId` (Mermaid's id for the edge: the source's, or `L_A_B_0`). `from` and `to` are node ids or cluster ids; a node and a cluster never share an id. Only when set: `startHead` (the mark at `from`, when not `none`), `userId` (the id the source gave the edge, `e1@-->`), `animate` (`true`), `animation` and `curve` (edge data, strings). An edge without them is written as before they existed, so older fixtures did not change.
- Each cluster: `id`, `elementId` (`cluster:` + id), `title`, `parent` (a cluster id or `null`), `direction` (`TB`, `BT`, `LR`, `RL` or `null`), `children` (element ids, `node:…` and `cluster:…`) and `range`. Clusters are in the order their `end` closes them (Mermaid's `getSubGraphs` order).
- Each statement: `kind` (`header`, `graph`, `subgraph`, `end`, `direction`, `skipped`), `complete` and `range`. Blank lines, extra `;` and comments are not statements.

The runner also checks one rule that is not in the files: strict mode has no model after an error, and otherwise exactly the lenient model.

#### `layout.json` and `scene.json`

Both start from the lenient model of `source.mmd` (the fixture fails if there is none), measured with the test measurer and laid out with the neo-lite theme: `Planner(Theme.NEO_LITE).run(model, TestTextMeasurer(), styles = ...)`, then `SceneBuilder.build`. All geometry is in diagram points with the origin at the top left.

`styles.json` (optional) gives label spans, since the parser makes none yet: `{"nodes": [[span, ...], ...], "edges": [...]}`, one list per node or edge in model order, spans as in `request.json`; a missing list is plain text.

`layout.json` is `{"width", "height", "nodes", "clusters", "edges"}`:

- Each node, in model order: `id` (element id), `centerX`, `centerY`, `width`, `height` (the drawn shape; the layout's own box can be wider, to hold self-loops).
- Each cluster, in model order: `id`, `box` (`{x, y, width, height}`), `titleX` and `titleY` (the title's centre), `titleOverEdges` (an edge runs through the title wherever it goes, so it is drawn over the edges) and `direction` (the direction its contents flow in, after Mermaid's rule that a cluster an edge crosses takes its parent's).
- Each edge, in model order: `id`, `points` (`{x, y}`), `axes` (one integer per point: 0 where the route runs into it vertically, 1 horizontally), `sides` (`[start, end]`: the side of the end's layout box the route leaves or arrives at, 0 top, 1 right, 2 bottom, 3 left, −1 none), `loop`, `loopSideways` and `label` (the patch behind the label, `{x, y, width, height}` with `x`, `y` the top-left corner, or `null`). For an edge between two different ends, `points` is the route from the `from` end to the `to` end, both on their outlines (a node's shape, a cluster's box), `loop` is `null` and `loopSideways` false. For a self-loop, `loop` is its index among the loops on its node, `loopSideways` whether it hangs below the node (the flow runs across) rather than to its right, `points` the loop's cubic (start, two control points, end) before room is left for an arrowhead, and `axes` is empty with `sides` `[-1, -1]`.

`scene.json` is `{"width", "height", "palettes", "ops", "elements", "report"}`:

- `palettes`: `{"light": {token: "#rrggbbaa"}, "dark": {...}}`.
- `ops`: groups in draw order (all clusters, outer before inner, then all edge lines, then cluster titles that an edge runs through, then all edge labels, then all nodes), each `{"op": "group", "element", "ops"}`. Inside: `path` (`commands`: `{"cmd": "M"|"L", x, y}`, `{"cmd": "C", x1, y1, x2, y2, x, y}` for a cubic curve, or `{"cmd": "Z"}`), `rect` (`x`, `y`, `width`, `height`, `cornerRadius`), `ellipse` (`centerX`, `centerY`, `radiusX`, `radiusY`), each with `fill` and `stroke`; and `text` (`text`, `size`, `weight`, `color`, `box`, `lines`, each line `start`, `end` in UTF-16, `x` of its left edge, `baseline`, `width` and `"rtl": true` when right to left; `spans`, each with all five keys, when there are some; `direction` when not `auto`). A colour is `{"token": name}` or `{"literal": "#rrggbbaa"}`; a stroke is `{color, width, dash}` (`dash` empty for solid); `null` means not drawn.
- `elements`: nodes, then edges (but not invisible links without a label, layout and scene choice 12), then clusters, each in model order: `id`, `kind` (`node`, `edge`, `cluster`), `bounds`, `hitShape` (`roundedRect` with `box` and `cornerRadius`, `ellipse`, `polygon` with `points`, `polyline` with `points` and `halfWidth`), `labelBounds` (edges with a label, else `null`), `accessibilityLabel`, `accessibilityOrder`, `parent` (the element id of the cluster a node or cluster is directly in, else `null`) and `sourceRange`.
- `report`: `{"adaptations": [], "measurerFallback": false}`.

#### `sceneDiagnostics.json`

For a diagram that parses but cannot be drawn. `{"scene", "diagnostics"}`: `Merfolk(limits).scene(model, TestTextMeasurer())` on the lenient model (the fixture fails if there is none); `scene` is whether it gave a scene, and `diagnostics` its diagnostics in the form of `diagnostics.json`. Exact.

#### `steps.json` and `stream.json`

`steps.json` lists the texts given to one `StreamingSession(Merfolk(limits))`, in order. It is either `{"everyPrefix": true}`, meaning every prefix of `source.mmd` that does not split a surrogate pair (shortest first, the empty one included, none of them final) and then the whole source as final; or `{"steps": [...]}`, where each step is one of:

| Step | Text |
|---|---|
| `{"end": n}` | the first `n` UTF-16 units of `source.mmd` (must not split a surrogate pair) |
| `{"text": "..."}` | the given text, for a rewritten stream (`source.mmd` need not start with it) |
| `{}` | all of `source.mmd` |

Each step may add `"isFinal": true` (the default is false). No other keys are allowed.

`stream.json` has one entry per step. `{"step": "unchanged"}` for `StreamStep.Unchanged`; for `StreamStep.Render`:

- `isFinal`; `cut`, the UTF-16 length of the request's text (a prefix of the step's text); `statements`, how many statement spans the request's parse has (the header included);
- `direction` of the model to draw (`null` when there is none) and `directionHeld`;
- `ids`: the element ids of the model to draw, nodes then edges then clusters, in model order (`[]` when there is none);
- `diagnostics` (shown) and `heldBack`: each `{"code", "start", "end"}`, offsets in UTF-16 units into the request's text. Messages and lines are pinned by `diagnostics.json`, not here.

#### `estimate.json`

`[{"width": null, "estimated": {"width", "height"}}, {"width": 320, "estimated": {...}}]`: `Merfolk(limits).estimatedSize(source, width)` with no width limit (`null`, +∞) and at 320 points. Decimals follow the geometry tolerance.

#### `overrides.json` and `theme.json`

`overrides.json` is `{"scheme": "light" | "dark", "host": {name: colour}, "source": {name: colour}}` (`host` and `source` optional). The runner passes each object's members to `ThemeResolver.resolve` as `ThemeOverride`s, names in UTF-16 order, host first. `theme.json` is `{"tokens": {name: "#rrggbbaa"}, "diagnostics": [...]}`: every token of the resolved table, and the diagnostics in the form of `diagnostics.json`. Exact.

The expected `tokens` were recorded from Mermaid 12.2.0's own theme code, not written by the regenerators (which must leave them unchanged): `mermaid.initialize({theme: "redux-color" or "redux-dark-color", themeVariables})` and `mermaidAPI.getConfig().themeVariables` under jsdom, with host and source merged (source wins), invalid colours and the names in `ThemeResolver.NON_COLOR_NAMES` left out, `name[i]` passed as the theme's array with that slot replaced and `a.b` as a nested object; then every string value khroma can parse, converted as khroma's `toHex` does (see below), plus merfolk's `shadowColor` when not overridden. The recording script is not in the repo yet (a `tools/oracle/` script will automate it, section 9.1 of the 2026-11-01 architecture doc). On 2026-11-21 the Kotlin resolver also matched Mermaid on 3,000 random override sets (two seeds, every colour syntax, both schemes, host and source), run once and not kept.

## The Mermaid verdict

Strict mode is meant to accept and reject exactly what Mermaid 12.2.0 does. Every fixture with a `diagnostics` stage records Mermaid's verdict in `mermaid`, and the runner fails the fixture when strict mode (no error diagnostics means accept) disagrees, unless `mermaidException` says why. A `mermaidException` on a fixture where the two agree also fails, so exceptions cannot go stale.

How the verdicts were recorded (2026-11-16; the `flowchart-subgraph` family on 2026-11-21 the same way): `npm install --ignore-scripts mermaid@12.2.0 jsdom@25.0.1` in a scratch directory outside the repo; then, for each fixture, `mermaid.initialize({maxEdges})` with the fixture's `maxEdges` (default 500) and `await mermaid.parse(source)` in Node with a jsdom `window` (DOMPurify needs one). A thrown error is `reject`. Mermaid's flowchart database (`getVertices()`, `getEdges()`, `getDirection()`) was also compared with `model.json` by hand-run script for every accepted fixture without an exception: ids, order, shapes, labels (after `<br>` → `\n`), edge ends, heads, strokes, lengths and labels all matched. For `flowchart-subgraph` the script also compared `getSubGraphs()`: cluster ids and order, titles (after `<br>` → `\n`), directions (`TD` as `TB`), each subgraph's `nodes` as a set against `children`, and every node's and cluster's parent (the subgraph whose `nodes` lists it, as Mermaid's `getData` works it out) with `parent`. All 24 accepted fixtures without an exception matched, except `cycle` and `cycle-through-the-parent`, where merfolk leaves out the link that closes the loop on purpose (subgraph choice 9). Mermaid is not vendored. Since 2026-11-21 `node tools/oracle/verify.mjs` re-records every verdict in the corpus (see [tools/oracle/README.md](../tools/oracle/README.md)).

Current exceptions:

| Fixture | Mermaid | Strict mode | Why |
|---|---|---|---|
| `not-a-flowchart` | accept | reject | a valid sequence diagram; merfolk parses only flowcharts so far |
| `unsupported-statements`, `unsupported-edges`, `unsupported-node-syntax`, `unsupported-frontmatter-directive`, `edge-data-unsupported`, `flowchart-shapes/unsupported-yaml` | accept | reject | syntax merfolk does not support yet (`MF2xxx`) |
| `flowchart-shapes/constructor-shape` | accept | reject | Mermaid's shape check (`shape in shapes`) also lets `Object.prototype`'s `constructor` through; its renderer then fails |
| `limit-nodes` | accept | reject | Mermaid has no node limit |
| `limit-source-length` | accept | reject | `mermaid.parse` does not check `maxTextSize`; only `render` does |
| `flowchart-subgraph/limit-depth`, `limit-depth-by-id`, `limit-count` | accept | reject | Mermaid has no subgraph nesting or count limit |

## The Mermaid oracle

`fixtures/mermaid-flowchart/` holds 1,500 flowchart sources taken from Mermaid's own repository at `mermaid@12.2.0`: its end-to-end `.mmd` fixtures, documentation examples, demo pages and parser unit tests. `tools/oracle/` harvests them, de-duplicates them and records Mermaid's behaviour; [its README](../tools/oracle/README.md) says how, and gives the shape of `mermaid-db.json`. Each fixture has `source.mmd`, `fixture.json` (the `mermaid` verdict, `provenance` naming the repository, path and block, `licence` `MIT`, `stages: ["mermaidDb"]`) and, when Mermaid accepts it, `mermaid-db.json`, a projection of Mermaid's flowchart database. These fixtures measure milestone 3's goal, "accept and reject agree with Mermaid 12.2.0 on all flowchart fixtures except listed exceptions".

The `mermaidDb` stage parses `source.mmd` in strict mode. The verdict is checked as for every fixture with `mermaid` (above). When both accept, the strict model is compared with `mermaid-db.json`, field by field, for what merfolk models:

| merfolk | Mermaid | Rule |
|---|---|---|
| `direction` | `direction` | equal; `null` counts as `TB` |
| nodes, in order | `vertices`, in order, leaving out any whose `id` is a subgraph's (Mermaid adds one when an edge names a subgraph, and draws only the cluster) | same count; `id` equal (UTF-16); `label` equal after Mermaid's `<br>`, `<br/>`, `<br />` become `\n`; `shape` the same `NodeShape` (`NodeShape.forMermaidType`: a bracket type such as `square`, `round`, `doublecircle`, `lean_right`, or a shape data name; `null` is `rectangle`); `labelType` `markdown` exactly when the node's `markdown`; `icon`, `img`, `form`, `pos` and `constraint` equal to the node's `asset` fields (UTF-16; absent is none), `assetWidth` and `assetHeight` equal as numbers |
| edges, in order | `edges`, in order | same count; `from`/`to` are `start`/`end`; `type` is `head` as `arrow_point`, `arrow_cross`, `arrow_circle` or (`none`) `arrow_open`, with `double_` in front when `startHead` is not `none`; `stroke` `solid`/`dotted`/`thick`/`invisible` is `normal`/`dotted`/`thick`/`invisible`; `length` equal; `label` `null` is `""`, otherwise as for nodes; `id` is the model's `mermaidId` (the source's id, or `L_` + `start` + `_` + `end` + `_` + a counter that is 0 for the first edge between the two and then 2, 3, …: Mermaid's counter skips 1); `isUserDefinedId` true exactly when the model has a `userId`; `animate` (missing is false) as JavaScript reads it true or false, against `animate`; `animation` and `interpolate`, when JavaScript reads them as true, the same text as `animation` and `curve` (JavaScript's `String()` of what `FlowDB` holds, which for a number is its JSON token), else both missing |
| clusters, in order | `subgraphs`, in order (both inner before outer) | same count; `id` equal; `title` as a label; `direction` equal to `dir` (`TD` counts as `TB`, `null` as none); `labelType` not `markdown`; children (without the `node:`/`cluster:` prefix) the same ids as `nodes`, in any order, since Mermaid's order follows its grammar (`a1 --> a2` lists `a2` first). A model with no clusters gets one difference, `merfolk models none`: this is all the Swift runner compares until Swift's model has clusters |
| nothing | `classDefs` | must be empty |
| nothing | any other key (`classes`, `styles`, `link`, `tooltip`, `style`, `interpolate`, `accTitle`, …) | must be absent |

`diagramType` is not compared. A comparison that needs a field merfolk does not have yet is a difference until the model and this stage grow it.

### Categories

Every `mermaidDb` fixture gets one category per language. While the two parsers support the same syntax it is the same in both:

| Category | Meaning |
|---|---|
| `agree` | the verdicts agree and, when both accept, the models match |
| `exception` | the verdicts differ and `mermaidException` says why |
| `unsupported-<what>` | strict mode rejects with `MF2xxx` (syntax merfolk does not support yet) where Mermaid accepts. `<what>` comes from the first error and the source at its range: `subgraph` (also `end`, `direction`), `classDef`, `class` (also `:::`), `style`, `linkStyle`, `click`, `accessibility`, `statement`, `shape` (`MF2002`, which nothing reports since 2026-11-21), `edge` (`MF2003`), `node-list` (`&`), `shape-data` (`@{`: YAML merfolk does not read, parser choice 22), `markdown`, `frontmatter`, `directive`, `elk`, `syntax` |
| `html-label` | the models differ only in labels where either side holds `<`, `>` or `&`: Mermaid's labels went through DOMPurify (`<` becomes `&lt;`, attribute quotes change), which merfolk does not port (parser choice 3) |
| `limit` | strict mode stops at a limit (`MF3001` to `MF3003`) |
| `bug-rejects-valid` | strict mode rejects with a syntax error (`MF1xxx`) a source Mermaid accepts |
| `bug-accepts-invalid` | strict mode accepts a source Mermaid rejects |
| `bug-model-differs` | both accept but the models differ beyond labels with HTML |
| `bug-internal-error` | `MF9001`, or the stage could not run |

Each runner prints a table after its summary line, for example `mermaid oracle (kotlin): 1500 fixtures, 536 agree` and one line per category. With `MERFOLK_ORACLE_REPORT=<file>` in the environment it also writes one line per fixture: `name`, category and a detail (strict mode's first error, or the first model difference), separated by tabs. For Kotlin run `MERFOLK_ORACLE_REPORT=/tmp/r.tsv ./gradlew :merfolk-core:test --tests '*ConformanceTest' --rerun`.

### Pending markers in this family

A fixture that fails is marked `pendingIn` with a `pendingReason` for that language, so CI passes while merfolk catches up, and a fixture that starts to pass fails the build until its marker goes. A normal run also fails a pending fixture whose recorded reason for the language is not the category it gets now: a fixture that moves on, to a later construct or to a `bug-*` category, cannot hide behind an old reason. The regenerators manage these markers here (they do not in other families): `./gradlew :merfolk-core:regenFixtures` sets `"kotlin"` in `pendingIn` exactly when the fixture fails in Kotlin, and `pendingReason.kotlin` to Kotlin's category while it does; the Swift regenerator does the same for `"swift"` and leaves Kotlin's entry alone, and the other way round. Each key goes once no language is left in it. So after a parser change, run both regenerators and review the `fixture.json` diff: markers that disappear are new agreement, a changed `pendingReason` is a fixture that now stops at a later construct. A `bug-*` reason is a real disagreement to fix or to turn into a `mermaidException`. Milestone 3 is done when no marker here is left.

### Agreement on 2026-11-21

1,500 fixtures; Mermaid accepts 1,473 and rejects 27. Strict mode rejects all 27 too. Both languages give every fixture the same category. Before the edge kinds, node lists and node shapes (second column), after the edge kinds and node lists alone (third), after the node shapes alone (fourth), and with both (last):

| | Kotlin and Swift, before | edges | shapes | both |
|---|---|---|---|---|
| strict mode accepts | 512 | 824 | 901 | 1,232 |
| models match exactly | 509 | 821 | 898 | 1,229 |
| verdicts agree | 539 (35.9%) | 851 (56.7%) | 928 (61.9%) | 1,259 (83.9%) |

| Category | Kotlin and Swift, before | edges | shapes | both |
|---|---|---|---|---|
| `agree` | 536 | 848 | 925 | 1,256 |
| `unsupported-edge` | 290 | 0 | 294 | 0 |
| `unsupported-shape` | 268 | 270 | 0 | 0 |
| `unsupported-shape-data` | 163 | 172 | 0 | 0 |
| `unsupported-node-list` | 44 | 0 | 52 | 0 |
| `unsupported-click` | 38 | 41 | 50 | 53 |
| `unsupported-directive` | 44 | 44 | 44 | 44 |
| `unsupported-classDef` | 28 | 32 | 29 | 34 |
| `unsupported-linkStyle` | 18 | 20 | 27 | 31 |
| `unsupported-style` | 18 | 20 | 22 | 24 |
| `unsupported-frontmatter` | 17 | 17 | 17 | 17 |
| `unsupported-class` | 12 | 12 | 16 | 16 |
| `unsupported-markdown` | 10 | 10 | 10 | 11 |
| `unsupported-accessibility` | 6 | 6 | 6 | 6 |
| `unsupported-elk` | 4 | 4 | 4 | 4 |
| `html-label` | 3 | 3 | 3 | 3 |
| `bug-rejects-valid` | 1 | 1 | 1 | 1 |

Nothing gives `unsupported-edge`, `unsupported-shape`, `unsupported-shape-data` or `unsupported-node-list` any more; the categories stay for older markers. Of the 765 fixtures that stopped at an edge, a node list, a shape or shape data, 720 now agree; the other 45 stop at a later construct (`click`, `classDef`, `linkStyle`, `style`, `:::`, Markdown).

`html-label`: `spec-flow-013` (`A(<)`, Mermaid `&lt;`), `platform-xss22-001` (DOMPurify rewrote attribute quotes) and `docs-community-e2e-tests-001` (DOMPurify dropped `<diagram-type>` from a subgraph title). `bug-rejects-valid`: `e2e-flowchart-visual-check-4023-…`, `<img src="…">` inside `[ ]`, which Mermaid's attribute-quote rewriting makes legal; not ported, parser choice 2.

By origin (fixtures, of which `agree`): Mermaid's parser tests 921 (865), the flowchart e2e folders 228 (168), other e2e 93 (79), docs 140 (112), demo pages 63 (20), platform pages 55 (12).

No source merfolk claims to support disagrees: every verdict difference but the last row stops at an `MF2xxx` construct, all subgraph sources strict mode accepts match Mermaid's subgraphs (`docs-community-e2e-tests-001` up to its HTML title), and every source strict mode accepts matches Mermaid's database, edge marks, ids and data, shapes, Markdown label types and icon fields included, apart from the three HTML labels above.

The 68 accepted fixtures of `flowchart-shapes` and 6 of `flowchart-parse` also have a `mermaidDb` stage (their database recorded with `tools/oracle/oracle.mjs`'s projection, as the corpus's are), so a runner's summary line counts 1,574 fixtures; all of those 74 agree.

There is no CI job for the oracle: the recorded verdicts and databases are in the corpus, so CI checks merfolk against them on every run, and re-recording needs Node and Mermaid (`tools/oracle/README.md`; `verify.mjs` re-records and fails on any change).

### Attribution

The sources in `fixtures/mermaid-flowchart/` are taken from [mermaid-js/mermaid](https://github.com/mermaid-js/mermaid) at tag `mermaid@12.2.0` (commit `1fb7869`), MIT licence, Copyright (c) 2014 - 2022 Knut Sveidqvist. Pele's docs corpus ([obsidianmd/pele](https://github.com/obsidianmd/pele) at `3a2f075`, MIT licence, Copyright (c) 2026 kepano) was also harvested, but every entry is a copy of a Mermaid docs example, so none appears under its own name. `mermaid-db.json` files are Mermaid's output on those sources.

## Comparison rules

| File | Rule |
|---|---|
| `diagnostics`, `model`, ids, element order | exact |
| `measure`, `layout`, `scene` geometry | every decimal within **0.002** (two steps of the three-decimal rounding); everything else exact |
| `hits`, `stream`, `sceneDiagnostics`, `theme` | exact |

How the runners apply this:

- Both sides are compared as parsed JSON trees. The runner writes its actual result with the canonical writer below and parses it back, so both sides are in the same form.
- Objects must have the same keys; arrays the same length; strings, booleans and `null` must be equal.
- A number written **without** a `.` or exponent is an integer (an offset, a count, an index) and must match exactly. An integer never matches a decimal: `3` and `3.000` differ.
- A decimal must have one to three decimal places and no exponent. Decimals are compared as whole thousandths, so the tolerance check is exact integer arithmetic: `|expected - actual| ≤ 2` thousandths for geometry stages, `0` for exact stages.

## `pendingIn`

A feature lands in both languages in the same milestone, but either may go first (section 6.4 of the doc).

- The language that goes first adds or changes fixtures and marks them `"pendingIn": ["swift"]` (or `["kotlin"]`).
- A runner treats a fixture pending in its own language as expected to fail: if it fails, it is counted as pending and the build passes.
- **A pending fixture that passes fails the build** ("passes in swift but is marked pendingIn swift; remove the marker"), so markers cannot go stale. The other language's commit removes the marker.
- A fixture pending in the *other* language is run normally and must pass.
- Unknown language names in `pendingIn` fail the build.
- A milestone is not done while any marker remains.
- In `mermaid-flowchart/` the markers say how far merfolk is from Mermaid, carry a `pendingReason`, and are set by the regenerators (see [pending markers in this family](#pending-markers-in-this-family)).

## Serialisation

Every expected file is written in one canonical form, so a regenerated file only changes where a value changed. Each language has its own small writer in test code (`Json.kt`, `Json.swift`); both produce byte-identical files.

- **Decimals.** `r = sign(x) * floor(abs(x) * 1000 + 0.5)`, evaluated in `Double` and converted to a 64-bit integer, then written by hand (no locale formatter) as the integer part, `.`, and exactly three digits: `71.400`, `-0.063`, `27.675`. `-` appears only when `r < 0`, so `-0` and tiny negatives are written `0.000`. Halves round away from zero. Non-finite values and values with `abs(x) ≥ 1e15` cannot be written; the writer throws.
- **Integers** (offsets, counts) are written as plain integers: `17`.
- **Infinity** in inputs is written `null` where the schema allows it (`maxWidth`).
- **Objects.** Keys sorted by UTF-16 code units. Two-space indent, one member per line, `": "` after the key, no trailing commas. `{}` and `[]` when empty.
- **Strings.** UTF-8, non-ASCII written as is. Escaped: `\"`, `\\`, `\n`, `\r`, `\t`, `\b`, `\f`, and other control characters below U+0020 as `\u00xx` (lowercase hex). Lone surrogates are not allowed in fixtures (Swift strings cannot hold them).
- The file ends with one newline.

Input files (`fixture.json`, `request.json`) are ordinary JSON and need not be canonical, but keeping them sorted and two-space indented keeps diffs small.

## Regenerating expected files

| Language | Command |
|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:regenFixtures` |
| Swift | `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests` |

Each rewrites `<stage>.json` for every fixture not pending in that language and every stage it supports, including missing expected files of new fixtures, and the `pendingIn` and `pendingReason` of `mermaid-flowchart/` fixtures. Review the diff like code. Running both regenerators in turn must leave the tree unchanged.

## Adding a fixture

1. Make `fixtures/<family>/<name>/` with `fixture.json` and the inputs.
2. Run a regenerator to write the expected files, and check them by hand.
3. If the other language does not pass yet, add it to `pendingIn`.

## The test measurer

The normative rules are section 4.1 of the native architecture doc: integer advances in 1/1000 em (space 300; combining marks, U+200B–U+200D and U+FE0F 0; the wide ranges 1000; everything else 600), bold ×11÷10, monospace 600, one multiply and one divide per width, breaks after spaces and hyphens and around wide scalars, greedy fill, ascent 0.8, descent 0.2 and line height 1.25 times the size, fingerprint `merfolk-test-1`. The implementations are `TestTextMeasurer.kt` and `TestTextMeasurer.swift`.

### Choices made where section 4.1 was open

1. **Request fields.** A request is `text`, `size`, `maxWidth`, a base `weight`, `spans`, a base `direction` and `reportBreaks`. Section 4 of the doc puts the size in `TextStyle` and the text in the spans; here the size stays on the request (labels have one size) and spans are ranges over the request's text, which maps straight onto Android's `Spannable` and iOS's attributed strings. Alignment is not implemented (the scene centres every line).
2. **Bold and monospace together.** Monospace replaces the class first, then bold scales: bold monospace is 660 per scalar, bold monospace space 660.
3. **Which scalars are "1000-unit" for breaking.** The wide class by range (U+1100–U+115F and the others), decided before bold or monospace changes the number.
4. **Spaces** means U+0020 only. Tabs, no-break spaces and other spaces are ordinary 600-unit scalars and give no break.
5. **Newlines.** Only U+000A forces a break; U+000D is an ordinary scalar (the parser normalises line endings). The `\n` belongs to no line: the line before ends at it, the next starts after it. Empty text, and the empty text after a final `\n`, each give one empty line, so `""` has one line and `"a\n"` has two.
6. **Segments.** A segment is the text between two consecutive break opportunities. The break after a run of spaces falls after its last space. Breaks before a wide scalar apply even when it follows a combining mark or joiner, and breaks after it apply even when a combining mark follows; there is no special case for clusters.
7. **Greedy fill.** The first segment of a line is always taken. A later segment is taken when the line's width with it, without trailing spaces, is `≤ maxWidth`, compared in `Double` after the multiply and divide. A segment made only of spaces always joins the current line, even one that already overflows, so spaces hang at line ends and never start a line (except leading spaces at the start of a paragraph, which count towards its width).
8. **Line range and width.** `start`/`end` cover the whole line including trailing spaces; `width` excludes trailing spaces.
9. **`overflowed`** is true when any line is wider than `maxWidth`.
10. **Box size.** `width` is the widest line. `height = Double(lineCount) * 1.25 * size` and `baseline = Double(lineIndex) * 1.25 * size + 0.8 * size`, evaluated left to right exactly as written.
11. **Integer width.** Unit sums are 64-bit integers in both languages, so long text cannot overflow differently.
12. **Lone surrogates** (possible only in Kotlin strings) count as one 600-unit scalar of one UTF-16 unit. Fixtures must not contain them.
13. **Spans.** A span sets the whole style (weight, italic, role) of its UTF-16 range; text outside every span is the request's weight, upright, body. Where spans overlap the later one wins; offsets are clamped to the text; a span whose start is not before its end does nothing; a scalar takes the style at its first UTF-16 unit. `TextSpan.styleRuns` resolves this into plain runs that cover the text, and platform measurers and renderers use those runs, so all four agree on which character has which style. It applies spans last first and sets each unit once (a skip list over set units), so its cost is close to the text length plus the span count, however many spans overlap.
14. **Weight** is the request's or the span's; `>= 600` is bold (rule 2 of section 4.1). Italic changes nothing. Both cores clamp every weight to 1–1000 when a `TextStyle` or `TextRequest` is made, so every platform accepts it (Android's `Typeface.create` throws outside 0–1000); clamping never moves a weight across 600.
15. **Direction.** Each paragraph (text between `\n`s) has one direction, and every line of it carries it as `rtl`. `ltr` and `rtl` requests set it; `auto` takes the paragraph's first strong character, left to right when there is none. Without the Unicode bidi data, "strong" comes from two small tables, checked in this order:
    - *neutral* (skipped): U+0000–U+0040, U+005B–U+0060, U+007B–U+00A9, U+00AB–U+00B4, U+00B6–U+00B9, U+00BB–U+00BF, U+00D7, U+00F7, U+0300–U+036F, U+0660–U+0669, U+06F0–U+06F9, U+2000–U+200D, U+2010–U+2BFF, U+3000–U+303F, U+FE00–U+FE6F, U+FEFF, U+FF00–U+FF20, U+FF3B–U+FF40, U+FF5B–U+FF65, U+1F000–U+1FAFF (ASCII and Latin-1 punctuation, digits and symbols, combining marks, Arabic digits, general punctuation and symbols, CJK punctuation, variation selectors, fullwidth punctuation and digits, emoji);
    - *strong right to left*: U+0590–U+08FF (Hebrew, Arabic, Syriac, Thaana, NKo, Samaritan, Mandaic, the Arabic extensions; section 4.1's range), U+200F (RLM), U+FB1D–U+FDFF and U+FE70–U+FEFE (Hebrew and Arabic presentation forms), U+10800–U+10FFF and U+1E800–U+1EFFF (the right-to-left blocks of plane 1, Adlam among them);
    - everything else is strong left to right (U+200E, LRM, included). Nothing is reordered, and a line's box and `x` are the same either way. Platform measurers use the platform's own bidi rules, which can differ on rare characters.
16. **Break widths** (`reportBreaks`). One `Break` per segment end (choice 6), in order, widths from the start of the paragraph in integer units until the one multiply and divide: `widthBefore` without the trailing spaces, `trailingSpace` their width. Spaces never start a line, so a segment of only spaces moves the break before it to its own end (only leading spaces of a paragraph keep a break of their own, width 0). The paragraph's last break is `forced`, at the `\n` or the end of the text; an empty paragraph has just that one, all zero. A line from break `a` (or the paragraph start) to break `b` is `b.widthBefore − (a.widthBefore + a.trailingSpace)` wide, so the same greedy fill over the breaks gives the measurer's lines exactly at size 1000 (a unit test in each language checks this on 300 random texts); at other sizes the arithmetic may differ in the last bit, so the planner re-measures the width it picks.
17. **Fingerprint** stays `merfolk-test-1`: every request without the new fields measures exactly as before.

## The flowchart parser

The parser is a hand-written port of the lexer and grammar in Mermaid 12.2.0's `flow.jison` and `flowDb.ts`, for the milestone 1 subset (header, the five shapes, solid, dotted and thick links with or without a head, edge labels in both forms, chains, `;`, comments) and, from milestone 2, subgraphs and `direction`; from milestone 3, every edge kind (cross and circle ends, marks at both ends, invisible links, edge ids and edge data) and node lists. The implementations are `FlowSource.kt`, `FlowLexer.kt`, `FlowParser.kt` and `EdgeData.kt`, and `FlowSource.swift`, `FlowLexer.swift`, `FlowParser.swift` and `EdgeData.swift`, which follow them line by line.

### Choices made where the docs were open

1. **Mermaid's quirks are kept.** jison takes the first matching rule, not the longest, so: `x-->y` at a line start is a link (`x` is an arrow marker) and continues the previous line; `)]` inside a rectangle label is a cylinder end; a link takes the white space around it, newlines included, so `A` newline `--> B` is one edge; a solid edge label `-- text` only ends at a solid link, so `-- a ==> b` newline `c --> d` is one edge from `A` to `d`; `end`, `style`, `graph`, `_self` and similar words cannot be ids, but `default` and `v` can; a space before a shape, an empty label, an unquoted bracket in a label and a comment after a statement are all errors. Fixtures pin each of these.
2. **Preprocessing** follows `mermaid.parse`: line endings become `\n`; frontmatter at the start and `%%{ }%%` directives starting a line are cut out (and reported as unsupported); a line whose first non-blank text is `%%` plus at least one more character is a comment and is removed with its newline (so `%%` alone is a node id, as in Mermaid); leading white space is trimmed; one `\n` is appended. Mermaid's attribute-quote rewriting inside `<tags>`, its `}` white-space trim and its entity encoding are not ported, except that an entity code `#name;` outside a label is an error as it is in Mermaid. Entity codes inside labels stay as written.
3. **Labels** (written in brackets) are trimmed with JavaScript's `trim`, and `<br>`, `<br/>`, `<br />` (any case) become `\n`, which section 4.1 of the native architecture doc assumes. No other HTML is interpreted; merfolk draws text, never HTML. Mermaid's DOMPurify sanitising is not ported. An edge label that is empty after trimming is `null`.
4. **Node redefinition** follows `FlowDB.addVertex`: a later label and shape replace earlier ones; a bare mention changes nothing; order is first mention. A node's `range` is its last definition with a label, or its first mention.
5. **Edge ids** count earlier edges with the same `from` and the same `to` (ordered), so `B --> A` does not count towards `A --> B`. Mermaid's own ids number 0, 2, 3, … (its counter skips 1); merfolk's are 0, 1, 2.
6. **Link length** is kept in the model (Mermaid's `length`, capped at 10) for the layout's minimum rank span. `x-->` and `<---` are plain links, as in Mermaid, because only a matching marker at both ends changes the type.
7. **Strict mode stops at the first error and has no model.** Lenient mode applies a statement only when all of it parses, so a skipped statement leaves nothing behind. It skips to the next `;` or newline the lexer sees at the top level, but a broken statement never runs past its first line end: if it would (because a newline is inside an unclosed label, string or edge label), it is cut there, marked not complete, and parsing resumes on the next line.
8. **Statement spans** run from the first token to one separator character. `complete` is false for the last statement when the source ends without a separator, and for a statement cut by lenient recovery. A streaming session renders up to the end of the last statement before the first incomplete one, which is the boundary rule in section 7 of the native architecture doc made exact: a newline or `;` inside quotes, brackets, `|…|` or `-- …-->` is not a boundary.
9. **Limits** are checked before a statement is applied, so it is applied whole or not at all. The edge limit matches Mermaid's `maxEdges` (the 501st edge is the error). The node limit is merfolk's own. The source-length limit is checked before preprocessing, on the original UTF-16 length. `Limits` rejects a negative value when it is made (Kotlin's constructor throws `IllegalArgumentException`, Swift's initializer throws `InvalidLimits`, with the same message); zero is allowed and nothing fits. Fixture `limits` must therefore not be negative.
10. **Header forms** `graph <`, `>`, `^` and `v` are accepted as RL, LR, BT and TB, as Mermaid's `setDirection` does. `flowchart-elk` and direction `BR` are reported as unsupported (lenient mode reads them as `flowchart` and TB).
11. **Source quoted in a message** is cut at 24 UTF-16 units (with `…` when cut), moved back by one unit when the cut would split a surrogate pair, so a message never holds a lone surrogate.
12. **Ids are compared by UTF-16 code units**, as JavaScript and Kotlin compare strings. Swift's `String ==` treats canonically equivalent strings as equal (U+F900 and U+8C48, or a Hangul syllable and its jamo, are all letters Mermaid accepts in ids), so the Swift parser keys nodes and edges by `[UInt16]`.
13. **No traps in Swift.** Swift cannot catch an out-of-range index, so the Swift lexer and parser read every input-derived index through checked access. An index that would make Kotlin throw sets a fault flag instead, and `Merfolk.parse` reports it as `MF9001`, as Kotlin's entry point does for an exception.
14. **`.` in dotted and `=` in thick edge labels.** flow.jison writes the label text rules as `[^=]|=(?!=)` and `[^\.]|\.(?!-)`, but Mermaid 12.2.0's compiled lexer has `=(?!)` and `\.(?!)`, which never match: any `.` in an unquoted dotted label and any `=` in an unquoted thick one is a lexical error there. Strict mode follows the compiled rules (`MF1004` at that character). Lenient mode, which the views use, follows the rules as written, so `A -. v1.2 .-> B` draws with the label `v1.2`, and warns with `MF2005`. A quoted label is fine in both.
15. **Edge marks.** Mermaid's `destructLink` gives each link a type; merfolk keeps the mark at each end: `--x` and `--o` a cross or a circle at `to`, `x--x`, `o--o` and `<-->` (and their dotted and thick forms, and `x-- text --x` and the like) the same mark at both ends. A mark at only the start (`x-->`, `<---`, `o--x`) is not one: only a matching mark at both ends changes the type, so these are plain links of length 2, as in Mermaid (choice 6). An invisible link (`~~~`, length = tildes − 2, capped at 10) has no marks, as Mermaid's `getData` gives it none. An edge label whose two ends do not match (`x-- a -->`, `<-- a ---`) is `MF2003`: Mermaid stores the type `INVALID` and draws a plain arrow, by accident of its code.
16. **Node lists.** `A & B --> C & D` follows Mermaid's grammar (`node spaceList AMP spaceList styledVertex`): spaces on both sides of `&` (`A &B` and a line break after `&` are `MF1003`, as Mermaid rejects them; `A&B` is one id, since `&` is an id character). Each link joins every node of the list before it to every node of the list after it, sources outer and targets inner, in Mermaid's order; a node list can stand on either side of each link of a chain. Each edge's `range` runs from its own source node to its own target node, and its `elementId` counts as any other edge's. The edge limit counts the edges a statement would make without making them, and names the first edge past it. A link with an `MF2005` label warns once, not once per edge.
17. **Edge ids.** `A e1@--> B` (Mermaid's `LINK_ID`: any text up to the last `@` before a link, so `a@b@-->` gives `ab@` once Mermaid's `replace('@', '')` removes the first `@`) sets the edge's `userId` (and so its `mermaidId`), as Mermaid's `addSingleLink` does: only when no earlier edge has that id (Mermaid's own `L_A_B_0` ids included), and in a node list only on the edge from the last source to the first target, both compared by id. `elementId` stays `edge:A->B#n`, so element ids never depend on the order ids are given in. An edge id not followed by a link is `MF1003`.
18. **Edge data.** A statement that is a single id with shape data (`e1@{ animate: true }`), where the id is an edge's (as the source gave it, or Mermaid's `L_A_B_0`), gives that edge Mermaid's edge data and makes no node: `animate` (JavaScript's truthiness of the value), `animation` and `curve` (the value's text, as JavaScript's `String()` writes it, when truthy, else none), which is what Mermaid's renderer reads (`FlowDB` keeps the values as js-yaml gave them: `animate: yes` is the string `"yes"`, `edge-data-values`); later data wins key by key, other keys are ignored, as in Mermaid. Mermaid reads the text with js-yaml; `EdgeData` reads `key: value` entries on one line or one per line with the same indentation, values that are plain words, whole numbers of at most 15 digits (longer ones JavaScript writes back in other digits) or quoted strings without escapes; anything else is `MF2004` (strict mode never accepts what js-yaml might reject), an unclosed `@{` is `MF1005`. The data is read as shape data is (choice 22) up to the YAML: what js-yaml surely rejects is `MF1007` there too. Edge data on a vertex other than a statement's first, or followed by more of the statement, is `MF2003` (choice 19). Nothing animates yet; `curve` reaches the scene (layout choice 10).
19. **Ids that an edge has.** Mermaid's `addVertex` makes no node for an id an edge already has (`A --> B` then `L_A_B_0` alone adds nothing). merfolk follows that, but an edge to or from such an id, which Mermaid keeps with no node at its end, is `MF2003`, as is edge data followed by a link. A vertex Mermaid makes no node for is not listed in its subgraph either (Mermaid lists it), and still counts towards the node limit.
20. **Lenient recovery and node lists.** The memo of failed statements (the quadratic guard of choice 7) is not used for a statement's first vertex, since what may follow it (edge data) depends on its being first; a later vertex parses the same way whatever came before it.
21. **Bracket shapes** are all of flow.jison's `vertex` rules: `[[ ]]` subroutine, `[( )]` cylinder, `((( )))` double circle, `(- -)` ellipse (Mermaid 12.2.0 parses it but cannot draw it, its issue 5976; merfolk draws Pele's ellipse), `> ]` odd, `{{ }}` hexagon, `[/ /]` lean right, `[\ \]` lean left, `[/ \]` trapezoid, `[\ /]` inverted trapezoid, and `[|field:value|text]`, a rectangle (Mermaid keeps the field as a `borders` property, which merfolk does not draw). A trapezoid or ellipse label is several text tokens, as Mermaid lexes them (in `[/` a `/` or `\` not before `]` is a token of its own; in `(-` every character is), and Mermaid's trapezoid end `[\\(?=\]][\]]` is kept, so `(]`, `?]`, `=]` and `]]` also end a `[/` or `[\` label (fixture `flowchart-shapes/bracket-labels`).
22. **Shape data** (`A@{ shape: cyl, label: "…" }`, after a node and its bracket shape if any; `A @{` with a space is an error, as in Mermaid). Blocks back to back are joined, as Mermaid's `shapeData` rule joins its tokens, and inside a `"…"` string each line break and the white space after it become `<br/>`. The joined text is YAML as `FlowDB.addVertex` loads it (js-yaml 4, JSON schema): in `{` `}` when it has no line break, as a block mapping when it has. merfolk reads (`ShapeData.kt`) a flow or block mapping of plain, single-quoted and double-quoted scalars (every YAML escape; an escape that writes half a surrogate pair, which js-yaml keeps, becomes U+FFFD, since a Swift string cannot hold it), and literal and folded block scalars with their chomping and indentation indicators, with comments; keys are names (a letter or `_`, then letters, digits, `_` and `-`) or quoted. Plain values resolve as the JSON schema does (`null`, `~`, empty; `true` and `false` in three spellings; decimal numbers); other number forms (hex, `.inf`, `1_000`) are not converted. Anything else, and anything this reader is not sure js-yaml reads the same way (a collection, an anchor, a tag, a plain scalar over two lines, an entry indented differently), is `MF2004`; what js-yaml surely rejects is `MF1007`. Then `addVertex`'s rules in its order, each only for a truthy value (JavaScript's truthiness: not empty, 0, `false` or null): `shape` must be a name in Mermaid's map (`MF1006`); `label` replaces the label as written (not trimmed; `<br>` becomes `\n`) and is Markdown unless `labelType` is `text` or `string` (a later bracket label is plain again); `icon`, `img`, `form`, `pos`, `constraint`, `w` and `h` go to the node's `asset`, each kept until a later block sets it (a `w` or `h` too large for a double, Infinity to Mermaid and `null` in its recorded database, is left unset); an icon or image clears a label that is still the node's id when the block's own label is missing or blank. A value merfolk cannot use (a number as a label or icon, a `w` that is not a number) is `MF2004`. Other keys are read and ignored. Data on a subgraph that is already closed goes to the subgraph and only its YAML is checked (Mermaid's `view: collapsed` is accepted; the subgraph is still drawn open). The data is read as soon as it is parsed, so its error comes before anything later on the line, as Mermaid's reduction throws there. A node's `range` covers the shape data of its last definition. Data on an edge's id (`L_A_B_0@{ animate: true }`) is edge data (choice 18); FlowDB.addVertex checks a subgraph's id first, so data on an id that is both goes to the subgraph.
23. **Markdown labels** from shape data are drawn as plain text for now; the model keeps Mermaid's text exactly, so a literal block scalar's final line break is part of the label (fixture `flowchart-shapes/block-forms`).

### Subgraphs

`subgraph` … `end` follows Mermaid 12.2.0's grammar (`subgraph SPACE textNoTags SQS text SQE separator document end`, `subgraph SPACE textNoTags separator document end`, `subgraph separator document end`) and `FlowDB.addSubGraph`; the `flowchart-subgraph` fixtures pin each rule against Mermaid's database. Choices and the Mermaid behaviour kept:

1. **Statements.** Mermaid's grammar makes a whole block one statement. Here the `subgraph` line, each statement inside it and the `end` are statements of their own (kinds `subgraph`, `graph` and so on, `end`), so lenient mode skips one bad line inside a block alone, and a stream draws a block's contents as they arrive. `end` needs no separator (Mermaid's `end\b\s*` takes the white space after it, newlines too), so `end A --> B` is two statements; its span is `end` plus one white-space or `;` character, and it is complete once any character after `end` is in the source (before that, more text could make it a node id such as `endpoint`).
2. **Ids and titles.** With brackets, the id is the text before them, trimmed (so `subgraph A B[T]` has the id `A B`), and the title the label inside. Without, the text is the title and also the id, unless it holds white space: then Mermaid makes the id up, `subGraph` + the number of blocks closed before this one (inner blocks close first). A trailing space counts, so `subgraph A ` (with a space) gets a made-up id and the title `A`; spaces between `subgraph` and the id do not. A quoted title without spaces is the id. Titles are cleaned as labels are (choice 3). The id text is any of Mermaid's `textNoTags` tokens (numbers, words, keywords such as `style`, `v` and `graph`, `-`, `:`, `&`, `*`, `#`), optionally after one string; a comma, `default`, a link, `|` or text after the title is an error, as in Mermaid. A bare `subgraph` passes Mermaid's grammar but makes `addSubGraph` throw, so it is rejected (`MF1003`).
3. **Membership.** A block lists every node its own statements mention and the id of each block nested in it, in order of first mention (a nested block counts at its `subgraph` line). At `end` it claims each listed id no cluster has claimed before, except its own id: an inner block, which closes first, takes a node away from the outer one whatever the order of mention; a node listed in two separate blocks stays in the first one to close; a node first mentioned outside any block and later inside one is in it. Mermaid lists each chain backwards (`a --> b` gives `[b, a]`); `children` uses source order instead. Mermaid also lists a stray `;` inside a block as a member; it names no node and is left out.
4. **Same id.** A block whose id is a cluster's already adds its claimed ids to that cluster; the first block's title, direction and range stay. A made-up id can equal a written one (`subgraph "a b"` and then `subgraph subGraph0`), and the two are then one cluster, as in Mermaid.
5. **Node and cluster ids.** A cluster and a node with the same id are the cluster: the node is left out of the model, its label is not used, and edges to or from that id go to the cluster (Mermaid's `getData` puts the cluster in the node's place). This is how edges to a subgraph are written.
6. **Moved by id.** A cluster claimed by another one (it is listed there, because a block mentions its id, or nests a block with its id) is inside it, even when it was defined elsewhere, before or after: `subgraph P` … `S` … `end` then `subgraph S` … `end` puts `S` inside `P`. Parent links are made at each `end`: first each claimed id that is a cluster goes inside this one, in order; then a new cluster goes inside the cluster that claimed its id before, if any.
7. **Direction.** The last `direction` statement directly inside a block is its cluster's direction (`TD` is `TB`; none is `null`); a later block with the same id does not change it, and one at the top level does nothing, as in Mermaid. Mermaid's lexer rule is `.*direction\s+(TB|BT|RL|LR|TD)[^\n]*`, so a line with `direction LR` anywhere in it is a direction statement and nothing else on it counts, even `A --> B direction LR` or `A[set direction TB]` (kept).
8. **Unclosed and stray.** A block with no `end` is `MF1005` (Mermaid rejects it). Lenient mode keeps the statements inside it but makes no cluster for it, or for the blocks around it, which are unclosed too; one warning each, outermost first. An `end` with no open block is `MF1003`, skipped alone. A bad `subgraph` line (lenient mode) still opens a block that its `end` closes, so that `end` does not close the block around it; that block makes no cluster, and what it lists goes to the block around it.
9. **Loops.** Two subgraphs can list each other by id (`subgraph A` … `B` … `end`, `subgraph B` … `A` … `end`), or a subgraph can name the one around it. Mermaid's parse accepts this, but its layout throws (graphlib: "would create a cycle"). merfolk leaves out the link that would close the loop, in the order of choice 6, and warns with `MF2006` in both modes; the model keeps the rest, and strict mode accepts, as Mermaid's parse does.
10. **Limits.** `maxSubgraphDepth` (default 64, the native architecture doc's section 10) bounds the nesting of clusters, a top-level one at depth 1: a `subgraph` line that would open a block deeper than that, or an `end` whose parent links would put a cluster deeper (choice 6 can nest clusters beyond their blocks), is `MF3007`. `maxSubgraphs` (default 1,000) bounds distinct clusters: the `end` that would make one more is `MF3008`; a block that adds to an existing cluster does not count. Both stop parsing like `MF3002`, with the statement not applied. Because every parent link is checked against the depth limit when it is made, the parser's walks up a parent chain take at most that many steps, and the model's parent chains are never deeper. The parser keeps open blocks on an explicit stack; nothing recurses on input depth.

## Layout, theme and scene

Flowcharts are laid out with the Pele port (`layout/pele/`, Pele 3a2f075; see `docs/research/2026-11-21-pele-kotlin-port.md`) through `LayoutFlowchart.kt`, merfolk's version of the layout half of Pele's flowchart renderer (`src/diagrams/flowchart/render.ts`). The measure step and planner slot are `Planner.kt`, the theme `Theme.kt`, the scene `Scene.kt` and `SceneBuilder.kt`, hit testing `HitTest.kt`. The Swift files (`LayoutFlowchart.swift` and the rest, with the Pele port in `Layout/Pele/`) follow the Kotlin ones line by line, with `package` access as the Swift side of Kotlin's `@MerfolkInternal` tier. `tools/check-float-ops.sh` (run in CI) fails if any of these files calls a transcendental function or a fused multiply-add, or if a name is missing in either language; only `+ - * /`, `sqrt` (`squareRoot()` in Swift), `abs`, `floor`, `ceil`, `min` and `max` are allowed. The layout unit tests (`LayoutTest`) run 200 random flowcharts (seed 20261116) and 200 random flowcharts with subgraphs (seed 20261121) through the invariants; the Swift twin (`LayoutTests`) checks the same sources, from a port of Kotlin's `Random`, and pins their total length.

### Choices made where the docs were open

1. **Measure step.** One batch: node labels in node order, then edge labels in edge order, then cluster titles in cluster order, one request per distinct (text, wrap width), at the theme's font size (14). Node labels wrap at 120 and edge labels at 200, as Mermaid 12.2.0 does (`flowchart.wrappingWidth` is 120 in 12.2.0; edge labels use `createText`'s default 200); cluster titles do not wrap (Pele gives them the room they need; an empty title is not measured). The measurer is called once, and not at all for an empty batch. If it throws, returns the wrong count or a size that is not finite, at least 0 and at most 10⁶, every label is measured with the test measurer instead and `report.measurerFallback` is true (there is no diagnostic code for this yet). The planner slot applies no adaptations yet.
2. **Node sizes** follow Mermaid 12.2.0's neo shape code, with the label box at least 120 wide (`flowchart.minNodeWidth`) except in circles: rectangle label + 16 × 12 each side; round label + 15 each side, radius 12; stadium height label + 24 and width `max(w + h/4 + 40, 1.5h, w + 40 + h − √(h² − labelHeight²))`, radius h/2 (Mermaid's 49-point arc is an exact circle here); diamond a square of side (w + 15) + (labelHeight + 15); circle radius √(w² + h²)/2 + 16 on the unwidened label. The other shapes (`NodeShapes.kt`) follow their Mermaid shape file under neo, the label box widened to 120 unless the label is empty, most padding by `flowchart.padding` (15, `ThemeMetrics.nodePadding`); each shape's code names its file. On 2026-11-21 every shape name was drawn by Mermaid (jsdom, a 120 × 16 label) and by merfolk: the sizes and label places agree to 0.1 except the curly braces (merfolk's are quarter circles; the boxes match), `state` (Mermaid's is NaN wide in a flowchart, its rectangle options lacking padding; merfolk pads it as a rectangle, corners 3) and the icons and images (no icon is fetched). Curves are cubic: an SVG arc in pieces of at most a quarter turn by half-angle formulas, Mermaid's polygon arcs as exact arcs, its sine waves as cubic pieces a tenth of a cycle long from precomputed sines. Only the sizes are merfolk's; everything below follows Pele.
3. **The layout's graph** is built as Pele's flowchart renderer builds it. Its nodes are the clusters, last closed first (outer before inner), then the nodes in model order; `seq` (declaration order) is that index, and a cluster takes the smallest of its members' in the layout. Each node's parent is its innermost cluster. A cluster gets padding 20 on the sides and bottom, and above its contents its title's height + 16 (20 without a title); it is at least its title's width + 28 wide. Edges are the model's, to nodes or clusters, with their link lengths; an edge label takes the measured label + 12 across and + 4 along. Each cluster's direction is its own `direction`, but a cluster an edge crosses (one end inside, one outside) loses it and takes its parent's (Mermaid's rule, Pele's `inheritCrossedDirections`). How much of a side edges may spread along is Pele's shape span for merfolk's shapes, on the drawn size: rectangle and round side − 24; stadium w − h (or 0.6 h across); diamond and circle 0.6 × side; clusters unlimited. The other shapes take Pele's span for the same shape where Pele has one (`NodeGeometry.spanDown` and `spanAcross`); those Pele gives none, and those it lacks (icons, images, the anchor), keep their edges at the middle. Spacing is Pele's flowchart default: 40 between nodes in a rank, 48 between ranks, 16 between edges, 20 between edges through a cluster's border; the room for an arrowhead (`headRoom`) is merfolk's arrowhead length, 10.5.
4. **Self-loops** are left out of the layout, as Pele does: the node's layout box grows across the flow by 2 × (26 + the label's width + 12, or height + 8 when the flow runs across) per loop, and the loop is Pele's `loopPath` beside the drawn shape: out of the right side and back (below, when the flow runs across), each further loop on the node 8 further out and 6 wider apart, the label beyond it. A self-loop on a cluster (which Pele does not draw sensibly) uses the cluster's box and does not grow it; the diagram grows to the right and down to hold it.
5. **Route ends** are moved from a node's layout box onto its outline straight in from the side they touch (Pele's `insetRoute`, with merfolk's outlines in `Outline.inset`: the rounded corners, the diamond's edges, the circle), so a route keeps its direction into the node. The other shapes' outlines are polygons (`NodeGeometry.outline`, each curve in 8 pieces): `Outline.inset` takes the outline's crossing nearest the side on the line straight in (the middle's when that line misses the outline), `Outline.clip` the ray's farthest crossing; shapes whose outline is their box, the circles and the choice diamond keep the exact box, ellipse and diamond. A route end on no side, which only an edge between a cluster and something inside it has (Pele draws those centre to centre), is clipped along the ray from the centre (`Outline.clip`); its label goes halfway along what shows, where Pele puts it halfway between the centres. A route end on a cluster's side stays where the route meets the box.
6. **Cluster titles** sit 8 below the cluster's top, at its left (14 in from the edge), unless an edge comes in through the top there: then in the middle or at the right, whichever first keeps 6 clear of every such edge (Pele's `clusterTitleX`). If none does, the title is drawn over the edges on a patch of its cluster's fill, 2 wider than the text on each side (Pele draws a halo around the letters instead).
7. **Layout bounds**: Pele's size plus `diagramPadding` (8) on every side, rounded up to whole points (Pele's `Math.ceil`). The shadow (4) fits inside the padding. Above 100,000 nodes, clusters and edges together the layout fails with `MF3006` from `Merfolk.scene`, checked before measuring; only raised parser limits allow that many. Pele has no other size cap: past 20,000 bend points in one layout it draws the longest edges straight instead.
8. **Theme.** neo-lite's colours are Mermaid 12.2.0's resolved `themeVariables` for `redux-color` and `redux-dark-color` with no overrides, recorded 2026-11-16 with `mermaid.initialize({theme})` and `mermaidAPI.getConfig().themeVariables` under jsdom, colours converted with khroma's `toHex` (for these values the same as the CSS reading the resolver now uses). The flowchart uses `mainBkg` (node fill), `nodeBorder`, `nodeTextColor` (node and edge label text, from Mermaid's `.label text, span` rule), `lineColor` (edges and arrowheads), `edgeLabelBackground`, `titleColor` (cluster titles, Mermaid's `.cluster-label` rule) and the cluster palette (choice 9); `background` is in the palette for views but not drawn. `shadowColor` is merfolk's: black at 6% (Mermaid's) in light, black at 24% in dark. These constant tables stay as a regression check: the theme resolver with no overrides must give them exactly (see "Theme colours" below).

| Token | Light | Dark | Mermaid's value (light / dark) |
|---|---|---|---|
| `background` | `#ffffffff` | `#333333ff` | `#ffffff` / `#333` |
| `mainBkg` | `#ffffffff` | `#111113ff` | `#ffffff` / `#111113` |
| `nodeBorder` | `#28253dff` | `#ffffffff` | `#28253D` / `#FFFFFF` |
| `nodeTextColor` | `#28253dff` | `#e0dfdfff` | `#28253D` / `#e0dfdf` |
| `lineColor` | `#000000ff` | `#ccccccff` | `#000000` / `#cccccc` |
| `edgeLabelBackground` | `#ccccccff` | `#474949ff` | `hsl(-120, 0%, 80%)` / `hsl(180, 1.5873015873%, 28.3529411765%)` |
| `shadowColor` | `#0000000f` | `#0000003d` | flood-opacity 0.06 black / merfolk's choice |
| `titleColor` | `#000000ff` | `#dfe0e0ff` | `#000000` / `rgb(223, 223.67, 224)` |
| `borderColorArray[0]` … `[11]` | Tailwind 400s | the same | `#E879F9`, `#2DD4BF`, `#FB923C`, `#22D3EE`, `#4ADE80`, `#A78BFA`, `#F87171`, `#FACC15`, `#818CF8`, `#A3E635`, `#38BDF8`, `#FB7185` |
| `bkgColorArray[0]` … `[11]` | Tailwind 50s | `#1e1a2eff` each | `#FDF4FF`, `#F0FDFA`, `#FFF7ED`, `#ECFEFF`, `#F0FDF4`, `#F5F3FF`, `#FEF2F2`, `#FEFCE8`, `#EEF2FF`, `#F7FEE7`, `#F0F9FF`, `#FFF1F2` / none |

9. **Cluster colours.** Mermaid 12.2.0 colours each subgraph from the palette (`redux-color` is a colour theme, so `clusters.js` stamps `data-color-id`, and the flowchart styles paint slot k's outline `borderColorArray[k]` and its fill `bkgColorArray[k]`), with k the cluster's declaration index mod 12: a pre-order walk of the cluster tree, top-level clusters and each cluster's children in model order (Mermaid's `flowDb.getData`). `redux-dark-color` has no `bkgColorArray`, so its clusters keep `clusterBkg` (`#1E1A2E`), which the dark palette's fill slots hold so that one token works in both schemes. Mermaid's plain `clusterBkg` and `clusterBorder` are therefore not drawn and not in the palettes.
10. **Geometry.** Stroke 2, thick edges 3.5 (`.edge-thickness-thick`), dotted edges dash 2 gap 2 from the start of the line. Cluster outlines are 1 (Mermaid's `.cluster rect`) with square corners (Mermaid sets no `rx` on clusters) and the same shadow as nodes (neo's drop shadow applies to `.cluster rect` too). Marks are neo's `-margin` markers (Mermaid 12.2.0's `markers.js`), drawn as scene ops in the edge's line group after the line, start mark first, each placed from the route's end on the outline and the way the route runs into the node there: an arrowhead at the end is a filled triangle 10.5 long and 12.8 wide (`pointEnd-margin`, 11.5 × 14 drawn 10.5 long; 12.78 rounded) with the tip on the outline, pointing along the curve's end, the line stopping 4 before the tip (neo's `arrow_point` offset); at the start, 11.5 long and 14 wide (`pointStart-margin`, drawn at scale 1), tip on the outline, line from 4; a circle is a filled ellipse of radius 7 (`circleEnd-margin`, radius 5 at 1.4), its centre 10.15 from the end (9.8 at the start), the line stopping 12.5 short (neo's `arrow_circle` offset); a cross is two strokes 2 wide (2.5 at 0.8) reaching 5.2 along and 5.2 across from a centre 8.16 from the end (8.8 at the start), the line stopping 12.5 short. Mermaid moves an arrowhead's path end 4 off the node (its `markerOffsets`) and circles and crosses not at all; merfolk keeps arrowheads' tips on the outline as before and circles and crosses where Mermaid draws them. All in the light or dark `lineColor`. Edges are Pele's curves: `routePath` turns each route into lines and cubic curves (in the edge's `curve` from edge data: `linear` and the stepped curves as Pele draws them, any other name Pele's curve). Pele steps in the flow's frame: between two points not in line, `step` turns midway along the flow, `stepBefore` at the first point and `stepAfter` at the second; Mermaid applies d3's curves on the screen's axes, which is the same in a left-to-right flowchart but swapped in a top-down one (there d3's `stepAfter` runs across first, along the source's side, and `stepBefore` runs across last, along the target's). Both put the arrowhead of some edges on a node's side, lying along it; merfolk does not: a `stepBefore` out of the route's first point and a `stepAfter` into its last turn as far from the node as the marks on that side reach plus 12 (Pele's stepped corner), or midway if that is nearer, so every stepped edge leaves and meets its nodes along the flow (`edge-curves`). Each path is trimmed at each end by its mark's inset; every edge on one side of a node starts to turn as far from it as the largest mark there reaches plus 6 (Pele's `sideReach`: 10.5 for an arrowhead at the end, 11.5 at the start, 17.15 and 16.8 for circles, 13.36 and 14 for crosses). A self-loop with a start mark leaves room for it, which Pele does not: its start moves the inset towards the curve's first control point, and the mark points back along that line. Where a side is short, Pele lets the starts of edges that leave it side by side share one place, which would draw their start marks on top of each other; merfolk gives the start of an edge with a start mark a place of its own (`End.MARKED` in `PeleLayered`, the one change to Pele's layout, which is Pele's for a diagram without start marks), so the marks are drawn apart where the side has room (`edge-marks-shared-side`). On a side too short even for that they still overlap in part: in `edge-marks`, seven edges leave a side 41.5 high and three start marks are 4.4 apart (Mermaid's dagre spreads ends around the whole outline instead). An invisible link is laid out like any other edge but takes no part in `sideReach` and draws nothing but its label (Mermaid's `edge-thickness-invisible` has no stroke; its label is drawn). The shadow is a fill of the outline offset by (4, 4), drawn just before the shape; edges get none. The corner radius is read by the layout (route ends meet rounded corners) and the arrowhead length too (`headRoom`), so changing either re-runs layout.
11. **Scene.** Draw order: clusters (by depth, outer first, then last closed first), all edge lines, the titles drawn over edges (choice 6), all edge labels, then all nodes. An edge owns up to two groups (line and label), a cluster up to two (box and an over-the-edges title). An edge label is an `edgeLabelBackground` rectangle 8 wider than the measured label and as tall, centred on Pele's label position, then its text. Text lines are centred in the measured box, which is centred on its place. Weight is 400. A text op carries the spans and direction its label was measured with and each line's `rtl`; renderers draw styled runs with the platform fonts and right-to-left lines in that direction, at the measured positions, and never re-wrap. Label spans come from `LabelStyles` (by node and edge index) until the parser reads Markdown labels; cluster titles are plain.
12. **Element table.** Nodes, then edges, then clusters, in model order, except that an invisible link without a label has no element and no draw ops: it is laid out but nothing of it is drawn, hit or read out, so it takes no reading position and the views' summaries do not count it (a labelled one keeps its element, with its label box as bounds and an empty hit polyline). A node's or cluster's `parent` is the element id of the cluster it is directly in. Reading order (`accessibilityOrder`): each cluster is read before what it holds; what is directly in the diagram or a cluster is read in rows along its flow (items whose extents along the flow overlap share a row, which for nodes is a rank), rows first to last in the flow's direction, and within a row left to right (top to bottom when the flow runs across), ties in model order with nodes before clusters; then all edges in model order. Mermaid's SVG gives no reading order of its own (clusters, then edges, then nodes, in DOM order), so this follows the drawing instead. Accessibility labels: a node's label with line breaks as spaces; a cluster's title the same way; an edge's `"<from> to <to>"` (a node's label or a cluster's title), then what its marks say (`", both ways"` for an arrowhead at each end, `", crosses at both ends"`, `", circles at both ends"`, `", ending in a cross"`, `", ending in a circle"`, `", invisible link"`; nothing for an arrowhead at the end or no mark), plus `": <label>"` when it has one (English; hosts can build their own from the ids and the model). No click actions yet (the parser does not support `click`).
13. **Hit testing** (`HitTest.hitTest`, also `Scene.hitTest`): a point and a tolerance in diagram points. Nodes first, then edge label boxes, then edge lines (within half the stroke width of the curve, flattened into 8 straight pieces per curve and reaching the route's end at each end with a mark; an invisible link's line is empty and never hit, its label box is), then clusters, each of the first three taking the nearest within tolerance (inside is nearer than on the outline), ties to the earlier element. Among clusters, one the point is inside beats one it is only near; of those inside the smallest wins (the innermost, since clusters only overlap by nesting), of those near the nearest. Distances are exact for boxes, rounded boxes, circles and polygons; an ellipse that is not a circle uses a scaled estimate (none exist in v1).
14. **Other shapes' drawing** (`NodeGeometry.parts`): the filled outline with its shadow, then outline-only decorations in `nodeBorder` (frame lines, rims, the console's prompt, the browser's bar, stacked sheets, tags), as Mermaid's shape files draw them. The small circle and the fork are filled with `lineColor`, the filled circle and the framed circle's dot with `nodeBorder`; `text` and the braces draw no fill and no shadow; `note` uses the node colours, since the palettes have no note tokens. The label goes where Mermaid's label goes (some sit off centre: the cylinder's 10 lower, the triangle's near its base); shapes Mermaid draws without a label (the small, framed, filled and crossed circles, the fork, the hourglass, the bolt, the choice, the anchor) draw none, though it is measured. The hit shape is the outline polygon, or the exact box, ellipse or diamond. The fork stands upright when the diagram flows across (Mermaid reads the diagram's direction). The odd shape's notch is at most half its width: Mermaid's h / 4 would pass the centre of a node over 4 times taller than wide, which the fuzzers found (fixture `flowchart-shapes/odd-tall`).
15. **Icons and images** (`NodeShapes.assetShape`): merfolk fetches neither, so the icon's or image's place is a placeholder, a box with a cross, 48 square or `max(w, h)` for an icon; framed by `form` as Mermaid frames it (`square`: + 15; `rounded`: + 15, corners 5; `circle`: the diagonal + 40); the label below, or above with `pos: t`, 8 away. An image's size is unknown, so it is taken as square: `w` (at least 120 with a label) by `h`, or `h` by `h` with `constraint: on`. `w` and `h` are drawn clamped to 0 through 10,000 (the model keeps them as written): Mermaid takes any number, but a negative one puts the label outside the node and a huge one cannot be laid out. The node's box is the frame and the label together (Mermaid's outer rectangle), and edges meet that box.
16. **Swift specifics.** Label requests, node ids and cluster ids are compared by UTF-16 code units (and request sizes by bit pattern), as Kotlin's `equals` does, never by Swift's `String ==`. Ranges that may be empty use `stride` (Swift's `a..<b` traps when `a > b`). A Swift `TextMeasurer` cannot throw, so only a wrong count or a bad size triggers the measurer fallback there.

## Theme colours

The resolver is `ThemeResolver.kt` (internal tier); the khroma port is `ThemeColor.kt`; the two theme classes are `ThemeDerivation.kt`. The Swift files of the same names follow them line by line. They are under `tools/check-float-ops.sh` (`Theme*`).

### Choices made where the docs were open

1. **What is ported.** From khroma 2.1.0 (MIT): its parser (hex, `rgb()`, `hsl()`, keywords), `adjust`, `change`, `lighten`, `darken`, `transparentize`, `rgba`, `mix`, `invert` and `isDark` (its `toHex` is replaced by the CSS reading of choice 4); from Mermaid 12.2.0: `mkBorder` and every colour line of `theme-redux-color.js` and `theme-redux-dark-color.js`, in their order, bugs included. Not ported: `contrast` and `luminance` as numbers (nothing in the redux themes uses them), and the other Mermaid themes.
2. **Strings.** Each khroma method returns a string the next one parses again. The port keeps the parse of that string instead: HSL channels rounded to 10 decimals (`round(x * 1e10) / 1e10` with JavaScript's rounding, halves toward +∞), RGB channels the same, hex as whole channels, alpha as printed. JavaScript prints numbers so that they parse back exactly, so this is the same value.
3. **Rounding.** JavaScript's `Math.round(x)` is `floor(x)`, plus 1 when `x - floor(x) ≥ 0.5` (exact for every double), and -0 is taken as 0 (it prints as `0`).
4. **Two readings of a colour.** Mermaid computes with khroma, which re-parses every string it gets, but it hands each variable's final string to the browser's CSS. So inside the derivation a colour is khroma's reading, and a token's `#rrggbbaa` is how CSS Color 4 reads the token's string: `hsl()` by the spec's sample `hslToRgb`, which takes the hue into 0–360 first (khroma's `hsl2rgb` goes wrong below −240°: `hsl(-250, 50%, 50%)` is `#55bf2b` in khroma and `#55bf40` in CSS); hue units in any case (`100GRAD` is 90°, where khroma reads 100°); `rgb()` percentages as `p × 255 / 100` (khroma's `p × 2.55` makes 50% 127.49999999999999); each channel then rounded as above and clamped to 0–255, alpha as `round(a × 255)`. Browsers round in their own ways: jsdom's CSS engine rounds to 8 decimals first and Skia works in single precision, so they can differ from merfolk by one step on a value within about 10⁻⁸ of a half (the fixture recorder compares every token with jsdom's engine: 16 distinct values differ by one step, none by more).
5. **CSS names khroma lacks.** khroma's keyword table has 147 of CSS's 148 names: no `cyan` (it lists `cyanaqua`), `steelblue` or `tomato`. merfolk accepts these three as overrides. Where Mermaid computes with the value, khroma throws: in the derivation (any khroma method on it; which variables those are depends on what else is overridden, so merfolk tracks it as the derivation runs) or in the flowchart's styles (`edgeLabelBackground`, faded with `khroma.channel`, the one such variable in `flowchart/styles.ts`). There merfolk drops the override with `MF4001` and derives again, as many times as needed, so the warnings come in the order Mermaid would throw. Elsewhere (`nodeBorder`, `clusterBkg`, `clusterBorder`, `nodeTextColor`, …) Mermaid only passes the string to CSS, and merfolk draws it. Other CSS syntax khroma does not read (`hwb()`, `lab()`, `rgb(1e-3, 0, 0)`, space-separated numbers without `%` in `hsl()`) is not supported and gives `MF4001`.
6. **`isDark`.** khroma's luminance needs `x^2.4` (`Math.pow`), which the float-ops rule bans. merfolk computes `x² × (x²)^(1/5)`, the fifth root by 48 Newton steps from 1, with `+ - * /` only. Only the threshold matters (luminance rounded to 10 decimals ≥ 0.5). Checked against V8 on 2026-11-21: the same answer for all 16,777,216 8-bit colours (none is closer than 4.3 × 10⁻⁸ to the threshold; the two ways differ by under 5 × 10⁻¹⁶) and for 3,000,000 random fractional ones.
7. **Parsing.** khroma's regular expressions are written out by hand, matching JavaScript exactly: `\s` is JavaScript's white space, `$` is the end of the text, units and `rgb`/`hsl` are case-insensitive, but the hue unit switch is not (`100GRAD` is 100 degrees), and `toLowerCase` turns the Kelvin sign into `k`. Numbers are parsed with the platform's correctly rounded decimal parser. Where merfolk differs: it trims white space first (browsers do; khroma would throw), and a hue khroma turns into NaN (such as `1e400`) is not a colour.
8. **Invalid colours.** An override that is not a colour in khroma's syntax, nor one of the CSS names in choice 5, is ignored with an `MF4001` warning, so the default stays. Names in `ThemeResolver.NON_COLOR_NAMES` (`fontSize`, `fontFamily`, `darkMode` and the other non-colour variables of the redux themes) are skipped without a diagnostic: they are the source hook's to handle. Neither theme sets `darkMode`, and merfolk ignores it, so both derive as Mermaid's light branch (dark-mode `git` colours are darkened, as in Mermaid).
9. **Names.** Arrays are `name[i]` (`borderColorArray[3]`), the `xyChart` object `xyChart.key`. An override of a name the theme does not know is in the table, as Mermaid copies every override. `quadrantPointFill` has no colour unless overridden: Mermaid's operator precedence gives it `hsl(…, NaN%)`. `xyChart.plotColorPalette` is a list, not a colour.
10. **Precedence** (theming doc, section 4): host overrides, then source overrides (source wins), are copied into the theme's seeds; the theme derives the rest; the overrides are applied again. `shadowColor` is merfolk's, black at 6% in light and 24% in dark, unless overridden.
11. **The source hook.** The parser does not read `themeVariables` yet. When it does, it passes them as `ThemeOverride`s with their source ranges as `source`; a host with `sourceTheme = .ignore` passes none.
12. **Views** resolve the host's colours per scheme when the style changes and draw with them; a scene keeps neo-lite's palettes, so a colour change is a repaint, never a new layout.

## Streaming session and size estimate

The session is `StreamingSession.kt` / `StreamingSession.swift` (preview tier); the estimate is `EstimatedSize.kt` / `EstimatedSize.swift`; cancellation and work budgets are `Control.kt` / `Control.swift`.

### Choices made where the docs were open

1. **The cut.** While `isFinal` is false the session draws the source up to `range.end` of the last statement before the first one that is not `complete` (choice 8 of the parser). The incomplete tail is dropped with its diagnostics. Text before the first complete statement (an unfinished header) gives an empty request: no model, the placeholder.
2. **Nothing changed** means the cut text is the same string as the last request's. Text appended to the previous update with no `\n`, `\r` or `;` in the new part cannot complete a statement, so the session answers `Unchanged` without parsing (unless the previous text ended with `\r`). A unit test checks that this never changes an answer.
3. **Swallowed boundaries hold.** Mermaid's links take the white space around them, newlines included, so `A` then a line `--> B` is one statement and the cut moves back when `-->` arrives. While the new source still starts with the last request's text, a shorter cut is answered `Unchanged`; the render catches up when the merged statement completes. An edit that removes text (the source no longer starts with the last request's text) draws less.
4. **A trailing `\r`** is not a boundary until the next unit arrives, so a CRLF stream does not render each line twice.
5. **Held back**: while streaming, a request's `diagnostics` is empty and `heldBack` is every diagnostic of the cut text's parse (warnings for skipped statements, and errors). A cut text with no model (an internal error) leaves the last request in place. A statement that would go over a limit is never in the cut (the parser stops before it), so the limit error shows only with the final update. The final request carries every diagnostic of the whole source; whether that is an error state is the view's rule (any error, or nothing drawn with diagnostics).
6. **Direction.** The first request of a stream with a model fixes the direction; later requests in the stream draw the source's model with that direction (`directionHeld`) until the final update. In milestone 1 only a rewritten header can flip it; the planner's direction choice (milestone 3) will go through the same hold.
7. **Streams.** A stream ends at an update with `isFinal` true; the next update starts a new one. An exact repeat of the last update is `Unchanged`; a final update after a streaming one always renders once, even with the same text.
8. **Estimate.** Counts and direction only, with neo-lite's metrics: one-line rectangles at the minimum width (152 × 41.5), `1 + (nodes − 1) / 6` nodes side by side, ranks 48 apart plus 17.5 (TB, BT) or 60 (LR, RL) times the share of labelled edges, nodes 40 apart, padding 8 (the spacings are the layout's, so they followed it to Pele's values); fitted to a width by scaling down, never up. Zero when there is nothing to draw.
9. **Subgraphs.** A `subgraph` line and the complete statements inside it are drawn as they arrive; the cluster is drawn once its `end` is complete (subgraph choice 1). Until then the cut text has an unclosed subgraph, so the cut parse keeps its contents without a cluster (subgraph choice 8) and its `MF1005` is held back. Showing the cluster open instead was rejected: Mermaid numbers made-up ids in closing order, so an open outer block drawn as closed would take `subGraph0` and lose it to an inner block that closes first. Closing order never changes as a stream grows, so no id is renumbered and ids only grow, with one exception from subgraph choice 5: a node whose id a later subgraph takes is drawn as that node until the subgraph's `end`, and then as the cluster (`node:S` goes, `cluster:S` comes). The no-parse answer of choice 2 also parses when the new text has a character that is not a word character right after `end`, since that can complete an `end` without a separator.
10. **Swift specifics.** The session compares, measures and cuts text by UTF-16 code units, on `[UInt16]` copies, never by Swift's `String ==` or `count`. `StreamStep` is an enum (`.unchanged`, `.render(request)`) and `StreamRequest` a value type. `Control(isCancelled:)` takes a `@Sendable` closure, so a view passes `{ Task.isCancelled }`; `cancel()` and the counters sit behind a lock, so any thread may call or read them. Work units are `Int` (Kotlin's `Long`) and match Kotlin's on every corpus source.

## Not here yet

Section 6.1 of the doc also lists `test-measurer.md` (the normative copy of section 4.1), `serialisation.md` and `schemas/`. For now the rules live in this file; they move out when the corpus grows. The doc names `swift run regen-fixtures` for Swift regeneration; an executable target cannot use test code, so the Swift regenerator is the environment variable above.
