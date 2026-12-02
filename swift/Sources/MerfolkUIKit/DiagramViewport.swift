// Pan and zoom for MermaidUIView: an inner UIScrollView that scrolls and zooms a view drawing the
// scene. Zoom and pan are view transforms only; nothing here measures or lays out.
#if canImport(UIKit)
import UIKit

/// The inner scroll view. Horizontal pans scroll with deceleration; a pan it should not take never
/// begins, so it goes to an enclosing scroll view such as a list (see ``takesDrag(_:)``).
final class DiagramScrollView: UIScrollView {
    /// Overflow under this many points does not count: the view's height is rounded to pixels.
    static let slack: CGFloat = 1

    var canScrollHorizontally: Bool { contentSize.width + contentInset.left + contentInset.right > bounds.width + Self.slack }
    var canScrollVertically: Bool { contentSize.height + contentInset.top + contentInset.bottom > bounds.height + Self.slack }

    /// True when the diagram can move to show more above (`direction` < 0) or below (> 0).
    func canScrollVertically(_ direction: Int) -> Bool {
        guard canScrollVertically else { return false }
        let top = -contentInset.top
        let bottom = contentSize.height + contentInset.bottom - bounds.height
        return direction > 0 ? contentOffset.y < bottom - Self.slack : contentOffset.y > top + Self.slack
    }

    /// Whether a one-finger drag that has moved by `translation` is the diagram's. Mostly sideways:
    /// when the diagram overflows horizontally (it rubber-bands at the ends). Mostly up or down: only
    /// when the zoomed diagram can move that way, so at the rest scale, and at the top or bottom edge
    /// of a zoomed diagram, the drag goes to the enclosing list. A drag the diagram takes stays its
    /// own to the end, as with any nested `UIScrollView`.
    func takesDrag(_ translation: CGPoint) -> Bool {
        if abs(translation.y) > abs(translation.x) {
            // A finger moving up (negative y) brings in what is below.
            return canScrollVertically(translation.y < 0 ? 1 : -1)
        }
        return canScrollHorizontally
    }

    /// With the two-finger pan (``MermaidZoom/pan``), the pan recognizer needs two touches
    /// (`minimumNumberOfTouches`), so a one-finger drag never begins it and goes to the enclosing list.
    var twoFingerPan = false {
        didSet {
            let touches = twoFingerPan ? 2 : 1
            if panGestureRecognizer.minimumNumberOfTouches != touches { panGestureRecognizer.minimumNumberOfTouches = touches }
        }
    }

    /// Whether the pan recognizer begins for a pan of `touches` touches that has moved by
    /// `translation`: with the two-finger pan a two-finger drag is the diagram's whichever way it goes;
    /// otherwise ``takesDrag(_:)`` decides, as for scrolling with no touches (a trackpad or a mouse
    /// wheel on iPad, which `minimumNumberOfTouches` may not hold back).
    func panBegins(_ translation: CGPoint, touches: Int) -> Bool {
        if twoFingerPan && touches >= 2 { return true }
        return takesDrag(translation)
    }

    /// Whether an enclosing scroll view's pan (a list's) may begin with `touches` touches, `inside` of
    /// them on this view: with the two-finger pan, not when two or more are down and all are on the
    /// diagram, whose drag that is. The list's pan tracks the touches from the first finger down, and
    /// could begin first and take the drag: a `UITableView`'s did on iOS 26.2, for drags up with the
    /// fingers landing together or the first one still. A list whose pan began with one finger, before
    /// the second landed, keeps the drag: it is not asked again.
    func enclosingPanBegins(touches: Int, inside: Int) -> Bool {
        !(twoFingerPan && touches >= 2 && inside == touches)
    }

    override func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
        if recognizer === panGestureRecognizer {
            var t = panGestureRecognizer.translation(in: self)
            if t == .zero { t = panGestureRecognizer.velocity(in: self) }
            if !panBegins(t, touches: panGestureRecognizer.numberOfTouches) { return false }
        } else if twoFingerPan, let pan = recognizer as? UIPanGestureRecognizer, let list = pan.view as? UIScrollView, isDescendant(of: list) {
            // UIKit asks the touched view about its ancestors' recognizers too (as UISlider holds a
            // scroll view's pan back from its thumb).
            let touches = pan.numberOfTouches
            let inside = (0..<touches).filter { bounds.contains(pan.location(ofTouch: $0, in: self)) }.count
            if !enclosingPanBegins(touches: touches, inside: inside) { return false }
        }
        return super.gestureRecognizerShouldBegin(recognizer)
    }
}

/// Draws the diagram: the zoomed view (in diagram points, rasterised at the zoom scale up to a pixel
/// budget) or the detail view (the visible part at full screen resolution, when the budget capped
/// the zoomed one).
final class DiagramLayerView: UIView {
    weak var viewport: DiagramViewport?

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
        viewport?.draw(self, in: context)
    }
}

