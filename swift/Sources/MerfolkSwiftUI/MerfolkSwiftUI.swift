// The SwiftUI view: stable tier. Mirrors merfolk-compose's Mermaid.kt; wraps MerfolkUIKit's
// MermaidUIView, so both draw identically and share the scene cache.
// iOS only. On macOS this module is empty, so `swift test` can build the whole package.
#if canImport(UIKit)
import Combine
import MerfolkCore
// Re-exported, with the MerfolkCore it re-exports: `import MerfolkSwiftUI` is the one import a host needs.
@_exported import MerfolkUIKit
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
/// The view takes the proposed width and the diagram's height at the scale it rests at
/// (`.mermaidZoom(_:)` sets the fit): the readable fit (the default) scales down to fit the width but
/// never below a readable text size, and a wider diagram pans sideways inside the view; `.width`
/// always fits the width. Whatever height SwiftUI proposes, the view is the diagram's height (except
/// with `.contain`, which fills a finite one), so a `.frame(height:)` does not cap it;
/// `.mermaidMaxHeight(_:)` does, and a taller diagram pans inside.
/// By default the diagram is laid out for the proposed width (`.mermaidOptions`):
/// tighter spacing, narrower labels and a left-to-right flowchart turned to run down, only as far as
/// needed to be readable there. Pinch and double-tap zoom and pan (`.mermaidZoom(_:)`'s `gestures`
/// say which), as in ``MermaidUIView``; vertical drags go
/// to an enclosing `ScrollView` or `List`. `placeholder` is shown before the first diagram, given
/// the core's estimated height in points at the view's width (capped, under `.mermaidMaxHeight`), and
/// with ``init(_:isComplete:contentID:viewport:drawingPlaceholder:error:)`` whether a render has been out
/// over a second (`isDrawing`: the default placeholder then shows an activity indicator and "Drawing…");
/// `error` when the source fails and there is no earlier diagram to keep, given why (a ``MermaidFailure``).
///
/// To read or set the zoom from code, pass a ``MermaidViewportState`` as `viewport`:
///
/// ```swift
/// @StateObject private var viewport = MermaidViewportState()
///
/// MermaidView(source, viewport: viewport)
/// Button("Reset zoom") { viewport.resetZoom(animated: true) }
///     .disabled(!viewport.isTransformed)
/// ```
///
/// To show a diagram you already have (a row's, in a full-screen viewer) with no render, use
/// ``init(diagram:contentID:viewport:)``.
public struct MermaidView<Placeholder: View, ErrorContent: View>: View {
    private let source: String
    /// The diagram given by ``init(diagram:contentID:viewport:)``, shown instead of rendering `source`.
    private let diagram: MermaidDiagram?
    private let isComplete: Bool
    private let contentID: AnyHashable?
    private let placeholder: ((Double, Bool) -> Placeholder)?
    private let error: ((MermaidFailure) -> ErrorContent)?
    private let viewportState: MermaidViewportState?

    @Environment(\.mermaidStyle) private var style
    @Environment(\.mermaidTapAction) private var tapAction
    @Environment(\.mermaidBackgroundTapAction) private var backgroundTapAction
    @Environment(\.mermaidLongPressAction) private var longPressAction
    @Environment(\.mermaidStateAction) private var stateAction
    @Environment(\.mermaidTapTolerance) private var tapTolerance
    @Environment(\.mermaidZoom) private var zoom
    @Environment(\.mermaidOptions) private var options
    @Environment(\.mermaidViewportAction) private var viewportAction
    @Environment(\.mermaidMaxHeight) private var maxHeight
    @Environment(\.mermaidAccessibility) private var accessibility
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var state: MermaidState = .placeholder(estimate: .zero)

    /// A diagram with custom placeholder and error views. `viewport` reads and sets its zoom from
    /// code; by default the view keeps its own. `contentID` says which piece of content `source` is (a
    /// chat message's id, a document's), as for ``MermaidUIView/setSource(_:isComplete:contentID:)``:
    /// the last good diagram is kept behind an error only within one content; with none, a source that
    /// does not continue the previous one is new content.
    public init(
        _ source: String,
        isComplete: Bool = true,
        contentID: AnyHashable? = nil,
        viewport: MermaidViewportState? = nil,
        @ViewBuilder placeholder: @escaping (_ estimatedHeight: Double) -> Placeholder,
        @ViewBuilder error: @escaping (_ failure: MermaidFailure) -> ErrorContent
    ) {
        self.source = source
        self.diagram = nil
        self.isComplete = isComplete
        self.contentID = contentID
        self.viewportState = viewport
        self.placeholder = { height, _ in placeholder(height) }
        self.error = error
    }

