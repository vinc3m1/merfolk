# 0001 — Record architecture decisions

- **Status**: Accepted
- **Date**: 2026-11-01T17:40-08:00

## Context

merfolk is a multi-layer, multi-platform project whose design will evolve through research. We want a traceable record of why choices were made and when, and history that is easy to revert.

## Decision

- Keep ADRs in `docs/decisions/`, numbered, each stamped with date + time.
- Keep research notes in `docs/research/`, also dated.
- Commit small, atomic changes directly to `main` and push often.

## Consequences

- Every non-trivial design choice gets an ADR before or alongside the implementing code.
- Revisiting a decision means a new ADR that supersedes the old one.

## History

- 2026-11-01T17:40-08:00 — Accepted.