/// The scroll view, the drawing views and the gestures of one ``MermaidUIView``.
@MainActor
final class DiagramViewport: NSObject, UIScrollViewDelegate, UIGestureRecognizerDelegate {
    /// Backing store budget for the zoomed view, in pixels (2048 x 2048, 16 MB). Past it the zoomed
    /// view is drawn coarser and the detail view draws what is on screen sharp, once the view settles.
    static let maxBackingPixels: CGFloat = 2048 * 2048

    let scrollView = DiagramScrollView()
    let contentView = DiagramLayerView()
    let detailView = DiagramLayerView()
    let tap = UITapGestureRecognizer()
    let doubleTap = UITapGestureRecognizer()
    /// On the scroll view only while the owner has an `onLongPress` (``updateLongPress()``).
    let longPress = UILongPressGestureRecognizer()
    private unowned let owner: MermaidUIView
    /// The owner while it is alive: UIKit calls the scroll view's delegate while the owner is being
    /// deallocated (the scroll view stops scrolling as it is removed), when `owner` must not be read.
    private weak var liveOwner: MermaidUIView?

    /// What the views are set up for (``update()``): nothing, a diagram with no room, or a diagram
    /// on screen at its zoom levels.
    private(set) var setup = Setup.empty
    /// Where the diagram is placed on each set-up: the initial fit, what calls from code asked
    /// (applied again at each new size), or wherever a gesture or a call left it.
    private(set) var placement = Placement.initialFit
    /// A restore and a zoom asked for before there was a diagram to apply them to: applied by the
    /// next set-up that has one. A new source and a reset drop them. Empty whenever the setup is
    /// live: a call asked then is applied at once.
    private(set) var pending = DeferredViewport()

    /// The diagram the views are set up for: the live one, or with no room the last one set up.
    var shown: MermaidDiagram? { setup.diagram }
    /// The zoom levels while the diagram is on screen (``Setup/live(_:_:)``), else nil.
    var levels: MermaidZoomLevels? { setup.levels }
    /// True once a gesture or a call moved the diagram (``Placement``).
    var isUserTransformed: Bool { placement.isTransformed }

    /// What the views are set up for.
    enum Setup {
        /// No diagram: the views are a new one's (no transform, no content size), so the next
        /// diagram, even one the size of the last, is set up afresh.
        case empty
        /// A diagram, but no room for now (a table sizes a cell to zero width or height for a moment).
        /// The set-up for the diagram last set up, `shown` (nil if none was yet), stays, its content
        /// size, zoom and scroll position with it, for when the room comes back. Zoom calls wait.
        case noRoom(shown: MermaidDiagram?)
        /// The diagram on screen, at its zoom levels for the room it has.
        case live(MermaidDiagram, MermaidZoomLevels)

        var diagram: MermaidDiagram? {
            switch self {
            case .empty: return nil
            case .noRoom(let shown): return shown
            case .live(let d, _): return d
            }
        }

        var levels: MermaidZoomLevels? {
            if case .live(_, let lv) = self { return lv }
            return nil
        }
    }

    /// Where each set-up places the diagram.
    enum Placement: Equatable {
        /// Nothing moved it: every set-up places the initial fit, the rest scale centred on the first
        /// node. A new source, a new fit, narrower gestures and ``DiagramViewport/reset(animated:)`` come back here.
        case initialFit
        /// Calls from code since the initial fit (a restore, and a zoom after it, by the rule of
        /// ``DeferredViewport``), until the next gesture: every set-up applies them again at the new
        /// size, as the initial fit is put back before the first gesture. The view can still change
        /// size after a call, as a list row does when its height follows the diagram it shows at the
        /// placeholder's height, and the calls then end where they would have, asked at the final size.
        /// `isTransformed` is false while they land on the initial fit.
        case replayed(DeferredViewport, isTransformed: Bool)
        /// A gesture (or a call on what a gesture left) moved it: every set-up keeps its zoom and
        /// scroll position, clamped.
        case moved

        var isTransformed: Bool {
            switch self {
            case .initialFit: return false
            case .replayed(_, let t): return t
            case .moved: return true
            }
        }

        /// What every set-up applies again: empty unless ``replayed(_:isTransformed:)``.
        var calls: DeferredViewport {
            if case .replayed(let calls, _) = self { return calls }
            return DeferredViewport()
        }

        /// `calls` to apply again at each new size, on a diagram moved from its initial fit or not.
        static func after(_ calls: DeferredViewport, isTransformed: Bool) -> Placement {
            if !calls.isEmpty { return .replayed(calls, isTransformed: isTransformed) }
            return isTransformed ? .moved : .initialFit
        }
    }
    private var configuring = false
    private var lastReported: MermaidViewport?
    /// New content: the next settle is reported even where it rests as the last one did (a reused
    /// row whose new diagram is the size of its last), so the owner hears of the new content.
    private var reportOwed = false
    /// A new listener (a SwiftUI viewport state attached): the next report goes out whatever was
    /// reported last, nil too, so it hears where the diagram rests from the one place that reports.
    private var listenerOwed = false
    /// A viewport report is scheduled for the next turn of the main run loop.
    private var reportScheduled = false

