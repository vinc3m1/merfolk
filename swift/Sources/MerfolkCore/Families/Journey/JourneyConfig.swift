// The user journey's settings: internal. Port changes line by line to JourneyConfig.kt.
//
// Mermaid 12.2.0's `journey:` config (schemas/config.schema.yaml, JourneyDiagramConfig) as its journey
// renderer reads it (diagrams/user-journey/journeyRenderer.ts and svgDraw.js): the margins, the task
// boxes' size and spacing, the legend's wrapping width and text margin, the title's colour and size,
// and where task and section names go (`textPlacement`, with `taskFontSize`). `actorColours`,
// `sectionFills` and `sectionColours` are not Mermaid config keys, so its sanitizer drops them before
// the renderer sees them (ConfigReader reports them); the sequence diagram's keys the schema shares
// (`boxMargin`, `noteMargin`, `messageMargin`, `messageAlign`, `bottomMarginAdj`, `rightAngles`,
// `activationWidth`) change nothing in a journey.

/// The `journey:` object of the frontmatter `config:` and of directives (where Mermaid moves a
/// directive's top-level `config`, the detected id `journey` being a config key). Numbers are taken
/// from 0 (a task's width from 1), sizes up to 10,000 and margins up to 1,000; the font sizes as a
/// number or a CSS size in `px`, `em` or `ex` (`JourneySettings`). The fonts are the host's; what
/// merfolk does not draw, and the keys that change nothing in a journey, are `MF2008`.
final class JourneyConfigSection: ConfigSection {
    override var key: String { "journey" }
    override var directiveConfigKey: String { "journey" }

    private var diagramMarginX: Double?
    private var diagramMarginY: Double?
    private var leftMargin: Double?
    private var maxLabelWidth: Double?
    private var width: Double?
    private var height: Double?
    private var boxTextMargin: Double?
    private var taskMargin: Double?
    private var taskFontSize: Double?
    private var textPlacement: String?
    private var titleFontSize: Double?
    private var titleColor: Rgba?
    private var titleColorSet = false

