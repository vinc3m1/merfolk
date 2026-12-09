# 0013 — Diagram types Mermaid still calls beta

- **Status**: Accepted
- **Date**: 2026-12-09T01:15-08:00
- **Source**: the owner's decision of 2026-12-09, on seeing how many of the diagram types merfolk lacks are still beta in Mermaid.
- **Depends on**: [ADR 0006](0006-mermaid-compatibility-target-and-conformance.md) (Mermaid 12.2.0 is the compatibility target)

## Context

Mermaid 12.2.0 registers 12 diagram types that merfolk has no family for. Eight of them Mermaid still calls beta: their keyword ends in `-beta`, and Mermaid 12.2.0 accepts no other keyword for them.

| Diagram type | Keyword in Mermaid 12.2.0 |
|---|---|
| Venn | `venn-beta` |
| Tree view | `treeView-beta` |
| Cynefin | `cynefin-beta` |
| Wardley map | `wardley-beta` |
| Swimlane | `swimlane-beta` |
| Railroad | `railroad-beta`, `railroad-ebnf-beta`, `railroad-abnf-beta`, `railroad-peg-beta` |
| Use case | `usecase-beta` |
| Agent flow | `agentflow-beta` |

The other four are stable: `info`, `treemap` (also `treemap-beta`), `ishikawa` (also `ishikawa-beta`) and `eventmodeling`.

A beta type's grammar may change between Mermaid releases. Mermaid's agent flow page says so outright ("the syntax may still change in a backwards-incompatible way before it is declared stable"), and Mermaid's documentation menu leaves agent flow out while it is beta. Beta types are also new and rarely written: the sources apps meet, from models and from documentation, mostly use the long-standing types. Building all twelve was estimated at roughly as much code again as merfolk's 21 families, in each of the two languages. The eight beta types are most of that, for diagrams few sources use and whose syntax may move under them.

### Which of merfolk's families Mermaid calls beta

The same test applies to merfolk's own families: a type is beta in Mermaid when Mermaid 12.2.0 takes it only under a `-beta` keyword. Checked against the Mermaid 12.2.0 source (each type's detector and, where there is one, its Langium grammar in `packages/parser`) and with the oracle (`tools/oracle/record.mjs`) on 2026-12-09:

- **Radar is beta.** The detector and the grammar take only `radar-beta`. A source starting `radar` gets "No diagram type detected".
- **Architecture is beta.** Its detector matches `architecture`, but the grammar takes only `architecture-beta`, so a source starting `architecture` fails with "Expecting token of type 'architecture-beta'". Its documentation page starts every example with `architecture-beta`. The menu's 🔥 next to it marks a new type, not a beta one: stable types such as packet and treemap carry it too.
- **Sankey, XY chart, block and packet are stable.** Mermaid 12.2.0 takes `sankey`, `xychart`, `block` and `packet`. The old `-beta` keywords still work as aliases, and merfolk reads both.
- **Every other family is stable**: its keyword has no `-beta` form.

Four stable types still carry an old "experimental" note on their Mermaid documentation page: C4 (also marked 🦺⚠️ in the menu), mindmap, timeline and sankey. These are not counted as beta. Their keywords have no `-beta` form, so Mermaid has not reserved the right to rename them the way it has for its beta types. The mindmap and timeline notes say the syntax is stable apart from icons. C4 is the closest call: its note says the syntax may still change. If the owner wants C4 listed as beta, it is a one-line change to the mapping in `tools/readme-families.py`.

## Decision

1. **merfolk builds and ships only diagram types that are stable in Mermaid**, at the Mermaid version merfolk targets (12.2.0 today).
2. **The eight beta types are not built** until Mermaid graduates them, that is, until a Mermaid release takes them under a keyword without `-beta`. This is checked again on every Mermaid upgrade.
3. **The four stable types are being added now**: `info`, treemap, Ishikawa and event modeling.
4. **Radar and architecture stay supported.** They were built before this decision, and dropping working families would break apps that draw them. They are listed separately in the README, as beta in Mermaid, and follow Mermaid's beta grammar: when Mermaid changes it, merfolk follows on the upgrade.

## Consequences

- **A beta type still fails with `MF1001`** ("unknown diagram type"), which names the type, as it does today. merfolk's detection knows every Mermaid type, beta ones included, so the message says, for example, "Venn diagrams" rather than that no type was found.
- **The README's diagram table is split in two**, "Stable in Mermaid" and "Beta in Mermaid". Which family goes where is one mapping in `tools/readme-families.py`, with the evidence for each family beside it. A new family has to be given an entry, or the CI check fails.
- **Every Mermaid upgrade checks which beta types graduated.** `tools/oracle/upgrade.mjs`'s worklist does not cover this: it compares the families merfolk has, not the types it lacks. The "Upgrading Mermaid" section of `tools/oracle/README.md` says how to check by hand. A graduated type becomes a candidate to build; a merfolk family that graduates (radar, architecture) moves to the stable table, and the new keyword is added to its family.
- **The README's "Not supported" sentence** names the beta types as not built by this decision, and links here.

## Alternatives considered

- **Build every type Mermaid registers.** Rejected for the reasons in the context: a lot of code for rarely written diagrams whose grammar may change.
- **Drop radar and architecture too, for consistency.** Rejected: they work, their corpora agree with Mermaid on every harvested source, and apps may already draw them.
- **Count every type Mermaid's documentation calls experimental as beta.** Rejected: the keyword is what Mermaid itself changes when a type graduates. Sankey, XY chart, block and packet each gained a keyword without `-beta` when they graduated, and sankey's page kept its experimental note afterwards, so the notes are not kept up to date.

## History

- 2026-12-09T01:15-08:00 — Accepted (owner decision recorded).
