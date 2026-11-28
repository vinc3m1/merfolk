// The UIKit view: stable tier. Mirrors merfolk-android's MermaidView.kt.
#if canImport(UIKit)
import UIKit
@_spi(Preview) import MerfolkCore

/// Draws a Mermaid diagram (native architecture doc, section 8).
///
/// ``setSource(_:isComplete:)`` is cheap: it asks the view's ``MermaidStream`` whether anything
/// visible changed (a statement completed), and measuring and layout run on a background task. One
/// render is in flight at a time; when it finishes, the newest request is rendered and anything in
/// between is skipped. A render is cancelled (inside the core, through its `Control`) when the view
/// leaves its window or its font or text size changes, and restarts when the view is back in a
/// window. States are `.placeholder`, `.ready` and `.failed`; a failed render keeps drawing the last
/// good diagram.
///
/// The view's intrinsic size is the diagram's own size at the scale it rests at (``fit``): scaled
/// down to fit the width it is given, never up, and with `.readable` (the default) never below
/// ``minimumTextSize``; `sizeThatFits(_:)` answers the same for a proposed width. A colour-scheme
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
/// pinch zooms (from the whole diagram in view up to ``maximumScale``) and double-tap steps through
/// fit, readable and a close-up. A vertical drag the diagram cannot follow (always at the rest
/// scale, and at the top or bottom edge of a zoomed diagram) goes to an enclosing scroll view, so
/// the view sits in a list with no gesture fights. Zoom and pan are view transforms: they never
/// measure, lay out or rebuild the scene. Taps and VoiceOver follow the transform. The rules are
/// shared with the Android views: `docs/design/2026-11-21-pan-and-zoom.md`.
@MainActor
public final class MermaidUIView: UIView {
    /// The look. Changing `font` or `fontSize` re-renders; anything else, `colors` included,
    /// repaints with the diagram already laid out.
    public var style = MermaidStyle() {
        didSet {
            guard style != oldValue else { return }
            if style.changesLayout(from: oldValue) {
                replaceMeasurer(makeMeasurer())
                restartRender()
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

    /// Called on the main thread whenever ``state`` changes.
    public var onStateChange: ((MermaidState) -> Void)?

    /// How far outside an element a tap still counts, in points on screen (not in the diagram).
    public var tapTolerance: CGFloat = 12

    /// How the diagram is first scaled into the view. Default `.readable`. A change is a new view
    /// transform and intrinsic size, never a re-layout.
    public var fit: MermaidFit = .readable {
        didSet {
            guard fit != oldValue else { return }
            zoom.forgetTransform(dropPending: false)
            zoomOptionsChanged()
        }
    }

    /// With `fit = .readable`, the smallest label size on screen at rest, in points at the default
    /// text size: labels never rest smaller than this. Dynamic Type scales it with the labels, so the
    /// floor is `minimumTextSize / style.fontSize` of the natural size whatever the text size. Default
    /// 11, the smallest size Apple's interface guidelines use for body text.
    public var minimumTextSize: CGFloat = 11 {
        didSet {
            guard minimumTextSize != oldValue else { return }
            zoomOptionsChanged()
            // An adaptive layout is planned for it too.
            if options.adaptation == .adaptive { submit() }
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

    /// Pinch and double-tap zoom, and the VoiceOver zoom actions. Panning a diagram wider than the
    /// view works either way. Turning it off returns to the initial fit. Default true.
    public var isZoomEnabled = true {
        didSet {
            guard isZoomEnabled != oldValue else { return }
            if !isZoomEnabled { zoom.forgetTransform(dropPending: false) }
            zoomOptionsChanged()
        }
    }

    /// The largest pinch or double-tap zoom, in view points per diagram point (1 is the diagram's
    /// natural size). Default 4, as on Android.
    public var maximumScale: CGFloat = MermaidUIView.defaultMaximumScale {
        didSet { if maximumScale != oldValue { zoomOptionsChanged() } }
    }

    /// Called on the main thread when the diagram settles at a new scale or scroll position: after a
    /// pinch, double-tap, pan or a new diagram. It is delivered on the next turn of the main run
    /// loop, never from inside layout or a SwiftUI view update, so it may change state; several
    /// settles in one turn report once, with the latest viewport.
    public var onViewportChange: ((MermaidViewport) -> Void)?

    /// Also called on every settle, after ``onViewportChange``: the SwiftUI view's viewport state.
    package var onViewportSettle: ((MermaidViewport) -> Void)?

    /// The largest zoom by default, relative to the natural size: 4, as on Android.
    nonisolated public static let defaultMaximumScale: CGFloat = MermaidZoomLevels.defaultMaximumZoom

    /// Where the diagram is now, or nil before one is on screen.
    public var viewport: MermaidViewport? { zoom.viewport }

    /// The zoom now: view points per diagram point, 1 at the diagram's natural size (1 before a
    /// diagram is on screen). The same word on every view: `scale` for the number, ``zoom(to:animated:)``
    /// and ``resetZoom(animated:)`` for the calls.
    public var scale: CGFloat { zoom.levels == nil ? 1 : zoom.scrollView.zoomScale }

    /// Draw the default error message when a render fails with no earlier diagram to keep. The
    /// SwiftUI view turns this off when the host supplies its own error view.
    public var showsErrorMessage = true {
        didSet {
            // The SwiftUI view sets it on every update, which while streaming is every character.
            if showsErrorMessage != oldValue { setNeedsDisplay() }
        }
    }

    /// What the view shows now.
    public private(set) var state: MermaidState = .placeholder(estimate: .zero)

    /// The source passed to ``setSource(_:isComplete:)``.
    public private(set) var source = ""

    /// False while the source is still streaming in.
    public private(set) var isComplete = true

    /// Background renders started by this view (cache hits start none). For tests.
    package private(set) var renderCount = 0

    /// Times this view drew a diagram. For tests.
    package var drawCount: Int { renderer.drawCount }

    /// The diagram on screen: the ready one, or the last good one behind an error.
    public var diagram: MermaidDiagram? { state.diagram }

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
    private lazy var zoom = DiagramViewport(owner: self)
    private let stream = MermaidStream()

    /// The newest request, and the sequence number of the one whose result is on screen.
    private var request: MermaidRequest?
    private var appliedSequence = 0
    private var appliedTarget: MermaidLayoutTarget?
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

    /// The one render in flight, if any.
    private var task: Task<Void, Never>?
    private var accessibilityChildren: [UIAccessibilityElement]?
    /// The VoiceOver element of each diagram element id, kept across renders so that the focus stays
    /// on an element that is still there (a streamed diagram, a resize, a host update).
    private var accessibilityElementsByID: [String: MermaidAccessibilityElement] = [:]
    private var lastLayoutSize = CGSize.zero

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
        contentMode = .redraw
        clipsToBounds = true
        setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        isAccessibilityElement = false
        accessibilityContainerType = .semanticGroup
        addSubview(zoom.scrollView)
        stickyView.owner = self
        stickyView.isHidden = true
        addSubview(stickyView)
        if #available(iOS 17.0, *) {
            registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: MermaidUIView, _: UITraitCollection) in
                // The scene holds both palettes: a repaint, no new layout.
                view.repaint()
            }
            registerForTraitChanges([UITraitPreferredContentSizeCategory.self]) { (view: MermaidUIView, _: UITraitCollection) in
                view.refreshMeasurer()
            }
        } else {
            // iOS 16 redraws views with custom drawing on an appearance change by itself.
            NotificationCenter.default.addObserver(
                self, selector: #selector(contentSizeCategoryDidChange), name: UIContentSizeCategory.didChangeNotification, object: nil
            )
        }
    }

    @objc private func contentSizeCategoryDidChange() {
        refreshMeasurer()
    }

    /// Shows `source`. While `isComplete` is false (text still streaming in), only the statements that
    /// are complete are drawn, the drawing changes only when one completes, and errors are held back
    /// with the last good diagram on screen (section 7). Call it with the whole text so far each time.
    public func setSource(_ source: String, isComplete: Bool = true) {
        // Text that does not continue the last (not a stream growing) is a new diagram: start at rest.
        if !source.utf16.starts(with: self.source.utf16) { zoom.forgetTransform(dropPending: true) }
        self.source = source
        self.isComplete = isComplete
        guard let next = stream.update(source, isComplete: isComplete) else { return }
        request = next
        submit()
    }

    /// The diagram's placement in the view's bounds now, zoom and scroll included, or nil before one
    /// is ready. Maps view points to diagram points and back.
    package func diagramFit() -> DiagramFit? {
        guard let d = diagram else { return nil }
        if let placed = zoom.placement { return placed }
        return DiagramFit.of(width: d.width, height: d.height, in: bounds.size)
    }

    /// Zooms to `scale` view points per diagram point, clamped to the pinch range, about the centre.
    /// Before a diagram is on screen, it is applied (without animation) once one is; a new source
    /// that does not continue the last drops it. Nothing happens with ``isZoomEnabled`` off, or for NaN.
    public func zoom(to scale: CGFloat, animated: Bool) {
        zoom.setZoom(scale, animated: animated)
    }

    /// True once a gesture or a call moved the diagram from its initial fit. ``resetZoom(animated:)``,
    /// a new source and a new ``fit`` clear it.
    public var isTransformed: Bool { zoom.isUserTransformed }

    /// The zoom to keep when this view goes away (a scene saved, a screen left): the scale and the
    /// diagram point at the centre of the view. Nil at the initial fit and before a diagram is on screen.
    public var viewportSnapshot: MermaidViewportSnapshot? { zoom.snapshot }

    /// Puts a ``viewportSnapshot`` back, clamped to this view's zoom range and edges: now if a diagram
    /// is on screen, else once one is (a new source that does not continue the last drops it).
    /// Nothing happens with ``isZoomEnabled`` off, or for a snapshot whose scale is not above 0 or
    /// whose centre is not finite. No re-layout either way.
    public func restoreViewport(_ snapshot: MermaidViewportSnapshot) {
        zoom.restore(snapshot)
    }

    /// Back to the initial fit: the rest scale (``fit``), centred on the diagram's first node in
    /// reading order, clamped (so a left-to-right chart shows its left edge, a right-to-left one its
    /// right edge).
    public func resetZoom(animated: Bool) {
        zoom.reset(animated: animated)
    }

    /// True when the view draws with the dark palette now.
    public var isDark: Bool { style.isDark(traitCollection) }

    // MARK: Rendering

    /// What the view's width asks of the layout, or nil while an adaptive layout waits for a width.
    private var target: MermaidLayoutTarget? {
        if options.adaptation == .asAuthored { return options.target(width: .infinity, minimumTextSize: Double(minimumTextSize)) }
        guard let availableWidth else { return nil }
        return options.target(width: availableWidth, minimumTextSize: Double(minimumTextSize))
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

    /// Shows the newest request for the current width class: at once when no layout is needed, else
    /// by a render after the one in flight.
    private func submit() {
        guard let req = request else { return }
        guard let target else {
            // Laid out for a width not known yet: the placeholder until there is one.
            let pending = MermaidRendering.pending(req, current: state)
            if pending != state { setState(pending) }
            return
        }
        if req.sequence <= appliedSequence && target == appliedTarget { return }
        if let known = MermaidRendering.peek(req, measurer: measurer, style: style, current: state, target: target) {
            apply(req, target, known)
            return
        }
        let pending = MermaidRendering.pending(req, current: state, target: target)
        if pending != state { setState(pending) }
        if task != nil { return }  // one in flight; it submits the newest request when it is done
        guard window != nil else { return }  // rendered when the view is in a window
        let m = measurer
        let st = style
        let current = state
        renderCount += 1
        task = Task { [weak self] in
            // A cancelled render throws, or finished just before: whoever cancelled it has cleared
            // `task` (perhaps for a new one) and decides what is next.
            guard let next = try? await MermaidRendering.render(req, measurer: m, style: st, current: current, target: target) else { return }
            guard let self, !Task.isCancelled else { return }
            self.task = nil
            // A render for a width class the view has left is dropped; the newest one follows.
            if m.fingerprint == self.measurer.fingerprint && st.fontSize == self.style.fontSize && target == self.target {
                self.apply(req, target, next)
            }
            self.submit()
        }
    }

    private func apply(_ req: MermaidRequest, _ target: MermaidLayoutTarget, _ newState: MermaidState) {
        // A newer request is on screen already, or this one for this width class.
        if req.sequence < appliedSequence || (req.sequence == appliedSequence && target == appliedTarget) { return }
        appliedSequence = req.sequence
        appliedTarget = target
        if newState != state { setState(newState) }
    }

    /// The measurer, font size or adaptation changed: stop the render in flight and render the newest
    /// request again.
    private func restartRender() {
        task?.cancel()
        task = nil
        appliedSequence = 0
        appliedTarget = nil
        submit()
    }

    /// Stops the render in flight, if any (inside the core, at its next check). The newest request
    /// renders when the view is next in a window.
    package func cancelRender() {
        task?.cancel()
        task = nil
    }

    private func setState(_ newState: MermaidState) {
        let oldState = state
        let oldDiagram = oldState.diagram
        state = newState
        let d = newState.diagram
        var sizeChanged = d == nil || oldDiagram == nil || d?.width != oldDiagram?.width || d?.height != oldDiagram?.height
        if case .placeholder(let a) = oldState, case .placeholder(let b) = newState, a == b { sizeChanged = false }
        updateAccessibility()
        if sizeChanged { invalidateIntrinsicContentSize() }
        setNeedsDisplay()
        zoom.update()
        if window != nil { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
        onStateChange?(newState)
    }

    private func makeMeasurer() -> CoreTextMeasurer {
        var category = contentSizeCategoryOverride ?? traitCollection.preferredContentSizeCategory
        if category == .unspecified { category = UITraitCollection.current.preferredContentSizeCategory }
        return CoreTextMeasurer(font: style.font, contentSizeCategory: category, locale: .current)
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
            cancelRender()
            scrollObservation = nil
            observedScroll = nil
        } else {
            refreshMeasurer()
            submit()
            zoom.updateBacking()  // the screen scale may differ
            observeScrollingParent()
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
            MainActor.assumeIsolated { self?.updateStickyHeader() }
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

    /// Shows the pinned header and column where they belong now: hidden while the diagram's own
    /// participant row (or axis) and task names are in sight, else drawn at the top and the left of what
    /// shows (``StickyHeaderView``).
    func updateStickyHeader() {
        stickyView.frame = bounds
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
    /// (the view's own points).
    fileprivate func drawStickyHeader(in context: CGContext) {
        guard let d = diagram, let fit = diagramFit() else { return }
        if stickyShift > 0 {
            renderer.drawStickyHeader(d, in: context, style: style, dark: isDark, fit: fit, shift: stickyShift, width: bounds.width)
        }
        if stickyColumnShift > 0 {
            renderer.drawStickyColumn(
                d, in: context, style: style, dark: isDark, fit: fit, shift: stickyColumnShift, headerShift: stickyShift, height: bounds.height
            )
        }
    }

    /// The zoom options changed: a new rest scale and intrinsic size; no layout of the diagram.
    private func zoomOptionsChanged() {
        invalidateIntrinsicContentSize()
        zoom.update()
    }

    /// The smallest scale the diagram rests at, whatever the width: the readable floor with
    /// `.readable`, else none.
    private var restFloor: CGFloat {
        fit == .readable ? MermaidZoomLevels.readableFloor(minimumTextSize: Double(minimumTextSize), fontSize: style.fontSize) : 0
    }

    // MARK: Sizing

    private static let errorHeight: CGFloat = 64

    public override var intrinsicContentSize: CGSize {
        if let d = diagram {
            let available = bounds.width > 0 ? bounds.width : nil
            let size = DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: available, minimumScale: restFloor)
            return CGSize(width: d.width, height: size.height)
        }
        switch state {
        case .placeholder(let estimate):
            // Fitted to the width once there is one, as the diagram will be.
            let width = bounds.width > 0 ? Double(bounds.width) : .infinity
            return CGSize(width: UIView.noIntrinsicMetric, height: CGFloat(estimate.fitted(width).height))
        case .failed: return CGSize(width: UIView.noIntrinsicMetric, height: Self.errorHeight)
        case .ready: return CGSize(width: UIView.noIntrinsicMetric, height: UIView.noIntrinsicMetric)
        }
    }

    public override func sizeThatFits(_ size: CGSize) -> CGSize {
        let maxWidth: CGFloat? = size.width.isFinite && size.width > 0 ? size.width : nil
        if let maxWidth { planWidth(maxWidth) } else if size.width == .infinity { planWidth(.infinity) }
        if let d = diagram { return DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: maxWidth, minimumScale: restFloor) }
        let width = maxWidth ?? 0
        switch state {
        case .placeholder(let estimate):
            return CGSize(width: width, height: CGFloat(estimate.fitted(maxWidth.map { Double($0) } ?? .infinity).height))
        default: return CGSize(width: width, height: Self.errorHeight)
        }
    }

    public override func layoutSubviews() {
        super.layoutSubviews()
        // Laid out with no width: a UIKit host that sizes the view from its intrinsic width alone.
        if bounds.width <= 0 && window != nil { planUnbounded() }
        guard bounds.size != lastLayoutSize else { return }
        let widthChanged = bounds.width != lastLayoutSize.width
        lastLayoutSize = bounds.size
        if widthChanged { planLaidOutWidth(bounds.width) }
        // The height follows the width when the diagram (or the placeholder's estimate) is scaled down to fit.
        if widthChanged && (diagram != nil || state.estimatedHeight() != nil) { invalidateIntrinsicContentSize() }
        zoom.update()
        updateStickyHeader()
    }

    // MARK: Drawing

    /// The background, or the error message; the diagram itself is drawn by the inner scroll view's views.
    public override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        let dark = isDark
        if let diagram {
            if style.drawBackground { renderer.drawBackground(style, diagram, in: context, dark: dark, rect: bounds) }
        } else if case .failed = state, showsErrorMessage {
            drawError(context, dark: dark)
        }
    }

    /// Draws `diagram` in diagram points into `context`, for the inner scroll view's views.
    func drawDiagram(_ diagram: MermaidDiagram, in context: CGContext) {
        renderer.draw(diagram, in: context, style: style, dark: isDark)
    }

    /// Paints everything again: a colour change.
    private func repaint() {
        setNeedsDisplay()
        zoom.repaint()
        if !stickyView.isHidden { stickyView.setNeedsDisplay() }
    }

    /// Lays out and draws every pending layer now, for tests.
    package func displayNow() {
        layoutIfNeeded()
        layer.displayIfNeeded()
        zoom.contentView.layer.displayIfNeeded()
        zoom.detailView.layer.displayIfNeeded()
    }

    /// The inner scroll view, for tests.
    package var scrollView: UIScrollView { zoom.scrollView }

    /// The detail view is showing (the zoomed view is past its pixel budget), for tests.
    package var showsDetail: Bool { !zoom.detailView.isHidden }

    /// The zoomed view's backing scale (pixels per diagram point), for tests.
    package var backingScale: CGFloat { zoom.contentView.contentScaleFactor }

    /// The default error UI: the first error and the source line it points at.
    private func drawError(_ context: CGContext, dark: Bool) {
        let palette = renderer.palette(style, dark: dark)
        if style.drawBackground, let background = palette.color(Tokens.background) {
            context.setFillColor(SceneRenderer.cgColor(background))
            context.fill(bounds)
        }
        let color = dark ? UIColor(red: 1.0, green: 0xb4 / 255.0, blue: 0xab / 255.0, alpha: 1) : UIColor(red: 0xb3 / 255.0, green: 0x26 / 255.0, blue: 0x1e / 255.0, alpha: 1)
        let font = UIFontMetrics(forTextStyle: .footnote).scaledFont(for: UIFont.systemFont(ofSize: 13))
        (errorText() as NSString).draw(
            with: bounds.insetBy(dx: 0, dy: 0),
            options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine],
            attributes: [.font: font, .foregroundColor: color],
            context: nil
        )
    }

    private func errorText() -> String {
        guard case .failed(let diagnostics, _) = state else { return "" }
        var text = state.message ?? ""
        if let range = diagnostics.first?.range {
            let lines = source.split(omittingEmptySubsequences: false, whereSeparator: { $0 == "\n" || $0 == "\r\n" || $0 == "\r" })
            let index = range.startLine - 1
            if index >= 0 && index < lines.count {
                var line = String(lines[index])
                while let last = line.last, last.isWhitespace { line.removeLast() }
                text += "\n› " + line
            }
        }
        return text
    }

    // MARK: Taps

    /// A tap at view point `point`, from the inner scroll view's tap gesture.
    func handleTap(at point: CGPoint) {
        guard let element = element(at: point, tolerance: tapTolerance) else { return }
        fireTap(element, at: point)
    }

    /// The diagram settled at a new scale or scroll position.
    func viewportDidSettle(_ viewport: MermaidViewport) {
        if window != nil && UIAccessibility.isVoiceOverRunning { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
        onViewportChange?(viewport)
        onViewportSettle?(viewport)
    }

    /// The element under view point `point` (zoom and scroll included), with `tolerance` points of
    /// slack on screen. Only what is inside the view's bounds can be hit.
    public func element(at point: CGPoint, tolerance: CGFloat) -> MermaidElement? {
        guard let d = diagram, let fit = diagramFit() else { return nil }
        guard bounds.contains(point) else { return nil }
        let p = fit.toDiagram(point)
        // Screen points to diagram points: divide by the zoom scale.
        let t = fit.scale > 0 ? tolerance / fit.scale : tolerance
        return d.hitTest(x: Double(p.x), y: Double(p.y), tolerance: Double(t))
    }

    /// Tells the host of a tap at view point `point` on `element`; nil for a VoiceOver activation, at its centre.
    private func fireTap(_ element: MermaidElement, at point: CGPoint? = nil) {
        guard let onTap else { return }
        let frame = diagramFit()?.toView(element.frame) ?? element.frame
        onTap(MermaidTapEvent(element, location: point ?? CGPoint(x: frame.midX, y: frame.midY), viewFrame: frame))
    }

    // MARK: Accessibility

    private static let minAccessibilitySize: CGFloat = 12

    private func updateAccessibility() {
        accessibilityChildren = nil
        switch state {
        case .ready(let d):
            isAccessibilityElement = false
            // The source's accTitle (or the summary), and its accDescr as the hint VoiceOver reads after it.
            accessibilityLabel = d.accessibilityLabel
            accessibilityHint = d.accessibilityDescription
        case .failed(_, let lastGood):
            isAccessibilityElement = lastGood == nil
            accessibilityLabel = state.failure.map { MermaidConfiguration.strings.failure($0) }
            accessibilityHint = nil
        case .placeholder:
            isAccessibilityElement = false
            accessibilityLabel = nil
            accessibilityHint = nil
        }
    }

    public override var accessibilityElements: [Any]? {
        get {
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
        guard zoom.scrollToVisible(child.diagramFrame) else { return }
        UIAccessibility.post(notification: .layoutChanged, argument: child)
    }

    /// A three-finger swipe pans the diagram by most of a screen when it is larger than the view;
    /// false at the edge, so an enclosing scroll view scrolls instead.
    public override func accessibilityScroll(_ direction: UIAccessibilityScrollDirection) -> Bool {
        guard zoom.scrollPage(direction), let v = viewport, let d = diagram else { return false }
        let across = d.width > 0 ? Int((Double(v.visibleRect.maxX) / d.width * 100).rounded()) : 100
        UIAccessibility.post(notification: .pageScrolled, argument: MermaidConfiguration.strings.scrolledAcross(across))
        return true
    }

    /// The VoiceOver escape gesture (two-finger scrub) returns a zoomed or scrolled diagram to its
    /// initial fit; there it does nothing, so the escape reaches the screen.
    public override func accessibilityPerformEscape() -> Bool {
        guard viewport != nil, !zoom.isAtInitialPlacement else { return false }
        resetZoom(animated: false)
        UIAccessibility.post(notification: .layoutChanged, argument: nil)
        return true
    }

    /// The VoiceOver actions on every element: "Zoom in" and "Zoom out" by 1.5 about the centre of
    /// the view, within the pinch range, as on Android. None when zoom is off.
    fileprivate func zoomActions(for child: MermaidAccessibilityElement) -> [UIAccessibilityCustomAction]? {
        guard isZoomEnabled, diagram != nil else { return nil }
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
        guard isZoomEnabled, zoom.setZoom(self.scale * factor, animated: false) else { return false }
        if let child { zoom.scrollToVisible(child.diagramFrame) }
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
        get { owner?.zoomActions(for: self) }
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
#endif
