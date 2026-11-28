// The C4 diagram's settings: internal. Port changes line by line to C4Config.kt.
//
// Mermaid 12.2.0's `c4:` config (schemas/config.schema.yaml, C4DiagramConfig) as its C4 renderer and
// shapes read it, and the top-level `wrap`, which its database records on every element, boundary
// and relationship (`setWrap` in the diagram's init). The per-type colours are c4ShapeAdapter.ts's
// `elementCssStyles`: `<type>_bg_color` and `<type>_border_color` for each of its C4_ELEMENT_TYPES.

/// The `c4:` object of the frontmatter `config:` and of directives (where Mermaid moves a directive's
/// top-level `config`, the detected id `c4` being a config key): the margins, paddings and sizes the
/// layout uses, `wrap`, and the per-type colours (`person_bg_color`, `external_system_border_color`, …)
/// read as CSS colours. The fonts are the host's; a colour merfolk cannot read and anything else are
/// `MF2008`.
final class C4ConfigSection: ConfigSection {
    override var key: String { "c4" }
    override var directiveConfigKey: String { "c4" }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var numbers: [String: Double] = [:] // lookup only, never iterated
    private var wrap: Bool?

    /// The per-type colours by `C4Settings.colorSlot`.
    private var colors = [Rgba?](repeating: nil, count: 2 * C4Settings.elementTypes.count)

    /// The top-level `wrap` as written (a boolean, number or string), or nil.
    private var topWrap: C4Value?
    private var wrapDirectives = 0
    private var anyWrapDirective = false

    override func clear() {
        numbers.removeAll()
        wrap = nil
        for k in colors.indices { colors[k] = nil }
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if clearOnNull {
                    numbers[key] = nil
                    if key == "wrap" { wrap = nil }
                    let slot = C4Settings.colorSlot(key)
                    if slot >= 0 && slot < colors.count { colors[slot] = nil }
                }
                continue
            }
            let slot = C4Settings.colorSlot(key)
            if slot >= 0 && slot < colors.count {
                // elementCssStyles writes the value into the element's style: a CSS colour.
                let c = v.kind == ConfigValue.string ? ThemeColor.parseOverride(utf16String(v.text))?.toRgba() : nil
                if let c {
                    colors[slot] = c
                } else {
                    reader.ignoredValue("c4." + key, "it is not a colour merfolk can read", ks, ke)
                }
                continue
            }
            switch key {
            case "diagramMarginX", "diagramMarginY", "c4ShapeMargin", "c4ShapePadding", "width", "height", "nextLinePaddingX":
                // A shape's width and height up to 10,000, margins and paddings up to 1,000.
                if let d = reader.clamped("c4." + key, v, 0.0, key == "width" || key == "height" ? ConfigLimits.maxExtent : ConfigLimits.maxGap) {
                    numbers[key] = d
                } else {
                    reader.ignored("c4." + key, ks, ke)
                }
            case "wrap":
                // c4LabelHelper's `config.c4?.wrap ?? true`, tested for truthiness.
                wrap = v.truthy()
            default:
                if key.utf16HasSuffix("FontSize") || key.utf16HasSuffix("FontFamily") || key.utf16HasSuffix("FontWeight") {
                    reader.add(ConfigReader.Problem(
                        code: .ignoredConfig, severity: .info, message: "The config key 'c4.\(key)' is ignored: the host sets the font",
                        start: ks, end: ke
                    ))
                } else {
                    reader.ignored("c4." + key, ks, ke)
                }
            }
        }
    }

    override func readTopLevel(_ key: String, _ value: ConfigValue, _ reader: ConfigReader) -> Bool {
        if key != "wrap" { return false }
        switch value.kind {
        case ConfigValue.bool: topWrap = C4Value.bool(value.text == Array("true".utf16))
        case ConfigValue.number: topWrap = C4Value.number(JsNumber.parse(utf16String(value.text)))
        case ConfigValue.string: topWrap = C4Value.str(utf16String(value.text))
        default: topWrap = nil
        }
        return true
    }

    override func readDirective(_ type: String, _ start: Int, _ end: Int, _ reader: ConfigReader) -> Bool {
        if !C4ConfigSection.contains(Array(type.utf16), Array("wrap".utf16)) { return false }
        wrapDirectives += 1
        if type == "wrap" { anyWrapDirective = true }
        return true
    }

    /// True when `units` holds `part`.
    private static func contains(_ units: [UInt16], _ part: [UInt16]) -> Bool {
        if part.isEmpty { return true }
        if units.count < part.count { return false }
        for start in 0...(units.count - part.count) where Array(units[start..<(start + part.count)]) == part { return true }
        return false
    }

    /// What the database's autoWrap() gives, the top-level `wrap` (nil when unset): `%%{wrap}%%` makes
    /// it true, as for sequence diagrams.
    func wrapValue() -> C4Value? {
        if wrapDirectives == 1 && anyWrapDirective { return C4Value.bool(true) }
        if wrapDirectives > 1 { return anyWrapDirective ? C4Value.bool(true) : topWrap }
        return topWrap
    }

    func settings() -> C4Settings {
        let d = C4Settings.standard
        return C4Settings(
            diagramMarginX: numbers["diagramMarginX"] ?? d.diagramMarginX,
            diagramMarginY: numbers["diagramMarginY"] ?? d.diagramMarginY,
            shapeMargin: numbers["c4ShapeMargin"] ?? d.shapeMargin,
            shapePadding: numbers["c4ShapePadding"] ?? d.shapePadding,
            width: numbers["width"] ?? d.width,
            height: numbers["height"] ?? d.height,
            nextLinePaddingX: numbers["nextLinePaddingX"] ?? d.nextLinePaddingX,
            wrap: wrap ?? d.wrap,
            colors: colors.contains(where: { $0 != nil }) ? colors : []
        )
    }
}