    init(owner: MermaidUIView) {
        self.owner = owner
        self.liveOwner = owner
        super.init()
        contentView.viewport = self
        detailView.viewport = self
        detailView.isHidden = true
        contentView.isHidden = true

        let s = scrollView
        s.delegate = self
        s.backgroundColor = nil
        s.isOpaque = false
        s.clipsToBounds = true
        s.contentInsetAdjustmentBehavior = .never
        s.scrollsToTop = false  // the enclosing list keeps the status-bar tap
        s.isDirectionalLockEnabled = true
        s.alwaysBounceHorizontal = false
        s.alwaysBounceVertical = false
        s.bouncesZoom = true
        s.showsHorizontalScrollIndicator = true
        s.showsVerticalScrollIndicator = true
        s.isAccessibilityElement = false
        s.addSubview(contentView)
        s.addSubview(detailView)

        tap.addTarget(self, action: #selector(handleTap(_:)))
        tap.delegate = self
        doubleTap.numberOfTapsRequired = 2
        doubleTap.addTarget(self, action: #selector(handleDoubleTap(_:)))
        doubleTap.delegate = self
        s.addGestureRecognizer(tap)
        s.addGestureRecognizer(doubleTap)
        longPress.addTarget(self, action: #selector(handleLongPress(_:)))
        longPress.delegate = self
    }

    /// The long press is on the scroll view only while the owner listens for one (`onLongPress`). With
    /// none, a long hold stays a tap, and a host's own long press (a cell's context menu) gets the touch.
    func updateLongPress() {
        let listens = owner.onLongPress != nil
        let attached = longPress.view != nil
        if listens && !attached { scrollView.addGestureRecognizer(longPress) }
        if !listens && attached { scrollView.removeGestureRecognizer(longPress) }
    }

    // MARK: Set-up

    /// Sets the views up for the owner's diagram, bounds and zoom options. Before the first gesture,
    /// the initial fit; after it, the zoom (clamped to the new range) and the scroll position (clamped).
    func update() {
        scrollView.frame = owner.bounds
        applyGestures()
        let bounds = owner.bounds.size
        guard let d = owner.diagram, d.width > 0, d.height > 0 else {
            // Nothing to show. With no zoomed view the scroll view has no zoom to keep, so the zoomed
            // view goes back to a new one's (no transform, no size): the next diagram, even one the
            // size of the last, is set up afresh, its content size with it.
            contentView.isHidden = true
            detailView.isHidden = true
            setup = .empty
            configuring = true
            contentView.transform = .identity
            contentView.frame = .zero
            scrollView.contentInset = .zero
            scrollView.contentSize = .zero
            configuring = false
            // The diagram went (new content, `clear()`): report that there is none.
            settle()
            return
        }
        guard bounds.width > 0, bounds.height > 0 else {
            // No room for now: a table sizes a cell to zero width or height for a moment. The set-up
            // for the diagram stays (the zoomed view, its content size, the zoom and the scroll
            // position), so it is all there when the room comes back. Zoom calls wait until then.
            contentView.isHidden = true
            detailView.isHidden = true
            setup = .noRoom(shown: setup.diagram)
            return
        }
        let zoom = owner.zoom
        let lv = MermaidZoomLevels(width: d.width, height: d.height, in: bounds, zoom: zoom, fontSize: owner.style.fontSize)
        // Without zoom gestures the range is just the rest scale, so nothing zooms.
        let (minZ, maxZ) = lv.range(for: zoom.gestures)
        let current = scrollView.zoomScale
        let target = isUserTransformed && zoom.zooms ? min(max(current, minZ), maxZ) : lv.rest
        let size = d.size
        let isNew = shown !== d
        let firstShow = shown == nil

        configuring = true
        if contentView.bounds.size != size {
            scrollView.minimumZoomScale = min(minZ, 1)
            scrollView.maximumZoomScale = max(maxZ, 1)
            scrollView.zoomScale = 1
            contentView.frame = CGRect(origin: .zero, size: size)
            scrollView.contentSize = size
        }
        setup = .live(d, lv)
        contentView.isHidden = false
        if isNew { contentView.setNeedsDisplay() }
        scrollView.minimumZoomScale = minZ
        scrollView.maximumZoomScale = maxZ
        if scrollView.zoomScale != target { scrollView.zoomScale = target }
        centre()
        scrollView.contentOffset = isUserTransformed ? clamped(scrollView.contentOffset) : initialOffset
        configuring = false
        // The zoom range may have made the scroll view's pinch recognizer: set it for the gestures.
        applyGestures()
        if zoom.pans { replay() }
        applyPending()
        updateBacking()
        if firstShow && owner.window != nil && (scrollView.canScrollHorizontally || scrollView.canScrollVertically) {
            scrollView.flashScrollIndicators()
        }
        settle()
    }

    /// The recognizers for the owner's gestures (``MermaidZoom/gestures``, ``MermaidZoom/doubleTap``):
    /// - Pan unless `.none`. With scrolling off the scroll view's pan never begins, so a drag goes to
    ///   the enclosing list; VoiceOver's scrolling and focus still move the content offset.
    /// - With the two-finger pan, the pan recognizer needs two touches, so every one-finger drag goes to
    ///   the enclosing list, and a two-finger drag pans whichever way it goes.
    /// - Pinch only with `.panAndZoom`. Equal zoom bounds stop the zoom, but the recognizer could still
    ///   begin and claim a two-finger touch, so it is turned off as well. The scroll view makes it
    ///   only once its zoom bounds differ, so this runs again after every change of them.
    /// - Double tap only when it zooms; otherwise the single tap does not wait for it (see
    ///   ``gestureRecognizer(_:shouldRequireFailureOf:)``).
    private func applyGestures() {
        let zoom = owner.zoom
        if scrollView.isScrollEnabled != zoom.pans { scrollView.isScrollEnabled = zoom.pans }
        if scrollView.twoFingerPan != zoom.twoFingerPan { scrollView.twoFingerPan = zoom.twoFingerPan }
        if let pinch = scrollView.pinchGestureRecognizer, pinch.isEnabled != zoom.zooms { pinch.isEnabled = zoom.zooms }
        if doubleTap.isEnabled != zoom.doubleTapZooms { doubleTap.isEnabled = zoom.doubleTapZooms }
    }

    /// Centres the zoomed view on each axis where it is smaller than the view.
    private func centre() {
        let insets = DiagramFit.centeringInsets(content: scrollView.contentSize, bounds: scrollView.bounds.size)
        if scrollView.contentInset != insets { scrollView.contentInset = insets }
    }

    private func clamped(_ offset: CGPoint) -> CGPoint {
        DiagramFit.clampedOffset(offset, content: scrollView.contentSize, insets: scrollView.contentInset, in: scrollView.bounds.size)
    }

    /// The diagram point the initial fit centres on, where the chart starts: the centre of the first
    /// node in reading order (a subgraph can span the whole diagram, so clusters are passed over),
    /// else of the first element, else of the diagram. A diagram with a pinned column (a Gantt chart's
    /// task names on a phone) opens with the column in its own place, so nothing starts hidden under
    /// it. As on Android (`DiagramViewport.update`).
    private var anchor: CGPoint {
        guard let d = shown else { return .zero }
        guard let first = d.elements.first(where: { $0.kind == .node }) ?? d.elements.first else {
            return CGPoint(x: d.width / 2, y: d.height / 2)
        }
        if let column = d.scene.stickyColumn { return CGPoint(x: (column.left + column.right) / 2, y: first.frame.midY) }
        return CGPoint(x: first.frame.midX, y: first.frame.midY)
    }

    /// The scroll position of the initial fit at the current zoom.
    private var initialOffset: CGPoint {
        DiagramFit.initialOffset(
            anchor: anchor, scale: scrollView.zoomScale, content: scrollView.contentSize, insets: scrollView.contentInset, in: scrollView.bounds.size
        )
    }

    /// True at the initial fit: the rest scale, centred on the first node (within half a point).
    var isAtInitialPlacement: Bool {
        guard let lv = levels else { return true }
        let o = scrollView.contentOffset
        let i = initialOffset
        return abs(scrollView.zoomScale - lv.rest) <= lv.rest * (MermaidZoomLevels.sameScale - 1) && abs(o.x - i.x) <= 0.5 && abs(o.y - i.y) <= 0.5
    }

    /// Rasterises the zoomed view at the zoom scale, within the pixel budget, and shows the detail
    /// view over what is on screen when the budget was not enough. The detail view covers only what
    /// shows of the view (inside a scrolling parent and the window, for a view taller than the screen),
    /// grown toward the pixel budget so a little scrolling needs no new drawing.
    func updateBacking() {
        guard let d = shown, !contentView.isHidden else {
            detailView.isHidden = true
            return
        }
        let screen = screenScale
        let zoom = scrollView.zoomScale
        let scale = DiagramFit.backingScale(size: d.size, scale: zoom, screenScale: screen, maxPixels: Self.maxBackingPixels)
        if abs(contentView.contentScaleFactor - scale) > 0.0001 {
            contentView.contentScaleFactor = scale
            contentView.setNeedsDisplay()
        }
        let room = scrollView.bounds.intersection(contentView.frame)
        let visible = room.intersection(owner.convert(owner.visibleBounds(), to: scrollView))
        guard scale < zoom * screen * 0.99, !visible.isNull, !visible.isEmpty else {
            detailView.isHidden = true
            return
        }
        if detailView.isHidden || !detailView.frame.contains(visible) || detailView.contentScaleFactor != screen {
            detailView.frame = Self.detailFrame(visible, within: room, screenScale: screen)
            detailView.contentScaleFactor = screen
            detailView.isHidden = false
            detailView.setNeedsDisplay()
        }
    }

    /// `visible` grown about its centre, within `room`, to as much as the pixel budget holds at
    /// `screenScale` (and never less than `visible`).
    static func detailFrame(_ visible: CGRect, within room: CGRect, screenScale: CGFloat) -> CGRect {
        let budget = maxBackingPixels / (screenScale * screenScale)
        let area = visible.width * visible.height
        guard area > 0, budget > area else { return visible }
        let grow = (budget / area).squareRoot()
        let w = visible.width * grow
        let h = visible.height * grow
        let grown = CGRect(x: visible.midX - w / 2, y: visible.midY - h / 2, width: w, height: h).intersection(room)
        return grown.isNull ? visible : grown.union(visible)
    }

    private var screenScale: CGFloat {
        let s = owner.window?.screen.scale ?? owner.traitCollection.displayScale
        return s >= 1 ? s : 1
    }

    /// Both drawing views paint again (a colour change).
    func repaint() {
        contentView.setNeedsDisplay()
        if !detailView.isHidden { detailView.setNeedsDisplay() }
    }

    func draw(_ view: DiagramLayerView, in context: CGContext) {
        guard let d = shown else { return }
        if view === detailView {
            let origin = contentView.frame.origin
            let zoom = scrollView.zoomScale
            context.translateBy(x: origin.x - detailView.frame.minX, y: origin.y - detailView.frame.minY)
            context.scaleBy(x: zoom, y: zoom)
        }
        owner.drawDiagram(d, in: context)
    }

    // MARK: Zoom from code before a diagram is on screen, and snapshots

    /// Applies ``pending`` now that the views are set up (``DeferredViewport``), as the same calls on
    /// a laid-out view: the restore, then the zoom asked after it, about the centre the restore left
    /// (which an edge may have moved from the snapshot's). With gestures `.none` no touch moves the
    /// diagram, so it is dropped; without zoom the scale is clamped to the rest scale. As on Android,
    /// a snapshot that lands on the initial fit leaves the view untransformed.
    private func applyPending() {
        guard !pending.isEmpty, case .live = setup else { return }
        let p = pending
        pending = DeferredViewport()
        guard owner.zoom.pans else { return }
        if let snapshot = p.restore { applyRestore(snapshot) }
        if let scale = p.zoom { setZoom(scale, animated: false, fromCode: true) }
    }

    /// Puts `snapshot` back on the laid-out view, to be applied again at each new size until the next
    /// gesture (unless it lands on the initial fit).
    private func applyRestore(_ snapshot: MermaidViewportSnapshot) {
        place(snapshot)
        var r = DeferredViewport()
        if isUserTransformed { r.restore(snapshot) }
        placement = .after(r, isTransformed: isUserTransformed)
    }

    /// Applies the calls ``Placement/replayed(_:isTransformed:)`` holds again at the current size, as
    /// the same calls asked there: a restore at its centre, then a zoom asked after it about the centre
    /// the restore left; or a zoom alone from the initial fit, about the centre of the view.
    private func replay() {
        let replayed = placement.calls
        if let snapshot = replayed.restore {
            place(snapshot)
            if let scale = replayed.zoom {
                let centre = viewCentre
                place(MermaidViewportSnapshot(scale: Double(scale), centerX: Double(centre.x), centerY: Double(centre.y)))
            }
        } else if let scale = replayed.zoom {
            let centre = initialCentre
            place(MermaidViewportSnapshot(scale: Double(scale), centerX: Double(centre.x), centerY: Double(centre.y)))
        }
    }

    /// The diagram point at the centre of the view now.
    private var viewCentre: CGPoint {
        owner.convert(CGPoint(x: owner.bounds.midX, y: owner.bounds.midY), to: contentView)
    }

    /// Stops a fling (the scroll view decelerating after a drag) or an animated scroll where it is: a
    /// call from code, and new content, put the diagram where they say, as on Android, where a call
    /// stops the fling too. A drag still under way goes on.
    private func stopMotion() {
        guard !scrollView.isTracking else { return }
        scrollView.setContentOffset(scrollView.contentOffset, animated: false)
    }

    /// The diagram point at the centre of the view at the initial fit (the anchor, unless an edge
    /// stops it there).
    private var initialCentre: CGPoint {
        guard case .live(let d, let lv) = setup, lv.rest > 0 else { return .zero }
        let bounds = scrollView.bounds.size
        let content = CGSize(width: d.size.width * lv.rest, height: d.size.height * lv.rest)
        let insets = DiagramFit.centeringInsets(content: content, bounds: bounds)
        let offset = DiagramFit.initialOffset(anchor: anchor, scale: lv.rest, content: content, insets: insets, in: bounds)
        return CGPoint(x: (offset.x + bounds.width / 2) / lv.rest, y: (offset.y + bounds.height / 2) / lv.rest)
    }

    /// `snapshot`'s scale, clamped, with its centre point at the centre of the view, clamped.
    private func place(_ snapshot: MermaidViewportSnapshot) {
        let target = min(max(CGFloat(snapshot.scale), scrollView.minimumZoomScale), scrollView.maximumZoomScale)
        configuring = true
        if scrollView.zoomScale != target { scrollView.zoomScale = target }
        centre()
        scrollView.contentOffset = DiagramFit.initialOffset(
            anchor: snapshot.center, scale: target, content: scrollView.contentSize, insets: scrollView.contentInset, in: scrollView.bounds.size
        )
        configuring = false
        // The calls being applied stay to be applied again; only whether they moved it changes.
        placement = .after(placement.calls, isTransformed: !isAtInitialPlacement)
    }

    /// A gesture or a call moved the diagram: from now on its zoom and scroll position are kept.
    private func userMoved() {
        placement = .moved
    }

    /// Back to placing the initial fit on every set-up (a new fit, zoom turned off). With
    /// `dropPending`, a zoom or a snapshot waiting for a diagram goes too (a new source).
    func forgetTransform(dropPending: Bool) {
        placement = .initialFit
        if dropPending { pending = DeferredViewport() }
    }

    /// New content: back to the initial fit, dropping what waits, and its first settle is reported.
    func contentChanged() {
        forgetTransform(dropPending: true)
        reportOwed = true
        stopMotion()
    }

    /// The scale and the diagram point at the view's centre, or nil at the initial fit (nothing to
    /// keep) and before a diagram is on screen (unless a snapshot is waiting to be applied: then
    /// that, at the scale of a zoom asked after it).
    var snapshot: MermaidViewportSnapshot? {
        if let waiting = pending.snapshot { return waiting }
        guard case .live = setup, isUserTransformed else { return nil }
        let centre = viewCentre
        return MermaidViewportSnapshot(scale: Double(scrollView.zoomScale), centerX: Double(centre.x), centerY: Double(centre.y))
    }

    // MARK: Where the diagram is

    /// The diagram's placement in the owner's bounds now, or nil unless it is on screen.
    var fit: DiagramFit? {
        guard case .live = setup else { return nil }
        let origin = contentView.convert(CGPoint.zero, to: owner)
        return DiagramFit(scale: scrollView.zoomScale, offsetX: origin.x, offsetY: origin.y)
    }

    var viewport: MermaidViewport? {
        guard case .live(let d, let lv) = setup else { return nil }
        let visible = owner.convert(owner.bounds, to: contentView).intersection(CGRect(origin: .zero, size: d.size))
        let range = lv.range(for: owner.zoom.gestures)
        return MermaidViewport(
            scale: Double(scrollView.zoomScale), visibleBounds: MermaidBounds(visible.isNull ? .zero : visible), minScale: Double(range.minimum),
            maxScale: Double(range.maximum), restScale: Double(lv.rest), isTransformed: isUserTransformed
        )
    }

    /// Tells the owner where the diagram rests (nil once it has none), if that changed, on the next
    /// turn of the main run loop: never from inside layout or a SwiftUI view update. Settles in one
    /// turn report once.
    private func settle() {
        guard !reportScheduled, listenerOwed || owesReport(viewport) else { return }
        reportScheduled = true
        Task { @MainActor [weak self] in self?.report() }
    }

    /// A new listener: it hears where the diagram rests now (nil if nowhere), on the next turn, by the
    /// same report as every change. Read by the listener itself, apart from the reports, a viewport the
    /// view then lost without reporting it again (its last report was nil) would stay with it.
    func reportToNewListener() {
        listenerOwed = true
        settle()
    }

    private func report() {
        reportScheduled = false
        let v = viewport
        let changed = owesReport(v)
        guard changed || listenerOwed else { return }
        listenerOwed = false
        if v != nil { reportOwed = false }
        lastReported = v
        owner.viewportDidSettle(v, changed: changed)
    }

    /// A change, or new content's first diagram (owed until there is one: a nil before it does not
    /// settle the debt).
    private func owesReport(_ v: MermaidViewport?) -> Bool {
        v != lastReported || (reportOwed && v != nil)
    }

    // MARK: Zooming and scrolling

    /// Zooms to `scale` (clamped to the pinch range) about the view's centre. True when it zoomed.
    /// Before the views are set up for a diagram, it waits for them (``pending``). NaN does nothing.
    /// A zoom `fromCode` (the host's, not a VoiceOver action) from the initial fit, or on calls applied
    /// again (``Placement/replayed(_:isTransformed:)``), is applied again at each new size until the
    /// next gesture.
    @discardableResult
    func setZoom(_ scale: CGFloat, animated: Bool, fromCode: Bool = false) -> Bool {
        guard !scale.isNaN else { return false }
        guard case .live = setup else {
            pending.zoom(to: scale)
            return false
        }
        if fromCode { stopMotion() }
        let target = min(max(scale, scrollView.minimumZoomScale), scrollView.maximumZoomScale)
        guard abs(target - scrollView.zoomScale) > 0.0001 else { return false }
        var replay = DeferredViewport()
        if fromCode && (!isUserTransformed || !placement.calls.isEmpty) {
            replay = placement.calls
            replay.zoom(to: scale)
        }
        placement = .after(replay, isTransformed: true)
        let centre = CGPoint(x: owner.bounds.midX, y: owner.bounds.midY)
        zoom(to: target, keeping: owner.convert(centre, to: contentView), at: centre, animated: animated)
        return true
    }

    /// New content, or none, under a finger, or other gestures: what is left of the touch does nothing
    /// (as on Android). Turning a recognizer off and on again cancels what it was recognizing, and it
    /// takes none of the touches already down, so the rest of the touch neither pans, zooms nor taps,
    /// and a pulled edge springs back; the next finger down starts afresh. Only recognizers with a
    /// touch (a fling already under way is not a touch), and always the tap and the double tap: a tap
    /// whose finger lifted waits for the double tap to fail, and must not then fire on the new
    /// content. The tap goes first, so the double tap failing after it frees no tap. (UIKit still counts
    /// the lifted touch in `numberOfTouches` today, so the touch test catches it too; this does not
    /// rely on that.)
    func loseGesture() {
        let recognizers: [UIGestureRecognizer?] = [scrollView.panGestureRecognizer, scrollView.pinchGestureRecognizer, tap, doubleTap, longPress]
        for case let r? in recognizers where r.isEnabled && (r === tap || r === doubleTap || r.numberOfTouches > 0 || r.state == .began || r.state == .changed) {
            r.isEnabled = false
            r.isEnabled = true
        }
    }

    /// Back to the initial fit: the rest scale, centred on the first node.
    func reset(animated: Bool) {
        forgetTransform(dropPending: true)
        guard let lv = levels else { return }
        stopMotion()
        if animated {
            let centre = CGPoint(x: owner.bounds.midX, y: owner.bounds.midY)
            zoom(to: lv.rest, keeping: anchor, at: centre, animated: true)
        } else {
            update()
        }
    }

    private func zoom(to scale: CGFloat, keeping anchor: CGPoint, at viewPoint: CGPoint, animated: Bool) {
        detailView.isHidden = true
        let rect = DiagramFit.zoomRect(keeping: anchor, at: viewPoint, scale: scale, in: scrollView.bounds.size)
        scrollView.zoom(to: rect, animated: animated)
        if !animated {
            centre()
            scrollView.contentOffset = clamped(scrollView.contentOffset)
            updateBacking()
            settle()
        }
    }

    /// Scrolls so `rect` (diagram points) is on screen, without animation. True when it scrolled.
    @discardableResult
    func scrollToVisible(_ rect: CGRect) -> Bool {
        guard shown != nil else { return false }
        let target = contentView.convert(rect, to: scrollView)
        if scrollView.bounds.contains(target) { return false }
        userMoved()
        let before = scrollView.contentOffset
        scrollView.scrollRectToVisible(target.insetBy(dx: -8, dy: -8), animated: false)
        if scrollView.contentOffset == before { return false }
        updateBacking()
        settle()
        return true
    }

    /// A VoiceOver three-finger swipe: a page (most of the view) along the swipe. False at the end.
    func scrollPage(_ direction: UIAccessibilityScrollDirection) -> Bool {
        guard shown != nil else { return false }
        var offset = scrollView.contentOffset
        let page = scrollView.bounds.size
        let x = scrollView.canScrollHorizontally
        let y = scrollView.canScrollVertically
        switch direction {
        case .left where x, .next where x: offset.x += page.width * 0.8
        case .right where x, .previous where x: offset.x -= page.width * 0.8
        case .up where y: offset.y += page.height * 0.8
        case .down where y: offset.y -= page.height * 0.8
        default: return false
        }
        offset = clamped(offset)
        guard offset != scrollView.contentOffset else { return false }
        userMoved()
        scrollView.setContentOffset(offset, animated: false)
        updateBacking()
        settle()
        return true
    }

    // MARK: Gestures

    @objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
        guard liveOwner != nil else { return }
        guard recognizer.state == .ended else { return }
        owner.handleTap(at: recognizer.location(in: owner))
    }

    /// Fires once, when the press is recognized; while it goes on, the pans and the tap cannot begin, so
    /// the rest of the touch neither pans the diagram nor scrolls the list.
    @objc private func handleLongPress(_ recognizer: UILongPressGestureRecognizer) {
        guard liveOwner != nil else { return }
        guard recognizer.state == .began else { return }
        owner.handleLongPress(at: recognizer.location(in: owner))
    }

    /// Fit, readable, zoomed, then back to fit; the tapped point stays under the finger.
    @objc private func handleDoubleTap(_ recognizer: UITapGestureRecognizer) {
        guard liveOwner != nil else { return }
        guard recognizer.state == .ended, owner.zoom.doubleTapZooms, let lv = levels else { return }
        let next = lv.nextStop(after: scrollView.zoomScale)
        userMoved()
        let at = recognizer.location(in: owner)
        zoom(to: next, keeping: recognizer.location(in: contentView), at: at, animated: true)
    }

    func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRequireFailureOf other: UIGestureRecognizer) -> Bool {
        guard liveOwner != nil else { return false }
        // A tap is no tap once it was a long press; a finger lifted early fails the long press at once,
        // so this adds no wait.
        if recognizer === tap && other === longPress { return true }
        // A single tap waits for a possible second one only when double-tap zooms, as in Photos.
        return recognizer === tap && other === doubleTap && owner.zoom.doubleTapZooms
    }

    func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
        guard liveOwner != nil else { return false }
        if recognizer === doubleTap { return owner.zoom.doubleTapZooms && setup.levels != nil }
        // Only on a diagram: never on a placeholder or an error.
        if recognizer === longPress { return owner.onLongPress != nil && owner.diagram != nil }
        return true
    }

