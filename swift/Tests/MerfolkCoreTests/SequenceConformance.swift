@_spi(Preview) @testable import MerfolkCore

// The sequence family's conformance hooks (see FamilyConformance.swift). A stub until the family lands.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/SequenceConformance.kt.
//
// Extension point: the sequence family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/sequence.mjs) records actors (participants and their types, links and properties), boxes, messages with their line types, notes, `loop`/`alt`/`opt`/`par`/`critical`/`break`/`rect` blocks, activations and `autonumber`.

enum SequenceConformance {
    static let hooks = StubConformance(type: "sequence")
}
