import Foundation
@_spi(Preview) @testable import MerfolkCore

// The `styled` stage (conformance/README.md): `source.mmd` drawn under each host style of `host.json`
// (docs/design/2026-11-30-host-styling.md): the scene built under the style's source policy and text
// floor, and the colours the contrast floor paints its ops with, light and dark. Port changes line by
// line to kotlin/merfolk-core/src/test/.../conformance/StyledStage.kt.

enum StyledStage {
    static let stage = "styled"

    private static let policies: [MermaidSourceStyles] = [.all, .themeFromHost, .colorsFromHost, .none]

    static func json(_ fixture: Fixtures.Fixture) throws -> JsonValue {
        guard let model = try Fixtures.parseSource(fixture).lenient.model else { throw JsonError("source.mmd has no model") }
        guard case .array(let cases) = try Json.parse(Fixtures.readText(fixture.dir.appendingPathComponent("host.json"))) else {
            throw JsonError("host.json is not an array")
        }
        if cases.isEmpty { throw JsonError("host.json has no cases") }
        var out: [JsonValue] = []
        for c in cases {
            guard case .object(let members) = c else { throw JsonError("host.json: a case is not an object") }
            let style = try style(members)
            let result = Merfolk(limits: fixture.limits).scene(model, TestTextMeasurer(), style.theme(), now: fixture.now)
            guard let scene = result.scene else { throw JsonError("no scene: \(result.diagnostics)") }
            out.append(.object([
                "case": c,
                "scene": try SceneJson.scene(scene),
                "floor": .object(["light": floor(style, scene, false), "dark": floor(style, scene, true)]),
            ]))
        }
        return .array(out)
    }

    /// A case's style: `sourceStyles` (an id, default `all`), `minFontSize` (default 0) and `colors` ({token: "#rrggbb[aa]"}).
    private static func style(_ members: [String: JsonValue]) throws -> MermaidStyle {
        for key in members.keys where key != "sourceStyles" && key != "minFontSize" && key != "colors" {
            throw JsonError("host.json: unknown key \(key)")
        }
        var id = "all"
        if case .string(let s)? = members["sourceStyles"] { id = s }
        guard let styles = policies.first(where: { $0.id == id }) else { throw JsonError("host.json: unknown sourceStyles \(id)") }
        var floor = 0.0
        if case .number(let token)? = members["minFontSize"] { floor = Double(token) ?? 0.0 }
        var colors: [MermaidToken: MermaidColor] = [:]
        if let given = members["colors"] {
            guard case .object(let obj) = given else { throw JsonError("host.json: colors must be an object") }
            for (name, value) in obj {
                guard case .string(let text) = value else { throw JsonError("host.json: colors.\(name) must be a string") }
                guard let rgba = ThemeColor.parseOverride(text)?.toRgba() else { throw JsonError("host.json: colors.\(name) is not a colour") }
                // parity: 8-bit channels into a UInt32, no Double involved
                let argb = UInt32(rgba.alpha) << 24 | UInt32(rgba.red) << 16 | UInt32(rgba.green) << 8 | UInt32(rgba.blue)
                colors[MermaidToken(name)] = MermaidColor(argb: argb)
            }
        }
        return MermaidStyle(colors: colors, sourceStyles: styles, minFontSize: floor)
    }

    /// The floor's colours for `scene`'s ops under `style`, dark or light: `{"op", "color"}` for a text, `{"op", "stroke"}` for a shape, only where it changes one.
    private static func floor(_ style: MermaidStyle, _ scene: Scene, _ dark: Bool) -> JsonValue {
        let palette = style.palette(dark: dark, high: true, scene: scene)
        let painted = ContrastFloor.paint(scene.ops, palette, dark: dark)
        var out: [JsonValue] = []
        var i = 0
        while i * 2 < painted.count {
            let color = painted[i * 2]
            let stroke = painted[i * 2 + 1]
            if color != nil || stroke != nil {
                var entry: [String: JsonValue] = ["op": Json.integer(i)]
                if let color { entry["color"] = .string(color.hex()) }
                if let stroke { entry["stroke"] = .string(stroke.hex()) }
                out.append(.object(entry))
            }
            i += 1
        }
        return .array(out)
    }
}
