# How mermaid.js works: the spec merfolk has to match

Date: 2026-11-01T17:50-08:00
Author: merfolk research notes
Source snapshot: `mermaid-js/mermaid` `develop` @ `370c4af` (2026-10-31), shallow-cloned and read as data. No mermaid scripts were run. Package versions at that commit: `mermaid` **12.2.0** (npm `latest`, published 2026-10-13), `@mermaid-js/parser` **2.0.1**, `@mermaid-js/layout-elk` 1.0.1, `@mermaid-js/layout-tidy-tree` 1.0.1, `@mermaid-js/mermaid-zenuml` 1.0.1. The newest 10.x backport is 10.9.8.

## TL;DR

- **Mermaid is on v12** (12.0.0 shipped 2026-09-10; 12.2.0 is current). v12 changed rendering a lot: **ELK is now bundled and is the default layout** for flowchart, state, class, ER, requirement, use case and agentflow, and the **`redux-color` theme with the `neo` look is the default** for ten diagram types. Output from v11 and v12 will not match pixel for pixel, so merfolk has to pick a target version and pin it.
- **There are about 33 user-facing diagram families**, counting 4 railroad grammar variants as one and including the external ZenUML plugin. Sixteen are stable from the start, seven "graduated" from beta (the `-beta` suffix is now optional), and ten still require `-beta`.
- **Parsing is split three ways.** 19 diagrams still use **Jison** grammars (`packages/mermaid/src/diagrams/*/parser/*.jison`, about 5,000 lines in total), including every major one: flowchart, sequence, class, state, ER, gantt, mindmap. 15 grammars use **Langium** in `packages/parser/src/language/*/*.langium`: pie, packet, gitGraph, architecture, radar, treemap, info and the newer diagrams. Use case uses a hand-written **Chevrotain** parser. Jison is officially deprecated for new diagrams, but no flowchart, sequence or class migration has landed.
- **The grammar is not a formal spec.** Jison lexers use start conditions and regex lookahead, the parser actions run side-effecting `yy.*` db calls, and some behaviour lives in preprocessing outside the grammar: CRLF normalisation, `#entity;` encoding, comment stripping, frontmatter and directive extraction, and YAML inside `@{...}`. The real spec is "grammar + db code + preprocess".
- **`mermaid.parse()` returns only `{diagramType, config}`.** There is no official AST/JSON. The closest things are the typed **Langium AST** for the Langium diagrams, the per-diagram **db** objects, and **`db.getData()` → `LayoutData`** (`{nodes, edges, config}`) for the nine graph-like diagrams that go through the unified renderer.
- **Rendering is browser-bound.** Every renderer draws an SVG with D3. Text is measured with `getBBox()`/`getBoundingClientRect()` (about 200 call sites). HTML labels are `<foreignObject>` with real HTML. Theme CSS is generated per diagram and scoped with `stylis`. The unified pipeline already separates *measure (DOM) → layout (pure) → paint* (`createCommonLayoutRenderer`), which maps directly onto merfolk's modules.
- **Layouts:** `elk` (elkjs 0.12; the default in v12, with 6 extra `elk.*` algorithms), `dagre` (dagre-d3-es 7.0.14), `cose-bilkent` (mindmap default, cytoscape), `swimlane` (new in-house Sugiyama variant), `tidy-tree` (separate package), and fcose for architecture. Many diagrams (sequence, gantt, pie, gitGraph, xychart, sankey, timeline, C4, and others) use their own hand-written positioning instead.
- **Theming:** 11 built-in themes. About 220 `themeVariables` are derived in JS with **khroma** (`adjust`, `darken`, `lighten`, `invert`, `isDark`). `look` is `classic | handDrawn | neo`. handDrawn uses **roughjs**; neo uses SVG gradients and drop-shadow filters. The default font is `"trebuchet ms", verdana, arial, sans-serif` at 16px.
- **Test corpus:** about **2,150 `.mmd` fixtures** under `e2e/diagrams/<type>/{pr,nightly,visual}-check/` (Playwright + Argos; the baseline images are *not* in the repo), about 589 example blocks in `packages/mermaid/src/docs`, about 337 unit spec files, and 45 `*.sizes.json` layout fixtures with browser-measured node sizes. Everything is **MIT**.
- **Recommendation:** start with flowchart, sequence, class, state, ER, then pie, gantt and mindmap. Build a reference harness that runs pinned mermaid 12.2.0 in headless Chromium and dumps the db/`LayoutData` plus SVG, and conformance-test each merfolk stage against those dumps, not against pixels.

---

## 1. Version, diagram types, stability, popularity

### Release timeline (npm)

| Version | Date | Notes |
|---|---|---|
| 11.0.0 | 2024-08 | Layout-loader API, `look`, handDrawn, new flowchart shapes (11.3) |
| 11.12.x | 2025-09 → 2026-02 | ishikawa, venn (11.12.3) |
| 11.14–11.17 | 2026-04 → 2026-08 | treeView, wardley (11.14); eventmodeling (11.15); railroad, swimlanes, cynefin, pie donut (11.16); ER subgraphs, collapsible subgraphs (11.17) |
| **12.0.0** | 2026-09-10 | ES2024/Safari 17.4+, ELK bundled and default, `redux-color` + `neo` default for 10 types, `defaultRenderer` removed, use case + agentflow added |
| 12.1.0 | 2026-10-02 | parser 2.0.1 (langium 4.4 / chevrotain 13), packet `bitOrder` |
| **12.2.0** | 2026-10-13 | mindmap `colorBy: depth` |

Changelog: `packages/mermaid/CHANGELOG.md` (generated by Changesets).

### Registered diagrams and stability

Registration happens in `packages/mermaid/src/diagram-api/diagram-orchestration.ts`. **Detector order matters**: the first regex that matches wins. Stability classes are pinned by the test `diagram-api/diagram-beta-policy.spec.ts`:

- `NEVER_BETA_DIAGRAMS` (stable): c4, kanban, classDiagram, er, gantt, info, pie, requirement, sequence, flowchart-v2, timeline, gitGraph, stateDiagram, journey, quadrantChart, eventmodeling, mindmap, flowchart-elk
- `GRADUATED_DIAGRAMS` (stable, and the `-beta` suffix still works): sankey, packet, xychart, block, ishikawa, architecture, treemap
- Everything else **must** use `-beta`: radar, venn, treeView, wardley, cynefin, railroad (`railroad-beta`, `railroad-ebnf-beta`, `railroad-abnf-beta`, `railroad-peg-beta`), swimlane, usecase, agentflow

