# 0009 — Two native implementations: Kotlin for Android, Swift for iOS

- **Status**: Accepted
- **Date**: 2026-11-16T00:53-08:00
- **Supersedes**: [ADR 0003](0003-core-language-and-platform-strategy.md) (Rust core with native views)
- **Evidence**: [design review](../archive/design/2026-11-10-design-review.md), [iOS coexistence test](../archive/research/2026-11-15-ios-coexistence.md), [layout bake-off](../research/2026-11-15-layout-bake-off.md)

## Context

ADR 0003 proposed one Rust core shared by Swift and Kotlin views. The design review and the 2026-11-15 tests found Rust workable: a minimal core adds about 260 KB on iOS and 300 KB on Android, two Rust libraries can share an iOS app with a small packaging fix, and a Rust port of Pele's layout (pele-rs) exists and matches Pele exactly.

The owner weighed that against two things:

- **iOS engineers should be able to debug everything in Swift.** A prebuilt Rust library shows up as foreign frames in Xcode; variable inspection is weak and source stepping is unverified.
- **No native code inside Android apps.** A `.so` brings JNI, per-ABI builds, alignment rules and native crash symbols. The owner knows that bug class well and prefers to avoid it.

Kotlin Multiplatform was ruled out because iOS engineers would not want to debug it. A Swift core on Android was ruled out because it ships the Swift runtime (several MB at least), its crashes cannot be caught at the boundary, and its Android toolchain is young.

## Decision

- **Two independent implementations of the whole stack.** Parser, model, layout, theming and scene are written in **Kotlin** for Android and in **Swift** for iOS. There is no shared binary, no native code on Android and no foreign runtime on iOS.
- **Each ships as source:** a Gradle/Maven artifact for Android, and a SwiftPM package for iOS.
- **The Kotlin core has no Android dependencies**, so it can run on the plain JVM in tests and could later be compiled for Kotlin Multiplatform hosts without a rewrite. That is an option kept open, not a plan.
- **One shared, language-neutral conformance corpus is the contract between the two.** Every fixture (Mermaid source, expected diagnostics, expected model, expected layout under a deterministic test text measurer) runs in both CI pipelines. A change is not done until both pass.
- **Layout is a port of Pele's layout core** (MIT) into each language, with pele-rs and Pele itself as reference implementations for differential tests.

## Consequences

- The parsers and the layout engine are written twice, and every fix and new Mermaid feature lands twice. The corpus catches drift; it does not prevent it.
- The Rust-specific machinery in the design docs goes away: the C interface, JNI, UniFFI, FlatBuffers scene bytes, the resumable measurement state machine, megazord packaging and the size budgets for `.so` files. Text measurement becomes an ordinary in-process interface call.
- The hand-written-JNI item in [ADR 0008](0008-owner-scope-decisions-2026-11-15.md) no longer applies.
- Web, Flutter and React Native have no shared core to reuse. Web already has mermaid.js; Flutter and React Native can wrap the native libraries if ever needed.
- If double maintenance becomes the bottleneck, a shared core can still be introduced later behind the same public Swift and Kotlin APIs, because the core is not part of the public surface.

## Alternatives considered

- **Rust core with native views** (ADR 0003): one implementation and a ready layout port, at the cost of a native library on Android and opaque frames for iOS engineers.
- **Kotlin Multiplatform core:** no native code on Android, but iOS engineers would debug Kotlin/Native.
- **Swift core, called from Android through JNI:** pure Swift on iOS, but a multi-MB runtime and uncatchable crashes on Android.

## History

- 2026-11-16T00:53-08:00 — Accepted (owner: "let's do 2 native").
