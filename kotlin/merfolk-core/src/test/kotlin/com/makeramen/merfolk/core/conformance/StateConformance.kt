package com.makeramen.merfolk.core.conformance

// The state family's conformance hooks (see FamilyConformance.kt). A stub until the family lands.
// Port changes line by line to swift/Tests/MerfolkCoreTests/StateConformance.swift.
//
// Extension point: the state family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/state.mjs) records states, composite states, transitions, notes, forks, joins, choices, concurrency dividers, classDefs and the direction.

internal object StateConformance : StubConformance("state")
