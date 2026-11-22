// The class diagram model: preview tier. A stub until the family lands (milestone 5).
// Port changes line by line to ClassModel.kt.
//
// Extension point: the class family grows this struct (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses `DiagramModel`'s members.

/// A class diagram: classes, members and methods, generics, annotations, relations and their cardinalities and labels, namespaces, notes, `classDef`, `cssClass`, `style`, `click`, `link`, `callback` and `direction`. No parser makes one yet: until the family lands, a source
/// Mermaid detects as one (`classDiagram` or `classDiagram-v2` (Mermaid draws both with the same renderer)) is an `MF1001` error, and the conformance fixtures of
/// `mermaid-class` are pending with the reason `unsupported-family`.
@_spi(Preview)
public struct ClassModel: Hashable, Sendable {
    package init() {}

    /// The direction the diagram is drawn in, or nil for none.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { true }
}
