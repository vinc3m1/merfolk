import Combine
import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI
import UIKit

/// The long list screen in SwiftUI: 30 `MermaidView`s in a `List`. Vertical drags scroll the list;
/// wide diagrams pan sideways inside their rows; pinch and double-tap zoom a row in place. A tap on a
/// diagram's empty space opens it full screen (`MermaidViewer` in a full-screen cover), from the
/// row's zoom, and the row gets the viewer's zoom back when it closes.
struct SwiftUIList: View {
    @ObservedObject var model: DemoModel

    var body: some View {
        List(Samples.list) { sample in
            let key = "swiftui:\(sample.id)"
            VStack(alignment: .leading, spacing: 4) {
                Text(sample.title)
                    .font(.headline)
                    .accessibilityIdentifier("title:\(key)")
                MermaidView(sample.source, viewport: model.rowViewport(key))
                    .onMermaidTap { model.tapped(.swiftui, $0) }
                    .onMermaidBackgroundTap { model.openViewer(key, sample, $0.diagram) }
                    .onMermaidViewportChange { model.viewportChanged(key, $0) }
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("diagram:\(key)")
            }
            .padding(.vertical, 4)
        }
        .listStyle(.plain)
        .mermaidOptions(MermaidOptions(adaptation: model.adaptation))
        .accessibilityIdentifier("list")
        .fullScreenCover(item: $model.viewer, onDismiss: { model.swiftUIViewerDismissed() }) { opened in
            MermaidViewer(opened.diagram, source: opened.sample.source, viewport: opened.viewport) { _ in
                ShareLink(item: opened.sample.source)
            }
            .onMermaidViewportChange { model.viewportChanged("viewer", $0) }
        }
    }
}

/// The long list screen in UIKit, hosted in the SwiftUI screen.
struct UIKitList: UIViewControllerRepresentable {
    let model: DemoModel

    func makeUIViewController(context: Context) -> DiagramListViewController {
        DiagramListViewController(model: model)
    }

    func updateUIViewController(_ controller: DiagramListViewController, context: Context) {}
}

/// 30 `MermaidUIView`s in a `UICollectionView` list. Each cell sizes itself from the view's
/// `sizeThatFits` at the cell's width, and again when its diagram is ready.
final class DiagramListViewController: UIViewController, UICollectionViewDataSource {
    private let model: DemoModel
    private var collectionView: UICollectionView?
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
        var config = UICollectionLayoutListConfiguration(appearance: .plain)
        config.showsSeparators = true
        let layout = UICollectionViewCompositionalLayout.list(using: config)
        let list = UICollectionView(frame: view.bounds, collectionViewLayout: layout)
        list.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        list.backgroundColor = .systemBackground
        list.dataSource = self
        list.allowsSelection = false
        list.accessibilityIdentifier = "list"
        if #available(iOS 16.0, *) { list.selfSizingInvalidation = .enabled }
        list.register(DiagramCell.self, forCellWithReuseIdentifier: DiagramCell.reuseIdentifier)
        view.addSubview(list)
        collectionView = list
        // A new adaptation lays every row out again.
        subscription = model.$adaptation.dropFirst().sink { [weak self] _ in
            DispatchQueue.main.async { self?.collectionView?.reloadData() }
        }
    }

    func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int {
        Samples.list.count
    }

    func collectionView(_ collectionView: UICollectionView, cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
        let cell = collectionView.dequeueReusableCell(withReuseIdentifier: DiagramCell.reuseIdentifier, for: indexPath)
        guard let diagramCell = cell as? DiagramCell, indexPath.item < Samples.list.count else { return cell }
        let sample = Samples.list[indexPath.item]
        let key = "uikit:\(sample.id)"
        diagramCell.show(sample, key: key, model: model)
        diagramCell.onOpen = { [weak self] row, event in self?.openViewer(row, sample, event.diagram) }
        return diagramCell
    }

    /// Opens `row`'s diagram full screen, from its zoom; the row gets the viewer's zoom back when it is
    /// dismissed, if it still shows `sample` (a reused cell shows another by then).
    private func openViewer(_ row: MermaidUIView, _ sample: Sample, _ diagram: MermaidDiagram) {
        let viewer = MermaidViewerController(diagram: diagram, source: sample.source, style: row.style)
        if let snapshot = row.viewportSnapshot { viewer.restoreViewport(snapshot) }
        viewer.mermaidView.onViewportChange = { [weak model] in model?.viewportChanged("viewer", $0) }
        viewer.onShare = { [weak viewer] _ in
            viewer?.present(UIActivityViewController(activityItems: [sample.source], applicationActivities: nil), animated: true)
        }
        viewer.onClose = { [weak row, weak model] snapshot in
            model?.viewerClosed(snapshot)
            guard let row, row.contentID == AnyHashable(sample.id) else { return }
            if let snapshot { row.restoreViewport(snapshot) } else { row.resetZoom(animated: false) }
        }
        present(viewer, animated: true)
    }
}

