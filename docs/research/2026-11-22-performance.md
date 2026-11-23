# Performance and compatibility hardening

- **Date**: 2026-11-22T14:30-08:00
- **Author**: hardening subagent
- **Revised**: 2026-11-22T16:35-08:00 (re-checked after the merge over nine more families: "Re-checked after the merges" below; the demo's render perf test times every family's samples)
- **Scope**: profile both cores and remove real hot spots without changing output; check the documented Android and iOS floors with throwaway consumer apps; measure and cut cold-start cost; measure scene size and cap the renderer caches. No new diagram types.

Tags: **[M]** measured here. **[S]** read in source. **[I]** inference.

All timings are medians on an Apple M5 Pro that other agents were loading at the same time (load averages 7 to 40), so absolute numbers move between runs by 10 to 30%. Before and after were always run **interleaved** (one before process, one after process, repeated), so drift hits both sides. "Before" is the base commit `0b0c8d5e` (exported with `git archive`), measured with this branch's harness.

## Summary

| What | Before | After |
|---|---|---|
| Swift, scene of a non-flowchart diagram (corpus median: pie, sequence, Gantt, git graph, mindmap, timeline, journey, quadrant) | 517 to 585 µs | 13 to 57 µs |
| Swift, whole oracle corpus (4,125 sources), sum of medians: parse / scene / adaptive scene | 131 / 697 / 741 ms | 124 / 170 / 223 ms |
| JVM, whole corpus, the same sums | 51 / 105 / 122 ms | 56 / 58 / 73 ms |
| Swift Pele layout, median of the 1,270 bake-off flowcharts (Pele in Node: 5.4 to 6.4 µs) | 12.2 µs | 10.4 µs |
| Android emulator (API 36), demo samples, measure + layout + scene, non-flowchart families | 1.0 to 3.1 ms | 0.26 to 2.7 ms (pie 2.06 → 0.56, git 0.99 → 0.26) |
| iOS Simulator (iOS 26.0), demo samples, full render, non-flowchart families | 0.68 to 1.9 ms | 0.12 to 0.96 ms |
| Android cold start, first parse + render + draw in a fresh process (API 24 emulator, release app) | 44.7 ms (interpreted) | 18.9 ms (with merfolk's Baseline Profile compiled) |
| Scene cache worst case | 64 scenes of up to 6.7 MB (Swift) / 4.1 MB (JVM): about 400 MB | at most 100,000 units: about 20 MB (Swift) / 12 MB (JVM) |
| Android floor app (AGP 8.6.0, Kotlin 2.1.0, compileSdk 35) | not built before; would pull kotlin-stdlib 2.2.20 and R8 metadata warnings | builds debug and R8 release cleanly, stdlib 2.1.21, runs on API 24 and 36 |

The corpus stayed byte-identical in both languages after every change (both conformance runners: 5,038 fixtures, 5,013 passed, 25 pending, 0 failed, largest decimal difference 0.000) [M].

## How it was measured

- **The bench** (new): `./gradlew :merfolk-core:bench -Pbench.args="time <out.tsv> [rounds] [warmups]"` (a `bench` source set, never published; `check` compiles it) and `swift run -c release MerfolkBench time <out.tsv>` (an executable target, not a product). Both run every `conformance/fixtures/mermaid-*/*/source.mmd` (4,125 real sources over the 12 families) with the test measurer: parse (lenient), the as-authored scene, and the adaptive scene at a 390-point phone width. Each fixture's median over 7 to 9 rounds after warm-up rounds; then the median, p90 and sum per family. Modes `cold` (each family's first scene in a fresh process) and `memory [count] [files...]` (largest scenes and their heap) as well.
- **Profiles**: Java Flight Recorder on the JVM bench; macOS `sample` on the Swift bench and on `MerfolkPeleDiff`; a malloc-counting `DYLD_INSERT_LIBRARIES` shim (scratch only) for allocations per layout.
- **Devices**: my own emulators (`merfolk_hard_api36` on port 5612, `merfolk_hard_api24` on 5614) and my own simulator (`merfolk-hard-ios26`, iOS 26.0, the oldest runtime installed). Android: the demo's `RenderPerfTest`, now over every family's samples (debug build, 30 runs after 5). iOS: the same samples in a throwaway Release app (`MermaidRendering.render`, then `SceneRenderer.draw` into a 3x bitmap, 30 runs after 5).

## Hot spots found and removed

### 1. The theme derivation ran on every scene of the eight families that do not check for source theme variables first