    func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        guard liveOwner != nil else { return false }
        // The second press of a double tap is the double tap's, held or not, as on Android.
        if recognizer === longPress { return touch.tapCount < 2 || !owner.zoom.doubleTapZooms }
        return true
    }

    // MARK: UIScrollViewDelegate

    func viewForZooming(in scrollView: UIScrollView) -> UIView? {
        shown == nil ? nil : contentView
    }

    func scrollViewWillBeginZooming(_ scrollView: UIScrollView, with view: UIView?) {
        guard liveOwner != nil else { return }
        guard !configuring else { return }
        detailView.isHidden = true
        if scrollView.pinchGestureRecognizer?.state == .began || scrollView.pinchGestureRecognizer?.state == .changed {
            userMoved()
        }
    }

    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        guard liveOwner != nil else { return }
        owner.updateStickyHeader()
        guard !configuring else { return }
        centre()
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        guard liveOwner != nil else { return }
        owner.updateStickyHeader()
    }

    func scrollViewDidEndZooming(_ scrollView: UIScrollView, with view: UIView?, atScale scale: CGFloat) {
        guard liveOwner != nil else { return }
        guard !configuring else { return }
        centre()
        updateBacking()
        settle()
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        guard liveOwner != nil else { return }
        guard !configuring else { return }
        userMoved()
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        guard liveOwner != nil else { return }
        guard !configuring, !decelerate else { return }
        updateBacking()
        settle()
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        guard liveOwner != nil else { return }
        guard !configuring else { return }
        updateBacking()
        settle()
    }

    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        guard liveOwner != nil else { return }
        guard !configuring else { return }
        updateBacking()
        settle()
    }

    /// Puts `snapshot` back now if a diagram is set up, else at the next set-up that has one. An
    /// invalid snapshot (``MermaidViewportSnapshot/isValid``) does nothing.
    func restore(_ snapshot: MermaidViewportSnapshot) {
        guard snapshot.isValid else { return }
        pending.restore(snapshot)
        if case .live = setup {
            stopMotion()
            applyPending()
            updateBacking()
            settle()
        }
    }
}

