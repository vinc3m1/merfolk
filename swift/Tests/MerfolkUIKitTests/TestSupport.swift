// Shared helpers for the UIKit tests. Runs on the iOS Simulator.
#if canImport(UIKit)
import Foundation
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

enum TestSupport {
    /// The longest a view test waits for a view to get somewhere (ready, failed, its rest height), in
    /// seconds. Every view renders on the one render pool (two lanes), and Swift Testing runs the
    /// suite's tests at once, so a view's render waits behind the others' and behind the tests that
    /// hold the lanes on purpose: views became ready about 4 s into the suite on an M5 Pro and 8 to 11 s on
    /// GitHub's macOS runners, where 5 s waits failed half the view tests. A wait ends as soon as its
    /// condition holds, so a long limit costs a passing test nothing; how fast a render must be is the
    /// deadline, budget and cancellation tests' to check.
    static let patience: Double = 60

    static let measurer = CoreTextMeasurer(font: .system, contentSizeCategory: .large, locale: Locale(identifier: "en_US"))

    /// Parse and scene caches of a test's own, as large as the shared ones, for views whose test reads a
    /// diagram back from the caches (`MermaidUIView.renderCaches`): the other suites render meanwhile,
    /// and their parses and scenes push a test's out of the shared caches, which ParseCacheTests also
    /// empties, at any moment.
    static func ownCaches() -> RenderCaches {
        RenderCaches(parses: ParseCache(capacity: 64, maxUnits: ParseCache.maxUnits), scenes: SceneCache(capacity: 64))
    }

    /// Renders a complete `source` synchronously with `measurer`; nil unless it is ready.
    static func diagram(_ source: String, _ m: any TextMeasurer = measurer) -> MermaidDiagram? {
        if case .ready(let d) = render(source, m) { return d }
        return nil
    }

    static func render(_ source: String, _ m: any TextMeasurer = measurer, style: MermaidStyle = MermaidStyle()) -> RenderResult {
        RenderPipeline.renderComplete(source, m, style)
    }

    /// Draws at 1 px per point so pixel coordinates are diagram points.
    static func draw(_ d: MermaidDiagram, dark: Bool, renderer: SceneRenderer = SceneRenderer(measurer: measurer), scale: CGFloat = 1) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = true
        let size = CGSize(width: (d.width + 1).rounded(.up), height: (d.height + 1).rounded(.up))
        return UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            renderer.drawBackground(d, in: ctx.cgContext, dark: dark, rect: CGRect(origin: .zero, size: size))
            renderer.draw(d, in: ctx.cgContext, dark: dark)
        }
    }

    /// The demo app's samples (swift/Demo/MerfolkDemo/Samples.swift; the same as the Android demo's).
    static let samples: [(id: String, source: String)] = [
        ("shapes", "flowchart TD\n  A[Rectangle] --> B(Round)\n  B --> C([Stadium])\n  C --> D{Diamond}\n  D -->|yes| E((Circle))\n  D -.->|no| A"),
        ("lr", "flowchart LR\n  A[Request] ==> B(Validate)\n  B -->|ok| C([Store])\n  B -.->|invalid| D{Retry?}\n  D --- E[Give up]\n  D -- again --> B"),
        ("bt", "graph BT\n  A[Foundation] --> B[Walls] --> C[Roof]\n  B --> D((Windows))\n  A -.- E([Cellar])"),
        ("rl", "flowchart RL\n  A[Start] -->|step 1| B(Middle)\n  B -->|step 2| C([End])\n  C ==> D{Again?}"),
        (
            "labels",
            "flowchart TD\n  A[\"A node label that is long enough to wrap onto more lines\"] --> B[One<br>Two<br>Three]\n  B -- an edge label that is quite long as well --> C{Short?}\n  C -->|yes| D(Done)\n  C ==>|no| A"
        ),
        ("subgraphs", "flowchart TD\n  A([Order placed]) --> checkout\n  subgraph checkout [Checkout]\n    pay[Take payment] --> ok{Paid?}\n    ok -->|no| pay\n  end\n  subgraph fulfil [Fulfilment]\n    direction LR\n    pick[Pick] --> pack(Pack) --> ship[Ship]\n  end\n  checkout -->|paid| fulfil\n  fulfil --> done((Done))"),
    ]
}

/// RGBA pixels of an image, top row first.
struct Pixels {
    let width: Int
    let height: Int
    private let data: [UInt8]

    init?(_ image: UIImage) {
        guard let cg = image.cgImage else { return nil }
        width = cg.width
        height = cg.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let ok = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard
                let ctx = CGContext(
                    data: buffer.baseAddress, width: cg.width, height: cg.height, bitsPerComponent: 8, bytesPerRow: cg.width * 4,
                    space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(),
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
                )
            else { return false }
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: cg.width, height: cg.height))
            return true
        }
        guard ok else { return nil }
        data = bytes
    }

    /// (r, g, b) at column `x`, row `y` from the top.
    func at(_ x: Int, _ y: Int) -> (Int, Int, Int) {
        let i = (y * width + x) * 4
        return (Int(data[i]), Int(data[i + 1]), Int(data[i + 2]))
    }
}

func near(_ expected: (Int, Int, Int), _ actual: (Int, Int, Int), _ tolerance: Int = 6) -> Bool {
    abs(expected.0 - actual.0) <= tolerance && abs(expected.1 - actual.1) <= tolerance && abs(expected.2 - actual.2) <= tolerance
}

func rgb(_ c: Rgba?) -> (Int, Int, Int) {
    guard let c else { return (-1000, -1000, -1000) }
    return (c.red, c.green, c.blue)
}
#endif
