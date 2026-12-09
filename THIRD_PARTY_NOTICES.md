# Third-party notices

merfolk contains code derived from the software below. Each derived file names its source in a header.

## Pele

- Source: https://github.com/obsidianmd/pele, commit `3a2f075` (release 1.13.0)
- Used for: the layout engine. `src/layout/layered.ts`, `src/layout/compound.ts` and the route geometry of `src/svg/edges.ts` are ported to Kotlin (`kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/layout/pele/`) and Swift (`swift/Sources/MerfolkCore/Layout/Pele/`); `src/layout/components.ts` (`wrapComponents`) the same way (`PeleComponents.kt`, `PeleComponents.swift`). The layout half of the state diagram renderer, `src/diagrams/state/render.ts` (sizes, the groups for notes and self-transitions, the anchors for transitions into a composite state, the layout order, the route ends and loops), is ported to `StateLayout.kt` and `StateLayout.swift`, and its drawing choices (title bar, region lines, the note's folded corner) are followed in `StateScene.kt` and `StateScene.swift`. The class diagram renderer's layout half (`src/diagrams/class/render.ts` and `graph.ts`: the drawn graph, class box sizes, edge-end spreading and cardinality placement) and its one-pass member parser (`src/diagrams/class/members.ts`) are followed in `ClassScene.kt` and `ClassText.kt` and their Swift twins. The entity relationship diagram lexer and parser (`src/diagrams/er/lexer.ts`, `tokens.ts`, `parser.ts`, `db.ts`) are ported to `ErLexer.kt` and `ErParser.kt` and the Swift files of the same names, and the generic type text of `src/diagrams/common/generics.ts` to `SceneEr.kt` and `SceneEr.swift`. The quadrant chart lexer and parser (`src/diagrams/quadrant/lexer.ts`, `tokens.ts`, `parser.ts`, `db.ts`) are ported to `QuadrantLexer.kt` and `QuadrantParser.kt` and the Swift files of the same names; the requirement diagram lexer (`src/diagrams/requirement/lexer.ts`, `tokens.ts`) is ported to `RequirementLexer.kt` and `RequirementLexer.swift`, and its parser and database (`parser.ts`, `db.ts`) are followed in `RequirementParser.kt` and `RequirementParser.swift`, with the requirement renderer's spacing (`render.ts`) in `RequirementScene`; the journey lexer (`src/diagrams/journey/lexer.ts`, with `src/diagrams/common/scan.ts`) is the model for the hand-written lexer in `JourneyParser.kt` and `JourneyParser.swift`, and the vertical journey of `src/diagrams/journey/render.ts` (`verticalJourney`) for the stacked cards of `JourneyScene.kt` and `JourneyScene.swift`. The git graph renderer (`src/diagrams/git/render.ts`: commit spacing, lanes, branch labels, the curves between lanes, turned commit ids, tag flags) is ported to `GitGraphScene.kt` and `GitGraphScene.swift`, and the made-up commit ids of `src/diagrams/git/db.ts` to `GitGraphParser.kt` and `GitGraphParser.swift`. The mindmap and timeline renderers (`src/diagrams/mindmap/render.ts`, `src/diagrams/timeline/render.ts`: the tree layout with its outline form, the timeline across and down) are ported to `MindmapScene.kt` and `TimelineScene.kt` and the Swift files of the same names, and the outline and timeline lexers and parsers (`src/diagrams/common/outline.ts`, `src/diagrams/timeline/lexer.ts`, `parser.ts`) are followed in `MindmapParser` and `TimelineParser` in each language. The pie chart lexer follows Pele's token table and number scanner (`src/diagrams/pie/parser.ts`, `src/diagrams/common/tokens.ts`) in `PieParser.kt` and `PieParser.swift`; Pele's own pie layout is not used (merfolk draws Mermaid's). The Gantt chart code (`src/diagrams/gantt/dates.ts`, `axis.ts`, `lexer.ts`, `parser.ts` and `db.ts`: its ports of dayjs, d3's time scale and V8's date parser, below, and of Mermaid's gantt grammar and database) is followed in `GanttDates`, `GanttAxis`, `GanttLexer`, `GanttParser` and `GanttSchedule` in each language. The XY chart lexer and parser (`src/diagrams/xychart/lexer.ts`, `tokens.ts`, `parser.ts`, `db.ts`) are followed in `XyChartLexer`, `XyChartParser` and `XyChartModel`, and the radar chart parser (`src/diagrams/radar/parser.ts`, `model.ts`) in `RadarParser`, in each language, where they agree with Mermaid 12.2.0's generated lexers (merfolk keeps every rule of the compiled XY chart lexer, and its radar GRATICULE and BOOLEAN never give way to a name). The block diagram lexer, parser and database (`src/diagrams/block/lexer.ts`, `tokens.ts`, `parser.ts`, `db.ts`) were the check for the hand-written lexer and parser of `BlockLexer.kt` and `BlockParser.kt` and the Swift files of the same names. The architecture diagram's grid placement (`src/diagrams/architecture/layout.ts`) is ported to `ArchitectureLayout.kt` and `ArchitectureLayout.swift`, and its renderer's geometry (`src/diagrams/architecture/render.ts`: ranked grid lines, column and row sizes, group insets, ports, the orthogonal routes and their simplification, label placement and the tight spacing) to `ArchitectureScene.kt` and `ArchitectureScene.swift`; the architecture and packet token tables (`src/diagrams/architecture/parser.ts`, `src/diagrams/packet/parser.ts`) are followed in `ArchitectureParser` and `PacketParser` in each language.
- License: MIT

```
MIT License

Copyright (c) 2026 kepano

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Mermaid

- Source: https://github.com/mermaid-js/mermaid, tag `mermaid@12.2.0` (commit `1fb7869`); the license text below is the `LICENSE` file of the `mermaid@12.2.0` npm package
- Used for:
  - the flowchart parser: the grammar of `flow.jison` and the rules of `flowDb.ts`, ported to Kotlin (`MermaidSource.kt`, `FlowLexer.kt`, `FlowParser.kt`) and Swift (the files of the same names);
  - the state diagram parser: the lexer and grammar of `stateDiagram.jison` and the rules of `stateDb.ts` (`docTranslator`, `extract`) and `dataFetcher.ts`, ported to Kotlin (`StateLexer.kt`, `StateParser.kt`) and Swift (the files of the same names);
  - the class diagram parser: the lexer and grammar of `diagrams/class/parser/classDiagram.jison`, the rules of `classDb.ts`, `ClassMember` of `classTypes.ts`, `parseGenericTypes` of `diagrams/common/common.ts` and `encodeEntities` of `utils.ts`, ported to Kotlin (`ClassLexer.kt`, `ClassParser.kt`, `ClassText.kt`, `ClassEntityText.kt`, `ClassModel.kt`) and Swift (the files of the same names);
  - diagram detection: `detectType.ts`, the detector order of `diagram-orchestration.ts` and each family's detector pattern, ported to `DiagramFamily.kt` and `DiagramFamily.swift`; the lexer rules every grammar shares (`accTitle`, `accDescr`, `.*direction\s+…`, `%%` comments) and `commonDb.ts`'s text clean-ups, ported to `MermaidLexing.kt` and `MermaidLexing.swift`;
  - the sequence diagram parser: the lexer rules and grammar of `diagrams/sequence/parser/sequenceDiagram.jison` (as jison compiles them) and the rules of `sequenceDb.ts` (actors, boxes, messages, `create` and `destroy`, links and properties), ported to Kotlin (`SequenceLexer.kt`, `SequenceParser.kt`, `SequenceJson.kt`, `SequenceColors.kt`, `SequenceConfig.kt`) and Swift (the files of the same names);
  - the sequence diagram layout and drawing: the arithmetic of `diagrams/sequence/sequenceRenderer.ts` (the bounds model, actor margins, loops, messages, notes, activations, created and destroyed actors, boxes, the view box), the neo look's participant bands (`actorBands.ts`), the shapes `svgDraw.js` draws for each participant type, message, note and block, and the colours of `styles.js`, ported to Kotlin (`SequenceLayout.kt`, `SequenceScene.kt`) and Swift (the files of the same names); the transcript (`SequenceTranscript`) is merfolk's own;
  - edge markers: the marker shapes, reference points and line offsets of `rendering-util/rendering-elements/markers.js`, `diagrams/sequence/svgDraw.js` and `utils/lineWithOffset.ts`, and the state start and end shapes (`shapes/stateStart.ts`, `shapes/stateEnd.ts`), ported to `SceneMarkers.kt` and `SceneMarkers.swift`;
  - mindmaps and timelines: the lexer rules and grammars of `diagrams/mindmap/parser/mindmap.jison` and `diagrams/timeline/parser/timeline.jison` (as compiled in the `mermaid@12.2.0` package) and the rules of `mindmapDb.ts` and `timelineDb.js`, in `MindmapParser` and `TimelineParser`; the redux-color colour rules of `diagrams/mindmap/styles.ts` and `diagrams/timeline/styles.js` and the cloud and bang outlines through `NodeShapes`, in `MindmapScene` and `TimelineScene`, in each language;
  - git graphs: the Langium grammar `packages/parser/src/language/gitGraph/gitGraph.langium` with `reference.langium` and `common/common.langium` (with Langium's and Chevrotain's token order and longer-alternative rule, and Mermaid's value converter), the rules of `diagrams/git/gitGraphAst.ts` and `gitGraphParser.ts`, and the colours and commit symbols of `diagrams/git/styles.js` and `gitGraphRenderer.ts` for the redux themes, in `GitGraphLexer`, `GitGraphParser` and `GitGraphScene` in each language;
  - entity relationship diagrams: the grammar of `diagrams/er/parser/erDiagram.jison` and the rules of `erDb.ts` (through Pele's port, above), and the entity box measures of `rendering-util/rendering-elements/shapes/erBox.ts`, in `ErLexer`, `ErParser` and `SceneEr` in each language, with the `er:` settings erBox and `diagrams/er/erRenderer-unified.ts` read, in `ErConfig`;
  - pie charts: the Langium grammar of `packages/parser/src/language/pie/pie.langium` and `common/common.langium` with its value converters and token builder, and the rules of `diagrams/pie/pieDb.ts` and `pieParser.ts`, ported to `PieParser` in each language; the layout arithmetic of `diagrams/pie/pieRenderer.ts` (with d3's pie and arc maths as it calls them) and the styles of `pieStyles.ts`, ported to `PieScene` in each language;
  - Gantt charts: the lexer and grammar of `diagrams/gantt/parser/gantt.jison` (as jison compiles them) and the rules of `ganttDb.js` (settings, sections, tasks, `after` and `until`, `click`, `getTasks`' scheduling), ported to Kotlin (`GanttLexer.kt`, `GanttParser.kt`, `GanttModel.kt`, `GanttConfig.kt`, `GanttSchedule.kt`) and Swift (the files of the same names); the arithmetic of `ganttRenderer.js` (`draw`, `makeGantt`, `drawRects`, `drawExcludeDays`, `makeGrid`, `vertLabels`, `drawToday`, `getMaxIntersections`) and the colours of `styles.js`, ported to `GanttLayout` and `GanttScene` in each language; the pinned task-name column for phones is merfolk's own;
  - user journeys: the lexer rules and grammar of `diagrams/user-journey/parser/journey.jison` (as jison compiles them) and the rules of `journeyDb.js`, in `JourneyParser`; the layout arithmetic of `journeyRenderer.ts` (the actor legend and its wrapping, the left margin, task and section positions, the timeline and its arrowhead marker) and the shapes, colours and text placements of `svgDraw.js` and `styles.js` (faces, task lines, dots, `byFo`, `byTspan`, `byText`), in `JourneyScene`, with the `journey:` settings they read, in `JourneyConfig`, in each language;
  - kanban boards: the lexer rules and grammar of `diagrams/kanban/parser/kanban.jison` (in the mindmap lexer's kanban mode) and the rules of `kanbanDb.ts`, in `KanbanParser`; the layout arithmetic of `kanbanRenderer.ts` with the `kanbanSection` cluster (`rendering-util/rendering-elements/clusters.js`) and the `kanbanItem` shape (`shapes/kanbanItem.ts`), and the colours of `styles.ts`, in `KanbanScene`, in each language;
  - requirement diagrams: the lexer rules and grammar of `diagrams/requirement/parser/requirementDiagram.jison` (through Pele's port, above) and the rules of `requirementDb.ts`, in `RequirementLexer` and `RequirementParser`; the `requirementBox` shape (`shapes/requirementBox.ts`), the `requirement_contains_neo` and `requirement_arrow_neo` markers (`markers.js`) and the colours of `styles.js`, in `RequirementScene` and `SceneMarkers`, in each language;
  - quadrant charts: the grammar of `diagrams/quadrant-chart/parser/quadrant.jison` and the rules of `quadrantDb.ts` and `utils.ts` (through Pele's port, above), in `QuadrantLexer` and `QuadrantParser`; the geometry of `quadrantBuilder.ts` and the drawing of `quadrantRenderer.ts`, in `QuadrantScene`, in each language;
  - XY charts: the lexer rules and grammar of `diagrams/xychart/parser/xychart.jison` (as jison compiles them) and the rules of `xychartDb.ts`, in `XyChartLexer` and `XyChartParser`; the chart builder (`chartBuilder/orchestrator.ts`, `components/chartTitle.ts`, `legend.ts`, `axis/baseAxis.ts`, `bandAxis.ts`, `linearAxis.ts`, `plot/barPlot.ts`, `linePlot.ts`) and the bar values of `xychartRenderer.ts`, in `XyChartScene`, in each language;
  - radar charts: the Langium grammar of `packages/parser/src/language/radar/radar.langium` with `common/common.langium` (in the token order of Mermaid's generated lexer) and the rules of `diagrams/radar/db.ts`, in `RadarParser`; the geometry of `diagrams/radar/renderer.ts` and the colours of `styles.ts`, in `RadarScene`, in each language;
  - Sankey diagrams: the lexer and grammar of `diagrams/sankey/parser/sankey.jison` (as jison compiles them), `prepareTextForParsing` of `sankeyUtils.ts` and the rules of `sankeyDB.ts`, ported to `SankeyParser` in each language; the drawing of `sankeyRenderer.ts` (how it runs d3-sankey, node colours, label sides and text, link colour modes) and the styles of `styles.js`, ported to `SankeyScene` in each language;
  - block diagrams: the lexer rules and grammar of `diagrams/block/parser/block.jison` (as jison compiles them) and the rules of `blockDB.ts`, in `BlockLexer` and `BlockParser`; the grid arithmetic of `layout.ts`, in `BlockLayout`; the shapes `renderHelpers.ts` picks for each block type and their sizes, points and intersections (`rendering-util/rendering-elements/shapes/squareRect.ts`, `drawRect.ts`, `composite.ts`, `question.ts`, `hexagon.ts`, `blockArrow.ts`, `rectLeftInvArrow.ts`, `leanRight.ts`, `leanLeft.ts`, `trapezoid.ts`, `invertedTrapezoid.ts`, `circle.ts`, `doubleCircle.ts`, `stadium.ts`, `subroutine.ts`, `cylinder.ts` and `intersect/`), in `BlockShapes`; the link routing of `renderHelpers.ts` and `edges.js` (d3's basis curve through the centres' midpoint) and the colours of `styles.ts`, in `BlockScene`, in each language;
  - architecture diagrams: the Langium grammar of `packages/parser/src/language/architecture/architecture.langium` and `arch.langium` with `common/common.langium` (Chevrotain's token order and longer-alternative rule, the value converter's ARCH_ICON and ARCH_TITLE rules), and the rules of `diagrams/architecture/architectureDb.ts` and `architectureParser.ts`, in `ArchitectureParser`; the sizes and drawing of `architectureRenderer.ts`, `svgDraw.ts` and `architectureStyles.ts` (icon size, padding, labels, dashed groups, triangle arrows) in `ArchitectureScene`, and the five built-in icons of `architectureIcons.ts` as glyph data in `ArchitectureIcons`, in each language;
  - packet diagrams: the Langium grammar of `packages/parser/src/language/packet/packet.langium` with `common/common.langium`, and the rules of `diagrams/packet/parser.ts` (populate and getNextFittingBlock) and `db.ts`, in `PacketParser`; the arithmetic of `diagrams/packet/renderer.ts` and the styles of `styles.ts` (and of `themes/theme-dark.js` for dark mode), in `PacketScene`; the common Langium terminals in `LangiumTerminals`, in each language;
  - C4 diagrams: the lexer rules and grammar of `diagrams/c4/parser/c4Diagram.jison` (as jison compiles them; Copyright (c) 2022 mzhx.meng@gmail.com, MIT) and the rules of `c4Db.ts`, in `C4Lexer`, `C4Parser` and `C4Db`; the layout arithmetic of `c4Renderer.ts` (`Bounds`, `drawInsideBoundary`, `drawRels`) and `svgDraw.ts` (boundaries, relationship lines, labels and markers), the shape choice of `c4ShapeAdapter.ts`, the sizes of the shared shapes it draws with (`rendering-elements/shapes/person.ts`, `roundedRect.ts`, `drawRect.ts`, `cylinder.ts`, `tiltedCylinder.ts`, `subroutine.ts`, `c4LabelHelper.ts`) and the intersections of `intersect/intersect-rect.js` and those shapes, in `C4Scene`, in each language;
  - info diagrams: the Langium grammar of `packages/parser/src/language/info/info.langium` with its token builder (`tokenBuilder.ts`) and `common/common.langium`, in `InfoParser`; the drawing of `diagrams/info/infoRenderer.ts` (its canvas, the text's size, place and anchor) and the version of `infoDb.ts`, in `InfoScene` and `InfoModel`, in each language;
  - Ishikawa diagrams: the lexer rules and grammar of `diagrams/ishikawa/parser/ishikawa.jison` (as jison compiles them) and the rules of `ishikawaDb.ts`, in `IshikawaLexer` and `IshikawaParser`; the fishbone geometry of `ishikawaRenderer.ts` (the head, the spine, the pairs of causes, the spreading of descendants, the bones and their arrowheads, the text wrapping) and the colours of `ishikawaStyles.ts`, in `IshikawaScene`, in each language;
  - event modeling diagrams: the Langium grammar of `packages/parser/src/language/eventmodeling/event-modeling.langium` and its token builder (with Langium's and Chevrotain's token order and longer-alternative rule) and the rules of `diagrams/eventmodeling/db.ts` (`setAst` and `getState`'s swimlanes, boxes and relations), in `EventModelingParser` and `EventModelingLayout`; the drawing of `renderer.ts` and the colours of `styles.js` and of the `em` variables of `themes/theme-default.js` and `theme-dark.js`, in `EventModelingScene`, in each language;
  - treemaps: the Langium grammar of `packages/parser/src/language/treemap/treemap.langium` (in the token order of Mermaid's generated lexer, with its value converter and token builder) and the rules of `diagrams/treemap/db.ts` and `parser.ts` (populate, buildHierarchy, addClass) and `utils.ts`, in `TreemapParser`; the layout and drawing of `diagrams/treemap/renderer.ts` (how it runs d3's treemap, the colour scales, section headers, leaf label sizes, the value format) and the colours of `styles.ts`, in `TreemapScene`, in each language;
  - the theme derivation: `theme-redux-color.js` and `theme-redux-dark-color.js`, ported to `ThemeDerivation.kt` and `ThemeDerivation.swift`, and the neo look's colours and sizes (`Theme.kt`, `Theme.swift`);
  - the source configuration: `preprocess.ts`, `detectInit`, `removeDirectives`, `sanitizeDirective` and `markdownToHTML`'s token mapping, ported to `MermaidSource`, `ConfigReader` and `MarkdownLabel` in each language, and the names of Mermaid's config keys (`configKeys`), in `conformance/tables/mermaid-config-keys.txt` and `MermaidTables.kt` / `MermaidTables.swift`;
  - conformance sources: `conformance/fixtures/mermaid-flowchart/`, `mermaid-sequence/`, `mermaid-state/`, `mermaid-class/`, `mermaid-er/`, `mermaid-pie/`, `mermaid-gantt/`, `mermaid-mindmap/`, `mermaid-timeline/`, `mermaid-gitgraph/`, `mermaid-journey/`, `mermaid-quadrant/`, `mermaid-xychart/`, `mermaid-radar/`, `mermaid-sankey/`, `mermaid-block/`, `mermaid-architecture/`, `mermaid-packet/`, `mermaid-kanban/`, `mermaid-requirement/`, `mermaid-c4/`, `mermaid-info/`, `mermaid-ishikawa/`, `mermaid-eventmodeling/` and `mermaid-treemap/`, and the fixtures whose `provenance` names a Mermaid test, taken from Mermaid's tests, docs and demo pages, with Mermaid's recorded output (`mermaid-db.json`, `theme.json`).
- License: MIT

```
The MIT License (MIT)

Copyright (c) 2014 - 2022 Knut Sveidqvist

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## js-sequence-diagrams

- Source: https://github.com/bramp/js-sequence-diagrams; Mermaid's `sequenceDiagram.jison` says it is based on its jison grammar
- Used for: through Mermaid's grammar, the sequence diagram lexer and parser (`SequenceLexer` and `SequenceParser` in each language)
- License: Simplified BSD

```
Copyright (c) 2012-2013, Andrew Brampton
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

## khroma

- Source: https://github.com/fabiospampinato/khroma, version 2.1.0 (the colour library Mermaid 12.2.0 uses); the license text below is the `license` file of the `khroma@2.1.0` npm package
- Used for: the colour parsing and maths of the theme derivation, ported to `ThemeColor.kt` and `ThemeColor.swift`.
- License: MIT

```
The MIT License (MIT)

Copyright (c) 2019-present Fabio Spampinato, Andrew Maney

Permission is hereby granted, free of charge, to any person obtaining a
copy of this software and associated documentation files (the "Software"),
to deal in the Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, sublicense,
and/or sell copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER
DEALINGS IN THE SOFTWARE.
```

## marked

- Source: https://github.com/markedjs/marked, version 16.4.2 (the Markdown library Mermaid 12.2.0 uses); the license text below is the Marked section of the `LICENSE.md` file of the `marked@16.4.2` npm package
- Used for: the inline lexer of Markdown labels (`Lexer.inlineTokens` and the `Tokenizer`'s escape, tag, link, reflink, emStrong, codespan, br, del, autolink, url and text rules), ported to `MarkedInline.kt` and `MarkedInline.swift`.
- License: MIT

```
Copyright (c) 2018+, MarkedJS (https://github.com/markedjs/)
Copyright (c) 2011-2018, Christopher Jeffrey (https://github.com/chjj/)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
```

## js-yaml

- Source: https://github.com/nodeca/js-yaml, version 4 (the YAML library Mermaid 12.2.0 bundles for frontmatter; merfolk's reader is checked against Mermaid's own parse); the license text below is the `LICENSE` file of the `js-yaml@4.1.1` npm package
- Used for: the rules of its loader (`readFlowCollection`, `readPlainScalar`, `readDocument`) for the frontmatter, followed in `ConfigReader.kt` and `ConfigReader.swift`.
- License: MIT

```
(The MIT License)

Copyright (C) 2011-2015 by Vitaly Puzrin

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
```

## dayjs

- Source: https://github.com/iamkun/dayjs, version 1.11.23 (the date library Mermaid 12.2.0 uses for Gantt charts), through Pele's port (above); the license text below is the `LICENSE` file of the `dayjs@1.11.23` npm package
- Used for: strict parsing against a format (the `customParseFormat` plugin), formatting (with the `advancedFormat` and `isoWeek` plugins and the English locale) and `add`, ported to `GanttDates.kt` and `GanttDates.swift`.
- License: MIT

```
MIT License

Copyright (c) 2018-present, iamkun

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## d3

- Source: https://github.com/d3/d3-time (3.1.1), https://github.com/d3/d3-time-format (4.1.1), https://github.com/d3/d3-scale (4.0.3) and https://github.com/d3/d3-array (3.2.5), the versions Mermaid 12.2.0 uses, through Pele's port (above); https://github.com/d3/d3-hierarchy (3.1.3) and https://github.com/d3/d3-format (3.1.3), the versions Mermaid 12.2.0 uses, directly; the license text below is the `LICENSE` file of each of those npm packages (they are the same)
- Used for: the time intervals and their `every`, the time scale's ticks and `tickStep`, and the English time format, ported to `GanttAxis.kt` and `GanttAxis.swift`; d3-array's `ticks` (`tickSpec`) and d3-scale's linear scale (`bimap` with `interpolateNumber`) and band scale (`rescale`), as Mermaid's XY chart axes call them, ported to `XyChartScale.kt` and `XyChartScale.swift`; d3-hierarchy's hierarchy, sum, sort and squarified treemap with its paddings and rounding (`src/hierarchy/index.js`, `sum.js`, `sort.js`, `eachBefore.js`, `eachAfter.js`, `iterator.js`, `leaves.js`, `src/treemap/index.js`, `squarify.js`, `dice.js`, `slice.js`, `round.js`), ported to `TreemapLayout.kt` and `TreemapLayout.swift`; d3-format's `format` in its default locale (`src/locale.js`, `formatSpecifier.js`, `formatTypes.js`, `formatDecimal.js`, `formatPrefixAuto.js`, `formatRounded.js`, `formatGroup.js`, `formatTrim.js`), ported to `D3Format.kt` and `D3Format.swift`.
- License: ISC

```
Copyright 2010-2026 Mike Bostock

Permission to use, copy, modify, and/or distribute this software for any purpose
with or without fee is hereby granted, provided that the above copyright notice
and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH
REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND
FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT,
INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS
OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER
TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF
THIS SOFTWARE.
```

## d3-sankey

- Source: https://github.com/d3/d3-sankey (0.12.3, the version Mermaid 12.2.0 uses), `src/sankey.js`, `src/align.js` and `src/sankeyLinkHorizontal.js`; the license text below is the `LICENSE` file of the `d3-sankey@0.12.3` npm package
- Used for: the Sankey layout (node values, depths and heights, columns by alignment, the initial breadths and the six relaxation passes with their collision resolution, link breadths) and the horizontal link curve, ported to `SankeyLayout.kt` and `SankeyLayout.swift` and used in `SankeyScene` in each language; d3's `schemeTableau10` colours (d3-scale-chromatic, ISC, as d3 above) are the Sankey node colours in `SankeyScene`.
- License: BSD-3-Clause

```
Copyright 2015, Mike Bostock
All rights reserved.

Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this
  list of conditions and the following disclaimer.

* Redistributions in binary form must reproduce the above copyright notice,
  this list of conditions and the following disclaimer in the documentation
  and/or other materials provided with the distribution.

* Neither the name of the author nor the names of contributors may be used to
  endorse or promote products derived from this software without specific prior
  written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

## V8

- Source: https://github.com/v8/v8, `src/date/dateparser.h`, `dateparser-inl.h` and `dateparser.cc` (JavaScript's `Date.parse`, which Mermaid uses for a Gantt start date that does not fit the date format), through Pele's port (above); the license text below is V8's, as Node.js 24.21.0's `LICENSE` file carries it
- Used for: the date string parser (ES5 ISO strings and the legacy forms), ported to `GanttDates.kt` and `GanttDates.swift`.
- License: BSD-3-Clause

```
Copyright 2014, the V8 project authors. All rights reserved.
Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
      notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
      copyright notice, this list of conditions and the following
      disclaimer in the documentation and/or other materials provided
      with the distribution.
    * Neither the name of Google Inc. nor the names of its
      contributors may be used to endorse or promote products derived
      from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

## Kotlin standard library and JetBrains annotations (the command-line jar only)

- Source: https://github.com/JetBrains/kotlin (`org.jetbrains.kotlin:kotlin-stdlib`) and https://github.com/JetBrains/java-annotations (`org.jetbrains:annotations` 13.0, which the standard library depends on)
- Used for: nothing is ported from them. The `merfolk check` jar (`kotlin/merfolk-cli`, `./gradlew :merfolk-cli:cliJar`) bundles both, unchanged, so it runs with `java -jar` alone; the published libraries do not bundle them, they depend on them. The jar carries this file and merfolk's licences in `META-INF/merfolk/`.
- License: Apache-2.0, the same text as [LICENSE-APACHE](LICENSE-APACHE)

```
Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
