// The XY chart model: preview tier. Port changes line by line to XyChartModel.kt.
//
// The fields are what Mermaid 12.2.0's XY chart database (diagrams/xychart/xychartDb.ts) holds after
// a parse: the axes as its `xyChartData` has them (a band axis's categories, a linear axis's range,
// each axis's title), the plots in source order with their data as the database turned them into
// `[x, value]` pairs, the orientation the header gave, and the common title and accessibility texts.
// Texts are trimmed and have Mermaid's entity placeholders turned back into the source's `#name;`, as
// the oracle's projection does.

/// Whether the chart's bars stand up from the x-axis at the bottom or run right from it at the left.
@_spi(Preview)
public enum XyChartOrientation: Hashable, Sendable {
    case vertical
    case horizontal
}

/// A band (categories) or a linear (a numeric range) axis.
@_spi(Preview)
public enum XyChartAxisKind: Hashable, Sendable {
    case band
    case linear
}

/// An axis: its `title` (empty for none), and for a `.band` axis its `categories` in order (a category
/// written twice is one band, as d3's band scale keeps it), for a `.linear` axis its `min` and `max`
/// as written or as the data set them (`Infinity` and `-Infinity` for a y-axis no data has set yet).
/// `min` and `max` are 0 on a band axis.
@_spi(Preview)
public struct XyChartAxis: Hashable, Sendable, CustomStringConvertible {
    public let kind: XyChartAxisKind
    public let title: String
    public let categories: [String]
    public let min: Double
    public let max: Double

    package init(_ kind: XyChartAxisKind, _ title: String, _ categories: [String], _ min: Double, _ max: Double) {
        self.kind = kind
        self.title = title
        self.categories = categories
        self.min = min
        self.max = max
    }

    // Numbers by their bits and texts by their UTF-16 units, as in Kotlin.
    public static func == (a: XyChartAxis, b: XyChartAxis) -> Bool {
        a.kind == b.kind && Array(a.title.utf16) == Array(b.title.utf16) && a.categories.map { Array($0.utf16) } == b.categories.map { Array($0.utf16) }
            && a.min.bitPattern == b.min.bitPattern && a.max.bitPattern == b.max.bitPattern
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(kind)
        hasher.combine(Array(title.utf16))
        for c in categories { hasher.combine(Array(c.utf16)) }
        hasher.combine(min.bitPattern)
        hasher.combine(max.bitPattern)
    }

    public var description: String {
        kind == .band ? "XyChartAxis(band, \"\(title)\", \(categories))" : "XyChartAxis(linear, \"\(title)\", \(min), \(max))"
    }
}

/// A bar or a line series.
@_spi(Preview)
public enum XyChartPlotKind: Hashable, Sendable {
    case bar
    case line
}

/// One data point as Mermaid's database keeps it: `x`, the category or the number on a linear x-axis
/// written as JavaScript writes it (`"1"`, `"2.5"`), and `value`, nil where a band axis has more
/// categories than the series has values.
@_spi(Preview)
public struct XyChartDatum: Hashable, Sendable, CustomStringConvertible {
    public let x: String
    public let value: Double?

    package init(_ x: String, _ value: Double?) {
        self.x = x
        self.value = value
    }

    public static func == (a: XyChartDatum, b: XyChartDatum) -> Bool {
        Array(a.x.utf16) == Array(b.x.utf16) && a.value?.bitPattern == b.value?.bitPattern
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(x.utf16))
        hasher.combine(value?.bitPattern)
    }

    public var description: String { "[\(x), \(value.map { "\($0)" } ?? "nil")]" }
}

/// A `bar` or `line` statement: its `elementId` (`plot:` and its index), `kind`, `title` (empty for
/// none), `data` as the database turned the values into pairs, a line's `pointLabels` (the quoted text
/// after each value, empty for none; nil when the series has none, and always nil for bars, whose
/// labels Mermaid reads and drops), and the `range` of the statement.
@_spi(Preview)
public struct XyChartPlot: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let kind: XyChartPlotKind
    public let title: String
    public let data: [XyChartDatum]
    public let pointLabels: [String]?
    public let range: SourceRange

    package init(
        _ elementId: String, _ kind: XyChartPlotKind, _ title: String, _ data: [XyChartDatum], _ pointLabels: [String]?, _ range: SourceRange
    ) {
        self.elementId = elementId
        self.kind = kind
        self.title = title
        self.data = data
        self.pointLabels = pointLabels
        self.range = range
    }

    public static func == (a: XyChartPlot, b: XyChartPlot) -> Bool {
        a.elementId == b.elementId && a.kind == b.kind && Array(a.title.utf16) == Array(b.title.utf16) && a.data == b.data
            && a.pointLabels.map { $0.map { Array($0.utf16) } } == b.pointLabels.map { $0.map { Array($0.utf16) } } && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(kind)
        hasher.combine(Array(title.utf16))
        hasher.combine(data)
        hasher.combine(pointLabels?.count)
        hasher.combine(range)
    }

    public var description: String { "XyChartPlot(\(elementId), \(kind), \"\(title)\", \(data))" }
}

/// The `xyChart:` settings Mermaid's renderer reads (`config.schema.yaml`, XYChartConfig and
/// XYChartAxisConfig), each nil where the source does not set it: the chart's `width` and `height`,
/// the title's size and padding, whether to show the title, the legend and the bars' values, the
/// legend's size and padding, the orientation, the plot's reserved share, and each axis's settings.
@_spi(Preview)
public struct XyChartSettings: Hashable, Sendable, CustomStringConvertible {
    public let width: Double?
    public let height: Double?
    public let titleFontSize: Double?
    public let titlePadding: Double?
    public let showTitle: Bool?
    public let showLegend: Bool?
    public let legendFontSize: Double?
    public let legendPadding: Double?
    public let showDataLabel: Bool?
    public let showDataLabelOutsideBar: Bool?
    public let chartOrientation: XyChartOrientation?
    public let plotReservedSpacePercent: Double?
    public let xAxis: XyChartAxisSettings
    public let yAxis: XyChartAxisSettings

