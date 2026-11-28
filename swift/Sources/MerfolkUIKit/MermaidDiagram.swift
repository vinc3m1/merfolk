// The public diagram, element, tap and state types: stable tier. Mirrors merfolk-android's
// MermaidDiagram.kt.
#if canImport(UIKit)
import CoreGraphics
@_spi(Preview) import MerfolkCore

/// What kind of element was tapped or focused. A `cluster` is a subgraph's box.
public enum MermaidElementKind: Hashable, Sendable {
    case node
    case edge
    case cluster
}

/// One element of a drawn diagram, in diagram points, unscaled.
public struct MermaidElement: Hashable, Sendable, Identifiable, CustomStringConvertible {
    /// The stable element id, such as `node:A` or `edge:A->B#0`.
    public let id: String
    public let kind: MermaidElementKind
    /// What a screen reader says for it.
    public let label: String
    /// The drawn extent in diagram points, label included, shadow not.
    public let frame: CGRect
    /// An edge's label box in diagram points (hit before the edge line), or nil for nodes and edges
    /// without a label. Hosts can anchor a popup or highlight to it.
    public let labelFrame: CGRect?
    /// Reading position, 0 first.
    public let order: Int
    public let sourceRange: SourceRange
    /// A node's `click` link (after Mermaid's URL sanitising), or nil. merfolk never opens it.
    public fileprivate(set) var link: String? = nil
    /// The link's target as written (`_blank`, `_self`, …), or nil.
    public fileprivate(set) var linkTarget: String? = nil
    /// A node's `click` tooltip, or nil.
    public fileprivate(set) var tooltip: String? = nil
    /// The callback a node's `click` names, or nil. merfolk never calls it.
    public fileprivate(set) var callback: String? = nil
    /// The callback's arguments as Mermaid passes them (the node id when there are none).
    public fileprivate(set) var callbackArguments: [String] = []

    public var description: String { "MermaidElement(\(id), \(kind), \"\(label)\")" }
}

/// A tap on a diagram element. merfolk never acts on it; the host decides, and a `click` link or
/// callback in the source is only data here: merfolk never opens the link or runs anything.
public struct MermaidTapEvent: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let kind: MermaidElementKind
    public let label: String
    public let sourceRange: SourceRange
    /// The element's drawn extent in diagram points, unscaled.
    public let frame: CGRect
    /// An edge's label box in diagram points, or nil.
    public let labelFrame: CGRect?
    /// The node's `click` link (Mermaid sanitises it: `javascript:` becomes `about:blank`), or nil.
    public let link: String?
    /// The link's target as written (`_blank`, `_self`, `_parent`, `_top`), or nil.
    public let linkTarget: String?
    /// The node's `click` tooltip, or nil.
    public let tooltip: String?
    /// The callback the node's `click` names, or nil.
    public let callback: String?
    /// The callback's arguments, as Mermaid would pass them.
    public let callbackArguments: [String]

    public init(_ element: MermaidElement) {
        id = element.id
        kind = element.kind
        label = element.label
        sourceRange = element.sourceRange
        frame = element.frame
        labelFrame = element.labelFrame
        link = element.link
        linkTarget = element.linkTarget
        tooltip = element.tooltip
        callback = element.callback
        callbackArguments = element.callbackArguments
    }

    public var description: String {
        "MermaidTapEvent(\(id), \(kind), \"\(label)\"" + (link.map { ", link=\($0)" } ?? "")
            + (callback.map { ", callback=\($0)" } ?? "") + ")"
    }
}

