# 0002 — Dual license under MIT OR Apache-2.0

- **Status**: Accepted
- **Date**: 2026-11-01T17:38-08:00

## Context

merfolk targets both the Apple (iOS/Swift) and Google (Android/Kotlin) ecosystems. The Swift/JS world leans MIT; Google/Android/Kotlin leans Apache-2.0. Both are permissive and app-store compatible. Upstream projects we may port from (mermaid.js, dagre) are MIT. The shared core is likely to be Rust, where `MIT OR Apache-2.0` is the ecosystem convention.

## Decision

License all code as `MIT OR Apache-2.0` at the user's option. Copyright holder: "The merfolk contributors". Contributions are inbound=outbound under the same dual license (no CLA).

## Consequences

- Consumers can choose MIT (minimal notice) or Apache-2.0 (explicit patent grant).
- Ported MIT code (e.g. from mermaid.js/dagre) must keep its original copyright notice; this is compatible with both licenses.
- Apache-2.0 is incompatible with GPLv2-only projects; MIT option covers them.
- Package manifests should declare SPDX `MIT OR Apache-2.0`.

## Alternatives considered

- MIT only — simplest, but no explicit patent grant.
- Apache-2.0 only — patent grant, but slightly heavier notice obligations and GPLv2 incompatibility.

## History

- 2026-11-01T17:38-08:00 — Accepted.
