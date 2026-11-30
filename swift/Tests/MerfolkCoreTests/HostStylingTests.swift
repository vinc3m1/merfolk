import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../HostStylingTest.kt: the source
// filter, the contrast floor, the token list and the style's high-contrast palettes. The scenes under
// each policy are in the conformance corpus (fixtures/host-style).
struct HostStylingTests {
    private let white = Rgba(255, 255, 255, 255)
    private let black = Rgba(0, 0, 0, 255)

    @Test func contrastRatiosAreWcags() {
        #expect(abs(ContrastFloor.ratio(white, black) - 21.0) < 1e-9)
        #expect(abs(ContrastFloor.ratio(white, white) - 1.0) < 1e-9)
        // #767676 is the lightest grey that reaches 4.5:1 on white; #777777 falls just short.
        #expect(ContrastFloor.ratio(Rgba(0x76, 0x76, 0x76, 255), white) >= 4.5)
        #expect(ContrastFloor.ratio(Rgba(0x77, 0x77, 0x77, 255), white) < 4.5)
        #expect(ContrastFloor.ratio(white, Rgba(0x33, 0x33, 0x33, 255)) == ContrastFloor.ratio(Rgba(0x33, 0x33, 0x33, 255), white))
    }

    @Test func theFloorMovesAColourTowardBlackOrWhiteUntilItPasses() {
        // White on white: toward black, in 5% steps, to the first that reaches 4.5:1.
        let lifted = ContrastFloor.raise(white, white, ContrastFloor.textRatio)
        #expect(lifted == Rgba(0x73, 0x73, 0x73, 255))
        #expect(ContrastFloor.ratio(lifted, white) >= 4.5)
        // A colour that passes is kept as it is.
        #expect(ContrastFloor.raise(black, white, ContrastFloor.textRatio) == black)
        // Dark text on a dark fill goes toward white.
        let navy = Rgba(0x08, 0x42, 0x7b, 255)
        let up = ContrastFloor.raise(navy, navy, ContrastFloor.textRatio)
        #expect(ContrastFloor.luminance(up) > ContrastFloor.luminance(navy))
        #expect(ContrastFloor.ratio(up, navy) >= 4.5)
        // Transparent text becomes opaque enough to read.
        let clear = ContrastFloor.raise(Rgba(0, 0, 0, 0), white, ContrastFloor.textRatio)
        #expect(clear.alpha > 0)
        #expect(ContrastFloor.ratio(ContrastFloor.over(clear, white), white) >= 4.5)
        // On mid grey black falls short of 4.5:1 from the dark side, so it turns to white.
        let grey = Rgba(0x70, 0x70, 0x70, 255)
        let g = ContrastFloor.raise(Rgba(0x60, 0x60, 0x60, 255), grey, ContrastFloor.textRatio)
        #expect(ContrastFloor.ratio(g, grey) >= 4.5)
    }

    @Test func theFloorLiftsTextOnItsBackdropAndStrokesOnTheBackground() {
        let ops: [DrawOp] = [
            .group(DrawOp.Group("node:A", [
                .rect(DrawOp.Rect(0.0, 0.0, 100.0, 40.0, 0.0, .literal(white), Stroke(.literal(white), 2.0, []))),
                .text(DrawOp.Text("A", 14.0, 400, .literal(white), Box(40.0, 10.0, 20.0, 20.0), [])),
            ])),
            // Outside any fill: measured against the background.
            .text(DrawOp.Text("B", 14.0, 400, .token(Tokens.nodeTextColor), Box(200.0, 10.0, 20.0, 20.0), [])),
            // Not floored: no paint, no width.
            .path(DrawOp.Path([.moveTo(x: 0.0, y: 50.0), .lineTo(x: 9.0, y: 50.0)], nil, Stroke(.literal(Rgba(255, 255, 255, 0)), 2.0, []))),
            .path(DrawOp.Path([.moveTo(x: 0.0, y: 60.0), .lineTo(x: 9.0, y: 60.0)], nil, Stroke(.literal(white), 0.0, []))),
        ]
        let painted = ContrastFloor.paint(ops, Theme.neoLite.light, dark: false)
        #expect(painted.count == 10)
        #expect(painted[0] == nil) // a fill is never changed
        #expect(painted[1] == Rgba(0x8d, 0x8d, 0x8d, 255)) // the white outline, to 3:1 on white
        #expect(painted[2] == Rgba(0x73, 0x73, 0x73, 255)) // white text on its white node
        #expect(painted[4] == nil) // nodeTextColor on the background passes
        #expect(painted[7] == nil)
        #expect(painted[9] == nil)
        // In dark, the white outline passes on #333; the text still sits on its white fill.
        let dark = ContrastFloor.paint(ops, Theme.neoLite.dark, dark: true)
        #expect(dark[1] == nil)
        #expect(dark[2] == Rgba(0x73, 0x73, 0x73, 255))
    }

