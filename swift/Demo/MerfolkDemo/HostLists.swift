import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI
import UIKit

/// `-screen hosts -host configuration|table|controller`: 30 diagrams in a list host apps build besides
/// SwiftUI's `List` and `LazyVStack`, for `MerfolkDemoHostUITests`:
/// - `configuration`: SwiftUI `MermaidView` in `UIHostingConfiguration` cells of a collection view list.
/// - `table`: `MermaidUIView` in a self-sizing `UITableView` cell, as docs/ios.md writes it.
/// - `controller`: SwiftUI `MermaidView` in a `UIHostingController` filling a `UITableViewCell`.
///
/// Rows are small, wide (wider than the phone at the readable fit, so they pan sideways) and tall in
/// turn, every seventh one failing, all laid out as authored. "Stream row 0" grows row 0 a box at a
/// time, then completes it. `host-rows` says what the list shows, as the app checks it five times a
/// second (`HostRowCheck`); `wide-viewport` where row 7 (wide) settled after its last pan or zoom.
/// With `-watchDrags YES`, `host-rows` also reports the last completed one-finger drag and how many
/// intermediate pan updates UIKit delivered.
///
/// `-presses menu|handlers` (the press tests): `menu` gives every row a context menu of the host's own
/// (a `UIContextMenuInteraction` on the table's cells, `.contextMenu` in the SwiftUI hosts), with no
/// `onLongPress` on the diagram; `handlers` sets the diagrams' `onBackgroundTap` and `onLongPress`.
/// `press-log` says what was pressed last, and where row 1 (wide) settled.
///
/// `-pan oneFinger|twoFingers` (the two-finger pan tests): every row's `MermaidZoom.pan`, and two buttons
/// that give every trial the same start, with no animation: "Row 7" (`show-row7`) scrolls row 7 (wide) to
/// the middle of the list and puts its diagram back at its initial fit, and "Zoom 7" (`zoom-row7`) does
/// that and then zooms it to twice its natural size about its centre.
enum HostSettings {
    static var isOn: Bool { UserDefaults.standard.string(forKey: "screen") == "hosts" }
    static var host: ListHost { UserDefaults.standard.string(forKey: "host").flatMap(ListHost.init(rawValue:)) ?? .configuration }
    static var presses: HostPresses { UserDefaults.standard.string(forKey: "presses").flatMap(HostPresses.init(rawValue:)) ?? .none }
    /// Nil without `-pan`: the default, and no row 7 buttons.
    static var pan: MermaidPan? {
        switch UserDefaults.standard.string(forKey: "pan") {
        case "oneFinger": .oneFinger
        case "twoFingers": .twoFingers
        default: nil
        }
    }
    static var zoom: MermaidZoom { MermaidZoom(pan: pan ?? .oneFinger) }
}

/// What listens for presses on the rows' diagrams: nothing, the host's own context menu, or merfolk's handlers.
enum HostPresses: String {
    case none, menu, handlers
}

enum ListHost: String {
    case configuration, table, controller
}

/// One row: a message with a diagram.
struct HostRow {
    enum Kind: String { case small, wide, tall, broken }

    let index: Int
    let kind: Kind
    var source: String
    var isComplete = true

    /// The content id: one message's.
    var id: String { "msg-\(index)" }
    var title: String { "Row \(index): \(kind.rawValue)" }
    /// The label of the diagram's first node: a cell that shows another row's diagram is stale.
    var marker: String { "Row \(index)" }

    static let all: [HostRow] = (0..<30).map { i in
        let kind: Kind = i % 7 == 5 ? .broken : [Kind.small, .wide, .tall][i % 3]
        return HostRow(index: i, kind: kind, source: source(kind, i))
    }

    static func source(_ kind: Kind, _ i: Int) -> String {
        let foot = "\n%% host row \(i)"
        switch kind {
        case .small:
            return "flowchart LR\n  A[Row \(i)] --> B[small]" + foot
        case .wide:
            return """
                flowchart LR
                  A[Row \(i)] --> B[Open a pull request] --> C{Review passes?}
                  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]
                  C -->|no| G(Fix the comments) --> B
                  F --> H((Done))
                """ + foot
        case .tall:
            return "flowchart TD\n  A[Row \(i)] --> n1[Box 1]\n" + (1..<6).map { "  n\($0)[Box \($0)] --> n\($0 + 1)[Box \($0 + 1)]" }.joined(separator: "\n") + foot
        case .broken:
            return "venn-beta\n  set A" + foot
        }
    }
}

