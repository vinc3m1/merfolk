import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI

@main
struct DemoApp: App {
    @StateObject private var model = DemoModel()

    var body: some Scene {
        WindowGroup {
            DemoScreen(model: model)
        }
    }
}

/// Launch arguments, for UI tests and screenshots: `-variant uikit|swiftui`, `-dark YES|NO`,
/// `-sample <id>` (show one sample only).
enum DemoSettings {
    static var variant: Variant {
        UserDefaults.standard.string(forKey: "variant").flatMap(Variant.init(rawValue:)) ?? .uikit
    }

    /// Nil follows the system.
    static var dark: Bool? {
        UserDefaults.standard.object(forKey: "dark") == nil ? nil : UserDefaults.standard.bool(forKey: "dark")
    }

    static var onlySample: String? { UserDefaults.standard.string(forKey: "sample") }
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
    /// The last tap, shown at the top.
    @Published var lastTap = "Tap a node or an edge"
    /// Per diagram (`uikit:shapes`): its state, and how long it took to become ready.
    @Published var statuses: [String: String] = [:]

    private var started: [String: UInt64] = [:]

    func renderStarted(_ key: String) {
        started[key] = DispatchTime.now().uptimeNanoseconds
    }

    func stateChanged(_ key: String, _ state: MermaidState) {
        switch state {
        case .placeholder:
            statuses[key] = "placeholder"
        case .ready:
            if let start = started.removeValue(forKey: key) {
                let ms = Double(DispatchTime.now().uptimeNanoseconds - start) / 1e6
                statuses[key] = "ready · \(String(format: "%.1f", ms)) ms"
            } else {
                statuses[key] = "ready"
            }
        case .failed:
            statuses[key] = "failed: \(state.message ?? "")"
        }
    }

    func tapped(_ variant: Variant, _ event: MermaidTapEvent) {
        lastTap = "\(variant.title): \(event.id) (\(event.label))"
    }
}
