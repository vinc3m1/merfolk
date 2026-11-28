// The sequence diagram's settings: the `sequence:` object of the frontmatter `config:` and of
// `%%{init}%%` directives (a directive's top-level `config` moves here, as Mermaid's detectInit does),
// the top-level `wrap` and the `%%{wrap}%%` directive. Internal. Port changes line by line to
// SequenceConfig.kt.
//
// Defaults are Mermaid 12.2.0's (`config.schema.yaml`, SequenceDiagramConfig).

/// The settings the sequence layout uses.
package struct SequenceConfig: Hashable, Sendable {
    var mirrorActors = true
    var wrap = false
    var showSequenceNumbers = false
    var rightAngles = false
    var hideUnusedParticipants = false
    var activationWidth = 10.0
    var diagramMarginX = 50.0
    var diagramMarginY = 10.0
    var actorMargin = 50.0
    var width = 150.0
    var height = 65.0
    var boxMargin = 10.0
    var boxTextMargin = 5.0
    var noteMargin = 10.0
    var messageMargin = 35.0
    var messageAlign = "center"
    var noteAlign = "center"
    var bottomMarginAdj = 1.0
    var wrapPadding = 10.0
    var labelBoxWidth = 50.0
    var labelBoxHeight = 20.0

    static let defaults = SequenceConfig()

    /// A value `model.json` writes for a setting.
    enum Value {
        case bool(Bool)
        case number(Double)
        case text(String)
    }

    /// The values that are not the defaults, for `model.json`, as (name, value) pairs in a fixed order.
    func changed() -> [(String, Value)] {
        let d = SequenceConfig.defaults
        var out: [(String, Value)] = []
        if mirrorActors != d.mirrorActors { out.append(("mirrorActors", .bool(mirrorActors))) }
        if wrap != d.wrap { out.append(("wrap", .bool(wrap))) }
        if showSequenceNumbers != d.showSequenceNumbers { out.append(("showSequenceNumbers", .bool(showSequenceNumbers))) }
        if rightAngles != d.rightAngles { out.append(("rightAngles", .bool(rightAngles))) }
        if hideUnusedParticipants != d.hideUnusedParticipants { out.append(("hideUnusedParticipants", .bool(hideUnusedParticipants))) }
        if activationWidth != d.activationWidth { out.append(("activationWidth", .number(activationWidth))) }
        if diagramMarginX != d.diagramMarginX { out.append(("diagramMarginX", .number(diagramMarginX))) }
        if diagramMarginY != d.diagramMarginY { out.append(("diagramMarginY", .number(diagramMarginY))) }
        if actorMargin != d.actorMargin { out.append(("actorMargin", .number(actorMargin))) }
        if width != d.width { out.append(("width", .number(width))) }
        if height != d.height { out.append(("height", .number(height))) }
        if boxMargin != d.boxMargin { out.append(("boxMargin", .number(boxMargin))) }
        if boxTextMargin != d.boxTextMargin { out.append(("boxTextMargin", .number(boxTextMargin))) }
        if noteMargin != d.noteMargin { out.append(("noteMargin", .number(noteMargin))) }
        if messageMargin != d.messageMargin { out.append(("messageMargin", .number(messageMargin))) }
        if messageAlign != d.messageAlign { out.append(("messageAlign", .text(messageAlign))) }
        if noteAlign != d.noteAlign { out.append(("noteAlign", .text(noteAlign))) }
        if bottomMarginAdj != d.bottomMarginAdj { out.append(("bottomMarginAdj", .number(bottomMarginAdj))) }
        if wrapPadding != d.wrapPadding { out.append(("wrapPadding", .number(wrapPadding))) }
        if labelBoxWidth != d.labelBoxWidth { out.append(("labelBoxWidth", .number(labelBoxWidth))) }
        if labelBoxHeight != d.labelBoxHeight { out.append(("labelBoxHeight", .number(labelBoxHeight))) }
        return out
    }

    /// These settings with `mirror` for `mirrorActors` (the phone fit drops the bottom row).
    func withMirrorActors(_ mirror: Bool) -> SequenceConfig {
        var c = self
        c.mirrorActors = mirror
        return c
    }

    /// The phone fit's compact spacing: participants 100 wide (Mermaid's 150) and 20 apart (50), so a
    /// wrapped diagram is about two thirds as wide.
    func compact() -> SequenceConfig {
        var c = self
        c.diagramMarginX = diagramMarginX / 2.0
        c.actorMargin = min(actorMargin, 20.0)
        c.width = min(width, 100.0)
        return c
    }
}

/// The `sequence:` settings. Numbers must be positive and finite (others are ignored, `MF2008`); the
/// booleans take JavaScript truthiness, as Mermaid's renderer tests them. Fonts are the host's.
final class SequenceConfigSection: ConfigSection {
    override var key: String { "sequence" }
    override var directiveConfigKey: String { "sequence" }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var numbers: [String: Double] = [:] // lookup only, never iterated
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var flags: [String: Bool] = [:] // lookup only, never iterated
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var texts: [String: String] = [:] // lookup only, never iterated

    /// The top-level `wrap` (frontmatter `config.wrap` or an init directive's), JavaScript truthiness.
    private var topWrap = false

