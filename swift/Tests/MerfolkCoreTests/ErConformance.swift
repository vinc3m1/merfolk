@_spi(Preview) @testable import MerfolkCore

// The er family's conformance hooks (see FamilyConformance.swift). A stub until the family lands.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/ErConformance.kt.
//
// Extension point: the er family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/er.mjs) records entities, attributes, keys, comments, relationships, cardinalities, identifying or not, and aliases.

enum ErConformance {
    static let hooks = StubConformance(type: "er")
}