| Diagram | Keyword (detector regex) | Since | Status | Parser | Layout / render approach |
|---|---|---|---|---|---|
| Flowchart | `graph` / `flowchart` (`flowchart-elk` too) | early | stable | Jison `flow.jison` (646 lines) | unified `LayoutData` → **elk** (v12 default) / dagre |
| Sequence | `sequenceDiagram` | early | stable | Jison (423) | bespoke D3 (own bounds-based layout) |
| Class | `classDiagram` | early | stable | Jison (440) | unified → elk/dagre |
| State | `stateDiagram` (-v2) | early | stable | Jison (352) | unified → elk/dagre |
| ER | `erDiagram` | early | stable | Jison (336) | unified → elk/dagre |
| Gantt | `gantt` | early | stable | Jison (188) | bespoke D3 + dayjs time scales |
| Pie | `pie` | early | stable | Langium | bespoke D3 arcs |
| User journey | `journey` | early | stable | Jison (69) | bespoke D3 |
| Requirement | `requirement(Diagram)` | 9.x | stable | Jison (267) | unified → elk/dagre |
| C4 | `C4Context\|C4Container\|C4Component\|C4Dynamic\|C4Deployment` | 9.x | stable (still reads as experimental in practice) | Jison (322) | bespoke D3 |
| gitGraph | `gitGraph` | 8.x | stable | Langium | bespoke D3 |
| Mindmap | `mindmap` | 9.x | stable (docs still call the icon syntax "experimental") | Jison (127) | unified → **cose-bilkent** (default), tidy-tree optional |
| Timeline | `timeline` | 9.x | stable | Jison (87) | bespoke D3 |
| Quadrant | `quadrantChart` | 10.x | stable | Jison (189) | bespoke |
| XY chart | `xychart(-beta)` | 10.x | graduated | Jison (177) | bespoke |
| Sankey | `sankey(-beta)` | 10.3 | graduated | Jison (67, CSV-like) | d3-sankey |
| Block | `block(-beta)` | 10.x | graduated | Jison (293) | own grid layout (uses graphlib) |
| Packet | `packet(-beta)` | 11.0 | graduated | Langium | bespoke |
| Kanban | `kanban` | 11.x | stable | Jison (166) | getData + own column layout |
| Architecture | `architecture(-beta)` | 11.1 | graduated in code; **docs still say beta** (inconsistent) | Langium | cytoscape + **fcose** |
| Radar | `radar-beta` | 11.6 | beta | Langium | bespoke |
| Treemap | `treemap(-beta)` | 11.x | graduated | Langium | d3-hierarchy treemap |
| Ishikawa | `ishikawa(-beta)` | 11.12.3 | graduated | Jison (56) | bespoke + roughjs |
| Venn | `venn-beta` | 11.12.3 | beta | Jison (135) | bespoke |
| TreeView | `treeView-beta` | 11.14 | beta | Langium | bespoke |
| Wardley | `wardley-beta` | 11.14 | beta | Langium | bespoke |
| Event modeling | `eventmodeling` | 11.15 | stable (no beta) | Langium | bespoke |
| Cynefin | `cynefin-beta` | 11.16 | beta | Langium | bespoke |
| Railroad ×4 | `railroad-beta`, `railroad-{ebnf,abnf,peg}-beta` | 11.16 | beta | Langium (4 grammars) | bespoke |
| Swimlanes | `swimlane-beta` | 11.16 | beta | **reuses flowchart** parser/db/renderer | `swimlane` layout |
| Use case | `usecase-beta` | 12.0 | beta | **Chevrotain** (hand-written) | unified → elk |
| Agentflow | `agentflow-beta` | 12.0 | beta | Jison (673) | unified → elk |
| ZenUML | `zenuml` | 9.x | external plugin `@mermaid-js/mermaid-zenuml` | its own (third-party zenuml core) | its own renderer (not SVG/D3-native) |
| info / error | `info`, `error` | — | internal | Langium / none | — |

### Popularity (rough, uncertain)

There are no official usage statistics. I ran a GitHub code search (`gh api search/code`, `extension:md`, phrase queries, 2026-11-01) for keywords that are distinctive enough to count. These numbers are **noisy proxies only** (they include docs, cheat-sheets and duplicates):

| keyword | hits |
|---|---|
| `flowchart TD` | ~936k |
| `sequenceDiagram` | ~717k |
| `graph TD` | ~610k |
| `classDiagram` | ~199k |
| `erDiagram` | ~191k |
| `stateDiagram-v2` | ~176k |
| `gitGraph` | ~22k |
| `pie title` | ~19k |
| `xychart-beta` | ~18k |
| `quadrantChart` | ~17k |
| `C4Context` | ~14k |
| `block-beta` | ~5k |
| `architecture-beta` | ~4k |
| `requirementDiagram` | ~2.7k |
| `sankey-beta` | ~2.4k |
| `packet-beta` | ~2.2k |
| `radar-beta` | ~1.8k |
| `treemap-beta` | ~0.8k |

Generic words such as gantt, mindmap, timeline, journey and kanban could not be separated from unrelated text. From qualitative sources and the size of the e2e fixtures, a reasonable estimate is that gantt and mindmap sit between ER/state and pie, and timeline and journey sit near gitGraph.

**Estimated ranking:** flowchart/graph ≫ sequence ≫ class ≈ ER ≈ state > gantt > mindmap > pie > gitGraph ≈ timeline ≈ journey ≈ xychart ≈ quadrant ≈ C4 > block > architecture > kanban, requirement, sankey, packet, radar, treemap > the rest (all new in 2025–26).

---

## 2. Parsing

### Where the grammars live

- **Jison** (19 diagrams): `packages/mermaid/src/diagrams/<type>/parser/<name>.jison`
  - flow 646, agentflow 673, class 440, sequence 423, state 352, ER 336, C4 322, block 293, requirement 267, quadrant 189, gantt 188, xychart 177, kanban 166, venn 135, mindmap 127, timeline 87, journey 69, sankey 67, ishikawa 56 lines
  - Each parser is compiled at build time. The parser actions call methods on `parser.yy`, which is set to the diagram's db (`Diagram.ts`: `parser.parser.yy = db`).
