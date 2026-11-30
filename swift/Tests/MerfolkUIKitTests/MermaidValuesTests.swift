// The UIKit parts of the core's values: a named font's fingerprint, colours from UIColor, the trait
// collection's scheme, the CoreGraphics forms of the geometry, and the one import. The core parts are
// MerfolkCoreTests' MermaidStyleTests and MermaidBoundsTests. Mirrors merfolk-android's
// MermaidViewContentTest (the fingerprint), FontRegistryTest and MermaidValuesTest (the geometry).
#if canImport(UIKit)
import Testing
import UIKit
@_spi(Preview) @testable import MerfolkUIKit

struct MermaidValuesTests {
    @Test func aNamedFontsKeyCannotReadAsAnotherFontsOrAsMoreOfTheFingerprint() {
        // A name that, spliced in as it was, would have forged the category of the fingerprint.
        #expect(MermaidFont.named("Inter").key == "named:5:Inter")
        #expect(MermaidFont.named("Inter;category=X").key == "named:16:Inter;category=X")
        let a = CoreTextMeasurer(font: .named("Inter"), contentSizeCategory: .large, locale: Locale(identifier: "en_US")).fingerprint
        let b = CoreTextMeasurer(font: .named("Inter;category=X"), contentSizeCategory: .large, locale: Locale(identifier: "en_US")).fingerprint
        #expect(a != b)
        #expect(b.contains("font=named:16:Inter;category=X;"))
    }

    @Test func aDynamicUIColorGivesBothSchemes() {
        let dynamic = UIColor { traits in traits.userInterfaceStyle == .dark ? .black : .white }
        let color = MermaidColor(dynamic)
        #expect(color.light == 0xffff_ffff)
        #expect(color.dark == 0xff00_0000)
        #expect(MermaidColor(light: UIColor.red, dark: UIColor.blue) == MermaidColor(lightARGB: 0xffff_0000, darkARGB: 0xff00_00ff))
    }

    @Test func theTraitCollectionSetsTheAutomaticScheme() {
        let dark = UITraitCollection(userInterfaceStyle: .dark)
        let light = UITraitCollection(userInterfaceStyle: .light)
        #expect(MermaidStyle.automatic.isDark(dark))
        #expect(!MermaidStyle.automatic.isDark(light))
        #expect(MermaidStyle.dark.isDark(light))
        #expect(!MermaidStyle.light.isDark(dark))
    }

    @MainActor @Test func theValuesAreTheCoresUnderOneImport() {
        // This file imports MerfolkUIKit alone; the values are MerfolkCore's, re-exported.
        let style: MerfolkCore.MermaidStyle = MermaidStyle.dark
        let options: MerfolkCore.MermaidOptions = MermaidOptions(adaptation: .asAuthored)
        let fit: MerfolkCore.MermaidFit = .readable
        let bounds: MerfolkCore.MermaidBounds = MermaidBounds(left: 1, top: 2, width: 3, height: 4)
        let strings: MerfolkCore.MermaidStrings = MermaidConfiguration.strings
        #expect(style.colorScheme == .dark)
        #expect(options.adaptation == .asAuthored)
        #expect(fit == MermaidUIView().zoom.fit)
        #expect(bounds.right == 4)
        #expect(strings.zoomIn == "Zoom in")
    }

    @Test func boundsAreACGRectAndBack() {
        let bounds = MermaidBounds(left: 10, top: 20, width: 30.5, height: 40.25)
        #expect(bounds.cgRect == CGRect(x: 10, y: 20, width: 30.5, height: 40.25))
        #expect(bounds.cgRect.maxX == CGFloat(bounds.right) && bounds.cgRect.maxY == CGFloat(bounds.bottom))
        #expect(MermaidBounds(bounds.cgRect) == bounds)
        #expect(MermaidBounds(CGRect(x: -5, y: 7, width: 0, height: 2)) == MermaidBounds(left: -5, top: 7, width: 0, height: 2))
        #expect(MermaidBounds(.zero) == MermaidBounds(left: 0, top: 0, width: 0, height: 0))
    }

    @Test func everyPointAndRectangleHasItsCoreGraphicsForm() throws {
        guard case .ready(let d) = RenderPipeline.renderComplete("flowchart LR\n  A[One] -->|go| B(Two)\n", TestTextMeasurer(), MermaidStyle()) else {
            Issue.record("no diagram")
            return
        }
        let edge = try #require(d.elements.first { $0.kind == .edge })
        let label = try #require(edge.labelBounds)
        #expect(edge.frame == edge.bounds.cgRect)
        #expect(edge.labelFrame == label.cgRect)
        #expect(d.elements.first?.labelFrame == nil)
        let tap = MermaidTapEvent(edge, x: 15.5, y: 25, viewBounds: MermaidBounds(left: 10, top: 20, width: 20, height: 40))
        #expect(tap.location == CGPoint(x: 15.5, y: 25))
        #expect(tap.viewFrame == CGRect(x: 10, y: 20, width: 20, height: 40))
        #expect(tap.frame == edge.frame)
        #expect(tap.labelFrame == edge.labelFrame)
        let visible = MermaidBounds(left: 5, top: 6, width: 70, height: 80)
        let viewport = MermaidViewport(scale: 2, visibleBounds: visible, minScale: 0.5, maxScale: 4, restScale: 1, isTransformed: true)
        #expect(viewport.visibleRect == CGRect(x: 5, y: 6, width: 70, height: 80))
        let snapshot = MermaidViewportSnapshot(scale: CGFloat(2.5), center: CGPoint(x: 12, y: -3))
        #expect(snapshot == MermaidViewportSnapshot(scale: 2.5, centerX: 12, centerY: -3))
        #expect(snapshot.center == CGPoint(x: 12, y: -3))
        #expect(d.size == CGSize(width: d.width, height: d.height))
    }
}
#endif
