package com.makeramen.merfolk.core

// The entity relationship diagram model: preview tier. A stub until the family lands (milestone 5).
// Port changes line by line to ErModel.swift.
//
// Extension point: the er family grows this class (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses [DiagramModel]'s members.

/**
 * A entity relationship diagram: entities, aliases, attributes with keys and comments, relationships with cardinalities, identifying or not, and labels, `classDef`, `class`, `style` and `direction`. No parser makes one yet: until the family lands, a source
 * Mermaid detects as one (`erDiagram`) is an `MF1001` error, and the conformance fixtures of
 * `mermaid-er` are pending with the reason `unsupported-family`.
 */
@MerfolkPreview
public class ErModel internal constructor() : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = true

    override fun equals(other: Any?): Boolean = other is ErModel

    override fun hashCode(): Int = ErModel::class.java.name.hashCode()

    override fun toString(): String = "ErModel()"
}