    package init(
        width: Double? = nil, height: Double? = nil, titleFontSize: Double? = nil, titlePadding: Double? = nil, showTitle: Bool? = nil,
        showLegend: Bool? = nil, legendFontSize: Double? = nil, legendPadding: Double? = nil, showDataLabel: Bool? = nil,
        showDataLabelOutsideBar: Bool? = nil, chartOrientation: XyChartOrientation? = nil, plotReservedSpacePercent: Double? = nil,
        xAxis: XyChartAxisSettings = XyChartAxisSettings(), yAxis: XyChartAxisSettings = XyChartAxisSettings()
    ) {
        self.width = width
        self.height = height
        self.titleFontSize = titleFontSize
        self.titlePadding = titlePadding
        self.showTitle = showTitle
        self.showLegend = showLegend
        self.legendFontSize = legendFontSize
        self.legendPadding = legendPadding
        self.showDataLabel = showDataLabel
        self.showDataLabelOutsideBar = showDataLabelOutsideBar
        self.chartOrientation = chartOrientation
        self.plotReservedSpacePercent = plotReservedSpacePercent
        self.xAxis = xAxis
        self.yAxis = yAxis
    }

    public var description: String {
        "XyChartSettings(width=\(width.map { "\($0)" } ?? "nil"), height=\(height.map { "\($0)" } ?? "nil"), xAxis=\(xAxis), yAxis=\(yAxis))"
    }
}

/// One axis's `xyChart.xAxis` or `xyChart.yAxis` settings, each nil where the source does not set it.
@_spi(Preview)
public struct XyChartAxisSettings: Hashable, Sendable, CustomStringConvertible {
    public let showLabel: Bool?
    public let labelFontSize: Double?
    public let labelPadding: Double?
    public let showTitle: Bool?
    public let titleFontSize: Double?
    public let titlePadding: Double?
    public let showTick: Bool?
    public let tickLength: Double?
    public let tickWidth: Double?
    public let showAxisLine: Bool?
    public let axisLineWidth: Double?
    public let labelRotation: Double?

    package init(
        showLabel: Bool? = nil, labelFontSize: Double? = nil, labelPadding: Double? = nil, showTitle: Bool? = nil, titleFontSize: Double? = nil,
        titlePadding: Double? = nil, showTick: Bool? = nil, tickLength: Double? = nil, tickWidth: Double? = nil, showAxisLine: Bool? = nil,
        axisLineWidth: Double? = nil, labelRotation: Double? = nil
    ) {
        self.showLabel = showLabel
        self.labelFontSize = labelFontSize
        self.labelPadding = labelPadding
        self.showTitle = showTitle
        self.titleFontSize = titleFontSize
        self.titlePadding = titlePadding
        self.showTick = showTick
        self.tickLength = tickLength
        self.tickWidth = tickWidth
        self.showAxisLine = showAxisLine
        self.axisLineWidth = axisLineWidth
        self.labelRotation = labelRotation
    }

    public var description: String {
        "XyChartAxisSettings(showLabel=\(showLabel.map { "\($0)" } ?? "nil"), labelFontSize=\(labelFontSize.map { "\($0)" } ?? "nil"), "
            + "labelRotation=\(labelRotation.map { "\($0)" } ?? "nil"))"
    }
}

/// An XY chart (`xychart-beta` or `xychart`): its `title` statement (`title`), the `orientation` the
/// header set (nil when it set none: the settings' `chartOrientation`, else vertical), the `xAxis`
/// and `yAxis`, the `plots` in source order, `accTitle`, `accDescr`, the frontmatter `title` (drawn
/// when there is no `title` statement), the `xyChart:` `settings` and the source's `themeVariables`.
@_spi(Preview)
public struct XyChartModel: Hashable, Sendable, CustomStringConvertible {
    public let title: String?
    public let orientation: XyChartOrientation?
    public let xAxis: XyChartAxis
    public let yAxis: XyChartAxis
    public let plots: [XyChartPlot]
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let settings: XyChartSettings
    public let themeVariables: [ThemeVariable]

    package init(
        _ title: String?, _ orientation: XyChartOrientation?, _ xAxis: XyChartAxis, _ yAxis: XyChartAxis, _ plots: [XyChartPlot],
        accTitle: String? = nil, accDescr: String? = nil, frontmatterTitle: String? = nil, settings: XyChartSettings = XyChartSettings(),
        themeVariables: [ThemeVariable] = []
    ) {
        self.title = title
        self.orientation = orientation
        self.xAxis = xAxis
        self.yAxis = yAxis
        self.plots = plots
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.settings = settings
        self.themeVariables = themeVariables
    }

    /// XY charts have no direction.
    public var direction: FlowDirection? { nil }

    /// Mermaid draws nothing without a plot ("No Plot to render"), so neither does merfolk.
    public var isEmpty: Bool { plots.isEmpty }

    /// The title drawn: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    /// The orientation drawn: the header's, else the settings', else vertical.
    public var drawnOrientation: XyChartOrientation { orientation ?? settings.chartOrientation ?? .vertical }

    public var description: String { "XyChartModel(title=\(title ?? "nil"), xAxis=\(xAxis), yAxis=\(yAxis), plots=\(plots))" }
}
