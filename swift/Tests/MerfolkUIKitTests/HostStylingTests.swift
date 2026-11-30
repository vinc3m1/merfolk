// Host styling in the iOS views (docs/design/2026-11-30-host-styling.md): the source policy is a render
// input, the contrast floor a repaint that follows Increase Contrast, Bold Text a measurer input, and
// UIKit's colours and fonts become the core's values. Mirrors merfolk-android's HostStylingTest. The
// floor's colours are pinned by the conformance corpus and its drawing by the `host-style` renderer goldens.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

struct HostStylingTests {
    private let whiteOnWhite = "flowchart TD\n  A[Hidden] --> B[Plain]\n  style A fill:#fff,color:#fff\n"

    private func literals(_ scene: Scene) -> Int {
        var n = 0
        var stack = scene.ops
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops)
            case .rect(let r): if case .literal = r.fill { n += 1 }
            case .path(let p): if case .literal = p.fill { n += 1 }
            case .ellipse(let e): if case .literal = e.fill { n += 1 }
            case .text(let t): if case .literal = t.color { n += 1 }
            }
        }
        return n
    }

    private func diagram(_ style: MermaidStyle) throws -> MermaidDiagram {
        guard case .ready(let d) = TestSupport.render(whiteOnWhite, style: style) else { throw TestFailure("no diagram") }
        return d
    }

    struct TestFailure: Error {
        let message: String
        init(_ message: String) { self.message = message }
    }

    @Test func theSourcePolicyIsARenderInputWithItsOwnCacheKey() throws {
        let all = try diagram(MermaidStyle())
        let host = try diagram(MermaidStyle(sourceStyles: .colorsFromHost))
        #expect(all !== host)
        #expect(literals(all.scene) == 2) // the fill and the text colour
        #expect(literals(host.scene) == 0)
        #expect(MermaidStyle(sourceStyles: .none).changesLayout(from: MermaidStyle()))
        #expect(!MermaidStyle(contrast: .high).changesLayout(from: MermaidStyle()))
    }

    @Test func highContrastIsARepaintThatChangesThePixels() throws {
        let d = try diagram(MermaidStyle())
        let standard = d.imageSync(style: MermaidStyle(), dark: false, scale: 1, high: false).pngData()
        let high = d.imageSync(style: MermaidStyle(), dark: false, scale: 1, high: true).pngData()
        #expect(standard != high)
        #expect(high == d.imageSync(style: MermaidStyle(), dark: false, scale: 1, high: true).pngData())
    }

    @Test func increaseContrastTurnsAutomaticHigh() {
        let normal = UITraitCollection(accessibilityContrast: .normal)
        let increased = UITraitCollection(accessibilityContrast: .high)
        #expect(!MermaidStyle().isHighContrast(normal))
        #expect(MermaidStyle().isHighContrast(increased))
        #expect(!MermaidStyle(contrast: .standard).isHighContrast(increased))
        #expect(MermaidStyle(contrast: .high).isHighContrast(normal))
    }

    @MainActor @Test func theViewFollowsIncreaseContrast() {
        // Trait overrides are iOS 17's; the package supports iOS 16, and Xcode 26.6 (CI) says so.
        guard #available(iOS 17.0, *) else { return }
        let view = MermaidUIView(frame: CGRect(x: 0, y: 0, width: 320, height: 200))
        #expect(!view.isHighContrast)
        view.traitOverrides.accessibilityContrast = .high
        view.updateTraitsIfNeeded()
        #expect(view.isHighContrast)
        view.style.contrast = .standard
        #expect(!view.isHighContrast)
    }

    @Test func boldTextIsAMeasurerInput() {
        let locale = Locale(identifier: "en_US")
        let normal = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: locale)
        let bold = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: locale, boldText: true)
        #expect(normal.fingerprint != bold.fingerprint)
        #expect(bold.fingerprint.hasSuffix(";bold"))
        #expect(!normal.fingerprint.contains("bold"))
        #expect(bold.drawnWeight(400) == 600)
        #expect(bold.drawnWeight(600) == 700)
        #expect(bold.drawnWeight(900) == 900)
        #expect(normal.drawnWeight(400) == 400)
        let request = [TextRequest("Wide label text", size: 14.0)]
        #expect(bold.measure(request)[0].width > normal.measure(request)[0].width)
        let traits = UITraitCollection(legibilityWeight: .bold)
        #expect(CoreTextMeasurer.make(for: traits).boldText)
    }

    @Test func uiColorsGiveTheirHighContrastValues() {
        // systemBlue has a darker blue for Increase Contrast in light, a lighter one in dark.
        let blue = MermaidColor(UIColor.systemBlue)
        #expect(blue.light != blue.lightHighContrast)
        #expect(blue.dark != blue.darkHighContrast)
        // A plain colour has none of its own.
        let red = MermaidColor(UIColor.red)
        #expect(red.light == red.lightHighContrast)
        #expect(red.dark == red.darkHighContrast)
    }

    @Test func theSystemStyleIsUIKitsColours() {
        let style = MermaidStyle.system
        #expect(style.colors[.background] == MermaidColor(UIColor.systemBackground))
        #expect(style.colors[.mainBkg] == MermaidColor(UIColor.secondarySystemBackground))
        #expect(style.colors[.nodeBorder] == MermaidColor(UIColor.systemBlue))
        #expect(style.colors[.nodeTextColor] == MermaidColor(UIColor.label))
        #expect(style.colors[.lineColor] == MermaidColor(UIColor.secondaryLabel))
        let tinted = MermaidStyle.system(accent: .systemPink, base: MermaidStyle(sourceStyles: .colorsFromHost))
        #expect(tinted.colors[.nodeBorder] == MermaidColor(UIColor.systemPink))
        #expect(tinted.sourceStyles == .colorsFromHost)
        // Every token it sets is one a family reads.
        #expect(style.unreadTokens().isEmpty)
    }

    @Test func aUIFontBecomesAMermaidFont() throws {
        #expect(MermaidFont(UIFont.systemFont(ofSize: 14)) == .system)
        #expect(MermaidFont(UIFont.boldSystemFont(ofSize: 20)) == .system)
        let georgia = try #require(UIFont(name: "Georgia", size: 14))
        #expect(MermaidFont(georgia) == .named("Georgia"))
    }
}
#endif
