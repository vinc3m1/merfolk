# Diagram families: the shared plumbing

How sequence, state, class and ER diagrams plug into merfolk, so the four families can be built at the same time without editing the same files. Milestones 4 (sequence) and 5 (state, class, ER) of the [native architecture doc](2026-11-16-native-architecture.md) build on this.

- **Date**: 2026-11-22T03:50-08:00
- **Status**: built in both cores (branch `families-prep`); the four families have landed on it (branch `families-integration`).
- **Revised**: 2026-11-22T05:30-08:00 (state diagrams landed in both cores: parser, StateDB port, Pele's state layout and the scene; conformance/README.md, "State diagrams")
- **Revised**: 2026-11-22T12:00-08:00 (pie charts landed as a sixth family, without a stub: `DiagramFamily.PIE`, `PieModel` in `DiagramModel`, the `Families` dispatch, the conformance hooks and the `mermaid-pie` corpus; see [the pie chart design](2026-11-22-pie-charts.md))
- **Revised**: 2026-11-22T10:30-08:00 (git graphs, a sixth family: `DiagramFamily.GIT_GRAPH` (Swift `.gitGraph`), `GitGraphModel`, codes `MFx5xx` on the branch (`MFx580` to `MFx599` once merged), the first family Mermaid parses with Langium rather than Jison; a text op may be turned (`TextRotation`); see [the git graph design](2026-11-22-git-graphs.md))
- **Revised**: 2026-11-22T09:40-08:00 (user journeys and quadrant charts: `DiagramFamily.JOURNEY` and `QUADRANT`, the families' files, and their corpora; see [their design](2026-11-22-journeys-and-quadrant-charts.md))
- **Revised**: 2026-11-22T07:10-08:00 (sequence, state, class and ER merged together: `Families` draws `LayoutPolicy.TRANSCRIPT` as `ADAPTIVE` for every family but sequence, in the scene and the size guess, the one edit to the shared files; the agreement of each corpus is in conformance/README.md, "The Mermaid oracle")
- **Revised**: 2026-11-22T09:50-08:00 (Gantt charts, a sixth family, on the same plumbing ([Gantt charts](2026-11-22-gantt-charts.md)): `DiagramFamily.GANTT` (Swift `.gantt`), `GanttFamily`, the `.gantt` model case; edits to the shared files: `Merfolk.scene` and `Families.scene` take the host's clock (`now`, read only by Gantt charts), `FlowConfig` lets a family's config section read a frontmatter key of its own (`displayMode`), `Scene.stickyColumn`, the adaptation name `pinnedColumn`, and the theme resolver's palette includes the Gantt tokens it derives)
- **Revised**: 2026-11-22T09:40-08:00 (two more families, `MINDMAP` and `TIMELINE` (Swift `.mindmap`, `.timeline`), landed on the same extension points, ranges `MFx5xx` and `MFx6xx` on the branch, `MFx540` to `MFx559` and `MFx560` to `MFx579` once merged; the timeline's derived fill tokens join the sequence diagram's in `ResolvedColors.scenePalette`. See [the mindmaps and timelines design](2026-11-22-mindmaps-and-timelines.md))
- **Revised**: 2026-11-22T13:55-08:00 (XY charts and radar charts: `DiagramFamily.XY_CHART` and `RADAR` (Swift `.xyChart`, `.radar`), `XyChartModel` and `RadarModel`, the families' files, blocks `MFx640` to `MFx659` and `MFx660` to `MFx679`, the radar fills in `ResolvedColors.scenePalette`, `PieTrig.sinCosFraction` for directions without trigonometry; see [their design](2026-11-22-xy-and-radar-charts.md))
- **Revised**: 2026-11-22T13:40-08:00 (Sankey diagrams on the same plumbing ([Sankey diagrams](2026-11-22-sankey-diagrams.md)): `DiagramFamily.SANKEY` (Swift `.sankey`), `SankeyFamily`, the `.sankey` model case, codes `MFx740` to `MFx759` on the branch (clear of the blocks the other round 6 branches took; `MFx680` to `MFx699` once merged); edits to the shared files: `Stroke.gradient` (a `StrokeGradient`, drawn by both renderers), `ResolvedColors.scenePalette` derives the Sankey link colours, and the fit adaptation `fitChart` also names a fitted Sankey diagram)
- **Revised**: 2026-11-22T13:45-08:00 (architecture and packet diagrams: `DiagramFamily.ARCHITECTURE` and `PACKET` (Swift `.architecture`, `.packet`), `ArchitectureModel` and `PacketModel` in `DiagramModel`, a line each in the shared lists; `LangiumTerminals` holds the common Langium terminals their lexers share; code blocks `MFx740` (architecture) and `MFx760` (packet), picked on the branch while other families were in progress, and moved at merge to `MFx720` and `MFx740`, the next blocks in merge order; see [their design](2026-11-22-architecture-and-packet-diagrams.md))
- **Revised**: 2026-11-22T13:50-08:00 (kanban boards and requirement diagrams: `DiagramFamily.KANBAN` and `REQUIREMENT` (Swift `.kanban`, `.requirement`), their files and corpora, code blocks `MFx640` and `MFx660` on the branch, moved at merge to `MFx760` and `MFx780`, the next blocks in merge order; the mindmap lexer has a kanban mode; two new `MarkerKind`s; the failed-state examples and tests use an info diagram. See [their design](2026-11-22-kanban-boards-and-requirement-diagrams.md))
- **Revised**: 2026-11-22T12:20-08:00 (round 5 merged one branch at a time: the visual audit, then pie, Gantt, mindmap and timeline, git graph, user journey and quadrant chart, twelve families in all. Each family is now one line in each shared list (`DiagramFamily`, `Families`, `DiagramModel`, `familyCodes`, `scenePalette`, the conformance hooks and oracle folders), not a stub it fills. Family codes past ER take blocks of 20 in each hundred in merge order, because seven families did not fit in the hundreds left. `DrawOp.Text.rotation` is one `TextRotation` (degrees about a pivot) for git graph commit labels and quadrant y-axis labels, and `JsNumber.parse` is one `Number()` for journeys, quadrant charts and git graphs. A source no family parses, used in the failed-state samples and tests, is now a requirement diagram)
- **Revised**: 2026-11-22T13:50-08:00 (block diagrams, a thirteenth family: `DiagramFamily.BLOCK` (Swift `.block`), `BlockModel`, codes `MF1640` to `MF1659` and the like in each thousand on the branch (`MFx700` to `MFx719` once merged); the adaptation name `reflowColumns`; see [the block diagrams design](2026-11-22-block-diagrams.md))

## What a source goes through

`Merfolk.parse` → `Families.parse`:

1. The source length limit (`MF3001`), as before.
2. `MermaidSource`: Mermaid's preprocessing, the same for every diagram type (line endings, frontmatter, directives, comment lines, `encodeEntities`' style semicolons). Its `text` is what every family lexes; `range(start, end)` maps text offsets back to the original source.
3. `DiagramDetector.detect`: Mermaid 12.2.0's `detectType`, all 39 detectors in Mermaid's order (`diagram-orchestration.ts`), on Mermaid's `code.cleaned` (`MermaidSource.detectionText`), after detectType's own frontmatter, directive and `stripAnyComments` pass. Prefixes as Mermaid tests them (`sequenceDiagramX` is a sequence diagram whose parser rejects it), `stateDiagram` and `stateDiagram-v2` both `stateDiagram`, `classDiagram` and `classDiagram-v2` both `classDiagram`, case-insensitive and `\b` patterns as written, and two quirks kept: C4's detector matches `C4Container` (and three other words) anywhere in the text, and `error` alone is Mermaid's error diagram. The result, `DetectedDiagram`, has the Mermaid id, the `DiagramFamily` (null for a type merfolk has no family for) and the header word's offsets in `MermaidSource.text` (`stateDiagram-v2`, …).
4. The family's parser: `FlowParser` for flowcharts (and, as before, for a source no detector matches, so its `MF1001` message `Expected a 'flowchart' or 'graph' header; …` is unchanged); `<Family>Family.parse(ParseContext)` for the other families (sequence, state, class, ER and, since 2026-11-22T10:40, pie); for any other type, `MF1001` naming it (`Gantt charts are not supported yet (Mermaid diagram type 'gantt')`), after the configuration's own diagnostics.

Until a family lands, its `parse` returns that same `MF1001` (`Sequence diagrams are not supported yet (Mermaid diagram type 'sequence')`), and its corpus in `conformance/fixtures/mermaid-<family>/` is pending in both languages with the reason `unsupported-family`.

## Extension points: the files each family owns

Every family has the same files, already in place as stubs, in both languages (Kotlin package `com.makeramen.merfolk.core`, because the model is a subtype of the sealed `DiagramModel`; Swift module `MerfolkCore`). A family edits these and adds new files of its own (`Sequence*.kt`, `Sequence*.swift`, …); it does not need to edit the shared files below.

| What | Kotlin | Swift |
|---|---|---|
| Entry points: `SUPPORTED`, `CODES`, `configSection()`, `parse`, `scene`, `estimate`, `withDirection` | `<Family>Family.kt` | `<Family>Family.swift` (`supported`, `codes`, …) |
| The model (preview tier): its fields, `direction`, `isEmpty` | `<Family>Model.kt` (`SequenceModel`, `StateModel`, `ClassModel`, `ErModel`) | `<Family>Model.swift`; `DiagramModel` has the cases `.sequence`, `.state`, `.classDiagram`, `.er` |
| `model.json`, `stream.json` ids, the `mermaidDb` comparison | `src/test/.../conformance/<Family>Conformance.kt` | `swift/Tests/MerfolkCoreTests/<Family>Conformance.swift` |
| Mermaid's database projection | `tools/oracle/families.mjs`, the family's entry | (shared) |
| Fixtures | `conformance/fixtures/mermaid-<family>/` (harvested) and `conformance/fixtures/<family>-*/` (hand-written) | (shared) |
| Diagnostic codes | the family's own section of `conformance/diagnostics.md`, in its range | |

The stubs' signatures are what `Families` and the runners call: keep them. The family with the `DiagramFamily` value is `FLOWCHART`, `SEQUENCE`, `STATE`, `CLASS`, `ER`, `GIT_GRAPH` (Swift `.flowchart`, `.sequence`, `.state`, `.classDiagram`, `.er`, `.gitGraph`).

### Landing a family

1. Model and parser in the family's files; `parse` takes a `ParseContext` and returns `context.result(model)`.
2. `scene` (with the theme, measurer, `Control`, viewport, policy and prior decision, as `Merfolk.scene` has them) and `estimate`.
3. `withDirection` for a family with a `direction`; the model's `direction` returns it (null for sequence).
4. Set `SUPPORTED = true` (Swift `supported = true`). From then on the runners compare the strict model with Mermaid's database instead of counting the fixture as `unsupported-family`.
5. `<Family>Conformance`: write the model's `model.json` object (its `type` first) and compare it with `mermaid-db.json` in `compareDb`; `elementIds` in the scene's element order.
6. Run both regenerators: markers that go are agreement; a `pendingReason` that changes is a fixture that now stops somewhere else. The family is done when no marker is left in its folder (or each remaining difference is a `mermaidException`).
7. Extend the fuzz generators' family statements (`FlowchartGenerator.kt` and `.swift`, `familyStatements`) if the family reads syntax they do not make yet.

## Shared helpers

**Parsing** (`ParseContext.kt`, `ParseContext.swift`):

- `ParseContext`: `text`, `virtualNewline`, `range`; `problem` (strict: an error that stops the parse and drops the model; lenient: a warning, the statement skipped), `warning`, `info`, `fatal`; `overLimit(count, limit, code, noun, start, end)` for the typed limit errors; `charge(units)` for `Control` (one call per statement loop step); `addStatement(start, end, kind, complete)`; `readConfig(section)`; `result(model)`; `unsupportedFamily(section)`; `quote` for messages. Swift adds `char(i)` (checked; a fault becomes MF9001) and `faulted`.
- `SourceConfig.read` and `ConfigSection`: the frontmatter and directives are read for every family by one `ConfigReader` (sanitizeDirective, `themeVariables`, `markdownAutoWrap`, the frontmatter `title`, the source theme colour checks, every diagnostic the flowchart has always given). A family's own object (`sequence:`, `state:`, `class:`, `er:`) goes to its `ConfigSection`; the stubs use `IgnoredConfigSection`, which reports each key as `MF2008`. `directiveConfigKey` follows Mermaid's detectInit: a directive's top-level `config` moves to the detected id, which is a config key for `sequence` and `er` but not for `stateDiagram` and `classDiagram` (Mermaid drops it, with an `MF2008`).
- `MermaidLexing`: the rules every grammar shares: `skipSpaces`, `skipLineSpaces`, `lineEnd`, `wordEnd`, `keyword`, `accTitleStart`, `accDescrStart`, `accDescrBlockStart`, `blockValueEnd`, `commentEnd`, `accTitle` and `accDescription` (commonDb's clean-ups), `jsTrim`, `breakLines`. `DirectionRules` is the `.*direction\s+(TB|BT|RL|LR)[^\n]*` rules in linear time, as the flowchart lexer has them.
- `CharClasses` (JavaScript's `\s`, `\w`, `.`'s line ends) as before.

**Limits** (`ParseResult.kt`, `.swift`): each family counts against the same limits: `maxNodes` (participants, states, classes, entities), `maxEdges` (transitions, relations, relationships), the new `maxMessages` (sequence messages and notes, `MF3009`) and `maxMembers` (class attributes and methods, ER attributes, `MF3010`), `maxSubgraphDepth` and `maxSubgraphs` (sequence blocks, composite states, namespaces). Mermaid has none of these but `maxEdges`, so a limit in strict mode is a documented difference.

**Statement kinds**: `HEADER`, `GRAPH`, `SUBGRAPH` (any block opener), `END` (`end` or `}`), `DIRECTION`, `STYLE`, `CLICK`, `ACCESSIBILITY`, `SKIPPED`, and new: `DECLARATION`, `MESSAGE`, `NOTE`, `DIVIDER`, `ACTIVATION`, `TITLE`, `SETTING`. Each kind's doc lists what it covers in each family.

**Diagnostics**: shared codes first; each family has its own ranges (sequence `MF11xx`, `MF21xx`, `MF31xx`, `MF41xx`; state `MFx2xx`; class `MFx3xx`; ER `MFx4xx`; then a block of 20 each in merge order: pie `MFx500`, Gantt `MFx520`, mindmap `MFx540`, timeline `MFx560`, git graph `MFx580`, quadrant chart `MFx600`, user journey `MFx620`, XY chart `MFx640`, radar chart `MFx660`, Sankey diagram `MFx680`, block diagram `MFx700`, architecture diagram `MFx720`, packet diagram `MFx740`), makes them with `DiagnosticCode.family("MF1101")`, lists them in `CODES` (they join `DiagnosticCode.ALL`) and registers them in its own section of `conformance/diagnostics.md`. A test checks every code is registered and in its family's range.

**Scenes** (`SceneMarkers.kt`, `SceneText.kt` and the Swift files of the same names; internal tier, so the Android module and tests can use them): every family draws with the existing op kinds (paths, rectangles, ellipses, text), so the Canvas and CoreGraphics renderers needed nothing new.

- `SceneMarkers.place(kind, x, y, dx, dy, line, background, lineWidth, scale)`: one of Mermaid's markers at a line's end, pointing along (`dx`, `dy`) into what it touches, placed as Mermaid places it (reference point, viewBox scale, `markerOffsets`, stroke-width units for the sequence heads that use them). `MarkerKind`: `POINT`, `CIRCLE`, `CROSS`, `BARB` (state transitions), `EXTENSION`, `COMPOSITION`, `AGGREGATION`, `DEPENDENCY`, `LOLLIPOP` (class), `ER_ONLY_ONE`, `ER_ZERO_OR_ONE`, `ER_ONE_OR_MORE`, `ER_ZERO_OR_MORE`, `SEQUENCE_ARROW`, `SEQUENCE_ASYNC`, `SEQUENCE_CROSS`, `SEQUENCE_HALF_TOP`, `SEQUENCE_HALF_BOTTOM`, `SEQUENCE_STICK_TOP`, `SEQUENCE_STICK_BOTTOM`. The result has the ops, the points for bounds and hit shapes, and `lineEnd`, where the line stops. Filled parts take the line colour; open ones the background colour inside, so the line does not show through.
- `SceneMarkers.line(points, stroke, start, end, background, bounds)`: a polyline with markers at either end, shortened for them; the stroke's dash (solid, dashed, dotted) is the line's, and the markers stay solid.
- `SceneMarkers.stateStart`, `stateEnd`: the state diagram's circles (Mermaid's sizes as defaults). `unit(dx, dy)`.
- `SceneText.placed(request, measured, left, top, width, align, color)` with `TextAlign.LEFT`, `CENTER`, `RIGHT` (class members and ER attributes are left aligned); `centered`; `withBackground(text, fill, paddingX, paddingY, cornerRadius, stroke)` and `backgroundBox`, for labels on lines, notes and cardinalities.
- Element kinds stay `NODE`, `EDGE` and `CLUSTER` (they are stable API in the views): a family maps its things onto them (participants, states, classes and entities are nodes; messages, transitions and relations edges; blocks, composite states and namespaces clusters).

The float rule holds (`tools/check-float-ops.sh` covers `Scene*`): arithmetic and square roots only, in the same order in both languages.

## Streaming

`StreamingSession` needs nothing from a family: it cuts at the parse's statement spans (`StatementSpan.complete`), holds back diagnostics, never draws less while the text grows, and holds the first `DiagramModel.direction` until the final update (`Families.withDirection`). A `}` may now complete a statement (class bodies, composite states, ER attribute blocks), as `\n`, `\r`, `;` and `end` could. A family keeps ids stable as text is appended (element ids from the source, never from counters a later statement can change) and marks a statement complete only when the source holds its separator.

## The oracle and the corpus

`tools/oracle/families.mjs` records each family's database (see [its README](../../tools/oracle/README.md)): sequence actors, boxes and every message line type (notes, blocks, activations, autonumber included), created and destroyed actors and links; state diagrams as `getData()` hands them to the renderer (states, composites, forks, joins, choices, notes, concurrency dividers, transitions, classDefs, the direction), with Mermaid's random region ids renumbered; class diagrams' classes, members, methods, generics, annotations, relations with cardinalities, namespaces, notes, interfaces and styles; ER entities, attributes with keys and comments, relationships with cardinalities and identification, aliases. `harvest.mjs --family` and `write-corpus.mjs --family` built the four corpora (400 sequence, 305 state, 602 class and 671 ER sources from Mermaid's e2e fixtures, docs, demos and parser tests), and `verify.mjs` re-records them without a difference.

## Not done here

- `MermaidSource.frontmatterEnd` takes the first closing fence, where Mermaid 12.2.0's `matchFrontMatter` takes the longest opening that still leaves one (`---\n\n---\n\nMORE\n---\n` is all frontmatter to Mermaid); detection and every parser follow merfolk's reading. A pre-existing difference, for any family.
- The flowchart streaming session's held-direction model keeps nodes, edges and clusters only (styles come back with the final update), as before; families get `withDirection` of their own.
- The sequence harvest skips what three sizing specs would give (they need a DOM while they load).