- **Langium** (`@mermaid-js/parser`, `packages/parser/src/language/*/`): 15 grammars, 1,168 lines in total, covering info, pie, packet, gitGraph, architecture, radar, treemap, treeView, eventmodeling, wardley, cynefin, railroad, railroad-ebnf, railroad-abnf and railroad-peg.
  - Shared terminals are in `common/common.langium`: `ACC_TITLE`, `ACC_DESCR`, `TITLE`, `NUMBER`, `STRING`, an ASCII-only `ID` (`/[\w]([-\w]*\w)?/`), and hidden `YAML`, `DIRECTIVE` and `%%` comment terminals.
  - Each language also has a `tokenBuilder.ts` and most have a `valueConverter.ts`, so **some lexing and value semantics live in TS, not in the .langium file**.
  - API: `parse(diagramType, text): Promise<AST>`. It throws `MermaidParseError`, which carries Langium `lexerErrors`/`parserErrors` with line and column (`packages/parser/src/parse.ts`). Langium 4.4, Chevrotain 13.2.
- **Chevrotain, hand-written** (use case): `diagrams/usecase/parser/usecase.{lexer,tokens,parser,visitor}.ts`, run through `diagrams/common/parser/runChevrotainParse.ts`.
  - The contributor guide `packages/mermaid/src/docs/community/new-diagram.md` now names use case as "the reference implementation for new work".
  - The older guide is kept at `new-diagram-jison.md`.

### Migration status

