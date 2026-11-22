import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI

/// The demo: a header with the dark toggle, the variant picker, the last tap and the debug
/// counters, then every sample in the chosen variant.
struct DemoScreen: View {
    @ObservedObject var model: DemoModel
    @Environment(\.colorScheme) private var systemScheme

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
            Text(model.lastTap)
                .font(.footnote)
                .accessibilityIdentifier("last-tap")
            if model.showsList {
                Text(model.viewports["last"] ?? "Pinch, double-tap or pan a diagram")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("last-viewport")
            }
            HStack {
                Button("Stream") { model.startStream() }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("stream-button")
                DebugCounters()
            }
        }
    }

    private var adaptationBinding: Binding<Bool> {
        Binding(get: { model.adaptation == .adaptive }, set: { model.adaptation = $0 ? .adaptive : .asAuthored })
    }

    private var darkBinding: Binding<Bool> {
        Binding(get: { model.dark ?? (systemScheme == .dark) }, set: { model.dark = $0 })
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
                    Text(sample.title).font(.headline).padding(.top, 8)
                    let key = "swiftui:\(sample.id)"
                    Text("MermaidView · \(model.statuses[key] ?? "placeholder")")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("status:\(key)")
                    Text(model.viewports[key] ?? "")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("zoom:\(key)")
                    MermaidView(sample.source)
                        .onMermaidTap { model.tapped(.swiftui, $0) }
                        .onMermaidStateChange { model.stateChanged(key, $0) }
                        .onMermaidViewportChange { model.viewportChanged(key, $0) }
                        .onAppear { model.renderStarted(key) }
                        .frame(maxWidth: .infinity)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("diagram:\(key)")
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .mermaidAdaptation(model.adaptation)
    }
}