`ThemeResolver.resolve(dark, [], [])`, with no overrides, re-ran the whole redux-color derivation (about 150 variables) for light and dark on every pie, sequence, Gantt, git graph, mindmap, timeline, journey and quadrant scene (their `palette` functions call it unconditionally; the flowchart, class, ER and state scenes call it only when the source has `themeVariables`, so they were never slow on this count and their scene times barely moved). JFR put 22% of the JVM bench in `ThemeResolver.resolve`; in Swift it was about **470 µs per scene**, 85% of these families' scene time, because `ThemeVariables` copied each name into a `[UInt16]` for every lookup [M].

Fixes (commits "Theme resolver: derive the unoverridden colours once per scheme…", "Theme derivation (Swift): compare and hash theme names in place", "Theme resolver (Kotlin): build the colour index on first lookup"):

- The no-override result depends on the scheme only, so it is derived once per scheme on first use (a Kotlin `object`, a Swift `static let`, both lazy and thread-safe).
- `ResolvedColors.color` was a linear scan over about 200 entries per lookup, called a hundred times per palette; it reads a first-wins index now (lazy in Kotlin, where the parser resolves only for diagnostics; built up front in Swift, whose struct has no lazy value).
- Swift's `ThemeName` keeps the string and compares and hashes its UTF-8 bytes in place (equal exactly when the UTF-16 code units are, which is what Kotlin compares).

### 2. One JVM method too big to compile

`NodeShapes.input` was 10,524 bytes of bytecode, over HotSpot's 8,000-byte `DontCompileHugeMethods` limit, so on a desktop JVM it always ran interpreted. It is split in two (5,740 and 4,866 bytes), with Swift split the same way to stay a twin. Every other method in `merfolk-core` is under 6,400 bytes [M]. (ART compiles large methods, so Android was not affected [I].)

### 3. The Swift Pele port's fixed cost per layout

A tiny layout allocates about **600 times** (counted with the malloc shim on the 1,270 bake-off flowcharts), and allocation plus release is about half its time [M]. The `Control` lock is not a cost: charges are a handful per layout and do not show in the profile. Of the allocations, `Array(repeating:count:)` goes through a generic stdlib entry that looks up the buffer type's metadata at run time on each call (`_swift_getGenericMetadata` was 8% of the layout). `Array.filled(_:_:)` (in `PeleJs.swift`) reserves and appends through specialised code instead: 28 against 42 ns for an array of 8 elements, and no slower for large ones [M]. Median layout 12.2 → **10.4 µs** (Kotlin 11.0 µs, Pele in Node 5.4 to 6.4 µs in the same runs); results identical on all 1,270 inputs [M].

What is left is structural: the nested functions of `compoundLayout` capture mutable locals (heap boxes and exclusivity checks, `swift_beginAccess` 8%), and many small per-layout arrays (`settle`'s per-node lists, `snap`'s one-element member lists). Removing them means restructuring 4,000 lines of bit-exact code in two languages for a few microseconds per layout, against about a millisecond of text measurement per diagram on a device. Not done.

### Not changed

- **Pathological Gantt walks.** `gantt/spec-ganttdb-021` excludes every weekday, so Mermaid's own excluded-day walk runs its 10,000 days and fails; 15 ms in Swift, 5 ms on the JVM. Mermaid does the same walk; only hostile charts pay it.
- **Drawing.** On the iOS Simulator, drawing into a 3x bitmap is 1 to 8 ms per demo sample, and the profile is CoreGraphics rasterisation (`ripc_DrawPath`, `argb32_mark`); `SceneRenderer` itself is about 1% [M].
- **JIT noise.** One JVM process can settle at 6 µs or 13 µs per flowchart scene (bimodal, the same code); single-family JVM numbers move by up to 25% between code versions without a change to that family's code (state parsing, for one). Treat JVM per-family differences under 25% as noise.

## Before and after

### Cores on macOS, per family (sum of per-fixture medians, µs; median per fixture in brackets)

Swift, release, 3 interleaved runs per side:

| Family | n | Parse | Scene | Adaptive scene |
|---|---|---|---|---|
| class | 602 | 14,255 → 13,924 | 19,660 → 18,658 | 20,411 → 19,145 |
| er | 671 | 5,259 → 5,415 | 17,676 → 17,891 | 16,857 → 16,910 |
| flowchart | 1,500 | 43,692 → 42,604 | 56,460 → 52,396 (20.0 → 18.2) | 95,195 → 88,645 |
| gantt | 129 | 4,668 → 4,168 | 86,595 → 23,477 (522 → 42) | 85,770 → 23,426 |
| gitgraph | 250 | 10,163 → 8,335 | 129,977 → 9,763 (519 → 27) | 121,178 → 9,553 |
| journey | 28 | 698 → 595 | 14,456 → 794 (530 → 24) | 14,167 → 1,274 |
| mindmap | 84 | 2,971 → 2,651 | 44,928 → 2,423 (524 → 16) | 45,603 → 2,934 |
| pie | 62 | 1,931 → 1,394 | 36,093 → 1,880 (585 → 15) | 34,819 → 1,796 |
| quadrant | 50 | 3,052 → 2,454 | 25,996 → 1,707 (517 → 13) | 26,401 → 1,956 |
| sequence | 400 | 21,725 → 20,214 | 220,608 → 18,374 (549 → 35) | 236,061 → 33,161 |
| state | 305 | 20,661 → 20,561 | 21,049 → 19,832 | 19,913 → 18,758 |
| timeline | 44 | 1,857 → 1,706 | 23,137 → 3,110 (525 → 57) | 24,606 → 5,064 |
| **all** | 4,125 | 130,933 → 124,022 | 696,636 → 170,305 | 740,982 → 222,623 |

