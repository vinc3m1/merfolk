// Golden-image comparison for the Swift golden tests (docs/testing.md, "Golden images"). A small
// in-repo helper instead of swift-snapshot-testing: the package's manifest is what apps add by URL, and
// a test-only dependency there would be resolved by every app too; this needs only CoreGraphics and
// ImageIO, and compares, records and writes review images the way the Android side (Roborazzi) does.
#if canImport(CoreGraphics) && canImport(ImageIO)
import CoreGraphics
import Foundation
import ImageIO

package enum GoldenImages {
    /// A pixel differs when one of its channels (0 to 255, alpha premultiplied) is further than this
    /// from the golden's.
    package static let channelTolerance = 8
    /// An image fails when more than this share of its pixels differ, or its size changed.
    package static let changedPixels = 0.0001

    /// `MERFOLK_RECORD_GOLDENS=1` (through xcodebuild: `TEST_RUNNER_MERFOLK_RECORD_GOLDENS=1`): rewrite the
    /// goldens that differ beyond the tolerance, and write missing ones, instead of failing. Goldens
    /// within the tolerance are left as they are, so a re-record changes only what changed.
    package static var recording: Bool {
        let v = ProcessInfo.processInfo.environment["MERFOLK_RECORD_GOLDENS"] ?? ""
        return !v.isEmpty && v != "0" && v != "false"
    }

    /// Where `<name>_actual.png` and `<name>_compare.png` (golden, difference, actual side by side) go
    /// when an image differs: `.build/goldens/` in this checkout, or `MERFOLK_GOLDEN_OUTPUT_DIR`.
    package static func outputDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["MERFOLK_GOLDEN_OUTPUT_DIR"] { return URL(fileURLWithPath: override) }
        return RenderCases.repoRoot().appendingPathComponent(".build/goldens")
    }

    /// The goldens: swift/Goldens/ in this checkout.
    package static func goldenDir() -> URL {
        RenderCases.repoRoot().appendingPathComponent("swift/Goldens")
    }

    /// The iOS version the goldens were recorded on (swift/Goldens/RUNTIME, such as `26.2`). CoreGraphics
    /// and the system font draw differently from one major iOS version to the next (iOS 27 moves glyph
    /// and dash pixels), so the goldens are checked only on a simulator of the same major version.
    package static func recordedRuntime() -> String {
        let text = (try? String(contentsOf: goldenDir().appendingPathComponent("RUNTIME"), encoding: .utf8)) ?? ""
        return text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Whether a simulator running iOS `systemVersion` can check the goldens: the same major version as
    /// ``recordedRuntime()``.
    package static func canCheck(systemVersion: String) -> Bool {
        let recorded = recordedRuntime()
        guard let major = recorded.split(separator: ".").first, !major.isEmpty else { return false }
        return systemVersion.split(separator: ".").first == major
    }

    /// Compares `image` with the golden at `path` (relative to ``goldenDir()``). Returns nil when
    /// it matches (or was recorded), else a message naming the review images written.
    package static func check(_ image: CGImage, _ path: String) -> String? {
        let golden = goldenDir().appendingPathComponent(path)
        let name = (path as NSString).deletingPathExtension.replacingOccurrences(of: "/", with: "_")
        let actual = Pixels(image)
        var message: String
        if let expectedImage = load(golden) {
            let expected = Pixels(expectedImage)
            if expected.width == actual.width && expected.height == actual.height {
                let differing = actual.differingPixels(expected)
                let budget = Int((Double(actual.width * actual.height) * changedPixels).rounded())
                if differing.count <= budget { return nil }
                message = "\(path): \(differing.count) of \(actual.width * actual.height) pixels differ (at most \(budget) may)"
            } else {
                message = "\(path): the image is \(actual.width) x \(actual.height), the golden \(expected.width) x \(expected.height)"
            }
            writeReview(name, expected: expected, actual: actual)
        } else {
            message = "\(path): no golden image"
        }
        if recording {
            if save(image, golden) { return nil }
            return message + "; could not write \(golden.path)"
        }
        save(image, outputDir().appendingPathComponent(name + "_actual.png"))
        return message + ". See \(outputDir().path)/\(name)_compare.png and _actual.png; to accept the change, "
            + "record again (docs/testing.md, \"Golden images\")"
    }

    private static func writeReview(_ name: String, expected: Pixels, actual: Pixels) {
        if let compare = Pixels.comparison(expected, actual).image() {
            save(compare, outputDir().appendingPathComponent(name + "_compare.png"))
        }
    }

    private static func load(_ url: URL) -> CGImage? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        return CGImageSourceCreateImageAtIndex(source, 0, nil)
    }

    @discardableResult
    private static func save(_ image: CGImage, _ url: URL) -> Bool {
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        guard let destination = CGImageDestinationCreateWithURL(url as CFURL, "public.png" as CFString, 1, nil) else { return false }
        CGImageDestinationAddImage(destination, image, nil)
        return CGImageDestinationFinalize(destination)
    }
}

