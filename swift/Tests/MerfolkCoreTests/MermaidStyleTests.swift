// The style values in the core: host colours (precedence level 2) resolved per scheme, the presets,
// tokens and the open values, with no platform, so on Linux too. Mirrors merfolk-core's
// MermaidStyleTest.kt.
import Testing
@_spi(Preview) @testable import MerfolkCore

struct MermaidStyleTests {
    private func hex(_ style: MermaidStyle, _ dark: Bool, _ token: String) -> String? {
        style.palette(dark: dark).color(token)?.hex()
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

    @Test func stylesAreValues() {
        var style = MermaidStyle()
        style.fontSize = 16
        style.colorScheme = .dark
        #expect(style == MermaidStyle(colorScheme: .dark, fontSize: 16))
        #expect(style.hashValue == MermaidStyle(colorScheme: .dark, fontSize: 16).hashValue)
        #expect(style != MermaidStyle())
        #expect(MermaidColor(argb: 1) == MermaidColor(lightARGB: 1, darkARGB: 1))
        // Only the font and its size change the layout.
        #expect(style.changesLayout(from: MermaidStyle()))
        #expect(!MermaidStyle(colorScheme: .dark, drawBackground: false).changesLayout(from: MermaidStyle()))
    }

    @Test func paletteSlotsAreIndexedTokens() {
        #expect(MermaidToken.borderColor(slot: 3).rawValue == "borderColorArray[3]")
        #expect(MermaidToken.clusterFill(slot: 11).rawValue == "bkgColorArray[11]")
    }

    @Test func theStylePresetsAreTheThreeSchemes() {
        #expect(MermaidStyle.automatic == MermaidStyle())
        #expect(MermaidStyle.light == MermaidStyle(colorScheme: .light))
        #expect(MermaidStyle.dark == MermaidStyle(colorScheme: .dark))
    }

    @Test func aTokenIsItsName() {
        #expect(MermaidToken("primaryColor") == .primaryColor)
        #expect(MermaidToken(rawValue: "primaryColor") == .primaryColor)
        #expect(MermaidToken.primaryColor != .primaryTextColor)
        // A token made from its name keys the same colour as the constant.
        let style = MermaidStyle(colors: [MermaidToken("mainBkg"): MermaidColor(argb: 0xffff_0000)])
        #expect(hex(style, false, "mainBkg") == "#ff0000ff")
    }

    @Test func aNamedFontIsItsNameAndItsKeyCarriesTheLength() {
        #expect(MermaidFont.named("Inter") == .named("Inter"))
        #expect(MermaidFont.named("Inter") != .system)
        #expect(MermaidFont.system.key == "system")
        #expect(MermaidFont.named("Inter").key == "named:5:Inter")
        // A name that, spliced in as it was, would read as more of the fingerprint.
        #expect(MermaidFont.named("Inter;fontScale=2.0").key == "named:19:Inter;fontScale=2.0")
    }

    @Test func fitsAndAdaptationsAreOpenValues() {
        #expect(MermaidFit.width.id == "width")
        #expect(MermaidFit.readable.description == "readable")
        #expect(MermaidFit.contain.id == "contain")
        #expect(MermaidFit.width != .readable)
        #expect([MermaidAdaptation.adaptive, .asAuthored, .transcript].map(\.id) == ["adaptive", "asAuthored", "transcript"])
        #expect(MermaidAdaptation.asAuthored.description == "asAuthored")
        // A `switch` over one keeps a default branch, so a later constant breaks no host.
        let label: String
        switch MermaidAdaptation.transcript {
        case .adaptive: label = "adapt"
        case .asAuthored: label = "as authored"
        default: label = "other"
        }
        #expect(label == "other")
    }

    @Test func theZoomPresetsAreAndroids() {
        #expect(MermaidZoom.inline == MermaidZoom())
        #expect(MermaidZoom() == MermaidZoom(fit: .readable, minTextSize: 11, gestures: .panAndZoom, pan: .oneFinger, doubleTap: true, maxScale: 4))
        #expect(MermaidZoom.fixed == MermaidZoom(fit: .width, gestures: .none, doubleTap: false))
        #expect(MermaidZoom.viewer == MermaidZoom(fit: .contain))
        #expect(MermaidZoom.viewer.gestures == .panAndZoom && MermaidZoom.viewer.doubleTap)
        #expect(MermaidZoom.defaultMinTextSize == 11)
        #expect(MermaidZoom.defaultMaxScale == 4)
        #expect(MermaidZoom.containMaxScale == 2)
        var zoom = MermaidZoom.viewer
        zoom.maxScale = 3
        #expect(zoom != .viewer && zoom.fit == .contain)
        zoom = .inline
        zoom.gestures = .pan
        #expect(zoom != .inline)
        zoom.gestures = .panAndZoom
        zoom.doubleTap = false
        #expect(zoom != .inline)
        zoom = .inline
        zoom.pan = .twoFingers
        #expect(zoom != .inline && zoom.hashValue != MermaidZoom.inline.hashValue)
        // Every preset pans with one finger.
        #expect([MermaidZoom.inline, .fixed, .viewer].allSatisfy { $0.pan == .oneFinger })
    }

    @Test func theAccessibilityModes() {
        #expect([MermaidAccessibility.elements, .summary].map(\.id) == ["elements", "summary"])
        #expect(MermaidAccessibility.summary.description == "summary")
        #expect(MermaidAccessibility.elements != .summary)
    }

    @Test func theGesturesAndWhatEachLetsTheViewsDo() {
        #expect([MermaidGestures.none, .pan, .panAndZoom].map(\.id) == ["none", "pan", "panAndZoom"])
        #expect(MermaidGestures.pan.description == "pan")
        let inline = MermaidZoom.inline
        var pan = inline
        pan.gestures = .pan
        var none = inline
        none.gestures = .none
        // Narrower gestures or a new fit return to the initial fit; wider ones and other fields do not.
        #expect(pan.returnsToFit(from: inline))
        #expect(none.returnsToFit(from: pan))
        #expect(!inline.returnsToFit(from: none))
        #expect(!pan.returnsToFit(from: none))
        var width = inline
        width.fit = .width
        #expect(width.returnsToFit(from: inline))
        var other = inline
        other.doubleTap = false
        other.maxScale = 2
        #expect(!other.returnsToFit(from: inline))
        #expect(inline.pans && inline.zooms && inline.doubleTapZooms)
        #expect(!other.doubleTapZooms)
        #expect(pan.pans && !pan.zooms && !pan.doubleTapZooms)
        #expect(!MermaidZoom.fixed.pans && !MermaidZoom.fixed.zooms && !MermaidZoom.fixed.doubleTapZooms)
        // The two-finger pan: only where something pans, and no narrowing either way.
        #expect([MermaidPan.oneFinger, .twoFingers].map(\.id) == ["oneFinger", "twoFingers"])
        #expect(MermaidPan.twoFingers.description == "twoFingers")
        var two = inline
        two.pan = .twoFingers
        #expect(two.twoFingerPan && two.zooms && two.doubleTapZooms && !inline.twoFingerPan)
        two.gestures = .pan
        #expect(two.twoFingerPan)
        two.gestures = .none
        #expect(!two.twoFingerPan)
        two.gestures = .panAndZoom
        #expect(!two.returnsToFit(from: inline) && !inline.returnsToFit(from: two))
    }

    @Test func optionsHoldTheClockAsPlainValues() {
        var options = MermaidOptions(now: 1_715_862_896_789, timeZoneID: "Europe/Berlin")
        #expect(options == MermaidOptions(adaptation: .adaptive, now: 1_715_862_896_789, timeZoneID: "Europe/Berlin"))
        #expect(options.hashValue == MermaidOptions(now: 1_715_862_896_789, timeZoneID: "Europe/Berlin").hashValue)
        // The zone is part of the value; nil (the default) is the device's zone when the view renders.
        #expect(options != MermaidOptions(now: 1_715_862_896_789))
        #expect(MermaidOptions().timeZoneID == nil)
        #expect(MermaidOptions().now == nil)
        options.adaptation = .transcript
        options.now = nil
        #expect(options == MermaidOptions(adaptation: .transcript, timeZoneID: "Europe/Berlin"))
    }
}
