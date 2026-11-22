package com.makeramen.merfolk.core

// The state diagram model: preview tier. A stub until the family lands (milestone 5).
// Port changes line by line to StateModel.swift.
//
// Extension point: the state family grows this class (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses [DiagramModel]'s members.

/**
 * A state diagram: states and their descriptions, composite states, transitions, start and end states, forks, joins, choices, notes, concurrency (`--`), `classDef`, `class`, `style`, `click` and `direction`. No parser makes one yet: until the family lands, a source
 * Mermaid detects as one (`stateDiagram` or `stateDiagram-v2` (Mermaid draws both with the same renderer)) is an `MF1001` error, and the conformance fixtures of
 * `mermaid-state` are pending with the reason `unsupported-family`.
 */
@MerfolkPreview
public class StateModel internal constructor() : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = true

    override fun equals(other: Any?): Boolean = other is StateModel

    override fun hashCode(): Int = StateModel::class.java.name.hashCode()

    override fun toString(): String = "StateModel()"
}
