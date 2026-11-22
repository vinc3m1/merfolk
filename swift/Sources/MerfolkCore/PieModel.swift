// The pie chart model: preview tier. Port changes line by line to PieModel.kt.
//
// The fields are Mermaid 12.2.0's PieDB (diagrams/pie/pieDb.ts) and the common database: the
// sections in insertion order (a label given twice keeps its first value), `showData`, the diagram
// title set by a `title` statement, `accTitle` and `accDescr`; and the renderer's `pie:` settings
// (`textPosition`, `donutHole`, `legendPosition`, `highlightSlice`) as the source's frontmatter or
// directives give them.

/// Where Mermaid's pie renderer puts the legend (`pie.legendPosition`; `right` by default). The raw
/// value is the config value.
@_spi(Preview)
public enum PieLegendPosition: String, Hashable, Sendable {
    case top = "top"
    case bottom = "bottom"
    case left = "left"
    case right = "right"
    case center = "center"

    /// The config value: `top`, `bottom`, `left`, `right`, `center`.
    public var configName: String { rawValue }
}

/// One section: its `label` (the string's text after Langium's escapes: `\"` is `"`, `\n` a line
/// break), its `value` (JavaScript's `Number` of the source digits: `-0` stays negative zero, a
/// number past the largest double is infinite), `elementId` (`node:` + label) and the `range` of its
/// statement.
@_spi(Preview)
public struct PieSection: Hashable, Sendable, CustomStringConvertible {
    public let label: String
    public let value: Double
    public let elementId: String
    public let range: SourceRange

    package init(_ label: String, _ value: Double, _ elementId: String, _ range: SourceRange) {
        self.label = label
        self.value = value
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: PieSection, b: PieSection) -> Bool {
        a.label.utf16.elementsEqual(b.label.utf16) && a.value.bitPattern == b.value.bitPattern
            && a.elementId.utf16.elementsEqual(b.elementId.utf16) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(label.utf16))
        hasher.combine(value.bitPattern)
        hasher.combine(range)
    }

    public var description: String { "PieSection(\(elementId), \(JsNumber.string(value)), \(range))" }
}

/// A pie chart (`pie`): its `sections` as Mermaid 12.2.0's PieDB holds them, `showData` (`pie
/// showData`: the legend shows each value), the `title` of a `title` statement (the last one; nil
/// for none or an empty one), `accTitle`, `accDescr`, the frontmatter title (`frontmatterTitle`,
/// which Mermaid's render draws when no `title` statement gives one), the `pie:` settings and the
/// source's `themeVariables`. `textPosition` and `donutHole` are as written: the scene applies
/// Mermaid's rules (a hole only from above 0 to 0.9).
@_spi(Preview)
public struct PieModel: Hashable, Sendable, CustomStringConvertible {
    public let sections: [PieSection]
    public let showData: Bool
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let textPosition: Double
    public let donutHole: Double
    public let legendPosition: PieLegendPosition
    public let highlightSlice: String
    public let themeVariables: [ThemeVariable]

    /// `pie.textPosition`'s default: the labels three quarters of the way out.
    package static let defaultTextPosition = 0.75

    package init(
        _ sections: [PieSection], showData: Bool = false, title: String? = nil, accTitle: String? = nil, accDescr: String? = nil,
        frontmatterTitle: String? = nil, textPosition: Double = PieModel.defaultTextPosition, donutHole: Double = 0.0,
        legendPosition: PieLegendPosition = .right, highlightSlice: String = "", themeVariables: [ThemeVariable] = []
    ) {
        self.sections = sections
        self.showData = showData
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.textPosition = textPosition
        self.donutHole = donutHole
        self.legendPosition = legendPosition
        self.highlightSlice = highlightSlice
        self.themeVariables = themeVariables
    }

    /// Pie charts have no direction.
    public var direction: FlowDirection? { nil }

    /// True with no section and no title: nothing but the empty circle to draw.
    public var isEmpty: Bool { sections.isEmpty && title == nil && frontmatterTitle == nil }

    /// The title the chart draws: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public static func == (a: PieModel, b: PieModel) -> Bool {
        a.sections == b.sections && a.showData == b.showData && same(a.title, b.title) && same(a.accTitle, b.accTitle)
            && same(a.accDescr, b.accDescr) && same(a.frontmatterTitle, b.frontmatterTitle)
            && a.textPosition.bitPattern == b.textPosition.bitPattern && a.donutHole.bitPattern == b.donutHole.bitPattern
            && a.legendPosition == b.legendPosition && a.highlightSlice.utf16.elementsEqual(b.highlightSlice.utf16)
            && a.themeVariables == b.themeVariables
    }

    private static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return a.utf16.elementsEqual(b.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(sections)
        hasher.combine(showData)
        hasher.combine(title.map { Array($0.utf16) })
        hasher.combine(textPosition.bitPattern)
        hasher.combine(donutHole.bitPattern)
        hasher.combine(legendPosition)
    }

    public var description: String {
        "PieModel(sections=\(sections)" + (showData ? ", showData" : "") + (title.map { ", title=\($0)" } ?? "") + ")"
    }
}