    @Test func theFilterKeepsWhatEachPolicyAllows() {
        let range = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        let vars = [
            ThemeVariable(name: "primaryColor", value: "#ff0000", range: range), ThemeVariable(name: "pieSectionTextSize", value: "1px", range: range),
            ThemeVariable(name: "pieOpacity", value: "0", range: range),
        ]
        #expect(SourceFilter.all.variables(vars) == vars)
        #expect(SourceFilter.of(.all, 0.0) == SourceFilter.all)
        #expect(SourceFilter.of(.themeFromHost, 0.0).variables(vars).map(\.name) == ["pieSectionTextSize"])
        #expect(SourceFilter.of(.colorsFromHost, 0.0).variables(vars).map(\.name) == ["pieSectionTextSize"])
        #expect(SourceFilter.of(.none, 0.0).variables(vars).isEmpty)
        let floored = SourceFilter.of(.all, 11.0).variables(vars)
        #expect(floored.map(\.value) == ["#ff0000", "11px", "0"])
        #expect(SourceFilter.of(.all, 12.5).variables(vars)[1].value == "12.5px")

        let style = ResolvedStyle(fill: white, stroke: black, strokeWidth: 4.0, color: white, fontWeight: 700, fontSize: 1.0)
        #expect(SourceFilter.all.style(style) == style)
        #expect(SourceFilter.of(.themeFromHost, 0.0).style(style) == style)
        let noColors = SourceFilter.of(.colorsFromHost, 11.0).style(style)
        #expect(noColors.fill == nil)
        #expect(noColors.stroke == nil)
        #expect(noColors.color == nil)
        #expect(noColors.strokeWidth == 4.0)
        #expect(noColors.fontWeight == 700)
        #expect(noColors.fontSize == 11.0)
        #expect(SourceFilter.of(.none, 0.0).style(style) == ResolvedStyle.none)
        #expect(SourceFilter.of(.themeFromHost, 0.0).color(white) == white)
        #expect(SourceFilter.of(.colorsFromHost, 0.0).color(white) == nil)
    }

    @Test func theStylesThemeCarriesTheFilter() {
        #expect(MermaidStyle().theme() == Theme.neoLite)
        let theme = MermaidStyle(sourceStyles: .none, minFontSize: 11.0).theme()
        #expect(theme.sources == SourceFilter.of(.none, 11.0))
        #expect(theme.metrics.fontSize == 14.0)
        var none = MermaidStyle()
        none.sourceStyles = .none
        #expect(none.changesLayout(from: MermaidStyle()))
        var floor = MermaidStyle()
        floor.minFontSize = 11.0
        #expect(floor.changesLayout(from: MermaidStyle()))
        var high = MermaidStyle()
        high.contrast = .high
        #expect(!high.changesLayout(from: MermaidStyle()))
        #expect(MermaidStyle().isHighContrast(true))
        #expect(!MermaidStyle().isHighContrast(false))
        #expect(MermaidStyle(contrast: .high).isHighContrast(false))
        #expect(!MermaidStyle(contrast: .standard).isHighContrast(true))
    }

