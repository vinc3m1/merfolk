import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../ThemeResolverTest.kt.
struct ThemeResolverTests {
    private func hexes(_ p: Palette) -> [String] { p.entries.map { $0.name + "=" + $0.color.hex() } }

    @Test func overridesColourTheClusterSlotsTheSceneDraws() {
        let slot2 = Tokens.clusterBorder(2)
        let fill2 = Tokens.clusterFill(2)
        let light = ThemeResolver.resolve(
            false, [ThemeOverride(slot2, "#102030"), ThemeOverride(fill2, "#405060"), ThemeOverride("titleColor", "#708090")]
        ).palette(Theme.neoLite.light)
        #expect(light.color(slot2)?.hex() == "#102030ff")
        #expect(light.color(fill2)?.hex() == "#405060ff")
        #expect(light.color(Tokens.titleColor)?.hex() == "#708090ff")
        // The other slots keep their palette colours.
        #expect(Theme.neoLite.light.color(Tokens.clusterBorder(3))?.hex() == light.color(Tokens.clusterBorder(3))?.hex())
        // Dark clusters are filled with clusterBkg: an override reaches every fill slot.
        let dark = ThemeResolver.resolve(true, [ThemeOverride("clusterBkg", "#223344")]).palette(Theme.neoLite.dark)
        for k in 0..<12 { #expect(dark.color(Tokens.clusterFill(k))?.hex() == "#223344ff", "slot \(k)") }
        // In light the palette slots outrank clusterBkg, as Mermaid's data-color-id rule does.
        let lightBkg = ThemeResolver.resolve(false, [ThemeOverride("clusterBkg", "#223344")]).palette(Theme.neoLite.light)
        #expect(Theme.neoLite.light.color(fill2)?.hex() == lightBkg.color(fill2)?.hex())
    }

    @Test func noOverridesGiveTheNeoLitePalettes() {
        let light = ThemeResolver.resolve(false, [])
        let dark = ThemeResolver.resolve(true, [])
        #expect(hexes(Theme.neoLite.light) == hexes(light.palette(Theme.neoLite.light)))
        #expect(hexes(Theme.neoLite.dark) == hexes(dark.palette(Theme.neoLite.dark)))
        // Every flowchart token comes from the derivation, not from the base palette; in dark the
        // cluster fill slots are clusterBkg, since redux-dark-color has no bkgColorArray.
        for entry in Theme.neoLite.light.entries { #expect(light.color(entry.name) != nil, "\(entry.name)") }
        for entry in Theme.neoLite.dark.entries {
            if entry.name.hasPrefix("bkgColorArray[") {
                #expect(dark.color(entry.name) == nil, "\(entry.name)")
                #expect(dark.color("clusterBkg")?.hex() == entry.color.hex(), "\(entry.name)")
            } else {
                #expect(dark.color(entry.name) != nil, "\(entry.name)")
            }
        }
        #expect(light.diagnostics.isEmpty)
        #expect(light.entries.count == 277 + 1) // Mermaid's 277 colour variables and shadowColor
        #expect(dark.entries.count == 268 + 1)
    }

    @Test func hostOverridesSeedTheDerivation() {
        let r = ThemeResolver.resolve(false, [ThemeOverride("background", "#000000")])
        #expect(r.color("lineColor")?.hex() == "#ffffffff") // invert(background)
        #expect(r.color("rectBkgColor")?.hex() == "#0a0a0aff") // isDark → lighten 4
    }

    @Test func sourceBeatsHost() {
        let r = ThemeResolver.resolve(
            false,
            [ThemeOverride("mainBkg", "#111111"), ThemeOverride("nodeBorder", "#222222")],
            [ThemeOverride("mainBkg", "#333333")]
        )
        #expect(r.color("mainBkg")?.hex() == "#333333ff")
        #expect(r.color("nodeBorder")?.hex() == "#222222ff")
        #expect(r.color("actorBkg")?.hex() == "#333333ff") // derived from mainBkg
    }

    @Test func invalidColoursWarnAndAreIgnored() {
        let range = SourceRange(start: 4, end: 9, startLine: 2, startColumn: 1, endLine: 2, endColumn: 6)
        let r = ThemeResolver.resolve(
            true,
            [ThemeOverride("mainBkg", "nope")],
            [ThemeOverride("nodeBorder", "#12345", range: range), ThemeOverride("fontSize", "16px")]
        )
        #expect(r.diagnostics.count == 2)
        #expect(r.diagnostics.first?.code == .invalidThemeColor)
        #expect(r.diagnostics.first?.severity == .warning)
        #expect(r.diagnostics.first?.message == "The value of theme colour mainBkg is not a colour; it is ignored")
        #expect(r.diagnostics.last?.range == range)
        #expect(hexes(Theme.neoLite.dark) == hexes(r.palette(Theme.neoLite.dark)))
        #expect(r.color("fontSize") == nil)
    }

    @Test func cssNamesKhromaLacksApplyWhereOnlyCssReadsThem() {
        let r = ThemeResolver.resolve(true, [ThemeOverride("nodeBorder", "Tomato"), ThemeOverride("clusterBkg", "steelblue")])
        #expect(r.diagnostics.isEmpty)
        #expect(r.color("nodeBorder")?.hex() == "#ff6347ff")
        #expect(r.color("compositeBorder")?.hex() == "#ff6347ff") // copied, as Mermaid copies the string
        #expect(r.color("clusterBkg")?.hex() == "#4682b4ff")
    }

    @Test func cssNamesKhromaLacksAreIgnoredWhereMermaidComputesWithThem() {
        let range = SourceRange(start: 4, end: 9, startLine: 2, startColumn: 1, endLine: 2, endColumn: 6)
        let r = ThemeResolver.resolve(
            false,
            [ThemeOverride("edgeLabelBackground", "cyan"), ThemeOverride("nodeBorder", "cyan")],
            [ThemeOverride("primaryColor", "tomato", range: range)]
        )
        // The derivation reads primaryColor first; the flowchart's styles fade edgeLabelBackground.
        #expect(r.diagnostics.count == 2)
        #expect(r.diagnostics.first?.code == .invalidThemeColor)
        #expect(
            r.diagnostics.first?.message
                == "Mermaid computes with theme colour primaryColor, and its colour library cannot read the value; it is ignored"
        )
        #expect(r.diagnostics.first?.range == range)
        #expect(
            r.diagnostics.last?.message
                == "Mermaid computes with theme colour edgeLabelBackground, and its colour library cannot read the value; it is ignored"
        )
        #expect(r.color("primaryColor")?.hex() == "#ccccccff")
        #expect(r.color("edgeLabelBackground")?.hex() == "#ccccccff")
        #expect(r.color("nodeBorder")?.hex() == "#00ffffff")
    }

