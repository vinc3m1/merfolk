# Testing merfolk

How merfolk is checked, one section per kind of check: what each guards, how to run it, how to update its expectations and what it costs in CI.

- **Date**: 2026-11-27T15:54-08:00 (first version: reviewing behaviour changes)
- **Updated**: 2026-11-27T16:16-08:00 (fixture-diff review fixes: adapt cases paired by viewport, unknown scene ops flagged, every pull request checked, what the tool cannot see)

## Reviewing behaviour changes (fixture-diff)

**What it guards.** The conformance corpus (`conformance/fixtures/`) pins what both languages draw, and its regenerators rewrite the expected files when behaviour changes on purpose. A refactor that moves three flowchart nodes shows up as hundreds of lines of `scene.json`, which nobody can review by reading. `tools/fixture-diff` turns that diff into pictures: every fixture whose files changed, its `scene.json`, `layout.json` and `adapt.json` drawn before and after, and what changed element by element ("node:B moved by (0, 12)", "edge:A->B#0 rerouted", "palette: dark radar.axisColor #333333ff → #ccccccff"). It does not pass or fail anything: it makes an intended change easy to confirm and an unintended one hard to miss.

**How the pictures are made.** A small SVG writer (`tools/fixture-diff/scene-svg.mjs`, no dependencies) draws the scene ops following the Canvas and CoreGraphics renderers op for op, by hand rather than by calling them (see "What it does not show"): fill before stroke, alpha-0 and missing paints skipped, dashes, Sankey gradient strokes, rounded rects, ellipses, the light or dark palette, and text line by line at the measured baselines with spans, right-to-left lines, hyphens and turned labels. Markers, shadows and sticky bands are ordinary ops in the scene, so they are drawn too (the sticky header and column also get a dotted outline). The fixtures were measured with the test measurer (0.6 em a character), not a real font, so each text line is stretched or squeezed to its measured width: the boxes are exact, the glyph shapes are the browser's. A `layout.json` is drawn as a schematic (node boxes, cluster boxes, edge routes, label patches, ids). It never uses the platform renderers. The writer lists the scene format it knows (`SCENE_FORMAT` in `scene-svg.mjs`: op kinds, path commands and every field of ops, strokes, gradients, colours, text lines, spans and rotations); anything outside it is never dropped quietly: the picture gets a magenta dashed frame naming what was left out, and the change table and the pull request summary say "not drawn by fixture-diff: …".

**What it does not show.** fixture-diff sees only the conformance files, so a change to the platform renderers alone (`kotlin/merfolk-android` `SceneRenderer.kt`, `swift/Sources/MerfolkUIKit`) never changes a fixture and never appears in the report: those need the platform screenshot tests or a look on a device. Its pictures come from its own SVG writer and the test measurer, not from Canvas or CoreGraphics, and nothing compares the writer with the real renderers pixel by pixel; what keeps it in step with the scene format is the allow-list test below, which fails the moment a fixture uses an op, command or field the writer does not know. For flowcharts, `adapt.json` holds only the layout, so phone-width flowchart cases are drawn as layout schematics, not scenes.

### Running it locally

```sh
# Every fixture changed between the merge-base with main and the working tree (untracked files included):
node tools/fixture-diff/fixture-diff.mjs --open

# Between two revisions:
node tools/fixture-diff/fixture-diff.mjs --base main --head my-branch --open
```

The report is one self-contained HTML file (default `build/fixture-diff/fixture-diff.html`, ignored by git), grouped by family. Open a fixture to see its pictures. Each picture has three views. **Side by side** marks the changed elements: red for removed, green for added, amber for moved, resized or redrawn. **Pixel overlay** draws both pictures in one frame: red is only in the old picture, green only in the new one, amber is in both but different. It counts pixels that differ visibly apart from those that differ only slightly (a colour nudged by a step), and draws the slight ones amber too, so "0 visibly, 12,340 slightly" still shows where the change is. **Onion skin** puts the new picture over the old one with a slider. The scheme menu switches every picture between light, dark and both; a picture whose palette changed only in the scheme not chosen (a dark-only token, say) is drawn in both, with a line saying so. In `adapt.json` the cases are paired by viewport (width class, minimum text size, streaming, policy and prior), not by position, so adding one case to `viewports.json` shows that case as added and leaves the others alone. Below the pictures are the source and each changed file's diff, collapsed. `--summary FILE` writes the Markdown list the CI comment uses; `--json FILE` writes the list as JSON; `--max-pictures N` (default 5000, far above the corpus's roughly 400 drawable fixtures) and `--max-diff-lines N` (default 800) bound the page; when the picture limit leaves fixtures out, the report header and the summary say how many. All the changes since the corpus began (6,100 fixtures) make a 34 MB page in 5 seconds. `--help` lists everything.

