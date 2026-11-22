// The SwiftUI view: stable tier. Mirrors merfolk-compose's Mermaid.kt; wraps MerfolkUIKit's
// MermaidUIView, so both draw identically and share the scene cache.
// iOS only. On macOS this module is empty, so `swift test` can build the whole package.
#if canImport(UIKit)
import MerfolkCore
import MerfolkUIKit
import SwiftUI
import UIKit

/// Draws a Mermaid diagram (native architecture doc, section 8).
///
/// Each new `source` goes through the wrapped ``MermaidUIView``'s streaming session: while
/// `isComplete` is false, only complete statements are drawn, the drawing changes only when one
/// completes, and errors and direction changes are held back until it is true. Pass the whole text
/// so far each time. Rendering runs off the main thread, one render at a time, newest request next;
/// it is cancelled (inside the core) when the view leaves the screen or the font changes. A
/// colour-scheme change only redraws.
///
/// ```swift
/// MermaidView(source, isComplete: !streaming)
///     .mermaidStyle(.automatic)
///     .onMermaidTap { event in print(event.id) }
/// ```
///
/// The view takes the proposed width and the diagram's height at the scale it rests at:
/// `.mermaidFit(.readable)` (the default) scales down to fit the width but never below a readable
/// text size, and a wider diagram pans sideways inside the view; `.mermaidFit(.width)` always fits
/// the width. By default the diagram is laid out for the proposed width (`.mermaidAdaptation`):
/// tighter spacing, narrower labels and a left-to-right flowchart turned to run down, only as far as
/// needed to be readable there. Pinch and double-tap zoom (`.mermaidZoom`), as in ``MermaidUIView``; vertical drags go
/// to an enclosing `ScrollView` or `List`. `placeholder` is shown before the first diagram, given
/// the core's estimated height in points at the view's width; `error` when the source fails and
/// there is no earlier diagram to keep.
public struct MermaidView<Placeholder: View, ErrorContent: View>: View {
    private let source: String
    private let isComplete: Bool
    private let placeholder: ((Double) -> Placeholder)?
    private let error: ((MermaidState) -> ErrorContent)?

    @Environment(\.mermaidStyle) private var style
    @Environment(\.mermaidTapAction) private var tapAction
    @Environment(\.mermaidStateAction) private var stateAction
    @Environment(\.mermaidTapTolerance) private var tapTolerance
    @Environment(\.mermaidZoomOptions) private var zoomOptions
    @Environment(\.mermaidAdaptation) private var adaptation
    @Environment(\.mermaidViewportAction) private var viewportAction
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var state: MermaidState = .placeholder(estimate: .zero)

    /// A diagram with custom placeholder and error views.
    public init(
        _ source: String,
        isComplete: Bool = true,
        @ViewBuilder placeholder: @escaping (_ estimatedHeight: Double) -> Placeholder,
        @ViewBuilder error: @escaping (_ failed: MermaidState) -> ErrorContent
    ) {
        self.source = source
        self.isComplete = isComplete
        self.placeholder = placeholder
        self.error = error
    }

    public var body: some View {
        ZStack(alignment: .topLeading) {
            representable
                // Sized like the hosted view, so the placeholder's height follows the width it is given.
                .overlay(alignment: .topLeading) { placeholderOverlay }
            errorOverlay
        }
    }

    private var representable: some View {
        MermaidRepresentable(
            source: source,
            isComplete: isComplete,
            style: resolvedStyle,
            contentSizeCategory: UIContentSizeCategory(dynamicTypeSize),
            tapTolerance: tapTolerance,
            zoom: zoomOptions,
            adaptation: adaptation,
            onViewportChange: viewportAction,
            showsErrorMessage: error == nil,
            diagramSize: state.diagram?.size,
            estimate: placeholderEstimate,
            onTap: tapAction,
            onStateChange: { view in
                // Reported from inside a view update; apply it on the next turn of the run loop, as the
                // view's state then rather than the one reported: two changes in one turn (the
                // placeholder, then a cached diagram as soon as the width is known) queue two tasks,
                // which need not run in order.
                Task { @MainActor in
                    let next = view.state
                    guard next != state else { return }
                    state = next
                    stateAction?(next)
                }
            }
        )
    }

    private var placeholderEstimate: EstimatedSize? {
        if case .placeholder(let estimate) = state { return estimate }
        return nil
    }

    @ViewBuilder
    private var placeholderOverlay: some View {
        if case .placeholder(let estimate) = state, let placeholder {
            GeometryReader { proxy in
                placeholder(estimate.fitted(Double(proxy.size.width)).height)
            }
        }
    }

    @ViewBuilder
    private var errorOverlay: some View {
        if case .failed(_, nil) = state, let error { error(state) }
    }

    /// `.automatic` follows SwiftUI's colour scheme, so the hosted view need not rely on traits.
    private var resolvedStyle: MermaidStyle {
        var s = style
        if s.colorScheme == .automatic { s.colorScheme = colorScheme == .dark ? .dark : .light }
        return s
    }
}

