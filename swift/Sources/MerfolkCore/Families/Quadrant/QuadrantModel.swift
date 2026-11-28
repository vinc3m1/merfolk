// The quadrant chart model: preview tier. Port changes line by line to QuadrantModel.kt.
//
// The fields are what Mermaid 12.2.0's quadrant database (diagrams/quadrant-chart/quadrantDb.ts and
// its QuadrantBuilder) holds after a parse: the texts trimmed, points in source order (the builder
// holds them newest first, so Mermaid draws the first point on top), styles as parseStyles reads
// them, classDefs by name. Texts are as written, with Mermaid's entity placeholders turned back into
// the source's `#name;` (as the oracle's projection does).

/// A point's styles (`radius: 10, color: #ff0000, stroke-color: #000, stroke-width: 2px`), as
/// Mermaid's parseStyles checks and keeps them: `radius` (`parseInt` of digits), `color` and
/// `strokeColor` (a hex colour, `#` optional, as written), `strokeWidth` (digits and `px`, as written);
/// nil where not given.
@_spi(Preview)
public struct QuadrantStyle: Hashable, Sendable, CustomStringConvertible {
    public let radius: Double?
    public let color: String?
    public let strokeColor: String?
    public let strokeWidth: String?

    package init(_ radius: Double?, _ color: String?, _ strokeColor: String?, _ strokeWidth: String?) {
        self.radius = radius
        self.color = color
        self.strokeColor = strokeColor
        self.strokeWidth = strokeWidth
    }

    /// These styles over `base` (a class's): each one given here wins, as Mermaid merges them.
    func over(_ base: QuadrantStyle?) -> QuadrantStyle {
        guard let base else { return self }
        return QuadrantStyle(radius ?? base.radius, color ?? base.color, strokeColor ?? base.strokeColor, strokeWidth ?? base.strokeWidth)
    }

    public var description: String {
        "QuadrantStyle(radius=\(radius.map { "\($0)" } ?? "nil"), color=\(color ?? "nil"), strokeColor=\(strokeColor ?? "nil"), "
            + "strokeWidth=\(strokeWidth ?? "nil"))"
    }

    static let none = QuadrantStyle(nil, nil, nil, nil)
}

/// A point, `label:::class: [x, y] styles`: its `elementId` (`point:` + its index), `label` (trimmed),
/// `className` (empty for none), `x` and `y` (JavaScript's `Number()` of the coordinate written:
/// `0.5`, `1`, but `0x5` is 5 and `0,5` is NaN, as in Mermaid), its own `style`, and the `range` of
/// the statement.
@_spi(Preview)
public struct QuadrantPoint: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let label: String
    public let className: String
    public let x: Double
    public let y: Double
    public let style: QuadrantStyle
    public let range: SourceRange

    package init(
        _ elementId: String, _ label: String, _ className: String, _ x: Double, _ y: Double, _ style: QuadrantStyle, _ range: SourceRange
    ) {
        self.elementId = elementId
        self.label = label
        self.className = className
        self.x = x
        self.y = y
        self.style = style
        self.range = range
    }

    // The coordinates by their bits, so a NaN coordinate equals itself, as in Kotlin.
    public static func == (a: QuadrantPoint, b: QuadrantPoint) -> Bool {
        a.elementId == b.elementId && a.label == b.label && a.className == b.className && a.x.bitPattern == b.x.bitPattern
            && a.y.bitPattern == b.y.bitPattern && a.style == b.style && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(label)
        hasher.combine(className)
        hasher.combine(x.bitPattern)
        hasher.combine(y.bitPattern)
        hasher.combine(style)
        hasher.combine(range)
    }

    public var description: String {
        "QuadrantPoint(\(elementId), \"\(label)\", [\(x), \(y)]" + (className.isEmpty ? "" : ", class=\(className)") + ")"
    }
}

/// A `classDef name styles`: each name once, in first-definition order, with its last definition's `style`.
@_spi(Preview)
public struct QuadrantClassDef: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let style: QuadrantStyle

    package init(_ name: String, _ style: QuadrantStyle) {
        self.name = name
        self.style = style
    }

    public var description: String { "QuadrantClassDef(\(name), \(style))" }
}

/// A quadrant chart (`quadrantChart`): its `title` statement (`title`), the four quadrant labels
/// (`quadrants`: 1 top right, 2 top left, 3 bottom left, 4 bottom right; empty for none), the axis
/// labels (empty for none; `x-axis Low -->` leaves ` ⟶` on `xAxisLeft`, as Mermaid does), the
/// `points` and `classDefs`, `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no
/// `title` statement) and the source's `themeVariables`.
@_spi(Preview)
public struct QuadrantModel: Hashable, Sendable, CustomStringConvertible {
    public let title: String?
    public let quadrants: [String]
    public let xAxisLeft: String
    public let xAxisRight: String
    public let yAxisBottom: String
    public let yAxisTop: String
    public let points: [QuadrantPoint]
    public let classDefs: [QuadrantClassDef]
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ title: String?, _ quadrants: [String], _ xAxisLeft: String, _ xAxisRight: String, _ yAxisBottom: String, _ yAxisTop: String,
        _ points: [QuadrantPoint], _ classDefs: [QuadrantClassDef], accTitle: String? = nil, accDescr: String? = nil,
        frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.title = title
        self.quadrants = quadrants
        self.xAxisLeft = xAxisLeft
        self.xAxisRight = xAxisRight
        self.yAxisBottom = yAxisBottom
        self.yAxisTop = yAxisTop
        self.points = points
        self.classDefs = classDefs
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// Quadrant charts have no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool {
        if !points.isEmpty || title != nil || frontmatterTitle != nil { return false }
        if !xAxisLeft.isEmpty || !xAxisRight.isEmpty || !yAxisBottom.isEmpty || !yAxisTop.isEmpty { return false }
        for q in quadrants where !q.isEmpty { return false }
        return true
    }

    /// The title drawn: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    /// The class named `name`, or nil.
    public func classDef(_ name: String) -> QuadrantClassDef? {
        let u = Array(name.utf16)
        for c in classDefs where Array(c.name.utf16) == u { return c }
        return nil
    }

    public var description: String { "QuadrantModel(title=\(title ?? "nil"), quadrants=\(quadrants), points=\(points))" }
}
