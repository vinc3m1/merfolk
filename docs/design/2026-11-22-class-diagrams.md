# Class diagrams

How merfolk parses, lays out and draws Mermaid class diagrams, in both cores. Part of milestone 5 of the [native architecture doc](2026-11-16-native-architecture.md), on the shared plumbing of the [diagram families design](2026-11-22-diagram-families.md).

- **Date**: 2026-11-22T04:57-08:00
- **Status**: built in Kotlin and Swift; every class fixture passes in both, with no decimal difference between them.
- **Revised**: 2026-11-22T05:36-08:00 (which text keeps Pele's line heights; self-relations: labels side by side and loops spread by a marker's height, unlike Pele)
- **Revised**: 2026-11-22T08:45-08:00 (visual audit against Mermaid 12.2.0: dashed and dotted lines 2 on, 2 off as the neo look draws them; compartment dividers as wide as the outline; see docs/research/2026-11-22-visual-audit.md)
- **Revised**: 2026-11-30T01:00-08:00 (phone fit: an earlier turn is kept or undone by the shared rule, FlipPolicy (the phone-fit design, "Hysteresis and streaming"), where it was ignored outside streaming)
- **Revised**: 2026-12-09T01:21-08:00 (the `mermaidDb` comparison applies a model of DOMPurify to merfolk's strings (conformance/README.md, "Labels Mermaid sanitised"): the three `html-label` fixtures agree, so all 602 do; the rule that made every difference inside a class with `&lt;` HTML is gone)

## Result

- **Agreement with Mermaid 12.2.0**: on the 602 harvested class sources (`conformance/fixtures/mermaid-class/`), all agree in both languages: Mermaid accepts 532 and rejects 70, and strict mode does the same on all 602. Three have a relation label `< owns`, which Mermaid's DOMPurify writes as `&lt; owns`; they were `html-label` until the comparison modelled DOMPurify (2026-12-09).
- **Random sources**: on 43,000 generated class sources (statement templates with mutations, and token soup), each recorded with Mermaid, both cores give Mermaid's verdict on every one and Mermaid's database on every accepted one, apart from 168 where only DOMPurify differs. The test is `ClassDiffTest.kt` / `ClassDiffTests.swift`, off unless `MERFOLK_CLASS_DIFF` names the recorded file.
- **Pele's `wrapComponents`** (`src/layout/components.ts`) is bit-identical to Pele `3a2f075` in both ports on 1,500 inputs of two to six parts (851 of them wrapped), with Pele's class option `apart` on most (`tools/layout-bakeoff/components.mjs`).
- 26 hand-written fixtures in `conformance/fixtures/class-diagram/` pin diagnostics, the model, Mermaid's database, the scene, the streaming session and the size guess.

| Category | Kotlin | Swift |
|---|---|---|
| `agree` | 602 | 602 |
| any other | 0 | 0 |

## Parser

**A port of the lexer as jison compiles it.** `ClassLexer` has the 99 rules of `classDiagram.jison` in their order, the start conditions and the rules each may use (the compiled `conditions` table), first match wins, and the `\b` jison adds after a rule that ends in a word character. That last one decides real cases: `\s*o\b` is aggregation only before a word boundary (`obj` is a name, `o--` a marker), `note\b`, `link\b`, `class\b` are keywords only as whole words, and keywords win even inside backquotes (`` `link` `` is the `link` keyword, which Mermaid then rejects). The end of input follows jison too: the first call at the end still tries the rules, so a rule that matches nothing (`[^"]*` in a string, `[^(]*` after `call`, `[^\}]*` in an accessibility block) returns its token instead of `EOF`.

**The grammar by hand.** jison's LALR(1) grammar comes down to `classDiagram NEWLINE items EOF`, with `items = item (NEWLINE item)* NEWLINE?`, and namespace bodies the same with class, note and namespace items only. The parser reads that with one token of look-ahead and calls the database in the order jison's reductions do (a class is added when `class X` is read, its members when its body closes, a namespace's classes when it closes). Namespaces nest on an explicit stack of frames. jison's other start rule, `start: statements`, matters once: a source that starts with `classDiagramX` (a class name, the detector's prefix) is accepted exactly when its statements end at the end itself with no `EOF` token, which only happens when the input ends inside an accessibility description or value or right after `call`. merfolk reads that too.

**Mermaid's entity encoding.** `encodeEntities` turns `#name;` into `ﬂ°name¶ß` before the lexer, so `#amp;` in a member line is text (no `;` is left to end the label) and `#x;` at the start of a member is not the `#` visibility. `ClassEntityText` encodes the same way, with a map back to source offsets; the model holds what the oracle's projection decodes them to.

**Mermaid's database.** `ClassParser` follows `classDb.ts`: generics split at the first `~`, `addMember`'s annotation, method and attribute rules, `ClassMember`'s method pattern (in one pass, as Pele does), lollipop interfaces, namespaces with their made-up ancestors, `defineClass` applying styles by substring of the CSS classes (so `classDef def` styles every class, whose CSS classes start with `default`), and the `classId-` rule for ids that start with a digit. Two places where Mermaid's database throws are errors of the family's own: an annotation statement before its class (`MF1301`) and a method without a method's shape (`MF1302`).

**Not ported**: DOMPurify (`sanitizeText`), as for flowcharts (parser choice 3); the `mermaidDb` comparison applies a model of it to merfolk's strings, and a difference only in HTML the model does not reach is `html-label`. A member line `A : <<interface>>` is the visible case: DOMPurify turns it into the member `<>`, while merfolk keeps the annotation.

**Lenient mode** (the views) skips a bad statement to the end of its line, closes a namespace the input ends inside (keeping its classes in it), keeps the members of an unclosed class body, and keeps an empty namespace, each with a warning.

## Model

`ClassModel` holds what ClassDB holds, in its order: classes (id, generic, label, CSS classes, members and methods, annotations, styles, namespace, link, callback, tooltip), relations (both markers, line type, cardinalities, label), notes, namespaces, lollipop interfaces, classDefs, direction and accessibility. The model's parts are internal (Kotlin) and `package` (Swift) while their API settles; only the class and `DiagramModel`'s members are public. Element ids come from the source and Mermaid's own counters, which only grow as text is appended: `class:<id>`, `note:note<n>`, `interface:interface<n>`, `edge:<id1>-><id2>#<n>` (n counts earlier relations between the same two ids), `link:note<n>` for a note's line to its class, and `cluster:<namespace>`.

## Layout and scene

**Pele's class renderer.** `ClassScene` follows `src/diagrams/class/render.ts` and `graph.ts` at `3a2f075`: the graph it draws (namespaces first, then classes, notes and interfaces, with each interface in its class's namespace), the class box (title compartment with annotations above the bold title, then attributes, then methods, with Pele's paddings and line heights), the room it makes (a class widened for crowded sides, longer ranks when there are cardinalities, a self-relation as a loop beside the box), the spreading of edge ends along a side and the straight run under a cardinality, the cardinalities beside their ends, namespace titles kept clear of crossing edges, and the compound layout with Pele's class spacing (40, 56, 72 with cardinalities) and `apart`. Text comes from the host's measurer in one batch. In a class box Pele's line heights hold (`round(size * 1.5)` for the title and each member line) unless the measurer's lines are taller; everything else takes the measurer's height as it is, as flowchart labels do: edge labels, namespace titles, notes and lollipop labels, where Pele's `layoutLabel` gives `round(size * 1.5)` a line (1.3 for wrapped lines). So with labels or notes merfolk's ranks are a little closer than Pele's (on the test measurer an edge label is 17 high where Pele's is 18, a one-line note 31 where Pele's is 34), and the boxes below them move up by a few points; without them the class boxes match Pele's exactly.

**Self-relations** follow Pele's loops beside the box, with two changes, since Pele's draws several on one class over each other: each later loop starts and ends 12 points further from the middle (Pele's 6, half a marker's height), as far as the box's height allows, and the labels sit side by side beyond the outermost loop, in loop order (Pele moves each only 8 points right, at the same height). On a class too short for the spread, the inner loops' markers still touch.

**Markers** are Mermaid's (`SceneMarkers`): the open triangle (inheritance and realization), filled and open diamonds, the dependency arrow and the lollipop ring, with Mermaid's line offsets. Lines are Mermaid's `strokeWidth`, dashed 2 on and 2 off for `..` and for a note's link, as Mermaid 12.2.0's neo look draws every dashed or dotted edge (`generateDashArray`); compartment dividers are as wide as the box's outline (visual audit, 2026-11-22).

**Colours**: each class takes a palette slot in declaration order, `bkgColorArray[k]` and `borderColorArray[k]`, as Mermaid 12.2.0's redux-color does for class boxes. Neo-lite's palette has no tokens for namespaces and notes, so they use the closest it has: a namespace is `mainBkg` with an `edgeLabelBackground` outline (Mermaid's `clusterBkg` #F9F9FB and `clusterBorder` #BDBCCC), a note palette slot 7 (yellow, whose border is Mermaid's `noteBorderColor` #FACC15). Adding Mermaid's `noteBkgColor`, `noteBorderColor`, `clusterBkg` and `clusterBorder` to the palettes would draw them exactly; it touches the shared theme and both renderers' palettes, so it is left for the families together.

**Phone fit** follows Pele's class renderer under `LayoutPolicy.ADAPTIVE`, with the viewport's readable width as Pele's `maxWidth`: a left-to-right or right-to-left diagram that does not fit is drawn top-down when the width is under Pele's 640 breakpoint and that is narrower (`flipDirection`; after a turn it stays or turns back by the shared rule, `FlipPolicy`, the breakpoint barring only a new turn, and holds while streaming), a crossed namespace gives up its title room when that is narrower (`compactSpacing`), and disconnected parts move into rows (`wrapParts`, a new report name).

**Reading order**: namespaces first, then classes, notes and interfaces by rows along the flow, then relations.

## Streaming

A class body is one statement from `class` to its `}` and line break, as `StatementKind.DECLARATION` says; a namespace's opening, its items and its `}` are statements of their own. A statement is complete only when the source holds its line break: the `\n` Mermaid appends does not count. So a namespace appears with its first complete class, the classes in an unclosed namespace are drawn in it, and ids never change while text is appended.

## Not done

- DOMPurify, as for flowcharts.
- Entity codes (`#quot;`) are drawn as written, as flowchart labels are.
- Mermaid's `click` callbacks are data only, as for flowcharts.
- Pele's monospace member option and KaTeX in labels.