JVM (JDK 25, after warm-up), 5 interleaved processes per side:

| Family | n | Parse | Scene | Adaptive scene |
|---|---|---|---|---|
| class | 602 | 8,017 → 8,580 | 5,184 → 5,209 | 4,706 → 4,640 |
| er | 671 | 3,219 → 3,312 | 5,615 → 5,911 | 4,681 → 4,839 |
| flowchart | 1,500 | 17,975 → 19,096 | 20,142 → 18,975 | 33,864 → 31,743 |
| gantt | 129 | 1,826 → 1,823 | 14,469 → 8,218 (66 → 18) | 14,495 → 8,300 |
| gitgraph | 250 | 3,706 → 3,985 | 13,202 → 2,961 (52 → 9) | 12,993 → 2,670 |
| journey | 28 | 472 → 489 | 1,619 → 474 (53 → 12) | 1,811 → 663 |
| mindmap | 84 | 1,560 → 1,777 | 4,955 → 1,140 (52 → 5) | 5,265 → 1,545 |
| pie | 62 | 566 → 692 | 3,717 → 759 (58 → 8) | 3,613 → 603 |
| quadrant | 50 | 1,119 → 1,276 | 2,870 → 637 (55 → 7) | 2,946 → 744 |
| sequence | 400 | 6,256 → 6,476 | 23,216 → 5,081 (55 → 10) | 28,511 → 10,202 |
| state | 305 | 5,885 → 7,363 | 6,809 → 7,135 | 5,611 → 5,864 |
| timeline | 44 | 858 → 1,108 | 2,714 → 1,133 (56 → 18) | 3,276 → 1,652 |
| **all** | 4,125 | 51,460 → 55,975 | 104,512 → 57,631 | 121,771 → 73,464 |

(The JVM "after" parse sums include the eager colour index, measured before it was made lazy: sources with `themeVariables` parsed 30 to 100% slower with it. The state parse difference is JIT noise: no state source sets `themeVariables` and the state parser did not change.)

### Android emulator, demo samples

`RenderPerfTest` on `merfolk_hard_api36` (API 36, software GPU), debug build, median ms. Columns: parse, measure + layout + scene, full view render step, first software draw.

