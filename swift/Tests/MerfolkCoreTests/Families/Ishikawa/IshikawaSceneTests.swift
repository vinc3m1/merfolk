import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/ishikawa/IshikawaSceneTest.kt.
// The Ishikawa diagram scene, where a fixture alone would not say what is wrong.
struct IshikawaSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ width: Double? = nil, _ policy: LayoutPolicy = .adaptive) throws -> Scene {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        let viewport = width.map { Viewport(WidthClass.of($0)) } ?? Viewport.unbounded
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: viewport, policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    private func group(_ s: Scene, _ id: String) throws -> DrawOp.Group {
        for op in s.ops {
            if case .group(let g) = op, g.elementId == id { return g }
        }
        throw Failure(description: "no group \(id)")
    }

    /// The first path of `id`'s group that is a line: its two ends.
    private func bone(_ s: Scene, _ id: String) throws -> [Double] {
        for op in try group(s, id).ops {
            guard case .path(let p) = op, p.commands.count == 2 else { continue }
            guard case .moveTo(let x0, let y0) = p.commands[0], case .lineTo(let x1, let y1) = p.commands[1] else { continue }
            return [x0, y0, x1, y1]
        }
        throw Failure(description: "no bone for \(id)")
    }

    private func text(_ s: Scene, _ id: String) throws -> DrawOp.Text {
        for op in try group(s, id).ops {
            if case .text(let t) = op { return t }
        }
        throw Failure(description: "no text for \(id)")
    }

    private func near(_ a: Double, _ b: Double) -> Bool { abs(a - b) < 1e-9 }

    private let photo = "ishikawa\n  Blurry Photo\n  Process\n    Out of focus\n    Shutter speed too slow\n  User\n    Shaky hands\n"
        + "  Equipment\n    Lens\n      Dirty lens\n      Damaged lens\n  Environment\n    Too dark\n"

    @Test func causesAlternateAboveAndBelowAt82Degrees() throws {
        let s = try scene(photo)
        let spineY = try bone(s, "cause:1")[1]
        for (id, above) in [("cause:1", true), ("cause:4", false), ("cause:6", true), ("cause:10", false)] {
            let b = try bone(s, id)
            #expect(near(b[1], spineY), "\(id) starts on the spine")
            #expect((b[3] < spineY) == above, "\(id)'s side")
            // Left and away from the spine: dx / dy is cos 82° / sin 82°.
            #expect(abs((b[0] - b[2]) / abs(b[3] - b[1]) - 0.1391731009600657 / 0.9902680687415703) < 1e-9, "\(id)'s angle")
        }
        // The second pair starts where the first pair's leftmost text starts.
        var left = Double.infinity
        for id in ["cause:1", "cause:2", "cause:3", "cause:4", "cause:5"] { left = min(left, try text(s, id).box.x) }
        #expect(near(try bone(s, "cause:6")[0], left))
    }

    @Test func subCausesAlternateBetweenLevelAndSlanted() throws {
        let s = try scene(photo)
        // Depth 2: level bones, the text ending where the bone ends.
        let lens = try bone(s, "cause:7")
        #expect(near(lens[1], lens[3]))
        let t = try text(s, "cause:7")
        #expect(near(t.box.x + t.box.width, lens[2]))
        // Lens has two children: 60 + 2 × 5 long; a leaf 30.
        #expect(near(lens[0] - lens[2], 70.0))
        let focus = try bone(s, "cause:2")
        #expect(near(focus[0] - focus[2], 30.0))
        // Depth 3: slanted from the parent's level bone, above the spine the text sits on the bone's end.
        let dirty = try bone(s, "cause:8")
        #expect(near(dirty[1], lens[1]))
        let dt = try text(s, "cause:8")
        #expect(near(dt.lines[0].baseline, dirty[3]))
    }

    @Test func theHeadWrapsAtElevenCharacters() throws {
        let s = try scene(photo)
        let head = try text(s, "effect")
        let units = Array(head.text.utf16)
        #expect(head.lines.map { MermaidLexing.jsTrim(utf16String(Array(units[$0.start..<$0.end]))) } == ["Blurry", "Photo"])
        #expect(head.weight == 600)
        #expect(try text(s, "cause:1").weight == 400)
    }

    @Test func anEffectAloneIsTheHead() throws {
        let s = try scene("ishikawa\n  Problem\n")
        #expect(s.elements.count == 1)
        #expect(s.elements[0].accessibilityLabel == "Effect: Problem, 0 causes")
        // No spine: the head's path and its text.
        #expect(try group(s, "effect").ops.count == 2)
    }

    @Test func aPhoneGetsTheOutline() throws {
        let wide = try scene(photo, 360.0, .asAuthored)
        let s = try scene(photo, 360.0)
        #expect(s.report.adaptations == [Adaptations.flipDirection])
        #expect(s.width < wide.width)
        #expect(s.width <= 360.0, "the outline fits a phone: \(s.width)")
        // Causes run down in source order, each below the one before it.
        var y = -1.0
        for id in ["cause:1", "cause:4", "cause:6", "cause:10"] {
            let b = try #require(s.elements.first { $0.id == id }).bounds
            #expect(b.y > y, "\(id) is below the cause before it")
            y = b.y
        }
        #expect(s.elements.first { $0.id == "cause:8" }?.accessibilityLabel == "Cause of Lens: Dirty lens")
    }

    @Test func theEstimateFollowsTheTurn() {
        let wide = Merfolk().estimatedSize(photo, width: .infinity)
        let phone = Merfolk().estimatedSize(photo, width: 320.0)
        #expect(phone.width < wide.width, "\(phone.width) < \(wide.width)")
    }
}