/// A rendered diagram: the core's scene plus what a view needs to show it. Immutable; one diagram
/// draws in light and in dark without being rebuilt. Equality is identity.
public final class MermaidDiagram: Hashable, Sendable {
    package let scene: Scene
    /// Warnings from lenient parsing (a ready diagram has no errors). Empty while streaming: problems
    /// are held back until the source is complete.
    public let diagnostics: [Diagnostic]
    /// True while the source is still streaming in: this is the diagram up to the last complete
    /// statement.
    public let isPartial: Bool
    /// Every element in reading order (the core's `Scene.accessibilityOrder()`).
    public let elements: [MermaidElement]
    /// The stream of the request it answers, for the next render's prior decision.
    let stream: Int
    /// The content (its ``MermaidStream``) it shows: a view keeps it behind an error only for the same content.
    let lineage: Int
    /// The renderer's paths and lines for `scene`, made off the main thread with it by the measurer that
    /// measured it; nil for a diagram a renderer prepares itself on first draw.
    let prepared: PreparedScene?

    package init(_ scene: Scene, _ diagnostics: [Diagnostic], isPartial: Bool = false, stream: Int = 0, lineage: Int = 0, prepared: PreparedScene? = nil) {
        self.scene = scene
        self.diagnostics = diagnostics
        self.isPartial = isPartial
        self.stream = stream
        self.lineage = lineage
        self.prepared = prepared
        self.elements = Self.buildElements(scene)
    }

    /// What the view's adaptation changed to fit its width, in the order of
    /// ``MermaidAdaptationKind``. Empty when the diagram is as authored. A host can offer "Show as
    /// authored" with ``MermaidAdaptation/asAuthored``.
    public var adaptations: [MermaidAdaptationKind] { scene.report.adaptations.compactMap { MermaidAdaptationKind(rawValue: $0) } }

    /// True for a diagram with a row the views keep in sight while it scrolls up (a sequence diagram's
    /// participants); a custom view draws it with ``SceneRenderer/drawStickyHeader(_:in:style:dark:fit:shift:width:)``.
    public var hasStickyHeader: Bool { scene.stickyHeader != nil }

    /// True for a diagram with a column the views keep in sight while it scrolls sideways (a Gantt
    /// chart's task names on a phone); a custom view draws it with
    /// ``SceneRenderer/drawStickyColumn(_:in:style:dark:fit:shift:headerShift:height:)``, after the header.
    public var hasStickyColumn: Bool { scene.stickyColumn != nil }

    /// The planner's choice, passed back as the prior decision when the same stream renders again.
    var decision: AdaptationDecision { scene.report.decision }

    /// The diagram's natural size in points. Views scale it down to fit, never up.
    public var width: Double { scene.width }
    public var height: Double { scene.height }
    public var size: CGSize { CGSize(width: scene.width, height: scene.height) }

    /// The element at (`x`, `y`) in diagram points, within `tolerance` points, or nil (core hit testing).
    public func hitTest(x: Double, y: Double, tolerance: Double) -> MermaidElement? {
        guard let id = scene.hitTest(x, y, tolerance) else { return nil }
        // Ids compare by UTF-16 code units, as the core and Kotlin compare them.
        return elements.first { $0.id.utf16.elementsEqual(id.utf16) }
    }

    /// The source's accessibility title: `accTitle`, else the frontmatter `title`; nil when it has none.
    public var accessibilityTitle: String? { scene.accessibilityTitle }

    /// The source's accessibility description (`accDescr`), or nil. Views give it as the accessibility hint.
    public var accessibilityDescription: String? { scene.accessibilityDescription }

    /// What VoiceOver says for the whole diagram: its `accessibilityTitle`, else the `summary`.
    public var accessibilityLabel: String { scene.accessibilityTitle ?? summary }

    /// A short description of the whole diagram, for the container's accessibility label.
    public var summary: String {
        var nodes = 0
        var edges = 0
        var groups = 0
        for element in elements {
            switch element.kind {
            case .node: nodes += 1
            case .edge: edges += 1
            case .cluster: groups += 1
            }
        }
        return "Flowchart, \(nodes) \(nodes == 1 ? "node" : "nodes"), \(edges) \(edges == 1 ? "connection" : "connections")"
            + (groups == 0 ? "" : ", \(groups) \(groups == 1 ? "group" : "groups")")
    }