/// The list's rows, row 0 streamed by the Stream button, and what the check last found.
@MainActor
final class HostListModel: ObservableObject {
    @Published var report = "list none"
    /// The last press, numbered from 1: `<n> long <row key>: <element id or empty>`, `<n> background <row key>`
    /// or `<n> menu copy <row key>`.
    @Published private(set) var pressLog = "no press"
    private var presses = 0

    func pressed(_ what: String) {
        presses += 1
        pressLog = "\(presses) \(what)"
    }
    /// Presses of the Stream button: row 0 grows a box at each of the first four, and is complete at the fifth.
    private(set) var streamStep = 0
    /// Shows row `i` again, the way the host shows a streamed update.
    var rowChanged: ((Int) -> Void)?
    /// Scrolls row `i` to the middle of the list and puts its diagram back at its initial fit, then
    /// zooms it to `scale` about its centre unless that is nil.
    var showRow: ((Int, CGFloat?) -> Void)?

    func row(_ i: Int) -> HostRow {
        var row = HostRow.all[i]
        guard i == 0, streamStep > 0 else { return row }
        var text = "flowchart TD\n  A[Row 0] --> s1[Step 1]\n"
        let steps = min(streamStep, 4)
        if steps > 1 { for k in 2...steps { text += "  s\(k - 1) --> s\(k)[Step \(k)]\n" } }
        row.isComplete = streamStep >= 5
        row.source = text + (row.isComplete ? "%% streamed" : "")
        return row
    }

    func stream() {
        streamStep += 1
        rowChanged?(0)
    }
}

struct HostScreen: View {
    @ObservedObject var model: DemoModel
    @StateObject private var list = HostListModel()

    var body: some View {
        let host = HostSettings.host
        VStack(alignment: .leading, spacing: 4) {
            // One line each, so the list below never moves when they change.
            Group {
                HStack {
                    Text("Host: \(host.rawValue)").font(.headline)
                    Spacer()
                    if HostSettings.pan != nil {
                        Button("Row 7") { list.showRow?(7, nil) }
                            .accessibilityIdentifier("show-row7")
                        Button("Zoom 7") { list.showRow?(7, 2) }
                            .accessibilityIdentifier("zoom-row7")
                    }
                    Button("Stream row 0") { list.stream() }
                        .accessibilityIdentifier("stream-row0")
                }
                Text(model.viewports["\(host.rawValue):row7"] ?? "row 7 not panned or zoomed yet")
                    .font(.caption2.monospacedDigit())
                    .accessibilityIdentifier("wide-viewport")
                Text(list.report)
                    .font(.caption2.monospacedDigit())
                    .accessibilityLabel(list.report)
                    .accessibilityIdentifier("host-rows")
                if HostSettings.presses != .none {
                    let log = "\(list.pressLog) · row 1 \(model.viewports["\(host.rawValue):row1"] ?? "none")"
                    Text(log)
                        .font(.caption2.monospacedDigit())
                        .accessibilityLabel(log)
                        .accessibilityIdentifier("press-log")
                }
            }
            .lineLimit(1)
            .padding(.horizontal, 16)
            HostList(host: host, model: model, list: list)
                .ignoresSafeArea(edges: .bottom)
        }
    }
}

struct HostList: UIViewControllerRepresentable {
    let host: ListHost
    let model: DemoModel
    let list: HostListModel

    func makeUIViewController(context: Context) -> UIViewController {
        switch host {
        case .configuration: HostingConfigurationList(model: model, list: list)
        case .table, .controller: HostTable(model: model, list: list, hosting: host == .controller)
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// A row's SwiftUI content in the `configuration` and `controller` hosts: its title and its diagram.
struct HostRowView: View {
    let row: HostRow
    let key: String
    let model: DemoModel
    let list: HostListModel

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(row.title).font(.headline).accessibilityIdentifier("title:\(key)")
            MermaidView(row.source, isComplete: row.isComplete, contentID: row.id)
                .mermaidOptions(MermaidOptions(adaptation: .asAuthored))
                .mermaidZoom(HostSettings.zoom)
                .onMermaidViewportChange { [model] in model.viewportChanged(key, $0) }
                .modifier(HostRowPresses(mode: HostSettings.presses, key: key, list: list))
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("diagram:\(key)")
        }
    }
}

/// `-presses`: the host's own context menu, or merfolk's handlers, on a SwiftUI row's diagram.
struct HostRowPresses: ViewModifier {
    let mode: HostPresses
    let key: String
    let list: HostListModel