    @Test func tokensAreDrawnAsCssReadsThem() {
        // khroma's hsl2rgb leaves 0–255 below −240°; CSS takes the hue into 0–360 first.
        #expect(ThemeColor.parse("hsl(-250, 50%, 50%)")?.toRgba().hex() == "#55bf40ff")
        #expect(ThemeColor.parse("hsl(110, 50%, 50%)")?.toRgba().hex() == "#55bf40ff")
        // CSS reads hue units in any case, and 50% of 255 as 127.5.
        #expect(ThemeColor.parse("hsl(90, 50%, 50%)")?.toRgba() == ThemeColor.parse("hsl(100GRAD, 50%, 50%)")?.toRgba())
        #expect(ThemeColor.parse("rgb(50%, 100%, 0%)")?.toRgba().hex() == "#80ff00ff")
        // khroma's own value for the same text, which the derivation uses.
        #expect(ThemeColor.parse("hsl(100GRAD, 50%, 50%)")?.h == 100.0)
        let r = ThemeResolver.resolve(false, [ThemeOverride("mainBkg", "hsl(-250, 50%, 50%)")])
        #expect(r.color("mainBkg")?.hex() == "#55bf40ff")
    }

    @Test func shadowColorIsMerfolksAndOverridable() {
        #expect(ThemeResolver.resolve(false, []).color(Tokens.shadowColor)?.hex() == "#0000000f")
        #expect(ThemeResolver.resolve(true, []).color(Tokens.shadowColor)?.hex() == "#0000003d")
        let r = ThemeResolver.resolve(true, [ThemeOverride(Tokens.shadowColor, "transparent")])
        #expect(r.color(Tokens.shadowColor)?.hex() == "#00000000")
    }