/// RGBA pixels (sRGB, premultiplied), top row first.
package struct Pixels {
    package let width: Int
    package let height: Int
    package var data: [UInt8]

    package init(width: Int, height: Int, data: [UInt8]) {
        self.width = width
        self.height = height
        self.data = data
    }

    package init(_ image: CGImage) {
        width = image.width
        height = image.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let w = width
        let h = height
        bytes.withUnsafeMutableBytes { buffer in
            guard
                let ctx = CGContext(
                    data: buffer.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                    space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(),
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
                )
            else { return }
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        data = bytes
    }

    /// Indices of the pixels where a channel differs from `other`'s (the same size) by more than
    /// ``GoldenImages/channelTolerance``.
    package func differingPixels(_ other: Pixels) -> [Int] {
        var out: [Int] = []
        let t = GoldenImages.channelTolerance
        for p in 0..<(width * height) {
            let i = p * 4
            for c in 0..<4 where abs(Int(data[i + c]) - Int(other.data[i + c])) > t {
                out.append(p)
                break
            }
        }
        return out
    }

    /// Golden, difference and actual side by side: the difference is the golden faded, with each
    /// differing pixel in red.
    package static func comparison(_ expected: Pixels, _ actual: Pixels) -> Pixels {
        let gap = 8
        let w = expected.width + gap + max(expected.width, actual.width) + gap + actual.width
        let h = max(expected.height, actual.height)
        var out = Pixels(width: w, height: h, data: [UInt8](repeating: 255, count: w * h * 4))
        out.blit(expected, at: 0)
        var diff = expected
        for p in 0..<(diff.width * diff.height) {
            for c in 0..<3 { diff.data[p * 4 + c] = UInt8(255 - (255 - Int(diff.data[p * 4 + c])) / 4) }
            diff.data[p * 4 + 3] = 255
        }
        if expected.width == actual.width && expected.height == actual.height {
            for p in actual.differingPixels(expected) {
                diff.data[p * 4] = 255
                diff.data[p * 4 + 1] = 0
                diff.data[p * 4 + 2] = 0
            }
        }
        out.blit(diff, at: expected.width + gap)
        out.blit(actual, at: expected.width + gap + max(expected.width, actual.width) + gap)
        return out
    }

    private mutating func blit(_ src: Pixels, at x0: Int) {
        for y in 0..<src.height {
            for x in 0..<src.width {
                let s = (y * src.width + x) * 4
                let d = (y * width + x0 + x) * 4
                for c in 0..<4 { data[d + c] = src.data[s + c] }
            }
        }
    }

    package func image() -> CGImage? {
        let provider = CGDataProvider(data: Data(data) as CFData)
        return provider.flatMap {
            CGImage(
                width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue), provider: $0, decode: nil,
                shouldInterpolate: false, intent: .defaultIntent
            )
        }
    }
}
#endif
