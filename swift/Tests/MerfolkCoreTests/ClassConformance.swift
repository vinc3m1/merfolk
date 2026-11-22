@_spi(Preview) @testable import MerfolkCore

// The class family's conformance hooks (see FamilyConformance.swift). A stub until the family lands.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/ClassConformance.kt.
//
// Extension point: the class family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/class.mjs) records classes, members, methods, relations and their cardinalities, namespaces, notes, generics, annotations and styles.

enum ClassConformance {
    static let hooks = StubConformance(type: "class")
}
