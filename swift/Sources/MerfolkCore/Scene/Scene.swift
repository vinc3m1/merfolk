// The scene: an immutable draw list plus the element table. Internal tier (`package` access, Kotlin's
// @MerfolkInternal; ElementId strings are stable). Port changes line by line to Scene.kt.
//
// Kotlin's sealed interfaces are enums here; a case with several fields wraps a nested struct of the
// Kotlin class's name (`DrawOp.Rect`, `HitShape.Polyline`).

/// A stroke. An empty `dash` is solid; otherwise dash and gap lengths, repeating from the path start.
/// With a `gradient` the line is painted with it instead of `color`, which stays the colour a renderer
/// without gradients draws (a Sankey diagram's links).
package struct Stroke: Hashable, Sendable {
    package let color: ColorRef
    package let width: Double
    package let dash: [Double]
    package let gradient: StrokeGradient?

    package init(_ color: ColorRef, _ width: Double, _ dash: [Double], _ gradient: StrokeGradient? = nil) {
        self.color = color
        self.width = width
        self.dash = dash
        self.gradient = gradient
    }
}

/// A linear gradient across a stroke, in diagram points: `from` at (`x1`, `y1`) to `to` at (`x2`, `y2`),
/// each held past its end, as SVG's `linearGradient` with `gradientUnits="userSpaceOnUse"` and stops at
/// 0% and 100% paints it.
package struct StrokeGradient: Hashable, Sendable {
    package let x1: Double
    package let y1: Double
    package let x2: Double
    package let y2: Double
    package let from: ColorRef
    package let to: ColorRef

    package init(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ from: ColorRef, _ to: ColorRef) {
        self.x1 = x1
        self.y1 = y1
        self.x2 = x2
        self.y2 = y2
        self.from = from
        self.to = to
    }
}

/// One path command. Coordinates are diagram points.
package enum PathCommand: Hashable, Sendable {
    case moveTo(x: Double, y: Double)
    case lineTo(x: Double, y: Double)
    /// A cubic Bézier curve from the current point to (`x`, `y`), with control points 1 and 2.
    case cubicTo(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double)
    case close
}

/// One line of a text run, already wrapped and placed by the core. Renderers never re-wrap.
package struct TextLine: Hashable, Sendable {
    /// UTF-16 range of the line in `DrawOp.Text.text`, trailing spaces included, `\n` excluded.
    package let start: Int
    package let end: Int
    /// Left edge of the line (lines are centred in the box).
    package let x: Double
    /// Baseline, in diagram points.
    package let baseline: Double
    /// Width without trailing spaces, as measured.
    package let width: Double
    /// The line's paragraph runs right to left, as measured: draw it in that direction from `x`.
    package let rtl: Bool
    /// The line ends inside a word too wide for a line of its own: draw a hyphen after its text (``Line/hyphen``).
    package let hyphen: Bool

    package init(_ start: Int, _ end: Int, _ x: Double, _ baseline: Double, _ width: Double, _ rtl: Bool = false, _ hyphen: Bool = false) {
        self.start = start
        self.end = end
        self.x = x
        self.baseline = baseline
        self.width = width
        self.rtl = rtl
        self.hyphen = hyphen
    }
}

/// A draw operation. Fill before stroke; a nil paint is not drawn.
package enum DrawOp: Hashable, Sendable {
    /// The ops of one element. An element may own more than one group (an edge's line and its label).
    case group(Group)
    case path(Path)
    case rect(Rect)
    case ellipse(Ellipse)
    case text(Text)

    package struct Group: Hashable, Sendable {
        package let elementId: String
        package let ops: [DrawOp]

        package init(_ elementId: String, _ ops: [DrawOp]) {
            self.elementId = elementId
            self.ops = ops
        }
    }

    package struct Path: Hashable, Sendable {
        package let commands: [PathCommand]
        package let fill: ColorRef?
        package let stroke: Stroke?

        package init(_ commands: [PathCommand], _ fill: ColorRef?, _ stroke: Stroke?) {
            self.commands = commands
            self.fill = fill
            self.stroke = stroke
        }
    }

    /// A rectangle, rounded when `cornerRadius` is above 0 (circular corners).
    package struct Rect: Hashable, Sendable {
        package let x: Double
        package let y: Double
        package let width: Double
        package let height: Double
        package let cornerRadius: Double
        package let fill: ColorRef?
        package let stroke: Stroke?

        package init(
            _ x: Double, _ y: Double, _ width: Double, _ height: Double, _ cornerRadius: Double, _ fill: ColorRef?, _ stroke: Stroke?
        ) {
            self.x = x
            self.y = y
            self.width = width
            self.height = height
            self.cornerRadius = cornerRadius
            self.fill = fill
            self.stroke = stroke
        }
    }

    package struct Ellipse: Hashable, Sendable {
        package let centerX: Double
        package let centerY: Double
        package let radiusX: Double
        package let radiusY: Double
        package let fill: ColorRef?
        package let stroke: Stroke?

        package init(_ centerX: Double, _ centerY: Double, _ radiusX: Double, _ radiusY: Double, _ fill: ColorRef?, _ stroke: Stroke?) {
            self.centerX = centerX
            self.centerY = centerY
            self.radiusX = radiusX
            self.radiusY = radiusY
            self.fill = fill
            self.stroke = stroke
        }
    }

    /// Measured text. `box` is the measured box; `lines` carry their own positions. `size` is the
    /// design size the measurer was given; the measurer applied any font scaling. `weight`, `spans`
    /// and `direction` are the request's: renderers style runs with ``TextSpan/styleRuns(_:weight:spans:)``.
    package struct Text: Hashable, Sendable {
        package let text: String
        package let size: Double
        package let weight: Int
        package let color: ColorRef
        package let box: Box
        package let lines: [TextLine]
        package let spans: [TextSpan]
        package let direction: TextDirection
        /// When set, turns the text as laid out about a point: a git graph's commit labels, and a quadrant
        /// chart's y-axis labels, -90 degrees about the centre of `box`. `box` and `lines` are before the turn.
        package let rotation: TextRotation?

        package init(
            _ text: String, _ size: Double, _ weight: Int, _ color: ColorRef, _ box: Box, _ lines: [TextLine],
            _ spans: [TextSpan] = [], _ direction: TextDirection = .auto, rotation: TextRotation? = nil
        ) {
            self.text = text
            self.size = size
            self.weight = weight
            self.color = color
            self.box = box
            self.lines = lines
            self.spans = spans
            self.direction = direction
            self.rotation = rotation
        }
    }
}