    /// A diagram with custom placeholder and error views, the placeholder also given `isDrawing`: true
    /// once a render the view asked for has not come back after a second (a slow or busy device), when
    /// it should show that the diagram is still drawing (the default placeholder shows an activity
    /// indicator and `MermaidStrings.drawing`). Only the work budget fails a diagram (`MF3004`), never
    /// the time it takes. The rest as for ``init(_:isComplete:contentID:viewport:placeholder:error:)``.
    public init(
        _ source: String,
        isComplete: Bool = true,
        contentID: AnyHashable? = nil,
        viewport: MermaidViewportState? = nil,
        @ViewBuilder drawingPlaceholder placeholder: @escaping (_ estimatedHeight: Double, _ isDrawing: Bool) -> Placeholder,
        @ViewBuilder error: @escaping (_ failure: MermaidFailure) -> ErrorContent
    ) {
        self.source = source
        self.diagram = nil
        self.isComplete = isComplete
        self.contentID = contentID
        self.viewportState = viewport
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
            diagram: diagram,
            isComplete: isComplete,
            contentID: contentID,
            style: resolvedStyle,
            contentSizeCategory: UIContentSizeCategory(dynamicTypeSize),
            tapTolerance: tapTolerance,
            zoom: zoom,
            options: options,
            accessibility: accessibility,
            viewportState: viewportState,
            asks: viewportState?.asks ?? .none,
            onViewportChange: viewportAction,
            showsErrorMessage: error == nil,
            showsDrawingIndicator: placeholder == nil,
            diagramSize: state.diagram?.size,
            estimate: placeholderEstimate,
            maxHeight: maxHeight,
            onTap: tapAction,
            onBackgroundTap: backgroundTapAction,
            onLongPress: longPressAction,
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
        if case .placeholder(let estimate, _) = state { return estimate }
        return nil
    }

    @ViewBuilder
    private var placeholderOverlay: some View {
        if case .placeholder(let estimate, let isDrawing) = state, let placeholder {
            GeometryReader { proxy in
                // The height the view reserves for it: the estimate, capped as the view is.
                let height = MermaidSizing.height(desired: CGFloat(estimate.fitted(Double(proxy.size.width)).height), maxHeight: maxHeight)
                placeholder(Double(height), isDrawing)
            }
        }
    }