extension MermaidView where Placeholder == EmptyView, ErrorContent == EmptyView {
    /// A diagram with the default placeholder (empty space of the estimated height) and the
    /// default error message.
    public init(_ source: String, isComplete: Bool = true) {
        self.source = source
        self.isComplete = isComplete
        self.placeholder = nil
        self.error = nil
    }
}

extension View {
    /// The style for Mermaid views inside this view.
    public func mermaidStyle(_ style: MermaidStyle) -> some View {
        environment(\.mermaidStyle, style)
    }

    /// Called on the main thread when an element of a Mermaid view inside this view is tapped (or
    /// activated through VoiceOver). merfolk never acts on a tap itself.
    public func onMermaidTap(_ action: @escaping @MainActor (MermaidTapEvent) -> Void) -> some View {
        environment(\.mermaidTapAction, MermaidTapAction(action))
    }

    /// Called on the main thread whenever a Mermaid view inside this view changes state.
    public func onMermaidStateChange(_ action: @escaping @MainActor (MermaidState) -> Void) -> some View {
        environment(\.mermaidStateAction, MermaidStateAction(action))
    }

    /// How far outside an element a tap still counts, in points on screen. Default 12.
    public func mermaidTapTolerance(_ tolerance: CGFloat) -> some View {
        environment(\.mermaidTapTolerance, tolerance)
    }

    /// How Mermaid views inside this view are first scaled (``MermaidUIView/fit``): `.readable`
    /// (default) keeps labels at least `minimumTextSize` points (11 at the default text size, scaled
    /// by Dynamic Type) and pans what does not fit; `.width` fits the width.
    public func mermaidFit(_ fit: MermaidFit, minimumTextSize: CGFloat = 11) -> some View {
        transformEnvironment(\.mermaidZoomOptions) {
            $0.fit = fit
            $0.minimumTextSize = minimumTextSize
        }
    }

    /// Pinch and double-tap zoom (and the VoiceOver zoom actions) for Mermaid views inside this view,
    /// up to `maximumScale` view points per diagram point. Default on, up to 4, as on Android.
    public func mermaidZoom(_ isEnabled: Bool = true, maximumScale: CGFloat = MermaidZoomLevels.defaultMaximumZoom) -> some View {
        transformEnvironment(\.mermaidZoomOptions) {
            $0.isEnabled = isEnabled
            $0.maximumScale = maximumScale
        }
    }

    /// Whether Mermaid views inside this view are laid out for the width they are given
    /// (``MermaidAdaptation/adaptive``, the default) or as the source asks (``MermaidAdaptation/asAuthored``,
    /// for a host's "Show as authored").
    public func mermaidAdaptation(_ adaptation: MermaidAdaptation) -> some View {
        environment(\.mermaidAdaptation, adaptation)
    }

    /// Called on the main thread when a Mermaid view inside this view settles at a new zoom scale or
    /// scroll position. Delivered on the next turn of the run loop, after the view update and layout
    /// that caused it, so the action may change `@State` or published properties.
    public func onMermaidViewportChange(_ action: @escaping @MainActor (MermaidViewport) -> Void) -> some View {
        environment(\.mermaidViewportAction, MermaidViewportAction(action))
    }
}

struct MermaidZoomOptions: Hashable {
    var fit: MermaidFit = .readable
    var minimumTextSize: CGFloat = 11
    var isEnabled = true
    var maximumScale: CGFloat = MermaidZoomLevels.defaultMaximumZoom
}

struct MermaidViewportAction {
    let action: @MainActor (MermaidViewport) -> Void

    init(_ action: @escaping @MainActor (MermaidViewport) -> Void) {
        self.action = action
    }
}

private struct MermaidZoomOptionsKey: EnvironmentKey {
    static let defaultValue = MermaidZoomOptions()
}

private struct MermaidAdaptationKey: EnvironmentKey {
    static let defaultValue: MermaidAdaptation = .adaptive
}

private struct MermaidViewportActionKey: EnvironmentKey {
    static let defaultValue: MermaidViewportAction? = nil
}

struct MermaidTapAction {
    let action: @MainActor (MermaidTapEvent) -> Void

    init(_ action: @escaping @MainActor (MermaidTapEvent) -> Void) {
        self.action = action
    }
}

struct MermaidStateAction {
    let action: @MainActor (MermaidState) -> Void

    init(_ action: @escaping @MainActor (MermaidState) -> Void) {
        self.action = action
    }

    @MainActor
    func callAsFunction(_ state: MermaidState) { action(state) }
}

private struct MermaidStyleKey: EnvironmentKey {
    static let defaultValue = MermaidStyle()
}

private struct MermaidTapActionKey: EnvironmentKey {
    static let defaultValue: MermaidTapAction? = nil
}

private struct MermaidStateActionKey: EnvironmentKey {
    static let defaultValue: MermaidStateAction? = nil
}

