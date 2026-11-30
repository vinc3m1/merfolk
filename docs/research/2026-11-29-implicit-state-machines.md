# Implicit state machines: an inventory of both ports

- **Date**: 2026-11-29T23:15-08:00
- **Reviewed**: main at `e960128d9`, all source in both ports: the Android view layer and demo app, the UIKit and SwiftUI views, both cores (api, parsing, text, theme, runtime), all 21 family lexers, parsers and model builders, layout (planner, Pele) and scene code, and `tools/`.
- **Method**: six independent read-only audits, one per area, each reading Kotlin and Swift side by side. One audit checked its streaming finding with throwaway JVM probes against the built core jar, over every prefix of every conformance source. One checked its "faithful to Mermaid" verdicts against a Mermaid 12.2.0 source clone. The coordinator re-read the code behind each bug below.
- **Status** (2026-11-30T02:30-08:00): fixed on main:
  - the five bugs in section 1, plus three of the smaller items there: the lost `afterComplete`, the Android gesture under new content, and architecture's flip that the views never passed back;
  - items 1 to 6 of section 2: the render loops' pending and applied types, the parse's "held" flag behind the streaming shortcut, `FlipPolicy` (every family follows the flowchart's rule), the Class parser's `Phase`, the Android `Gesture`, the C4 parser's frames;
  - the dead state in section 3, apart from `openDepth` and Sequence's `blockDepth`, which are kept because computing them each time is quadratic on hostile input.

  Fixed 2026-11-30T11:48-08:00: iOS deferred restore and zoom, with Compose's state, which had the same one-slot flaw. One rule on all four views and in both states (a restore replaces what waits; a waiting restore takes a later zoom's scale), the SwiftUI state carries a zoom still waiting in a view that goes, and `lastReported` is reset for new content and a nil viewport is published (see the pan and zoom design's revision of that time).
- **Status** (2026-11-30T14:00-08:00): everything in this inventory is fixed on main. Since the status above:
  - the palette cache is one reference in the Kotlin core (iOS has no such cache);
  - Compose and iOS end a gesture under new content as the Android View does (iOS's UIKit pan also carried on);
  - section 2 item 7: the fit ladder and the class layout return result types, and the rungs are an enum;
  - section 2 item 8: `PositionedEdge` is a route or a loop, the XY chart's axes are one value each, and the Langium matchers return a `TerminalMatch`, with Pie and Radar on the shared terminals;
  - section 2 item 9: the Gantt, Journey, Timeline, Quadrant and XY chart lexers report their end state.

  Two bugs turned up along the way, both fixed: an `accDescr {` with no `}` yet now holds back what follows it in Pie and Radar too, as in Packet and Architecture; and Timeline accepts a description block straight after a closed one on the same line, as Mermaid 12.2.0 does.
- **What counts**: behaviour whose states and transitions exist but are not modelled by one named type. That means several booleans, nullables or counters that together encode a mode; Int "phase" constants; call-order rules; latches; out-parameters held in fields. Lexer condition stacks ported from jison are listed as already explicit.

## Verdict

Five of the machines have reachable bugs, all in streaming and the views. Four of the five are in the two render loops. In the parsers and layout, nearly everything is guarded, or copies mermaid.js's own shape on purpose. The ports agree almost everywhere; the few differences are in the tables below.

## 1. Reachable bugs

| # | Bug | Where | Ports | Effect |
|---|---|---|---|---|
| 1 | **iOS: the render loop changes its state after an await with no check that it is still current.** `updateStream` and `renderResult` are nonisolated async functions, and the package uses Swift 6 language mode without `NonisolatedNonsendingByDefault`. So their `Task.isCancelled` check runs on the render queue, before the hop back to the main actor. If a cell is reused (`setSource(B)` with a new content id, or `clear()`) during that hop, `render` still applies A's result: A's diagram, `appliedSequence = 1`, the same target. B's first request is also sequence 1, so `showKnown` decides it is already on screen and B is never laid out. The parse half of the same window can set `request` from the old stream, wipe the new task's `inFlight`, or store the old source in `stalled`. | `swift/Sources/MerfolkUIKit/MermaidRenderLoop.swift` `render(_:)` 215–260 | Swift only. Kotlin's `withContext` cancels promptly on return, and the loop checks `job === self`. | A reused row shows the previous message's diagram until a resize or a different source arrives. The window is small, but a busy main thread is the normal case in a list. |
| 2 | **Both: a source whose parse ran out of time comes back after a newer one.** `stalled` is cleared only by `startContent`, `attach` and `cancel`, never when a newer source of the same content is taken. Sequence: complete S1 times out (MF3012), S2 renders fine, then the view is detached and re-attached, or `restart()` runs (font or Dynamic Type change). `cancel()` puts `stalled` (S1) back into `update`, so S1 renders over S2. After that, `setSource(S2)` returns early as "nothing new". | `MermaidRenderLoop.kt` 83, 179–208, 267; `MermaidRenderLoop.swift` 64, 161–190, 235 | Both | The wrong diagram stays on screen, or an MF3012 about old text sits over a good diagram. It needs a parse past the 2 s deadline, so it is rare. No test covers it. |
| 3 | **iOS: SwiftUI keeps re-parsing a source that timed out.** The "nothing new" guard in `setSource` checks `update`, `request` and `inFlight`, but not `stalled`. After a stall all three are nil, so every `updateUIView` starts another parse of up to 2 s. That breaks the documented "try again on restart or attach" rule. | `MermaidRenderLoop.swift` 90 (Kotlin 104 has the same guard; how often Compose calls it was not checked) | Swift confirmed; Kotlin likely | At least two wasted parses per stall. |
| 4 | **Both: the streaming shortcut copies the "can a statement complete here" rule by hand, and the copy is wrong.** `mayComplete` assumes that only `\n`, `\r`, `;`, `}` or the character after `end` can complete a statement. Statements that are complete but held (held words, a newline a link may still take over, headers that need their next token, block-beta's space-separated blocks) complete on any character. Reproduced on 1,325 of 6,053 conformance sources. Examples: `block-beta\n  a` then `a b`; `stateDiagram-v2\nA\ndirection L\n` then `x`; `graph TD A`. | `api/StreamingSession.kt` 136–140, 227–234; `Api/StreamingSession.swift` 163–166, 287–301 | Both, the same | Latency only: the statement is drawn one separator later, and the final render is right. The doc comment is false, and `theFastPathNeverChangesTheAnswer` passes only because its samples avoid these inputs. |
| 5 | **Android: the default error text keeps its old colour and width.** `errorLayout` bakes in the paint colour and the wrap width, but is cleared only when the state changes. The `style` setter, `onConfigurationChanged` and `onSizeChanged` only invalidate. | `MermaidView.kt` 209, 512, 744–761 | Android | Toggle "Dark" in the demo while a broken sample shows: the error text keeps the previous scheme's red. |

Smaller reachable issues, all cosmetic or rare:

- **Android `cancel()` drops `afterComplete`.** The merge at `MermaidRenderLoop.kt:206` keeps `waiting.afterComplete || back.isComplete` and loses `back.afterComplete`. Swift's merge (`MermaidRenderLoop.swift:186`) is the same. A held flowchart direction can then carry into what should be a new stream.
- **Android: diagram lost mid-gesture.** When new content arrives while a finger is down, `stateChanged` stops the motion but never calls `endDrag()`. A pulled edge stretch stays drawn, and stale drag and pinch fields make the next diagram jump on the first move (`MermaidView.kt` 226–242, 522, 769–843).
- **iOS: deferred restore and zoom disagree between layers.** `MermaidViewportState` keeps a pending restore and a pending zoom separately. `DiagramViewport.pending` is one slot, and the last write wins. With `restoring: saved` plus `.onAppear { zoom(to: 2) }`, the saved centre is lost when the view has no diagram yet. A pending zoom is also dropped when a view is reused (`DiagramViewport.swift` 151, 381–428; `MerfolkSwiftUI.swift` 462–536).
- **Both: architecture's "keep the earlier flip" rule never runs in the views.** The host passes an earlier flip decision back only for LR or RL diagrams (`MermaidRenderer.kt:868-878`, `MermaidRendering.swift:1135`). Architecture diagrams and mindmaps have no direction, so their `prior?.flipped` branches never run inside the views, though they do through `Merfolk.scene(prior:)`. While a wide architecture diagram streams, its grid can turn and turn back between updates.
- **Android: the palette cache can tear across threads.** `MermaidDiagram.palettes()` keeps a key and a cache in two unsynchronized fields, but `draw` is documented as callable from any thread.

## 2. Worth making explicit

Ranked by value. Each entry says what the single type would replace.

1. **The two render loops' pending and applied state.** Today the pending source is spread over `update`, `inFlight`, `stalled`, `request == null` and `job`/`task`. What is on screen is spread over `appliedSequence`, `appliedTarget` and `layoutStalled`; zeroing these is also how a re-layout is asked for. One sealed type, mirrored in both ports, would cover both: `Pending { None; Waiting(u); Parsing(id, taken, waiting?); TimedOut(u) }` plus `Applied(seq, target, timedOut)?`. On iOS, a phase id checked after every await fixes bug 1. The minimal fix is `guard !Task.isCancelled, stream === str` after each await. "A newer source makes a timed-out one obsolete" then becomes one transition, which fixes bugs 2 and 3.
2. **Whether a statement is held as well as complete.** The parse should report that the last statement is complete but held, for example as a flag on `ParseResult` or the last `StatementSpan`. `mayComplete` then returns true after a held parse, instead of keeping a second copy of every family's rules (bug 4).
3. **The flip decision across renders.** The only shared type is `AdaptationDecision(flipped)`. Each family implements its own rule:

   | Families | After a flip |
   |---|---|
   | Flowchart | Turns back when it fits again (hysteresis × 1.15), and holds the flip while streaming |
   | Class | Ignores the earlier decision |
   | Architecture | Holds the flip only while streaming, which the views never trigger |
   | State, gitGraph, mindmap, timeline | Keeps the narrower layout, so in practice it stays flipped |
   | Requirement | Stays flipped (it never turns back) |

   So a state diagram stays turned after a phone is rotated to landscape, and a flowchart turns back. The host also has its own copy of the "can flip" check. One `FlipPolicy` type, shared by every family and by the hosts, would fix the inconsistency. Whether every family should turn back is a product decision.
4. **The Class parser's statement phase.** `Frame.phase` is 0/1/2 plus `openingNewline` and `pendingStart`. Three nesting stacks must agree: the parser's frames, ClassDB's `namespaceStack`, and the lexer's conditions (`ClassParser.kt` 216–406, 795–850). An enum (ExpectItem / AfterItem / AfterSeparator) and one frame type per namespace would cover it.
5. **The Android touch gesture.** The `Drag` enum plus about 12 fields. `Drag.HORIZONTAL` is reused to mean "owned, pan both axes" after a pinch. A sealed `Gesture` would give one reset point, which the mid-gesture issue above needs.
6. **The C4 parser.** It keeps `prev`/`sep`/`opener` as parallel arrays with four Int constants (`C4Parser.kt` 33–160). One frame record holding an enum would replace them.
7. **PlannerAdapt's fit ladder.** "Nothing to do" and "stopped or failed" both return null, and only the sticky `error` field tells them apart. A result type would stop a future caller from forgetting to check `error`.
8. **Results flattened into one type.**
   - `PositionedEdge` is a route or a self-loop, told apart by `loop >= 0`, which three scene builders check by hand.
   - The XY chart's X axis is a band or linear axis spread over five fields; Mermaid's own model is a real union.
   - `LangiumTerminals.failure` and `heldFrom` are out-parameters held in fields. Callers reset them before matching, and save and restore them around probes, and Pie keeps its own copy of the same mechanism.
9. **"The input ended inside a lexer mode".** The Outline and Requirement lexers return their end state. Gantt, Journey, Timeline, Quadrant and XyChart infer it from token positions instead.

## 3. Guarded or just untidy

These are representable but not reachable, or faithful to mermaid.js. Listed so the inventory is complete.

- **Views**:
  - Android: the `measuring` re-entry latch, and the deferred zoom (`pendingRestore`, `pendingScale`) applied by the `syncViewport()` getter, which has side effects. `DiagramViewport` follows the fit until the user moves it (`isUserTransformed`), which is coherent.
  - `renderFailed` doesn't resubmit a waiting update; that needs an escaping OOM.
  - iOS: width planning (∞ inside an optional, plus `unboundedPending`), the "fresh view" check that reads the old source before it is assigned, `lastReported` never reset, and the SwiftUI `@State` mirror coalescing states (by design).
  - `DiagramViewport.update()` re-sets the zoom on every state change, even mid-pinch. A possible jump while pinching a streaming diagram, not checked on a device.
- **Core**:
  - Swift's "faulted but still running" `fault` flag: Kotlin throws instead. Swift can set `current` before the fault is checked, which is practically unreachable.
  - `ParseContext` has `stopped`/`rejected` plus a second stop channel through `Control`, from `MarkedInline` (a budget sweep found no leak).
  - The YAML reader keeps its flow phases as Ints and returns values through `lastPending`/`lastNextLine`.
  - The JSON reader keeps its state as an Int over four parallel stacks.
  - `OutlineLexer`'s Int modes end in `else = ICON`.
  - `ShapeData` and `EdgeData` results are three nullables, where all-null means a valid cluster.
  - `Control` (Kotlin's `workUsed` and `stopReason` are not `@Volatile`).
  - `check-parity.py` strips comments with `split("//")`, so a `"https://…"` string hides the rest of its line.
- **Parsers**:
  - The State parser's lexer STRUCT stack and the parser's `blocks` are reconciled only in recovery. Swift must copy `Block.doc` back on three close paths, a risk only in Swift.
  - Flowchart: the `pending*` fields form an untyped union.
  - Sequence: `currentBox` and `blockDepth` repeat what `frames` already says. `lastCreated`/`lastDestroyed` copies Mermaid's if/else-if.
  - Block: `Item(kind: Int)` is one bag for six statement kinds.
  - ER: side-channel flags, `-(k+1)` returns, and a Kotlin `Any` list where Swift has an enum.
  - Gantt: the per-task lifecycle is kept in parallel arrays run to a fixed point (a 1:1 copy of ganttDb).
  - gitGraph: a duplicate commit id breaks the head invariant, as in Mermaid.
  - Architecture: a NUL sentinel for duplicates.
  - Smaller flags: Kanban's `misplaced` warning, Radar's `labelFailed`, and many signed-int statement results.
- **Layout and scene**:
  - Pele's `CNode`/`CEdge` are input and output at once, and the layout rewrites inputs. It is safe because every attempt builds fresh nodes, an unwritten rule.
  - Pele's snapshot and restore don't restore everything, and Kotlin aliases the route arrays where Swift copies them. That is a latent difference between the ports.
  - Gantt times use −∞ for unset and NaN for invalid.
  - The XY chart's text cache must be asked, then measured, then read. On a miss, Kotlin crashes and Swift returns zero.
  - The C4 layout keeps five parallel stacks.
  - The sequence pre-pass shares activation state with the main pass.
  - `SceneBuilder` returns a cut-short scene that is told apart only by `stopReason`.
  - Kotlin's `EdgePath` decoder lacks Swift's bounds checks.
- **Dead state** (both ports): `C4Db.depth` (written, never read), `FlowParser.spaceAfterGroup` (written, never read), `FlowParser.openDepth` (always equals the count of non-skipped blocks), C4Config's `wrapDirectives` (never changes the result), and gitGraph's `titleSet`/`accTitleSet`/`accDescrSet` (they only repeat the strings).

## 4. Already explicit

`MermaidState`, `RenderControl`, `RenderPool` and the headless in-flight claims, `MermaidStream`'s stream boundary, and the `FlowLexer` `LexState` enum. These are condition stacks ported from jison, keyed by Int:

- the Sequence, State, Class, Block, C4, Gantt, Quadrant, XyChart and Requirement lexers;
- the ER lexer, which flattens the stack into a single Int, validly;
- the Journey and Timeline lexers, which are straight-line code;
- the gitGraph and Sankey lexers, which keep no state.

Family detection (`DiagramFamily`, `Families`) has nothing implicit.