    @ViewBuilder
    private var errorOverlay: some View {
        if case .failed(let diagnostics, nil) = state, let error { error(MermaidFailure(diagnostics: diagnostics)) }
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
    /// default error message. `viewport` reads and sets its zoom from code; by default the view
    /// keeps its own. `contentID` as for ``init(_:isComplete:contentID:viewport:placeholder:error:)``.
    public init(_ source: String, isComplete: Bool = true, contentID: AnyHashable? = nil, viewport: MermaidViewportState? = nil) {
        self.source = source
        self.diagram = nil
        self.isComplete = isComplete
        self.contentID = contentID
        self.viewportState = viewport
        self.placeholder = nil
        self.error = nil
    }

    /// A diagram you already have (another view's, a headless `MermaidDiagram.render`'s), shown as it was
    /// laid out (``MermaidUIView/setDiagram(_:contentID:)``): ready on its first frame, with no parse, no
    /// render and no placeholder. The style's colour scheme, colours and background apply, but its font
    /// and font size, the proposed width and the adaptation do not, as they would need a new layout; give
    /// it the style the diagram was rendered with, since the readable fit reads its font size. Its text is
    /// drawn from the diagram's own CoreText lines, so it draws exactly what the first view did. A diagram
    /// of another stream, or a new `contentID`, is new content: the zoom goes back to the initial fit,
    /// unless `viewport` has a restore waiting for it (`MermaidViewportState(restoring:)`). The diagrams
    /// one source gives as it streams in (a row's, read from `.onMermaidStateChange`) are one content, as
    /// the growing source is: each keeps the zoom.
    public init(diagram: MermaidDiagram, contentID: AnyHashable? = nil, viewport: MermaidViewportState? = nil) {
        self.source = ""
        self.diagram = diagram
        self.isComplete = true
        self.contentID = contentID
        self.viewportState = viewport
        self.placeholder = nil
        self.error = nil
        // Ready on the first frame: SwiftUI sizes the view by its diagram before the view reports it.
        _state = State(initialValue: .ready(diagram))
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

    /// Called on the main thread when a tap on a Mermaid view inside this view hits no element (empty
    /// space, or farther than the tap tolerance from every element) while a diagram is shown: tap to open
    /// it full screen, say. The event has the diagram and no element. It waits for the double tap exactly
    /// when ``onMermaidTap(_:)`` does. VoiceOver offers it as an action on every element
    /// (``MermaidStrings/backgroundTapAction``, "Open"). merfolk never acts on it itself.
    public func onMermaidBackgroundTap(_ action: @escaping @MainActor (MermaidPressEvent) -> Void) -> some View {
        environment(\.mermaidBackgroundTapAction, MermaidPressAction(action))
    }

    /// Called on the main thread when a finger stays down on a Mermaid view inside this view for the
    /// long-press duration without moving, on an element (the event's) or on empty space; VoiceOver's
    /// double-tap-and-hold makes one. The rest of that touch is neither a tap nor a pan, and the list does
    /// not scroll. Without it the view has no long press of its own, so a `.contextMenu` on it, or on its
    /// row, keeps working.
    public func onMermaidLongPress(_ action: @escaping @MainActor (MermaidPressEvent) -> Void) -> some View {
        environment(\.mermaidLongPressAction, MermaidPressAction(action))
    }

    /// Called on the main thread whenever a Mermaid view inside this view changes state.
    public func onMermaidStateChange(_ action: @escaping @MainActor (MermaidState) -> Void) -> some View {
        environment(\.mermaidStateAction, MermaidStateAction(action))
    }

    /// How far outside an element a tap still counts, in points on screen. Default 12.
    public func mermaidTapTolerance(_ tolerance: CGFloat) -> some View {
        environment(\.mermaidTapTolerance, tolerance)
    }

    /// How Mermaid views inside this view are first scaled and which touches move them
    /// (``MermaidUIView/zoom``): `.inline` by default (the readable fit, pan and zoom, double tap on),
    /// `.fixed` for a picture that never moves, `.viewer` for a screen of its own, or any
    /// ``MermaidZoom``, such as `MermaidZoom(gestures: .pan)` for a row that pans but never zooms. With
    /// `.contain` the view fills the size it is proposed, with the diagram as large as fits, up to 2x.
    /// An inner `.mermaidZoom` replaces an outer one whole: fields it leaves at their defaults do not
    /// come from the outer one.
    public func mermaidZoom(_ zoom: MermaidZoom) -> some View {
        environment(\.mermaidZoom, zoom)
    }

    /// What Mermaid views inside this view are laid out for besides their width (``MermaidUIView/options``):
    /// the adaptation (``MermaidAdaptation/adaptive``, the default, or ``MermaidAdaptation/asAuthored``
    /// for a host's "Show as authored") and the time a Gantt chart's today line marks (nil, the
    /// default, for none; merfolk never reads the clock: pass a new time, from a `TimelineView`, say).
    public func mermaidOptions(_ options: MermaidOptions) -> some View {
        environment(\.mermaidOptions, options)
    }

    /// How VoiceOver meets Mermaid views inside this view (``MermaidUIView/accessibility``): `.elements`
    /// (the default) makes every element a stop of its own; `.summary` makes each diagram one element,
    /// read as its summary, with "Open" (``onMermaidBackgroundTap(_:)``, also a double tap) and the zoom
    /// actions, and no element children: for list rows, so a long chat is not a swipe through every node.
    public func mermaidAccessibility(_ accessibility: MermaidAccessibility) -> some View {
        environment(\.mermaidAccessibility, accessibility)
    }

    /// Caps Mermaid views inside this view at `height` points; a taller diagram fits or pans inside, as
    /// in a ``MermaidUIView`` of that height (with the contain fit, it fits). nil (the default)
    /// removes the cap. A `.frame(height:)` does not cap the view: SwiftUI gives a frame's height and a
    /// stack's or list row's share in the same form.
    public func mermaidMaxHeight(_ height: CGFloat?) -> some View {
        environment(\.mermaidMaxHeight, height)
    }

    /// Called on the main thread when a Mermaid view inside this view settles at a new zoom scale or
    /// scroll position. Delivered on the next turn of the run loop, after the view update and layout
    /// that caused it, so the action may change `@State` or published properties.
    public func onMermaidViewportChange(_ action: @escaping @MainActor (MermaidViewport) -> Void) -> some View {
        environment(\.mermaidViewportAction, MermaidViewportAction(action))
    }
}

struct MermaidViewportAction {
    let action: @MainActor (MermaidViewport) -> Void

    init(_ action: @escaping @MainActor (MermaidViewport) -> Void) {
        self.action = action
    }
}

private struct MermaidZoomKey: EnvironmentKey {
    static let defaultValue = MermaidZoom.inline
}

private struct MermaidOptionsKey: EnvironmentKey {
    static let defaultValue = MermaidOptions()
}

private struct MermaidViewportActionKey: EnvironmentKey {
    static let defaultValue: MermaidViewportAction? = nil
}

private struct MermaidMaxHeightKey: EnvironmentKey {
    static let defaultValue: CGFloat? = nil
}

private struct MermaidAccessibilityKey: EnvironmentKey {
    static let defaultValue = MermaidAccessibility.elements
}

struct MermaidTapAction {
    let action: @MainActor (MermaidTapEvent) -> Void

    init(_ action: @escaping @MainActor (MermaidTapEvent) -> Void) {
        self.action = action
    }
}

struct MermaidPressAction {
    let action: @MainActor (MermaidPressEvent) -> Void

    init(_ action: @escaping @MainActor (MermaidPressEvent) -> Void) {
        self.action = action
    }
}

private struct MermaidBackgroundTapActionKey: EnvironmentKey {
    static let defaultValue: MermaidPressAction? = nil
}

private struct MermaidLongPressActionKey: EnvironmentKey {
    static let defaultValue: MermaidPressAction? = nil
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

    var mermaidBackgroundTapAction: MermaidPressAction? {
        get { self[MermaidBackgroundTapActionKey.self] }
        set { self[MermaidBackgroundTapActionKey.self] = newValue }
    }

    var mermaidLongPressAction: MermaidPressAction? {
        get { self[MermaidLongPressActionKey.self] }
        set { self[MermaidLongPressActionKey.self] = newValue }
    }

    var mermaidStateAction: MermaidStateAction? {
        get { self[MermaidStateActionKey.self] }
        set { self[MermaidStateActionKey.self] = newValue }
    }

    var mermaidTapTolerance: CGFloat {
        get { self[MermaidTapToleranceKey.self] }
        set { self[MermaidTapToleranceKey.self] = newValue }
    }

    /// `.mermaidZoom(_:)`: one value, so an inner modifier replaces an outer one whole.
    var mermaidZoom: MermaidZoom {
        get { self[MermaidZoomKey.self] }
        set { self[MermaidZoomKey.self] = newValue }
    }

    var mermaidOptions: MermaidOptions {
        get { self[MermaidOptionsKey.self] }
        set { self[MermaidOptionsKey.self] = newValue }
    }

    var mermaidViewportAction: MermaidViewportAction? {
        get { self[MermaidViewportActionKey.self] }
        set { self[MermaidViewportActionKey.self] = newValue }
    }

    var mermaidMaxHeight: CGFloat? {
        get { self[MermaidMaxHeightKey.self] }
        set { self[MermaidMaxHeightKey.self] = newValue }
    }

    var mermaidAccessibility: MermaidAccessibility {
        get { self[MermaidAccessibilityKey.self] }
        set { self[MermaidAccessibilityKey.self] = newValue }
    }
}

/// Hosts a ``MermaidUIView``. SwiftUI asks `sizeThatFits` for the size; `diagramSize` changes when
/// a new diagram arrives and `estimate` when the placeholder's guess does, so SwiftUI asks again.
private struct MermaidRepresentable: UIViewRepresentable {
    let source: String
    /// A given diagram, shown instead of rendering `source`.
    let diagram: MermaidDiagram?
    let isComplete: Bool
    let contentID: AnyHashable?
    let style: MermaidStyle
    let contentSizeCategory: UIContentSizeCategory
    let tapTolerance: CGFloat
    let zoom: MermaidZoom
    let options: MermaidOptions
    let accessibility: MermaidAccessibility
    let viewportState: MermaidViewportState?
    /// The state's calls on the view: each brings an update of this view, which ends them
    /// (``MermaidViewportState/attach(_:)``), as each call on Compose's state brings a composition.
    @ObservedObject var asks: MermaidViewportState.Asks
    let onViewportChange: MermaidViewportAction?
    let showsErrorMessage: Bool
    let showsDrawingIndicator: Bool
    let diagramSize: CGSize?
    let estimate: EstimatedSize?
    /// `.mermaidMaxHeight`: the most the view's height may be, or nil for no cap.
    let maxHeight: CGFloat?
    let onTap: MermaidTapAction?
    let onBackgroundTap: MermaidPressAction?
    let onLongPress: MermaidPressAction?
    /// A state change of the hosted view, which the closure reads when it applies it.
    let onStateChange: @MainActor (MermaidUIView) -> Void

    /// The viewport state attached to the view, so a new one (or none) detaches the old.
    final class Coordinator {
        var viewportState: MermaidViewportState?
        /// What the view was last sized by: a change reaches ``MermaidUIView/hostSizeChanged()``.
        var sizedBy: Sizing?
    }

    /// What SwiftUI sizes the hosted view by, from the view's state.
    struct Sizing: Equatable {
        let diagramSize: CGSize?
        let estimate: EstimatedSize?
        let maxHeight: CGFloat?
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> MermaidUIView {
        let view = MermaidUIView()
        update(view, context.coordinator)
        return view
    }

    func updateUIView(_ view: MermaidUIView, context: Context) {
        update(view, context.coordinator)
    }

    private func update(_ view: MermaidUIView, _ coordinator: Coordinator) {
        // A state change applied while a List keeps the row hidden: the row is sized again when it shows.
        let sizing = Sizing(diagramSize: diagramSize, estimate: estimate, maxHeight: maxHeight)
        if coordinator.sizedBy != sizing {
            coordinator.sizedBy = sizing
            view.hostSizeChanged()
        }
        view.contentSizeCategoryOverride = contentSizeCategory
        view.style = style
        view.tapTolerance = tapTolerance
        view.zoom = zoom
        view.options = options
        view.accessibility = accessibility
        if let onViewportChange {
            // MermaidUIView reports on the next turn of the run loop, never inside this update.
            let action = onViewportChange.action
            view.onViewportChange = { viewport in action(viewport) }
        } else {
            view.onViewportChange = nil
        }
        view.showsErrorMessage = showsErrorMessage
        view.showsDrawingIndicator = showsDrawingIndicator
        if let onTap {
            let action = onTap.action
            view.onTap = { event in action(event) }
        } else {
            view.onTap = nil
        }
        if let onBackgroundTap {
            let action = onBackgroundTap.action
            view.onBackgroundTap = { event in action(event) }
        } else {
            view.onBackgroundTap = nil
        }
        if let onLongPress {
            let action = onLongPress.action
            view.onLongPress = { event in action(event) }
        } else {
            view.onLongPress = nil
        }
        let report = onStateChange
        view.onStateChange = { [weak view] _ in
            if let view { report(view) }
        }
        // A list that reuses this view for another message hands it that message's state: the old state
        // takes the view's zoom before the new source resets it, so it has it for its own message.
        if coordinator.viewportState !== viewportState {
            coordinator.viewportState?.detach(view)
            coordinator.viewportState = viewportState
        }
        if let diagram {
            view.setDiagram(diagram, contentID: contentID)
        } else {
            view.setSource(source, isComplete: isComplete, contentID: contentID)
        }
        // After the content, so a waiting zoom or snapshot is not dropped as belonging to an older one.
        viewportState?.attach(view)
    }

    static func dismantleUIView(_ view: MermaidUIView, coordinator: Coordinator) {
        coordinator.viewportState?.detach(view)
        coordinator.viewportState = nil
        // Also when the state took another view first (it let this one go then): never a report from
        // a view that went.
        view.onViewportSettle = nil
        // A list can dismantle a row's view and make a new one for the same row: the old view must not
        // report into the row's state after the new one has (a late placeholder would undo a ready).
        view.onStateChange = nil
        view.onViewportChange = nil
        view.onTap = nil
        view.onBackgroundTap = nil
        view.onLongPress = nil
        view.cancelRender()
    }

    /// Takes the proposed width, as Compose's `fillMaxWidth` does, with the diagram centred and
    /// scaled down to fit (or, with `.readable`, to its readable floor, panning the rest); the height
    /// follows, capped by `.mermaidMaxHeight`. With no proposed width (`.fixedSize()`), the diagram's
    /// own width, laid out as authored. With `.contain`, a finite proposed height is taken too (capped
    /// the same way), so the view fills a screen or a frame (view API design, section 3.4); with none
    /// (a list, a `ScrollView`) or SwiftUI's zero probe, the height of the diagram contained in the width.
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: MermaidUIView, context: Context) -> CGSize? {
        let width = proposal.width ?? .infinity
        // Only the contain fit reads the proposed height. For the others a frame's height and a stack's
        // or a List row's share come in the same form, and taking a list row's stale share kept rows
        // short (section 3.4): they take the diagram's height, and only `.mermaidMaxHeight` caps it.
        let fills = zoom.fit == .contain && (proposal.height.map { $0.isFinite && $0 > 0 } ?? false)
        let box = fills ? MermaidSizing.height(desired: proposal.height ?? .infinity, maxHeight: maxHeight) : .infinity
        // The width the layout is planned for: a new width class re-plans now, so a cached diagram
        // for it is sized here. No proposal (infinity) is unbounded, as authored.
        let fitted = uiView.sizeThatFits(CGSize(width: width, height: box))
        if fills { return CGSize(width: width.isFinite && width > 0 ? width : fitted.width, height: box) }
        let height = MermaidSizing.height(desired: fitted.height, maxHeight: maxHeight)
        guard width.isFinite, width > 0 else { return CGSize(width: fitted.width, height: height) }
        return CGSize(width: width, height: height)
    }
}

/// How ``MermaidView`` answers SwiftUI for its height (the view API design, section 3.4).
enum MermaidSizing {
    /// `desired` (the diagram's height at the proposed width, the placeholder's estimate, or the height
    /// the contain fit fills) capped by `.mermaidMaxHeight`: min(`desired`, `maxHeight`). A cap below 0
    /// is 0; nil or NaN is none.
    static func height(desired: CGFloat, maxHeight: CGFloat?) -> CGFloat {
        guard let maxHeight, !maxHeight.isNaN else { return desired }
        return min(desired, max(0, maxHeight))
    }
}
/// The zoom of one ``MermaidView``, for hosts that read or set it from code. Mirrors merfolk-compose's
/// `MermaidViewportState`. Keep it in `@StateObject` (or a model) and pass it as
/// `MermaidView(source, viewport:)`; one state belongs to one view at a time.
///
/// ``viewport`` (and so ``scale`` and ``isTransformed``) is published each time the diagram settles:
/// after a pinch, a double-tap, a pan or a call ends, never during a gesture, so a view that shows it
/// is not redrawn on every frame. Zooming from code is a view transform, never a re-layout.
///
/// While no diagram shows through the state (no view shows it, a list row scrolled off, or its view
/// has no diagram yet), ``viewport`` is nil and the other values say what the state holds for the
/// diagram to come: ``snapshot`` the restore, ``scale`` its scale (or a zoom's, as asked), and
/// ``isTransformed`` whether it holds anything, so a fresh `MermaidViewportState(restoring:)` is
/// transformed, and one reset is not.
///
/// To keep the zoom across launches, save ``snapshot`` (it is `Codable`, for `@SceneStorage`) and
/// pass it back to ``init(restoring:)`` or ``restore(_:)``.
@MainActor
public final class MermaidViewportState: ObservableObject {
    /// Where the diagram settled last, or nil while none is on screen through this state: before the
    /// first, after new content with nothing to show, and from the turn after its view goes (a list row
    /// scrolled off) until another shows it.
    @Published public private(set) var viewport: MermaidViewport?

    /// View points per diagram point when the diagram last settled. With no diagram on screen, the
    /// scale the state holds for the next one: a restore's (at the scale of a zoom asked after it) or
    /// a zoom's, as asked (the view clamps it to its range); 1 when it holds none.
    public var scale: CGFloat {
        if let viewport { return CGFloat(viewport.scale) }
        let held = holds
        if let s = held.snapshot { return CGFloat(s.scale) }
        return held.zoom ?? 1
    }

    /// True once a gesture or a call moved the diagram from its initial fit; ``resetZoom(animated:)``
    /// and a source that does not continue the last clear it. With no diagram on screen, true while
    /// the state holds a restore or a zoom for the next one.
    public var isTransformed: Bool {
        if let viewport { return viewport.isTransformed }
        return !holds.isEmpty
    }

    /// The scale and the diagram point at the centre of the view, to save or to hand to another view's
    /// state (a row's zoom to a full-screen viewer, and back); nil at the initial fit. Before the
    /// diagram is on screen, a restore waiting for it, at the scale of a zoom asked after it.
    public var snapshot: MermaidViewportSnapshot? {
        if let view = attachedView { return view.viewportSnapshot }
        return waiting.snapshot
    }

    /// Whether a view shows the state, and what the state keeps in each case. Attached, the view holds
    /// the zoom, and the state what it was asked since the view's last update; detached, the state
    /// holds what the last view held for its content and what it was asked since.
    private var phase = Phase.detached(nil, asked: DeferredViewport())

    private enum Phase {
        /// No view shows the state. `last`: what the view that went held for its content (a zoom on
        /// screen, or a restore and a zoom still waiting for a diagram), which a new view (a list row
        /// made again) gets only for the same content, as new content resets the zoom. `asked`: what
        /// the host asked since, by the rule the views keep (`DeferredViewport`), for whatever content
        /// comes next.
        case detached(Detached?, asked: DeferredViewport)
        /// A view shows the state.
        case attached(Attached)
    }

    private struct Detached {
        var held: DeferredViewport
        var content: Content
    }

    private struct Attached {
        weak var view: MermaidUIView?
        /// The content the view showed at the representable's last update.
        var shown: Content
        /// What the host asked of the view, in a window, since the representable's last update. An
        /// update that brings new content gives it to that content, which the view had reset:
        /// `source = b` and `restore(saved[b])` in one action reach the view before the update that
        /// sets the new source. Each call brings an update (``MermaidViewportState/asks``), which ends
        /// it: the update of that action, or one of its own, so a call is never carried to content that
        /// comes later.
        var sinceUpdate = DeferredViewport()
    }

    /// Which content a view showed, to tell new content by the render loop's rule (as
    /// ``MermaidUIView`` does): a given diagram of another stream, or a source that does not continue the last.
    private struct Content {
        let source: String
        let contentID: AnyHashable?
        let diagram: MermaidDiagram?

        @MainActor init(_ view: MermaidUIView) {
            source = view.source
            contentID = view.contentID
            diagram = view.givenDiagram
        }

        @MainActor func isNew(in view: MermaidUIView) -> Bool {
            let given = view.givenDiagram
            let sameGiven: Bool
            if let diagram, let given {
                sameGiven = MermaidUIView.continues(given, after: diagram)
            } else {
                sameGiven = diagram == nil && given == nil
            }
            return !sameGiven || MermaidUIView.isNewContent(source, contentID, view.source, view.contentID)
        }
    }

    /// What updates in the pass now under way saw (an attached view's `sinceUpdate`, then the view's own
    /// content), for the next view SwiftUI makes in the same pass: with `.id(source)`, the call's own
    /// update reaches the old view, with its old source, before the new view for the new source is
    /// made. Ends with the pass, on the next turn of the main queue, or when a new view takes it.
    private var seenThisPass = DeferredViewport()
    private var passEnds = false
    /// A report of what the state holds is due on the next turn, its view having gone.
    private var detachReportDue = false

    /// Observed by the representable, so that each call on the attached view brings its update.
    let asks = Asks()

    /// Counts the calls on the attached view. Not the state itself, whose `viewport` changes on every
    /// settle: the view need not be updated for those.
    @MainActor
    final class Asks: ObservableObject {
        @Published private(set) var count = 0

        func ask() { count &+= 1 }

        /// What a view with no state observes: it never changes.
        static let none = Asks()
    }

    /// The attached view while it is alive (the representable detaches it before it goes).
    private var attachedView: MermaidUIView? {
        if case .attached(let a) = phase { return a.view }
        return nil
    }

    /// What the next view gets while detached: what the last view held, then what the host asked
    /// since, as if the calls had reached that view (a restore asked since replaced what it held).
    /// Attached, nothing: the view holds it all.
    private var waiting: DeferredViewport {
        guard case .detached(let last, let asked) = phase else { return DeferredViewport() }
        var all = last?.held ?? DeferredViewport()
        all.take(asked)
        return all
    }

    /// What the state holds for the diagram to come, while none is on screen: what waits in the
    /// attached view, or what the next view gets.
    private var holds: DeferredViewport {
        if let view = attachedView { return view.viewportHandover }
        return waiting
    }

    /// The host asked something while no view shows the state: what it holds changed, and with it
    /// ``scale``, ``isTransformed`` and ``snapshot``.
    private func detachedChanged(_ change: (inout Detached?, inout DeferredViewport) -> Void) {
        guard case .detached(var last, var asked) = phase else { return }
        objectWillChange.send()
        change(&last, &asked)
        phase = .detached(last, asked: asked)
    }

    /// A state at the initial fit, or one that puts `snapshot` back once the diagram is on screen.
    /// A snapshot whose scale is not above 0 or whose centre is not finite is dropped.
    public init(restoring snapshot: MermaidViewportSnapshot? = nil) {
        if let snapshot, snapshot.isValid {
            var asked = DeferredViewport()
            asked.restore(snapshot)
            phase = .detached(nil, asked: asked)
        }
    }

    /// Back to the initial fit: the rest scale, centred on the diagram's first node, clamped.
    public func resetZoom(animated: Bool = false) {
        seenThisPass = DeferredViewport()
        switch phase {
        case .attached(var a):
            a.sinceUpdate = DeferredViewport()
            phase = .attached(a)
            a.view?.resetZoom(animated: animated)
        case .detached:
            detachedChanged { last, asked in
                last = nil
                asked = DeferredViewport()
            }
        }
    }

    /// Zooms to `scale` view points per diagram point, clamped to the pinch range, about the centre of
    /// the view. Before the diagram is on screen, applied (without animation) once it is, after a
    /// restore asked before it. Until the next gesture, a new size applies it again, so a zoom asked
    /// while SwiftUI is still sizing the view (a list row taking its diagram's height) ends where it
    /// would asked at the final size. Asked with no view attached, or in the same action as new
    /// content (a new `source`), it is for that content. Nothing happens unless the gestures zoom
    /// (`.mermaidZoom(_:)`, `.panAndZoom`), or for NaN.
    public func zoom(to scale: CGFloat, animated: Bool = false) {
        guard !scale.isNaN else { return }
        guard let view = attachedView else {
            detach()
            detachedChanged { _, asked in asked.zoom(to: scale) }
            return
        }
        asking(view) { $0.zoom(to: scale) }
        view.zoom(to: scale, animated: animated)
    }

    /// Puts a saved ``snapshot`` back, clamped: now if the diagram is on screen, else once it is. It
    /// replaces a zoom asked before it. Asked with no view attached, or in the same action as new
    /// content (a new `source`), it is for that content. A snapshot whose scale is not above 0 or whose
    /// centre is not finite does nothing.
    public func restore(_ snapshot: MermaidViewportSnapshot) {
        guard snapshot.isValid else { return }
        guard let view = attachedView else {
            detach()
            detachedChanged { last, asked in
                asked.restore(snapshot)
                last = nil
            }
            return
        }
        asking(view) { $0.restore(snapshot) }
        view.restoreViewport(snapshot)
    }

    /// A view that went without the representable detaching it leaves the state detached, holding
    /// nothing of it.
    private func detach() {
        if case .attached(let a) = phase, a.view == nil { phase = .detached(nil, asked: DeferredViewport()) }
    }

    /// A call on the attached view: kept for its update, which it asks for, while the view is in a
    /// window. Out of one, SwiftUI does not update the view until it is back, perhaps with other
    /// content much later, so the call is for the content it shows.
    private func asking(_ view: MermaidUIView, _ call: (inout DeferredViewport) -> Void) {
        guard view.window != nil, case .attached(var a) = phase else { return }
        call(&a.sinceUpdate)
        phase = .attached(a)
        asks.ask()
    }

    /// The representable's view, after its source is set, on each update. Hands over what was asked
    /// before there was one, and the zoom of the view before it; on the same view, gives what was
    /// asked since the last update to the new content this update brought, if it brought any.
    func attach(_ view: MermaidUIView) {
        if case .attached(var a) = phase, a.view === view {
            if !a.sinceUpdate.isEmpty, a.shown.isNew(in: view) {
                // Asked in the same action as the new source, which reset the view.
                view.replay(a.sinceUpdate)
            }
            seen(&a)
            a.shown = Content(view)
            phase = .attached(a)
            return
        }
        // Another view while one is attached: SwiftUI makes the next view (`.id(source)`, say) before
        // it dismantles the last. The last goes now, so it no longer reports here.
        if case .attached(let a) = phase {
            if let last = a.view { detach(last) } else { detach() }
        }
        guard case .detached(var last, let asked) = phase else { return }
        if let d = last, d.content.isNew(in: view) { last = nil }
        // Replayed in order, so the view keeps them by the same rule; then what the last view was
        // asked in the action whose update pass makes this one, which goes to this one alone.
        var all = last?.held ?? DeferredViewport()
        all.take(asked)
        all.take(seenThisPass)
        phase = .attached(Attached(view: view, shown: Content(view)))
        seenThisPass = DeferredViewport()
        view.onViewportSettle = { [weak self] viewport in
            // Delivered on a later turn of the run loop than the view update, so it may publish.
            self?.viewport = viewport
        }
        view.replay(all)
        // A view another state had already reported to: it says where it rests now, on a later turn,
        // by its reports, so that it knows what this state holds and tells it when that changes.
        view.reportViewportToNewListener()
    }

    /// The view is going away: keep its zoom, or what still waits in it, for the next one of its
    /// content; and what it was asked since its last update for a view made in the same pass. From the
    /// next turn, unless another view shows the state by then, ``viewport`` is nil: no diagram shows
    /// through it (inside SwiftUI's update the state may not publish).
    func detach(_ view: MermaidUIView) {
        guard case .attached(var a) = phase, a.view === view else { return }
        view.onViewportSettle = nil
        seen(&a)
        let held = view.viewportHandover
        phase = .detached(held.isEmpty ? nil : Detached(held: held, content: Content(view)), asked: DeferredViewport())
        guard !detachReportDue else { return }
        detachReportDue = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.detachReportDue = false
            guard case .detached = self.phase else { return }
            if self.viewport != nil {
                self.viewport = nil
            } else {
                self.objectWillChange.send()
            }
        }
    }

    /// An update pass saw what was asked of `a` since the last: kept for a view made in the same pass.
    private func seen(_ a: inout Attached) {
        guard !a.sinceUpdate.isEmpty else { return }
        seenThisPass.take(a.sinceUpdate)
        a.sinceUpdate = DeferredViewport()
        guard !passEnds else { return }
        passEnds = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.seenThisPass = DeferredViewport()
            self.passEnds = false
        }
    }
}

extension DeferredViewport {
    /// The calls in `later`, made after these, by the rule the views keep.
    fileprivate mutating func take(_ later: DeferredViewport) {
        if let snapshot = later.restore { restore(snapshot) }
        if let scale = later.zoom { zoom(to: scale) }
    }
}

extension MermaidUIView {
    /// The calls in `calls` again, in order, so the view keeps them by its own rule.
    fileprivate func replay(_ calls: DeferredViewport) {
        if let snapshot = calls.restore { restoreViewport(snapshot) }
        if let scale = calls.zoom { zoom(to: scale, animated: false) }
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
