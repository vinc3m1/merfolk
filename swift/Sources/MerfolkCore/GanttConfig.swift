// The Gantt chart's settings: the `gantt:` object of the frontmatter `config:` and of `%%{init}%%`
// directives (a directive's top-level `config` moves here, as Mermaid's detectInit does), and the
// frontmatter's top-level `displayMode`. Internal. Port changes line by line to GanttConfig.kt.
//
// Mermaid 12.2.0's GanttDiagramConfig (`config.schema.yaml`); the renderer reads these as given.

/// The `gantt:` settings. Numbers must be finite and not negative (others are ignored, `MF2008`);
/// `topAxis` takes JavaScript truthiness, as Mermaid's renderer tests it. Fonts are the host's.
final class GanttConfigSection: ConfigSection {
    override var key: String { "gantt" }
    override var directiveConfigKey: String { "gantt" }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var numbers: [String: Double] = [:] // lookup only, never iterated
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var texts: [String: String] = [:] // lookup only, never iterated
    private var topAxis = false

    override func clear() {
        numbers.removeAll()
        texts.removeAll()
        topAxis = false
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
                    texts[key] = nil
                    if key == "topAxis" { topAxis = false }
                }
                continue
            }
            switch key {
            case "barHeight", "barGap", "topPadding", "rightPadding", "leftPadding", "gridLineStartPadding", "numberSectionStyles",
                 "useWidth", "titleTopMargin":
                // The chart's width up to 10,000, the section colours 1 to 1,000, the rest up to 1,000.
                let d: Double?
                switch key {
                case "useWidth": d = reader.clamped("gantt." + key, v, 1.0, ConfigLimits.maxExtent)
                case "numberSectionStyles": d = reader.clamped("gantt." + key, v, 1.0, 1000.0)
                default: d = reader.clamped("gantt." + key, v, 0.0, ConfigLimits.maxGap)
                }
                if let d {
                    numbers[key] = d
                } else {
                    reader.ignored("gantt." + key, ks, ke)
                }
            case "axisFormat", "tickInterval", "displayMode":
                if v.kind == ConfigValue.string {
                    texts[key] = utf16String(v.text)
                } else {
                    reader.ignored("gantt." + key, ks, ke)
                }
            case "topAxis":
                topAxis = v.truthy()
            case "fontSize", "sectionFontSize":
                reader.add(ConfigReader.Problem(
                    code: .ignoredConfig, severity: .info, message: "The config key 'gantt.\(key)' is ignored: the host sets the font",
                    start: ks, end: ke
                ))
            case "weekday":
                reader.add(ConfigReader.Problem(
                    code: .ignoredConfig, severity: .info,
                    message: "The config key 'gantt.weekday' is ignored, as in Mermaid: the chart's own weekday (Sunday by default) always wins",
                    start: ks, end: ke
                ))
            default:
                reader.ignored("gantt." + key, ks, ke)
            }
        }
    }

    override func readFrontmatterKey(_ key: String, _ value: ConfigValue, _ reader: ConfigReader) -> Bool {
        if key != "displayMode" { return false }
        // Mermaid's `if (parsed.displayMode) metadata.displayMode = parsed.displayMode.toString()`, put
        // over the frontmatter's `gantt.displayMode` (the reader calls this after `config:`); a
        // directive's comes later and wins.
        if value.kind != ConfigValue.map && value.kind != ConfigValue.list && value.truthy() { texts["displayMode"] = utf16String(value.text) }
        return true
    }

    /// The settings read.
    func settings() -> GanttSettings {
        let display = texts["displayMode"] ?? ""
        if numbers.isEmpty && texts.isEmpty && !topAxis && display.isEmpty { return GanttSettings.defaults }
        var s = GanttSettings()
        s.barHeight = numbers["barHeight"]
        s.barGap = numbers["barGap"]
        s.topPadding = numbers["topPadding"]
        s.rightPadding = numbers["rightPadding"]
        s.leftPadding = numbers["leftPadding"]
        s.gridLineStartPadding = numbers["gridLineStartPadding"]
        s.numberSectionStyles = numbers["numberSectionStyles"]
        s.axisFormat = texts["axisFormat"]
        s.tickInterval = texts["tickInterval"]
        s.topAxis = topAxis
        s.displayMode = display
        s.useWidth = numbers["useWidth"]
        s.titleTopMargin = numbers["titleTopMargin"]
        return s
    }
}
