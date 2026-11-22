package com.makeramen.merfolk.core.conformance

// The er family's conformance hooks (see FamilyConformance.kt). A stub until the family lands.
// Port changes line by line to swift/Tests/MerfolkCoreTests/ErConformance.swift.
//
// Extension point: the er family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/er.mjs) records entities, attributes, keys, comments, relationships, cardinalities, identifying or not, and aliases.

internal object ErConformance : StubConformance("er")