    @ViewBuilder
    func body(content: Content) -> some View {
        switch mode {
        case .none:
            content
        case .menu:
            content.contextMenu {
                Button("Copy source") { list.pressed("menu copy \(key)") }
            }
        case .handlers:
            content
                .onMermaidBackgroundTap { _ in list.pressed("background \(key)") }
                .onMermaidLongPress { list.pressed("long \(key): \($0.element?.id ?? "empty")") }
        }
    }
}

/// `UIHostingConfiguration` cells in a collection view list.
final class HostingConfigurationList: UIViewController, UICollectionViewDataSource {
    private let model: DemoModel
    private let list: HostListModel
    private var registration: UICollectionView.CellRegistration<UICollectionViewListCell, Int>?
    private var check: HostRowCheck?

    /// The vertical margins of the hosted content.
    static let margin: CGFloat = 8

    init(model: DemoModel, list: HostListModel) {
        self.model = model
        self.list = list
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        let layout = UICollectionViewCompositionalLayout.list(using: UICollectionLayoutListConfiguration(appearance: .plain))
        let collection = UICollectionView(frame: view.bounds, collectionViewLayout: layout)
        collection.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        collection.accessibilityIdentifier = "list"
        collection.allowsSelection = false
        registration = UICollectionView.CellRegistration<UICollectionViewListCell, Int> { [weak self] cell, _, item in
            guard let self else { return }
            let row = list.row(item)
            let key = "configuration:row\(item)"
            let model = model
            let list = list
            cell.contentConfiguration = UIHostingConfiguration { HostRowView(row: row, key: key, model: model, list: list) }
                .margins(.horizontal, 16)
                .margins(.vertical, Self.margin)
        }
        collection.dataSource = self
        view.addSubview(collection)
        // A streamed update: the cell on screen gets its new configuration.
        list.rowChanged = { [weak collection] i in collection?.reconfigureItems(at: [IndexPath(item: i, section: 0)]) }
        list.showRow = { [weak collection] i, scale in
            guard let collection else { return }
            let path = IndexPath(item: i, section: 0)
            collection.scrollToItem(at: path, at: .centeredVertically, animated: false)
            collection.layoutIfNeeded()
            HostRowCheck.zoom({ [weak collection] in collection?.cellForItem(at: path) }, id: HostRow.all[i].id, to: scale)
        }
        check = HostRowCheck(list: collection, model: list, bottomMargin: { _ in Self.margin }) { [weak collection] in
            guard let collection else { return [] }
            return collection.indexPathsForVisibleItems.compactMap { path in collection.cellForItem(at: path).map { (path.item, $0) } }
        }
    }

    func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int { HostRow.all.count }

    func collectionView(_ collectionView: UICollectionView, cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
        collectionView.dequeueConfiguredReusableCell(using: registration!, for: indexPath, item: indexPath.item)
    }
}

/// The `table` host (docs/ios.md's `DiagramCell`) and the `controller` host (a `UIHostingController` in
/// a cell). Both size their rows with the table's `selfSizingInvalidation`, and show a streamed update
/// with `reconfigureRows`. With `-presses menu` the table's cells have a context menu of their own.
final class HostTable: UIViewController, UITableViewDataSource, UIContextMenuInteractionDelegate {
    private let model: DemoModel
    private let list: HostListModel
    private let hosting: Bool
    private let table = UITableView(frame: .zero, style: .plain)
    private var check: HostRowCheck?

