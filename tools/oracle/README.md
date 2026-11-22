# Mermaid oracle

Records what `mermaid@12.2.0` does with a source, so merfolk can be checked against it: `mermaid.parse`'s verdict, and for the diagram families merfolk has (flowchart, sequence, state, class, ER, pie, Gantt, mindmap, timeline), a projection of Mermaid's database for that family (`FlowDB`, `SequenceDB`, `StateDB`, `ClassDB`, `ErDB`, `PieDB`, `ganttDb`, `MindmapDB`, the timeline DB). It also harvests each family's sources from Mermaid's repository and writes them into the conformance corpus as `conformance/fixtures/mermaid-<family>/` (see [conformance/README.md](../../conformance/README.md), "The Mermaid oracle").

- **Date**: 2026-11-21T19:05-08:00
- **Revised**: 2026-11-22T10:30-08:00 (pie charts: the `pie` projection (`PieDB`), the parser package's own pie tests harvested, the `mermaid-pie` corpus)
- **Revised**: 2026-11-22T03:40-08:00 (diagram families: `families.mjs` with a projection for sequence, state, class and ER diagrams and Mermaid's detector order; `--family` for `harvest.mjs` and `write-corpus.mjs`; jsdom gets `Option` and `CSS.supports`; corpora `mermaid-sequence`, `mermaid-state`, `mermaid-class`, `mermaid-er`)
- **Revised**: 2026-11-22T08:40-08:00 (Gantt charts: the `gantt` projection, recorded in a fresh process with `TZ=UTC` and a fixed clock (`isolated.mjs`); the harvest writes the gantt database spec's calls back as sources; corpus `mermaid-gantt`)
- **Revised**: 2026-11-22T09:40-08:00 (mindmaps and timelines: projections of `MindmapDB` and the timeline DB, `--family mindmap` and `--family timeline`, corpora `mermaid-mindmap` and `mermaid-timeline`)
- **Revised**: 2026-11-22T10:30-08:00 (git graphs: the `gitgraph` family's projection, its made-up ids renamed; `harvest.mjs` takes a spec file named on its own and records the Langium parser tests' `<diagram>Parse` helpers; corpus `mermaid-gitgraph`)
- **Revised**: 2026-11-22T09:40-08:00 (user journeys and quadrant charts: `journey` and `quadrant` projections, a family's `instrument` hook (the quadrant database's builder keeps what was parsed out of reach, so its `addPoint` and `addClass` calls are recorded); corpora `mermaid-journey` and `mermaid-quadrant`)
- **Revised**: 2026-11-22T12:40-08:00 (kanban boards and requirement diagrams: `kanban` and `requirement` projections (the kanban DB's `getData()` and `getSections()`, the requirement DB's maps); corpora `mermaid-kanban` and `mermaid-requirement`)

Mermaid and jsdom are never installed in the repo. `package.json` and `package-lock.json` here pin them; install them in a scratch directory and pass that directory with `--modules`:

```sh
SCRATCH=/some/scratch/oracle-node
mkdir -p $SCRATCH && cp tools/oracle/package.json tools/oracle/package-lock.json $SCRATCH/
(cd $SCRATCH && npm ci --ignore-scripts)
```

## Scripts

| Script | What it does |
|---|---|
| `node record.mjs --modules $SCRATCH [--max-edges n] [--svg <dir>] a.mmd ...` | One JSON line per file: `{file, verdict, diagramType, family, error, db}` with the full projection (`family` and `db` are null for a diagram type without one). `--svg` also renders each accepted source to `<dir>/<name>.svg` (a fixture's `source.mmd` takes its directory's name), for looking at only: keep it out of the repo. |
| `node harvest.mjs --mermaid <checkout> [--family f] [--pele <flowchart-docs.json>] --work <scratch> --out harvest.json` | Collects and de-duplicates one family's sources (below). `--family` is `flowchart` (the default), `sequence`, `state`, `class`, `er`, `pie`, `gantt`, `mindmap`, `timeline`, `gitgraph`, `journey`, `quadrant`, `kanban` or `requirement`. |
| `node write-corpus.mjs --modules $SCRATCH --harvest harvest.json --corpus conformance [--family f]` | Writes `fixtures/mermaid-<family>/<name>/` (`source.mmd`, `fixture.json`, `mermaid-db.json`), keeps the `pendingIn`, `pendingReason` and `mermaidException` already there, and removes fixtures no longer harvested. A new fixture of a family merfolk does not parse yet (sequence, state, class, ER until each lands) starts pending in both languages with the reason `unsupported-family`. Sources Mermaid detects as another type are skipped. |
| `node verify.mjs --modules $SCRATCH --corpus conformance` | Re-records every fixture that has a `mermaid` verdict (all families, with the fixture's `maxEdges`) and fails if a verdict or a `mermaid-db.json` changed. |

After `write-corpus.mjs`, run both regenerators (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, then `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`): they set `pendingIn` and `pendingReason` from what fails.

## Adding a family

`families.mjs` holds one entry per family: the `diagramType` values `mermaid.parse` gives for it, Mermaid's detector ids for it (for harvesting), the folders of its parser unit tests, `project(db, diagramType)` (the full projection, every key) and `compact(projection)` (what `mermaid-db.json` holds: default values left out), and optionally `instrument(db)`, which `record` calls once, the first time it meets the family, before the parse it projects (for a database whose getters do not reach what was parsed: the quadrant chart's). A family agent who needs a field the projection lacks adds it there, re-runs `write-corpus.mjs` for the family (it keeps the markers), runs `verify.mjs`, and reviews the `mermaid-db.json` diff; the runners compare the database with the model in `<Family>Conformance.kt` and `.swift` (`compareDb`).

## How Mermaid is run

Node 24, a jsdom window installed as `globalThis.window` and `document` (DOMPurify needs one), then the `mermaid.core.mjs` build. For each source: `mermaid.initialize({startOnLoad: false, maxEdges})` (default 500) and `await mermaid.parse(source)`; a thrown error is `reject`. For an accepted flowchart, `mermaid.mermaidAPI.getDiagramFromText(source)` gives the diagram, and its `db` is projected. `getDiagramFromText` preprocesses as `parse` does (frontmatter, directives, comments, entity encoding), and the config `parse` set from the source's frontmatter or directives is still in effect (checked with `flowchart.inheritDir`, which changes subgraph `dir`); the next source's `parse` resets it.

jsdom lacks two things a browser has that Mermaid's parsers use: `Option` (the sequence diagram's box colour check falls back to `new Option().style`) is installed as a global, and `window.CSS.supports`, which that check prefers, answers whether jsdom's CSS parser reads the value for the property. Without it jsdom's fallback turns away `box Aqua Group`'s colour, because jsdom writes `Aqua` back as `aqua`, where a browser keeps the colour. Flowchart parsing uses neither; every recorded flowchart verdict and database stayed the same.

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

## The other families' `mermaid-db.json`

Canonical JSON as for flowcharts; strings after Mermaid's entity placeholders are turned back; a key whose value is `null`, `false`, empty (`""` is kept), `{}` or `[]` is left out, except the keys each family always keeps (below), at any depth. Every projection has `diagramType`, and `accTitle`, `accDescr` and `title` (the DB's `getDiagramTitle()`, set by a `title` statement; `getDiagramFromText` does not pass the frontmatter title) when set. `record.mjs` prints the full projection.

