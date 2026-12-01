import Testing
@_spi(Preview) @testable import MerfolkCore

// Timeline scenes under the test measurer. Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../families/timeline/TimelineSceneTest.kt.
struct TimelineSceneTests {
    private func texts(_ ops: [DrawOp]) -> [DrawOp.Text] {
        var out: [DrawOp.Text] = []
        var stack: [[DrawOp]] = [ops]
        while let top = stack.popLast() {
            for op in top {
                switch op {
                case .group(let g): stack.append(g.ops)
                case .text(let t): out.append(t)
                default: break
                }
            }
        }
        return out
    }

    @Test func aLabelBreaksAsTheColumnItWidenedToAfterMeasuring() throws {
        // The word widens the column past 216 after the labels were measured at 216; the second
        // label (277 wide on one line) is measured again at the final width, so it keeps to one line.
        let merfolk = Merfolk()
        let model = try #require(merfolk.parse("timeline\nPneumonoultramicroscopicsilicovolcanoconiosis\none two three four five six seven").model)
        let scene = try #require(merfolk.scene(model, TestTextMeasurer()).scene)
        let all = texts(scene.ops)
        let word = try #require(all.first { $0.text == "Pneumonoultramicroscopicsilicovolcanoconiosis" })
        let label = try #require(all.first { $0.text == "one two three four five six seven" })
        #expect(label.lines.count == 1)
        #expect(abs((label.lines.first?.width ?? 0.0) - 277.2) < 1e-9)
        #expect(label.box.height == word.box.height)
    }
}
