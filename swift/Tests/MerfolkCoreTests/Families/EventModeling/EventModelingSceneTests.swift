import Testing
@_spi(Preview) @testable import MerfolkCore

// Event modeling layout and scenes under the test measurer. Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../families/eventmodeling/EventModelingSceneTest.kt.
struct EventModelingSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func model(_ source: String) throws -> EventModelingModel {
        guard let parsed = Merfolk().parse(source).model, let m = EventModelingFamily.model(parsed) else { throw Failure(description: "no model") }
        return m
    }

    @Test func lanesFollowTheTypeAndANamespaceOpensALane() throws {
        let s = EventModelingLayout.structure(
            try model("eventmodeling\ntf 01 ui A\ntf 02 cmd Cart.Add\ntf 03 evt Cart.Added\ntf 04 evt Other.Added\ntf 05 rmo R")
        )
        // No frame is a plain event, so there is no lane 200; lane 201 is the first past it.
        #expect(s.laneIndex == [0, 100, 101, 201, 202])
        #expect(s.laneLabel == ["UI/Automation", "Command/Read Model", "C/RM: Cart", "Stream: Cart", "Stream: Other"])
        #expect(s.laneOf == [0, 2, 3, 4, 1])
    }

    @Test func relationsComeFromSourcesElseTheLastBoxInAnotherLane() throws {
        let s = EventModelingLayout.structure(try model("eventmodeling\ntf 01 ui A\ntf 02 cmd B\ntf 03 evt C ->> 01 ->> 09\nrf 04 ui D\ntf 05 ui E"))
        // 02 from 01 (another lane); 03 from its source 01 only (09 has no box); 04 is a reset frame;
        // 05 is in the lane of 04, so from 03, the last box in another lane.
        #expect(s.source == [0, 0, 2])
        #expect(s.target == [1, 2, 4])
    }

    @Test func aBoxNeverStartsOverAnEarlierBoxOfItsOwnLane() throws {
        // Mermaid places the third box 70 left of the event's right edge: 490, inside the first box
        // (250 to 550). Merfolk starts it 10 past that box.
        let s = EventModelingLayout.structure(try model("eventmodeling\ntf 01 cmd A\ntf 02 evt B\ntf 03 cmd C"))
        let p = EventModelingLayout.authored(s, [300.0, 80.0, 80.0], [100.0, 100.0, 100.0])
        #expect(p.x == [250.0, 480.0, 560.0])
        #expect(p.laneWidth[0] == 560.0 + 80.0 + 10.0 + 15.0)
    }

    @Test func theSceneHasALaneABoxAndARelationPerElement() throws {
        let merfolk = Merfolk()
        let m = try model("eventmodeling\ntf 01 ui A\ntf 02 cmd B `json` {\"a\": 1}\ntf 03 evt C")
        let scene = try #require(merfolk.scene(.eventModeling(m), TestTextMeasurer()).scene)
        let ids = scene.elements.map(\.id)
        for id in ["swimlane:0", "swimlane:100", "swimlane:200", "frame:01", "frame:02", "frame:03", "relation:0", "relation:1"] {
            #expect(ids.contains(id), "\(id) in \(ids)")
        }
    }
}