    /// The `%%{…wrap…}%%` directives (their type holds `wrap`, as Mermaid's detectDirective filter tests).
    private var wrapDirectives = 0
    private var anyWrapDirective = false

    override func clear() {
        numbers.removeAll()
        flags.removeAll()
        texts.removeAll()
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
                    flags[key] = nil
                    texts[key] = nil
                }
                continue
            }
            switch key {
            case "mirrorActors", "showSequenceNumbers", "rightAngles", "hideUnusedParticipants":
                flags[key] = v.truthy()
            case "wrap":
                // Mermaid's DB takes `sequence.wrap` as it is (`?? false`); only `true` reads as true.
                flags[key] = v.kind == ConfigValue.bool && v.text == Array("true".utf16)
            case "activationWidth", "diagramMarginX", "diagramMarginY", "actorMargin", "width", "height", "boxMargin",
                 "boxTextMargin", "noteMargin", "messageMargin", "bottomMarginAdj", "wrapPadding", "labelBoxWidth",
                 "labelBoxHeight":
                // Widths and heights of actors and label boxes up to 10,000, margins and gaps up to 1,000.
                let most = key == "width" || key == "height" || key == "labelBoxWidth" || key == "labelBoxHeight" ? ConfigLimits.maxExtent : ConfigLimits.maxGap
                if let d = reader.clamped("sequence." + key, v, 0.0, most) {
                    numbers[key] = d
                } else {
                    reader.ignored("sequence." + key, ks, ke)
                }
            case "messageAlign", "noteAlign":
                let t = utf16String(v.text)
                if v.kind == ConfigValue.string && (t == "left" || t == "center" || t == "right") {
                    texts[key] = t
                } else {
                    reader.ignored("sequence." + key, ks, ke)
                }
            case "actorFontSize", "actorFontFamily", "actorFontWeight", "noteFontSize", "noteFontFamily", "noteFontWeight",
                 "messageFontSize", "messageFontFamily", "messageFontWeight":
                reader.add(ConfigReader.Problem(
                    code: .ignoredConfig, severity: .info, message: "The config key 'sequence.\(key)' is ignored: the host sets the font",
                    start: ks, end: ke
                ))
            default:
                reader.ignored("sequence." + key, ks, ke)
            }
        }
    }

    override func readTopLevel(_ key: String, _ value: ConfigValue, _ reader: ConfigReader) -> Bool {
        if key != "wrap" { return false }
        topWrap = value.truthy()
        return true
    }

    override func readDirective(_ type: String, _ start: Int, _ end: Int, _ reader: ConfigReader) -> Bool {
        if !SequenceConfigSection.contains(Array(type.utf16), Array("wrap".utf16)) { return false }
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

    /// The settings. Mermaid's wrap: the `%%{wrap}%%` directives set the top-level `wrap` (one: true
    /// when it is `wrap`; more: true when any is), else the config's; a truthy top-level `wrap` makes
    /// `sequence.wrap` true (the diagram's init), else `sequence.wrap` stands.
    func config() -> SequenceConfig {
        let top: Bool
        if wrapDirectives == 1 {
            top = anyWrapDirective || topWrap
        } else if wrapDirectives > 1 {
            top = anyWrapDirective
        } else {
            top = topWrap
        }
        let d = SequenceConfig.defaults
        var c = SequenceConfig()
        c.mirrorActors = flags["mirrorActors"] ?? d.mirrorActors
        c.wrap = top || (flags["wrap"] ?? d.wrap)
        c.showSequenceNumbers = flags["showSequenceNumbers"] ?? d.showSequenceNumbers
        c.rightAngles = flags["rightAngles"] ?? d.rightAngles
        c.hideUnusedParticipants = flags["hideUnusedParticipants"] ?? d.hideUnusedParticipants
        c.activationWidth = numbers["activationWidth"] ?? d.activationWidth
        c.diagramMarginX = numbers["diagramMarginX"] ?? d.diagramMarginX
        c.diagramMarginY = numbers["diagramMarginY"] ?? d.diagramMarginY
        c.actorMargin = numbers["actorMargin"] ?? d.actorMargin
        c.width = numbers["width"] ?? d.width
        c.height = numbers["height"] ?? d.height
        c.boxMargin = numbers["boxMargin"] ?? d.boxMargin
        c.boxTextMargin = numbers["boxTextMargin"] ?? d.boxTextMargin
        c.noteMargin = numbers["noteMargin"] ?? d.noteMargin
        c.messageMargin = numbers["messageMargin"] ?? d.messageMargin
        c.messageAlign = texts["messageAlign"] ?? d.messageAlign
        c.noteAlign = texts["noteAlign"] ?? d.noteAlign
        c.bottomMarginAdj = numbers["bottomMarginAdj"] ?? d.bottomMarginAdj
        c.wrapPadding = numbers["wrapPadding"] ?? d.wrapPadding
        c.labelBoxWidth = numbers["labelBoxWidth"] ?? d.labelBoxWidth
        c.labelBoxHeight = numbers["labelBoxHeight"] ?? d.labelBoxHeight
        return c
    }
}