| Sample | Elements | Parse | Measure + layout + scene | Full render | Draw |
|---|---|---|---|---|---|
| shapes | 10 | 0.443 → 0.445 | 0.785 → 0.799 | 1.561 → 1.498 | 1.491 → 1.195 |
| lr | 10 | 0.385 → 0.328 | 0.782 → 0.647 | 1.397 → 1.243 | 1.843 → 1.165 |
| bt | 9 | 0.222 → 0.186 | 0.509 → 0.449 | 0.987 → 0.915 | 1.212 → 1.139 |
| rl | 7 | 0.173 → 0.175 | 0.419 → 0.436 | 0.860 → 0.845 | 0.866 → 0.982 |
| labels | 8 | 0.216 → 0.215 | 0.557 → 0.584 | 0.985 → 1.126 | 1.216 → 1.348 |
| subgraphs | 16 | 0.285 → 0.282 | 0.779 → 0.705 | 1.240 → 1.199 | 4.200 → 3.875 |
| styled | 8 | 0.614 → 0.592 | 0.523 → 0.541 | 1.366 → 1.390 | 1.053 → 0.956 |
| themed | 10 | 1.910 → 1.552 | 2.197 → 1.756 | 4.104 → 4.272 | 1.501 → 1.304 |
| sequence | 18 | 0.472 → 0.451 | 2.301 → 1.386 | 2.895 → 2.074 | 6.803 → 6.769 |
| sequence-types | 12 | 0.367 → 0.361 | 1.570 → 0.580 | 1.938 → 1.107 | 4.559 → 4.334 |
| state | 20 | 0.560 → 0.497 | 1.868 → 1.741 | 1.963 → 1.767 | 1.938 → 1.764 |
| stateLr | 20 | 0.430 → 0.422 | 0.641 → 0.650 | 1.300 → 1.299 | 0.781 → 0.701 |
| wide | 16 | 0.158 → 0.150 | 0.584 → 0.558 | 0.970 → 0.949 | 1.624 → 1.508 |
| classes | 16 | 0.639 → 0.601 | 1.158 → 1.041 | 2.031 → 1.823 | 2.590 → 2.156 |
| classes-lr | 13 | 0.222 → 0.233 | 0.559 → 0.544 | 0.999 → 1.059 | 1.391 → 1.257 |
| er | 7 | 0.305 → 0.306 | 1.628 → 1.459 | 1.475 → 1.460 | 1.763 → 1.814 |
| er-org | 7 | 0.276 → 0.245 | 0.626 → 0.569 | 1.108 → 1.056 | 1.343 → 1.206 |
| pie | 3 | 0.069 → 0.077 | 2.061 → 0.558 | 1.569 → 0.880 | 2.017 → 2.183 |
| pie-donut | 3 | 0.147 → 0.192 | 1.520 → 0.670 | 1.712 → 1.140 | 1.902 → 2.081 |
| gantt | 12 | 0.316 → 0.328 | 3.064 → 2.705 | 3.600 → 3.078 | 4.090 → 4.724 |
| gantt-sprint | 8 | 0.269 → 0.361 | 2.122 → 1.023 | 1.837 → 1.346 | 2.109 → 2.632 |
| mindmap | 27 | 0.255 → 0.358 | 1.357 → 0.737 | 1.845 → 1.127 | 2.794 → 2.831 |
| timeline | 11 | 0.220 → 0.215 | 1.318 → 0.574 | 1.710 → 1.049 | 1.697 → 1.754 |
| timeline-td | 12 | 0.139 → 0.159 | 1.159 → 0.459 | 1.468 → 0.933 | 1.894 → 2.201 |
| git | 23 | 0.355 → 0.328 | 1.149 → 0.479 | 1.737 → 1.085 | 0.920 → 0.981 |
| git-tb | 12 | 0.186 → 0.170 | 0.992 → 0.262 | 1.378 → 0.600 | 0.367 → 0.361 |
| journey | 9 | 0.238 → 0.220 | 1.129 → 0.379 | 1.302 → 0.707 | 3.370 → 3.689 |
| quadrant | 13 | 0.358 → 0.410 | 1.367 → 0.522 | 1.895 → 1.137 | 1.541 → 1.862 |

### iOS Simulator, demo samples

`merfolk-hard-ios26` (iOS 26.0), Release consumer app, median ms. Columns: parse (the stream step), full render (`MermaidRendering.render`: measure with CoreText, layout, scene), draw into a 3x bitmap.

| Sample | Elements | Parse | Full render | Draw @3x |
|---|---|---|---|---|
| shapes | 10 | 0.074 → 0.071 | 0.268 → 0.216 | 1.935 → 1.832 |
| lr | 10 | 0.086 → 0.070 | 0.281 → 0.224 | 2.404 → 1.983 |
| bt | 9 | 0.074 → 0.044 | 0.259 → 0.154 | 1.795 → 1.332 |
| rl | 7 | 0.057 → 0.045 | 0.207 → 0.157 | 1.627 → 1.458 |
| labels | 8 | 0.086 → 0.065 | 0.386 → 0.282 | 1.987 → 1.715 |
| subgraphs | 16 | 0.143 → 0.133 | 0.397 → 0.340 | 5.528 → 5.246 |
| styled | 8 | 0.206 → 0.143 | 0.425 → 0.251 | 2.079 → 1.518 |
| themed | 10 | 0.503 → 0.368 | 0.750 → 0.489 | 1.625 → 1.434 |
| sequence | 18 | 0.209 → 0.182 | 1.881 → 0.964 | 8.796 → 6.632 |
| sequence-types | 12 | 0.141 → 0.125 | 1.235 → 0.471 | 6.519 → 4.946 |
| state | 20 | 0.265 → 0.199 | 0.540 → 0.385 | 3.979 → 2.954 |
| stateLr | 20 | 0.302 → 0.218 | 0.441 → 0.266 | 1.473 → 0.989 |
| wide | 16 | 0.116 → 0.091 | 0.444 → 0.349 | 3.448 → 2.767 |
| classes | 16 | 0.147 → 0.144 | 0.635 → 0.607 | 4.175 → 3.674 |
| classes-lr | 13 | 0.102 → 0.087 | 0.434 → 0.334 | 2.214 → 1.858 |
| er | 7 | 0.098 → 0.090 | 0.626 → 0.504 | 3.427 → 2.913 |
| er-org | 7 | 0.092 → 0.082 | 0.409 → 0.334 | 2.826 → 2.292 |
| pie | 3 | 0.039 → 0.028 | 1.074 → 0.255 | 4.891 → 3.753 |
| pie-donut | 3 | 0.081 → 0.075 | 1.084 → 0.382 | 3.919 → 3.164 |
| gantt | 12 | 0.187 → 0.160 | 1.514 → 0.701 | 7.595 → 6.768 |
| gantt-sprint | 8 | 0.175 → 0.127 | 1.574 → 0.545 | 5.842 → 3.999 |
| mindmap | 27 | 0.127 → 0.108 | 1.025 → 0.343 | 4.592 → 3.727 |
| timeline | 11 | 0.091 → 0.073 | 1.205 → 0.501 | 3.454 → 2.703 |
| timeline-td | 12 | 0.059 → 0.039 | 0.870 → 0.197 | 3.710 → 2.920 |
| git | 23 | 0.083 → 0.069 | 0.755 → 0.192 | 1.161 → 0.972 |
| git-tb | 12 | 0.056 → 0.047 | 0.682 → 0.120 | 0.494 → 0.383 |
| journey | 9 | 0.062 → 0.046 | 0.983 → 0.230 | 3.210 → 2.362 |
| quadrant | 13 | 0.174 → 0.143 | 1.137 → 0.362 | 1.820 → 1.319 |

