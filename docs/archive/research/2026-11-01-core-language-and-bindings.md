# Core language, toolchain and platform bindings for merfolk

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

Date: 2026-11-01T17:50-08:00
Author: research subagent
Status: research notes for the coordinator to review. "(uncertain)" marks claims that rest on weak, secondary or anecdotal sources, and "(est.)" marks my own estimates.

## TL;DR

- **Recommendation: (c) a Rust core with thin native view layers** (SwiftUI/CoreGraphics on iOS, Compose/Canvas on Android, Canvas/SVG on web). It is the only option that covers merfolk's whole target list with one implementation: iOS, Android, web/WASM, Node, desktop, Flutter, React Native and Python. It also does not depend on the host app's language runtime, and it can reuse or contribute to the existing Rust Mermaid ecosystem ([merman](https://github.com/Latias94/merman), which Zed uses).
- **KMP is a strong engine for apps but a weak one for a third-party Swift-consumed library.**
  - Every Kotlin/Native framework in an iOS app carries its own runtime and stdlib. Types from one framework cannot be passed to another, and JetBrains' own docs advise against more than one Kotlin framework per app. The "thin framework" request (KMT-2364) is still open, and the 2026 roadmap has nothing on it.
  - PowerSync shipped a Swift SDK built on a KMP XCFramework with SKIE and KMMBridge. In May 2026 it rewrote that SDK in pure Swift, citing binary size, release coupling and the inability to debug the SDK in Xcode.
- **The API a Swift developer sees from KMP is still not idiomatic without help.** The Objective-C export erases generics and turns enums into classes. Swift export is Alpha in Kotlin 2.4 and Beta in the 2.5 betas, still without generics or an XCFramework distribution story. SKIE fills the gaps but historically lags new Kotlin releases.
- **Rust's real cost is on Android, and it is manageable if the boundary is designed for it.**
  - Keep the API chunky: one call takes source plus config and returns the scene as bytes.
  - Handle text measurement as a two-phase batch, not a callback, so the core never calls into the JVM. That removes thread attach and callback risks entirely.
  - UniFFI already wraps every call in `catch_unwind`, so a Rust panic arrives as a Kotlin exception.
  - UniFFI 0.32 still uses JNA. That costs about 0.18 MB per ABI plus R8 keep rules, and it has a known R8-stripping failure mode. Mozilla is building an experimental JNI backend (`uniffi-bindgen-kotlin-jni`), and the alternative is ~5 hand-written `jni-rs` 0.22 entry points.
- **The upside of a native core on Android is real but should not be overstated.**
  - The scene can be handed over as a direct ByteBuffer with no copy and read with FlatBuffers. Layout runs off-heap, so there is no ART GC churn when a LazyColumn holds many diagrams.
  - iOS and Android run identical machine code. That matters most on iOS, where Kotlin/Native (no JIT, its own GC) is the weakest KMP target.
  - For typical diagrams of a few hundred nodes, layout takes milliseconds on any of these stacks. The difference shows up on large graphs and in tail latency (est.).
- **Binary-size budget (est.):**

  | Scope | Android `.so`, stripped arm64 | iOS linked-size delta | Web WASM (gzip) |
  |---|---|---|---|
  | Core, all diagram types | ≤ 2.5 MB (≈ 1 MB compressed) | ≤ 2.5 MB | ≤ 800 KB |
  | Core, flowchart only | ≤ 1 MB | ≤ 1 MB | ≤ 300 KB |

  Cargo features per diagram family (merman already has `diagram-*` features) let apps pay only for what they use.
- **Ship one native binary per platform** (the Mozilla "megazord" pattern) with feature flags. Build the layers as separate *source-level* packages (Swift targets, Kotlin modules, npm packages) on top of it, not as separate native binaries. Drop CocoaPods: trunk becomes read-only on 2026-12-02. Use SwiftPM `binaryTarget`, Maven Central AARs, npm (wasm-bindgen) and pub.dev (Dart build hooks, stable since Flutter 3.38).
- **Fully native (separate Swift and Kotlin implementations sharing a spec and conformance tests, the way Lottie does it)** gives the smallest and most idiomatic artifacts. It doubles the hardest work (the parser plus a dagre/ELK-class layout), it does not reach web, Flutter or RN, and output parity is the hard problem. LottieFiles itself moved its newer dotLottie runtimes onto a shared Rust core ([dotlottie-rs](https://github.com/LottieFiles/dotlottie-rs)).
- **Where KMP would win:** if merfolk's main audience were KMP or Compose apps, and iOS and web were secondary, option (b) "KMP core plus native views" would be reasonable. Even then, a Rust core can be offered to KMP consumers as a klib through cinterop and a thin Kotlin module, so (c) keeps that door open while (b) closes the non-Kotlin doors.

---

## 0. What merfolk needs from a core language

These are the evaluation criteria, derived from the project brief:

1. **Third-party library ergonomics.** merfolk must be dropped into apps that the project does not control: Swift-only, Kotlin-only, already-KMP, Flutter, RN and web apps. Incremental adoption per layer (parser → IR → layout → theme → scene → view).
2. **Performance and memory.** Parsing and layout have to be fast enough for scrolling lists of diagrams and for streaming LLM output, where a diagram is re-parsed on every token.
3. **Binary size**, which the user has called a key criterion.
4. **Reach.** iOS and Android first, then web (WASM), desktop, Node, Flutter, RN and possibly Python or CLI tooling.
5. **Safety on untrusted input.** Mermaid text often comes from users or LLMs, so the parser should be memory-safe and fuzzable.
6. **Operational risk**: crashes, symbolication, packaging, toolchain churn.
7. **Ecosystem reuse**: existing Mermaid parsers and layout engines.

---

## 1. Rust core

### 1.1 Toolchain status, Nov 2026

| Concern | Tool | Status (2026) |
|---|---|---|
| Swift + Kotlin (+ Python, Ruby) bindings | **UniFFI** (Mozilla) | 0.32.0 released 2026-06-30, 0.32.1 on 2026-09-08. Proc-macro first; `#[uniffi::export(foreign)]` traits; zero-copy `&[u8]` through a direct `ByteBuffer` (0.32). Pre-1.0, so breaking changes land roughly twice a year ([CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)). |
| Kotlin backend mechanism | UniFFI Kotlin | Still **JNA**, using "direct mapping" since 0.30. An experimental **JNI** backend, `uniffi-bindgen-kotlin-jni`, is being developed in-tree and is unreleased; PRs merged 2026-10-26 and 2026-10-28 ([DESIGN.md](https://github.com/mozilla/uniffi-rs/tree/main/uniffi-bindgen-kotlin-jni)). |
| iOS packaging | cargo + `xcodebuild -create-xcframework`; cargo-swift / `swift-package` crate | Common pattern: per-slice staticlibs → XCFramework → SwiftPM `binaryTarget` (zip + checksum) plus a Swift wrapper target ([Ferrostar](https://stadiamaps.com/news/ferrostar-building-a-cross-platform-navigation-sdk-in-rust-part-2/), [app-services SPM doc](https://searchfox.org/firefox-main/source/third_party/application-services/docs/design/swift-package-manager.md)). |
| Android packaging | cargo-ndk (Rust ≥ 1.86), or rust-android-gradle | Produces `jniLibs/<abi>/lib*.so` inside an AAR. Rust Android targets are Tier 2 ([rustc platform support](https://doc.rust-lang.org/nightly/rustc/platform-support/android.html), [cargo-ndk](https://github.com/bbqsrc/cargo-ndk)). |
| Web | wasm-bindgen (+ wasm-pack / wasm-opt) | The rustwasm org was archived in Sept 2025. wasm-bindgen moved to its own neutral org, and wasm-pack moved to a long-time maintainer. Both are healthy ([Rust blog](https://blog.rust-lang.org/inside-rust/2025/07/21/sunsetting-the-rustwasm-github-org)). |
| Node | napi-rs v3 (July 2025), or just the WASM build | v3 can also emit `wasm32-wasip1-threads` ([napi.rs v3](https://napi.rs/blog/announce-v3)). A wasm-bindgen package running in Node is probably enough for merfolk. |
| Flutter | flutter_rust_bridge 2.12 (2.13 beta), or Dart FFI through **build hooks** | Build hooks (formerly "native assets") became **stable in Flutter 3.38 / Dart 3.10** on 2025-11-12 ([Flutter blog](https://flutter.dev/blog/announcing-flutter-3-38-dart-3-10-building-the-future-of-apps)). `flutter_rust_bridge_hooks` integrates them ([pub.dev](https://pub.dev/documentation/flutter_rust_bridge_hooks/latest/)). |
| React Native | uniffi-bindgen-react-native (ubrn) | Generates JSI C++ plus TS, and a Turbo Module. Has a WASM target, and a rename to `uniffi-bindgen-javascript` is planned. The npm version is 0.31.x, and the docs still warn it is "early development … not yet production" (uncertain whether that warning is current) ([repo](https://github.com/jhugman/uniffi-bindgen-react-native)). |
| Alternatives to UniFFI | BoltFFI 0.26–0.27 (self-reported to be far faster, uncertain); Diplomat (ICU4X; its Kotlin backend uses JNA and is "experimental"); cbindgen + hand-written wrappers (dotlottie-rs does this) | [BoltFFI](https://docs.rs/crate/boltffi/latest/source/README.md), [Diplomat Kotlin](https://rust-diplomat.github.io/diplomat/backends/kotlin.html), [dotlottie-rs](https://github.com/LottieFiles/dotlottie-rs) |

### 1.2 Real-world precedents

- **Mozilla application-services and Glean.** Firefox Android and iOS use UniFFI and JNA. They ship one combined `.so` per ABI (the "megazord") to avoid duplicated std and dependencies and to allow cross-crate LTO ([megazord-gradle](https://github.com/mozilla/megazord-gradle/blob/master/README.md)). Their FAQ is candid that JNA "makes it really easy to do the wrong thing and have it work but corrupt memory" and that "the situation would be somewhat better if we used JNI directly" ([Android FAQ](https://mozilla.github.io/application-services/book/android-faqs.html)).
- **matrix-rust-sdk (Element X iOS and Android).** Uses UniFFI. It is a heavy SDK with tokio, TLS and sqlite: stripped `.so` sizes are 65 MB arm64, 43 MB v7a and 71 MB x86_64 ([Maven](https://repo1.maven.org/maven2/org/matrix/rustcomponents/sdk-android/)). That shows what *not* to pull into merfolk.
- **Bitwarden sdk-internal.** Uses UniFFI pinned at `=0.32.0`, with an LTO, `opt-level="z"`, `codegen-units=1` release profile. Strip is kept off for usable stack traces, at about a 30% size cost ([repo](https://github.com/bitwarden/sdk-internal)).
- **Signal libsignal.** Hand-written `bridge_fn` macros generate JNI, Swift (C ABI) and Node (Neon) bridges from one Rust function. Every JNI entry runs through `run_ffi_safe` with a jni-rs ErrorPolicy that turns panics into Java exceptions. They use jni 0.22.4 and `overflow-checks = true` in release ([macros](https://github.com/signalapp/libsignal/blob/main/rust/bridge/shared/macros/src/jni.rs)).
- **1Password.** The core is mostly Rust and shared by both mobile apps. The FFI passes "fully serialized blobs", with Typeshare generating Kotlin and Swift types ([blog](https://1password.com/blog/typeshare-for-rust)).
- **LottieFiles dotlottie-rs.** A Rust runtime wrapping the ThorVG renderer. It is consumed by dotlottie-android and dotlottie-ios through a cbindgen C API, by dotlottie-web through wasm-bindgen, and also by Flutter and RN ([repo](https://github.com/LottieFiles/dotlottie-rs)). This is the closest analogue to merfolk: a vector-graphics runtime on every platform.
- **merman.** A headless Mermaid implementation in Rust (Apache-2.0/MIT) with dagre and ELK layout ports, `diagram-*` cargo features, a Package.swift, and Android, Flutter and web packaging ([repo](https://github.com/Latias94/merman)). Its ELK component carries an EPL-2.0 notice, so check licensing before vendoring it. A separate worker is evaluating merman in depth.
- **Ditto, Proton and others** also ship Rust cores on mobile. Ditto's published SDK sizes are very large because it is a full database and sync stack ([Ditto sizes](https://docs.ditto.live/sdk/latest/compatibility/sdk-size)).

### 1.3 Binary size

Data points (stripped, release):

| Library | arm64 Android `.so` | Notes |
|---|---|---|
| Glean (`glean-native` 71.0.0) | 1.97 MB (v7a 1.45 MB, x86_64 2.19 MB) | telemetry SDK with storage ([Maven](https://maven.mozilla.org/maven2/org/mozilla/telemetry/glean-native/)) |
| bitdrift capture SDK | ~1 MB compressed | after size work ([blog](https://blog.bitdrift.io/post/optimizing-rust-mobile-sdk-binary-size)) |
| matrix-sdk-ffi | 64.9 MB | async, network, crypto, DB: the anti-pattern |
| UniFFI iOS staticlib (gist) | 31 MB → 7.1 MB `.a` with fat LTO | `.a` size is **not** the app-size delta: archives include unused objects and metadata. Measure with an App Thinning report ([gist](https://gist.github.com/boehs/0966e875592aacbb75b9859a8e5372f4)) |

bitdrift's measured levers ([blog](https://blog.bitdrift.io/post/optimizing-rust-mobile-sdk-binary-size)):
- `opt-level="s"/"z"` plus `codegen-units=1`: −26%
- stripping debug info, with symbols shipped separately: −25%
- fat LTO plus dead-code stripping and `--retain-symbols-file`: the biggest effect
- `panic=abort`: −19%
- `-Zbuild-std` with `panic_immediate_abort` and `optimize_for_size`: −15%, nightly only

For merfolk, the main size drivers would be regex engines (use `regex-lite`, or no regex at all), Unicode tables, any embedded font, text shaping, and the ELK port. Estimate: parser plus dagre-class layout plus scene for all diagram families is 1–2.5 MB per ABI stripped (est.).

**Note on `panic=abort`.** It saves size, but it turns every panic into a SIGABRT that UniFFI cannot convert into an exception (see §2). Recommendation: keep `panic=unwind` on mobile, and accept the cost of ~10–20% (est.).

**JNA cost when using UniFFI's current Kotlin backend.** JNA 5.19.1 `libjnidispatch.so` is 176 KB on arm64, 126 KB on v7a and 127 KB on x86_64. `classes.jar` is 223 KB before R8 ([Maven](https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.19.1/)). Android App Bundles deliver only one ABI to each device.

### 1.4 Build time, debugging, crash symbolication, developer experience

- **Build matrix.** Android has 3–4 ABIs. iOS has `aarch64-apple-ios`, `aarch64-apple-ios-sim`, and optionally `x86_64-apple-ios` for Intel simulators. Add macOS, wasm32 and host. A release LTO build per target takes minutes, so CI needs sccache or a cache and should build per target in parallel. iOS and Android developers who only consume merfolk never need a Rust toolchain if they use the prebuilt binaries.
- **Debugging.** Rust in a staticlib is debuggable from Xcode's LLDB and from Android Studio's LLDB when built with debuginfo. Pretty printers for Rust types are weaker than for Swift or Kotlin. Most core debugging should happen in plain `cargo test`, snapshot tests and a desktop harness, not on a device.
- **Symbolication.**
  - iOS: the Rust code is linked into the app binary, so the app's dSYM covers it.
  - Android: ship **unstripped** `.so` files into `jniLibs` and set `ndk.debugSymbolLevel`. AGP strips them and uploads symbols with the AAB. Crashlytics needs `unstrippedNativeLibsDir` and a GNU build ID; Sentry uses `sentry-cli debug-files upload` ([Android docs](https://developer.android.com/build/include-native-symbols), [Crashlytics NDK](https://firebase.google.com/docs/crashlytics/android/get-started-ndk)).
  - For a third-party library this is the host app's job, so merfolk must publish its symbol files with every release.
- **Pain points.** Feedback is slow when a fix spans the Rust and Swift/Kotlin layers. Developers live in two IDEs. UniFFI has breaking releases about twice a year. Contributors who know only Swift or Kotlin must learn Rust.

### 1.5 FFI call overhead and async

- A benchmark from uniffi-bindgen-java on an M4 Max under a desktop JVM, not Android ([bench](https://docs.rs/crate/uniffi-bindgen-java/0.4.1/source/benches/README.md)):

  | Binding | Call-only cost |
  |---|---|
  | UniFFI Kotlin over JNA | ≈2.9 µs |
  | UniFFI Kotlin over JNA, strings or records | ≈15 µs |
  | Java FFM | ≈4 ns |
  | UniFFI Swift | ≈165 ns |

  The jni-sys based backend reports a 2–4× improvement from its own optimisations, per its DESIGN.md. At a handful of calls per render, none of this matters. Calling once per node or once per text label would matter.
- UniFFI supports `async fn` mapping to Swift `async` and Kotlin `suspend`. merfolk does not need it: the core is pure CPU work, so expose **synchronous** functions and let the host call them on its own background executor (`Dispatchers.Default`, Swift `Task.detached`, a web worker). That keeps tokio and executors out of the binary.

---

## 2. Android native risk with Rust

This section answers the user's JNI-specific concerns.

### 2.1 Binding strategies and which JNI bug classes each removes

| Bug class | Hand-written JNI (C/C++) | **jni-rs 0.22** (hand-written Rust) | **UniFFI + JNA** (current) | **UniFFI JNI backend** (experimental) |
|---|---|---|---|---|
| Local-ref leaks / overflow | manual | Lifetimes plus `with_local_frame`; refs are not Clone/Copy since 0.21, so use-after-delete fails to compile | No JNI refs in user code; JNA marshals | Generated `PushLocalFrame` / `PopLocalFrame` around callbacks |
| Global-ref leaks | manual | `Global` is not Clone; leaks are still possible | Objects freed by `SystemCleaner` (API 34+) or JNA's Cleaner, or explicit `destroy()` | GC-driven freeing, with no `Disposable` |
| Pending exception, then another JNI call | manual | 0.22.2: `attach*` returns `Err(JavaException)`; `bind_java_type` generates exception checks | n/a: errors travel as a `RustCallStatus` struct | Rust calls JNI `Throw` directly |
| Thread attach/detach | manual | `attach_current_thread_for_scope` with a closure; `AttachGuard` is `unsafe` | JNA attaches threads for callbacks; `CallbackThreadInitializer` controls daemon status | Attaches and never detaches (inferred) |
| Panic across FFI (undefined behaviour) | n/a | `Outcome::Panic` plus `ErrorPolicy::on_panic` | Every call wrapped in `catch_unwind`, surfaced as Kotlin `InternalException` | `catch_unwind` in `calls.rs` |
| Signature or ABI mismatch | manual and fragile | `bind_java_type` codegen | Generated. JNA's own hazards remain: bool width, `Structure.FieldOrder` stripped by R8 | Generated |
| Extra `.so` / packaging | none | none | +`libjnidispatch.so` per ABI plus keep rules | none |

Sources: [jni-rs CHANGELOG](https://github.com/jni-rs/jni-rs/blob/master/CHANGELOG.md), [UniFFI rustcalls.rs](https://github.com/mozilla/uniffi-rs/blob/main/uniffi_core/src/ffi/rustcalls.rs), [Kotlin Helpers.kt](https://github.com/mozilla/uniffi-rs/blob/main/uniffi_bindgen/src/bindings/kotlin/templates/Helpers.kt), [ObjectCleanerHelperAndroid.kt](https://github.com/mozilla/uniffi-rs/blob/main/uniffi_bindgen/src/bindings/kotlin/templates/ObjectCleanerHelperAndroid.kt), [kotlin-jni DESIGN.md](https://github.com/mozilla/uniffi-rs/tree/main/uniffi-bindgen-kotlin-jni).

**JNA and R8.**
- The JNA AAR ships **no** consumer ProGuard rules, so merfolk's AAR must include them. Mozilla's rules keep `com.sun.jna.**` plus the `RuntimeVisibleAnnotations`, `InnerClasses`, `EnclosingMethod` and `Signature` attributes ([rules](https://searchfox.org/mozilla-mobile/source/application-services/proguard-rules-consumer-jna.pro)).
- In May 2026, WordPress-Android found that AGP 9's R8 stripped `@Structure.FieldOrder` and crashed minified release builds only ([PR](https://github.com/wordpress-mobile/WordPress-Android/pull/22916)).
- JNA loading also skips `JNI_OnLoad` ([uniffi #1778](https://github.com/mozilla/uniffi-rs/issues/1778)).

### 2.2 Boundary design that minimizes risk

1. **Make the API chunky.** Steady-state rendering needs two or three calls:
   - `layout(source, config, measured_text) -> SceneBytes | ParseError`
   - an optional `prepare(source, config) -> TextMeasureRequests`

   Mozilla's FAQ recommends this shape (blocking calls on a background thread, no callbacks), and so does 1Password's serialized-blob approach.
2. **No Rust→JVM callbacks.** Text measurement is the only place the core naturally wants to call back, so make it two-phase instead:
   - Phase 1: parse and build the model, then return every distinct (text, font, size, wrap width) measurement request in one batch.
   - The host measures all of them with `StaticLayout` / `TextMeasurer` or CoreText.
   - Phase 2: pass the metrics array in and get layout plus scene back.

   This removes thread attach, callback lifetime and JNA's thread per callback. The same design works on iOS and the web (Canvas `measureText`, or OffscreenCanvas in a worker). Offer an optional built-in measurer for headless or server use, based on bundled font metrics (e.g. `skrifa`).
3. **Opaque handles only where state is needed.** Examples: an incremental "document" for streaming LLM re-parses, or a cached layout for hit-testing. Use one handle type with an explicit `close()` / `use {}` and cleaner fallback. Everything else should be value data: a serialized scene, or small UniFFI records for config and errors.
4. **`catch_unwind` at every entry point.** UniFFI does it already; with hand-written jni-rs, copy Signal's `run_ffi_safe` pattern. Keep `panic=unwind` on Android. Add a panic hook that captures a backtrace into the error message, because a caught panic otherwise shows up as a Java exception with no Rust frames (inference).
5. **No `unsafe` in merfolk's own code outside the FFI crate**, plus `cargo fuzz` on the parser. The remaining native-crash surface is then bugs in `unsafe` dependencies and stack overflow from deep recursion. That second one is a real risk for a parser fed adversarial nested input: enforce a nesting limit and avoid recursion on attacker-controlled depth.

### 2.3 Operational issues

- **16 KB page size.**
  - Apps targeting API 35+ must support 16 KB pages on 64-bit devices. Google's page says app updates without support "can't be released" starting **2027-02-01**; earlier deadlines (2025-11-01, then about 2026-05-31) were extended ([Android docs](https://developer.android.com/guide/practices/page-sizes)).
  - NDK r28+ links 16 KB-aligned by default. rustc adds no page-size flags of its own and inherits from the NDK clang/lld that cargo-ndk configures. With older NDKs, add `-C link-arg=-Wl,-z,max-page-size=16384`.
  - Verify with `llvm-objdump -p lib.so | grep LOAD` (expect `2**14`) or `zipalign -c -P 16`. JNA 5.19.1's arm64 and x86_64 libraries are already 16 KB aligned.
- **ABIs.** Ship `arm64-v8a`, `armeabi-v7a` and `x86_64` (for emulators). Play still serves 32-bit devices; Wear OS has required 64-bit since 2026-09-15 ([Neowin](https://www.neowin.net/amp/google-mandates-64-bit-support-for-wear-os-apps-as-enforcement-date-looms/)). The size of the remaining v7a population is uncertain.
- **minSdk.** The NDK supports API 21+, and Rust supports "all API levels supported by the NDK" ([rustc docs](https://doc.rust-lang.org/nightly/rustc/platform-support/android.html)). That is not a constraint in 2026.
- **Symbolication.** See §1.4. merfolk must publish unstripped `.so` files or symbol zips, with GNU build IDs, for every release.
- **R8 keep rules.** Needed for JNA. With jni-rs or the JNI backend, keep only the `native` method holders.

### 2.4 Real-world evidence

- **Mozilla.** Years of production use in Firefox Android. Its pain points (JNA footguns, callback threads, bools) are documented in its FAQ, and it is now building a JNI backend itself. I found no published crash-rate numbers.
- **matrix-rust-sdk / Element X Android.** In production with minSdk 24. Its README recommends building against a local Rust SDK "especially when you encounter a crash", which shows that native crashes do happen and need the source to debug ([element-x-android](https://github.com/element-hq/element-x-android)). Its pain is mostly size and async complexity, not JNI.
- **Signal.** Hand-written but macro-generated JNI with systematic panic→exception conversion. It has shipped to hundreds of millions of devices; I have no public crash data.
- **Bitwarden.** UniFFI-based SDK on both platforms; no public crash post-mortems found.
- **Gap:** I found no public 2025–26 post-mortem of crash or ANR rates for Rust on Android.

### 2.5 Contrast with KMP on Android

KMP on Android is ordinary Kotlin/JVM bytecode on ART. There is no `.so`, no JNA, no 16 KB alignment work, no native symbol upload, and crashes are Java stack traces deobfuscated through the R8 mapping. **This is KMP's clearest advantage over Rust, and it should be weighted honestly.**

With the boundary design in §2.2, the residual Rust risk on Android is:
- (a) one extra native artifact per ABI, with release-process obligations
- (b) panics surfacing as `InternalException`, which is benign but needs good messages
- (c) rare genuine native crashes from `unsafe` dependencies or stack overflow, which need native symbolication

The JNI bug classes the user worries about (ref leaks, pending exceptions, attach/detach) are **almost entirely designed out** by generated bindings plus no callbacks.

---

## 3. The upside of a native core, especially on Android

1. **Zero-copy scene handoff.**
   - The core writes the display list (paths, text runs, styles, hit regions) into one contiguous buffer.
   - UniFFI 0.32 passes `&[u8]` as a direct `ByteBuffer`. The JNI backend passes Vec/HashMap data as NIO buffers allocated by Rust. With jni-rs, `NewDirectByteBuffer` wraps Rust memory directly.
   - Kotlin reads it with FlatBuffers' generated Java/Kotlin accessors or a hand-rolled cursor, so it allocates only for the objects it actually touches. Swift reads the same bytes through `UnsafeRawBufferPointer`, and the web reads a `Uint8Array` view of WASM memory.
   - FlatBuffers' design goal is exactly this: "no temporary objects, no extra allocation, no copying" ([white paper](https://fuchsia.googlesource.com/third_party/flatbuffers/+show/main/docs/source/WhitePaper.md)).
2. **Off-heap layout, with no ART GC churn.**
   - Sugiyama/dagre layout allocates heavily: rank assignment through network simplex, crossing minimization with repeated ordering passes, coordinate assignment.
   - In Rust this runs in arenas with index-based graphs (bumpalo / `Vec<Node>` with `u32` ids). Memory is freed in one shot and nothing reaches the ART heap.
   - That matters when a LazyColumn of chat messages lays out dozens of diagrams while the user is scrolling. ART's concurrent (generational) copying GC is good, but allocation pressure on the UI process still costs CPU and can contribute to jank (general knowledge; no merfolk-specific benchmark).
3. **Identical performance characteristics on iOS and Android** because the same compiled code runs on both. With KMP, Android gets ART's JIT/AOT plus Baseline Profiles, while iOS gets Kotlin/Native's LLVM AOT with its own GC. Kotlin 2.4 made concurrent mark-and-sweep the default ([whatsnew24](https://kotlinlang.org/docs/whatsnew24.html)). Historically K/N trails the JVM on allocation- and boxing-heavy code ([forum](https://discuss.kotlinlang.org/t/kotlin-native-performance/17823), old). So KMP's iOS performance is the less predictable side.
4. **SIMD and arena allocation.**
   - Graph layout is mostly pointer-chasing and sorting, so SIMD helps little there (est.).
   - It helps more in path flattening, bounding-box and hit-testing kernels, and in the WASM build (`simd128`). Stable Rust gets this through auto-vectorization or crates like `wide`; `std::simd` is still nightly.
   - Arena and SoA layouts give cache locality that a GC'd object graph cannot easily match.

**Weighing it.**
- There is no rigorous 2025–26 benchmark of Kotlin on ART against Rust or C++ for graph layout. A 2024 study found C++ beat Kotlin on Android in most tests, with exceptions ([JCSI 2024](https://ph.pollub.pl/index.php/jcsi/article/view/5299)). A Bilibili study found Kotlin "comparable to native Swift on iOS and to Java on Android", with C++ and Rust best on size and speed ([besthub summary](https://besthub.dev/articles/cross-platform-language-benchmark-and-interoperability-analysis-9fd480ca0b19), uncertain). The only K/N vs Rust suite found is stale (K/N 1.8, Jan 2025) ([benchmarks](https://programming-language-benchmarks.vercel.app/kotlin-vs-rust)).
- Expectation (est.): for typical diagrams (≤ 200 nodes), both stacks lay out in single-digit milliseconds on a modern phone. Rust's advantage shows on large graphs (1k+ nodes), in GC-free tail latency, and in streaming re-parse loops.
- **Action:** before committing, port one representative layout kernel (e.g. network-simplex ranking plus barycenter ordering) to both Kotlin (ART and K/N) and Rust, and benchmark it on a mid-range Android phone and an iPhone. This is a 2–3 day spike that removes most of the uncertainty.

---

## 4. Kotlin Multiplatform and Compose Multiplatform: a rigorous look

Versions as of Nov 2026:
- Kotlin 2.4.0 shipped 2026-07-14 per [whatsnew24](https://kotlinlang.org/docs/whatsnew24.html); other secondary sources say June. 2.4.20 shipped around Sept 2026, and 2.5.0-Beta2 on 2026-10-21.
- Compose Multiplatform 1.12.2 is stable (2026-10-15), and 1.13.0-beta01 came out 2026-10-23 ([releases](https://github.com/JetBrains/compose-multiplatform/releases)).
- CMP for iOS has been stable since 1.8.0 (May 2025). CMP for web has been Beta since 1.9.

### 4.1 The "one KMP framework per iOS app" problem

This is critical for a third-party library.

- **Official position**, from the [KMP project configuration docs](https://kotlinlang.org/docs/multiplatform/multiplatform-project-configuration.html):
  - "While it's possible to include several frameworks generated from different Kotlin Multiplatform shared modules in your iOS app, **we do not recommend this approach**."
  - Each framework bundles all its dependencies, including the whole Kotlin runtime. "Any state passed by different modules through the same dependency won't be connected. This can lead to unexpected behavior and bugs."
  - "Kotlin doesn't produce common framework dependencies."
  - The prescribed fix is a single **umbrella framework**, which only the app owner can build.
- **Mechanics.** K/N uses closed-world compilation, so each framework is its own Kotlin universe ([kotlin-native#2423](https://github.com/JetBrains/kotlin-native/issues/2423)).
  - `MerfolkKit.KotlinBase` and `HostShared.KotlinBase` are different classes. So are their copies of `kotlinx.coroutines` types.
  - Historic crashes ("runtime injected twice", ObjC class collisions) were fixed in the 1.3.70–1.4 era ([Touchlab 2020](https://touchlab.co/multiple-kotlin-frameworks-in-application/)).
  - Duplicate-symbol link errors with two *static* frameworks were reported around 1.5.x (uncertain whether they reproduce on 2.x: needs a local test).
- **2026 status.** A March 2026 forum request for "thin" (non-self-contained) Apple frameworks with a shared runtime has no JetBrains reply. It is tracked as KMT-2364 ([forum](https://discuss.kotlinlang.org/t/feature-request-discussion-thin-kotlin-native-apple-frameworks-shared-runtime-deps-non-self-contained-framework/31018)). The Aug 2026 roadmap has no item for it, and it *removed* "Next generation distribution format of multiplatform libraries" (KT-68323) ([roadmap](https://kotlinlang.org/docs/roadmap.html)).
- **Swift export does not solve it.** It maps each Kotlin module to its own Swift module, but it "works only in projects that use direct integration". There is no XCFramework/SPM distribution story for vendors ([Swift export docs](https://kotlinlang.org/docs/native-swift-export.html)).
- **What this means for merfolk as a KMP XCFramework:**
  - *Swift-only host app:* works. It pays the Kotlin runtime plus stdlib cost (see §4.3).
  - *Host app that already uses KMP:* works, but there are two Kotlin runtimes in the process and no type sharing, so the host cannot pass its own Kotlin objects to merfolk. There may be link issues with static frameworks (uncertain). Kotlin-version skew does not matter between separate frameworks, but each is a closed world. The *right* path for these hosts is to consume merfolk as a **klib from Maven** and fold it into their own umbrella, which KMP supports well.
  - *Host app with two KMP-based third-party SDKs plus merfolk:* three runtimes. Each one is functional, but this is exactly what JetBrains says not to do.
- **Market evidence.**
  - **PowerSync** shipped its Swift SDK as a wrapper over a Kotlin XCFramework (SKIE plus KMMBridge). On 2026-05-27 (v1.14.0) it rewrote the SDK in pure Swift, citing three problems ([announcement](https://releases.powersync.com/announcements/ann_iJp91ekol03JZ), [docs PR](https://github.com/powersync-ja/powersync-docs/pull/419)):
    - the whole Kotlin stdlib bundled into the app ("adding to binary size")
    - every Swift release had to wait for a Kotlin XCFramework to be published first
    - "developers couldn't debug or explore the SDK sources in Xcode"
  - Most other "KMP SDKs" (RevenueCat purchases-kmp, Sentry KMP, Superwall KMP) go the other way. They wrap *native* iOS SDKs *for KMP consumers*, rather than shipping K/N to Swift consumers ([RevenueCat](https://revenuecat.com/blog/engineering/how-we-built-the-revenuecat-sdk-for-kotlin-multiplatform), [Sentry](https://docs.sentry.io/platforms/kotlin/guides/kotlin-multiplatform/)).

### 4.2 What a pure Swift/SwiftUI developer sees

- **Objective-C header export (the default)** ([docs](https://kotlinlang.org/docs/native-objc-interop.html)):
  - Enums become classes, so a `switch` needs a `default`. Sealed classes are not exhaustive.
  - Generics work only on classes and are lost on interfaces and functions.
  - `suspend` becomes a completion handler. `KotlinInt` is boxed in collections and lambdas.
  - An exception not declared with `@Throws` terminates the app.
  - Names carry a framework prefix, and collisions are renamed "not stable yet".
  - It is usable, but it is visibly "a Kotlin library". `@ObjCName`, `@HiddenFromObjC` and `@ShouldRefineInSwift` help.
- **Swift export.** Alpha in 2.4.0; 2.4.20 added sealed→enum mapping (`.sealedType()`) and cross-language inheritance; Beta in 2.5.0-Beta2 with a new `export { swift { … } }` DSL ([whatsnew2420](https://kotlinlang.org/docs/whatsnew2420.html), [EAP notes](https://kotlinlang.org/docs/whatsnew-eap.html)).
  - Gives real Swift enums, async/await and AsyncSequence.
  - Generics are "generally not supported" and are erased to their bounds. Types inheriting List/Set/Map are ignored.
  - Direct integration only, as noted in §4.1.
- **SKIE** (Touchlab): exhaustive enums and sealed types, async, AsyncSequence, default-argument overloads ([features](https://skie.touchlab.co/features)).
  - It is a compiler plugin pinned to exact Kotlin versions. 2.4.20 support arrived in 0.10.15 from a community contributor, after users reported being blocked in mid-Sept 2026 ([release](https://github.com/touchlab/SKIE/releases/tag/0.10.15), [Slack](https://slack-chats.kotlinlang.org/t/34424949/any-word-on-when-skie-will-add-support-for-kotlin-2-4-20-off)).
  - There are reports of a "no swiftinterface" problem when combining SKIE with XCFrameworks ([Slack](https://slack-chats.kotlinlang.org/t/18807787/i-m-getting-no-swiftinterface-error-when-applying-skie-gt-ta), uncertain if fixed).
  - The KMP plugin exposes no `BUILD_LIBRARY_FOR_DISTRIBUTION` for Swift module stability ([Slack](https://slack-chats.kotlinlang.org/t/15995641/hey-guys-i-m-creating-an-xcframework-using-kotlin-multiplatf)).
- **Bottom line.** A merfolk built on KMP would almost certainly ship a **hand-written Swift wrapper module** over the K/N framework anyway, to give SwiftUI users an idiomatic API. That is the same amount of work as writing a Swift wrapper over a Rust C ABI or UniFFI output. UniFFI's generated Swift is already idiomatic: Swift enums with associated values, structs, `throws`, `async`.

### 4.3 iOS binary size: K/N core only vs with CMP

- **K/N core only.** The fixed runtime overhead is about 0.5 MB, and a stripped arm64 hello world is about 495 KB ([Slack](https://slack-chats.kotlinlang.org/t/523690/hi-all-wondering-if-anyone-has-experimented-around-what-the-?t=v2), older). Real frameworks land at a few MB: about 4 MB release minimal, 1.4 → 16 MB after adding Ktor plus SQLDelight, and Alipay 28 → 15 MB after tuning (uncertain, secondary) ([forum](https://discuss.kotlinlang.org/t/large-shared-framework-size-for-ios/21778)). The exported API surface is a major size lever. Estimate for merfolk's core (parser, layout, scene): **2–5 MB** linked on iOS (est.), versus about 1–2.5 MB for Rust.
- **With CMP (Skiko/Skia).** JetBrains claims about **+9 MB** versus an equivalent SwiftUI app as of 1.8 ([Neowin](https://www.neowin.net/news/jetbrains-brings-compose-for-ios-to-stable-with-compose-multiplatform-180-release/), secondary). Independent 2023 measurements were +23–25 MB on Compose 1.5 ([Medium](https://medium.com/@jacobras/android-ios-native-vs-flutter-vs-compose-multiplatform-7ef3d5ec2a56), old). For a *diagram widget library*, shipping a second rendering engine (Skia) into a SwiftUI app is hard to justify.
- **Android DEX.** Kotlin stdlib is almost always already present in host apps, and R8 shrinks the rest. merfolk's own code would plausibly be 0.3–1 MB of DEX after R8 (est.). This is the smallest Android footprint of any shared-core option.

### 4.4 CMP on iOS: text, Dynamic Type, accessibility

- **Text is laid out and drawn by Skia** (SkParagraph), not CoreText or TextKit. A Compose contributor confirms the output differs from native text in line height and default weight ([Slack](https://slack-chats.kotlinlang.org/t/22921291/hello-i-have-a-question-about-font-rendering-on-ios-it-is-ve)). Native text *input* (a UITextInput-backed view giving native caret, selection and menus) arrived experimentally in 1.11 (May 2026); making it the default is a roadmap item ([1.11 notes](https://kotlinlang.org/docs/multiplatform/whats-new-compose-111.html), [roadmap](https://kotlinlang.org/docs/roadmap.html)).
- **Dynamic Type.** Scaling was taken at launch only (1.5), and live updates needed workarounds. Full "Support iOS Dynamic Type font scaling based on accessibility settings" lands in **1.13.0-alpha**, so it is not yet in a stable release ([releases](https://github.com/JetBrains/compose-multiplatform/releases)).
- **VoiceOver.** Compose semantics map to native accessibility elements. It is still being filled in during 2026: LiveRegion arrived in 1.12, and CJK Bold Text plus an AccessibilityElement crash fix are in the 1.13 alphas. There is no built-in high-contrast palette ([a11y docs](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html)).
- **For merfolk.** Diagram labels drawn by Skia will not match surrounding SwiftUI text exactly, and Dynamic Type and accessibility lag native. A native SwiftUI/CoreGraphics renderer gets CoreText, Dynamic Type and accessibility for free. **This argues for native view layers regardless of the core language.**

### 4.5 Kotlin/Native performance, build and debugging

- **GC.** CMS became the default in 2.4.0 ([whatsnew24](https://kotlinlang.org/docs/whatsnew24.html)). There is no current, credible K/N-vs-Rust benchmark (see §3), so treat K/N as "probably 1.5–3× slower than Rust on allocation-heavy layout, and less predictable" (est., uncertain) until the spike in §3 measures it.
- **Build.** K/N release links are slow: anecdotes include about 348 s for `linkReleaseFrameworkIosArm64` and 16 of 18 minutes in a 200-module project ([Slack](https://slack-chats.kotlinlang.org/t/34441790/hello-these-are-profiles-from-gradle-profiler-of-my-debug-an)). 2.4 roughly halved link memory. This is comparable to or worse than Rust LTO builds.
- **Debugging from Xcode** needs Touchlab's xcode-kotlin plugin (2.2.1), which historically needs an update for each Xcode release ([releases](https://github.com/touchlab/xcode-kotlin/releases)). PowerSync cited the inability to debug in Xcode as a reason to leave KMP.

### 4.6 Reach beyond mobile

- **Kotlin/Wasm** (Beta, with a push to Stable on the roadmap) is a poor fit for an npm API ([interop](https://kotlinlang.org/docs/wasm-js-interop.html)):
  - only top-level functions can be exported
  - signatures allow only primitives, String, JsAny, `JsReference<T>` (an opaque handle) and JsArray, so no Kotlin classes or lists
  - `.d.ts` generation is experimental
  - it requires browsers with WasmGC
- **Kotlin/JS** has a richer `@JsExport` (classes, value classes, `.d.ts`) and is usable for npm. Collections cross as `KtList` wrappers ([JS interop](https://kotlinlang.org/docs/js-to-kotlin-interop.html)).
- **Node, Python and CLI.** K/N `sharedLib` produces a C header ("libnative_api.h") with a struct of function pointers, pinned refs and manual dispose. That is workable but clunky, and the docs do not say whether multiple K/N libraries can share a process ([docs](https://kotlinlang.org/docs/native-dynamic-libraries.html)). Rust gives a plain C ABI, PyO3/maturin and napi-rs for free.
- **React Native and Flutter.** Only community bridges exist: reakt-native-toolkit (RN 0.69/0.72 era) and Klutter (stale since about 2023) ([reakt](https://github.com/voize-gmbh/reakt-native-toolkit), [klutter](https://github.com/buijs-dev/klutter-dart)). For Rust there are ubrn (early), flutter_rust_bridge (mature, Flutter Favorite), and plain Dart FFI with build hooks.

### 4.7 Hybrid option (b): KMP core with native renderers, CMP optional

- **The pattern is mainstream for apps:** Google Docs iOS runs KMP shared logic under native UI ([Android Developers blog](https://android-developers.googleblog.com/2025/05/android-kotlin-multiplatform-google-io-kotlinconf-25.html)).
- **For merfolk** it would mean a KMP core (parser, IR, layout, scene) feeding a SwiftUI/CoreGraphics renderer on iOS, Compose Canvas on Android, and an optional CMP `@Composable` for KMP/CMP hosts.
- **What it fixes:** the text, Dynamic Type and accessibility problems of §4.4, and the Skia size cost.
- **What it does not fix:** the multi-framework problem, K/N size, Swift API ergonomics, or reach to web/Node/Flutter/RN.
- **Prior art:** two KMP Mermaid ports already exist, both rendering through Compose:
  - [swithun-liu/cmp-mermaid](https://github.com/swithun-liu/cmp-mermaid): MIT, early, Kotlin Dagre, claims all Mermaid families, iOS through a static XCFramework plus Compose
  - [huarangmeng/diagram](https://klibs.io/project/huarangmeng/diagram): Mermaid, PlantUML and DOT, Compose `DiagramView`

  Both are small and young.

---

## 5. Other core-language candidates

| Language | Pros | Cons | Verdict |
|---|---|---|---|
| **C++** (plain C ABI, or Djinni, maintained by Snap and updated Mar 2026 ([repo](https://github.com/Snapchat/djinni))) | Most battle-tested cross-platform graphics and layout precedent: Yoga, Skia, Rive, ThorVG. Smallest runtime. Every toolchain supports it. | Memory-unsafe parser on untrusted (LLM or user) input. CMake/NDK/Xcode build glue. Djinni generates Java/ObjC, with Kotlin/Swift only through forks. No package ecosystem to compare with crates.io (no Mermaid or ELK libraries to reuse). | Viable, but Rust gives the same deployment model with memory safety and better tooling |
| **Zig** 0.16 (Apr 2026) | Excellent cross-compilation, C ABI, small binaries | Pre-1.0 with breaking releases; `aarch64-ios` is Tier 3; no iOS libc headers bundled; no binding generators; tiny ecosystem ([0.16 notes](https://ziglang.org/download/0.16.0/release-notes.html)) | No, too early for a library others depend on |
| **Swift on Android** (Swift 6.3, Mar 2026: the first *official* Android SDK) | One language for the iOS-native team. swift-java `jextract` generates JNI bindings (0.4.2). Swift 6.3 also ships static Linux and WASM SDKs ([swift.org](https://swift.org/blog/swift-6.3-released/), [Skip](https://skip.dev/blog/swift-63-android-support/)). | Size: the runtime plus Foundation with ICU data is huge on Android. Measurements include a 124 MB "Fuse" hello-world APK, and about 18 MB of `.so` with the static runtime plus FoundationEssentials only ([forums](https://forums.swift.org/t/android-app-size-and-lib-foundationicu-so/78399)). Debugging "may work for small examples"; swift-java is pre-1.0 ([swift.org blog](https://swift.org/blog/exploring-the-swift-sdk-for-android/)). Also brings native-code risk on Android, but with a bigger runtime. | Not now. Revisit in 2027 if Foundation-free size gets small. |
| **Go** (gomobile) | Easy | GC'd runtime of several MB per binary; one gomobile framework per app (the same umbrella problem as KMP, as a golang-nuts thread on "multiple SDK conflicts" discusses); slow upstream activity; WASM output is large | No |

---

## 6. Moving a large diagram or scene across the boundary

| Approach | Copy and alloc cost | Ergonomics | Schema evolution | Fit for merfolk |
|---|---|---|---|---|
| **JSON** | Serialize plus parse plus an allocation for every node on the host side, the most expensive option | Universal, debuggable, easy on web | Loose | Good for **debug/export** (`toJson()`) and for the web IR API. Not for the hot path. |
| **UniFFI records / enums** | Serialized into a RustBuffer, then deserialized into host objects. Allocates a full object graph on the host; strings are copied | Best: idiomatic Swift structs and enums, Kotlin data and sealed classes | Breaks the ABI on change (bindings regenerate with every release) | Good for **config, errors and the small IR API** (e.g. a parsed AST for tools). Too heavy for the per-frame scene of large diagrams. |
| **FlatBuffers** | Zero-copy reads straight from the buffer, with vtable indirection on access. Swift, Kotlin/Java, TS and Dart are all supported | Generated accessors; slightly awkward (no native enums with payloads) | Strong (optional fields, deprecation) | **Recommended for the scene / display list** and the layout result |
| **Cap'n Proto** | Zero-copy, similar | Weaker Swift/Kotlin support than FlatBuffers | Strong | No; ecosystem gaps on mobile |
| **Hand-rolled binary display list** (opcode stream) | Zero-copy, the most compact and fastest | You write the reader for every platform (~300 lines each) | You version it yourself | Possible later optimisation. FlatBuffers is a good default; profile first. |
| **Opaque handle plus accessor methods** | No bulk copy, but an FFI call per field access: about 3–15 µs each over JNA, so 10k accesses cost ~30–150 ms | OO-feeling API | Good | **No** for rendering; acceptable for a long-lived `Document` handle (streaming, hit-test). |
| **Shared memory / pointer into WASM memory** | Zero-copy | Lifetimes are the host's problem (WASM memory can grow and detach views) | n/a | Through FlatBuffers-on-WASM-memory, with a copy-out for safety |

**Recommended layering.**
- Small, stable, idiomatic **records** for the public API (config, theme tokens, errors, diagnostics).
- One **FlatBuffers scene** per layout pass. Hand it over as a direct ByteBuffer on Android, `Data` / `UnsafeRawBufferPointer` on iOS, and a `Uint8Array` on web.
- A **JSON** debug/export mode.
- The two-phase text-measurement batch described in §2.2.

The scene schema then doubles as the **conformance contract** between core and renderers.

---

## 7. Packaging and distribution

| Channel | 2026 status | merfolk plan |
|---|---|---|
| **SwiftPM** | Default for iOS. `binaryTarget(url:checksum:)` for the XCFramework, plus a Swift source target wrapping it | `Merfolk` package (separate repo or root `Package.swift`) with products `MerfolkCore` (wrapper over the binary), `MerfolkSwiftUI`, `MerfolkUIKit`. Consider a *dynamic* or mergeable framework to isolate the Rust std symbols when hosts embed other Rust libraries (uncertain need). |
| **CocoaPods** | Trunk becomes **read-only on 2026-12-02**: existing pods keep working, but no new pods or versions can be published ([blog](https://blog.cocoapods.org)) | Don't publish. If demanded, document a podspec pointing at a git tag. |
| **Maven Central (AAR)** | Standard. App Bundles split by ABI, so each user downloads one `.so` | `dev.merfolk:merfolk-core` (AAR with `jniLibs` for 3 ABIs, Kotlin bindings, consumer R8 rules), `merfolk-compose`, `merfolk-view`. A separate `merfolk-core-symbols` zip goes on each GitHub release. |
| **KMP consumers** | klibs on Maven | `merfolk-kmp`: a thin Kotlin module. Android reuses the AAR; iOS uses cinterop to the Rust staticlib (Gobley-style, or hand-written). It lets KMP hosts fold merfolk into their umbrella. Optional `merfolk-compose-mp` (CMP renderer). |
| **npm** | wasm-bindgen output with `.d.ts` | `@merfolk/core` (WASM plus TS API, works in browser and Node), `@merfolk/canvas` / `@merfolk/svg` renderers (TS), `@merfolk/react` |
| **pub.dev** | Build hooks are stable (Flutter 3.38). Hooks can download prebuilt binaries | `merfolk` Dart package: FFI to the same C ABI, or frb; Flutter `CustomPainter` renderer reading the FlatBuffers scene |
| **React Native** | ubrn (early) or a hand-written Turbo/Nitro module | `react-native-merfolk` later. Note that the RN renderer could also be native views (reuse the Swift and Kotlin renderers) |
| **Python / CLI** | PyO3 + maturin; `cargo install` | `merfolk-cli` (SVG/PNG export) and `merfolk` on PyPI, cheap extras that help adoption and server-side rendering |

**Avoiding an explosion of native binaries.**
- **One native artifact per platform**, the "megazord": a single `merfolk-ffi` crate that re-exports parser, model, layout, theme and scene, built once into `libmerfolk.so`, `Merfolk.xcframework` and `merfolk_bg.wasm`.
- Two Rust staticlibs (e.g. `merfolk-parser` and `merfolk-layout`) shipped separately would each carry their own std and could not share types. **That is the Rust version of the KMP umbrella problem, so avoid it.**
- Incremental adoption happens in the **source-level packages above the binary**. Examples: `MerfolkCore` exposes `parse()` / `layout()` / `scene()` APIs separately, so a user can use only the parser or only the scene with their own renderer.
- Size control happens through **cargo features** per diagram family (`flowchart`, `sequence`, `class`, `state`, `er`, `gantt`, `pie`, `mindmap`, …) and per layout engine (`layout-dagre`, `layout-elk`). merman already does this.
- Publish two prebuilt flavours, **`full`** and **`lite`** (flowchart, sequence, class, state, ER). Document a from-source build for custom feature sets. More flavours multiply the CI and release matrix without much benefit.
- Hosts that already ship another Rust library pay a second copy of std, about 100–300 KB (est.). That is acceptable, and there is no shared-state problem.

---

## 8. Pure-native alternative: separate Swift and Kotlin implementations with a shared spec

The model is Lottie: lottie-ios in Swift, lottie-android in Java/Kotlin and lottie-web, sharing a JSON format and visual tests.

**When it wins:**
- When the domain is mostly *rendering* with thin logic. Lottie's format is already a scene graph.
- When idiomatic API and the smallest size matter above everything.
- When the team is native mobile devs who will not touch Rust.
- When only two platforms matter.

**Why it is weak for merfolk:**
- The hard parts of Mermaid are the parser (dozens of diagram grammars that track a fast-moving upstream) and the layout engines (dagre, ELK-class layered layout, mindmap, gantt). That is tens of thousands of lines, and they must produce the **same** geometry on both platforms.
- Two independent implementations drift. Lottie's history is full of per-platform feature-support matrices.
- It does not reach web (just use mermaid.js there?), Flutter, RN or Node without a third and fourth implementation.
- **LottieFiles itself built dotlottie-rs (a Rust core plus ThorVG) for its newer runtimes.**

**Where it is still right for merfolk:** the **view layers**. Renderers *should* be pure Swift and pure Kotlin (CoreGraphics/SwiftUI, Compose/Canvas). They are small, idiomatic and natively accessible, and a shared scene spec plus golden-image conformance tests keep them consistent. That is the Lottie model applied at the right layer.

---

## 9. Decision matrix

The four options:
- **(a)** KMP core with CMP UI everywhere
- **(b)** KMP core with native view layers (SwiftUI/CG on iOS, Compose on Android), CMP optional
- **(c)** Rust core with native view layers (Swift, Kotlin, TS/Canvas, Dart renderers)
- **(d)** fully native: separate Swift and Kotlin implementations plus a spec

Scores: ●●● = strong, ●● = OK, ● = weak.

| Criterion | (a) KMP + CMP | (b) KMP + native views | (c) Rust + native views | (d) Fully native |
|---|---|---|---|---|
| **Size added on Android** | DEX ~0.3–1 MB plus Compose (usually already present) (est.) | DEX ~0.3–1 MB after R8 (est.) ●●● | `.so` ≈1–2.5 MB per ABI stripped, ~0.5–1 MB compressed download. JNA adds 0.18 MB plus ~100 KB DEX (0 with a JNI backend). Kotlin wrapper DEX ~50–150 KB (est.) ●● | DEX ~0.3–1 MB (est.) ●●● |
| **Size added on iOS** | K/N runtime plus core ≈2–5 MB, **plus Skia/CMP ≈9 MB** (JetBrains) to 25 MB (2023 measure) ● | K/N runtime plus core ≈2–5 MB (est.); duplicated if the host has its own KMP ●● | Rust core ≈1–2.5 MB linked (est.), no runtime ●●● | Swift ≈0.5–1.5 MB; runtime in OS ●●● |
| **Size on web** | CMP/Wasm, multi-MB with Skia ● | Kotlin/JS or Wasm core ~0.5–1.5 MB (est.) ●● | WASM ≈300–800 KB gz (est.) ●●● | n/a (needs a 3rd implementation or mermaid.js) ● |
| **Idiomatic Swift API** | ● (Compose UIViewController) | ●● (needs a hand-written Swift wrapper; SKIE or Swift-export churn) | ●●● (UniFFI Swift is idiomatic, plus a thin hand-written SwiftUI layer) | ●●● |
| **Coexisting with other KMP/Rust libs in a host** | ● (second runtime, no type sharing, JetBrains advises against) | ● on iOS for Swift hosts; ●●● for KMP hosts via klib | ●●● (independent; ~100–300 KB duplicated std at most) | ●●● |
| **Native text, Dynamic Type, a11y on iOS** | ● (Skia text; Dynamic Type only in 1.13-alpha) | ●●● | ●●● | ●●● |
| **Native-crash / JNI risk on Android** | ●●● none (bytecode) | ●●● none | ●● (one `.so`; panics → exceptions; JNI bug classes designed out by generated bindings plus no callbacks; symbol upload required; residual crashes from unsafe deps or stack overflow) | ●●● none |
| **Native-core performance upside** (off-heap layout, zero-copy scene, same perf on both OSes) | ● (ART fine; K/N on iOS less predictable; Skia rendering adds its own cost) | ●● (ART good; K/N iOS uncertain) | ●●● (arenas, no GC, identical code on iOS and Android, SIMD-capable, zero-copy via FlatBuffers) | ●● (Swift ARC and Kotlin ART both fine; two separate optimisation efforts) |
| **Layout perf on large graphs (1k+ nodes)** | ●● (est.) | ●● (est.) | ●●● (est.) | ●● (est.) |
| **Reach: web, Node, Flutter, RN, Python, CLI** | ●● (web Beta; no Node/Flutter/RN/Python) | ● (Kotlin/JS npm OK; the rest community or stale) | ●●● (wasm-bindgen, napi-rs, frb + build hooks, ubrn (early), PyO3, CLI) | ● |
| **Reuse of the existing Rust Mermaid ecosystem** (merman: parser, dagre/ELK ports, `diagram-*` features, Zed uses it) | ● (rebuild everything; small KMP ports exist: cmp-mermaid, diagram) | ● (same) | ●●● (depend on, fork, or contribute to merman; check the ELK EPL-2.0 notice) | ● (rebuild twice) |
| **Parser memory safety on untrusted input** | ●●● | ●●● | ●●● (safe Rust plus cargo-fuzz) | ●●● |
| **Conformance across platforms** | ●●● (one renderer) | ●●● layout / ●● render | ●●● layout / ●● render | ● (two layouts drift) |
| **Contributor pool and team fit** | ●●● if Kotlin-centric | ●●● Kotlin plus some Swift | ●● (Rust plus Swift plus Kotlin) | ●● (two codebases) |
| **Debuggability for consumers** | ● (K/N in Xcode needs a plugin) | ●● | ●● (Rust in LLDB; source-level OK; most debugging in `cargo test`) | ●●● |
| **Toolchain stability risk** | ●● (CMP iOS stable; web Beta) | ●● (Swift export Beta; SKIE lag) | ●● (UniFFI 0.x breaking about 2×/yr; ubrn early) | ●●● |
| **Build and CI cost** | ●● (K/N links are slow) | ●● | ●● (6–8 cross targets with LTO) | ●●● per platform, but twice the code |

**Weighted toward merfolk's stated goals** (third-party, incrementally adoptable, mobile-first high performance, cross-platform reach, binary size): **(c) > (b) > (d) > (a)**.

- (a) fails on iOS size, native text and a11y, and multi-framework coexistence. It is excellent only for CMP apps, which (c) can still serve through an optional CMP renderer module.
- (b) is the best *Kotlin* option and the right choice if the audience is mostly KMP/Android. It still pays the K/N distribution tax on iOS and has little reach beyond mobile.
- (d) is the most idiomatic, but doubles the hard engineering and has no web or Flutter story.

## Suggested size budget (targets)

| Artifact | Full (all families, dagre; ELK optional) | Lite (flowchart, sequence, class, state, ER) |
|---|---|---|
| Android `libmerfolk.so` arm64, stripped | ≤ 2.5 MB (≈1 MB compressed in APK) | ≤ 1.2 MB |
| iOS linked-size delta (App Thinning, arm64) | ≤ 2.5 MB | ≤ 1.2 MB |
| WASM, gzipped | ≤ 800 KB | ≤ 350 KB |
| Swift / Kotlin renderer modules | ≤ 300 KB each | same |

**How to stay under budget:**
- cargo features per diagram family and layout engine, with a `full` and a `lite` prebuilt flavour
- `opt-level="z"`, fat LTO, `codegen-units=1`, `strip` on the shipped artifact with symbols published separately
- `panic=unwind` on mobile and `panic=abort` on WASM
- `regex-lite` or hand-written lexers; no tokio, serde_json or regex in the core; no embedded fonts by default
- a CI size gate using `cargo bloat` / `twiggy`, failing a PR that adds more than 50 KB to `lite` (est. thresholds)
- on Android, avoid JNA (use the UniFFI JNI backend once released, or ~5 hand-written jni-rs entry points)

---

## Implications for merfolk

**Recommendation: (c) a Rust core with native view layers, built around a chunky, callback-free FFI and a FlatBuffers scene contract. Offer a thin `merfolk-kmp` / `merfolk-compose` module for KMP/CMP hosts.**

Reasoning:

1. **merfolk is a library, not an app.** The deciding constraints are how it coexists in *someone else's* binary, and how idiomatic it feels to developers in Swift, Kotlin, TS and Dart. A Rust core with a C ABI is runtime-free and coexists cleanly. A KMP XCFramework does not: JetBrains advises against it, there is no thin-framework solution on the roadmap, and PowerSync backed out of exactly this model in May 2026.
2. **Binary size**, the user's key criterion, favours Rust on iOS and web, ties on Android once JNA is avoided, and rules out CMP-everywhere.
3. **Performance.** A native core gives GC-free, off-heap layout with identical characteristics on iOS and Android, plus zero-copy scene handoff, which suits LazyColumn and streaming workloads. ART-hosted Kotlin is respectable, but K/N on iOS is the unpredictable leg. Validate with the 2–3 day kernel benchmark in §3 before committing.
4. **Reach and reuse.** One core serves iOS, Android, web, Node, desktop, Flutter, RN, Python and CLI, and it can build on merman rather than re-implementing Mermaid's grammars and dagre/ELK.
5. **The user's JNI concerns are real but containable.**
   - Generated bindings with `catch_unwind` on every entry
   - no Rust→JVM callbacks (two-phase text measurement)
   - sync-only API called from host background threads
   - `panic=unwind` and fuzzing
   - NDK r28+ for 16 KB alignment
   - unstripped `.so` files and symbol zips in every release
   - one `.so` per platform

   What remains is a release-engineering obligation, not a class of JNI bugs. Accept that KMP is strictly better here and weigh it against points 1–4.
6. **Native view layers in any case.** CoreText, Dynamic Type, VoiceOver and SwiftUI composition on iOS, and Compose semantics on Android, come for free only with native renderers. The renderers are small, and keeping them in pure Swift and Kotlin also gives native-only contributors somewhere to work.

**When to choose (b) instead:** if, after talking to target users, it turns out that ≥70% are KMP/Compose apps, iOS is a secondary target reached through those KMP hosts, and web, Flutter and RN are out of scope. Even then, run the layout benchmark first.

### Suggested structure

```
merfolk/
├── core/                         # Rust workspace
│   ├── merfolk-syntax/           # lexer/parser per diagram family (or adapter over merman-core); no_std-friendly, fuzzed
│   ├── merfolk-model/            # typed IR (diagram AST → semantic model), serde optional
│   ├── merfolk-layout/           # dagre-class layered, tree, gantt, sequence… (features: layout-dagre, layout-elk)
│   ├── merfolk-theme/            # theme tokens, Mermaid themeVariables mapping, CSS-ish style resolution
│   ├── merfolk-scene/            # display list + FlatBuffers schema (scene.fbs) + text-measure request/response types
│   ├── merfolk-text/             # optional built-in measurer (skrifa) for headless/server use
│   ├── merfolk/                  # facade: features per diagram family (flowchart, sequence, class, state, er, gantt, pie, mindmap, …), `full`/`lite`
│   ├── merfolk-ffi/              # the ONLY cdylib/staticlib: UniFFI (or C ABI) surface; catch_unwind; sync API
│   ├── merfolk-wasm/             # wasm-bindgen surface (same facade), returns Uint8Array scene
│   ├── merfolk-cli/              # SVG/PNG export, conformance runner
│   └── merfolk-py/               # (later) PyO3
├── spec/
│   ├── scene.fbs                 # renderer contract (versioned)
│   └── conformance/              # .mmd inputs → expected scene JSON + golden PNGs per platform renderer
├── apple/                        # SwiftPM: MerfolkCore (binaryTarget wrapper), MerfolkSwiftUI, MerfolkUIKit
├── android/                      # Gradle: merfolk-core (AAR, jniLibs), merfolk-compose, merfolk-view
├── kmp/                          # merfolk-kmp (klib: Android→AAR, iOS→cinterop to staticlib), merfolk-compose-mp (optional CMP renderer)
├── web/                          # @merfolk/core (wasm), @merfolk/canvas, @merfolk/svg, @merfolk/react
├── flutter/                      # merfolk (pub.dev, build hooks fetching prebuilt libs) + CustomPainter renderer
└── react-native/                 # (later) react-native-merfolk
```

**Public API shape**, identical in spirit on every platform:

```
prepare(source, config) -> Prepared { diagnostics, textRequests[] }
layout(prepared, textMetrics[]) -> SceneBuffer (FlatBuffers bytes) | Error
parse(source) -> Ast/Model records              // for tools, linters, editors
Document handle (optional)                       // incremental re-parse for streaming, hit-testing
```

The facade can collapse this into a single `render(source, config, measurer)` call in each host language. The two-phase design stays internal, and the measurer runs in host code.

**Next steps for the coordinator:**
1. Run the layout-kernel benchmark spike (Rust vs Kotlin on ART vs K/N).
2. Have the merman evaluation decide between depending on, forking and contributing to it.
3. Prototype `merfolk-ffi` with UniFFI 0.32 and measure a `lite` build's `.so`, iOS delta and WASM sizes against the budget.
4. Track the `uniffi-bindgen-kotlin-jni` release to drop JNA.
5. Test two KMP XCFrameworks in one app on Kotlin 2.4.20, to settle the static duplicate-symbol question before ruling out (b) for good.

---

## Sources

**Rust and bindings**
- UniFFI changelog: https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md
- UniFFI Kotlin JNI backend design: https://github.com/mozilla/uniffi-rs/tree/main/uniffi-bindgen-kotlin-jni ; PR https://github.com/mozilla/uniffi-rs/pull/3045
- UniFFI rustcalls (catch_unwind): https://github.com/mozilla/uniffi-rs/blob/main/uniffi_core/src/ffi/rustcalls.rs
- UniFFI Kotlin Helpers.kt: https://github.com/mozilla/uniffi-rs/blob/main/uniffi_bindgen/src/bindings/kotlin/templates/Helpers.kt
- UniFFI Android cleaner: https://github.com/mozilla/uniffi-rs/blob/main/uniffi_bindgen/src/bindings/kotlin/templates/ObjectCleanerHelperAndroid.kt
- UniFFI foreign traits: https://mozilla.github.io/uniffi-rs/latest/foreign_traits.html
- UniFFI JNI_OnLoad issue: https://github.com/mozilla/uniffi-rs/issues/1778
- uniffi-bindgen-java benchmarks: https://docs.rs/crate/uniffi-bindgen-java/0.4.1/source/benches/README.md
- uniffi-bindgen-react-native: https://github.com/jhugman/uniffi-bindgen-react-native
- jni-rs changelog: https://github.com/jni-rs/jni-rs/blob/master/CHANGELOG.md
- BoltFFI: https://docs.rs/crate/boltffi/latest/source/README.md
- Diplomat Kotlin backend: https://rust-diplomat.github.io/diplomat/backends/kotlin.html
- Gobley: https://mvnrepository.com/artifact/dev.gobley.uniffi/dev.gobley.uniffi.gradle.plugin
- Mozilla application-services Android FAQ: https://mozilla.github.io/application-services/book/android-faqs.html
- Mozilla JNA consumer ProGuard rules: https://searchfox.org/mozilla-mobile/source/application-services/proguard-rules-consumer-jna.pro
- megazord-gradle: https://github.com/mozilla/megazord-gradle/blob/master/README.md
- app-services SwiftPM design: https://searchfox.org/firefox-main/source/third_party/application-services/docs/design/swift-package-manager.md
- app-services xcframework script: https://searchfox.org/mozilla-mobile/source/application-services/megazords/ios-rust/build-xcframework.sh
- Glean native AARs: https://maven.mozilla.org/maven2/org/mozilla/telemetry/glean-native/
- matrix-rust-sdk Android AARs: https://repo1.maven.org/maven2/org/matrix/rustcomponents/sdk-android/
- Element X Android: https://github.com/element-hq/element-x-android
- Bitwarden sdk-internal: https://github.com/bitwarden/sdk-internal
- libsignal JNI macros: https://github.com/signalapp/libsignal/blob/main/rust/bridge/shared/macros/src/jni.rs ; https://github.com/signalapp/libsignal/blob/main/rust/bridge/shared/types/src/jni/mod.rs
- 1Password Typeshare: https://1password.com/blog/typeshare-for-rust
- dotlottie-rs: https://github.com/LottieFiles/dotlottie-rs
- merman: https://github.com/Latias94/merman
- Ditto SDK size: https://docs.ditto.live/sdk/latest/compatibility/sdk-size
- bitdrift Rust size optimization: https://blog.bitdrift.io/post/optimizing-rust-mobile-sdk-binary-size
- UniFFI staticlib size gist: https://gist.github.com/boehs/0966e875592aacbb75b9859a8e5372f4
- Ferrostar packaging: https://stadiamaps.com/news/ferrostar-building-a-cross-platform-navigation-sdk-in-rust-part-2/
- Rust Android platform support: https://doc.rust-lang.org/nightly/rustc/platform-support/android.html
- cargo-ndk: https://github.com/bbqsrc/cargo-ndk
- rustwasm sunset / wasm-bindgen move: https://blog.rust-lang.org/inside-rust/2025/07/21/sunsetting-the-rustwasm-github-org
- napi-rs v3: https://napi.rs/blog/announce-v3 ; https://napi.rs/docs/concepts/webassembly.md
- flutter_rust_bridge: https://github.com/fzyzcjy/flutter_rust_bridge ; https://docs.rs/crate/flutter_rust_bridge/latest
- flutter_rust_bridge_hooks: https://pub.dev/documentation/flutter_rust_bridge_hooks/latest/
- JNA 5.19.1 artifacts: https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.19.1/
- JNA CallbackThreadInitializer: https://java-native-access.github.io/jna/5.13.0/javadoc/com/sun/jna/CallbackThreadInitializer.html
- WordPress-Android R8/JNA fix: https://github.com/wordpress-mobile/WordPress-Android/pull/22916
- Breez SDK Android troubleshooting: https://sdk-doc-greenlight.breez.technology/guide/android_troubleshooting.html
- PanamaPort (FFM on Android): https://github.com/vova7878/PanamaPort

**Android platform**
- 16 KB page sizes: https://developer.android.com/guide/practices/page-sizes
- Broadcom 16 KB deadline note: https://knowledge.broadcom.com/external/article/411558/guidance-on-google-plays-16-kb-page-size.html
- Rust 16 KB link-arg example: https://github.com/hawkkiller/pixer/pull/8 ; https://github.com/aws/aws-lc-rs/issues/969
- Native debug symbols: https://developer.android.com/build/include-native-symbols
- Crashlytics NDK: https://firebase.google.com/docs/crashlytics/android/get-started-ndk
- Sentry NDK: https://docs.sentry.io/platforms/android/configuration/using-ndk/ ; https://blog.sentry.io/debugging-a-segfault-in-rust
- NDK releases: https://github.com/android/ndk/releases
- Wear OS 64-bit: https://www.neowin.net/amp/google-mandates-64-bit-support-for-wear-os-apps-as-enforcement-date-looms/
- C++ vs Kotlin on Android (JCSI 2024): https://ph.pollub.pl/index.php/jcsi/article/view/5299
- Cross-platform language benchmark (Bilibili, secondary): https://besthub.dev/articles/cross-platform-language-benchmark-and-interoperability-analysis-9fd480ca0b19
- JNI marshalling: https://connorahaskins.substack.com/p/jni-marshalling-performance-single
- FlatBuffers white paper: https://fuchsia.googlesource.com/third_party/flatbuffers/+show/main/docs/source/WhitePaper.md

**Kotlin Multiplatform / Compose Multiplatform**
- KMP project configuration (umbrella framework): https://kotlinlang.org/docs/multiplatform/multiplatform-project-configuration.html
- What's new in Kotlin 2.4.0: https://kotlinlang.org/docs/whatsnew24.html
- What's new in 2.4.20: https://kotlinlang.org/docs/whatsnew2420.html
- Kotlin EAP (2.5.0-Beta2): https://kotlinlang.org/docs/whatsnew-eap.html
- Kotlin roadmap: https://kotlinlang.org/docs/roadmap.html
- Swift export: https://kotlinlang.org/docs/native-swift-export.html ; architecture https://github.com/JetBrains/kotlin/blob/master/docs/swift-export/architecture.md
- Objective-C interop: https://kotlinlang.org/docs/native-objc-interop.html
- K/N memory manager: https://kotlinlang.org/docs/native-memory-manager.html
- K/N dynamic libraries: https://kotlinlang.org/docs/native-dynamic-libraries.html
- Kotlin/Wasm JS interop: https://kotlinlang.org/docs/wasm-js-interop.html ; overview https://kotlinlang.org/docs/wasm-overview.html
- Kotlin/JS export: https://kotlinlang.org/docs/js-to-kotlin-interop.html
- Thin frameworks request (KMT-2364): https://discuss.kotlinlang.org/t/feature-request-discussion-thin-kotlin-native-apple-frameworks-shared-runtime-deps-non-self-contained-framework/31018
- kotlin-native#2423: https://github.com/JetBrains/kotlin-native/issues/2423
- Touchlab, multiple Kotlin frameworks: https://touchlab.co/multiple-kotlin-frameworks-in-application/
- PowerSync KMP → Swift rewrite: https://releases.powersync.com/announcements/ann_iJp91ekol03JZ ; https://github.com/powersync-ja/powersync-docs/pull/419 ; https://www.powersync.com/blog/using-kotlin-multiplatform-with-kmmbridge-and-skie-to-publish-a-native-swift-sdk
- RevenueCat KMP: https://revenuecat.com/blog/engineering/how-we-built-the-revenuecat-sdk-for-kotlin-multiplatform
- Sentry KMP: https://docs.sentry.io/platforms/kotlin/guides/kotlin-multiplatform/
- Superwall KMP: https://superwall.com/docs/kmp/quickstart/install
- SKIE: https://skie.touchlab.co/features ; https://github.com/touchlab/SKIE/releases/tag/0.10.15
- SKIE 2.4.20 delay thread: https://slack-chats.kotlinlang.org/t/34424949/any-word-on-when-skie-will-add-support-for-kotlin-2-4-20-off
- SKIE swiftinterface thread: https://slack-chats.kotlinlang.org/t/18807787/i-m-getting-no-swiftinterface-error-when-applying-skie-gt-ta
- Library evolution thread: https://slack-chats.kotlinlang.org/t/15995641/hey-guys-i-m-creating-an-xcframework-using-kotlin-multiplatf
- K/N size threads: https://slack-chats.kotlinlang.org/t/523690/hi-all-wondering-if-anyone-has-experimented-around-what-the-?t=v2 ; https://discuss.kotlinlang.org/t/large-shared-framework-size-for-ios/21778
- K/N link time thread: https://slack-chats.kotlinlang.org/t/34441790/hello-these-are-profiles-from-gradle-profiler-of-my-debug-an
- K/N performance forum: https://discuss.kotlinlang.org/t/kotlin-native-performance/17823
- Kotlin vs Rust benchmarks: https://programming-language-benchmarks.vercel.app/kotlin-vs-rust
- CMP releases: https://github.com/JetBrains/compose-multiplatform/releases
- CMP 1.8 stable / size claim: https://www.neowin.net/news/jetbrains-brings-compose-for-ios-to-stable-with-compose-multiplatform-180-release/
- CMP 1.9 web Beta: https://blog.jetbrains.com/kotlin/2025/09/compose-multiplatform-1-9-0-compose-for-web-beta/
- CMP 1.11 what's new: https://kotlinlang.org/docs/multiplatform/whats-new-compose-111.html
- CMP iOS accessibility: https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html
- CMP iOS font rendering thread: https://slack-chats.kotlinlang.org/t/22921291/hello-i-have-a-question-about-font-rendering-on-ios-it-is-ve
- Native vs Flutter vs CMP size (2023): https://medium.com/@jacobras/android-ios-native-vs-flutter-vs-compose-multiplatform-7ef3d5ec2a56
- Google KMP announcement (Docs iOS): https://android-developers.googleblog.com/2025/05/android-kotlin-multiplatform-google-io-kotlinconf-25.html
- xcode-kotlin: https://github.com/touchlab/xcode-kotlin/releases
- reakt-native-toolkit: https://github.com/voize-gmbh/reakt-native-toolkit
- Klutter: https://github.com/buijs-dev/klutter-dart
- cmp-mermaid: https://github.com/swithun-liu/cmp-mermaid
- huarangmeng/diagram: https://klibs.io/project/huarangmeng/diagram
- mermaid-rust-kmp: https://klibs.io/project/storytellerF/mermaid-rust-kmp
- multiplatform-markdown-renderer: https://github.com/mikepenz/multiplatform-markdown-renderer

**Other languages**
- Swift 6.3 released: https://swift.org/blog/swift-6.3-released/
- Exploring the Swift SDK for Android: https://swift.org/blog/exploring-the-swift-sdk-for-android/
- Skip on Swift 6.3 Android: https://skip.dev/blog/swift-63-android-support/
- Swift Android app size / FoundationICU: https://forums.swift.org/t/android-app-size-and-lib-foundationicu-so/78399
- swift-java GSoC / jextract JNI: https://swift.org/blog/gsoc-2025-showcase-swift-java/
- Djinni (Snap): https://github.com/Snapchat/djinni
- Zig 0.16 release notes: https://ziglang.org/download/0.16.0/release-notes.html
- gomobile: https://cdn.jsdelivr.net/gh/golang/mobile@master/README.md ; https://forum.golangbridge.org/t/is-gomobile-still-viable-for-developing-mobile-sdk/35110 ; https://groups.google.com/g/Golang-nuts/c/vG8QB6tIqw4

**Packaging**
- CocoaPods blog (trunk read-only 2026-12-02): https://blog.cocoapods.org
- Flutter 3.38 / Dart 3.10 (build hooks stable): https://flutter.dev/blog/announcing-flutter-3-38-dart-3-10-building-the-future-of-apps
