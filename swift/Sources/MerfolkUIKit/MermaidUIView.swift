// The UIKit view: stable tier. Mirrors merfolk-android's MermaidView.kt.
#if canImport(UIKit)
import UIKit
@_spi(Preview) import MerfolkCore

/// Draws a Mermaid diagram (native architecture doc, section 8).
///
/// ``setSource(_:isComplete:contentID:)`` is cheap: the parse of what changed (the view's
/// ``MermaidStream`` decides whether a statement completed), measuring and layout all run on a render
/// pool of merfolk's own (two lanes, so one slow diagram does not hold up the others), never on the
/// main thread or Swift's shared pool; a source whose diagram was
/// drawn before (a cell scrolled back) is shown on the same frame from the parse and scene caches. One
/// render is in flight at a time; when it finishes, the newest source is rendered and anything in
/// between is skipped. A render is cancelled (inside the core, through its `Control`) when the view
/// leaves its window or its font or text size changes, and restarts when the view is back in a window;
/// one over its work budget fails (`MF3004`), the same on every device; a slow device only shows that it
/// is still drawing (``isDrawing``). States are
/// `.placeholder`, `.ready` and `.failed`; a failed render keeps drawing the last good diagram of the
/// same content, never another's (see ``setSource(_:isComplete:contentID:)``).
///
/// A very tall diagram never gets a backing store of its full size: the view and its pinned bands draw
/// only what shows of them, and the zoomed diagram is rasterised within a pixel budget, with what is on
/// screen drawn sharp over it.
///
/// The view's intrinsic size is the diagram's own size at the scale it rests at (``zoom``'s `fit`):
/// scaled down to fit the width it is given, never up, and with `.readable` (the default) never below
/// `minTextSize`; `sizeThatFits(_:)` answers the same for a proposed width. With `.contain` the
/// view takes the width it is given, and its height is the diagram's at the contained scale (or, in
/// `sizeThatFits(_:)`, the proposed height when one is given). A colour-scheme
/// change (style or trait collection) or a host-colour change is a repaint only: colours are looked
/// up when drawing. A Dynamic Type change measures and lays out again.
///
/// By default (``adaptation``) the diagram is laid out for the view's width: when it would not be
/// readable at that width, the planner tightens its spacing, wraps long labels narrower and turns a
/// left-to-right flowchart to run down, as far as needed (layout strategy doc, section 4.2). It plans
/// per width class, so a small resize only rescales.
///
/// Pan and zoom: the diagram sits in a scroll view inside this view. A diagram wider than the view
/// at its rest scale pans sideways, with deceleration, and opens centred on its first node;
/// pinch zooms (from the whole diagram in view up to ``zoom``'s `maxScale`) and double-tap steps
/// through fit, readable and a close-up; ``zoom``'s `gestures` turn the zoom, or every gesture, off.
/// A vertical drag the diagram cannot follow (always at the rest
/// scale, and at the top or bottom edge of a zoomed diagram) goes to an enclosing scroll view, so
/// the view sits in a list with no gesture fights. Zoom and pan are view transforms: they never
/// measure, lay out or rebuild the scene. Taps and VoiceOver follow the transform. The rules are
/// shared with the Android views: `docs/design/2026-11-21-pan-and-zoom.md`.
@MainActor
public final class MermaidUIView: UIView {
    /// The look. Changing `font`, `fontSize`, `sourceStyles` or `minFontSize` re-renders; anything else,
    /// `colors` and `contrast` included,
    /// repaints with the diagram already laid out.
    public var style = MermaidStyle() {
        didSet {
            guard style != oldValue else { return }
            #if DEBUG
            if style.colors != oldValue.colors { UnreadTokens.warn(style) }
            #endif
            if style.changesLayout(from: oldValue) {
                replaceMeasurer(makeMeasurer())
                restartRender()
                onLayoutStyleChange?()
            } else {
                repaint()
            }
        }
    }

    /// Called on the main thread when an element is tapped (or activated through VoiceOver). With
    /// none, VoiceOver offers no activation: the elements are not buttons or links.
    public var onTap: ((MermaidTapEvent) -> Void)? {
        didSet {
            // The SwiftUI view sets a new closure on every update: only a handler coming or going
            // changes the elements, and they are kept (VoiceOver's focus is on one of them).
            guard (onTap == nil) != (oldValue == nil), let children = accessibilityChildren else { return }
            for case let child as MermaidAccessibilityElement in children { child.accessibilityTraits = accessibilityTraits(for: child) }
        }
    }

    /// Called on the main thread when a tap hits no element (empty space, or farther than
    /// ``tapTolerance`` from every element) while a diagram is shown. The event has the diagram and no
    /// element. It waits for the double tap to fail exactly when ``onTap`` does (``zoom``'s `doubleTap`
    /// with `.panAndZoom`). VoiceOver has no empty space to activate, so while this is set every element
    /// carries a custom action that calls it (``MermaidStrings/backgroundTapAction``, "Open"), at the
    /// view's centre.
    public var onBackgroundTap: ((MermaidPressEvent) -> Void)? {
        didSet {
            // The SwiftUI view sets a new closure on every update: only a handler coming or going changes
            // the elements' actions, which they read when VoiceOver asks.
            guard (onBackgroundTap == nil) != (oldValue == nil), window != nil, UIAccessibility.isVoiceOverRunning else { return }
            UIAccessibility.post(notification: .layoutChanged, argument: nil)
        }
    }

    /// Called on the main thread when one finger stays down for the long-press duration without moving
    /// further than the system allows, on an element (the event's) or on empty space (none); VoiceOver's
    /// double-tap-and-hold makes one at the element's activation point. The rest of that touch is
    /// neither a tap nor a pan, and the list around the view does not scroll.
    ///
    /// The view has a long-press recognizer only while this is set: with none, a long hold is a tap, and
    /// a host's own long press (a cell's `UIContextMenuInteraction`, SwiftUI's `.contextMenu`) gets the
    /// touch, as on any view. Never on a placeholder, or an error with no diagram.
    public var onLongPress: ((MermaidPressEvent) -> Void)? {
        didSet {
            guard (onLongPress == nil) != (oldValue == nil) else { return }
            diagramTransform.updateLongPress()
        }
    }

    /// Called on the main thread whenever ``state`` changes.
    public var onStateChange: ((MermaidState) -> Void)?

    /// How far outside an element a tap still counts, in points on screen (not in the diagram).
    public var tapTolerance: CGFloat = 12

    /// How the diagram is first scaled into the view and which touches move it: `.inline` by default
    /// (the readable fit, pan and zoom, double tap on), `.fixed` for a picture, `.viewer` for a screen
    /// of its own. Set one field at a time (`view.zoom.gestures = .pan`, `view.zoom.maxScale = 3`) or a
    /// whole value (`view.zoom = .fixed`).
    ///
    /// - `fit`: `.readable` keeps labels at least `minTextSize` points at rest (11, the smallest size
    ///   Apple's interface guidelines use for body text, scaled by Dynamic Type with the labels) and
    ///   pans what does not fit; `.width` fits the width; `.contain` fills a view of its own, up to 2x
    ///   (``MermaidZoom/containMaxScale``) and `maxScale`.
    /// - `gestures`: `.panAndZoom` (pinch, double tap, pan and the VoiceOver zoom actions), `.pan` (a
    ///   diagram larger than the view pans, nothing zooms) or `.none` (no touch moves the diagram, and
    ///   every drag goes to the enclosing list). VoiceOver's scrolling and focus pan an overflowing
    ///   diagram whatever the gestures.
    /// - `doubleTap`: with `.panAndZoom`, a double tap zooms and a single tap waits for it to fail;
    ///   false, or other gestures, and taps fire at once.
    /// - `maxScale`: the largest pinch or double-tap zoom, in view points per diagram point (1 is the
    ///   diagram's natural size). Default 4, as on Android.
    ///
    /// A change is a new view transform and intrinsic size, never a re-layout, except that a new
    /// `minTextSize` plans an adaptive layout again. A new fit, or narrower gestures (`.panAndZoom` to
    /// `.pan` or `.none`, `.pan` to `.none`), returns to the initial fit.
    public var zoom: MermaidZoom = .inline {
        didSet {
            guard zoom != oldValue else { return }
            if zoom.returnsToFit(from: oldValue) { diagramTransform.forgetTransform(dropPending: false) }
            // Other gestures: a finger down does nothing more.
            if zoom.fit != oldValue.fit || zoom.gestures != oldValue.gestures || zoom.pan != oldValue.pan || zoom.doubleTap != oldValue.doubleTap {
                diagramTransform.loseGesture()
            }
            zoomOptionsChanged()
            // An adaptive layout is planned for the text size too.
            if zoom.minTextSize != oldValue.minTextSize && options.adaptation == .adaptive { submit() }
        }
    }

