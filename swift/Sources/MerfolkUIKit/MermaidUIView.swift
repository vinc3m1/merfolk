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
/// The view's intrinsic size is the diagram's own size, scaled down to fit the width it is given
/// (never up); `sizeThatFits(_:)` answers the same for a proposed width. A colour-scheme change
/// (style or trait collection) or a host-colour change is a repaint only: colours are looked up when
/// drawing. A Dynamic Type change measures and lays out again.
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
                setNeedsDisplay()
            }
        }
    }

    /// Called on the main thread when an element is tapped (or activated through VoiceOver).
    public var onTap: ((MermaidTapEvent) -> Void)? {
        didSet { accessibilityChildren = nil }
    }

    /// Called on the main thread whenever ``state`` changes.
    public var onStateChange: ((MermaidState) -> Void)?

    /// How far outside an element a tap still counts, in points on screen (not in the diagram).
    public var tapTolerance: CGFloat = 12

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
    public private(set) var renderCount = 0

    /// Times this view drew a diagram. For tests.
    public var drawCount: Int { renderer.drawCount }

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
    private let stream = MermaidStream()

    /// The newest request, and the sequence number of the one whose result is on screen.
    private var request: MermaidRequest?
    private var appliedSequence = 0

    /// The one render in flight, if any.
    private var task: Task<Void, Never>?
    private var accessibilityChildren: [UIAccessibilityElement]?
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
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(handleTap(_:))))
        if #available(iOS 17.0, *) {
            registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: MermaidUIView, _: UITraitCollection) in
                // The scene holds both palettes: a repaint, no new layout.
                view.setNeedsDisplay()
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
        self.source = source
        self.isComplete = isComplete
        guard let next = stream.update(source, isComplete: isComplete) else { return }
        request = next
        submit()
    }

    /// The diagram's placement in the view's bounds, or nil before one is ready.
    public func diagramFit() -> DiagramFit? {
        guard let d = diagram else { return nil }
        return DiagramFit.of(width: d.width, height: d.height, in: bounds.size)
    }

    /// True when the view draws with the dark palette now.
    public var isDark: Bool { style.isDark(traitCollection) }

    // MARK: Rendering

    /// Shows the newest request: at once when no layout is needed, else by a render after the one in flight.
    private func submit() {
        guard let req = request, req.sequence > appliedSequence else { return }
        if let known = MermaidRendering.peek(req, measurer: measurer, style: style, current: state) {
            apply(req, known)
            return
        }
        let pending = MermaidRendering.pending(req, current: state)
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
            guard let next = try? await MermaidRendering.render(req, measurer: m, style: st, current: current) else { return }
            guard let self, !Task.isCancelled else { return }
            self.task = nil
            if m.fingerprint == self.measurer.fingerprint && st.fontSize == self.style.fontSize { self.apply(req, next) }
            self.submit()
        }
    }

    private func apply(_ req: MermaidRequest, _ newState: MermaidState) {
        guard req.sequence > appliedSequence else { return }  // a newer request is on screen already
        appliedSequence = req.sequence
        if newState != state { setState(newState) }
    }

    /// The measurer or font size changed: stop the render in flight and render the newest request again.
    private func restartRender() {
        task?.cancel()
        task = nil
        appliedSequence = 0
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
        } else {
            refreshMeasurer()
            submit()
        }
    }

    // MARK: Sizing

    private static let errorHeight: CGFloat = 64

    public override var intrinsicContentSize: CGSize {
        if let d = diagram {
            let available = bounds.width > 0 ? bounds.width : nil
            let size = DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: available)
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
        if let d = diagram { return DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: maxWidth) }
        let width = maxWidth ?? 0
        switch state {
        case .placeholder(let estimate):
            return CGSize(width: width, height: CGFloat(estimate.fitted(maxWidth.map { Double($0) } ?? .infinity).height))
        default: return CGSize(width: width, height: Self.errorHeight)
        }
    }

    public override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size != lastLayoutSize else { return }
        let widthChanged = bounds.width != lastLayoutSize.width
        lastLayoutSize = bounds.size
        // The height follows the width when the diagram (or the placeholder's estimate) is scaled down to fit.
        if widthChanged && (diagram != nil || state.estimatedHeight() != nil) { invalidateIntrinsicContentSize() }
        accessibilityChildren = nil
    }

    // MARK: Drawing

    public override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        let dark = isDark
        if let d = diagram, let fit = diagramFit() {
            if style.drawBackground { renderer.drawBackground(style, in: context, dark: dark, rect: bounds) }
            context.saveGState()
            context.translateBy(x: fit.offsetX, y: fit.offsetY)
            context.scaleBy(x: fit.scale, y: fit.scale)
            renderer.draw(d, in: context, style: style, dark: dark)
            context.restoreGState()
        } else if case .failed = state, showsErrorMessage {
            drawError(context, dark: dark)
        }
    }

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

    @objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
        guard recognizer.state == .ended, let element = element(at: recognizer.location(in: self), tolerance: tapTolerance) else { return }
        fireTap(element)
    }

    /// The element under view point `point`, with `tolerance` points of slack on screen.
    public func element(at point: CGPoint, tolerance: CGFloat) -> MermaidElement? {
        guard let d = diagram, let fit = diagramFit() else { return nil }
        let p = fit.toDiagram(point)
        // Screen points to diagram points: divide by the fit scale.
        let t = fit.scale > 0 ? tolerance / fit.scale : tolerance
        return d.hitTest(x: Double(p.x), y: Double(p.y), tolerance: Double(t))
    }

    private func fireTap(_ element: MermaidElement) {
        onTap?(MermaidTapEvent(element))
    }

    // MARK: Accessibility

    private static let minAccessibilitySize: CGFloat = 12

    private func updateAccessibility() {
        accessibilityChildren = nil
        switch state {
        case .ready(let d):
            isAccessibilityElement = false
            accessibilityLabel = d.summary
        case .failed(_, let lastGood):
            isAccessibilityElement = lastGood == nil
            accessibilityLabel = "Diagram error. \(state.message ?? "")"
        case .placeholder:
            isAccessibilityElement = false
            accessibilityLabel = nil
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

    /// One element per row of the scene's element table, in reading order.
    private func buildAccessibilityChildren() -> [UIAccessibilityElement] {
        guard let d = diagram, let fit = diagramFit() else { return [] }
        let minSize = fit.scale > 0 ? Self.minAccessibilitySize / fit.scale : Self.minAccessibilitySize
        var children: [UIAccessibilityElement] = []
        children.reserveCapacity(d.elements.count)
        for element in d.elements {
            let child = MermaidAccessibilityElement(accessibilityContainer: self)
            child.accessibilityLabel = element.label
            child.accessibilityIdentifier = element.id
            child.accessibilityTraits = onTap != nil ? .button : .none
            // Straight edges have no height or width; give every element a findable size.
            let frame = element.frame.insetBy(
                dx: element.frame.width < minSize ? -(minSize - element.frame.width) / 2 : 0,
                dy: element.frame.height < minSize ? -(minSize - element.frame.height) / 2 : 0
            )
            child.accessibilityFrameInContainerSpace = fit.toView(frame)
            child.activate = { [weak self] in
                guard let self, self.onTap != nil else { return false }
                self.fireTap(element)
                return true
            }
            children.append(child)
        }
        return children
    }
}

/// A diagram element for VoiceOver; activating it is a tap.
private final class MermaidAccessibilityElement: UIAccessibilityElement {
    var activate: (() -> Bool)?

    override func accessibilityActivate() -> Bool { activate?() ?? false }
}
#endif
