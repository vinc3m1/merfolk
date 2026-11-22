package com.makeramen.merfolk.core.conformance

// The class family's conformance hooks (see FamilyConformance.kt). A stub until the family lands.
// Port changes line by line to swift/Tests/MerfolkCoreTests/ClassConformance.swift.
//
// Extension point: the class family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/class.mjs) records classes, members, methods, relations and their cardinalities, namespaces, notes, generics, annotations and styles.

internal object ClassConformance : StubConformance("class")