/// A title and a `MermaidUIView`, laid out by hand so the height is exactly the diagram's.
final class DiagramCell: UICollectionViewCell {
    static let reuseIdentifier = "diagram"
    private static let inset = UIEdgeInsets(top: 10, left: 16, bottom: 12, right: 16)
    private static let gap: CGFloat = 4

    private let title = UILabel()
    private let diagram = MermaidUIView()
    /// A tap on the diagram's empty space: the list opens it full screen.
    var onOpen: ((MermaidUIView, MermaidPressEvent) -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        title.font = .preferredFont(forTextStyle: .headline)
        title.adjustsFontForContentSizeCategory = true
        title.numberOfLines = 0
        contentView.addSubview(title)
        contentView.addSubview(diagram)
        diagram.onStateChange = { [weak self] _ in
            // A ready diagram has its real height: size the cell again.
            self?.invalidateIntrinsicContentSize()
        }
    }

    required init?(coder: NSCoder) {
        nil
    }

    func show(_ sample: Sample, key: String, model: DemoModel) {
        title.text = sample.title
        title.accessibilityIdentifier = "title:\(key)"
        diagram.accessibilityIdentifier = "diagram:\(key)"
        diagram.onTap = { [weak model] event in model?.tapped(.uikit, event) }
        diagram.onBackgroundTap = { [weak self] event in
            guard let self else { return }
            self.onOpen?(self.diagram, event)
        }
        diagram.onViewportChange = { [weak model] viewport in
            model?.viewportChanged(key, viewport)
        }
        diagram.options.adaptation = model.adaptation
        // The sample's id is the content: a reused cell never shows the previous row's diagram.
        diagram.setSource(sample.source, contentID: sample.id)
        setNeedsLayout()
    }

    override func prepareForReuse() {
        super.prepareForReuse()
        // A reused cell shows nothing until its new diagram is ready (or cached).
        diagram.clear()
    }

    private func heights(width: CGFloat) -> (title: CGFloat, diagram: CGFloat) {
        let inner = max(0, width - Self.inset.left - Self.inset.right)
        let t = title.sizeThatFits(CGSize(width: inner, height: .greatestFiniteMagnitude)).height
        let d = diagram.sizeThatFits(CGSize(width: inner, height: .infinity)).height
        return (t.rounded(.up), d.rounded(.up))
    }

    override func systemLayoutSizeFitting(
        _ targetSize: CGSize, withHorizontalFittingPriority horizontal: UILayoutPriority, verticalFittingPriority vertical: UILayoutPriority
    ) -> CGSize {
        let h = heights(width: targetSize.width)
        return CGSize(width: targetSize.width, height: Self.inset.top + h.title + Self.gap + h.diagram + Self.inset.bottom)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let width = contentView.bounds.width
        let inner = max(0, width - Self.inset.left - Self.inset.right)
        let h = heights(width: width)
        title.frame = CGRect(x: Self.inset.left, y: Self.inset.top, width: inner, height: h.title)
        diagram.frame = CGRect(x: Self.inset.left, y: title.frame.maxY + Self.gap, width: inner, height: h.diagram)
    }
}
