// The size probe for a UIKit app (tools/size/ios-size.sh): a MermaidUIView showing a source.
import MerfolkUIKit
import SwiftUI
import UIKit

@MainActor
func host() {
    let label = UILabel()
    label.text = CommandLine.arguments.last
    print(label, UIHostingController(rootView: Text(CommandLine.arguments.last ?? "")))
    let view = MermaidUIView()
    view.setSource(CommandLine.arguments.last ?? "")
    view.onTap = { print($0) }
    print(view.sizeThatFits(CGSize(width: 390, height: 10_000)))
}

@main
struct Probe {
    static func main() {
        MainActor.assumeIsolated { host() }
    }
}