The draw column improved too although the renderer did not change: the two apps ran one after the other and the host's load fell (draw is not affected by these commits [I]).

## Cold start

The first diagram in a fresh process pays for class loading, the interpreter or JIT, static state (the no-override theme is now derived on first use, so the first scene of a family pays it once), and CoreText or Skia font setup.

**Android** (throwaway release app, R8 on; `ColdActivity` measures from `Process.getStartUptimeMillis()`):

- `MermaidView` showing one flowchart, API 36 emulator, 9 launches: process start to `onCreate` 44 ms, `onCreate` to ready 187 ms, ready to drawn 14 ms; **246 ms** to the first drawn diagram (median). Most of the 187 ms is activity start-up: the view renders only once it has been measured and knows its width class. API 24 emulator, 10 launches: 339 ms (148 to ready, 198 ready to drawn, the window's first frame) [M].
- The same steps on a background thread, API 24 emulator, 18 launches per side, interleaved, `cmd package compile` between them:

| Compiled as | Cold parse | Cold render | Cold draw | Cold total | Warm parse | Warm render |
|---|---|---|---|---|---|---|
| interpreted (`interpret-only`, what a sideloaded app starts with) | 6.08 | 27.19 | 3.84 | 44.68 | 0.61 | 2.94 |
| `speed-profile` with merfolk's Baseline Profile | 1.14 | 6.91 | 4.12 | **18.92** | 0.11 | 1.39 |
| `speed` (everything compiled; the ceiling) | 2.94 | 9.66 | 7.71 | 24.45 | 0.10 | 1.19 |

`speed-profile` with only the app's and androidx's profiles (before merfolk had one): cold total 48.6 ms, the same as interpreted (15 launches, not interleaved) [M].

**The cheap fix**: `merfolk-android` now ships `baseline-prof.txt` with one wildcard rule over `com/makeramen/merfolk/**` (core, views and Compose), which AGP packs into the AAR and expands in the app's build (7,714 rules in the floor app). Apps installed from Play, or sideloaded once `androidx.profileinstaller` (already on the classpath through androidx.core and Compose) has run, get merfolk compiled ahead of time: the first diagram takes **19 ms instead of 45**, and every later parse is 5x faster until the JIT would have caught up. The cost is AOT code for all of merfolk in the app's odex, measured below.

**What the profile costs on the device** (the floor app, R8 release, APK 1.47 MB; installed, `androidx.profileinstaller` run by its broadcast, then `cmd package compile -f -m speed-profile`; sizes from `ls -l` on the app's `oat/` directory as root, on my own emulators) [M]:

| Build of the floor app | API 36: `base.odex` | API 36: `base.art` | API 24: `base.odex` | API 24: `base.art` |
|---|---|---|---|---|
| merfolk without a profile (`baseline-prof.txt` deleted from the AAR; androidx's and Compose's profiles only) | 2.84 MB | 335 KB | 6.86 MB | 385 KB |
| merfolk's wildcard profile (as shipped) | 5.70 MB (**+2.86**) | 435 KB (+100) | 12.29 MB (**+5.43**) | 516 KB (+131) |
| a profile of only the merfolk methods that ran (see below) | 4.91 MB (+2.07) | 419 KB (+84) | 11.29 MB (+4.43) | 504 KB (+119) |
| `speed`, everything compiled (the ceiling) | 7.49 MB | none | 13.85 MB | none |

On API 36 the `base.vdex` (2.46 MB, the dex itself) is the same in every row; API 24 has no vdex, so its odex holds the dex as well. In the build, the two wildcard lines expand to 7,714 rules before R8 and add 2,880 to the app's final profile (9,282 against 6,402 without merfolk's).

**Narrowing was measured and not taken.** I ran an unminified build of the floor app interpreted on the API 36 emulator, through all 12 families in the Compose list, the same in `MermaidView`s, and the cold activity, and dumped ART's profile (`cmd package dump-profiles --dump-classes-and-methods`): 4,107 of merfolk's 7,250 methods ran (57%; 3,632 in the core, 330 in the views, 145 in Compose). A profile of exactly those (4,728 rules with their classes) costs 2.07 MB instead of 2.86 on API 36, so it saves 0.78 MB, and it leaves interpreted whatever the 12 small samples do not reach: subgraphs, styles, notes, wrapping, most shapes and every family's less common statements, which real diagrams do use. Narrowing by package ("parser, layout, scene and renderer") removes nothing, because that is all merfolk's code is. The wildcard stays: about 2.9 MB of compiled code on a current device, for a first diagram in 19 ms instead of 45 and no interpreted merfolk code later. Nothing in merfolk depends on the profile being installed: without it the code runs interpreted, then JIT-compiled, as before.

**iOS** (Release app on the iOS 26.0 simulator; Swift is compiled ahead of time, so there is no interpreter to remove):

- `MermaidUIView`, 3 launches: view controller loaded to ready 22.7 ms, ready to drawn 19.7 ms (process start to `viewDidLoad` is about 370 ms on the simulator, mostly the simulator's launch).
- On a background task: cold parse 0.28, measurer 0.23, render 2.72, draw 5.36, **total 8.6 ms**; a second family in the same process 5.0 ms; warm 3.2 ms. The one-time part is CoreText: the core's own first scenes cost 0.06 to 0.55 ms per family (the bench's `cold` mode on macOS), the rest is the first `CTFont` and first glyph rasterisation. Nothing cheap to cut; prewarming fonts would move the cost, not remove it [I].

JVM, for reference (`bench cold`, macOS): the first scene of the first family costs 22 ms (class loading of the core), later families 1.6 to 11 ms on their first scene against 0.15 to 2.4 ms on their second [M].

## Memory

**Scene size** (`bench memory`): heap held per scene, as authored.

| Diagram | Weight (units) | Swift | JVM |
|---|---|---|---|
| Largest corpus scene: `gantt/…numeric-timestamps-with-dateformat-x-2` | 2,419 | 288 KB | 208 KB |
| `flowchart/demo-flowchart-expanded-node-shapes-001` (88 elements) | 1,269 | 176 KB | 130 KB |
| Sequence, 3,396 messages (50,000 characters, the source limit) | 40,803 | 6.66 MB | 4.10 MB |
| Gantt, 1,642 tasks (source limit) | 11,579 | 2.84 MB | 1.50 MB |
| Flowchart, 500 nodes, 500 labelled edges, 10 subgraphs | 12,472 | 2.06 MB | 1.49 MB |
| Class, 400 classes with members | 10,400 | 1.93 MB | 1.02 MB |

A unit (`SceneCache.weight`: each draw op, group, path command, text line and element) is 160 to 250 bytes in Swift and 100 to 130 on the JVM.

**Renderer caches**: each `SceneRenderer` holds one prepared scene (its own view's), text paints by size and weight, and colours for the last two palettes: bounded by the number of views [S]. The **process-wide scene cache** held 64 scenes by count only, so 64 scenes at the source limit would be about 400 MB in Swift. It now also caps the total weight at **100,000 units** (about 20 MB in Swift, 12 MB on the JVM), evicts least recently used first, and does not keep a scene heavier than that on its own (none of the limit-size scenes above is). A unit test in each language.

## Compatibility

### Android: a consumer at exactly the documented floors

`scratchpad/compat-android/` (throwaway, not in the repo): Gradle 8.10.2 on JDK 21, AGP **8.6.0**, Kotlin **2.1.0** with the Compose compiler plugin 2.1.0, `compileSdk` **35**, `targetSdk` 35, `minSdk` 24, Compose BOM 2024.12.01 and activity-compose 1.9.3 (what such an app would pick), against `publishToMavenLocal` output (redirected with `-Dmaven.repo.local`). It uses `Mermaid()` for all 12 families and `MermaidView` from code.

- **Found**: `kotlinx-coroutines-android` 1.11.0 depends on kotlin-stdlib **2.2.20**, so every app was lifted above the documented Kotlin 2.1 floor, and R8 in AGP 8.6 warned five times that it could not parse that Kotlin metadata. **Fixed**: coroutines 1.10.2 (built with Kotlin 2.1, depends on stdlib 2.1.0; merfolk uses only basic APIs). The app now resolves kotlin-stdlib 2.1.21, builds debug and R8-minified release (no keep rules of its own, as the README says) without warnings, and draws every family with both views on the API 36 and **API 24** emulators, no crash in logcat [M].
- A Compose app must add its own `foundation` (merfolk-compose keeps it an `implementation` dependency); expected, not a bug.
- Compose resolves to 1.11.4 from merfolk's BOM over the app's 2024.12.01, as documented.

### iOS: a consumer at the deployment floor

`scratchpad/compat-ios/` (XcodeGen, throwaway): iOS **16.0** deployment target, **Swift 5 language mode**, the package added **by URL** (a `file://` URL to this branch). Builds in Release for the simulator and for devices with no warnings from merfolk, and runs on the iOS 26.0 simulator (the oldest runtime installed) with every family [M].

**Xcode 26.6 is not installable here**: only Xcode 27.2 is on this Mac, there are no other toolchains, and Apple's downloads need an Apple ID sign-in. So the check ran with the oldest toolchain available, Xcode 27.2 (Swift 6.4.2). The README claimed "Xcode 16 or newer", which nothing has built with; it now says the package is checked with CI's Xcode (26.6) and that Xcode 16 is untested.

**CI**: the Swift job already built and tested with the image's Xcode 26.6 (Swift 6.3.3, build 17F113, in the run logs) before this track; that is the Debug iOS Simulator build that caught the `self.width` shadowing fixed in `0b0c8d5e` (in `MerfolkUIKit/CoreTextMeasurer.swift`). The job now pins `DEVELOPER_DIR` to that default Xcode and writes `xcodebuild -version` and `swift --version` to the run summary, and adds three steps:

- `swift build -c release` on macOS: MerfolkCore and the tool targets (fuzzer, bench, Pele runner) with the optimiser on. MerfolkUIKit and MerfolkSwiftUI are behind `#if canImport(UIKit)` and build empty on macOS, so this step does not cover them.
- `xcodebuild build -configuration Release` for the iOS Simulator: the UIKit and SwiftUI code (measurer, renderer, views) with the optimiser on. 70 s here [M].
- `xcodebuild test -only-testing:MerfolkUIKitTests` on the image's first available iPhone simulator, so the UIKit tests (the scene cache's weight cap among them) run in CI; until now they ran only by hand, since the target is empty under `swift test` on macOS. 131 tests in 10 suites, 22 s here on my own iOS 26.0 simulator [M].

## Re-checked after the merges (2026-11-22T16:35-08:00)

This branch was cut from `0b0c8d5e`, with 12 families. It was merged after the XY, radar, Sankey, block, architecture, packet, kanban, requirement and C4 families, 21 corpora and 4,931 sources in all. The cores were measured again the same way: "before" is the merge commit just before this branch (`ca73efee`, exported with `git archive`, with this branch's bench files copied in), "after" the merge of this branch; runs interleaved, on the same loaded M5 Pro (load averages 6 to 11) [M].

Every corpus stayed byte-identical: both conformance runners at 6,133 fixtures, 6,108 passed, 25 pending, 0 failed, and both regenerators leave the tree clean [M].

Swift, release, 3 interleaved runs per side, sum of per-fixture medians in µs (median per fixture in brackets):

| Family | n | Parse | Scene | Adaptive scene |
|---|---|---|---|---|
| architecture | 78 | 1,487 → 1,383 | 33,161 → 1,962 (418.5 → 18.8) | 33,291 → 2,241 |
| block | 118 | 1,496 → 1,470 | 1,766 → 1,751 (11.8 → 11.7) | 2,507 → 2,497 |
| c4 | 196 | 4,591 → 4,299 | 88,815 → 5,504 (442.5 → 18.2) | 92,927 → 11,515 |
| class | 602 | 12,946 → 12,119 | 18,233 → 16,628 (15.4 → 15.0) | 18,968 → 17,319 |
| er | 671 | 4,819 → 4,732 | 16,210 → 15,965 (7.2 → 7.2) | 15,534 → 15,309 |
| flowchart | 1,500 | 38,911 → 37,370 | 50,488 → 46,907 (18.0 → 16.9) | 85,223 → 80,006 |
| gantt | 129 | 3,948 → 3,732 | 78,056 → 21,841 (477.5 → 39.0) | 77,707 → 21,662 |
| gitgraph | 250 | 8,822 → 7,391 | 118,474 → 8,719 (474.3 → 24.0) | 109,736 → 8,635 |
| journey | 28 | 553 → 516 | 12,707 → 708 (449.1 → 21.7) | 13,157 → 1,155 |
| kanban | 46 | 805 → 738 | 21,071 → 685 (454.4 → 12.2) | 20,982 → 659 |
| mindmap | 84 | 2,471 → 2,255 | 39,711 → 2,082 (465.5 → 13.8) | 40,083 → 2,549 |
| packet | 29 | 215 → 185 | 12,381 → 267 (426.0 → 7.5) | 12,462 → 361 |
| pie | 62 | 1,437 → 1,136 | 32,082 → 1,592 (520.3 → 13.2) | 30,541 → 1,550 |
| quadrant | 50 | 2,479 → 2,117 | 23,142 → 1,514 (457.5 → 11.4) | 23,008 → 1,761 |
| radar | 103 | 2,376 → 1,880 | 50,863 → 2,880 (494.3 → 17.6) | 48,578 → 2,814 |
| requirement | 81 | 2,558 → 2,444 | 32,990 → 3,618 (406.7 → 37.3) | 33,429 → 4,253 |
| sankey | 35 | 1,222 → 1,158 | 19,081 → 2,646 (502.7 → 36.6) | 19,771 → 3,381 |
| sequence | 400 | 18,368 → 17,857 | 196,984 → 16,578 (483.9 → 31.6) | 209,948 → 29,850 |
| state | 305 | 18,387 → 18,363 | 18,613 → 17,943 (46.4 → 44.9) | 17,897 → 17,323 |
| timeline | 44 | 1,672 → 1,471 | 20,441 → 2,812 (462.0 → 52.0) | 22,049 → 4,573 |
| xychart | 120 | 3,379 → 3,033 | 60,788 → 6,632 (508.5 → 52.8) | 64,373 → 9,882 |
| **all** | 4,931 | 132,901 → 125,234 | 942,062 → 178,778 | 990,350 → 239,433 |

The new families all call the theme resolver without overrides, as the eight did, so the once-per-scheme derivation takes the same 400 to 500 µs off each of their scenes; block diagrams (like flowcharts, class, ER and state) never asked for it and did not move.

JVM (JDK 25, after warm-up), 6 interleaved processes per side (3 before first, 3 after first):

| | Parse | Scene | Adaptive scene |
|---|---|---|---|
| **all** (4,931) | 57,866 → 69,989 | 141,302 → 74,190 (12.2 → 6.3 per fixture) | 159,485 → 92,318 |

Every non-flowchart family's scene is 3 to 10 times faster, as in Swift. The JVM parse sums are about 20% higher after in all six pairs and in every family, although no parser changed: only `ThemeResolver.kt` and `NodeShapes.kt` differ in the Kotlin core, and the parser resolves themes only for a source's `themeVariables`. With only this branch's `ThemeResolver.kt` applied to "before", parse came out between the two (60 to 63 ms over 3 runs). It reads as the JIT compiling the shared code differently once the scenes stop spending their time in the derivation and `NodeShapes.input` compiles, the kind of shift the "JIT noise" note above describes; not chased further [I]. Swift parse, compiled ahead of time, is 6% faster.

Cold mode (Swift, `MerfolkBench cold`, first scene of each family in a fresh process, µs, before → after): pie 525 → 37, kanban 502 → 22, packet 524 → 41, gitgraph 508 → 61, C4 991 → 537, architecture 1,010 → 655, requirement 820 → 434; flowchart 240 → 246 and block 300 → 311 unchanged.

On a device (after only): `RenderPerfTest` over all 43 gallery samples on my own API 36 emulator (software GPU, debug build, 30 runs after 5) gives a median full render step of 0.65 to 3.2 ms per sample; the newer families sit with the rest: XY chart 1.47, radar 0.69, architecture 0.82, packet 0.92, Sankey 0.65 to 2.05, block 0.99 to 1.22, kanban 1.14, requirement 1.40, C4 1.72 to 1.83 [M].

## Rerunning

```sh
# Cores (from the repo root)
(cd kotlin && ./gradlew :merfolk-core:bench -Pbench.args="time /tmp/kotlin.tsv 9 5")
swift run -c release MerfolkBench time /tmp/swift.tsv 7 2
swift run -c release MerfolkBench cold
swift run -c release MerfolkBench memory 10 [big.mmd ...]
# Pele alone: see tools/layout-bakeoff/README.md (MerfolkPeleDiff, :merfolk-core:peleDiff)
# Android demo samples, on a device of your own:
(cd kotlin && ANDROID_SERIAL=<serial> ./gradlew :demo:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.makeramen.merfolk.demo.RenderPerfTest)
adb -s <serial> logcat -d -s merfolk-perf:I
```
