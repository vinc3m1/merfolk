# Testing

How merfolk is tested, one section per kind of check. The conformance corpus (`conformance/README.md`) locks behaviour; the sections here say what else guards it.

## Invariant tests

- **Date**: 2026-11-27T16:25-08:00

Rules that must hold for every diagram, checked on seeded random diagrams of all 21 families in both languages. Where the conformance corpus pins exact output for hand-picked sources, these tests pin properties for thousands of sources nobody wrote by hand, so a refactor that breaks a property anywhere fails even when no fixture covers that case.

### What it guards

Every family gets the same thirteen checks (`UniversalInvariantsTest.kt`, `UniversalInvariantsTests.swift`):

1. The source parses without errors, to a model of its family.
2. The scene is drawn, with no error.
3. Element ids are unique, and they are the model's element ids in the model's order.
4. Every element has an accessibility label that is not blank, and the reading order is a permutation.
5. Every number drawn is finite, and every element's bounds are on the canvas.
6. An element's parent is a cluster that holds it.
7. Every element is drawn by a draw group, and every draw group belongs to an element.
8. Hit testing a point inside each element (and inside its label box) finds that element, or one that hit testing's documented priority puts first (a node before a label, a label before a line, a line before a cluster; among equals the nearer, among clusters the smaller).
9. Two runs give byte-identical scenes and models; so do two phone fits.
10. Light and dark palettes have the same tokens, every token painted has a colour in both, and swapping the theme's palettes changes nothing but the palettes.
11. The size estimate is finite, at most the width asked for, and not zero for a diagram with elements.
12. Fitting to a phone (358 points, adaptive), to a narrow streaming view with the turn held, and (sequence diagrams) the transcript keeps every element; the phone report says it fits exactly when its text stays readable, and a diagram readable as authored is not adapted.
13. Streaming the source one character at a time never loses an id or changes an element's kind, and the final update draws the authored scene. Every other source streams with the session's fast path off, so every prefix is parsed, as when a token brings a line break into a statement that is still open; that is where the session must hold its last render rather than draw less. The flowchart generator breaks some edges across lines (`A\n--> B`, `A -->\nB`) with nodes first named there, ends some statements with `;`, and writes some flowchart and state sources with CRLF line ends.

Each family also has its own checks (`FamilyInvariantsTest.kt`, `FamilyInvariantsTests.swift`):

