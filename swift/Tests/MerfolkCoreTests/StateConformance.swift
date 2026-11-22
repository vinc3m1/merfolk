@_spi(Preview) @testable import MerfolkCore

// The state family's conformance hooks (see FamilyConformance.swift). A stub until the family lands.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/StateConformance.kt.
//
// Extension point: the state family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/state.mjs) records states, composite states, transitions, notes, forks, joins, choices, concurrency dividers, classDefs and the direction.

enum StateConformance {
    static let hooks = StubConformance(type: "state")
}