    public static func == (lhs: MermaidDiagram, rhs: MermaidDiagram) -> Bool { lhs === rhs }

    public func hash(into hasher: inout Hasher) { hasher.combine(ObjectIdentifier(self)) }

    private static func buildElements(_ scene: Scene) -> [MermaidElement] {
        scene.accessibilityOrder().map { e in
            MermaidElement(
                id: e.id,
                kind: kind(e.kind),
                label: e.accessibilityLabel,
                frame: rect(e.bounds),
                labelFrame: e.labelBounds.map(rect),
                order: e.accessibilityOrder,
                sourceRange: e.sourceRange,
                link: e.click?.link,
                linkTarget: e.click?.target,
                tooltip: e.tooltip,
                callback: e.click?.callback,
                callbackArguments: e.click?.callbackArgs ?? []
            )
        }
    }

    private static func kind(_ k: ElementKind) -> MermaidElementKind {
        switch k {
        case .node: .node
        case .edge: .edge
        case .cluster: .cluster
        }
    }

    private static func rect(_ box: Box) -> CGRect { CGRect(x: box.x, y: box.y, width: box.width, height: box.height) }
}

/// What a Mermaid view shows (native architecture doc, section 8).
public enum MermaidState: Hashable, Sendable, CustomStringConvertible {
    /// Nothing to draw yet: no source, a header only, or the first render is still running.
    /// `estimate` is the core's `estimatedSize` guess (points, natural size) so list rows do not jump.
    case placeholder(estimate: EstimatedSize)
    case ready(MermaidDiagram)
    /// The source could not be drawn. `lastGood` is the previous diagram, if any, and is still shown.
    case failed(diagnostics: [Diagnostic], lastGood: MermaidDiagram?)

    /// The diagram on screen: the ready one, or the last good one behind an error.
    public var diagram: MermaidDiagram? {
        switch self {
        case .ready(let diagram): diagram
        case .failed(_, let lastGood): lastGood
        case .placeholder: nil
        }
    }

    /// For `.placeholder`, the guessed height in points when shown `width` points wide (scaled down to
    /// fit, never up; the natural height for an infinite width); nil otherwise.
    public func estimatedHeight(width: Double = .infinity) -> Double? {
        guard case .placeholder(let estimate) = self else { return nil }
        return estimate.fitted(width).height
    }

    /// For `.failed`, the first error as one line; nil otherwise.
    public var message: String? {
        guard case .failed(let diagnostics, _) = self else { return nil }
        guard let first = diagnostics.first else { return "Could not draw the diagram" }
        return "\(first.code): \(first.message) (line \(first.range.startLine))"
    }

    public var description: String {
        switch self {
        case .placeholder(let estimate): "Placeholder(estimate=\(estimate))"
        case .ready(let diagram): "Ready(\(diagram.width) x \(diagram.height))"
        case .failed(_, let lastGood): "Failed(\(message ?? ""), lastGood=\(lastGood != nil))"
        }
    }
}

/// How a diagram sits in a view's bounds: scaled down to fit, never up past 1x, and centred.
/// Scaling is a view transform, never a re-layout (native architecture doc, section 8, "Sizing").
public struct DiagramFit: Hashable, Sendable {
    /// View points per diagram point, at most 1.
    public let scale: CGFloat
    /// Left edge of the diagram in the view, in points.
    public let offsetX: CGFloat
    /// Top edge of the diagram in the view, in points.
    public let offsetY: CGFloat

    /// A view point in diagram points.
    public func toDiagram(_ point: CGPoint) -> CGPoint {
        let s = scale > 0 ? scale : 1
        return CGPoint(x: (point.x - offsetX) / s, y: (point.y - offsetY) / s)
    }

    /// A diagram rectangle in view points.
    public func toView(_ rect: CGRect) -> CGRect {
        CGRect(x: rect.minX * scale + offsetX, y: rect.minY * scale + offsetY, width: rect.width * scale, height: rect.height * scale)
    }

