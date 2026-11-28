// Host colours (precedence level 2), resolved per scheme. Mirrors merfolk-android's MermaidStyleTest.kt.
#if canImport(UIKit)
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

struct MermaidStyleTests {
    private func hex(_ style: MermaidStyle, _ dark: Bool, _ token: String) -> String? {
        style.palette(dark: dark).color(token)?.hex()
    }

    @Test func aNamedFontsKeyCannotReadAsAnotherFontsOrAsMoreOfTheFingerprint() {
        // A name that, spliced in as it was, would have forged the category of the fingerprint.
        #expect(MermaidFont.named("Inter").key == "named:5:Inter")
        #expect(MermaidFont.named("Inter;category=X").key == "named:16:Inter;category=X")
        let a = CoreTextMeasurer(font: .named("Inter"), contentSizeCategory: .large, locale: Locale(identifier: "en_US")).fingerprint
        let b = CoreTextMeasurer(font: .named("Inter;category=X"), contentSizeCategory: .large, locale: Locale(identifier: "en_US")).fingerprint
        #expect(a != b)
        #expect(b.contains("font=named:16:Inter;category=X;"))
    }

    @Test func noColoursDrawWithNeoLite() {
        let style = MermaidStyle()
        #expect(style.palette(dark: false) == Theme.neoLite.light)
        #expect(style.palette(dark: true) == Theme.neoLite.dark)
    }

    @Test func aHostColourSetsItsTokenPerScheme() {
        let style = MermaidStyle(colors: [.mainBkg: MermaidColor(lightARGB: 0xffff_0000, darkARGB: 0x8000_00ff)])
        #expect(hex(style, false, "mainBkg") == "#ff0000ff")
        #expect(hex(style, true, "mainBkg") == "#0000ff80")
        // The rest is neo-lite's.
        #expect(hex(style, false, "nodeBorder") == "#28253dff")
        #expect(hex(style, true, "nodeBorder") == "#ffffffff")
    }

    @Test func aHostSeedChangesDerivedTokens() {
        // lineColor is invert(background) in Mermaid's derivation.
        let style = MermaidStyle(colors: [.background: MermaidColor(argb: 0xff00_0000)])
        #expect(hex(style, false, "background") == "#000000ff")
        #expect(hex(style, false, "lineColor") == "#ffffffff")
    }

    @Test func theShadowCanBeTurnedOff() {
        let style = MermaidStyle(colors: [.shadowColor: MermaidColor(argb: 0)])
        #expect(hex(style, false, "shadowColor") == "#00000000")
        #expect(hex(style, true, "shadowColor") == "#00000000")
    }

    @Test func paletteSlotsAreIndexedTokens() {
        #expect(MermaidToken.borderColor(slot: 3).rawValue == "borderColorArray[3]")
    }

    @Test func aDynamicUIColorGivesBothSchemes() {
        let dynamic = UIColor { traits in traits.userInterfaceStyle == .dark ? .black : .white }
        let color = MermaidColor(dynamic)
        #expect(color.light == 0xffff_ffff)
        #expect(color.dark == 0xff00_0000)
    }
}
#endif
