// The size probe's baseline (tools/size/ios-size.sh): an app that uses UIKit and SwiftUI and nothing
// of merfolk. Each other probe's size is measured against this one.
import SwiftUI
import UIKit

@MainActor
func host() {
    let label = UILabel()
    label.text = CommandLine.arguments.last
    print(label, UIHostingController(rootView: Text(CommandLine.arguments.last ?? "")))
}

@main
struct Probe {
    static func main() {
        MainActor.assumeIsolated { host() }
    }
}