    /// Whether the diagram is laid out for the view's width (``MermaidAdaptation/adaptive``, the
    /// default) or exactly as the source asks (``MermaidAdaptation/asAuthored``), and the clock a Gantt
    /// chart's today line marks (``MermaidOptions/now``; merfolk never reads the clock). A new
    /// adaptation renders again; a new clock renders a Gantt chart again, and other diagrams ignore
    /// it. Set one field at a time (`view.options.adaptation = .asAuthored`) or a whole value. The width is the bounds' or a proposed one (`sizeThatFits(_:)`); an infinite proposed
    /// width (SwiftUI's `.fixedSize()`, a horizontal `ScrollView`) is unbounded, laid out as
    /// authored. An adaptive view shows its placeholder until it has one of these. A UIKit layout
    /// that sizes the view from its intrinsic width alone (no width of its own: only a leading or a
    /// centre constraint, say) lays it out as authored, at the diagram's own width, and plans for a
    /// narrower width when the layout caps it there (a `lessThanOrEqual` trailing constraint);
    /// pinning both sides gives the view the width to plan for from the start.
    public var options = MermaidOptions() {
        didSet {
            guard options != oldValue else { return }
            if options.adaptation != oldValue.adaptation { restartRender() } else { submit() }
        }
    }

    /// How VoiceOver meets the diagram: `.elements` (the default) makes every element a stop of its own;
    /// `.summary` makes the view one element, read as its summary, with "Open" (activation and a custom
    /// action) while there is an ``onBackgroundTap``, the zoom actions while the gestures zoom, and the
    /// three-finger scroll, and no element children: for list rows, so a long chat is not a swipe through
    /// every node. It holds through every state change, new content and reuse. A change re-reads the
    /// elements; it never renders.
    public var accessibility: MermaidAccessibility = .elements {
        didSet {
            guard accessibility != oldValue else { return }
            updateAccessibility()
            if window != nil { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
        }
    }

    /// True while the view is one VoiceOver element with no element children.
    private var isSummary: Bool { accessibility == .summary }

    /// Called on the main thread when the diagram settles at a new scale or scroll position: after a
    /// pinch, double-tap, pan or a new diagram. It is delivered on the next turn of the main run
    /// loop, never from inside layout or a SwiftUI view update, so it may change state; several
    /// settles in one turn report once, with the latest viewport.
    public var onViewportChange: ((MermaidViewport) -> Void)?

    /// Also called on every settle, after ``onViewportChange``, and with nil when the diagram goes:
    /// the SwiftUI view's viewport state. Its only source of the viewport, so it never holds one the
    /// view has not reported (see ``reportViewportToNewListener()``).
    package var onViewportSettle: ((MermaidViewport?) -> Void)?

    /// A new ``onViewportSettle`` listener: it is called on the next turn with where the diagram rests
    /// now, or nil, even if that is what the view reported last (``onViewportChange`` is not).
    package func reportViewportToNewListener() {
        diagramTransform.reportToNewListener()
    }

    /// Where the diagram is now, or nil before one is on screen.
    public var viewport: MermaidViewport? { diagramTransform.viewport }

    /// The zoom now: view points per diagram point, 1 at the diagram's natural size (1 before a
    /// diagram is on screen). The same word on every view: `scale` for the number, ``zoom(to:animated:)``
    /// and ``resetZoom(animated:)`` for the calls.
    public var scale: CGFloat { diagramTransform.levels == nil ? 1 : diagramTransform.scrollView.zoomScale }

    /// Draw the default error message when a render fails with no earlier diagram to keep. The
    /// SwiftUI view turns this off when the host supplies its own error view.
    public var showsErrorMessage = true {
        didSet {
            // The SwiftUI view sets it on every update, which while streaming is every character.
            if showsErrorMessage != oldValue {
                updateBackground()
                updateErrorView()
            }
        }
    }

    /// What the view shows now.
    public var state: MermaidState { loop.state }

    /// True while a render this view asked for has not come back after a second (a slow or busy
    /// device): the view shows a small activity indicator and "Drawing…" (`MermaidStrings.drawing`),
    /// which VoiceOver announces once, over what it shows. A placeholder's state says so too
    /// (``MermaidState/isDrawing``), and ``onStateChange`` hears of it; over a diagram (a streamed
    /// source's last good one, kept while the next text renders) only this does.
    public var isDrawing: Bool { loop.isDrawing }

    /// Whether a placeholder shows the view's own drawing indicator: off under a SwiftUI view with a
    /// placeholder of its own, which is told instead. The pill over a kept diagram shows either way.
    package var showsDrawingIndicator = true {
        didSet {
            if showsDrawingIndicator != oldValue { updateDrawingIndicator() }
        }
    }

    /// "Drawing…" announcements posted to VoiceOver, for tests.
    package private(set) var drawingAnnouncements = 0

    /// The drawing indicator's text when it shows, for tests.
    package var drawingIndicatorText: String? { drawingIndicator.isHidden ? nil : drawingIndicator.text }

    /// The drawing indicator's frame when it shows, for tests.
    package var drawingIndicatorFrame: CGRect? { drawingIndicator.isHidden ? nil : drawingIndicator.frame }

    /// The source passed to ``setSource(_:isComplete:contentID:)``; "" after ``setDiagram(_:contentID:)``.
    public var source: String { loop.source }

    /// False while the source is still streaming in.
    public var isComplete: Bool { loop.isComplete }

    /// The content id passed to ``setSource(_:isComplete:contentID:)`` or ``setDiagram(_:contentID:)``,
    /// or nil when the source's own lineage tells content apart.
    public var contentID: AnyHashable? { loop.contentID }

    /// The diagram passed to ``setDiagram(_:contentID:)`` while it is shown, else nil. For the SwiftUI
    /// view's viewport state.
    package var givenDiagram: MermaidDiagram? { loop.givenDiagram }

    /// Background renders started by this view (a source shown from the caches starts none). For tests.
    package var renderCount: Int { loop.renderCount }

    /// True while a render is in flight. For tests.
    var isRenderInFlight: Bool { loop.isRendering }

    /// The render's work budget and backstop, for tests.
    var renderLimits: RenderLimits {
        get { loop.limits ?? .standard }
        set { loop.limits = newValue }
    }

    /// The timer that says a render is still drawing, for tests, which give it a clock of their own
    /// (``MermaidRenderLoop/drawingTimer``).
    var drawingTimer: @MainActor (_ nanoseconds: UInt64, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void {
        get { loop.drawingTimer }
        set { loop.drawingTimer = newValue }
    }

    /// The parse and scene caches this view renders with, for tests (``MermaidRenderLoop/caches``): set
    /// before the first source.
    var renderCaches: RenderCaches {
        get { loop.caches }
        set { loop.caches = newValue }
    }

    /// Holds a render where it waits for the main actor, for tests (``MermaidRenderLoop/heldAtHop``).
    var renderHeldAtHop: (@MainActor (RenderHop) async -> Void)? {
        get { loop.heldAtHop }
        set { loop.heldAtHop = newValue }
    }

    /// Times this view drew a diagram. For tests.
    package var drawCount: Int { renderer.drawCount }

    /// The diagram on screen: the ready one, or the last good one behind an error.
    public var diagram: MermaidDiagram? { state.diagram }

    /// Called when ``style`` changes what is measured (its font, font size, source styles or minimum
    /// font size). For ``MermaidViewerController``, which lays its source out again as authored.
    package var onLayoutStyleChange: (() -> Void)?

    /// Overrides the trait collection's text size; set by the SwiftUI view from its environment.
    package var contentSizeCategoryOverride: UIContentSizeCategory? {
        didSet {
            guard contentSizeCategoryOverride != oldValue else { return }
            refreshMeasurer()
        }
    }

    private var measurer: CoreTextMeasurer
    private var renderer: SceneRenderer
    /// The inner scroll view, drawing views and gestures.
    private lazy var diagramTransform = DiagramViewport(owner: self)
    /// Which source to show, its content, and the one render in flight.
    private lazy var loop = MermaidRenderLoop(host: self)
    /// The default error message: a view of its own, as tall as the message, so the view itself has no
    /// backing store (a tall view's would be its full size).
    private let errorView = ErrorMessageView()
    /// The "still drawing" indicator (``isDrawing``).
    private let drawingIndicator = DrawingIndicatorView()
    /// Whether VoiceOver has been told the view is drawing: announced once when it starts.
    private var announcedDrawing = false
    /// The palette's background: a layer of its own under everything (a colour, no backing store). The
    /// view's own `backgroundColor` is the host's, and the view never sets it.
    private let backgroundLayer = CALayer()
    /// The width the layout is planned for, from the bounds or a proposed size (infinite when
    /// unbounded); nil before either.
    private var availableWidth: Double?
    /// An infinite proposed width is waiting for the next turn of the main queue to take effect.
    private var unboundedPending = false

    /// A sequence diagram's participant row, pinned to the top of what shows once the diagram has
    /// scrolled up past it (in the view, or with a scrolling parent): see ``updateStickyHeader()``.
    private let stickyView = StickyHeaderView()
    /// The scrolling parent whose scrolling moves the pinned header, and its observation.
    private weak var observedScroll: UIScrollView?
    private var scrollObservation: NSKeyValueObservation?
    /// Where the pinned header and column were last drawn: their shifts in diagram points.
    private var stickyShift: CGFloat = 0
    private var stickyColumnShift: CGFloat = 0

    private var accessibilityChildren: [UIAccessibilityElement]?
    /// The VoiceOver element of each diagram element id, kept across renders so that the focus stays
    /// on an element that is still there (a streamed diagram, a resize, a host update).
    private var accessibilityElementsByID: [String: MermaidAccessibilityElement] = [:]
    private var lastLayoutSize = CGSize.zero
    /// The view's size changed while it was hidden in a window: the self-sizing cell around it is sized
    /// again once it shows (``resizeCellIfShown()``).
    private var sizeChangedWhileHidden = false

    public override init(frame: CGRect) {
        measurer = CoreTextMeasurer()
        renderer = SceneRenderer(measurer: measurer)
        super.init(frame: frame)
        commonInit()
    }

    public required init?(coder: NSCoder) {
        measurer = CoreTextMeasurer()
        renderer = SceneRenderer(measurer: measurer)
        super.init(coder: coder)
        commonInit()
    }

    private func commonInit() {
        replaceMeasurer(makeMeasurer())
        isOpaque = false
        // Not `.redraw`: the view draws nothing itself, and redrawing on a bounds change would give
        // its layer a backing store as big as the view (70 MB for a diagram 5,000 points tall).
        clipsToBounds = true
        setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        isAccessibilityElement = false
        accessibilityContainerType = .semanticGroup
        backgroundLayer.actions = ["backgroundColor": NSNull(), "bounds": NSNull(), "position": NSNull()]
        layer.insertSublayer(backgroundLayer, at: 0)
        addSubview(diagramTransform.scrollView)
        stickyView.owner = self
        stickyView.isHidden = true
        addSubview(stickyView)
        errorView.isHidden = true
        addSubview(errorView)
        drawingIndicator.isHidden = true
        addSubview(drawingIndicator)
        RenderPipeline.observeMemoryWarnings()
        if #available(iOS 17.0, *) {
            registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: MermaidUIView, _: UITraitCollection) in
                // The scene holds both palettes: a repaint, no new layout.
                view.repaint()
            }
            registerForTraitChanges([UITraitPreferredContentSizeCategory.self, UITraitLegibilityWeight.self]) { (view: MermaidUIView, _: UITraitCollection) in
                view.refreshMeasurer()
            }
            registerForTraitChanges([UITraitAccessibilityContrast.self]) { (view: MermaidUIView, _: UITraitCollection) in
                // Increase Contrast: the high-contrast colours and the contrast floor, a repaint.
                view.repaint()
            }
        }
    }

    /// iOS 16: this view's own text size and appearance (a parent's trait override included, which the
    /// app-wide notification never reports). iOS 17 registers for the two traits instead.
    @available(iOS, introduced: 16.0, deprecated: 17.0, message: "iOS 17 registers for the traits instead")
    public override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if #available(iOS 17.0, *) { return }
        traitsChanged(from: previous)
    }

    /// The iOS 16 trait rule: a new text size measures and renders again, a new appearance repaints.
    /// Its own function so that tests on later runtimes, where the registrations above take over, run it.
    func traitsChanged(from previous: UITraitCollection?) {
        if previous?.preferredContentSizeCategory != traitCollection.preferredContentSizeCategory
            || previous?.legibilityWeight != traitCollection.legibilityWeight
        {
            traitRefreshes += 1
            refreshMeasurer()
        }
        if previous?.userInterfaceStyle != traitCollection.userInterfaceStyle
            || previous?.accessibilityContrast != traitCollection.accessibilityContrast
        {
            traitRepaints += 1
            repaint()
        }
    }

    /// What ``traitsChanged(from:)`` did, for tests: text-size refreshes and repaints.
    private(set) var traitRefreshes = 0
    private(set) var traitRepaints = 0

    /// Shows `source`. While `isComplete` is false (text still streaming in), only the statements that
    /// are complete are drawn, the drawing changes only when one completes, and errors are held back
    /// with the last good diagram on screen (section 7). Call it with the whole text so far each time.
    ///
    /// `contentID` says which piece of content this is (a chat message's id, a document's): the last
    /// good diagram is kept behind an error, and the zoom is kept, only within one content. A new id is
    /// new content: the previous diagram, its accessibility elements and tap targets go at once, the
    /// render in flight is dropped, and the zoom goes back to the initial fit, so a reused cell never
    /// shows the previous message's diagram, even when the new source fails. With no id (nil), a source
    /// that does not continue the previous one (does not start with it) is new content; streaming text
    /// that grows is the same content. Pass an id where one content's text changes in the middle (an
    /// editor), so its last good diagram stays while the text is broken.
    public func setSource(_ source: String, isComplete: Bool = true, contentID: AnyHashable? = nil) {
        loop.setSource(source, isComplete: isComplete, contentID: contentID)
    }

    /// Shows `diagram`, one the host already has (another view's, a headless `MermaidDiagram.render`'s),
    /// as it was laid out: ``state`` is `.ready` at once, with no parse, no render and no placeholder.
    /// Afterwards ``source`` is "" and ``isComplete`` true, and a later
    /// ``setSource(_:isComplete:contentID:)`` or ``clear()`` replaces it.
    ///
    /// A diagram of another stream, or a new `contentID`, is new content: the render in flight is dropped
    /// and the zoom goes back to the initial fit, unless a ``restoreViewport(_:)`` is waiting (a fresh
    /// view's first content keeps it; call it after this one otherwise). A diagram of the same stream as
    /// the one shown (the diagrams a view gives as its source streams in) with the same id is the same
    /// content, as a source that grows is: it keeps the zoom and a gesture under way. A headless
    /// `MermaidDiagram.render`'s diagrams have no stream: each is new content. The same diagram with the
    /// same id again changes nothing.
    ///
    /// Drawn as laid out: the ``style``'s colour scheme, colours and background apply, but its font and
    /// font size, the view's width and ``options``' adaptation do not, as they would need a new layout;
    /// pass the style the diagram was rendered with, since the readable fit reads its font size. Its text
    /// is drawn from the diagram's own CoreText lines, so a second view draws exactly what the first one
    /// did.
    public func setDiagram(_ diagram: MermaidDiagram, contentID: AnyHashable? = nil) {
        loop.setDiagram(diagram, contentID: contentID)
    }

    /// Shows nothing, as a new view: forgets the source, the content id, the diagram and the render in
    /// flight, and returns to the initial fit. For a cell's `prepareForReuse()`.
    public func clear() {
        loop.clear()
    }

    /// True when `source` with `contentID` is other content than `lastSource` with `lastID`, by the rule
    /// of ``setSource(_:isComplete:contentID:)``. For the SwiftUI view's viewport state.
    package static func isNewContent(_ lastSource: String, _ lastID: AnyHashable?, _ source: String, _ contentID: AnyHashable?) -> Bool {
        MermaidRenderLoop.isNewContent(lastSource, lastID, source, contentID)
    }

    /// True when `diagram`, given after `shown`, is the same content by the rule of
    /// ``setDiagram(_:contentID:)``: the same object or the same stream. For the SwiftUI view's viewport state.
    package static func continues(_ diagram: MermaidDiagram, after shown: MermaidDiagram) -> Bool {
        MermaidRenderLoop.continues(diagram, after: shown)
    }

    /// The diagram's placement in the view's bounds now, zoom and scroll included, or nil before one
    /// is ready. Maps view points to diagram points and back.
    package func diagramFit() -> DiagramFit? {
        guard let d = diagram else { return nil }
        if let placed = diagramTransform.placement { return placed }
        return DiagramFit.of(width: d.width, height: d.height, in: bounds.size)
    }

    /// Zooms to `scale` view points per diagram point, clamped to the pinch range, about the centre.
    /// Before a diagram is on screen, it is applied (without animation) once one is; a new source
    /// that does not continue the last drops it. Until the next gesture, a new size applies it again
    /// (from the initial fit there, or on a restore asked before it), so a zoom asked while the view
    /// is still being sized (a list row at the placeholder's height) ends where it would asked at
    /// the final size. Nothing happens unless ``zoom``'s `gestures` are `.panAndZoom` (the range is
    /// then just the rest scale), or for NaN.
    public func zoom(to scale: CGFloat, animated: Bool) {
        diagramTransform.setZoom(scale, animated: animated, fromCode: true)
    }

    /// True once a gesture or a call moved the diagram from its initial fit. ``resetZoom(animated:)``,
    /// a new source, a new fit and narrower gestures (``zoom``) clear it.
    public var isTransformed: Bool { diagramTransform.isUserTransformed }

    /// The zoom to keep when this view goes away (a scene saved, a screen left, a message shown in a
    /// viewer): the scale and the diagram point at the centre of the view. Nil at the initial fit and
    /// before a diagram is on screen, unless a ``restoreViewport(_:)`` is waiting for one (then that).
    /// Pass it to ``restoreViewport(_:)`` on this view or another; it is `Codable`, to keep.
    public var viewportSnapshot: MermaidViewportSnapshot? { diagramTransform.snapshot }

    /// What the next view of this content should be given, for the SwiftUI state when this view goes:
    /// a restore and a zoom still waiting for a diagram, or else the zoom on screen as a restore.
    package var viewportHandover: DeferredViewport {
        let waiting = diagramTransform.pending
        guard waiting.isEmpty, let snapshot = viewportSnapshot else { return waiting }
        var on = DeferredViewport()
        on.restore(snapshot)
        return on
    }

    /// Puts a ``viewportSnapshot`` back, clamped to this view's zoom range and edges: now if a diagram
    /// is on screen, else once one is (new content drops it, but a fresh view's first content does not).
    /// Until the next gesture or reset, a new size puts it back again (at the scale of a
    /// ``zoom(to:animated:)`` asked after it, about its centre). The scale is clamped to the rest
    /// scale unless the gestures zoom; nothing happens with ``zoom``'s `gestures` `.none`, where no
    /// touch moves the diagram, or for a snapshot whose scale is not above 0 or whose centre is not
    /// finite. No re-layout either way.
    public func restoreViewport(_ snapshot: MermaidViewportSnapshot) {
        diagramTransform.restore(snapshot)
    }

    /// Back to the initial fit: the rest scale (``zoom``'s `fit`), centred on the diagram's first node in
    /// reading order, clamped (so a left-to-right chart shows its left edge, a right-to-left one its
    /// right edge).
    public func resetZoom(animated: Bool) {
        diagramTransform.reset(animated: animated)
    }

    /// True when the view draws with the dark palette now.
    public var isDark: Bool { style.isDark(traitCollection) }

    /// True when the view draws with increased contrast: the style's ``MermaidStyle/contrast``, or the
    /// system's Increase Contrast setting (`traitCollection.accessibilityContrast`).
    public var isHighContrast: Bool { style.isHighContrast(traitCollection) }

    // MARK: Rendering

    /// What the view's width asks of the layout, or nil while an adaptive layout waits for a width.
    private var target: MermaidLayoutTarget? {
        if options.adaptation == .asAuthored { return options.target(width: .infinity, minimumTextSize: zoom.minTextSize) }
        guard let availableWidth else { return nil }
        return options.target(width: availableWidth, minimumTextSize: zoom.minTextSize)
    }

    /// The width the layout is planned for is now `width`: a new width class re-plans at once, so a
    /// cached diagram for it is there for the size being asked. The SwiftUI view passes its proposal.
    package func planWidth(_ width: CGFloat) {
        if width == .infinity {
            planUnbounded()
            return
        }
        guard width.isFinite, width > 0, Double(width) != availableWidth else { return }
        let before = target
        availableWidth = Double(width)
        if target != before { submit() }
    }

    /// The bounds' width, from layout. A width that is the diagram's own and narrower than the width
    /// it was planned for is a host sizing the view from its intrinsic width (the diagram's): the plan
    /// stays, or each plan would narrow the next.
    private func planLaidOutWidth(_ width: CGFloat) {
        if let d = diagram, let planned = availableWidth, Double(width) < planned, abs(Double(width) - d.width) < 1 { return }
        planWidth(width)
    }

    /// An infinite proposed width: laid out as authored, at its natural width, if no width is known
    /// by the next turn of the main queue. SwiftUI also proposes infinity while sizing stacks, just
    /// before the width it settles on, which wins; a known width is never replaced by infinity.
    private func planUnbounded() {
        guard availableWidth == nil, !unboundedPending else { return }
        unboundedPending = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.unboundedPending = false
            guard self.availableWidth == nil else { return }
            self.availableWidth = .infinity
            self.submit()
        }
    }

    /// Shows the newest source for the current width class: at once when nothing needs a render.
    private func submit() {
        loop.submit()
    }

    /// The measurer, font size or adaptation changed: stop the render in flight and render the newest
    /// source again.
    private func restartRender() {
        loop.restart()
    }

    /// Stops the render in flight, if any (inside the core, at its next check). The newest source
    /// renders when the view is next in a window.
    package func cancelRender() {
        loop.cancel()
    }

    /// The loop's state changed from `oldState`: size, accessibility, drawing, and the host.
    fileprivate func stateChanged(from oldState: MermaidState) {
        let newState = state
        let oldDiagram = oldState.diagram
        let d = newState.diagram
        var sizeChanged = d == nil || oldDiagram == nil || d?.width != oldDiagram?.width || d?.height != oldDiagram?.height
        if case .placeholder(let a, _) = oldState, case .placeholder(let b, _) = newState, a == b { sizeChanged = false }
        // No diagram: a finger still down was on the last one.
        if d == nil { diagramTransform.loseGesture() }
        updateAccessibility()
        if sizeChanged {
            invalidateIntrinsicContentSize()
            hostSizeChanged()
        }
        updateBackground()
        updateErrorView()
        updateDrawingIndicator()
        diagramTransform.update()
        updateStickyHeader()
        if window != nil { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
        onStateChange?(newState)
    }

    /// Shows the drawing indicator while ``isDrawing`` (in a placeholder only with
    /// ``showsDrawingIndicator``), and announces "Drawing…" to VoiceOver once when it starts.
    private func updateDrawingIndicator() {
        let drawing = loop.isDrawing
        var placeholder = false
        if case .placeholder = state { placeholder = true }
        let shows = drawing && (!placeholder || showsDrawingIndicator) && bounds.width > 0
        if shows {
            drawingIndicator.place(
                in: bounds, dark: isDark, overDiagram: !placeholder, text: MermaidConfiguration.strings.drawing,
                rightToLeft: effectiveUserInterfaceLayoutDirection == .rightToLeft
            )
            bringSubviewToFront(drawingIndicator)
        }
        drawingIndicator.show(shows)
        if drawing && !announcedDrawing {
            announcedDrawing = true
            drawingAnnouncements += 1
            if window != nil { UIAccessibility.post(notification: .announcement, argument: MermaidConfiguration.strings.drawing) }
        } else if !drawing {
            announcedDrawing = false
        }
    }

    private func makeMeasurer() -> CoreTextMeasurer {
        var category = contentSizeCategoryOverride ?? traitCollection.preferredContentSizeCategory
        if category == .unspecified { category = UITraitCollection.current.preferredContentSizeCategory }
        return CoreTextMeasurer(font: style.font, contentSizeCategory: category, locale: .current, boldText: traitCollection.legibilityWeight == .bold)
    }

    private func replaceMeasurer(_ m: CoreTextMeasurer) {
        measurer = m
        renderer = SceneRenderer(measurer: m)
    }

    /// Text size or locale may have changed: a new measurement and layout if the fingerprint did.
    private func refreshMeasurer() {
        let m = makeMeasurer()
        guard m.fingerprint != measurer.fingerprint else { return }
        replaceMeasurer(m)
        restartRender()
    }

    public override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil {
            loop.cancel()
            scrollObservation = nil
            observedScroll = nil
        } else {
            refreshMeasurer()
            loop.attach()
            diagramTransform.updateBacking()  // the screen scale may differ
            observeScrollingParent()
            resizeCellIfShown()
        }
    }

    // MARK: The pinned participant row, axis and task names

    /// Watches the nearest scrolling parent, so the pinned header follows its scrolling.
    private func observeScrollingParent() {
        var v = superview
        while let s = v, !(s is UIScrollView) { v = s.superview }
        let scroll = v as? UIScrollView
        if scroll === observedScroll { return }
        observedScroll = scroll
        scrollObservation = scroll?.observe(\.contentOffset, options: [.new]) { [weak self] _, _ in
            MainActor.assumeIsolated {
                self?.updateStickyHeader()
                // What shows of a view taller than the screen moves: the sharp part follows it.
                self?.diagramTransform.updateBacking()
                // A row the list kept hidden (prefetched, or pushed off screen) is scrolled into view.
                self?.resizeCellIfShown()
            }
        }
    }

    /// The top of what shows of the view, in its own points: above 0 once a scrolling parent (or the
    /// window) has moved part of it out of sight.
    private func visibleTop() -> CGFloat {
        var top: CGFloat = 0
        var v = superview
        while let s = v {
            if s is UIScrollView || s === window {
                let r = s.convert(s.bounds, to: self)
                if r.minY > top { top = r.minY }
            }
            v = s.superview
        }
        return top
    }

    /// The left of what shows of the view, in its own points: above 0 once a scrolling parent (or the
    /// window) has moved part of it out of sight sideways.
    private func visibleLeft() -> CGFloat {
        var left: CGFloat = 0
        var v = superview
        while let s = v {
            if s is UIScrollView || s === window {
                let r = s.convert(s.bounds, to: self)
                if r.minX > left { left = r.minX }
            }
            v = s.superview
        }
        return left
    }

    /// The part of the view's bounds that shows: inside every scrolling parent and the window. The
    /// bounds when nothing is cut off; empty when none of it shows.
    func visibleBounds() -> CGRect {
        var r = bounds
        var v = superview
        while let s = v {
            if s is UIScrollView || s === window {
                r = r.intersection(s.convert(s.bounds, to: self))
            }
            v = s.superview
        }
        return r.isNull ? .zero : r
    }

    /// Shows the pinned header and column where they belong now: hidden while the diagram's own
    /// participant row (or axis) and task names are in sight, else drawn at the top and the left of what
    /// shows (``StickyHeaderView``), in an overlay only as big as what shows of the view.
    func updateStickyHeader() {
        let shows = visibleBounds()
        stickyView.frame = shows.isEmpty ? CGRect(origin: .zero, size: CGSize(width: bounds.width, height: 1)) : shows
        guard let d = diagram, d.hasStickyHeader || d.hasStickyColumn, let fit = diagramFit() else {
            if !stickyView.isHidden { stickyView.isHidden = true }
            return
        }
        let shift = renderer.stickyShift(d, fit: fit, visibleTop: visibleTop())
        let columnShift = d.hasStickyColumn ? renderer.stickyColumnShift(d, fit: fit, visibleLeft: visibleLeft()) : 0
        stickyShift = shift
        stickyColumnShift = columnShift
        if shift <= 0 && columnShift <= 0 {
            if !stickyView.isHidden { stickyView.isHidden = true }
            return
        }
        stickyView.isHidden = false
        stickyView.setNeedsDisplay()
    }

    /// Draws the pinned header, then the pinned column and its corner, into the overlay's `context`
    /// (in the overlay's points; the overlay is the part of the view that shows).
    fileprivate func drawStickyHeader(in context: CGContext) {
        guard let d = diagram, let fit = diagramFit() else { return }
        context.translateBy(x: -stickyView.frame.minX, y: -stickyView.frame.minY)
        if stickyShift > 0 {
            renderer.drawStickyHeader(d, in: context, style: style, dark: isDark, fit: fit, shift: stickyShift, width: bounds.width, high: isHighContrast)
        }
        if stickyColumnShift > 0 {
            renderer.drawStickyColumn(
                d, in: context, style: style, dark: isDark, fit: fit, shift: stickyColumnShift, headerShift: stickyShift, height: bounds.height,
                high: isHighContrast
            )
        }
    }

    /// The zoom options changed: a new rest scale and intrinsic size; no layout of the diagram.
    private func zoomOptionsChanged() {
        invalidateIntrinsicContentSize()
        diagramTransform.update()
    }

    /// The smallest scale the diagram rests at, whatever the width: the readable floor with
    /// `.readable`, else none.
    private var restFloor: CGFloat {
        zoom.fit == .readable ? MermaidZoomLevels.readableFloor(minimumTextSize: zoom.minTextSize, fontSize: style.fontSize) : 0
    }

    // MARK: Sizing

    private static let errorHeight: CGFloat = 64

    public override var intrinsicContentSize: CGSize {
        if let d = diagram {
            let available = bounds.width > 0 ? bounds.width : nil
            if zoom.fit == .contain {
                // The width it is given, and the height of the diagram contained in that width.
                return DiagramFit.containSize(width: d.width, height: d.height, maxWidth: available, maxHeight: nil, maximumZoom: CGFloat(zoom.maxScale))
            }
            let size = DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: available, minimumScale: restFloor)
            return CGSize(width: d.width, height: size.height)
        }
        switch state {
        case .placeholder(let estimate, _):
            // Fitted to the width once there is one, as the diagram will be.
            let width = bounds.width > 0 ? Double(bounds.width) : .infinity
            return CGSize(width: UIView.noIntrinsicMetric, height: CGFloat(estimate.fitted(width).height))
        case .failed: return CGSize(width: UIView.noIntrinsicMetric, height: Self.errorHeight)
        case .ready: return CGSize(width: UIView.noIntrinsicMetric, height: UIView.noIntrinsicMetric)
        }
    }

    public override func sizeThatFits(_ size: CGSize) -> CGSize {
        resizeCellIfShown()
        let maxWidth: CGFloat? = size.width.isFinite && size.width > 0 ? size.width : nil
        if let maxWidth { planWidth(maxWidth) } else if size.width == .infinity { planWidth(.infinity) }
        if let d = diagram {
            if zoom.fit == .contain {
                // A height of 0 or no height (UIKit's "any", SwiftUI's probes) is unbounded.
                let h = size.height
                let maxHeight: CGFloat? = h.isFinite && h > 0 && h < .greatestFiniteMagnitude ? h : nil
                return DiagramFit.containSize(width: d.width, height: d.height, maxWidth: maxWidth, maxHeight: maxHeight, maximumZoom: CGFloat(zoom.maxScale))
            }
            return DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: maxWidth, minimumScale: restFloor)
        }
        let width = maxWidth ?? 0
        switch state {
        case .placeholder(let estimate, _):
            return CGSize(width: width, height: CGFloat(estimate.fitted(maxWidth.map { Double($0) } ?? .infinity).height))
        default: return CGSize(width: width, height: Self.errorHeight)
        }
    }

    public override func layoutSubviews() {
        super.layoutSubviews()
        resizeCellIfShown()
        // Laid out with no width: a UIKit host that sizes the view from its intrinsic width alone.
        if bounds.width <= 0 && window != nil { planUnbounded() }
        if backgroundLayer.frame != bounds { backgroundLayer.frame = bounds }
        guard bounds.size != lastLayoutSize else { return }
        let widthChanged = bounds.width != lastLayoutSize.width
        lastLayoutSize = bounds.size
        if widthChanged { planLaidOutWidth(bounds.width) }
        // The height follows the width when the diagram (or the placeholder's estimate) is scaled down to fit.
        if widthChanged && (diagram != nil || state.estimatedHeight() != nil) { invalidateIntrinsicContentSize() }
        diagramTransform.update()
        updateStickyHeader()
        updateErrorView()
        updateDrawingIndicator()
    }

    /// The size the host lays the view out at changed (a new diagram, placeholder or error; the
    /// SwiftUI view also calls it when what it sizes the view by changes). On screen, the host hears of
    /// it as usual. In a window but hidden (a cell a list prefetched, or keeps for a row it may show
    /// again), the list may not size the row again when it shows it: a SwiftUI `List` lays the row's
    /// content out at the new size but keeps the cell's old height, so a diagram that arrived meanwhile
    /// is drawn over the next row. The view remembers it, and sizes the cell again once it shows. Out
    /// of a window, nothing: a view is measured when it is put in one, and renders only in one.
    package func hostSizeChanged() {
        if window != nil && !isShowing { sizeChangedWhileHidden = true }
    }

    /// True when the view is in a window and neither it nor any view above it is hidden.
    private var isShowing: Bool {
        guard window != nil else { return false }
        var v: UIView? = self
        while let view = v {
            if view.isHidden { return false }
            v = view.superview
        }
        return true
    }

    /// After a size change while hidden, once the view shows (laid out, sized, scrolled or moved into a
    /// window): on the next turn of the main queue, the self-sizing cell around it (a SwiftUI `List`
    /// row's, a `UICollectionView` or `UITableView` cell) is asked for its size again, as is the view's
    /// own host. Once per change; with no cell around it, only the view's own intrinsic size.
    private func resizeCellIfShown() {
        guard sizeChangedWhileHidden, isShowing else { return }
        sizeChangedWhileHidden = false
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.cellResizes += 1
            self.invalidateIntrinsicContentSize()
            var v = self.superview
            while let view = v, !(view is UICollectionViewCell || view is UITableViewCell) { v = view.superview }
            v?.invalidateIntrinsicContentSize()
        }
    }

    /// Times the view asked the cell around it for its size again after a size change while hidden, for tests.
    package private(set) var cellResizes = 0

    // MARK: Drawing

    /// The background: the palette's colour on a layer of its own (not drawing: the view has no backing
    /// store), over the host's `backgroundColor`; the diagram is drawn by the inner scroll view's views,
    /// the error by its own view.
    private func updateBackground() {
        guard style.drawBackground else {
            backgroundLayer.backgroundColor = nil
            return
        }
        let dark = isDark
        let color: CGColor?
        if let diagram {
            color = renderer.palette(style, dark: dark, diagram: diagram, high: isHighContrast).color(Tokens.background).map { SceneRenderer.cgColor($0) }
        } else if case .failed = state, showsErrorMessage {
            color = renderer.palette(style, dark: dark).color(Tokens.background).map { SceneRenderer.cgColor($0) }
        } else {
            color = nil
        }
        backgroundLayer.backgroundColor = color
    }

    /// Shows the default error message when the view fails with nothing to keep, at the top, as tall as
    /// the message (at most the view).
    private func updateErrorView() {
        guard diagram == nil, case .failed = state, showsErrorMessage, bounds.width > 0 else {
            if !errorView.isHidden { errorView.isHidden = true }
            return
        }
        let dark = isDark
        errorView.text = errorText()
        errorView.color =
            dark ? UIColor(red: 1.0, green: 0xb4 / 255.0, blue: 0xab / 255.0, alpha: 1) : UIColor(red: 0xb3 / 255.0, green: 0x26 / 255.0, blue: 0x1e / 255.0, alpha: 1)
        errorView.frame = CGRect(x: 0, y: 0, width: bounds.width, height: min(bounds.height, ErrorMessageView.maxHeight))
        errorView.isHidden = false
        errorView.setNeedsDisplay()
    }

    /// Draws `diagram` in diagram points into `context`, for the inner scroll view's views.
    func drawDiagram(_ diagram: MermaidDiagram, in context: CGContext) {
        renderer.draw(diagram, in: context, style: style, dark: isDark, high: isHighContrast)
    }

    /// Paints everything again: a colour change.
    private func repaint() {
        updateBackground()
        updateErrorView()
        diagramTransform.repaint()
        if !stickyView.isHidden { stickyView.setNeedsDisplay() }
    }

    /// Lays out and draws every pending layer now, for tests.
    package func displayNow() {
        layoutIfNeeded()
        layer.displayIfNeeded()
        errorView.layer.displayIfNeeded()
        diagramTransform.contentView.layer.displayIfNeeded()
        diagramTransform.detailView.layer.displayIfNeeded()
    }

    /// The palette background's colour now (nil for none), for tests.
    package var paletteBackground: CGColor? { backgroundLayer.backgroundColor }

    /// The detail view's frame in the scroll view (the sharp part, where shown), for tests.
    package var detailFrame: CGRect? { diagramTransform.detailView.isHidden ? nil : diagramTransform.detailView.frame }

    /// The pinned overlay's frame, for tests.
    package var stickyFrame: CGRect { stickyView.frame }

    /// The default error message's view, when shown, for tests.
    package var errorMessageFrame: CGRect? { errorView.isHidden ? nil : errorView.frame }

    /// Ops the last draw of the zoomed view drew (those inside its clip), for tests.
    package var drawnOps: Int { renderer.lastDrawnOps }

    /// The inner scroll view, for tests.
    package var scrollView: UIScrollView { diagramTransform.scrollView }

    /// The single-tap and double-tap recognizers on the scroll view, for tests.
    package var tapRecognizers: (tap: UITapGestureRecognizer, doubleTap: UITapGestureRecognizer) {
        (diagramTransform.tap, diagramTransform.doubleTap)
    }

    /// The long-press recognizer, on the scroll view only while there is an ``onLongPress``, for tests.
    package var longPressRecognizer: UILongPressGestureRecognizer { diagramTransform.longPress }

    /// The detail view is showing (the zoomed view is past its pixel budget), for tests.
    package var showsDetail: Bool { !diagramTransform.detailView.isHidden }

    /// The zoomed view's backing scale (pixels per diagram point), for tests.
    package var backingScale: CGFloat { diagramTransform.contentView.contentScaleFactor }

    /// The default error message: the first error and the source line it points at, each cut short, so
    /// the message is a few lines however long the line.
    private func errorText() -> String {
        guard case .failed(let diagnostics, _) = state else { return "" }
        var text = Self.clip(state.message ?? "", Self.errorMessageCharacters)
        if let range = diagnostics.first?.range {
            let lines = source.split(omittingEmptySubsequences: false, whereSeparator: { $0 == "\n" || $0 == "\r\n" || $0 == "\r" })
            let index = range.startLine - 1
            if index >= 0 && index < lines.count {
                var line = String(lines[index].prefix(Self.errorLineCharacters + 1))
                while let last = line.last, last.isWhitespace { line.removeLast() }
                text += "\n› " + Self.clip(line, Self.errorLineCharacters)
            }
        }
        return text
    }

    private static let errorMessageCharacters = 300
    private static let errorLineCharacters = 160

    /// `text` cut to `max` characters with an ellipsis.
    private static func clip(_ text: String, _ max: Int) -> String {
        guard text.count > max else { return text }
        return String(text.prefix(max)) + "…"
    }

    // MARK: Taps

    /// A tap at view point `point`, from the inner scroll view's tap gesture: on an element, ``onTap``;
    /// elsewhere, ``onBackgroundTap``. Nothing with no diagram.
    func handleTap(at point: CGPoint) {
        guard let d = diagram else { return }
        if let element = element(at: point, tolerance: tapTolerance) {
            fireTap(element, at: point)
        } else {
            onBackgroundTap?(pressEvent(d, nil, at: point))
        }
    }

    /// A long press at view point `point`, from the inner scroll view's long-press gesture, on the element
    /// there or on empty space.
    func handleLongPress(at point: CGPoint) {
        guard let d = diagram, let onLongPress else { return }
        onLongPress(pressEvent(d, element(at: point, tolerance: tapTolerance), at: point))
    }

    /// A press at view point `point` on `element`, or on empty space (nil); nil for VoiceOver's, at the
    /// element's centre, or the view's with none.
    private func pressEvent(_ d: MermaidDiagram, _ element: MermaidElement?, at point: CGPoint?) -> MermaidPressEvent {
        let frame = element.map { MermaidBounds(diagramFit()?.toView($0.frame) ?? $0.frame) }
        if let point { return MermaidPressEvent(diagram: d, element: element, x: Double(point.x), y: Double(point.y), viewBounds: frame) }
        if let frame {
            return MermaidPressEvent(diagram: d, element: element, x: (frame.left + frame.right) / 2, y: (frame.top + frame.bottom) / 2, viewBounds: frame)
        }
        return MermaidPressEvent(diagram: d, element: nil, x: Double(bounds.midX), y: Double(bounds.midY), viewBounds: nil)
    }

    /// VoiceOver's action standing for a tap on empty space: ``onBackgroundTap`` at the view's centre.
    func accessibilityBackgroundTap() -> Bool {
        guard let d = diagram, let onBackgroundTap else { return false }
        onBackgroundTap(pressEvent(d, nil, at: nil))
        return true
    }

    /// The diagram settled at a new scale or scroll position, or went (nil). Not `changed`: told again
    /// for a new ``onViewportSettle`` listener only.
    func viewportDidSettle(_ viewport: MermaidViewport?, changed: Bool) {
        if changed, let viewport {
            if window != nil && UIAccessibility.isVoiceOverRunning { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
            onViewportChange?(viewport)
        }
        onViewportSettle?(viewport)
    }

    /// The element under view point `point` (zoom and scroll included), with `tolerance` points of
    /// slack on screen. Only what is inside the view's bounds can be hit. A pinned header or column is
    /// hit where it is drawn, before what it covers.
    public func element(at point: CGPoint, tolerance: CGFloat) -> MermaidElement? {
        guard let d = diagram, let fit = diagramFit() else { return nil }
        guard bounds.contains(point) else { return nil }
        if !d.hasStickyHeader && !d.hasStickyColumn {
            let p = fit.toDiagram(point)
            // Screen points to diagram points: divide by the zoom scale.
            let t = fit.scale > 0 ? tolerance / fit.scale : tolerance
            return d.hitTest(x: Double(p.x), y: Double(p.y), tolerance: Double(t))
        }
        return fit.hitTest(d, at: point, tolerance: tolerance, visibleLeft: visibleLeft(), visibleTop: visibleTop())
    }

    /// Tells the host of a tap at view point `point` on `element`; nil for a VoiceOver activation, at its centre.
    private func fireTap(_ element: MermaidElement, at point: CGPoint? = nil) {
        guard let onTap else { return }
        let frame = MermaidBounds(diagramFit()?.toView(element.frame) ?? element.frame)
        guard let point else {
            onTap(.centred(element, viewBounds: frame))
            return
        }
        onTap(MermaidTapEvent(element, x: Double(point.x), y: Double(point.y), viewBounds: frame))
    }

    // MARK: Accessibility

    private static let minAccessibilitySize: CGFloat = 12

    /// The view's own element, from the state and ``accessibility``, on every state change and change of
    /// mode: a container of the elements, or (``MermaidAccessibility/summary``, or a failure with nothing
    /// to show) one element itself; nothing for a placeholder.
    private func updateAccessibility() {
        accessibilityChildren = nil
        switch state {
        case .ready(let d):
            isAccessibilityElement = isSummary
            // The source's accTitle (or the summary), and its accDescr as the hint VoiceOver reads after it.
            accessibilityLabel = d.accessibilityLabel
            accessibilityHint = d.accessibilityDescription
        case .failed(_, let lastGood):
            isAccessibilityElement = lastGood == nil || isSummary
            accessibilityLabel = state.failure.map { MermaidConfiguration.strings.failure($0) }
            accessibilityHint = nil
        case .placeholder:
            isAccessibilityElement = false
            accessibilityLabel = nil
            accessibilityHint = nil
        }
    }

    /// With the summary, a button while a double tap opens the diagram (``onBackgroundTap``).
    public override var accessibilityTraits: UIAccessibilityTraits {
        get { isSummary && diagram != nil && onBackgroundTap != nil ? .button : super.accessibilityTraits }
        set { super.accessibilityTraits = newValue }
    }

    /// With the summary, "Open" (with an ``onBackgroundTap``) and the zoom actions, on the view itself;
    /// with the elements, they are on each element.
    public override var accessibilityCustomActions: [UIAccessibilityCustomAction]? {
        get {
            guard isSummary else { return super.accessibilityCustomActions }
            return customActions(for: nil)
        }
        set { super.accessibilityCustomActions = newValue }
    }

    /// With the summary, VoiceOver's double tap is "Open": ``onBackgroundTap`` at the view's centre.
    public override func accessibilityActivate() -> Bool {
        guard isSummary else { return super.accessibilityActivate() }
        return accessibilityBackgroundTap()
    }

    public override var accessibilityElements: [Any]? {
        get {
            // One element of its own: no children.
            if isSummary { return nil }
            if let accessibilityChildren { return accessibilityChildren }
            let built = buildAccessibilityChildren()
            accessibilityChildren = built
            return built
        }
        set {}
    }

    /// One element per row of the scene's element table, in reading order. Frames are worked out
    /// when asked, so they follow zoom and scroll. An element whose id was there before keeps its
    /// VoiceOver element (with its new frame and label), so the focus does not jump.
    private func buildAccessibilityChildren() -> [UIAccessibilityElement] {
        guard let d = diagram else {
            accessibilityElementsByID = [:]
            return []
        }
        var children: [UIAccessibilityElement] = []
        children.reserveCapacity(d.elements.count)
        var byID: [String: MermaidAccessibilityElement] = [:]
        for element in d.elements {
            let child = accessibilityElementsByID[element.id] ?? MermaidAccessibilityElement(accessibilityContainer: self)
            child.owner = self
            child.element = element
            child.diagramFrame = element.frame
            child.accessibilityLabel = element.label
            child.accessibilityIdentifier = element.id
            child.accessibilityTraits = accessibilityTraits(for: child)
            child.activate = { [weak self, weak child] in
                guard let self, self.onTap != nil, let element = child?.element else { return false }
                self.fireTap(element)
                return true
            }
            byID[element.id] = child
            children.append(child)
        }
        accessibilityElementsByID = byID
        return children
    }

    /// A link (an element with a `click` link) or a button when the host handles taps; nothing to
    /// activate otherwise.
    fileprivate func accessibilityTraits(for child: MermaidAccessibilityElement) -> UIAccessibilityTraits {
        guard onTap != nil else { return .none }
        return child.element?.link != nil ? .link : .button
    }

    /// `frame` (diagram points) in view points now, at least 12 points each way so a straight edge
    /// with no height or width can still be found.
    fileprivate func accessibilityFrame(forDiagram frame: CGRect) -> CGRect {
        guard let fit = diagramFit() else { return .zero }
        let r = fit.toView(frame)
        let minSize = Self.minAccessibilitySize
        return r.insetBy(dx: r.width < minSize ? -(minSize - r.width) / 2 : 0, dy: r.height < minSize ? -(minSize - r.height) / 2 : 0)
    }

    /// VoiceOver moved to an element: scroll it on screen if it is not.
    fileprivate func accessibilityFocused(_ child: MermaidAccessibilityElement) {
        guard diagramTransform.scrollToVisible(child.diagramFrame) else { return }
        UIAccessibility.post(notification: .layoutChanged, argument: child)
    }

    /// A three-finger swipe pans the diagram by most of a screen when it is larger than the view,
    /// whatever the gestures;
    /// false at the edge, so an enclosing scroll view scrolls instead.
    public override func accessibilityScroll(_ direction: UIAccessibilityScrollDirection) -> Bool {
        guard diagramTransform.scrollPage(direction), let v = viewport, let d = diagram else { return false }
        let across = d.width > 0 ? Int((v.visibleBounds.right / d.width * 100).rounded()) : 100
        UIAccessibility.post(notification: .pageScrolled, argument: MermaidConfiguration.strings.scrolledAcross(across))
        return true
    }

    /// The VoiceOver escape gesture (two-finger scrub) returns a zoomed or scrolled diagram to its
    /// initial fit; there it does nothing, so the escape reaches the screen.
    public override func accessibilityPerformEscape() -> Bool {
        guard viewport != nil, !diagramTransform.isAtInitialPlacement else { return false }
        resetZoom(animated: false)
        UIAccessibility.post(notification: .layoutChanged, argument: nil)
        return true
    }

    /// The VoiceOver actions on every element (or, with the summary, on the view: `child` nil): the tap on
    /// empty space ("Open") while there is an ``onBackgroundTap``, then the zoom actions.
    fileprivate func customActions(for child: MermaidAccessibilityElement?) -> [UIAccessibilityCustomAction]? {
        var actions: [UIAccessibilityCustomAction] = []
        if onBackgroundTap != nil && diagram != nil {
            actions.append(
                UIAccessibilityCustomAction(name: MermaidConfiguration.strings.backgroundTapAction) { [weak self] _ in
                    MainActor.assumeIsolated { self?.accessibilityBackgroundTap() ?? false }
                })
        }
        actions += zoomActions(for: child) ?? []
        return actions.isEmpty ? nil : actions
    }

    /// "Zoom in" and "Zoom out" by 1.5 about the centre of the view, within the pinch range, as on
    /// Android. Only when the gestures are `.panAndZoom`.
    fileprivate func zoomActions(for child: MermaidAccessibilityElement?) -> [UIAccessibilityCustomAction]? {
        guard zoom.zooms, diagram != nil else { return nil }
        let step = MermaidZoomLevels.accessibilityZoomStep
        let strings = MermaidConfiguration.strings
        return [
            UIAccessibilityCustomAction(name: strings.zoomIn) { [weak self, weak child] _ in
                MainActor.assumeIsolated { self?.accessibilityZoom(by: step, keeping: child) ?? false }
            },
            UIAccessibilityCustomAction(name: strings.zoomOut) { [weak self, weak child] _ in
                MainActor.assumeIsolated { self?.accessibilityZoom(by: 1 / step, keeping: child) ?? false }
            },
        ]
    }

    /// Zooms by `factor` about the centre; false at the end of the range. The focused element is
    /// scrolled back into view if the zoom moved it off screen, and keeps the focus.
    func accessibilityZoom(by factor: CGFloat, keeping child: MermaidAccessibilityElement? = nil) -> Bool {
        guard zoom.zooms, diagramTransform.setZoom(self.scale * factor, animated: false) else { return false }
        if let child { diagramTransform.scrollToVisible(child.diagramFrame) }
        UIAccessibility.post(notification: .layoutChanged, argument: child)
        return true
    }
}

