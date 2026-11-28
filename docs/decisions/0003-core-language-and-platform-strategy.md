# 0003 — Core language and platform strategy: Rust core with native view layers

- **Status**: Superseded by [0009](0009-two-native-implementations.md) (two native implementations, Kotlin for Android and Swift for iOS)
- **Date**: 2026-11-01T17:57-08:00
- **Design doc**: [docs/archive/design/2026-11-01-platform-strategy.md](../archive/design/2026-11-01-platform-strategy.md)

## Context

merfolk is a library embedded in apps we do not control: Swift-only, Kotlin-only, KMP, Flutter, React Native and web. It must be adoptable one layer at a time, be mobile-first and small, and reach web, Flutter and RN eventually. The owner's initial lean was KMP/CMP. The owner also brings deep JNI experience, and with it a concern about native bugs on Android. Research is in `docs/research/2026-11-01-*.md`.

## Decision

> **Superseded on 2026-11-16 by [ADR 0009](0009-two-native-implementations.md).** The owner chose separate Kotlin and Swift implementations, so that Android apps carry no native code and iOS engineers can debug everything in Swift. This text is the record of what was proposed, not the plan.

- The core (parser, model, layout, theme, scene) is written in **Rust**. The **view layers are native**: Swift (CoreGraphics/SwiftUI), Kotlin (Canvas/Compose), TS (Canvas/SVG) and Dart.
- The core hands renderers a versioned **FlatBuffers scene**, zero-copy where the platform allows (a DirectByteBuffer on Android).
- **Android boundary:**
  - About 3–5 synchronous entry points with opaque handles and no JVM callbacks.
  - Text measurement is a resumable two-phase batch request/response.
  - Panics are caught and surface as exceptions (`panic=unwind`); no `unwrap` across the FFI boundary.
  - Start on UniFFI (JNA). Move to the UniFFI JNI backend, or about 5 hand-written jni-rs entry points, once the boundary is stable and profiled.
- **Release engineering:** 16 KB-aligned `.so` files, published native symbols, consumer R8 rules, and a fuzzed parser.
- **Packaging:**
  - One native binary per platform (megazord), with layers as source-level packages on top.
  - Channels: SwiftPM `binaryTarget`, Maven Central AAR, npm (wasm) and pub.dev. No CocoaPods.
  - Optional `merfolk-kmp` (klib via cinterop) and a CMP renderer for KMP/CMP hosts.
- **Size budget as a CI gate.** The `lite`/`full` flavours are built from cargo features per diagram family. `full` is ≤ 2.5 MB arm64 `.so` and ≤ 2.5 MB iOS delta; `lite` is ≤ 1.2 MB for each.
- **merman:** build independently. Use its fixtures and SVGs as a differential oracle (licence check pending), and evaluate its `dugong` crates after the layout research.

## Consequences

- One implementation serves every target, and iOS and Android get identical layout behaviour.
- Android carries one native `.so` per ABI. That brings release obligations (alignment, symbols, R8) and a small residual risk of native crashes, which KMP would not have.
- Core contributors need Rust. The view layers stay pure Swift and Kotlin.
- UniFFI is pre-1.0 and breaks about twice a year. JNA adds about 0.18 MB per ABI until we migrate off it.
- **Acceptance is gated on spikes S1–S3**: Rust size, a layout benchmark on device, and the Android boundary. S4 (KMP coexistence) was optional, then recommended (see History). S5 (a Foundation-free Swift core on Android) is optional. The design doc §10 lists the results that would flip the decision to (b) or reopen (e).

## Alternatives considered

- **(a) KMP core + CMP UI.** Rejected because CMP adds about 9–25 MB on iOS and Skia text lags native text, Dynamic Type and accessibility.
- **(b) KMP core + native views.** This is the strongest alternative: no native code on Android and the smallest DEX. Rejected for now because of the multi-framework problem on iOS for Swift hosts, the K/N size and performance uncertainty, and weak reach beyond mobile. It would be the right choice if hosts are mostly KMP/Compose and web, Flutter and RN are out of scope.
- **(d) Fully native Swift + Kotlin.** Rejected because it doubles the parser and layout work, and the two layouts drift apart. It has no web, Flutter or RN story.
- **(e) Swift core with JNI on Android** (MermaidKit's model). It is the best option on iOS. Its Android payload of about 18–64 MB (runtime plus Foundation/ICU) is far over budget, and its Android toolchain is new. It becomes a serious contender if S5 passes.

- **(f) KMP-compatible Kotlin implementation plus native Swift implementation** (owner suggestion, 2026-11-01T18:08-08:00). There is no native code on any platform, and it has the smallest footprint and the most idiomatic APIs. It duplicates the parser and layout, so the two can drift and every fix lands twice. PowerSync, often cited for this shape, actually shares a **Rust** core (`powersync-sqlite-core`) under its native SDKs. That makes it a (c)-style precedent. **(f) is the primary fallback if S1/S3 fail.** Design doc §3.5.

## History

- 2026-11-01T17:57-08:00 — Proposed.
- 2026-11-01T18:05-08:00 — Owner input: the primary audience is native iOS and Android apps. KMP/CMP is a market signal (e.g. Claude Duet), not the main consumer. The decision is unchanged. S4 is promoted to recommended. `merfolk-kmp` and the CMP renderer become a planned second wave, after the native views. Web, Flutter and RN are secondary. See design doc §11a.
- 2026-11-16T01:05-08:00 — Superseded by [ADR 0009](0009-two-native-implementations.md): two native implementations, Kotlin and Swift, with no Rust. The 2026-11-15 tests found a Rust core workable; the owner chose against it for Android native code and iOS debugging. The body is kept as the historical record; the S4 wording in Consequences now matches the 18:05 entry.
