# Images for the README

Screenshots of the demo apps, taken 2026-11-27, cropped to the diagram and reduced to 400 px wide palette PNGs (about 280 KB for all of them). Keep the folder under 2 MB, not counting `differences/`.

`differences/` holds the side-by-side pictures of [docs/differences-from-mermaid.md](../differences-from-mermaid.md), Mermaid's and merfolk's render of each source, made by [tools/differences/](../../tools/differences/README.md) (about 600 KB; keep it under 4 MB).

| Files | Where from |
|---|---|
| `android-flowchart-*`, `android-sequence-*`, `android-gantt-*` | `kotlin/demo` on an API 36 emulator (Pixel 7 profile, 1080 x 2400 at 420 dpi): `adb shell am start -n com.makeramen.merfolk.demo/.MainActivity --es only <sample> --es variant Compose --ez dark <true or false>`, samples `subgraphs`, `sequence` and `gantt` |
| `ios-xychart-*`, `ios-quadrant-*` | `swift/Demo` on an iPhone 17 simulator, iOS 26.2: `xcrun simctl launch <device> com.makeramen.merfolk.demo -sample <sample> -variant swiftui -dark <YES or NO>`, samples `xychart` and `quadrant`, status bar overridden to 9:41 |
| `streaming-android.gif` | the Android demo's Stream button (`--es only stream`), recorded with `adb shell screenrecord` at 280 dpi so the whole diagram fits, then `ffmpeg` at 10 frames a second, 360 px wide, a 48-colour palette, the last frame held 2.5 s |

Cropping and reduction, for a screenshot `in.png`: `ffmpeg -i in.png -vf "crop=W:H:X:Y,scale=400:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=96[p];[b][p]paletteuse=dither=none" out.png`.

Retake them when a family's drawing changes visibly; the README shows the light or the dark image by the reader's theme.