| Family | Keys | Always kept |
|---|---|---|
| sequence (`SequenceDB`) | `actors`: in declaration order, `id` (the map key), `name`, `description` (the alias), `type` (`participant`, `actor`, `boundary`, `control`, `entity`, `database`, `collections`, `queue`), `wrap`, `links`, `properties`, `box` (index into `boxes`), `created` and `destroyed` (the message index from `getCreatedActors()`, `getDestroyedActors()`). `boxes`: `name`, `fill`, `wrap`, `actorKeys`. `messages`: every entry of `getMessages()` in order, which holds the messages and everything else: `id`, `type` by `LINETYPE` name (`SOLID`, `DOTTED`, `SOLID_CROSS`, `DOTTED_CROSS`, `SOLID_OPEN`, `DOTTED_OPEN`, `SOLID_POINT`, `DOTTED_POINT`, `BIDIRECTIONAL_SOLID`, `BIDIRECTIONAL_DOTTED`, the half-arrow types, `CENTRAL_CONNECTION*`; `NOTE`; `LOOP_START`/`END`, `ALT_START`/`ELSE`/`END`, `OPT_*`, `PAR_START`/`AND`/`END`, `PAR_OVER_START`, `CRITICAL_START`/`OPTION`/`END`, `BREAK_*`, `RECT_START` (its colour is the message)/`END`; `ACTIVE_START`, `ACTIVE_END`; `AUTONUMBER`, whose message is `{start, step, visible}`), `from`, `to`, `message`, `wrap`, `activate` (`+`/`-` on a message), `placement` by `PLACEMENT` name (`LEFTOF`, `RIGHTOF`, `OVER`), `centralConnection` (left out when 0). `sequenceNumbersEnabled`. | `actors`, `boxes`, `messages`, `id`, `type`, `name`, `description`, `fill`, `actorKeys` |
| state (`StateDB`) | What `getData()` hands the renderer. `nodes` in its order: `id`, `label`, `shape` (`rect`, `rectWithTitle`, `stateStart`, `stateEnd`, `fork`, `join`, `choice`, `roundedWithTitle` for a composite state, `divider` for a concurrency region, `note`, `noteGroup`), `description` (the extra description lines), `type` (`group`, `node`, …), `isGroup`, `parentId`, `dir`, `position` (a note's `left of`/`right of`), `cssClasses` (split at white space), `cssStyles`. `edges`: `id`, `start`, `end`, `label`, `arrowTypeEnd`, `classes`, `pattern` (`dashed` for a note's link). `classDefs` (`getClasses()`), `links` (`click`: `id`, `url`, `tooltip` as written), `direction`. Made-up ids are renumbered so the file is stable: `id-<random>-<n>` (a region) becomes `generated-<k>` and `divider-id-<n>` (a counter Mermaid never resets) `divider-<k>`, in order of first appearance, inside other ids and labels too. | `nodes`, `edges`, `classDefs`, `direction`, `id`, `shape`, `label`, `start`, `end` |
| class (`ClassDB`) | `classes` in order: `id`, `type` (the generic, `Shape~T~` gives `T`), `label`, `text`, `cssClasses`, `members` and `methods` (each `id`, `memberType`, `visibility`, `classifier` (`$`, `*`), `text`, `parameters`, `returnType`), `annotations`, `styles`, `parent` (the namespace), `link`, `linkTarget`, `tooltip`, `haveCallback`. `relations`: `id1`, `id2`, `type1` and `type2` by `relationType` name (`AGGREGATION`, `EXTENSION`, `COMPOSITION`, `DEPENDENCY`, `LOLLIPOP`) or `none`, `lineType` (`LINE`, `DOTTED_LINE`), `relationTitle1` and `relationTitle2` (the cardinalities, `none` for none), `title`, `style`. `notes` (`id`, `class`, `text`, `parent`), `namespaces` (`id`, `label`, `classes`, `notes`, `children`, `parent`, `explicit`), `interfaces` (lollipops: `id`, `label`, `classId`), `classDefs`, `direction`. The DOM ids Mermaid gives classes count across parses and are left out. | `classes`, `relations`, `direction`, `id`, `label`, `id1`, `id2`, `type1`, `type2`, `lineType` |
| pie (`PieDB`) | `sections` in insertion order (a label given twice keeps its first value, as `addSection` does): `label` (after Langium's string escapes), `value` as JavaScript's `String()` writes it (what `showData` prints: `-0` is `0`, a number past the largest double `Infinity`). `showData`. The renderer's `pie:` settings are not in the database. | `sections`, `label`, `value` |
| Gantt (`ganttDb`) | The settings: `dateFormat` (as written, with the white space after `dateFormat `), `axisFormat`, `tickInterval`, `todayMarker`, `includes`, `excludes`, `inclusiveEndDates`, `weekday`; `sections`; `links` (each `id` and `url`, after Mermaid's `sanitizeUrl`); and `tasks` as `getTasks()` schedules them for the renderer: `id`, `task` (the label as written), `section`, `startTime`, `endTime` and `renderEndTime` (milliseconds since 1970 in UTC, `"Invalid Date"`, or null for unset), `manualEndTime`, `processed`, the tags `active`, `done`, `crit`, `milestone`, `vert`, `order` and `classes`. When `getTasks()` throws (an invalid date, a first task with no start, a task with more than three fields, excluded days without end), its message is `tasksError` and `tasks` is empty. | `tasks`, `sections`, `dateFormat`, `axisFormat`, `todayMarker`, `weekday`, `id`, `task`, `section`, `startTime`, `endTime`, `order` |
| mindmap (`MindmapDB`) | `nodes`: the tree from `getMindmap()` in preorder (which is source order): `id` (Mermaid's counter), `nodeId`, `descr`, `type` by `nodeType` name (`DEFAULT`, `ROUNDED_RECT`, `RECT`, `CIRCLE`, `CLOUD`, `BANG`, `HEXAGON`), `level` (the indentation less the root's), `parent` (its parent's `id`, `null` for the root), `section` (what `getData()` assigns: the root's branch by index mod 11, or the depth with `mindmap.colorBy: depth`), `icon`, `class`. | `nodes`, `id`, `nodeId`, `descr`, `type`, `level`, `parent` |
| timeline (timeline DB) | `direction` (`LR`, or `TD` from `timeline TD`), `sections` (names in order), `tasks` from `getTasks()`: `section` (the section in force, `""` before the first), `task` (the time period's text) and `events`, all as written (white space before a `:` kept). Task ids count across parses in Mermaid and are left out. `title`, `accTitle` and `accDescr` come from `getCommonDb()`. | `direction`, `sections`, `tasks`, `section`, `task`, `events` |
| journey (`journeyDb`) | `sections` in order; `tasks` as `getTasks()` hands them to the renderer (called once: it appends the tasks again on every call): `task`, `section`, `score` (`Number()` of what was written; NaN as the string `"NaN"`), `people`; `actors` (`getActors()`: everyone named, once, sorted). | `sections`, `tasks`, `actors`, `task`, `section`, `score`, `people` |
| quadrant (`quadrantDb`) | `quadrants` (the four labels, 1 to 4), `xAxisLeft`, `xAxisRight`, `yAxisBottom`, `yAxisTop` (`""` for none; read off the built chart's axis labels, after sanitizeText); `points` in source order (the builder holds them newest first): `text`, `className`, `x`, `y` (`Number()` of the coordinate written), their own `radius`, `color`, `strokeColor`, `strokeWidth` (parseStyles' output); `classDefs` (each name once, first-definition order, last definition's styles). The `addPoint` and `addClass` calls are recorded by `instrument`. | `points`, `quadrants`, the four axis keys, `text`, `x`, `y`, `name` |
| kanban (kanban DB) | `nodes`: what `getData()` hands the renderer, in its order: each column (`isGroup` true) and then every card whose `parentId` is that column's id (a column id given twice lists the cards of both under each); `id`, `label` (after sanitizeText), `level` (the indentation as written), `parentId`, and the card metadata `ticket`, `priority` (as the YAML gave it: a number stays a number), `assigned`, `icon`. `sections` (`getSections()`): the columns as added, with `id`, `label`, `level`, and the `icon` and `cssClasses` that `getData()` leaves out. `config`: `sectionWidth` and `ticketBaseUrl` from the `kanban:` settings. | `nodes`, `sections`, `config`, `id`, `label`, `level`, `isGroup` |
| requirement (`RequirementDB`) | `requirements` in insertion order (a name declared again keeps its first fields): `name`, `type` (`Requirement`, `Functional Requirement`, …), `requirementId`, `text`, `risk` (`Low`, `Medium`, `High`, or `""`), `verifyMethod` (`Analysis`, `Demonstration`, `Inspection`, `Test`, or `""`), `classes` (from `default`), `cssStyles`. `elements`: `name`, `type`, `docRef`, `classes`, `cssStyles`. `relations`: `type`, `src`, `dst`. `classDefs` (`getClasses()`: `id`, `styles`, `textStyles`), `direction`. | `requirements`, `elements`, `relations`, `classDefs`, `direction` and every field of a requirement, element, relationship and classDef |
| ER (`ErDB`) | `entities` in order: `name`, `label`, `alias`, `attributes` (`type`, `name`, `keys` of `PK`, `FK`, `UK`, `comment`), `cssClasses`, `cssStyles`, `labelType`. `relationships`: `entityA`, `entityB` (names; Mermaid's internal `entity-NAME-n` ids are mapped back), `roleA`, `cardA`, `cardB` (`ZERO_OR_ONE`, `ZERO_OR_MORE`, `ONE_OR_MORE`, `ONLY_ONE`, `MD_PARENT`), `relType` (`IDENTIFYING`, `NON_IDENTIFYING`). `subgraphs`, `classDefs`, `direction`. | `entities`, `relationships`, `direction`, `name`, `label`, `entityA`, `entityB`, `cardA`, `cardB`, `relType`, `roleA` |
| git graph (gitGraphAst.ts) | `commits` in `seq` order (`getCommits()`, a later commit with an id replacing the earlier): `id`, `seq`, `type` and `customType` (a merge's `type:`) by `commitType` name (`NORMAL`, `REVERSE`, `HIGHLIGHT`, `MERGE`, `CHERRY_PICK`), `customId`, `message`, `tags`, `parents`, `branch`. `branches` in drawing order (`getBranchesAsObjArray()`): `name`, `head` (`getBranches()`). `currentBranch`, `head` (the id of `getHead()`), `direction`, and `config`, the settings the renderer reads (`getConfig()`: `mainBranchName`, `mainBranchOrder`, `showBranches`, `showCommitLabel`, `rotateCommitLabel`, `parallelCommits`). Mermaid makes up `<seq>-<seven random hex digits>` for a commit without an id; an id of that form on the commit with that `seq` (but not a merge with its own id) becomes `generated-<seq>`, wherever it appears (ids, parents, heads, a cherry-pick's tag `cherry-pick:<id>`). | `commits`, `branches`, `config`, `direction`, `currentBranch`, `id`, `type`, `parents`, `branch`, `seq`, `name`, `message` and the six settings |

## What is harvested

From the Mermaid checkout at tag `mermaid@12.2.0` (commit `1fb7869`), every source of the family: for flowcharts, whose first word, after frontmatter, directives and comments, is `graph` or `flowchart` (as the flowchart corpus was harvested); for the others, that Mermaid's detectors, tried in Mermaid's order (`families.mjs`), give the family's id (`sequence`, `stateDiagram` for `stateDiagram` and `stateDiagram-v2`, `classDiagram` for `classDiagram` and `classDiagram-v2`, `er`):

1. every `.mmd` under `e2e/` (the 400 under `e2e/diagrams/flowchart/`, plus the flowcharts under `e2e/platform/dev-diagrams/` and other families' folders). Their frontmatter is test metadata (`description`, `tags`) and render config (`layout`, `look`, `theme`), so it is removed and the YAML description's first sentence becomes the fixture's description;
2. ```` ```mermaid ````, `mermaid-example` and `mermaid-nocode` blocks in `packages/mermaid/src/docs/**/*.md`, as written (frontmatter kept);
3. `<pre class="mermaid">` blocks in `demos/*.html` and `e2e/platform/**/*.html`, entity-decoded and dedented;
4. every string given to a `parse` (or `fromText`) call by the family's parser unit tests (for pie charts also the Langium grammar's own tests, `packages/parser/tests/pie.test.ts`, whose `pieParse` helper records too; they are named `test-pie-<call>`): `packages/mermaid/src/diagrams/flowchart/parser/*.spec.js` for flowcharts, every `*.spec.js` and `*.spec.ts` under `diagrams/sequence`, `diagrams/state`, `diagrams/class`, `diagrams/er` for the others (TypeScript specs run with Node's type stripping). Each spec is run with its imports replaced by stubs that record the strings; `describe`, `it`, `it.each` and `it.skip` bodies all run, and `expect(fn)` calls `fn`, so `toThrow` cases are recorded too. A spec that needs a DOM while it loads (three sequence sizing specs) stops there;
5. for flowcharts with `--pele`, Pele's `tests/corpus/flowchart-docs.json` (obsidianmd/pele at `3a2f075`, MIT). All 114 entries are copies of Mermaid's docs examples, so none survive de-duplication.

Sources over 20,000 UTF-16 units are left out (the 15 performance flowcharts under `e2e/platform/dev-diagrams/performance/` and the skipped 47,917-edge parser test). The same text (ignoring line-ending style and trailing white space) is one fixture, named after its first origin in the order above; the others are listed in `alsoFrom`. On 2026-11-21: 1,836 sources, 1,500 distinct (228 from the flowchart e2e folders, 93 other e2e, 140 docs, 118 demo and platform pages, 921 parser tests); Mermaid accepts 1,473 and rejects 27.

Fixture names: `e2e-<path>`, `docs-<page>-<block>`, `demo-<page>-<block>`, `platform-<page>-<block>`, `spec-<spec file>-<call>`, lowercase with hyphens, at most 90 characters.

On 2026-11-22 the other families (named imports a stub did not know became stubs too, so a later flowchart harvest may find more spec strings than the corpus has):

| Family | Sources | Distinct | Mermaid accepts | Rejects |
|---|---|---|---|---|
| sequence | 425 (e2e 201, docs 48, demos 9, platform 10, specs 157) | 400 | 391 | 9 |
| state | 374 (e2e 157, docs 23, demos 10, platform 73, specs 111) | 305 | 301 | 4 |
| class | 795 (e2e 291, docs 40, demos 19, platform 57, specs 388) | 602 | 532 | 70 |
| ER | 818 (e2e 208, docs 28, demos 10, platform 16, specs 556) | 671 | 634 | 37 |
| pie | 74 (e2e 24, docs 5, demos 3, platform 1, specs 13, parser package tests 28) | 62 | 59 | 3 |
| Gantt | 145 (e2e 52, docs 14, demos 10, platform 10, specs 59) | 129 | 129 | 0 |
| mindmap | 89 (e2e 34, docs 18, demos 2, platform 4, specs 31) | 84 | 82 | 2 |
| timeline | 59 (e2e 30, docs 14, demos 3, platform 2, specs 10) | 44 | 44 | 0 |
| git graph (2026-11-22) | 293 (e2e 135, docs 39, demos 15, platform 9, specs 95: the database spec `gitGraph.spec.ts` and the Langium parser's `packages/parser/tests/gitGraph.test.ts`) | 250 | 223 | 27 |
| journey | 36 (e2e 18, docs 3, demos 1, platform 7, specs 7) | 28 | 28 | 0 |
| quadrant | 52 (e2e 14, docs 4, demos 2, specs 32) | 50 | 49 | 1 |
| kanban (2026-11-22T12:40) | 46 (e2e 14, docs 3, specs 29) | 46 | 45 | 1 |
| requirement (2026-11-22T12:40) | 219 (e2e 174, docs 10, demos 1, platform 6, specs 28) | 81 | 72 | 9 |

### Gantt charts

Mermaid's gantt database keeps its task index (`taskDb`) from one diagram to the next and reads the clock (`new Date()`) for tasks after an id that does not exist, for date fields a `dateFormat` leaves out, and for its today line; dayjs and JavaScript's `Date` read dates in the process's time zone. So `record()` records a gantt source's database in a fresh Node process (`isolated.mjs`), with `TZ=UTC` and `Date` (with no arguments) and `Date.now()` fixed at `GANTT_NOW`, 2024-05-16T12:34:56.789 in UTC (`families.mjs`); the conformance runners schedule merfolk's model with the same clock. The verdict comes from `mermaid.parse` in the parent process, as for every family (the parser never reads the clock or the index).

`ganttDb.spec.ts` drives the database with calls (`setDateFormat`, `addSection`, `addTask`, …) rather than sources, so for the gantt family `harvest.mjs` replaces its `ganttDb` with a recorder that writes each test's calls back as the gantt source that would make them (`setDateFormat(f)` is `dateFormat f`, `addTask(d, data)` is `d :data`), handed over when the test asks for the tasks; `clear()` starts the next. Mermaid's `convert` table helper is run as it is, and `describe.skipIf` and `it.skipIf` run their bodies.