private struct MermaidTapToleranceKey: EnvironmentKey {
    static let defaultValue: CGFloat = 12
}

extension EnvironmentValues {
    var mermaidStyle: MermaidStyle {
        get { self[MermaidStyleKey.self] }
        set { self[MermaidStyleKey.self] = newValue }
    }

    var mermaidTapAction: MermaidTapAction? {
        get { self[MermaidTapActionKey.self] }
        set { self[MermaidTapActionKey.self] = newValue }
    }

    var mermaidStateAction: MermaidStateAction? {
        get { self[MermaidStateActionKey.self] }
        set { self[MermaidStateActionKey.self] = newValue }
    }

    var mermaidTapTolerance: CGFloat {
        get { self[MermaidTapToleranceKey.self] }
        set { self[MermaidTapToleranceKey.self] = newValue }
    }

    var mermaidZoomOptions: MermaidZoomOptions {
        get { self[MermaidZoomOptionsKey.self] }
        set { self[MermaidZoomOptionsKey.self] = newValue }
    }

    var mermaidAdaptation: MermaidAdaptation {
        get { self[MermaidAdaptationKey.self] }
        set { self[MermaidAdaptationKey.self] = newValue }
    }

    var mermaidViewportAction: MermaidViewportAction? {
        get { self[MermaidViewportActionKey.self] }
        set { self[MermaidViewportActionKey.self] = newValue }
    }
}

/// Hosts a ``MermaidUIView``. SwiftUI asks `sizeThatFits` for the size; `diagramSize` changes when
/// a new diagram arrives and `estimate` when the placeholder's guess does, so SwiftUI asks again.
private struct MermaidRepresentable: UIViewRepresentable {
    let source: String
    let isComplete: Bool
    let style: MermaidStyle
    let contentSizeCategory: UIContentSizeCategory
    let tapTolerance: CGFloat
    let zoom: MermaidZoomOptions
    let adaptation: MermaidAdaptation
    let onViewportChange: MermaidViewportAction?
    let showsErrorMessage: Bool
    let diagramSize: CGSize?
    let estimate: EstimatedSize?
    let onTap: MermaidTapAction?
    /// A state change of the hosted view, which the closure reads when it applies it.
    let onStateChange: @MainActor (MermaidUIView) -> Void

    func makeUIView(context: Context) -> MermaidUIView {
        let view = MermaidUIView()
        update(view)
        return view
    }

    func updateUIView(_ view: MermaidUIView, context: Context) {
        update(view)
    }

    private func update(_ view: MermaidUIView) {
        view.contentSizeCategoryOverride = contentSizeCategory
        view.style = style
        view.tapTolerance = tapTolerance
        view.fit = zoom.fit
        view.minimumTextSize = zoom.minimumTextSize
        view.isZoomEnabled = zoom.isEnabled
        view.maximumZoom = zoom.maximumScale
        view.adaptation = adaptation
        if let onViewportChange {
            // MermaidUIView reports on the next turn of the run loop, never inside this update.
            let action = onViewportChange.action
            view.onViewportChange = { viewport in action(viewport) }
        } else {
            view.onViewportChange = nil
        }
        view.showsErrorMessage = showsErrorMessage
        if let onTap {
            let action = onTap.action
            view.onTap = { event in action(event) }
        } else {
            view.onTap = nil
        }
        let report = onStateChange
        view.onStateChange = { [weak view] _ in
            if let view { report(view) }
        }
        view.setSource(source, isComplete: isComplete)
    }

    static func dismantleUIView(_ view: MermaidUIView, coordinator: ()) {
        // A list can dismantle a row's view and make a new one for the same row: the old view must not
        // report into the row's state after the new one has (a late placeholder would undo a ready).
        view.onStateChange = nil
        view.onViewportChange = nil
        view.onTap = nil
        view.cancelRender()
    }

    /// Takes the proposed width, as Compose's `fillMaxWidth` does, with the diagram centred and
    /// scaled down to fit (or, with `.readable`, to its readable floor, panning the rest); the height
    /// follows. With no proposed width (`.fixedSize()`), the diagram's own width, laid out as authored.
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: MermaidUIView, context: Context) -> CGSize? {
        let width = proposal.width ?? .infinity
        // The width the layout is planned for: a new width class re-plans now, so a cached diagram
        // for it is sized here. No proposal (infinity) is unbounded, as authored.
        let fitted = uiView.sizeThatFits(CGSize(width: width, height: .infinity))
        guard width.isFinite, width > 0 else { return fitted }
        return CGSize(width: width, height: fitted.height)
    }
}
extension MermaidColor {
    /// A host theme colour from a SwiftUI `Color`, resolved for each scheme (see `MermaidStyle.colors`).
    public init(_ color: Color) {
        self.init(UIColor(color))
    }

    public init(light: Color, dark: Color) {
        self.init(light: UIColor(light), dark: UIColor(dark))
    }
}
#endif
