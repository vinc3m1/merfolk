import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI

@main
struct DemoApp: App {
    @StateObject private var model = DemoModel()

    init() {
        SlowDevice.start(busyMs: DemoSettings.slowMainMs)
    }

    var body: some Scene {
        WindowGroup {
            if HostSettings.isOn {
                HostScreen(model: model)
            } else {
                DemoScreen(model: model)
            }
        }
    }
}

/// Launch arguments, for UI tests and screenshots: `-variant uikit|swiftui`, `-dark YES|NO`,
/// `-sample <id>` (show one sample only; `stream` shows none but the streaming one),
/// `-streamDelayMs <n>` (default 30), `-streamSample broken` (stream a source that is not a flowchart),
/// `-streamCheckpoints YES` (wait for Next after each of the first three flowchart statements),
/// `-screen list` (the long list of 30 diagrams instead of the samples), `-screen hosts -host <host>` (30
/// diagrams in another list host: HostLists.swift), `-adaptation asAuthored`
/// (lay every diagram out as authored; by default they adapt to the width), `-slowMainMs <n>` (keep the
/// main thread busy, as on a slow machine), `-swapOnDrag YES` (the UIKit wide sample shows other
/// content 0.3 s into the first drag on it, under the finger), `-swapOnTap YES` (the UIKit wide sample
/// gets new content, drawn the same, as the first tap on it lifts).
enum DemoSettings {
    static var showsList: Bool { UserDefaults.standard.string(forKey: "screen") == "list" }

    static var variant: Variant {
        UserDefaults.standard.string(forKey: "variant").flatMap(Variant.init(rawValue:)) ?? .uikit
    }

    /// Nil follows the system.
    static var dark: Bool? {
        UserDefaults.standard.object(forKey: "dark") == nil ? nil : UserDefaults.standard.bool(forKey: "dark")
    }

    static var onlySample: String? { UserDefaults.standard.string(forKey: "sample") }

    /// Milliseconds per character when streaming.
    static var streamDelayMs: Int {
        let value = UserDefaults.standard.integer(forKey: "streamDelayMs")
        return value > 0 ? value : 30
    }

    static var streamSample: String? { UserDefaults.standard.string(forKey: "streamSample") }
    static var streamCheckpoints: Bool { UserDefaults.standard.bool(forKey: "streamCheckpoints") }

    /// Milliseconds the main thread is kept busy out of every one and a half times as many: a stand-in
    /// for a slow machine (the CI runners). 0, the default, for none.
    static var slowMainMs: Int { UserDefaults.standard.integer(forKey: "slowMainMs") }

    /// The UIKit wide sample's source changes to `Samples.wideNext` 0.3 s into the first drag on it.
    static var swapOnDrag: Bool { UserDefaults.standard.bool(forKey: "swapOnDrag") }

    /// The UIKit wide sample gets its own diagram under another content id as the first tap on it lifts.
    static var swapOnTap: Bool { UserDefaults.standard.bool(forKey: "swapOnTap") }

    static var adaptation: MermaidAdaptation {
        switch UserDefaults.standard.string(forKey: "adaptation") {
        case "asAuthored": .asAuthored
        case "transcript": .transcript
        default: .adaptive
        }
    }
}

/// Which view the demo shows.
enum Variant: String, CaseIterable, Identifiable {
    case uikit
    case swiftui

    var id: String { rawValue }

    var title: String {
        switch self {
        case .uikit: "UIKit"
        case .swiftui: "SwiftUI"
        }
    }
}

@MainActor
final class DemoModel: ObservableObject {
    /// The dark-mode toggle; nil follows the system.
    @Published var dark: Bool? = DemoSettings.dark
    @Published var variant: Variant = DemoSettings.variant
    /// The long list of 30 diagrams instead of the samples.
    @Published var showsList = DemoSettings.showsList
    /// Whether every diagram is laid out for its width (the default) or as authored.
    @Published var adaptation: MermaidAdaptation = DemoSettings.adaptation
    /// Per diagram (`uikit:wide`), where it settled after the last pan or zoom (see `describe`);
    /// `last` is the most recent of any.
    @Published var viewports: [String: String] = [:]
    /// The last tap, shown at the top.
    @Published var lastTap = "Tap a node or an edge"
    /// What the last full-screen viewer handed back when it closed (see `viewerClosed`).
    @Published var lastViewer = "Tap a diagram's empty space to open it full screen"
    /// The SwiftUI list's open viewer, shown in a full-screen cover; nil when closed.
    @Published var viewer: OpenedViewer?
    /// The SwiftUI list's last viewer, kept past its cover's dismissal to hand its zoom back.
    private var lastOpened: OpenedViewer?
    /// Each SwiftUI list row's zoom, by row key, as a host's model keeps one per message: the viewer
    /// starts from it and hands its own back.
    private var rowViewports: [String: MermaidViewportState] = [:]
    /// Per diagram (`uikit:shapes`): its state, and how long it took to become ready.
    @Published var statuses: [String: String] = [:]