    override func clear() {
        diagramMarginX = nil
        diagramMarginY = nil
        leftMargin = nil
        maxLabelWidth = nil
        width = nil
        height = nil
        boxTextMargin = nil
        taskMargin = nil
        taskFontSize = nil
        textPlacement = nil
        titleFontSize = nil
        titleColor = nil
        titleColorSet = false
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if clearOnNull { set(key, nil) }
                continue
            }
            switch key {
            case "diagramMarginX", "diagramMarginY", "boxTextMargin", "taskMargin", "leftMargin", "maxLabelWidth", "width", "height":
                // A task's width from 1 (its name wraps there); sizes up to 10,000, margins up to 1,000.
                let min = key == "width" ? 1.0 : 0.0
                let max: Double
                switch key {
                case "leftMargin", "maxLabelWidth", "width", "height": max = ConfigLimits.maxExtent
                default: max = ConfigLimits.maxGap
                }
                if let d = reader.clamped("journey." + key, v, min, max) {
                    set(key, d)
                } else {
                    reader.ignoredValue("journey." + key, "it is not a number", v.start, v.end)
                }
            case "taskFontSize", "titleFontSize":
                if let d = fontSize("journey." + key, v, reader) { set(key, d) }
            case "titleColor":
                // The title's `fill`: an empty string (the default) or a colour SVG cannot read leaves it
                // the text colour, as in Mermaid.
                let empty = v.kind == ConfigValue.string && MermaidLexing.jsTrim(v.text).isEmpty
                let c = v.kind == ConfigValue.string && !empty ? ThemeColor.parseOverride(utf16String(v.text))?.toRgba() : nil
                if c == nil && !empty {
                    reader.ignoredValue(
                        "journey." + key, "it is not a colour merfolk can read, so the title is drawn in the text colour, as in Mermaid", v.start, v.end
                    )
                }
                titleColor = c
                titleColorSet = true
            case "textPlacement":
                // svgDraw's `textPlacement === 'fo' ? byFo : textPlacement === 'old' ? byText : byTspan`:
                // any other value, of any type, is `tspan`.
                let text = utf16String(v.text)
                textPlacement = v.kind == ConfigValue.string && (text == JourneySettings.fo || text == JourneySettings.old) ? text : JourneySettings.tspan
            case "taskFontFamily", "titleFontFamily": reader.ignoredKey("journey." + key, "the host sets the font", ks, ke)
            case "useMaxWidth": reader.ignoredKey("journey." + key, "the views fit the diagram to their width", ks, ke)
            case "theme", "look": reader.ignoredKey("journey." + key, "merfolk draws one look, in light or dark", ks, ke)
            case "boxMargin", "noteMargin", "messageMargin", "messageAlign", "bottomMarginAdj", "rightAngles", "activationWidth", "useWidth":
                reader.ignoredKey("journey." + key, "Mermaid 12.2.0 does not use it in a journey either", ks, ke)
            default: reader.ignored("journey." + key, ks, ke)
            }
        }
    }

    /// Sets the number `key` to `d`, or clears it (nil); a nil for `textPlacement` or `titleColor` clears those.
    private func set(_ key: String, _ d: Double?) {
        switch key {
        case "diagramMarginX": diagramMarginX = d
        case "diagramMarginY": diagramMarginY = d
        case "leftMargin": leftMargin = d
        case "maxLabelWidth": maxLabelWidth = d
        case "width": width = d
        case "height": height = d
        case "boxTextMargin": boxTextMargin = d
        case "taskMargin": taskMargin = d
        case "taskFontSize": taskFontSize = d
        case "titleFontSize": titleFontSize = d
        case "textPlacement": textPlacement = nil
        case "titleColor":
            titleColor = nil
            titleColorSet = false
        default: break
        }
    }

    /// A font size Mermaid writes into the SVG as given: a number, or text that is a CSS size, digits
    /// with at most one `.` and then `px`, `em`, `ex` or nothing (any case), from 1 to 200. merfolk's
    /// `em` is 14 and its `ex` 7, so the default title, `4ex`, is 28 (twice the text). Else nil, with
    /// an `MF2008`.
    private func fontSize(_ name: String, _ v: ConfigValue, _ reader: ConfigReader) -> Double? {
        if v.kind == ConfigValue.number {
            let d = reader.clamped(name, v, ConfigLimits.minFont, ConfigLimits.maxFont)
            if d == nil { reader.ignoredValue(name, "it is not a number", v.start, v.end) }
            return d
        }
        let size = v.kind == ConfigValue.string ? JourneyConfigSection.cssSize(v.text) : nil
        guard let size, size >= ConfigLimits.minFont, size <= ConfigLimits.maxFont else {
            reader.ignoredValue(name, "it is not a font size from 1 to 200 in px, em or ex", v.start, v.end)
            return nil
        }
        return size
    }

    /// The settings read, Mermaid's defaults where the source sets none.
    func settings() -> JourneySettings {
        let d = JourneySettings.standard
        if diagramMarginX == nil && diagramMarginY == nil && leftMargin == nil && maxLabelWidth == nil && width == nil
            && height == nil && boxTextMargin == nil && taskMargin == nil && taskFontSize == nil && textPlacement == nil
            && titleFontSize == nil && !titleColorSet {
            return d
        }
        return JourneySettings(
            diagramMarginX: diagramMarginX ?? d.diagramMarginX, diagramMarginY: diagramMarginY ?? d.diagramMarginY,
            leftMargin: leftMargin ?? d.leftMargin, maxLabelWidth: maxLabelWidth ?? d.maxLabelWidth, width: width ?? d.width,
            height: height ?? d.height, boxTextMargin: boxTextMargin ?? d.boxTextMargin, taskMargin: taskMargin ?? d.taskMargin,
            taskFontSize: taskFontSize ?? d.taskFontSize, textPlacement: textPlacement ?? d.textPlacement,
            titleFontSize: titleFontSize ?? d.titleFontSize, titleColor: titleColor
        )
    }

    /// `text` as a CSS size in merfolk's units (`px` or none 1, `em` 14, `ex` 7), or nil when it is not one.
    static func cssSize(_ text: [UInt16]) -> Double? {
        let s = MermaidLexing.jsTrim(text)
        var end = s.count
        var unit = 1.0
        if end >= 2 {
            let u = asciiLower(Array(s[(end - 2)...]))
            if u == Array("px".utf16) || u == Array("em".utf16) || u == Array("ex".utf16) {
                unit = u == Array("em".utf16) ? 14.0 : u == Array("ex".utf16) ? 7.0 : 1.0
                end -= 2
            }
        }
        if end == 0 { return nil }
        var dots = 0
        var digits = 0
        for k in 0..<end {
            let c = s[k]
            if c == ch(".") { dots += 1 } else if c >= ch("0") && c <= ch("9") { digits += 1 } else { return nil }
        }
        if dots > 1 || digits == 0 { return nil }
        guard let d = Double(utf16String(s[0..<end])) else { return nil }
        return d * unit
    }
}
