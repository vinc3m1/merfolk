// The UIKit parts of the core's style values: a named font's fingerprint, colours from UIColor, the
// trait collection's scheme, and the one import. The core parts are MerfolkCoreTests'
// MermaidStyleTests. Mirrors merfolk-android's MermaidViewContentTest (the fingerprint) and
// FontRegistryTest.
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
        #expect(style.colorScheme == .dark)
        #expect(options.adaptation == .asAuthored)
        #expect(fit == MermaidUIView().fit)
    }
}
#endif
