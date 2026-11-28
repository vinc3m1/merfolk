# Platform strategy: core language, bindings and packaging

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

- Date: 2026-11-01T17:57-08:00
- Status: Superseded on 2026-11-16 by [ADR 0009](../../decisions/0009-two-native-implementations.md) and the [native architecture doc](../../design/2026-11-16-native-architecture.md)
- Authors: coordinator + writing subagent
- ADR: [0003 — Core language and platform strategy](../../decisions/0003-core-language-and-platform-strategy.md) (superseded by 0009)

> **Superseded (2026-11-16).** merfolk is now two native implementations, Kotlin for Android and Swift for iOS, with no Rust ([ADR 0009](../../decisions/0009-two-native-implementations.md)). The current design is the [native architecture doc](../../design/2026-11-16-native-architecture.md). This doc is kept as the record of the option analysis. Its recommendation of a Rust core, and the boundary, size, packaging and spike plans built on it, are not the plan.

**Sources.** Every number below is tagged with the research note it comes from. All notes are in `docs/research/`:

| Tag | Note |
|---|---|
| [CLB] | `2026-11-01-core-language-and-bindings.md` (decision matrix, size budget) |
| [MDD] | `2026-11-01-merman-deep-dive.md` |
| [RTV] | `2026-11-01-rendering-text-and-views.md` |
| [IR] | `2026-11-01-ir-and-interchange-formats.md` |
| [MI] | `2026-11-01-mermaid-internals.md` |
| [PA] | `2026-11-01-prior-art.md` |

"(est.)" marks an estimate made in the research notes. "(uncertain)" marks a claim the notes could not confirm. "(proposed threshold)" marks a pass/fail number this doc introduces, which the owner can tune.

---

## 1. Summary (the recommendation before 2026-11-16)

We recommend **option (c): a Rust core (parser, model, layout, theme, scene) with thin native view layers** in Swift (CoreGraphics/SwiftUI), Kotlin (Canvas/Compose), TypeScript (Canvas/SVG) and Dart. The deciding factor is that merfolk is a *library inside someone else's app*. A Rust C ABI carries no runtime and coexists with whatever the host ships. A Kotlin/Native XCFramework does not: JetBrains advises against more than one per app, and PowerSync moved its *Swift* SDK off exactly that model in May 2026 while keeping KMP for its Kotlin SDK [CLB §4.1, §3.2]. Rust's estimated size fits the budget on all three of Android, iOS and web, and it is the only core that reaches web, Flutter and React Native with one implementation. KMP's real advantage, which is no native code on Android, is acknowledged here. We contain the Android risk with a chunky, callback-free boundary and a defined migration off JNA. KMP hosts are still served through an optional KMP-friendly Kotlin module and a CMP renderer. A Swift core (option (e), as MermaidKit has built) is the best iOS option. It loses today only on Android runtime size and toolchain maturity, and a Foundation-free spike could reopen it. The decision stays **Proposed** until spikes S1–S3 pass (S4 and S5 are optional; §10).

## 2. Goals and constraints

- **It is a library, not an app.** merfolk is embedded in apps we do not control: Swift-only, Kotlin-only, already-KMP, Flutter, React Native and web. It must coexist with the host's other SDKs and runtimes, and it must feel idiomatic in each host language [CLB §0].
- **Adoptable one layer at a time.** Hosts can use parser → model → layout → theme → scene → view, or any prefix of it. Some will want only the parser, or only the scene drawn by their own renderer [CLB §0, IR §5].
- **Mobile-first and fast.** That means scrolling lists of diagrams, and streaming LLM output that re-parses on every token [CLB §0, RTV §3.3].
- **Binary size is a key criterion**, set by the owner [CLB §0].
- **Reach.** iOS and Android first. Web/WASM, Flutter and React Native come later, with desktop, Node, Python and a CLI as cheap extras [CLB §0].
- **Untrusted input.** Mermaid source often comes from users or LLMs, so the parser must be memory-safe, fuzzable and resource-bounded [CLB §0].
- **Native view layer regardless of core.** CoreText, Dynamic Type, VoiceOver and Compose semantics come for free only with native renderers [CLB §4.4, RTV §2.1]. This holds for every option, so the core-language decision is about the layers *below* the view.

## 3. Options considered

- **(a) KMP core + CMP UI everywhere.**
- **(b) KMP core + native views.** SwiftUI/CG on iOS, Compose on Android, with CMP optional.
- **(c) Rust core + native views.** Swift, Kotlin, TS and Dart renderers.
- **(d) Fully native.** Separate Swift and Kotlin implementations that share a spec and conformance tests, as Lottie does.
- **(e) Swift core everywhere, with JNI on Android.** This option was added after the prior-art survey and is evaluated in §3.3. It is not in the research matrix.

### 3.1 Condensed decision matrix

Scores are from [CLB §9]: ●●● strong, ●● OK, ● weak. Size figures are (est.) unless a source is named.

| Criterion | (a) KMP + CMP | (b) KMP + native | (c) Rust + native | (d) Fully native |
|---|---|---|---|---|
| Android size | DEX ~0.3–1 MB plus Compose, which is usually already present | DEX ~0.3–1 MB after R8 ●●● | `.so` ≈1–2.5 MB/ABI stripped, ~0.5–1 MB compressed. JNA adds 0.18 MB/ABI plus ~100 KB DEX (0 with JNI) ●● | DEX ~0.3–1 MB ●●● |
| iOS size | K/N ≈2–5 MB **plus Skia/CMP ≈9 MB** (JetBrains) to 23–25 MB (2023 measurement) ● | K/N ≈2–5 MB, duplicated if the host has its own KMP ●● | ≈1–2.5 MB linked, no runtime ●●● | Swift ≈0.5–1.5 MB ●●● |
| Web size | CMP/Wasm, multi-MB with Skia ● | Kotlin/JS or Wasm ~0.5–1.5 MB ●● | WASM ≈300–800 KB gzip ●●● | needs a third implementation ● |
| Idiomatic Swift API | ● | ●● (hand-written wrapper; SKIE or Swift-export churn) | ●●● (UniFFI Swift plus a thin SwiftUI layer) | ●●● |
| Coexisting in a host | ● (second runtime, no type sharing) | ● for Swift hosts; ●●● for KMP hosts via klib | ●●● (~100–300 KB duplicated std at most) | ●●● |
| Native text / Dynamic Type / a11y on iOS | ● (Skia text; Dynamic Type only in 1.13-alpha) | ●●● | ●●● | ●●● |
| **Native-crash / JNI risk on Android** | ●●● none | **●●● none** | ●● (one `.so`; mitigated, §5) | ●●● none |
| Native-core perf upside | ● | ●● (K/N on iOS uncertain) | ●●● (arenas, no GC, same code on both OSes) | ●● |
| Reach (web, Node, Flutter, RN, Python, CLI) | ●● | ● | ●●● | ● |
| Reuse of the Rust Mermaid ecosystem | ● | ● | ●●● | ● |
| Team fit | ●●● if Kotlin-centric | ●●● | ●● (Rust + Swift + Kotlin) | ●● (two codebases) |
| Toolchain stability | ●● | ●● (Swift export Beta; SKIE lag) | ●● (UniFFI 0.x breaks ~2×/yr) | ●●● |