The usual loop after a change to the core: run both regenerators, run fixture-diff, look at every family it lists, and commit the regenerated files only when each picture shows what you meant to change.

### The scene viewer

```sh
# Fixtures as they are now: one fixture, a family, or any directory of fixtures, in light and dark.
node tools/fixture-diff/fixture-diff.mjs view flowchart-layout/chain-long --open
node tools/fixture-diff/fixture-diff.mjs view sequence-scene --open

# Any Mermaid source, drawn by the Kotlin core as the conformance runner draws a fixture
# (lenient model, test measurer, neo-lite), unbounded or at a phone width:
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --open
node tools/fixture-diff/fixture-diff.mjs view --source my.mmd --width 320 --open
echo 'pie title Pets
  "Dogs" : 3
  "Cats" : 2' | node tools/fixture-diff/fixture-diff.mjs view --source - --open

# One picture as a standalone SVG:
node tools/fixture-diff/fixture-diff.mjs svg conformance/fixtures/radar-phone-fit/fit-chart/adapt.json --case 2 --dark > radar.svg
```

The viewer lists each fixture's elements (hover a row to find the element in the picture; hovering the picture names the element under the pointer) and the source's diagnostics. `--source` runs `./gradlew :merfolk-core:sceneDump` (a test-source entry point, `SceneDump.kt`, never published), so its first run pays for a Gradle start. With `--width` the source is planned for a viewport of that width as `adapt.json` does, adaptive unless `--policy asAuthored` or `--policy transcript` says otherwise; `--now MS` sets a Gantt chart's clock.

### On pull requests

`.github/workflows/fixture-diff.yml` runs on every pull request. Its first step checks whether the merge touches `conformance/fixtures/`, `tools/fixture-diff/` or the workflow; when it does, the job runs the tool's tests, builds the report for the pull request's merge commit against the base branch's tip (named after the pull request's head commit, with `--head-label`), and uploads `fixture-diff.html`, `summary.md` and `fixtures.json` as the **fixture-diff-report** artifact, kept 30 days. The run summary lists the changed fixtures. One comment on the pull request does the same, with the families, each fixture and a link to the run, and each push edits it, including a push that takes the last fixture change out, which turns it into "no expected output changed" (the workflow has no `paths` filter for this reason: GitHub would match the filter against the whole pull request and stop running it). No comment is posted while no fixture has ever changed, and none on a pull request from a fork, whose token cannot comment. To review, download the artifact from the run, unzip it and open `fixture-diff.html`.

### Updating expectations

There are none: fixture-diff only shows what the regenerators wrote (`cd kotlin && ./gradlew :merfolk-core:regenFixtures`, `MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests`). Its own tests (`node --test tools/fixture-diff/test/fixture-diff.test.mjs`, about a second) check the SVG writer on every op kind, draw every scene, layout and adapt file in the corpus in both schemes, check that every op kind, path command and field in the corpus is in `SCENE_FORMAT`, pair adapt cases across inserted, removed and reordered viewports, and build a report in a scratch git repository. When `scene.json` gains an op, command or field, the corpus test fails (and the pull request workflow runs it, since fixtures changed): teach `scene-svg.mjs` to draw it, add it to `SCENE_FORMAT`, and add it to the first test's sample scene, which must use every listed entry.

### CI cost

About 30 seconds of Ubuntu time on a pull request that changes the corpus or the tool, and about 10 (a checkout and a one-second summary) on any other pull request: Node is on the runner image, and there is no Gradle, Android SDK or Xcode. It never runs on pushes to main and never on macOS.
