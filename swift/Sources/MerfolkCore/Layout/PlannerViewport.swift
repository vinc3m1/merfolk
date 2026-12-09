// The planner's inputs for phone fit: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to PlannerViewport.kt.
//
// Layout strategy doc, section 4.2, and native architecture doc, sections 5 and 9: the adaptive
// planner is pure. It sees the view's width only as a width class, so a small resize is a cache hit,
// and its memory (hysteresis) is the prior decision the view passes back, an explicit cache-key part.

/// Whether the planner may adapt the layout to the viewport.
package enum LayoutPolicy: Hashable, Sendable {
    /// Lay out as the source asks, at any width. Editors, export and conformance.
    case asAuthored

    /// Tier 1 (layout strategy doc, section 4.2): tighter spacing, labels wrapped narrower, and a
    /// top-level left-to-right or right-to-left flowchart turned to run down, each only when the
    /// diagram does not fit at readable size otherwise. Every adaptation is in the report.
    case adaptive

    /// A sequence diagram as a transcript (layout strategy doc, section 4.2, outline mode): one row per
    /// message, `Alice → Bob: Hello`, with the participants first, notes in place and blocks as
    /// indented sections, wrapped to the viewport's width. Other families draw as `adaptive`.
    case transcript
}

/// A band of view widths the planner treats alike. It plans for the band's `floor`, the narrowest
/// width in it, so a diagram that fits there fits anywhere in the band, and resizing within a band
/// is only a scale (native architecture doc, section 9). Bands are about 10% apart: a phone's
/// content width of 358 points is in `of(358)` = `w320`.
package struct WidthClass: Hashable, Sendable, CustomStringConvertible {
    /// The width the planner plans for, in points; infinity for ``unbounded``.
    package let floor: Double

    private init(_ floor: Double) {
        self.floor = floor
    }

    /// False for ``unbounded``: no width to fit, so nothing to adapt.
    package var isBounded: Bool { floor != Double.infinity }

    /// `w` and the floor in whole points (`w320`), or `unbounded`.
    // parity: floor is one of the bands' whole floors.
    package var name: String { isBounded ? "w" + String(Int(floor)) : "unbounded" }

    package var description: String { name }

    /// Each band's floor, in points, narrowest first.
    private static let floors: [Double] = [
        160.0, 200.0, 240.0, 280.0, 320.0, 360.0, 400.0, 440.0, 480.0, 540.0, 600.0, 660.0,
        720.0, 800.0, 900.0, 1000.0, 1120.0, 1280.0, 1440.0, 1600.0, 1800.0, 2048.0,
    ]

    /// No width limit: a view that can grow sideways, or a width not known yet.
    package static let unbounded = WidthClass(Double.infinity)

    /// Every bounded class, narrowest first.
    package static func all() -> [WidthClass] { floors.map { WidthClass($0) } }

    /// The class of a view `width` points wide: the band whose floor is the largest at or below it.
    /// Narrower than the first floor is the first band; infinite or not a number is ``unbounded``.
    package static func of(_ width: Double) -> WidthClass {
        if width.isNaN || width == Double.infinity { return unbounded }
        var floor = floors[0]
        for f in floors where f <= width {
            floor = f
        }
        return WidthClass(floor)
    }
}

/// What the planner knows about the view: a plain value, no handles to earlier layouts.
///
/// - `widthClass`: the class of the width the diagram may take.
/// - `minTextSize`: the readable fit's smallest body text, in points (11 by default, as the views'
///   readable fit): the diagram fits when it is at most `floor * fontSize / minTextSize` wide, so
///   fitting it to the width keeps text at least this size. 0 or less: any size fits.
/// - `streaming`: the source is still arriving. A direction flip, once made, then holds until the
///   source is complete (layout strategy doc, section 4.5).
package struct Viewport: Hashable, Sendable, CustomStringConvertible {
    package let widthClass: WidthClass
    package let minTextSize: Double
    package let streaming: Bool

    package init(_ widthClass: WidthClass, minTextSize: Double = Viewport.defaultMinTextSize, streaming: Bool = false) {
        self.widthClass = widthClass
        self.minTextSize = minTextSize
        self.streaming = streaming
    }

    /// The widest layout that fits `widthClass` with body text of `fontSize` at least `minTextSize`:
    /// the floor over the readable zoom (`minTextSize / fontSize`, at most 1). Infinite when the
    /// class is unbounded or any size is readable.
    package func budget(_ fontSize: Double) -> Double {
        if !widthClass.isBounded || !(minTextSize > 0.0) || !(fontSize > 0.0) { return Double.infinity }
        var zoom = minTextSize / fontSize
        if zoom > 1.0 { zoom = 1.0 }
        return widthClass.floor / zoom
    }

    package var description: String { "Viewport(\(widthClass), minTextSize=\(minTextSize), streaming=\(streaming))" }

    /// The readable fit's default: Apple's and Material's smallest text size.
    package static let defaultMinTextSize: Double = 11.0

    /// No width limit.
    package static let unbounded = Viewport(WidthClass.unbounded)
}