    @Test func hostOverridesReachThePacketTokens() {
        // Mermaid's sanitize drops startByteColor, endByteColor, blockFillColor and blockStrokeColor
        // from a source (packet-scene/theme), so a host's colours are the only way to set them.
        let keys = ["blockFillColor", "blockStrokeColor", "labelColor", "startByteColor", "endByteColor", "titleColor"]
        let tokens = [
            PacketScene.blockFill, PacketScene.blockStroke, PacketScene.labelToken,
            PacketScene.startByte, PacketScene.endByte, PacketScene.titleToken,
        ]
        let host = keys.enumerated().map { i, key in ThemeOverride("packet.\(key)", "#10203" + String(i)) }
        for dark in [false, true] {
            let base = PacketScene.palette(Theme.neoLite, dark, [], Control())
            let fill = dark ? ThemeResolver.resolve(true, []).color("background")?.hex() : "#efefefff"
            #expect(base.color(PacketScene.blockFill)?.hex() == fill, "\(dark)")
            let r = ThemeResolver.resolve(dark, host)
            #expect(r.diagnostics.isEmpty, "\(dark)")
            let p = r.scenePalette(base, dark: dark)
            for i in tokens.indices { #expect(p.color(tokens[i])?.hex() == "#10203\(i)ff", "\(dark) \(tokens[i])") }
        }
    }

    @Test func jsRoundMatchesJavaScript() {
        // Math.round: halves toward +∞, and the largest double below 0.5 rounds to 0.
        #expect(ThemeColor.jsRound(2.5) == 3.0)
        #expect(ThemeColor.jsRound(-2.5) == -2.0)
        #expect(ThemeColor.jsRound(0.49999999999999994) == 0.0)
        #expect(ThemeColor.jsRound(-0.5) == 0.0)
        #expect(ThemeColor.jsRound(-0.2).bitPattern == (0.0).bitPattern)
        #expect(ThemeColor.jsRound(4503599627370497.0) == 4503599627370497.0)
        #expect(ThemeColor.round10(1.5873015873015872) == 1.5873015873)
    }

    @Test func parserFollowsKhroma() {
        let accepted = [
            "#abc", "#ABCD", "#a1b2c3", "#a1b2c3d4", "rgb(1, 2, 3)", "RGBA(1 2 3 / 50%)", "rgb(1e2, .5, -3)",
            "rgb(50%, 25%, 100%)", "hsl(120, 50%, 50%)", "hsla(-.5turn 10% 20% / .3)", "hsl(1e1grad, 1e-1%, 5%)",
            "hsl(3rad, 5%, 5%)", "hsl(90DEG, 5%, 5%)", "red", "RebeccaPurple", "cyanaqua", "transparent",
            "  #fff\n", "\u{212A}haki", "rgba(1, 2, 3, +0.5)",
        ]
        for s in accepted { #expect(ThemeColor.parse(s) != nil, "\(s)") }
        let rejected = [
            "", " ", "#ab", "#abcde", "#abcdefg", "rgb(1, 2)", "rgb(1,,2,3)", "rgb(1e-3, 0, 0)", "rgb(+1, 2, 3)",
            "rgb(1. , 2, 3)", "rgb(1, 2, 3, )", "hsl(1, 2, 3)", "hsl(1, 2%, 3%", "hsl(1e400, 5%, 5%)", "cyan",
            "constructor", "__proto__", "rgb(1, 2, 3)x", "#fff\u{0000}",
        ]
        for s in rejected { #expect(ThemeColor.parse(s) == nil, "\(s)") }
        // An override may also be a CSS name khroma lacks, which khroma cannot read.
        for s in ["cyan", "SteelBlue", " TOMATO "] { #expect(ThemeColor.parseOverride(s)?.kind == ThemeColor.cssOnly, "\(s)") }
        #expect(ThemeColor.parseOverride("aqua")?.kind == ThemeColor.khroma)
        #expect(ThemeColor.parseOverride("hwb(200 10% 10%)") == nil)
    }

    @Test func hueUnitsAreCaseSensitiveAsInKhroma() {
        // khroma's switch knows only lowercase units; GRAD reads as degrees.
        let upper = ThemeColor.parse("hsl(100GRAD, 50%, 50%)")
        let lower = ThemeColor.parse("hsl(100grad, 50%, 50%)")
        #expect(upper?.h == 100.0)
        #expect(lower?.h == 90.0)
    }

    @Test func mermaidsThemeFormatsRoundTrip() throws {
        // What khroma prints for these, as recorded from Mermaid 12.2.0.
        let primaryBorder = ThemeColor.mkBorder(try #require(ThemeColor.parse("#28253D")), false)
        #expect(primaryBorder == ThemeColor.hslChannels(247.5, 0.0, 9.2156862745, 1.0))
        let inverted = ThemeColor.invert(try #require(ThemeColor.parse("hsl(240, 90%, 71.0784313725%)")))
        #expect(inverted.toRgba().hex() == "#8c8c07ff")
    }

    @Test func derivationBitsMatchKotlin() throws {
        // FNV-1a over the raw bits of every channel of every derived variable. ThemeResolverTest.kt
        // checks the same number, so the two derivations agree to the bit, not only after rounding.
        var hash: UInt64 = 0xcbf2_9ce4_8422_2325
        func mix(_ x: Double) {
            var bits = x.bitPattern
            for _ in 0..<8 {
                hash = (hash ^ (bits & 0xff)) &* 0x100_0000_01b3
                bits = bits >> 8
            }
        }
        for dark in [false, true] {
            for testCase in Self.bitCases {
                let overrides = try testCase.map { ($0.0, try #require(ThemeColor.parse($0.1))) }
                let v = ThemeDerivation.calculate(dark, overrides)
                for name in v.names() {
                    let c = try #require(v[name])
                    for x in [c.r, c.g, c.b, c.h, c.s, c.l, c.a] { mix(x) }
                }
            }
        }
        #expect(String(hash, radix: 16) == Self.bitHash)
    }

    private static let bitCases: [[(String, String)]] = [
        [],
        [("primaryColor", "#4f46e5"), ("background", "#0b1020"), ("mainBkg", "hsl(250, 30%, 15%)")],
        [("primaryColor", "hsl(-300, 80%, 50%)"), ("secondaryColor", "rgba(12.5, 200, 3, 0.37)"), ("tertiaryColor", "hsl(0.3turn, 45.5%, 61.25%)")],
        [("primaryTextColor", "rgb(33.3%, 66.7%, 99.9%)"), ("noteBkgColor", "#abcd"), ("cScale4", "hsla(359.99999999999, 100%, 50%, 0.5)")],
    ]
    private static let bitHash = "c29634c489db5a07"
}
