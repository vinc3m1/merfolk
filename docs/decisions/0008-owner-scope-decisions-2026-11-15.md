# 0008 — Owner scope decisions after the design review

- **Status**: Accepted
- **Date**: 2026-11-15T23:26-08:00
- **Source**: owner answers to the decision list that followed the [design review](../archive/design/2026-11-10-design-review.md).

## Context

The design review of 2026-11-10 found the design sound in shape but too wide to build from, and asked the owner for a set of scope decisions. The owner answered on 2026-11-15. The choice of core language (Rust core, or separate Kotlin and Swift implementations) is still open and is not decided here.

## Decision

1. **Android boundary, if the core is Rust: hand-written JNI.** About eight functions over a plain C interface, no UniFFI or JNA. Generated bindings give no speed benefit for a boundary of a few calls per render; JNA is slower per call and adds about 176 KB per ABI.
2. **Streaming: draw progressively.** While a chat reply is still arriving, the diagram re-renders at statement boundaries as text comes in. It does not wait for the closing fence.
3. **Theming v1 is minimal.** One look, light and dark, solid colours and Mermaid 12's hard offset shadow. Gradients, blur, inner shadows, extra looks and the effect-degradation machinery are follow-ups.
4. **First milestone is a walking skeleton.** One simple flowchart drawn end to end on a real iPhone and a real Android phone, through the real text-measurement path, before any wider feature work.
5. **Clean up the docs.** One pass removes the contradictions the review listed. It runs after the layout bake-off and the core-language choice, so the affected docs are rewritten once.
6. **Third-party code may be downloaded and run for investigation** (layout bake-off, iOS linking tests), in isolated directories with pinned versions.

## Consequences

- The theming design doc's effects, ladders and extra looks move to a post-v1 appendix in the clean-up pass.
- The architecture doc's milestone table gets a new first milestone; the five pre-code spikes leave the critical path.
- The architecture doc's "keep the last good render until the fence closes" is replaced by progressive rendering, and a streaming session API is needed in the host view design.
- The platform doc's UniFFI-then-JNI plan is replaced by hand-written JNI, should the Rust core be kept.

## History

- 2026-11-15T23:26-08:00 — Accepted (owner answers recorded).
- 2026-11-16T01:12-08:00 — Item 1 (hand-written JNI) no longer applies: ADR 0009 chose two native implementations with no Rust core.
- 2026-11-19T23:36-08:00 — Item 4 amended by the owner: the first milestone may finish on the iOS Simulator and the Android emulator; real devices are checked in milestone 3.