    /// The element under view point `point` as drawn, with a diagram's pinned header and column
    /// (``MermaidDiagram/hasStickyHeader``, ``MermaidDiagram/hasStickyColumn``) where
    /// ``SceneRenderer/drawStickyHeader(_:in:style:dark:fit:shift:width:)`` and
    /// ``SceneRenderer/drawStickyColumn(_:in:style:dark:fit:shift:headerShift:height:)`` draw them for
    /// the same `visibleLeft` and `visibleTop` (view points): a tap on a pinned label hits that label's
    /// element, and what a pinned band covers is never hit through it (the corner where the two meet
    /// hits nothing). `tolerance` is in points on screen. Mirrors merfolk-android's `DiagramFit.hitTest`.
    public func hitTest(_ diagram: MermaidDiagram, at point: CGPoint, tolerance: CGFloat, visibleLeft: CGFloat, visibleTop: CGFloat) -> MermaidElement? {
        let scene = diagram.scene
        var dy: CGFloat = 0
        var dx: CGFloat = 0
        if let h = scene.stickyHeader { dy = SceneRenderer.pin(h.top, h.bottom, scene.height, origin: offsetY, scale: scale, visible: visibleTop) }
        if let c = scene.stickyColumn { dx = SceneRenderer.pin(c.left, c.right, scene.width, origin: offsetX, scale: scale, visible: visibleLeft) }
        let p = toDiagram(point)
        // Screen points to diagram points: divide by the zoom scale.
        let t = Double(scale > 0 ? tolerance / scale : tolerance)
        let px = Double(p.x)
        let py = Double(p.y)
        var inHeader = false
        var inColumn = false
        if let h = scene.stickyHeader, dy > 0 { inHeader = py >= h.top + Double(dy) && py <= h.bottom + Double(dy) }
        if let c = scene.stickyColumn, dx > 0 { inColumn = px >= c.left + Double(dx) && px <= c.right + Double(dx) }
        if inHeader && inColumn { return nil }
        if inHeader, let h = scene.stickyHeader {
            guard let hit = diagram.hitTest(x: px, y: py - Double(dy), tolerance: t) else { return nil }
            return Double(hit.frame.minY) <= h.bottom && Double(hit.frame.maxY) >= h.top ? hit : nil
        }
        if inColumn, let c = scene.stickyColumn {
            guard let hit = diagram.hitTest(x: px - Double(dx), y: py, tolerance: t) else { return nil }
            return Double(hit.frame.minX) <= c.right && Double(hit.frame.maxX) >= c.left ? hit : nil
        }
        return diagram.hitTest(x: px, y: py, tolerance: t)
    }

    /// The fit of a `width` x `height` diagram into `bounds`.
    public static func of(width: Double, height: Double, in bounds: CGSize) -> DiagramFit {
        var zoom = 1.0
        if width > 0.0 && Double(bounds.width) < width { zoom = Double(bounds.width) / width }
        if height > 0.0 && Double(bounds.height) < height * zoom { zoom = Double(bounds.height) / height }
        if zoom < 0.0 { zoom = 0.0 }
        let offsetX = (Double(bounds.width) - width * zoom) / 2.0
        let offsetY = (Double(bounds.height) - height * zoom) / 2.0
        return DiagramFit(scale: CGFloat(zoom), offsetX: CGFloat(offsetX), offsetY: CGFloat(offsetY))
    }

    /// The size a diagram asks for: its natural width capped at `maxWidth` (unbounded when nil),
    /// and the height that follows from that width.
    public static func desiredSize(width: Double, height: Double, maxWidth: CGFloat?) -> CGSize {
        var w = width
        if let maxWidth, maxWidth.isFinite, Double(maxWidth) < w { w = Double(maxWidth) }
        if w < 0 { w = 0 }
        let zoom = width > 0.0 && w < width ? w / width : 1.0
        let h = height * zoom
        return CGSize(width: w, height: h < 0 ? 0 : h)
    }
}
#endif