The overall ranking against merfolk's goals is **(c) > (b) > (d) > (a)** [CLB §9]. (e) is not in that matrix, and §3.3 places it as conditional on S5.

- **(a)** fails on iOS size, native text and accessibility, and coexistence. CMP-only hosts can still be served from (c) through an optional CMP renderer.
- **(d)** is the most idiomatic option, but it doubles the hardest work: dozens of grammars plus a dagre/ELK-class layout, which must produce *identical* geometry on both platforms. It has no web, Flutter or RN story [CLB §8]. LottieFiles itself moved its newer runtimes onto a shared Rust core (dotlottie-rs) [CLB §1.2]. The Lottie model is still right for the **view layer**, and we adopt it there.

### 3.2 The case for (b), stated fairly

(b) is the strongest alternative, and it is the owner's starting lean.

- **Android is where KMP is strictly better** [CLB §2.5]. The code is ordinary bytecode on ART. There is no `.so`, no JNA, no 16 KB alignment, no native symbol upload, and crashes are Java stack traces deobfuscated through the R8 mapping. Its Android footprint is the smallest of any shared-core option, an estimated 0.3–1 MB of DEX after R8, because the host almost always already has the Kotlin stdlib [CLB §4.3].
- **Team fit.** It is one language for the core and the Android layer, and the owner's expertise applies directly.
- **The pattern is mainstream for apps.** Google Docs iOS runs KMP shared logic under native UI [CLB §4.7].
- **It is practical for Mermaid specifically.** **mermaid-native** (botiverse; Apache-2.0; 7★) is an existing KMP + Compose Mermaid renderer [PA §2]:
  - `mermaid-core` (a parser plus typed models) builds for every KMP target;
  - it has a pluggable layout API with a `mermaid-layout-simple` engine, an SVG renderer and a CMP canvas on Android, iOS, desktop and Wasm;
  - it claims 32 families "with feature-specific limits" and exposes a content description;
  - it publishes to its own Maven repository, not Central.

  cmp-mermaid and huarangmeng/diagram are smaller KMP ports [CLB §4.7]. These projects show that a KMP Mermaid core can be built. Its module split and pluggable layout API are worth studying whatever we choose.

**Why (b) is not the recommendation.** Its costs fall on the non-Kotlin hosts that a third-party library must serve:

