// The one-call render with no view (MermaidDiagram.render, then image and draw(in:)), source to
// pixels: the first case in conformance/render/views/ at its width and 2x, light, compared with its
// golden in swift/Goldens/headless/. Same case as
// kotlin/merfolk-android/src/test/.../golden/HeadlessGoldenTest.kt. The image is drawn on merfolk's
// image queue, draw(in:) on the main actor; the synchronous spellings, on a thread of the test's,
// give the same pixels.
#if canImport(UIKit)
import Foundation
import MerfolkGoldenSupport
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

@MainActor
struct HeadlessGoldenTests {
    @Test func aRenderedImageMatchesItsGolden() async throws {
        try GoldenGate.requireMatchingRuntime()
        let viewCase = try #require(try ViewCases.load().first)
        let style = MermaidStyle(colorScheme: .light)
        let diagram = try await MermaidDiagram.render(viewCase.source, width: viewCase.width, style: style)
        let image = await diagram.image(style: style, scale: 2)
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
        // So do renderSync and imageSync, off the main thread.
        let source = viewCase.source
        let width = viewCase.width
        let blocking = try DispatchQueue.global().sync {
            try MermaidDiagram.renderSync(source, width: width, style: style).imageSync(style: style, dark: false, scale: 2)
        }
        #expect(blocking.pngData() == image.pngData(), "renderSync and imageSync differ")
    }

    @Test func aSourceThatCannotBeDrawnThrowsItsFailure() async throws {
        do {
            _ = try await MermaidDiagram.render("venn-beta\n  set A")
            Issue.record("expected a failure")
        } catch {
            #expect(error.diagnostics.first?.code == .unknownDiagramType)
            #expect(error.message.hasPrefix("MF1001"))
            #expect(!error.isCancelled)
        }
        let pie = try await MermaidDiagram.render("pie\n  \"a\" : 1\n")
        #expect(pie.type == .pie)
    }
}
#endif
