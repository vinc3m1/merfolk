import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/c4/C4SceneTest.kt.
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

    /// Every text op's box, with the element whose group holds it.
    private func texts(_ s: Scene) -> [(String, Box)] {
        var out: [(String, Box)] = []
        for op in s.ops {
            switch op {
            case .group(let g):
                for inner in g.ops {
                    if case .text(let t) = inner { out.append((g.elementId, t.box)) }
                }
            case .text(let t): out.append(("", t.box))
            default: break
            }
        }
        return out
    }

    private func crosses(_ a: Box, _ b: Box) -> Bool {
        a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height
    }

    private func inside(_ a: Box, _ b: Box) -> Bool {
        let e = 1e-9
        return a.x >= b.x - e && a.y >= b.y - e && a.x + a.width <= b.x + b.width + e && a.y + a.height <= b.y + b.height + e
    }

    /// Every text on the canvas; adaptive, each boundary's texts inside its box and no label over another element's text.
    private func checkTexts(_ s: Scene, _ what: String) {
        let canvas = Box(0.0, 0.0, s.width, s.height)
        let all = texts(s)
        for (id, b) in all { #expect(inside(b, canvas), "\(what): a text of '\(id)' \(b) is off the \(s.width) × \(s.height) canvas") }
        if s.report.adaptations.isEmpty { return }
        var covered: [(String, Box)] = []
        for e in s.elements where e.kind != .edge {
            guard let label = e.labelBounds else { continue }
            covered.append((e.id, label))
            if e.kind == .cluster, case .roundedRect(let r) = e.hitShape {
                #expect(inside(label, r.box), "\(what): the texts of \(e.id) \(label) reach out of its box \(r.box)")
            }
        }
        let edges = Set(s.elements.filter { $0.kind == .edge }.map { $0.id })
        for (id, b) in all where edges.contains(id) {
            for (other, label) in covered {
                #expect(!crosses(b, label), "\(what): the label of \(id) \(b) covers the text of \(other) \(label)")
            }
        }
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

    private let container = """
        C4Container
          title Containers of the Internet Banking System
          Person(customer, "Customer", "A customer of the bank")
          Container_Boundary(c1, "Internet Banking") {
            Container(spa, "Single-Page App", "JavaScript, Angular", "The banking functions in the browser")
            Container(api, "API Application", "Java, Spring MVC", "Banking functions over a JSON API")
            ContainerDb(db, "Database", "SQL Database", "Users, hashed credentials, access logs")
            ContainerQueue(events, "Events", "Kafka", "Account events")
          }
          System_Ext(bank, "Mainframe Banking System", "The core banking information")
          Rel(customer, spa, "Uses", "HTTPS")
          BiRel(spa, api, "Calls", "JSON/HTTPS")
          Rel(api, db, "Reads from and writes to", "JDBC")
          Rel(api, events, "Publishes to")
          Rel(api, bank, "Uses", "XML/HTTPS")
          UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")
        """

    @Test func onAPhoneNoLabelCoversAnElementsText() throws {
        // The demo's samples: one column of elements, so most lines cross elements.
        for (name, source) in [("context", context), ("container", container)] {
            for width in [320.0, 360.0, 600.0] {
                let s = try scene(source, width)
                #expect(s.report.adaptations == [Adaptations.wrapRows], "\(name) at \(width)")
                checkTexts(s, "\(name) at \(width)")
            }
        }
    }

    @Test func aBoundaryTextWiderThanItsContentsStaysInItsBox() throws {
        let source = "C4Context\nSystemQueue_Ext(e0, \"beta\", \"Café\")\n"
            + "Node_R(b1, \"a very long boundary name that should wrap across several lines here\", \"HTTPS/JSON\", "
            + "\"a very long description that should wrap across several lines here\") {\n  SystemDb(e2, \"Orders\")\n}\n"
        for width in [320.0, 600.0] { checkTexts(try scene(source, width), "adaptive at \(width)") }
        // As authored the name is centred on the narrower box, past its left edge: the canvas grows left.
        let authored = try scene(source, 360.0, .asAuthored)
        #expect(authored.report.adaptations.isEmpty)
        checkTexts(authored, "as authored")
    }

    @Test func aRelBackIsReadTheWayItsArrowPoints() throws {
        let s = try scene(context, nil, .asAuthored)
        #expect(s.elements.first { $0.id == "rel:3" }?.accessibilityLabel == "E-mail system to Banking Customer: Sends e-mails to")
        #expect(s.elements.first { $0.id == "rel:2" }?.accessibilityLabel == "Internet Banking System to E-mail system: Sends e-mails [SMTP]")
    }

    @Test func anOffsetMovesALabelAtMostTheDiagramsSize() throws {
        let source = "C4Context\nPerson(a, \"Customer\")\nSystem(b, \"Shop\")\nRel(a, b, \"Uses\")\n"
            + "UpdateRelStyle(a, b, $offsetX=\"100000000000\", $offsetY=\"-100000000000\")\n"
        let plain = try scene("C4Context\nPerson(a, \"Customer\")\nSystem(b, \"Shop\")\nRel(a, b, \"Uses\")\n", nil, .asAuthored)
        let s = try scene(source, nil, .asAuthored)
        #expect(s.width <= 2.0 * plain.width + 1.0 && s.height <= 2.0 * plain.height + 1.0, "\(s.width) × \(s.height) for \(plain.width) × \(plain.height)")
        checkTexts(s, "unbounded")
        for e in s.elements { #expect(inside(e.bounds, Box(0.0, 0.0, s.width, s.height)), "\(e.id) \(e.bounds)") }
        #expect(Merfolk().estimatedSize(source).width == s.width)
        #expect(try scene(source, 1600.0).report.adaptations.isEmpty)
    }
}
