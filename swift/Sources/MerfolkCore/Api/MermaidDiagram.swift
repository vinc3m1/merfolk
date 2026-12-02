// The public diagram, element, tap, press and state values: stable tier. Platform-neutral, so every view (and
// a later one on another platform) gives back the same values; drawing and rendering are in the UI
// modules, as extensions. Port changes line by line to MermaidDiagram.kt.

/// What shape of element was tapped or focused: a box (``node``), a line (``edge``) or a box that
/// holds others (``cluster``, a subgraph's). An open value, so a later version can add kinds without
/// breaking hosts (keep a `default` branch); what the element is in its diagram is
/// ``MermaidElement/role``.
public struct MermaidElementKind: Hashable, Sendable, RawRepresentable, CustomStringConvertible {
    public let rawValue: String

    public init(rawValue: String) {
        self.rawValue = rawValue
    }

    public var description: String { rawValue }

    public static let node = MermaidElementKind(rawValue: "node")
    public static let edge = MermaidElementKind(rawValue: "edge")
    public static let cluster = MermaidElementKind(rawValue: "cluster")
}

/// A rectangle: ``left``, ``top`` is the top-left corner, ``width`` and ``height`` its size. In
/// diagram points for an element's own box (unscaled), in the view's points for a box on screen.
/// MerfolkUIKit converts with `cgRect` and `MermaidBounds(_:)` from a `CGRect`.
public struct MermaidBounds: Hashable, Sendable, Codable, CustomStringConvertible {
    public let left: Double
    public let top: Double
    public let width: Double
    public let height: Double

    public init(left: Double, top: Double, width: Double, height: Double) {
        self.left = left
        self.top = top
        self.width = width
        self.height = height
    }

    /// The right edge: ``left`` + ``width``.
    public var right: Double { left + width }

    /// The bottom edge: ``top`` + ``height``.
    public var bottom: Double { top + height }

    public var description: String { "MermaidBounds(\(left), \(top), \(width) x \(height))" }

    static func of(_ box: Box) -> MermaidBounds { MermaidBounds(left: box.x, top: box.y, width: box.width, height: box.height) }
}

/// One element of a drawn diagram, in diagram points, unscaled.
public struct MermaidElement: Hashable, Sendable, Identifiable, CustomStringConvertible {
    /// The stable element id, such as `node:A` or `edge:A->B#0`.
    public let id: String
    /// Its shape: a node, an edge or a cluster.
    public let kind: MermaidElementKind
    /// What it is in its diagram: a pie chart's slice, a sequence diagram's message, a flowchart's
    /// node (``ElementRole``).
    public let role: ElementRole
    /// What a screen reader says for it.
    public let label: String
    /// The drawn extent in diagram points, label included, shadow not.
    public let bounds: MermaidBounds
    /// An edge's label box in diagram points (hit before the edge line), or nil for nodes and edges
    /// without a label. Hosts can anchor a popup or highlight to it.
    public let labelBounds: MermaidBounds?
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

/// A tap on a diagram element (or an activation through VoiceOver). merfolk never acts on it; the
/// host decides, and a `click` link or callback in the source is only data here: merfolk never opens
/// the link or runs anything.
///
/// ``x``, ``y`` and ``viewBounds`` are in the view's own points (`MermaidUIView`'s bounds; the
/// SwiftUI `MermaidView`'s local space; pixels on Android), under the zoom and scroll at the time of
/// the tap, so a host can anchor a popover or a highlight without knowing the transform. The
/// element's own geometry, in diagram points, is on ``element``. MerfolkUIKit gives the same as
/// CoreGraphics values: `location` and `viewFrame`.
public struct MermaidTapEvent: Hashable, Sendable, CustomStringConvertible {
    /// The element tapped: its id, kind, role, label, bounds and `click` data.
    public let element: MermaidElement
    /// Where the tap was, in view points; for a VoiceOver activation, the centre of ``viewBounds``.
    public let x: Double
    /// The same, down.
    public let y: Double
    /// The element's drawn extent in view points (it can reach past the view when zoomed in).
    public let viewBounds: MermaidBounds

    /// A tap at view point (`x`, `y`) on `element`, whose box under the current transform is `viewBounds`. For the views.
    package init(_ element: MermaidElement, x: Double, y: Double, viewBounds: MermaidBounds) {
        self.element = element
        self.x = x
        self.y = y
        self.viewBounds = viewBounds
    }

