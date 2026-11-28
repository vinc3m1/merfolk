import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/packet/PacketSceneTest.kt.
// The packet scene, where a fixture alone would not say what is wrong (or would be too large to
// keep).
struct PacketSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ width: Double, _ policy: LayoutPolicy, _ merfolk: Merfolk = Merfolk()) throws -> Scene {
        guard let model = merfolk.parse(source).model else { throw Failure(description: "no model") }
        guard let scene = merfolk.scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    @Test func narrowerRowsPastMermaidsRowCapKeepEveryField() throws {
        // 61,440 bits: 1,920 rows of 32 as authored, more than 10,000 rows of 4 on a narrow view.
        var source = "packet\n"
        for i in 0..<60 { source += "+1024: \"f\(i)\"\n" }
        for (width, policy) in [(200.0, LayoutPolicy.adaptive), (200.0, LayoutPolicy.asAuthored), (358.0, LayoutPolicy.adaptive)] {
            let s = try scene(source, width, policy)
            #expect(s.elements.map(\.id) == (0..<60).map { "field:\($0)" }, "\(width) \(policy)")
        }
        let adapted = try scene(source, 200.0, .adaptive)
        #expect(adapted.report.adaptations == [Adaptations.splitRows])
        let estimated = EstimatedSize.of(Merfolk().parse(source).model, viewport: Viewport(WidthClass.of(200.0)), policy: .adaptive)
        #expect(adapted.width == estimated.width)
        #expect(adapted.height == estimated.height)
    }

    @Test func narrowerRowsStopWhereMermaidsRowsStop() throws {
        // A field far past Mermaid's 10,000 rows (with room for that many pieces): Mermaid packs only
        // the 80,000 bits its rows of 8 reach, and the rows of 4 drawn on a narrow view reach the same
        // bits, 20,000 of them, not the field's end.
        let merfolk = Merfolk(limits: try Limits(maxNodes: 20_000))
        let source = "---\nconfig:\n  packet:\n    bitsPerRow: 8\n---\npacket\n0-4294967295: \"huge\"\n"
        guard case .packet(let model) = merfolk.parse(source).model else { throw Failure(description: "no packet model") }
        #expect(model.rows.count == 10_000)
        let authored = try scene(source, 200.0, .asAuthored, merfolk)
        let adapted = try scene(source, 200.0, .adaptive, merfolk)
        #expect(authored.elements.map(\.id) == ["field:0"])
        #expect(adapted.elements.map(\.id) == ["field:0"])
        #expect(adapted.report.adaptations == [Adaptations.splitRows])
        let total = model.rowHeight + model.paddingY + 10.0
        #expect(adapted.height == total * 20_001.0 - model.rowHeight)
        let estimated = EstimatedSize.of(.packet(model), viewport: Viewport(WidthClass.of(200.0)), policy: .adaptive)
        #expect(adapted.height == estimated.height)
    }
}
