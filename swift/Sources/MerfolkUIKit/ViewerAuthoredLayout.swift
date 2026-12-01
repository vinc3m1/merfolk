// The full-screen viewers' layout as authored, as one value: shared by MermaidViewerController and
// SwiftUI's MermaidViewer (view API design, section 3.5). Mirrors the private AuthoredLayout of
// merfolk-android's MermaidViewerView.kt and merfolk-compose's MermaidViewer.kt.
#if canImport(UIKit)
import UIKit
import MerfolkCore

/// Where a viewer's layout as authored stands, and so what it shows and what share is given.
package enum AuthoredLayout {
    /// Not asked for (no `asAuthored`, or no source): the given diagram, with the row's zoom in and out.
    case off
    /// A render is wanted or in flight. `previous` is the last layout as authored of the same diagram
    /// and source, kept on screen while a new text size or font is laid out; with none, the given
    /// diagram shows.
    case rendering(previous: MermaidDiagram?)
    /// Laid out as authored.
    case ready(MermaidDiagram)
    /// The render failed: the given diagram shows, at the viewer's own fit, as it would while rendering.
    case failed

    /// The diagram on screen, given the one the viewer was given.
    package func shown(_ given: MermaidDiagram) -> MermaidDiagram {
        switch self {
        case .off, .failed, .rendering(previous: nil): given
        case .rendering(previous: let d?), .ready(let d): d
        }
    }

    /// For tests: true while a render is wanted or in flight.
    package var isRendering: Bool {
        if case .rendering = self { return true }
        return false
    }

    /// For tests: true after a failed render.
    package var isFailed: Bool {
        if case .failed = self { return true }
        return false
    }
}

/// What a render as authored is for: the given diagram and its source, and what changes the layout
/// (the style's font, font size, source styles and minimum font size, and the text size). Two requests
/// that differ only in colours are equal.
package struct AuthoredRequest: Equatable {
    package let given: MermaidDiagram
    package let source: String
    package let style: MermaidStyle
    package let contentSizeCategory: UIContentSizeCategory

    package init(given: MermaidDiagram, source: String, style: MermaidStyle, contentSizeCategory: UIContentSizeCategory) {
        self.given = given
        self.source = source
        self.style = style
        self.contentSizeCategory = contentSizeCategory
    }

    /// The same diagram and source, perhaps laid out with other text.
    package func sameContent(_ other: AuthoredRequest) -> Bool {
        given === other.given && source == other.source
    }

    package static func == (a: AuthoredRequest, b: AuthoredRequest) -> Bool {
        a.sameContent(b) && a.contentSizeCategory == b.contentSizeCategory && !a.style.changesLayout(from: b.style)
    }
}

/// A viewer's layout as authored and the render it is waiting for. Each render goes `begin`, which
/// numbers it, then `end` with that number; a render that is no longer the one in flight (a newer one
/// began, or it was `stopped`) changes nothing when it ends.
package struct AuthoredState {
    /// What the viewer shows.
    package private(set) var layout = AuthoredLayout.off
    /// The latest request, which `layout` is or is being laid out for.
    package private(set) var request: AuthoredRequest?
    /// The number of the render in flight, or nil with none.
    private var inFlight: Int?
    /// The renders begun, so that each has a number of its own, also after `turnOff`.
    private var begun = 0

    package init() {}

    /// A render for `request` is wanted: its number when it should start (a new request, or the last
    /// for it was stopped), and nil when one for it runs or is done. For the same diagram and source
    /// the layout on screen stays until the new one is ready; another diagram or source starts afresh.
    package mutating func begin(_ request: AuthoredRequest) -> Int? {
        if let last = self.request, last == request, inFlight != nil || !layout.isRendering { return nil }
        if let last = self.request, last.sameContent(request) {
            switch layout {
            case .ready(let d): layout = .rendering(previous: d)
            case .rendering: break
            case .off, .failed: layout = .rendering(previous: nil)
            }
        } else {
            layout = .rendering(previous: nil)
        }
        self.request = request
        begun += 1
        inFlight = begun
        return begun
    }

    /// Render `render` ended with `diagram`, or failed with nil. False, and nothing changes, when it is
    /// not the render in flight.
    package mutating func finish(_ render: Int, _ diagram: MermaidDiagram?) -> Bool {
        guard inFlight == render else { return false }
        inFlight = nil
        layout = diagram.map(AuthoredLayout.ready) ?? .failed
        return true
    }

    /// Render `render` ended with `result`: ready, failed, or cancelled (which changes nothing on
    /// screen, and lets the next `begin` start again). True when the layout changed.
    package mutating func end(_ render: Int, _ result: Result<MermaidDiagram, MermaidFailure>) -> Bool {
        switch result {
        case .success(let d): return finish(render, d)
        case .failure(let f) where f.isCancelled:
            if inFlight == render { inFlight = nil }
            return false
        case .failure: return finish(render, nil)
        }
    }

    /// The render in flight was cancelled (the viewer closed or went away, or its task was): what is
    /// on screen stays, the next `begin` starts again, and the render's own end, whenever it comes,
    /// changes nothing.
    package mutating func stopped() {
        inFlight = nil
    }

    /// No layout as authored: the given diagram.
    package mutating func turnOff() {
        layout = .off
        request = nil
        inFlight = nil
    }

    /// The diagram on screen for `given` and `source`: the layout's when it is theirs, else `given`.
    package func shown(_ given: MermaidDiagram, source: String?) -> MermaidDiagram {
        guard let request, request.given === given, request.source == source else { return given }
        return layout.shown(given)
    }
}

/// Renders a source laid out as authored. The viewers use ``AuthoredRender/standard``; tests give
/// their own, to hold or fail a render. A result rather than typed throws: a typed-throws function
/// type needs iOS 18's runtime once it is stored in SwiftUI's environment.
package typealias AuthoredRenderer = @MainActor @Sendable (_ source: String, _ style: MermaidStyle, _ contentSizeCategory: UIContentSizeCategory) async -> Result<MermaidDiagram, MermaidFailure>

package enum AuthoredRender {
    /// `MermaidDiagram.render` with ``MermaidAdaptation/asAuthored``, through its caches.
    package static let standard: AuthoredRenderer = { source, style, category in
        do throws(MermaidFailure) {
            return .success(try await MermaidDiagram.render(source, style: style, options: MermaidOptions(adaptation: .asAuthored), contentSizeCategory: category))
        } catch {
            return .failure(error)
        }
    }

    /// The text size a viewer lays out with: the trait collection's, or the current one's when it has
    /// none, and the default without either (as ``MermaidUIView``'s measurer).
    @MainActor
    package static func contentSizeCategory(_ traits: UITraitCollection) -> UIContentSizeCategory {
        var category = traits.preferredContentSizeCategory
        if category == .unspecified { category = UITraitCollection.current.preferredContentSizeCategory }
        return category == .unspecified ? .large : category
    }
}
#endif
