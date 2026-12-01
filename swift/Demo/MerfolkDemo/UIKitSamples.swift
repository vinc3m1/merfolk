import Combine
import MerfolkUIKit
import SwiftUI
import UIKit

/// The UIKit variant, hosted in the SwiftUI screen.
struct UIKitSamples: UIViewControllerRepresentable {
    let model: DemoModel

    func makeUIViewController(context: Context) -> SamplesViewController {
        SamplesViewController(model: model)
    }

    func updateUIViewController(_ controller: SamplesViewController, context: Context) {}
}

/// A plain UIKit screen: a scroll view with a stack of `MermaidUIView`s sized by Auto Layout from
/// their intrinsic content size. Their style is `.automatic`, so the dark toggle reaches them as a
/// trait change.
final class SamplesViewController: UIViewController {
    private let model: DemoModel
    private var captions: [String: UILabel] = [:]
    private var zoomCaptions: [String: UILabel] = [:]
    private var subscriptions: [AnyCancellable] = []

    init(model: DemoModel) {
        self.model = model
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) {
        nil
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground

        let scroll = UIScrollView()
        scroll.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(scroll)

        let stack = UIStackView()
        stack.axis = .vertical
        stack.alignment = .fill
        stack.spacing = 8
        stack.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(stack)

        NSLayoutConstraint.activate([
            scroll.topAnchor.constraint(equalTo: view.topAnchor),
            scroll.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            scroll.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            scroll.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            stack.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
            stack.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -16),
            stack.leadingAnchor.constraint(equalTo: scroll.frameLayoutGuide.leadingAnchor, constant: 16),
            stack.trailingAnchor.constraint(equalTo: scroll.frameLayoutGuide.trailingAnchor, constant: -16),
        ])

        addStreamCard(to: stack)

        for sample in Samples.shown {
            let key = "uikit:\(sample.id)"

            let title = UILabel()
            title.text = sample.title
            title.font = .preferredFont(forTextStyle: .headline)
            title.adjustsFontForContentSizeCategory = true
            stack.setCustomSpacing(4, after: title)
            stack.addArrangedSubview(title)

            let caption = UILabel()
            caption.font = .preferredFont(forTextStyle: .caption1)
            caption.textColor = .secondaryLabel
            caption.accessibilityIdentifier = "status:\(key)"
            captions[key] = caption
            stack.addArrangedSubview(caption)

            let zoomCaption = Self.zoomLabel(key)
            zoomCaptions[key] = zoomCaption
            stack.addArrangedSubview(zoomCaption)

            let diagram = MermaidUIView()
            diagram.accessibilityIdentifier = "diagram:\(key)"
            diagram.onTap = { [weak self] event in self?.model.tapped(.uikit, event) }
            // setSource reports its first state at once, here inside SwiftUI's view update (this
            // controller is made by a representable); publish it on the next turn instead.
            diagram.onStateChange = { [weak self] state in
                Task { @MainActor in self?.model.stateChanged(key, state) }
            }
            diagram.onViewportChange = { [weak self] viewport in
                self?.model.viewportChanged(key, viewport)
            }
            model.renderStarted(key)
            diagram.options.adaptation = model.adaptation
            diagram.options.now = Samples.ganttNow
            subscriptions.append(model.$adaptation.dropFirst().sink { diagram.options.adaptation = $0 })
            diagram.setSource(sample.source)
            if sample.id == "wide" && DemoSettings.swapOnDrag { swapOnDrag(diagram) }
            if sample.id == "wide" && DemoSettings.swapOnTap { swapOnTap(diagram) }
            stack.addArrangedSubview(diagram)
            stack.setCustomSpacing(16, after: diagram)
        }

        subscriptions.append(model.$viewports.sink { [weak self] viewports in
            guard let self else { return }
            for (key, label) in self.zoomCaptions { label.text = viewports[key] ?? "" }
        })

