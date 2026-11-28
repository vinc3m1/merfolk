# Testing

- **Date**: 2026-11-27T17:30-08:00 (first version: golden images)

How merfolk is tested, one section per layer. Each section says what the layer guards, how to run it,
how to update its expectations and what it costs in CI.

## Golden images

**What it guards.** The last mile, scene to pixels, on both platforms, as two stages:

- **The renderer alone.** Each case in `conformance/render/` (its README) is a committed `scene.json`,
  read back into a `Scene` by a scene.json reader in the tests' support code and drawn by the
  platform's `SceneRenderer`: Android's on Robolectric's native canvas (the real Skia, on the JVM),
  iOS's with CoreGraphics on the iOS Simulator. The parser, measurer and layout never run. 74 cases:
  three per family (21 families) in light and dark, and edge cases (right-to-left text and styled
  spans, CJK, emoji, hyphenated words, every flowchart shape, every sequence arrow, edge strokes, icon
  placeholders, a 4x zoomed drawing, a pinned header and a pinned column). 139 images per platform.
- **End to end, a small set.** The 4 cases in `conformance/render/views/` are sources set on the real
  views: `MermaidView` (Android) and `MermaidUIView` (iOS), plus the Compose `Mermaid()` and the SwiftUI
  `MermaidView` for one case. 7 images per platform. They cross every stage, so a core change can move
  them; that is their point.

The scenes in `conformance/render/` are frozen copies of corpus fixtures' scenes, never regenerated
with the corpus. So **a core change shows up only in the corpus's `scene.json` diffs, and a renderer
change only in the renderer goldens.** The scene.json reader is checked by a round trip in both
languages (`SceneJsonReaderTest`): every `scene.json` in the corpus and in `conformance/render/` reads
into a Scene that the corpus writer writes back to the same bytes.

**Running.**

| What | Android (from `kotlin/`) | iOS (from the repo root) |
|---|---|---|
| Renderer goldens only | `./gradlew :merfolk-android:rendererGoldens` | `xcodebuild test -scheme Merfolk-Package -destination 'platform=iOS Simulator,name=iPhone 17,OS=26.2' -only-testing:MerfolkGoldenTests/RendererGoldenTests` |
| View goldens | `./gradlew :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest` (with the other unit tests) | `... -only-testing:MerfolkGoldenTests/ViewGoldenTests` |
| All of them | `./gradlew check` | `... -only-testing:MerfolkGoldenTests` |

For stage-aware CI: a renderer-only change needs `:merfolk-android:rendererGoldens` and the iOS
`MerfolkGoldenTests/RendererGoldenTests` filter plus the platform tests (which include the view
goldens); a core-only change needs the corpus, the platform tests and the view goldens, not the
renderer goldens.

**The iOS version is pinned.** CoreGraphics and the system font draw some pixels differently from one
major iOS version to the next (iOS 27 moves glyph and dash pixels; 26.0 and 26.2 agree), so the iOS
goldens hold for the version in `swift/Goldens/RUNTIME` (26.2, on both GitHub macOS images), and every
golden test fails with instructions on another major version. `xcodebuild -downloadPlatform iOS
-buildVersion 26.2` installs the runtime. Android needs no pin: Robolectric bundles its fonts and draws
the same images on macOS and Linux (to within the tolerance below).

**Tolerance.** Text is drawn with the platform's font (Robolectric's Roboto, iOS's SF Pro) at the
positions the test measurer gave, so glyphs need not fill the measured widths; the goldens pin that as
drawn. Android (Roborazzi): a pixel differs beyond a perceptual distance of 0.007, and at most 0.03% of
an image's pixels may (Linux x86-64 differs from macOS arm64 in up to 0.012%, at gradient and curve
edges). iOS (an in-repo helper, `swift/TestSupport/MerfolkGoldenSupport/GoldenImages.swift`, so the
package that apps add gains no dependency): a pixel differs when a channel is more than 8 of 255 away,
and at most 0.01% may. A size change always fails. Checked against deliberate breaks: text drawn one
pixel lower failed 137 of 139 Android renderer images; rounded corners 25% smaller failed 56 iOS ones.

**When an image differs.** The test fails, naming the image, and writes `<name>_compare.png` (golden,
difference, actual side by side) and `<name>_actual.png`: Android to
`kotlin/<module>/build/outputs/goldens/<task>/`, iOS to `.build/goldens/`. CI uploads them as the
`android-golden-differences` and `ios-golden-differences` artifacts. Review them like code.

**Updating expectations.** Recording rewrites only the images that differ beyond the tolerance (and
writes missing ones), so the diff shows exactly what changed:

- Android: `./gradlew :merfolk-android:rendererGoldens :merfolk-android:testDebugUnitTest :merfolk-compose:testDebugUnitTest -Pmerfolk.recordGoldens` (goldens in
  `kotlin/merfolk-android/src/test/goldens/` and `kotlin/merfolk-compose/src/test/goldens/`).
- iOS: `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1 xcodebuild test ... -only-testing:MerfolkGoldenTests` on
  an iOS 26.2 simulator (goldens in `swift/Goldens/`). To move to a new iOS version, write it to
  `swift/Goldens/RUNTIME` and record everything again.
- A new renderer case: `tools/render-cases.sh add CASE FIXTURE "DESCRIPTION"`, then record on both
  platforms. After a core change, `tools/render-cases.sh status` lists the cases whose fixture's scene
  changed; they keep drawing their frozen scene until `tools/render-cases.sh refresh CASE...` (then
  record again).

**CI cost.** Per push, in the existing jobs. Kotlin (Linux): the goldens run inside `./gradlew check`;
locally about 35 s for the renderer goldens and 90 s for the view and Compose ones, so a few minutes
of Linux time on a runner, plus a cached 210 MB Robolectric jar. Swift (macOS): the golden target
builds and runs beside the UIKit tests on the same simulator, about 50 s of tests locally, an estimated
2 to 3 runner minutes (20 to 30 billed minutes at macOS's 10x).
