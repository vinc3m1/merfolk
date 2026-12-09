// The entity relationship diagram's settings: internal. Port changes line by line to ErConfig.kt.
//
// Mermaid 12.2.0's `er:` config (schemas/config.schema.yaml, ErDiagramConfig) as its ER renderer
// reads it: `erRenderer-unified.ts` (`nodeSpacing`, `rankSpacing`, `titleTopMargin`, `useMaxWidth`) and
// the `erBox` shape (rendering-elements/shapes/erBox.ts: `diagramPadding`, `entityPadding`,
// `minEntityWidth`). Its other keys (`layoutDirection`, `minEntityHeight`, `stroke`, `fill`,
// `fontSize`) were read by the old ER renderer, which 12.2.0 no longer uses.

/// The `er:` object of the frontmatter `config:` and of directives (where Mermaid moves a directive's
/// top-level `config`, the detected id `er` being a config key): the paddings and minimum width of an
/// entity box and the layout's spacing, numbers from 0 (the spacing up to 2,000, as for class
/// diagrams). erBox does arithmetic on the paddings and the minimum width, so text and booleans are read
/// as JavaScript's `Number()` reads them (`"30"` is 30, `true` is 1); the spacing takes numbers only.
/// What merfolk does not draw, and the keys Mermaid 12.2.0 does not read, are `MF2008`.
final class ErConfigSection: ConfigSection {
    /// Mermaid's `nodeSpacing` and `rankSpacing`, at most: as flowcharts and class diagrams take them.
    private static let maxSpacing = 2000.0

    override var key: String { "er" }
    override var directiveConfigKey: String { "er" }

    private var diagramPadding: Double?
    private var entityPadding: Double?
    private var minEntityWidth: Double?
    private var nodeSpacing: Double?
    private var rankSpacing: Double?

    override func clear() {
        diagramPadding = nil
        entityPadding = nil
        minEntityWidth = nil
        nodeSpacing = nil
        rankSpacing = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "diagramPadding": diagramPadding = nil
                case "entityPadding": entityPadding = nil
                case "minEntityWidth": minEntityWidth = nil
                case "nodeSpacing": nodeSpacing = nil
                case "rankSpacing": rankSpacing = nil
                default: break
                }
                continue
            }
            switch key {
            case "diagramPadding", "entityPadding", "minEntityWidth", "nodeSpacing", "rankSpacing":
                let max: Double
                switch key {
                case "minEntityWidth": max = ConfigLimits.maxExtent
                case "nodeSpacing", "rankSpacing": max = ErConfigSection.maxSpacing
                default: max = ConfigLimits.maxGap
                }
                guard let d = reader.clamped("er." + key, key == "nodeSpacing" || key == "rankSpacing" ? v : asNumber(v), 0.0, max) else {
                    reader.ignoredValue("er." + key, "it is not a number", v.start, v.end)
                    continue
                }
                switch key {
                case "diagramPadding": diagramPadding = d
                case "entityPadding": entityPadding = d
                case "minEntityWidth": minEntityWidth = d
                case "nodeSpacing": nodeSpacing = d
                default: rankSpacing = d
                }
            case "titleTopMargin": reader.ignoredKey("er." + key, "merfolk does not draw the title of an entity relationship diagram", ks, ke)
            case "useMaxWidth": reader.ignoredKey("er." + key, "the views fit the diagram to their width", ks, ke)
            case "theme", "look": reader.ignoredKey("er." + key, "merfolk draws one look, in light or dark", ks, ke)
            case "layoutDirection", "minEntityHeight", "stroke", "fill", "fontSize", "useWidth":
                reader.ignoredKey("er." + key, "Mermaid 12.2.0 does not use it either", ks, ke)
            default: reader.ignored("er." + key, ks, ke)
            }
        }
    }

    /// `v` as erBox's arithmetic reads it (`PADDING *= 1.25`, `labelPaddingX * 2`, the comparison with
    /// `minEntityWidth`): text and booleans become JavaScript's `Number()` of them, a number with the
    /// same range in the source; anything else, or text that is not a number, is `v` unchanged, which
    /// `ConfigReader.clamped` turns away.
    private func asNumber(_ v: ConfigValue) -> ConfigValue {
        let d: Double
        switch v.kind {
        case ConfigValue.string: d = JsNumber.parse(v.text)
        case ConfigValue.bool: d = utf16String(v.text) == "true" ? 1.0 : 0.0
        default: return v
        }
        if d.isNaN { return v }
        return ConfigValue(ConfigValue.number, JsNumber.string(d), v.start, v.end)
    }

    /// The settings read, Mermaid's defaults where the source sets none.
    func settings() -> ErSettings {
        if diagramPadding == nil && entityPadding == nil && minEntityWidth == nil && nodeSpacing == nil && rankSpacing == nil {
            return ErSettings.standard
        }
        let d = ErSettings.standard
        return ErSettings(
            diagramPadding: diagramPadding ?? d.diagramPadding, entityPadding: entityPadding ?? d.entityPadding,
            minEntityWidth: minEntityWidth ?? d.minEntityWidth, nodeSpacing: nodeSpacing, rankSpacing: rankSpacing
        )
    }
}
