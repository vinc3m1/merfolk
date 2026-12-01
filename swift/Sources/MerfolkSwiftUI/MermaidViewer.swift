// The full-screen viewer for SwiftUI: stable tier. Mirrors merfolk-compose's MermaidViewer.kt (view
// API design, section 3.5); the bar is MerfolkUIKit's ViewerChrome, as MermaidViewerController's.
#if canImport(UIKit)
import MerfolkCore
import MerfolkUIKit
import SwiftUI
import UIKit

/// A diagram full screen: a bar at the top with a close button on the leading side and, on the
/// trailing side, copy source (when a `source` is given and `showsCopySource`) and the host's
/// `share` slot, and the diagram under it, filling the rest with the ``MermaidZoom/viewer`` zoom
/// inside a 16-point margin. It is a view, not a screen: present it with `.fullScreenCover` (a
/// sheet's swipe down would fight the diagram's vertical pan). Close calls `onClose`, or, with none,
/// the environment's `dismiss`.
///
/// It shows `diagram` (a row's, from the press event) as it was laid out, with no render. Its style
/// comes from `.mermaidStyle`, as ``MermaidView``'s: apply the row's to the cover. Pass a
/// ``MermaidViewportState`` restoring the row's zoom and read its ``MermaidViewportState/snapshot``
/// when the cover is dismissed, however it was dismissed, to hand the zoom back:
///
/// ```swift
/// @StateObject private var row = MermaidViewportState()
/// @State private var opened: Opened?   // struct Opened: Identifiable { let id = UUID(); let diagram: MermaidDiagram }
/// @State private var viewer = MermaidViewportState()
///
/// MermaidView(message.text, viewport: row)
///     .onMermaidBackgroundTap { event in
///         viewer = MermaidViewportState(restoring: row.snapshot)
///         opened = Opened(diagram: event.diagram)
///     }
///     .fullScreenCover(item: $opened, onDismiss: {
///         if let snapshot = viewer.snapshot { row.restore(snapshot) } else { row.resetZoom() }
///     }) { opened in
///         MermaidViewer(opened.diagram, source: message.text, viewport: viewer) { _ in
///             ShareLink(item: message.text)
///         }
///     }
/// ```
///
/// With `asAuthored` and a `source`, the source is rendered again laid out as authored
/// (``MermaidAdaptation/asAuthored``, through `MermaidDiagram.render` and its caches) and shown once
/// ready; until then, and if it fails, `diagram` stays. A new text size (Dynamic Type), or a new font,
/// font size, source styles or minimum font size in the style, lays it out again, with the last layout
/// as authored on screen until the new one is ready (if that fails, `diagram` shows). Its layout
/// differs from the row's, so the viewer then keeps a zoom of its own, starting at its initial fit, and
/// `viewport` hands back nothing, after a failure too.
///
/// The bar is inside the safe area and takes the diagram's colours for the style's scheme: the bar
/// and the space around the diagram are its `background`, the symbols (SF Symbols, and the share
/// slot's, shown icon only) its `lineColor`. The buttons are 44 points, labelled with
/// ``MermaidConfiguration/strings`` (`close`, `copySource`). A tap on the diagram's empty space does
/// nothing here, even under an `.onMermaidBackgroundTap` that opened the viewer; `.onMermaidTap`,
/// `.onMermaidLongPress` and `.onMermaidViewportChange` reach its diagram as they reach a
/// ``MermaidView``.
public struct MermaidViewer<Share: View>: View {
    private let diagram: MermaidDiagram
    private let source: String?
    private let asAuthored: Bool
    private let zoom: MermaidZoom
    private let viewportState: MermaidViewportState?
    private let showsCopySource: Bool
    private let onClose: (@MainActor () -> Void)?
    private let share: (MermaidDiagram) -> Share
    private let hasShare: Bool