/// A diagram element for VoiceOver; activating it is a tap. Its frame follows zoom and scroll.
final class MermaidAccessibilityElement: UIAccessibilityElement {
    var activate: (() -> Bool)?
    weak var owner: MermaidUIView?
    /// The diagram element it stands for, from the newest diagram.
    var element: MermaidElement?
    /// The element's frame in diagram points.
    var diagramFrame = CGRect.zero

    override func accessibilityActivate() -> Bool { activate?() ?? false }

    override var accessibilityCustomActions: [UIAccessibilityCustomAction]? {
        get { owner?.customActions(for: self) }
        set {}
    }

    override var accessibilityFrameInContainerSpace: CGRect {
        get { owner?.accessibilityFrame(forDiagram: diagramFrame) ?? .zero }
        set {}
    }

    override var accessibilityFrame: CGRect {
        get {
            guard let owner else { return .zero }
            return UIAccessibility.convertToScreenCoordinates(owner.accessibilityFrame(forDiagram: diagramFrame), in: owner)
        }
        set {}
    }

    override func accessibilityElementDidBecomeFocused() {
        owner?.accessibilityFocused(self)
    }
}

/// The overlay that draws a sequence diagram's pinned participant row (a Gantt chart's pinned axis and
/// task names) over the scrolling diagram. It takes no touches and is not an accessibility element:
/// what it repeats is in the diagram.
final class StickyHeaderView: UIView {
    weak var owner: MermaidUIView?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = nil
        isUserInteractionEnabled = false
        contentMode = .redraw
        isAccessibilityElement = false
    }

    required init?(coder: NSCoder) { nil }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        owner?.drawStickyHeader(in: context)
    }
}

