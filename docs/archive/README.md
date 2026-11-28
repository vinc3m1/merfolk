# Archive

Documents from merfolk's first design, one Rust core shared by native Swift and Kotlin views, which was replaced on 2026-11-16 by two native implementations, Kotlin for Android and Swift for iOS ([decision 0009](../decisions/0009-two-native-implementations.md)). They are kept, unchanged apart from a note at the top and their links, for the reasoning behind decisions that still stand; none of them describes merfolk as it is.

- **Moved**: 2026-11-27T22:45-08:00, before the repository goes public.

| Document | Was | Replaced by |
|---|---|---|
| [Architecture](design/2026-11-01-architecture.md) | the first whole-system design | [Native architecture](../design/2026-11-16-native-architecture.md) |
| [Platform strategy](design/2026-11-01-platform-strategy.md) | the Rust core and its bindings | decision 0009 and the native architecture |
| [Design review, 2026-11-10](design/2026-11-10-design-review.md) | the review of the Rust-core design | the owner's scope decisions (decision 0008) and decision 0009 |
| [Core language and bindings](research/2026-11-01-core-language-and-bindings.md) | research behind the Rust core | decision 0009 |
| [IR and interchange formats](research/2026-11-01-ir-and-interchange-formats.md) | a schema with Rust types as its source | the conformance corpus's JSON formats ([conformance/README.md](../../conformance/README.md)) |
| [Two Rust libraries in one iOS app](research/2026-11-15-ios-coexistence.md) | coexistence and size of Rust libraries on iOS | no Rust, so no longer a question |

The decision records stay in [docs/decisions/](../decisions/), superseded ones marked as such, as decision 0001 asks. The current design documents are in [docs/design/](../design/), the research that still applies in [docs/research/](../research/).
