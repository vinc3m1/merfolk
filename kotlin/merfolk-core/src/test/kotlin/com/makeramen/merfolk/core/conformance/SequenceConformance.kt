package com.makeramen.merfolk.core.conformance

// The sequence family's conformance hooks (see FamilyConformance.kt). A stub until the family lands.
// Port changes line by line to swift/Tests/MerfolkCoreTests/SequenceConformance.swift.
//
// Extension point: the sequence family writes its `model.json` model here and compares it with
// Mermaid's database, whose projection (tools/oracle/families/sequence.mjs) records actors (participants and their types, links and properties), boxes, messages with their line types, notes, `loop`/`alt`/`opt`/`par`/`critical`/`break`/`rect` blocks, activations and `autonumber`.

internal object SequenceConformance : StubConformance("sequence")