/// A turn of a `DrawOp.Text` by `degrees` about (`pivotX`, `pivotY`), in diagram points: positive turns
/// clockwise on screen (y grows downwards), as SVG's `rotate()` does. Renderers turn the context about
/// the pivot, then draw the text as laid out.
package struct TextRotation: Hashable, Sendable {
    package let degrees: Double
    package let pivotX: Double
    package let pivotY: Double

    package init(_ degrees: Double, _ pivotX: Double, _ pivotY: Double) {
        self.degrees = degrees
        self.pivotX = pivotX
        self.pivotY = pivotY
    }
}

package enum ElementKind: Hashable, Sendable {
    case node
    case edge
    case cluster
}

/// The area that counts as the element for taps.
package enum HitShape: Hashable, Sendable {
    case roundedRect(RoundedRect)
    case ellipse(Ellipse)
    /// A closed polygon.
    case polygon(Polygon)
    /// An open polyline, `halfWidth` either side of the line.
    case polyline(Polyline)

    package struct RoundedRect: Hashable, Sendable {
        package let box: Box
        package let cornerRadius: Double

        package init(_ box: Box, _ cornerRadius: Double) {
            self.box = box
            self.cornerRadius = cornerRadius
        }
    }

    package struct Ellipse: Hashable, Sendable {
        package let centerX: Double
        package let centerY: Double
        package let radiusX: Double
        package let radiusY: Double

        package init(_ centerX: Double, _ centerY: Double, _ radiusX: Double, _ radiusY: Double) {
            self.centerX = centerX
            self.centerY = centerY
            self.radiusX = radiusX
            self.radiusY = radiusY
        }
    }

    package struct Polygon: Hashable, Sendable {
        package let points: [Point]

        package init(_ points: [Point]) {
            self.points = points
        }
    }

    package struct Polyline: Hashable, Sendable {
        package let points: [Point]
        package let halfWidth: Double

        package init(_ points: [Point], _ halfWidth: Double) {
            self.points = points
            self.halfWidth = halfWidth
        }
    }
}

/// One row of the element table.
///
/// `bounds` is the element's drawn extent, without shadow. `labelBounds` is an edge's label box, hit
/// before the edge line; nil for nodes, clusters and unlabelled edges. `accessibilityOrder` is the
/// reading position, 0 first. `parent` is the id of the cluster a node or cluster is directly in; nil
/// at the top level and for edges. `click` is a node's `click` link or callback, for the host with the
/// tap (never followed); `tooltip` its `click` tooltip.
package struct SceneElement: Hashable, Sendable {
    package let id: String
    package let kind: ElementKind
    package let bounds: Box
    package let hitShape: HitShape
    package let labelBounds: Box?
    package let accessibilityLabel: String
    package let accessibilityOrder: Int
    package let parent: String?
    package let sourceRange: SourceRange
    package let click: FlowClick?
    package let tooltip: String?

    package init(
        _ id: String, _ kind: ElementKind, _ bounds: Box, _ hitShape: HitShape, _ labelBounds: Box?, _ accessibilityLabel: String,
        _ accessibilityOrder: Int, _ parent: String?, _ sourceRange: SourceRange, click: FlowClick? = nil, tooltip: String? = nil
    ) {
        self.id = id
        self.kind = kind
        self.bounds = bounds
        self.hitShape = hitShape
        self.labelBounds = labelBounds
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityOrder = accessibilityOrder
        self.parent = parent
        self.sourceRange = sourceRange
        self.click = click
        self.tooltip = tooltip
    }
}

