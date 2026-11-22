# Mermaid oracle

Records what `mermaid@12.2.0` does with a flowchart source, so merfolk can be checked against it: `mermaid.parse`'s verdict, and a projection of Mermaid's flowchart database (`FlowDB`). It also harvests flowchart sources from Mermaid's repository and writes them into the conformance corpus as `conformance/fixtures/mermaid-flowchart/` (see [conformance/README.md](../../conformance/README.md), "The Mermaid oracle").

- **Date**: 2026-11-21T19:05-08:00

Mermaid and jsdom are never installed in the repo. `package.json` and `package-lock.json` here pin them; install them in a scratch directory and pass that directory with `--modules`:

```sh
SCRATCH=/some/scratch/oracle-node
mkdir -p $SCRATCH && cp tools/oracle/package.json tools/oracle/package-lock.json $SCRATCH/
(cd $SCRATCH && npm ci --ignore-scripts)
```

## Scripts

| Script | What it does |
|---|---|
| `node record.mjs --modules $SCRATCH [--max-edges n] [--svg <dir>] a.mmd ...` | One JSON line per file: `{file, verdict, diagramType, error, db}` with the full projection. `--svg` also renders each accepted source to `<dir>/<name>.svg` (a fixture's `source.mmd` takes its directory's name), for looking at only: keep it out of the repo. |
| `node harvest.mjs --mermaid <checkout> [--pele <flowchart-docs.json>] --work <scratch> --out harvest.json` | Collects and de-duplicates flowchart sources (below). |
| `node write-corpus.mjs --modules $SCRATCH --harvest harvest.json --corpus conformance` | Writes `fixtures/mermaid-flowchart/<name>/` (`source.mmd`, `fixture.json`, `mermaid-db.json`), keeps the `pendingIn`, `pendingReason` and `mermaidException` already there, and removes fixtures no longer harvested. |
| `node verify.mjs --modules $SCRATCH --corpus conformance` | Re-records every fixture that has a `mermaid` verdict (all families, with the fixture's `maxEdges`) and fails if a verdict or a `mermaid-db.json` changed. |

After `write-corpus.mjs`, run both regenerators (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, then `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`): they set `pendingIn` and `pendingReason` from what fails.

## How Mermaid is run

Node 24, a jsdom window installed as `globalThis.window` and `document` (DOMPurify needs one), then the `mermaid.core.mjs` build. For each source: `mermaid.initialize({startOnLoad: false, maxEdges})` (default 500) and `await mermaid.parse(source)`; a thrown error is `reject`. For an accepted flowchart, `mermaid.mermaidAPI.getDiagramFromText(source)` gives the diagram, and its `db` is projected. `getDiagramFromText` preprocesses as `parse` does (frontmatter, directives, comments, entity encoding), and the config `parse` set from the source's frontmatter or directives is still in effect (checked with `flowchart.inheritDir`, which changes subgraph `dir`); the next source's `parse` resets it.

`--svg` renders with `mermaid.render` in the same jsdom window, which has no layout: `getBBox` and friends are stubbed with 8 units per character and 16 high, so the SVG shows structure, not Mermaid's real sizes. For a faithful picture use a browser.

## `mermaid-db.json`

Canonical JSON (keys sorted, two-space indent, final newline). Strings are as `FlowDB` holds them, except that Mermaid's entity placeholders are turned back into the source form (`ﬂ°°35¶ß` → `#35;`, `ﬂ°amp¶ß` → `#amp;`). Labels are after Mermaid's `sanitizeText` (DOMPurify), so `<` in a label can read `&lt;`, and `<br/>` reads `<br>`.

```json
{
  "classDefs": [{"id": "c", "styles": ["fill:#f00"], "textStyles": []}],
  "diagramType": "flowchart-v2",
  "direction": "TB",
  "edges": [{"end": "B", "id": "L_A_B_0", "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "arrow_point"}],
  "subgraphs": [{"dir": null, "id": "s", "labelType": "text", "nodes": ["A"], "title": "s"}],
  "vertices": [{"id": "A", "label": "A", "labelType": "text", "shape": null}]
}
```

| Key | From | Always there |
|---|---|---|
| `diagramType` | `mermaid.parse(...).diagramType`: `flowchart-v2` or `flowchart-elk` | yes |
| `direction` | `getDirection()`: `TB`, `BT`, `LR`, `RL` (Mermaid stores `TD` as `TB`), or `null` | yes |
| `vertices` | `getVertices()` in insertion order: `id`, `label` (`text`), `labelType` (`text`, `string`, `markdown`), `shape` (`type`: `square`, `round`, `stadium`, `diamond`, `circle`, `doublecircle`, `subroutine`, an `@{shape}` name, or `null` for a bare id); and when set: `classes`, `styles`, `dir`, `link`, `linkTarget`, `tooltip` (`getTooltip(id)`), `haveCallback`, `icon`, `img`, `form`, `pos`, `constraint`, `assetWidth`, `assetHeight` | the first four |
| `edges` | `getEdges()` in order: `id` (Mermaid's `L_A_B_0`), `start`, `end`, `type` (`arrow_point`, `arrow_open`, `arrow_cross`, `arrow_circle`, `double_arrow_*`), `stroke` (`normal`, `thick`, `dotted`, `invisible`), `length`, `label` (`""` for none), `labelType`; and when set: `classes`, `style`, `interpolate`, `animate`, `animation` (these three as `FlowDB` holds them, which is whatever edge data gave: a string, a boolean, a number, even a list; `animate: yes` is the string `"yes"`, `animation: 0` the number 0), `isUserDefinedId` | the first eight |
| `subgraphs` | `getSubGraphs()`: `id`, `title`, `labelType`, `nodes`, `dir` (or `null`); `classes` when set | yes (may be empty) |
| `classDefs` | `getClasses()` in insertion order: `id`, `styles`, `textStyles` | yes (may be empty) |
| `edgeDefaults` | `linkStyle default`: `{interpolate, style}` | only when set |
| `accTitle`, `accDescr`, `title` | the common accessibility and title fields | only when set |

A key that is "when set" is left out when it is `null`, `false` or empty. Click callbacks are recorded under Mermaid's default `securityLevel: 'strict'`, where `haveCallback` stays false. `record.mjs` prints the full projection with every key.

## What is harvested

From the Mermaid checkout at tag `mermaid@12.2.0` (commit `1fb7869`), every source whose first word, after frontmatter, directives and comments, is `graph` or `flowchart`:

1. every `.mmd` under `e2e/` (the 400 under `e2e/diagrams/flowchart/`, plus the flowcharts under `e2e/platform/dev-diagrams/` and other families' folders). Their frontmatter is test metadata (`description`, `tags`) and render config (`layout`, `look`, `theme`), so it is removed and the YAML description's first sentence becomes the fixture's description;
2. ```` ```mermaid ````, `mermaid-example` and `mermaid-nocode` blocks in `packages/mermaid/src/docs/**/*.md`, as written (frontmatter kept);
3. `<pre class="mermaid">` blocks in `demos/*.html` and `e2e/platform/**/*.html`, entity-decoded and dedented;
4. every string given to `flow.parser.parse` by `packages/mermaid/src/diagrams/flowchart/parser/*.spec.js`. Each spec is run with its imports replaced by stubs that record the strings; `describe`, `it`, `it.each` and `it.skip` bodies all run, and `expect(fn)` calls `fn`, so `toThrow` cases are recorded too;
5. with `--pele`, Pele's `tests/corpus/flowchart-docs.json` (obsidianmd/pele at `3a2f075`, MIT). All 114 entries are copies of Mermaid's docs examples, so none survive de-duplication.

Sources over 20,000 UTF-16 units are left out (the 15 performance flowcharts under `e2e/platform/dev-diagrams/performance/` and the skipped 47,917-edge parser test). The same text (ignoring line-ending style and trailing white space) is one fixture, named after its first origin in the order above; the others are listed in `alsoFrom`. On 2026-11-21: 1,836 sources, 1,500 distinct (228 from the flowchart e2e folders, 93 other e2e, 140 docs, 118 demo and platform pages, 921 parser tests); Mermaid accepts 1,473 and rejects 27.

Fixture names: `e2e-<path>`, `docs-<page>-<block>`, `demo-<page>-<block>`, `platform-<page>-<block>`, `spec-<spec file>-<call>`, lowercase with hyphens, at most 90 characters.