    init(model: DemoModel, list: HostListModel, hosting: Bool) {
        self.model = model
        self.list = list
        self.hosting = hosting
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        table.frame = view.bounds
        table.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        table.accessibilityIdentifier = "list"
        table.allowsSelection = false
        table.rowHeight = UITableView.automaticDimension
        table.estimatedRowHeight = 200
        table.selfSizingInvalidation = .enabledIncludingConstraints
        table.register(DiagramCell.self, forCellReuseIdentifier: "diagram")
        table.register(HostingCell.self, forCellReuseIdentifier: "hosting")
        table.dataSource = self
        view.addSubview(table)
        list.rowChanged = { [weak table] i in table?.reconfigureRows(at: [IndexPath(row: i, section: 0)]) }
        list.showRow = { [weak table] i, scale in
            guard let table else { return }
            let path = IndexPath(row: i, section: 0)
            table.scrollToRow(at: path, at: .middle, animated: false)
            table.layoutIfNeeded()
            HostRowCheck.zoom({ [weak table] in table?.cellForRow(at: path) }, id: HostRow.all[i].id, to: scale)
        }
        let hosting = hosting
        // Below a `DiagramCell`'s diagram: the bottom margin, and the separator's point, which the table
        // adds to the row below what the content asks for (iOS 26).
        check = HostRowCheck(list: table, model: list, bottomMargin: { hosting ? HostingCell.margin : $0.layoutMargins.bottom + 1 }) { [weak table] in
            guard let table else { return [] }
            return (table.indexPathsForVisibleRows ?? []).compactMap { path in table.cellForRow(at: path).map { (path.row, $0) } }
        }
    }

    func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { HostRow.all.count }

    func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let row = list.row(indexPath.row)
        if hosting {
            let cell = tableView.dequeueReusableCell(withIdentifier: "hosting", for: indexPath)
            (cell as? HostingCell)?.show(HostRowView(row: row, key: "controller:row\(row.index)", model: model, list: list))
            return cell
        }
        let cell = tableView.dequeueReusableCell(withIdentifier: "diagram", for: indexPath)
        guard let diagramCell = cell as? DiagramCell else { return cell }
        let key = "table:row\(row.index)"
        diagramCell.diagram.options.adaptation = .asAuthored
        diagramCell.diagram.zoom = HostSettings.zoom
        diagramCell.diagram.accessibilityIdentifier = "diagram:\(key)"
        diagramCell.diagram.onViewportChange = { [model] in model.viewportChanged(key, $0) }
        switch HostSettings.presses {
        case .none: break
        case .menu:
            // The cell's own context menu; the diagram has no onLongPress, so the hold is the menu's.
            if diagramCell.interactions.isEmpty { diagramCell.addInteraction(UIContextMenuInteraction(delegate: self)) }
        case .handlers:
            diagramCell.diagram.onBackgroundTap = { [list] _ in list.pressed("background \(key)") }
            diagramCell.diagram.onLongPress = { [list] in list.pressed("long \(key): \($0.element?.id ?? "empty")") }
        }
        diagramCell.show(id: row.id, source: row.source, isComplete: row.isComplete)
        return diagramCell
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
        guard let cell = interaction.view as? UITableViewCell, let path = table.indexPath(for: cell) else { return nil }
        let key = "table:row\(path.row)"
        return UIContextMenuConfiguration(identifier: nil, previewProvider: nil) { [list] _ in
            UIMenu(children: [UIAction(title: "Copy source") { _ in list.pressed("menu copy \(key)") }])
        }
    }

    /// docs/ios.md's `DiagramCell` as written there, with the view readable for the demo.
    final class DiagramCell: UITableViewCell {
        let diagram = MermaidUIView()

        override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
            super.init(style: style, reuseIdentifier: reuseIdentifier)
            install(diagram)
        }

        required init?(coder: NSCoder) { nil }

        /// Call with the whole text so far on every update of message `id`: from `cellForRowAt`, which
        /// `tableView.reconfigureRows(at:)` calls again for a streamed update of a row on screen.
        func show(id: AnyHashable, source: String, isComplete: Bool) {
            // A different id is new content: nothing of the previous message stays on screen.
            diagram.setSource(source, isComplete: isComplete, contentID: id)
        }

