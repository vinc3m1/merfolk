# The differences page's pictures

The generator of the side-by-side pictures in [docs/differences-from-mermaid.md](../../docs/differences-from-mermaid.md): each source here drawn by Mermaid 12.2.0 and by merfolk, as `docs/images/differences/<case>-mermaid.png` and `<case>-merfolk.png`.

- **Date**: 2026-12-09T01:27-08:00 (first version: 16 cases)
- **Revised**: 2026-12-09T01:48-08:00 (18 cases: `entity-codes` and `frontmatter-title-sequence`)
- **Revised**: 2026-12-09T02:15-08:00 (19 cases: `info-canvas`; Mermaid's side draws an SVG with no view box, an info diagram's, as wide as its `max-width`)
- **Revised**: 2026-12-09T02:29-08:00 (20 cases: `ishikawa-first-pair`)
- **Revised**: 2026-12-09T03:20-08:00 (21 cases: `eventmodeling-boxes`)

## What is here

| File | What it is |
|---|---|
| `cases/<case>.mmd` | The sources, each exactly as the page shows it. |
| `cases.properties` | Per-case settings: `<case>.width`, the width in points merfolk's view lays the case out for (as written when absent). |
| `mermaid.mjs` | Mermaid's side: `mermaid@12.2.0` (the oracle's pinned build) in headless Chromium through Playwright, default configuration, device scale factor 2, cropped to the diagram with a 16-pixel margin on white. Nothing is fetched from the network: the one image a case links to is a plain square the script serves, and the clock is fixed at 2026-12-09 12:00 in Los Angeles (a Gantt chart's today line). An SVG with no view box (an info diagram's) is drawn as wide as its `max-width`, as a block on a page shows it, at the height Chromium gives it. When Mermaid fails, its error picture is drawn 480 wide. |
| `generate.sh` | Runs both sides, then reduces each picture to a 256-colour palette PNG with ffmpeg into `docs/images/differences/`. |
| `package.json`, `package-lock.json` | Pin Playwright for `mermaid.mjs`. Like the oracle's modules, never installed in the repo. |

merfolk's side is the Gradle task `:merfolk-android:differenceImages`, which runs `DifferenceImages` (in `kotlin/merfolk-android/src/test/.../differences/`): each case rendered by `MermaidDiagram.render` (the real core, text measured with StaticLayout) and drawn by Android's real renderer on Robolectric's native canvas, light, at 2 pixels a point, with the same 16-point margin on white. It is not a test and is left out of `testDebugUnitTest` and `check`.

## Running it

Once, in scratch directories outside the repo: the oracle's modules (tools/oracle/README.md) and Playwright. Playwright needs a Chromium; `npx playwright install chromium` fetches the one this version names, or use one already in `~/Library/Caches/ms-playwright`.

```sh
ORACLE=/some/scratch/oracle-node
mkdir -p $ORACLE && cp tools/oracle/package.json tools/oracle/package-lock.json $ORACLE/
(cd $ORACLE && npm ci --ignore-scripts)

PW=/some/scratch/playwright
mkdir -p $PW && cp tools/differences/package.json tools/differences/package-lock.json $PW/
(cd $PW && npm ci --ignore-scripts && npx playwright install chromium)
```

Then, from the repo root, every case or some:

```sh
tools/differences/generate.sh $ORACLE $PW
tools/differences/generate.sh $ORACLE $PW gantt-today phone-width
```

It needs Node 22 or later, ffmpeg and the Android SDK the Kotlin build uses. The pictures were first made with Node 24.21, Chromium 159.0.8154.6 (Playwright 1.65.1) and ffmpeg from Homebrew on macOS. Mermaid's text is in the fonts its themes name as the machine finds them, so another machine may move Mermaid's text by a pixel or two; merfolk's side is the same everywhere Robolectric runs.

`node tools/differences/mermaid.mjs --modules $ORACLE --playwright $PW --out <dir> --svg <dir> [case ...]` draws only Mermaid's side, and with `--svg` also writes the SVG it drew, to check what Mermaid put there. `cd kotlin && ./gradlew :merfolk-android:differenceImages -Pmerfolk.differencesOut=<dir> -Pmerfolk.differencesOnly=<case>,<case>` draws only merfolk's.

## Adding a case

Write `cases/<case>.mmd`, add a width to `cases.properties` if it should be drawn for a phone, run `generate.sh` for it, open both pictures and check they show what the page will say, then add the entry to the page: what differs, why, its status, the source in a fenced block, and the two pictures in a two-cell table with alt text (the existing entries show the form). Keep `docs/images/differences/` under 4 MB.

When merfolk or Mermaid changes, run everything again and read the page against the new pictures: an entry whose difference is gone goes from the page, with its case.
