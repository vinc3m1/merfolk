// Shared by the golden tests: the iOS version check and the image helpers. Runs on the iOS Simulator.
#if canImport(UIKit)
import Foundation
import MerfolkGoldenSupport
import Testing
import UIKit

enum GoldenGate {
    /// The iOS version this simulator runs, such as `26.2`.
    static var systemVersion: String {
        let v = ProcessInfo.processInfo.operatingSystemVersion
        return "\(v.majorVersion).\(v.minorVersion)"
    }

    /// Whether this simulator runs the major iOS version the goldens were recorded on (swift/Goldens/RUNTIME).
    static let matches: Bool = GoldenImages.canCheck(systemVersion: systemVersion)

    /// Fails the calling test unless the simulator can check the goldens, saying which one to use: on
    /// another major iOS version every golden would differ, and say less.
    static func requireMatchingRuntime(sourceLocation: SourceLocation = #_sourceLocation) throws {
        let recorded = GoldenImages.recordedRuntime()
        try #require(
            matches,
            """
            The goldens in swift/Goldens/ were recorded on iOS \(recorded); this simulator runs iOS \(systemVersion), \
            whose CoreGraphics and system font draw some pixels differently. Run the golden tests on an iOS \
            \(recorded) simulator (`xcodebuild -downloadPlatform iOS -buildVersion \(recorded)` installs it), or \
            move the goldens to a new iOS version: write it to swift/Goldens/RUNTIME and record again \
            (docs/testing.md, "Golden images").
            """,
            sourceLocation: sourceLocation
        )
    }
}

/// Records a golden comparison's failure, if any, as an issue.
func expectGolden(_ image: UIImage, _ path: String, sourceLocation: SourceLocation = #_sourceLocation) {
    guard let cg = image.cgImage else {
        Issue.record("\(path): the image has no bitmap", sourceLocation: sourceLocation)
        return
    }
    if let failure = GoldenImages.check(cg, path) { Issue.record(Comment(rawValue: failure), sourceLocation: sourceLocation) }
}

/// 2x unless asked, opaque, standard range: the pixel format of every golden.
@MainActor
func goldenFormat(scale: CGFloat = 2) -> UIGraphicsImageRendererFormat {
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.opaque = true
    format.preferredRange = .standard
    return format
}
#endif