        subscriptions.append(model.$statuses.sink { [weak self] statuses in
            guard let self else { return }
            for (key, label) in self.captions {
                label.text = "MermaidUIView · \(statuses[key] ?? "placeholder")"
            }
        })
    }

    /// Watches drags on `diagram` beside its own pan, without taking any: 0.3 s into the first, with
    /// the finger still down, the diagram gets other content (`-swapOnDrag`, for the UI tests).
    private func swapOnDrag(_ diagram: MermaidUIView) {
        let watcher = GestureWatcher(UIPanGestureRecognizer(), on: .began) { [weak diagram] in
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { diagram?.setSource(Samples.wideNext.source) }
        }
        dragWatcher = watcher
        diagram.addGestureRecognizer(watcher.recognizer)
    }

    private var dragWatcher: GestureWatcher?

    /// Watches taps on `diagram` beside its own, without taking any: as the first one's finger lifts,
    /// while the view's own tap still waits for a possible second one, the diagram gets new content,
    /// its own diagram under another content id, which draws the same (`-swapOnTap`, for the UI tests).
    private func swapOnTap(_ diagram: MermaidUIView) {
        let watcher = GestureWatcher(UITapGestureRecognizer(), on: .ended) { [weak diagram] in
            guard let diagram, let d = diagram.diagram else { return }
            diagram.setDiagram(d, contentID: "swapped")
        }
        tapWatcher = watcher
        diagram.addGestureRecognizer(watcher.recognizer)
    }

    private var tapWatcher: GestureWatcher?

    /// Where a diagram settled after the last pan or zoom, for the UI tests.
    static func zoomLabel(_ key: String) -> UILabel {
        let label = UILabel()
        label.font = .monospacedDigitSystemFont(ofSize: 11, weight: .regular)
        label.textColor = .secondaryLabel
        label.accessibilityIdentifier = "zoom:\(key)"
        return label
    }

    /// The streaming sample, hidden until the Stream button is first pressed, fed the model's text
    /// as it is typed out.
    private func addStreamCard(to stack: UIStackView) {
        let sample = Samples.streamed
        let key = "uikit:\(sample.id)"
        let card = UIStackView()
        card.axis = .vertical
        card.alignment = .fill
        card.spacing = 4
        card.isHidden = true

        let title = UILabel()
        title.text = sample.title
        title.font = .preferredFont(forTextStyle: .headline)
        title.adjustsFontForContentSizeCategory = true
        card.addArrangedSubview(title)

        let caption = UILabel()
        caption.font = .preferredFont(forTextStyle: .caption1)
        caption.textColor = .secondaryLabel
        caption.accessibilityIdentifier = "status:\(key)"
        captions[key] = caption
        card.addArrangedSubview(caption)

        let check = UILabel()
        check.font = .monospacedDigitSystemFont(ofSize: 11, weight: .regular)
        check.textColor = .secondaryLabel
        check.numberOfLines = 0
        check.accessibilityIdentifier = "stream-check:uikit"
        card.addArrangedSubview(check)

        let diagram = MermaidUIView()
        diagram.accessibilityIdentifier = "diagram:\(key)"
        diagram.onTap = { [weak self] event in self?.model.tapped(.uikit, event) }
        diagram.onStateChange = { [weak self] state in
            Task { @MainActor in
                self?.model.stateChanged(key, state)
                self?.model.streamStateChanged(.uikit, state)
            }
        }
        diagram.options.adaptation = model.adaptation
        subscriptions.append(model.$adaptation.dropFirst().sink { diagram.options.adaptation = $0 })
        card.addArrangedSubview(diagram)
        stack.addArrangedSubview(card)
        stack.setCustomSpacing(16, after: card)

        subscriptions.append(model.$streamRuns.sink { runs in card.isHidden = runs == 0 })
        // Both publishers fire before the model's properties change, with the new values.
        subscriptions.append(model.$streamText.combineLatest(model.$streamComplete).sink { text, complete in
            diagram.setSource(text, isComplete: complete)
        })
        subscriptions.append(model.$streamChecks.sink { checks in check.text = checks["uikit"] ?? "" })
    }
}

/// A recognizer that only watches: it recognizes beside every other and cancels no touches, and
/// calls `fired` once, the first time it reaches `state` (a drag's `.began`, a tap's `.ended`).
private final class GestureWatcher: NSObject, UIGestureRecognizerDelegate {
    let recognizer: UIGestureRecognizer
    private let state: UIGestureRecognizer.State
    private var fired: (() -> Void)?

    init(_ recognizer: UIGestureRecognizer, on state: UIGestureRecognizer.State, fired: @escaping () -> Void) {
        self.recognizer = recognizer
        self.state = state
        self.fired = fired
        super.init()
        recognizer.cancelsTouchesInView = false
        recognizer.delaysTouchesEnded = false
        recognizer.delegate = self
        recognizer.addTarget(self, action: #selector(changed(_:)))
    }

    @objc private func changed(_ recognizer: UIGestureRecognizer) {
        guard recognizer.state == state, let fired else { return }
        self.fired = nil
        fired()
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }
}
