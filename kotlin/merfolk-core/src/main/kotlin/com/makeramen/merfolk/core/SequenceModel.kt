package com.makeramen.merfolk.core

// The sequence diagram model: preview tier. A stub until the family lands (milestone 4).
// Port changes line by line to SequenceModel.swift.
//
// Extension point: the sequence family grows this class (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses [DiagramModel]'s members.

/**
 * A sequence diagram: participants and actors, boxes, messages, notes, `loop`, `alt`/`else`, `opt`, `par`/`and`, `critical`/`option`, `break` and `rect` blocks, activations, `autonumber`, links and properties. No parser makes one yet: until the family lands, a source
 * Mermaid detects as one (`sequenceDiagram`) is an `MF1001` error, and the conformance fixtures of
 * `mermaid-sequence` are pending with the reason `unsupported-family`.
 */
@MerfolkPreview
public class SequenceModel internal constructor() : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = true

    override fun equals(other: Any?): Boolean = other is SequenceModel

    override fun hashCode(): Int = SequenceModel::class.java.name.hashCode()

    override fun toString(): String = "SequenceModel()"
}
