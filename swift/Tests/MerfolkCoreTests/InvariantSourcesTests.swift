import Testing

// Pins the invariant tests' generators (InvariantSources.swift): each family's sources, at its default
// count, add up to the UTF-16 length below, the same as in the Kotlin twin
// (kotlin/merfolk-core/src/test/.../invariants/InvariantSourcesTest.kt), so both languages test the same
// sources. A change to a generator changes its total here and there alike.
struct InvariantSourcesTests {
    @Test func theGeneratorsArePinned() {
        var actual: [String: Int] = [:]
        for f in InvariantSources.families { actual[f.name] = f.sources(f.count).reduce(0) { $0 + $1.utf16.count } }
        #expect(actual == Self.totalLengths, "actual totals: \(actual.sorted { $0.key < $1.key })")
    }

    @Test func aLongerRunStartsWithTheSameSources() {
        for f in InvariantSources.families { #expect(Array(f.sources(f.count).prefix(5)) == f.sources(5), "\(f.name)") }
    }

    private static let totalLengths: [String: Int] = [
        "flowchart": 15859,
        "sequence": 13559,
        "state": 11549,
        "class": 13562,
        "er": 13649,
        "pie": 7854,
        "gantt": 17164,
        "mindmap": 9463,
        "timeline": 9587,
        "gitGraph": 9051,
        "journey": 10633,
        "quadrant": 10885,
        "xychart": 7226,
        "radar": 9466,
        "sankey": 2313,
        "block": 7923,
        "packet": 5955,
        "architecture": 9768,
        "kanban": 12233,
        "requirement": 15850,
        "c4": 14216,
    ]
}