    /// The Stream button: how many times it was pressed, the text typed out so far, and whether
    /// the last character has arrived.
    @Published var streamRuns = 0
    @Published var streamText = ""
    @Published var streamComplete = true
    @Published private(set) var streamCheckpoint: (number: Int, continuation: CheckedContinuation<Void, Never>)?
    /// Per variant (`uikit`), what the streaming view showed so far, checked as it arrives: see `StreamCheck`.
    @Published var streamChecks: [String: String] = [:]

    private var started: [String: UInt64] = [:]
    private var streamTask: Task<Void, Never>?
    private var checks: [String: StreamCheck] = [:]

    /// Types `Samples.streamed` out again from the start, one UTF-16 unit at a time (never splitting a
    /// surrogate pair), with `streamComplete` false until the last one.
    func startStream() {
        streamTask?.cancel()
        advanceStream() // Let the cancelled task leave its checkpoint.
        checks = [:]
        streamChecks = [:]
        streamRuns += 1
        streamComplete = false
        streamText = ""
        let units = Array(Samples.streamed.source.utf16)
        // Skip the flowchart header. Keep typing one character at a time between checkpoints.
        let checkpoints = DemoSettings.streamCheckpoints
            ? units.indices.filter { units[$0] == 10 }.dropFirst().prefix(3).map { $0 + 1 } : []
        let delay = UInt64(DemoSettings.streamDelayMs) * 1_000_000
        streamTask = Task { [weak self] in
            for end in 0...units.count {
                if end > 0 && end < units.count && UTF16.isLeadSurrogate(units[end - 1]) { continue }
                if Task.isCancelled { return }
                self?.streamText = String(decoding: units[0..<end], as: UTF16.self)
                if let step = checkpoints.firstIndex(of: end) {
                    await withCheckedContinuation { continuation in
                        guard let self else { return continuation.resume() }
                        self.streamCheckpoint = (step + 1, continuation)
                    }
                }
                try? await Task.sleep(nanoseconds: delay)
            }
            if Task.isCancelled { return }
            self?.streamComplete = true
        }
    }

    func advanceStream() {
        guard let checkpoint = streamCheckpoint else { return }
        streamCheckpoint = nil
        checkpoint.continuation.resume()
    }

    /// A state of the streaming view in `variant`, as reported (a turn of the run loop late, so
    /// `streamComplete` may already be true; never false too early).
    func streamStateChanged(_ variant: Variant, _ state: MermaidState) {
        var check = checks[variant.rawValue] ?? StreamCheck()
        check.add(state, isComplete: streamComplete)
        checks[variant.rawValue] = check
        streamChecks[variant.rawValue] = check.summary
    }

    func renderStarted(_ key: String) {
        started[key] = DispatchTime.now().uptimeNanoseconds
    }

    func stateChanged(_ key: String, _ state: MermaidState) {
        switch state {
        case .placeholder:
            statuses[key] = "placeholder"
        case .ready(let diagram):
            let adapted = Self.adaptedNote(diagram.adaptations)
            if let start = started.removeValue(forKey: key) {
                let ms = Double(DispatchTime.now().uptimeNanoseconds - start) / 1e6
                statuses[key] = "ready · \(String(format: "%.1f", ms)) ms" + adapted
            } else {
                statuses[key] = "ready" + adapted
            }
        case .failed:
            statuses[key] = "failed: \(state.message ?? "")"
        }
    }

    /// What the demo shows for a tap: the element, and a `click` link or callback as data (merfolk never
    /// opens or calls it; a host would decide here).
    func tapped(_ variant: Variant, _ event: MermaidTapEvent) {
        var text = "\(variant.title): \(event.id) (\(event.label))"
        if let link = event.link {
            text += " links to \(link)" + (event.tooltip.map { ": \($0)" } ?? "")
        } else if let callback = event.callback {
            text += " calls \(callback)(\(event.callbackArguments.joined(separator: ", ")))"
        }
        lastTap = text
    }

    /// The zoom of the SwiftUI list's row `key`.
    func rowViewport(_ key: String) -> MermaidViewportState {
        if let state = rowViewports[key] { return state }
        let state = MermaidViewportState()
        rowViewports[key] = state
        return state
    }

    /// Opens the SwiftUI list row `key`'s diagram full screen, from the row's zoom.
    func openViewer(_ key: String, _ sample: Sample, _ diagram: MermaidDiagram) {
        let opened = OpenedViewer(key: key, sample: sample, diagram: diagram, viewport: MermaidViewportState(restoring: rowViewport(key).snapshot))
        lastOpened = opened
        viewer = opened
    }

