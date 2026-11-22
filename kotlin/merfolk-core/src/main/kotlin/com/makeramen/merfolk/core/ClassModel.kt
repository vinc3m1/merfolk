package com.makeramen.merfolk.core

// The class diagram model: preview tier. A stub until the family lands (milestone 5).
// Port changes line by line to ClassModel.swift.
//
// Extension point: the class family grows this class (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses [DiagramModel]'s members.

/**
 * A class diagram: classes, members and methods, generics, annotations, relations and their cardinalities and labels, namespaces, notes, `classDef`, `cssClass`, `style`, `click`, `link`, `callback` and `direction`. No parser makes one yet: until the family lands, a source
 * Mermaid detects as one (`classDiagram` or `classDiagram-v2` (Mermaid draws both with the same renderer)) is an `MF1001` error, and the conformance fixtures of
 * `mermaid-class` are pending with the reason `unsupported-family`.
 */
@MerfolkPreview
public class ClassModel internal constructor() : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = true

    override fun equals(other: Any?): Boolean = other is ClassModel

    override fun hashCode(): Int = ClassModel::class.java.name.hashCode()

    override fun toString(): String = "ClassModel()"
}
