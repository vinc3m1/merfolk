import MerfolkSwiftUI
@_spi(Internal) import MerfolkUIKit
import SwiftUI
import UIKit

/// The demo: a header with the dark toggle, the variant picker, the last tap and the debug
/// counters, then every sample in the chosen variant.
struct DemoScreen: View {
    @ObservedObject var model: DemoModel
    @Environment(\.colorScheme) private var systemScheme
    @State private var lastTouch = "0"

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            header
                .padding(.horizontal, 16)
            switch (model.variant, model.showsList) {
            case (.uikit, false):
                UIKitSamples(model: model)
                    .ignoresSafeArea(edges: .bottom)
            case (.swiftui, false):
                SwiftUISamples(model: model)
            case (.uikit, true):
                UIKitList(model: model)
                    .ignoresSafeArea(edges: .bottom)
            case (.swiftui, true):
                SwiftUIList(model: model)
            }
        }
        .preferredColorScheme(model.dark.map { $0 ? .dark : .light })
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("merfolk").font(.title2.bold())
                Spacer()
                Toggle("List", isOn: $model.showsList)
                    .fixedSize()
                    .accessibilityIdentifier("list-switch")
                Toggle("Dark", isOn: darkBinding)
                    .fixedSize()
                    .accessibilityIdentifier("dark-switch")
            }
            HStack {
                Picker("Variant", selection: $model.variant) {
                    ForEach(Variant.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("variant")
                // On this row, not the title's: the title row has no room left on a phone.
                Toggle("Adapt", isOn: adaptationBinding)
                    .fixedSize()
                    .accessibilityIdentifier("adaptation-switch")
            }
            // A sequence diagram as a list of messages; other diagrams draw adapted.
            Toggle("Transcript", isOn: transcriptBinding)
                .fixedSize()
                .accessibilityIdentifier("transcript-switch")
            Group {
                if UserDefaults.standard.bool(forKey: "watchTaps") {
                    Text(model.lastTap)
                        .accessibilityValue(lastTouch)
                        .background(TouchWatch { lastTouch = $0 })
                } else {
                    Text(model.lastTap)
                }
            }
            .font(.footnote)
            .accessibilityIdentifier("last-tap")
            if model.showsList {
                Text(model.viewports["last"] ?? "Pinch, double-tap or pan a diagram")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("last-viewport")
                Text(model.lastViewer)
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("last-viewer")
            }
            HStack {
                Button("Stream") { model.startStream() }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("stream-button")
                if let checkpoint = model.streamCheckpoint {
                    Button("Next") { model.advanceStream() }
                        .accessibilityIdentifier("stream-next:\(model.streamRuns):\(checkpoint.number)")
                }
                DebugCounters()
            }
        }
    }

    private var adaptationBinding: Binding<Bool> {
        Binding(get: { model.adaptation != .asAuthored }, set: { model.adaptation = $0 ? .adaptive : .asAuthored })
    }

    private var transcriptBinding: Binding<Bool> {
        Binding(get: { model.adaptation == .transcript }, set: { model.adaptation = $0 ? .transcript : .adaptive })
    }

    private var darkBinding: Binding<Bool> {
        Binding(get: { model.dark ?? (systemScheme == .dark) }, set: { model.dark = $0 })
    }
}

/// With `-watchTaps YES`, report the window's raw touch endings independently of the diagram
/// and the scroll view. The observer never recognizes a gesture or competes with another recognizer.
private struct TouchWatch: UIViewRepresentable {
    let report: (String) -> Void

    func makeUIView(context: Context) -> Anchor {
        let anchor = Anchor()
        anchor.watch.report = report
        anchor.watch.cancelsTouchesInView = false
        anchor.watch.delaysTouchesEnded = false
        return anchor
    }

    func updateUIView(_ view: Anchor, context: Context) {}

    final class Anchor: UIView {
        let watch = Watch(target: nil, action: nil)

        override func didMoveToWindow() {
            super.didMoveToWindow()
            watch.view?.removeGestureRecognizer(watch)
            window?.addGestureRecognizer(watch)
        }
    }

    final class Watch: UIGestureRecognizer {
        var report: ((String) -> Void)?
        private var count = 0

        override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            super.touchesBegan(touches, with: event)
            count += touches.count
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
            super.touchesEnded(touches, with: event)
            report?("\(count) ended")
            state = .failed
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
            super.touchesCancelled(touches, with: event)
            // Require cancellation in the event itself, not just a recognizer that stopped tracking.
            if event.allTouches?.count == 1, event.allTouches?.first?.phase == .cancelled {
                report?("\(count) cancelled")
            }
            state = .failed
        }
    }
}

/// merfolk's process-wide counters. A dark-mode switch adds draws and no builds.
struct DebugCounters: View {
    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.25)) { _ in
            Text("builds \(MermaidDebug.sceneBuilds) · draws \(MermaidDebug.draws) · cache hits \(MermaidDebug.cacheHits)")
                .font(.caption.monospacedDigit())
                .foregroundStyle(.secondary)
                .accessibilityIdentifier("debug-counters")
        }
    }
}

/// The SwiftUI variant: one `MermaidView` per sample.
struct SwiftUISamples: View {
    @ObservedObject var model: DemoModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if model.streamRuns > 0 {
                    let sample = Samples.streamed
                    Text(sample.title).font(.headline).padding(.top, 8)
                    let key = "swiftui:\(sample.id)"
                    Text("MermaidView · \(model.statuses[key] ?? "placeholder")")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("status:\(key)")
                    Text(model.streamChecks["swiftui"] ?? "")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("stream-check:swiftui")
                    MermaidView(model.streamText, isComplete: model.streamComplete)
                        .onMermaidTap { model.tapped(.swiftui, $0) }
                        .onMermaidStateChange { state in
                            model.stateChanged(key, state)
                            model.streamStateChanged(.swiftui, state)
                        }
                        .frame(maxWidth: .infinity)
                }
                ForEach(Samples.shown) { sample in
                    SwiftUISampleCard(model: model, sample: sample)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .mermaidOptions(MermaidOptions(adaptation: model.adaptation, now: Samples.ganttNow))
    }
}

/// One SwiftUI sample, with its own viewport state: the zoom it settled at, and buttons that zoom
/// and reset it from code.
struct SwiftUISampleCard: View {
    @ObservedObject var model: DemoModel
    let sample: Sample
    @StateObject private var viewport = MermaidViewportState()

    var body: some View {
        let key = "swiftui:\(sample.id)"
        Text(sample.title).font(.headline).padding(.top, 8)
        Text("MermaidView · \(model.statuses[key] ?? "placeholder")")
            .font(.caption)
            .foregroundStyle(.secondary)
            .accessibilityIdentifier("status:\(key)")
        HStack {
            Text(model.viewports[key] ?? "")
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)
                .accessibilityIdentifier("zoom:\(key)")
            Spacer()
            Button("2x") { viewport.zoom(to: 2, animated: true) }
                .accessibilityIdentifier("zoom-2x:\(key)")
            Button("Reset") { viewport.resetZoom(animated: true) }
                .disabled(!viewport.isTransformed)
                .accessibilityIdentifier("reset:\(key)")
        }
        .font(.caption)
        .buttonStyle(.borderless)
        MermaidView(sample.source, viewport: viewport)
            .onMermaidTap { model.tapped(.swiftui, $0) }
            .onMermaidStateChange { model.stateChanged(key, $0) }
            .onMermaidViewportChange { model.viewportChanged(key, $0) }
            .onAppear { model.renderStarted(key) }
            .frame(maxWidth: .infinity)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("diagram:\(key)")
    }
}
