// The radar chart model: preview tier. Port changes line by line to RadarModel.kt.
//
// The fields are what Mermaid 12.2.0's radar database (diagrams/radar/db.ts) holds after a parse: the
// axes and curves in source order (a curve written with axis names has its entries in the axes'
// order), the options as setOptions resolves them, and the common title and accessibility texts.
// Texts have Mermaid's entity placeholders turned back into the source's `#name;`, as the oracle's
// projection does.

/// A radar chart's rings: circles, or polygons through the axes.
@_spi(Preview)
public enum RadarGraticule: Hashable, Sendable {
    case circle
    case polygon
}

/// An `axis` entry: its `elementId` (`axis:` and its index), `name`, `label` (the name when none is written) and statement `range`.
@_spi(Preview)
public struct RadarAxis: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let name: String
    public let label: String
    public let range: SourceRange

    package init(_ elementId: String, _ name: String, _ label: String, _ range: SourceRange) {
        self.elementId = elementId
        self.name = name
        self.label = label
        self.range = range
    }

    // Texts by their UTF-16 units, as in Kotlin.
    public static func == (a: RadarAxis, b: RadarAxis) -> Bool {
        a.elementId == b.elementId && Array(a.name.utf16) == Array(b.name.utf16) && Array(a.label.utf16) == Array(b.label.utf16) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(Array(name.utf16))
        hasher.combine(Array(label.utf16))
        hasher.combine(range)
    }

    public var description: String { "RadarAxis(\(elementId), \(name), \"\(label)\")" }
}

/// A `curve` entry: its `elementId` (`curve:` and its index), `name`, `label` (the name when none is
/// written), `entries` (in the axes' order when written with axis names) and statement `range`.
@_spi(Preview)
public struct RadarCurve: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let name: String
    public let label: String
    public let entries: [Double]
    public let range: SourceRange

    package init(_ elementId: String, _ name: String, _ label: String, _ entries: [Double], _ range: SourceRange) {
        self.elementId = elementId
        self.name = name
        self.label = label
        self.entries = entries
        self.range = range
    }

    // Entries by their bits and texts by their UTF-16 units, as in Kotlin.
    public static func == (a: RadarCurve, b: RadarCurve) -> Bool {
        a.elementId == b.elementId && Array(a.name.utf16) == Array(b.name.utf16) && Array(a.label.utf16) == Array(b.label.utf16)
            && a.entries.map { $0.bitPattern } == b.entries.map { $0.bitPattern } && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(Array(name.utf16))
        hasher.combine(Array(label.utf16))
        for e in entries { hasher.combine(e.bitPattern) }
        hasher.combine(range)
    }

    public var description: String { "RadarCurve(\(elementId), \(name), \"\(label)\", \(entries))" }
}

/// The `radar:` settings Mermaid's renderer reads (`config.schema.yaml`, RadarDiagramConfig), each nil
/// where the source does not set it: the chart's `width` and `height`, its four margins, how far the
/// axes (`axisScaleFactor`) and their labels (`axisLabelFactor`) reach as a share of the radius, and the
/// round curves' `curveTension`.
@_spi(Preview)
public struct RadarSettings: Hashable, Sendable, CustomStringConvertible {
    public let width: Double?
    public let height: Double?
    public let marginTop: Double?
    public let marginRight: Double?
    public let marginBottom: Double?
    public let marginLeft: Double?
    public let axisScaleFactor: Double?
    public let axisLabelFactor: Double?
    public let curveTension: Double?

    package init(
        width: Double? = nil, height: Double? = nil, marginTop: Double? = nil, marginRight: Double? = nil, marginBottom: Double? = nil,
        marginLeft: Double? = nil, axisScaleFactor: Double? = nil, axisLabelFactor: Double? = nil, curveTension: Double? = nil
    ) {
        self.width = width
        self.height = height
        self.marginTop = marginTop
        self.marginRight = marginRight
        self.marginBottom = marginBottom
        self.marginLeft = marginLeft
        self.axisScaleFactor = axisScaleFactor
        self.axisLabelFactor = axisLabelFactor
        self.curveTension = curveTension
    }

    public var description: String {
        "RadarSettings(width=\(width.map { "\($0)" } ?? "nil"), height=\(height.map { "\($0)" } ?? "nil"), "
            + "curveTension=\(curveTension.map { "\($0)" } ?? "nil"))"
    }
}

/// A radar chart (`radar-beta`): its `title` statement (`title`), `axes`, `curves`, the options
/// (`showLegend`, `ticks` (at most 32), `max` (nil: the largest entry), `min`, `graticule`),
/// `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no `title` statement), the
/// `radar:` `settings` and the source's `themeVariables`.
@_spi(Preview)
public struct RadarModel: Hashable, Sendable, CustomStringConvertible {
    public let title: String?
    public let axes: [RadarAxis]
    public let curves: [RadarCurve]
    public let showLegend: Bool
    public let ticks: Double
    public let max: Double?
    public let min: Double
    public let graticule: RadarGraticule
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let settings: RadarSettings
    public let themeVariables: [ThemeVariable]
    /// Whether the source has an option statement (`showLegend`, `ticks`, `max`, `min`, `graticule`).
    let hasOptions: Bool

    package init(
        _ title: String?, _ axes: [RadarAxis], _ curves: [RadarCurve], showLegend: Bool = true, ticks: Double = 5.0, max: Double? = nil,
        min: Double = 0.0, graticule: RadarGraticule = .circle, accTitle: String? = nil, accDescr: String? = nil, frontmatterTitle: String? = nil,
        settings: RadarSettings = RadarSettings(), themeVariables: [ThemeVariable] = [], hasOptions: Bool = false
    ) {
        self.title = title
        self.axes = axes
        self.curves = curves
        self.showLegend = showLegend
        self.ticks = ticks
        self.max = max
        self.min = min
        self.graticule = graticule
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.settings = settings
        self.themeVariables = themeVariables
        self.hasOptions = hasOptions
    }

    /// Radar charts have no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet: no axes, no curves, no title and no options. Mermaid draws
    /// the rings and the title of a chart with a title or an option and nothing else, and so does merfolk.
    public var isEmpty: Bool { axes.isEmpty && curves.isEmpty && title == nil && frontmatterTitle == nil && !hasOptions }

    /// The title drawn: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public static func == (a: RadarModel, b: RadarModel) -> Bool {
        a.title.map { Array($0.utf16) } == b.title.map { Array($0.utf16) } && a.axes == b.axes && a.curves == b.curves && a.showLegend == b.showLegend
            && a.ticks.bitPattern == b.ticks.bitPattern && a.max?.bitPattern == b.max?.bitPattern && a.min.bitPattern == b.min.bitPattern
            && a.graticule == b.graticule && a.accTitle == b.accTitle && a.accDescr == b.accDescr && a.frontmatterTitle == b.frontmatterTitle
            && a.settings == b.settings && a.themeVariables == b.themeVariables && a.hasOptions == b.hasOptions
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(title.map { Array($0.utf16) })
        hasher.combine(axes)
        hasher.combine(curves)
        hasher.combine(showLegend)
        hasher.combine(ticks.bitPattern)
        hasher.combine(max?.bitPattern)
        hasher.combine(min.bitPattern)
        hasher.combine(graticule)
    }

    public var description: String { "RadarModel(title=\(title ?? "nil"), axes=\(axes), curves=\(curves))" }
}