/// A restore and a zoom asked for before a diagram is on screen, and the one rule the UIKit view and
/// the SwiftUI state (with no view, or a view that went) keep them by, as Android's views do. The
/// outcome is what the same calls give with the diagram on screen, where a zoom goes about the
/// centre of the view: a restore replaces whatever waits (it sets the scale and the centre both); a
/// zoom replaces a waiting zoom, and a waiting restore takes its scale and keeps its centre. The view
/// applies them as those calls (`DiagramViewport.applyPending`): the restore, then the zoom about the
/// centre the restore left, which an edge may have moved from the snapshot's. It then applies what
/// was asked again at each new size until the next gesture, the same way (`DiagramViewport.Placement.replayed`):
/// a restore at its centre and a zoom after it about the centre it left, a zoom alone from the
/// initial fit.
package struct DeferredViewport: Equatable {
    package private(set) var restore: MermaidViewportSnapshot?
    package private(set) var zoom: CGFloat?

    package init() {}

    package var isEmpty: Bool { restore == nil && zoom == nil }

    package mutating func restore(_ snapshot: MermaidViewportSnapshot) {
        restore = snapshot
        zoom = nil
    }

    package mutating func zoom(to scale: CGFloat) {
        zoom = scale
    }

    /// What waits, as a snapshot (``MermaidUIView/viewportSnapshot`` before the diagram): the restore
    /// at the scale of the zoom asked after it (clamped to a finite scale above 0, as the view clamps
    /// it to its range), or nil with no restore (a zoom alone has no centre). Not what is applied: no
    /// edge has clamped the restore's centre yet.
    package var snapshot: MermaidViewportSnapshot? {
        guard var s = restore else { return nil }
        if let zoom { s.scale = min(max(Double(zoom), .leastNonzeroMagnitude), .greatestFiniteMagnitude) }
        return s
    }
}
#endif