    /// The SwiftUI list's cover was dismissed, however: the row gets the viewer's zoom.
    func swiftUIViewerDismissed() {
        guard let opened = lastOpened else { return }
        lastOpened = nil
        let row = rowViewport(opened.key)
        let snapshot = opened.viewport.snapshot
        if let snapshot { row.restore(snapshot) } else { row.resetZoom() }
        viewerClosed(snapshot)
    }

    /// "viewer closed · scale 2.31", or "viewer closed at the fit": the UI tests read it.
    func viewerClosed(_ snapshot: MermaidViewportSnapshot?) {
        lastViewer = snapshot.map { "viewer closed · scale " + String(format: "%.2f", $0.scale) } ?? "viewer closed at the fit"
    }

    func viewportChanged(_ key: String, _ viewport: MermaidViewport) {
        viewports[key] = Self.describe(viewport)
        viewports["last"] = "\(key) · " + Self.describe(viewport)
    }

    /// "scale 0.79 · x 120 · y 0 · rest no": the UI tests read it.
    /// What the planner changed for the width, for a caption.
    static func adaptedNote(_ adaptations: [MermaidAdaptationKind]) -> String {
        if adaptations.isEmpty { return "" }
        return " · adapted: " + adaptations.map(note).joined(separator: ", ")
    }

    static func note(_ kind: MermaidAdaptationKind) -> String {
        switch kind {
        case .compactSpacing: "tighter spacing"
        case .wrapLabels: "narrower labels"
        case .narrowNodes: "narrower nodes"
        case .flipDirection: "runs down"
        case .hideFooter: "participants pinned on top"
        case .legendBelow: "legend below"
        case .pinnedColumn: "task names pinned on the left"
        case .stackTasks: "tasks stacked"
        case .fitChart: "chart fitted to the width"
        case .reflowColumns: "fewer columns"
        case .splitRows: "rows split to fewer bits"
        case .turnGrid: "grid turned to run down"
        case .stackColumns: "columns stacked"
        case .wrapRows: "rows wrapped to the width"
        default: kind.rawValue
        }
    }

    static func describe(_ v: MermaidViewport) -> String {
        let scale = String(format: "%.2f", v.scale)
        return "scale \(scale) · x \(Int(v.visibleBounds.left.rounded())) · y \(Int(v.visibleBounds.top.rounded())) · rest \(v.isAtRest ? "yes" : "no")"
    }
}

/// A diagram the SwiftUI list shows full screen: its row, its diagram and the viewer's zoom.
struct OpenedViewer: Identifiable {
    let id = UUID()
    let key: String
    let sample: Sample
    let diagram: MermaidDiagram
    let viewport: MermaidViewportState
}

/// The streaming rules, checked in the app as states arrive (the UI tests read `summary`): no
/// failure before the source is complete, ids never lost while the drawing grows, partial until
/// complete. A placeholder (the text was restarted) starts the id check over.
struct StreamCheck {
    var steps = 0
    var failures = 0
    var ids: Set<String>?
    var partial = true
    var violations: [String] = []

    mutating func add(_ state: MermaidState, isComplete: Bool) {
        switch state {
        case .placeholder:
            ids = nil
        case .failed:
            failures += 1
            if !isComplete { violations.append("failed while streaming: \(state.message ?? "")") }
        case .ready(let diagram):
            let now = Set(diagram.elements.map(\.id))
            if let before = ids, !before.isSubset(of: now) { violations.append("ids lost: \(before.subtracting(now).sorted())") }
            ids = now
            steps += 1
            partial = diagram.isPartial
            if !diagram.isPartial && !isComplete { violations.append("a complete diagram while streaming") }
        }
    }

    var summary: String {
        "steps \(steps) · ids \(ids?.count ?? 0) · partial \(partial ? "yes" : "no") · failed \(failures) · violations "
            + (violations.isEmpty ? "none" : violations.joined(separator: "; "))
    }
}

/// Keeps the main thread busy `busyMs` out of every `1.5 * busyMs` milliseconds, as a slow machine's
/// would be: UI tests launch with `-slowMainMs` to see what a slow CI runner sees.
enum SlowDevice {
    static func start(busyMs: Int) {
        guard busyMs > 0 else { return }
        let thread = Thread {
            while true {
                let done = DispatchSemaphore(value: 0)
                DispatchQueue.main.async {
                    usleep(useconds_t(busyMs * 1000))
                    done.signal()
                }
                done.wait()
                usleep(useconds_t(busyMs * 500))
            }
        }
        thread.qualityOfService = .userInteractive
        thread.start()
    }
}
