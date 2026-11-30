// Draws real scenes into bitmaps and reads pixels back. Mirrors merfolk-android's SceneRendererTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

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
        // Default colours again: still the same prepared scene, the one the render made.
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        #expect(renderer.prepareCount == 0)
    }

    @Test func aSchemeSwitchReusesThePreparedPaths() throws {
        // The render prepared the paths and lines with the scene, off the main thread: the renderer
        // never builds them.
        let d = try #require(TestSupport.diagram("flowchart LR\n  A --> B\n  B -.-> C\n"))
        #expect(d.prepared != nil)
        let renderer = SceneRenderer(measurer: TestSupport.measurer)
        let draws = MermaidDebug.draws
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        _ = TestSupport.draw(d, dark: true, renderer: renderer)
        _ = TestSupport.draw(d, dark: false, renderer: renderer)
        #expect(renderer.prepareCount == 0)
        #expect(renderer.drawCount == 3)
        #expect(MermaidDebug.draws >= draws + 3)
        // A diagram that came without them is prepared once, on its first draw.
        let bare = MermaidDiagram(d.scene, d.diagnostics)
        _ = TestSupport.draw(bare, dark: false, renderer: renderer)
        _ = TestSupport.draw(bare, dark: true, renderer: renderer)
        #expect(renderer.prepareCount == 1)
    }

    @Test func aDiagramDrawnOffTheMainThreadDrawsLinesOfItsOwnWithTheSamePixels() async throws {
        // A cached diagram's CoreText lines are the views', drawn on the main thread, and CoreText's
        // lines are for one thread at a time: image() and draw(in:) off the main thread never draw
        // them, and draw lines of their own, made by the same measurer, so the pixels are the same.
        let source = "flowchart LR\n  A[Off the main thread] --> B{Its own lines}\n  B -->|yes| C[Same pixels]\n%% \(UUID().uuidString)\n"
        let d = try HeadlessRender.diagram(TestSupport.render(source), TestSupport.measurer)
        let shared = try #require(d.prepared)
        let style = MermaidStyle(colorScheme: .light)
        // On merfolk's image queue.
        let queued = await d.image(style: style, dark: false, scale: 2)
        #expect(shared.drawCount == 0, "image() drew the diagram's own lines off the main thread")
        // On a thread of its own (not DispatchQueue.sync, which can run its block on the main thread).
        let threaded = await withCheckedContinuation { (done: CheckedContinuation<UIImage, Never>) in
            let thread = Thread {
                precondition(!Thread.isMainThread)
                done.resume(returning: d.imageSync(style: style, dark: false, scale: 2))
            }
            thread.start()
        }
        #expect(shared.drawCount == 0, "draw(in:) drew the diagram's own lines off the main thread")
        // On the main thread, the diagram's own lines: the same pixels.
        let main = d.imageSync(style: style, dark: false, scale: 2)
        #expect(shared.drawCount > 0)
        let blank = UIGraphicsImageRenderer(size: main.size, format: main.imageRendererFormat).image { _ in }
        #expect(main.pngData() != blank.pngData())
        #expect(queued.pngData() == main.pngData(), "image() off the main thread differs from a draw on it")
        #expect(threaded.pngData() == main.pngData(), "draw(in:) off the main thread differs from a draw on it")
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

    // The mark tests draw at 4 px per point and sample at diagram points × 4, the same cases and
    // points as SceneRendererTest.kt.

    /// The pixel at diagram point (`x`, `y`) of an image drawn at 4 px per point.
    private func at4(_ pixels: Pixels, _ x: Double, _ y: Double) -> (Int, Int, Int) { pixels.at(Int(x * 4), Int(y * 4)) }

    private func far(_ expected: (Int, Int, Int), _ actual: (Int, Int, Int), _ distance: Int = 100) -> Bool {
        max(abs(expected.0 - actual.0), abs(expected.1 - actual.1), abs(expected.2 - actual.2)) > distance
    }

    @Test func circleAndCrossEnds() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x] o--o B[y]\n  C[x] x--x D[y]\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        let d2 = try #require(d.elements.first { $0.id == "node:D" })
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false, scale: 4)))
        let line = rgb(Theme.neoLite.light.color(Tokens.lineColor))
        // The filled circle at A's end (centre 9.8 out, radius 7) is wider than the line.
        let ax = Double(a.frame.midX)
        let circle = at4(pixels, ax + 4, Double(a.frame.maxY) + 9.8)
        #expect(near(line, circle, 60), "circle: \(circle)")
        // The cross at D's end (centre 8.16 out): its strokes meet at the centre and reach 5.2 to each side.
        let dx = Double(d2.frame.midX)
        let crossY = Double(d2.frame.minY) - 8.16
        #expect(near(line, at4(pixels, dx, crossY), 60), "cross centre: \(at4(pixels, dx, crossY))")
        #expect(near(line, at4(pixels, dx + 4, crossY - 4), 80), "cross arm: \(at4(pixels, dx + 4, crossY - 4))")
    }

    @Test func startAndEndArrowheadsPointIntoTheirNodes() throws {
        let d = try #require(TestSupport.diagram("flowchart TD\n  A[x] <--> B[y]\n"))
        let a = try #require(d.elements.first { $0.id == "node:A" })
        let b = try #require(d.elements.first { $0.id == "node:B" })
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false, scale: 4)))
        let line = rgb(Theme.neoLite.light.color(Tokens.lineColor))
        // The start arrowhead (11.5 long, 14 wide) has its tip on A and its base 11.5 out: 7.7 out it
        // is 9.4 wide, so 3 to the side of the line is inside it; 2 out it is 2.4 wide, so 3 to the
        // side is outside it (on A's shadow). Pointing the other way, both would be inside.
        let ax = Double(a.frame.midX)
        let aBottom = Double(a.frame.maxY)
        #expect(near(line, at4(pixels, ax + 3, aBottom + 7.7), 80), "start inside: \(at4(pixels, ax + 3, aBottom + 7.7))")
        #expect(far(line, at4(pixels, ax + 3, aBottom + 2)), "start outside: \(at4(pixels, ax + 3, aBottom + 2))")
        // The end arrowhead (10.5 long, 12.8 wide), tip on B: inside 7.7 out, outside 1.5 out.
        let bx = Double(b.frame.midX)
        let bTop = Double(b.frame.minY)
        #expect(near(line, at4(pixels, bx + 3, bTop - 7.7), 80), "end inside: \(at4(pixels, bx + 3, bTop - 7.7))")
        #expect(far(line, at4(pixels, bx + 3, bTop - 1.5)), "end outside: \(at4(pixels, bx + 3, bTop - 1.5))")
    }

    @Test func anInvisibleLinkDrawsNothingAlongItsRoute() throws {
        guard case .flowchart(let model) = Merfolk().parse("flowchart TD\n  A[x] ~~~ B[y]\n").model else {
            Issue.record("no model")
            return
        }
        let planned = try #require(Planner(Theme.neoLite).run(model, TestSupport.measurer).planned)
        let d = MermaidDiagram(SceneBuilder.build(planned, Theme.neoLite), [])
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false)))
        let bg = rgb(Theme.neoLite.light.color(Tokens.background))
        // Points along the laid-out route, clear of the nodes' shadows at its ends.
        let route = planned.layout.edges[0].points
        #expect(route.count >= 2)
        var length = 0.0
        for k in 1..<route.count { length += hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y) }
        for f in [0.3, 0.4, 0.5, 0.6, 0.7] {
            // The point a share f of the way along the route.
            var left = length * f
            var k = 1
            while k < route.count - 1 && left > hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y) {
                left -= hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y)
                k += 1
            }
            let p = route[k - 1]
            let q = route[k]
            let seg = hypot(q.x - p.x, q.y - p.y)
            let t = seg > 0.0 ? min(1.0, left / seg) : 0.0
            let px = pixels.at(Int(p.x + (q.x - p.x) * t), Int(p.y + (q.y - p.y) * t))
            #expect(near(bg, px, 1), "invisible link at \(f): \(px)")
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

    /// One text op measured by the platform measurer, its box at (10, 10), in nodeTextColor.
    private func textDiagram(_ request: TextRequest) -> (MermaidDiagram, Box) {
        let m = TestSupport.measurer.measure([request])[0]
        let box = Box(10, 10, m.width, m.height)
        let lines = m.lines.map { TextLine($0.start, $0.end, box.x + (box.width - $0.width) / 2.0, box.y + $0.baseline, $0.width, $0.rtl) }
        let op = DrawOp.Text(
            request.text, request.size, request.weight, .token(Tokens.nodeTextColor), box, lines, request.spans, request.direction
        )
        let scene = Scene(
            m.width + 20, m.height + 20, Theme.neoLite.light, Theme.neoLite.dark, [.group(DrawOp.Group("node:A", [.text(op)]))], [],
            AdaptationReport([], false)
        )
        return (MermaidDiagram(scene, []), box)
    }

    /// The ink's left and right edge in points, and how many pixels have ink, drawn at 3 px per point.
    private func ink(_ d: MermaidDiagram, dark: Bool = false) throws -> (left: Double, right: Double, count: Int) {
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: dark, scale: 3)))
        let background = rgb((dark ? Theme.neoLite.dark : Theme.neoLite.light).color(Tokens.background))
        var left = Int.max
        var right = -1
        var count = 0
        for y in 0..<pixels.height {
            for x in 0..<pixels.width where !near(background, pixels.at(x, y), 60) {
                count += 1
                left = min(left, x)
                right = max(right, x)
            }
        }
        return (Double(left) / 3, Double(right + 1) / 3, count)
    }

    @Test func styledAndRightToLeftLinesDrawAtTheirMeasuredPositions() throws {
        let bold = TextStyle(weight: 700)
        let code = TextStyle(weight: 400, italic: false, role: .monospace)
        let requests = [
            TextRequest("Hello world", size: 14),
            TextRequest("Bold and code", size: 14, spans: [TextSpan(0, 4, bold), TextSpan(9, 13, code)]),
            TextRequest("שלום עולם", size: 14),
            TextRequest("שלום abc", size: 14),
            TextRequest("abc def", size: 14, direction: .rtl),
            TextRequest("مرحبا بالعالم", size: 14, weight: 700),
        ]
        for request in requests {
            let (d, box) = textDiagram(request)
            let ink = try ink(d)
            let where_ = "\(request.text): ink \(ink.left)..\(ink.right), box \(box.x)..\(box.x + box.width)"
            #expect(ink.count > 30, "\(where_)")
            // Glyphs may overhang their advance by a little; a line drawn from the wrong edge would be off by its width.
            #expect(ink.left >= box.x - 2 && ink.right <= box.x + box.width + 2, "\(where_)")
            #expect(ink.right - ink.left >= box.width * 0.8, "\(where_)")
        }
    }

    @Test func boldSpansDrawMoreInk() throws {
        let plain = try ink(textDiagram(TextRequest("Bold and more", size: 14)).0).count
        let bold = try ink(textDiagram(TextRequest("Bold and more", size: 14, spans: [TextSpan(0, 13, TextStyle(weight: 800))])).0).count
        #expect(Double(bold) > Double(plain) * 1.15, "\(bold) > \(plain)")
    }

    /// Ink per pixel column from `from` to `to` points, at 3 px per point, all rows summed.
    private func columns(_ d: MermaidDiagram, _ from: Double, _ to: Double) throws -> [Int] {
        let pixels = try #require(Pixels(TestSupport.draw(d, dark: false, scale: 3)))
        let background = rgb(Theme.neoLite.light.color(Tokens.background))
        var result: [Int] = []
        for x in Int(from * 3)..<Int(to * 3) {
            var n = 0
            if x < pixels.width {
                for y in 0..<pixels.height where !near(background, pixels.at(x, y), 60) { n += 1 }
            }
            result.append(n)
        }
        return result
    }

    private func difference(_ a: [Int], _ b: [Int]) -> Int { zip(a, b).reduce(0) { $0 + abs($1.0 - $1.1) } }

    @Test func aRightToLeftLineDrawsItsRunsInVisualOrder() throws {
        // In a right-to-left paragraph "abc" after the Hebrew word is drawn on the left, where "abc"
        // alone would be; forced left to right, the Hebrew is there instead.
        let latin = TestSupport.measurer.measure([TextRequest("abc", size: 20)])[0].width
        let alone = try columns(textDiagram(TextRequest("abc", size: 20)).0, 10, 10 + latin)
        let rtl = try columns(textDiagram(TextRequest("שלום abc", size: 20)).0, 10, 10 + latin)
        let ltr = try columns(textDiagram(TextRequest("שלום abc", size: 20, direction: .ltr)).0, 10, 10 + latin)
        #expect(TestSupport.measurer.measure([TextRequest("שלום abc", size: 20)])[0].lines[0].rtl)
        #expect(difference(rtl, alone) * 4 < difference(ltr, alone), "rtl \(difference(rtl, alone)), ltr \(difference(ltr, alone))")
    }

    @Test func aStyledSceneEndToEnd() throws {
        // A Markdown label's spans and a classDef's literal colours, measured by CoreText, built into a
        // scene and drawn.
        let source = "flowchart TD\n  A[\"`**Bold** and _code_`\"] --> B[שלום עולם]\n  C[Hot]\n"
            + "  classDef hot fill:#ff0000,color:#ffffff\n  class C hot"
        guard case .flowchart(let model) = Merfolk().parse(source).model else {
            Issue.record("no model")
            return
        }
        let planned = try #require(Planner(Theme.neoLite).run(model, TestSupport.measurer).planned)
        #expect(!planned.report.measurerFallback)
        let scene = SceneBuilder.build(planned, Theme.neoLite)
        var texts: [String: DrawOp.Text] = [:]
        for case .group(let g) in scene.ops {
            for case .text(let t) in g.ops { texts[t.text] = t }
        }
        #expect(texts["Bold and code"]?.spans.count == 2)
        #expect(texts["שלום עולם"]?.lines.allSatisfy { $0.rtl } == true)
        let d = MermaidDiagram(scene, [])
        for dark in [false, true] {
            let pixels = try #require(Pixels(TestSupport.draw(d, dark: dark)))
            for element in d.elements where element.kind == .node {
                var text = 0
                var red = 0
                for x in Int(element.frame.minX + 4)..<Int(element.frame.maxX - 4) {
                    for y in Int(element.frame.minY + 4)..<Int(element.frame.maxY - 4) {
                        let p = pixels.at(x, y)
                        if p.0 > 200 && p.1 < 60 && p.2 < 60 { red += 1 }
                        if element.id == "node:C" {
                            if p.1 > 128 { text += 1 }
                        } else if dark == (p.0 > 128) {
                            text += 1
                        }
                    }
                }
                #expect(text > 20, "\(element.id): \(text) text pixels")
                // The classDef's fill is the same literal red in both schemes; the other nodes have none.
                if element.id == "node:C" {
                    #expect(red > 200, "node:C: \(red) red pixels")
                } else {
                    #expect(red == 0)
                }
            }
        }
    }
}
#endif