    /// A VoiceOver activation of `element`, whose box is `viewBounds`: at its centre. For the views.
    package static func centred(_ element: MermaidElement, viewBounds: MermaidBounds) -> MermaidTapEvent {
        MermaidTapEvent(element, x: (viewBounds.left + viewBounds.right) / 2.0, y: (viewBounds.top + viewBounds.bottom) / 2.0, viewBounds: viewBounds)
    }

    /// ``element``'s id, such as `node:A`.
    public var id: String { element.id }
    public var kind: MermaidElementKind { element.kind }
    public var role: ElementRole { element.role }
    public var label: String { element.label }
    public var sourceRange: SourceRange { element.sourceRange }
    /// The element's drawn extent in diagram points, unscaled.
    public var bounds: MermaidBounds { element.bounds }
    /// An edge's label box in diagram points, or nil.
    public var labelBounds: MermaidBounds? { element.labelBounds }
    /// The node's `click` link (Mermaid sanitises it: `javascript:` becomes `about:blank`), or nil.
    public var link: String? { element.link }
    /// The link's target as written (`_blank`, `_self`, `_parent`, `_top`), or nil.
    public var linkTarget: String? { element.linkTarget }
    /// The node's `click` tooltip, or nil.
    public var tooltip: String? { element.tooltip }
    /// The callback the node's `click` names, or nil.
    public var callback: String? { element.callback }
    /// The callback's arguments, as Mermaid would pass them.
    public var callbackArguments: [String] { element.callbackArguments }

    public var description: String {
        "MermaidTapEvent(\(id), \(kind), \"\(label)\" at (\(x), \(y))" + (link.map { ", link=\($0)" } ?? "")
            + (callback.map { ", callback=\($0)" } ?? "") + ")"
    }
}

/// A tap on the diagram's empty space or a long press (or a VoiceOver action standing for one): what
/// the views give `onBackgroundTap` and `onLongPress`. merfolk never acts on one; the host decides,
/// such as opening ``diagram`` full screen or offering to copy or share it.
///
/// ``x``, ``y`` and ``viewBounds`` are in the view's own points (pixels on Android), under the zoom and
/// scroll at the time, as for ``MermaidTapEvent``. MerfolkUIKit gives the same as CoreGraphics values:
/// `location` and `viewFrame`.
public struct MermaidPressEvent: Hashable, Sendable, CustomStringConvertible {
    /// The diagram on screen: hand it to a viewer, or share it.
    public let diagram: MermaidDiagram
    /// The element long-pressed, or nil on empty space (always nil for a tap on empty space).
    public let element: MermaidElement?
    /// Where the press was, in view points; for a VoiceOver action, the centre of ``viewBounds``, or of
    /// the view with no element.
    public let x: Double
    /// The same, down.
    public let y: Double
    /// The element's drawn extent in view points, or nil with no element.
    public let viewBounds: MermaidBounds?

    /// A press at view point (`x`, `y`) on `element`, or on empty space (nil), whose box under the
    /// current transform is `viewBounds`. For the views.
    package init(diagram: MermaidDiagram, element: MermaidElement?, x: Double, y: Double, viewBounds: MermaidBounds?) {
        self.diagram = diagram
        self.element = element
        self.x = x
        self.y = y
        self.viewBounds = viewBounds
    }

    public var description: String { "MermaidPressEvent(\(element?.id ?? "empty space") at (\(x), \(y)))" }
}

/// A rendered diagram: the core's scene plus what a view needs to show it. Immutable; one diagram
/// draws in light and in dark without being rebuilt. Equality is identity. Drawing it and rendering
/// one with no view are in MerfolkUIKit (`render`, `renderSync`, `draw(in:)`, `image`, `imageSync`,
/// `size` and `accessibilityLabel`, as extensions).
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
    package let stream: Int
    /// The content it shows: a view keeps it behind an error only for the same content.
    package let lineage: Int
    /// The UI module's drawing of `scene`: its paths, text lines and the measurer that measured it.
    /// Opaque to the core; nil for a diagram a renderer prepares itself on first draw.
    package let drawing: (any Sendable)?
    /// What the diagram is: ``DiagramType``, such as `pie` or `sequence`.
    public let type: DiagramType
    /// The diagram's type and how many of its main elements it has (`Pie chart, 3 slices`), from the
    /// core, the same on Android: what VoiceOver says when the source has no title.
    public let summary: DiagramSummary

