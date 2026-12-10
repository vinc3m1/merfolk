# 0013 — Diagram types Mermaid still calls beta

- **Status**: Accepted
- **Date**: 2026-12-09T01:15-08:00
- **Revised**: 2026-12-09T01:41-08:00 (treemap's and Ishikawa's Mermaid pages carry the same "new diagram type" warning as the beta types, and why they still count as stable; which points the owner stated and which are inferred; point 4 waits for the owner)
- **Revised**: 2026-12-09T02:31-08:00 (Ishikawa is built: point 3 names it as added, with the caveat; `info`, treemap and event modeling are still being added)
- **Revised**: 2026-12-09T02:36-08:00 (Mermaid's own beta-policy test, which lists treemap and Ishikawa as graduated, added as evidence; treemaps are built)
- **Revised**: 2026-12-09T02:44-08:00 (`info` is built too, merged before Ishikawa: point 3 names both; treemap and event modeling are still being added)
- **Revised**: 2026-12-09T03:17-08:00 (event modeling is built: point 3 names it; treemap is the one stable type still being added)
- **Revised**: 2026-12-09T03:42-08:00 (treemaps are built, merged after event modeling: point 3 names all four stable types as built)
- **Revised**: 2026-12-09T23:11-08:00 (the owner confirmed point 4, radar and architecture stay, listed as beta; and that C4, treemap and Ishikawa stay in the stable table with Mermaid's warning quoted on their feature pages)
- **Source**: the owner's question of 2026-12-09, on seeing how many of the diagram types merfolk lacks are still beta in Mermaid: "how much of these are beta? perhaps we group those separately and don't ship them then? ... can we group the table on the readme by like core and beta?" Points 1, 2 and the split README follow from it. Points 3 and 4 are inferred, not said: see "What the owner said and what is inferred" under the decision.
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

Four stable types still carry an old "experimental" note on their Mermaid documentation page: C4 (also marked 🦺⚠️ in the menu), mindmap, timeline and sankey. These are not counted as beta. Their keywords have no `-beta` form, so Mermaid has not reserved the right to rename them the way it has for its beta types. The mindmap and timeline notes say the syntax is stable apart from icons. C4 is a close call: its note says the syntax may still change. If the owner wants C4 listed as beta, it is a one-line change to the mapping in `tools/readme-families.py`.

### Treemap and Ishikawa: stable by the keyword, but Mermaid's pages warn

Two of the four stable types merfolk lacks, treemap and Ishikawa, are closer calls than C4. Their Mermaid documentation pages carry a current warning, word for word the one on the Venn and swimlane pages, both beta types: "This is a new diagram type in Mermaid. Its syntax may evolve in future versions." (`packages/mermaid/src/docs/syntax/treemap.md` and `ishikawa.md` in Mermaid 12.2.0). Every example on both pages starts with the `-beta` keyword, `treemap-beta` and `ishikawa-beta`, and Mermaid's changelog announced Ishikawa as "Add Ishikawa diagram (ishikawa-beta)".

They still count as stable under this record's test, because Mermaid 12.2.0 takes the plain keyword: treemap's grammar takes `'treemap-beta' | 'treemap'`, and Ishikawa's detector and grammar take `ishikawa` as well as `ishikawa-beta`; the oracle accepts sources starting with either. Mermaid's own test of its beta policy agrees: `packages/mermaid/src/diagram-api/diagram-beta-policy.spec.ts` in 12.2.0 lists both in `GRADUATED_DIAGRAMS`, "diagrams that left beta but keep an optional `-beta` suffix for backwards compatibility", with sankey, packet, XY chart and block, and requires every other registered type to need `-beta`. That list also names architecture, whose detector takes the plain keyword but whose grammar does not (above), so the test checks detectors and is not the last word on a grammar; for treemap and Ishikawa the grammars agree with it. Unlike sankey, XY chart, block and packet, though, the plain keyword is not a sign that they graduated. Ishikawa took both keywords from its first commit (December 2025), and treemap's grammar took plain `treemap` first and gained `treemap-beta` later. So for these two the keyword rule and Mermaid's documentation disagree, and the documentation says the syntax may change. The practical difference from a beta type is that a source written with the plain keyword works in Mermaid today and Mermaid has not reserved that keyword for a later, different grammar; the risk that the grammar changes in a later Mermaid release is the same as for a beta type. If the owner would rather treat them as beta, they move to the list of types not built, and a family's place is one line in `tools/readme-families.py` once built. Event modeling's and `info`'s pages carry no such warning.

## Decision

1. **merfolk builds and ships only diagram types that are stable in Mermaid**, at the Mermaid version merfolk targets (12.2.0 today).
2. **The eight beta types are not built** until Mermaid graduates them, that is, until a Mermaid release takes them under a keyword without `-beta`. This is checked again on every Mermaid upgrade.
3. **The four stable types are built**, treemap and Ishikawa with the caveat above. Ishikawa is listed in the README's stable table, with Mermaid's warning in its notes ([its design](../design/2026-12-09-ishikawa.md)). `info` is built too ([its design](../design/2026-12-09-info.md)), and so are event modeling ([its design](../design/2026-12-09-event-modeling-diagrams.md)) and treemaps, listed in the README's stable table with Mermaid's warning in their notes ([their design](../design/2026-12-09-treemaps.md)).
4. **Radar and architecture stay supported** (the owner confirmed this on 2026-12-09). They were built before this decision, and dropping working families would break apps that draw them. They are listed separately in the README, as beta in Mermaid, and follow Mermaid's beta grammar: when Mermaid changes it, merfolk follows on the upgrade.

### What the owner said and what is inferred

- **Said**: group the beta types separately, in the README's table too ("group the table on the readme by like core and beta"), and, tentatively, do not ship them ("perhaps ... don't ship them then?"). Points 1 and 2 and the README's two tables carry this out.
- **Inferred, point 3**: building the four stable types now. The owner did not say this; it is what was planned before the question (all twelve were being built), less the beta ones.
- **Confirmed, point 4**: asked whether radar and architecture should stay (listed as beta) or be removed for a consistent rule, the owner chose to keep them, listed under "Beta in Mermaid".
- **Confirmed, the warned stable types**: asked whether C4, treemap and Ishikawa, whose Mermaid pages warn their syntax may change, should move to the beta table, the owner chose to keep them in the stable table with the warning noted. Each one's feature page quotes Mermaid's warning.

## Consequences

- **A beta type still fails with `MF1001`** ("unknown diagram type"), which names the type, as it does today. merfolk's detection knows every Mermaid type, beta ones included, so the message says, for example, "Venn diagrams" rather than that no type was found.
- **The README's diagram table is split in two**, "Stable in Mermaid" and "Beta in Mermaid". Which family goes where is one mapping in `tools/readme-families.py`, with the evidence for each family beside it. A new family has to be given an entry, or the CI check fails.
- **Every Mermaid upgrade checks which beta types graduated.** `tools/oracle/upgrade.mjs`'s worklist does not cover this: it compares the families merfolk has, not the types it lacks. The "Upgrading Mermaid" section of `tools/oracle/README.md` says how to check by hand. A graduated type becomes a candidate to build; a merfolk family that graduates (radar, architecture) moves to the stable table, and the new keyword is added to its family.
- **The README's "Not supported" sentence** names the beta types as not built by this decision, and links here.

## Alternatives considered

- **Build every type Mermaid registers.** Rejected for the reasons in the context: a lot of code for rarely written diagrams whose grammar may change.
- **Drop radar and architecture too, for consistency.** Rejected by the owner: they work, their corpora agree with Mermaid on every harvested source, and apps may already draw them.
- **Count every type Mermaid's documentation calls experimental as beta.** Rejected: the keyword is what Mermaid itself changes when a type graduates. Sankey, XY chart, block and packet each gained a keyword without `-beta` when they graduated, and sankey's page kept its experimental note afterwards, so the notes are not kept up to date.

## History

- 2026-12-09T01:15-08:00 — Accepted (owner decision recorded).
- 2026-12-09T01:41-08:00 — Revised: treemap's and Ishikawa's documentation warnings added, and why the keyword test still counts them stable; the owner's words quoted, with points 3 and 4 marked as inferred; point 4 (radar and architecture stay) proposed, waiting for the owner.
- 2026-12-09T02:31-08:00 — Revised: Ishikawa is built (point 3); the other three stable types are still being added.
- 2026-12-09T02:44-08:00 — Revised: `info` is built as well (point 3); treemap and event modeling are still being added.
- 2026-12-09T03:17-08:00 — Revised: event modeling is built (point 3); treemap is still being added.
- 2026-12-09T02:36-08:00 — Revised: Mermaid's beta-policy test cited for treemap and Ishikawa (and its architecture entry explained); treemaps built.
- 2026-12-09T03:42-08:00 — Revised: treemaps are built too (point 3); all four stable types are built.
- 2026-12-09T23:11-08:00 — Revised: the owner confirmed point 4 (radar and architecture stay, listed as beta) and kept C4, treemap and Ishikawa in the stable table with Mermaid's warning noted; status Accepted in full.
