// The full-screen viewer for UIKit: stable tier. Mirrors merfolk-android's MermaidViewerView.kt and
// MermaidViewerDialog.kt (view API design, section 3.5).
#if canImport(UIKit)
import UIKit
@_spi(Preview) import MerfolkCore

/// A diagram full screen: a bar at the top with a close button on the leading side and, on the
/// trailing side, copy source (when a source is given) and share (when the host sets ``onShare``),
/// and the diagram under it, filling the rest with the ``MermaidZoom/viewer`` zoom inside a 16-point
/// margin.
///
/// It shows the diagram it is given (a row's, from the press event or ``MermaidUIView/diagram``)
/// without rendering it again. Present it full screen (it sets `modalPresentationStyle` to
/// `.fullScreen`: a sheet's swipe down would fight the diagram's vertical pan), hand it the row's zoom
/// with ``restoreViewport(_:)``, and take the viewer's back in ``onClose``, which runs once however
/// it went (its close button, VoiceOver's escape, `dismiss` from code, a container of it dismissed,
/// or, where UIKit says nothing, its being let go):
///
/// ```swift
/// row.onBackgroundTap = { [weak self, weak row] event in
///     guard let row else { return }
///     let viewer = MermaidViewerController(diagram: event.diagram, source: message.text, style: row.style)
///     if let snapshot = row.viewportSnapshot { viewer.restoreViewport(snapshot) }
///     viewer.onClose = { snapshot in
///         if let snapshot { row.restoreViewport(snapshot) } else { row.resetZoom(animated: false) }
///     }
///     self?.present(viewer, animated: true)
/// }
/// ```
///
/// Pushed onto a navigation stack instead, its close button and VoiceOver's escape go back to the
/// screen under it; as the root of a presented container, they dismiss the container.
///
/// The bar is inside the safe area and takes the diagram's colours for the style's scheme: the bar
/// and the space around the diagram are its `background`, the symbols (SF Symbols) its `lineColor`.
/// The buttons are 44 points, labelled with ``MermaidConfiguration/strings`` (`close`, `copySource`,
/// `share`). VoiceOver's escape gesture first returns a zoomed diagram to its fit, then closes.
@MainActor
public final class MermaidViewerController: UIViewController {
    /// The diagram's view, for what the controller does not wrap (`onLongPress`, `onViewportChange`, …).
    public let mermaidView = MermaidUIView()

    /// Whether the copy-source button shows when a source is given. True by default.
    public var showsCopySource = true {
        didSet { updateButtons() }
    }

    /// Called with the diagram on screen when the share button is tapped; nil (the default) shows no
    /// share button. Present your `UIActivityViewController` from it, with the source as text or an
    /// image from `diagram.image()`.
    public var onShare: ((MermaidDiagram) -> Void)? {
        didSet { updateButtons() }
    }

    /// Called when an element of the diagram is tapped (or activated through VoiceOver).
    public var onTap: ((MermaidTapEvent) -> Void)? {
        get { mermaidView.onTap }
        set { mermaidView.onTap = newValue }
    }

    /// Called once when the viewer goes away, however it went, with its zoom (``viewportSnapshot``):
    /// restore the row with it, or reset the row when it is nil. It goes when it is dismissed or popped,
    /// or a container it is in is (a navigation or tab bar controller, presented or pushed), also after
    /// something covered it and was dismissed with it from below, and when it is taken out of a
    /// navigation stack while another screen hides it. Covered or hidden, it has not gone. Shown again,
    /// it calls this again when it next goes. Where it goes with no word from UIKit, it calls this when
    /// it is let go: hidden under another screen of a stack that is dismissed (UIKit tells only the
    /// screen on top), or taken out of its stack while hidden and put in a container that is then
    /// thrown away. Keep no strong reference to the viewer in this closure, or it is never let go.
    public var onClose: ((MermaidViewportSnapshot?) -> Void)?

    /// The viewer's zoom: the scale and the diagram point at the centre. Nil at the initial fit, and
    /// with a layout as authored, whose points mean nothing in the row. That holds while it renders
    /// and after it fails too (the given diagram then shows at the viewer's own fit), so the host
    /// resets the row, as on Android.
    public var viewportSnapshot: MermaidViewportSnapshot? {
        authoredMode ? nil : mermaidView.viewportSnapshot
    }

    /// Starts the viewer from the row's zoom (``MermaidUIView/viewportSnapshot``), clamped to its range
    /// and edges, once the diagram is laid out. Ignored with a layout as authored.
    public func restoreViewport(_ snapshot: MermaidViewportSnapshot) {
        guard !authoredMode else { return }
        mermaidView.restoreViewport(snapshot)
    }