    package init(
        _ scene: Scene, _ diagnostics: [Diagnostic], isPartial: Bool = false, stream: Int = 0, lineage: Int = 0,
        drawing: (any Sendable)? = nil, type: DiagramType = DiagramType("diagram")
    ) {
        self.scene = scene
        self.diagnostics = diagnostics
        self.isPartial = isPartial
        self.stream = stream
        self.lineage = lineage
        self.drawing = drawing
        self.type = type
        self.summary = DiagramSummary.of(type, scene)
        self.elements = Self.buildElements(scene, type)
    }

    /// What the view's adaptation changed to fit its width, in the order of
    /// ``MermaidAdaptationKind``. Empty when the diagram is as authored. A host can offer "Show as
    /// authored" with ``MermaidAdaptation/asAuthored``.
    public var adaptations: [MermaidAdaptationKind] { scene.report.adaptations.map { MermaidAdaptationKind(rawValue: $0) } }

    /// True for a diagram with a row the views keep in sight while it scrolls up (a sequence diagram's
    /// participants); a custom view draws it with MerfolkUIKit's `SceneRenderer.drawStickyHeader`.
    public var hasStickyHeader: Bool { scene.stickyHeader != nil }

    /// True for a diagram with a column the views keep in sight while it scrolls sideways (a Gantt
    /// chart's task names on a phone); a custom view draws it with MerfolkUIKit's
    /// `SceneRenderer.drawStickyColumn`, after the header.
    public var hasStickyColumn: Bool { scene.stickyColumn != nil }

    /// The planner's choice, passed back as the prior decision when the same stream renders again.
    package var decision: AdaptationDecision { scene.report.decision }

    /// The diagram's natural size in points. Views scale it down to fit, never up.
    public var width: Double { scene.width }
    public var height: Double { scene.height }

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

    /// What VoiceOver says for the whole diagram: its ``accessibilityTitle``, else the ``summary`` in
    /// `strings`' words. The views use their process-wide strings (`MermaidConfiguration.strings`:
    /// MerfolkUIKit's `diagram.accessibilityLabel`).
    public func accessibilityLabel(strings: MermaidStrings) -> String { scene.accessibilityTitle ?? strings.summary(summary) }

    public static func == (lhs: MermaidDiagram, rhs: MermaidDiagram) -> Bool { lhs === rhs }

    public func hash(into hasher: inout Hasher) { hasher.combine(ObjectIdentifier(self)) }

    private static func buildElements(_ scene: Scene, _ type: DiagramType) -> [MermaidElement] {
        scene.accessibilityOrder().map { e in
            MermaidElement(
                id: e.id,
                kind: kind(e.kind),
                role: ElementRole.of(type, e.kind, e.id),
                label: e.accessibilityLabel,
                bounds: MermaidBounds.of(e.bounds),
                labelBounds: e.labelBounds.map(MermaidBounds.of),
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
}

/// What a Mermaid view shows (native architecture doc, section 8).
public enum MermaidState: Hashable, Sendable, CustomStringConvertible {
    /// Nothing to draw yet: no source, a header only, or the first render is still running.
    /// `estimate` is the core's `estimatedSize` guess (points, natural size) so list rows do not jump.
    /// `isDrawing` is true once a render the view asked for has not come back after a second: the
    /// default placeholder then shows a progress indicator and `MermaidStrings.drawing` ("Drawing…"),
    /// which VoiceOver announces once. A slow device only ever shows this: what fails a diagram is its
    /// work budget (`MF3004`), the same on every device.
    case placeholder(estimate: EstimatedSize, isDrawing: Bool = false)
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
        guard case .placeholder(let estimate, _) = self else { return nil }
        return estimate.fitted(width).height
    }

    /// True for a `.placeholder` whose render has been out over a second (``placeholder(estimate:isDrawing:)``).
    public var isDrawing: Bool {
        guard case .placeholder(_, let isDrawing) = self else { return false }
        return isDrawing
    }

    /// For `.failed`, why: the diagnostics, for an error view (the SwiftUI view's `error` slot gets it); nil otherwise.
    public var failure: MermaidFailure? {
        guard case .failed(let diagnostics, _) = self else { return nil }
        return MermaidFailure(diagnostics: diagnostics)
    }

    /// For `.failed`, the first error as one line (``MermaidFailure/message``); nil otherwise.
    public var message: String? { failure?.message }

    public var description: String {
        switch self {
        case .placeholder(let estimate, let isDrawing): isDrawing ? "Placeholder(estimate=\(estimate), isDrawing=true)" : "Placeholder(estimate=\(estimate))"
        case .ready(let diagram): "Ready(\(diagram.width) x \(diagram.height))"
        case .failed(_, let lastGood): "Failed(\(message ?? ""), lastGood=\(lastGood != nil))"
        }
    }
}
