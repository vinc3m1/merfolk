// The sequence diagram model: preview tier. A stub until the family lands (milestone 4).
// Port changes line by line to SequenceModel.kt.
//
// Extension point: the sequence family grows this struct (its fields, in Mermaid's order, as the
// family's `model.json` writes them). Shared code only uses `DiagramModel`'s members.

/// A sequence diagram: participants and actors, boxes, messages, notes, `loop`, `alt`/`else`, `opt`, `par`/`and`, `critical`/`option`, `break` and `rect` blocks, activations, `autonumber`, links and properties. No parser makes one yet: until the family lands, a source
/// Mermaid detects as one (`sequenceDiagram`) is an `MF1001` error, and the conformance fixtures of
/// `mermaid-sequence` are pending with the reason `unsupported-family`.
@_spi(Preview)
public struct SequenceModel: Hashable, Sendable {
    package init() {}

    /// The direction the diagram is drawn in, or nil for none.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { true }
}
