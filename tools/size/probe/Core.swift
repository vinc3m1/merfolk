// The size probe for an app that uses MerfolkCore only (tools/size/ios-size.sh): parse and estimate.
import MerfolkCore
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
        let source = CommandLine.arguments.last ?? ""
        let merfolk = Merfolk()
        print(merfolk.parse(source).diagnostics.count, merfolk.estimatedSize(source, width: 390))
    }
}