    @Environment(\.mermaidStyle) private var style
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.dismiss) private var dismiss
    /// The zoom with no `viewport` given, and with a layout as authored.
    @StateObject private var own = MermaidViewportState()
    /// The layout as authored (off, rendering with the last one kept, ready or failed) and the render
    /// it waits for.
    @State private var authored = AuthoredState()
    /// Renders the source as authored; tests hold or fail it.
    @Environment(\.viewerAuthoredRenderer) private var renderer

    /// A viewer with the host's share control: `share` is given the diagram on screen (a `ShareLink`,
    /// say; it is shown icon only, in the bar's colour).
    public init(
        _ diagram: MermaidDiagram,
        source: String? = nil,
        asAuthored: Bool = false,
        zoom: MermaidZoom = .viewer,
        viewport: MermaidViewportState? = nil,
        showsCopySource: Bool = true,
        onClose: (@MainActor () -> Void)? = nil,
        @ViewBuilder share: @escaping (MermaidDiagram) -> Share
    ) {
        self.diagram = diagram
        self.source = source
        self.asAuthored = asAuthored
        self.zoom = zoom
        self.viewportState = viewport
        self.showsCopySource = showsCopySource
        self.onClose = onClose
        self.share = share
        self.hasShare = true
    }

    /// True while the viewer lays the source out as authored: no snapshot goes in or comes out.
    private var authoredMode: Bool { asAuthored && source != nil }

    public var body: some View {
        let shown = authoredMode ? authored.shown(diagram, source: source) : diagram
        let resolved = resolvedStyle
        let dark = resolved.colorScheme == .dark
        let barColor = Color(uiColor: ViewerChrome.barColor(resolved, shown, dark: dark))
        let iconColor = Color(uiColor: ViewerChrome.iconColor(resolved, shown, dark: dark))
        VStack(spacing: 0) {
            bar(shown, iconColor)
            MermaidView(diagram: shown, viewport: authoredMode ? own : (viewportState ?? own))
                .mermaidZoom(zoom)
                // Not a row: no height cap, and a tap on empty space does not open another viewer.
                .mermaidMaxHeight(nil)
                .environment(\.mermaidBackgroundTapAction, nil)
                // A margin around the diagram: the contain fit is computed inside it.
                .padding(ViewerChrome.diagramInset)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(barColor.ignoresSafeArea())
        .task(id: authoredRequest) {
            await layOutAsAuthored(authoredRequest)
        }
        .onAppear {
            // The row's zoom means nothing in a layout as authored: the host's state takes none and hands none back.
            if authoredMode { viewportState?.resetZoom() }
        }
    }

    private func bar(_ shown: MermaidDiagram, _ icon: Color) -> some View {
        let strings = MermaidConfiguration.strings
        return HStack(spacing: 0) {
            Button(action: close) { symbol(ViewerChrome.closeSymbol) }
                .accessibilityLabel(strings.close)
            Spacer(minLength: 0)
            if showsCopySource, let source {
                Button {
                    ViewerPasteboard.current.string = source
                } label: {
                    symbol(ViewerChrome.copySymbol)
                }
                .accessibilityLabel(strings.copySource)
            }
            if hasShare {
                share(shown)
                    .labelStyle(.iconOnly)
                    .font(.system(size: ViewerChrome.symbolPointSize, weight: .semibold))
                    .frame(minWidth: ViewerChrome.buttonSize, minHeight: ViewerChrome.buttonSize)
            }
        }
        .padding(.horizontal, ViewerChrome.barPadding)
        .frame(height: ViewerChrome.barHeight)
        .tint(icon)
    }

    private func symbol(_ name: String) -> some View {
        Image(systemName: name)
            .font(.system(size: ViewerChrome.symbolPointSize, weight: .semibold))
            .frame(width: ViewerChrome.buttonSize, height: ViewerChrome.buttonSize)
            .contentShape(Rectangle())
    }

    private func close() {
        if let onClose { onClose() } else { dismiss() }
    }

    /// What to lay out as authored now: the diagram, its source, and the style and text size; nil
    /// without a layout as authored.
    private var authoredRequest: AuthoredRequest? {
        guard authoredMode, let source else { return nil }
        return AuthoredRequest(given: diagram, source: source, style: resolvedStyle, contentSizeCategory: UIContentSizeCategory(dynamicTypeSize))
    }

    /// Lays the source out as authored for `request`, unless that is done. The diagram on screen stays
    /// until the render ends: the last layout as authored of the same diagram and source, or the given
    /// one.
    private func layOutAsAuthored(_ request: AuthoredRequest?) async {
        guard let request else {
            authored.turnOff()
            return
        }
        // SwiftUI cancels a task before it starts the next (a new request, or the viewer back on
        // screen): the render that task waits for is over now, as UIKit's close stops it, so this one
        // starts even for the same request, and that render's end, when it comes, changes nothing.
        authored.stopped()
        guard let number = authored.begin(request) else { return }
        let result = await renderer(request.source, request.style, request.contentSizeCategory)
        // Nothing when a newer render was asked for meanwhile.
        _ = authored.end(number, result)
        if case .failure(let f) = result, f.isCancelled { return }
        ViewerHooks.authoredRenders += 1
    }

    /// `.automatic` follows SwiftUI's colour scheme, as ``MermaidView``'s.
    private var resolvedStyle: MermaidStyle {
        var s = style
        if s.colorScheme == .automatic { s.colorScheme = colorScheme == .dark ? .dark : .light }
        return s
    }
}

extension MermaidViewer where Share == EmptyView {
    /// A viewer with no share button.
    public init(
        _ diagram: MermaidDiagram,
        source: String? = nil,
        asAuthored: Bool = false,
        zoom: MermaidZoom = .viewer,
        viewport: MermaidViewportState? = nil,
        showsCopySource: Bool = true,
        onClose: (@MainActor () -> Void)? = nil
    ) {
        self.diagram = diagram
        self.source = source
        self.asAuthored = asAuthored
        self.zoom = zoom
        self.viewportState = viewport
        self.showsCopySource = showsCopySource
        self.onClose = onClose
        self.share = { _ in EmptyView() }
        self.hasShare = false
    }
}

private struct ViewerAuthoredRendererKey: EnvironmentKey {
    static let defaultValue: AuthoredRenderer = AuthoredRender.standard
}

extension EnvironmentValues {
    /// What renders a viewer's source as authored: `MermaidDiagram.render`; tests give their own.
    var viewerAuthoredRenderer: AuthoredRenderer {
        get { self[ViewerAuthoredRendererKey.self] }
        set { self[ViewerAuthoredRendererKey.self] = newValue }
    }
}

/// Where the viewer's copy source puts the source: the general pasteboard; tests set their own.
@MainActor
enum ViewerPasteboard {
    static var current: UIPasteboard = .general
}

/// Renders as authored finished (laid out or failed), for tests.
@MainActor
enum ViewerHooks {
    static var authoredRenders = 0
}
#endif
