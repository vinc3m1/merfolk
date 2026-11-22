import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../C4SceneTest.kt.
// The C4 diagram scene, where a fixture alone would not say what is wrong.
struct C4SceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ width: Double?, _ policy: LayoutPolicy = .adaptive) throws -> Scene {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        let viewport = width.map { Viewport(WidthClass.of($0)) } ?? Viewport.unbounded
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: viewport, policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    private let context = """
        C4Context
          title System Context diagram for Internet Banking System
          Enterprise_Boundary(b0, "Bank") {
            Person(customer, "Banking Customer", "A customer of the bank, with personal bank accounts.")
            System(banking, "Internet Banking System", "Allows customers to view their accounts and make payments.")
            SystemDb_Ext(mainframe, "Mainframe Banking System", "Stores the core banking information.")
          }
          System_Ext(mail, "E-mail system", "The internal Microsoft Exchange e-mail system.")
          Rel(customer, banking, "Uses")
          Rel(banking, mainframe, "Reads and writes", "XML/HTTPS")
          Rel(banking, mail, "Sends e-mails", "SMTP")
          Rel_Back(customer, mail, "Sends e-mails to")
          UpdateRelStyle(customer, banking, $textColor="blue", $lineColor="blue")
        """

    @Test func aRelBackIsReadTheWayItsArrowPoints() throws {
        let s = try scene(context, nil, .asAuthored)
        #expect(s.elements.first { $0.id == "rel:3" }?.accessibilityLabel == "E-mail system to Banking Customer: Sends e-mails to")
        #expect(s.elements.first { $0.id == "rel:2" }?.accessibilityLabel == "Internet Banking System to E-mail system: Sends e-mails [SMTP]")
    }
}