- **Swift-only hosts.** Each K/N framework carries its own runtime and stdlib. JetBrains "do[es] not recommend" more than one per app, and only the app owner can build the umbrella fix. The thin-framework request (KMT-2364) has no roadmap item [CLB §4.1].
- **PowerSync.** Its **Swift SDK** shipped this exact model (a precompiled KMP XCFramework of its Kotlin SDK, exported through SKIE and KMMBridge). On 2026-05-27, v1.14.0 rewrote it in pure Swift with the public API unchanged. The release notes cite better performance, simpler future platform integrations, and being able to debug the SDK in Xcode. Binary size and release coupling are inferred in [CLB §4.1], not stated by PowerSync. **Its Kotlin SDK is still KMP and actively maintained** (v1.15.2, 2026-09-28). The lesson is specific: a KMP framework delivered to *Swift hosts* as a third-party SDK. KMP was not a failure for Kotlin hosts. (Coordinator-verified 2026-11-01T18:10-08:00 against the [powersync-swift 1.14.0 release](https://github.com/powersync-ja/powersync-swift/releases/tag/1.14.0) and the powersync-kotlin releases.)
- **The Swift API.** We would write a Swift wrapper anyway, because Obj-C export erases generics and Swift export is Beta with no XCFramework story [CLB §4.2]. That is the same work as wrapping UniFFI output.
- **iOS size and performance.** The K/N core is an estimated 2–5 MB, against 1–2.5 MB for Rust [CLB §4.3]. K/N is the least predictable performance leg: no JIT and its own GC. The notes guess it is "probably 1.5–3× slower than Rust on allocation-heavy layout" (est., uncertain) [CLB §4.5].
- **Reach.** Kotlin/Wasm can export only top-level functions with primitive or opaque signatures. Flutter and RN have only stale community bridges [CLB §4.6].
- **Competition.** mermaid-native already holds the KMP/Compose niche [PA §2], so (b) would differentiate merfolk less.

**When (b) would be the right choice** [CLB "Implications"]: if talking to target users shows that **≥70% are KMP/Compose apps, that iOS is reached mainly through those KMP hosts, and that web, Flutter and RN are out of scope**. In that world the Swift-host and reach costs mostly disappear, and KMP's Android advantage dominates. §10 lists the spike results that would also push us there. **(c) keeps the door open:** KMP hosts get a klib that uses cinterop to the Rust staticlib and folds into *their* umbrella framework, so there is no second K/N runtime (§4). (b) closes the non-Kotlin doors.

### 3.3 Option (e): Swift core with JNI on Android

The owner is interested in this option, so it gets the same treatment as (b). The shape is the same as (c), a shared core feeding a scene to thin native painters, but the core is written in Swift. iOS links it natively. Android loads it as a `.so` behind JNI, either hand-written or generated by swift-java `jextract` (0.4.2) [CLB §5]. Web uses the Swift WASM SDK that ships with Swift 6.3 [CLB §5].

**It has been built.** **MermaidKit** (2389-research; MIT; 14★; created 2026-07-16) is a working example [PA §2]:
- One Swift layout core produces a `RenderScene` covering 30 diagram types.
- It projects that scene to **`SceneWire` JSON** over a C ABI. Thin painters draw it: CoreGraphics/CoreText on Apple, Kotlin Canvas through JNI on Android, SkiaSharp on Windows, a Flutter `CustomPainter` through dart:ffi, WASM, and Cairo on Linux.
- It claims [S] byte-identical scenes across platforms with CI gates, injected text measurement (`DiagramTextMeasurer`), whole-diagram VoiceOver descriptions, Dynamic Type re-layout, and under ~15 ms cold per diagram.
- That validates both the architecture we recommend (core → scene → thin native painter, injected measurer) and the claim that a Swift core *can* reach Android, Flutter, Windows and WASM.

**JNI risk is not the differentiator.** Rust and Swift both ship a native `.so` per ABI behind a JNI-style boundary. Everything in §5 carries over unchanged: a chunky surface, no JVM callbacks, two-phase measurement, 16 KB alignment, symbol upload, R8 rules and fuzzing. Swift traps (`fatalError`, a forced unwrap of nil, overflow) abort the process rather than unwinding. That would make "panics become exceptions" harder than under Rust's `catch_unwind` (inference, uncertain: needs checking against the Swift Android SDK). On the boundary itself the two options are about even. Only (b) and (d) avoid native code on Android.

**Where (e) is stronger than (c):**
- **iOS size.** The Swift runtime ships in the OS, so the runtime adds nothing on iOS, and the core code is ≈0.5–1.5 MB (est.) [CLB §9, column (d)]. That is the smallest iOS footprint of any shared core.
- **iOS ergonomics.** It is the most idiomatic iOS API possible, with no binding generator, no wrapper and no XCFramework of foreign code. It debugs natively in Xcode, which is exactly what PowerSync lost with KMP [CLB §4.1].
- **Contributors.** The iOS contributor pool can work on the core, not only on the view layer [CLB §5: "one language for the iOS-native team"].
- **It is proven end to end.** MermaidKit has already run this architecture on Android, Flutter, Windows and WASM [PA §2].

**Where (e) is weaker than (c):**
- **Runtime and Foundation size on Android, the main issue.**
  - MermaidKit's own `android/README.md` says "one ABI's native payload is ~64 MB (the Swift runtime + Foundation/ICU)". It names trimming Foundation/ICU as its main size lever (coordinator-verified 2026-11-01: [MermaidKit android/README.md](https://github.com/2389-research/MermaidKit/blob/main/android/README.md); not in the research notes).
  - With the static runtime and FoundationEssentials only, about 18 MB of `.so` remains [CLB §5].
  - The research also cites a 124 MB "Fuse" hello-world APK [CLB §5].
  - Even 18 MB is about 7× the 2.5 MB `full` budget (§7) and about 15× the 1.2 MB `lite` budget. On Android, (e) currently costs more than any other option.
- **Toolchain maturity.**
  - The official Android SDK arrived only in Swift 6.3 (Mar 2026).
  - swift-java is pre-1.0.
  - On-device debugging "may work for small examples" [CLB §5].
  - Rust's Android targets are Tier 2, and its toolchain has years of production use in Firefox, Signal and Bitwarden [CLB §1.1–1.2].
- **Reach.**
  - A C ABI makes Flutter dart:ffi possible, and MermaidKit does it [PA §2]. Swift has nothing like flutter_rust_bridge, ubrn, napi-rs or PyO3, so the Flutter, RN, Node and Python bindings would be hand-written [CLB §1.1, §5].
  - The size of Swift's WASM output is unmeasured in our notes (uncertain). It is likely to have the same runtime and Foundation problem unless Foundation-free.
- **Ecosystem reuse.** We could not depend on merman's `dugong`/`dugong-graphlib` crates (§9). The layout would be ported or written in Swift. elk-swift exists, but it is EPL-2.0 [PA §4].
- **MermaidKit-specific notes** (these are not inherent to Swift):
  - `SceneWire` is JSON, which is the costliest hot-path encoding (§6).
  - MermaidKit lacks per-node accessibility and hit-testing [PA, inferred from its README].

**Mitigation to evaluate.** The Android size problem comes mostly from Foundation and ICU, not from Swift itself. Two paths could remove it:
1. **A Foundation-free core**: stdlib only, with no `Foundation` import anywhere in the core. Strings, Unicode and formatting would come from the stdlib or small hand-written code.
2. **Embedded Swift**: no runtime, and generics fully specialized. It is **experimental**. Its support for android-arm64 and its ergonomics for a codebase this size are **uncertain**, and none of the research notes measured it.

Spike **S5** (§10) measures this.

**Verdict.** (e) is not the recommendation **today**, because its Android size is an order of magnitude over budget and its Android toolchain is months old. Its iOS story is better than (c)'s, and MermaidKit proves it can be built. **If S5 passes and the Swift Android tooling holds up, (e) becomes a serious contender to (c).** At that point the comparison comes down to reach (Flutter/RN/Node/Python bindings, WASM size), reuse of the Rust crates, and Swift's catch-on-trap story, set against iOS ergonomics and the contributor pool. This is consistent with the research verdict, "not now; revisit in 2027 if Foundation-free size gets small" [CLB §5].

### 3.4 Competitive positioning

There are now more than 40 non-JS Mermaid renderers, most created between January and October 2026 [PA TL;DR]. "Mermaid without a browser" is a commodity. **None of them offers a real native view layer.** Every mobile library ends in a bitmap, a single layer or canvas drawing, or an SVG string. None exposes per-element accessibility, hit-testing or streaming-safe incremental updates as a first-class API [PA §5]. That gap is merfolk's wedge.

The wedge lives in the view layer and the scene contract, which are native under (b), (c) and (d) alike. The core-language choice does not create the wedge. It decides how small, fast and widely deployable the layers under it are.

### 3.5 Option (f): a KMP-compatible Kotlin implementation plus a native Swift implementation

*Added 2026-11-01T18:08-08:00 at the owner's suggestion.*

This is a variant of (d) in which the Kotlin implementation is **KMP `commonMain` code**, not Android-only:
- On Android, it ships as plain bytecode.
- KMP/CMP hosts consume it as a klib inside their own umbrella framework, including on iOS.
- Kotlin/Wasm can optionally carry it to the web.

Native Swift-only iOS hosts get a **separate pure-Swift implementation** of the parser and layout. The view layers and the scene contract are the same as in (c). Only the core is duplicated.

**What PowerSync actually does (coordinator-verified 2026-11-01T18:08-08:00).** PowerSync's SDKs look like (f): a KMP Kotlin SDK and a native Swift SDK. But its hard, shared logic lives in **`powersync-sqlite-core`**, a **Rust** Cargo workspace built as a SQLite extension. The repo's C byte count is mostly vendored SQLite. It ships its own `Package.swift`, plus `android/` and `dart/` packaging. The Swift 1.14.0 rewrite "loads the core extension via a direct function call". So PowerSync's real architecture is **one shared Rust core with idiomatic native SDKs per platform**, which is the shape of (c). It did not duplicate its core logic.

**Pros of (f):**
- **No native code on any platform.** Android has no `.so`, JNI, JNA, 16 KB alignment or symbol upload. iOS has no foreign binary, no extra runtime, and debugs fully in Xcode. This is the only option that fully removes the owner's Android native-risk concern and the iOS coexistence concern at the same time.
- **Smallest footprint on both platforms:** Android DEX ~0.3–1 MB after R8, and Swift ~0.5–1.5 MB with the runtime in the OS (est.) [CLB §9].
- **The most idiomatic API on each platform.** Each half has a natural contributor pool.
- **KMP hosts are served natively.** This is better than (c)'s cinterop klib.

**Cons of (f):**
- **The hardest code is written twice:** about 30 diagram grammars plus a layered layout engine of ELK or dagre class, with compound graphs and edge routing, plus sequence, gantt and tree layouts. For scale, merman needed ~1.35M lines to chase full mermaid.js parity [MDD TL;DR]. merfolk would aim lower, but the layout core alone is tens of thousands of lines.
- **The two implementations drift.** "Identical layout on iOS and Android" becomes a continuous conformance effort, not a property of the build. A shared golden-scene corpus (§9) catches drift but does not prevent it. Mitigation: a deterministic text measurer in tests, and byte-for-byte scene comparison.
- **Every fix and every new Mermaid feature lands twice.** The research found that LottieFiles itself moved newer runtimes onto a shared Rust core (dotlottie-rs) [CLB §1.2].
- **Reach:** Kotlin/Wasm for web is possible but limited [CLB §4.6]. Flutter and RN have no story.
- **Performance work is done twice**, on ART and Swift ARC, and benchmarks do not transfer between them.

**A cheaper staging of (f):**
1. Build the Kotlin `commonMain` core first as the reference implementation, for Android plus KMP hosts.
2. Freeze the scene contract and a golden conformance corpus.
3. Port to Swift once the reference has stabilised. Until then, iOS is served only to KMP hosts.

This delays native-Swift iOS support, which conflicts with the owner's stated primary audience (§11a).

**When (f) would be the right choice:**
- **S1 or S3 fail badly.** Rust's fixed size or the Android boundary costs prove unacceptable, *and* the owner prefers paying double engineering over shipping any native code.
- **Or** the project gets enough sustained contributors on both platforms that duplication is affordable.

Otherwise (c) gets most of (f)'s benefits (native, idiomatic SDKs per platform, with the PowerSync pattern) while implementing the hard part once.

**Verdict:** this is the **primary fallback if the Rust spikes fail**. It ranks ahead of (b) for a native-iOS-first audience, because it avoids the K/N-in-Swift-host problem entirely.

## 4. Recommendation before 2026-11-16: (c) Rust core with native view layers

```
Mermaid source ─► Rust core (parse → model → layout → theme → scene) ─► FlatBuffers Scene bytes
                       ▲  text-measure requests / metrics (batch)          │
                       └──────────────── host ◄─────────────────────────────┘
host renderers: MerfolkSwiftUI/UIKit (CoreGraphics+CoreText) · merfolk-compose/-view (Canvas)
                @merfolk/canvas|svg (TS) · Flutter CustomPainter · (later) RN
```

- **Core.** A Rust workspace with crates per layer (syntax, model, layout, theme, scene, optional text) behind one `merfolk` facade with cargo features. `merfolk-ffi` is the only cdylib/staticlib, and `merfolk-wasm` is the web surface [CLB "Suggested structure"].
- **Contracts.**
  - The scene uses a versioned FlatBuffers schema in `spec/scene.fbs`. It doubles as the renderer conformance contract [CLB §6].
  - The public JSON formats (semantic model, ELK-profile layout, scene JSON) carry `format` + `version` envelopes [IR §4.3, §5.2].
- **View layers.** These are pure Swift, Kotlin, TS and Dart players, each roughly 1–2k LOC (est.) [RTV §2.1].
  - They draw from the scene with the platform text stack.
  - Theme tokens are resolved at draw time, so dark/light is a repaint, not a relayout [RTV TL;DR].
  - Per-element accessibility and hit-testing come from the scene's semantic element table [RTV "Implications" §4–5].
- **Optional modules for Compose Multiplatform hosts:**
  - **`merfolk-kmp`**: a thin, KMP-friendly Kotlin wrapper published as a klib. Android reuses the AAR. iOS uses cinterop to the Rust staticlib (Gobley-style or hand-written), so it folds into the host's umbrella with no extra K/N runtime [CLB §7].
  - **`merfolk-compose-mp`**: a CMP renderer that reads the same scene, for CMP-everywhere hosts [CLB §7].

## 5. Android native-risk plan (for the Rust core; not needed under ADR 0009)

This section is written for a reader who knows JNI's failure modes. The goal is to *design out* the JNI bug classes (local and global ref leaks, pending exceptions, attach/detach, callback lifetimes) rather than handle them carefully. What remains is a release-engineering obligation [CLB §2.5].

### 5.1 Start with UniFFI (JNA) for velocity

- Use UniFFI 0.32.x (0.32.1 shipped 2026-09-08) [CLB §1.1]. It generates the Kotlin and Swift bindings from one proc-macro surface, so iOS and Android stay in lockstep while the API is still moving.
- Its Kotlin backend still uses JNA. That costs `libjnidispatch.so` at 176 KB on arm64 (126 KB v7a, 127 KB x86_64) and a 223 KB `classes.jar` before R8 [CLB §1.3].
- Which bug class each binding strategy removes is laid out in [CLB §2.1]. With UniFFI over JNA, user code holds no JNI refs, errors travel as a `RustCallStatus`, and every call is wrapped in `catch_unwind`.
- Known JNA hazards to guard against:
  - bool width;
  - R8 stripping `@Structure.FieldOrder`. WordPress-Android hit this in May 2026 under AGP 9, and it crashed only minified release builds;
  - JNA loading skips `JNI_OnLoad` (uniffi #1778) [CLB §2.1].

### 5.2 Keep the boundary chunky

The exported surface is about 3–5 entry points, all synchronous and called from the host's background executor (`Dispatchers.Default`). There is no `async` and no tokio in the binary [CLB §1.5].

| Entry point | Shape |
|---|---|
| `Job.start(source, config) -> Job` | Opaque handle. Parses and builds the model. |
| `Job.step() -> Step` | `NeedsMeasurement(requests: bytes)` · `Done(scene: bytes)` · `Err(MerfolkError)` |
| `Job.provide(metrics: bytes)` | Answers one measurement round. |
| `Job.close()` / `cancel()` | Explicit `use {}`, with a cleaner as fallback. |
| `parse(source) -> model` | Value data, for tools, linters and editors. |

- **Opaque handles only where state is needed:** the job, and later a `Document` for streaming re-parse and hit-testing. Everything else is value data: small UniFFI records for config and errors, and byte buffers for requests, metrics and the scene [CLB §2.2].
- **No JVM callbacks.** Text measurement uses a **resumable two-phase batch state machine** [RTV §1.4]:
  1. The core collects every `(text, style, max_width, wrap)` request, deduplicated.
  2. The host measures all of them at once with `StaticLayout`/`TextMeasurer` (or CoreText, or Canvas `measureText`).
  3. The host calls `provide`, and the core lays out.
  4. Width-dependent cases, such as sequence notes, may need a second round.

  This gives one FFI crossing per round, not one per label. The core never calls into the JVM, so there is no thread attach, no callback lifetime and no JNA callback thread [CLB §2.2].

  The protocol is also replayable: a recorded response file becomes a deterministic test fixture [RTV §1.4]. This is a deliberate departure from merman's synchronous per-label callback, which forces one engine per worker thread (`BUSY` on concurrent use) [MDD §2].
- **Why not finer-grained calls?** The cost per call is ≈2.9 µs over JNA, or ≈15 µs with strings or records, measured on an M4 Max desktop JVM, not Android [CLB §1.5]. Per-node accessors on a 10k-field scene would cost ~30–150 ms [CLB §6]. At a handful of calls per render, the overhead does not matter.

### 5.3 Panics become exceptions; no `unwrap` across the FFI boundary

- **Keep `panic=unwind` on mobile.** UniFFI's `catch_unwind` turns a panic into a Kotlin `InternalException`. `panic=abort` saves size, but it turns every panic into an uncatchable SIGABRT. Accept the ~10–20% size cost (est.) [CLB §1.3]. Use `panic=abort` on WASM only [CLB "Suggested size budget"].
- **No `unwrap` across the boundary.**
  - `merfolk-ffi` and the core crates deny `clippy::unwrap_used`, `expect_used` and `panic`.
  - Errors are a typed `MerfolkError` (parse diagnostics, cancelled, limit exceeded, internal).
  - A panic hook captures a backtrace into the error message, because a caught panic otherwise reaches Kotlin with no Rust frames (inference) [CLB §2.2].
- **No `unsafe` outside `merfolk-ffi`.** Use `#![forbid(unsafe_code)]` elsewhere. merman does the same in 23 crates and keeps ~506 `unsafe` matches confined to its FFI crate [MDD §4].
- **What remains uncatchable**, and how we handle it:
  - stack overflow: no recursion on attacker-controlled depth, plus an explicit nesting limit;
  - OOM and runaway work: hard limits on source size, node/edge count and layout iterations [PA "Avoid"], plus cooperative cancellation (merman's `OperationControl` idea [MDD "Recommendation"]);
  - bugs in `unsafe` dependencies: keep the dependency list short and audited.

### 5.4 Release engineering

- **16 KB page size.** Google's page says app updates without support "can't be released" from **2027-02-01** [CLB §2.3]. NDK r28+ links 16 KB-aligned by default. Older NDKs need `-C link-arg=-Wl,-z,max-page-size=16384`. CI verifies alignment with `llvm-objdump -p | grep LOAD` (expect `2**14`) or `zipalign -c -P 16`. JNA 5.19.1's arm64 and x86_64 libraries are already aligned [CLB §2.3].
- **Symbols.**
  - Publish unstripped `.so` files (or a symbol zip) with GNU build IDs on every release, so hosts can set `ndk.debugSymbolLevel`.
  - Document Crashlytics `unstrippedNativeLibsDir` and Sentry `debug-files upload` [CLB §1.4].
  - On iOS the Rust code is linked into the app, so the app's dSYM covers it [CLB §1.4].
- **R8.** The AAR ships consumer rules: Mozilla's JNA set (`com.sun.jna.**` plus the annotation, InnerClasses and Signature attributes) and the generated binding classes [CLB §2.1]. CI builds a **minified release** sample app and runs it, to catch the WordPress-class failure.
- **ABIs.** Ship `arm64-v8a`, `armeabi-v7a` and `x86_64`. App Bundles deliver one ABI per device [CLB §2.3]. The size of the remaining v7a population is uncertain [CLB §2.3].

### 5.5 Fuzz the parser

- Run `cargo fuzz` targets per diagram family in CI. Add differential fuzzing against pinned mermaid.js accept/reject [CLB §2.2, PA "Reuse"]. merman runs 7 fuzz jobs [MDD §4].
- Seed the fuzzers from mermaid's ~2,150 e2e fixtures (MIT) [MI TL;DR] and merman's 4,056 `.mmd` inputs (provenance check pending) [MDD §4].

### 5.6 Migration path off JNA

Once the boundary is stable and profiled (after S3 and a first public release):

1. **Preferred:** the UniFFI JNI backend (`uniffi-bindgen-kotlin-jni`), which is experimental and unreleased, with PRs merged 2026-10-26 and 2026-10-28 [CLB §1.1]. It keeps the Swift and Kotlin bindings generated from one source, uses `catch_unwind` and `PushLocalFrame`/`PopLocalFrame`, and needs no extra `.so` [CLB §2.1].
2. **Fallback:** about 5 hand-written `jni-rs` 0.22 entry points [CLB TL;DR].
   - `RegisterNatives` in `JNI_OnLoad`.
   - Every entry wrapped in Signal's `run_ffi_safe` pattern (panic → Java exception) [CLB §1.2].
   - `jlong` handles with a Kotlin `Cleaner`/`AutoCloseable`.
   - `NewDirectByteBuffer` for the scene, and keep rules only for the `native` holders [CLB §2.3].
   - For scale, merman's hand-written `RegisterNatives` crate is a 1,418-line `lib.rs` [MDD §3]. A five-entry surface should be much smaller.

Either path removes `libjnidispatch.so`, the JNA DEX and the JNA keep rules. The chunky shape makes the swap mechanical. Because Kotlin callers see the same API, the change is invisible to hosts.

## 6. Native performance plan (for the Rust core)

- **Zero-copy scene.**
  - One layout pass writes one FlatBuffers buffer: flat op stream, shared paths, strokes, paint tokens, text runs with line boxes, and a semantic element table [RTV "Implications" §4, CLB §6].
  - Kotlin receives it as a **DirectByteBuffer**. UniFFI 0.32 passes `&[u8]` as a direct `ByteBuffer`, and with jni-rs `NewDirectByteBuffer` wraps Rust memory [CLB §3].
  - Kotlin reads through generated FlatBuffers accessors and allocates only for what it touches. Swift reads `UnsafeRawBufferPointer`. Web reads a `Uint8Array` view of WASM memory and copies out, because memory growth detaches views [CLB §6].
  - (uncertain) Whether UniFFI can *return* a zero-copy view of Rust-owned memory, rather than copying into a JVM buffer, is unverified. If it cannot, that strengthens the case for the JNI migration in §5.6. S3 measures it.
  - Alternatives: UniFFI records allocate a full host object graph, and JSON is the costliest. Both are kept for config/errors and for debug/export respectively [CLB §6]. A hand-rolled opcode stream is a later optimisation, to try only after profiling [CLB §6].
- **Arena-allocated layout.**
  - Sugiyama/dagre layout allocates heavily: network simplex, repeated ordering passes, coordinate assignment.
  - In Rust it runs on index-based graphs (`Vec<Node>` with `u32` ids, bumpalo) and is freed in one shot. None of it reaches the ART heap, which matters when a LazyColumn lays out dozens of diagrams during a scroll [CLB §3].
  - The `Scene` is immutable and `Send + Sync`. It is cached by `hash(source, metric theme, font scale, measurer fingerprint)` with a synchronous peek, so cached diagrams draw on the first frame [RTV TL;DR].
- **The same core everywhere.** iOS and Android run identical machine code, so desktop benchmarks and profiles transfer, and neither platform is the "slow leg" [CLB §3].
- **Honest expectations.**
  - For typical diagrams (≤ 200 nodes) both Rust and Kotlin should lay out in single-digit milliseconds on a modern phone (est.). The Rust advantage shows on 1k+ node graphs, in GC-free tail latency, and in streaming re-parse loops [CLB §3].
  - For reference, merman measures `flowchart_medium` at ~1.7 ms and `flowchart_large` at ~11.5 ms on an M4 Pro desktop. The research guesses phones are 3–6× slower (est.) [MDD §5].
  - S2 replaces these estimates with measurements.

## 7. Binary size budget (for the Rust core)

These targets come from [CLB "Suggested size budget"] and are enforced **as a CI gate** on every PR:

| Artifact | `full` (all families, dagre; ELK optional) | `lite` (flowchart, sequence, class, state, ER) |
|---|---|---|
| Android `libmerfolk.so` arm64, stripped | ≤ 2.5 MB (≈1 MB compressed in APK) | ≤ 1.2 MB |
| iOS linked-size delta (App Thinning, arm64) | ≤ 2.5 MB | ≤ 1.2 MB |
| WASM, gzipped | ≤ 800 KB | ≤ 350 KB |
| Swift / Kotlin renderer modules | ≤ 300 KB each | same |

- **Gate.** `cargo bloat` / `twiggy` reports on every PR. A PR fails if it adds more than 50 KB to `lite` (est. threshold) [CLB]. iOS is measured with an App Thinning report, not `.a` size, because archives include unused objects [CLB §1.3].
- **Features.**
  - One cargo feature per diagram family (`flowchart`, `sequence`, `class`, `state`, `er`, `gantt`, `pie`, `mindmap`, …) and per layout engine (`layout-dagre`, `layout-elk`).
  - `text-embedded` (Parley/skrifa) is opt-in for headless export [RTV §1.5].
  - Two prebuilt flavours, **`lite`** and **`full`**, plus a documented from-source build for custom sets [CLB §7]. `lite` matches mermaid's Tier-1 families [MI "Implications" §2].
- **Levers**, from bitdrift's measurements [CLB §1.3]:
  - `opt-level="z"` plus `codegen-units=1`: −26%;
  - debug info stripped, with symbols published separately: −25%;
  - fat LTO: the largest single effect.

  Also: no tokio, `serde_json` or `regex` in the core; `regex-lite` or hand-written lexers; no embedded fonts by default [CLB].
- **Cautionary data.** merman's arm64 `.so` is 15.6 MB uncompressed (7.6 MB deflated), with no math, because of scope: 37 families, ELK, three layout engines, SVG/export and ASCII [MDD TL;DR, "Effect"]. Rust does not make a binary small by itself. The budget does. matrix-sdk-ffi at 64.9 MB shows what pulling in async, network and DB stacks does [CLB §1.3].

## 8. Packaging (for the Rust core; current packages are in the native architecture doc §2)

- **One native binary per platform** (Mozilla's "megazord"): `libmerfolk.so`, `Merfolk.xcframework` and `merfolk_bg.wasm`, each built from `merfolk-ffi`/`merfolk-wasm` with the chosen features [CLB §7].
  - Separate Rust binaries per layer would each carry std and could not share types. That is the Rust version of the KMP umbrella problem.
  - A host that already ships another Rust library pays ~100–300 KB of duplicated std (est.), with no shared-state problem [CLB §7].
- **Layers are source-level packages** on top of the binary, which is how one-layer-at-a-time adoption works [CLB §7]:

  | Channel | Packages |
  |---|---|
  | **SwiftPM** | `binaryTarget(url:checksum:)` for the XCFramework. Source targets `MerfolkCore` (wrapper), `MerfolkSwiftUI`, `MerfolkUIKit`. |
  | **Maven Central** | `merfolk-core` AAR (`jniLibs` for 3 ABIs, Kotlin bindings, consumer R8 rules), `merfolk-compose`, `merfolk-view`, optional `merfolk-kmp` and `merfolk-compose-mp`. A symbols zip goes on each GitHub release. |
  | **npm** | `@merfolk/core` (wasm-bindgen with `.d.ts`; browser and Node), `@merfolk/canvas`, `@merfolk/svg`, `@merfolk/react`. |
  | **pub.dev** | `merfolk`: Dart FFI or flutter_rust_bridge over the same C ABI, using build hooks, which are stable since Flutter 3.38 / Dart 3.10 [CLB §1.1]. Includes a `CustomPainter` renderer. |
  | React Native (later) | `react-native-merfolk` via ubrn (early; "not yet production", uncertain if current) or a Turbo/Nitro module that reuses the native renderers [CLB §1.1, §7]. |

- **No CocoaPods.** Trunk becomes read-only on 2026-12-02 [CLB §7].
- (uncertain) Whether the XCFramework should be static or dynamic/mergeable, to isolate Rust std symbols when hosts embed other Rust libraries, is undecided [CLB §7].

## 9. Relationship to merman

merman (Rust; MIT OR Apache-2.0; 647★; used by Zed) is the most complete headless Mermaid implementation: 37 families and ~1.35M lines [MDD TL;DR]. It is not a foundation for merfolk's goals:

- Its mobile bindings return SVG, JSON or bytes and draw nothing.
- It has no renderer-neutral display list on `main`.
- Its arm64 `.so` is 15.6 MB.
- Its bus factor is 1, and it churns heavily: 0.1 → 0.9.3 in 8 months with 8 upgrade guides [MDD TL;DR].

**Plan:**

- **Build independently** [MDD "Recommendation"].
- **Use it as a differential test oracle.** Its 4,056 `.mmd` fixtures, 3,737 pinned upstream SVGs and its layout JSON can drive CI comparisons of our parser and layout, offline [MDD §4].
  - **Licensing to check:** merman's own code is MIT OR Apache-2.0, which matches ours. The fixtures are mostly derived from Mermaid (MIT), but per-file provenance must be checked in `fixtures/README.md` before copying [MDD "Recommendation"].
  - `merman-elk-layered` is **EPL-2.0** and is in its default features, so we neither vendor nor link it [MDD §7].
  - Mermaid's own ~2,150 e2e fixtures are MIT and form the primary corpus [MI TL;DR].
- **Borrow its text-measurement protocol ideas** [MDD §2]: the 19-operation request/result shapes, the deterministic font-agnostic fallback, and ADR-0086's lesson against vendoring font tables. Carry them over the two-phase batch transport (§5.2) rather than its synchronous callback.
- **Evaluate depending on `dugong` / `dugong-graphlib`** once the layout research lands (**pending**). They are MIT/Apache, with no `unsafe` and no dependency on the rest of merman: `dugong` is ~18k src lines plus 9k test lines, and `dugong-graphlib` ~4k plus 3.6k, with deps limited to hashbrown, rustc-hash and serde. If we use them, pin exact versions and vet them [MDD "Recommendation"]. Note that Mermaid v12 made ELK the default layout for flowchart, state, class and ER, so a dagre port alone may not give v12 parity [MI TL;DR]. The layout research must resolve this.
- **Watch whether the DrawingList branch lands on `main`.** `refactor/renderer-neutral-drawing-list` is 402 commits ahead and 2,612 behind `main`, its last commit was 2026-09-09, and issue #114 is open [MDD §2]. If it lands with a stable schema, revisit contributing to merman or a shared scene schema. A conversation with the maintainer and the #114 requester costs little [MDD "Recommendation"].

## 10. Validation spikes before Accepting (superseded)

| Spike | What it measures | Pass (supports (c)) | Fail means |
|---|---|---|---|
| **S1: Rust hello-core** | Parse (flowchart subset), trivial layout and FlatBuffers scene behind UniFFI. Stripped arm64 `.so`, iOS App Thinning delta, WASM gzip, all with §7 release profile. | Baseline ≤ 50% of the `lite` budget: `.so` ≤ 600 KB, iOS ≤ 600 KB, WASM ≤ 175 KB (proposed threshold). This leaves headroom for four more families. | The fixed cost (std, UniFFI scaffolding, `panic=unwind`) eats the budget, and Rust's size advantage over K/N is unproven. |
| **S2: Layout-kernel benchmark** | One kernel (network-simplex ranking plus barycenter ordering) in Rust, Kotlin on ART (with Baseline Profile) and Kotlin/Native, on a mid-range Android phone and an iPhone [CLB §3]. Graphs of 200 and 1k+ nodes, median and p95, allocations and GC events. Takes 2–3 days [CLB §3]. | Rust is ≥ 1.5× faster than K/N at p95 on the 1k-node graph, *or* ART shows GC activity during a scroll-while-layout test (proposed threshold). | The native performance upside is not material. Performance stops being an argument for (c). |
| **S3: Android boundary prototype** | The §5.2 surface over UniFFI-JNA vs ~5 hand-written jni-rs entries. Per-render boundary overhead for a 200-label diagram, APK delta per ABI, zero-copy scene return, and a minified-release R8 run. | 200-label measurement round trip < 5 ms on mid-range Android [RTV "Implications" §9a]. Boundary overhead excluding measurement ≤ 1 ms (proposed threshold). Minified build passes. | If JNA fails but jni-rs passes, go straight to JNI (§5.6) instead of later. If both fail, the chunky design is wrong and must be revisited. |
| **S4 (optional): Two KMP XCFrameworks** | Two KMP XCFrameworks (static and dynamic variants) in one iOS app on Kotlin 2.4.20: link errors, runtime behaviour and size delta of each [CLB "Next steps" §5]. | (Supports (b)) both link and run cleanly, and each K/N core delta is ≤ 2.5 MB, the same as Rust's `full` budget (proposed threshold). | The coexistence objection to (b) is confirmed in practice. |
| **S5 (optional): Swift hello-core on Android** | The same hello-core as S1, written Foundation-free (stdlib only), and separately as Embedded Swift if it targets android-arm64 (uncertain). Built with the Swift 6.3 Android SDK and called through jextract or hand-written JNI. Measures the stripped arm64 `.so` *including* the runtime and stdlib it needs, plus the APK delta. Also records whether traps can be caught or reported. | (Supports (e)) `.so` ≤ 2.5 MB, the `full` budget. A baseline ≤ 1.2 MB (`lite`) would make it comparable to S1 (proposed thresholds). | If even a Foundation-free core blows the budget, (e) stays parked until the Swift Android SDK shrinks [CLB §5]. |

**Results that would flip the decision to (b):**

1. **Rust loses its measurable edge on mobile.** S2 shows Kotlin (ART *and* K/N) within 1.5× of Rust at p95 with no GC-attributable jank, *and* S4 passes. Together these remove the performance and coexistence arguments, and the size gap shrinks to what S1 and S4 measure. Reach (web, Flutter, RN) would then be the only remaining argument for (c). If the owner judges reach to be secondary, (b) wins on Android risk and team fit.
2. **Or** the audience evidence in §3.2 arrives: ≥70% KMP/Compose hosts, with iOS reached through them and web, Flutter and RN out of scope [CLB].
3. **S1 or S3 failing on its own does not flip to (b).** It sends us back to the levers (scope, profile, binding backend) and to a direct size comparison with S4's K/N numbers.

**Results that would make (e) a serious contender:** S5 passes, *and* the Swift Android toolchain (SDK, swift-java, on-device debugging) holds up through the spike without blocking issues. If both happen, re-run the (c) vs (e) comparison on the remaining axes before Accepting (§3.3 "Verdict"). Those axes are reach bindings, WASM size, Rust crate reuse and trap handling, set against iOS ergonomics and the contributor pool.

## 11. Open questions (as of 2026-11-01)

1. **Audience mix.** ~~What share of target hosts are KMP/Compose, Swift-only, Flutter, RN or web?~~ **Answered 2026-11-01T18:05-08:00 by the owner (see §11a).**
2. **Scene encoding.** FlatBuffers vs a custom opcode stream, and whether UniFFI can return Rust-owned memory without a copy [IR §6, CLB §6].
3. **Layout engine and licensing.** A dagre port vs ELK-layered for v12 parity, and how to handle ELK's EPL-2.0 [MI TL;DR, PA "Open questions" §2]. This waits on the pending layout research.
4. **Timing of the JNI migration.** Wait for `uniffi-bindgen-kotlin-jni` to ship, or hand-write jni-rs after S3?
5. **Android minSdk and ABIs.** API 28+ simplifies hardware-accelerated dashes and shadows [RTV §2.2]. Is `armeabi-v7a` still worth shipping [CLB §2.3]?
6. **iOS framework linkage.** Static vs dynamic/mergeable (§8).
7. **Contributor model.** Core contributors need Rust. The view layers stay open to Swift-only and Kotlin-only contributors [CLB "Implications" §6].
8. **Swift on Android.** How mature is Embedded Swift for android-arm64? Can Swift traps be turned into catchable errors at a JNI boundary? What is the WASM size of a Foundation-free core? Each of these decides whether (e) is viable (§3.3, S5).
9. **Collaboration on a shared scene schema.** With merman's maintainer, the #114 requester [MDD], and possibly MermaidKit's `SceneWire` authors [PA §5].

## 11a. Owner input: target audience (2026-11-01T18:05-08:00)

**Owner's answer:** the primary audience is **native iOS and native Android apps**. KMP/CMP adoption is a market-direction signal: Claude Duet is a KMP/CMP app, though not the main consumer. Web, Flutter and RN are secondary.

**Effect on the recommendation:**

- **(c) still holds.** "Native iOS apps" means Swift-only hosts, which is exactly where (b)'s costs land (§3.2: the multi-framework runtime, a non-idiomatic Swift API, no Xcode debugging, the PowerSync precedent). The §3.2 flip condition ("≥70% KMP/Compose hosts") is not met.
- **(c)'s reach advantage now weighs less.** Web, Flutter and RN being secondary removes one of (c)'s arguments. The comparison with (b) narrows to iOS (size, Swift ergonomics, coexistence) against Android (no native code). **S4 is promoted from optional to recommended**, because it directly tests the iOS coexistence objection.
- **(e) gains slightly** for the same reason: its weak reach matters less. It is still gated on the Android size spike, S5.
- **KMP/CMP support is promoted.** `merfolk-kmp` and `merfolk-compose-mp` move from "optional" to a **planned second wave**, after the native SwiftUI/UIKit and Compose/View layers, and are designed for from the start. The scene contract and the Kotlin API must not assume Android-only Kotlin.
- **Delivery order:** (1) the Rust core plus the native iOS and Android views; (2) the KMP/CMP modules; (3) web/WASM; (4) Flutter and RN.

## 12. History

- 2026-11-01T17:57-08:00 — Proposed.
- 2026-11-01T18:05-08:00 — Owner set the primary audience to native iOS and Android, with KMP/CMP as a market signal (§11a). The recommendation is unchanged, S4 is promoted to recommended, and the KMP/CMP modules become a planned second wave.
- 2026-11-01T18:08-08:00 — Added option (f), a KMP-compatible Kotlin implementation plus a native Swift implementation (§3.5), at the owner's suggestion. Verified that PowerSync shares its core logic as a Rust SQLite extension under native SDKs. (f) is designated the primary fallback if spikes S1/S3 fail.
- 2026-11-16T01:05-08:00 — Superseded by [ADR 0009](../../decisions/0009-two-native-implementations.md) (two native implementations, Kotlin and Swift) and the [native architecture doc](../../design/2026-11-16-native-architecture.md). Added the note at the top and marked the recommendation and the Rust-only plans (§1, §4–§8, §10, §11) as historical; their text is unchanged. Option (f), the closest to what was chosen, is §3.5. History entries put in time order.