    private let given: MermaidDiagram
    private let source: String?
    private let asAuthored: Bool
    /// The layout as authored (off, rendering with the last one kept, ready or failed) and the render
    /// it waits for.
    private var authored = AuthoredState()
    /// The render as authored in flight, for tests.
    package private(set) var authoredTask: Task<Void, Never>?
    /// Renders the source as authored; tests hold or fail it.
    package var authoredRenderer: AuthoredRenderer = AuthoredRender.standard
    /// The layout as authored, for tests.
    package var authoredLayout: AuthoredLayout { authored.layout }
    /// Where copy source puts the source, for tests.
    package var pasteboard: UIPasteboard = .general

    private let bar = UIStackView()
    package let closeButton = UIButton(type: .system)
    package let copyButton = UIButton(type: .system)
    package let shareButton = UIButton(type: .system)
    private var barColor = UIColor.white

    /// True while the viewer lays the source out as authored: no snapshot goes in or comes out.
    private var authoredMode: Bool { asAuthored && source != nil }

    /// Shows `diagram` as it was laid out, with no render (``MermaidUIView/setDiagram(_:contentID:)``),
    /// drawn with `style`'s colour scheme and colours (pass the row's). `source` is its Mermaid source:
    /// the copy-source button copies it. With `asAuthored` and a source, the source is rendered again
    /// laid out as authored (``MermaidAdaptation/asAuthored``, through `MermaidDiagram.render` and its
    /// caches) and shown once ready, at its initial fit; until then, and if it fails, `diagram` stays.
    /// A new text size, or a new font, font size, source styles or minimum font size on
    /// ``mermaidView``'s style, lays it out again, with the last layout as authored on screen until the
    /// new one is ready. A render in flight stops when the viewer goes.
    public init(diagram: MermaidDiagram, source: String? = nil, style: MermaidStyle = MermaidStyle(), zoom: MermaidZoom = .viewer, asAuthored: Bool = false) {
        given = diagram
        self.source = source
        self.asAuthored = asAuthored
        super.init(nibName: nil, bundle: nil)
        modalPresentationStyle = .fullScreen
        mermaidView.style = style
        mermaidView.zoom = zoom
        mermaidView.setDiagram(diagram)
        mermaidView.onLayoutStyleChange = { [weak self] in self?.layOutAsAuthored() }
    }

    @available(*, unavailable)
    public required init?(coder: NSCoder) {
        nil
    }

    /// The last way out: a viewer that went with no word from UIKit (hidden under another screen of a
    /// stack that was dismissed, or moved while hidden into a container thrown away) hands its zoom back
    /// as it is let go, through the same once-latch, so ``onClose`` still runs exactly once. UIKit lets
    /// controllers go on the main thread; anywhere else there is nothing it may safely read.
    deinit {
        guard Thread.isMainThread else { return }
        MainActor.assumeIsolated { closed() }
    }

    /// The diagram on screen: the one laid out as authored while there is one, else the given one.
    package var shownDiagram: MermaidDiagram { authored.shown(given, source: source) }

