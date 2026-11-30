// The renderer as a stage of its own (docs/testing.md, "Golden images"): each case in
// conformance/render/ is a committed scene.json, read back into a Scene and drawn by SceneRenderer with
// CoreGraphics on the iOS Simulator, then compared with its golden image in swift/Goldens/renderer/. The
// parser and layout never run, so a core change shows up only in the corpus's scene.json files and a
// renderer change only here. `xcodebuild test ... -only-testing:MerfolkGoldenTests/RendererGoldenTests`
// runs just these. Same cases as kotlin/merfolk-android/src/test/.../golden/RendererGoldenTest.kt.
//
// Text is drawn with the system font (SF Pro) at the positions the scene's test measurer gave; the
// glyphs need not fill those widths exactly, and that is part of what the goldens pin.
#if canImport(UIKit)
import Foundation
import MerfolkGoldenSupport
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

/// One case in one scheme: a test argument with a readable name.
struct RenderCaseScheme: Sendable, CustomTestStringConvertible {
    let renderCase: RenderCase
    let scheme: String
    var testDescription: String { "\(renderCase.name) \(scheme)" }

    /// `flowchart/edge-labels` in dark: `renderer/flowchart_edge-labels_dark.png`, one flat folder.
    var goldenPath: String { "renderer/" + renderCase.name.replacingOccurrences(of: "/", with: "_") + "_" + scheme + ".png" }

    static let all: [RenderCaseScheme] = {
        do {
            return try RenderCases.load().flatMap { c in c.schemes.map { RenderCaseScheme(renderCase: c, scheme: $0) } }
        } catch {
            fatalError("cannot load conformance/render/: \(error)")
        }
    }()

    /// Whether the case's scene draws Han characters (Chinese, and kanji in Japanese), whose system font
    /// not every simulator can load (`GoldenGate.drawsHan`).
    var drawsHan: Bool {
        guard let text = try? String(contentsOf: renderCase.scene, encoding: .utf8) else { return false }
        return text.utf16.contains { (0x3400...0x9FFF).contains($0) || (0xF900...0xFAFF).contains($0) }
    }
}

// Serialized: the tests run on the main actor anyway, and one at a time they leave it free for the view
// goldens running beside them, whose renders finish there.
@MainActor
@Suite(.serialized)
struct RendererGoldenTests {
    static let measurer = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: Locale(identifier: "en_US"))

    @Test(arguments: RenderCaseScheme.all.filter { !$0.drawsHan })
    func matchesGolden(_ item: RenderCaseScheme) throws {
        try check(item)
    }

    /// The cases with Han characters, only where the simulator draws them (`GoldenGate.drawsHan`): their
    /// goldens were recorded on GitHub's macOS image, whose iOS 26.2 simulator does.
    @Test(.enabled(if: GoldenGate.drawsHan, GoldenGate.noHan), arguments: RenderCaseScheme.all.filter { $0.drawsHan })
    func matchesGoldenWithHan(_ item: RenderCaseScheme) throws {
        try check(item)
    }

    private func check(_ item: RenderCaseScheme) throws {
        try GoldenGate.requireMatchingRuntime()
        let c = item.renderCase
        let scene = try SceneJsonReader.read(try String(contentsOf: c.scene, encoding: .utf8))
        let diagram = MermaidDiagram(scene, [])
        let dark = item.scheme == "dark"
        let scale = CGFloat(c.scale)
        let renderer = SceneRenderer(measurer: Self.measurer)
        // The whole scene, or what a view shows of it scrolled by (scrollX, scrollY) points, in whole pixels.
        let pixelWidth = max(1, ((scene.width - c.scrollX) * c.scale).rounded(.up))
        let pixelHeight = max(1, ((scene.height - c.scrollY) * c.scale).rounded(.up))
        let size = CGSize(width: pixelWidth / scale, height: pixelHeight / scale)
        let image = UIGraphicsImageRenderer(size: size, format: goldenFormat(scale: scale)).image { ctx in
            let cg = ctx.cgContext
            renderer.drawBackground(diagram, in: cg, dark: dark, rect: CGRect(origin: .zero, size: size))
            let fit = DiagramFit(scale: 1, offsetX: -CGFloat(c.scrollX), offsetY: -CGFloat(c.scrollY))
            cg.saveGState()
            cg.translateBy(x: fit.offsetX, y: fit.offsetY)
            // With high contrast, the style's (no host colours: the scene's own palettes) with the floor.
            let style = MermaidStyle()
            if c.high {
                renderer.draw(diagram, in: cg, style: style, dark: dark, high: true)
            } else {
                renderer.draw(diagram, in: cg, dark: dark)
            }
            cg.restoreGState()
            if c.scrollX > 0 || c.scrollY > 0 {
                let headerShift = renderer.stickyShift(diagram, fit: fit, visibleTop: 0)
                renderer.drawStickyHeader(diagram, in: cg, style: style, dark: dark, fit: fit, shift: headerShift, width: size.width, high: c.high)
                let columnShift = renderer.stickyColumnShift(diagram, fit: fit, visibleLeft: 0)
                renderer.drawStickyColumn(
                    diagram, in: cg, style: style, dark: dark, fit: fit, shift: columnShift, headerShift: headerShift, height: size.height,
                    high: c.high
                )
            }
        }
        expectGolden(image, item.goldenPath)
    }
}
#endif
