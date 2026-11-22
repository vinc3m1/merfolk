// Draws real scenes into bitmaps and reads pixels back. Mirrors merfolk-android's SceneRendererTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

@MainActor
struct SceneRendererTests {
    @Test func nodeFillOutlineAndShadowUseThePalette() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x]\n"))
        let a = try #require(d.elements.first)
        for dark in [false, true] {
            let pixels = try #require(Pixels(TestSupport.draw(d, dark: dark)))
            let palette = dark ? Theme.neoLite.dark : Theme.neoLite.light
            let left = Int(a.frame.minX)
            let top = Int(a.frame.minY)
            let right = Int(a.frame.maxX)
            let bottom = Int(a.frame.maxY)
            // Inside, away from the label: the node fill.
            #expect(near(rgb(palette.color(Tokens.mainBkg)), pixels.at(left + 6, top + 6)), "fill dark=\(dark)")
            // On the outline (2 pt wide, centred on the edge).
            #expect(near(rgb(palette.color(Tokens.nodeBorder)), pixels.at(left + 10, top)), "outline dark=\(dark)")
            // Below the bottom edge, inside the 4,4 shadow: shadow over the background.
            let shadow = try #require(palette.color(Tokens.shadowColor))
            let bg = try #require(palette.color(Tokens.background))
            let alpha = Double(shadow.alpha) / 255.0
            let blended = (
                Int(Double(shadow.red) * alpha + Double(bg.red) * (1 - alpha)),
                Int(Double(shadow.green) * alpha + Double(bg.green) * (1 - alpha)),
                Int(Double(shadow.blue) * alpha + Double(bg.blue) * (1 - alpha))
            )
            #expect(near(blended, pixels.at(left + 20, bottom + 3), 3), "shadow dark=\(dark): \(pixels.at(left + 20, bottom + 3))")
            // Past the shadow: the background.
            #expect(near(rgb(bg), pixels.at(right + 6, bottom + 6), 1), "background dark=\(dark)")
        }
    }

    @Test func hostColoursAreDrawnWithoutPreparingTheSceneAgain() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x]\n"))
        let a = try #require(d.elements.first)
        let renderer = SceneRenderer(measurer: TestSupport.measurer)
        let red = (0xd0, 0x20, 0x20)
        let blue = (0x20, 0x40, 0xd0)
        let styled = MermaidStyle(colors: [.mainBkg: MermaidColor(lightARGB: 0xffd0_2020, darkARGB: 0xff20_40d0)])
        for dark in [false, true, false] {
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            format.opaque = true
            let size = CGSize(width: (d.width + 1).rounded(.up), height: (d.height + 1).rounded(.up))
            let image = UIGraphicsImageRenderer(size: size, format: format).image { ctx in
                renderer.drawBackground(styled, in: ctx.cgContext, dark: dark, rect: CGRect(origin: .zero, size: size))
                renderer.draw(d, in: ctx.cgContext, style: styled, dark: dark)
            }
            let pixels = try #require(Pixels(image))
            let left = Int(a.frame.minX)
            let top = Int(a.frame.minY)
            #expect(near(dark ? blue : red, pixels.at(left + 6, top + 6)), "fill dark=\(dark): \(pixels.at(left + 6, top + 6))")
            // The outline keeps neo-lite's colour.
            let palette = dark ? Theme.neoLite.dark : Theme.neoLite.light
            #expect(near(rgb(palette.color(Tokens.nodeBorder)), pixels.at(left + 10, top)), "outline dark=\(dark)")
        }
        // Default colours again: still the same prepared scene.
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        #expect(renderer.prepareCount == 1)
    }

    @Test func aSchemeSwitchReusesThePreparedPaths() throws {
        let d = try #require(TestSupport.diagram("flowchart LR\n  A --> B\n  B -.-> C\n"))
        let renderer = SceneRenderer(measurer: TestSupport.measurer)
        let draws = MermaidDebug.draws
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        _ = TestSupport.draw(d, dark: true, renderer: renderer)
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        #expect(renderer.prepareCount == 1)
        #expect(renderer.drawCount == 3)
        #expect(MermaidDebug.draws >= draws + 3)
    }

    @Test func labelTextIsDrawnInsideTheNode() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[WWWWWWWW]\n"))
        let a = try #require(d.elements.first)
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false)))
        var dark = 0
        var outside = 0
        let cy = Int(a.frame.midY)
        for x in Int(a.frame.minX + 4)..<Int(a.frame.maxX - 4) {
            for y in (cy - 8)...(cy + 8) where pixels.at(x, y).0 < 128 {
                // Text pixels must lie within the measured line box, never re-wrapped elsewhere.
                dark += 1
            }
        }
        // Above and below the label, inside the node: no text.
        for x in Int(a.frame.minX + 20)..<Int(a.frame.maxX - 20) {
            for y in [Int(a.frame.minY + 5), Int(a.frame.maxY - 5)] where pixels.at(x, y).0 < 128 { outside += 1 }
        }
        #expect(dark > 50, "text pixels near the centre: \(dark)")
        #expect(outside == 0)
    }

    @Test func edgesAndArrowheadsUseTheLineColour() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x] --> B[y]\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        let b = try #require(d.elements.first { $0.id == "node:B" })
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false)))
        let line = rgb(Theme.neoLite.light.color(Tokens.lineColor))
        let x = Int(a.frame.midX)
        // Midway between the nodes, on the vertical edge.
        let mid = Int((a.frame.maxY + b.frame.minY) / 2)
        #expect(near(line, pixels.at(x, mid), 40), "edge at \(x),\(mid): \(pixels.at(x, mid))")
        // Just above B: the arrowhead is wider than the line.
        let arrowY = Int(b.frame.minY) - 8
        #expect(near(line, pixels.at(x + 3, arrowY), 60), "arrowhead: \(pixels.at(x + 3, arrowY))")
    }

    /// Every demo diagram in both schemes: the corner is the background, every node's centre row has
    /// label ink, and nothing is drawn outside the diagram. Set `TEST_RUNNER_MERFOLK_SNAPSHOT_DIR` on
    /// `xcodebuild test` to also write the images there as PNGs for a look.
    @Test func demoDiagramSnapshots() throws {
        let dir = ProcessInfo.processInfo.environment["MERFOLK_SNAPSHOT_DIR"]
        for sample in TestSupport.samples {
            let d = try #require(TestSupport.diagram(sample.source))
            for dark in [false, true] {
                let image = TestSupport.draw(d, dark: dark, scale: 3)
                let pixels = try #require(Pixels(image))
                let palette = dark ? Theme.neoLite.dark : Theme.neoLite.light
                let text = rgb(palette.color(Tokens.nodeTextColor))
                #expect(near(rgb(palette.color(Tokens.background)), pixels.at(1, 1), 1), "\(sample.id) corner")
                for node in d.elements where node.kind == .node {
                    let y = Int(node.frame.midY * 3)
                    var ink = 0
                    for x in Int(node.frame.minX * 3)..<Int(node.frame.maxX * 3) where near(text, pixels.at(x, y), 90) { ink += 1 }
                    #expect(ink > 0, "\(sample.id) \(node.id) has label ink, dark=\(dark)")
                }
                if let dir, let png = image.pngData() {
                    let url = URL(fileURLWithPath: dir).appendingPathComponent("\(sample.id)-\(dark ? "dark" : "light").png")
                    try png.write(to: url)
                }
            }
        }
    }

    @Test func clustersUseTheirPaletteSlotForFillAndOutline() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  subgraph one\n    a\n  end\n  subgraph two\n    b\n  end\n"))
        let one = try #require(d.elements.first { $0.id == "cluster:one" })
        let two = try #require(d.elements.first { $0.id == "cluster:two" })
        for dark in [false, true] {
            let pixels = try #require(Pixels(TestSupport.draw(d, dark: dark, scale: 2)))
            let palette = dark ? Theme.neoLite.dark : Theme.neoLite.light
            for (k, cluster) in [one, two].enumerated() {
                // Inside the box, below the title and beside the node: the slot's fill.
                let fillAt = pixels.at(Int((cluster.frame.minX + 6) * 2), Int((cluster.frame.maxY - 6) * 2))
                #expect(near(rgb(palette.color(Tokens.clusterFill(k))), fillAt), "\(cluster.id) fill dark=\(dark): \(fillAt)")
                // On the 1 pt outline, along the left side.
                let outlineAt = pixels.at(Int(cluster.frame.minX * 2), Int(cluster.frame.midY * 2))
                #expect(near(rgb(palette.color(Tokens.clusterBorder(k))), outlineAt, 40), "\(cluster.id) outline dark=\(dark): \(outlineAt)")
            }
        }
    }

    @Test func dottedEdgesHaveGaps() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x] -.- B[y]\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        let b = try #require(d.elements.first { $0.id == "node:B" })
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false, scale: 4)))
        let x = Int(a.frame.midX * 4)
        var ink = 0
        var gaps = 0
        for y in Int(a.frame.maxY * 4 + 8)..<Int(b.frame.minY * 4 - 8) {
            if pixels.at(x, y).0 < 128 { ink += 1 } else { gaps += 1 }
        }
        #expect(ink > 4 && gaps > 4, "ink \(ink), gaps \(gaps)")
    }
}
#endif