    public override func viewDidLoad() {
        super.viewDidLoad()
        bar.axis = .horizontal
        bar.alignment = .center
        bar.isLayoutMarginsRelativeArrangement = true
        bar.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 0, leading: ViewerChrome.barPadding, bottom: 0, trailing: ViewerChrome.barPadding)
        bar.translatesAutoresizingMaskIntoConstraints = false
        mermaidView.translatesAutoresizingMaskIntoConstraints = false
        let spacer = UIView()
        for (button, symbol, action) in [
            (closeButton, ViewerChrome.closeSymbol, #selector(close)),
            (copyButton, ViewerChrome.copySymbol, #selector(copySource)),
            (shareButton, ViewerChrome.shareSymbol, #selector(share)),
        ] {
            button.setImage(UIImage(systemName: symbol, withConfiguration: ViewerChrome.symbolConfiguration), for: .normal)
            button.addTarget(self, action: action, for: .touchUpInside)
            // A button to VoiceOver (UIButton's own trait comes only with the accessibility runtime loaded).
            button.accessibilityTraits = .button
            button.translatesAutoresizingMaskIntoConstraints = false
            NSLayoutConstraint.activate([
                button.widthAnchor.constraint(equalToConstant: ViewerChrome.buttonSize),
                button.heightAnchor.constraint(equalToConstant: ViewerChrome.buttonSize),
            ])
        }
        bar.addArrangedSubview(closeButton)
        bar.addArrangedSubview(spacer)
        bar.addArrangedSubview(copyButton)
        bar.addArrangedSubview(shareButton)
        view.addSubview(bar)
        view.addSubview(mermaidView)
        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            bar.topAnchor.constraint(equalTo: safe.topAnchor),
            bar.leadingAnchor.constraint(equalTo: safe.leadingAnchor),
            bar.trailingAnchor.constraint(equalTo: safe.trailingAnchor),
            bar.heightAnchor.constraint(equalToConstant: ViewerChrome.barHeight),
            // A margin around the diagram: the contain fit is computed inside it.
            mermaidView.topAnchor.constraint(equalTo: bar.bottomAnchor, constant: ViewerChrome.diagramInset),
            mermaidView.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: ViewerChrome.diagramInset),
            mermaidView.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -ViewerChrome.diagramInset),
            mermaidView.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -ViewerChrome.diagramInset),
        ])
        updateButtons()
        refreshColors()
        if #available(iOS 17.0, *) {
            registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (viewer: MermaidViewerController, _: UITraitCollection) in
                viewer.refreshColors()
            }
            registerForTraitChanges([UITraitPreferredContentSizeCategory.self]) { (viewer: MermaidViewerController, _: UITraitCollection) in
                viewer.layOutAsAuthored()
            }
        }
    }

    /// iOS 16: the bar follows a new appearance, and a new text size lays the source out again as
    /// authored (iOS 17 registers for both in `viewDidLoad`).
    public override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if #available(iOS 17.0, *) { return }
        if traitCollection.userInterfaceStyle != previous?.userInterfaceStyle { refreshColors() }
        if traitCollection.preferredContentSizeCategory != previous?.preferredContentSizeCategory { layOutAsAuthored() }
    }

    public override var preferredStatusBarStyle: UIStatusBarStyle {
        ViewerChrome.isDark(barColor) ? .lightContent : .darkContent
    }

    public override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        // Shown, or shown again after it went: it is open until it next goes, and a render as authored
        // stopped when it went starts again.
        isOpen = true
        layOutAsAuthored()
    }

    public override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        // Gone with itself or a container dismissed or popped (by its button, VoiceOver's escape, or from
        // code), also after being covered and dismissed from below. Covered and still there: not gone.
        if isLeaving { closed() }
    }

    public override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        // Taken out of its container while hidden (a pop past it, the stack replaced): it never
        // appears again, so it never disappears again either. Unless the host puts it in another
        // container, or presents it, in the same turn: moved, not gone, so that is looked at after it.
        guard parent == nil, isOpen, viewIfLoaded?.window == nil else { return }
        DispatchQueue.main.async { [self] in
            guard self.parent == nil, presentingViewController == nil, viewIfLoaded?.window == nil else { return }
            closed()
        }
    }

    /// True while the viewer, or a container it is in, is being dismissed or taken out of its parent.
    private var isLeaving: Bool {
        var c: UIViewController? = self
        while let v = c {
            if v.isBeingDismissed || v.isMovingFromParent { return true }
            c = v.parent
        }
        return false
    }

    /// From its first appearance until it goes: ``onClose`` runs once each time it goes.
    private var isOpen = false

    /// The viewer went, however it went (also as it is let go, from `deinit`): stops its render as
    /// authored and hands the zoom back, once.
    private func closed() {
        guard isOpen else { return }
        isOpen = false
        if let task = authoredTask {
            task.cancel()
            authoredTask = nil
            authored.stopped()
        }
        onClose?(viewportSnapshot)
    }

    /// VoiceOver's escape: the diagram view first returns a zoomed diagram to its fit; at its fit the
    /// escape reaches here and closes the viewer.
    public override func accessibilityPerformEscape() -> Bool {
        close()
        return true
    }

    /// The close button: goes back to the screen under the viewer when it was pushed onto a navigation
    /// stack, and dismisses it (or the container it is the root of) otherwise.
    @objc package func close() {
        if let nav = navigationController, let below = screen(below: nav) {
            nav.popToViewController(below, animated: true)
        } else {
            presentingViewController?.dismiss(animated: true)
        }
    }

    /// The controller under the viewer in `nav`'s stack, or nil when the viewer is its root. UIKit gives
    /// a controller pushed inside a presented stack a presenting controller too, so that is no test.
    private func screen(below nav: UINavigationController) -> UIViewController? {
        var entry: UIViewController = self
        while let p = entry.parent, p !== nav { entry = p }
        let stack = nav.viewControllers
        guard let i = stack.firstIndex(where: { $0 === entry }), i > 0 else { return nil }
        return stack[i - 1]
    }

    /// The copy-source button.
    @objc package func copySource() {
        guard let source else { return }
        pasteboard.string = source
    }

    /// The share button.
    @objc package func share() {
        onShare?(shownDiagram)
    }

    /// Lays the source out as authored for the style and text size now, unless that is done or under
    /// way. The diagram on screen stays until the render ends. Only while the viewer is open: loaded
    /// before it is shown, or gone, it starts nothing (showing it lays out for the style then).
    private func layOutAsAuthored() {
        guard authoredMode, isOpen, isViewLoaded, let source else { return }
        let request = AuthoredRequest(given: given, source: source, style: mermaidView.style, contentSizeCategory: AuthoredRender.contentSizeCategory(traitCollection))
        guard let number = authored.begin(request) else { return }
        authoredTask?.cancel()
        let render = authoredRenderer
        authoredTask = Task { [weak self] in
            let result = await render(request.source, request.style, request.contentSizeCategory)
            // Nothing when a newer render was asked for, or the viewer went, meanwhile.
            guard let self, self.authored.end(number, result) else { return }
            self.authoredTask = nil
            self.showAuthored()
        }
    }

    /// Puts the diagram the layout as authored says on screen: the new one when ready, the given one
    /// after a failure.
    private func showAuthored() {
        let shown = shownDiagram
        if mermaidView.diagram !== shown { mermaidView.setDiagram(shown) }
        refreshColors()
    }

    private func updateButtons() {
        let strings = MermaidConfiguration.strings
        closeButton.accessibilityLabel = strings.close
        copyButton.accessibilityLabel = strings.copySource
        shareButton.accessibilityLabel = strings.share
        if #available(iOS 15.0, *) {
            closeButton.toolTip = strings.close
            copyButton.toolTip = strings.copySource
            shareButton.toolTip = strings.share
        }
        copyButton.isHidden = !(showsCopySource && source != nil)
        shareButton.isHidden = onShare == nil
    }

    private func refreshColors() {
        guard isViewLoaded else { return }
        let style = mermaidView.style
        let dark = style.isDark(traitCollection)
        barColor = ViewerChrome.barColor(style, shownDiagram, dark: dark)
        view.backgroundColor = barColor
        bar.tintColor = ViewerChrome.iconColor(style, shownDiagram, dark: dark)
        setNeedsStatusBarAppearanceUpdate()
    }

    /// The bar's colour and the symbols', for tests.
    package var colors: (bar: UIColor, icon: UIColor) { (barColor, bar.tintColor) }
}