/// The default error message: the first error and the line it points at, at most a few lines (cut with
/// an ellipsis), at the top of the view. A view of its own, as tall as it needs, so the Mermaid view
/// itself draws nothing.
final class ErrorMessageView: UIView {
    /// The most the message takes, in points: four lines of footnote text at the largest sizes.
    static let maxHeight: CGFloat = 160

    var text = ""
    var color = UIColor.red

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = nil
        isUserInteractionEnabled = false
        contentMode = .redraw
        isAccessibilityElement = false
    }

    required init?(coder: NSCoder) { nil }

    override func draw(_ rect: CGRect) {
        let font = UIFontMetrics(forTextStyle: .footnote).scaledFont(for: UIFont.systemFont(ofSize: 13))
        (text as NSString).draw(
            with: bounds, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], attributes: [.font: font, .foregroundColor: color], context: nil
        )
    }
}

extension RenderPipeline {
    @MainActor private static var memoryWarnings: (any NSObjectProtocol)?

    /// True once a view has registered the memory-warning observer, for tests.
    @MainActor static var observesMemoryWarnings: Bool { memoryWarnings != nil }

    /// Empties the parse and scene caches on a memory warning; registered once, by the first view.
    @MainActor static func observeMemoryWarnings() {
        guard memoryWarnings == nil else { return }
        memoryWarnings = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: nil
        ) { _ in
            RenderPipeline.clearCaches()
        }
    }
}

extension MermaidUIView: MermaidRenderLoopHost {
    var renderMeasurer: CoreTextMeasurer { measurer }
    var renderStyle: MermaidStyle { style }
    var renderTarget: MermaidLayoutTarget? { target }
    var canRender: Bool { window != nil }

    func renderStateChanged(from old: MermaidState) {
        stateChanged(from: old)
    }

    func renderDrawingChanged() {
        updateDrawingIndicator()
    }

    func renderContentChanged() {
        // A new diagram starts at rest, and a zoom waiting for one is dropped; a fresh view's first
        // content is not new content for a zoom set before it.
        if loop.source.isEmpty && loop.contentID == nil && loop.givenDiagram == nil { return }
        diagramTransform.contentChanged()
        // A finger still down was on the last content: the rest of its gesture does nothing.
        diagramTransform.loseGesture()
    }
}
#endif
