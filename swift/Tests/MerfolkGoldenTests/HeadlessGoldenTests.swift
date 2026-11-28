// The one-call render with no view (MermaidDiagram.render, then image and draw(in:)), source to
// pixels: the first case in conformance/render/views/ at its width and 2x, light, compared with its
// golden in swift/Goldens/headless/. Same case as
// kotlin/merfolk-android/src/test/.../golden/HeadlessGoldenTest.kt.
#if canImport(UIKit)
import Foundation
import MerfolkGoldenSupport
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

@MainActor
struct HeadlessGoldenTests {
    @Test func aRenderedImageMatchesItsGolden() throws {
        try GoldenGate.requireMatchingRuntime()
        let viewCase = try #require(try ViewCases.load().first)
        let style = MermaidStyle(colorScheme: .light)
        let diagram = try MermaidDiagram.render(viewCase.source, width: viewCase.width, style: style)
        let image = diagram.image(style: style, scale: 2)
        #expect(image.size == CGSize(width: diagram.size.width.rounded(.up), height: diagram.size.height.rounded(.up)))
        expectGolden(image, "headless/\(viewCase.name)_light.png")
        // draw(in:) into a host context draws the same pixels.
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        format.opaque = false
        format.preferredRange = .standard
        let host = UIGraphicsImageRenderer(size: image.size, format: format).image { ctx in
            diagram.draw(in: ctx.cgContext, style: style, dark: false)
        }
        #expect(host.pngData() == image.pngData(), "draw(in:) and image() differ")
    }

    @Test func aSourceThatCannotBeDrawnThrowsItsFailure() throws {
        do {
            _ = try MermaidDiagram.render("info\n  showInfo")
            Issue.record("expected a failure")
        } catch {
            #expect(error.diagnostics.first?.code == .unknownDiagramType)
            #expect(error.message.hasPrefix("MF1001"))
        }
        #expect(try MermaidDiagram.render("pie\n  \"a\" : 1\n").type == .pie)
    }
}
#endif
