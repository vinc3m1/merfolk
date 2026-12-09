import Testing
@_spi(Preview) @testable import MerfolkCore

// The info scene: Mermaid's numbers, the adaptive half canvas and the size guess. Same cases, in the
// same order, as kotlin/merfolk-core/src/test/.../families/info/InfoSceneTest.kt.
struct InfoSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ viewport: Viewport, _ policy: LayoutPolicy) throws -> Scene {
        let merfolk = Merfolk()
        guard let model = merfolk.parse(source).model else { throw Failure(description: "no model") }
        guard let scene = merfolk.scene(model, TestTextMeasurer(), viewport: viewport, policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    /// The version's text op: the one op of the one group.
    private func versionText(_ s: Scene) throws -> DrawOp.Text {
        guard s.ops.count == 1, case .group(let g) = s.ops[0], g.ops.count == 1, case .text(let t) = g.ops[0] else {
            throw Failure(description: "not one text in one group: \(s.ops)")
        }
        return t
    }

    @Test func mermaidsPictureAsAuthored() throws {
        let s = try scene("info\n", .unbounded, .asAuthored)
        #expect(s.width == 400.0)
        #expect(s.height == 100.0)
        let text = try versionText(s)
        #expect(text.text == "v" + Merfolk.mermaidVersion)
        #expect(text.size == 32.0)
        #expect(text.color == .token("textColor"))
        // Centred on x 100, the baseline at 40.
        let line = try #require(text.lines.first)
        #expect(text.lines.count == 1)
        #expect(line.x + line.width / 2.0 == 100.0)
        #expect(line.baseline == 40.0)
        #expect(s.elements.map(\.id) == ["node:version"])
        #expect(s.elements.first?.accessibilityLabel == "Version " + Merfolk.mermaidVersion)
    }

    @Test func aPhoneShowsTheWholePictureUnlessTheTextWouldBeTooSmall() throws {
        // 32-point text on 400 points fitted to 160 is 12.8 points: readable, nothing changes.
        let phone = try scene("info\n", Viewport(WidthClass.of(160.0)), .adaptive)
        #expect(phone.width == 400.0)
        #expect(phone.report.adaptations == [])
        // At a minimum text size of 16 it would not be: the left half, which holds the text.
        let large = Viewport(WidthClass.of(160.0), minTextSize: 16.0)
        let fitted = try scene("info\n", large, .adaptive)
        #expect(fitted.width == 200.0)
        #expect(fitted.report.adaptations == [Adaptations.fitChart])
        let text = try versionText(fitted)
        let line = try #require(text.lines.first)
        #expect(line.x + line.width / 2.0 == 100.0)
        #expect(try scene("info\n", large, .asAuthored).width == 400.0)
        // The size guess is the canvas the scene draws.
        let model = Merfolk().parse("info\n").model
        #expect(EstimatedSize.of(model, viewport: large, policy: .adaptive) == EstimatedSize(width: 200.0, height: 100.0))
        #expect(EstimatedSize.of(model, viewport: .unbounded, policy: .adaptive) == EstimatedSize(width: 400.0, height: 100.0))
    }

    @Test func accessibilityTextsAreTheScenes() throws {
        let s = try scene("info\n  title Versions\n  accDescr: Which one\n", .unbounded, .adaptive)
        #expect(s.accessibilityTitle == "Versions")
        #expect(s.accessibilityDescription == "Which one")
        // The title is not drawn: the version is the only text.
        _ = try versionText(s)
    }

    @Test func aMeasurerThatFailsFallsBackToTheTestMeasurer() throws {
        struct Failing: TextMeasurer {
            var fingerprint: String { "failing" }

            func measure(_ batch: [TextRequest]) -> [TextMeasurement] { [] }
        }
        let model = try #require(Merfolk().parse("info\n").model)
        let s = try #require(Merfolk().scene(model, Failing(), viewport: .unbounded, policy: .adaptive).scene)
        #expect(s.report.measurerFallback)
        #expect(s.width == 400.0)
    }
}
