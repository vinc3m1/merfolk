# fixture-diff

Before-and-after pictures of the conformance fixtures a change touches, and a scene viewer for any fixture or Mermaid source. How to use it, what it guards and what it costs in CI: [docs/testing.md, "Reviewing behaviour changes"](../../docs/testing.md#reviewing-behaviour-changes-fixture-diff). `node tools/fixture-diff/fixture-diff.mjs --help` lists the options.

| File | What it is |
|---|---|
| `fixture-diff.mjs` | The command line: `diff` (the default), `view`, `svg`. |
| `scene-svg.mjs` | The SVG writer for `scene.json` and `layout.json`, and the element-by-element difference of two of them. No dependencies; the report inlines it and runs it in the browser. |
| `git.mjs` | Changed files, their contents at each revision and their diffs. |
| `report.mjs`, `report-client.mjs`, `report.css` | The report's data, the Markdown summary, and the self-contained HTML page with its browser code. |
| `test/fixture-diff.test.mjs` | `node --test tools/fixture-diff/test/fixture-diff.test.mjs` |

Node 20 or newer, nothing to install. The `view --source` back end is `./gradlew :merfolk-core:sceneDump` (`kotlin/merfolk-core/src/test/.../conformance/SceneDump.kt`).