/// Everything a renderer and a view need. Colours are tokens looked up in `light` or `dark`, so a
/// scheme switch is a repaint; element styles (`classDef`, `style`, `linkStyle`) are literals, the same
/// in both.
/// The part of a scene a view pins to the top of what it shows once the scene's own copy has scrolled
/// out of sight: the ops between `top` and `bottom` (diagram points), drawn again over a band of the
/// `background` colour that spans the scene's width, moved down by how far the scene has scrolled past
/// `top` (and sideways with it). The ops are the same as those in `Scene.ops`.
package struct StickyHeader: Hashable, Sendable {
    package let top: Double
    package let bottom: Double
    package let ops: [DrawOp]

    package init(_ top: Double, _ bottom: Double, _ ops: [DrawOp]) {
        self.top = top
        self.bottom = bottom
        self.ops = ops
    }
}

/// The part of a scene a view pins to the left of what it shows once the scene's own copy has scrolled
/// out of sight sideways: the ops between `left` and `right` (diagram points), drawn again over a band
/// of the `background` colour that spans the scene's height, moved right by how far the scene has
/// scrolled past `left` (and up and down with it), at most until `right` reaches the scene's right
/// edge. The ops are the column's: its labels as in `Scene.ops`, over its part of the row bands, so
/// the band looks like the column it repeats. A Gantt chart's task names on a phone (layout strategy
/// doc, section 4.4).
///
/// `corner` is the column's part of `Scene.stickyHeader` (its background and rules, without the header's
/// text), drawn after the column, moved right as the column is and down as the header is, so the
/// header's text never shows over the column and the column never shows over the header.
package struct StickyColumn: Hashable, Sendable {
    package let left: Double
    package let right: Double
    package let ops: [DrawOp]
    package let corner: [DrawOp]

    package init(_ left: Double, _ right: Double, _ ops: [DrawOp], corner: [DrawOp] = []) {
        self.left = left
        self.right = right
        self.ops = ops
        self.corner = corner
    }
}

package struct Scene: Hashable, Sendable {
    package let width: Double
    package let height: Double
    /// The theme's palettes with the source's `themeVariables` resolved in (`sourceTheme`).
    package let light: Palette
    package let dark: Palette
    /// Groups in draw order: clusters (outer before inner), then edge lines, then cluster titles that
    /// an edge runs through, then edge labels, then nodes. Each group is an element's; a sequence
    /// diagram's title is a text op outside any group.
    package let ops: [DrawOp]
    /// Nodes in model order, then edges in model order, then clusters in model order.
    package let elements: [SceneElement]
    package let report: AdaptationReport
    /// The diagram's accessibility label: `accTitle`, else the frontmatter `title`; nil for none.
    package let accessibilityTitle: String?
    /// The diagram's accessibility description: `accDescr`; nil for none.
    package let accessibilityDescription: String?
    /// The source's `themeVariables` (theming doc, precedence level 3), for a view to resolve again above
    /// its host colours, or to leave out when the host ignores the source theme.
    package let sourceTheme: [ThemeOverride]
    /// A band at the top that a view keeps in sight while the diagram scrolls up (a sequence diagram's
    /// participant row), or nil. Layout strategy doc, section 4.4.
    package let stickyHeader: StickyHeader?
    /// A band at the left that a view keeps in sight while the diagram scrolls sideways (a Gantt chart's
    /// task names on a phone), or nil. Drawn over `stickyHeader` where the two meet.
    package let stickyColumn: StickyColumn?

    package init(
        _ width: Double, _ height: Double, _ light: Palette, _ dark: Palette, _ ops: [DrawOp], _ elements: [SceneElement],
        _ report: AdaptationReport, accessibilityTitle: String? = nil, accessibilityDescription: String? = nil,
        sourceTheme: [ThemeOverride] = [], stickyHeader: StickyHeader? = nil, stickyColumn: StickyColumn? = nil
    ) {
        self.stickyHeader = stickyHeader
        self.stickyColumn = stickyColumn
        self.width = width
        self.height = height
        self.light = light
        self.dark = dark
        self.ops = ops
        self.elements = elements
        self.report = report
        self.accessibilityTitle = accessibilityTitle
        self.accessibilityDescription = accessibilityDescription
        self.sourceTheme = sourceTheme
    }

    /// The element at (`x`, `y`), within `tolerance` diagram points; see ``HitTest``.
    package func hitTest(_ x: Double, _ y: Double, _ tolerance: Double) -> String? { HitTest.hitTest(elements, x, y, tolerance) }

    /// The elements in reading order, for screen readers: by ``SceneElement/accessibilityOrder``, ties
    /// (none in a built scene) kept in table order. Views build their accessibility tree from this.
    package func accessibilityOrder() -> [SceneElement] {
        var order: [Int] = []
        order.reserveCapacity(elements.count)
        for i in elements.indices { order.append(i) }
        // parity: a total order: the index breaks ties.
        let sorted = order.sorted { a, b in
            let oa = elements[a].accessibilityOrder
            let ob = elements[b].accessibilityOrder
            return oa != ob ? oa < ob : a < b
        }
        var result: [SceneElement] = []
        result.reserveCapacity(sorted.count)
        for i in sorted { result.append(elements[i]) }
        return result
    }
}