        private func install(_ view: MermaidUIView) {
            view.translatesAutoresizingMaskIntoConstraints = false
            contentView.addSubview(view)
            NSLayoutConstraint.activate([
                view.leadingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.leadingAnchor),
                view.trailingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.trailingAnchor),
                view.topAnchor.constraint(equalTo: contentView.layoutMarginsGuide.topAnchor),
                // At most: the row also holds the table's separator, which would stretch the view.
                view.bottomAnchor.constraint(lessThanOrEqualTo: contentView.layoutMarginsGuide.bottomAnchor),
            ])
        }
    }

    /// A `UIHostingController` sized by its content, its view pinned to the cell's content view.
    final class HostingCell: UITableViewCell {
        static let margin: CGFloat = 8
        let host = UIHostingController(rootView: AnyView(EmptyView()))

        override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
            super.init(style: style, reuseIdentifier: reuseIdentifier)
            host.sizingOptions = .intrinsicContentSize
            host.view.backgroundColor = .clear
            host.view.translatesAutoresizingMaskIntoConstraints = false
            contentView.addSubview(host.view)
            NSLayoutConstraint.activate([
                host.view.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: 16),
                host.view.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -16),
                host.view.topAnchor.constraint(equalTo: contentView.topAnchor, constant: Self.margin),
                host.view.bottomAnchor.constraint(equalTo: contentView.bottomAnchor, constant: -Self.margin),
            ])
        }

        required init?(coder: NSCoder) { nil }

        /// Shows `content`, from `cellForRowAt`. The hosting view answers `intrinsicContentSize` for the
        /// new content at once, but tells Auto Layout only at its next layout, after the table has
        /// measured the cell: without the invalidation, a reused cell is measured at the height of the
        /// row it showed last, and sized again once on screen, which moves the rows below it and can
        /// leave a fling short of the list's end.
        func show(_ content: some View) {
            host.rootView = AnyView(content)
            host.view.invalidateIntrinsicContentSize()
        }
    }
}

/// What the list shows, checked five times a second, for the UI tests (`host-rows`):
///
/// `list x,y,w,h · rows 6=x,y,w,h,nodes 7=… · pending 8,9 · stale 0 · wrong none`
///
/// in window points (the screen's): the list's frame; each row on screen, by the frame of its Mermaid
/// view and the nodes its diagram has; the rows still waiting for a diagram or an error; how many checks
/// so far found a cell showing another row's diagram or content id (a reused cell's stale diagram); and
/// what is wrong now with the rows on screen that are not waiting: a Mermaid view not as tall as its
/// diagram (its intrinsic height at its width, to a pixel), or one that reaches past its cell or leaves
/// more room below it than the host's margin. Only reads: it lays nothing out.
@MainActor
final class HostRowCheck: NSObject, UIGestureRecognizerDelegate {
    private weak var list: UIScrollView?
    private let model: HostListModel
    private let bottomMargin: (UIView) -> CGFloat
    private let cells: () -> [(Int, UIView)]
    private var stale = 0
    private let drag = UserDefaults.standard.bool(forKey: "watchDrags") ? HostDragObserver() : nil

    init(list: UIScrollView, model: HostListModel, bottomMargin: @escaping (UIView) -> CGFloat, cells: @escaping () -> [(Int, UIView)]) {
        self.list = list
        self.model = model
        self.bottomMargin = bottomMargin
        self.cells = cells
        super.init()
        if let pan = drag {
            pan.addTarget(self, action: #selector(observe(_:)))
            pan.maximumNumberOfTouches = 1
            pan.cancelsTouchesInView = false
            pan.delaysTouchesEnded = false
            pan.delegate = self
            list.addGestureRecognizer(pan)
        }
        let timer = Timer(timeInterval: 0.2, repeats: true) { [weak self] timer in
            // Gone with its list: stop.
            guard let self else { return timer.invalidate() }
            MainActor.assumeIsolated { self.run() }
        }
        // In the common modes, so it also runs while a finger scrolls the list.
        RunLoop.main.add(timer, forMode: .common)
    }

    // Observe input independently of which scroll view (if either) takes the drag. Never compete
    // with a diagram or the list, and only publish a count once the finger has lifted.
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }

    @objc private func observe(_ pan: HostDragObserver) {
        if pan.state == .changed { pan.changes += 1 }
    }

