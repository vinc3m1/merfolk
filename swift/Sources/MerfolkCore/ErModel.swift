// The entity relationship diagram model: preview tier. A stub until the family lands (milestone 5).
// Port changes line by line to ErModel.kt.
//
// Extension point: the er family grows this struct (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses `DiagramModel`'s members.

/// A entity relationship diagram: entities, aliases, attributes with keys and comments, relationships with cardinalities, identifying or not, and labels, `classDef`, `class`, `style` and `direction`. No parser makes one yet: until the family lands, a source
/// Mermaid detects as one (`erDiagram`) is an `MF1001` error, and the conformance fixtures of
/// `mermaid-er` are pending with the reason `unsupported-family`.
@_spi(Preview)
public struct ErModel: Hashable, Sendable {
    package init() {}

    /// The direction the diagram is drawn in, or nil for none.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { true }
}
