import Testing

// Pins the invariant tests' generators (InvariantSources.swift): each family's sources, at its default
// count, add up to the UTF-16 length below and hash to the FNV-1a value beside it, the same as in the
// Kotlin twin (kotlin/merfolk-core/src/test/.../invariants/InvariantSourcesTest.kt), so both languages
// test the same sources. The hash catches a drift the length cannot (two words of one length swapped, a
// list reordered). A change to a generator changes its pin here and there alike. The phone-fit invariants'
// extra generators (InvariantSources.phoneFitFamilies) are pinned with them.
struct InvariantSourcesTests {
    @Test func theGeneratorsArePinned() {
        var actual: [String: String] = [:]
        for f in InvariantSources.families + InvariantSources.phoneFitFamilies { actual[f.name] = Self.pin(f.sources(f.count, offset: 0)) }
        #expect(actual == Self.pins, "actual pins: \(actual.sorted { $0.key < $1.key })")
    }

    @Test func aLongerRunStartsWithTheSameSources() {
        for f in InvariantSources.families + InvariantSources.phoneFitFamilies { #expect(Array(f.sources(f.count).prefix(5)) == f.sources(5), "\(f.name)") }
    }

    /// "<total UTF-16 length> <hash>": the hash FNV-1a (32 bits) over the sources' UTF-16 code units in
    /// order, each source followed by the unit 0xFFFF, in unpadded lower-case hex.
    static func pin(_ sources: [String]) -> String {
        var h: UInt32 = 0x811c9dc5
        var length = 0
        for s in sources {
            for c in s.utf16 {
                h = (h ^ UInt32(c)) &* 16777619
                length += 1
            }
            h = (h ^ 0xFFFF) &* 16777619
        }
        return "\(length) \(String(h, radix: 16))"
    }

    private static let pins: [String: String] = [
        "flowchart": "12828 6e53d4e0",
        "sequence": "13559 6a9a7e17",
        "state": "12207 5f19e082",
        "class": "13562 3561d97b",
        "er": "13649 27b0a544",
        "pie": "7854 1187cd12",
        "gantt": "17164 1f4df322",
        "mindmap": "9463 c0cac578",
        "timeline": "9587 c8a2dcb6",
        "gitGraph": "9051 4c352909",
        "journey": "10633 d34c583c",
        "quadrant": "10885 401095d0",
        "xychart": "7226 555a575f",
        "radar": "9466 71d00170",
        "sankey": "2313 b00f9c5b",
        "block": "7923 226cfe86",
        "packet": "5955 2ba13f2",
        "architecture": "9768 701e56e6",
        "kanban": "12233 62860d03",
        "requirement": "15850 c8bf413f",
        "c4": "14216 debaf720",
        "info": "1991 f5135054",
        "ishikawa": "12814 ae139614",
        "eventmodeling": "13745 75748dd8",
        "treemap": "11307 1ba960cb",
        "block grids": "13428 ed4f199c",
    ]
}