/// The planner's choice that the view keeps and passes back as the prior decision next time
/// (hysteresis: layout strategy doc, section 4.2). Only the flip needs it: once turned, a diagram
/// turns back only when it fits with room to spare, and never while streaming (`FlipPolicy`, the
/// rule every family that turns follows).
package struct AdaptationDecision: Hashable, Sendable, CustomStringConvertible {
    /// The diagram was turned to fit: drawn down instead of across (a mindmap as an outline), or an
    /// architecture diagram's grid turned across its diagonal (`FlipPolicy.canFlip`).
    package let flipped: Bool

    package init(flipped: Bool) {
        self.flipped = flipped
    }

    package var description: String { "AdaptationDecision(flipped=\(flipped))" }

    package static let none = AdaptationDecision(flipped: false)
    package static let flippedDecision = AdaptationDecision(flipped: true)
}

/// The names of the adaptations in ``AdaptationReport/adaptations``, in the order the planner tries them.
package enum Adaptations {
    /// Pele's tight spacing: half the node spacing, three quarters of the rank spacing, cluster padding 12.
    package static let compactSpacing = "compactSpacing"

    /// Long node and edge labels wrapped narrower (``AdaptationReport/wrapWidth``), with balanced lines.
    package static let wrapLabels = "wrapLabels"

    /// Nodes narrower than Mermaid's 120-point minimum width inside, down to the wrap width
    /// (``AdaptationReport/wrapWidth``), whether or not their labels were wrapped.
    package static let narrowNodes = "narrowNodes"

    /// A top-level LR flowchart drawn TB, or RL drawn BT (``AdaptationReport/direction``).
    package static let flipDirection = "flipDirection"

    /// A sequence diagram drawn without the participants' bottom row (Mermaid's `mirrorActors`): the
    /// view keeps the top row in sight instead (``Scene/stickyHeader``).
    package static let hideFooter = "hideFooter"

    /// A pie chart's legend drawn below the pie (Mermaid's `legendPosition: bottom`) where it was
    /// authored beside it, so the chart is about as wide as the pie alone; a fitted radar chart's legend
    /// below the chart instead of at its top right.
    package static let legendBelow = "legendBelow"

    /// A Gantt chart drawn for a phone: the task names in a column at the left that the view keeps in
    /// sight while the timeline scrolls sideways (``Scene/stickyColumn``), the time axis at the top
    /// (``Scene/stickyHeader``) and a section's name on a row of its own.
    package static let pinnedColumn = "pinnedColumn"

    /// A user journey's tasks stacked as cards down the width, each with its face and people, instead of Mermaid's row.
    package static let stackTasks = "stackTasks"

    /// A chart drawn as wide as the width class, its text sizes kept: a quadrant chart instead of Mermaid's
    /// 500 points, an XY chart instead of its 700 (crowded x-axis labels turned), a radar chart instead of
    /// its 700 (the radius as large as its labels leave room for), a Sankey diagram instead of its 600 (its
    /// labels wrapped between the columns and the chart taller to hold them), an info diagram on the left
    /// half of its 400 points, which holds its text, a treemap instead of its 1000 (taller, so its tiles
    /// keep their area).
    package static let fitChart = "fitChart"

    /// A block diagram's grids laid out fewer columns wide, down to one, so the blocks stack down the width.
    package static let reflowColumns = "reflowColumns"
    /// A packet diagram's fields packed into rows of fewer bits (a whole fraction of `bitsPerRow`), so the rows fit the width.
    package static let splitRows = "splitRows"

    /// An architecture diagram's grid turned across its diagonal, so a row of services runs down: each
    /// edge keeps the sides it joins, turned with the grid (left and top swap, right and bottom).
    package static let turnGrid = "turnGrid"
    /// A kanban board's columns folded into rows of as many as fit the width, each as wide as its row allows, instead of Mermaid's one row.
    package static let stackColumns = "stackColumns"
    /// A C4 diagram laid out for the width class: Mermaid's rows of elements wrapped at its floor, one
    /// boundary to a row, tighter margins, narrower elements where nesting needs it.
    package static let wrapRows = "wrapRows"
}