/// The viewers' bar on iOS, shared by ``MermaidViewerController`` and the SwiftUI `MermaidViewer`:
/// sizes, symbols and colours. Mirrors merfolk-android's ViewerChrome.kt (which draws its glyphs
/// as paths; iOS uses SF Symbols).
package enum ViewerChrome {
    /// The bar's height and a button's touch target, in points: iOS's 44-point minimum.
    package static let barHeight: CGFloat = 44
    package static let buttonSize: CGFloat = 44
    /// The space between the bar's edges and its first and last buttons.
    package static let barPadding: CGFloat = 8
    /// The margin around the diagram, on each side, in points: the diagram view is inset by it, so the
    /// contain fit leaves the diagram clear of the screen's edges, the bar and the bottom of the safe area.
    package static let diagramInset: CGFloat = 16
    package static let closeSymbol = "xmark"
    package static let copySymbol = "doc.on.doc"
    package static let shareSymbol = "square.and.arrow.up"
    package static let symbolPointSize: CGFloat = 17
    package static let symbolConfiguration = UIImage.SymbolConfiguration(pointSize: symbolPointSize, weight: .semibold)

    /// The bar's colour (and the viewer's, around the diagram): the diagram's `background` under
    /// `style` for the light or `dark` scheme, opaque; white, or black in the dark scheme, when it is clear.
    package static func barColor(_ style: MermaidStyle, _ diagram: MermaidDiagram?, dark: Bool) -> UIColor {
        guard let c = style.palette(dark: dark, diagram: diagram).color(Tokens.background), c.alpha > 0 else {
            return dark ? .black : .white
        }
        return UIColor(red: CGFloat(c.red) / 255, green: CGFloat(c.green) / 255, blue: CGFloat(c.blue) / 255, alpha: 1)
    }

    /// The symbols' colour: the diagram's `lineColor` under `style` for the light or `dark` scheme, opaque.
    package static func iconColor(_ style: MermaidStyle, _ diagram: MermaidDiagram?, dark: Bool) -> UIColor {
        guard let c = style.palette(dark: dark, diagram: diagram).color(Tokens.lineColor), c.alpha > 0 else {
            return dark ? .white : .black
        }
        return UIColor(red: CGFloat(c.red) / 255, green: CGFloat(c.green) / 255, blue: CGFloat(c.blue) / 255, alpha: 1)
    }

    /// Whether `color` is dark (its relative luminance under a half), for the status bar's style.
    package static func isDark(_ color: UIColor) -> Bool {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: &a)
        func linear(_ c: CGFloat) -> CGFloat { c <= 0.03928 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b) < 0.5
    }
}
#endif