    @Test func highContrastColoursPickTheirOwnPalettes() {
        let style = MermaidStyle(colors: [
            .nodeBorder: MermaidColor(lightARGB: 0xff11_1111, darkARGB: 0xff22_2222, lightHighContrastARGB: 0xff00_0000, darkHighContrastARGB: 0xffff_ffff),
        ])
        #expect(style.palette(dark: false).color(Tokens.nodeBorder)?.hex() == "#111111ff")
        #expect(style.palette(dark: true).color(Tokens.nodeBorder)?.hex() == "#222222ff")
        #expect(style.palette(dark: false, high: true).color(Tokens.nodeBorder)?.hex() == "#000000ff")
        #expect(style.palette(dark: true, high: true).color(Tokens.nodeBorder)?.hex() == "#ffffffff")
        // Without variants the high-contrast palettes are the plain ones.
        let plain = MermaidStyle(colors: [.nodeBorder: MermaidColor(argb: 0xff11_1111)])
        #expect(plain.palette(dark: false) == plain.palette(dark: false, high: true))
        #expect(MermaidColor(lightARGB: 1, darkARGB: 2) == MermaidColor(lightARGB: 1, darkARGB: 2, lightHighContrastARGB: 1, darkHighContrastARGB: 2))
        #expect(MermaidColor(lightARGB: 1, darkARGB: 2) != MermaidColor(lightARGB: 1, darkARGB: 2, lightHighContrastARGB: 3, darkHighContrastARGB: 2))
    }

    @Test func tokensNoFamilyReadsAreFound() {
        #expect(ThemeTokens.isRead("mainBkg"))
        #expect(ThemeTokens.isRead("primaryColor")) // pie slices and more derive from it
        #expect(ThemeTokens.isRead("actorBkg")) // a dark participant's fill
        #expect(!ThemeTokens.isRead("git0")) // the redux theme colours branches from borderColorArray
        #expect(!ThemeTokens.isRead("nodeBorderColor"))
        #expect(!ThemeTokens.isRead("pieStrokeWidth")) // a size, not a colour
        let style = MermaidStyle(colors: [MermaidToken("git0"): MermaidColor(argb: 0), .mainBkg: MermaidColor(argb: 0), MermaidToken("nodeBkg"): MermaidColor(argb: 0)])
        #expect(style.unreadTokens() == [MermaidToken("git0"), MermaidToken("nodeBkg")])
        for t in [MermaidToken.actorBorder, .noteBkgColor, .taskBkgColor, .pie(1), .gitBranch(0)] {
            #expect(ThemeTokens.isRead(t.rawValue), "\(t.rawValue)")
        }
    }

    @Test func everyTokenTheCorpusDrawsWithIsListed() throws {
        let fixtures = ConformanceTests.conformanceDir().appendingPathComponent("fixtures")
        let drawn = Set(ThemeTokens.drawn)
        var missing = Set<String>()
        let files = FileManager.default.enumerator(at: fixtures, includingPropertiesForKeys: nil)
        while let url = files?.nextObject() as? URL {
            let name = url.lastPathComponent
            if name != "scene.json" && name != "adapt.json" && name != "styled.json" { continue }
            collect(try Json.parse(Fixtures.readText(url)), drawn, &missing)
        }
        #expect(missing.isEmpty, "\(missing.sorted())")
    }

    /// Every palette token in `value` (any `palettes` object's schemes) that `drawn` lacks, into `missing`.
    private func collect(_ value: JsonValue, _ drawn: Set<String>, _ missing: inout Set<String>) {
        switch value {
        case .object(let members):
            if case .object(let schemes)? = members["palettes"] {
                for (_, scheme) in schemes {
                    guard case .object(let tokens) = scheme else { continue }
                    for name in tokens.keys where !drawn.contains(name) { missing.insert(name) }
                }
            }
            for (_, v) in members { collect(v, drawn, &missing) }
        case .array(let items):
            for v in items { collect(v, drawn, &missing) }
        default:
            break
        }
    }
}