| Family | Checks |
|---|---|
| Flowchart, state, ER, mindmap | Nodes do not overlap; each edge ends on its two ends' outlines (within 0.5) |
| Class, requirement | Boxes do not overlap; each relation (and a class note's link) ends on its two ends' outlines (within 0.5) |
| Block | Siblings do not overlap; edges end on their blocks' outlines (within 1) |
| Architecture | Services do not overlap; each edge leaves and enters at the side it names |
| C4 | Elements do not overlap; each relationship ends on its two shapes' outlines (within 0.5): the box's, or one the shape paints (a person's head or body, a database's or a queue's curved end) |
| Git graph | Commit dots do not overlap; commits run in order along the flow; each branch keeps one lane |
| Sequence | Participants left to right; messages top to bottom, each between its lifelines; activations on their lifeline; notes left of, right of or over what they say; block frames hold their messages |
| Pie | Slices of at least 1% sweep angles in proportion to their values and add up to the full turn; smaller ones have no slice; legend rows in order |
| Gantt | Rows top to bottom; bars map time to x by one straight line (within d3's rounding) and stay on the axis; a task `after` another starts where that one ends |
| XY chart | Bar lengths and line points follow their values by one straight line; points in category order |
| Radar | Curve points' distances from the centre follow their values by one line |
| Quadrant | Each point's dot sits exactly where its x and y put it |
| Sankey | Node heights and link widths are proportional to the flow; links run from the source's right side to the target's left side |
| Packet | Pieces do not overlap, follow bit order and are as wide as their bits |
| Timeline, journey, kanban | Periods, tasks and columns left to right; events and cards below in order, inside their column; journey faces higher for higher scores; reading order follows |
| Mindmap, packet | Reading order follows the model (depth first, bit order) |

Where a family keeps a universal check its own way, `InvariantExceptions` (both languages) says so in one place: an empty sequence block is not drawn (as in Mermaid); a sequence `else`/`and`/`option` section is drawn by its block's frame; a Gantt task label placed left of its bar may run past the canvas's left edge (as Mermaid's view box cuts it). Two exceptions are open questions: on a phone a user journey's stacked cards drop the actor legend's `actor:` elements, and the sequence transcript drops `box:` elements.

The sources come from one seeded generator per family (`InvariantSources.kt`, `InvariantSources.swift`). Both draw from Kotlin's `Random` (`KotlinRandom` in Swift), so the two languages test the same sources; `InvariantSourcesTest` pins each family's total source length and an FNV-1a hash of its sources in both, so a generator that drifts in one language fails, even by a change that keeps the length (two words of one length swapped, a list reordered).

### Running

| Language | Command |
|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-core:test --tests 'com.makeramen.merfolk.core.invariants.*'` (also part of `./gradlew check`) |
| Swift | `swift test --filter 'InvariantSourcesTests\|UniversalInvariantsTests\|FamilyInvariantsTests'` (also part of `swift test`) |

Each family writes 50 sources by default. `MERFOLK_INVARIANT_COUNT=2000` runs more (the first 50 stay the same); `MERFOLK_INVARIANT_OFFSET=17` adds 17 to every generator's seed, for sources no pinned run tests (the scheduled runs set it to the run number); `MERFOLK_INVARIANT_MESSAGES=100` lists more failures than the default 12. A failure prints the family, the source's index, the offset when it is not 0 and the source itself, ready to paste into a fixture.

### When a check fails

There are no recorded expectations to regenerate. A failure is either a bug (fix it in both languages and add the source, reduced, as a conformance fixture) or an intended change to a property (change the check, or add the case to `InvariantExceptions` with its reason, in both languages). Changing a generator changes its pin (length and hash): the Kotlin failure prints every family's new pin, ready to paste into both `InvariantSourcesTest.kt` and `InvariantSourcesTests.swift`.

### Cost in CI

- **Per push** (inside the existing `./gradlew check` and `swift test` steps): about 7 to 14 seconds of the Kotlin job, and about 95 CPU-seconds of the Swift job (about 16 seconds on an 18-core Mac, perhaps 35 seconds on GitHub's 3-core macOS runner). Streaming every other source with the fast path off is most of the rise from the first version's 50 CPU-seconds.
- **Nightly** (`.github/workflows/invariants.yml`): 2,000 sources a family in Kotlin on Linux, about 4 minutes of tests (about 7 with setup), each night from new seeds (the offset is the run number, so the run is never a build-cache hit).
- **Weekly (Sunday) or by hand**: 500 a family in Swift on macOS, about 8 minutes (billed at 10x); the Sunday schedule runs only the Swift job. A run by hand takes a `count` (empty: 2,000 in Kotlin, 500 in Swift; a count given applies to both), an `offset` (empty: the pinned seeds) and whether to run Swift. The conformance corpus checks that the two languages agree byte for byte on its fixtures, not on these random sources, so the weekly Swift run is what finds a bug only Swift has on them.

### Found so far

The first runs found one bug, fixed in both languages with three fixtures (`flowchart-layout/self-loop-label-past-the-top`, `flowchart-layout/self-loop-label-past-the-left`, `flowchart-subgraph/cluster-edge-label-past-the-left`): a self-loop's label, or the label of an edge between a subgraph and its own member, could reach past the diagram's left or top edge and be cut off.

The streaming check with the fast path off found a second, fixed in both languages with the fixture `state-stream/direction-across-lines`: while a state diagram's text ended in `direction L` or `accTitle`, the parser called a state named `direction` or `accTitle` complete, so a streaming view drew it and then lost it when the next text made the line a direction or a title. The state parser now holds such a line, as the ER and requirement parsers already did.
