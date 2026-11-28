// Shared by the golden tests: the iOS version check and the image helpers. Runs on the iOS Simulator.
#if canImport(UIKit)
import CoreText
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

    /// Whether the system font's fallback draws Han characters. It is PingFang, which an iOS 26.2
    /// simulator cannot load on every host: on a macOS 27 host it falls back to LastResort and Chinese and
    /// kanji are drawn as missing-glyph boxes (Korean and kana come from fonts it loads), while GitHub's
    /// macOS image draws them. The goldens with Han hold where it does, and are skipped elsewhere.
    static let drawsHan: Bool = {
        let sample = "流程图开始終了标签"
        let units = Array(sample.utf16)
        let font = CTFontCreateForString(UIFont.systemFont(ofSize: 16) as CTFont, sample as CFString, CFRange(location: 0, length: units.count))
        var glyphs = [CGGlyph](repeating: 0, count: units.count)
        return CTFontGetGlyphsForCharacters(font, units, &glyphs, units.count) && !glyphs.contains(0)
    }()

    /// Why the goldens with Han characters are skipped.
    static let noHan: Comment = """
        This simulator cannot draw Han characters (the system font's fallback, PingFang, does not load, so \
        Chinese and kanji would be missing-glyph boxes): the goldens with them are skipped here. They were \
        recorded on GitHub's macOS image and are checked there (docs/testing.md, "Golden images").
        """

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