    private func run() {
        guard let list, list.window != nil else { return }
        var rows: [String] = []
        var pending: [Int] = []
        var wrong: [String] = []
        let shown = cells().filter { !$0.1.isHidden && $0.1.convert($0.1.bounds, to: nil).intersects(list.convert(list.bounds, to: nil)) }
        for (index, cell) in shown.sorted(by: { $0.0 < $1.0 }) {
            guard let view = Self.mermaidView(in: cell) else { continue }
            let row = model.row(index)
            if view.contentID != AnyHashable(row.id)
                || view.diagram.map({ diagram in !diagram.elements.contains { $0.label == row.marker } }) ?? false
            {
                stale += 1
            }
            let frame = view.convert(view.bounds, to: nil)
            let nodes = view.diagram?.elements.filter { $0.kind == .node }.count ?? 0
            rows.append("\(index)=\(Self.points(frame)),\(nodes)")
            if case .placeholder = view.state {
                pending.append(index)
                continue
            }
            let content = (cell as? UITableViewCell)?.contentView ?? (cell as? UICollectionViewCell)?.contentView ?? cell
            let inCell = view.convert(view.bounds, to: content)
            let drawn = view.intrinsicContentSize.height
            // To a pixel: the frame's edges are rounded to pixels, the diagram's height is not.
            let pixel = 1 / max(1, view.traitCollection.displayScale)
            if abs(view.bounds.height - drawn) > pixel + 0.01 { wrong.append("row \(index) is \(Self.point(view.bounds.height)) tall, its diagram \(Self.point(drawn))") }
            if inCell.maxY > content.bounds.height + 1 {
                wrong.append("row \(index) reaches \(Self.point(inCell.maxY - content.bounds.height)) past its cell")
            } else if content.bounds.height - inCell.maxY > bottomMargin(content) + 1 {
                wrong.append("row \(index)'s cell is \(Self.point(content.bounds.height - inCell.maxY - bottomMargin(content))) taller")
            }
        }
        let listFrame: String = Self.points(list.convert(list.bounds, to: nil))
        let rowText: String = rows.isEmpty ? "none" : rows.joined(separator: " ")
        let pendingText: String = pending.isEmpty ? "none" : pending.map(String.init).joined(separator: ",")
        let wrongText: String = wrong.isEmpty ? "none" : wrong.joined(separator: "; ")
        var parts = ["list \(listFrame)", "rows \(rowText)", "pending \(pendingText)", "stale \(stale)", "wrong \(wrongText)"]
        if let drag { parts.append("drag \(drag.completed),\(drag.lastChanges)") }
        let report = parts.joined(separator: " · ")
        if model.report != report { model.report = report }
    }

    /// Puts the Mermaid view in `cell` back at its initial fit, then zooms it to `scale` (unless nil) about
    /// its centre, once it shows row `id`'s content, up to 5 s: in the SwiftUI hosts a cell the list has
    /// just made or reused gets the row's source a moment later, and new content drops a zoom asked
    /// before it. The diagram and the row's height need not have come: a zoom asked before the view's
    /// final size is applied again at it.
    static func zoom(_ cell: @escaping () -> UIView?, id: String, to scale: CGFloat?) {
        Task { @MainActor in
            for _ in 0..<100 {
                if let view = cell().flatMap(mermaidView(in:)), view.contentID == AnyHashable(id) {
                    view.resetZoom(animated: false)
                    if let scale { view.zoom(to: scale, animated: false) }
                    return
                }
                try? await Task.sleep(nanoseconds: 50_000_000)
            }
        }
    }

    static func mermaidView(in view: UIView) -> MermaidUIView? {
        var stack = [view]
        while let next = stack.popLast() {
            if let found = next as? MermaidUIView { return found }
            stack.append(contentsOf: next.subviews)
        }
        return nil
    }

    static func point(_ value: CGFloat) -> String { String(Int(value.rounded())) }

    static func points(_ r: CGRect) -> String { [r.minX, r.minY, r.width, r.height].map(point).joined(separator: ",") }
}

/// A stalled simulator can deliver the entire touch to the recognizer and then drop *all* its
/// actions, including the one for .ended. Count completed pans at lift, independently of the
/// .changed actions the host actually received. A tap, pinch or cancelled pan does not count.
private final class HostDragObserver: UIPanGestureRecognizer {
    var changes = 0
    private(set) var completed = 0
    private(set) var lastChanges = 0

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesEnded(touches, with: event)
        guard state == .ended else { return }
        completed += 1
        lastChanges = changes
    }

    override func reset() {
        super.reset()
        changes = 0
    }
}