- **2023, PR #4727** added `@mermaid-js/parser` with info as the pilot. **PR #5372** deprecated Jison for new diagrams. Pie, packet, gitGraph, architecture and radar were ported over 2024–25.
- Every diagram added in 2025–26 uses Langium or Chevrotain, except **venn, ishikawa and agentflow, which still use Jison**.
- I found **no merged or open PR moving flowchart, sequence, class, state or ER off Jison**. The high-traffic grammars are still Jison and are likely to stay that way for a while (uncertain: I did not exhaustively search open PRs).
- Design discussion: [#3811 Modernisation proposal](https://github.com/mermaid-js/mermaid/discussions/3811), [PR #4450](https://github.com/mermaid-js/mermaid/pull/4450), where the main argument was that keeping both Jison and Langium grammars guarantees they diverge.

### How formal and complete the grammar is

**It is not a standalone spec.** The effective language is the combination of these stages:

1. **Preprocess** (`packages/mermaid/src/preprocess.ts`, `diagram-api/frontmatter.ts`, `diagram-api/comments.ts`, `utils.ts`):
   - `\r\n?` → `\n`.
   - HTML-tag attribute quotes are rewritten from `"` to `'`.
   - YAML frontmatter is extracted.
   - `%%{init}%%` / `%%{initialize}%%` / `%%{wrap}%%` directives are extracted and removed.
   - Whole-line `%%` comments are stripped (`/^\s*%%(?!{)[^\n]+\n?/gm`).
2. **Detect type**: the `detectType` regex chain (order-sensitive; see the table above).
3. **Entity encoding** (`Diagram.ts` → `utils.encodeEntities`). Before parsing, `#name;` and `#123;` are rewritten to the private sentinels `ﬂ°name¶ß` and `ﬂ°°123¶ß`. They are decoded back to `&name;` / `&#123;` at render time (`decodeEntities` in `createText.ts`, `shapes/util.ts`, and the final SVG string).
   - A trailing `;` after `style`/`classDef` lines that contain `#` is removed first, so that `fill:#f9f;` is not treated as an entity.
4. **Grammar** (Jison or Langium), with **side-effecting actions** into the db.
5. **Db post-processing**:
   - The flowchart `@{ ... }` node metadata is parsed as **YAML (js-yaml, JSON_SCHEMA)** inside `flowDb.addVertex`. It is not grammar.
   - Subgraph membership resolution, `classDef` application and label sanitisation also happen in db code.
6. **Per-diagram text sanitisation** with DOMPurify, depending on `securityLevel`.

### Known ambiguities and gotchas (flowchart in particular)

- **Edge tokens are regex soup** (`flow.jison` lines ~146–169):
  - `LINK` matches `\s*[xo<]?\-\-+[-xo>]\s*`, with variants for `==` (thick), `-.`/`.-` (dotted) and `~~~` (invisible).
  - Edge text is lexed by entering an `edgeText` start condition after `--` or `==` or `-.`.
  - Problems that follow:
    - `A--oB` and `A---xB`: a leading `o` or `x` on a node id is read as an arrowhead (circle/cross).
    - Link length is set by the number of dashes.
    - `A-- text -->B` and `A-->|text|B` are two different label syntaxes.
    - Edge IDs use `e1@-->` (the `LINK_ID` token).
    - `&` chains several nodes on one side of an edge.
- **Reserved words**: `end` as a node id breaks parsing (the docs tell users to capitalise it). `graph` vs `flowchart` headers have slightly different semantics. Directions are `TB/TD/BT/RL/LR`.
- **Node shapes** use a bracket zoo: `[]`, `()`, `([])`, `[[]]`, `[()]`, `(())`, `>]`, `{}`, `{{}}`, `[/ /]`, `[\ \]`, `[/ \]`, `[\ /]`, `((()))`. Since v11.3 there is also `A@{ shape: <name>, label: "..." }`, with **53 named shapes** (each with a short name, semantic name and aliases, ~48 aliases in total) in `rendering-util/rendering-elements/shapes.ts`, plus icon/image nodes `A@{ icon: "fa:user", form, label, pos, h }` and `A@{ img: url, w, h, pos, constraint }`. The `@{…}` body is lexed by its own start conditions (`shapeData`, `shapeDataStr`) and then YAML-parsed.
- **Text escaping**: quote a label (`id["..."]`) to use special characters or unicode. `#quot;`, `#9829;` and other entity codes are the only escape mechanism; there is no backslash escaping in Jison labels. In sequence diagrams `#` is also the comment/entity marker, so hex colours are "not supported" there (per the docs).
- **Markdown strings**: `` "`...`" `` (lexer `<*>["][`]` → `md_string`). Supported: bold, italic and newlines with auto-wrap, via `marked.lexer`. Only `text`, `strong`, `em`, `paragraph`, `space`, `html` and `escape` tokens are handled; anything else logs "Unsupported markdown" (`rendering-util/handle-markdown-text.ts`).
- **Unicode**: the Jison flowchart has `UNICODE_TEXT` handling. Langium's shared `ID` terminal is ASCII `\w`, so behaviour differs from diagram to diagram.
- **Limits**: `maxTextSize` 50,000 chars, `maxEdges` 500 (both configurable). Hitting one renders the error diagram.
- Many changelog entries in 11.13–12.2 fix lexer edge cases, for example sequence keywords `link`/`links`/`properties`/`details` colliding with participant ids, and whitespace before `@{`. **Treat the unit spec files as the de facto grammar spec**, e.g. `diagrams/flowchart/parser/flow-*.spec.js` (edges, text, md-string, node-data, style, interactions, …).

---

## 3. Shared front matter and cross-diagram syntax

- **YAML frontmatter**: `---\n…\n---` at the very top. Keys: `title`, `config` (any `MermaidConfig`), and legacy `displayMode` (mapped to `config.gantt.displayMode`).
  - The regex is `frontMatterRegex` in `diagram-api/regexes.ts`; a linear-time scanner (`matchFrontMatter`) replaced it in 12.1.
  - The closing `---` must have the same indent as the opening one.
- **Directives**: `%%{init: {...}}%%` or `%%{initialize: ...}%%` (JSON-ish), and `%%{wrap}%%`. Parsed by `utils.detectInit`/`detectDirective` with `directiveRegex`.
  - Officially deprecated in favour of frontmatter `config`, but still supported (`docs/config/directives.md`).
  - Config precedence: `initialize()` site config → frontmatter/directives (filtered by `secure` keys) → per-diagram defaults.
- **Config schema**: `packages/mermaid/src/schemas/config.schema.yaml` (3,345 lines, JSON Schema in YAML), from which `config.type.ts` is generated.
  - Since v12, `theme`, `look` and `layout` can also be set per diagram section.
  - Notable top-level keys:
    - `theme`, `themeVariables`, `themeCSS`, `look`, `handDrawnSeed`
    - `layout` (default `elk`), `elk.*`
    - `fontFamily`, `fontSize` (16), `htmlLabels`, `markdownAutoWrap`
    - `securityLevel` (`strict` default | `loose` | `antiscript` | `sandbox`), `maxTextSize`, `maxEdges`
    - `deterministicIds`, `darkMode`, `wrap`, `legacyMathML`
- **Accessibility**: `accTitle: …`, `accDescr: …` and `accDescr { multi-line }` are supported by nearly all diagrams (the shared Langium fragment `TitleAndAccessibilities`, plus Jison rules). They are emitted as SVG `<title>`/`<desc>` and `aria-*` attributes (`accessibility.ts`, `addA11yInfo` in `mermaidAPI.ts`). `title` also works in many diagrams.
- **Styling statements**, from a grep of the grammars:
  - `classDef` / `class`: flowchart, class, state, ER, requirement, block, quadrant, treemap, agentflow (plus `:::className` shorthand in several).
  - `style id …`: those diagrams plus venn.
  - `linkStyle n|default …`: flowchart, block, agentflow only.
  - Style values are raw CSS declarations (`fill:#f9f,stroke:#333,stroke-width:4px,color:…`). They become inline `style` attributes or generated CSS rules (`createCssStyles`/`createUserStyles` in `mermaidAPI.ts`).
- **Interaction**: `click id callback "tooltip"`, `click id call fn(args)`, `click id href "url" "tooltip" _blank|_self|_parent|_top`. Supported in flowchart, class, state, gantt and agentflow.
  - Callbacks and HTML need `securityLevel: loose`.
  - The db collects `funs` (closures) that `bindFunctions(element)` attaches after render.
  - Sequence has actor menus (`link`/`links`/`properties`/`details`).
- **Comments**: `%%` to end of line, whole-line only in the preprocess step. Langium grammars also treat `%%…` as a hidden terminal, so inline trailing comments work there.

---

## 4. Internal model and rendering pipeline

### Pipeline (`mermaidAPI.render(id, text)` → `renderDiagram`)

1. `preprocessDiagram`: cleanup, frontmatter, directives, comments → `DiagramCode` + merged config.
2. `Diagram.fromText`:
   - `detectType`, then lazy-load the diagram module (`DiagramDefinition` = `{db, parser, renderer, styles, init}`; see `diagram-api/types.ts`).
   - `db.clear()`, `init(config)`, `encodeEntities`, then `parser.parse(text)` fills the db.
3. Create a temporary `<div><svg id=…>` in the document (or a sandboxed iframe).
4. Build the stylesheet: theme `styles(themeVariables)`, plus user `classDef` CSS, plus `themeCSS`. It is compiled with **stylis** and scoped to `#svgId`.
5. `renderer.draw(text, id, version, diagram)`. This is per diagram:
   - **Unified diagrams** (flowchart, swimlanes, state, class, ER, requirement, mindmap, use case, agentflow; kanban builds `getData()` but paints with its own renderer): `db.getData()` → `LayoutData`, then `rendering-util/render.ts#render(layoutData, svg)`, which picks the registered layout.
   - **Bespoke diagrams** (sequence, gantt, pie, gitGraph, C4, timeline, journey, xychart, quadrant, sankey, packet, radar, treemap, block, architecture, venn, wardley, …): D3 draws directly from the db, often with hand-computed coordinates.
6. `addA11yInfo`, serialise, `cleanUpSvgCode` / `decodeEntities`, DOMPurify (in sandbox mode), return `{svg, bindFunctions, diagramType}`.

### Per-diagram db objects

These are classes or modules with getters and setters. Two examples:

- **FlowDB** (`diagrams/flowchart/flowDb.ts`, types in `flowchart/types.ts`):
  - `vertices: Map<id, FlowVertex>`. Fields: `id`, `domId`, `text`, `labelType` (`markdown|string|text`), `type` (shape), `classes[]`, `styles[]`, `dir`, `link`, `linkTarget`, `haveCallback`, `icon`, `form`, `pos`, `img`, `assetWidth`, `assetHeight`, `constraint`, `props`.
  - `edges: FlowEdge[]`. Fields: `start`, `end`, `type`, `stroke` (`normal|thick|invisible|dotted`), `length`, `text`, `labelType`, `style[]`, `classes[]`, `interpolate`, `id`, `isUserDefinedId`, `animate`, `animation`, `step`; plus `defaultInterpolate` and `defaultStyle`.
  - `classes: Map<id, FlowClass{styles, textStyles}>`.
  - `subGraphs: FlowSubGraph[]` (`id`, `title`, `nodes[]`, `dir`, `classes`, `labelType`, `metadata`).
  - Also `tooltips`, `direction`, `funs` (click handlers), accTitle/accDescr/title.
- The other dbs follow the same pattern. Sequence holds `actors` (Map), `messages` with type codes, `notes`, `boxes`, `createdActors`/`destroyedActors`, and loops/alt/par/critical blocks as message markers. Gantt holds `tasks` plus `dateFormat`, `axisFormat`, `excludes` and `sections`.
- Common fields come from `diagrams/common/commonDb.ts` (title, accTitle, accDescr).

### Unified `LayoutData` (`rendering-util/types.ts`)

```ts
interface LayoutData { nodes: Node[]; edges: Edge[]; config: MermaidConfig; diagramId?: string; layoutAlgorithm: string; [k: string]: any }
```

- **`Node`** (`ClusterNode | NonClusterNode`):
  - Structure: `id`, `label`, `description[]`, `parentId`, `isGroup`, `shape` (`ShapeID` / `ClusterShapeID`).
  - Style: `cssStyles`, `cssClasses`, `cssCompiledStyles`, `labelType`, `look`, `dir`.
  - Interaction: `link`, `tooltip`.
  - Media: `icon`, `img`, `assetWidth`, `assetHeight`, `constraint`, `pos`.
  - Size and padding: `padding`, `width`, `height`, `wrappingWidth`, `minWidth`, `labelBBox`, `rx`, `ry`.
  - Colour: `backgroundColor`, `borderColor`, `colorIndex`.
  - Position (written by layout): `x`, `y`.
  - Diagram-specific extras: class `memberData`, kanban `priority`/`ticket`/`assigned`, mindmap `level`.
- **`Edge`**:
  - Endpoints: `id`, `start`, `end`.
  - Label: `label`, `labelType`, `labelpos`.
  - Arrows and line: `arrowTypeStart`, `arrowTypeEnd`, `thickness`, `pattern`, `curve`/`interpolate`, `minlen`.
  - Style: `style[]`, `classes`.
  - End labels: `startLabelRight`, `endLabelLeft`, `terminalLabelSizes`, `terminalLabelCenters` (class cardinalities).
  - Written by layout: `points[]`, `x`, `y`.
  - Animation: `animate`, `step`.
  - Layout-only: `isLayoutOnly`, `labelNodeId`.
- `LayoutMethod` in the types lists `dagre | dagre-wrapper | elk | neato | dot | circo | fdp | osage | grid`, but only some of these are registered.

**The layout contract** (`packages/mermaid/src/docs/community/layout-makers-guide.md`) is very relevant to merfolk:

- A layout is built from `createCommonLayoutRenderer({prepareLayout, measureLayout, runLayoutCore, paintLayout, afterPaint})`.
- `measureLayout` is the **only DOM step**: it inserts leaf nodes, calls `getBBox()`, and writes `width`/`height`.
- `runLayoutCore` is pure. It sets `node.x/y` (centres), group `width/height`, `edge.points` and edge label `x/y`.
- Painting is shared.
- Layout space is y-down, any origin. The renderer fits the viewBox.

(Some of these helpers stopped being *exported* in 12.0, PR #8223, but they still exist internally.)

### Layout engines (`rendering-util/render.ts`, `layout-algorithms/`)

| name | implementation | used by |
|---|---|---|
| `elk` (= `elk.layered`) + `elk.stress`, `elk.force`, `elk.mrtree`, `elk.sporeOverlap`, `elk.box`, `elk.rectpacking` | elkjs 0.12, bundled since 12.0, lazy chunk | **default** for flowchart, state, class, ER, requirement, use case, agentflow (global `layout: elk`). Containers can choose their own with `@{ algorithm: … }` |
| `dagre` | dagre-d3-es 7.0.14 + `mermaid-graphlib.js` (cluster handling) | v11 default; always registered; last-resort fallback; the tiny build uses only this |
| `cose-bilkent` | cytoscape 3.34 + cytoscape-cose-bilkent | mindmap default |
| `swimlane` | in-house multi-phase Sugiyama with lanes and an orthogonal router (`layout-algorithms/swimlanes/`) | swimlanes |
| `tidy-tree` | `@mermaid-js/layout-tidy-tree` (non-layered tidy tree), must be registered separately | mindmap (opt-in) |
| `grid` | `layout-algorithms/grid/` (an orthogonal router plus placement) | not registered in `render.ts` and not imported anywhere outside its own folder at this commit, so it looks like work in progress (unverified) |
| fcose | cytoscape-fcose, called directly, not via the registry | architecture |
| bespoke | hand-written coordinates | sequence, gantt, gitGraph, timeline, journey, C4, pie, xychart, quadrant, sankey (d3-sankey), treemap (d3-hierarchy), packet, radar, block (own), venn, wardley, cynefin, railroad, treeView, eventmodeling, ishikawa, kanban |

**Implication:** ELK's default output (layered, with Brandes-Koepf placement and a lot of mermaid-specific post-processing in `layout-algorithms/elk/render.ts`, such as straightening, line hops and feedback-edge orientation) is the v12 reference look. Matching it natively would mean porting elkjs (Java→JS ELK) or reimplementing a Sugiyama layout that gets close. A pure-dagre port matches only v11-era output.

---

## 5. Theming

- **Themes** (`packages/mermaid/src/themes/`): `default`, `base` (the one meant for customisation via `themeVariables`), `dark`, `forest`, `neutral`, `neo`, `neo-dark`, `redux`, `redux-dark`, `redux-color`, `redux-dark-color`, and `null` (no theme CSS).
  - Global `theme` default: `default`.
  - **v12: `redux-color` + `neo` are the defaults** for flowchart, swimlane, class, ER, requirement, sequence, state, use case, venn and agentflow (per-diagram defaults in `config.schema.yaml`).
- **Variable derivation**: each theme is a JS class whose `updateColors()` fills about 220 variables from a few seeds (`primaryColor`, `background`, `darkMode`, …) using **khroma**: `adjust(c,{h:-120})`, `darken`, `lighten`, `invert`, `isDark`, `mkBorder`.
  - Examples: `secondaryColor = adjust(primary,{h:-120})`; `lineColor = invert(background)`; `activeTaskBkgColor = lighten(primary, 23)`.
  - There are also palette arrays (`THEME_COLOR_LIMIT = 12`, `cScale0..11`, `borderColorArray`/`bkgColorArray` for the "color" themes).
  - A partial override of an object-valued variable (`xyChart`, `radar`, `cynefin`) merges with the generated values (12.1).
  - **merfolk has to port khroma's HSL math exactly** to get matching colours; khroma is small and MIT.
- **`look`**: `classic | handDrawn | neo`.
  - **handDrawn**: shapes drawn with **roughjs** (hachure fill, seeded by `handDrawnSeed`; 0 means random).
  - **neo**: SVG `<linearGradient>` strokes when `useGradient` is set, `feDropShadow` filters (`insertLookDefs.ts`), and different padding and radii.
- **CSS generation**:
  - Each diagram exports `styles(options) => string` (about 4,400 lines across `diagrams/*/styles.*`), plus global icon styles. It is compiled with stylis and namespaced to `#id`.
  - `classDef` becomes CSS rules (with `!important` in places). `style` becomes inline `style` attributes.
  - Per-element colours in the "color" themes are applied through **attribute selectors** (`[data-look="neo"][data-color-id="color-3"].cluster rect {…}`).
  - **CSS-only or hard-to-replicate parts**:
    - cascade/specificity between theme CSS, classDef `!important` and inline styles;
    - `themeCSS` (arbitrary user CSS);
    - selectors on generated DOM structure;
    - `@keyframes` edge animation (`styles.ts`) and pie hover;
    - `drop-shadow` filters and gradients;
    - `font-family` fallback lists;
    - HTML label CSS (padding, `display: table-cell`, `white-space`, `max-width` wrapping).
  - A native renderer needs a small "computed style" resolver that understands this cascade for a subset of CSS properties: `fill`, `stroke`, `stroke-width`, `stroke-dasharray`, `color`, `font-*`, `opacity`, `rx`.
- **Fonts**: `fontFamily` defaults to `"trebuchet ms", verdana, arial, sans-serif` and `fontSize` to `16px` (a few diagrams use their own sizes: sequence `messageFontSize` etc., gantt 11). `calculateTextDimensions` measures with **both `sans-serif` and the configured family and takes the max**, which makes layouts depend on the fonts installed on the host. This is a reproducibility hazard for golden tests.

---

## 6. Labels and text measurement

- **HTML labels**: root `htmlLabels` (default `true`). The diagram-specific `flowchart.htmlLabels` is deprecated (`config.ts#getEffectiveHtmlLabels`).
  - When true, labels are `<foreignObject><div><span>` with real HTML, measured with `getBoundingClientRect()`.
  - When false, they are SVG `<text>`/`<tspan>` rows measured with `getBBox()`, with mermaid's own wrapping (`createText.ts`, `splitText.ts#splitLineToFitWidth`).
  - In `loose`/`antiscript` mode users can embed arbitrary HTML (`<b>`, `<i>`, `<br>`, `<img>`, …).
  - `<br>`, `<br/>` and `</br>` are line breaks everywhere (`lineBreakRegex`).
- **Markdown strings**: `` "`**bold** _it_`" ``. Parsed with `marked` (lexer only), then converted to HTML or to `MarkdownLine[]` (word runs typed `normal|strong|em`) for SVG text. Auto-wraps at `wrappingWidth` when `markdownAutoWrap` is set.
- **KaTeX math**: `$$…$$` in flowchart and sequence labels (`common.ts#katexRegex`, `renderKatexSanitized`). KaTeX 0.18 renders to MathML or HTML (`legacyMathML`, `forceLegacyMathML`) and is measured via a temporary DOM div (`calculateMathMLDimensions`). Natively this would need a TeX layout engine (for example a port of KaTeX/MicroTeX, or iosMath and AndroidMath). It is low priority.
- **Icons**:
  - `registerIconPacks([{name, loader}])` uses **Iconify** JSON (`@iconify/utils` 3) via `rendering-util/icons.ts`.
  - Labels may contain `fa:fa-name` / `fab:`/`fas:`… tokens. These are replaced with the inline SVG if the pack is registered, or else with an `<i class>` tag that depends on the host page's FontAwesome CSS.
  - Icon shapes are `@{ icon: "pack:name" }`. Architecture uses `(logos:aws-s3)`. Mindmap uses `::icon(fa fa-book)`, which relies on CSS icon fonts.
  - Built-in fallback: `unknownIcon`.
- **Images**: `@{ img: url, w, h, pos, constraint }` (flowchart), loaded asynchronously to get the natural size. HTML `<img>` inside labels also works in loose mode.
- **Text measurement**:
  - About 200 `getBBox`/`getBoundingClientRect`/`getComputedTextLength` call sites.
  - Unified diagrams measure in one pass (`measureLayout`) before layout. Bespoke diagrams (sequence above all) measure inline while laying out.
  - `utils.calculateTextDimensions` is memoised; it appends an `<svg><text>` to `body`, measures it, and takes the max over the font families.
- **For merfolk**: a `TextMeasurer` interface is the key abstraction. It takes text runs (with font, weight, style and size) and returns width, height and baseline, and supports line-breaking at a max width. Rich runs (bold/italic) and line breaks are a must. KaTeX and HTML can be optional plugins.
- **Prior art**: the `.sizes.json` fixtures (below) show that mermaid itself now treats "sizes" as an injectable input to layout.

---

## 7. Test corpus for conformance

All of this is in the same repo under the **MIT** license (`LICENSE`, © Knut Sveidqvist). The docs are MIT too. Third-party icon packs have their own licences; for example, FontAwesome Free icons are CC BY 4.0.

| Source | Location | Size | Has expected output? |
|---|---|---|---|
| E2E fixtures | `e2e/diagrams/<type>/{pr-check,nightly-check,visual-check}/*.mmd` | **~2,150 files** (flowchart 400, class 285, ER 206, sequence 193, requirement 172, git 135, state-v2 103 + state 42, block 58, gantt 52, swimlanes 50, xychart 48, …) | Screenshots only, stored in **Argos CI** (and some Applitools), not in the repo. Fixtures carry YAML `description` and `tags`, and some carry `config`. Runner: `e2e/rendering/mmd-snapshots.spec.ts` (Playwright, Chromium); gantt fixtures pin the clock |
| Layout fixtures ("ddlt") | `e2e/platform/dev-diagrams/layout-tests/` (148 files, 45 `*.sizes.json`) + `rendering-util/layout-algorithms/ddlt/` | small | **Yes, for layout**: browser-captured node sizes (with source SHA-256) let you run parse → LayoutData → layout **without a DOM**. Useful for testing merfolk's layout stage in isolation |
| Agentflow conformance | `diagrams/agentflow/conformance/fixtures/` (`*.mmd` + `*.expected.json`) | small | Yes: outcome and diagnostics |
| Unit/parser specs | `packages/**/**.spec.{ts,js}` (~337 files), e.g. `diagrams/flowchart/parser/flow-*.spec.js` | thousands of inline inputs | Yes, **as db assertions** (vertex/edge fields). The best source for parser and db golden data, but it has to be extracted from JS |
| Docs examples | `packages/mermaid/src/docs/**/*.md` fenced `mermaid` / `mermaid-example` blocks | ~589 | No (rendered live on mermaid.js.org) |
| Demos | `demos/*.html` | ~37 pages | No |
| Other platform pages | `e2e/platform/*.html` (XSS, click security, multi-diagram) | — | Behavioural |

- Older versions (v10/v11) used **Cypress** (`cypress/integration/rendering/*.spec.js` with inline `imgSnapshotTest` strings). Those tags are still a source if we target v11 output.
- The e2e suite moved to Playwright + `.mmd` files sometime in 2026 (the date is uncertain; the tiering doc is dated 2026-09-24).

**Expected outputs have to be generated by us.** Run pinned `mermaid@12.2.0` (or `@mermaid-js/mermaid-cli` 12.0.0) in headless Chromium with fixed fonts, `deterministicIds: true` and `handDrawnSeed` set, and record for each fixture:

1. `mermaid.parse` → diagramType and config;
2. `mermaidAPI.getDiagramFromText(text)` → dump of `diagram.db` (and `db.getData()` where it exists);
3. the post-measure, post-layout `LayoutData` (node sizes and positions, edge points);
4. the final SVG and a PNG.

---

## 8. Is there a mermaid AST/JSON format?

- **No official, cross-diagram AST/JSON spec exists.**
  - `mermaid.parse(text)` returns only `{ diagramType, config }`, or `false` with `suppressErrors` (`types.ts#ParseResult`).
  - `mermaid.detectType` and `getRegisteredDiagramsMetadata` exist.
  - `mermaid.mermaidAPI.getDiagramFromText` returns a `Diagram` whose `db` can be inspected, but the db shape is internal and changes between versions.
- **The Langium AST** (`@mermaid-js/parser` `parse(type, text)`) is typed. The generated `ast.ts` holds interfaces such as `Pie { sections: PieSection[]; showData; title; accTitle; … }`. Nodes carry Langium `$type`, `$container` and `$cstNode`, and can be serialised with Langium's `JsonSerializer`. It covers only the 15 Langium grammars, which do not include flowchart, sequence or class.
- **`LayoutData`** is the nearest thing to a unified graph IR, for the 9–10 unified diagrams. It is documented informally in `layout-makers-guide.md` and is exported as a type from `mermaid`.
- **Community projects:**
  - **`mermaid-ast`** ([neongreen/mermaid-ast](https://github.com/neongreen/mermaid-ast), npm 0.8.2, MIT, ~10k downloads a week) claims to parse all 18 "classic" diagram types to an AST and render back to text with round-trip fidelity. Reportedly it vendors mermaid's Jison parsers and uses `@mermaid-js/parser` for the Langium ones (I did not verify the coverage).
  - `@crafter/mermaid-parser` (0.0.3, parse-only with source spans, a handful of types).
  - `@srdjan/rendermaid` (JSR; parser + renderer, partial).
  - There are also native/alternative renderers worth reviewing as prior art, such as **mermaid-rs-renderer ("mmdr", Rust)** and **beautiful-mermaid** (~920k npm downloads a week). These are out of scope here; check them in the competitor survey.
- Mermaid also emits **structured diagnostics** for some new diagrams (agentflow `getDiagnostics()`), but not for the classic ones.

---

## Implications for merfolk

1. **Pin a target: mermaid 12.2.0 (v12 semantics).** Record the version in every golden file. Optionally support a `compat: v11` mode later, which mostly means a dagre-like layout plus `default` theme and `classic` look. Most of the existing content in the wild was written for v10/v11 but renders through whatever version the host ships; GitHub's mermaid version is uncertain and should be checked.
2. **Diagram priority:**
   - **Tier 1**: flowchart (including `@{shape}`, subgraphs, classDef/style/linkStyle, markdown strings), sequence, class, state, ER. These five cover the overwhelming majority of real usage, and four of them share the `LayoutData` graph pipeline.
   - **Tier 2**: pie, gantt, mindmap, gitGraph, timeline, journey.
   - **Tier 3**: quadrant, xychart, block, architecture, C4, requirement, kanban, sankey, packet, treemap, radar.
   - **Defer** all `-beta` diagrams (they change quickly) and ZenUML (a different engine).
3. **Parser strategy:**
   - Write a **native, hand-written recursive-descent parser per diagram** (Rust or similar, shared by iOS and Android) that targets **mermaid's db semantics, not the Jison grammar structure**.
   - Port the preprocess stage exactly: CRLF, frontmatter scanner, directives, `%%` comments, `#entity;` encoding, attribute-quote rewriting.
   - For the Langium diagrams the `.langium` files plus their tokenBuilder/valueConverter files are a near-spec and can be ported mechanically.
   - For the Jison diagrams, use the lexer rules in `flow.jison` etc. as the token reference and the `*.spec.js` files as the behavioural spec.
   - Error messages do not need to match, but **accept/reject must**. Run every e2e fixture through both parsers and diff.
4. **IR:** define merfolk's model as **one versioned JSON schema per diagram that mirrors the mermaid db content**. For graph diagrams, add a normalized graph IR that mirrors `LayoutData` (nodes/edges/groups, shape ids, label runs, css-like style props). This makes it possible to diff directly against mermaid's own dumps, and it can double as the "mermaid AST/JSON" the ecosystem lacks (see the companion `2026-11-01-ir-and-interchange-formats.md`).
5. **Text measurement:** make a `TextMeasurer` interface a first-class input to layout, with platform implementations (CoreText, Android `StaticLayout`/Skia) and a deterministic test implementation that replays sizes. Copy mermaid's own ddlt idea of capturing browser `*.sizes.json` so merfolk's layout can be tested against mermaid's layout using the *same* node sizes, which separates layout bugs from font-metric differences.
6. **Layout:**
   - A Sugiyama/layered engine is mandatory. For v12 parity it should approximate **ELK layered** (Brandes-Koepf, orthogonal/spline options), and a dagre-equivalent mode is useful for v11 parity.
   - Mindmap needs a tree layout. Accept differences from cose-bilkent, which is a force-directed layout and nondeterministic-ish anyway.
   - The bespoke diagrams (sequence, gantt, pie, …) are mostly arithmetic. Port their renderers' coordinate math directly.
7. **Theming:** port **khroma** colour functions and each theme's `updateColors()` verbatim (pure functions, MIT), so `themeVariables` produce identical colours. Use a typed style model, not CSS. Resolve classDef/style/linkStyle and theme defaults with a small cascade:
   - support: `fill`, `stroke`, `stroke-width`, `stroke-dasharray`, `color`, `font-*`, `opacity`;
   - treat as unsupported, with warnings: `themeCSS`, arbitrary selectors, `@keyframes`.
   - Implement `classic` first, then `neo` (gradients and shadows are easy natively). `handDrawn` needs a roughjs port and seeded RNG parity.
8. **Labels:** support plain text, `<br>`, entity codes, and markdown bold/italic (Tier 1). Treat `htmlLabels` HTML as a sanitized subset (b/i/u/br/span color) with a fallback to text. Make KaTeX and Iconify icon packs pluggable (Tier 3). FontAwesome `fa:` tokens need a bundled icon set, with attention to licence.
9. **Conformance harness**, a must-build that should be one of the first deliverables:
   - a Node/Playwright script, under merfolk tooling rather than mermaid's, that runs mermaid 12.2.0 over the ~2,150 e2e `.mmd` fixtures plus the doc examples;
   - for each fixture it emits `{diagramType, config, db dump, LayoutData pre/post layout, svg, png}` with deterministic ids, a pinned font and a seeded handDrawn RNG;
   - merfolk's tests then compare stage by stage: parse accept/reject → model JSON equality → layout within tolerance (using captured sizes) → raster SSIM against the PNG as a last, loose gate.
10. **Licensing**: mermaid (MIT), khroma (MIT), dagre (MIT), elkjs (EPL-2.0, so check before porting code instead of reimplementing), roughjs (MIT), KaTeX (MIT). Keep attribution for any ported code or fixtures.

## Sources

- Repo (read at `develop` @ 370c4af, 2026-10-31): https://github.com/mermaid-js/mermaid
  - `packages/mermaid/CHANGELOG.md`; `packages/mermaid/src/diagram-api/{diagram-orchestration.ts,diagram-beta-policy.spec.ts,regexes.ts,frontmatter.ts,comments.ts,types.ts}`
  - `packages/mermaid/src/{mermaidAPI.ts,Diagram.ts,preprocess.ts,utils.ts,config.ts,accessibility.ts}`
  - `packages/mermaid/src/rendering-util/{render.ts,types.ts,createText.ts,handle-markdown-text.ts,icons.ts,insertLookDefs.ts,rendering-elements/shapes.ts}`
  - `packages/mermaid/src/rendering-util/layout-algorithms/{elk,dagre,cose-bilkent,swimlanes,grid,ddlt}/`
  - `packages/mermaid/src/schemas/config.schema.yaml`; `packages/mermaid/src/themes/*.js`
  - `packages/mermaid/src/diagrams/*/parser/*.jison`; `packages/parser/src/{parse.ts,language/**}`
  - `packages/mermaid/src/docs/syntax/*.md`, `docs/config/{directives,theming,layouts,math,icons}.md`, `docs/community/{new-diagram.md,new-diagram-jison.md,layout-makers-guide.md,e2e-tests.md}`
  - `e2e/diagrams/**`, `e2e/rendering/mmd-snapshots.spec.ts`, `e2e/helpers/mmd-snapshots.ts`, `playwright.config.ts`
  - `packages/mermaid-layout-tidy-tree/README.md`, `packages/mermaid-zenuml/src/detector.ts`, `LICENSE`
- npm registry: https://www.npmjs.com/package/mermaid (versions and dates via `npm view mermaid time`), https://www.npmjs.com/package/@mermaid-js/parser, https://api.npmjs.org/downloads/point/last-week/mermaid
- Docs site: https://mermaid.js.org/ (syntax pages mirror `packages/mermaid/src/docs`)
- Langium migration: https://github.com/mermaid-js/mermaid/pull/4727, https://github.com/mermaid-js/mermaid/pull/5372, https://github.com/mermaid-js/mermaid/pull/4450, https://github.com/mermaid-js/mermaid/discussions/3811
- Weekly report mentioning parser status (Feb 2026): https://buttondown.com/weekly-project-news/archive/weekly-github-report-for-mermaid-february-15-2026/
- mermaid-ast: https://github.com/neongreen/mermaid-ast, https://cdn.jsdelivr.net/npm/mermaid-ast@0.8.2/README.md
- Other AST/parser packages: https://www.pkgstats.com/pkg:@crafter/mermaid-parser, https://jsr.io/@srdjan/rendermaid/doc
- mmdr (Rust renderer) docs page seen in search: https://adamcavendish.github.io/mdbook-mermaid-mmdr/diagram_types.html
- Popularity proxy: GitHub code search API (`gh api search/code`, queried 2026-11-01); there are no official usage statistics.
