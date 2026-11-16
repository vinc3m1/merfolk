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
    private var subscription: AnyCancellable?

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

            let diagram = MermaidUIView()
            diagram.accessibilityIdentifier = "diagram:\(key)"
            diagram.onTap = { [weak self] event in self?.model.tapped(.uikit, event) }
            // setSource reports its first state at once, here inside SwiftUI's view update (this
            // controller is made by a representable); publish it on the next turn instead.
            diagram.onStateChange = { [weak self] state in
                Task { @MainActor in self?.model.stateChanged(key, state) }
            }
            model.renderStarted(key)
            diagram.setSource(sample.source)
            stack.addArrangedSubview(diagram)
            stack.setCustomSpacing(16, after: diagram)
        }

        subscription = model.$statuses.sink { [weak self] statuses in
            guard let self else { return }
            for (key, label) in self.captions {
                label.text = "MermaidUIView · \(statuses[key] ?? "placeholder")"
            }
        }
    }
}
