// The size probe for a SwiftUI app (tools/size/ios-size.sh): a MermaidView showing a source.
import MerfolkSwiftUI
import SwiftUI
import UIKit

@MainActor
func host() {
    let label = UILabel()
    label.text = CommandLine.arguments.last
    print(label, UIHostingController(rootView: Text(CommandLine.arguments.last ?? "")))
    print(UIHostingController(rootView: MermaidView(CommandLine.arguments.last ?? "")))
}

@main
struct Probe {
    static func main() {
        MainActor.assumeIsolated { host() }
    }
}
